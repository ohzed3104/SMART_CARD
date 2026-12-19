package salon.card;

import javacard.framework.*;
import javacard.security.*;
import javacardx.crypto.Cipher;

/**
 * SalonApplet with:
 * - Mutual AES-CMAC authentication + AES-128-CBC/CMAC secure channel (Encrypt-then-MAC + 4B counter)
 * - Envelope Encryption (Data-at-Rest) on EEPROM:
 *   * Random 16B Master Key (MK) generated on-card via RandomData (never stored in plaintext)
 *   * Profile (customerId, name, tier) encrypted at rest with AES-128-CBC(MK, profileIV)
 *   * Dual Key Wrapping:
 *       1) wrappedMK_User  = AES-128-CBC(KEK_User,  zeroIV, MK) where KEK_User  = KDF(PIN, pinSalt)
 *       2) wrappedMK_Admin = AES-128-CBC(KEK_Admin, zeroIV, MK) where KEK_Admin = AES-CMAC(adminKey, "RECOVER" || cardId)
 *   * Change PIN (0x13): re-wraps MK with new KEK_User without re-encrypting profile data
 *   * Unblock PIN (0x14): Admin unwraps wrappedMK_Admin via KEK_Admin, recovers MK, re-wraps with temp PIN
 */
public final class SalonApplet extends Applet {
    private static final byte BOOTSTRAP = 0;
    private static final byte TERMINAL = 1;
    private static final byte ADMIN = 2;
    private static final byte KEY_VERSION = 1;
    private static final short KDF_ROUNDS = 64;
    private static final short PROFILE_PLAIN_LEN = 80; // 8(customer) + 1(nameLen) + 64(name) + 1(tier) + 6(pad)

    private static final short OK = (short) 0x9000;
    private static final short DENIED = (short) 0x6982;
    private static final short LOCKED = (short) 0x6983;
    private static final short STATE = (short) 0x6985;
    private static final short BAD_DATA = (short) 0x6A80;
    private static final byte[] RECOVER_LABEL = {'R', 'E', 'C', 'O', 'V', 'E', 'R'};

    // Persistent card metadata & catalog
    private final byte[] cardId = new byte[16];
    private final byte[] limit = new byte[4];
    private final byte[] catalog = new byte[48];
    private byte services;
    private boolean personalized;
    private boolean enrolled;
    private boolean temporaryPin;

    // Persistent Envelope Encryption storage (NO plaintext MK or plaintext profile in EEPROM!)
    private final byte[] pinSalt = new byte[16];
    private final byte[] wrappedMkUser = new byte[16];
    private final byte[] wrappedMkAdmin = new byte[16];
    private final byte[] profileIv = new byte[16];
    private final byte[] encryptedProfile = new byte[PROFILE_PLAIN_LEN];

    // Keys & Crypto primitives
    private final AESKey bootstrap = key(KeyBuilder.TYPE_AES);
    private final AESKey terminal = key(KeyBuilder.TYPE_AES);
    private final AESKey admin = key(KeyBuilder.TYPE_AES);
    private final AESKey mac = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final AESKey encryption = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final AESKey transientMk = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final AESKey transientKek = key(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT);
    private final Signature cmac = Signature.getInstance(Signature.ALG_AES_CMAC_128, false);
    private final Cipher aes = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
    private final MessageDigest sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
    private final RandomData random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
    private final OwnerPIN pin = new OwnerPIN((byte) 3, (byte) 6);
    private final Wallet wallet = new Wallet();

    // Transient RAM buffers (auto-cleared on deselect)
    // Session slots: phase, role, transcript (52 bytes), derivation (16 bytes), counter (4 bytes).
    private final byte[] session = transientBytes((short) 74);
    private final byte[] frame = transientBytes((short) 242);
    private final byte[] plain = transientBytes((short) 192);
    private final byte[] cryptoBuf = transientBytes((short) 128);
    private final byte[] zeroIv = transientBytes((short) 16);
    private final byte[] profileScratch = transientBytes(PROFILE_PLAIN_LEN);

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
        transientMk.clearKey();
        transientKek.clearKey();
        Util.arrayFillNonAtomic(session, (short) 0, (short) session.length, (byte) 0);
        Util.arrayFillNonAtomic(cryptoBuf, (short) 0, (short) cryptoBuf.length, (byte) 0);
        Util.arrayFillNonAtomic(profileScratch, (short) 0, (short) profileScratch.length, (byte) 0);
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

