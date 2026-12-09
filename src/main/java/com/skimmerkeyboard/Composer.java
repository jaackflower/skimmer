package com.skimmerkeyboard;

import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** What each tap and flick does to the text in the app being typed in (see GUIDE.md). */
final class Composer {
    /** Offered by flick-right-twice, cycled with flick down / up. */
    static final String[] PUNCTUATION = {".", ",", "?", "!", ":", ";", "'", "\""};

    /** Punctuation that another space repeats ("!!!", "...", "??"). */
    static final String REPEATS = ".,?!:;";

    enum Shift { OFF, ONCE, LOCK }

    interface Host {
        InputConnection ic();
        void userWordsChanged(Set<String> words);
        boolean learning();
        void learnedChanged();
    }

    private final Engine engine;
    private final Host host;
    final ArrayList<Engine.Tap> taps = new ArrayList<>();
    private List<String> live = Collections.emptyList();
    int selected;
    Shift shift = Shift.OFF;
    boolean autocorrect = true, autocap = true, suggestions = true, direct = false, keepSingle = true;
    private int inputType;
    Set<String> userWords;

    /** The last finished word and its taps, learned from once the next word is finished (unless it was undone). */
    private ArrayList<Engine.Tap> pendingTaps;
    private String pendingWord;

    private List<String> lastOptions;
    private int lastIndex;
    private String lastRaw, lastCommitted;

    /** A finished word with the suggestions it had, so they come back when the words after it are deleted. */
    private static final class Finished {
        String text;
        final List<String> options;
        int index;
        final String raw;

        Finished(String text, List<String> options, int index, String raw) {
            this.text = text;
            this.options = options;
            this.index = index;
            this.raw = raw;
        }
    }

    private final ArrayList<Finished> history = new ArrayList<>();
    private Finished current;
    static final int HISTORY = 30;
    private int punctIndex = -1;
    long lastEdit;

    /**
     * Fast typing: the app reports cursor moves late, often after the next letters were typed. So the text before the
     * cursor (without the word being typed) is kept here, and where the cursor should be after our own edits, so a late
     * report of our own edit is never mistaken for the person moving the cursor.
     */
    private final StringBuilder before = new StringBuilder();
    private boolean beforeKnown, beforeCut;
    private String composing = "";
    int expStart = -1, expEnd = -1;
    static final int MIRROR = 512;

    Composer(Engine engine, Host host, Set<String> userWords) {
        this.engine = engine;
        this.host = host;
        this.userWords = userWords;
    }

