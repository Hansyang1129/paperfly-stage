package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class CanvasBudgetTest {
    @Test public void windowsKeepTheirInitialQualityWithinTheSession(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        assertTrue(budget.reserve(1,600,300));
        assertFalse(budget.reserve(2,600,300));
        assertFalse(budget.reserve(2,600,300));
    }
    @Test public void removingAWindowReleasesOnlyItsReservation(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        assertFalse(budget.reserve(2,600,300));
        budget.release(1);
        assertTrue(budget.reserve(3,600,300));
        budget.release(1);
        assertTrue(budget.reserve(3,600,300));
    }
    @Test public void firstWindowCanAlwaysOpenWhenItsNativeBufferExceedsTheBudget(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,1200,300));
        assertFalse(budget.reserve(2,600,300));
    }
    @Test public void releasingAFailedWindowFreesBudgetForRetryAndLaterWindows(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        budget.release(1);
        assertTrue(budget.reserve(2,600,300));
        assertFalse(budget.reserve(1,600,300));
    }
    @Test public void updatingReservationPixelsAdjustsUsedBudgetForSubsequentWindows(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,500,250));
        // Expanding window 1 (e.g. WeType supersampling) consumes budget so window 2 falls back.
        budget.updatePixels(1,800);
        assertFalse(budget.reserve(2,300,150));
        // Reverting window 1 back to 1:1 releases the delta for window 3.
        budget.updatePixels(1,500);
        assertTrue(budget.reserve(3,300,150));
    }
}
