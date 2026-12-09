package cn.paperfly.workbench;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public final class LiveLaunchPolicyTest {
    @Test public void staleRecentTaskNotInLiveRootsFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(99, 0, 0, "com.other.app", "com.other.app", true, true));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void isolatedDisplayZeroRootResumes() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", false, true));
        assertEquals(LiveLaunchPolicy.RecentDecision.RESUME,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void nonIsolatedVisibleDisplayZeroRootRejectsAsSystemMultiWindow() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", true, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.REJECT_SYSTEM_MULTI_WINDOW,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void nonIsolatedBackgroundDisplayZeroRootFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", false, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void taskAlreadyOnOtherDisplayFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 17, 0, "com.tencent.mm", "com.tencent.mm", true, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void awaitRootReturnsImmediatelyOnFirstHitWithoutSleeping() throws Exception {
        AtomicInteger sleeps = new AtomicInteger();
        String result = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() { return "task-1"; }
            @Override public void sleep(long millis) { sleeps.incrementAndGet(); }
        }, 5, 80L);
        assertEquals("task-1", result);
        assertEquals(0, sleeps.get());
    }

    @Test public void awaitRootRetriesUntilTaskAppears() throws Exception {
        AtomicInteger polls = new AtomicInteger();
        AtomicInteger sleeps = new AtomicInteger();
        String result = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() { return polls.incrementAndGet() >= 3 ? "task-3" : null; }
            @Override public void sleep(long millis) { sleeps.incrementAndGet(); }
        }, 5, 80L);
        assertEquals("task-3", result);
        assertEquals(3, polls.get());
        assertEquals(2, sleeps.get());
    }

    @Test public void missingTaskDiagnosticsIdentifyHostEscapeAndCrossPackageHandoff() {
        List<LiveLaunchPolicy.RootSnapshot> escaped = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(7, 0, 0, "com.google.android.apps.bard",
                        "com.google.android.apps.bard", true, true));
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.google.android.apps.bard", 0, 12, escaped)
                .contains("display 0"));

        List<LiveLaunchPolicy.RootSnapshot> handoff = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(8, 12, 0, "com.vendor.redirect",
                        "com.vendor.redirect", true, false));
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12, handoff)
                .contains("com.vendor.redirect"));

        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12, Arrays.asList()));
    }

    @Test public void missingTaskDiagnosticsIgnoreUnchangedBackgroundAndExistingDisplayTasks() {
        LiveLaunchPolicy.RootSnapshot bgOnDisplayZero = new LiveLaunchPolicy.RootSnapshot(
                7, 0, 0, "com.example.app", "com.example.app", false, true);
        // Without beforeRoots, invisible display-0 root is not reported as escaped.
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(bgOnDisplayZero)));
        // With beforeRoots, an unchanged background root on display 0 is not reported as escaped.
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(bgOnDisplayZero),
                        Collections.singletonList(bgOnDisplayZero)));
        // If that pre-existing display-0 root became visible after launch, report the escape.
        LiveLaunchPolicy.RootSnapshot visibleOnDisplayZero = new LiveLaunchPolicy.RootSnapshot(
                7, 0, 0, "com.example.app", "com.example.app", true, true);
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                Collections.singletonList(bgOnDisplayZero),
                Collections.singletonList(visibleOnDisplayZero)).contains("display 0"));
        // A brand-new task appearing on display 0 after launch is reported as escaped.
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                Collections.emptyList(),
                Collections.singletonList(bgOnDisplayZero)).contains("display 0"));
        // Existing visible sibling on another virtual display (e.g. additional window launch) is ignored.
        LiveLaunchPolicy.RootSnapshot siblingOnDisplay11 = new LiveLaunchPolicy.RootSnapshot(
                9, 11, 0, "com.example.app", "com.example.app", true, true);
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(siblingOnDisplay11),
                        Collections.singletonList(siblingOnDisplay11)));
    }

    @Test public void isSecurityFailureUnwrapsReflectiveExceptionChains() {
        assertTrue(LiveLaunchPolicy.isSecurityFailure(new SecurityException("denied")));
        assertTrue(LiveLaunchPolicy.isSecurityFailure(
                new java.lang.reflect.InvocationTargetException(new SecurityException("Permission Denial"))));
        assertTrue(LiveLaunchPolicy.isSecurityFailure(
                new RuntimeException("outer", new java.lang.reflect.InvocationTargetException(
                        new SecurityException("nested")))));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(new IllegalStateException("transient")));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(
                new java.lang.reflect.InvocationTargetException(new IllegalStateException("transient"))));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(null));
    }

    @Test public void acceptsIsolatedFullscreenAndVendorMagicWindowTasks() {
        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 1, "fullscreen", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isVendorMagicWindowMode(1, "fullscreen"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(120, "oplus-magic-windows"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 103, "magic-window", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(103, "magic-window"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 105, "zui-parallel-window", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(105, "zui-parallel-window"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 106, "miui-embedded", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(106, "miui-embedded"));
    }

    @Test public void userMessageForFailureMapsKnownReasonsAndFallsBackCleanly() {
        assertEquals("请先退出系统分屏或小窗 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.IllegalStateException: 请先退出该应用的系统分屏或小窗，再加入工作台"));
        assertEquals("应用跳回主屏 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("此应用跳转到物理主屏(display 0)，未进入工作台显示器，已撤销窗口"));
        assertEquals("受系统权限限制 · 无法打开",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: Permission Denial: starting Intent"));
        assertEquals("启动超时 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("命令超时（18秒），未确认执行结果"));
        assertEquals("服务已断开 · 返回首页重连",
                LiveLaunchPolicy.userMessageForFailure("android.os.DeadObjectException"));
        assertEquals("请回到工作台 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: 工作台任务已变化"));
        assertEquals("应用入口暂不可用 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: 此应用入口不可用"));
        assertEquals(LiveLaunchPolicy.DEFAULT_OPEN_FAILURE_MESSAGE,
                LiveLaunchPolicy.userMessageForFailure("unknown error"));
        assertEquals(LiveLaunchPolicy.DEFAULT_OPEN_FAILURE_MESSAGE,
                LiveLaunchPolicy.userMessageForFailure(null));
    }

    @Test public void rejectsSystemSplitFreeformZoomPipAndSharedRootsForResume() {
        for (int mode : new int[]{0, 2, 5, 6}) {
            assertFalse(LiveLaunchPolicy.isVendorMagicWindowMode(mode, "oplus-magic-windows"));
            assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                    704, 704, 0, 0, 0, 1, mode, "oplus-magic-windows", new int[]{704}));
        }
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 100, "oplus-zoom", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 102, "unknown-mode", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, null, new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704, 705}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 2, 120, "oplus-magic-windows", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 12, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 999, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
    }
}
