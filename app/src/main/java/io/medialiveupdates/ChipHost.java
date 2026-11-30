package io.medialiveupdates;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Objects;

/** Uses only surplus space beside the measured native start-side content on a known layout. */
final class ChipHost {
    private final FrameLayout slot;
    private final ViewGroup content, row;
    private final View clock, notificationIcons;
    private final ViewGroup notificationArea;
    private final int chipHeight, chipRadius, desktopConfig;
    private final CapsuleRuntime owner;
    private final LinearLayout chip;
    private final ImageView image;
    private final TextView label;
    private final PlayerPopup player = new PlayerPopup();
    private final ViewTreeObserver.OnGlobalLayoutListener layout;
    private MediaController current;
    private Config config;
    private String iconPackage;
    private Bitmap originalArt;
    private int backgroundColor, foregroundColor;
    private boolean closed;

    private static View find(View parent, String name) {
        int id = parent.getResources().getIdentifier(name, "id", SystemUiHook.TARGET);
        return id == 0 ? null : parent.findViewById(id);
    }

    static ChipHost create(ViewGroup root, CapsuleRuntime owner) {
        View slot = find(root, "status_bar_start_side_container");
        if (!(slot instanceof FrameLayout) || slot.getLayoutParams().width == ViewGroup.LayoutParams.WRAP_CONTENT) return null;
        View content = find(slot, "status_bar_start_side_content");
        View row = find(slot, "status_bar_start_side_except_heads_up");
        View clock = row == null ? null : find(row, "clock");
        View area = row == null ? null : find(row, "start_side_notif_and_chip_container");
        View icons = area == null ? null : find(area, "notification_icon_area");
        if (!(content instanceof ViewGroup) || content.getParent() != slot || !(row instanceof LinearLayout)
                || ((LinearLayout) row).getOrientation() != LinearLayout.HORIZONTAL || row.getParent() != content
                || clock == null || clock.getParent() != row || !(area instanceof FrameLayout) || area.getParent() != row
                || icons == null || icons.getParent() != area
                || content.getLayoutParams().width != ViewGroup.LayoutParams.WRAP_CONTENT) return null;
        ChipHost host = new ChipHost((FrameLayout) slot, (ViewGroup) content, (ViewGroup) row,
                clock, (ViewGroup) area, icons, owner);
        try { host.attach(); }
        catch (RuntimeException | Error e) { host.close(); throw e; }
        return host;
    }

