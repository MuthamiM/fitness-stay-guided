package com.buddyapps.habittracker.core;

import android.content.Context;
import android.content.res.Configuration;

/** App theme. Dark by default; a light palette can be enabled at runtime. */
public final class Theme {
    private Theme() {}

    // --- Mode state ---
    private static boolean dark = true;

    // --- Dark palette (default) ---
    private static final int D_BG = 0xFF000000;
    private static final int D_SURFACE = 0xFF1C1C1E;
    private static final int D_SURFACE_HI = 0xFF1C1C1F;
    private static final int D_DIVIDER = 0xFF26262A;
    private static final int D_TEXT = 0xFFFFFFFF;
    private static final int D_TEXT2 = 0xFFA8A8AE;
    private static final int D_TEXT3 = 0xFF6E6E76;
    private static final int D_GLASS = 0xA6121219;
    private static final int D_NAV_BG = 0xFF111111;
    private static final int D_NAV_SEL = 0xFFFFFFFF;
    private static final int D_FAB = 0xFF2A2A2A;

    // --- Light palette ---
    private static final int L_BG = 0xFFF2F2F7;
    private static final int L_SURFACE = 0xFFFFFFFF;
    private static final int L_SURFACE_HI = 0xFFE9E9EE;
    private static final int L_DIVIDER = 0xFFD9D9DF;
    private static final int L_TEXT = 0xFF111114;
    private static final int L_TEXT2 = 0xFF5C5C63;
    private static final int L_TEXT3 = 0xFF8E8E93;
    private static final int L_GLASS = 0xCCF7F7FA;
    private static final int L_NAV_BG = 0xFFF7F7FA;
    private static final int L_NAV_SEL = 0xFF111114;
    private static final int L_FAB = 0xFFE4E4E9;

    // --- Mode-dependent tokens (mutable so the palette can switch) ---
    public static int BG = D_BG;
    public static int SURFACE = D_SURFACE;
    public static int SURFACE_HI = D_SURFACE_HI;
    public static int DIVIDER = D_DIVIDER;

    // Accent tokens stay mutable so the Profile "Accent color" preset can recolor the app.
    public static int ACCENT = 0xFF2E8CFF;
    public static int ACCENT_DIM = 0xFF1B5FA8;

    public static final int SLEEP = 0xFF8B7CFF;
    public static final int GOOD = 0xFF34C759;
    public static final int WARN = 0xFFFF9F0A;
    public static final int BAD = 0xFFFF453A;

    public static int TEXT_PRIMARY = D_TEXT;
    public static int TEXT_SECONDARY = D_TEXT2;
    public static int TEXT_TERTIARY = D_TEXT3;

    public static int GLASS = D_GLASS;

    // Apple-Fitness style activity colors
    public static final int MOVE = 0xFFFF2D55;
    public static final int EXERCISE = 0xFFA6FF00;
    public static final int STAND = 0xFF00D4E0;

    // Radii (dp)
    public static final int R_CARD = 20;
    public static final int R_ROW = 16;
    public static final int R_PILL = 19;
    public static final int R_SHEET = 28;

    // Spacing scale (dp)
    public static final int SP_1 = 4;
    public static final int SP_2 = 8;
    public static final int SP_3 = 12;
    public static final int SP_4 = 16;
    public static final int SP_5 = 20;
    public static final int SP_6 = 24;
    public static final int SP_8 = 32;

    // Type scale (sp)
    public static final float T_DISPLAY = 40f;
    public static final float T_H1 = 26f;
    public static final float T_H2 = 20f;
    public static final float T_BODY = 15f;
    public static final float T_CAPTION = 13f;
    public static final float T_MICRO = 11f;

    public static final String ACCENT_BLUE = "blue";
    public static final String ACCENT_GREEN = "green";
    public static final String ACCENT_PURPLE = "purple";

    public static final String MODE_SYSTEM = "system";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_DARK = "dark";

    /** Resolves whether the light palette should be used for a mode (system/light/dark). */
    public static boolean resolveLight(Context c, String mode) {
        if (MODE_LIGHT.equals(mode)) return true;
        if (MODE_DARK.equals(mode)) return false;
        // system
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui != Configuration.UI_MODE_NIGHT_YES;
    }

    /** Applies system/light/dark mode. Call before building UI. */
    public static void applyThemeMode(Context c, String mode) {
        applyMode(resolveLight(c, mode));
    }

