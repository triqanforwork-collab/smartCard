package gym.desktop;

import gym.desktop.screens.*;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.SQLException;

/** Cửa sổ chính: chứa các màn hình, chuyển màn hình bằng go(tên). */
public class MainFrame extends JFrame {
    public static final String CONNECT = "Kết nối thẻ", PIN = "Nhập mã PIN", INIT = "Khởi tạo thẻ",
            INFO = "Thông tin hội viên", EDIT_INFO = "Đổi thông tin", CHANGE_PIN = "Đổi mã PIN",
            TOPUP = "Nạp tiền", PAY = "Đăng ký gói tập", HISTORY = "Lịch sử giao dịch",
            ADMIN_LOGIN = "Đăng nhập Admin", ADMIN_REGISTER = "Đăng ký Admin", ADMIN_HOME = "Quản trị", CHECKIN = "Check-in",
            LOGS = "Nhật ký hoạt động", PACKAGES = "Quản lý gói tập", ADMIN_PASSWORD = "Đổi mật khẩu Admin",
            ADMIN_PIN = "Đổi PIN Admin";

    /** Các màn chỉ dành cho Admin: tự đăng xuất Admin thì rời khỏi các màn này. */
    static final java.util.Set<String> ADMIN_SCREENS = java.util.Set.of(INIT, TOPUP, ADMIN_HOME,
            LOGS, PACKAGES, ADMIN_PASSWORD, HISTORY, ADMIN_PIN);
    /** Không thao tác chuột / bàn phím quá số phút này thì tự đăng xuất Admin. */
    public static final int ADMIN_IDLE_MINUTES = 5;
    /** Thời gian chờ tính bằng ms; chạy với -Dgym.adminIdleMs=20000 để thử nhanh. */
    static final long ADMIN_IDLE_MS = Long.getLong("gym.adminIdleMs", ADMIN_IDLE_MINUTES * 60_000L);

    public final CardService card = new CardService();
    public final Database db;
    public final VirtualCardManager virtualCards;
    public final MemberService members;
    public final WalletService wallet;
    /** Hội viên của thẻ đang đăng nhập (null khi chưa đăng nhập). */
    public MemberInfo member;
    /** Tên Admin đang đăng nhập phần mềm (null khi chưa đăng nhập). Đổi bằng setAdmin(). */
    public String admin;
    /** Hội viên đang được cấp lại thẻ (chọn ở Danh sách hội viên); null khi phát hành thẻ mới bình thường. */
    public MemberInfo reissue;
    /** Đầu đọc đang được chọn ở màn Kết nối (hoặc khi cắm thẻ từ Khay đa thẻ). */
    public String activeReader = CardService.VIRTUAL_READER;
    /** PIN Admin được lưu tạm trong RAM để Kiosk QR tự động nạp tiền sau khi cổng thanh toán xác nhận. */
    public String kioskAdminPin;
    /**
     * Khác null: thẻ đòi đổi PIN (PIN do quầy đặt), giá trị là PIN vừa nhập; màn Đổi PIN chỉ cho đổi hoặc đăng xuất.
     * Nơi mở màn Đổi PIN phải đặt biến này.
     */
    public String pinToChange;

    private final AdminHomeForm adminHome;
    private final LogsForm logs;
    /** Khay thẻ bên phải; nội dung theo đầu đọc đang chọn (activeReader). */
    public final CardDockPanel dock;

