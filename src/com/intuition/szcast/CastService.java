package com.intuition.szcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;

import java.util.ArrayList;
import java.util.List;

/** Holds the screen capture and feeds it to whatever view is showing on the projector. */
public class CastService extends Service {
    static CastService instance;
    static int frameW, frameH;

    interface FrameListener { void onFrameSize(int w, int h); }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<FrameListener> listeners = new ArrayList<>();
    private MediaProjection projection;
    private VirtualDisplay vd;
    private Surface surface; // the projector view's surface while it shows the capture; the view owns it
    private int dpi;
    private int contentW, contentH;
    private DisplayManager dm;

    private final DisplayManager.DisplayListener rotationWatch = new DisplayManager.DisplayListener() {
        public void onDisplayAdded(int id) {}
        public void onDisplayRemoved(int id) {}
        public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY && contentW == 0) updateSize(); }
    };

    /** Long side of the capture in pixels, 0 for the phone's full resolution. Set from the app's settings. */
    static final String CAPTURE_LONG_SIDE = "capture_long_side";

    // Kept in a field: SharedPreferences only holds its listeners weakly.
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener captureWatch =
            (p, k) -> { if (CAPTURE_LONG_SIDE.equals(k)) updateSize(); };

    @Override public IBinder onBind(Intent i) { return null; }

    static final String ACTION_DETECT = "detect", ACTION_AUTO = "auto";

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (intent != null && projection != null) {
            if (ACTION_DETECT.equals(intent.getAction())) detectNow(true);
            if (ACTION_AUTO.equals(intent.getAction())) setAuto(!isAuto());
            return START_NOT_STICKY;
        }
        if (intent == null || projection != null) return START_NOT_STICKY;
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        projection = mpm.getMediaProjection(intent.getIntExtra("code", 0), intent.getParcelableExtra("data"));
        if (projection == null) { stopSelf(); return START_NOT_STICKY; }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { handler.post(CastService.this::stopSelf); }
            // Android reports the real size of the captured phone screen here, including after rotation.
            @Override public void onCapturedContentResize(int w, int h) { contentW = w; contentH = h; updateSize(); }
        }, handler);
        instance = this;
        dm = getSystemService(DisplayManager.class);
        dm.registerDisplayListener(rotationWatch, handler);
        Crop.prefs(this).registerOnSharedPreferenceChangeListener(captureWatch);
        computeSize();
        useReader();
        if (isAuto()) handler.postDelayed(autoTick, 1000);
        handler.postDelayed(snapTick, 1000);
        getSystemService(NotificationManager.class).notify(1, buildNotification());
        return START_NOT_STICKY;
    }

    // ---- black bar detection ----

    interface FrameGrab { void onFrame(android.graphics.Bitmap frame); }

    /** Copies the latest captured frame, scaled to the given width. Null when nothing is being shown. */
    private void grab(int width, FrameGrab cb) {
        if (frameW == 0) { cb.onFrame(null); return; }
        int w = width, h = Math.max(1, Math.round((float) width * frameH / frameW));
        if (surface == null) { cb.onFrame(fromReader(w, h)); return; }
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(surface, b, r -> cb.onFrame(r == android.view.PixelCopy.SUCCESS ? b : null), handler);
        } catch (Exception e) {
            cb.onFrame(null);
        }
    }

    /** One-off detection: applies the crop and saves it as a card. */
    void detectNow(boolean fromNotification) {
        grab(SNAP_WIDTH, big -> {
            if (big != null) saveSnapshot(this, big);
            android.graphics.Bitmap frame = big == null ? null
                    : android.graphics.Bitmap.createScaledBitmap(big, 480, Math.max(1, 480 * big.getHeight() / big.getWidth()), true);
            float[] c = frame == null ? null : BarDetector.detect(frame);
            if (c == null) {
                toast(frame == null ? "No picture of your screen yet. Try again in a moment."
                        : "Couldn't find the edges of the picture. Try again on a brighter scene.");
                return;
            }
            boolean landscape = frameW > frameH;
            setAuto(false);
            Crop.set(Crop.prefs(this), landscape, c);
            Cards.add(this, big, c, landscape);
            toast(c[0] + c[1] + c[2] + c[3] == 0 ? "No black bars found. Saved as a card."
                    : "Black bars removed. Saved as a card.");
            MainActivity.refreshIfShown();
        });
    }

    // ---- the screenshot the crop editor works on ----

    static final int SNAP_WIDTH = 960;
    /** How many of SZ Cast's own screens are showing; while any is, the phone shows SZ Cast, not the video. */
    private static int appVisible;
    private static final class Snap {
        final long at; final android.graphics.Bitmap bitmap;
        Snap(long at, android.graphics.Bitmap bitmap) { this.at = at; this.bitmap = bitmap; }
    }
    private final java.util.ArrayDeque<Snap> snaps = new java.util.ArrayDeque<>();
    private long snapsFrom;

    static java.io.File snapshotFile(android.content.Context c) { return new java.io.File(c.getFilesDir(), "last-frame.jpg"); }

    static void saveSnapshot(android.content.Context c, android.graphics.Bitmap b) {
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(snapshotFile(c))) {
            b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, os);
        } catch (Exception ignored) {}
    }

    /** One of SZ Cast's screens came to the front: keep what was on screen just before as the screenshot. */
    static void appShown() {
        if (++appVisible == 1 && instance != null) instance.keepSnapshot();
    }

    static void appHidden() {
        if (--appVisible == 0 && instance != null) instance.snapsFrom = android.os.SystemClock.uptimeMillis() + 1500;
    }

    /**
     * Picks the newest picture taken at least 2.5 s before SZ Cast came to the front, so the notification shade
     * or the app switcher the user went through to get here is not in it.
     */
    private void keepSnapshot() {
        long now = android.os.SystemClock.uptimeMillis();
        Snap pick = null;
        for (Snap s : snaps) if (now - s.at >= 2500) pick = s;
        if (pick == null) pick = snaps.peekFirst();
        snaps.clear();
        if (pick != null) saveSnapshot(this, pick.bitmap);
    }

    /** A picture with nothing in it, as a screen that hasn't drawn yet gives: not worth keeping. */
    private static boolean blank(android.graphics.Bitmap b) {
        for (int y = 1; y < 8; y++)
            for (int x = 1; x < 8; x++) {
                int p = b.getPixel(b.getWidth() * x / 8, b.getHeight() * y / 8);
                if (((p >> 16) & 0xff) > 8 || ((p >> 8) & 0xff) > 8 || (p & 0xff) > 8) return false;
            }
        return true;
    }

    /** While the video is showing, keeps the last few seconds of pictures, one per second. */
    private final Runnable snapTick = new Runnable() {
        @Override public void run() {
            if (instance != CastService.this) return;
            handler.postDelayed(this, 1000);
            if (appVisible > 0 || android.os.SystemClock.uptimeMillis() < snapsFrom) return;
            grab(SNAP_WIDTH, b -> {
                if (b == null || appVisible > 0 || blank(b)) return;
                snaps.addLast(new Snap(android.os.SystemClock.uptimeMillis(), b));
                while (snaps.size() > 4) snaps.removeFirst();
            });
        }
    };

    boolean isAuto() { return Crop.prefs(this).getBoolean("auto", false); }

    void setAuto(boolean on) {
        Crop.prefs(this).edit().putBoolean("auto", on).apply();
        handler.removeCallbacks(autoTick);
        lastSeen = null;
        if (on) handler.post(autoTick);
        getSystemService(NotificationManager.class).notify(1, buildNotification());
        MainActivity.refreshIfShown();
    }

    private float[] lastSeen;

    /** Live auto-crop: checks the picture every second; a new crop must be seen twice in a row before it applies. */
    private final Runnable autoTick = new Runnable() {
        @Override public void run() {
            grab(480, frame -> {
                float[] c = frame == null ? null : BarDetector.detect(frame);
                if (c != null && BarDetector.close(c, lastSeen)) {
                    boolean landscape = frameW > frameH;
                    if (!BarDetector.close(c, Crop.get(Crop.prefs(CastService.this), landscape))) Crop.set(Crop.prefs(CastService.this), landscape, c);
                }
                if (c != null) lastSeen = c;
                if (isAuto() && instance == CastService.this) handler.postDelayed(autoTick, 1000);
            });
        }
    };

    private void toast(String t) { android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show(); }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("cast", "Casting", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent detect = PendingIntent.getService(this, 1,
                new Intent(this, CastService.class).setAction(ACTION_DETECT), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent auto = PendingIntent.getService(this, 2,
                new Intent(this, CastService.class).setAction(ACTION_AUTO), PendingIntent.FLAG_IMMUTABLE);
        boolean on = projection != null && isAuto();
        return new Notification.Builder(this, "cast")
                .setSmallIcon(android.R.drawable.ic_menu_slideshow)
                .setContentTitle(on ? "Live auto-crop is on" : "Cropping the picture on the wireless display")
                .setContentText("Tap to change the crop or stop")
                .addAction(new Notification.Action.Builder(null, "Auto-detect once", detect).build())
                .addAction(new Notification.Action.Builder(null, on ? "Live auto-crop: on" : "Live auto-crop: off", auto).build())
                .setContentIntent(open).setOngoing(true).build();
    }

    /**
     * Phone screen size in its current orientation. Read from the panel's physical mode and rotation:
     * getRealMetrics() reports the projector's size once our projector view runs in this process.
     */
    static int[] phoneScreen(DisplayManager dm) {
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        Display.Mode mode = d.getMode();
        int a = mode.getPhysicalWidth(), b = mode.getPhysicalHeight();
        int r = d.getRotation();
        boolean swap = r == Surface.ROTATION_90 || r == Surface.ROTATION_270;
        return swap ? new int[]{b, a} : new int[]{a, b};
    }

    static int captureLongSide(android.content.Context c) {
        try { return Crop.prefs(c).getInt(CAPTURE_LONG_SIDE, 0); } catch (ClassCastException e) { return 0; }
    }

    /** Capture size: phone screen in its current orientation, scaled down to the chosen long side if any. */
    private boolean computeSize() {
        int[] p = contentW > 0 ? new int[]{contentW, contentH} : phoneScreen(dm);
        int cap = captureLongSide(this);
        float s = cap <= 0 ? 1f : Math.min(1f, (float) cap / Math.max(p[0], p[1]));
        int w = Math.round(p[0] * s) & ~1, h = Math.round(p[1] * s) & ~1;
        dpi = Math.max(120, Math.round(DisplayMetrics.DENSITY_DEVICE_STABLE * s));
        boolean changed = w != frameW || h != frameH;
        android.util.Log.i("szcast", "phone screen " + p[0] + "x" + p[1] + " -> capture " + w + "x" + h);
        frameW = w; frameH = h;
        return changed;
    }

    private void updateSize() {
        if (!computeSize()) return;
        // The projector view's surface was made for the old size. Stop feeding it before the capture changes size,
        // so it never gets a picture of the new shape; the view then brings a new surface made for the new size.
        if (surface != null && vd != null) vd.setSurface(null);
        surface = null;
        useReader();
        for (FrameListener l : new ArrayList<>(listeners)) l.onFrameSize(frameW, frameH);
    }

    // ---- capture while nothing shows it on a big screen, so pictures and bar detection still work ----

    private android.media.ImageReader reader;
    private android.media.Image held; // the newest picture the reader got

    private void useReader() {
        if (projection == null || frameW == 0) return;
        if (reader == null || reader.getWidth() != frameW || reader.getHeight() != frameH) {
            if (held != null) { held.close(); held = null; }
            if (reader != null) reader.close();
            reader = android.media.ImageReader.newInstance(frameW, frameH, android.graphics.PixelFormat.RGBA_8888, 3);
            reader.setOnImageAvailableListener(r -> {
                android.media.Image i;
                try { i = r.acquireLatestImage(); } catch (IllegalStateException e) { return; }
                if (i == null) return;
                if (held != null) held.close();
                held = i;
            }, handler);
        }
        if (vd == null) {
            vd = projection.createVirtualDisplay("sz-cast", frameW, frameH, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
        } else {
            vd.resize(frameW, frameH, dpi);
            vd.setSurface(reader.getSurface());
        }
    }

    private android.graphics.Bitmap fromReader(int w, int h) {
        if (held == null) return null;
        try {
            android.media.Image.Plane p = held.getPlanes()[0];
            java.nio.ByteBuffer buf = p.getBuffer();
            int ps = p.getPixelStride(), rs = p.getRowStride(), iw = held.getWidth();
            int rows = Math.min(held.getHeight(), buf.capacity() / rs);
            android.graphics.Bitmap full = android.graphics.Bitmap.createBitmap(rs / ps, rows,
                    android.graphics.Bitmap.Config.ARGB_8888);
            buf.rewind();
            full.copyPixelsFromBuffer(buf);
            // The screen is opaque; some phones leave the alpha byte at 0, which would save as black.
            full.setHasAlpha(false);
            android.graphics.Bitmap img = android.graphics.Bitmap.createBitmap(full, 0, 0, Math.min(iw, rs / ps), rows);
            return android.graphics.Bitmap.createScaledBitmap(img, w, h, true);
        } catch (Exception e) {
            android.util.Log.w("szcast", "could not read the screen picture", e);
            return null;
        }
    }

    /** Shows the capture in this surface, which must have been made for frameW x frameH. */
    void attach(Surface s, FrameListener l) {
        if (projection == null || s == null) return;
        if (!listeners.contains(l)) listeners.add(l);
        surface = s;
        if (vd == null) {
            vd = projection.createVirtualDisplay("sz-cast", frameW, frameH, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, handler);
        } else {
            vd.resize(frameW, frameH, dpi);
            vd.setSurface(s);
        }
    }

    /** The surface is going away; does nothing if the capture is not drawing into it. */
    void detach(Surface s) {
        if (s == null || surface != s) return;
        surface = null;
        useReader();
    }

    void removeListener(FrameListener l) { listeners.remove(l); }

    @Override public void onDestroy() {
        instance = null;
        handler.removeCallbacks(autoTick);
        handler.removeCallbacks(snapTick);
        if (dm != null) dm.unregisterDisplayListener(rotationWatch);
        Crop.prefs(this).unregisterOnSharedPreferenceChangeListener(captureWatch);
        if (vd != null) vd.release();
        if (held != null) held.close();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        surface = null;
        ProjectorActivity.closeAll();
        MainActivity.refreshIfShown();
        super.onDestroy();
    }
}
