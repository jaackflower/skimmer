package com.skimmerkeyboard;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * Word correction: final score = tap score x word probability x probability of the kind of mistake. The word
 * probability takes the word before into account ("of the" over "of thee"), and the tap score learns where the
 * person actually taps each key.
 */
final class Engine {
    /** Tap spread along x and y, in the engine's pixels (a Gaussian per axis). */
    static final double SIGMA_X_PX = 9.8, SIGMA_Y_PX = 13.27;
    /** The engine's own key width and row height, in its pixels: taps are scaled to this key size first. */
    static final double REF_KEY_W_PX = 32.0, REF_ROW_H_PX = 54.0;
    static final double SX = SIGMA_X_PX / REF_KEY_W_PX, SY = SIGMA_Y_PX / REF_ROW_H_PX;
    /** Chance of each kind of mistake per letter. */
    static final double LETTER_ERROR = 0.0005;
    static final int MAX_SUGGESTIONS = 5;

    static final class Tap {
        final char ch;
        final float x, y;

        Tap(char ch, float x, float y) {
            this.ch = ch;
            this.x = x;
            this.y = y;
        }
    }

    private static final String[][] CONTRACTIONS = {
        {"dont", "don't"}, {"cant", "can't"}, {"wont", "won't"}, {"im", "I'm"}, {"ive", "I've"},
        {"didnt", "didn't"}, {"doesnt", "doesn't"}, {"isnt", "isn't"}, {"arent", "aren't"},
        {"wasnt", "wasn't"}, {"werent", "weren't"}, {"couldnt", "couldn't"}, {"wouldnt", "wouldn't"},
        {"shouldnt", "shouldn't"}, {"youre", "you're"}, {"theyre", "they're"}, {"thats", "that's"},
        {"whats", "what's"}, {"theres", "there's"}, {"youve", "you've"}, {"youll", "you'll"},
        {"theyll", "they'll"}, {"weve", "we've"}, {"havent", "haven't"}, {"hasnt", "hasn't"},
        {"hadnt", "hadn't"}, {"hows", "how's"}, {"wheres", "where's"},
        {"hes", "he's"}, {"shes", "she's"}, {"whos", "who's"}, {"hed", "he'd"}, {"youd", "you'd"},
        {"theyd", "they'd"}, {"itll", "it'll"}, {"thatll", "that'll"}, {"wouldve", "would've"},
        {"couldve", "could've"}, {"shouldve", "should've"}, {"mightve", "might've"}, {"mustve", "must've"},
        {"theyve", "they've"}, {"heres", "here's"}, {"yall", "y'all"}, {"aint", "ain't"},
        {"mustnt", "mustn't"}, {"neednt", "needn't"}, {"whens", "when's"}, {"whys", "why's"},
    };
    /**
     * Contractions spelled like a real word without the apostrophe ("its" / "it's"). Both are kept and offered; the
     * number is how likely the contraction is next to the plain word (tuned for everyday typing: above 1 the
     * contraction is picked by default, below 1 it is the next suggestion, one flick down away).
     */
    private static final Object[][] TWINS = {
        {"its", "it's", 1.5}, {"lets", "let's", 3.0}, {"ill", "I'll", 4.0}, {"id", "I'd", 1.5},
        {"wed", "we'd", 1.2}, {"shed", "she'd", 1.5}, {"shell", "she'll", 1.2}, {"were", "we're", 0.2},
        {"well", "we'll", 0.15}, {"hell", "he'll", 0.5},
    };
    private static final String[] MODERN = {
        "emoji", "emojis", "selfie", "hashtag", "lol", "omg", "btw", "app", "apps", "wifi", "podcast",
        "livestream", "meme", "memes", "vibe", "vibes", "okay", "ok", "yeah", "gonna", "wanna", "thanks",
        "tbh", "idk", "brb", "haha", "hahaha", "yay", "nope", "yep", "texting", "smartphone",
    };

    private final ArrayList<char[]> keys = new ArrayList<>();
    private final ArrayList<String> display = new ArrayList<>();
    private double[] logP = new double[0];
    private final HashMap<String, Integer> index = new HashMap<>();
    /** Learning from the person's typing: how often each word was used, and the bonus it gives each entry. */
    private final HashMap<String, Integer> used = new HashMap<>();
    private final HashMap<String, Integer> byDisplay = new HashMap<>();
    private float[] learned = new float[0];
    /** Most a learned word can gain, in log probability (tuned by hand). */
    static final double LEARN_MAX = 4.0, LEARN_STEP = 1.2;
    private final HashMap<Integer, int[]> byLen = new HashMap<>();
    private double logTotal;
    volatile boolean ready;

