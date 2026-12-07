package cn.paperfly.workbench;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RailGestureTest {
    @Test public void smallMovementRemainsTap(){RailGesture g=new RailGesture(8);g.begin(100,100);g.move(105,104);assertTrue(g.tap());assertFalse(g.dismiss(200,54,0,400));}
    @Test public void eitherDirectionCanDismiss(){for(int direction:new int[]{-1,1}){RailGesture g=new RailGesture(8);g.begin(100,100);g.move(100+direction*90,103);assertTrue(g.dismiss(200,54,0,400));assertFalse(g.tap());}}
    @Test public void verticalScrollCannotBecomeDismissalWhenFingerDrifts(){RailGesture g=new RailGesture(8);g.begin(100,100);g.move(104,125);g.move(250,300);assertEquals(RailGesture.VERTICAL,g.axis);assertFalse(g.dismiss(200,54,0,400));}
    @Test public void shortHorizontalDragIsNotTapOrDismissal(){RailGesture g=new RailGesture(8);g.begin(100,100);g.move(125,101);assertEquals(RailGesture.HORIZONTAL,g.axis);assertFalse(g.tap());assertFalse(g.dismiss(200,54,0,400));}
    @Test public void ambiguousDiagonalDoesNotTriggerTap(){RailGesture g=new RailGesture(8);g.begin(100,100);g.move(130,130);assertFalse(g.tap());assertFalse(g.dismiss(200,54,0,400));}
    @Test public void inwardMovementCanStartMergeWithoutLongPress(){
        RailGesture left=new RailGesture(8);left.begin(100,100);left.move(125,102);assertTrue(left.towardMain(false));assertFalse(left.towardMain(true));
        RailGesture right=new RailGesture(8);right.begin(300,100);right.move(275,102);assertTrue(right.towardMain(true));assertFalse(right.towardMain(false));
    }
    @Test public void outwardAndVerticalMovementStayOutsideMerge(){
        RailGesture outward=new RailGesture(8);outward.begin(100,100);outward.move(75,102);assertFalse(outward.towardMain(false));
        RailGesture vertical=new RailGesture(8);vertical.begin(100,100);vertical.move(102,130);assertFalse(vertical.towardMain(false));
    }
    @Test public void mergeProgressIsDirectionalAndBounded(){
        RailGesture g=new RailGesture(8);g.begin(100,100);g.move(250,102);assertEquals(.75f,g.mergeProgress(200,false),.0001f);assertEquals(0,g.mergeProgress(200,true),.0001f);
        g.move(500,102);assertEquals(1,g.mergeProgress(200,false),.0001f);
    }

    @Test public void portraitSwipeCanDismissBeforeReachingEitherScreenEdge() {
        for (int direction : new int[]{-1, 1}) {
            RailGesture gesture = new RailGesture(26);
            int start = direction < 0 ? 132 : 1148;
            gesture.begin(start, 1180);
            gesture.move(start + direction * 65, 1182);
            assertFalse(gesture.dismiss(217, 176, 0, 1280));
            gesture.move(start + direction * 117, 1183);
            assertTrue(gesture.dismiss(217, 176, 0, 1280));
        }
    }

    @Test public void plentifulRoomKeepsOrdinaryThresholdAndEdgeTapsKeepSlopProtection() {
        RailGesture gesture = new RailGesture(8);
        gesture.begin(260, 100);
        gesture.move(200, 100);
        assertFalse(gesture.dismiss(220, 70, 0, 400));
        gesture.move(189, 100);
        assertTrue(gesture.dismiss(220, 70, 0, 400));

        gesture.begin(13, 100);
        gesture.move(1, 100);
        assertFalse(gesture.dismiss(220, 70, 0, 400));
    }

    @Test public void topRailDownwardDragStartsMergeAndUpwardSwipeDismissesWithTopEdgeCap() {
        RailGesture merge = new RailGesture(8);
        merge.begin(200, 120);
        merge.move(202, 160);
        assertTrue(merge.towardMainTopRail());
        assertFalse(merge.dismissTopRail(300, 48, 0));
        assertEquals(.2f, merge.mergeProgressTopRail(200), .0001f);

        RailGesture scroll = new RailGesture(8);
        scroll.begin(200, 120);
        scroll.move(260, 122);
        assertEquals(RailGesture.HORIZONTAL, scroll.axis);
        assertFalse(scroll.towardMainTopRail());
        assertFalse(scroll.dismissTopRail(300, 48, 0));

        RailGesture dismiss = new RailGesture(12);
        dismiss.begin(200, 110);
        dismiss.move(202, 60);
        assertFalse(dismiss.dismissTopRail(320, 48, 0));
        dismiss.move(202, 20);
        assertTrue(dismiss.dismissTopRail(320, 48, 0));
    }

    @Test public void quickFlickDismissesBelowDistanceThresholdWhileSlowDragOrMicroMoveDoesNot() {
        RailGesture flick = new RailGesture(20);
        flick.begin(260, 400, 0);
        flick.move(230, 402, 16, true, false);
        flick.move(195, 403, 32, true, false);
        assertEquals(RailGesture.HORIZONTAL, flick.axis);
        assertFalse("Pure distance below threshold", flick.pastDismiss(440, 110, 0, 1200));
        assertTrue("Brisk flick should dismiss", flick.dismiss(440, 110, 0, 1200, 650));

        RailGesture slow = new RailGesture(20);
        slow.begin(260, 400, 0);
        slow.move(230, 402, 150, true, false);
        slow.move(195, 403, 300, true, false);
        assertFalse("Slow short drag must not dismiss", slow.dismiss(440, 110, 0, 1200, 650));

        RailGesture micro = new RailGesture(20);
        micro.begin(260, 400, 0);
        micro.move(235, 400, 10, true, false);
        assertFalse("Tiny fast twitch below minFlingDistance must not dismiss", micro.dismiss(440, 110, 0, 1200, 650));
    }

    @Test public void pauseBeforeReleaseOrReverseFlickCancelsDismissal() {
        RailGesture paused = new RailGesture(20);
        paused.begin(260, 400, 0);
        paused.move(195, 400, 25, true, false);
        paused.move(195, 400, 105, true, false);
        assertEquals(0f, paused.velocityX(), .001f);
        assertFalse("Holding finger still clears fling velocity", paused.dismiss(440, 110, 0, 1200, 650));

        RailGesture reversed = new RailGesture(20);
        reversed.begin(300, 400, 0);
        reversed.move(100, 400, 40, true, false);
        reversed.move(145, 400, 70, true, false);
        assertTrue("Still past distance threshold", reversed.pastDismiss(440, 110, 0, 1200));
        assertTrue("Velocity points back toward rail", reversed.velocityX() > 1000f);
        assertFalse("Brisk pull-back cancels dismissal", reversed.dismiss(440, 110, 0, 1200, 650));
    }

    @Test public void nonScrollableRailAcceptsNaturalDiagonalSwipeAndScrollableEliminatesDeadZone() {
        RailGesture nonScrollable = new RailGesture(20);
        nonScrollable.begin(200, 400, 0);
        nonScrollable.move(170, 434, 24, false, false);
        assertEquals(RailGesture.HORIZONTAL, nonScrollable.axis);
        assertTrue(nonScrollable.lockedOutward(false));

        RailGesture straightVertical = new RailGesture(20);
        straightVertical.begin(200, 400, 0);
        straightVertical.move(190, 445, 24, false, false);
        assertEquals(RailGesture.VERTICAL, straightVertical.axis);
        assertFalse(straightVertical.dismiss(440, 110, 0, 1200, 650));

        RailGesture obliqueScrollable = new RailGesture(20);
        obliqueScrollable.begin(200, 400, 0);
        obliqueScrollable.move(170, 425, 24, true, false);
        assertEquals("Previously stuck in 37.5-47.7 deg dead zone", RailGesture.HORIZONTAL, obliqueScrollable.axis);

        RailGesture topNonScrollable = new RailGesture(20);
        topNonScrollable.begin(300, 180, 0);
        topNonScrollable.move(334, 150, 24, false, true);
        assertEquals(RailGesture.VERTICAL, topNonScrollable.axis);
        assertTrue(topNonScrollable.lockedOutwardTopRail());
    }

    @Test public void outwardLockPreventsPullBackFromHijackingIntoMergeAndSubtractsSlopJump() {
        RailGesture leftRail = new RailGesture(24);
        leftRail.begin(200, 400, 0);
        leftRail.move(174, 400, 16, true, false);
        assertEquals(RailGesture.HORIZONTAL, leftRail.axis);
        assertEquals(-2f, leftRail.dragDx(), .01f);
        assertTrue(leftRail.lockedOutward(false));
        leftRail.move(215, 400, 40, true, false);
        assertFalse("Pulling past start must not flip to inward merge", leftRail.towardMain(false));

        RailGesture rightRail = new RailGesture(24);
        rightRail.begin(900, 400, 0);
        rightRail.move(926, 400, 16, true, false);
        assertTrue(rightRail.lockedOutward(true));
        rightRail.move(885, 400, 40, true, false);
        assertFalse(rightRail.towardMain(true));

        RailGesture topRail = new RailGesture(24);
        topRail.begin(300, 180, 0);
        topRail.move(300, 154, 16, true, true);
        assertEquals(-2f, topRail.dragDy(), .01f);
        assertTrue(topRail.lockedOutwardTopRail());
        topRail.move(300, 195, 40, true, true);
        assertFalse(topRail.towardMainTopRail());
    }

    @Test public void topRailQuickFlickAndHistoricalSamplesWorkAccurately() {
        RailGesture topFlick = new RailGesture(20);
        topFlick.begin(300, 220, 0);
        topFlick.sample(300, 200, 10);
        topFlick.sample(300, 175, 20);
        topFlick.move(300, 155, 30, true, true);
        assertEquals(RailGesture.VERTICAL, topFlick.axis);
        assertTrue(topFlick.velocityY() < -2000f);
        assertTrue(topFlick.dismissTopRail(360, 100, 0, 650));
    }
}
