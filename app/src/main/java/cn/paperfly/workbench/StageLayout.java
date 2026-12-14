package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceStyle;

/** Pure placement policy shared by previews, gestures and fullscreen canvas sizing. All outputs are physical pixels. */
final class StageLayout {
    static final float SIDE_YAW = 28f;
    static final float DOCK_INSET_DP = 62;
    static final float PRIMARY_HORIZONTAL_MARGIN_DP = 8;
    private static final float COMPACT_RAIL_SCALE = .75f;
    private static final float COMPACT_GAP_DP = 6f;
    private static final float COMPACT_SIDE_MARGIN_DP = 4f;
    static final float PHONE_PORTRAIT_RAIL_GAP_DP = 3f;
    static final float PHONE_PORTRAIT_RAIL_OUTER_MARGIN_DP = 4f;
    static final float PHONE_PORTRAIT_RAIL_INSET_DP = 4f;
    static final float PHONE_TOP_RAIL_MAX_WIDTH_DP = 600f;
    static final float PHONE_LANDSCAPE_MAX_HEIGHT_DP = 500f;
    static final float PHONE_LANDSCAPE_MAX_STATUS_BAR_DP = 34f;
    static final float PHONE_LANDSCAPE_RAIL_MAX_ASPECT_RATIO = 1.6f;
    static final float SIDE_RAIL_MAX_ASPECT_RATIO = 1.8f;
    static final float TOP_RAIL_HANDLE_GAP_DP = 10f;
    static final float TOP_RAIL_DOCK_GAP_DP = 8f;
    // iQOO reference: far/near vertical edges ≈ 0.917, with a shared vertical vanishing point.
    static final float SIDE_EDGE_RATIO = 11f / 12f;

    /** The normal rail keeps its measured reference across fullscreen, never across host changes. */
    static final class NormalScene {
        private int hostWidth, hostHeight;
        private float density;
        private int width, height;

        boolean resolve(int hostWidth, int hostHeight, float density, boolean immersive,
                        int sceneWidth, int sceneHeight) {
            if (!immersive && sceneWidth > 0 && sceneHeight > 0) {
                this.hostWidth = hostWidth;
                this.hostHeight = hostHeight;
                this.density = density;
                width = sceneWidth;
                height = sceneHeight;
                return true;
            }
            return immersive && width > 0 && this.hostWidth == hostWidth
                    && this.hostHeight == hostHeight && this.density == density;
        }

        void invalidate() { width = height = 0; }

        int width() { return width; }
        int height() { return height; }
    }

    /** Reused per View. All camera geometry is in scene pixels, independent of Android density. */
    static final class CardPose {
        float pivotX, pivotY, translationX, translationY, scale, scaleY, yaw, cameraDistance;
        void set(float x, float y, float scale, int canvasWidth, float yaw, float horizon) {
            set(x,y,scale,scale,canvasWidth,yaw,horizon);
        }
        void set(float x,float y,float scale,float scaleY,int canvasWidth,float yaw,float horizon){
            float width=canvasWidth*scale;
            setShared(x,y,scale,scaleY,canvasWidth,yaw,horizon,width,yaw<0?x+width:x);
        }
        void setShared(float x,float y,float scale,float scaleY,int canvasWidth,float yaw,float horizon,float groupWidth,float groupPivotX){
            this.scale = scale;
            this.scaleY = scaleY;
            this.yaw = Math.max(-SIDE_YAW, Math.min(SIDE_YAW, yaw));
            float progress = Math.abs(this.yaw) / SIDE_YAW;
            float ratio = 1 - (1 - SIDE_EDGE_RATIO) * progress;
            double angle = Math.toRadians(Math.abs(this.yaw));
            float projectedWidth = groupWidth * (float)Math.cos(angle) * ratio;
            float inset = (groupWidth - projectedWidth) / 2;
            pivotX = (groupPivotX-x)/scale;
            // Every card rotates around the same scene horizon, not its own centre.
            pivotY = (horizon - y) / scaleY;
            translationX = x - pivotX * (1 - scale) + (this.yaw < 0 ? -inset : inset);
            translationY = y - pivotY * (1 - scaleY);
            cameraDistance = progress > .0001f
                    ? groupWidth * (float)Math.sin(angle) * ratio / (1 - ratio)
                    : groupWidth * 6;
        }
    }
    static final class Bounds {
        final float left, top, right, bottom;
        Bounds(float left, float top, float right, float bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        float width() { return right - left; }
        float height() { return bottom - top; }
    }

