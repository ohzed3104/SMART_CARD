# Rosé Hair Salon — Hệ thống Thẻ Thông Minh Java Card (Web + Android + jCardSim)

Hệ thống thẻ thành viên trả trước cho salon tóc **Rosé Hair Salon**, xây dựng trên kiến trúc **Java Card Applet (`SalonApplet`) + jCardSim**, **Backend Java (`DemoServer`)**, **Web App React (Light Liquid Glass)**, **Android App (Kotlin Jetpack Compose)**, **SePay Webhook tự động**, và **PostgreSQL + Adminer**.

Bài demo chạy hoàn toàn trên máy bằng thẻ ảo jCardSim và cổng TCP đầu đọc ảo (**không cần thẻ vật lý, JCIDE hay đầu đọc PC/SC**).

---

## 1. Tính năng nổi bật

### Bảo mật lõi trên chip Java Card (`SalonApplet.java`)
- **Envelope Encryption (Mã hóa dữ liệu tĩnh trong EEPROM)**:
  - Chip tự sinh ngẫu nhiên 16 byte **Master Key (`MK`)** bằng `RandomData.ALG_SECURE_RANDOM` — **không bao giờ lưu `MK` dạng rõ**.
  - Hồ sơ khách hàng (`customerId`, `fullName`, `tier`) lưu trong EEPROM dưới dạng bản mã **`AES-128-CBC(MK, profileIV)`**.
- **Dual Key Wrapping (Bọc khóa kép)**:
  - `wrappedMK_User`: bọc `MK` bằng **`KEK_User = KDF(PIN, pinSalt)`** (SHA-256 lặp 64 vòng).
  - `wrappedMK_Admin`: bọc `MK` bằng **`KEK_Admin = AES-CMAC(adminKey, "RECOVER" || cardId)`**.
  - **Đổi PIN (`0x13`)**: giải bọc `MK` bằng PIN cũ rồi bọc lại `wrappedMK_User` bằng PIN mới + `pinSalt` mới (không cần giải mã lại toàn bộ hồ sơ).
  - **Quên PIN / Mở khóa Admin (`0x14`)**: Admin xác thực `Role 0x02`, chip tự dẫn xuất `KEK_Admin` giải bọc `wrappedMK_Admin` để khôi phục `MK` rồi bọc lại cho PIN tạm mới — **giữ nguyên toàn bộ hồ sơ mã hóa, số dư và điểm**.
  - **Kiểm tra EEPROM (`0x23 INSPECT_CRYPTO`)**: chỉ trả về `pinSalt`, `wrappedMK_User`, `wrappedMK_Admin`, `profileIV`, `encryptedProfile` (ciphertext) — tuyệt đối không lộ `MK`.
- **Secure Messaging 2 chiều (SCP03-inspired)**:
  - Handshake `0x10 GET_CHALLENGE` + `0x11 AUTH_TERMINAL`, khóa phiên tách biệt (`K_ENC`, `K_MAC`), mã hóa **AES-128-CBC**, xác thực **AES-CMAC**, bộ đếm chống phát lại (**Replay Attack → SW 6982**) và chống sửa đổi (**Tamper/MITM → SW 6982**).
- **Idempotency & Chống trừ trùng (`Wallet.java` + `WalletJournal.java`)**:
  - Ghi bền vững nguyên tử (`JCSystem.beginTransaction`), lưu giao dịch gần nhất để Retry / Admin Reconcile khi rớt mạng không bị trừ tiền 2 lần.

### Nghiệp vụ & Mô phỏng nâng cao
- **Mã thẻ cấu trúc (Structured Card ID)**: `<Mã đơn vị 4B><YYYYMMDD 8B><Số thứ tự 4B>` = 16 byte ASCII (ví dụ `RS01202612200001`, hiển thị `RS01-20261220-0001`), chọn chi nhánh (`RS01` Hà Nội, `RS02` TP.HCM, `RS03` Đà Nẵng) khi phát hành / cấp lại thẻ.
- **Đầu đọc thẻ ảo qua cổng TCP (`VirtualPortManager.java`)**: mở nhiều cổng TCP thật (`127.0.0.1:9000-9999`, mặc định `9025`), thêm/xóa cổng trực tiếp trên UI và chạy xác thực 2 chiều qua TCP Socket thật (`SELECT -> 0x10 -> 0x11`).
- **So sánh Ghi đè (`0x22`) & Cấp lại thẻ Cũ vs Mới**: hiển thị song song trước/sau ghi đè (`profileIV`, `encryptedProfile`) và so sánh thẻ cũ đã thu hồi với thẻ mới (mã thẻ, số dư chuyển sang, `wrappedMK_User` mới).
- **Phân quyền 3 vai trò chuẩn Production**:
  - **Khách hàng (Android App — Kotlin Compose)**: Đăng ký/đăng nhập SĐT, xem thẻ thành viên, số dư, điểm, lịch sử, đặt lịch dịch vụ, nạp tiền QR SePay tự động, báo mất thẻ khẩn cấp.
  - **Nhân viên quầy (`staff01` / `1234` — Web POS)**: Check-in lịch hẹn, quẹt thẻ thanh toán, đổi điểm, nạp tiền chống thao tác nhầm (mã xác nhận `NAP-XXXX`).
  - **Chủ Salon / Admin (`admin` / `admin123` — Web Admin)**: Tổng quan tài chính, quản lý khách hàng & thẻ (phát hành, ghi đè, upload ảnh, mở khóa PIN, cấp lại thẻ), đối soát nhân viên & SePay, và phân khu riêng **Kỹ thuật & Bảo mật** (Key Wrapping `0x23`, TCP Port Manager, Security Lab, APDU Trace).

