package com.skimmerkeyboard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import java.util.Set;

/** The keyboard service the phone talks to. */
public class SkimmerIme extends InputMethodService implements KeyboardView.Host, Composer.Host,
    SharedPreferences.OnSharedPreferenceChangeListener {
    private Prefs prefs;
    private Engine engine;
    private Emoji emoji;
    private Composer composer;
    private KeyboardView view;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        engine = new Engine();
        emoji = new Emoji(getAssets());
        composer = new Composer(engine, this, prefs.userWords());
        prefs.sp.registerOnSharedPreferenceChangeListener(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    engine.load(getAssets().open("words_en.txt"), prefs.userWords());
                    engine.setLearned(prefs.learned());
                    engine.setTapOffsets(prefs.sp.getString("tap_offsets", null));
                    emoji.load();
                    engine.loadPairs(getAssets().open("word_pairs_en.txt.gz"));
                } catch (Exception ignored) {
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (view != null) view.invalidate();
                    }
                });
            }
        }, "skimmer-load").start();
    }

    @Override
    public void onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }

    @Override
    public View onCreateInputView() {
        view = new KeyboardView(this, this);
        return view;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        composer.userWords = prefs.userWords();
        composer.configure(info, prefs);
        if (view != null) {
            int cls = info.inputType & InputType.TYPE_MASK_CLASS;
            boolean numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE
                || cls == InputType.TYPE_CLASS_DATETIME;
            view.mode = numeric ? KeyboardView.Mode.SYMBOLS0 : KeyboardView.Mode.LETTERS;
            view.applyPrefs();
        }
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.finishComposingText();
        composer.reset();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        // Reports of our own edits arrive late when typing fast; only a move someone else made ends the word.
        if (composer.selectionChanged(oldSelStart, oldSelEnd, newSelStart, newSelEnd)) {
            if (!composer.taps.isEmpty()) composer.dropWord();
            composer.forgetCycles();
            composer.autoShift();
            if (view != null) view.invalidate();
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        // "Forget what it learned" in the settings clears the saved list.
        if ("learned".equals(key) && prefs.learned().isEmpty()) {
            main.removeCallbacks(saveLearned);
            engine.forgetLearned();
        }
        if ("learned".equals(key) || "tap_offsets".equals(key)) return;
        if (view != null) view.applyPrefs();
    }

    private final Runnable saveLearned = new Runnable() {
        @Override
        public void run() {
            prefs.setLearned(engine.learnedCounts());
            prefs.sp.edit().putString("tap_offsets", engine.tapOffsets()).apply();
        }
    };

    @Override
    public boolean learning() {
        return prefs.learn();
    }

    /** Saved a few seconds after typing stops, not after every word. */
    @Override
    public void learnedChanged() {
        main.removeCallbacks(saveLearned);
        main.postDelayed(saveLearned, 3000);
    }

    // Hosts.

    @Override
    public InputConnection ic() {
        return getCurrentInputConnection();
    }

    @Override
    public void userWordsChanged(Set<String> words) {
        prefs.setUserWords(words);
    }

    @Override
    public Composer composer() {
        return composer;
    }

    @Override
    public Emoji emoji() {
        return emoji;
    }

    @Override
    public Prefs prefs() {
        return prefs;
    }

    /** Flick right and hold: Enter, or the field's action (send, search). */
    @Override
    public void enter() {
        composer.prepareEnter();
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null) return;
        int action = ei == null ? 0 : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noAction = ei != null && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        boolean multi = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if (!multi && !noAction && action > EditorInfo.IME_ACTION_NONE) {
            ic.performEditorAction(action);
            composer.unknownEdit();
        } else if (multi) {
            composer.newLine();
        } else {
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
            composer.unknownEdit();
        }
        composer.autoShift();
    }

    @Override
    public void hideKeyboard() {
        requestHideSelf(0);
    }

    @Override
    public void openSettings() {
        Intent i = new Intent(this, SetupActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    @Override
    public void feedback(View v) {
        if (prefs.vibrate()) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (prefs.sound()) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) am.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.5f);
        }
    }
}
