package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppDisplayProfile;
import org.junit.Test;

import static org.junit.Assert.*;

public class ViewportPlannerTest {
    private static final AppCapabilitySignals LOCKED_PHONE_APP = new AppCapabilitySignals(
            "com.eg.android.AlipayGphone", "com.eg.android.AlipayGphone/.AlipayLogin",
            true, false, true, false, false, 34, 0f);
    private static final AppCapabilitySignals ADAPTIVE_APP = new AppCapabilitySignals(
            "cn.wps.moffice_eng", "cn.wps.moffice_eng/.documentmanager.PreStartActivity2",
            false, false, true, true, false, 34, 0f);

    @Test public void launcherPortraitAppsStayFullPaneUntilRuntimeLetterboxAndRespectExplicitModes() {
        // Under AUTO without runtime letterbox observation, apps with a portrait launcher/splash
        // activity still open in full pane so tablet/landscape main activities and sw600dp checks work.
        ViewportPlanner.Plan autoPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, autoPlan.shape());
        assertFalse(autoPlan.canvas().portraitCompatibility);
        assertEquals(1914, autoPlan.canvas().width);
        assertEquals(1352, autoPlan.canvas().height);
        assertFalse(autoPlan.ignoreSizeRestrictions());
        int smallestDp = Math.min(autoPlan.canvas().width, autoPlan.canvas().height) * 160 / autoPlan.canvas().density;
        assertTrue("Expected tablet sw>=600dp rescue even for portrait-launcher apps, got " + smallestDp,
                smallestDp >= 600);