    /** KDF(PIN, salt): Iterated SHA-256 producing 16-byte KEK_User into cryptoBuf[0..15]. */
    private void derivePinKek(byte[] pinBuf, short pinOffset, byte[] salt, short saltOffset) {
        // Initial input: pin (6B) || salt (16B)
        sha256.reset();
        sha256.update(pinBuf, pinOffset, (short) 6);
        sha256.doFinal(salt, saltOffset, (short) 16, cryptoBuf, (short) 0);
        for (short r = 1; r < KDF_ROUNDS; r++) {
            sha256.reset();
            sha256.update(cryptoBuf, (short) 0, (short) 32);
            sha256.doFinal(salt, saltOffset, (short) 16, cryptoBuf, (short) 0);
        }
        transientKek.setKey(cryptoBuf, (short) 0);
    }

    /** KEK_Admin = AES-CMAC(adminKey, "RECOVER" || cardId) loaded into transientKek. */
    private void deriveAdminKek() {
        Util.arrayCopyNonAtomic(RECOVER_LABEL, (short) 0, cryptoBuf, (short) 32, (short) RECOVER_LABEL.length);
        Util.arrayCopyNonAtomic(cardId, (short) 0, cryptoBuf, (short) (32 + RECOVER_LABEL.length), (short) 16);
        cmac.init(admin, Signature.MODE_SIGN);
        cmac.sign(cryptoBuf, (short) 32, (short) (RECOVER_LABEL.length + 16), cryptoBuf, (short) 0);
        transientKek.setKey(cryptoBuf, (short) 0);
    }

    /** Wrap 16B MK (at mkOffset in cryptoBuf) using transientKek -> out[outOffset..outOffset+15]. */
    private void wrapKeyWithKek(short mkOffset, byte[] out, short outOffset) {
        Util.arrayFillNonAtomic(zeroIv, (short) 0, (short) 16, (byte) 0);
        aes.init(transientKek, Cipher.MODE_ENCRYPT, zeroIv, (short) 0, (short) 16);
        aes.doFinal(cryptoBuf, mkOffset, (short) 16, out, outOffset);
    }

    /** Unwrap 16B wrappedKey into cryptoBuf[outOffset..outOffset+15] using transientKek. */
    private void unwrapKeyWithKek(byte[] wrapped, short wrappedOffset, short outOffset) {
        Util.arrayFillNonAtomic(zeroIv, (short) 0, (short) 16, (byte) 0);
        aes.init(transientKek, Cipher.MODE_DECRYPT, zeroIv, (short) 0, (short) 16);
        aes.doFinal(wrapped, wrappedOffset, (short) 16, cryptoBuf, outOffset);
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
            Util.arrayFillNonAtomic(cryptoBuf, (short) 0, (short) cryptoBuf.length, (byte) 0);
            Util.arrayFillNonAtomic(profileScratch, (short) 0, (short) profileScratch.length, (byte) 0);
            transientKek.clearKey();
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
                    transientMk.clearKey();
                    byte remaining = pin.getTriesRemaining();
                    ISOException.throwIt(remaining == 0 ? LOCKED : (short) (0x63C0 | remaining));
                }
                // PIN verified: derive KEK_User from PIN + pinSalt, unwrap MK into transient RAM key!
                derivePinKek(plain, (short) 0, pinSalt, (short) 0);
                unwrapKeyWithKek(wrappedMkUser, (short) 0, (short) 64);
                transientMk.setKey(cryptoBuf, (short) 64);
                return 0;

