package gym.desktop;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.sql.SQLException;
import java.util.Arrays;

/**
 * Mô phỏng một thẻ thông minh Java Card lưu bền vững trong CSDL (bảng virtual_cards).
 * Thực thi đúng giao thức APDU của GymApplet (PIN, khóa cứng sau 9 lần sai, RSA-1024, ví, ảnh).
 * PIN chỉ lưu dạng băm PBKDF2; thông tin, ảnh và khóa riêng RSA của thẻ ảo không được mã hóa như trên thẻ thật.
 */
public class VirtualCard {
    public final String id;
    public String label;
    public String maHV;
    public int state;
    public int pinTries = CardService.USER_PIN_LIMIT;
    public int adminTries = 3;
    /** Bản băm PIN hội viên và PIN Admin, xem Database.hashPin. */
    byte[] userPinHash, adminPinHash;
    /** Mã thẻ, ví dụ GYM-20261216-000001. */
    public String cardId;
    /** PIN hiện tại do quầy đặt, hội viên chưa đổi. */
    public boolean mustChangePin;
    public byte[] infoBytes;
    public byte[] photoBytes;
    public long balance;
    public long txCount;
    public byte[] rsaPub;
    public byte[] rsaPriv;
    public String createdAt;

    private transient boolean pinVerified;

    public VirtualCard(String id, String label, String createdAt) {
        this.id = id;
        this.label = label;
        this.createdAt = createdAt;
        this.state = CardService.STATE_BLANK;
    }

    /** Đặt PIN hội viên. byDesk = true: PIN do quầy đặt, hội viên phải đổi trước khi dùng thẻ. */
    void setUserPin(String pin, boolean byDesk) {
        userPinHash = Database.hashPin(pin);
        mustChangePin = byDesk;
        pinTries = CardService.USER_PIN_LIMIT;
        state = CardService.STATE_READY;
    }

    void setAdminPin(String pin) {
        adminPinHash = Database.hashPin(pin);
        adminTries = 3;
    }

    public boolean isInitialized() {
        return state != CardService.STATE_BLANK;
    }

    public boolean isBlocked() {
        return state != CardService.STATE_BLANK && pinTries == 0;
    }

    public void deselect() {
        pinVerified = false;
    }

    public byte[] processApdu(int ins, int p1, int p2, byte[] data, Database db) throws CardService.CardError {
        byte[] d = data == null ? new byte[0] : data;
        try {
            return switch (ins) {
                case CardService.INS_GET_STATUS -> getStatus();
                case CardService.INS_GET_CARD_ID -> getCardId();
                case CardService.INS_INIT -> { init(d, db); yield new byte[0]; }
                case CardService.INS_VERIFY_PIN -> { verifyPin(d, db); yield new byte[0]; }
                case CardService.INS_CHANGE_PIN -> { changePin(d, db); yield new byte[0]; }
                case CardService.INS_UNBLOCK -> { unblock(d, db); yield new byte[0]; }
                case CardService.INS_RESET_PIN -> { resetPin(d, db); yield new byte[0]; }
                case CardService.INS_CHANGE_ADMIN_PIN -> { changeAdminPin(d, db); yield new byte[0]; }
                case CardService.INS_GET_INFO -> getInfo();
                case CardService.INS_UPDATE_INFO -> { updateInfo(d, db); yield new byte[0]; }
                case CardService.INS_GET_PHOTO -> getPhoto(p1, p2);
                case CardService.INS_SET_PHOTO -> { setPhoto(p1, p2, d, db); yield new byte[0]; }
                case CardService.INS_GET_BALANCE -> getBalance();
                case CardService.INS_TOPUP -> changeBalance(true, d, db);
                case CardService.INS_PAY -> changeBalance(false, d, db);
                case CardService.INS_GET_PUBKEY -> getPubKey(p1);
                case CardService.INS_AUTH -> auth(d);
                default -> throw error(0x6D00);
            };
        } catch (SQLException e) {
            throw new CardService.CardError(0, "Lỗi lưu trạng thái thẻ ảo: " + e.getMessage());
        }
    }