    private final int width, height, windowCount;
    private final float density;
    private final boolean fullscreen;
    private final WorkspaceStyle style;
    final boolean sideActionPair;
    static final int ACTION_BUTTON_DP = 44;
    private static final int PAIR_INSET_DP = 4;
    private static final int PAIR_BOTTOM_DP = 12;
    private final WorkspaceStyle.RailEdge edge;
    float dockInset;
    // Auto-hide keeps the reveal button beside the cards without resizing the app canvas.
    int dockRevealWidth;
    float railAspectRatio;
    float railReferenceHeight;

    StageLayout(int width, int height, float density, boolean fullscreen, int windowCount, WorkspaceStyle style) {
        this(width, height, density, fullscreen, windowCount, style, true);
    }

    StageLayout(int width, int height, float density, boolean fullscreen, int windowCount,
                WorkspaceStyle style, boolean canMoveToPhysicalScreen) {
        if (width < 0 || height < 0 || density <= 0 || !Float.isFinite(density)
                || windowCount < 0)
            throw new IllegalArgumentException("Invalid scene dimensions");
        this.width = width; this.height = height; this.density = density; this.fullscreen = fullscreen;
        this.windowCount = windowCount; this.style = style;
        edge = style.railHidden ? WorkspaceStyle.RailEdge.SIDE : style.edgeFor(phonePortrait());
        sideActionPair = canMoveToPhysicalScreen && phonePortraitSideRail();
    }

    boolean matches(int width, int height, float density, boolean fullscreen, int windowCount, WorkspaceStyle style) {
        return this.width == width && this.height == height && this.density == density && this.fullscreen == fullscreen
                && this.windowCount == windowCount && this.style == style;
    }

    private static float rawBaseRailWidthFor(int width,int height,float density,WorkspaceStyle style){
        return Math.min(Math.round((height > width ? style.portraitRailDp : style.landscapeRailDp) * density),
                width * style.maxRailFraction);
    }
    private static float baseRailWidthFor(int width,int height,float density,WorkspaceStyle style){
        float raw=rawBaseRailWidthFor(width,height,density,style);
        if(isPhonePortraitSideRail(width,height,density,style)){
            return Math.min(raw,Math.max(Math.round(56f*density),raw-Math.round(6f*density)));
        }
        return raw;
    }
    static float railWidthFor(int width, int height, float density, WorkspaceStyle style) {
        if (style.railHidden) return 0f;
        if (isPhonePortraitSideRail(width, height, density, style)) {
            float raw=rawBaseRailWidthFor(width,height,density,style);
            if(style.cardMode==WorkspaceStyle.CARDS_ICONS)return Math.min(raw,(56f+PHONE_PORTRAIT_RAIL_INSET_DP)*density);
            if (style.compactCards) {
                // Keep the former touch width in windows already too narrow for a 52dp rail.
                float compact = raw * COMPACT_RAIL_SCALE - Math.round(4f * density);
                return Math.min(raw * .82f, Math.max(Math.round(52f * density), compact));
            }
            return baseRailWidthFor(width,height,density,style);
        }
        float base=baseRailWidthFor(width,height,density,style);
        if(style.cardMode==WorkspaceStyle.CARDS_ICONS)return Math.min(base,(56+(height>width?8:12))*density);
        return style.compactCards ? base * COMPACT_RAIL_SCALE : base;
    }

    static boolean isPhonePortrait(int width, int height, float density) {
        return density > 0 && height > width && width / density < PHONE_TOP_RAIL_MAX_WIDTH_DP;
    }

    static boolean usesTopRail(int width, int height, float density, WorkspaceStyle style) {
        if (style.railHidden) return false;
        return style.edgeFor(isPhonePortrait(width, height, density)) == WorkspaceStyle.RailEdge.TOP;
    }

    static boolean isPhonePortraitSideRail(int width, int height, float density, WorkspaceStyle style) {
        return !style.railHidden && style.phonePortraitEdge == WorkspaceStyle.RailEdge.SIDE && isPhonePortrait(width, height, density);
    }

    static boolean isPhoneLandscape(int width, int height, float density) {
        return width > height && height / density < PHONE_LANDSCAPE_MAX_HEIGHT_DP;
    }

