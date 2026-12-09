package com.watch.assistant.bridge;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import org.json.JSONException;
import org.json.JSONObject;

/** The watch proves receipt of a challenge addressed to the signer recorded by its installer. */
final class WatchPeer {
    interface Link {
        boolean toWatch(byte[] data);
        boolean toPhone(byte[] data);
    }
    private final SecureRandom random = new SecureRandom();
    private String session = "", nonce = "";
    private byte[] firstGet;
    private long started, seen;
    private boolean verified;

    void reset() {
        session = ""; nonce = ""; verified = false; firstGet = null; seen = 0;
    }

    boolean accept(byte[] bytes, long now, Link link) {
        try {
            JSONObject packet = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            String sid = packet.optString("session"), type = packet.optString("type");
            if (packet.optInt("v") != 1 || !sid.matches("[A-Za-z0-9_-]{1,48}")) return false;
            if (verified && now - seen > 25000) reset();
            if ("pairAck".equals(type)) {
                if (firstGet == null || !session.equals(sid) || !nonce.equals(packet.optString("challenge"))
                        || now - started > 12000) return false;
                if (!link.toPhone(firstGet)) return false;
                firstGet = null; nonce = ""; verified = true; seen = now;
                return true;
            }
            if (verified && session.equals(sid)) {
                if (!"get".equals(type) && !"cmd".equals(type)) return false;
                if (!link.toPhone(bytes)) return false;
                seen = now;
                return true;
            }
            if (!"get".equals(type)) return false;
            if (firstGet == null || !session.equals(sid) || now - started > 12000) {
                reset();
                byte[] token = new byte[16]; random.nextBytes(token);
                char[] hex = "0123456789abcdef".toCharArray();
                StringBuilder value = new StringBuilder(32);
                for (byte b : token) value.append(hex[(b & 255) >>> 4]).append(hex[b & 15]);
                nonce = value.toString(); session = sid; started = now;
            }
            firstGet = bytes.clone();
            JSONObject challenge = new JSONObject().put("v", 1).put("type", "pair")
                    .put("session", sid).put("challenge", nonce);
            return link.toWatch(challenge.toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) { return false; }
    }
}
