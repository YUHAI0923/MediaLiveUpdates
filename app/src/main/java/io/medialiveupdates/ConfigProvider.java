package io.medialiveupdates;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.provider.Settings;

/** Only the installed system package can read options and submit a fixed diagnostic code. */
public final class ConfigProvider extends ContentProvider {
    private static final String SYSTEM_UI = "com.android.systemui";

    @Override public boolean onCreate() {
        return true;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context context = requireContext();
        int uid = Binder.getCallingUid();
        // getCallingPackage verifies the attribution package against the Binder caller.
        if (!SYSTEM_UI.equals(getCallingPackage()) || uid != systemUiUid(context)) {
            throw new SecurityException("SystemUI only");
        }
        if (Config.READ.equals(method)) return Config.snapshot(context);
        if (Config.REPORT.equals(method) && Config.isStatus(arg)) {
            long identity = Binder.clearCallingIdentity();
            try {
                Config.prefs(context).edit()
                        .putString(Config.STATUS, arg)
                        .putLong(Config.AT, System.currentTimeMillis())
                        .putInt(Config.BOOT, bootCount(context))
                        .apply();
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            return Bundle.EMPTY;
        }
        throw new IllegalArgumentException("Unsupported method or status");
    }

    private static int systemUiUid(Context context) {
        try {
            ApplicationInfo app = context.getPackageManager().getApplicationInfo(SYSTEM_UI,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY));
            return app.uid;
        } catch (PackageManager.NameNotFoundException ignored) {
            return -1;
        }
    }

    static int bootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException ignored) {
            return -1;
        }
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) { throw new UnsupportedOperationException(); }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection,
            String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection,
            String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
