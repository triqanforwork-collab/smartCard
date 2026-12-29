package gym.desktop.screens;

import gym.desktop.CardService;
import gym.desktop.Database;
import gym.desktop.MainFrame;
import gym.desktop.VirtualCard;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.sql.SQLException;
import java.util.List;

/**
 * Khay thẻ đã lưu bên cạnh màn hình chính: tự động hiển thị các thẻ đã được khởi tạo qua JCIDE
 * và lưu trong CSDL. Cho phép Cắm / Rút thẻ theo quy tắc 1 khe đọc (Cách 1) và Xóa thẻ.
 * Khi đang chọn đầu đọc JCIDE thì khay chỉ hiện thẻ đang chạy trong JCIDE.
 */
public class CardDockPanel extends JPanel {
    private final MainFrame app;
    private final JLabel lblTitle = new JLabel();
    private final JLabel lblHint = new JLabel();
    private final JLabel lblSlot = new JLabel();
    private final JButton btnEjectTop = new JButton("Rút thẻ");
    private final JPanel listPanel = new JPanel();

    /** Thẻ trong đầu đọc JCIDE: tên, dòng phụ, dùng được hay không. */
    private record ReaderCard(String label, String sub, boolean ok) {
    }

    private static final Color GREEN = new Color(0, 110, 40), RED = new Color(190, 0, 0);
    /** Kết nối riêng để xem thẻ JCIDE là của ai, không đụng tới phiên đăng nhập của app.card. */
    private final CardService probe = new CardService();
    private ReaderCard readerCard;

