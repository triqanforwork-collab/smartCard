package gym.desktop;

import javax.smartcardio.CardException;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.function.UnaryOperator;

/**
 * Nghiệp vụ hội viên: phát hành thẻ, đăng nhập (kiểm tra thẻ thật bằng RSA, thẻ đã báo mất),
 * đối chiếu số dư, sửa thông tin, đổi PIN, mở khóa, đặt lại PIN, cấp lại thẻ, check-in.
 * Mỗi thao tác làm trên thẻ trước, rồi ghi CSDL và nhật ký.
 */
public class MemberService {
    /** Câu báo lỗi khi PIN Admin không khớp bản băm trong CSDL (chưa gửi xuống thẻ, thẻ không bị trừ lượt thử). */
    public static final String WRONG_ADMIN_PIN = "PIN Admin không đúng";
    /** PIN của mọi thẻ mới phát hành / cấp lại. Thẻ tự đánh dấu PIN do quầy đặt và đòi đổi trước khi dùng (GET_STATUS, SW 6911). */
    public static final String DEFAULT_PIN = "1111";

    private final CardService card;
    private final Database db;
    static final SecureRandom RANDOM = new SecureRandom();

    public MemberService(CardService card, Database db) {
        this.card = card;
        this.db = db;
    }

    /**
     * Phát hành thẻ mới: khởi tạo thẻ, ghi ảnh, lưu hội viên, mã thẻ và khóa công khai RSA của thẻ vào CSDL.
     * Xong thì thẻ đang ở trạng thái đã nhập PIN nhưng còn phải đổi PIN. Trả về mã thẻ.
     */
    public String issueCard(String pin, String adminPin, MemberInfo info, byte[] photo)
            throws CardException, CardService.CardError, SQLException {
        if (db.memberExists(info.maHV)) {
            throw new CardService.CardError(0, "Mã hội viên " + info.maHV + " đã có trong CSDL");
        }
        prepareAdminPin(null, adminPin, null);
        String cardId = db.nextCardId(LocalDate.now());
        card.init(pin, adminPin, cardId, info);
        card.verifyPin(pin);
        if (photo != null && photo.length > 0) card.setPhoto(photo);
        db.addMember(info, card.getPublicKey(), cardId);
        db.log(info.maHV, "Phát hành thẻ", info.hoTen + ", mã thẻ " + cardId, false);
        if (!card.isVirtual()) {
            saveVirtualBackup(pin, adminPin, cardId, info, photo);
        }
        return cardId;
    }

    /**
     * Đăng nhập: nhập PIN, đọc thông tin, rồi kiểm tra thẻ:
     * thẻ đã báo mất bị từ chối; thẻ thật phải ký đúng nonce (AUTH) bằng khóa khớp khóa công khai trong CSDL.
     */
    public MemberInfo login(String pin) throws CardException, CardService.CardError, SQLException {
        card.verifyPin(pin);
        MemberInfo info = card.getInfo();
        PublicKey key = expectedPublicKey(info.maHV);
        if (key == null) {
            db.log(info.maHV, "Thẻ chưa đăng ký", "Thẻ mang mã " + info.maHV + " không có trong CSDL", true);
            throw new CardService.CardError(0, "Thẻ của " + info.maHV + " chưa được đăng ký trong CSDL phòng gym");
        }
        if (isCardDisabled(info.maHV)) {
            db.log(info.maHV, "Dùng thẻ đã báo mất", "Thẻ bị từ chối", true);
            card.disconnect();
            throw new CardService.CardError(0, "Thẻ này đã bị vô hiệu (báo mất, đổi thẻ hoặc đã hủy), không sử dụng được. Liên hệ quầy để được cấp lại thẻ.");
        }
        byte[] nonce = nonce();
        if (!verify(key, CardService.authData(nonce), card.auth(nonce))) {
            db.log(info.maHV, "Phát hiện thẻ giả", "Chữ ký AUTH không khớp khóa công khai đã đăng ký", true);
            card.disconnect();
            throw new CardService.CardError(0, "Thẻ không hợp lệ: chữ ký không khớp khóa công khai đã đăng ký (thẻ giả?)");
        }
        return info;
    }

