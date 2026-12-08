package com.skimmerkeyboard;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Every current Unicode emoji (assets/emoji.tsv, exported from the Unicode 18.0 list), in 9 groups. */
final class Emoji {
    static final String[] GROUP_NAMES = {"Smileys", "People", "Animals & nature", "Food & drink", "Travel & places",
        "Activities", "Objects", "Symbols", "Flags"};
    static final String[] GROUP_ICONS = {"😀", "👋", "🐻", "🍔", "🚗", "⚽", "💡", "💕", "🏁"};
    static final String[] TONE_HANDS = {"✋", "✋🏻", "✋🏼", "✋🏽", "✋🏾", "✋🏿"};

    static final class Item {
        final String emoji, name;
        final String[] shortcodes, tones;
        /** Words of the name, and everything else it can be found by (shortcode parts, CLDR keywords). */
        String[] nameWords = new String[0], tags = new String[0];

        Item(String emoji, String name, String[] shortcodes, String[] tones) {
            this.emoji = emoji;
            this.name = name;
            this.shortcodes = shortcodes;
            this.tones = tones;
        }

        /** tone 0 = default, 1..5 = light .. dark. */
        String withTone(int tone) {
            return tone > 0 && tone <= tones.length ? tones[tone - 1] : emoji;
        }
    }

    private static final HashSet<String> STOP = new HashSet<>(Arrays.asList(
        "face", "with", "of", "the", "and", "in", "on", "button", "sign", "mark", "symbol", "flag", "person", "man",
        "woman", "light", "dark", "medium", "skin", "tone", "black", "white", "small", "large", "big", "left",
        "right", "up", "down", "open", "closed", "squared", "circled", "double", "for", "at", "to"));

    final ArrayList<ArrayList<Item>> groups = new ArrayList<>();
    final HashMap<String, Item> byEmoji = new HashMap<>();
    private final HashMap<String, ArrayList<Item>> words = new HashMap<>();
    int total;
    volatile boolean ready;

    private final AssetManager assets;
    private final LruCache<String, Bitmap> pictures = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final java.util.concurrent.ConcurrentHashMap<String, Boolean> glyphKnown = new java.util.concurrent.ConcurrentHashMap<>();
    private final Rect src = new Rect();
    private final HashSet<String> pictureFiles = new HashSet<>();
    private final Paint probe = new Paint();

    Emoji(AssetManager assets) {
        this.assets = assets;
        for (int i = 0; i < 9; i++) groups.add(new ArrayList<Item>());
    }

