package com.yanhh3d.tv;

import com.yanhh3d.tv.util.TsStreamUnwrapper;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TsStreamUnwrapperTest {

    private static byte[] buildTsBuffer(int prefixLen, int packets, boolean pngHeader) {
        byte[] buf = new byte[prefixLen + packets * TsStreamUnwrapper.TS_PACKET_SIZE];
        for (int i = 0; i < buf.length; i++) {
            buf[i] = (byte) ((i * 31 + 7) & 0x3F); // non-0x47 deterministic filler
        }
        if (pngHeader && prefixLen >= 70) {
            buf[0] = (byte) 0x89;
            buf[1] = 'P';
            buf[2] = 'N';
            buf[3] = 'G';
            buf[4] = 0x0D;
            buf[5] = 0x0A;
            buf[6] = 0x1A;
            buf[7] = 0x0A;
        }
        for (int p = 0; p < packets; p++) {
            int off = prefixLen + p * TsStreamUnwrapper.TS_PACKET_SIZE;
            buf[off] = (byte) TsStreamUnwrapper.TS_SYNC_BYTE;
            buf[off + 1] = 0x40;
            buf[off + 2] = 0x00;
            buf[off + 3] = (byte) (0x10 + (p & 0x0F));
        }
        return buf;
    }

    @Test
    public void handlesNullEmptyAndShortInputs() {
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(null, 100));
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(new byte[0], 0));
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(new byte[187], 187));
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(new byte[300], 300));
        assertFalse(TsStreamUnwrapper.hasPngSignature(null, 4));
        assertFalse(TsStreamUnwrapper.hasPngSignature(new byte[]{1, 2, 3}, 3));
    }

    @Test
    public void detectsRawAlignedTsAtZero() {
        byte[] buf = buildTsBuffer(0, 6, false);
        assertEquals(0, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
        assertFalse(TsStreamUnwrapper.hasPngSignature(buf, buf.length));
    }

    @Test
    public void detectsExactTinyOneAndTwoPacketSegments() {
        byte[] onePacket = buildTsBuffer(0, 1, false);
        byte[] twoPackets = buildTsBuffer(0, 2, false);
        assertEquals(0, TsStreamUnwrapper.findTsSyncOffset(onePacket, onePacket.length));
        assertEquals(0, TsStreamUnwrapper.findTsSyncOffset(twoPackets, twoPackets.length));
    }

    @Test
    public void detectsPngAndTruncatedSdtPrefixOffset229() {
        byte[] buf = buildTsBuffer(229, 8, true);
        // Inject a coincidental 0x47 inside the PNG/decoy region at index 10 & 198
        buf[10] = 0x47;
        buf[10 + 188] = 0x47;
        assertTrue(TsStreamUnwrapper.hasPngSignature(buf, buf.length));
        assertEquals(229, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
    }

    @Test
    public void rejectsFalseTripleSyncWhenFourthPacketMismatches() {
        byte[] buf = new byte[1024];
        buf[12] = 0x47;
        buf[12 + 188] = 0x47;
        buf[12 + 376] = 0x47;
        // buf[12 + 564] intentionally remains 0x00
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
    }

    @Test
    public void rejectsEncryptedOrScrambledBytes() {
        byte[] scrambled = new byte[4096];
        for (int i = 0; i < scrambled.length; i++) {
            scrambled[i] = (byte) ((i * 73 + 19) & 0xFF);
            if ((scrambled[i] & 0xFF) == 0x47) {
                scrambled[i] = 0x48;
            }
        }
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(scrambled, scrambled.length));
    }

    @Test
    public void respectsExplicitLengthParameter() {
        byte[] buf = buildTsBuffer(229, 6, true);
        // Truncate logical len before 3rd sync byte
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(buf, 229 + 300));
        assertEquals(229, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
    }

    @Test
    public void rejectsPrefixExceedingMaxProbeOffset() {
        byte[] buf = buildTsBuffer(TsStreamUnwrapper.MAX_PROBE_OFFSET + 1, 5, false);
        assertEquals(-1, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
    }
}
