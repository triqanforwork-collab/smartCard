# Kịch bản demo – Thẻ hội viên phòng gym

Thời lượng khoảng 15 phút. Mỗi bước ghi thao tác, kết quả phải thấy, và ý cần nói khi thuyết trình.

## Chuẩn bị (trước khi lên trình bày)

1. Mở JCIDE, mở `gym-card\applet\GymApplet.jcsln`, bấm **Build** rồi **Run** (Debug Shell hiện `You can send apdu with PC/SC interface now`).
2. Làm CSDL trống: xoá file `gym-card/desktop/gym.db` (SQLite), hoặc nếu dùng MySQL thì chạy `DROP DATABASE gym; CREATE DATABASE gym CHARACTER SET utf8mb4;`.
3. Mở NetBeans, chạy project `gym-card/desktop` (F6).
4. Có sẵn ảnh `docs/anh-mau.jpg` để chọn làm ảnh hội viên.

Dữ liệu dùng trong demo:

| | Giá trị |
|---|---|
| Mã hội viên | `HV001` (phần mềm tự sinh, CSDL trống) |
| Họ tên | Lê Văn An |
| Ngày sinh | 15/08/2003 |
| Số điện thoại | 0912345678 |
| PIN mặc định của thẻ mới | `1111` (phần mềm tự đặt, thẻ bắt đổi trước khi dùng) |
| PIN hội viên tự đặt | `1234` (bước 5), đổi thành `5678` (bước 11), `3579` (bước 14), `1357` cho thẻ cấp lại (bước 23) |
| PIN Admin chung của phòng gym | `87654321` (đổi thành `13572468` ở bước 25) |
| Tài khoản Admin (phần mềm) | `admin` / `matkhau123` |

## Các bước

