package io.medialiveupdates;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;
import java.util.EnumMap;

public final class MainActivity extends Activity implements
        SharedPreferences.OnSharedPreferenceChangeListener {
    private static final long RECENT_MS = 5 * 60_000L;
    private final EnumMap<Config.Option, Switch> switches = new EnumMap<>(Config.Option.class);
    private final Runnable updateStatusAge = this::refreshStatus;
    private SharedPreferences prefs;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // The previous listener posted its promoted notification under the fixed ID 1.
        android.app.NotificationManager notifications = getSystemService(android.app.NotificationManager.class);
        if (notifications != null) notifications.cancel(1);
        prefs = Config.prefs(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(24), dp(24), dp(28));
        scroll.addView(body);
        setContentView(scroll);

        TextView title = text(body, 30, true);
        title.setText(R.string.settings_title);
        title.setAccessibilityHeading(true);
        TextView version = text(body, 14, false);
        version.setText(getString(R.string.version, versionName(), Build.VERSION.RELEASE, Build.VERSION.SDK_INT));
        version.setPadding(0, dp(4), 0, dp(16));

        for (Config.Option option : Config.Option.values()) {
            Switch control = new Switch(this);
            control.setText(option.label);
            control.setTextSize(17);
            control.setMinHeight(dp(54));
            control.setGravity(Gravity.CENTER_VERTICAL);
            control.setChecked(prefs.getBoolean(option.key, option.initial));
            control.setOnCheckedChangeListener((button, checked) -> {
                if (prefs.getBoolean(option.key, option.initial) == checked) return;
                prefs.edit().putBoolean(option.key, checked).apply();
                getContentResolver().notifyChange(Config.URI, null, ContentResolver.NOTIFY_UPDATE);
            });
            body.addView(control, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            switches.put(option, control);
        }

        TextView statusTitle = text(body, 20, true);
        statusTitle.setText(R.string.status_title);
        statusTitle.setAccessibilityHeading(true);
        statusTitle.setPadding(0, dp(20), 0, dp(6));
        status = text(body, 15, false);
        TextView safety = text(body, 14, false);
        safety.setText(R.string.safety_note);
        safety.setPadding(0, dp(20), 0, 0);
    }

    @Override protected void onStart() {
        super.onStart();
        prefs.registerOnSharedPreferenceChangeListener(this);
        for (Config.Option option : Config.Option.values()) refreshSwitch(option);
        refreshStatus();
    }

    @Override protected void onStop() {
        status.removeCallbacks(updateStatusAge);
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onStop();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences store, String key) {
        for (Config.Option option : Config.Option.values()) {
            if (option.key.equals(key)) {
                refreshSwitch(option);
                return;
            }
        }
        if (Config.AT.equals(key) || Config.STATUS.equals(key)) refreshStatus();
    }

    private void refreshSwitch(Config.Option option) {
        switches.get(option).setChecked(prefs.getBoolean(option.key, option.initial));
    }

    private void refreshStatus() {
        status.removeCallbacks(updateStatusAge);
        long at = prefs.getLong(Config.AT, 0);
        String code = prefs.getString(Config.STATUS, "");
        if (at <= 0 || !Config.isStatus(code)) {
            status.setText(R.string.status_unknown);
            return;
        }
        long age = System.currentTimeMillis() - at;
        int reportedBoot = prefs.getInt(Config.BOOT, -1);
        boolean recent = reportedBoot >= 0 && reportedBoot == ConfigProvider.bootCount(this)
                && age >= 0 && age < RECENT_MS;
        String when = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(at));
        status.setText(getString(recent ? R.string.report_recent : R.string.report_old,
                when, getString(statusLabel(code))));
        if (recent) status.postDelayed(updateStatusAge, RECENT_MS - age);
    }

    private static int statusLabel(String code) {
        switch (code) {
            case Config.OFF: return R.string.report_off;
            case Config.HOOKED: return R.string.report_hooked;
            case Config.ATTACHED: return R.string.report_attached;
            case Config.UNSUPPORTED: return R.string.report_unsupported;
            default: return R.string.report_failed;
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(),
                    PackageManager.PackageInfoFlags.of(0)).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "—";
        }
    }

    private TextView text(LinearLayout body, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        if (bold) view.setTypeface(view.getTypeface(), Typeface.BOLD);
        body.addView(view);
        return view;
    }

    private int dp(int size) {
        return Math.round(getResources().getDisplayMetrics().density * size);
    }
}
