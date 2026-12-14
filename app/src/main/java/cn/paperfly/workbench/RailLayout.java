package cn.paperfly.workbench;

/** Scroll math independent of Views; the rail never shrinks all cards to fit a growing list. */
final class RailLayout {
    /** Extra travel at either end so the stack can leave a blank third above or below. */
    static final float SLACK_FRACTION = 1f / 3f;
    static float slack(float viewportHeight) {
        return Math.max(0, viewportHeight) * SLACK_FRACTION;
    }
    static float maxOffset(int count, float itemHeight, float viewportHeight) {
        return maxOffset(count, itemHeight, viewportHeight, 0);
    }
    static float maxOffset(int count, float itemHeight, float viewportHeight, float slack) {
        return Math.max(0, count * itemHeight - viewportHeight) + Math.max(0, slack);
    }
    static float minOffset(float slack) {
        return -Math.max(0, slack);
    }
    static float clamp(float offset, int count, float itemHeight, float viewportHeight) {
        return clamp(offset, count, itemHeight, viewportHeight, 0);
    }
    static float clamp(float offset, int count, float itemHeight, float viewportHeight, float slack) {
        return Math.max(minOffset(slack), Math.min(offset, maxOffset(count, itemHeight, viewportHeight, slack)));
    }
    static float itemTop(int index, int count, float itemHeight, float viewportHeight, float offset) {
        return itemTop(index, count, itemHeight, viewportHeight, offset, 0);
    }
    static float itemTop(int index, int count, float itemHeight, float viewportHeight, float offset, float slack) {
        return Math.max(0,(viewportHeight-count*itemHeight)/2) + index*itemHeight
                - clamp(offset,count,itemHeight,viewportHeight,slack);
    }
}
