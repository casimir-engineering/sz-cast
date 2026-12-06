package com.intuition.szcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.SurfaceTexture;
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
    private SurfaceTexture texture;
    private Surface surface;
    private int dpi;
    private int contentW, contentH;
    private DisplayManager dm;

    private final DisplayManager.DisplayListener rotationWatch = new DisplayManager.DisplayListener() {
        public void onDisplayAdded(int id) {}
        public void onDisplayRemoved(int id) {}
        public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY && contentW == 0) updateSize(); }
    };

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
        computeSize();
        if (isAuto()) handler.postDelayed(autoTick, 1000);
        getSystemService(NotificationManager.class).notify(1, buildNotification());
        return START_NOT_STICKY;
    }

    // ---- black bar detection ----

    interface FrameGrab { void onFrame(android.graphics.Bitmap frame); }

    /** Copies the latest captured frame, scaled to 480 px wide. Null when nothing is being shown. */
    private void grab(FrameGrab cb) {
        if (surface == null || frameW == 0) { cb.onFrame(null); return; }
        int w = 480, h = Math.max(1, Math.round(480f * frameH / frameW));
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(surface, b, r -> cb.onFrame(r == android.view.PixelCopy.SUCCESS ? b : null), handler);
        } catch (Exception e) {
            cb.onFrame(null);
        }
    }

    /** One-off detection: applies the crop and saves it as a card. */
    void detectNow(boolean fromNotification) {
        grab(frame -> {
            if (frame != null) saveLastFrame(frame);
            float[] c = frame == null ? null : BarDetector.detect(frame);
            if (c == null) {
                toast(frame == null ? "Nothing is showing on the projector yet"
                        : "Couldn't find the edges of the picture. Try again on a brighter scene.");
                return;
            }
            boolean landscape = frameW > frameH;
            setAuto(false);
            Crop.set(Crop.prefs(this), landscape, c);
            Cards.add(this, frame, c, landscape);
            toast(c[0] + c[1] + c[2] + c[3] == 0 ? "No black bars found. Saved as a card."
                    : "Black bars removed. Saved as a card.");
            MainActivity.refreshIfShown();
        });
    }

    /** Keeps the frame last looked at (Android/data/com.intuition.szcast/files/last-frame.png), to check what detection saw. */
    private void saveLastFrame(android.graphics.Bitmap b) {
        java.io.File dir = getExternalFilesDir(null);
        if (dir == null) return;
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(new java.io.File(dir, "last-frame.png"))) {
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
        } catch (Exception ignored) {}
    }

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

    /** Automatic mode: checks the picture every second; a new crop must be seen twice in a row before it applies. */
    private final Runnable autoTick = new Runnable() {
        @Override public void run() {
            grab(frame -> {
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
                .setContentTitle(on ? "Removing black bars automatically" : "Cropping the picture on the projector")
                .setContentText("Tap to change the crop or stop")
                .addAction(new Notification.Action.Builder(null, "Remove bars now", detect).build())
                .addAction(new Notification.Action.Builder(null, on ? "Automatic: on" : "Automatic: off", auto).build())
                .setContentIntent(open).setOngoing(true).build();
    }

    /** Capture size: phone screen in its current orientation, scaled so the long side is at most 1920. */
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

    private boolean computeSize() {
        int[] p = contentW > 0 ? new int[]{contentW, contentH} : phoneScreen(dm);
        float s = Math.min(1f, 1920f / Math.max(p[0], p[1]));
        int w = Math.round(p[0] * s) & ~1, h = Math.round(p[1] * s) & ~1;
        dpi = Math.max(120, Math.round(DisplayMetrics.DENSITY_DEVICE_STABLE * s));
        boolean changed = w != frameW || h != frameH;
        android.util.Log.i("szcast", "phone screen " + p[0] + "x" + p[1] + " -> capture " + w + "x" + h);
        frameW = w; frameH = h;
        return changed;
    }

    private void updateSize() {
        if (!computeSize()) return;
        if (texture != null) texture.setDefaultBufferSize(frameW, frameH);
        if (vd != null) vd.resize(frameW, frameH, dpi);
        for (FrameListener l : new ArrayList<>(listeners)) l.onFrameSize(frameW, frameH);
    }

    void attach(SurfaceTexture st, FrameListener l) {
        if (projection == null) return;
        if (!listeners.contains(l)) listeners.add(l);
        texture = st;
        st.setDefaultBufferSize(frameW, frameH);
        if (surface != null) surface.release();
        surface = new Surface(st);
        if (vd == null) {
            vd = projection.createVirtualDisplay("sz-cast", frameW, frameH, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, handler);
        } else {
            vd.resize(frameW, frameH, dpi);
            vd.setSurface(surface);
        }
        l.onFrameSize(frameW, frameH);
    }

    void detach(SurfaceTexture st, FrameListener l) {
        listeners.remove(l);
        if (texture == st) {
            if (vd != null) vd.setSurface(null);
            if (surface != null) surface.release();
            surface = null; texture = null;
        }
    }

    @Override public void onDestroy() {
        instance = null;
        handler.removeCallbacks(autoTick);
        if (dm != null) dm.unregisterDisplayListener(rotationWatch);
        if (vd != null) vd.release();
        if (projection != null) projection.stop();
        if (surface != null) surface.release();
        ProjectorActivity.closeAll();
        MainActivity.refreshIfShown();
        super.onDestroy();
    }
}