    void configure(EditorInfo info, Prefs p) {
        inputType = info == null ? 0 : info.inputType;
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        int var = inputType & InputType.TYPE_MASK_VARIATION;
        boolean password = cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
            || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        boolean address = var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || var == InputType.TYPE_TEXT_VARIATION_URI
            || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
        // Chat apps (Instagram DMs) often ask for no suggestions on their message box; like other keyboards, still
        // correct where it is clearly prose, and keep the request for things like usernames and codes.
        boolean prose = var == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE || var == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
            || (inputType & (InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)) != 0;
        boolean noSuggest = (inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0 && !prose;
        direct = password || cls != InputType.TYPE_CLASS_TEXT;
        suggestions = !direct;
        autocorrect = p.autocorrect() && !address && !noSuggest;
        autocap = p.autocap() && !address && !password;
        keepSingle = p.keepSingle();
        expStart = info == null ? -1 : info.initialSelStart;
        expEnd = info == null ? -1 : info.initialSelEnd;
        reset();
    }

    private InputConnection ic() {
        InputConnection ic = host.ic();
        lastEdit = SystemClock.uptimeMillis();
        return ic;
    }

    // ------------------------------------------------------------------ the text before the cursor

    /** Something we can't follow changed the text: read it again from the app next time it's needed. */
    void forgetText() {
        beforeKnown = false;
        before.setLength(0);
    }

    /** Up to n characters before the cursor, not counting the word being typed. */
    private String textBefore(int n) {
        if (!beforeKnown || (beforeCut && before.length() < n)) {
            InputConnection ic = host.ic();
            before.setLength(0);
            beforeKnown = false;
            if (ic == null) return "";
            CharSequence cs = ic.getTextBeforeCursor(MIRROR + composing.length(), 0);
            if (cs == null) return "";
            String t = cs.toString();
            beforeCut = t.length() >= MIRROR + composing.length();
            if (composing.length() > 0) t = t.substring(0, Math.max(0, t.length() - composing.length()));
            before.append(t);
            beforeKnown = true;
        }
        return before.substring(Math.max(0, before.length() - n));
    }

    private void expectMove(int delta) {
        if (expStart < 0) return;
        expStart = Math.max(0, expStart + delta);
        expEnd = expStart;
    }

    /** Replaces the word being typed (or the selection) with text and leaves nothing being composed. */
    private void commit(InputConnection ic, String text) {
        ic.commitText(text, 1);
        if (expStart >= 0 && expEnd != expStart && composing.isEmpty()) expEnd = expStart;
        expectMove(text.length() - composing.length());
        composing = "";
        if (beforeKnown) {
            before.append(text);
            if (before.length() > 2 * MIRROR) {
                before.delete(0, before.length() - MIRROR);
                beforeCut = true;
            }
        }
    }

    private void compose(InputConnection ic, String text) {
        ic.setComposingText(text, 1);
        if (expStart >= 0 && expEnd != expStart && composing.isEmpty()) expEnd = expStart;
        expectMove(text.length() - composing.length());
        composing = text;
    }

    /** Leaves the word being typed in the text as it is. */
    private void finishComposing(InputConnection ic) {
        ic.finishComposingText();
        if (beforeKnown) before.append(composing);
        composing = "";
    }

    private void deleteBefore(InputConnection ic, int n) {
        if (n <= 0) return;
        ic.deleteSurroundingText(n, 0);
        expectMove(-n);
        if (beforeKnown) {
            if (before.length() >= n) before.setLength(before.length() - n);
            else forgetText();
        }
    }

    /**
     * The app moved the cursor. True when someone else did it (a tap in the text, the app clearing the field), false
     * when it is a report of our own edits, including late reports of edits that have since been followed by more.
     */
    boolean selectionChanged(int oldS, int oldE, int newS, int newE) {
        boolean external;
        if (expStart < 0) {
            external = SystemClock.uptimeMillis() - lastEdit >= 400;
        } else if (newS == expStart && newE == expEnd) {
            external = false;
        } else if (oldS == expStart && oldE == expEnd) {
            // We were up to date and the cursor moved to somewhere we didn't send it.
            external = true;
        } else {
            // A late report: it is ours when the cursor sits between where it was and where we expect it.
            external = !(newS == newE && (long) (newS - oldS) * (expStart - newS) >= 0
                && (long) (newE - oldE) * (expEnd - newE) >= 0);
        }
        if (external) {
            history.clear();
            expStart = newS;
            expEnd = newE;
            forgetText();
        }
        return external;
    }

    /** The person moved the cursor while a word was being typed: leave the word as it is and start afresh. */
    void dropWord() {
        history.clear();
        InputConnection ic = host.ic();
        if (ic != null && !composing.isEmpty()) ic.finishComposingText();
        composing = "";
        taps.clear();
        live = Collections.<String>emptyList();
        selected = 0;
        forgetText();
    }

    String rawWord() {
        StringBuilder b = new StringBuilder();
        for (Engine.Tap t : taps) b.append(t.ch);
        return b.toString();
    }

    List<String> options() {
        if (taps.isEmpty()) return lastOptions != null ? lastOptions : Collections.<String>emptyList();
        String raw = rawWord();
        ArrayList<String> out = new ArrayList<>();
        for (String w : live) out.add(Engine.matchCase(w, taps));
        if (!autocorrect || keepSingle && taps.size() == 1) {
            // A single letter stays as tapped (a lone "i" is still "I").
            String keep = autocorrect && raw.equals("i") ? "I" : raw;
            out.remove(keep);
            out.add(0, keep);
        } else {
            boolean has = false;
            for (String o : out) has |= o.equalsIgnoreCase(raw);
            if (!has) out.add(raw);
        }
        return out;
    }

    int highlighted() {
        if (!taps.isEmpty()) return selected;
        return lastOptions != null ? lastIndex : -1;
    }

    private void refresh() {
        boolean letters = true;
        for (Engine.Tap t : taps) letters &= Character.isLetter(t.ch);
        live = suggestions && letters ? engine.suggest(taps, previousWord()) : Collections.<String>emptyList();
        selected = 0;
    }

    /** The word before the one being typed, if only spaces are between them (not after a full stop or comma). */
    private String previousWord() {
        String t = textBefore(48);
        int end = t.length();
        while (end > 0 && t.charAt(end - 1) == ' ') end--;
        if (end == t.length() || end == 0) return null;
        int start = end;
        while (start > 0 && (Character.isLetter(t.charAt(start - 1)) || t.charAt(start - 1) == '\'')) start--;
        return start < end && (start == 0 || Character.isWhitespace(t.charAt(start - 1))) ? t.substring(start, end) : null;
    }

    /** The finished word stood (the next one came, or typing moved on): learn where its taps landed. */
    private void learnPendingTaps() {
        if (pendingWord != null && host.learning() && engine.ready) {
            engine.learnTaps(pendingTaps, pendingWord);
            host.learnedChanged();
        }
        pendingWord = null;
        pendingTaps = null;
    }

    void reset() {
        learnPendingTaps();
        history.clear();
        composing = "";
        forgetText();
        taps.clear();
        live = Collections.emptyList();
        selected = 0;
        forgetCycles();
        autoShift();
    }

    /**
     * After a delete: when the cursor is back right after an earlier finished word (with or without its space), bring
     * back that word's suggestions so it can still be changed with a flick down/up or a tap in the bar.
     */
    private void restorePrevious() {
        if (!taps.isEmpty() || direct) return;
        for (int i = history.size() - 1; i >= 0; i--) {
            Finished f = history.get(i);
            String bare = f.text.endsWith(" ") ? f.text.substring(0, f.text.length() - 1) : f.text;
            String text = null;
            if (textBefore(f.text.length()).equals(f.text)) text = f.text;
            else if (f.text.endsWith(" ") && bare.length() > 0 && textBefore(bare.length()).equals(bare) && isAfterBare(bare)) text = bare;
            if (text == null) continue;
            // Words after it are gone.
            while (history.size() > i + 1) history.remove(history.size() - 1);
            f.text = text;
            current = f;
            lastOptions = f.options;
            lastIndex = f.index;
            lastRaw = f.raw;
            lastCommitted = text;
            punctIndex = -1;
            return;
        }
    }

    /** The text ends with the word itself (its space deleted), not with a longer word that ends the same way. */
    private boolean isAfterBare(String bare) {
        String b = textBefore(bare.length() + 1);
        return b.length() == bare.length() || !Character.isLetterOrDigit(b.charAt(0)) && b.charAt(0) != '\'';
    }

    void forgetCycles() {
        current = null;
        lastOptions = null;
        lastCommitted = null;
        punctIndex = -1;
    }

    void tapLetter(char ch, float x, float y) {
        if (shift != Shift.OFF) ch = Character.toUpperCase(ch);
        if (shift == Shift.ONCE) shift = Shift.OFF;
        InputConnection ic = ic();
        if (ic == null) return;
        if (direct) {
            commit(ic, String.valueOf(ch));
            return;
        }
        forgetCycles();
        taps.add(new Engine.Tap(ch, x, y));
        refresh();
        compose(ic, rawWord());
    }

    private void commitWord(String trailing) {
        List<String> opts = options();
        String raw = rawWord();
        int idx = Math.min(selected, Math.max(0, opts.size() - 1));
        String chosen = opts.isEmpty() ? raw : opts.get(idx);
        String text = chosen + trailing;
        InputConnection ic = ic();
        if (ic != null) commit(ic, text);
        lastOptions = new ArrayList<>(opts);
        lastIndex = idx;
        lastRaw = raw;
        lastCommitted = text;
        current = new Finished(text, lastOptions, idx, raw);
        history.add(current);
        if (history.size() > HISTORY) history.remove(0);
        learnWord(chosen, chosen.equalsIgnoreCase(raw));
        learnPendingTaps();
        pendingTaps = new ArrayList<>(taps);
        pendingWord = chosen;
        taps.clear();
        live = Collections.emptyList();
        selected = 0;
    }

    private static boolean isWordEnd(char c) {
        return !Character.isWhitespace(c) && ".,?!:;\"".indexOf(c) < 0;
    }

    /** Flick right: space with the highlighted correction; twice: punctuation. */
    String flickRight() {
        if (!taps.isEmpty()) {
            punctIndex = -1;
            commitWord(" ");
            autoShift();
            return "Space";
        }
        InputConnection ic = ic();
        if (ic == null) return "";
        String b = textBefore(2);
        if (b.length() == 2 && b.charAt(1) == ' ' && REPEATS.indexOf(b.charAt(0)) >= 0) {
            // Another space straight after punctuation repeats it: "! " -> "!! " -> "!!! ".
            ic.beginBatchEdit();
            deleteBefore(ic, 1);
            commit(ic, b.charAt(0) + " ");
            ic.endBatchEdit();
            lastOptions = null;
            lastCommitted = null;
            autoShift();
            return "More " + b.charAt(0);
        }
        if (punctIndex < 0 && b.length() == 2 && b.charAt(1) == ' ' && isWordEnd(b.charAt(0))) {
            ic.beginBatchEdit();
            deleteBefore(ic, 1);
            commit(ic, ". ");
            ic.endBatchEdit();
            lastOptions = null;
            lastCommitted = null;
            punctIndex = 0;
            autoShift();
            return "Full stop";
        }
        forgetCycles();
        commit(ic, " ");
        return "Space";
    }

    /** Flick left: delete a word; on the symbols keyboard one character. */
    String flickLeft(boolean symbolsKeyboard) {
        // Deleting the finished word means it was wrong; deleting the one being typed says nothing about it.
        if (taps.isEmpty()) pendingWord = null;
        forgetCycles();
        InputConnection ic = ic();
        if (ic == null) return "";
        if (symbolsKeyboard || direct) {
            backspace();
            return "Delete";
        }
        if (!taps.isEmpty()) {
            taps.clear();
            refresh();
            commit(ic, "");
            restorePrevious();
            return "Delete word";
        }
        int n = wordDeleteLength(textBefore(200));
        deleteBefore(ic, n);
        autoShift();
        restorePrevious();
        return "Delete";
    }

    static int wordDeleteLength(String s) {
        int end = s.length();
        int cut = end;
        while (cut > 0 && (s.charAt(cut - 1) == ' ' || s.charAt(cut - 1) == '\n')) cut--;
        if (cut == 0) cut = end;
        if (cut == 0) return 0;
        android.icu.text.BreakIterator bi = android.icu.text.BreakIterator.getCharacterInstance();
        bi.setText(s.substring(0, cut));
        int last = bi.last();
        int prev = bi.previous();
        if (prev == android.icu.text.BreakIterator.DONE) prev = 0;
        if (wordish(s.substring(prev, last))) {
            int start = prev;
            while (true) {
                int p = bi.previous();
                if (p == android.icu.text.BreakIterator.DONE || !wordish(s.substring(p, start))) break;
                start = p;
            }
            return end - start;
        }
        return end - prev;
    }

    private static boolean wordish(String g) {
        if (g.isEmpty()) return false;
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '\'') return false;
        }
        return true;
    }

    /**
     * Learning from typing: every finished word counts towards being preferred in corrections. A new word kept as typed
     * a second time (a name, slang) joins the personal dictionary.
     */
    private void learnWord(String word, boolean keptAsTyped) {
        if (!host.learning() || !engine.ready || word.isEmpty()) return;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!Character.isLetter(c) && c != '\'') return;
        }
        int n = engine.learn(word);
        String key = word.toLowerCase();
        if (keptAsTyped && n >= 2 && key.matches("[a-z]+") && !engine.contains(key) && !userWords.contains(key)) {
            userWords.add(key);
            engine.addUserWord(word);
            host.userWordsChanged(userWords);
        }
        host.learnedChanged();
    }

    String flickDown() {
        return cycle(1);
    }

    /**
     * Flick up: the suggestion to the left. Going round past the first one to the far right (the word as typed) adds
     * that word to the personal dictionary.
     */
    String flickUp() {
        return cycle(-1);
    }

    private String cycle(int step) {
        if (!taps.isEmpty()) {
            List<String> opts = options();
            int n = Math.max(1, opts.size());
            boolean wrapped = step < 0 && selected == 0;
            selected = ((selected + step) % n + n) % n;
            if (wrapped && selected < opts.size()) {
                String added = addToDictionary(opts.get(selected));
                if (added != null) return added;
            }
            return step > 0 ? "Next suggestion" : "Previous suggestion";
        }
        InputConnection ic = ic();
        if (ic == null) return "";
        if (punctIndex >= 0) {
            String old = PUNCTUATION[punctIndex] + " ";
            if (!textBefore(old.length()).equals(old)) {
                punctIndex = -1;
                return "";
            }
            punctIndex = ((punctIndex + step) % PUNCTUATION.length + PUNCTUATION.length) % PUNCTUATION.length;
            ic.beginBatchEdit();
            deleteBefore(ic, old.length());
            commit(ic, PUNCTUATION[punctIndex] + " ");
            ic.endBatchEdit();
            String p = PUNCTUATION[punctIndex];
            if (p.equals(".") || p.equals("?") || p.equals("!")) autoShift();
            else if (shift == Shift.ONCE) shift = Shift.OFF;
            return "Punctuation";
        }
        if (lastOptions != null && !lastOptions.isEmpty()) {
            int n = lastOptions.size();
            boolean wrapped = step < 0 && lastIndex == 0;
            if (!replaceCommitted(((lastIndex + step) % n + n) % n)) return "";
            if (wrapped) {
                String added = addToDictionary(lastOptions.get(lastIndex));
                if (added != null) return added;
            }
            return step > 0 ? "Next suggestion" : "Previous suggestion";
        }
        return "";
    }

    /** Adds a word that isn't known yet to the personal dictionary; null when there was nothing to add. */
    private String addToDictionary(String word) {
        String key = word.toLowerCase();
        if (!engine.ready || !key.matches("[a-z]+") || engine.contains(key) || userWords.contains(key)) return null;
        userWords.add(key);
        engine.addUserWord(word);
        host.userWordsChanged(userWords);
        return "Added “" + word + "” to your dictionary";
    }

    private boolean replaceCommitted(int idx) {
        InputConnection ic = ic();
        if (ic == null || lastCommitted == null) return false;
        if (!textBefore(lastCommitted.length()).equals(lastCommitted)) {
            forgetCycles();
            return false;
        }
        String trailing = lastCommitted.endsWith(" ") ? " " : "";
        String old = lastOptions.get(lastIndex);
        String chosen = lastOptions.get(idx);
        String text = chosen + trailing;
        // The word that was there wasn't wanted: take back its use and count the new one instead, so a correction
        // that keeps being undone stops winning over the word as typed.
        if (engine.ready && host.learning() && !old.equals(chosen)) {
            engine.unlearn(old);
            learnWord(chosen, chosen.equalsIgnoreCase(lastRaw));
        }
        // Another suggestion picked for the last word: that's the one its taps were aiming for; when it's the word as
        // typed, the correction was wrong and its taps teach nothing.
        if (pendingWord != null) pendingWord = chosen.equalsIgnoreCase(lastRaw) && !old.equalsIgnoreCase(lastRaw) ? null : chosen;
        ic.beginBatchEdit();
        deleteBefore(ic, lastCommitted.length());
        commit(ic, text);
        ic.endBatchEdit();
        lastCommitted = text;
        lastIndex = idx;
        if (current != null) {
            current.text = text;
            current.index = idx;
        }
        return true;
    }

    void pick(int idx) {
        if (!taps.isEmpty()) {
            selected = idx;
            flickRight();
        } else if (lastOptions != null && idx < lastOptions.size()) {
            replaceCommitted(idx);
        }
    }

    /** Commit the word being typed before a new line or an editor action. */
    void prepareEnter() {
        if (!taps.isEmpty()) commitWord("");
        forgetCycles();
        InputConnection ic = ic();
        if (ic == null) return;
        if (textBefore(1).equals(" ")) deleteBefore(ic, 1);
    }

    /** A new line typed by the keyboard. */
    void newLine() {
        InputConnection ic = ic();
        if (ic != null) commit(ic, "\n");
    }

    /** Enter key events and editor actions: what they do to the text is up to the app. */
    void unknownEdit() {
        lastEdit = SystemClock.uptimeMillis();
        expStart = expEnd = -1;
        forgetText();
        // Ask where the cursor ended up; the app answers after carrying out the edit.
        InputConnection ic = host.ic();
        if (ic == null) return;
        ExtractedTextRequest req = new ExtractedTextRequest();
        req.hintMaxChars = 1;
        req.hintMaxLines = 1;
        ExtractedText et = ic.getExtractedText(req, 0);
        if (et != null && et.selectionStart >= 0) {
            expStart = et.startOffset + Math.min(et.selectionStart, et.selectionEnd);
            expEnd = et.startOffset + Math.max(et.selectionStart, et.selectionEnd);
        }
    }

    void backspace() {
        forgetCycles();
        InputConnection ic = ic();
        if (ic == null) return;
        if (!taps.isEmpty()) {
            taps.remove(taps.size() - 1);
            refresh();
            if (taps.isEmpty()) {
                commit(ic, "");
                restorePrevious();
            } else {
                compose(ic, rawWord());
            }
            return;
        }
        // A delete key event removes one whole character (an emoji can be several code units) or the selection.
        String b = expStart >= 0 && expStart == expEnd ? textBefore(16) : "";
        int n = 0;
        if (b.length() > 0) {
            android.icu.text.BreakIterator bi = android.icu.text.BreakIterator.getCharacterInstance();
            bi.setText(b);
            int last = bi.last(), prev = bi.previous();
            n = prev == android.icu.text.BreakIterator.DONE ? last : last - prev;
        }
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL));
        if (n > 0) {
            expectMove(-n);
            if (beforeKnown) before.setLength(Math.max(0, before.length() - n));
        } else if (b.isEmpty() && expStart >= 0 && expStart == expEnd && beforeKnown) {
            // Nothing before the cursor: the key does nothing.
        } else {
            unknownEdit();
        }
        autoShift();
        restorePrevious();
    }

    void insertText(String s) {
        if (!taps.isEmpty()) commitWord("");
        forgetCycles();
        InputConnection ic = ic();
        if (ic == null) return;
        boolean sentence = s.length() == 1 && ".,!?;:".contains(s) && !direct;
        ic.beginBatchEdit();
        if (sentence) {
            String b = textBefore(2);
            if (b.length() == 2 && b.charAt(1) == ' ' && !Character.isWhitespace(b.charAt(0))) deleteBefore(ic, 1);
        }
        commit(ic, sentence ? s + " " : s);
        ic.endBatchEdit();
        if (sentence && (s.equals(".") || s.equals("!") || s.equals("?"))) autoShift();
        else if (shift == Shift.ONCE) shift = Shift.OFF;
    }

    /** A number or symbol from holding a letter: digits, ' and - stay part of the word being typed. */
    void insertAlt(char c) {
        if (!direct && !taps.isEmpty() && (Character.isDigit(c) || c == '\'' || c == '-')) {
            InputConnection ic = ic();
            if (ic == null) return;
            forgetCycles();
            taps.add(new Engine.Tap(c, -10, -10));
            refresh();
            compose(ic, rawWord());
            return;
        }
        insertText(String.valueOf(c));
    }

    void insertEmoji(String e) {
        if (!taps.isEmpty()) commitWord(" ");
        forgetCycles();
        InputConnection ic = ic();
        if (ic != null) commit(ic, e);
        if (shift == Shift.ONCE) shift = Shift.OFF;
    }

    void toggleShift() {
        shift = shift == Shift.OFF ? Shift.ONCE : Shift.OFF;
    }

    void capsLock() {
        shift = shift == Shift.LOCK ? Shift.OFF : Shift.LOCK;
    }

    /** The word being typed (its best suggestion) or the one just finished, for emoji predictions. */
    String lastWord() {
        if (!taps.isEmpty()) {
            List<String> o = options();
            return o.isEmpty() ? rawWord() : o.get(Math.min(selected, o.size() - 1));
        }
        if (lastCommitted != null) return lastCommitted.trim();
        return null;
    }

    void autoShift() {
        if (shift == Shift.LOCK) return;
        if (!autocap) {
            if (shift == Shift.ONCE && taps.isEmpty()) shift = Shift.OFF;
            return;
        }
        if (host.ic() == null) return;
        String b = textBefore(64);
        int caps = TextUtils.getCapsMode(b, b.length(), TextUtils.CAP_MODE_SENTENCES);
        shift = caps != 0 ? Shift.ONCE : Shift.OFF;
    }
}