    private String screen = CONNECT;
    private long lastActivity = System.currentTimeMillis();

    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);

    public MainFrame(Database db) {
        super("Thẻ hội viên phòng gym");
        this.db = db;
        virtualCards = new VirtualCardManager(db);
        card.setVirtualCards(virtualCards);
        members = new MemberService(card, db);
        wallet = new WalletService(card, db);

        // Mỗi màn là một JPanel Form (kéo thả), tự gọi setName(tên màn) trong constructor (xem PinForm).
        adminHome = new AdminHomeForm(this);
        logs = new LogsForm(this);
        JPanel[] screens = {new ConnectForm(this), new PinForm(this), new InitCardForm(this),
                new InfoForm(this), new EditInfoForm(this), new ChangePinForm(this), new TopUpForm(this),
                new PayForm(this), new HistoryForm(this), new AdminLoginForm(this), new AdminRegisterForm(this),
                adminHome, new CheckInForm(this), logs, new PackagesForm(this),
                new AdminPasswordForm(this), new AdminPinForm(this)};
        for (JPanel s : screens) root.add(s, s.getName());

        // Tự đăng xuất Admin khi không thao tác: ghi lại lần cuối dùng chuột / bàn phím, 15 giây kiểm tra một lần
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> lastActivity = System.currentTimeMillis(),
                AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
        new Timer((int) Math.min(15_000, ADMIN_IDLE_MS / 2), e -> {
            if (admin != null && System.currentTimeMillis() - lastActivity > ADMIN_IDLE_MS) {
                long sec = ADMIN_IDLE_MS / 1000;
                String time = sec % 60 == 0 ? sec / 60 + " phút" : sec + " giây";
                db.log(null, "Tự đăng xuất Admin", "Không thao tác " + time, false);
                setAdmin(null);
                for (Window w : getOwnedWindows()) if (w instanceof VisitsDialog || w instanceof RevenueDialog) w.dispose();   // không để lộ số liệu
                if (ADMIN_SCREENS.contains(screen)) go(CONNECT);
                JOptionPane.showMessageDialog(this, "Đã tự đăng xuất Admin do không thao tác " + time + ".");
            }
        }).start();

        JPanel shell = new JPanel(new BorderLayout());
        shell.add(root, BorderLayout.CENTER);
        dock = new CardDockPanel(this);
        shell.add(dock, BorderLayout.EAST);
        setContentPane(shell);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                card.disconnect();
                try {
                    db.close();
                } catch (SQLException ignored) {
                }
            }
        });
        setSize(1180, 700);
        setLocationRelativeTo(null);
    }

    public String currentScreen() {
        return screen;
    }

    public void go(String screen) {
        this.screen = screen;
        cards.show(root, screen);
    }

    /** Đăng nhập (tên Admin) hoặc đăng xuất Admin (null). Nhật ký ghi kèm tên Admin đang đăng nhập. */
    public void setAdmin(String name) {
        admin = name;
        db.setCurrentAdmin(name);
        reissue = null;
    }

    /** Đăng xuất: quên hội viên đang đăng nhập, ngắt thẻ, rút thẻ khỏi khay ảo và về màn Kết nối. */
    public void logout() {
        member = null;
        pinToChange = null;
        card.disconnect();
        if (virtualCards != null && virtualCards.hasCard()) virtualCards.eject();
        go(CONNECT);
    }

    /** Mở màn Nhật ký với bộ lọc chọn sẵn (LogsForm.ALL, WARNINGS_TODAY...). */
    public void showLogs(int filter) {
        logs.showFilter(filter);
        go(LOGS);
    }

    /** Dữ liệu hội viên vừa đổi ngay trên màn Quản trị: nạp lại số liệu và danh sách. */
    public void dataChanged() {
        adminHome.reload();
    }

    /** Gọi ở đầu mỗi chức năng quản trị: phát hành thẻ, nạp tiền, danh sách hội viên, mở khóa / đặt lại PIN. */
    public void requireAdmin() {
        if (admin == null) {
            throw new IllegalStateException("Chức năng này cần Admin đăng nhập (màn Kết nối thẻ → Quản trị)");
        }
    }

    /**
     * Sau khi Admin đăng nhập (hoặc vừa tạo tài khoản): nếu phòng gym chưa có PIN Admin chung thì bắt đặt ngay;
     * nếu tài khoản chưa có mã khôi phục (tạo từ bản cũ) thì sinh mã và hiện cho Admin ghi lại.
     */
    public void afterAdminLogin() throws SQLException {
        if (!db.hasRecoveryCode(admin)) showRecoveryCode(admin, db.newRecoveryCode(admin));
        while (db.adminPinVersion() == 0) {
            JPasswordField p1 = new JPasswordField(10), p2 = new JPasswordField(10);
            Object[] form = {"Phòng gym chưa có PIN Admin. Mọi thẻ phát hành sau đây dùng chung PIN này\n"
                    + "(nạp tiền, mở khóa, đặt lại PIN, cấp lại thẻ). PIN gồm 4–8 chữ số.", "PIN Admin:", p1, "Nhập lại PIN Admin:", p2};
            if (JOptionPane.showConfirmDialog(this, form, "Đặt PIN Admin của phòng gym", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                JOptionPane.showMessageDialog(this, "Chưa đặt PIN Admin thì chưa phát hành thẻ được. Đặt sau ở Quản trị → Đổi PIN Admin.");
                return;
            }
            String a = new String(p1.getPassword()), b = new String(p2.getPassword());
            if (!a.matches("\\d{4,8}") || !a.equals(b)) {
                JOptionPane.showMessageDialog(this, "PIN Admin phải gồm 4–8 chữ số và hai ô phải khớp nhau", "Lỗi", JOptionPane.ERROR_MESSAGE);
                continue;
            }
            db.setAdminPin(a);
            db.log(null, "Đặt PIN Admin của phòng gym", "Phiên bản 1", false);
        }
    }

    /** Hiện mã khôi phục (chỉ một lần): ô chữ chọn được để chép. */
    public void showRecoveryCode(String user, String code) {
        JTextField f = new JTextField(code);
        f.setEditable(false);
        f.setFont(f.getFont().deriveFont(Font.BOLD, 18f));
        Object[] msg = {"Mã khôi phục của tài khoản " + user + ":", f,
                "Ghi lại và cất ở nơi an toàn. Mã chỉ hiện MỘT LẦN, dùng khi quên mật khẩu hoặc quên PIN Admin.",
                "Mỗi lần dùng xong, phần mềm cấp mã mới."};
        JOptionPane.showMessageDialog(this, msg, "Mã khôi phục", JOptionPane.WARNING_MESSAGE);
    }

    /** Hỏi một mã bí mật (PIN cũ...) bằng ô ẩn ký tự; bấm Hủy thì trả null. */
    public String askSecret(String message) {
        JPasswordField f = new JPasswordField(10);
        Object[] form = {message, f};
        return JOptionPane.showConfirmDialog(this, form, "Xác nhận", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION ? new String(f.getPassword()) : null;
    }

    /** Lấy PIN Admin của Kiosk (đã lưu trong phiên hoặc hỏi xác nhận một lần). */
    public String ensureKioskAdminPin() throws SQLException {
        int ver = db.adminPinVersion();
        if (ver == 0) {
            throw new IllegalStateException("Phòng gym chưa đặt PIN Admin (Quản trị → Đổi PIN Admin)");
        }
        if (kioskAdminPin != null && db.checkAdminPin(kioskAdminPin, ver)) {
            return kioskAdminPin;
        }
        String pin = askSecret("Nhập PIN Admin phòng gym để kích hoạt Kiosk QR tự động:");
        if (pin == null) return null;
        if (!db.checkAdminPin(pin, ver)) {
            throw new IllegalArgumentException("PIN Admin không đúng");
        }
        kioskAdminPin = pin;
        return pin;
    }

    public void error(Exception e) {
        e.printStackTrace();
        String msg = e.getMessage() != null ? e.getMessage() : e.toString();
        JOptionPane.showMessageDialog(this, msg, "Lỗi", JOptionPane.ERROR_MESSAGE);
    }

    public static void main(String[] args) {
        Ui.setup();
        SwingUtilities.invokeLater(() -> {
            try {
                new MainFrame(Database.open()).setVisible(true);
            } catch (SQLException | java.io.IOException e) {
                JOptionPane.showMessageDialog(null, "Không mở được CSDL (gym.db, hoặc MySQL theo db.properties): " + e.getMessage(),
                        "Lỗi", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    // ---------- Ảnh (dùng chung cho màn Khởi tạo và màn Thông tin) ----------

    public static void showPhoto(JLabel photo, byte[] img) {
        showPhoto(photo, img, 100, 120);
    }

    /** Hiện ảnh vừa khung maxW x maxH, giữ tỉ lệ để mặt không bị méo. */
    public static void showPhoto(JLabel photo, byte[] img, int maxW, int maxH) {
        ImageIcon icon = img != null && img.length > 0 ? new ImageIcon(img) : null;
        boolean has = icon != null && icon.getIconWidth() > 0;
        if (has) {
            double k = Math.min((double) maxW / icon.getIconWidth(), (double) maxH / icon.getIconHeight());
            icon = new ImageIcon(icon.getImage().getScaledInstance(Math.max(1, (int) Math.round(icon.getIconWidth() * k)),
                    Math.max(1, (int) Math.round(icon.getIconHeight() * k)), Image.SCALE_SMOOTH));
        }
        photo.setText(has ? "" : "Chưa có ảnh");
        photo.setIcon(has ? icon : null);
    }

    /** Mở hộp chọn ảnh, trả về ảnh đã thu nhỏ và nén vừa thẻ (null nếu bấm Hủy). */
    public static byte[] chooseImage(Component parent) throws IOException {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Ảnh (jpg, png)", "jpg", "jpeg", "png"));
        if (fc.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return null;
        BufferedImage img = ImageIO.read(fc.getSelectedFile());
        if (img == null) throw new IOException("Không đọc được file ảnh này");
        return compressPhoto(img);
    }

    /**
     * Thu nhỏ ảnh vào khung 120x150 (giữ tỉ lệ) rồi nén JPEG, giảm dần chất lượng
     * cho đến khi vừa CardService.MAX_PHOTO (10240 byte, dung lượng ảnh trên thẻ).
     */
    public static byte[] compressPhoto(BufferedImage src) throws IOException {
        double scale = Math.min(1.0, Math.min(120.0 / src.getWidth(), 150.0 / src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE); // nền trắng cho ảnh PNG trong suốt
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();

        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        try {
            for (float q = 0.9f; q > 0.05f; q -= 0.1f) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageWriteParam p = writer.getDefaultWriteParam();
                p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(q);
                try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                    writer.setOutput(ios);
                    writer.write(null, new IIOImage(img, null, null), p);
                }
                if (out.size() <= CardService.MAX_PHOTO) return out.toByteArray();
            }
        } finally {
            writer.dispose();
        }
        throw new IOException("Không nén được ảnh xuống dưới 10 KB");
    }
}