    static float primaryRailMarginDp(int width, int height, float density, WorkspaceStyle style) {
        if (isPhonePortraitSideRail(width, height, density, style)) return PHONE_PORTRAIT_RAIL_GAP_DP;
        return style.compactCards && !style.railHidden ? COMPACT_SIDE_MARGIN_DP : PRIMARY_HORIZONTAL_MARGIN_DP;
    }

    static float primaryOuterMarginDp(int width, int height, float density, WorkspaceStyle style) {
        return isPhonePortraitSideRail(width, height, density, style)
                ? PHONE_PORTRAIT_RAIL_OUTER_MARGIN_DP
                : PRIMARY_HORIZONTAL_MARGIN_DP;
    }

    /**
     * Some phone ROMs report portrait cutout height (~46-52 dp) for landscape statusBars even when
     * the cutout rotated to a side edge (cutoutTop == 0). Cap the landscape top bar inset so the
     * primary card sits cleanly beneath the status bar without encroaching on any top cutout.
     */
    static int sceneTopInset(int displayWidth, int displayHeight, float density, int safeTop, int cutoutTop) {
        if (safeTop <= 0 || density <= 0 || !isPhoneLandscape(displayWidth, displayHeight, density)) return safeTop;
        int cap = Math.round(PHONE_LANDSCAPE_MAX_STATUS_BAR_DP * density);
        return Math.min(safeTop, Math.max(cutoutTop, cap));
    }

    static int fullPrimaryLeft(int width, int height, float density, WorkspaceStyle style) {
        return style.railHidden || style.edgeFor(isPhonePortrait(width, height, density)) != WorkspaceStyle.RailEdge.SIDE ? 0
                : Math.round(railWidthFor(width, height, density, style)
                        + primaryRailMarginDp(width, height, density, style) * density);
    }

    private int dp(float value) { return Math.round(value * density); }
    private boolean portrait() { return height > width; }
    boolean railHidden() { return style.railHidden; }
    boolean topRail() { return edge == WorkspaceStyle.RailEdge.TOP; }
    boolean bottomRail() { return edge == WorkspaceStyle.RailEdge.BOTTOM; }
    boolean horizontalRail() { return edge != WorkspaceStyle.RailEdge.SIDE; }
    boolean usesTopHandle() { return horizontalRail() || railHidden(); }
    boolean phonePortrait() { return isPhonePortrait(width, height, density); }
    boolean phonePortraitSideRail() { return isPhonePortraitSideRail(width, height, density, style); }
    boolean phoneLandscape() { return isPhoneLandscape(width, height, density); }
    boolean reservesDockCanvas(boolean dockVisible, boolean dockAutoHide) {
        if (fullscreen || !dockVisible) return false;
        return !(dockAutoHide && (phonePortrait() || phoneLandscape()));
    }
    float dockInsetDp() {
        return horizontalRail() || phoneLandscape() || phonePortraitSideRail()
                ? DOCK_INSET_DP + TOP_RAIL_DOCK_GAP_DP
                : DOCK_INSET_DP;
    }
    int gap() {
        if (phonePortraitSideRail()) return dp(PHONE_PORTRAIT_RAIL_INSET_DP);
        return dp(style.compactCards ? COMPACT_GAP_DP : (portrait() ? 8 : 12));
    }
    float railLeft() {
        if (!horizontalRail()) return style.railRight ? width - railWidth() : 0;
        return dp(PRIMARY_HORIZONTAL_MARGIN_DP) + (bottomRail() && dockRevealWidth > 0 ? dockRevealWidth + railGap() : 0);
    }
    float railRight() { return horizontalRail() ? Math.max(railLeft() + 1, width - dp(PRIMARY_HORIZONTAL_MARGIN_DP)) : (style.railRight ? width : railWidth()); }
    int actionPairWidth() { return Math.min(Math.round(railWidth()), dp(ACTION_BUTTON_DP)); }
    int actionPairHeight() { return 2 * dp(ACTION_BUTTON_DP); }
    float actionPairLeft() { return (railLeft() + railRight() - actionPairWidth()) / 2f; }
    int actionPairInset() { return dp(fullscreen ? PAIR_BOTTOM_DP : PAIR_INSET_DP); }
    private int actionPairSpace() { return actionPairHeight() + actionPairInset() + dp(PAIR_INSET_DP); }

