package gym.desktop;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.NumberFormat;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Web Server tích hợp (Local QR Payment Sandbox) chạy ngay trong phần mềm Desktop.
 * Sinh trang thanh toán di động khi hội viên quét QR bằng điện thoại (hoặc mở trên trình duyệt).
 */
public final class QrPaymentServer {
    public enum Status { PENDING, PAID, CANCELLED }

    public static final class Order {
        public final String id;
        public final String member;
        public final long amount; // nghìn đồng
        public final String description;
        public volatile Status status = Status.PENDING;

        Order(String id, String member, long amount, String description) {
            this.id = id;
            this.member = member;
            this.amount = amount;
            this.description = description;
        }
    }

    private static final QrPaymentServer INSTANCE = new QrPaymentServer();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private HttpServer server;
    private int port;
    private final Map<String, Order> orders = new ConcurrentHashMap<>();

    private QrPaymentServer() {}

    public static QrPaymentServer get() throws IOException {
        INSTANCE.ensureStarted();
        return INSTANCE;
    }

    private synchronized void ensureStarted() throws IOException {
        if (server != null) return;
        try {
            server = HttpServer.create(new InetSocketAddress(8888), 0);
        } catch (IOException busy) {
            server = HttpServer.create(new InetSocketAddress(0), 0);
        }
        port = server.getAddress().getPort();
        server.createContext("/p/", this::handlePay);
        server.createContext("/vnpay-return", this::handleVnPayReturn);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public String vnPayReturnUrl() {
        return "http://127.0.0.1:" + port + "/vnpay-return";
    }

    public Order createOrder(String member, long amount, String description) {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) sb.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        Order o = new Order(sb.toString(), member, amount, description);
        orders.put(o.id, o);
        return o;
    }

    public Status status(String id) {
        Order o = orders.get(id);
        return o == null ? Status.CANCELLED : o.status;
    }

    public String qrUrl(String orderId) {
        return "http://" + detectLanIp() + ":" + port + "/p/" + orderId;
    }

    public String localUrl(String orderId) {
        return "http://127.0.0.1:" + port + "/p/" + orderId;
    }

    private void handlePay(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String id = path.startsWith("/p/") ? path.substring(3) : "";
        if (id.contains("/")) id = id.substring(0, id.indexOf('/'));
        Order o = orders.get(id);
        if (o == null) {
            sendHtml(ex, 404, page("Không tìm thấy giao dịch",
                    "<p style='color:#c00'>Mã giao dịch không tồn tại hoặc đã hết hạn.</p>"));
            return;
        }
        String query = ex.getRequestURI().getQuery();
        if (query != null && query.contains("action=pay") && o.status == Status.PENDING) {
            o.status = Status.PAID;
        } else if (query != null && query.contains("action=cancel") && o.status == Status.PENDING) {
            o.status = Status.CANCELLED;
        }

        String vnd = NumberFormat.getInstance(new Locale("vi", "VN")).format(o.amount * 1000L) + " VNĐ";
        if (o.status == Status.PAID) {
            sendHtml(ex, 200, page("Thanh toán thành công",
                    "<div class='badge ok'>✓ THANH TOÁN THÀNH CÔNG</div>"
                    + "<div class='amt'>" + vnd + "</div>"
                    + "<p>Hội viên: <b>" + esc(o.member) + "</b><br>"
                    + "Nội dung: " + esc(o.description) + "</p>"
                    + "<p class='hint'>Máy quầy phòng gym đã nhận tín hiệu và đang tự động cập nhật thẻ. Bạn có thể đóng trang này.</p>"));
            return;
        }
        if (o.status == Status.CANCELLED) {
            sendHtml(ex, 200, page("Giao dịch đã hủy",
                    "<div class='badge err'>✕ ĐÃ HỦY GIAO DỊCH</div>"
                    + "<p>Giao dịch " + esc(o.id) + " đã bị hủy.</p>"));
            return;
        }

        String body = "<div class='badge wait'>CỔNG THANH TOÁN QR SANDBOX</div>"
                + "<div class='amt'>" + vnd + "</div>"
                + "<div class='info'>"
                + "<div><span>Mã giao dịch</span><b>" + esc(o.id) + "</b></div>"
                + "<div><span>Hội viên</span><b>" + esc(o.member) + "</b></div>"
                + "<div><span>Nội dung</span><b>" + esc(o.description) + "</b></div>"
                + "</div>"
                + "<a class='btn pay' href='/p/" + esc(o.id) + "?action=pay'>Xác nhận thanh toán</a>"
                + "<a class='btn cancel' href='/p/" + esc(o.id) + "?action=cancel'>Hủy giao dịch</a>";
        sendHtml(ex, 200, page("Thanh toán Gym SmartCard", body));
    }