            case 0x13:
                checkPinFormat((short) 0, length);
                requirePin(false);
                if (!transientMk.isInitialized()) ISOException.throwIt(DENIED);
                // Re-wrap existing MK with new KEK_NewPin (no need to re-encrypt profile data!)
                transientMk.getKey(cryptoBuf, (short) 64);
                random.generateData(cryptoBuf, (short) 80, (short) 16); // newPinSalt
                derivePinKek(plain, (short) 0, cryptoBuf, (short) 80);
                wrapKeyWithKek((short) 64, cryptoBuf, (short) 96); // new wrappedMkUser
                JCSystem.beginTransaction();
                pin.update(plain, (short) 0, (byte) 6);
                Util.arrayCopy(cryptoBuf, (short) 80, pinSalt, (short) 0, (short) 16);
                Util.arrayCopy(cryptoBuf, (short) 96, wrappedMkUser, (short) 0, (short) 16);
                temporaryPin = false;
                JCSystem.commitTransaction();
                pin.reset();
                transientMk.clearKey();
                return 0;

            case 0x14:
                requireAdmin();
                checkPinFormat((short) 0, length);
                if (pin.getTriesRemaining() != 0) ISOException.throwIt(STATE);
                // Forgot PIN recovery: Admin derives KEK_Admin, unwraps wrappedMkAdmin -> recovers MK,
                // then re-wraps MK with KEK derived from the new temporary PIN!
                deriveAdminKek();
                unwrapKeyWithKek(wrappedMkAdmin, (short) 0, (short) 64); // recovered MK
                random.generateData(cryptoBuf, (short) 80, (short) 16); // newPinSalt
                derivePinKek(plain, (short) 0, cryptoBuf, (short) 80);
                wrapKeyWithKek((short) 64, cryptoBuf, (short) 96); // new wrappedMkUser
                JCSystem.beginTransaction();
                pin.update(plain, (short) 0, (byte) 6);
                Util.arrayCopy(cryptoBuf, (short) 80, pinSalt, (short) 0, (short) 16);
                Util.arrayCopy(cryptoBuf, (short) 96, wrappedMkUser, (short) 0, (short) 16);
                temporaryPin = true;
                JCSystem.commitTransaction();
                pin.reset();
                transientMk.clearKey();
                return 0;

            case 0x21:
                requireLength(length, (short) 0);
                requirePin(true);
                if (!transientMk.isInitialized()) ISOException.throwIt(DENIED);
                aes.init(transientMk, Cipher.MODE_DECRYPT, profileIv, (short) 0, (short) 16);
                aes.doFinal(encryptedProfile, (short) 0, PROFILE_PLAIN_LEN, profileScratch, (short) 0);
                byte nameLen = profileScratch[8];
                if (nameLen < 1 || nameLen > 64) ISOException.throwIt(ISO7816.SW_DATA_INVALID);
                Util.arrayCopyNonAtomic(profileScratch, (short) 0, plain, (short) 0, (short) 8);
                plain[8] = nameLen;
                Util.arrayCopyNonAtomic(profileScratch, (short) 9, plain, (short) 9, nameLen);
                plain[(short) (9 + nameLen)] = profileScratch[(short) (9 + nameLen)];
                return (short) (10 + nameLen);

            case 0x22:
                requireAdmin();
                requirePin(true);
                if (!transientMk.isInitialized()) ISOException.throwIt(DENIED);
                byte count = checkName((short) 0, length, (short) 1);
                byte newTier = plain[(short) (1 + count)];
                if (newTier < 0 || newTier > 2) ISOException.throwIt(BAD_DATA);
                // Decrypt current profile to preserve customerId, update name & tier, re-encrypt with fresh IV
                aes.init(transientMk, Cipher.MODE_DECRYPT, profileIv, (short) 0, (short) 16);
                aes.doFinal(encryptedProfile, (short) 0, PROFILE_PLAIN_LEN, profileScratch, (short) 0);
                Util.arrayFillNonAtomic(profileScratch, (short) 8, (short) (PROFILE_PLAIN_LEN - 8), (byte) 0);
                profileScratch[8] = count;
                Util.arrayCopyNonAtomic(plain, (short) 1, profileScratch, (short) 9, count);
                profileScratch[(short) (9 + count)] = newTier;
                random.generateData(cryptoBuf, (short) 0, (short) 16); // new profileIv
                aes.init(transientMk, Cipher.MODE_ENCRYPT, cryptoBuf, (short) 0, (short) 16);
                aes.doFinal(profileScratch, (short) 0, PROFILE_PLAIN_LEN, plain, (short) 16); // temp ciphertext
                JCSystem.beginTransaction();
                Util.arrayCopy(cryptoBuf, (short) 0, profileIv, (short) 0, (short) 16);
                Util.arrayCopy(plain, (short) 16, encryptedProfile, (short) 0, PROFILE_PLAIN_LEN);
                JCSystem.commitTransaction();
                plain[0] = newTier;
                return 1;

