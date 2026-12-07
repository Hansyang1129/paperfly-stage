package cn.paperfly.workbench;

/** Transient presentation only. Never changes card ownership, focus, order or saved configuration. */
final class StagePresentation {
    private boolean workspaceFullscreen;
    private boolean primaryCanvasRequested;
    private boolean parallelMode;
    private boolean parallelControlsVisible;
    private boolean parallelEdgeHidden;
    private int parallelPairAxis=ParallelLayout.PAIR_AUTO;
    private final ParallelLayout.Preset[] parallelPresets=new ParallelLayout.Preset[5];
    private final float[] parallelFractions={.5f,.5f,.5f,2f/3f,2f/3f};

    boolean workspaceFullscreen() { return workspaceFullscreen; }
    static boolean parkBackgroundSurfaces(String manufacturer,String device,int sdk) {
        // ZUXOS can freeze the host while its virtual displays still write to its buffers.
        return LiveCanvasPolicy.lenovoY700Gen4OnApi36(manufacturer,device,sdk);
    }
    static boolean reclaimTasksAfterStop(boolean ending,boolean started,boolean changingConfigurations) {
        return !ending&&started&&!changingConfigurations;
    }
    static boolean shouldPrepareBackgroundHandoff(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces) {
        return !alreadyPrepared&&!externalPicker&&!parkSurfaces
                &&reclaimTasksAfterStop(ending,started,changingConfigurations);
    }
    /**
     * Screen-off stops StageActivity without onUserLeaveHint. Pausing active tasks in place avoids
     * un-hiding every rail app and migrating all N tasks to Display 0 and back on every lock/unlock.
     */
    static boolean shouldPauseForScreenOff(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces,boolean interactive) {
        return !interactive&&shouldPrepareBackgroundHandoff(
                ending,started,changingConfigurations,externalPicker,alreadyPrepared,parkSurfaces);
    }
    static boolean shouldSnapshotOnStop(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces,boolean interactive) {
        return interactive&&shouldPrepareBackgroundHandoff(
                ending,started,changingConfigurations,externalPicker,alreadyPrepared,parkSurfaces);
    }
    boolean immersive() { return workspaceFullscreen; }
    boolean showsDock() { return !workspaceFullscreen; }
    boolean parallelMode() { return parallelMode; }
    boolean parallelControlsVisible() { return parallelMode&&parallelControlsVisible; }
    boolean setParallelControlsVisible(boolean visible) {
        if (!parallelMode||parallelControlsVisible==visible) return false;
        parallelControlsVisible=visible;
        return true;
    }
    boolean parallelEdgeHidden() { return parallelEdgeHidden; }
    void toggleParallelEdge() { parallelEdgeHidden=!parallelEdgeHidden; }
    float parallelFraction(ParallelLayout.Axis axis) { return parallelFractions[axis.ordinal()]; }
    int parallelPairAxis() { return parallelPairAxis; }
    boolean setParallelPairAxis(int axis) {
        if (axis<ParallelLayout.PAIR_AUTO||axis>ParallelLayout.PAIR_STACKED||parallelPairAxis==axis) return false;
        parallelPairAxis=axis;
        return true;
    }
    ParallelLayout.Preset parallelPreset(int tileCount) {
        return tileCount>=2&&tileCount<=4?parallelPresets[tileCount]:null;
    }
    boolean setParallelPreset(int tileCount, ParallelLayout.Preset preset) {
        if (tileCount<2||tileCount>4) return false;
        if (preset!=null&&preset.tileCount!=tileCount) return false;
        if (parallelPresets[tileCount]==preset) return false;
        parallelPresets[tileCount]=preset;
        resetFractionsFor(preset);
        return true;
    }
    void restoreParallelPreset(int tileCount, ParallelLayout.Preset preset) {
        if (tileCount<2||tileCount>4) return;
        if (preset!=null&&preset.tileCount!=tileCount) return;
        parallelPresets[tileCount]=preset;
    }
    void resetFractionsFor(ParallelLayout.Preset preset) {
        for (ParallelLayout.Axis axis : ParallelLayout.Axis.values()) {
            parallelFractions[axis.ordinal()]=ParallelLayout.defaultFraction(preset, axis);
        }
    }
    boolean setParallelMode(boolean enabled) {
        if(parallelMode==enabled)return false;
        parallelMode=enabled;
        parallelControlsVisible=false;
        return true;
    }
    boolean setParallelFraction(ParallelLayout.Axis axis,float value) {
        float fraction=axis==ParallelLayout.Axis.SECOND_COLUMNS
                ?ParallelLayout.clampTriSecond(value, parallelFractions[ParallelLayout.Axis.COLUMNS.ordinal()])
                :axis==ParallelLayout.Axis.SECOND_ROWS
                ?ParallelLayout.clampTriSecond(value, Math.min(parallelFractions[ParallelLayout.Axis.ROWS.ordinal()], parallelFractions[ParallelLayout.Axis.TRAILING_ROWS.ordinal()]))
                :(value<0.28f&&value>=0.18f?ParallelLayout.clampTriFirst(value):ParallelLayout.clampFraction(value));
        if(parallelFraction(axis)==fraction)return false;
        parallelFractions[axis.ordinal()]=fraction;
        return true;
    }
    static float previewAlpha(float gestureAlpha,boolean visible,boolean iconCard,boolean activityPaused) { return visible&&!iconCard?gestureAlpha:0; }
    static boolean describesRailPause(boolean visible,boolean side,boolean iconCard,boolean activityPaused) { return visible&&side&&!iconCard&&activityPaused; }
    static int cardCornerRadiusDp(boolean parallelMode, boolean immersive, boolean primaryCard, boolean localImeVisible) {
        if (immersive && primaryCard) return 0;
        // Local virtual displays have no navigation-bar bottom inset; a large 18dp corner shaves
        // the bottom-left and bottom-right keys of docked keyboards.
        if (localImeVisible && (primaryCard || parallelMode)) return 4;
        if (parallelMode) return 10;
        return primaryCard ? 18 : 14;
    }
    void deferPrimaryCanvas(boolean wasPrimary) {
        deferPrimaryCanvas(wasPrimary, false);
    }
    void deferPrimaryCanvas(boolean wasPrimary, boolean hasStaleCanvas) {
        if((workspaceFullscreen||hasStaleCanvas)&&!wasPrimary)primaryCanvasRequested=true;
    }
    boolean takePrimaryCanvasRequest() {
        boolean requested=primaryCanvasRequested;
        clearPrimaryCanvasRequest();
        return requested;
    }
    void clearPrimaryCanvasRequest() { primaryCanvasRequested=false; }

    boolean setWorkspaceFullscreen(boolean value) {
        if (workspaceFullscreen == value) return false;
        workspaceFullscreen = value;
        clearPrimaryCanvasRequest();
        return true;
    }
}
