package salon.card;

import javacard.framework.JCSystem;
import javacard.framework.Util;

final class Wallet {
    static final byte CREDIT = 0x31;
    static final byte DEBIT = 0x32;
    static final byte REDEEM = 0x33;
    static final short OK = (short) 0x9000;
    static final short BAD_DATA = (short) 0x6A80;
    static final short CONFLICT = (short) 0x6F12;
    static final short LIMIT = (short) 0x6F13;

    private final byte[] totals = new byte[8];
    private final byte[] lastRequest = new byte[16];
    private final byte[] lastReply = new byte[20];
    private final byte[] scratch = JCSystem.makeTransientByteArray((short) 20, JCSystem.CLEAR_ON_DESELECT);
    private byte lastIns;
    private byte lastLength;
    private byte replyLength;
    private short lastStatus;

    short execute(byte ins, byte[] data, short length, byte[] limit, byte[] catalog, byte services) {
        short expected = (short) (ins == DEBIT ? 16 : ins == CREDIT ? 12 : 10);
        if (length != expected) return (short) 0x6700;
        if (Amounts.zero(data, (short) 0, (short) 8)) return BAD_DATA;
        if (ins != REDEEM && Amounts.zero(data, (short) 8, (short) 4)) return BAD_DATA;
        if (ins == DEBIT && Amounts.compare(data, (short) 12, data, (short) 8, (short) 4) > 0) {
            return BAD_DATA;
        }
        if (lastLength != 0 && Amounts.compare(data, (short) 0, lastRequest, (short) 0, (short) 8) == 0) {
            return ins == lastIns && length == lastLength
                    && Util.arrayCompare(data, (short) 0, lastRequest, (short) 0, length) == 0
                    ? lastStatus : CONFLICT;
        }
        Util.arrayCopyNonAtomic(lastRequest, (short) 0, scratch, (short) 0, (short) 8);
        short i = 7;
        while (i >= 0 && ++scratch[i] == 0) i--;
        if (i < 0 || Util.arrayCompare(data, (short) 0, scratch, (short) 0, (short) 8) != 0) return CONFLICT;

        short service = -1;
        if (ins == REDEEM) {
            for (short at = 0; at < (short) (services * 6); at += 6) {
                if (Util.arrayCompare(data, (short) 8, catalog, at, (short) 2) == 0) service = (short) (at + 2);
            }
            if (service < 0) return BAD_DATA;
        }

        Util.arrayCopyNonAtomic(totals, (short) 0, scratch, (short) 8, (short) 8);
        short result = OK;
        byte responseLength = 16;
        if (ins == CREDIT) {
            if (!Amounts.add(scratch, (short) 8, data, (short) 8, (short) 4)
                    || Amounts.compare(scratch, (short) 8, limit, (short) 0, (short) 4) > 0) result = LIMIT;
        } else if (ins == DEBIT) {
            if (Amounts.compare(scratch, (short) 8, data, (short) 8, (short) 4) < 0) {
                result = (short) 0x6F10;
            } else {
                Amounts.subtract(scratch, (short) 8, data, (short) 8);
                Util.arrayCopyNonAtomic(data, (short) 12, scratch, (short) 16, (short) 4);
                Amounts.points(scratch, (short) 16);
                if (!Amounts.add(scratch, (short) 12, scratch, (short) 16, (short) 4)) result = LIMIT;
                responseLength = 20;
            }
        } else if (Amounts.compare(scratch, (short) 12, catalog, service, (short) 4) < 0) {
            result = (short) 0x6F11;
        } else {
            Amounts.subtract(scratch, (short) 12, catalog, service);
        }
        JCSystem.beginTransaction();
        Util.arrayCopy(data, (short) 0, lastRequest, (short) 0, length);
        lastLength = (byte) length;
        lastIns = ins;
        lastStatus = result;
        replyLength = 0;
        if (result == OK) {
            Util.arrayCopy(scratch, (short) 8, totals, (short) 0, (short) 8);
            Util.arrayCopy(data, (short) 0, lastReply, (short) 0, (short) 8);
            if (ins == REDEEM) {
                Util.arrayCopy(catalog, service, lastReply, (short) 8, (short) 4);
                Util.arrayCopy(totals, (short) 4, lastReply, (short) 12, (short) 4);
            } else {
                Util.arrayCopy(scratch, (short) 8, lastReply, (short) 8, (short) (responseLength - 8));
            }
            replyLength = responseLength;
        }
        JCSystem.commitTransaction();
        return result;
    }

    short reply(byte[] out) {
        return Util.arrayCopyNonAtomic(lastReply, (short) 0, out, (short) 0, replyLength);
    }

    short status(byte[] out) {
        Util.arrayCopyNonAtomic(totals, (short) 0, out, (short) 0, (short) 8);
        Util.arrayCopyNonAtomic(lastRequest, (short) 0, out, (short) 8, (short) 8);
        out[16] = (byte) (lastLength == 0 ? 0 : lastStatus == OK ? 1 : 2);
        Util.setShort(out, (short) 17, lastStatus);
        out[19] = lastIns;
        byte payloadLength = (byte) (lastLength == 0 ? 0 : lastLength - 8);
        out[20] = payloadLength;
        short offset = Util.arrayCopyNonAtomic(lastRequest, (short) 8, out, (short) 21, payloadLength);
        out[offset++] = replyLength;
        return Util.arrayCopyNonAtomic(lastReply, (short) 0, out, offset, replyLength);
    }
}
