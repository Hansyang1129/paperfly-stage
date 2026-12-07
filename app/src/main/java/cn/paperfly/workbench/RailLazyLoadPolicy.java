package cn.paperfly.workbench;

/**
 * Pure-Java policy for on-demand side-rail lazy loading.
 * Defers cold-launching unopened side-rail apps when "rail keep active" is off,
 * while guaranteeing immediate loading for primary cards, already-opened/rebind
 * windows, visible parallel tiles, explicitly activated cards, and active-rail mode.
 */
final class RailLazyLoadPolicy {
    private RailLazyLoadPolicy() {}

    static boolean shouldAutoLoad(
            boolean primaryCard,
            boolean alreadyOpenedOrRequested,
            boolean launchAuthorized,
            boolean pendingSelected,
            boolean parallelMode,
            boolean visibleParallelTile,
            boolean railKeepActive) {
        if (primaryCard || alreadyOpenedOrRequested || launchAuthorized || pendingSelected) {
            return true;
        }
        if (parallelMode) {
            return visibleParallelTile;
        }
        return railKeepActive;
    }

    static String waitingStatus(boolean available, boolean autoLoad) {
        if (!available) return "应用暂不可用 · 配置已保留";
        return autoLoad ? "正在打开 · 轻点优先加载" : "点按打开";
    }

    static int clearPendingSelection(int pendingSelection, int failedWindowId) {
        return pendingSelection == failedWindowId ? -1 : pendingSelection;
    }

    static boolean describesDeferred(boolean visible, boolean side, boolean openedOrLoading, boolean available) {
        return visible && side && !openedOrLoading && available;
    }
}
