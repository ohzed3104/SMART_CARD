param([int]$ApiPort = 8081)
$ErrorActionPreference = 'Stop'
$base = "http://127.0.0.1:$ApiPort"
Write-Host "Kiểm tra toàn diện Rosé Hair Salon API ($base)" -ForegroundColor Cyan

$health = Invoke-RestMethod "$base/api/health" -TimeoutSec 3
if (-not $health.ok) { throw 'Health check thất bại.' }
Write-Host ("[HEALTH] mode={0}  mirror={1}" -f $health.mode, $health.mirrorStatus)

# 1. Unauthenticated must get 401 on protected card & admin endpoints
$unauth401 = $false
try { Invoke-RestMethod "$base/api/card/state" | Out-Null } catch { if ($_.Exception.Response.StatusCode.value__ -eq 401) { $unauth401 = $true } }
if (-not $unauth401) { throw 'Bảo mật thất bại: /api/card/state không chặn 401 khi thiếu token!' }
Write-Host "[AUTH]   Unauthenticated -> 401 OK"

# 2. Login 3 roles: CUSTOMER, STAFF, ADMIN
$staff = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -Body '{"username":"staff01","password":"1234"}' -ContentType 'application/json'
$admin = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -Body '{"username":"admin","password":"admin123"}' -ContentType 'application/json'
$cust  = Invoke-RestMethod -Method Post -Uri "$base/api/customer/login" -Body '{"phone":"0901234567","password":"123456"}' -ContentType 'application/json'
$sh = @{ 'X-Session-Token' = $staff.token }
$ah = @{ 'X-Session-Token' = $admin.token }
$ch = @{ 'X-Session-Token' = $cust.token }
Write-Host ("[LOGIN]  staff={0}  admin={1}  customer={2}" -f $staff.username, $admin.username, $cust.phone)

# 3. Verify strict 3-role RBAC (403 Forbidden)
$cBlockedStaff = $false; try { Invoke-RestMethod "$base/api/staff/overview" -Headers $ch | Out-Null } catch { if ($_.Exception.Response.StatusCode.value__ -eq 403) { $cBlockedStaff = $true } }
$sBlockedAdmin = $false; try { Invoke-RestMethod "$base/api/admin/overview" -Headers $sh | Out-Null } catch { if ($_.Exception.Response.StatusCode.value__ -eq 403) { $sBlockedAdmin = $true } }
$sBlockedLab   = $false; try { Invoke-RestMethod -Method Post -Uri "$base/api/lab/replay" -Headers $sh -Body '{}' -ContentType 'application/json' | Out-Null } catch { if ($_.Exception.Response.StatusCode.value__ -eq 403) { $sBlockedLab = $true } }
if (-not ($cBlockedStaff -and $sBlockedAdmin -and $sBlockedLab)) { throw 'RBAC 403 check failed!' }
Write-Host "[RBAC]   Customer->Staff 403, Staff->Admin 403, Staff->Lab 403 OK"