    private ChipHost(FrameLayout slot, ViewGroup content, ViewGroup row, View clock,
            ViewGroup notificationArea, View notificationIcons, CapsuleRuntime owner) {
        this.slot = slot;
        this.content = content;
        this.row = row;
        this.clock = clock;
        this.owner = owner;
        this.notificationArea = notificationArea;
        this.notificationIcons = notificationIcons;
        chipHeight = dimension("ongoing_appops_chip_height", 24);
        chipRadius = dimension("ongoing_activity_chip_corner_radius", 28);
        desktopConfig = slot.getResources().getIdentifier("config_useDesktopStatusBar", "bool", SystemUiHook.TARGET);
        Context context = slot.getContext();
        chip = new LinearLayout(context);
        chip.setVisibility(View.GONE);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(4), 0, dp(4), 0);
        chip.setClipToOutline(true);
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int iconSize = dimension("ongoing_activity_chip_icon_size", 16);
        chip.addView(image, new LinearLayout.LayoutParams(iconSize, iconSize));
        label = new TextView(context);
        label.setTextSize(12);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-2, -2);
        text.setMarginStart(dimension("ongoing_activity_chip_icon_text_padding", 4));
        chip.addView(label, text);
        layout = () -> owner.protect(this::place);
    }

    private void attach() {
        slot.addView(chip, new FrameLayout.LayoutParams(1, 1, Gravity.START | Gravity.CENTER_VERTICAL));
        slot.getViewTreeObserver().addOnGlobalLayoutListener(layout);
        chip.setOnClickListener(v -> owner.protect(() -> {
            if (owner.mayShow() && config != null && config.expand && current != null
                    && chip.isShown()) player.show(chip, current, config.art);
        }));
    }

    void render(MediaController controller, Config settings) {
        config = settings;
        player.setDebug(settings.debug);
        current = controller;
        if (current == null) {
            hide();
            image.setImageDrawable(null);
            iconPackage = null;
            originalArt = null;
            return;
        }
        MediaMetadata metadata = current.getMetadata();
        String title = metadata == null ? null : metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(title) && metadata != null && metadata.getDescription().getTitle() != null)
            title = metadata.getDescription().getTitle().toString();
        if (TextUtils.isEmpty(title)) title = "媒体播放";
        if (title.length() > 256) title = title.substring(0, 256);
        label.setText(title);
        chip.setContentDescription((config.expand ? "展开媒体播放器，" : "媒体，") + title);
        chip.setClickable(config.expand);
        chip.setFocusable(config.expand);
        Bitmap art = config.art && metadata != null ? metadata.getDescription().getIconBitmap() : null;
        if (art != null && (art.isRecycled() || art.getWidth() > 4096 || art.getHeight() > 4096
                || art.getAllocationByteCount() > 16 * 1024 * 1024)) art = null;
        String pkg = current.getPackageName();
        if (!Objects.equals(iconPackage, pkg) || originalArt != art) {
            iconPackage = pkg;
            originalArt = art;
            if (art != null && !art.isRecycled()) {
                image.setImageBitmap(Bitmap.createScaledBitmap(art, dp(24), dp(24), true));
            } else {
                try { image.setImageDrawable(slot.getContext().getPackageManager().getApplicationIcon(pkg)); }
                catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    image.setImageResource(android.R.drawable.ic_media_play);
                }
            }
        }
        if (config.expand) player.update(current, config.art); else player.dismiss();
        place();
    }

    private void hide() {
        chip.setVisibility(View.GONE);
        player.dismiss();
    }

    private boolean visible(View v) { return v != null && v.isShown() && v.getAlpha() > 0f; }

    private void place() {
        if (closed) return;
        if (current == null || !visible(content) || !visible(row) || !visible(clock)
                || (desktopConfig != 0 && slot.getResources().getBoolean(desktopConfig))) {
            hide(); return;
        }
        for (int i = 0; i < slot.getChildCount(); i++) {
            View child = slot.getChildAt(i);
            if (child != content && child != chip && visible(child)) { hide(); return; }
        }
        boolean rtl = slot.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child != row && occupies(child)) { hide(); return; }
        }
        for (int i = 0; i < notificationArea.getChildCount(); i++) {
            View child = notificationArea.getChildAt(i);
            if (child != notificationIcons && occupies(child) && child.getWidth() > 0) { hide(); return; }
        }
        // The phone binder inserts its wrap-content ComposeView before notificationArea.
        // Reserve every visible row child, including the full measured extent of native chips.
        int end = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (!occupies(child)) continue;
            float origin = content.getX() + row.getX() + child.getX();
            int edge = (int) Math.ceil(rtl ? slot.getWidth() - origin : origin + child.getWidth());
            end = Math.max(end, edge);
        }
        int gap = dp(2);
        int available = MediaPolicy.space(slot.getWidth(), end, gap, dp(25), dp(110));
        int height = Math.min(slot.getHeight(), chipHeight);
        if (available == 0 || height < dp(16)) { hide(); return; }
        boolean showTitle = config.title && available >= dp(46);
        label.setVisibility(showTitle ? View.VISIBLE : View.GONE);
        int desired = dp(25);
        if (showTitle) desired = dp(29) + (int) Math.ceil(label.getPaint().measureText(label.getText().toString()));
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) chip.getLayoutParams();
        int width = Math.min(available, desired);
        if (p.width != width || p.height != height || p.getMarginStart() != end + gap) {
            p.width = width;
            p.height = height;
            p.setMarginStart(end + gap);
            chip.setLayoutParams(p);
        }
        updateColors();
        chip.setVisibility(View.VISIBLE);
    }

    private static boolean occupies(View view) { return view != null && view.getVisibility() == View.VISIBLE; }

    private void updateColors() {
        Context context = slot.getContext();
        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = context.getColor(night ? android.R.color.system_accent1_800 : android.R.color.system_accent1_100);
        int fg = context.getColor(night ? android.R.color.system_accent1_100 : android.R.color.system_accent1_900);
        if (bg == backgroundColor && fg == foregroundColor) return;
        backgroundColor = bg;
        foregroundColor = fg;
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(chipRadius);
        shape.setColor(bg);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf((fg & 0xffffff) | 0x33000000), shape, null));
        label.setTextColor(fg);
    }

    void dismiss() { player.dismiss(); }
    void close() {
        closed = true;
        if (slot.getViewTreeObserver().isAlive()) slot.getViewTreeObserver().removeOnGlobalLayoutListener(layout);
        try { player.dismiss(); }
        finally { if (chip.getParent() == slot) slot.removeView(chip); }
    }

    private int dp(int value) {
        return Math.round(value * slot.getResources().getDisplayMetrics().density);
    }

    private int dimension(String name, int fallbackDp) {
        int id = slot.getResources().getIdentifier(name, "dimen", SystemUiHook.TARGET);
        return id == 0 ? dp(fallbackDp) : slot.getResources().getDimensionPixelSize(id);
    }
}
