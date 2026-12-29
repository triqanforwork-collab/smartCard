"""Sinh 3 sơ đồ còn thiếu cho báo cáo (diagram-design, skin mặc định, font hỗ trợ tiếng Việt).
Chạy: python ve_so_do.py  -> tạo h1-2_use-case.html, h1-4_boc-khoa.html, h1-10_dieu-huong.html cạnh file này.
"""
import os
from xml.sax.saxutils import escape as e

HERE = os.path.dirname(os.path.abspath(__file__))
PAPER, INK, MUTED, SOFT, ACCENT, TINT, LINK = '#f5f5f5', '#2d3142', '#4f5d75', '#5a6580', '#bf4520', 'rgba(191,69,32,0.08)', '#2e5aa8'
SANS = "'Be Vietnam Pro', 'Segoe UI', sans-serif"
MONO = "'Roboto Mono', Consolas, monospace"


def page(slug, title, desc, w, h, body):
    return f"""<!DOCTYPE html>
<html lang="vi"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>{e(title)}</title>
<link href="https://fonts.googleapis.com/css2?family=Be+Vietnam+Pro:wght@400;500;600&family=Noto+Serif:ital@1&family=Roboto+Mono:wght@400;500&display=swap" rel="stylesheet">
<style>*{{margin:0;padding:0;box-sizing:border-box}} body{{background:{PAPER}}} .diagram-container{{width:100%;overflow-x:auto}} svg{{width:100%;min-width:{w}px;display:block}}
@media print{{.diagram-container{{overflow-x:visible}} svg{{min-width:0}}}}</style></head>
<body><div class="diagram-container">
<svg viewBox="0 0 {w} {h}" xmlns="http://www.w3.org/2000/svg" role="img" aria-labelledby="{slug}-title {slug}-desc">
<title id="{slug}-title">{e(title)}</title>
<desc id="{slug}-desc">{e(desc)}</desc>
<defs>
<marker id="arrow" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto"><polygon points="0 0, 8 3, 0 6" fill="{MUTED}"/></marker>
<marker id="arrow-accent" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto"><polygon points="0 0, 8 3, 0 6" fill="{ACCENT}"/></marker>
<marker id="arrow-link" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto"><polygon points="0 0, 8 3, 0 6" fill="{LINK}"/></marker>
</defs>
<rect width="100%" height="100%" fill="{PAPER}"/>
{body}
</svg></div></body></html>
"""


def path(d, kind='muted', dash=False, end=True):
    col = {'muted': MUTED, 'accent': ACCENT, 'link': LINK}[kind]
    mk = {'muted': 'arrow', 'accent': 'arrow-accent', 'link': 'arrow-link'}[kind]
    return (f'<path d="{d}" fill="none" stroke="{col}" stroke-width="{1.6 if kind == "accent" else 1.2}"'
            + (' stroke-dasharray="5,4"' if dash else '') + (f' marker-end="url(#{mk})"' if end else '') + '/>')


def label(x, y, text, color=MUTED, anchor='middle'):
    """Nhãn mũi tên: chữ in hoa, nền giấy che đường."""
    w = len(text) * 6.6 + 12
    x0 = x - w / 2 if anchor == 'middle' else (x if anchor == 'start' else x - w)
    tx = x0 + w / 2
    return (f'<rect x="{x0:.0f}" y="{y - 10}" width="{w:.0f}" height="16" fill="{PAPER}"/>'
            f'<text x="{tx:.0f}" y="{y + 2}" text-anchor="middle" font-family="{MONO}" font-size="10" letter-spacing="0.06em" fill="{color}">{e(text)}</text>')


def box(x, y, w, h, name, sub=None, kind='step', tag=None):
    fill, stroke, sw = {'step': ('#ffffff', INK, 1), 'focal': (TINT, ACCENT, 1.4), 'store': ('#ececec', MUTED, 1),
                        'ext': (PAPER, MUTED, 1), 'security': ('#ffffff', INK, 1)}[kind]
    dash = ' stroke-dasharray="4,3"' if kind == 'ext' else ''
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="6" fill="{PAPER}"/>',
           f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="6" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"{dash}/>']
    lines = name.split('\n')
    subs = sub.split('\n') if sub else []
    total = len(lines) * 17 + len(subs) * 14
    ty = y + h / 2 - total / 2 + 13
    if tag:
        tw = len(tag) * 6.4 + 10
        out.append(f'<rect x="{x + w - tw - 6}" y="{y + 6}" width="{tw:.0f}" height="14" rx="2" fill="none" stroke="{ACCENT if kind == "focal" else SOFT}" stroke-width="0.8"/>'
                   f'<text x="{x + w - tw / 2 - 6:.0f}" y="{y + 16}" text-anchor="middle" font-family="{MONO}" font-size="8.5" letter-spacing="0.08em" fill="{ACCENT if kind == "focal" else SOFT}">{e(tag)}</text>')
        ty += 9
    for ln in lines:
        out.append(f'<text x="{x + w / 2}" y="{ty:.0f}" text-anchor="middle" font-family="{SANS}" font-size="14" font-weight="600" fill="{INK}">{e(ln)}</text>')
        ty += 17
    for s in subs:
        out.append(f'<text x="{x + w / 2}" y="{ty:.0f}" text-anchor="middle" font-family="{MONO}" font-size="10.5" fill="{SOFT}">{e(s)}</text>')
        ty += 14
    return '\n'.join(out)


