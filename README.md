# Thẻ hội viên phòng gym – Smart Card 2026 (bản báo cáo lần 1)

Bản này chỉ gồm phần việc của **lần báo cáo 1**: giao diện phần mềm, mô tả chức năng, mã PIN (tạo, kiểm tra, đổi,
giới hạn 3 lần nhập sai, Admin mở khóa / đặt lại) và lưu thông tin, ảnh hội viên lên thẻ (chưa mã hóa).
Mã hóa AES, xác thực RSA (lần 2) và ví, check-in (lần 3) làm ở các nhánh sau.

Mô tả bài toán, phạm vi, danh sách chức năng, kịch bản demo: [docs/MO_TA_LAN1.md](docs/MO_TA_LAN1.md).
Bảng lệnh APDU: [docs/APDU.md](docs/APDU.md).

## Cấu trúc

```
gym-card-lan1/
├── applet/                 project JCIDE (mở GymApplet.jcsln), Java Card 2.2.2
│   └── src/gym/GymApplet.java     PIN, PIN Admin, thông tin, ảnh
├── desktop/                phần mềm máy tính (Maven, mở bằng NetBeans)
│   └── src/main/java/gym/desktop/
│       ├── CardService.java       gửi lệnh APDU tới thẻ
│       ├── MemberService.java     phát hành thẻ, đăng nhập, sửa thông tin, đổi PIN, mở khóa, cấp lại thẻ
│       ├── Database.java          CSDL: hội viên, gói tập, Admin, nhật ký
│       ├── MainFrame.java         cửa sổ chính, quyền Admin
│       └── screens/               các màn hình
├── tools/                  AppletTest (lệnh APDU), DbCheck (CSDL)
└── docs/                   mô tả lần 1, bảng APDU, danh sách chức năng
```

## Cài đặt và chạy

Cần: JDK 17+, NetBeans, JCIDE (cài vào `C:\JavaCardKit`). Thư mục project phải nằm ở đường dẫn không dấu, không dấu cách.

1. **Thẻ JCIDE:** trong JCIDE vào **Tool → Options → Run/Debug**, tick **JCVM Started by IDE** và **Enable PCSC Interface**.
   Mở `applet/GymApplet.jcsln`, bấm **Ctrl+F7** rồi **Run**, đợi dòng `You can send apdu with PC/SC interface now`.
2. **Phần mềm:** NetBeans → **Open Project** → `desktop`, bấm **F6**.
   Chọn đầu đọc **JAVACOS Virtual Contact Reader 0** → **Kết nối**. Lần đầu bấm **Quản trị** để tạo tài khoản Admin
   và đặt PIN Admin chung của phòng gym; phần mềm hiện **mã khôi phục**, nhớ chép lại.

Mỗi lần bấm Run trong JCIDE là một thẻ trắng mới.

**CSDL MySQL (Docker):** ở thư mục gốc chạy `docker compose up -d` (MySQL 8.4 cổng 3307, CSDL `gym`, root/root; phpMyAdmin ở http://localhost:8088), rồi chép
`desktop/db.properties.example` thành `desktop/db.properties`. Phần mềm tự tạo bảng lúc mở. Không có `db.properties`
thì phần mềm dùng SQLite `desktop/gym.db`. Dừng: `docker compose down` (dữ liệu giữ trong volume `mysql_data`).

## Kiểm thử

| Lệnh (chạy trong thư mục project) | Kết quả |
|---|---|
| `java tools/AppletTest.java` | lệnh APDU của lần 1 (cần thẻ trắng JCIDE) |
| `java -cp "%CP%" tools/DbCheck.java` | 27/27, lớp CSDL, không cần thẻ |

`%CP%` (sau khi build trong NetBeans):
```
set M=%USERPROFILE%/.m2/repository
set CP=desktop/target/classes;%M%/org/xerial/sqlite-jdbc/3.46.1.0/sqlite-jdbc-3.46.1.0.jar;%M%/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar;%M%/com/mysql/mysql-connector-j/8.4.0/mysql-connector-j-8.4.0.jar
```
