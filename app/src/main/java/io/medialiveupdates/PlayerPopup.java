package io.medialiveupdates;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.MediaRouter2;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.Log;
import android.util.Size;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Main-thread only. The host delivers session, setting and keyguard changes. */
final class PlayerPopup {
    private Panel visible;
    private boolean debug;

    void setDebug(boolean enabled) {
        debug = enabled;
    }

    private void report(String event, Throwable cause) {
        if (debug) Log.w("MediaLiveUpdates", cause == null ? event : event + " " + cause.getClass().getSimpleName());
    }

    private static String displayText(CharSequence value, int limit) {
        if (value == null) return "";
        int end = Math.min(value.length(), limit);
        if (end < value.length() && end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.subSequence(0, end).toString();
    }

    void show(View anchor, MediaController controller, boolean showArt) {
        dismiss();
        if (anchor == null || controller == null || !anchor.isAttachedToWindow()) return;
        try {
            Panel panel = new Panel(anchor, controller);
            visible = panel;
            panel.open(showArt);
        } catch (RuntimeException | LinkageError failure) {
            report("展开播放器失败", failure);
            dismiss();
        }
    }

    void update(MediaController controller, boolean showArt) {
        Panel panel = visible;
        if (panel == null) return;
        try {
            if (controller == null || !panel.controller.getSessionToken().equals(controller.getSessionToken())) {
                dismiss();
                return;
            }
            panel.bind(showArt);
        } catch (RuntimeException | LinkageError failure) {
            report("刷新播放器失败", failure);
            dismiss();
        }
    }

    void dismiss() {
        Panel panel = visible;
        if (panel == null) return;
        visible = null;
        panel.release();
        try {
            panel.window.dismiss();
        } catch (RuntimeException ignored) {
            // The host may already have removed the status bar window.
        }
    }

    private static final int SEEK_STEPS = 1000;
    // The framework caches the package router and its callback. Never capture a view or a panel.
    private static final Executor ROUTER_EXECUTOR = Runnable::run;
    private static final AtomicLong ROUTER_GENERATION = new AtomicLong();
    private static final Runnable ROUTER_INVALIDATED = ROUTER_GENERATION::incrementAndGet;
    private static final ThreadPoolExecutor ART_WORKER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());

    private static void loadCover(Context host, String sessionPackage, Uri uri, Size size,
            CancellationSignal request, WeakReference<Panel> target) {
        if (request.isCanceled()) return;
        try {
            ProviderInfo provider = host.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
            if (provider == null || !sessionPackage.equals(provider.packageName)) return;
            Bitmap thumbnail = host.getContentResolver().loadThumbnail(uri, size, request);
            if (request.isCanceled()) return;
            new Handler(Looper.getMainLooper()).post(() -> {
                Panel panel = target.get();
                if (panel != null && panel.coverRequest == request && !request.isCanceled()) {
                    panel.runControl(() -> {
                        panel.setCover(thumbnail);
                        panel.resize();
                    });
                }
            });
        } catch (RuntimeException | IOException ignored) {
            // A media app may revoke the content URI between publishing it and opening the player.
        }
    }

    private final class Panel implements View.OnAttachStateChangeListener, SeekBar.OnSeekBarChangeListener {
        final View anchor;
        final Context context;
        final MediaController controller;
        final PopupWindow window;
        final LinearLayout card;
        final ScrollView scroll;
        final ImageView cover;
        final TextView title;
        final TextView artist;
        final TextView elapsed;
        final TextView length;
        final SeekBar seek;
        final ImageButton previous;
        final ImageButton toggle;
        final ImageButton next;
        final Drawable playIcon;
        final Drawable pauseIcon;
        final HorizontalScrollView customScroll;
        final LinearLayout customActions;
        final Button output;
        final int accent;
        final Runnable tick = () -> runControl(this::advance);
        final View.OnLayoutChangeListener anchorLayout = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (visible == this && (l != ol || t != ot || r != or || b != ob)) dismiss();
        };
        PlaybackState playback;
        long duration;
        boolean dragging;
        String dragTrack;
        String track;
        PlaybackState customState;
        String elapsedText;
        int panelWidth;
        int availableHeight;
        int panelHeight;
        int yOffset;
        MediaRouter2 router;
        long routerGeneration;
        Uri pendingCover;
        CancellationSignal coverRequest;

