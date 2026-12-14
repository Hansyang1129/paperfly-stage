package cn.paperfly.workbench;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RailLayoutTest {
    @Test public void smallListCentersAndCannotScroll(){assertEquals(100,RailLayout.itemTop(0,2,150,500,100),.01);assertEquals(0,RailLayout.maxOffset(2,150,500),.01);}
    @Test public void longListRetainsReadableSizeAndCanReachLastItem(){float max=RailLayout.maxOffset(11,140,560);assertEquals(980,max,.01);assertEquals(420,RailLayout.itemTop(10,11,140,560,max),.01);}
    @Test public void removingAtEndClampsScrollInsteadOfLosingAllWindows(){assertEquals(140,RailLayout.clamp(800,5,140,560),.01);assertEquals(0,RailLayout.clamp(800,1,140,560),.01);}
    @Test public void negativeOrExcessScrollStaysWithinBounds(){assertEquals(0,RailLayout.clamp(-80,8,140,560),.01);assertEquals(560,RailLayout.clamp(900,8,140,560),.01);}

    @Test public void sideRailSlackLeavesBlankThirdAboveAndBelow(){
        float slack=RailLayout.slack(600);
        assertEquals(200,slack,.001f);
        // Fitting content: the centred stack can travel a third in either direction.
        assertEquals(-200,RailLayout.clamp(-1e6f,4,100,600,slack),.001f);
        assertEquals(200,RailLayout.maxOffset(4,100,600,slack),.001f);
        assertEquals(300,RailLayout.itemTop(0,4,100,600,-200,slack),.001f);
        // Overflowing content: the same extra travel is added after the last card.
        assertEquals(600,RailLayout.maxOffset(10,100,600,slack),.001f);
        assertEquals(200,RailLayout.itemTop(0,10,100,600,-200,slack),.001f);
        assertEquals(420,RailLayout.itemTop(9,10,140,560,RailLayout.maxOffset(10,140,560,slack)-slack,slack),.01f);
    }

    @Test public void zeroSlackKeepsLegacyClampingForTopRails(){
        assertEquals(0,RailLayout.maxOffset(2,150,500,0),.01);
        assertEquals(0,RailLayout.clamp(-80,8,140,560,0),.01);
        assertEquals(560,RailLayout.clamp(900,8,140,560,0),.01);
        assertEquals(100,RailLayout.itemTop(0,2,150,500,100,0),.01);
    }
}
