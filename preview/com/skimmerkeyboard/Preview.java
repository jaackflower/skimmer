package com.skimmerkeyboard;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A computer preview of the phone keyboard: the same layout, theme, flicks and word correction (Engine), typing into a
 * text box above it. Click or press keys to tap; drag right for space, left to delete a word, down/up to change the
 * suggestion. With --screenshot FILE it types a sample sentence, saves a picture and exits.
 */
public final class Preview extends JPanel {
    static final int W = 432, TEXT_H = 170, BAR_H = 46, KEYS_H = 280;
    static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    static final float[] OFFSETS = {0f, 0f, 1.5f};
    static final float[] SIZES = {1f, Engine.MIDDLE_KEY, 1f};

    private final Engine engine = new Engine();
    private final Themes.Theme theme = Themes.ALL[1];
    private final StringBuilder text = new StringBuilder();
    private final ArrayList<Engine.Tap> taps = new ArrayList<>();
    private List<String> live = Collections.emptyList();
    private int selected;
    private boolean shift = true, afterSpace;
    private int pressX, pressY, dragX, dragY;
    private boolean pressing;

    Preview() {
        setPreferredSize(new Dimension(W, TEXT_H + BAR_H + KEYS_H));
        setFocusable(true);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                pressX = dragX = e.getX();
                pressY = dragY = e.getY();
                pressing = true;
                requestFocusInWindow();
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                dragX = e.getX();
                dragY = e.getY();
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                pressing = false;
                release(e.getX(), e.getY());
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_BACK_SPACE) backspace();
                else if (e.getKeyCode() == KeyEvent.VK_ENTER) enter();
                else if (e.getKeyCode() == KeyEvent.VK_LEFT) deleteWord();
                else if (e.getKeyCode() == KeyEvent.VK_DOWN) cycle(1);
                else if (e.getKeyCode() == KeyEvent.VK_UP) cycle(-1);
            }

            @Override
            public void keyTyped(KeyEvent e) {
                char c = e.getKeyChar();
                if (c == ' ') space();
                else if (Character.isLetter(c) && Engine.center(c) != null) {
                    float[] k = Engine.center(c);
                    tapLetter(Character.isUpperCase(c) ? c : Character.toLowerCase(c), k[0], k[1]);
                } else if (c >= 32 && c != 127) {
                    commitWord("");
                    text.append(c);
                }
                repaint();
            }
        });
    }

    // ------------------------------------------------------------------ typing

    private float keysTop() { return TEXT_H + BAR_H; }
    private float rowH() { return KEYS_H / 4f; }
    private float keyW() { return W / 10f; }

    private void release(int x, int y) {
        int dx = x - pressX, dy = y - pressY;
        if (pressY < keysTop()) {
            if (pressY >= TEXT_H) barTap(x);
            repaint();
            return;
        }
        // The phone's rule: up needs a fifth of the keyboard height, the other directions a tenth.
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        float need = KEYS_H / (horizontal || dy > 0 ? 10f : 5f);
        if (Math.hypot(dx, dy) > need) {
            if (horizontal) {
                if (dx > 0) space();
                else deleteWord();
            } else {
                cycle(dy > 0 ? 1 : -1);
            }
        } else {
            tapAt(pressX, pressY);
        }
        repaint();
    }

    private void tapAt(int x, int y) {
        float row = (y - keysTop()) / rowH(), col = x / keyW();
        int r = (int) row;
        if (r <= 2) {
            String keys = ROWS[r];
            int i = (int) Math.floor((col - OFFSETS[r]) / SIZES[r]);
            if (r == 2 && col < 1.5f) {
                shift = !shift;
                return;
            }
            if (r == 2 && col >= 8.5f) {
                backspace();
                return;
            }
            i = Math.max(0, Math.min(keys.length() - 1, i));
            tapLetter(keys.charAt(i), col, row);
        } else {
            if (col >= 3.5f && col < 8.5f) space();
            else if (col >= 8.5f) enter();
            else if (col >= 7.5f) {
                commitWord("");
                text.append(". ");
                shift = true;
            }
        }
    }

    private void tapLetter(char ch, float x, float y) {
        if (shift) ch = Character.toUpperCase(ch);
        shift = false;
        afterSpace = false;
        taps.add(new Engine.Tap(ch, x, y));
        live = engine.suggest(taps);
        selected = 0;
    }

    private String raw() {
        StringBuilder b = new StringBuilder();
        for (Engine.Tap t : taps) b.append(t.ch);
        return b.toString();
    }

    private List<String> options() {
        ArrayList<String> out = new ArrayList<>();
        for (String w : live) out.add(Engine.matchCase(w, taps));
        String r = raw();
        boolean has = false;
        for (String o : out) has |= o.equalsIgnoreCase(r);
        if (!has && !r.isEmpty()) out.add(r);
        return out;
    }

    private void commitWord(String trailing) {
        if (taps.isEmpty()) return;
        List<String> o = options();
        text.append(o.isEmpty() ? raw() : o.get(Math.min(selected, o.size() - 1))).append(trailing);
        taps.clear();
        live = Collections.emptyList();
        selected = 0;
    }

    private void space() {
        if (!taps.isEmpty()) {
            commitWord(" ");
            afterSpace = true;
        } else if (afterSpace && text.length() > 0 && text.charAt(text.length() - 1) == ' ') {
            text.setLength(text.length() - 1);
            text.append(". ");
            shift = true;
            afterSpace = false;
        } else {
            text.append(' ');
        }
    }

    private void deleteWord() {
        if (!taps.isEmpty()) {
            taps.clear();
            live = Collections.emptyList();
            return;
        }
        // Trailing spaces and the word before them, or one other character.
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\n')) end--;
        if (end == 0) {
            text.setLength(0);
            return;
        }
        int start = end;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1)) || text.charAt(start - 1) == '\'')) start--;
        text.setLength(start == end ? end - 1 : start);
    }

    private void backspace() {
        if (!taps.isEmpty()) {
            taps.remove(taps.size() - 1);
            live = engine.suggest(taps);
            selected = 0;
        } else if (text.length() > 0) {
            text.setLength(text.length() - 1);
        }
        repaint();
    }

    private void enter() {
        commitWord("");
        text.append('\n');
        shift = true;
        repaint();
    }

    private void cycle(int step) {
        int n = options().size();
        if (n > 0) selected = ((selected + step) % n + n) % n;
        repaint();
    }

    private void barTap(int x) {
        List<String> o = options();
        float cx = 12;
        Graphics2D g = (Graphics2D) getGraphics();
        if (g == null) return;
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        for (int i = 0; i < o.size(); i++) {
            float tw = g.getFontMetrics().stringWidth(o.get(i)) + 22;
            if (x >= cx && x < cx + tw) {
                selected = i;
                space();
                return;
            }
            cx += tw;
        }
    }

    // ------------------------------------------------------------------ drawing

    private static Color c(int argb) {
        return new Color(argb, true);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int h = getHeight();
        // The app being typed in.
        g.setColor(new Color(0xEE, 0xEE, 0xF4));
        g.fillRect(0, 0, W, TEXT_H);
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Float(14, 14, W - 28, TEXT_H - 28, 18, 18));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 19));
        String shown = text + raw();
        if (shown.isEmpty()) {
            g.setColor(new Color(0x77, 0x77, 0x88));
            g.drawString(engine.ready ? "Type here: click keys or use your keyboard" : "Loading words…", 28, 48);
        } else {
            drawWrapped(g, shown, 28, 48, W - 56);
        }
        // Keyboard background.
        int[] bg = theme.background;
        float top = TEXT_H;
        if (bg.length == 1) g.setColor(c(bg[0]));
        else g.setPaint(new GradientPaint(0, top, c(bg[0]), 0, h, c(bg[bg.length - 1])));
        g.fillRect(0, (int) top, W, h - (int) top);
        drawBar(g);
        drawKeys(g);
        if (pressing && pressY >= keysTop() && Math.hypot(dragX - pressX, dragY - pressY) > 4) {
            g.setColor(c(theme.swipe));
            g.setStroke(new BasicStroke(rowH() * 0.28f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(pressX, pressY, dragX, dragY);
        }
    }

    private void drawWrapped(Graphics2D g, String s, int x, int y, int width) {
        FontMetrics fm = g.getFontMetrics();
        int lineH = fm.getHeight();
        int start = text.length();
        StringBuilder line = new StringBuilder();
        int cy = y, lineStart = 0;
        for (int i = 0; i <= s.length(); i++) {
            char ch = i < s.length() ? s.charAt(i) : '\n';
            if (ch != '\n') line.append(ch);
            if (ch == '\n' || fm.stringWidth(line.toString()) > width) {
                String out = line.toString();
                if (ch != '\n') {
                    int sp = out.lastIndexOf(' ');
                    if (sp > 0) {
                        line = new StringBuilder(out.substring(sp + 1));
                        out = out.substring(0, sp + 1);
                    } else {
                        line = new StringBuilder(out.substring(out.length() - 1));
                        out = out.substring(0, out.length() - 1);
                    }
                } else {
                    line = new StringBuilder();
                }
                drawLine(g, out, x, cy, lineStart, start);
                lineStart += out.length() + (ch == '\n' ? 1 : 0);
                cy += lineH;
            }
        }
    }

    private void drawLine(Graphics2D g, String out, int x, int y, int lineStart, int composeStart) {
        g.setColor(new Color(0x22, 0x22, 0x30));
        g.drawString(out, x, y);
        // Underline the word being typed, like the phone does.
        int a = Math.max(0, composeStart - lineStart), b = out.length();
        if (!taps.isEmpty() && a < b) {
            FontMetrics fm = g.getFontMetrics();
            int x0 = x + fm.stringWidth(out.substring(0, a)), x1 = x + fm.stringWidth(out);
            g.fillRect(x0, y + 3, x1 - x0, 2);
        }
    }

    private void drawBar(Graphics2D g) {
        float top = TEXT_H, cy = top + BAR_H / 2f;
        g.setColor(c(theme.homerow));
        g.fillRect(0, (int) (top + BAR_H - 1), W, 1);
        drawGear(g, W - 26, cy, 9);
        drawSmiley(g, W - 70, cy, 11);
        List<String> o = options();
        float x = 12;
        if (o.isEmpty()) {
            text(g, "Flick right for space", x, cy, 14, c(theme.candy), false, false);
            return;
        }
        for (int i = 0; i < o.size(); i++) {
            boolean sel = i == selected;
            Font f = new Font(Font.SANS_SERIF, sel ? Font.BOLD : Font.PLAIN, sel ? 18 : 16);
            g.setFont(f);
            float tw = g.getFontMetrics().stringWidth(o.get(i)) + 22;
            if (x + tw > W - 96) break;
            text(g, o.get(i), x + tw / 2, cy, sel ? 18 : 16, c(sel ? theme.candyFocus : theme.candy), sel, true);
            if (sel) {
                g.setColor(c(theme.candyFocus));
                g.fillRect((int) (x + 11), (int) (top + BAR_H - 9), (int) (tw - 22), 2);
            }
            x += tw;
        }
    }

    private void drawKeys(Graphics2D g) {
        float top = keysTop(), rh = rowH(), kw = keyW();
        g.setColor(c(theme.homerow));
        g.fillRect(0, (int) (top + rh), W, (int) rh);
        for (int r = 0; r < 3; r++) {
            String keys = ROWS[r];
            for (int i = 0; i < keys.length(); i++) {
                char ch = keys.charAt(i);
                if (shift) ch = Character.toUpperCase(ch);
                text(g, String.valueOf(ch), (OFFSETS[r] + (i + 0.5f) * SIZES[r]) * kw, top + (r + 0.5f) * rh, 26, c(theme.letters), false, true);
                // The number or symbol you get by holding the key on the phone.
                char a = "1234567890@#$%&-+()*\"':;!?".charAt("qwertyuiopasdfghjklzxcvbnm".indexOf(keys.charAt(i)));
                text(g, String.valueOf(a), (OFFSETS[r] + (i + 0.8f) * SIZES[r]) * kw, top + (r + 0.24f) * rh, 11, c(theme.candy), false, true);
            }
        }
        float y3 = top + 2.5f * rh;
        drawShift(g, 0.75f * kw, y3, 9);
        drawBackspace(g, 9.25f * kw, y3, 9);
        float y4 = top + 3.5f * rh;
        text(g, "123", 0.75f * kw, y4, 15, c(theme.letters), false, true);
        drawSmileyIcon(g, 2f * kw, y4, 11);
        pill(g, 3.5f * kw, y4, 5f * kw);
        text(g, ".", 9f * kw - 0.5f * kw, y4, 26, c(theme.letters), false, true);
        pill(g, 8.5f * kw, y4, 1.5f * kw);
        g.setColor(c(theme.letters));
        g.setStroke(new BasicStroke(2f));
        float ex = 9.25f * kw;
        Path2D p = new Path2D.Float();
        p.moveTo(ex + 9, y4 - 6);
        p.lineTo(ex + 9, y4 + 3);
        p.lineTo(ex - 9, y4 + 3);
        p.moveTo(ex - 5, y4 - 1);
        p.lineTo(ex - 9, y4 + 3);
        p.lineTo(ex - 5, y4 + 7);
        g.draw(p);
    }

    private void pill(Graphics2D g, float x, float cy, float w) {
        float inset = w * 0.08f, ph = rowH() * 0.6f;
        g.setColor(c(theme.button));
        g.fill(new RoundRectangle2D.Float(x + inset, cy - ph / 2, w - 2 * inset, ph, ph, ph));
    }

    private void drawShift(Graphics2D g, float x, float y, float s) {
        Path2D p = new Path2D.Float();
        p.moveTo(x, y - s);
        p.lineTo(x + s, y);
        p.lineTo(x + s * 0.45f, y);
        p.lineTo(x + s * 0.45f, y + s * 0.85f);
        p.lineTo(x - s * 0.45f, y + s * 0.85f);
        p.lineTo(x - s * 0.45f, y);
        p.lineTo(x - s, y);
        p.closePath();
        g.setColor(c(theme.letters));
        g.setStroke(new BasicStroke(2f));
        if (shift) g.fill(p);
        else g.draw(p);
    }

    private void drawBackspace(Graphics2D g, float x, float y, float s) {
        Path2D p = new Path2D.Float();
        p.moveTo(x - s * 1.2f, y);
        p.lineTo(x - s * 0.5f, y - s * 0.7f);
        p.lineTo(x + s * 1.1f, y - s * 0.7f);
        p.lineTo(x + s * 1.1f, y + s * 0.7f);
        p.lineTo(x - s * 0.5f, y + s * 0.7f);
        p.closePath();
        g.setColor(c(theme.letters));
        g.setStroke(new BasicStroke(2f));
        g.draw(p);
        float cx = x + s * 0.3f, d = s * 0.32f;
        g.drawLine((int) (cx - d), (int) (y - d), (int) (cx + d), (int) (y + d));
        g.drawLine((int) (cx - d), (int) (y + d), (int) (cx + d), (int) (y - d));
    }

    /** A plain smiley face in place of the emoji button (the phone draws the real emoji). */
    /** The emoji key: a plain outline smiley in the key colour, like the phone. */
    private void drawSmileyIcon(Graphics2D g, float x, float y, float r) {
        g.setColor(c(theme.letters));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
        g.draw(new java.awt.geom.Arc2D.Float(x - r * 0.55f, y - r * 0.45f, r * 1.1f, r * 1.0f, 205, 130, java.awt.geom.Arc2D.OPEN));
        float d = r * 0.24f;
        g.fill(new java.awt.geom.Ellipse2D.Float(x - r * 0.36f - d / 2, y - r * 0.28f - d / 2, d, d));
        g.fill(new java.awt.geom.Ellipse2D.Float(x + r * 0.36f - d / 2, y - r * 0.28f - d / 2, d, d));
    }

    private void drawSmiley(Graphics2D g, float x, float y, float r) {
        g.setColor(new Color(0xFF, 0xCC, 0x33));
        g.fill(new java.awt.geom.Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
        g.setColor(new Color(0x66, 0x44, 0x00));
        g.fill(new java.awt.geom.Ellipse2D.Float(x - r * 0.45f, y - r * 0.35f, r * 0.22f, r * 0.3f));
        g.fill(new java.awt.geom.Ellipse2D.Float(x + r * 0.23f, y - r * 0.35f, r * 0.22f, r * 0.3f));
        g.setStroke(new BasicStroke(1.6f));
        g.draw(new java.awt.geom.Arc2D.Float(x - r * 0.55f, y - r * 0.45f, r * 1.1f, r * 1.1f, 200, 140, java.awt.geom.Arc2D.OPEN));
    }

    private void drawGear(Graphics2D g, float x, float y, float r) {
        g.setColor(c(theme.candy));
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new java.awt.geom.Ellipse2D.Float(x - r * 0.62f, y - r * 0.62f, r * 1.24f, r * 1.24f));
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            g.drawLine((int) (x + Math.cos(a) * r * 0.75), (int) (y + Math.sin(a) * r * 0.75),
                (int) (x + Math.cos(a) * r * 1.1), (int) (y + Math.sin(a) * r * 1.1));
        }
    }

    private static void text(Graphics2D g, String s, float x, float cy, int size, Color color, boolean bold, boolean centre) {
        g.setFont(new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, size));
        FontMetrics fm = g.getFontMetrics();
        float tx = centre ? x - fm.stringWidth(s) / 2f : x;
        g.setColor(color);
        g.drawString(s, tx, cy + (fm.getAscent() - fm.getDescent()) / 2f);
    }

    // ------------------------------------------------------------------ start

    private void load() {
        try (InputStream in = Preview.class.getResourceAsStream("/words_en.txt")) {
            if (in != null) engine.load(in, Collections.<String>emptyList());
        } catch (Exception ignored) {
        }
    }

    /** A sloppy sample, a little off each key, as in the screenshot. */
    private void typeSample() {
        String[] words = {"fast", "typing", "keeps", "every", "letter", "in", "order", "now"};
        int n = 0;
        for (String w : words) {
            if (n > 0) space();
            for (char ch : w.toCharArray()) {
                float[] k = Engine.center(ch);
                float jx = ((n * 37) % 50 - 25) / 100f, jy = ((n * 53) % 40 - 20) / 100f;
                tapLetter(ch, k[0] + jx, k[1] + jy);
                n++;
            }
        }
        // Leave a sloppy last word ("nkw") being typed so the bar shows its corrections.
        space();
        float[][] pts = {Engine.center('n'), Engine.center('k'), Engine.center('w')};
        for (int i = 0; i < 3; i++) tapLetter("nkw".charAt(i), pts[i][0] + 0.1f, pts[i][1]);
    }

    public static void main(String[] args) throws Exception {
        String shot = null;
        for (int i = 0; i + 1 < args.length; i++) if (args[i].equals("--screenshot")) shot = args[i + 1];
        final String screenshot = shot;
        final Preview view = new Preview();
        view.load();
        if (screenshot != null) view.typeSample();
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Skimmer – preview");
                f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                if (screenshot != null) {
                    // Open without taking focus from whatever the person is doing.
                    f.setAutoRequestFocus(false);
                    f.setFocusableWindowState(false);
                }
                f.setContentPane(view);
                f.pack();
                f.setResizable(false);
                f.setLocationByPlatform(true);
                f.setVisible(true);
                if (screenshot == null) {
                    view.requestFocusInWindow();
                    return;
                }
                final int[] frames = {0};
                final Timer t = new Timer(16, null);
                t.addActionListener(e -> {
                    view.repaint();
                    if (++frames[0] < 120) return;
                    t.stop();
                    try {
                        BufferedImage img = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
                        Graphics2D g = img.createGraphics();
                        view.paint(g);
                        g.dispose();
                        File out = new File(screenshot).getAbsoluteFile();
                        if (out.getParentFile() != null) out.getParentFile().mkdirs();
                        ImageIO.write(img, "png", out);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                        System.exit(1);
                    }
                    System.exit(0);
                });
                t.start();
            }
        });
    }
}
