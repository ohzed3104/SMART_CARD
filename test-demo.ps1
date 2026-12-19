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

# 4. Reset card, verify Structured Card ID, & Staff Anti-Mistake Top-Up flow
$reset = Invoke-RestMethod -Method Post -Uri "$base/api/card/reset" -Headers $ah -ContentType 'application/json'
if ($reset.cardId -notmatch '^RS\d{2}\d{8}\d{4}$') { throw "Structured Card ID không đúng định dạng: $($reset.cardId)" }
$challenge = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/challenge" -Headers $sh -Body (@{ cardId=$reset.cardId; amount=40000; paymentMethod='CASH'; note='Smoke test' } | ConvertTo-Json) -ContentType 'application/json'
$wrongBlocked = $false
try { Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $sh -Body (@{ challengeId=$challenge.challengeId; confirmCode='NAP-0000'; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json' | Out-Null } catch { $wrongBlocked = $true }
if (-not $wrongBlocked) { throw 'Mã xác nhận sai vẫn được chấp nhận!' }
$credit = Invoke-RestMethod -Method Post -Uri "$base/api/staff/topup/confirm" -Headers $sh -Body (@{ challengeId=$challenge.challengeId; confirmCode=$challenge.code; cardId=$reset.cardId; amount=40000 } | ConvertTo-Json) -ContentType 'application/json'
$debit  = Invoke-RestMethod -Method Post -Uri "$base/api/card/debit" -Headers $sh -Body (@{ cardId=$reset.cardId; amount=15000; eligibleAmount=15000 } | ConvertTo-Json) -ContentType 'application/json'
$redeem = Invoke-RestMethod -Method Post -Uri "$base/api/card/redeem" -Headers $sh -Body (@{ cardId=$reset.cardId; serviceId=1 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[POS]    id={0}  topup={1}  afterDebit={2}(pts={3})  afterRedeemPts={4}" -f $reset.cardId, $credit.balance, $debit.balance, $debit.points, $redeem.points)

# 5. Envelope Encryption (0x23) + Overwrite Profile (0x22) Diff + Admin Unblock (0x14) Key Recovery
$crypto1 = Invoke-RestMethod "$base/api/lab/crypto?cardId=$($reset.cardId)" -Headers $ah
if (-not $crypto1.wrappedMkUserHex -or -not $crypto1.wrappedMkAdminHex -or -not $crypto1.profileIvHex) {
    throw 'INS 0x23 INSPECT_CRYPTO thiếu trường ciphertext!'
}
$overwrite = Invoke-RestMethod -Method Post -Uri "$base/api/admin/profile" -Headers $ah -Body (@{ cardId=$reset.cardId; name='Nguyen Minh Anh VIP'; tier=1 } | ConvertTo-Json) -ContentType 'application/json; charset=utf-8'
if ($overwrite.cryptoBefore.profileIvHex -eq $overwrite.cryptoAfter.profileIvHex) {
    throw 'Ghi đè hồ sơ (0x22) phải sinh profileIV mới!'
}
# Lock PIN (3 wrong tries) -> Admin Unblock (0x14) -> wrappedMkUser must rotate while profile stays intact!
for ($i = 0; $i -lt 3; $i++) {
    try { Invoke-RestMethod -Method Post -Uri "$base/api/card/debit" -Headers $sh -Body (@{ cardId=$reset.cardId; amount=1000; eligibleAmount=1000; pin='000000' } | ConvertTo-Json) -ContentType 'application/json' | Out-Null } catch {}
}
$unblocked = Invoke-RestMethod -Method Post -Uri "$base/api/admin/unblock-pin" -Headers $ah -Body (@{ cardId=$reset.cardId } | ConvertTo-Json) -ContentType 'application/json'
$crypto2 = Invoke-RestMethod "$base/api/lab/crypto?cardId=$($reset.cardId)" -Headers $ah
if ($unblocked.pinLocked -or $unblocked.name -ne 'Nguyen Minh Anh VIP') { throw "Admin Unblock không giải mã lại được hồ sơ khách (got '$($unblocked.name)')!" }
if ($crypto2.wrappedMkUserHex -eq $crypto1.wrappedMkUserHex) { throw 'Admin Unblock (0x14) phải re-wrap wrappedMK_User mới!' }
Write-Host ("[CRYPTO] 0x23 Snapshot OK  0x22 Overwrite IV rotated  0x14 Admin Recovery wrappedMK_User rotated OK")

# 6. Virtual Reader TCP Port (Add Port -> Real Socket 2-Way Auth -> Remove Port)
$portAdded = Invoke-RestMethod -Method Post -Uri "$base/api/lab/ports" -Headers $ah -Body (@{ port=9026; label='Quầy Test TCP'; cardId=$reset.cardId } | ConvertTo-Json) -ContentType 'application/json'
$portAuth  = Invoke-RestMethod -Method Post -Uri "$base/api/lab/ports/auth" -Headers $ah -Body (@{ port=9026 } | ConvertTo-Json) -ContentType 'application/json'
if (-not $portAuth.ok) { throw "TCP Port 9026 auth thất bại: $($portAuth.message)" }
$portRemoved = Invoke-RestMethod -Method Post -Uri "$base/api/lab/ports/remove" -Headers $ah -Body (@{ port=9026 } | ConvertTo-Json) -ContentType 'application/json'
Write-Host ("[PORT]   TCP 127.0.0.1:9026 Add -> Auth ({0}, {1}ms) -> Remove OK" -f $portAuth.cardId, $portAuth.durationMs)

# 7. Customer Self-Service Change PIN (0x13) + Booking with Branch + SePay + Lost Card + Admin Reissue
$cryptoBeforePin = Invoke-RestMethod "$base/api/lab/crypto?cardId=$($reset.cardId)" -Headers $ah
$pinChanged = Invoke-RestMethod -Method Post -Uri "$base/api/customer/change-pin" -Headers $ch -Body '{"oldPin":"654321","newPin":"112233"}' -ContentType 'application/json'
$cryptoAfterPin  = Invoke-RestMethod "$base/api/lab/crypto?cardId=$($reset.cardId)" -Headers $ah
if ($cryptoBeforePin.wrappedMkUserHex -eq $cryptoAfterPin.wrappedMkUserHex) { throw 'Customer Change PIN (0x13) phải xoay vòng wrappedMK_User!' }
# Change PIN back to 654321 for subsequent tests
Invoke-RestMethod -Method Post -Uri "$base/api/customer/change-pin" -Headers $ch -Body '{"oldPin":"112233","newPin":"654321"}' -ContentType 'application/json' | Out-Null

$bk  = Invoke-RestMethod -Method Post -Uri "$base/api/customer/bookings" -Headers $ch -Body '{"serviceIds":[1,2],"stylist":"Stylist Linh Đan","branchCode":"RS02","appointmentTime":"Ngày mai · 14:00"}' -ContentType 'application/json'
if ($bk.branchCode -ne 'RS02') { throw "Booking không lưu đúng branchCode (got $($bk.branchCode))!" }
$ord = Invoke-RestMethod -Method Post -Uri "$base/api/customer/sepay/create" -Headers $ch -Body '{"amount":100000}' -ContentType 'application/json'
$lost = Invoke-RestMethod -Method Post -Uri "$base/api/customer/report-lost" -Headers $ch -Body '{}' -ContentType 'application/json'
$reissued = Invoke-RestMethod -Method Post -Uri "$base/api/admin/cards/reissue" -Headers $ah -Body (@{ cardId=$lost.cardId; branchCode='RS02' } | ConvertTo-Json) -ContentType 'application/json'
if (-not $reissued.oldCard.revoked -or $reissued.newCard.cardId -notmatch '^RS02\d{8}\d{4}$') {
    throw "Reissue Old-vs-New không hợp lệ (oldRevoked=$($reissued.oldCard.revoked), newId=$($reissued.newCard.cardId))!"
}

# After reissue, SePay webhook for OLD pending order must credit the NEW reissued card!
$wh = Invoke-RestMethod -Method Post -Uri "$base/api/webhooks/sepay" -Headers @{'Authorization'='Apikey sepay_demo_secret_key'} -Body (@{ id='SEPAY-E2E-1'; transferType='in'; transferAmount=100000; content="CK $($ord.orderCode)" } | ConvertTo-Json) -ContentType 'application/json'
if (-not $wh.success -or $wh.balance -ne 125000) { throw "SePay sau cấp lại thẻ không cộng đúng số dư (expected 125000, got $($wh.balance))!" }
$staffOv = Invoke-RestMethod "$base/api/staff/overview" -Headers $sh
$reboundBk = $staffOv.bookings | Where-Object { $_.id -eq $bk.id } | Select-Object -First 1
if ($reboundBk.cardId -ne $reissued.newCard.cardId) { throw 'Booking không tự cập nhật cardId mới sau khi cấp lại thẻ!' }
Write-Host ("[SYNC]   Reissue {0} -> {1}  BookingRebind OK  SePayWebhook->NewCard bal={2}" -f $reissued.oldCard.cardId, $reissued.newCard.cardId, $wh.balance)

# 8. Admin Security Lab (Replay, Tamper, Network Drop + Reconcile)
$replay = Invoke-RestMethod -Method Post -Uri "$base/api/lab/replay" -Headers $ah -Body (@{ cardId=$reissued.newCard.cardId } | ConvertTo-Json) -ContentType 'application/json'
$tamper = Invoke-RestMethod -Method Post -Uri "$base/api/lab/tamper" -Headers $ah -Body (@{ cardId=$reissued.newCard.cardId } | ConvertTo-Json) -ContentType 'application/json'
$drop   = Invoke-RestMethod -Method Post -Uri "$base/api/lab/network-drop" -Headers $ah -Body (@{ cardId=$reissued.newCard.cardId; amount=10000 } | ConvertTo-Json) -ContentType 'application/json'
$rec    = Invoke-RestMethod -Method Post -Uri "$base/api/lab/reconcile" -Headers $ah -Body (@{ cardId=$reissued.newCard.cardId } | ConvertTo-Json) -ContentType 'application/json'
if (-not ($replay.passed -and $tamper.passed -and $rec.passed)) { throw 'Security Lab failed!' }
Write-Host ("[LAB]    replay={0}  tamper={1}  reconcile={2}  bal={3}" -f $replay.statusWord, $tamper.statusWord, $rec.statusWord, $rec.card.balance)

Write-Host "`nALL PRODUCTION RBAC, CRYPTO, TCP PORT, SYNC, SEPAY & LAB TESTS PASS!" -ForegroundColor Green