    private byte[] getStatus() {
        int s = state == CardService.STATE_BLANK ? CardService.STATE_BLANK
                : (pinTries == 0 ? CardService.STATE_BLOCKED : CardService.STATE_READY);
        return new byte[]{(byte) s, (byte) pinTries, (byte) (mustChangePin ? 1 : 0)};
    }

    private byte[] getCardId() throws CardService.CardError {
        requireInitialized();
        return cardId == null ? new byte[0] : cardId.getBytes(StandardCharsets.US_ASCII); // null: thẻ lưu từ bản cũ
    }

    private void init(byte[] d, Database db) throws CardService.CardError, SQLException {
        if (state != CardService.STATE_BLANK) throw error(0x6985);
        int pos = 0;
        if (d.length < 4) throw error(0x6700);
        int pinLen = d[pos++] & 0xFF;
        if (pos + pinLen >= d.length) throw error(0x6700);
        String pin = ascii(d, pos, pinLen);
        pos += pinLen;

        int admLen = d[pos++] & 0xFF;
        if (pos + admLen >= d.length) throw error(0x6700);
        String adm = ascii(d, pos, admLen);
        pos += admLen;

        int idLen = d[pos++] & 0xFF;
        if (idLen < 1 || idLen > 20 || pos + idLen > d.length) throw error(0x6700);
        String id = ascii(d, pos, idLen);
        pos += idLen;

        checkPinFormat(pin);
        checkPinFormat(adm);

        byte[] info = Arrays.copyOfRange(d, pos, d.length);
        if (info.length > 200) throw error(0x6700);

        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(1024);
            KeyPair kp = kpg.generateKeyPair();
            this.rsaPub = kp.getPublic().getEncoded();
            this.rsaPriv = kp.getPrivate().getEncoded();
        } catch (GeneralSecurityException e) {
            throw new CardService.CardError(0, "Không sinh được khóa RSA trên thẻ ảo");
        }

