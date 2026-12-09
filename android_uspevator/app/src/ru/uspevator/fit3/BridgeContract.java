package ru.uspevator.fit3;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;

public final class BridgeContract {
    public static final String PHONE = "ru.uspevator.app", WATCH = "su.abashkin.uspevator";
    public static final String PHONE_CERT = "F914F8E195A980FF7E97C33EE195860F7482C9F03F4BCEC81F8BA90381AC8E02";
    public static final String SERVICE = "com.watch.assistant.bridge.PlanBridgeService";
    public static final int OPEN = 1, DATA = 2, STATUS = 3, RESET = 4;
    private static final String HELPER_CERT = "890975F714F8D8CBFE5143D70CCAF593CD730FC9227F08A686BE544699A30658";
    private static final String HELPER = "com.wlaz.fit3local";

    private BridgeContract() {}

    public static boolean signed(Context context, String pkg, String hex) {
        try {
            PackageManager pm = context.getPackageManager();
            byte[] expected = new byte[hex.length() / 2];
            for (int i = 0; i < expected.length; i++)
                expected[i] = (byte)Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            if (Build.VERSION.SDK_INT >= 28)
                return pm.hasSigningCertificate(pkg, expected, PackageManager.CERT_INPUT_SHA256);
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            if (info.signatures == null || info.signatures.length != 1) return false;
            Signature sig = info.signatures[0];
            return MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()));
        } catch (Exception e) { return false; }
    }

    public static boolean ownsUid(Context ctx, int uid, String pkg, String cert) {
        try {
            return uid >= 0 && ctx.getPackageManager().getApplicationInfo(pkg, 0).uid == uid && signed(ctx, pkg, cert);
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    public static boolean helperUid(Context ctx, int uid, ComponentName component) {
        return component != null && HELPER.equals(component.getPackageName()) && ownsUid(ctx, uid, HELPER, HELPER_CERT);
    }

    public static boolean installed(Context ctx) {
        return signed(ctx, HELPER, HELPER_CERT);
    }

    public static ComponentName findHelper(Context ctx) {
        ComponentName name = new ComponentName(HELPER, SERVICE);
        ResolveInfo result = ctx.getPackageManager().resolveService(new Intent().setComponent(name), 0);
        return result != null && result.serviceInfo != null && result.serviceInfo.exported && installed(ctx) ? name : null;
    }
}
