package gym.desktop;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.Map;

/** Giao diện dùng chung: theme toàn app, nút chính, bảng có màu trạng thái. */
public final class Ui {
    private Ui() {}

    public static final Color GREEN = new Color(0x1E8E3E), RED = new Color(0xD93025),
            ORANGE = new Color(0xE37400), GRAY = new Color(0x80868B);

    public static void setup() {
        FlatLaf.setGlobalExtraDefaults(Map.of("@accentColor", "#0E7C66"));
        FlatLightLaf.setup();
        UIManager.put("Button.arc", 10);
        UIManager.put("Component.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("Table.rowHeight", 28);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.intercellSpacing", new Dimension(0, 1));
        UIManager.put("Table.alternateRowColor", new Color(0xF4F7F6));
        UIManager.put("TableHeader.height", 30);
        UIManager.put("TableHeader.font", UIManager.getFont("defaultFont").deriveFont(Font.BOLD));
    }

    /** Nút hành động chính của màn: nền màu nhấn, chữ trắng (không in đậm để không làm hàng nút rộng thêm). */
    public static void primary(JButton... buttons) {
        for (JButton b : buttons) {
            b.putClientProperty(FlatClientProperties.STYLE,
                    "background:#0E7C66; foreground:#FFFFFF; borderColor:#0E7C66; focusedBorderColor:#0A5C4C;"
                            + "hoverBackground:#0B6B58; pressedBackground:#095445; hoverBorderColor:#0B6B58");
        }
    }

    /** Màu chữ theo trạng thái, căn phải cột tiền và cột số. Gắn một lần, giữ được khi setModel lại. */
    public static void styleTable(JTable t) {
        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object v, boolean sel, boolean focus, int row, int col) {
                super.getTableCellRendererComponent(table, v, sel, focus, row, col);
                String header = table.getColumnName(col);
                boolean right = v instanceof Number || header.contains("VNĐ") || header.contains("(ngày)");
                setHorizontalAlignment(right ? RIGHT : LEFT);
                Color c = statusColor(String.valueOf(v));
                if (!sel) setForeground(c != null ? c : table.getForeground());   // luôn đặt lại: renderer dùng chung cho mọi ô
                setFont(c != null ? getFont().deriveFont(Font.BOLD) : getFont());
                return this;
            }
        });
    }

    static Color statusColor(String s) {
        return switch (s) {
            case "Còn hạn", "Hoạt động", "Đang bán", "Đang trong phòng" -> GREEN;
            case "Hết hạn", "Đã báo mất", "Đã hủy", "CẢNH BÁO" -> RED;
            case "Thẻ hỏng", "Quên check-out" -> ORANGE;
            case "Chưa có gói", "Ngừng bán" -> GRAY;
            // Số tiền có dấu: tiền vào xanh, tiền ra đỏ
            default -> s.startsWith("Sắp hết") ? ORANGE : s.matches("\\+[\\d.]+") ? GREEN : s.matches("−[\\d.]+") ? RED : null;
        };
    }
}