    /** Word pairs: (first, second) dictionary positions packed in a long, sorted, with log P(second | first). */
    private long[] pairKeys = new long[0];
    private float[] pairLogP = new float[0];
    /** Every entry's plain-letters position, so "it's" shares the pairs of "its". */
    private int[] baseOf = new int[0];
    /** How much the word before counts against how common a word is on its own. */
    static final double CONTEXT = 0.5;

    /**
     * Where the person taps each key, learned from finished words: the average offset from the key's centre (key
     * widths, rows) and how many taps it's from, plus the same over all keys for letters with few taps of their own.
     */
    private final float[][] tapOffset = new float[27][3];
    /** How fast the averages follow new taps, the most they can move a key, and taps before a key trusts its own. */
    static final float TAP_RATE = 0.04f, TAP_MAX = 0.33f, TAP_OWN = 25f;

    /** The middle row's nine keys span the full ten-key width (A and L reach the edges). */
    static final float MIDDLE_KEY = 10f / 9f;

    /** Key centres in key units for a..z: x in key widths, y in rows (QWERTY with the usual offsets). */
    private static final float[][] CENTERS = new float[26][];

    static {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        float[] off = {0f, 0f, 1.5f};
        float[] size = {1f, MIDDLE_KEY, 1f};
        for (int r = 0; r < 3; r++) {
            for (int i = 0; i < rows[r].length(); i++) {
                CENTERS[rows[r].charAt(i) - 'a'] = new float[]{off[r] + (i + 0.5f) * size[r], r + 0.5f};
            }
        }
    }

    /** Key centre in key units: x in key widths, y in rows. */
    static float[] center(char c) {
        c = Character.toLowerCase(c);
        return c >= 'a' && c <= 'z' ? CENTERS[c - 'a'] : null;
    }

