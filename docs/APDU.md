# Bảng lệnh APDU – Thẻ hội viên phòng gym

> **Bản báo cáo lần 1:** chỉ có lệnh PIN, thông tin và ảnh; dữ liệu lưu dạng rõ.
> Lần 2 thêm mã hóa AES và xác thực thẻ bằng RSA (`GET_PUBKEY 50`, `AUTH 51`); lần 3 thêm ví (`GET_BALANCE 40`, `TOPUP 41`, `PAY 42`).
> Hiện các lệnh đó thẻ trả `6D00`. Sửa bảng này thì sửa luôn hằng số ở 3 chỗ: file này, `applet/src/gym/GymApplet.java`, `desktop/src/main/java/gym/desktop/CardService.java`.

## AID

| | Giá trị | Ghi chú |
|---|---|---|
| Package AID | `47594D43415244` | "GYMCARD" |
| Applet AID | `47594D4341524401` | Desktop dùng AID này để `SELECT` |

## Quy ước chung

- **CLA = `B0`**. Số nhiều byte ghi theo thứ tự big-endian.
- **Cần PIN:** phải `VERIFY_PIN` thành công trước, nếu không thẻ trả `6982`.
- Rút thẻ hoặc chọn applet khác thì thẻ quên trạng thái đã nhập PIN.
- **PIN người dùng** và **PIN Admin** đều là chữ số ASCII dài 4–8 ký tự (PIN `1234` = `31 32 33 34`). Sai 3 lần thì PIN đó bị khoá.

## Danh sách lệnh

### Trạng thái và PIN

| INS | Tên | P1 P2 | Data gửi xuống | Thẻ trả về | Cần PIN |
|---|---|---|---|---|---|
| `01` | GET_STATUS | `00 00` | – | `[trạng thái][số lần thử PIN còn lại]` | Không |
| `10` | INIT | `00 00` | `[độ dài PIN][PIN][độ dài PIN Admin][PIN Admin][thông tin]` | – | Không, chỉ chạy được 1 lần |
| `20` | VERIFY_PIN | `00 00` | `[PIN]` | – | – |
| `21` | CHANGE_PIN | `00 00` | `[độ dài PIN cũ][PIN cũ][PIN mới]` | – | – (tự kiểm tra PIN cũ) |
| `22` | UNBLOCK | `00 00` | `[PIN Admin]` | – | – |
| `23` | RESET_PIN | `00 00` | `[độ dài PIN Admin][PIN Admin][PIN mới]` | – | – |
| `24` | CHANGE_ADMIN_PIN | `00 00` | `[độ dài PIN Admin cũ][PIN Admin cũ][PIN Admin mới]` | – | – (tự kiểm tra PIN Admin cũ) |

- **Trạng thái** trong GET_STATUS: `00` thẻ trắng, `01` đã khởi tạo, `02` PIN người dùng đã bị khoá.
- **UNBLOCK:** Admin mở khoá, PIN người dùng giữ nguyên, số lần thử về lại 3.
- **RESET_PIN:** hội viên quên PIN. Admin đặt PIN mới; thông tin và ảnh vẫn còn nguyên.
- **CHANGE_ADMIN_PIN:** đổi PIN Admin của thẻ (khi phòng gym đổi PIN Admin chung). PIN hội viên và dữ liệu giữ nguyên.
- Ghi thông tin và ảnh nằm trong giao dịch Java Card (`beginTransaction` / `commitTransaction`): rút thẻ giữa chừng thì thẻ giữ nguyên bản cũ.
- Phần mềm giữ bản băm PBKDF2 của PIN Admin chung (theo phiên bản) và kiểm tra trước khi gửi lệnh có PIN Admin, nên nhập sai trên phần mềm không làm thẻ mất lượt thử. PIN Admin bị khoá (sai 3 lần gửi thẳng tới thẻ) thì không gỡ được: Admin đổi thẻ mới cho hội viên.

### Thông tin và ảnh

| INS | Tên | P1 P2 | Data gửi xuống | Thẻ trả về | Cần PIN |
|---|---|---|---|---|---|
| `30` | GET_INFO | `00 00` | – | `[thông tin]` | Có |
| `31` | UPDATE_INFO | `00 00` | `[thông tin]` | – | Có |
| `32` | GET_PHOTO | offset (2 byte) | – (Le = `F0`) | tối đa 240 byte ảnh tính từ offset | Có |
| `33` | SET_PHOTO | offset (2 byte) | 1 đoạn ảnh, tối đa 240 byte | – | Có |

## Định dạng dữ liệu

**Thông tin hội viên:** tối đa **200 byte**. Desktop ghép 6 trường bằng ký tự xuống dòng `\n` (`0A`), mã UTF-8, theo thứ tự:

```
maHV \n hoTen \n ngaySinh \n sdt \n goiTap \n hanGoi
```

Lớp `MemberInfo.java` bên desktop ghép và tách sẵn. Thẻ lưu nguyên khối, không tách trường.

**Ảnh:** JPEG đã thu nhỏ, tối đa **10240 byte**.
- Ghi: `SET_PHOTO` lần lượt với offset `0, 240, 480…`. Offset phải là bội số của 240; offset `0` nghĩa là bắt đầu ảnh mới. Độ dài ảnh = offset + số byte của đoạn cuối cùng.
- Đọc: `GET_PHOTO` với offset `0, 240, 480…`, Le = `F0`. Thẻ trả **ít hơn 240 byte** (có thể 0) là đã hết ảnh.

## Mã phản hồi (SW)

| SW | Ý nghĩa |
|---|---|
| `9000` | Thành công |
| `63Cx` | Sai PIN (hoặc PIN Admin), còn `x` lần thử |
| `6983` | PIN đã bị khoá |
| `6982` | Chưa nhập PIN |
| `6985` | Sai điều kiện: thẻ chưa khởi tạo, hoặc gọi INIT lần 2 |
| `6700` | Sai độ dài dữ liệu |
| `6A80` | Dữ liệu sai: PIN không phải 4–8 chữ số, offset ảnh sai |
| `6A82` | Không tìm thấy applet (sai AID hoặc JCIDE chưa Run) |
| `6D00` | INS không tồn tại (gồm các lệnh của lần 2, lần 3) |
| `6E00` | Sai CLA (phải là `B0`) |

## Thử bằng Debug Shell của JCIDE

```
/select 47594D4341524401      -> 90 00
/send B001000000              -> 00 03 90 00   (thẻ trắng, còn 3 lần thử)
```
