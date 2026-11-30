package io.medialiveupdates;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.UserManager;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One owner per scoped SystemUI process. Views and session callbacks live only while attached. */
final class CapsuleRuntime implements View.OnAttachStateChangeListener {
    private final Application app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Config config;
    private ViewGroup root;
    private ChipHost host;
    private SessionTracker tracker;
    private boolean screenOff;
    private boolean failed;
    private boolean layoutUnsupported;
    private boolean started;
    private int readVersion;
    private String lastStatus;

    CapsuleRuntime(Application app) { this.app = app; }

    void start() {
        ContentObserver observer = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) { reload(); }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_USER_FOREGROUND);
        filter.addAction(Intent.ACTION_USER_BACKGROUND);
        filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                protect(() -> {
                    String action = intent.getAction();
                    if (Intent.ACTION_SCREEN_OFF.equals(action)) screenOff = true;
                    if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) screenOff = false;
                    if (Intent.ACTION_CONFIGURATION_CHANGED.equals(action) && host != null) host.dismiss();
                    reconcile();
                });
            }
        }, filter, Context.RECEIVER_NOT_EXPORTED);
        observeKeyguardIfPermitted();
        started = true;
        report(Config.HOOKED);
        io.execute(() -> {
            try {
                app.getContentResolver().registerContentObserver(Config.URI, false, observer);
                main.post(this::reload);
            } catch (RuntimeException e) {
                main.post(() -> fault(e));
            }
        });
    }

    void unsupported() { report(Config.UNSUPPORTED); }

    // The target's manifest declares this permission. Lint sees the module APK instead.
    @android.annotation.SuppressLint("MissingPermission")
    private void observeKeyguardIfPermitted() {
        if (app.checkSelfPermission(android.Manifest.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            KeyguardManager manager = app.getSystemService(KeyguardManager.class);
            if (manager != null) manager.addKeyguardLockedStateListener(app.getMainExecutor(),
                    locked -> protect(this::reconcile));
        } catch (RuntimeException ignored) {
            // Screen and user broadcasts remain registered on ROMs with a restricted listener.
        }
    }

    private void reload() {
        int version = ++readVersion;
        io.execute(() -> {
            Config next = Config.read(app);
            main.post(() -> protect(() -> {
                if (version != readVersion) return;
                config = next;
                failed = false;
                reconcile();
            }));
        });
    }

    void onBar(ViewGroup bar) {
        protect(() -> {
            if (!started || root == bar || !bar.isAttachedToWindow() || bar.getDisplay() == null
                    || bar.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) return;
            detach();
            root = bar;
            root.addOnAttachStateChangeListener(this);
            layoutUnsupported = false;
            failed = false;
            reconcile();
        });
    }

    boolean mayShow() {
        KeyguardManager lock = app.getSystemService(KeyguardManager.class);
        PowerManager power = app.getSystemService(PowerManager.class);
        UserManager users = app.getSystemService(UserManager.class);
        return config != null && config.enabled && !screenOff && !failed && root != null
                && root.isAttachedToWindow() && lock != null && !lock.isKeyguardLocked()
                && power != null && power.isInteractive() && users != null && users.isUserForeground();
    }

    private void reconcile() {
        if (failed) return;
        if (config == null || !config.enabled || root == null || !mayShow()) {
            releaseMedia();
            if (config != null && !config.readable) report(Config.FAILED);
            else if (config != null && !config.enabled) report(Config.OFF);
            else if (root == null) report(Config.HOOKED);
            return;
        }
        if (layoutUnsupported) { report(Config.UNSUPPORTED); return; }
        if (host == null) {
            host = ChipHost.create(root, this);
            if (host == null) {
                layoutUnsupported = true;
                report(Config.UNSUPPORTED);
                return;
            }
        }
        if (tracker == null) {
            tracker = new SessionTracker(app, main, this);
            tracker.start();
        }
        refreshPlayer();
        report(Config.ATTACHED);
    }

    void refreshPlayer() {
        if (host == null || tracker == null) return;
        host.render(mayShow() ? tracker.select(config.hidePaused) : null, config);
    }

    private void report(String status) {
        if (status.equals(lastStatus)) return;
        lastStatus = status;
        if (config != null && config.debug) Log.i("MediaLiveUpdates", "SystemUI " + status);
        io.execute(() -> Config.report(app, status));
    }

    void protect(Runnable operation) {
        try { operation.run(); }
        catch (Throwable problem) { fault(problem); }
    }

    private void fault(Throwable problem) {
        failed = true;
        if (config != null && config.debug) Log.w("MediaLiveUpdates", "停用本次接入 " + problem.getClass().getSimpleName());
        releaseMedia();
        report(Config.FAILED);
    }

    private void releaseMedia() {
        SessionTracker oldTracker = tracker;
        tracker = null;
        if (oldTracker != null) try { oldTracker.close(); } catch (Throwable ignored) { }
        ChipHost oldHost = host;
        host = null;
        if (oldHost != null) try { oldHost.close(); } catch (Throwable ignored) { }
    }

    private void detach() {
        if (root != null) root.removeOnAttachStateChangeListener(this);
        root = null;
        releaseMedia();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        protect(() -> {
            if (root == view) { detach(); reconcile(); }
        });
    }
    @Override public void onViewAttachedToWindow(View view) { }
}
