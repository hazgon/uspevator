package com.watch.assistant.bridge;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import ru.uspevator.fit3.BridgeContract;

/** Huawei app message service on an already authenticated Assistant connection. */
final class PlanWire {
    static final byte SERVICE = 0x34, COMMAND = 1;
    static final int PING = 1, DATA = 2, ACK = 3, OK = 207, PRESENT = 205;
    static final int MAX = 1024;
    private PlanWire() {}

    static final class Frame {
        final int kind, sequence, code;
        final byte[] data;
        Frame(int kind, int sequence, int code, byte[] data) {
            this.kind = kind; this.sequence = sequence; this.code = code; this.data = data;
        }
    }

    static Frame fromWatch(HuaweiProtocol.Tlv wire, String signer) {
        if (signer == null || signer.isEmpty()
                || !BridgeContract.WATCH.equals(wire.firstString(3))
                || !BridgeContract.PHONE.equals(wire.firstString(4))) return null;
        byte[] kind = wire.first(1), sequence = wire.first(2);
        if (kind == null || kind.length != 1 || sequence == null || sequence.length != 2) return null;
        int n = (sequence[0] & 255) * 256 + (sequence[1] & 255);
        if (kind[0] == PING || kind[0] == ACK)
            return new Frame(kind[0], n, wire.firstAsInteger(8, -1), null);
        if (kind[0] != DATA) return null;
        String src = wire.firstString(5), dst = wire.firstString(6);
        // Some firmwares omit identity fields on the return path. WatchPeer checks delivery
        // to the pinned watch signer before forwarding any request to the Android plan.
        if (src != null) src = src.trim();
        if (dst != null) dst = dst.trim();
        if (src != null && !src.isEmpty() && !signer.equals(src)
                && !(BridgeContract.WATCH + "_" + signer).equals(src)) return null;
        if (dst != null && !dst.isEmpty()) {
            String digest = dst.replace(":", "");
            if (digest.startsWith(BridgeContract.PHONE + "_")) digest = digest.substring(BridgeContract.PHONE.length() + 1);
            if (!BridgeContract.PHONE_CERT.equalsIgnoreCase(digest)) return null;
        }
        byte[] data = wire.first(7);
        return data == null || data.length == 0 || data.length > MAX ? null : new Frame(DATA, n, 0, data);
    }

    private static HuaweiProtocol.Tlv envelope(int kind, int sequence) {
        return new HuaweiProtocol.Tlv().put(1, (byte)kind)
                .put(2, ByteBuffer.allocate(2).putShort((short)sequence).array())
                .put(3, BridgeContract.PHONE.getBytes(StandardCharsets.UTF_8))
                .put(4, BridgeContract.WATCH.getBytes(StandardCharsets.UTF_8));
    }

    static HuaweiProtocol.Tlv data(int sequence, String signer, byte[] payload) {
        if (signer == null || signer.isEmpty() || payload == null || payload.length == 0 || payload.length > MAX)
            throw new IllegalArgumentException("Invalid plan message");
        return envelope(DATA, sequence).put(5, BridgeContract.PHONE_CERT.getBytes(StandardCharsets.UTF_8))
                .put(6, (BridgeContract.WATCH + "_" + signer).getBytes(StandardCharsets.UTF_8)).put(7, payload);
    }

    static HuaweiProtocol.Tlv acknowledge(Frame frame) {
        return envelope(ACK, frame.sequence)
                .put(8, ByteBuffer.allocate(4).putInt(frame.kind == PING ? PRESENT : OK).array());
    }
}
