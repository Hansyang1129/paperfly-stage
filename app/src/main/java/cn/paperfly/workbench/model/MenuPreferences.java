package cn.paperfly.workbench.model;

/** Global stage menu preferences shared across the current draft and saved recipes. */
public final class MenuPreferences {
    public enum ScreenOnMode { PRIMARY, VISIBLE, ALWAYS }

    public static final MenuPreferences DEFAULT = new MenuPreferences(false, false, false, true);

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
    public final boolean railKeepActive;
    public final boolean workspaceFullscreen;
    public final boolean parallelMode;
    public final boolean touchGesturesEnabled;
    public final ScreenOnMode screenOnMode;
    public final boolean powerOverlay;
    public final boolean unlimitedCanvasBudget;

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, ScreenOnMode.PRIMARY, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           ScreenOnMode screenOnMode, boolean powerOverlay) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode,
                powerOverlay, DockPosition.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen, boolean parallelMode,
                           boolean touchGesturesEnabled, ScreenOnMode screenOnMode, boolean powerOverlay,
                           DockPosition dockPosition) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode, powerOverlay,
                dockPosition, true);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen, boolean parallelMode,
                           boolean touchGesturesEnabled, ScreenOnMode screenOnMode, boolean powerOverlay,
                           DockPosition dockPosition, boolean parallelMenusPinned) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode, powerOverlay,
                dockPosition, parallelMenusPinned, MenuSlots.DEFAULT);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen, boolean parallelMode,
                           boolean touchGesturesEnabled, ScreenOnMode screenOnMode, boolean powerOverlay,
                           DockPosition dockPosition, boolean parallelMenusPinned, MenuSlots slots) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode, powerOverlay,
                dockPosition, parallelMenusPinned, slots, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen, boolean parallelMode,
                           boolean touchGesturesEnabled, ScreenOnMode screenOnMode, boolean powerOverlay,
                           DockPosition dockPosition, boolean parallelMenusPinned, MenuSlots slots,
                           boolean unlimitedCanvasBudget) {
        this.parallelMenusPinned = parallelMenusPinned;
        this.dockPosition = java.util.Objects.requireNonNull(dockPosition);
        this.slots = java.util.Objects.requireNonNull(slots);
        this.railKeepActive = railKeepActive;
        this.workspaceFullscreen = workspaceFullscreen;
        this.parallelMode = parallelMode;
        this.touchGesturesEnabled = touchGesturesEnabled;
        this.screenOnMode = java.util.Objects.requireNonNull(screenOnMode);
        this.powerOverlay = powerOverlay;
        this.unlimitedCanvasBudget = unlimitedCanvasBudget;
    }

    public MenuPreferences withRailKeepActive(boolean value) {
        return railKeepActive == value ? this
                : new MenuPreferences(value, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withWorkspaceFullscreen(boolean value) {
        return workspaceFullscreen == value ? this
                : new MenuPreferences(railKeepActive, value, parallelMode, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withParallelMode(boolean value) {
        return parallelMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, value, touchGesturesEnabled, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withTouchGesturesEnabled(boolean value) {
        return touchGesturesEnabled == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, value, screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withScreenOnMode(ScreenOnMode value) {
        return screenOnMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, value, powerOverlay, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withPowerOverlay(boolean value) {
        return powerOverlay == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, screenOnMode, value, dockPosition, parallelMenusPinned, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withParallelMenusPinned(boolean value) {
        return parallelMenusPinned == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, value, slots, unlimitedCanvasBudget);
    }

    public MenuPreferences withSlots(MenuSlots value) {
        MenuSlots nonNull = java.util.Objects.requireNonNull(value);
        return slots.equals(nonNull) ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, nonNull, unlimitedCanvasBudget);
    }

    public MenuPreferences withUnlimitedCanvasBudget(boolean value) {
        return unlimitedCanvasBudget == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled,
                        screenOnMode, powerOverlay, dockPosition, parallelMenusPinned, slots, value);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof MenuPreferences)) return false;
        MenuPreferences that = (MenuPreferences) other;
        return railKeepActive == that.railKeepActive
                && workspaceFullscreen == that.workspaceFullscreen
                && parallelMode == that.parallelMode
                && touchGesturesEnabled == that.touchGesturesEnabled
                && screenOnMode == that.screenOnMode
                && powerOverlay == that.powerOverlay
                && parallelMenusPinned == that.parallelMenusPinned
                && unlimitedCanvasBudget == that.unlimitedCanvasBudget
                && dockPosition.equals(that.dockPosition)
                && slots.equals(that.slots);
    }

    @Override
    public int hashCode() {
        int result = railKeepActive ? 1 : 0;
        result = 31 * result + (workspaceFullscreen ? 1 : 0);
        result = 31 * result + (parallelMode ? 1 : 0);
        result = 31 * result + (touchGesturesEnabled ? 1 : 0);
        result = 31 * result + screenOnMode.hashCode();
        result = 31 * result + (powerOverlay ? 1 : 0);
        result = 31 * result + (parallelMenusPinned ? 1 : 0);
        result = 31 * result + dockPosition.hashCode();
        result = 31 * result + slots.hashCode();
        result = 31 * result + (unlimitedCanvasBudget ? 1 : 0);
        return result;
    }
}
