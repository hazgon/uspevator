package ru.uspevator.app;

import android.content.*;
import android.os.*;
import ru.uspevator.fit3.BridgeContract;

final class AssistantChannel implements ServiceConnection {
    interface Listener {
        void receivePacket(byte[] packet);
        void bridgeStatus(String text, boolean reset);
    }

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Messenger inbox;
    private final Runnable reconnect = this::connect;
    private ComponentName component;
    private Messenger remote;
    private boolean bound, closed;

    AssistantChannel(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        inbox = new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (closed || !bound || !BridgeContract.helperUid(context, message.sendingUid, component)) return true;
            if (message.what == BridgeContract.DATA) {
                byte[] packet = message.getData().getByteArray("data");
                if (packet != null && packet.length <= WatchProtocol.LIMIT) listener.receivePacket(packet);
            } else if (message.what == BridgeContract.STATUS || message.what == BridgeContract.RESET) {
                String text = message.getData().getString("text", "");
                if (!text.isEmpty()) listener.bridgeStatus(text, message.what == BridgeContract.RESET);
            }
            return true;
        }));
    }

    void connect() {
        if (closed || bound) return;
        component = BridgeContract.findHelper(context);
        if (component != null) {
            try { bound = context.bindService(new Intent().setComponent(component), this, Context.BIND_AUTO_CREATE); }
            catch (RuntimeException ignored) { bound = false; }
        }
        if (!bound) retry(component == null ? "Обновите Watch Assistant до версии с поддержкой Успеватора"
                                             : "Ждём подключения Watch Assistant");
    }

    private void retry(String status) {
        remote = null;
        if (bound) { context.unbindService(this); bound = false; }
        if (closed) return;
        listener.bridgeStatus(status, true);
        handler.removeCallbacks(reconnect);
        handler.postDelayed(reconnect, 10000);
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed || !name.equals(component)) return;
        remote = new Messenger(binder);
        send(BridgeContract.OPEN, null);
    }
    @Override public void onServiceDisconnected(ComponentName name) { retry("Связь с Watch Assistant прервалась"); }
    @Override public void onBindingDied(ComponentName name) { retry("Ждём обновления Watch Assistant"); }
    @Override public void onNullBinding(ComponentName name) { retry("Watch Assistant пока недоступен"); }

    void send(byte[] payload) { send(BridgeContract.DATA, payload); }

    private void send(int kind, byte[] payload) {
        if (closed || remote == null) return;
        Message message = Message.obtain(null, kind);
        message.replyTo = inbox;
        if (payload != null) message.getData().putByteArray("data", payload);
        try { remote.send(message); }
        catch (RemoteException e) { retry("Связь с Watch Assistant прервалась"); }
    }

    void close() {
        closed = true;
        handler.removeCallbacks(reconnect);
        if (bound) context.unbindService(this);
        bound = false;
        remote = null;
    }
}