    private PublicKey expectedPublicKey(String maHV) throws SQLException {
        return card.isVirtual() ? db.virtualPublicKey(maHV) : db.publicKey(maHV);
    }

    private boolean isCardDisabled(String maHV) throws CardException, CardService.CardError, SQLException {
        if (card.isVirtual()) {
            String st = db.memberStatus(maHV);
            return st != null && !Database.ACTIVE.equals(st);
        }
        return db.isLostCard(maHV, card.getPublicKey());
    }

    /**
     * Đối chiếu số dư và số giao dịch trên thẻ với CSDL (thẻ phải đang đăng nhập).
     * Khớp thì trả null; lệch thì ghi nhật ký cảnh báo và trả câu cảnh báo.
     */
    public String reconcile(String maHV) throws CardException, CardService.CardError, SQLException {
        CardService.Balance onCard = card.getBalance();
        Database.Expected inDb = db.expected(maHV);
        if (onCard.balance() == inDb.balance() && onCard.txCount() == inDb.txCount()) return null;
        String msg = String.format("Số dư trên thẻ %s (giao dịch số %d) khác với CSDL %s (giao dịch số %d). "
                        + "Có giao dịch không được ghi nhận hoặc thẻ đã bị can thiệp.",
                Money.vnd(onCard.balance()), onCard.txCount(), Money.vnd(inDb.balance()), inDb.txCount());
        db.log(maHV, "Số dư lệch", msg, true);
        return msg;
    }

    /** Sửa thông tin trên thẻ và cập nhật bản sao trong CSDL. Mã hội viên không đổi. */
    public void updateInfo(MemberInfo info) throws CardException, CardService.CardError, SQLException {
        card.updateInfo(info);
        db.updateMember(info);
        db.log(info.maHV, "Sửa thông tin", null, false);
        updateVirtual(info.maHV, vc -> {
            vc.infoBytes = info.toBytes();
            vc.label = info.maHV + " – " + info.hoTen;
        });
    }

    public void changePin(String maHV, String oldPin, String newPin) throws CardException, CardService.CardError {
        card.changePin(oldPin, newPin);
        db.log(maHV, "Đổi PIN", null, false);
        try {
            updateVirtual(maHV, vc -> vc.setUserPin(newPin, false));
        } catch (SQLException ignored) {
        }
    }

    /**
     * Kiểm tra PIN Admin với bản băm trong CSDL TRƯỚC khi gửi xuống thẻ: sai thì báo lỗi ngay, thẻ không bị trừ lượt thử.
     * Nếu thẻ của hội viên còn mang PIN Admin phiên bản cũ (Admin đã đổi PIN sau khi phát hành thẻ) thì hỏi PIN cũ
     * qua askOldPin rồi đổi PIN Admin trên thẻ sang PIN hiện tại (lệnh CHANGE_ADMIN_PIN).
     * maHV = null: thẻ trắng (phát hành, cấp lại), chỉ kiểm tra PIN.
     */
    public void prepareAdminPin(String maHV, String adminPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        int cur = db.adminPinVersion();
        if (cur == 0) {
            throw new CardService.CardError(0, "Chưa đặt PIN Admin của phòng gym (Quản trị → Đổi PIN Admin)");
        }
        if (!db.checkAdminPin(adminPin, cur)) {
            db.log(maHV, "Sai PIN Admin", "Bị chặn trước khi gửi xuống thẻ", true);
            throw new CardService.CardError(0, WRONG_ADMIN_PIN);
        }
        int ver = maHV == null ? cur : db.memberAdminPinVersion(maHV);
        if (ver >= cur) return;
        String old = askOldPin == null ? null : askOldPin.apply("Thẻ của " + maHV + " được phát hành trước lần đổi PIN Admin gần nhất "
                + "nên còn dùng PIN Admin cũ.\nNhập PIN Admin cũ để cập nhật thẻ sang PIN Admin hiện tại:");
        if (old == null || old.isBlank()) {
            throw new CardService.CardError(0, "Thẻ của " + maHV + " còn dùng PIN Admin cũ. Không nhớ PIN cũ thì dùng "
                    + "Đổi thẻ (thẻ hỏng / khóa PIN Admin) ở Danh sách hội viên.");
        }
        if (!db.checkAdminPin(old, ver)) {
            db.log(maHV, "Sai PIN Admin cũ", "Phiên bản " + ver + ", bị chặn trước khi gửi xuống thẻ", true);
            throw new CardService.CardError(0, "PIN Admin cũ không đúng");
        }
        card.changeAdminPin(old, adminPin);
        db.setMemberAdminPinVersion(maHV, cur);
        db.log(maHV, "Cập nhật PIN Admin trên thẻ", "Phiên bản " + ver + " → " + cur, false);
        updateVirtual(maHV, vc -> vc.setAdminPin(adminPin));
    }

