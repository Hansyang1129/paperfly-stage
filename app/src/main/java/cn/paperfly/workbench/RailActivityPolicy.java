package cn.paperfly.workbench;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class RailActivityPolicy {
    static final class Card {
        final String id;
        final boolean primary,ready,pauseReady;
        private final int[] displays;
        Card(String id,boolean primary,boolean ready,int... displays){
            this(id,primary,ready,ready,displays);
        }
        Card(String id,boolean primary,boolean ready,boolean pauseReady,int... displays){
            this.id=id;this.primary=primary;this.ready=ready;this.pauseReady=pauseReady;this.displays=displays.clone();
        }
        int[] displays(){return displays.clone();}
    }
    static final class FrameGate {
        private int waitingAfter=-1;
        void reset(){waitingAfter=-1;}
        void resizeResumed(int requestFrames,int currentFrames){
            if(currentFrames<=requestFrames)waitingAfter=Math.max(waitingAfter,requestFrames);
        }
        boolean pauseReady(int frames){return frames>0&&(waitingAfter<0||frames>waitingAfter);}
        boolean onFrame(int frames){
            if(waitingAfter<0||frames<=waitingAfter)return false;
            waitingAfter=-1;return true;
        }
    }
    /**
     * Bounded detector for late-spawned root tasks (e.g., delayed login dialogs or post-splash
     * activities) that render on an already-paused side-rail VirtualDisplay.
     */
    static final class EscapeGuard {
        static final long SETTLE_MS=800L;
        static final long COOLDOWN_MS=4000L;
        static final int MAX_ATTEMPTS=3;
        private boolean armed;
        private long armedAtMs;
        private long lastTriggerMs=Long.MIN_VALUE;
        private int attempts;
        void onPaused(long nowMs){
            if(!armed){
                armed=true;
                armedAtMs=nowMs;
                lastTriggerMs=Long.MIN_VALUE;
                attempts=0;
            }
        }
        void onResumedOrReset(){
            armed=false;
            armedAtMs=0L;
            lastTriggerMs=Long.MIN_VALUE;
            attempts=0;
        }
        boolean onFrame(long nowMs){
            if(!armed||attempts>=MAX_ATTEMPTS)return false;
            if(nowMs-armedAtMs<SETTLE_MS)return false;
            if(lastTriggerMs!=Long.MIN_VALUE&&nowMs-lastTriggerMs<COOLDOWN_MS)return false;
            lastTriggerMs=nowMs;
            attempts++;
            return true;
        }
    }
    static final class Request {
        final long generation;
        final String cardId;
        final boolean active;
        private final int[] displays;
        Request(long generation,String cardId,boolean active,int... displays){
            this.generation=generation;this.cardId=cardId;this.active=active;this.displays=displays.clone();
        }
        boolean active(){return active;}
        int[] displays(){return displays.clone();}
    }
    private final Set<Integer> paused=new HashSet<>(),pausing=new HashSet<>(),resumeRequired=new HashSet<>();
    private boolean keepActive=false,interactive;
    private long generation;
    private String signature="";
    boolean keepActive(){return keepActive;}
    boolean effectiveKeepActive(){return keepActive||interactive;}
    void setKeepActive(boolean value){if(keepActive!=value){keepActive=value;generation++;}}
    void setInteractive(boolean value){if(interactive!=value){interactive=value;generation++;}}
    Request sync(List<Card> cards,boolean settled){
        Set<Integer> known=new HashSet<>();StringBuilder next=new StringBuilder();
        for(Card card:cards){
            next.append(card.id).append(':').append(card.primary).append(':').append(card.ready).append(':').append(card.pauseReady).append(':');
            for(int display:card.displays){known.add(display);next.append(display).append(',');}
            next.append(';');
        }
        paused.retainAll(known);pausing.retainAll(known);resumeRequired.retainAll(known);
        String value=next.toString();if(!signature.equals(value)){signature=value;generation++;}
        for(Card card:cards)if(card.primary&&eligible(card)&&needsResume(card))return request(card,true);
        if(!settled&&!interactive)return null;
        if(effectiveKeepActive()){
            for(Card card:cards)if(eligible(card)&&needsResume(card))return request(card,true);
            return null;
        }
        for(Card card:cards)if(!card.primary&&eligible(card)&&card.pauseReady&&needsPause(card))return request(card,false);
        return null;
    }
    Request resume(Card card){
        long token=++generation;
        if(!eligible(card))return null;
        if(!effectiveKeepActive()&&!card.primary||needsResume(card))return new Request(token,card.id,true,card.displays);
        return null;
    }
    static final class Completion {
        private final boolean current,refreshVisuals;
        Completion(boolean current,boolean refreshVisuals){this.current=current;this.refreshVisuals=refreshVisuals;}
        boolean current(){return current;}
        boolean refreshVisuals(){return refreshVisuals;}
    }
    Completion finish(Request request,boolean success){
        if(request==null)return new Completion(false,false);
        for(int display:request.displays){
            pausing.remove(display);
            if(success){
                resumeRequired.remove(display);
                if(request.active)paused.remove(display);else paused.add(display);
            }else{
                resumeRequired.add(display);
                if(!request.active)paused.remove(display);
            }
        }
        return new Completion(request.generation==generation,success);
    }
    boolean complete(Request request,boolean success){return finish(request,success).current();}
    void cancelUndispatchedPause(Request request){
        for(int display:request.displays)pausing.remove(display);
    }
    boolean isPaused(int display){return paused.contains(display);}
    boolean hasInactive(){return !paused.isEmpty()||!pausing.isEmpty()||!resumeRequired.isEmpty();}
    boolean inactive(int display){return paused.contains(display)||pausing.contains(display)||resumeRequired.contains(display);}
    void invalidate(){generation++;}
    void resumed(int display){if(paused.remove(display)|pausing.remove(display)|resumeRequired.remove(display))generation++;}
    void forget(int display){if(paused.remove(display)|pausing.remove(display)|resumeRequired.remove(display))generation++;}
    private boolean eligible(Card card){return card!=null&&card.ready&&card.displays.length>0;}
    boolean needsResume(Card card){if(card==null)return false;for(int display:card.displays)if(inactive(display))return true;return false;}
    private boolean needsPause(Card card){for(int display:card.displays)if(!inactive(display))return true;return false;}
    private Request request(Card card,boolean active){
        Request request=new Request(++generation,card.id,active,card.displays);
        if(!active)for(int display:request.displays)pausing.add(display);
        return request;
    }
}
