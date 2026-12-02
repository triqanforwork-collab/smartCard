# Thẻ hội viên phòng gym – Báo cáo tiến độ lần 1

## 1. Bài toán

Phòng gym cấp cho mỗi hội viên một **thẻ thông minh (Java Card)**. Thẻ thay cho thẻ giấy và sổ ghi chép ở quầy:

- Thẻ lưu **thông tin hội viên** (mã hội viên, họ tên, ngày sinh, số điện thoại, gói tập, hạn gói) và **ảnh chân dung**.
- Muốn xem hay sửa thông tin trên thẻ phải nhập **mã PIN** của hội viên. Nhập sai **3 lần** thì thẻ tự khóa, chỉ Admin của phòng gym mở được bằng **PIN Admin**.
- Phần mềm ở quầy lễ tân (máy tính) giao tiếp với thẻ qua đầu đọc: phát hành thẻ, đăng nhập, xem / sửa thông tin, đổi PIN, mở khóa thẻ; quản lý hội viên, gói tập, tài khoản Admin, nhật ký hoạt động.
- Về sau thẻ còn có **ví điện tử** để nạp tiền và gia hạn gói, và **quẹt thẻ check-in / check-out** không cần PIN.

**Người dùng:**

| Vai trò | Làm gì |
|---|---|
| Hội viên | Cắm thẻ, nhập PIN, xem / sửa thông tin của mình, đổi PIN |
| Admin (lễ tân, quản lý) | Đăng nhập phần mềm bằng tài khoản Admin; phát hành thẻ, mở khóa thẻ, đặt lại PIN khi hội viên quên, báo mất / cấp lại thẻ, quản lý gói tập, xem nhật ký |

**Kiến trúc:** 3 khối

```
[Thẻ Java Card: GymApplet]  <-- APDU qua đầu đọc PC/SC -->  [Phần mềm quầy: Java Swing]  <-->  [CSDL SQLite / MySQL]
  PIN, PIN Admin, thông tin, ảnh                              màn hình, nghiệp vụ                 hội viên, gói tập, Admin, nhật ký
```

PIN không lưu trong CSDL: PIN chỉ nằm trên thẻ (đối tượng `OwnerPIN`). Mật khẩu Admin và PIN Admin chung trong CSDL chỉ lưu bản băm PBKDF2.

## 2. Phạm vi lần 1 so với yêu cầu

| Yêu cầu tối thiểu lần 1 | Đã làm | Ở đâu |
|---|---|---|
| Lên được giao diện cho phần mềm trên máy tính | 16 màn hình Java Swing (kéo thả NetBeans), đủ cả các màn của lần sau | `desktop/src/main/java/gym/desktop/screens/` |
| Ý tưởng chung, mô tả rõ ràng, chi tiết các chức năng | File này (mục 1, 3) và danh sách chức năng | `docs/MO_TA_LAN1.md`, `docs/Quan_ly_chuc_nang.xlsx` |
| Tạo mã PIN, thay đổi, kiểm tra mã PIN, giới hạn số lần nhập sai | `INIT` đặt PIN, `VERIFY_PIN`, `CHANGE_PIN`, `OwnerPIN` 3 lần thử, `UNBLOCK`, `RESET_PIN` bằng PIN Admin | `GymApplet.java`, `CardService.java`, `MemberService.java` |
| Triển khai lưu thông tin lên thẻ | `INIT` ghi thông tin lúc phát hành, `GET_INFO` / `UPDATE_INFO`, ảnh `GET_PHOTO` / `SET_PHOTO` theo đoạn 240 byte; ghi trong giao dịch Java Card | `GymApplet.java` |

Thông tin trên thẻ **lưu dạng rõ** ở lần này. Mã hóa AES và xác thực thẻ bằng RSA là yêu cầu của lần 2.

## 3. Danh sách chức năng và mốc triển khai

