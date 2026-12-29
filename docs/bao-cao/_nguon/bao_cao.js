// Sinh báo cáo Word. Chạy (từ thư mục docs/bao-cao):
//   NODE_PATH=<thư mục có node_modules/docx> node _nguon/bao_cao.js Bao_cao_The_hoi_vien_Gym.docx
const fs = require('fs');
const path = require('path');
const {
  Document, Packer, Paragraph, TextRun, Table, TableRow, TableCell, WidthType, ShadingType, AlignmentType,
  HeadingLevel, LevelFormat, PageBreak, TableOfContents, Footer, PageNumber, ImageRun, BorderStyle, SectionType,
} = require('docx');

const ROOT = path.join(__dirname, '..');
const HINH = path.join(ROOT, 'hinh');
const FONT = 'Times New Roman';
const MONO = 'Consolas';
const TEXT_W = 9071; // A4 21 cm - lề trái 3 cm - lề phải 2 cm = 16 cm (DXA)

// ------------------------------------------------------------------ tiện ích
const run = (t) => (t instanceof TextRun ? t : new TextRun(t));   // phần tử đã là TextRun thì giữ nguyên, không bọc lại (bọc lại làm mất chữ)
const b = (t) => ({ text: t, bold: true });
const i = (t) => ({ text: t, italics: true });
const c = (t) => ({ text: t, font: MONO, size: 22 });
const P = (text, o = {}) => new Paragraph({
  spacing: { after: 120, line: 312 }, alignment: AlignmentType.JUSTIFIED, indent: { firstLine: 567 }, ...o,
  children: (Array.isArray(text) ? text : [text]).map(run),
});
const B = (text, lvl = 0) => new Paragraph({
  spacing: { after: 80, line: 312 }, alignment: AlignmentType.LEFT, numbering: { reference: 'bul', level: lvl },
  children: (Array.isArray(text) ? text : [text]).map(run),
});
let numRef = 0;
const newList = () => `n${++numRef}`;
const N = (text, ref) => new Paragraph({
  spacing: { after: 80, line: 312 }, alignment: AlignmentType.JUSTIFIED, numbering: { reference: ref, level: 0 },
  children: (Array.isArray(text) ? text : [text]).map(run),
});
const H1 = (t) => new Paragraph({ heading: HeadingLevel.HEADING_1, pageBreakBefore: true, alignment: AlignmentType.CENTER, children: [new TextRun(t)] });
const H2 = (t) => new Paragraph({ heading: HeadingLevel.HEADING_2, children: [new TextRun(t)] });
const H3 = (t) => new Paragraph({ heading: HeadingLevel.HEADING_3, children: [new TextRun(t)] });

let chapter = 0, fig = 0, tab = 0;
const startChapter = (n) => { chapter = n; fig = 0; tab = 0; };

function image(rel, caption, widthPx = 600) {
  const file = path.join(HINH, rel);
  const buf = fs.readFileSync(file);
  const w = buf.readUInt32BE(16), h = buf.readUInt32BE(20); // kích thước PNG
  const width = Math.min(widthPx, 605);
  let height = Math.round(width * h / w);
  if (height > 760) { height = 760; }
  const realW = Math.round(height * w / h);
  return [
    new Paragraph({ alignment: AlignmentType.CENTER, spacing: { before: 120, after: 60 }, keepNext: true,
      children: [new ImageRun({ type: 'png', data: buf, transformation: { width: realW, height } })] }),
    new Paragraph({ style: 'ChuThichHinh', children: [new TextRun(`Hình ${chapter}.${++fig}. ${caption}`)] }),
  ];
}

function table(widths, rows, caption, o = {}) {
  const total = widths.reduce((a, x) => a + x, 0);
  const scaled = widths.map((x) => Math.round(x * TEXT_W / total));
  const t = new Table({
    width: { size: TEXT_W, type: WidthType.DXA }, columnWidths: scaled,
    rows: rows.map((r, ri) => new TableRow({
      tableHeader: ri === 0, cantSplit: true,
      children: r.map((cell, j) => new TableCell({
        width: { size: scaled[j], type: WidthType.DXA },
        margins: { top: 50, bottom: 50, left: 90, right: 90 },
        shading: ri === 0 ? { type: ShadingType.CLEAR, fill: 'D9E2F3', color: 'auto' } : undefined,
        children: String(cell).split('\n').map((line) => new Paragraph({
          spacing: { after: 0, line: 264 }, alignment: ri === 0 ? AlignmentType.CENTER : AlignmentType.LEFT,
          children: [new TextRun({ text: line, bold: ri === 0, size: 22, font: o.mono && j === (o.monoCol ?? 0) && ri > 0 ? MONO : FONT })],
        })),
      })),
    })),
  });
  return [
    new Paragraph({ style: 'ChuThichBang', keepNext: true, children: [new TextRun(`Bảng ${chapter}.${++tab}. ${caption}`)] }),
    t,
    new Paragraph({ spacing: { after: 120 }, children: [] }),
  ];
}

function code(lines, title) {
  const out = [];
  if (title) out.push(new Paragraph({ style: 'ChuThichBang', keepNext: true, children: [new TextRun(`Đoạn mã ${chapter}.${++tab}. ${title}`)] }));
  out.push(new Table({
    width: { size: TEXT_W, type: WidthType.DXA }, columnWidths: [TEXT_W],
    rows: [new TableRow({ children: [new TableCell({
      width: { size: TEXT_W, type: WidthType.DXA }, margins: { top: 80, bottom: 80, left: 140, right: 100 },
      shading: { type: ShadingType.CLEAR, fill: 'F3F4F6', color: 'auto' },
      borders: { top: { style: BorderStyle.SINGLE, size: 4, color: 'BFC3CC' }, bottom: { style: BorderStyle.SINGLE, size: 4, color: 'BFC3CC' },
        left: { style: BorderStyle.SINGLE, size: 4, color: 'BFC3CC' }, right: { style: BorderStyle.SINGLE, size: 4, color: 'BFC3CC' } },
      // Dòng dài tự xuống dòng, phần xuống dòng thụt thêm 4 ký tự (1 ký tự Consolas 9pt ≈ 108 twip)
      children: lines.replace(/^\n+|\s+$/g, '').split('\n').map((l) => {
        const lead = l.length - l.trimStart().length;
        return new Paragraph({ spacing: { after: 0, line: 240 }, alignment: AlignmentType.LEFT,
          indent: { left: (lead + 4) * 108, hanging: 4 * 108 },
          children: [new TextRun({ text: l.trimStart(), font: MONO, size: 18 })] });
      }),
    })] })],
  }));
  out.push(new Paragraph({ spacing: { after: 120 }, children: [] }));
  return out;
}

const center = (t, o = {}) => new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 80 }, ...o.p,
  children: [new TextRun({ text: t, ...o })] });
const plainH = (t) => new Paragraph({ alignment: AlignmentType.CENTER, spacing: { before: 240, after: 240 }, pageBreakBefore: true,
  children: [new TextRun({ text: t, bold: true, size: 30 })] });

// ------------------------------------------------------------------ phần đầu
const front = [
  center('BAN CƠ YẾU CHÍNH PHỦ', { size: 26 }),
  center('HỌC VIỆN KỸ THUẬT MẬT MÃ', { bold: true, size: 28 }),
  center('KHOA AN TOÀN THÔNG TIN', { bold: true, size: 26, p: { spacing: { after: 1400 } } }),
  center('BÁO CÁO BÀI TẬP LỚN', { bold: true, size: 36, p: { spacing: { after: 160 } } }),
  center('HỌC PHẦN: CÔNG NGHỆ THẺ THÔNG MINH', { size: 28, p: { spacing: { after: 900 } } }),
  center('ĐỀ TÀI', { bold: true, size: 28 }),
  center('XÂY DỰNG HỆ THỐNG THẺ HỘI VIÊN PHÒNG GYM', { bold: true, size: 34, color: '1F4E79' }),
  center('TRÊN NỀN TẢNG JAVA CARD', { bold: true, size: 34, color: '1F4E79', p: { spacing: { after: 1400 } } }),
  new Paragraph({ indent: { left: 2800 }, spacing: { after: 80 }, children: [new TextRun({ text: 'Giảng viên hướng dẫn: ', bold: true }), new TextRun('……………………………')] }),
  new Paragraph({ indent: { left: 2800 }, spacing: { after: 80 }, children: [new TextRun({ text: 'Lớp: ', bold: true }), new TextRun('……………    '), new TextRun({ text: 'Nhóm: ', bold: true }), new TextRun('……')] }),
  new Paragraph({ indent: { left: 2800 }, spacing: { after: 80 }, children: [new TextRun({ text: 'Sinh viên thực hiện:', bold: true })] }),
  ...['Quân', 'Tài', 'Quyền', 'Tuấn Anh'].map((n) => new Paragraph({ indent: { left: 3300 }, spacing: { after: 40 },
    children: [new TextRun(`${n} – MSSV: ……………`)] })),
  center('Hà Nội, 2026', { p: { spacing: { before: 1500 } } }),

  plainH('MỤC LỤC'),
  new TableOfContents('Mục lục', { hyperlink: true, headingStyleRange: '1-3' }),

  plainH('DANH MỤC HÌNH VẼ'),
  new TableOfContents('Danh mục hình', { hyperlink: true, stylesWithLevels: [{ styleName: 'ChuThichHinh', level: 1 }] }),

  plainH('DANH MỤC BẢNG VÀ ĐOẠN MÃ'),
  new TableOfContents('Danh mục bảng', { hyperlink: true, stylesWithLevels: [{ styleName: 'ChuThichBang', level: 1 }] }),

  plainH('DANH MỤC TỪ VIẾT TẮT'),
  ...(() => { chapter = 0; return []; })(),
  new Table({
    width: { size: TEXT_W, type: WidthType.DXA }, columnWidths: [1800, 3300, 3971],
    rows: [['Viết tắt', 'Tiếng Anh', 'Ý nghĩa'],
      ['AES', 'Advanced Encryption Standard', 'Mã khối đối xứng, dùng khóa 128 bit'],
      ['AID', 'Application Identifier', 'Mã định danh applet trên thẻ'],
      ['APDU', 'Application Protocol Data Unit', 'Gói lệnh / phản hồi giữa máy tính và thẻ'],
      ['CBC / ECB', 'Cipher Block Chaining / Electronic Codebook', 'Các chế độ của mã khối'],
      ['CLA, INS, P1, P2', 'Class, Instruction, Parameters', 'Các trường đầu của lệnh APDU'],
      ['CSDL', 'Database', 'Cơ sở dữ liệu'],
      ['EEPROM', 'Electrically Erasable PROM', 'Bộ nhớ lâu dài của thẻ'],
      ['HMAC', 'Hash-based MAC', 'Mã xác thực thông điệp dựa trên hàm băm'],
      ['IV', 'Initialization Vector', 'Véc-tơ khởi tạo cho chế độ CBC'],
      ['JCIDE', 'Java Card IDE', 'Môi trường phát triển và giả lập thẻ'],
      ['K', 'Master key', 'Khóa chính AES của thẻ'],
      ['KEK', 'Key Encryption Key', 'Khóa dùng để bọc (mã hóa) khóa K'],
      ['PBKDF2', 'Password-Based Key Derivation Function 2', 'Hàm băm mật khẩu có salt và nhiều vòng lặp'],
      ['PC/SC', 'Personal Computer / Smart Card', 'Chuẩn giao tiếp đầu đọc thẻ trên máy tính'],
      ['PIN', 'Personal Identification Number', 'Mã số cá nhân để xác thực chủ thẻ'],
      ['RSA', 'Rivest–Shamir–Adleman', 'Hệ mật khóa công khai, dùng để ký'],
      ['SW', 'Status Word', 'Mã trạng thái 2 byte thẻ trả về'],
    ].map((r, ri) => new TableRow({ tableHeader: ri === 0, children: r.map((x, j) => new TableCell({
      width: { size: [1800, 3300, 3971][j], type: WidthType.DXA }, margins: { top: 40, bottom: 40, left: 90, right: 90 },
      shading: ri === 0 ? { type: ShadingType.CLEAR, fill: 'D9E2F3', color: 'auto' } : undefined,
      children: [new Paragraph({ spacing: { after: 0 }, children: [new TextRun({ text: x, bold: ri === 0 || j === 0, size: 22 })] })] })) })),
  }),

  plainH('LỜI MỞ ĐẦU'),
  P('Thẻ thông minh (smart card) là thẻ có gắn chip vi xử lý, có bộ nhớ riêng và chạy được chương trình. Khác với thẻ từ hay thẻ in mã vạch chỉ chứa một dãy số dễ sao chép, thẻ thông minh tự giữ bí mật bên trong chip, tự kiểm tra mã PIN và tự thực hiện các phép mã hóa. Nhờ vậy thẻ thông minh được dùng rộng rãi trong ngân hàng, giao thông, y tế, căn cước công dân và kiểm soát ra vào.'),
  P('Ở các phòng tập gym, việc quản lý hội viên hiện nay phần lớn dựa vào thẻ nhựa in mã vạch, thẻ từ hoặc sổ ghi tay. Các cách này có chung nhược điểm: thẻ dễ bị làm giả hoặc cho người khác mượn, số dư tài khoản và hạn gói tập nằm hoàn toàn trên máy chủ nên phụ thuộc vào sự trung thực của người vận hành, còn thông tin cá nhân của hội viên không được bảo vệ. Từ thực tế đó, nhóm chọn đề tài “Xây dựng hệ thống thẻ hội viên phòng gym trên nền tảng Java Card”.'),
  P('Hệ thống gồm một applet chạy trên thẻ Java Card và một phần mềm quầy lễ tân viết bằng Java Swing, có cơ sở dữ liệu. Thẻ lưu thông tin và ảnh của hội viên ở dạng mã hóa AES với khóa sinh từ mã PIN, có ví tiền điện tử, có cặp khóa RSA để chứng minh thẻ là thật và ký từng giao dịch nạp tiền, thanh toán. Phần mềm cho phép phát hành thẻ, đăng nhập bằng PIN, sửa thông tin, đổi PIN, nạp tiền, gia hạn gói tập, check-in vào phòng tập và quản trị hội viên.'),
  P('Theo yêu cầu của học phần, báo cáo gồm hai chương, không trình bày lại cơ sở lý thuyết:'),
  B([b('Chương 1 – Phân tích và thiết kế: '), 'nêu bài toán, phân tích yêu cầu và mối đe dọa, thiết kế kiến trúc, dữ liệu trên thẻ, bộ lệnh APDU, các luồng bảo mật, cơ sở dữ liệu và giao diện.']),
  B([b('Chương 2 – Cài đặt và thực nghiệm: '), 'môi trường cài đặt, các điểm chính khi cài đặt applet và phần mềm, kết quả chương trình, kiểm thử và đánh giá.']),
  P('Nhóm xin chân thành cảm ơn giảng viên đã hướng dẫn trong quá trình thực hiện đề tài. Do thời gian và kiến thức còn hạn chế, báo cáo khó tránh khỏi thiếu sót, nhóm rất mong nhận được góp ý để hoàn thiện hơn.'),
];

