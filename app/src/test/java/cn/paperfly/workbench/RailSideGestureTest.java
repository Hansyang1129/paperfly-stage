package cn.paperfly.workbench;
import org.junit.Test;
import static org.junit.Assert.*;
public class RailSideGestureTest {
    @Test public void sidewaysPushPastSlopSelectsTheSideItMovesToward(){
        RailSideGesture right=new RailSideGesture(64);
        right.begin(100,400);
        assertFalse(right.move(130,405));
        assertTrue(right.move(180,410));
        assertEquals(RailSideGesture.TO_RIGHT,right.finish(200,410));
        RailSideGesture left=new RailSideGesture(64);
        left.begin(600,300);
        assertTrue(left.move(500,300));
        assertEquals(RailSideGesture.TO_LEFT,left.finish(480,300));
    }
    @Test public void shortOrVerticalPushesNeverClaimAndKeepPassingThrough(){
        RailSideGesture shortPush=new RailSideGesture(64);
        shortPush.begin(100,400);
        assertFalse(shortPush.move(150,405));
        assertEquals(RailSideGesture.NONE,shortPush.finish(150,405));
        RailSideGesture vertical=new RailSideGesture(64);
        vertical.begin(100,400);
        assertFalse(vertical.move(120,520));
        assertEquals(RailSideGesture.NONE,vertical.finish(120,520));
    }
    @Test public void cancelAndRepeatedFinishCannotFireTwice(){
        RailSideGesture gesture=new RailSideGesture(64);
        gesture.begin(600,300);
        assertTrue(gesture.move(500,300));
        gesture.cancel();
        assertEquals(RailSideGesture.NONE,gesture.finish(400,300));
        gesture.begin(600,300);
        assertTrue(gesture.move(500,300));
        assertEquals(RailSideGesture.TO_LEFT,gesture.finish(400,300));
        assertEquals(RailSideGesture.NONE,gesture.finish(400,300));
    }
}
