package cn.paperfly.workbench;

import java.util.ArrayDeque;

/** Waits for a consumed frame at or after the timestamp reported by the resize path. */
final class CanvasCommitQueue {
    private static final class Commit {
        final CanvasSize size;
        final long after;
        Commit(CanvasSize size,long after){this.size=size;this.after=after;}
    }
    private final ArrayDeque<Commit> pending=new ArrayDeque<>();
    private boolean interactionDeferred;
    void add(CanvasSize size,long frameAfterNanos){pending.addLast(new Commit(size,frameAfterNanos));}
    boolean isEmpty(){return pending.isEmpty();}
    CanvasSize ready(long frameNanos){
        CanvasSize size=null;
        while(!pending.isEmpty()&&frameNanos>=pending.peekFirst().after)size=pending.removeFirst().size;
        if(pending.isEmpty())interactionDeferred=false;
        return size;
    }

    // A static window can keep its last frame indefinitely. Release the UI wait without
    // treating that frame as a commit or dropping the eventual matching frame.
    boolean deferInteraction(){
        if(pending.isEmpty()||interactionDeferred)return false;
        interactionDeferred=true;
        return true;
    }

    boolean interactionDeferred(){return interactionDeferred;}
    void clear(){pending.clear();interactionDeferred=false;}
}