// ------------------------------------------------------------------ CHƯƠNG 1
startChapter(1);
const ch1 = [
  H1('CHƯƠNG 1. PHÂN TÍCH VÀ THIẾT KẾ'),

  H2('1.1. Bài toán'),
  H3('1.1.1. Hiện trạng'),
  P('Một phòng tập gym cỡ vừa thường có vài trăm đến vài nghìn hội viên, mỗi người mua một gói tập theo tháng, quý hoặc năm. Khi đến tập, hội viên xuất trình thẻ ở quầy lễ tân để được vào phòng; khi gói sắp hết hạn, hội viên nộp tiền để gia hạn. Nhiều phòng gym còn cho hội viên gửi tiền trước vào tài khoản để trả dần các dịch vụ.'),
  P('Cách quản lý phổ biến hiện nay có các vấn đề sau:'),
  B([b('Thẻ dễ làm giả và cho mượn: '), 'thẻ mã vạch hoặc thẻ từ chỉ chứa mã hội viên, chụp ảnh hoặc sao chép là có thẻ giống hệt. Một gói tập có thể bị nhiều người dùng chung.']),
  B([b('Số dư chỉ nằm trên máy chủ: '), 'nhân viên có quyền truy cập cơ sở dữ liệu có thể tự cộng tiền hay gia hạn gói mà không để lại dấu vết đáng tin cậy.']),
  B([b('Thông tin cá nhân không được bảo vệ: '), 'họ tên, ngày sinh, số điện thoại, ảnh hội viên lưu dạng rõ, mất thẻ hoặc lộ dữ liệu là lộ toàn bộ.']),
  B([b('Thao tác thủ công: '), 'tra cứu hạn gói, ghi lượt tập, thống kê doanh thu vẫn làm bằng sổ hoặc bảng tính.']),
  H3('1.1.2. Mục tiêu của đề tài'),
  P('Đề tài xây dựng một hệ thống thẻ hội viên dùng thẻ thông minh Java Card, đáp ứng yêu cầu chung của học phần và giải quyết các vấn đề trên:'),
  B('Xác thực chủ thẻ bằng mã PIN; PIN đổi được; nhập sai quá 3 lần thì thẻ tự khóa.'),
  B('Lưu thông tin cá nhân và ảnh của hội viên trên thẻ ở dạng mã hóa AES, khóa bảo vệ khóa AES sinh từ mã PIN bằng hàm dẫn xuất khóa PBKDF2; sửa được thông tin.'),
  B('Mỗi thẻ có mã thẻ (Card ID) có cấu trúc; PIN do quầy đặt phải được hội viên đổi trước khi dùng thẻ.'),
  B('Có ví tiền trên thẻ để nạp tiền và thanh toán gia hạn gói tập; mỗi giao dịch xác thực bằng PIN và được thẻ ký bằng RSA.'),
  B('Phát hiện thẻ giả: chỉ thẻ do phòng gym phát hành, giữ khóa riêng RSA, mới được chấp nhận.'),
  B('Phần mềm quầy giao tiếp với thẻ, có cơ sở dữ liệu, phân quyền Admin và hội viên, có check-in vào phòng tập, thống kê và nhật ký.'),
  H3('1.1.3. Phạm vi và giới hạn'),
  P('Hệ thống phục vụ một phòng gym với một quầy lễ tân và một đầu đọc thẻ. Applet được viết cho Java Card 2.2.2 và chạy trên trình giả lập của JCIDE thay cho thẻ thật. Vì JCIDE tạo lại thẻ trắng sau mỗi lần chạy, nhóm làm thêm một khay đa thẻ ảo bằng phần mềm để demo nhiều thẻ; tương tự, chức năng nạp tiền bằng mã QR và VNPay chỉ chạy ở chế độ sandbox. Hai chức năng mô phỏng này không có đầy đủ tính chất bảo mật của thẻ thật và được nêu ở phần hạn chế (mục 2.6).'),

  H2('1.2. Phân tích yêu cầu'),
  H3('1.2.1. Tác nhân'),
  ...table([2200, 6800], [
    ['Tác nhân', 'Mô tả'],
    ['Hội viên', 'Người tập có thẻ hội viên. Dùng thẻ và mã PIN để xem, sửa thông tin, đổi PIN, gia hạn gói tập, tự nạp tiền bằng QR; quẹt thẻ để check-in, check-out.'],
    ['Admin / Lễ tân', 'Nhân viên quầy. Đăng nhập phần mềm bằng tài khoản Admin, biết PIN Admin chung của phòng gym. Phát hành thẻ, nhận tiền mặt để nạp vào thẻ, mở khóa thẻ, báo mất và cấp lại thẻ, quản lý gói tập, xem thống kê và nhật ký.'],
    ['Thẻ Java Card', 'Tác nhân phụ. Tự kiểm tra PIN, giữ khóa, mã hóa dữ liệu, cộng trừ số dư và ký giao dịch; phần mềm không thể vượt qua thẻ.'],
  ], 'Các tác nhân của hệ thống'),
  H3('1.2.2. Sơ đồ use case'),
  P('Hình 1.1 là sơ đồ use case tổng quát. Hội viên thực hiện các chức năng gắn với thẻ của mình và luôn phải nhập PIN (trừ check-in chỉ cần quẹt thẻ). Admin thực hiện các chức năng quản trị và các chức năng cần PIN Admin như phát hành thẻ, nạp tiền tại quầy, mở khóa thẻ.'),
  ...image('so-do/h1-2_use-case.png', 'Sơ đồ use case tổng quát'),
  P([b('Đặc tả các use case chính')], { indent: { firstLine: 0 }, keepNext: true }),
  P('Ba use case quan trọng nhất về bảo mật được đặc tả chi tiết dưới đây; các use case còn lại có cấu trúc tương tự.'),
  ...table([2300, 6700], [
    ['Mục', 'Nội dung'],
    ['Tên use case', 'Đăng nhập bằng PIN'],
    ['Tác nhân', 'Hội viên (chính), thẻ Java Card (phụ)'],
    ['Tiền điều kiện', 'Thẻ đã phát hành, đang cắm vào đầu đọc; GET_STATUS trả 01'],
    ['Luồng chính', '1. Hội viên nhập PIN.\n2. Thẻ kiểm tra PIN, đúng thì mở khóa K vào RAM.\n3. Phần mềm đọc thông tin, lấy mã hội viên.\n4. Phần mềm kiểm tra hội viên có trong CSDL và thẻ chưa bị vô hiệu.\n5. Phần mềm gửi AUTH kèm nonce ngẫu nhiên, kiểm tra chữ ký bằng khóa công khai đã lưu.\n6. Đối chiếu số dư thẻ với CSDL, hiển thị màn Thông tin hội viên.'],
    ['Luồng thay thế', '2a. Sai PIN: báo số lần thử còn lại (63Cx); sai lần 3: thẻ khóa (6983), chuyển sang màn Mở khóa.\n4a. Thẻ chưa đăng ký hoặc đã báo mất: từ chối, ghi nhật ký cảnh báo.\n5a. Chữ ký sai: “Phát hiện thẻ giả”, ngắt thẻ, ghi nhật ký.\n6a. Số dư lệch: vẫn đăng nhập nhưng hiện cảnh báo và ghi nhật ký.'],
    ['Hậu điều kiện', 'Thẻ ở trạng thái Đã nhập PIN; rút thẻ hoặc đăng xuất thì K bị xóa'],
  ], 'Đặc tả use case Đăng nhập bằng PIN'),
  ...table([2300, 6700], [
    ['Mục', 'Nội dung'],
    ['Tên use case', 'Nạp tiền tại quầy'],
    ['Tác nhân', 'Admin / Lễ tân (chính), Hội viên, thẻ Java Card'],
    ['Tiền điều kiện', 'Admin đã đăng nhập phần mềm; hội viên đã đăng nhập thẻ bằng PIN; lễ tân đã nhận tiền mặt'],
    ['Luồng chính', '1. Lễ tân nhập số tiền và PIN Admin.\n2. Phần mềm so PIN Admin với bản băm trong CSDL.\n3. Phần mềm tạo nonce, gửi TOPUP kèm PIN Admin.\n4. Thẻ kiểm tra PIN Admin, cộng số dư, tăng số giao dịch, ký kết quả.\n5. Phần mềm kiểm tra số tiền, nonce, chữ ký và số thứ tự giao dịch.\n6. Ghi giao dịch và nhật ký vào CSDL, hiển thị số dư mới.'],
    ['Luồng thay thế', '2a. Sai PIN Admin: báo lỗi ngay, không gửi xuống thẻ.\n4a. Số dư vượt giới hạn 4 byte: thẻ trả 6A80, số dư không đổi.\n5a. Kiểm tra thất bại: không ghi giao dịch, ghi cảnh báo.'],
    ['Hậu điều kiện', 'Số dư trên thẻ và giao dịch trong CSDL khớp nhau, giao dịch lưu kèm nonce và chữ ký'],
  ], 'Đặc tả use case Nạp tiền tại quầy'),
  ...table([2300, 6700], [
    ['Mục', 'Nội dung'],
    ['Tên use case', 'Phát hành thẻ'],
    ['Tác nhân', 'Admin / Lễ tân, thẻ Java Card'],
    ['Tiền điều kiện', 'Admin đã đăng nhập; thẻ trắng đang cắm (GET_STATUS trả 00)'],
    ['Luồng chính', '1. Admin nhập họ tên, ngày sinh, SĐT, chọn ảnh, nhập PIN ban đầu (2 lần) và PIN Admin.\n2. Phần mềm kiểm tra dữ liệu, kiểm tra PIN Admin, sinh mã hội viên, nén ảnh.\n3. Gửi INIT: thẻ sinh K, salt, bọc K, mã hóa thông tin, sinh cặp khóa RSA.\n4. Đăng nhập bằng PIN vừa đặt, ghi ảnh theo từng đoạn.\n5. Đọc khóa công khai, lưu hội viên và khóa công khai vào CSDL.'],
    ['Luồng thay thế', '2a. Dữ liệu sai (PIN không phải 4–8 số, ngày không có thật…): báo lỗi, không gửi lệnh.\n3a. Thẻ đã khởi tạo: thẻ trả 6985.'],
    ['Hậu điều kiện', 'Thẻ ở trạng thái Hoạt động; CSDL có hội viên mới cùng khóa công khai của thẻ'],
  ], 'Đặc tả use case Phát hành thẻ'),
  H3('1.2.3. Yêu cầu chức năng'),
  P('Hệ thống có 44 chức năng chi tiết (Phụ lục A). Bảng dưới đây gộp chúng thành các nhóm chính kèm hình thức xác thực.'),
  ...table([600, 2600, 3900, 2400], [
    ['STT', 'Nhóm chức năng', 'Nội dung', 'Xác thực'],
    ['1', 'Phát hành thẻ', 'Ghi thông tin, ảnh lên thẻ trắng; thẻ sinh khóa AES và cặp khóa RSA; CSDL lưu khóa công khai; mã hội viên và mã thẻ tự sinh', 'Đăng nhập Admin + PIN Admin'],
    ['2', 'Đăng nhập hội viên', 'Nhập PIN, kiểm tra thẻ thật, thẻ chưa bị vô hiệu, đối chiếu số dư', 'PIN hội viên + chữ ký RSA'],
    ['3', 'Thông tin cá nhân', 'Xem, sửa họ tên, ngày sinh, SĐT, ảnh (tự nén dưới 10 KB)', 'PIN hội viên'],
    ['4', 'Quản lý PIN', 'Bắt buộc đổi PIN do quầy đặt; đổi PIN; mở khóa thẻ; đặt lại PIN khi quên; đổi PIN Admin trên thẻ', 'PIN cũ / PIN Admin'],
    ['5', 'Ví trên thẻ', 'Xem số dư; nạp tiền tại quầy; nạp tiền QR / VNPay (mô phỏng); lịch sử giao dịch', 'PIN + PIN Admin (nạp tại quầy) + chữ ký RSA'],
    ['6', 'Gói tập', 'Gia hạn gói bằng số dư; Admin thêm, sửa, ngừng bán gói', 'PIN hội viên / Admin'],
    ['7', 'Check-in, check-out', 'Quẹt thẻ không cần PIN; chống mượn thẻ; tự đóng lượt quên check-out', 'Chữ ký RSA của thẻ'],
    ['8', 'Báo mất, cấp lại thẻ', 'Vô hiệu thẻ cũ; cấp thẻ mới cùng mã hội viên, chuyển số dư bằng giao dịch có chữ ký', 'Đăng nhập Admin + PIN Admin'],
    ['9', 'Quản trị', 'Tài khoản Admin, mã khôi phục, đổi mật khẩu, PIN Admin chung theo phiên bản, tự đăng xuất sau 5 phút, thống kê, danh sách, nhật ký', 'Mật khẩu Admin'],
    ['10', 'Cơ sở dữ liệu', 'Chọn SQLite hoặc MySQL; tự nâng cấp CSDL cũ', '–'],
  ], 'Các nhóm chức năng chính'),
  H3('1.2.4. Quy tắc nghiệp vụ'),
  B('PIN hội viên và PIN Admin gồm 4 đến 8 chữ số. Mỗi loại PIN được nhập sai tối đa 3 lần liên tiếp, quá số lần thì bị khóa trên thẻ.'),
  B('Thẻ mới phát hành, thẻ cấp lại và thẻ vừa được Admin đặt lại PIN đều dùng PIN do quầy đặt. Chính thẻ ghi nhận điều này và từ chối thanh toán, sửa thông tin cho tới khi hội viên đổi sang PIN riêng; PIN mới phải khác PIN cũ.'),
  B('Mã hội viên (HV001…) gắn với người, mã thẻ (GYM-ngày cấp-số thứ tự) gắn với tấm thẻ. Cấp lại thẻ thì có mã thẻ mới, mã hội viên giữ nguyên.'),
  B('Thẻ bị khóa PIN hội viên được Admin mở khóa (giữ nguyên PIN) hoặc đặt lại PIN mới (khi hội viên quên PIN) bằng PIN Admin. Nếu PIN Admin trên thẻ cũng bị khóa thì thẻ không gỡ được, Admin phải đổi thẻ mới.'),
  B('Mọi thẻ dùng chung một PIN Admin của phòng gym. Phần mềm kiểm tra PIN Admin với bản băm trong CSDL trước khi gửi xuống thẻ, nên nhập sai trên phần mềm không làm thẻ mất lượt thử.'),
  B('Tiền tính theo đơn vị nghìn đồng. Nạp tiền tại quầy cần Admin đăng nhập và PIN Admin; thanh toán chỉ cần PIN hội viên; không được thanh toán quá số dư.'),
  B('Gia hạn gói: hạn mới tính từ hạn cũ nếu còn hạn, từ ngày hôm nay nếu đã hết hạn. Còn dưới 7 ngày thì phần mềm nhắc gia hạn.'),
  B('Check-in chỉ cần quẹt thẻ: hội viên đang ở ngoài thì quẹt là vào, đang trong phòng thì quẹt là ra. Gói hết hạn thì không được vào. Người đang trong phòng thì thẻ không check-in thêm (chống đưa thẻ cho người khác). Quên check-out quá 6 giờ thì lượt tập tự đóng.'),
  B('Thẻ đã báo mất hoặc đã đổi bị từ chối vĩnh viễn, kể cả khi nhập đúng PIN. Thẻ cấp lại giữ mã hội viên, gói tập, hạn gói và số dư theo CSDL.'),
  B('Admin không thao tác 5 phút thì tự đăng xuất; mật khẩu, PIN Admin và mã khôi phục chỉ lưu dạng băm.'),
  H3('1.2.5. Mối đe dọa và biện pháp'),
  P('Phần quan trọng nhất của bài toán là bảo mật. Nhóm liệt kê các mối đe dọa thực tế với thẻ hội viên và biện pháp tương ứng trong thiết kế (bảng dưới đây). Các biện pháp này được trình bày chi tiết ở các mục 1.4 và 1.5.'),
  ...table([2700, 3300, 2000], [
    ['Mối đe dọa', 'Biện pháp', 'Thành phần'],
    ['Người nhặt được thẻ dùng thẻ hoặc đọc thông tin', 'Phải nhập đúng PIN; sai 3 lần thẻ tự khóa; không có PIN thì không mở được khóa AES để đọc dữ liệu', 'Applet (OwnerPIN, AES)'],
    ['Đọc trộm bộ nhớ EEPROM của thẻ', 'Thông tin, ảnh, số dư mã hóa AES-128 bằng khóa K; K chỉ lưu ở dạng đã bọc bằng khóa sinh từ PIN; không có bản rõ nào trong EEPROM', 'Applet'],
    ['Làm thẻ giả mang thông tin của hội viên thật', 'Thẻ ký nonce ngẫu nhiên bằng khóa riêng RSA; phần mềm kiểm tra bằng khóa công khai đã lưu lúc phát hành', 'Applet + MemberService'],
    ['Gửi lại một giao dịch nạp tiền cũ', 'Nonce mới mỗi giao dịch nằm trong nội dung ký; số thứ tự giao dịch trên thẻ phải tăng', 'Applet + WalletService'],
    ['Chương trình lạ tự gửi lệnh nạp tiền xuống thẻ', 'Lệnh TOPUP đòi PIN Admin, do chính thẻ kiểm tra', 'Applet'],
    ['Sửa số dư hoặc thêm giao dịch trực tiếp trong CSDL', 'Số dư thật nằm trên thẻ; mỗi lần đăng nhập đối chiếu số dư và số giao dịch giữa thẻ và CSDL, lệch thì cảnh báo; giao dịch lưu kèm chữ ký để kiểm tra lại', 'MemberService'],
    ['Dùng thẻ đã báo mất', 'Khóa công khai của thẻ cũ lưu trong danh sách thẻ mất; thẻ bị từ chối kể cả khi đúng PIN', 'CSDL + MemberService'],
    ['Cho người khác mượn thẻ để vào phòng tập', 'Theo dõi trạng thái trong phòng: thẻ đang có người trong phòng thì không check-in thêm', 'Phần mềm'],
    ['Lộ CSDL làm lộ mật khẩu Admin, PIN', 'Mật khẩu, PIN Admin, mã khôi phục và PIN của thẻ ảo băm PBKDF2-HMAC-SHA256, salt 16 byte, 100 000 vòng; không lưu PIN dạng rõ', 'Database'],
    ['Nhân viên quầy biết PIN ban đầu của hội viên', 'Thẻ giữ cờ “PIN do quầy đặt”, chưa đổi PIN thì thẻ từ chối thanh toán và sửa thông tin (mã 6911)', 'Applet'],
    ['Đoán PIN từ dữ liệu đọc trộm trong chip', 'Khóa sinh từ PIN bằng PBKDF2 có salt và lặp nhiều vòng, mỗi lần đoán tốn thời gian hơn; lớp bảo vệ chính vẫn là OwnerPIN khóa sau 3 lần sai', 'Applet'],
    ['Nhân viên bỏ máy quầy khi đang đăng nhập', 'Tự đăng xuất Admin sau 5 phút không thao tác', 'MainFrame'],
  ], 'Mối đe dọa và biện pháp'),
  H3('1.2.6. Yêu cầu phi chức năng'),
  B([b('Bảo mật: '), 'PIN, PIN Admin, khóa AES và khóa riêng RSA của thẻ không bao giờ rời khỏi thẻ; CSDL không lưu PIN dạng rõ và khóa AES.']),
  B([b('Toàn vẹn: '), 'thay đổi dữ liệu trên thẻ (số dư, PIN, thông tin) thực hiện trong một giao dịch Java Card, rút thẻ giữa chừng không làm hỏng dữ liệu.']),
  B([b('Giới hạn phần cứng: '), 'thông tin tối đa 200 byte, ảnh tối đa 10 KB, mỗi lệnh APDU tối đa 255 byte dữ liệu.']),
  B([b('Dễ dùng: '), 'giao diện tiếng Việt, báo lỗi rõ ràng theo từng mã SW, kiểm tra dữ liệu nhập trước khi gửi xuống thẻ.']),
  B([b('Triển khai: '), 'chạy trên Windows với JDK 17 trở lên; CSDL SQLite không cần cài đặt hoặc MySQL 8.']),

  H2('1.3. Kiến trúc hệ thống'),
  P('Hệ thống gồm ba khối chính: thẻ Java Card, phần mềm quầy trên máy tính và cơ sở dữ liệu (Hình 1.2). Phần mềm giao tiếp với thẻ qua chuẩn PC/SC bằng các lệnh APDU; với thẻ ảo, lệnh APDU được chuyển cho lớp mô phỏng VirtualCard. Ngoài ra có một server nhỏ phục vụ trang thanh toán QR và cổng VNPay Sandbox cho chức năng tự nạp tiền mô phỏng.'),
  ...image('so-do/h1-3_kien-truc.png', 'Kiến trúc tổng thể của hệ thống'),
  ...table([2300, 4700, 2000], [
    ['Thành phần', 'Vai trò', 'Công nghệ'],
    ['GymApplet', 'Applet trên thẻ: PIN, mã hóa dữ liệu, ví, khóa RSA, 17 lệnh APDU', 'Java Card 2.2.2, JCIDE'],
    ['Giao diện', 'Cửa sổ chính và 17 màn hình nghiệp vụ', 'Java Swing, FlatLaf, NetBeans'],
    ['MemberService, WalletService', 'Lớp nghiệp vụ: phát hành thẻ, đăng nhập, nạp, thanh toán, check-in; tạo nonce, kiểm tra chữ ký, ghi CSDL', 'Java 17'],
    ['CardService', 'Dựng và gửi lệnh APDU, dịch mã SW sang thông báo tiếng Việt', 'javax.smartcardio'],
    ['VirtualCard', 'Mô phỏng applet bằng phần mềm cho khay đa thẻ (chế độ demo)', 'Java'],
    ['Database', 'Truy cập CSDL, băm mật khẩu, tự nâng cấp bảng', 'JDBC, SQLite / MySQL 8'],
    ['QrPaymentServer, VnPaySandbox', 'Trang thanh toán QR trong mạng LAN; kiểm tra chữ ký HMAC-SHA512 của VNPay', 'com.sun.net.httpserver'],
  ], 'Các thành phần và công nghệ'),
  P('Nguyên tắc xuyên suốt của kiến trúc là “thẻ làm trước, CSDL ghi sau”: mọi thao tác quan trọng (nạp tiền, thanh toán, đổi PIN) được thực hiện trên thẻ, thẻ trả về kết quả kèm chữ ký; phần mềm chỉ ghi vào CSDL khi chữ ký hợp lệ. Giao diện không tự dựng APDU mà chỉ gọi các lớp Service, nhờ vậy logic bảo mật nằm tập trung ở một chỗ.'),

  H2('1.4. Thiết kế trên thẻ'),
  H3('1.4.1. Dữ liệu lưu trên thẻ'),
  P('Bảng dưới đây liệt kê dữ liệu applet lưu trong EEPROM. Mọi dữ liệu của hội viên đều ở dạng mã hóa; các giá trị trung gian (khóa K đã mở, khóa sinh từ PIN, bản rõ) chỉ nằm trong RAM tạm và tự xóa khi rút thẻ.'),
  ...table([2600, 1700, 4700], [
    ['Trường', 'Kích thước', 'Ghi chú'],
    ['state', '1 byte', '00 thẻ trắng, 01 đã khởi tạo, 02 PIN bị khóa'],
    ['cardId', '≤ 20 byte', 'Mã thẻ dạng GYM-20261216-000001, ghi một lần lúc INIT, đọc không cần PIN'],
    ['mustChangePin', '1 byte', 'Bật khi PIN do quầy đặt (INIT, RESET_PIN), tắt khi hội viên đổi PIN'],
    ['userPin, adminPin', 'OwnerPIN', '4–8 chữ số, 3 lần thử; Java Card tự đếm và khóa'],
    ['userSalt, adminSalt', '16 + 16 byte', 'Salt ngẫu nhiên để sinh khóa từ PIN, đổi mỗi lần đổi PIN'],
    ['userWrappedK, adminWrappedK', '16 + 16 byte', 'Khóa K đã bọc theo PIN hội viên và theo PIN Admin'],
    ['info, infoIv', '208 + 16 byte', 'Thông tin hội viên (≤ 200 byte) mã hóa AES-CBC'],
    ['photo, photoIv', '10 240 + 16 byte', 'Ảnh JPEG mã hóa AES-CBC theo từng đoạn 240 byte'],
    ['wallet', '16 byte', '[số dư 4][số giao dịch 4][8 byte 0] mã hóa AES'],
    ['rsaPair', 'RSA-1024', 'Cặp khóa sinh trên thẻ lúc INIT; khóa riêng không bao giờ ra khỏi thẻ'],
    ['masterKey (RAM)', '16 byte', 'Khóa K sau khi nhập đúng PIN, tự xóa khi rút thẻ'],
  ], 'Dữ liệu lưu trên thẻ'),
  P([run('Thông tin hội viên gồm 6 trường ghép bằng ký tự xuống dòng, mã UTF-8: '), c('maHV \\n hoTen \\n ngaySinh \\n sdt \\n goiTap \\n hanGoi'), run('. Thẻ lưu nguyên khối, việc ghép và tách do lớp MemberInfo ở phần mềm đảm nhận. Ảnh được phần mềm thu nhỏ về khung 120×150 và giảm chất lượng JPEG đến khi dưới 10 240 byte.')]),
  H3('1.4.2. Thiết kế khóa và mã hóa'),
  P('Yêu cầu của học phần là “khóa AES sinh ra từ mã PIN”. Nếu dùng trực tiếp khóa sinh từ PIN để mã hóa dữ liệu thì mỗi lần đổi PIN phải giải mã và mã hóa lại toàn bộ thông tin, ảnh và số dư, đồng thời Admin không thể đặt lại PIN khi hội viên quên. Vì vậy nhóm dùng thiết kế hai lớp khóa (Hình 1.3):'),
  N([b('Khóa chính K: '), 'khóa AES-128 sinh ngẫu nhiên trên thẻ lúc phát hành. K dùng để mã hóa toàn bộ dữ liệu của hội viên.'], 'k1'),
  N([b('Khóa sinh từ PIN (KEK): '), 'KEK = 16 byte đầu của PBKDF2-HMAC-SHA256(PIN, salt, 100 vòng) theo RFC 8018, salt 16 byte ngẫu nhiên. Có hai KEK riêng: một từ PIN hội viên, một từ PIN Admin.'], 'k1'),
  N([b('Bọc khóa: '), 'K được mã hóa (bọc) bằng từng KEK theo AES-128 ECB (đúng một khối 16 byte) và lưu hai bản đã bọc. Thẻ không lưu K ở dạng rõ.'], 'k1'),
  N([b('Mở khóa: '), 'khi hội viên nhập đúng PIN, thẻ tính lại KEK, mở bọc K, xóa KEK ngay và giữ K trong RAM tạm (loại CLEAR_ON_DESELECT). Rút thẻ hoặc chọn applet khác thì K tự mất.'], 'k1'),
  ...image('so-do/h1-4_boc-khoa.png', 'Thiết kế khóa trên thẻ: khóa K bọc theo PIN hội viên và PIN Admin'),
  P('Thiết kế này đem lại các tính chất sau: đổi PIN chỉ cần bọc lại K theo PIN mới với salt mới, dữ liệu giữ nguyên; Admin đặt lại PIN khi hội viên quên bằng cách mở K bằng PIN Admin rồi bọc lại theo PIN mới; người đọc trộm EEPROM chỉ thấy bản mã và K đã bọc, muốn có K phải đoán PIN trên chính thẻ, mà thẻ chỉ cho thử 3 lần.'),
  P('Về hàm dẫn xuất khóa: PIN chỉ có 4–8 chữ số, nếu băm một lần thì ai lấy được salt và K đã bọc có thể thử hết các PIN rất nhanh. PBKDF2 lặp HMAC-SHA256 nhiều vòng nên mỗi lần thử chậm đi bấy nhiêu lần, salt làm hai thẻ cùng PIN vẫn có KEK khác nhau. Java Card 2.2.2 chỉ có sẵn SHA-256, không có HMAC hay PBKDF2, nên applet tự cài đặt HMAC theo công thức H((PIN ⊕ 5C…) ‖ H((PIN ⊕ 36…) ‖ m)) trên vùng RAM tạm sẵn có. Số vòng chọn 100 vì thẻ yếu hơn máy tính nhiều; phía máy tính dùng 100 000 vòng cho mật khẩu và PIN Admin. Argon2 hay scrypt cần nhiều bộ nhớ nên không dùng được trên thẻ.'),
  P('Thông tin hội viên được mã hóa bằng AES-128 CBC với IV ngẫu nhiên tạo mới mỗi lần ghi. Ảnh dài nên được chia thành các đoạn 240 byte (đúng 15 khối AES), mỗi đoạn mã hóa CBC riêng với IV bằng IV gốc của ảnh XOR số thứ tự đoạn; nhờ vậy đọc, ghi từng đoạn độc lập trong giới hạn một lệnh APDU. Ví là một khối 16 byte mã hóa bằng K.'),
  H3('1.4.3. Vòng đời trạng thái thẻ'),
  P('Một thẻ hội viên đi qua các trạng thái trong Hình 1.4. Bốn trạng thái Thẻ trắng, Hoạt động, Đã nhập PIN và Bị khóa PIN do applet tự quản lý; ba trạng thái Đã báo mất, Thẻ hỏng và Vô hiệu vĩnh viễn được quản lý ở CSDL thông qua khóa công khai của thẻ.'),
  ...image('so-do/h1-6_vong-doi-the.png', 'Vòng đời trạng thái của một thẻ hội viên'),
  B([b('Thẻ trắng → Hoạt động: '), 'Admin phát hành thẻ bằng lệnh INIT. INIT chỉ chạy được một lần; gọi lần hai thẻ trả lỗi 6985.']),
  B([b('Hoạt động ↔ Đã nhập PIN: '), 'nhập đúng PIN thì K được mở trong RAM; rút thẻ hoặc đăng xuất thì quay về Hoạt động.']),
  B([b('Hoạt động → Bị khóa PIN: '), 'sai PIN 3 lần. Admin mở khóa hoặc đặt lại PIN bằng PIN Admin để quay về Hoạt động.']),
  B([b('Báo mất, Thẻ hỏng → Vô hiệu vĩnh viễn: '), 'Admin cấp thẻ mới cùng mã hội viên; khóa công khai của thẻ cũ nằm trong bảng lost_cards nên thẻ cũ bị từ chối mãi mãi.']),
  H3('1.4.4. Bộ lệnh APDU'),
  P([run('Applet có AID '), c('47594D4341524401'), run(' (chuỗi “GYMCARD” cộng một byte), dùng CLA = '), c('B0'), run('. Các lệnh đánh dấu “Cần PIN” phải gọi VERIFY_PIN thành công trước, nếu không thẻ trả 6982. Bảng dưới đây là bộ 17 lệnh của applet. Thao tác thanh toán và sửa thông tin còn đòi hội viên đã đổi PIN do quầy đặt (ghi “PIN đã đổi”).')]),
  ...table([800, 2100, 4100, 2000], [
    ['INS', 'Tên lệnh', 'Dữ liệu gửi → thẻ trả về', 'Điều kiện'],
    ['01', 'GET_STATUS', '– → [trạng thái][số lần thử PIN còn lại][phải đổi PIN]', 'Không'],
    ['02', 'GET_CARD_ID', '– → [mã thẻ]', 'Không'],
    ['10', 'INIT', '[độ dài][PIN][độ dài][PIN Admin][độ dài][mã thẻ][thông tin] → –', 'Chỉ 1 lần'],
    ['20', 'VERIFY_PIN', '[PIN] → –; sai trả 63Cx, khóa trả 6983', '–'],
    ['21', 'CHANGE_PIN', '[độ dài][PIN cũ][PIN mới khác PIN cũ] → –', 'Tự kiểm tra PIN cũ'],
    ['22', 'UNBLOCK', '[PIN Admin] → –', 'PIN Admin'],
    ['23', 'RESET_PIN', '[độ dài][PIN Admin][PIN mới] → –', 'PIN Admin'],
    ['24', 'CHANGE_ADMIN_PIN', '[độ dài][PIN Admin cũ][PIN Admin mới] → –', 'PIN Admin cũ'],
    ['30', 'GET_INFO', '– → [thông tin]', 'Cần PIN'],
    ['31', 'UPDATE_INFO', '[thông tin] → –', 'PIN đã đổi'],
    ['32', 'GET_PHOTO', 'P1P2 = offset → tối đa 240 byte ảnh', 'Cần PIN'],
    ['33', 'SET_PHOTO', 'P1P2 = offset, [đoạn ảnh ≤ 240 byte] → –', 'Cần PIN'],
    ['40', 'GET_BALANCE', '– → [số dư 4][số giao dịch 4]', 'Cần PIN'],
    ['41', 'TOPUP', '[độ dài][PIN Admin][số tiền 4][nonce 16] → [số dư 4][số GD 4][chữ ký 128]', 'Cần PIN + PIN Admin'],
    ['42', 'PAY', '[số tiền 4][nonce 16] → [số dư 4][số GD 4][chữ ký 128]', 'PIN đã đổi'],
    ['50', 'GET_PUBKEY', 'P1 = 00 modulus, 01 exponent → khóa công khai', 'Không'],
    ['51', 'AUTH', '[nonce 16] → [chữ ký 128]', 'Không'],
  ], 'Bộ lệnh APDU của applet (CLA = B0)', { mono: true, monoCol: 0 }),
  P('Thẻ trả về mã trạng thái SW theo chuẩn ISO 7816-4, phần mềm dịch từng mã sang thông báo tiếng Việt cho người dùng (bảng dưới đây).'),
  ...table([1200, 7800], [
    ['SW', 'Ý nghĩa'],
    ['9000', 'Thành công'],
    ['63Cx', 'Sai PIN hoặc PIN Admin, còn x lần thử'],
    ['6983', 'PIN đã bị khóa'],
    ['6982', 'Chưa nhập PIN'],
    ['6985', 'Sai điều kiện: thẻ chưa khởi tạo, hoặc gọi INIT lần hai'],
    ['6910', 'Không đủ số dư để thanh toán'],
    ['6911', 'Thẻ đang dùng PIN do quầy đặt, hội viên phải đổi PIN trước'],
    ['6700', 'Sai độ dài dữ liệu (ví dụ gửi TOPUP không kèm PIN Admin)'],
    ['6A80', 'Dữ liệu sai: PIN không phải 4–8 chữ số, PIN mới trùng PIN cũ, số tiền bằng 0, số dư vượt giới hạn, offset ảnh sai'],
    ['6D00 / 6E00', 'Lệnh không tồn tại / sai CLA'],
  ], 'Các mã trạng thái SW', { mono: true, monoCol: 0 }),

  H2('1.5. Thiết kế các luồng bảo mật'),
  H3('1.5.1. Phát hành thẻ'),
  P('Phát hành thẻ chỉ làm được khi Admin đã đăng nhập phần mềm. Luồng thực hiện:'),
  ...(() => { const r = newList(); return [
    N('Admin cắm thẻ trắng (GET_STATUS trả 00), nhập thông tin hội viên, chọn ảnh và nhập PIN Admin chung. Thẻ mới dùng PIN mặc định 1111.', r),
    N('Phần mềm kiểm tra PIN Admin với bản băm trong CSDL, tự sinh mã hội viên (HV001, HV002…) và mã thẻ (GYM-ngày cấp-số thứ tự), rồi gửi lệnh INIT.', r),
    N('Thẻ lưu mã thẻ, sinh khóa K, salt, bọc K theo PIN và PIN Admin, mã hóa thông tin, bật cờ phải đổi PIN, sinh cặp khóa RSA-1024, chuyển sang trạng thái 01.', r),
    N('Phần mềm đăng nhập bằng PIN mặc định, ghi ảnh từng đoạn bằng SET_PHOTO, đọc khóa công khai bằng GET_PUBKEY và lưu hội viên, mã thẻ cùng khóa công khai vào CSDL.', r),
    N('Phần mềm chuyển ngay sang màn Đổi PIN lần đầu: hội viên đặt PIN riêng tại quầy, nhân viên không biết PIN này. Chưa đổi thì thẻ từ chối thanh toán và sửa thông tin.', r),
  ]; })(),
  P('Khóa công khai lưu ở CSDL lúc phát hành là “dấu vân tay” của thẻ: từ đây phần mềm chỉ tin những chữ ký kiểm tra được bằng khóa này.'),
  H3('1.5.2. Đăng nhập và phát hiện thẻ giả'),
  P('Hình 1.5 mô tả luồng đăng nhập. Thẻ tự kiểm tra PIN nên máy tính không cần biết PIN; PIN đúng mới mở được khóa K để đọc thông tin. Sau khi biết mã hội viên, phần mềm kiểm tra thẻ có trong CSDL và chưa bị vô hiệu, rồi gửi lệnh AUTH kèm một nonce 16 byte ngẫu nhiên. Thẻ ký chuỗi [51 ‖ nonce] bằng khóa riêng RSA; phần mềm kiểm tra chữ ký bằng khóa công khai đã lưu.'),
  ...image('so-do/h1-7_dang-nhap.png', 'Sơ đồ tuần tự đăng nhập bằng PIN và phát hiện thẻ giả', 560),
  P('Một thẻ giả có thể chép được toàn bộ thông tin hiển thị của hội viên và đặt PIN tùy ý, nhưng không có khóa riêng RSA nằm trong thẻ thật, nên không tạo được chữ ký đúng. Vì nonce đổi mỗi lần, kẻ tấn công cũng không thể ghi lại một chữ ký cũ để phát lại. Khi chữ ký sai, phần mềm ngắt kết nối thẻ và ghi cảnh báo “Phát hiện thẻ giả” vào nhật ký.'),
  P('Đăng nhập xong, phần mềm đối chiếu số dư và số giao dịch trên thẻ với giao dịch cuối cùng trong CSDL. Nếu lệch (ví dụ có người sửa CSDL), phần mềm hiện cảnh báo và ghi nhật ký để Admin kiểm tra.'),
  H3('1.5.3. Nạp tiền và thanh toán có chữ ký'),
  P('Hình 1.6 là luồng nạp tiền tại quầy. Lễ tân nhận tiền mặt, nhập số tiền và PIN Admin; hội viên đã đăng nhập bằng PIN. Phần mềm kiểm tra PIN Admin trước, rồi tạo một nonce ngẫu nhiên và gửi lệnh TOPUP.'),
  ...image('so-do/h1-8_nap-tien.png', 'Sơ đồ tuần tự nạp tiền tại quầy có chữ ký RSA', 560),
  P('Thẻ tự kiểm tra PIN Admin, cộng số dư, tăng số thứ tự giao dịch, mã hóa lại ví trong một giao dịch Java Card rồi ký nội dung 29 byte trong bảng dưới đây. Thanh toán (PAY) làm tương tự nhưng không cần PIN Admin và trả lỗi 6910 khi không đủ tiền.'),
  ...table([1400, 1200, 6400], [
    ['Byte', 'Độ dài', 'Nội dung'],
    ['0', '1', 'INS của lệnh: 41 (TOPUP) hoặc 42 (PAY)'],
    ['1–4', '4', 'Số tiền (nghìn đồng, big-endian)'],
    ['5–20', '16', 'Nonce do phần mềm tạo'],
    ['21–24', '4', 'Số dư mới sau giao dịch'],
    ['25–28', '4', 'Số thứ tự giao dịch mới'],
  ], 'Nội dung thẻ ký cho mỗi giao dịch (RSA PKCS#1 v1.5, SHA-1)'),
  P('WalletService chỉ ghi giao dịch vào CSDL khi đồng thời thỏa ba điều kiện: số tiền và nonce trong nội dung ký khớp đúng yêu cầu vừa gửi; chữ ký kiểm tra đúng bằng khóa công khai của thẻ; số thứ tự giao dịch lớn hơn số đã ghi. Không thỏa thì không ghi giao dịch và ghi cảnh báo vào nhật ký. Giao dịch được lưu kèm nonce và chữ ký để có thể kiểm tra lại về sau.'),
  H3('1.5.4. Đổi PIN, mở khóa và đặt lại PIN'),
  B([b('Đổi PIN (CHANGE_PIN): '), 'thẻ kiểm tra PIN cũ, mở K, sinh salt mới, bọc lại K theo PIN mới và tắt cờ phải đổi PIN, tất cả trong một giao dịch Java Card. PIN mới trùng PIN cũ bị từ chối. Dữ liệu đã mã hóa giữ nguyên.']),
  B([b('Mở khóa (UNBLOCK): '), 'Admin nhập PIN Admin, thẻ đặt lại bộ đếm về 3 lần thử, PIN hội viên giữ nguyên.']),
  B([b('Đặt lại PIN (RESET_PIN): '), 'hội viên quên PIN. Thẻ mở K bằng KEK của PIN Admin rồi bọc lại theo PIN mới; thông tin, ảnh, số dư vẫn còn. Vì nhân viên biết PIN này, thẻ bật lại cờ phải đổi PIN.']),
  B([b('Đổi PIN Admin (CHANGE_ADMIN_PIN): '), 'khi phòng gym đổi PIN Admin chung, CSDL lưu một phiên bản băm mới; thẻ nào còn PIN Admin cũ sẽ được phần mềm hỏi PIN cũ và cập nhật trong lần Admin thao tác tiếp theo.']),
  H3('1.5.5. Báo mất, đổi thẻ và cấp lại thẻ'),
  P('Khi hội viên báo mất thẻ, Admin chọn hội viên ở Danh sách và bấm Báo mất: khóa công khai hiện tại của thẻ được chép vào bảng lost_cards, trạng thái hội viên chuyển thành Đã báo mất. Đổi thẻ hỏng (hoặc thẻ bị khóa cả PIN Admin) làm tương tự với trạng thái Thẻ hỏng. Từ đó mọi lần đăng nhập, check-in bằng thẻ cũ đều bị từ chối vì khóa công khai của nó nằm trong danh sách thẻ mất.'),
  P('Cấp lại thẻ dùng một thẻ trắng mới: phần mềm phát hành thẻ với thông tin cũ, thay khóa công khai trong CSDL, tăng số thứ tự thẻ (the_so) cấp mã thẻ mới, rồi nạp lại số dư theo CSDL bằng một giao dịch TOPUP có chữ ký như mọi giao dịch khác (TOPUP được phép khi thẻ chưa đổi PIN vì đã có PIN Admin). Gói tập và hạn gói được giữ nguyên.'),
  H3('1.5.6. Check-in không cần PIN'),
  P('Ở quầy check-in, hội viên chỉ quẹt thẻ, không nhập PIN để không làm chậm luồng người vào. Phần mềm đọc khóa công khai của thẻ, tìm hội viên tương ứng trong CSDL, kiểm tra thẻ thật bằng lệnh AUTH, kiểm tra thẻ chưa bị vô hiệu và gói tập còn hạn. Trạng thái trong phòng được lưu ở bảng checkins: đang ở ngoài thì quẹt là vào, đang ở trong thì quẹt là ra, quên check-out quá 6 giờ thì lượt tập tự đóng.'),
  H3('1.5.7. Nhật ký và cảnh báo'),
  P('Mọi thao tác quan trọng được ghi vào bảng logs kèm tên Admin đang đăng nhập; các sự kiện có dấu hiệu tấn công hoặc sai lệch được đánh dấu cảnh báo để Admin lọc riêng ở màn Nhật ký.'),
  ...table([3000, 4200, 1800], [
    ['Sự kiện', 'Khi nào ghi', 'Cảnh báo'],
    ['Phát hiện thẻ giả', 'Chữ ký AUTH không khớp khóa công khai khi đăng nhập hoặc check-in', 'Có'],
    ['Thẻ chưa đăng ký', 'Mã hội viên trên thẻ không có trong CSDL', 'Có'],
    ['Dùng thẻ đã báo mất', 'Thẻ có khóa công khai nằm trong lost_cards', 'Có'],
    ['Số dư lệch', 'Số dư hoặc số giao dịch trên thẻ khác giao dịch cuối trong CSDL', 'Có'],
    ['Chữ ký giao dịch không hợp lệ / gửi lại', 'Kiểm tra chữ ký, nonce hoặc số thứ tự giao dịch thất bại', 'Có'],
    ['Sai PIN Admin', 'PIN Admin không khớp bản băm, bị chặn trước khi gửi xuống thẻ', 'Có'],
    ['Đăng nhập Admin thất bại', 'Sai tên đăng nhập hoặc mật khẩu; đổi mật khẩu, PIN Admin với giá trị cũ sai', 'Có'],
    ['Đặt lại mật khẩu / PIN Admin bằng mã khôi phục', 'Dùng mã khôi phục thành công', 'Có'],
    ['Phát hành, cấp lại, báo mất thẻ', 'Admin thực hiện thành công', 'Không'],
    ['Nạp tiền, thanh toán', 'Giao dịch đã kiểm tra chữ ký và ghi CSDL', 'Không'],
    ['Đổi PIN, mở khóa, đặt lại PIN', 'Thẻ trả 9000', 'Không'],
    ['Check-in, check-out, quên check-out', 'Mỗi lượt quẹt thẻ, lượt tự đóng sau 6 giờ', 'Không'],
    ['Đăng nhập, đăng xuất, tự đăng xuất Admin', 'Mỗi phiên Admin', 'Không'],
  ], 'Các sự kiện ghi nhật ký'),

  H2('1.6. Thiết kế cơ sở dữ liệu'),
  P('CSDL lưu bản sao thông tin hội viên để tra cứu, khóa công khai của từng thẻ, lịch sử giao dịch đã kiểm tra chữ ký, lượt tập, gói tập, tài khoản Admin và nhật ký. Phần mềm dùng SQLite (file gym.db, không cần cài đặt) hoặc MySQL 8 khi có file cấu hình db.properties. Hình 1.7 là sơ đồ quan hệ thực thể gồm 9 bảng chia thành ba nhóm.'),
  ...image('so-do/h1-9_erd.png', 'Sơ đồ quan hệ thực thể của CSDL', 540),
  ...table([1900, 7100], [
    ['Bảng', 'Nội dung chính'],
    ['members', 'Hội viên: mã HV (khóa chính), họ tên, ngày sinh, SĐT, gói, hạn gói, public_key (khóa công khai RSA của thẻ đang dùng), ma_the (mã thẻ đang dùng), the_so (thẻ thứ mấy), trang_thai, pin_admin_ver'],
    ['transactions', 'Giao dịch đã kiểm tra: loại, số tiền, số dư sau, số thứ tự giao dịch, nonce, chữ ký, hợp lệ, thời gian, thẻ số'],
    ['lost_cards', 'Thẻ đã vô hiệu: mã HV, thẻ số, mã thẻ, khóa công khai, lý do (báo mất / hỏng), thời gian'],
    ['checkins', 'Lượt tập: mã HV, thẻ số, giờ vào, giờ ra'],
    ['packages', 'Gói tập: tên, số tháng, giá, đang bán'],
    ['admins', 'Tài khoản Admin: tên, salt, hash PBKDF2, số vòng, salt và hash của mã khôi phục'],
    ['admin_pins', 'PIN Admin chung theo phiên bản: salt, hash PBKDF2, số vòng'],
    ['logs', 'Nhật ký: thời gian, Admin, mã HV, hành động, chi tiết, cờ cảnh báo'],
    ['virtual_cards', 'Trạng thái thẻ ảo của khay đa thẻ (chỉ dùng ở chế độ demo): mã thẻ, cờ phải đổi PIN, bản băm PBKDF2 của PIN và PIN Admin'],
  ], 'Mô tả các bảng'),
  P('CSDL không lưu PIN hội viên và khóa AES của thẻ thật. Mật khẩu Admin, PIN Admin chung và mã khôi phục chỉ lưu dạng băm PBKDF2-HMAC-SHA256 với salt riêng. Số dư trong CSDL chỉ là bản ghi để đối chiếu; số dư có giá trị là số dư trên thẻ. Bảng virtual_cards phục vụ mô phỏng cũng chỉ lưu PIN dạng băm (salt riêng cho từng PIN); CSDL tạo từ bản cũ được tự băm lại và xóa hẳn hai cột PIN dạng rõ khi mở. Thông tin và khóa riêng RSA của thẻ ảo vẫn ở dạng rõ, điều này được nêu ở phần hạn chế.'),

  H2('1.7. Thiết kế giao diện'),
  P('Phần mềm có một cửa sổ chính, các màn hình chuyển qua lại bằng CardLayout. Hình 1.8 là sơ đồ điều hướng. Màn Kết nối thẻ là điểm bắt đầu: phần mềm đọc trạng thái thẻ, thẻ trắng thì đưa sang Khởi tạo thẻ (cần Admin), thẻ đã phát hành thì sang Nhập mã PIN. Nhóm màn quản trị chỉ mở được sau khi Admin đăng nhập bằng mật khẩu.'),
  ...image('so-do/h1-10_dieu-huong.png', 'Sơ đồ điều hướng màn hình'),
  P('Bảng dưới đây liệt kê các màn hình, chức năng và lệnh APDU mà mỗi màn hình sử dụng thông qua các lớp Service.'),
  ...table([2300, 3800, 2000, 900], [
    ['Màn hình', 'Chức năng', 'Lệnh APDU', 'Quyền'],
    ['Kết nối thẻ', 'Chọn đầu đọc, nhận biết trạng thái thẻ, vào Check-in, Quản trị', 'SELECT, GET_STATUS', '–'],
    ['Nhập mã PIN', 'Đăng nhập, kiểm tra thẻ thật, đối chiếu số dư', 'VERIFY_PIN, GET_INFO, AUTH, GET_BALANCE', 'Hội viên'],
    ['Khởi tạo thẻ', 'Phát hành thẻ mới, cấp lại thẻ, sinh mã thẻ', 'INIT, SET_PHOTO, GET_PUBKEY, TOPUP', 'Admin'],
    ['Thông tin hội viên', 'Xem mã thẻ, sửa thông tin và ảnh', 'GET_INFO, GET_CARD_ID, UPDATE_INFO, GET_PHOTO, SET_PHOTO', 'Hội viên'],
    ['Đổi mã PIN', 'Đổi PIN hội viên; bắt buộc khi thẻ đang dùng PIN do quầy đặt', 'GET_STATUS, CHANGE_PIN', 'Hội viên'],
    ['Mở khóa thẻ', 'Mở khóa, đặt lại PIN khi quên', 'UNBLOCK, RESET_PIN', 'PIN Admin'],
    ['Nạp tiền', 'Nạp tiền mặt tại quầy, nạp QR / VNPay (mô phỏng)', 'TOPUP', 'Admin / Hội viên'],
    ['Gia hạn gói', 'Chọn gói, trừ tiền, cộng hạn gói', 'PAY, UPDATE_INFO', 'Hội viên'],
    ['Lịch sử giao dịch', 'Xem giao dịch của hội viên hoặc tất cả', '–', 'Hội viên / Admin'],
    ['Check-in', 'Quẹt thẻ vào, ra phòng tập', 'GET_PUBKEY, AUTH', '–'],
    ['Đăng nhập Admin', 'Đăng nhập, tạo Admin đầu tiên, quên mật khẩu', '–', '–'],
    ['Quản trị', 'Thống kê, lối vào các màn quản trị', '–', 'Admin'],
    ['Danh sách hội viên', 'Tìm kiếm, báo mất, đổi thẻ hỏng, cấp lại thẻ', '–', 'Admin'],
    ['Gói tập, Nhật ký', 'Quản lý gói; xem nhật ký, lọc cảnh báo', '–', 'Admin'],
    ['Đổi mật khẩu, Đổi PIN Admin', 'Đổi mật khẩu Admin; đổi PIN Admin chung, quên PIN Admin', 'CHANGE_ADMIN_PIN', 'Admin'],
  ], 'Đặc tả các màn hình'),
  P('Giao diện dùng giao diện phẳng FlatLaf, toàn bộ bằng tiếng Việt. Mọi ô nhập được kiểm tra trước khi gửi lệnh xuống thẻ: PIN 4–8 chữ số, ô nhập lại phải khớp, ngày sinh phải là ngày có thật, số điện thoại đúng định dạng, số tiền lớn hơn 0. Lỗi từ thẻ được dịch theo mã SW, ví dụ “Sai PIN, còn 2 lần thử”.'),
];

