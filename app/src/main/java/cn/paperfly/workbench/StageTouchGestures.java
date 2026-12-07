package cn.paperfly.workbench;

import android.view.MotionEvent;
import java.util.function.*;

/** Claims local multitouch streams and cancels the original app before switching. */
final class StageTouchGestures {
    /** The rail rectangle in raw screen coordinates, supplied by the stage. */
    interface RailHit { boolean hit(float rawX, float rawY); }
    private final MultitouchGesture gesture;private final BooleanSupplier blocked;
    private final Runnable cancelTouches;private final IntConsumer command;
    private final RailHit railHit;private final IntConsumer railSideCommand;
    private final RailSideGesture railSide;
    private boolean owned,finished,railSideClaimed;
    StageTouchGestures(float density,BooleanSupplier blocked,Runnable cancelTouches,IntConsumer command,
            RailHit railHit,IntConsumer railSideCommand){
        gesture=new MultitouchGesture(64*density);this.blocked=blocked;this.cancelTouches=cancelTouches;this.command=command;
        this.railHit=railHit;this.railSideCommand=railSideCommand;railSide=new RailSideGesture(48*density);
    }
    boolean dispatch(MotionEvent event,Predicate<MotionEvent> downstream){
        int action=event.getActionMasked(),count=event.getPointerCount();
        if(action==MotionEvent.ACTION_DOWN){owned=false;finished=false;railSideClaimed=false;gesture.cancel();railSide.cancel();}
        if(blocked.getAsBoolean()&&!owned&&!railSideClaimed)return downstream.test(event);
        if(blocked.getAsBoolean()){finished=true;gesture.cancel();railSide.cancel();railSideClaimed=false;}
        if(!finished&&!railSideClaimed&&action==MotionEvent.ACTION_POINTER_DOWN&&count>=4&&count<=5){
            if(!owned){cancelDownstream(event,downstream);cancelTouches.run();owned=true;}
            float[] center=center(event);gesture.begin(center[0],center[1],center[2]);
        }
        // A three-finger push only becomes ours once it is clearly sideways over the rail; until
        // then the stream keeps flowing to the app so three-finger taps and vertical swipes pass.
        if(!owned&&!railSideClaimed&&!finished&&action==MotionEvent.ACTION_POINTER_DOWN&&count==3&&railHit!=null){
            float[] center=center(event);if(railHit.hit(center[0],center[1]))railSide.begin(center[0],center[1]);
        }
        if(!owned&&!railSideClaimed&&railSide.active()){
            if(action==MotionEvent.ACTION_MOVE){
                float[] center=center(event);
                if(railSide.move(center[0],center[1])){railSideClaimed=true;cancelDownstream(event,downstream);cancelTouches.run();}
            }else if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP)railSide.cancel();
        }
        if(railSideClaimed){
            if(action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_UP){
                float[] center=center(event);int direction=railSide.finish(center[0],center[1]);
                railSideClaimed=false;finished=true;
                if(direction!=RailSideGesture.NONE&&railSideCommand!=null)railSideCommand.accept(direction);
            }else if(action==MotionEvent.ACTION_CANCEL){railSide.cancel();railSideClaimed=false;finished=true;}
            return true;
        }
        if(!owned)return downstream.test(event);
        if(count>5||action==MotionEvent.ACTION_CANCEL){finished=true;gesture.cancel();}
        if(!finished&&action==MotionEvent.ACTION_POINTER_UP){float[] center=center(event);int intent=gesture.finish(center[0],center[1],center[2]);finished=true;if(intent!=MultitouchGesture.NONE)command.accept(intent);}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){owned=false;gesture.cancel();}
        return true;
    }
    private void cancelDownstream(MotionEvent event,Predicate<MotionEvent> downstream){
        MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);downstream.test(cancel);cancel.recycle();
    }
    private float[] center(MotionEvent event){float x=0,y=0;int n=event.getPointerCount();for(int i=0;i<n;i++){x+=event.getX(i);y+=event.getY(i);}x/=n;y/=n;float radius=0;for(int i=0;i<n;i++)radius+=Math.hypot(event.getX(i)-x,event.getY(i)-y);return new float[]{x,y,radius/n};}
}
