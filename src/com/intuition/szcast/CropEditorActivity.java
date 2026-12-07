package com.intuition.szcast;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Draw the crop on the last picture of your video. Nothing changes on the projector until you tap Apply. */
public class CropEditorActivity extends Activity {
    private CropFrameView frame;
    private boolean landscape;
    private float screenW, screenH;
    private long shownFileTime;
    private final List<TextView> formatViews = new ArrayList<>();
    private int selected; // index in formatViews: 0 = free, then Formats.ALL

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.window(this);
        Bitmap bmp = load();
        if (bmp == null) { showEmpty(); return; }
        landscape = bmp.getWidth() > bmp.getHeight();
        setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);

        frame = new CropFrameView(this, true);
        frame.setBitmap(bmp);
        screenW = bmp.getWidth();
        screenH = bmp.getHeight();
        float[] current = Crop.get(Crop.prefs(this), landscape);
        frame.setMargins(current);
        frame.setListener(m -> select(0, false)); // a hand-drawn crop is free-form, unless a shape is locked

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        side.setPadding(p, p, p, p);
        side.addView(Ui.title(this, "Adjust crop"));
        side.addView(Ui.note(this, "Drag the corners or edges, or move the box. Pick a shape to keep it while you resize."));
        formatViews.add(formatRow("Free", "Any shape", 0));
        for (int i = 0; i < Formats.ALL.length; i++) formatViews.add(formatRow(Formats.ALL[i].name, Formats.ALL[i].ratioText, i + 1));
        for (TextView v : formatViews) side.addView(v, Ui.topMargin(this, 6));
        Formats.Format f = Formats.match(current, screenW, screenH);
        selected = f == null ? 0 : indexOf(f) + 1;
        frame.setLock(f == null ? 0 : f.ratio);
        paintSelection();

        LinearLayout buttons = Ui.row(this);
        buttons.addView(Ui.button(this, "Cancel", false, v -> finish()), Ui.weight(this, 0));
        buttons.addView(Ui.button(this, "Apply", true, v -> apply(false)), Ui.weight(this, 8));
        side.addView(buttons, Ui.topMargin(this, 16));
        side.addView(Ui.button(this, "Apply and save as card", false, v -> apply(true)), Ui.topMargin(this, 8));

        ScrollView sideScroll = new ScrollView(this);
        sideScroll.addView(side);
        LinearLayout root = new LinearLayout(this);
        if (landscape) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.addView(frame, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            root.addView(sideScroll, new LinearLayout.LayoutParams(Ui.dp(this, 260), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.3f));
            root.addView(sideScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        CastService.appShown();
        // Back from the video with a newer picture: show it, keeping the box where it is.
        java.io.File f = CastService.snapshotFile(this);
        if (frame != null && f.lastModified() != shownFileTime) {
            Bitmap bmp = load();
            if (bmp != null && (bmp.getWidth() > bmp.getHeight()) == landscape) frame.setBitmap(bmp);
        }
    }

    @Override protected void onPause() {
        CastService.appHidden();
        super.onPause();
    }

    private Bitmap load() {
        java.io.File f = CastService.snapshotFile(this);
        if (!f.exists()) return null;
        shownFileTime = f.lastModified();
        return BitmapFactory.decodeFile(f.getPath());
    }

    private void showEmpty() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 32);
        col.setPadding(p, p, p, p);
        TextView t = Ui.title(this, "No picture of your video yet");
        t.setGravity(Gravity.CENTER);
        col.addView(t);
        TextView n = Ui.note(this, "Tap Start cropping, play your video for a few seconds, then come back here. "
                + "You'll draw the crop on the last picture of it.");
        n.setGravity(Gravity.CENTER);
        col.addView(n);
        col.addView(Ui.button(this, "Back", true, v -> finish()), Ui.topMargin(this, 20));
        FrameLayout root = new FrameLayout(this);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
    }

    private TextView formatRow(String name, String ratio, int index) {
        TextView v = Ui.text(this, name + "   " + ratio, 14, Ui.TEXT);
        v.setTypeface(Ui.MEDIUM);
        v.setMinHeight(Ui.dp(this, 40));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        v.setClickable(true);
        v.setOnClickListener(x -> select(index, true));
        return v;
    }

    /** Selects a shape; when asked, also reshapes the box to the largest one of that shape, centred. */
    private void select(int index, boolean reshape) {
        // Drawing keeps a locked shape locked; "Whole screen" has no shape to keep, so drawing makes it free.
        if (index == 0 && !reshape && selected != 0 && Formats.ALL[selected - 1].ratio > 0) return;
        selected = index;
        Formats.Format f = index == 0 ? null : Formats.ALL[index - 1];
        frame.setLock(f == null || f.ratio <= 0 ? 0 : f.ratio);
        if (reshape && f != null) frame.setMargins(Formats.crop(f.ratio, screenW, screenH));
        paintSelection();
    }

    private void paintSelection() {
        for (int i = 0; i < formatViews.size(); i++) {
            boolean on = i == selected;
            TextView v = formatViews.get(i);
            v.setBackground(Ui.pressable(this, on ? Ui.ACCENT : Ui.SURFACE2, 14));
            v.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
        }
    }

    private int indexOf(Formats.Format f) {
        for (int i = 0; i < Formats.ALL.length; i++) if (Formats.ALL[i] == f) return i;
        return -1;
    }

    private void apply(boolean saveCard) {
        float[] m = frame.margins();
        CastService s = CastService.instance;
        if (s != null) s.setAuto(false);
        else Crop.prefs(this).edit().putBoolean("auto", false).apply();
        Crop.set(Crop.prefs(this), landscape, m);
        if (saveCard) Cards.add(this, frame.bitmap(), m, landscape);
        Toast.makeText(this, saveCard ? "Crop applied and saved" : "Crop applied", Toast.LENGTH_SHORT).show();
        finish();
    }
}
