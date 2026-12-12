package com.matcher.matchmate_backend.storage;

import java.util.OptionalDouble;

/**
 * Reads how long an MP4 / MOV clip runs from its {@code moov/mvhd} header, without decoding
 * it, so an upload can be held to the app's length limit even if the client was bypassed.
 */
public final class Mp4Probe {

    private Mp4Probe() {}

    /** Magic-number check for an MP4 family file: an "ftyp" box at offset 4. */
    public static boolean isMp4(byte[] bytes) {
        return bytes.length >= 12
                && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
    }

    /** Duration in seconds, or empty when the header cannot be found or is malformed. */
    public static OptionalDouble durationSeconds(byte[] b) {
        long moov = findBox(b, 0, b.length, "moov");
        if (moov < 0) return OptionalDouble.empty();
        long mvhd = findBox(b, boxBodyStart(b, moov), boxEnd(b, moov, b.length), "mvhd");
        if (mvhd < 0) return OptionalDouble.empty();

        int p = (int) boxBodyStart(b, mvhd);
        if (p + 4 > b.length) return OptionalDouble.empty();
        int version = b[p] & 0xff;
        p += 4; // version + flags
        long timescale;
        long duration;
        if (version == 1) {
            if (p + 28 > b.length) return OptionalDouble.empty();
            timescale = u32(b, p + 16);
            duration = u64(b, p + 20);
        } else {
            if (p + 16 > b.length) return OptionalDouble.empty();
            timescale = u32(b, p + 8);
            duration = u32(b, p + 12);
        }
        if (timescale <= 0) return OptionalDouble.empty();
        return OptionalDouble.of((double) duration / timescale);
    }

    /** Offset of the first box named {@code type} among the boxes in [from, to), or -1. */
    private static long findBox(byte[] b, long from, long to, String type) {
        long pos = from;
        while (pos + 8 <= to && pos + 8 <= b.length) {
            long size = u32(b, (int) pos);
            boolean named = b[(int) pos + 4] == type.charAt(0) && b[(int) pos + 5] == type.charAt(1)
                    && b[(int) pos + 6] == type.charAt(2) && b[(int) pos + 7] == type.charAt(3);
            long end = boxEnd(b, pos, to);
            if (named) return pos;
            if (end <= pos) return -1;
            pos = end;
        }
        return -1;
    }

    private static long boxBodyStart(byte[] b, long pos) {
        return pos + (u32(b, (int) pos) == 1 ? 16 : 8);
    }

    private static long boxEnd(byte[] b, long pos, long limit) {
        long size = u32(b, (int) pos);
        if (size == 0) return limit;
        if (size == 1) {
            if (pos + 16 > b.length) return limit;
            size = u64(b, (int) pos + 8);
        }
        return size < 8 ? pos : Math.min(pos + size, limit);
    }

    private static long u32(byte[] b, int p) {
        return ((b[p] & 0xffL) << 24) | ((b[p + 1] & 0xffL) << 16) | ((b[p + 2] & 0xffL) << 8) | (b[p + 3] & 0xffL);
    }

    private static long u64(byte[] b, int p) {
        return (u32(b, p) << 32) | u32(b, p + 4);
    }
}
