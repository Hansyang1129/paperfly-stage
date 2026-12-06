package cn.paperfly.workbench;

/** An even-sized application canvas that follows device orientation, not main/side swaps. */
final class CanvasSize {
    final int width,height,density;
    final boolean portraitCompatibility;
    private CanvasSize(int width,int height,int density){this(width,height,density,false);}
    private CanvasSize(int width,int height,int density,boolean portraitCompatibility){
        this.width=width;this.height=height;this.density=density;this.portraitCompatibility=portraitCompatibility;
    }
    CanvasSize asPortraitCompatibility(){return new CanvasSize(width,height,density,true);}
    boolean matches(int width,int height,int density,boolean portraitCompatibility){
        return this.width==width&&this.height==height&&this.density==density
                &&this.portraitCompatibility==portraitCompatibility;
    }
    static CanvasSize nativeDisplay(int width,int height,int density){return new CanvasSize(width,height,density);}
    static CanvasSize from(int width,int height,int density){
        if(width<=0||height<=0||density<=0)throw new IllegalArgumentException("显示器尺寸无效");
        float scale=Math.min(1f,1920f/Math.max(width,height));
        return new CanvasSize(Math.max(320,Math.round(width*scale/2)*2),Math.max(320,Math.round(height*scale/2)*2),Math.max(100,Math.min(640,Math.round(density*scale))));
    }
    static CanvasSize pane(int width,int height,int density){
        CanvasSize size=from(width,height,density);
        int comfortable=Math.max(100,Math.min(size.density,size.width*160/360));
        return new CanvasSize(size.width,size.height,comfortable);
    }
    static CanvasSize nativePaneWithin(int width,int height,int density,int cardWidth,int cardHeight){
        if(width<=0||height<=0||density<=0||cardWidth<=0||cardHeight<=0)throw new IllegalArgumentException("显示器尺寸无效");
        float scale=Math.min(1f,3200f/Math.max(Math.max(cardWidth,cardHeight),Math.max(width,height)));
        int w=Math.max(320,((int)(width*scale/2))*2),h=Math.max(320,((int)(height*scale/2))*2);
        int dpi=Math.max(100,Math.min(640,Math.round(density*scale)));
        return new CanvasSize(w,h,Math.max(100,Math.min(dpi,w*160/360)));
    }
    /** Members share their card's pixel scale so removing a neighbour only expands the viewport. */
    static CanvasSize paneWithin(int width,int height,int density,int cardWidth,int cardHeight){
        if(width<=0||height<=0||density<=0||cardWidth<=0||cardHeight<=0)throw new IllegalArgumentException("显示器尺寸无效");
        float scale=Math.min(1f,1920f/Math.max(Math.max(cardWidth,cardHeight),Math.max(width,height)));
        int w=Math.max(320,Math.round(width*scale/2)*2),h=Math.max(320,Math.round(height*scale/2)*2);
        int dpi=Math.max(100,Math.min(640,Math.round(density*scale)));
        return new CanvasSize(w,h,Math.max(100,Math.min(dpi,w*160/360)));
    }
    static int stableBufferEdge(int width,int height,float density,int windowCount,cn.paperfly.workbench.model.WorkspaceStyle style){
        int edge=1920;
        cn.paperfly.workbench.model.WorkspaceStyle[] candidates=style.railHidden
                ?new cn.paperfly.workbench.model.WorkspaceStyle[]{style}
                :new cn.paperfly.workbench.model.WorkspaceStyle[]{style,style.withRailHidden(true)};
        for(cn.paperfly.workbench.model.WorkspaceStyle candidate:candidates)
            for(boolean swap:new boolean[]{false,true})for(boolean fullscreen:new boolean[]{false,true}){
                int w=swap?height:width,h=swap?width:height;
                StageLayout layout=new StageLayout(w,h,density,fullscreen,windowCount,candidate);
                layout.dockInset=fullscreen?0:Math.round(layout.dockInsetDp()*density);
                StageLayout.Bounds target=layout.canvasTarget(0,0);
                edge=Math.max(edge,(int)Math.ceil(Math.max(target.width(),target.height())));
            }
        return Math.min(3200,(edge+1)/2*2);
    }
    /** Increasing space doesn't require a density change (which relaunches many Android apps). */
    CanvasSize preservingDensityOnExpansion(int oldWidth,int oldHeight,int oldDensity){
        return width>=oldWidth&&height>=oldHeight&&density>oldDensity&&oldDensity>=100
                ?new CanvasSize(width,height,oldDensity,portraitCompatibility):this;
    }
    static CanvasSize workspace(int width,int height,int density,int primaryLeft){
        if(primaryLeft<0||primaryLeft>=width)throw new IllegalArgumentException("主窗口区域无效");
        CanvasSize device=from(width,height,density);
        int appWidth=Math.max(320,Math.round((width-primaryLeft)*(device.width/(float)width)/2)*2);
        return new CanvasSize(appWidth,device.height,device.density);
    }
}
