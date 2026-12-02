package io.github.rakinrkz.flipctl.flip7safe;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;
import java.lang.ref.WeakReference;

/** Refreshes only while the tile is visible; no background polling or retained service. */
public class ScreensTile extends TileService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int generation;
    private boolean listening;

    @Override
    public void onStartListening() {
        listening = true;
        final int request = ++generation;
        Context app = getApplicationContext();
        WeakReference<ScreensTile> weak = new WeakReference<>(this);
        Handler handler = main;
        if (!FlipShell.execute(() -> {
            FlipShell.awaitReady(750);
            String mode = FlipShell.mode(app);
            handler.post(() -> {
                ScreensTile tile = weak.get();
                if (tile != null && tile.listening && tile.generation == request) tile.show(mode);
            });
        })) {
            Tile tile = getQsTile();
            if (tile != null) { tile.setSubtitle(getString(R.string.busy_retry)); tile.updateTile(); }
        }
    }

    @Override
    public void onStopListening() {
        listening = false;
        generation++;
        main.removeCallbacksAndMessages(null);
        super.onStopListening();
    }

    @Override
    public void onDestroy() {
        listening = false;
        generation++;
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onClick() {
        Intent intent = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
            } else startActivityAndCollapse(intent);
        } catch (RuntimeException error) {
            Log.e("ScreensTile", "Cannot open panel", error);
            ModeNotification.feedback(this, getString(R.string.status_operation_failed));
        }
    }

    private void show(String mode) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(mode == null || "main".equals(mode) ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        tile.setSubtitle(getString(mode == null ? R.string.tile_not_ready
                : "dual".equals(mode) ? R.string.mode_dual
                : "cover".equals(mode) ? R.string.mode_cover
                : "main".equals(mode) ? R.string.mode_main : R.string.mode_other));
        tile.updateTile();
    }
}
