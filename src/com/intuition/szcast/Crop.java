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
        for (int i = 0; i < 4; i++) e.putFloat(o + SIDES[i], Math.max(0f, Math.min(0.45f, v[i])));
        e.apply();
    }
}
