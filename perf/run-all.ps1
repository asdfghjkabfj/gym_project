$ErrorActionPreference = 'Continue'
$jm   = 'D:\work\apache-jmeter-5.2.1\apache-jmeter-5.2.1\bin\jmeter.bat'
$perf = 'C:\Users\Administrator\IdeaProjects\gym_project\perf'
$progress = Join-Path $perf 'run-progress.txt'

$scenes = 'S1-course-list','S2-product-list','S3-order-page','S4-card-recharge','S5-seata-booking','S6-gateway-course'

"[$(Get-Date -Format 'HH:mm:ss')] START ALL" | Set-Content -LiteralPath $progress -Encoding ASCII
foreach ($id in $scenes) {
    $jtl = Join-Path $perf "results\$($id).jtl"
    $rep = Join-Path $perf "results\$($id)-report"
    $log = Join-Path $perf "results\$($id).log"
    $con = Join-Path $perf "results\$($id).console.txt"
    $jmx = Join-Path $perf "plans\$($id).jmx"
    Remove-Item $jtl -Force -ErrorAction SilentlyContinue
    if (Test-Path $rep) { Remove-Item $rep -Recurse -Force }
    "[$(Get-Date -Format 'HH:mm:ss')] START $id" | Add-Content -LiteralPath $progress -Encoding ASCII
    & $jm -n -t $jmx -l $jtl -j $log -e -o $rep 2>&1 | Out-File $con -Encoding UTF8
    $n = 0
    if (Test-Path $jtl) { $n = (Get-Content -LiteralPath $jtl -Encoding UTF8 | Measure-Object).Count - 1 }
    "[$(Get-Date -Format 'HH:mm:ss')] DONE $id samples=$n" | Add-Content -LiteralPath $progress -Encoding ASCII
}
"[$(Get-Date -Format 'HH:mm:ss')] ALL DONE" | Add-Content -LiteralPath $progress -Encoding ASCII
