package com.intuition.szcast;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Crop margins as fractions of the phone screen: left, top, right, bottom.
 * Landscape and portrait keep separate settings, so turning the phone does not mangle the crop.
 */
final class Crop {
    static final String[] SIDES = {"l", "t", "r", "b"};

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("crop", Context.MODE_PRIVATE);
    }

    static float[] get(SharedPreferences p, boolean landscape) {
        String o = landscape ? "land_" : "port_";
        float[] v = new float[4];
        for (int i = 0; i < 4; i++) v[i] = p.getFloat(o + SIDES[i], 0f);
        return v;
    }

    static void set(SharedPreferences p, boolean landscape, float[] v) {
        String o = landscape ? "land_" : "port_";
        SharedPreferences.Editor e = p.edit();
        float[] c = new float[4];
        for (int i = 0; i < 4; i++) c[i] = Math.max(0f, Math.min(0.9f, v[i]));
        // Always keep at least a tenth of the width and of the height.
        for (int i = 0; i < 2; i++) {
            float sum = c[i] + c[i + 2];
            if (sum > 0.9f) { c[i] *= 0.9f / sum; c[i + 2] *= 0.9f / sum; }
        }
        for (int i = 0; i < 4; i++) e.putFloat(o + SIDES[i], c[i]);
        e.apply();
    }
}