            case 0x23:
                // Admin Crypto Inspector: returns ONLY ciphertext & salt (NEVER plaintext MK!)
                requireAdmin();
                requireLength(length, (short) 0);
                Util.arrayCopyNonAtomic(pinSalt, (short) 0, plain, (short) 0, (short) 16);
                Util.arrayCopyNonAtomic(wrappedMkUser, (short) 0, plain, (short) 16, (short) 16);
                Util.arrayCopyNonAtomic(wrappedMkAdmin, (short) 0, plain, (short) 32, (short) 16);
                Util.arrayCopyNonAtomic(profileIv, (short) 0, plain, (short) 48, (short) 16);
                Util.arrayCopyNonAtomic(encryptedProfile, (short) 0, plain, (short) 64, (short) 32);
                return 96;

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

        // 1. Generate random 16B Data Master Key (MK) on-card
        random.generateData(cryptoBuf, (short) 64, (short) 16); // MK
        // 2. Generate 16B pinSalt and wrap MK with KEK_User = KDF(tempPIN, pinSalt)
        random.generateData(cryptoBuf, (short) 80, (short) 16); // pinSalt
        derivePinKek(plain, (short) (9 + count), cryptoBuf, (short) 80);
        wrapKeyWithKek((short) 64, cryptoBuf, (short) 96); // wrappedMkUser
        // 3. Wrap MK with KEK_Admin for forgot-PIN recovery
        deriveAdminKek();
        wrapKeyWithKek((short) 64, cryptoBuf, (short) 112); // wrappedMkAdmin
        // 4. Encrypt profile (customerId + name + tier=0) with AES-128-CBC(MK, profileIv)
        Util.arrayFillNonAtomic(profileScratch, (short) 0, PROFILE_PLAIN_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(plain, (short) 0, profileScratch, (short) 0, (short) 8);
        profileScratch[8] = count;
        Util.arrayCopyNonAtomic(plain, (short) 9, profileScratch, (short) 9, count);
        profileScratch[(short) (9 + count)] = 0; // tier 0 (Bạc)
        random.generateData(cryptoBuf, (short) 0, (short) 16); // profileIv
        transientMk.setKey(cryptoBuf, (short) 64);
        aes.init(transientMk, Cipher.MODE_ENCRYPT, cryptoBuf, (short) 0, (short) 16);
        aes.doFinal(profileScratch, (short) 0, PROFILE_PLAIN_LEN, plain, (short) 80); // ciphertext
        transientMk.clearKey();

        JCSystem.beginTransaction();
        pin.update(plain, (short) (9 + count), (byte) 6);
        Util.arrayCopy(cryptoBuf, (short) 80, pinSalt, (short) 0, (short) 16);
        Util.arrayCopy(cryptoBuf, (short) 96, wrappedMkUser, (short) 0, (short) 16);
        Util.arrayCopy(cryptoBuf, (short) 112, wrappedMkAdmin, (short) 0, (short) 16);
        Util.arrayCopy(cryptoBuf, (short) 0, profileIv, (short) 0, (short) 16);
        Util.arrayCopy(plain, (short) 80, encryptedProfile, (short) 0, PROFILE_PLAIN_LEN);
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
