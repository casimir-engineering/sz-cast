package com.intuition.szcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Shows the captured phone screen, cut to the crop box and fitted to the projector without stretching.
 *
 * The capture draws straight into a SurfaceView, which SurfaceFlinger composes and scales itself: no frame waits
 * for this app to draw it. The SurfaceView sits behind the window, so the opaque mask drawn above it hides
 * everything outside the crop box.
 *
 * A SurfaceView is made for one frame size and replaced when the capture changes size (the phone turns, or the
 * capture size setting changes). The capture stops feeding the old one before it changes size, and only starts on
 * the new one once its size is set, so neither ever holds a picture of the wrong shape and no frame can show
 * stretched. The mask covers the whole picture until the new one has received its first frame.
 */
public class CropView extends FrameLayout implements SurfaceHolder.Callback,
        CastService.FrameListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final Mask mask;
    private final Rect box = new Rect(); // the crop box, in this view's coordinates
    private final Bitmap probe = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
    private SurfaceView sv;
    private int svW, svH;     // the frame size sv was made for
    private Surface attached; // sv's surface while the capture draws into it
    private boolean covered = true;
    private long coveredAt;

    public CropView(Context c) {
        super(c);
        setBackgroundColor(Color.BLACK);
        prefs = Crop.prefs(c);
        mask = new Mask(c);
        addView(mask, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        newSurfaceView();
    }

    private void newSurfaceView() {
        sv = new SurfaceView(getContext());
        svW = CastService.frameW; svH = CastService.frameH;
        SurfaceHolder h = sv.getHolder();
        // 8 bits per channel (SurfaceView's default is 16-bit RGB_565), opaque so the capture's alpha never matters.
        h.setFormat(PixelFormat.RGBX_8888);
        // The buffer keeps the capture's size; SurfaceFlinger scales it to the view.
        if (svW > 0) h.setFixedSize(svW, svH);
        h.addCallback(this);
        addView(sv, 0, new LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT)); // under the mask
        relayout();
    }

    private boolean sizeMatches() {
        return svW > 0 && svW == CastService.frameW && svH == CastService.frameH;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        post(this::relayout);
    }

    void relayout() {
        int vw = getWidth(), vh = getHeight();
        int fw = CastService.frameW, fh = CastService.frameH;
        if (vw == 0 || vh == 0 || fw == 0 || fh == 0) return;
        float[] c = Crop.get(prefs, fw > fh);
        float cw = (1 - c[0] - c[2]) * fw, ch = (1 - c[1] - c[3]) * fh;
        float s = Math.min(vw / cw, vh / ch);
        int dw = Math.max(1, Math.round(cw * s)), dh = Math.max(1, Math.round(ch * s));
        int left = (vw - dw) / 2, top = (vh - dh) / 2;
        box.set(left, top, left + dw, top + dh);
        mask.invalidate();
        // A SurfaceView made for another frame size is never moved: it is covered and about to go.
        if (sizeMatches()) {
            LayoutParams lp = (LayoutParams) sv.getLayoutParams();
            lp.width = Math.round(fw * s); lp.height = Math.round(fh * s);
            lp.leftMargin = left - Math.round(c[0] * fw * s); lp.topMargin = top - Math.round(c[1] * fh * s);
            sv.setLayoutParams(lp);
        }
        android.util.Log.i("szcast", "crop view " + vw + "x" + vh + " frame " + fw + "x" + fh
                + " crop " + java.util.Arrays.toString(c) + " box " + box.toShortString());
    }

    // ---- the surface ----

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (sv == null || h != sv.getHolder()) return;
        cover();
        // Made for a size the capture no longer has: swap it, outside this callback (it runs mid-layout).
        if (!sizeMatches()) { main.post(() -> { if (sv.getHolder() == h && !sizeMatches()) replace(); }); return; }
        CastService cs = CastService.instance;
        if (cs == null) return;
        attached = h.getSurface();
        cs.attach(attached, this);
        main.post(probeTick);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hgt) {}

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        Surface s = h.getSurface();
        if (CastService.instance != null) CastService.instance.detach(s);
        if (s == attached) { attached = null; cover(); }
    }

    /** The capture changed size. It has already stopped drawing into our surface. */
    @Override public void onFrameSize(int w, int h) {
        if (w == svW && h == svH) {
            // Our surface already has this size: just make sure the capture still draws into it.
            if (attached != null && CastService.instance != null) CastService.instance.attach(attached, this);
            relayout();
            return;
        }
        attached = null;
        cover();
        replace();
    }

    /** Puts in a SurfaceView made for the current frame size; the old one goes once the cover has been drawn. */
    private void replace() {
        SurfaceView old = sv;
        old.getHolder().removeCallback(this);
        if (CastService.instance != null) CastService.instance.detach(old.getHolder().getSurface());
        newSurfaceView();
        Runnable remove = () -> { if (old.getParent() == this) removeView(old); };
        getViewTreeObserver().registerFrameCommitCallback(remove);
        main.postDelayed(remove, 250); // in case no frame gets drawn
    }

    // ---- covering the picture until the new surface has a frame ----

    private void cover() {
        covered = true;
        coveredAt = SystemClock.uptimeMillis();
        main.removeCallbacks(probeTick);
        mask.invalidate();
    }

    /**
     * A new surface only ever receives frames of its own size, so a successful copy means the right picture is
     * there. After a second, uncover anyway: the cover only hides an empty surface, never a stretched one.
     */
    private final Runnable probeTick = new Runnable() {
        @Override public void run() {
            if (!covered || attached == null) return;
            SurfaceView target = sv;
            try {
                PixelCopy.request(target, probe, r -> {
                    if (target != sv || attached == null || !covered) return;
                    if (r == PixelCopy.SUCCESS || SystemClock.uptimeMillis() - coveredAt > 1000) uncover();
                    else main.postDelayed(probeTick, 16);
                }, main);
            } catch (RuntimeException e) {
                if (SystemClock.uptimeMillis() - coveredAt > 1000) uncover(); else main.postDelayed(probeTick, 16);
            }
        }
    };

    private void uncover() {
        covered = false;
        mask.invalidate();
    }

    /** Opaque black over everything but the crop box, or over everything while covered. */
    private final class Mask extends View {
        private final Paint black = new Paint();
        Mask(Context c) { super(c); black.setColor(Color.BLACK); }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (covered || box.isEmpty()) { cv.drawRect(0, 0, w, h, black); return; }
            cv.drawRect(0, 0, w, box.top, black);
            cv.drawRect(0, box.bottom, w, h, black);
            cv.drawRect(0, box.top, box.left, box.bottom, black);
            cv.drawRect(box.right, box.top, w, box.bottom, black);
        }
    }

    // ---- lifecycle ----

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String k) { relayout(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        prefs.registerOnSharedPreferenceChangeListener(this);
        relayout();
    }

    @Override protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    /** Stops showing the capture. Safe to call more than once. */
    void release() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        main.removeCallbacks(probeTick);
        CastService cs = CastService.instance;
        if (cs != null) {
            cs.removeListener(this);
            if (attached != null) cs.detach(attached);
        }
        attached = null;
    }
}
