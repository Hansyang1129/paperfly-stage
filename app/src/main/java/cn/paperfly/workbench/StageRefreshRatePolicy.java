package cn.paperfly.workbench;

/**
 * Pure-Java refresh-rate arbitration for the host Stage window.
 * Requests high refresh immediately during touch, host animations, or sustained high-FPS
 * content (>66 fps), and relaxes back to 0f (system/LTPO automatic) during static reading
 * or standard 24/30/60 fps video so LTPO/VRR panels can scale down.
 */
final class StageRefreshRatePolicy {
    static final long TOUCH_BOOST_MS = 1800L;
    static final long HIGH_FPS_HOLD_MS = 1200L;
    static final long FRAME_SAMPLE_WINDOW_MS = 500L;
    static final float HIGH_FPS_THRESHOLD = 66f;
    static final float MIN_HIGH_REFRESH_HZ = 65f;

    private float maxRefreshRate;
    private long lastInteractionMs;
    private boolean hasInteraction;
    private long lastHighFpsMs;
    private boolean hasHighFps;
    private long sampleStartMs;
    private long sampleStartFrames;
    private boolean sampleInitialized;

    void setMaxRefreshRate(float rateHz) {
        maxRefreshRate = rateHz >= MIN_HIGH_REFRESH_HZ ? rateHz : 0f;
    }

    float maxRefreshRate() {
        return maxRefreshRate;
    }

    void reset() {
        hasInteraction = false;
        hasHighFps = false;
        sampleInitialized = false;
    }

    void onInteraction(long nowMs) {
        lastInteractionMs = nowMs;
        hasInteraction = true;
    }

    /**
     * Lazily observes total live frame count from visible windows. Evaluates frame rate at most
     * once per {@link #FRAME_SAMPLE_WINDOW_MS} so callers avoid per-frame timing overhead.
     */
    boolean observeFrames(long nowMs, long totalFrames) {
        if (!sampleInitialized || totalFrames < sampleStartFrames || nowMs < sampleStartMs) {
            sampleStartMs = nowMs;
            sampleStartFrames = totalFrames;
            sampleInitialized = true;
            return false;
        }
        long elapsedMs = nowMs - sampleStartMs;
        if (elapsedMs < FRAME_SAMPLE_WINDOW_MS) return false;
        long deltaFrames = totalFrames - sampleStartFrames;
        sampleStartMs = nowMs;
        sampleStartFrames = totalFrames;
        float fps = deltaFrames * 1000f / elapsedMs;
        if (fps > HIGH_FPS_THRESHOLD) {
            lastHighFpsMs = nowMs;
            hasHighFps = true;
            return true;
        }
        return false;
    }

    /** Returns {@code maxRefreshRate} when high refresh is needed, or {@code 0f} for system/LTPO auto. */
    float targetRefreshRate(long nowMs, boolean activeMotion) {
        if (maxRefreshRate <= 0f) return 0f;
        if (activeMotion) return maxRefreshRate;
        if (hasInteraction && nowMs - lastInteractionMs < TOUCH_BOOST_MS) return maxRefreshRate;
        if (hasHighFps && nowMs - lastHighFpsMs < HIGH_FPS_HOLD_MS) return maxRefreshRate;
        return 0f;
    }

    /**
     * Returns milliseconds until the current boost expires (and should be re-evaluated to drop back
     * to {@code 0f}), or {@code -1L} when already relaxed or held indefinitely by active motion.
     */
    long nextRelaxDelayMs(long nowMs, boolean activeMotion) {
        if (maxRefreshRate <= 0f || activeMotion) return -1L;
        long remaining = -1L;
        if (hasInteraction) {
            long touchLeft = TOUCH_BOOST_MS - (nowMs - lastInteractionMs);
            if (touchLeft > 0L) remaining = Math.max(remaining, touchLeft);
        }
        if (hasHighFps) {
            long fpsLeft = HIGH_FPS_HOLD_MS - (nowMs - lastHighFpsMs);
            if (fpsLeft > 0L) remaining = Math.max(remaining, fpsLeft);
        }
        return remaining;
    }
}