    /** Mã hội viên của thẻ đang cắm, tra theo khóa công khai (không cần PIN hội viên). */
    /** Mã hội viên chủ thẻ đang cắm, tra theo khóa công khai (không cần PIN, thẻ đang khóa vẫn đọc được); null nếu không có trong CSDL. */
    public String cardOwner() throws CardException, CardService.CardError, SQLException {
        PublicKey key = card.getPublicKey();
        return card.isVirtual() ? db.virtualMemberByKey(key) : db.memberByKey(key);
    }

    /** Admin mở khóa thẻ bằng PIN Admin (thẻ đang khóa nên tra hội viên theo khóa công khai của thẻ). */
    public void unblock(String adminPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        String maHV = cardOwner();
        prepareAdminPin(maHV, adminPin, askOldPin);
        try {
            card.unblock(adminPin);
            db.log(maHV, "Mở khóa thẻ", null, false);
            updateVirtual(maHV, vc -> {
                vc.pinTries = CardService.USER_PIN_LIMIT;
                vc.state = CardService.STATE_READY;
            });
        } catch (CardService.CardError e) {
            db.log(maHV, "Mở khóa thẻ thất bại", e.getMessage(), true);
            throw e;
        }
    }

    /** Admin đặt lại PIN cho hội viên quên PIN; hội viên phải đổi PIN này ở lần đăng nhập kế tiếp. */
    public void resetPin(String adminPin, String newPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        String maHV = cardOwner();
        prepareAdminPin(maHV, adminPin, askOldPin);
        try {
            card.resetPin(adminPin, newPin);
            db.log(maHV, "Đặt lại PIN", null, false);
            updateVirtual(maHV, vc -> vc.setUserPin(newPin, true));
        } catch (CardService.CardError e) {
            db.log(maHV, "Đặt lại PIN thất bại", e.getMessage(), true);
            throw e;
        }
    }

    /**
     * Cấp lại thẻ cho hội viên đã báo mất thẻ hoặc thẻ hỏng: khởi tạo thẻ trắng với thông tin cũ, thay khóa công khai trong CSDL,
     * rồi nạp vào thẻ mới đúng số dư CSDL ghi nhận cho thẻ cũ (giao dịch "Chuyển số dư", có chữ ký RSA).
     * Trả về mã thẻ mới.
     */
    public String reissueCard(String pin, String adminPin, MemberInfo info, byte[] photo)
            throws CardException, CardService.CardError, SQLException {
        String status = db.memberStatus(info.maHV);
        if (status == null || Database.ACTIVE.equals(status)) {
            throw new CardService.CardError(0, "Chỉ cấp lại thẻ cho hội viên đã báo mất thẻ, thẻ hỏng hoặc đã hủy thẻ");
        }
        boolean rejoin = Database.CANCELLED.equals(status);
        prepareAdminPin(null, adminPin, null);
        long oldBalance = rejoin ? 0 : verifiedBalance(info.maHV);   // đã hủy thẻ: số dư cũ đã hoàn tiền mặt
        String cardId = db.nextCardId(LocalDate.now());
        card.init(pin, adminPin, cardId, info);
        card.verifyPin(pin);
        if (photo != null && photo.length > 0) card.setPhoto(photo);
        db.reissue(info, card.getPublicKey(), cardId);
        if (!card.isVirtual()) {
            saveVirtualBackup(pin, adminPin, cardId, info, photo);
        }
        if (oldBalance > 0) {
            new WalletService(card, db).deposit(info.maHV, oldBalance, adminPin, Database.TRANSFER, "Chuyển số dư từ thẻ đã báo mất");
        }
        db.log(info.maHV, rejoin ? "Đăng ký lại" : "Cấp lại thẻ", rejoin ? "Thẻ mới " + cardId : "Chuyển số dư " + Money.vnd(oldBalance) + " sang thẻ mới " + cardId, false);
        return cardId;
    }