def legend(y, items):
    out, x = [f'<line x1="40" y1="{y - 18}" x2="{40 + 900}" y2="{y - 18}" stroke="rgba(45,49,66,0.12)"/>'], 40
    for kind, text in items:
        if kind in ('focal', 'step', 'store', 'ext'):
            fill, stroke = {'focal': (TINT, ACCENT), 'step': ('#ffffff', INK), 'store': ('#ececec', MUTED), 'ext': (PAPER, MUTED)}[kind]
            dash = ' stroke-dasharray="4,3"' if kind == 'ext' else ''
            out.append(f'<rect x="{x}" y="{y - 8}" width="22" height="14" rx="3" fill="{fill}" stroke="{stroke}"{dash}/>')
        elif kind == 'tag':
            out.append(f'<rect x="{x}" y="{y - 7}" width="34" height="13" rx="2" fill="none" stroke="{SOFT}" stroke-width="0.8"/>'
                       f'<text x="{x + 17}" y="{y + 3}" text-anchor="middle" font-family="{MONO}" font-size="8.5" fill="{SOFT}">ADMIN</text>')
            x += 12
        else:  # đường
            col = {'line': MUTED, 'line-accent': ACCENT, 'line-dash': MUTED}[kind]
            out.append(f'<line x1="{x}" y1="{y}" x2="{x + 24}" y2="{y}" stroke="{col}" stroke-width="1.4"' + (' stroke-dasharray="5,4"' if kind == 'line-dash' else '') + '/>')
        out.append(f'<text x="{x + 32}" y="{y + 4}" font-family="{SANS}" font-size="12" fill="{MUTED}">{e(text)}</text>')
        x += 32 + len(text) * 6.8 + 28
    return '\n'.join(out)


# ---------------------------------------------------------------- 1. Use case
def actor(cx, cy, name):
    return (f'<circle cx="{cx}" cy="{cy - 34}" r="11" fill="#ffffff" stroke="{INK}" stroke-width="1.3"/>'
            f'<path d="M{cx} {cy - 23} V{cy + 6} M{cx - 18} {cy - 12} H{cx + 18} M{cx} {cy + 6} L{cx - 14} {cy + 28} M{cx} {cy + 6} L{cx + 14} {cy + 28}" fill="none" stroke="{INK}" stroke-width="1.3"/>'
            f'<text x="{cx}" y="{cy + 50}" text-anchor="middle" font-family="{SANS}" font-size="14" font-weight="600" fill="{INK}">{e(name)}</text>')


def usecase(cx, cy, text, focal=False):
    fill, stroke = (TINT, ACCENT) if focal else ('#ffffff', INK)
    return (f'<ellipse cx="{cx}" cy="{cy}" rx="124" ry="22" fill="{fill}" stroke="{stroke}" stroke-width="{1.4 if focal else 1}"/>'
            f'<text x="{cx}" y="{cy + 5}" text-anchor="middle" font-family="{SANS}" font-size="13" font-weight="500" fill="{INK}">{e(text)}</text>')


