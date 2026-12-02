package gym;

import javacard.framework.*;

/**
 * Applet the hoi vien phong gym (Java Card 2.2.2) - BAN BAO CAO LAN 1.
 *
 * Pham vi lan 1: tao PIN, kiem tra PIN, doi PIN, gioi han 3 lan nhap sai (Admin mo khoa / dat lai PIN),
 * luu thong tin va anh hoi vien len the.
 * Thong tin luu DANG RO (chua ma hoa). Lan 2 se them: ma hoa AES bang khoa sinh tu PIN, xac thuc the bang RSA.
 *
 * Bang lenh: docs/APDU.md. Hang so o day PHAI KHOP voi desktop CardService.java.
 * Viet comment KHONG DAU: JCIDE bien dich bang encoding windows-1252.
 */
public class GymApplet extends Applet {

    // ===== Lenh APDU =====
    static final byte CLA             = (byte) 0xB0;
    static final byte INS_GET_STATUS  = (byte) 0x01;
    static final byte INS_INIT        = (byte) 0x10;
    static final byte INS_VERIFY_PIN  = (byte) 0x20;
    static final byte INS_CHANGE_PIN  = (byte) 0x21;
    static final byte INS_UNBLOCK     = (byte) 0x22;
    static final byte INS_RESET_PIN   = (byte) 0x23;
    static final byte INS_CHANGE_ADMIN_PIN = (byte) 0x24;
    static final byte INS_GET_INFO    = (byte) 0x30;
    static final byte INS_UPDATE_INFO = (byte) 0x31;
    static final byte INS_GET_PHOTO   = (byte) 0x32;
    static final byte INS_SET_PHOTO   = (byte) 0x33;

    // ===== Ma loi rieng =====
    static final short SW_PIN_BLOCKED = (short) 0x6983;

    // ===== Trang thai the (GET_STATUS) =====
    static final byte STATE_BLANK   = (byte) 0;
    static final byte STATE_READY   = (byte) 1;
    static final byte STATE_BLOCKED = (byte) 2;

    // ===== Gioi han =====
    static final byte  PIN_TRY_LIMIT = (byte) 3;
    static final byte  PIN_MIN_LEN   = (byte) 4;
    static final byte  PIN_MAX_LEN   = (byte) 8;
    static final short MAX_INFO      = (short) 200;
    static final short MAX_PHOTO     = (short) 10240;
    static final short PHOTO_CHUNK   = (short) 240;

    // ===== Du lieu luu tren the (EEPROM) =====
    private byte state;
    private OwnerPIN userPin, adminPin;
    private byte[] info;      // thong tin hoi vien (dang ro)
    private short infoLen;
    private byte[] photo;     // anh JPEG (dang ro)
    private short photoLen;

    private GymApplet() {
        userPin = new OwnerPIN(PIN_TRY_LIMIT, PIN_MAX_LEN);
        adminPin = new OwnerPIN(PIN_TRY_LIMIT, PIN_MAX_LEN);
        info = new byte[MAX_INFO];
        photo = new byte[MAX_PHOTO];
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new GymApplet().register(bArray, (short) (bOffset + 1), bArray[bOffset]);
    }

    /** Rut the / chon applet khac: xoa trang thai da nhap PIN. */
    public void deselect() {
        userPin.reset();
        adminPin.reset();
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }

