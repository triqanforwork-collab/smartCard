package gym.desktop.screens;

import gym.desktop.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * Hộp thoại mở từ ô "Tổng doanh thu" ở màn Quản trị: doanh thu bán gói, tiền nạp, tiền hoàn theo tháng hoặc theo năm.
 * Bấm đúp một dòng thì xem các giao dịch của tháng (năm) đó ngay trong cửa sổ này.
 */
public class RevenueDialog extends JDialog {
    private static final String ALL_YEARS = "Tất cả các năm";

    private final MainFrame app;
    private final JComboBox<String> cboMode = new JComboBox<>(new String[]{"Theo tháng", "Theo năm"});
    private final JComboBox<String> cboYear = new JComboBox<>(new String[]{ALL_YEARS});
    private final JLabel lblTitle = new JLabel(" "), lblNote = new JLabel(" ");
    private final JButton btnBack = new JButton("Quay lại");
    private final JTable table = new JTable();
    /** Tháng ("12/2026") hoặc năm ("2026") đang xem giao dịch; null: đang xem bảng tổng hợp. */
    private String period;

    public RevenueDialog(MainFrame app) {
        super(app, "Doanh thu", true);
        this.app = app;
        try {
            for (Database.Revenue r : app.db.revenue(true)) cboYear.addItem(r.period());
        } catch (Exception e) {
            app.error(e);
        }
        cboMode.addActionListener(e -> load());
        cboYear.addActionListener(e -> load());
        btnBack.addActionListener(e -> {
            period = null;
            load();
        });

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        for (Component c : new Component[]{cboMode, cboYear, btnBack, lblTitle}) top.add(c);

        JButton btnClose = new JButton("Đóng");
        btnClose.addActionListener(e -> dispose());
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        bottom.add(lblNote, BorderLayout.CENTER);
        bottom.add(btnClose, BorderLayout.EAST);

        Ui.styleTable(table);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && row < table.getRowCount() - 1 && period == null) {   // dòng cuối là Tổng
                    period = String.valueOf(table.getValueAt(row, 0));
                    load();
                }
            }
        });
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        root.add(top, BorderLayout.NORTH);
        root.add(new JScrollPane(table), BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        load();
        setSize(860, 460);
        setLocationRelativeTo(app);
    }

    private void load() {
        boolean byYear = cboMode.getSelectedIndex() == 1;
        cboMode.setVisible(period == null);
        cboYear.setVisible(period == null && !byYear);
        btnBack.setVisible(period != null);
        try {
            if (period == null) summary(byYear);
            else details();
        } catch (Exception e) {
            app.error(e);
        }
    }

    private void summary(boolean byYear) throws Exception {
        DefaultTableModel m = model(byYear ? "Năm" : "Tháng", "Doanh thu bán gói (VNĐ)", "Số gói bán", "Tiền nạp (VNĐ)", "Tiền hoàn (VNĐ)", "Thực thu (VNĐ)");
        String year = (String) cboYear.getSelectedItem();
        long sales = 0, topUp = 0, refund = 0, held = 0;
        int count = 0;
        List<Database.Revenue> rows = app.db.revenue(byYear);
        for (Database.Revenue r : rows) {
            held += r.net() - r.sales();
            if (!byYear && !ALL_YEARS.equals(year) && !r.period().endsWith(year)) continue;
            m.addRow(row(r.period(), r));
            sales += r.sales();
            count += r.count();
            topUp += r.topUp();
            refund += r.refund();
        }
        m.addRow(row("Tổng", new Database.Revenue("", sales, count, topUp, refund)));
        show(m, 90, 190, 100, 140, 140, 140);
        lblTitle.setText("Bấm đúp vào một dòng để xem giao dịch");
        lblNote.setText("<html>Thực thu = tiền nạp − tiền hoàn khi hủy thẻ.<br>Tiền hội viên còn trong thẻ (tất cả các tháng): <b>" + Money.vnd(held) + "</b></html>");
    }

    private static Object[] row(String name, Database.Revenue r) {
        return new Object[]{name, Money.group(r.sales()), r.count(), signed("+", r.topUp()), signed("−", r.refund()),
                r.net() < 0 ? signed("−", -r.net()) : Money.group(r.net())};
    }

    private static String signed(String sign, long amount) {
        return amount == 0 ? "0" : sign + Money.group(amount);
    }

    private void details() throws Exception {
        DefaultTableModel m = model("Thời gian", "Mã HV", "Loại", "Số tiền (VNĐ)", "Nội dung");
        for (Database.Transaction t : app.db.transactions("")) {
            // Thời gian dạng dd/MM/yyyy HH:mm:ss; chuyển số dư sang thẻ mới không phải tiền thu hay chi
            if (!t.time().substring(0, 10).endsWith("/" + period) || t.type().equals(Database.TRANSFER)) continue;
            m.addRow(new Object[]{t.time(), t.maHV(), t.type(), HistoryForm.sign(t.type()) + Money.group(t.amount()), t.note()});
        }
        show(m, 150, 70, 100, 120, 300);
        lblTitle.setText((period.length() == 4 ? "Năm " : "Tháng ") + period + ": " + m.getRowCount() + " giao dịch");
        lblNote.setText("Doanh thu là các dòng Thanh toán (hội viên mua gói bằng tiền trong thẻ).");
    }

    private void show(DefaultTableModel m, int... widths) {
        table.setModel(m);
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
    }

    private static DefaultTableModel model(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }
}
