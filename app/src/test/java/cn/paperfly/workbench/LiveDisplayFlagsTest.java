package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveDisplayFlagsTest {
    private static final int BASE = 1 << 0;

    @SuppressWarnings("unused")
    public static final class Api34DisplayManager {
        public static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 << 6;
        public static final int VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10;
        public static final int VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP = 1 << 11;
        public static final int VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED = 1 << 12;
        public static final int VIRTUAL_DISPLAY_FLAG_OWN_FOCUS = 1 << 14;
    }

    @SuppressWarnings("unused")
    public static final class Api33DisplayManager {
        public static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 << 6;
        public static final int VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10;
        public static final int VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP = 1 << 11;
        public static final int VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED = 1 << 12;
    }

    @SuppressWarnings("unused")
    public static final class Api31DisplayManager {
        public static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 << 6;
        public static final int VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10;
        public static final int VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED = 1 << 12;
    }

    @Test public void api34StripsOwnFocusAndEnablesAlwaysUnlockedWithDisplayGroup() {
        int expected = BASE
                | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
                | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;
        int actual = LiveDisplay.virtualDisplayFlags(
                Api34DisplayManager.class,
                BASE | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS);
        assertEquals(expected, actual);
    }

    @Test public void api33ToleratesMissingOwnFocusFlagAndIncludesAlwaysUnlocked() {
        int expected = BASE
                | Api33DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                | Api33DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | Api33DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
                | Api33DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;
        assertEquals(expected, LiveDisplay.virtualDisplayFlags(Api33DisplayManager.class, BASE));
    }

    @Test public void api31SkipsAlwaysUnlockedWithoutOwnDisplayGroup() {
        int expected = BASE
                | Api31DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                | Api31DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;
        assertEquals(expected, LiveDisplay.virtualDisplayFlags(Api31DisplayManager.class, BASE));
    }

    @Test public void fallbackFlagStrippingDegradesInTwoStages() {
        int full = LiveDisplay.virtualDisplayFlags(Api34DisplayManager.class, BASE);
        int withoutAlwaysUnlocked = LiveDisplay.stripAlwaysUnlockedFlag(Api34DisplayManager.class, full);
        assertEquals(
                BASE
                        | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                        | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                        | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP,
                withoutAlwaysUnlocked);
        int ordinary = LiveDisplay.stripOptionalFlags(Api34DisplayManager.class, full);
        assertEquals(
                BASE | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH,
                ordinary);
    }

    @Test public void fallbackFallsBackToOrdinaryAfterTwoIllegalArgumentExceptions() {
        int full = LiveDisplay.virtualDisplayFlags(Api34DisplayManager.class, BASE);
        int withoutAlwaysUnlocked = LiveDisplay.stripAlwaysUnlockedFlag(Api34DisplayManager.class, full);
        int ordinary = LiveDisplay.stripOptionalFlags(Api34DisplayManager.class, full);
        List<Integer> triedFlags = new ArrayList<>();
        List<Boolean> triedIgnoreSize = new ArrayList<>();

        String result = LiveDisplay.createWithFallback(Api34DisplayManager.class, full, true,
                (flags, allowIgnoreSize) -> {
                    triedFlags.add(flags);
                    triedIgnoreSize.add(allowIgnoreSize);
                    if (triedFlags.size() <= 2) {
                        throw new IllegalArgumentException("unsupported flags: " + flags);
                    }
                    return "ordinary-ok";
                });

        assertEquals("ordinary-ok", result);
        assertEquals(Arrays.asList(full, withoutAlwaysUnlocked, ordinary), triedFlags);
        assertEquals(Arrays.asList(true, true, false), triedIgnoreSize);
    }

    @Test public void fallbackFallsBackToOrdinaryAfterIllegalArgumentThenSecurityException() {
        int full = LiveDisplay.virtualDisplayFlags(Api34DisplayManager.class, BASE);
        int withoutAlwaysUnlocked = LiveDisplay.stripAlwaysUnlockedFlag(Api34DisplayManager.class, full);
        int ordinary = LiveDisplay.stripOptionalFlags(Api34DisplayManager.class, full);
        List<Integer> triedFlags = new ArrayList<>();
        List<Boolean> triedIgnoreSize = new ArrayList<>();

        String result = LiveDisplay.createWithFallback(Api34DisplayManager.class, full, false,
                (flags, allowIgnoreSize) -> {
                    triedFlags.add(flags);
                    triedIgnoreSize.add(allowIgnoreSize);
                    if (triedFlags.size() == 1) throw new IllegalArgumentException("always unlocked rejected");
                    if (triedFlags.size() == 2) throw new SecurityException("trusted denied");
                    return "legacy-ordinary-ok";
                });

        assertEquals("legacy-ordinary-ok", result);
        assertEquals(Arrays.asList(full, withoutAlwaysUnlocked, ordinary), triedFlags);
        assertEquals(Arrays.asList(false, false, false), triedIgnoreSize);
    }

    @Test public void fallbackWithoutAlwaysUnlockedDegradesDirectlyOnIllegalArgumentException() {
        int trustedOnly = LiveDisplay.virtualDisplayFlags(Api31DisplayManager.class, BASE);
        int ordinary = LiveDisplay.stripOptionalFlags(Api31DisplayManager.class, trustedOnly);
        List<Integer> triedFlags = new ArrayList<>();
        List<Boolean> triedIgnoreSize = new ArrayList<>();

        String result = LiveDisplay.createWithFallback(Api31DisplayManager.class, trustedOnly, true,
                (flags, allowIgnoreSize) -> {
                    triedFlags.add(flags);
                    triedIgnoreSize.add(allowIgnoreSize);
                    if (triedFlags.size() == 1) throw new IllegalArgumentException("trusted rejected");
                    return "direct-ordinary-ok";
                });

        assertEquals("direct-ordinary-ok", result);
        assertEquals(Arrays.asList(trustedOnly, ordinary), triedFlags);
        assertEquals(Arrays.asList(true, false), triedIgnoreSize);
    }

    @Test public void fallbackRethrowsWhenNoOptionalFlagsRemain() {
        int ordinary = BASE | Api34DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH;
        try {
            LiveDisplay.createWithFallback(Api34DisplayManager.class, ordinary, false, (flags, allowIgnore) -> {
                throw new IllegalArgumentException("invalid surface");
            });
            fail("Expected IllegalArgumentException to be rethrown");
        } catch (IllegalArgumentException expected) {
            assertEquals("invalid surface", expected.getMessage());
        }
    }

    @Test public void configOrLegacyFallbackClearsIgnoreSizeRestrictionsWhenLegacyUsed() {
        int full = LiveDisplay.virtualDisplayFlags(Api34DisplayManager.class, BASE);
        List<Boolean> legacyIgnoreFlags = new ArrayList<>();
        String result = LiveDisplay.createConfigOrLegacy(Api34DisplayManager.class, full, true,
                (flags, allowIgnoreSize) -> {
                    throw new UnsupportedOperationException("VirtualDisplayConfig unsupported");
                },
                (flags, allowIgnoreSize) -> {
                    legacyIgnoreFlags.add(allowIgnoreSize);
                    return "legacy-created";
                });
        assertEquals("legacy-created", result);
        assertEquals(Arrays.asList(false), legacyIgnoreFlags);
    }

    @Test public void resolveRefreshRateSelectsHighestSupportedOverIdleActiveRate() {
        assertEquals(144f, LiveDisplay.resolveRefreshRate(60f, new float[]{60f, 90f, 120f, 144f}), 0.01f);
        assertEquals(120f, LiveDisplay.resolveRefreshRate(120f, new float[]{60f, 90f}), 0.01f);
        assertEquals(60f, LiveDisplay.resolveRefreshRate(60f, null), 0.01f);
        assertEquals(0f, LiveDisplay.resolveRefreshRate(0f, new float[0]), 0.01f);
    }
}
