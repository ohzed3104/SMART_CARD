# Dự thảo đặc tả Java Card và APDU v0.2

Tài liệu đồng hành với [kế hoạch triển khai](./KE_HOACH_TRIEN_KHAI.md). Mã lệnh, payload và khung bảo mật dưới đây được dùng trong bản mô phỏng hiện tại. Phiên bản dùng trên thiết bị thật cần xác nhận lại cơ chế cấp khóa, các primitive và yêu cầu giảng viên.

## Mô hình đe dọa và khóa

- Bảo vệ tiền, điểm, PIN và hồ sơ trước người nhặt được thẻ, máy quầy giả và bên nghe lén, sửa hoặc phát lại APDU. Mã thẻ công khai có thể được dùng để nhận diện cùng một thẻ qua nhiều lần quét.
- Tin cậy máy quầy và môi trường cấp thẻ. Khách nhập PIN trên bàn phím máy quầy vì demo chưa có PIN pad. PIN không lưu trong nhật ký, hàng đợi hoặc tệp. Quyền nạp tiền vẫn tin vào nhân viên xác nhận đã nhận tiền. Máy quầy được cấp quyền có thể gửi yêu cầu nạp khống hoặc khai sai phần tiền đủ điều kiện. Sổ giao dịch và đối soát thu tiền thuộc bản mở rộng.
- Máy cấp thẻ tạo mã thẻ ngẫu nhiên 16 byte và kiểm tra trùng trong sổ cấp. SELECT trả mã thẻ và phiên bản giao thức. Mã khách hàng chỉ đọc sau khi xác thực. Máy cấp thẻ và máy quầy dùng KDF theo mã thẻ, phiên bản khóa và vai trò. Chỉ nạp khóa dẫn xuất lên chip. Kho khóa gốc được bảo vệ và phân quyền. Máy quầy thường chỉ tiếp cận khóa gốc của vai trò quầy. Khóa quản trị và khóa cấp thẻ nằm ở môi trường quản trị.
- Cá thể hóa qua kênh quản trị đã xác thực và mã hóa, được khóa bootstrap thiết lập khi phát hành CAP bảo vệ. CAP chỉ cần tham số bootstrap nhỏ hoặc dùng cơ chế cấp phát của thiết bị đã được xác minh ở mốc 0. Không dùng khóa chung mặc định hoặc APDU ghi khóa dạng rõ. Khi cá thể hóa thành công, vô hiệu hóa đường bootstrap. Nếu không xác nhận được kênh bootstrap tương thích thì chưa đưa quy trình này lên thẻ thật.
- Phiên nghiệp vụ dùng challenge-response hai chiều, dự kiến AES-CMAC, với nonce mới hai bên. Ràng buộc mã thẻ, vai trò, phiên bản và hai nonce vào chứng thực. Tách khóa phiên và miền lệnh/phản hồi. MAC bao phủ chiều truyền, phiên, bộ đếm, header và ciphertext. Xác minh MAC trước khi giải mã hoặc áp dụng nghiệp vụ. Reset, bỏ chọn hay mở phiên mới xóa phiên cũ và trạng thái PIN đã xác thực.
- Giao thức nghiệp vụ tự thiết kế để minh họa xác thực và secure messaging trong đồ án. Báo cáo đối chiếu với SCP03 về xác thực, dẫn xuất khóa, MAC và mã hóa. Chỉ gọi kênh cấp phát là SCP03 nếu thiết bị và đường truyền đến applet đã được xác minh hỗ trợ. [GlobalPlatform SCP03](https://globalplatform.org/specs-library/secure-channel-protocol-03-amendment-d-v1-2/)
- Nếu primitive CMAC gốc không có, ưu tiên đổi cấu hình hoặc thiết bị. Chỉ cân nhắc triển khai CMAC từ AES primitive đã có với vector chuẩn và review trước khi chốt. Không thay CMAC bằng CBC-MAC thô. [Oracle Java Card Signature](https://docs.oracle.com/en/java/javacard/3.2/jcapi/api_classic/javacard/security/Signature.html)

## Vòng đời

```text
CHƯA CÁ THỂ HÓA --PERSONALIZE--> CHƯA CẤP HỒ SƠ
CHƯA CẤP HỒ SƠ --INIT_PROFILE--> HOẠT ĐỘNG / PIN tạm
HOẠT ĐỘNG / PIN tạm --CHANGE_PIN--> HOẠT ĐỘNG
HOẠT ĐỘNG (kể cả PIN tạm) --Hết lượt PIN--> KHÓA PIN
KHÓA PIN --UNBLOCK_PIN--> HOẠT ĐỘNG / PIN tạm
```

Cá thể hóa ghi dữ liệu và trạng thái theo cách an toàn khi mất nguồn. Sau khi ghi xong, máy cấp thẻ xác minh bằng phiên quản trị mới. INIT_PROFILE chỉ chạy một lần. PIN tạm chỉ được xác thực để đổi PIN. Khi khóa PIN, quyền quản trị vẫn mở phiên để đối soát và mở khóa. UNBLOCK_PIN đặt PIN tạm và khôi phục lượt thử, giữ nguyên hồ sơ, ví, điểm và bản ghi ví gần nhất. CHANGE_PIN yêu cầu PIN hiện tại đã được xác thực trong phiên và xóa trạng thái xác thực sau khi đổi.

## APDU dự thảo

SELECT dùng CLA/INS/P1/P2 bằng 00/A4/04/00, dữ liệu là AID. Trả phiên bản giao thức 1 byte, cờ đã cá thể hóa 1 byte, mã thẻ 16 byte và phiên bản khóa 1 byte. Mã thẻ và phiên bản khóa bằng 0 trước cá thể hóa. Máy quầy dùng hai trường này để chọn khóa rồi xác minh lại chúng qua chứng thực phiên. Các lệnh riêng dùng CLA 80, P1/P2 bằng 00/00 và short APDU. Số theo big-endian. tx là mã giao dịch ví 8 byte. Họ tên có tiền tố độ dài 1 byte, tối đa 64 byte UTF-8. PIN gồm 6 chữ số ASCII trong payload mã hóa.

| INS | Lệnh | Payload nghiệp vụ | Quyền và phản hồi thành công |
| --- | --- | --- | --- |
| 10 | GET_CHALLENGE | Vai trò 1 byte, nonce quầy 16 byte | Công khai sau cá thể hóa. Trả nonce thẻ 16 byte, phiên bản khóa và chứng thực thẻ. |
| 11 | AUTH_TERMINAL | Chứng thực quầy cho challenge hiện hành | Trả xác nhận phiên có xác thực. |
| 12 | VERIFY_PIN | PIN | Phiên hợp lệ. Trả rỗng. |
| 13 | CHANGE_PIN | PIN mới | Phiên và PIN hiện tại hợp lệ, kể cả PIN tạm. Trả rỗng. |
| 14 | UNBLOCK_PIN | PIN tạm mới | Quản trị, chỉ khi PIN khóa. Trả rỗng. |
| 1F | PERSONALIZE | Mã thẻ, phiên bản khóa, khóa vai trò, hạn mức và danh mục dịch vụ có tiền tố số mục | Kênh bootstrap có bảo mật. Trả xác nhận cấu hình. Hạn mục danh mục được chốt theo short APDU và dung lượng ghi. |
| 20 | INIT_PROFILE | Mã khách 8 byte, họ tên, PIN tạm ban đầu | Quản trị. Trả mã khách và hạng Bạc. |
| 21 | READ_PROFILE | Rỗng | Phiên hợp lệ và PIN thường. Trả mã khách, họ tên, hạng 1 byte. |
| 22 | UPDATE_PROFILE | Họ tên, hạng 1 byte | Quản trị và PIN thường. Trả hạng. |
| 30 | GET_STATUS | Rỗng | Phiên và PIN thường, hoặc quản trị để đối soát. Trả số dư và điểm 4 byte mỗi trường, tx cuối 8 byte, trạng thái 1 byte, SW đã lưu 2 byte, INS, payload ví gốc và dữ liệu phản hồi đã lưu. Hai trường có độ dài thay đổi đều có tiền tố độ dài. |
| 31 | CREDIT | tx, tiền nạp 4 byte | Quyền nạp của quầy. Trả tx, số dư và điểm. |
| 32 | DEBIT | tx, tiền thanh toán 4 byte, tiền đủ điều kiện 4 byte | Phiên và PIN thường. Trả tx, số dư, điểm và điểm vừa cộng. |
| 33 | REDEEM_POINTS | tx, mã dịch vụ 2 byte | Phiên và PIN thường. Trả tx, điểm đã trừ và điểm còn lại. |

Hạng 00 Bạc, 01 Vàng, 02 Kim Cương. CREDIT, DEBIT và REDEEM_POINTS yêu cầu hồ sơ hoạt động với PIN đã qua bước đổi ban đầu. Quản trị tra cứu GET_STATUS ở trạng thái khóa mà không đổi tiền hoặc điểm. Khi mất phản hồi của lệnh quản trị, xác minh trạng thái trước khi thao tác tiếp. Với PIN vừa đổi hoặc mở khóa, xác minh qua quy trình quản trị và nhập PIN mới khi cần.

| SW | Ý nghĩa |
| --- | --- |
| 9000 | Thành công |
| 63C1–63C2 | PIN sai, số cuối là số lượt còn lại |
| 6983 | PIN khóa hoặc vừa hết lượt |
| 6982 | Thiếu quyền hoặc xác thực không hợp lệ |
| 6985 | Lệnh không hợp lệ ở trạng thái vòng đời hiện tại |
| 6700 / 6A80 / 6A86 | Sai độ dài / sai dữ liệu / sai P1 hoặc P2 |
| 6D00 / 6E00 | INS hoặc CLA không hỗ trợ |
| 6F10 / 6F11 | Thiếu số dư / điểm |
| 6F12 / 6F13 | Mã giao dịch cũ, nhảy cóc hoặc xung đột / vượt hạn mức |
| 6F00 | Lỗi nội bộ, giữ chờ nếu chưa xác định được kết quả |

Với lệnh bảo mật đã xác thực, SW nghiệp vụ nằm bên trong payload được MAC bảo vệ. SW ngoài bằng 9000 khi thẻ trả khung bảo mật, hoặc báo lỗi xử lý APDU/khung khi không tạo được khung hợp lệ. Máy quầy chỉ dùng SW trong khung đã xác minh để quyết định kết quả. SELECT và bước thiết lập phiên có quy tắc phản hồi riêng.

## Số học, ghi bền vững và đối soát

- Dùng mảng 4 byte không dấu để cộng, trừ và so sánh. Điểm mới bằng phần nguyên của tiền đủ điều kiện chia 10.000. Chia dài theo byte cho 10 qua bốn lượt. Giá trị trung gian tối đa 9 × 256 + 255 = 2.559 vừa short. Tỷ lệ cố định cho bản thực hành. Danh mục dịch vụ đóng băng sau cá thể hóa.
- Trạng thái tx cuối gồm chưa có giao dịch (tx 0), thành công hoặc bị từ chối do nghiệp vụ. Đọc GET_STATUS để lấy tx cuối và dùng tx cuối + 1 cho giao dịch mới. Cùng tx và cùng nội dung trả kết quả đã lưu. Cùng tx khác nội dung, tx cũ hoặc nhảy cóc trả 6F12. Lỗi xác thực và lỗi định dạng không tiêu thụ tx.
- Lưu tx, nội dung nhận diện và kết quả cùng cập nhật số dư/điểm trong một giao dịch JCSystem. Lỗi nghiệp vụ được lưu với tx và SW mà không đổi số dư. Giữ bản ghi nhỏ, đo dung lượng commit thực tế. Mảng transient không rollback. [Oracle JCSystem](https://docs.oracle.com/en/java/javacard/3.2/jcapi/api_classic/javacard/framework/JCSystem.html)
- Máy quầy lưu yêu cầu ví đang chờ trước khi gửi. Cấm tạo giao dịch ví mới cho cùng thẻ khi còn yêu cầu chờ chưa đối soát. Sau khi mất phiên, nhập lại PIN để gửi lại DEBIT hoặc REDEEM_POINTS với cùng tx và frame mới. Nếu khách đã đi, giữ trạng thái chờ. Quản trị có thể đọc kết quả ví gần nhất để xác nhận giao dịch đã xử lý nếu khớp với bản ghi đang chờ. Nếu chưa xử lý, tiếp tục chờ khách xác thực. Khi bản ghi quầy mất, GET_STATUS khôi phục kết quả ví gần nhất và tx tiếp theo, còn nội dung hóa đơn cần đối chiếu từ nguồn lưu riêng.

## Mã hóa khung dùng trong bản mô phỏng

- Vai trò `00` cấp phát, `01` quầy và `02` quản trị. Khóa vai trò là AES-CMAC của khóa gốc tương ứng trên `53 4B || phiên bản khóa || vai trò || mã thẻ`. Vai trò cấp phát dùng khóa bootstrap riêng trực tiếp. Bản hiện tại hỗ trợ phiên bản khóa `01` sau cá thể hóa.
- Transcript là `nhãn || phiên bản giao thức || phiên bản khóa || vai trò || mã thẻ || nonce quầy || nonce thẻ`. AES-CMAC với nhãn `01` xác thực thẻ, `02` xác thực quầy, `03` dẫn xuất khóa MAC, `04` dẫn xuất khóa AES và `05` xác nhận mở phiên.
- Khung mỗi chiều gồm bộ đếm 4 byte, IV ngẫu nhiên 16 byte, bản mã và tag CMAC 16 byte. Tag bao phủ `mã chiều || INS || bộ đếm || IV || bản mã`. Mã chiều là `61` cho lệnh và `62` cho phản hồi. CLA và P1/P2 có giá trị cố định được kiểm tra trước khi xử lý. Bộ đếm bắt đầu từ 1, phản hồi dùng bộ đếm của lệnh và phiên hết hiệu lực khi bộ đếm tràn.
- Dùng AES-128-CBC với plaintext gồm độ dài nội dung 1 byte, nội dung và byte 0 để đủ khối 16 byte. Với phản hồi, hai byte đầu của nội dung là SW nghiệp vụ. Độ dài khung và kiểm tra MAC được thực hiện trước khi giải mã. Lệnh do công cụ quầy gửi dùng Le bằng 256.
- PERSONALIZE nhận mã thẻ 16 byte, phiên bản khóa 1 byte, khóa quầy 16 byte, khóa quản trị 16 byte, hạn mức ví 4 byte và số mục 1 byte. Mỗi mục có mã dịch vụ 2 byte và giá điểm 4 byte. Số mục từ 1 đến 8. Sau khi cá thể hóa, phiên bootstrap kết thúc. Nếu mất phản hồi, đọc lại SELECT và xác thực bằng khóa quản trị dự kiến để kiểm tra kết quả.
