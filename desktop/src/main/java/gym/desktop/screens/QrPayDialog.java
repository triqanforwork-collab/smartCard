package gym.desktop.screens;

import gym.desktop.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.util.List;

/**
 * Hộp thoại thanh toán QR Sandbox: hội viên nhập số tiền (và chọn gói tự động gia hạn nếu muốn),
 * quét mã QR bằng điện thoại cùng Wi-Fi, hệ thống tự động nạp tiền vào thẻ và cập nhật gói tập.
 */
public class QrPayDialog extends JDialog {
    private final MainFrame app;
    private final String adminPin;
    private final List<Database.GymPackage> packages;

    private final JTextField txtAmount = new JTextField(10);
    private final JComboBox<Object> cboPkg = new JComboBox<>();
    private final JButton btnGen = new JButton("Tạo mã QR");
    private final JLabel lblQr = new JLabel("Nhập số tiền và bấm Tạo mã QR", SwingConstants.CENTER);
    private final JLabel lblUrl = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblStatus = new JLabel(" ", SwingConstants.CENTER);
    private final JButton btnOpenBrowser = new JButton("Mở QR trên trình duyệt");
    private final JButton btnVnPay = new JButton("VNPay Sandbox (Thẻ NCB)");

    private QrPaymentServer server;
    private QrPaymentServer.Order currentOrder;
    private Database.GymPackage targetPkg;
    private Timer pollTimer;
    private boolean succeeded;

    public static boolean open(MainFrame app, Component parent, Database.GymPackage initialPkg) {
        try {
            String memberPin = app.askSecret("Nhập mã PIN hội viên của bạn để xác nhận:");
            if (memberPin == null) return false;
            if (!memberPin.matches("\\d{4,8}")) {
                throw new IllegalArgumentException("Mã PIN phải gồm 4–8 chữ số");
            }
            app.card.verifyPin(memberPin);

            String adminPin = resolveKioskAdminPin(app);
            if (adminPin == null) return false;

            QrPayDialog dlg = new QrPayDialog(app, SwingUtilities.getWindowAncestor(parent), adminPin, initialPkg);
            dlg.setVisible(true);
            return dlg.succeeded;
        } catch (Exception e) {
            app.error(e);
            if (!app.card.isConnected()) app.go(MainFrame.CONNECT);
            return false;
        }
    }

    /** Lấy PIN Admin ngầm cho Kiosk QR (ưu tiên từ thẻ ảo/phiên hiện tại, hội viên không phải nhập). */
    private static String resolveKioskAdminPin(MainFrame app) throws Exception {
        if (app.card.isVirtual() && app.virtualCards.hasCard()) {
            String p = app.virtualCards.inserted().adminPin;
            if (p != null && !p.isEmpty()) return p;
        }
        if (app.kioskAdminPin != null && !app.kioskAdminPin.isEmpty()) {
            return app.kioskAdminPin;
        }
        if (app.member != null) {
            VirtualCard vc = app.db.virtualCardByMember(app.member.maHV);
            if (vc != null && vc.adminPin != null && !vc.adminPin.isEmpty()) {
                return vc.adminPin;
            }
        }
        return app.ensureKioskAdminPin();
    }