    /**
     * Hủy thẻ khi hội viên không tập nữa (không cần cắm thẻ, thẻ mất vẫn hủy được): đòi PIN Admin vì có hoàn tiền,
     * vô hiệu thẻ, bỏ gói tập còn lại. Trả về số dư (nghìn đồng, theo CSDL) mà quầy phải hoàn tiền mặt.
     */
    public long cancel(String maHV, String adminPin) throws SQLException {
        MemberInfo m = db.member(maHV);
        if (m == null) throw new IllegalArgumentException("Không có hội viên " + maHV);
        if (Database.CANCELLED.equals(db.memberStatus(maHV))) throw new IllegalStateException(maHV + " đã hủy thẻ trước đó");
        if (!db.checkAdminPin(adminPin, db.adminPinVersion())) {
            db.log(maHV, "Hủy thẻ thất bại", WRONG_ADMIN_PIN, true);
            throw new IllegalArgumentException(WRONG_ADMIN_PIN);
        }
        long refund = verifiedBalance(maHV);
        db.cancelMember(maHV, refund);
        boolean hasPackage = Database.expiry(m.hanGoi) != null;
        db.log(maHV, "Hủy thẻ", "Hoàn số dư " + Money.vnd(refund)
                + (hasPackage ? ", dừng " + m.goiTap + " (hạn " + m.hanGoi + ")" : ""), false);
        card.notifyVirtualChanged();
        return refund;
    }

    /**
     * Số dư theo CSDL, chỉ trả về khi chữ ký của giao dịch mới nhất còn khớp (chưa có giao dịch thì 0). Dùng khi phải chi tiền
     * theo CSDL mà không có thẻ để đối chiếu (cấp lại, hủy thẻ): ai sửa số tiền hay số dư trong CSDL thì không ký lại được.
     * ponytail: không phát hiện được việc xóa hẳn dòng mới nhất, thay khóa công khai, hoặc ký bằng khóa riêng của thẻ ảo
     * (nằm trong CSDL); muốn chặn thì phải lưu bản sao giao dịch ở ngoài CSDL này.
     */
    private long verifiedBalance(String maHV) throws SQLException {
        Database.SignedTx t = db.lastSignedTx(maHV);
        if (t == null) return 0;
        byte[] data = CardService.txData(Database.PAY.equals(t.type()), t.amount(), t.nonce(), t.balance(), t.txCount());
        // Hội viên có thể giao dịch bằng thẻ thật hoặc bản thẻ ảo của thẻ đó, mỗi bản một khóa
        for (PublicKey key : new PublicKey[]{db.publicKey(maHV), db.virtualPublicKey(maHV)}) {
            if (key != null && verify(key, data, t.signature())) return t.balance();
        }
        db.log(maHV, "Giao dịch trong CSDL bị sửa", "Giao dịch số " + t.txCount() + " (" + t.type() + " " + Money.vnd(t.amount())
                + ", số dư " + Money.vnd(t.balance()) + ") không khớp chữ ký của thẻ", true);
        throw new IllegalStateException("Giao dịch mới nhất của " + maHV + " trong CSDL không khớp chữ ký của thẻ, có thể đã bị sửa."
                + "\nKhông chuyển hay hoàn số dư. Kiểm tra lại giao dịch của hội viên này trước.");
    }

