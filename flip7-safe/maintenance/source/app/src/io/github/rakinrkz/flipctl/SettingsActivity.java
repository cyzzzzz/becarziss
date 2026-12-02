package io.github.rakinrkz.flipctl.flip7safe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.lang.ref.WeakReference;

/** Native settings on the main display; changing these preferences never switches device state. */
public final class SettingsActivity extends Activity {
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private final Map<String, TextView> values = new LinkedHashMap<>();
    private final Map<String, Switch> switches = new LinkedHashMap<>();
    private final Map<String, View> switchRows = new LinkedHashMap<>();
    private final Set<String> pendingSettings = new HashSet<>();
    private boolean binding;
    private boolean createdDark;
    private int createdTheme;
    private boolean listening;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) ->
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (AppSettings.KEY_THEME.equals(key) && appearanceChanged()) recreate();
                else refreshValues();
            });

    @Override protected void onCreate(Bundle state) {
        UiStyle.applyTheme(this);
        super.onCreate(state);
        createdDark = UiStyle.isDark(this);
        createdTheme = AppSettings.themeMode(this);
        Display display = getDisplay();
        Display primary = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY
                || primary == null || primary.getState() != Display.STATE_ON) {
            Toast.makeText(this, R.string.settings_requires_main_screen, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        LinearLayout root = UiStyle.column(this);
        root.setPadding(dp(24), dp(12), dp(24), dp(24));
        Button back = UiStyle.button(this, R.string.action_back, view -> finish());
        root.addView(back, new LinearLayout.LayoutParams(-2, -2));
        TextView title = UiStyle.label(this, getString(R.string.settings_title), 32, true);
        title.setPadding(0, dp(14), 0, dp(8));
        root.addView(title);
        TextView summary = UiStyle.label(this, getString(R.string.settings_summary), 14, false);
        summary.setPadding(0, 0, 0, dp(24));
        root.addView(summary);

        addSection(root, R.string.section_appearance);
        addChoice(root, "language", R.string.preference_language, R.string.preference_language_summary, this::chooseLanguage);
        addChoice(root, AppSettings.KEY_THEME, R.string.preference_theme, R.string.preference_theme_summary, this::chooseTheme);
        addSection(root, R.string.section_cover);
        addChoice(root, AppSettings.KEY_ROTATION, R.string.preference_rotation, R.string.preference_rotation_summary, this::chooseRotation);
        addChoice(root, AppSettings.KEY_ROTATION_OFFSET, R.string.preference_rotation_offset,
                R.string.preference_rotation_offset_summary, this::chooseRotationOffset);
        addSwitch(root, AppSettings.KEY_ROTATION_PORTRAIT_REVERSED, R.string.preference_rotation_portrait_reversed,
                R.string.preference_rotation_portrait_reversed_summary);
        addSwitch(root, AppSettings.KEY_ROTATION_SENSOR_REVERSED, R.string.preference_rotation_sensor_reversed,
                R.string.preference_rotation_sensor_reversed_summary);
        addSwitch(root, AppSettings.KEY_OVERLAY, R.string.preference_overlay, R.string.preference_overlay_summary);
        addSwitch(root, AppSettings.KEY_CLOCK, R.string.preference_clock, R.string.preference_clock_summary);
        addSwitch(root, AppSettings.KEY_IMMERSIVE, R.string.preference_immersive, R.string.preference_immersive_summary);
        addSection(root, R.string.section_behavior);
        addSwitch(root, AppSettings.KEY_KEEP_DUAL, R.string.preference_keep_dual, R.string.preference_keep_dual_summary);
        addSection(root, R.string.section_tools);
        LinearLayout tools = UiStyle.card(this);
        tools.addView(UiStyle.button(this, R.string.action_help, view -> new AlertDialog.Builder(this)
                .setTitle(R.string.help_title).setMessage(R.string.help_body)
                .setPositiveButton(R.string.action_close, null).show()), UiStyle.buttonRow(this, 0));
        root.addView(tools);
        TextView note = UiStyle.label(this, getString(R.string.settings_restart_note), 13, false);
        note.setPadding(dp(4), dp(4), dp(4), dp(8));
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(true);
        scroll.setBackgroundColor(UiStyle.background(this));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        getWindow().setDecorFitsSystemWindows(false);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        });
        setContentView(scroll);
        scroll.requestApplyInsets();
        refreshValues();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!isFinishing()) {
            AppSettings.getPrefs(this).registerOnSharedPreferenceChangeListener(listener);
            listening = true;
        }
    }

    @Override protected void onStop() {
        if (listening) AppSettings.getPrefs(this).unregisterOnSharedPreferenceChangeListener(listener);
        listening = false;
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        if (appearanceChanged()) { recreate(); return; }
        refreshValues();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (appearanceChanged()) recreate();
    }

    private boolean appearanceChanged() {
        return createdDark != UiStyle.isDark(this) || createdTheme != AppSettings.themeMode(this);
    }

    private void addSection(LinearLayout root, int textId) {
        TextView label = UiStyle.label(this, getString(textId), 14, true);
        label.setTextColor(UiStyle.accent(this));
        label.setPadding(dp(4), dp(12), dp(4), dp(10));
        root.addView(label);
    }

    private void addChoice(LinearLayout root, String key, int titleId, int summaryId, Runnable action) {
        LinearLayout card = UiStyle.card(this);
        Button button = UiStyle.button(this, titleId, view -> action.run());
        button.setTextSize(17);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        card.addView(button, new LinearLayout.LayoutParams(-1, -2));
        TextView current = UiStyle.label(this, "", 15, true);
        current.setTextColor(UiStyle.accent(this));
        current.setPadding(dp(4), dp(4), dp(4), dp(4));
        card.addView(current);
        values.put(key, current);
        TextView summary = UiStyle.label(this, getString(summaryId), 13, false);
        summary.setPadding(dp(4), 0, dp(4), dp(4));
        card.addView(summary);
        root.addView(card);
    }

    private void addSwitch(LinearLayout root, String key, int titleId, int summaryId) {
        LinearLayout card = UiStyle.card(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout labels = UiStyle.column(this);
        labels.setPadding(dp(4), dp(4), dp(12), dp(4));
        TextView title = UiStyle.label(this, getString(titleId), 17, true);
        title.setSingleLine(false);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        labels.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView summary = UiStyle.label(this, getString(summaryId), 13, false);
        summary.setPadding(0, dp(4), 0, 0);
        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        labels.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        Switch control = UiStyle.toggle(this, getString(titleId) + ". " + getString(summaryId));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(control, new LinearLayout.LayoutParams(dp(64), dp(48)));
        row.setOnClickListener(view -> {
            if (control.isEnabled()) control.performClick();
        });
        control.setOnCheckedChangeListener((button, checked) -> {
            if (binding) return;
            if (AppSettings.KEY_KEEP_DUAL.equals(key) && checked) {
                binding = true;
                button.setChecked(false);
                binding = false;
                new AlertDialog.Builder(this).setTitle(R.string.keep_dual_warning_title)
                        .setMessage(R.string.keep_dual_warning_message)
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.action_enable, (dialog, which) ->
                                AppSettings.getPrefs(this).edit().putBoolean(key, true).apply()).show();
            } else if (AppSettings.KEY_OVERLAY.equals(key) || AppSettings.KEY_KEEP_DUAL.equals(key)) {
                applyControllerPreference(key, checked);
            } else {
                AppSettings.getPrefs(this).edit().putBoolean(key, checked).apply();
            }
        });
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        switches.put(key, control);
        switchRows.put(key, row);
        root.addView(card);
    }

    private void refreshValues() {
        if (values.isEmpty()) return;
        binding = true;
        String language = AppSettings.languageTag(this);
        values.get("language").setText(language.isEmpty() ? R.string.value_follow_system
                : language.startsWith("zh") ? R.string.value_simplified_chinese : R.string.value_english);
        int theme = AppSettings.themeMode(this);
        values.get(AppSettings.KEY_THEME).setText(theme == AppSettings.MODE_NIGHT_NO ? R.string.value_light
                : theme == AppSettings.MODE_NIGHT_YES ? R.string.value_dark : R.string.value_follow_system);
        String rotation = AppSettings.rotation(this);
        int rotationId = R.string.value_rotation_auto;
        switch (rotation) {
            case "system": rotationId = R.string.value_rotation_system; break;
            case "portrait": rotationId = R.string.value_rotation_portrait; break;
            case "reverse_portrait": rotationId = R.string.value_rotation_reverse_portrait; break;
            case "landscape": rotationId = R.string.value_rotation_landscape; break;
            case "reverse_landscape": rotationId = R.string.value_rotation_reverse_landscape; break;
        }
        values.get(AppSettings.KEY_ROTATION).setText(rotationId);
        values.get(AppSettings.KEY_ROTATION_OFFSET).setText(getString(R.string.value_degrees, AppSettings.rotationOffset(this)));
        switches.get(AppSettings.KEY_OVERLAY).setChecked(AppSettings.overlayEnabled(this));
        switches.get(AppSettings.KEY_CLOCK).setChecked(AppSettings.clockEnabled(this));
        switches.get(AppSettings.KEY_IMMERSIVE).setChecked(AppSettings.immersiveEnabled(this));
        switches.get(AppSettings.KEY_KEEP_DUAL).setChecked(AppSettings.keepDual(this));
        switches.get(AppSettings.KEY_ROTATION_SENSOR_REVERSED).setChecked(AppSettings.rotationSensorReversed(this));
        switches.get(AppSettings.KEY_ROTATION_PORTRAIT_REVERSED).setChecked(AppSettings.rotationPortraitReversed(this));
        for (Map.Entry<String, Switch> entry : switches.entrySet()) {
            boolean enabled = !pendingSettings.contains(entry.getKey());
            entry.getValue().setEnabled(enabled);
            switchRows.get(entry.getKey()).setEnabled(enabled);
        }
        binding = false;
    }

    /** Check current mode and apply controller changes on the shared worker, with rollback on failure. */
    private void applyControllerPreference(String key, boolean desired) {
        boolean previous = AppSettings.getPrefs(this).getBoolean(key, AppSettings.KEY_OVERLAY.equals(key));
        pendingSettings.add(key);
        refreshValues();
        Context app = getApplicationContext();
        WeakReference<SettingsActivity> owner = new WeakReference<>(this);
        boolean accepted = FlipShell.execute(() -> {
            FlipShell.Result result;
            boolean wrotePreference = false;
            try {
                String mode = FlipShell.mode(app);
                if (!"main".equals(mode) && !"dual".equals(mode) && !"cover".equals(mode)) {
                    result = new FlipShell.Result(-1, app.getString(R.string.error_controller_check));
                } else if (AppSettings.KEY_OVERLAY.equals(key) && !desired && "cover".equals(mode)) {
                    result = new FlipShell.Result(-1, app.getString(R.string.error_cover_overlay_disabled));
                } else {
                    AppSettings.getPrefs(app).edit().putBoolean(key, desired).apply();
                    wrotePreference = true;
                    result = FlipShell.applySettings(app);
                }
            } catch (RuntimeException error) {
                result = new FlipShell.Result(-1, error.toString());
            }
            if (!result.ok() && wrotePreference) AppSettings.getPrefs(app).edit().putBoolean(key, previous).apply();
            final FlipShell.Result outcome = result;
            UI.post(() -> {
                SettingsActivity activity = owner.get();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                activity.pendingSettings.remove(key);
                activity.refreshValues();
                if (!outcome.ok()) Toast.makeText(activity,
                        activity.getString(R.string.error_settings_apply) + "\n" + outcome.output, Toast.LENGTH_LONG).show();
            });
        });
        if (!accepted) {
            pendingSettings.remove(key);
            refreshValues();
            Toast.makeText(this, R.string.busy_retry, Toast.LENGTH_LONG).show();
        }
    }

    private void chooseLanguage() {
        String[] tags = {"", "zh-CN", "en"};
        String current = AppSettings.languageTag(this);
        int checked = current.isEmpty() ? 0 : current.startsWith("zh") ? 1 : 2;
        new AlertDialog.Builder(this).setTitle(R.string.dialog_choose_language)
                .setSingleChoiceItems(labels(R.string.value_follow_system, R.string.value_simplified_chinese, R.string.value_english),
                        checked, (dialog, which) -> {
                            dialog.dismiss();
                            AppSettings.setLanguageTag(this, tags[which]);
                            if (!isFinishing() && !isDestroyed()) refreshValues();
                        }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void chooseTheme() {
        int[] modes = {AppSettings.MODE_NIGHT_AUTO, AppSettings.MODE_NIGHT_NO, AppSettings.MODE_NIGHT_YES};
        int current = AppSettings.themeMode(this);
        int checked = current == AppSettings.MODE_NIGHT_NO ? 1 : current == AppSettings.MODE_NIGHT_YES ? 2 : 0;
        new AlertDialog.Builder(this).setTitle(R.string.dialog_choose_theme)
                .setSingleChoiceItems(labels(R.string.value_follow_system, R.string.value_light, R.string.value_dark), checked,
                        (dialog, which) -> {
                            dialog.dismiss();
                            AppSettings.getPrefs(this).edit().putInt(AppSettings.KEY_THEME, modes[which]).apply();
                        }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void chooseRotation() {
        String[] options = {"auto", "system", "portrait", "reverse_portrait", "landscape", "reverse_landscape"};
        int checked = 0;
        for (int index = 0; index < options.length; index++) if (options[index].equals(AppSettings.rotation(this))) checked = index;
        new AlertDialog.Builder(this).setTitle(R.string.dialog_choose_rotation)
                .setSingleChoiceItems(labels(R.string.value_rotation_auto, R.string.value_rotation_system,
                        R.string.value_rotation_portrait, R.string.value_rotation_reverse_portrait,
                        R.string.value_rotation_landscape, R.string.value_rotation_reverse_landscape), checked,
                        (dialog, which) -> {
                            dialog.dismiss();
                            AppSettings.getPrefs(this).edit().putString(AppSettings.KEY_ROTATION, options[which]).apply();
                        }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void chooseRotationOffset() {
        String[] values = new String[4];
        for (int index = 0; index < values.length; index++) values[index] = getString(R.string.value_degrees, index * 90);
        new AlertDialog.Builder(this).setTitle(R.string.preference_rotation_offset)
                .setSingleChoiceItems(values, AppSettings.rotationOffset(this) / 90, (dialog, which) -> {
                    dialog.dismiss();
                    AppSettings.getPrefs(this).edit().putInt(AppSettings.KEY_ROTATION_OFFSET, which * 90).apply();
                }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private String[] labels(int... resources) {
        String[] values = new String[resources.length];
        for (int index = 0; index < resources.length; index++) values[index] = getString(resources[index]);
        return values;
    }

    private int dp(int value) { return UiStyle.dp(this, value); }
}
