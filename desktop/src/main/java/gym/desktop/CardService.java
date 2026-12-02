package gym.desktop;

import javax.smartcardio.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mọi giao tiếp với thẻ đi qua lớp này. Giao diện KHÔNG tự dựng APDU.
 * Hằng số PHẢI KHỚP applet/src/gym/GymApplet.java và docs/APDU.md.
 * Bản báo cáo lần 1: chỉ có PIN, thông tin và ảnh (chưa có ví, chưa có RSA).
 */
public class CardService {

    // ===== Lệnh APDU =====
    static final byte[] APPLET_AID = {0x47, 0x59, 0x4D, 0x43, 0x41, 0x52, 0x44, 0x01};
    static final int CLA = 0xB0;
    static final int INS_GET_STATUS = 0x01, INS_INIT = 0x10,
            INS_VERIFY_PIN = 0x20, INS_CHANGE_PIN = 0x21, INS_UNBLOCK = 0x22, INS_RESET_PIN = 0x23, INS_CHANGE_ADMIN_PIN = 0x24,
            INS_GET_INFO = 0x30, INS_UPDATE_INFO = 0x31, INS_GET_PHOTO = 0x32, INS_SET_PHOTO = 0x33;
    public static final int PHOTO_CHUNK = 240, MAX_PHOTO = 10240;

    /** Trạng thái thẻ trong GET_STATUS. */
    public static final int STATE_BLANK = 0, STATE_READY = 1, STATE_BLOCKED = 2;

    private Card card;
    private CardChannel channel;

    /** Tên các đầu đọc đang có (đầu đọc ảo của JCIDE chỉ xuất hiện khi JCIDE đang Run). */
    public static List<String> readers() {
        List<String> names = new ArrayList<>();
        try {
            for (CardTerminal t : TerminalFactory.getDefault().terminals().list()) names.add(t.getName());
        } catch (CardException e) {
            // Windows báo lỗi khi không có đầu đọc nào: coi như danh sách rỗng
        }
        return names;
    }

