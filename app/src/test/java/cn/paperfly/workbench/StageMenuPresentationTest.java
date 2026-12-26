package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageMenuPresentationTest {
    @Test public void stageHeroCardsShowOpenOnPhysicalAndRailActivityWithExplicitStatus() {
        StageMenuPresentation paused = new StageMenuPresentation(true, false, false, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL,
                StageMenuPresentation.Command.RAIL_ACTIVITY), commands(paused.heroRows()));

        StageMenuPresentation.Row physical = row(paused, StageMenuPresentation.Command.OPEN_ON_PHYSICAL);
        assertEquals("切回原屏", physical.label);
        assertNull(physical.badge);
        assertEquals("当前应用移至物理主屏", physical.subtitle);
        assertFalse(physical.toggle);
        assertTrue(physical.enabled);
        assertFalse(physical.accentBackground());

        StageMenuPresentation.Row railOff = row(paused, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", railOff.label);
        assertEquals("省电", railOff.badge);
        assertEquals("已省电暂停 · 点此实时动", railOff.subtitle);
        assertTrue(railOff.warmHint);
        assertEquals(StageMenuPresentation.Row.WARN_BORDER, railOff.borderColor());

        StageMenuPresentation active = new StageMenuPresentation(true, false, true, true);
        StageMenuPresentation.Row railOn = row(active, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", railOn.label);
        assertEquals("实时", railOn.badge);
        assertEquals("实时运行中 · 耗电略增", railOn.subtitle);
        assertFalse(railOn.warmHint);
        assertTrue(railOn.accentBackground());
        assertEquals(WorkbenchUi.ACCENT, railOn.backgroundColor());
        assertEquals(WorkbenchUi.ON_ACCENT, railOn.labelColor());
    }

    @Test public void nonEditableRailActivityOnLegacyApiStaysVisibleAndDisabled() {
        StageMenuPresentation legacy = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, true, false, false, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(legacy.heroRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation parallel = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, false, true, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(parallel.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation.Row rail = row(legacy, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", rail.label);
        assertEquals("常开", rail.badge);
        assertEquals("当前系统保持实时运行", rail.subtitle);
        assertTrue(rail.checked);
        assertFalse(rail.enabled);
        assertFalse(rail.accentBackground());
    }

    @Test public void openOnPhysicalAndFullscreenAspectRespectHasAppState() {
        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, true);
        assertFalse(row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).enabled);
        assertEquals("打开应用后可切回原屏", row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).subtitle);
        assertFalse(empty.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
        assertTrue(empty.aspectOptionEnabled(StageMenuPresentation.AspectOption.AUTO));

        StageMenuPresentation emptyFullscreen = new StageMenuPresentation(false, false, true, true);
        assertTrue(emptyFullscreen.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
        assertEquals(StageMenuPresentation.AspectOption.FULLSCREEN, emptyFullscreen.aspectOption());

        StageMenuPresentation withApp = new StageMenuPresentation(true, false, false, true);
        assertTrue(row(withApp, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).enabled);
        assertTrue(withApp.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
    }

    @Test public void parallelModeHidesRailActivityCardAndStageDirectControls() {
        StageMenuPresentation presentation = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_11, false, true, true, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
        assertEquals("多任务平铺", presentation.modeRow().label);
        assertEquals("切台前", presentation.modeRow().badge);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.PIN_PARALLEL_MENUS),
                commands(presentation.heroRows()));
        assertEquals("沉浸全屏", row(presentation, StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
        StageMenuPresentation.Row menus = row(presentation, StageMenuPresentation.Command.PIN_PARALLEL_MENUS);
        assertTrue(menus.toggle && menus.checked && menus.enabled);
        assertEquals("三点常驻", menus.label);
        assertTrue(menus.contentDescription(null).contains("已开启"));
        assertFalse(presentation.showsStageDirectControls());
        assertEquals("背景与输入法", row(presentation, StageMenuPresentation.Command.APPEARANCE).label);
    }

    @Test public void unpinnedWindowMenusExplainHowToRevealThemEvenInFullscreen() {
        StageMenuPresentation full = new StageMenuPresentation(true, false, true, false,
                PlatformCapabilities.ANDROID_10, false, true, false, ScreenOnMode.PRIMARY, false, false,
                WorkspaceStyle.DEFAULT, false);
        StageMenuPresentation.Row menus = row(full, StageMenuPresentation.Command.PIN_PARALLEL_MENUS);
        assertTrue(menus.enabled && menus.toggle);
        assertFalse(menus.checked);
        assertEquals("随 Dock 显示", menus.subtitle);
        assertTrue(menus.contentDescription(null).contains("已关闭"));
        assertTrue(row(full, StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).checked);
    }

    @Test public void railPositionOptionsIncludeTopOnBothPhonePortraitAndTablets() {
        List<StageMenuPresentation.RailPosition> expected = Arrays.asList(
                StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.BOTTOM,
                StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.RIGHT,
                StageMenuPresentation.RailPosition.HIDDEN);
        assertEquals(expected, StageMenuPresentation.RailPosition.options());

        // Default style has topRail=false, topRailInPhonePortrait=true:
        // phone portrait defaults to TOP; tablets and landscape default to LEFT.
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(WorkspaceStyle.DEFAULT, true));
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(WorkspaceStyle.DEFAULT, false));
    }

    @Test public void applyingRailPositionInPhonePortraitAndTabletPreservesUnrelatedPreferences() {
        WorkspaceStyle initial = WorkspaceStyle.DEFAULT;
        WorkspaceStyle phoneLeft = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeft.railHidden);
        assertFalse(phoneLeft.topRailInPhonePortrait);
        assertFalse(phoneLeft.topRail);
        assertFalse(phoneLeft.railRight);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeft, true));

        WorkspaceStyle phoneTop = StageMenuPresentation.RailPosition.apply(
                phoneLeft, StageMenuPresentation.RailPosition.TOP, true);
        assertFalse(phoneTop.railHidden);
        assertTrue(phoneTop.topRailInPhonePortrait);
        assertFalse(phoneTop.topRail);

        // Tablet / landscape (phonePortrait=false): tapping TOP enables topRail without breaking portrait preference.
        WorkspaceStyle tabletTop = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.TOP, false);
        assertFalse(tabletTop.railHidden);
        assertTrue(tabletTop.topRail);
        assertTrue(tabletTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(tabletTop, false));

        // Tablet / landscape: tapping RIGHT clears topRail while keeping phone portrait preference intact.
        WorkspaceStyle tabletRight = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.RIGHT, false);
        assertFalse(tabletRight.railHidden);
        assertFalse(tabletRight.topRail);
        assertTrue(tabletRight.railRight);
        assertTrue(tabletRight.topRailInPhonePortrait);

        // Phone portrait switching to LEFT clears only phone portrait topRail without clobbering landscape/tablet topRail.
        WorkspaceStyle phoneLeftWithLandscapeTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeftWithLandscapeTop.railHidden);
        assertFalse(phoneLeftWithLandscapeTop.topRailInPhonePortrait);
        assertTrue(phoneLeftWithLandscapeTop.topRail);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, true));
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, false));

        // Hiding preserves topRail, side, and portrait preferences.
        WorkspaceStyle hiddenFromTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.HIDDEN, false);
        assertTrue(hiddenFromTop.railHidden);
        assertTrue(hiddenFromTop.topRail);
        assertTrue(hiddenFromTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN,
                StageMenuPresentation.RailPosition.resolve(hiddenFromTop, false));
    }

    @Test public void hiddenRailDisablesCardStyleAndFullscreenIntegratesIntoAspectOptions() {
        assertEquals(Arrays.asList(
                StageMenuPresentation.AspectOption.AUTO,
                StageMenuPresentation.AspectOption.FULLSCREEN,
                StageMenuPresentation.AspectOption.RATIO_16_9,
                StageMenuPresentation.AspectOption.RATIO_16_10,
                StageMenuPresentation.AspectOption.RATIO_4_3,
                StageMenuPresentation.AspectOption.RATIO_1_1),
                Arrays.asList(StageMenuPresentation.AspectOption.values()));

        WorkspaceStyle hiddenStyle = WorkspaceStyle.DEFAULT.withRailHidden(true).withAspectRatio(16f / 9f);
        StageMenuPresentation hiddenNormal = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false, ScreenOnMode.PRIMARY, false, true, hiddenStyle, true);
        assertFalse(hiddenNormal.cardStyleEnabled());
        assertTrue(hiddenNormal.aspectRatioEnabled());
        assertEquals(StageMenuPresentation.AspectOption.RATIO_16_9, hiddenNormal.aspectOption());
        assertEquals("16:9 居中", hiddenNormal.aspectRatioSummary());

        StageMenuPresentation full = new StageMenuPresentation(
                true, false, true, false, PlatformCapabilities.ANDROID_11, true, false, false, ScreenOnMode.PRIMARY, false, true, hiddenStyle, true);
        assertTrue(full.aspectRatioEnabled());
        assertEquals(StageMenuPresentation.AspectOption.FULLSCREEN, full.aspectOption());
        assertEquals("全屏铺满 · 隐藏 Dock", full.aspectRatioSummary());
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.AUTO));
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.RATIO_16_9));
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
    }

    @Test public void stageQuickActionsAndMorePanelSeparateHighAndLowFrequencyCommands() {
        StageMenuPresentation single = new StageMenuPresentation(true, false, false, false);
        assertTrue(single.showsBackButton());
        assertEquals("台前调度", single.modeRow().label);
        assertEquals("切多任务", single.modeRow().badge);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.SPLIT_CARD,
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(single.quickActionRows()));
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.CUSTOMIZE_MENU,
                StageMenuPresentation.Command.NEW_WINDOW,
                StageMenuPresentation.Command.DOCK_SETTINGS,
                StageMenuPresentation.Command.KEEP_SCREEN_ON,
                StageMenuPresentation.Command.POWER_OVERLAY,
                StageMenuPresentation.Command.SHORTCUTS,
                StageMenuPresentation.Command.CANVAS_BUDGET), commands(single.moreRows()));

        StageMenuPresentation multi = new StageMenuPresentation(true, true, false, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.LAYOUT,
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(multi.quickActionRows()));
        assertEquals("分屏与布局", row(multi, StageMenuPresentation.Command.LAYOUT).label);
        assertFalse(commands(multi.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertFalse(commands(multi.moreRows()).contains(StageMenuPresentation.Command.NEW_WINDOW));

        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, false);
        assertFalse(empty.showsBackButton());
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(empty.quickActionRows()));
        assertFalse(commands(empty.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
    }

    @Test public void parallelModeActionRowsIncludeOptionalPairAxisAndKeepOpenOnPhysicalInMore() {
        StageMenuPresentation parallelTwo = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, true, true, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.PARALLEL_PAIR_AXIS,
                StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH), commands(parallelTwo.modeActionRows()));
        assertTrue(commands(parallelTwo.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));

        StageMenuPresentation parallelThree = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, true, false, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH), commands(parallelThree.modeActionRows()));
    }

    @Test public void moreRowsReflectScreenOnChoiceAndPowerOverlayToggle() {
        StageMenuPresentation enabled = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false, ScreenOnMode.ALWAYS, true, true, WorkspaceStyle.DEFAULT, false);
        StageMenuPresentation.Row screenOn = row(enabled, StageMenuPresentation.Command.KEEP_SCREEN_ON);
        StageMenuPresentation.Row overlay = row(enabled, StageMenuPresentation.Command.POWER_OVERLAY);
        assertFalse(screenOn.toggle);
        assertEquals("息屏策略", screenOn.label);
        assertEquals("始终常亮", screenOn.subtitle);
        assertEquals("按系统超时息屏", row(new StageMenuPresentation(true,false,false,false),
                StageMenuPresentation.Command.KEEP_SCREEN_ON).subtitle);
        assertEquals("按系统超时息屏", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 32));
        assertEquals("跟随主应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.PRIMARY, 33));
        assertEquals("跟随所有可见应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 36));
        assertTrue(overlay.toggle);
        assertTrue(overlay.checked);
    }

    @Test public void canvasBudgetRowReflectsUnlimitedState() {
        StageMenuPresentation limited = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true, false);
        StageMenuPresentation.Row limitedRow = row(limited, StageMenuPresentation.Command.CANVAS_BUDGET);
        assertEquals("无预算限制", limitedRow.label);
        assertTrue(limitedRow.toggle);
        assertFalse(limitedRow.checked);
        StageMenuPresentation unlimited = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true, true);
        assertTrue(row(unlimited, StageMenuPresentation.Command.CANVAS_BUDGET).checked);
    }

    @Test public void checkedButDisabledStateCardDoesNotUseAccent() {
        StageMenuPresentation.Row row = new StageMenuPresentation.Row(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN, "工作台全屏", "已开", "已铺满", true, true, false, false);
        assertFalse(row.accentBackground());
        assertEquals(WorkbenchUi.TILE, row.backgroundColor());
        assertEquals(WorkbenchUi.LINE, row.borderColor());
        assertEquals(WorkbenchUi.ACCENT, row.iconColor());
        assertEquals(WorkbenchUi.INK, row.labelColor());
    }

    @Test public void memorySummaryFormatsAvailableAndTotalSystemMemory() {
        assertEquals("正在采样", StageMenuPresentation.memorySummary(-1, -1, false));
        assertEquals("暂不可用", StageMenuPresentation.memorySummary(-1, -1, true));
        assertEquals("暂不可用", StageMenuPresentation.memorySummary(512 * 1024, 0, true));
        assertEquals("6.4 / 15.2 GB", StageMenuPresentation.memorySummary(
                Math.round(6.4 * 1024 * 1024), Math.round(15.2 * 1024 * 1024), false));
        assertEquals("680 MB / 15.2 GB", StageMenuPresentation.memorySummary(
                680 * 1024, Math.round(15.2 * 1024 * 1024), true));
        assertEquals("512 / 960 MB", StageMenuPresentation.memorySummary(512 * 1024, 960 * 1024, true));
        assertEquals("12.0 / 12.0 GB", StageMenuPresentation.memorySummary(14L * 1024 * 1024, 12L * 1024 * 1024, true));
    }

    private static StageMenuPresentation.Row row(StageMenuPresentation presentation, StageMenuPresentation.Command command) {
        if (presentation.modeRow().command == command) return presentation.modeRow();
        for (StageMenuPresentation.Row row : presentation.heroRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.modeActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.quickActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.moreRows()) if (row.command == command) return row;
        throw new AssertionError("Missing " + command);
    }

    private static List<StageMenuPresentation.Command> commands(List<StageMenuPresentation.Row> rows) {
        List<StageMenuPresentation.Command> result = new ArrayList<>();
        for (StageMenuPresentation.Row row : rows) result.add(row.command);
        return result;
    }

    @Test public void bottomPositionSurvivesStyleEditsAndKeepsPhonePreferenceIndependent() {
        WorkspaceStyle tablet = StageMenuPresentation.RailPosition.apply(WorkspaceStyle.DEFAULT,
                StageMenuPresentation.RailPosition.BOTTOM, false);
        assertEquals(StageMenuPresentation.RailPosition.TOP, StageMenuPresentation.RailPosition.resolve(tablet, true));
        WorkspaceStyle edited = tablet.withCardMode(2).withAspectRatio(1).withRailHidden(true);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN, StageMenuPresentation.RailPosition.resolve(edited, false));
        WorkspaceStyle both = StageMenuPresentation.RailPosition.apply(edited, StageMenuPresentation.RailPosition.BOTTOM, true);
        assertEquals(StageMenuPresentation.RailPosition.BOTTOM, StageMenuPresentation.RailPosition.resolve(both, false));
        WorkspaceStyle right = StageMenuPresentation.RailPosition.apply(both, StageMenuPresentation.RailPosition.RIGHT, false);
        assertEquals(StageMenuPresentation.RailPosition.RIGHT, StageMenuPresentation.RailPosition.resolve(right, false));
        assertEquals(StageMenuPresentation.RailPosition.BOTTOM, StageMenuPresentation.RailPosition.resolve(right, true));
    }

    @Test public void directTabsCardStylesAndFourEdgeTiltStateReflectStyle() {
        assertEquals(Arrays.asList(
                StageMenuPresentation.DirectTab.RAIL,
                StageMenuPresentation.DirectTab.PRIMARY),
                Arrays.asList(StageMenuPresentation.DirectTab.values()));
        assertEquals(Arrays.asList(
                StageMenuPresentation.CardStyleOption.DEFAULT,
                StageMenuPresentation.CardStyleOption.COMPACT,
                StageMenuPresentation.CardStyleOption.ICONS,
                StageMenuPresentation.CardStyleOption.CUSTOM),
                Arrays.asList(StageMenuPresentation.CardStyleOption.values()));
        assertEquals(Arrays.asList(
                StageMenuPresentation.RailTiltOption.TILTED,
                StageMenuPresentation.RailTiltOption.FLAT),
                Arrays.asList(StageMenuPresentation.RailTiltOption.values()));

        // All four visible edges support tilt in default/compact/custom modes.
        for (StageMenuPresentation.RailPosition pos : Arrays.asList(
                StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.BOTTOM,
                StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.RIGHT)) {
            WorkspaceStyle edgeStyle = StageMenuPresentation.RailPosition.apply(
                    WorkspaceStyle.DEFAULT.withCardMode(WorkspaceStyle.CARDS_CUSTOM), pos, false);
            StageMenuPresentation menu = new StageMenuPresentation(
                    true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                    ScreenOnMode.PRIMARY, false, true, edgeStyle, false);
            assertTrue(menu.railTiltEnabled());
            assertEquals(StageMenuPresentation.RailTiltOption.TILTED, menu.railTilt());
            assertEquals(StageMenuPresentation.CardStyleOption.CUSTOM, menu.cardStyle());
            assertEquals("背景与输入法", row(menu, StageMenuPresentation.Command.APPEARANCE).label);
        }

        // Icons-only and hidden rail disable tilt.
        StageMenuPresentation icons = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT.withCardMode(WorkspaceStyle.CARDS_ICONS), false);
        assertTrue(icons.cardStyleEnabled());
        assertFalse(icons.railTiltEnabled());

        StageMenuPresentation hidden = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT.withRailHidden(true).withFlatRail(true), false);
        assertFalse(hidden.cardStyleEnabled());
        assertFalse(hidden.railTiltEnabled());
        assertEquals(StageMenuPresentation.RailTiltOption.FLAT, hidden.railTilt());
    }

    @Test public void customHeroSlotsDeduplicateQuickActionsAndFallbackReplacedItemsIntoMore() {
        MenuSlots custom = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.POWER_OVERLAY)
                .withStageHero(1, MenuSlotAction.APP_COMBINATIONS);
        StageMenuPresentation p = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, true, true, WorkspaceStyle.DEFAULT, false, custom, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.POWER_OVERLAY,
                StageMenuPresentation.Command.APP_COMBINATIONS), commands(p.heroRows()));
        assertEquals(0, p.heroRows().get(0).slotIndex);
        assertEquals(1, p.heroRows().get(1).slotIndex);
        assertTrue(p.heroRows().get(0).checked);

        // APP_COMBINATIONS promoted to hero must not duplicate in quick actions.
        assertFalse(commands(p.quickActionRows()).contains(StageMenuPresentation.Command.APP_COMBINATIONS));
        // Replaced OPEN_ON_PHYSICAL & RAIL_ACTIVITY automatically fall back to More Settings; POWER_OVERLAY removed from More.
        List<StageMenuPresentation.Command> more = commands(p.moreRows());
        assertEquals(StageMenuPresentation.Command.CUSTOMIZE_MENU, more.get(0));
        assertTrue(more.contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertTrue(more.contains(StageMenuPresentation.Command.RAIL_ACTIVITY));
        assertFalse(more.contains(StageMenuPresentation.Command.POWER_OVERLAY));
        assertFalse(more.contains(StageMenuPresentation.Command.APP_COMBINATIONS));
    }

    @Test public void emptyHeroSlotsCollapseAndPreserveSlotIndexAndReachability() {
        MenuSlots singleRight = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.EMPTY)
                .withStageHero(1, MenuSlotAction.DOCK_VISIBLE);
        StageMenuPresentation normal = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, singleRight, true);
        assertEquals(1, normal.heroRows().size());
        assertEquals(StageMenuPresentation.Command.DOCK_VISIBLE, normal.heroRows().get(0).command);
        assertEquals(1, normal.heroRows().get(0).slotIndex);
        assertTrue(normal.heroRows().get(0).enabled && normal.heroRows().get(0).checked);
        assertEquals("已启用 · 点此隐藏", normal.heroRows().get(0).subtitle);
        assertTrue(commands(normal.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertTrue(commands(normal.moreRows()).contains(StageMenuPresentation.Command.RAIL_ACTIVITY));

        // Fullscreen disables DOCK_VISIBLE in stage mode.
        StageMenuPresentation full = new StageMenuPresentation(
                true, false, true, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, singleRight, true);
        assertFalse(full.heroRows().get(0).enabled);
        assertEquals("全屏时自动隐藏 Dock", full.heroRows().get(0).subtitle);

        // Both empty collapses hero row completely while keeping every feature in More.
        MenuSlots bothEmpty = singleRight.withStageHero(1, MenuSlotAction.EMPTY);
        StageMenuPresentation collapsed = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, bothEmpty, true);
        assertTrue(collapsed.heroRows().isEmpty());
        assertTrue(commands(collapsed.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertTrue(commands(collapsed.moreRows()).contains(StageMenuPresentation.Command.RAIL_ACTIVITY));
    }

    @Test public void parallelCustomHeroSlotsFallbackUnpinnedAndSkipPhysicalOnAndroid10() {
        MenuSlots parallelCustom = MenuSlots.DEFAULT
                .withParallelHero(0, MenuSlotAction.OPEN_ON_PHYSICAL)
                .withParallelHero(1, MenuSlotAction.KEEP_SCREEN_ON);
        StageMenuPresentation api30 = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, true, true,
                ScreenOnMode.ALWAYS, false, true, WorkspaceStyle.DEFAULT, false, parallelCustom, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL,
                StageMenuPresentation.Command.KEEP_SCREEN_ON), commands(api30.heroRows()));
        assertTrue(api30.heroRows().get(1).checked);
        List<StageMenuPresentation.Command> more = commands(api30.moreRows());
        assertTrue(more.contains(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN));
        assertTrue(more.contains(StageMenuPresentation.Command.PIN_PARALLEL_MENUS));
        assertFalse(more.contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertFalse(more.contains(StageMenuPresentation.Command.KEEP_SCREEN_ON));

        // Android 10 skips OPEN_ON_PHYSICAL while preserving slot index 1 for KEEP_SCREEN_ON.
        StageMenuPresentation api29 = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_10, false, true, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, parallelCustom, true);
        assertEquals(1, api29.heroRows().size());
        assertEquals(StageMenuPresentation.Command.KEEP_SCREEN_ON, api29.heroRows().get(0).command);
        assertEquals(1, api29.heroRows().get(0).slotIndex);
    }

    @Test public void promotedAppearanceDoesNotDuplicateOrReplaceDirectRailAndPrimaryControls() {
        MenuSlots slots = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.APPEARANCE)
                .withStageHero(1, MenuSlotAction.DOCK_VISIBLE);
        WorkspaceStyle style = WorkspaceStyle.DEFAULT.withCardMode(WorkspaceStyle.CARDS_CUSTOM)
                .withFlatRail(true).withAspectRatio(1f);
        for (boolean fullscreen : new boolean[] {false, true}) {
            StageMenuPresentation menu = new StageMenuPresentation(
                    true, false, fullscreen, false, PlatformCapabilities.ANDROID_11, true, false, false,
                    ScreenOnMode.PRIMARY, false, true, style, true, slots, true);
            assertTrue(menu.showsStageDirectControls());
            assertEquals(StageMenuPresentation.CardStyleOption.CUSTOM, menu.cardStyle());
            assertEquals(StageMenuPresentation.RailTiltOption.FLAT, menu.railTilt());
            assertEquals(fullscreen ? StageMenuPresentation.AspectOption.FULLSCREEN
                    : StageMenuPresentation.AspectOption.RATIO_1_1, menu.aspectOption());
            StageMenuPresentation.Row appearance = menu.heroRows().get(0);
            assertEquals(StageMenuPresentation.Command.APPEARANCE, appearance.command);
            assertEquals("背景与输入法", appearance.label);
            assertEquals("壁纸 / 配色 / 输入法", appearance.subtitle);
            assertFalse(commands(menu.quickActionRows()).contains(appearance.command));
            assertFalse(commands(menu.moreRows()).contains(appearance.command));
            assertEquals(!fullscreen, row(menu, StageMenuPresentation.Command.DOCK_VISIBLE).enabled);
        }
    }
}
