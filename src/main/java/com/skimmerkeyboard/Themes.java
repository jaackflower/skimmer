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
        t("Fresh", new String[]{"#ffffff"}, "#322659", "#40e0e0ea", "#40c8c8d8", "#ffe8e8e8", "#99322659", "#ff322659", "#30322659"),
        t("Jet Black", new String[]{"#323232", "#191919"}, "#E1E1E1", "#55FFFFFF", "#55A3A3A3", "#A6A3A3A3", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("Deep Blue", new String[]{"#08404c", "#091e48"}, "#E1E1E1", "#55FFFFFF", "#55A3A3A3", "#A6A3A3A3", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("Key Lime", new String[]{"#a4e786", "#5ad427"}, "#404040", "#4dffffff", "#33ffffff", "#80f5f5f5", "#80404040", "#404040", "#30404040"),
        t("Sunflower", new String[]{"#ffeb3b", "#fbc02d"}, "#404040", "#4dffffff", "#33ffffff", "#80f5f5f5", "#80404040", "#404040", "#30404040"),
        t("Hot Pink", new String[]{"#c2185b"}, "#E1E1E1", "#55FFFFFF", "#55A3A3A3", "#A6A3A3A3", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("New Light", new String[]{"#d4d4d4"}, "#404040", "#99ffffff", "#73F5F5F5", "#BFF5F5F5", "#80404040", "#404040", "#30404040"),
        t("True Black", new String[]{"#000000"}, "#cdcdcd", "#25ffffff", "#25888888", "#A6A3A3A3", "#80e1e1e1", "#cdcdcd", "#30888888"),
        t("Material Dark", new String[]{"#263238"}, "#eceff1", "#ff37474f", "#ff37474f", "#FF4db6ac", "#80eceff1", "#eceff1", "#304db6ac"),
        t("Material Light", new String[]{"#eceff1"}, "#263238", "#ffcfd8dc", "#ffcfd8dc", "#A64db6ac", "#80263238", "#263238", "#304db6ac"),
        t("Emerald", new String[]{"#12636d", "#0c3334"}, "#E1E1E1", "#9920b0c0", "#5520b0c0", "#A612636d", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("Purple Haze", new String[]{"#321240", "#171636"}, "#E1E1E1", "#55FFFFFF", "#55A3A3A3", "#A6A3A3A3", "#80E1E1E1", "#E1E1E1", "#30FFFFFF"),
        t("Sun Kiss", new String[]{"#ff9500", "#ff5e3a"}, "#404040", "#4dffffff", "#33ffffff", "#80f5f5f5", "#80404040", "#404040", "#30404040"),
        t("Liquid Sky", new String[]{"#80c8ba", "#a1c0e5"}, "#404040", "#99ffffff", "#55ffffff", "#BFF5F5F5", "#80404040", "#404040", "#30404040"),
        t("Rainbow Mist", new String[]{"#a51d1d", "#bd6a11", "#cbb410", "#9eb741", "#3394aa"}, "#FFFFFF", "#30FFFFFF", "#30FFFFFF", "#80E1B228", "#adffffff", "#ffffffff", "#30FFFFFF"),
    };

    static Theme get(int i) {
        return ALL[Math.max(0, Math.min(ALL.length - 1, i))];
    }

    private Themes() {}
}
