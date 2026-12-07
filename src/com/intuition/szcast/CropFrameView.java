package com.intuition.szcast;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * A screenshot of the phone screen with the crop drawn on it: the kept area stays bright, the rest is dimmed.
 * When editable, the rectangle can be moved and resized with a finger, optionally locked to one shape.
 */
final class CropFrameView extends View {
    interface Listener { void onCropChanged(float[] margins); }

    private static final int MOVE = 1, L = 2, T = 4, R = 8, B = 16;

    private Bitmap bitmap;
    private final float[] margins = new float[4]; // left, top, right, bottom, as fractions of the screenshot
    private final boolean editable;
    private float lock; // width / height of the kept area in screen pixels; 0 = free
    private Listener listener;

    private final RectF img = new RectF(), kept = new RectF(), start = new RectF();
    private final Paint dim = new Paint(), border = new Paint(), handle = new Paint(), grid = new Paint(),
            label = new Paint(Paint.ANTI_ALIAS_FLAG), labelBg = new Paint(Paint.ANTI_ALIAS_FLAG),
            image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int mode;
    private float downX, downY;

    CropFrameView(Context c, boolean editable) {
        super(c);
        this.editable = editable;
        dim.setColor(0xB3000000);
        border.setStyle(Paint.Style.STROKE);
        border.setColor(0xFFFFFFFF);
        border.setStrokeWidth(Ui.dp(c, editable ? 1.5f : 2f));
        handle.setStyle(Paint.Style.STROKE);
        handle.setColor(Ui.ACCENT);
        handle.setStrokeWidth(Ui.dp(c, 4));
        handle.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(0x55FFFFFF);
        grid.setStrokeWidth(Ui.dp(c, 1));
        label.setColor(Ui.ON_ACCENT);
        label.setTextSize(Ui.dp(c, 12));
        label.setTypeface(Ui.MEDIUM);
        labelBg.setColor(Ui.ACCENT);
    }

    void setListener(Listener l) { listener = l; }

    void setBitmap(Bitmap b) {
        bitmap = b;
        requestLayout();
        invalidate();
    }

    Bitmap bitmap() { return bitmap; }

    void setMargins(float[] m) {
        System.arraycopy(m, 0, margins, 0, 4);
        invalidate();
    }

    float[] margins() { return margins.clone(); }

    /** Locks the rectangle to a shape (width / height on the phone screen), or frees it with 0. */
    void setLock(float ratio) { lock = ratio; }

    @Override protected void onMeasure(int ws, int hs) {
        if (editable || bitmap == null) { super.onMeasure(ws, hs); return; }
        int w = MeasureSpec.getSize(ws);
        setMeasuredDimension(w, Math.round((float) w * bitmap.getHeight() / bitmap.getWidth()));
    }

    private void layoutImage() {
        float pad = editable ? Ui.dp(getContext(), 20) : 0;
        float aw = getWidth() - 2 * pad, ah = getHeight() - 2 * pad;
        float s = Math.min(aw / bitmap.getWidth(), ah / bitmap.getHeight());
        float w = bitmap.getWidth() * s, h = bitmap.getHeight() * s;
        img.set((getWidth() - w) / 2f, (getHeight() - h) / 2f, (getWidth() + w) / 2f, (getHeight() + h) / 2f);
        kept.set(img.left + margins[0] * img.width(), img.top + margins[1] * img.height(),
                img.right - margins[2] * img.width(), img.bottom - margins[3] * img.height());
    }

