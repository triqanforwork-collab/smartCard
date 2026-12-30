package gym.desktop.screens;

import gym.desktop.*;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Hộp thoại mở từ hai ô số liệu ở màn Quản trị: lịch sử ra vào theo ngày, hoặc danh sách người đang trong phòng. */
public class VisitsDialog extends JDialog {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy"), HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final MainFrame app;
    private final boolean insideOnly;
    private final JTextField txtDay = new JTextField(LocalDate.now().format(DAY), 11);
    private final JLabel lblCount = new JLabel(" ");
    private final JTable table = new JTable();

    public VisitsDialog(MainFrame app, boolean insideOnly) {
        super(app, insideOnly ? "Đang trong phòng" : "Lịch sử ra vào", true);
        this.app = app;
        this.insideOnly = insideOnly;

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        if (!insideOnly) {
            top.add(new JLabel("Ngày"));
            top.add(txtDay);
            DatePicker.attach(txtDay);
            txtDay.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { load(); }
                @Override public void removeUpdate(DocumentEvent e) { load(); }
                @Override public void changedUpdate(DocumentEvent e) { }
            });
        }
        top.add(lblCount);

        JButton btnClose = new JButton("Đóng");
        btnClose.addActionListener(e -> dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        bottom.add(btnClose);

        Ui.styleTable(table);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        root.add(top, BorderLayout.NORTH);
        root.add(new JScrollPane(table), BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        load();
        setSize(820, 440);
        setLocationRelativeTo(app);
    }

    private void load() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"Mã HV", "Họ tên", "SĐT", "Gói tập", "Giờ vào", "Giờ ra", "Đã tập", "Trạng thái"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        LocalDateTime now = LocalDateTime.now();
        LocalDate day = insideOnly ? now.toLocalDate() : Database.expiry(txtDay.getText().trim());
        if (day == null) {
            lblCount.setText("Nhập ngày dạng dd/mm/yyyy");
        } else {
            try {
                List<Database.VisitRow> rows = app.db.visits(day, now, MemberService.MAX_STAY_HOURS);
                long inside = rows.stream().filter(Database.VisitRow::inside).count();
                lblCount.setText(insideOnly ? inside + " người đang trong phòng" : rows.size() + " lượt check-in, " + inside + " người đang trong phòng");
                for (Database.VisitRow r : rows) {
                    if (insideOnly && !r.inside()) continue;
                    Database.Visit v = r.visit();
                    LocalDateTime end = r.inside() ? now : v.out();
                    m.addRow(new Object[]{r.maHV(), r.hoTen(), r.sdt(), r.goiTap(), v.in().format(HOUR),
                            v.out() == null ? "" : v.out().format(HOUR), end == null ? "" : stayed(Duration.between(v.in(), end)),
                            r.inside() ? "Đang trong phòng" : v.out() != null ? "Đã ra" : "Quên check-out"});
                }
            } catch (Exception e) {
                app.error(e);
            }
        }
        table.setModel(m);
        int[] widths = {55, 150, 95, 90, 65, 65, 110, 130};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
    }

    /** "1 giờ 25 phút", dùng chung với màn Check-in. */
    static String stayed(Duration d) {
        long min = d.toMinutes();
        return (min >= 60 ? min / 60 + " giờ " : "") + min % 60 + " phút";
    }
}
