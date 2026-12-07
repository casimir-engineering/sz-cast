package com.intuition.szcast;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static MainActivity shown;
    private static final int REQ_CAPTURE = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private DisplayManager dm;
    private SharedPreferences prefs;
    private TextView status, cropButton, cropNote, previewHint, footer;
    private final com.intuition.updates.Updater.Listener updateWatch = this::showFooter;
    private View statusDot;
    private Switch autoSwitch;
    private CropFrameView preview;
    private LinearLayout cardList;
    private final List<View> formatRows = new ArrayList<>();
    private final List<TextView> resolutionViews = new ArrayList<>();
    private Presentation presentation;
    private boolean updatingSwitch;
    private Runnable afterStart; // what to do once cropping has started (Auto-detect once asked for it)

    static void refreshIfShown() { if (shown != null) { shown.refresh(); shown.showCards(); } }

    private final SharedPreferences.OnSharedPreferenceChangeListener cropWatch = (p, k) -> {
        if (!"cards".equals(k)) refresh();
    };

    private final DisplayManager.DisplayListener displayWatch = new DisplayManager.DisplayListener() {
        public void onDisplayAdded(int id) { refresh(); maybeShowOnProjector(); }
        public void onDisplayRemoved(int id) { refresh(); }
        public void onDisplayChanged(int id) { refresh(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.window(this);
        dm = getSystemService(DisplayManager.class);
        prefs = Crop.prefs(this);
        int pad = Ui.dp(this, 16);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, Ui.dp(this, 28), pad, pad);

        // Header: name and connection state
        TextView name = Ui.text(this, "SZ Cast", 30, Ui.TEXT);
        name.setTypeface(Ui.MEDIUM);
        col.addView(name);
        LinearLayout statusRow = Ui.row(this);
        statusDot = new View(this);
        statusRow.addView(statusDot, new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9)));
        status = Ui.text(this, "", 15, Ui.TEXT2);
        status.setPadding(Ui.dp(this, 8), 0, 0, 0);
        statusRow.addView(status);
        LinearLayout.LayoutParams sp = Ui.topMargin(this, 4);
        sp.bottomMargin = Ui.dp(this, 18);
        col.addView(statusRow, sp);

        // Projector
        LinearLayout proj = Ui.card(this);
        proj.addView(Ui.title(this, "Wireless display"));
        proj.addView(Ui.note(this, "Turn on screen mirroring on the wireless display, then pick it from the list."));
        LinearLayout pr = Ui.row(this);
        pr.addView(Ui.button(this, "Connect", true, v -> openCastPicker()), Ui.weight(this, 0));
        pr.addView(Ui.button(this, "Disconnect", false, v -> disconnect()), Ui.weight(this, 10));
        proj.addView(pr, Ui.topMargin(this, 10));
        col.addView(proj);

        // Automatic
        LinearLayout auto = Ui.card(this);
        auto.addView(Ui.title(this, "Find the black bars for me"));
        auto.addView(Ui.note(this, "Auto-detect once looks at your video 5 seconds after you tap it, so you have time "
                + "to switch to it with its controls hidden, and saves the result below. Live auto-crop keeps checking "
                + "while you watch. Both turn cropping on if it's off, and are also in the notification."));
        LinearLayout ar = Ui.row(this);
        ar.addView(Ui.button(this, "Auto-detect once", false, v -> detectSoon()), Ui.weight(this, 0));
        autoSwitch = new Switch(this);
        autoSwitch.setText("Live auto-crop");
        autoSwitch.setTextColor(Ui.TEXT);
        autoSwitch.setTextSize(15);
        autoSwitch.setTypeface(Ui.MEDIUM);
        autoSwitch.setSwitchPadding(Ui.dp(this, 10));
        int[][] states = {{android.R.attr.state_checked}, {}};
        autoSwitch.setThumbTintList(new ColorStateList(states, new int[]{Ui.ACCENT, 0xFFB8BEC8}));
        autoSwitch.setTrackTintList(new ColorStateList(states, new int[]{0x99FFB547, 0xFF3A3F4A}));
        autoSwitch.setOnCheckedChangeListener((v, on) -> { if (!updatingSwitch) setAuto(on); });
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        swp.setMarginStart(Ui.dp(this, 16));
        ar.addView(autoSwitch, swp);
        auto.addView(ar, Ui.topMargin(this, 10));
        col.addView(auto);

        // Crop
        LinearLayout crop = Ui.card(this);
        crop.addView(Ui.title(this, "Crop the picture"));
        cropNote = Ui.note(this, "");
        crop.addView(cropNote);
        cropButton = Ui.button(this, "", true, v -> toggleCrop());
        crop.addView(cropButton, Ui.topMargin(this, 10));

        TextView res = Ui.text(this, "Resolution", 15, Ui.TEXT);
        res.setTypeface(Ui.MEDIUM);
        crop.addView(res, Ui.topMargin(this, 20));
        crop.addView(Ui.note(this, "Full keeps the most detail in the area you keep. Lower settings ask less of your phone."));
        LinearLayout resRow = Ui.row(this);
        int[][] options = {{0}, {1920}, {1280}};
        String[] labels = {"Full", "1080p", "720p"};
        for (int i = 0; i < options.length; i++) {
            final int value = options[i][0];
            TextView o = Ui.button(this, labels[i], false, v -> {
                prefs.edit().putInt("capture_long_side", value).apply();
                refresh();
            });
            o.setTag(value);
            resolutionViews.add(o);
            resRow.addView(o, Ui.weight(this, i == 0 ? 0 : 8));
        }
        crop.addView(resRow, Ui.topMargin(this, 8));

        preview = new CropFrameView(this, false);
        preview.setClipToOutline(true);
        preview.setOutlineProvider(roundedOutline(14));
        preview.setOnClickListener(v -> startActivity(new Intent(this, CropEditorActivity.class)));
        crop.addView(preview, Ui.topMargin(this, 16));
        previewHint = Ui.note(this, "");
        crop.addView(previewHint);
        crop.addView(Ui.button(this, "Adjust on the picture", false,
                v -> startActivity(new Intent(this, CropEditorActivity.class))), Ui.topMargin(this, 8));

        TextView fmt = Ui.text(this, "Video shape", 15, Ui.TEXT);
        fmt.setTypeface(Ui.MEDIUM);
        crop.addView(fmt, Ui.topMargin(this, 20));
        crop.addView(Ui.note(this, "Keeps the middle of the screen in that shape."));
        for (Formats.Format f : Formats.ALL) {
            View row = formatRow(f);
            formatRows.add(row);
            crop.addView(row, Ui.topMargin(this, 6));
        }
        col.addView(crop);

        // Saved crops
        LinearLayout saved = Ui.card(this);
        saved.addView(Ui.title(this, "Saved crops"));
        cardList = new LinearLayout(this);
        cardList.setOrientation(LinearLayout.VERTICAL);
        saved.addView(cardList);
        col.addView(saved);

        // Version and updates
        footer = Ui.text(this, "", 14, Ui.TEXT2);
        footer.setGravity(android.view.Gravity.CENTER);
        footer.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        footer.setOnClickListener(v -> startActivity(new Intent(this, com.intuition.updates.UpdateActivity.class)));
        col.addView(footer, Ui.topMargin(this, 4));

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        com.intuition.updates.Updater.onAppStart(this);
    }

    private void showFooter() {
        com.intuition.updates.Updater.Release r = com.intuition.updates.Updater.offer;
        boolean newer = r != null && !r.version.equals(com.intuition.updates.Updater.skipped(this))
                && com.intuition.updates.Updater.status == com.intuition.updates.Updater.Status.AVAILABLE;
        footer.setText(newer ? "Version " + r.version + " is available · See what's new"
                : "Version " + com.intuition.updates.Updater.installedVersion(this) + " · Check for updates");
        footer.setTextColor(newer ? Ui.ACCENT : Ui.TEXT2);
    }

    @Override protected void onResume() {
        super.onResume();
        shown = this;
        CastService.appShown();
        dm.registerDisplayListener(displayWatch, handler);
        prefs.registerOnSharedPreferenceChangeListener(cropWatch);
        loadPreview();
        refresh();
        showCards();
        showFooter();
        com.intuition.updates.Updater.setListener(updateWatch);
    }

    @Override protected void onPause() {
        com.intuition.updates.Updater.clearListener(updateWatch);
        shown = null;
        CastService.appHidden();
        dm.unregisterDisplayListener(displayWatch);
        prefs.unregisterOnSharedPreferenceChangeListener(cropWatch);
        super.onPause();
    }

    // ---- projector connection (the phone's own Miracast does the link, picture and sound) ----

    private Display projector() {
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if ((d.getFlags() & Display.FLAG_PRIVATE) == 0 && !"sz-cast".equals(d.getName())) return d;
        }
        return null;
    }

    private void openCastPicker() {
        for (String a : new String[]{"android.settings.CAST_SETTINGS", "android.settings.WIFI_DISPLAY_SETTINGS"}) {
            try { startActivity(new Intent(a)); return; } catch (Exception ignored) {}
        }
        toast("This phone has no screen-casting settings");
    }

    private void disconnect() {
        try {
            DisplayManager.class.getMethod("disconnectWifiDisplay").invoke(dm);
            toast("Disconnecting");
        } catch (Exception e) {
            toast("Tap its name in the list to disconnect");
            openCastPicker();
        }
    }

    // ---- crop ----

    private void toggleCrop() {
        if (CastService.instance != null) {
            stopService(new Intent(this, CastService.class));
            hideOnProjector();
            return;
        }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        Intent i = Build.VERSION.SDK_INT >= 34
                ? mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : mpm.createScreenCaptureIntent();
        startActivityForResult(i, REQ_CAPTURE);
    }

    @Override protected void onActivityResult(int req, int code, Intent data) {
        if (req != REQ_CAPTURE) return;
        if (code != RESULT_OK || data == null) {
            afterStart = null;
            prefs.edit().putBoolean("auto", false).apply();
            refresh();
            toast("Screen sharing was not allowed");
            return;
        }
        startForegroundService(new Intent(this, CastService.class).putExtra("code", code).putExtra("data", data));
        waitForServiceThenShow(30);
    }

    private void waitForServiceThenShow(int triesLeft) {
        if (CastService.instance != null) {
            maybeShowOnProjector();
            refresh();
            Runnable r = afterStart;
            afterStart = null;
            if (r != null) r.run();
            return;
        }
        if (triesLeft > 0) handler.postDelayed(() -> waitForServiceThenShow(triesLeft - 1), 100);
    }

    private void maybeShowOnProjector() {
        Display d = projector();
        if (CastService.instance == null || d == null || ProjectorActivity.isOpen() || presentation != null) return;
        try {
            ActivityOptions o = ActivityOptions.makeBasic().setLaunchDisplayId(d.getDisplayId());
            startActivity(new Intent(this, ProjectorActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK), o.toBundle());
        } catch (Exception e) {
            // Some phones refuse to open apps on the projector; fall back to a window owned by this screen.
            presentation = new Presentation(this, d);
            presentation.setContentView(new CropView(presentation.getContext()));
            presentation.setOnDismissListener(x -> presentation = null);
            presentation.show();
        }
        refresh();
    }

    private void hideOnProjector() {
        ProjectorActivity.closeAll();
        if (presentation != null) presentation.dismiss();
    }

    /** The phone screen held sideways, the way videos are watched. */
    private float[] landscapeScreen() {
        int[] p = CastService.phoneScreen(dm);
        return new float[]{Math.max(p[0], p[1]), Math.min(p[0], p[1])};
    }

    private void applyFormat(Formats.Format f) {
        float[] s = landscapeScreen();
        stopAuto();
        Crop.set(prefs, true, Formats.crop(f.ratio, s[0], s[1]));
        refresh();
    }

    private void stopAuto() {
        if (CastService.instance != null) CastService.instance.setAuto(false);
        else prefs.edit().putBoolean("auto", false).apply();
    }

    private void setAuto(boolean on) {
        if (CastService.instance != null) CastService.instance.setAuto(on);
        else prefs.edit().putBoolean("auto", on).apply();
        refresh();
        if (on && CastService.instance == null) toggleCrop(); // Live auto-crop needs cropping on; the service starts it
    }

    private void detectSoon() {
        if (CastService.instance == null) { afterStart = this::detectSoon; toggleCrop(); return; }
        toast("Switch to your video now. Checking in 5 seconds.");
        handler.postDelayed(() -> { if (CastService.instance != null) CastService.instance.detectNow(false); }, 5000);
    }

    // ---- views ----

    private View formatRow(Formats.Format f) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(this, 48));
        row.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        row.setClickable(true);
        row.setOnClickListener(v -> applyFormat(f));
        ShapeIcon icon = new ShapeIcon(f.ratio);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 22)));
        TextView n = Ui.text(this, f.name, 15, Ui.TEXT);
        n.setTypeface(Ui.MEDIUM);
        row.addView(n, Ui.weight(this, 14));
        TextView r = Ui.text(this, f.ratioText, 14, Ui.TEXT2);
        row.addView(r);
        row.setTag(new Object[]{f, icon, n, r});
        return row;
    }

    /** A small rectangle in the format's shape (the whole screen for "Whole screen"). */
    private final class ShapeIcon extends View {
        private final float ratio;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int color = Ui.TEXT2;

        ShapeIcon(float ratio) { super(MainActivity.this); this.ratio = ratio; }

        @Override protected void onDraw(Canvas c) {
            float[] s = landscapeScreen();
            float r = ratio > 0 ? ratio : s[0] / s[1];
            float w = getWidth(), h = w / r;
            if (h > getHeight()) { h = getHeight(); w = h * r; }
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 2));
            float x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f, i = paint.getStrokeWidth() / 2f;
            c.drawRoundRect(x + i, y + i, x + w - i, y + h - i, Ui.dp(getContext(), 3), Ui.dp(getContext(), 3), paint);
        }
    }

    private ViewOutlineProvider roundedOutline(float radiusDp) {
        return new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(MainActivity.this, radiusDp));
            }
        };
    }

    private void loadPreview() {
        java.io.File f = CastService.snapshotFile(this);
        Bitmap b = f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
        preview.setBitmap(b);
        preview.setVisibility(b == null ? View.GONE : View.VISIBLE);
    }

    private void showCards() {
        cardList.removeAllViews();
        List<Cards.Card> cards = Cards.load(this);
        if (cards.isEmpty()) {
            cardList.addView(Ui.note(this, "None yet. Crops you save from Auto-detect once or from the picture show up here."));
            return;
        }
        float[] s = landscapeScreen();
        for (Cards.Card k : cards) {
            LinearLayout row = Ui.row(this);
            ImageView img = new ImageView(this);
            img.setAdjustViewBounds(true);
            img.setImageBitmap(BitmapFactory.decodeFile(k.image(this).getPath()));
            img.setClipToOutline(true);
            img.setOutlineProvider(roundedOutline(10));
            row.addView(img, new LinearLayout.LayoutParams(Ui.dp(this, 140), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            float w = k.landscape ? s[0] : s[1], h = k.landscape ? s[1] : s[0];
            Formats.Format f = Formats.match(k.crop, w, h);
            TextView t = Ui.text(this, f != null ? f.name + "  " + f.ratioText : "Keeps " + Formats.keptRatio(k.crop, w, h),
                    15, Ui.TEXT);
            t.setTypeface(Ui.MEDIUM);
            side.addView(t);
            LinearLayout btns = Ui.row(this);
            btns.addView(Ui.button(this, "Use", true, v -> {
                stopAuto();
                Crop.set(prefs, k.landscape, k.crop);
                toast("Crop applied");
                refresh();
            }), Ui.weight(this, 0));
            btns.addView(Ui.button(this, "Delete", false, v -> { Cards.delete(this, k.id); showCards(); }),
                    Ui.weight(this, 8));
            side.addView(btns, Ui.topMargin(this, 8));
            row.addView(side, Ui.weight(this, 14));
            cardList.addView(row, Ui.topMargin(this, 12));
        }
    }

    private void refresh() {
        Display d = projector();
        status.setText(d == null ? "Not connected" : "Connected to " + d.getName());
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(d == null ? Ui.TEXT2 : Ui.GOOD);
        statusDot.setBackground(dot);

        boolean cropping = CastService.instance != null;
        cropButton.setText(cropping ? "Stop cropping" : "Start cropping");
        cropButton.setBackground(Ui.pressable(this, cropping ? Ui.SURFACE2 : Ui.ACCENT, 24));
        cropButton.setTextColor(cropping ? Ui.TEXT : Ui.ON_ACCENT);
        cropNote.setText(cropping
                ? "The wireless display shows only the area you keep, enlarged without stretching. Sound plays as usual."
                : "Shows only part of your phone's screen on the wireless display, to remove the black bars around a video. "
                + "When Android asks what to share, choose Entire screen.");

        updatingSwitch = true;
        autoSwitch.setChecked(prefs.getBoolean("auto", false));
        updatingSwitch = false;

        int res = prefs.getInt("capture_long_side", 0);
        for (TextView o : resolutionViews) {
            boolean on = (Integer) o.getTag() == res;
            o.setBackground(Ui.pressable(this, on ? Ui.ACCENT : Ui.SURFACE2, 24));
            o.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
        }

        float[] c = Crop.get(prefs, true);
        float[] s = landscapeScreen();
        Formats.Format current = Formats.match(c, s[0], s[1]);
        for (View row : formatRows) {
            Object[] tag = (Object[]) row.getTag();
            boolean on = tag[0] == current;
            row.setBackground(Ui.pressable(this, on ? Ui.ACCENT : Ui.SURFACE2, 14));
            ((TextView) tag[2]).setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
            ((TextView) tag[3]).setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT2);
            ShapeIcon icon = (ShapeIcon) tag[1];
            icon.color = on ? Ui.ON_ACCENT : Ui.TEXT2;
            icon.invalidate();
        }

        Bitmap pb = preview.bitmap();
        if (pb != null) preview.setMargins(Crop.get(prefs, pb.getWidth() > pb.getHeight()));
        previewHint.setText(pb != null
                ? "The last picture of your video. The bright area is what the wireless display shows. Tap it to change the crop."
                : cropping ? "Play your video for a few seconds and come back: its picture shows here so you can draw the crop."
                : "After you start cropping and play a video, its picture shows here so you can draw the crop.");
    }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show(); }
}