        setUserPin(pin, true);
        setAdminPin(adm);
        this.cardId = id;
        this.infoBytes = info;
        this.photoBytes = new byte[0];
        this.balance = 0;
        this.txCount = 0;
        this.pinVerified = false;
        syncLabelFromInfo();
        db.saveVirtualCard(this);
    }

    private void verifyPin(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireInitialized();
        String pin = ascii(d, 0, d.length);
        checkPinFormat(pin);
        checkUserPin(pin, db);
        pinVerified = true;
    }

    private void changePin(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireInitialized();
        if (d.length < 2) throw error(0x6700);
        int oldLen = d[0] & 0xFF;
        if (1 + oldLen >= d.length) throw error(0x6700);
        String oldPin = ascii(d, 1, oldLen);
        String newPin = ascii(d, 1 + oldLen, d.length - 1 - oldLen);
        checkPinFormat(oldPin);
        checkPinFormat(newPin);
        if (newPin.equals(oldPin)) throw error(0x6A80);
        checkUserPin(oldPin, db);
        setUserPin(newPin, false);
        pinVerified = true;
        db.saveVirtualCard(this);
    }

    private void unblock(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireInitialized();
        String adm = ascii(d, 0, d.length);
        checkPinFormat(adm);
        checkAdminPin(adm, db);
        pinTries = CardService.USER_PIN_LIMIT;
        state = CardService.STATE_READY;
        db.saveVirtualCard(this);
    }

    private void resetPin(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireInitialized();
        if (d.length < 2) throw error(0x6700);
        int admLen = d[0] & 0xFF;
        if (1 + admLen >= d.length) throw error(0x6700);
        String adm = ascii(d, 1, admLen);
        String newPin = ascii(d, 1 + admLen, d.length - 1 - admLen);
        checkPinFormat(adm);
        checkPinFormat(newPin);
        checkAdminPin(adm, db);
        setUserPin(newPin, true);
        pinVerified = false;
        db.saveVirtualCard(this);
    }

    private void changeAdminPin(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireInitialized();
        if (d.length < 2) throw error(0x6700);
        int oldLen = d[0] & 0xFF;
        if (1 + oldLen >= d.length) throw error(0x6700);
        String oldAdm = ascii(d, 1, oldLen);
        String newAdm = ascii(d, 1 + oldLen, d.length - 1 - oldLen);
        checkPinFormat(oldAdm);
        checkPinFormat(newAdm);
        checkAdminPin(oldAdm, db);
        setAdminPin(newAdm);
        db.saveVirtualCard(this);
    }

    private byte[] getInfo() throws CardService.CardError {
        requirePin();
        return infoBytes == null ? new byte[0] : infoBytes.clone();
    }

    private void updateInfo(byte[] d, Database db) throws CardService.CardError, SQLException {
        requireOwnPin();
        if (d.length > 200) throw error(0x6700);
        infoBytes = d.clone();
        syncLabelFromInfo();
        db.saveVirtualCard(this);
    }

    private byte[] getPhoto(int p1, int p2) throws CardService.CardError {
        requirePin();
        int off = (p1 << 8) | p2;
        if (off % CardService.PHOTO_CHUNK != 0 || off > CardService.MAX_PHOTO) throw error(0x6A80);
        if (photoBytes == null || off >= photoBytes.length) return new byte[0];
        return Arrays.copyOfRange(photoBytes, off, Math.min(photoBytes.length, off + CardService.PHOTO_CHUNK));
    }

    private void setPhoto(int p1, int p2, byte[] d, Database db) throws CardService.CardError, SQLException {
        requirePin();
        int off = (p1 << 8) | p2;
        if (d.length > CardService.PHOTO_CHUNK) throw error(0x6700);
        if (off % CardService.PHOTO_CHUNK != 0 || off + d.length > CardService.MAX_PHOTO) throw error(0x6A80);
        if (off == 0) {
            photoBytes = d.clone();
        } else {
            byte[] old = photoBytes == null ? new byte[0] : photoBytes;
            if (off > old.length) throw error(0x6A80);
            byte[] next = new byte[Math.max(old.length, off + d.length)];
            System.arraycopy(old, 0, next, 0, old.length);
            System.arraycopy(d, 0, next, off, d.length);
            photoBytes = next;
        }
        db.saveVirtualCard(this);
    }

    private byte[] getBalance() throws CardService.CardError {
        requirePin();
        return CardService.concat(CardService.int4(balance), CardService.int4(txCount));
    }

    private byte[] changeBalance(boolean topUp, byte[] d, Database db) throws CardService.CardError, SQLException {
        requirePin();
        int pos = 0;
        if (topUp) {
            if (d.length < 1) throw error(0x6700);
            int admLen = d[pos++] & 0xFF;
            if (pos + admLen + 20 != d.length) throw error(0x6700);
            String adm = ascii(d, pos, admLen);
            pos += admLen;
            checkPinFormat(adm);
            checkAdminPin(adm, db);
        } else {
            requireOwnPin();
            if (d.length != 20) throw error(0x6700);
        }

        long amount = CardService.uint32(d, pos);
        byte[] nonce = Arrays.copyOfRange(d, pos + 4, pos + 20);
        if (amount <= 0) throw error(0x6A80);

        long newBal;
        if (topUp) {
            newBal = balance + amount;
            if (newBal > 0xFFFFFFFFL) throw error(0x6A80);
        } else {
            if (balance < amount) throw error(0x6910);
            newBal = balance - amount;
        }
        long newTx = txCount + 1;

        byte ins = (byte) (topUp ? CardService.INS_TOPUP : CardService.INS_PAY);
        byte[] signedData = CardService.concat(
                new byte[]{ins},
                CardService.int4(amount),
                nonce,
                CardService.int4(newBal),
                CardService.int4(newTx)
        );
        byte[] sig = signRsa(signedData);

        this.balance = newBal;
        this.txCount = newTx;
        db.saveVirtualCard(this);

        return CardService.concat(CardService.int4(newBal), CardService.int4(newTx), sig);
    }

    private byte[] getPubKey(int p1) throws CardService.CardError {
        requireInitialized();
        try {
            RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(rsaPub));
            if (p1 == 0) return unsignedFixed(pub.getModulus(), 128);
            if (p1 == 1) return unsignedMinimal(pub.getPublicExponent());
            throw error(0x6A80);
        } catch (GeneralSecurityException e) {
            throw new CardService.CardError(0, "Lỗi đọc khóa công khai thẻ ảo");
        }
    }

    private byte[] auth(byte[] d) throws CardService.CardError {
        requireInitialized();
        if (d.length != CardService.NONCE_LEN) throw error(0x6700);
        return signRsa(CardService.authData(d));
    }

    private byte[] signRsa(byte[] msg) throws CardService.CardError {
        try {
            PrivateKey priv = KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(rsaPriv));
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(priv);
            sig.update(msg);
            return sig.sign();
        } catch (GeneralSecurityException e) {
            throw new CardService.CardError(0, "Lỗi ký RSA trên thẻ ảo");
        }
    }

    private void requireInitialized() throws CardService.CardError {
        if (state == CardService.STATE_BLANK) throw error(0x6985);
    }

    private void requirePin() throws CardService.CardError {
        requireInitialized();
        if (!pinVerified) throw error(0x6982);
    }

    private void requireOwnPin() throws CardService.CardError {
        requirePin();
        if (mustChangePin) throw error(0x6911);
    }

    private void checkUserPin(String pin, Database db) throws CardService.CardError, SQLException {
        if (pinTries == 0) throw error(0x6983);
        if (!Database.matchesPin(pin, userPinHash)) {
            pinTries--;
            if (pinTries == 0) state = CardService.STATE_BLOCKED;
            db.saveVirtualCard(this);
            throw error(pinTries == 0 ? 0x6983 : (0x63C0 | pinTries));
        }
        pinTries = CardService.USER_PIN_LIMIT;
        state = CardService.STATE_READY;
        db.saveVirtualCard(this);
    }

    private void checkAdminPin(String adm, Database db) throws CardService.CardError, SQLException {
        if (adminTries == 0) throw error(0x6983);
        if (!Database.matchesPin(adm, adminPinHash)) {
            adminTries--;
            db.saveVirtualCard(this);
            throw error(adminTries == 0 ? 0x6983 : (0x63C0 | adminTries));
        }
        adminTries = 3;
        db.saveVirtualCard(this);
    }

    private static void checkPinFormat(String pin) throws CardService.CardError {
        if (!pin.matches("\\d{4,8}")) throw error(0x6A80);
    }

    private void syncLabelFromInfo() {
        try {
            MemberInfo m = MemberInfo.fromBytes(infoBytes);
            this.maHV = m.maHV;
            if (m.maHV != null && !m.maHV.isBlank()) {
                this.label = m.maHV + (m.hoTen != null && !m.hoTen.isBlank() ? " – " + m.hoTen : "");
            }
        } catch (Exception ignored) {
        }
    }

    private static String ascii(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.US_ASCII);
    }

    private static byte[] unsignedFixed(BigInteger n, int len) {
        byte[] raw = n.toByteArray();
        if (raw.length == len) return raw;
        byte[] out = new byte[len];
        if (raw.length > len) {
            System.arraycopy(raw, raw.length - len, out, 0, len);
        } else {
            System.arraycopy(raw, 0, out, len - raw.length, raw.length);
        }
        return out;
    }

    private static byte[] unsignedMinimal(BigInteger n) {
        byte[] raw = n.toByteArray();
        return raw.length > 1 && raw[0] == 0 ? Arrays.copyOfRange(raw, 1, raw.length) : raw;
    }

    private static CardService.CardError error(int sw) {
        return new CardService.CardError(sw, CardService.message(sw));
    }
}
