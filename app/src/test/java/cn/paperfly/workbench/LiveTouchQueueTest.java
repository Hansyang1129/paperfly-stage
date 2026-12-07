package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class LiveTouchQueueTest {
    @Test public void preservesFifoOrderForFocusKeysAndNonMoveTouches() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, false, 0, () -> executed.add("focus:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("down:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("move1:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("move2:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("up:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 0, () -> executed.add("key:7"), null));

        drain(queue);

        assertEquals(List.of("focus:7", "down:7", "move1:7", "move2:7", "up:7", "key:7"), executed);
    }

    @Test public void shedsOldestQueuedMoveBeyondLimitAndInvokesDropCallback() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("down"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m1"), () -> dropped.add("m1")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m2"), () -> dropped.add("m2")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m3"), () -> dropped.add("m3")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m4"), () -> dropped.add("m4")));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("up"), null));

        drain(queue);

        assertEquals(List.of("m1", "m2"), dropped);
        assertEquals(List.of("down", "m3", "m4", "up"), executed);
    }

    @Test public void doesNotShedMovesAcrossPointerCountOrNonMoveBoundaries() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("1p-a"), () -> dropped.add("1p-a")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("1p-b"), () -> dropped.add("1p-b")));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 2, () -> executed.add("ptr-down"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-a"), () -> dropped.add("2p-a")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-b"), () -> dropped.add("2p-b")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-c"), () -> dropped.add("2p-c")));

        drain(queue);

        assertEquals(List.of("2p-a"), dropped);
        assertEquals(List.of("1p-a", "1p-b", "ptr-down", "2p-b", "2p-c"), executed);
    }

    @Test public void isolatesMoveBacklogPerDisplay() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-1"), () -> dropped.add("d7-1")));
        queue.enqueue(new LiveTouchQueue.Item(8, true, 1, () -> executed.add("d8-1"), () -> dropped.add("d8-1")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-2"), () -> dropped.add("d7-2")));
        queue.enqueue(new LiveTouchQueue.Item(8, true, 1, () -> executed.add("d8-2"), () -> dropped.add("d8-2")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-3"), () -> dropped.add("d7-3")));

        drain(queue);

        assertEquals(List.of("d7-1"), dropped);
        assertEquals(List.of("d8-1", "d7-2", "d8-2", "d7-3"), executed);
    }

    @Test public void typedTouchItemsCoalesceAndReturnDroppedEvent() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m2", token)));
        LiveTouchQueue.Item dropped = queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m3", token));
        assertNotNull(dropped);
        assertEquals(LiveTouchQueue.KIND_TOUCH, dropped.kind);
        assertEquals("m1", dropped.payload);
        assertSame(token, dropped.token);
        assertEquals(2, queue.size());
        assertEquals("m2", queue.poll().payload);
        assertEquals("m3", queue.poll().payload);
    }

    private static void drain(LiveTouchQueue queue) {
        LiveTouchQueue.Item item;
        while ((item = queue.poll()) != null) {
            item.run.run();
        }
    }
}