        switch (buf[ISO7816.OFFSET_INS]) {
        case INS_GET_STATUS:  getStatus(apdu);  break;
        case INS_INIT:        init(apdu);       break;
        case INS_VERIFY_PIN:  verifyPin(apdu);  break;
        case INS_GET_INFO:    getInfo(apdu);    break;
        case INS_UPDATE_INFO: updateInfo(apdu); break;
        case INS_CHANGE_PIN:  changePin(apdu);  break;
        case INS_UNBLOCK:     unblock(apdu);    break;
        case INS_RESET_PIN:   resetPin(apdu);   break;
        case INS_CHANGE_ADMIN_PIN: changeAdminPin(apdu); break;
        case INS_GET_PHOTO:   getPhoto(apdu);   break;
        case INS_SET_PHOTO:   setPhoto(apdu);   break;
        default:
            ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // ==================== Trang thai, kiem tra quyen ====================

    /** GET_STATUS: [trang thai][so lan thu PIN con lai]. */
    private void getStatus(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        byte tries = userPin.getTriesRemaining();
        buf[0] = state == STATE_BLANK ? STATE_BLANK : (tries == 0 ? STATE_BLOCKED : STATE_READY);
        buf[1] = tries;
        apdu.setOutgoingAndSend((short) 0, (short) 2);
    }

    private void requireInitialized() {
        if (state == STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    /** Goi o dau moi lenh can PIN: phai da nhap dung PIN. */
    private void requirePin() {
        requireInitialized();
        if (!userPin.isValidated()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
    }

    /** PIN hop le: dai 4..8, chi gom chu so ASCII. */
    private static void checkPinFormat(byte[] b, short off, short len) {
        if (len < PIN_MIN_LEN || len > PIN_MAX_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        for (short i = 0; i < len; i++) {
            byte c = b[(short) (off + i)];
            if (c < (byte) '0' || c > (byte) '9') {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        }
    }

    /** Kiem tra PIN; sai thi bao 63Cx (x = so lan con lai) hoac 6983 (da khoa). */
    private static void checkPin(OwnerPIN pin, byte[] b, short off, short len) {
        if (pin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        if (!pin.check(b, off, (byte) len)) {
            byte left = pin.getTriesRemaining();
            ISOException.throwIt(left == 0 ? SW_PIN_BLOCKED : (short) (0x63C0 | left));
        }
    }

    /**
     * Tach du lieu dang [do dai PIN 1][PIN 1][PIN 2] (dung cho CHANGE_PIN, RESET_PIN, CHANGE_ADMIN_PIN).
     * Tra ve offset cua PIN 2; do dai PIN 2 = end - offset.
     */
    private static short splitPins(byte[] buf, short len) {
        short firstLen = len < 1 ? (short) -1 : buf[ISO7816.OFFSET_CDATA];
        short secondOff = (short) (ISO7816.OFFSET_CDATA + 1 + firstLen);
        if (firstLen < 0 || secondOff > (short) (ISO7816.OFFSET_CDATA + len)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return secondOff;
    }

    // ==================== PIN ====================

    /** VERIFY_PIN. Data: [PIN]. Dung -> 9000; sai -> 63Cx; bi khoa -> 6983. */
    private void verifyPin(APDU apdu) {
        requireInitialized();
        short len = apdu.setIncomingAndReceive();
        checkPin(userPin, apdu.getBuffer(), ISO7816.OFFSET_CDATA, len);
    }

    /** CHANGE_PIN. Data: [do dai PIN cu][PIN cu][PIN moi]. Xong van dang dang nhap bang PIN moi. */
    private void changePin(APDU apdu) {
        requireInitialized();
        short len = apdu.setIncomingAndReceive();
        byte[] buf = apdu.getBuffer();
        short newOff = splitPins(buf, len);
        short newLen = (short) (ISO7816.OFFSET_CDATA + len - newOff);
        checkPinFormat(buf, newOff, newLen);
        checkPin(userPin, buf, (short) (ISO7816.OFFSET_CDATA + 1), buf[ISO7816.OFFSET_CDATA]);
        userPin.update(buf, newOff, (byte) newLen);       // OwnerPIN.update tu chay trong giao dich
        userPin.check(buf, newOff, (byte) newLen);        // giu trang thai da nhap PIN
    }

    /** UNBLOCK. Data: [PIN Admin]. Mo khoa PIN nguoi dung, PIN giu nguyen, so lan thu ve 3. */
    private void unblock(APDU apdu) {
        requireInitialized();
        short len = apdu.setIncomingAndReceive();
        checkPin(adminPin, apdu.getBuffer(), ISO7816.OFFSET_CDATA, len);
        userPin.resetAndUnblock();
        adminPin.reset();
    }

    /** RESET_PIN. Data: [do dai PIN Admin][PIN Admin][PIN moi]. Admin dat PIN moi cho hoi vien quen PIN. */
    private void resetPin(APDU apdu) {
        requireInitialized();
        short len = apdu.setIncomingAndReceive();
        byte[] buf = apdu.getBuffer();
        short newOff = splitPins(buf, len);
        short newLen = (short) (ISO7816.OFFSET_CDATA + len - newOff);
        checkPinFormat(buf, newOff, newLen);
        checkPin(adminPin, buf, (short) (ISO7816.OFFSET_CDATA + 1), buf[ISO7816.OFFSET_CDATA]);
        userPin.update(buf, newOff, (byte) newLen);       // update cung dat lai so lan thu ve 3
        adminPin.reset();
    }

    /** CHANGE_ADMIN_PIN. Data: [do dai PIN Admin cu][PIN Admin cu][PIN Admin moi]. */
    private void changeAdminPin(APDU apdu) {
        requireInitialized();
        short len = apdu.setIncomingAndReceive();
        byte[] buf = apdu.getBuffer();
        short newOff = splitPins(buf, len);
        short newLen = (short) (ISO7816.OFFSET_CDATA + len - newOff);
        checkPinFormat(buf, newOff, newLen);
        checkPin(adminPin, buf, (short) (ISO7816.OFFSET_CDATA + 1), buf[ISO7816.OFFSET_CDATA]);
        adminPin.update(buf, newOff, (byte) newLen);
        adminPin.reset();
    }

    // ==================== Khoi tao ====================

    /**
     * INIT (chi chay duoc 1 lan).
     * Data: [do dai PIN][PIN][do dai PIN Admin][PIN Admin][thong tin].
     */
    private void init(APDU apdu) {
        if (state != STATE_BLANK) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        short len = apdu.setIncomingAndReceive();
        byte[] buf = apdu.getBuffer();
        short end = (short) (ISO7816.OFFSET_CDATA + len);

        short pinOff = (short) (ISO7816.OFFSET_CDATA + 1);
        short pinLen = len < 1 ? (short) 0 : buf[ISO7816.OFFSET_CDATA];
        short admLenOff = (short) (pinOff + pinLen);
        if (pinLen < 0 || admLenOff >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short admOff = (short) (admLenOff + 1);
        short admLen = buf[admLenOff];
        short infoOff = (short) (admOff + admLen);
        if (admLen < 0 || infoOff > end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short infoLength = (short) (end - infoOff);
        checkPinFormat(buf, pinOff, pinLen);
        checkPinFormat(buf, admOff, admLen);
        if (infoLength > MAX_INFO) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        userPin.update(buf, pinOff, (byte) pinLen);
        adminPin.update(buf, admOff, (byte) admLen);
        storeInfo(buf, infoOff, infoLength);
        state = STATE_READY;
    }

    // ==================== Thong tin hoi vien ====================

    /** Ghi khoi thong tin vao EEPROM trong 1 giao dich: mat dien giua chung thi giu nguyen ban cu. */
    private void storeInfo(byte[] src, short off, short len) {
        JCSystem.beginTransaction();
        Util.arrayCopy(src, off, info, (short) 0, len);
        infoLen = len;
        JCSystem.commitTransaction();
    }

    /** GET_INFO (can PIN). Tra ve khoi thong tin. */
    private void getInfo(APDU apdu) {
        requirePin();
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(info, (short) 0, buf, (short) 0, infoLen);
        apdu.setOutgoingAndSend((short) 0, infoLen);
    }

    /** UPDATE_INFO (can PIN). Data: khoi thong tin moi (thay toan bo khoi cu). */
    private void updateInfo(APDU apdu) {
        requirePin();
        short len = apdu.setIncomingAndReceive();
        if (len > MAX_INFO) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        storeInfo(apdu.getBuffer(), ISO7816.OFFSET_CDATA, len);
    }

    // ==================== Anh ====================

    /**
     * SET_PHOTO (can PIN). P1P2 = offset (boi so 240), Data = 1 doan toi da 240 byte.
     * Offset 0 bat dau anh moi; cac doan sau phai gui noi tiep nhau.
     */
    private void setPhoto(APDU apdu) {
        requirePin();
        byte[] buf = apdu.getBuffer();
        short offset = Util.getShort(buf, ISO7816.OFFSET_P1);
        short len = apdu.setIncomingAndReceive();
        if (len > PHOTO_CHUNK) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (offset < 0 || (short) (offset % PHOTO_CHUNK) != 0 || (short) (offset + len) > MAX_PHOTO
                || (offset != 0 && (offset != photoLen || (short) (photoLen % PHOTO_CHUNK) != 0))) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        Util.arrayCopy(buf, ISO7816.OFFSET_CDATA, photo, offset, len);
        photoLen = (short) (offset + len);
        JCSystem.commitTransaction();
    }

    /** GET_PHOTO (can PIN). P1P2 = offset (boi so 240). Tra toi da 240 byte; it hon 240 = het anh. */
    private void getPhoto(APDU apdu) {
        requirePin();
        byte[] buf = apdu.getBuffer();
        short offset = Util.getShort(buf, ISO7816.OFFSET_P1);
        if (offset < 0 || (short) (offset % PHOTO_CHUNK) != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short n = offset >= photoLen ? (short) 0 : (short) (photoLen - offset);
        if (n > PHOTO_CHUNK) {
            n = PHOTO_CHUNK;
        }
        Util.arrayCopyNonAtomic(photo, offset, buf, (short) 0, n);
        apdu.setOutgoingAndSend((short) 0, n);
    }
}
