package com.skimmerkeyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/** The keyboard: letters, symbols and the emoji panel, drawn and handled in one view. */
final class KeyboardView extends View {
    interface Host {
        Composer composer();
        Emoji emoji();
        Prefs prefs();
        void enter();
        void hideKeyboard();
        void openSettings();
        void feedback(View v);
    }

    /** A flick up needs height/5, the other directions height/10 (times the swipe factor). */
    static final float FLICK_UP_DIVISOR = 5f, FLICK_OTHER_DIVISOR = 10f;
    /** Two taps on shift within this turn on caps lock. */
    static final long DOUBLE_TAP_MS = 200;
    /** Repeat rates while holding (tuned by hand). */
    static final long WORD_REPEAT_MS = 350, CHAR_REPEAT_MS = 70;
    static final long EMOJI_LONG_PRESS_MS = 400;
    /**
     * Fast typing with two thumbs: a finger that lands while another is still down is a new key press, unless both land
     * within PAIR_MS (a possible two-finger gesture). A two-finger tap needs both down within TWO_TAP_DOWN_MS and
     * up within TWO_TAP_UP_MS of each other; fingers lifted further apart than PAIR_UP_MS count one by one (tuned by hand).
     */
    static final long PAIR_MS = 70, TWO_TAP_DOWN_MS = 40, TWO_TAP_UP_MS = 60, PAIR_UP_MS = 150;
    /** Holding a letter types the number or symbol in its corner (tuned by hand, longer than a fast tap). */
    static final long ALT_HOLD_MS = 350;
    /** The corner characters: the top row holds the numbers, the others the first symbols page. */
    static final String ALT_FROM = "qwertyuiopasdfghjklzxcvbnm", ALT_TO = "1234567890@#$%&-+()*\"':;!?";

    static char alt(char letter) {
        int i = ALT_FROM.indexOf(Character.toLowerCase(letter));
        return i < 0 ? 0 : ALT_TO.charAt(i);
    }

    /** Right after a key press, a tap just inside the bottom of the suggestion bar still counts as the top row. */
    static final long RAPID_MS = 500;
    /** Middle-row key width, in top-row key widths: nine keys across the whole row. */
    static final float MIDDLE_KEY = Engine.MIDDLE_KEY;

    enum Mode { LETTERS, SYMBOLS0, SYMBOLS1, EMOJI, EMOJI_SEARCH }

    enum Kind { LETTER, CHAR, SHIFT, BACKSPACE, TO_SYMBOLS, TO_LETTERS, SYM_PAGE, EMOJI, SPACE, PERIOD, ENTER }

    static final class Key {
        final Kind kind;
        final char ch;
        final RectF r;

        Key(Kind kind, char ch, RectF r) {
            this.kind = kind;
            this.ch = ch;
            this.r = r;
        }
    }

    private enum Dir { LEFT, RIGHT, UP, DOWN }

