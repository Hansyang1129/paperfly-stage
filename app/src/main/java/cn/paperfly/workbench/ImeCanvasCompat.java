package cn.paperfly.workbench;

import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java canvas compatibility policy for IMEs that measure or self-draw against the physical
 * display width instead of the virtual display's window bounds.
 *
 * <p>Decouples three independent layers:
 * <ol>
 *   <li>Extensible built-in rule catalog (exact package and OEM package-prefix rules) for known
 *       self-drawing IMEs (e.g. WeType and Baidu/OEM-Baidu editions).</li>
 *   <li>Opportunistic runtime overflow detection ({@link #isImeFrameOverflowingWidth}) for IMEs
 *       whose visible {@code InsetsSource} frame exceeds the virtual display width.</li>
 *   <li>Explicit per-IME user overrides ({@link ImeWidthCompatChoice}) so any future or niche
 *       IME can be enabled or opted back to 1:1 without waiting for an app release.</li>
 * </ol>
 *
 * <p>When active on a local-IME native-pixel virtual display narrower than the physical screen,
 * the display width is statically supersampled up to the physical width at the same aspect ratio
 * and proportionally scaled density, preserving logical dp layout while eliminating keyboard
 * clipping without runtime keyboard-open resizes.
 */
final class ImeCanvasCompat {
    static final int MAX_EDGE = 3200;
    static final int MIN_EDGE = 320;
    static final int MIN_DENSITY = 100;
    static final int MAX_DENSITY = 640;
    static final int TABLET_BREAKPOINT_DP = 600;
    /** Covers phone portrait, near-square foldables, and single-card side-rail widths up to max 35% rail without overscaling split panes. */
    static final float MAX_SUPERSAMPLE_SCALE = 1.65f;
    static final int OVERFLOW_TOLERANCE_PX = 2;

    enum Scope {
        NONE,
        /** Portrait (phone/foldable/tablet) and large-screen landscape (sw >= 600dp); keeps phone landscape games 1:1. */
        PORTRAIT_AND_TABLET_LANDSCAPE,
        /** All orientations (used for explicit user opt-in and runtime-detected overflow). */
        ALL_ORIENTATIONS
    }

    enum Source {
        NONE,
        BUILT_IN,
        RUNTIME_DETECTED,
        USER_ENABLED,
        USER_DISABLED
    }

    static final class Rule {
        enum MatchKind { EXACT, PREFIX }

        final MatchKind kind;
        final String pattern;
        final Scope scope;

        private Rule(MatchKind kind, String pattern, Scope scope) {
            this.kind = kind;
            this.pattern = pattern;
            this.scope = scope;
        }

        static Rule exact(String packageName, Scope scope) {
            return new Rule(MatchKind.EXACT, packageName, scope);
        }

        static Rule prefix(String packagePrefix, Scope scope) {
            return new Rule(MatchKind.PREFIX, packagePrefix, scope);
        }

        boolean matches(String pkg) {
            if (pkg == null || pkg.isEmpty()) return false;
            return kind == MatchKind.EXACT ? pattern.equals(pkg) : pkg.startsWith(pattern);
        }
    }

    static final class Resolution {
        static final Resolution INACTIVE = new Resolution("", Scope.NONE, Source.NONE);

        final String imePackage;
        final Scope scope;
        final Source source;

        Resolution(String imePackage, Scope scope, Source source) {
            this.imePackage = imePackage == null ? "" : imePackage;
            this.scope = scope == null ? Scope.NONE : scope;
            this.source = source == null ? Source.NONE : source;
        }

        boolean isActive() {
            return scope != Scope.NONE;
        }

        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Resolution that)) return false;
            return imePackage.equals(that.imePackage) && scope == that.scope && source == that.source;
        }

        @Override public int hashCode() {
            return Objects.hash(imePackage, scope, source);
        }

        @Override public String toString() {
            return "Resolution{pkg=" + imePackage + ", scope=" + scope + ", source=" + source + "}";
        }
    }

    static final List<Rule> BUILT_IN_RULES = Collections.unmodifiableList(Arrays.asList(
            Rule.exact("com.tencent.wetype", Scope.PORTRAIT_AND_TABLET_LANDSCAPE),
            Rule.exact("com.baidu.input", Scope.PORTRAIT_AND_TABLET_LANDSCAPE),
            Rule.prefix("com.baidu.input_", Scope.PORTRAIT_AND_TABLET_LANDSCAPE)
    ));

    private ImeCanvasCompat() {}

    static String packageOf(String defaultInputMethod) {
        if (defaultInputMethod == null || defaultInputMethod.isEmpty()) return "";
        int slash = defaultInputMethod.indexOf('/');
        String pkg = slash >= 0 ? defaultInputMethod.substring(0, slash) : defaultInputMethod;
        return pkg.trim();
    }

    static Scope builtInScope(String defaultInputMethod) {
        String pkg = packageOf(defaultInputMethod);
        if (pkg.isEmpty()) return Scope.NONE;
        for (Rule rule : BUILT_IN_RULES) {
            if (rule.matches(pkg)) return rule.scope;
        }
        return Scope.NONE;
    }

    static Resolution resolve(
            String defaultInputMethod,
            Map<String, ImeWidthCompatChoice> userOverrides,
            Set<String> runtimeOverflowPackages) {
        String pkg = packageOf(defaultInputMethod);
        if (pkg.isEmpty()) return Resolution.INACTIVE;

        ImeWidthCompatChoice override = userOverrides == null ? null : userOverrides.get(pkg);
        if (override == ImeWidthCompatChoice.NATIVE_1_1) {
            return new Resolution(pkg, Scope.NONE, Source.USER_DISABLED);
        }
        if (override == ImeWidthCompatChoice.ALIGN_WIDTH) {
            return new Resolution(pkg, Scope.ALL_ORIENTATIONS, Source.USER_ENABLED);
        }

        if (runtimeOverflowPackages != null && runtimeOverflowPackages.contains(pkg)) {
            return new Resolution(pkg, Scope.ALL_ORIENTATIONS, Source.RUNTIME_DETECTED);
        }
        Scope builtIn = builtInScope(pkg);
        if (builtIn != Scope.NONE) {
            return new Resolution(pkg, builtIn, Source.BUILT_IN);
        }
        return new Resolution(pkg, Scope.NONE, Source.NONE);
    }

    /**
     * Checks whether a visible IME window's reported inset frame overflows the virtual display's
     * horizontal bounds beyond {@link #OVERFLOW_TOLERANCE_PX}.
     */
    static boolean isImeFrameOverflowingWidth(
            int displayLeft, int displayRight, int imeLeft, int imeRight) {
        if (displayRight <= displayLeft || imeRight <= imeLeft) return false;
        int displayWidth = displayRight - displayLeft;
        int imeWidth = imeRight - imeLeft;
        return imeLeft < displayLeft - OVERFLOW_TOLERANCE_PX
                || imeRight > displayRight + OVERFLOW_TOLERANCE_PX
                || imeWidth > displayWidth + OVERFLOW_TOLERANCE_PX;
    }

    /**
     * Guard async IME-overflow callbacks against attributing an in-flight probe from IME A
     * to IME B (or an A -> B -> A bounce) after the system default IME has changed.
     */
    static boolean shouldAttributeRuntimeOverflow(
            String polledImePackage,
            int polledImeGeneration,
            String currentDefaultInputMethod,
            int currentImeGeneration) {
        if (polledImeGeneration != currentImeGeneration) return false;
        String polled = packageOf(polledImePackage);
        if (polled.isEmpty()) return false;
        return polled.equals(packageOf(currentDefaultInputMethod));
    }

    static String hintFor(ImeWidthCompatChoice choice, Resolution autoResolution) {
        ImeWidthCompatChoice effective = choice == null ? ImeWidthCompatChoice.AUTO : choice;
        if (effective == ImeWidthCompatChoice.ALIGN_WIDTH) {
            return "手动开启：将主窗口逻辑宽度对齐物理屏宽，解决键盘超宽裁切";
        }
        if (effective == ImeWidthCompatChoice.NATIVE_1_1) {
            return "手动关闭：始终保持 1:1 原生像素渲染，不做宽度对齐";
        }
        if (autoResolution != null && autoResolution.source == Source.BUILT_IN) {
            return "自动：已为此输入法启用宽度对齐（内置兼容规则）";
        }
        if (autoResolution != null && autoResolution.source == Source.RUNTIME_DETECTED) {
            return "自动：检测到此输入法超宽，当前会话已启用宽度对齐";
        }
        return "自动：保持 1:1 原生像素；若键盘边缘裁切，可切至「宽度对齐」";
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
        return alignWidthIfNeeded(planned, deviceWidth, deviceHeight, displayDensity,
                nativePixels, localIme, freeformCard,
                resolve(defaultInputMethod, null, null));
    }

    static CanvasSize alignWidthIfNeeded(
            CanvasSize planned,
            int deviceWidth,
            int deviceHeight,
            int displayDensity,
            boolean nativePixels,
            boolean localIme,
            boolean freeformCard,
            Resolution resolution) {
        // Skip legacy 1920 budget-fallback windows so IME supersampling never expands a budget-throttled canvas.
        if (planned == null || !nativePixels || !localIme || freeformCard) return planned;
        if (resolution == null || !resolution.isActive()) return planned;
        if (deviceWidth <= 0 || deviceHeight <= 0 || displayDensity <= 0) return planned;

        boolean devicePortrait = deviceHeight > deviceWidth;
        int deviceSmallestDp = Math.min(deviceWidth, deviceHeight) * 160 / Math.max(MIN_DENSITY, displayDensity);
        // Phone landscape built-in rules keep landscape games 1:1 (floating keyboard rarely clips).
        // Portrait (phone/foldable/tablet) and large-screen landscape (sw >= 600dp) use docked / split keyboards.
        boolean tabletLandscape = !devicePortrait && deviceSmallestDp >= TABLET_BREAKPOINT_DP;
        if (resolution.scope == Scope.PORTRAIT_AND_TABLET_LANDSCAPE && !devicePortrait && !tabletLandscape) {
            return planned;
        }
        if (planned.width <= 0 || planned.height <= 0) return planned;
        // Deliberate portrait-compatibility windows inside landscape large screens stay untouched.
        if (!devicePortrait && planned.portraitCompatibility) return planned;
        // Allow near-square foldables (e.g. 1968x2184) even when Dock/rail slightly flips the card aspect ratio.
        boolean nearSquareDevice = Math.max(deviceWidth, deviceHeight) * 10L
                <= Math.min(deviceWidth, deviceHeight) * 12L;
        if (!nearSquareDevice && (devicePortrait ? planned.height < planned.width : planned.width < planned.height)) {
            return planned;
        }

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
