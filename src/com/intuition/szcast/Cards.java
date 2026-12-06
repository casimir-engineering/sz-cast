package com.intuition.szcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Saved crops: the detected margins plus the frame they were found in. */
final class Cards {
    static final class Card {
        String id;
        float[] crop;
        boolean landscape;
        File image(Context c) { return new File(dir(c), id + ".jpg"); }
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "cards");
        d.mkdirs();
        return d;
    }

    static List<Card> load(Context c) {
        List<Card> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Crop.prefs(c).getString("cards", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Card k = new Card();
                k.id = o.getString("id");
                k.landscape = o.getBoolean("landscape");
                JSONArray v = o.getJSONArray("crop");
                k.crop = new float[4];
                for (int j = 0; j < 4; j++) k.crop[j] = (float) v.getDouble(j);
                out.add(k);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void save(Context c, List<Card> cards) {
        JSONArray a = new JSONArray();
        try {
            for (Card k : cards) {
                JSONArray v = new JSONArray();
                for (float f : k.crop) v.put((double) f);
                a.put(new JSONObject().put("id", k.id).put("landscape", k.landscape).put("crop", v));
            }
        } catch (Exception ignored) {}
        Crop.prefs(c).edit().putString("cards", a.toString()).apply();
    }

    /** Stores the frame with the kept area outlined, newest card first. */
    static void add(Context c, Bitmap frame, float[] crop, boolean landscape) {
        Bitmap img = frame.copy(Bitmap.Config.ARGB_8888, true);
        Canvas cv = new Canvas(img);
        Paint p = new Paint();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2, img.getWidth() / 160f));
        p.setColor(Color.RED);
        int w = img.getWidth(), h = img.getHeight();
        cv.drawRect(crop[0] * w, crop[1] * h, (1 - crop[2]) * w, (1 - crop[3]) * h, p);
        Card k = new Card();
        k.id = String.valueOf(System.currentTimeMillis());
        k.crop = crop;
        k.landscape = landscape;
        try (FileOutputStream os = new FileOutputStream(k.image(c))) {
            img.compress(Bitmap.CompressFormat.JPEG, 85, os);
        } catch (Exception ignored) {}
        List<Card> all = load(c);
        all.add(0, k);
        save(c, all);
    }

    static void delete(Context c, String id) {
        List<Card> all = load(c);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) { all.get(i).image(c).delete(); all.remove(i); break; }
        }
        save(c, all);
    }
}
