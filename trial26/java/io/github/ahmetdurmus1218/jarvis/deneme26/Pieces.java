package io.github.ahmetdurmus1218.jarvis.deneme26;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Locale;
import java.util.TreeSet;

/** The 26B's file in pieces of 8 MB: which of them are damaged, and putting good ones in their place.
 * The table holds the first 8 bytes of each piece's SHA-256; the whole file is checked with its full SHA-256 afterwards. */
final class Pieces {
    static final int SIZE = 8 << 20;
    /** The first bytes of a repair file; then, again and again, a piece's number (4 bytes) and the piece. */
    static final byte[] MARK = "RICK-ONARMA-1\n".getBytes(StandardCharsets.US_ASCII);

    interface Percent { boolean at(int percent); }

    private final byte[] table;
    private final long bytes;
    /** Damaged pieces, and how many of them are nothing but zeros (a download that never got there). */
    final TreeSet<Integer> bad = new TreeSet<>();
    int empty;

    Pieces(byte[] table, long bytes) {
        if (table.length != 8 * ((bytes + SIZE - 1) / SIZE)) throw new IllegalArgumentException("the table does not fit the file");
        this.table = table;
        this.bytes = bytes;
    }

    int count() { return table.length / 8; }

    int length(int piece) { return (int) Math.min(SIZE, bytes - (long) piece * SIZE); }

    private static boolean fill(FileChannel in, ByteBuffer b, long at) throws IOException {
        while (b.hasRemaining()) {
            int n = in.read(b, at + b.position());
            if (n < 0) return false;
        }
        b.flip();
        return true;
    }

    private boolean good(int piece, ByteBuffer b) throws NoSuchAlgorithmException {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(b.duplicate());
        return Arrays.equals(Arrays.copyOf(d.digest(), 8), Arrays.copyOfRange(table, piece * 8, piece * 8 + 8));
    }

    private static boolean zeros(ByteBuffer b) {
        ByteBuffer x = b.duplicate();
        while (x.remaining() >= 8) if (x.getLong() != 0) return false;
        while (x.hasRemaining()) if (x.get() != 0) return false;
        return true;
    }

    /** Copies the file and notes the damaged pieces. Returns its SHA-256, or null if it was stopped. */
    String copy(FileChannel in, FileChannel out, Percent percent) throws IOException, NoSuchAlgorithmException {
        bad.clear();
        empty = 0;
        MessageDigest whole = MessageDigest.getInstance("SHA-256");
        ByteBuffer b = ByteBuffer.allocateDirect(SIZE);
        for (int p = 0; p < count(); p++) {
            if (!percent.at((int) (100L * p / count()))) return null;
            boolean ok = false;
            // A second look: now and then it is the reading, not the file.
            for (int look = 0; look < 2 && !ok; look++) {
                b.clear().limit(length(p));
                if (!fill(in, b, (long) p * SIZE)) throw new EOFException("dosya kısa");
                ok = good(p, b);
            }
            if (!ok) {
                bad.add(p);
                if (zeros(b)) empty++;
            }
            whole.update(b.duplicate());
            long at = (long) p * SIZE;
            while (b.hasRemaining()) at += out.write(b, at);
        }
        return hex(whole);
    }

    /** Puts the pieces of a repair file in their places. Returns how many it put, or -1 if it is not a repair file. */
    int repair(FileChannel fix, FileChannel out) throws IOException, NoSuchAlgorithmException {
        ByteBuffer head = ByteBuffer.allocate(MARK.length);
        if (!fill(fix, head, 0) || !Arrays.equals(head.array(), MARK)) return -1;
        long at = MARK.length;
        int put = 0;
        ByteBuffer b = ByteBuffer.allocateDirect(SIZE), number = ByteBuffer.allocate(4);
        while (true) {
            number.clear();
            if (!fill(fix, number, at)) return put;
            int p = number.getInt();
            if (p < 0 || p >= count()) return put;
            b.clear().limit(length(p));
            if (!fill(fix, b, at + 4)) return put;
            at += 4 + length(p);
            if (!bad.contains(p) || !good(p, b)) continue;
            long to = (long) p * SIZE;
            while (b.hasRemaining()) to += out.write(b, to);
            bad.remove(p);
            put++;
        }
    }

    /** The SHA-256 of a whole file, or null if it was stopped. */
    String sum(FileChannel in, Percent percent) throws IOException, NoSuchAlgorithmException {
        MessageDigest whole = MessageDigest.getInstance("SHA-256");
        ByteBuffer b = ByteBuffer.allocateDirect(SIZE);
        for (int p = 0; p < count(); p++) {
            if (!percent.at((int) (100L * p / count()))) return null;
            b.clear().limit(length(p));
            if (!fill(in, b, (long) p * SIZE)) throw new EOFException("dosya kısa");
            whole.update(b.duplicate());
        }
        return hex(whole);
    }

    long badBytes() {
        long n = 0;
        for (int p : bad) n += length(p);
        return n;
    }

    /** "3 7-9 1721" */
    static String ranges(TreeSet<Integer> pieces) {
        StringBuilder s = new StringBuilder();
        int from = -1, last = -2;
        for (int p : pieces) {
            if (p != last + 1) {
                if (from >= 0) s.append(from == last ? "" + from : from + "-" + last).append(' ');
                from = p;
            }
            last = p;
        }
        if (from >= 0) s.append(from == last ? "" + from : from + "-" + last);
        return s.toString();
    }

    static TreeSet<Integer> parse(String ranges) {
        TreeSet<Integer> out = new TreeSet<>();
        for (String r : ranges.trim().split(" ")) {
            if (r.isEmpty()) continue;
            String[] w = r.split("-");
            for (int p = Integer.parseInt(w[0]); p <= Integer.parseInt(w[w.length - 1]); p++) out.add(p);
        }
        return out;
    }

    private static String hex(MessageDigest d) {
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format(Locale.ROOT, "%02x", x));
        return s.toString();
    }
}