// ------------------------------------------------------------------ CHƯƠNG 2
const ch2 = (() => { startChapter(2); return [
  H1('CHƯƠNG 2. CÀI ĐẶT VÀ THỰC NGHIỆM'),

  H2('2.1. Môi trường cài đặt'),
  ...table([2600, 6400], [
    ['Thành phần', 'Phiên bản / ghi chú'],
    ['Hệ điều hành', 'Windows 10/11 64-bit'],
    ['JCIDE', 'Bản 2024, converter FTSAFE ft305_for_classic, trình giả lập thẻ ảo và đầu đọc ảo PC/SC'],
    ['Java Card', 'Java Card 2.2.2 (Classic)'],
    ['JDK', 'JDK 17 trở lên cho phần mềm quầy và các chương trình kiểm thử'],
    ['IDE', 'NetBeans (thiết kế giao diện bằng Matisse), Visual Studio Code'],
    ['Thư viện', 'FlatLaf (giao diện), sqlite-jdbc, mysql-connector-j'],
    ['CSDL', 'SQLite 3 (mặc định) hoặc MySQL 8.4 chạy bằng Docker (docker compose up -d, cổng 3307, kèm phpMyAdmin)'],
  ], 'Môi trường cài đặt'),
  P('Mã nguồn tổ chức thành ba phần chính:'),
  ...code(`
gym-card/
├── applet/src/gym/GymApplet.java      applet Java Card (17 lệnh APDU)
├── desktop/src/main/java/gym/desktop/
│   ├── MainFrame.java                 cửa sổ chính, điều hướng, tự đăng xuất
│   ├── CardService.java               dựng và gửi APDU, dịch mã SW
│   ├── MemberService.java             phát hành, đăng nhập, AUTH, check-in
│   ├── WalletService.java             nạp, thanh toán, kiểm tra chữ ký
│   ├── Database.java                  SQLite / MySQL, PBKDF2
│   ├── VirtualCard.java               thẻ ảo (khay đa thẻ, demo)
│   ├── QrPaymentServer.java           trang thanh toán QR (sandbox)
│   └── screens/                       17 màn hình Swing
├── tools/                             AppletTest, ScenarioTest, DbCheck,
│                                      VirtualCardTest, FakeCard
└── docs/                              APDU.md, kịch bản demo, HDSD, báo cáo`, 'Cấu trúc thư mục mã nguồn'),

  H2('2.2. Cài đặt applet'),
  H3('2.2.1. Sinh khóa từ PIN và bọc khóa'),
  P('Đoạn mã dưới đây cài đặt thiết kế khóa ở mục 1.4.2. Hàm hashPad tính một nửa của HMAC, hàm hmac ghép hai nửa, hàm deriveKek lặp HMAC KDF_ITER vòng và XOR dồn các kết quả theo đúng định nghĩa PBKDF2 (RFC 8018), lấy 16 byte đầu làm khóa AES, rồi xóa vùng RAM tạm. Các vùng T_PAD, T_MSG, T_U mượn lại vùng bản rõ của mảng tạm nên không tốn thêm RAM. Kết quả đã được đối chiếu với PBKDF2WithHmacSHA256 của Java.'),
  P('Khóa kek là khóa loại TYPE_AES_TRANSIENT_DESELECT nên nằm trong RAM và tự xóa khi rút thẻ.'),
  ...code(`
/** tmp[outOff] = SHA-256((pin xor pad) || msg): mot nua cua HMAC. */
private void hashPad(byte pad, byte[] pin, short off, short len, short msgOff, short msgLen, short outOff) {
    Util.arrayFillNonAtomic(tmp, T_PAD, (short) 64, pad);
    for (short i = 0; i < len; i++) {
        tmp[(short) (T_PAD + i)] ^= pin[(short) (off + i)];
    }
    sha256.reset();
    sha256.update(tmp, T_PAD, (short) 64);
    sha256.doFinal(tmp, msgOff, msgLen, tmp, outOff);
}

/** tmp[T_U] = HMAC-SHA256(pin, msg) = H(pin xor 5C.. || H(pin xor 36.. || msg)). */
private void hmac(byte[] pin, short off, short len, short msgOff, short msgLen) {
    hashPad((byte) 0x36, pin, off, len, msgOff, msgLen, T_U);
    hashPad((byte) 0x5C, pin, off, len, T_U, (short) 32, T_U);
}

/** kek = 16 byte dau cua PBKDF2-HMAC-SHA256(PIN, salt, KDF_ITER). */
private void deriveKek(byte[] salt, short saltOff, byte[] pin, short off, short len) {
    Util.arrayCopyNonAtomic(salt, saltOff, tmp, T_MSG, (short) 16);
    Util.setShort(tmp, (short) (T_MSG + 16), (short) 0);
    Util.setShort(tmp, (short) (T_MSG + 18), (short) 1);    // salt || 00000001
    hmac(pin, off, len, T_MSG, (short) 20);                  // U1
    Util.arrayCopyNonAtomic(tmp, T_U, tmp, T_HASH, (short) 32);
    for (short n = 1; n < KDF_ITER; n++) {
        hmac(pin, off, len, T_U, (short) 32);                // Ui = HMAC(PIN, Ui-1)
        for (short i = 0; i < 32; i++) {
            tmp[(short) (T_HASH + i)] ^= tmp[(short) (T_U + i)];
        }
    }
    kek.setKey(tmp, T_HASH);
    Util.arrayFillNonAtomic(tmp, T_HASH, (short) 32, (byte) 0);
    Util.arrayFillNonAtomic(tmp, T_PAD, KDF_TMP, (byte) 0);
}

/** Mo boc K tu src bang kek, nap vao masterKey. */
private void unwrapKey(byte[] src) {
    aesEcb.init(kek, Cipher.MODE_DECRYPT);
    aesEcb.doFinal(src, (short) 0, (short) 16, tmp, T_KEY);
    masterKey.setKey(tmp, T_KEY);
    Util.arrayFillNonAtomic(tmp, T_KEY, (short) 16, (byte) 0);
}`, 'Sinh khóa từ PIN và mở bọc khóa K (GymApplet.java)'),
  P('Lệnh VERIFY_PIN chỉ gồm bốn bước: OwnerPIN kiểm tra PIN (sai thì tự giảm số lần thử và trả 63Cx), tính KEK, mở bọc K, xóa KEK. Không có nhánh nào đưa K hay PIN ra ngoài thẻ.'),
  ...code(`
private void verifyPin(APDU apdu) {
    requireInitialized();
    short len = apdu.setIncomingAndReceive();
    byte[] buf = apdu.getBuffer();
    checkPin(userPin, buf, ISO7816.OFFSET_CDATA, len);    // sai -> 63Cx, khoa -> 6983
    deriveKek(userSalt, (short) 0, buf, ISO7816.OFFSET_CDATA, len);
    unwrapKey(userWrappedK);                              // K vao RAM
    kek.clearKey();
}`, 'Lệnh VERIFY_PIN'),
  P('Khi đổi PIN, hàm setUserPin sinh salt mới, bọc lại K theo PIN mới, rồi ghi PIN, salt, K đã bọc và cờ phải đổi PIN trong cùng một giao dịch Java Card (beginTransaction … commitTransaction). Nếu rút thẻ giữa chừng, thẻ tự quay về trạng thái trước đó, không có tình huống PIN đã đổi mà K vẫn bọc theo PIN cũ.'),
  H3('2.2.2. Mã hóa thông tin và ảnh'),
  P('Thông tin hội viên được đệm 0 cho đủ bội số 16 byte, mã hóa AES-CBC bằng K với IV ngẫu nhiên mới, rồi ghi bản mã, IV và độ dài trong một giao dịch Java Card. Ghi hai lần cùng một nội dung cho ra hai bản mã khác nhau, người đọc EEPROM không suy ra được thông tin có thay đổi hay không.'),
  ...code(`
private void storeInfo(byte[] src, short off, short len) {
    short padded = (short) ((short) (len + 15) & (short) 0xFFF0);
    Util.arrayCopyNonAtomic(src, off, tmp, T_PLAIN, len);
    Util.arrayFillNonAtomic(tmp, (short) (T_PLAIN + len), (short) (padded - len), (byte) 0);
    random.generateData(tmp, T_IV, (short) 16);                  // IV moi moi lan ghi
    aesCbc.init(masterKey, Cipher.MODE_ENCRYPT, tmp, T_IV, (short) 16);
    aesCbc.doFinal(tmp, T_PLAIN, padded, tmp, T_ENC);
    Util.arrayFillNonAtomic(tmp, T_PLAIN, padded, (byte) 0);     // xoa ban ro
    JCSystem.beginTransaction();
    Util.arrayCopy(tmp, T_ENC, info, (short) 0, padded);
    Util.arrayCopy(tmp, T_IV, infoIv, (short) 0, (short) 16);
    infoLen = len;
    JCSystem.commitTransaction();
}

/** IV cua doan anh = baseIv voi 2 byte cuoi XOR so thu tu doan. */
private void chunkIv(byte[] baseIv, short baseOff, short offset) {
    Util.arrayCopyNonAtomic(baseIv, baseOff, tmp, T_IV, (short) 16);
    short idx = (short) (offset / PHOTO_CHUNK);
    Util.setShort(tmp, (short) (T_IV + 14), (short) (Util.getShort(tmp, (short) (T_IV + 14)) ^ idx));
}`, 'Mã hóa thông tin và tính IV cho từng đoạn ảnh'),
  P('Ảnh mới bắt đầu bằng SET_PHOTO với offset 0: thẻ sinh IV gốc mới cho ảnh. Các đoạn sau gửi nối tiếp với offset là bội số của 240; đoạn nào cũng mã hóa độc lập với IV riêng nên khi đọc, phần mềm có thể lấy từng đoạn bằng GET_PHOTO mà không cần giải mã cả ảnh. Đoạn trả về ngắn hơn 240 byte là đoạn cuối.'),
  H3('2.2.3. Ví và chữ ký giao dịch'),
  P('Hàm changeBalance xử lý chung TOPUP và PAY. Với TOPUP, thẻ kiểm tra thêm PIN Admin gửi kèm; sau đó giải mã ví, cộng hoặc trừ số tiền (báo 6910 khi không đủ), tăng số thứ tự giao dịch, mã hóa và ghi lại ví trong một giao dịch, cuối cùng dựng nội dung 29 byte và ký.'),
  ...code(`
if (ins == INS_TOPUP) {
    checkPin(adminPin, buf, (short) (ISO7816.OFFSET_CDATA + 1), admLen); // the tu kiem tra PIN Admin
    adminPin.reset();
    amt = (short) (ISO7816.OFFSET_CDATA + 1 + admLen);
}
loadWallet();                                       // giai ma vi bang K
if (ins == INS_TOPUP) { if (add32(tmp, T_PLAIN, buf, amt)) ISOException.throwIt(ISO7816.SW_WRONG_DATA); }
else if (sub32(tmp, T_PLAIN, buf, amt)) ISOException.throwIt(SW_NOT_ENOUGH_MONEY);   // 6910
for (short i = (short) (T_PLAIN + 7); i >= (short) (T_PLAIN + 4); i--) {  // so giao dich + 1
    if (++tmp[i] != 0) break;
}
storeWallet();                                      // ma hoa, ghi trong 1 giao dich Java Card
// Noi dung ky: [INS][so tien 4][nonce 16][so du moi 4][so giao dich 4]
short m = (short) (T_PLAIN + 16);
tmp[m] = ins;
Util.arrayCopyNonAtomic(buf, amt, tmp, (short) (m + 1), (short) 20);
Util.arrayCopyNonAtomic(tmp, T_PLAIN, tmp, (short) (m + 21), (short) 8);
short sigLen = sign(m, (short) 29);`, 'Cộng trừ số dư và ký giao dịch (rút gọn từ changeBalance)'),
  H3('2.2.4. Các ràng buộc của Java Card 2.2.2'),
  B([b('Không có RSA kèm SHA-256: '), 'Java Card 2.2.2 chỉ có Signature.ALG_RSA_SHA_PKCS1 (SHA-1), nên chữ ký dùng RSA-1024 PKCS#1 v1.5 với SHA-1; phía máy tính kiểm tra bằng SHA1withRSA.']),
  B([b('Chỉ có byte và short: '), 'số tiền và số giao dịch 4 byte được cộng, trừ thủ công theo từng byte (hàm add32, sub32), có kiểm tra tràn.']),
  B([b('Bộ nhớ RAM nhỏ: '), 'applet dùng một mảng tạm 544 byte loại CLEAR_ON_DESELECT chia thành các vùng cố định (băm, IV, khóa, bản rõ, bản mã), không cấp phát mới khi xử lý lệnh.']),
  B([b('Tính nguyên tố: '), 'mọi cập nhật nhiều trường (PIN + salt + K đã bọc, ví, thông tin) đặt trong beginTransaction/commitTransaction.']),
  B([b('Giới hạn APDU: '), 'ảnh 10 KB được đọc, ghi theo đoạn 240 byte bằng tham số offset ở P1P2.']),

  H2('2.3. Cài đặt phần mềm máy tính'),
  H3('2.3.1. Kiểm tra thẻ thật khi đăng nhập'),
  P('Hàm login của MemberService cài đặt luồng ở mục 1.5.2. Thứ tự kiểm tra có chủ ý: chỉ sau khi PIN đúng mới đọc được mã hội viên; thẻ chưa đăng ký hoặc đã bị vô hiệu bị loại trước khi tốn một lần ký RSA; cuối cùng là AUTH với nonce mới.'),
  ...code(`
public MemberInfo login(String pin) throws CardException, CardService.CardError, SQLException {
    card.verifyPin(pin);
    MemberInfo info = card.getInfo();
    PublicKey key = expectedPublicKey(info.maHV);
    if (key == null) { /* the chua dang ky: ghi nhat ky, tu choi */ }
    if (isCardDisabled(info.maHV)) { /* the da bao mat: ngat the, tu choi */ }
    byte[] nonce = nonce();                               // 16 byte SecureRandom
    if (!verify(key, CardService.authData(nonce), card.auth(nonce))) {
        db.log(info.maHV, "Phát hiện thẻ giả", "Chữ ký AUTH không khớp khóa công khai đã đăng ký", true);
        card.disconnect();
        throw new CardService.CardError(0, "Thẻ không hợp lệ: chữ ký không khớp khóa công khai đã đăng ký (thẻ giả?)");
    }
    return info;
}`, 'Đăng nhập và kiểm tra thẻ thật (MemberService.java, rút gọn)'),
  H3('2.3.2. Kiểm tra chữ ký trước khi ghi giao dịch'),
  ...code(`
byte[] d = r.signedData();                                // 29 byte thẻ đã ký
boolean sameRequest = Arrays.equals(Arrays.copyOfRange(d, 1, 5), CardService.int4(amount))
        && Arrays.equals(Arrays.copyOfRange(d, 5, 21), nonce);
if (!sameRequest || !MemberService.verify(key, d, r.signature())) {
    db.log(maHV, type + ": chữ ký không hợp lệ", "...", true);
    throw new CardService.CardError(0, "Chữ ký giao dịch không hợp lệ, giao dịch không được ghi nhận");
}
if (r.txCount() <= db.lastTxCount(maHV)) {                // chống gửi lại
    db.log(maHV, type + ": giao dịch gửi lại", "Số thứ tự " + r.txCount(), true);
    throw new CardService.CardError(0, "Số thứ tự giao dịch đã được ghi trước đó");
}
db.addTransaction(maHV, type, amount, r.balance(), r.txCount(), note, nonce, r.signature(), true);`, 'Kiểm tra giao dịch trước khi ghi CSDL (WalletService.record)'),
  H3('2.3.3. Lưu mật khẩu và PIN Admin'),
  P('Lớp Database băm mật khẩu Admin, PIN Admin chung và mã khôi phục bằng PBKDF2-HMAC-SHA256 với salt ngẫu nhiên 16 byte và 100 000 vòng lặp; so sánh bằng MessageDigest.isEqual để tránh rò rỉ thời gian. Mã khôi phục 12 ký tự hiện một lần lúc tạo tài khoản, dùng xong thì cấp mã mới. PIN Admin lưu theo phiên bản trong bảng admin_pins, mỗi hội viên ghi phiên bản PIN Admin của thẻ mình (pin_admin_ver) để phần mềm biết thẻ nào cần cập nhật.'),
  P('CardService là lớp duy nhất dựng lệnh APDU. Mỗi hàm tương ứng một lệnh, kiểm tra SW trả về và ném lỗi CardError kèm thông báo tiếng Việt. Ảnh được nén bằng hàm compressPhoto trước khi chia đoạn ghi lên thẻ.'),

  H2('2.4. Kết quả chương trình'),
  P('Phần này trình bày các màn hình chính theo thứ tự một lần sử dụng thực tế: Admin phát hành thẻ, hội viên đăng nhập và dùng các chức năng, sau đó là các chức năng quản trị.'),
  H3('2.4.1. Phát hành thẻ và đăng nhập'),
  P('Lần đầu chạy, phần mềm yêu cầu tạo tài khoản Admin và đặt PIN Admin chung; mã khôi phục hiện một lần duy nhất. Khi cắm thẻ trắng, màn Kết nối thẻ tự chuyển sang Khởi tạo thẻ sau khi Admin đăng nhập; thẻ đã phát hành thì chuyển sang Nhập mã PIN.'),
  ...image('man-hinh/18_taoadmin.png', 'Tạo tài khoản Admin đầu tiên và PIN Admin chung', 520),
  ...image('man-hinh/01_ketnoi.png', 'Màn Kết nối thẻ: chọn đầu đọc, nhận biết thẻ trắng hay thẻ đã phát hành', 520),
  ...image('man-hinh/00_admin.png', 'Đăng nhập Admin trước khi dùng chức năng quản trị', 520),
  ...image('man-hinh/02_khoitao.png', 'Khởi tạo thẻ: nhập thông tin, ảnh và PIN Admin; thẻ mới dùng PIN do quầy đặt', 520),
  ...image('man-hinh/03_pin.png', 'Nhập mã PIN: sai PIN thẻ báo số lần thử còn lại', 520),
  H3('2.4.2. Chức năng của hội viên'),
  P('Sau khi đăng nhập, màn Thông tin hội viên hiển thị dữ liệu vừa giải mã từ thẻ: ảnh, họ tên, gói tập, hạn gói và số dư. Từ đây hội viên sửa thông tin, đổi PIN, nạp tiền, gia hạn gói và xem lịch sử giao dịch.'),
  ...image('man-hinh/04_thongtin.png', 'Thông tin hội viên đọc từ thẻ sau khi giải mã, kèm mã thẻ', 520),
  ...image('man-hinh/05_naptien.png', 'Nạp tiền tại quầy: cần PIN Admin, kết quả có chữ ký RSA', 520),
  ...image('man-hinh/06_giahan.png', 'Gia hạn gói tập bằng số dư trên thẻ', 520),
  ...image('man-hinh/07_lichsu.png', 'Lịch sử giao dịch kèm trạng thái chữ ký', 520),
  ...image('man-hinh/08_doipin.png', 'Đổi PIN lần đầu: thẻ đòi đổi PIN do quầy đặt, bọc lại khóa K theo PIN mới', 520),
  ...image('man-hinh/09_mokhoa.png', 'Mở khóa thẻ và đặt lại PIN bằng PIN Admin', 520),
  H3('2.4.3. Check-in và quản trị'),
  P('Quầy check-in chạy độc lập, chỉ cần quẹt thẻ. Các màn quản trị chỉ mở sau khi Admin đăng nhập và tự đóng sau 5 phút không thao tác.'),
  ...image('man-hinh/12_checkin.png', 'Quầy check-in / check-out bằng cách quẹt thẻ', 520),
  ...image('man-hinh/11_quantri.png', 'Màn Quản trị với bảng thống kê', 520),
  ...image('man-hinh/10_danhsach.png', 'Danh sách hội viên: mã thẻ, báo mất, đổi thẻ hỏng, cấp lại thẻ', 520),
  ...image('man-hinh/13_nhatky.png', 'Nhật ký hoạt động, lọc riêng cảnh báo bảo mật', 520),
  ...image('man-hinh/14_goitap.png', 'Quản lý gói tập', 520),
  ...image('man-hinh/16_caplai.png', 'Cấp lại thẻ cho hội viên đã báo mất, chuyển số dư theo CSDL', 520),
  ...image('man-hinh/15_doimatkhau.png', 'Đổi mật khẩu Admin', 520),
  ...image('man-hinh/17_doipinadmin.png', 'Đổi PIN Admin chung của phòng gym', 520),
  ...image('man-hinh/19_khaythe.png', 'Khay thẻ đã lưu (đa thẻ ảo, chế độ demo)', 200),

  H2('2.5. Kiểm thử'),
  H3('2.5.1. Phương pháp'),
  P('Nhóm kiểm thử theo hai cách. Thứ nhất, bốn chương trình kiểm thử tự động gửi lệnh tới thẻ trên JCIDE hoặc gọi trực tiếp các lớp nghiệp vụ, so sánh mã SW, dữ liệu trả về và nội dung CSDL với kết quả mong đợi. Thứ hai, chạy tay toàn bộ kịch bản demo 28 bước trên phần mềm thật. Kết quả tự động được tổng hợp trong bảng dưới đây.'),
  ...table([2600, 4600, 1800], [
    ['Chương trình', 'Phạm vi', 'Kết quả'],
    ['AppletTest', '17 lệnh APDU của applet: PIN, khóa thẻ, mã hóa, ảnh 10 KB, ví, RSA, đổi PIN Admin, mã thẻ, bắt buộc đổi PIN; gửi APDU thẳng tới thẻ', '131/131 đạt'],
    ['ScenarioTest', 'Kịch bản nghiệp vụ qua các lớp Service: thẻ giả, thẻ chưa đăng ký, giao dịch gửi lại, không đủ tiền, đối chiếu số dư, check-in, báo mất, mã thẻ, bắt buộc đổi PIN; lượt 2 cấp lại thẻ với mã thẻ mới', '75/75 + 10/10 đạt'],
    ['DbCheck', 'Lớp CSDL trên cả SQLite và MySQL: tài khoản Admin, mã khôi phục, PIN Admin theo phiên bản, thống kê, check-out, mã hội viên và mã thẻ tự sinh', '33/33 đạt'],
    ['VirtualCardTest', 'Khay đa thẻ ảo, bắt buộc đổi PIN, nâng cấp CSDL cũ còn PIN dạng rõ, đơn nạp tiền QR sandbox, chữ ký HMAC VNPay, không cần JCIDE', '34/34 đạt'],
    ['Tổng', '', '283/283 đạt'],
  ], 'Kết quả kiểm thử tự động'),
  H3('2.5.2. Kiểm thử ở mức lệnh APDU'),
  P('AppletTest gửi trực tiếp các lệnh APDU tới thẻ trên JCIDE. Bảng dưới đây minh họa một chuỗi trao đổi điển hình trên thẻ trắng với PIN 1234, PIN Admin 9999 (dữ liệu viết ở dạng hexa, phần dài được rút gọn bằng dấu …).'),
  ...table([600, 3800, 2600, 2000], [
    ['Bước', 'Lệnh gửi', 'Thẻ trả về', 'Ý nghĩa'],
    ['1', 'B0 01 00 00', '00 03 00 90 00', 'Thẻ trắng, còn 3 lần thử'],
    ['2', 'B0 30 00 00', '69 85', 'Chưa khởi tạo thì không đọc được'],
    ['3', 'B0 10 00 00 Lc 04 31323334 04 39393939 13 4759…3031 …', '90 00', 'INIT với PIN, PIN Admin, mã thẻ'],
    ['4', 'B0 10 00 00 … (lần 2)', '69 85', 'INIT chỉ chạy một lần'],
    ['5', 'B0 30 00 00', '69 82', 'Chưa nhập PIN'],
    ['6', 'B0 20 00 00 04 31313131', '63 C2', 'Sai PIN, còn 2 lần'],
    ['7', 'B0 20 00 00 04 31323334', '90 00', 'Đúng PIN, K được mở'],
    ['8', 'B0 30 00 00', '… 90 00', 'Thông tin đã giải mã'],
    ['8a', 'B0 42 00 00 14 00000001 [nonce]', '69 11', 'Chưa đổi PIN do quầy đặt'],
    ['8b', 'B0 21 00 00 09 04 31323334 34333231', '90 00', 'Đổi PIN 1234 → 4321'],
    ['9', 'B0 41 00 00 19 04 31313131 000000C8 [nonce]', '63 C2', 'TOPUP với PIN Admin sai'],
    ['10', 'B0 41 00 00 14 000000C8 [nonce]', '67 00', 'TOPUP thiếu PIN Admin'],
    ['11', 'B0 41 00 00 19 04 39393939 000000C8 [nonce]', '000000C8 00000001 [chữ ký] 90 00', 'Nạp 200, số dư 200, giao dịch 1'],
    ['12', 'B0 42 00 00 14 000003E8 [nonce]', '69 10', 'Thanh toán 1000 khi chỉ có 200'],
    ['13', 'B0 51 00 00 10 [nonce]', '[chữ ký 128 byte] 90 00', 'AUTH không cần PIN'],
  ], 'Ví dụ trao đổi APDU khi kiểm thử applet', { mono: true, monoCol: 1 }),
  H3('2.5.3. Các ca kiểm thử bảo mật tiêu biểu'),
  ...table([600, 3400, 3400, 1600], [
    ['STT', 'Tình huống', 'Kết quả mong đợi', 'Kết quả'],
    ['1', 'Nhập sai PIN 1, 2 lần', 'Thẻ trả 63C2, 63C1; phần mềm báo số lần thử còn lại', 'Đạt'],
    ['2', 'Nhập sai PIN lần thứ 3', 'Thẻ trả 6983, chuyển trạng thái Bị khóa; nhập đúng PIN cũng bị từ chối', 'Đạt'],
    ['3', 'Mở khóa bằng PIN Admin', 'Số lần thử về 3, PIN cũ dùng lại được', 'Đạt'],
    ['4', 'Quên PIN, Admin đặt lại PIN', 'PIN mới dùng được; thông tin, ảnh, số dư còn nguyên', 'Đạt'],
    ['5', 'Gọi GET_INFO khi chưa nhập PIN', 'Thẻ trả 6982', 'Đạt'],
    ['6', 'Gọi INIT lần thứ hai', 'Thẻ trả 6985, dữ liệu không đổi', 'Đạt'],
    ['6a', 'Thanh toán, sửa thông tin khi còn dùng PIN do quầy đặt (sau phát hành hoặc sau khi Admin đặt lại PIN)', 'Thẻ trả 6911; đổi PIN xong thì dùng được', 'Đạt'],
    ['6b', 'Đổi PIN sang đúng PIN cũ', 'Thẻ trả 6A80, không trừ lượt thử', 'Đạt'],
    ['7', 'Đọc dữ liệu EEPROM của thẻ', 'Chỉ thấy bản mã; ghi cùng nội dung hai lần cho bản mã khác nhau (IV mới)', 'Đạt'],
    ['8', 'Dùng thẻ giả (tools/FakeCard) mang thông tin hội viên thật', 'Chữ ký AUTH sai, từ chối đăng nhập, nhật ký ghi “Phát hiện thẻ giả”', 'Đạt'],
    ['9', 'Gửi TOPUP không kèm PIN Admin', 'Thẻ trả 6700, số dư không đổi', 'Đạt'],
    ['10', 'Gửi TOPUP với PIN Admin sai', 'Thẻ trả 63Cx, số dư không đổi', 'Đạt'],
    ['11', 'Thanh toán quá số dư', 'Thẻ trả 6910, số dư không đổi, không ghi giao dịch', 'Đạt'],
    ['12', 'Gửi lại một kết quả giao dịch cũ', 'Số thứ tự không tăng, không ghi CSDL, nhật ký cảnh báo', 'Đạt'],
    ['13', 'Sửa nonce hoặc chữ ký trong kết quả', 'Kiểm tra chữ ký thất bại, không ghi giao dịch', 'Đạt'],
    ['14', 'Sửa số dư trong CSDL rồi đăng nhập', 'Phần mềm báo số dư lệch, ghi nhật ký', 'Đạt'],
    ['15', 'Dùng thẻ đã báo mất, nhập đúng PIN', 'Từ chối đăng nhập và check-in', 'Đạt'],
    ['16', 'Check-in khi gói hết hạn / khi đang trong phòng', 'Từ chối; quẹt lần hai là check-out', 'Đạt'],
    ['17', 'Rút thẻ giữa lúc nạp tiền', 'Số dư và số thứ tự giao dịch giữ giá trị cũ (giao dịch Java Card)', 'Đạt'],
    ['18', 'Admin không thao tác 5 phút', 'Tự đăng xuất, về màn Kết nối', 'Đạt'],
  ], 'Các ca kiểm thử bảo mật tiêu biểu'),
  H3('2.5.4. Demo'),
  P('Kịch bản demo (tài liệu KICH_BAN_DEMO.md) gồm 28 bước đi qua toàn bộ chức năng: tạo tài khoản Admin, phát hành thẻ có ảnh, đăng nhập, sửa thông tin, nạp tiền, gia hạn gói, đổi PIN, khóa và mở khóa thẻ, đặt lại PIN, thẻ giả bị phát hiện, check-in và check-out, báo mất và cấp lại thẻ, khay đa thẻ ảo và nạp tiền QR. Kịch bản kèm dữ liệu mẫu và ảnh mẫu để chạy lại nhanh khi bảo vệ.'),

  H2('2.6. Đánh giá'),
  H3('2.6.1. Đối chiếu với yêu cầu'),
  ...table([2900, 6100], [
    ['Yêu cầu', 'Mức đáp ứng'],
    ['Giao diện', 'Giao diện Swing phẳng (FlatLaf), tiếng Việt, 17 màn hình, kiểm tra dữ liệu nhập, báo lỗi theo mã SW'],
    ['Khởi tạo thẻ', 'Lệnh INIT chạy một lần; thẻ sinh khóa AES và RSA; mã hội viên và mã thẻ (Card ID có cấu trúc) tự sinh; ảnh tự nén'],
    ['Thay đổi thông tin cá nhân', 'UPDATE_INFO, SET_PHOTO; CSDL cập nhật bản sao'],
    ['Mã hóa thông tin', 'AES-128 CBC cho thông tin, ảnh, số dư; khóa K bọc bằng khóa sinh từ PIN bằng PBKDF2-HMAC-SHA256 có salt'],
    ['Đổi PIN, mã hóa PIN', 'OwnerPIN trên thẻ, sai 3 lần khóa; PIN do quầy đặt bắt buộc đổi; đổi PIN chỉ bọc lại K; CSDL chỉ lưu PIN dạng băm PBKDF2'],
    ['Cặp khóa RSA', 'RSA-1024 sinh trên thẻ, khóa riêng không rời thẻ; khóa công khai lưu CSDL'],
    ['Xác thực theo chức năng', 'PIN cho thao tác của hội viên; PIN Admin do thẻ kiểm tra cho nạp tiền, mở khóa; AUTH chống thẻ giả; chữ ký RSA cho mỗi giao dịch'],
    ['Cơ sở dữ liệu', '9 bảng, SQLite hoặc MySQL, tự nâng cấp'],
    ['Demo', 'Kịch bản 28 bước, 283 ca kiểm thử tự động đạt'],
  ], 'Đối chiếu kết quả với yêu cầu của đề tài'),
  P('So với cách quản lý bằng thẻ mã vạch hoặc thẻ từ nêu ở mục 1.1.1, hệ thống mới khắc phục được các vấn đề chính:'),
  ...table([2400, 3200, 3400], [
    ['Tiêu chí', 'Thẻ mã vạch / thẻ từ', 'Thẻ hội viên Java Card'],
    ['Làm giả thẻ', 'Sao chép dễ dàng, máy không phân biệt được', 'Thẻ giả không có khóa riêng RSA, bị phát hiện khi đăng nhập và check-in'],
    ['Mất thẻ', 'Người nhặt được dùng ngay', 'Cần PIN, sai 3 lần khóa; báo mất là thẻ bị vô hiệu vĩnh viễn'],
    ['Thông tin cá nhân', 'Lưu dạng rõ trên máy chủ', 'Mã hóa AES trên thẻ, khóa sinh từ PIN'],
    ['Số dư tài khoản', 'Chỉ có trên máy chủ, sửa CSDL là đổi được', 'Nằm trên thẻ, mỗi giao dịch có chữ ký; sửa CSDL bị phát hiện khi đối chiếu'],
    ['Nạp tiền gian lận', 'Phụ thuộc nhân viên', 'Thẻ đòi PIN Admin; mọi lần nạp ghi nhật ký kèm tên Admin'],
    ['Mượn thẻ vào tập', 'Không kiểm soát', 'Thẻ đang có người trong phòng thì không check-in thêm'],
  ], 'So sánh với cách quản lý cũ'),
  H3('2.6.2. Hạn chế'),
  B([b('Khay đa thẻ ảo chỉ là mô phỏng: '), 'được làm để demo nhiều thẻ khi JCIDE mất thẻ sau mỗi lần chạy. PIN và PIN Admin của thẻ ảo chỉ lưu dạng băm, nhưng thông tin, ảnh và khóa riêng RSA của thẻ ảo (cặp khóa riêng, không phải khóa của thẻ thật) nằm dạng rõ trong bảng virtual_cards, nên thẻ ảo không có tính chống nhân bản và bảo vệ khóa như thẻ thật.']),
  B([b('PIN ngắn: '), 'PIN 4 chữ số chỉ có 10 000 khả năng. Ai lấy được bản băm trong CSDL vẫn dò được PIN trong vài phút; trên thẻ thì OwnerPIN khóa sau 3 lần sai. Số vòng PBKDF2 trên thẻ (100) chưa được đo trên thẻ vật lý.']),
  B([b('Nạp tiền QR, VNPay là sandbox: '), 'trang thanh toán có nút xác nhận không đi kèm tiền thật; server mở cổng 8888 trong mạng LAN; PIN Admin cho lệnh nạp do nhân viên nhập một lần mỗi phiên và chỉ giữ trong RAM để hội viên tự nạp; VNPay chỉ xác nhận qua URL trả về, chưa có IPN giữa hai máy chủ.']),
  B([b('Thuật toán: '), 'RSA-1024 và SHA-1 do giới hạn của Java Card 2.2.2, chưa đạt khuyến nghị hiện nay (RSA-2048 hoặc ECDSA với SHA-256).']),
  B([b('PIN Admin dùng chung: '), 'mọi thẻ có cùng PIN Admin; lộ PIN Admin thì phải đổi trên toàn bộ thẻ.']),
  B([b('Phạm vi: '), 'chưa chạy trên thẻ và đầu đọc thật; một quầy, một đầu đọc; MySQL trong Docker dùng mật khẩu mặc định.']),
  H3('2.6.3. Hướng phát triển'),
  B('Nạp applet vào thẻ Java Card thật, dùng Java Card 3.x với RSA-2048 hoặc ECDSA và SHA-256.'),
  B('Nạp tiền qua cổng thanh toán thật: xác nhận bằng IPN, máy chủ ký lệnh nạp bằng khóa riêng thay cho PIN Admin.'),
  B('PIN Admin riêng cho từng thẻ, sinh từ khóa chủ của phòng gym; nhiều tài khoản Admin có phân quyền.'),
  B('Ứng dụng di động cho hội viên, nhiều quầy dùng chung CSDL trên máy chủ, báo cáo doanh thu.'),

  plainH('KẾT LUẬN'),
  P('Đề tài đã xây dựng được một hệ thống thẻ hội viên phòng gym hoàn chỉnh gồm applet Java Card, phần mềm quầy và cơ sở dữ liệu. Hệ thống đáp ứng đầy đủ yêu cầu của học phần: xác thực bằng PIN có giới hạn số lần thử, thông tin và ảnh mã hóa AES với khóa sinh từ PIN, cặp khóa RSA sinh trên thẻ dùng để phát hiện thẻ giả và ký từng giao dịch, ví tiền trên thẻ, phần mềm có CSDL và demo đủ chức năng.'),
  P('Điểm nhóm tâm đắc nhất là thiết kế hai lớp khóa (khóa chính K bọc bằng khóa sinh từ PIN) giúp đổi PIN và đặt lại PIN mà không phải mã hóa lại dữ liệu, cùng nguyên tắc “thẻ làm trước, CSDL ghi sau” với chữ ký RSA, nonce và số thứ tự giao dịch, khiến việc sửa CSDL hay gửi lại giao dịch đều bị phát hiện. Qua đề tài, nhóm hiểu rõ hơn cách lập trình Java Card với tài nguyên hạn chế, giao thức APDU và cách kết hợp mật mã đối xứng, khóa công khai và hàm băm trong một hệ thống thực tế.'),
  P('Hệ thống vẫn còn các hạn chế đã nêu, chủ yếu do chạy trên trình giả lập và giới hạn của Java Card 2.2.2. Đây cũng là hướng nhóm tiếp tục hoàn thiện: chạy trên thẻ thật, nâng cấp thuật toán và tích hợp cổng thanh toán thật.'),

  plainH('TÀI LIỆU THAM KHẢO'),
  ...(() => { const r = newList(); return [
    N('Bài giảng học phần Công nghệ thẻ thông minh, Học viện Kỹ thuật Mật mã (các bài 1–4 và bài thực hành 1–6).', r),
    N('Oracle, Java Card 2.2.2 Platform Specification: Application Programming Interface, Runtime Environment, Virtual Machine.', r),
    N('ISO/IEC 7816-4:2020, Identification cards – Integrated circuit cards – Part 4: Organization, security and commands for interchange.', r),
    N('NIST FIPS 197, Advanced Encryption Standard (AES); NIST FIPS 180-4, Secure Hash Standard.', r),
    N('RFC 8017, PKCS #1: RSA Cryptography Specifications Version 2.2.', r),
    N('RFC 8018, PKCS #5: Password-Based Cryptography Specification Version 2.1 (PBKDF2).', r),
    N('Zhiqun Chen, Java Card Technology for Smart Cards: Architecture and Programmer’s Guide, Addison-Wesley, 2000.', r),
    N('VNPay, Tài liệu tích hợp cổng thanh toán VNPay Sandbox.', r),
  ]; })(),

  ...(() => { startChapter('A'); return []; })(),
  plainH('PHỤ LỤC A. DANH SÁCH CHỨC NĂNG'),
];
})();

