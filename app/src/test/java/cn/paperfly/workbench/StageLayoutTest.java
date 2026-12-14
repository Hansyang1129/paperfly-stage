package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceStyle;
import org.junit.Test;
import static org.junit.Assert.*;

public class StageLayoutTest {
    @Test public void compactCanvasUsesMeasuredSceneEvenWhenMetricsOverstateHeight(){
        float density=2.0625f;
        WorkspaceStyle compact=new WorkspaceStyle(0,0,0,112,190,.19f,false,true,1,"",0);
        StageLayout.NormalScene normal=new StageLayout.NormalScene();
        assertTrue(normal.resolve(2000,1333,density,false,2000,1236));
        StageLayout scene=new StageLayout(2000,1236,density,false,4,compact);
        StageLayout.Bounds pane=scene.target(0,0);
        StageLayout.Bounds old=new StageLayout(2000,1290,density,false,4,compact).canvasTarget(0,0);
        assertEquals(53,2000-StageLayout.fitCanvas(pane,(int)old.width()&~1,(int)old.height()).right,1);
        StageLayout canvas=new StageLayout(normal.width(),normal.height(),density,false,4,compact);
        StageLayout.Bounds target=canvas.canvasTarget(0,0);
        StageLayout.Bounds fitted=StageLayout.fitCanvasAtNativeScale(pane,(int)target.width()&~1,(int)target.height()&~1);
        assertEquals(17,2000-fitted.right,1);
        assertEquals(scene.railWidth()+8,fitted.left,1);
        assertEquals(1202,fitted.height(),0);
        assertTrue(normal.resolve(2000,1333,density,false,2000,1290));
        assertEquals(1290,normal.height());
    }

    @Test public void fullscreenRailUsesOnlyMatchingNormalMeasurements(){
        StageLayout.NormalScene normal=new StageLayout.NormalScene();
        assertFalse(normal.resolve(2000,1333,2,true,2000,1333));
        assertFalse(normal.resolve(2000,1333,2,false,0,0));
        assertTrue(normal.resolve(2000,1333,2,false,1980,1236));
        assertTrue(normal.resolve(2000,1333,2,true,2000,1333));
        assertEquals(1980,normal.width());
        assertEquals(1236,normal.height());
        normal.invalidate();
        assertFalse(normal.resolve(2000,1333,2,true,2000,1333));
        assertTrue(normal.resolve(2000,1333,2,false,2000,1290));
        assertTrue(normal.resolve(2000,1333,2,true,2000,1333));
        assertEquals(1290,normal.height());
        assertFalse(normal.resolve(1333,2000,2,true,1333,2000));
        assertFalse(normal.resolve(2000,1333,3,true,2000,1333));
        assertTrue(normal.resolve(1333,2000,2,false,1333,1900));
        assertEquals(1333,normal.width());
        assertEquals(1900,normal.height());
    }

    @Test public void independentPaneResizeKeepsItsTopAndBottomAnchored(){
        StageLayout.CardPose pose=new StageLayout.CardPose();
        for(float sx:new float[]{.25f,.5f,.8f,1f})for(float sy:new float[]{.3f,.7f,1f}){
            pose.set(400,120,sx,sy,2400,0,900);
            assertEquals(400,pose.translationX+pose.pivotX*(1-pose.scale),.001f);
            assertEquals(120,pose.translationY+pose.pivotY*(1-pose.scaleY),.001f);
            assertEquals(120+1600*sy,pose.translationY+pose.pivotY*(1-pose.scaleY)+1600*pose.scaleY,.001f);
        }
    }
    @Test public void independentResizeKeepsTheSharedPerspectiveHorizon(){
        StageLayout.CardPose pose=new StageLayout.CardPose();
        for(float yaw:new float[]{-StageLayout.SIDE_YAW,0,StageLayout.SIDE_YAW}){
            pose.set(120,400,.3f,.65f,1800,yaw,950);
            assertEquals(950,pose.translationY+pose.pivotY,.001f);
            pose.set(120,400,.3f,1800,yaw,950);
            assertEquals(pose.scale,pose.scaleY,0);
        }
    }
    @Test public void ordinaryDockBaselineFillsSplitAreaAndPreservesOnlyTheDividerGap(){
        for(boolean portrait:new boolean[]{false,true})for(int count:new int[]{2,3})for(float weight:new float[]{.3f,.5f,.6f}){
            StageLayout normal=scene(portrait,false,4);normal.dockInset=Math.round(StageLayout.DOCK_INSET_DP*2.25f);
            StageLayout.Bounds card=normal.target(0,0);boolean horizontal=!portrait;
            StageLayout.Bounds previous=null;
            for(int i=0;i<count;i++){
                StageLayout.Bounds pane=normal.member(card,i,count,weight,0);
                CanvasSize size=CanvasSize.pane(Math.round(pane.width()),Math.round(pane.height()),360);
                StageLayout.Bounds shown=StageLayout.fitCanvas(StageLayout.mapMember(card,card,pane),size.width,size.height);
                assertEquals(pane.left,shown.left,2);assertEquals(pane.right,shown.right,2);
                // Even-sized canvases can leave a few pixels at the long edge of a narrow pane.
                assertEquals(pane.top,shown.top,3);assertEquals(pane.bottom,shown.bottom,3);
                if(previous!=null)assertEquals(9,horizontal?shown.left-previous.right:shown.top-previous.bottom,3);
                previous=shown;
            }
        }
    }

    @Test public void sharedCardTransformKeepsPanesAdjacentAcrossPresentationAndSidebar(){
        for(boolean portrait:new boolean[]{false,true})for(int axis:new int[]{0,1,2}){
            StageLayout reference=scene(portrait,false,4);reference.dockInset=140;
            StageLayout.Bounds original=reference.target(0,0);
            for(StageLayout.Bounds target:new StageLayout.Bounds[]{scene(portrait,true,4).target(0,0),reference.target(1,0),new StageLayout.Bounds(0,0,2400,900)}){
                StageLayout.Bounds a=StageLayout.mapMember(target,original,reference.member(original,0,3,.5f,axis));
                StageLayout.Bounds b=StageLayout.mapMember(target,original,reference.member(original,1,3,.5f,axis));
                float scale=Math.min(target.width()/original.width(),target.height()/original.height());
                boolean horizontal=axis==1||axis==0&&!portrait;
                assertEquals(9*scale,horizontal?b.left-a.right:b.top-a.bottom,.001f);
                assertTrue(a.left>=target.left-.01f&&a.top>=target.top-.01f&&b.right<=target.right+.01f&&b.bottom<=target.bottom+.01f);
            }
        }
    }

    @Test public void workspaceFullscreenSplitMappingFillsEveryOuterEdge(){
        for(boolean portrait:new boolean[]{false,true})for(int axis:new int[]{0,1,2})for(int count:new int[]{2,3}){
            StageLayout reference=scene(portrait,false,4);reference.dockInset=140;
            StageLayout.Bounds original=reference.target(0,0),target=scene(portrait,true,4).target(0,0);
            float scaleX=target.width()/original.width(),scaleY=target.height()/original.height();
            float left=Float.POSITIVE_INFINITY,top=Float.POSITIVE_INFINITY,right=Float.NEGATIVE_INFINITY,bottom=Float.NEGATIVE_INFINITY;
            StageLayout.Bounds previous=null;boolean horizontal=axis==1||axis==0&&!portrait;
            for(int i=0;i<count;i++){
                StageLayout.Bounds mapped=StageLayout.mapMemberFill(target,original,reference.member(original,i,count,.6f,axis));
                left=Math.min(left,mapped.left);top=Math.min(top,mapped.top);right=Math.max(right,mapped.right);bottom=Math.max(bottom,mapped.bottom);
                if(previous!=null)assertEquals(9*(horizontal?scaleX:scaleY),horizontal?mapped.left-previous.right:mapped.top-previous.bottom,.001f);
                previous=mapped;
            }
            assertEquals(target.left,left,.001f);assertEquals(target.top,top,.001f);
            assertEquals(target.right,right,.001f);assertEquals(target.bottom,bottom,.001f);
        }
    }

