# ============================================================
#  健身房项目 · 一键启动
#  Nacos(8848) + Seata(9091) + Sentinel(8080) + RocketMQ(9876/10911) + 网关(7000)
#  + 会员/课程/商品/订单 + PC 后台(8088) + 移动端(8089)
#
#  用法：powershell -ExecutionPolicy Bypass -File .\启动健身房.ps1
#
#  说明：
#   1. 幂等：已经活着的跳过，不杀进程、不重复起
#   2. 后端直接跑 target 下的 jar（Spring Boot 3 + JDK17 = E:\jdk17）
#   3. Nacos / Seata / Sentinel 用系统默认 JDK8（Nacos 用 JDK17 有兼容坑）
#   4. 跑完自动体检所有端口，末尾打印访问地址与账号
# ============================================================

$ErrorActionPreference = 'Continue'

$root     = $PSScriptRoot
$jdk17    = 'E:\jdk17'
$java17   = Join-Path $jdk17 'bin\java.exe'
$java8    = 'C:\Program Files\Java\jdk1.8.0_251\bin\java.exe'
$nacosDir = 'C:\Users\Administrator\nacos\nacos'
$seataDir = 'D:\work\seata\seata'
$sentinelJar = 'D:\work\sentinel-dashboard-1.8.1.jar'
$rqRoot   = 'D:\work\rocketmq-all-4.4.0-bin-release\rocketmq-all-4.4.0-bin-release'
$redisExe = 'D:\work\Redis-x64-3.2.100\redis-server.exe'
$logDir   = Join-Path $env:TEMP 'gym_logs'

New-Item -ItemType Directory -Path $logDir -Force | Out-Null
if (-not (Test-Path -LiteralPath $java8)) { $java8 = $java17 }