| # | Thao tác | Kết quả phải thấy | Ý cần nói |
|---|---|---|---|
| 1 | Chọn đầu đọc **JAVACOS Virtual Contact Reader 0**, bấm **Kết nối** (chưa đăng nhập Admin) | Báo "Đây là thẻ trắng. Admin cần đăng nhập để phát hành thẻ." | Phát hành thẻ là việc của Admin; phần mềm xác thực theo từng chức năng |
| 2 | Bấm **Quản trị** → **Đăng ký** → nhập `admin`, mật khẩu `matkhau123` 2 lần, PIN Admin `87654321` 2 lần → **Tạo tài khoản** | Hiện **mã khôi phục** (chép lại), rồi sang màn **Quản trị**: thống kê 0 hội viên | Mật khẩu, PIN Admin chung và mã khôi phục đều lưu trong CSDL dạng băm PBKDF2-HMAC-SHA256, salt 16 byte, 100 000 vòng. Mã khôi phục dùng khi quên mật khẩu / quên PIN Admin |
| 3 | Bấm **Quay lại** (về màn Kết nối) → **Kết nối** | Sang màn **Khởi tạo thẻ** | Thẻ trắng: GET_STATUS trả `00` |
| 4 | Tiêu đề màn hình hiện "Khởi tạo thẻ – mã HV001" (mã tự sinh, không có ô nhập mã). Nhập thông tin, cố tình gõ số điện thoại `12345`, bấm **Khởi tạo thẻ** | Báo "Số điện thoại phải bắt đầu bằng 0…" | Phần mềm kiểm tra dữ liệu trước khi gửi xuống thẻ |
| 5 | Sửa số điện thoại, **Chọn ảnh** `anh-mau.jpg`, nhập PIN Admin, bấm **Khởi tạo thẻ** (không phải nhập PIN hội viên, thẻ dùng PIN mặc định `1111`; màn này cũng không có ô Gói tập, Hạn gói: được ghi khi thanh toán gói) | "Khởi tạo thẻ thành công", hiện mã hội viên HV001 và **mã thẻ** `GYM-<ngày hôm nay>-000001`, rồi quay về màn **Kết nối thẻ**. Hội viên bấm **Kết nối** (dùng khay thì **Cắm thẻ** trước), nhập PIN `1111`: phần mềm báo "Thẻ đang dùng PIN do quầy đặt" và mở màn **Đổi PIN lần đầu** (chỉ có nút Đổi PIN và Đăng xuất). Nhập PIN mới `1234` 2 lần → **Đổi PIN** → vào màn **Thông tin**, có ảnh, mã thẻ, số dư 0 | Thẻ tự sinh khóa AES K và cặp khóa RSA. K được bọc bằng khóa sinh từ PIN (PBKDF2-HMAC-SHA256, 100 vòng). **Chính thẻ** nhớ là PIN do quầy đặt: chưa đổi thì lệnh thanh toán và sửa thông tin bị thẻ trả `6911`. Mã thẻ: đơn vị cấp, ngày cấp, số thứ tự; đi theo tấm thẻ, còn HV001 đi theo người. Khóa công khai RSA lưu vào CSDL |
| 6 | **Nạp tiền** `2.000.000` (VNĐ), nhập PIN Admin sai `11112222` | "PIN Admin không đúng", số dư vẫn 0 | Phần mềm so PIN Admin với bản băm trong CSDL trước khi gửi, nên nhập nhầm không làm khóa thẻ. Thẻ vẫn tự đòi PIN Admin khi nạp tiền: chương trình tự gửi lệnh nạp tiền mà không biết PIN Admin bị thẻ từ chối (AppletTest có thử) |
| 7 | Nhập lại PIN Admin đúng `87654321`, bấm **Nạp tiền** | "Đã nạp 2.000.000 VNĐ. Số dư: 2.000.000 VNĐ." | Thẻ cộng số dư (đã mã hóa), ký giao dịch; máy tính kiểm tra chữ ký bằng khóa công khai rồi mới ghi CSDL |
| 8 | **Mua gói** → chọn Gói 12 tháng (2.800.000 VNĐ) → Thanh toán | Báo số dư không đủ, hỏi có nạp bằng QR không: bấm **No**. Số dư vẫn 2.000.000 VNĐ | Phần mềm hỏi trước cho tiện; thẻ cũng tự kiểm tra, lệnh thanh toán quá số dư bị trả mã lỗi 6910 (AppletTest có thử) |
| 9 | Chọn Gói 3 tháng → Thanh toán → Yes. Sau đó bấm **Mua gói** lần nữa | Số dư 1.200.000 VNĐ, hạn gói = hôm nay + 3 tháng. Lần sau báo "Gói 3 tháng còn hiệu lực đến …" và không cho mua | Hội viên tự thanh toán bằng số dư (chỉ cần PIN); giao dịch cũng ký RSA. Mỗi lúc chỉ có một gói: hết gói (hoặc đúng ngày cuối) mới đăng ký gói khác, nên tên gói và hạn gói luôn khớp nhau |
| 10 | Quay lại, bấm **Lịch sử** | 2 giao dịch, cột Chữ ký "Hợp lệ" | Lịch sử nằm trong CSDL, có số thứ tự giao dịch chống gửi lại |
| 11 | Quay lại màn Thông tin, bấm **Đổi mã PIN**: PIN hiện tại `1234`, PIN mới `5678` 2 lần → **Đổi PIN** | "Đã đổi mã PIN", thông tin, ảnh, số dư còn nguyên | Hội viên đổi PIN lúc nào cũng được, PIN mới phải khác PIN cũ và không được là `1111`. Thẻ chỉ bọc lại K theo PIN mới (salt mới), dữ liệu không phải mã hóa lại |
| 12 | **Đăng xuất**, **Kết nối**, nhập PIN cũ `1234` 3 lần | Lần 1: "còn 2 lần", lần 2: "còn 1 lần", lần 3: "Nhập sai mã PIN 3 lần, thẻ tạm khóa 1 phút", nút Xác nhận đếm ngược. Hết giờ nhập `5678` vào được, không cần nhân viên | Thẻ không có đồng hồ nên phần mềm tính giờ; rút thẻ cắm lại vẫn phải chờ. Thẻ vẫn tự đếm: sai 9 lần liên tiếp thì OwnerPIN khóa cứng, chặn người nhặt được thẻ dò PIN bằng chương trình riêng |
| 13 | (Khi thẻ khóa cứng sau 9 lần sai; demo nhanh thì bấm luôn, không cần khóa) Hội viên mang thẻ ra quầy. Nhân viên bấm **Quay lại** (rút thẻ), **Quản trị**, cắm thẻ của hội viên ở Khay thẻ, chọn dòng HV001 → **Mở khóa thẻ** → nhập PIN Admin → OK. Kết nối, đăng nhập bằng `5678` | Vào được màn Thông tin, dữ liệu còn nguyên | Mở khóa là việc của nhân viên quầy (phải đăng nhập Admin và nhập PIN Admin), hội viên dùng lại PIN cũ. Nhập sai PIN Admin thì hộp thoại hỏi lại, thẻ không bị trừ lượt thử. Phần mềm kiểm tra thẻ trong đầu đọc đúng là của hội viên đang chọn (khóa công khai). Màn Nhập PIN không có nút mở khóa, thẻ khóa cứng chỉ báo "mang thẻ tới quầy" |
| 14 | Hội viên quên PIN: ở màn **Quản trị**, cắm thẻ, chọn HV001 → **Đổi PIN** → nhập PIN Admin, PIN mới `2468` 2 lần → OK. Kết nối, đăng nhập bằng `2468`, đặt PIN riêng `3579` | Báo "Thẻ đang dùng PIN do quầy đặt", mở màn **Đổi PIN lần đầu**. Đổi xong thấy thông tin, ảnh, số dư 1.200.000 VNĐ vẫn còn | Thẻ lưu sẵn 1 bản K bọc bằng PIN Admin nên quên PIN không mất dữ liệu. Nhân viên biết `2468` nên thẻ bắt hội viên đổi sang PIN riêng |
| 15 | Đăng xuất, bấm **Check-in** (không nhập gì) | Tự hiện chữ xanh "MỜI VÀO – Lê Văn An, gói còn 92 ngày". Chờ hơn 1 phút, bấm **Quẹt lại**: chữ xanh dương "TẠM BIỆT – Lê Văn An, đã tập 1 phút". Quản trị hiện "Đang trong phòng" theo đúng trạng thái; bấm ô **Lượt check-in hôm nay** để xem giờ vào, giờ ra từng người | Quẹt thẻ không cần PIN: thẻ ký chuỗi ngẫu nhiên bằng RSA (chặn thẻ giả), CSDL cho biết thẻ chưa bị vô hiệu và gói còn hạn. Đang ở ngoài thì quẹt là check-in, đang trong phòng thì quẹt là check-out. Chống mượn thẻ: người đang trong phòng thì thẻ không check-in thêm được (đưa thẻ cho người khác quẹt chỉ là check-out). Quên check-out quá 6 giờ thì tự đóng |
| 16 | Bấm **Quản trị**. Bấm ô **Tổng doanh thu**, đổi sang **Theo năm**, bấm đúp một dòng, rồi **Đóng** | Thống kê: 1 hội viên còn hạn, 1 check-in hôm nay, tổng doanh thu 800.000 VNĐ, có cảnh báo (Sai PIN Admin ở bước 6). Bảng doanh thu: bán gói 800.000, nạp +2.000.000, hoàn 0, thực thu 2.000.000, tiền hội viên còn trong thẻ 1.200.000. Bấm đúp thì hiện 2 giao dịch | Màn tổng quan cho chủ phòng gym, lấy hết từ CSDL. Doanh thu là tiền bán gói; tiền nạp là hội viên gửi trước, chưa mua gì thì còn phải hoàn nên không tính là doanh thu |
| 17 | **Gói tập** → thêm "Gói 2 tháng", 2 tháng, giá `550.000` → **Thêm**; chọn dòng đó → **Ngừng/mở bán** | Gói mới hiện trong bảng, trạng thái "Ngừng bán"; màn Đăng ký gói tập không còn thấy gói này | Admin tự quản lý bảng giá, gói ngừng bán vẫn giữ trong lịch sử |
| 18 | Quay lại màn **Quản trị** (danh sách hội viên nằm ngay dưới các ô số liệu), gõ "An", **Tìm**. Bấm ô **Sắp hết hạn** hoặc chọn bộ lọc để lọc danh sách | Thấy HV001, Gói 3 tháng, Còn hạn, mã thẻ `GYM-…-000001`, Thẻ số 1, 1 lượt tập | Chỉ Admin tra cứu được, không cần thẻ. Gõ mã thẻ cũng tìm ra hội viên |
| 19 | Về màn Kết nối, bấm **Quản trị** → **Đăng xuất**; Kết nối, đăng nhập `3579`, bấm **Nạp tiền** | Không có lựa chọn "Tiền mặt tại quầy", phần mềm hỏi luôn PIN hội viên để nạp bằng QR. Bấm **Hủy** | Nạp tiền mặt là việc của Admin; hội viên chỉ tự nạp qua cổng thanh toán (bước 27), không xem được danh sách người khác |
| 20 | **Thẻ giả**: trong JCIDE bấm Run lại (thẻ trắng khác), chạy `java tools/FakeCard.java HV001 "Lê Văn An" 1234`, rồi Kết nối và đăng nhập `1234` | "Thẻ không hợp lệ: chữ ký không khớp khóa công khai đã đăng ký", quay về màn Kết nối | Thẻ giả chép được thông tin nhưng không có khóa riêng RSA của thẻ thật, nên không ký đúng được |
| 21 | **Báo mất**: Quản trị (đăng nhập lại `admin`) → chọn HV001 → **Báo mất thẻ** → Yes | Cột Thẻ: "Đã báo mất" | Thẻ thật đã mất ở bước 20 (Run lại simulator). Khóa công khai cũ bị đưa vào danh sách thẻ mất, ai nhặt được thẻ cũ cũng bị từ chối |
| 22 | **Cấp lại thẻ**: chọn HV001 → **Cấp lại thẻ**; trong JCIDE bấm Run lại; **Kết nối** | Màn "Cấp lại thẻ cho HV001", thông tin điền sẵn, mã HV khóa | Chỉ cấp lại cho hội viên đã báo mất, thẻ hỏng hoặc đã hủy thẻ. Thẻ hỏng / khóa PIN Admin thì dùng nút **Đổi thẻ hỏng**, quy trình giống hệt |
| 23 | Chọn ảnh, nhập PIN Admin `87654321` → **Khởi tạo thẻ** (thẻ mới lại dùng PIN mặc định `1111`). Phần mềm về màn Kết nối: **Kết nối**, nhập `1111`, đặt PIN riêng `1357` | "Đã cấp lại thẻ… Mã thẻ mới: GYM-…-000002… Số dư của thẻ cũ đã được chuyển sang thẻ mới". Đổi PIN xong thấy số dư 1.200.000 VNĐ, gói và hạn gói giữ nguyên | Số dư lấy từ CSDL (giao dịch cuối có chữ ký hợp lệ của thẻ cũ), nạp vào thẻ mới bằng giao dịch "Chuyển số dư" cũng ký RSA |
| 24 | Quản trị → **Nhật ký**, chọn "Chỉ cảnh báo" | Thấy: Sai PIN Admin, Phát hiện thẻ giả, Báo mất thẻ | Mọi thao tác đều ghi nhật ký kèm Admin thực hiện; cảnh báo lọc riêng |
| 25 | Quản trị → **Đổi PIN Admin**: PIN hiện tại `87654321`, PIN mới `13572468` 2 lần → **Đổi PIN Admin**. Về màn Kết nối, Kết nối, đăng nhập `1357`, **Nạp tiền** → **Tiền mặt tại quầy** `100.000` với PIN Admin `13572468` | Phần mềm hỏi PIN Admin cũ: nhập `87654321` → nạp thành công | Đổi PIN Admin chung khi nhân viên nghỉ việc. CSDL lưu PIN theo phiên bản; thẻ cũ được đổi sang PIN mới bằng lệnh CHANGE_ADMIN_PIN ngay lần đầu Admin thao tác, dữ liệu giữ nguyên |
| 26 | **Khay thẻ đã lưu**: Đăng xuất. Ở khay **Thẻ đã lưu** bên phải có thẻ "HV001 – Lê Văn An" (tự lưu khi phát hành / cấp lại trên JCIDE). Bấm **Cắm thẻ** → nhập PIN `1357` | Vào màn Thông tin của HV001 dù JCIDE đã Run sang thẻ khác. Bấm **Rút thẻ** ở khay để rút | Khay đa thẻ là thẻ **mô phỏng bằng phần mềm** (cùng bộ lệnh APDU với applet) để demo nhiều thẻ khi JCIDE chỉ có một thẻ và mất thẻ mỗi lần Run. Đây là chế độ demo, nêu ở phần Hạn chế |
| 27 | **Nạp tiền QR**: cắm thẻ HV001 từ khay, đăng nhập `1357`, bấm **Nạp tiền** → **Quét mã QR** → nhập PIN `1357` → số tiền `200.000` → **Tạo mã QR** → **Mở QR trên trình duyệt** → **Xác nhận thanh toán** (phần mềm vừa mở lại thì nhân viên nhập PIN Admin một lần để bật nạp QR) | Hộp thoại báo "Thanh toán QR thành công", số dư tăng 200.000 VNĐ | Hai cách nạp tiền: hội viên tự nạp qua QR (mô phỏng cổng thanh toán, không cần nhân viên), hoặc nạp tiền mặt tại quầy (cần Admin + PIN Admin). Nút VNPay Sandbox dùng cổng thử nghiệm thật của VNPay, kết quả xác thực bằng chữ ký HMAC-SHA512 |
| 28 | (Nói, không cần chờ) | | **Quên mật khẩu**: màn Đăng nhập Admin → Quên mật khẩu, nhập mã khôi phục. **Quên PIN Admin**: màn Đổi PIN Admin → Quên PIN Admin, cũng bằng mã khôi phục. Admin không thao tác 5 phút thì tự đăng xuất. Màn Nhập PIN có nút **Quay lại** để rút thẻ cắm nhầm |
| 29 | **Hủy thẻ** (hội viên không tập nữa, làm cuối cùng): rút thẻ, Quản trị → chọn HV001 → **Hủy thẻ** → Yes → nhập PIN Admin | Hộp thoại nêu số dư hoàn tiền mặt và gói sẽ dừng. Cột Thẻ: "Đã hủy", tổng hội viên giảm 1; cắm lại thẻ đó thì bị từ chối. **Lịch sử giao dịch** có thêm dòng "Hoàn tiền" màu đỏ, bảng **Doanh thu** (bấm ô Tổng doanh thu) có tiền hoàn, thực thu giảm đúng số đó, còn tổng doanh thu không đổi | Không cần có thẻ trong tay. Hoàn số dư theo CSDL, không hoàn tiền gói còn lại; hồ sơ, giao dịch, nhật ký vẫn giữ. Muốn tập lại thì **Cấp lại thẻ** bằng mã HV cũ, số dư bắt đầu từ 0 |

