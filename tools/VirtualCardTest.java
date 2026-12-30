import gym.desktop.*;

import java.io.File;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Kiểm thử khay đa thẻ ảo (thẻ mô phỏng lưu trong CSDL) và nạp tiền QR / VNPay Sandbox, không cần JCIDE.
 * Chạy (trong gym-card, sau khi build):  java -cp "%CP%" tools/VirtualCardTest.java
 * Lưu ý: thẻ ảo là bản mô phỏng bằng phần mềm (PIN lưu dạng băm, khóa RSA nằm trong CSDL), xem mục Hạn chế trong README / HDSD.
 */
public class VirtualCardTest {
    interface Op { void run() throws Exception; }

    static int pass, fail;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "  [ĐẠT] " : "  [KHÔNG ĐẠT] ") + name);
        if (ok) pass++; else fail++;
    }

    static void expectError(String name, Op op, String text) {
        try {
            op.run();
            check(name + " (không báo lỗi)", false);
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            check(name + ": \"" + m + "\"", m.contains(text));
        }
    }

    public static void main(String[] a) throws Exception {
        File f = File.createTempFile("gym-virtual", ".db");
        f.deleteOnExit();
        try (Database db = new Database(f.getPath())) {
            db.setAdminPin("87654321");
            VirtualCardManager mgr = new VirtualCardManager(db);
            CardService card = new CardService();
            card.setVirtualCards(mgr);
            MemberService members = new MemberService(card, db);
            WalletService wallet = new WalletService(card, db);

            System.out.println("== Khay đa thẻ ảo: phát hành, giao dịch");
            expectError("Chưa cắm thẻ thì không kết nối được đầu đọc ảo", () -> card.connect(CardService.VIRTUAL_READER), "Chưa cắm thẻ");
            VirtualCard t1 = db.createVirtualCard("Thẻ trắng 1");
            mgr.insert(t1);
            card.connect(CardService.VIRTUAL_READER);
            check("Thẻ ảo mới là thẻ trắng", !card.isInitialized());
            MemberInfo m1 = new MemberInfo();
            m1.maHV = db.nextMemberId(); m1.hoTen = "Lê Văn An"; m1.ngaySinh = "15/08/2003"; m1.sdt = "0912345678";
            String id1 = members.issueCard("1111", "87654321", m1, null);
            check("Phát hành thẻ ảo cho " + m1.maHV + ": CSDL có hội viên, khóa công khai khớp thẻ ảo",
                    m1.maHV.equals("HV001") && db.memberExists("HV001") && card.getPublicKey().equals(db.virtualPublicKey("HV001")));
            check("Mã thẻ " + id1 + " đọc được từ thẻ và nằm trong danh sách hội viên",
                    id1.endsWith("-000001") && card.getCardId().equals(id1) && db.members(id1).get(0).info().maHV.equals("HV001"));
            wallet.topUp("HV001", 500, "87654321", null);
            Database.GymPackage p1 = db.packages().stream().filter(p -> p.months() == 1).findFirst().orElseThrow();
            check("Thẻ mới đòi đổi PIN do quầy đặt", card.getStatus().mustChangePin());
            expectError("Chưa đổi PIN thì không thanh toán được", () -> wallet.payPackage(db.member("HV001"), p1), "phải đổi PIN");
            expectError("PIN mới trùng PIN cũ bị từ chối", () -> members.changePin("HV001", "1111", "1111"), "");
            members.changePin("HV001", "1111", "1234");
            check("Đổi PIN xong thẻ hết đòi đổi", !card.getStatus().mustChangePin());
            MemberInfo after = wallet.payPackage(db.member("HV001"), p1);
            check("Nạp 500 rồi mua gói 1 tháng (300): số dư 200, hạn gói được ghi, giao dịch có chữ ký hợp lệ",
                    wallet.balance().balance() == 200 && after.hanGoi != null && !after.hanGoi.isEmpty()
                            && db.transactions("HV001").stream().allMatch(Database.Transaction::verified));
            expectError("Đang còn gói thì không đăng ký thêm gói khác", () -> wallet.payPackage(db.member("HV001"), p1), "còn hiệu lực");
            check("Bị từ chối trước khi trừ tiền: số dư vẫn 200", wallet.balance().balance() == 200);
            LocalDate today = LocalDate.now();
            MemberInfo x = new MemberInfo();
            x.goiTap = "Gói 1 tháng";
            x.hanGoi = "";
            boolean none = WalletService.canBuyPackage(x, today);
            java.time.format.DateTimeFormatter dmy = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
            x.hanGoi = today.plusDays(1).format(dmy);
            boolean tomorrow = WalletService.canBuyPackage(x, today);
            x.hanGoi = today.format(dmy);
            boolean last = WalletService.canBuyPackage(x, today);
            x.hanGoi = today.minusDays(1).format(dmy);
            check("Đăng ký được khi chưa có gói, đúng ngày cuối, hoặc đã hết hạn; còn 1 ngày thì chưa",
                    none && last && WalletService.canBuyPackage(x, today) && !tomorrow);
            mgr.eject();
            card.disconnect();

            VirtualCard t2 = db.createVirtualCard("Thẻ trắng 2");
            mgr.insert(t2);
            expectError("Khay đang có thẻ thì không cắm thêm thẻ khác", () -> mgr.insert(db.createVirtualCard("Thẻ trắng 3")), "Đầu đọc đang bận");
            card.connect(CardService.VIRTUAL_READER);
            MemberInfo m2 = new MemberInfo();
            m2.maHV = db.nextMemberId(); m2.hoTen = "Trần Thị Bình"; m2.ngaySinh = "02/03/2002"; m2.sdt = "0987111222";
            members.issueCard("5678", "87654321", m2, null);
            check("Phát hành thẻ thứ hai: mã tự sinh HV002", m2.maHV.equals("HV002"));
            mgr.eject();
            card.disconnect();

            System.out.println("== Quẹt lại thẻ cũ (dữ liệu thẻ ảo lưu bền trong CSDL)");
            mgr.insert(db.getVirtualCard(t1.id));
            card.connect(CardService.VIRTUAL_READER);
            check("Cắm lại thẻ 1: đăng nhập bằng PIN 1234 ra HV001, số dư vẫn 200",
                    members.login("1234").maHV.equals("HV001") && wallet.balance().balance() == 200);
            card.connect(CardService.VIRTUAL_READER);
            expectError("Sai PIN lần 1", () -> members.login("0000"), "");
            expectError("Sai PIN lần 2", () -> members.login("0000"), "");
            System.setProperty("gym.pinWaitMs", "1500");   // thay cho 1 phút, để chạy thử nhanh
            expectError("Sai PIN lần 3 thì thẻ tạm khóa", () -> members.login("0000"), "tạm khóa 1 phút");
            expectError("Đang tạm khóa: PIN đúng cũng phải chờ", () -> members.login("1234"), "Thử lại sau");
            Thread.sleep(1600);
            check("Hết giờ chờ: tự đăng nhập lại được, không cần Admin", members.login("1234").maHV.equals("HV001"));
            for (int i = 1; i <= 3; i++) {
                try {
                    members.login("0000");
                } catch (CardService.CardError ignored) {
                }
            }
            expectError("Lại sai 3 lần: phải chờ một lượt mới", () -> members.login("1234"), "Thử lại sau");
            Thread.sleep(1600);
            members.login("1234");
            System.setProperty("gym.pinWaitMs", "0");
            for (int i = 1; i <= 9; i++) {
                try {
                    members.login("0000");
                } catch (CardService.CardError ignored) {
                }
            }
            check("Sai 9 lần liên tiếp: thẻ ảo khóa cứng", card.getStatus().blocked());
            members.unblock("87654321", null);
            card.connect(CardService.VIRTUAL_READER);
            check("Admin mở khóa bằng PIN Admin, đăng nhập lại được", members.login("1234").maHV.equals("HV001"));

            members.resetPin("87654321", "2468", null);
            card.connect(CardService.VIRTUAL_READER);
            members.login("2468");
            check("Admin đặt lại PIN: thẻ đòi đổi PIN lần nữa", card.getStatus().mustChangePin());
            members.changePin("HV001", "2468", "1234");

            System.out.println("== Check-in / check-out bằng thẻ ảo");
            card.connect(CardService.VIRTUAL_READER);
            LocalDateTime t0 = LocalDateTime.now();
            check("Quẹt thẻ ảo: check-in", members.swipe(t0).checkIn());
            check("Quẹt lần nữa sau 30 phút: check-out", !members.swipe(t0.plusMinutes(30)).checkIn());
            db.reportLost("HV001");
            card.connect(CardService.VIRTUAL_READER);
            expectError("Thẻ đã báo mất bị từ chối khi đăng nhập", () -> members.login("1234"), "vô hiệu");
            mgr.eject();
            card.disconnect();

            System.out.println("== Hủy thẻ khi hội viên ngừng tập, đăng ký lại");
            mgr.insert(db.virtualCardByMember("HV002"));
            card.connect(CardService.VIRTUAL_READER);
            members.login("5678");
            members.changePin("HV002", "5678", "2222");
            wallet.topUp("HV002", 1000, "87654321", null);
            wallet.payPackage(db.member("HV002"), p1);
            check("HV002 đang trong phòng, còn gói 1 tháng, số dư 700", members.swipe(LocalDateTime.now()).checkIn()
                    && db.expected("HV002").balance() == 700);
            expectError("Hủy thẻ với PIN Admin sai bị từ chối", () -> members.cancel("HV002", "11112222"), "PIN Admin không đúng");
            check("PIN Admin sai thì thẻ vẫn hoạt động", Database.ACTIVE.equals(db.memberStatus("HV002")));
            int total = db.stats(today).members();
            long net = db.revenue(false).get(0).net(), sales = db.stats(today).totalRevenue();
            sql(f, "UPDATE transactions SET so_tien = 100, so_du_sau = 900 WHERE ma_hv = 'HV002' AND so_giao_dich = 2");
            expectError("CSDL bị sửa thành trừ 100 còn 900: không hoàn tiền", () -> members.cancel("HV002", "87654321"), "không khớp chữ ký");
            check("Bị chặn thì thẻ vẫn hoạt động, nhật ký có cảnh báo", Database.ACTIVE.equals(db.memberStatus("HV002"))
                    && db.logs(true).stream().anyMatch(l -> l.action().equals("Giao dịch trong CSDL bị sửa")));
            sql(f, "UPDATE transactions SET so_tien = 300, so_du_sau = 700 WHERE ma_hv = 'HV002' AND so_giao_dich = 2");
            check("Hủy thẻ: hoàn đúng số dư 700", members.cancel("HV002", "87654321") == 700);
            check("Sau khi hủy: trạng thái Đã hủy, hết gói, lượt tập đã đóng, vẫn giữ lịch sử giao dịch",
                    Database.CANCELLED.equals(db.memberStatus("HV002")) && Database.expiry(db.member("HV002").hanGoi) == null
                            && db.lastVisit("HV002").closed() && db.transactions("HV002").size() == 3);
            Database.Transaction rf = db.transactions("HV002").get(0);
            check("Hủy thẻ ghi giao dịch Hoàn tiền 700, số dư sau 0; thực thu tháng giảm đúng 700, doanh thu không đổi",
                    rf.type().equals(Database.REFUND) && rf.amount() == 700 && rf.balanceAfter() == 0 && rf.txCount() == 3
                            && db.revenue(false).get(0).net() == net - 700 && db.stats(today).totalRevenue() == sales);
            long held = 0;
            for (Database.Member hv : db.members("")) if (!Database.CANCELLED.equals(hv.status())) held += db.expected(hv.info().maHV).balance();
            check("Sổ khớp: thực thu − doanh thu = tổng số dư còn trong các thẻ (" + held + ")",
                    held == db.revenue(true).stream().mapToLong(r -> r.net() - r.sales()).sum());
            check("Hội viên đã hủy không tính vào tổng số hội viên", db.stats(today).members() == total - 1);
            expectError("Hủy lần nữa bị từ chối (không hoàn tiền hai lần)", () -> members.cancel("HV002", "87654321"), "đã hủy thẻ trước đó");
            card.connect(CardService.VIRTUAL_READER);
            expectError("Thẻ đã hủy không check-in được", () -> members.swipe(LocalDateTime.now()), "vô hiệu");
            card.connect(CardService.VIRTUAL_READER);
            expectError("Thẻ đã hủy không đăng nhập được dù đúng PIN", () -> members.login("2222"), "vô hiệu");
            mgr.eject();
            card.disconnect();
            mgr.insert(db.createVirtualCard("Thẻ trắng 5"));
            card.connect(CardService.VIRTUAL_READER);
            sql(f, "UPDATE transactions SET so_du_sau = 500 WHERE ma_hv = 'HV001' AND so_giao_dich = 2");
            expectError("Báo mất, CSDL bị sửa số dư 200 thành 500: không cấp lại thẻ",
                    () -> members.reissueCard("1111", "87654321", db.member("HV001"), null), "không khớp chữ ký");
            check("Bị chặn trước khi ghi lên thẻ: thẻ mới vẫn trắng", !card.isInitialized());
            sql(f, "UPDATE transactions SET so_du_sau = 200 WHERE ma_hv = 'HV001' AND so_giao_dich = 2");
            members.reissueCard("1111", "87654321", db.member("HV001"), null);
            check("CSDL đúng thì cấp lại được, thẻ mới có 200", card.getBalance().balance() == 200);
            card.connect(CardService.VIRTUAL_READER);
            check("Thẻ cấp lại đăng nhập được, số dư khớp CSDL",
                    members.login("1111").maHV.equals("HV001") && members.reconcile("HV001") == null);
            mgr.eject();
            card.disconnect();
            db.reportLost("HV001");
            check("Báo mất rồi mới hủy: hoàn số dư 200 theo CSDL, không cần thẻ", members.cancel("HV001", "87654321") == 200);
            mgr.insert(db.createVirtualCard("Thẻ trắng 4"));
            card.connect(CardService.VIRTUAL_READER);
            members.reissueCard("1111", "87654321", db.member("HV002"), null);
            check("Đăng ký lại bằng mã cũ: thẻ hoạt động, số dư bắt đầu từ 0 (tiền cũ đã hoàn), chưa có gói",
                    Database.ACTIVE.equals(db.memberStatus("HV002")) && wallet.balance().balance() == 0
                            && db.expected("HV002").balance() == 0 && Database.expiry(db.member("HV002").hanGoi) == null);
            mgr.eject();
            card.disconnect();
        }

        oldDatabase();
        oldRefunds();

        System.out.println("== Nạp tiền QR (sandbox cục bộ)");
        QrPaymentServer qr = QrPaymentServer.get();
        HttpClient http = HttpClient.newHttpClient();
        QrPaymentServer.Order o1 = qr.createOrder("HV002 – Trần Thị Bình", 100, "Nạp tiền");
        check("Đơn QR mới ở trạng thái chờ thanh toán", qr.status(o1.id) == QrPaymentServer.Status.PENDING);
        HttpResponse<String> page = http.send(HttpRequest.newBuilder(URI.create(qr.localUrl(o1.id))).build(),
                HttpResponse.BodyHandlers.ofString());
        check("Mở link QR: trang thanh toán hiện số tiền 100.000 VNĐ", page.statusCode() == 200 && page.body().contains("100.000"));
        http.send(HttpRequest.newBuilder(URI.create(qr.localUrl(o1.id) + "?action=pay")).build(), HttpResponse.BodyHandlers.ofString());
        check("Bấm Xác nhận thanh toán: đơn chuyển sang Đã thanh toán", qr.status(o1.id) == QrPaymentServer.Status.PAID);
        QrPaymentServer.Order o2 = qr.createOrder("HV002", 50, "Nạp tiền");
        http.send(HttpRequest.newBuilder(URI.create(qr.localUrl(o2.id) + "?action=cancel")).build(), HttpResponse.BodyHandlers.ofString());
        check("Bấm Hủy giao dịch: đơn chuyển sang Đã hủy", qr.status(o2.id) == QrPaymentServer.Status.CANCELLED);
        check("Mã đơn không tồn tại coi như đã hủy", qr.status("KHONGCO") == QrPaymentServer.Status.CANCELLED);

        System.out.println("== VNPay Sandbox: chữ ký HMAC-SHA512");
        VnPaySandbox vnp = new VnPaySandbox("TESTCODE", "SECRETKEY123");
        String url = vnp.buildPaymentUrl("ABC12345", 100, "Nap tien HV002", "http://127.0.0.1/vnpay-return");
        Map<String, String> params = parse(url.substring(url.indexOf('?') + 1));
        check("URL thanh toán có số tiền 10.000.000 (đơn vị VNPay = đồng × 100) và chữ ký",
                "10000000".equals(params.get("vnp_Amount")) && params.containsKey("vnp_SecureHash"));
        check("Chữ ký đúng thì xác thực được", vnp.verifyReturn(params));
        params.put("vnp_Amount", "99900000");
        check("Sửa số tiền thì chữ ký không còn khớp", !vnp.verifyReturn(params));

        System.out.printf("%nKẾT QUẢ: %d đạt, %d không đạt%n", pass, fail);
        System.exit(fail > 0 ? 1 : 0);
    }

    /** Bản cũ hủy thẻ chỉ ghi nhật ký: mở bằng bản mới thì có thêm dòng Hoàn tiền, mở lần nữa không ghi trùng. */
    static void oldRefunds() throws Exception {
        System.out.println("== Bổ sung giao dịch Hoàn tiền cho lần hủy thẻ ở bản cũ");
        File f = File.createTempFile("gym-refund", ".db");
        f.deleteOnExit();
        try (Database db = new Database(f.getPath())) {
            MemberInfo m = new MemberInfo();
            m.maHV = "HV001"; m.hoTen = "Hủy Bản Cũ"; m.ngaySinh = "01/01/2000"; m.sdt = "0912345678";
            java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("RSA");
            g.initialize(1024);
            db.addMember(m, g.generateKeyPair().getPublic(), db.nextCardId(LocalDate.now()));
            db.addTransaction("HV001", Database.TOPUP, 1000, 1000, 1, "Nạp", new byte[16], new byte[128], true);
            db.addTransaction("HV001", Database.PAY, 300, 700, 2, "Gói", new byte[16], new byte[128], true);
            db.log("HV001", "Hủy thẻ", "Hoàn số dư 700.000 VNĐ, dừng Gói 1 tháng (hạn 30/01/2027)", false);
            db.log("HV001", "Hủy thẻ", "Hoàn số dư 0 VNĐ", false);
        }
        for (int i = 1; i <= 2; i++) {
            try (Database db = new Database(f.getPath())) {
                List<Database.Transaction> t = db.transactions("HV001");
                check("Mở lần " + i + ": có đúng 1 dòng Hoàn tiền 700, thực thu còn 300",
                        t.stream().filter(x -> x.type().equals(Database.REFUND)).count() == 1 && t.size() == 3
                                && t.stream().anyMatch(x -> x.type().equals(Database.REFUND) && x.amount() == 700 && x.txCount() == 3)
                                && db.revenue(false).get(0).net() == 300 && db.expected("HV001").balance() == 0);
            }
        }
    }

    /** CSDL từ bản cũ còn PIN dạng rõ: mở bằng bản mới thì PIN được băm, hai cột cũ biến mất, thẻ vẫn dùng được. */
    static void oldDatabase() throws Exception {
        System.out.println("== Nâng cấp CSDL bản cũ (PIN thẻ ảo từng lưu dạng rõ)");
        File f = File.createTempFile("gym-old", ".db");
        f.deleteOnExit();
        String url = "jdbc:sqlite:" + f.getPath();
        try (Database db = new Database(f.getPath())) {
            for (String label : new String[]{"PIN riêng", "PIN mặc định", "Thẻ trắng"}) db.createVirtualCard(label);
        }
        try (Connection c = DriverManager.getConnection(url); Statement st = c.createStatement()) {
            st.execute("ALTER TABLE virtual_cards DROP COLUMN user_pin_hash");
            st.execute("ALTER TABLE virtual_cards DROP COLUMN admin_pin_hash");
            st.execute("ALTER TABLE virtual_cards DROP COLUMN must_change");
            st.execute("ALTER TABLE virtual_cards DROP COLUMN ma_the");
            st.execute("ALTER TABLE virtual_cards ADD COLUMN user_pin VARCHAR(16)");
            st.execute("ALTER TABLE virtual_cards ADD COLUMN admin_pin VARCHAR(16)");
            st.execute("UPDATE virtual_cards SET state = 1, user_pin = '73951846', admin_pin = '87654321' WHERE label = 'PIN riêng'");
            st.execute("UPDATE virtual_cards SET state = 1, user_pin = '1111', admin_pin = '87654321' WHERE label = 'PIN mặc định'");
        }
        try (Database db = new Database(f.getPath())) {
            VirtualCardManager mgr = new VirtualCardManager(db);
            CardService card = new CardService();
            card.setVirtualCards(mgr);
            Map<String, VirtualCard> cards = new HashMap<>();
            for (VirtualCard vc : db.listVirtualCards()) cards.put(vc.label, vc);

            mgr.insert(cards.get("PIN riêng"));
            card.connect(CardService.VIRTUAL_READER);
            card.verifyPin("73951846");
            card.unblock("87654321");
            check("PIN hội viên và PIN Admin cũ vẫn dùng được, thẻ đã có PIN riêng không bị đòi đổi", !card.getStatus().mustChangePin());
            check("Thẻ từ bản cũ chưa có mã thẻ: trả về rỗng", card.getCardId().isEmpty());
            card.disconnect();
            mgr.eject();

            mgr.insert(cards.get("PIN mặc định"));
            card.connect(CardService.VIRTUAL_READER);
            card.verifyPin("1111");
            check("Thẻ đang dùng PIN mặc định 1111 thì bị đòi đổi PIN", card.getStatus().mustChangePin());
            card.disconnect();
            mgr.eject();
        }
        try (Connection c = DriverManager.getConnection(url)) {
            boolean left = false;
            try (ResultSet rs = c.getMetaData().getColumns(null, null, "virtual_cards", null)) {
                while (rs.next()) left |= rs.getString("COLUMN_NAME").matches("user_pin|admin_pin");
            }
            check("CSDL không còn cột PIN dạng rõ", !left);
        }
        check("Trong file CSDL không còn sót PIN cũ", !Files.readString(f.toPath(), StandardCharsets.ISO_8859_1).contains("73951846"));
    }

    /** Sửa thẳng CSDL, giả lập người có quyền ghi vào CSDL. */
    static void sql(File f, String q) throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + f.getPath()); Statement st = c.createStatement()) {
            if (st.executeUpdate(q) != 1) throw new IllegalStateException("Không sửa đúng 1 dòng: " + q);
        }
    }

    static Map<String, String> parse(String query) {
        Map<String, String> m = new HashMap<>();
        for (String kv : query.split("&")) {
            int i = kv.indexOf('=');
            m.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }
}
