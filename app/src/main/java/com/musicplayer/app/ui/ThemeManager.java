package com.musicplayer.app.ui;

import android.content.Context;
import android.content.SharedPreferences;

import com.musicplayer.app.R;

public class ThemeManager {

    private static final String PREFS = "theme_prefs";
    private static final String KEY_THEME = "selected_theme";

    public static final int THEME_DARK_LAVENDER = 0;
    public static final int THEME_DARK_ROSE     = 1;
    public static final int THEME_DARK_MINT     = 2;
    public static final int THEME_DARK_PEACH    = 3;
    public static final int THEME_LIGHT_LAVENDER = 4;
    public static final int THEME_LIGHT_ROSE    = 5;
    public static final int THEME_LIGHT_MINT    = 6;
    public static final int THEME_LIGHT_PEACH   = 7;

    public static final String[] THEME_NAMES = {
        "Dark Lavender",
        "Dark Rose",
        "Dark Mint",
        "Dark Peach",
        "Light Lavender",
        "Light Rose",
        "Light Mint",
        "Light Peach",
    };

    // Accent color previews (hex strings for the swatch in the picker)
    public static final String[] THEME_ACCENT_HEX = {
        "#B39DDB",  // Dark Lavender
        "#EF9A9A",  // Dark Rose
        "#80CBC4",  // Dark Mint
        "#FFCC80",  // Dark Peach
        "#7C4DCC",  // Light Lavender
        "#C62828",  // Light Rose
        "#00796B",  // Light Mint
        "#E65100",  // Light Peach
    };

    public static final boolean[] THEME_IS_DARK = {
        true, true, true, true,
        false, false, false, false
    };

    private static final int[] THEME_RES_IDS = {
        R.style.Theme_MusicPlayer_Dark_Lavender,
        R.style.Theme_MusicPlayer_Dark_Rose,
        R.style.Theme_MusicPlayer_Dark_Mint,
        R.style.Theme_MusicPlayer_Dark_Peach,
        R.style.Theme_MusicPlayer_Light_Lavender,
        R.style.Theme_MusicPlayer_Light_Rose,
        R.style.Theme_MusicPlayer_Light_Mint,
        R.style.Theme_MusicPlayer_Light_Peach,
    };

    public static int getSavedThemeIndex(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_THEME, THEME_DARK_LAVENDER);
    }

    public static void saveThemeIndex(Context ctx, int index) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_THEME, index)
                .apply();
    }

    public static int getThemeResId(int index) {
        if (index < 0 || index >= THEME_RES_IDS.length) return THEME_RES_IDS[0];
        return THEME_RES_IDS[index];
    }

    /**
     * Accent color for each theme passed to Notification.Builder.setColor().
     * On Android 12+ the system media widget uses this as the accent tint for the
     * play/pause button circle and icon highlights -- matching the in-app theme accent.
     * These mirror the colorAccentMain / colorPrimary values in themes.xml.
     */
    private static final int[] NOTIF_ACCENT_COLORS = {
        0xFFB39DDB,  // Dark Lavender  - pastel purple
        0xFFEF9A9A,  // Dark Rose      - pastel rose
        0xFF80CBC4,  // Dark Mint      - pastel teal
        0xFFFFCC80,  // Dark Peach     - pastel amber
        0xFF7C4DCC,  // Light Lavender - deeper purple
        0xFFC62828,  // Light Rose     - deeper rose
        0xFF00796B,  // Light Mint     - deeper teal
        0xFFE65100,  // Light Peach    - deeper amber/orange
    };

    /**
     * Returns the ARGB accent int to pass to Notification.Builder.setColor() for the given theme.
     * The system media widget uses this color for the play button circle and icon tints.
     */
    public static int getNotifBgColor(int themeIndex) {
        if (themeIndex < 0 || themeIndex >= NOTIF_ACCENT_COLORS.length) return NOTIF_ACCENT_COLORS[0];
        return NOTIF_ACCENT_COLORS[themeIndex];
    }

    /** Call this before setContentView in every Activity. */
    public static void applyTheme(android.app.Activity activity) {
        int index = getSavedThemeIndex(activity);
        activity.setTheme(getThemeResId(index));
    }
}
