package com.skimmerkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Settings shared by the keyboard and the setup screen. */
final class Prefs {
    static final String FILE = "skimmer";
    /** Keyboard heights for Big / Medium / Small, in dp. */
    static final String[] SIZE_NAMES = {"Big", "Medium", "Small"};
    static final int[] SIZE_DP = {270, 235, 205};

    final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Themes were once saved by position; these are the names those positions had. */
    private static final String[] OLD_THEMES = {"Fresh", "Jet Black", "Deep Blue", "Key Lime", "Sunflower", "Hot Pink",
        "New Light", "True Black", "Material Dark", "Material Light", "Emerald", "Purple Haze", "Sun Kiss", "Liquid Sky",
        "Rainbow Mist"};

    /** Position in Themes.ALL of the chosen theme, saved by name; a theme that's gone falls back to Fresh. */
    int theme() {
        String name = sp.getString("theme_name", null);
        if (name == null) {
            int old = sp.getInt("theme", 0);
            name = old >= 0 && old < OLD_THEMES.length ? OLD_THEMES[old] : "";
        }
        return Themes.indexOf(name);
    }
    int size() { return sp.getInt("size", 1); }
    /** Index into Fonts.NAMES; 0 is the phone's own font. */
    int font() { return sp.getInt("font", 0); }
    /** Flick sensitivity: the length needed is multiplied by this. Default 1.0. */
    float swipeFactor() { return sp.getFloat("swipe_factor", 1.0f); }
    /** How long a press must be held to count as held. Default 200 ms. */
    int holdMs() { return sp.getInt("hold_ms", 200); }
    boolean autocorrect() { return sp.getBoolean("autocorrect", true); }
    boolean autocap() { return sp.getBoolean("autocap", true); }
    /** A word of one tapped letter stays that letter instead of being corrected. */
    boolean keepSingle() { return sp.getBoolean("keep_single", true); }
    /** Two-finger flicks and taps (shift, caps lock, hide the keyboard, symbols). */
    boolean twoFinger() { return sp.getBoolean("two_finger", true); }
    /** Flick down and hold hides the space bar, flick up and hold brings it back. */
    boolean holdSpace() { return sp.getBoolean("hold_space", true); }
    boolean numberRow() { return sp.getBoolean("number_row", false); }
    boolean rainbow() { return sp.getBoolean("rainbow", false); }
    boolean invisible() { return sp.getBoolean("invisible", false); }
    boolean vibrate() { return sp.getBoolean("vibrate", true); }
    boolean learn() { return sp.getBoolean("learn", true); }

    /** Words the keyboard learned from typing, with how often each was used ("word\u0002count" joined by \u0001). */
    HashMap<String, Integer> learned() {
        HashMap<String, Integer> out = new HashMap<>();
        String s = sp.getString("learned", "");
        if (s.isEmpty()) return out;
        for (String e : s.split("\u0001")) {
            int sep = e.indexOf('\u0002');
            if (sep <= 0) continue;
            try {
                out.put(e.substring(0, sep), Integer.parseInt(e.substring(sep + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    void setLearned(Map<String, Integer> counts) {
        ArrayList<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        Collections.sort(list, (a, b) -> b.getValue() - a.getValue());
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(list.size(), 3000); i++) {
            if (b.length() > 0) b.append('\u0001');
            b.append(list.get(i).getKey()).append('\u0002').append(list.get(i).getValue());
        }
        sp.edit().putString("learned", b.toString()).apply();
    }
    boolean sound() { return sp.getBoolean("sound", false); }
    int skinTone() { return sp.getInt("skin_tone", 0); }

    Set<String> userWords() { return new HashSet<>(sp.getStringSet("user_words", new HashSet<String>())); }

    void setUserWords(Set<String> words) { sp.edit().putStringSet("user_words", new HashSet<>(words)).apply(); }

    List<String> recents() {
        String s = sp.getString("recents", "");
        return s.isEmpty() ? new ArrayList<String>() : new ArrayList<>(Arrays.asList(s.split("\u0001")));
    }

    void remember(String emoji) {
        List<String> r = recents();
        r.remove(emoji);
        r.add(0, emoji);
        while (r.size() > 36) r.remove(r.size() - 1);
        StringBuilder b = new StringBuilder();
        for (String e : r) {
            if (b.length() > 0) b.append('\u0001');
            b.append(e);
        }
        sp.edit().putString("recents", b.toString()).apply();
    }
}
