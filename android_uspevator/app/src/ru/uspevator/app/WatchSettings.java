package ru.uspevator.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.huawei.wearengine.HiWear;
import com.huawei.wearengine.auth.AuthCallback;
import com.huawei.wearengine.auth.Permission;
import com.huawei.wearengine.device.Device;

import java.util.ArrayList;

/** Only shown for a distribution configured by its publisher for live watch control. */
public final class WatchSettings extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private SharedPreferences prefs;
    private Button toggle;
    private TextView status;
    private boolean busy;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!WatchLink.available()) { finish(); return; }
        setTitle("Управление с часов");
        prefs = PlanStore.preferences(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);
        setContentView(layout);
        TextView title = new TextView(this);
        title.setText("Huawei Watch Fit 3");
        title.setTextSize(24);
        layout.addView(title);
        status = new TextView(this);
        status.setPadding(0, padding, 0, padding);
        layout.addView(status);
        toggle = new Button(this);
        toggle.setAllCaps(false);
        layout.addView(toggle);
        toggle.setOnClickListener(v -> {
            if (WatchLink.enabled(this)) setEnabled(false, null);
            else authorize();
        });
        prefs.registerOnSharedPreferenceChangeListener(this);
        render();
        if (WatchLink.enabled(this) && prefs.getString(WatchLink.STATUS, "").equals(WatchLink.AMBIGUOUS)) discover();
    }

    private boolean active() { return !isFinishing() && !isDestroyed(); }

    private void render() {
        if (!active()) return;
        boolean on = WatchLink.enabled(this);
        toggle.setText(on ? "Отключить" : "Подключить");
        toggle.setEnabled(!busy);
        status.setText(on ? prefs.getString(WatchLink.STATUS, "Ждём ответа часов")
                : "Подключите свои Watch Fit 3 в Huawei Health и откройте на часах Успеватор.");
    }

    private void feedback(String message) {
        if (!active()) return;
        busy = false;
        render();
        status.setText(message);
    }

    private void authorize() {
        if (busy) return;
        busy = true;
        render();
        status.setText("Запрашиваем разрешение Huawei Health…");
        try {
            HiWear.getAuthClient(this).requestPermission(new AuthCallback() {
                public void onOk(Permission[] values) {
                    boolean allowed = false;
                    if (values != null) {
                        for (Permission item : values) {
                            if (item != null && Permission.DEVICE_MANAGER.getName().equals(item.getName())) {
                                allowed = true;
                                break;
                            }
                        }
                    }
                    if (allowed) runOnUiThread(() -> discover());
                    else runOnUiThread(() -> feedback("Huawei Health не предоставил доступ к часам."));
                }
                public void onCancel() {
                    runOnUiThread(() -> feedback("Подключение отменено."));
                }
            }, Permission.DEVICE_MANAGER).addOnFailureListener(this::failed);
        } catch (RuntimeException error) { failed(error); }
    }

    private void failed(Exception error) {
        Log.w("UspevatorFit", "Wear Engine discovery", error);
        runOnUiThread(() -> feedback("Не удалось связаться с Huawei Health. Проверьте подключение часов в нём."));
    }

    private void discover() {
        if (!active()) return;
        busy = true;
        render();
        status.setText("Ищем подключённые Watch Fit 3…");
        try {
            HiWear.getDeviceClient(this).getBondedDevices().addOnSuccessListener(devices -> {
                if (!active()) return;
                ArrayList<Device> fits = new ArrayList<>();
                if (devices != null) for (Device device : devices) {
                    if (device != null && device.isConnected() && WatchLink.isFit3(device)) fits.add(device);
                }
                if (fits.size() < 2) {
                    setEnabled(true, fits.isEmpty() ? null : fits.get(0));
                    return;
                }
                String remembered = prefs.getString(WatchLink.DEVICE, "");
                for (Device device : fits) {
                    if (remembered.equals(device.getUuid())) { setEnabled(true, device); return; }
                }
                String[] names = new String[fits.size()];
                for (int i = 0; i < names.length; i++) names[i] = fits.get(i).getName();
                new AlertDialog.Builder(this).setTitle("Какими Watch Fit 3 пользоваться?")
                        .setItems(names, (dialog, pos) -> setEnabled(true, fits.get(pos)))
                        .setOnCancelListener(dialog -> feedback("Выбор часов отменён.")).show();
            }).addOnFailureListener(this::failed);
        } catch (RuntimeException error) { failed(error); }
    }

    private void setEnabled(boolean on, Device device) {
        if (!active()) return;
        busy = false;
        SharedPreferences.Editor edit = prefs.edit().putBoolean(WatchLink.ENABLED, on)
                .putString(WatchLink.STATUS, on ? "Ждём ответа часов" : "Связь выключена");
        if (device != null) edit.putString(WatchLink.DEVICE, device.getUuid());
        edit.apply();
        TimerService.reconcile(this, true);
        render();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (!busy && (WatchLink.STATUS.equals(key) || WatchLink.ENABLED.equals(key))) render();
    }

    @Override public void onDestroy() {
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }
}
