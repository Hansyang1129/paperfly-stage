package cn.paperfly.workbench;

/**
 * Pure-Java classification and host rotation override policy for a foreground virtual-display
 * Activity's requested orientation (e.g., video fullscreen requesting landscape on a compact phone).
 */
final class AppOrientationPolicy {
    // Mirror ActivityInfo.SCREEN_ORIENTATION_* constants to keep this policy free of android.* imports.
    static final int SCREEN_ORIENTATION_UNSPECIFIED = -1;
    static final int SCREEN_ORIENTATION_LANDSCAPE = 0;
    static final int SCREEN_ORIENTATION_PORTRAIT = 1;
    static final int SCREEN_ORIENTATION_SENSOR_LANDSCAPE = 6;
    static final int SCREEN_ORIENTATION_SENSOR_PORTRAIT = 7;
    static final int SCREEN_ORIENTATION_REVERSE_LANDSCAPE = 8;
    static final int SCREEN_ORIENTATION_REVERSE_PORTRAIT = 9;
    static final int SCREEN_ORIENTATION_USER_LANDSCAPE = 11;
    static final int SCREEN_ORIENTATION_USER_PORTRAIT = 12;
    static final int SCREEN_ORIENTATION_LOCKED = 14;

    enum Request {
        NONE,
        LANDSCAPE,
        REVERSE_LANDSCAPE,
        SENSOR_LANDSCAPE,
        PORTRAIT,
        LOCKED
    }

    private AppOrientationPolicy() {}

    static Request classify(int screenOrientation) {
        switch (screenOrientation) {
            case SCREEN_ORIENTATION_LANDSCAPE:
                return Request.LANDSCAPE;
            case SCREEN_ORIENTATION_REVERSE_LANDSCAPE:
                return Request.REVERSE_LANDSCAPE;
            case SCREEN_ORIENTATION_SENSOR_LANDSCAPE:
            case SCREEN_ORIENTATION_USER_LANDSCAPE:
                return Request.SENSOR_LANDSCAPE;
            case SCREEN_ORIENTATION_PORTRAIT:
            case SCREEN_ORIENTATION_SENSOR_PORTRAIT:
            case SCREEN_ORIENTATION_REVERSE_PORTRAIT:
            case SCREEN_ORIENTATION_USER_PORTRAIT:
                return Request.PORTRAIT;
            case SCREEN_ORIENTATION_LOCKED:
                return Request.LOCKED;
            default:
                return Request.NONE;
        }
    }

    static boolean isLandscapeRequest(Request request) {
        return request == Request.LANDSCAPE
                || request == Request.REVERSE_LANDSCAPE
                || request == Request.SENSOR_LANDSCAPE;
    }

    static boolean isLandscapeSurfaceRotation(boolean naturalLandscape, int surfaceRotation) {
        boolean rotated90or270 = surfaceRotation == RotationHysteresisPolicy.ROTATION_90
                || surfaceRotation == RotationHysteresisPolicy.ROTATION_270;
        return naturalLandscape ? !rotated90or270 : rotated90or270;
    }

    static int portraitSurfaceRotation(boolean naturalLandscape) {
        return naturalLandscape
                ? RotationHysteresisPolicy.ROTATION_270
                : RotationHysteresisPolicy.ROTATION_0;
    }

    /**
     * Resolves an incoming orientation request against the active request state.
     * When the same foreground window requests {@code SCREEN_ORIENTATION_LOCKED} while already in
     * landscape (either from a prior landscape request or physical sensor rotation), lock the
     * current landscape side instead of dropping back to portrait.
     * Switching to a different card that cached {@code LOCKED} never inherits the previous card's landscape.
     */
    static Request resolveRequestTransition(Request previous, boolean sameWindow, Request incoming,
                                            boolean naturalLandscape, int currentSurfaceRotation) {
        if (incoming != Request.LOCKED) {
            return incoming;
        }
        if (sameWindow && (isLandscapeRequest(previous)
                || isLandscapeSurfaceRotation(naturalLandscape, currentSurfaceRotation))) {
            if (naturalLandscape) {
                return currentSurfaceRotation == RotationHysteresisPolicy.ROTATION_180
                        ? Request.REVERSE_LANDSCAPE
                        : Request.LANDSCAPE;
            }
            return currentSurfaceRotation == RotationHysteresisPolicy.ROTATION_270
                    ? Request.REVERSE_LANDSCAPE
                    : Request.LANDSCAPE;
        }
        return Request.NONE;
    }

    /**
     * Compact phones (non-multi-window, non-letterboxed) should honor a foreground app's
     * landscape request even when system auto-rotate is off, matching native Display 0 behavior.
     * Large-screen tablets remain on UNSPECIFIED to avoid OEM orientation letterboxing.
     */
    static boolean shouldApplyAppLandscapeOverride(boolean compactPhone, boolean multiWindow,
                                                   boolean letterboxDetected, Request request) {
        return compactPhone && !multiWindow && !letterboxDetected && isLandscapeRequest(request);
    }

