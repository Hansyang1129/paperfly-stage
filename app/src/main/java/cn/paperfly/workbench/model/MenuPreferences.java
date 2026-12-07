package cn.paperfly.workbench.model;

/** Global stage menu preferences shared across the current draft and saved recipes. */
public final class MenuPreferences {
    public static final MenuPreferences DEFAULT = new MenuPreferences(false, false, false, true, false, false);

    public final boolean railKeepActive;
    public final boolean workspaceFullscreen;
    public final boolean parallelMode;
    public final boolean touchGesturesEnabled;
    public final boolean keepScreenOn;
    public final boolean powerOverlay;

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, false, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           boolean keepScreenOn) {
        this(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, false);
    }

    public MenuPreferences(boolean railKeepActive, boolean workspaceFullscreen,
                           boolean parallelMode, boolean touchGesturesEnabled,
                           boolean keepScreenOn, boolean powerOverlay) {
        this.railKeepActive = railKeepActive;
        this.workspaceFullscreen = workspaceFullscreen;
        this.parallelMode = parallelMode;
        this.touchGesturesEnabled = touchGesturesEnabled;
        this.keepScreenOn = keepScreenOn;
        this.powerOverlay = powerOverlay;
    }

    public MenuPreferences withRailKeepActive(boolean value) {
        return railKeepActive == value ? this
                : new MenuPreferences(value, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay);
    }

    public MenuPreferences withWorkspaceFullscreen(boolean value) {
        return workspaceFullscreen == value ? this
                : new MenuPreferences(railKeepActive, value, parallelMode, touchGesturesEnabled, keepScreenOn, powerOverlay);
    }

    public MenuPreferences withParallelMode(boolean value) {
        return parallelMode == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, value, touchGesturesEnabled, keepScreenOn, powerOverlay);
    }

    public MenuPreferences withTouchGesturesEnabled(boolean value) {
        return touchGesturesEnabled == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, value, keepScreenOn, powerOverlay);
    }

    public MenuPreferences withKeepScreenOn(boolean value) {
        return keepScreenOn == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, value, powerOverlay);
    }

    public MenuPreferences withPowerOverlay(boolean value) {
        return powerOverlay == value ? this
                : new MenuPreferences(railKeepActive, workspaceFullscreen, parallelMode, touchGesturesEnabled, keepScreenOn, value);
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
                && powerOverlay == that.powerOverlay;
    }

    @Override
    public int hashCode() {
        int result = railKeepActive ? 1 : 0;
        result = 31 * result + (workspaceFullscreen ? 1 : 0);
        result = 31 * result + (parallelMode ? 1 : 0);
        result = 31 * result + (touchGesturesEnabled ? 1 : 0);
        result = 31 * result + (keepScreenOn ? 1 : 0);
        result = 31 * result + (powerOverlay ? 1 : 0);
        return result;
    }
}
