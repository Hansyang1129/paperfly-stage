package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class CanvasSizeTest {
    @Test public void closingHorizontalOrVerticalMembersKeepsPixelScaleAndDensity(){
        for(boolean vertical:new boolean[]{false,true}){
            int cardW=vertical?1550:2460,cardH=vertical?2460:1550;
            CanvasSize before=CanvasSize.paneWithin(vertical?1550:814,vertical?814:1550,387,cardW,cardH);
            int originalDensity=before.density,unchangedAxis=vertical?before.width:before.height;
            for(int expanded:new int[]{1226,2460}){
                CanvasSize next=CanvasSize.paneWithin(vertical?1550:expanded,vertical?expanded:1550,387,cardW,cardH)
                        .preservingDensityOnExpansion(before.width,before.height,before.density);
                assertEquals(originalDensity,next.density);
                assertEquals(unchangedAxis,vertical?next.width:next.height);
                assertTrue(next.width<=1920&&next.height<=1920);before=next;
            }
        }
    }
    @Test public void shrinkingStillMakesRoomForControls(){
        CanvasSize full=CanvasSize.paneWithin(2460,1550,387,2460,1550);
        CanvasSize small=CanvasSize.paneWithin(500,1550,387,2460,1550)
                .preservingDensityOnExpansion(full.width,full.height,full.density);
        assertTrue(small.density<full.density);assertTrue(small.width*160f/small.density>=360);
    }
    @Test public void sharedProjectionIsEvenAndRetainsFullCardQuality(){
        CanvasSize full=CanvasSize.pane(2460,1550,387),shared=CanvasSize.paneWithin(2460,1550,387,2460,1550);
        assertEquals(full.width,shared.width);assertEquals(full.height,shared.height);assertEquals(full.density,shared.density);
        CanvasSize pane=CanvasSize.paneWithin(813,1551,387,2461,1551);
        assertEquals(0,pane.width%2);assertEquals(0,pane.height%2);
        assertThrows(IllegalArgumentException.class,()->CanvasSize.paneWithin(600,900,300,0,1200));
    }
    @Test public void removingSideCardsKeepsMemberCanvasAcrossOrientationsAndModes(){
        for(boolean full:new boolean[]{false,true})for(int[] screen:new int[][]{{2304,1440},{1440,2304}}){
            StageLayout before=new StageLayout(screen[0],screen[1],2.25f,full,5,cn.paperfly.workbench.model.WorkspaceStyle.DEFAULT);
            StageLayout.Bounds pane=before.target(0,0);
            CanvasSize original=CanvasSize.pane(Math.round(pane.width()),Math.round(pane.height()),360);
            for(int remaining=1;remaining<=4;remaining++){
                StageLayout after=new StageLayout(screen[0],screen[1],2.25f,full,remaining,cn.paperfly.workbench.model.WorkspaceStyle.DEFAULT);
                StageLayout.Bounds next=after.target(0,0);
                CanvasSize current=CanvasSize.pane(Math.round(next.width()),Math.round(next.height()),360);
                assertEquals(original.width,current.width);assertEquals(original.height,current.height);assertEquals(original.density,current.density);
            }
        }
    }
    @Test public void wideGroupPanesKeepNativeDensityAndReadableWidth(){
        CanvasSize landscape=CanvasSize.pane(880,1104,360),portrait=CanvasSize.pane(992,886,360);
        assertEquals(360,landscape.density);assertEquals(360,portrait.density);
        assertTrue(landscape.width*160f/landscape.density>=360);assertEquals(880,landscape.width);
    }
    @Test public void largePanesKeepNativeEffectiveDensityAcrossResolutions(){
        int[][] panes={{1724,1144,360},{2462,1549,440}};
        for(int[] pane:panes){
            CanvasSize size=CanvasSize.paneWithin(pane[0],pane[1],pane[2],pane[0],pane[1]);
            assertEquals(pane[2],size.density*(pane[0]/(float)size.width),1);
            assertTrue(size.width*160f/size.density>=360);
        }
    }
    @Test public void fullWorkspaceFillsHeightAndKeepsDeviceDensity(){
        CanvasSize normal=CanvasSize.from(2304,1440,360),full=CanvasSize.workspace(2304,1440,360,455);
        assertEquals(normal.height,full.height);assertEquals(normal.density,full.density);
        assertEquals(1440,full.height*(1849d/full.width),2);
        CanvasSize portrait=CanvasSize.workspace(1440,2304,360,270);
        assertEquals(300,portrait.density);assertEquals(2304,portrait.height*(1170d/portrait.width),3);
    }
    @Test public void singleAppWorkspaceUsesWholeDevice(){
        CanvasSize size=CanvasSize.workspace(2304,1440,360,0);assertEquals(1920,size.width);assertEquals(1200,size.height);
        assertThrows(IllegalArgumentException.class,()->CanvasSize.workspace(1440,2304,360,1440));
    }
    @Test public void rotationSwapsCanvasAxesWithoutChangingDensity(){
        CanvasSize landscape=CanvasSize.from(2304,1440,360),portrait=CanvasSize.from(1440,2304,360);
        assertEquals(1920,landscape.width);assertEquals(1200,landscape.height);
        assertEquals(landscape.width,portrait.height);assertEquals(landscape.height,portrait.width);assertEquals(300,portrait.density);
    }
    @Test public void phonesKeepTheirResolutionAndTallOrientation(){
        CanvasSize size=CanvasSize.from(1080,2400,420);
        assertEquals(864,size.width);assertEquals(1920,size.height);assertEquals(336,size.density);
    }
    @Test public void buffersAreEvenAndBounded(){
        CanvasSize size=CanvasSize.from(1601,2561,400);
        assertEquals(0,size.width%2);assertEquals(0,size.height%2);assertTrue(size.width>=320);assertTrue(size.height<=1920);
        assertThrows(IllegalArgumentException.class,()->CanvasSize.from(0,1440,360));
    }
    @Test public void legacyDisplaysCanRenderNativePixelsWithoutChangingLogicalLayout(){
        CanvasSize before=CanvasSize.paneWithin(2685,1819,400,2685,1819);
        CanvasSize nativeSize=CanvasSize.nativePaneWithin(2685,1819,400,2685,1819);
        assertEquals(1920,before.width);assertEquals(1300,before.height);assertEquals(286,before.density);
        assertEquals(2684,nativeSize.width);assertEquals(1818,nativeSize.height);assertEquals(400,nativeSize.density);
        assertEquals(before.width*160f/before.density,nativeSize.width*160f/nativeSize.density,1);
        assertEquals(before.height*160f/before.density,nativeSize.height*160f/nativeSize.density,1);
    }
    @Test public void nativeCanvasUsesTheExistingServiceEdgeLimitAsItsBudget(){
        CanvasSize size=CanvasSize.nativePaneWithin(4000,2200,480,4000,2200);
        assertEquals(3200,size.width);assertEquals(1760,size.height);assertEquals(384,size.density);
        assertEquals(0,size.width%2);assertEquals(0,size.height%2);
        assertEquals(1920,CanvasSize.paneWithin(4000,2200,480,4000,2200).width);
    }
    @Test public void stableBufferCoversNormalFullscreenAndBothOrientations(){
        cn.paperfly.workbench.model.WorkspaceStyle style=cn.paperfly.workbench.model.WorkspaceStyle.DEFAULT;
        int edge=CanvasSize.stableBufferEdge(3200,2136,2.5f,7,style);
        assertEquals(edge,CanvasSize.stableBufferEdge(2136,3200,2.5f,7,style));
        assertEquals(0,edge%2);assertTrue(edge>=1920&&edge<=3200);
        for(int mode:new int[]{cn.paperfly.workbench.model.WorkspaceStyle.CARDS_DEFAULT,cn.paperfly.workbench.model.WorkspaceStyle.CARDS_COMPACT,cn.paperfly.workbench.model.WorkspaceStyle.CARDS_ICONS})
            for(boolean portrait:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}){
                cn.paperfly.workbench.model.WorkspaceStyle current=new cn.paperfly.workbench.model.WorkspaceStyle(style.backgroundStart,style.backgroundMiddle,style.backgroundEnd,
                        style.portraitRailDp,style.landscapeRailDp,style.maxRailFraction,false,mode,1f,"",0,true);
                int width=portrait?2136:3200,height=portrait?3200:2136;
                StageLayout layout=new StageLayout(width,height,2.5f,full,7,current);
                layout.dockInset=full?0:Math.round(StageLayout.DOCK_INSET_DP*2.5f);
                StageLayout.Bounds target=layout.canvasTarget(0,0);
                assertTrue(target.width()<=edge);assertTrue(target.height()<=edge);
            }
        assertEquals(1920,CanvasSize.stableBufferEdge(1080,1920,2.75f,3,style));
    }

    @Test public void stableBufferCoversHiddenRailWhenOpenedWithVisibleRail(){
        cn.paperfly.workbench.model.WorkspaceStyle visible=cn.paperfly.workbench.model.WorkspaceStyle.DEFAULT;
        cn.paperfly.workbench.model.WorkspaceStyle hidden=visible.withRailHidden(true);
        int edge=CanvasSize.stableBufferEdge(2560,1600,2f,5,visible);
        for(boolean portrait:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}){
            int width=portrait?1600:2560,height=portrait?2560:1600;
            StageLayout layout=new StageLayout(width,height,2f,full,5,hidden);
            layout.dockInset=full?0:Math.round(StageLayout.DOCK_INSET_DP*2f);
            StageLayout.Bounds target=layout.canvasTarget(0,0);
            assertTrue(target.width()<=edge);
            assertTrue(target.height()<=edge);
        }
    }
}