    public CardDockPanel(MainFrame app) {
        this.app = app;
        setPreferredSize(new Dimension(310, 600));
        setLayout(new BorderLayout(0, 8));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, new Color(215, 220, 226)),
                new EmptyBorder(12, 12, 12, 12)));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        lblTitle.setFont(lblTitle.getFont().deriveFont(Font.BOLD, 16f));
        lblTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(lblTitle);

        lblHint.setForeground(new Color(0x666666));
        lblHint.setFont(lblHint.getFont().deriveFont(11.5f));
        lblHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(Box.createVerticalStrut(2));
        top.add(lblHint);
        top.add(Box.createVerticalStrut(8));

        JPanel slotBox = new JPanel(new BorderLayout(6, 0));
        slotBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        slotBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(200, 206, 214)),
                new EmptyBorder(6, 8, 6, 8)));
        lblSlot.setFont(lblSlot.getFont().deriveFont(Font.BOLD, 12f));
        btnEjectTop.addActionListener(e -> ejectCard());
        slotBox.add(lblSlot, BorderLayout.CENTER);
        slotBox.add(btnEjectTop, BorderLayout.EAST);
        top.add(slotBox);

        add(top, BorderLayout.NORTH);

        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        JScrollPane scroll = new JScrollPane(listPanel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        app.virtualCards.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        refresh();
    }

    public void refresh() {
        boolean multi = CardService.VIRTUAL_READER.equals(app.activeReader);
        lblTitle.setText(multi ? "Thẻ đã lưu (Đa thẻ)" : "Thẻ trong JCIDE");
        lblHint.setText(multi ? "Tạo thẻ mới bằng JCIDE sẽ tự động lưu tại đây." : "Chọn đầu đọc đa thẻ để xem các thẻ đã lưu.");
        btnEjectTop.setVisible(multi);
        if (multi) {
            showSavedCards();
        } else {
            showReaderCard();
        }
        listPanel.revalidate();
        listPanel.repaint();
    }

    /** Đầu đọc JCIDE: chỉ hiện thẻ đang chạy trong đó. */
    private void showReaderCard() {
        try {
            if (app.card.isConnected()) {
                // Đang dùng thẻ: SELECT lại sẽ làm thẻ quên PIN, nên chỉ lấy từ hội viên đang đăng nhập (nếu có)
                if (app.member != null) readerCard = memberCard(app.member.maHV, false);
            } else if (!MainFrame.CHECKIN.equals(app.currentScreen())) {   // quầy check-in đang tự dùng đầu đọc
                readerCard = probeReader();
            }
        } catch (SQLException e) {
            readerCard = new ReaderCard("Lỗi đọc CSDL", e.getMessage(), false);
        }
        listPanel.removeAll();
        if (readerCard == null) {
            lblSlot.setText("<html><font color='#666666'>Không đọc được thẻ</font></html>");
            JLabel empty = new JLabel("<html><i>Hãy bấm Run trong JCIDE rồi bấm Làm mới.</i></html>");
            empty.setForeground(Color.GRAY);
            empty.setBorder(new EmptyBorder(12, 4, 12, 4));
            listPanel.add(empty);
            return;
        }
        lblSlot.setText("<html><font color='#0b6623'>Đang chạy:</font> " + escape(readerCard.label()) + "</html>");
        listPanel.add(row(readerCard.label(), readerCard.sub(), readerCard.ok() ? GREEN : RED, true));
    }

    /** Xem thẻ trong đầu đọc là của ai (tra khóa công khai, không cần PIN); null nếu không đọc được thẻ. */
    private ReaderCard probeReader() throws SQLException {
        try {
            probe.connect(app.activeReader);
            CardService.Status st = probe.getStatus();
            if (!st.initialized()) return new ReaderCard("Thẻ trắng", "Chưa phát hành (cần Admin đăng nhập)", true);
            java.security.PublicKey key = probe.getPublicKey();
            String disabled = app.db.disabledCardOwner(key);
            if (disabled != null) return new ReaderCard(name(disabled), "Báo mất / đổi thẻ / đã hủy (bị vô hiệu)", false);
            String maHV = app.db.memberByKey(key);
            if (maHV == null) return new ReaderCard("Thẻ lạ", "Chưa đăng ký trong CSDL", false);
            return memberCard(maHV, st.blocked());
        } catch (javax.smartcardio.CardException | CardService.CardError e) {
            return null;
        } finally {
            probe.disconnect();
        }
    }

    private ReaderCard memberCard(String maHV, boolean blocked) throws SQLException {
        if (blocked) return new ReaderCard(name(maHV), "Bị khóa PIN (cần Admin mở khóa)", false);
        Database.Expected e = app.db.expected(maHV);
        return new ReaderCard(name(maHV), "Số dư: " + gym.desktop.Money.vnd(e.balance()) + " | GD: " + e.txCount(), true);
    }

    private String name(String maHV) throws SQLException {
        gym.desktop.MemberInfo m = app.db.member(maHV);
        return m == null ? maHV : maHV + " – " + m.hoTen;
    }

    private void showSavedCards() {
        VirtualCard inserted = app.virtualCards.inserted();
        if (inserted != null) {
            lblSlot.setText("<html><font color='#0b6623'>Đang cắm:</font> " + escape(inserted.label) + "</html>");
            btnEjectTop.setEnabled(true);
        } else {
            lblSlot.setText("<html><font color='#666666'>Đầu đọc trống</font></html>");
            btnEjectTop.setEnabled(false);
        }

        listPanel.removeAll();
        try {
            List<VirtualCard> cards = app.db.listVirtualCards();
            int count = 0;
            for (VirtualCard vc : cards) {
                if (!vc.isInitialized() || vc.maHV == null) continue;
                listPanel.add(cardRow(vc, inserted));
                listPanel.add(Box.createVerticalStrut(8));
                count++;
            }
            if (count == 0) {
                JLabel empty = new JLabel("<html><i>Chưa có thẻ nào được lưu.<br>"
                        + "Hãy kết nối JCIDE (JAVACOS Virtual Contact Reader 0) và khởi tạo thẻ mới.</i></html>");
                empty.setForeground(Color.GRAY);
                empty.setBorder(new EmptyBorder(12, 4, 12, 4));
                listPanel.add(empty);
            }
        } catch (SQLException e) {
            JLabel err = new JLabel("Lỗi đọc khay thẻ: " + e.getMessage());
            err.setForeground(Color.RED);
            listPanel.add(err);
        }
    }

    /** Khung một thẻ: tên và dòng phụ; thẻ đang cắm thì viền xanh. */
    private static JPanel row(String label, String subText, Color subColor, boolean active) {
        JPanel row = new JPanel(new BorderLayout(4, 6));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(active ? new Color(0, 128, 0) : new Color(210, 215, 222), active ? 2 : 1),
                new EmptyBorder(8, 10, 8, 10)));
        if (active) row.setBackground(new Color(242, 252, 244));

        JLabel name = new JLabel(label);
        name.setFont(name.getFont().deriveFont(Font.BOLD, 13f));
        JLabel sub = new JLabel(subText);
        sub.setFont(sub.getFont().deriveFont(11.5f));
        sub.setForeground(subColor);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.add(name);
        info.add(Box.createVerticalStrut(2));
        info.add(sub);
        row.add(info, BorderLayout.CENTER);
        return row;
    }

    private JPanel cardRow(VirtualCard vc, VirtualCard inserted) throws SQLException {
        boolean isThisInserted = inserted != null && inserted.id.equals(vc.id);
        boolean busy = inserted != null && !isThisInserted;
        String memberStatus = vc.maHV != null ? app.db.memberStatus(vc.maHV) : null;

        String subText;
        Color subColor;
        if (Database.LOST.equals(memberStatus)) {
            subText = "Đã báo mất (bị vô hiệu)";
            subColor = new Color(190, 0, 0);
        } else if (Database.BROKEN.equals(memberStatus)) {
            subText = "Thẻ hỏng (chờ cấp lại)";
            subColor = new Color(190, 0, 0);
        } else if (Database.CANCELLED.equals(memberStatus)) {
            subText = "Đã hủy thẻ (hội viên ngừng tập)";
            subColor = gym.desktop.Ui.GRAY;
        } else if (vc.isBlocked()) {
            subText = "Bị khóa PIN (cần Admin mở khóa)";
            subColor = new Color(190, 0, 0);
        } else {
            subText = "Số dư: " + gym.desktop.Money.vnd(vc.balance) + " | GD: " + vc.txCount;
            subColor = new Color(0, 110, 40);
        }
        JPanel row = row(vc.label, subText, subColor, isThisInserted);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);

        if (isThisInserted) {
            JButton btnOut = new JButton("Rút thẻ");
            btnOut.setForeground(new Color(180, 0, 0));
            btnOut.addActionListener(e -> ejectCard());
            actions.add(btnOut);
        } else {
            JButton btnIn = new JButton("Cắm thẻ");
            btnIn.setEnabled(!busy);
            if (busy) {
                btnIn.setToolTipText("Đầu đọc đang bận! Vui lòng rút thẻ hiện tại trước.");
            }
            btnIn.addActionListener(e -> insertCard(vc));
            actions.add(btnIn);

            JButton btnDel = new JButton("Xóa");
            btnDel.addActionListener(e -> deleteCard(vc));
            actions.add(btnDel);
        }
        row.add(actions, BorderLayout.SOUTH);
        return row;
    }

    private void insertCard(VirtualCard vc) {
        try {
            app.virtualCards.insert(vc);
            app.activeReader = CardService.VIRTUAL_READER;
            // Check-in tự quẹt; Quản trị: nhân viên cắm thẻ để Mở khóa / Đổi PIN, không chuyển sang màn Nhập PIN
            if (MainFrame.CHECKIN.equals(app.currentScreen()) || MainFrame.ADMIN_HOME.equals(app.currentScreen())) {
                return;
            }
            if (MainFrame.CONNECT.equals(app.currentScreen())) {
                app.go(MainFrame.CONNECT); // refresh ConnectForm status & reader selection
                return;
            }
            app.card.connect(CardService.VIRTUAL_READER);
            if (app.card.isInitialized()) {
                if (app.reissue != null) {
                    app.card.disconnect();
                    throw new IllegalStateException("Để cấp lại thẻ cho " + app.reissue.maHV + ", hãy cắm một thẻ trắng trên JCIDE.");
                }
                app.go(MainFrame.PIN);
            } else if (app.admin != null) {
                app.go(MainFrame.INIT);
            } else {
                app.card.disconnect();
                app.go(MainFrame.CONNECT);
            }
        } catch (Exception e) {
            app.error(e);
        }
    }

    private void ejectCard() {
        app.virtualCards.eject();
        if (!MainFrame.CHECKIN.equals(app.currentScreen())
                && !MainFrame.ADMIN_HOME.equals(app.currentScreen())
                && !MainFrame.ADMIN_LOGIN.equals(app.currentScreen())
                && !MainFrame.ADMIN_REGISTER.equals(app.currentScreen())
                && !MainFrame.PACKAGES.equals(app.currentScreen())
                && !MainFrame.LOGS.equals(app.currentScreen())
                && !MainFrame.ADMIN_PASSWORD.equals(app.currentScreen())
                && !MainFrame.ADMIN_PIN.equals(app.currentScreen())) {
            app.logout();
        } else {
            app.card.disconnect();
            app.member = null;
        }
    }

    private void deleteCard(VirtualCard vc) {
        int ok = JOptionPane.showConfirmDialog(app,
                "Xóa thẻ đã lưu \"" + vc.label + "\" khỏi khay thẻ?",
                "Xác nhận xóa", JOptionPane.YES_NO_OPTION);
        if (ok != JOptionPane.YES_OPTION) return;
        try {
            app.db.deleteVirtualCard(vc.id);
            refresh();
        } catch (SQLException e) {
            app.error(e);
        }
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
