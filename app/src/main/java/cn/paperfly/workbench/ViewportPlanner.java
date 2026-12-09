package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppDisplayProfile;

/**
 * Pure-Java viewport and elastic density planner.
 *
 * <p>Preserves 1:1 native physical pixel sharpness while shaping logical dp viewports:
 * <ul>
 *   <li>Large-screen-first default: opens in full pane so tablet/landscape/splash-launcher apps
 *       are never forced into phone windows, adapting to borderless 3:4 (tablets / short panes)
 *       or 9:16 portrait canvases only when runtime observation confirms actual letterboxing;</li>
 *   <li>Tablet {@code sw600dp} breakpoint rescue when chrome/Dock insets drop a tablet pane into 500–599dp;</li>
 *   <li>Keyboard-safe minimum logical height and comfortable DPI corridor {@code [0.82x, 1.15x]};</li>
 *   <li>Per-app user shape and content scale overrides.</li>
 * </ul>
 */
final class ViewportPlanner {
    static final float PORTRAIT_ASPECT = 9f / 16f;
    static final float MODERATE_ASPECT = 3f / 4f;
    private static final float SNAP_TO_FULL_WIDTH_RATIO = 0.88f;
    private static final int TABLET_BREAKPOINT_DP = 600;
    private static final int TABLET_RESCUE_FLOOR_DP = 500;
    private static final float TABLET_RESCUE_MIN_DPI_FACTOR = 0.82f;
    private static final float STABILIZE_MIN_DENSITY_RATIO = TABLET_RESCUE_MIN_DPI_FACTOR;
    private static final int PORTRAIT_WINDOW_MIN_WIDTH_DP = 375;
    private static final int PORTRAIT_WINDOW_SAFE_HEIGHT_DP = 560;
    private static final int FULL_PORTRAIT_MIN_HEIGHT_DP = 520;
    private static final int FULL_LANDSCAPE_MIN_HEIGHT_DP = 380;
    private static final int SHORT_LANDSCAPE_THRESHOLD_DP = 420;

    enum Shape {
        FULL_PANE,
        PORTRAIT_9_16,
        MODERATE_3_4
    }

    record Plan(CanvasSize canvas, Shape shape, AppCapabilityProfiler.Tier tier, boolean ignoreSizeRestrictions) {}

    private ViewportPlanner() {}

    static Plan plan(
            int paneWidth,
            int paneHeight,
            int cardWidth,
            int cardHeight,
            int deviceWidth,
            int deviceHeight,
            int displayDensity,
            boolean nativePixels,
            boolean freeformCard,
            String manufacturer,
            String device,
            int sdk,
            AppCapabilitySignals signals,
            AppDisplayProfile profile,
            PortraitCompatibility.Window runtimeObservation) {
        AppCapabilitySignals safeSignals = signals == null ? AppCapabilitySignals.unknown("", "") : signals;
        AppDisplayProfile safeProfile = profile == null ? AppDisplayProfile.DEFAULT : profile;
        AppCapabilityProfiler.Tier tier = AppCapabilityProfiler.classify(manufacturer, device, sdk, safeSignals);
        boolean ignoreRestrictions = AppCapabilityProfiler.shouldIgnoreActivitySizeRestrictions(
                manufacturer, device, sdk, safeSignals, safeProfile);

        if (tier == AppCapabilityProfiler.Tier.SPECIAL_NATIVE) {
            CanvasSize base = nativePixels
                    ? CanvasSize.nativePaneWithin(paneWidth, paneHeight, displayDensity, cardWidth, cardHeight)
                    : CanvasSize.paneWithin(paneWidth, paneHeight, displayDensity, cardWidth, cardHeight);
            CanvasSize resolved = WindowCanvasPolicy.resolve(
                    manufacturer, safeSignals.component(), base, deviceWidth, deviceHeight, displayDensity);
            return new Plan(resolved, Shape.FULL_PANE, tier, false);
        }

        Shape shape = selectShape(
                paneWidth, paneHeight, deviceWidth, deviceHeight, displayDensity,
                freeformCard, safeProfile, runtimeObservation);
        if (shape != Shape.FULL_PANE) {
            float aspect = shape == Shape.PORTRAIT_9_16 ? PORTRAIT_ASPECT : MODERATE_ASPECT;
            int targetWidth = Math.min(paneWidth, Math.max(320, Math.round(paneHeight * aspect)));
            if (safeProfile.mode == AppDisplayProfile.Mode.AUTO
                    && targetWidth >= paneWidth * SNAP_TO_FULL_WIDTH_RATIO) {
                shape = Shape.FULL_PANE;
            } else {
                CanvasSize portrait = planPortraitCanvas(
                        targetWidth, paneHeight, displayDensity, nativePixels, safeProfile.scale);
                return new Plan(portrait, shape, tier, ignoreRestrictions);
            }
        }

        CanvasSize full = planFullCanvas(
                paneWidth, paneHeight, cardWidth, cardHeight,
                deviceWidth, deviceHeight, displayDensity, nativePixels, safeSignals, safeProfile);
        return new Plan(full, Shape.FULL_PANE, tier, ignoreRestrictions);
    }

