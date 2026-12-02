# Salon Smart Card — Onboarding

## 1. Dự án là gì?

Đây là demo thẻ thành viên trả trước cho tiệm tóc. Applet Java Card chạy trong jCardSim, tức một thẻ ảo trong JVM. Người dùng có thể cá thể hóa thẻ, cấp hồ sơ khách, nạp tiền, thanh toán, tích/đổi điểm, kiểm tra PIN và kiểm thử chống sửa/phát lại APDU.

Đối với bài học/demo, **không cần JCIDE, thẻ vật lý, đầu đọc PC/SC hoặc CAP**.

## 2. Kiến trúc

```text
React/Vite UI (5173)
        ↓ HTTP localhost
DemoServer Java (8081)
        ↓
SecureCard → APDU AES-CMAC/AES-CBC
        ↓
SalonApplet → jCardSim
```

PostgreSQL/pgAdmin là phần mirror tùy chọn, không cần để chạy thẻ ảo.

## 3. Yêu cầu

Bắt buộc: Windows 10/11, JDK 17, Maven 3.9+, Node.js/npm. VS Code + Extension Pack for Java được khuyến nghị.

Tùy chọn: Docker Desktop cho PostgreSQL/pgAdmin; JCIDE/JCDK chỉ khi làm CAP/thẻ thật.

Kiểm tra:

```powershell
.\check-env.ps1
```

## 4. Chạy nhanh một lệnh

Từ thư mục chứa file `pom.xml`:

```powershell
.\start-demo.ps1
```

Script sẽ compile backend, cài npm dependency lần đầu, khởi động API và Vite. Mở Web tại http://localhost:5173 và API health tại http://localhost:8081/api/health.

Dừng demo:

```powershell
.\stop-demo.ps1
```

Kiểm tra API tự động:

```powershell
.\test-demo.ps1
```

## 5. Chạy thủ công

```powershell
mvn clean test
cd frontend
npm install
npm run build
npm run dev
```

Backend thủ công từ repo root:

```powershell
$jcard="$env:USERPROFILE\.m2\repository\com\klinec\jcardsim\3.0.6.0\jcardsim-3.0.6.0.jar"
java -cp "target\classes;$jcard" salon.terminal.DemoServer
```

## 6. Kịch bản demo

1. Mở Quầy giao dịch.
2. Bấm Quẹt thẻ ảo.
3. Nạp 40.000 đồng.
4. Thanh toán 15.000 đồng.
5. Đổi điểm.
6. Mở Admin để xem trạng thái.
7. Mở Database để xem log mirror trong phiên.
8. Giải thích rằng request đi qua APDU và applet, không cộng số dư giả ở UI.

PIN demo nội bộ của simulator là `654321`; không dùng các khóa/PIN mẫu cho hệ thống thật.

## 7. Đọc source theo thứ tự

1. `src/main/java/salon/card/SalonApplet.java`: APDU và trạng thái thẻ.
2. `src/main/java/salon/card/Wallet.java`: số dư, điểm, chống trùng giao dịch.
3. `src/main/java/salon/terminal/SecureCard.java`: handshake, mã hóa, MAC, counter.
4. `src/main/java/salon/terminal/VirtualCardService.java`: tạo thẻ ảo và gọi applet.
5. `src/main/java/salon/terminal/DemoServer.java`: API local.
6. `src/test/java/salon/terminal/SimulatorSmoke.java`: kịch bản regression đầy đủ.
7. `frontend/src/main.tsx`: UI Counter/Admin/Database.

## 8. Troubleshooting

- `mvn` không nhận: đóng/mở terminal sau khi cài Maven; kiểm tra `mvn -version`.
- Java sai version: đặt `JAVA_HOME` tới JDK 17 rồi chạy lại.
- Cổng 8081 bận: dừng process cũ hoặc chạy `start-demo.ps1 -ApiPort 8083`; khi đó đặt `$env:VITE_API_URL='http://localhost:8083'` trước Vite.
- Vite không chạy: xóa `frontend/node_modules`, chạy lại `npm install`.
- Không thấy dependency: chạy `mvn clean test` để Maven tải lại.
- Không commit `.env`, khóa, PIN, `node_modules`, `target` hoặc `.demo-runtime`.

## 9. Giới hạn

Demo này chứng minh logic applet trên thẻ ảo. Chạy thẻ thật cần JCDK/CAP, phần cứng, PC/SC và nghiệm thu riêng. PostgreSQL hiện là mirror tùy chọn, không phải nguồn sự thật của applet.