function Test-Port {
    param([int]$Port)
    return [bool](Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
}

function Wait-Port {
    param([int]$Port, [int]$Seconds = 60)
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-Port $Port) { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Start-Hidden {
    param([string]$File, [string[]]$ArgList, [string]$WorkDir, [string]$Name)
    $p = @{
        FilePath               = $File
        WorkingDirectory       = $WorkDir
        RedirectStandardOutput = (Join-Path $logDir ($Name + '.out'))
        RedirectStandardError  = (Join-Path $logDir ($Name + '.err'))
        WindowStyle            = 'Hidden'
    }
    # 空参数数组不能用，干脆不传这个键
    if ($ArgList -and $ArgList.Count -gt 0) { $p['ArgumentList'] = $ArgList }
    Start-Process @p | Out-Null
}

Write-Host ''
Write-Host '============================================' -ForegroundColor Cyan
Write-Host '  健身房项目 · 一键启动' -ForegroundColor Cyan
Write-Host '============================================' -ForegroundColor Cyan
Write-Host ''

# ---------- 1. MySQL ----------
if (Test-Port 3306) { Write-Host '[OK]   MySQL 3306 在线' -ForegroundColor Green }
else {
    $svc = Get-Service -Name '*mysql*' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($svc) { Start-Service -Name $svc.Name -ErrorAction SilentlyContinue; if (Wait-Port 3306 30) { Write-Host '[OK]   MySQL 已启动' -ForegroundColor Green } }
    else { Write-Host '[失败] MySQL 没起，后端连不上库' -ForegroundColor Red }
}

# ---------- 2. Redis ----------
if (Test-Port 6379) { Write-Host '[OK]   Redis 6379 在线' -ForegroundColor Green }
elseif (Test-Path -LiteralPath $redisExe) {
    Start-Hidden -File $redisExe -ArgList @() -WorkDir (Split-Path $redisExe) -Name 'redis'
    if (Wait-Port 6379 15) { Write-Host '[启动] Redis 就绪' -ForegroundColor Cyan }
    else { Write-Host '[失败] Redis 没起来' -ForegroundColor Red }
}

# ---------- 3. Nacos（服务发现，一切的前提） ----------
if (Test-Port 8848) { Write-Host '[OK]   Nacos 8848 在线' -ForegroundColor Green }
elseif (Test-Path -LiteralPath (Join-Path $nacosDir 'target\nacos-server.jar')) {
    Write-Host '[启动] Nacos（单机模式）...' -ForegroundColor Cyan
    $nacosArgs = @(
        '-Xms512m', '-Xmx512m', '-Xmn256m',
        '-Dnacos.standalone=true',
        "-Dnacos.home=$nacosDir",
        "-Dloader.path=$nacosDir\plugins,$nacosDir\plugins\health,$nacosDir\plugins\cmdb,$nacosDir\plugins\selector",
        '-jar', (Join-Path $nacosDir 'target\nacos-server.jar'),
        "--spring.config.additional-location=file:$nacosDir\conf\\",
        "--logging.config=$nacosDir\conf\nacos-logback.xml",
        '--server.max-http-header-size=524288'
    )
    Start-Hidden -File $java8 -ArgList $nacosArgs -WorkDir $nacosDir -Name 'nacos'
    if (-not (Wait-Port 8848 100)) {
        Write-Host '[失败] Nacos 没起来。常见原因：data\derby-data 或 data\protocol 被强退弄坏。' -ForegroundColor Red
        Write-Host '       处理：把这两个目录改名备份（Nacos 会自动重建，服务注册信息由各服务重新上报）' -ForegroundColor Yellow
    } else { Write-Host '[启动] Nacos 就绪' -ForegroundColor Cyan }
}

# ---------- 4. Seata TC ----------
if (Test-Port 9091) { Write-Host '[OK]   Seata 9091 在线' -ForegroundColor Green }
elseif (Test-Path -LiteralPath (Join-Path $seataDir 'bin\seata-server.bat')) {
    Write-Host '[启动] Seata TC（9091 服务端口 / 7091 控制台）...' -ForegroundColor Cyan
    Start-Process -FilePath 'cmd.exe' -ArgumentList '/c', 'call bin\seata-server.bat' -WorkingDirectory $seataDir `
        -RedirectStandardOutput (Join-Path $logDir 'seata.out') -RedirectStandardError (Join-Path $logDir 'seata.err') `
        -WindowStyle Hidden | Out-Null
    if (Wait-Port 9091 60) { Write-Host '[启动] Seata 就绪' -ForegroundColor Cyan }
    else { Write-Host '[失败] Seata 没起来，看 seata.out' -ForegroundColor Red }
}

# ---------- 5. Sentinel 控制台 ----------
if (Test-Port 8080) { Write-Host '[OK]   8080 已被占用（Sentinel 控制台或别的服务）' -ForegroundColor Green }
elseif (Test-Path -LiteralPath $sentinelJar) {
    Write-Host '[启动] Sentinel 控制台（8080，账号 sentinel/sentinel）...' -ForegroundColor Cyan
    Start-Hidden -File $java8 -ArgList @(
        '-Xms256m', '-Xmx512m', '-Dserver.port=8080',
        '-Dcsp.sentinel.dashboard.server=localhost:8080',
        '-Dproject.name=sentinel-dashboard', '-jar', $sentinelJar
    ) -WorkDir (Split-Path $sentinelJar) -Name 'sentinel'
    if (Wait-Port 8080 60) { Write-Host '[启动] Sentinel 就绪' -ForegroundColor Cyan }
    else { Write-Host '[警告] Sentinel 没起来（限流仍生效，只是看不到面板）' -ForegroundColor Yellow }
} else { Write-Host '[警告] 找不到 sentinel-dashboard jar，跳过控制台' -ForegroundColor Yellow }

# ---------- 6. RocketMQ（超时关单：NameServer 9876 + Broker 10911） ----------
if ((Test-Port 9876) -and (Test-Port 10911)) {
    Write-Host '[OK]   RocketMQ 9876/10911 在线' -ForegroundColor Green
} elseif (Test-Path -LiteralPath (Join-Path $rqRoot 'lib')) {
    $env:ROCKETMQ_HOME = $rqRoot
    $rqCp = "$rqRoot\conf;$rqRoot\lib\*"
    if (-not (Test-Port 9876)) {
        Start-Hidden -File $java8 -ArgList @(
            '-Xms96m', '-Xmx128m', '-XX:MetaspaceSize=64m', '-XX:MaxMetaspaceSize=128m',
            "-Drocketmq.home.dir=$rqRoot", '-cp', $rqCp,
            'org.apache.rocketmq.namesrv.NamesrvStartup'
        ) -WorkDir $rqRoot -Name 'rocketmq-namesrv'
        if (Wait-Port 9876 30) { Write-Host '[启动] RocketMQ NameServer 就绪' -ForegroundColor Cyan }
        else { Write-Host '[警告] RocketMQ NameServer 没起来，详见 rocketmq-namesrv.out' -ForegroundColor Yellow }
    }
    if ((Test-Port 9876) -and -not (Test-Port 10911)) {
        $brokerConf = Join-Path $root 'rocketmq\broker.conf'
        Start-Hidden -File $java8 -ArgList @(
            '-Xms256m', '-Xmx256m', '-Xmn128m', '-XX:MaxDirectMemorySize=256m',
            '-XX:MetaspaceSize=64m', '-XX:MaxMetaspaceSize=128m',
            "-Drocketmq.home.dir=$rqRoot", '-cp', $rqCp,
            'org.apache.rocketmq.broker.BrokerStartup', '-n', '127.0.0.1:9876', '-c', $brokerConf
        ) -WorkDir $rqRoot -Name 'rocketmq-broker'
        if (Wait-Port 10911 45) { Write-Host '[启动] RocketMQ Broker 就绪' -ForegroundColor Cyan }
        else { Write-Host '[警告] RocketMQ Broker 没起来，详见 rocketmq-broker.out' -ForegroundColor Yellow }
    }
} else {
    Write-Host '[警告] 找不到 RocketMQ，跳过启动（超时关单由定时任务兜底）' -ForegroundColor Yellow
}

# ---------- 7. 七个后端 ----------
$apps = @(
    @{ n = 'gym-member';  jar = 'gym-member\target\gym-member-1.0-SNAPSHOT.jar';   p = 8071 },
    @{ n = 'gym-course';  jar = 'gym-course\target\gym-course-1.0-SNAPSHOT.jar';   p = 8081 },
    @{ n = 'gym-shop';    jar = 'gym-shop\target\gym-shop-1.0-SNAPSHOT.jar';       p = 8082 },
    @{ n = 'gym-order';   jar = 'gym-order\target\gym-order-1.0-SNAPSHOT.jar';     p = 8091 },
    @{ n = 'gym-training'; jar = 'gym-training\target\gym-training-1.0-SNAPSHOT.jar'; p = 8083 },
    @{ n = 'gym-ai';      jar = 'gym-ai\target\gym-ai-1.0-SNAPSHOT.jar';           p = 8084 },
    @{ n = 'gym-gateway'; jar = 'gym-gateway\target\gym-gateway-1.0-SNAPSHOT.jar'; p = 7000 }
)

foreach ($a in $apps) {
    if (Test-Port $a.p) { Write-Host ('[跳过] {0} 已在 {1} 运行' -f $a.n, $a.p) -ForegroundColor DarkGray; continue }
    $jar = Join-Path $root $a.jar
    if (-not (Test-Path -LiteralPath $jar)) {
        Write-Host ('[跳过] {0} 没有 jar，先执行 mvn package' -f $a.n) -ForegroundColor Yellow
        continue
    }
    Start-Hidden -File $java17 -ArgList @('-jar', $jar) -WorkDir (Split-Path $jar) -Name $a.n
    Write-Host ('[启动] {0} -> {1}' -f $a.n, $a.p) -ForegroundColor Cyan
    Start-Sleep -Seconds 2
}

# ---------- 8. 两个静态页面 ----------
$node = (Get-Command node -ErrorAction SilentlyContinue).Source
if (Test-Path -LiteralPath 'C:\Program Files\nodejs\node.exe') { $node = 'C:\Program Files\nodejs\node.exe' }
$serveJs = Join-Path $root 'serve.js'

$fe = @(
    @{ n = 'PC 后台'; dir = 'gym-admin';  p = 8088 },
    @{ n = '移动端';  dir = 'gym-mobile'; p = 8089 }
)
foreach ($f in $fe) {
    if (Test-Port $f.p) { Write-Host ('[跳过] {0} 已在 {1} 运行' -f $f.n, $f.p) -ForegroundColor DarkGray; continue }
    if (-not $node) { Write-Host ('[警告] 找不到 node，无法起 {0}' -f $f.n) -ForegroundColor Yellow; continue }
    $port = [string]$f.p
    Start-Hidden -File $node -ArgList @($serveJs, $port, (Join-Path $root $f.dir)) -WorkDir (Join-Path $root $f.dir) -Name ('fe-' + $f.p)
    Write-Host ('[启动] {0} -> {1}' -f $f.n, $f.p) -ForegroundColor Cyan
}

# ---------- 9. 体检 ----------
Write-Host ''
Write-Host '等待服务就绪（最多 150 秒）...' -ForegroundColor Cyan
$checks = @(
    @{ n = 'MySQL 3306';      p = 3306 },
    @{ n = 'Redis 6379';      p = 6379 },
    @{ n = 'Nacos 8848';      p = 8848 },
    @{ n = 'Seata 9091';      p = 9091 },
    @{ n = 'Sentinel 8080';   p = 8080 },
    @{ n = 'RocketMQ NS 9876'; p = 9876 },
    @{ n = 'RocketMQ Broker 10911'; p = 10911 },
    @{ n = 'Gateway 7000';    p = 7000 },
    @{ n = 'Member 8071';     p = 8071 },
    @{ n = 'Course 8081';     p = 8081 },
    @{ n = 'Shop 8082';       p = 8082 },
    @{ n = 'Order 8091';      p = 8091 },
    @{ n = 'Training 8083';   p = 8083 },
    @{ n = 'AI 8084';         p = 8084 },
    @{ n = 'PC 后台 8088';    p = 8088 },
    @{ n = '移动端 8089';     p = 8089 }
)
$deadline = (Get-Date).AddSeconds(150)
while ((Get-Date) -lt $deadline) {
    $pending = @($checks | Where-Object { -not (Test-Port $_.p) })
    if ($pending.Count -eq 0) { break }
    Start-Sleep -Seconds 3
}

Write-Host ''
Write-Host '---------------- 体检结果 ----------------' -ForegroundColor Cyan
foreach ($c in $checks) {
    if (Test-Port $c.p) { Write-Host ('  [PASS] {0,-16} : {1}' -f $c.n, $c.p) -ForegroundColor Green }
    else                { Write-Host ('  [FAIL] {0,-16} : {1}' -f $c.n, $c.p) -ForegroundColor Red }
}

# 服务注册核对
if (Test-Port 8848) {
    try {
        $r = Invoke-WebRequest -Uri 'http://127.0.0.1:8848/nacos/v1/ns/service/list?pageNo=1&pageSize=20' -UseBasicParsing -TimeoutSec 5
        Write-Host ''
        Write-Host ('  Nacos 已注册: ' + $r.Content) -ForegroundColor DarkGray
    } catch {}
}

Write-Host ''
Write-Host '---------------- 访问地址 ----------------' -ForegroundColor Cyan
Write-Host '  PC 后台：http://localhost:8088     （店长 13800000001 / 123456）' -ForegroundColor White
Write-Host '  移动端 ：http://localhost:8089     （会员 13800000002 / 123456）' -ForegroundColor White
Write-Host '  网关   ：http://localhost:7000/api/...' -ForegroundColor White
Write-Host '  Sentinel：http://localhost:8080    （sentinel / sentinel）' -ForegroundColor White
Write-Host '  Seata 控制台：http://localhost:7091' -ForegroundColor White
Write-Host '  Nacos 控制台：http://localhost:8848/nacos' -ForegroundColor White
Write-Host ''
Write-Host ('  日志目录：{0}' -f $logDir) -ForegroundColor DarkGray
Write-Host '  注意：两个页面的 API 地址写死 http://localhost:7000，只能在电脑本机打开；手机访问要另配地址。' -ForegroundColor DarkGray
Write-Host ''