    private final Host host;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emojiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());

    Mode mode = Mode.LETTERS;
    boolean hideSpace;
    private Themes.Theme theme = Themes.ALL[0];
    private final ArrayList<Key> keys = new ArrayList<>();
    private float gridLeft, gridTop, kw, rh;
    private RectF homerow = new RectF();
    private float barH;

    /** One finger on the keys, from touching down until what it did is settled and it has lifted. */
    private static final class Finger {
        final int id;
        final float sx, sy;
        final long down;
        final Key key;
        /** While holding for a number or symbol: the letter key whose corner character will be typed on release. */
        Key altKey;
        float cx, cy;
        long lastMove, up = -1, nextRepeat;
        Dir dir;
        boolean held, done, alt;
        Finger partner;
        final ArrayList<float[]> trail = new ArrayList<>();

        Finger(int id, float x, float y, long t, Key key) {
            this.id = id;
            sx = cx = x;
            sy = cy = y;
            down = lastMove = t;
            this.key = key;
            trail.add(new float[]{x, y});
        }
    }

    // Touch state on the keys.
    private final ArrayList<Finger> fingers = new ArrayList<>();
    private int barPointer = -1;
    private boolean inBar;
    private float sx, sy;
    private long downTime, lastShiftTap, lastKeyTap;
    private final Path trail = new Path();
    private final ArrayList<Object[]> flashes = new ArrayList<>();
    private String toast;
    private long toastTime;

    // Bar hit areas.
    private final ArrayList<RectF> candRects = new ArrayList<>();
    private final ArrayList<RectF> predRects = new ArrayList<>();
    private final ArrayList<String> predEmoji = new ArrayList<>();
    private final RectF gearRect = new RectF();

    // Emoji panel.
    int emojiTab = 1;
    /** The last emoji tab: the results of the latest search, shown as a full grid. */
    static final int SEARCH_TAB = 10;
    final StringBuilder query = new StringBuilder();
    private final float[] scrollY = new float[11];
    private final OverScroller scroller;
    private VelocityTracker velocity;
    private boolean scrolling, popupOpen, inGrid, paging;
    /** How far the emoji grid is being dragged sideways, towards the next or previous category. */
    private float pageDX;
    private float lastY;
    private int pressedCell = -1, popupChoice;
    private Emoji.Item popupItem;
    private RectF popupRect = new RectF();
    private List<Emoji.Item> gridItems = new ArrayList<>();

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (fingers.isEmpty()) return;
            onHoldTick();
            handler.postDelayed(this, 30);
        }
    };

    KeyboardView(Context c, Host host) {
        super(c);
        this.host = host;
        dp = c.getResources().getDisplayMetrics().density;
        scroller = new OverScroller(c);
        setHapticFeedbackEnabled(true);
    }

    void applyPrefs() {
        theme = Themes.get(host.prefs().theme());
        requestLayout();
        invalidate();
    }

    private boolean symbols() {
        return mode == Mode.SYMBOLS0 || mode == Mode.SYMBOLS1;
    }

    /** The space bar's row is this many times as tall as a letter row, so it's harder to miss. */
    static final float SPACE_ROW = 1.3f;

    private float keysHeight() {
        float base = Prefs.SIZE_DP[Math.max(0, Math.min(2, host.prefs().size()))] * dp;
        float row = base / 4f;
        if (host.prefs().numberRow()) base += row;
        // The taller space bar row adds to the keyboard instead of shrinking the letters.
        return base + (SPACE_ROW - 1) * row;
    }

    @Override
    protected void onMeasure(int w, int h) {
        barH = 46 * dp;
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (barH + keysHeight()));
    }

    // ------------------------------------------------------------------ layout

    private void layoutKeys() {
        keys.clear();
        float w = getWidth(), top = barH, h = getHeight() - barH;
        boolean letters = mode == Mode.LETTERS || mode == Mode.EMOJI_SEARCH;
        boolean numberRow = mode == Mode.LETTERS && host.prefs().numberRow();
        if (!host.prefs().holdSpace()) hideSpace = false;
        int rows = 3 + (numberRow ? 1 : 0);
        rh = h / (rows + (hideSpace ? 0 : SPACE_ROW));
        kw = w / 10f;
        float y = top;
        String r0, r1, r2;
        if (mode == Mode.SYMBOLS1) {
            r0 = "~`|•√π÷×¶∆"; r1 = "£€¥^°={}\\"; r2 = "%©®™✓<>";
        } else if (mode == Mode.SYMBOLS0) {
            r0 = "1234567890"; r1 = "@#$%&-+()"; r2 = "*\"':;!?";
        } else {
            r0 = "qwertyuiop"; r1 = "asdfghjkl"; r2 = "zxcvbnm";
        }
        if (numberRow) {
            row("1234567890", 0, y, false);
            y += rh;
        }
        gridLeft = 0;
        gridTop = y;
        row(r0, 0, y, letters);
        y += rh;
        homerow = new RectF(0, y, w, y + rh);
        // The middle row's nine keys fill the width, so A and L reach the edges.
        row(r1, 0, y, letters, MIDDLE_KEY);
        y += rh;
        keys.add(new Key(letters ? Kind.SHIFT : Kind.SYM_PAGE, ' ', new RectF(0, y, 1.5f * kw, y + rh)));
        row(r2, 1.5f, y, letters);
        keys.add(new Key(Kind.BACKSPACE, ' ', new RectF(8.5f * kw, y, w, y + rh)));
        y += rh;
        if (!hideSpace) {
            Kind[] k = {letters && mode != Mode.EMOJI_SEARCH ? Kind.TO_SYMBOLS : Kind.TO_LETTERS, Kind.EMOJI, Kind.SPACE, Kind.PERIOD, Kind.ENTER};
            // A wide space bar: a tap just off it would otherwise join two words.
            float[] ws = {1.15f, 0.85f, 6f, 0.85f, 1.15f};
            float x = 0;
            for (int i = 0; i < k.length; i++) {
                keys.add(new Key(k[i], ' ', new RectF(x, y, x + ws[i] * kw, y + SPACE_ROW * rh)));
                x += ws[i] * kw;
            }
        }
    }

    private void row(String chars, float offset, float y, boolean letters) {
        row(chars, offset, y, letters, 1f);
    }

    /** A row of keys from offset (in key widths), each size key widths wide. */
    private void row(String chars, float offset, float y, boolean letters, float size) {
        int i = 0;
        for (int off = 0; off < chars.length(); ) {
            int cp = chars.codePointAt(off);
            off += Character.charCount(cp);
            float x = (offset + i * size) * kw;
            keys.add(new Key(letters ? Kind.LETTER : Kind.CHAR, (char) cp, new RectF(x, y, x + size * kw, y + rh)));
            i++;
        }
    }

    private Key keyAt(float x, float y) {
        Key best = null;
        float bd = Float.MAX_VALUE;
        for (Key k : keys) {
            if (k.r.contains(x, y)) return k;
            float dx = k.r.centerX() - x, dy = k.r.centerY() - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = k;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        int[] bg = theme.background;
        if (bg.length == 1) {
            c.drawColor(bg[0]);
        } else {
            paint.setShader(new LinearGradient(0, 0, 0, h, bg, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
        drawBar(c);
        if (mode == Mode.EMOJI) {
            drawEmojiPanel(c);
        } else {
            layoutKeys();
            drawKeys(c);
        }
        drawToast(c);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align, boolean bold) {
        paint.setColor(color);
        paint.setTextAlign(align);
        int font = host.prefs().font();
        paint.setTypeface(Fonts.get(getContext(), font, bold));
        paint.setTextSize(size * Fonts.scale(font));
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2f, paint);
    }

    private void drawEmoji(Canvas c, String e, float x, float y, float size) {
        emojiPaint.setColor(Color.BLACK);
        host.emoji().draw(c, e, x, y, size, emojiPaint);
    }

    private void drawBar(Canvas c) {
        float w = getWidth(), cyBar = barH / 2;
        candRects.clear();
        predRects.clear();
        predEmoji.clear();
        paint.setColor(theme.homerow);
        c.drawRect(0, barH - dp, w, barH, paint);
        float right = w - 6 * dp;
        Composer comp = host.composer();
        if (mode == Mode.EMOJI_SEARCH) {
            gearRect.set(right - 40 * dp, 0, right, barH);
            text(c, "✕", gearRect.centerX(), cyBar, 20 * dp, theme.candyFocus, Paint.Align.CENTER, false);
            right -= 44 * dp;
            String q = query.length() == 0 ? "Search emoji…" : query.toString();
            paint.setTextSize(16 * dp);
            float qw = Math.min(paint.measureText(q) + 12 * dp, w * 0.4f);
            drawSearchIcon(c, 18 * dp, cyBar, 7 * dp, theme.candy);
            text(c, q, 32 * dp, cyBar, 16 * dp, query.length() == 0 ? theme.candy : theme.candyFocus, Paint.Align.LEFT, false);
            float x = 32 * dp + qw + 12 * dp;
            for (Emoji.Item it : host.emoji().search(query.toString(), host.prefs().recents())) {
                if (x + 40 * dp > right) break;
                String e = it.tones.length > 0 ? it.withTone(host.prefs().skinTone()) : it.emoji;
                RectF r = new RectF(x, 0, x + 40 * dp, barH);
                drawEmoji(c, e, r.centerX(), cyBar, 28 * dp);
                predRects.add(r);
                predEmoji.add(e);
                x += 42 * dp;
            }
            return;
        }
        gearRect.set(right - 40 * dp, 0, right, barH);
        drawGear(c, gearRect.centerX(), cyBar, 9 * dp, theme.candy);
        right -= 44 * dp;
        String word = comp.lastWord();
        if (word != null) {
            List<Emoji.Item> preds = host.emoji().forWord(word);
            for (int i = preds.size() - 1; i >= 0; i--) {
                Emoji.Item it = preds.get(i);
                String e = it.tones.length > 0 ? it.withTone(host.prefs().skinTone()) : it.emoji;
                RectF r = new RectF(right - 40 * dp, 0, right, barH);
                drawEmoji(c, e, r.centerX(), cyBar, 26 * dp);
                predRects.add(r);
                predEmoji.add(e);
                right -= 42 * dp;
            }
            if (!preds.isEmpty()) {
                paint.setColor(theme.candy);
                c.drawRect(right, 12 * dp, right + dp, barH - 12 * dp, paint);
                right -= 6 * dp;
            }
        }
        List<String> opts = comp.options();
        int hi = comp.highlighted();
        float x = 12 * dp;
        if (opts.isEmpty()) {
            text(c, mode == Mode.EMOJI ? "" : "Flick right for space", x, cyBar, 14 * dp, theme.candy, Paint.Align.LEFT, false);
        }
        for (int i = 0; i < opts.size(); i++) {
            boolean sel = i == hi;
            float size = (sel ? 18 : 16) * dp;
            int font = host.prefs().font();
            paint.setTextSize(size * Fonts.scale(font));
            paint.setTypeface(Fonts.get(getContext(), font, sel));
            float tw = paint.measureText(opts.get(i)) + 22 * dp;
            if (x + tw > right) break;
            RectF r = new RectF(x, 0, x + tw, barH);
            text(c, opts.get(i), r.centerX(), cyBar, size, sel ? theme.candyFocus : theme.candy, Paint.Align.CENTER, sel);
            if (sel) {
                paint.setColor(theme.candyFocus);
                c.drawRect(x + 11 * dp, barH - 9 * dp, x + tw - 11 * dp, barH - 7 * dp, paint);
            }
            candRects.add(r);
            x += tw;
        }
    }

    private void drawGear(Canvas c, float x, float y, float r, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f * dp);
        c.drawCircle(x, y, r * 0.62f, paint);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            c.drawLine(x + (float) Math.cos(a) * r * 0.75f, y + (float) Math.sin(a) * r * 0.75f,
                x + (float) Math.cos(a) * r * 1.1f, y + (float) Math.sin(a) * r * 1.1f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** A flat magnifying glass in the theme's colour, like the gear (not an emoji). */
    private void drawSearchIcon(Canvas c, float x, float y, float r, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f * dp);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float cx = x - r * 0.25f, cy = y - r * 0.25f;
        c.drawCircle(cx, cy, r * 0.7f, paint);
        float d = r * 0.7f * 0.7071f;
        c.drawLine(cx + d, cy + d, x + r * 0.95f, y + r * 0.95f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawKeys(Canvas c) {
        paint.setColor(theme.homerow);
        c.drawRect(homerow, paint);
        long now = SystemClock.uptimeMillis();
        for (int i = flashes.size() - 1; i >= 0; i--) {
            Object[] f = flashes.get(i);
            float age = (now - (Long) f[1]) / 300f;
            if (age >= 1) {
                flashes.remove(i);
                continue;
            }
            RectF r = new RectF((RectF) f[0]);
            r.inset(r.width() * 0.08f, r.height() * 0.08f);
            paint.setColor(theme.tile);
            paint.setAlpha((int) (Color.alpha(theme.tile) * 0.8f * (1 - age)));
            c.drawRoundRect(r, 12 * dp, 12 * dp, paint);
            postInvalidateOnAnimation();
        }
        Composer comp = host.composer();
        int idx = 0;
        for (Key k : keys) {
            drawKey(c, k, idx++, comp.shift);
        }
        Finger last = null;
        for (Finger f : fingers) {
            if (f.done || f.up >= 0) continue;
            last = f;
            if (f.alt || f.trail.size() < 2) continue;
            paint.setColor(theme.swipe);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(rh * 0.28f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            trail.reset();
            trail.moveTo(f.trail.get(0)[0], f.trail.get(0)[1]);
            for (int i = 1; i < f.trail.size(); i++) trail.lineTo(f.trail.get(i)[0], f.trail.get(i)[1]);
            c.drawPath(trail, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // Key preview above the newest finger.
        Key downKey = last == null ? null : last.alt ? last.altKey : last.key;
        if (last != null && last.alt && downKey != null) {
            // Mark the key whose number or symbol is chosen; sliding to another key changes it.
            RectF h = new RectF(downKey.r);
            h.inset(h.width() * 0.06f, h.height() * 0.08f);
            paint.setColor(theme.tile);
            c.drawRoundRect(h, 10 * dp, 10 * dp, paint);
        }
        if (last != null && (last.dir == null || last.alt) && downKey != null && (downKey.kind == Kind.LETTER || downKey.kind == Kind.CHAR)
            && !host.prefs().invisible()) {
            RectF r = downKey.r;
            RectF p = new RectF(r.centerX() - kw * 0.6f, r.top - rh * 1.05f, r.centerX() + kw * 0.6f, r.top - rh * 0.05f);
            // Top-row keys (the numbers when held) show it over the suggestion bar, not under the thumb.
            if (p.top < 0) p.top = 0;
            if (p.left < 0) p.offset(-p.left, 0);
            if (p.right > getWidth()) p.offset(getWidth() - p.right, 0);
            paint.setColor(theme.background[theme.background.length - 1]);
            c.drawRoundRect(p, 10 * dp, 10 * dp, paint);
            paint.setColor(theme.tile);
            c.drawRoundRect(p, 10 * dp, 10 * dp, paint);
            char ch = downKey.ch;
            if (last.alt) ch = alt(ch);
            else if (downKey.kind == Kind.LETTER && comp.shift != Composer.Shift.OFF) ch = Character.toUpperCase(ch);
            text(c, String.valueOf(ch), p.centerX(), p.centerY(), Math.min(rh * 0.55f, p.height() * 0.75f), theme.letters,
                Paint.Align.CENTER, false);
        }
    }

    private void drawKey(Canvas c, Key k, int index, Composer.Shift shift) {
        RectF r = k.r;
        float x = r.centerX(), y = r.centerY();
        float s = Math.max(6 * dp, Math.min(r.height(), r.width()) * 0.22f);
        float font = Math.min(30 * dp, Math.max(15 * dp, r.height() * 0.40f));
        int col = theme.letters;
        paint.setStrokeWidth(2 * dp);
        switch (k.kind) {
            case LETTER: {
                char ch = shift != Composer.Shift.OFF && mode != Mode.EMOJI_SEARCH ? Character.toUpperCase(k.ch) : k.ch;
                int color = col;
                if (host.prefs().invisible()) color = Color.TRANSPARENT;
                else if (host.prefs().rainbow()) color = Color.HSVToColor(new float[]{index * 360f / 28f, 0.8f, 0.95f});
                text(c, String.valueOf(ch), x, y, font, color, Paint.Align.CENTER, false);
                char a = alt(k.ch);
                if (a != 0 && mode == Mode.LETTERS && !host.prefs().invisible()) {
                    float hint = Math.max(10 * dp, font * 0.42f);
                    text(c, String.valueOf(a), r.right - r.width() * 0.2f, r.top + r.height() * 0.24f, hint, theme.candy,
                        Paint.Align.CENTER, false);
                }
                break;
            }
            case CHAR:
                text(c, String.valueOf(k.ch), x, y, font, host.prefs().invisible() && mode == Mode.LETTERS ? Color.TRANSPARENT : col, Paint.Align.CENTER, false);
                break;
            case SHIFT: {
                Path p = new Path();
                p.moveTo(x, y - s);
                p.lineTo(x + s, y);
                p.lineTo(x + s * 0.45f, y);
                p.lineTo(x + s * 0.45f, y + s * 0.85f);
                p.lineTo(x - s * 0.45f, y + s * 0.85f);
                p.lineTo(x - s * 0.45f, y);
                p.lineTo(x - s, y);
                p.close();
                paint.setColor(col);
                paint.setStyle(shift == Composer.Shift.OFF ? Paint.Style.STROKE : Paint.Style.FILL);
                c.drawPath(p, paint);
                paint.setStyle(Paint.Style.FILL);
                if (shift == Composer.Shift.LOCK) c.drawRect(x - s, y + s * 1.2f, x + s, y + s * 1.2f + 2 * dp, paint);
                if (mode == Mode.EMOJI_SEARCH) break;
                break;
            }
            case BACKSPACE: {
                Path p = new Path();
                p.moveTo(x - s * 1.2f, y);
                p.lineTo(x - s * 0.5f, y - s * 0.7f);
                p.lineTo(x + s * 1.1f, y - s * 0.7f);
                p.lineTo(x + s * 1.1f, y + s * 0.7f);
                p.lineTo(x - s * 0.5f, y + s * 0.7f);
                p.close();
                paint.setColor(col);
                paint.setStyle(Paint.Style.STROKE);
                c.drawPath(p, paint);
                float cx2 = x + s * 0.3f, d = s * 0.32f;
                c.drawLine(cx2 - d, y - d, cx2 + d, y + d, paint);
                c.drawLine(cx2 - d, y + d, cx2 + d, y - d, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            }
            case ENTER: {
                pill(c, r);
                paint.setColor(col);
                paint.setStyle(Paint.Style.STROKE);
                Path p = new Path();
                p.moveTo(x + s, y - s * 0.6f);
                p.lineTo(x + s, y + s * 0.25f);
                p.lineTo(x - s, y + s * 0.25f);
                p.moveTo(x - s + s * 0.45f, y + s * 0.25f - s * 0.4f);
                p.lineTo(x - s, y + s * 0.25f);
                p.lineTo(x - s + s * 0.45f, y + s * 0.25f + s * 0.4f);
                c.drawPath(p, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            }
            case SPACE:
                pill(c, r);
                break;
            case PERIOD:
                text(c, ".", x, y, font, col, Paint.Align.CENTER, false);
                break;
            case TO_SYMBOLS:
                text(c, "123", x, y, 15 * dp, col, Paint.Align.CENTER, false);
                break;
            case TO_LETTERS:
                text(c, "ABC", x, y, 15 * dp, col, Paint.Align.CENTER, false);
                break;
            case SYM_PAGE:
                text(c, mode == Mode.SYMBOLS1 ? "2/2" : "1/2", x, y, 15 * dp, col, Paint.Align.CENTER, false);
                break;
            case EMOJI:
                drawSmileyIcon(c, x, y, Math.min(r.height() * 0.22f, 12 * dp), col);
                break;
        }
    }

    /** A plain outline smiley in the key colour, like the other key icons, for the emoji key. */
    private void drawSmileyIcon(Canvas c, float x, float y, float rad, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * dp);
        paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawCircle(x, y, rad, paint);
        c.drawArc(new RectF(x - rad * 0.55f, y - rad * 0.45f, x + rad * 0.55f, y + rad * 0.55f), 25, 130, false, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(x - rad * 0.36f, y - rad * 0.28f, rad * 0.12f, paint);
        c.drawCircle(x + rad * 0.36f, y - rad * 0.28f, rad * 0.12f, paint);
    }

    private void pill(Canvas c, RectF r) {
        RectF p = new RectF(r);
        p.inset(Math.min(r.width() * 0.08f, 6 * dp), r.height() * 0.15f);
        // Never taller than it's wide (Enter on the tall bottom row).
        float extra = p.height() - p.width() * 0.8f;
        if (extra > 0) p.inset(0, extra / 2);
        paint.setColor(theme.button);
        c.drawRoundRect(p, p.height() / 2, p.height() / 2, paint);
    }

    private void drawToast(Canvas c) {
        if (toast == null) return;
        long age = SystemClock.uptimeMillis() - toastTime;
        if (age > 1400) {
            toast = null;
            return;
        }
        float a = age > 1000 ? 1 - (age - 1000) / 400f : 1;
        paint.setTextSize(14 * dp);
        paint.setTypeface(Fonts.get(getContext(), host.prefs().font(), false));
        float tw = paint.measureText(toast);
        RectF r = new RectF(getWidth() / 2f - tw / 2 - 14 * dp, barH + 6 * dp, getWidth() / 2f + tw / 2 + 14 * dp, barH + 34 * dp);
        paint.setColor(Color.argb((int) (190 * a), 0, 0, 0));
        c.drawRoundRect(r, 14 * dp, 14 * dp, paint);
        text(c, toast, r.centerX(), r.centerY(), 14 * dp, Color.argb((int) (255 * a), 255, 255, 255), Paint.Align.CENTER, false);
        postInvalidateOnAnimation();
    }

    void say(String msg) {
        if (msg == null || msg.isEmpty()) return;
        toast = msg;
        toastTime = SystemClock.uptimeMillis();
        invalidate();
    }

    // ------------------------------------------------------------------ emoji panel

    private float tabsTop() { return barH; }
    private float tabsH() { return 44 * dp; }
    private float footH() { return 44 * dp; }
    private float cell() { return getWidth() / 8f; }

    private List<Emoji.Item> currentItems() {
        Emoji em = host.emoji();
        if (emojiTab == 0) {
            ArrayList<Emoji.Item> out = new ArrayList<>();
            for (String s : host.prefs().recents()) {
                Emoji.Item it = em.byEmoji.get(s);
                out.add(it != null ? it : new Emoji.Item(s, "", new String[0], new String[0]));
            }
            return out;
        }
        if (emojiTab == SEARCH_TAB) return em.search(query.toString(), host.prefs().recents());
        return em.groups.get(emojiTab - 1);
    }

    /** Back to the emoji panel from searching; with results, they stay open as the search tab's grid. */
    private void leaveSearch(boolean keepResults) {
        mode = Mode.EMOJI;
        if (keepResults && query.toString().trim().length() > 0) {
            emojiTab = SEARCH_TAB;
            scrollY[SEARCH_TAB] = 0;
        } else {
            query.setLength(0);
            if (emojiTab == SEARCH_TAB) emojiTab = 1;
        }
    }

    private void drawEmojiPanel(Canvas c) {
        float w = getWidth(), h = getHeight();
        float tTop = tabsTop(), tH = tabsH(), fTop = h - footH();
        paint.setColor(theme.homerow);
        c.drawRect(0, tTop, w, tTop + tH, paint);
        c.drawRect(0, fTop, w, h, paint);
        float tw = w / 11f;
        for (int t = 0; t < 11; t++) {
            float x = t * tw + tw / 2, y = tTop + tH / 2;
            boolean active = t == emojiTab;
            if (t == SEARCH_TAB) {
                drawSearchIcon(c, x, y, (active ? 9 : 8) * dp, theme.letters);
            } else {
                String icon = t == 0 ? "🕘" : Emoji.GROUP_ICONS[t - 1];
                drawEmoji(c, icon, x, y, (active ? 26 : 22) * dp);
            }
            if (active) {
                paint.setColor(theme.letters);
                c.drawRect(x - tw * 0.3f, tTop + tH - 3 * dp, x + tw * 0.3f, tTop + tH, paint);
            }
        }
        // Grid.
        gridItems = currentItems();
        float cell = cell(), gTop = tTop + tH, gH = fTop - gTop;
        int cols = 8;
        int rows = (gridItems.size() + cols - 1) / cols;
        float maxScroll = Math.max(0, rows * cell - gH);
        if (scroller.computeScrollOffset()) {
            scrollY[emojiTab] = scroller.getCurrY();
            postInvalidateOnAnimation();
        }
        scrollY[emojiTab] = Math.max(0, Math.min(maxScroll, scrollY[emojiTab]));
        c.save();
        c.clipRect(0, gTop, w, fTop);
        c.translate(pageDX, 0);
        int tone = host.prefs().skinTone();
        if (gridItems.isEmpty()) {
            text(c, emojiTab == 0 ? "Emoji you use show up here" : emojiTab == SEARCH_TAB ? "No emoji found" : "Loading…", w / 2, gTop + gH / 2, 15 * dp, theme.candy, Paint.Align.CENTER, false);
        }
        int first = (int) (scrollY[emojiTab] / cell) * cols;
        for (int i = Math.max(0, first); i < gridItems.size(); i++) {
            int rI = i / cols, cI = i % cols;
            float y = gTop + rI * cell - scrollY[emojiTab];
            if (y > fTop) break;
            Emoji.Item it = gridItems.get(i);
            if (i == pressedCell && !scrolling) {
                paint.setColor(theme.homerow);
                c.drawRoundRect(cI * cell + 2 * dp, y + 2 * dp, (cI + 1) * cell - 2 * dp, y + cell - 2 * dp, 10 * dp, 10 * dp, paint);
            }
            drawEmoji(c, it.tones.length > 0 ? it.withTone(tone) : it.emoji, cI * cell + cell / 2, y + cell / 2, cell * 0.62f);
        }
        c.restore();
        // Footer: ABC, skin tones, count, delete.
        float fy = fTop + footH() / 2;
        text(c, "ABC", 34 * dp, fy, 15 * dp, theme.letters, Paint.Align.CENTER, true);
        for (int i = 0; i < 6; i++) {
            float x = 80 * dp + i * 36 * dp;
            if (i == tone) {
                paint.setColor(theme.letters);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2 * dp);
                c.drawCircle(x, fy, 15 * dp, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            drawEmoji(c, Emoji.TONE_HANDS[i], x, fy, 22 * dp);
        }
        Key del = new Key(Kind.BACKSPACE, ' ', new RectF(w - 64 * dp, fTop, w - 8 * dp, h));
        drawKey(c, del, 0, Composer.Shift.OFF);
        if (popupOpen && popupItem != null) drawTonePopup(c);
    }

    private void drawTonePopup(Canvas c) {
        float size = 44 * dp;
        paint.setColor(Color.argb(240, 250, 250, 250));
        c.drawRoundRect(popupRect, 12 * dp, 12 * dp, paint);
        for (int i = 0; i < 6; i++) {
            float x = popupRect.left + 6 * dp + i * size + size / 2, y = popupRect.centerY();
            if (i == popupChoice) {
                paint.setColor(Color.argb(255, 215, 220, 230));
                c.drawRoundRect(x - size / 2, y - size / 2, x + size / 2, y + size / 2, 8 * dp, 8 * dp, paint);
            }
            drawEmoji(c, popupItem.withTone(i), x, y, size * 0.72f);
        }
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (mode == Mode.EMOJI) {
            if (!fingers.isEmpty()) {
                fingers.clear();
                handler.removeCallbacks(ticker);
            }
            if (action == MotionEvent.ACTION_DOWN) inBar = e.getY() < barH;
            if (inBar) {
                if (action == MotionEvent.ACTION_UP) barTap(e.getX(), e.getY());
                return true;
            }
            return emojiTouch(e);
        }
        int ai = e.getActionIndex(), id = e.getPointerId(ai);
        long t = e.getEventTime();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                fingers.clear();
                barPointer = -1;
                // fall through
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = e.getX(ai), y = e.getY(ai);
                boolean rapid = t - lastKeyTap < RAPID_MS;
                if (y < barH && !(rapid && y > barH - 12 * dp)) {
                    if (barPointer < 0) barPointer = id;
                    return true;
                }
                fingerDown(id, x, Math.max(y, barH), t);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    Finger f = finger(e.getPointerId(i));
                    if (f != null) fingerMove(f, e.getX(i), Math.max(e.getY(i), barH), t);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP: {
                if (id == barPointer) {
                    barPointer = -1;
                    barTap(e.getX(ai), e.getY(ai));
                } else {
                    Finger f = finger(id);
                    if (f != null) {
                        fingerMove(f, e.getX(ai), Math.max(e.getY(ai), barH), t);
                        fingerUp(f, t);
                    }
                }
                if (action == MotionEvent.ACTION_UP) {
                    // Every finger is off: anything still waiting for a partner counts on its own.
                    for (Finger f : new ArrayList<>(fingers)) if (!f.done) settle(f);
                    fingers.clear();
                    barPointer = -1;
                    handler.removeCallbacks(ticker);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                fingers.clear();
                barPointer = -1;
                handler.removeCallbacks(ticker);
                invalidate();
                return true;
        }
        return true;
    }

    private Finger finger(int id) {
        for (Finger f : fingers) if (f.id == id && f.up < 0) return f;
        return null;
    }

    private void fingerDown(int id, float x, float y, long t) {
        layoutKeys();
        // A finger landing at almost the same moment as another may start a two-finger gesture. Any other finger
        // still down is settled now, so letters typed with overlapping thumbs come out in the order they were pressed.
        Finger mate = null;
        for (Finger o : new ArrayList<>(fingers)) {
            if (o.done) continue;
            if (mate == null && o.partner == null && o.up < 0 && !o.held && o.dir == null && t - o.down <= PAIR_MS
                && host.prefs().twoFinger()) {
                mate = o;
                continue;
            }
            settle(o);
        }
        Finger f = new Finger(id, x, y, t, keyAt(x, y));
        if (mate != null) {
            f.partner = mate;
            mate.partner = f;
        }
        fingers.add(f);
        if (f.key != null) flashes.add(new Object[]{new RectF(f.key.r), SystemClock.uptimeMillis()});
        host.feedback(this);
        if (fingers.size() == 1) {
            handler.removeCallbacks(ticker);
            handler.postDelayed(ticker, 30);
        }
    }

    private void fingerMove(Finger f, float x, float y, long t) {
        if (f.done) return;
        f.cx = x;
        f.cy = y;
        if (f.alt) {
            // Holding for a number or symbol: slide onto another letter to pick its corner character instead.
            Key k = keyAt(x, y);
            if (k != null && k != f.altKey && k.kind == Kind.LETTER && alt(k.ch) != 0) {
                f.altKey = k;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            return;
        }
        float[] last = f.trail.get(f.trail.size() - 1);
        if (Math.hypot(x - last[0], y - last[1]) > 3 * dp) {
            f.trail.add(new float[]{x, y});
            if (f.trail.size() > 64) f.trail.remove(0);
            f.lastMove = t;
        }
        f.dir = direction(x - f.sx, y - f.sy);
        Finger p = f.partner;
        // Its partner lifted without flicking the same way: they can't be one two-finger gesture any more.
        if (p != null && p.up >= 0 && f.dir != null && f.dir != p.dir) splitPair(f);
    }

    private void fingerUp(Finger f, long t) {
        f.up = t;
        if (!f.done) {
            Finger p = f.partner;
            if (f.held) {
                act(f);
            } else if (p == null || p.done) {
                act(f);
            } else if (p.up >= 0) {
                Finger a = p.down <= f.down ? p : f, b = a == p ? f : p;
                a.done = b.done = true;
                a.partner = b.partner = null;
                if (a.dir != null && a.dir == b.dir) {
                    twoFingerGesture(a.dir);
                } else if (a.dir == null && b.dir == null && b.down - a.down <= TWO_TAP_DOWN_MS
                    && Math.abs(a.up - b.up) <= TWO_TAP_UP_MS) {
                    twoFingerGesture(null);
                } else {
                    a.done = b.done = false;
                    act(a);
                    act(b);
                }
            }
            // Otherwise wait for its partner to lift.
        }
        removeLifted();
    }

    private void removeLifted() {
        for (int i = fingers.size() - 1; i >= 0; i--) {
            Finger f = fingers.get(i);
            if (f.done && f.up >= 0) fingers.remove(i);
        }
    }

    /** Settles a finger now: a pair is split into two single fingers, earliest first. */
    private void settle(Finger f) {
        if (f.done) return;
        Finger p = f.partner;
        if (p != null && !p.done) {
            Finger a = p.down <= f.down ? p : f, b = a == p ? f : p;
            a.partner = b.partner = null;
            act(a);
            act(b);
        } else {
            act(f);
        }
    }

    /** Ends a pair that can no longer be a two-finger gesture; f is the finger still down. */
    private void splitPair(Finger f) {
        Finger p = f.partner;
        f.partner = p.partner = null;
        if (p.down <= f.down) {
            act(p);
        } else {
            act(f);
            act(p);
        }
        removeLifted();
    }

    /** What one finger did on its own: a held flick has already acted, a flick, or a tap on the key it landed on. */
    private void act(Finger f) {
        if (f.done) return;
        f.done = true;
        f.partner = null;
        if (f.alt) {
            if (f.altKey != null) host.composer().insertAlt(alt(f.altKey.ch));
            lastKeyTap = SystemClock.uptimeMillis();
            return;
        }
        if (f.held) return;
        if (f.dir != null) flick(f.dir);
        else tap(f.key, f.sx, f.sy);
        lastKeyTap = SystemClock.uptimeMillis();
    }

    /** The flick direction once it is long enough. */
    private Dir direction(float dx, float dy) {
        Dir d;
        if (Math.abs(dx) >= Math.abs(dy)) d = dx > 0 ? Dir.RIGHT : Dir.LEFT;
        else d = dy > 0 ? Dir.DOWN : Dir.UP;
        float height = getHeight() - barH;
        float divisor = d == Dir.UP ? FLICK_UP_DIVISOR : FLICK_OTHER_DIVISOR;
        return Math.hypot(dx, dy) > height / divisor * host.prefs().swipeFactor() ? d : null;
    }

    private void onHoldTick() {
        long now = SystemClock.uptimeMillis();
        long hold = host.prefs().holdMs();
        boolean changed = false;
        for (Finger f : new ArrayList<>(fingers)) {
            if (f.done || f.up >= 0) continue;
            Finger p = f.partner;
            if (p != null) {
                if (p.up >= 0) {
                    // The partner lifted a while ago and this one is still down: two separate presses.
                    if (now - p.up > PAIR_UP_MS) {
                        splitPair(f);
                        changed = true;
                    }
                    continue;
                }
                // Two fingers flicking the same way and holding still (two-finger flick up and hold: caps lock).
                if (fingers.indexOf(f) < fingers.indexOf(p) && !f.held && f.dir != null && f.dir == p.dir
                    && now - Math.max(f.lastMove, p.lastMove) >= hold) {
                    f.held = p.held = true;
                    if (f.dir == Dir.UP) {
                        host.composer().capsLock();
                        say("Caps lock");
                    }
                    changed = true;
                }
                continue;
            }
            changed |= holdSingle(f, now, hold);
        }
        if (changed) invalidate();
    }

    private boolean holdSingle(Finger f, long now, long hold) {
        Composer comp = host.composer();
        if (f.alt) return false;
        if (f.dir == null && !f.held && mode == Mode.LETTERS && f.key != null && f.key.kind == Kind.LETTER
            && alt(f.key.ch) != 0 && now - f.down >= ALT_HOLD_MS) {
            // Held still on a letter: its number or symbol instead, typed when the finger lifts.
            f.held = f.alt = true;
            f.altKey = f.key;
            layoutKeys();
            lastKeyTap = now;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            return true;
        }
        if (f.dir != null) {
            // With the space bar gesture off, holding after a flick down or up is just that flick.
            if ((f.dir == Dir.DOWN || f.dir == Dir.UP) && !host.prefs().holdSpace()) return false;
            if (!f.held && now - f.lastMove >= hold) {
                f.held = true;
                f.nextRepeat = now + WORD_REPEAT_MS;
                switch (f.dir) {
                    case RIGHT:
                        if (mode == Mode.EMOJI_SEARCH) return true;
                        host.enter();
                        say("New line");
                        break;
                    case LEFT:
                        say(mode == Mode.EMOJI_SEARCH ? deleteQueryWord() : comp.flickLeft(symbols()));
                        break;
                    case DOWN:
                        hideSpace = true;
                        say("Space bar hidden");
                        break;
                    case UP:
                        hideSpace = false;
                        say("Space bar shown");
                        break;
                }
                return true;
            } else if (f.held && f.dir == Dir.LEFT && now >= f.nextRepeat) {
                f.nextRepeat = now + WORD_REPEAT_MS;
                if (mode == Mode.EMOJI_SEARCH) deleteQueryWord();
                else comp.flickLeft(symbols());
                return true;
            }
        } else if (f.key != null && f.key.kind == Kind.BACKSPACE) {
            if (!f.held && now - f.down >= hold) {
                f.held = true;
                f.nextRepeat = now + CHAR_REPEAT_MS;
                backspace();
                return true;
            } else if (f.held && now >= f.nextRepeat) {
                f.nextRepeat = now + CHAR_REPEAT_MS;
                backspace();
                return true;
            }
        }
        return false;
    }

    private void backspace() {
        if (mode == Mode.EMOJI_SEARCH) {
            if (query.length() > 0) query.setLength(query.length() - 1);
        } else {
            host.composer().backspace();
        }
        invalidate();
    }

    private String deleteQueryWord() {
        String q = query.toString().trim();
        int sp = q.lastIndexOf(' ');
        query.setLength(0);
        if (sp > 0) query.append(q, 0, sp + 1);
        return "Delete";
    }

    /** Two-finger flick up = shift (hold: caps lock), flick down = hide keyboard, tap = symbols. */
    private void twoFingerGesture(Dir d) {
        Composer comp = host.composer();
        if (d == Dir.UP) {
            comp.toggleShift();
            say("Shift");
        } else if (d == Dir.DOWN) {
            host.hideKeyboard();
        } else if (d == null) {
            mode = mode == Mode.LETTERS ? Mode.SYMBOLS0 : Mode.LETTERS;
        }
        invalidate();
    }

    private void flick(Dir d) {
        Composer comp = host.composer();
        String msg;
        if (mode == Mode.EMOJI_SEARCH) {
            if (d == Dir.RIGHT) query.append(' ');
            else if (d == Dir.LEFT) deleteQueryWord();
            invalidate();
            return;
        }
        switch (d) {
            case RIGHT:
                msg = comp.flickRight();
                // From the numbers/symbols keyboards, a space returns to letters.
                if (symbols()) mode = Mode.LETTERS;
                break;
            case LEFT:
                msg = comp.flickLeft(symbols());
                break;
            case DOWN:
                msg = comp.flickDown();
                break;
            default:
                msg = comp.flickUp();
                break;
        }
        say(msg);
        invalidate();
    }

    private void tap(Key k, float x, float y) {
        if (k == null) return;
        Composer comp = host.composer();
        long now = SystemClock.uptimeMillis();
        switch (k.kind) {
            case LETTER:
                if (mode == Mode.EMOJI_SEARCH) {
                    query.append(k.ch);
                } else {
                    comp.tapLetter(k.ch, (x - gridLeft) / kw, Math.max(0, Math.min(3, (y - gridTop) / rh)));
                }
                break;
            case CHAR:
                comp.insertText(String.valueOf(k.ch));
                break;
            case SHIFT:
                if (now - lastShiftTap < DOUBLE_TAP_MS) {
                    comp.capsLock();
                    say("Caps lock");
                } else {
                    comp.toggleShift();
                }
                lastShiftTap = now;
                break;
            case BACKSPACE:
                backspace();
                break;
            case TO_SYMBOLS:
                mode = Mode.SYMBOLS0;
                break;
            case TO_LETTERS:
                mode = Mode.LETTERS;
                query.setLength(0);
                break;
            case SYM_PAGE:
                mode = mode == Mode.SYMBOLS0 ? Mode.SYMBOLS1 : Mode.SYMBOLS0;
                break;
            case EMOJI:
                if (mode == Mode.EMOJI_SEARCH) leaveSearch(true);
                else mode = Mode.EMOJI;
                break;
            case SPACE:
                if (mode == Mode.EMOJI_SEARCH) query.append(' ');
                else {
                    say(comp.flickRight());
                    if (symbols()) mode = Mode.LETTERS;
                }
                break;
            case PERIOD:
                comp.insertText(".");
                break;
            case ENTER:
                if (mode == Mode.EMOJI_SEARCH) leaveSearch(true);
                else host.enter();
                break;
        }
        invalidate();
    }

    private void barTap(float x, float y) {
        Composer comp = host.composer();
        if (gearRect.contains(x, y)) {
            if (mode == Mode.EMOJI_SEARCH) {
                leaveSearch(false);
            } else {
                host.openSettings();
            }
        } else {
            for (int i = 0; i < predRects.size(); i++) {
                if (predRects.get(i).contains(x, y)) {
                    String e = predEmoji.get(i);
                    if (mode != Mode.EMOJI_SEARCH && !comp.taps.isEmpty()) comp.flickRight();
                    comp.insertEmoji(e);
                    host.prefs().remember(e);
                    // Picked from the search: stay in the emoji panel, with every match in the grid.
                    if (mode == Mode.EMOJI_SEARCH) leaveSearch(true);
                    invalidate();
                    return;
                }
            }
            for (int i = 0; i < candRects.size(); i++) {
                if (candRects.get(i).contains(x, y)) {
                    comp.pick(i);
                    break;
                }
            }
        }
        host.feedback(this);
        invalidate();
    }

    private boolean emojiTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY(), w = getWidth(), h = getHeight();
        float tTop = tabsTop(), tH = tabsH(), fTop = h - footH(), gTop = tTop + tH, cell = cell();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                scrolling = false;
                paging = false;
                pageDX = 0;
                popupOpen = false;
                lastY = y;
                inGrid = y > gTop && y < fTop;
                sx = x;
                sy = y;
                downTime = SystemClock.uptimeMillis();
                pressedCell = -1;
                if (y > gTop && y < fTop) {
                    int col = (int) (x / cell), row = (int) ((y - gTop + scrollY[emojiTab]) / cell);
                    int i = row * 8 + col;
                    if (i < gridItems.size()) pressedCell = i;
                    if (velocity == null) velocity = VelocityTracker.obtain();
                    velocity.clear();
                    velocity.addMovement(e);
                    final int cellIndex = pressedCell;
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (cellIndex < 0 || scrolling || pressedCell != cellIndex || cellIndex >= gridItems.size()) return;
                            Emoji.Item it = gridItems.get(cellIndex);
                            if (it.tones.length == 0) return;
                            openPopup(it, cellIndex);
                        }
                    }, EMOJI_LONG_PRESS_MS);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (popupOpen) {
                    float size = 44 * dp;
                    popupChoice = Math.max(0, Math.min(5, (int) ((x - popupRect.left - 6 * dp) / size)));
                    invalidate();
                    return true;
                }
                if (velocity != null) velocity.addMovement(e);
                if (inGrid) {
                    float dx = x - sx, dy = y - sy;
                    // Sideways: drag towards the next or previous category; up and down: scroll this one.
                    if (!scrolling && !paging && Math.abs(dx) > 12 * dp && Math.abs(dx) > 1.5f * Math.abs(dy)) {
                        paging = true;
                        pressedCell = -1;
                    } else if (!scrolling && !paging && Math.abs(dy) > 8 * dp) {
                        scrolling = true;
                    }
                    if (paging) {
                        boolean edge = (dx > 0 && emojiTab == 0) || (dx < 0 && emojiTab >= Emoji.GROUP_ICONS.length);
                        pageDX = edge ? dx / 4 : dx;
                        invalidate();
                    }
                    if (scrolling) {
                        scrollY[emojiTab] -= y - lastY;
                        invalidate();
                    }
                }
                lastY = y;
                return true;
            case MotionEvent.ACTION_UP:
                if (popupOpen) {
                    String v = popupItem.withTone(popupChoice);
                    host.composer().insertEmoji(v);
                    host.prefs().remember(v);
                    popupOpen = false;
                    pressedCell = -1;
                    invalidate();
                    return true;
                }
                if (paging) {
                    float dx = x - sx;
                    float vx = 0;
                    if (velocity != null) {
                        velocity.computeCurrentVelocity(1000);
                        vx = velocity.getXVelocity();
                    }
                    boolean far = Math.abs(dx) > w / 5 || (Math.abs(vx) > 900 * dp && Math.abs(dx) > 30 * dp);
                    if (far && dx < 0 && emojiTab < Emoji.GROUP_ICONS.length) emojiTab++;
                    else if (far && dx > 0 && emojiTab > 0) emojiTab--;
                    scroller.forceFinished(true);
                    paging = false;
                    pageDX = 0;
                } else if (scrolling) {
                    if (velocity != null) {
                        velocity.computeCurrentVelocity(1000);
                        int rows = (gridItems.size() + 7) / 8;
                        int max = (int) Math.max(0, rows * cell - (fTop - gTop));
                        scroller.fling(0, (int) scrollY[emojiTab], 0, (int) -velocity.getYVelocity(), 0, 0, 0, max);
                    }
                } else if (y < gTop) {
                    int t = (int) (x / (w / 11f));
                    if (t == SEARCH_TAB) {
                        // A new search, or change the one whose results are showing.
                        mode = Mode.EMOJI_SEARCH;
                        if (emojiTab != SEARCH_TAB) query.setLength(0);
                    } else {
                        emojiTab = t;
                    }
                } else if (y > fTop) {
                    if (x < 60 * dp) mode = Mode.LETTERS;
                    else if (x > w - 64 * dp) host.composer().backspace();
                    else {
                        int i = Math.round((x - 80 * dp) / (36 * dp));
                        if (i >= 0 && i < 6) host.prefs().sp.edit().putInt("skin_tone", i).apply();
                    }
                } else if (pressedCell >= 0 && pressedCell < gridItems.size()) {
                    Emoji.Item it = gridItems.get(pressedCell);
                    String v = it.tones.length > 0 ? it.withTone(host.prefs().skinTone()) : it.emoji;
                    host.composer().insertEmoji(v);
                    host.prefs().remember(v);
                }
                host.feedback(this);
                pressedCell = -1;
                scrolling = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressedCell = -1;
                scrolling = false;
                paging = false;
                pageDX = 0;
                popupOpen = false;
                invalidate();
                return true;
        }
        return true;
    }

    private void openPopup(Emoji.Item it, int cellIndex) {
        float cell = cell(), size = 44 * dp;
        float gTop = tabsTop() + tabsH();
        int col = cellIndex % 8, row = cellIndex / 8;
        float cy = gTop + row * cell - scrollY[emojiTab];
        float width = size * 6 + 12 * dp;
        // Put the current skin tone under the finger, so releasing in place keeps it.
        float under = 6 * dp + (host.prefs().skinTone() + 0.5f) * size;
        float left = Math.max(4 * dp, Math.min(getWidth() - width - 4 * dp, col * cell + cell / 2 - under));
        float top = Math.max(barH, cy - size - 8 * dp);
        popupRect = new RectF(left, top, left + width, top + size + 8 * dp);
        popupItem = it;
        popupChoice = host.prefs().skinTone();
        popupOpen = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    @Override
    public void computeScroll() {
        if (mode == Mode.EMOJI && !scroller.isFinished()) postInvalidateOnAnimation();
    }
}