    /** Kết quả một lần quẹt thẻ ở quầy: vào (checkIn = true, kèm số ngày còn lại) hoặc ra (kèm thời gian tập). */
    public record Swipe(MemberInfo member, boolean checkIn, long daysLeft, Duration stayed) {
    }

    /** Gói còn từ chừng này ngày trở xuống thì báo sắp hết gói khi check-in. */
    public static final int REMIND_DAYS = 7;
    /** Lượt vào quá chừng này giờ (hoặc sang ngày khác) mà chưa check-out thì coi như quên check-out, tự đóng. */
    public static final int MAX_STAY_HOURS = 6;
    /** Hai lần quẹt cách nhau dưới chừng này thì bỏ qua lần sau (lỡ tay quẹt 2 lần). */
    static final Duration DEBOUNCE = Duration.ofMinutes(1);

    /**
     * Quẹt thẻ ở quầy, không cần PIN (thẻ không phải giải mã dữ liệu, chỉ cần chứng minh là thẻ thật):
     * đọc khóa công khai (GET_PUBKEY) → tra CSDL ra hội viên, chặn thẻ đã vô hiệu → thẻ ký nonce (AUTH) đúng khóa
     * đã đăng ký. Sau đó: đang trong phòng thì check-out; đang ở ngoài thì check-in (gói phải còn hạn).
     * Chống mượn thẻ: người đang trong phòng thì thẻ không check-in thêm được (quẹt lần nữa là check-out).
     */
    public Swipe swipe(LocalDateTime now) throws CardException, CardService.CardError, SQLException {
        if (!card.isInitialized()) throw new IllegalStateException("Thẻ chưa được phát hành");
        PublicKey key = card.getPublicKey();
        String maHV;
        if (card.isVirtual()) {
            maHV = db.virtualMemberByKey(key);
            if (maHV != null) {
                String st = db.memberStatus(maHV);
                if (st != null && !Database.ACTIVE.equals(st)) {
                    db.log(maHV, "Dùng thẻ đã báo mất", "Check-in bị từ chối", true);
                    throw new IllegalStateException("Thẻ này đã bị vô hiệu (báo mất, đổi thẻ hoặc đã hủy). Mời ra quầy.");
                }
            }
        } else {
            String disabled = db.disabledCardOwner(key);
            if (disabled != null) {
                db.log(disabled, "Dùng thẻ đã báo mất", "Check-in bị từ chối", true);
                throw new IllegalStateException("Thẻ này đã bị vô hiệu (báo mất, đổi thẻ hoặc đã hủy). Mời ra quầy.");
            }
            maHV = db.memberByKey(key);
        }
        if (maHV == null) {
            db.log(null, "Thẻ chưa đăng ký", "Check-in bị từ chối", true);
            throw new IllegalStateException("Thẻ chưa được đăng ký tại phòng gym");
        }
        byte[] nonce = nonce();
        if (!verify(key, CardService.authData(nonce), card.auth(nonce))) {
            db.log(maHV, "Phát hiện thẻ giả", "Check-in: chữ ký AUTH không khớp khóa công khai đã đăng ký", true);
            throw new IllegalStateException("Thẻ không hợp lệ (thẻ giả?)");
        }
        MemberInfo m = db.member(maHV);
        String hhmm = "HH:mm";
        Database.Visit v = db.lastVisit(maHV);
        if (v != null && !v.closed()) {   // đang trong phòng
            Duration stay = Duration.between(v.in(), now);
            if (!stay.isNegative() && stay.compareTo(DEBOUNCE) < 0) {
                throw new IllegalStateException(m.hoTen + " vừa check-in lúc " + v.in().format(DateTimeFormatter.ofPattern(hhmm)));
            }
            if (stay.toHours() < MAX_STAY_HOURS && v.in().toLocalDate().equals(now.toLocalDate())) {
                db.checkOut(v.id(), now);
                db.log(maHV, "Check-out", "Tập " + stay.toMinutes() + " phút", false);
                return new Swipe(m, false, 0, stay);
            }
            db.checkOut(v.id(), null);   // quên check-out: đóng lượt cũ, lần quẹt này tính là check-in mới
            db.log(maHV, "Quên check-out", "Lượt vào lúc " + v.in().format(Database.TIME) + " được đóng tự động", false);
        } else if (v != null && v.out() != null && !now.isBefore(v.out()) && Duration.between(v.out(), now).compareTo(DEBOUNCE) < 0) {
            throw new IllegalStateException(m.hoTen + " vừa check-out lúc " + v.out().format(DateTimeFormatter.ofPattern(hhmm)));
        }
        LocalDate today = now.toLocalDate();
        LocalDate e = Database.expiry(m.hanGoi);
        if (e == null || e.isBefore(today)) {
            db.log(maHV, "Check-in bị từ chối", e == null ? "Chưa có gói tập" : "Gói hết hạn ngày " + m.hanGoi, false);
            throw new IllegalStateException(e == null ? m.hoTen + " chưa có gói tập. Mời mua gói."
                    : "Gói của " + m.hoTen + " đã hết hạn ngày " + m.hanGoi + ". Mời mua gói mới.");
        }
        db.addCheckIn(maHV, now);
        db.log(maHV, "Check-in", null, false);
        return new Swipe(m, true, ChronoUnit.DAYS.between(today, e), Duration.ZERO);
    }

