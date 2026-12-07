package gym.desktop.screens;

import javax.swing.JPasswordField;
import javax.swing.JTextField;

/** Kiểm tra dữ liệu nhập trên các màn hình. Sai thì ném IllegalArgumentException, app.error(e) hiện câu báo lỗi. */
final class Input {
    private Input() {
    }

    /** PIN 4–8 chữ số; again khác null thì phải nhập lại khớp. */
    static String pin(JPasswordField field, JPasswordField again, String what) {
        String p = new String(field.getPassword());
        if (!p.matches("\\d{4,8}")) throw new IllegalArgumentException(what + " phải gồm 4–8 chữ số");
        if (again != null && !p.equals(new String(again.getPassword()))) {
            throw new IllegalArgumentException("Hai ô " + what + " không khớp nhau");
        }
        return p;
    }

    /** Số tiền nhập theo VNĐ, trả về nghìn đồng (đơn vị lưu trên thẻ / CSDL). Xem Money.parseVnd. */
    static long amount(JTextField field) {
        return gym.desktop.Money.parseVnd(field.getText());
    }
}
