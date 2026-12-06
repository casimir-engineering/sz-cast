package com.intuition.szcast;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/** Runs on the projector's display and shows the cropped picture there. */
public class ProjectorActivity extends Activity {
    private static final List<ProjectorActivity> open = new ArrayList<>();
    private CropView view;

    static boolean isOpen() { return !open.isEmpty(); }

    static void closeAll() {
        for (ProjectorActivity a : new ArrayList<>(open)) a.finish();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        open.add(this);
        // Never take touch or keyboard focus from the phone: the projector only shows the picture.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        view = new CropView(this);
        setContentView(view);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override protected void onDestroy() {
        open.remove(this);
        view.release();
        MainActivity.refreshIfShown();
        super.onDestroy();
    }
}