    /** Applies the dark (default) or light palette. Call before building UI. */
    public static void applyMode(boolean lightMode) {
        dark = !lightMode;
        if (lightMode) {
            BG = L_BG;
            SURFACE = L_SURFACE;
            SURFACE_HI = L_SURFACE_HI;
            DIVIDER = L_DIVIDER;
            TEXT_PRIMARY = L_TEXT;
            TEXT_SECONDARY = L_TEXT2;
            TEXT_TERTIARY = L_TEXT3;
            GLASS = L_GLASS;
            NAV_BG = L_NAV_BG;
            NAV_SELECTED = L_NAV_SEL;
            NAV_UNSELECTED = L_TEXT3;
            FAB_BG = L_FAB;
        } else {
            BG = D_BG;
            SURFACE = D_SURFACE;
            SURFACE_HI = D_SURFACE_HI;
            DIVIDER = D_DIVIDER;
            TEXT_PRIMARY = D_TEXT;
            TEXT_SECONDARY = D_TEXT2;
            TEXT_TERTIARY = D_TEXT3;
            GLASS = D_GLASS;
            NAV_BG = D_NAV_BG;
            NAV_SELECTED = D_NAV_SEL;
            NAV_UNSELECTED = D_TEXT3;
            FAB_BG = D_FAB;
        }
        syncLegacy();
    }

    public static boolean isDark() { return dark; }

    /** Applies one of the three accent presets. */
    public static void applyAccent(String preset) {
        if (ACCENT_GREEN.equals(preset)) {
            ACCENT = 0xFF34C759;
            ACCENT_DIM = 0xFF1C7F39;
        } else if (ACCENT_PURPLE.equals(preset)) {
            ACCENT = 0xFF8B7CFF;
            ACCENT_DIM = 0xFF4B3FA0;
        } else {
            ACCENT = 0xFF2E8CFF;
            ACCENT_DIM = 0xFF1B5FA8;
        }
    }

    public static String accentLabel(String preset) {
        if (ACCENT_GREEN.equals(preset)) return "Green";
        if (ACCENT_PURPLE.equals(preset)) return "Purple";
        return "Blue";
    }

    // --- Legacy names kept so older classes still compile ---
    public static int SURFACE_2 = SURFACE_HI;
    public static final int SUCCESS = GOOD;
    public static int TEXT_MUTED = TEXT_SECONDARY;
    public static int TEXT_DIM = TEXT_TERTIARY;
    public static final int DANGER = BAD;

    public static int NAV_BG = D_NAV_BG;
    public static int NAV_SELECTED = D_NAV_SEL;
    public static int NAV_UNSELECTED = D_TEXT3;

    public static int TEXT_SECONDARY_2 = TEXT_SECONDARY;
    public static int TEXT_MUTED_2 = TEXT_TERTIARY;
    public static int FAB_BG = D_FAB;
    public static final int[] CARD_COLORS = new int[] { 0xFFEC3204, 0xFF8C17A0, 0xFF4CA953, 0xFF1E8AE0 };
    public static final int CHART_LIT = 0xFFF9F5F0;
    public static final int LINE_TINT = 0xFF7CBDEA;

    private static void syncLegacy() {
        SURFACE_2 = SURFACE_HI;
        TEXT_MUTED = TEXT_SECONDARY;
        TEXT_DIM = TEXT_TERTIARY;
        TEXT_SECONDARY_2 = TEXT_SECONDARY;
        TEXT_MUTED_2 = TEXT_TERTIARY;
    }

    public static int cardColor(int index) { return CARD_COLORS[Math.abs(index) % CARD_COLORS.length]; }
    public static int dimCell(int index) { return blend(cardColor(index), 0xFFFFFFFF, 0.40f); }
    public static int panelColor(int index) {
        int i = Math.abs(index) % CARD_COLORS.length;
        if (i == 2) return 0xFFB5DDB4;
        if (i == 3) return 0xFF9ACAF1;
        return blend(cardColor(index), 0xFFFFFFFF, 0.55f);
    }
    public static int cardTint(int index) { return CHART_LIT; }

    /**
     * A readable version of a bright ring/accent color for text and small
     * glyphs on a light surface. In dark mode the color is used as-is; in
     * light mode the very bright lime/cyan ring colors are deepened toward
     * black so they stay legible on white (the rings themselves keep the
     * vivid iOS colors).
     */
    public static int readable(int color) {
        if (dark) return color;
        int c = color & 0xFFFFFF;
        if (c == (EXERCISE & 0xFFFFFF)) return 0xFF67A800;
        if (c == (STAND & 0xFFFFFF)) return 0xFF0096A3;
        if (c == (MOVE & 0xFFFFFF)) return 0xFFF21E47;
        if (c == (ACCENT & 0xFFFFFF)) return ACCENT_DIM;
        return color;
    }

    public static int blend(int base, int over, float amount) {
        int r = (int) (((base >> 16) & 0xFF) + (((over >> 16) & 0xFF) - ((base >> 16) & 0xFF)) * amount);
        int g = (int) (((base >> 8) & 0xFF) + (((over >> 8) & 0xFF) - ((base >> 8) & 0xFF)) * amount);
        int b = (int) ((base & 0xFF) + ((over & 0xFF) - (base & 0xFF)) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
