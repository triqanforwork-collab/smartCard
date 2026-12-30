# Thẻ hội viên phòng gym – Smart Card 2026

Applet Java Card lưu thông tin, ảnh và ví của hội viên (mã hóa AES, khóa bảo vệ bằng PBKDF2 từ PIN, chữ ký RSA cho mỗi giao dịch)
và phần mềm quầy lễ tân trên máy tính (Java Swing, CSDL SQLite hoặc MySQL). Kèm theo khay đa thẻ ảo để demo nhiều thẻ
và mô phỏng nạp tiền bằng QR / VNPay Sandbox.

Hướng dẫn chi tiết từng màn hình: [docs/HDSD_The_hoi_vien_Gym.docx](docs/HDSD_The_hoi_vien_Gym.docx).
Kịch bản demo: [docs/KICH_BAN_DEMO.md](docs/KICH_BAN_DEMO.md). Bảng lệnh APDU: [docs/APDU.md](docs/APDU.md).
Danh sách chức năng: [docs/Quan_ly_chuc_nang.xlsx](docs/Quan_ly_chuc_nang.xlsx).

## Cấu trúc

```
gym-card/
├── applet/                 project JCIDE (mở GymApplet.jcsln), Java Card 2.2.2
│   └── src/gym/GymApplet.java
├── desktop/                phần mềm máy tính (Maven, mở bằng NetBeans)
│   ├── db.properties.example   mẫu cấu hình MySQL
│   └── src/main/java/gym/desktop/
│       ├── CardService.java       gửi lệnh APDU tới thẻ (đầu đọc JCIDE hoặc đầu đọc ảo đa thẻ)
│       ├── MemberService.java     phát hành, đăng nhập, đối chiếu số dư, báo mất / hủy / cấp lại, check-in / check-out quẹt thẻ
│       ├── WalletService.java     nạp tiền, thanh toán gói, kiểm tra chữ ký RSA
│       ├── Database.java          CSDL: hội viên, giao dịch, gói tập, Admin, nhật ký, check-in, thẻ ảo
│       ├── VirtualCard*.java      khay đa thẻ ảo: thẻ mô phỏng bằng phần mềm, lưu trong CSDL
│       ├── QrPaymentServer.java   trang thanh toán QR sandbox (web server cục bộ, cổng 8888)
│       ├── VnPaySandbox.java      cổng VNPay Sandbox (chữ ký HMAC-SHA512)
│       ├── MainFrame.java         cửa sổ chính, quyền Admin
│       └── screens/               các màn hình, khay thẻ (CardDockPanel), hộp thoại QR (QrPayDialog)
├── tools/                  chương trình kiểm thử
├── docs/                   HDSD, kịch bản demo, bảng APDU, danh sách chức năng
└── docker-compose.yml      MySQL 8.4 + phpMyAdmin (tùy chọn)
```

## Cài đặt và chạy

Cần: JDK 17+, NetBeans, JCIDE (cài vào `C:\JavaCardKit`). Thư mục `gym-card` phải nằm ở đường dẫn không dấu, không dấu cách.

1. **Thẻ JCIDE:** trong JCIDE vào **Tool → Options → Run/Debug**, tick **JCVM Started by IDE** và **Enable PCSC Interface** (làm 1 lần).
   Mở `applet/GymApplet.jcsln`, bấm **Ctrl+F7** rồi **Run**, đợi dòng `You can send apdu with PC/SC interface now`.
2. **Phần mềm:** NetBeans → **Open Project** → `desktop`, bấm **F6**.
   Chọn đầu đọc **JAVACOS Virtual Contact Reader 0** → **Kết nối**. Lần đầu bấm **Quản trị** để tạo tài khoản Admin
   và đặt PIN Admin chung của phòng gym; phần mềm hiện **mã khôi phục** (dùng khi quên mật khẩu / PIN Admin), nhớ chép lại.

Mỗi lần bấm Run trong JCIDE là một thẻ trắng mới. Thẻ phát hành trên JCIDE được tự lưu thành **thẻ ảo** ở khay
**Thẻ đã lưu** bên phải cửa sổ: bấm **Cắm thẻ** để dùng lại thẻ đó (đầu đọc **Đầu đọc thẻ ảo (Đa thẻ)**), **Rút thẻ** để đổi thẻ khác.

### Dùng MySQL (tùy chọn)

Mặc định dữ liệu nằm trong file `desktop/gym.db` (SQLite, tự tạo). Muốn dùng MySQL, chọn một trong hai cách:

