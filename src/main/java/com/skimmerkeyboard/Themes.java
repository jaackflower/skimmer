package com.skimmerkeyboard;

/** Keyboard themes; colours are #AARRGGBB like Android. */
final class Themes {
    static final class Theme {
        final String name;
        final int[] background;
        final int letters, homerow, button, tile, candy, candyFocus, swipe;

        Theme(String name, String[] bg, String letters, String homerow, String button, String tile,
              String candy, String candyFocus, String swipe) {
            this.name = name;
            background = new int[bg.length];
            for (int i = 0; i < bg.length; i++) background[i] = color(bg[i]);
            this.letters = color(letters);
            this.homerow = color(homerow);
            this.button = color(button);
            this.tile = color(tile);
            this.candy = color(candy);
            this.candyFocus = color(candyFocus);
            this.swipe = color(swipe);
        }
    }

    static int color(String s) {
        String h = s.startsWith("#") ? s.substring(1) : s;
        long v = Long.parseLong(h, 16);
        if (h.length() == 6) v |= 0xFF000000L;
        return (int) v;
    }

    private static Theme t(String n, String[] bg, String l, String h, String b, String ti, String c, String cf, String s) {
        return new Theme(n, bg, l, h, b, ti, c, cf, s);
    }

    static final Theme[] ALL = {
        // Black and white.
        t("Fresh", new String[]{"#ffffff"}, "#322659", "#40e0e0ea", "#40c8c8d8", "#ffe8e8e8", "#99322659", "#ff322659", "#30322659"),
        t("New Light", new String[]{"#d4d4d4"}, "#404040", "#99ffffff", "#73F5F5F5", "#BFF5F5F5", "#80404040", "#404040", "#30404040"),
        t("Jet Black", new String[]{"#323232", "#191919"}, "#E1E1E1", "#55FFFFFF", "#55A3A3A3", "#A6A3A3A3", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("True Black", new String[]{"#000000"}, "#cdcdcd", "#25ffffff", "#25888888", "#A6A3A3A3", "#80e1e1e1", "#cdcdcd", "#30888888"),
        // Catppuccin (catppuccin.com, MIT).
        t("Catppuccin Latte", new String[]{"#eff1f5"}, "#4c4f69", "#99e6e9ef", "#ffccd0da", "#ffbcc0cc", "#ff6c6f85", "#ff8839ef", "#408839ef"),
        t("Catppuccin Mocha", new String[]{"#1e1e2e"}, "#cdd6f4", "#99313244", "#ff313244", "#ff45475a", "#ffa6adc8", "#ffcba6f7", "#50cba6f7"),
        // Other modern palettes (each MIT).
        t("Nord", new String[]{"#2e3440"}, "#eceff4", "#803b4252", "#ff434c5e", "#ff4c566a", "#b3d8dee9", "#ff88c0d0", "#5088c0d0"),
        t("Rosé Pine", new String[]{"#191724"}, "#e0def4", "#991f1d2e", "#ff26233a", "#ff403d52", "#ff908caa", "#ffebbcba", "#50ebbcba"),
        t("Tokyo Night", new String[]{"#1a1b26"}, "#c0caf5", "#8024283b", "#ff292e42", "#ff414868", "#ffa9b1d6", "#ff7aa2f7", "#507aa2f7"),
        t("Dracula", new String[]{"#282a36"}, "#f8f8f2", "#8044475a", "#ff44475a", "#ff6272a4", "#b3f8f8f2", "#ffbd93f9", "#50ff79c6"),
        t("Dusk", new String[]{"#1e1b4b", "#4c1d95"}, "#ede9fe", "#1affffff", "#2bffffff", "#66ffffff", "#b3ede9fe", "#ffffffff", "#40f0abfc"),
        t("Rainbow Mist", new String[]{"#a51d1d", "#bd6a11", "#cbb410", "#9eb741", "#3394aa"}, "#FFFFFF", "#30FFFFFF", "#30FFFFFF", "#80E1B228", "#adffffff", "#ffffffff", "#30FFFFFF"),
    };

    /** The position of the theme with this name, or 0 (Fresh). */
    static int indexOf(String name) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i].name.equals(name)) return i;
        return 0;
    }

    static Theme get(int i) {
        return ALL[Math.max(0, Math.min(ALL.length - 1, i))];
    }

    private Themes() {}
}
