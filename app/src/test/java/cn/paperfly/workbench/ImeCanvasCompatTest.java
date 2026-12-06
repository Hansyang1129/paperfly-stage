package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ImeCanvasCompatTest {
    private static final String WETYPE = "com.tencent.wetype/.plugin.hld.WxHldService";
    private static final String SOGOU = "com.sohu.inputmethod.sogou.xiaomi/.SogouIME";

    @Test
    public void recognizesWeTypeDefaultInputMethod() {
        assertTrue(ImeCanvasCompat.isWeTypeIme(WETYPE));
        assertTrue(ImeCanvasCompat.isWeTypeIme("com.tencent.wetype/com.tencent.wetype.Ime"));
        assertTrue(ImeCanvasCompat.isWeTypeIme("com.tencent.wetype"));
        assertFalse(ImeCanvasCompat.isWeTypeIme(SOGOU));
        assertFalse(ImeCanvasCompat.isWeTypeIme("com.tencent.wetype.beta/.Ime"));
        assertFalse(ImeCanvasCompat.isWeTypeIme(""));
        assertFalse(ImeCanvasCompat.isWeTypeIme(null));
    }

    @Test
    public void alignsPortraitTopRailMarginToPhysicalWidth() {
        CanvasSize planned = CanvasSize.nativeDisplay(1228, 2206, 520);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, false, WETYPE);
        assertEquals(1280, aligned.width);
        assertEquals(2300, aligned.height);
        assertEquals(542, aligned.density);
        assertFalse(aligned.portraitCompatibility);
    }

    @Test
    public void alignsPortraitCompactLeftRailPreservingLogicalDpAndAspect() {
        CanvasSize planned = CanvasSize.nativeDisplay(1028, 2502, 456);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, false, WETYPE);
        assertEquals(1280, aligned.width);
        assertEquals(3116, aligned.height);
        assertEquals(568, aligned.density);
        // Logical dp width stays ~361dp (1028*160/456 = 360.7, 1280*160/568 = 360.6).
        assertEquals(planned.width * 160 / planned.density, aligned.width * 160 / aligned.density);
        StageLayout.Bounds fitted = StageLayout.fitCanvas(
                new StageLayout.Bounds(0, 0, 1028, 2502), aligned.width, aligned.height);
        assertEquals(1028f, fitted.width(), 1f);
        assertEquals(2502f, fitted.height(), 1f);
    }

    @Test
    public void clampsHeightToServiceMaxEdgePrioritizingFullKeyboardWidth() {
        CanvasSize planned = CanvasSize.nativeDisplay(920, 2502, 408);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, false, WETYPE);
        assertEquals(1280, aligned.width);
        assertEquals(ImeCanvasCompat.MAX_EDGE, aligned.height);
        assertEquals(568, aligned.density);
        // Fit preserves full pane width (920px) and leaves bounded vertical margin when 3200 clamp applies.
        StageLayout.Bounds fitted = StageLayout.fitCanvas(
                new StageLayout.Bounds(0, 0, 920, 2502), aligned.width, aligned.height);
        assertEquals(920f, fitted.width(), 0.5f);
        assertTrue(fitted.height() <= 2502f && fitted.height() >= 2299f);
    }

    @Test
    public void alignsTabletLandscapePrimaryCardForSplitWeTypeKeyboard() {
        // Xiaomi Pad 8 Pro landscape: 3200x2136 @ 400dpi (sw = 854dp >= 600dp).
        CanvasSize planned = CanvasSize.nativeDisplay(2650, 1900, 400);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                planned, 3200, 2136, 400, true, true, false, WETYPE);
        assertEquals(3200, aligned.width);
        assertEquals(2294, aligned.height);
        assertEquals(483, aligned.density);

        // Portrait app window inside tablet landscape stays untouched (orientation mismatch).
        CanvasSize portraitInTablet = CanvasSize.nativeDisplay(1080, 1900, 360).asPortraitCompatibility();
        assertSame(portraitInTablet, ImeCanvasCompat.alignWidthIfNeeded(
                portraitInTablet, 3200, 2136, 400, true, true, false, WETYPE));
    }

    @Test
    public void skipsLegacyBudgetFallbackWindows() {
        CanvasSize legacyTopRail = CanvasSize.paneWithin(1228, 2206, 520, 1228, 2206);
        assertSame(legacyTopRail, ImeCanvasCompat.alignWidthIfNeeded(
                legacyTopRail, 1280, 2772, 520, false, true, false, WETYPE));

        CanvasSize legacyLeftRail = CanvasSize.paneWithin(1028, 2502, 456, 1028, 2502);
        assertSame(legacyLeftRail, ImeCanvasCompat.alignWidthIfNeeded(
                legacyLeftRail, 1280, 2772, 520, false, true, false, WETYPE));
    }

    @Test
    public void leavesNonWeTypeAndFullscreenAndPhoneLandscapeAndSplitUntouched() {
        CanvasSize portraitLeftRail = CanvasSize.nativeDisplay(1028, 2502, 456);
        assertSame(portraitLeftRail, ImeCanvasCompat.alignWidthIfNeeded(
                portraitLeftRail, 1280, 2772, 520, true, true, false, SOGOU));
        assertSame(portraitLeftRail, ImeCanvasCompat.alignWidthIfNeeded(
                portraitLeftRail, 1280, 2772, 520, true, false, false, WETYPE));
        assertSame(portraitLeftRail, ImeCanvasCompat.alignWidthIfNeeded(
                portraitLeftRail, 1280, 2772, 520, true, true, true, WETYPE));

        CanvasSize fullscreen = CanvasSize.nativeDisplay(1280, 2416, 520);
        assertSame(fullscreen, ImeCanvasCompat.alignWidthIfNeeded(
                fullscreen, 1280, 2772, 520, true, true, false, WETYPE));

        // Phone landscape (2772x1280 @ 520dpi -> sw = 394dp < 600dp) uses floating keyboard; stay untouched.
        CanvasSize phoneLandscape = CanvasSize.nativeDisplay(2158, 1104, 464);
        assertSame(phoneLandscape, ImeCanvasCompat.alignWidthIfNeeded(
                phoneLandscape, 2772, 1280, 520, true, true, false, WETYPE));

        // 50/50 vertical split (~614px) exceeds MAX_SUPERSAMPLE_SCALE and stays untouched.
        CanvasSize splitHalf = CanvasSize.nativeDisplay(614, 2206, 272);
        assertSame(splitHalf, ImeCanvasCompat.alignWidthIfNeeded(
                splitHalf, 1280, 2772, 520, true, true, false, WETYPE));
    }

    @Test
    public void clampsDensityAt640() {
        CanvasSize highDpi = CanvasSize.nativeDisplay(1000, 2000, 560);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                highDpi, 1280, 2772, 520, true, true, false, WETYPE);
        assertEquals(1280, aligned.width);
        assertEquals(2560, aligned.height);
        assertEquals(ImeCanvasCompat.MAX_DENSITY, aligned.density);
    }
}
