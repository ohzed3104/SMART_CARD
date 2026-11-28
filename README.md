# Thẻ khách hàng tiệm tóc

Applet Java Card và chương trình Java dòng lệnh cho các thao tác hồ sơ, ví trả trước và đổi điểm. Xem [kế hoạch](KE_HOACH_TRIEN_KHAI.md) và [đặc tả APDU](DAC_TA_JAVA_CARD.md).

## Biên dịch và chạy demo mô phỏng

Cần JDK 17 và PowerShell. Script tải jCardSim vào thư mục build ở lần đầu. Nếu đã tải JAR, truyền đường dẫn qua tham số JCardSimJar.

```powershell
.\build.ps1 -Test
.\build.ps1 -JCardSimJar 'C:\duong-dan\jcardsim-3.0.6.0.jar' -Test
```

Dùng `-BuildDirectory` để chọn thư mục build khác nếu JDK thiếu quyền ghi vào thư mục dự án.

Chạy `-Test` để trình bày demo thẻ ảo ngay trong terminal. Kịch bản tự cài applet với khóa thử và in từng bước từ cấp hồ sơ, nạp 40.000 đồng, thanh toán 15.000 đồng và đổi điểm đến đối soát khi mất phản hồi. Kịch bản kết thúc bằng kiểm tra khóa PIN, giữ nguyên số dư khi mở khóa và từ chối APDU sửa hoặc phát lại.

## Chạy chương trình quầy với đầu đọc PC/SC

Ứng dụng yêu cầu applet đã cài trên thiết bị. Build trên JDK tạo lớp cho mô phỏng và máy quầy. Tạo CAP riêng từ gói salon.card bằng Oracle JCDK tương thích thiết bị. Applet cần AES-128 CMAC, AES CBC, nguồn ngẫu nhiên, khóa phiên transient và đủ dung lượng commit. Dùng AID applet F053414C4F4E01. Dữ liệu cài applet cần một khóa bootstrap AES 16 byte riêng cho thẻ qua công cụ cấp phát đã được xác thực và mã hóa.

```powershell
java -cp target/classes salon.terminal.Main personalize 1000000 1:10,2:20
java -cp target/classes salon.terminal.Main enroll 0000000000000001 'Nguyễn Văn An'
java -cp target/classes salon.terminal.Main change-pin
java -cp target/classes salon.terminal.Main profile
java -cp target/classes salon.terminal.Main attach-photo 'C:\duong-dan\anh.jpg'
java -cp target/classes salon.terminal.Main credit 100000
java -cp target/classes salon.terminal.Main debit 50000 50000
java -cp target/classes salon.terminal.Main redeem 1
java -cp target/classes salon.terminal.Main verify-status
```

Mỗi lần chạy nhập khóa tương ứng và PIN khi chương trình yêu cầu. Cất khóa bootstrap, khóa gốc quản trị và khóa gốc quầy riêng. Nhân viên phải xác nhận đã nhận tiền khi nạp tiền. Lệnh attach-photo lưu ảnh JPEG theo mã khách trên máy quầy sau khi xác thực quản trị và PIN. Lệnh profile hiển thị đường dẫn ảnh sau khi xác thực và đọc được mã khách. Quyền tệp ảnh thuộc hệ điều hành máy quầy.

Lệnh retry gửi lại giao dịch chờ sau khi khách nhập PIN. Lệnh reconcile với khóa quản trị kiểm tra kết quả gần nhất và chỉ xóa bản ghi chờ nếu khớp. Dùng chung thư mục làm việc tại quầy để giữ hồ sơ giao dịch chờ giữa các lần gọi.

## Giới hạn nghiệm thu

Danh mục dịch vụ cố định khi cá thể hóa. Mô phỏng chạy với dữ liệu thử và kiểm tra mất phản hồi sau khi thực thi. CAP, tương thích bộ nhớ thật và mất nguồn vật lý cần nghiệm thu trên mẫu thẻ đích. Máy chủ, đối soát nhiều quầy và ảnh trên chip thuộc bản mở rộng.