| Nhóm | Chức năng | Mô tả | Lần |
|---|---|---|---|
| Thẻ | Phát hành thẻ mới | Admin nhập thông tin, ảnh, PIN hội viên, PIN Admin; thẻ trắng được ghi dữ liệu, hội viên lưu vào CSDL | **1** |
| Thẻ | Nhận biết thẻ khi kết nối | Thẻ trắng → màn Khởi tạo (cần Admin); thẻ đã phát hành → màn Nhập PIN | **1** |
| Thẻ | Ảnh hội viên trên thẻ | Ảnh tự thu nhỏ, nén dưới 10 KB, ghi từng đoạn 240 byte | **1** |
| Thẻ | Báo mất / đổi thẻ hỏng / cấp lại thẻ | Vô hiệu thẻ cũ trong CSDL (thẻ cũ nhập đúng PIN vẫn bị từ chối), phát hành thẻ mới với thông tin cũ | **1** |
| Hội viên | Đăng nhập bằng PIN | Thẻ kiểm tra PIN, phần mềm đọc thông tin và đối chiếu CSDL | **1** |
| Hội viên | Xem / sửa thông tin | Đọc thông tin, ảnh từ thẻ; sửa rồi ghi lại lên thẻ và CSDL | **1** |
| Hội viên | Đổi PIN | Nhập PIN cũ, PIN mới (4–8 chữ số) | **1** |
| Hội viên | Khóa thẻ khi sai PIN 3 lần | Thẻ trả `63Cx` (còn x lần), `6983` (đã khóa) | **1** |
| Hội viên | Mở khóa thẻ / đặt lại PIN khi quên | Admin dùng PIN Admin; mở khóa giữ PIN cũ, đặt lại thì đặt PIN mới | **1** |
| Admin | Tài khoản Admin | Tạo tài khoản đầu tiên, đăng nhập, đổi mật khẩu, quên mật khẩu bằng mã khôi phục, tự đăng xuất sau 5 phút | **1** |
| Admin | PIN Admin chung | Đặt / đổi PIN Admin theo phiên bản; phần mềm kiểm tra PIN Admin trước khi gửi xuống thẻ (sai không làm thẻ mất lượt thử) | **1** |
| Admin | Danh sách hội viên, gói tập, nhật ký, thống kê | Tra cứu hội viên, thêm / sửa / ngừng bán gói, xem nhật ký thao tác và cảnh báo | **1** |
| CSDL | SQLite hoặc MySQL | Mặc định file `gym.db`; có `db.properties` thì dùng MySQL | **1** |
| Bảo mật | Mã hóa AES dữ liệu trên thẻ | Khóa K ngẫu nhiên, bọc bằng khóa sinh từ SHA-256(salt + PIN); đổi PIN không phải mã hóa lại dữ liệu | 2 |
| Bảo mật | Xác thực thẻ bằng RSA, phát hiện thẻ giả | Thẻ sinh cặp khóa RSA-1024, ký nonce ngẫu nhiên; phần mềm kiểm tra bằng khóa công khai đã lưu | 2 |
| Ví | Xem số dư, nạp tiền, gia hạn gói | Số dư mã hóa trên thẻ; mỗi giao dịch thẻ ký RSA, phần mềm kiểm tra chữ ký, chống gửi lại | 3 |
| Ví | Lịch sử giao dịch, nạp tiền QR | Giao dịch đã ký lưu trong CSDL; nạp qua QR / VNPay sandbox | 3 |
| Check in/out | Quẹt thẻ không cần PIN | Xác thực thẻ bằng RSA; đang ở ngoài thì vào, đang trong phòng thì ra; chống mượn thẻ | 3 |

Các màn của lần 2, lần 3 (Nạp tiền, Gia hạn gói, Check-in) đã có giao diện; bấm vào thì phần mềm báo *"sẽ được triển khai ở lần báo cáo sau"*.

## 4. Lệnh APDU của lần 1

CLA = `B0`, AID applet `47594D4341524401`. Chi tiết: [APDU.md](APDU.md).

