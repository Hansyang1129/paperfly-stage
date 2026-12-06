package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TaskTerminationPolicyTest {
    @Test
    public void forceStopsSingleClosedAppAndRemovesOwnedTask() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.other.app", 0)),
                Collections.singletonList(99));
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void skipsForceStopWhenSamePackageAndUserStillOpenInAnotherWindow() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(43));
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertFalse(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void allowsForceStopForCloneUserWhenPrimaryUserIsStillOpen() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(77, 15, 999, "com.tencent.mm", "com.tencent.mm"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                15, "com.tencent.mm", 999, 77, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.tencent.mm", 0)),
                Collections.singletonList(55));
        assertEquals(Collections.singletonList(77), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void neverForceStopsWorkbenchItself() {
        assertFalse(TaskTerminationPolicy.canForceStop(
                TaskTerminationPolicy.WORKBENCH_PACKAGE, 0, Collections.emptyList()));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, TaskTerminationPolicy.WORKBENCH_PACKAGE, 0, 11,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
        assertFalse(plan.forceStop);
        assertTrue(plan.taskIdsToRemove.isEmpty());
    }

    @Test
    public void preservesUnrelatedTaskOnDisplayForFallbackHandoff() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Arrays.asList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"),
                new TaskTerminationPolicy.OwnedTask(43, 10, 0, "com.unrelated.app", "com.unrelated.app"),
                new TaskTerminationPolicy.OwnedTask(44, 0, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks, Collections.emptyList(), Collections.emptyList());
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertTrue(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void includesKnownTaskIdWhenDisplayIsEmptyUnlessOwnedByPeer() {
        TaskTerminationPolicy.Plan removedKnown = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.emptyList(),
                Collections.emptyList(), Collections.singletonList(88));
        assertEquals(Collections.singletonList(42), removedKnown.taskIdsToRemove);
        assertTrue(removedKnown.forceStop);

        TaskTerminationPolicy.Plan protectedKnown = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.emptyList(),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(42));
        assertTrue(protectedKnown.taskIdsToRemove.isEmpty());
        assertFalse(protectedKnown.forceStop);
    }

    @Test
    public void skipsFallbackHandoffForDrainedOrDyingTargetTask() {
        TaskTerminationPolicy.OwnedTask target =
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app");
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.singletonList(target),
                Collections.emptyList(), Collections.emptyList());

        assertTrue(TaskTerminationPolicy.hasPlannedTasksRemaining(10, plan, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.hasPlannedTasksRemaining(10, plan, Collections.emptyList()));

        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.emptyList()));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 0, true, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, false, Collections.singletonList(target)));
    }

    @Test
    public void fallsBackToHandoffWhenTerminationFailedOrUnrelatedTaskRemains() {
        TaskTerminationPolicy.OwnedTask target =
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app");
        TaskTerminationPolicy.OwnedTask unrelated =
                new TaskTerminationPolicy.OwnedTask(43, 10, 0, "com.other.app", "com.other.app");
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Arrays.asList(target, unrelated),
                Collections.emptyList(), Collections.emptyList());

        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 0, false, Collections.singletonList(target)));
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.singletonList(unrelated)));
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, null));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.emptyList()));
    }
}
