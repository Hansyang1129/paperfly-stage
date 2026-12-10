package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageMenuPresentationTest {
    @Test public void singleMemberContainsSplitCardNewWindowAndBackWithoutLayoutCommand() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,false,true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.SPLIT_CARD,
                StageMenuPresentation.Command.NEW_WINDOW,StageMenuPresentation.Command.BACK_APP),
                commands(presentation.currentApplicationRows()));
    }

    @Test public void multiMemberPrependsLayoutCommand() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,true,false,true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.LAYOUT,StageMenuPresentation.Command.SPLIT_CARD,
                StageMenuPresentation.Command.BACK_APP),commands(presentation.currentApplicationRows()));
    }

    @Test public void parallelModeShowsFocusWorkbenchReplaceTileAndOptionalPairAxis() {
        StageMenuPresentation twoTiles=new StageMenuPresentation(true,false,false,false,false,false,true,true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.PARALLEL_PAIR_AXIS,
                StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REPLACE_TILE,StageMenuPresentation.Command.BACK_APP),
                commands(twoTiles.currentApplicationRows()));
        assertEquals("沉浸全屏",row(twoTiles,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
        StageMenuPresentation threeTiles=new StageMenuPresentation(true,false,false,false,false,false,true,false);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REPLACE_TILE,StageMenuPresentation.Command.BACK_APP),
                commands(threeTiles.currentApplicationRows()));
    }

    @Test public void emptyStageHasNoCurrentApplicationRows() {
        StageMenuPresentation presentation=new StageMenuPresentation(false,false,false,true);
        assertEquals(Collections.emptyList(),presentation.currentApplicationRows());
    }

    @Test public void topRowsContainFourHighFrequencyCommandsInOrder() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,false,true);
        assertEquals(4,presentation.topRows().size());
        assertEquals(Arrays.asList(StageMenuPresentation.Command.MULTITASK,
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.RAIL_ACTIVITY,StageMenuPresentation.Command.APPEARANCE),
                commands(presentation.topRows()));
    }

    @Test public void topRowsUseThreeTogglesAndAnAppearanceAction() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,false,true);
        int toggles=0;
        for(StageMenuPresentation.Row row:presentation.topRows()) {
            if(row.toggle)toggles++;
            assertEquals(row.command!=StageMenuPresentation.Command.APPEARANCE,row.toggle);
        }
        assertEquals(3,toggles);
    }

    @Test public void fullscreenTopCardIsDisabledOnlyWithoutAnAppAndBeforeFullscreen() {
        assertFalse(row(new StageMenuPresentation(false,false,false,true),StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).enabled);
        assertTrue(row(new StageMenuPresentation(false,false,true,true),StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).enabled);
        assertTrue(row(new StageMenuPresentation(true,false,false,true),StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).enabled);
    }

    @Test public void workspaceRowsContainOnlyRemainingCommandsWithoutDuplicates() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,false,true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.TOGGLE_RAIL,StageMenuPresentation.Command.KEEP_SCREEN_ON,
                StageMenuPresentation.Command.POWER_OVERLAY,StageMenuPresentation.Command.CANVAS_MODE,
                StageMenuPresentation.Command.DOCK_SETTINGS,
                StageMenuPresentation.Command.APP_COMBINATIONS,StageMenuPresentation.Command.SHORTCUTS),
                commands(presentation.workspaceRows()));
        assertEquals("隐藏侧栏",row(presentation,StageMenuPresentation.Command.TOGGLE_RAIL).label);
        for(StageMenuPresentation.Row row:presentation.workspaceRows()) {
            assertEquals(row.command==StageMenuPresentation.Command.KEEP_SCREEN_ON
                    ||row.command==StageMenuPresentation.Command.POWER_OVERLAY
                    ||row.command==StageMenuPresentation.Command.CANVAS_MODE,row.toggle);
        }

        StageMenuPresentation hidden=new StageMenuPresentation(true,false,false,true,true,true,false,false,false,true);
        assertEquals("显示侧栏",row(hidden,StageMenuPresentation.Command.TOGGLE_RAIL).label);

        StageMenuPresentation parallel=new StageMenuPresentation(true,false,false,false,false,false,true,false,false,true);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.KEEP_SCREEN_ON,StageMenuPresentation.Command.POWER_OVERLAY,
                StageMenuPresentation.Command.CANVAS_MODE,
                StageMenuPresentation.Command.DOCK_SETTINGS,
                StageMenuPresentation.Command.APP_COMBINATIONS,StageMenuPresentation.Command.SHORTCUTS),
                commands(parallel.workspaceRows()));
    }

    @Test public void canvasModeRowReflectsNativeCanvasState() {
        StageMenuPresentation fixed=new StageMenuPresentation(true,false,false,true,true,true,false,false,false,false,false);
        assertFalse(row(fixed,StageMenuPresentation.Command.CANVAS_MODE).checked);
        StageMenuPresentation real=new StageMenuPresentation(true,false,false,true,true,true,false,false,false,false,false,true);
        assertTrue(row(real,StageMenuPresentation.Command.CANVAS_MODE).checked);
    }

    @Test public void keepScreenOnWorkspaceRowReflectsToggleState() {
        StageMenuPresentation off=new StageMenuPresentation(true,false,false,false,true,true,false,false,false,false);
        StageMenuPresentation on=new StageMenuPresentation(true,false,false,false,true,true,false,false,true,false);
        StageMenuPresentation.Row offRow=row(off,StageMenuPresentation.Command.KEEP_SCREEN_ON);
        StageMenuPresentation.Row onRow=row(on,StageMenuPresentation.Command.KEEP_SCREEN_ON);
        assertEquals("屏幕常亮",offRow.label);
        assertTrue(offRow.toggle);
        assertFalse(offRow.checked);
        assertTrue(onRow.checked);
    }

    @Test public void powerOverlayWorkspaceRowReflectsToggleState() {
        StageMenuPresentation off=new StageMenuPresentation(true,false,false,false,true,true,false,false,false,false,false);
        StageMenuPresentation on=new StageMenuPresentation(true,false,false,false,true,true,false,false,false,false,true);
        StageMenuPresentation.Row offRow=row(off,StageMenuPresentation.Command.POWER_OVERLAY);
        StageMenuPresentation.Row onRow=row(on,StageMenuPresentation.Command.POWER_OVERLAY);
        assertEquals("功耗浮标",offRow.label);
        assertTrue(offRow.toggle);
        assertFalse(offRow.checked);
        assertTrue(onRow.checked);
    }

    @Test public void switchLabelsStayStableAndCheckedReflectsBothStates() {
        StageMenuPresentation off=new StageMenuPresentation(true,false,false,false);
        StageMenuPresentation on=new StageMenuPresentation(true,false,true,true,true,true,false,false);
        StageMenuPresentation multiOnPresentation=new StageMenuPresentation(true,false,true,true,true,true,true,false);
        StageMenuPresentation.Row multiOff=row(off,StageMenuPresentation.Command.MULTITASK);
        StageMenuPresentation.Row multiOn=row(multiOnPresentation,StageMenuPresentation.Command.MULTITASK);
        StageMenuPresentation.Row fullscreenOff=row(off,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN);
        StageMenuPresentation.Row fullscreenOn=row(on,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN);
        StageMenuPresentation.Row railOff=row(off,StageMenuPresentation.Command.RAIL_ACTIVITY);
        StageMenuPresentation.Row railOn=row(on,StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("多任务",multiOff.label);
        assertEquals(multiOff.label,multiOn.label);
        assertFalse(multiOff.checked);
        assertTrue(multiOn.checked);
        assertEquals("工作台全屏",fullscreenOff.label);
        assertEquals(fullscreenOff.label,fullscreenOn.label);
        assertEquals("沉浸全屏",row(multiOnPresentation,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
        assertFalse(fullscreenOff.checked);
        assertTrue(fullscreenOn.checked);
        assertEquals("侧栏活跃",railOff.label);
        assertEquals(railOff.label,railOn.label);
        assertFalse(railOff.checked);
        assertTrue(railOn.checked);
    }

    @Test public void enabledCheckedStateCardsUseAccentAndDarkContent() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,true,true,true,true,true,false);
        for(StageMenuPresentation.Command command:Arrays.asList(StageMenuPresentation.Command.MULTITASK,
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,StageMenuPresentation.Command.RAIL_ACTIVITY)) {
            StageMenuPresentation.Row row=row(presentation,command);
            assertTrue(row.accentBackground());
            assertEquals(WorkbenchUi.ACCENT,row.backgroundColor());
            assertEquals(0x66ffffff,row.borderColor());
            assertEquals(WorkbenchUi.ON_ACCENT,row.iconColor());
            assertEquals(WorkbenchUi.ON_ACCENT,row.labelColor());
        }
    }

    @Test public void uncheckedStateCardsAndAppearanceKeepDefaultColors() {
        StageMenuPresentation presentation=new StageMenuPresentation(true,false,false,false);
        for(StageMenuPresentation.Row row:presentation.topRows()) {
            assertFalse(row.accentBackground());
            assertEquals(WorkbenchUi.TILE,row.backgroundColor());
            assertEquals(WorkbenchUi.LINE,row.borderColor());
            assertEquals(WorkbenchUi.ACCENT,row.iconColor());
            assertEquals(WorkbenchUi.INK,row.labelColor());
        }
    }

    @Test public void checkedButDisabledStateCardDoesNotUseAccent() {
        StageMenuPresentation.Row row=new StageMenuPresentation.Row(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                "工作台全屏",true,true,false);
        assertFalse(row.accentBackground());
        assertEquals(WorkbenchUi.TILE,row.backgroundColor());
        assertEquals(WorkbenchUi.LINE,row.borderColor());
        assertEquals(WorkbenchUi.ACCENT,row.iconColor());
        assertEquals(WorkbenchUi.INK,row.labelColor());
    }

    @Test public void onlyStateCardsAnnounceOnOffInTheirContentDescription() {
        StageMenuPresentation off=new StageMenuPresentation(true,false,false,false);
        StageMenuPresentation on=new StageMenuPresentation(true,false,true,true,true,true,true,false);
        assertEquals("多任务，已开启，详情",row(on,StageMenuPresentation.Command.MULTITASK).contentDescription("详情"));
        assertEquals("多任务，已关闭，详情",row(off,StageMenuPresentation.Command.MULTITASK).contentDescription("详情"));
        assertEquals("沉浸全屏，已开启，详情",row(on,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).contentDescription("详情"));
        assertEquals("工作台全屏，已关闭，详情",row(off,StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).contentDescription("详情"));
        assertEquals("侧栏活跃，已开启，详情",row(on,StageMenuPresentation.Command.RAIL_ACTIVITY).contentDescription("详情"));
        assertEquals("侧栏活跃，已关闭，详情",row(off,StageMenuPresentation.Command.RAIL_ACTIVITY).contentDescription("详情"));
        assertEquals("外观比例，详情",row(on,StageMenuPresentation.Command.APPEARANCE).contentDescription("详情"));
    }

    @Test public void memorySummaryIsSamplingBeforeTheFirstResult() {
        assertEquals("正在采样",StageMenuPresentation.memorySummary(-1,-1,false));
    }

    @Test public void memorySummaryIsUnavailableAfterAnEmptyResult() {
        assertEquals("暂不可用",StageMenuPresentation.memorySummary(-1,-1,true));
        assertEquals("暂不可用",StageMenuPresentation.memorySummary(512*1024,0,true));
    }

    @Test public void memorySummaryFormatsAvailableAndTotalMemory() {
        assertEquals("6.4 / 15.2 GB",StageMenuPresentation.memorySummary(Math.round(6.4*1024*1024),Math.round(15.2*1024*1024),false));
        assertEquals("680 MB / 15.2 GB",StageMenuPresentation.memorySummary(680*1024,Math.round(15.2*1024*1024),true));
        assertEquals("512 / 960 MB",StageMenuPresentation.memorySummary(512*1024,960*1024,true));
        assertEquals("12.0 / 12.0 GB",StageMenuPresentation.memorySummary(14L*1024*1024,12L*1024*1024,true));
    }

    private static StageMenuPresentation.Row row(StageMenuPresentation presentation,StageMenuPresentation.Command command) {
        for(StageMenuPresentation.Row row:presentation.topRows())if(row.command==command)return row;
        for(StageMenuPresentation.Row row:presentation.currentApplicationRows())if(row.command==command)return row;
        for(StageMenuPresentation.Row row:presentation.workspaceRows())if(row.command==command)return row;
        throw new AssertionError("Missing "+command);
    }

    private static List<StageMenuPresentation.Command> commands(List<StageMenuPresentation.Row> rows) {
        List<StageMenuPresentation.Command> result=new ArrayList<>();
        for(StageMenuPresentation.Row row:rows)result.add(row.command);
        return result;
    }
}