---

## 2. Chạy nhanh

### Cách 1: Chạy trọn gói 1 lệnh bằng Docker (Khuyên dùng — không cần cài JDK/Maven/Node.js)

```powershell
docker compose up -d --build
```

Lệnh trên sẽ tự động build và khởi chạy đủ cả 4 dịch vụ: **PostgreSQL (`5439`) + Adminer (`5050`) + Backend Java/jCardSim (`8081`, TCP Port `9025–9030`) + Web Nginx (`5173`)**.

Dừng Docker:
```powershell
docker compose down
```

### Cách 2: Chạy trực tiếp trên Windows PowerShell (Dev mode)

```powershell
.\check-env.ps1
.\start-demo.ps1
```

Truy cập:
- **Web App (Light Liquid Glass):** http://localhost:5173
- **API Health:** http://localhost:8081/api/health
- **Adminer (xem DB PostgreSQL khi chạy Docker):** http://localhost:5050 (`System: PostgreSQL`, `Server: postgres`, `User: salon`, `Pass: salon_demo`, `DB: salon`)

Tài khoản mẫu:
- **Nhân viên POS:** `staff01` / `1234`
- **Chủ Salon (Admin):** `admin` / `admin123`
- **Khách hàng (Android App):** `0901234567` / `123456` (PIN thẻ mặc định: `654321`)

Dừng toàn bộ dịch vụ:
```powershell
.\stop-demo.ps1
```

---

## 3. Kiểm thử tự động

1. **Java Card Applet + jCardSim Smoke Test:**
```powershell
.\build.ps1 -Test
```
Kết quả cuối cần có: `PASS: demo jCardSim` và `BUILD SUCCESS`.

2. **Full E2E API Test (RBAC, Structured ID, Envelope Encryption 0x23/0x22/0x14, TCP Port 9026, Reissue Rebind, SePay Webhook, Security Lab):**
```powershell
.\test-demo.ps1
```

3. **Frontend TypeScript & Production Build:**
```powershell
cd frontend
npm install
npx tsc --noEmit
npm run build
```

4. **Android App Debug APK:**
```powershell
cd android-app
.\gradlew.bat assembleDebug --no-daemon
```
File APK xuất ra tại `android-app/app/build/outputs/apk/debug/app-debug.apk`.

---

## 4. Kiến trúc tổng thể

```text
Android App (Kotlin Compose) ──┐
                               ├──► DemoServer (Java HTTP :8081)
Web App (React + Vite :5173) ──┘        │
                                        ├──► CardFleetService ──► SecureCard (AES-CBC + AES-CMAC)
                                        │                           │
                                        │                           ▼
                                        │                     SalonApplet (jCardSim)
                                        │                     ├─ Envelope Encryption (MK + KDF(PIN))
                                        │                     ├─ Dual Key Wrapping (User / Admin)
                                        │                     └─ Wallet (Balance, Points, Idempotency)
                                        │
                                        ├──► VirtualPortManager (TCP 127.0.0.1:9025+)
                                        ├──► CustomerPortalService (Booking + SePay Webhook)
                                        └──► PostgresMirror (PostgreSQL :5439 / In-Memory Fallback)
```

---

## 5. Bản đồ đọc mã nguồn

1. [SalonApplet.java](src/main/java/salon/card/SalonApplet.java) — Java Card Applet, Envelope Encryption, Dual Key Wrapping, APDU `0x10..0x33`.
2. [Wallet.java](src/main/java/salon/card/Wallet.java) — Số dư, tích điểm, hạn mức và chống trừ trùng.
3. [SecureCard.java](src/main/java/salon/terminal/SecureCard.java) — Handshake 2 chiều, dẫn xuất khóa, AES-CBC & AES-CMAC.
4. [CardFleetService.java](src/main/java/salon/terminal/CardFleetService.java) — Quản lý đa thẻ ảo, Structured Card ID, Overwrite/Reissue diff, Security Lab.
5. [VirtualPortManager.java](src/main/java/salon/terminal/VirtualPortManager.java) — Đầu đọc thẻ ảo qua TCP ServerSocket (`Add Port`).
6. [DemoServer.java](src/main/java/salon/terminal/DemoServer.java) — REST API, phân quyền 3 vai trò, SePay Webhook.
7. [SimulatorSmoke.java](src/test/java/salon/terminal/SimulatorSmoke.java) — Kiểm thử tự động kịch bản jCardSim.
8. [frontend/src/main.tsx](frontend/src/main.tsx) & [frontend/src/style.css](frontend/src/style.css) — Giao diện Web Light Liquid Glass.
9. [android-app/app/src/main/java/vn/rosesalon/member/](android-app/app/src/main/java/vn/rosesalon/member/) — Ứng dụng Android cho khách hàng.
10. [DAC_TA_JAVA_CARD.md](DAC_TA_JAVA_CARD.md) & [DEMO_SCRIPT.md](DEMO_SCRIPT.md) — Đặc tả kỹ thuật APDU và kịch bản thuyết trình.
