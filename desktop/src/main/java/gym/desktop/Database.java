package gym.desktop;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CSDL của phòng gym: MySQL nếu có file db.properties cạnh chỗ chạy app, không thì SQLite (file gym.db).
 * Bảng được tự tạo khi chạy lần đầu.
 * Lưu bản sao thông tin hội viên để tra cứu, khóa công khai RSA của từng thẻ, lịch sử giao dịch,
 * lượt check-in, gói tập, tài khoản Admin và nhật ký hoạt động.
 * Không lưu khóa AES, không lưu PIN dạng rõ: PIN Admin và PIN của thẻ ảo chỉ có bản băm PBKDF2.
 */
public class Database implements AutoCloseable {
    static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public static final String TOPUP = "Nạp tiền", PAY = "Thanh toán", TRANSFER = "Chuyển số dư", REFUND = "Hoàn tiền";
    public static final String ACTIVE = "Hoạt động", LOST = "Đã báo mất", BROKEN = "Thẻ hỏng",
            CANCELLED = "Đã hủy";

    public record GymPackage(int id, String name, int months, long price, boolean active) {
        @Override
        public String toString() {
            return name + " – " + Money.vnd(price);
        }
    }

    public record Transaction(long id, String maHV, String type, long amount, long balanceAfter, long txCount,
                              String note, boolean verified, String time) {
    }

    /** Một dòng trong danh sách hội viên: thông tin, trạng thái thẻ, thẻ thứ mấy, mã thẻ (null nếu thẻ phát hành từ bản cũ), số lượt tập. */
    public record Member(MemberInfo info, String status, int cardNo, String cardId, int checkins) {
    }

    /** Số dư và số giao dịch mà CSDL ghi nhận cho thẻ hiện tại của hội viên. */
    public record Expected(long balance, long txCount) {
    }

    public record LogEntry(String time, String admin, String maHV, String action, String detail, boolean warning) {
    }

    /**
     * Số liệu màn Quản trị; totalRevenue: tổng tiền bán gói tập từ trước đến nay. Hai nhóm độc lập: gói tập (còn hạn + hết hạn + chưa có gói = tổng hội viên)
     * và thẻ chờ cấp lại (báo mất, thẻ hỏng: tự hết khi Admin cấp thẻ mới vì trạng thái về Hoạt động).
     */
    public record Stats(int members, int active, int expired, int noPackage, int lostCards, int brokenCards,
                        int expiringSoon, long totalRevenue,
                        int checkInsToday, int warningsToday, int inside) {
    }

    /**
     * Tiền trong một tháng ("12/2026") hoặc một năm ("2026"), theo nghìn đồng. Doanh thu là tiền bán gói (sales);
     * tiền nạp là tiền hội viên gửi trước, chưa phải doanh thu.
     */
    public record Revenue(String period, long sales, int count, long topUp, long refund) {
        /** Thực thu tiền mặt / chuyển khoản; âm nếu hoàn nhiều hơn nạp. */
        public long net() {
            return topUp - refund;
        }
    }

    private final Connection conn;
    /** Admin đang đăng nhập, được ghi vào nhật ký cùng mỗi hoạt động. */
    private String currentAdmin;

    /** SQLite: một file, không cần cài server (dùng khi chạy test, hoặc khi không có db.properties). */
    public Database(String file) throws SQLException {
        this(DriverManager.getConnection("jdbc:sqlite:" + file));
    }

    /** MySQL, ví dụ url = jdbc:mysql://localhost:3306/gym (CSDL gym phải được tạo trước, utf8mb4). */
    public Database(String url, String user, String password) throws SQLException {
        this(DriverManager.getConnection(url, user, password));
    }

    /**
     * Mở CSDL theo file db.properties (url, user, password) nếu có, không thì SQLite gym.db.
     * Mật khẩu MySQL chỉ nằm trong db.properties, file này không đưa lên git.
     */
    public static Database open() throws SQLException, java.io.IOException {
        java.nio.file.Path cfg = java.nio.file.Path.of("db.properties");
        if (!java.nio.file.Files.exists(cfg)) return new Database("gym.db");
        java.util.Properties p = new java.util.Properties();
        try (java.io.Reader r = java.nio.file.Files.newBufferedReader(cfg)) {
            p.load(r);
        }
        return new Database(p.getProperty("url"), p.getProperty("user"), p.getProperty("password", ""));
    }

    private final boolean mysql;

