package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public final class ImeCanvasCompatTest {
    private static final String WETYPE = "com.tencent.wetype/.plugin.hld.WxHldService";
    private static final String BAIDU_HONOR = "com.baidu.input_hihonor/com.baidu.input_honor.ImeService";
    private static final String BAIDU_MI = "com.baidu.input_mi/.ImeService";
    private static final String BAIDU_STD = "com.baidu.input/.ImeService";
    private static final String SOGOU = "com.sohu.inputmethod.sogou.xiaomi/.SogouIME";
    private static final String SAMSUNG = "com.samsung.android.honeyboard/.service.HoneyBoardService";

    @Test
    public void recognizesBuiltInImeRuleCatalogAndExtractsPackages() {
        assertEquals("com.tencent.wetype", ImeCanvasCompat.packageOf(WETYPE));
        assertEquals("com.baidu.input_hihonor", ImeCanvasCompat.packageOf(BAIDU_HONOR));
        assertEquals("com.tencent.wetype", ImeCanvasCompat.packageOf(" com.tencent.wetype "));
        assertEquals("", ImeCanvasCompat.packageOf(""));
        assertEquals("", ImeCanvasCompat.packageOf(null));

        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope(WETYPE));
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope("com.tencent.wetype"));
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope(BAIDU_STD));
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope(BAIDU_HONOR));
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope(BAIDU_MI));
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, ImeCanvasCompat.builtInScope("com.baidu.input_huawei/.ImeService"));

        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope(SOGOU));
        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope(SAMSUNG));
        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope("com.tencent.wetype.beta/.Ime"));
        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope("com.baidu.inputmethod/.Ime"));
        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope(""));
        assertEquals(ImeCanvasCompat.Scope.NONE, ImeCanvasCompat.builtInScope(null));
    }

    @Test
    public void resolvesUserOverridesRuntimeDetectionAndBuiltInPrecedence() {
        ImeCanvasCompat.Resolution builtIn = ImeCanvasCompat.resolve(BAIDU_HONOR, null, null);
        assertTrue(builtIn.isActive());
        assertEquals(ImeCanvasCompat.Source.BUILT_IN, builtIn.source);
        assertEquals(ImeCanvasCompat.Scope.PORTRAIT_AND_TABLET_LANDSCAPE, builtIn.scope);

        // User opt-out disables both built-in and runtime-detected IMEs.
        Map<String, ImeWidthCompatChoice> overrides = new HashMap<>();
        overrides.put("com.baidu.input_hihonor", ImeWidthCompatChoice.NATIVE_1_1);
        Set<String> detected = Collections.singleton("com.baidu.input_hihonor");
        ImeCanvasCompat.Resolution disabled = ImeCanvasCompat.resolve(BAIDU_HONOR, overrides, detected);
        assertFalse(disabled.isActive());
        assertEquals(ImeCanvasCompat.Source.USER_DISABLED, disabled.source);

        // User opt-in enables unknown IMEs across all orientations.
        overrides.put("com.samsung.android.honeyboard", ImeWidthCompatChoice.ALIGN_WIDTH);
        ImeCanvasCompat.Resolution forced = ImeCanvasCompat.resolve(SAMSUNG, overrides, null);
        assertTrue(forced.isActive());
        assertEquals(ImeCanvasCompat.Source.USER_ENABLED, forced.source);
        assertEquals(ImeCanvasCompat.Scope.ALL_ORIENTATIONS, forced.scope);

        // Runtime overflow detection activates unknown IMEs and upgrades built-in rules to all orientations.
        ImeCanvasCompat.Resolution runtimeUnknown = ImeCanvasCompat.resolve(
                SOGOU, null, Collections.singleton("com.sohu.inputmethod.sogou.xiaomi"));
        assertTrue(runtimeUnknown.isActive());
        assertEquals(ImeCanvasCompat.Source.RUNTIME_DETECTED, runtimeUnknown.source);
        assertEquals(ImeCanvasCompat.Scope.ALL_ORIENTATIONS, runtimeUnknown.scope);

        ImeCanvasCompat.Resolution runtimeUpgraded = ImeCanvasCompat.resolve(
                WETYPE, null, Collections.singleton("com.tencent.wetype"));
        assertEquals(ImeCanvasCompat.Source.RUNTIME_DETECTED, runtimeUpgraded.source);
        assertEquals(ImeCanvasCompat.Scope.ALL_ORIENTATIONS, runtimeUpgraded.scope);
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
    public void alignsTabletLandscapePrimaryCardForWeTypeAndBaiduHonor() {
        // Xiaomi Pad 8 Pro landscape: 3200x2136 @ 400dpi (sw = 854dp >= 600dp).
        CanvasSize planned = CanvasSize.nativeDisplay(2650, 1900, 400);
        CanvasSize aligned = ImeCanvasCompat.alignWidthIfNeeded(
                planned, 3200, 2136, 400, true, true, false, WETYPE);
        assertEquals(3200, aligned.width);
        assertEquals(2294, aligned.height);
        assertEquals(483, aligned.density);

        // Honor HES-W00 landscape: 2304x1440 @ 360dpi with Baidu Honor IME.
        CanvasSize honorDefaultRail = CanvasSize.nativeDisplay(1732, 1324, 353);
        CanvasSize honorAligned = ImeCanvasCompat.alignWidthIfNeeded(
                honorDefaultRail, 2304, 1440, 360, true, true, false, BAIDU_HONOR);
        assertEquals(2304, honorAligned.width);
        assertEquals(1762, honorAligned.height);
        assertEquals(470, honorAligned.density);

        // Portrait app window inside tablet landscape stays untouched (orientation mismatch).
        CanvasSize portraitInTablet = CanvasSize.nativeDisplay(1080, 1900, 360).asPortraitCompatibility();
        assertSame(portraitInTablet, ImeCanvasCompat.alignWidthIfNeeded(
                portraitInTablet, 3200, 2136, 400, true, true, false, WETYPE));
    }

    @Test
    public void alignsNearSquareFoldableEvenWhenDockOrRailFlipsCardAspect() {
        // Galaxy Z Fold7 inner screen portrait (1968x2184 @ 420dpi, Issue #12):
        // With Dock + status bar, card can be slightly wider than tall (1720x1680).
        CanvasSize foldSlightlyWide = CanvasSize.nativeDisplay(1720, 1680, 420);
        CanvasSize alignedPortrait = ImeCanvasCompat.alignWidthIfNeeded(
                foldSlightlyWide, 1968, 2184, 420, true, true, false, WETYPE);
        assertEquals(1968, alignedPortrait.width);
        assertEquals(1922, alignedPortrait.height);
        assertEquals(481, alignedPortrait.density);

        // Widened sidebar (e.g. 35% rail -> 1220px wide, scale ~1.61 <= 1.65) still aligns.
        CanvasSize foldWideSidebar = CanvasSize.nativeDisplay(1220, 1850, 420);
        CanvasSize alignedWideSidebar = ImeCanvasCompat.alignWidthIfNeeded(
                foldWideSidebar, 1968, 2184, 420, true, true, false, WETYPE);
        assertEquals(1968, alignedWideSidebar.width);
        assertEquals(2984, alignedWideSidebar.height);

        // Galaxy Z Fold7 landscape (2184x1968): slightly tall card still aligns,
        // while explicit portraitCompatibility window stays untouched.
        CanvasSize foldLandscapeTall = CanvasSize.nativeDisplay(1520, 1760, 420);
        CanvasSize alignedLandscape = ImeCanvasCompat.alignWidthIfNeeded(
                foldLandscapeTall, 2184, 1968, 420, true, true, false, BAIDU_HONOR);
        assertEquals(2184, alignedLandscape.width);

        CanvasSize foldPortraitCompat = CanvasSize.nativeDisplay(1400, 1860, 420).asPortraitCompatibility();
        assertSame(foldPortraitCompat, ImeCanvasCompat.alignWidthIfNeeded(
                foldPortraitCompat, 2184, 1968, 420, true, true, false, WETYPE));
    }

    @Test
    public void skipsLegacyBudgetFallbackWindows() {
        CanvasSize legacyTopRail = CanvasSize.paneWithin(1228, 2206, 520, 1228, 2206);
        assertSame(legacyTopRail, ImeCanvasCompat.alignWidthIfNeeded(
                legacyTopRail, 1280, 2772, 520, false, true, false, WETYPE));

        CanvasSize legacyLeftRail = CanvasSize.paneWithin(1028, 2502, 456, 1028, 2502);
        assertSame(legacyLeftRail, ImeCanvasCompat.alignWidthIfNeeded(
                legacyLeftRail, 1280, 2772, 520, false, true, false, BAIDU_HONOR));
    }

    @Test
    public void leavesNonMatchingAndFullscreenAndPhoneLandscapeAndSplitUntouchedUnlessOverridden() {
        CanvasSize planned = CanvasSize.nativeDisplay(1028, 2502, 456);
        assertSame(planned, ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, false, SOGOU));

        // User opt-in forces alignment even on phone landscape for an otherwise unmatched IME.
        CanvasSize phoneLand = CanvasSize.nativeDisplay(2100, 1180, 520);
        assertSame(phoneLand, ImeCanvasCompat.alignWidthIfNeeded(
                phoneLand, 2772, 1280, 520, true, true, false, WETYPE));
        ImeCanvasCompat.Resolution forcedSogou = ImeCanvasCompat.resolve(
                SOGOU, Collections.singletonMap("com.sohu.inputmethod.sogou.xiaomi", ImeWidthCompatChoice.ALIGN_WIDTH), null);
        CanvasSize forcedLand = ImeCanvasCompat.alignWidthIfNeeded(
                phoneLand, 2772, 1280, 520, true, true, false, forcedSogou);
        assertEquals(2772, forcedLand.width);

        // User opt-out keeps built-in IME at 1:1 native pixels.
        ImeCanvasCompat.Resolution disabledWeType = ImeCanvasCompat.resolve(
                WETYPE, Collections.singletonMap("com.tencent.wetype", ImeWidthCompatChoice.NATIVE_1_1), null);
        assertSame(planned, ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, false, disabledWeType));

        // Fullscreen / hidden-rail already matches physical width.
        CanvasSize fullWidth = CanvasSize.nativeDisplay(1280, 2772, 520);
        assertSame(fullWidth, ImeCanvasCompat.alignWidthIfNeeded(
                fullWidth, 1280, 2772, 520, true, true, false, WETYPE));

        // Stable canvas (fallback IME on Display 0) does not need virtual display supersampling.
        assertSame(planned, ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, false, false, WETYPE));

        // Freeform cards stay untouched.
        assertSame(planned, ImeCanvasCompat.alignWidthIfNeeded(
                planned, 1280, 2772, 520, true, true, true, WETYPE));

        // Split pane (half width -> 2.08x > 1.65x) stays untouched.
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

    @Test
    public void detectsImeFrameHorizontalOverflowBeyondTolerance() {
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 0, 1732));
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 100, 1600));
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, -1, 1733));
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 0, 1734));
        assertTrue(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 0, 1735));
        assertTrue(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 0, 2304));
        assertTrue(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, -10, 1720));
        assertTrue(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 499, 2803));
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 0, 0, 100));
        assertFalse(ImeCanvasCompat.isImeFrameOverflowingWidth(0, 1732, 0, 0));
    }

    @Test
    public void rejectsStaleRuntimeOverflowAttributionAcrossImeSwitches() {
        String oemIme = "com.example.oemime/.ImeService";
        assertTrue(ImeCanvasCompat.shouldAttributeRuntimeOverflow("com.example.oemime", 3, oemIme, 3));
        // Switched from IME A to IME B while probe was in flight -> reject.
        assertFalse(ImeCanvasCompat.shouldAttributeRuntimeOverflow("com.example.oemime", 3, SOGOU, 4));
        // Switched A -> B -> A while probe was in flight -> generation mismatch still rejects.
        assertFalse(ImeCanvasCompat.shouldAttributeRuntimeOverflow("com.example.oemime", 3, oemIme, 5));
        // Package mismatch or empty package -> reject.
        assertFalse(ImeCanvasCompat.shouldAttributeRuntimeOverflow("com.example.oemime", 3, SOGOU, 3));
        assertFalse(ImeCanvasCompat.shouldAttributeRuntimeOverflow("", 3, "", 3));
    }

    @Test
    public void formatsPolicyHintsForAllStates() {
        assertTrue(ImeCanvasCompat.hintFor(ImeWidthCompatChoice.ALIGN_WIDTH, ImeCanvasCompat.Resolution.INACTIVE)
                .contains("手动开启"));
        assertTrue(ImeCanvasCompat.hintFor(ImeWidthCompatChoice.NATIVE_1_1, ImeCanvasCompat.Resolution.INACTIVE)
                .contains("手动关闭"));
        assertTrue(ImeCanvasCompat.hintFor(ImeWidthCompatChoice.AUTO,
                ImeCanvasCompat.resolve(BAIDU_HONOR, null, null)).contains("内置兼容规则"));
        assertTrue(ImeCanvasCompat.hintFor(ImeWidthCompatChoice.AUTO,
                ImeCanvasCompat.resolve(SOGOU, null, Collections.singleton("com.sohu.inputmethod.sogou.xiaomi")))
                .contains("检测到此输入法超宽"));
        assertTrue(ImeCanvasCompat.hintFor(ImeWidthCompatChoice.AUTO,
                ImeCanvasCompat.resolve(SOGOU, null, null)).contains("1:1"));
    }
}
