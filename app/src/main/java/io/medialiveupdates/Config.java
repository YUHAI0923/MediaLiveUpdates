package io.medialiveupdates;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

/** The same snapshot format is used by the settings UI and the scoped SystemUI process. */
public final class Config {
    public static final Uri URI = Uri.parse("content://io.medialiveupdates.config/settings");
    public static final String HOOKED = "hooked";
    public static final String UNSUPPORTED = "unsupported";
    public static final String ATTACHED = "attached";
    public static final String FAILED = "failed";
    public static final String OFF = "off";

    static final String READ = "readSettings";
    static final String REPORT = "reportStatus";
    static final String STATUS = "lastStatus";
    static final String AT = "reportedAt";
    static final String BOOT = "reportedBoot";

    enum Option {
        ENABLED("enabled", false, R.string.enabled),
        TITLE("title", true, R.string.show_title),
        ART("art", true, R.string.show_art),
        HIDE_PAUSED("hidePaused", true, R.string.hide_paused),
        EXPAND("expand", true, R.string.expand),
        DEBUG("debug", false, R.string.debug_logs);

        final String key;
        final boolean initial;
        final int label;

        Option(String key, boolean initial, int label) {
            this.key = key;
            this.initial = initial;
            this.label = label;
        }
    }

    public final boolean readable;
    public final boolean enabled;
    public final boolean title;
    public final boolean art;
    public final boolean hidePaused;
    public final boolean expand;
    public final boolean debug;

    private Config(Bundle values, boolean readable) {
        this.readable = readable;
        enabled = values.getBoolean(Option.ENABLED.key);
        title = values.getBoolean(Option.TITLE.key);
        art = values.getBoolean(Option.ART.key);
        hidePaused = values.getBoolean(Option.HIDE_PAUSED.key);
        expand = values.getBoolean(Option.EXPAND.key);
        debug = values.getBoolean(Option.DEBUG.key);
    }

    static SharedPreferences prefs(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences("media_capsule", Context.MODE_PRIVATE);
    }

    static Bundle snapshot(Context context) {
        SharedPreferences prefs = prefs(context);
        Bundle values = new Bundle();
        for (Option option : Option.values()) {
            values.putBoolean(option.key, prefs.getBoolean(option.key, option.initial));
        }
        return values;
    }

    public static Config read(Context context) {
        try {
            Bundle values = context.getContentResolver().call(URI, READ, null, null);
            if (values != null && values.containsKey(Option.ENABLED.key)) {
                return new Config(values, true);
            }
        } catch (RuntimeException ignored) {
            // A removed, stopped or inaccessible module must leave SystemUI usable.
        }
        return new Config(Bundle.EMPTY, false);
    }

    public static void report(Context context, String status) {
        if (!isStatus(status)) return;
        try {
            context.getContentResolver().call(URI, REPORT, status, null);
        } catch (RuntimeException ignored) {
            // Diagnostics are optional, including during user switches or package updates.
        }
    }

    static boolean isStatus(String value) {
        return HOOKED.equals(value) || UNSUPPORTED.equals(value) || ATTACHED.equals(value)
                || FAILED.equals(value) || OFF.equals(value);
    }
}
