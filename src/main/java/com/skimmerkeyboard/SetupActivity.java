package com.skimmerkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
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
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Set;

/** Setup and settings: turn the keyboard on, try it, choose a theme and options. */
public class SetupActivity extends Activity {
    private static final int INK = 0xFF322659, MUTED = 0xFF6B6B7B, ACCENT = 0xFF4DB6AC, PAGE = 0xFFEEF0F4;
    private Prefs prefs;
    private LinearLayout root;
    private TextView status;
    private float dp;
    private LinearLayout dictList;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        dp = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAGE);
        scroll.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        root.setPadding(pad, pad, pad, pad * 2);
        scroll.addView(root);
        setContentView(scroll);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        refreshDictionary();
    }

    private void build() {
        TextView title = label("Skimmer", 28, INK, true);
        root.addView(title);
        root.addView(label("Tap close to the letters and flick to space, delete and correct. With every emoji up to Unicode 18.", 15, MUTED, false));

        section("Get started");
        status = label("", 15, INK, false);
        root.addView(status);
        Button enable = button("1. Turn on Skimmer");
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        root.addView(enable);
        Button pick = button("2. Switch to Skimmer");
        pick.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        root.addView(pick);
        EditText test = new EditText(this);
        test.setHint("3. Try it here");
        test.setMinLines(3);
        test.setGravity(Gravity.TOP);
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        test.setBackground(card());
        int p = (int) (12 * dp);
        test.setPadding(p, p, p, p);
        root.addView(test, matchWrap(8));

        section("Gestures");
        String[] gestures = {
            "Flick right: space (the highlighted correction is used)",
            "Flick right twice: full stop. Flick down to change it to , ? ! and more",
            "Flick right and hold: new line, or send/search",
            "Flick left: delete a word. Hold to keep deleting",
            "Flick down / up: next / previous suggestion",
            "Flick up after a correction: undo it. Again: add the word to your dictionary",
            "Two fingers up: capital letter. Hold: caps lock",
            "Two fingers down: hide the keyboard. Two-finger tap: numbers and symbols",
            "Flick down and hold: hide the space bar. Flick up and hold: bring it back",
            "Hold an emoji with skin tones to choose one",
            "Swipe the emoji sideways to change category",
            "Hold a letter for the number or symbol in its corner (top row: 1–0). Keep holding and slide to pick another",
        };
        for (String g : gestures) root.addView(label("•  " + g, 14, INK, false));

        section("Theme");
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        for (int i = 0; i < Themes.ALL.length; i++) {
            final int idx = i;
            Themes.Theme t = Themes.ALL[i];
            TextView sw = new TextView(this);
            sw.setText(t.name);
            sw.setTextColor(t.letters | 0xFF000000);
            sw.setGravity(Gravity.CENTER);
            sw.setTextSize(13);
            GradientDrawable g = t.background.length > 1
                ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, t.background)
                : new GradientDrawable();
            if (t.background.length == 1) g.setColor(t.background[0]);
            g.setCornerRadius(8 * dp);
            g.setStroke((int) ((prefs.theme() == i ? 3 : 1) * dp), prefs.theme() == i ? ACCENT : 0xFFBBBBBB);
            sw.setBackground(g);
            sw.setMaxLines(2);
            sw.setPadding((int) (8 * dp), 0, (int) (8 * dp), 0);
            sw.setLineSpacing(0, 0.9f);
            // Aligned as boxes, not by their text, so a two-line name stays in line with its row.
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, GridLayout.FILL), GridLayout.spec(GridLayout.UNDEFINED));
            lp.width = (int) (100 * dp);
            lp.height = (int) (46 * dp);
            lp.setMargins((int) (4 * dp), (int) (4 * dp), (int) (4 * dp), (int) (4 * dp));
            sw.setOnClickListener(v -> {
                prefs.sp.edit().putString("theme_name", Themes.ALL[idx].name).apply();
                recreate();
            });
            grid.addView(sw, lp);
        }
        root.addView(grid);

        section("Font");
        fontRow("Sans serif", 0, Fonts.FIRST_SERIF);
        fontRow("Serif", Fonts.FIRST_SERIF, Fonts.NAMES.length);

        section("Keyboard");
        RadioGroup sizes = new RadioGroup(this);
        sizes.setOrientation(RadioGroup.HORIZONTAL);
        for (int i = 0; i < Prefs.SIZE_NAMES.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(Prefs.SIZE_NAMES[i]);
            rb.setId(1000 + i);
            sizes.addView(rb);
        }
        sizes.check(1000 + prefs.size());
        sizes.setOnCheckedChangeListener((g, id) -> prefs.sp.edit().putInt("size", id - 1000).apply());
        root.addView(sizes);
        slider("Flick length needed", 50, 200, (int) (prefs.swipeFactor() * 100), "%", v -> prefs.sp.edit().putFloat("swipe_factor", v / 100f).apply());
        slider("Hold time", 100, 600, prefs.holdMs(), " ms", v -> prefs.sp.edit().putInt("hold_ms", v).apply());
        toggle("Correct words automatically", "autocorrect", prefs.autocorrect());
        toggle("Keep single letters as typed (G stays G)", "keep_single", prefs.keepSingle());
        toggle("Capitalise new sentences", "autocap", prefs.autocap());
        toggle("Number row", "number_row", prefs.numberRow());
        toggle("Two-finger gestures (shift, hide keyboard, symbols)", "two_finger", prefs.twoFinger());
        toggle("Flick down and hold hides the space bar", "hold_space", prefs.holdSpace());
        toggle("Rainbow letters", "rainbow", prefs.rainbow());
        toggle("Invisible keyboard (hide the letters)", "invisible", prefs.invisible());
        toggle("Vibrate on keys", "vibrate", prefs.vibrate());
        toggle("Key sounds", "sound", prefs.sound());
        toggle("Learn from my typing (words you use most are preferred)", "learn", prefs.learn());
        Button forget = button("Forget what it learned");
        forget.setOnClickListener(v -> {
            prefs.sp.edit().remove("tap_offsets").putString("learned", "").apply();
            android.widget.Toast.makeText(this, "Learned words forgotten", android.widget.Toast.LENGTH_SHORT).show();
        });
        root.addView(forget);

        section("Your dictionary");
        dictList = new LinearLayout(this);
        dictList.setOrientation(LinearLayout.VERTICAL);
        root.addView(dictList);

        section("About");
        root.addView(label("Emoji: the full Unicode 18.0 list (1,923 emoji). Your phone's own emoji are used where it has them; "
            + "newer ones show with Twemoji pictures (CC-BY 4.0, Twitter/X and contributors).", 13, MUTED, false));
        root.addView(label("English dictionary: 82,765 words and 242,342 word pairs (SymSpell frequency lists, MIT).", 13, MUTED, false));
        root.addView(label("Fonts: Inter, Nunito, Work Sans, Literata, EB Garamond and Fraunces (SIL Open Font License).", 13, MUTED, false));
    }

    private void refreshDictionary() {
        if (dictList == null) return;
        dictList.removeAllViews();
        final Set<String> words = prefs.userWords();
        if (words.isEmpty()) {
            dictList.addView(label("Flick up twice after a word to add it.", 14, MUTED, false));
            return;
        }
        for (final String w : new ArrayList<>(words)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = label(w, 15, INK, false);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button rm = new Button(this);
            rm.setText("Remove");
            rm.setOnClickListener(v -> {
                Set<String> s = prefs.userWords();
                s.remove(w);
                prefs.setUserWords(s);
                refreshDictionary();
            });
            row.addView(rm);
            dictList.addView(row);
        }
    }

    private void updateStatus() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean enabled = false;
        if (imm != null) {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) enabled = true;
            }
        }
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = current != null && current.startsWith(getPackageName());
        status.setText(selected ? "✅ Skimmer is on and selected."
            : enabled ? "Step 1 done. Now switch to it (step 2)." : "Turn the keyboard on in your phone's settings (step 1).");
    }

    // Small builders.

    private interface IntSink { void set(int v); }

    /** Tiles for fonts from..to-1, each name shown in its own font. */
    private void fontRow(String title, int from, int to) {
        root.addView(label(title, 13, MUTED, false));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        for (int i = from; i < to; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(Fonts.NAMES[i]);
            t.setTypeface(Fonts.get(this, i, false));
            t.setTextColor(INK);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            t.setMaxLines(1);
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFFFFFFFF);
            g.setCornerRadius(8 * dp);
            g.setStroke((int) ((prefs.font() == i ? 3 : 1) * dp), prefs.font() == i ? ACCENT : 0xFFBBBBBB);
            t.setBackground(g);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = (int) (46 * dp);
            lp.setMargins((int) (4 * dp), (int) (4 * dp), (int) (4 * dp), (int) (4 * dp));
            t.setOnClickListener(v -> {
                prefs.sp.edit().putInt("font", idx).apply();
                recreate();
            });
            grid.addView(t, lp);
        }
        // Empty cells keep a short row's tiles the same width as a full one.
        for (int i = to - from; i < 4; i++) {
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            grid.addView(new android.view.View(this), lp);
        }
        root.addView(grid, matchWrap(0));
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, (int) (3 * dp), 0, (int) (3 * dp));
        return t;
    }

    private void section(String s) {
        TextView t = label(s, 18, INK, true);
        t.setPadding(0, (int) (22 * dp), 0, (int) (6 * dp));
        root.addView(t);
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(INK);
        g.setCornerRadius(12 * dp);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = matchWrap(8);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable card() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(12 * dp);
        g.setStroke((int) dp, 0xFFDCDCDC);
        return g;
    }

    private LinearLayout.LayoutParams matchWrap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (topDp * dp);
        return lp;
    }

    private void toggle(String text, final String key, boolean value) {
        Switch s = new Switch(this);
        s.setText(text);
        s.setTextSize(15);
        s.setTextColor(INK);
        s.setChecked(value);
        s.setPadding(0, (int) (6 * dp), 0, (int) (6 * dp));
        s.setOnCheckedChangeListener((CompoundButton b, boolean on) -> prefs.sp.edit().putBoolean(key, on).apply());
        root.addView(s);
    }

    private void slider(String text, final int min, int max, int value, final String unit, final IntSink sink) {
        final TextView t = label(text + ": " + value + unit, 15, INK, false);
        root.addView(t);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                t.setText(text + ": " + (p + min) + unit);
                if (user) sink.set(p + min);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(bar);
    }
}
