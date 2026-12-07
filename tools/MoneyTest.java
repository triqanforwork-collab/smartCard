import gym.desktop.Money;

/**
 * Kiểm tra đổi đơn vị tiền: thẻ / CSDL lưu nghìn đồng, giao diện hiện và nhập theo VNĐ.
 * Chạy (trong gym-card, sau khi build):  java -cp "%CP%" tools/MoneyTest.java
 */
public class MoneyTest {
    static int fail;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "  [ĐẠT] " : "  [KHÔNG ĐẠT] ") + name);
        if (!ok) fail++;
    }

    static boolean rejects(String s) {
        try {
            Money.parseVnd(s);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    public static void main(String[] a) {
        check("700 nghìn → 700.000 VNĐ", Money.vnd(700).equals("700.000 VNĐ"));
        check("0 → 0 VNĐ", Money.vnd(0).equals("0 VNĐ"));
        check("2.800 nghìn → 2.800.000", Money.group(2800).equals("2.800.000"));
        check("Nhập 500000 → 500 nghìn", Money.parseVnd("500000") == 500);
        check("Nhập 500.000 → 500 nghìn", Money.parseVnd("500.000") == 500);
        check("Nhập 1,200,000 đ → 1200 nghìn", Money.parseVnd("1,200,000 đ") == 1200);
        check("Nhập 2.000.000 VNĐ → 2000 nghìn", Money.parseVnd("2.000.000 VNĐ") == 2000);
        check("Từ chối số lẻ dưới 1.000 (500.500)", rejects("500.500"));
        check("Từ chối 0, số âm, chữ", rejects("0") && rejects("-1000") && rejects("abc") && rejects(""));
        check("Từ chối quá 100.000.000", rejects("100.001.000"));
        check("Nhận đúng 100.000.000", Money.parseVnd("100.000.000") == 100_000);
        System.out.println(fail == 0 ? "Tất cả đạt" : fail + " phép thử không đạt");
        System.exit(fail == 0 ? 0 : 1);
    }
}
