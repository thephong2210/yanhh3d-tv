package com.yanhh3d.tv.util;

/**
 * Detects and strips optional decoy prefixes (such as a 1x1 PNG header and
 * truncated transport bytes) before the first 188-byte MPEG-TS sync frame.
 */
public final class TsStreamUnwrapper {

    public static final int TS_PACKET_SIZE = 188;
    public static final int TS_SYNC_BYTE = 0x47;
    public static final int MAX_PROBE_OFFSET = 16384;
    private static final int PNG_MIN_HEADER_BYTES = 64;

    private TsStreamUnwrapper() {
    }

    /**
     * Returns true if {@code buf[0..len)} begins with an 8-bit PNG signature (89 50 4E 47).
     */
    public static boolean hasPngSignature(byte[] buf, int len) {
        if (buf == null) {
            return false;
        }
        int safeLen = Math.min(len, buf.length);
        return safeLen >= 4
                && (buf[0] & 0xFF) == 0x89
                && buf[1] == 'P'
                && buf[2] == 'N'
                && buf[3] == 'G';
    }

    /**
     * Finds the byte offset of the first aligned 188-byte MPEG-TS packet sequence
     * in {@code buf[0..len)}, or {@code -1} if no valid MPEG-TS sync cadence exists.
     */
    public static int findTsSyncOffset(byte[] buf, int len) {
        if (buf == null || len <= 0) {
            return -1;
        }
        int safeLen = Math.min(len, buf.length);
        if (safeLen < TS_PACKET_SIZE) {
            return -1;
        }

        // Exact tiny segment edge case (1 or 2 complete packets with no trailing bytes).
        if (safeLen == TS_PACKET_SIZE && (buf[0] & 0xFF) == TS_SYNC_BYTE) {
            return 0;
        }
        if (safeLen == TS_PACKET_SIZE * 2
                && (buf[0] & 0xFF) == TS_SYNC_BYTE
                && (buf[TS_PACKET_SIZE] & 0xFF) == TS_SYNC_BYTE) {
            return 0;
        }

        if (safeLen < TS_PACKET_SIZE * 2 + 1) {
            return -1;
        }

        int maxStart = Math.min(safeLen - (TS_PACKET_SIZE * 2 + 1), MAX_PROBE_OFFSET);
        boolean startsWithPng = hasPngSignature(buf, safeLen);
        if (startsWithPng && maxStart >= PNG_MIN_HEADER_BYTES) {
            int afterPng = scanSyncRange(buf, safeLen, PNG_MIN_HEADER_BYTES, maxStart);
            if (afterPng >= 0) {
                return afterPng;
            }
        }
        return scanSyncRange(buf, safeLen, 0, maxStart);
    }

    private static int scanSyncRange(byte[] buf, int safeLen, int from, int maxStart) {
        for (int i = Math.max(0, from); i <= maxStart; i++) {
            if ((buf[i] & 0xFF) == TS_SYNC_BYTE
                    && (buf[i + TS_PACKET_SIZE] & 0xFF) == TS_SYNC_BYTE
                    && (buf[i + TS_PACKET_SIZE * 2] & 0xFF) == TS_SYNC_BYTE) {
                int fourth = i + TS_PACKET_SIZE * 3;
                if (fourth < safeLen && (buf[fourth] & 0xFF) != TS_SYNC_BYTE) {
                    continue;
                }
                return i;
            }
        }
        return -1;
    }
}
