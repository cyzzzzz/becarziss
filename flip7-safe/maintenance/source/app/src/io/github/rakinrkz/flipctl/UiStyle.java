package io.github.rakinrkz.flipctl.flip7safe;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Small helpers around platform widgets and DeviceDefault themes; no support-library styling. */
final class UiStyle {
    private UiStyle() {}

    static boolean isDark(Context context) {
        int mode = AppSettings.themeMode(context);
        if (mode != AppSettings.MODE_NIGHT_AUTO) return mode == AppSettings.MODE_NIGHT_YES;
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static void applyTheme(Activity activity) {
        activity.setTheme(isDark(activity) ? R.style.Theme_Flip7Safe_Dark : R.style.Theme_Flip7Safe_Light);
    }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int background(Context context) { return context.getColor(isDark(context) ? R.color.safe_dark_background : R.color.safe_light_background); }
    static int surface(Context context) { return context.getColor(isDark(context) ? R.color.safe_dark_surface : R.color.safe_light_surface); }
    static int text(Context context) { return context.getColor(isDark(context) ? R.color.safe_dark_text : R.color.safe_light_text); }
    static int secondary(Context context) { return context.getColor(isDark(context) ? R.color.safe_dark_secondary : R.color.safe_light_secondary); }
    static int accent(Context context) { return context.getColor(isDark(context) ? R.color.safe_dark_accent : R.color.safe_light_accent); }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout card(Context context) {
        LinearLayout layout = column(context);
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface(context));
        background.setCornerRadius(dp(context, 22));
        layout.setBackground(background);
        layout.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(context, 12);
        layout.setLayoutParams(params);
        return layout;
    }

    static TextView label(Context context, CharSequence value, int sp, boolean strong) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(strong ? text(context) : secondary(context));
        if (strong) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setIncludeFontPadding(true);
        return view;
    }

    static Button button(Context context, int textId, View.OnClickListener listener) {
        Button button = new Button(context);
        button.setText(textId);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setMinHeight(dp(context, 48));
        button.setMaxLines(3);
        button.setLayoutParams(buttonRow(context, 0));
        button.setOnClickListener(listener);
        return button;
    }

    static LinearLayout.LayoutParams buttonRow(Context context, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, topMarginDp);
        return params;
    }

    /** The title belongs to a separate wrapping label; this widget reserves only its toggle. */
    static Switch toggle(Context context, CharSequence description) {
        Switch control = new Switch(context);
        control.setText("");
        control.setShowText(false);
        control.setContentDescription(description);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        control.setFocusable(true);
        control.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        control.setSwitchPadding(0);
        control.setSwitchMinWidth(dp(context, 56));
        control.setMinWidth(dp(context, 64));
        control.setMinimumWidth(dp(context, 64));
        control.setMinHeight(dp(context, 48));
        control.setMinimumHeight(dp(context, 48));
        // Leave rounding slack at fractional densities (the Flip7 cover uses 2.375x).
        control.setPadding(dp(context, 2), 0, dp(context, 2), 0);
        control.setSplitTrack(false);
        // Fixed intrinsic dimensions prevent an OEM Switch drawable wider than the
        // reserved column from clipping. Keep the platform Switch's touch/accessibility logic.
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.WHITE);
        thumb.setSize(dp(context, 28), dp(context, 28));
        GradientDrawable track = new GradientDrawable();
        track.setColor(Color.WHITE);
        track.setCornerRadius(dp(context, 14));
        track.setSize(dp(context, 56), dp(context, 28));
        control.setThumbDrawable(thumb);
        control.setTrackDrawable(track);
        boolean dark = isDark(context);
        int thumbOn = context.getColor(dark ? R.color.safe_dark_switch_thumb_on : R.color.safe_light_switch_thumb_on);
        int thumbOff = context.getColor(dark ? R.color.safe_dark_switch_thumb_off : R.color.safe_light_switch_thumb_off);
        int trackOn = context.getColor(dark ? R.color.safe_dark_switch_track_on : R.color.safe_light_switch_track_on);
        int trackOff = context.getColor(dark ? R.color.safe_dark_switch_track_off : R.color.safe_light_switch_track_off);
        control.setThumbTintList(toggleColors(thumbOn, thumbOff));
        control.setTrackTintList(toggleColors(trackOn, trackOff));
        return control;
    }

    private static ColorStateList toggleColors(int checked, int unchecked) {
        int[][] states = {
                {-android.R.attr.state_enabled, android.R.attr.state_checked},
                {-android.R.attr.state_enabled},
                {android.R.attr.state_checked},
                {}
        };
        return new ColorStateList(states, new int[] {
                (checked & 0x00FFFFFF) | 0x66000000,
                (unchecked & 0x00FFFFFF) | 0x66000000,
                checked, unchecked
        });
    }

    static void selected(Button button, boolean selected) {
        Context context = button.getContext();
        int color = selected ? accent(context) : (isDark(context) ? 0xFF30343B : 0xFFF0F3F8);
        button.setBackgroundTintList(ColorStateList.valueOf(color));
        button.setTextColor(selected ? (isDark(context) ? 0xFF10264B : Color.WHITE) : text(context));
        button.setSelected(selected);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }
}
