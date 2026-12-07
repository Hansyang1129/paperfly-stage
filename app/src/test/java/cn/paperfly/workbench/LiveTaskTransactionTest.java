package cn.paperfly.workbench;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LiveTaskTransactionTest {
    public static final class FakeToken {
        final String id;

        public FakeToken(String id) {
            this.id = id;
        }

        @Override public boolean equals(Object obj) {
            return obj instanceof FakeToken && id.equals(((FakeToken) obj).id);
        }

        @Override public int hashCode() {
            return id.hashCode();
        }
    }

    public static final class FakeBinder {}

    public static final class FakeRect {
        final int left, top, right, bottom;

        public FakeRect(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        @Override public String toString() {
            return "[" + left + "," + top + "][" + right + "," + bottom + "]";
        }
    }

    private static final List<String> RECORDED_OPS = new ArrayList<>();
    private static RuntimeException applyFailure;

    public static class BaseFakeTransaction {
        final List<String> ops = new ArrayList<>();

        public BaseFakeTransaction() {}

        public void setHidden(FakeToken token, boolean hidden) {
            ops.add("setHidden:" + token.id + ":" + hidden);
        }
    }

    /** Standard AOSP Android 14–16 6-arg addInsetsSource + 4-arg removeInsetsSource. */
    public static final class SixArgTransaction extends BaseFakeTransaction {
        public SixArgTransaction() {}

        public SixArgTransaction addInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type, FakeRect frame, FakeRect[] boundingRects) {
            ops.add("add6:" + receiver.id + ":idx=" + index + ":type=" + type + ":frame=" + frame
                    + ":rects=" + (boundingRects == null ? "null" : boundingRects.length));
            return this;
        }

        public SixArgTransaction addInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type, FakeRect frame,
                FakeRect[] boundingRects, int flags) {
            ops.add("add7:" + receiver.id + ":flags=" + flags);
            return this;
        }

        public SixArgTransaction removeInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type) {
            ops.add("remove4:" + receiver.id + ":idx=" + index + ":type=" + type);
            return this;
        }
    }

    /** Variant exposing only the 7-arg flags overload. */
    public static final class SevenArgOnlyTransaction extends BaseFakeTransaction {
        public SevenArgOnlyTransaction() {}

        public SevenArgOnlyTransaction addInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type, FakeRect frame,
                FakeRect[] boundingRects, int flags) {
            ops.add("add7:" + receiver.id + ":idx=" + index + ":type=" + type
                    + ":frame=" + frame + ":flags=" + flags);
            return this;
        }

        public SevenArgOnlyTransaction removeInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type) {
            ops.add("remove4:" + receiver.id + ":idx=" + index + ":type=" + type);
            return this;
        }
    }

    /** Legacy/OEM variant exposing only the 5-arg overload without boundingRects. */
    public static final class FiveArgOnlyTransaction extends BaseFakeTransaction {
        public FiveArgOnlyTransaction() {}

        public FiveArgOnlyTransaction addInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type, FakeRect frame) {
            ops.add("add5:" + receiver.id + ":idx=" + index + ":type=" + type + ":frame=" + frame);
            return this;
        }

        public FiveArgOnlyTransaction removeInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type) {
            ops.add("remove4:" + receiver.id + ":idx=" + index + ":type=" + type);
            return this;
        }
    }

    /** Pre-API 34 or stripped platform without insets source methods. */
    public static final class NoInsetsMethodTransaction extends BaseFakeTransaction {
        public NoInsetsMethodTransaction() {}
    }

    /** Asymmetric OEM variant exposing addInsetsSource without removeInsetsSource. */
    public static final class AddOnlyTransaction extends BaseFakeTransaction {
        public AddOnlyTransaction() {}

        public AddOnlyTransaction addInsetsSource(
                FakeToken receiver, FakeBinder owner, int index, int type, FakeRect frame,
                FakeRect[] boundingRects) {
            ops.add("add6:" + receiver.id + ":idx=" + index + ":type=" + type + ":frame=" + frame);
            return this;
        }
    }

    public static final class FakeOrganizer6 {
        public FakeOrganizer6() {}

        public int applyTransaction(SixArgTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            RECORDED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    public static final class FakeOrganizer7 {
        public FakeOrganizer7() {}

        public int applyTransaction(SevenArgOnlyTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            RECORDED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    public static final class FakeOrganizer5 {
        public FakeOrganizer5() {}

        public int applyTransaction(FiveArgOnlyTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            RECORDED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    public static final class FakeOrganizerNoInsets {
        public FakeOrganizerNoInsets() {}

        public int applyTransaction(NoInsetsMethodTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            RECORDED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    public static final class FakeOrganizerAddOnly {
        public FakeOrganizerAddOnly() {}

        public int applyTransaction(AddOnlyTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            RECORDED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    private static final class RecordingLogger implements LiveTaskTransaction.Logger {
        final List<String> infos = new ArrayList<>();
        final List<String> warns = new ArrayList<>();

        @Override public void info(String message) {
            infos.add(message);
        }

        @Override public void warn(String message, Throwable error) {
            warns.add(message);
        }
    }

    @Before
    public void setUp() {
        RECORDED_OPS.clear();
        applyFailure = null;
        LiveTaskTransaction.clearTrackedTopInsetsForTest();
    }

    @After
    public void tearDown() {
        RECORDED_OPS.clear();
        applyFailure = null;
        LiveTaskTransaction.clearTrackedTopInsetsForTest();
    }

    @Test
    public void appliesAndClearsSixArgStatusBarInsetAndTracksTokenLifecycle() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, SixArgTransaction.class, FakeOrganizer6.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        assertTrue(tx.canManageInsetsSource());
        assertEquals(6, tx.addInsetsSourceArity());

        FakeToken token = new FakeToken("wechat-task-891");
        FakeBinder owner = new FakeBinder();

        assertTrue(tx.applyTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 3200, 93, 26, 891));
        assertTrue(LiveTaskTransaction.hasTrackedTopInset(new FakeToken("wechat-task-891")));
        assertEquals(List.of("add6:wechat-task-891:idx=0:type=1:frame=[0,0][3200,93]:rects=null"), RECORDED_OPS);
        assertEquals(1, logger.infos.size());
        assertTrue(logger.infos.get(0).contains("TASK_TOP_INSET_APPLIED"));
        assertTrue(logger.infos.get(0).contains("statusBars(0x1)"));
        assertTrue(logger.infos.get(0).contains("captionBar(0x4)"));

        assertTrue(tx.clearTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 26, 891));
        assertFalse(LiveTaskTransaction.hasTrackedTopInset(token));
        assertEquals(List.of(
                "add6:wechat-task-891:idx=0:type=1:frame=[0,0][3200,93]:rects=null",
                "remove4:wechat-task-891:idx=0:type=1"), RECORDED_OPS);
        assertEquals(2, logger.infos.size());
        assertTrue(logger.infos.get(1).contains("TASK_TOP_INSET_REMOVED"));
    }

    @Test
    public void fallsBackToSevenArgFlagsOverloadWhenSixArgAbsent() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, SevenArgOnlyTransaction.class, FakeOrganizer7.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        assertTrue(tx.canManageInsetsSource());
        assertEquals(7, tx.addInsetsSourceArity());

        FakeToken token = new FakeToken("wechat-task-7");
        assertTrue(tx.applyTaskTopInset(
                token, new FakeBinder(), 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 2304, 120, 38, 7));
        assertEquals(List.of("add7:wechat-task-7:idx=0:type=1:frame=[0,0][2304,120]:flags=0"), RECORDED_OPS);
    }

    @Test
    public void fallsBackToFiveArgOverloadWhenBoundingRectsOverloadsAbsent() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, FiveArgOnlyTransaction.class, FakeOrganizer5.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        assertTrue(tx.canManageInsetsSource());
        assertEquals(5, tx.addInsetsSourceArity());

        FakeToken token = new FakeToken("wechat-task-5");
        assertTrue(tx.applyTaskTopInset(
                token, new FakeBinder(), 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 2136, 93, 40, 5));
        assertEquals(List.of("add5:wechat-task-5:idx=0:type=1:frame=[0,0][2136,93]"), RECORDED_OPS);
    }

    @Test
    public void degradesGracefullyWithoutCrashingWhenPlatformLacksInsetsSourceApis() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, NoInsetsMethodTransaction.class, FakeOrganizerNoInsets.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        assertFalse(tx.canManageInsetsSource());
        assertEquals(0, tx.addInsetsSourceArity());

        FakeToken token = new FakeToken("wechat-task-legacy");
        FakeBinder owner = new FakeBinder();
        assertFalse(tx.applyTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 3200, 93, 12, 100));
        assertFalse(LiveTaskTransaction.hasTrackedTopInset(token));
        assertFalse(tx.clearTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 12, 100));
        assertTrue(RECORDED_OPS.isEmpty());
        assertEquals(2, logger.warns.size());
        assertTrue(logger.warns.get(0).contains("TASK_TOP_INSET_UNAVAILABLE"));
        assertTrue(logger.warns.get(1).contains("TASK_TOP_INSET_REMOVE_UNAVAILABLE"));
    }

    @Test
    public void degradesGracefullyAndLogsUnwrappedCauseWhenOrganizerRejectsTransaction() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, SixArgTransaction.class, FakeOrganizer6.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        applyFailure = new SecurityException("uid 2000 rejected by vendor policy");

        FakeToken token = new FakeToken("wechat-task-denied");
        FakeBinder owner = new FakeBinder();
        assertFalse(tx.applyTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 3200, 93, 18, 202));
        assertFalse(LiveTaskTransaction.hasTrackedTopInset(token));
        assertEquals(1, logger.warns.size());
        assertTrue(logger.warns.get(0).contains("TASK_TOP_INSET_FAILED"));
        assertTrue(logger.warns.get(0).contains("uid 2000 rejected by vendor policy"));

        LiveTaskTransaction.trackTopInset(token);
        assertFalse(tx.clearTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 18, 202));
        // Keep token tracked when removal fails so handoff can retry or block Display 0 pollution.
        assertTrue(LiveTaskTransaction.hasTrackedTopInset(token));
        assertEquals(2, logger.warns.size());
        assertTrue(logger.warns.get(1).contains("TASK_TOP_INSET_REMOVE_FAILED"));

        // Retry after transient failure clears and untracks cleanly.
        applyFailure = null;
        assertTrue(tx.clearTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 18, 202));
        assertFalse(LiveTaskTransaction.hasTrackedTopInset(token));
    }

    @Test
    public void refusesToInjectWhenRemoveInsetsSourceIsMissing() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, AddOnlyTransaction.class, FakeOrganizerAddOnly.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        assertFalse(tx.canManageInsetsSource());

        FakeToken token = new FakeToken("wechat-add-only");
        FakeBinder owner = new FakeBinder();
        assertFalse(tx.applyTaskTopInset(
                token, owner, 0, LiveCanvasPolicy.INSET_TYPE_STATUS_BARS, 2304, 54, 15, 303));
        assertFalse(LiveTaskTransaction.hasTrackedTopInset(token));
        assertTrue(RECORDED_OPS.isEmpty());
        assertEquals(1, logger.warns.size());
        assertTrue(logger.warns.get(0).contains("TASK_TOP_INSET_UNAVAILABLE"));
    }

    @Test
    public void skipsInvalidArgumentsWithoutApplyingTransaction() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(
                FakeToken.class, SixArgTransaction.class, FakeOrganizer6.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        FakeToken token = new FakeToken("wechat-task-invalid");
        FakeBinder owner = new FakeBinder();

        assertFalse(tx.applyTaskTopInset(null, owner, 0, 1, 3200, 93, 10, 1));
        assertFalse(tx.applyTaskTopInset(token, null, 0, 1, 3200, 93, 10, 1));
        assertFalse(tx.applyTaskTopInset(token, owner, 0, 1, 0, 93, 10, 1));
        assertFalse(tx.applyTaskTopInset(token, owner, 0, 1, 3200, 0, 10, 1));
        assertFalse(tx.clearTaskTopInset(null, owner, 0, 1, 10, 1));
        assertFalse(tx.clearTaskTopInset(token, null, 0, 1, 10, 1));
        assertTrue(RECORDED_OPS.isEmpty());
    }
}
