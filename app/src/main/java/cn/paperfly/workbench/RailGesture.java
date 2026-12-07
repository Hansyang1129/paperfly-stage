package cn.paperfly.workbench;

/** Distinguishes card taps, vertical browsing, direct inward merges and horizontal dismissal. */
final class RailGesture {
    static final int NONE = 0, HORIZONTAL = 1, VERTICAL = 2;
    private static final int VELOCITY_SAMPLES = 12;
    private static final long VELOCITY_WINDOW_MS = 100L;
    private static final long VELOCITY_STALE_MS = 60L;
    private final float slop;
    private final float[] sampleX = new float[VELOCITY_SAMPLES];
    private final float[] sampleY = new float[VELOCITY_SAMPLES];
    private final long[] sampleTime = new long[VELOCITY_SAMPLES];
    private float startX, startY, lockDx, lockDy;
    private int sampleCount, sampleHead, lockedDirection;
    private boolean hasTimestamps;
    float dx, dy;
    int axis;

    RailGesture(float slop) { this.slop = slop; }

    void begin(float x, float y) { beginInternal(x, y, -1L, false); }

    void begin(float x, float y, long timeMs) { beginInternal(x, y, timeMs, true); }

    private void beginInternal(float x, float y, long timeMs, boolean timed) {
        startX = x; startY = y;
        dx = dy = 0f;
        lockDx = lockDy = 0f;
        axis = NONE;
        lockedDirection = 0;
        sampleCount = 0;
        sampleHead = 0;
        hasTimestamps = timed;
        if (timed) recordSample(x, y, timeMs);
    }

    void sample(float x, float y, long timeMs) {
        if (hasTimestamps && timeMs >= 0L) recordSample(x, y, timeMs);
    }

    private void recordSample(float x, float y, long timeMs) {
        if (sampleCount > 0) {
            int last = (sampleHead - 1 + VELOCITY_SAMPLES) % VELOCITY_SAMPLES;
            if (timeMs < sampleTime[last]) return;
            if (timeMs == sampleTime[last]) {
                sampleX[last] = x;
                sampleY[last] = y;
                return;
            }
        }
        sampleX[sampleHead] = x;
        sampleY[sampleHead] = y;
        sampleTime[sampleHead] = timeMs;
        sampleHead = (sampleHead + 1) % VELOCITY_SAMPLES;
        if (sampleCount < VELOCITY_SAMPLES) sampleCount++;
    }

    void move(float x, float y) {
        move(x, y, -1L, true, false);
    }

    void move(float x, float y, long timeMs, boolean canScroll, boolean topRail) {
        dx = x - startX; dy = y - startY;
        if (hasTimestamps && timeMs >= 0L) recordSample(x, y, timeMs);
        if (axis != NONE) return;
        float adx = Math.abs(dx), ady = Math.abs(dy);
        if (Math.max(adx, ady) <= slop) return;
        if (topRail) {
            if (canScroll) {
                if (ady > adx * 1.05f || (Math.hypot(adx, ady) > slop * 2f && ady > adx)) axis = VERTICAL;
                else if (adx > ady * 1.05f || (Math.hypot(adx, ady) > slop * 2f && adx > ady)) axis = HORIZONTAL;
            } else {
                if (ady > slop && ady >= adx * .75f) axis = VERTICAL;
                else if (adx > slop && adx > ady * 1.5f) axis = HORIZONTAL;
            }
        } else {
            if (canScroll) {
                if (adx > ady * 1.05f || (Math.hypot(adx, ady) > slop * 2f && adx > ady)) axis = HORIZONTAL;
                else if (ady > adx * 1.05f || (Math.hypot(adx, ady) > slop * 2f && ady > adx)) axis = VERTICAL;
            } else {
                if (adx > slop && adx >= ady * .75f) axis = HORIZONTAL;
                else if (ady > slop && ady > adx * 1.5f) axis = VERTICAL;
            }
        }
        if (axis == HORIZONTAL) {
            lockDx = Math.signum(dx) * Math.min(adx, slop);
            lockedDirection = dx < 0f ? -1 : 1;
        } else if (axis == VERTICAL) {
            lockDy = Math.signum(dy) * Math.min(ady, slop);
            lockedDirection = dy < 0f ? -1 : 1;
        }
    }

    float dragDx() { return axis == HORIZONTAL ? dx - lockDx : 0f; }

    float dragDy() { return axis == VERTICAL ? dy - lockDy : 0f; }

    boolean lockedOutward(boolean railRight) {
        return axis == HORIZONTAL && (railRight ? lockedDirection > 0 : lockedDirection < 0);
    }

    boolean lockedOutwardTopRail() {
        return axis == VERTICAL && lockedDirection < 0;
    }

    float velocityX() { return axisVelocity(sampleX); }

    float velocityY() { return axisVelocity(sampleY); }