    private static Shape selectShape(
            int paneWidth,
            int paneHeight,
            int deviceWidth,
            int deviceHeight,
            int displayDensity,
            boolean freeformCard,
            AppDisplayProfile profile,
            PortraitCompatibility.Window runtimeObservation) {
        if (freeformCard || paneWidth <= paneHeight) return Shape.FULL_PANE;
        switch (profile.mode) {
            case FILL:
                return Shape.FULL_PANE;
            case PORTRAIT:
                return Shape.PORTRAIT_9_16;
            case MODERATE:
                return Shape.MODERATE_3_4;
            case AUTO:
            default:
                // Large-screen first: never preemptively shrink an app based solely on its
                // static launcher manifest (splash activities, OEM non-resizeable tablet apps,
                // or apps that dynamically unlock tablet layout when sw >= 600dp). Only adapt
                // to a borderless portrait canvas once runtime observation confirms the active
                // activity is genuinely letterboxed.
                if (runtimeObservation != null
                        && runtimeObservation.hasLetterboxMargin(paneWidth, paneHeight)) {
                    int deviceSmallestDp = Math.min(deviceWidth, deviceHeight) * 160 / Math.max(100, displayDensity);
                    int paneHeightDp = paneHeight * 160 / Math.max(100, displayDensity);
                    // On physical tablets, use 3:4 moderate portrait rather than narrow 9:16
                    // long displays so tablet OEM split IMEs keep normal key proportions.
                    return deviceSmallestDp >= TABLET_BREAKPOINT_DP || paneHeightDp < SHORT_LANDSCAPE_THRESHOLD_DP
                            ? Shape.MODERATE_3_4
                            : Shape.PORTRAIT_9_16;
                }
                return Shape.FULL_PANE;
        }
    }

    private static CanvasSize planPortraitCanvas(
            int targetWidth,
            int paneHeight,
            int displayDensity,
            boolean nativePixels,
            AppDisplayProfile.Scale scale) {
        CanvasSize base = nativePixels
                ? CanvasSize.nativePaneWithin(targetWidth, paneHeight, displayDensity, targetWidth, paneHeight)
                : CanvasSize.paneWithin(targetWidth, paneHeight, displayDensity, targetWidth, paneHeight);
        float pixelScale = base.height / (float) Math.max(1, paneHeight);
        int scaledNativeDpi = clampDpi(Math.round(displayDensity * pixelScale));

        // Anchor phone portrait windows to at least 375dp width so modern mobile layouts do not wrap.
        int dpi = Math.min(base.density, base.width * 160 / PORTRAIT_WINDOW_MIN_WIDTH_DP);

        // Keyboard-safe vertical room: keep >= 560dp logical height when possible within a safe DPI floor.
        int minSafeDpi = Math.max(120, Math.round(scaledNativeDpi * 0.72f));
        int heightSafeDpi = Math.max(minSafeDpi, base.height * 160 / PORTRAIT_WINDOW_SAFE_HEIGHT_DP);
        dpi = Math.min(dpi, heightSafeDpi);

        dpi = applyUserScale(dpi, base.width, scale);
        return CanvasSize.nativeDisplay(base.width, base.height, dpi).asPortraitCompatibility();
    }

