package salon.terminal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

final class SecureCard {
    static final byte[] AID = {(byte) 0xF0, 0x53, 0x41, 0x4C, 0x4F, 0x4E, 1};
    static final int OK = 0x9000;

    interface Transport {
        ResponseAPDU send(CommandAPDU command) throws Exception;
    }

    record Reply(int status, byte[] data) {
        byte[] requireSuccess() throws IOException {
            if (status != OK) throw new IOException("SW %04X".formatted(status));
            return data;
        }
    }

    private final Transport transport;
    private final SecureRandom random = new SecureRandom();
    private final byte[] cardId;
    private final int version;
    private byte[] macKey;
    private byte[] encryptionKey;
    private long counter;
    private boolean open;

    SecureCard(Transport transport) throws Exception {
        this(transport, AID);
    }

    SecureCard(Transport transport, byte[] aid) throws Exception {
        this.transport = transport;
        byte[] selected = outer(transport.send(new CommandAPDU(0, 0xA4, 4, 0, aid, 256)));
        if (selected.length != 19 || selected[0] != 1) throw new IOException("Phản hồi SELECT không hợp lệ");
        cardId = Arrays.copyOfRange(selected, 2, 18);
        version = selected[18] & 255;
    }

    byte[] cardId() {
        return cardId.clone();
    }

    void authenticate(int role, byte[] rootOrBootstrap) throws Exception {
        open = false;
        counter = 0;
        byte[] key = role == 0 ? rootOrBootstrap.clone() : derive(rootOrBootstrap, cardId, version, role);
        try {
            byte[] nonce = new byte[16];
            random.nextBytes(nonce);
            byte[] request = ByteBuffer.allocate(17).put((byte) role).put(nonce).array();
            byte[] challenge = send(0x10, request);
            if (challenge.length != 33 || (challenge[16] & 255) != version) {
                throw new IOException("Sai phiên bản hoặc độ dài challenge");
            }
            byte[] transcript = ByteBuffer.allocate(52).put((byte) 1).put((byte) 1)
                    .put((byte) version).put((byte) role).put(cardId).put(nonce).put(challenge, 0, 16).array();
            checkTag(cmac(key, transcript), Arrays.copyOfRange(challenge, 17, 33));
            transcript[0] = 2;
            byte[] confirmation = send(0x11, cmac(key, transcript));
            transcript[0] = 5;
            checkTag(cmac(key, transcript), confirmation);
            transcript[0] = 3;
            macKey = cmac(key, transcript);
            transcript[0] = 4;
            encryptionKey = cmac(key, transcript);
            open = true;
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    Reply command(int ins, byte[] payload) throws Exception {
        if (!open || counter == 0xFFFFFFFFL) throw new IOException("Cần xác thực lại phiên");
        if (payload.length > 191) throw new IllegalArgumentException("Payload quá dài");
        counter++;
        byte[] iv = new byte[16];
        random.nextBytes(iv);
        byte[] plaintext = new byte[(payload.length + 16) & ~15];
        plaintext[0] = (byte) payload.length;
        System.arraycopy(payload, 0, plaintext, 1, payload.length);
        try {
            byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, encryptionKey, iv, plaintext);
            byte[] signed = ByteBuffer.allocate(22 + ciphertext.length).put((byte) 0x61)
                    .put((byte) ins).putInt((int) counter).put(iv).put(ciphertext).array();
            byte[] frame = ByteBuffer.allocate(signed.length - 2 + 16)
                    .put(signed, 2, signed.length - 2).put(cmac(macKey, signed)).array();
            byte[] response = send(ins, frame);
            if (response.length < 52 || response.length > 228 || ((response.length - 36) & 15) != 0) {
                throw new IOException("Độ dài phản hồi bảo mật không hợp lệ");
            }
            int tagOffset = response.length - 16;
            byte[] authenticated = ByteBuffer.allocate(tagOffset + 2)
                    .put((byte) 0x62).put((byte) ins).put(response, 0, tagOffset).array();
            checkTag(cmac(macKey, authenticated), Arrays.copyOfRange(response, tagOffset, response.length));
            if (ByteBuffer.wrap(response).getInt() != (int) counter) throw new IOException("Sai bộ đếm phản hồi");
            byte[] decoded = crypt(Cipher.DECRYPT_MODE, encryptionKey, Arrays.copyOfRange(response, 4, 20),
                    Arrays.copyOfRange(response, 20, tagOffset));
            int length = decoded[0] & 255;
            if (length < 2 || length >= decoded.length) throw new IOException("Payload phản hồi không hợp lệ");
            int sw = Short.toUnsignedInt(ByteBuffer.wrap(decoded, 1, 2).getShort());
            return new Reply(sw, Arrays.copyOfRange(decoded, 3, 1 + length));
        } catch (Exception error) {
            open = false;
            throw error;
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private byte[] send(int ins, byte[] data) throws Exception {
        return outer(transport.send(new CommandAPDU(0x80, ins, 0, 0, data, 256)));
    }

    private static byte[] outer(ResponseAPDU response) throws IOException {
        if (response.getSW() != OK) throw new IOException("APDU SW %04X".formatted(response.getSW()));
        return response.getData();
    }

    static byte[] derive(byte[] root, byte[] cardId, int version, int role) throws GeneralSecurityException {
        return cmac(root, ByteBuffer.allocate(20).put((byte) 0x53).put((byte) 0x4B)
                .put((byte) version).put((byte) role).put(cardId).array());
    }

    private static void checkTag(byte[] expected, byte[] actual) throws IOException {
        if (!MessageDigest.isEqual(expected, actual)) throw new IOException("Xác thực MAC thất bại");
    }

    private static byte[] crypt(int mode, byte[] key, byte[] iv, byte[] payload) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(payload);
    }

    static byte[] cmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        byte[] subkey = doubleBlock(aes.doFinal(new byte[16]));
        int blocks = Math.max(1, (data.length + 15) / 16);
        byte[] state = new byte[16];
        for (int block = 0; block < blocks - 1; block++) {
            for (int i = 0; i < 16; i++) state[i] ^= data[16 * block + i];
            state = aes.doFinal(state);
        }
        int start = 16 * (blocks - 1);
        int remaining = data.length - start;
        if (remaining < 16) {
            subkey = doubleBlock(subkey);
            state[remaining] ^= (byte) 0x80;
        }
        for (int i = 0; i < remaining; i++) state[i] ^= data[start + i];
        for (int i = 0; i < 16; i++) state[i] ^= subkey[i];
        return aes.doFinal(state);
    }

    private static byte[] doubleBlock(byte[] block) {
        byte[] result = new byte[16];
        int carry = 0;
        for (int i = 15; i >= 0; i--) {
            int value = Byte.toUnsignedInt(block[i]);
            result[i] = (byte) ((value << 1) | carry);
            carry = value >>> 7;
        }
        if (carry != 0) result[15] ^= (byte) 0x87;
        return result;
    }
}
