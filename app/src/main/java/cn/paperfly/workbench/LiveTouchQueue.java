package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Pure-Java FIFO input dispatch queue that preserves strict ordering for focus, keys, and touch
 * transitions while bounding queued ACTION_MOVE backlog per display under unbuffered high-rate input.
 */
final class LiveTouchQueue {
    static final int DEFAULT_MAX_QUEUED_MOVES = 2;

    static final class Item {
        final int displayId;
        final boolean coalescableMove;
        final int pointerCount;
        final Runnable run;
        final Runnable onDrop;

        Item(int displayId, boolean coalescableMove, int pointerCount, Runnable run, Runnable onDrop) {
            this.displayId = displayId;
            this.coalescableMove = coalescableMove;
            this.pointerCount = pointerCount;
            this.run = run;
            this.onDrop = onDrop;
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

    void enqueue(Item item) {
        if (item == null || item.run == null) return;
        Item dropped = null;
        synchronized (this) {
            if (item.coalescableMove) {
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