    private void handleVnPayReturn(HttpExchange ex) throws IOException {
        Map<String, String> params = parseQuery(ex.getRequestURI().getRawQuery());
        String txnRef = params.getOrDefault("vnp_TxnRef", "");
        String respCode = params.getOrDefault("vnp_ResponseCode", "");
        String txStatus = params.getOrDefault("vnp_TransactionStatus", "");

        VnPaySandbox vnp = VnPaySandbox.load();
        boolean validSig = vnp.verifyReturn(params);
        Order o = orders.get(txnRef);

        if (!validSig || o == null) {
            sendHtml(ex, 400, page("Lỗi xác thực VNPay",
                    "<div class='badge err'>✕ CHỮ KÝ KHÔNG HỢP LỆ</div>"
                    + "<p>Không xác thực được chữ ký HMAC-SHA512 từ VNPay hoặc không tìm thấy đơn hàng.</p>"));
            return;
        }
        if ("00".equals(respCode) && "00".equals(txStatus)) {
            o.status = Status.PAID;
            String vnd = NumberFormat.getInstance(new Locale("vi", "VN")).format(o.amount * 1000L) + " VNĐ";
            sendHtml(ex, 200, page("VNPay Sandbox thành công",
                    "<div class='badge ok'>✓ VNPAY SANDBOX THÀNH CÔNG</div>"
                    + "<div class='amt'>" + vnd + "</div>"
                    + "<p>Hội viên: <b>" + esc(o.member) + "</b><br>"
                    + "Mã GD VNPay: <b>" + esc(params.getOrDefault("vnp_TransactionNo", txnRef)) + "</b></p>"
                    + "<p class='hint'>Phần mềm phòng gym đã nhận xác nhận từ VNPay và đang tự động nạp thẻ + gia hạn gói. Bạn có thể đóng tab này.</p>"));
            return;
        }
        o.status = Status.CANCELLED;
        sendHtml(ex, 200, page("VNPay Sandbox thất bại",
                "<div class='badge err'>✕ THANH TOÁN KHÔNG THÀNH CÔNG</div>"
                + "<p>Mã phản hồi VNPay: <b>" + esc(respCode) + "</b> (Giao dịch đã bị hủy hoặc lỗi thẻ test).</p>"));
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static void sendHtml(HttpExchange ex, int code, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String page(String title, String content) {
        return "<!DOCTYPE html><html lang='vi'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>" + esc(title) + "</title>"
                + "<style>"
                + "body{font-family:-apple-system,Segoe UI,Roboto,sans-serif;background:#f2f5f9;margin:0;padding:20px;display:flex;justify-content:center;}"
                + ".card{background:#fff;border-radius:16px;box-shadow:0 6px 24px rgba(0,0,0,.08);max-width:400px;width:100%;padding:24px;text-align:center;}"
                + "h2{margin:0 0 12px;color:#1e293b;font-size:18px;}"
                + ".badge{display:inline-block;padding:6px 12px;border-radius:999px;font-size:12px;font-weight:700;margin-bottom:14px;}"
                + ".wait{background:#e0f2fe;color:#0369a1;} .ok{background:#dcfce7;color:#15803d;} .err{background:#fee2e2;color:#b91c1c;}"
                + ".amt{font-size:30px;font-weight:800;color:#0f172a;margin:8px 0 18px;}"
                + ".info{background:#f8fafc;border-radius:12px;padding:12px 14px;text-align:left;margin-bottom:20px;font-size:14px;}"
                + ".info div{display:flex;justify-content:space-between;padding:6px 0;border-bottom:1px solid #e2e8f0;gap:12px;}"
                + ".info div:last-child{border-bottom:none;} .info span{color:#64748b;} .info b{color:#0f172a;text-align:right;}"
                + ".btn{display:block;text-decoration:none;padding:14px;border-radius:12px;font-weight:700;font-size:15px;margin-top:10px;}"
                + ".pay{background:#16a34a;color:#fff;} .cancel{background:#e2e8f0;color:#475569;}"
                + ".hint{font-size:13px;color:#64748b;line-height:1.5;}"
                + "</style></head><body><div class='card'><h2>GYM SMARTCARD PAY</h2>" + content + "</div></body></html>";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Tìm IP mạng LAN (Wi-Fi / Ethernet) để điện thoại cùng mạng quét QR truy cập được. */
    public static String detectLanIp() {
        try {
            String fallback = null;
            Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
            while (nics.hasMoreElements()) {
                NetworkInterface nic = nics.nextElement();
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) continue;
                String name = nic.getDisplayName().toLowerCase();
                if (name.contains("virtual") || name.contains("vmware") || name.contains("vbox")
                        || name.contains("wsl") || name.contains("hyper-v") || name.contains("docker")) continue;
                Enumeration<InetAddress> addrs = nic.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip.startsWith("192.168.")) return ip;
                        if (fallback == null) fallback = ip;
                    }
                }
            }
            if (fallback != null) return fallback;
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }
}