    float railTop() {
        if (sideActionPair && !fullscreen) return actionPairSpace();
        if (bottomRail()) return railBottom() - horizontalRailHeight();
        return topRail() ? dp(4) : (fullscreen ? dp(8) : dp(phoneLandscape() || phonePortraitSideRail() ? 48 : 56));
    }
    float railBottom() {
        if (sideActionPair && fullscreen) return height - actionPairSpace();
        if (bottomRail()) return height - dockInset - dp(4);
        return topRail() ? railTop() + horizontalRailHeight() : height - dp(fullscreen ? 56 : (phoneLandscape() || phonePortraitSideRail() ? 0 : 8));
    }
    float menuHandleTop(float presentedRailBottom, int touchHeight, int safeTop) {
        // Only a top strip displaces the menu. Keep the whole touch target off the app's bottom edge.
        if (!topRail()) return safeTop;
        return presentedRailBottom + horizontalRailGap() + dp(10) - touchHeight / 2f;
    }
    boolean insideMainFromRail(float y) { return bottomRail() ? y < railTop() : y > railBottom(); }
    boolean inHorizontalRail(float y, float innerPad) {
        // Keep the Dock drop target out of the main app when the strip moves closer.
        if (style.compactCards) innerPad = Math.min(innerPad, horizontalRailGap());
        return bottomRail() ? y >= railTop() - innerPad && y <= railBottom() : y >= railTop() && y <= railBottom() + innerPad;
    }
    float perspectiveHorizon() { return (railTop() + railBottom()) / 2; }
    float railHeight() { return horizontalRail() ? horizontalRailHeight() : Math.max(dp(100), railBottom() - railTop()); }
    float railViewport() { return horizontalRail() ? Math.max(dp(100), railRight() - railLeft()) : railHeight(); }
    float railWidth() { return railWidthFor(width, height, density, style); }
    int railEntries() { return Math.max(1, windowCount); } // N - 1 side cards and one Add card.
    float railGap() { return dp(style.compactCards ? COMPACT_GAP_DP : 12); }
    private int horizontalRailGap() { return dp(style.compactCards ? COMPACT_GAP_DP : TOP_RAIL_HANDLE_GAP_DP); }
    float railBadgeSize() { return horizontalRail() ? horizontalRailHeight() : railCardHeight(); }
    float railItem() { return (horizontalRail() ? horizontalRailCardWidth() : railCardHeight()) + railGap(); }
    private float horizontalRailBaseHeight() {
        return Math.max(dp(72), Math.min(dp(116), Math.round(height * .145f)));
    }
    private float horizontalRailHeight() {
        float base = horizontalRailBaseHeight();
        if (style.cardMode == WorkspaceStyle.CARDS_ICONS) return Math.min(base, dp(56));
        // Even on short screens, reserve more than the icons-only strip (56dp + 10dp).
        return style.compactCards ? Math.max(dp(61), Math.round(base * COMPACT_RAIL_SCALE)) : base;
    }
    private float horizontalRailCardWidth() {
        float h = horizontalRailHeight();
        if (style.cardMode == WorkspaceStyle.CARDS_ICONS) return h;
        float ratio = railCardRatio();
        float maxCardWidth = Math.max(dp(48), railViewport() * .42f);
        return Math.max(dp(40), Math.min(maxCardWidth, h * ratio));
    }
    private float railCardRatio() {
        if (railAspectRatio > 0 && Float.isFinite(railAspectRatio)) return railAspectRatio;
        Bounds ref = normalPrimaryCanvas();
        return ref.width() / ref.height();
    }
    private float sideRailCardRatio() {
        float ratio = railCardRatio();
        float maxRatio = phoneLandscape() ? PHONE_LANDSCAPE_RAIL_MAX_ASPECT_RATIO : SIDE_RAIL_MAX_ASPECT_RATIO;
        return Math.min(ratio, maxRatio);
    }
    static int railPreviewBadgeSize(float cardHeight, float density, boolean horizontalRail) {
        int preferred = Math.round((horizontalRail ? 24f : 30f) * density);
        if (cardHeight <= 0f || !Float.isFinite(cardHeight)) return Math.max(1, preferred);
        int maxBadge = Math.max(Math.round(16f * density), Math.round(cardHeight * (horizontalRail ? .5f : .62f)));
        return Math.max(1, Math.min(preferred, maxBadge));
    }
    static float addCardCornerRadiusPx(int cardWidth, int cardHeight, float density) {
        float minEdge = Math.max(1, Math.min(cardWidth, cardHeight));
        return Math.min(Math.round(18f * density), minEdge * .28f);
    }
    static int addCardBadgeSizePx(int cardWidth, int cardHeight, float density) {
        int preferred = Math.round(38f * density);
        int minEdge = Math.max(1, Math.min(cardWidth, cardHeight));
        int maxDiameter = Math.max(1, Math.round(minEdge * .68f));
        return Math.max(1, Math.min(preferred, maxDiameter));
    }
    private Bounds horizontalPrimary(float margin, float reserveDock) {
        float strip = dp(4) + horizontalRailHeight() + horizontalRailGap();
        float top = bottomRail() ? 0 : strip;
        float bottom = height - reserveDock - (bottomRail() ? strip : 0);
        return new Bounds(margin, top, Math.max(margin + 1, width - margin), Math.max(top + 1, bottom));
    }
    private Bounds normalPrimaryCanvas() {
        Bounds result;
        if (horizontalRail()) {
            result = horizontalPrimary(dp(PRIMARY_HORIZONTAL_MARGIN_DP), fullscreen ? dp(dockInsetDp()) : dockInset);
        } else {
            float rail = railWidth();
            float railMargin = dp(primaryRailMarginDp(width, height, density, style));
            float outerMargin = dp(primaryOuterMarginDp(width, height, density, style));
            float verticalMargin = phoneLandscape() || phonePortraitSideRail() ? 0 : dp(8);
            float reserveDock = fullscreen ? dp(dockInsetDp()) : dockInset;
            result = new Bounds(rail + railMargin, verticalMargin,
                    Math.max(rail + railMargin + 1, width - outerMargin),
                    Math.max(verticalMargin + 1, height - verticalMargin - reserveDock));
        }
        if (style.aspectRatio > 0) {
            float w = Math.min(result.width(), result.height() * style.aspectRatio);
            float h = w / style.aspectRatio;
            result = new Bounds(result.left + (result.width() - w) / 2, result.top + (result.height() - h) / 2,
                    result.left + (result.width() + w) / 2, result.top + (result.height() + h) / 2);
        }
        return result;
    }
    float sideTilt() {
        if (style.flatRail || style.cardMode == WorkspaceStyle.CARDS_ICONS || horizontalRail()) return 0;
        return style.railRight ? -SIDE_YAW : SIDE_YAW;
    }
    private float railCardHeight() {
        if(style.cardMode==WorkspaceStyle.CARDS_ICONS){
            float railW=style.railHidden?baseRailWidthFor(width,height,density,style):railWidth();
            return Math.max(1,Math.min(dp(56),railW-gap()));
        }
        float ratio=sideRailCardRatio();
        float available=baseRailWidthFor(width,height,density,style)-gap();
        float referenceHeight=railReferenceHeight>0&&Float.isFinite(railReferenceHeight)
                ?Math.min(railHeight(),railReferenceHeight):railHeight();
        // A custom width keeps one preview and the Add card in view. Scroll additional cards.
        boolean customWidth=style.maxRailFraction>WorkspaceStyle.DEFAULT.maxRailFraction;
        float slot=referenceHeight/(customWidth?2:Math.min(4,railEntries()))-railGap();
        float height=Math.max(1f,Math.min(available/ratio,slot));
        return style.compactCards ? Math.max(1, height * COMPACT_RAIL_SCALE) : height;
    }
    /** Side rails may be pushed past their content so a blank third can sit above or below the stack. */
    float railSlack() {
        return topRail() || railHidden() ? 0f : RailLayout.slack(railViewport());
    }
    float clampOffset(float offset) {
        return RailLayout.clamp(offset, railEntries(), railItem(), railViewport(), railSlack());
    }
    boolean railScrollable() { return RailLayout.maxOffset(railEntries(), railItem(), railViewport()) > 0.5f; }

