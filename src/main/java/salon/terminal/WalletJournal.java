package salon.terminal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HexFormat;

final class WalletJournal {
    private final SecureCard card;
    private final Path pending;

    WalletJournal(SecureCard card, Path directory) throws IOException {
        this.card = card;
        Files.createDirectories(directory);
        pending = directory.resolve(HexFormat.of().formatHex(card.cardId()) + ".pending");
    }

    SecureCard.Reply create(int ins, byte[] amountFields) throws Exception {
        if (Files.exists(pending)) throw new IOException("Đang có giao dịch chờ");
        byte[] status = card.command(0x30, new byte[0]).requireSuccess();
        long previous = ByteBuffer.wrap(status, 8, 8).getLong();
        if (previous == -1L) throw new IOException("Đã hết mã giao dịch");
        byte[] record = ByteBuffer.allocate(9 + amountFields.length)
                .put((byte) ins).putLong(previous + 1).put(amountFields).array();
        try (FileChannel file = FileChannel.open(pending, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(record);
            while (buffer.hasRemaining()) file.write(buffer);
            file.force(true);
        }
        return retry();
    }

    SecureCard.Reply retry() throws Exception {
        byte[] record = read();
        SecureCard.Reply result = card.command(Byte.toUnsignedInt(record[0]), Arrays.copyOfRange(record, 1, record.length));
        if (result.status() == SecureCard.OK || result.status() == 0x6F10
                || result.status() == 0x6F11 || result.status() == 0x6F13
                || result.status() == 0x6A80) Files.delete(pending);
        return result;
    }

    SecureCard.Reply reconcile() throws Exception {
        byte[] record = read();
        byte[] status = card.command(0x30, new byte[0]).requireSuccess();
        ByteBuffer fields = ByteBuffer.wrap(status);
        long last = fields.getLong(8);
        long expected = ByteBuffer.wrap(record, 1, 8).getLong();
        int fieldLength = Byte.toUnsignedInt(status[20]);
        int responseOffset = 21 + fieldLength;
        if (last != expected || status[16] == 0 || status[19] != record[0]
                || !Arrays.equals(status, 21, responseOffset, record, 9, record.length)) {
            throw new IOException("Chưa có kết quả trùng khớp trên thẻ. Giao dịch vẫn chờ.");
        }
        int responseLength = Byte.toUnsignedInt(status[responseOffset]);
        if (status.length != responseOffset + 1 + responseLength) throw new IOException("Bản ghi thẻ không hợp lệ");
        SecureCard.Reply result = new SecureCard.Reply(Short.toUnsignedInt(fields.getShort(17)),
                Arrays.copyOfRange(status, responseOffset + 1, status.length));
        Files.delete(pending);
        return result;
    }

    private byte[] read() throws IOException {
        byte[] record = Files.readAllBytes(pending);
        if (record.length < 11) throw new IOException("Tệp giao dịch chờ cần được đối soát thủ công");
        int expected = switch (record[0]) {
            case 0x31 -> 13;
            case 0x32 -> 17;
            case 0x33 -> 11;
            default -> 0;
        };
        if (record.length != expected) throw new IOException("Bản ghi giao dịch chờ không hợp lệ");
        return record;
    }
}