def use_case():
    W, H = 1000, 600
    mem = ['Đăng nhập bằng PIN', 'Xem, sửa thông tin cá nhân', 'Đổi PIN', 'Gia hạn gói tập', 'Tự nạp tiền bằng QR', 'Check-in / check-out']
    adm = ['Đăng nhập Admin', 'Phát hành thẻ', 'Nạp tiền tại quầy', 'Mở khóa, đặt lại PIN', 'Báo mất, cấp lại thẻ', 'Quản lý hội viên, gói tập', 'Xem thống kê, nhật ký']
    mx, ax = 370, 650
    my = [116 + i * 64 for i in range(6)]
    ay = [84 + i * 64 for i in range(7)]
    b = [f'<rect x="200" y="44" width="600" height="472" rx="8" fill="none" stroke="{SOFT}" stroke-width="1" stroke-dasharray="6,4"/>',
         f'<text x="216" y="66" font-family="{MONO}" font-size="10.5" letter-spacing="0.12em" fill="{SOFT}">HỆ THỐNG THẺ HỘI VIÊN PHÒNG GYM</text>']
    # đường nối (vẽ trước): thanh dọc + nhánh ngang
    b.append(f'<path d="M104 280 H170 M170 {my[0]} V{my[-1]}" fill="none" stroke="{MUTED}" stroke-width="1.2"/>')
    b += [f'<path d="M170 {y} H{mx - 124}" fill="none" stroke="{MUTED}" stroke-width="1.2"/>' for y in my]
    b.append(f'<path d="M896 280 H830 M830 {ay[0]} V{ay[-1]}" fill="none" stroke="{MUTED}" stroke-width="1.2"/>')
    b += [f'<path d="M830 {y} H{ax + 124}" fill="none" stroke="{MUTED}" stroke-width="1.2"/>' for y in ay]
    b.append(actor(80, 280, 'Hội viên'))
    b.append(actor(920, 280, 'Admin / Lễ tân'))
    b += [usecase(mx, y, t, focal=(i == 0)) for i, (y, t) in enumerate(zip(my, mem))]
    b += [usecase(ax, y, t, focal=(i == 1)) for i, (y, t) in enumerate(zip(ay, adm))]
    b.append(legend(568, [('focal', 'Chức năng then chốt về bảo mật'), ('step', 'Ca sử dụng'), ('line', 'Tác nhân thực hiện')]))
    return page('use-case', 'Sơ đồ use case tổng quát', 'Hội viên và Admin cùng 13 ca sử dụng chính của hệ thống thẻ hội viên phòng gym.', W, H, '\n'.join(b))


# ---------------------------------------------------------------- 2. Bọc khóa
def boc_khoa():
    W, H = 1000, 560
    b = []
    # đường nối trước
    for y, kind in ((92, 'muted'), (412, 'muted')):
        b.append(path(f'M240 {y} H288'))
        b.append(path(f'M488 {y} H536'))
        b.append(path(f'M716 {y} H764'))
    b.append(path('M626 220 V128', 'accent'))           # K -> bọc theo PIN
    b.append(path('M626 284 V376', 'accent'))           # K -> bọc theo PIN Admin
    b.append(path('M716 252 H764', 'accent'))           # K -> mã hóa dữ liệu
    b.append(label(636, 172, 'ĐẦU VÀO', ACCENT, 'start'))
    b.append(label(636, 332, 'ĐẦU VÀO', ACCENT, 'start'))
    # nút
    b.append(box(40, 60, 200, 64, 'PIN hội viên', '+ salt 16 byte'))
    b.append(box(288, 60, 200, 64, 'PBKDF2-HMAC-SHA256', 'KEK = 16 byte đầu'))
    b.append(box(536, 60, 180, 64, 'AES-128 ECB', 'bọc K'))
    b.append(box(764, 60, 196, 64, 'K bọc theo PIN', 'userWrappedK · EEPROM', 'store'))
    b.append(box(536, 220, 180, 64, 'Khóa chính K', 'AES-128 · sinh lúc INIT', 'focal'))
    b.append(box(764, 220, 196, 64, 'AES-128 CBC', 'IV mới mỗi lần ghi'))
    b.append(box(40, 380, 200, 64, 'PIN Admin', '+ salt 16 byte'))
    b.append(box(288, 380, 200, 64, 'PBKDF2-HMAC-SHA256', 'KEK = 16 byte đầu'))
    b.append(box(536, 380, 180, 64, 'AES-128 ECB', 'bọc K'))
    b.append(box(764, 380, 196, 64, 'K bọc theo PIN Admin', 'adminWrappedK · EEPROM', 'store'))
    b.append(f'<text x="862" y="308" text-anchor="middle" font-family="{MONO}" font-size="10.5" fill="{SOFT}">→ thông tin, ảnh, ví (bản mã)</text>')
    b.append(f'<text x="40" y="236" font-family="Noto Serif, serif" font-style="italic" font-size="15" fill="{MUTED}">Đổi PIN chỉ bọc lại K theo PIN mới,</text>'
             f'<text x="40" y="256" font-family="Noto Serif, serif" font-style="italic" font-size="15" fill="{MUTED}">dữ liệu đã mã hóa giữ nguyên.</text>'
             f'<text x="40" y="284" font-family="Noto Serif, serif" font-style="italic" font-size="15" fill="{MUTED}">K chỉ nằm trong RAM khi đã nhập PIN,</text>'
             f'<text x="40" y="304" font-family="Noto Serif, serif" font-style="italic" font-size="15" fill="{MUTED}">rút thẻ là mất.</text>')
    b.append(legend(512, [('focal', 'Khóa chính'), ('step', 'Phép tính trên thẻ'), ('store', 'Lưu trên EEPROM'), ('line-accent', 'Dùng khóa K')]))
    return page('boc-khoa', 'Thiết kế khóa trên thẻ', 'Khóa chính K được bọc bằng khóa sinh từ PIN hội viên và từ PIN Admin; K mã hóa toàn bộ dữ liệu trên thẻ.', W, H, '\n'.join(b))


