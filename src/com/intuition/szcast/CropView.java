package com.intuition.szcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.view.Gravity;
import android.view.TextureView;
import android.widget.FrameLayout;

/** Shows the captured phone screen, cut to the crop box and fitted to the projector without stretching. */
public class CropView extends FrameLayout implements TextureView.SurfaceTextureListener,
        CastService.FrameListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private final TextureView tv;
    private final FrameLayout box; // the crop window: clips the full-size picture inside it
    private final SharedPreferences prefs;
    private SurfaceTexture st;
    // After the phone rotates, frames of the old shape may still be queued. They would show stretched in the
    // new layout, so the picture stays hidden until this many frames of the new shape have been drawn.
    private int hiddenFrames;

    public CropView(Context c) {
        super(c);
        setBackgroundColor(Color.BLACK);
        tv = new TextureView(c);
        tv.setSurfaceTextureListener(this);
        box = new FrameLayout(c);
        box.setClipChildren(true);
        box.addView(tv, new LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
        addView(box, new LayoutParams(1, 1, Gravity.CENTER));
        prefs = Crop.prefs(c);
        prefs.registerOnSharedPreferenceChangeListener(this);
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
        LayoutParams bp = (LayoutParams) box.getLayoutParams();
        bp.width = dw; bp.height = dh;
        box.setLayoutParams(bp);
        LayoutParams lp = (LayoutParams) tv.getLayoutParams();
        lp.width = Math.round(fw * s); lp.height = Math.round(fh * s);
        lp.leftMargin = -Math.round(c[0] * fw * s); lp.topMargin = -Math.round(c[1] * fh * s);
        tv.setLayoutParams(lp);
        android.util.Log.i("szcast", "crop view " + vw + "x" + vh + " frame " + fw + "x" + fh
                + " crop " + java.util.Arrays.toString(c) + " box " + dw + "x" + dh);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
        st = s;
        if (CastService.instance != null) CastService.instance.attach(s, this);
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        if (CastService.instance != null) CastService.instance.detach(s, this);
        st = null;
        return true;
    }
    // TextureView resets the buffer to the view's own size on every resize; the capture must keep its size.
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
        if (CastService.frameW > 0) s.setDefaultBufferSize(CastService.frameW, CastService.frameH);
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {
        if (hiddenFrames > 0 && --hiddenFrames == 0) tv.setAlpha(1f);
    }
    @Override public void onFrameSize(int w, int h) {
        tv.setAlpha(0f);
        hiddenFrames = 3;
        relayout();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p, String k) { relayout(); }

    void release() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (st != null && CastService.instance != null) CastService.instance.detach(st, this);
    }
}
