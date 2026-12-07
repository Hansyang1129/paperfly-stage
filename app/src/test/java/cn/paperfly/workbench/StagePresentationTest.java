package cn.paperfly.workbench;

import cn.paperfly.workbench.model.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class StagePresentationTest {
    @Test public void backgroundSurfaceParkingMatchesTheVerifiedZuxosDevice() {
        assertTrue(StagePresentation.parkBackgroundSurfaces("LENOVO","TB322FC",36));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB323FU",36));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB710FU",35));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Xiaomi","piano",37));
        assertFalse(StagePresentation.parkBackgroundSurfaces("HONOR","HES-W00",37));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB322FC",35));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo",null,36));
    }

    @Test public void taskReclaimAfterStopIsDeviceIndependentUnlessEndingOrRotating() {
        assertTrue(StagePresentation.reclaimTasksAfterStop(false,true,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(true,true,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(false,false,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(false,true,true));
    }

    @Test public void workspaceFullscreenIsTheOnlyImmersiveModeAndTransitionsAreIdempotent() {
        StagePresentation p=new StagePresentation();
        assertFalse(p.workspaceFullscreen());assertFalse(p.immersive());assertTrue(p.showsDock());
        assertTrue(p.setWorkspaceFullscreen(true));assertTrue(p.workspaceFullscreen());assertTrue(p.immersive());
        assertFalse(p.setWorkspaceFullscreen(true));assertTrue(p.immersive());
        assertTrue(p.setWorkspaceFullscreen(false));assertFalse(p.immersive());assertTrue(p.showsDock());
        assertFalse(p.setWorkspaceFullscreen(false));assertFalse(p.immersive());
    }

    @Test public void workspaceFullscreenDoesNotChangeSplitOwnershipOrderOrSavedSnapshot() {
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main");
        WorkspaceCard split=new WorkspaceCard("split",Arrays.asList(a,b),b.component,.65f,2);
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","Video",Arrays.asList(split,WorkspaceCard.single("side",new AppTarget("c/.Main"))),WorkspaceStyle.DEFAULT);
        WorkspaceDraft draft=new WorkspaceDraft(saved);CardSession session=new CardSession();session.bind(draft);
        session.add(10,"a/.Main");session.add(11,"b/.Main");session.add(12,"c/.Main");
        WorkspaceDefinition before=draft.snapshot();StagePresentation p=new StagePresentation();
        assertTrue(p.setWorkspaceFullscreen(true));assertSame(before,draft.snapshot());
        assertSame(split,session.card(10));assertSame(split,session.card(11));
        assertTrue(p.setWorkspaceFullscreen(false));assertSame(before,draft.snapshot());assertSame(split,saved.cards.get(0));
        assertEquals(11,session.primary());assertEquals(0,session.slotOf(10));assertEquals(1,session.slotOf(12));
        session.select(12);assertEquals(1,session.slotOf(10));assertEquals(1,session.slotOf(11));
        assertEquals("split",saved.cards.get(0).id);assertEquals(b.component,saved.cards.get(0).focusedWindowId);
    }

    @Test public void freshSessionDoesNotRestoreTransientWorkspaceFullscreen() {
        StagePresentation old=new StagePresentation();old.setWorkspaceFullscreen(true);
        StagePresentation fresh=new StagePresentation();assertFalse(fresh.immersive());assertTrue(fresh.showsDock());
    }

    @Test public void workspaceFullscreenAloneCollapsesDockAndExitRestoresItsAvailability() {
        StagePresentation p=new StagePresentation();assertTrue(p.showsDock());
        p.setWorkspaceFullscreen(true);assertFalse(p.showsDock());
        p.setWorkspaceFullscreen(false);assertTrue(p.showsDock());
    }

    @Test public void pausedStandardRailPreviewKeepsTheLastFrameVisible() {
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,false),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,true),0);
    }

    @Test public void iconOnlyCardsKeepTheirPreviewHiddenWithoutMinimizedOrAppFullscreenState() {
        assertEquals(0,StagePresentation.previewAlpha(.73f,true,true,false),0);
        assertEquals(0,StagePresentation.previewAlpha(.73f,true,true,true),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,false),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,true),0);
    }

    @Test public void pauseDescriptionAppliesToVisibleStandardPausedRailCards() {
        assertTrue(StagePresentation.describesRailPause(true,true,false,true));
        assertFalse(StagePresentation.describesRailPause(false,true,false,true));
        assertFalse(StagePresentation.describesRailPause(true,true,false,false));
        assertFalse(StagePresentation.describesRailPause(true,false,false,true));
        assertFalse(StagePresentation.describesRailPause(true,true,true,true));
    }

    @Test public void workspaceFullscreenCoalescesPrimarySwapsWithoutQueuingFocusChanges() {
        StagePresentation presentation=new StagePresentation();
        presentation.deferPrimaryCanvas(false);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.setWorkspaceFullscreen(true);
        presentation.deferPrimaryCanvas(true);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(false);
        presentation.deferPrimaryCanvas(false);
        presentation.deferPrimaryCanvas(true);
        assertTrue(presentation.takePrimaryCanvasRequest());
        assertFalse(presentation.takePrimaryCanvasRequest());
    }

    @Test public void leavingFullscreenClearsAnUnsettledSwap() {
        StagePresentation presentation=new StagePresentation();
        presentation.setWorkspaceFullscreen(true);
        presentation.deferPrimaryCanvas(false);
        presentation.setWorkspaceFullscreen(false);
        presentation.setWorkspaceFullscreen(true);
        assertFalse(presentation.takePrimaryCanvasRequest());
    }

    @Test public void userLeavePreparesBackgroundHandoffOnlyWhenLeavingOrdinaryStage() {
        assertTrue(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(true, true, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, false, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, true, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, true, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, true, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, false, true));
    }

    @Test public void screenOffPausesInPlaceWithoutTaskMigrationAndExternalPickerSkipsBoth() {
        assertTrue(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, false));
        assertFalse(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, false));

        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, true));
        assertTrue(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, true));

        // External picker (image picker / developer settings) skips both screen-off pause and handoff.
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, true, false, false, false));
        assertFalse(StagePresentation.shouldSnapshotOnStop(false, true, false, true, false, false, true));

        // Already prepared in onUserLeaveHint or Y700 parkSurfaces skips both.
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, true, false, false));
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, true, false));
    }

    @Test public void localSoftKeyboardReducesCardCornerRadiusWithoutAlteringFullscreenOrSideCards() {
        assertEquals(18, StagePresentation.cardCornerRadiusDp(false, false, true, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(false, false, true, true));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(false, true, true, true));
        assertEquals(14, StagePresentation.cardCornerRadiusDp(false, false, false, false));
        assertEquals(14, StagePresentation.cardCornerRadiusDp(false, false, false, true));
        assertEquals(10, StagePresentation.cardCornerRadiusDp(true, false, false, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(true, false, false, true));
    }

    @Test public void ordinaryModeDefersPrimaryCanvasOnlyWhenPromotedCardIsStale() {
        StagePresentation presentation = new StagePresentation();
        presentation.deferPrimaryCanvas(false, false);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(true, true);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(false, true);
        assertTrue(presentation.takePrimaryCanvasRequest());
        assertFalse(presentation.takePrimaryCanvasRequest());
    }
}
