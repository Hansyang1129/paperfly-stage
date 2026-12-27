package cn.paperfly.workbench.model;

import java.util.Objects;

/** Global stage menu preferences shared across the current draft and saved recipes. */
public final class MenuPreferences {
    public enum ScreenOnMode { PRIMARY, VISIBLE, ALWAYS }

    public static final MenuPreferences DEFAULT = new MenuPreferences(
            false, false, WorkspaceMode.DEFAULT, true, ScreenOnMode.PRIMARY, false,
            FloatingHubConfig.DEFAULT, AppPickerPreferences.DEFAULT);

    /** Normalized height from the lower safe edge, independent of orientation and screen pixels. */
    public record DockPosition(boolean right, int heightPermille) {
        public static final DockPosition DEFAULT = new DockPosition(false, 0);
        public DockPosition {
            if (heightPermille < 0 || heightPermille > 1000) throw new IllegalArgumentException("Invalid Dock height");
        }
    }
    public final DockPosition dockPosition;
    public final boolean parallelMenusPinned;
    public final MenuSlots slots;
    public final NotificationTargets notificationTargets;
    public final boolean railKeepActive;
    public final boolean workspaceFullscreen;
    public final WorkspaceMode workspaceMode;
    public final boolean parallelMode;
    public final boolean touchGesturesEnabled;
    public final ScreenOnMode screenOnMode;
    public final boolean powerOverlay;
    public final FloatingHubConfig floatingHub;
    public final AppPickerPreferences appPicker;
    /** Optional fixed startup workspace mode; {@code null} means follow the last used mode. */
    public final WorkspaceMode defaultWorkspaceMode;
    public final DeepPressDragConfig deepPressDrag;
    public final boolean hyperLandscapeVertical;
    public final boolean unlimitedCanvasBudget;

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled) {
        this(railKeepActive, workspaceFullscreen, WorkspaceMode.fromParallelFlag(parallelMode),
                touchGesturesEnabled, ScreenOnMode.PRIMARY, false, FloatingHubConfig.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay) {
        this(railKeepActive, workspaceFullscreen, WorkspaceMode.fromParallelFlag(parallelMode),
                touchGesturesEnabled, screenOnMode, powerOverlay, FloatingHubConfig.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, DockPosition.DEFAULT, true);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay,
                           FloatingHubConfig floatingHub) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, DockPosition.DEFAULT, true, MenuSlots.DEFAULT, NotificationTargets.NONE,
                floatingHub, AppPickerPreferences.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay,
                           FloatingHubConfig floatingHub,
                           AppPickerPreferences appPicker) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, DockPosition.DEFAULT, true, MenuSlots.DEFAULT, NotificationTargets.NONE,
                floatingHub, appPicker);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, MenuSlots.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, NotificationTargets.NONE,
                FloatingHubConfig.DEFAULT, AppPickerPreferences.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                FloatingHubConfig.DEFAULT, AppPickerPreferences.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                floatingHub, AppPickerPreferences.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub, AppPickerPreferences appPicker) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                floatingHub, appPicker, null);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub, AppPickerPreferences appPicker,
                           WorkspaceMode defaultWorkspaceMode) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                floatingHub, appPicker, defaultWorkspaceMode, DeepPressDragConfig.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub, AppPickerPreferences appPicker,
                           WorkspaceMode defaultWorkspaceMode, DeepPressDragConfig deepPressDrag) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub, AppPickerPreferences appPicker,
                           WorkspaceMode defaultWorkspaceMode, DeepPressDragConfig deepPressDrag,
                           boolean hyperLandscapeVertical) {
        this(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub,
                appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           WorkspaceMode workspaceMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay, DockPosition dockPosition,
                           boolean parallelMenusPinned, MenuSlots slots, NotificationTargets notificationTargets,
                           FloatingHubConfig floatingHub, AppPickerPreferences appPicker,
                           WorkspaceMode defaultWorkspaceMode, DeepPressDragConfig deepPressDrag,
                           boolean hyperLandscapeVertical, boolean unlimitedCanvasBudget) {
        this.notificationTargets = Objects.requireNonNull(notificationTargets, "Invalid notification targets");
        this.dockPosition = Objects.requireNonNull(dockPosition, "Invalid Dock position");
        this.parallelMenusPinned = parallelMenusPinned;
        this.slots = Objects.requireNonNull(slots, "Invalid menu slots");
        this.railKeepActive = railKeepActive;
        this.workspaceFullscreen = workspaceFullscreen;
        this.workspaceMode = Objects.requireNonNull(workspaceMode, "Invalid workspace mode");
        this.parallelMode = this.workspaceMode == WorkspaceMode.PARALLEL;
        this.touchGesturesEnabled = touchGesturesEnabled;
        this.screenOnMode = Objects.requireNonNull(screenOnMode, "Invalid screenOnMode");
        this.powerOverlay = powerOverlay;
        this.floatingHub = Objects.requireNonNull(floatingHub, "Invalid floatingHub");
        this.appPicker = Objects.requireNonNull(appPicker, "Invalid appPicker");
        this.defaultWorkspaceMode = defaultWorkspaceMode;
        this.deepPressDrag = Objects.requireNonNull(deepPressDrag, "Invalid deepPressDrag");
        this.hyperLandscapeVertical = hyperLandscapeVertical;
        this.unlimitedCanvasBudget = unlimitedCanvasBudget;
    }

    /** Mode to use on a fresh workspace entry: fixed default when configured, otherwise the last active mode. */
    public WorkspaceMode effectiveInitialWorkspaceMode() {
        return defaultWorkspaceMode != null ? defaultWorkspaceMode : workspaceMode;
    }

    public MenuPreferences withRailKeepActive(boolean value) {
        return railKeepActive == value ? this
                : new MenuPreferences(value, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withWorkspaceFullscreen(boolean value) {
        return workspaceFullscreen == value ? this
                : new MenuPreferences(railKeepActive, value, workspaceMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withWorkspaceMode(WorkspaceMode value) {
        Objects.requireNonNull(value, "Invalid workspace mode");
        return workspaceMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, value, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withParallelMode(boolean value) {
        return withWorkspaceMode(WorkspaceMode.fromParallelFlag(value));
    }

    public MenuPreferences withTouchGesturesEnabled(boolean value) {
        return touchGesturesEnabled == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, value, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withScreenOnMode(ScreenOnMode value) {
        Objects.requireNonNull(value, "Invalid screenOnMode");
        return screenOnMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, value, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withPowerOverlay(boolean value) {
        return powerOverlay == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode, value, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withDockPosition(DockPosition value) {
        Objects.requireNonNull(value, "Invalid Dock position");
        return dockPosition.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode, powerOverlay, value, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withParallelMenusPinned(boolean value) {
        return parallelMenusPinned == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, value, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withSlots(MenuSlots value) {
        Objects.requireNonNull(value, "Invalid menu slots");
        return slots.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, value, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withNotificationTargets(NotificationTargets value) {
        return notificationTargets.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, value, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withFloatingHub(FloatingHubConfig value) {
        Objects.requireNonNull(value, "Invalid floatingHub");
        return floatingHub.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, value, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withAppPicker(AppPickerPreferences value) {
        Objects.requireNonNull(value, "Invalid appPicker");
        return appPicker.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, value, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withDefaultWorkspaceMode(WorkspaceMode value) {
        return defaultWorkspaceMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, value, deepPressDrag, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withDeepPressDrag(DeepPressDragConfig value) {
        Objects.requireNonNull(value, "Invalid deepPressDrag");
        return deepPressDrag.equals(value) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, value, hyperLandscapeVertical, unlimitedCanvasBudget);
    }

    public MenuPreferences withHyperLandscapeVertical(boolean value) {
        return hyperLandscapeVertical == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets, floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, value, unlimitedCanvasBudget);
    }

    public MenuPreferences withUnlimitedCanvasBudget(boolean value) {
        return unlimitedCanvasBudget == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, workspaceMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, notificationTargets,
                        floatingHub, appPicker, defaultWorkspaceMode, deepPressDrag, hyperLandscapeVertical, value);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof MenuPreferences)) return false;
        MenuPreferences that = (MenuPreferences) other;
        return railKeepActive == that.railKeepActive
                && workspaceFullscreen == that.workspaceFullscreen
                && workspaceMode == that.workspaceMode
                && touchGesturesEnabled == that.touchGesturesEnabled
                && screenOnMode == that.screenOnMode
                && powerOverlay == that.powerOverlay
                && dockPosition.equals(that.dockPosition)
                && parallelMenusPinned == that.parallelMenusPinned
                && slots.equals(that.slots)
                && notificationTargets.equals(that.notificationTargets)
                && floatingHub.equals(that.floatingHub)
                && appPicker.equals(that.appPicker)
                && defaultWorkspaceMode == that.defaultWorkspaceMode
                && deepPressDrag.equals(that.deepPressDrag)
                && hyperLandscapeVertical == that.hyperLandscapeVertical
                && unlimitedCanvasBudget == that.unlimitedCanvasBudget;
    }

    @Override
    public int hashCode() {
        int result = railKeepActive ? 1 : 0;
        result = 31 * result + (workspaceFullscreen ? 1 : 0);
        result = 31 * result + workspaceMode.hashCode();
        result = 31 * result + (touchGesturesEnabled ? 1 : 0);
        result = 31 * result + screenOnMode.hashCode();
        result = 31 * result + (powerOverlay ? 1 : 0);
        result = 31 * result + dockPosition.hashCode();
        result = 31 * result + (parallelMenusPinned ? 1 : 0);
        result = 31 * result + slots.hashCode();
        result = 31 * result + notificationTargets.hashCode();
        result = 31 * result + floatingHub.hashCode();
        result = 31 * result + appPicker.hashCode();
        result = 31 * result + Objects.hashCode(defaultWorkspaceMode);
        result = 31 * result + deepPressDrag.hashCode();
        result = 31 * result + (hyperLandscapeVertical ? 1 : 0);
        result = 31 * result + (unlimitedCanvasBudget ? 1 : 0);
        return result;
    }
}