    private static CanvasSize planFullCanvas(
            int paneWidth,
            int paneHeight,
            int cardWidth,
            int cardHeight,
            int deviceWidth,
            int deviceHeight,
            int displayDensity,
            boolean nativePixels,
            AppCapabilitySignals signals,
            AppDisplayProfile profile) {
        CanvasSize base = nativePixels
                ? CanvasSize.nativePaneWithin(paneWidth, paneHeight, displayDensity, cardWidth, cardHeight)
                : CanvasSize.paneWithin(paneWidth, paneHeight, displayDensity, cardWidth, cardHeight);
        float maxEdge = Math.max(Math.max(cardWidth, cardHeight), Math.max(paneWidth, paneHeight));
        float limit = nativePixels ? 3200f : 1920f;
        float pixelScale = Math.min(1f, limit / Math.max(1f, maxEdge));
        int scaledNativeDpi = clampDpi(Math.round(displayDensity * pixelScale));
        int dpi = base.density;

        // Rule 1: Tablet sw600dp breakpoint rescue when Dock/margins shrink a landscape/square
        // tablet pane into 500–599dp. Tall portrait panes keep native density so portrait apps
        // (e.g. Douyin danmaku) do not experience Activity/Application density mismatch or
        // spurious tablet-mode switching in narrow portrait slots.
        int deviceSmallestDp = Math.min(deviceWidth, deviceHeight) * 160 / Math.max(100, displayDensity);
        if (deviceSmallestDp >= TABLET_BREAKPOINT_DP && !signals.isGame() && base.width >= base.height) {
            int minPaneEdge = Math.min(base.width, base.height);
            int rawSmallestDp = minPaneEdge * 160 / Math.max(100, scaledNativeDpi);
            if (rawSmallestDp >= TABLET_RESCUE_FLOOR_DP && rawSmallestDp < TABLET_BREAKPOINT_DP) {
                int minAllowedDpi = Math.max(120, Math.round(scaledNativeDpi * TABLET_RESCUE_MIN_DPI_FACTOR));
                int rescueDpi = Math.max(minAllowedDpi, minPaneEdge * 160 / TABLET_BREAKPOINT_DP);
                dpi = Math.min(dpi, rescueDpi);
            }
        }

        // Rule 2: Vertical minimum logical height protection for stacked splits and compact panes.
        int minHeightDp = base.height >= base.width ? FULL_PORTRAIT_MIN_HEIGHT_DP : FULL_LANDSCAPE_MIN_HEIGHT_DP;
        int minHeightFloorDpi = Math.max(120, Math.round(scaledNativeDpi * 0.75f));
        int heightProtectedDpi = Math.max(minHeightFloorDpi, base.height * 160 / minHeightDp);
        dpi = Math.min(dpi, heightProtectedDpi);

        // Rule 3: Per-app user content scale.
        dpi = applyUserScale(dpi, base.width, profile.scale);
        return dpi == base.density ? base : CanvasSize.nativeDisplay(base.width, base.height, dpi);
    }

    private static int applyUserScale(int dpi, int canvasWidth, AppDisplayProfile.Scale scale) {
        if (scale == null || scale == AppDisplayProfile.Scale.STANDARD) return clampDpi(dpi);
        int scaled = Math.round(dpi * scale.densityFactor);
        int maxForMinWidth = Math.max(100, canvasWidth * 160 / 320);
        return clampDpi(Math.min(scaled, maxForMinWidth));
    }