    /** Kết nối đầu đọc và SELECT applet. */
    public void connect(String readerName) throws CardException, CardError {
        disconnect();
        CardTerminal t = TerminalFactory.getDefault().terminals().getTerminal(readerName);
        if (t == null) throw new CardError(0, "Không tìm thấy đầu đọc " + readerName);
        card = t.connect("*");
        channel = card.getBasicChannel();
        check(channel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID)));
    }

    public boolean isConnected() {
        return channel != null;
    }

    public void disconnect() {
        try {
            if (card != null) card.disconnect(false);
        } catch (CardException ignored) {
        }
        card = null;
        channel = null;
    }

    /** Gửi 1 lệnh tới applet. le = số byte muốn nhận (0 nếu không cần). SW khác 9000 thì ném CardError. */
    byte[] send(int ins, int p1, int p2, byte[] data, int le) throws CardException, CardError {
        if (channel == null) throw new CardError(0, "Chưa kết nối thẻ");
        CommandAPDU c = data == null || data.length == 0
                ? new CommandAPDU(CLA, ins, p1, p2, le)
                : new CommandAPDU(CLA, ins, p1, p2, data, le);
        ResponseAPDU r = channel.transmit(c);
        check(r);
        return r.getData();
    }

    static void check(ResponseAPDU r) throws CardError {
        int sw = r.getSW();
        if (sw != 0x9000) throw new CardError(sw, message(sw));
    }

    /** Đổi mã SW thành câu thông báo cho người dùng. */
    static String message(int sw) {
        if ((sw & 0xFFF0) == 0x63C0) return "Sai mã PIN, còn " + (sw & 0x0F) + " lần thử";
        switch (sw) {
            case 0x6983: return "Mã PIN đã bị khóa do nhập sai quá 3 lần";
            case 0x6982: return "Chưa nhập mã PIN";
            case 0x6985: return "Thẻ chưa khởi tạo, hoặc đã khởi tạo rồi";
            case 0x6700: return "Dữ liệu gửi xuống thẻ sai độ dài";
            case 0x6A80: return "Dữ liệu không hợp lệ (PIN phải 4–8 chữ số)";
            case 0x6A82: return "Không tìm thấy applet. JCIDE đã Run chưa, AID có đúng không?";
            case 0x6D00: return "Thẻ không hỗ trợ lệnh này";
            case 0x6E00: return "Sai CLA";
            default: return String.format("Thẻ báo lỗi SW = %04X", sw);
        }
    }

    // ==================== Trạng thái, PIN ====================

    public record Status(int state, int triesLeft) {
        public boolean initialized() { return state != STATE_BLANK; }
        public boolean blocked() { return state == STATE_BLOCKED; }
    }

    public Status getStatus() throws CardException, CardError {
        byte[] d = send(INS_GET_STATUS, 0, 0, null, 256);
        return new Status(d[0], d[1]);
    }

    public boolean isInitialized() throws CardException, CardError {
        return getStatus().initialized();
    }

    /** INIT. Data: [độ dài PIN][PIN][độ dài PIN Admin][PIN Admin][thông tin]. */
    public void init(String pin, String adminPin, MemberInfo info) throws CardException, CardError {
        send(INS_INIT, 0, 0, concat(withLength(pin), withLength(adminPin), info.toBytes()), 0);
    }

    public void verifyPin(String pin) throws CardException, CardError {
        send(INS_VERIFY_PIN, 0, 0, ascii(pin), 0);
    }

    /** CHANGE_PIN. Data: [độ dài PIN cũ][PIN cũ][PIN mới]. Xong vẫn đang đăng nhập. */
    public void changePin(String oldPin, String newPin) throws CardException, CardError {
        send(INS_CHANGE_PIN, 0, 0, concat(withLength(oldPin), ascii(newPin)), 0);
    }

    /** UNBLOCK: Admin mở khóa, PIN người dùng giữ nguyên. */
    public void unblock(String adminPin) throws CardException, CardError {
        send(INS_UNBLOCK, 0, 0, ascii(adminPin), 0);
    }

    /** RESET_PIN: Admin đặt PIN mới cho hội viên quên PIN; dữ liệu trên thẻ giữ nguyên. */
    public void resetPin(String adminPin, String newPin) throws CardException, CardError {
        send(INS_RESET_PIN, 0, 0, concat(withLength(adminPin), ascii(newPin)), 0);
    }

    /** Đổi PIN Admin trên thẻ (cần PIN Admin cũ). */
    public void changeAdminPin(String oldAdminPin, String newAdminPin) throws CardException, CardError {
        send(INS_CHANGE_ADMIN_PIN, 0, 0, concat(withLength(oldAdminPin), ascii(newAdminPin)), 0);
    }

    // ==================== Thông tin, ảnh ====================

    public MemberInfo getInfo() throws CardException, CardError {
        return MemberInfo.fromBytes(send(INS_GET_INFO, 0, 0, null, 256));
    }

    public void updateInfo(MemberInfo info) throws CardException, CardError {
        send(INS_UPDATE_INFO, 0, 0, info.toBytes(), 0);
    }

    /** Đọc ảnh theo từng đoạn 240 byte; chưa có ảnh thì trả mảng rỗng. */
    public byte[] getPhoto() throws CardException, CardError {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int off = 0; off < MAX_PHOTO; off += PHOTO_CHUNK) {
            byte[] part = send(INS_GET_PHOTO, off >> 8, off & 0xFF, null, PHOTO_CHUNK);
            out.writeBytes(part);
            if (part.length < PHOTO_CHUNK) break;
        }
        return out.toByteArray();
    }

    /** Ghi ảnh (tối đa 10240 byte) theo từng đoạn 240 byte. */
    public void setPhoto(byte[] jpeg) throws CardException, CardError {
        if (jpeg.length > MAX_PHOTO) throw new CardError(0, "Ảnh quá lớn: " + jpeg.length + " byte, tối đa " + MAX_PHOTO);
        if (jpeg.length == 0) {
            send(INS_SET_PHOTO, 0, 0, null, 0);
            return;
        }
        for (int off = 0; off < jpeg.length; off += PHOTO_CHUNK) {
            byte[] part = Arrays.copyOfRange(jpeg, off, Math.min(jpeg.length, off + PHOTO_CHUNK));
            send(INS_SET_PHOTO, off >> 8, off & 0xFF, part, 0);
        }
    }

    // ==================== Tiện ích ====================

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] withLength(String pin) {
        byte[] p = ascii(pin);
        return concat(new byte[]{(byte) p.length}, p);
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.writeBytes(p);
        return out.toByteArray();
    }

    /** Lỗi từ thẻ. sw = mã phản hồi (0 nếu lỗi phía máy tính). */
    public static class CardError extends Exception {
        public final int sw;

        CardError(int sw, String message) {
            super(message);
            this.sw = sw;
        }
    }
}