    Bounds member(Bounds card, int index, int count, float firstWeight, int axis) {
        return PaneLayout.member(card, index, count, firstWeight, axis == 0 ? (portrait() ? 2 : 1) : axis, dp(4));
    }
    Bounds member(Bounds card,int index,java.util.List<Float> weights,int axis) {
        return PaneLayout.member(card,index,weights,axis==0?(portrait()?2:1):axis,dp(4));
    }

    /** Map a whole split card together, so fullscreen/rail previews cannot add gaps per member. */
    static Bounds mapMember(Bounds target, Bounds reference, Bounds member) {
        float scale = Math.min(target.width() / reference.width(), target.height() / reference.height());
        float left = target.left + (target.width() - reference.width() * scale) / 2;
        float top = target.top + (target.height() - reference.height() * scale) / 2;
        return new Bounds(left + (member.left - reference.left) * scale,
                top + (member.top - reference.top) * scale,
                left + (member.right - reference.left) * scale,
                top + (member.bottom - reference.top) * scale);
    }

    static Bounds mapMemberFill(Bounds target, Bounds reference, Bounds member) {
        float scaleX=target.width()/reference.width(),scaleY=target.height()/reference.height();
        return new Bounds(target.left+(member.left-reference.left)*scaleX,
                target.top+(member.top-reference.top)*scaleY,
                target.left+(member.right-reference.left)*scaleX,
                target.top+(member.bottom-reference.top)*scaleY);
    }

