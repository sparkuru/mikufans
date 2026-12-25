package im.majo.mikufans.voprototype;

import android.util.Log;

/**
 * Fixed-shape diagnostic channel. Only enumerated tokens, booleans, integers and
 * output-file digests are emitted; response bodies, URLs, headers and account data
 * never pass through this class.
 */
final class Report {
    static final String TAG = "VectorContext";
    static final String PREFIX = "MikufansVoProto ";

    private Report() {
    }

    static void line(String fixedLine) {
        try {
            Log.i(TAG, PREFIX + fixedLine);
        } catch (Throwable ignored) {
            // Diagnostics must never change host or experiment control flow.
        }
    }
}