    private QrPayDialog(MainFrame app, Window owner, String adminPin, Database.GymPackage initialPkg) throws Exception {
        super(owner, "Thanh toán QR Sandbox (Tự động)", ModalityType.APPLICATION_MODAL);
        this.app = app;
        this.adminPin = adminPin;
        this.packages = app.db.packages();

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(new EmptyBorder(16, 18, 16, 18));

        // Form nhập số tiền + chọn gói tự động
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;

        long curBal = app.wallet.balance().balance();
        g.gridx = 0; g.gridy = 0; form.add(new JLabel("Hội viên:"), g);
        g.gridx = 1; g.gridwidth = 2;
        JLabel lblMem = new JLabel(app.member.maHV + " – " + app.member.hoTen + " (Số dư: " + gym.desktop.Money.vnd(curBal) + ")");
        lblMem.setFont(lblMem.getFont().deriveFont(Font.BOLD));
        form.add(lblMem, g);

        g.gridwidth = 1;
        g.gridx = 0; g.gridy = 1; form.add(new JLabel("Số tiền nạp (VNĐ):"), g);
        g.gridx = 1; form.add(txtAmount, g);
        g.gridx = 2; form.add(btnGen, g);

        cboPkg.addItem("Không, chỉ nạp tiền vào ví");
        for (Database.GymPackage p : packages) cboPkg.addItem(p);
        cboPkg.addActionListener(e -> {
            Object sel = cboPkg.getSelectedItem();
            if (sel instanceof Database.GymPackage p && txtAmount.getText().isBlank()) {
                long need = Math.max(1, p.price() - curBal);
                txtAmount.setText(gym.desktop.Money.group(need));
            }
        });
        g.gridx = 0; g.gridy = 2; form.add(new JLabel("Tự cập nhật gói:"), g);
        g.gridx = 1; g.gridwidth = 2; g.fill = GridBagConstraints.HORIZONTAL;
        form.add(cboPkg, g);

        root.add(form, BorderLayout.NORTH);

        // Vùng hiển thị mã QR
        JPanel center = new JPanel(new BorderLayout(6, 6));
        lblQr.setPreferredSize(new Dimension(280, 280));
        lblQr.setBorder(BorderFactory.createLineBorder(new Color(210, 215, 222)));
        center.add(lblQr, BorderLayout.CENTER);

        JPanel infoBottom = new JPanel(new GridLayout(2, 1, 2, 2));
        lblUrl.setFont(lblUrl.getFont().deriveFont(11f));
        lblUrl.setForeground(Color.GRAY);
        lblStatus.setFont(lblStatus.getFont().deriveFont(Font.BOLD, 13f));
        infoBottom.add(lblUrl);
        infoBottom.add(lblStatus);
        center.add(infoBottom, BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        // Nút dưới cùng
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnOpenBrowser.setEnabled(false);
        btnOpenBrowser.addActionListener(e -> openInBrowser());
        btnVnPay.addActionListener(e -> openVnPaySandbox());
        JButton btnClose = new JButton("Đóng");
        btnClose.addActionListener(e -> dispose());
        bottom.add(btnVnPay);
        bottom.add(btnOpenBrowser);
        bottom.add(btnClose);
        root.add(bottom, BorderLayout.SOUTH);

        btnGen.addActionListener(e -> generateQr());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                stopPolling();
            }
        });
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(root);
        pack();
        setLocationRelativeTo(owner);

        if (initialPkg != null) {
            cboPkg.setSelectedItem(initialPkg);
            long need = Math.max(1, initialPkg.price() - curBal);
            txtAmount.setText(gym.desktop.Money.group(need));
            generateQr();
        }
    }

    private void generateQr() {
        try {
            long amount = Input.amount(txtAmount);
            Object sel = cboPkg.getSelectedItem();
            targetPkg = sel instanceof Database.GymPackage p ? p : null;

            server = QrPaymentServer.get();
            String desc = targetPkg == null
                    ? "Nạp tiền vào ví thẻ"
                    : "Nạp tiền & Gia hạn " + targetPkg.name();
            currentOrder = server.createOrder(app.member.maHV + " – " + app.member.hoTen, amount, desc);

            String qrUrl = server.qrUrl(currentOrder.id);
            lblQr.setText("");
            lblQr.setIcon(new ImageIcon(QrCode.render(qrUrl, 7)));
            lblUrl.setText("Quét bằng Camera/Zalo (chung Wi-Fi): " + qrUrl);
            lblStatus.setForeground(new Color(0, 90, 180));
            lblStatus.setText("Đang chờ xác nhận thanh toán...");
            btnOpenBrowser.setEnabled(true);
            pack();
            startPolling();
        } catch (Exception e) {
            app.error(e);
        }
    }

    private void startPolling() {
        stopPolling();
        pollTimer = new Timer(500, e -> checkOrderStatus());
        pollTimer.start();
    }

    private void stopPolling() {
        if (pollTimer != null) {
            pollTimer.stop();
            pollTimer = null;
        }
    }

    private void checkOrderStatus() {
        if (currentOrder == null || server == null) return;
        QrPaymentServer.Status st = server.status(currentOrder.id);
        if (st == QrPaymentServer.Status.CANCELLED) {
            stopPolling();
            lblStatus.setForeground(new Color(190, 0, 0));
            lblStatus.setText("Giao dịch đã bị hủy.");
            btnOpenBrowser.setEnabled(false);
            return;
        }
        if (st == QrPaymentServer.Status.PAID) {
            stopPolling();
            lblStatus.setForeground(new Color(0, 128, 0));
            lblStatus.setText("Đã nhận thanh toán! Đang cập nhật thẻ...");
            completePayment();
        }
    }

    private void completePayment() {
        try {
            CardService.TxResult r = app.wallet.topUp(app.member.maHV, currentOrder.amount, adminPin, app::askSecret);
            StringBuilder msg = new StringBuilder();
            msg.append("Thanh toán QR thành công!\n")
                    .append("• Đã nạp: ").append(gym.desktop.Money.vnd(currentOrder.amount)).append("\n")
                    .append("• Số dư hiện tại: ").append(gym.desktop.Money.vnd(r.balance()));

            if (targetPkg != null) {
                if (r.balance() >= targetPkg.price()) {
                    app.member = app.wallet.payPackage(app.member, targetPkg);
                    msg.append("\n• Đã tự động gia hạn: ").append(targetPkg.name())
                            .append("\n• Hạn gói mới: ").append(app.member.hanGoi)
                            .append("\n• Số dư còn lại: ").append(gym.desktop.Money.vnd(app.wallet.balance().balance()));
                } else {
                    msg.append("\n• Số dư (").append(gym.desktop.Money.vnd(r.balance())).append(") chưa đủ để mua ")
                            .append(targetPkg.name()).append(" (").append(gym.desktop.Money.vnd(targetPkg.price())).append(").");
                }
            }
            succeeded = true;
            JOptionPane.showMessageDialog(this, msg.toString(), "Thành công", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } catch (Exception e) {
            app.error(e);
        }
    }

    private void openInBrowser() {
        if (currentOrder == null || server == null) return;
        try {
            Desktop.getDesktop().browse(URI.create(server.localUrl(currentOrder.id)));
        } catch (Exception e) {
            app.error(e);
        }
    }

    private void openVnPaySandbox() {
        try {
            if (currentOrder == null) generateQr();
            if (currentOrder == null || server == null) return;

            VnPaySandbox vnp = VnPaySandbox.load();
            if (!vnp.isConfigured()) {
                JTextField fTmn = new JTextField(16);
                JTextField fSecret = new JTextField(28);
                Object[] form = {
                        "Chưa có cấu hình VNPay Sandbox (file vnpay.properties).\n"
                        + "Bạn có thể đăng ký miễn phí tại: https://sandbox.vnpayment.vn/devreg/\n"
                        + "hoặc nhập TmnCode và HashSecret của bạn vào đây:",
                        "vnp_TmnCode:", fTmn,
                        "vnp_HashSecret:", fSecret
                };
                if (JOptionPane.showConfirmDialog(this, form, "Cấu hình VNPay Sandbox",
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                    return;
                }
                String tmn = fTmn.getText().trim();
                String sec = fSecret.getText().trim();
                if (tmn.isEmpty() || sec.isEmpty()) {
                    throw new IllegalArgumentException("Cần nhập đủ vnp_TmnCode và vnp_HashSecret");
                }
                VnPaySandbox.save(tmn, sec);
                vnp = VnPaySandbox.load();
            }

            String url = vnp.buildPaymentUrl(
                    currentOrder.id,
                    currentOrder.amount,
                    "Nap tien hoi vien " + app.member.maHV,
                    server.vnPayReturnUrl());
            lblUrl.setText("Thẻ NCB test: 9704198526191432198 | NGUYEN VAN A | 07/15 | OTP: 123456");
            lblStatus.setForeground(new Color(0, 90, 180));
            lblStatus.setText("Đã mở VNPay Sandbox trên trình duyệt. Đang chờ kết quả...");
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            app.error(e);
        }
    }
}
