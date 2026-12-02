package io.github.rakinrkz.flipctl.flip7safe;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.LocaleList;

/** Application-only preferences; none of these writes modify Android display settings. */
public final class AppSettings {
    public static final String PREFS_NAME = "flip7safe_settings";
    public static final String KEY_ROTATION = "rotation";
    public static final String KEY_ROTATION_OFFSET = "rotation_offset";
    public static final String KEY_ROTATION_SENSOR_REVERSED = "rotation_sensor_reversed";
    public static final String KEY_ROTATION_PORTRAIT_REVERSED = "rotation_portrait_reversed";
    public static final String KEY_OVERLAY = "overlay_enabled";
    public static final String KEY_CLOCK = "clock_enabled";
    public static final String KEY_IMMERSIVE = "immersive_enabled";
    public static final String KEY_KEEP_DUAL = "keep_dual";
    public static final String KEY_THEME = "theme_mode";
    public static final int MODE_NIGHT_AUTO = -1;
    public static final int MODE_NIGHT_NO = 1;
    public static final int MODE_NIGHT_YES = 2;

    private AppSettings() {}

    public static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String rotation(Context context) {
        String value = getPrefs(context).getString(KEY_ROTATION, "auto");
        if (value == null) return "auto";
        switch (value) {
            case "auto": case "system": case "portrait": case "reverse_portrait":
            case "landscape": case "reverse_landscape": return value;
            default: return "auto";
        }
    }

    public static boolean overlayEnabled(Context context) { return getPrefs(context).getBoolean(KEY_OVERLAY, true); }
    public static boolean clockEnabled(Context context) { return getPrefs(context).getBoolean(KEY_CLOCK, true); }
    public static boolean immersiveEnabled(Context context) { return getPrefs(context).getBoolean(KEY_IMMERSIVE, true); }
    public static boolean keepDual(Context context) { return getPrefs(context).getBoolean(KEY_KEEP_DUAL, false); }
    public static boolean rotationSensorReversed(Context context) {
        return getPrefs(context).getBoolean(KEY_ROTATION_SENSOR_REVERSED, false);
    }
    public static boolean rotationPortraitReversed(Context context) {
        return getPrefs(context).getBoolean(KEY_ROTATION_PORTRAIT_REVERSED, true);
    }
    public static int rotationOffset(Context context) {
        int value = getPrefs(context).getInt(KEY_ROTATION_OFFSET, 0);
        return value == 90 || value == 180 || value == 270 ? value : 0;
    }

    public static int themeMode(Context context) {
        int mode = getPrefs(context).getInt(KEY_THEME, MODE_NIGHT_AUTO);
        return mode == MODE_NIGHT_NO || mode == MODE_NIGHT_YES ? mode : MODE_NIGHT_AUTO;
    }

    /** Android 13+ stores application language independently of our private preferences. */
    public static String languageTag(Context context) {
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        LocaleList locales = manager.getApplicationLocales();
        return locales.isEmpty() ? "" : locales.get(0).toLanguageTag();
    }

    public static void setLanguageTag(Context context, String tag) {
        if (!"".equals(tag) && !"zh-CN".equals(tag) && !"en".equals(tag)) {
            throw new IllegalArgumentException("Unsupported application language");
        }
        context.getSystemService(LocaleManager.class)
                .setApplicationLocales(tag.isEmpty() ? LocaleList.getEmptyLocaleList() : LocaleList.forLanguageTags(tag));
    }
}
