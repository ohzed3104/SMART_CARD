# Kế hoạch triển khai thẻ khách hàng tiệm tóc

## 1. Phạm vi chung

- Hồ sơ có mã khách hàng duy nhất, họ tên, ảnh và hạng Bạc, Vàng hoặc Kim Cương. Mỗi chip được cấp một mã thẻ riêng. Cấp lại thẻ giữ nguyên mã khách hàng.
- Ví quản lý số dư theo đồng. Thẻ tự tính điểm từ phần tiền đủ điều kiện trong hóa đơn. Khách đổi điểm theo danh mục dịch vụ.
- Bản thực hành gồm applet Java Card và chương trình Java dòng lệnh tại quầy. Lưu mã khách, họ tên, hạng, số dư và điểm trên chip. Lưu ảnh theo mã khách trên máy quầy và mở ảnh sau khi xác thực quyền đọc hồ sơ. Dùng dữ liệu và tiền giả lập trong demo.

## 2. Bản thực hành

### Quyết định triển khai

- PIN khách hàng dùng OwnerPIN và khóa sau 3 lần sai. Khách đổi PIN ban đầu. Quản trị viên mở khóa và đặt PIN tạm thời, giữ nguyên tiền và điểm.
- Máy quầy đọc mã thẻ công khai để chọn khóa dẫn xuất theo thẻ và vai trò. Cá thể hóa do máy cấp thẻ thực hiện qua kênh quản trị được xác thực và mã hóa.
- Bản demo hoàn chỉnh yêu cầu xác thực hai chiều, bảo vệ lệnh và phản hồi, mã hóa PIN và hồ sơ khi truyền. Chương trình quầy xử lý giao dịch chờ mà không lưu PIN. Gửi lại thanh toán sau khi mất phiên cần PIN nhập lại. Quản trị viên có thể tra cứu kết quả qua quyền đối soát mà không thực thi lại giao dịch.
- Tiền và điểm dùng số nguyên không dấu 4 byte. Chốt tỷ lệ demo 1 điểm mỗi 10.000 đồng đủ điều kiện, làm tròn xuống theo hóa đơn. Danh mục dịch vụ cố định theo đợt cấp thẻ trong bản thực hành nên thay đổi danh mục cần cấp một đợt cấu hình mới. Hạng cập nhật theo quyền quản trị.
- Chi tiết vòng đời, mô hình đe dọa, bảng APDU/SW và quy tắc đối soát nằm trong [dự thảo đặc tả](./DAC_TA_JAVA_CARD.md). Chốt APDU v1 trước khi viết applet nghiệp vụ.

### Công cụ và mốc triển khai

Dùng Eclipse và Oracle Java Card Development Kit để phát triển và tạo CAP, jCardSim để kiểm thử logic, javax.smartcardio để kết nối đầu đọc PC/SC và GlobalPlatformPro để cài CAP trên thẻ được cấp quyền. Chốt phiên bản theo kết quả mốc 0.

| Mốc | Ước lượng | Kết quả trình diễn |
| --- | --- | --- |
| 0. Kiểm tra nền tảng | 1–2 ngày | Applet nhỏ thử trên jCardSim và thẻ thật. Kiểm tra AES-CMAC, nguồn ngẫu nhiên, thuật toán mã hóa dự kiến, OwnerPIN, mảng transient, rollback bền vững và dung lượng commit. Kiểm tra luôn khả năng dùng kênh cấp thẻ quản trị. Nếu thiếu primitive, chọn cấu hình được hỗ trợ hoặc đổi thiết bị trước khi khóa đặc tả. |
| 1. Chốt APDU v1 | 1–2 ngày | Hoàn thiện khung bảo mật, vòng đời, payload, SW, ví dụ hex và ca kiểm thử. Xác nhận với đề bài chính thức về AES/RSA và yêu cầu lưu ảnh. |
| 2a. Lõi ví và điểm | 2 ngày | Cấp dữ liệu thử, nạp, thanh toán, tích điểm, đổi dịch vụ và gửi lại mã giao dịch. Bản lõi mở chỉ chạy trong bộ kiểm thử với dữ liệu giả. |
| 2b. PIN | 1 ngày | Demo đổi PIN ban đầu, giới hạn lượt sai, khóa và mở khóa giữ nguyên số dư. |
| 2c. Xác thực và MAC | 2–3 ngày | Demo dẫn xuất khóa theo mã thẻ, quyền cấp thẻ và quyền quầy, từ chối lệnh sửa hoặc phát lại. |
| 2d. Mã hóa và tích hợp | 2 ngày | Demo PIN và hồ sơ qua khung mã hóa, hoàn thiện chương trình quầy và đối soát giao dịch chờ. |
| 3. Nghiệm thu | 2 ngày | Chạy kịch bản mô phỏng, kiểm tra cài CAP và thử trên chip nếu có thiết bị. |

Ước tính **11–14 ngày làm việc**, tính từ lúc có môi trường thử. Chưa có hạn nộp nên các mốc đang tính theo ngày làm việc. Nếu chưa có thẻ thật, ghi rõ các phép kiểm tra phần cứng còn thiếu.

### Tiêu chí nghiệm thu

- Chặn lệnh thiếu quyền, MAC sai và phát lại frame. PIN sai quá giới hạn vẫn khóa sau khi reset. Mở khóa và đổi PIN giữ nguyên số dư, điểm và kết quả ví gần nhất. PIN và hồ sơ được mã hóa khi truyền.
- Kiểm tra tiền 0, đầu vào âm tại quầy, tràn, thiếu số dư hoặc điểm, cùng các biên 9.999, 10.000 và 10.001 đồng đủ điều kiện.
- Trên mô phỏng, bỏ phản hồi sau khi xử lý. Mở phiên mới, nhập lại PIN khi cần và gửi lại cùng mã. Kiểm tra kết quả cũ, xung đột nội dung và tra cứu mã tiếp theo trên máy khác. Khách đã rời quầy thì giữ chờ hoặc đối soát qua quyền quản trị.
- Trên thẻ thật, ngắt nguồn trong các lần ghi và đối chiếu trạng thái cũ hoặc mới đầy đủ. Mô phỏng kiểm tra mất phản hồi và rollback bằng lỗi có kiểm soát. Hành vi khi mất nguồn vật lý cần đo trên chip.

## 3. Bản mở rộng

JavaFX cho giao diện quầy, Spring Boot và SQL cho quản lý nhiều quầy, phân quyền nhân viên và sổ giao dịch tập trung. Bổ sung cấp lại thẻ, cập nhật danh mục dịch vụ có phiên bản và phân hạng tự động nếu duyệt quy tắc chi tiêu. Lưu ảnh trên chip là tùy chọn triển khai sau khi đo dung lượng và xác định cơ chế ghi theo đoạn.

Nghiệm thu theo khả năng đối soát giữa hai quầy, từ chối thẻ cũ sau khi khóa và cấp lại đúng số dư đã xác nhận. Nếu có ảnh trên chip, ngắt giữa lúc ghi phải giữ được ảnh hợp lệ trước đó hoặc đánh dấu ảnh mới chưa hoàn tất.