// Phụ lục A: đọc từ file Excel quản lý chức năng nếu có bản xuất JSON
const featPath = path.join(__dirname, 'chuc_nang.json');
const feats = JSON.parse(fs.readFileSync(featPath, 'utf8'));
const appA = table([700, 1300, 2900, 4100], [['Mã', 'Nhóm', 'Chức năng', 'Xác thực']].concat(feats.map((f) => [f[0], f[1], f[2], f[5]])),
  'Danh sách 44 chức năng của hệ thống');


startChapter('B');
const appB = [
  plainH('PHỤ LỤC B. HƯỚNG DẪN CÀI ĐẶT VÀ CHẠY NHANH'),
  P('Hướng dẫn chi tiết từng màn hình nằm trong tài liệu HDSD_The_hoi_vien_Gym.docx. Phần này tóm tắt các bước để chạy lại hệ thống khi chấm bài.'),
  ...(() => { const r = newList(); return [
    N('Cài JDK 17 trở lên, NetBeans và JCIDE. Đặt thư mục gym-card ở đường dẫn không dấu, không dấu cách.', r),
    N('Trong JCIDE vào Tool → Options → Run/Debug, chọn JCVM Started by IDE và Enable PCSC Interface (làm một lần).', r),
    N('Mở applet/GymApplet.jcsln, bấm Ctrl+F7 để build rồi Run, đợi dòng “You can send apdu with PC/SC interface now”.', r),
    N('Trong NetBeans mở project desktop, bấm F6. Chọn đầu đọc JAVACOS Virtual Contact Reader 0, bấm Kết nối.', r),
    N('Lần đầu bấm Quản trị để tạo tài khoản Admin và đặt PIN Admin chung; chép lại mã khôi phục.', r),
    N('Muốn dùng MySQL: chạy docker compose up -d trong thư mục gym-card, chép desktop/db.properties.example thành db.properties và điền url jdbc:mysql://localhost:3307/gym.', r),
  ]; })(),
  P('Các chương trình kiểm thử chạy từ thư mục gym-card (biến CP là classpath gồm desktop/target/classes và các thư viện sqlite-jdbc, slf4j-api, mysql-connector-j, flatlaf, xem README):'),
  ...table([4300, 4700], [
    ['Lệnh', 'Kiểm tra'],
    ['java tools/AppletTest.java', '131 phép thử 17 lệnh APDU (cần thẻ trắng JCIDE)'],
    ['java -cp "%CP%" tools/ScenarioTest.java', '75 phép thử kịch bản nghiệp vụ (cần thẻ trắng)'],
    ['java -cp "%CP%" tools/ScenarioTest.java reissue', '10 phép thử cấp lại thẻ (Run lại JCIDE trước)'],
    ['java -cp "%CP%" tools/DbCheck.java', '33 phép thử lớp CSDL, không cần thẻ'],
    ['java -cp "%CP%" tools/VirtualCardTest.java', '34 phép thử thẻ ảo, nâng cấp CSDL, QR, VNPay, không cần JCIDE'],
    ['java tools/FakeCard.java HV001 "Lê Văn An" 1234', 'Tạo thẻ giả để demo phát hiện thẻ giả'],
  ], 'Các lệnh kiểm thử', { mono: true, monoCol: 0 }),
];

