# Context

Mục tiêu lần này là làm quy trình khởi động demo thẻ ảo đơn giản cho người mới vào repository và viết tài liệu onboarding đầy đủ. Giáo viên chỉ yêu cầu demo trên jCardSim, nên không mở rộng sang JCIDE/thẻ thật; ưu tiên Windows + VS Code + JDK 17 + Maven + Node/npm, có thể chạy frontend/backend bằng một lệnh và có lệnh kiểm tra môi trường riêng.

## Recommended approach

1. **Tạo script kiểm tra môi trường**
   - Thêm `check-env.ps1` kiểm tra JDK 17, Maven, Node/npm, Docker tùy chọn và dependency jCardSim.
   - Báo rõ thành phần bắt buộc/tùy chọn, cách khắc phục, exit code khác 0 khi thiếu thành phần bắt buộc.

2. **Tạo script một lệnh khởi động demo**
   - Thêm `start-demo.ps1` chạy từ repo root.
   - Tự đặt JDK 17, kiểm tra/cài dependency frontend nếu thiếu, chạy `mvn -q -DskipTests compile`, tìm jCardSim trong Maven cache, khởi động `DemoServer` ở port mặc định 8081, chờ health endpoint, rồi chạy `npm run dev -- --host 127.0.0.1` trong frontend.
   - Dùng `Start-Process`/job rõ ràng, ghi PID/log vào thư mục runtime bị ignore, xử lý cổng đã bận và dừng process bằng `stop-demo.ps1`.
   - Không tự động chạy Docker; DB không bắt buộc cho demo thẻ ảo.

3. **Tạo script dừng và smoke API**
   - Thêm `stop-demo.ps1` chỉ dừng process do script đã ghi PID.
   - Thêm `test-demo.ps1` gọi health/state/reset/credit/debit/redeem với API local và in kết quả, không expose secret.

4. **Viết tài liệu cho người mới**
   - Cập nhật `README.md` thành trang bắt đầu nhanh: dự án là gì, kiến trúc, cây thư mục, yêu cầu, một lệnh chạy, URLs, kịch bản trình diễn, troubleshooting.
   - Thêm `ONBOARDING.md` chi tiết: cách clone/mở repo, cài JDK/Maven/Node, VS Code, chạy test, chạy UI, đọc applet/APDU, ranh giới jCardSim vs thẻ thật, quy tắc không commit `.env`/secret.
   - Thêm `DEMO_SCRIPT.md` là kịch bản nói/chạy theo từng bước cho giáo viên, gồm output kỳ vọng và phần giải thích bảo mật.
   - Đồng bộ `.vscode/tasks.json` với script start/stop/check/test.

5. **Kiểm chứng và làm sạch**
   - Bổ sung ignore cho runtime PIDs/logs.
   - Chạy `mvn clean test`, `npm run build`, `check-env.ps1`, `test-demo.ps1`, kiểm tra `git diff --check`.
   - Xác nhận cổng mặc định và xử lý xung đột cổng trong tài liệu.

## Critical files

- New `check-env.ps1`, `start-demo.ps1`, `stop-demo.ps1`, `test-demo.ps1`
- `README.md`, new `ONBOARDING.md`, new `DEMO_SCRIPT.md`
- `.vscode/tasks.json`, `.gitignore`
- Existing `pom.xml`, `build.ps1`, `DemoServer.java`, frontend package/scripts only if required

## Verification

1. Kiểm tra môi trường bắt buộc bằng `./check-env.ps1`.
2. Chạy `mvn clean test`, yêu cầu `PASS: demo jCardSim`.
3. Chạy `./start-demo.ps1`, mở `http://localhost:5173`, xác nhận backend health trên `http://localhost:8081/api/health`.
4. Chạy `./test-demo.ps1` để xác nhận state → credit → debit → redeem → reset.
5. Chạy `./stop-demo.ps1` và xác nhận cổng được giải phóng.
6. Chạy `npm run build` và kiểm tra README/Onboarding không chứa khóa thật hoặc thông tin máy cá nhân.
