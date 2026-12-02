package io.github.rakinrkz.flipctl.flip7safe;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.OrientationEventListener;

/** Foreground-only rotation of this app's cover content. Never writes global rotation settings. */
final class CoverRotationController {
    interface Listener { void onTargetRotationChanged(int surfaceRotation); }

    private static final long SETTLE_MS = 350;
    private final Activity activity;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private OrientationEventListener sensor;
    private boolean sensorActive;
    private boolean resumed;
    private boolean displayVisible;
    private boolean automatic;
    private int candidate = -1;
    private int target = -1;
    private int offset;
    private boolean reverseSensor;
    private boolean reversePortrait;
    private final Runnable settle = () -> {
        if (resumed && displayVisible && automatic && candidate >= 0) publish(candidate);
    };

    CoverRotationController(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    private OrientationEventListener newSensorListener() {
        return new OrientationEventListener(activity, SensorManager.SENSOR_DELAY_UI) {
            @Override public void onOrientationChanged(int angle) {
                if (!resumed || !displayVisible || !automatic) return;
                int next = CoverGeometry.stableSensorRotation(angle, offset, reverseSensor, reversePortrait);
                if (next < 0 || next == target) {
                    candidate = -1;
                    handler.removeCallbacks(settle);
                } else if (next != candidate) {
                    candidate = next;
                    handler.removeCallbacks(settle);
                    handler.postDelayed(settle, SETTLE_MS);
                }
            }
        };
    }

    void resume() {
        resumed = true;
        applySettings();
    }

    void pause() {
        resumed = false;
        stopSensor();
    }

    void setDisplayVisible(boolean visible) {
        if (displayVisible == visible) return;
        displayVisible = visible;
        updateSensorState();
    }

    private void updateSensorState() {
        if (resumed && displayVisible && automatic) {
            if (!sensorActive) {
                // OrientationEventListener caches the last reported integer angle across disable.
                // A fresh instance guarantees one fresh reading even if the phone did not move.
                sensor = newSensorListener();
                if (sensor.canDetectOrientation()) {
                    sensor.enable();
                    sensorActive = true;
                }
            }
        } else {
            stopSensor();
        }
    }

    private void stopSensor() {
        if (sensor != null) sensor.disable();
        sensor = null;
        sensorActive = false;
        candidate = -1;
        handler.removeCallbacks(settle);
    }

    void applySettings() {
        stopSensor();
        String setting = AppSettings.rotation(activity);
        offset = AppSettings.rotationOffset(activity);
        reverseSensor = AppSettings.rotationSensorReversed(activity);
        reversePortrait = AppSettings.rotationPortraitReversed(activity);
        automatic = "auto".equals(setting);
        int requested;
        int fixedTarget;
        switch (setting) {
            case "portrait":
                requested = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                fixedTarget = 0;
                break;
            case "reverse_portrait":
                requested = ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
                fixedTarget = 2;
                break;
            case "landscape":
                requested = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
                fixedTarget = 1;
                break;
            case "reverse_landscape":
                requested = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
                fixedTarget = 3;
                break;
            case "auto":
                requested = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
                fixedTarget = -1;
                break;
            default:
                requested = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
                fixedTarget = -1;
        }
        // The system gets the first opportunity to rotate. The View compensates only for the
        // difference between this target and the actual reported Display rotation.
        if (activity.getRequestedOrientation() != requested) {
            try {
                activity.setRequestedOrientation(requested);
            } catch (RuntimeException error) {
                Log.w("Flip7Rotation", "System rejected orientation request; retaining app-local controls", error);
            }
        }
        publish(fixedTarget);
        updateSensorState();
    }

    private void publish(int next) {
        target = next;
        listener.onTargetRotationChanged(next);
    }
}
