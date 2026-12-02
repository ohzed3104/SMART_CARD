package salon.card;

import javacard.framework.*;
import javacard.security.*;
import javacardx.crypto.Cipher;

public final class SalonApplet extends Applet {
    private static final byte BOOTSTRAP = 0;
    private static final byte TERMINAL = 1;
    private static final byte ADMIN = 2;
    private static final byte KEY_VERSION = 1;
    private static final short OK = (short) 0x9000;
    private static final short DENIED = (short) 0x6982;
    private static final short LOCKED = (short) 0x6983;
    private static final short STATE = (short) 0x6985;
    private static final short BAD_DATA = (short) 0x6A80;

    private final byte[] cardId = new byte[16];
    private final byte[] customer = new byte[8];
    private final byte[] name = new byte[64];
    private final byte[] limit = new byte[4];
    private final byte[] catalog = new byte[48];
    private byte services;
    private byte nameLength;
    private byte tier;
    private boolean personalized;
    private boolean enrolled;
    private boolean temporaryPin;

    private final AESKey bootstrap = key(KeyBuilder.TYPE_AES);
    private final AESKey terminal = key(KeyBuilder.TYPE_AES);
    private final AESKey admin = key(KeyBuilder.TYPE_AES);
    private final AESKey mac = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final AESKey encryption = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final Signature cmac = Signature.getInstance(Signature.ALG_AES_CMAC_128, false);
    private final Cipher aes = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
    private final RandomData random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
    private final OwnerPIN pin = new OwnerPIN((byte) 3, (byte) 6);
    private final Wallet wallet = new Wallet();
    // Session slots: phase, role, transcript (52 bytes), derivation (16 bytes), counter (4 bytes).
    private final byte[] session = transientBytes((short) 74);
    private final byte[] frame = transientBytes((short) 242);
    private final byte[] plain = transientBytes((short) 192);

    private SalonApplet(byte[] parameters, short keyOffset) {
        bootstrap.setKey(parameters, keyOffset);
        register();
    }

