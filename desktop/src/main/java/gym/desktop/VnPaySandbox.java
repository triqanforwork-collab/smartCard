package gym.desktop;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Tích hợp cổng thanh toán VNPay Sandbox (API v2.1.0, chữ ký HMAC-SHA512).
 * Cấu hình đọc từ file vnpay.properties (tmnCode, hashSecret).
 */
public final class VnPaySandbox {
    public static final String PAY_URL = "https://sandbox.vnpaytest.vn/paymentv2/vpcpay.html";
    private static final Path CONFIG_PATH = Path.of("vnpay.properties");
    private static final DateTimeFormatter VNP_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final String tmnCode;
    private final String hashSecret;

    public VnPaySandbox(String tmnCode, String hashSecret) {
        this.tmnCode = tmnCode == null ? "" : tmnCode.trim();
        this.hashSecret = hashSecret == null ? "" : hashSecret.trim();
    }

    public boolean isConfigured() {
        return !tmnCode.isEmpty() && !hashSecret.isEmpty();
    }

    public String tmnCode() {
        return tmnCode;
    }

    public static VnPaySandbox load() {
        if (!Files.exists(CONFIG_PATH)) return new VnPaySandbox("", "");
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException ignored) {
        }
        return new VnPaySandbox(p.getProperty("tmnCode", ""), p.getProperty("hashSecret", ""));
    }

    public static void save(String tmnCode, String hashSecret) throws IOException {
        Properties p = new Properties();
        p.setProperty("tmnCode", tmnCode.trim());
        p.setProperty("hashSecret", hashSecret.trim());
        try (Writer w = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
            p.store(w, "VNPay Sandbox Credentials");
        }
    }

    /** Tạo URL thanh toán VNPay Sandbox (amount tính bằng nghìn đồng). */
    public String buildPaymentUrl(String orderId, long amountNghinDong, String orderInfo, String returnUrl) {
        ZonedDateTime now = ZonedDateTime.now(VN_ZONE);
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", String.valueOf(amountNghinDong * 1000L * 100L));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", orderId);
        params.put("vnp_OrderInfo", orderInfo);
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", returnUrl);
        params.put("vnp_IpAddr", "127.0.0.1");
        params.put("vnp_CreateDate", now.format(VNP_TIME));
        params.put("vnp_ExpireDate", now.plusMinutes(15).format(VNP_TIME));

        StringBuilder hashData = new StringBuilder();
        StringBuilder query = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> e : params.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            if (v == null || v.isEmpty()) continue;
            String encV = URLEncoder.encode(v, StandardCharsets.US_ASCII);
            String encK = URLEncoder.encode(k, StandardCharsets.US_ASCII);
            if (!first) {
                hashData.append('&');
                query.append('&');
            }
            first = false;
            hashData.append(k).append('=').append(encV);
            query.append(encK).append('=').append(encV);
        }
        String secureHash = hmacSha512(hashSecret, hashData.toString());
        return PAY_URL + "?" + query + "&vnp_SecureHash=" + secureHash;
    }

    /** Kiểm tra chữ ký HMAC-SHA512 của VNPay trả về ở ReturnUrl. */
    public boolean verifyReturn(Map<String, String> params) {
        String receivedHash = params.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isEmpty()) return false;

        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> e : params.entrySet()) {
            String k = e.getKey();
            if ("vnp_SecureHash".equals(k) || "vnp_SecureHashType".equals(k)) continue;
            if (e.getValue() != null && !e.getValue().isEmpty()) sorted.put(k, e.getValue());
        }

        StringBuilder hashData = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (!first) hashData.append('&');
            first = false;
            hashData.append(e.getKey()).append('=')
                    .append(URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII));
        }
        String expected = hmacSha512(hashSecret, hashData.toString());
        return expected.equalsIgnoreCase(receivedHash);
    }

    public static String hmacSha512(String key, String data) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA512");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            byte[] bytes = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xFF));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Lỗi tạo chữ ký HMAC-SHA512", e);
        }
    }
}