    Bounds freeMember(Bounds card,cn.paperfly.workbench.model.WindowPlacement p){
        float left=card.left+p.x*card.width(),top=card.top+p.y*card.height();
        float caption=Math.min(dp(28),card.height()*.07f);
        return new Bounds(left,top+caption,left+card.width()*p.width,Math.max(top+caption+1,top+card.height()*p.height));
    }

    static boolean fitsAtNativeScale(Bounds pane,int canvasWidth,int canvasHeight){
        float extraX=pane.width()-canvasWidth,extraY=pane.height()-canvasHeight;
        return extraX>=0&&extraX<2f&&extraY>=0&&extraY<2f;
    }
    static Bounds fitCanvasAtNativeScale(Bounds pane,int canvasWidth,int canvasHeight){
        return fitsAtNativeScale(pane,canvasWidth,canvasHeight)
                ?centerNativeCanvas(pane,canvasWidth,canvasHeight):fitCanvas(pane,canvasWidth,canvasHeight);
    }

    static Bounds fitPortraitCanvas(Bounds pane,int canvasWidth,int canvasHeight,boolean nativePixels){
        return nativePixels&&pane.width()>=canvasWidth&&pane.height()>=canvasHeight
                ?centerNativeCanvas(pane,canvasWidth,canvasHeight):fitCanvas(pane,canvasWidth,canvasHeight);
    }

    private static Bounds centerNativeCanvas(Bounds pane,int canvasWidth,int canvasHeight){
        float left=Math.round(pane.left+(pane.width()-canvasWidth)/2f);
        float top=Math.round(pane.top+(pane.height()-canvasHeight)/2f);
        return new Bounds(left,top,left+canvasWidth,top+canvasHeight);
    }

    /** Fit the existing canvas without stretching, cropping or changing application configuration. */
    static Bounds fitCanvas(Bounds pane, int canvasWidth, int canvasHeight) {
        float scale = Math.min(pane.width() / canvasWidth, pane.height() / canvasHeight);
        float width = canvasWidth * scale, height = canvasHeight * scale;
        float x = pane.left + (pane.width() - width) / 2, y = pane.top + (pane.height() - height) / 2;
        return new Bounds(x, y, x + width, y + height);
    }

