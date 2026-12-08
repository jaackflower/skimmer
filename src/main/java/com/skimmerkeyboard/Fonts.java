package com.skimmerkeyboard;

import android.content.Context;
import android.graphics.Typeface;

/** Keyboard fonts: the phone's own, or one bundled in assets/fonts (SIL Open Font License, see OFL.txt there). */
final class Fonts {
    static final String[] NAMES = {"Phone", "Inter", "Nunito", "Work Sans", "Literata", "EB Garamond", "Fraunces"};
    private static final String[] FILES = {null, "Inter", "Nunito", "WorkSans", "Literata", "EBGaramond", "Fraunces"};
    /** Fonts from here on are serif. */
    static final int FIRST_SERIF = 4;
    /** Text drawn a little larger where a font's small letters are short. */
    private static final float[] SCALE = {1f, 1f, 1f, 1f, 1f, 1.12f, 1f};

    private static final Typeface[][] cache = new Typeface[NAMES.length][2];

    static Typeface get(Context c, int font, boolean bold) {
        if (font <= 0 || font >= NAMES.length) return bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        int w = bold ? 1 : 0;
        if (cache[font][w] == null) {
            try {
                cache[font][w] = Typeface.createFromAsset(c.getAssets(), "fonts/" + FILES[font] + (bold ? "-Bold" : "-Regular") + ".ttf");
            } catch (RuntimeException e) {
                cache[font][w] = bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
            }
        }
        return cache[font][w];
    }

    static float scale(int font) {
        return font > 0 && font < SCALE.length ? SCALE[font] : 1f;
    }
}
