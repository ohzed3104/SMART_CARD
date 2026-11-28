package salon.terminal;

import java.io.Console;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.smartcardio.Card;
import javax.smartcardio.TerminalFactory;

public final class Main {
    private static final HexFormat HEX = HexFormat.of();

    private Main() {}

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception failure) {
            System.err.println(failure.getMessage());
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        Console console = System.console();
        if (console == null || args.length == 0) {
            throw new IOException("Chạy trong terminal: personalize | enroll | verify-status | profile |"
                    + " update | attach-photo | change-pin | unblock | credit | debit | redeem | retry | reconcile");
        }
        var readers = TerminalFactory.getDefault().terminals().list();
        var reader = readers.stream().filter(candidate -> {
            try {
                return candidate.isCardPresent();
            } catch (javax.smartcardio.CardException error) {
                return false;
            }
        }).findFirst().orElseThrow(() -> new IOException("Không tìm thấy thẻ PC/SC"));
        Card connection = reader.connect("*");
        try {
            connection.beginExclusive();
            try {
                operate(console, new SecureCard(connection.getBasicChannel()::transmit), args);
            } finally {
                connection.endExclusive();
            }
        } finally {
            connection.disconnect(true);
        }
    }

    private static void operate(Console console, SecureCard card, String[] args) throws Exception {
        String operation = args[0];
        int role = switch (operation) {
            case "personalize" -> 0;
            case "enroll", "update", "attach-photo", "unblock", "reconcile" -> 2;
            default -> 1;
        };
        byte[] key = key(console, role == 0 ? "Khóa bootstrap" : role == 2 ? "Khóa gốc quản trị" : "Khóa gốc quầy");
        try {
            card.authenticate(role, key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
        WalletJournal journal = new WalletJournal(card, Path.of("salon-data", "pending"));
        byte[] result;
        switch (operation) {
            case "personalize" -> {
                count(args, 3);
                String[] services = args[2].split(",");
                if (services.length < 1 || services.length > 8) throw new IOException("Cần 1 đến 8 dịch vụ");
                byte[] cardId = reserveCardId();
                byte[] terminalRoot = key(console, "Khóa gốc quầy");
                byte[] adminRoot = key(console, "Khóa gốc quản trị");
                ByteBuffer payload = ByteBuffer.allocate(54 + 6 * services.length);
                try {
                    payload.put(cardId).put((byte) 1).put(SecureCard.derive(terminalRoot, cardId, 1, 1))
                            .put(SecureCard.derive(adminRoot, cardId, 1, 2)).putInt(amount(args[1], false))
                            .put((byte) services.length);
                    for (String service : services) {
                        String[] parts = service.split(":", -1);
                        if (parts.length != 2) throw new IOException("Dịch vụ phải có dạng mã:điểm");
                        payload.putShort(serviceCode(parts[0])).putInt(amount(parts[1], false));
                    }
                    card.command(0x1F, payload.array()).requireSuccess();
                    System.out.println("Mã thẻ " + HEX.formatHex(cardId));
                } finally {
                    Arrays.fill(terminalRoot, (byte) 0);
                    Arrays.fill(adminRoot, (byte) 0);
                    Arrays.fill(payload.array(), (byte) 0);
                }
            }
            case "enroll" -> {
                count(args, 3);
                byte[] name = name(args[2]);
                byte[] id = HEX.parseHex(args[1]);
                if (id.length != 8) throw new IOException("Mã khách phải gồm 16 ký tự hex");
                if (ByteBuffer.wrap(id).getLong() == 0) throw new IOException("Mã khách phải khác 0");
                byte[] initial = pin(console, "PIN tạm");
                byte[] payload = ByteBuffer.allocate(15 + name.length).put(id).put((byte) name.length)
                        .put(name).put(initial).array();
                Arrays.fill(initial, (byte) 0);
                try {
                    reserveCustomerId(id, card.cardId());
                    card.command(0x20, payload).requireSuccess();
                } finally {
                    Arrays.fill(payload, (byte) 0);
                }
                System.out.println("Đã cấp hồ sơ");
            }
            case "change-pin" -> {
                verify(console, card);
                secretCommand(card, 0x13, pin(console, "PIN mới"));
                System.out.println("Đã đổi PIN");
            }
            case "unblock" -> {
                secretCommand(card, 0x14, pin(console, "PIN tạm mới"));
                System.out.println("Đã mở khóa PIN");
            }
            case "profile" -> {
                verify(console, card);
                result = card.command(0x21, new byte[0]).requireSuccess();
                String id = HEX.formatHex(result, 0, 8);
                int length = Byte.toUnsignedInt(result[8]);
                System.out.printf("%s | %s | hạng %d%n", id,
                        new String(result, 9, length, StandardCharsets.UTF_8), result[9 + length]);
                Path image = Path.of("salon-data", "photos", id + ".jpg");
                if (Files.isRegularFile(image)) System.out.println("Ảnh hồ sơ " + image.toAbsolutePath());
            }
            case "update" -> {
                count(args, 3);
                byte[] name = name(args[1]);
                int tier = Integer.parseInt(args[2]);
                if (tier < 0 || tier > 2) throw new IOException("Hạng phải từ 0 đến 2");
                verify(console, card);
                card.command(0x22, ByteBuffer.allocate(name.length + 2)
                        .put((byte) name.length).put(name).put((byte) tier).array()).requireSuccess();
                System.out.println("Đã cập nhật hồ sơ");
            }
            case "attach-photo" -> {
                count(args, 2);
                verify(console, card);
                byte[] profile = card.command(0x21, new byte[0]).requireSuccess();
                String id = HEX.formatHex(profile, 0, 8);
                Path source = Path.of(args[1]);
                try (var input = Files.newInputStream(source)) {
                    if (input.read() != 0xFF || input.read() != 0xD8 || input.read() != 0xFF) {
                        throw new IOException("Ảnh hồ sơ cần là tệp JPEG");
                    }
                }
                Path photos = Files.createDirectories(Path.of("salon-data", "photos"));
                Path staging = Files.createTempFile(photos, "photo-", ".tmp");
                try {
                    Files.copy(source, staging, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(staging, photos.resolve(id + ".jpg"), StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(staging);
                }
                System.out.println("Đã lưu ảnh hồ sơ");
            }
            case "verify-status" -> {
                verify(console, card);
                byte[] status = card.command(0x30, new byte[0]).requireSuccess();
                ByteBuffer values = ByteBuffer.wrap(status);
                System.out.printf("Số dư %d đồng | %d điểm | tx cuối %s | trạng thái %d | SW %04X%n",
                        Integer.toUnsignedLong(values.getInt()), Integer.toUnsignedLong(values.getInt()),
                        Long.toUnsignedString(values.getLong()), values.get(), Short.toUnsignedInt(values.getShort()));
            }
            case "credit" -> {
                count(args, 2);
                int value = amount(args[1], false);
                if (!"CO".equals(console.readLine("Xác nhận đã nhận tiền, nhập CO: "))) {
                    throw new IOException("Chưa xác nhận nhận tiền");
                }
                verify(console, card);
                print(journal.create(0x31, ByteBuffer.allocate(4).putInt(value).array()));
            }
            case "debit" -> {
                count(args, 3);
                int total = amount(args[1], false);
                int eligible = amount(args[2], true);
                if (Integer.compareUnsigned(total, eligible) < 0) throw new IOException("Tiền đủ điều kiện vượt tổng tiền");
                verify(console, card);
                print(journal.create(0x32, ByteBuffer.allocate(8).putInt(total).putInt(eligible).array()));
            }
            case "redeem" -> {
                count(args, 2);
                short service = serviceCode(args[1]);
                verify(console, card);
                print(journal.create(0x33, ByteBuffer.allocate(2).putShort(service).array()));
            }
            case "retry" -> {
                verify(console, card);
                print(journal.retry());
            }
            case "reconcile" -> print(journal.reconcile());
            default -> throw new IOException("Lệnh không hỗ trợ: " + operation);
        }
    }

    static void print(SecureCard.Reply reply) {
        System.out.printf("SW %04X | %s%n", reply.status(), HEX.formatHex(reply.data()));
    }

    private static void verify(Console console, SecureCard card) throws Exception {
        secretCommand(card, 0x12, pin(console, "PIN khách hàng"));
    }

    private static void secretCommand(SecureCard card, int instruction, byte[] data) throws Exception {
        try {
            card.command(instruction, data).requireSuccess();
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private static byte[] pin(Console console, String prompt) throws IOException {
        char[] input = console.readPassword("%s: ", prompt);
        if (input == null) throw new IOException("Thiếu PIN");
        try {
            if (input.length != 6) throw new IOException("PIN cần đúng 6 chữ số");
            byte[] pin = new byte[6];
            for (int i = 0; i < 6; i++) {
                if (input[i] < '0' || input[i] > '9') throw new IOException("PIN chỉ nhận chữ số ASCII");
                pin[i] = (byte) input[i];
            }
            return pin;
        } finally {
            Arrays.fill(input, '\0');
        }
    }

    private static byte[] key(Console console, String prompt) throws IOException {
        char[] input = console.readPassword("%s (32 ký tự hex): ", prompt);
        if (input == null) throw new IOException("Thiếu khóa");
        try {
            if (input.length != 32) throw new IOException("Khóa AES-128 cần 32 ký tự hex");
            return HEX.parseHex(input, 0, input.length);
        } finally {
            Arrays.fill(input, '\0');
        }
    }

    private static int amount(String input, boolean zeroAllowed) throws IOException {
        long value = Long.parseLong(input);
        if (value < (zeroAllowed ? 0 : 1) || value > 0xFFFFFFFFL) throw new IOException("Số tiền hoặc điểm ngoài phạm vi");
        return (int) value;
    }

    private static short serviceCode(String value) throws IOException {
        int code = Integer.parseInt(value);
        if (code < 1 || code > 65535) throw new IOException("Mã dịch vụ ngoài phạm vi");
        return (short) code;
    }

    private static byte[] name(String value) throws IOException {
        byte[] name = value.getBytes(StandardCharsets.UTF_8);
        if (value.isBlank() || name.length > 64) throw new IOException("Họ tên cần 1–64 byte UTF-8");
        return name;
    }

    private static void count(String[] args, int count) throws IOException {
        if (args.length != count) throw new IOException("Sai số lượng tham số");
    }

    private static byte[] reserveCardId() throws IOException {
        Path issued = Files.createDirectories(Path.of("salon-data", "issued"));
        byte[] id = new byte[16];
        SecureRandom random = new SecureRandom();
        while (true) {
            random.nextBytes(id);
            try {
                Files.createFile(issued.resolve(HEX.formatHex(id)));
                return id;
            } catch (java.nio.file.FileAlreadyExistsException collision) {
                // Another issuance reserved this identifier first.
            }
        }
    }

    private static void reserveCustomerId(byte[] customerId, byte[] cardId) throws IOException {
        Path registry = Files.createDirectories(Path.of("salon-data", "customers"));
        Path entry = registry.resolve(HEX.formatHex(customerId));
        String owner = HEX.formatHex(cardId);
        try {
            Files.writeString(entry, owner, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (java.nio.file.FileAlreadyExistsException existing) {
            if (!Files.readString(entry).equals(owner)) throw new IOException("Mã khách đã được cấp cho thẻ khác");
        }
    }
}