    void load() throws Exception {
        String[] files = assets.list("twemoji");
        if (files != null) pictureFiles.addAll(Arrays.asList(files));
        InputStream in = assets.open("emoji.tsv");
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            String[] f = line.split("\t", -1);
            if (f.length < 5) continue;
            int g = Integer.parseInt(f[0]);
            Item it = new Item(f[1], f[2], f[3].isEmpty() ? new String[0] : f[3].split(","),
                f[4].isEmpty() ? new String[0] : f[4].split(","));
            // Emoji newer than both the phone's font and the bundled pictures stay hidden until the phone has them.
            if (!canShow(it.emoji)) continue;
            it.nameWords = splitWords(it.name);
            HashSet<String> tags = new HashSet<>();
            for (String sc : it.shortcodes) tags.addAll(Arrays.asList(splitWords(sc)));
            if (f.length > 5) tags.addAll(Arrays.asList(splitWords(f[5])));
            tags.removeAll(Arrays.asList(it.nameWords));
            it.tags = tags.toArray(new String[0]);
            groups.get(g).add(it);
            byEmoji.put(it.emoji, it);
            total++;
            ArrayList<String> ks = new ArrayList<>();
            for (String w : it.name.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) if (w.length() > 1 && !STOP.contains(w)) ks.add(w);
            for (String sc : it.shortcodes) for (String w : sc.split("_")) if (w.length() > 1) ks.add(w);
            for (String k : new HashSet<>(ks)) {
                ArrayList<Item> l = words.get(k);
                if (l == null) words.put(k, l = new ArrayList<>());
                if (l.size() < 6) l.add(it);
            }
        }
        String[][] extra = {
            {"love", "❤️", "😍", "🥰"}, {"happy", "😀", "😊", "🥳"}, {"sad", "😢", "😞", "🥺"}, {"lol", "😂", "🤣"},
            {"haha", "😂", "🤣", "😆"}, {"thanks", "🙏", "😊"}, {"yes", "👍", "✅"}, {"no", "👎", "❌"}, {"ok", "👌", "👍"},
            {"okay", "👌", "👍"}, {"party", "🥳", "🎉"}, {"birthday", "🎂", "🥳", "🎉"}, {"hi", "👋", "😊"},
            {"hello", "👋", "😊"}, {"cool", "😎", "🆒"}, {"angry", "😠", "😡"}, {"tired", "😴", "🥱"}, {"food", "🍔", "🍕", "🍝"},
        };
        for (String[] e : extra) {
            ArrayList<Item> l = new ArrayList<>();
            for (int i = 1; i < e.length; i++) {
                Item it = byEmoji.get(e[i]);
                if (it != null) l.add(it);
            }
            words.put(e[0], l);
        }
        ready = true;
    }

    List<Item> forWord(String word) {
        ArrayList<Item> out = new ArrayList<>();
        if (!ready || word == null) return out;
        String w = word.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        if (w.length() < 2) return out;
        ArrayList<Item> l = words.get(w);
        if (l == null && w.endsWith("s")) l = words.get(w.substring(0, w.length() - 1));
        if (l != null) for (int i = 0; i < l.size() && i < 3; i++) out.add(l.get(i));
        return out;
    }

    private static String[] splitWords(String s) {
        ArrayList<String> out = new ArrayList<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out.toArray(new String[0]);
    }

    /** The most used emoji worldwide, most used first (Unicode's emoji frequency list). */
    private static final List<String> POPULAR = Arrays.asList(
        "❤️", "😂", "🤣", "👍", "😭", "🙏", "😘", "🥰", "😍", "😊", "🎉", "😁", "💕", "🥺", "😅", "🔥", "☺️", "🤦",
        "♥️", "🤷", "🙄", "😆", "🤗", "😉", "🎂", "🤔", "👏", "🙂", "😳", "🥳", "😎", "👌", "💜", "😔", "💪", "✨",
        "💖", "👀", "😋", "😏", "😢", "👉", "💗", "😩", "💯", "🌹", "💞", "🎈", "💙", "😃", "😡", "💐", "😜", "🙈",
        "🤞", "😄", "🤤", "🙌", "🤪", "❣️", "😀", "💋", "💀", "👇", "💔", "😌", "💓", "🤩", "🙃", "😬", "😱", "😴",
        "🤭", "😐", "🌞", "😒", "😇", "🌸", "😈", "🎶", "✌️", "🎊", "🥵", "😞", "💚", "☀️", "🖤", "💰", "😚", "👑",
        "🎁", "💥", "🙋", "☹️", "😑", "🥴", "👈", "💩", "✅");
    private static final HashMap<String, Integer> POPULAR_BOOST = new HashMap<>();
    static {
        for (int i = 0; i < POPULAR.size(); i++) POPULAR_BOOST.put(POPULAR.get(i), 12 - i * 10 / POPULAR.size());
    }

    private String lastQuery;
    private List<Item> lastResults;

    /**
     * Every query word has to match the start of a word in the emoji's name or keywords ("ant" finds 🐜, not 🐘),
     * best matches first: whole name, then whole words in the name, then keywords, then word starts; among
     * those, the emoji you used lately, then the most popular ones.
     */
    List<Item> search(String q, List<String> recents) {
        q = q.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty() || !ready) return new ArrayList<>();
        String key = q + "\u0001" + recents;
        if (key.equals(lastQuery)) return lastResults;
        HashSet<String> used = new HashSet<>(recents);
        String[] qs = splitWords(q);
        ArrayList<Item> out = new ArrayList<>();
        HashMap<Item, Integer> scores = new HashMap<>();
        for (ArrayList<Item> g : groups) {
            for (Item it : g) {
                int score = 0;
                for (String w : qs) {
                    int best = Math.max(match(w, it.nameWords, 30, 12), match(w, it.tags, 20, 6));
                    if (best == 0) {
                        score = 0;
                        break;
                    }
                    score += best;
                }
                if (score == 0) continue;
                String name = it.name.toLowerCase(Locale.ROOT);
                if (name.equals(q)) score += 100;
                else if (name.startsWith(q + " ")) score += 15;
                boolean wasUsed = used.contains(it.emoji);
                for (String t : it.tones) wasUsed |= used.contains(t);
                if (wasUsed) score += 10;
                Integer pop = POPULAR_BOOST.get(it.emoji);
                if (pop != null) score += pop;
                // Shorter names are the plainer emoji ("cat" before "cat with wry smile").
                score -= it.nameWords.length;
                scores.put(it, score);
                out.add(it);
            }
        }
        // Stable, so equal scores keep the Unicode order.
        java.util.Collections.sort(out, (a, b) -> scores.get(b) - scores.get(a));
        lastQuery = key;
        lastResults = out;
        return out;
    }

    /** whole for an exact word (also "hearts" for "heart"), start for a word that begins with w, else 0. */
    private static int match(String w, String[] words, int whole, int start) {
        String stem = w.length() > 3 && w.endsWith("s") ? w.substring(0, w.length() - 1) : null;
        int best = 0;
        for (String x : words) {
            if (x.equals(w) || x.equals(stem)) return whole;
            if (x.startsWith(w)) best = start;
        }
        return best;
    }

    boolean canShow(String e) {
        Boolean known = glyphKnown.get(e);
        if (known == null) {
            known = probe.hasGlyph(e);
            glyphKnown.put(e, known);
        }
        return known || pictureFiles.contains(fileName(e).substring("twemoji/".length()));
    }

    private static String fileName(String e) {
        StringBuilder b = new StringBuilder("twemoji/");
        int i = 0;
        boolean first = true;
        while (i < e.length()) {
            int cp = e.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0xFE0F) continue;
            if (!first) b.append('-');
            b.append(Integer.toHexString(cp));
            first = false;
        }
        return b.append(".png").toString();
    }

    private Bitmap picture(String e) {
        Bitmap b = pictures.get(e);
        if (b != null) return b;
        try (InputStream in = assets.open(fileName(e))) {
            b = BitmapFactory.decodeStream(in);
        } catch (Exception ex) {
            return null;
        }
        if (b != null) pictures.put(e, b);
        return b;
    }

    /** Draws with the phone's own emoji font when it knows the emoji, otherwise with the bundled picture. */
    void draw(Canvas c, String e, float cx, float cy, float size, Paint paint) {
        Boolean known = glyphKnown.get(e);
        if (known == null) {
            known = paint.hasGlyph(e);
            glyphKnown.put(e, known);
        }
        if (known) {
            paint.setTextSize(size * 0.86f);
            paint.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = paint.getFontMetrics();
            c.drawText(e, cx, cy - (fm.ascent + fm.descent) / 2f, paint);
            return;
        }
        Bitmap b = picture(e);
        if (b != null) {
            src.set(0, 0, b.getWidth(), b.getHeight());
            c.drawBitmap(b, src, new RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2), null);
        }
    }
}