# 4. Reset card & Staff Anti-Mistake Top-Up flow
$reset = Invoke-RestMethod -Method Post -Uri "$base/api/card/reset" -Headers $ah -ContentType 'application/json'
$challenge = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/challenge" -Headers $sh -Body (@{ cardId=$reset.cardId; amount=40000; paymentMethod='CASH'; note='Smoke test' } | ConvertTo-Json) -ContentType 'application/json'
$wrongBlocked = $false
try { Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $sh -Body (@{ challengeId=$challenge.challengeId; confirmCode='NAP-0000'; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json' | Out-Null } catch { $wrongBlocked = $true }
if (-not $wrongBlocked) { throw 'Mã xác nhận sai vẫn được chấp nhận!' }
$credit = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $sh -Body (@{ challengeId=$challenge.challengeId; confirmCode=$challenge.code; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json'
$debit  = Invoke-RestMethod -Method Post -Uri "$base/api/card/debit" -Headers $sh -Body (@{ cardId=$reset.cardId; amount=15000; eligibleAmount=15000 } | ConvertTo-Json) -ContentType 'application/json'
$redeem = Invoke-RestMethod -Method Post -Uri "$base/api/card/redeem" -Headers $sh -Body (@{ cardId=$reset.cardId; serviceId=1 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[POS]    topup={0}  afterDebit={1}(pts={2})  afterRedeemPts={3}" -f $credit.balance, $debit.balance, $debit.points, $redeem.points)

# 5. Customer Booking + SePay + Lost Card + Admin Reissue Rebind check!
$bk  = Invoke-RestMethod -Method Post -Uri "$base/api/customer/bookings" -Headers $ch -Body '{"serviceIds":[1,2],"stylist":"Stylist Linh Đan","appointmentTime":"Ngày mai · 14:00"}' -ContentType 'application/json'
$ord = Invoke-RestMethod -Method Post -Uri "$base/api/customer/sepay/create" -Headers $ch -Body '{"amount":100000}' -ContentType 'application/json'
$lost = Invoke-RestMethod -Method Post -Uri "$base/api/customer/report-lost" -Headers $ch -Body '{}' -ContentType 'application/json'
$reissued = Invoke-RestMethod -Method Post -Uri "$base/api/admin/cards/reissue" -Headers $ah -Body (@{ cardId=$lost.cardId } | ConvertTo-Json) -ContentType 'application/json'

# After reissue, SePay webhook for OLD pending order must credit the NEW reissued card!
$wh = Invoke-RestMethod -Method Post -Uri "$base/api/webhooks/sepay" -Headers @{'Authorization'='Apikey sepay_demo_secret_key'} -Body (@{ id='SEPAY-E2E-1'; transferType='in'; transferAmount=100000; content="CK $($ord.orderCode)" } | ConvertTo-Json) -ContentType 'application/json'
if (-not $wh.success -or $wh.balance -ne 125000) { throw "SePay sau cấp lại thẻ không cộng đúng số dư (expected 125000, got $($wh.balance))!" }
$staffOv = Invoke-RestMethod "$base/api/staff/overview" -Headers $sh
$reboundBk = $staffOv.bookings | Where-Object { $_.id -eq $bk.id } | Select-Object -First 1
if ($reboundBk.cardId -ne $reissued.cardId) { throw 'Booking không tự cập nhật cardId mới sau khi cấp lại thẻ!' }
Write-Host ("[SYNC]   Reissue->BookingRebind OK  SePayWebhook->NewCard bal={0}" -f $wh.balance)

# 6. Admin Security Lab (Replay, Tamper, Network Drop + Reconcile)
$replay = Invoke-RestMethod -Method Post -Uri "$base/api/lab/replay" -Headers $ah -Body (@{ cardId=$reissued.cardId } | ConvertTo-Json) -ContentType 'application/json'
$tamper = Invoke-RestMethod -Method Post -Uri "$base/api/lab/tamper" -Headers $ah -Body (@{ cardId=$reissued.cardId } | ConvertTo-Json) -ContentType 'application/json'
$drop   = Invoke-RestMethod -Method Post -Uri "$base/api/lab/network-drop" -Headers $ah -Body (@{ cardId=$reissued.cardId; amount=10000 } | ConvertTo-Json) -ContentType 'application/json'
$rec    = Invoke-RestMethod -Method Post -Uri "$base/api/lab/reconcile" -Headers $ah -Body (@{ cardId=$reissued.cardId } | ConvertTo-Json) -ContentType 'application/json'
if (-not ($replay.passed -and $tamper.passed -and $rec.passed)) { throw 'Security Lab failed!' }
Write-Host ("[LAB]    replay={0}  tamper={1}  reconcile={2}  bal={3}" -f $replay.statusWord, $tamper.statusWord, $rec.statusWord, $rec.card.balance)

Write-Host "`nALL PRODUCTION RBAC, SYNC, SEPAY & LAB TESTS PASS!" -ForegroundColor Green
