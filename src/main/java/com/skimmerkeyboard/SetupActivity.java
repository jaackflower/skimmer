package com.skimmerkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;

/** Setup and settings: turn the keyboard on, try it, choose a theme and options. */
public class SetupActivity extends Activity {
    // Colours, light or dark to match the phone.
    private int ink, muted, accent, accentSoft, page, surface, line, good, goodSoft, warn, warnSoft, danger;
    private Prefs prefs;
    private LinearLayout root;
    private LinearLayout statusCard;
    private TextView statusTitle, statusText;
    private View enableRow, pickRow;
    private float dp;
    private LinearLayout dictList;
    private TextView dictNavSub;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        dp = getResources().getDisplayMetrics().density;
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xFFECEAF4 : 0xFF322659;
        muted = dark ? 0xFFA09DB0 : 0xFF6B6B7B;
        accent = dark ? 0xFF6FD3C8 : 0xFF2A9D92;
        accentSoft = dark ? 0xFF1F3B3A : 0xFFE0F2F0;
        page = dark ? 0xFF121117 : 0xFFF2F3F7;
        surface = dark ? 0xFF1E1C26 : 0xFFFFFFFF;
        line = dark ? 0xFF2E2B38 : 0xFFE6E6EE;
        good = dark ? 0xFF7FD8A0 : 0xFF1E7A46;
        goodSoft = dark ? 0xFF1C3326 : 0xFFE3F5EA;
        warn = dark ? 0xFFF2C46D : 0xFF8A5A00;
        warnSoft = dark ? 0xFF3A2F17 : 0xFFFFF3D9;
        danger = dark ? 0xFFFF8A80 : 0xFFC62828;
        getWindow().setStatusBarColor(page);
        getWindow().setNavigationBarColor(page);
        if (!dark) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(page);
        scroll.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = px(16);
        root.setPadding(pad, px(24), pad, px(40));
        scroll.addView(root);
        setContentView(scroll);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        refreshDictionary();
        if (dictNavSub != null) {
            int n = prefs.userWords().size();
            dictNavSub.setText(n == 0 ? "Words you add" : n == 1 ? "1 word" : n + " words");
        }
    }

    /** Which page this is: the home page (null) or one of the pages it links to. */
    private String page() {
        return getIntent().getStringExtra("page");
    }

    private void build() {
        String page = page();
        if (page == null) {
            home();
            return;
        }
        switch (page) {
            case "gestures": gesturesPage(); break;
            case "look": lookPage(); break;
            case "keyboard": keyboardPage(); break;
            case "typing": typingPage(); break;
            case "dictionary": dictionaryPage(); break;
            default: aboutPage();
        }
    }

    private void gesturesPage() {
        topBar("Gestures");
        LinearLayout gestures = card();
        String[][] list = {
            {"Flick right", "Space, using the highlighted correction"},
            {"Flick right twice", "Full stop. Flick down to change it to , ? ! and more"},
            {"Flick right and hold", "New line, or send / search"},
            {"Flick left", "Delete a word. Hold to keep deleting"},
            {"Flick down / up", "Next / previous suggestion"},
            {"Flick up past the first", "Back to the word as typed (far right), and it's added to your dictionary"},
            {"Two fingers up", "Capital letter. Hold: caps lock"},
            {"Two fingers down", "Hide the keyboard"},
            {"Two-finger tap", "Numbers and symbols"},
            {"Flick down and hold", "Hide the space bar. Flick up and hold to bring it back"},
            {"Hold a letter", "The number or symbol in its corner (top row: 1–0). Slide to pick another"},
            {"Hold an emoji", "Choose a skin tone"},
            {"Swipe the emoji sideways", "Change category"},
        };
        for (String[] g : list) {
            LinearLayout row = row(gestures);
            row.setOrientation(LinearLayout.VERTICAL);
            row.addView(label(g[0], 15, ink, true));
            row.addView(label(g[1], 14, muted, false));
        }
        root.addView(gestures, matchWrap(0));
    }

    private void lookPage() {
        topBar("Look");
        section("Theme");
        LinearLayout themeCard = card();
        GridLayout grid = new GridLayout(this);
        grid.setPadding(px(10), px(10), px(10), px(10));
        grid.setColumnCount(3);
        for (int i = 0; i < Themes.ALL.length; i++) {
            final int idx = i;
            Themes.Theme t = Themes.ALL[i];
            boolean on = prefs.theme() == i;
            TextView sw = new TextView(this);
            sw.setText(on ? "✓ " + t.name : t.name);
            sw.setTextColor(t.letters | 0xFF000000);
            sw.setGravity(Gravity.CENTER);
            sw.setTextSize(13);
            if (on) sw.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable g = t.background.length > 1
        ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, t.background)
        : new GradientDrawable();
            if (t.background.length == 1) g.setColor(t.background[0]);
            g.setCornerRadius(12 * dp);
            g.setStroke(px(on ? 3 : 1), on ? accent : line);
            sw.setBackground(g);
            sw.setMaxLines(2);
            sw.setPadding(px(6), 0, px(6), 0);
            sw.setLineSpacing(0, 0.9f);
            // Aligned as boxes, not by their text, so a two-line name stays in line with its row.
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, GridLayout.FILL), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = px(56);
            lp.setMargins(px(4), px(4), px(4), px(4));
            sw.setOnClickListener(v -> {
        prefs.sp.edit().putString("theme_name", Themes.ALL[idx].name).apply();
        recreate();
            });
            grid.addView(sw, lp);
        }
        themeCard.addView(grid, matchWrap(0));
        toggleIn(themeCard, "Rainbow letters", null, "rainbow", prefs.rainbow());
        toggleIn(themeCard, "Invisible keyboard", "Hide the letters", "invisible", prefs.invisible());
        root.addView(themeCard, matchWrap(0));

        section("Font");
        LinearLayout fontCard = card();
        fontCard.setPadding(px(10), px(8), px(10), px(10));
        fontRow(fontCard, "Sans serif", 0, Fonts.FIRST_SERIF);
        fontRow(fontCard, "Serif", Fonts.FIRST_SERIF, Fonts.NAMES.length);
        root.addView(fontCard, matchWrap(0));

        tryIt();
    }

    private void keyboardPage() {
        topBar("Keyboard");
        section("Size and feel");
        LinearLayout feel = card();
        LinearLayout sizeRow = row(feel);
        sizeRow.setOrientation(LinearLayout.VERTICAL);
        sizeRow.addView(label("Keyboard size", 15, ink, false));
        sizeRow.addView(segmented(Prefs.SIZE_NAMES, prefs.size(), i -> prefs.sp.edit().putInt("size", i).apply()), matchWrap(8));
        slider(feel, "Flick length needed", 50, 200, (int) (prefs.swipeFactor() * 100), "%", v -> prefs.sp.edit().putFloat("swipe_factor", v / 100f).apply());
        slider(feel, "Hold time", 100, 600, prefs.holdMs(), " ms", v -> prefs.sp.edit().putInt("hold_ms", v).apply());
        toggleIn(feel, "Vibrate on keys", null, "vibrate", prefs.vibrate());
        toggleIn(feel, "Key sounds", null, "sound", prefs.sound());
        root.addView(feel, matchWrap(0));

        section("Layout");
        LinearLayout layout = card();
        toggleIn(layout, "Number row", null, "number_row", prefs.numberRow());
        toggleIn(layout, "Two-finger gestures", "Shift, hide keyboard, symbols", "two_finger", prefs.twoFinger());
        toggleIn(layout, "Flick down and hold hides the space bar", null, "hold_space", prefs.holdSpace());
        root.addView(layout, matchWrap(0));
        tryIt();
    }

    private void typingPage() {
        topBar("Typing");
        section("Corrections");
        LinearLayout typing = card();
        toggleIn(typing, "Correct words automatically", null, "autocorrect", prefs.autocorrect());
        toggleIn(typing, "Keep single letters as typed", "G stays G", "keep_single", prefs.keepSingle());
        toggleIn(typing, "Capitalise new sentences", null, "autocap", prefs.autocap());
        root.addView(typing, matchWrap(0));

        section("Learning");
        LinearLayout learning = card();
        toggleIn(learning, "Learn from my typing", "Words you use most, and corrections you undo", "learn", prefs.learn());
        LinearLayout forgetRow = row(learning);
        TextView forget = label("Forget what it learned", 15, danger, true);
        forgetRow.addView(forget);
        forgetRow.setOnClickListener(v -> {
            prefs.sp.edit().remove("tap_offsets").putString("learned", "").apply();
            android.widget.Toast.makeText(this, "Learned words forgotten", android.widget.Toast.LENGTH_SHORT).show();
        });
        root.addView(learning, matchWrap(0));

        tryIt();
    }

    private void dictionaryPage() {
        topBar("Your dictionary");
        TextView how = label("Your own words, known alongside the built-in dictionary. To add one, flick up round to the word as typed (far right).", 14, muted, false);
        how.setPadding(px(8), 0, px(8), px(12));
        root.addView(how);
        LinearLayout dictCard = card();
        dictList = new LinearLayout(this);
        dictList.setOrientation(LinearLayout.VERTICAL);
        dictCard.addView(dictList);
        root.addView(dictCard, matchWrap(0));
    }

    private void aboutPage() {
        topBar("About");
        LinearLayout about = card();
        about.setPadding(px(16), px(12), px(16), px(12));
        about.addView(label("Emoji: the full Unicode 18.0 list (1,923 emoji). Your phone's own emoji are used where it has them; "
            + "newer ones show with Twemoji pictures (CC-BY 4.0, Twitter/X and contributors).", 13, muted, false));
        about.addView(label("English dictionary: 82,765 words and 242,342 word pairs (SymSpell frequency lists, MIT).", 13, muted, false));
        about.addView(label("Fonts: Inter, Nunito, Work Sans, Literata, EB Garamond and Fraunces (SIL Open Font License).", 13, muted, false));
        root.addView(about, matchWrap(0));
    }

    private void home() {
        header();

        // Getting started: hidden steps once they're done.
        statusCard = card();
        LinearLayout statusTop = new LinearLayout(this);
        statusTop.setOrientation(LinearLayout.VERTICAL);
        statusTop.setPadding(px(16), px(14), px(16), px(14));
        statusTitle = label("", 16, ink, true);
        statusText = label("", 14, muted, false);
        statusTop.addView(statusTitle);
        statusTop.addView(statusText);
        statusCard.addView(statusTop);
        enableRow = actionRow(statusCard, "1", "Turn on Skimmer", "In your phone's keyboard settings",
            v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        pickRow = actionRow(statusCard, "2", "Switch to Skimmer", "Choose it as your keyboard", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        root.addView(statusCard, matchWrap(16));

        tryIt();

        section("Settings");
        LinearLayout nav = card();
        navRow(nav, "👆", "Gestures", "Flicks, holds and two-finger moves", "gestures");
        navRow(nav, "🎨", "Look", "Theme, font, rainbow letters", "look");
        navRow(nav, "⌨️", "Keyboard", "Size, flick length, sounds and layout", "keyboard");
        navRow(nav, "✏️", "Typing", "Corrections and learning", "typing");
        dictNavSub = navRow(nav, "📖", "Your dictionary", "", "dictionary");
        navRow(nav, "ℹ️", "About", "Emoji, dictionary and fonts", "about");
        root.addView(nav, matchWrap(0));
    }

    /** A sub-page's title with a way back. */
    private void topBar(String title) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("‹", 34, ink, false);
        back.setGravity(Gravity.CENTER);
        back.setPadding(0, 0, 0, px(4));
        back.setBackground(rounded(surface, 22, line));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(px(44), px(44)));
        TextView t = label(title, 24, ink, true);
        t.setPadding(px(14), 0, 0, 0);
        bar.addView(t);
        bar.setPadding(0, 0, 0, px(16));
        root.addView(bar);
    }

    /** A row on the home page that opens another page; returns its second line. */
    private TextView navRow(LinearLayout parent, String icon, String title, String sub, final String page) {
        LinearLayout r = row(parent);
        TextView i = label(icon, 18, ink, false);
        i.setGravity(Gravity.CENTER);
        i.setPadding(0, 0, 0, 0);
        i.setBackground(rounded(accentSoft, 10, 0));
        r.addView(i, new LinearLayout.LayoutParams(px(36), px(36)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(px(14), 0, px(8), 0);
        text.addView(label(title, 16, ink, true));
        TextView s = label(sub, 13, muted, false);
        text.addView(s);
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(label("›", 22, muted, false));
        r.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class).putExtra("page", page)));
        return s;
    }

    /** A box to try the keyboard in. */
    private void tryIt() {
        EditText test = new EditText(this);
        test.setHint("Try it here…");
        test.setHintTextColor(muted);
        test.setTextColor(ink);
        test.setTextSize(16);
        test.setMinLines(3);
        test.setGravity(Gravity.TOP);
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        test.setBackground(rounded(surface, 16, line));
        test.setPadding(px(16), px(14), px(16), px(14));
        root.addView(test, matchWrap(page() == null ? 12 : 28));
    }

    private void header() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        h.addView(icon, new LinearLayout.LayoutParams(px(52), px(52)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(px(14), 0, 0, 0);
        TextView title = label("Skimmer", 26, ink, true);
        title.setPadding(0, 0, 0, 0);
        names.addView(title);
        String version = "";
        try {
            version = "Version " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}
        TextView v = label(version, 13, muted, false);
        v.setPadding(0, 0, 0, 0);
        names.addView(v);
        h.addView(names);
        root.addView(h);
        TextView tag = label("Tap close to the letters and flick to space, delete and correct. With every emoji up to Unicode 18.", 15, muted, false);
        tag.setPadding(0, px(12), 0, 0);
        root.addView(tag);
    }

    private void refreshDictionary() {
        if (dictList == null) return;
        dictList.removeAllViews();
        final Set<String> words = prefs.userWords();
        if (words.isEmpty()) {
            LinearLayout r = row(dictList);
            r.addView(label("No words yet.", 14, muted, false));
            return;
        }
        ArrayList<String> sorted = new ArrayList<>(words);
        Collections.sort(sorted);
        for (final String w : sorted) {
            LinearLayout r = row(dictList);
            r.addView(label(w, 15, ink, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView rm = label("Remove", 14, danger, true);
            rm.setPadding(px(12), px(6), 0, px(6));
            rm.setOnClickListener(v -> {
                Set<String> s = prefs.userWords();
                s.remove(w);
                prefs.setUserWords(s);
                refreshDictionary();
            });
            r.addView(rm);
        }
    }

    private void updateStatus() {
        if (statusCard == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean enabled = false;
        if (imm != null) {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) enabled = true;
            }
        }
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = current != null && current.startsWith(getPackageName());
        statusTitle.setText(selected ? "✓  Skimmer is ready" : enabled ? "Almost there" : "Get started");
        statusText.setText(selected ? "It's on and selected. Try it below."
            : enabled ? "Skimmer is on. Now switch to it." : "Two quick steps to start typing with Skimmer.");
        statusTitle.setTextColor(selected ? good : enabled ? warn : ink);
        statusCard.setBackground(rounded(selected ? goodSoft : enabled ? warnSoft : surface, 16, selected || enabled ? 0 : line));
        enableRow.setVisibility(enabled ? View.GONE : View.VISIBLE);
        pickRow.setVisibility(selected ? View.GONE : View.VISIBLE);
    }

    // Small builders.

    private interface IntSink { void set(int v); }

    private int px(float d) {
        return (int) (d * dp);
    }

    private GradientDrawable rounded(int fill, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusDp * dp);
        if (stroke != 0) g.setStroke(px(1), stroke);
        return g;
    }

    /** A white rounded group of rows. */
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(surface, 16, line));
        c.setClipToOutline(true);
        return c;
    }

    /** A row in a card, with a line above it unless it's the first. */
    private LinearLayout row(LinearLayout parent) {
        if (parent.getChildCount() > 0) parent.addView(divider());
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        r.setMinimumHeight(px(52));
        parent.addView(r, matchWrap(0));
        return r;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        lp.leftMargin = px(16);
        d.setLayoutParams(lp);
        return d;
    }

    /** A numbered step: tap it to do it. */
    private View actionRow(LinearLayout parent, String n, String title, String sub, View.OnClickListener click) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        View d = divider();
        wrap.addView(d);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        TextView num = label(n, 14, Color.WHITE, true);
        num.setGravity(Gravity.CENTER);
        num.setPadding(0, 0, 0, 0);
        GradientDrawable o = new GradientDrawable();
        o.setShape(GradientDrawable.OVAL);
        o.setColor(accent);
        num.setBackground(o);
        r.addView(num, new LinearLayout.LayoutParams(px(28), px(28)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(px(14), 0, px(8), 0);
        text.addView(label(title, 15, ink, true));
        text.addView(label(sub, 13, muted, false));
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(label("›", 22, muted, false));
        r.setOnClickListener(click);
        wrap.addView(r);
        parent.addView(wrap, matchWrap(0));
        return wrap;
    }

    /** Tiles for fonts from..to-1, each name shown in its own font. */
    private void fontRow(LinearLayout parent, String title, int from, int to) {
        TextView t0 = label(title, 13, muted, false);
        t0.setPadding(px(6), px(6), 0, px(2));
        parent.addView(t0);
        // A plain row of four equal cells, so a short row's tiles are as wide as a full one's.
        LinearLayout grid = new LinearLayout(this);
        for (int i = from; i < from + 4; i++) {
            final int idx = i;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(46), 1);
            lp.setMargins(px(4), px(4), px(4), px(4));
            if (i >= to) {
                grid.addView(new View(this), lp);
                continue;
            }
            boolean on = prefs.font() == i;
            TextView t = new TextView(this);
            t.setText(Fonts.NAMES[i]);
            t.setTypeface(Fonts.get(this, i, false));
            t.setTextColor(on ? accent : ink);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            t.setMaxLines(1);
            t.setBackground(rounded(on ? accentSoft : surface, 12, on ? accent : line));
            t.setOnClickListener(v -> {
                prefs.sp.edit().putInt("font", idx).apply();
                recreate();
            });
            grid.addView(t, lp);
        }
        parent.addView(grid, matchWrap(0));
    }

    /** Buttons side by side, one chosen. */
    private LinearLayout segmented(String[] names, int chosen, IntSink sink) {
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(rounded(page, 12, 0));
        seg.setPadding(px(3), px(3), px(3), px(3));
        final TextView[] items = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = label(names[i], 14, ink, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, px(8), 0, px(8));
            t.setOnClickListener(v -> {
                for (int j = 0; j < items.length; j++) styleSegment(items[j], j == idx);
                sink.set(idx);
            });
            items[i] = t;
            styleSegment(t, i == chosen);
            seg.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return seg;
    }

    private void styleSegment(TextView t, boolean on) {
        t.setBackground(on ? rounded(surface, 10, line) : null);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setTextColor(on ? accent : muted);
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, px(2), 0, px(2));
        return t;
    }

    private void section(String s) {
        TextView t = label(s.toUpperCase(), 12, muted, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(px(8), px(28), 0, px(8));
        root.addView(t);
    }

    private LinearLayout.LayoutParams matchWrap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(topDp);
        return lp;
    }

    private void toggleIn(LinearLayout parent, String text, String sub, final String key, boolean value) {
        LinearLayout r = row(parent);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(label(text, 15, ink, false));
        if (sub != null) words.addView(label(sub, 13, muted, false));
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Switch s = new Switch(this);
        s.setChecked(value);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{accent, 0xFFF4F4F6}));
        s.setTrackTintList(new ColorStateList(states, new int[]{accent, muted}));
        s.setOnCheckedChangeListener((CompoundButton b, boolean on) -> prefs.sp.edit().putBoolean(key, on).apply());
        r.addView(s);
        r.setOnClickListener(v -> s.toggle());
    }

    private void slider(LinearLayout parent, String text, final int min, int max, int value, final String unit, final IntSink sink) {
        LinearLayout r = row(parent);
        r.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.addView(label(text, 15, ink, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final TextView val = label(value + unit, 15, accent, true);
        top.addView(val);
        r.addView(top, matchWrap(0));
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(line));
        bar.setPadding(px(4), px(8), px(4), px(4));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                val.setText((p + min) + unit);
                if (user) sink.set(p + min);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        r.addView(bar, matchWrap(0));
    }
}
