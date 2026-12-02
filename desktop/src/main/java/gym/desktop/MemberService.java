package gym.desktop;

import javax.smartcardio.CardException;
import java.sql.SQLException;
import java.util.function.UnaryOperator;

/**
 * Nghiệp vụ hội viên (bản báo cáo lần 1): phát hành thẻ, đăng nhập bằng PIN, sửa thông tin, đổi PIN,
 * mở khóa / đặt lại PIN, cấp lại thẻ. Mỗi thao tác làm trên thẻ trước, rồi ghi CSDL và nhật ký.
 * Lần 2 sẽ thêm: xác thực thẻ thật bằng chữ ký RSA, ví và giao dịch có chữ ký.
 */
public class MemberService {
    private final CardService card;
    private final Database db;
    /** Lượt vào quá chừng này giờ mà chưa check-out thì coi như quên check-out (dùng ở Database, check-in làm ở lần sau). */
    public static final int MAX_STAY_HOURS = 6;

    public MemberService(CardService card, Database db) {
        this.card = card;
        this.db = db;
    }

    /** Phát hành thẻ mới: khởi tạo thẻ (đặt PIN, PIN Admin, ghi thông tin), ghi ảnh, lưu hội viên vào CSDL. */
    public void issueCard(String pin, String adminPin, MemberInfo info, byte[] photo)
            throws CardException, CardService.CardError, SQLException {
        if (db.memberExists(info.maHV)) {
            throw new CardService.CardError(0, "Mã hội viên " + info.maHV + " đã có trong CSDL");
        }
        prepareAdminPin(null, adminPin, null);
        card.init(pin, adminPin, info);
        card.verifyPin(pin);
        if (photo != null && photo.length > 0) card.setPhoto(photo);
        db.addMember(info);
        db.log(info.maHV, "Phát hành thẻ", info.hoTen, false);
    }

    /** Đăng nhập: thẻ kiểm tra PIN, đọc thông tin, rồi đối chiếu CSDL (hội viên phải có, thẻ không bị báo mất). */
    public MemberInfo login(String pin) throws CardException, CardService.CardError, SQLException {
        card.verifyPin(pin);
        MemberInfo info = card.getInfo();
        String status = db.memberStatus(info.maHV);
        if (status == null) {
            db.log(info.maHV, "Thẻ chưa đăng ký", "Thẻ mang mã " + info.maHV + " không có trong CSDL", true);
            throw new CardService.CardError(0, "Thẻ của " + info.maHV + " chưa được đăng ký trong CSDL phòng gym");
        }
        if (Database.LOST.equals(status) || Database.BROKEN.equals(status)) {
            db.log(info.maHV, "Dùng thẻ đã báo mất", "Thẻ bị từ chối", true);
            card.disconnect();
            throw new CardService.CardError(0, "Thẻ này đã bị vô hiệu (báo mất hoặc đã đổi thẻ), không sử dụng được. Liên hệ quầy để được cấp lại thẻ.");
        }
        return info;
    }

    /** Sửa thông tin trên thẻ và cập nhật bản sao trong CSDL. Mã hội viên không đổi. */
    public void updateInfo(MemberInfo info) throws CardException, CardService.CardError, SQLException {
        card.updateInfo(info);
        db.updateMember(info);
        db.log(info.maHV, "Sửa thông tin", null, false);
    }

    public void changePin(String maHV, String oldPin, String newPin) throws CardException, CardService.CardError {
        card.changePin(oldPin, newPin);
        db.log(maHV, "Đổi PIN", null, false);
    }

