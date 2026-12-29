package gym.desktop;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;

/**
 * Bảng lịch chọn ngày sinh, mở bằng nút lịch ở cuối ô nhập. Ô vẫn gõ tay được dd/mm/yyyy.
 * Dùng JDialog không viền thay vì JPopupMenu: ô chọn tháng/năm (JComboBox) bung ra sẽ làm JPopupMenu tự đóng.
 */
public final class DatePicker extends JDialog {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String[] WEEKDAYS = {"T2", "T3", "T4", "T5", "T6", "T7", "CN"};

    private final JTextField field;
    private final LocalDate selected;   // ngày đang có trong ô, null nếu trống hoặc sai
    private final JComboBox<String> cboMonth = new JComboBox<>();
    private final JComboBox<Integer> cboYear = new JComboBox<>();
    private final JPanel days = new JPanel(new GridLayout(0, 7, 2, 2));

    /** Gắn nút lịch vào cuối ô ngày sinh. */
    public static void attach(JTextField field) {
        JButton b = new JButton(new CalendarIcon());
        b.setToolTipText("Chọn ngày từ lịch");
        b.getAccessibleContext().setAccessibleName("Chọn ngày từ lịch");
        long[] closedAt = {0};
        b.addActionListener(e -> {
            // Bấm nút khi lịch đang mở: lịch vừa tự đóng vì mất focus, không mở lại ngay
            if (System.currentTimeMillis() - closedAt[0] < 250) return;
            DatePicker p = new DatePicker(field);
            p.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent w) {
                    closedAt[0] = System.currentTimeMillis();
                }
            });
            p.setVisible(true);
        });
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, b);
    }

    private DatePicker(JTextField field) {
        super(SwingUtilities.getWindowAncestor(field));
        this.field = field;
        selected = Database.expiry(field.getText().trim());
        LocalDate today = LocalDate.now();
        // Ô trống: mở ở 20 năm trước, gần tuổi hội viên hơn năm nay
        LocalDate open = selected != null && !selected.isAfter(today) ? selected : today.minusYears(20);

        for (int m = 1; m <= 12; m++) cboMonth.addItem("Tháng " + m);
        for (int y = today.getYear(); y >= Math.min(today.getYear() - 100, open.getYear()); y--) cboYear.addItem(y);
        cboMonth.setSelectedIndex(open.getMonthValue() - 1);
        cboYear.setSelectedItem(open.getYear());
        cboMonth.setMaximumRowCount(12);
        cboYear.setMaximumRowCount(12);
        cboMonth.addActionListener(e -> showDays());
        cboYear.addActionListener(e -> showDays());

        JPanel top = new JPanel(new GridLayout(1, 2, 8, 0));
        top.add(cboMonth);
        top.add(cboYear);
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xC4C4C4)), BorderFactory.createEmptyBorder(10, 10, 10, 10)));
        root.add(top, BorderLayout.NORTH);
        root.add(days, BorderLayout.CENTER);
        setContentPane(root);
        setUndecorated(true);
        showDays();
        pack();
        place();

        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {   // bấm ra ngoài thì đóng
                dispose();
            }
        });
    }

    /** Đặt ngay dưới ô nhập; thiếu chỗ phía dưới thì đặt lên trên. */
    private void place() {
        Point p = field.getLocationOnScreen();
        Rectangle screen = field.getGraphicsConfiguration().getBounds();
        int y = p.y + field.getHeight() + 2;
        if (y + getHeight() > screen.y + screen.height) y = p.y - getHeight() - 2;
        setLocation(Math.max(screen.x, Math.min(p.x, screen.x + screen.width - getWidth())), y);
    }

    private void showDays() {
        YearMonth month = YearMonth.of((Integer) cboYear.getSelectedItem(), cboMonth.getSelectedIndex() + 1);
        days.removeAll();
        for (String w : WEEKDAYS) {
            JLabel l = new JLabel(w, SwingConstants.CENTER);
            l.setForeground(Ui.GRAY);
            days.add(l);
        }
        int blanks = month.atDay(1).getDayOfWeek().getValue() - 1;   // tuần bắt đầu từ thứ Hai
        for (int i = 0; i < 42; i++) {                               // luôn đủ 6 tuần để bảng không đổi cỡ
            int d = i - blanks + 1;
            days.add(d < 1 || d > month.lengthOfMonth() ? new JLabel() : dayButton(month.atDay(d)));
        }
        days.revalidate();
        days.repaint();
    }

    private JButton dayButton(LocalDate d) {
        JButton b = new JButton(String.valueOf(d.getDayOfMonth()));
        b.setPreferredSize(new Dimension(34, 28));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setEnabled(d.isBefore(LocalDate.now()));   // khớp MemberInfo.validate: ngày sinh phải trước hôm nay
        if (d.equals(selected)) Ui.primary(b);
        else b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        b.addActionListener(e -> {
            field.setText(d.format(FORMAT));
            dispose();
            field.requestFocusInWindow();
        });
        return b;
    }

    private static final class CalendarIcon implements Icon {
        @Override
        public int getIconWidth() { return 16; }

        @Override
        public int getIconHeight() { return 16; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            g2.setColor(new Color(0x5F6368));
            g2.drawRoundRect(2, 3, 11, 11, 2, 2);
            g2.fillRect(2, 5, 12, 2);
            g2.fillRect(4, 1, 2, 3);
            g2.fillRect(10, 1, 2, 3);
            for (int i = 0; i < 6; i++) g2.fillRect(4 + i % 3 * 3, 9 + i / 3 * 3, 2, 1);
            g2.dispose();
        }
    }
}
