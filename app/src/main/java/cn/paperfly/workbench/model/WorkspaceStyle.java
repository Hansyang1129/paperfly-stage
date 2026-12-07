package cn.paperfly.workbench.model;

/** Device-independent presentation preferences. Pixel positions and scroll offsets are runtime state. */
public final class WorkspaceStyle {
    public static final int CARDS_DEFAULT=0,CARDS_COMPACT=1,CARDS_ICONS=2;
    public static final WorkspaceStyle DEFAULT = new WorkspaceStyle(
            0xff141d2b, 0xff274049, 0xff162131, 112, 190, .19f,false,CARDS_DEFAULT,1f,"",0,true,true,false);
    public final int backgroundStart, backgroundMiddle, backgroundEnd;
    public final int portraitRailDp, landscapeRailDp;
    public final float maxRailFraction, primaryScale, aspectRatio;
    public final int cardMode;
    public final boolean railRight, compactCards;
    public final String backgroundUri;
    public final boolean wallpaperBackground;
    public final boolean topRailInPhonePortrait;
    public final boolean railHidden;

    public WorkspaceStyle(int start, int middle, int end, int portraitDp, int landscapeDp, float maxFraction) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,false,false,1f,"");
    }

    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,boolean compact,float primaryScale,String backgroundUri) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,right,compact,primaryScale,backgroundUri,0);
    }
    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,boolean compact,float primaryScale,String backgroundUri,float aspectRatio) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,right,compact,primaryScale,backgroundUri,aspectRatio,false);
    }
    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,boolean compact,float primaryScale,String backgroundUri,float aspectRatio,boolean wallpaperBackground) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,right,compact?CARDS_COMPACT:CARDS_DEFAULT,primaryScale,backgroundUri,aspectRatio,wallpaperBackground);
    }
    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,int cardMode,float primaryScale,String backgroundUri,float aspectRatio,boolean wallpaperBackground) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,right,cardMode,primaryScale,backgroundUri,aspectRatio,wallpaperBackground,true);
    }
    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,int cardMode,float primaryScale,String backgroundUri,float aspectRatio,boolean wallpaperBackground,boolean topRailInPhonePortrait) {
        this(start,middle,end,portraitDp,landscapeDp,maxFraction,right,cardMode,primaryScale,backgroundUri,aspectRatio,wallpaperBackground,topRailInPhonePortrait,false);
    }
    public WorkspaceStyle(int start,int middle,int end,int portraitDp,int landscapeDp,float maxFraction,
                          boolean right,int cardMode,float primaryScale,String backgroundUri,float aspectRatio,boolean wallpaperBackground,boolean topRailInPhonePortrait,boolean railHidden) {
        this.wallpaperBackground=wallpaperBackground;
        this.topRailInPhonePortrait=topRailInPhonePortrait;
        this.railHidden=railHidden;
        if(!Float.isFinite(aspectRatio)||aspectRatio<0||aspectRatio>3)throw new IllegalArgumentException("Invalid aspect ratio");
        this.aspectRatio=aspectRatio;
        if(!Float.isFinite(primaryScale)||primaryScale<.6f||primaryScale>1f)throw new IllegalArgumentException("Invalid primary scale");
        if(cardMode<CARDS_DEFAULT||cardMode>CARDS_ICONS)throw new IllegalArgumentException("Invalid card mode");
        this.primaryScale=primaryScale;railRight=right;this.cardMode=cardMode;compactCards=cardMode==CARDS_COMPACT;
        this.backgroundUri=java.util.Objects.requireNonNull(backgroundUri);
        if(wallpaperBackground&&!backgroundUri.isEmpty())throw new IllegalArgumentException("Wallpaper and image are exclusive");
        if (portraitDp < 40 || portraitDp > 400 || landscapeDp < 40 || landscapeDp > 400
                || !Float.isFinite(maxFraction) || maxFraction < .1f || maxFraction > .4f)
            throw new IllegalArgumentException("Invalid rail dimensions");
        backgroundStart = start; backgroundMiddle = middle; backgroundEnd = end;
        portraitRailDp = portraitDp; landscapeRailDp = landscapeDp; maxRailFraction = maxFraction;
    }

    public WorkspaceStyle withRailHidden(boolean value) {
        return railHidden == value ? this : new WorkspaceStyle(backgroundStart, backgroundMiddle, backgroundEnd,
                portraitRailDp, landscapeRailDp, maxRailFraction, railRight, cardMode, primaryScale,
                backgroundUri, aspectRatio, wallpaperBackground, topRailInPhonePortrait, value);
    }

    public WorkspaceStyle withRailRight(boolean value) {
        return railRight == value ? this : new WorkspaceStyle(backgroundStart, backgroundMiddle, backgroundEnd,
                portraitRailDp, landscapeRailDp, maxRailFraction, value, cardMode, primaryScale,
                backgroundUri, aspectRatio, wallpaperBackground, topRailInPhonePortrait, railHidden);
    }

    public int[] backgroundColors() { return new int[]{backgroundStart, backgroundMiddle, backgroundEnd}; }
}