- **MySQL cài trên máy:** `CREATE DATABASE gym CHARACTER SET utf8mb4;`
- **Docker:** trong `gym-card` chạy `docker compose up -d` (MySQL ở cổng 3307, phpMyAdmin ở http://localhost:8088, tài khoản `root` / `root`).

Sau đó chép `desktop/db.properties.example` thành `desktop/db.properties`, điền `url` (Docker: `jdbc:mysql://localhost:3307/gym`),
`user`, `password`. Chạy phần mềm, các bảng tự tạo. Xóa `db.properties` là quay về SQLite.
`db.properties` đã nằm trong `.gitignore`. Dữ liệu trong `gym.db` không tự chuyển sang MySQL.

### Nạp tiền QR / VNPay Sandbox

Hội viên đăng nhập thẻ, bấm **Nạp tiền** (hoặc **Mua gói** khi số dư không đủ), nhập PIN của mình, chọn số tiền, bấm **Tạo mã QR**.
Quét QR bằng điện thoại cùng Wi-Fi (hoặc **Mở QR trên trình duyệt**) rồi bấm **Xác nhận thanh toán**: phần mềm tự nạp tiền vào thẻ.
Nút **VNPay Sandbox** dùng cổng thử nghiệm thật của VNPay; lần đầu nhập `vnp_TmnCode`, `vnp_HashSecret`
(đăng ký miễn phí tại https://sandbox.vnpayment.vn/devreg/, lưu vào `vnpay.properties`, đã nằm trong `.gitignore`).

## Kiểm thử

| Lệnh (chạy trong `gym-card`) | Kết quả |
|---|---|
| `java tools/AppletTest.java` | 132/132, 17 lệnh APDU (cần thẻ trắng JCIDE) |
| `java -cp "%CP%" tools/ScenarioTest.java` | 82 phép thử, kịch bản đầy đủ qua các lớp dịch vụ (cần thẻ trắng JCIDE) |
| `java -cp "%CP%" tools/ScenarioTest.java reissue` | 10/10, cấp lại thẻ (bấm Run lại trong JCIDE trước) |
| `java -cp "%CP%" tools/DbCheck.java [url user mật_khẩu]` | 36/36, lớp CSDL, không cần thẻ; có url thì chạy trên MySQL (tên CSDL phải chứa `test`) |
| `java -cp "%CP%" tools/VirtualCardTest.java` | 61/61, khay đa thẻ ảo, quy tắc đăng ký gói, hủy thẻ, chặn cấp lại / hủy khi giao dịch trong CSDL bị sửa, nâng cấp CSDL bản cũ, nạp tiền QR sandbox, chữ ký VNPay; không cần JCIDE |
| `java tools/FakeCard.java HV001 "Lê Văn An" 1234` | tạo thẻ giả để demo phát hiện thẻ giả |

`%CP%` (sau khi build trong NetBeans):
```
set M=%USERPROFILE%/.m2/repository
set CP=desktop/target/classes;%M%/org/xerial/sqlite-jdbc/3.46.1.0/sqlite-jdbc-3.46.1.0.jar;%M%/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar;%M%/com/mysql/mysql-connector-j/8.4.0/mysql-connector-j-8.4.0.jar;%M%/com/formdev/flatlaf/3.5.1/flatlaf-3.5.1.jar
```

## Hạn chế và hướng phát triển

**Hạn chế**
- **Khay đa thẻ ảo chỉ là bản mô phỏng bằng phần mềm** để demo nhiều thẻ khi chỉ có trình giả lập JCIDE (JCIDE mất thẻ mỗi lần Run).
  Mỗi thẻ phát hành trên JCIDE được tự lưu thành một thẻ ảo có cặp khóa RSA riêng (khóa riêng của thẻ thật không lấy ra được).
  PIN và PIN Admin của thẻ ảo chỉ lưu dạng băm PBKDF2 (salt riêng, 100 000 vòng), nhưng thông tin, ảnh và khóa riêng RSA của thẻ ảo
  vẫn nằm dạng rõ trong bảng `virtual_cards`. Thẻ ảo vì vậy không có tính chống nhân bản và bảo vệ khóa như thẻ thật.
- **PIN ngắn:** PIN 4 chữ số chỉ có 10 000 khả năng. Ai lấy được bản băm trong CSDL vẫn dò ra PIN trong vài phút; trên thẻ thật thì
  `OwnerPIN` khóa cứng sau 9 lần sai liên tiếp nên không dò được. Phần mềm quầy bắt chờ 1 phút sau mỗi 3 lần sai (thẻ không có đồng hồ nên không tự tính giờ được). PBKDF2 trên thẻ chạy 100 vòng (hằng `KDF_ITER`), chưa đo trên thẻ vật lý.
- **Nạp tiền QR là sandbox mô phỏng:** trang thanh toán có nút "Xác nhận thanh toán" không đi kèm tiền thật; web server mở cổng 8888
  cho cả mạng LAN để điện thoại quét được; PIN Admin cho lệnh nạp tiền lấy từ phiên làm việc (nhân viên nhập một lần, chỉ giữ trong RAM) để hội viên tự nạp.
  VNPay Sandbox chỉ xác nhận qua URL trả về trên máy quầy (127.0.0.1), chưa có IPN server-to-server.
- Chữ ký giao dịch dùng RSA-1024 kèm SHA-1 (giới hạn của Java Card 2.2.2).
- Chưa chạy trên thẻ và đầu đọc thật; một quầy, một đầu đọc, một tài khoản Admin; MySQL trong Docker dùng mật khẩu mặc định.

**Hướng phát triển**
- Nạp applet vào thẻ Java Card thật (thay cho thẻ ảo), dùng Java Card 3.x với RSA-2048 hoặc ECDSA và SHA-256.
- Nạp tiền qua cổng thanh toán thật: xác nhận bằng IPN, máy chủ ký lệnh nạp bằng khóa riêng thay cho PIN Admin, không lấy PIN tự động.
- Nhiều tài khoản Admin có phân quyền, ứng dụng web / di động cho hội viên.

## Quy tắc khi sửa code

- Đổi định dạng INIT, GET_STATUS hoặc cách sinh KEK thì phải Build lại applet và phát hành lại thẻ: bản applet và bản phần mềm phải cùng đời.
- Đổi lệnh APDU thì sửa cùng lúc `docs/APDU.md`, `GymApplet.java`, `CardService.java` và bản mô phỏng `VirtualCard.java`.
- Applet: comment không dấu (JCIDE dùng windows-1252), chỉ dùng `byte`/`short`, ép kiểu `(short) (a + b)`.
- Giao diện không tự dựng APDU, chỉ gọi `CardService` / các lớp Service.
- Màn hình sửa bằng tab **Design** của NetBeans; không sửa tay `initComponents`; commit cả `.form` lẫn `.java`.
