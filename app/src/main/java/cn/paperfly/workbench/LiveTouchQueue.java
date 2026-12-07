package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Pure-Java FIFO input dispatch queue that preserves strict ordering for focus, keys, and touch
 * transitions while bounding queued ACTION_MOVE backlog per display under unbuffered high-rate input.
 */
final class LiveTouchQueue {
    static final int DEFAULT_MAX_QUEUED_MOVES = 2;
    static final int KIND_RUNNABLE = 0;
    static final int KIND_TOUCH = 1;
    static final int KIND_KEY = 2;
    static final int KIND_FOCUS = 3;

    static final class Item {
        final int kind;
        final int displayId;
        final boolean coalescableMove;
        final int pointerCount;
        final Runnable run;
        final Runnable onDrop;
        final Object payload;
        final Object token;

        Item(int displayId, boolean coalescableMove, int pointerCount, Runnable run, Runnable onDrop) {
            this.kind = KIND_RUNNABLE;
            this.displayId = displayId;
            this.coalescableMove = coalescableMove;
            this.pointerCount = pointerCount;
            this.run = run;
            this.onDrop = onDrop;
            this.payload = null;
            this.token = null;
        }

        private Item(int kind, int displayId, boolean coalescableMove, int pointerCount, Object payload, Object token) {
            this.kind = kind;
            this.displayId = displayId;
            this.coalescableMove = coalescableMove;
            this.pointerCount = pointerCount;
            this.run = null;
            this.onDrop = null;
            this.payload = payload;
            this.token = token;
        }

        static Item touch(int displayId, boolean coalescableMove, int pointerCount, Object event, Object token) {
            return new Item(KIND_TOUCH, displayId, coalescableMove, pointerCount, event, token);
        }

        static Item key(int displayId, Object event, Object token) {
            return new Item(KIND_KEY, displayId, false, 0, event, token);
        }

        static Item focus(int displayId, Object token) {
            return new Item(KIND_FOCUS, displayId, false, 0, null, token);
        }
    }

    private final ArrayDeque<Item> queue = new ArrayDeque<>();
    private final int maxQueuedMoves;

    LiveTouchQueue() {
        this(DEFAULT_MAX_QUEUED_MOVES);
    }

    LiveTouchQueue(int maxQueuedMoves) {
        this.maxQueuedMoves = Math.max(1, maxQueuedMoves);
    }

    Item enqueue(Item item) {
        if (item == null || (item.kind == KIND_RUNNABLE && item.run == null)) return null;
        Item dropped = null;
        synchronized (this) {
            if (item.coalescableMove && !queue.isEmpty()) {
                // Only shed an earlier queued ACTION_MOVE if it sits in the contiguous tail of
                // matching moves for this display, so ordering relative to DOWN/UP/focus/keys stays exact.
                int matchingTail = 0;
                Item oldestMatching = null;
                Iterator<Item> reverse = queue.descendingIterator();
                while (reverse.hasNext()) {
                    Item candidate = reverse.next();
                    if (candidate.displayId != item.displayId) continue;
                    if (!candidate.coalescableMove || candidate.pointerCount != item.pointerCount) break;
                    matchingTail++;
                    oldestMatching = candidate;
                }
                if (matchingTail >= maxQueuedMoves && oldestMatching != null) {
                    queue.remove(oldestMatching);
                    dropped = oldestMatching;
                }
            }
            queue.addLast(item);
            notify();
        }
        if (dropped != null && dropped.onDrop != null) {
            dropped.onDrop.run();
        }
        return dropped;
    }

    synchronized Item poll() {
        return queue.pollFirst();
    }

    Item take() throws InterruptedException {
        synchronized (this) {
            while (queue.isEmpty()) {
                wait();
            }
            return queue.removeFirst();
        }
    }

    synchronized int size() {
        return queue.size();
    }
}