    static boolean shouldPromptExpandToFill(
            AppCapabilityProfiler.Tier tier,
            Shape shape,
            boolean hasExplicitUserProfile,
            StageLayout.Bounds outerPane,
            StageLayout.Bounds contentBounds) {
        if (hasExplicitUserProfile || tier != AppCapabilityProfiler.Tier.LOCKED_RESIZABLE) return false;
        if (shape != Shape.PORTRAIT_9_16 && shape != Shape.MODERATE_3_4) return false;
        if (outerPane == null || contentBounds == null) return false;
        float sideGap = Math.max(contentBounds.left - outerPane.left, outerPane.right - contentBounds.right);
        return sideGap >= 170f;
    }

    /**
     * Keeps an already-running virtual display's densityDpi stable across rotations, fullscreen
     * toggles, and layout reflows so Android does not dispatch {@code CONFIG_DENSITY} and destroy/
     * recreate activities that only handle orientation/screenSize/screenLayout changes.
     *
     * <p>Density is allowed to change when:
     * <ul>
     *   <li>the user explicitly updated the app's display profile (content scale/mode);</li>
     *   <li>keeping a higher previous density would crush a narrowed or shortened pane below the
     *       readability width floor ({@code 360dp}) or vertical logical height floor
     *       ({@code 520dp} portrait / {@code 380dp} landscape / {@code 560dp} portrait-compat),
     *       preserving normal phone landscape and stacked-split presentation;</li>
     *   <li>keeping a lower previous density on a phone ({@code sw < 600dp}) would push a
     *       phone-sized pane across the {@code sw600dp} tablet breakpoint (triggering unintended
     *       tablet layouts and tiny text); or</li>
     *   <li>keeping a lower previous density falls below the comfortable density corridor
     *       ({@code < 0.82x} of {@code planned.density}), except during tablet split-neighbor
     *       expansion where preserving the existing density avoids unnecessary relaunches.</li>
     * </ul>
     */
    static CanvasSize stabilizeDensity(
            CanvasSize planned,
            int previousDensity,
            boolean allowDensityChange,
            boolean preserveExpansionDensity,
            int deviceWidth,
            int deviceHeight,
            int displayDensity) {
        if (planned == null || allowDensityChange || previousDensity < 100) return planned;
        int clampedPrevious = clampDpi(previousDensity);
        if (planned.density == clampedPrevious) return planned;
        if (clampedPrevious > planned.density) {
            int minHeightDp = planned.portraitCompatibility
                    ? PORTRAIT_WINDOW_SAFE_HEIGHT_DP
                    : (planned.height >= planned.width ? FULL_PORTRAIT_MIN_HEIGHT_DP : FULL_LANDSCAPE_MIN_HEIGHT_DP);
            if (planned.width * 160 / clampedPrevious < 360
                    || planned.height * 160 / clampedPrevious < minHeightDp) {
                return planned;
            }
        } else {
            int deviceSmallestDp = deviceWidth > 0 && deviceHeight > 0 && displayDensity > 0
                    ? Math.min(deviceWidth, deviceHeight) * 160 / Math.max(100, displayDensity)
                    : 0;
            boolean phoneDevice = deviceSmallestDp > 0 && deviceSmallestDp < TABLET_BREAKPOINT_DP;
            int minPaneEdge = Math.min(planned.width, planned.height);
            int plannedSmallestDp = minPaneEdge * 160 / Math.max(100, planned.density);
            int previousSmallestDp = minPaneEdge * 160 / clampedPrevious;
            if (phoneDevice && plannedSmallestDp < TABLET_BREAKPOINT_DP && previousSmallestDp >= TABLET_BREAKPOINT_DP) {
                return planned;
            }
            boolean keepForTabletExpansion = preserveExpansionDensity && !phoneDevice;
            if (!keepForTabletExpansion && clampedPrevious < Math.round(planned.density * STABILIZE_MIN_DENSITY_RATIO)) {
                return planned;
            }
        }
        return planned.portraitCompatibility
                ? CanvasSize.nativeDisplay(planned.width, planned.height, clampedPrevious).asPortraitCompatibility()
                : CanvasSize.nativeDisplay(planned.width, planned.height, clampedPrevious);
    }

    private static int clampDpi(int dpi) {
        return Math.max(100, Math.min(640, dpi));
    }
}