    private float axisVelocity(float[] values) {
        if (!hasTimestamps || sampleCount < 2) return 0f;
        int latestIdx = (sampleHead - 1 + VELOCITY_SAMPLES) % VELOCITY_SAMPLES;
        long latestTime = sampleTime[latestIdx];
        float latestVal = values[latestIdx];
        int sign = 0;
        int anchorIdx = latestIdx;
        int prevIdx = latestIdx;
        for (int step = 1; step < sampleCount; step++) {
            int idx = (latestIdx - step + VELOCITY_SAMPLES) % VELOCITY_SAMPLES;
            if (latestTime - sampleTime[idx] > VELOCITY_WINDOW_MS) break;
            float delta = values[prevIdx] - values[idx];
            if (sign == 0) {
                if (Math.abs(delta) > .5f) {
                    if (latestTime - sampleTime[prevIdx] > VELOCITY_STALE_MS) return 0f;
                    sign = delta > 0f ? 1 : -1;
                    anchorIdx = idx;
                }
            } else {
                if (delta * sign < -.5f) break;
                anchorIdx = idx;
            }
            prevIdx = idx;
        }
        if (sign == 0 || anchorIdx == latestIdx) return 0f;
        long dt = latestTime - sampleTime[anchorIdx];
        if (dt <= 0L) return 0f;
        return (latestVal - values[anchorIdx]) * 1000f / Math.max(8L, dt);
    }

    float dismissThreshold(float cardWidth, float minimumDistance, float windowLeft, float windowRight) {
        float distance = Math.max(minimumDistance, cardWidth * .32f);
        float available = dx < 0 ? startX - windowLeft : windowRight - startX;
        // Narrow phone rails or bezel-side starts may have less travel than the ordinary threshold.
        float reachableDistance = Math.max(2 * slop, available * .65f);
        return Math.min(distance, reachableDistance);
    }

    boolean pastDismiss(float cardWidth, float minimumDistance, float windowLeft, float windowRight) {
        return axis == HORIZONTAL && dx != 0f
                && Math.abs(dx) >= dismissThreshold(cardWidth, minimumDistance, windowLeft, windowRight);
    }

    boolean dismiss(float cardWidth, float minimumDistance, float windowLeft, float windowRight) {
        return dismiss(cardWidth, minimumDistance, windowLeft, windowRight, 0f);
    }

    boolean dismiss(float cardWidth, float minimumDistance, float windowLeft, float windowRight, float minFlingVelocity) {
        if (axis != HORIZONTAL || dx == 0f) return false;
        float threshold = dismissThreshold(cardWidth, minimumDistance, windowLeft, windowRight);
        float towardDismiss = dx < 0 ? -velocityX() : velocityX();
        if (Math.abs(dx) >= threshold) {
            return minFlingVelocity <= 0f || towardDismiss > -minFlingVelocity;
        }
        if (minFlingVelocity <= 0f || towardDismiss < minFlingVelocity) return false;
        float available = dx < 0 ? startX - windowLeft : windowRight - startX;
        float minFlingDistance = Math.max(slop * 1.5f, Math.min(threshold * .45f, available * .45f));
        return Math.abs(dx) >= minFlingDistance;
    }

    float dismissTopRailThreshold(float cardHeight, float minimumDistance, float windowTop) {
        float distance = Math.max(minimumDistance, cardHeight * .32f);
        float available = startY - windowTop;
        // Top rail cards start near the top edge, so cap dismissal distance to reachable travel.
        float reachableDistance = Math.max(2 * slop, available * .65f);
        return Math.min(distance, reachableDistance);
    }

    boolean pastDismissTopRail(float cardHeight, float minimumDistance, float windowTop) {
        return axis == VERTICAL && dy < 0f
                && -dy >= dismissTopRailThreshold(cardHeight, minimumDistance, windowTop);
    }

    boolean dismissTopRail(float cardHeight, float minimumDistance, float windowTop) {
        return dismissTopRail(cardHeight, minimumDistance, windowTop, 0f);
    }

    boolean dismissTopRail(float cardHeight, float minimumDistance, float windowTop, float minFlingVelocity) {
        if (axis != VERTICAL || dy >= 0f) return false;
        float threshold = dismissTopRailThreshold(cardHeight, minimumDistance, windowTop);
        float towardDismiss = -velocityY();
        if (-dy >= threshold) {
            return minFlingVelocity <= 0f || towardDismiss > -minFlingVelocity;
        }
        if (minFlingVelocity <= 0f || towardDismiss < minFlingVelocity) return false;
        float available = startY - windowTop;
        float minFlingDistance = Math.max(slop * 1.5f, Math.min(threshold * .45f, available * .45f));
        return -dy >= minFlingDistance;
    }

    boolean towardMain(boolean railRight) {
        return axis == HORIZONTAL && (railRight ? dx < 0 && lockedDirection <= 0 : dx > 0 && lockedDirection >= 0);
    }

    boolean towardMainTopRail() {
        return axis == VERTICAL && dy > 0 && lockedDirection >= 0;
    }

    float mergeProgress(float railWidth, boolean railRight) {
        float inward = railRight ? -dx : dx;
        return Math.max(0, Math.min(1, inward / Math.max(1, railWidth)));
    }

    float mergeProgressTopRail(float railHeight) {
        return Math.max(0, Math.min(1, dy / Math.max(1, railHeight)));
    }

    boolean tap() { return axis == NONE && Math.max(Math.abs(dx), Math.abs(dy)) <= slop; }
}
