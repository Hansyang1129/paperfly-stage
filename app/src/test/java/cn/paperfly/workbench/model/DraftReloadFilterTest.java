package cn.paperfly.workbench.model;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public final class DraftReloadFilterTest {
    private static WorkspaceDefinition sampleDraft() {
        AppTarget a = new AppTarget("com.example.a/.Main");
        AppTarget b = new AppTarget("com.example.b/.Main");
        AppTarget c = new AppTarget("com.example.c/.Main");
        AppTarget cloneB = new AppTarget("com.example.b/.Main", 999);
        Map<String, Float> weights = new LinkedHashMap<>();
        weights.put(b.id, 0.3f);
        weights.put(c.id, 0.7f);
        Map<String, WindowPlacement> placements = new LinkedHashMap<>();
        placements.put(b.id, new WindowPlacement(0.05f, 0.05f, 0.45f, 0.8f, 0));
        placements.put(c.id, new WindowPlacement(0.5f, 0.1f, 0.45f, 0.8f, 1));
        WorkspaceCard card1 = WorkspaceCard.single("card-1", a);
        WorkspaceCard splitCard = new WorkspaceCard("card-split", Arrays.asList(b, c), c.id, weights, 1, true, placements);
        WorkspaceCard cloneCard = WorkspaceCard.single("card-clone", cloneB);
        WorkspaceOptions options = WorkspaceOptions.fromDockEntries(
                Collections.singletonList(DockEntry.app("com.example.pinned/.Main")),
                Collections.emptyList(), Collections.emptySet(), true, false);
        return new WorkspaceDefinition(WorkspaceDefinition.CURRENT_ID, "当前工作台",
                Arrays.asList(card1, splitCard, cloneCard), WorkspaceStyle.DEFAULT, options);
    }

    @Test
    public void restoreLastReturnsSameDraftUntouched() {
        WorkspaceDefinition draft = sampleDraft();
        WorkspaceDefinition result = DraftReloadFilter.apply(draft, ReloadAppPolicy.RESTORE_LAST, Collections.emptySet());
        assertSame(draft, result);
    }

    @Test
    public void startEmptyClearsCardsWhileKeepingDockAndStyle() {
        WorkspaceDefinition draft = sampleDraft();
        WorkspaceDefinition result = DraftReloadFilter.apply(draft, ReloadAppPolicy.START_EMPTY,
                Collections.singleton(DraftReloadFilter.appKey(0, "com.example.a")));
        assertTrue(result.cards.isEmpty());
        assertEquals(draft.id, result.id);
        assertEquals(draft.style, result.style);
        assertEquals(draft.options.dockEntries, result.options.dockEntries);
    }

    @Test
    public void keepRunningRemovesKilledAppsAndReturnsEmptyWhenAllKilled() {
        WorkspaceDefinition draft = sampleDraft();
        WorkspaceDefinition result = DraftReloadFilter.apply(draft, ReloadAppPolicy.KEEP_RUNNING, Collections.emptySet());
        assertTrue(result.cards.isEmpty());
        assertEquals(draft.options.dockEntries, result.options.dockEntries);
    }

    @Test
    public void keepRunningFiltersSplitMembersPreservingIdsPlacementsAndFocusFallback() {
        WorkspaceDefinition draft = sampleDraft();
        Set<String> running = new HashSet<>(Arrays.asList(
                DraftReloadFilter.appKey(0, "com.example.b"),
                DraftReloadFilter.appKey(999, "com.example.b")));
        WorkspaceDefinition result = DraftReloadFilter.apply(draft, ReloadAppPolicy.KEEP_RUNNING, running);
        assertEquals(2, result.cards.size());

        WorkspaceCard survivingSplit = result.cards.get(0);
        String bId = "com.example.b/com.example.b.Main";
        assertEquals("card-split", survivingSplit.id);
        assertEquals(1, survivingSplit.apps.size());
        assertEquals(bId, survivingSplit.apps.get(0).id);
        assertEquals(bId, survivingSplit.focusedWindowId);
        // Single-member card preserves raw freeform & placement while effectiveFreeform() stays false.
        assertTrue(survivingSplit.freeform);
        assertFalse(survivingSplit.effectiveFreeform());
        assertTrue(survivingSplit.placements.containsKey(bId));

        WorkspaceCard survivingClone = result.cards.get(1);
        assertEquals("card-clone", survivingClone.id);
        assertEquals(999, survivingClone.apps.get(0).userId);
    }

    @Test
    public void keepRunningIsolatesCloneUserFromPrimaryUser() {
        WorkspaceDefinition draft = sampleDraft();
        // Primary user com.example.b is killed; only clone user 999 is alive.
        Set<String> running = Collections.singleton(DraftReloadFilter.appKey(999, "com.example.b"));
        WorkspaceDefinition result = DraftReloadFilter.apply(draft, ReloadAppPolicy.KEEP_RUNNING, running);
        assertEquals(1, result.cards.size());
        assertEquals("card-clone", result.cards.get(0).id);
        assertEquals(999, result.cards.get(0).apps.get(0).userId);
    }

    @Test
    public void keepRunningPreservesDraftWhenAllAliveOrDiscoveryFailed() {
        WorkspaceDefinition draft = sampleDraft();
        assertSame(draft, DraftReloadFilter.apply(draft, ReloadAppPolicy.KEEP_RUNNING, null));

        Set<String> allRunning = new HashSet<>(Arrays.asList(
                DraftReloadFilter.appKey(0, "com.example.a"),
                DraftReloadFilter.appKey(0, "com.example.b"),
                DraftReloadFilter.appKey(0, "com.example.c"),
                DraftReloadFilter.appKey(999, "com.example.b")));
        assertSame(draft, DraftReloadFilter.apply(draft, ReloadAppPolicy.KEEP_RUNNING, allRunning));
    }
}
