package gym.desktop;

/**
 * Tiền hiển thị và nhập theo VNĐ. Thẻ, CSDL và VNPay vẫn lưu theo nghìn đồng (700 = 700.000 VNĐ),
 * nên chỉ đổi đơn vị ở giao diện: hiện ra thì nhân 1.000, nhập vào thì chia 1.000.
 */
public final class Money {
    private Money() {
    }

    /** Số tiền lưu theo nghìn đồng → "700.000 VNĐ". */
    public static String vnd(long thousands) {
        return group(thousands) + " VNĐ";
    }

    /** Số tiền lưu theo nghìn đồng → "700.000" (để điền sẵn vào ô nhập, hoặc cột bảng đã ghi VNĐ ở tiêu đề). */
    public static String group(long thousands) {
        return String.format(java.util.Locale.ROOT, "%,d", thousands * 1000).replace(',', '.');
    }

    /** Số tiền nhập theo VNĐ ("500000", "500.000", "500,000 đ") → nghìn đồng. Bội của 1.000, từ 1.000 đến 100.000.000. */
    public static long parseVnd(String text) {
        String s = text.trim().replaceAll("(?iu)\\s*(vnđ|vnd|đồng|đ)$", "").replaceAll("[.,\\s]", "");
        long v = s.matches("\\d{1,9}") ? Long.parseLong(s) : -1;
        if (v < 1000 || v > 100_000_000) {
            throw new IllegalArgumentException("Số tiền phải từ 1.000 đến 100.000.000 VNĐ");
        }
        if (v % 1000 != 0) {
            throw new IllegalArgumentException("Số tiền phải là bội của 1.000 VNĐ (ví dụ 50.000)");
        }
        return v / 1000;
    }
}
