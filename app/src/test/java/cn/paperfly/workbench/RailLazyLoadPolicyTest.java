package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class RailLazyLoadPolicyTest {
    @Test public void coldSideRailDefersWhenKeepActiveOff(){
        assertFalse(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, false, false, false, false, false));
        assertEquals("点按打开", RailLazyLoadPolicy.waitingStatus(true, false));
    }

    @Test public void primaryCardAlwaysLoadsEagerly(){
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                true, false, false, false, false, false, false));
        assertEquals("正在打开 · 轻点优先加载", RailLazyLoadPolicy.waitingStatus(true, true));
    }

    @Test public void alreadyOpenedOrRebindSideCardAlwaysLoadsToPreserveLiveWindow(){
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                false, true, false, false, false, false, false));
    }

    @Test public void explicitAuthorizationOrPendingSelectionLoadsImmediately(){
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, true, false, false, false, false));
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, false, true, false, false, false));
    }

    @Test public void railKeepActiveLoadsAllSideRailCards(){
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, false, false, false, false, true));
    }

    @Test public void parallelModeLoadsOnlyVisibleTilesUnlessAuthorized(){
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, false, false, true, true, false));
        assertFalse(RailLazyLoadPolicy.shouldAutoLoad(
                false, false, false, false, true, false, false));
        assertFalse("多任务模式隐藏槽位即使曾勾选侧栏活跃也不在后台抢先冷启",
                RailLazyLoadPolicy.shouldAutoLoad(
                        false, false, false, false, true, false, true));
    }

    @Test public void unavailableAppKeepsUnavailableStatus(){
        assertEquals("应用暂不可用 · 配置已保留", RailLazyLoadPolicy.waitingStatus(false, false));
        assertEquals("应用暂不可用 · 配置已保留", RailLazyLoadPolicy.waitingStatus(false, true));
    }

    @Test public void failedOpenReleasesOnlyItsPendingSelection(){
        assertEquals(-1,RailLazyLoadPolicy.clearPendingSelection(7,7));
        assertEquals(9,RailLazyLoadPolicy.clearPendingSelection(9,7));
        assertEquals(-1,RailLazyLoadPolicy.clearPendingSelection(-1,7));
    }

    @Test public void deferredAccessibilityAppliesOnlyToVisibleUnopenedAvailableSideCards(){
        assertTrue(RailLazyLoadPolicy.describesDeferred(true, true, false, true));
        assertFalse(RailLazyLoadPolicy.describesDeferred(false, true, false, true));
        assertFalse(RailLazyLoadPolicy.describesDeferred(true, false, false, true));
        assertFalse(RailLazyLoadPolicy.describesDeferred(true, true, true, true));
        assertFalse(RailLazyLoadPolicy.describesDeferred(true, true, false, false));
    }
}