        Panel(View anchor, MediaController controller) {
            this.anchor = anchor;
            this.controller = controller;
            Context host = anchor.getContext();
            boolean dark = (host.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            context = new ContextThemeWrapper(host, dark ? android.R.style.Theme_Material
                    : android.R.style.Theme_Material_Light);
            accent = context.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_700);
            int surface = context.getColor(dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
            card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            int padding = dp(16);
            card.setPadding(padding, padding, padding, dp(8));
            scroll = new ScrollView(context);
            scroll.addView(card);
            scroll.setBackground(rounded(surface, 24));
            scroll.setClipToOutline(true);
            window = new PopupWindow(scroll, WRAP_CONTENT, WRAP_CONTENT, true);
            window.setBackgroundDrawable(rounded(surface, 24));
            window.setElevation(dp(8));
            window.setOutsideTouchable(true);
            window.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
            window.setIsClippedToScreen(true);
            window.setIsLaidOutInScreen(true);
            window.setAnimationStyle(android.R.style.Animation_Dialog);
            window.setOnDismissListener(() -> {
                if (visible == this) visible = null;
                release();
            });

            LinearLayout header = row(card);
            cover = new ImageView(context);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(rounded(surface, 10));
            cover.setClipToOutline(true);
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams artwork = new LinearLayout.LayoutParams(dp(64), dp(64));
            artwork.setMarginEnd(dp(12));
            header.addView(cover, artwork);
            LinearLayout names = new LinearLayout(context);
            names.setOrientation(LinearLayout.VERTICAL);
            header.addView(names, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            title = label(names, 18);
            title.setMaxLines(2);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            artist = label(names, 14);

            seek = new SeekBar(context);
            seek.setMax(SEEK_STEPS);
            seek.setProgressTintList(ColorStateList.valueOf(accent));
            seek.setThumbTintList(ColorStateList.valueOf(accent));
            seek.setContentDescription("播放进度");
            seek.setOnSeekBarChangeListener(this);
            card.addView(seek, MATCH_PARENT, dp(40));
            LinearLayout times = row(card);
            elapsed = label(times, 12);
            elapsed.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            length = label(times, 12);

            LinearLayout transport = row(card);
            transport.setGravity(Gravity.CENTER);
            playIcon = transportIcon("ic_media_play_button", android.R.drawable.ic_media_play);
            pauseIcon = transportIcon("ic_media_pause_button", android.R.drawable.ic_media_pause);
            previous = transportButton(transport, "上一首", transportIcon("ic_media_prev", android.R.drawable.ic_media_previous), () -> {
                if (supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS)) controller.getTransportControls().skipToPrevious();
            });
            toggle = transportButton(transport, "播放", playIcon, this::togglePlayback);
            next = transportButton(transport, "下一首", transportIcon("ic_media_next", android.R.drawable.ic_media_next), () -> {
                if (supports(PlaybackState.ACTION_SKIP_TO_NEXT)) controller.getTransportControls().skipToNext();
            });

            customScroll = new HorizontalScrollView(context);
            customActions = new LinearLayout(context);
            customScroll.addView(customActions);
            card.addView(customScroll, MATCH_PARENT, WRAP_CONTENT);
            output = new Button(context, null, android.R.attr.borderlessButtonStyle);
            output.setText("切换输出设备");
            output.setTextColor(accent);
            card.addView(output, WRAP_CONTENT, WRAP_CONTENT);
            output.setOnClickListener(v -> runControl(() -> {
                if (routerGeneration != ROUTER_GENERATION.get()) configureOutput();
                if (router != null && router.showSystemOutputSwitcher()) {
                    dismiss();
                } else {
                    hideOutput();
                }
            }));
        }

        void open(boolean showArt) {
            configureOutput();
            // The host status bar window may be only one row high.
            WindowMetrics metrics = context.getSystemService(WindowManager.class).getMaximumWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int[] position = new int[2];
            anchor.getLocationOnScreen(position);
            int margin = dp(8);
            yOffset = Math.max(bars.top, position[1] + anchor.getHeight()) + margin;
            int inset = Math.max(bars.left, bars.right);
            panelWidth = Math.min(dp(384), bounds.width() - 2 * (margin + inset));
            availableHeight = bounds.height() - yOffset - bars.bottom - margin;
            if (panelWidth <= 0 || availableHeight <= 0) {
                report("当前状态栏下方无可用播放器空间", null);
                dismiss();
                return;
            }
            bind(showArt);
            window.setWidth(panelWidth);
            window.setHeight(panelHeight);
            anchor.addOnAttachStateChangeListener(this);
            anchor.addOnLayoutChangeListener(anchorLayout);
            window.showAtLocation(anchor, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, yOffset);
            advance();
        }

        // Runs inside SystemUI, whose permission is checked at runtime.
        @SuppressLint("MissingPermission")
        void configureOutput() {
            routerGeneration = ROUTER_GENERATION.get();
            router = null;
            Context host = context.getApplicationContext();
            if (host.checkSelfPermission(Manifest.permission.MEDIA_CONTENT_CONTROL) == PackageManager.PERMISSION_GRANTED) {
                try {
                    router = MediaRouter2.getInstance(host, controller.getPackageName(), ROUTER_EXECUTOR, ROUTER_INVALIDATED);
                } catch (RuntimeException | LinkageError failure) {
                    report("媒体输出选择器不可用", failure);
                    router = null;
                }
            }
            output.setVisibility(router == null ? View.GONE : View.VISIBLE);
        }

        void hideOutput() {
            report("系统未显示媒体输出选择器", null);
            router = null;
            output.setVisibility(View.GONE);
            resize();
        }

        void bind(boolean showArt) {
            MediaMetadata metadata = controller.getMetadata();
            MediaDescription description = metadata == null ? null : metadata.getDescription();
            String song = description == null ? "" : displayText(description.getTitle(), 256);
            String performer = metadata == null ? "" : displayText(metadata.getText(MediaMetadata.METADATA_KEY_ARTIST), 256);
            if (performer.isEmpty() && description != null) performer = displayText(description.getSubtitle(), 256);
            title.setText(song.isEmpty() ? "正在播放" : song);
            artist.setText(performer);
            artist.setVisibility(TextUtils.isEmpty(performer) ? View.GONE : View.VISIBLE);
            Bitmap image = description == null || !showArt ? null : description.getIconBitmap();
            if (image != null && (image.isRecycled() || image.getWidth() > 4096 || image.getHeight() > 4096
                    || image.getByteCount() > 16 * 1024 * 1024)) image = null;
            Uri uri = description == null || !showArt || image != null ? null : description.getIconUri();
            bindCover(image, uri);
            duration = metadata == null ? 0 : Math.max(0, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
            String id = description == null ? "" : displayText(description.getMediaId(), 256);
            track = id + "\n" + song + "\n" + performer + "\n" + duration;
            playback = controller.getPlaybackState();
            boolean hasProgress = duration > 0 && playback != null && playback.getPosition() >= 0;
            seek.setVisibility(hasProgress ? View.VISIBLE : View.GONE);
            ((View) elapsed.getParent()).setVisibility(hasProgress ? View.VISIBLE : View.GONE);
            seek.setEnabled(hasProgress && supports(PlaybackState.ACTION_SEEK_TO));
            length.setText(DateUtils.formatElapsedTime(duration / 1000));
            boolean playing = isPlaying();
            Drawable icon = playing ? pauseIcon : playIcon;
            if (toggle.getDrawable() != icon) toggle.setImageDrawable(icon);
            toggle.setContentDescription(playing ? "暂停" : "播放");
            setAvailable(toggle, supports((playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY)
                    | PlaybackState.ACTION_PLAY_PAUSE));
            setAvailable(previous, supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS));
            setAvailable(next, supports(PlaybackState.ACTION_SKIP_TO_NEXT));
            if (customState != playback) {
                customState = playback;
                bindCustomActions();
            }
            resize();
            advance();
        }

        void resize() {
            card.measure(View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int height = Math.min(availableHeight, card.getMeasuredHeight());
            if (height != panelHeight && window.isShowing()) window.update(panelWidth, height);
            panelHeight = height;
        }

        void bindCover(Bitmap bitmap, Uri uri) {
            if (uri != null && (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                    || TextUtils.isEmpty(uri.getAuthority()) || uri.getAuthority().contains("@"))) uri = null;
            if (uri != null && Objects.equals(uri, pendingCover)) return;
            cancelCoverRequest();
            setCover(bitmap);
            if (uri == null) return;
            pendingCover = uri;
            CancellationSignal request = new CancellationSignal();
            coverRequest = request;
            Context host = context.getApplicationContext();
            String sessionPackage = controller.getPackageName();
            Size size = new Size(dp(64), dp(64));
            WeakReference<Panel> target = new WeakReference<>(this);
            Uri source = uri;
            ART_WORKER.execute(() -> loadCover(host, sessionPackage, source, size, request, target));
        }

        void setCover(Bitmap image) {
            cover.setImageBitmap(image);
            cover.setVisibility(image == null ? View.GONE : View.VISIBLE);
        }

        void cancelCoverRequest() {
            if (coverRequest != null) coverRequest.cancel();
            coverRequest = null;
            pendingCover = null;
        }

        void bindCustomActions() {
            customActions.removeAllViews();
            List<PlaybackState.CustomAction> actions = playback == null ? null : playback.getCustomActions();
            if (actions != null) {
                for (PlaybackState.CustomAction action : actions) {
                    if (action == null || TextUtils.isEmpty(action.getName())) continue;
                    Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
                    button.setText(displayText(action.getName(), 64));
                    button.setTextColor(accent);
                    button.setSingleLine();
                    button.setMaxWidth(dp(180));
                    button.setEllipsize(TextUtils.TruncateAt.END);
                    button.setOnClickListener(v -> runControl(() ->
                            controller.getTransportControls().sendCustomAction(action, action.getExtras())));
                    customActions.addView(button);
                    if (customActions.getChildCount() >= 16) break;
                }
            }
            customScroll.setVisibility(customActions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        }

        void advance() {
            scroll.removeCallbacks(tick);
            if (visible != this || dragging || seek.getVisibility() != View.VISIBLE) return;
            long position = playback.getPosition();
            long timestamp = playback.getLastPositionUpdateTime();
            if (isPlaying() && timestamp > 0) {
                long delta = Math.max(0, SystemClock.elapsedRealtime() - timestamp);
                position = (long) (position + delta * (double) playback.getPlaybackSpeed());
            }
            position = Math.max(0, Math.min(duration, position));
            seek.setProgress((int) Math.round(SEEK_STEPS * (double) position / duration));
            showElapsed(position);
            if (window.isShowing() && isPlaying() && playback.getPlaybackSpeed() != 0f) {
                scroll.postDelayed(tick, 1000);
            }
        }

        void showElapsed(long position) {
            String formatted = DateUtils.formatElapsedTime(position / 1000);
            if (!formatted.equals(elapsedText)) elapsed.setText(formatted);
            elapsedText = formatted;
        }

        void release() {
            if (playIcon instanceof Animatable) ((Animatable) playIcon).stop();
            if (pauseIcon instanceof Animatable) ((Animatable) pauseIcon).stop();
            cancelCoverRequest();
            scroll.removeCallbacks(tick);
            anchor.removeOnAttachStateChangeListener(this);
            anchor.removeOnLayoutChangeListener(anchorLayout);
            router = null;
        }

        void runControl(Runnable action) {
            if (visible != this || !anchor.isAttachedToWindow()) return;
            try {
                action.run();
            } catch (RuntimeException | LinkageError failure) {
                report("播放器操作失败", failure);
                dismiss();
            }
        }

        boolean supports(long flags) {
            return playback != null && (playback.getActions() & flags) != 0;
        }

        boolean isPlaying() {
            return playback != null && playback.getState() == PlaybackState.STATE_PLAYING;
        }

        void togglePlayback() {
            if (isPlaying() && supports(PlaybackState.ACTION_PAUSE)) {
                controller.getTransportControls().pause();
            } else if (!isPlaying() && supports(PlaybackState.ACTION_PLAY)) {
                controller.getTransportControls().play();
            } else if (supports(PlaybackState.ACTION_PLAY_PAUSE)) {
                controller.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
                controller.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
            }
        }

        long seekTime(int progress) {
            return Math.round(duration * (double) progress / SEEK_STEPS);
        }

        @Override public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
            dragTrack = track;
            scroll.removeCallbacks(tick);
        }

        @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            if (!fromUser) return;
            long position = seekTime(progress);
            showElapsed(position);
            // Keyboard and TalkBack adjustments do not call the touch-tracking methods.
            if (!dragging) seekTo(position);
        }

        @Override public void onStopTrackingTouch(SeekBar bar) {
            if (dragging && TextUtils.equals(dragTrack, track)) seekTo(seekTime(bar.getProgress()));
            dragging = false;
            advance();
        }

        void seekTo(long position) {
            if (seek.isEnabled()) runControl(() -> controller.getTransportControls().seekTo(position));
        }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) {
            if (visible == this) dismiss();
        }

