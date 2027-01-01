package io.github.ahmetdurmus1218.jarvis.deneme26;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;

/** A damaged copy is named piece by piece and mended; a wrong repair changes nothing. */
public final class PiecesTest {
    private static void same(Object a, Object b) { if (!a.equals(b)) throw new AssertionError(a + " is not " + b); }

    private static byte[] sha(byte[] b) throws Exception { return MessageDigest.getInstance("SHA-256").digest(b); }

    public static void main(String[] a) throws Exception {
        int size = Pieces.SIZE, n = 5;
        byte[] whole = new byte[size * 4 + 12345];
        new Random(7).nextBytes(whole);
        byte[][] piece = new byte[n][];
        ByteArrayOutputStream table = new ByteArrayOutputStream();
        for (int p = 0; p < n; p++) {
            piece[p] = Arrays.copyOfRange(whole, p * size, Math.min(whole.length, (p + 1) * size));
            table.write(sha(piece[p]), 0, 8);
        }
        String good = HexFormat.of().formatHex(sha(whole));
        Path dir = Files.createTempDirectory("pieces"), from = dir.resolve("from"), to = dir.resolve("to"), fix = dir.resolve("fix");
        Pieces x = new Pieces(table.toByteArray(), whole.length);
        Files.write(from, whole);
        try (FileChannel in = FileChannel.open(from); FileChannel out = FileChannel.open(to, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) { same(x.copy(in, out, p -> true), good); }
        same(x.bad.size(), 0);
        same(Arrays.equals(Files.readAllBytes(to), whole), true);

        byte[] hurt = whole.clone();
        hurt[size + 99] ^= 1;                                 // one bit
        Arrays.fill(hurt, 2 * size, 3 * size, (byte) 0);      // a hole
        hurt[whole.length - 1] ^= 64;                         // the short last piece
        Files.write(from, hurt);
        try (FileChannel in = FileChannel.open(from); FileChannel out = FileChannel.open(to, StandardOpenOption.WRITE)) { same(x.copy(in, out, p -> true).equals(good), false); }
        same(Pieces.ranges(x.bad), "1-2 4");
        same(x.empty, 1);
        same(x.badBytes(), 2L * size + 12345);
        same(Pieces.ranges(Pieces.parse("1-2 4")), "1-2 4");
        same(Pieces.parse("").size(), 0);

        Files.write(fix, "not a repair, but long enough".getBytes());
        try (FileChannel f = FileChannel.open(fix); FileChannel out = FileChannel.open(to, StandardOpenOption.WRITE)) { same(x.repair(f, out), -1); }
        // One good piece, one that is not what it says, and one cut off at the end.
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(Pieces.MARK);
        r.write(ByteBuffer.allocate(4).putInt(1).array()); r.write(piece[1]);
        r.write(ByteBuffer.allocate(4).putInt(2).array()); r.write(piece[3]);
        r.write(ByteBuffer.allocate(4).putInt(4).array()); r.write(piece[4], 0, 100);
        Files.write(fix, r.toByteArray());
        try (FileChannel f = FileChannel.open(fix); FileChannel out = FileChannel.open(to, StandardOpenOption.WRITE)) { same(x.repair(f, out), 1); }
        same(Pieces.ranges(x.bad), "2 4");
        r.reset();
        r.write(Pieces.MARK);
        for (int p : new int[] {2, 4}) { r.write(ByteBuffer.allocate(4).putInt(p).array()); r.write(piece[p]); }
        Files.write(fix, r.toByteArray());
        try (FileChannel f = FileChannel.open(fix); FileChannel out = FileChannel.open(to, StandardOpenOption.WRITE)) { same(x.repair(f, out), 2); }
        try (FileChannel in = FileChannel.open(to)) { same(x.sum(in, p -> true), good); }
        for (Path p : new Path[] {from, to, fix, dir}) Files.delete(p);
        System.out.println("pieces: named, mended, and a wrong repair refused");
    }
}