    @Test public void dividerPointerMatchesMemberEdgeAndClampsBothOrientations(){
        StageLayout.Bounds card=new StageLayout.Bounds(100,200,1500,2100);
        for(boolean horizontal:new boolean[]{false,true})for(int count:new int[]{2,3,5})for(float weight:new float[]{.2f,.5f,.8f}){
            StageLayout.Bounds first=PaneLayout.member(card,0,count,weight,horizontal?1:2,8);
            assertEquals(weight,PaneLayout.weightAt(card,first.right+4,first.bottom+4,count,horizontal,8),.0001f);
            assertEquals(.2f,PaneLayout.weightAt(card,-100,-100,count,horizontal,8),0);
            assertEquals(.8f,PaneLayout.weightAt(card,4000,4000,count,horizontal,8),0);
        }
    }

    @Test public void nativeCanvasFitUsesOneToOnePixelsAndAnIntegerOrigin(){
        StageLayout.Bounds pane=new StageLayout.Bounds(495,20,3180,1839);
        StageLayout.Bounds shown=StageLayout.fitCanvasAtNativeScale(pane,2684,1818);
        assertEquals(496,shown.left,0);assertEquals(21,shown.top,0);
        assertEquals(3180,shown.right,0);assertEquals(1839,shown.bottom,0);
        assertEquals(2684,shown.width(),0);assertEquals(1818,shown.height(),0);
        assertEquals(shown.left%1,0,0);assertEquals(shown.top%1,0,0);
    }
    @Test public void nativeCanvasFitStillLetterboxesDifferentSizes(){
        StageLayout.Bounds pane=new StageLayout.Bounds(100,200,1100,1000);
        StageLayout.Bounds expected=StageLayout.fitCanvas(pane,2684,1818);
        StageLayout.Bounds shown=StageLayout.fitCanvasAtNativeScale(pane,2684,1818);
        assertEquals(expected.left,shown.left,0);assertEquals(expected.top,shown.top,0);
        assertEquals(expected.right,shown.right,0);assertEquals(expected.bottom,shown.bottom,0);
    }

    @Test public void nativeCanvasFitAlignsFractionalSplitWithoutResampling(){
        StageLayout.Bounds pane=new StageLayout.Bounds(495,20,1832.5f,1839);
        StageLayout.Bounds shown=StageLayout.fitCanvasAtNativeScale(pane,1336,1818);
        assertEquals(496,shown.left,0);assertEquals(21,shown.top,0);
        assertEquals(1832,shown.right,0);assertEquals(1839,shown.bottom,0);
        assertEquals(1336,shown.width(),0);assertEquals(1818,shown.height(),0);
    }