# ---------------------------------------------------------------- 3. Điều hướng màn hình
def dieu_huong():
    W, H = 1080, 640
    b = []
    # bus từ màn Kết nối thẻ tới 4 màn cột 1
    b.append(path('M220 320 H252', end=False))
    b.append(f'<path d="M252 160 V520" fill="none" stroke="{MUTED}" stroke-width="1.2"/>')
    for y in (160, 280, 400, 520):
        b.append(path(f'M252 {y} H296'))
    b.append(path('M386 132 V92'))                                       # Nhập PIN -> Mở khóa
    b.append(label(394, 112, 'SAI 3 LẦN', MUTED, 'start'))
    b.append(path('M476 160 H548', 'accent'))                            # Nhập PIN -> Thông tin
    b.append(label(512, 146, 'PIN ĐÚNG', ACCENT))
    b.append(path('M476 280 H612 V188'))                                 # Khởi tạo -> Thông tin
    b.append(label(544, 266, 'PHÁT HÀNH', MUTED))
    b.append(path('M728 160 H800'))                                      # Thông tin -> nhóm hội viên
    b.append(path('M476 520 H548'))                                      # Đăng nhập Admin -> Quản trị
    b.append(label(512, 506, 'ĐÚNG MK', MUTED))
    b.append(path('M728 520 H800'))                                      # Quản trị -> nhóm quản trị
    # nút
    b.append(box(40, 292, 180, 56, 'Kết nối thẻ', 'màn hình đầu', 'focal'))
    b.append(box(296, 36, 180, 56, 'Mở khóa thẻ', 'bằng PIN Admin'))
    b.append(box(296, 132, 180, 56, 'Nhập mã PIN'))
    b.append(box(296, 248, 180, 64, 'Khởi tạo thẻ', 'thẻ trắng', tag='ADMIN'))
    b.append(box(296, 372, 180, 56, 'Check-in', 'quẹt thẻ, không PIN'))
    b.append(box(296, 492, 180, 56, 'Đăng nhập Admin', 'mật khẩu'))
    b.append(box(548, 132, 180, 56, 'Thông tin hội viên', 'ảnh, gói, số dư', 'focal'))
    b.append(box(548, 488, 180, 64, 'Quản trị', 'thống kê', tag='ADMIN'))
    b.append(box(800, 104, 240, 112, 'Chức năng hội viên', 'Đổi PIN\nGia hạn gói tập\nNạp tiền (quầy / QR)\nLịch sử giao dịch'))
    b.append(box(800, 452, 240, 136, 'Màn quản trị', 'Danh sách hội viên\n(báo mất, đổi thẻ, cấp lại)\nGói tập · Nhật ký\nĐổi mật khẩu Admin\nĐổi PIN Admin', tag='ADMIN'))
    b.append(legend(616, [('focal', 'Màn chính'), ('step', 'Màn hình'), ('tag', 'Cần đăng nhập Admin'), ('line-accent', 'Luồng đăng nhập hội viên')]))
    return page('dieu-huong', 'Sơ đồ điều hướng màn hình', 'Từ màn Kết nối thẻ, hội viên vào bằng PIN, Admin vào bằng mật khẩu; màn quản trị chỉ mở sau khi Admin đăng nhập.', W, H, '\n'.join(b))


for name, fn in (('h1-2_use-case', use_case), ('h1-4_boc-khoa', boc_khoa), ('h1-10_dieu-huong', dieu_huong)):
    with open(os.path.join(HERE, name + '.html'), 'w', encoding='utf-8') as f:
        f.write(fn())
    print(name)
