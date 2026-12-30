$ErrorActionPreference = 'Stop'
$perf = 'C:\Users\Administrator\IdeaProjects\gym_project\perf'
$planDir = Join-Path $perf 'plans'
$resDir  = Join-Path $perf 'results'
New-Item -ItemType Directory -Force -Path $planDir, $resDir | Out-Null

$scenes = @(
    [pscustomobject]@{ id='S1-course-list';   name='只读-课程列表(直连8081)';     port=8081; method='GET';  reqPath='/course/list';                        threads=20; ramp=5; dur=45; assert='"code":200' },
    [pscustomobject]@{ id='S2-product-list';  name='只读-商品列表(直连8082)';     port=8082; method='GET';  reqPath='/product/list';                       threads=20; ramp=5; dur=45; assert='"code":200' },
    [pscustomobject]@{ id='S3-order-page';    name='分页查询-订单(直连8091)';     port=8091; method='GET';  reqPath='/order/page?page=1&size=10';          threads=20; ramp=5; dur=45; assert='"code":200' },
    [pscustomobject]@{ id='S4-card-recharge'; name='本地事务写-卡充值(直连8071)'; port=8071; method='POST'; reqPath='/member/card/5/recharge?amount=0.01'; threads=10; ramp=3; dur=45; assert='"code":200' },
    [pscustomobject]@{ id='S5-seata-booking'; name='分布式事务-预约回滚(直连8091)';port=8091; method='POST'; reqPath='/order/booking?memberId=@T@&scheduleId=@T@&fail=true'; threads=5; ramp=2; dur=45; assert='"code":500' },
    [pscustomobject]@{ id='S6-gateway-course';name='经网关-课程列表(7000,含限流)';port=7000; method='GET';  reqPath='/api/course/list';                    threads=5;  ramp=1; dur=45; assert='' }
)

function New-Jmx($s) {
    # @T@ 替换成 JMeter 的 __threadNum 函数：5 个线程分别用 1-5 号会员 + 1-5 号排课
    # booking 表有 (member_id, schedule_id) 唯一键，每个线程固定自己那一对就不会撞键
    $reqPath = $s.reqPath.Replace('@T@', '${__threadNum}')
    # XML 里 & 必须转义，否则 JMeter 解析 jmx 会报 XStream 异常
    $reqPath = $reqPath.Replace('&', '&amp;')

    $assertBlock = ''
    if ($s.assert.Length -gt 0) {
        $code = [int][char]'0'
        foreach ($ch in $s.assert.ToCharArray()) { $code = $code * 31 + [int][char]$ch }
        $assertBlock = @"
        <ResponseAssertion guiclass="AssertionGui" testclass="ResponseAssertion" testname="business-assert" enabled="true">
          <collectionProp name="Asserion.test_strings">
            <stringProp name="$code">$($s.assert)</stringProp>
          </collectionProp>
          <stringProp name="Assertion.custom_message"></stringProp>
          <stringProp name="Assertion.test_field">Assertion.response_data</stringProp>
          <boolProp name="Assertion.assume_success">false</boolProp>
          <intProp name="Assertion.test_type">2</intProp>
        </ResponseAssertion>
        <hashTree/>
"@
    }

    $xml = @"
<?xml version="1.0" encoding="UTF-8"?>
<jmeterTestPlan version="1.2" properties="5.0" jmeter="5.2.1">
  <hashTree>
    <TestPlan guiclass="TestPlanGui" testclass="TestPlan" testname="$($s.name)" enabled="true">
      <stringProp name="TestPlan.comments"></stringProp>
      <boolProp name="TestPlan.functional_mode">false</boolProp>
      <boolProp name="TestPlan.tearDown_on_shutdown">true</boolProp>
      <boolProp name="TestPlan.serialize_threadgroups">false</boolProp>
      <elementProp name="TestPlan.user_defined_variables" elementType="Arguments" guiclass="ArgumentsPanel" testclass="Arguments" testname="User Defined Variables" enabled="true">
        <collectionProp name="Arguments.arguments"/>
      </elementProp>
      <stringProp name="TestPlan.user_define_classpath"></stringProp>
    </TestPlan>
    <hashTree>
      <ThreadGroup guiclass="ThreadGroupGui" testclass="ThreadGroup" testname="$($s.name)" enabled="true">
        <stringProp name="ThreadGroup.on_sample_error">continue</stringProp>
        <elementProp name="ThreadGroup.main_controller" elementType="LoopController" guiclass="LoopControlPanel" testclass="LoopController" testname="Loop Controller" enabled="true">
          <boolProp name="LoopController.continue_forever">true</boolProp>
          <stringProp name="LoopController.loops">-1</stringProp>
        </elementProp>
        <stringProp name="ThreadGroup.num_threads">$($s.threads)</stringProp>
        <stringProp name="ThreadGroup.ramp_time">$($s.ramp)</stringProp>
        <boolProp name="ThreadGroup.scheduler">true</boolProp>
        <stringProp name="ThreadGroup.duration">$($s.dur)</stringProp>
        <stringProp name="ThreadGroup.delay">0</stringProp>
      </ThreadGroup>
      <hashTree>
        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="$($s.name)" enabled="true">
          <elementProp name="HTTPsampler.Arguments" elementType="Arguments" guiclass="HTTPArgumentsPanel" testclass="Arguments" testname="User Defined Variables" enabled="true">
            <collectionProp name="Arguments.arguments"/>
          </elementProp>
          <stringProp name="HTTPSampler.domain">127.0.0.1</stringProp>
          <stringProp name="HTTPSampler.port">$($s.port)</stringProp>
          <stringProp name="HTTPSampler.protocol">http</stringProp>
          <stringProp name="HTTPSampler.contentEncoding">UTF-8</stringProp>
          <stringProp name="HTTPSampler.path">$reqPath</stringProp>
          <stringProp name="HTTPSampler.method">$($s.method)</stringProp>
          <boolProp name="HTTPSampler.follow_redirects">false</boolProp>
          <boolProp name="HTTPSampler.auto_redirects">false</boolProp>
          <boolProp name="HTTPSampler.use_keepalive">true</boolProp>
          <boolProp name="HTTPSampler.DO_MULTIPART_POST">false</boolProp>
          <stringProp name="HTTPSampler.embedded_url_re"></stringProp>
          <stringProp name="HTTPSampler.connect_timeout">10000</stringProp>
          <stringProp name="HTTPSampler.response_timeout">30000</stringProp>
        </HTTPSamplerProxy>
        <hashTree/>
$assertBlock      </hashTree>
    </hashTree>
  </hashTree>
</jmeterTestPlan>
"@
    $file = Join-Path $planDir "$($s.id).jmx"
    [IO.File]::WriteAllText($file, $xml, (New-Object Text.UTF8Encoding($false)))
    Write-Output "generated: $file"
}

foreach ($s in $scenes) { New-Jmx $s }