    /**
     * Resolves the target Surface.ROTATION_* for an active landscape request.
     * Returns -1 when {@code request} is not a landscape request.
     */
    static int targetLandscapeRotation(boolean naturalLandscape, Request request,
                                       int currentSurfaceRotation) {
        if (!isLandscapeRequest(request)) return -1;
        if (naturalLandscape) {
            if (request == Request.REVERSE_LANDSCAPE) {
                return RotationHysteresisPolicy.ROTATION_180;
            }
            if (request == Request.SENSOR_LANDSCAPE
                    && currentSurfaceRotation == RotationHysteresisPolicy.ROTATION_180) {
                return RotationHysteresisPolicy.ROTATION_180;
            }
            return RotationHysteresisPolicy.ROTATION_0;
        }
        if (request == Request.REVERSE_LANDSCAPE) {
            return RotationHysteresisPolicy.ROTATION_270;
        }
        if (request == Request.SENSOR_LANDSCAPE
                && currentSurfaceRotation == RotationHysteresisPolicy.ROTATION_270) {
            return RotationHysteresisPolicy.ROTATION_270;
        }
        return RotationHysteresisPolicy.ROTATION_90;
    }

    /**
     * Whether a sensor-proposed surface rotation is allowed while {@code activeRequest} is in effect.
     */
    static boolean allowsSensorTarget(boolean naturalLandscape, Request activeRequest,
                                      int candidateSurfaceRotation) {
        if (!isLandscapeRequest(activeRequest)) return true;
        if (activeRequest == Request.SENSOR_LANDSCAPE) {
            return isLandscapeSurfaceRotation(naturalLandscape, candidateSurfaceRotation);
        }
        return false;
    }

    /**
     * Computes the surface rotation to apply on a compact phone with auto-rotate enabled when
     * an app landscape override ends (e.g. user exits video fullscreen or switches cards).
     */
    static int rotationAfterOverrideCleared(boolean naturalLandscape, Request newRequest,
                                            int preOverrideRotation, int currentSurfaceRotation,
                                            int lastSensorRotation) {
        if (newRequest == Request.PORTRAIT) {
            return portraitSurfaceRotation(naturalLandscape);
        }
        if (lastSensorRotation >= RotationHysteresisPolicy.ROTATION_0
                && lastSensorRotation <= RotationHysteresisPolicy.ROTATION_270
                && isLandscapeSurfaceRotation(naturalLandscape, lastSensorRotation)) {
            return isLandscapeSurfaceRotation(naturalLandscape, currentSurfaceRotation)
                    ? currentSurfaceRotation
                    : lastSensorRotation;
        }
        if (preOverrideRotation >= RotationHysteresisPolicy.ROTATION_0
                && preOverrideRotation <= RotationHysteresisPolicy.ROTATION_270) {
            return preOverrideRotation;
        }
        return portraitSurfaceRotation(naturalLandscape);
    }

    /**
     * Stateful per-window orientation tracker that combines manifest orientation, dynamic
     * {@code ITaskStackListener} callbacks, and temporary cross-package overlays (e.g. share sheet,
     * payment, or auth) without losing the underlying player's dynamic landscape state on return.
     */
    static final class TaskTracker {
        private String lastTopComponent;
        private long lastConsumedSeq;
        private String ownedDynamicComponent;
        private int ownedDynamicOrientation = SCREEN_ORIENTATION_UNSPECIFIED;

        int observe(String topComponent, boolean sameTopPackage, int manifestOrientation,
                    boolean hasDynamicRecord, int dynamicOrientation, long dynamicSeq,
                    boolean fromTaskLevel) {
            boolean dynamicUpdated = hasDynamicRecord && dynamicSeq > lastConsumedSeq;
            if (dynamicUpdated) {
                lastConsumedSeq = dynamicSeq;
            }
            if (!sameTopPackage) {
                // Temporarily yield to the foreign foreground Activity (share/payment/auth)
                // without erasing ownedDynamicComponent so returning to the player restores it.
                lastTopComponent = topComponent;
                return manifestOrientation;
            }
            boolean sameComponent = topComponent != null && topComponent.equals(lastTopComponent);
            lastTopComponent = topComponent;

            if (dynamicUpdated) {
                // On a component transition, ignore a stale Activity-level non-landscape callback
                // (e.g. outgoing MainActivity calling PORTRAIT right before launching a
                // manifest-landscape PlayerActivity), while honoring onCreate() landscape requests
                // and task-level updates.
                boolean stalePortraitForLandscapeManifest = !sameComponent && !fromTaskLevel
                        && isLandscapeRequest(classify(manifestOrientation))
                        && !isLandscapeRequest(classify(dynamicOrientation));
                if (!stalePortraitForLandscapeManifest) {
                    ownedDynamicComponent = topComponent;
                    ownedDynamicOrientation = dynamicOrientation;
                    return dynamicOrientation;
                }
            }

            if (topComponent != null && topComponent.equals(ownedDynamicComponent)) {
                return ownedDynamicOrientation;
            }

            // Moved to a different in-package Activity (e.g. VideoActivity finished back to MainActivity):
            // clear the old Activity's dynamic orientation and use the new Activity's manifest value.
            ownedDynamicComponent = null;
            ownedDynamicOrientation = SCREEN_ORIENTATION_UNSPECIFIED;
            return manifestOrientation;
        }
    }
}