    private Database(Connection c) throws SQLException {
        conn = c;
        mysql = conn.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql");
        // Khác nhau giữa hai CSDL: cột id tự tăng, kiểu bảng; còn lại dùng chung câu lệnh
        String id = mysql ? "id INT AUTO_INCREMENT PRIMARY KEY" : "id INTEGER PRIMARY KEY AUTOINCREMENT";
        String tail = mysql ? ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : ")";
        try (Statement st = conn.createStatement()) {
            if (!mysql) st.execute("PRAGMA foreign_keys = ON");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS members (
                        ma_hv      VARCHAR(20) PRIMARY KEY,
                        ho_ten     TEXT NOT NULL,
                        ngay_sinh  TEXT,
                        sdt        TEXT,
                        goi_tap    TEXT,
                        han_goi    TEXT,
                        public_key BLOB NOT NULL,
                        created_at TEXT NOT NULL""" + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS packages (
                        %s,
                        ten      TEXT NOT NULL,
                        so_thang INTEGER NOT NULL,
                        gia      INTEGER NOT NULL""".formatted(id) + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS transactions (
                        %s,
                        ma_hv        VARCHAR(20) NOT NULL,
                        loai         TEXT NOT NULL,
                        so_tien      INTEGER NOT NULL,
                        so_du_sau    INTEGER NOT NULL,
                        so_giao_dich INTEGER NOT NULL,
                        noi_dung     TEXT,
                        nonce        BLOB NOT NULL,
                        chu_ky       BLOB NOT NULL,
                        hop_le       INTEGER NOT NULL,
                        thoi_gian    TEXT NOT NULL,
                        FOREIGN KEY (ma_hv) REFERENCES members(ma_hv)""".formatted(id) + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS admins (
                        username   VARCHAR(50) PRIMARY KEY,
                        salt       BLOB NOT NULL,
                        hash       BLOB NOT NULL,
                        iterations INTEGER NOT NULL,
                        created_at TEXT NOT NULL""" + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS lost_cards (
                        %s,
                        ma_hv      VARCHAR(20) NOT NULL,
                        the_so     INTEGER NOT NULL,
                        public_key BLOB NOT NULL,
                        thoi_gian  TEXT NOT NULL,
                        FOREIGN KEY (ma_hv) REFERENCES members(ma_hv)""".formatted(id) + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS checkins (
                        %s,
                        ma_hv     VARCHAR(20) NOT NULL,
                        the_so    INTEGER NOT NULL,
                        thoi_gian TEXT NOT NULL,
                        FOREIGN KEY (ma_hv) REFERENCES members(ma_hv)""".formatted(id) + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS logs (
                        %s,
                        thoi_gian TEXT NOT NULL,
                        admin     TEXT,
                        ma_hv     TEXT,
                        hanh_dong TEXT NOT NULL,
                        chi_tiet  TEXT,
                        canh_bao  INTEGER NOT NULL""".formatted(id) + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS admin_pins (
                        ver        INTEGER PRIMARY KEY,
                        salt       BLOB NOT NULL,
                        hash       BLOB NOT NULL,
                        iterations INTEGER NOT NULL,
                        created_at TEXT NOT NULL""" + tail);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS virtual_cards (
                        id          VARCHAR(36) PRIMARY KEY,
                        label       VARCHAR(100) NOT NULL,
                        ma_hv       VARCHAR(20),
                        state       INTEGER NOT NULL DEFAULT 0,
                        pin_tries   INTEGER NOT NULL DEFAULT 3,
                        admin_tries INTEGER NOT NULL DEFAULT 3,
                        info_bytes  BLOB,
                        photo_bytes BLOB,
                        balance     BIGINT NOT NULL DEFAULT 0,
                        tx_count    BIGINT NOT NULL DEFAULT 0,
                        rsa_pub     BLOB,
                        rsa_priv    BLOB,
                        created_at  TEXT NOT NULL""" + tail);
            // Cột thêm sau: CSDL tạo từ bản cũ được bổ sung, dữ liệu giữ nguyên
            addColumnIfMissing("members", "the_so", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("members", "trang_thai", "VARCHAR(30) NOT NULL DEFAULT '" + ACTIVE + "'");
            addColumnIfMissing("transactions", "the_so", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("packages", "dang_ban", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("members", "pin_admin_ver", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("admins", "rec_salt", "BLOB");
            addColumnIfMissing("admins", "rec_hash", "BLOB");
            addColumnIfMissing("lost_cards", "ly_do", "VARCHAR(30) NOT NULL DEFAULT '" + LOST + "'");
            addColumnIfMissing("members", "ma_the", "VARCHAR(20)");
            addColumnIfMissing("lost_cards", "ma_the", "VARCHAR(20)");
            addColumnIfMissing("virtual_cards", "ma_the", "VARCHAR(20)");
            addColumnIfMissing("virtual_cards", "must_change", "INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing("virtual_cards", "user_pin_hash", "BLOB");
            addColumnIfMissing("virtual_cards", "admin_pin_hash", "BLOB");
            // Số lần thử PIN hội viên còn lại (tối đa 9). Thay cột pin_tries của bản cũ (tối đa 3): thẻ cũ bắt đầu lại từ 9
            addColumnIfMissing("virtual_cards", "pin_left", "INTEGER NOT NULL DEFAULT 9");
            hashOldVirtualPins(st);
            // Giờ check-out của lượt tập; lượt có từ trước khi có cột này coi như đã đóng ("-")
            if (addColumnIfMissing("checkins", "ra_luc", "VARCHAR(20)")) {
                st.execute("UPDATE checkins SET ra_luc = '" + CLOSED + "'");
            }
            // Giá theo nghìn đồng, Admin sửa được ở màn Quản lý gói tập
            st.execute("""
                    INSERT %s INTO packages (id, ten, so_thang, gia) VALUES
                        (1, 'Gói 1 tháng', 1, 300), (2, 'Gói 3 tháng', 3, 800),
                        (3, 'Gói 6 tháng', 6, 1500), (4, 'Gói 12 tháng', 12, 2800)""".formatted(mysql ? "IGNORE" : "OR IGNORE"));
        }
        backfillRefunds();
    }

    /** CSDL từ bản cũ lưu PIN thẻ ảo dạng rõ (cột user_pin, admin_pin): băm lại rồi xóa hẳn hai cột đó. */
    private void hashOldVirtualPins(Statement st) throws SQLException {
        if (!hasColumn("virtual_cards", "user_pin")) return;
        List<String[]> old = new ArrayList<>();
        try (ResultSet rs = st.executeQuery("SELECT id, user_pin, admin_pin FROM virtual_cards WHERE user_pin IS NOT NULL")) {
            while (rs.next()) old.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3)});
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE virtual_cards SET user_pin_hash = ?, admin_pin_hash = ?, must_change = ? WHERE id = ?")) {
            for (String[] c : old) {
                ps.setBytes(1, hashPin(c[1]));
                ps.setBytes(2, hashPin(c[2]));
                ps.setInt(3, MemberService.DEFAULT_PIN.equals(c[1]) ? 1 : 0);
                ps.setString(4, c[0]);
                ps.executeUpdate();
            }
        }
        st.execute("ALTER TABLE virtual_cards DROP COLUMN user_pin");
        st.execute("ALTER TABLE virtual_cards DROP COLUMN admin_pin");
        if (!mysql) st.execute("VACUUM"); // SQLite giữ dữ liệu đã xóa trong file cho tới khi dọn
    }

    private boolean hasColumn(String table, String column) throws SQLException {
        try (ResultSet rs = conn.getMetaData().getColumns(conn.getCatalog(), null, table, column)) {
            return rs.next();
        }
    }

    /** Thêm cột nếu chưa có; trả true nếu vừa thêm. */
    private boolean addColumnIfMissing(String table, String column, String definition) throws SQLException {
        if (hasColumn(table, column)) return false;
        try (Statement st = conn.createStatement()) {
            st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
        return true;
    }

    // ==================== Nhật ký hoạt động ====================

    public void setCurrentAdmin(String admin) {
        currentAdmin = admin;
    }

    /** Ghi một dòng nhật ký. Không làm hỏng nghiệp vụ nếu ghi lỗi. */
    public void log(String maHV, String action, String detail, boolean warning) {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO logs (thoi_gian, admin, ma_hv, hanh_dong, chi_tiet, canh_bao) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, now());
            ps.setString(2, currentAdmin);
            ps.setString(3, maHV);
            ps.setString(4, action);
            ps.setString(5, detail);
            ps.setInt(6, warning ? 1 : 0);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    /** Nhật ký mới nhất trước; onlyWarnings thì chỉ lấy các dòng cảnh báo. */
    public List<LogEntry> logs(boolean onlyWarnings) throws SQLException {
        List<LogEntry> list = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT * FROM logs" + (onlyWarnings ? " WHERE canh_bao = 1" : "") + " ORDER BY id DESC LIMIT 500")) {
            while (rs.next()) {
                list.add(new LogEntry(rs.getString("thoi_gian"), rs.getString("admin"), rs.getString("ma_hv"),
                        rs.getString("hanh_dong"), rs.getString("chi_tiet"), rs.getInt("canh_bao") == 1));
            }
        }
        return list;
    }

    // ==================== Tài khoản Admin ====================
    // Mật khẩu không lưu dạng gốc: lưu PBKDF2-HMAC-SHA256(mật khẩu, salt ngẫu nhiên 16 byte, 100 000 vòng).

    static final int PBKDF2_ITERATIONS = 100_000;

    public boolean hasAdmin() throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT 1 FROM admins LIMIT 1")) {
            return rs.next();
        }
    }

    /** Tạo tài khoản Admin; trả về mã khôi phục (chỉ hiện một lần, CSDL chỉ lưu bản băm). */
    public String createAdmin(String username, char[] password) throws SQLException {
        byte[] salt = newSalt();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO admins (username, salt, hash, iterations, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, username);
            ps.setBytes(2, salt);
            ps.setBytes(3, pbkdf2(password, salt, PBKDF2_ITERATIONS));
            ps.setInt(4, PBKDF2_ITERATIONS);
            ps.setString(5, now());
            ps.executeUpdate();
        }
        return newRecoveryCode(username);
    }

    // ---------- Mã khôi phục: dùng khi Admin quên mật khẩu hoặc quên PIN Admin ----------
    // 12 ký tự ngẫu nhiên (bỏ các ký tự dễ nhầm 0/O, 1/I), lưu PBKDF2 có salt như mật khẩu. Dùng xong thì đổi mã mới.

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /** Sinh mã khôi phục mới cho Admin (mã cũ hết hiệu lực), trả về mã dạng XXXX-XXXX-XXXX. */
    public String newRecoveryCode(String username) throws SQLException {
        SecureRandom r = new SecureRandom();
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) code.append('-');
            code.append(CODE_CHARS.charAt(r.nextInt(CODE_CHARS.length())));
        }
        byte[] salt = newSalt();
        try (PreparedStatement ps = conn.prepareStatement("UPDATE admins SET rec_salt = ?, rec_hash = ? WHERE username = ?")) {
            ps.setBytes(1, salt);
            ps.setBytes(2, pbkdf2(normalizeCode(code.toString()), salt, PBKDF2_ITERATIONS));
            ps.setString(3, username);
            ps.executeUpdate();
        }
        return code.toString();
    }

    /** Admin đã có mã khôi phục chưa (tài khoản tạo từ bản cũ thì chưa có). */
    public boolean hasRecoveryCode(String username) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT rec_hash FROM admins WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBytes(1) != null;
            }
        }
    }

    /** Đúng mã khôi phục thì trả true (không phân biệt hoa thường, dấu gạch, dấu cách). */
    public boolean checkRecoveryCode(String username, String code) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT rec_salt, rec_hash FROM admins WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getBytes(2) == null) return false;
                return MessageDigest.isEqual(pbkdf2(normalizeCode(code), rs.getBytes(1), PBKDF2_ITERATIONS), rs.getBytes(2));
            }
        }
    }

    private static char[] normalizeCode(String code) {
        return code.toUpperCase().replaceAll("[^A-Z0-9]", "").toCharArray();
    }

    /**
     * Quên mật khẩu: đúng mã khôi phục thì đặt mật khẩu mới và trả về mã khôi phục mới (mã cũ hết hiệu lực).
     * Sai thì trả null.
     */
    public String resetAdminPassword(String username, String code, char[] newPassword) throws SQLException {
        if (!checkRecoveryCode(username, code)) return null;
        setAdminPassword(username, newPassword);
        return newRecoveryCode(username);
    }

    // ---------- PIN Admin chung của phòng gym ----------
    // Mọi thẻ dùng chung một PIN Admin. CSDL chỉ lưu bản băm PBKDF2, mỗi lần đổi là một phiên bản mới;
    // members.pin_admin_ver cho biết thẻ của hội viên đang dùng phiên bản nào (thẻ cũ được đổi khi ra quầy).

    /** Phiên bản PIN Admin hiện tại, 0 nếu chưa đặt. */
    public int adminPinVersion() throws SQLException {
        return (int) longQuery("SELECT COALESCE(MAX(ver), 0) FROM admin_pins");
    }

    /** Đặt PIN Admin mới (phiên bản kế tiếp), trả về số phiên bản. */
    public int setAdminPin(String pin) throws SQLException {
        int ver = adminPinVersion() + 1;
        byte[] salt = newSalt();
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO admin_pins VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, ver);
            ps.setBytes(2, salt);
            ps.setBytes(3, pbkdf2(pin.toCharArray(), salt, PBKDF2_ITERATIONS));
            ps.setInt(4, PBKDF2_ITERATIONS);
            ps.setString(5, now());
            ps.executeUpdate();
        }
        return ver;
    }

    /** PIN có đúng PIN Admin của phiên bản ver không. */
    public boolean checkAdminPin(String pin, int ver) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT salt, hash, iterations FROM admin_pins WHERE ver = ?")) {
            ps.setInt(1, ver);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && MessageDigest.isEqual(pbkdf2(pin.toCharArray(), rs.getBytes(1), rs.getInt(3)), rs.getBytes(2));
            }
        }
    }

    /** Phiên bản PIN Admin đang nằm trên thẻ hiện tại của hội viên. */
    public int memberAdminPinVersion(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT pin_admin_ver FROM members WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public void setMemberAdminPinVersion(String maHV, int ver) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE members SET pin_admin_ver = ? WHERE ma_hv = ?")) {
            ps.setInt(1, ver);
            ps.setString(2, maHV);
            ps.executeUpdate();
        }
    }

    /** Mã hội viên có thẻ hiện tại mang khóa công khai này (dùng khi thẻ bị khóa PIN, chưa đọc được thông tin). */
    public String memberByKey(PublicKey key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT ma_hv FROM members WHERE public_key = ?")) {
            ps.setBytes(1, key.getEncoded());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** Đúng tên đăng nhập và mật khẩu thì trả true. */
    public boolean checkAdmin(String username, char[] password) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT salt, hash, iterations FROM admins WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return false;
                byte[] hash = pbkdf2(password, rs.getBytes("salt"), rs.getInt("iterations"));
                return MessageDigest.isEqual(hash, rs.getBytes("hash")); // so sánh thời gian cố định
            }
        }
    }

    /** Đổi mật khẩu: kiểm tra mật khẩu cũ, lưu bản băm mới với salt mới. Sai mật khẩu cũ thì trả false. */
    public boolean changeAdminPassword(String username, char[] oldPassword, char[] newPassword) throws SQLException {
        if (!checkAdmin(username, oldPassword)) return false;
        setAdminPassword(username, newPassword);
        return true;
    }

    private void setAdminPassword(String username, char[] newPassword) throws SQLException {
        byte[] salt = newSalt();
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE admins SET salt = ?, hash = ?, iterations = ? WHERE username = ?")) {
            ps.setBytes(1, salt);
            ps.setBytes(2, pbkdf2(newPassword, salt, PBKDF2_ITERATIONS));
            ps.setInt(3, PBKDF2_ITERATIONS);
            ps.setString(4, username);
            ps.executeUpdate();
        }
    }

    private static byte[] newSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    /** Bản băm một PIN của thẻ ảo: [salt 16][PBKDF2 32]. */
    static byte[] hashPin(String pin) {
        byte[] salt = newSalt();
        return CardService.concat(salt, pbkdf2(pin.toCharArray(), salt, PBKDF2_ITERATIONS));
    }

    /** PIN có khớp bản băm do hashPin tạo ra không. */
    static boolean matchesPin(String pin, byte[] saltAndHash) {
        byte[] salt = Arrays.copyOf(saltAndHash, 16);
        return MessageDigest.isEqual(pbkdf2(pin.toCharArray(), salt, PBKDF2_ITERATIONS),
                Arrays.copyOfRange(saltAndHash, 16, saltAndHash.length));
    }

    static byte[] pbkdf2(char[] password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // ==================== Hội viên ====================

    /** Lưu hội viên mới khi phát hành thẻ, kèm mã thẻ và khóa công khai RSA của thẻ. */
    public void addMember(MemberInfo m, PublicKey cardKey, String cardId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO members (ma_hv, ho_ten, ngay_sinh, sdt, goi_tap, han_goi, public_key, created_at, pin_admin_ver, ma_the)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, m.maHV);
            ps.setString(2, m.hoTen);
            ps.setString(3, m.ngaySinh);
            ps.setString(4, m.sdt);
            ps.setString(5, m.goiTap);
            ps.setString(6, m.hanGoi);
            ps.setBytes(7, cardKey.getEncoded());
            ps.setString(8, now());
            ps.setInt(9, adminPinVersion());
            ps.setString(10, cardId);
            ps.executeUpdate();
        }
    }

    /** Cập nhật bản sao thông tin sau khi sửa trên thẻ (khóa công khai giữ nguyên). */
    public void updateMember(MemberInfo m) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE members SET ho_ten = ?, ngay_sinh = ?, sdt = ?, goi_tap = ?, han_goi = ? WHERE ma_hv = ?")) {
            ps.setString(1, m.hoTen);
            ps.setString(2, m.ngaySinh);
            ps.setString(3, m.sdt);
            ps.setString(4, m.goiTap);
            ps.setString(5, m.hanGoi);
            ps.setString(6, m.maHV);
            ps.executeUpdate();
        }
    }

    public boolean memberExists(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM members WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Danh sách hội viên kèm trạng thái thẻ và số lượt tập; keyword tìm theo mã, tên, số điện thoại hoặc mã thẻ. */
    public List<Member> members(String keyword) throws SQLException {
        String k = "%" + (keyword == null ? "" : keyword.trim()) + "%";
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT m.*, (SELECT COUNT(*) FROM checkins c WHERE c.ma_hv = m.ma_hv) AS luot
                FROM members m WHERE ma_hv LIKE ? OR ho_ten LIKE ? OR sdt LIKE ? OR ma_the LIKE ? ORDER BY ma_hv""")) {
            for (int i = 1; i <= 4; i++) ps.setString(i, k);
            List<Member> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MemberInfo m = new MemberInfo();
                    m.maHV = rs.getString("ma_hv");
                    m.hoTen = rs.getString("ho_ten");
                    m.ngaySinh = rs.getString("ngay_sinh");
                    m.sdt = rs.getString("sdt");
                    m.goiTap = rs.getString("goi_tap");
                    m.hanGoi = rs.getString("han_goi");
                    list.add(new Member(m, rs.getString("trang_thai"), rs.getInt("the_so"),
                            rs.getString("ma_the"), rs.getInt("luot")));
                }
            }
            return list;
        }
    }

    public List<MemberInfo> findMembers(String keyword) throws SQLException {
        return members(keyword).stream().map(Member::info).toList();
    }

    /** Trạng thái thẻ hiện tại của hội viên (Hoạt động / Đã báo mất); null nếu không có hội viên. */
    public String memberStatus(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT trang_thai FROM members WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** Khóa công khai RSA của thẻ hiện tại; null nếu chưa có hội viên này. */
    public PublicKey publicKey(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT public_key FROM members WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? toKey(rs.getBytes(1)) : null;
            }
        }
    }

