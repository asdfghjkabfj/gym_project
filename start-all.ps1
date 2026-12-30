# 一键启动 gym 项目（网关 + 四个服务 + 后台页面）
# 用法：右键「使用 PowerShell 运行」，或在仓库根目录执行  .\start-all.ps1
# 前提：Nacos（8848）、MySQL（3306）、Seata TC（9091）、Redis（6379）已经开着（Redis 这一段会顺手帮你起）。

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$java = 'E:\jdk17\bin\java.exe'
$logDir = Join-Path $root 'logs'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

# 模块 jar 与端口
$apps = @(
    @{ name = 'gym-member';  jar = 'gym-member\target\gym-member-1.0-SNAPSHOT.jar';   port = 8071 },
    @{ name = 'gym-course';  jar = 'gym-course\target\gym-course-1.0-SNAPSHOT.jar';   port = 8081 },
    @{ name = 'gym-shop';    jar = 'gym-shop\target\gym-shop-1.0-SNAPSHOT.jar';       port = 8082 },
    @{ name = 'gym-order';   jar = 'gym-order\target\gym-order-1.0-SNAPSHOT.jar';     port = 8091 },
    @{ name = 'gym-training'; jar = 'gym-training\target\gym-training-1.0-SNAPSHOT.jar'; port = 8083 },
    @{ name = 'gym-ai'; jar = 'gym-ai\target\gym-ai-1.0-SNAPSHOT.jar'; port = 8084 },
    @{ name = 'gym-gateway'; jar = 'gym-gateway\target\gym-gateway-1.0-SNAPSHOT.jar'; port = 7000 }
)

# Redis：课程/商品缓存和下单防重都要用，没起就拉起来
if (-not (Get-NetTCPConnection -LocalPort 6379 -State Listen -ErrorAction SilentlyContinue)) {
    $redisExe = 'D:\work\Redis-x64-3.2.100\redis-server.exe'
    if (Test-Path $redisExe) {
        Start-Process $redisExe -WorkingDirectory (Split-Path $redisExe) -WindowStyle Hidden
        Write-Host '[启动中] Redis 6379'
        Start-Sleep -Seconds 2
    } else {
        Write-Host '[警告] 没找到 redis-server.exe，缓存相关功能会降级查库' -ForegroundColor Yellow
    }
}
foreach ($a in $apps) {
    $jar = Join-Path $root $a.jar
    if (-not (Test-Path $jar)) {
        Write-Host "[跳过] $($a.name) 还没打包，先执行 mvn package" -ForegroundColor Yellow
        continue
    }
    $busy = Get-NetTCPConnection -LocalPort $a.port -State Listen -ErrorAction SilentlyContinue
    if ($busy) {
        Write-Host "[已运行] $($a.name) 端口 $($a.port)" -ForegroundColor DarkGray
        continue
    }
    Start-Process $java -ArgumentList '-jar', $jar `
        -WorkingDirectory (Split-Path $jar) `
        -RedirectStandardOutput (Join-Path $logDir "$($a.name).out") `
        -RedirectStandardError  (Join-Path $logDir "$($a.name).err") `
        -WindowStyle Hidden
    Write-Host "[启动中] $($a.name) 端口 $($a.port)"
    Start-Sleep -Seconds 6
}

# 后台页面（纯静态，用 node 起个 8088 的静态服务器）
$node = 'C:\Program Files\nodejs\node.exe'
if (-not (Test-Path $node)) { $node = 'node' }
if (-not (Get-NetTCPConnection -LocalPort 8088 -State Listen -ErrorAction SilentlyContinue)) {
    Start-Process $node -ArgumentList 'serve.js' -WorkingDirectory (Join-Path $root 'gym-admin') `
        -RedirectStandardOutput (Join-Path $logDir 'admin.out') `
        -RedirectStandardError  (Join-Path $logDir 'admin.err') -WindowStyle Hidden
    Write-Host "[启动中] 后台页面 http://localhost:8088"
}

# 移动端页面（同样是纯静态，端口 8089）
if (-not (Get-NetTCPConnection -LocalPort 8089 -State Listen -ErrorAction SilentlyContinue)) {
    Start-Process $node -ArgumentList 'serve.js' -WorkingDirectory (Join-Path $root 'gym-mobile') `
        -RedirectStandardOutput (Join-Path $logDir 'mobile.out') `
        -RedirectStandardError  (Join-Path $logDir 'mobile.err') -WindowStyle Hidden
    Write-Host "[启动中] 移动端页面 http://localhost:8089"
}

Start-Sleep -Seconds 25
Write-Host ''
Write-Host '端口检查：' -ForegroundColor Cyan
foreach ($p in 7000, 8071, 8081, 8082, 8091, 8083, 8084, 8088, 8089) {
    $ok = [bool](Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue)
    Write-Host ("  {0} : {1}" -f $p, $(if ($ok) { 'OK' } else { '未监听' }))
}
Write-Host ''
Write-Host 'PC 后台：http://localhost:8088' -ForegroundColor Green
Write-Host '移动端  ：http://localhost:8089' -ForegroundColor Green
Write-Host '网关接口：http://localhost:7000/api/...' -ForegroundColor Green
Write-Host 'Sentinel：http://localhost:8080（sentinel / sentinel）' -ForegroundColor Green