        // Non-portrait non-resizeable OEM tablet app (e.g. OPPO App Market) opens full pane.
        AppCapabilitySignals oppoMarket = new AppCapabilitySignals(
                "com.heytap.market", "com.heytap.market/.activity.MainActivity",
                false, false, false, false, false, 36, 0f);
        ViewportPlanner.Plan marketPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, oppoMarket, AppDisplayProfile.DEFAULT, null);
        assertEquals(AppCapabilityProfiler.Tier.UNIVERSAL_ADAPTIVE, marketPlan.tier());
        assertEquals(ViewportPlanner.Shape.FULL_PANE, marketPlan.shape());
        assertFalse(marketPlan.canvas().portraitCompatibility);
        assertEquals(1914, marketPlan.canvas().width);
        assertEquals(1352, marketPlan.canvas().height);

        // Explicit user PORTRAIT choice in Dock produces clean 9:16 portrait window.
        ViewportPlanner.Plan portraitPlan = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.STANDARD), null);
        assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, portraitPlan.shape());
        assertTrue(portraitPlan.canvas().portraitCompatibility);
        assertEquals(1786, portraitPlan.canvas().height);
        assertEquals(1004, portraitPlan.canvas().width);
        assertFalse(portraitPlan.ignoreSizeRestrictions());
        assertTrue(portraitPlan.canvas().width * 160 / portraitPlan.canvas().density >= 375);
        assertTrue(portraitPlan.canvas().height * 160 / portraitPlan.canvas().density >= 560);

        // Explicit user FILL choice unlocks orientation restrictions on API 36+.
        ViewportPlanner.Plan fillPlan = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.STANDARD), null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, fillPlan.shape());
        assertFalse(fillPlan.canvas().portraitCompatibility);
        assertEquals(2632, fillPlan.canvas().width);
        assertEquals(1786, fillPlan.canvas().height);
        assertTrue(fillPlan.ignoreSizeRestrictions());
    }

    @Test public void runtimeLetterboxUsesModerate3By4OnTabletsAndShortPanesAnd9By16OnTallPhones() {
        PortraitCompatibility.Window tabletLetterbox = new PortraitCompatibility.Window();
        tabletLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 577, 0, 1337, 1352), 1914, 1352);

        // Physical tablet (2520 x 1680 @ 420dpi -> sw=640dp): uses 3:4 moderate portrait so OEM
        // tablet split IMEs stay properly proportioned without vertical stretching.
        ViewportPlanner.Plan tabletPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tabletLetterbox);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, tabletPlan.shape());
        assertTrue(tabletPlan.canvas().portraitCompatibility);
        assertEquals(1014, tabletPlan.canvas().width);
        assertEquals(1352, tabletPlan.canvas().height);

        StageLayout.Bounds outer = new StageLayout.Bounds(520, 48, 2434, 1400);
        StageLayout.Bounds fitted = StageLayout.fitPortraitCanvas(
                outer, tabletPlan.canvas().width, tabletPlan.canvas().height, true);
        assertTrue(ViewportPlanner.shouldPromptExpandToFill(
                tabletPlan.tier(), tabletPlan.shape(), false, outer, fitted));
        assertFalse(ViewportPlanner.shouldPromptExpandToFill(
                tabletPlan.tier(), tabletPlan.shape(), true, outer, fitted));

        // Short landscape phone pane (height = 760px @ 320dpi -> 380dp < 420dp): 3:4 avoids narrow strip.
        PortraitCompatibility.Window phoneShortLetterbox = new PortraitCompatibility.Window();
        phoneShortLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 886, 0, 1314, 760), 2200, 760);
        ViewportPlanner.Plan shortPlan = ViewportPlanner.plan(
                2200, 760, 2200, 760, 2400, 1080, 320, true, false,
                "Xiaomi", "dali", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, phoneShortLetterbox);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, shortPlan.shape());
        assertTrue(shortPlan.canvas().portraitCompatibility);
        assertEquals(570, shortPlan.canvas().width);
        assertEquals(760, shortPlan.canvas().height);

        // Tall landscape non-tablet pane (device sw=500dp < 600dp, pane height=480dp >= 420dp): 9:16.
        PortraitCompatibility.Window tallPhoneLetterbox = new PortraitCompatibility.Window();
        tallPhoneLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 700, 0, 1300, 1200), 2000, 1200);
        ViewportPlanner.Plan tallPhonePlan = ViewportPlanner.plan(
                2000, 1200, 2000, 1200, 2400, 1250, 400, true, false,
                "Xiaomi", "dali", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tallPhoneLetterbox);
        assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, tallPhonePlan.shape());

        // 50/50 split on landscape tablet (1310 x 1786 -> width <= height): fills 100% of split pane!
        ViewportPlanner.Plan splitPlan = ViewportPlanner.plan(
                1310, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tabletLetterbox);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, splitPlan.shape());
        assertFalse(splitPlan.canvas().portraitCompatibility);
        assertEquals(1310, splitPlan.canvas().width);
        assertEquals(1786, splitPlan.canvas().height);
    }

    @Test public void rescuesTabletSw600dpBreakpointWhenInsetsDropPaneInto500To599dpWithoutTouchingPhones() {
        // Tablet device (2800 x 1840 @ 420dpi -> sw=700dp), normal pane height 1380px -> raw 525dp.
        ViewportPlanner.Plan rescuedLandscape = ViewportPlanner.plan(
                2180, 1380, 2180, 1380, 2800, 1840, 420, true, false,
                "HONOR", "YLP-W00", 35, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int smallestDp = Math.min(rescuedLandscape.canvas().width, rescuedLandscape.canvas().height)
                * 160 / rescuedLandscape.canvas().density;
        assertTrue("Expected tablet sw>=600dp rescue, got " + smallestDp, smallestDp >= 600);
        assertTrue("Expected comfortable DPI >= 82% native", rescuedLandscape.canvas().density >= Math.round(420 * 0.82f));

        // Portrait tablet stacked split (device 2136 x 3200 @ 320dpi -> sw=1068dp), split pane 1750 x 1146 -> raw 573dp.
        ViewportPlanner.Plan rescuedSplit = ViewportPlanner.plan(
                1750, 1146, 1750, 2320, 2136, 3200, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int splitSmallestDp = Math.min(rescuedSplit.canvas().width, rescuedSplit.canvas().height)
                * 160 / rescuedSplit.canvas().density;
        assertTrue("Expected stacked split sw>=600dp rescue, got " + splitSmallestDp, splitSmallestDp >= 600);

        // Phone device (1080 x 2400 @ 440dpi -> sw=392dp): pane 1500 x 1020 must NOT pretend to be a tablet.
        ViewportPlanner.Plan phonePlan = ViewportPlanner.plan(
                1500, 1020, 1500, 1020, 2400, 1080, 440, true, false,
                "Xiaomi", "dali", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int phoneSmallestDp = Math.min(phonePlan.canvas().width, phonePlan.canvas().height)
                * 160 / phonePlan.canvas().density;
        assertTrue(phoneSmallestDp < 600);
    }

    @Test public void userContentScalesAndRuntimeLetterboxFallbackStayStableWithoutOscillation() {
        ViewportPlanner.Plan compact = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.COMPACT), null);
        ViewportPlanner.Plan standard = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        ViewportPlanner.Plan large = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.LARGE), null);
        assertTrue(compact.canvas().density < standard.canvas().density);
        assertTrue(standard.canvas().density < large.canvas().density);

        // Adaptive manifest app opens a sub-activity that letterboxes at runtime on API 35 tablet.
        AppCapabilitySignals unmarkedApp = AppCapabilitySignals.unknown("org.example.mixed", "org.example.mixed/.Main");
        PortraitCompatibility.Window observed = new PortraitCompatibility.Window();
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.ScanQr", true, true, 816, 0, 1816, 1786), 2632, 1786);
        ViewportPlanner.Plan adapted = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, adapted.shape());

        // Subsequent observation inside the portrait canvas reports letterboxed=false; must NOT oscillate!
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.ScanQr", true, false, 0, 0, adapted.canvas().width, adapted.canvas().height),
                adapted.canvas().width, adapted.canvas().height);
        ViewportPlanner.Plan stillAdapted = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, stillAdapted.shape());

        // Navigating back to an unrestricted activity clears portrait memory and restores FULL_PANE.
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.Main", false, false, 0, 0, adapted.canvas().width, adapted.canvas().height),
                adapted.canvas().width, adapted.canvas().height);
        ViewportPlanner.Plan restored = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, restored.shape());

        // Non-portrait game stays FULL_PANE without tablet sw600dp DPI rescue distortion.
        AppCapabilitySignals nonPortraitGame = new AppCapabilitySignals(
                "com.limelight", "com.limelight/.PcView",
                false, false, true, false, true, 34, 0f);
        ViewportPlanner.Plan gamePlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, nonPortraitGame, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, gamePlan.shape());
        assertEquals(420, gamePlan.canvas().density);
    }

    @Test public void honorWeChatKeepsSpecialNativeCanvasRegardlessOfProfile() {
        AppCapabilitySignals wechat = new AppCapabilitySignals(
                "com.tencent.mm", "com.tencent.mm/.ui.LauncherUI",
                true, false, true, false, false, 34, 0f);
        ViewportPlanner.Plan plan = ViewportPlanner.plan(
                2180, 1380, 2180, 1380, 2800, 1840, 420, true, false,
                "HONOR", "YLP-W00", 35, wechat,
                new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.LARGE), null);
        assertEquals(AppCapabilityProfiler.Tier.SPECIAL_NATIVE, plan.tier());
        assertEquals(2800, plan.canvas().width);
        assertEquals(1840, plan.canvas().height);
        assertEquals(420, plan.canvas().density);
        assertFalse(plan.canvas().portraitCompatibility);
    }

    @Test public void portraitTabletPaneKeepsNativeDensityWithoutSw600Rescue() {
        // Mini-tablet in portrait (e.g. OPPO Pad Mini / Y700 8.8", 1880x3008 @ 440dpi):
        // main pane after side rail is 1495x2744 (raw width ~543dp). Tall portrait panes
        // must keep native 440dpi instead of lowering to non-standard ~398dpi so portrait
        // apps (e.g. Douyin danmaku) avoid Activity/Application density mismatch.
        ViewportPlanner.Plan miniPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, miniPortrait.shape());
        assertEquals(440, miniPortrait.canvas().density);
    }

    @Test public void stabilizeDensityKeepsTabletRotationStableWhilePreservingPhoneLandscapeAndStackedSplitHeight() {
        // End-to-end mini-tablet sequence (1880x3008 @ 440dpi):
        // 1) Portrait open -> rotate to landscape -> rotate back to portrait: stays native 440dpi throughout.
        ViewportPlanner.Plan openPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(440, openPortrait.canvas().density);
        ViewportPlanner.Plan rotatedToLandscape = ViewportPlanner.plan(
                2540, 1616, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stableLand = ViewportPlanner.stabilizeDensity(
                rotatedToLandscape.canvas(), openPortrait.canvas().density, false, false, 3008, 1880, 440);
        assertEquals(440, stableLand.density);
        ViewportPlanner.Plan rotatedBackPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stablePortBack = ViewportPlanner.stabilizeDensity(
                rotatedBackPortrait.canvas(), stableLand.density, false, false, 1880, 3008, 440);
        assertEquals(440, stablePortBack.density);

        // 2) Landscape open (rescued to 430dpi for sw600dp) -> rotate to portrait -> rotate back:
        // stays 430dpi within the session to avoid CONFIG_DENSITY activity recreation.
        ViewportPlanner.Plan openLandscape = ViewportPlanner.plan(
                2540, 1616, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(430, openLandscape.canvas().density);
        CanvasSize landToPort = ViewportPlanner.stabilizeDensity(
                openPortrait.canvas(), openLandscape.canvas().density, false, false, 1880, 3008, 440);
        assertEquals(430, landToPort.density);

        // 3) Phone portrait (520dpi) -> phone landscape (2070x876): keeping 520dpi would crush
        // logical height to 269dp (< 380dp floor), so density MUST drop to preserve normal layout;
        // rotating back to portrait restores 520dpi instead of staying stuck at landscape DPI.
        ViewportPlanner.Plan phonePortrait = ViewportPlanner.plan(
                1228, 2206, 1228, 2206, 1280, 2772, 520, true, false,
                "Xiaomi", "dali", 37, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(520, phonePortrait.canvas().density);
        ViewportPlanner.Plan phoneLandscape = ViewportPlanner.plan(
                2070, 876, 2070, 876, 2772, 1280, 520, true, false,
                "Xiaomi", "dali", 37, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize phoneLandStabilized = ViewportPlanner.stabilizeDensity(
                phoneLandscape.canvas(), phonePortrait.canvas().density, false, false, 2772, 1280, 520);
        assertEquals(phoneLandscape.canvas().density, phoneLandStabilized.density);
        assertTrue(phoneLandStabilized.density < 520);
        CanvasSize phonePortRestored = ViewportPlanner.stabilizeDensity(
                phonePortrait.canvas(), phoneLandStabilized.density, false, false, 1280, 2772, 520);
        assertEquals(520, phonePortRestored.density);

        // 4) Stacked split on landscape tablet (2540x780, old 440dpi -> 283dp < 380dp floor):
        // must allow density drop so stacked split is not cramped.
        ViewportPlanner.Plan stackedSplit = ViewportPlanner.plan(
                2540, 780, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stackedStabilized = ViewportPlanner.stabilizeDensity(
                stackedSplit.canvas(), 440, false, true, 3008, 1880, 440);
        assertEquals(stackedSplit.canvas().density, stackedStabilized.density);
        assertTrue(stackedStabilized.density < 440);

        // 5) Narrow side-by-side split pane (700px wide, old 440dpi -> 254dp < 360dp): allow drop.
        CanvasSize narrowSplit = CanvasSize.nativeDisplay(700, 1600, 311);
        assertEquals(311, ViewportPlanner.stabilizeDensity(
                narrowSplit, 440, false, true, 1880, 3008, 440).density);

        // 6) Tablet expansion after closing neighbor (311dpi -> 440dpi): keep 311dpi to avoid relaunch.
        CanvasSize expanded = CanvasSize.nativeDisplay(1494, 1600, 440);
        assertEquals(311, ViewportPlanner.stabilizeDensity(
                expanded, 311, false, true, 1880, 3008, 440).density);

        // 7) Explicit user content-scale/profile change: allow density to update immediately.
        CanvasSize explicit = ViewportPlanner.stabilizeDensity(
                CanvasSize.nativeDisplay(1494, 2744, 506), 440, true, false, 1880, 3008, 440);
        assertEquals(506, explicit.density);
    }

    @Test public void stabilizeDensityRestoresPhoneDensityAfterNarrowTileOrSplitWithoutTriggeringTabletLayout() {
        // Issue #31: iQOO Neo8 Pro (1260x2800 @ 560dpi, sw=360dp).
        // A 602x1392 parallel tile or split pane drops density to 602 * 160 / 360 = 267dpi.
        ViewportPlanner.Plan narrowTile = ViewportPlanner.plan(
                602, 1392, 602, 1392, 1260, 2800, 560, true, false,
                "vivo", "V2302A", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(602, narrowTile.canvas().width);
        assertEquals(1392, narrowTile.canvas().height);
        assertEquals(267, narrowTile.canvas().density);

        // Returning to a full-width primary pane (1260x2344) must restore 560dpi (360dp width),
        // whether via normal reflow or live split/parallel expansion, instead of staying locked at
        // 267dpi (~755dp logical width, which crosses sw600dp and triggers tablet UI + tiny fonts).
        ViewportPlanner.Plan fullPrimary = ViewportPlanner.plan(
                1260, 2344, 1260, 2344, 1260, 2800, 560, true, false,
                "vivo", "V2302A", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(560, fullPrimary.canvas().density);
        for (boolean preserveExpansion : new boolean[]{false, true}) {
            CanvasSize restored = ViewportPlanner.stabilizeDensity(
                    fullPrimary.canvas(), narrowTile.canvas().density, false, preserveExpansion,
                    1260, 2800, 560);
            assertEquals(560, restored.density);
            assertTrue(restored.width * 160 / restored.density < 600);
        }

        // Mild phone fullscreen/chrome toggle (535dpi -> 560dpi, ~0.955x >= 0.82x and still < 600dp)
        // stays stable to avoid unnecessary activity recreation.
        CanvasSize mildToggle = ViewportPlanner.stabilizeDensity(
                fullPrimary.canvas(), 535, false, false, 1260, 2800, 560);
        assertEquals(535, mildToggle.density);

        // Tablet non-expansion reflow from an overly low parallel tile density (< 0.82x) also recovers.
        CanvasSize tabletFull = CanvasSize.nativeDisplay(2632, 1786, 320);
        assertEquals(320, ViewportPlanner.stabilizeDensity(
                tabletFull, 220, false, false, 3200, 2136, 320).density);
    }
}
