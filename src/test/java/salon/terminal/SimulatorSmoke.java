package salon.terminal;

import com.licel.jcardsim.base.Simulator;
import javacard.framework.AID;
import salon.card.SalonApplet;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public final class SimulatorSmoke {
    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] EMPTY = new byte[0];

    public static void main(String[] args) throws Exception {
        byte[] bootstrap = HEX.parseHex("2b7e151628aed2a6abf7158809cf4f3c");
        assertBytes(SecureCard.cmac(bootstrap, EMPTY), HEX.parseHex("bb1d6929e95937287fa37d129b756746"));
        byte[] root = HEX.parseHex("11111111111111111111111111111111");
        byte[] adminRoot = HEX.parseHex("22222222222222222222222222222222");
        byte[] id = HEX.parseHex("1234567890abcdef1234567890abcdef");
        byte[] shortPin = ascii("123456");
        byte[] permanentPin = ascii("654321");
        Simulator simulator = new Simulator();
        AID aid = new AID(SecureCard.AID, (short) 0, (byte) SecureCard.AID.length);
        byte[] install = ByteBuffer.allocate(19).put((byte) 0).put((byte) 0).put((byte) 16).put(bootstrap).array();
        simulator.installApplet(aid, SalonApplet.class, install, (short) 0, (byte) install.length);

        SecureCard.Transport transport = cmd -> new ResponseAPDU(simulator.transmitCommand(cmd.getBytes()));
        SecureCard card = new SecureCard(transport);
        check(transport.send(new CommandAPDU(0x80, 0x31, 0, 0, new byte[52], 256)).getSW() == 0x6982,
                "Nạp tiền thiếu xác thực");
        card.authenticate(0, bootstrap);
        byte[] configuration = ByteBuffer.allocate(60).put(id).put((byte) 1)
                .put(SecureCard.derive(root, id, 1, 1)).put(SecureCard.derive(adminRoot, id, 1, 2))
                .putInt(1_000_000).put((byte) 1).putShort((short) 1).putInt(1).array();
        card.command(0x1F, configuration).requireSuccess();
        card = new SecureCard(transport);
        assertBytes(card.cardId(), id);
        card.authenticate(2, adminRoot);
        byte[] name = "Khách thử".getBytes(StandardCharsets.UTF_8);
        byte[] profile = ByteBuffer.allocate(15 + name.length).putLong(21).put((byte) name.length)
                .put(name).put(shortPin).array();
        card.command(0x20, profile).requireSuccess();
        System.out.println("[1] Cap the ao va ho so khach hang thanh cong");

        card = new SecureCard(transport);
        card.authenticate(1, root);
        sw(card, 0x21, EMPTY, 0x6982);
        sw(card, 0x12, shortPin, 0x9000);
        sw(card, 0x21, EMPTY, 0x6985);
        sw(card, 0x13, permanentPin, 0x9000);
        sw(card, 0x12, permanentPin, 0x9000);
        byte[] loaded = card.command(0x21, EMPTY).requireSuccess();
        assertBytes(Arrays.copyOfRange(loaded, 9, 9 + name.length), name);
        System.out.println("[2] Xac thuc may quay, doi PIN tam va doc ho so thanh cong");
        var credit = card.command(0x31, tx(1, 40_000));
        check(credit.status() == 0x9000 && number(credit.data(), 8) == 40_000, "Nạp 40000");
        System.out.println("[3] Nap 40.000 dong: so du 40.000 dong");
        assertBytes(card.command(0x31, tx(1, 40_000)).requireSuccess(), credit.data());
        sw(card, 0x31, tx(1, 40_001), 0x6F12);
        byte[] debit = card.command(0x32, tx(2, 15_000, 10_001)).requireSuccess();
        check(number(debit, 8) == 25_000 && number(debit, 12) == 1 && number(debit, 16) == 1,
                "Thanh toán và tính điểm");
        System.out.println("[4] Thanh toan 15.000 dong: con 25.000 dong, tich 1 diem");
        sw(card, 0x32, tx(3, 26_000, 0), 0x6F10);
        sw(card, 0x32, tx(3, 26_000, 0), 0x6F10);
        byte[] redemption = ByteBuffer.allocate(10).putLong(4).putShort((short) 1).array();
        check(number(card.command(0x33, redemption).requireSuccess(), 12) == 0, "Đổi điểm");
        System.out.println("[5] Doi dich vu bang 1 diem: con 0 diem");

        Path journalDir = Files.createTempDirectory("salon-smoke");
        try {
            boolean[] drop = {true};
            SecureCard.Transport unreliable = cmd -> {
                ResponseAPDU reply = transport.send(cmd);
                if (cmd.getINS() == 0x32 && drop[0]) {
                    drop[0] = false;
                    throw new IOException("Giả lập mất phản hồi");
                }
                return reply;
            };
            SecureCard dropping = new SecureCard(unreliable);
            dropping.authenticate(1, root);
            sw(dropping, 0x12, permanentPin, 0x9000);
            try {
                new WalletJournal(dropping, journalDir).create(0x32, ByteBuffer.allocate(8).putInt(10_000).putInt(9_999).array());
                throw new AssertionError("Không mất phản hồi");
            } catch (IOException expected) {
                check(!drop[0], "Phải gửi yêu cầu trước khi mất phản hồi");
            }
            card = new SecureCard(transport);
            card.authenticate(1, root);
            WalletJournal retrying = new WalletJournal(card, journalDir);
            check(retrying.retry().status() == 0x6982, "Gửi lại cần xác thực PIN");
            sw(card, 0x12, permanentPin, 0x9000);
            byte[] retried = retrying.retry().requireSuccess();
            check(number(retried, 8) == 15_000 && number(retried, 16) == 0, "Gửi lại đúng một lần");

            drop[0] = true;
            dropping = new SecureCard(unreliable);
            dropping.authenticate(1, root);
            sw(dropping, 0x12, permanentPin, 0x9000);
            try {
                new WalletJournal(dropping, journalDir).create(0x32,
                        ByteBuffer.allocate(8).putInt(10_000).putInt(10_000).array());
                throw new AssertionError("Không mất phản hồi");
            } catch (IOException expected) {
                check(!drop[0], "Phải gửi yêu cầu trước khi mất phản hồi");
            }
            card = new SecureCard(transport);
            card.authenticate(2, adminRoot);
            byte[] reconciled = new WalletJournal(card, journalDir).reconcile().requireSuccess();
            check(number(reconciled, 8) == 5_000 && number(reconciled, 16) == 1, "Đối soát không cần PIN");
            System.out.println("[6] Mat phan hoi: gui lai va doi soat khong tru trung");
            sw(card, 0x31, tx(7, 0), 0x6A80);
            sw(card, 0x31, tx(7, 1_000_000), 0x6F13);
        } finally {
            try (var listing = Files.list(journalDir)) {
                for (Path file : listing.toList()) Files.delete(file);
            }
            Files.delete(journalDir);
        }

        sw(card, 0x12, shortPin, 0x63C2);
        sw(card, 0x12, shortPin, 0x63C1);
        sw(card, 0x12, shortPin, 0x6983);
        simulator.reset();
        card = new SecureCard(transport);
        card.authenticate(2, adminRoot);
        byte[] status = card.command(0x30, EMPTY).requireSuccess();
        check(number(status, 0) == 5_000 && status[16] == 2, "Đối soát khi PIN khóa");
        sw(card, 0x14, shortPin, 0x9000);
        sw(card, 0x12, shortPin, 0x9000);
        sw(card, 0x13, permanentPin, 0x9000);
        sw(card, 0x12, permanentPin, 0x9000);
        assertBytes(card.command(0x30, EMPTY).requireSuccess(), status);
        byte[] recoveredProfile = card.command(0x21, EMPTY).requireSuccess();
        assertBytes(Arrays.copyOfRange(recoveredProfile, 9, 9 + name.length), name);
        byte[] cryptoSnap = card.command(0x23, EMPTY).requireSuccess();
        check(cryptoSnap.length == 96, "Inspect crypto snapshot 96 bytes");
        System.out.println("[7] Khoa va mo khoa PIN: giai boc MK Admin, giu nguyen ho so ma hoa, so du 5.000 dong va 1 diem");

        CommandAPDU[] previous = new CommandAPDU[1];
        SecureCard guarded = new SecureCard(cmd -> {
            if (cmd.getINS() == 0x12) previous[0] = cmd;
            return transport.send(cmd);
        });
        guarded.authenticate(1, root);
        sw(guarded, 0x12, permanentPin, 0x9000);
        byte[] corrupted = previous[0].getData();
        corrupted[21] ^= 1;
        check(transport.send(new CommandAPDU(0x80, 0x12, 0, 0, corrupted, 256)).getSW() == 0x6982, "MAC sửa");
        check(transport.send(previous[0]).getSW() == 0x6982, "Phát lại frame");
        System.out.println("[8] Tu choi APDU bi sua va frame phat lai");
        System.out.println("PASS: demo jCardSim");
    }

    private static int number(byte[] data, int offset) {
        return ByteBuffer.wrap(data).getInt(offset);
    }

    private static byte[] tx(long id, int... amounts) {
        ByteBuffer bytes = ByteBuffer.allocate(8 + 4 * amounts.length).putLong(id);
        for (int amount : amounts) bytes.putInt(amount);
        return bytes.array();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static void sw(SecureCard card, int ins, byte[] payload, int expected) throws Exception {
        int actual = card.command(ins, payload).status();
        check(actual == expected, "INS %02X: SW %04X, cần %04X".formatted(ins, actual, expected));
    }

    private static void assertBytes(byte[] actual, byte[] expected) {
        check(Arrays.equals(actual, expected), "Dữ liệu phản hồi khác dự kiến");
    }

    private static void check(boolean correct, String condition) {
        if (!correct) throw new AssertionError(condition);
    }
}
