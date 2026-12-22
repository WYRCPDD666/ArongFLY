package com.tkpl2.djirc;

/**
 * DUML framing as the DJI system service speaks it on 127.0.0.1:40007.
 *
 * <p>Each transport frame is the magic {@code 55 CC 30 75}, a little-endian
 * uint32 length and one DUML packet: SOF 0x55, 10-bit length + version, CRC8
 * of the first three bytes (init 0x77), sender, receiver, sequence, flags,
 * cmd_set, cmd_id, payload and a CRC16 (init 0x3692) over everything before it.
 */
public final class Duml {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 40007;
    static final byte[] MAGIC = { 0x55, (byte) 0xCC, 0x30, 0x75 };
    static final int TRANSPORT_HEADER = 8;
    /** DUML header before the payload: SOF .. cmd_id. */
    static final int PACKET_HEADER = 11;
    static final int PACKET_OVERHEAD = PACKET_HEADER + 2;

    /** Stick/wheel/button report: cmd_set 0x06 (RC), cmd_id 0xAE, 17-byte payload, ~10 Hz. */
    public static final int CMD_SET_RC = 0x06;
    public static final int CMD_ID_RC_STATE = 0xAE;
    public static final int RC_STATE_PAYLOAD = 17;

    private Duml() {}

    /**
     * The keepalive the service needs before it streams RC state: General /
     * Version Query (0x00/0x01) from the app (2) to the RC (6), every ~40 ms.
     */
    public static byte[] keepalive(int seq) {
        byte[] pkt = new byte[PACKET_OVERHEAD];
        pkt[0] = 0x55;
        pkt[1] = (byte) PACKET_OVERHEAD;
        pkt[2] = 1 << 2;  // length high bits 0, protocol version 1
        pkt[3] = (byte) crc8(pkt, 3);
        pkt[4] = 2;       // sender: App
        pkt[5] = 6;       // receiver: RC
        pkt[6] = (byte) seq;
        pkt[7] = (byte) (seq >> 8);
        pkt[8] = 0;
        pkt[9] = 0x00;    // cmd_set: General
        pkt[10] = 0x01;   // cmd_id: Version Query
        int crc = crc16(pkt, PACKET_HEADER);
        pkt[11] = (byte) crc;
        pkt[12] = (byte) (crc >> 8);
        byte[] frame = new byte[TRANSPORT_HEADER + pkt.length];
        System.arraycopy(MAGIC, 0, frame, 0, MAGIC.length);
        frame[4] = (byte) pkt.length;
        System.arraycopy(pkt, 0, frame, TRANSPORT_HEADER, pkt.length);
        return frame;
    }

    static int crc8(byte[] d, int n) {
        int crc = 0x77;
        for (int i = 0; i < n; i++) {
            crc ^= d[i] & 0xFF;
            for (int k = 0; k < 8; k++) crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0x8C : crc >>> 1;
        }
        return crc;
    }

    static int crc16(byte[] d, int n) {
        int crc = 0x3692;
        for (int i = 0; i < n; i++) {
            crc ^= d[i] & 0xFF;
            for (int k = 0; k < 8; k++) crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0x8408 : crc >>> 1;
        }
        return crc;
    }

    /** Receives each complete DUML packet; {@code p} is its SOF in {@code buf}. */
    public interface PacketSink {
        void onPacket(byte[] buf, int p, int length);
    }

    /**
     * Parses complete transport frames from {@code buf[0, len)}, hands each
     * packet to {@code sink} and returns the length of the partial frame left
     * at the start of {@code buf}.
     */
    public static int consumeFrames(byte[] buf, int len, PacketSink sink) {
        int off = 0;
        while (len - off >= TRANSPORT_HEADER) {
            if (buf[off] != MAGIC[0] || buf[off + 1] != MAGIC[1]
                    || buf[off + 2] != MAGIC[2] || buf[off + 3] != MAGIC[3]) {
                off++;
                continue;
            }
            int plen = (buf[off + 4] & 0xFF) | (buf[off + 5] & 0xFF) << 8
                    | (buf[off + 6] & 0xFF) << 16 | (buf[off + 7] & 0xFF) << 24;
            if (plen < 0 || plen > buf.length - TRANSPORT_HEADER) {
                off++;
                continue;
            }
            if (len - off - TRANSPORT_HEADER < plen) break;
            sink.onPacket(buf, off + TRANSPORT_HEADER, plen);
            off += TRANSPORT_HEADER + plen;
        }
        if (off > 0) {
            System.arraycopy(buf, off, buf, 0, len - off);
            len -= off;
        }
        return len == buf.length ? 0 : len;  // garbage without a frame: resync
    }

    /** True for an RC state packet with a full payload. */
    public static boolean isRcState(byte[] buf, int p, int length) {
        return length >= PACKET_OVERHEAD + RC_STATE_PAYLOAD && buf[p] == 0x55
                && (buf[p + 9] & 0xFF) == CMD_SET_RC && (buf[p + 10] & 0xFF) == CMD_ID_RC_STATE;
    }
}
