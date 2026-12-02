package io.github.rakinrkz.flipctl.flip7safe;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.Button;

/** Compile-time signatures from the exported primary DEX. Never packaged. */
final class UiStyle {
    static String[] DIRECTIONS;
    static native SharedPreferences getPrefs(Context context);
    static native int coverQuarterTurns(Context context);
    static native void feedback(Context context, String message);
    static native Drawable icon(Context context, int id);
    static native Button row(Context context, int title, View.OnClickListener click);
}
