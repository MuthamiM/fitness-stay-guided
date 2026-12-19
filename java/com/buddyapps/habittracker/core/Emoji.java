package com.buddyapps.habittracker.core;

import android.content.Context;
import android.graphics.Typeface;

/**
 * Bundled color emoji font so emoji render consistently on every Android device.
 * Uses Twemoji (Mozilla COLR build, CC-BY 4.0 / MIT) which has the familiar
 * iOS-like rounded emoji look. Falls back to the bundled Noto font, then system.
 */
public final class Emoji {
    private static Typeface cached;
    private static boolean tried;

    private Emoji() {}

    public static Typeface typeface(Context context) {
        if (!tried) {
            tried = true;
            String[] fonts = new String[] { "fonts/Twemoji.Mozilla.ttf", "fonts/NotoColorEmoji.ttf" };
            for (int i = 0; i < fonts.length; i++) {
                try {
                    cached = Typeface.createFromAsset(context.getAssets(), fonts[i]);
                    if (cached != null) break;
                } catch (Exception e) {
                    cached = null;
                }
            }
        }
        return cached != null ? cached : Typeface.DEFAULT;
    }
}
