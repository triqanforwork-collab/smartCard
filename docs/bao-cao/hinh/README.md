# Hình dùng trong báo cáo

| Thư mục | Nội dung |
|---|---|
| `so-do/` | 8 sơ đồ PNG (độ phân giải gấp đôi) để chèn vào Word. Tên file theo số hình trong báo cáo |
| `man-hinh/` | 20 ảnh chụp màn hình phần mềm (sinh bằng `Shots.java` của HDSD) |
| `_svg/` | Bản SVG của 5 sơ đồ archify (vector, chú thích đã Việt hóa) |
| `_nguon/` | Script `ve_so_do.py` sinh 3 sơ đồ còn lại (use case, bọc khóa, điều hướng) |

## Sơ đồ

| File | Hình | Nguồn |
|---|---|---|
| `h1-2_use-case.png` | 1.1 Sơ đồ use case tổng quát | `_nguon/ve_so_do.py` |
| `h1-3_kien-truc.png` | 1.2 Kiến trúc tổng thể | archify `.archify/architecture-he-thong-*` |
| `h1-4_boc-khoa.png` | 1.3 Thiết kế khóa trên thẻ | `_nguon/ve_so_do.py` |
| `h1-6_vong-doi-the.png` | 1.4 Vòng đời trạng thái thẻ | archify `.archify/lifecycle-the-*` |
| `h1-7_dang-nhap.png` | 1.5 Tuần tự đăng nhập, phát hiện thẻ giả | archify `.archify/sequence-dang-nhap-*` |
| `h1-8_nap-tien.png` | 1.6 Tuần tự nạp tiền có chữ ký RSA | archify `.archify/sequence-nap-tien-*` |
| `h1-9_erd.png` | 1.7 Sơ đồ quan hệ thực thể CSDL | archify `.archify/erd-csdl-*` |
| `h1-10_dieu-huong.png` | 1.8 Điều hướng màn hình | `_nguon/ve_so_do.py` |

## Sinh lại

- 3 sơ đồ tự vẽ: `python _nguon/ve_so_do.py`, rồi chụp HTML bằng Chrome headless
  (`--force-device-scale-factor=2 --window-size=<rộng>,<cao> --screenshot=...`).
- 5 sơ đồ archify: sửa `candidate.json` trong `.archify/...`, chạy `archify finalize`, xuất SVG bằng `export-svg.mjs ... light`
  vào `_svg/`, rồi chụp PNG như trên.
- Báo cáo Word: từ `docs/bao-cao` chạy `node _nguon/bao_cao.js Bao_cao_The_hoi_vien_Gym.docx`
  (cần gói `docx` qua `NODE_PATH`), mở bằng Word và cập nhật mục lục (References → Update Table).
