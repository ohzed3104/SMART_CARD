param([int]$ApiPort = 8081)
$ErrorActionPreference = 'Stop'
$base = "http://127.0.0.1:$ApiPort"
Write-Host "Kiểm tra backend $base" -ForegroundColor Cyan
$health = Invoke-RestMethod "$base/api/health" -TimeoutSec 3
if (-not $health.ok) { throw 'Health check thất bại.' }
$reset = Invoke-RestMethod -Method Post -Uri "$base/api/card/reset" -ContentType 'application/json'
Write-Host ("[RESET]  balance={0}  points={1}  tx={2}" -f $reset.balance, $reset.points, $reset.transaction)
$credit = Invoke-RestMethod -Method Post -Uri "$base/api/card/credit" -Body '{"amount":40000}' -ContentType 'application/json'
Write-Host ("[CREDIT] balance={0}  points={1}" -f $credit.balance, $credit.points)
$debit = Invoke-RestMethod -Method Post -Uri "$base/api/card/debit" -Body '{"amount":15000}' -ContentType 'application/json'
Write-Host ("[DEBIT]  balance={0}  points={1}" -f $debit.balance, $debit.points)
$redeem = Invoke-RestMethod -Method Post -Uri "$base/api/card/redeem" -ContentType 'application/json'
Write-Host ("[REDEEM] balance={0}  points={1}" -f $redeem.balance, $redeem.points)
$state = Invoke-RestMethod "$base/api/card/state"
Write-Host ("[STATE]  card={0}  name={1}" -f $state.cardId, $state.name)
Write-Host "`nSmoke test OK." -ForegroundColor Green
