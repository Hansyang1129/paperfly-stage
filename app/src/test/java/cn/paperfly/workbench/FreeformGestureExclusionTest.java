package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public final class FreeformGestureExclusionTest {
    @Test
    public void excludesRightEdgeFreeformResizeGripOnTabletGrid() {
        // Lenovo TB710FU 3200x2000 @ 400dpi (density=2.5): edgeBand=100px, grip=80px, pad=20px.
        FreeformGestureExclusion.RectInt leftWindow = new FreeformGestureExclusion.RectInt(520, 180, 1820, 1780);
        FreeformGestureExclusion.RectInt rightWindow = new FreeformGestureExclusion.RectInt(1850, 180, 3160, 1780);
        List<FreeformGestureExclusion.RectInt> rects = FreeformGestureExclusion.compute(
                Arrays.asList(leftWindow, rightWindow),
                3200, 2000, 100, 80, 20, 500);

        assertEquals(1, rects.size());
        FreeformGestureExclusion.RectInt r = rects.get(0);
        assertTrue(r.left <= 3060);
        assertEquals(3200, r.right);
        assertEquals(1680, r.top);
        assertEquals(1800, r.bottom);
        // Covers the exact touch-down coordinate (3136, 1751) stolen by ZUI back gesture in regression log.
        assertTrue(3136 >= r.left && 3136 <= r.right);
        assertTrue(1751 >= r.top && 1751 <= r.bottom);
    }

    @Test
    public void returnsEmptyWhenWindowsAreAwayFromScreenEdges() {
        FreeformGestureExclusion.RectInt centered = new FreeformGestureExclusion.RectInt(600, 200, 2600, 1600);
        List<FreeformGestureExclusion.RectInt> rects = FreeformGestureExclusion.compute(
                Collections.singletonList(centered),
                3200, 2000, 100, 80, 20, 500);
        assertTrue(rects.isEmpty());
    }

    @Test
    public void capsTotalPerEdgeExclusionHeightToSystemBudget() {
        List<FreeformGestureExclusion.RectInt> stacked = Arrays.asList(
                new FreeformGestureExclusion.RectInt(2000, 100, 3180, 400),
                new FreeformGestureExclusion.RectInt(2000, 500, 3180, 800),
                new FreeformGestureExclusion.RectInt(2000, 900, 3180, 1200),
                new FreeformGestureExclusion.RectInt(2000, 1300, 3180, 1600),
                new FreeformGestureExclusion.RectInt(2000, 1650, 3180, 1950));
        List<FreeformGestureExclusion.RectInt> rects = FreeformGestureExclusion.compute(
                stacked, 3200, 2000, 100, 80, 20, 500);
        int totalHeight = 0;
        for (FreeformGestureExclusion.RectInt r : rects) totalHeight += r.height();
        assertEquals(500, totalHeight);
    }
}
