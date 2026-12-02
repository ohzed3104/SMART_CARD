# Salon Smart Card — Demo thẻ ảo

Demo hệ thống thẻ thành viên trả trước cho tiệm tóc bằng Java Card + jCardSim + React. Bài demo **không cần thẻ vật lý, JCIDE, CAP hay đầu đọc PC/SC**.

## Chạy nhanh

Mở PowerShell tại thư mục chứa `pom.xml`:

```powershell
.\check-env.ps1
.\start-demo.ps1
```

Mở trình duyệt tại:

- Giao diện: http://localhost:5173
- API health: http://localhost:8081/api/health

Dừng:

```powershell
.\stop-demo.ps1
```

Smoke test API:

```powershell
.\test-demo.ps1
```

## Kiểm tra build

```powershell
mvn clean test
```

Cuối output cần có:

```text
PASS: demo jCardSim
BUILD SUCCESS
```

Frontend:

```powershell
cd frontend
npm install
npm run build
```

## Demo gồm những gì?

- Quầy giao dịch: quẹt thẻ ảo, xem hồ sơ/số dư/điểm, nạp tiền, thanh toán, đổi điểm.
- Admin: xem trạng thái, reset và cá thể hóa lại session demo.
- Database: xem log mirror của phiên demo.
- Applet: AES-CMAC, AES-CBC, counter chống replay, PIN, ví tiền và điểm.

## Kiến trúc

```text
React/Vite (5173)
    → DemoServer Java (8081)
    → SecureCard / APDU
    → SalonApplet
    → jCardSim
```

## Đọc dự án

Đọc theo thứ tự:

1. [ONBOARDING.md](ONBOARDING.md) — cài môi trường, chạy repo, đọc cấu trúc.
2. [DEMO_SCRIPT.md](DEMO_SCRIPT.md) — kịch bản thuyết trình.
3. [SalonApplet.java](src/main/java/salon/card/SalonApplet.java) — applet và APDU.
4. [Wallet.java](src/main/java/salon/card/Wallet.java) — số dư/điểm/chống trùng.
5. [SecureCard.java](src/main/java/salon/terminal/SecureCard.java) — crypto/session.
6. [VirtualCardService.java](src/main/java/salon/terminal/VirtualCardService.java) — tạo và gọi thẻ ảo.
7. [DemoServer.java](src/main/java/salon/terminal/DemoServer.java) — API local.
8. [SimulatorSmoke.java](src/test/java/salon/terminal/SimulatorSmoke.java) — regression scenario.
9. [frontend/src/main.tsx](frontend/src/main.tsx) — giao diện React.

## Môi trường

Bắt buộc:

- JDK 17
- Maven 3.9+
- Node.js/npm
- Windows PowerShell

Tùy chọn:

- Docker Desktop/PostgreSQL/pgAdmin
- JCIDE/JCDK cho thẻ thật (ngoài phạm vi demo)

## Cổng và lỗi thường gặp

- API mặc định dùng `8081` vì một số máy đã có Apache ở `8080`.
- Nếu cổng bận: `./start-demo.ps1 -ApiPort 8083`; đặt `$env:VITE_API_URL='http://localhost:8083'` trước khi chạy Vite.
- `mvn` không nhận: mở terminal mới sau khi cài Maven.
- Java sai version: dùng JDK 17 và kiểm tra `java -version`.
- Không commit `.env`, khóa/PIN, `node_modules`, `target` hoặc `.demo-runtime`.

## Phạm vi và giới hạn

Dữ liệu thẻ là dữ liệu thật của applet trong jCardSim; UI không tự cộng số dư. PostgreSQL/pgAdmin là mirror tùy chọn. Chạy production hoặc thẻ thật cần CAP, JCDK, PC/SC, phần cứng, quản lý khóa và kiểm thử riêng.