    /**
     * Kiểm tra PIN Admin với bản băm trong CSDL TRƯỚC khi gửi xuống thẻ: sai thì báo lỗi ngay, thẻ không bị trừ lượt thử.
     * Nếu thẻ của hội viên còn mang PIN Admin phiên bản cũ (Admin đã đổi PIN sau khi phát hành thẻ) thì hỏi PIN cũ
     * qua askOldPin rồi đổi PIN Admin trên thẻ sang PIN hiện tại (lệnh CHANGE_ADMIN_PIN).
     * maHV = null: không biết thẻ của ai (thẻ trắng, thẻ đang khóa), chỉ kiểm tra PIN.
     */
    public void prepareAdminPin(String maHV, String adminPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        int cur = db.adminPinVersion();
        if (cur == 0) {
            throw new CardService.CardError(0, "Chưa đặt PIN Admin của phòng gym (Quản trị → Đổi PIN Admin)");
        }
        if (!db.checkAdminPin(adminPin, cur)) {
            db.log(maHV, "Sai PIN Admin", "Bị chặn trước khi gửi xuống thẻ", true);
            throw new CardService.CardError(0, "PIN Admin không đúng (thẻ không bị trừ lượt thử)");
        }
        int ver = maHV == null ? cur : db.memberAdminPinVersion(maHV);
        if (ver >= cur) return;
        String old = askOldPin == null ? null : askOldPin.apply("Thẻ của " + maHV + " được phát hành trước lần đổi PIN Admin gần nhất "
                + "nên còn dùng PIN Admin cũ.\nNhập PIN Admin cũ để cập nhật thẻ sang PIN Admin hiện tại:");
        if (old == null || old.isBlank()) {
            throw new CardService.CardError(0, "Thẻ của " + maHV + " còn dùng PIN Admin cũ.");
        }
        if (!db.checkAdminPin(old, ver)) {
            db.log(maHV, "Sai PIN Admin cũ", "Phiên bản " + ver + ", bị chặn trước khi gửi xuống thẻ", true);
            throw new CardService.CardError(0, "PIN Admin cũ không đúng (thẻ không bị trừ lượt thử)");
        }
        card.changeAdminPin(old, adminPin);
        db.setMemberAdminPinVersion(maHV, cur);
        db.log(maHV, "Cập nhật PIN Admin trên thẻ", "Phiên bản " + ver + " → " + cur, false);
    }

    /**
     * Admin mở khóa thẻ bị khóa do nhập sai PIN 3 lần (PIN hội viên giữ nguyên).
     * Thẻ đang khóa nên chưa đọc được thông tin để biết thẻ của ai: nhật ký ghi không kèm mã hội viên.
     */
    public void unblock(String adminPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        prepareAdminPin(null, adminPin, askOldPin);
        try {
            card.unblock(adminPin);
            db.log(null, "Mở khóa thẻ", null, false);
        } catch (CardService.CardError e) {
            db.log(null, "Mở khóa thẻ thất bại", e.getMessage(), true);
            throw e;
        }
    }

    /** Admin đặt lại PIN cho hội viên quên PIN. */
    public void resetPin(String adminPin, String newPin, UnaryOperator<String> askOldPin)
            throws CardException, CardService.CardError, SQLException {
        prepareAdminPin(null, adminPin, askOldPin);
        try {
            card.resetPin(adminPin, newPin);
            db.log(null, "Đặt lại PIN", null, false);
        } catch (CardService.CardError e) {
            db.log(null, "Đặt lại PIN thất bại", e.getMessage(), true);
            throw e;
        }
    }

    /** Cấp lại thẻ cho hội viên đã báo mất thẻ hoặc thẻ hỏng: khởi tạo thẻ trắng với thông tin cũ. */
    public void reissueCard(String pin, String adminPin, MemberInfo info, byte[] photo)
            throws CardException, CardService.CardError, SQLException {
        String status = db.memberStatus(info.maHV);
        if (!Database.LOST.equals(status) && !Database.BROKEN.equals(status)) {
            throw new CardService.CardError(0, "Chỉ cấp lại thẻ cho hội viên đã báo mất thẻ hoặc thẻ hỏng");
        }
        prepareAdminPin(null, adminPin, null);
        card.init(pin, adminPin, info);
        card.verifyPin(pin);
        if (photo != null && photo.length > 0) card.setPhoto(photo);
        db.reissue(info);
        db.log(info.maHV, "Cấp lại thẻ", null, false);
    }
}
