# Đặc tả Java Card & APDU — Rosé Hair Salon (v1.0)

Tài liệu mô tả kiến trúc mật mã, vòng đời thẻ, cấu trúc mã thẻ và bảng lệnh APDU đang chạy thực tế trong `SalonApplet.java` trên môi trường jCardSim.

---

## 1. Mô hình đe dọa, Mã thẻ cấu trúc & Envelope Encryption

### 1.1. Mã thẻ cấu trúc (Structured Card ID — 16 byte ASCII)
Thay vì sinh ngẫu nhiên 16 byte hex, máy cấp thẻ sinh mã thẻ có cấu trúc:
```text
<UnitCode 4B><YYYYMMDD 8B><Sequence 4B>
Ví dụ: RS01202612200001  (hiển thị: RS01-20261220-0001)
```
- `UnitCode` (4 byte): mã chi nhánh (`RS01` Hà Nội, `RS02` TP.HCM, `RS03` Đà Nẵng).
- `YYYYMMDD` (8 byte): ngày phát hành thẻ.
- `Sequence` (4 byte): số thứ tự tăng dần (`0001..9999`), đảm bảo duy nhất và dễ tra cứu/đối soát.
- Mã thẻ đúng 16 byte ASCII, tương thích hoàn toàn với trường `cardId[16]` trong `SELECT` và KDF dẫn xuất khóa vai trò.

### 1.2. Bảo vệ dữ liệu tĩnh (Envelope Encryption) & Bọc khóa kép (Dual Key Wrapping)
- **Tạo khóa dữ liệu (`MK`)**: Khi `INIT_PROFILE (0x20)`, chip tự sinh ngẫu nhiên **Master Key (`MK`, 16 byte)** bằng `RandomData.ALG_SECURE_RANDOM`. `MK` **chỉ tồn tại tạm thời trong RAM (`CLEAR_ON_DESELECT`)**, tuyệt đối không lưu dạng rõ xuống EEPROM.
- **Mã hóa hồ sơ khách hàng**: Hồ sơ (`customerId 8B || nameLen 1B || name 1..64B || tier 1B`) được đệm 0 lên bội số 16 byte (80 byte) và mã hóa bằng **`AES-128-CBC(MK, profileIV)`** trước khi ghi vào EEPROM (`encryptedProfile[80]`). Mỗi lần ghi mới (`0x20`) hoặc ghi đè (`0x22`) đều sinh `profileIV` ngẫu nhiên 16 byte mới.
- **Bọc khóa cho Khách hàng (`wrappedMK_User`)**:
  - Chip sinh `pinSalt` ngẫu nhiên 16 byte.
  - Dẫn xuất khóa bọc từ mã PIN: **`KEK_User = SHA256^64(PIN || pinSalt)`** (lặp 64 vòng SHA-256, lấy 16 byte đầu).
  - Bọc `MK`: `wrappedMK_User = AES-128-CBC(KEK_User, IV=pinSalt, MK)`.
  - Khi người dùng xác thực `VERIFY_PIN (0x12)`, chip dẫn xuất `KEK_User`, giải bọc `wrappedMK_User` ra `MK` trong RAM để giải mã hồ sơ khi cần.
- **Bọc khóa khôi phục cho Admin (`wrappedMK_Admin`)**:
  - Dẫn xuất khóa bọc từ khóa quản trị đã nạp trên thẻ: **`KEK_Admin = AES-CMAC(adminKey, "RECOVER" || cardId)`**.
  - Bọc `MK`: `wrappedMK_Admin = AES-128-CBC(KEK_Admin, IV=cardId, MK)`.
- **Cơ chế Đổi PIN (`0x13 CHANGE_PIN`)**:
  - Yêu cầu phiên đã `VERIFY_PIN` (nên `MK` đang có sẵn trong RAM).
  - Sinh `pinSalt` mới 16 byte → dẫn xuất `KEK_NewPin = SHA256^64(newPIN || newSalt)` → bọc lại `wrappedMK_User`. **Không cần giải mã/mã hóa lại hồ sơ khách hàng**.
- **Cơ chế Quên PIN / Admin mở khóa (`0x14 UNBLOCK_PIN`)**:
  - Yêu cầu phiên quản trị (`Role 0x02`) và thẻ đang bị khóa PIN (`6983`).
  - Chip tự tính `KEK_Admin`, giải bọc `wrappedMK_Admin` để khôi phục `MK` vào RAM.
  - Sinh `pinSalt` mới, bọc lại `wrappedMK_User` theo PIN tạm mới, đặt lại lượt thử PIN = 3, và **bảo toàn 100% hồ sơ mã hóa, số dư và điểm thưởng**.

---

## 2. Vòng đời thẻ

```text
CHƯA CÁ THỂ HÓA ──(0x1F PERSONALIZE)──► CHƯA CẤP HỒ SƠ
CHƯA CẤP HỒ SƠ  ──(0x20 INIT_PROFILE)──► HOẠT ĐỘNG (PIN tạm, MK đã sinh & bọc kép)
HOẠT ĐỘNG/tạm   ──(0x13 CHANGE_PIN)────► HOẠT ĐỘNG (PIN thường, re-wrap wrappedMK_User)
HOẠT ĐỘNG       ──(Sai PIN 3 lần)──────► KHÓA PIN (SW 6983)
KHÓA PIN        ──(0x14 UNBLOCK_PIN)───► HOẠT ĐỘNG (PIN tạm, Admin giải bọc MK & re-wrap)
```

---

## 3. Bảng lệnh APDU

