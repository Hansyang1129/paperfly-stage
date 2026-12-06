package cn.paperfly.workbench;

/**
 * Pure-Java canvas compatibility policy for IMEs that self-draw against the physical display
 * width instead of the virtual display's window bounds.
 *
 * <p>On local-IME virtual displays, WeType ({@code com.tencent.wetype}) draws its portrait docked
 * keyboard using the global physical display width, clipping the right column when the virtual
 * display is narrower than the physical screen (e.g. phone portrait top-rail margins or left-rail
 * primary cards). Supersampling the virtual display width up to the physical width at the same
 * aspect ratio and proportionally scaled density preserves the app's logical dp layout while
 * giving WeType its expected pixel width without runtime keyboard-open resizes.
 */
final class ImeCanvasCompat {
    static final String WETYPE_PACKAGE = "com.tencent.wetype";
    static final int MAX_EDGE = 3200;
    static final int MIN_EDGE = 320;
    static final int MIN_DENSITY = 100;
    static final int MAX_DENSITY = 640;
    static final int TABLET_BREAKPOINT_DP = 600;
    /** Covers phone portrait top-rail and single-card side-rail widths (phone portrait & tablet landscape) without overscaling split panes. */
    static final float MAX_SUPERSAMPLE_SCALE = 1.6f;

    private ImeCanvasCompat() {}

    static boolean isWeTypeIme(String defaultInputMethod) {
        if (defaultInputMethod == null || defaultInputMethod.isEmpty()) return false;
        int slash = defaultInputMethod.indexOf('/');
        String pkg = slash >= 0 ? defaultInputMethod.substring(0, slash) : defaultInputMethod;
        return WETYPE_PACKAGE.equals(pkg.trim());
    }

    static CanvasSize alignWidthIfNeeded(
            CanvasSize planned,
            int deviceWidth,
            int deviceHeight,
            int displayDensity,
            boolean nativePixels,
            boolean localIme,
            boolean freeformCard,
            String defaultInputMethod) {
        // Skip legacy 1920 budget-fallback windows so IME supersampling never expands a budget-throttled canvas.
        if (planned == null || !nativePixels || !localIme || freeformCard) return planned;
        if (!isWeTypeIme(defaultInputMethod)) return planned;
        if (deviceWidth <= 0 || deviceHeight <= 0 || displayDensity <= 0) return planned;

        boolean devicePortrait = deviceHeight > deviceWidth;
        int deviceSmallestDp = Math.min(deviceWidth, deviceHeight) * 160 / Math.max(MIN_DENSITY, displayDensity);
        // Phone landscape WeType uses a floating PopupWindow keyboard (no clipping, keep landscape games 1:1).
        // Portrait (phone/tablet) and tablet landscape (sw >= 600dp) use docked full-width / split keyboards that clip.
        boolean tabletLandscape = !devicePortrait && deviceSmallestDp >= TABLET_BREAKPOINT_DP;
        if (!devicePortrait && !tabletLandscape) return planned;
        if (planned.width <= 0 || planned.height <= 0) return planned;
        if (devicePortrait ? planned.height < planned.width : planned.width < planned.height) return planned;

        int targetWidth = (Math.min(deviceWidth, MAX_EDGE) / 2) * 2;
        if (targetWidth <= planned.width || targetWidth < MIN_EDGE) return planned;

        float scale = targetWidth / (float) planned.width;
        if (scale > MAX_SUPERSAMPLE_SCALE) return planned;

        int targetHeight = Math.min(MAX_EDGE, Math.max(MIN_EDGE, Math.round(planned.height * scale / 2f) * 2));
        int targetDensity = Math.max(MIN_DENSITY, Math.min(MAX_DENSITY, Math.round(planned.density * scale)));
        if (planned.matches(targetWidth, targetHeight, targetDensity, planned.portraitCompatibility)) {
            return planned;
        }
        CanvasSize aligned = CanvasSize.nativeDisplay(targetWidth, targetHeight, targetDensity);
        return planned.portraitCompatibility ? aligned.asPortraitCompatibility() : aligned;
    }
}
