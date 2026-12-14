package cn.paperfly.workbench.model;

/** Global stage menu preferences shared across the current draft and saved recipes. */
public final class MenuPreferences {
    public static final MenuPreferences DEFAULT = new MenuPreferences(false, false, false, true, false, false, false);

    public final boolean railKeepActive;
    public final boolean workspaceFullscreen;
    public final boolean parallelMode;
    public final boolean touchGesturesEnabled;
    public final boolean keepScreenOn;
    public final boolean powerOverlay;
    public final boolean unlimitedCanvasBudget;

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, false, false, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           boolean keepScreenOn) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, false, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           boolean keepScreenOn, boolean powerOverlay) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           boolean keepScreenOn, boolean powerOverlay, boolean unlimitedCanvasBudget) {
        this.railKeepActive = railKeepActive;
        this.workspaceFullscreen = workspaceFullscreen;
        this.parallelMode = parallelMode;
        this.touchGesturesEnabled = touchGesturesEnabled;
        this.keepScreenOn = keepScreenOn;
        this.powerOverlay = powerOverlay;
        this.unlimitedCanvasBudget = unlimitedCanvasBudget;
    }

    public MenuPreferences withRailKeepActive(boolean value) {
        return railKeepActive == value ? this
                : new MenuPreferences(value, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay, unlimitedCanvasBudget);
    }

    public MenuPreferences withWorkspaceFullscreen(boolean value) {
        return workspaceFullscreen == value ? this
                : new MenuPreferences(railKeepActive, value, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay, unlimitedCanvasBudget);
    }

    public MenuPreferences withParallelMode(boolean value) {
        return parallelMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, value, touchGesturesEnabled, keepScreenOn, powerOverlay, unlimitedCanvasBudget);
    }

    public MenuPreferences withTouchGesturesEnabled(boolean value) {
        return touchGesturesEnabled == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, value, keepScreenOn, powerOverlay, unlimitedCanvasBudget);
    }

    public MenuPreferences withKeepScreenOn(boolean value) {
        return keepScreenOn == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, value, powerOverlay, unlimitedCanvasBudget);
    }

    public MenuPreferences withPowerOverlay(boolean value) {
        return powerOverlay == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, value, unlimitedCanvasBudget);
    }

    public MenuPreferences withUnlimitedCanvasBudget(boolean value) {
        return unlimitedCanvasBudget == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay, value);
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
                && keepScreenOn == that.keepScreenOn
                && powerOverlay == that.powerOverlay
                && unlimitedCanvasBudget == that.unlimitedCanvasBudget;
    }

    @Override
    public int hashCode() {
        int result = railKeepActive ? 1 : 0;
        result = 31 * result + (workspaceFullscreen ? 1 : 0);
        result = 31 * result + (parallelMode ? 1 : 0);
        result = 31 * result + (touchGesturesEnabled ? 1 : 0);
        result = 31 * result + (keepScreenOn ? 1 : 0);
        result = 31 * result + (powerOverlay ? 1 : 0);
        result = 31 * result + (unlimitedCanvasBudget ? 1 : 0);
        return result;
    }
}