// ------------------------------------------------------------------ tài liệu
const numbering = [];
for (let k = 1; k <= 30; k++) {
  numbering.push({ reference: `n${k}`, levels: [{ level: 0, format: LevelFormat.DECIMAL, text: '%1.', alignment: AlignmentType.LEFT,
    style: { paragraph: { indent: { left: 720, hanging: 360 } } } }] });
}
numbering.push({ reference: 'k1', levels: [{ level: 0, format: LevelFormat.DECIMAL, text: '%1.', alignment: AlignmentType.LEFT,
  style: { paragraph: { indent: { left: 720, hanging: 360 } } } }] });
numbering.push({ reference: 'bul', levels: [
  { level: 0, format: LevelFormat.BULLET, text: '–', alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 720, hanging: 360 } } } },
  { level: 1, format: LevelFormat.BULLET, text: '+', alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 1200, hanging: 360 } } } },
] });

const page = { size: { width: 11906, height: 16838 }, margin: { top: 1134, bottom: 1134, left: 1701, right: 1134 } };
const footer = new Footer({ children: [new Paragraph({ alignment: AlignmentType.CENTER, children: [new TextRun({ children: [PageNumber.CURRENT], size: 22 })] })] });

const doc = new Document({
  creator: 'Nhóm đề tài thẻ hội viên phòng gym',
  title: 'Báo cáo: Hệ thống thẻ hội viên phòng gym',
  styles: {
    default: { document: { run: { font: FONT, size: 26 } } },
    paragraphStyles: [
      { id: 'Heading1', name: 'Heading 1', basedOn: 'Normal', next: 'Normal', quickFormat: true,
        run: { font: FONT, size: 30, bold: true }, paragraph: { spacing: { before: 240, after: 240 }, keepNext: true, outlineLevel: 0 } },
      { id: 'Heading2', name: 'Heading 2', basedOn: 'Normal', next: 'Normal', quickFormat: true,
        run: { font: FONT, size: 28, bold: true }, paragraph: { spacing: { before: 240, after: 120 }, keepNext: true, outlineLevel: 1 } },
      { id: 'Heading3', name: 'Heading 3', basedOn: 'Normal', next: 'Normal', quickFormat: true,
        run: { font: FONT, size: 26, bold: true, italics: true }, paragraph: { spacing: { before: 180, after: 100 }, keepNext: true, outlineLevel: 2 } },
      { id: 'ChuThichHinh', name: 'ChuThichHinh', basedOn: 'Normal', next: 'Normal',
        run: { font: FONT, size: 24, italics: true }, paragraph: { alignment: AlignmentType.CENTER, spacing: { after: 200 } } },
      { id: 'ChuThichBang', name: 'ChuThichBang', basedOn: 'Normal', next: 'Normal',
        run: { font: FONT, size: 24, italics: true, bold: true }, paragraph: { alignment: AlignmentType.CENTER, spacing: { before: 120, after: 80 } } },
    ],
  },
  numbering: { config: numbering },
  features: { updateFields: true },
  sections: [
    { properties: { page }, children: front.slice(0, 16) },
    { properties: { page, type: SectionType.NEXT_PAGE }, footers: { default: footer }, children: [...front.slice(16), ...ch1, ...ch2, ...appA, ...appB] },
  ],
});
Packer.toBuffer(doc).then((buf) => { fs.writeFileSync(process.argv[2], buf); console.log('ok'); });
