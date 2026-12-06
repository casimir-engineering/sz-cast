package com.intuition.szcast;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static MainActivity shown;
    private static final int REQ_CAPTURE = 1;
    private static final String[] SIDE_NAMES = {"Left", "Top", "Right", "Bottom"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private DisplayManager dm;
    private SharedPreferences prefs;
    private TextView status;
    private Button cropButton, autoButton;
    private LinearLayout cardList;
    private final SeekBar[] bars = new SeekBar[4];
    private final TextView[] barLabels = new TextView[4];
    private Presentation presentation;
    private boolean updatingBars;

    static void refreshIfShown() { if (shown != null) { shown.refresh(); shown.showCards(); } }

    private final SharedPreferences.OnSharedPreferenceChangeListener cropWatch = (p, k) -> {
        if (!"cards".equals(k)) refreshBars();
    };

    private final DisplayManager.DisplayListener displayWatch = new DisplayManager.DisplayListener() {
        public void onDisplayAdded(int id) { refresh(); maybeShowOnProjector(); }
        public void onDisplayRemoved(int id) { refresh(); }
        public void onDisplayChanged(int id) { refresh(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dm = getSystemService(DisplayManager.class);
        prefs = Crop.prefs(this);
        int pad = dp(16);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(18);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(status);

        col.addView(button("Connect to projector", v -> openCastPicker()));
        col.addView(button("Disconnect", v -> disconnect()));

        col.addView(heading("Remove black bars"));
        col.addView(note("Crops the picture sent to the projector. Sound keeps playing as usual. "
                + "Choose “Entire screen” when Android asks what to share."));
        cropButton = button("", v -> toggleCrop());
        col.addView(cropButton);

        LinearLayout presets = new LinearLayout(this);
        presets.addView(button("Whole screen", v -> setCrop(new float[4])), weight());
        presets.addView(button("16:9 video", v -> preset(16f / 9f)), weight());
        presets.addView(button("Wide film", v -> preset(2.39f)), weight());
        col.addView(presets);

        LinearLayout autoRow = new LinearLayout(this);
        autoRow.addView(button("Remove bars now", v -> detectSoon()), weight());
        autoButton = button("", v -> toggleAuto());
        autoRow.addView(autoButton, weight());
        col.addView(autoRow);
        col.addView(note("\u201cRemove bars now\u201d looks at your video 4 seconds after you tap it and saves the result "
                + "below: have the video playing with its controls hidden by then. Automatic keeps checking while "
                + "you watch. Both are also in the notification."));

        col.addView(note("Fine-tune for videos watched sideways:"));
        for (int i = 0; i < 4; i++) {
            final int side = i;
            barLabels[i] = new TextView(this);
            col.addView(barLabels[i]);
            bars[i] = new SeekBar(this);
            bars[i].setMax(450); // tenths of a percent, up to 45 %
            bars[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (updatingBars) return;
                    float[] c = Crop.get(prefs, true);
                    c[side] = p / 1000f;
                    stopAuto();
                    Crop.set(prefs, true, c);
                    showBarLabels(c);
                }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) {}
            });
            col.addView(bars[i]);
        }

        col.addView(heading("Saved crops"));
        cardList = new LinearLayout(this);
        cardList.setOrientation(LinearLayout.VERTICAL);
        col.addView(cardList);

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
    }

    @Override protected void onResume() {
        super.onResume();
        shown = this;
        dm.registerDisplayListener(displayWatch, handler);
        prefs.registerOnSharedPreferenceChangeListener(cropWatch);
        refresh();
        showCards();
    }

    @Override protected void onPause() {
        shown = null;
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
            toast("Tap the projector's name to disconnect");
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
        if (code != RESULT_OK || data == null) { toast("Screen sharing was not allowed"); return; }
        startForegroundService(new Intent(this, CastService.class).putExtra("code", code).putExtra("data", data));
        waitForServiceThenShow(30);
    }

    private void waitForServiceThenShow(int triesLeft) {
        if (CastService.instance != null) { maybeShowOnProjector(); refresh(); return; }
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

    private void preset(float videoAspect) {
        int[] p = CastService.phoneScreen(dm);
        float w = Math.max(p[0], p[1]), h = Math.min(p[0], p[1]);
        float[] c = new float[4];
        if (w / h > videoAspect) c[0] = c[2] = (w - h * videoAspect) / 2f / w;   // bars at the sides
        else c[1] = c[3] = (h - w / videoAspect) / 2f / h;                     // bars top and bottom
        setCrop(c);
    }

    private void setCrop(float[] c) {
        stopAuto();
        Crop.set(prefs, true, c);
        refresh();
    }

    private void stopAuto() {
        if (CastService.instance != null) CastService.instance.setAuto(false);
        else prefs.edit().putBoolean("auto", false).apply();
    }

    private void toggleAuto() {
        boolean on = !prefs.getBoolean("auto", false);
        if (CastService.instance != null) CastService.instance.setAuto(on);
        else prefs.edit().putBoolean("auto", on).apply();
        if (on && CastService.instance == null) toast("Automatic will start when you start cropping");
        refresh();
    }

    private void detectSoon() {
        if (CastService.instance == null) { toast("Start cropping first"); return; }
        toast("Switch to your video now. Checking in 4 seconds.");
        handler.postDelayed(() -> { if (CastService.instance != null) CastService.instance.detectNow(false); }, 4000);
    }

    private void showCards() {
        cardList.removeAllViews();
        java.util.List<Cards.Card> cards = Cards.load(this);
        if (cards.isEmpty()) {
            cardList.addView(note("None yet. Use \u201cRemove bars now\u201d while a video is playing."));
            return;
        }
        for (Cards.Card k : cards) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(6), 0, dp(6));
            android.widget.ImageView img = new android.widget.ImageView(this);
            img.setAdjustViewBounds(true);
            img.setImageBitmap(android.graphics.BitmapFactory.decodeFile(k.image(this).getPath()));
            row.addView(img, new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setPadding(dp(10), 0, 0, 0);
            TextView t = new TextView(this);
            t.setText(String.format("Left %.1f %%  Right %.1f %%\nTop %.1f %%  Bottom %.1f %%",
                    k.crop[0] * 100, k.crop[2] * 100, k.crop[1] * 100, k.crop[3] * 100));
            side.addView(t);
            LinearLayout btns = new LinearLayout(this);
            btns.addView(button("Use", v -> {
                stopAuto();
                Crop.set(prefs, k.landscape, k.crop);
                toast("Crop applied");
                refresh();
            }));
            btns.addView(button("Delete", v -> { Cards.delete(this, k.id); showCards(); }));
            side.addView(btns);
            row.addView(side, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cardList.addView(row);
        }
    }

    // ---- UI ----

    private void refresh() {
        Display d = projector();
        status.setText(d == null ? "Projector not connected" : "Connected to " + d.getName());
        boolean cropping = CastService.instance != null;
        cropButton.setText(cropping ? "Stop cropping" : "Start cropping");
        refreshBars();
    }

    private void refreshBars() {
        autoButton.setText(prefs.getBoolean("auto", false) ? "Automatic: on" : "Automatic: off");
        float[] c = Crop.get(prefs, true);
        updatingBars = true;
        for (int i = 0; i < 4; i++) bars[i].setProgress(Math.round(c[i] * 1000));
        updatingBars = false;
        showBarLabels(c);
    }

    private void showBarLabels(float[] c) {
        for (int i = 0; i < 4; i++) barLabels[i].setText(String.format("%s: %.1f %%", SIDE_NAMES[i], c[i] * 100));
    }

    private Button button(String text, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private TextView heading(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(18);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(24), 0, dp(4));
        return v;
    }

    private TextView note(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setPadding(0, dp(4), 0, dp(8));
        return v;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show(); }
}
