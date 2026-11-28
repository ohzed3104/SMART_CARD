package salon.card;

/** Unsigned big-endian values without Java Card's optional int type. */
public final class Amounts {
    private Amounts() {}

    public static short compare(byte[] a, short x, byte[] b, short y, short length) {
        for (short i = 0; i < length; i++) {
            short left = (short) (a[(short) (x+i)] & 255);
            short right = (short) (b[(short) (y+i)] & 255);
            if (left != right) return (short) (left - right);
        }
        return 0;
    }

    public static boolean zero(byte[] value, short offset, short length) {
        for (short i = 0; i < length; i++) {
            if (value[(short) (offset+i)] != 0) return false;
        }
        return true;
    }

    public static boolean add(byte[] dest, short at, byte[] value, short from, short length) {
        short carry = 0;
        for (short i = (short) (length - 1); i >= 0; i--) {
            short sum = (short) ((dest[(short) (at+i)] & 255)
                    + (value[(short) (from+i)] & 255) + carry);
            dest[(short) (at+i)] = (byte) sum;
            carry = (short) (sum >> 8);
        }
        return carry == 0;
    }

    /** Caller checks that the minuend is large enough. */
    public static void subtract(byte[] dest, short at, byte[] value, short from) {
        short borrow = 0;
        for (short i = 3; i >= 0; i--) {
            short difference = (short) ((dest[(short) (at+i)] & 255)
                    - (value[(short) (from+i)] & 255) - borrow);
            dest[(short) (at+i)] = (byte) difference;
            borrow = (short) (difference < 0 ? 1 : 0);
        }
    }

    public static void points(byte[] value, short at) {
        for (short pass = 0; pass < 4; pass++) {
            short remainder = 0;
            for (short i = 0; i < 4; i++) {
                short index = (short) (at+i);
                short digit = (short) ((remainder << 8) + (value[index] & 255));
                value[index] = (byte) (digit / 10);
                remainder = (short) (digit % 10);
            }
        }
    }
}