`SELECT` dùng `CLA=00, INS=A4, P1=04, P2=00`, dữ liệu là AID (9 byte riêng cho từng thẻ ảo). Trả về: `protocolVersion (1B) || personalized (1B) || cardId (16B) || keyVersion (1B)`.

Các lệnh nghiệp vụ dùng `CLA=80, P1=00, P2=00`, short APDU, big-endian:

| INS | Lệnh | Payload nghiệp vụ | Quyền & Phản hồi |
| --- | --- | --- | --- |
| `0x10` | `GET_CHALLENGE` | `role (1B) \|\| terminalNonce (16B)` | Công khai. Trả `cardNonce (16B) \|\| keyVersion (1B) \|\| cardAuthTag (16B)`. |
| `0x11` | `AUTH_TERMINAL` | `terminalAuthTag (16B)` | Trả xác nhận phiên `sessionConfirmTag (16B)`. |
| `0x12` | `VERIFY_PIN` | `PIN (6B ASCII)` | Phiên hợp lệ. Giải bọc `wrappedMK_User` → `MK` trong RAM. |
| `0x13` | `CHANGE_PIN` | `newPIN (6B ASCII)` | Phiên + PIN hiện tại hợp lệ. Sinh `pinSalt` mới & re-wrap `wrappedMK_User`. |
| `0x14` | `UNBLOCK_PIN` | `tempPIN (6B ASCII)` | Admin (`Role 0x02`) khi PIN khóa. Giải bọc `wrappedMK_Admin` → khôi phục `MK` → re-wrap `wrappedMK_User`. |
| `0x1F` | `PERSONALIZE` | `cardId (16B) \|\| keyVer (1B) \|\| termKey (16B) \|\| adminKey (16B) \|\| limit (4B) \|\| catalogCount \|\| items` | Kênh bootstrap (`Role 0x00`). Sau khi thành công vô hiệu hóa đường bootstrap. |
| `0x20` | `INIT_PROFILE` | `customerId (8B) \|\| nameLen (1B) \|\| name \|\| tempPIN (6B)` | Admin (`Role 0x02`). Sinh `MK`, mã hóa hồ sơ AES-CBC, bọc kép `wrappedMK_User` & `wrappedMK_Admin`. |
| `0x21` | `READ_PROFILE` | Rỗng | Phiên + PIN thường. Giải mã `encryptedProfile` bằng `MK` trong RAM, trả `customerId \|\| nameLen \|\| name \|\| tier`. |
| `0x22` | `UPDATE_PROFILE` | `nameLen (1B) \|\| name \|\| tier (1B)` | Admin + PIN thường. Sinh `profileIV` mới và mã hóa lại `encryptedProfile` bằng `MK`. |
| `0x23` | `INSPECT_CRYPTO` | Rỗng | Chỉ Admin (`Role 0x02`). Trả 96 byte: `pinSalt (16B) \|\| wrappedMK_User (16B) \|\| wrappedMK_Admin (16B) \|\| profileIV (16B) \|\| encryptedProfile[0..31] (32B)`. Không bao giờ trả `MK`. |
| `0x30` | `GET_STATUS` | Rỗng | Phiên + PIN thường, hoặc Admin đối soát. Trả số dư, điểm, `lastTx`, trạng thái và kết quả giao dịch gần nhất. |
| `0x31` | `CREDIT` | `tx (8B) \|\| amount (4B)` | Quầy + PIN thường. Trả `tx`, số dư mới, điểm. |
| `0x32` | `DEBIT` | `tx (8B) \|\| amount (4B) \|\| eligibleAmount (4B)` | Quầy + PIN thường. Trả `tx`, số dư mới, điểm mới, điểm vừa cộng. |
| `0x33` | `REDEEM_POINTS` | `tx (8B) \|\| serviceId (2B)` | Quầy + PIN thường. Trả `tx`, điểm đã trừ, điểm còn lại. |

---

## 4. Mã trạng thái (Status Words)

| SW | Ý nghĩa |
| --- | --- |
| `9000` | Thành công |
| `63C1` / `63C2` | PIN sai, chữ số cuối là số lần thử còn lại |
| `6983` | PIN đã bị khóa (sai 3 lần) |
| `6982` | Sai khóa, sai MAC (Tamper), phát lại Counter (Replay) hoặc thiếu quyền |
| `6985` | Trạng thái vòng đời thẻ không hợp lệ |
| `6F10` / `6F11` | Không đủ số dư / Không đủ điểm thưởng |
| `6F12` / `6F13` | Xung đột `tx` / Vượt hạn mức ví tối đa |

---

## 5. Secure Messaging (Mã hóa khung đường truyền)

- Khóa vai trò: `K_role = AES-CMAC(rootKey, "SK" || keyVer || role || cardId)`.
- Transcript xác thực: `label || protoVer || keyVer || role || cardId || terminalNonce || cardNonce`.
  - `label 0x01`: xác thực thẻ (`cardAuthTag`)
  - `label 0x02`: xác thực quầy (`terminalAuthTag`)
  - `label 0x03`: khóa MAC phiên (`K_MAC`)
  - `label 0x04`: khóa mã hóa phiên (`K_ENC`)
  - `label 0x05`: xác nhận mở phiên
- Khung APDU bảo mật: `counter (4B) || IV (16B) || ciphertext (AES-128-CBC) || CMAC (16B)`.
- CMAC phủ `direction (0x61 cmd / 0x62 resp) || INS || counter || IV || ciphertext`, được kiểm tra **trước khi giải mã** (Encrypt-then-MAC).
