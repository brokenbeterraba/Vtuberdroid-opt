package com.brokenbeterraba.vtuberdroidopt;

/** Prevents the camera watchdog from restarting MediaPipe while its first task is still loading. */
final class FaceTrackStartupGate {
    private FaceTrackStartupGate() { }

    static boolean shouldWaitForFirstInference(long startupTimestampMs,
                                               long nowMs,
                                               long gracePeriodMs) {
        if (startupTimestampMs <= 0L || nowMs < startupTimestampMs || gracePeriodMs <= 0L) {
            return false;
        }
        return nowMs - startupTimestampMs < gracePeriodMs;
    }
}