        int dp(int value) {
            return Math.round(context.getResources().getDisplayMetrics().density * value);
        }

        GradientDrawable rounded(int color, int radius) {
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(color);
            shape.setCornerRadius(dp(radius));
            return shape;
        }

        LinearLayout row(LinearLayout parent) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            parent.addView(row, MATCH_PARENT, WRAP_CONTENT);
            return row;
        }

        TextView label(LinearLayout parent, int sp) {
            TextView label = new TextView(context);
            label.setTextSize(sp);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            parent.addView(label);
            return label;
        }

        @SuppressLint("DiscouragedApi")
        Drawable transportIcon(String name, int frameworkFallback) {
            try {
                Context host = anchor.getContext();
                int id = host.getResources().getIdentifier(name, "drawable", "com.android.systemui");
                Drawable drawable = id == 0 ? null : host.getDrawable(id);
                if (drawable != null) return drawable.mutate();
            } catch (RuntimeException ignored) {
                // Resource overlays can remove or replace an individual SystemUI drawable.
            }
            return context.getDrawable(frameworkFallback);
        }

        ImageButton transportButton(LinearLayout parent, String label, Drawable icon, Runnable action) {
            ImageButton button = new ImageButton(context, null, android.R.attr.borderlessButtonStyle);
            button.setContentDescription(label);
            button.setImageDrawable(icon);
            button.setImageTintList(ColorStateList.valueOf(accent));
            button.setOnClickListener(v -> runControl(() -> {
                action.run();
                Drawable currentIcon = button.getDrawable();
                if (currentIcon instanceof Animatable) ((Animatable) currentIcon).start();
            }));
            parent.addView(button, dp(56), dp(48));
            return button;
        }

        void setAvailable(ImageButton button, boolean enabled) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.38f);
        }
    }
}
