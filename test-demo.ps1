param([int]$ApiPort = 8081)
$ErrorActionPreference = 'Stop'
$base = "http://127.0.0.1:$ApiPort"
Write-Host "Kiểm tra backend $base" -ForegroundColor Cyan
$health = Invoke-RestMethod "$base/api/health" -TimeoutSec 3
if (-not $health.ok) { throw 'Health check thất bại.' }
Write-Host ("[HEALTH] mode={0}  mirror={1}" -f $health.mode, $health.mirrorStatus)

# 1. Login STAFF & ADMIN
$staff = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -Body '{"username":"staff01","password":"1234"}' -ContentType 'application/json'
$admin = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -Body '{"username":"admin","password":"admin123"}' -ContentType 'application/json'
$staffHeaders = @{ 'X-Session-Token' = $staff.token }
$adminHeaders = @{ 'X-Session-Token' = $admin.token }
Write-Host ("[AUTH]   staff={0}({1})  admin={2}({3})" -f $staff.username, $staff.role, $admin.username, $admin.role)

# 2. Verify RBAC: STAFF calling Admin API must fail with 403
$rbacBlocked = $false
try {
    Invoke-RestMethod -Method Post -Uri "$base/api/admin/cards/issue" -Headers $staffHeaders -Body '{"name":"Illegal","tier":0}' -ContentType 'application/json' | Out-Null
} catch {
    if ($_.Exception.Response.StatusCode.value__ -eq 403) { $rbacBlocked = $true }
}
if (-not $rbacBlocked) { throw 'RBAC thất bại: STAFF không bị chặn 403 khi gọi API Admin!' }
Write-Host "[RBAC]   STAFF gọi /api/admin/cards/issue bị chặn 403 OK"

# 3. Reset & Anti-mistake Top-Up flow
$reset = Invoke-RestMethod -Method Post -Uri "$base/api/card/reset" -Headers $adminHeaders -ContentType 'application/json'
Write-Host ("[RESET]  card={0}  balance={1}  points={2}  tx={3}" -f $reset.cardId.Substring(0,8), $reset.balance, $reset.points, $reset.transaction)

$ch = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/challenge" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId; amount=40000; paymentMethod='CASH'; note='Smoke test' } | ConvertTo-Json) -ContentType 'application/json'
$wrongCodeBlocked = $false
try {
    Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $staffHeaders -Body (@{ challengeId=$ch.challengeId; confirmCode='NAP-0000'; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json' | Out-Null
} catch { $wrongCodeBlocked = $true }
if (-not $wrongCodeBlocked) { throw 'Mã xác nhận sai vẫn được chấp nhận!' }

$credit = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $staffHeaders -Body (@{ challengeId=$ch.challengeId; confirmCode=$ch.code; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[TOPUP]  code={0}  balance={1}  points={2}" -f $ch.code, $credit.balance, $credit.points)

# 4. Debit & Redeem
$debit = Invoke-RestMethod -Method Post -Uri "$base/api/card/debit" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId; amount=15000; eligibleAmount=15000 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[DEBIT]  balance={0}  points={1}" -f $debit.balance, $debit.points)
$redeem = Invoke-RestMethod -Method Post -Uri "$base/api/card/redeem" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId; serviceId=1 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[REDEEM] balance={0}  points={1}" -f $redeem.balance, $redeem.points)

# 5. Security Lab: Replay, Tamper, Network Drop + Admin Reconcile
$replay = Invoke-RestMethod -Method Post -Uri "$base/api/lab/replay" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId } | ConvertTo-Json) -ContentType 'application/json'
$tamper = Invoke-RestMethod -Method Post -Uri "$base/api/lab/tamper" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId } | ConvertTo-Json) -ContentType 'application/json'
if (-not $replay.passed -or -not $tamper.passed) { throw 'Security Lab Replay/Tamper failed!' }
Write-Host ("[LAB]    replay={0}  tamper={1}" -f $replay.statusWord, $tamper.statusWord)

$drop = Invoke-RestMethod -Method Post -Uri "$base/api/lab/network-drop" -Headers $staffHeaders -Body (@{ cardId=$reset.cardId; amount=10000 } | ConvertTo-Json) -ContentType 'application/json'
$rec = Invoke-RestMethod -Method Post -Uri "$base/api/lab/reconcile" -Headers $adminHeaders -Body (@{ cardId=$reset.cardId } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[LAB]    drop={0}  reconcile={1}  balance={2}" -f $drop.statusWord, $rec.statusWord, $rec.card.balance)

# 6. Admin Multi-card Issue & Re-issue
$issued = Invoke-RestMethod -Method Post -Uri "$base/api/admin/cards/issue" -Headers $adminHeaders -Body '{"name":"Le Hoang Nam","tier":2,"limit":1000000,"pin":"654321"}' -ContentType 'application/json'
Write-Host ("[ISSUE]  name={0}  tier={1}  card={2}" -f $issued.name, $issued.tier, $issued.cardId.Substring(0,8))

$ov = Invoke-RestMethod "$base/api/database/overview"
Write-Host ("[AUDIT]  cards={0}  txLogs={1}  staffTopups={2}" -f $ov.cards.Count, $ov.transactions.Count, $ov.stats.staffTopups.Count)
Write-Host "`nAll E2E Smoke & RBAC tests PASS!" -ForegroundColor Green