    static byte[] nonce() {
        byte[] n = new byte[CardService.NONCE_LEN];
        RANDOM.nextBytes(n);
        return n;
    }

    /** Kiểm tra chữ ký RSA PKCS#1 kèm SHA-1 (khớp Signature.ALG_RSA_SHA_PKCS1 trên thẻ). */
    static boolean verify(PublicKey key, byte[] data, byte[] signature) {
        try {
            Signature v = Signature.getInstance("SHA1withRSA");
            v.initVerify(key);
            v.update(data);
            return v.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    /**
     * Lưu bản mô phỏng của thẻ vừa khởi tạo trên JCIDE vào bảng virtual_cards để dùng lại ở Khay đa thẻ.
     * Bản này có cặp khóa RSA riêng (khóa riêng của thẻ thật không lấy ra được), PIN chỉ lưu dạng băm.
     */
    private void saveVirtualBackup(String pin, String adminPin, String cardId, MemberInfo info, byte[] photo)
            throws SQLException {
        db.deleteVirtualCardsByMember(info.maHV);
        VirtualCard vc = db.createVirtualCard(info.maHV + " – " + info.hoTen);
        vc.maHV = info.maHV;
        vc.cardId = cardId;
        vc.setUserPin(pin, true);
        vc.setAdminPin(adminPin);
        vc.infoBytes = info.toBytes();
        vc.photoBytes = photo == null ? new byte[0] : photo.clone();
        try {
            var kpg = java.security.KeyPairGenerator.getInstance("RSA");
            kpg.initialize(1024);
            var kp = kpg.generateKeyPair();
            vc.rsaPub = kp.getPublic().getEncoded();
            vc.rsaPriv = kp.getPrivate().getEncoded();
        } catch (GeneralSecurityException e) {
            throw new SQLException("Không sinh được khóa sao lưu thẻ ảo", e);
        }
        db.saveVirtualCard(vc);
        card.notifyVirtualChanged();
    }

    /** Cập nhật bản sao thẻ trong virtual_cards khi thao tác trên JCIDE (nếu có). */
    void updateVirtual(String maHV, java.util.function.Consumer<VirtualCard> updater) throws SQLException {
        if (card.isVirtual() || maHV == null) return;
        VirtualCard vc = db.virtualCardByMember(maHV);
        if (vc == null) return;
        updater.accept(vc);
        db.saveVirtualCard(vc);
        card.notifyVirtualChanged();
    }
}