| INS | Lệnh | Cần PIN |
|---|---|---|
| `01` | GET_STATUS: trạng thái thẻ, số lần thử PIN còn lại | Không |
| `10` | INIT: đặt PIN, PIN Admin, ghi thông tin (1 lần) | Không |
| `20` | VERIFY_PIN | – |
| `21` | CHANGE_PIN | Tự kiểm tra PIN cũ |
| `22` | UNBLOCK (PIN Admin) | – |
| `23` | RESET_PIN (PIN Admin) | – |
| `24` | CHANGE_ADMIN_PIN | Tự kiểm tra PIN Admin cũ |
| `30` / `31` | GET_INFO / UPDATE_INFO | Có |
| `32` / `33` | GET_PHOTO / SET_PHOTO (offset ở P1P2) | Có |

## 5. Kịch bản demo lần 1 (khoảng 5–7 phút)

Chuẩn bị: JCIDE mở `applet/GymApplet.jcsln`, **Ctrl+F7** rồi **Run** (thẻ trắng); NetBeans mở `desktop`, **F6**.

| # | Thao tác | Kết quả cần thấy | Ý cần nói |
|---|---|---|---|
| 1 | Chọn đầu đọc JCIDE, bấm **Kết nối** khi chưa đăng nhập Admin | Báo "thẻ trắng, Admin cần đăng nhập" | Phần mềm đọc `GET_STATUS` để biết thẻ trắng hay đã phát hành |
| 2 | **Quản trị** → tạo tài khoản Admin, đặt PIN Admin chung (vd `87654321`) | Hiện mã khôi phục | Mật khẩu, PIN Admin chỉ lưu bản băm PBKDF2 |
| 3 | Về **Kết nối** → **Kết nối** → màn Khởi tạo: nhập thông tin, chọn ảnh `docs/anh-mau.jpg`, PIN `1234`, PIN Admin | "Khởi tạo thẻ thành công", sang màn Thông tin | Lệnh `INIT` chỉ chạy được 1 lần; ảnh gửi từng đoạn 240 byte |
| 4 | Sửa số điện thoại, bấm **Lưu** | "Đã lưu thông tin lên thẻ" | `UPDATE_INFO` ghi trong giao dịch Java Card |
| 5 | **Đổi PIN**: `1234` → `5678` | Đổi thành công | `CHANGE_PIN` kiểm tra PIN cũ trên thẻ |
| 6 | **Đăng xuất**, **Kết nối**, nhập sai PIN 3 lần | "còn 2 lần", "còn 1 lần", "Mã PIN đã bị khóa" | `OwnerPIN` giới hạn 3 lần thử, SW `63Cx` / `6983` |
| 7 | Admin → **Mở khóa thẻ**, nhập PIN Admin | Mở khóa thành công, đăng nhập lại bằng `5678` | `UNBLOCK` cần PIN Admin, PIN hội viên giữ nguyên |
| 8 | Quên PIN: Admin → **Đặt lại PIN** thành `2468` | Đăng nhập bằng `2468`, thông tin và ảnh còn nguyên | `RESET_PIN` |
| 9 | Bấm **Nạp tiền** hoặc **Check-in** | Báo "sẽ triển khai ở lần sau" | Giao diện đã có; ví và RSA làm ở lần 2, 3 |
| 10 | Debug Shell JCIDE: `/send B001000000` | `01 03 90 00` | Đọc từng byte của phản hồi APDU |

## 6. Kiểm thử

| Lệnh (trong thư mục project) | Kiểm tra |
|---|---|
| `java tools/AppletTest.java` | Toàn bộ lệnh APDU của lần 1 trên thẻ JCIDE (cần thẻ trắng: bấm Run trong JCIDE trước) |
| `java -cp "%CP%" tools/DbCheck.java` | Lớp CSDL, không cần thẻ (27/27) |

`%CP%`: xem README.
