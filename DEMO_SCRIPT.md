# Kịch bản trình diễn thẻ ảo

## Chuẩn bị

Từ repo root chạy:

```powershell
.\check-env.ps1
.\start-demo.ps1
```

Mở http://localhost:5173.

## Lời giới thiệu

> Đây là hệ thống thẻ thành viên trả trước cho tiệm tóc. Trong bài demo, thẻ vật lý được mô phỏng bằng jCardSim. Giao diện chỉ gửi yêu cầu; số dư và điểm được xử lý bởi applet Java Card.

## Trình diễn

1. **Quẹt thẻ**: mở Quầy giao dịch, bấm Quẹt thẻ ảo; chỉ ra Card ID, tên khách, trạng thái cá thể hóa.
2. **Nạp tiền**: chọn Nạp tiền, nhập `40000`; giải thích APDU credit và số dư mới.
3. **Thanh toán**: chọn Thanh toán, nhập `15000`; chỉ ra số dư giảm và điểm tăng.
4. **Đổi điểm**: chọn Đổi điểm; applet kiểm tra điểm/dịch vụ trước khi trừ.
5. **Admin**: mở Admin, trình bày trạng thái và reset demo.
6. **Database**: mở Database, giải thích đây là log/mirror của phiên, không thay thế dữ liệu trên thẻ.

## Điểm kỹ thuật cần nói

- `SecureCard` thực hiện handshake, mã hóa AES-CBC, xác thực AES-CMAC và counter.
- `Wallet` kiểm tra hạn mức, số dư, điểm và chống giao dịch trùng.
- Smoke test còn kiểm tra mất phản hồi, retry/reconcile, sửa APDU và replay.
- Giá trị PIN/khóa trong simulator chỉ là dữ liệu demo, không dùng production.

## Kết thúc

Chạy smoke test trong terminal nếu cần chứng minh:

```powershell
mvn clean test
```

Output cần có:

```text
PASS: demo jCardSim
BUILD SUCCESS
```

Dừng server sau buổi demo:

```powershell
.\stop-demo.ps1
```