## Kiểm thử tự động (chạy trước buổi demo để chắc chắn)

AppletTest và ScenarioTest cần thẻ trắng (bấm Run lại trong JCIDE trước khi chạy). Chạy từ thư mục `gym-card`, build `desktop` trước:

```
java tools/AppletTest.java
```
132 phép thử cho 17 lệnh APDU của applet (gồm nạp tiền đòi PIN Admin, đổi PIN Admin, mã thẻ, bắt buộc đổi PIN do quầy đặt).

```
java -cp "desktop/target/classes;%USERPROFILE%/.m2/repository/org/xerial/sqlite-jdbc/3.46.1.0/sqlite-jdbc-3.46.1.0.jar;%USERPROFILE%/.m2/repository/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar;%USERPROFILE%/.m2/repository/com/formdev/flatlaf/3.5.1/flatlaf-3.5.1.jar" tools/ScenarioTest.java
```
Lượt 1, 82 phép thử: cả kịch bản trên qua các lớp dịch vụ, PIN Admin chung (chặn sai trước khi gửi xuống thẻ), đổi PIN Admin và cập nhật thẻ cũ, đối chiếu số dư, check-in / check-out không PIN, quên check-out, thẻ giả, giao dịch gửi lại, nhật ký, thống kê, gói tập, đổi mật khẩu Admin, báo mất thẻ.

Lượt 2: bấm Run lại trong JCIDE (thẻ trắng mới), chạy lại đúng lệnh trên kèm tham số `reissue` ở cuối. 10 phép thử: cấp lại thẻ, mã thẻ mới và chuyển số dư.

```
java -cp "desktop/target/classes;%USERPROFILE%/.m2/repository/org/xerial/sqlite-jdbc/3.46.1.0/sqlite-jdbc-3.46.1.0.jar;%USERPROFILE%/.m2/repository/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar;%USERPROFILE%/.m2/repository/com/formdev/flatlaf/3.5.1/flatlaf-3.5.1.jar" tools/VirtualCardTest.java
```
54 phép thử, không cần JCIDE: khay đa thẻ ảo (phát hành, cắm lại thẻ cũ, khóa / mở khóa PIN, bắt buộc đổi PIN, check-in / check-out, báo mất), mỗi lúc chỉ một gói tập, hủy thẻ và đăng ký lại, nâng cấp CSDL bản cũ còn PIN dạng rõ, nạp tiền QR sandbox, chữ ký VNPay.

DbCheck (34 phép thử lớp CSDL, không cần thẻ) và lệnh chạy trên MySQL: xem README.
