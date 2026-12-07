package cn.paperfly.workbench;

/** Three-finger sideways push over the rail, independent of Android and window identities. */
final class RailSideGesture {
    static final int NONE = 0, TO_LEFT = 1, TO_RIGHT = 2;
    private final float slop;
    private float startX, startY;
    private boolean active, claimed;
    RailSideGesture(float slop) { this.slop = slop; }
    void begin(float x, float y) { startX = x; startY = y; active = true; claimed = false; }
    boolean active() { return active; }
    /** Returns true once the push is clearly sideways; the caller then cancels the app touch. */
    boolean move(float x, float y) {
        if (!active) return false;
        if (!claimed) {
            float dx = x - startX, dy = y - startY;
            if (Math.abs(dx) < slop || Math.abs(dx) <= Math.abs(dy) * 1.6f) return false;
            claimed = true;
        }
        return claimed;
    }
    int finish(float x, float y) {
        boolean wasActive = active, wasClaimed = claimed;
        active = false; claimed = false;
        if (!wasActive || !wasClaimed) return NONE;
        return x - startX < 0 ? TO_LEFT : TO_RIGHT;
    }
    void cancel() { active = false; claimed = false; }
}
