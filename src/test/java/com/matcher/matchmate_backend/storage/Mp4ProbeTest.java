package com.matcher.matchmate_backend.storage;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class Mp4ProbeTest {

    /** ftyp + (optional leading mdat) + moov{ mvhd } with the given timescale / duration. */
    public static byte[] clip(int version, long timescale, long duration, boolean mdatFirst) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(box("ftyp", "isom".getBytes(), new byte[8]));
        if (mdatFirst) out.writeBytes(box("mdat", new byte[40]));

        ByteBuffer body = ByteBuffer.allocate(version == 1 ? 112 : 100);
        body.put((byte) version).put(new byte[3]);
        if (version == 1) {
            body.putLong(0).putLong(0).putInt((int) timescale).putLong(duration);
        } else {
            body.putInt(0).putInt(0).putInt((int) timescale).putInt((int) duration);
        }
        out.writeBytes(box("moov", box("mvhd", body.array())));
        return out.toByteArray();
    }

    private static byte[] box(String type, byte[]... parts) {
        int size = 8;
        for (byte[] p : parts) size += p.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        b.putInt(size).put(type.getBytes());
        for (byte[] p : parts) b.put(p);
        return b.array();
    }

    @Test
    void readsTheLengthWhetherMoovComesFirstOrLast() {
        assertEquals(25.0, Mp4Probe.durationSeconds(clip(0, 1000, 25000, false)).orElseThrow(), 0.001);
        assertEquals(25.0, Mp4Probe.durationSeconds(clip(0, 1000, 25000, true)).orElseThrow(), 0.001);
    }

    @Test
    void readsTheVersionOneHeader() {
        assertEquals(31.5, Mp4Probe.durationSeconds(clip(1, 600, 18900, true)).orElseThrow(), 0.001);
    }

    @Test
    void anythingElseHasNoLength() {
        assertFalse(Mp4Probe.durationSeconds(new byte[64]).isPresent());
        assertFalse(Mp4Probe.durationSeconds("not a video at all".getBytes()).isPresent());
        assertFalse(Mp4Probe.isMp4(new byte[64]));
        assertTrue(Mp4Probe.isMp4(clip(0, 1000, 1000, false)));
    }
}