    private static PublicKey toKey(byte[] encoded) throws SQLException {
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (GeneralSecurityException e) {
            throw new SQLException("Khóa công khai trong CSDL bị hỏng", e);
        }
    }

    // ==================== Mất thẻ, cấp lại thẻ ====================

    public void reportLost(String maHV) throws SQLException {
        disableCard(maHV, LOST);
    }

    /**
     * Vô hiệu thẻ đang dùng: lưu khóa công khai của thẻ vào danh sách thẻ bị vô hiệu, chuyển trạng thái sang
     * reason = LOST (báo mất) hoặc BROKEN (thẻ hỏng, khóa PIN Admin). Sau đó Admin cấp thẻ mới cho hội viên.
     */
    public void disableCard(String maHV, String reason) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lost_cards (ma_hv, the_so, ma_the, public_key, thoi_gian, ly_do)
                SELECT ma_hv, the_so, ma_the, public_key, ?, ? FROM members WHERE ma_hv = ?""")) {
            ps.setString(1, now());
            ps.setString(2, reason);
            ps.setString(3, maHV);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE members SET trang_thai = ? WHERE ma_hv = ?")) {
            ps.setString(1, reason);
            ps.setString(2, maHV);
            ps.executeUpdate();
        }
    }

    /**
     * Hội viên ngừng tập: vô hiệu thẻ (nếu chưa vô hiệu vì mất / hỏng), xóa gói tập còn lại và đóng lượt tập đang mở.
     * Hồ sơ, giao dịch và nhật ký giữ nguyên để tra cứu, và để hội viên đăng ký lại bằng mã cũ.
     */
    public void cancelMember(String maHV, long refund) throws SQLException {
        conn.setAutoCommit(false);   // hủy thẻ và dòng Hoàn tiền phải cùng thành công hoặc cùng không
        try {
            if (refund > 0) addRefund(maHV, refund, expected(maHV).txCount() + 1, now(), "Hủy thẻ, hoàn tiền mặt", null);
            markCancelled(maHV);
            conn.commit();
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    /** Ghi giao dịch Hoàn tiền. Không có chữ ký vì hủy thẻ không cần thẻ; theSo = null: thẻ hiện tại của hội viên. */
    private void addRefund(String maHV, long amount, long txCount, String time, String note, Integer theSo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO transactions (ma_hv, loai, so_tien, so_du_sau, so_giao_dich, noi_dung, nonce, chu_ky, hop_le,
                    thoi_gian, the_so)
                VALUES (?, ?, ?, 0, ?, ?, ?, ?, 0, ?, COALESCE(?, (SELECT the_so FROM members WHERE ma_hv = ?)))""")) {
            ps.setString(1, maHV);
            ps.setString(2, REFUND);
            ps.setLong(3, amount);
            ps.setLong(4, txCount);
            ps.setString(5, note);
            ps.setBytes(6, new byte[0]);
            ps.setBytes(7, new byte[0]);
            ps.setString(8, time);
            ps.setObject(9, theSo, java.sql.Types.INTEGER);
            ps.setString(10, maHV);
            ps.executeUpdate();
        }
    }

    /**
     * Bản cũ hủy thẻ chỉ ghi nhật ký "Hoàn số dư ...", không ghi giao dịch: bổ sung dòng Hoàn tiền còn thiếu từ nhật ký.
     * Mỗi hội viên: thiếu bao nhiêu dòng so với nhật ký thì bổ sung bấy nhiêu lần hủy đầu tiên, nên mở lại nhiều lần không ghi trùng.
     */
    private void backfillRefunds() throws SQLException {
        record Old(String maHV, String time, long amount) {
        }
        java.util.Map<String, List<Old>> byMember = new java.util.LinkedHashMap<>();
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("^Hoàn số dư ([\\d.]+) VNĐ");
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT ma_hv, thoi_gian, chi_tiet FROM logs WHERE hanh_dong = 'Hủy thẻ' ORDER BY id")) {
            while (rs.next()) {
                java.util.regex.Matcher m = p.matcher(String.valueOf(rs.getString(3)));
                long amount = m.find() ? Long.parseLong(m.group(1).replace(".", "")) / 1000 : 0;
                if (amount > 0) byMember.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new Old(rs.getString(1), rs.getString(2), amount));
            }
        }
        for (List<Old> olds : byMember.values()) {
            String maHV = olds.get(0).maHV();
            long have = longQuery("SELECT COUNT(*) FROM transactions WHERE loai = ? AND ma_hv = ?", REFUND, maHV);
            for (Old o : olds.subList(0, (int) Math.max(0, olds.size() - have))) {
                LocalDateTime at = LocalDateTime.parse(o.time(), TIME);
                int theSo = 1;
                long txCount = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT thoi_gian, the_so, so_giao_dich FROM transactions WHERE ma_hv = ? AND loai <> ? ORDER BY id")) {
                    ps.setString(1, maHV);
                    ps.setString(2, REFUND);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next() && !LocalDateTime.parse(rs.getString(1), TIME).isAfter(at)) {   // giao dịch cuối trước lúc hủy
                            theSo = rs.getInt(2);
                            txCount = rs.getLong(3);
                        }
                    }
                }
                addRefund(maHV, o.amount(), txCount + 1, o.time(), "Hủy thẻ, hoàn tiền mặt (bổ sung từ nhật ký)", theSo);
            }
        }
    }

    private void markCancelled(String maHV) throws SQLException {
        if (ACTIVE.equals(memberStatus(maHV))) disableCard(maHV, CANCELLED);
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE members SET trang_thai = ?, goi_tap = '', han_goi = '' WHERE ma_hv = ?")) {
            ps.setString(1, CANCELLED);
            ps.setString(2, maHV);
            ps.executeUpdate();
        }
        Visit v = lastVisit(maHV);
        if (v != null && !v.closed()) checkOut(v.id(), LocalDateTime.now());
    }

    /** Khóa này có phải của một thẻ đã báo mất của hội viên không. */
    public boolean isLostCard(String maHV, PublicKey key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT public_key FROM lost_cards WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (Arrays.equals(rs.getBytes(1), key.getEncoded())) return true;
                }
            }
        }
        return false;
    }

    /** Cấp lại thẻ: thay khóa công khai và mã thẻ bằng của thẻ mới, tăng số thứ tự thẻ, trạng thái về Hoạt động. */
    public void reissue(MemberInfo m, PublicKey newKey, String cardId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE members SET public_key = ?, the_so = the_so + 1, trang_thai = ?, pin_admin_ver = ?,
                    ho_ten = ?, ngay_sinh = ?, sdt = ?, goi_tap = ?, han_goi = ?, ma_the = ? WHERE ma_hv = ?""")) {
            ps.setBytes(1, newKey.getEncoded());
            ps.setString(2, ACTIVE);
            ps.setInt(3, adminPinVersion());
            ps.setString(4, m.hoTen);
            ps.setString(5, m.ngaySinh);
            ps.setString(6, m.sdt);
            ps.setString(7, m.goiTap);
            ps.setString(8, m.hanGoi);
            ps.setString(9, cardId);
            ps.setString(10, m.maHV);
            ps.executeUpdate();
        }
    }

    // ==================== Gói tập ====================

    /** Các gói đang bán (hiện ở màn Đăng ký gói tập). */
    public List<GymPackage> packages() throws SQLException {
        return queryPackages("SELECT * FROM packages WHERE dang_ban = 1 ORDER BY so_thang, id");
    }

    /** Mọi gói, kể cả đã ngừng bán (màn Quản lý gói tập). */
    public List<GymPackage> allPackages() throws SQLException {
        return queryPackages("SELECT * FROM packages ORDER BY so_thang, id");
    }

    private List<GymPackage> queryPackages(String sql) throws SQLException {
        List<GymPackage> list = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(new GymPackage(rs.getInt("id"), rs.getString("ten"), rs.getInt("so_thang"),
                        rs.getLong("gia"), rs.getInt("dang_ban") == 1));
            }
        }
        return list;
    }

    public void addPackage(String name, int months, long price) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO packages (ten, so_thang, gia, dang_ban) VALUES (?, ?, ?, 1)")) {
            ps.setString(1, name);
            ps.setInt(2, months);
            ps.setLong(3, price);
            ps.executeUpdate();
        }
    }

    public void updatePackage(int id, String name, int months, long price) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE packages SET ten = ?, so_thang = ?, gia = ? WHERE id = ?")) {
            ps.setString(1, name);
            ps.setInt(2, months);
            ps.setLong(3, price);
            ps.setInt(4, id);
            ps.executeUpdate();
        }
    }

    public void setPackageActive(int id, boolean active) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE packages SET dang_ban = ? WHERE id = ?")) {
            ps.setInt(1, active ? 1 : 0);
            ps.setInt(2, id);
            ps.executeUpdate();
        }
    }

    // ==================== Giao dịch ====================

    /** Ghi giao dịch của thẻ hiện tại của hội viên. */
    public void addTransaction(String maHV, String type, long amount, long balanceAfter, long txCount,
                               String note, byte[] nonce, byte[] signature, boolean verified) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO transactions (ma_hv, loai, so_tien, so_du_sau, so_giao_dich, noi_dung, nonce, chu_ky, hop_le,
                    thoi_gian, the_so)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, (SELECT the_so FROM members WHERE ma_hv = ?))""")) {
            ps.setString(1, maHV);
            ps.setString(2, type);
            ps.setLong(3, amount);
            ps.setLong(4, balanceAfter);
            ps.setLong(5, txCount);
            ps.setString(6, note);
            ps.setBytes(7, nonce);
            ps.setBytes(8, signature);
            ps.setInt(9, verified ? 1 : 0);
            ps.setString(10, now());
            ps.setString(11, maHV);
            ps.executeUpdate();
        }
    }

    /** Lịch sử giao dịch mới nhất trước; maHV rỗng thì lấy của mọi hội viên. */
    public List<Transaction> transactions(String maHV) throws SQLException {
        boolean all = maHV == null || maHV.isBlank();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM transactions" + (all ? "" : " WHERE ma_hv = ?") + " ORDER BY id DESC")) {
            if (!all) ps.setString(1, maHV);
            List<Transaction> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new Transaction(rs.getLong("id"), rs.getString("ma_hv"), rs.getString("loai"),
                            rs.getLong("so_tien"), rs.getLong("so_du_sau"), rs.getLong("so_giao_dich"),
                            rs.getString("noi_dung"), rs.getInt("hop_le") == 1, rs.getString("thoi_gian")));
                }
            }
            // Dòng Hoàn tiền bổ sung từ nhật ký có id lớn nhưng xảy ra trước: xếp theo thời gian, cùng giây thì giữ thứ tự id
            list.sort(java.util.Comparator.comparing((Transaction t) -> LocalDateTime.parse(t.time(), TIME)).reversed());
            return list;
        }
    }

    /** Số dư và số giao dịch CSDL ghi nhận cho thẻ hiện tại (chưa có giao dịch thì 0, 0). Dùng để đối chiếu với thẻ. */
    public Expected expected(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT so_du_sau, so_giao_dich FROM transactions
                WHERE ma_hv = ? AND the_so = (SELECT the_so FROM members WHERE ma_hv = ?)
                ORDER BY so_giao_dich DESC LIMIT 1""")) {
            ps.setString(1, maHV);
            ps.setString(2, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Expected(rs.getLong(1), rs.getLong(2)) : new Expected(0, 0);
            }
        }
    }

    /** Số giao dịch lớn nhất đã ghi của thẻ hiện tại, để phát hiện thẻ gửi lại giao dịch cũ. */
    public long lastTxCount(String maHV) throws SQLException {
        return expected(maHV).txCount();
    }

    // ==================== Check-in ====================

    public void addCheckIn(String maHV) throws SQLException {
        addCheckIn(maHV, LocalDateTime.now());
    }

    public void addCheckIn(String maHV, LocalDateTime time) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO checkins (ma_hv, the_so, thoi_gian) VALUES (?, (SELECT the_so FROM members WHERE ma_hv = ?), ?)")) {
            ps.setString(1, maHV);
            ps.setString(2, maHV);
            ps.setString(3, time.format(TIME));
            ps.executeUpdate();
        }
    }

    /** Giá trị ra_luc của lượt tập bị đóng tự động (quên check-out) hoặc có từ bản cũ. */
    static final String CLOSED = "-";

    /** Một lượt tập: giờ vào, giờ ra (out = null: đang trong phòng; closed: đã đóng, kể cả đóng tự động). */
    public record Visit(long id, LocalDateTime in, LocalDateTime out, boolean closed) {
    }

    /** Lượt tập gần nhất của hội viên (null nếu chưa check-in lần nào). */
    public Visit lastVisit(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, thoi_gian, ra_luc FROM checkins WHERE ma_hv = ? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return visit(rs);
            }
        }
    }

    /** Đọc lượt tập từ 3 cột đầu: id, thoi_gian, ra_luc. */
    private static Visit visit(ResultSet rs) throws SQLException {
        String out = rs.getString(3);
        return new Visit(rs.getLong(1), LocalDateTime.parse(rs.getString(2), TIME),
                out == null || out.equals(CLOSED) ? null : LocalDateTime.parse(out, TIME), out != null);
    }

    /** Check-out lượt tập; time = null thì đóng tự động (quên check-out). */
    public void checkOut(long visitId, LocalDateTime time) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE checkins SET ra_luc = ? WHERE id = ?")) {
            ps.setString(1, time == null ? CLOSED : time.format(TIME));
            ps.setLong(2, visitId);
            ps.executeUpdate();
        }
    }

    /** Một dòng trong lịch sử ra vào: lượt tập kèm hội viên; inside: đang trong phòng (chưa check-out, chưa quá giờ). */
    public record VisitRow(String maHV, String hoTen, String sdt, String goiTap, Visit visit, boolean inside) {
    }

    /** Các lượt ra vào của ngày day, lượt mới nhất trước. */
    public List<VisitRow> visits(LocalDate day, LocalDateTime now, int maxHours) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT c.id, c.thoi_gian, c.ra_luc, m.ma_hv, m.ho_ten, m.sdt, m.goi_tap
                FROM checkins c JOIN members m ON m.ma_hv = c.ma_hv WHERE c.thoi_gian LIKE ? ORDER BY c.id DESC""")) {
            ps.setString(1, day.format(DATE) + "%");
            List<VisitRow> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Visit v = visit(rs);
                    boolean inside = !v.closed() && !v.in().isAfter(now) && v.in().isAfter(now.minusHours(maxHours))
                            && v.in().toLocalDate().equals(now.toLocalDate());
                    list.add(new VisitRow(rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), v, inside));
                }
            }
            return list;
        }
    }

    /** Số người đang trong phòng: lượt chưa check-out, vào trong vòng maxHours giờ trước now. */
    public int inside(LocalDateTime now, int maxHours) throws SQLException {
        return (int) visits(now.toLocalDate(), now, maxHours).stream().filter(VisitRow::inside).count();
    }

    /** Mã hội viên kế tiếp: HV + (số lớn nhất trong các mã dạng HV<số>, không phân biệt hoa thường) + 1, đệm 3 chữ số. */
    public String nextMemberId() throws SQLException {
        int max = 0;
        for (Member m : members("")) {
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("(?i)HV(\\d+)").matcher(m.info().maHV);
            if (x.matches()) max = Math.max(max, Integer.parseInt(x.group(1)));
        }
        return String.format("HV%03d", max + 1);
    }

    /** Đơn vị cấp thẻ, phần đầu của mã thẻ. */
    static final String ISSUER = "GYM";

    /**
     * Mã thẻ kế tiếp: đơn vị cấp - ngày cấp - số thứ tự cấp, ví dụ GYM-20261216-000001.
     * Mã hội viên đi theo người, mã thẻ đi theo tấm thẻ: cấp lại thẻ thì mã mới. Số thứ tự chạy liên tục qua các ngày
     * và tính cả thẻ đã vô hiệu (lost_cards) nên không trùng.
     */
    public String nextCardId(LocalDate day) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("""
                SELECT MAX(stt) FROM (SELECT SUBSTR(ma_the, -6) AS stt FROM members
                    UNION ALL SELECT SUBSTR(ma_the, -6) FROM lost_cards) t""")) {
            rs.next();
            return String.format("%s-%s-%06d", ISSUER, day.format(DateTimeFormatter.BASIC_ISO_DATE), rs.getInt(1) + 1);
        }
    }

    /** Hội viên có mã đúng bằng maHV (không tìm gần đúng); null nếu không có. */
    public MemberInfo member(String maHV) throws SQLException {
        return findMembers(maHV).stream().filter(m -> m.maHV.equals(maHV)).findFirst().orElse(null);
    }

    /** Mã hội viên của thẻ đã bị vô hiệu (báo mất / đổi thẻ) mang khóa công khai này; null nếu không phải. */
    public String disabledCardOwner(PublicKey key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT ma_hv FROM lost_cards WHERE public_key = ?")) {
            ps.setBytes(1, key.getEncoded());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public int checkInCount(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM checkins WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // ==================== Thống kê ====================

    /** Hạn gói dạng dd/MM/yyyy; trống hoặc sai định dạng thì null. */
    public static LocalDate expiry(String hanGoi) {
        try {
            return LocalDate.parse(hanGoi, DATE);
        } catch (Exception e) {
            return null;
        }
    }

    /** Hội viên còn hạn nhưng hết hạn trong vòng days ngày tới (tính từ today), hạn gần nhất trước. */
    public List<MemberInfo> expiringWithin(int days, LocalDate today) throws SQLException {
        List<MemberInfo> list = new ArrayList<>();
        for (MemberInfo m : findMembers("")) {
            LocalDate e = expiry(m.hanGoi);
            if (e != null && !e.isBefore(today) && !e.isAfter(today.plusDays(days))) list.add(m);
        }
        list.sort((a, b) -> expiry(a.hanGoi).compareTo(expiry(b.hanGoi)));
        return list;
    }

    /** Số liệu cho màn Quản trị; hội viên đã hủy thẻ không tính vào tổng. */
    public Stats stats(LocalDate today) throws SQLException {
        int total = 0, active = 0, expired = 0, lost = 0, broken = 0;
        for (Member m : members("")) {
            if (CANCELLED.equals(m.status())) continue;
            total++;
            LocalDate e = expiry(m.info().hanGoi);
            if (e != null && !e.isBefore(today)) active++;
            else if (e != null) expired++;
            if (LOST.equals(m.status())) lost++;
            else if (BROKEN.equals(m.status())) broken++;
        }
        String day = today.format(DATE);                 // dd/MM/yyyy
        return new Stats(total, active, expired, total - active - expired, lost, broken, expiringWithin(7, today).size(),
                longQuery("SELECT COALESCE(SUM(so_tien), 0) FROM transactions WHERE loai = ?", PAY),
                (int) longQuery("SELECT COUNT(*) FROM checkins WHERE thoi_gian LIKE ?", day + "%"),
                (int) longQuery("SELECT COUNT(*) FROM logs WHERE canh_bao = 1 AND thoi_gian LIKE ?", day + "%"),
                today.equals(LocalDate.now()) ? inside(LocalDateTime.now(), MemberService.MAX_STAY_HOURS) : 0);
    }

    /** Doanh thu theo năm hoặc theo tháng, mới nhất trước; tháng không có giao dịch thì không có dòng. */
    public List<Revenue> revenue(boolean byYear) throws SQLException {
        String period = byYear ? "SUBSTR(thoi_gian, 7, 4)" : "SUBSTR(thoi_gian, 4, 7)";   // dd/MM/yyyy HH:mm:ss
        List<Revenue> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT " + period + " AS ky,"
                + " SUM(CASE WHEN loai = ? THEN so_tien ELSE 0 END), SUM(CASE WHEN loai = ? THEN 1 ELSE 0 END),"
                + " SUM(CASE WHEN loai = ? THEN so_tien ELSE 0 END), SUM(CASE WHEN loai = ? THEN so_tien ELSE 0 END)"
                + " FROM transactions WHERE loai IN (?, ?, ?) GROUP BY " + period)) {
            String[] p = {PAY, PAY, TOPUP, REFUND, PAY, TOPUP, REFUND};
            for (int i = 0; i < p.length; i++) ps.setString(i + 1, p[i]);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(new Revenue(rs.getString(1), rs.getLong(2), rs.getInt(3), rs.getLong(4), rs.getLong(5)));
            }
        }
        // "MM/yyyy" so theo năm trước rồi tới tháng
        list.sort(java.util.Comparator.comparing((Revenue r) -> byYear ? r.period() : r.period().substring(3) + r.period()).reversed());
        return list;
    }

    private long longQuery(String sql, String... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setString(i + 1, params[i]);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    // ==================== Thẻ ảo (Đa thẻ) ====================

    public VirtualCard createVirtualCard(String label) throws SQLException {
        String id = java.util.UUID.randomUUID().toString();
        String now = now();
        VirtualCard vc = new VirtualCard(id, label, now);
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO virtual_cards (id, label, ma_hv, state, admin_tries, balance, tx_count, created_at)
                VALUES (?, ?, NULL, 0, 3, 0, 0, ?)""")) {
            ps.setString(1, vc.id);
            ps.setString(2, vc.label);
            ps.setString(3, vc.createdAt);
            ps.executeUpdate();
        }
        return vc;
    }

    public List<VirtualCard> listVirtualCards() throws SQLException {
        List<VirtualCard> list = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM virtual_cards ORDER BY created_at, id")) {
            while (rs.next()) list.add(readVirtualCard(rs));
        }
        return list;
    }

    public VirtualCard getVirtualCard(String id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM virtual_cards WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readVirtualCard(rs) : null;
            }
        }
    }

    /** Hội viên được cấp lại thẻ ảo thì có cả thẻ cũ lẫn thẻ mới: ưu tiên thẻ có khóa đang đăng ký trong members. */
    public VirtualCard virtualCardByMember(String maHV) throws SQLException {
        if (maHV == null) return null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM virtual_cards WHERE ma_hv = ?"
                + " ORDER BY CASE WHEN rsa_pub = (SELECT public_key FROM members WHERE members.ma_hv = virtual_cards.ma_hv) THEN 0 ELSE 1 END")) {
            ps.setString(1, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readVirtualCard(rs) : null;
            }
        }
    }

    public void deleteVirtualCardsByMember(String maHV) throws SQLException {
        if (maHV == null) return;
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM virtual_cards WHERE ma_hv = ?")) {
            ps.setString(1, maHV);
            ps.executeUpdate();
        }
    }

    public PublicKey virtualPublicKey(String maHV) throws SQLException {
        VirtualCard vc = virtualCardByMember(maHV);
        if (vc == null || vc.rsaPub == null) return null;
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(vc.rsaPub));
        } catch (GeneralSecurityException e) {
            throw new SQLException("Khóa công khai thẻ ảo không hợp lệ", e);
        }
    }

    public String virtualMemberByKey(PublicKey key) throws SQLException {
        if (key == null) return null;
        byte[] enc = key.getEncoded();
        try (PreparedStatement ps = conn.prepareStatement("SELECT ma_hv, rsa_pub FROM virtual_cards WHERE ma_hv IS NOT NULL")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (Arrays.equals(enc, rs.getBytes("rsa_pub"))) return rs.getString("ma_hv");
                }
            }
        }
        return null;
    }

    public void saveVirtualCard(VirtualCard vc) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE virtual_cards
                SET label = ?, ma_hv = ?, state = ?, pin_left = ?, admin_tries = ?,
                    user_pin_hash = ?, admin_pin_hash = ?, info_bytes = ?, photo_bytes = ?,
                    balance = ?, tx_count = ?, rsa_pub = ?, rsa_priv = ?, ma_the = ?, must_change = ?
                WHERE id = ?""")) {
            ps.setString(1, vc.label);
            ps.setString(2, vc.maHV);
            ps.setInt(3, vc.state);
            ps.setInt(4, vc.pinTries);
            ps.setInt(5, vc.adminTries);
            ps.setBytes(6, vc.userPinHash);
            ps.setBytes(7, vc.adminPinHash);
            ps.setBytes(8, vc.infoBytes);
            ps.setBytes(9, vc.photoBytes);
            ps.setLong(10, vc.balance);
            ps.setLong(11, vc.txCount);
            ps.setBytes(12, vc.rsaPub);
            ps.setBytes(13, vc.rsaPriv);
            ps.setString(14, vc.cardId);
            ps.setInt(15, vc.mustChangePin ? 1 : 0);
            ps.setString(16, vc.id);
            ps.executeUpdate();
        }
    }

    public void deleteVirtualCard(String id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM virtual_cards WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        }
    }

    private static VirtualCard readVirtualCard(ResultSet rs) throws SQLException {
        VirtualCard vc = new VirtualCard(rs.getString("id"), rs.getString("label"), rs.getString("created_at"));
        vc.maHV = rs.getString("ma_hv");
        vc.state = rs.getInt("state");
        vc.pinTries = rs.getInt("pin_left");
        vc.adminTries = rs.getInt("admin_tries");
        vc.userPinHash = rs.getBytes("user_pin_hash");
        vc.adminPinHash = rs.getBytes("admin_pin_hash");
        vc.cardId = rs.getString("ma_the");
        vc.mustChangePin = rs.getInt("must_change") == 1;
        vc.infoBytes = rs.getBytes("info_bytes");
        vc.photoBytes = rs.getBytes("photo_bytes");
        vc.balance = rs.getLong("balance");
        vc.txCount = rs.getLong("tx_count");
        vc.rsaPub = rs.getBytes("rsa_pub");
        vc.rsaPriv = rs.getBytes("rsa_priv");
        return vc;
    }

    private static String now() {
        return LocalDateTime.now().format(TIME);
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }

    /** Giao dịch mới nhất của thẻ hiện tại, kèm nonce và chữ ký để kiểm tra lại. */
    record SignedTx(String type, long amount, long balance, long txCount, byte[] nonce, byte[] signature) {
    }

    /** null nếu thẻ hiện tại chưa có giao dịch. */
    SignedTx lastSignedTx(String maHV) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT loai, so_tien, so_du_sau, so_giao_dich, nonce, chu_ky FROM transactions
                WHERE ma_hv = ? AND the_so = (SELECT the_so FROM members WHERE ma_hv = ?)
                ORDER BY so_giao_dich DESC LIMIT 1""")) {
            ps.setString(1, maHV);
            ps.setString(2, maHV);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new SignedTx(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                        rs.getBytes(5), rs.getBytes(6)) : null;
            }
        }
    }
}