    synchronized void load(InputStream in, Iterable<String> userWords) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        ArrayList<Double> counts = new ArrayList<>();
        double total = 0;
        String line;
        while ((line = r.readLine()) != null) {
            int sp = line.indexOf(' ');
            if (sp <= 0) continue;
            String w = line.substring(0, sp);
            if (!w.matches("[a-z]+")) continue;
            double c;
            try {
                c = Double.parseDouble(line.substring(sp + 1).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            total += c;
            keys.add(w.toCharArray());
            display.add(w.equals("i") ? "I" : w);
            counts.add(c);
            index.put(w, keys.size() - 1);
        }
        logTotal = Math.log(total);
        logP = new double[counts.size()];
        for (int i = 0; i < logP.length; i++) logP[i] = Math.log(counts.get(i)) - logTotal;
        for (String[] c : CONTRACTIONS) put(c[0], c[1], Math.log(5e6) - logTotal);
        for (Object[] t : TWINS) {
            String key = (String) t[0];
            Integer i = index.get(key);
            double plain = i != null ? logP[i] : Math.log(5e6) - logTotal;
            // A second entry with the same letters; the index keeps pointing at the plain word.
            keys.add(key.toCharArray());
            display.add((String) t[1]);
            logP = Arrays.copyOf(logP, keys.size());
            logP[keys.size() - 1] = plain + Math.log((Double) t[2]);
            if (i == null) index.put(key, keys.size() - 1);
        }
        for (String w : MODERN) if (!index.containsKey(w)) put(w, w, Math.log(1e6) - logTotal);
        if (userWords != null) for (String w : userWords) addUserWord(w);
        rebuildLengths();
        for (int i = 0; i < display.size(); i++) byDisplay.put(display.get(i).toLowerCase(), i);
        learned = new float[keys.size()];
        ready = true;
    }

    /** Loads word pairs ("first second count" lines, gzipped); words not in the dictionary are skipped. */
    void loadPairs(InputStream in) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8));
        long[] ks = new long[250000];
        double[] cs = new double[250000];
        int n = 0;
        // A copy of the index, so typing isn't held up while the file is read.
        HashMap<String, Integer> idx;
        synchronized (this) {
            idx = new HashMap<>(index);
        }
        String line;
        while ((line = r.readLine()) != null) {
            int a = line.indexOf(' '), b = line.indexOf(' ', a + 1);
            if (a <= 0 || b <= a) continue;
            Integer i1 = idx.get(line.substring(0, a)), i2 = idx.get(line.substring(a + 1, b));
            if (i1 == null || i2 == null) continue;
            if (n == ks.length) {
                ks = Arrays.copyOf(ks, n * 2);
                cs = Arrays.copyOf(cs, n * 2);
            }
            ks[n] = (long) i1 << 32 | i2;
            cs[n++] = Double.parseDouble(line.substring(b + 1).trim());
        }
        // Sort by pair, then turn counts into P(second | first) over all pairs starting with the same word.
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final long[] fk = ks;
        Arrays.sort(order, (x, y) -> Long.compare(fk[x], fk[y]));
        long[] sk = new long[n];
        float[] sp = new float[n];
        for (int i = 0; i < n; ) {
            int first = (int) (ks[order[i]] >>> 32), j = i;
            double total = 0;
            while (j < n && (int) (ks[order[j]] >>> 32) == first) total += cs[order[j++]];
            for (int k = i; k < j; k++) {
                sk[k] = ks[order[k]];
                sp[k] = (float) Math.log(cs[order[k]] / total);
            }
            i = j;
        }
        synchronized (this) {
            pairKeys = sk;
            pairLogP = sp;
        }
    }

    private void rebuildBase() {
        baseOf = new int[keys.size()];
        for (int i = 0; i < baseOf.length; i++) {
            Integer b = index.get(new String(keys.get(i)));
            baseOf[i] = b != null ? b : i;
        }
    }

    /** log P(word | prev) for each word that follows prev in the pair list, by plain-letters position. */
    private HashMap<Integer, Double> followers(String prev) {
        HashMap<Integer, Double> out = new HashMap<>();
        if (prev == null || pairKeys.length == 0) return out;
        Integer p = index.get(prev.toLowerCase().replace("'", ""));
        if (p == null) return out;
        long lo = (long) p << 32;
        int at = Arrays.binarySearch(pairKeys, lo);
        if (at < 0) at = -at - 1;
        for (int i = at; i < pairKeys.length && (int) (pairKeys[i] >>> 32) == p; i++) {
            out.put((int) pairKeys[i], (double) pairLogP[i]);
        }
        return out;
    }

    private void put(String key, String disp, double lp) {
        Integer i = index.get(key);
        if (i != null) {
            if (disp.indexOf('\'') >= 0) display.set(i, disp);
            logP[i] = Math.max(logP[i], lp);
            return;
        }
        keys.add(key.toCharArray());
        display.add(disp);
        logP = Arrays.copyOf(logP, keys.size());
        logP[keys.size() - 1] = lp;
        index.put(key, keys.size() - 1);
    }

    private void rebuildLengths() {
        HashMap<Integer, ArrayList<Integer>> tmp = new HashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            ArrayList<Integer> l = tmp.get(keys.get(i).length);
            if (l == null) tmp.put(keys.get(i).length, l = new ArrayList<>());
            l.add(i);
        }
        byLen.clear();
        for (Integer k : tmp.keySet()) {
            ArrayList<Integer> l = tmp.get(k);
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = l.get(i);
            byLen.put(k, a);
        }
    }

    synchronized void addUserWord(String word) {
        String k = word.toLowerCase();
        if (!k.matches("[a-z]+")) return;
        boolean isNew = !index.containsKey(k);
        put(k, word, Math.log(3e6) - logTotal);
        Integer at = index.get(k);
        if (at != null && !byDisplay.containsKey(k)) byDisplay.put(k, at);
        Integer n = used.get(k);
        if (n != null) applyLearned(k, n);
        if (isNew && ready) {
            rebuildLengths();
            rebuildBase();
        }
    }

    /** Counts one use of a word; words used often are preferred in corrections. Returns how often it was used. */
    synchronized int learn(String word) {
        String k = word.toLowerCase();
        Integer n = used.get(k);
        int count = n == null ? 1 : n + 1;
        used.put(k, count);
        applyLearned(k, count);
        return count;
    }

    /** Takes back one use of a word (it was a correction the person then changed). */
    synchronized void unlearn(String word) {
        String k = word.toLowerCase();
        Integer n = used.get(k);
        if (n == null) return;
        if (n <= 1) used.remove(k);
        else used.put(k, n - 1);
        applyLearned(k, n - 1);
    }

    private void applyLearned(String k, int count) {
        Integer i = byDisplay.get(k);
        if (i == null) return;
        if (learned.length < keys.size()) learned = Arrays.copyOf(learned, keys.size());
        learned[i] = (float) Math.min(LEARN_MAX, LEARN_STEP * Math.log(1 + count));
    }

    synchronized void setLearned(java.util.Map<String, Integer> counts) {
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            used.put(e.getKey(), e.getValue());
            applyLearned(e.getKey(), e.getValue());
        }
    }

    synchronized HashMap<String, Integer> learnedCounts() {
        return new HashMap<>(used);
    }

    synchronized void forgetLearned() {
        used.clear();
        Arrays.fill(learned, 0);
        for (float[] o : tapOffset) Arrays.fill(o, 0);
    }

    synchronized void removeUserWord(String word) {
        Integer i = index.get(word.toLowerCase());
        if (i != null) logP[i] = -1000;
    }

    synchronized boolean contains(String word) {
        Integer i = index.get(word.toLowerCase());
        return i != null && logP[i] > -500;
    }

    private double cost(Tap t, char c) {
        float[] k = center(c);
        if (k == null) return -40;
        float[] o = offset(Character.toLowerCase(c) - 'a');
        double dx = t.x - k[0] - o[0], dy = t.y - k[1] - o[1];
        return -(dx * dx / (2 * SX * SX) + dy * dy / (2 * SY * SY));
    }

    /** Where the person taps key c (0..25) relative to its centre: its own average, mixed with the overall one. */
    private float[] offset(int c) {
        float[] own = tapOffset[c], all = tapOffset[26];
        float w = Math.min(1f, own[2] / TAP_OWN);
        return new float[]{w * own[0] + (1 - w) * all[0], w * own[1] + (1 - w) * all[1]};
    }

    /** Learns from a finished word: each tap against the centre of the letter it was meant for. */
    synchronized void learnTaps(List<Tap> taps, String word) {
        // "don't" was tapped as d-o-n-t.
        String w = word.toLowerCase().replace("'", "");
        if (w.length() != taps.size() || !w.matches("[a-z]+")) return;
        for (int i = 0; i < taps.size(); i++) {
            Tap t = taps.get(i);
            int c = w.charAt(i) - 'a';
            float[] k = CENTERS[c];
            float dx = t.x - k[0], dy = t.y - k[1];
            // A tap nearer another key than this one is a slip, not a habit.
            if (Math.abs(dx) > 0.75f || Math.abs(dy) > 0.75f) continue;
            for (float[] o : new float[][]{tapOffset[c], tapOffset[26]}) {
                o[0] = clamp(o[0] + TAP_RATE * (dx - o[0]));
                o[1] = clamp(o[1] + TAP_RATE * (dy - o[1]));
                o[2] = Math.min(o[2] + 1, 10000);
            }
        }
    }

    private static float clamp(float v) {
        return Math.max(-TAP_MAX, Math.min(TAP_MAX, v));
    }

    /** The learned tap offsets as text ("dx,dy,n" per key a..z, then over all keys, joined by ';'). */
    synchronized String tapOffsets() {
        StringBuilder b = new StringBuilder();
        for (float[] o : tapOffset) {
            if (b.length() > 0) b.append(';');
            b.append(o[0]).append(',').append(o[1]).append(',').append((int) o[2]);
        }
        return b.toString();
    }

    synchronized void setTapOffsets(String s) {
        String[] parts = s == null ? new String[0] : s.split(";");
        for (int i = 0; i < tapOffset.length && i < parts.length; i++) {
            String[] f = parts[i].split(",");
            try {
                tapOffset[i][0] = clamp(Float.parseFloat(f[0]));
                tapOffset[i][1] = clamp(Float.parseFloat(f[1]));
                tapOffset[i][2] = Float.parseFloat(f[2]);
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** Ranked corrections (the typed letters themselves are not added); prev is the word before, or null. */
    synchronized List<String> suggest(List<Tap> taps, String prev) {
        ArrayList<String> out = new ArrayList<>();
        int n = taps.size();
        if (!ready || n == 0) return out;
        if (baseOf.length != keys.size()) rebuildBase();
        HashMap<Integer, Double> next = followers(prev);
        // Words that never follow prev keep their own chance, scaled down; the others mix in P(word | prev).
        double lAlone = next.isEmpty() ? 0 : Math.log(1 - CONTEXT);
        for (Tap t : taps) if (center(t.ch) == null) return out;
        // Every tap's score against every letter, worked out once, so each word is only table look-ups.
        double[][] table = new double[n][26];
        for (int i = 0; i < n; i++) for (int c = 0; c < 26; c++) table[i][c] = cost(taps.get(i), (char) ('a' + c));
        final int CAP = 64;
        double[] bestS = new double[CAP];
        int[] bestI = new int[CAP];
        int count = 0, minAt = 0;
        double floor = -80;
        for (int len = Math.max(1, n - 1); len <= n + 1; len++) {
            int[] list = byLen.get(len);
            if (list == null) continue;
            if (len != n && n < 3) continue;
            double pType = len == n ? 1 - 3 * LETTER_ERROR * len : LETTER_ERROR * len;
            double lType = Math.log(pType), lTypo = Math.log(LETTER_ERROR * len);
            double lBest = Math.max(lType, len == n && n >= 3 ? lTypo : lType);
            for (int wi : list) {
                // Tap scores are never above zero, so a word this unlikely cannot make the list.
                double bonus = wi < learned.length ? learned[wi] : 0;
                double lw = logP[wi] + lAlone;
                Double pair = next.isEmpty() ? null : next.get(baseOf[wi]);
                if (pair != null) lw = Math.log(CONTEXT * Math.exp(pair) + (1 - CONTEXT) * Math.exp(logP[wi]));
                if (lw + bonus + lBest < floor) continue;
                char[] w = keys.get(wi);
                double s;
                if (len == n) {
                    s = 0;
                    for (int i = 0; i < n; i++) s += table[i][w[i] - 'a'];
                    s += lType;
                    if (n >= 3) {
                        // Two neighbouring letters typed the other way round.
                        for (int i = 0; i + 1 < n; i++) {
                            if (w[i] == w[i + 1]) continue;
                            double t = 0;
                            for (int j = 0; j < n; j++) {
                                int k = j == i ? i + 1 : j == i + 1 ? i : j;
                                t += table[k][w[j] - 'a'];
                            }
                            s = Math.max(s, t + lTypo);
                        }
                    }
                } else if (len == n + 1) {
                    // A letter with no tap.
                    s = Double.NEGATIVE_INFINITY;
                    for (int skip = 0; skip <= n; skip++) {
                        double t = 0;
                        for (int j = 0, k = 0; j < len; j++) {
                            if (j == skip) continue;
                            t += table[k++][w[j] - 'a'];
                        }
                        s = Math.max(s, t);
                    }
                    s += lType;
                } else {
                    // One tap too many.
                    s = Double.NEGATIVE_INFINITY;
                    for (int skip = 0; skip < n; skip++) {
                        double t = 0;
                        for (int k = 0, j = 0; k < n; k++) {
                            if (k == skip) continue;
                            t += table[k][w[j++] - 'a'];
                        }
                        s = Math.max(s, t);
                    }
                    s += lType;
                }
                s += lw + bonus;
                if (s < floor) continue;
                if (count < CAP) {
                    bestS[count] = s;
                    bestI[count++] = wi;
                } else {
                    bestS[minAt] = s;
                    bestI[minAt] = wi;
                }
                if (count == CAP) {
                    minAt = 0;
                    for (int i = 1; i < CAP; i++) if (bestS[i] < bestS[minAt]) minAt = i;
                    floor = Math.max(-80, bestS[minAt]);
                }
            }
        }
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        final double[] bs = bestS;
        Arrays.sort(order, (a, b) -> Double.compare(bs[b], bs[a]));
        for (Integer o : order) {
            String d = display.get(bestI[o]);
            if (!out.contains(d)) out.add(d);
            if (out.size() >= MAX_SUGGESTIONS) break;
        }
        return out;
    }

    /** Keep the case that was typed. */
    static String matchCase(String word, List<Tap> taps) {
        if (taps.isEmpty()) return word;
        boolean allCaps = taps.size() > 1;
        for (Tap t : taps) if (!Character.isUpperCase(t.ch)) allCaps = false;
        if (allCaps) return word.toUpperCase();
        if (Character.isUpperCase(taps.get(0).ch) && word.length() > 0) {
            return Character.toUpperCase(word.charAt(0)) + word.substring(1);
        }
        return word;
    }
}