    @Override protected void onDraw(Canvas c) {
        if (bitmap == null) return;
        layoutImage();
        c.drawBitmap(bitmap, null, img, image);
        c.drawRect(img.left, img.top, img.right, kept.top, dim);
        c.drawRect(img.left, kept.bottom, img.right, img.bottom, dim);
        c.drawRect(img.left, kept.top, kept.left, kept.bottom, dim);
        c.drawRect(kept.right, kept.top, img.right, kept.bottom, dim);
        c.drawRect(kept, border);
        if (!editable) return;
        if (mode != 0) {
            for (int i = 1; i < 3; i++) {
                float x = kept.left + kept.width() * i / 3f, y = kept.top + kept.height() * i / 3f;
                c.drawLine(x, kept.top, x, kept.bottom, grid);
                c.drawLine(kept.left, y, kept.right, y, grid);
            }
        }
        float a = Ui.dp(getContext(), 18);
        float[][] corners = {{kept.left, kept.top, 1, 1}, {kept.right, kept.top, -1, 1},
                {kept.left, kept.bottom, 1, -1}, {kept.right, kept.bottom, -1, -1}};
        for (float[] k : corners) {
            c.drawLine(k[0], k[1], k[0] + a * k[2], k[1], handle);
            c.drawLine(k[0], k[1], k[0], k[1] + a * k[3], handle);
        }
        float sx = bitmap.getWidth() / img.width(), sy = bitmap.getHeight() / img.height();
        String t = String.format(java.util.Locale.ROOT, "%.2f:1", kept.width() * sx / (kept.height() * sy));
        float p = Ui.dp(getContext(), 6), tw = label.measureText(t), th = label.getTextSize();
        float lx = kept.centerX() - tw / 2f, ly = kept.top + Ui.dp(getContext(), 10);
        c.drawRoundRect(lx - p, ly, lx + tw + p, ly + th + p * 1.4f, p * 2, p * 2, labelBg);
        c.drawText(t, lx, ly + th + p * 0.35f, label);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!editable || bitmap == null) return super.onTouchEvent(e); // a plain click opens the editor
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                layoutImage();
                mode = hit(x, y);
                if (mode == 0) return false;
                start.set(kept);
                downX = x;
                downY = y;
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                drag(x - downX, y - downY);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = 0;
                invalidate();
                if (listener != null) listener.onCropChanged(margins());
                return true;
        }
        return false;
    }

    private int hit(float x, float y) {
        float slop = Ui.dp(getContext(), 28);
        boolean nearL = Math.abs(x - kept.left) < slop, nearR = Math.abs(x - kept.right) < slop;
        boolean nearT = Math.abs(y - kept.top) < slop, nearB = Math.abs(y - kept.bottom) < slop;
        boolean inX = x > kept.left - slop && x < kept.right + slop, inY = y > kept.top - slop && y < kept.bottom + slop;
        int m = 0;
        if (inY && nearL && !nearR) m |= L;
        if (inY && nearR && !nearL) m |= R;
        if (inX && nearT && !nearB) m |= T;
        if (inX && nearB && !nearT) m |= B;
        if (inY && nearL && nearR) m |= x < kept.centerX() ? L : R; // a very narrow box
        if (inX && nearT && nearB) m |= y < kept.centerY() ? T : B;
        if (m == 0 && kept.contains(x, y)) m = MOVE;
        return m;
    }

    private void drag(float dx, float dy) {
        RectF k = new RectF(start);
        float minW = img.width() * 0.1f, minH = img.height() * 0.1f;
        if (mode == MOVE) {
            k.offset(clamp(dx, img.left - start.left, img.right - start.right),
                    clamp(dy, img.top - start.top, img.bottom - start.bottom));
        } else if (lock <= 0) {
            if ((mode & L) != 0) k.left = clamp(start.left + dx, img.left, start.right - minW);
            if ((mode & R) != 0) k.right = clamp(start.right + dx, start.left + minW, img.right);
            if ((mode & T) != 0) k.top = clamp(start.top + dy, img.top, start.bottom - minH);
            if ((mode & B) != 0) k.bottom = clamp(start.bottom + dy, start.top + minH, img.bottom);
        } else {
            k = lockedDrag(dx, dy);
        }
        kept.set(k);
        margins[0] = (kept.left - img.left) / img.width();
        margins[1] = (kept.top - img.top) / img.height();
        margins[2] = (img.right - kept.right) / img.width();
        margins[3] = (img.bottom - kept.bottom) / img.height();
        for (int i = 0; i < 4; i++) margins[i] = Math.max(0f, margins[i]);
        invalidate();
    }

    /** Resizing with the shape locked: the opposite corner or edge stays put, the other side follows. */
    private RectF lockedDrag(float dx, float dy) {
        // The view shows the screenshot without stretching, so a shape in screen pixels is the same shape here.
        float a = lock;
        float minW = Math.max(img.width() * 0.1f, img.height() * 0.1f * a);
        boolean horiz = (mode & (L | R)) != 0, vert = (mode & (T | B)) != 0;
        float w;
        if (horiz && vert) {
            float ax = (mode & L) != 0 ? start.right : start.left, ay = (mode & T) != 0 ? start.bottom : start.top;
            float px = ((mode & L) != 0 ? start.left : start.right) + dx;
            float py = ((mode & T) != 0 ? start.top : start.bottom) + dy;
            w = Math.max(Math.abs(px - ax), Math.abs(py - ay) * a);
            float maxW = Math.min((mode & L) != 0 ? ax - img.left : img.right - ax,
                    ((mode & T) != 0 ? ay - img.top : img.bottom - ay) * a);
            w = clamp(w, Math.min(minW, maxW), maxW);
            float h = w / a;
            float left = (mode & L) != 0 ? ax - w : ax, top = (mode & T) != 0 ? ay - h : ay;
            return new RectF(left, top, left + w, top + h);
        }
        if (horiz) {
            float ax = (mode & L) != 0 ? start.right : start.left;
            float px = ((mode & L) != 0 ? start.left : start.right) + dx;
            float maxW = Math.min((mode & L) != 0 ? ax - img.left : img.right - ax, img.height() * a);
            w = clamp(Math.abs(px - ax), Math.min(minW, maxW), maxW);
            float h = w / a, cy = clamp(start.centerY(), img.top + h / 2f, img.bottom - h / 2f);
            float left = (mode & L) != 0 ? ax - w : ax;
            return new RectF(left, cy - h / 2f, left + w, cy + h / 2f);
        }
        float ay = (mode & T) != 0 ? start.bottom : start.top;
        float py = ((mode & T) != 0 ? start.top : start.bottom) + dy;
        float maxH = Math.min((mode & T) != 0 ? ay - img.top : img.bottom - ay, img.width() / a);
        float h = clamp(Math.abs(py - ay), Math.min(minW / a, maxH), maxH);
        w = h * a;
        float cx = clamp(start.centerX(), img.left + w / 2f, img.right - w / 2f);
        float top = (mode & T) != 0 ? ay - h : ay;
        return new RectF(cx - w / 2f, top, cx + w / 2f, top + h);
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
