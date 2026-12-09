package com.watch.assistant.bridge;

import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.interfaces.ECPublicKey;
import java.util.Base64;
import org.json.JSONObject;
import ru.uspevator.app.PhonePlan;
import ru.uspevator.fit3.BridgeContract;

public final class PairHarness implements WatchPeer.Link {
    private final PhonePlan phone;
    private final WatchPeer peer = new WatchPeer();
    private final String signer;
    private String response;

    PairHarness(String plan, String signedHap) throws Exception {
        phone = new PhonePlan(plan);
        try (InputStream input = Files.newInputStream(Path.of(signedHap))) {
            ECPublicKey key = WatchCertificate.read(input);
            byte[] spki = key.getEncoded();
            signer = Base64.getEncoder().encodeToString(java.util.Arrays.copyOfRange(spki, spki.length - 65, spki.length));
        }
    }

    private static byte[] utf8(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static HuaweiProtocol.Tlv transmit(HuaweiProtocol.Tlv packet) {
        byte[] raw = HuaweiProtocol.frame(PlanWire.SERVICE, PlanWire.COMMAND, packet);
        HuaweiProtocol.Packet received = HuaweiProtocol.parse(raw);
        if (received == null || received.serviceId != PlanWire.SERVICE || received.commandId != PlanWire.COMMAND)
            throw new AssertionError("Invalid app-message frame");
        return received.tlv;
    }
    public boolean toWatch(byte[] bytes) {
        HuaweiProtocol.Tlv wire = transmit(PlanWire.data(42, signer, bytes));
        if (!BridgeContract.WATCH.equals(wire.firstString(4)) || !wire.firstString(6).equals(BridgeContract.WATCH + "_" + signer))
            throw new AssertionError("Wrong recipient");
        response = wire.firstString(7);
        return true;
    }
    public boolean toPhone(byte[] bytes) {
        try {
            byte[] answer = phone.receive(bytes);
            return answer != null && toWatch(answer);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private String process(String input) throws Exception {
        SystemClock.ms += 500;
        if (input.equals("stored")) return phone.persisted().toString();
        if (input.equals("pause-phone")) { toWatch(phone.pauseOnPhone()); return response; }
        if (input.equals("disconnect")) { peer.reset(); phone.disconnect(); return "null"; }
        JSONObject test = new JSONObject(input);
        HuaweiProtocol.Tlv request = new HuaweiProtocol.Tlv().put(1, (byte)2).put(2, new byte[]{0, 7})
                .put(3, utf8(BridgeContract.WATCH)).put(4, utf8(BridgeContract.PHONE)).put(7, utf8(test.getString("wire")));
        if (!test.optBoolean("omitIdentity")) {
            request.put(5, utf8(BridgeContract.WATCH + "_" + signer));
            request.put(6, utf8(test.optBoolean("wrongSigner") ? "wrong" : BridgeContract.PHONE_CERT));
        }
        PlanWire.Frame decoded = PlanWire.fromWatch(transmit(request), signer);
        response = null;
        if (decoded != null) {
            HuaweiProtocol.Tlv ack = transmit(PlanWire.acknowledge(decoded));
            if (ack.firstAsInteger(8, -1) != 207) throw new AssertionError("Wrong transport acknowledgement");
            peer.accept(decoded.data, SystemClock.elapsedRealtime(), this);
        }
        return response == null ? "null" : response;
    }

    public static void main(String[] args) throws Exception {
        PairHarness harness = new PairHarness(Files.readString(Path.of(args[0])), args[1]);
        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) System.out.println(harness.process(line));
        }
    }
}
