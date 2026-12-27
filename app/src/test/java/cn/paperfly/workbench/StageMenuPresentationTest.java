package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageMenuPresentationTest {
    @Test public void notificationSettingsRequireAnActivityIntentCheckAndStayInMore() {
        for (int sdk : new int[]{29, 30, 31, 36}) {
            for (WorkspaceMode mode : WorkspaceMode.values()) {
                StageMenuPresentation menu = new StageMenuPresentation(true, false, false, false, sdk,
                        mode == WorkspaceMode.STAGE, mode, false, ScreenOnMode.PRIMARY, false, true,
                        WorkspaceStyle.DEFAULT, false);
                assertEquals(sdk >= 31, commands(menu.moreRows()).contains(StageMenuPresentation.Command.NOTIFICATION_ROUTING));
                assertFalse(commands(menu.quickActionRows()).contains(StageMenuPresentation.Command.NOTIFICATION_ROUTING));
            }
        }
    }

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
        assertEquals("应用栏活跃", railOff.label);
        assertEquals("省电", railOff.badge);
        assertEquals("退栏自动暂停", railOff.subtitle);
        assertTrue(railOff.warmHint);
        assertEquals(StageMenuPresentation.Row.WARN_BORDER, railOff.borderColor());

        StageMenuPresentation active = new StageMenuPresentation(true, false, true, true);
        StageMenuPresentation.Row railOn = row(active, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("应用栏活跃", railOn.label);
        assertEquals("实时", railOn.badge);
        assertEquals("实时运行中 · 耗电略增", railOn.subtitle);
        assertFalse(railOn.warmHint);
        assertTrue(railOn.accentBackground());
        assertEquals(WorkbenchUi.ACCENT, railOn.backgroundColor());
        assertEquals(WorkbenchUi.ON_ACCENT, railOn.labelColor());
    }

    @Test public void nonEditableRailActivityOnLegacyApiStaysVisibleAndDisabled() {
        StageMenuPresentation legacy = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(legacy.heroRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation parallel = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, false, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(parallel.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation.Row rail = row(legacy, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("应用栏活跃", rail.label);
        assertEquals("常开", rail.badge);
        assertEquals("当前系统保持实时运行", rail.subtitle);
        assertTrue(rail.checked);
        assertFalse(rail.enabled);
        assertFalse(rail.accentBackground());
    }

    @Test public void openOnPhysicalRespectsHasAppAndAspectOptionsExcludeDuplicateFullscreen() {
        assertEquals(Arrays.asList(
                StageMenuPresentation.AspectOption.AUTO,
                StageMenuPresentation.AspectOption.RATIO_16_9,
                StageMenuPresentation.AspectOption.RATIO_16_10,
                StageMenuPresentation.AspectOption.RATIO_4_3,
                StageMenuPresentation.AspectOption.RATIO_1_1),
                Arrays.asList(StageMenuPresentation.AspectOption.values()));

        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, true);
        assertFalse(row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).enabled);
        assertEquals("打开应用后可切回原屏", row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).subtitle);
        assertTrue(empty.aspectOptionEnabled(StageMenuPresentation.AspectOption.AUTO));
        assertTrue(empty.windowActionRows().isEmpty());

        StageMenuPresentation full = new StageMenuPresentation(true, false, true, true);
        assertEquals("工作台全屏铺满", full.aspectRatioSummary());
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.RATIO_16_9));
    }

    @Test public void nonRailModesHideRailActivityCardAndPcDesktopOmitsRedundantFullscreenHero() {
        for (WorkspaceMode mode : Arrays.asList(
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.OPEN_CANVAS,
                WorkspaceMode.SPATIAL_CANVAS)) {
            StageMenuPresentation presentation = new StageMenuPresentation(
                    true, false, false, true, PlatformCapabilities.ANDROID_11, false, mode, true,
                    ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
            StageMenuPresentation.Command partner = switch (mode) {
                case PARALLEL -> StageMenuPresentation.Command.PIN_PARALLEL_MENUS;
                case WORKBENCH_WINDOWS -> StageMenuPresentation.Command.HYPER_ARRANGE;
                case OPEN_CANVAS -> StageMenuPresentation.Command.OPEN_CANVAS_LAYOUT;
                case SPATIAL_CANVAS -> StageMenuPresentation.Command.SPATIAL_SETTINGS;
                default -> throw new AssertionError(mode);
            };
            assertEquals(Arrays.asList(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN, partner),
                    commands(presentation.heroRows()));
            assertEquals("隐藏顶部状态栏", presentation.heroRows().get(0).subtitle);
            assertEquals("沉浸全屏", row(presentation, StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
            assertFalse(presentation.showsStageDirectControls());
            assertEquals("背景与输入", row(presentation, StageMenuPresentation.Command.APPEARANCE).label);
        }

        // PC_DESKTOP should not show a permanently-on fake fullscreen hero toggle.
        StageMenuPresentation desktop = new StageMenuPresentation(
                true, true, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.PC_DESKTOP, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Collections.singletonList(StageMenuPresentation.Command.DESKTOP_SETTINGS), commands(desktop.heroRows()));
        assertFalse(commands(desktop.heroRows()).contains(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN));
        assertTrue(desktop.heroRows().get(0).subtitle.contains("重载画面"));
        assertTrue(desktop.modeActionRows().isEmpty());
        assertEquals(Arrays.asList(StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL), commands(desktop.windowActionRows()));
        assertFalse(commands(desktop.windowActionRows()).contains(StageMenuPresentation.Command.LAYOUT));
        assertFalse(commands(desktop.windowActionRows()).contains(StageMenuPresentation.Command.SPLIT_CARD));

        StageMenuPresentation emptyDesktop = new StageMenuPresentation(
                false, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.PC_DESKTOP, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertTrue(emptyDesktop.heroRows().isEmpty());
    }

    @Test public void tileMenuToggleReflectsItsPreferenceEvenInFullscreen() {
        for (boolean pinned : new boolean[]{true, false}) {
            StageMenuPresentation menu = new StageMenuPresentation(
                    true, false, true, true, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.PARALLEL, true,
                    ScreenOnMode.PRIMARY, false, pinned, WorkspaceStyle.DEFAULT, true);
            StageMenuPresentation.Row row = row(menu, StageMenuPresentation.Command.PIN_PARALLEL_MENUS);
            assertEquals(pinned, row.checked);
            assertTrue(row.enabled);
            assertEquals("三点常驻", row.label);
        }
    }

    @Test public void onlySpatialCanvasOffersSlicingForAnActiveWindow() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            for (boolean hasApp : new boolean[]{false, true}) {
                StageMenuPresentation menu = new StageMenuPresentation(
                        hasApp, false, false, false, PlatformCapabilities.ANDROID_11, true, mode, false,
                        ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
                assertEquals(mode.name(), hasApp && mode == WorkspaceMode.SPATIAL_CANVAS,
                        commands(menu.windowActionRows()).contains(StageMenuPresentation.Command.SLICE_WINDOW));
            }
        }
    }

    @Test public void boardSettingsAreAvailableWithAllAppsSleeping() {
        StageMenuPresentation board = new StageMenuPresentation(
                false, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.SPATIAL_CANVAS, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.SPATIAL_SETTINGS), commands(board.heroRows()));
        assertFalse(board.heroRows().get(0).enabled);
        assertEquals("无限屏设置", board.heroRows().get(1).label);
        assertTrue(board.heroRows().get(1).enabled);
        assertEquals(Collections.singletonList(StageMenuPresentation.Command.HIDE_DOCK),
                commands(board.windowActionRows()));
    }

    @Test public void oneStepModeKeepsRailActivityCardWithoutStageRailDirectControls() {
        StageMenuPresentation oneStep = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.ONE_STEP, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.RAIL_ACTIVITY), commands(oneStep.heroRows()));
        assertFalse(oneStep.showsStageDirectControls());
    }

    @Test public void railPositionOptionsIncludeTopAndBottomOnBothPhonePortraitAndTablets() {
        List<StageMenuPresentation.RailPosition> expected = Arrays.asList(
                StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.BOTTOM,
                StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.RIGHT,
                StageMenuPresentation.RailPosition.HIDDEN);
        assertEquals(expected, StageMenuPresentation.RailPosition.options());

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

        WorkspaceStyle tabletTop = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.TOP, false);
        assertFalse(tabletTop.railHidden);
        assertTrue(tabletTop.topRail);
        assertTrue(tabletTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(tabletTop, false));

        WorkspaceStyle tabletRight = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.RIGHT, false);
        assertFalse(tabletRight.railHidden);
        assertFalse(tabletRight.topRail);
        assertTrue(tabletRight.railRight);
        assertTrue(tabletRight.topRailInPhonePortrait);

        WorkspaceStyle phoneLeftWithLandscapeTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeftWithLandscapeTop.railHidden);
        assertFalse(phoneLeftWithLandscapeTop.topRailInPhonePortrait);
        assertTrue(phoneLeftWithLandscapeTop.topRail);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, true));
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, false));

        WorkspaceStyle hiddenFromTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.HIDDEN, false);
        assertTrue(hiddenFromTop.railHidden);
        assertTrue(hiddenFromTop.topRail);
        assertTrue(hiddenFromTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN,
                StageMenuPresentation.RailPosition.resolve(hiddenFromTop, false));
    }

    @Test public void stageWindowActionsStableWorkspaceGridAndMorePanelSeparation() {
        StageMenuPresentation single = new StageMenuPresentation(true, false, false, false);
        assertTrue(single.showsBackButton());
        assertEquals("台前调度", single.modeRow().label);
        assertEquals("切换模式", single.modeRow().badge);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.SPLIT_CARD,
                StageMenuPresentation.Command.STAGE_ENLARGE,
                StageMenuPresentation.Command.NEW_WINDOW), commands(single.windowActionRows()));
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.SCENE_PRESETS,
                StageMenuPresentation.Command.TRANSFER_SHELF,
                StageMenuPresentation.Command.APPEARANCE), commands(single.quickActionRows()));
        assertEquals(StageMenuPresentation.Command.MORE_SETTINGS, single.moreEntryRow().command);
        assertEquals("全部工作台设置", single.moreEntryRow().label);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.CUSTOMIZE_MENU,
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.NEW_WINDOW,
                StageMenuPresentation.Command.DOCK_SETTINGS,
                StageMenuPresentation.Command.FLOATING_HUB_SETTINGS,
                StageMenuPresentation.Command.KEEP_SCREEN_ON,
                StageMenuPresentation.Command.POWER_OVERLAY,
                StageMenuPresentation.Command.SHORTCUTS,
                StageMenuPresentation.Command.EXTERNAL_DISPLAY,
                StageMenuPresentation.Command.CANVAS_BUDGET), commands(single.moreRows()));

        StageMenuPresentation multi = new StageMenuPresentation(true, true, false, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.LAYOUT,
                StageMenuPresentation.Command.STAGE_ENLARGE), commands(multi.windowActionRows()));
        assertEquals("分屏与布局", row(multi, StageMenuPresentation.Command.LAYOUT).label);
        assertFalse(commands(multi.moreRows()).contains(StageMenuPresentation.Command.NEW_WINDOW));

        MenuSlots noPhysicalHero = MenuSlots.DEFAULT.withStageHero(0, MenuSlotAction.WORKSPACE_FULLSCREEN);
        StageMenuPresentation multiWithoutHeroPhysical = new StageMenuPresentation(
                true, true, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, noPhysicalHero, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.LAYOUT,
                StageMenuPresentation.Command.STAGE_ENLARGE,
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL), commands(multiWithoutHeroPhysical.windowActionRows()));

        // Even when hero cards are customized to APPEARANCE + APP_COMBINATIONS, the 2x2 workspace grid remains stable.
        MenuSlots custom = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.APPEARANCE)
                .withStageHero(1, MenuSlotAction.APP_COMBINATIONS);
        StageMenuPresentation customized = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, custom, true);
        assertEquals(4, customized.quickActionRows().size());
        assertTrue(commands(customized.moreRows()).contains(StageMenuPresentation.Command.RAIL_ACTIVITY));
        assertTrue(commands(customized.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
    }

    @Test public void responsiveViewportRulesAdaptShortLandscapeAndTallTablets() {
        // Short wide phone landscape uses two-column layout and keeps drawer collapsed.
        assertTrue(StageMenuPresentation.useTwoColumnLayout(760, 340));
        assertFalse(StageMenuPresentation.shouldAutoExpandDirectControls(340, true));

        // Portrait phones and tablets auto-expand Rail direct controls in single-column layout.
        assertFalse(StageMenuPresentation.useTwoColumnLayout(360, 620));
        assertTrue(StageMenuPresentation.shouldAutoExpandDirectControls(620, false));
        assertTrue(StageMenuPresentation.shouldAutoExpandDirectControls(780, false));

        // Tall tablet portrait also auto-expands the rail drawer.
        assertFalse(StageMenuPresentation.useTwoColumnLayout(720, 960));
        assertTrue(StageMenuPresentation.shouldAutoExpandDirectControls(960, false));

        // Tablet landscape (>= 520dp tall) stays single-column (460dp bounded dialog).
        assertFalse(StageMenuPresentation.useTwoColumnLayout(1024, 640));
    }

    @Test public void modeActionsAndCommonWindowShortcutsHaveStableOrder() {
        for (WorkspaceMode mode : Arrays.asList(WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS)) {
            StageMenuPresentation menu = new StageMenuPresentation(
                    true, false, false, false, 36, false, mode, true, ScreenOnMode.PRIMARY, false, true,
                    WorkspaceStyle.DEFAULT, true, MenuSlots.DEFAULT, false);
            List<StageMenuPresentation.Command> shortcuts = new ArrayList<>();
            if (mode == WorkspaceMode.SPATIAL_CANVAS) shortcuts.add(StageMenuPresentation.Command.SLICE_WINDOW);
            shortcuts.add(StageMenuPresentation.Command.REVEAL_DOCK);
            if (mode != WorkspaceMode.WORKBENCH_WINDOWS) shortcuts.add(StageMenuPresentation.Command.FOCUS_WORKBENCH);
            shortcuts.add(StageMenuPresentation.Command.OPEN_ON_PHYSICAL);
            assertEquals(mode.name(), shortcuts, commands(menu.windowActionRows()));
            assertEquals("展开 Dock", row(menu, StageMenuPresentation.Command.REVEAL_DOCK).label);
            assertTrue(commands(menu.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
            assertEquals("外屏 · Dock · 悬浮胶囊", menu.moreEntryRow().subtitle);
            if (mode == WorkspaceMode.PARALLEL || mode == WorkspaceMode.OPEN_CANVAS) {
                assertEquals(Arrays.asList(mode == WorkspaceMode.PARALLEL
                                ? StageMenuPresentation.Command.PARALLEL_PAIR_AXIS
                                : StageMenuPresentation.Command.OPEN_CANVAS_OVERVIEW,
                        StageMenuPresentation.Command.REPLACE_TILE), commands(menu.modeActionRows()));
            } else {
                assertTrue(menu.modeActionRows().isEmpty());
            }
        }
    }

    @Test public void singleTileAndCustomizedHeroesDoNotDuplicateControls() {
        StageMenuPresentation single = new StageMenuPresentation(
                true, false, false, false, 29, false, WorkspaceMode.PARALLEL, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertTrue(single.modeActionRows().isEmpty());
        assertEquals(Arrays.asList(StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.HIDE_DOCK, StageMenuPresentation.Command.FOCUS_WORKBENCH),
                commands(single.windowActionRows()));
        assertEquals("收起 Dock", row(single, StageMenuPresentation.Command.HIDE_DOCK).label);
        MenuSlots custom = MenuSlots.DEFAULT.withParallelHero(0, MenuSlotAction.DOCK_VISIBLE)
                .withParallelHero(1, MenuSlotAction.OPEN_ON_PHYSICAL);
        StageMenuPresentation menu = new StageMenuPresentation(
                true, false, false, false, 36, false, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, custom, true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.HIDE_DOCK,
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL), commands(menu.heroRows()));
        assertEquals(0, menu.heroRows().get(0).slotIndex);
        StageMenuPresentation closed = new StageMenuPresentation(
                true, false, true, false, 36, false, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, custom, false);
        assertEquals(StageMenuPresentation.Command.REVEAL_DOCK, closed.heroRows().get(0).command);
        assertEquals(commands(menu.windowActionRows()), commands(closed.windowActionRows()));
        assertEquals(Collections.singletonList(StageMenuPresentation.Command.FOCUS_WORKBENCH),
                commands(menu.windowActionRows()));
        assertTrue(commands(menu.moreRows()).contains(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN));
    }

    @Test public void floatingDockRefreshAfterPauseKeepsSlotAndChangesTarget() {
        for (int slot : new int[]{-1, 0, 1}) {
            StageMenuPresentation.Row shown = StageMenuPresentation.floatingDockRow(true, slot);
            assertTrue(shown.isFloatingDock());
            assertEquals(StageMenuPresentation.Command.HIDE_DOCK, shown.command);
            StageMenuPresentation.Row resumed = StageMenuPresentation.floatingDockRow(false, shown.slotIndex);
            assertTrue(resumed.isFloatingDock());
            assertEquals(StageMenuPresentation.Command.REVEAL_DOCK, resumed.command);
            assertEquals(slot, resumed.slotIndex);
            if (slot < 0) {
                assertEquals("收起 Dock", shown.label);
                assertEquals("展开 Dock", resumed.label);
            } else {
                assertTrue(shown.checked);
                assertFalse(resumed.checked);
                assertEquals("平铺 Dock 已收起", resumed.subtitle);
            }
        }
        assertFalse(StageMenuPresentation.dockVisibleRow(true, false, false).isFloatingDock());
    }

    @Test public void hintsDescribeOnlyAvailableLayoutOptions() {
        StageMenuPresentation.LayoutInfo one = new StageMenuPresentation.LayoutInfo(1, false, false);
        StageMenuPresentation.LayoutInfo two = new StageMenuPresentation.LayoutInfo(2, false, true);
        StageMenuPresentation.LayoutInfo three = new StageMenuPresentation.LayoutInfo(3, false, false);
        StageMenuPresentation.LayoutInfo vertical = new StageMenuPresentation.LayoutInfo(2, true, true);
        assertEquals("添加第二个应用", one.ribbonHint());
        assertEquals("添加应用 · 恢复窗宽", two.ribbonHint());
        assertEquals("恢复列宽 · 平铺适屏", three.ribbonHint());
        assertEquals("左右连排 · 上下连排", vertical.ribbonHint());
        assertEquals("左右滑动切换窗口", two.modeHint(WorkspaceMode.WORKBENCH_WINDOWS));
        assertEquals("上下滑动切换窗口", vertical.modeHint(WorkspaceMode.WORKBENCH_WINDOWS));
        assertFalse(one.canvasHint().contains("双窗"));
        assertTrue(two.canvasHint().contains("双窗"));
        assertFalse(three.canvasHint().contains("双窗"));
    }

    @Test public void moreRowsReflectScreenOnChoiceAndPowerOverlayToggle() {
        StageMenuPresentation enabled = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.ALWAYS, true, true, WorkspaceStyle.DEFAULT, false);
        StageMenuPresentation.Row screenOn = row(enabled, StageMenuPresentation.Command.KEEP_SCREEN_ON);
        StageMenuPresentation.Row overlay = row(enabled, StageMenuPresentation.Command.POWER_OVERLAY);
        assertFalse(screenOn.toggle);
        assertEquals("息屏策略", screenOn.label);
        assertEquals("始终常亮", screenOn.subtitle);
        assertEquals("按系统超时息屏", row(new StageMenuPresentation(true, false, false, false),
                StageMenuPresentation.Command.KEEP_SCREEN_ON).subtitle);
        assertEquals("按系统超时息屏", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 32));
        assertEquals("跟随主应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.PRIMARY, 33));
        assertEquals("跟随所有可见应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 36));
        assertTrue(overlay.toggle);
        assertTrue(overlay.checked);
    }

    @Test public void canvasBudgetRowReflectsUnlimitedState() {
        StageMenuPresentation limited = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true, false, false);
        StageMenuPresentation.Row limitedRow = row(limited, StageMenuPresentation.Command.CANVAS_BUDGET);
        assertEquals("无预算限制", limitedRow.label);
        assertTrue(limitedRow.toggle);
        assertFalse(limitedRow.checked);
        StageMenuPresentation unlimited = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true, false, true);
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

    @Test public void customHeroSlotsAndRailTiltSyncWithMorePanelFallback() {
        MenuSlots customSlots = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.WORKSPACE_FULLSCREEN)
                .withStageHero(1, MenuSlotAction.DOCK_VISIBLE);
        WorkspaceStyle flatCustom = WorkspaceStyle.DEFAULT
                .withCardMode(WorkspaceStyle.CARDS_CUSTOM)
                .withFlatRail(true);
        StageMenuPresentation stage = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, flatCustom, false, customSlots, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.DOCK_VISIBLE), commands(stage.heroRows()));
        assertEquals("工作台全屏", row(stage, StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
        assertEquals(StageMenuPresentation.CardStyleOption.CUSTOM, stage.cardStyle());
        assertEquals(StageMenuPresentation.RailTiltOption.FLAT, stage.railTilt());
        assertTrue(stage.railTiltEnabled());
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.RAIL_ACTIVITY));
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.EXTERNAL_DISPLAY));

        StageMenuPresentation iconOnly = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT.withCardMode(WorkspaceStyle.CARDS_ICONS), false,
                MenuSlots.DEFAULT, true);
        assertFalse(iconOnly.railTiltEnabled());
    }

    @Test public void stageEnlargeWindowActionTracksStateAndStaysScopedToStageMode() {
        MenuSlots withDockHero = MenuSlots.DEFAULT.withStageHero(1, MenuSlotAction.DOCK_VISIBLE);
        StageMenuPresentation normal = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, withDockHero, true, false);
        StageMenuPresentation.Row enlargeOff = row(normal, StageMenuPresentation.Command.STAGE_ENLARGE);
        assertEquals("放大主窗", enlargeOff.label);
        assertFalse(enlargeOff.checked);
        assertTrue(enlargeOff.enabled);
        assertTrue(row(normal, StageMenuPresentation.Command.DOCK_VISIBLE).enabled);

        StageMenuPresentation enlarged = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, withDockHero, true, true);
        StageMenuPresentation.Row enlargeOn = row(enlarged, StageMenuPresentation.Command.STAGE_ENLARGE);
        assertEquals("还原布局", enlargeOn.label);
        assertTrue(enlargeOn.checked);
        assertTrue(enlargeOn.enabled);
        assertEquals("临时放大铺满", enlarged.aspectRatioSummary());
        StageMenuPresentation.Row dockDuringEnlarge = row(enlarged, StageMenuPresentation.Command.DOCK_VISIBLE);
        assertFalse(dockDuringEnlarge.enabled);
        assertEquals("放大", dockDuringEnlarge.badge);

        // Hidden rail + fullscreen is already edge-to-edge, so STAGE_ENLARGE disables cleanly when not enlarged.
        StageMenuPresentation alreadyMax = new StageMenuPresentation(
                true, false, true, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT.withRailHidden(true), false,
                MenuSlots.DEFAULT, true, false);
        assertFalse(row(alreadyMax, StageMenuPresentation.Command.STAGE_ENLARGE).enabled);

        // Non-STAGE modes never emit STAGE_ENLARGE in windowActionRows.
        for (WorkspaceMode mode : Arrays.asList(
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.OPEN_CANVAS,
                WorkspaceMode.ONE_STEP, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.PC_DESKTOP)) {
            StageMenuPresentation other = new StageMenuPresentation(
                    true, false, false, false, PlatformCapabilities.ANDROID_11, false, mode, true,
                    ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true, true);
            assertFalse(other.stageEnlarged());
            assertFalse(commands(other.windowActionRows()).contains(StageMenuPresentation.Command.STAGE_ENLARGE));
        }
    }

    private static StageMenuPresentation.Row row(StageMenuPresentation presentation, StageMenuPresentation.Command command) {
        if (presentation.modeRow().command == command) return presentation.modeRow();
        for (StageMenuPresentation.Row row : presentation.heroRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.modeActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.windowActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.quickActionRows()) if (row.command == command) return row;
        if (presentation.moreEntryRow().command == command) return presentation.moreEntryRow();
        for (StageMenuPresentation.Row row : presentation.moreRows()) if (row.command == command) return row;
        throw new AssertionError("Missing " + command);
    }

    private static List<StageMenuPresentation.Command> commands(List<StageMenuPresentation.Row> rows) {
        List<StageMenuPresentation.Command> result = new ArrayList<>();
        for (StageMenuPresentation.Row row : rows) result.add(row.command);
        return result;
    }
}