    Bounds target(int slot,float railOffset){
        Bounds result=canvasTarget(slot,railOffset);
        if(slot==0&&!fullscreen&&style.primaryScale<1f){float w=result.width()*style.primaryScale,h=result.height()*style.primaryScale;
            result=new Bounds(result.left+(result.width()-w)/2,result.top+(result.height()-h)/2,result.left+(result.width()+w)/2,result.top+(result.height()+h)/2);}
        return result;
    }
    /** App configuration ignores the display-only scale; aspect ratio still defines the logical canvas. */
    Bounds canvasTarget(int slot,float railOffset){
        Bounds result=leftTarget(slot,railOffset);
        if(slot==0&&!horizontalRail()&&dockInset>0)result=new Bounds(result.left,result.top,result.right,Math.max(result.top+1,result.bottom-dockInset));
        if(slot==0&&!fullscreen&&style.aspectRatio>0){float w=Math.min(result.width(),result.height()*style.aspectRatio),h=w/style.aspectRatio;
            result=new Bounds(result.left+(result.width()-w)/2,result.top+(result.height()-h)/2,result.left+(result.width()+w)/2,result.top+(result.height()+h)/2);}
        return !horizontalRail() && style.railRight ? new Bounds(width - result.right, result.top, width - result.left, result.bottom) : result;
    }
    private Bounds leftTarget(int slot, float railOffset) {
        if (slot < 0) throw new IllegalArgumentException("Unknown slot");
        if (horizontalRail()) {
            if (slot == 0) return horizontalPrimary(fullscreen ? 0 : dp(PRIMARY_HORIZONTAL_MARGIN_DP), dockInset);
            float h = horizontalRailHeight(), w = horizontalRailCardWidth(), item = railItem();
            float x = railLeft() + RailLayout.itemTop(slot - 1, railEntries(), item, railViewport(), railOffset) + railGap() / 2;
            float y = railTop();
            return new Bounds(x, y, x + w, y + h);
        }
        if (fullscreen && slot == 0)
            return new Bounds(fullPrimaryLeft(width, height, density, style), 0, width, height);
        float top = railTop(), gap = gap(), rail = railWidth(), ah = railHeight();
        float railMargin = dp(primaryRailMarginDp(width, height, density, style));
        float outerMargin = dp(primaryOuterMarginDp(width, height, density, style));
        if (slot == 0) {
            float verticalMargin = phoneLandscape() || phonePortraitSideRail() ? 0 : dp(8);
            return new Bounds(rail + railMargin, verticalMargin,
                    Math.max(rail + railMargin + 1, width - outerMargin),
                    Math.max(verticalMargin + 1, height - verticalMargin));
        }
        float ratio=sideRailCardRatio();
        float item=railItem(),h=railCardHeight(),w=style.cardMode==WorkspaceStyle.CARDS_ICONS?h:h*ratio;
        // The same scale applies to the preview and its inset, keeping flat cards inside the rail.
        float inset = style.compactCards ? gap * COMPACT_RAIL_SCALE : gap;
        float x=style.railHidden?-w:(phonePortraitSideRail()?(rail-w)/2:(rail+inset-w)/2);
        float y = top + RailLayout.itemTop(slot - 1, railEntries(), item, ah, railOffset, railSlack())+railGap()/2;
        return new Bounds(x, y, x + w, y + h);
    }

    static final float MAX_HORIZONTAL_COVER_CROP = 1.6f;

    static final class CoverCrop {
        static final CoverCrop IDENTITY = new CoverCrop(1f, 1f, 0f, 0f, true);
        final float scaleX, scaleY, translateX, translateY;
        final boolean opaque;

        CoverCrop(float scaleX, float scaleY, float translateX, float translateY, boolean opaque) {
            this.scaleX = scaleX;
            this.scaleY = scaleY;
            this.translateX = translateX;
            this.translateY = translateY;
            this.opaque = opaque;
        }

        boolean isIdentity() {
            return scaleX == 1f && scaleY == 1f && translateX == 0f && translateY == 0f && opaque;
        }
    }

    static boolean needsCoverCrop(float targetWidth, float targetHeight, int canvasWidth, int canvasHeight) {
        if (targetWidth <= 0f || targetHeight <= 0f || canvasWidth <= 0 || canvasHeight <= 0) {
            return false;
        }
        float sx = targetWidth / canvasWidth;
        float sy = targetHeight / canvasHeight;
        float maxScale = Math.max(sx, sy);
        return maxScale > 0f && Math.abs(sx - sy) > 0.02f * maxScale;
    }

    /**
     * Computes a local content transform inside a non-uniformly scaled card so that a canvas
     * from the previous orientation renders cleanly without stretching:
     * - Portrait canvas in landscape slot: fills width and top-aligns (shows app header/content).
     * - Landscape canvas in portrait slot: caps horizontal crop at {@link #MAX_HORIZONTAL_COVER_CROP}
     *   and centers vertically over the card surface so wide content is not zoomed into a narrow slice.
     */
    static CoverCrop coverCrop(float targetWidth, float targetHeight, int canvasWidth, int canvasHeight) {
        if (!needsCoverCrop(targetWidth, targetHeight, canvasWidth, canvasHeight)) {
            return CoverCrop.IDENTITY;
        }
        float sx = targetWidth / canvasWidth;
        float sy = targetHeight / canvasHeight;
        if (sx >= sy) {
            float my = sx / sy;
            return new CoverCrop(1f, my, 0f, 0f, true);
        }
        float s = Math.min(sy, sx * MAX_HORIZONTAL_COVER_CROP);
        float mx = s / sx;
        float my = s / sy;
        float tx = canvasWidth * (1f - mx) * 0.5f;
        float ty = canvasHeight * (1f - my) * 0.5f;
        return new CoverCrop(mx, my, tx, ty, my >= 0.999f);
    }
}
