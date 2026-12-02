package io.github.rakinrkz.flipctl.flip7safe;

import android.content.Context;

/** Compile-time signatures from the exported primary DEX. Never packaged. */
final class FlipShell {
    static native boolean ready();
    static native boolean submit(Runnable command, boolean exclusive);
    static native Result run(Context context, String... arguments);
    static final class Result {
        String rawOutput;
        native boolean ok();
    }
}
