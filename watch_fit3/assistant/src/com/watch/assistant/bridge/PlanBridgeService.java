package com.watch.assistant.bridge;

import android.app.Service;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import com.wlaz.Bridge;
import java.io.InputStream;
import java.security.interfaces.ECPublicKey;
import ru.uspevator.fit3.BridgeContract;

public final class PlanBridgeService extends Service implements WatchPeer.Link {
    private static final String PREFS = "uspevator_watch_identity";
    private static volatile PlanBridgeService running;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable monitor = this::checkConnection;
    private Messenger phone, inbox;
    private String address = "", signer = "", lastStatus = "";
    private final WatchPeer peer = new WatchPeer();
    private int sequence, previousState = -1;
    private long nextConnect, lastPacket;
    private NativeHuaweiWatchBackend backend;

    // Called by the installer's normal signed HAP delivery path. Only the public key is used.
    public static void installed(Context context, String address, Uri uri) {
        if (address == null || uri == null) return;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            ECPublicKey key = WatchCertificate.read(input);
            byte[] point = new byte[65]; point[0] = 4;
            int offset = 1;
            for (byte[] part : new byte[][] {key.getW().getAffineX().toByteArray(), key.getW().getAffineY().toByteArray()}) {
                int count = Math.min(32, part.length);
                System.arraycopy(part, part.length - count, point, offset + 32 - count, count);
                offset += 32;
            }
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("address", address)
                .putString("signer", Base64.encodeToString(point, Base64.NO_WRAP)).apply();
            PlanBridgeService svc = running;
            if (svc != null) svc.main.post(svc.monitor);
        } catch (Exception ignored) {
            // Other apps and watch faces use the same installer.
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        inbox = new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (!BridgeContract.ownsUid(this, message.sendingUid, BridgeContract.PHONE, BridgeContract.PHONE_CERT)
                    || message.replyTo == null) return true;
            if (message.what == BridgeContract.OPEN) {
                phone = message.replyTo;
                lastStatus = "";
                previousState = -1;
                running = this;
                Bridge.init(this);
                backend = NativeHuaweiWatchBackend.lastInstance();
                checkConnection();
            } else if (message.what == BridgeContract.DATA && phone != null
                    && phone.getBinder().equals(message.replyTo.getBinder())) {
                byte[] data = message.getData().getByteArray("data");
                if (data != null && data.length > 0 && data.length <= PlanWire.MAX && !toWatch(data))
                    status("Соединяемся с часами", true);
            }
            return true;
        }));
    }

    @Override public IBinder onBind(Intent intent) { return inbox.getBinder(); }
    @Override public boolean onUnbind(Intent intent) { detach(); return false; }
    @Override public void onDestroy() { detach(); super.onDestroy(); }

    private void detach() {
        if (running == this) running = null;
        phone = null;
        peer.reset();
        main.removeCallbacksAndMessages(null);
    }

    private void checkConnection() {
        main.removeCallbacks(monitor);
        if (phone == null) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString("address", ""), key = prefs.getString("signer", "");
        if (!saved.equals(address) || !key.equals(signer)) {
            peer.reset();
            address = saved; signer = key; nextConnect = 0; lastPacket = 0; previousState = -1;
        }
        long now = SystemClock.elapsedRealtime();
        if (address.isEmpty() || signer.isEmpty()) {
            status("Установите часовую версию Успеватора через обновлённый Watch Assistant", true);
        } else if (backend == null) {
            status("Откройте Watch Assistant и подключите часы", true);
        } else {
            int state = backend.planConnectionState(address);
            if (state < 2) {
                peer.reset();
                lastPacket = 0;
                status("Ждём Bluetooth-соединения Watch Assistant с часами", true);
                if (state == 0 && now >= nextConnect) {
                    nextConnect = now + 25000;
                    Bridge.connect(this, address);
                }
            } else if (previousState != state || (lastPacket > 0 && now - lastPacket > 20000)) {
                lastPacket = 0;
                status("Часы подключены. Откройте на них Успеватор.", true);
            }
            previousState = state;
        }
        main.postDelayed(monitor, 5000);
    }

    static void fromWatch(NativeHuaweiWatchBackend source, String address, HuaweiProtocol.Tlv packet) {
        PlanBridgeService service = running;
        if (service != null) service.main.post(() -> service.receive(source, address, packet));
    }

    private void receive(NativeHuaweiWatchBackend source, String from, HuaweiProtocol.Tlv packet) {
        if (phone == null || source != backend || !address.equals(from) || backend.planConnectionState(address) != 2) return;
        PlanWire.Frame frame = PlanWire.fromWatch(packet, signer);
        if (frame == null) {
            if (BridgeContract.WATCH.equals(packet.firstString(3)) && BridgeContract.PHONE.equals(packet.firstString(4))
                    && packet.firstAsInteger(1, 0) == PlanWire.DATA)
                status("Не удалось проверить пакет с часов. Установите часовую версию через этот Watch Assistant.", false);
            return;
        }
        if (frame.kind == PlanWire.ACK) {
            if (frame.sequence == sequence && frame.code != PlanWire.OK && (frame.code & 255) != PlanWire.OK)
                status("Часы отклонили ответ. Код " + frame.code, false);
            return;
        }
        // Confirm receipt on the Bluetooth link before submitting any message in the other direction.
        if (!backend.sendPlanFrame(address, PlanWire.acknowledge(frame))) return;
        if (frame.kind == PlanWire.DATA) peer.accept(frame.data, SystemClock.elapsedRealtime(), this);
    }

    @Override public boolean toWatch(byte[] data) {
        if (backend == null || signer.isEmpty()) return false;
        sequence = sequence % 32766 + 1;
        return backend.sendPlanFrame(address, PlanWire.data(sequence, signer, data));
    }

    @Override public boolean toPhone(byte[] data) {
        Message indication = Message.obtain(null, BridgeContract.DATA);
        indication.getData().putByteArray("data", data);
        if (!send(indication)) return false;
        lastPacket = SystemClock.elapsedRealtime();
        previousState = 2;
        lastStatus = "";
        return true;
    }

    private void status(String text, boolean reset) {
        if (text.equals(lastStatus)) return;
        Message indication = Message.obtain(null, reset ? BridgeContract.RESET : BridgeContract.STATUS);
        indication.getData().putString("text", text);
        if (send(indication)) lastStatus = text;
    }

    private boolean send(Message msg) {
        if (phone == null) return false;
        try { phone.send(msg); return true; }
        catch (RemoteException e) { detach(); return false; }
    }
}