    public static void install(byte[] parameters, short offset, byte length) {
        short end = (short) (offset + (length & 255));
        if (length == 0) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        short p = (short) (offset + 1 + (parameters[offset] & 255));
        if (p >= end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        p += (short) (1 + (parameters[p] & 255));
        if (p >= end || parameters[p++] != 16 || (short) (p + 16) != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        new SalonApplet(parameters, p);
    }

    private static AESKey key(byte type) {
        return (AESKey) KeyBuilder.buildKey(type, KeyBuilder.LENGTH_AES_128, false);
    }

    private static byte[] transientBytes(short length) {
        return JCSystem.makeTransientByteArray(length, JCSystem.CLEAR_ON_DESELECT);
    }

    public void deselect() {
        clearSession();
    }

    private void clearSession() {
        pin.reset();
        mac.clearKey();
        encryption.clearKey();
        Util.arrayFillNonAtomic(session, (short) 0, (short) session.length, (byte) 0);
    }

    private AESKey roleKey(byte role) {
        return role == BOOTSTRAP ? bootstrap : role == TERMINAL ? terminal : admin;
    }

    private void sign(AESKey key, byte[] data, short length, byte[] out, short offset) {
        cmac.init(key, Signature.MODE_SIGN);
        cmac.sign(data, (short) 0, length, out, offset);
    }

    private boolean verify(AESKey key, byte[] data, short length, short tagOffset) {
        cmac.init(key, Signature.MODE_VERIFY);
        return cmac.verify(data, (short) 0, length, data, tagOffset, (short) 16);
    }

    public void process(APDU apdu) {
        byte[] buffer = apdu.getBuffer();
        if (selectingApplet()) {
            buffer[0] = 1;
            buffer[1] = (byte) (personalized ? 1 : 0);
            Util.arrayCopyNonAtomic(cardId, (short) 0, buffer, (short) 2, (short) 16);
            buffer[18] = personalized ? KEY_VERSION : 0;
            apdu.setOutgoingAndSend((short) 0, (short) 19);
            return;
        }
        if (buffer[ISO7816.OFFSET_CLA] != (byte) 0x80) ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        if (buffer[ISO7816.OFFSET_P1] != 0 || buffer[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        byte ins = buffer[ISO7816.OFFSET_INS];
        short count = apdu.setIncomingAndReceive();
        short length = apdu.getIncomingLength();
        if (length > 240 || length < 16) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        short read = 0;
        short offset = apdu.getOffsetCdata();
        while (count > 0) {
            if ((short) (read + count) > length) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            read = Util.arrayCopyNonAtomic(buffer, offset, frame, (short) (read + 2), count);
            read -= 2;
            if (read == length) break;
            count = apdu.receiveBytes(offset);
        }
        if (read != length) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        try {
            short response;
            if (ins == 0x10) response = challenge(length);
            else if (ins == 0x11) response = authenticate(length);
            else response = secureCommand(ins, length);
            apdu.setOutgoing();
            apdu.setOutgoingLength(response);
            apdu.sendBytesLong(frame, (short) 2, response);
        } finally {
            Util.arrayFillNonAtomic(plain, (short) 0, (short) plain.length, (byte) 0);
        }
    }

    private short challenge(short length) {
        clearSession();
        if (length != 17) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        byte role = frame[2];
        if (personalized ? role != TERMINAL && role != ADMIN : role != BOOTSTRAP) ISOException.throwIt(DENIED);
        session[0] = 1;
        session[1] = role;
        session[3] = 1;
        session[4] = personalized ? KEY_VERSION : 0;
        session[5] = role;
        Util.arrayCopyNonAtomic(cardId, (short) 0, session, (short) 6, (short) 16);
        Util.arrayCopyNonAtomic(frame, (short) 3, session, (short) 22, (short) 16);
        random.generateData(session, (short) 38, (short) 16);
        Util.arrayCopyNonAtomic(session, (short) 38, frame, (short) 2, (short) 16);
        frame[18] = session[4];
        proof((byte) 1, frame, (short) 19);
        return 33;
    }

    private void proof(byte label, byte[] out, short offset) {
        session[2] = label;
        cmac.init(roleKey(session[1]), Signature.MODE_SIGN);
        cmac.sign(session, (short) 2, (short) 52, out, offset);
    }

    private short authenticate(short length) {
        if (session[0] != 1 || length != 16) ISOException.throwIt(DENIED);
        session[0] = 0;
        session[2] = 2;
        cmac.init(roleKey(session[1]), Signature.MODE_VERIFY);
        if (!cmac.verify(session, (short) 2, (short) 52, frame, (short) 2, (short) 16)) {
            clearSession();
            ISOException.throwIt(DENIED);
        }
        proof((byte) 3, session, (short) 54);
        mac.setKey(session, (short) 54);
        proof((byte) 4, session, (short) 54);
        encryption.setKey(session, (short) 54);
        proof((byte) 5, frame, (short) 2);
        Util.arrayFillNonAtomic(session, (short) 54, (short) 16, (byte) 0);
        session[0] = 2;
        return 16;
    }

    private short secureCommand(byte ins, short length) {
        short encryptedLength = (short) (length - 36);
        if (session[0] != 2 || encryptedLength < 16 || encryptedLength > 192 || (encryptedLength & 15) != 0) {
            ISOException.throwIt(DENIED);
        }
        frame[0] = 0x61;
        frame[1] = ins;
        if (!verify(mac, frame, (short) (length - 14), (short) (length - 14))) ISOException.throwIt(DENIED);
        short counterByte = 73;
        while (counterByte >= 70 && ++session[counterByte] == 0) counterByte--;
        if (counterByte < 70 || Util.arrayCompare(frame, (short) 2, session, (short) 70, (short) 4) != 0) {
            clearSession();
            ISOException.throwIt(DENIED);
        }
        aes.init(encryption, Cipher.MODE_DECRYPT, frame, (short) 6, (short) 16);
        aes.doFinal(frame, (short) 22, encryptedLength, plain, (short) 0);
        short payloadLength = (short) (plain[0] & 255);
        if (payloadLength >= encryptedLength) {
            clearSession();
            ISOException.throwIt(DENIED);
        }
        Util.arrayCopyNonAtomic(plain, (short) 1, plain, (short) 0, payloadLength);
        short sw = OK;
        short responseLength = 0;
        try {
            responseLength = command(ins, payloadLength);
        } catch (ISOException error) {
            sw = error.getReason();
        } catch (TransactionException error) {
            if (JCSystem.getTransactionDepth() != 0) JCSystem.abortTransaction();
            sw = ISO7816.SW_UNKNOWN;
        }
        Util.arrayCopyNonAtomic(plain, (short) 0, plain, (short) 3, responseLength);
        plain[0] = (byte) (responseLength + 2);
        Util.setShort(plain, (short) 1, sw);
        short used = (short) (responseLength + 3);
        short padded = (short) ((used + 15) & 0xFFF0);
        Util.arrayFillNonAtomic(plain, used, (short) (padded - used), (byte) 0);
        frame[0] = 0x62;
        frame[1] = ins;
        random.generateData(frame, (short) 6, (short) 16);
        aes.init(encryption, Cipher.MODE_ENCRYPT, frame, (short) 6, (short) 16);
        aes.doFinal(plain, (short) 0, padded, frame, (short) 22);
        sign(mac, frame, (short) (22 + padded), frame, (short) (22 + padded));
        short result = (short) (36 + padded);
        if (ins == 0x1F && sw == OK) clearSession();
        return result;
    }

    private short command(byte ins, short length) {
        if (ins == 0x1F) return personalize(length);
        if (!personalized || session[1] == BOOTSTRAP) ISOException.throwIt(STATE);
        if (ins == 0x20) return enroll(length);
        if (!enrolled) ISOException.throwIt(STATE);
        switch (ins) {
            case 0x12:
                checkPinFormat((short) 0, length);
                if (pin.getTriesRemaining() == 0) ISOException.throwIt(LOCKED);
                if (!pin.check(plain, (short) 0, (byte) 6)) {
                    byte remaining = pin.getTriesRemaining();
                    ISOException.throwIt(remaining == 0 ? LOCKED : (short) (0x63C0 | remaining));
                }
                return 0;
            case 0x13:
                checkPinFormat((short) 0, length);
                requirePin(false);
                JCSystem.beginTransaction();
                pin.update(plain, (short) 0, (byte) 6);
                temporaryPin = false;
                JCSystem.commitTransaction();
                pin.reset();
                return 0;
            case 0x14:
                requireAdmin();
                checkPinFormat((short) 0, length);
                if (pin.getTriesRemaining() != 0) ISOException.throwIt(STATE);
                JCSystem.beginTransaction();
                pin.update(plain, (short) 0, (byte) 6);
                temporaryPin = true;
                JCSystem.commitTransaction();
                pin.reset();
                return 0;
            case 0x21:
                requireLength(length, (short) 0);
                requirePin(true);
                Util.arrayCopyNonAtomic(customer, (short) 0, plain, (short) 0, (short) 8);
                plain[8] = nameLength;
                Util.arrayCopyNonAtomic(name, (short) 0, plain, (short) 9, nameLength);
                plain[(short) (9 + nameLength)] = tier;
                return (short) (10 + nameLength);
            case 0x22:
                requireAdmin();
                requirePin(true);
                byte count = checkName((short) 0, length, (short) 1);
                byte newTier = plain[(short) (1 + count)];
                if (newTier < 0 || newTier > 2) ISOException.throwIt(BAD_DATA);
                JCSystem.beginTransaction();
                Util.arrayCopy(plain, (short) 1, name, (short) 0, count);
                nameLength = count;
                tier = newTier;
                JCSystem.commitTransaction();
                plain[0] = tier;
                return 1;
            case 0x30:
                requireLength(length, (short) 0);
                if (session[1] != ADMIN) requirePin(true);
                return wallet.status(plain);
            case Wallet.CREDIT:
            case Wallet.DEBIT:
            case Wallet.REDEEM:
                if (pin.getTriesRemaining() == 0) ISOException.throwIt(LOCKED);
                if (temporaryPin) ISOException.throwIt(STATE);
                if (ins != Wallet.CREDIT) requirePin(true);
                short result = wallet.execute(ins, plain, length, limit, catalog, services);
                if (result != OK) ISOException.throwIt(result);
                return wallet.reply(plain);
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
                return 0;
        }
    }

    private short personalize(short length) {
        if (personalized || session[1] != BOOTSTRAP) ISOException.throwIt(STATE);
        if (length < 60 || plain[16] != KEY_VERSION || Amounts.zero(plain, (short) 0, (short) 16)
                || Amounts.zero(plain, (short) 49, (short) 4)) ISOException.throwIt(BAD_DATA);
        byte entries = plain[53];
        if (entries < 1 || entries > 8 || length != (short) (54 + 6 * entries)) ISOException.throwIt(BAD_DATA);
        for (short i = 54; i < length; i += 6) {
            if (Amounts.zero(plain, (short) (i + 2), (short) 4)) ISOException.throwIt(BAD_DATA);
            for (short j = 54; j < i; j += 6) {
                if (Util.arrayCompare(plain, i, plain, j, (short) 2) == 0) ISOException.throwIt(BAD_DATA);
            }
        }
        JCSystem.beginTransaction();
        terminal.setKey(plain, (short) 17);
        admin.setKey(plain, (short) 33);
        Util.arrayCopy(plain, (short) 0, cardId, (short) 0, (short) 16);
        Util.arrayCopy(plain, (short) 49, limit, (short) 0, (short) 4);
        Util.arrayCopy(plain, (short) 54, catalog, (short) 0, (short) (length - 54));
        services = entries;
        personalized = true;
        JCSystem.commitTransaction();
        bootstrap.clearKey();
        plain[0] = KEY_VERSION;
        return 1;
    }

    private short enroll(short length) {
        requireAdmin();
        if (enrolled) ISOException.throwIt(STATE);
        byte count = checkName((short) 8, length, (short) 6);
        checkPinFormat((short) (9 + count), (short) 6);
        if (Amounts.zero(plain, (short) 0, (short) 8)) ISOException.throwIt(BAD_DATA);
        JCSystem.beginTransaction();
        pin.update(plain, (short) (9 + count), (byte) 6);
        Util.arrayCopy(plain, (short) 0, customer, (short) 0, (short) 8);
        Util.arrayCopy(plain, (short) 9, name, (short) 0, count);
        nameLength = count;
        temporaryPin = true;
        enrolled = true;
        JCSystem.commitTransaction();
        plain[8] = 0;
        return 9;
    }

    private void requirePin(boolean permanent) {
        if (pin.getTriesRemaining() == 0) ISOException.throwIt(LOCKED);
        if (!pin.isValidated()) ISOException.throwIt(DENIED);
        if (permanent && temporaryPin) ISOException.throwIt(STATE);
    }

    private void requireAdmin() {
        if (session[1] != ADMIN) ISOException.throwIt(DENIED);
    }

    private static void requireLength(short actual, short expected) {
        if (actual != expected) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
    }

    private byte checkName(short at, short length, short suffix) {
        if (at >= length) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        byte count = plain[at];
        if (count < 1 || count > 64 || length != (short) (at + 1 + count + suffix)) ISOException.throwIt(BAD_DATA);
        return count;
    }

    private void checkPinFormat(short at, short length) {
        requireLength(length, (short) 6);
        for (short i = at; i < (short) (at + 6); i++) {
            if (plain[i] < '0' || plain[i] > '9') ISOException.throwIt(BAD_DATA);
        }
    }
}
