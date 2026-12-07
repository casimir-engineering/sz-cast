package com.intuition.szcast;

/** Picture shapes a video can have, for cropping straight to one. */
final class Formats {
    static final class Format {
        final String name, ratioText;
        final float ratio; // width / height; 0 = the whole screen

        Format(String name, String ratioText, float ratio) {
            this.name = name;
            this.ratioText = ratioText;
            this.ratio = ratio;
        }
    }

    static final Format WHOLE = new Format("Whole screen", "No crop", 0);
    static final Format[] ALL = {
            WHOLE,
            new Format("Classic TV", "4:3", 4f / 3f),
            new Format("HD video", "16:9", 16f / 9f),
            new Format("Cinema flat", "1.85:1", 1.85f),
            new Format("Streaming series", "2:1", 2f),
            new Format("70 mm film", "2.20:1", 2.2f),
            new Format("Ultrawide", "21:9", 21f / 9f),
            new Format("Cinemascope", "2.39:1", 2.39f),
            new Format("Ultra Panavision", "2.76:1", 2.76f),
    };

    private Formats() {}

    /** Margins (left, top, right, bottom) that keep the largest centred area of this shape on a w × h screen. */
    static float[] crop(float ratio, float w, float h) {
        float[] c = new float[4];
        if (ratio <= 0) return c;
        if (w / h > ratio) c[0] = c[2] = (w - h * ratio) / 2f / w;   // keep full height, cut the sides
        else c[1] = c[3] = (h - w / ratio) / 2f / h;                // keep full width, cut top and bottom
        return c;
    }

    /** The format these margins give on a w × h screen, or null for a shape of your own. */
    static Format match(float[] c, float w, float h) {
        for (Format f : ALL) {
            float[] p = crop(f.ratio, w, h);
            boolean same = true;
            for (int i = 0; i < 4; i++) same &= Math.abs(p[i] - c[i]) < 0.004f;
            if (same) return f;
        }
        return null;
    }

    /** "2.39:1" for the area these margins keep on a w × h screen. */
    static String keptRatio(float[] c, float w, float h) {
        float kw = (1 - c[0] - c[2]) * w, kh = (1 - c[1] - c[3]) * h;
        if (kh <= 0) return "";
        return String.format(java.util.Locale.ROOT, "%.2f:1", kw / kh);
    }
}
