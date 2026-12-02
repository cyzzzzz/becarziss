package io.github.rakinrkz.flipctl.flip7safe;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import rikka.shizuku.Shizuku;

/** Platform-widget control panel; CoverActivity supplies its safe, rotating content container. */
public class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 1;
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Map<String, Integer> modeLabels = new LinkedHashMap<>();
    private TextView status;
    private TextView currentMode;
    private TextView dualSummary;
    private Button statusActionButton;
    private Button refreshButton;
    private Runnable statusAction;
    private boolean refreshing;
    private boolean switching;
    private boolean createdDark;
    private int createdTheme;
    private int requestGeneration;
    private boolean preferencesListening;

    private final Shizuku.OnBinderReceivedListener onBinderReceived = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnBinderDeadListener onBinderDead = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnRequestPermissionResultListener onPermissionResult =
            (requestCode, grantResult) -> runOnUiThread(this::refresh);
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (preferences, key) ->
            runOnUiThread(() -> {
                if (!usable()) return;
                if (AppSettings.KEY_THEME.equals(key)) {
                    if (appearanceChanged()) recreate();
                } else if (AppSettings.KEY_KEEP_DUAL.equals(key) && dualSummary != null) {
                    updateDualSummary();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiStyle.applyTheme(this);
        super.onCreate(savedInstanceState);
        createdDark = UiStyle.isDark(this);
        createdTheme = AppSettings.themeMode(this);
        configureWindow();
        LinearLayout root = UiStyle.column(this);
        root.setPadding(dp(24), dp(16), dp(24), dp(24));
        root.setBackgroundColor(UiStyle.background(this));
        addHeader(root);
        addStatusCard(root);
        TextView modesTitle = UiStyle.label(this, getString(R.string.main_mode_section), 14, true);
        modesTitle.setPadding(dp(4), dp(4), 0, dp(10));
        root.addView(modesTitle);
        addMode(root, "main", R.string.mode_main, R.string.mode_main_summary);
        addMode(root, "cover", R.string.mode_cover, R.string.mode_cover_summary);
        addMode(root, "dual", R.string.mode_dual, R.string.mode_dual_summary);
        updateDualSummary();
        LinearLayout tools = UiStyle.card(this);
        tools.addView(UiStyle.button(this, R.string.action_settings, view -> openSettings()),
                UiStyle.buttonRow(this, 0));
        if (getDisplay() != null && getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY) {
            tools.addView(UiStyle.button(this, R.string.action_help, view -> showHelp()),
                    UiStyle.buttonRow(this, 12));
        }
        root.addView(tools);
        showContent(root);
        Shizuku.addBinderReceivedListenerSticky(onBinderReceived);
        Shizuku.addBinderDeadListener(onBinderDead);
        Shizuku.addRequestPermissionResultListener(onPermissionResult);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST);
        }
    }

    /** Only the cover subclass changes orientation, cutout handling or its own system bars. */
    protected void configureWindow() {}

    protected void addHeader(LinearLayout root) {
        Display display = getDisplay();
        boolean compact = display != null && display.getDisplayId() == 1;
        TextView title = UiStyle.label(this, getString(R.string.main_title), compact ? 22 : 34, true);
        title.setPadding(0, dp(compact ? 4 : 28), 0, dp(8));
        root.addView(title);
        TextView subtitle = UiStyle.label(this, getString(R.string.main_subtitle), 14, false);
        subtitle.setPadding(0, 0, 0, dp(compact ? 16 : 28));
        root.addView(subtitle);
    }

    protected void showContent(LinearLayout root) {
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
    }

    private void addStatusCard(LinearLayout root) {
        LinearLayout card = UiStyle.card(this);
        TextView label = UiStyle.label(this, getString(R.string.label_current_mode), 12, false);
        card.addView(label);
        currentMode = UiStyle.label(this, getString(R.string.status_unknown), 20, true);
        currentMode.setTextColor(UiStyle.accent(this));
        currentMode.setPadding(0, dp(4), 0, dp(6));
        card.addView(currentMode);
        status = UiStyle.label(this, getString(R.string.status_refreshing), 14, false);
        status.setTextIsSelectable(true);
        card.addView(status);
        statusActionButton = UiStyle.button(this, R.string.action_allow_shizuku, view -> {
            if (statusAction != null) statusAction.run();
        });
        statusActionButton.setVisibility(View.GONE);
        card.addView(statusActionButton, UiStyle.buttonRow(this, 8));
        refreshButton = UiStyle.button(this, R.string.action_refresh, view -> refresh());
        card.addView(refreshButton, UiStyle.buttonRow(this, 8));
        root.addView(card);
    }

    private void addMode(LinearLayout root, String mode, int titleId, int summaryId) {
        LinearLayout card = UiStyle.card(this);
        Button button = UiStyle.button(this, titleId, view -> choose(mode));
        button.setTextSize(18);
        button.setMinHeight(dp(56));
        UiStyle.selected(button, false);
        card.addView(button, new LinearLayout.LayoutParams(-1, -2));
        TextView summary = UiStyle.label(this, getString(summaryId), 14, false);
        summary.setPadding(dp(4), dp(6), dp(4), dp(4));
        card.addView(summary);
        if ("dual".equals(mode)) dualSummary = summary;
        buttons.put(mode, button);
        modeLabels.put(mode, titleId);
        root.addView(card);
    }

    private void updateDualSummary() {
        if (dualSummary != null) dualSummary.setText(AppSettings.keepDual(this)
                ? R.string.mode_dual_keep_summary : R.string.mode_dual_summary);
    }

    @Override protected void onStart() {
        super.onStart();
        AppSettings.getPrefs(this).registerOnSharedPreferenceChangeListener(preferenceListener);
        preferencesListening = true;
    }

    @Override protected void onStop() {
        if (preferencesListening) AppSettings.getPrefs(this).unregisterOnSharedPreferenceChangeListener(preferenceListener);
        preferencesListening = false;
        super.onStop();
    }

    @Override protected void onDestroy() {
        requestGeneration++;
        Shizuku.removeBinderReceivedListener(onBinderReceived);
        Shizuku.removeBinderDeadListener(onBinderDead);
        Shizuku.removeRequestPermissionResultListener(onPermissionResult);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (appearanceChanged()) { recreate(); return; }
        updateDualSummary();
        refresh();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (appearanceChanged()) recreate();
    }

    private boolean appearanceChanged() {
        return createdDark != UiStyle.isDark(this) || createdTheme != AppSettings.themeMode(this);
    }

    boolean finishAfter(String mode) { return true; }
    private boolean usable() { return !isFinishing() && !isDestroyed(); }

    private void refresh() {
        if (!usable() || status == null || switching || refreshing) return;
        if (!Shizuku.pingBinder()) {
            markCurrent(null);
            setStatus(getString(R.string.status_shizuku_off), R.string.action_open_shizuku, this::openShizuku);
            return;
        }
        if (!FlipShell.ready()) {
            markCurrent(null);
            setStatus(getString(R.string.status_permission_required), R.string.action_allow_shizuku,
                    () -> Shizuku.requestPermission(PERMISSION_REQUEST));
            return;
        }
        refreshing = true;
        refreshButton.setEnabled(false);
        setStatus(getString(R.string.status_refreshing), 0, null);
        int generation = ++requestGeneration;
        Context app = getApplicationContext();
        WeakReference<MainActivity> owner = new WeakReference<>(this);
        boolean accepted = FlipShell.execute(() -> {
            String[] info;
            try { info = FlipShell.modeAndWarnings(app); }
            catch (RuntimeException error) { info = new String[] {null, error.toString()}; }
            final String[] result = info;
            UI.post(() -> {
                MainActivity activity = owner.get();
                if (activity == null || !activity.usable() || generation != activity.requestGeneration) return;
                activity.refreshing = false;
                activity.refreshButton.setEnabled(true);
                String mode = result[0];
                if ("main".equals(mode) || "cover".equals(mode) || "dual".equals(mode)) {
                    ModeNotification.update(activity, mode);
                }
                activity.markCurrent(mode);
                activity.setStatus(result[1].isEmpty() ? activity.getString(mode == null
                        ? R.string.status_unknown : R.string.status_ready) : result[1], 0, null);
            });
        });
        if (!accepted) {
            refreshing = false;
            refreshButton.setEnabled(true);
            setStatus(getString(R.string.busy_retry), 0, null);
        }
    }

    private void choose(String mode) {
        if (switching) return;
        if (!FlipShell.ready()) { refresh(); return; }
        switching = true;
        refreshing = false;
        setButtonsEnabled(false);
        refreshButton.setEnabled(false);
        setStatus(getString(R.string.status_switching), 0, null);
        int generation = ++requestGeneration;
        Context app = getApplicationContext();
        WeakReference<MainActivity> owner = new WeakReference<>(this);
        boolean accepted = FlipShell.execute(() -> {
            FlipShell.Result result;
            try { result = FlipShell.switchTo(app, mode); }
            catch (RuntimeException error) { result = new FlipShell.Result(-1, error.toString()); }
            final FlipShell.Result finalResult = result;
            UI.post(() -> {
                MainActivity activity = owner.get();
                if (activity == null || !activity.usable() || generation != activity.requestGeneration) return;
                activity.switching = false;
                activity.setButtonsEnabled(true);
                activity.refreshButton.setEnabled(true);
                if (finalResult.ok() && activity.finishAfter(mode)) { activity.finish(); return; }
                if (finalResult.ok()) activity.refresh();
                else activity.setStatus(activity.getString(R.string.status_operation_failed) + "\n"
                        + finalResult.output, 0, null);
            });
        });
        if (!accepted) {
            switching = false;
            setButtonsEnabled(true);
            refreshButton.setEnabled(true);
            setStatus(getString(R.string.busy_retry), 0, null);
        }
    }

    private void markCurrent(String current) {
        for (Map.Entry<String, Button> entry : buttons.entrySet()) {
            boolean selected = entry.getKey().equals(current);
            String label = getString(modeLabels.get(entry.getKey()));
            entry.getValue().setText(selected ? label + "  ✓" : label);
            entry.getValue().setContentDescription(label + ", " + getString(selected ? R.string.label_selected : R.string.label_not_selected));
            UiStyle.selected(entry.getValue(), selected);
        }
        Integer title = modeLabels.get(current);
        currentMode.setText(title != null ? getString(title) : getString(R.string.status_unknown));
    }

    private void setButtonsEnabled(boolean enabled) {
        for (Button button : buttons.values()) button.setEnabled(enabled);
    }

    private void setStatus(String text, int actionId, Runnable action) {
        status.setText(text);
        statusAction = action;
        statusActionButton.setVisibility(action == null ? View.GONE : View.VISIBLE);
        if (action != null) statusActionButton.setText(actionId);
    }

    private void openShizuku() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
        if (intent != null) startActivity(intent);
        else setStatus(getString(R.string.error_shizuku_missing), 0, null);
    }

    private void openSettings() {
        try {
            Display primary = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (primary == null || primary.getState() != Display.STATE_ON) {
                setStatus(getString(R.string.settings_requires_main_screen), 0, null);
                return;
            }
            Intent intent = new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
        } catch (RuntimeException error) {
            setStatus(getString(R.string.error_settings_display), 0, null);
        }
    }

    private void showHelp() {
        new AlertDialog.Builder(this).setTitle(R.string.help_title).setMessage(R.string.help_body)
                .setPositiveButton(R.string.action_close, null).show();
    }

    protected int dp(int value) { return UiStyle.dp(this, value); }
}