    @Test public void phoneActionPairStaysInItsRailWithoutChangingThePrimaryCanvas(){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean right:new boolean[]{false,true})for(boolean full:new boolean[]{false,true})
            for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT,WorkspaceStyle.CARDS_ICONS}){
                WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                        base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,right,mode,1f,"",0,true,false);
                StageLayout phone=new StageLayout(1080,2400,2.625f,full,9,style);
                StageLayout legacy=new StageLayout(1080,2400,2.625f,full,9,style,false);
                assertTrue(phone.sideActionPair);
                assertFalse(phone.usesTopHandle());
                assertFalse(legacy.sideActionPair);
                assertFalse(legacy.usesTopHandle());
                assertTrue(phone.actionPairLeft()>=phone.railLeft()-.5f);
                assertTrue(phone.actionPairLeft()+phone.actionPairWidth()<=phone.railRight()+.5f);
                int space=phone.actionPairInset()+phone.actionPairHeight();
                if(full)assertTrue(phone.railBottom()<2400-space);
                else assertTrue(phone.railTop()>space);
                StageLayout.Bounds before=legacy.target(0,0),after=phone.target(0,0);
                assertEquals(before.left,after.left,.001f);
                assertEquals(before.right,after.right,.001f);
                assertEquals(before.top,after.top,.001f);
                assertEquals(before.bottom,after.bottom,.001f);
                assertFalse(new StageLayout(2400,1080,2.625f,full,9,style).sideActionPair);
                for(WorkspaceStyle other:new WorkspaceStyle[]{style.withRailHidden(true),base}){
                    StageLayout top=new StageLayout(1080,2400,2.625f,full,9,other);
                    assertTrue(top.usesTopHandle());
                    assertFalse(top.sideActionPair);
                }
                assertFalse(new StageLayout(1600,2400,2f,full,9,style).sideActionPair);
            }
    }

    @Test public void phonePortraitSideRailKeepsSmallerInsetsThanTabletSideRail(){
        float density=2.75f;
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean right:new boolean[]{false,true})
            for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT,WorkspaceStyle.CARDS_ICONS}){
                WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                        base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,right,mode,1f,"",0,true,false);
                StageLayout phone=new StageLayout(1080,2400,density,false,5,style);
                assertTrue(phone.phonePortraitSideRail());
                assertEquals(StageLayout.DOCK_INSET_DP+StageLayout.TOP_RAIL_DOCK_GAP_DP,phone.dockInsetDp(),.001f);
                StageLayout.Bounds main=phone.target(0,0),side=phone.target(1,0);
                // Uses full safe vertical height (0dp extra vertical margin) when Dock is hidden.
                assertEquals(0f,main.top,.001f);
                assertEquals(2400f,main.bottom,.001f);
                // The phone already has a 3dp gap in every mode.
                int railGap=Math.round(StageLayout.PHONE_PORTRAIT_RAIL_GAP_DP*density);
                int outerGap=Math.round(StageLayout.PHONE_PORTRAIT_RAIL_OUTER_MARGIN_DP*density);
                assertEquals(phone.railWidth()+railGap,right?1080f-main.right:main.left,.001f);
                assertEquals(outerGap,right?main.left:1080f-main.right,.001f);
                assertTrue(side.left>=0f&&side.right<=1080f);
                assertTrue(right?side.left>=main.right:side.right<=main.left);

                // The outer margin stays at 8dp even with less space between the rail and main card.
                int innerDp=mode==WorkspaceStyle.CARDS_COMPACT?4:8;
                StageLayout tabletLand=new StageLayout(3200,2136,2.5f,false,5,style);
                assertFalse(tabletLand.phonePortraitSideRail());
                StageLayout.Bounds tabMain=tabletLand.target(0,0);
                int tabMargin=Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*2.5f);
                assertEquals(tabMargin,tabMain.top,.001f);
                assertEquals(2136f-tabMargin,tabMain.bottom,.001f);
                assertEquals(tabletLand.railWidth()+Math.round(innerDp*2.5f),right?3200f-tabMain.right:tabMain.left,.001f);
                assertEquals(tabMargin,right?tabMain.left:3200f-tabMain.right,.001f);

                StageLayout tabletPort=new StageLayout(1680,2520,2.625f,false,5,style);
                assertFalse(tabletPort.phonePortraitSideRail());
                StageLayout.Bounds tabPortMain=tabletPort.target(0,0);
                int tabPortMargin=Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*2.625f);
                assertEquals(tabPortMargin,tabPortMain.top,.001f);
                assertEquals(tabletPort.railWidth()+Math.round(innerDp*2.625f),right?1680f-tabPortMain.right:tabPortMain.left,.001f);
            }
    }

    @Test public void narrowCompactRailNeverWidensAndLastAddCardRemainsReachable(){
        for(boolean right:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}){
            WorkspaceStyle style=new WorkspaceStyle(0,0,0,112,190,.19f,right,WorkspaceStyle.CARDS_COMPACT,1f,"",0,true,false);
            for(int width:new int[]{272,320,360,599,600}){
                StageLayout layout=new StageLayout(width,900,1f,full,12,style);
                float oldWidth=Math.min(112f,width*.19f)*.82f;
                boolean phone=width<600;
                assertEquals(phone,layout.phonePortraitSideRail());
                assertTrue(layout.railWidth()<=oldWidth);
                if(width<=320)assertEquals(oldWidth,layout.railWidth(),.001f);
                if(width==360)assertEquals(52,layout.railWidth(),.001f);
                if(!phone)assertEquals(84,layout.railWidth(),.001f);
                layout.dockInset=layout.reservesDockCanvas(true,false)?layout.dockInsetDp():0;
                StageLayout.Bounds primary=layout.canvasTarget(0,0);
                assertEquals(full?900:830,primary.bottom,.001f);
                float edge=right?width-primary.right:primary.left;
                float expected=layout.railWidth()+(phone?3:4);
                assertEquals(full?Math.round(expected):expected,edge,.001f);
                float offset=layout.clampOffset(Float.MAX_VALUE);
                StageLayout.Bounds add=layout.target(12,offset);
                assertTrue(add.left>=0&&add.right<=width);
                assertTrue(right?add.left>=primary.right:add.right<=primary.left);
                assertTrue(add.left>=layout.railLeft()-.001f&&add.right<=layout.railRight()+.001f);
                assertTrue(add.top>=layout.railTop()&&add.bottom<=layout.railBottom());
                assertEquals(6,add.top-layout.target(11,offset).bottom,.001f);
            }
        }
    }

    @Test public void hiddenRailRetainsPhonePortraitAutoHideRule(){
        WorkspaceStyle hidden=WorkspaceStyle.DEFAULT.withRailHidden(true);
        for(int width:new int[]{599,600}){
            StageLayout layout=new StageLayout(width,900,1f,false,5,hidden);
            assertFalse(layout.phonePortraitSideRail());
            assertEquals(width>=600,layout.reservesDockCanvas(true,true));
            assertEquals(8f,layout.target(0,0).top,0);
        }
    }

    private StageLayout scene(boolean portrait,boolean full,int count) {
        int w=portrait?1440:2304,h=portrait?2304:1440;
        int left=full?StageLayout.fullPrimaryLeft(w,h,2.25f,WorkspaceStyle.DEFAULT):0;
        CanvasSize canvas=CanvasSize.workspace(w,h,360,left);
        return new StageLayout(w,full?h:h-120,2.25f,full,count,WorkspaceStyle.DEFAULT);
    }

    @Test public void fullscreenReachesTopBottomRightAndPreservesRail() {
        for(boolean portrait:new boolean[]{false,true}) {
            StageLayout layout=scene(portrait,true,9);StageLayout.Bounds main=layout.target(0,0);
            assertEquals(layout.railWidth()+18,main.left,0);assertEquals(0,main.top,0);
            assertEquals(portrait?1440:2304,main.right,0);assertEquals(portrait?2304:1440,main.bottom,0);
        }
    }

    @Test public void onlyFullscreenRemovesTheOuterMarginOnEitherRailSide(){
        float density=2.625f;
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(int[] screen:new int[][]{{3200,2136},{2136,3200},{1080,2400}})
            for(boolean right:new boolean[]{false,true})for(boolean full:new boolean[]{false,true})
                for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT,WorkspaceStyle.CARDS_ICONS}){
                    WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                            base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,right,mode,1f,"",0,true,false);
                    StageLayout layout=new StageLayout(screen[0],screen[1],density,full,5,style);
                    float railMargin=Math.round(StageLayout.primaryRailMarginDp(screen[0],screen[1],density,style)*density);
                    float outerMargin=Math.round(StageLayout.primaryOuterMarginDp(screen[0],screen[1],density,style)*density);
                    StageLayout.Bounds main=layout.target(0,0),canvas=layout.canvasTarget(0,0),side=layout.target(1,0);
                    float railEdge=full
                            ?Math.round(layout.railWidth()+StageLayout.primaryRailMarginDp(screen[0],screen[1],density,style)*density)
                            :layout.railWidth()+railMargin;
                    for(StageLayout.Bounds bounds:new StageLayout.Bounds[]{main,canvas}){
                        assertEquals(full?0:outerMargin,right?bounds.left:screen[0]-bounds.right,.001f);
                        assertEquals(railEdge,right?screen[0]-bounds.right:bounds.left,.001f);
                    }
                    assertTrue(side.width()>0&&side.height()>0);
                    assertTrue(side.left>=0f&&side.right<=screen[0]);
                    assertTrue(right?side.left>=main.right:side.right<=main.left);
                }
    }

    @Test public void lastAddCardIsReachableWithZeroOneOrManyAppsInEitherMode() {
        for(boolean portrait:new boolean[]{false,true})for(boolean full:new boolean[]{false,true})for(int count:new int[]{0,1,9,24}) {
            StageLayout layout=scene(portrait,full,count);
            StageLayout.Bounds add=layout.target(Math.max(1,count),RailLayout.maxOffset(layout.railEntries(),layout.railItem(),layout.railViewport()));
            assertTrue(add.top>=layout.railTop()-1);assertTrue(add.bottom<=layout.railBottom()+1);assertTrue(add.right>add.left);
            assertEquals(Math.max(1,count),layout.railEntries());
        }
    }

    @Test public void scrollChangesOnlySidePositionsNotPrimaryBounds() {
        StageLayout layout=scene(false,false,9);StageLayout.Bounds before=layout.target(0,0),after=layout.target(0,500);
        assertEquals(before.left,after.left,0);assertEquals(before.top,after.top,0);
        assertEquals(500,layout.target(1,0).top-layout.target(1,500).top,.001);
        assertEquals(-20,layout.clampOffset(-20),.001f);
    }

    @Test public void styleChangesPlacementAndCanvasUsingTheSameRailPolicy() {
        WorkspaceStyle style=new WorkspaceStyle(0,0,0,90,150,.19f);
        int left=StageLayout.fullPrimaryLeft(2304,1440,2.25f,style);
        StageLayout layout=new StageLayout(2304,1440,2.25f,true,6,style);
        assertEquals(StageLayout.railWidthFor(2304,1440,2.25f,style)+18,left,0);assertEquals(left,layout.target(0,0).left,0);
        CanvasSize canvas=CanvasSize.workspace(2304,1440,360,left);
        assertEquals(1440,canvas.height*((2304d-left)/canvas.width),3);
    }

    @Test public void normalMainUsesFullHeightWithoutReservingTheRailControlsRow(){
        for(boolean portrait:new boolean[]{false,true}){
            StageLayout layout=scene(portrait,false,5);StageLayout.Bounds main=layout.target(0,0);
            assertEquals(18,main.top,0);
            assertEquals((portrait?2304:1440)-120-18,main.bottom,0);
            assertEquals(layout.railWidth()+18,main.left,0);
            assertEquals((portrait?1440:2304)-18,main.right,0);
            assertTrue(main.top<layout.railTop());
        }
    }

    @Test public void fourPreviewsFitAndFifthAddCardRemainsReachable(){
        for(boolean portrait:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}){
            StageLayout layout=scene(portrait,full,5);float bottom=layout.railTop();
            for(int slot=1;slot<=4;slot++){
                StageLayout.Bounds card=layout.target(slot,0);
                assertTrue(card.top>=bottom);assertTrue(card.bottom<=layout.railBottom());
                assertTrue(card.width()>60);assertTrue(card.height()>60);bottom=card.bottom;
            }
            StageLayout.Bounds add=layout.target(5,RailLayout.maxOffset(layout.railEntries(),layout.railItem(),layout.railViewport()));
            assertTrue(add.top>=layout.railTop());assertTrue(add.bottom<=layout.railBottom());
        }
    }

    @Test public void rightRailMirrorsGeometryWithoutCoveringMain(){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        WorkspaceStyle right=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,true,false,1f,"",0,true);
        StageLayout left=new StageLayout(3040,1764,2.75f,false,5,base),mirrored=new StageLayout(3040,1764,2.75f,false,5,right);
        for(int slot=0;slot<=5;slot++){
            StageLayout.Bounds a=left.target(slot,0),b=mirrored.target(slot,0);
            assertEquals(3040-a.right,b.left,.001f);assertEquals(a.top,b.top,.001f);
        }
        assertTrue(mirrored.target(1,0).left>=mirrored.target(0,0).right-.001f);
    }

    @Test public void everyModeKeepsRailAndSideCardsDespiteAspectScaleAndSplitPreferences(){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean portrait:new boolean[]{false,true})for(boolean right:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}){
            WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,true,.8f,"",1,true);
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout layout=new StageLayout(width,height,2.25f,full,9,style);
            StageLayout.Bounds main=layout.target(0,0),side=layout.target(1,0);
            assertTrue(main.left>=0&&main.left<width);assertTrue(main.right>main.left&&main.right<=width);
            assertTrue(side.width()>0);assertTrue(side.height()>0);
            if(right)assertTrue(side.left>=main.right-.01f);else assertTrue(side.right<=main.left+.01f);
        }
    }

    @Test public void workspaceFullscreenIgnoresPrimaryScaleAndAspectRatio(){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,false,false,.8f,"",1,true);
        for(boolean portrait:new boolean[]{false,true}){
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout layout=new StageLayout(width,height,2.25f,true,6,style);
            StageLayout.Bounds main=layout.target(0,0);
            assertEquals(StageLayout.fullPrimaryLeft(width,height,2.25f,style),main.left,0);
            assertEquals(0,main.top,0);assertEquals(width,main.right,0);assertEquals(height,main.bottom,0);
        }
    }

    @Test public void existingCanvasFitIsPreservedForNormalAndWorkspaceModes(){
        for(boolean portrait:new boolean[]{false,true})for(int members:new int[]{1,2,3}){
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout normal=new StageLayout(width,height-120,2.25f,false,6,WorkspaceStyle.DEFAULT);
            StageLayout immersive=new StageLayout(width,height,2.25f,true,6,WorkspaceStyle.DEFAULT);
            for(int member=0;member<members;member++){
                StageLayout.Bounds normalPane=normal.member(normal.target(0,0),member,members,.6f,0);
                StageLayout.Bounds workspacePane=immersive.member(immersive.target(0,0),member,members,.6f,0);
                CanvasSize canvas=CanvasSize.pane(Math.round(normalPane.width()),Math.round(normalPane.height()),360);
                StageLayout.Bounds before=StageLayout.fitCanvas(normalPane,canvas.width,canvas.height);
                for(StageLayout.Bounds target:new StageLayout.Bounds[]{normalPane,workspacePane}){
                    StageLayout.Bounds shown=StageLayout.fitCanvas(target,canvas.width,canvas.height);
                    assertEquals(canvas.width/(float)canvas.height,shown.width()/shown.height(),.001f);
                    assertTrue(shown.left>=target.left-.01f);assertTrue(shown.top>=target.top-.01f);
                    assertTrue(shown.right<=target.right+.01f);assertTrue(shown.bottom<=target.bottom+.01f);
                    assertTrue(Math.abs(shown.width()-target.width())<.01f||Math.abs(shown.height()-target.height())<.01f);
                }
                StageLayout.Bounds after=StageLayout.fitCanvas(normalPane,canvas.width,canvas.height);
                assertEquals(before.left,after.left,0);assertEquals(before.top,after.top,0);
                assertEquals(before.right,after.right,0);assertEquals(before.bottom,after.bottom,0);
            }
        }
    }

    @Test public void displayScaleDoesNotChangeApplicationCanvasOrDensity(){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean portrait:new boolean[]{false,true})for(boolean right:new boolean[]{false,true})for(float scale:new float[]{.6f,.8f,1f}){
            WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,false,scale,"",0,true);
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout layout=new StageLayout(width,height,2.25f,false,4,style);layout.dockInset=140;
            WorkspaceStyle fullStyle=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,false,1f,"",0,true);
            StageLayout unscaled=new StageLayout(width,height,2.25f,false,4,fullStyle);unscaled.dockInset=140;
            StageLayout.Bounds canvas=layout.canvasTarget(0,0),expected=unscaled.canvasTarget(0,0),shown=layout.target(0,0);
            assertEquals(expected.left,canvas.left,0);assertEquals(expected.top,canvas.top,0);
            assertEquals(expected.right,canvas.right,0);assertEquals(expected.bottom,canvas.bottom,0);
            assertEquals(canvas.width()*scale,shown.width(),.001f);assertEquals(canvas.height()*scale,shown.height(),.001f);
            CanvasSize before=CanvasSize.paneWithin(Math.round(expected.width()),Math.round(expected.height()),360,Math.round(expected.width()),Math.round(expected.height()));
            CanvasSize after=CanvasSize.paneWithin(Math.round(canvas.width()),Math.round(canvas.height()),360,Math.round(canvas.width()),Math.round(canvas.height()));
            assertEquals(before.width,after.width);assertEquals(before.height,after.height);assertEquals(before.density,after.density);
        }
    }

    @Test public void onlyCompactHalvesCardSpacingAndUsesThreeQuartersOfTheBaseRail(){
        for(boolean portrait:new boolean[]{false,true})for(boolean full:new boolean[]{false,true})for(int count:new int[]{2,5,9}){
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout normal=new StageLayout(width,height,2.25f,full,count,cardMode(WorkspaceStyle.CARDS_DEFAULT));
            StageLayout compact=new StageLayout(width,height,2.25f,full,count,cardMode(WorkspaceStyle.CARDS_COMPACT));
            StageLayout icons=new StageLayout(width,height,2.25f,full,count,cardMode(WorkspaceStyle.CARDS_ICONS));
            for(StageLayout layout:new StageLayout[]{normal,compact,icons})for(float offset:new float[]{0,layout.clampOffset(Float.MAX_VALUE)}){
                for(int slot=1;slot<count;slot++){
                    StageLayout.Bounds current=layout.target(slot,offset),next=layout.target(slot+1,offset);
                    assertEquals(layout==compact?14:27,next.top-current.bottom,.001f);
                    assertEquals(layout.railGap(),layout.railItem()-current.height(),.001f);
                }
            }
            assertTrue(compact.target(1,0).height()<normal.target(1,0).height());
            assertEquals(normal.railWidth()*.75f,compact.railWidth(),.001f);
            assertTrue(compact.target(0,0).width()>normal.target(0,0).width());
            assertEquals(Math.min(normal.railWidth(),(56+(portrait?8:12))*2.25f),icons.railWidth(),.001f);
            assertTrue(icons.target(0,0).width()>compact.target(0,0).width());
            assertEquals(icons.target(1,0).width(),icons.target(1,0).height(),.001f);
            assertEquals(icons.target(1,0).height(),icons.railBadgeSize(),.001f);
        }
    }

    @Test public void phonePortraitUsesTopRailByDefaultWhileLandscapeAndTabletsKeepSideRail(){
        assertTrue(StageLayout.usesTopRail(1080,2400,2.625f,WorkspaceStyle.DEFAULT));
        assertTrue(StageLayout.usesTopRail(1280,2772,3.25f,WorkspaceStyle.DEFAULT));
        assertFalse(StageLayout.usesTopRail(2400,1080,2.625f,WorkspaceStyle.DEFAULT));
        assertFalse(StageLayout.usesTopRail(1440,2304,2.25f,WorkspaceStyle.DEFAULT));
        assertFalse(StageLayout.usesTopRail(2136,3200,2.75f,WorkspaceStyle.DEFAULT));
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        WorkspaceStyle optOut=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,false,WorkspaceStyle.CARDS_DEFAULT,1f,"",0,true,false);
        assertFalse(StageLayout.usesTopRail(1080,2400,2.625f,optOut));
    }

    @Test public void tabletAndLandscapeSupportExplicitTopRailPreference(){
        WorkspaceStyle tabletTop=WorkspaceStyle.DEFAULT.withRailPosition(false,true,false,true);
        assertTrue(StageLayout.usesTopRail(3200,2000,2.5f,tabletTop));
        assertTrue(StageLayout.usesTopRail(2000,3200,2.5f,tabletTop));
        assertTrue(StageLayout.usesTopRail(2400,1080,2.625f,tabletTop));
        assertFalse(StageLayout.usesTopRail(3200,2000,2.5f,tabletTop.withRailHidden(true)));

        // Phone portrait respects topRailInPhonePortrait independently of landscape/tablet topRail.
        WorkspaceStyle phoneSideLandscapeTop=WorkspaceStyle.DEFAULT.withRailPosition(false,false,false,true);
        assertFalse(StageLayout.usesTopRail(1080,2400,2.625f,phoneSideLandscapeTop));
        assertTrue(StageLayout.usesTopRail(2400,1080,2.625f,phoneSideLandscapeTop));
        assertTrue(StageLayout.usesTopRail(3200,2000,2.5f,phoneSideLandscapeTop));

        StageLayout landscape=new StageLayout(3200,2000,2.5f,false,5,tabletTop);
        assertTrue(landscape.topRail());
        StageLayout.Bounds main=landscape.target(0,0);
        assertEquals(Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*2.5f),main.left,.001f);
        assertEquals(3200-Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*2.5f),main.right,.001f);
        assertTrue(main.top>landscape.railBottom());
        assertTrue(landscape.target(2,0).left>landscape.target(1,0).right);
    }

    @Test public void phoneTopRailFillsWidthAndSupportsAllThreeCardModesAndFullscreen(){
        float density=2.625f,margin=Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*density);
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean full:new boolean[]{false,true})for(boolean right:new boolean[]{false,true}){
            StageLayout normal=new StageLayout(1080,2400,density,full,6,new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,WorkspaceStyle.CARDS_DEFAULT,1f,"",0,true,true));
            StageLayout compact=new StageLayout(1080,2400,density,full,6,new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,WorkspaceStyle.CARDS_COMPACT,1f,"",0,true,true));
            StageLayout icons=new StageLayout(1080,2400,density,full,6,new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,right,WorkspaceStyle.CARDS_ICONS,1f,"",0,true,true));
            for(StageLayout layout:new StageLayout[]{normal,compact,icons}){
                assertTrue(layout.topRail());
                assertEquals(StageLayout.DOCK_INSET_DP+StageLayout.TOP_RAIL_DOCK_GAP_DP,layout.dockInsetDp(),.001f);
                StageLayout.Bounds main=layout.target(0,0);
                assertEquals(full?0:margin,main.left,.001f);
                assertEquals(full?1080:1080-margin,main.right,.001f);
                assertEquals(layout.railBottom()+Math.round((layout==compact?6:10)*density),main.top,.001f);
                assertEquals(2400,main.bottom,.001f);
                for(float offset:new float[]{0,layout.clampOffset(Float.MAX_VALUE)}){
                    for(int slot=1;slot<6;slot++){
                        StageLayout.Bounds current=layout.target(slot,offset),next=layout.target(slot+1,offset);
                        assertEquals(layout.railTop(),current.top,.001f);
                        assertEquals(layout.railBottom(),current.bottom,.001f);
                        assertEquals(layout.railGap(),next.left-current.right,.001f);
                    }
                }
                StageLayout.Bounds add=layout.target(6,layout.clampOffset(Float.MAX_VALUE));
                assertTrue(add.left>=layout.railLeft()-1);
                assertTrue(add.right<=layout.railRight()+1);
            }
            assertEquals(Math.round(normal.railHeight()*.75f),compact.railHeight(),0);
            assertEquals(Math.round(6*density),compact.railGap(),0);
            assertTrue(icons.railHeight()<compact.railHeight());
            assertEquals(icons.target(1,0).width(),icons.target(1,0).height(),.001f);
            assertEquals(icons.target(1,0).height(),icons.railBadgeSize(),.001f);
            assertTrue(compact.target(0,0).height()>normal.target(0,0).height());
            assertTrue(icons.target(0,0).height()>compact.target(0,0).height());
        }
    }

    @Test public void fullscreenKeepsRailCardSizeAndVisibleGapSoTrailingCardsMoveUp(){
        float density=2.25f;
        for(boolean portrait:new boolean[]{false,true})
            for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT}){
                WorkspaceStyle style=cardMode(mode);
                int width=portrait?1440:2304,fullHeight=portrait?2304:1440,normalHeight=fullHeight-120;
                StageLayout normal=new StageLayout(width,normalHeight,density,false,7,style);
                normal.dockInset=Math.round(StageLayout.DOCK_INSET_DP*density);
                StageLayout.Bounds normalPrimary=normal.canvasTarget(0,0);
                normal.railAspectRatio=normalPrimary.width()/normalPrimary.height();
                normal.railReferenceHeight=normal.railHeight();

                StageLayout full=new StageLayout(width,fullHeight,density,true,7,style);
                full.railAspectRatio=normalPrimary.width()/normalPrimary.height();
                full.railReferenceHeight=normal.railHeight();

                StageLayout.Bounds fullPrimary=full.canvasTarget(0,0);
                CanvasSize normalCanvas=CanvasSize.pane(Math.round(normalPrimary.width()),Math.round(normalPrimary.height()),360);
                CanvasSize fullCanvas=CanvasSize.pane(Math.round(fullPrimary.width()),Math.round(fullPrimary.height()),360);

                StageLayout.Bounds normalSlot1=normal.target(1,0),fullSlot1=full.target(1,0),fullSlot2=full.target(2,0);
                assertEquals(normalSlot1.width(),fullSlot1.width(),.001f);
                assertEquals(normalSlot1.height(),fullSlot1.height(),.001f);
                assertEquals(normal.railItem(),full.railItem(),.001f);
                assertTrue(full.railHeight()>normal.railHeight());
                assertTrue(fullSlot1.top<normalSlot1.top);
                assertTrue(full.target(5,0).top<normal.target(5,0).top);

                StageLayout.Bounds shownNormal1=StageLayout.fitCanvas(fullSlot1,normalCanvas.width,normalCanvas.height);
                StageLayout.Bounds shownNormal2=StageLayout.fitCanvas(fullSlot2,normalCanvas.width,normalCanvas.height);
                assertEquals(full.railGap(),shownNormal2.top-shownNormal1.bottom,1f);

                StageLayout.Bounds shownFromFull=StageLayout.fitCanvas(fullSlot1,fullCanvas.width,fullCanvas.height);
                assertEquals(fullSlot1.top,shownFromFull.top,.01f);
                assertEquals(fullSlot1.bottom,shownFromFull.bottom,.01f);
                assertEquals(full.railGap(),shownNormal2.top-shownFromFull.bottom,1f);
            }
    }

    @Test public void fullscreenFallbackRatioPreservesNormalRailGapWithoutExternalReference(){
        float density=2.25f;
        for(boolean portrait:new boolean[]{false,true}){
            int width=portrait?1440:2304,height=portrait?2304:1440;
            StageLayout normal=new StageLayout(width,height,density,false,6,WorkspaceStyle.DEFAULT);
            normal.dockInset=Math.round(StageLayout.DOCK_INSET_DP*density);
            StageLayout full=new StageLayout(width,height,density,true,6,WorkspaceStyle.DEFAULT);
            StageLayout.Bounds normalCard=normal.target(1,0),fullCard=full.target(1,0);
            assertEquals(normalCard.width(),fullCard.width(),.001f);
            assertEquals(normalCard.height(),fullCard.height(),.001f);
        }
    }

    @Test public void phoneLandscapeUsesFullSafeVerticalHeightAndKeepsDockGapWhenShown(){
        float density=3.25f;
        int width=2657,height=1125;
        int hMargin=Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*density);
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(boolean right:new boolean[]{false,true})for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT,WorkspaceStyle.CARDS_ICONS}){
            WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                    base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,right,mode,1f,"",0,true,true);
            StageLayout normal=new StageLayout(width,height,density,false,5,style);
            assertTrue(normal.phoneLandscape());
            assertFalse(normal.topRail());
            assertEquals(StageLayout.DOCK_INSET_DP+StageLayout.TOP_RAIL_DOCK_GAP_DP,normal.dockInsetDp(),.001f);
            assertEquals(Math.round(48*density),normal.railTop(),.001f);
            assertEquals(height,normal.railBottom(),.001f);

            StageLayout.Bounds hiddenDockMain=normal.target(0,0);
            assertEquals(0,hiddenDockMain.top,.001f);
            assertEquals(height,hiddenDockMain.bottom,.001f);
            assertEquals(hMargin,right?hiddenDockMain.left:width-hiddenDockMain.right,.001f);
            assertEquals(normal.railWidth()+Math.round((mode==WorkspaceStyle.CARDS_COMPACT?4:8)*density),
                    right?width-hiddenDockMain.right:hiddenDockMain.left,.001f);

            normal.dockInset=Math.round(normal.dockInsetDp()*density);
            StageLayout.Bounds shownDockMain=normal.target(0,0);
            assertEquals(0,shownDockMain.top,.001f);
            assertEquals(height-normal.dockInset,shownDockMain.bottom,.001f);
            assertEquals(Math.round(StageLayout.TOP_RAIL_DOCK_GAP_DP*density),
                    (height-Math.round(StageLayout.DOCK_INSET_DP*density))-shownDockMain.bottom,1f);

            StageLayout.Bounds add=normal.target(5,RailLayout.maxOffset(normal.railEntries(),normal.railItem(),normal.railViewport()));
            assertTrue(add.top>=normal.railTop()-1);
            assertTrue(add.bottom<=normal.railBottom()+1);

            StageLayout full=new StageLayout(width,height,density,true,5,style);
            StageLayout.Bounds fullMain=full.target(0,0);
            assertEquals(0,fullMain.top,.001f);
            assertEquals(height,fullMain.bottom,.001f);
            assertEquals(Math.round(8*density),full.railTop(),.001f);
            assertEquals(height-Math.round(56*density),full.railBottom(),.001f);
        }
    }

    @Test public void reservesDockCanvasExpandsPhoneLandscapeAndHiddenDockWithoutBreakingTabletAutoHide(){
        StageLayout phonePortrait=new StageLayout(1080,2400,2.625f,false,5,WorkspaceStyle.DEFAULT);
        assertTrue(phonePortrait.topRail());
        assertFalse(phonePortrait.phoneLandscape());
        assertTrue(phonePortrait.reservesDockCanvas(true,false));
        assertFalse(phonePortrait.reservesDockCanvas(true,true));
        assertFalse(phonePortrait.reservesDockCanvas(false,false));

        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        WorkspaceStyle phoneSideStyle=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,false,WorkspaceStyle.CARDS_DEFAULT,1f,"",0,true,false);
        StageLayout phonePortraitSide=new StageLayout(1080,2400,2.625f,false,5,phoneSideStyle);
        assertFalse(phonePortraitSide.topRail());
        assertTrue(phonePortraitSide.phonePortraitSideRail());
        assertTrue(phonePortraitSide.reservesDockCanvas(true,false));
        assertFalse(phonePortraitSide.reservesDockCanvas(true,true));
        assertFalse(phonePortraitSide.reservesDockCanvas(false,false));

        StageLayout phoneLandscape=new StageLayout(2400,1080,2.625f,false,5,WorkspaceStyle.DEFAULT);
        assertFalse(phoneLandscape.topRail());
        assertTrue(phoneLandscape.phoneLandscape());
        assertTrue(phoneLandscape.reservesDockCanvas(true,false));
        assertFalse(phoneLandscape.reservesDockCanvas(true,true));
        assertFalse(phoneLandscape.reservesDockCanvas(false,false));

        StageLayout phoneLandscapeFull=new StageLayout(2400,1080,2.625f,true,5,WorkspaceStyle.DEFAULT);
        assertFalse(phoneLandscapeFull.reservesDockCanvas(true,false));

        StageLayout tabletLandscape=scene(false,false,5);
        assertFalse(tabletLandscape.topRail());
        assertFalse(tabletLandscape.phoneLandscape());
        assertEquals(StageLayout.DOCK_INSET_DP,tabletLandscape.dockInsetDp(),.001f);
        assertTrue(tabletLandscape.reservesDockCanvas(true,false));
        assertTrue(tabletLandscape.reservesDockCanvas(true,true));
        assertFalse(tabletLandscape.reservesDockCanvas(false,false));
    }

    @Test public void phoneLandscapeCapsInflatedStatusBarInsetWithoutCoveringTopCutout(){
        float density=3.25f;
        int cap=Math.round(StageLayout.PHONE_LANDSCAPE_MAX_STATUS_BAR_DP*density);
        // HyperOS-like landscape: cutout rotated to left (cutoutTop=0), statusBars inflated to 152px (~46.8dp).
        assertEquals(cap,StageLayout.sceneTopInset(2772,1280,density,152,0));
        // Standard Android landscape status bar (24dp = 78px) stays untouched.
        assertEquals(78,StageLayout.sceneTopInset(2772,1280,density,78,0));
        // A real top cutout taller than the cap is never encroached.
        assertEquals(140,StageLayout.sceneTopInset(2772,1280,density,152,140));
        // Phone portrait and tablets keep their reported top inset untouched.
        assertEquals(152,StageLayout.sceneTopInset(1280,2772,density,152,152));
        assertEquals(152,StageLayout.sceneTopInset(1280,2772,density,152,0));
        assertEquals(108,StageLayout.sceneTopInset(2304,1440,2.25f,108,0));
    }

    @Test public void hiddenRailExpandsPrimaryToFullWidthInNormalAndFullscreen(){
        float density=2.625f;
        int margin=Math.round(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP*density);
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(int[] screen:new int[][]{{3392,2400},{2400,3392},{1080,2400},{2400,1080}})
            for(boolean right:new boolean[]{false,true})
                for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT,WorkspaceStyle.CARDS_ICONS})
                    for(boolean full:new boolean[]{false,true}){
                        WorkspaceStyle hidden=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                                base.portraitRailDp,base.landscapeRailDp,base.maxRailFraction,right,mode,1f,"",0,true,true,true);
                        StageLayout layout=new StageLayout(screen[0],screen[1],density,full,5,hidden);
                        assertTrue(layout.railHidden());
                        assertFalse(layout.topRail());
                        assertEquals(0f,layout.railWidth(),0f);
                        assertEquals(0,StageLayout.fullPrimaryLeft(screen[0],screen[1],density,hidden));
                        StageLayout.Bounds main=layout.target(0,0);
                        assertEquals(full?0f:margin,main.left,.001f);
                        assertEquals(full?screen[0]:screen[0]-margin,main.right,.001f);
                        if(full){
                            assertEquals(0f,main.top,.001f);
                            assertEquals(screen[1],main.bottom,.001f);
                        }
                        StageLayout.Bounds side=layout.target(1,0);
                        assertTrue(side.width()>0&&side.height()>0);
                        assertTrue(right?side.left>=screen[0]-.01f:side.right<=.01f);
                    }
        StageLayout hiddenPhonePortrait=new StageLayout(1080,2400,2.625f,false,5,base.withRailHidden(true));
        assertFalse(hiddenPhonePortrait.reservesDockCanvas(true,true));
        assertTrue(hiddenPhonePortrait.reservesDockCanvas(true,false));
        StageLayout hiddenTablet=new StageLayout(3392,2400,2.625f,false,5,base.withRailHidden(true));
        assertTrue(hiddenTablet.reservesDockCanvas(true,true));
        assertFalse(hiddenTablet.reservesDockCanvas(false,false));
    }

    @Test public void phoneLandscapeCapsRailCardAspectRatioAndClampsChrome(){
        float density=2.75f;
        // OPPO Find N3 outer screen (2484x1116) after landscape cutout & status bar inset (~2352x1020).
        int width=2352,height=1020;
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        for(int railDp:new int[]{70,85,120,190})
            for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT}){
                WorkspaceStyle style=new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,
                        Math.max(70,Math.round(railDp*.59f)),railDp,railDp==190?base.maxRailFraction:.35f,
                        false,mode,1f,"",0,true,true);
                StageLayout normal=new StageLayout(width,height,density,false,3,style);
                normal.dockInset=Math.round(normal.dockInsetDp()*density);
                StageLayout.Bounds primary=normal.canvasTarget(0,0);
                float primaryRatio=primary.width()/primary.height();
                assertTrue("Expected ultra-wide phone landscape primary ratio > 2.0",primaryRatio>2f);
                normal.railAspectRatio=primaryRatio;
                normal.railReferenceHeight=normal.railHeight();

                StageLayout.Bounds side=normal.target(1,0);
                StageLayout.Bounds add=normal.target(3,0);
                assertEquals(StageLayout.PHONE_LANDSCAPE_RAIL_MAX_ASPECT_RATIO,side.width()/side.height(),.01f);
                assertTrue("Narrow rail card height must not collapse below 28dp",side.height()>=28f*density);
                assertEquals(normal.railGap(),normal.target(2,0).top-side.bottom,.01f);

                int badgeSize=StageLayout.railPreviewBadgeSize(normal.railBadgeSize(),density,false);
                assertTrue("Preview badge must fit inside rail card height",badgeSize<side.height());
                assertTrue(badgeSize<=Math.round(30f*density));

                int addW=Math.round(add.width()),addH=Math.round(add.height());
                int addBadge=StageLayout.addCardBadgeSizePx(addW,addH,density);
                float addCorner=StageLayout.addCardCornerRadiusPx(addW,addH,density);
                assertTrue("Add badge circle must fit cleanly inside addCard",addBadge<addH);
                assertTrue("Add card corner must not collapse into a capsule",addCorner<=addH*.3f);

                assertTrue(StageLayout.needsCoverCrop(side.width(),side.height(),Math.round(primary.width()),Math.round(primary.height())));
                StageLayout.CoverCrop landCrop=StageLayout.coverCrop(side.width(),side.height(),Math.round(primary.width()),Math.round(primary.height()));
                assertFalse(landCrop.isIdentity());
                assertTrue(landCrop.scaleX>=1f&&landCrop.scaleX<=StageLayout.MAX_HORIZONTAL_COVER_CROP+.001f);

                StageLayout.CoverCrop portCrop=StageLayout.coverCrop(side.width(),side.height(),1080,2200);
                assertFalse(portCrop.isIdentity());
                assertEquals(1f,portCrop.scaleX,.001f);
                assertEquals(0f,portCrop.translateY,.001f);

                // Fullscreen preserves the capped aspect ratio, visible gap, and fits within the fullscreen rail.
                StageLayout full=new StageLayout(width,height,density,true,3,style);
                full.railAspectRatio=primaryRatio;
                full.railReferenceHeight=normal.railHeight();
                StageLayout.Bounds fullSide=full.target(1,0);
                assertEquals(StageLayout.PHONE_LANDSCAPE_RAIL_MAX_ASPECT_RATIO,fullSide.width()/fullSide.height(),.01f);
                assertTrue(fullSide.height()<=side.height()+.01f);
                assertTrue(fullSide.height()>=28f*density);
                if(railDp<=120){
                    assertEquals(side.width(),fullSide.width(),.01f);
                    assertEquals(side.height(),fullSide.height(),.01f);
                }
                assertEquals(full.railGap(),full.target(2,0).top-fullSide.bottom,.01f);
                StageLayout.Bounds fullAdd=full.target(3,full.clampOffset(Float.MAX_VALUE));
                assertTrue(fullAdd.top>=full.railTop()-1&&fullAdd.bottom<=full.railBottom()+1);
            }
    }

    @Test public void tabletRailPreservesNativePrimaryRatioAndDefaultChromeSizes(){
        float density=2.25f;
        for(int[] screen:new int[][]{{2304,1320},{1440,2184},{3200,2016}})
            for(int mode:new int[]{WorkspaceStyle.CARDS_DEFAULT,WorkspaceStyle.CARDS_COMPACT}){
                StageLayout layout=new StageLayout(screen[0],screen[1],density,false,5,cardMode(mode));
                layout.dockInset=Math.round(StageLayout.DOCK_INSET_DP*density);
                StageLayout.Bounds primary=layout.canvasTarget(0,0);
                float primaryRatio=primary.width()/primary.height();
                layout.railAspectRatio=primaryRatio;
                layout.railReferenceHeight=layout.railHeight();

                StageLayout.Bounds side=layout.target(1,0);
                assertEquals(primaryRatio,side.width()/side.height(),.001f);
                assertEquals(Math.round(30f*density),StageLayout.railPreviewBadgeSize(layout.railBadgeSize(),density,false));
                assertEquals(Math.round(38f*density),StageLayout.addCardBadgeSizePx(Math.round(side.width()),Math.round(side.height()),density));
                assertEquals(Math.round(18f*density),StageLayout.addCardCornerRadiusPx(Math.round(side.width()),Math.round(side.height()),density),.01f);
            }
    }

    @Test public void workspaceFullscreenSplitUsingFullscreenReferenceFitsAtNativeOneToOneScale(){
        int checkedOneToOne=0;
        for(boolean portrait:new boolean[]{false,true})
            for(int axis:new int[]{0,1,2})
                for(int count:new int[]{2,3}){
                    StageLayout fullscreen=scene(portrait,true,4);
                    StageLayout.Bounds reference=fullscreen.canvasTarget(0,0);
                    StageLayout.Bounds target=fullscreen.target(0,0);
                    boolean horizontal=axis==1||(axis==0&&!portrait);
                    int expectedGap=Math.round(4f*2.25f);
                    StageLayout.Bounds previous=null;
                    for(int i=0;i<count;i++){
                        StageLayout.Bounds member=fullscreen.member(reference,i,count,.5f,axis);
                        StageLayout.Bounds mapped=StageLayout.mapMemberFill(target,reference,member);
                        CanvasSize canvas=CanvasSize.nativePaneWithin(
                                (int)Math.floor(member.width()),(int)Math.floor(member.height()),
                                360,(int)Math.floor(reference.width()),(int)Math.floor(reference.height()));
                        if(member.width()>=320f&&member.height()>=320f){
                            assertTrue("Fullscreen split member must preserve 1:1 native scale ("
                                    +mapped.width()+"x"+mapped.height()+" vs "+canvas.width+"x"+canvas.height+")",
                                    StageLayout.fitsAtNativeScale(mapped,canvas.width,canvas.height));
                            StageLayout.Bounds shown=StageLayout.fitCanvasAtNativeScale(mapped,canvas.width,canvas.height);
                            assertEquals(canvas.width,shown.width(),0f);
                            assertEquals(canvas.height,shown.height(),0f);
                            assertEquals(0f,shown.left%1f,0f);
                            assertEquals(0f,shown.top%1f,0f);
                            checkedOneToOne++;
                        }
                        if(previous!=null){
                            assertEquals(expectedGap,horizontal?mapped.left-previous.right:mapped.top-previous.bottom,.001f);
                        }
                        previous=mapped;
                    }
                }
        assertTrue(checkedOneToOne>=24);
        // Regression guard: mapping from the ordinary safe-area reference stretches the 4dp divider
        // gap in fullscreen, shrinking members below their even native canvas and breaking 1:1 alignment.
        StageLayout normal=new StageLayout(2400,1480,3f,false,4,WorkspaceStyle.DEFAULT);
        normal.dockInset=Math.round(StageLayout.DOCK_INSET_DP*3f);
        StageLayout fullscreen=new StageLayout(2400,1600,3f,true,4,WorkspaceStyle.DEFAULT);
        StageLayout.Bounds fullTarget=fullscreen.target(0,0);
        StageLayout.Bounds fullMember=fullscreen.member(fullTarget,0,2,.5f,2);
        CanvasSize fullCanvas=CanvasSize.nativePaneWithin(
                (int)Math.floor(fullMember.width()),(int)Math.floor(fullMember.height()),
                480,(int)Math.floor(fullTarget.width()),(int)Math.floor(fullTarget.height()));
        assertTrue(StageLayout.fitsAtNativeScale(
                StageLayout.mapMemberFill(fullTarget,fullTarget,fullMember),fullCanvas.width,fullCanvas.height));
        StageLayout.Bounds normalRef=normal.canvasTarget(0,0);
        StageLayout.Bounds staleMapped=StageLayout.mapMemberFill(fullTarget,normalRef,normal.member(normalRef,0,2,.5f,2));
        assertFalse(StageLayout.fitsAtNativeScale(staleMapped,fullCanvas.width,fullCanvas.height));
    }

    private WorkspaceStyle cardMode(int mode){
        WorkspaceStyle base=WorkspaceStyle.DEFAULT;
        return new WorkspaceStyle(base.backgroundStart,base.backgroundMiddle,base.backgroundEnd,112,190,.19f,false,mode,1f,"",0,true);
    }

    @Test public void bottomRailMirrorsTopAndReservesDockOnceInEveryCardMode() {
        for (int[] scene : new int[][]{{1080, 2400}, {2400, 1080}, {2560, 1800}, {1800, 2560}}) {
            int width = scene[0], height = scene[1];
            float density = 2.5f;
            boolean phone = StageLayout.isPhonePortrait(width, height, density);
            for (int mode = 0; mode <= 2; mode++) for (boolean full : new boolean[]{false, true}) {
                WorkspaceStyle base = WorkspaceStyle.DEFAULT.withCardMode(mode);
                StageLayout top = new StageLayout(width, height, density, full, 16,
                        StageMenuPresentation.RailPosition.apply(base, StageMenuPresentation.RailPosition.TOP, phone));
                StageLayout bottom = new StageLayout(width, height, density, full, 16,
                        StageMenuPresentation.RailPosition.apply(base, StageMenuPresentation.RailPosition.BOTTOM, phone));
                top.dockInset = bottom.dockInset = full ? 0 : Math.round(bottom.dockInsetDp() * density);
                assertTrue(bottom.horizontalRail());
                assertTrue(bottom.bottomRail());
                assertFalse(bottom.phonePortraitSideRail());
                StageLayout.Bounds main = bottom.canvasTarget(0, 0);
                assertEquals(0, main.top, 0);
                assertEquals(full ? 0 : 20, main.left, 0);
                assertEquals(width - main.left, main.right, 0);
                assertEquals(top.canvasTarget(0, 0).height(), main.height(), .01f);
                assertEquals(mode == WorkspaceStyle.CARDS_COMPACT ? 15 : 25, bottom.railTop() - main.bottom, .01f);
                assertEquals(height - bottom.dockInset - 10, bottom.railBottom(), .01f);
                assertTrue(bottom.insideMainFromRail(main.bottom));
                assertFalse(bottom.insideMainFromRail(bottom.railBottom()));
                assertTrue(bottom.inHorizontalRail(bottom.railTop(), 0));
                assertFalse(bottom.inHorizontalRail(bottom.railBottom() + 1, 12));
                if (mode == WorkspaceStyle.CARDS_COMPACT) {
                    // Dock drag requests 12dp of slop. It must not select the rail inside the main card.
                    assertFalse(bottom.inHorizontalRail(main.bottom - 1, 30));
                    assertFalse(top.inHorizontalRail(top.canvasTarget(0, 0).top + 1, 30));
                }
                StageLayout.Bounds preview = bottom.target(1, 0);
                assertEquals(bottom.railTop(), preview.top, .01f);
                assertEquals(bottom.railBottom(), preview.bottom, .01f);
                assertEquals(mode == WorkspaceStyle.CARDS_COMPACT ? 15 : 30, bottom.target(2, 0).left - preview.right, .01f);
                assertEquals(top.target(1, 0).width(), preview.width(), .01f);
                StageLayout.Bounds add = bottom.target(16, bottom.clampOffset(Float.MAX_VALUE));
                assertTrue(add.right <= bottom.railRight() + .01f && add.left >= bottom.railLeft());
            }
        }
    }

    @Test public void shortCompactTopRailKeepsMenuClearAndMorePreviewSpaceThanIcons() {
        WorkspaceStyle style = WorkspaceStyle.DEFAULT.withRailPosition(false, false, false, true);
        for (boolean full : new boolean[]{false, true}) {
            StageLayout compact = new StageLayout(900, 360, 1, full, 12, style.withCardMode(WorkspaceStyle.CARDS_COMPACT));
            StageLayout icons = new StageLayout(900, 360, 1, full, 12, style.withCardMode(WorkspaceStyle.CARDS_ICONS));
            StageLayout.Bounds main = compact.canvasTarget(0, 0);
            assertTrue(main.height() > 360 - (4 + 59 + 10)); // Previous compact strip at minimum height.
            assertTrue(main.height() < icons.canvasTarget(0, 0).height());
            float handle = compact.menuHandleTop(compact.railBottom(), TopRailHandle.TOUCH_HEIGHT_DP, 0);
            assertTrue(handle >= compact.railBottom());
            assertEquals(main.top + 10, handle + TopRailHandle.TOUCH_HEIGHT_DP / 2f, 0);
        }
    }

    @Test public void menuTouchTargetStaysAtTopUnlessThereIsATopStrip() {
        for (int[] scene : new int[][]{{1080, 2400}, {2560, 1800}}) {
            for (boolean full : new boolean[]{false, true}) {
                int safeTop = full ? 68 : 0;
                boolean phone = StageLayout.isPhonePortrait(scene[0], scene[1], 2f);
                for (StageMenuPresentation.RailPosition position : new StageMenuPresentation.RailPosition[]{
                        StageMenuPresentation.RailPosition.BOTTOM, StageMenuPresentation.RailPosition.HIDDEN,
                        StageMenuPresentation.RailPosition.TOP}) {
                    WorkspaceStyle style = StageMenuPresentation.RailPosition.apply(WorkspaceStyle.DEFAULT, position, phone);
                    StageLayout layout = new StageLayout(scene[0], scene[1], 2f, full, 2, style);
                    int touchHeight = TopRailHandle.TOUCH_HEIGHT_DP * 2;
                    float bottom = layout.railBottom();
                    if (position == StageMenuPresentation.RailPosition.TOP) {
                        assertEquals(bottom + 40 - touchHeight / 2f, layout.menuHandleTop(bottom, touchHeight, safeTop), .01f);
                    } else {
                        assertEquals(safeTop, layout.menuHandleTop(bottom, touchHeight, safeTop), 0);
                        assertEquals(safeTop, layout.menuHandleTop(bottom - 120, touchHeight, safeTop), 0);
                    }
                }
            }
        }
    }

    @Test public void bottomDockRevealReservesHorizontalSpaceWithoutChangingCanvas() {
        StageLayout layout = new StageLayout(1080, 2400, 3f, false, 12,
                StageMenuPresentation.RailPosition.apply(WorkspaceStyle.DEFAULT,
                        StageMenuPresentation.RailPosition.BOTTOM, true));
        StageLayout.Bounds main = layout.canvasTarget(0, 0);
        layout.dockRevealWidth = 336;
        assertTrue(layout.target(1, 0).left > 336 + 24);
        assertEquals(main.bottom, layout.canvasTarget(0, 0).bottom, 0);
        assertTrue(layout.railScrollable());
        assertTrue(layout.target(12, layout.clampOffset(99999)).right <= layout.railRight());
    }

    @Test public void customWidthDoesNotShrinkWithNewAppsAndLastAddRemainsReachable() {
        for (boolean full : new boolean[]{false,true}) for (boolean portrait : new boolean[]{false,true})
        for (int mode : new int[]{0,1,2}) {
            WorkspaceStyle style = new WorkspaceStyle(0,0,0,153,260,.35f,false,mode,1,"",0,false,false);
            StageLayout.Bounds first=null;
            for (int count=2;count<=8;count++) {
                StageLayout layout=new StageLayout(portrait?1600:2400,portrait?2400:1600,2.5f,full,count,style);
                StageLayout.Bounds card=layout.target(1,0);
                if(first==null)first=card;
                assertEquals(first.height(),card.height(),.01f);
                assertEquals(first.width(),card.width(),.01f);
                StageLayout.Bounds add=layout.target(count,layout.clampOffset(Float.MAX_VALUE));
                assertTrue(add.top>=layout.railTop() && add.bottom<=layout.railBottom());
                if(count==8 && mode==0)assertTrue(layout.railScrollable());
            }
        }
    }

    @Test public void flatRailKeepsCardBoundsAndSurvivesPositionChanges() {
        WorkspaceStyle flat=new WorkspaceStyle(0,0,0,112,190,.19f,false,0,1,"",0,true,
                WorkspaceStyle.RailEdge.TOP,false,WorkspaceStyle.RailEdge.SIDE,true);
        for(boolean right:new boolean[]{false,true}){
            StageLayout normal=new StageLayout(2400,1600,2,false,4,WorkspaceStyle.DEFAULT.withRailPosition(false,true,right));
            StageLayout plane=new StageLayout(2400,1600,2,false,4,flat.withRailPosition(false,true,right));
            assertEquals(right?-28f:28f,normal.sideTilt(),0);
            assertEquals(0f,plane.sideTilt(),0);
            for(int slot=0;slot<=4;slot++){
                assertEquals(normal.target(slot,0).left,plane.target(slot,0).left,0);
                assertEquals(normal.target(slot,0).width(),plane.target(slot,0).width(),0);
            }
        }
    }
}
