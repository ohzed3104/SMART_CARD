param([int]$ApiPort = 8081, [int]$WebPort = 5173)
$runtime = Join-Path $PSScriptRoot '.demo-runtime'
foreach ($name in 'web','api') {
    $pidFile = Join-Path $runtime "$name.pid"
    if (Test-Path $pidFile) {
        $id = [int](Get-Content $pidFile)
        & taskkill /PID $id /T /F 2>$null | Out-Null
        Stop-Process -Id $id -Force -ErrorAction SilentlyContinue
        Remove-Item $pidFile -Force -ErrorAction SilentlyContinue
        Write-Host "Đã dừng $name process ($id)."
    }
}
foreach ($port in $WebPort, $ApiPort) {
    $conns = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    foreach ($c in $conns) {
        if ($c.OwningProcess -gt 0) {
            & taskkill /PID $c.OwningProcess /T /F 2>$null | Out-Null
            Write-Host "Đã giải phóng cổng $port (PID $($c.OwningProcess))."
        }
    }
}
