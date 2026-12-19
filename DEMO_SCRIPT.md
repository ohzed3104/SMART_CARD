# Kịch bản thuyết trình & Demo — Rosé Hair Salon

## 1. Chuẩn bị trước buổi demo

Mở PowerShell tại thư mục gốc dự án:

```powershell
# (Tùy chọn) Bật PostgreSQL + Adminer để xem DB trực quan
docker compose up -d

# Khởi động Backend (8081) + Web (5173)
.\start-demo.ps1
```

Mở sẵn các màn hình:
- **Web App (Light Liquid Glass):** http://localhost:5173
- **Adminer (PostgreSQL UI, nếu chạy Docker):** http://localhost:5050
- **Android Emulator / Điện thoại:** Cài `android-app/app/build/outputs/apk/debug/app-debug.apk` (đăng nhập `0901234567` / `123456`).

---

## 2. Kịch bản trình bày theo 5 phần (khớp 100% yêu cầu giảng viên)

### Phần 1: Tổng quan & Trải nghiệm 3 vai trò (2 phút)
1. **App Android (Khách hàng)**: Đăng nhập `0901234567` / `123456` → xem thẻ thành viên có **Mã thẻ cấu trúc** (`RS01-YYYYMMDD-0001`), số dư, điểm, hạng. Đặt lịch dịch vụ hoặc tạo QR nạp tiền **SePay**.
2. **Web Nhân viên POS (`staff01` / `1234`)**: Giao diện thuần nghiệp vụ quầy (không có nút test/kỹ thuật).
   - Thực hiện **Nạp tiền chống thao tác nhầm** (hệ thống sinh mã `NAP-XXXX` bắt buộc nhân viên nhập xác nhận trước khi gửi APDU `0x31`).
   - Chọn dịch vụ từ menu hoặc check-in lịch hẹn từ App → **Thanh toán (`0x32`)** → số dư giảm, điểm tự động tăng trên chip.

### Phần 2: Mã thẻ cấu trúc theo đơn vị, ngày, thứ tự (1 phút)
1. Đăng nhập **Admin (`admin` / `admin123`)** → vào mục **Khách hàng & Thẻ**.
2. Ở khung **Phát hành thẻ mới**, chọn chi nhánh (`RS01` Hà Nội / `RS02` TP.HCM / `RS03` Đà Nẵng) → nhấn phát hành.
3. Chỉ ra mã thẻ mới sinh tự động theo cấu trúc `<Đơn vị 4B>-<YYYYMMDD>-<STT 4B>` (16 byte ASCII nạp trực tiếp xuống chip `SalonApplet`).

### Phần 3: Envelope Encryption, Dual Key Wrapping & Quên PIN Admin mở khóa (3 phút)
1. Vào **Kỹ thuật & Bảo mật** → tab **Mã hóa & Bọc khóa (`0x23`)**.
2. Giải thích 5 trường đọc trực tiếp từ EEPROM chip:
   - `pinSalt` (16B) → kết hợp PIN qua `SHA-256` 64 vòng sinh `KEK_User`.
   - `wrappedMK_User` (16B) → Master Key (`MK`) đã bọc bằng `KEK_User`.
   - `wrappedMK_Admin` (16B) → `MK` đã bọc bằng `KEK_Admin = AES-CMAC(adminKey, "RECOVER" || cardId)`.
   - `profileIV` (16B) & `encryptedProfile` → hồ sơ khách hàng được mã hóa AES-128-CBC bằng `MK`, **không lưu bản rõ và không lưu `MK` xuống EEPROM**.
3. Nhấn **Giả lập khóa PIN (sai 3 lần → SW 6983)** → sau đó nhấn **Admin mở khóa (`0x14`)**:
   - Chỉ ra `wrappedMK_User` và `pinSalt` **đã thay đổi** (bọc lại theo PIN mới), trong khi `wrappedMK_Admin` giữ nguyên và hồ sơ mã hóa + số dư + điểm vẫn đọc lại nguyên vẹn nhờ Admin giải bọc `MK`.

### Phần 4: Ghi đè (`0x22`) & Cấp lại thẻ (So sánh Thẻ cũ vs Thẻ mới) (2 phút)
1. Quay lại **Khách hàng & Thẻ** → chọn 1 thẻ → sửa tên/hạng và nhấn **Lưu hồ sơ (`0x22`)**:
   - Màn hình hiển thị bảng **So sánh Trước / Sau ghi đè**: tên/hạng mới và `profileIV` + `encryptedProfile` xoay vòng hoàn toàn.
2. Nhấn **Cấp lại thẻ mới** (chọn chi nhánh khác, ví dụ `RS02`):
   - Màn hình hiển thị bảng **So sánh Thẻ cũ (Đã thu hồi) vs Thẻ mới (Đang hoạt động)**: mã thẻ mới `RS02-...`, số dư & điểm chuyển sang nguyên vẹn, `wrappedMK_User` hoàn toàn mới (vì thẻ mới sinh `MK` ngẫu nhiên mới).

### Phần 5: Đầu đọc thẻ ảo TCP (`Add Port`) & Security Lab (2 phút)
1. Vào **Kỹ thuật & Bảo mật** → tab **Đầu đọc ảo (Add Port) & Lab**.
2. Nhập cổng mới (ví dụ `9026`) → nhấn **Add Port** → nhấn **Xác thực 2 chiều**:
   - Hệ thống mở TCP Socket thật kết nối tới `127.0.0.1:9026` và thực hiện `SELECT -> 0x10 -> 0x11 -> SW 9000`.
3. Chạy nhanh **Replay Attack (bị chặn SW 6982)**, **Tamper/MITM (bị chặn SW 6982)**, và **Đứt mạng + Admin Đối soát (`0x30`)** không trừ trùng.
4. Mở tab **Nhật ký APDU (`APDU Trace`)** để cho giảng viên xem từng byte TX/RX và Status Word.

---

## 3. Chứng minh bằng kiểm thử tự động

Chạy trong PowerShell:

```powershell
.\build.ps1 -Test   # Kiểm thử trực tiếp SalonApplet trên jCardSim
.\test-demo.ps1     # Kiểm thử E2E toàn bộ API, Crypto, TCP Port, SePay & Lab
```

Dừng hệ thống sau khi thuyết trình:
```powershell
.\stop-demo.ps1
```
