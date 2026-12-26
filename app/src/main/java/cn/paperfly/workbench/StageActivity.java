package cn.paperfly.workbench;

import android.app.Activity;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WindowPlacement;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.ParallelLayout.Axis;
import cn.paperfly.workbench.data.WorkspacePersistence;
import cn.paperfly.workbench.model.MenuPreferences;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.WorkspaceDraft;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceLibrary;
import cn.paperfly.workbench.model.WorkspaceLibrary.PortraitChoice;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Persistent live surfaces share one scene. A swap never restores an OEM freeform task. */
public final class StageActivity extends Activity {
    private static final long INTERACTION_FRAME_GRACE_MS=1200;
    private static final long PORTRAIT_PROBE_INTERVAL_MS=1000;
    private static final long LEGACY_FULLSCREEN_SETTLE_MS=240;
    private static final long LEGACY_FULLSCREEN_REVERSE_SETTLE_MS=720;
    private static final long LEGACY_FULLSCREEN_PREVIEW_GRACE_MS=360;
    private static java.lang.ref.WeakReference<StageActivity> active=new java.lang.ref.WeakReference<>(null);
    static void holdForPin(){StageActivity current=active.get();if(current==null)return;current.externalPicker=true;
        current.main.postDelayed(()->{if(current.imagePicking||current.ending)return;current.externalPicker=false;if(current.paused)current.leave();},1500);}
    static boolean hasRetained(){
        StageActivity current=active.get();
        return current!=null&&!current.ending&&!current.isFinishing();
    }
    static boolean resumeRetained(android.content.Context from){
        if(!hasRetained())return false;
        from.startActivity(new Intent(from,StageActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));return true;
    }
    static void closeForLaunch(){StageActivity current=active.get();if(current!=null&&!current.ending)current.leave();}
    private final PlayerBrightness playerBrightness=new PlayerBrightness();
    private int touchSlop;
    private int[] screenOnDisplays=ScreenOnPolicy.NONE;
    private final IBinder session=new IStageSession.Stub(){
        @Override public void onPlayerBrightness(int display,float value){
            long receivedAt=SystemClock.uptimeMillis();
            main.post(()->{
                if(!ending&&!isDestroyed()&&playerBrightness.update(display,value,receivedAt))
                    syncPlayerBrightness();
            });
        }
        @Override public void onScreenOnRequests(int[] ids){
            main.post(()->{
                if(ending||isDestroyed())return;
                screenOnDisplays=ids==null?ScreenOnPolicy.NONE:ids;
                syncKeepScreenOn();
            });
        }
    };
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService sampler=Executors.newSingleThreadExecutor();
    private final ExecutorService icons=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Set<Integer> stageSurfaceFailures=new HashSet<>();
    private int stageSurfaceGeneration;
    private boolean stageSurfacesParked,stageSurfaceResumePending,stageReclaimPending,stageReclaimRunning,stageBackgroundPrepared;
    private AppWindow deferredStageSelection;
    private Runnable deferredStageSelectionAfter;
    private final CardSession slots=new CardSession();
    private final List<AppWindow> windows=new ArrayList<>();
    private final WindowLoadQueue<LoadRequest> loads=new WindowLoadQueue<>();
    private final Runnable loadTick=this::advanceLoads;
    private boolean restoring;
    private final Runnable bridgeListener=this::connect;
    private IWorkbenchService service;
    private FrameLayout scene;
    private InsetBackdropHost backdropHost;
    private FrameLayout addCard,addBadge;
    private GradientDrawable addCardBackground,addBadgeBackground;
    private View addBadgeIcon;
    private SplitDivider splitDivider;
    private final ParallelSession parallelTiles=new ParallelSession();
    private ParallelDividers parallelDividers;
    private float parallelResizePreview,parallelResizePending;
    private Axis parallelResizeAxis;
    private ParallelLayout.Preset parallelResizePreset;
    private final float[] parallelFractionScratch=new float[Axis.values().length];
    private boolean parallelResizeFramePending;
    private final Choreographer.FrameCallback parallelResizeFrame=time->{
        parallelResizeFramePending=false;
        if(parallelResizeAxis!=null){
            parallelResizePreview=parallelResizePending;
            applyParallelResizePreview();
        }
    };
    private ValueAnimator parallelResizeReturn;
    private WorkspaceCard splitPreview;
    private boolean splitCommitting;
    private boolean parallelResizeCommitting;
    private final SplitResizeMaskPolicy splitResizeMask=new SplitResizeMaskPolicy();
    private SplitResizeOverlay splitResizeOverlay;
    private final Runnable splitResizeRevealTick=this::advanceSplitResizeMaskReveal;
    // Retain the displayed rectangle across a close and its asynchronous canvas commit.
    private boolean liveReflow;
    private final StageCardPose addCardPose=new StageCardPose();
    private final android.graphics.Rect addCardClip=new android.graphics.Rect();
    private boolean addCardClipApplied;
    private Button restoreButton;
    private StageControls.PhoneActionPair sideActions;
    private MenuSlots menuSlots=MenuSlots.DEFAULT;
    private boolean sideSecondaryActionVisible=StageMenuCustomization.isSideSecondaryVisible(MenuSlots.DEFAULT.phoneSideAction,Build.VERSION.SDK_INT);
    private boolean physicalHandoffPending;
    private final boolean physicalSupported = PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT);
    private ParallelDockHandle parallelTools;
    private ParallelWindowControls parallelWindowControls;
    private final int[] controlLocation=new int[2];
    private AppPanel appPanel;
    private android.app.Dialog activeDialog,memoryDialog,stageMenuDialog;
    private boolean stylePreviewing,styleResizeFillPending;
    private WorkspaceStyle styleBeforePreview;
    private LinearLayout memoryRows,powerRows;
    private StageControls toolbar;
    private StageDock dock;
    private DockDragOverlay dockDragOverlay;
    private StageDock.Item activeDockDragItem;
    private DockPopover dockPopover;
    private RailRadialMenu railRadialMenu;
    private AppMetadataReader metadataReader;
    private PortraitLayoutHint portraitHint;
    private SecureWindowBanner secureWindowBanner;
    private ImeCompatBanner imeCompatBanner;
    private Map<String,PortraitChoice> portraitChoices=Collections.emptyMap();
    private Map<String,AppDisplayProfile> displayProfiles=Collections.emptyMap();
    private final Set<String> savingPortraitChoices=new HashSet<>();
    private final Set<String> savingImeCompatPackages=new HashSet<>();
    private boolean portraitProbePending;
    private long lastTouchUpAt;
    private final ActivityProbePolicy activityProbe=new ActivityProbePolicy();
    private final Runnable portraitTick=this::checkPortraitCompatibility;
    private final Runnable checkInputStatusTask=this::checkInputStatus;
    private final java.util.function.Predicate<MotionEvent> dispatchStageTouchRef=this::dispatchStageTouch;
    private final java.util.function.Predicate<MotionEvent> dispatchBackTouchRef=this::dispatchBackTouch;
    private final java.util.function.Predicate<MotionEvent> superDispatchTouchRef=super::dispatchTouchEvent;
    private DockFolderEditor dockFolders;
    private DockCatalog dockCatalog;
    private PackageEvents packageEvents;
    private final CanvasMotionMapper canvasMotion = new CanvasMotionMapper();
    private final StylusInputPolicy.DispatchGuard stylusGuard = new StylusInputPolicy.DispatchGuard();
    private StageTouchGestures touchGestures;private boolean touchGesturesEnabled=true;
    private final RecentEntry dockRecents=new RecentEntry();
    private final List<String> recentDockApps=new ArrayList<>();
    private final DockAutoHide dockVisibility=new DockAutoHide(this::dockVisibilityChanged);
    private View dockReveal;

    private boolean dockShown=true,railDragArmed,railDragDirect,dockDragging,railReordering,railReorderChanged,railMenuHolding;
    private float railMenuHoldX,railMenuHoldY;
    private int railReorderSlot=-1;
    private final Runnable armRailDrag=()->{if(this.trackingRail&&this.touchedSide!=null&&this.railGesture.tap()){openRailRadialMenuFromHold();}};
    private AppWindow movingWindow;
    private WindowPlacement dragOriginal;
    private float dragX,dragY;

    private boolean resizing;
    private final RailActivityPolicy railActivity=new RailActivityPolicy();
    private int railActivityCalls;
    private final StagePresentation presentation=new StagePresentation();
    private final StageFullscreenMotion fullscreenMotion=new StageFullscreenMotion();
    private final android.view.ViewTreeObserver.OnPreDrawListener fullscreenLayout=this::layoutFullscreenFrame;
    private android.graphics.Insets fullscreenInsets=android.graphics.Insets.NONE;
    private boolean applyingFullscreenLayout;
    private String fullscreenContentCard;
    private final StageKeyboard keyboard=new StageKeyboard();
    private final InputFocusGate focusGate=new InputFocusGate();
    private boolean touchForwardedDown;
    private AppWindow parallelFocus;
    private ParallelSelection parallelSelection;
    private record ParallelSelection(AppWindow window,String targetCardId,boolean drop,boolean addedForDrop) {}
    private String parallelDropTarget,parallelDropSourceId,parallelDropLabel,parallelDropDebug="";
    private AppWindow parallelDragWindow;
    private String parallelDragCardId;
    private float parallelDragStartX,parallelDragStartY;
    private StageLayout.Bounds parallelDragOrigin;
    private int parallelInsertPreviewSlot=-1;
    private boolean parallelLayoutChanged;
    private int canvasGeneration;
    private Bundle memoryReport;
    private boolean sampling;
    private int memoryGeneration;
    private final MemorySamplingPolicy memorySampling=new MemorySamplingPolicy();
    private final Runnable memoryTick=this::sampleMemory;
    private final PowerMonitorPolicy powerMonitor=new PowerMonitorPolicy();
    private final Runnable powerTick=this::samplePower;
    private boolean powerSampling,powerOverlayEnabled;
    private PowerOverlayView powerOverlay;
    private RailGesture railGesture;
    private TopRailHandle topRailHandle;
    private int menuCutoutTop;
    private AppWindow touchedSide;
    private boolean trackingRail,touchedAddCard,railDismissReady;
    private final int[] railOrigin=new int[2];
    private float railOffset,gestureOffset,gestureWidth,gestureHeight,gestureWindowLeft,gestureWindowRight,gestureWindowEdgeY;
    private boolean animating,frameMoving;
    private long lastFrameNanos;
    private int animationFrames;
    private final StageMotion.Frame motionFrame=new StageMotion.Frame();
    private final Choreographer.FrameCallback animation=this::animateFrame;
    private final SceneDiagnosticsQueue sceneDiagnostics=BuildConfig.DEBUG
            ?new SceneDiagnosticsQueue(main::post,main::removeCallbacks,()->animating,this::writeSceneDiagnostics):null;
    private int logicalWidth,logicalHeight,density,nextId,pendingSelection=-1,lastSceneWidth,lastSceneHeight;
    private ScreenOnMode screenOnMode=ScreenOnMode.PRIMARY;
    private boolean ending,started,stopped,keepScreenOnApplied,switchingDefinition;
    private AppTarget[] initial;
    private WorkspacePersistence persistence;
    private CanvasBudget canvasBudget=new CanvasBudget();
    private boolean unlimitedCanvasBudgetEnabled;
    private WorkspaceDraft draft;
    private WorkspaceDefinition lastQueuedDraft;
    private MenuPreferences lastQueuedMenuPreferences;
    private cn.paperfly.workbench.model.ParallelLayoutPreferences lastQueuedParallelLayouts;
    private boolean pendingJointParallelCommit;
    private WorkspaceStyle style=WorkspaceStyle.DEFAULT;
    private StageLayout geometry;
    private boolean geometryDockVisible,geometryDockAutoHide;
    private final StageLayout.NormalScene normalScene=new StageLayout.NormalScene();
    private StageLayout normalCanvasGeometry,fullscreenCanvasGeometry;
    private WorkspaceDefinition namingDefinition;
    private int namingCount=-1;
    private final java.util.Map<String,String> cardNames=new java.util.HashMap<>();
    private boolean saveErrorShown,externalPicker,layoutDirty,imagePicking,paused;
    private String pendingAppLockWindowId;
    private final WorkspaceBackground background=new WorkspaceBackground();
    private StageBackGesture backGesture;
    private StageRotationController rotationController;
    private ParallelEdgeGesture parallelEdgeGesture;
    private float parallelEdgeProgress;
    private HostImeLayer imeLayer;
    private HostTouchLayer touchLayer;
    private List<android.graphics.Rect> appliedSceneExclusionRects=Collections.emptyList();
    private final int[] gestureExclusionOrigin=new int[2];
    private long lastDockInteractAt;
    private final StageRefreshRatePolicy refreshRatePolicy=new StageRefreshRatePolicy();
    private float appliedRefreshRate=-1f;
    private long lastRefreshTouchAt;
    private final Runnable relaxRefreshRate=()->syncHostRefreshRate(false);
    private boolean screenOffPaused;
    private ScreenOffPolicy screenOffCycle;
    private android.content.BroadcastReceiver screenOffUnlockReceiver;
    private final Runnable deferredScreenOffHandoff=()->{
        if(stopped&&screenOffPaused&&!ending){
            screenOffPaused=false;
            // A background handoff must not erase the service's temporary screen-off pauses.
            snapshotStageTasks();
        }
    };
    private final java.util.LinkedHashSet<String> pendingPackageChanges=new java.util.LinkedHashSet<>();
    private boolean pendingFullPackageRefresh;
    private int backRequests;
    private String activeDefaultIme="";
    private int activeImeGeneration;
    private int imeBannerDisplay = -1;
    private java.util.Map<String,cn.paperfly.workbench.model.ImeWidthCompatChoice> imeWidthCompatOverrides=Collections.emptyMap();
    private final java.util.Set<String> runtimeOverflowImes=new java.util.HashSet<>();
    private android.database.ContentObserver defaultImeObserver;
    private boolean applyingImeCompatResize,applyingStyleLayout,pendingImeCompatResize;
    private final Runnable flushPendingImeCompat=this::flushPendingImeCompatResize;
    private boolean mirrorDisplaySupported=android.os.Build.VERSION.SDK_INT>=LiveMirrorPolicy.MIN_SDK;
    private int mirrorFailureCount;
    private boolean anyDisplayMirrorActive;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);active=new java.lang.ref.WeakReference<>(this);
        // Keep a focused host for physical-display navigation; live apps retain input ownership.
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        persistence=WorkspacePersistence.get(this);
        railActivity.setSupported(PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT));
        metadataReader=new AppMetadataReader(this);
        rotationController=new StageRotationController(this);
        activeDefaultIme=readDefaultInputMethod();
        android.graphics.Rect bounds=WindowCompat.maximumWindowBounds(this);
        CanvasSize initialSize=CanvasSize.from(bounds.width(),bounds.height(),getResources().getDisplayMetrics().densityDpi);
        logicalWidth=initialSize.width;logicalHeight=initialSize.height;density=initialSize.density;
        touchSlop=android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        railGesture=new RailGesture(touchSlop);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setStatusBarContrastEnforced(false);getWindow().setNavigationBarContrastEnforced(false);
        getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        backdropHost=new InsetBackdropHost(this);
        backdropHost.setOnSceneLayoutSettled(this::onSceneBoundsSettled);
        backdropHost.setOnNormalInsetsChanged(()->{
            normalScene.invalidate();
            if(presentation.immersive()){
                geometry=null;
                scene.post(()->{
                    if(started&&!ending&&presentation.immersive()&&!fullscreenMotion.waitingForLayout())arrange(true);
                });
            }
        });
        scene=backdropHost.scene;scene.setClipChildren(false);
        backdropHost.scene.setMirrorActiveCheck(()->anyDisplayMirrorActive);
        portraitHint=new PortraitLayoutHint(this);
        scene.addView(portraitHint,new FrameLayout.LayoutParams(0,0));
        portraitHint.setTranslationZ(dp(47));
        secureWindowBanner=new SecureWindowBanner(this);
        scene.addView(secureWindowBanner,new FrameLayout.LayoutParams(0,0));
        secureWindowBanner.setTranslationZ(dp(47.5f));
        imeCompatBanner=new ImeCompatBanner(this);
        scene.addView(imeCompatBanner,new FrameLayout.LayoutParams(0,0));
        imeCompatBanner.setTranslationZ(dp(47.25f));
        backdropHost.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                style.backgroundColors()));setContentView(backdropHost);
        imeLayer=new HostImeLayer(this);
        touchLayer=new HostTouchLayer(this,new HostTouchLayer.Target(){
            @Override public boolean dispatchTouch(MotionEvent event){return StageActivity.this.dispatchTouchEvent(event);}
            @Override public boolean dispatchGenericMotion(MotionEvent event){return StageActivity.this.dispatchGenericMotionEvent(event);}
        });
        configureFullscreenWindow();
        WindowCompat.setSystemBarsAppearance(getWindow(),false,false);
        toolbar=new StageControls(this,this::returnHome,this::windowMenu,()->applyAppearance(style,!parallelMode()));
        toolbar.setVisibility(View.INVISIBLE);
        scene.addView(toolbar,new FrameLayout.LayoutParams(dp(190),dp(48),Gravity.TOP));toolbar.setTranslationZ(dp(30));
        sideActions=StageControls.phoneActions(this,this::windowMenu,this::triggerPhoneSideAction,this::editPhoneSideAction);
        sideActions.setVisibility(View.GONE);
        sideActions.setTranslationZ(dp(48));
        scene.addView(sideActions,new FrameLayout.LayoutParams(1,1,Gravity.TOP|edgeGravity(false)));
        topRailHandle=new TopRailHandle(this,this::windowMenu);
        topRailHandle.setVisibility(View.GONE);topRailHandle.setTranslationZ(dp(48));
        scene.addView(topRailHandle,new FrameLayout.LayoutParams(dp(TopRailHandle.TOUCH_WIDTH_DP),dp(TopRailHandle.TOUCH_HEIGHT_DP),Gravity.TOP|Gravity.LEFT));
        powerOverlay=new PowerOverlayView(this,this::showMemory);
        powerOverlay.setVisibility(View.GONE);powerOverlay.setTranslationZ(dp(49));
        scene.addView(powerOverlay,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT));
        addCard=new FrameLayout(this);
        addCardBackground=new GradientDrawable();addCardBackground.setColor(0x9616181d);addCardBackground.setCornerRadius(dp(18));
        addCardBackground.setStroke(Math.max(1,dp(1)),0x44ffffff,dp(6),dp(4));addCard.setBackground(addCardBackground);
        addBadge=new FrameLayout(this);addBadgeBackground=WorkbenchUi.shape(this,0x24ffffff,20);addBadge.setBackground(addBadgeBackground);
        addBadgeIcon=WorkbenchUi.icon(this,WorkbenchIcon.Kind.PLUS,WorkbenchUi.ACCENT);
        addBadge.addView(addBadgeIcon,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        addCard.addView(addBadge,new FrameLayout.LayoutParams(dp(38),dp(38),Gravity.CENTER));
        addCard.setContentDescription("添加应用卡片");addCard.setOnClickListener(v->pickApp());
        addCard.setOnTouchListener((v,e)->{handleRailTouch(null,e,true);return true;});
        addCard.setVisibility(View.INVISIBLE);
        scene.addView(addCard,new FrameLayout.LayoutParams(dp(140),dp(100)));addCard.setTranslationZ(dp(4));
        splitResizeOverlay=new SplitResizeOverlay(this);
        splitResizeOverlay.setOnOpaqueFrameCommitted(this::onSplitResizeMaskOpaqueCommitted);
        scene.addView(splitResizeOverlay,new FrameLayout.LayoutParams(-1,-1));
        splitResizeOverlay.setTranslationZ(dp(46));
        parallelDividers=new ParallelDividers(this,new ParallelDividers.Listener(){
            public boolean begin(Axis axis){return beginParallelResize(axis);}
            public void move(Axis axis,float coordinate){previewParallelResize(axis,coordinate);}
            public void end(boolean commit){finishParallelResize(commit);}
            public void step(Axis axis,int direction){
                if(!resizing&&canResizeParallel()){
                    ParallelLayout current=parallelLayout(false);
                    ParallelLayout.Preset preset=current.preset();
                    if(preset!=null){
                        float next=current.constrainedFraction(axis,presentation.parallelFraction(preset,axis)+direction*.02f);
                        applyParallelFraction(preset,axis,next,true);
                    }
                }
            }
            public void tap(Axis axis,View anchor){
                if(!resizing&&canResizeParallel())showParallelDividerMenu(axis,anchor);
            }
        });
        scene.addView(parallelDividers,new FrameLayout.LayoutParams(-1,-1));parallelDividers.setTranslationZ(dp(48));
        restoreButton=WorkbenchUi.button(this,"菜单",false);restoreButton.setTextSize(12);restoreButton.setContentDescription("显示工作台菜单");
        restoreButton.setBackground(WorkbenchUi.glass(this,22));restoreButton.setPadding(0,0,0,0);
        restoreButton.setStateListAnimator(null);restoreButton.setElevation(dp(40));
        restoreButton.setOnClickListener(v->windowMenu());
        restoreButton.setVisibility(View.GONE);restoreButton.setTranslationZ(dp(60));
        FrameLayout.LayoutParams restoreLayout=new FrameLayout.LayoutParams(dp(64),dp(44),Gravity.BOTTOM|Gravity.LEFT);restoreLayout.bottomMargin=dp(8);restoreLayout.leftMargin=dp(8);scene.addView(restoreButton,restoreLayout);
        parallelTools=new ParallelDockHandle(this,
                ()->setParallelControlsVisible(!presentation.parallelControlsVisible()),
                this::backToStage,()->setParallelControlsVisible(false),this::onParallelHandleMoved);
        parallelTools.setTranslationZ(dp(60));parallelTools.setVisibility(View.GONE);
        FrameLayout.LayoutParams parallelToolsLayout=new FrameLayout.LayoutParams(
                dp(ParallelControlsPresentation.HANDLE_WIDTH_DP),dp(ParallelControlsPresentation.HANDLE_HEIGHT_DP),
                Gravity.TOP|edgeGravity(false));
        scene.addView(parallelTools,parallelToolsLayout);
        parallelWindowControls=new ParallelWindowControls(this,new ParallelWindowControls.Actions(){
            public void menu(String cardId,View anchor){showParallelTileMenu(cardId,anchor);}
            public void dragStart(String cardId,float rawX,float rawY){beginParallelTileDrag(cardId,rawX,rawY);}
            public void dragMove(float rawX,float rawY){moveParallelTileDrag(rawX,rawY);}
            public void dragEnd(float rawX,float rawY,boolean commit){endParallelTileDrag(rawX,rawY,commit);}
        });
        scene.addView(parallelWindowControls,new FrameLayout.LayoutParams(-1,-1));parallelWindowControls.setTranslationZ(dp(49));
        parallelEdgeGesture=new ParallelEdgeGesture(scene,()->setParallelControlsVisible(true),this::previewParallelEdge);
        scene.setOnApplyWindowInsetsListener((v,insets)->{
            positionRestore(insets);
            FrameLayout.LayoutParams margins=(FrameLayout.LayoutParams)v.getLayoutParams();
            parallelWindowControls.setTopCutout(insets.getDisplayCutout(),margins.leftMargin,margins.topMargin);
            return insets;
        });
        scene.setOnTouchListener((v,e)->{
            if(parallelMode()||railHidden())return false;
            AppWindow fallback=null;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                float x=e.getX(),y=e.getY();
                if(horizontalRail()){
                    if(x<railLeft()||x>railRight()||!layout().inHorizontalRail(y,dp(12)))return false;
                }else if((style.railRight?x<scene.getWidth()-railWidth()-dp(20):x>railWidth()+dp(20))||y<railTop()||y>railBottom())return false;
                fallback=sideWindowAt(x,y);
            }
            return handleRailTouch(fallback,e);
        });
        scene.setOnDragListener((v,event)->handleDockDrag(event));
        // The scene already excludes stable system insets. Only actual size changes affect the canvas.
        scene.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol||b-t!=ob-ot){
                if(!started&&draft!=null&&service!=null&&backdropHost.isSceneReady()){relayout();connect();}
                else relayout();
            }
        });
        backGesture=new StageBackGesture(this,scene,this::backFromGesture,()->{for(AppWindow w:windows)w.cancelTouch();},
                ()->ending||resizing||externalPicker,()->stylusGuard.active(SystemClock.uptimeMillis()),
                event->{if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_back_event",event).apply();});
        BridgeState.add(bridgeListener);
        persistence.library(library->{
            if(ending||isFinishing()||isDestroyed())return;
            WorkspaceDefinition definition=library.current;
            portraitChoices=library.portraitChoices;
            displayProfiles=library.displayProfiles;
            imeWidthCompatOverrides=library.imeWidthCompat;
            try{draft=new WorkspaceDraft(definition);}catch(IllegalArgumentException error){configurationFailed(error.getMessage());return;}
            slots.bind(draft);lastQueuedDraft=definition;style=definition.style;initial=draft.targets();
            applyLoadedParallelLayouts(library.parallelLayouts);
            applyLoadedMenuPreferences(library.menuPreferences);
            background.apply(this,backdropHost,style);
            relayout();connect();
        },this::configurationFailed);
        dockCatalog=new DockCatalog(this);dock=new StageDock(this,
                this::windowMenu,
                ()->showParallelLayoutPicker(dock.parallelLayoutAnchor()));
        dockPopover=new DockPopover(backdropHost.scene,()->{updateDockHold();updateSecureWindowBanner();syncDisplayMirrors();});
        railRadialMenu=new RailRadialMenu(backdropHost.scene,()->{applyFrame();updateDockHold();updateSecureWindowBanner();if(!railRadialMenu.isShowing())syncRailActivity();});
        dockFolders=new DockFolderEditor(this,()->draft.snapshot().options,this::updateOptions,
                this::showWorkbenchDialog,this::dockAppLabel,this::recentAppsForPicker);
        dock.setPressChanged(this::updateDockHold);
        dock.setBeforeDrag(dockPopover::dismiss);
        dock.setDragListener(new StageDock.DragListener(){
            @Override public boolean onStart(StageDock.Item item,View anchor,float rawX,float rawY){return beginDockDrag(item,anchor,rawX,rawY);}
            @Override public void onMove(float rawX,float rawY){moveDockDrag(rawX,rawY);}
            @Override public void onEnd(float rawX,float rawY,boolean commit){endDockDrag(rawX,rawY,commit);}
        });
        FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(-2,dock.heightPx(),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        dockParams.bottomMargin=dp(StageLayout.DOCK_INSET_DP)-dockParams.height;
        dockParams.leftMargin=dockParams.rightMargin=dp(24);
        dock.setVisibility(View.INVISIBLE);
        scene.addView(dock,dockParams);dock.setTranslationZ(dp(65));
        dockDragOverlay=new DockDragOverlay(this);
        scene.addView(dockDragOverlay,new FrameLayout.LayoutParams(-1,-1));dockDragOverlay.setTranslationZ(dp(75));
        refreshDock();
        splitDivider=new SplitDivider(this,new SplitDivider.Actions(){
            public void begin(WorkspaceCard card){
                liveReflow=false;
                splitCommitting=splitCommitting&&sameSplitPreview(card);
                splitPreview=card;
                for(AppWindow w:windows)w.cancelTouch();
                focusPicker();refreshDock();
            }
            public void preview(WorkspaceCard card,List<Float> weights){
                splitPreview=card.withSplit(weights,card.axis);
                if(!splitResizeMask.isDragging()){
                    beginSplitResizeMaskDrag(SplitResizeMaskPolicy.affectedSplitWindowIds(card,weights,splitDivider.activeBoundary()));
                }
                arrange(false);
            }
            public void end(WorkspaceCard card,List<Float> weights,boolean commit){
                AppWindow w=primary();WorkspaceCard current=w==null?null:slots.card(w.id);
                if(commit&&current!=null&&current.id.equals(card.id)&&current.weights.equals(card.weights)&&!weights.equals(card.weights)){
                    applySplitRatio(weights,card.axis);
                }else{
                    // A later canceled drag returns to the most recent saved split. It can
                    // still be using the last matched pixels while a static window catches up.
                    if(splitCommitting&&sameSplitPreview(current)){
                        splitPreview=current;
                        finishSplitPreview();
                    }else{
                        splitCommitting=false;splitPreview=null;
                    }
                    arrange(true);
                    finishUncommittedResize();
                    focusCurrent();
                }
                refreshDock();
            }
            public void edit(WorkspaceCard card,int boundary,boolean horizontal,View anchor){splitWindowActions(card,boundary,horizontal,anchor);}
        });
        scene.addView(splitDivider,new FrameLayout.LayoutParams(-1,-1));splitDivider.setTranslationZ(dp(50));splitDivider.setVisibility(View.GONE);
        Button revealDock=WorkbenchUi.button(this,"显示 Dock",false);revealDock.setTextSize(12);revealDock.setPadding(0,0,0,0);revealDock.setMinHeight(0);revealDock.setMinimumHeight(0);revealDock.setIncludeFontPadding(false);dockReveal=revealDock;dockReveal.setOnClickListener(v->dockVisibility.reveal());
        FrameLayout.LayoutParams revealDockParams=new FrameLayout.LayoutParams(dp(112),dp(32),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);revealDockParams.bottomMargin=dp(6);scene.addView(dockReveal,revealDockParams);dockReveal.setTranslationZ(dp(66));dockReveal.setVisibility(View.GONE);
        dock.setOnTouchListener((v,e)->{if(!parallelMode())dockVisibility.interact();return false;});
        touchGestures=new StageTouchGestures(getResources().getDisplayMetrics().density,()->!touchGesturesEnabled||ending||paused||externalPicker||dockPopover.isShowing()||railRadialMenu!=null&&railRadialMenu.isShowing()||activeDialog!=null&&activeDialog.isShowing()||stylusGuard.active(SystemClock.uptimeMillis()),()->{for(AppWindow w:windows)w.cancelTouch();},command->{
            if(command==MultitouchGesture.NEXT)cycleWindow(false);else if(command==MultitouchGesture.PREVIOUS)cycleWindow(true);else if(command==MultitouchGesture.HOME)moveTaskToBack(true);
        });
        packageEvents=new PackageEvents(this,this::packageChanged);StageValidation.attach(this);ParityValidation.attach(this);TabletValidation.attach(this);SplitValidation.attach(this);DockValidation.attach(this);WindowCloseValidation.attach(this);RailMergeValidation.attach(this);
    }
    private void onSceneBoundsSettled(){
        if(ending)return;
        if(!started&&draft!=null&&service!=null&&backdropHost.isSceneReady()){relayout();connect();}
    }
    private void connect(){
        if(ending)return;
        IWorkbenchService connected=BridgeState.service();
        if(connected==null||started&&service.asBinder()!=connected.asBinder()){
            notice("服务已断开 · 返回 App 后重新激活");
            if(started){Toast.makeText(this,"连接已断开，应用已交还系统，请重新激活",Toast.LENGTH_LONG).show();leave();}
            return;
        }
        if(service!=connected){
            focusGate.invalidate();inputStatusVerified=false;
            mirrorDisplaySupported=android.os.Build.VERSION.SDK_INT>=LiveMirrorPolicy.MIN_SDK;
            mirrorFailureCount=0;
            releaseAllDisplayMirrors();
        }
        service=connected;checkInputStatus();
        if(draft==null)return;
        if(!started&&!backdropHost.isSceneReady()){scene.post(this::connect);return;}
        if(!started){started=true;restoring=true;
            lastSceneWidth=scene.getWidth();lastSceneHeight=scene.getHeight();
            if(parallelMode()&&draft!=null)parallelTiles.beginRestore(draft.snapshot().options.parallelVisibleCards);
            try{if(initial!=null)for(AppTarget c:initial)addTarget(c);}finally{restoring=false;parallelTiles.finishRestore();}
            if(parallelMode())syncParallelTiles();
            loadDockRecents();arrange(false);changed();
            if(windows.isEmpty())pickApp();}
        flushPendingImeCompatResize();
    }
    private void addApp(String component){
        addApp(component,0,null);
    }
    private void addApp(String component,String targetCardId){
        addApp(component,0,targetCardId);
    }
    private void addApp(String component,int userId,String targetCardId){
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow w:windows)if(w.userId==userId&&w.packageName.equals(requested.packageName)){selectFromPicker(w,targetCardId);return;}
        if(parallelMode()&&targetCardId==null&&parallelTiles.needsReplacementTarget(component)){
            showParallelSlotPicker(null,component,userId);return;
        }
        AppWindow added=addTarget(requested,!parallelMode(),targetCardId!=null);
        if(added!=null)selectFromPicker(added,targetCardId);
    }
    private void selectFromPicker(AppWindow w,String targetCardId){
        if(parallelMode()){
            WorkspaceCard card=slots.card(w.id);
            if(targetCardId==null&&card!=null&&parallelTiles.needsReplacementTarget(card.id)){
                showParallelSlotPicker(w,null);return;
            }
            // A targeted picker uses the same placement rules as a drop, even with free tiles.
            requestParallelSelection(w,targetCardId,targetCardId!=null);
        }
        else select(w);
    }
    private void showParallelSlotPicker(AppWindow existing,String component){
        showParallelSlotPicker(existing,component,0);
    }
    private void showParallelSlotPicker(AppWindow existing,String component,int userId){
        String incoming=existing!=null?cardName(existing):dockAppLabel(component);
        setParallelControlsVisible(false);
        parallelWindowControls.startSlotPick(incoming,target->{
            previewParallelEdge(0);
            if(existing!=null)selectFromPicker(existing,target);else addApp(component,userId,target);
        },()->previewParallelEdge(0));
        previewParallelEdge(0);
    }
    private AppWindow parallelWindowForCard(String cardId){
        for(AppWindow w:windows){WorkspaceCard c=slots.card(w.id);if(c!=null&&c.id.equals(cardId))return w;}
        return null;
    }
    private void showParallelTileMenu(String cardId,View anchor){
        AppWindow w=parallelWindowForCard(cardId);if(w==null)return;
        String title=cardName(w);
        WorkbenchDialog d=new WorkbenchDialog(this,title,"格位操作",300).anchoredTo(anchor).panelSurface();
        d.row(WorkbenchIcon.Kind.FULLSCREEN,"放大查看","切回工作台并聚焦此应用",false,false,()->{
            slots.select(w.id);applyAppearance(style,false);
        });
        d.row(WorkbenchIcon.Kind.SWITCH_MODE,"替换此格应用","选择新应用放入当前格位",false,false,()->pickApp(cardId));
        if(parallelTiles.size()>=2)d.row(WorkbenchIcon.Kind.LAYOUT_GRID,"切换布局","选择 2 / 3 / 4 窗排列方式",true,false,()->showParallelLayoutPicker(anchor));
        d.row(WorkbenchIcon.Kind.CLOSE,"关闭此窗口","移出该应用，保留其他格位",false,true,()->closeParallelCard(cardId));
        showWorkbenchDialog(d);
    }
    private void beginParallelTileDrag(String cardId,float rawX,float rawY){
        AppWindow w=parallelWindowForCard(cardId);
        if(w==null||!parallelMode()||resizing||scene.getWidth()==0)return;
        for(AppWindow item:windows)item.cancelTouch();
        ParallelLayout geometry=parallelLayout(false);
        StageLayout.Bounds origin=windowTarget(w,geometry);
        if(origin==null)return;
        parallelDragWindow=w;
        parallelDragCardId=cardId;
        parallelDragStartX=rawX;
        parallelDragStartY=rawY;
        parallelDragOrigin=origin;
        parallelDropSourceId=cardId;
        dockDragging=true;
        // A pinned grabber can start a drag while the Dock is already collapsed.
        if(presentation.parallelControlsVisible())setParallelControlsVisible(false);
        else previewParallelEdge(0);
        w.setTranslationZ(dp(52));
        w.setAlpha(.94f);
        moveParallelTileDrag(rawX,rawY);
    }
    private void moveParallelTileDrag(float rawX,float rawY){
        AppWindow w=parallelDragWindow;
        if(w==null||parallelDragOrigin==null)return;
        float scale=.92f;
        float scaledW=parallelDragOrigin.width()*scale,scaledH=parallelDragOrigin.height()*scale;
        float insetX=(parallelDragOrigin.width()-scaledW)/2f,insetY=(parallelDragOrigin.height()-scaledH)/2f;
        float dx=rawX-parallelDragStartX,dy=rawY-parallelDragStartY;
        w.x.snap(parallelDragOrigin.left+insetX+dx);
        w.y.snap(parallelDragOrigin.top+insetY+dy);
        w.width.snap(scaledW);
        w.height.snap(scaledH);
        applyParallelWindowPose(w);
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        String target=parallelDropCardAt(sx,sy);
        if(target!=null&&target.equals(parallelDragCardId))target=null;
        setParallelDropTarget(target);
    }
    private void endParallelTileDrag(float rawX,float rawY,boolean commit){
        AppWindow w=parallelDragWindow;
        String sourceCardId=parallelDragCardId;
        String destination=parallelDropTarget;
        parallelDragWindow=null;
        parallelDragCardId=null;
        parallelDragOrigin=null;
        previewParallelEdge(0);
        parallelDropSourceId=null;
        dockDragging=false;
        activeDockDragItem=null;
        if(dock!=null)dock.setDragHidden(false);
        if(dockDragOverlay!=null)dockDragOverlay.clearImmediate();
        setParallelDropTarget(null);
        if(w!=null)w.setAlpha(1f);
        if(commit&&sourceCardId!=null&&destination!=null&&!destination.equals(sourceCardId)
                &&parallelTiles.place(sourceCardId,destination)){
            syncParallelVisibleToDraft(false);
            liveReflow=true;
            layoutDirty=true;
            relayout(true);
            saveState();
            return;
        }
        arrange(true);
    }
    private List<String> parallelSlotNames(){
        List<String> names=new ArrayList<>();
        for(String cardId:parallelTiles.visibleCardIds()){
            String title=cardId;for(AppWindow w:windows)if(slots.card(w.id).id.equals(cardId)){title=cardName(w);break;}
            names.add(title);
        }
        return names;
    }
    private AppWindow addTarget(AppTarget target){return addTarget(target,false,false);}
    private AppWindow addTarget(AppTarget target,boolean selectAsPrimary,boolean replacingTile){
        String component=target.component;
        ComponentName name=ComponentName.unflattenFromString(component);if(name==null||name.getPackageName().equals(getPackageName()))return null;
        for(AppWindow w:windows)if(w.windowId.equals(target.id)){select(w);return null;}
        PackageManager packages=getPackageManager();
        ActivityInfo info=AppLaunchEntries.find(packages,name);
        String label=info==null?name.getPackageName()+" · 暂不可用":AppLaunchEntries.label(packages,info);
        AppWindow w=new AppWindow(nextId++,target,label,info);windows.add(w);draft.addInstance(target);slots.add(w.id,target);
        if(selectAsPrimary&&!parallelMode())slots.select(w.id);
        if(parallelMode()){
            parallelTiles.sync(slots.activeCardIds(),replacingTile?slots.card(w.id).id:null);
            layoutDirty=true;
        }
        w.available=info!=null||target.userId!=0;
        resizeSurface(w,false,presentation.workspaceFullscreen());
        scene.addView(w,new FrameLayout.LayoutParams(w.canvasWidth,w.canvasHeight));
        scene.addView(w.badge,new FrameLayout.LayoutParams(dp(30),dp(30)));
        scene.addView(w.chrome,new FrameLayout.LayoutParams(1,1));
        if(info!=null){
            int generation=w.metadataGeneration;
            icons.execute(()->{
                Drawable icon=loadAppIcon(info);
                main.post(()->{if(!ending&&!w.removed&&generation==w.metadataGeneration&&icon!=null){
                    w.badge.icon.setImageDrawable(icon);w.cover.icon(icon);refreshDock();
                }});
            });
        }
        if(!restoring){arrange(true);changed();}
        return w;
    }
    private final class AppWindow extends FrameLayout implements TextureView.SurfaceTextureListener {
        final int id,userId;final String component,windowId,packageName;String name;final boolean additionalInstance;TextureView texture;LiveDisplayMirror mirror;final StageLoadingView cover;final RailAppBadge badge;final WindowChrome chrome;
        SurfaceTexture activeSurface;
        int canvasWidth=logicalWidth,canvasHeight=logicalHeight,canvasDensity=density;
        int bufferEdge,plannedBufferEdge,canvasRevision;
        boolean qualityChosen,nativePixels;
        final PortraitCompatibility.Window portraitLayout=new PortraitCompatibility.Window();
        final SecureWindowPolicy.Tracker secureWindow=new SecureWindowPolicy.Tracker();
        AppCapabilitySignals capabilitySignals;
        AppDisplayProfile displayProfile=AppDisplayProfile.DEFAULT;
        ViewportPlanner.Shape plannedShape=ViewportPlanner.Shape.FULL_PANE;
        AppCapabilityProfiler.Tier appTier=AppCapabilityProfiler.Tier.UNIVERSAL_ADAPTIVE;
        PortraitChoice portraitChoice;
        long portraitProbedAt;
        int portraitInputGeneration;
        boolean portraitSourceValid,portraitChoiceChanged,explicitDensityChange,portraitCanvas,portraitFullscreenHintDismissed;
        boolean plannedIgnoreRestrictions,openedIgnoreRestrictions,expandHintDismissed;
        boolean portraitImeKnown,portraitImeVisible;
        final WindowCanvasPolicy.ImeResize imeResize=new WindowCanvasPolicy.ImeResize();
        int imeDisplayWidth,imeDisplayHeight,imeDisplayDensity;
        int requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        CanvasSize requestedCanvas;
        CanvasUpdate inputResize;
        // The IME's scale guard and its reminder both use the original, unscaled pane.
        CanvasSize phonePaneBase,requestedPhonePaneBase;
        boolean fullscreenCanvasFailed,canvasStale,canvasImeAligned,requestedImeAligned,canvasImeHeightClamped,requestedImeHeightClamped,pendingPhysicalReturn;
        ImageView fullscreenPreview;
        CanvasUpdate fullscreenPreviewUpdate;
        long fullscreenPreviewAfter;
        RailFramePreview railPreview;
        final RailActivityPolicy.PreviewGate railPreviewGate=new RailActivityPolicy.PreviewGate();
        final RailActivityPolicy.WakeGate wakeGate=new RailActivityPolicy.WakeGate();
        PreviewCopy<Surface,Bitmap> wakePixelProbe;
        boolean railPreviewClearPosted,wakeCoverShown,frameTimedOut;
        int earlyFrameRecoveryGeneration;
        final CanvasCommitQueue canvasCommits=new CanvasCommitQueue();
        final RailActivityPolicy.FrameGate pauseFrameGate=new RailActivityPolicy.FrameGate();
        final RailActivityPolicy.EscapeGuard pauseEscapeGuard=new RailActivityPolicy.EscapeGuard();
        final StageMotion x=new StageMotion(0),y=new StageMotion(0),width=new StageMotion(0),height=new StageMotion(0),sweep=new StageMotion(0),sweepY=new StageMotion(0),tilt=new StageMotion(0);
        final float[] badgeAnchor=new float[2];
        final StageCardPose pose=new StageCardPose();
        final StageRefreshRatePolicy.FrameSample refreshSample;
        void resetFrameCount(){
            frames=0;
            refreshSample.reset();
        }
        final android.graphics.Rect cachedClip=new android.graphics.Rect();
        final android.graphics.Path outlinePath=new android.graphics.Path();
        final android.graphics.Matrix contentCropMatrix=new android.graphics.Matrix();
        final android.graphics.Matrix inverseCropMatrix=new android.graphics.Matrix();
        float cropScaleX=1f,cropScaleY=1f,cropTranslateX=0f,cropTranslateY=0f;
        boolean cropApplied,cropOpaque=true,textureOpaque=true,postReclaimPending,sawDeferredZeroTimestampFrame;
        long minValidFrameNanos,lastFrameTimestampNanos,postReclaimFrameAfterNanos;
        int backingProtectionGeneration;
        final boolean supportsPlayerBrightness;
        int display=-1,pendingCloseDisplay=-1,frames,metadataGeneration,outlineWidth,outlineHeight;float outlineRadiusX=-1f,outlineRadiusY=-1f;boolean outlineUsedPath,clipApplied,available=true,requested,launchAuthorized,ready,touching,removed,failed,emptyReleaseOnly,closing,retrying,railDragging,activityPaused,parallelHidden,reflowAfterOpen;MotionEvent lastTouch;long lastTouchSnapshotAt;
        void syncTextureOpacity(){
            if(texture==null)return;
            boolean coverVisible=cover!=null&&cover.getVisibility()==View.VISIBLE;
            boolean desired=StageReenterPolicy.shouldUseOpaqueTexture(
                    cropOpaque,ready,frames,coverVisible,
                    stageBackgroundPrepared||stageSurfacesParked,
                    stageReclaimPending||stageReclaimRunning||stageSurfaceResumePending,
                    postReclaimPending,wakeGate.pending());
            if(textureOpaque!=desired){
                textureOpaque=desired;
                texture.setOpaque(desired);
            }
        }
        void finishReclaimFrame(boolean verified){
            postReclaimPending=false;postReclaimFrameAfterNanos=0L;backingProtectionGeneration++;
            if(pendingPhysicalReturn){
                if(verified)main.post(()->settlePhysicalReturn(this));
                else pendingPhysicalReturn=false;
            }
            main.post(()->syncDisplayMirror(this));
        }
        void markPostReclaimPending(long frameAfterNanos){
            if(activityPaused||removed||closing){pendingPhysicalReturn=false;return;}
            if(StageReenterPolicy.shouldClearPostReclaimOnFrame(true,lastFrameTimestampNanos,frameAfterNanos)){
                finishReclaimFrame(true);
                syncTextureOpacity();
                return;
            }
            postReclaimPending=true;
            postReclaimFrameAfterNanos=frameAfterNanos;
            int generation=++backingProtectionGeneration;
            syncTextureOpacity();
            main.postDelayed(()->{
                if(ending||removed||generation!=backingProtectionGeneration)return;
                finishReclaimFrame(false);
                syncTextureOpacity();
            },StageReenterPolicy.POST_RECLAIM_OPAQUE_FALLBACK_MS);
        }
        final StageLayout.CoverCrop cropScratch=new StageLayout.CoverCrop();
        void syncContentCrop(boolean allowCrop,float targetWidth,float targetHeight){
            if(allowCrop){
                StageLayout.computeCoverCrop(targetWidth,targetHeight,canvasWidth,canvasHeight,cropScratch);
            }else{
                cropScratch.setIdentity();
            }
            if(cropScratch.isIdentity()){
                if(cropApplied){
                    cropApplied=false;cropScaleX=1f;cropScaleY=1f;cropTranslateX=0f;cropTranslateY=0f;
                    inverseCropMatrix.reset();
                    if(!cropOpaque){cropOpaque=true;syncTextureOpacity();}
                    texture.setTransform(null);
                    applyRailPreviewCrop();
                }
                return;
            }
            if(cropApplied&&cropOpaque==cropScratch.opaque
                    &&Math.abs(cropScaleX-cropScratch.scaleX)<=.002f
                    &&Math.abs(cropScaleY-cropScratch.scaleY)<=.002f
                    &&Math.abs(cropTranslateX-cropScratch.translateX)<=.5f
                    &&Math.abs(cropTranslateY-cropScratch.translateY)<=.5f){
                applyRailPreviewCrop();
                return;
            }
            cropApplied=true;cropScaleX=cropScratch.scaleX;cropScaleY=cropScratch.scaleY;
            cropTranslateX=cropScratch.translateX;cropTranslateY=cropScratch.translateY;
            if(cropOpaque!=cropScratch.opaque){cropOpaque=cropScratch.opaque;syncTextureOpacity();}
            contentCropMatrix.setScale(cropScaleX,cropScaleY);
            contentCropMatrix.postTranslate(cropTranslateX,cropTranslateY);
            if(!contentCropMatrix.invert(inverseCropMatrix))inverseCropMatrix.reset();
            texture.setTransform(contentCropMatrix);
            applyRailPreviewCrop();
        }
        void applyRailPreviewCrop(){
            if(railPreview==null)return;
            railPreview.setPivotX(0f);railPreview.setPivotY(0f);
            railPreview.setScaleX(cropScaleX);railPreview.setScaleY(cropScaleY);
            railPreview.setTranslationX(cropTranslateX);railPreview.setTranslationY(cropTranslateY);
        }
        void syncClipBounds(boolean active,int left,int top,int right,int bottom){
            if(!active){
                if(clipApplied){clipApplied=false;setClipBounds(null);}
                return;
            }
            if(clipApplied&&cachedClip.left==left&&cachedClip.top==top&&cachedClip.right==right&&cachedClip.bottom==bottom)return;
            cachedClip.set(left,top,right,bottom);
            clipApplied=true;
            setClipBounds(cachedClip);
        }
        float effectiveCornerRadiusPx(){
            boolean primaryCard=slots.primaryCard(id);
            float radius=dp(StagePresentation.cardCornerRadiusDp(
                    parallelMode(),presentation.immersive(),primaryCard,portraitImeVisible&&bufferEdge==0));
            if(!primaryCard&&!parallelMode()){
                float shownMin=Math.min(canvasWidth*Math.max(.05f,getScaleX()),canvasHeight*Math.max(.05f,getScaleY()));
                radius=Math.min(radius,shownMin*.28f);
            }
            return radius;
        }
        float effectiveOutlineRadiusX(){
            return Math.min(canvasWidth*.5f,effectiveCornerRadiusPx()/Math.max(.05f,getScaleX()));
        }
        float effectiveOutlineRadiusY(){
            return Math.min(canvasHeight*.5f,effectiveCornerRadiusPx()/Math.max(.05f,getScaleY()));
        }
        boolean shouldUseAnisotropicOutlinePath(float rx,float ry){
            if(frameMoving||animating||railDragging||trackingRail
                    ||parallelResizeAxis!=null||(splitDivider!=null&&splitDivider.resizing()))return false;
            float max=Math.max(rx,ry);
            return max>0f&&Math.abs(rx-ry)>max*.05f;
        }
        void syncOutline(){
            float rx=effectiveOutlineRadiusX(),ry=effectiveOutlineRadiusY();
            boolean usePath=shouldUseAnisotropicOutlinePath(rx,ry);
            float storedX=usePath?rx:(float)Math.sqrt(rx*ry);
            float storedY=usePath?ry:storedX;
            float tolerance=usePath?.5f:1f;
            if(outlineWidth==canvasWidth&&outlineHeight==canvasHeight&&outlineUsedPath==usePath
                    &&Math.abs(outlineRadiusX-storedX)<=tolerance&&Math.abs(outlineRadiusY-storedY)<=tolerance)return;
            outlineWidth=canvasWidth;outlineHeight=canvasHeight;outlineUsedPath=usePath;
            outlineRadiusX=storedX;outlineRadiusY=storedY;
            invalidateOutline();
        }
        AppWindow(int id,AppTarget target,String name,ActivityInfo resolvedInfo){
            super(StageActivity.this);this.id=id;this.userId=target.userId;this.component=target.component;this.windowId=target.id;this.additionalInstance=target.additionalInstance();this.name=name+(userId!=0?" · 分身":"")+(additionalInstance?" · 新窗口":"");
            packageName=target.packageName;
            supportsPlayerBrightness=PlayerBrightness.supported(android.os.Build.VERSION.SDK_INT,packageName);
            refreshSample=new StageRefreshRatePolicy.FrameSample(packageName);
            capabilitySignals=metadataReader.read(component,userId,resolvedInfo);
            displayProfile=displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
            portraitChoice=displayProfile.toPortraitChoice();
            setPivotX(0);setPivotY(0);setClipToOutline(true);setBackgroundColor(Color.rgb(39,48,61));
            setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){
                float rx=effectiveOutlineRadiusX(),ry=effectiveOutlineRadiusY();
                if(!shouldUseAnisotropicOutlinePath(rx,ry)){
                    o.setRoundRect(0,0,canvasWidth,canvasHeight,(float)Math.sqrt(rx*ry));
                }else{
                    outlinePath.rewind();
                    outlinePath.addRoundRect(0f,0f,canvasWidth,canvasHeight,rx,ry,android.graphics.Path.Direction.CW);
                    WindowCompat.setOutlinePath(o,outlinePath,canvasWidth,canvasHeight,rx,ry);
                }
                o.setAlpha(0f);}});
            texture=new TextureView(StageActivity.this);texture.setOpaque(false);textureOpaque=false;texture.setSurfaceTextureListener(this);
            addView(texture,new FrameLayout.LayoutParams(-1,-1));
            cover=new StageLoadingView(StageActivity.this,name);addView(cover,new FrameLayout.LayoutParams(-1,-1));
            badge=new RailAppBadge(StageActivity.this);badge.describe(name,1);badge.setOnClickListener(v->selectTappedWindow(this,null));badge.setOnTouchListener((v,e)->handleRailTouch(this,e));
            badge.setOnContextClickListener(v->showRailRadialMenu(this));
            chrome=new WindowChrome(StageActivity.this,name,new WindowChrome.Actions(){
                public void focus(){select(AppWindow.this);}public void close(){remove(AppWindow.this);}
                public void drag(MotionEvent event,boolean resize){dragWindow(AppWindow.this,event,resize);}
            });chrome.setVisibility(View.GONE);
            setOnGenericMotionListener((v,e)->genericMotion(AppWindow.this,e));
            setOnHoverListener((v,e)->genericMotion(AppWindow.this,e));
            setContentDescription("应用窗口："+name);setOnClickListener(v->selectTappedWindow(this,null));setOnTouchListener((v,event)->handleTouch(this,event));
            setOnContextClickListener(v->!parallelMode()&&!slots.primaryCard(id)&&!railHidden()&&showRailRadialMenu(this));
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            return super.dispatchTouchEvent(e);
        }
        LoadRequest load;
        @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int width,int height){
            activeSurface=st;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;
            syncTextureOpacity();
            st.setDefaultBufferSize(bufferEdge>0?bufferEdge:canvasWidth,bufferEdge>0?bufferEdge:canvasHeight);if(service==null||ending)return;
            if(load!=null){loads.cancel(load,android.os.SystemClock.uptimeMillis());load=null;}
            boolean autoLoad=shouldAutoLoad(this);
            if(!autoLoad){
                cover.showStatus(RailLazyLoadPolicy.waitingStatus(available,false));
                return;
            }
            launchAuthorized=true;
            load=new LoadRequest(this,st);loads.add(load);
            if(slots.primary()==id||pendingSelection==id||parallelSelection!=null&&parallelSelection.window()==this)loads.prioritize(load);
            cover.showStatus(RailLazyLoadPolicy.waitingStatus(available,true));scheduleLoads();
        }
        void cancelWakeProbe(){
            if(wakePixelProbe!=null){wakePixelProbe.cancel();wakePixelProbe=null;}
        }
        void resetWakeState(){
            cancelWakeProbe();
            wakeGate.reset();
        }
        boolean canPresentWakeFrame(){
            return ready&&frames>0&&activeSurface!=null&&requestedCanvas==null
                    &&!removed&&!closing&&!ending&&!switchingDefinition&&!paused&&!stopped
                    &&!stageSurfaceBlocksInput(this)&&!railActivity.isPaused(display);
        }
        void beginWakeTransition(long frameAfterNanos,int preWakeFrames,boolean showCoverIfNoPreview){
            if(removed||closing||ending||!ready||activeSurface==null)return;
            if(StageReenterPolicy.isVerifiedPostThresholdFrame(lastFrameTimestampNanos,frameAfterNanos)){
                resetWakeState();
                if(wakeCoverShown){wakeCoverShown=false;showFrame();}
                if(railPreview!=null)awaitRailFrame(frameAfterNanos);
                syncTextureOpacity();
                syncDisplayMirror(this);
                return;
            }
            cancelWakeProbe();
            int ticket=wakeGate.begin(frameAfterNanos,preWakeFrames);
            if(railPreview!=null){
                awaitRailFrame(frameAfterNanos);
            }else if(showCoverIfNoPreview&&cover.getVisibility()!=View.VISIBLE){
                wakeCoverShown=true;
                cover.showStatus("正在恢复画面");
            }
            syncTextureOpacity();
            syncDisplayMirror(this);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.onSoftGrace(ticket))return;
                completeWakeIfReady();
            },RailActivityPolicy.WakeGate.SOFT_GRACE_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldRecover(ticket,frames))return;
                recoverWindowFrame(AppWindow.this,false);
            },RailActivityPolicy.WakeGate.RECOVERY_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldShowStallCover(ticket,frames))return;
                // Protected/DRM surfaces cannot be sampled by PixelCopy; release gracefully after
                // recovery had a chance so a static protected window is never trapped behind cover.
                if(SecureWindowPolicy.isProtected(secureWindow.kind())
                        &&wakeGate.completeStaticFallback(ticket,canPresentWakeFrame())){
                    finishWakeVisuals();
                    return;
                }
                if(railPreview!=null)clearRailFrame();
                if(cover.getVisibility()!=View.VISIBLE){
                    wakeCoverShown=true;
                    cover.showStatus("正在恢复画面");
                }
                syncTextureOpacity();
                syncDisplayMirror(AppWindow.this);
            },RailActivityPolicy.WakeGate.STALL_COVER_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldOfferRetry(ticket,frames))return;
                if(railPreview!=null)clearRailFrame();
                wakeCoverShown=true;
                cover.showStatus("画面未响应 · 点按重试");
                syncTextureOpacity();
                syncDisplayMirror(AppWindow.this);
            },RailActivityPolicy.WakeGate.RETRY_READY_MS);
        }
        void maybeProbeStaticWake(){
            if(!wakeGate.softExpired()||wakePixelProbe!=null
                    ||SecureWindowPolicy.isProtected(secureWindow.kind())
                    ||activeSurface==null||!canPresentWakeFrame())return;
            int ticket=wakeGate.generation();
            // Zero post-wake frame callbacks arrived. Probe the TextureView asynchronously
            // (16x16 GPU PixelCopy off main thread) to distinguish a healthy static app
            // whose buffer stayed intact from a cleared/blank VirtualDisplay.
            wakePixelProbe=RailFramePreview.probeReadable(activeSurface,main,icons,readable->{
                wakePixelProbe=null;
                if(ending||removed||closing||wakeGate.generation()!=ticket)return;
                if(readable&&wakeGate.completeStaticFallback(ticket,canPresentWakeFrame())){
                    finishWakeVisuals();
                }
            });
        }
        void completeWakeIfReady(){
            if(!wakeGate.pending())return;
            if(!wakeGate.tryComplete(lastFrameTimestampNanos,frames,canPresentWakeFrame())){
                maybeProbeStaticWake();
                return;
            }
            finishWakeVisuals();
        }
        void finishWakeVisuals(){
            cancelWakeProbe();
            if(wakeCoverShown)wakeCoverShown=false;
            if(railPreview!=null){
                if(railPreviewGate.waiting())revealRailFrame();
                else clearRailFrame();
            }
            showFrame();
            syncDisplayMirror(this);
            main.post(StageActivity.this::syncRailActivity);
        }
        void showFrame(){
            if(railPreview!=null)revealRailFrame();
            boolean loadInFlight=load!=null&&!load.opened;
            boolean surfaceFailed=!stageSurfaceFailures.isEmpty()&&stageSurfaceFailures.contains(display);
            if(StageReenterPolicy.canRevealCover(cover.getVisibility()==View.VISIBLE,ready,loadInFlight,
                    frames,resizing,requestedCanvas!=null,surfaceFailed,wakeGate.pending())){
                cover.reveal(()->{syncTextureOpacity();syncDisplayMirror(AppWindow.this);});
            }
            syncTextureOpacity();
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture st){
            if(st!=activeSurface)return;
            long timestamp=st.getTimestamp();
            if(StageReenterPolicy.isDeferredZeroTimestampFrame(requested,display,timestamp,minValidFrameNanos)){
                sawDeferredZeroTimestampFrame=true;
                return;
            }
            if(!StageReenterPolicy.acceptsFrame(requested,display,timestamp,minValidFrameNanos))return;
            sawDeferredZeroTimestampFrame=false;
            lastFrameTimestampNanos=timestamp;
            if(StageReenterPolicy.shouldClearPostReclaimOnFrame(postReclaimPending,timestamp,postReclaimFrameAfterNanos)){
                finishReclaimFrame(true);
                syncTextureOpacity();
            }
            if(load!=null&&!load.opened){
                frames=Math.max(frames,1);
                return;
            }
            if(ready&&minValidFrameNanos!=0L)minValidFrameNanos=0L;
            frames++;
            frameTimedOut=false;
            if(wakeGate.pending())completeWakeIfReady();
            backdropHost.scene.invalidateFolderBackdrop();
            if(refreshRatePolicy.maxRefreshRate()>0f&&(frames&7)==0&&!paused&&!stopped&&!ending){
                boolean eligible=ready&&!activityPaused&&!removed&&!closing&&refreshSample.visible();
                if(refreshRatePolicy.observeFrames(refreshSample,SystemClock.uptimeMillis(),frames,eligible))
                    syncHostRefreshRate(false);
            }
            boolean pauseFrameArrived=pauseFrameGate.onFrame(frames);
            commitCanvasFrame(timestamp);
            revealFullscreenFrame(timestamp);
            if(frames==1){
                android.util.Log.i("WorkbenchLoad","FRAME id="+id+" "+component);
                syncDisplayMirror(this);
                if(!paused&&!stopped&&!ending){
                    main.removeCallbacks(portraitTick);
                    main.postDelayed(portraitTick,PORTRAIT_PROBE_INTERVAL_MS);
                }
            }
            if(load!=null){
                loads.frame(load,android.os.SystemClock.uptimeMillis());
                if(ready)load=null;
                scheduleLoads();
            }
            showFrame();
            if(frames==1||pauseFrameArrived){
                // TextureView delivers this callback while drawing. Capture afterwards.
                main.post(StageActivity.this::syncRailActivity);
            }else if(activityPaused&&!isWindowKeptActive(AppWindow.this)&&!slots.primaryCard(id)
                    &&!railPreviewGate.held()&&railActivityCalls==0&&!paused&&!stopped&&!ending
                    &&display>0&&pauseEscapeGuard.onFrame(android.os.SystemClock.uptimeMillis())){
                main.post(()->reapplyPausedRailWindow(AppWindow.this));
            }
        }
        boolean retainRailFrame(){
            deactivateMirror();
            resetWakeState();
            if(railPreview!=null){
                // Invalidate even a posted clear if a replacement capture fails.
                boolean reuse=!railPreviewClearPosted;
                railPreviewGate.reset();
                railPreviewClearPosted=false;
                if(reuse)return true;
            }
            RailFramePreview frame=takePreparedFrame(this);
            if(frame==null)frame=RailFramePreview.capture(texture,canvasWidth,canvasHeight);
            if(frame==null){
                android.util.Log.w("WorkbenchScene","RAIL_PREVIEW_UNAVAILABLE id="+id+" display="+display+" pkg="+packageName);
                return false;
            }
            clearRailFrame();
            railPreview=frame;
            addView(frame,indexOfChild(cover),new FrameLayout.LayoutParams(-1,-1));
            applyRailPreviewCrop();
            return true;
        }
        void awaitRailFrame(long frameAfter){
            if(railPreview==null)return;
            railPreviewClearPosted=false;
            int ticket=railPreviewGate.await(frameAfter);
            revealRailFrame();
            // Even an immediately posted clear can be overtaken by a resize or pause.
            main.postDelayed(()->{
                if(railPreviewGate.expire(ticket))revealRailFrame();
            },RailActivityPolicy.PreviewGate.GRACE_MS);
        }
        void resumeRailFrameForResize(long frameAfter){
            if(railPreview==null)return;
            // A temporary wake can submit a cleared buffer while the app changes orientation.
            // Keep the frame the user last saw if the card will return to its paused state.
            if(!isWindowKeptActive(AppWindow.this)&&!slots.primaryCard(id)){
                railPreviewClearPosted=false;
                railPreviewGate.holdForResize(frameAfter);
            }else awaitRailFrame(frameAfter);
        }
        boolean canRevealRailFrame(int ticket){
            return !wakeGate.pending()&&railPreviewGate.canReveal(ticket,lastFrameTimestampNanos,
                    ready&&frames>0&&activeSurface!=null&&requestedCanvas==null
                    &&!removed&&!closing&&!ending&&!switchingDefinition&&!paused&&!stopped)
                    &&!stageSurfaceBlocksInput(this)&&!railActivity.isPaused(display);
        }
        void revealRailFrame(){
            if(!railPreviewGate.waiting()||railPreviewClearPosted)return;
            int ticket=railPreviewGate.generation();
            if(!canRevealRailFrame(ticket))return;
            railPreviewClearPosted=true;
            // Texture callbacks run inside dispatchDraw. Recheck after layout/lifecycle changes.
            main.post(()->{
                if(railPreviewGate.generation()!=ticket)return;
                railPreviewClearPosted=false;
                if(canRevealRailFrame(ticket))clearRailFrame();
            });
        }
        void clearRailFrame(){
            railPreviewGate.reset();
            railPreviewClearPosted=false;
            boolean hadPreview=railPreview!=null;
            if(hadPreview)removeView(railPreview);
            railPreview=null;
            if(hadPreview&&!removed&&!ending)syncDisplayMirror(this);
        }
        void retainFullscreenFrame(CanvasUpdate update){
            deactivateMirror();
            if(fullscreenPreview==null&&frames>0&&texture.isAvailable()){
                float scale=Math.min(1f,960f/Math.max(canvasWidth,canvasHeight));
                Bitmap image=texture.getBitmap(Math.max(1,Math.round(canvasWidth*scale)),Math.max(1,Math.round(canvasHeight*scale)));
                if(image!=null){
                    fullscreenPreview=new ImageView(StageActivity.this);
                    fullscreenPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    fullscreenPreview.setBackgroundColor(Color.rgb(39,48,61));
                    fullscreenPreview.setImageBitmap(image);
                    addView(fullscreenPreview,1,new FrameLayout.LayoutParams(-1,-1));
                }
            }
            if(fullscreenPreview!=null){fullscreenPreviewUpdate=update;fullscreenPreviewAfter=0;}
        }
        void revealFullscreenFrame(){
            if(fullscreenPreviewUpdate!=null&&fullscreenPreviewAfter>0&&activeSurface!=null)
                revealFullscreenFrame(activeSurface.getTimestamp());
        }
        void revealFullscreenFrame(long timestamp){
            if(fullscreenPreviewUpdate!=null&&requestedCanvas!=fullscreenPreviewUpdate.size&&activeSurface!=null
                    &&fullscreenPreviewAfter>0&&timestamp>=fullscreenPreviewAfter)postClearFullscreenPreview();
        }
        void postClearFullscreenPreview(){
            CanvasUpdate update=fullscreenPreviewUpdate;
            if(update==null)return;
            fullscreenPreviewAfter=0;
            // TextureView delivers its frame callback while its parent is drawing its children.
            main.post(()->{if(fullscreenPreviewUpdate==update)clearFullscreenPreview();});
        }
        void clearFullscreenPreview(){
            if(fullscreenPreview==null)return;
            removeView(fullscreenPreview);
            fullscreenPreview.setImageDrawable(null);
            fullscreenPreview=null;fullscreenPreviewUpdate=null;
            if(!ending&&!removed){updateSplitDivider();syncRailActivity();syncDisplayMirror(this);}
        }
        void commitCanvasFrame(){
            if(!canvasCommits.isEmpty()&&activeSurface!=null)commitCanvasFrame(activeSurface.getTimestamp());
        }
        void commitCanvasFrame(long timestamp){
            if(canvasCommits.isEmpty()||activeSurface==null||frames==0||removed||ending||fullscreenMotion.waitingForLayout())return;
            CanvasSize size=canvasCommits.ready(timestamp);if(size==null)return;
            cancelTouch();
            layoutCanvas(size);
            if(requestedCanvas==size)requestedCanvas=null;
            if(inputResize!=null&&inputResize.awaitFrame&&inputResize.size==size)inputResize=null;
            // Retarget from the current pane as matching pixels and canvas dimensions arrive.
            boolean dragging=splitDivider.dragging()||parallelDividers.dragging();
            arrange(!dragging&&!paused&&!stopped);
            if(!dragging)applyFrame();
            showFrame();finishSplitPreview();
            onSplitResizeMaskWindowSettled(windowId);
            main.post(StageActivity.this::syncRailActivity);
        }
        void layoutCanvas(CanvasSize size){
            applyCanvasSize(size);
            if(bufferEdge==0)measure(View.MeasureSpec.makeMeasureSpec(canvasWidth,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(canvasHeight,View.MeasureSpec.EXACTLY));
            layout(getLeft(),getTop(),getLeft()+canvasWidth,getTop()+canvasHeight);
        }
        void applyCanvasSize(CanvasSize size){
            if(requestedCanvas==size){
                phonePaneBase=requestedPhonePaneBase;
                canvasImeAligned=requestedImeAligned;
                canvasImeHeightClamped=requestedImeHeightClamped;
            }
            fullscreenCanvasFailed=false;
            canvasWidth=size.width;canvasHeight=size.height;canvasDensity=size.density;
            portraitCanvas=size.portraitCompatibility;
            setLayoutParams(new FrameLayout.LayoutParams(canvasWidth,canvasHeight));sizeRenderTarget();
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){}
        void sizeRenderTarget(){
            FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)texture.getLayoutParams();
            int edge=bufferEdge>0?bufferEdge:FrameLayout.LayoutParams.MATCH_PARENT;
            if(params.width!=edge||params.height!=edge)texture.setLayoutParams(new FrameLayout.LayoutParams(edge,edge));
            SurfaceTexture surface=texture.getSurfaceTexture();
            if(surface!=null)surface.setDefaultBufferSize(bufferEdge>0?bufferEdge:canvasWidth,bufferEdge>0?bufferEdge:canvasHeight);
        }
        void deactivateMirror(){if(mirror!=null)mirror.deactivate();}
        void releaseMirror(){if(mirror!=null)mirror.releaseControl();}
        void destroyMirror(){if(mirror!=null){mirror.destroy();mirror=null;}}
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){if(st==activeSurface){discardPreparedFrame(this);pendingPhysicalReturn=false;releaseMirror();if(load!=null){loads.cancel(load,android.os.SystemClock.uptimeMillis());load=null;}activeSurface=null;syncKeepScreenOn();postClearFullscreenPreview();android.util.Log.i("WorkbenchScene","SURFACE_DESTROY "+name);cancelTouch();ready=false;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;cover.showStatus("正在接续");syncTextureOpacity();}return true;}
        void renewRenderTarget(){
            discardPreparedFrame(this);
            // Some OEMs leave an off-screen consumer with a stale queue after canvas resize.
            // Replace only its render target, keeping the app task and display alive.
            pendingPhysicalReturn=false;releaseMirror();
            cancelTouch();ready=false;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;activeSurface=null;cover.showStatus("正在接续");
            removeView(texture);texture=new TextureView(StageActivity.this);texture.setOpaque(false);textureOpaque=false;texture.setSurfaceTextureListener(this);
            addView(texture,0,new FrameLayout.LayoutParams(bufferEdge>0?bufferEdge:-1,bufferEdge>0?bufferEdge:-1));
        }
        void cancelTouch(){
            if(supportsPlayerBrightness)playerBrightness.cancel(display);
            if(touching&&lastTouch!=null){
                MotionEvent cancel=obtainCancelEvent(lastTouch);
                if(cancel!=null){forwardVerified(this,cancel);cancel.recycle();}
            }
            finishTouch();
        }
        void finishTouch(){
            touching=false;
            stylusGuard.finish(id);
            lastTouchSnapshotAt=0;
            if(lastTouch!=null){lastTouch.recycle();lastTouch=null;}
        }
    }
    private final class LoadRequest {
        final AppWindow window;final SurfaceTexture texture;int metadataGeneration;
        boolean reusedTask,opened;
        LoadRequest(AppWindow window,SurfaceTexture texture){this.window=window;this.texture=texture;}
        void start(){
            AppWindow w=window;
            if(ending||w.removed||w.activeSurface!=texture){loads.failed(this,android.os.SystemClock.uptimeMillis());return;}
            metadataGeneration=w.metadataGeneration;
            if(!w.available){
                w.failed=true;w.ready=false;w.launchAuthorized=false;
                pendingSelection=RailLazyLoadPolicy.clearPendingSelection(pendingSelection,w.id);
                if(w.load==this)w.load=null;
                w.cover.showStatus("应用暂不可用 · 配置已保留");failParallelSelection(w);loads.failed(this,SystemClock.uptimeMillis());syncRailActivity();return;
            }
            boolean rebind=w.requested;
            opened=false;
            w.failed=false;w.ready=false;
            if(!rebind&&w.display<0)resizeSurface(w,false,presentation.workspaceFullscreen());
            w.requested=true;
            w.resetFrameCount();w.lastFrameTimestampNanos=0L;w.minValidFrameNanos=System.nanoTime();w.postReclaimPending=false;w.postReclaimFrameAfterNanos=0L;w.sawDeferredZeroTimestampFrame=false;w.backingProtectionGeneration++;w.pauseFrameGate.reset();w.resetWakeState();w.wakeCoverShown=false;w.frameTimedOut=false;w.earlyFrameRecoveryGeneration++;
            w.cover.showStatus("正在接续");w.syncTextureOpacity();
            Surface surface=new Surface(texture);IWorkbenchService remote=service;
            int width=w.canvasWidth,height=w.canvasHeight,dpi=w.canvasDensity,bufferEdge=w.plannedBufferEdge;
            boolean ignoreRestrictions=w.plannedIgnoreRestrictions;
            android.util.Log.i("WorkbenchLoad","START id="+w.id+" rebind="+rebind+" "+w.component);
            worker.execute(()->{
                Bundle response;
                try{
                    if(rebind)response=remote.rebindInstanceSurface(w.windowId,surface,session);
                    else response=openConfiguredLiveWindow(remote,w,surface,width,height,dpi,bufferEdge,ignoreRestrictions);
                }
                catch(Exception error){response=new Bundle();response.putString("detail",error.toString());}
                finally{surface.release();}
                Bundle result=response==null?Bundle.EMPTY:response;main.post(()->{
                    long now=android.os.SystemClock.uptimeMillis();
                    reusedTask = result.getBoolean("reusedTask");
                    long frameAfterNanos = result.getLong("frameAfterNanos", 0L);
                    if(result.getBoolean("success")){
                        opened=true;
                        int openedDisplayId=result.getInt("displayId");
                        if(w.activeSurface==texture){
                            if(frameAfterNanos>0L){
                                w.minValidFrameNanos=frameAfterNanos;
                                if(w.frames>0&&!StageReenterPolicy.acceptsFrame(true,openedDisplayId,w.lastFrameTimestampNanos,frameAfterNanos)){
                                    w.resetFrameCount();
                                }
                                if(w.frames>0){w.minValidFrameNanos=0L;w.sawDeferredZeroTimestampFrame=false;}
                            }else{
                                w.minValidFrameNanos=0L;
                            }
                        }
                        loads.opened(this,now,reusedTask);
                        activityProbe.markActive(now);
                        if(w.activeSurface==texture&&w.frames>0){
                            w.pauseFrameGate.onFrame(w.frames);
                            loads.frame(this,now);
                            if(w.load==this)w.load=null;
                            main.post(StageActivity.this::syncRailActivity);
                        }else if(w.activeSurface==texture&&w.sawDeferredZeroTimestampFrame){
                            main.postDelayed(()->{
                                if(ending||w.removed||w.activeSurface!=texture||w.load!=this||!w.ready||w.frames>0||!w.sawDeferredZeroTimestampFrame)return;
                                w.sawDeferredZeroTimestampFrame=false;
                                w.minValidFrameNanos=0L;
                                w.frames=1;
                                w.pauseFrameGate.onFrame(1);
                                loads.frame(this,android.os.SystemClock.uptimeMillis());
                                w.load=null;
                                scheduleLoads();
                                w.showFrame();
                                main.post(StageActivity.this::syncRailActivity);
                            },StageReenterPolicy.ZERO_TIMESTAMP_REVEAL_FALLBACK_MS);
                        }
                    }else{
                        loads.failed(this,now);
                        if(w.load==this)w.load=null;
                    }
                    android.util.Log.i("WorkbenchLoad","OPENED id="+w.id+" ok="+result.getBoolean("success")+" reused="+result.getBoolean("reusedTask")+" frames="+w.frames);
                    if(ending||switchingDefinition)return;
                    if(w.removed){if(result.getBoolean("success"))worker.execute(()->{try{remote.closeLiveWindow(result.getInt("displayId"),session);}catch(Exception ignored){}});scheduleLoads();return;}
                    if(result.getBoolean("success")){
                        if(!rebind)w.openedIgnoreRestrictions=ignoreRestrictions;
                        int openedDisplay=result.getInt("displayId");if(w.display!=openedDisplay){
                            focusGate.invalidate();
                            railActivity.forget(w.display);railActivity.forget(openedDisplay);w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();railActivityFailed=false;
                            w.clearRailFrame();
                            w.portraitLayout.reset();w.portraitSourceValid=false;w.portraitImeKnown=false;
                            w.portraitImeVisible=false;w.portraitProbedAt=0;
                            w.secureWindow.reset();
                        }
                        w.display=openedDisplay;
                        w.pendingCloseDisplay=-1;
                        w.emptyReleaseOnly=false;
                        if(screenOffPaused)reconcileScreenOffDisplays();
                        w.bufferEdge=result.getInt("bufferEdge");w.sizeRenderTarget();
                        if(w.reflowAfterOpen){w.reflowAfterOpen=false;layoutDirty=true;}
                        if(!w.available||metadataGeneration!=w.metadataGeneration){
                            w.failed=true;w.ready=false;
                            if(w.available)retryWindow(w);
                            else{
                                w.launchAuthorized=false;pendingSelection=RailLazyLoadPolicy.clearPendingSelection(pendingSelection,w.id);
                                failParallelSelection(w);syncRailActivity();
                            }
                            scheduleLoads();return;
                        }
                        if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
                        if(w.activeSurface==texture){
                            w.ready=true;w.showFrame();syncKeepScreenOn();
                            if(w.frames==0){
                                int recoveryGen=++w.earlyFrameRecoveryGeneration;
                                main.postDelayed(()->{
                                    if(!ending&&!w.removed&&!w.closing&&w.earlyFrameRecoveryGeneration==recoveryGen&&w.ready&&w.frames==0){
                                        recoverWindowFrame(w,true);
                                    }
                                },StageReenterPolicy.EARLY_FRAME_RECOVERY_MS);
                            }
                            boolean choosing=finishLoadedSelection(w,null);
                            updateTitle();
                            if(!choosing)focusCurrent();
                        }
                    }else{
                        w.requested=false;w.failed=true;w.reflowAfterOpen=false;w.minValidFrameNanos=0L;w.postReclaimPending=false;w.postReclaimFrameAfterNanos=0L;w.sawDeferredZeroTimestampFrame=false;w.syncTextureOpacity();
                        if(!rebind&&w.display<0){canvasBudget.release(w.id);w.qualityChosen=false;w.plannedBufferEdge=0;}
                        failParallelSelection(w);
                        if(result.getBoolean("appLockPending"))pendingAppLockWindowId=w.windowId;
                        else{
                            w.launchAuthorized=false;pendingSelection=RailLazyLoadPolicy.clearPendingSelection(pendingSelection,w.id);
                            if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
                        }
                        if(w.activeSurface==texture){
                            w.ready=false;
                            String status=result.getString("userMessage");
                            if(status==null||status.isEmpty()){
                                status=LiveLaunchPolicy.userMessageForFailure(result.getString("detail"));
                            }
                            w.cover.showStatus(status);
                        }
                    }
                    getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_stage_report",result.getString("detail")).apply();
                    changed();scheduleLoads();
                });
            });
        }
    }
    private Bundle openConfiguredLiveWindow(IWorkbenchService remote,AppWindow w,Surface surface,
            int width,int height,int dpi,int bufferEdge,boolean ignoreRestrictions)throws RemoteException{
        try{
            Bundle configured=remote.openLiveInstanceConfigured(
                    w.windowId,w.component,w.userId,surface,width,height,dpi,getTaskId(),bufferEdge,ignoreRestrictions,session);
            if(configured!=null)return configured;
        }catch(RemoteException ignored){
            // Fall back cleanly if connected to a pre-update helper before re-activation.
        }
        return w.userId==0
                ?remote.openLiveInstanceWithBuffer(w.windowId,w.component,surface,width,height,dpi,getTaskId(),bufferEdge,session)
                :remote.openLiveInstanceForUser(w.windowId,w.component,w.userId,surface,width,height,dpi,getTaskId(),bufferEdge,session);
    }
    private boolean isWindowKeptActive(AppWindow w){
        WorkspaceCard card=w==null||slots==null?null:slots.card(w.id);
        return card!=null?railActivity.isCardKeptActive(card.id):railActivity.effectiveKeepActive();
    }
    private boolean shouldAutoLoad(AppWindow w){
        if(w==null||w.removed||w.closing)return false;
        boolean primaryCard=slots.primaryCard(w.id);
        boolean alreadyOpened=w.requested||w.display>=0;
        boolean pendingSelected=pendingSelection==w.id||(parallelSelection!=null&&parallelSelection.window()==w);
        boolean parallel=parallelMode();
        boolean visibleTile=parallel&&parallelTile(w)>=0;
        WorkspaceCard card=slots.card(w.id);
        boolean keepCardActive=card!=null?railActivity.isCardKeptActive(card.id):railActivity.keepActive();
        return RailLazyLoadPolicy.shouldAutoLoad(
                primaryCard,alreadyOpened,w.launchAuthorized,pendingSelected,parallel,visibleTile,keepCardActive);
    }
    private void ensureWindowLoading(AppWindow w,boolean prioritize){
        ensureWindowLoading(w,prioritize,false);
    }
    private void ensureWindowLoading(AppWindow w,boolean prioritize,boolean explicitUserRetry){
        if(ending||w==null||w.removed||w.closing)return;
        if(!w.available){
            w.failed=true;w.ready=false;w.launchAuthorized=false;
            pendingSelection=RailLazyLoadPolicy.clearPendingSelection(pendingSelection,w.id);
            w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(false,false));
            failParallelSelection(w);syncRailActivity();
            return;
        }
        w.launchAuthorized=true;
        if(w.ready||service==null)return;
        if(w.failed){
            retryWindow(w,prioritize,explicitUserRetry);
            return;
        }
        if(w.load==null&&w.activeSurface!=null){
            w.load=new LoadRequest(w,w.activeSurface);
            loads.add(w.load);
            w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,true));
        }
        if(w.load!=null&&prioritize)loads.prioritize(w.load);
        scheduleLoads();
    }
    private void ensureCardLoading(AppWindow target,boolean prioritize){
        ensureCardLoading(target,prioritize,false);
    }
    private void ensureCardLoading(AppWindow target,boolean prioritize,boolean explicitUserRetry){
        if(target==null)return;
        // Prioritization prepends. Queue siblings in reverse order and promote the target last.
        List<AppWindow> members=cardMembers(target);
        if(!prioritize)ensureWindowLoading(target,false,explicitUserRetry);
        for(int i=0;i<members.size();i++){
            AppWindow member=members.get(prioritize?members.size()-1-i:i);
            if(member!=target)ensureWindowLoading(member,prioritize,explicitUserRetry);
        }
        if(prioritize)ensureWindowLoading(target,true,explicitUserRetry);
    }
    private void ensurePrimaryCardLoading(){
        AppWindow p=primary();
        if(p!=null)ensureCardLoading(p,true);
    }
    private void enqueueDeferredWindows(){
        if(ending||service==null)return;
        for(AppWindow w:windows){
            if(!w.ready&&!w.removed&&!w.closing&&w.load==null&&shouldAutoLoad(w)){
                ensureWindowLoading(w,slots.primaryCard(w.id));
            }
        }
    }
    private void scheduleLoads(){
        main.removeCallbacks(loadTick);
        if(ending||switchingDefinition||stopped||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning||!loads.busy())return;
        long delay=loads.nextDelayMs(android.os.SystemClock.uptimeMillis());
        if(delay<0)return;
        if(delay==0&&(paused||resizing||externalPicker||(activeDialog!=null&&activeDialog.isShowing())))return;
        main.postDelayed(loadTick,delay);
    }
    private void advanceLoads(){
        if(ending||switchingDefinition||stopped||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning)return;long now=android.os.SystemClock.uptimeMillis();LoadRequest expired=loads.expire(now);
        if(expired!=null){
            if(expired.window.load==expired)expired.window.load=null;
            if(!expired.window.removed&&expired.window.frames==0){
                expired.window.frameTimedOut=true;
                expired.window.cover.showStatus("画面未响应 · 点按重试");
                android.util.Log.w("WorkbenchLoad","FRAME_TIMEOUT "+expired.window.component);
                recoverFirstFrame(expired);
            }
        }
        if(!paused&&!resizing&&!externalPicker&&(activeDialog==null||!activeDialog.isShowing())){
            LoadRequest next=loads.next(now);if(next!=null)next.start();
        }
        scheduleLoads();
    }
    private void recoverFirstFrame(LoadRequest request) {
        if (request == null || request.window.activeSurface != request.texture) return;
        recoverWindowFrame(request.window, true);
    }
    private void recoverWindowFrame(AppWindow window, boolean requireZeroFrames) {
        if (ending || window == null || window.removed || window.closing || !window.ready
                || window.display <= 0 || window.bufferEdge != 0 || paused || stopped || externalPicker
                || (activeDialog != null && activeDialog.isShowing()) || service == null) return;
        if (requireZeroFrames && window.frames > 0) return;
        IWorkbenchService remote = service;
        int display = window.display;
        worker.execute(() -> {
            try {
                if (remote.recoverLiveWindowFrame(display, session)) main.post(this::focusCurrent);
            } catch (RemoteException | RuntimeException failure) {
                android.util.Log.w("WorkbenchLoad", "Unable to recover the window frame", failure);
            }
        });
    }

    private static boolean hasRemainingStylusPointer(MotionEvent event,int action){
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)return false;
        int skipIndex=action==MotionEvent.ACTION_POINTER_UP?event.getActionIndex():-1;
        int count=event.getPointerCount();
        int source=event.getSource();
        for(int i=0;i<count;i++){
            if(i==skipIndex)continue;
            if(StylusInputPolicy.isStylusPointer(event.getToolType(i),source))return true;
        }
        return false;
    }
    private boolean handleTouch(AppWindow w,MotionEvent event){
        int action=event.getActionMasked();
        boolean down=action==MotionEvent.ACTION_DOWN;
        long eventTime=event.getEventTime();
        boolean penRemains=hasRemainingStylusPointer(event,action);
        // A split POINTER_DOWN may become a local DOWN in a different pane.
        if(down&&!penRemains&&stylusGuard.ownedByOther(w.id,eventTime))return true;
        if(down){portraitHint.hide();w.portraitInputGeneration++;w.portraitSourceValid=false;}
        if(ending||w.closing||w.removed){if(w.touching)w.cancelTouch();return false;}
        boolean parallel=parallelMode();
        // Side-card gestures belong to the workspace, even when the app surface needs recovery.
        if(!parallel&&!slots.primaryCard(w.id)){if(w.touching)w.cancelTouch();return !railHidden()&&handleRailTouch(w,event);}
        if(stageSurfaceBlocksInput(w)){
            if(w.touching)w.cancelTouch();
            if(down)retryStageWindow(w);
            return true;
        }
        if(parallel&&(parallelTile(w)<0||parallelResizeAxis!=null)){if(w.touching)w.cancelTouch();return false;}
        if(splitResizeMask.blocksPaneTouch(w.windowId)){if(w.touching)w.cancelTouch();return true;}
        // Keep the rest of the stage interactive while another window changes its canvas.
        if(w.inputResize!=null||w.fullscreenPreview!=null){if(w.touching)w.cancelTouch();return true;}
        if(w.frameTimedOut||w.wakeGate.retryOffered()){
            if(w.touching)w.cancelTouch();
            if(down){
                w.frameTimedOut=false;
                w.resetWakeState();
                w.wakeCoverShown=false;
                w.failed=true;
                w.ready=false;
                retryWindow(w,true,true);
            }
            return true;
        }
        if(w.wakeGate.pending()&&w.cover.getVisibility()==View.VISIBLE){
            if(w.touching)w.cancelTouch();
            return true;
        }
        if(w.ready&&railNeedsResume(w)){
            if(w.touching)w.cancelTouch();
            if(down){
                if(parallel){railActivityFailed=false;syncRailActivity();}
                else resumeRailCard(w,this::focusCurrent,null);
            }
            return true;
        }
        boolean switched=false;
        if(down){
            if(parallel){
                parallelSelection=null;
                if(!w.ready){if(w.touching)w.cancelTouch();select(w);return true;}
                pendingSelection=-1;
                if(parallelFocus!=w){
                    switched=true;
                    focusParallelWindow(w,false);
                    applyParallelFrame();
                }
            }else if(slots.primary()!=w.id){
                switched=true;
                keyboard.release(service,session);slots.select(w.id);
                syncFocusedScreenOn();
                draft.options(draft.snapshot().options.remember(w.component));
                // arrange already updates the title. Keep geometry and input mapping synchronous.
                arrange(false);
            }
            // Touches delivered via the non-focusable HostTouchLayer do not steal focus to display 0,
            // avoiding the per-touch focusTopTask + syncInputTransactions stall. Direct host
            // touches and target switches still require a focus request ahead of DOWN.
            boolean proxied=touchLayer!=null&&touchLayer.isDispatching();
            if(!proxied||switched||focusGate.shouldRequestFocusOnTouch(w.display)){
                focusCurrent();
            }
        }
        if(!w.ready){
            if(switched){saveState();refreshDock();}
            if(w.touching)w.cancelTouch();
            if(down&&(w.failed||(w.load==null&&!w.retrying)))select(w);
            return true;
        }
        if(down){
            requestUnbufferedTouch(w,event);
            w.cancelTouch();w.touching=true;
            touchForwardedDown=true;
        }
        if(!w.touching)return true;
        if(penRemains)stylusGuard.pen(w.id,event.getDeviceId(),event.getDownTime(),eventTime);
        else if(action==MotionEvent.ACTION_POINTER_UP)stylusGuard.finish(w.id);
        if(action==MotionEvent.ACTION_CANCEL&&w.lastTouch!=null){
            // ViewGroup may deliver ACTION_CANCEL without re-applying child inverse matrix;
            // cancel using the last verified app-local snapshot to avoid physical-screen jumps.
            w.cancelTouch();
            adaptFullscreenPrimary();
            return true;
        }
        MotionEvent mapped=w.cropApplied?obtainUncroppedMotionEvent(w,event):null;
        MotionEvent toForward=mapped!=null?mapped:event;
        try{
            if(w.supportsPlayerBrightness){
                if(down)playerBrightness.down(w.display,toForward.getX(),toForward.getY(),w.canvasWidth);
                else if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL)
                    playerBrightness.cancel(w.display);
                else if(action==MotionEvent.ACTION_MOVE)
                    playerBrightness.move(w.display,toForward.getX(),toForward.getY(),touchSlop,eventTime);
            }
            forwardVerified(w,toForward);
            // Keep the focus RPC and DOWN adjacent. The Dock and draft do not affect hit testing.
            if(switched){
                if(parallel)main.post(this::saveState);else saveState();
                refreshDock();
            }
            if(down&&!inputGuideShown&&!inputStatusVerified){
                main.removeCallbacks(checkInputStatusTask);
                main.postDelayed(checkInputStatusTask,120);
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                w.finishTouch();
                adaptFullscreenPrimary();
                if(action==MotionEvent.ACTION_UP){
                    long now=SystemClock.uptimeMillis();
                    lastTouchUpAt=now;
                    activityProbe.markActive(now);
                    scheduleImeProbe(w,220);
                }
            }else{
                if(action!=MotionEvent.ACTION_MOVE||w.lastTouch==null||eventTime-w.lastTouchSnapshotAt>=32L){
                    if(w.lastTouch!=null)w.lastTouch.recycle();
                    w.lastTouch=MotionEvent.obtainNoHistory(toForward);
                    w.lastTouchSnapshotAt=eventTime;
                }
            }
        }finally{
            if(mapped!=null)mapped.recycle();
        }
        return true;
    }
    private void requestUnbufferedTouch(AppWindow w,MotionEvent event){
        if(touchLayer!=null&&touchLayer.isDispatching())touchLayer.requestUnbufferedDispatch(event);
        else w.requestUnbufferedDispatch(event);
    }
    private MotionEvent obtainUncroppedMotionEvent(AppWindow w,MotionEvent event){
        return canvasMotion.obtain(event,w.inverseCropMatrix,w.canvasWidth,w.canvasHeight);
    }
    private static MotionEvent obtainCancelEvent(MotionEvent snapshot){
        if(snapshot==null)return null;
        int action=snapshot.getActionMasked();
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)return null;
        // Preserve the native down time, including sub-millisecond precision, when the
        // snapshot already contains exactly the pointers that are still touching.
        if(action!=MotionEvent.ACTION_POINTER_UP){
            MotionEvent cancel=MotionEvent.obtainNoHistory(snapshot);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            return cancel;
        }
        int[] indices=LiveTouchTracker.cancelIndicesForSnapshot(
                action,snapshot.getPointerCount(),snapshot.getActionIndex());
        if(indices.length==0)return null;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[indices.length];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[indices.length];
        for(int i=0;i<indices.length;i++){
            MotionEvent.PointerProperties p=new MotionEvent.PointerProperties();
            MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
            snapshot.getPointerProperties(indices[i],p);
            snapshot.getPointerCoords(indices[i],c);
            props[i]=p;
            coords[i]=c;
        }
        long downTime=LiveTouchTracker.rebuiltCancelDownTime(snapshot.getDownTime());
        return MotionEvent.obtain(downTime,Math.max(downTime,snapshot.getEventTime()),MotionEvent.ACTION_CANCEL,
                indices.length,props,coords,snapshot.getMetaState(),snapshot.getButtonState(),
                snapshot.getXPrecision(),snapshot.getYPrecision(),snapshot.getDeviceId(),
                snapshot.getEdgeFlags(),snapshot.getSource(),snapshot.getFlags());
    }
    private void forwardVerified(AppWindow w,MotionEvent event){try{if(service!=null&&w.display>=0)service.liveTouch(w.display,event,session);}catch(Exception e){focusGate.invalidate();notice("输入连接中断");}}
    private boolean railActivityFailed;
    private RailActivityPolicy.Card railCard(AppWindow w){
        WorkspaceCard card=w==null?null:slots.card(w.id);if(card==null)return null;
        List<AppWindow> members=cardMembers(w);
        int[] displays=new int[members.size()];
        int[] readyDisplays=new int[members.size()];
        int count=0,readyCount=0;
        boolean ready=true,pauseReady=true;
        for(AppWindow member:members){
            boolean memberReady=member.ready&&!member.removed&&!member.closing&&member.display>0;
            ready&=memberReady;
            pauseReady&=member.requestedCanvas==null&&!member.wakeGate.pending()&&member.pauseFrameGate.pauseReady(member.frames);
            if(member.display>0)displays[count++]=member.display;
            if(memberReady)readyDisplays[readyCount++]=member.display;
        }
        boolean cardReady=ready&&count==members.size();
        return new RailActivityPolicy.Card(card.id,slots.primaryCard(w.id),cardReady,cardReady&&pauseReady,
                java.util.Arrays.copyOf(displays,count),java.util.Arrays.copyOf(readyDisplays,readyCount));
    }
    private boolean railNeedsResume(AppWindow w){
        if(!railActivity.hasInactive())return false;
        WorkspaceCard card=w==null?null:slots.card(w.id);if(card==null)return false;
        if(card.apps.size()<=1)return w.ready&&railActivity.inactive(w.display);
        for(AppWindow member:windows)if(slots.card(member.id)==card&&member.ready&&railActivity.inactive(member.display))return true;
        return false;
    }
    private List<RailActivityPolicy.Card> railCards(){
        List<RailActivityPolicy.Card> result=new ArrayList<>();
        for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i&&slots.representative(w.id)==w.id){RailActivityPolicy.Card card=railCard(w);if(card!=null)result.add(card);}
        return result;
    }
    private boolean railActivitySettled(){
        return started&&!ending&&!paused&&!stopped&&!externalPicker&&!restoring&&!animating&&lastFrameNanos==0&&!resizing&&!canvasSettling()
                &&!layoutDirty&&!railDragArmed&&!trackingRail&&!dockDragging&&pendingSelection==-1
                &&(splitPreview==null||splitCommitting&&!splitDivider.dragging())
                &&(railRadialMenu==null||!railRadialMenu.isShowing())
                &&(activeDialog==null||!activeDialog.isShowing());
    }
    private boolean railPresentationBlocked(){
        return paused||stopped||screenOffPaused||ending||switchingDefinition
                ||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning
                ||screenOffCycle!=null&&screenOffCycle.wakeInFlight();
    }
    private void syncRailActivity(){
        if(screenOnDisplays.length>0)syncKeepScreenOn();
        else if(appliedBrightness!=PlayerBrightness.SYSTEM)syncPlayerBrightness();
        if(railActivityFailed||railActivityCalls!=0||railPresentationBlocked()||service==null||draft==null)return;
        if(parallelMode()&&(!started||externalPicker))return;
        for(AppWindow w:windows){
            if(w.wakeGate.pending())w.completeWakeIfReady();
            if(w.railPreview!=null){
                if(w.railPreviewGate.held()&&!railActivity.inactive(w.display)
                        &&(isWindowKeptActive(w)||slots.primaryCard(w.id)))w.awaitRailFrame(w.railPreviewGate.threshold());
                else w.revealRailFrame();
            }
        }
        RailActivityPolicy.Request request=railActivity.sync(railCards(),railActivitySettled());
        if(request!=null)enqueueRailActivity(request,request.active()?()->{if(!resumeLoadedSelection(null))focusCurrent();}:null,null,null,false);
    }
    private void onParallelModeChanged(){
        dock.resetReveal();
        parallelSelection=null;
        parallelDropTarget=null;parallelDropSourceId=null;parallelInsertPreviewSlot=-1;
        parallelFocus=null;
        parallelTiles.clear();
        if(parallelMode()){
            if(started&&draft!=null){
                parallelTiles.beginRestore(draft.snapshot().options.parallelVisibleCards);
                parallelTiles.sync(slots.activeCardIds());
                parallelTiles.finishRestore();
                if(!restoring)syncParallelVisibleToDraft(false);
            }
            notice("左开 Dock，右回台前 · 可拖动");
        }
        keyboard.release(service,session);
        cancelPresentationTouches();
        railActivityFailed=false;
        railActivity.setInteractive(parallelMode());
        enqueueDeferredWindows();
        focusCurrent();
        syncRailActivity();
    }
    private void updateRailPausedVisuals(){
        long nowMs=android.os.SystemClock.uptimeMillis();
        for(AppWindow w:windows){
            boolean pausedNow=railActivity.isPaused(w.display);
            w.activityPaused=pausedNow;
            if(pausedNow)w.pauseEscapeGuard.onPaused(nowMs);
            else w.pauseEscapeGuard.onResumedOrReset();
        }
        syncPlayerBrightness();
        applyFrame();
    }
    private void reapplyPausedRailWindow(AppWindow w){
        IWorkbenchService remote=service;
        if(remote==null||w==null||w.removed||w.closing||w.display<=0||ending||paused||stopped
                ||railActivityCalls!=0||isWindowKeptActive(w)
                ||slots.primaryCard(w.id)||!railActivity.isPaused(w.display))return;
        int display=w.display;
        worker.execute(()->{
            try{remote.setLiveWindowsActive(new int[]{display},false,session);}
            catch(Exception ignored){}
        });
    }
    private AppWindow windowForDisplay(int display){
        if(display<=0)return null;
        for(AppWindow w:windows)if(w.display==display)return w;
        return null;
    }
    private static int[] extractEmptyDisplays(Bundle response,int[] requestedDisplays){
        if(response==null||requestedDisplays==null||requestedDisplays.length==0)return new int[0];
        return LiveWindowActivity.resolveEmptyDisplays(
                response.getIntArray("emptyDisplays"),
                response.getIntArray("missingDisplays"),
                response.getString("detail"),
                requestedDisplays);
    }
    private static int[] extractMissingDisplays(Bundle response,int[] requestedDisplays,int[] emptyDisplays){
        if(response==null||requestedDisplays==null||requestedDisplays.length==0)return emptyDisplays==null?new int[0]:emptyDisplays;
        int[] explicit=response.getIntArray("missingDisplays");
        if(explicit==null||explicit.length==0)return emptyDisplays==null?new int[0]:emptyDisplays;
        int[] merged=new int[requestedDisplays.length];
        int count=0;
        if(emptyDisplays!=null)for(int id:emptyDisplays){
            if(id>0&&containsDisplay(requestedDisplays,id)&&!containsDisplayCount(merged,count,id))merged[count++]=id;
        }
        for(int id:explicit){
            if(id>0&&containsDisplay(requestedDisplays,id)&&!containsDisplayCount(merged,count,id))merged[count++]=id;
        }
        return count==merged.length?merged:java.util.Arrays.copyOf(merged,count);
    }
    private static boolean containsDisplayCount(int[] displays,int count,int display){
        for(int i=0;i<count;i++)if(displays[i]==display)return true;
        return false;
    }
    private boolean isWindowActivelyWanted(AppWindow w){
        if(w==null||w.removed||w.closing)return false;
        if(slots.primaryCard(w.id))return true;
        if(parallelMode()){
            if(parallelTile(w)>=0)return true;
            return parallelSelection!=null&&parallelSelection.window()==w;
        }
        if(pendingSelection==w.id)return true;
        if(pendingSelection!=-1){
            AppWindow target=byId(pendingSelection);
            if(target!=null&&slots.card(target.id)!=null&&slots.card(target.id)==slots.card(w.id))return true;
        }
        return false;
    }
    private boolean prepareEmptyWindowForReopen(AppWindow w,int display,boolean emptyOnly,boolean quietForget,String status){
        if(w==null||w.removed||w.closing||w.display!=display)return false;
        if(quietForget)railActivity.forgetQuietly(display);
        else railActivity.forget(display);
        w.activityPaused=false;
        w.pauseEscapeGuard.onResumedOrReset();
        w.resetWakeState();
        w.wakeCoverShown=false;
        w.frameTimedOut=false;
        w.clearRailFrame();
        w.deactivateMirror();
        w.emptyReleaseOnly=emptyOnly;
        w.failed=true;
        w.ready=false;
        if(status!=null)w.cover.showStatus(status);
        w.syncTextureOpacity();
        syncDisplayMirror(w);
        return true;
    }
    private void enqueueRailActivity(RailActivityPolicy.Request request,Runnable resumed,Runnable cancelled,AppWindow requestedTarget,boolean selectOnMissing){
        IWorkbenchService remote=service;
        if(remote==null){boolean current=railActivity.complete(request,false);if(current){railActivityFailed=true;notice("恢复侧栏失败，请重试");if(cancelled!=null)cancelled.run();}return;}
        int[] displays=request.displays();
        List<AppWindow> members=new ArrayList<>();
        int[] preWakeFrames=new int[displays.length];
        for(int display:displays){
            AppWindow w=windowForDisplay(display);
            if(w!=null){preWakeFrames[members.size()]=w.frames;members.add(w);}
        }
        if(!request.active()&&!iconRail()&&!railHidden())retainRailFrames(members);
        railActivityCalls++;worker.execute(()->{
            long requestedAt=System.nanoTime();
            Bundle result;try{result=remote.setLiveWindowsActive(displays,request.active(),session);if(result==null)result=new Bundle();}
            catch(Exception error){result=new Bundle();result.putString("detail",error.toString());}
            Bundle response=result;main.post(()->{
                boolean success=response.getBoolean("success");
                int[] emptyDisplays=success?new int[0]:extractEmptyDisplays(response,displays);
                int[] missingDisplays=success?new int[0]:extractMissingDisplays(response,displays,emptyDisplays);
                boolean hasMissing=!success&&missingDisplays.length>0;
                RailActivityPolicy.Completion completion=railActivity.finish(request,success);
                boolean current=completion.current();railActivityCalls--;
                if(ending)return;
                // A successful resume or a rolled-back pause can start producing real frames again.
                boolean mayBeLive=request.active()?success:(!success&&!hasMissing);
                boolean stateChanged=response.getBoolean("stateChanged",true);
                int[] changedDisplays=request.active()&&success?response.getIntArray("changedDisplays"):null;
                if(mayBeLive){
                    for(int i=0;i<members.size();i++){
                        AppWindow w=members.get(i);
                        if(w.removed)continue;
                        boolean displayChanged=changedDisplays!=null?containsDisplay(changedDisplays,w.display):stateChanged;
                        if(request.active()&&!displayChanged){
                            if(w.railPreview!=null)w.clearRailFrame();
                            continue;
                        }
                        int startFrames=i<preWakeFrames.length?preWakeFrames[i]:w.frames;
                        w.beginWakeTransition(requestedAt,startFrames,request.active()&&w.railPreview==null);
                    }
                }else if(!request.active()&&success){
                    for(AppWindow w:members)if(!w.removed)w.resetWakeState();
                }
                if(completion.refreshVisuals())updateRailPausedVisuals();
                if(screenOffPaused){
                    if(mayBeLive)reconcileScreenOffDisplays(displays);
                    else reconcileScreenOffDisplays();
                }
                if(current&&success){if(resumed!=null)resumed.run();}
                else if(hasMissing){
                    android.util.Log.w("WorkbenchScene","RAIL_ACTIVITY_EMPTY active="+request.active()
                            +" empty="+java.util.Arrays.toString(emptyDisplays)
                            +" missing="+java.util.Arrays.toString(missingDisplays)
                            +" detail="+response.getString("detail"));
                    handleEmptyRailDisplays(request,members,emptyDisplays,missingDisplays,current,resumed,cancelled,requestedTarget,selectOnMissing);
                }else if(current){
                    android.util.Log.w("WorkbenchScene","RAIL_ACTIVITY_FAILED active="+request.active()
                            +" displays="+java.util.Arrays.toString(displays)
                            +" detail="+response.getString("detail"));
                    railActivityFailed=true;
                    boolean primaryCard=!members.isEmpty()&&slots.primaryCard(members.get(0).id);
                    notice(request.active()?(primaryCard?"恢复窗口失败，请重试":"恢复侧栏失败，请重试"):"暂停侧栏失败，已保留当前画面");
                    if(cancelled!=null)cancelled.run();
                }else if(cancelled!=null)cancelled.run();
                if(railActivityCalls==0)syncRailActivity();
            });
        });
    }
    private void handleEmptyRailDisplays(RailActivityPolicy.Request request,List<AppWindow> members,
            int[] emptyDisplays,int[] missingDisplays,boolean current,Runnable resumed,Runnable cancelled,
            AppWindow requestedTarget,boolean selectOnMissing){
        boolean foreground=!paused&&!stopped&&!ending&&!switchingDefinition&&!screenOffPaused;
        List<AppWindow> emptyWindows=new ArrayList<>();
        String status=current&&request.active()&&foreground?"正在重新打开":"应用已结束 · 点按重新打开";
        for(int display:missingDisplays){
            AppWindow w=windowForDisplay(display);
            boolean emptyOnly=containsDisplay(emptyDisplays,display);
            if(prepareEmptyWindowForReopen(w,display,emptyOnly,!current,status))emptyWindows.add(w);
        }
        if(emptyWindows.isEmpty()){
            if(current){
                railActivityFailed=true;
                boolean primaryCard=!members.isEmpty()&&slots.primaryCard(members.get(0).id);
                notice(request.active()?(primaryCard?"恢复窗口失败，请重试":"恢复侧栏失败，请重试"):"暂停侧栏失败，已保留当前画面");
                if(cancelled!=null)cancelled.run();
            }else if(cancelled!=null)cancelled.run();
            return;
        }
        railActivityFailed=false;
        updateRailPausedVisuals();
        if(!request.active()){
            // The pause transaction rejected atomically before hiding any surviving member.
            for(AppWindow member:members){
                if(!member.removed&&!member.closing&&!emptyWindows.contains(member)&&!member.activityPaused){
                    railActivity.resumed(member.display);
                }
            }
            if(cancelled!=null)cancelled.run();
            return;
        }
        boolean hasSurvivingPaused=false;
        for(AppWindow member:members){
            if(!member.removed&&!member.closing&&!emptyWindows.contains(member)&&member.ready&&railActivity.inactive(member.display)){
                hasSurvivingPaused=true;
                break;
            }
        }
        if(!current||!foreground){
            // Never discard a still-valid parallelSelection on a stale or backgrounded callback.
            if(!parallelMode()&&cancelled!=null)cancelled.run();
            if(foreground){
                for(AppWindow ew:emptyWindows){
                    if(ew.failed&&!ew.retrying&&ew.load==null&&isWindowActivelyWanted(ew)){
                        retryWindow(ew,slots.primaryCard(ew.id),false);
                    }
                }
            }
            return;
        }
        boolean explicitUserAction=requestedTarget!=null;
        if(!hasSurvivingPaused){
            if(selectOnMissing&&!parallelMode()){
                AppWindow selectionTarget=requestedTarget!=null&&emptyWindows.contains(requestedTarget)
                        ?requestedTarget:emptyWindows.get(0);
                pendingSelection=selectionTarget.id;
                notice("正在重新打开 "+selectionTarget.name);
            }else if(cancelled!=null){
                cancelled.run();
            }
            for(AppWindow ew:emptyWindows){
                if(ew.failed&&!ew.retrying&&ew.load==null&&(selectOnMissing||isWindowActivelyWanted(ew))){
                    retryWindow(ew,slots.primaryCard(ew.id)||pendingSelection==ew.id||selectOnMissing,explicitUserAction);
                }
            }
            return;
        }
        // Mixed multi-member card: at least one sibling is still alive and paused while another is empty.
        // Preserve the user's exact target member / parallel selection while reopening empty sibling(s);
        // syncRailActivity() will independently resume any ready primary/active sibling.
        if(selectOnMissing&&requestedTarget!=null&&!requestedTarget.removed&&!requestedTarget.closing
                &&!parallelMode()&&!slots.primaryCard(requestedTarget.id)){
            pendingSelection=requestedTarget.id;
            notice("正在重新打开 "+requestedTarget.name);
        }
        if((!selectOnMissing||!parallelMode())&&cancelled!=null)cancelled.run();
        for(AppWindow ew:emptyWindows){
            if(ew.failed&&!ew.retrying&&ew.load==null&&(selectOnMissing||isWindowActivelyWanted(ew))){
                retryWindow(ew,true,explicitUserAction);
            }
        }
    }
    // One speculative bitmap per stage. Never wait for a copy or delay the pause transaction.
    private PreparedFrame preparedFrame;
    private final class PreparedFrame implements Runnable {
        final AppWindow window;
        final SurfaceTexture surface;
        final int display,revision,generation,width,height;
        int frames;
        long timestamp;
        PreviewCopy<Surface,Bitmap> job;
        Bitmap bitmap;

        PreparedFrame(AppWindow w){
            window=w;surface=w.activeSurface;display=w.display;
            revision=w.canvasRevision;generation=w.backingProtectionGeneration;
            width=w.canvasWidth;height=w.canvasHeight;
        }
        boolean current(){
            AppWindow w=window;
            return preparedFrame==this&&!paused&&!stopped&&!ending&&!switchingDefinition
                    &&!parallelMode()&&!iconRail()&&!railHidden()&&!slots.primaryCard(w.id)
                    &&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&!isWindowKeptActive(w)
                    &&w.railPreview==null&&w.requestedCanvas==null&&w.bufferEdge==0
                    &&w.activeSurface==surface&&w.display==display&&w.canvasRevision==revision
                    &&w.backingProtectionGeneration==generation&&w.lastFrameTimestampNanos==timestamp
                    &&w.frames==frames&&w.canvasWidth==width&&w.canvasHeight==height
                    &&w.texture.getWidth()==width&&w.texture.getHeight()==height
                    &&!SecureWindowPolicy.isProtected(w.secureWindow.kind());
        }
        @Override public void run(){
            frames=window.frames;
            timestamp=window.lastFrameTimestampNanos;
            if(!current()||!animating||!RailFramePreview.stationary(timestamp,System.nanoTime()))return;
            job=RailFramePreview.prepare(surface,width,height,main,icons,image->{
                if(current())bitmap=image;
                else image.recycle();
            });
        }
    }
    private void discardPreparedFrame(AppWindow w){
        if(preparedFrame!=null&&preparedFrame.window==w)discardPreparedFrame();
    }
    private void discardPreparedFrame(){
        PreparedFrame old=preparedFrame;
        if(old==null)return;
        preparedFrame=null;
        if(old.job!=null)old.job.cancel();
        main.removeCallbacks(old);
        if(old.bitmap!=null)old.bitmap.recycle();
    }
    private void prepareOutgoingFrame(AppWindow previous){
        discardPreparedFrame();
        if(paused||stopped||ending||previous==null||previous.activeSurface==null||previous.frames<=0
                ||!animating||previous.refreshSample.videoClient||previous.bufferEdge!=0
                ||iconRail()||railHidden()||slots.primaryCard(previous.id)||isWindowKeptActive(previous))return;
        preparedFrame=new PreparedFrame(previous);
        // Let focus changes settle. Any new frame between the copy and pause invalidates it.
        main.postDelayed(preparedFrame,300);
    }
    private RailFramePreview takePreparedFrame(AppWindow w){
        PreparedFrame copy=preparedFrame;
        if(copy==null||copy.window!=w||copy.bitmap==null||!copy.current())return null;
        Bitmap image=copy.bitmap;
        copy.bitmap=null;
        return RailFramePreview.fromBitmap(w.texture,image,w.canvasWidth,w.canvasHeight);
    }
    private void retainRailFrames(List<AppWindow> members){
        for(AppWindow w:members){
            if(w.activityPaused)continue;
            w.retainRailFrame();
        }
    }
    private void resumeRailCard(AppWindow w,Runnable resumed,Runnable cancelled){
        resumeRailCard(w,resumed,cancelled,null,false);
    }
    private void resumeRailCard(AppWindow w,Runnable resumed,Runnable cancelled,AppWindow requestedTarget){
        resumeRailCard(w,resumed,cancelled,requestedTarget,false);
    }
    private void resumeRailCard(AppWindow w,Runnable resumed,Runnable cancelled,AppWindow requestedTarget,boolean selectOnMissing){
        railActivityFailed=false;RailActivityPolicy.Request request=railActivity.resume(railCard(w));
        if(request==null)resumed.run();else enqueueRailActivity(request,resumed,cancelled,requestedTarget,selectOnMissing);
    }
    // Opening may finish after onPause. Keep the original selection token until foreground
    // presentation is possible, so a cancellation or a newer tap can still supersede it.
    private boolean finishLoadedSelection(AppWindow w,int[] awakened){
        if(w==null||!w.ready||w.removed||w.closing||railPresentationBlocked())return false;
        ParallelSelection selected=parallelSelection;
        if(selected!=null&&parallelMode()){
            AppWindow target=selected.window();
            boolean sameCard=target==w||(target!=null&&slots.card(target.id)!=null&&slots.card(target.id)==slots.card(w.id));
            if(sameCard&&target!=null&&target.ready&&!target.removed&&!target.closing&&!stageSurfaceBlocksInput(target)){
                if(railNeedsResume(target)){
                    resumeRailCard(target,()->{
                        if(parallelSelection==selected&&parallelMode())commitParallelSelection(selected);
                    },null,target);
                }else{
                    commitParallelSelection(selected);
                }
                return true;
            }
            return false;
        }
        if(pendingSelection==-1)return false;
        AppWindow target=byId(pendingSelection);
        if(target==null||target.removed||target.closing)return false;
        boolean sameCard=target==w||(slots.card(target.id)!=null&&slots.card(target.id)==slots.card(w.id));
        if(!sameCard||!target.ready)return false;
        pendingSelection=-1;
        // A confirmed single-window wake already performed the visibility transaction.
        if(target==w&&awakened!=null&&railActivityCalls==0&&!parallelMode()&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)
                &&slots.card(w.id)!=null&&slots.card(w.id).apps.size()==1){
            for(int id:awakened)if(id==w.display){
                railActivityFailed=false;
                selectNow(w,null);
                return true;
            }
        }
        select(target);
        return true;
    }
    private boolean resumeLoadedSelection(int[] awakened){
        if(deferredStageSelection!=null)return false;
        if(parallelSelection!=null&&parallelMode())return finishLoadedSelection(parallelSelection.window(),awakened);
        return pendingSelection!=-1&&finishLoadedSelection(byId(pendingSelection),awakened);
    }
    private void selectTappedWindow(AppWindow w,Runnable after){
        select(w,after);
        // Unopened cards have no active displays to resume. Defer to the normal path if the
        // selection was blocked, a surface is missing or a previous launch is still in flight.
        if(!ending&&!w.removed&&!w.closing&&!w.ready&&w.load!=null&&pendingSelection==w.id
                &&!parallelMode()&&!stageSurfaceBlocksInput(w)){
            loads.confirmTap(w.load);
            scheduleLoads();
        }
    }
    private void select(AppWindow w){select(w,null);}
    private void select(AppWindow w,Runnable after){
        if(ending||w.removed||w.closing)return;
        if(stageSurfaceBlocksInput(w)){
            if(stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning){deferredStageSelection=w;deferredStageSelectionAfter=after;}
            else retryStageWindow(w);
            return;
        }
        if(parallelMode()){requestParallelSelection(w,focusedParallelCardId());return;}
        if(w.ready&&railPresentationBlocked()){pendingSelection=w.id;return;}
        resumeRailCard(w,()->{if(!parallelMode())selectNow(w,after);},null,w,true);
    }
    private void selectNow(AppWindow w,Runnable after){
        if(ending||w.removed||w.closing)return;
        if(w.ready&&railPresentationBlocked()){pendingSelection=w.id;return;}
        keyboard.release(service,session);
        if(draft!=null)draft.options(draft.snapshot().options.remember(w.component));
        if(!w.ready){
            saveState();arrange(true);refreshDock();
            pendingSelection=w.id;
            boolean wasFailed=w.failed;
            ensureCardLoading(w,true,true);
            if(!wasFailed&&w.available){notice("正在打开 "+w.name);syncRailActivity();}
            return;
        }
        pendingSelection=-1;
        for(AppWindow other:windows)other.cancelTouch();
        AppWindow previous=primary();
        boolean wasPrimary=slots.primaryCard(w.id),selected=slots.select(w.id);
        if(selected){
            if(!wasPrimary&&previous!=null){
                for(AppWindow outgoing:cardMembers(previous)){
                    if(outgoing.wakeGate.pending()){
                        outgoing.resetWakeState();
                        if(outgoing.wakeCoverShown){outgoing.wakeCoverShown=false;outgoing.showFrame();}
                    }
                }
            }
            boolean stale=cardHasStaleCanvas(w.id);
            boolean orientationChanged=!wasPrimary&&stale&&cardHasOrientationMismatch(w.id);
            presentation.deferPrimaryCanvas(wasPrimary,stale&&!orientationChanged);arrange(true);
            if(!wasPrimary)finishSplitPreview();
            if(orientationChanged){
                resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,presentation.workspaceFullscreen(),true);
            }
            ensureCardLoading(w,true);
            if(!wasPrimary)prepareOutgoingFrame(previous);
            android.util.Log.i("WorkbenchScene","SELECT id="+w.id+" display="+w.display+" at="+SystemClock.uptimeMillis());
        }
        focusCurrent();updateTitle();refreshDock();saveState();if(appPanel!=null)appPanel.refresh();
        activityProbe.markActive(SystemClock.uptimeMillis());
        if(after!=null)after.run();syncRailActivity();
    }
    private String focusedParallelCardId(){
        WorkspaceCard card=slots.card(parallelFocus==null?slots.primary():parallelFocus.id);
        return parallelTiles.replacementTarget(card==null?null:card.id);
    }
    private int focusedParallelTile(){return parallelTiles.indexOf(focusedParallelCardId());}
    private void requestParallelSelection(AppWindow w,String targetCardId){
        requestParallelSelection(w,targetCardId,false);
    }
    private void requestParallelSelection(AppWindow w,String targetCardId,boolean drop){
        requestParallelSelection(w,targetCardId,drop,false);
    }
    private void requestParallelSelection(AppWindow w,String targetCardId,boolean drop,boolean addedForDrop){
        if(ending||w.removed||w.closing)return;
        ParallelSelection selected=new ParallelSelection(w,targetCardId,drop,addedForDrop);
        parallelSelection=selected;
        resumeRailCard(w,()->{
            if(parallelSelection!=selected)return;
            if(w.ready){commitParallelSelection(selected);return;}
            if(!drop&&parallelTile(w)>=0){focusParallelWindow(w);applyParallelFrame();focusCurrent();}
            boolean wasFailed=w.failed;
            ensureCardLoading(w,true,true);
            if(!wasFailed&&w.available)notice("正在打开 "+w.name);
        },()->{if(parallelSelection==selected)parallelSelection=null;},w);
    }
    private void failParallelSelection(AppWindow w){
        if(parallelSelection==null||parallelSelection.window()!=w)return;
        parallelSelection=null;parallelInsertPreviewSlot=-1;applyParallelResizePreview();
        notice("暂时无法打开 "+w.name);
    }
    private void commitParallelSelection(ParallelSelection selected){
        if(parallelSelection!=selected||!parallelMode()||railPresentationBlocked())return;
        parallelSelection=null;
        AppWindow w=selected.window();
        if(w.removed||w.closing||!w.ready)return;
        syncParallelTiles();
        WorkspaceCard card=slots.card(w.id);
        if(card==null)return;
        if(selected.addedForDrop()&&!ParallelSession.ADD_NEW.equals(selected.targetCardId()))parallelTiles.conceal(card.id);
        boolean revealed;
        if(selected.drop()){
            revealed=parallelTiles.drop(card.id,selected.targetCardId());
            parallelInsertPreviewSlot=-1;
            if(!revealed){applyParallelResizePreview();return;}
        }else revealed=parallelTiles.reveal(card.id,selected.targetCardId());
        if(parallelTile(w)<0)return;
        focusParallelWindow(w);
        syncParallelVisibleToDraft(false);
        if(revealed){
            setParallelControlsVisible(false);
        }
        if(revealed||layoutDirty){liveReflow=true;layoutDirty=true;relayout(true);}
        else applyParallelFrame();
        focusCurrent();refreshDock();saveState();
        if(appPanel!=null)appPanel.refresh();
        syncRailActivity();
    }
    private void focusParallelWindow(AppWindow w){focusParallelWindow(w,true);}
    private void focusParallelWindow(AppWindow w,boolean updateDock){
        if(parallelFocus==w)return;
        AppWindow previous=parallelFocus==null?inputTarget():parallelFocus;
        keyboard.release(service,session);
        if(previous!=null&&previous!=w)previous.cancelTouch();
        parallelFocus=w;
        syncFocusedScreenOn();
        if(updateDock)refreshDock();
    }
    private void notice(String message){if(!ending)Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    private void updateTitle(){
        AppWindow current=primary();
        if(current!=null){
            String name=cardName(current);
            toolbar.appName(name);
            if(topRailHandle!=null)topRailHandle.appName(name);
        }
        if(sideSecondaryShown())bindSideSecondaryAction(current);
    }
    private boolean parallelMode(){return presentation.parallelMode();}
    private boolean iconRail(){return style.cardMode==WorkspaceStyle.CARDS_ICONS;}
    private boolean railHidden(){return style.railHidden;}
    private boolean horizontalRail(){return layout().horizontalRail();}
    private boolean bottomRail(){return layout().bottomRail();}
    private boolean topHandleMenu(){return !parallelMode()&&layout().usesTopHandle();}
    private float sideTilt(){return layout().sideTilt();}
    private void syncParallelTiles(){
        parallelTiles.sync(slots.activeCardIds());
        if(parallelMode()&&started&&!restoring&&draft!=null)syncParallelVisibleToDraft(false);
    }
    private boolean syncParallelVisibleToDraft(boolean saveImmediately){
        if(draft==null||!started||restoring||!parallelMode())return false;
        WorkspaceDefinition currentDef=draft.snapshot();
        WorkspaceOptions current=currentDef.options;
        boolean optionsMatch=parallelTiles.matchesVisible(current.parallelVisibleCards);
        boolean orderMatches=optionsMatch&&cardsStartWith(currentDef.cards,current.parallelVisibleCards);
        if(optionsMatch&&orderMatches)return false;
        List<String> visible=parallelTiles.visibleCardIds();
        boolean changed=slots.orderCardsFront(visible);
        if(!optionsMatch){
            WorkspaceOptions updated=draft.snapshot().options.parallelVisibleCards(visible);
            if(updated!=draft.snapshot().options){
                draft.options(updated);
                changed=true;
            }
        }
        if(changed&&saveImmediately)saveState();
        return changed;
    }
    private static boolean cardsStartWith(List<WorkspaceCard> cards,List<String> prefix){
        if(cards.size()<prefix.size())return false;
        for(int i=0;i<prefix.size();i++)if(!cards.get(i).id.equals(prefix.get(i)))return false;
        return true;
    }
    private int parallelTile(AppWindow w){
        WorkspaceCard card=slots.card(w.id);int actual=card==null?-1:parallelTiles.indexOf(card.id);
        int count=Math.min(ParallelSession.MAX_VISIBLE,parallelTiles.size()+(parallelInsertPreviewSlot>=0?1:0));
        return ParallelSession.displayedSlot(actual,parallelInsertPreviewSlot,count);
    }
    private StageLayout layout(){
        float uiDensity=getResources().getDisplayMetrics().density;
        boolean dockVisible=draft==null||draft.snapshot().options.dockVisible;
        boolean dockAutoHide=draft!=null&&draft.snapshot().options.dockAutoHide;
        if(geometry==null||!geometry.matches(scene.getWidth(),scene.getHeight(),uiDensity,presentation.workspaceFullscreen(),slots.size(),style,sideSecondaryActionVisible)
                ||geometryDockVisible!=dockVisible||geometryDockAutoHide!=dockAutoHide){
            geometry=new StageLayout(scene.getWidth(),scene.getHeight(),uiDensity,presentation.workspaceFullscreen(),slots.size(),style,sideSecondaryActionVisible);
            StageLayout normalCanvas=canvasLayout();
            StageLayout.Bounds normalPrimary=normalCanvas.canvasTarget(0,0);
            geometry.railAspectRatio=normalPrimary.width()/normalPrimary.height();
            geometry.railReferenceHeight=normalCanvas.railHeight();
            geometryDockVisible=dockVisible;
            geometryDockAutoHide=dockAutoHide;
        }
        geometry.dockInset=dockShown&&presentation.showsDock()?dp(geometry.dockInsetDp()):0;
        geometry.dockRevealWidth=geometry.bottomRail()&&dockReveal!=null&&presentation.showsDock()
                &&dockVisibility.revealAvailable()?dockReveal.getLayoutParams().width:0;
        return geometry;
    }
    private StageLayout canvasLayout(){return canvasLayout(false);}
    private StageLayout canvasLayout(boolean fullscreen){
        // The laid-out scene is authoritative: WindowMetrics can report different bar insets.
        // A fullscreen cold start or rotation has no measured normal rail reference yet.
        float uiDensity=getResources().getDisplayMetrics().density;
        int width,height;
        if(fullscreen){width=Math.max(1,scene.getWidth());height=Math.max(1,scene.getHeight());}
        else if(normalScene.resolve(backdropHost.getWidth(),backdropHost.getHeight(),uiDensity,
                presentation.immersive(),scene.getWidth(),scene.getHeight())){
            width=normalScene.width();height=normalScene.height();
        }else{
            android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
            WindowInsets metricsInsets=backdropHost.getRootWindowInsets();
            if(metricsInsets==null)metricsInsets=WindowCompat.currentWindowInsets(this,backdropHost);
            android.graphics.Insets safe=metricsInsets!=null
                    ?InsetBackdropHost.safeInsets(metricsInsets,bounds.width(),bounds.height(),uiDensity)
                    :android.graphics.Insets.NONE;
            width=Math.max(1,bounds.width()-safe.left-safe.right);height=Math.max(1,bounds.height()-safe.top-safe.bottom);
        }
        StageLayout cached=fullscreen?fullscreenCanvasGeometry:normalCanvasGeometry;
        if(cached==null||!cached.matches(width,height,uiDensity,fullscreen,slots.size(),style,sideSecondaryActionVisible)){
            cached=new StageLayout(width,height,uiDensity,fullscreen,slots.size(),style,sideSecondaryActionVisible);
            if(fullscreen)fullscreenCanvasGeometry=cached;else normalCanvasGeometry=cached;
        }
        cached.dockInset=reservesDockCanvas(cached)?dp(cached.dockInsetDp()):0;
        return cached;
    }
    private boolean reservesDockCanvas(StageLayout targetLayout){
        if(draft==null)return targetLayout.reservesDockCanvas(true,false);
        WorkspaceOptions options=draft.snapshot().options;
        return targetLayout.reservesDockCanvas(options.dockVisible,options.dockAutoHide);
    }
    private float railLeft(){return layout().railLeft();}
    private float railRight(){return layout().railRight();}
    private float railTop(){return layout().railTop();}
    private int sceneGap(){return layout().gap();}
    private float railBottom(){return layout().railBottom();}
    private float railWidth(){return layout().railWidth();}
    private int railEntries(){return layout().railEntries();}
    private void clampRail(){railOffset=layout().clampOffset(railOffset);}
    private void scrollRailTo(float offset){
        float next=layout().clampOffset(offset);
        // A gesture can take over a still-moving card even at the edge.
        if(next==railOffset&&!animating&&lastFrameNanos==0&&!layoutDirty&&!resizing)return;
        railOffset=next;
        arrange(false);
    }
    private StageLayout.Bounds target(int slot){return layout().target(slot,railOffset);}
    private StageLayout.Bounds visualTarget(int slot){return layout().target(slot,railOffset,true);}
    private StageLayout.Bounds cardTarget(AppWindow w){
        WorkspaceCard card=slots.card(w.id);
        return layout().target(slots.slotOf(w.id),railOffset,card!=null&&card.effectiveFreeform());
    }
    private boolean canResizeParallel(){
        return parallelMode()&&scene.getWidth()>0&&!ending&&!paused&&!stopped&&!externalPicker
                &&parallelResizeAxis==null&&!animating&&!trackingRail&&!dockDragging
                &&(activeDialog==null||!activeDialog.isShowing())&&(splitDivider==null||!splitDivider.dragging());
    }
    private boolean beginParallelResize(Axis axis){
        if(!canResizeParallel())return false;
        ParallelLayout.Preset preset=parallelLayout(false).preset();
        if(preset==null)return false;
        for(AppWindow w:windows)w.cancelTouch();
        parallelResizePreset=preset;
        parallelResizeAxis=axis;
        parallelResizePending=parallelResizePreview=presentation.parallelFraction(preset,axis);
        ParallelLayout geometry=parallelLayout(false);
        List<String> affected=new ArrayList<>();
        for(AppWindow w:windows){
            int tile=parallelTile(w);
            if(tile>=0&&geometry.tileTouchesDivider(tile,axis))affected.add(w.windowId);
        }
        beginSplitResizeMaskDrag(affected);
        syncDisplayMirrors();
        return true;
    }
    private float[] displayedFractions(ParallelLayout.Preset preset,boolean preview){
        presentation.copyParallelFractions(preset,parallelFractionScratch);
        if(preview&&parallelResizeAxis!=null&&parallelResizePreset==preset){
            parallelFractionScratch[parallelResizeAxis.ordinal()]=parallelResizePreview;
        }
        return parallelFractionScratch;
    }
    private int parallelTileCount(){
        return Math.min(ParallelSession.MAX_VISIBLE,parallelTiles.size()+(parallelInsertPreviewSlot>=0?1:0));
    }
    private ParallelLayout.Preset resolvedParallelPreset(int count){
        return ParallelLayout.resolvePreset(count,scene.getHeight()>scene.getWidth(),
                presentation.parallelPairAxis(),presentation.parallelPreset(count));
    }
    private ParallelLayout parallelLayout(boolean preview){
        int count=parallelTileCount();
        ParallelLayout.Preset preset=resolvedParallelPreset(count);
        return new ParallelLayout(scene.getWidth(),scene.getHeight(),getResources().getDisplayMetrics().density,count,
                displayedFractions(preset,preview),presentation.parallelPairAxis(),preset);
    }
    private void previewParallelResize(Axis axis,float coordinate){
        ParallelLayout committed=parallelLayout(false);
        float next=committed.constrainedFraction(axis,committed.fractionFor(axis,coordinate));
        if(next==parallelResizePending)return;
        parallelResizePending=next;
        if(parallelResizeFramePending)return;
        parallelResizeFramePending=true;
        Choreographer.getInstance().postFrameCallback(parallelResizeFrame);
    }
    private void applyParallelResizePreview(){
        ParallelLayout geometry=parallelLayout(true);
        for(AppWindow w:windows){
            if(w==parallelDragWindow||parallelTile(w)<0)continue;
            StageLayout.Bounds pane=windowTarget(w,geometry);
            if(w.x.value==pane.left&&w.y.value==pane.top&&w.width.value==pane.width()
                    &&w.height.value==pane.height())continue;
            if(splitResizeMask.isDragging())splitResizeMask.includeDraggedWindow(w.windowId);
            w.x.snap(pane.left);w.y.snap(pane.top);w.width.snap(pane.width());w.height.snap(pane.height());
            applyParallelWindowPose(w);
        }
        syncSplitResizeOverlayBounds();
        updateParallelDividers(geometry);
    }
    private void stopParallelResizeFrame(){
        if(!parallelResizeFramePending)return;
        Choreographer.getInstance().removeFrameCallback(parallelResizeFrame);
        parallelResizeFramePending=false;
    }
    private void finishParallelResize(boolean commit){
        stopParallelResizeFrame();
        Axis axis=parallelResizeAxis;
        ParallelLayout.Preset preset=parallelResizePreset;
        if(axis==null||preset==null){parallelResizeAxis=null;parallelResizePreset=null;return;}
        float saved=presentation.parallelFraction(preset,axis);
        if(commit){
            parallelResizeAxis=null;parallelResizePreset=null;
            boolean applied=applyParallelFraction(preset,axis,parallelResizePending,false);
            if(!applied&&parallelResizePreview!=saved)applyParallelResizePreview();
            finishUncommittedResize();
            syncDisplayMirrors();
        }else if(parallelResizePreview==saved){
            parallelResizeAxis=null;parallelResizePreset=null;
            finishUncommittedResize();
            syncDisplayMirrors();
        }else{
            parallelResizeReturn=ValueAnimator.ofFloat(parallelResizePreview,saved);
            parallelResizeReturn.setDuration(160);
            parallelResizeReturn.setInterpolator(new android.view.animation.DecelerateInterpolator());
            parallelResizeReturn.addUpdateListener(animation->{
                parallelResizePreview=(float)animation.getAnimatedValue();
                applyParallelResizePreview();
            });
            parallelResizeReturn.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation){
                    parallelResizeReturn=null;parallelResizeAxis=null;parallelResizePreset=null;
                    finishUncommittedResize();
                    syncDisplayMirrors();
                }
            });
            parallelResizeReturn.start();
        }
    }
    private void cancelParallelResize(){
        parallelDividers.cancel();
        if(parallelResizeReturn==null)return;
        parallelResizeReturn.cancel();
        applyParallelResizePreview();
    }
    private boolean applyParallelFraction(ParallelLayout.Preset preset,Axis axis,float fraction,boolean animate){
        if(!presentation.setParallelFraction(preset,axis,fraction))return false;
        saveParallelLayouts();
        liveReflow=true;
        layoutDirty=true;
        // Double-tap reset and keyboard steps resize the same panes as a drag.
        parallelResizeCommitting=true;
        try{relayout(animate);}
        finally{parallelResizeCommitting=false;}
        return true;
    }
    private void arrange(boolean animate){
        if(scene==null||scene.getWidth()==0)return;
        boolean parallel=parallelMode();
        if(parallel){
            syncParallelTiles();
            if(parallelResizeAxis!=null)animate=false;
        }
        clampRail();if(!animate)stopAnimation();
        ParallelLayout tiles=parallel?parallelLayout(true):null;
        boolean moving=false;
        for(AppWindow w:windows){StageLayout.Bounds to=windowTarget(w,tiles);WorkspaceCard card=slots.card(w.id);
            if(w.width.value==0){w.x.snap(to.left);w.y.snap(to.top+dp(12));w.width.snap(to.width()*.96f);w.height.snap(to.height()*.96f);}
            boolean flatGroup=card.effectiveFreeform();
            float tilt=parallelMode()||slots.primaryCard(w.id)||flatGroup?0:sideTilt();
            if(animate&&!(parallelMode()&&w.parallelHidden)){w.x.target(to.left);w.y.target(to.top);w.width.target(to.width());w.height.target(to.height());w.tilt.target(tilt);}
            else{w.x.snap(to.left);w.y.snap(to.top);w.width.snap(to.width());w.height.snap(to.height());w.tilt.snap(tilt);}
            if(animate)moving|=w.x.moving()||w.y.moving()||w.width.moving()||w.height.moving()
                    ||w.tilt.moving()||w.sweep.moving()||w.sweepY.moving();
            w.setTranslationZ(slots.primaryCard(w.id)?dp(12):dp(4));w.badge.setTranslationZ(dp(20));
            if(!parallelMode())w.badge.describe(cardName(w),card.apps.size());
        }
        updateTitle();
        syncAppRequestedOrientation();
        syncSystemGestureExclusion();
        if(!animate||(!moving&&!animating&&!fullscreenMotion.active())){
            if(!resizing&&!canvasSettling()){liveReflow=false;styleResizeFillPending=false;}
            if(!railDragArmed)for(AppWindow w:windows)w.railDragging=false;
            finishFullscreenContent();
            applyFrame();adaptFullscreenPrimary();return;
        }
        startAnimation();
    }
    private void startAnimation(){
        if(animating||ending)return;
        // Subsequent frames have already checked the mirrors in applyFrame().
        if(lastFrameNanos==0&&!shouldHoldMirrorsForOpaqueMask())retainStationaryPrimaryMirrors();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(lastFrameNanos==0)animationFrames=0;
        animating=true;
        if(lastFrameNanos==0||appliedRefreshRate!=refreshRatePolicy.maxRefreshRate())syncHostRefreshRate(false);
        Choreographer.getInstance().postFrameCallback(animation);
    }
    private void animateFrame(long time){
        if(!animating||ending)return;animating=false;
        // A commit that stalls the first frame must not advance the spring by the whole stall:
        // the first frame after startAnimation only presents the current pose.
        double dt=lastFrameNanos==0?0:(time-lastFrameNanos)/1e9;lastFrameNanos=time;boolean moving=false;animationFrames++;
        motionFrame.prepare(dt);
        List<AppWindow> finished=null;
        for(AppWindow w:windows){
            boolean windowMoving=w.x.step(motionFrame);windowMoving|=w.y.step(motionFrame);windowMoving|=w.width.step(motionFrame);windowMoving|=w.height.step(motionFrame);windowMoving|=w.tilt.step(motionFrame);
            boolean swiping=w.sweep.step(motionFrame)|w.sweepY.step(motionFrame);windowMoving|=swiping;moving|=windowMoving;
            if(w.railDragging&&!windowMoving&&!railDragArmed)w.railDragging=false;
            if(w.closing&&(!swiping||closingCardExited(w))){if(finished==null)finished=new ArrayList<>();finished.add(w);}
        }
        moving|=stepFullscreenChrome(dt);
        if(!moving)finishFullscreenContent();
        frameMoving=moving;
        try{applyFrame();}finally{frameMoving=false;}
        if(finished!=null)for(AppWindow w:finished)remove(w);
        if(moving)startAnimation();
        else if(!animating){
            lastFrameNanos=0;
            if(!resizing&&!canvasSettling()){liveReflow=false;styleResizeFillPending=false;}
            adaptFullscreenPrimary();
            if(parallelMode())applyParallelFrame();else updateSplitDivider();
            saveState();syncRailActivity();discardPreparedFrame();
            syncHostRefreshRate(false);updateSecureWindowBanner();syncDisplayMirrors();
        }
    }
    private void stopAnimation(){
        discardPreparedFrame();
        animating=false;lastFrameNanos=0;finishFullscreenChrome();Choreographer.getInstance().removeFrameCallback(animation);syncHostRefreshRate(false);syncDisplayMirrors();
        // A cancelled spring has no final animateFrame() to request the settled snapshot.
        if(sceneDiagnostics!=null)sceneDiagnostics.scheduleIfIdle();
    }
    private void applyFrame(){
        backdropHost.scene.invalidateFolderBackdrop();
        if(splitPreview!=null||trackingRail||movingWindow!=null||parallelMode())portraitHint.hide();
        if(splitPreview!=null||trackingRail||movingWindow!=null){secureWindowBanner.hide();imeCompatBanner.hide();}
        if(parallelMode()){applyParallelFrame();return;}
        boolean railHiddenMode=railHidden();
        StageLayout frameLayout=layout();
        boolean horizontalRailMode=frameLayout.horizontalRail();
        float dismissDirection=(horizontalRailMode?frameLayout.bottomRail():style.railRight)?1f:-1f;
        boolean railOverMirror=false;
        WorkspaceCard measuredCard=null;
        StageLayout.Bounds measuredBounds=null;
        WorkspaceCard touchedCard=trackingRail&&touchedSide!=null?slots.card(touchedSide.id):null;
        for(AppWindow w:windows){
            w.parallelHidden=false;
            WorkspaceCard card=slots.card(w.id);boolean side=!slots.primaryCard(w.id),iconCard=side&&iconRail();
            boolean railHiddenSide=side&&railHiddenMode;
            boolean sharedSplit=side&&!railHiddenMode&&card.apps.size()>1&&!card.effectiveFreeform()&&!iconCard;
            if(side&&!railHiddenMode&&!iconCard&&card.apps.size()>1&&measuredCard!=card){
                measuredBounds=currentCardBounds(card);
                measuredCard=card;
            }
            StageLayout.Bounds groupBounds=measuredCard==card?measuredBounds:null;
            boolean visible=!railHiddenSide;
            // INVISIBLE/GONE detaches a TextureView's SurfaceTexture. Icon-only and hidden rail
            // cards keep their live target attached and transparent while remaining non-interactive.
            boolean radialHighlighted=side&&railRadialMenu!=null&&railRadialMenu.isHighlighting(card.id);
            float baseZ=!side?dp(12)+dp(24)*card.placements.get(w.windowId).order/Math.max(1,card.apps.size()):dp(4);
            if(slots.primary()==w.id)baseZ=dp(40);
            if(radialHighlighted)baseZ=dp(RailRadialMenu.FOCUSED_CARD_Z_DP);
            else if(w.railDragging)baseZ=dp(44);
            else if(side&&(w.closing||(touchedCard==card&&(Math.abs(w.sweep.value)>.5||Math.abs(w.sweepY.value)>.5))))baseZ=dp(22);
            if(w.getTranslationZ()!=baseZ)w.setTranslationZ(baseZ);
            float badgeZ=radialHighlighted?dp(RailRadialMenu.FOCUSED_BADGE_Z_DP):dp(20);
            if(w.badge.getTranslationZ()!=badgeZ)w.badge.setTranslationZ(badgeZ);
            boolean chromeVisible=!side&&card.effectiveFreeform();
            w.chrome.setVisibility(chromeVisible?View.VISIBLE:View.GONE);
            if(chromeVisible)w.chrome.position((float)(w.x.value+w.sweep.value),(float)(w.y.value+w.sweepY.value),(float)w.width.value,(float)w.height.value,baseZ+dp(1));
            w.setImportantForAccessibility(!railHiddenSide&&!iconCard&&!(side&&w.activityPaused)?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            float width=(float)w.width.value,height=(float)w.height.value;
            if(width<=0||height<=0)continue;
            float x=(float)(w.x.value+w.sweep.value),y=(float)(w.y.value+w.sweepY.value);
            if(card.id.equals(fullscreenContentCard)&&!previewing(w)){
                // The pane follows the layout spring. Its live image still has the aspect ratio
                // of the last committed buffer until the new one is presented.
                StageLayout.Bounds content=StageLayout.fitCanvas(new StageLayout.Bounds(x,y,x+width,y+height),w.canvasWidth,w.canvasHeight);
                x=content.left;y=content.top;width=content.width();height=content.height();
            }
            if(previewing(w))w.pose.applyBounds(w,x,y,width,height,w.canvasWidth,w.canvasHeight);
            else if(horizontalRailMode){
                if(sharedSplit)w.pose.applyHorizontalWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameLayout.perspectiveCenterX(),groupBounds.height(),frameLayout.bottomRail()?groupBounds.bottom:groupBounds.top);
                else w.pose.applyHorizontalWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameLayout.perspectiveCenterX());
            }else if(sharedSplit)w.pose.applyWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,presentedPerspectiveHorizon(),groupBounds.width(),style.railRight?groupBounds.right:groupBounds.left);
            else w.pose.applyWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,presentedPerspectiveHorizon());
            boolean coverCropEligible=!w.portraitCanvas&&!card.effectiveFreeform();
            boolean allowCoverCrop=!previewing(w)&&!iconCard&&!railHiddenSide
                    &&((side&&(w.canvasStale||coverCropEligible))
                       ||(!side&&(w.canvasStale||(coverCropEligible&&(card.apps.size()==1||w.cropApplied)))&&!presentation.workspaceFullscreen()));
            w.syncContentCrop(allowCoverCrop,width,height);
            w.syncOutline();
            boolean settledSide=side&&!railHiddenMode&&!w.railDragging&&!radialHighlighted&&Math.abs(w.width.value-windowTarget(w).width())<1;
            if(settledSide){
                if(horizontalRailMode){
                    float scaleX=width/w.canvasWidth;
                    int clipLeft=Math.max(0,Math.min(w.canvasWidth,(int)Math.ceil((railLeft()-x)/scaleX)));
                    int clipRight=Math.max(clipLeft,Math.min(w.canvasWidth,(int)Math.floor((railRight()-x)/scaleX)));
                    w.syncClipBounds(true,clipLeft,0,clipRight,w.canvasHeight);
                }else{
                    float scaleY=height/w.canvasHeight;
                    int top=Math.max(0,Math.min(w.canvasHeight,(int)Math.ceil((presentedRailTop()-y)/scaleY)));
                    int bottom=Math.max(top,Math.min(w.canvasHeight,(int)Math.floor((presentedRailBottom()-y)/scaleY)));
                    w.syncClipBounds(true,0,top,w.canvasWidth,bottom);
                }
            }
            else w.syncClipBounds(false,0,0,0,0);
            w.refreshSample.setVisibility(!side,side&&!railHiddenSide&&!iconCard
                    &&(!w.clipApplied||!w.cachedClip.isEmpty()));
            float outward=dismissDirection*(float)(horizontalRailMode?w.sweepY.value:w.sweep.value);
            // The card may still be lifted while an async resume is pending, or move inward
            // after an outward swipe locked the gesture. Follow the rendered pose until rest.
            if(w.railDragging||(side&&outward<0f))railOverMirror=true;
            float dismissOffset=horizontalRailMode?Math.max(0f,outward):Math.abs(outward);
            float dismissExtent=horizontalRailMode?Math.max(dp(40),(float)w.height.value*.85f+dp(12)):Math.max(dp(40),(float)w.width.value*.85f+dp(12));
            float alpha=w.railDragging||radialHighlighted?1:1-Math.min(.96f,dismissOffset/dismissExtent);
            // Share the cue with the badge and keep it through fly-out, including split cards.
            if(w.closing||(railDismissReady&&touchedCard==card))alpha*=.64f;
            w.setAlpha(StagePresentation.previewAlpha(alpha,visible,iconCard,side&&w.activityPaused));
            w.badge.setPausedDescription(StagePresentation.describesRailPause(visible,side,iconCard,w.activityPaused));
            w.badge.setDeferredDescription(RailLazyLoadPolicy.describesDeferred(
                    visible,side,w.ready||w.requested||w.display>=0||w.load!=null||w.failed,w.available));
            w.badge.setPinnedActive(visible&&side&&railActivity.hasCardPinnedActive(card.id));
            boolean representative=slots.representative(w.id)==w.id;
            if(!representative||!side||railHiddenMode){
                if(w.badge.getVisibility()!=View.INVISIBLE)w.badge.setVisibility(View.INVISIBLE);
                continue;
            }
            float maxTilt=horizontalRailMode?StageLayout.HORIZONTAL_PITCH:StageLayout.SIDE_YAW;
            w.badge.setAlpha(iconCard||style.flatRail||card.effectiveFreeform()?alpha:alpha*Math.min(1,Math.abs((float)w.tilt.value)/maxTilt));
            boolean split=card.apps.size()>1;
            int badgeSize=iconCard?Math.round(layout().railBadgeSize())
                    :StageLayout.railPreviewBadgeSize(layout().railBadgeSize(),getResources().getDisplayMetrics().density,horizontalRailMode);
            FrameLayout.LayoutParams badgeLayout=(FrameLayout.LayoutParams)w.badge.getLayoutParams();
            if(badgeLayout.width!=badgeSize||badgeLayout.height!=badgeSize){badgeLayout.width=badgeSize;badgeLayout.height=badgeSize;w.badge.setLayoutParams(badgeLayout);}
            float badgeX,badgeY;
            if(iconCard&&split){
                StageLayout.Bounds badgeBounds=target(slots.slotOf(w.id));
                badgeX=badgeBounds.left+(badgeBounds.width()-badgeSize)/2;
                badgeY=badgeBounds.top+(badgeBounds.height()-badgeSize)/2;
            }
            else if(horizontalRailMode&&!iconCard){
                if(Math.abs((float)w.tilt.value)<.01f){
                    float cardLeft=split?groupBounds.left:x;
                    float cardTop=split?groupBounds.top:y;
                    badgeX=cardLeft+dp(4);
                    badgeY=cardTop+dp(4);
                }else{
                    if(split){
                        float scale=width/w.canvasWidth,scaleY=height/w.canvasHeight;
                        w.badgeAnchor[0]=(groupBounds.left-x)/scale;
                        w.badgeAnchor[1]=(groupBounds.top-y)/scaleY;
                        w.badge.setAlpha(alpha);
                    }else{
                        w.badgeAnchor[0]=0;
                        w.badgeAnchor[1]=0;
                    }
                    w.getMatrix().mapPoints(w.badgeAnchor);
                    badgeX=w.getLeft()+w.badgeAnchor[0]+dp(4);
                    badgeY=w.getTop()+w.badgeAnchor[1]+dp(4);
                }
            }
            else{
                if(split){
                    float scale=width/w.canvasWidth,scaleY=height/w.canvasHeight;
                    w.badgeAnchor[0]=(groupBounds.left-x)/scale;w.badgeAnchor[1]=(groupBounds.bottom-y)/scaleY;w.badge.setAlpha(alpha);
                }else{
                    w.badgeAnchor[0]=iconCard?w.canvasWidth/2f:0;w.badgeAnchor[1]=iconCard?w.canvasHeight/2f:w.canvasHeight;
                }
                w.getMatrix().mapPoints(w.badgeAnchor);badgeX=w.getLeft()+w.badgeAnchor[0]+dp(2);badgeY=w.getTop()+w.badgeAnchor[1]-badgeSize;
                if(iconCard){badgeX=w.getLeft()+w.badgeAnchor[0]-badgeSize/2f;badgeY=w.getTop()+w.badgeAnchor[1]-badgeSize/2f;}
            }
            boolean badgeInBounds=horizontalRailMode
                    ?badgeX>=railLeft()-1&&badgeX+badgeSize<=railRight()+1
                    :badgeY>=presentedRailTop()&&badgeY+badgeSize<=presentedRailBottom();
            w.badge.setVisibility(badgeInBounds?View.VISIBLE:View.INVISIBLE);
            w.badge.setTranslationX(badgeX);w.badge.setTranslationY(badgeY);
        }
        if(!stageChromeReady()){
            if(addCard.getVisibility()!=View.INVISIBLE)addCard.setVisibility(View.INVISIBLE);
        }else if(railHiddenMode){
            if(addCard.getVisibility()!=View.GONE)addCard.setVisibility(View.GONE);
            positionTopRailHandle();
        }else{
            StageLayout.Bounds card=target(Math.max(1,slots.size()));
            FrameLayout.LayoutParams layout=(FrameLayout.LayoutParams)addCard.getLayoutParams();int width=Math.max(1,Math.round(card.width())),height=Math.max(1,Math.round(card.height()));
            if(layout.width!=width||layout.height!=height){
                layout.width=width;layout.height=height;addCard.setLayoutParams(layout);
                syncAddCardChrome(width,height);
            }
            if(horizontalRailMode){
                addCardPose.applyHorizontal(addCard,card.left,card.top,1,height,sideTilt(),frameLayout.perspectiveCenterX());
            }else{
                addCardPose.apply(addCard,card.left,card.top,1,width,sideTilt(),presentedPerspectiveHorizon());
            }
            if(horizontalRail()){
                int clipLeft=Math.max(0,Math.min(width,(int)Math.ceil(railLeft()-card.left))),clipRight=Math.max(clipLeft,Math.min(width,(int)Math.floor(railRight()-card.left)));
                if(!addCardClipApplied||addCardClip.left!=clipLeft||addCardClip.top!=0||addCardClip.right!=clipRight||addCardClip.bottom!=height){
                    addCardClip.set(clipLeft,0,clipRight,height);
                    addCardClipApplied=true;
                    addCard.setClipBounds(addCardClip);
                }
                addCard.setVisibility(clipRight>clipLeft?View.VISIBLE:View.INVISIBLE);
                positionTopRailHandle();
            }else{
                int top=Math.max(0,Math.min(height,(int)Math.ceil(presentedRailTop()-card.top))),bottom=Math.max(top,Math.min(height,(int)Math.floor(presentedRailBottom()-card.top)));
                if(!addCardClipApplied||addCardClip.left!=0||addCardClip.top!=top||addCardClip.right!=width||addCardClip.bottom!=bottom){
                    addCardClip.set(0,top,width,bottom);
                    addCardClipApplied=true;
                    addCard.setClipBounds(addCardClip);
                }
                addCard.setVisibility(bottom>top?View.VISIBLE:View.INVISIBLE);
            }
        }
        parallelDividers.showDropTarget(null,null);
        parallelDividers.showAddTarget(null);
        parallelDividers.update(null,.5f,.5f,.5f);
        parallelWindowControls.update(null,java.util.Collections.emptyList(),java.util.Collections.emptyList(),StagePresentation.WindowMenus.HIDDEN,-1);
        syncSplitResizeOverlayBounds();
        updateSplitDivider();
        syncDisplayMirrors();
        backdropHost.scene.setRailOverMirror(railOverMirror&&anyDisplayMirrorActive);
    }
    private void syncAddCardChrome(int width,int height){
        float uiDensity=getResources().getDisplayMetrics().density;
        if(addCardBackground!=null){
            addCardBackground.setCornerRadius(StageLayout.addCardCornerRadiusPx(width,height,uiDensity));
        }
        int badgeSize=StageLayout.addCardBadgeSizePx(width,height,uiDensity);
        if(addBadge!=null){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)addBadge.getLayoutParams();
            if(lp.width!=badgeSize||lp.height!=badgeSize){lp.width=badgeSize;lp.height=badgeSize;addBadge.setLayoutParams(lp);}
        }
        if(addBadgeBackground!=null)addBadgeBackground.setCornerRadius(badgeSize*.5f);
        if(addBadgeIcon!=null){
            int iconSize=Math.max(1,Math.round(badgeSize*(20f/38f)));
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)addBadgeIcon.getLayoutParams();
            if(lp.width!=iconSize||lp.height!=iconSize){lp.width=iconSize;lp.height=iconSize;addBadgeIcon.setLayoutParams(lp);}
        }
    }
    private void applyParallelFrame(){
        backdropHost.scene.setRailOverMirror(false);
        for(AppWindow w:windows){
            w.syncContentCrop(false,0f,0f);
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            w.parallelHidden=parallelTile(w)<0;
            w.refreshSample.setVisibility(!w.parallelHidden,false);
            w.setImportantForAccessibility(w.parallelHidden?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            if(w==parallelDragWindow){
                applyParallelWindowPose(w);
                continue;
            }
            boolean hoverDim=dockDragging&&parallelDropTarget!=null
                    &&!ParallelSession.isInsertionTarget(parallelDropTarget)
                    &&!ParallelSession.ADD_NEW.equals(parallelDropTarget)
                    &&slots.card(w.id)!=null&&parallelDropTarget.equals(slots.card(w.id).id);
            w.setAlpha(w.parallelHidden?0:hoverDim?.82f:1f);
            if(w.parallelHidden){
                // TextureView keeps its attached buffer while another card occupies the tile.
                w.setTranslationX(-scene.getWidth()-w.canvasWidth);
                continue;
            }
            w.setTranslationZ(dp(4));
            w.syncClipBounds(false,0,0,0,0);
            applyParallelWindowPose(w);
        }
        addCard.setVisibility(View.INVISIBLE);
        syncSplitResizeOverlayBounds();
        updateParallelDividers(lastFrameNanos==0?parallelLayout(true):null);
        updateSplitDivider();
        syncDisplayMirrors();
    }
    private void applyParallelWindowPose(AppWindow w){
        if(w.width.value>0&&w.height.value>0)w.pose.applyBounds(w,(float)w.x.value,(float)w.y.value,
                (float)w.width.value,(float)w.height.value,w.canvasWidth,w.canvasHeight);
        w.syncOutline();
    }
    private void updateParallelDividers(ParallelLayout geometry){
        updateParallelDropHighlight(geometry);
        parallelDividers.update(geometry,displayedFractions(geometry==null?null:geometry.preset(),true));
    }
    private void updateParallelDropHighlight(ParallelLayout geometry){
        int insertion=ParallelSession.insertionSlot(parallelDropTarget);
        int drop=insertion>=0?insertion:parallelTiles.indexOf(parallelDropTarget);
        StageLayout.Bounds dropBounds=ParallelSession.ADD_NEW.equals(parallelDropTarget)?parallelDropAddBounds()
                :(geometry==null||drop<0?null:geometry.tile(drop));
        StageLayout.Bounds addBounds=parallelDropSourceId==null||insertion>=0?null:parallelDropAddBounds();
        if(dockDragOverlay!=null&&dockDragOverlay.isActive()){
            parallelDividers.showDropTarget(null,null);
            parallelDividers.showAddTarget(null);
            dockDragOverlay.setDropTarget(dropBounds,parallelDropLabel);
            dockDragOverlay.setAddTarget(ParallelSession.ADD_NEW.equals(parallelDropTarget)?null:addBounds);
        }else{
            parallelDividers.showDropTarget(geometry==null||drop<0?null:geometry.tile(drop),parallelDropLabel);
            parallelDividers.showAddTarget(addBounds);
        }
        parallelWindowControls.update(insertion>=0?null:geometry,parallelTiles.visibleCardIds(),parallelSlotNames(),
                presentation.windowMenus(),focusedParallelTile());
    }
    private void updateSplitDivider(){
        if(splitDivider==null)return;AppWindow w=primary();WorkspaceCard card=w==null?null:slots.card(w.id);
        boolean visible=!parallelMode()&&card!=null&&card.apps.size()>1&&!card.effectiveFreeform()&&!resizing&&!canvasSettling()&&lastFrameNanos==0;
        if(!visible){splitDivider.setVisibility(View.GONE);splitDivider.cancel();return;}
        boolean fullscreenPrimary=presentation.workspaceFullscreen();
        StageLayout canvas=canvasLayout(fullscreenPrimary);StageLayout.Bounds reference=canvas.canvasTarget(0,0),target=target(0);
        StageLayout.Bounds area=fullscreenPrimary?StageLayout.mapMemberFill(target,reference,reference):StageLayout.mapMember(target,reference,reference);
        StageLayout.Bounds first=canvas.member(reference,0,card.weights,card.axis);
        boolean horizontal=first.height()==reference.height();float scale=horizontal?area.width()/reference.width():area.height()/reference.height();
        splitDivider.configure(card,area,horizontal,dp(4)*scale);splitDivider.setVisibility(View.VISIBLE);
    }
    private void beginRailDrag(boolean direct){
        beginRailDrag(direct,true);
    }
    private void beginRailDrag(boolean direct,boolean longPressHaptic){
        if(!trackingRail||touchedSide==null||railDragArmed)return;
        railDragArmed=true;railDragDirect=direct;main.removeCallbacks(armRailDrag);
        railReorderSlot=!direct&&railReorderEnabled()?slots.slotOf(touchedSide.id):-1;
        for(AppWindow member:cardMembers(touchedSide))member.railDragging=true;
        touchedSide.performHapticFeedback(longPressHaptic
                ?android.view.HapticFeedbackConstants.LONG_PRESS
                :android.view.HapticFeedbackConstants.CLOCK_TICK);
    }
    private void openRailRadialMenuFromHold(){
        if(!trackingRail||touchedSide==null||railDragArmed)return;
        AppWindow target=touchedSide;
        if(!showRailRadialMenu(target)){
            beginRailDrag(false);
            notice(railReorderEnabled()
                    ?(horizontalRail()?"左右拖动调整顺序 · 纵向拖入主区域合并":"上下拖动调整顺序 · 横向拖入主区域合并")
                    :"拖到主区域加入当前组");
            return;
        }
        railMenuHolding=true;
        railMenuHoldX=railGesture.dx+railMenuDownX;
        railMenuHoldY=railGesture.dy+railMenuDownY;
        target.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
    }
    private float railMenuDownX,railMenuDownY;
    private AppWindow physicalTargetForCard(AppWindow w){
        if(w==null)return null;
        if(w.display>0&&w.ready&&!w.removed&&!w.closing)return w;
        for(AppWindow member:cardMembers(w)){
            if(member.display>0&&member.ready&&!member.removed&&!member.closing)return member;
        }
        return null;
    }
    private StageLayout.Bounds cardBoundsForRadialMenu(AppWindow w,WorkspaceCard card){
        if(iconRail()&&w.badge.getVisibility()==View.VISIBLE&&w.badge.getWidth()>0&&w.badge.getHeight()>0){
            float l=w.badge.getTranslationX(),t=w.badge.getTranslationY();
            return new StageLayout.Bounds(l,t,l+w.badge.getWidth(),t+w.badge.getHeight());
        }
        StageLayout.Bounds b=card.apps.size()>1
                ?currentCardBounds(card)
                :new StageLayout.Bounds(
                        (float)(w.x.value+w.sweep.value),
                        (float)(w.y.value+w.sweepY.value),
                        (float)(w.x.value+w.sweep.value+w.width.value),
                        (float)(w.y.value+w.sweepY.value+w.height.value));
        if(horizontalRail()){
            float l=Math.max(railLeft(),b.left),r=Math.min(railRight(),b.right);
            if(r>l)return new StageLayout.Bounds(l,b.top,r,b.bottom);
        }else{
            float t=Math.max(presentedRailTop(),b.top),bt=Math.min(presentedRailBottom(),b.bottom);
            if(bt>t)return new StageLayout.Bounds(b.left,t,b.right,bt);
        }
        return b;
    }
    private boolean showRailRadialMenu(AppWindow w){
        if(ending||paused||parallelMode()||railHidden()||railRadialMenu==null||w==null||w.removed||w.closing)return false;
        if(activeDialog!=null&&activeDialog.isShowing())return false;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        if(card==null||slots.primaryCard(w.id))return false;
        AppWindow rep=byId(slots.representative(w.id));
        if(rep==null||rep.removed||rep.closing)rep=w;
        AppWindow target=rep;
        String cardId=card.id;
        String title=cardName(target);
        List<RailRadialMenu.Action> actions=new ArrayList<>();
        if(PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT)){
            boolean active=railActivity.isCardKeptActive(cardId);
            boolean globalKeep=railActivity.keepActive();
            WorkbenchIcon.Kind icon=WorkbenchIcon.Kind.LIVE;
            String desc=active
                    ?(globalKeep?"点击单独暂停 "+title:"已保持 "+title+" 活跃，点击恢复自动暂停")
                    :(globalKeep?"已单独暂停 "+title+"，点击恢复活跃":"保持 "+title+" 在侧栏活跃");
            actions.add(new RailRadialMenu.Action(icon,desc,active,false,()->toggleRailCardActive(target)));
        }
        AppWindow physicalTarget=PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)
                ?physicalTargetForCard(target):null;
        if(physicalTarget!=null){
            actions.add(new RailRadialMenu.Action(
                    WorkbenchIcon.Kind.PHYSICAL_SCREEN,
                    "在系统原屏幕打开 "+physicalTarget.name,
                    false,false,
                    ()->openOnPhysicalDisplay(physicalTarget)));
        }
        actions.add(new RailRadialMenu.Action(
                WorkbenchIcon.Kind.CLOSE,
                "关闭 "+title,
                false,true,
                ()->closeRailCard(target)));
        if(actions.isEmpty())return false;
        if(dockPopover!=null)dockPopover.dismiss();
        portraitHint.hide();
        secureWindowBanner.hide();
        keyboard.release(service,session);
        StageLayout.Bounds bounds=cardBoundsForRadialMenu(target,card);
        float safeBottom=scene.getHeight();
        if(dock!=null&&dock.getVisibility()==View.VISIBLE&&dockShown&&presentation.showsDock()&&dock.getTop()>0){
            safeBottom=Math.min(safeBottom,dock.getTop());
        }
        RailRadialMenuLayout.Placement placement=horizontalRail()
                ?(bottomRail()?RailRadialMenuLayout.Placement.BOTTOM_RAIL:RailRadialMenuLayout.Placement.TOP_RAIL)
                :(style.railRight?RailRadialMenuLayout.Placement.RIGHT_RAIL:RailRadialMenuLayout.Placement.LEFT_RAIL);
        railRadialMenu.show(cardId,bounds.left,bounds.top,bounds.right,bounds.bottom,
                0f,0f,scene.getWidth(),safeBottom,placement,actions);
        return railRadialMenu.isShowing();
    }
    private void toggleRailCardActive(AppWindow w){
        if(ending||w==null||w.removed||w.closing||parallelMode())return;
        if(!PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT))return;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        if(card==null||slots.primaryCard(w.id))return;
        boolean activeNow=railActivity.toggleCardActive(card.id);
        railActivityFailed=false;
        if(activeNow){
            ensureCardLoading(w,false);
        }
        applyFrame();
        refreshDock();
        syncRailActivity();
        String title=cardName(w);
        if(activeNow){
            notice(railActivity.keepActive()?"已恢复「"+title+"」保持活跃":"已保持「"+title+"」活跃");
        }else{
            notice(railActivity.keepActive()?"已单独暂停「"+title+"」":"已允许「"+title+"」自动暂停");
        }
    }
    private void closeRailCard(AppWindow w){
        if(ending||w==null||w.removed)return;
        List<AppWindow> members=new ArrayList<>(cardMembers(w));
        for(AppWindow member:members){
            if(!member.removed)remove(member);
        }
    }
    private AppWindow sideWindowAt(float localX,float localY){
        if(slots==null||windows.isEmpty())return null;
        boolean horizontalRailMode=horizontalRail();
        float pad=Math.min(dp(4),layout().railGap()*.35f);
        if(horizontalRailMode){
            if(localY<railTop()-pad||localY>railBottom()+dp(8))return null;
        }else{
            if(style.railRight?localX<scene.getWidth()-railWidth()-dp(8):localX>railWidth()+dp(8))return null;
        }
        for(AppWindow w:windows){
            if(w.removed||w.closing||slots.primaryCard(w.id)||slots.representative(w.id)!=w.id)continue;
            StageLayout.Bounds b=visualTarget(slots.slotOf(w.id));
            if(horizontalRailMode){
                if(localX>=b.left-pad&&localX<=b.right+pad)return w;
            }else{
                if(localY>=b.top-pad&&localY<=b.bottom+pad)return w;
            }
        }
        return null;
    }
    private boolean closingCardExited(AppWindow w){
        WorkspaceCard card=slots.card(w.id);
        for(AppWindow other:windows){
            if(other.removed||!other.closing)continue;
            if(card!=null?slots.card(other.id)!=card:other!=w)continue;
            if(!closingWindowExited(other))return false;
        }
        return true;
    }
    private boolean closingWindowExited(AppWindow w){
        if(!w.sweep.moving()&&!w.sweepY.moving())return true;
        if(horizontalRail())return bottomRail()?w.y.value+w.sweepY.value>=scene.getHeight()+dp(4)
                :w.y.value+w.sweepY.value+w.height.value<=-dp(4);
        if(w.sweep.target<0)return w.x.value+w.sweep.value+w.width.value<=-dp(4);
        if(w.sweep.target>0&&scene!=null)return w.x.value+w.sweep.value>=scene.getWidth()+dp(4);
        return false;
    }
    private void launchRailDismiss(List<AppWindow> members,boolean horizontalRailMode,boolean clearDrag,boolean alreadyConfirmed){
        if(!alreadyConfirmed)confirmRailDismiss(members.get(0));
        float exitDir=horizontalRailMode?(bottomRail()?1f:-1f):(railGesture.dx!=0f?Math.signum(railGesture.dx):(style.railRight?1f:-1f));
        double rawVel=horizontalRailMode?railGesture.velocityY():railGesture.velocityX();
        double speed=rawVel*exitDir>0?Math.max(dp(900),Math.min(dp(3200),Math.abs(rawVel))):dp(900);
        double exitVel=exitDir*speed;
        for(AppWindow member:members){
            if(clearDrag)member.railDragging=false;
            member.closing=true;
            if(horizontalRailMode){
                member.sweep.target(0);
                member.sweepY.velocity=exitVel;
                member.sweepY.target(exitDir*(gestureHeight+dp(48)+(bottomRail()?layout().dockInset:0)));
            }else{
                member.sweep.velocity=exitVel;
                member.sweep.target(exitDir*(gestureWidth+dp(48)));
                member.sweepY.target(0);
            }
        }
        startAnimation();
    }
    private static void confirmRailDismiss(View card){
        card.performHapticFeedback(android.os.Build.VERSION.SDK_INT>=30
                ?android.view.HapticFeedbackConstants.CONFIRM:android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }
    private void updateRailDismissFeedback(boolean horizontalRailMode){
        boolean pastThreshold=horizontalRailMode
                ?railGesture.pastDismissVertical(gestureHeight,dp(32),gestureWindowEdgeY)
                :railGesture.outward(style.railRight)&&railGesture.pastDismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight);
        if(pastThreshold&&!railDismissReady&&touchedSide!=null){
            railDismissReady=true;
            confirmRailDismiss(touchedSide);
        }else if(!pastThreshold&&railDismissReady){
            railDismissReady=false;
        }
    }
    private static double clampVelocity(float velocity,float limit){
        return Math.max(-limit,Math.min(limit,velocity));
    }
    /** All rail edges in every card style: a long press followed by a drag along the rail reorders the stack. */
    private boolean railReorderEnabled(){
        return !railHidden()&&!parallelMode()&&slots!=null&&slots.size()>2;
    }
    private void reorderRailCard(AppWindow window,float delta,boolean horizontalRailMode){
        float unit=layout().railItem();
        if(unit<=0f||railReorderSlot<=0){applyFrame();return;}
        railReordering=true;
        int last=Math.max(1,slots.size()-1);
        int target=Math.max(1,Math.min(last,Math.round(railReorderSlot+delta/unit)));
        int current=slots.slotOf(window.id);
        boolean moved=false;
        while(current>0&&current!=target){
            int next=current+(target>current?1:-1);
            if(!slots.moveToSlot(window.id,next))break;
            current=next;moved=true;
        }
        float follow=delta-(current-railReorderSlot)*unit;
        if(moved){
            railReorderChanged=true;
            window.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            arrange(true);
            for(AppWindow member:cardMembers(window)){
                StageLayout.Bounds to=windowTarget(member);
                member.x.snap(to.left);member.y.snap(to.top);
                member.width.snap(to.width());member.height.snap(to.height());
                member.sweep.snap(horizontalRailMode?follow:0);
                member.sweepY.snap(horizontalRailMode?0:follow);
            }
            applyFrame();
        }else{
            // Keep the dragged card under the finger while the rest of the stack holds its slots.
            for(AppWindow member:cardMembers(window)){
                member.sweep.snap(horizontalRailMode?follow:0);
                member.sweepY.snap(horizontalRailMode?0:follow);
            }
            applyFrame();
        }
    }
    private boolean handleRailTouch(AppWindow window,MotionEvent event){
        return handleRailTouch(window,event,false);
    }
    private boolean handleRailTouch(AppWindow window,MotionEvent event,boolean adding){
        if(ending||resizing||railHidden())return false;
        boolean horizontalRailMode=horizontalRail();
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(window!=null&&(window.closing||slots.primaryCard(window.id)))return false;
            if(window!=null&&(event.getButtonState()&MotionEvent.BUTTON_SECONDARY)!=0){
                return showRailRadialMenu(window);
            }
            scene.getLocationOnScreen(railOrigin);
            float localX=event.getRawX()-railOrigin[0],localY=event.getRawY()-railOrigin[1];
            if(localY<railTop()||localY>railBottom())return false;
            if(horizontalRailMode&&(localX<railLeft()||localX>railRight()))return false;
            touchedSide=window;touchedAddCard=adding;trackingRail=true;gestureOffset=railOffset;railDismissReady=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;
            railMenuDownX=event.getRawX();railMenuDownY=event.getRawY();
            StageLayout.Bounds cardBounds=window==null?null:visualTarget(slots.slotOf(window.id));
            gestureWidth=cardBounds==null?0:cardBounds.width();
            gestureHeight=cardBounds==null?0:cardBounds.height();
            View decor=getWindow().getDecorView();
            decor.getLocationOnScreen(railOrigin);
            gestureWindowLeft=railOrigin[0];
            gestureWindowRight=gestureWindowLeft+decor.getWidth();
            gestureWindowEdgeY=railOrigin[1]+(bottomRail()?decor.getHeight():0);
            railGesture.begin(event.getRawX(),event.getRawY(),event.getEventTime(),bottomRail());railDragArmed=false;railDragDirect=false;main.removeCallbacks(armRailDrag);if(window!=null)main.postDelayed(armRailDrag,450);return true;
        }
        if(!trackingRail)return true;
        if(action==MotionEvent.ACTION_POINTER_DOWN)action=MotionEvent.ACTION_CANCEL;
        boolean canScroll=layout().railScrollable();
        if(action==MotionEvent.ACTION_MOVE){
            if(railMenuHolding){
                float moved=(float)Math.hypot(event.getRawX()-railMenuHoldX,event.getRawY()-railMenuHoldY);
                float dragThreshold=Math.max(dp(10),android.view.ViewConfiguration.get(this).getScaledTouchSlop());
                if(moved<dragThreshold)return true;
                railMenuHolding=false;
                if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
                railGesture.begin(railMenuHoldX,railMenuHoldY,event.getEventTime(),bottomRail());
                railGesture.move(event.getRawX(),event.getRawY(),event.getEventTime(),canScroll,horizontalRailMode);
                beginRailDrag(false,false);
            }
            int history=event.getHistorySize();
            if(history>0){
                float rawOffsetX=event.getRawX()-event.getX(),rawOffsetY=event.getRawY()-event.getY();
                for(int i=0;i<history;i++){
                    railGesture.sample(event.getHistoricalX(i)+rawOffsetX,event.getHistoricalY(i)+rawOffsetY,event.getHistoricalEventTime(i));
                }
            }
        }
        railGesture.move(event.getRawX(),event.getRawY(),event.getEventTime(),canScroll,horizontalRailMode);
        boolean towardMain=horizontalRailMode?railGesture.towardMainVertical():railGesture.towardMain(style.railRight);
        if(action==MotionEvent.ACTION_MOVE&&!railDragArmed&&!railMenuHolding&&touchedSide!=null&&towardMain)beginRailDrag(true);
        if(action==MotionEvent.ACTION_MOVE){
            boolean alongRail=horizontalRailMode?railGesture.axis==RailGesture.HORIZONTAL:railGesture.axis==RailGesture.VERTICAL;
            if(railDragArmed&&touchedSide!=null&&railReorderSlot>0&&alongRail){
                reorderRailCard(touchedSide,horizontalRailMode?railGesture.dx:railGesture.dy,horizontalRailMode);return true;
            }
            if(railDragArmed&&touchedSide!=null){
                float progress=horizontalRailMode?railGesture.mergeProgressVertical(layout().railHeight()):railGesture.mergeProgress(railWidth(),style.railRight);
                for(AppWindow member:cardMembers(touchedSide)){
                    member.sweep.snap(railGesture.dx);member.sweepY.snap(railGesture.dy);
                    WorkspaceCard card=slots.card(member.id);boolean flatGroup=card.effectiveFreeform();
                    float tilt=flatGroup?0:sideTilt();
                    member.tilt.snap(tilt*(1-progress));
                }
                updateRailDismissFeedback(horizontalRailMode);
                applyFrame();return true;
            }
            if(!railGesture.tap())main.removeCallbacks(armRailDrag);
            if(horizontalRailMode){
                if(railGesture.axis==RailGesture.HORIZONTAL){scrollRailTo(gestureOffset-railGesture.dragDx());}
                else if(railGesture.axis==RailGesture.VERTICAL&&railGesture.lockedOutwardVertical()&&touchedSide!=null){
                    float drag=railGesture.dragDy();
                    float display=(bottomRail()?drag<0f:drag>0f)?drag*.2f:drag;
                    for(AppWindow member:cardMembers(touchedSide))member.sweepY.snap(display);
                    updateRailDismissFeedback(true);
                    applyFrame();
                }
            }else{
                if(railGesture.axis==RailGesture.VERTICAL){scrollRailTo(gestureOffset-railGesture.dragDy());}
                else if(railGesture.axis==RailGesture.HORIZONTAL&&touchedSide!=null){
                    float drag=railGesture.dragDx();
                    float display=railGesture.lockedOutward(style.railRight)&&((style.railRight&&drag<0f)||(!style.railRight&&drag>0f))?drag*.2f:drag;
                    for(AppWindow member:cardMembers(touchedSide))member.sweep.snap(display);
                    updateRailDismissFeedback(false);
                    applyFrame();
                }
            }
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            main.removeCallbacks(armRailDrag);
            boolean alreadyConfirmed=railDismissReady;
            railDismissReady=false;
            if(railMenuHolding){
                railMenuHolding=false;trackingRail=false;touchedSide=null;touchedAddCard=false;
                if(action==MotionEvent.ACTION_CANCEL&&railRadialMenu!=null)railRadialMenu.dismissImmediate();
                return true;
            }
            float flingVelocity=dp(260);
            if(railDragArmed){
                AppWindow dragged=touchedSide;boolean direct=railDragDirect;boolean reordered=railReordering;boolean reorderChanged=railReorderChanged;
                railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;trackingRail=false;touchedSide=null;touchedAddCard=false;
                if(reordered){
                    if(dragged!=null)for(AppWindow member:cardMembers(dragged)){member.sweep.target(0);member.sweepY.target(0);}
                    arrange(true);
                    if(reorderChanged)changed();
                    return true;
                }
                if(dragged!=null){
                    List<AppWindow> members=cardMembers(dragged);scene.getLocationOnScreen(railOrigin);
                    float x=event.getRawX()-railOrigin[0],y=event.getRawY()-railOrigin[1];
                    boolean drop=action==MotionEvent.ACTION_UP&&(horizontalRailMode?layout().insideMainFromRail(y):(style.railRight?x<scene.getWidth()-railWidth():x>railWidth()));
                    boolean outward=horizontalRailMode?railGesture.outwardVertical():railGesture.outward(style.railRight);
                    boolean dismiss=action==MotionEvent.ACTION_UP&&(direct||outward)&&(horizontalRailMode
                            ?railGesture.dismissVertical(gestureHeight,dp(32),gestureWindowEdgeY,flingVelocity)
                            :direct&&!outward?railGesture.dismissMissedMerge(gestureWidth,dp(44),gestureWindowLeft,gestureWindowRight,flingVelocity)
                            :railGesture.dismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight,flingVelocity));
                    if(drop){
                        resumeRailCard(dragged,()->{
                            for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}
                            liveReflow=true;slots.mergeIntoPrimary(dragged.id);groupChanged();
                        },()->{for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}arrange(true);});
                    }else if(dismiss){
                        launchRailDismiss(members,horizontalRailMode,true,alreadyConfirmed);
                    }else{
                        for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}arrange(true);
                    }
                }
                return true;
            }
            AppWindow chosen=touchedSide;boolean addChosen=touchedAddCard;trackingRail=false;touchedSide=null;touchedAddCard=false;
            if(chosen!=null){
                boolean outward=horizontalRailMode?railGesture.outwardVertical():railGesture.outward(style.railRight);
                boolean dismiss=action==MotionEvent.ACTION_UP&&outward&&(horizontalRailMode
                        ?railGesture.dismissVertical(gestureHeight,dp(32),gestureWindowEdgeY,flingVelocity)
                        :railGesture.dismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight,flingVelocity));
                if(dismiss){
                    launchRailDismiss(cardMembers(chosen),horizontalRailMode,false,alreadyConfirmed);
                }else if(action==MotionEvent.ACTION_UP&&railGesture.tap()){
                    chosen.performClick();
                }else{
                    double vx=clampVelocity(railGesture.velocityX(),dp(1200));
                    double vy=clampVelocity(railGesture.velocityY(),dp(1200));
                    for(AppWindow member:cardMembers(chosen)){
                        if(horizontalRailMode){if(Math.abs(member.sweepY.value)>.5)member.sweepY.velocity=vy;}
                        else{if(Math.abs(member.sweep.value)>.5)member.sweep.velocity=vx;}
                        member.sweep.target(0);member.sweepY.target(0);
                    }
                    startAnimation();
                }
            }
            else if(addChosen&&action==MotionEvent.ACTION_UP&&railGesture.tap())addCard.performClick();
            if(railGesture.axis==(horizontalRailMode?RailGesture.HORIZONTAL:RailGesture.VERTICAL))saveState();
            adaptFullscreenPrimary();
        }
        return true;
    }
    private AppWindow primary(){for(AppWindow w:windows)if(w.id==slots.primary())return w;return null;}
    private AppWindow inputTarget(){
        AppWindow current=primary();
        if(!parallelMode())return current;
        if(parallelFocus!=null&&parallelTile(parallelFocus)>=0)return parallelInputReady(parallelFocus)?parallelFocus:null;
        if(parallelInputReady(current))return current;
        for(AppWindow w:windows)if(parallelInputReady(w))return w;
        return null;
    }
    private boolean parallelInputReady(AppWindow w){
        return w!=null&&!w.removed&&!w.closing&&w.ready&&w.display>0&&parallelTile(w)>=0&&!railNeedsResume(w);
    }
    private void focusInputTarget(){
        syncPlayerBrightness();
        AppWindow w=inputTarget();
        try{
            if(w!=null&&w.ready&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&service!=null){
                service.focusLiveWindow(w.display,session);
                if(hasWindowFocus())focusGate.requestFromHost(w.display,SystemClock.uptimeMillis());
                else focusGate.recordFocusRequested(w.display);
            }else if(service!=null){
                service.focusLiveWindow(0,session);
                focusGate.recordFocusRequested(0);
            }else focusGate.invalidate();
        }catch(Exception e){focusGate.invalidate();notice("输入连接中断");}
    }
    private void focusPicker(){focusGate.recordFocusRequested(0);try{if(service!=null)service.focusLiveWindow(0,session);}catch(Exception ignored){}}
    private void sendBack(){sendBack(inputTarget());}
    private void sendBack(AppWindow w){
        if(w==null||w.removed||w.closing||!w.ready||stageSurfaceBlocksInput(w)||railNeedsResume(w)||service==null)return;w.cancelTouch();
        activityProbe.markActive(SystemClock.uptimeMillis());
        if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putInt("back_requests",++backRequests).putInt("back_display",w.display).apply();
        IWorkbenchService remote=service;int display=w.display;
        worker.execute(()->{try{Bundle result=remote.backLiveWindow(display,session);main.post(()->{if(!ending){focusCurrent();scheduleImeProbe(w,160);if(result.getBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED))showSecureInputGuide();else if(!result.getBoolean("success"))Toast.makeText(this,"返回未完成，请重试",Toast.LENGTH_SHORT).show();}});}
            catch(Exception error){main.post(()->{if(!ending)notice("返回连接中断");});}});
    }
    private boolean currentDockVisible(){
        if(parallelMode())return presentation.parallelControlsVisible();
        return draft==null||draft.snapshot().options.dockVisible;
    }
    private void toggleDockVisible(){
        if(ending||draft==null)return;
        if(parallelMode()){
            setParallelControlsVisible(!presentation.parallelControlsVisible());
        }else if(!presentation.workspaceFullscreen()){
            updateOptions(draft.snapshot().options.visible(!draft.snapshot().options.dockVisible));
        }
        syncSideSecondaryAction();
    }
    private void toggleRailActivity(){
        if(!PlatformCapabilities.isRailActivityEditable(parallelMode(),Build.VERSION.SDK_INT))return;
        railActivityFailed=false;
        railActivity.setKeepActive(!railActivity.keepActive());
        saveMenuPreferences();
        if(railActivity.keepActive())enqueueDeferredWindows();
        applyFrame();
        syncRailActivity();
        syncSideSecondaryAction();
    }
    private void toggleParallelMenusPinned(boolean pinned){
        if(ending||!parallelMode()||pinned==presentation.parallelMenusPinned())return;
        presentation.setParallelMenusPinned(pinned);
        saveMenuPreferences();
        if(!presentation.parallelControlsVisible())updateParallelDropHighlight(lastFrameNanos==0?parallelLayout(true):null);
    }
    private void applyMenuSlots(MenuSlots updated){
        if(ending||updated==null||updated.equals(menuSlots))return;
        boolean nowSideVisible=StageMenuCustomization.isSideSecondaryVisible(updated.phoneSideAction,Build.VERSION.SDK_INT);
        boolean visibilityChanged=nowSideVisible!=sideSecondaryActionVisible;
        menuSlots=updated;
        sideSecondaryActionVisible=nowSideVisible;
        saveMenuPreferences();
        syncSideSecondaryAction();
        if(visibilityChanged){
            geometry=null;normalCanvasGeometry=null;fullscreenCanvasGeometry=null;
            updateStageControls();
            if(scene!=null&&scene.getWidth()>0&&scene.getHeight()>0)arrange(false);
        }
    }
    private boolean sideSecondaryShown(){
        return sideSecondaryActionVisible&&sideActions!=null&&sideActions.getVisibility()==View.VISIBLE;
    }
    private void syncSideSecondaryAction(){
        // updateStageControls refreshes the binding whenever the pair becomes visible.
        if(sideSecondaryShown())bindSideSecondaryAction(primary());
    }
    private void bindSideSecondaryAction(AppWindow w){
        MenuSlotAction action=menuSlots.phoneSideAction;
        boolean hasApp=w!=null;
        boolean multiMember=hasApp&&slots!=null&&slots.card(w.id)!=null&&slots.card(w.id).apps.size()>1;
        boolean active=false;
        boolean enabled=true;
        switch(action){
            case OPEN_ON_PHYSICAL:
                enabled=physicalSupported&&hasApp;
                break;
            case BACK_APP:
            case SPLIT_OR_LAYOUT:
                enabled=hasApp;
                break;
            case NEW_WINDOW:
                enabled=hasApp&&!multiMember;
                break;
            case WORKSPACE_FULLSCREEN:
                active=presentation.workspaceFullscreen();
                enabled=hasApp||active;
                break;
            case RAIL_ACTIVITY:
                active=railActivity.effectiveKeepActive();
                enabled=PlatformCapabilities.isRailActivityEditable(false,Build.VERSION.SDK_INT);
                break;
            case DOCK_VISIBLE:
                enabled=!presentation.workspaceFullscreen();
                active=enabled&&(draft==null||draft.snapshot().options.dockVisible);
                break;
            case POWER_OVERLAY:
                active=powerOverlayEnabled;
                break;
            case KEEP_SCREEN_ON:
                active=screenOnMode==MenuPreferences.ScreenOnMode.ALWAYS;
                break;
            default:
                break;
        }
        String label=StageMenuCustomization.labelFor(action,false,multiMember);
        sideActions.bindSecondary(StageMenuCustomizerPanel.iconForAction(action),label,active,enabled);
    }
    private void editPhoneSideAction(){
        if(ending||parallelMode()||!started||paused||stopped||externalPicker||switchingDefinition
                ||activeDialog!=null||sideActions==null||sideActions.getVisibility()!=View.VISIBLE)return;
        showWorkbenchDialog(StageMenuCustomizerPanel.slotPicker(this,sideActions,
                StageMenuCustomization.SlotTarget.PHONE_SIDE,menuSlots,Build.VERSION.SDK_INT,
                action->applyMenuSlots(menuSlots.withPhoneSideAction(action))));
    }
    private void triggerPhoneSideAction(){
        if(ending||parallelMode()||!started||paused||stopped||externalPicker||switchingDefinition
                ||activeDialog!=null||sideActions.getVisibility()!=View.VISIBLE)return;
        MenuSlotAction action=menuSlots.phoneSideAction;
        switch(action){
            case OPEN_ON_PHYSICAL:{
                if(!physicalSupported)return;
                AppWindow target=inputTarget();
                if(target==null){notice("请先打开应用");return;}
                openOnPhysicalDisplay(target);
                break;
            }
            case BACK_APP:{
                AppWindow target=inputTarget();
                if(target==null){notice("请先打开应用");return;}
                sendBack(target);
                break;
            }
            case WORKSPACE_FULLSCREEN:
                if(inputTarget()==null&&!presentation.workspaceFullscreen()){notice("请先打开应用");return;}
                setFullscreen(!presentation.workspaceFullscreen());
                break;
            case WORKSPACE_MODE:
                applyAppearance(style,!parallelMode());
                break;
            case RAIL_ACTIVITY:
                if(!PlatformCapabilities.isRailActivityEditable(false,Build.VERSION.SDK_INT)){
                    notice("当前系统侧栏保持实时运行");
                    return;
                }
                toggleRailActivity();
                notice(railActivity.effectiveKeepActive()?"侧栏已切换为实时运行":"侧栏已切换为省电暂停");
                break;
            case DOCK_VISIBLE:
                if(presentation.workspaceFullscreen()){notice("全屏时自动隐藏 Dock");return;}
                toggleDockVisible();
                break;
            case POWER_OVERLAY:
                setPowerOverlayEnabled(!powerOverlayEnabled,true);
                break;
            case KEEP_SCREEN_ON:
                showScreenOnPicker();
                break;
            case SPLIT_OR_LAYOUT:{
                AppWindow target=inputTarget();
                if(target==null){notice("请先打开应用");return;}
                boolean multi=slots.card(target.id)!=null&&slots.card(target.id).apps.size()>1;
                if(multi)arrangementPanel(); else editGroup();
                break;
            }
            case NEW_WINDOW:{
                AppWindow target=inputTarget();
                if(target==null){notice("请先打开应用");return;}
                if(slots.card(target.id)!=null&&slots.card(target.id).apps.size()>1){notice("多应用分屏卡片不支持多开");return;}
                newInstance(target);
                break;
            }
            case APP_COMBINATIONS:
                manageWorkspaces();
                break;
            case APPEARANCE:
                editStyle();
                break;
            case DOCK_SETTINGS:
                dockSettings();
                break;
            case SHORTCUTS:
                showShortcuts();
                break;
            case EMPTY:
            default:
                break;
        }
    }
    private void openOnPhysicalDisplay(AppWindow w){
        if(ending||physicalHandoffPending||w==null||w.removed||w.closing)return;
        if(service==null){notice("工作台服务未连接");return;}
        if(w.display<=0||!w.ready||stageSurfaceBlocksInput(w)){notice("当前窗口尚未就绪，请稍候重试");return;}
        physicalHandoffPending=true;
        w.cancelTouch();
        w.pendingPhysicalReturn=false;
        if(w.postReclaimPending){w.finishReclaimFrame(false);w.syncTextureOpacity();}
        submitPhysicalHandoff(w);
    }
    private void submitPhysicalHandoff(AppWindow w){
        w.secureWindow.onHandoffTriggered();
        secureWindowBanner.hide();
        keyboard.release(service,session);
        focusGate.invalidate();
        activityProbe.markActive(SystemClock.uptimeMillis());
        IWorkbenchService remote=service;int display=w.display;int generation=stageSurfaceGeneration;
        worker.execute(()->{
            Bundle result;
            try{result=remote.openLiveWindowOnPhysicalDisplay(display,session);}
            catch(Exception|LinkageError error){
                android.util.Log.w("WorkbenchScene","Open on physical display failed display="+display,error);
                result=null;
            }
            Bundle reply=result;
            main.post(()->{
                physicalHandoffPending=false;
                if(ending||service!=remote){w.pendingPhysicalReturn=false;return;}
                boolean success=reply!=null&&reply.getBoolean("success");
                boolean movedToMain=reply!=null&&reply.getBoolean("movedToMain");
                StageReclaimPolicy.PhysicalHandoffAction action=StageReclaimPolicy.afterPhysicalHandoff(
                        success,movedToMain,generation==stageSurfaceGeneration,stageSurfacesParked,
                        hasWindowFocus(),ending,stopped,paused,service!=null,stageReclaimRunning);
                if(!success){
                    if(!movedToMain)w.pendingPhysicalReturn=false;
                    String detail=reply==null?null:reply.getString("detail");
                    notice(detail!=null&&!detail.isEmpty()?detail:"暂时无法在原屏幕打开，请重试");
                }
                if(success&&movedToMain&&!w.removed&&!w.closing){
                    w.pendingPhysicalReturn=true;
                }
                if(action==StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW){
                    reconcileStageTasks(null,0);
                }else if(action==StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING){
                    stageReclaimPending=true;
                    syncAllTextureOpacity();
                }else if(!success&&!movedToMain&&!stopped&&!paused){
                    focusCurrent();
                }
            });
        });
    }
    private void settlePhysicalReturn(AppWindow w){
        if(w==null||!w.pendingPhysicalReturn)return;
        w.pendingPhysicalReturn=false;
        if(ending||paused||stopped||switchingDefinition||animating||liveReflow||resizing
                ||parallelMode()||w.removed||w.closing||w.touching||w.activityPaused
                ||!w.ready||w.frames<=0||w.requestedCanvas!=null||w.inputResize!=null||w.cropApplied
                ||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        if(card==null||card.apps.size()!=1||!slots.primaryCard(w.id))return;
        double targetX=w.x.target,targetY=w.y.target,targetW=w.width.target,targetH=w.height.target;
        if(targetW<=0||targetH<=0)return;
        double startW=targetW*1.022,startH=targetH*1.022;
        double startX=targetX-(startW-targetW)*0.5;
        double startY=targetY-(startH-targetH)*0.5;
        w.x.snap(startX);w.y.snap(startY);w.width.snap(startW);w.height.snap(startH);
        w.x.target(targetX);w.y.target(targetY);w.width.target(targetW);w.height.target(targetH);
        applyFrame();
        startAnimation();
    }
    private boolean inputGuideShown,inputStatusRunning,inputStatusVerified;
    private void checkInputStatus(){
        IWorkbenchService remote=service;
        if(remote==null||ending||inputGuideShown||inputStatusRunning||inputStatusVerified)return;
        inputStatusRunning=true;
        try{worker.execute(()->{
            try{
                Bundle status=remote.liveInputStatus(session);
                main.post(()->{
                    inputStatusRunning=false;
                    if(ending||service!=remote)return;
                    if(status!=null&&status.getBoolean(LiveInputCompatibility.SECURE_INPUT_NOT_NEEDED))inputStatusVerified=true;
                    if(status!=null&&status.getBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED))showSecureInputGuide();
                });
            }catch(Exception error){android.util.Log.w("WorkbenchScene","Input status check failed",error);main.post(()->inputStatusRunning=false);}
        });}catch(RuntimeException error){inputStatusRunning=false;android.util.Log.w("WorkbenchScene","Input status scheduling failed",error);}
    }
    private void showSecureInputGuide(){
        if(ending||inputGuideShown)return;
        inputGuideShown=true;
        WorkbenchDialog dialog=new WorkbenchDialog(this,"系统阻止了应用输入","小米需要允许调试安全设置",420);
        TextView detail=WorkbenchUi.text(dialog.getContext(),"应用画面可以正常显示，但系统会拦截点按、滑动和返回。请在开发者选项中开启“USB 调试（安全设置）”（允许通过 USB 调试修改权限或模拟点击），再返回工作台重试。\n\n无线调试、USB 调试和非 Root 的 Shizuku 都需要此开关。这是小米的系统安全要求，应用无法代为开启。",14,WorkbenchUi.INK);
        detail.setPadding(dp(12),0,dp(12),dp(4));dialog.body.addView(detail);
        dialog.action("打开开发者选项",true,()->dialog.runAfterDismiss(this::openDeveloperSettings));
        dialog.action("知道了",false,dialog::dismiss);
        showWorkbenchDialog(dialog);
    }
    private void openDeveloperSettings(){
        externalPicker=true;
        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));}
        catch(Exception error){externalPicker=false;notice("无法打开开发者选项，请在系统设置中手动进入");}
    }
    private void backFromGesture(){
        if(parallelWindowControls!=null&&parallelWindowControls.cancelSlotPick(true))return;
        if(railRadialMenu!=null&&railRadialMenu.dismiss())return;
        if(dockPopover!=null&&dockPopover.dismiss())return;
        if(activeDialog!=null&&activeDialog.isShowing()){
            if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_back_event","DIALOG_BACK").apply();
            activeDialog.onBackPressed();
        }else{setParallelControlsVisible(false);sendBack();}
    }
    @Override public void onBackPressed(){if(ending||switchingDefinition)return;if(backGesture!=null)backGesture.systemBack();else sendBack();}
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        focusGate.hostFocusChanged(hasFocus,SystemClock.uptimeMillis());
        if(!hasFocus)keyboard.discardPending();
        if(switchingDefinition)return;
        if(StageReclaimPolicy.shouldResumeOnWindowFocus(
                hasFocus,ending,stopped,paused,service!=null,stageSurfacesParked,stageSurfaceResumePending)){
            restoreStageSurfaces(null,0);
        }else if(StageReclaimPolicy.shouldResumeOnWindowFocus(
                hasFocus,ending,stopped,paused,service!=null,stageReclaimPending,stageReclaimRunning)){
            reconcileStageTasks(null,0);
        }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(ending||switchingDefinition)return true;
        int action=event.getActionMasked();
        // Never send a competing palm DOWN (or its CANCEL) into the View hierarchy.
        if(stylusGuard.filtering()&&stylusGuard.consume(action,event.getDeviceId(),event.getDownTime(),
                event.getEventTime(),action==MotionEvent.ACTION_DOWN&&hasRemainingStylusPointer(event,action))){
            return true;
        }
        // A second pointer can target another view and bypass the divider's own event stream.
        if(action==MotionEvent.ACTION_POINTER_DOWN&&splitDivider!=null&&splitDivider.dragging())splitDivider.cancel();
        if(action==MotionEvent.ACTION_DOWN)touchForwardedDown=false;
        boolean shouldSyncRefreshRate=false;
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            long now=SystemClock.uptimeMillis();
            if(action==MotionEvent.ACTION_DOWN)activityProbe.markActive(now);
            if(action!=MotionEvent.ACTION_MOVE||now-lastRefreshTouchAt>=250L){
                lastRefreshTouchAt=now;
                refreshRatePolicy.onInteraction(now);
                shouldSyncRefreshRate=true;
            }
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
                loads.interaction(now);
                if(!parallelMode()&&(action==MotionEvent.ACTION_DOWN||now-lastDockInteractAt>=120L)){
                    lastDockInteractAt=now;
                    dockVisibility.interact();
                }
            }
        }
        if(action==MotionEvent.ACTION_DOWN&&presentation.parallelControlsVisible()&&activeDialog==null
                &&(dockPopover==null||!dockPopover.isShowing())){
            float x=event.getRawX(),y=event.getRawY();
            if(!hitsControl(dock,x,y)&&!hitsControl(parallelTools,x,y)&&!hitsControl(powerOverlay,x,y)&&!parallelWindowControls.hitsAction(x,y))setParallelControlsVisible(false);
        }
        boolean handled=parallelEdgeGesture.dispatch(event,
                parallelEdgeAvailable()&&!stylusGuard.active(event.getEventTime()),
                dispatchStageTouchRef);
        // Boost host refresh rate after forwarding ACTION_DOWN so synchronous window.setAttributes
        // relayout IPC never sits ahead of the first touch event into the virtual display.
        if(shouldSyncRefreshRate)syncHostRefreshRate(false);
        boolean proxied=touchLayer!=null&&touchLayer.isDispatching();
        if(action==MotionEvent.ACTION_DOWN&&!touchForwardedDown&&!proxied)focusGate.invalidate();
        return handled;
    }
    private boolean dispatchStageTouch(MotionEvent event){
        return touchGestures==null?dispatchBackTouch(event):touchGestures.dispatch(event,dispatchBackTouchRef);
    }
    private boolean hitsControl(View control,float x,float y){
        if(control==null||!control.isShown())return false;
        control.getLocationOnScreen(controlLocation);
        return x>=controlLocation[0]&&x<controlLocation[0]+control.getWidth()
                &&y>=controlLocation[1]&&y<controlLocation[1]+control.getHeight();
    }
    private boolean dispatchBackTouch(MotionEvent event){return backGesture==null?super.dispatchTouchEvent(event):backGesture.dispatch(event,superDispatchTouchRef);}
    private boolean isPhonePortraitNow(){
        int sceneW=scene!=null&&scene.getWidth()>0?scene.getWidth():logicalWidth;
        int sceneH=scene!=null&&scene.getHeight()>0?scene.getHeight():logicalHeight;
        return StageLayout.isPhonePortrait(sceneW,sceneH,getResources().getDisplayMetrics().density);
    }
    private void windowMenu(){
        AppWindow w=inputTarget();boolean multiMember=w!=null&&slots.card(w.id).apps.size()>1;
        String currentCardId=w!=null&&slots.card(w.id)!=null?slots.card(w.id).id:null;
        boolean showPairAxis=parallelMode()&&parallelTiles.size()>=2;
        View anchor=parallelMode()?dock.parallelMenuAnchor():topHandleMenu()?topRailHandle:
                sideActions.getVisibility()==View.VISIBLE?sideActions:presentation.immersive()?restoreButton:toolbar.menuAnchor();
        long[] systemMemory=systemMemoryKb();
        PowerMonitorPolicy.Snapshot powerSnapshot=powerMonitor.latest();
        WorkbenchDialog dialog=StageMenu.create(this,anchor,w==null?null:w.name,
                StageMenuPresentation.memorySummary(systemMemory[0],systemMemory[1],memoryReport!=null),
                PowerMonitorPolicy.compactSummary(powerSnapshot),PowerOverlayView.textColorFor(powerSnapshot),
                presentation.workspaceFullscreen(),multiMember,
                railActivity.effectiveKeepActive(),!parallelMode(),parallelMode(),showPairAxis,
                screenOnMode,powerOverlayEnabled,style,isPhonePortraitNow(),unlimitedCanvasBudgetEnabled,new StageMenu.Actions(){
            public void multitask(){applyAppearance(style,!parallelMode());}
            public void freeform(){arrangementPanel();}
            public void railActivity(){toggleRailActivity();}
            public boolean isRailActive(){return railActivity.effectiveKeepActive();}
            public boolean parallelMenusPinned(){return presentation.parallelMenusPinned();}
            public void setParallelMenusPinned(boolean pinned){toggleParallelMenusPinned(pinned);}
            public boolean isFullscreen(){return presentation.workspaceFullscreen();}
            public boolean isDockVisible(){return currentDockVisible();}
            public void toggleDockVisible(){StageActivity.this.toggleDockVisible();}
            public boolean isPowerOverlay(){return powerOverlayEnabled;}
            public MenuSlots menuSlots(){return menuSlots;}
            public void editHeroSlot(int slotIndex){
                StageMenuCustomization.SlotTarget target=parallelMode()
                        ?(slotIndex==0?StageMenuCustomization.SlotTarget.PARALLEL_HERO_LEFT:StageMenuCustomization.SlotTarget.PARALLEL_HERO_RIGHT)
                        :(slotIndex==0?StageMenuCustomization.SlotTarget.STAGE_HERO_LEFT:StageMenuCustomization.SlotTarget.STAGE_HERO_RIGHT);
                showWorkbenchDialog(StageMenuCustomizerPanel.slotPicker(StageActivity.this,anchor,target,menuSlots,
                        Build.VERSION.SDK_INT,action->{
                            applyMenuSlots(StageMenuCustomization.apply(menuSlots,target,action));
                            windowMenu();
                        }));
            }
            public void customizeMenu(){showMenuCustomizer(anchor);}
            public void setFullscreen(boolean fullscreen){StageActivity.this.setFullscreen(fullscreen);}
            public void applyRailPosition(StageMenuPresentation.RailPosition position){
                if(ending||draft==null)return;
                applyStyle(StageMenuPresentation.RailPosition.apply(style,position,isPhonePortraitNow()));
            }
            public void applyCardMode(int cardMode){
                if(ending||draft==null)return;
                applyStyle(style.withCardMode(cardMode));
            }
            public void applyFlatRail(boolean flatRail){
                if(ending||draft==null)return;
                applyStyle(style.withFlatRail(flatRail));
            }
            public void previewCustomRailDimension(boolean horizontal,boolean portrait,int dp){
                if(ending||draft==null)return;
                previewStyle(style.withCustomRailDimension(horizontal,portrait,dp));
            }
            public void commitCustomRailDimension(boolean horizontal,boolean portrait,int dp){
                if(ending||draft==null)return;
                commitStylePreview(style.withCustomRailDimension(horizontal,portrait,dp));
            }
            public void applyAspectRatio(float aspectRatio){
                if(ending||draft==null)return;
                WorkspaceStyle updated=style.withAspectRatio(aspectRatio);
                if(presentation.workspaceFullscreen()){
                    style=updated;draft.style(updated);saveState();
                    StageActivity.this.setFullscreen(false);
                    return;
                }
                applyStyle(updated);
            }
            public void previewPrimaryScale(float scale){
                if(ending||draft==null)return;
                previewStyle(style.withPrimaryScale(scale));
            }
            public void commitPrimaryScale(float scale){
                if(ending||draft==null)return;
                commitStylePreview(style.withPrimaryScale(scale));
            }
            public void cancelStylePreview(){
                StageActivity.this.cancelStylePreview();
            }
            public WorkspaceStyle currentStyle(){return style;}
            public boolean isPhonePortrait(){return isPhonePortraitNow();}
            public boolean isPortraitScene(){return isPortraitSceneNow();}
            public int customRailMaxDp(boolean horizontal){
                int w=scene!=null&&scene.getWidth()>0?scene.getWidth():WindowCompat.currentWindowBounds(StageActivity.this).width();
                int h=scene!=null&&scene.getHeight()>0?scene.getHeight():WindowCompat.currentWindowBounds(StageActivity.this).height();
                return StageLayout.customRailMaxDp(w,h,getResources().getDisplayMetrics().density,horizontal);
            }
            public void pairAxis(){showParallelPairLayout();}
            public void focusWorkbench(){if(w!=null){slots.select(w.id);applyAppearance(style,false);}}
            public void replaceTile(){if(currentCardId!=null)pickApp(currentCardId);else pickApp();}
            public void moreSettings(){showMoreSettings(anchor,w,multiMember,isPhonePortraitNow());}
            public void keepScreenOn(){showScreenOnPicker();}
            public void powerOverlay(){setPowerOverlayEnabled(!powerOverlayEnabled,true);}
            public void canvasBudget(){toggleCanvasBudget();}
            public void dock(){dockSettings();}public void shortcuts(){showShortcuts();}
            public void openOnPhysicalDisplay(){if(w!=null)StageActivity.this.openOnPhysicalDisplay(w);}
            public void back(){if(w!=null)sendBack(w);}public void fullscreen(){setFullscreen(!presentation.workspaceFullscreen());}
            public void combinations(){manageWorkspaces();}public void appearance(){editStyle();}public void split(){editGroup();}
            public void newWindow(){if(w!=null)newInstance(w);}
            public void memory(){showMemory();}public void remove(){if(w!=null)StageActivity.this.remove(w);}public void exit(){returnHome();}
        });
        stageMenuDialog=dialog;showWorkbenchDialog(dialog);renderMemory();renderPower();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);schedulePower(true);
    }
    private void showScreenOnPicker(){
        showWorkbenchDialog(StageMorePanel.screenOnPicker(this,screenOnMode,mode->{
            if(ending)return;
            screenOnMode=mode;
            syncKeepScreenOn();
            saveMenuPreferences();
            syncSideSecondaryAction();
        }));
    }
    private void showMenuCustomizer(View anchor){
        showWorkbenchDialog(StageMenuCustomizerPanel.editor(this,anchor,parallelMode(),menuSlots,
                Build.VERSION.SDK_INT,this::applyMenuSlots,this::windowMenu));
    }
    private void showMoreSettings(View anchor,AppWindow w,boolean multiMember,boolean supportsTopRail){
        StageMenuPresentation presentation=new StageMenuPresentation(
                w!=null,multiMember,this.presentation.workspaceFullscreen(),railActivity.effectiveKeepActive(),
                android.os.Build.VERSION.SDK_INT,!parallelMode(),parallelMode(),false,screenOnMode,powerOverlayEnabled,
                this.presentation.parallelMenusPinned(),style,supportsTopRail,menuSlots,currentDockVisible(),unlimitedCanvasBudgetEnabled);
        WorkbenchDialog moreDialog=StageMorePanel.create(this,anchor,presentation.moreRows(),new StageMorePanel.Actions(){
            public void customizeMenu(){showMenuCustomizer(anchor);}
            public void openOnPhysicalDisplay(){if(w!=null)StageActivity.this.openOnPhysicalDisplay(w);}
            public void railActivity(){toggleRailActivity();}
            public void fullscreen(){setFullscreen(!StageActivity.this.presentation.workspaceFullscreen());}
            public void pinParallelMenus(){toggleParallelMenusPinned(!StageActivity.this.presentation.parallelMenusPinned());}
            public void split(){editGroup();}
            public void freeform(){arrangementPanel();}
            public void combinations(){manageWorkspaces();}
            public void appearance(){editStyle();}
            public void newWindow(){if(w!=null)newInstance(w);}
            public void dock(){dockSettings();}
            public void keepScreenOn(){showScreenOnPicker();}
            public void powerOverlay(){setPowerOverlayEnabled(!powerOverlayEnabled,true);}
            public void canvasBudget(){toggleCanvasBudget();}
            public void shortcuts(){showShortcuts();}
        });
        showWorkbenchDialog(moreDialog);
    }
    private void backToStage(){
        if(!parallelMode()||ending||paused||stopped||switchingDefinition||activeDialog!=null)return;
        AppWindow current=inputTarget();
        if(current!=null)slots.select(current.id);
        applyAppearance(style,false);
    }
    private void onParallelHandleMoved(){
        WindowInsets insets=scene.getRootWindowInsets();
        if(insets!=null)positionRestore(insets);
        saveMenuPreferences();
    }
    private void setParallelControlsVisible(boolean visible){
        if(!presentation.setParallelControlsVisible(visible))return;
        refreshDock();
        updateParallelDropHighlight(lastFrameNanos==0?parallelLayout(true):null);
        getSharedPreferences("workspace",MODE_PRIVATE).edit().putBoolean("live_parallel_controls_collapsed",!visible).apply();
    }
    private void toggleParallelEdge(){
        if(!parallelMode())return;
        presentation.toggleParallelEdge();
        if(presentation.parallelEdgeHidden()){
            setParallelControlsVisible(false);
            notice("已隐藏触动条，从左侧中段向右滑唤出");
        }else notice("已恢复左侧触动条");
        previewParallelEdge(0);
        syncParallelEdgeGesture();
        getSharedPreferences("workspace",MODE_PRIVATE).edit()
                .putBoolean("live_parallel_edge_hidden",presentation.parallelEdgeHidden()).apply();
    }
    private boolean parallelEdgeAvailable(){
        return false;
    }
    private void syncParallelEdgeGesture(){
        parallelEdgeGesture.cancel();
        parallelEdgeGesture.updateExclusion(false);
        syncTouchLayer();
    }
    private void syncTouchLayer(){
        if(touchLayer!=null){
            boolean interactive=!ending&&!switchingDefinition&&!paused&&!stopped&&!externalPicker&&activeDialog==null;
            touchLayer.setInteractive(interactive);
            syncSystemGestureExclusion(interactive);
        }
        syncDisplayMirrors();
    }
    private void syncSystemGestureExclusion(){
        boolean interactive=!ending&&!switchingDefinition&&!paused&&!stopped&&!externalPicker&&activeDialog==null;
        syncSystemGestureExclusion(interactive);
    }
    private void syncSystemGestureExclusion(boolean interactive){
        List<android.graphics.Rect> touchRects=new ArrayList<>();
        List<android.graphics.Rect> sceneRects=new ArrayList<>();
        if(parallelEdgeGesture!=null){
            List<android.graphics.Rect> parallelRects=parallelEdgeGesture.exclusionRects();
            touchRects.addAll(parallelRects);
            sceneRects.addAll(parallelRects);
        }
        if(interactive&&!parallelMode()&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0&&slots!=null){
            AppWindow p=primary();
            WorkspaceCard card=p==null?null:slots.card(p.id);
            if(card!=null&&card.effectiveFreeform()){
                scene.getLocationOnScreen(gestureExclusionOrigin);
                int ox=gestureExclusionOrigin[0],oy=gestureExclusionOrigin[1];
                android.graphics.Rect displayBounds=WindowCompat.currentWindowBounds(this);
                int screenW=Math.max(displayBounds.width(),ox+scene.getWidth());
                int screenH=Math.max(displayBounds.height(),oy+scene.getHeight());
                List<FreeformGestureExclusion.RectInt> windowBounds=new ArrayList<>();
                for(AppWindow w:windows){
                    if(w.removed||w.closing||!slots.primaryCard(w.id))continue;
                    StageLayout.Bounds b=windowTarget(w);
                    if(b==null||b.width()<=0||b.height()<=0)continue;
                    windowBounds.add(new FreeformGestureExclusion.RectInt(
                            Math.round(ox+b.left),Math.round(oy+b.top),
                            Math.round(ox+b.right),Math.round(oy+b.bottom)));
                }
                List<FreeformGestureExclusion.RectInt> computed=FreeformGestureExclusion.compute(
                        windowBounds,screenW,screenH,
                        dp(FreeformGestureExclusion.EDGE_BAND_DP),
                        dp(FreeformGestureExclusion.GRIP_SIZE_DP),
                        dp(FreeformGestureExclusion.GRIP_PAD_DP),
                        dp(FreeformGestureExclusion.MAX_EDGE_HEIGHT_DP));
                for(FreeformGestureExclusion.RectInt r:computed){
                    touchRects.add(new android.graphics.Rect(r.left,r.top,r.right,r.bottom));
                    int sl=Math.max(0,r.left-ox),st=Math.max(0,r.top-oy);
                    int sr=Math.min(scene.getWidth(),r.right-ox),sb=Math.min(scene.getHeight(),r.bottom-oy);
                    if(sr>sl&&sb>st)sceneRects.add(new android.graphics.Rect(sl,st,sr,sb));
                }
            }
        }
        List<android.graphics.Rect> finalTouch=touchRects.isEmpty()?Collections.emptyList():touchRects;
        List<android.graphics.Rect> finalScene=sceneRects.isEmpty()?Collections.emptyList():sceneRects;
        if(touchLayer!=null)touchLayer.setSystemGestureExclusionRects(finalTouch);
        if(scene!=null&&!appliedSceneExclusionRects.equals(finalScene)){
            appliedSceneExclusionRects=finalScene;
            scene.setSystemGestureExclusionRects(finalScene);
        }
    }
    private void previewParallelEdge(float progress){
        parallelEdgeProgress=0;
        boolean shown=parallelMode()&&parallelDragWindow==null
                &&(parallelWindowControls==null||!parallelWindowControls.isPickingSlot());
        parallelTools.setVisibility(shown?View.VISIBLE:View.GONE);
        parallelTools.setAlpha(.92f);
    }
    private void setParallelPairAxis(int axis){
        if(!parallelMode()||!presentation.setParallelPairAxis(axis))return;
        setParallelControlsVisible(false);
        cancelPresentationTouches();liveReflow=true;layoutDirty=true;relayout(true);
    }
    private void setFullscreen(boolean value){
        if(ending||presentation.workspaceFullscreen()==value)return;
        if(value&&primary()==null){pickApp();return;}
        splitDivider.cancel();
        splitPreview=null;splitCommitting=false;
        clearSplitResizeMaskImmediate();
        boolean scheduleLayout=!fullscreenMotion.waitingForLayout();
        fullscreenMotion.begin(value,scene.getLeft(),scene.getTop(),railTop(),railBottom());
        cancelPresentationTouches();
        presentation.setWorkspaceFullscreen(value);
        saveMenuPreferences();
        updatePresentation(scheduleLayout);
    }
    private void cancelPresentationTouches(){
        if(splitDivider!=null)splitDivider.cancel();
        focusGate.invalidate();
        dismissDockInteraction();
        if(parallelDragWindow!=null)endParallelTileDrag(0,0,false);
        if(parallelWindowControls!=null)parallelWindowControls.cancelSlotPick(false);
        cancelParallelResize();
        parallelEdgeGesture.cancel();
        if(backGesture!=null)backGesture.cancel();trackingRail=false;touchedSide=null;touchedAddCard=false;railDismissReady=false;railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;main.removeCallbacks(armRailDrag);
        for(AppWindow w:new ArrayList<>(windows)){
            w.cancelTouch();w.railDragging=false;
            if(w.closing){remove(w);continue;}
            w.x.value+=w.sweep.value;w.x.velocity+=w.sweep.velocity;w.sweep.snap(0);
            w.y.value+=w.sweepY.value;w.y.velocity+=w.sweepY.velocity;w.sweepY.snap(0);
        }
    }
    private void updatePresentation(boolean scheduleLayout){
        railActivity.invalidate();
        WindowInsets insets=scene.getRootWindowInsets();
        if(insets!=null){
            android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
            fullscreenInsets=InsetBackdropHost.safeInsets(insets,bounds.width(),bounds.height(),getResources().getDisplayMetrics().density);
        }
        updateStageControls();
        configureFullscreenWindow();layoutDirty=true;
        // Both directions can change the scene origin. Retarget after its new bounds are known.
        if(scheduleLayout)scene.getViewTreeObserver().addOnPreDrawListener(fullscreenLayout);
        scene.requestLayout();refreshDock();focusCurrent();
    }
    private boolean layoutFullscreenFrame(){
        scene.getViewTreeObserver().removeOnPreDrawListener(fullscreenLayout);
        if(ending){fullscreenMotion.cancelLayout();return true;}
        AppWindow current=primary();
        fullscreenContentCard=current==null?null:slots.card(current.id).id;
        int dx=fullscreenMotion.shiftX(scene.getLeft()),dy=fullscreenMotion.shiftY(scene.getTop());
        boolean animate=fullscreenMotion.layoutApplied(dy,railTop(),railBottom())&&!paused&&!stopped;
        for(AppWindow w:windows){
            w.x.value+=dx;w.x.target+=dx;
            w.y.value+=dy;w.y.target+=dy;
        }
        applyingFullscreenLayout=true;
        try{
            relayout(animate);
            for(AppWindow w:windows)w.commitCanvasFrame();
            applyFrame();
        }finally{applyingFullscreenLayout=false;}
        return true;
    }
    private void finishFullscreenContent(){
        if(fullscreenContentCard==null||fullscreenMotion.waitingForLayout())return;
        for(AppWindow w:windows){
            WorkspaceCard card=slots.card(w.id);
            if(w.requestedCanvas!=null&&card!=null&&fullscreenContentCard.equals(card.id))return;
        }
        fullscreenContentCard=null;
    }
    private float presentedRailTop(){return fullscreenMotion.railTop(railTop());}
    private float presentedRailBottom(){return fullscreenMotion.railBottom(railBottom());}
    private float presentedPerspectiveHorizon(){return (presentedRailTop()+presentedRailBottom())/2f;}
    private boolean stepFullscreenChrome(double dt){
        if(!fullscreenMotion.active())return false;
        boolean moving=fullscreenMotion.step(dt);
        renderFullscreenChrome();
        return moving;
    }
    private void finishFullscreenChrome(){
        if(!fullscreenMotion.active())return;
        fullscreenMotion.finish();
        renderFullscreenChrome();
    }
    private void renderFullscreenChrome(){
        if(parallelMode())return;
        boolean fullscreen=presentation.immersive(),transitioning=fullscreenMotion.active();
        StageLayout controlsLayout=layout();
        boolean topHandleMode=controlsLayout.usesTopHandle();
        float full=fullscreenMotion.progress(),normal=1-full;
        boolean interactive=!fullscreen;
        float toolbarInset=transitioning&&fullscreen?fullscreenInsets.top:0;
        float dockInset=transitioning&&fullscreen?fullscreenInsets.bottom:0;
        float restoreInset=transitioning&&!fullscreen?fullscreenInsets.bottom:0;
        float distance=dp(10);
        if(topRailHandle!=null&&!topHandleMode){
            topRailHandle.setVisibility(View.GONE);
            setChromeButtonInteractive(topRailHandle,false);
        }
        if(topHandleMode||controlsLayout.sideActionPair){
            renderChrome(toolbar,false,0,0);
            toolbar.setChromeInteractive(false);
            renderChrome(restoreButton,false,0,0);
            setChromeButtonInteractive(restoreButton,false);
            if(topHandleMode&&topRailHandle!=null){
                topRailHandle.setAlpha(1f);
                topRailHandle.setVisibility(View.VISIBLE);
                setChromeButtonInteractive(topRailHandle,true);
                positionTopRailHandle();
            }
        }else{
            renderChrome(toolbar,interactive||transitioning,normal,toolbarInset-full*distance);
            toolbar.setChromeInteractive(interactive);
            if(scene.getWidth()>0){
                float toolbarX=style.railRight?scene.getWidth()-toolbar.getLayoutParams().width:0;
                if(transitioning&&fullscreen)toolbarX+=style.railRight?-fullscreenInsets.right:fullscreenInsets.left;
                toolbar.setTranslationX(toolbarX);
            }
            renderChrome(restoreButton,fullscreen||transitioning,full,restoreInset+normal*distance);
            setChromeButtonInteractive(restoreButton,fullscreen);
            restoreButton.setTranslationX(transitioning&&!fullscreen?-fullscreenInsets.left:0);
        }
        boolean showDock=interactive&&dockShown,showReveal=interactive&&dockVisibility.revealAvailable();
        renderChrome(dock,showDock||transitioning&&dockShown,normal,full*distance-dockInset);
        dock.setChromeInteractive(showDock);
        float dockX=transitioning&&fullscreen?(fullscreenInsets.left-fullscreenInsets.right)/2f:0;
        dock.setTranslationX(dockX);
        float revealX=dockX,revealY=full*distance-dockInset;
        if(dockReveal!=null&&dockVisibility.revealAvailable()&&bottomRail()){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)dockReveal.getLayoutParams();
            revealX+=dp(StageLayout.PRIMARY_HORIZONTAL_MARGIN_DP)-(scene.getWidth()-lp.width)/2f;
            revealY+=(presentedRailTop()+presentedRailBottom()+lp.height)/2f+lp.bottomMargin-scene.getHeight();
        }
        renderChrome(dockReveal,showReveal||transitioning&&dockVisibility.revealAvailable(),normal,revealY);
        setChromeButtonInteractive(dockReveal,showReveal);
        if(dockReveal!=null)dockReveal.setTranslationX(revealX);
    }
    private static void renderChrome(View view,boolean visible,float alpha,float translationY){
        if(view==null)return;
        view.setAlpha(alpha);
        view.setTranslationY(translationY);
        view.setVisibility(visible?View.VISIBLE:View.GONE);
    }
    private static void setChromeButtonInteractive(View button,boolean interactive){
        if(button==null||button.isClickable()==interactive)return;
        button.setClickable(interactive);
        button.setFocusable(interactive);
        button.setImportantForAccessibility(interactive?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void configureFullscreenWindow(){
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        WindowManager.LayoutParams attributes=getWindow().getAttributes();
        // Keep cutout policy constant so fullscreen does not change the host configuration.
        attributes.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        refreshRatePolicy.setMaxRefreshRate(LiveDisplay.preferredRefreshRate(WindowCompat.activityDisplay(this)));
        long now=SystemClock.uptimeMillis();
        boolean activeMotion=isHostMotionActive();
        float targetRate=paused||stopped||ending?0f:refreshRatePolicy.targetRefreshRate(now,activeMotion);
        attributes.preferredRefreshRate=targetRate;
        appliedRefreshRate=targetRate;
        getWindow().setAttributes(attributes);
        scheduleRefreshRateRelax(now,activeMotion);
        WindowCompat.setSystemBarsVisible(getWindow(),!presentation.immersive());
        backdropHost.fullscreen(presentation.immersive());
    }
    private boolean isHostMotionActive(){
        return animating||frameMoving||fullscreenMotion.active()||trackingRail||dockDragging
                ||movingWindow!=null||(splitDivider!=null&&splitDivider.dragging());
    }
    private void syncHostRefreshRate(boolean returningFromStop){
        android.view.Window window=getWindow();
        if(window==null)return;
        // Sleep can change the available physical modes without a configuration change.
        if(returningFromStop)refreshRatePolicy.setMaxRefreshRate(LiveDisplay.preferredRefreshRate(WindowCompat.activityDisplay(this)));
        long now=SystemClock.uptimeMillis();
        boolean activeMotion=isHostMotionActive();
        float targetRate=paused||stopped||ending?0f:refreshRatePolicy.targetRefreshRate(now,activeMotion);
        if(returningFromStop||Math.abs(appliedRefreshRate-targetRate)>=0.01f){
            appliedRefreshRate=targetRate;
            WindowManager.LayoutParams attributes=window.getAttributes();
            if(returningFromStop||Math.abs(attributes.preferredRefreshRate-targetRate)>=0.01f){
                attributes.preferredRefreshRate=targetRate;
                window.setAttributes(attributes);
            }
        }
        scheduleRefreshRateRelax(now,activeMotion);
    }
    private void scheduleRefreshRateRelax(long now,boolean activeMotion){
        main.removeCallbacks(relaxRefreshRate);
        if(paused||stopped||ending||appliedRefreshRate<=0f)return;
        long delay=refreshRatePolicy.nextRelaxDelayMs(now,activeMotion);
        if(delay>=0L)main.postDelayed(relaxRefreshRate,delay+16L);
    }
    private void positionRestore(WindowInsets insets){
        android.graphics.Insets cutout=WindowCompat.displayCutoutInsetsIgnoringVisibility(insets);
        menuCutoutTop=cutout.top;
        FrameLayout.LayoutParams layout=(FrameLayout.LayoutParams)restoreButton.getLayoutParams();
        int bottom=cutout.bottom+dp(8),left=cutout.left+dp(8);
        if(dock==null)return;
        int dockTop=0,dockBottom=dp(StageLayout.DOCK_INSET_DP)-dock.heightPx();
        int dockLeft=dp(24),dockRight=dockLeft,dockGravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
        if(parallelMode()){
            android.graphics.Insets systemSpace=WindowCompat.navigationBarsAndCutoutInsetsIgnoringVisibility(insets);
            FrameLayout.LayoutParams sceneInsets=(FrameLayout.LayoutParams)scene.getLayoutParams();
            // Keep tap targets centered above Home's gesture region, and the complete bar
            // above any actual system navigation buttons or cutout.
            int touchBottom=insets.getMandatorySystemGestureInsets().bottom-dp(22);
            int safeBottom=Math.max(0,Math.max(systemSpace.bottom,touchBottom)-sceneInsets.bottomMargin);
            int safeLeft=dp(12)+Math.max(0,systemSpace.left-sceneInsets.leftMargin);
            int safeRight=dp(12)+Math.max(0,systemSpace.right-sceneInsets.rightMargin);
            int safeTop=dp(8)+Math.max(0,systemSpace.top-sceneInsets.topMargin);
            MenuPreferences.DockPosition position=parallelTools.position();
            ParallelControlsPresentation.Placement placement=ParallelControlsPresentation.place(
                    scene.getWidth(),scene.getHeight(),getResources().getDisplayMetrics().density,
                    safeLeft,safeRight,safeTop,safeBottom,dock.heightPx(),position.right(),position.heightPermille());
            parallelTools.place(placement);
            dock.setRevealDirection(placement.adjacent(),position.right(),placement.dockTop()<placement.handleY());
            dockTop=placement.dockTop();
            dockBottom=0;
            dockLeft=placement.dockLeft();
            dockRight=placement.dockRight();
            dockGravity=Gravity.TOP|edgeGravity(position.right());
        }
        if(layout.bottomMargin!=bottom||layout.leftMargin!=left){
            layout.bottomMargin=bottom;layout.leftMargin=left;restoreButton.setLayoutParams(layout);
        }
        if(topHandleMenu())positionTopRailHandle();
        FrameLayout.LayoutParams bar=(FrameLayout.LayoutParams)dock.getLayoutParams();
        if(bar.gravity!=dockGravity||bar.topMargin!=dockTop||bar.bottomMargin!=dockBottom
                ||bar.leftMargin!=dockLeft||bar.rightMargin!=dockRight){
            bar.gravity=dockGravity;bar.topMargin=dockTop;bar.bottomMargin=dockBottom;
            bar.leftMargin=dockLeft;bar.rightMargin=dockRight;
            dock.setLayoutParams(bar);
        }
    }
    private void remove(AppWindow w){
        if(w.removed)return;
        discardPreparedFrame(w);
        if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
        if(parallelSelection!=null&&parallelSelection.window()==w)parallelSelection=null;
        if(parallelFocus==w){keyboard.release(service,session);parallelFocus=null;}
        int previousPrimary=slots.primary();
        WorkspaceCard removedFromCard=slots.card(w.id);
        String removedCardId=removedFromCard==null?null:removedFromCard.id;
        stageSurfaceFailures.remove(w.display);
        if(deferredStageSelection==w){deferredStageSelection=null;deferredStageSelectionAfter=null;}
        railActivity.invalidate();railActivity.forget(w.display);railActivityFailed=false;liveReflow=true;
        w.clearRailFrame();
        w.pendingPhysicalReturn=false;
        w.destroyMirror();
        if(splitResizeMask.onWindowRemoved(w.windowId))syncSplitResizeOverlayBounds();
        w.removed=true;if(w.load!=null){loads.cancel(w.load,android.os.SystemClock.uptimeMillis());w.load=null;}w.cancelTouch();canvasBudget.release(w.id);windows.remove(w);slots.remove(w.id);layoutDirty=true;scene.removeView(w);scene.removeView(w.badge);scene.removeView(w.chrome);
        if(removedCardId!=null){
            boolean cardStillExists=false;
            for(AppWindow other:windows){WorkspaceCard c=slots.card(other.id);if(c!=null&&removedCardId.equals(c.id)){cardStillExists=true;break;}}
            if(!cardStillExists)railActivity.forgetCard(removedCardId);
            if(railRadialMenu!=null&&railRadialMenu.isHighlighting(removedCardId))railRadialMenu.dismissImmediate();
        }
        if(pendingSelection==w.id)pendingSelection=-1;
        if(touchedSide==w){touchedSide=null;trackingRail=false;railMenuHolding=false;}
        int displayToClose=w.display>=0?w.display:w.pendingCloseDisplay;
        w.pendingCloseDisplay=-1;
        IWorkbenchService remote=service;if(remote!=null&&displayToClose>=0)worker.execute(()->{try{remote.closeLiveWindow(displayToClose,session);}catch(Exception ignored){}finally{main.post(this::focusCurrent);}});
        AppWindow promoted=primary();arrange(true);
        if(promoted!=null)ensureCardLoading(promoted,true);
        if(promoted!=null&&promoted.id!=previousPrimary&&railNeedsResume(promoted))resumeRailCard(promoted,this::focusCurrent,null);
        else focusCurrent();
        changed();
    }
    private AppWindow byId(int id){for(AppWindow w:windows)if(w.id==id)return w;return null;}
    private void pickApp(){pickApp(null);}
    private void pickApp(String targetCardId){
        if(ending)return;if(appPanel!=null&&appPanel.isShowing())return;
        if(splitDivider!=null)splitDivider.cancel();
        dismissDockInteraction();
        setParallelControlsVisible(false);
        parallelSelection=null;
        appPanel=new AppPanel(this,new AppPanel.Host(){
            public List<AppPanel.Item> selected(){
                List<AppPanel.Item> result=new ArrayList<>();
                for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)
                    result.add(new AppPanel.Item(w.id,w.component,w.name+(slots.card(w.id).apps.size()>1?" · 组合":""),parallelMode()?w==inputTarget():i==0,w.ready,w.failed,i,slots.size(),w.userId));
                return result;
            }
            public void add(String component){add(component,0);}
            public void add(String component,int userId){addApp(component,userId,targetCardId);}
            public boolean supportsClones(){return true;}
            public void remove(int id){AppWindow w=byId(id);if(w!=null)StageActivity.this.remove(w);}
            public void move(int id,int delta){if(slots.moveSide(id,delta)){arrange(true);changed();}}
            public void select(int id){AppWindow w=byId(id);if(w!=null)selectFromPicker(w,targetCardId);}
        }).forWorkbench(this::recentAppsForPicker);
        if(targetCardId!=null){
            for(AppWindow w:windows)if(slots.card(w.id).id.equals(targetCardId)){appPanel.replacing(cardName(w));break;}
        }
        else if(parallelMode()&&parallelTiles.size()==ParallelSession.MAX_VISIBLE)appPanel.replacingAny();
        AppPanel panel=appPanel;activeDialog=panel;
        syncParallelEdgeGesture();
        panel.setOnDismissListener(d->{if(activeDialog==panel)activeDialog=null;if(appPanel==panel)appPanel=null;recoverAfterDialog();});
        panel.show();backGesture.watchDialog(panel);focusPicker();updateDockHold();
    }
    private void closeParallelCard(String cardId){
        for(AppWindow w:new ArrayList<>(windows))if(slots.card(w.id).id.equals(cardId))remove(w);
    }
    private void focusCurrent(){if(externalPicker||railPresentationBlocked())return;if(activeDialog!=null&&activeDialog.isShowing())focusPicker();else focusInputTarget();}
    private void recoverAfterDialog(){
        updateDockHold();
        syncParallelEdgeGesture();
        focusCurrent();scheduleLoads();syncRailActivity();updateSecureWindowBanner();
    }
    private void changed(){
        refreshDock();memoryGeneration++;saveState();if(appPanel!=null)appPanel.refresh();renderMemory();
        if(presentation.immersive()||layoutDirty)main.post(this::relayout);
        scheduleMemory(MemorySamplingPolicy.Trigger.CHANGED,false);syncRailActivity();
    }
    private MemorySamplingPolicy memoryPolicy(){
        boolean detail=memoryDialog!=null&&memoryDialog.isShowing();
        // StageMenu displays local ActivityManager.getMemoryInfo() directly; only invoke
        // shell-side dumpsys meminfo subprocesses when Memory Details is open (or local info fails).
        boolean summary=stageMenuDialog!=null&&stageMenuDialog.isShowing()&&systemMemoryKb()[1]<=0;
        memorySampling.update(summary,detail,stopped,ending);return memorySampling;
    }
    private void scheduleMemory(MemorySamplingPolicy.Trigger trigger,boolean changed){
        main.removeCallbacks(memoryTick);long delay=memoryPolicy().delay(trigger,changed);if(delay>=0)main.postDelayed(memoryTick,delay);
    }
    private void sampleMemory(){
        if(!memoryPolicy().active()||sampling||service==null)return;
        if(loads.busy()){scheduleMemory(MemorySamplingPolicy.Trigger.LOAD_BUSY,false);return;}sampling=true;int generation=memoryGeneration;IWorkbenchService remote=service;
        sampler.execute(()->{Bundle result;try{result=remote.liveMemory(session);}catch(Exception error){result=new Bundle();}
            Bundle received=result;main.post(()->{sampling=false;memoryReport=received;renderMemory();
                scheduleMemory(MemorySamplingPolicy.Trigger.COMPLETE,generation!=memoryGeneration);});});
    }
    private static String memorySize(long kb){
        if(kb<0)return "暂不可用";
        return kb>=1024*1024?String.format(java.util.Locale.ROOT,"%.2f GB",kb/1048576d):Math.round(kb/1024d)+" MB";
    }
    private Bundle memoryUsage(){return memoryReport==null?null:memoryReport.getBundle("usage");}
    private long memoryTotal(){Bundle values=memoryUsage();if(values==null)return -1;long sum=0;boolean any=false;
        List<String> keys=new ArrayList<>();keys.add(MemorySampler.HOST);keys.add(MemorySampler.HELPER);
        for(AppWindow w:windows)keys.add(ComponentName.unflattenFromString(w.component).getPackageName());
        for(String key:keys){long value=values.getLong(key,-1);if(value>=0){sum+=value;any=true;}}
        return any?sum:-1;
    }
    private boolean memoryComplete(){Bundle values=memoryUsage();if(values==null)return false;
        if(values.getLong(MemorySampler.HOST,-1)<0||values.getLong(MemorySampler.HELPER,-1)<0)return false;
        for(AppWindow w:windows)if(values.getLong(ComponentName.unflattenFromString(w.component).getPackageName(),-1)<0)return false;
        return memoryReport.getBoolean("complete");
    }
    private long[] systemMemoryKb(){
        android.app.ActivityManager am=getSystemService(android.app.ActivityManager.class);
        if(am!=null){
            android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            if(info.totalMem>0)return new long[]{Math.max(0,info.availMem/1024),info.totalMem/1024};
        }
        if(memoryReport!=null)return new long[]{memoryReport.getLong("availableKb",-1),memoryReport.getLong("deviceKb",-1)};
        return new long[]{-1,-1};
    }
    private void renderMemory(){
        boolean menuVisible=stageMenuDialog instanceof WorkbenchDialog&&stageMenuDialog.isShowing();
        boolean detailActive=memoryPolicy().active();
        if(!menuVisible&&!detailActive)return;
        long[] systemMemory=systemMemoryKb();
        if(menuVisible)
            StageMenu.updateMemorySummary((WorkbenchDialog)stageMenuDialog,StageMenuPresentation.memorySummary(systemMemory[0],systemMemory[1],memoryReport!=null));
        if(!detailActive)return;
        long total=memoryTotal();
        if(memoryRows!=null){
            memoryRows.removeAllViews();
            addMemoryRow("系统可用 / 总内存",systemMemory[0]>=0&&systemMemory[1]>0?memorySize(systemMemory[0])+" / "+memorySize(systemMemory[1]):"暂不可用");
            addMemoryRow("工作台与已加入应用",total<0?"暂不可用":"约 "+memorySize(total));
            Bundle usage=memoryUsage();addMemoryRow("纸飞工作台",usage==null?"暂不可用":memorySize(usage.getLong(MemorySampler.HOST,-1)));
            addMemoryRow("内置服务",usage==null?"暂不可用":memorySize(usage.getLong(MemorySampler.HELPER,-1)));
            for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)addMemoryRow(w.name+(i==0?" · 主窗":""),usage==null?"暂不可用":memorySize(usage.getLong(ComponentName.unflattenFromString(w.component).getPackageName(),-1)));
        }
        if(BuildConfig.DEBUG&&memoryReport!=null){
            org.json.JSONObject report=new org.json.JSONObject();try{report.put("totalKb",total).put("availableKb",systemMemory[0]).put("deviceKb",systemMemory[1]).put("complete",memoryComplete()).put("durationMs",memoryReport.getLong("durationMs")).put("cached",memoryReport.getBoolean("cached"));Bundle usage=memoryUsage();if(usage!=null)for(String key:usage.keySet())report.put(key,usage.getLong(key));}catch(Exception ignored){}
            getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("memory_report",report.toString()).apply();
        }
    }
    private void addMemoryRow(String name,String value){addMetricRow(memoryRows,name,value,WorkbenchUi.ACCENT);}
    private void addMetricRow(LinearLayout container,String name,String value,int valueColor){
        if(container==null)return;
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(14),dp(12),dp(14));
        TextView label=WorkbenchUi.text(this,name,14,WorkbenchUi.INK);label.setSingleLine();label.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView amount=WorkbenchUi.text(this,value,14,valueColor);amount.setFontFeatureSettings("tnum");amount.setPadding(dp(12),0,0,0);row.addView(amount);container.addView(row);
    }
    private boolean powerMonitoringActive(){
        boolean menuShowing=stageMenuDialog!=null&&stageMenuDialog.isShowing();
        boolean detailShowing=memoryDialog!=null&&memoryDialog.isShowing();
        return PowerMonitorPolicy.active(menuShowing,detailShowing,powerOverlayEnabled,paused,stopped,ending);
    }
    private void schedulePower(boolean immediate){
        main.removeCallbacks(powerTick);
        long delay=PowerMonitorPolicy.nextDelayMs(powerMonitoringActive(),immediate);
        if(delay>=0)main.postDelayed(powerTick,delay);
    }
    private void samplePower(){
        if(!powerMonitoringActive()||powerSampling||sampler.isShutdown())return;
        powerSampling=true;
        sampler.execute(()->{
            PowerMonitorPolicy.RawSample raw=PowerSampler.sample(StageActivity.this);
            main.post(()->{
                powerSampling=false;
                if(ending)return;
                powerMonitor.record(raw);
                renderPower();
                schedulePower(false);
            });
        });
    }
    private void renderPower(){
        PowerMonitorPolicy.Snapshot snap=powerMonitor.latest();
        if(powerOverlay!=null&&powerOverlayEnabled)powerOverlay.render(snap);
        if(stageMenuDialog instanceof WorkbenchDialog&&stageMenuDialog.isShowing()){
            StageMenu.updatePowerSummary((WorkbenchDialog)stageMenuDialog,
                    PowerMonitorPolicy.compactSummary(snap),PowerOverlayView.textColorFor(snap));
        }
        if(powerRows!=null){
            powerRows.removeAllViews();
            addMetricRow(powerRows,"实时整机功耗",PowerMonitorPolicy.detailPowerValue(snap),
                    snap.powerState==PowerMonitorPolicy.PowerState.CHARGING?PowerOverlayView.COLOR_CHARGING:WorkbenchUi.ACCENT);
            addMetricRow(powerRows,"电池温度",PowerMonitorPolicy.detailTemperatureValue(snap),
                    PowerOverlayView.textColorFor(snap));
            if(snap.hasCurrentAndVoltage()){
                addMetricRow(powerRows,"电流 / 电压",PowerMonitorPolicy.detailElectricalValue(snap),WorkbenchUi.MUTED);
            }
        }
    }
    private void setPowerOverlayEnabled(boolean enabled,boolean announce){
        if(powerOverlayEnabled==enabled)return;
        powerOverlayEnabled=enabled;
        syncPowerOverlay();
        saveMenuPreferences();
        syncSideSecondaryAction();
        schedulePower(true);
        if(announce)notice(enabled?"已开启功耗浮标（可拖动）":"已关闭功耗浮标");
    }
    private void syncPowerOverlay(){
        if(powerOverlay==null)return;
        boolean visible=powerOverlayEnabled&&!ending;
        powerOverlay.setVisibility(visible?View.VISIBLE:View.GONE);
        if(visible){
            positionPowerOverlay();
            powerOverlay.render(powerMonitor.latest());
        }
    }
    private void positionPowerOverlay(){
        if(powerOverlay==null||scene==null||scene.getWidth()==0||scene.getHeight()==0)return;
        float top=dp(6);
        if(presentation.immersive()){
            WindowInsets insets=scene.getRootWindowInsets();
            if(insets!=null){
                int cutoutTop=WindowCompat.displayCutoutInsetsIgnoringVisibility(insets).top;
                if(cutoutTop>0)top=Math.max(top,cutoutTop+dp(4));
            }
        }
        powerOverlay.setSafeBounds(dp(8),top,scene.getWidth()-dp(8),scene.getHeight()-dp(8));
    }
    private void showMemory(){
        if(ending)return;WorkbenchDialog dialog=new WorkbenchDialog(this,"内存与功耗","功耗每 2 秒 · 内存每 15 秒更新",480);
        powerRows=WorkbenchUi.column(dialog.getContext());dialog.body.addView(powerRows);
        android.widget.Switch overlaySwitch=WorkbenchUi.toggle(dialog.getContext(),dialog.body,"常驻功耗浮标","在工作台角落悬浮显示功耗与温度，支持拖动",powerOverlayEnabled);
        overlaySwitch.setOnCheckedChangeListener((buttonView,isChecked)->setPowerOverlayEnabled(isChecked,false));
        dialog.divider();
        memoryRows=WorkbenchUi.column(dialog.getContext());dialog.body.addView(memoryRows);dialog.divider();
        TextView note=WorkbenchUi.text(dialog.getContext(),"功耗为整机电池端估算（含屏幕与系统），受机型电流精度及充放电状态影响；按需低频采样，关闭后不占后台。内存按进程 PSS 估计，包含应用原有内存。",12,WorkbenchUi.MUTED);note.setPadding(dp(12),0,dp(12),dp(8));dialog.body.addView(note);
        dialog.action("完成",false,dialog::dismiss);memoryDialog=dialog;showWorkbenchDialog(dialog);renderMemory();renderPower();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);schedulePower(true);
    }
    private void leave(){leave(null);}
    private void leave(Runnable afterClose){
        if(ending)return;
        ending=true;syncTouchLayer();release(afterClose);
        if(afterClose==null)finish();
    }
    private volatile boolean legacyCloseDisconnected;
    private void returnHome(){
        if(ending)return;
        legacyCloseDisconnected=false;
        Intent home=new Intent(this,MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_HOME,true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)){
            startActivity(home);
            leave();
            return;
        }
        leave(()->completeLegacyReturnHome(home,0));
    }
    private void completeLegacyReturnHome(Intent home,int attempts){
        main.post(()->{
            if(isDestroyed())return;
            if(legacyCloseDisconnected
                    || PlatformCapabilities.shouldLaunchHomeAfterLegacyClose(true,!paused&&!stopped)){
                try{startActivity(home);}catch(RuntimeException ignored){}
                finish();
                return;
            }
            if(attempts<80){
                main.postDelayed(()->completeLegacyReturnHome(home,attempts+1),25);
            }else{
                finish();
            }
        });
    }
    private void legacyReturnHomeFailed(IWorkbenchService remote,LiveStageCleanup.SessionOwnership ownership){
        main.post(()->{
            if(isDestroyed())return;
            ending=false;
            LiveStageCleanup.SessionOwnership effective=remote!=service
                    ?LiveStageCleanup.SessionOwnership.sessionEnded()
                    :ownership;
            recoverAfterFailedClose(effective);
            if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
            if(!paused&&!stopped)Toast.makeText(this,"无法安全交还应用任务，请重试",Toast.LENGTH_LONG).show();
        });
    }
    private LiveStageCleanup.SessionOwnership verifySessionOwnership(IWorkbenchService remote){
        if(remote==null)return LiveStageCleanup.SessionOwnership.sessionEnded();
        try{
            Bundle state=remote.liveStageWindows(session);
            if(state==null)return LiveStageCleanup.SessionOwnership.unverified();
            return LiveStageCleanup.SessionOwnership.fromServiceReply(
                    state.containsKey("sessionActive"),
                    state.getBoolean("sessionActive",false),
                    state.getStringArray("windowIds"),
                    state.getIntArray("displayIds"));
        }catch(Exception|LinkageError error){
            android.util.Log.w("WorkbenchScene","Unable to verify live window ownership after failed close",error);
            return LiveStageCleanup.SessionOwnership.unverified();
        }
    }
    private void resetWindowLiveStateAfterCloseFailure(AppWindow w,int pendingCloseDisplay,boolean failed){
        int oldDisplay=w.display;
        w.finishTouch();
        if(oldDisplay>=0){
            railActivity.forget(oldDisplay);
            stageSurfaceFailures.remove(oldDisplay);
        }
        w.display=-1;
        syncPlayerBrightness();
        w.pendingCloseDisplay=pendingCloseDisplay;
        w.ready=false;
        w.requested=false;
        w.failed=failed;
        w.retrying=false;
        w.launchAuthorized=false;
        w.load=null;
        w.resetFrameCount();
        w.lastFrameTimestampNanos=0L;
        w.minValidFrameNanos=0L;
        w.postReclaimPending=false;
        w.postReclaimFrameAfterNanos=0L;
        w.sawDeferredZeroTimestampFrame=false;
        w.backingProtectionGeneration++;
        w.activityPaused=false;
        w.pauseFrameGate.reset();
        w.pauseEscapeGuard.onResumedOrReset();
        w.clearRailFrame();
        w.pendingPhysicalReturn=false;
        w.clearFullscreenPreview();
        w.canvasRevision++;
        w.canvasCommits.clear();
        w.requestedCanvas=null;
        w.inputResize=null;
        w.bufferEdge=0;
        w.canvasStale=false;
        w.imeResize.clear();
        w.fullscreenCanvasFailed=false;
        w.reflowAfterOpen=false;
        w.portraitLayout.reset();
        w.portraitSourceValid=false;
        w.portraitImeKnown=false;
        w.portraitImeVisible=false;
        w.portraitProbedAt=0;
        canvasBudget.release(w.id);
        w.qualityChosen=false;
        w.plannedBufferEdge=0;
        if(parallelFocus==w)parallelFocus=null;
        if(pendingSelection==w.id)pendingSelection=-1;
        w.sizeRenderTarget();
        w.syncTextureOpacity();
    }
    private void recoverAfterFailedClose(LiveStageCleanup.SessionOwnership ownership){
        focusGate.invalidate();
        railActivity.invalidate();
        railActivityFailed=false;
        boolean resetAny=false;
        for(AppWindow w:windows){
            LiveStageCleanup.ClientWindowState state=new LiveStageCleanup.ClientWindowState(
                    w.windowId,w.display,w.pendingCloseDisplay,w.ready,w.requested,w.failed,
                    w.load!=null,w.activeSurface!=null,w.available,w.removed||w.closing);
            LiveStageCleanup.WindowRecovery recovery=LiveStageCleanup.planWindowRecovery(state,ownership);
            switch(recovery.action){
                case IGNORE:
                    break;
                case KEEP_READY:
                    w.load=null;
                    w.pendingCloseDisplay=-1;
                    w.activityPaused=false;
                    w.pauseEscapeGuard.onResumedOrReset();
                    w.clearRailFrame();
                    stageSurfaceFailures.remove(w.display);
                    break;
                case KEEP_EXISTING_UNREADY:
                    if(w.display>=0&&w.display!=recovery.serverDisplayId){
                        railActivity.forget(w.display);
                        stageSurfaceFailures.remove(w.display);
                    }
                    w.display=recovery.serverDisplayId;
                    w.pendingCloseDisplay=-1;
                    w.requested=true;
                    w.ready=false;
                    w.load=null;
                    w.activityPaused=false;
                    w.pauseEscapeGuard.onResumedOrReset();
                    w.clearRailFrame();
                    stageSurfaceFailures.remove(recovery.serverDisplayId);
                    if(!w.failed&&shouldAutoLoad(w)){
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(w.available,true));
                        ensureWindowLoading(w,slots.primaryCard(w.id));
                    }else if(!w.failed){
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(w.available,false));
                    }else if(w.cover.getVisibility()!=View.VISIBLE){
                        w.cover.showStatus("连接中断 · 点按重试");
                    }
                    w.syncTextureOpacity();
                    break;
                case RESET_RELEASED:
                    resetAny=true;
                    resetWindowLiveStateAfterCloseFailure(w,-1,false);
                    if(!w.available){
                        w.failed=true;
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(false,false));
                    }else if(shouldAutoLoad(w)){
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,true));
                        ensureWindowLoading(w,slots.primaryCard(w.id));
                    }else{
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,false));
                    }
                    w.syncTextureOpacity();
                    break;
                case RESET_SESSION_ENDED:
                    resetAny=true;
                    resetWindowLiveStateAfterCloseFailure(w,-1,true);
                    w.cover.showStatus(w.available?"连接状态已变化 · 点按重试":RailLazyLoadPolicy.waitingStatus(false,false));
                    w.syncTextureOpacity();
                    break;
                case MARK_UNVERIFIED_RETRY:
                    resetAny=true;
                    resetWindowLiveStateAfterCloseFailure(w,recovery.pendingCloseDisplayId,true);
                    w.cover.showStatus(w.available?"窗口状态未确认 · 点按重试":RailLazyLoadPolicy.waitingStatus(false,false));
                    w.syncTextureOpacity();
                    break;
                case KEEP_UNOPENED:
                    w.load=null;
                    if(!w.failed&&LiveStageCleanup.shouldAutoLoadUnopened(ownership)&&shouldAutoLoad(w)){
                        ensureWindowLoading(w,slots.primaryCard(w.id));
                    }
                    break;
            }
        }
        if(resetAny)finishSplitPreview();
        updateTitle();
        refreshDock();
    }
    // Switching focus does not necessarily change the set of windows requesting screen-on.
    private void syncFocusedScreenOn(){
        if(screenOnMode==ScreenOnMode.PRIMARY&&screenOnDisplays.length>0)syncKeepScreenOn();
    }
    private boolean hasVisibleScreenOnRequest(){
        if(switchingDefinition||screenOnDisplays.length==0)return false;
        if(screenOnMode==ScreenOnMode.PRIMARY){
            AppWindow w=inputTarget();
            return w!=null&&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&w.activeSurface!=null
                    &&ScreenOnPolicy.requested(screenOnDisplays,w.display);
        }
        for(AppWindow w:windows){
            if(!w.ready||w.removed||w.closing||w.activityPaused||w.activeSurface==null)continue;
            if(parallelMode()){
                if(parallelTile(w)<0)continue;
            }else if(!slots.primaryCard(w.id)){
                if(!isWindowKeptActive(w)||railHidden()||iconRail()||w.clipApplied&&w.cachedClip.isEmpty())continue;
            }
            if(ScreenOnPolicy.requested(screenOnDisplays,w.display))return true;
        }
        return false;
    }
    private float appliedBrightness=PlayerBrightness.SYSTEM;
    private void syncPlayerBrightness(){
        AppWindow w=paused||stopped||ending||switchingDefinition?null:inputTarget();
        boolean valid=w!=null&&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&w.activeSurface!=null;
        float value=playerBrightness.retainOnly(valid?w.display:-1);
        if(value==appliedBrightness)return;
        android.view.Window window=getWindow();
        if(window==null)return;
        WindowManager.LayoutParams attributes=window.getAttributes();
        attributes.screenBrightness=value;
        window.setAttributes(attributes);
        appliedBrightness=value;
    }
    private void syncKeepScreenOn(){
        syncPlayerBrightness();
        boolean foreground=!paused&&!stopped&&!ending;
        boolean keepOn=ScreenOnPolicy.shouldKeepOn(foreground,screenOnMode,
                foreground&&screenOnMode!=ScreenOnMode.ALWAYS&&hasVisibleScreenOnRequest());
        if(keepScreenOnApplied==keepOn)return;
        android.view.Window window=getWindow();
        if(window==null)return;
        keepScreenOnApplied=keepOn;
        if(keepOn)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void release(){release(null);}
    private void release(Runnable afterClose){
        syncKeepScreenOn();
        dismissDockInteraction();
        unregisterScreenOffUnlockReceiver();
        screenOffPaused=false;screenOffCycle=null;
        main.removeCallbacks(relaxRefreshRate);
        clearSplitResizeMaskImmediate();
        main.removeCallbacks(portraitTick);main.removeCallbacks(checkInputStatusTask);portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();
        railActivity.invalidate();keyboard.release(service,session);stopAnimation();main.removeCallbacks(armRailDrag);loads.clear(android.os.SystemClock.uptimeMillis());main.removeCallbacks(loadTick);main.removeCallbacks(memoryTick);main.removeCallbacks(powerTick);saveState();if(persistence!=null)persistence.flushCurrent();
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        if(activeDialog!=null&&activeDialog.isShowing())activeDialog.dismiss();
        for(AppWindow w:windows){w.cancelTouch();w.pendingPhysicalReturn=false;w.releaseMirror();}IWorkbenchService remote=service;
        if(remote!=null&&!worker.isShutdown()){
            worker.execute(()->{
                boolean closeSucceeded=false;
                try{closeSucceeded=PlatformCapabilities.isLegacyCloseComplete(remote.closeLiveStage(session),false);}
                catch(android.os.RemoteException disconnected){legacyCloseDisconnected=true;closeSucceeded=true;}
                catch(Exception ignored){}
                if(afterClose!=null){
                    if(closeSucceeded)afterClose.run();
                    else legacyReturnHomeFailed(remote,verifySessionOwnership(remote));
                }
            });
        }else if(afterClose!=null){
            afterClose.run();
        }
    }
    private void syncAllTextureOpacity(){
        for(AppWindow w:windows)w.syncTextureOpacity();
        syncDisplayMirrors();
    }
    private boolean isDisplayMirrorHostAvailable(){
        return started&&!paused&&!stopped&&!ending&&!switchingDefinition&&!restoring&&!externalPicker
                &&!fullscreenMotion.active()&&!dockDragging&&movingWindow==null&&parallelDragWindow==null
                &&!stageBackgroundPrepared&&!stageSurfacesParked;
    }
    private boolean hasCardMotion(){
        return animating||frameMoving||lastFrameNanos!=0
                ||LiveMirrorPolicy.railInMotion(trackingRail,railDragArmed,railGesture.axis);
    }
    private boolean isDisplayMirrorHostSettled(){
        return isDisplayMirrorHostAvailable()&&!hasCardMotion()&&!isDisplayMirrorResizing();
    }
    private boolean isDisplayMirrorResizing(){
        return stylePreviewing||resizing||canvasSettling()||(splitDivider!=null&&splitDivider.resizing())||parallelResizeAxis!=null;
    }
    // Dialogs and scrims draw above the SurfaceView. Only a backdrop already recording
    // the TextureView needs to defer a new mirror until that backdrop closes.
    private boolean usesTextureBackdrop(){
        return backdropHost!=null&&backdropHost.scene.isFolderBackdropActive();
    }
    private boolean isFlatNonOverlappingWindow(AppWindow w){
        if(w==null)return false;
        if(parallelMode())return !w.parallelHidden&&w!=parallelDragWindow;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        return card!=null&&slots.primaryCard(w.id)&&!card.effectiveFreeform();
    }
    private boolean isDisplayMirrorEligible(AppWindow w){
        if(w==null||!mirrorDisplaySupported||android.os.Build.VERSION.SDK_INT<LiveMirrorPolicy.MIN_SDK)return false;
        boolean flatNonOverlapping=isFlatNonOverlappingWindow(w);
        boolean coverVisible=w.cover!=null&&w.cover.getVisibility()==View.VISIBLE;
        boolean hasOverlayPreview=w.railPreview!=null||w.fullscreenPreview!=null;
        boolean pendingResize=w.requestedCanvas!=null||w.inputResize!=null;
        boolean windowInteractive=!w.removed&&!w.closing&&!w.failed&&!w.activityPaused&&!railNeedsResume(w);
        LiveMirrorPolicy.Inputs inputs=new LiveMirrorPolicy.Inputs(
                android.os.Build.VERSION.SDK_INT,
                mirrorDisplaySupported,
                w.display,
                w.ready&&w.frames>0,
                windowInteractive,
                coverVisible,
                hasOverlayPreview,
                pendingResize,
                stageSurfaceBlocksInput(w)||w.postReclaimPending||w.wakeGate.pending(),
                isDisplayMirrorHostSettled(),
                usesTextureBackdrop(),
                flatNonOverlapping,
                w.cropApplied,
                w.clipApplied,
                (float)w.tilt.value,
                w.getAlpha(),
                w.canvasWidth,
                w.canvasHeight,
                w.getScaleX(),
                w.getScaleY(),
                w.effectiveCornerRadiusPx());
        return LiveMirrorPolicy.shouldMirror(inputs);
    }
    private void deactivateAllDisplayMirrors(){
        if(!anyDisplayMirrorActive)return;
        if(backdropHost!=null)backdropHost.scene.setRailOverMirror(false);
        anyDisplayMirrorActive=false;
        for(AppWindow w:windows)w.deactivateMirror();
    }
    private void releaseAllDisplayMirrors(){
        anyDisplayMirrorActive=false;
        for(AppWindow w:windows)w.releaseMirror();
    }
    private boolean shouldHoldMirrorsForOpaqueMask(){
        return splitResizeOverlay!=null
                &&(splitResizeMask.isDragging()||splitResizeMask.isCommitting())
                &&!splitResizeOverlay.hasCommittedOpaqueFrame();
    }
    private void onSplitResizeMaskOpaqueCommitted(){
        if(ending||paused||stopped)return;
        if(splitResizeMask.isDragging()||splitResizeMask.isCommitting()){
            syncDisplayMirrors();
        }
    }
    private boolean anyMaskedMirrorPendingAttachment(){
        for(AppWindow w:windows){
            if(!w.removed&&!w.closing&&splitResizeMask.isMasked(w.windowId)
                    &&w.mirror!=null&&w.mirror.isPendingAttachment()){
                return true;
            }
        }
        return false;
    }
    // Removing a SurfaceView can expose wallpaper for a frame before TextureView takes
    // over. During motion only retain existing attachments, never fetch or insert one.
    private boolean canRetainPrimaryMirrors(){
        if(!isDisplayMirrorHostAvailable()||usesTextureBackdrop()||stylePreviewing)return false;
        // A resize spring can move just two panes. Keep checking their stationary neighbours.
        return splitResizeMask.isActive()||(!parallelMode()&&!resizing&&splitPreview==null
                &&(splitDivider==null||!splitDivider.resizing()));
    }
    private boolean stationaryPrimaryMirror(AppWindow w){
        return w.mirror!=null&&w.mirror.isAttachedTo(w.display,w.canvasWidth,w.canvasHeight)
                &&!w.removed&&!w.closing&&!w.failed&&w.ready&&!w.activityPaused&&!w.railDragging
                &&w.requestedCanvas==null&&w.inputResize==null&&w.fullscreenPreview==null&&w.railPreview==null
                &&!w.cropApplied&&!w.clipApplied&&w.getAlpha()==1f&&w.cover.getVisibility()!=View.VISIBLE
                &&!stageSurfaceBlocksInput(w)&&!w.postReclaimPending&&!w.wakeGate.pending()
                &&isFlatNonOverlappingWindow(w)&&!railNeedsResume(w)
                &&LiveMirrorPolicy.stationaryPose(w.x,w.y,w.width,w.height,w.tilt,w.sweep,w.sweepY);
    }
    private void retainStationaryPrimaryMirrors(){
        if(!anyDisplayMirrorActive)return;
        if(!canRetainPrimaryMirrors()){deactivateAllDisplayMirrors();return;}
        anyDisplayMirrorActive=false;
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            if(w.mirror==null||!w.mirror.isEngaged())continue;
            if(!splitResizeMask.isMasked(w.windowId)&&stationaryPrimaryMirror(w))anyDisplayMirrorActive=true;
            else w.deactivateMirror();
        }
    }
    private void syncDisplayMirrors(){
        if(!mirrorDisplaySupported||android.os.Build.VERSION.SDK_INT<LiveMirrorPolicy.MIN_SDK){
            deactivateAllDisplayMirrors();
            return;
        }
        if(shouldHoldMirrorsForOpaqueMask()){
            return;
        }
        if(hasCardMotion()){
            retainStationaryPrimaryMirrors();
            return;
        }
        if(!isDisplayMirrorHostAvailable()||usesTextureBackdrop()){
            deactivateAllDisplayMirrors();
            return;
        }
        if(isDisplayMirrorResizing()){
            if(!anyDisplayMirrorActive)return;
            if(!splitResizeMask.isActive()){deactivateAllDisplayMirrors();return;}
            // Leave already attached, stationary neighbours alone. Removing their SurfaceViews
            // during another pane's resize briefly exposes the wallpaper through an unmasked hole.
            anyDisplayMirrorActive=false;
            for(int i=0;i<windows.size();i++){
                AppWindow w=windows.get(i);
                if(w.mirror==null||!w.mirror.isEngaged())continue;
                if(splitResizeMask.keepStationaryMirror(w.windowId,w.requestedCanvas!=null||w.inputResize!=null)
                        &&w.mirror.isActive()&&!w.removed&&!w.closing&&!w.activityPaused&&!w.parallelHidden
                        &&w.fullscreenPreview==null&&w.railPreview==null)anyDisplayMirrorActive=true;
                else w.deactivateMirror();
            }
            return;
        }
        boolean anyActive=false;
        for(AppWindow w:windows){
            syncDisplayMirror(w);
            if(w.mirror!=null&&w.mirror.isEngaged())anyActive=true;
        }
        anyDisplayMirrorActive=anyActive;
    }
    private void syncDisplayMirror(AppWindow w){
        if(w==null)return;
        if(hasCardMotion()&&canRetainPrimaryMirrors()&&stationaryPrimaryMirror(w))return;
        boolean eligible=isDisplayMirrorEligible(w);
        if(!eligible){
            if(w.mirror!=null){
                if(w.display<=0||w.activityPaused||!isFlatNonOverlappingWindow(w)){
                    w.mirror.releaseControl();
                }else{
                    w.mirror.sync(false,w.display,w.canvasWidth,w.canvasHeight,0f,null);
                }
            }
            return;
        }
        if(w.mirror==null){
            w.mirror=new LiveDisplayMirror(this,w);
            w.mirror.setOnAttached(()->{if(splitResizeMask.isCommitting())scheduleSplitResizeMaskReveal();});
        }
        float localRadius=LiveMirrorPolicy.localCornerRadiusPx(
                w.effectiveCornerRadiusPx(),w.getScaleX(),w.getScaleY());
        w.mirror.sync(true,w.display,w.canvasWidth,w.canvasHeight,localRadius,
                (displayId,radiusPx,generation)->requestDisplayMirror(w,displayId,radiusPx,generation));
        if(w.mirror.isEngaged())anyDisplayMirrorActive=true;
    }
    private void requestDisplayMirror(AppWindow w,int displayId,float localCornerRadiusPx,int generation){
        IWorkbenchService remote=service;
        if(remote==null||ending||!mirrorDisplaySupported||worker.isShutdown())return;
        worker.execute(()->{
            android.view.SurfaceControl control=null;
            boolean hardFailure=false;
            try{
                control=remote.mirrorLiveDisplay(displayId,localCornerRadiusPx,session);
            }catch(android.os.RemoteException|SecurityException|LinkageError error){
                hardFailure=true;
            }catch(RuntimeException ignored){}
            final android.view.SurfaceControl fetched=control;
            final boolean permanentFailure=hardFailure;
            main.post(()->{
                if(ending||w.removed||w.closing||w.mirror==null||service!=remote){
                    if(fetched!=null)fetched.release();
                    return;
                }
                boolean currentRequest=w.mirror.isCurrentRequest(generation);
                if(fetched==null){
                    if(currentRequest){
                        if(permanentFailure){
                            mirrorDisplaySupported=false;
                            deactivateAllDisplayMirrors();
                        }else if(w.display==displayId&&isDisplayMirrorEligible(w)){
                            if(++mirrorFailureCount>=2){
                                mirrorDisplaySupported=false;
                                deactivateAllDisplayMirrors();
                            }
                        }
                    }
                    w.mirror.onMirrorFetched(generation,displayId,localCornerRadiusPx,null,
                            false,w.canvasWidth,w.canvasHeight,localCornerRadiusPx);
                    return;
                }
                if(!currentRequest){
                    fetched.release();
                    return;
                }
                mirrorFailureCount=0;
                boolean stillEligible=w.display==displayId&&isDisplayMirrorEligible(w);
                float currentLocalRadius=LiveMirrorPolicy.localCornerRadiusPx(
                        w.effectiveCornerRadiusPx(),w.getScaleX(),w.getScaleY());
                w.mirror.onMirrorFetched(generation,displayId,localCornerRadiusPx,fetched,
                        stillEligible,w.canvasWidth,w.canvasHeight,currentLocalRadius);
                if(w.mirror.isEngaged())anyDisplayMirrorActive=true;
            });
        });
    }
    @Override protected void onUserLeaveHint(){
        super.onUserLeaveHint();
        if(switchingDefinition)return;
        boolean parkSurfaces=StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT);
        if(StagePresentation.shouldPrepareBackgroundHandoff(ending,started,isChangingConfigurations(),
                externalPicker,stageBackgroundPrepared,parkSurfaces)&&service!=null){
            stageBackgroundPrepared=true;
            syncAllTextureOpacity();
            snapshotStageTasks();
        }
    }
    @Override protected void onPause(){
        discardPreparedFrame();
        for(AppWindow w:windows)w.cancelWakeProbe();
        if(stageMenuDialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)stageMenuDialog);
        cancelStylePreview();
        activeImeGeneration++;unregisterDefaultImeObserver();
        if(rotationController!=null)rotationController.onPause();
        focusGate.invalidate();
        if(splitDivider!=null)splitDivider.cancel();
        cancelParallelResize();clearSplitResizeMaskImmediate();keyboard.release(service,session);
        paused=true;refreshRatePolicy.reset();syncHostRefreshRate(false);syncKeepScreenOn();syncTouchLayer();
        main.removeCallbacks(portraitTick);main.removeCallbacks(powerTick);
        portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();
        dismissDockInteraction();parallelEdgeGesture.cancel();parallelEdgeGesture.updateExclusion(false);
        setParallelControlsVisible(false);updateDockHold();
        super.onPause();
    }
    private void handlePendingAppLockResume(String unlockedId){
        if(ending||paused||stopped||switchingDefinition||pendingAppLockWindowId==null)return;
        String pendingId=pendingAppLockWindowId;
        if(unlockedId!=null&&!pendingId.equals(unlockedId))return;
        pendingAppLockWindowId=null;
        for(AppWindow w:windows){
            if(!pendingId.equals(w.windowId)||w.removed||w.closing)continue;
            if(unlockedId!=null){
                if(w.failed||w.display<0)retryWindow(w);
                return;
            }
            if(w.failed&&w.display<0){
                w.launchAuthorized=false;pendingSelection=RailLazyLoadPolicy.clearPendingSelection(pendingSelection,w.id);
                w.cover.showStatus("需要解锁后才能打开 · 点按重试");
            }
            break;
        }
        syncRailActivity();
    }
    @Override protected void onResume(){
        boolean returningFromStop=stopped;
        super.onResume();paused=false;stopped=false;stageBackgroundPrepared=false;
        registerDefaultImeObserver();
        unregisterScreenOffUnlockReceiver();
        refreshRatePolicy.onInteraction(SystemClock.uptimeMillis());
        syncHostRefreshRate(returningFromStop);
        if(rotationController!=null)rotationController.onResume();
        if(switchingDefinition){syncTouchLayer();return;}
        if(stageSurfacesParked&&service!=null){
            syncAllTextureOpacity();
            restoreStageSurfaces(null,0);
        }else if((stageReclaimPending||pendingAppLockWindowId!=null)&&service!=null){
            syncAllTextureOpacity();
            screenOffPaused=false;
            reconcileStageTasks(null,0);
        }else{
            // Queue the wake before any focus/rail work. Its completion performs both once.
            boolean wakingDisplays=resumeFromScreenOffIfNeeded();
            resumeStageUi(wakingDisplays);
            syncAllTextureOpacity();
        }
        flushPendingPackageChanges();
        refreshDefaultInputMethod(true);
    }
    private boolean isDeviceInteractive(){
        android.os.PowerManager pm=getSystemService(android.os.PowerManager.class);
        if(pm==null)return true;
        try{return pm.isInteractive();}catch(RuntimeException ignored){return true;}
    }
    private void pauseStageForScreenOff(){
        if(!PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT))return;
        if(screenOffPaused||service==null)return;
        screenOffPaused=true;
        registerScreenOffUnlockReceiver();
        screenOffCycle=new ScreenOffPolicy();
        reconcileScreenOffDisplays();
    }
    private int[] activeScreenOffDisplays(){
        int[] ids=new int[windows.size()];
        int count=0;
        for(AppWindow w:windows){
            if(w.display>0&&!w.removed&&!w.closing&&railActivity.needsScreenOffPause(w.display))ids[count++]=w.display;
        }
        return count==ids.length?ids:java.util.Arrays.copyOf(ids,count);
    }
    // A load, resize or resume in flight when onStop ran can publish a display afterwards.
    private void reconcileScreenOffDisplays(int... reactivated){
        if(!stopped||!screenOffPaused||service==null||ending||switchingDefinition)return;
        ScreenOffPolicy cycle=screenOffCycle;
        if(cycle==null)return;
        int[] added=cycle.newlyActive(activeScreenOffDisplays(),reactivated);
        if(added.length==0)return;
        IWorkbenchService remote=service;
        worker.execute(()->{
            if(setScreenActiveReply(remote,added,false).success)return;
            main.post(()->{
                if(!stopped||!screenOffPaused||ending||switchingDefinition||remote!=service)return;
                int[] retry=cycle.retryTargets(screenOffCycle,added,activeScreenOffDisplays());
                if(retry.length>0)worker.execute(()->retryScreenActive(remote,retry,false));
            });
        });
    }
    private ScreenOffPolicy.WakeReply setScreenActiveReply(IWorkbenchService remote,int[] displays,boolean active){
        try{
            Bundle result=remote.setLiveWindowsActive(displays,active,session);
            if(result!=null&&result.getBoolean("success")){
                boolean stateChanged=result.getBoolean("stateChanged",true);
                int[] changed=active?result.getIntArray("changedDisplays"):null;
                return new ScreenOffPolicy.WakeReply(true,stateChanged,changed,null,null);
            }
            boolean stateChanged=result!=null&&result.getBoolean("stateChanged",false);
            int[] changed=active&&result!=null?result.getIntArray("changedDisplays"):null;
            int[] empty=extractEmptyDisplays(result,displays);
            int[] missing=extractMissingDisplays(result,displays,empty);
            android.util.Log.w("WorkbenchScene","Screen visibility rejected, active="+active
                    +" displays="+java.util.Arrays.toString(displays)
                    +" detail="+(result==null?null:result.getString("detail")));
            return new ScreenOffPolicy.WakeReply(false,stateChanged,changed,empty,missing);
        }catch(Exception error){
            android.util.Log.w("WorkbenchScene","Screen visibility failed, active="+active
                    +" displays="+java.util.Arrays.toString(displays),error);
            return new ScreenOffPolicy.WakeReply(false,false,null,null,null);
        }
    }
    // One failed transaction can contain a lost display. Give each surviving member one try.
    private void retryScreenActive(IWorkbenchService remote,int[] displays,boolean active){
        for(int display:displays)setScreenActiveReply(remote,new int[]{display},active);
    }
    private static boolean containsDisplay(int[] displays,int display){
        if(displays==null)return false;
        for(int item:displays)if(item==display)return true;
        return false;
    }
    private boolean resumeFromScreenOffIfNeeded(){
        ScreenOffPolicy cycle=screenOffCycle;
        if(cycle==null)return false;
        int[] displays=cycle.beginWake(activeScreenOffDisplays(),stageSurfaceFailures);
        screenOffPaused=false;
        if(displays==null||displays.length==0){
            if(cycle.wakeInFlight())return true;
            if(!cycle.hasPendingWake()&&!cycle.hasActiveWakeBatches())screenOffCycle=null;
            return false;
        }
        if(service==null){screenOffCycle=null;return false;}
        int generation=stageSurfaceGeneration;
        IWorkbenchService remote=service;
        int[] preWakeFrames=new int[displays.length];
        for(int i=0;i<displays.length;i++){
            for(AppWindow w:windows)if(w.display==displays[i]){preWakeFrames[i]=w.frames;break;}
        }
        worker.execute(()->{
            long requestedAt=System.nanoTime();
            ScreenOffPolicy.WakeOutcome outcome=ScreenOffPolicy.wakeDisplays(displays,
                    batch->setScreenActiveReply(remote,batch,true));
            main.post(()->{
                boolean currentCycle=cycle==screenOffCycle;
                boolean accepted=currentCycle&&cycle.acceptWakeResult(displays);
                boolean latestWake=currentCycle&&cycle.finishWake(displays);
                if(currentCycle&&!cycle.hasPendingWake()&&!cycle.hasActiveWakeBatches())screenOffCycle=null;
                if(!accepted||ending||remote!=service)return;
                for(int display:outcome.restored)railActivity.resumed(display);
                for(int display:outcome.failed)railActivity.markResumeRequired(display);
                boolean foreground=!paused&&!stopped&&!switchingDefinition&&!screenOffPaused&&generation==stageSurfaceGeneration;
                if(foreground){
                    for(int wokenDisplay:outcome.woken){
                        int startFrames=0;
                        for(int i=0;i<displays.length;i++)if(displays[i]==wokenDisplay){startFrames=preWakeFrames[i];break;}
                        AppWindow wokenWindow=windowForDisplay(wokenDisplay);
                        if(wokenWindow!=null&&!wokenWindow.removed&&!wokenWindow.closing){
                            wokenWindow.beginWakeTransition(requestedAt,startFrames,false);
                        }
                    }
                }
                List<AppWindow> reopenTargets=new ArrayList<>();
                for(int display:outcome.missing){
                    AppWindow emptyWindow=windowForDisplay(display);
                    boolean emptyOnly=containsDisplay(outcome.empty,display);
                    if(prepareEmptyWindowForReopen(emptyWindow,display,emptyOnly,false,"应用已结束 · 点按重试")){
                        boolean visibleTarget=slots.primaryCard(emptyWindow.id)
                                ||(parallelMode()&&parallelTile(emptyWindow)>=0);
                        if(foreground&&visibleTarget)reopenTargets.add(emptyWindow);
                    }
                }
                if(outcome.failed.length>0||outcome.missing.length>0){
                    android.util.Log.w("WorkbenchScene","SCREEN_WAKE_RECOVERY restored="
                            +java.util.Arrays.toString(outcome.restored)+" woken="
                            +java.util.Arrays.toString(outcome.woken)+" empty="
                            +java.util.Arrays.toString(outcome.empty)+" missing="
                            +java.util.Arrays.toString(outcome.missing)+" failed="
                            +java.util.Arrays.toString(outcome.failed));
                }
                if(foreground){
                    for(AppWindow target:reopenTargets)retryWindow(target,slots.primaryCard(target.id),false);
                }
                if(!latestWake||!foreground)return;
                if(!resumeLoadedSelection(outcome.restored.length>0?outcome.restored:null))focusCurrent();
                if(outcome.failed.length>0)railActivityFailed=false;
                syncRailActivity();
            });
        });
        return true;
    }
    private void registerScreenOffUnlockReceiver(){
        if(screenOffUnlockReceiver!=null)return;
        android.content.BroadcastReceiver receiver=new android.content.BroadcastReceiver(){
            @Override public void onReceive(android.content.Context context,Intent intent){
                if(!Intent.ACTION_USER_PRESENT.equals(intent==null?null:intent.getAction()))return;
                unregisterScreenOffUnlockReceiver();
                if(stopped&&screenOffPaused&&!ending){
                    // Wait briefly so unlocking directly back into StageActivity cancels the handoff.
                    main.removeCallbacks(deferredScreenOffHandoff);
                    main.postDelayed(deferredScreenOffHandoff,350L);
                }
            }
        };
        screenOffUnlockReceiver=receiver;
        android.content.IntentFilter filter=new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        try{
            if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,android.content.Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(receiver,filter);
        }catch(RuntimeException ignored){
            screenOffUnlockReceiver=null;
        }
    }
    private void unregisterScreenOffUnlockReceiver(){
        main.removeCallbacks(deferredScreenOffHandoff);
        android.content.BroadcastReceiver receiver=screenOffUnlockReceiver;
        if(receiver==null)return;
        screenOffUnlockReceiver=null;
        try{unregisterReceiver(receiver);}catch(RuntimeException ignored){}
    }
    private void resumeStageUi(boolean deferFocusAndRail){
        if(paused||ending||switchingDefinition)return;
        activityProbe.markActive(SystemClock.uptimeMillis());
        main.removeCallbacks(portraitTick);
        main.postDelayed(portraitTick,PORTRAIT_PROBE_INTERVAL_MS);
        updateDockHold();if(!imagePicking)externalPicker=false;
        parallelEdgeGesture.updateExclusion(parallelEdgeAvailable());
        syncKeepScreenOn();
        syncPowerOverlay();
        schedulePower(true);
        syncTouchLayer();
        if(started){
            if(!animating){liveReflow=false;arrange(false);}
            if(!deferFocusAndRail&&!resumeLoadedSelection(null))main.post(this::focusCurrent);
            scheduleLoads();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);
            loadDockRecents();
            if(!deferFocusAndRail)syncRailActivity();
        }
    }
    private int[] openStageDisplays(){
        int count=0;
        for(AppWindow window:windows)if(window.display>0)count++;
        int[] displays=new int[count];
        int index=0;
        for(AppWindow window:windows)if(window.display>0)displays[index++]=window.display;
        return displays;
    }
    private boolean stageSurfaceBlocksInput(AppWindow window){
        return stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning||(!stageSurfaceFailures.isEmpty()&&stageSurfaceFailures.contains(window.display));
    }
    private void retryStageWindow(AppWindow target){
        if(stageSurfaceResumePending||stageReclaimRunning)return;
        if(StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT))restoreStageSurfaces(target,0);
        else reconcileStageTasks(target,0);
    }
    private void finishStageRetryTarget(AppWindow retryTarget){
        if(retryTarget==null||retryTarget.removed||retryTarget.closing)return;
        if(stageSurfaceFailures.contains(retryTarget.display)){
            stageSurfaceFailures.remove(retryTarget.display);
            railActivity.forget(retryTarget.display);
            retryTarget.activityPaused=false;retryTarget.pauseEscapeGuard.onResumedOrReset();
            retryTarget.clearRailFrame();
            retryTarget.failed=true;retryTarget.ready=false;
            if(!parallelMode()&&!slots.primaryCard(retryTarget.id))select(retryTarget);
            else retryWindow(retryTarget,true,true);
        }else if(!parallelMode()&&!slots.primaryCard(retryTarget.id))select(retryTarget);
        else focusCurrent();
    }
    private void parkStageSurfaces(){
        stageReclaimPending=false;stageReclaimRunning=false;
        deferredStageSelection=null;deferredStageSelectionAfter=null;
        if(!StagePresentation.reclaimTasksAfterStop(ending,started,isChangingConfigurations())||service==null
                ||!StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                        android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT))return;
        stageSurfacesParked=true;
        ++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            try{
                Bundle result=remote.setLiveStagePresented(false,session);
                if(!result.getBoolean("success"))android.util.Log.w("WorkbenchScene","Unable to park workspace surfaces");
            }catch(Exception error){android.util.Log.w("WorkbenchScene","Workspace surface park failed",error);}
        });
    }
    private void snapshotStageTasks(){
        stageReclaimRunning=false;
        if(!StagePresentation.reclaimTasksAfterStop(ending,started,isChangingConfigurations())||service==null)return;
        stageReclaimPending=true;
        ++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            try{remote.reconcileLiveStage(true,session);}
            catch(Exception|LinkageError error){android.util.Log.w("WorkbenchScene","Workspace task snapshot failed",error);}
        });
    }
    private void restoreStageSurfaces(AppWindow retryTarget,int attempt){
        if(ending||stopped||service==null)return;
        stageSurfacesParked=false;stageSurfaceResumePending=true;
        int generation=++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            Bundle result;
            try{result=remote.setLiveStagePresented(true,session);}
            catch(Exception error){android.util.Log.w("WorkbenchScene","Workspace surface resume failed",error);result=new Bundle();}
            Bundle reply=result==null?Bundle.EMPTY:result;
            main.post(()->{
                if(ending||stopped||generation!=stageSurfaceGeneration||remote!=service)return;
                StageReclaimPolicy.Decision decision=StageReclaimPolicy.decide(
                        reply.getBoolean("success"),reply.getBoolean("hostPending"),reply.getBoolean("physicalRootPending"),attempt,
                        reply.getIntArray("failedDisplays"),openStageDisplays());
                if(decision.retry){
                    main.postDelayed(()->{
                        if(!ending&&!stopped&&generation==stageSurfaceGeneration)restoreStageSurfaces(retryTarget,attempt+1);
                    },decision.retryDelayMs);
                    return;
                }
                stageSurfaceResumePending=false;
                stageSurfacesParked=decision.keepPending;
                stageSurfaceFailures.clear();
                for(int display:decision.failureDisplays)stageSurfaceFailures.add(display);
                if(StageReenterPolicy.reconcileMarksAllFailed(
                        reply.getBoolean("success"),stageSurfaceFailures.size(),reply.getBoolean("hostPending"))){
                    for(AppWindow window:windows)if(window.display>0)stageSurfaceFailures.add(window.display);
                }
                java.util.Map<Integer,Long> reclaimedAfter=new java.util.HashMap<>();
                int[] reclaimed=reply.getIntArray("reclaimedDisplays");
                long[] perDisplayAfter=reply.getLongArray("reclaimedFrameAfterNanos");
                long fallbackAfter=reply.getLong("frameAfterNanos",0L);
                if(reclaimed!=null){
                    for(int i=0;i<reclaimed.length;i++){
                        long after=(perDisplayAfter!=null&&i<perDisplayAfter.length&&perDisplayAfter[i]>0L)
                                ?perDisplayAfter[i]:fallbackAfter;
                        reclaimedAfter.put(reclaimed[i],after);
                    }
                }
                for(AppWindow window:windows){
                    if(stageSurfaceFailures.contains(window.display)){window.pendingPhysicalReturn=false;window.cover.showStatus("画面未接续 · 点按重试");window.syncTextureOpacity();}
                    else{
                        Long after=reclaimedAfter.get(window.display);
                        window.markPostReclaimPending(after!=null?after:fallbackAfter);
                        window.secureWindow.onReclaimed();
                        window.showFrame();
                    }
                }
                resumeStageUi(false);
                if(!reclaimedAfter.isEmpty())scheduleImeProbe(inputTarget(),250);
                AppWindow deferred=deferredStageSelection;Runnable deferredAfter=deferredStageSelectionAfter;
                deferredStageSelection=null;deferredStageSelectionAfter=null;
                if(deferred!=null&&!deferred.removed&&!deferred.closing)select(deferred,deferredAfter);
                finishStageRetryTarget(retryTarget);
                if(!decision.keepPending)handlePendingAppLockResume(reply.getString("appLockUnlockedWindowId"));
                syncAllTextureOpacity();
            });
        });
    }
    private void reconcileStageTasks(AppWindow retryTarget,int attempt){
        if(ending||switchingDefinition||stopped||service==null)return;
        stageReclaimPending=false;stageReclaimRunning=true;
        int generation=++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            Bundle result;
            try{result=remote.reconcileLiveStage(false,session);}
            catch(Exception|LinkageError error){android.util.Log.w("WorkbenchScene","Workspace task reconcile failed",error);result=new Bundle();}
            Bundle reply=result==null?Bundle.EMPTY:result;
            main.post(()->{
                if(ending||stopped||generation!=stageSurfaceGeneration||remote!=service)return;
                stageReclaimRunning=false;
                StageReclaimPolicy.Decision decision=StageReclaimPolicy.decide(
                        reply.getBoolean("success"),reply.getBoolean("hostPending"),reply.getBoolean("physicalRootPending"),attempt,
                        reply.getIntArray("failedDisplays"),openStageDisplays());
                stageReclaimPending=decision.keepPending;
                if(decision.retry){
                    main.postDelayed(()->{
                        if(!ending&&!stopped&&generation==stageSurfaceGeneration)reconcileStageTasks(retryTarget,attempt+1);
                    },decision.retryDelayMs);
                    return;
                }
                stageSurfaceFailures.clear();
                for(int display:decision.failureDisplays)stageSurfaceFailures.add(display);
                if(StageReenterPolicy.reconcileMarksAllFailed(
                        reply.getBoolean("success"),stageSurfaceFailures.size(),reply.getBoolean("hostPending"))){
                    for(AppWindow window:windows)if(window.display>0)stageSurfaceFailures.add(window.display);
                }
                java.util.Map<Integer,Long> reclaimedAfter=new java.util.HashMap<>();
                int[] reclaimed=reply.getIntArray("reclaimedDisplays");
                long[] perDisplayAfter=reply.getLongArray("reclaimedFrameAfterNanos");
                long fallbackAfter=reply.getLong("frameAfterNanos",0L);
                if(reclaimed!=null){
                    for(int i=0;i<reclaimed.length;i++){
                        long after=(perDisplayAfter!=null&&i<perDisplayAfter.length&&perDisplayAfter[i]>0L)
                                ?perDisplayAfter[i]:fallbackAfter;
                        reclaimedAfter.put(reclaimed[i],after);
                    }
                }
                for(AppWindow window:windows){
                    if(stageSurfaceFailures.contains(window.display)){
                        window.pendingPhysicalReturn=false;
                        window.cover.showStatus("画面未接续 · 点按重试");
                        window.syncTextureOpacity();
                    }else{
                        Long after=reclaimedAfter.get(window.display);
                        if(after!=null)window.markPostReclaimPending(after);
                        else if(window.pendingPhysicalReturn)main.post(()->settlePhysicalReturn(window));
                        window.secureWindow.onReclaimed();
                        window.showFrame();
                    }
                }
                // A handoff moved the roots off their displays. Wake only after reclaiming them.
                resumeStageUi(!decision.keepPending&&resumeFromScreenOffIfNeeded());
                if(!reclaimedAfter.isEmpty())scheduleImeProbe(inputTarget(),250);
                AppWindow deferred=deferredStageSelection;Runnable deferredAfter=deferredStageSelectionAfter;
                deferredStageSelection=null;deferredStageSelectionAfter=null;
                if(deferred!=null&&!deferred.removed&&!deferred.closing)select(deferred,deferredAfter);
                finishStageRetryTarget(retryTarget);
                if(!decision.keepPending)handlePendingAppLockResume(reply.getString("appLockUnlockedWindowId"));
                syncAllTextureOpacity();
            });
        });
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(stopped&&level>=TRIM_MEMORY_COMPLETE&&!ending)leave();}
    @Override protected void onStop(){
        super.onStop();stopped=true;releaseAllDisplayMirrors();syncKeepScreenOn();syncTouchLayer();main.removeCallbacks(memoryTick);main.removeCallbacks(powerTick);
        StageReclaimPolicy.InterruptedResume interrupted=StageReclaimPolicy.interruptedOnStop(
                stageReclaimRunning,stageSurfaceResumePending);
        if(interrupted!=StageReclaimPolicy.InterruptedResume.NONE){
            ++stageSurfaceGeneration;
            stageReclaimRunning=false;
            stageSurfaceResumePending=false;
            stageSurfacesParked=interrupted==StageReclaimPolicy.InterruptedResume.SURFACES;
            stageReclaimPending=!stageSurfacesParked;
        }
        if(rotationController!=null)rotationController.onStop(isChangingConfigurations());
        if(!ending&&!switchingDefinition&&!externalPicker&&!isChangingConfigurations()){
            trackingRail=false;touchedSide=null;railDismissReady=false;railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;main.removeCallbacks(armRailDrag);
            for(AppWindow w:new ArrayList<>(windows)){w.cancelTouch();w.sweep.snap(0);w.sweepY.snap(0);w.railDragging=false;if(w.closing)remove(w);}arrange(false);stopAnimation();liveReflow=false;
            main.removeCallbacks(loadTick);saveState();
        }
        if(persistence!=null)persistence.flushCurrent();
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        boolean parkSurfaces=StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT);
        boolean interactive=isDeviceInteractive();
        if(parkSurfaces&&!switchingDefinition)parkStageSurfaces();
        else if(StagePresentation.shouldPauseForScreenOff(ending||switchingDefinition,started,isChangingConfigurations(),
                externalPicker,stageBackgroundPrepared,false,interactive))pauseStageForScreenOff();
        else if(StagePresentation.shouldSnapshotOnStop(ending||switchingDefinition,started,isChangingConfigurations(),
                externalPicker,stageBackgroundPrepared,false,interactive))snapshotStageTasks();
    }
    @Override protected void onDestroy(){discardPreparedFrame();clearSplitResizeMaskImmediate();releaseAllDisplayMirrors();main.removeCallbacks(relaxRefreshRate);main.removeCallbacks(flushPendingImeCompat);unregisterDefaultImeObserver();unregisterScreenOffUnlockReceiver();if(rotationController!=null)rotationController.onDestroy();if(touchLayer!=null)touchLayer.close();if(imeLayer!=null)imeLayer.close();if(backGesture!=null)backGesture.close();if(active.get()==this)active.clear();BridgeState.remove(bridgeListener);if(!ending)release();ending=true;worker.shutdown();sampler.shutdown();icons.shutdownNow();background.close();dockRecents.close();dockVisibility.close();if(dockCatalog!=null)dockCatalog.close();if(packageEvents!=null)packageEvents.close();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration config){
        discardPreparedFrame();
        deactivateAllDisplayMirrors();
        liveReflow=false;dismissDockInteraction();
        for(AppWindow w:windows){w.cancelTouch();w.pendingPhysicalReturn=false;}
        fullscreenContentCard=null;
        if(fullscreenMotion.active()){
            scene.getViewTreeObserver().removeOnPreDrawListener(fullscreenLayout);
            fullscreenMotion.cancelLayout();
            renderFullscreenChrome();
        }
        if(splitDivider!=null)splitDivider.cancel();
        cancelParallelResize();
        clearSplitResizeMaskImmediate();
        parallelEdgeGesture.cancel();
        super.onConfigurationChanged(config);if(rotationController!=null)rotationController.onConfigurationChanged();if(backGesture!=null)backGesture.cancel();configureFullscreenWindow();layoutDirty=true;scene.requestLayout();
    }
    private boolean stageChromeReady(){
        return StageReenterPolicy.isChromeReady(draft!=null,started,backdropHost!=null&&backdropHost.isSceneReady());
    }
    private void relayout(){relayout(liveReflow);}
    private void relayout(boolean animate){
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(ending||fullscreenMotion.waitingForLayout()||scene.getWidth()==0||scene.getHeight()==0)return;
        if(!stageChromeReady())return;
        if(parallelMode())syncParallelTiles();
        updateStageControls();
        int sceneW=scene.getWidth(),sceneH=scene.getHeight();
        boolean workspaceFullscreen=presentation.workspaceFullscreen();
        boolean sceneChanged=started&&(sceneW!=lastSceneWidth||sceneH!=lastSceneHeight);
        if(sceneChanged)layoutDirty=true;
        lastSceneWidth=sceneW;lastSceneHeight=sceneH;
        android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
        CanvasSize size=CanvasSize.from(bounds.width(),bounds.height(),getResources().getDisplayMetrics().densityDpi);
        if(stylePreviewing){
            if(stageMenuDialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)stageMenuDialog);
            cancelStylePreview();
        }
        if(size.width!=logicalWidth||size.height!=logicalHeight||size.density!=density||layoutDirty){
            layoutDirty=false;presentation.clearPrimaryCanvasRequest();resizeCanvas(size,animate,workspaceFullscreen,false,
                    null,sceneChanged&&!workspaceFullscreen&&!parallelMode()&&!applyingFullscreenLayout);
        }
        arrange(animate);
        saveState();
        refreshDock();if(appPanel!=null&&appPanel.isShowing())appPanel.configurationChanged();
        if(activeDialog instanceof WorkbenchDialog){
            if(activeDialog==stageMenuDialog)StageMenu.updateDirectStyle((WorkbenchDialog)activeDialog,style,isPhonePortraitNow(),isPortraitSceneNow(),presentation.workspaceFullscreen());
            ((WorkbenchDialog)activeDialog).fit();
        }syncRailActivity();syncSystemGestureExclusion();
    }
    private void positionTopRailHandle(){
        if(topRailHandle==null||scene==null||scene.getWidth()==0)return;
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)topRailHandle.getLayoutParams();
        topRailHandle.setTranslationX((scene.getWidth()-lp.width)/2f);
        StageLayout geometry=layout();
        float stripBottom=geometry.topRail()?presentedRailBottom():0f;
        topRailHandle.setTranslationY(geometry.menuHandleTop(stripBottom,lp.height,
                presentation.immersive()?menuCutoutTop:0));
    }
    // The rail and the saved Dock edge are physical positions regardless of locale.
    @android.annotation.SuppressLint("RtlHardcoded")
    private static int edgeGravity(boolean right){return right?Gravity.RIGHT:Gravity.LEFT;}
    private void positionSideActions(StageLayout geometry){
        sideActions.setHorizontal(geometry.actionPairHorizontal());
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)sideActions.getLayoutParams();
        int w=geometry.actionPairWidth(),h=geometry.actionPairHeight();
        int gravity=edgeGravity(false)|(presentation.immersive()?Gravity.BOTTOM:Gravity.TOP);
        int inset=geometry.actionPairInset();
        if(lp.width!=w||lp.height!=h||lp.gravity!=gravity||lp.topMargin!=inset){
            lp.width=w;lp.height=h;lp.gravity=gravity;
            lp.topMargin=lp.bottomMargin=inset;
            sideActions.setLayoutParams(lp);
        }
        sideActions.setTranslationX(geometry.actionPairLeft());
    }
    private void updateStageControls(){
        if(!stageChromeReady()){
            sideActions.setVisibility(View.GONE);
            toolbar.setVisibility(View.INVISIBLE);
            toolbar.setChromeInteractive(false);
            restoreButton.setVisibility(View.GONE);
            setChromeButtonInteractive(restoreButton,false);
            if(topRailHandle!=null){
                topRailHandle.setVisibility(View.GONE);
                setChromeButtonInteractive(topRailHandle,false);
            }
            parallelTools.setVisibility(View.GONE);
            return;
        }
        boolean parallel=parallelMode(),controlsVisible=presentation.parallelControlsVisible();
        StageLayout controlsLayout=parallel?null:layout();
        boolean topHandleMode=controlsLayout!=null&&controlsLayout.usesTopHandle();
        boolean pair=controlsLayout!=null&&controlsLayout.sideActionPair;
        sideActions.setVisibility(pair?View.VISIBLE:View.GONE);
        if(pair){positionSideActions(controlsLayout);syncSideSecondaryAction();}
        boolean cornerMenu=!parallel&&!topHandleMode&&!pair&&presentation.immersive();
        boolean showToolbar=!parallel&&!topHandleMode&&!pair&&!presentation.immersive();
        toolbar.setVisibility(showToolbar?View.VISIBLE:View.GONE);
        toolbar.setChromeInteractive(showToolbar);
        restoreButton.setVisibility(cornerMenu?View.VISIBLE:View.GONE);
        setChromeButtonInteractive(restoreButton,cornerMenu);
        if(topRailHandle!=null){
            topRailHandle.setVisibility(topHandleMode?View.VISIBLE:View.GONE);
            setChromeButtonInteractive(topRailHandle,topHandleMode);
            if(topHandleMode)positionTopRailHandle();
        }
        previewParallelEdge(parallelEdgeProgress);
        syncParallelEdgeGesture();
        parallelTools.expanded(controlsVisible);
        WindowInsets insets=scene.getRootWindowInsets();
        if(insets!=null)positionRestore(insets);
        positionPowerOverlay();
        if(!showToolbar)return;
        FrameLayout.LayoutParams bar=(FrameLayout.LayoutParams)toolbar.getLayoutParams();
        int barWidth=Math.round(railWidth());
        if(bar.width!=barWidth){bar.width=barWidth;toolbar.setLayoutParams(bar);toolbar.fit(barWidth);}
        toolbar.setTranslationX(style.railRight?scene.getWidth()-barWidth:0);
    }
    private boolean cardHasStaleCanvas(int windowId){
        WorkspaceCard card=slots.card(windowId);
        if(card==null)return false;
        for(AppWindow w:windows){
            WorkspaceCard other=slots.card(w.id);
            if(other!=null&&card.id.equals(other.id)&&w.canvasStale)return true;
        }
        return false;
    }
    private boolean cardHasOrientationMismatch(int windowId){
        WorkspaceCard card=slots.card(windowId);
        if(card==null||logicalWidth<=0||logicalHeight<=0)return false;
        boolean stageLandscape=logicalWidth>logicalHeight;
        for(AppWindow w:windows){
            WorkspaceCard other=slots.card(w.id);
            if(other!=null&&card.id.equals(other.id)&&!w.portraitCanvas
                    &&w.canvasWidth>0&&w.canvasHeight>0
                    &&(w.canvasWidth>w.canvasHeight)!=stageLandscape)return true;
        }
        return false;
    }
    private void adaptFullscreenPrimary(){
        if(parallelMode()||ending||paused||stopped||resizing||animating||layoutDirty||trackingRail||stylePreviewing)return;
        for(AppWindow w:windows)if(w.touching&&slots.primaryCard(w.id))return;
        if(!presentation.takePrimaryCanvasRequest())return;
        resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,presentation.workspaceFullscreen(),true);
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly){
        resizeCanvas(size,animate,fullscreenCanvas,primaryOnly,null,false);
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly,
                              List<AppWindow> selectedWindows,boolean sceneResize){
        boolean liveSplit=splitPreview!=null,keepLive=sceneResize||liveSplit||liveReflow||animate||parallelMode();
        boolean interactiveSplitCommit=splitCommitting||parallelResizeCommitting;
        boolean wholeScene=!primaryOnly&&selectedWindows==null;
        boolean fullscreenToggle=applyingFullscreenLayout;
        boolean alignFullscreenCanvas=sceneResize||applyingStyleLayout||primaryOnly||fullscreenToggle||selectedWindows!=null;
        boolean deferCanvas=alignFullscreenCanvas||interactiveSplitCommit;
        boolean parallelTransition=parallelLayoutChanged;
        if(wholeScene){
            parallelLayoutChanged=false;
            for(AppWindow w:new ArrayList<>(windows))if(w.closing)remove(w);
        }
        int oldWidth=logicalWidth,oldHeight=logicalHeight,oldDensity=density;
        logicalWidth=size.width;logicalHeight=size.height;density=size.density;
        if(wholeScene){trackingRail=false;touchedSide=null;if(!liveReflow&&!animate)stopAnimation();}
        boolean deferSideWindows=!parallelMode()&&wholeScene;
        int deferredSideCount=0;
        boolean hasOrdinaryDisplay=false,densityChanged=false;
        List<AppWindow> changedWindows=new ArrayList<>();
        for(AppWindow w:windows){
            if(primaryOnly&&(!slots.primaryCard(w.id)||w.closing))continue;
            if(selectedWindows!=null&&!selectedWindows.contains(w))continue;
            if(!animate||!w.railDragging){w.sweep.snap(0);w.sweepY.snap(0);w.railDragging=false;}
            if(deferSideWindows&&w.display>=0&&!slots.primaryCard(w.id)&&!w.closing){
                w.canvasStale=true;
                deferredSideCount++;
                continue;
            }
            w.canvasStale=false;
            int priorDensity=w.requestedCanvas==null?w.canvasDensity:w.requestedCanvas.density;
            if(resizeSurface(w,liveReflow,fullscreenCanvas,deferCanvas)){
                w.cancelTouch();
                changedWindows.add(w);
                if(w.display>=0){
                    if(w.bufferEdge==0)hasOrdinaryDisplay=true;
                    int nextDensity=w.requestedCanvas!=null?w.requestedCanvas.density:w.canvasDensity;
                    if(nextDensity!=priorDensity)densityChanged=true;
                }
            }
        }
        if(deferredSideCount>0&&!changedWindows.isEmpty()){
            android.util.Log.i("WorkbenchScene","RESIZE_DEFERRED_SIDE changed="+changedWindows.size()+" deferred="+deferredSideCount);
        }
        IWorkbenchService remote=service;if(remote==null||windows.isEmpty()){splitPreview=null;if(interactiveSplitCommit)clearSplitResizeMaskImmediate();return;}
        // Card removal and rail reflow need new positions, but usually leave every app canvas
        // unchanged. Keep their live frames visible and avoid even a no-op resize request.
        List<CanvasUpdate> updates=new ArrayList<>();
        for(AppWindow w:changedWindows)if(w.display>=0){
            CanvasUpdate update=new CanvasUpdate(w,parallelTransition,fullscreenToggle,sceneResize,interactiveSplitCommit);
            if(update.legacyFullscreen)w.retainFullscreenFrame(update);else w.clearFullscreenPreview();
            if(update.awaitFrame&&w.bufferEdge==0){
                // Let the display's resize traversal see the new buffer size while the View
                // still represents the last consumed frame.
                w.activeSurface.setDefaultBufferSize(update.size.width,update.size.height);
            }
            w.inputResize=update;
            updates.add(update);
        }
        if(updates.isEmpty()){
            if(!splitCommitting)splitPreview=null;
            return;
        }
        resizing=true;int generation=++canvasGeneration;
        if(interactiveSplitCommit)beginSplitResizeMaskCommit(updates,hasOrdinaryDisplay,densityChanged);
        for(AppWindow w:changedWindows)if(w.ready&&!keepLive&&!fullscreenToggle){w.cover.showStatus("正在调整窗口");}
        worker.execute(()->{
            boolean success=true;
            for(CanvasUpdate update:updates){
                Bundle resized;
                try{resized=resizeLiveCanvas(remote,update);}
                catch(Exception e){resized=Bundle.EMPTY;}
                success&=resized.getBoolean("success");
                Bundle response=resized;
                main.post(()->canvasResized(update,response,alignFullscreenCanvas));
            }
            boolean allSucceeded=success;
            main.post(()->{
                if(ending||generation!=canvasGeneration)return;resizing=false;
                if(!allSucceeded){
                    if(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(fullscreenToggle,sceneResize,interactiveSplitCommit)){
                        logicalWidth=oldWidth;logicalHeight=oldHeight;density=oldDensity;
                        for(CanvasUpdate update:updates){
                            if(update.window.requestedCanvas==update.size){
                                update.window.requestedCanvas=null;
                                update.window.canvasCommits.clear();
                                onSplitResizeMaskWindowSettled(update.window.windowId);
                            }
                            if(update.window.inputResize==update)update.window.inputResize=null;
                        }
                        if(wholeScene)for(AppWindow w:windows)if(w.bufferEdge==0)resizeSurface(w,false,false);
                    }
                    Toast.makeText(this,fullscreenToggle||interactiveSplitCommit?"部分应用未能调整窗口尺寸":"应用方向调整失败，请退出后重新进入",Toast.LENGTH_LONG).show();
                }
                onSplitResizeMaskRpcFinished();
                for(AppWindow w:windows)w.showFrame();arrange((liveReflow||animate)&&(!fullscreenToggle||!paused&&!stopped));saveState();focusCurrent();finishSplitPreview();scheduleLoads();syncRailActivity();
            });
        });
    }
    private Bundle resizeLiveCanvas(IWorkbenchService remote,CanvasUpdate update)throws android.os.RemoteException{
        CanvasSize size=update.size;
        try{
            Bundle reconfigured=remote.reconfigureLiveWindow(
                    update.display,size.width,size.height,size.density,update.legacyFullscreen,update.ignoreRestrictions,session);
            if(reconfigured!=null)return reconfigured;
        }catch(android.os.RemoteException ignored){
            // A helper retained from a previous build can still handle an ordinary resize.
        }
        if(update.legacyFullscreen)try{
            return remote.resizeLiveWindowForFullscreen(update.display,size.width,size.height,size.density,session);
        }catch(android.os.RemoteException ignored){
        }
        return remote.resizeLiveWindow(update.display,size.width,size.height,size.density,session);
    }
    private void canvasResized(CanvasUpdate update,Bundle resized,boolean alignFullscreenCanvas){
        AppWindow w=update.window;
        if(!ending&&!w.removed&&w.display==update.display){
            boolean success=resized.getBoolean("success");
            if(success){
                w.openedIgnoreRestrictions=update.ignoreRestrictions;
                int updatedDisplay=resized.getInt("displayId",update.display);
                if(updatedDisplay>0&&updatedDisplay!=w.display){
                    focusGate.invalidate();
                    railActivity.forget(w.display);railActivity.forget(updatedDisplay);
                    w.display=updatedDisplay;
                    update.effectiveDisplay=updatedDisplay;
                    w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();railActivityFailed=false;
                    w.portraitLayout.reset();w.portraitSourceValid=false;w.portraitImeKnown=false;
                    w.portraitImeVisible=false;w.portraitProbedAt=0;
                }
            }
            boolean resumed=resized.getBoolean("resumed");
            if(resumed){
                w.pauseFrameGate.resizeResumed(update.frames,w.frames);
                railActivity.resumed(w.display);w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();
                w.resumeRailFrameForResize(resized.getLong("frameAfterNanos",System.nanoTime()));
                railActivityFailed=false;applyFrame();main.post(this::syncRailActivity);
            }
            if(screenOffPaused&&(resumed||w.display!=update.display))reconcileScreenOffDisplays(resumed?w.display:-1);
            // A replacement display must never inherit the previous player's override.
            if(resumed||w.display!=update.display)syncPlayerBrightness();
            if(update.revision==w.canvasRevision){
                if(success&&(w.bufferEdge>0||update.awaitFrame)){
                    long frameAfter=resized.getLong("frameAfterNanos");
                    w.canvasCommits.add(update.size,frameAfter);
                    w.commitCanvasFrame();
                    if(w.fullscreenPreviewUpdate==update){
                        w.fullscreenPreviewAfter=(frameAfter>0?frameAfter:System.nanoTime())+update.previewSettleMs*1_000_000L;
                        w.revealFullscreenFrame();
                        main.postDelayed(()->{if(w.fullscreenPreviewUpdate==update)w.clearFullscreenPreview();},update.previewSettleMs+LEGACY_FULLSCREEN_PREVIEW_GRACE_MS);
                    }
                    if(update.deferInteraction&&w.requestedCanvas==update.size){
                        long graceMs=w.bufferEdge==0&&update.interactiveResize
                                ?Math.min(INTERACTION_FRAME_GRACE_MS,SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS-250L)
                                :INTERACTION_FRAME_GRACE_MS;
                        main.postDelayed(()->deferCanvasInteraction(update),graceMs);
                    }
                }else if(w.requestedCanvas==update.size){
                    if(success&&w.bufferEdge==0&&!update.awaitFrame){
                        if(alignFullscreenCanvas){
                            w.layoutCanvas(update.size);
                            applyFrame();
                        }else w.applyCanvasSize(update.size);
                        if(parallelMode()&&parallelTile(w)>=0){
                            w.layout(w.getLeft(),w.getTop(),w.getLeft()+w.canvasWidth,w.getTop()+w.canvasHeight);
                            applyParallelWindowPose(w);
                        }
                    }
                    if(update.awaitFrame){
                        if(!update.sceneResize&&!update.interactiveResize)w.fullscreenCanvasFailed=true;
                        w.sizeRenderTarget();
                    }
                    w.requestedCanvas=null;
                    onSplitResizeMaskWindowSettled(w.windowId);
                    if(w.fullscreenPreviewUpdate==update)w.clearFullscreenPreview();
                }else{
                    onSplitResizeMaskWindowSettled(w.windowId);
                }
            }
        }else{
            onSplitResizeMaskWindowSettled(w.windowId);
        }
        if(w.inputResize==update&&(!update.awaitFrame||w.requestedCanvas!=update.size))w.inputResize=null;
    }
    private final class CanvasUpdate{
        final AppWindow window;final int display,frames;int effectiveDisplay;final CanvasSize size;final int revision;
        final boolean splitResize,interactiveResize,awaitFrame,sceneResize,legacyFullscreen,deferInteraction,ignoreRestrictions;
        final long previewSettleMs;
        CanvasUpdate(AppWindow w,boolean parallelTransition,boolean fullscreenToggle,boolean sceneResize,boolean interactiveResize){
            window=w;display=w.display;effectiveDisplay=w.display;frames=w.frames;
            size=w.requestedCanvas!=null?w.requestedCanvas:CanvasSize.nativeDisplay(w.canvasWidth,w.canvasHeight,w.canvasDensity);
            revision=w.canvasRevision;splitResize=w.bufferEdge>0&&splitCommitting&&previewing(w);
            this.interactiveResize=interactiveResize;
            ignoreRestrictions=w.plannedIgnoreRestrictions;
            this.sceneResize=sceneResize;
            awaitFrame=WindowCanvasPolicy.awaitFrame(fullscreenToggle,sceneResize,interactiveResize,w.ready,w.requestedCanvas!=null,w.activeSurface!=null);
            legacyFullscreen=fullscreenToggle&&awaitFrame&&w.bufferEdge==0&&PlatformCapabilities.usesLegacyFullscreenSurfaceReattach(android.os.Build.VERSION.SDK_INT);
            // A second legacy reattach can still be drawing the interrupted system transition.
            previewSettleMs=w.fullscreenPreview!=null?LEGACY_FULLSCREEN_REVERSE_SETTLE_MS:LEGACY_FULLSCREEN_SETTLE_MS;
            deferInteraction=awaitFrame||splitResize||w.bufferEdge>0&&(parallelMode()||parallelTransition);
        }
    }
    private void deferCanvasInteraction(CanvasUpdate update){
        AppWindow w=update.window;
        if(ending||w.removed||w.display!=update.effectiveDisplay||w.canvasRevision!=update.revision||w.requestedCanvas!=update.size)return;
        if(w.bufferEdge==0&&update.interactiveResize){
            // Ordinary displays have already resized on the service; commit their View geometry
            // behind the still-opaque resize mask if a static/zero-timestamp app emits no new frame.
            w.canvasCommits.clear();
            w.layoutCanvas(update.size);
            w.requestedCanvas=null;
            if(w.inputResize==update)w.inputResize=null;
            android.util.Log.i("WorkbenchScene",(parallelMode()?"PARALLEL":"SPLIT")+"_ORDINARY_FALLBACK_COMMIT display="+update.effectiveDisplay+" revision="+update.revision);
            arrange(false);
            finishSplitPreview();
            onSplitResizeMaskWindowSettled(w.windowId);
            updateSplitDivider();syncRailActivity();
            return;
        }
        if(w.canvasCommits.deferInteraction()){
            if(w.inputResize==update)w.inputResize=null;
            String transition=update.sceneResize?"SCENE":update.interactiveResize?(parallelMode()?"PARALLEL":"SPLIT"):update.awaitFrame?"FULLSCREEN":update.splitResize?"SPLIT":"PARALLEL";
            android.util.Log.i("WorkbenchScene",transition+"_FRAME_DEFERRED display="+update.effectiveDisplay+" revision="+update.revision);
            onSplitResizeMaskWindowSettled(w.windowId);
            updateSplitDivider();syncRailActivity();
        }
    }
    private boolean resizeSurface(AppWindow w,boolean preserveDensity,boolean fullscreenCanvas){
        return resizeSurface(w,preserveDensity,fullscreenCanvas,false);
    }
    private boolean resizeSurface(AppWindow w,boolean preserveDensity,boolean fullscreenCanvas,boolean deferFallback){
        WorkspaceCard card=slots.card(w.id);
        int tile=parallelMode()&&card!=null?parallelTiles.indexOf(card.id):-1;
        // A new open may need a canvas before a hidden parallel card can be shown.
        if(parallelMode()&&tile<0&&w.getLayoutParams()!=null&&(w.qualityChosen||w.failed))return false;
        boolean needsCanvas=(!w.failed||w.display>=0)&&shouldAutoLoad(w);
        boolean fullscreenTarget=WindowCanvasPolicy.useFullscreenCanvas(fullscreenCanvas,slots.primaryCard(w.id),
                parallelMode(),w.display,w.requested,needsCanvas);
        StageLayout canvas=tile>=0?layout():canvasLayout(fullscreenTarget);
        StageLayout.Bounds cardCanvas=tile>=0?parallelLayout(false).tile(tile):canvas.canvasTarget(0,0);
        boolean standaloneCard=!parallelMode()&&card!=null&&card.apps.size()==1;
        if(needsCanvas)ensureCanvasQuality(w,cardCanvas,standaloneCard);
        StageLayout.Bounds pane=tile>=0?ParallelLayout.member(cardCanvas,memberIndex(w,card),card,dp(ParallelLayout.MEMBER_GUTTER_DP)):memberInCard(w,card,canvas,cardCanvas);
        boolean nativePixels=nativePixelCanvas(w);
        int paneWidth=Math.max(1,nativePixels?(int)Math.floor(pane.width()):Math.round(pane.width()));
        int paneHeight=Math.max(1,nativePixels?(int)Math.floor(pane.height()):Math.round(pane.height()));
        if(w.ready&&w.display>=0&&w.portraitImeVisible&&!w.portraitChoiceChanged
                &&!applyingFullscreenLayout&&!applyingImeCompatResize&&!applyingStyleLayout&&splitPreview==null&&!liveReflow&&w.getLayoutParams()!=null){
            boolean wasLandscapePane=w.portraitCanvas||w.canvasWidth>w.canvasHeight;
            if(wasLandscapePane==(paneWidth>paneHeight)){
                if(!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component))w.imeResize.defer();
                return false;
            }
        }
        w.imeResize.clear();
        int cardWidth=Math.max(1,nativePixels?(int)Math.floor(cardCanvas.width()):Math.round(cardCanvas.width()));
        int cardHeight=Math.max(1,nativePixels?(int)Math.floor(cardCanvas.height()):Math.round(cardCanvas.height()));
        int displayDensity=getResources().getDisplayMetrics().densityDpi;
        android.graphics.Rect nativeBounds=WindowCompat.maximumWindowBounds(this);
        // Reuse the same physical bounds for reminders without querying WindowManager on each probe.
        w.imeDisplayWidth=nativeBounds.width();
        w.imeDisplayHeight=nativeBounds.height();
        w.imeDisplayDensity=displayDensity;
        boolean disallowPortraitWindow=parallelMode()||(card!=null&&card.effectiveFreeform());
        ViewportPlanner.Plan plan=ViewportPlanner.plan(
                paneWidth,paneHeight,cardWidth,cardHeight,
                nativeBounds.width(),nativeBounds.height(),displayDensity,
                nativePixels,disallowPortraitWindow,
                android.os.Build.MANUFACTURER,android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT,
                w.capabilitySignals,w.displayProfile,w.portraitLayout);
        boolean localIme=w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                        android.os.Build.VERSION.SDK_INT,w.packageName);
        ImeCanvasCompat.Resolution imeCompat=currentImeCompat();
        CanvasSize size=ImeCanvasCompat.alignWidthIfNeeded(plan.canvas(),nativeBounds.width(),nativeBounds.height(),
                displayDensity,nativePixels,localIme,card!=null&&card.effectiveFreeform(),standaloneCard,imeCompat);
        boolean imeAligned=size!=plan.canvas();
        boolean imeHeightClamped=imeCompat.clampHeightToDisplay&&ImeCanvasCompat.isHeightClamped(plan.canvas(),size);
        // Never multiply the phone and keyboard scale factors, or supersample an explicit 1:1 canvas.
        CanvasSize phoneBase=null;
        boolean multiPane=(tile>=0&&parallelTiles.size()>1)||(card!=null&&card.apps.size()>1);
        if(!imeAligned&&imeCompat.source!=ImeCanvasCompat.Source.USER_DISABLED){
            CanvasSize candidate=ViewportPlanner.compactPhonePane(plan,w.displayProfile,multiPane,nativePixels&&localIme,
                    paneWidth,paneHeight,nativeBounds.width(),nativeBounds.height(),displayDensity,
                    android.util.DisplayMetrics.DENSITY_DEVICE_STABLE);
            if(candidate!=size&&canvasBudget.canFitNative(w.id,(long)candidate.width*candidate.height)){
                phoneBase=size;
                size=candidate;
            }
        }
        if(w.qualityChosen&&w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)){
            canvasBudget.updatePixels(w.id,(long)size.width*size.height);
        }
        w.plannedShape=plan.shape();
        w.appTier=plan.tier();
        w.plannedIgnoreRestrictions=plan.ignoreSizeRestrictions();
        CanvasSize prior=w.requestedCanvas;
        int previousWidth=prior==null?w.canvasWidth:prior.width,previousHeight=prior==null?w.canvasHeight:prior.height,
                previousDensity=prior==null?w.canvasDensity:prior.density;
        boolean previousPortrait=prior==null?w.portraitCanvas:prior.portraitCompatibility;
        if(w.display>=0){
            // Entering or leaving a scaled canvas must apply its matching dpi immediately.
            boolean wasScaled=prior==null?w.canvasImeAligned||w.phonePaneBase!=null
                    :w.requestedImeAligned||w.requestedPhonePaneBase!=null;
            size=ViewportPlanner.stabilizeDensity(size,previousDensity,
                    w.explicitDensityChange||applyingImeCompatResize||imeAligned||phoneBase!=null||wasScaled,
                    preserveDensity,nativeBounds.width(),nativeBounds.height(),displayDensity);
        }
        w.explicitDensityChange=false;
        boolean ignoreChanged=w.display>=0&&w.ready&&w.bufferEdge==0
                &&android.os.Build.VERSION.SDK_INT>=36&&w.openedIgnoreRestrictions!=w.plannedIgnoreRestrictions;
        boolean changed=!size.matches(previousWidth,previousHeight,previousDensity,previousPortrait)||ignoreChanged;
        if(!changed&&w.getLayoutParams()!=null){
            if(prior==null){w.phonePaneBase=phoneBase;w.canvasImeAligned=imeAligned;w.canvasImeHeightClamped=imeHeightClamped;}
            else{w.requestedPhonePaneBase=phoneBase;w.requestedImeAligned=imeAligned;w.requestedImeHeightClamped=imeHeightClamped;}
            return false;
        }
        if(w.display<0){
            if(w.requested){
                w.reflowAfterOpen=true;
                return false;
            }
            w.requestedCanvas=null;
            w.phonePaneBase=phoneBase;
            w.canvasImeAligned=imeAligned;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.canvasImeHeightClamped=imeHeightClamped;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.applyCanvasSize(size);
        }
        else if(w.ready&&(w.bufferEdge>0||deferFallback||prior!=null||tile>=0&&preserveDensity
                ||size.portraitCompatibility!=previousPortrait||ignoreChanged)){
            w.canvasRevision++;w.canvasCommits.clear();w.requestedCanvas=size;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.requestedImeHeightClamped=imeHeightClamped;
        }
        else if(preserveDensity){
            w.requestedCanvas=size;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.requestedImeHeightClamped=imeHeightClamped;
        }
        else{
            w.phonePaneBase=phoneBase;
            w.canvasImeAligned=imeAligned;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.canvasImeHeightClamped=imeHeightClamped;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.applyCanvasSize(size);
        }
        return changed;
    }
    private StageLayout.Bounds memberInCard(AppWindow w,WorkspaceCard card,StageLayout geometry,StageLayout.Bounds bounds){
        return card.effectiveFreeform()?geometry.freeMember(bounds,card.placements.get(w.windowId)):
                geometry.member(bounds,memberIndex(w,card),card.weights,card.axis);
    }
    private StageLayout.Bounds memberBounds(AppWindow w,StageLayout.Bounds cardBounds){
        WorkspaceCard card=slots.card(w.id);if(card==null)return cardBounds;
        if(previewing(w))card=splitPreview;
        if(card.effectiveFreeform())return layout().freeMember(cardBounds,card.placements.get(w.windowId));
        if(card.apps.size()>1){
            boolean fullscreenPrimary=presentation.workspaceFullscreen()&&slots.primaryCard(w.id);
            StageLayout canvas=canvasLayout(fullscreenPrimary);StageLayout.Bounds reference=canvas.canvasTarget(0,0);
            StageLayout.Bounds member=canvas.member(reference,memberIndex(w,card),card.weights,card.axis);
            boolean sideSplitFill=!slots.primaryCard(w.id)&&!iconRail();
            return (fullscreenPrimary||sideSplitFill)
                    ?StageLayout.mapMemberFill(cardBounds,reference,member)
                    :StageLayout.mapMember(cardBounds,reference,member);}
        return layout().member(cardBounds,memberIndex(w,card),card.weights,card.axis);
    }
    private boolean previewing(AppWindow w){return slots.primaryCard(w.id)&&sameSplitPreview(slots.card(w.id));}
    private boolean previewingMember(AppWindow w){
        if(!previewing(w))return false;
        if(w.requestedCanvas!=null)return true;
        WorkspaceCard card=slots.card(w.id);
        int index=memberIndex(w,card);
        if(index<0||index>=card.weights.size()||index>=splitPreview.weights.size())return false;
        return Math.abs(splitPreview.weights.get(index)-card.weights.get(index))>1e-5f;
    }
    private boolean sameSplitPreview(WorkspaceCard card){
        return splitPreview!=null&&card!=null&&!card.effectiveFreeform()&&splitPreview.id.equals(card.id)
                &&splitPreview.axis==card.axis&&splitPreview.apps.equals(card.apps);
    }
    private int memberIndex(AppWindow w,WorkspaceCard card){for(int i=0;i<card.apps.size();i++)if(card.apps.get(i).id.equals(w.windowId))return i;return 0;}
    private StageLayout.Bounds windowTarget(AppWindow w){
        return windowTarget(w,null);
    }
    private void ensureCanvasQuality(AppWindow w,StageLayout.Bounds cardCanvas,boolean standaloneCard){
        if(w.qualityChosen)return;
        int displayDensity=getResources().getDisplayMetrics().densityDpi;
        int cardWidth=Math.max(1,(int)Math.floor(cardCanvas.width())),cardHeight=Math.max(1,(int)Math.floor(cardCanvas.height()));
        CanvasSize nativeFull=CanvasSize.nativePaneWithin(cardWidth,cardHeight,displayDensity,cardWidth,cardHeight);
        CanvasSize legacyFull=CanvasSize.paneWithin(cardWidth,cardHeight,displayDensity,cardWidth,cardHeight);
        android.graphics.Rect bounds=WindowCompat.maximumWindowBounds(this);
        boolean stable=LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                android.os.Build.VERSION.SDK_INT,w.packageName);
        int edge=CanvasSize.stableBufferEdge(bounds.width(),bounds.height(),getResources().getDisplayMetrics().density,slots.size(),style);
        CanvasSize budgetNative=stable?nativeFull:ImeCanvasCompat.alignWidthIfNeeded(
                nativeFull,bounds.width(),bounds.height(),displayDensity,true,true,false,standaloneCard,currentImeCompat());
        long nativeCost=stable?(long)edge*edge:(long)budgetNative.width*budgetNative.height;
        long legacyCost=stable?(long)LiveCanvasArea.BUFFER_EDGE*LiveCanvasArea.BUFFER_EDGE:(long)legacyFull.width*legacyFull.height;
        if(WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component))
            nativeCost=legacyCost=(long)bounds.width()*bounds.height();
        w.nativePixels=canvasBudget.reserve(w.id,nativeCost,legacyCost);
        w.plannedBufferEdge=stable?(w.nativePixels?edge:LiveCanvasArea.BUFFER_EDGE):0;
        w.qualityChosen=true;
    }
    private String readDefaultInputMethod(){
        try{
            String ime=android.provider.Settings.Secure.getString(
                    getContentResolver(),android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime==null?"":ime;
        }catch(Throwable ignored){
            return "";
        }
    }
    private void registerDefaultImeObserver(){
        if(defaultImeObserver!=null)return;
        try{
            android.net.Uri uri=android.provider.Settings.Secure.getUriFor(
                    android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if(uri==null)return;
            defaultImeObserver=new android.database.ContentObserver(main){
                @Override public void onChange(boolean selfChange){
                    refreshDefaultInputMethod(true);
                }
            };
            getContentResolver().registerContentObserver(uri,false,defaultImeObserver);
        }catch(Throwable ignored){
            defaultImeObserver=null;
        }
    }
    private void unregisterDefaultImeObserver(){
        if(defaultImeObserver==null)return;
        try{getContentResolver().unregisterContentObserver(defaultImeObserver);}catch(Throwable ignored){}
        defaultImeObserver=null;
    }
    private ImeCanvasCompat.Resolution currentImeCompat(){
        return ImeCanvasCompat.resolve(activeDefaultIme,imeWidthCompatOverrides,runtimeOverflowImes);
    }
    private ImeCanvasCompat.Resolution autoImeCompat(){
        return ImeCanvasCompat.recommendation(activeDefaultIme,runtimeOverflowImes);
    }
    private void refreshDefaultInputMethod(boolean resizeIfChanged){
        String nextIme=readDefaultInputMethod();
        boolean imeChanged=!nextIme.equals(activeDefaultIme);
        if(imeChanged){
            activeImeGeneration++;
            if(imeCompatBanner!=null)imeCompatBanner.hide();
        }
        ImeCanvasCompat.Resolution previous=currentImeCompat();
        activeDefaultIme=nextIme;
        ImeCanvasCompat.Resolution next=currentImeCompat();
        if(!previous.sameGeometryPolicy(next))pendingImeCompatResize=true;
        if(!resizeIfChanged||!pendingImeCompatResize)return;
        flushPendingImeCompatResize();
    }
    private void recordRuntimeImeWidthOverflow(AppWindow w,String pkg){
        ImeCanvasCompat.Resolution current=currentImeCompat();
        if(current.source==ImeCanvasCompat.Source.USER_DISABLED
                ||current.source==ImeCanvasCompat.Source.USER_ENABLED)return;
        if(runtimeOverflowImes.add(pkg)){
            android.util.Log.i("WorkbenchScene","IME_COMPAT_OVERFLOW_DETECTED pkg="+pkg
                    +" canvas="+w.canvasWidth+"x"+w.canvasHeight
                    +" clampHeight="+ImeCanvasCompat.clampsHeightOnEnable(pkg));
        }
    }
    private void saveImeWidthCompat(
            String imePackage,
            cn.paperfly.workbench.model.ImeWidthCompatChoice choice,
            Runnable applyStyleAfterSave){
        if(imePackage==null||imePackage.isEmpty()||ending){
            if(!ending&&applyStyleAfterSave!=null)applyStyleAfterSave.run();
            return;
        }
        savingImeCompatPackages.add(imePackage);
        persistence.setImeWidthCompat(imePackage,choice,library->{
            savingImeCompatPackages.remove(imePackage);
            if(ending)return;
            ImeCanvasCompat.Resolution previous=currentImeCompat();
            imeWidthCompatOverrides=library.imeWidthCompat;
            ImeCanvasCompat.Resolution next=currentImeCompat();
            android.util.Log.i("WorkbenchScene","IME_COMPAT_PREF_SAVED pkg="+imePackage
                    +" choice="+choice+" scope="+next.scope+" source="+next.source
                    +" clampHeight="+next.clampHeightToDisplay);
            boolean policyChanged=!previous.sameGeometryPolicy(next);
            if(applyStyleAfterSave!=null){
                boolean canResizeNow=started&&!paused&&!stopped&&service!=null&&!windows.isEmpty();
                if(canResizeNow){
                    pendingImeCompatResize=false;
                    main.removeCallbacks(flushPendingImeCompat);
                }else if(policyChanged){
                    pendingImeCompatResize=true;
                }
                applyingImeCompatResize=policyChanged;
                try{
                    applyStyleAfterSave.run();
                }finally{
                    applyingImeCompatResize=false;
                }
                return;
            }
            if(policyChanged){
                pendingImeCompatResize=true;
                flushPendingImeCompatResize();
            }
        },error->{
            savingImeCompatPackages.remove(imePackage);
            saveFailed(error);
            if(!ending&&applyStyleAfterSave!=null)applyStyleAfterSave.run();
        });
    }
    private String imeDisplayLabel(String imePackage){
        if(imePackage==null||imePackage.isEmpty())return "";
        try{
            android.content.pm.PackageManager pm=getPackageManager();
            CharSequence label=pm.getApplicationLabel(pm.getApplicationInfo(imePackage,0));
            if(label!=null&&label.length()>0)return label.toString();
        }catch(Throwable ignored){}
        return imePackage;
    }
    private void flushPendingImeCompatResize(){
        if(!pendingImeCompatResize||ending)return;
        if(!started||paused||stopped||service==null||windows.isEmpty())return;
        if(trackingRail||dockDragging||movingWindow!=null||splitPreview!=null){
            main.removeCallbacks(flushPendingImeCompat);
            main.postDelayed(flushPendingImeCompat,180);
            return;
        }
        pendingImeCompatResize=false;
        main.removeCallbacks(flushPendingImeCompat);
        ImeCanvasCompat.Resolution resolution=currentImeCompat();
        android.util.Log.i("WorkbenchScene","IME_COMPAT_CHANGED scope="+resolution.scope
                +" source="+resolution.source+" ime="+activeDefaultIme);
        applyingImeCompatResize=true;
        try{
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),
                    true,presentation.workspaceFullscreen(),false);
        }finally{
            applyingImeCompatResize=false;
        }
    }
    private boolean nativePixelCanvas(AppWindow w){return w.qualityChosen&&w.nativePixels;}
    private StageLayout.Bounds presentCanvas(StageLayout.Bounds pane,AppWindow w,boolean fill){
        if(w.portraitCanvas)return StageLayout.fitPortraitCanvas(pane,w.canvasWidth,w.canvasHeight,nativePixelCanvas(w));
        if(nativePixelCanvas(w)&&StageLayout.fitsAtNativeScale(pane,w.canvasWidth,w.canvasHeight))
            return StageLayout.fitCanvasAtNativeScale(pane,w.canvasWidth,w.canvasHeight);
        return fill?pane:StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight);
    }
    private StageLayout.Bounds windowTarget(AppWindow w,ParallelLayout tiles){
        if(tiles!=null){
            int index=parallelTile(w);
            if(index>=0){
                WorkspaceCard card=slots.card(w.id);
                StageLayout.Bounds pane=ParallelLayout.member(tiles.tile(index),memberIndex(w,card),card,dp(ParallelLayout.MEMBER_GUTTER_DP));
                return WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                        ? StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight):presentCanvas(pane,w,true);
            }
        }
        StageLayout.Bounds pane=memberBounds(w,cardTarget(w));
        if(previewingMember(w))return w.portraitCanvas
                ?StageLayout.fitPortraitCanvas(pane,w.canvasWidth,w.canvasHeight,nativePixelCanvas(w)):pane;
        WorkspaceCard card=slots.card(w.id);
        boolean sideCoverCrop=!slots.primaryCard(w.id)&&!w.portraitCanvas
                &&!card.effectiveFreeform()
                &&(w.canvasStale||StageLayout.needsCoverCrop(pane.width(),pane.height(),w.canvasWidth,w.canvasHeight));
        boolean fill=sideCoverCrop
                ||slots.primaryCard(w.id)&&!card.effectiveFreeform()
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                &&!w.canvasImeHeightClamped
                &&((stylePreviewing||(styleResizeFillPending&&w.requestedCanvas!=null))&&!w.portraitCanvas
                   ||presentation.workspaceFullscreen()&&!w.fullscreenCanvasFailed
                   ||w.requestedCanvas!=null&&card.id.equals(fullscreenContentCard));
        return presentCanvas(pane,w,fill);
    }
    private boolean canvasSettling(){
        for(AppWindow w:windows)if((!parallelMode()||parallelTile(w)>=0)&&(w.fullscreenPreview!=null||w.requestedCanvas!=null&&!w.canvasCommits.interactionDeferred()))return true;
        return false;
    }

    private boolean imeSceneSettled(){
        WindowInsets insets=scene.getRootWindowInsets();
        return started&&!ending&&!paused&&!stopped&&!externalPicker&&!restoring&&!animating&&lastFrameNanos==0
                &&!resizing&&!layoutDirty&&!canvasSettling()&&!trackingRail&&!dockDragging
                &&movingWindow==null&&splitPreview==null
                &&!WindowCompat.isImeVisible(insets)
                &&(activeDialog==null||!activeDialog.isShowing())&&!dockPopover.isShowing()
                &&(railRadialMenu==null||!railRadialMenu.isShowing());
    }

    private boolean portraitSceneSettled(){
        return imeSceneSettled()&&!parallelMode();
    }

    private void scheduleImeProbe(AppWindow w,long delayMs){
        if(w==null||ending||paused||stopped)return;
        w.portraitProbedAt=0;
        main.removeCallbacks(portraitTick);
        main.postDelayed(portraitTick,delayMs);
    }

    private boolean canProbeActivity(AppWindow w){
        return w!=null&&w.ready&&w.frames>0&&w.display>0&&!w.removed&&!w.closing&&!w.touching&&!w.activityPaused;
    }

    private boolean canInspectPortrait(AppWindow w){
        return canProbeActivity(w)&&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component);
    }

    private void checkPortraitCompatibility(){
        if(ending||paused||stopped||windows.isEmpty())return;
        AppWindow focused=inputTarget();
        long probeDelay=activityProbe.nextDelayMs(SystemClock.uptimeMillis(),focused!=null&&focused.portraitImeVisible);
        main.postDelayed(portraitTick,probeDelay);
        if(!imeSceneSettled()){portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();return;}
        if(service==null||focused==null||focused.display!=imeBannerDisplay)imeCompatBanner.hide();
        if(service==null||portraitProbePending)return;
        AppWindow next=null;
        boolean allowPortrait=!parallelMode();
        List<AppWindow> updates=null;
        for(AppWindow w:windows){
            if(!canInspectPortrait(w))continue;
            boolean deferred=w.imeResize.needsProbe()&&(parallelMode()?parallelTile(w)>=0:slots.primaryCard(w.id));
            if(w.portraitChoiceChanged&&!w.portraitImeVisible){
                w.portraitChoiceChanged=false;
                if(updates==null)updates=new ArrayList<>();
                updates.add(w);
            }
            if(deferred||w==focused||allowPortrait&&(w.portraitCanvas||w.displayProfile.mode!=AppDisplayProfile.Mode.AUTO)){
                if(next==null||w.portraitProbedAt<next.portraitProbedAt)next=w;
            }
        }
        if(updates!=null){
            portraitHint.hide();
            secureWindowBanner.hide();
            imeCompatBanner.hide();
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                    presentation.workspaceFullscreen(),false,updates,false);
            if(resizing)return;
        }
        updateSecureWindowBanner();
        if(allowPortrait)updatePortraitHint(primary());
        else portraitHint.hide();
        if(next==null&&canProbeActivity(focused))next=focused;
        if(next!=null)probePortraitLayout(next);
    }

    private void handleCrossAppHandoff(Bundle report){
        String targetWindowId=report.getString("handoffWindowId");
        AppWindow target=null;
        if(targetWindowId!=null){
            for(AppWindow candidate:windows)if(targetWindowId.equals(candidate.windowId)){target=candidate;break;}
        }
        if(target==null||target.removed||target.closing||!target.ready)return;
        if(report.getBoolean("handoffResumed")){
            long frameAfter=report.getLong("handoffFrameAfterNanos",System.nanoTime());
            railActivity.resumed(target.display);
            target.activityPaused=false;target.pauseEscapeGuard.onResumedOrReset();
            target.awaitRailFrame(frameAfter);
            railActivityFailed=false;
            applyFrame();
        }
        lastTouchUpAt=0;
        android.util.Log.i("WorkbenchScene","CROSS_APP_SELECT window="+target.windowId+" display="+target.display);
        select(target);
    }

    private boolean hasOtherLiveDisplay(AppWindow focused){
        for(AppWindow other:windows){
            if(other!=focused&&!other.removed&&!other.closing
                    &&(other.display>0||other.requested||other.load!=null))return true;
        }
        return false;
    }
    private void probePortraitLayout(AppWindow w){
        IWorkbenchService remote=service;
        int display=w.display,revision=w.canvasRevision,width=w.canvasWidth,height=w.canvasHeight;
        int inputGeneration=w.portraitInputGeneration;
        String polledImePackage=ImeCanvasCompat.packageOf(activeDefaultIme);
        int polledImeGeneration=activeImeGeneration;
        w.portraitProbedAt=SystemClock.uptimeMillis();
        portraitProbePending=true;
        worker.execute(()->{
            Bundle response;
            try{response=remote.liveActivityLayout(display,session);}
            catch(Exception error){response=Bundle.EMPTY;}
            Bundle report=response;
            main.post(()->{
                portraitProbePending=false;
                if(ending||paused||stopped||service!=remote)return;
                if(report!=null&&report.getBoolean("handoff")){
                    handleCrossAppHandoff(report);
                    return;
                }
                if(!w.removed&&!w.closing&&w.display==display&&report!=null
                        &&report.containsKey("requestedOrientation")){
                    w.requestedOrientation=report.getInt("requestedOrientation",
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    syncAppRequestedOrientation();
                }
                if(!w.removed&&!w.closing&&w.display==display&&report!=null
                        &&report.containsKey("secureWindowKind")){
                    int secureKind=report.getInt("secureWindowKind",SecureWindowPolicy.KIND_NONE);
                    String secureComponent=report.getString("component");
                    int previousKind=w.secureWindow.kind();
                    w.secureWindow.observe(secureKind,secureComponent);
                    if(previousKind!=w.secureWindow.kind()){
                        android.util.Log.i("WorkbenchScene","SECURE_WINDOW window="+w.windowId
                                +" display="+display+" kind="+secureKind+" cmp="+secureComponent);
                    }
                    updateSecureWindowBanner();
                }
                if(windows.size()>1&&w==inputTarget()&&lastTouchUpAt>0){
                    long sinceTouch=SystemClock.uptimeMillis()-lastTouchUpAt;
                    // A lazy placeholder cannot own a displaced task. Still recheck a missing or
                    // stale report, IME transitions and protected content on a single real display.
                    if(sinceTouch>=150&&sinceTouch<700&&(hasOtherLiveDisplay(w)||report==null
                            ||!report.getBoolean("success")||w.portraitInputGeneration!=inputGeneration
                            ||w.imeResize.needsProbe()||w.portraitImeVisible||report.getBoolean("imeVisible")
                            ||!report.containsKey("imeVisible")||!report.containsKey("secureWindowKind")
                            ||SecureWindowPolicy.isProtected(w.secureWindow.kind()))){
                        lastTouchUpAt=0;
                        main.removeCallbacks(portraitTick);
                        main.postDelayed(portraitTick,350);
                    }
                }
                if(!imeSceneSettled()||!canInspectPortrait(w)
                        ||w.display!=display||revision!=w.canvasRevision||width!=w.canvasWidth||height!=w.canvasHeight
                        ||inputGeneration!=w.portraitInputGeneration||polledImeGeneration!=activeImeGeneration)return;
                String component=report==null?null:report.getString("component");
                w.portraitSourceValid=component!=null&&report.getBoolean("success")
                        &&report.getInt("canvasWidth")==width&&report.getInt("canvasHeight")==height
                        &&report.getInt("densityDpi")==w.canvasDensity;
                boolean previousIme=w.portraitImeVisible;
                w.portraitImeKnown=report!=null&&report.containsKey("imeVisible");
                if(w.portraitImeKnown||!w.imeResize.needsProbe())
                    w.portraitImeVisible=report!=null&&report.getBoolean("imeVisible");
                boolean imeWidthOverflow=report!=null&&report.getBoolean("imeWidthOverflow");
                if(previousIme!=w.portraitImeVisible)w.syncOutline();
                // Only a fresh report can show the banner, never cached visibility after a switch.
                if(ImeCanvasCompat.isCurrentImeProbe(
                        polledImePackage,polledImeGeneration,activeDefaultIme,activeImeGeneration)){
                    if(w.portraitImeVisible&&imeWidthOverflow&&w.bufferEdge==0){
                        recordRuntimeImeWidthOverflow(w,polledImePackage);
                    }
                    if(w==inputTarget())updateImeCompatBanner(w,polledImePackage);
                }
                if(!parallelMode()&&w.portraitSourceValid&&!w.portraitImeVisible){
                    PortraitCompatibility.ActivityLayout layout=new PortraitCompatibility.ActivityLayout(component,
                            report.getBoolean("fixedPortrait"),report.getBoolean("letterboxed"),
                            report.getInt("left"),report.getInt("top"),report.getInt("right"),report.getInt("bottom"));
                    if(w.portraitLayout.observe(layout,width,height))
                        w.portraitChoiceChanged=true;
                }
                // The probe already checked display, generation and gestures. Do not wait another idle interval.
                if(w.imeResize.ready(w.portraitImeKnown,w.portraitImeVisible)
                        &&(parallelMode()?parallelTile(w)>=0:slots.primaryCard(w.id))){
                    w.portraitChoiceChanged=false;
                    resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                            presentation.workspaceFullscreen(),false,java.util.Collections.singletonList(w),true);
                }
                if(!parallelMode()&&w==primary())updatePortraitHint(w);
            });
        });
    }

    private void syncAppRequestedOrientation(){
        if(rotationController==null)return;
        AppWindow mainWindow=parallelMode()?null:primary();
        WorkspaceCard card=mainWindow==null?null:slots.card(mainWindow.id);
        boolean singlePrimary=mainWindow!=null&&card!=null&&card.apps.size()==1;
        rotationController.setAppRequestedOrientation(
                singlePrimary?mainWindow.id:-1,
                singlePrimary?mainWindow.requestedOrientation:android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    private boolean canShowSecureBanner(AppWindow w){
        return w!=null&&w.ready&&w.display>0&&!w.removed&&!w.closing&&!w.activityPaused
                &&!stageSurfaceBlocksInput(w)&&w.secureWindow.shouldShow();
    }

    private int bannerTopInset(StageLayout.Bounds pane){
        int topInset=dp(12);
        if(topRailHandle!=null&&topRailHandle.getVisibility()==View.VISIBLE
                &&topRailHandle.getLayoutParams() instanceof FrameLayout.LayoutParams handleLp){
            int handleWidth=topRailHandle.getWidth()>0?topRailHandle.getWidth():handleLp.width;
            int handleHeight=topRailHandle.getHeight()>0?topRailHandle.getHeight():handleLp.height;
            float handleLeft=topRailHandle.getX();
            float handleRight=handleLeft+handleWidth;
            float handleBottom=topRailHandle.getY()+handleHeight;
            if(handleRight>pane.left&&handleLeft<pane.right&&handleBottom>pane.top){
                topInset=Math.max(topInset,(int)Math.ceil(handleBottom-pane.top)+dp(6));
            }
        }
        return topInset;
    }

    private void updateSecureWindowBanner(){
        if(secureWindowBanner==null)return;
        if(!imeSceneSettled()){secureWindowBanner.hide();return;}
        AppWindow candidate=null;
        AppWindow focused=inputTarget();
        if(canShowSecureBanner(focused)){
            candidate=focused;
        }else if(parallelMode()){
            for(AppWindow w:windows){
                if(parallelTile(w)>=0&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }else{
            for(AppWindow w:windows){
                if(slots.primaryCard(w.id)&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }
        if(candidate==null){secureWindowBanner.hide();return;}
        StageLayout.Bounds pane=windowTarget(candidate,parallelMode()?parallelLayout(true):null);
        int topInset=bannerTopInset(pane);
        AppWindow target=candidate;
        portraitHint.hide();
        if(imeCompatBanner!=null)imeCompatBanner.hide();
        secureWindowBanner.show(pane,topInset,target.secureWindow.kind(),
                ()->openOnPhysicalDisplay(target),
                ()->{target.secureWindow.dismiss();secureWindowBanner.hide();});
    }

    private void updateImeCompatBanner(AppWindow w,String pkg){
        if(imeCompatBanner==null)return;
        if(!imeSceneSettled()||(secureWindowBanner!=null&&secureWindowBanner.getVisibility()==View.VISIBLE)){
            imeCompatBanner.hide();return;
        }
        if(w==null||!canInspectPortrait(w)||!w.portraitImeKnown||!w.portraitImeVisible||w.requestedCanvas!=null){
            imeCompatBanner.hide();return;
        }
        WorkspaceCard card=slots.card(w.id);
        boolean freeform=card!=null&&card.effectiveFreeform();
        boolean standalone=!parallelMode()&&card!=null&&card.apps.size()==1;
        boolean localIme=w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                        android.os.Build.VERSION.SDK_INT,w.packageName);
        CanvasSize current=CanvasSize.nativeDisplay(w.canvasWidth,w.canvasHeight,w.canvasDensity);
        if(w.portraitCanvas)current=current.asPortraitCompatibility();
        ImeCanvasCompat.PromptReason reason=ImeCanvasCompat.promptReason(
                activeDefaultIme,imeWidthCompatOverrides,runtimeOverflowImes,
                w.phonePaneBase!=null?w.phonePaneBase:current,w.imeDisplayWidth,w.imeDisplayHeight,w.imeDisplayDensity,
                nativePixelCanvas(w),localIme,freeform,standalone,true);
        if(reason==ImeCanvasCompat.PromptReason.NONE){
            imeCompatBanner.hide();return;
        }
        if(pkg.isEmpty()||savingImeCompatPackages.contains(pkg)){imeCompatBanner.hide();return;}
        StageLayout.Bounds pane=windowTarget(w,parallelMode()?parallelLayout(true):null);
        int topInset=bannerTopInset(pane);
        boolean clampHeight=ImeCanvasCompat.clampsHeightOnEnable(pkg);
        portraitHint.hide();
        imeBannerDisplay=w.display;
        imeCompatBanner.show(pane,topInset,reason,clampHeight,
                ()->{
                    imeCompatBanner.hide();
                    saveImeWidthCompat(pkg,cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH,null);
                },
                ()->{
                    imeCompatBanner.hide();
                    saveImeWidthCompat(pkg,cn.paperfly.workbench.model.ImeWidthCompatChoice.NATIVE_1_1,null);
                });
    }

    private void updatePortraitHint(AppWindow w){
        if(imeCompatBanner.getVisibility()==View.VISIBLE||secureWindowBanner!=null&&secureWindowBanner.getVisibility()==View.VISIBLE){
            portraitHint.hide();return;
        }
        WorkspaceCard card=w==null?null:slots.card(w.id);
        if(!canInspectPortrait(w)||card==null||card.effectiveFreeform()
                ||!w.portraitImeKnown||w.portraitImeVisible||w.portraitChoiceChanged
                ||savingPortraitChoices.contains(w.packageName)){
            portraitHint.hide();return;
        }
        AppDisplayProfile savedProfile=displayProfiles.getOrDefault(w.packageName,AppDisplayProfile.DEFAULT);
        if(w.portraitCanvas){
            StageLayout.Bounds outer=memberBounds(w,target(0)),content=windowTarget(w);
            if(!presentation.workspaceFullscreen()&&!w.portraitFullscreenHintDismissed
                    &&PortraitCompatibility.needsMoreHeight(w.canvasWidth,getResources().getDisplayMetrics().densityDpi)){
                portraitHint.show(outer,content,PortraitLayoutHint.Mode.SUGGEST_FULLSCREEN,
                        ()->{if(primary()==w&&portraitSceneSettled())setFullscreen(true);},
                        ()->{w.portraitFullscreenHintDismissed=true;portraitHint.hide();});
                return;
            }
            if(!w.expandHintDismissed&&ViewportPlanner.shouldPromptExpandToFill(
                    w.appTier,w.plannedShape,!savedProfile.isDefault(),outer,content)){
                AppDisplayProfile.Mode keepMode=w.plannedShape==ViewportPlanner.Shape.MODERATE_3_4
                        ?AppDisplayProfile.Mode.MODERATE:AppDisplayProfile.Mode.PORTRAIT;
                portraitHint.show(outer,content,PortraitLayoutHint.Mode.SUGGEST_FILL,
                        ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.FILL),
                        ()->{w.expandHintDismissed=true;chooseDisplayModeFromHint(w,keepMode);});
                return;
            }
        }else if(w.portraitSourceValid&&savedProfile.mode==AppDisplayProfile.Mode.AUTO
                &&w.portraitLayout.isNarrowLetterbox(w.canvasWidth,w.canvasHeight,w.canvasDensity)
                &&w.portraitLayout.canAdapt(w.canvasWidth,w.canvasHeight,w.canvasDensity)){
            StageLayout.Bounds pane=windowTarget(w);
            portraitHint.show(pane,w.portraitLayout.content(pane,w.canvasWidth,w.canvasHeight),
                    PortraitLayoutHint.Mode.SUGGEST_PORTRAIT,
                    ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.PORTRAIT),
                    ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.FILL));
            return;
        }
        portraitHint.hide();
    }

    private void chooseDisplayModeFromHint(AppWindow w,AppDisplayProfile.Mode mode){
        if(primary()==w&&portraitSceneSettled()&&canInspectPortrait(w)){
            AppDisplayProfile currentProfile=displayProfiles.getOrDefault(w.packageName,AppDisplayProfile.DEFAULT);
            saveDisplayProfile(w.packageName,currentProfile.withMode(mode));
        }
    }

    private void saveDisplayProfile(String packageName,AppDisplayProfile profile){
        if(!savingPortraitChoices.add(packageName))return;
        portraitHint.hide();
        persistence.setDisplayProfile(packageName,profile,library->{
            savingPortraitChoices.remove(packageName);
            if(ending)return;
            portraitChoices=library.portraitChoices;
            displayProfiles=library.displayProfiles;
            AppDisplayProfile committed=displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
            for(AppWindow candidate:windows){
                if(!candidate.removed&&candidate.packageName.equals(packageName)){
                    candidate.displayProfile=committed;
                    candidate.portraitChoice=committed.toPortraitChoice();
                    candidate.portraitChoiceChanged=true;
                    candidate.explicitDensityChange=true;
                    candidate.portraitFullscreenHintDismissed=false;
                    candidate.expandHintDismissed=false;
                    candidate.portraitProbedAt=0;
                }
            }
            if(!paused&&!stopped){main.removeCallbacks(portraitTick);main.post(portraitTick);}
        },message->{
            savingPortraitChoices.remove(packageName);
            if(!ending)Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        });
    }
    private void finishSplitPreview(){
        if(!splitCommitting||resizing||splitDivider.dragging())return;
        for(AppWindow w:windows)if(w.requestedCanvas!=null&&previewing(w))return;
        splitCommitting=false;if(splitPreview!=null){splitPreview=null;arrange(true);}
    }
    private void syncSplitResizeOverlayBounds(){
        if(splitResizeOverlay==null)return;
        if(!splitResizeMask.isActive()){
            if(splitResizeOverlay.isVisiblyActive())splitResizeOverlay.clearImmediate();
            return;
        }
        splitResizeOverlay.beginBatch();
        for(AppWindow w:windows){
            if(w.removed||w.closing||w.parallelHidden||!splitResizeMask.isMasked(w.windowId))continue;
            float width=(float)w.width.value,height=(float)w.height.value;
            if(width<=0f||height<=0f)continue;
            float x=(float)(w.x.value+w.sweep.value),y=(float)(w.y.value+w.sweepY.value);
            splitResizeOverlay.putPane(w.windowId,x,y,x+width,y+height,
                    w.effectiveCornerRadiusPx(),w.badge.icon.getDrawable(),w.name);
        }
        splitResizeOverlay.finishBatch();
    }
    private void beginSplitResizeMaskDrag(List<String> windowIds){
        if(splitResizeOverlay==null||windowIds==null||windowIds.isEmpty())return;
        main.removeCallbacks(splitResizeRevealTick);
        splitResizeMask.beginDrag(windowIds,SystemClock.uptimeMillis());
        syncSplitResizeOverlayBounds();
        splitResizeOverlay.showOpaque();
    }
    private void beginSplitResizeMaskCommit(List<CanvasUpdate> updates,boolean hasOrdinaryDisplay,boolean densityChanged){
        if(splitResizeOverlay==null)return;
        main.removeCallbacks(splitResizeRevealTick);
        List<String> ids=new ArrayList<>(updates.size());
        for(CanvasUpdate update:updates)ids.add(update.window.windowId);
        splitResizeMask.beginCommit(ids,hasOrdinaryDisplay,densityChanged,SystemClock.uptimeMillis());
        syncSplitResizeOverlayBounds();
        splitResizeOverlay.showOpaque();
        scheduleSplitResizeMaskReveal();
    }
    private void onSplitResizeMaskRpcFinished(){
        if(!splitResizeMask.isCommitting())return;
        splitResizeMask.onResizeRpcFinished(SystemClock.uptimeMillis());
        scheduleSplitResizeMaskReveal();
    }
    private void onSplitResizeMaskWindowSettled(String windowId){
        if(!splitResizeMask.isCommitting())return;
        if(splitResizeMask.onWindowCanvasSettled(windowId,SystemClock.uptimeMillis())){
            scheduleSplitResizeMaskReveal();
        }
    }
    private void scheduleSplitResizeMaskReveal(){
        main.removeCallbacks(splitResizeRevealTick);
        if(!splitResizeMask.isCommitting())return;
        long delay=splitResizeMask.nextRevealDelayMs(SystemClock.uptimeMillis());
        if(delay<0L)return;
        if(delay==0L)advanceSplitResizeMaskReveal();
        else main.postDelayed(splitResizeRevealTick,delay);
    }
    private void advanceSplitResizeMaskReveal(){
        main.removeCallbacks(splitResizeRevealTick);
        if(ending||paused||stopped){clearSplitResizeMaskImmediate();return;}
        if(!splitResizeMask.isCommitting())return;
        long now=SystemClock.uptimeMillis();
        long delay=splitResizeMask.nextRevealDelayMs(now);
        if(delay>0L){
            main.postDelayed(splitResizeRevealTick,delay);
            return;
        }
        if(!splitResizeMask.hasHardTimedOut(now)&&(animating||anyMaskedMirrorPendingAttachment())){
            main.postDelayed(splitResizeRevealTick,64L);
            return;
        }
        int generation=splitResizeMask.generation();
        if(splitResizeMask.beginReveal(generation)){
            startSplitResizeMaskFadeOut(generation);
        }
    }
    private void finishUncommittedResize(){
        // Taps must not reveal a preceding resize while it is still waiting for frames.
        if(!splitResizeMask.isDragging())return;
        splitResizeMask.beginCommit(java.util.Collections.emptyList(),false,false,SystemClock.uptimeMillis());
        scheduleSplitResizeMaskReveal();
    }
    private void startSplitResizeMaskFadeOut(int generation){
        if(splitResizeOverlay==null){splitResizeMask.finishReveal(generation);return;}
        splitResizeOverlay.fadeOut(()->{
            if(splitResizeMask.finishReveal(generation)){
                splitResizeOverlay.clearImmediate();
            }
        });
    }
    private void clearSplitResizeMaskImmediate(){
        main.removeCallbacks(splitResizeRevealTick);
        splitResizeMask.reset();
        if(splitResizeOverlay!=null)splitResizeOverlay.clearImmediate();
    }
    private StageLayout.Bounds currentCardBounds(WorkspaceCard card){
        float left=Float.POSITIVE_INFINITY,top=Float.POSITIVE_INFINITY,right=Float.NEGATIVE_INFINITY,bottom=Float.NEGATIVE_INFINITY;
        for(AppWindow member:windows){
            if(slots.card(member.id)!=card)continue;
            float x=(float)(member.x.value+member.sweep.value),y=(float)(member.y.value+member.sweepY.value);
            left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+(float)member.width.value);bottom=Math.max(bottom,y+(float)member.height.value);
        }
        return new StageLayout.Bounds(left,top,right,bottom);
    }
    private List<AppWindow> cardMembers(AppWindow w){
        List<AppWindow> result=new ArrayList<>();WorkspaceCard card=slots.card(w.id);for(AppWindow member:windows)if(slots.card(member.id)==card)result.add(member);return result;
    }
    private String cardName(AppWindow w){
        WorkspaceCard card=slots.card(w.id);if(card==null)return w.name;
        if(namingDefinition!=draft.snapshot()||namingCount!=windows.size()){
            namingDefinition=draft.snapshot();namingCount=windows.size();cardNames.clear();
            for(WorkspaceCard item:namingDefinition.cards){List<String> names=new ArrayList<>();
                for(cn.paperfly.workbench.model.AppTarget app:item.apps)for(AppWindow member:windows)if(member.windowId.equals(app.id))names.add(member.name);
                cardNames.put(item.id,android.text.TextUtils.join(" + ",names));}
        }
        return cardNames.getOrDefault(card.id,w.name);
    }
    private void saveState(){
        if(draft!=null&&started){
            List<String> components=new ArrayList<>(windows.size());
            for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)components.add(w.windowId);
            draft.orderVisible(components);
            queueWorkspaceSave();
        }
        if(sceneDiagnostics!=null)sceneDiagnostics.request();
    }
    private void writeSceneDiagnostics(){
        // Resolve membership at capture time. Windows can disappear while an animation settles.
        int[] windowSlots=new int[windows.size()];
        for(int j=0;j<windowSlots.length;j++)windowSlots[j]=slots.slotOf(windows.get(j).id);
        float[] corners=new float[8];
        org.json.JSONArray components=new org.json.JSONArray(),stats=new org.json.JSONArray();
        AppWindow inputFocus=inputTarget();
        for(int i=0;i<slots.size();i++)for(int j=0;j<windowSlots.length;j++)if(windowSlots[j]==i){
            AppWindow w=windows.get(j);
            components.put(w.windowId);
            try{stats.put(new org.json.JSONObject().put("name",w.name).put("slot",i).put("display",w.display).put("frames",w.frames)
                    .put("component",w.component).put("windowId",w.windowId).put("logicalWidth",w.canvasWidth).put("logicalHeight",w.canvasHeight).put("bufferEdge",w.bufferEdge).put("cardId",slots.card(w.id).id).put("focused",slots.primary()==w.id).put("x",w.x.value).put("y",w.y.value).put("width",w.width.value)
                    .put("parallelTile",parallelMode()?parallelTile(w):-1).put("inputFocused",w==inputFocus)
                    .put("mirrored",w.mirror!=null&&w.mirror.isActive())
                    .put("corners",projectedCorners(w,w.canvasWidth,w.canvasHeight,corners)));}catch(Exception ignored){}
        }
        org.json.JSONObject card=new org.json.JSONObject();try{StageLayout.Bounds b=target(Math.max(1,slots.size()));card.put("x",b.left).put("y",b.top).put("width",addCard.getLayoutParams().width).put("height",addCard.getLayoutParams().height).put("visible",addCard.getVisibility()==View.VISIBLE)
                    .put("corners",projectedCorners(addCard,addCard.getLayoutParams().width,addCard.getLayoutParams().height,corners));}catch(Exception ignored){}
        ParallelLayout.Preset activeParallelPreset=parallelMode()&&scene!=null&&scene.getWidth()>0?resolvedParallelPreset(parallelTileCount()):null;
        getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("visible_components",components.toString())
                .putString("live_scene",stats.toString()).putBoolean("canvas_resizing",resizing).putInt("animation_frames",animationFrames)
                .putBoolean("live_fullscreen",presentation.workspaceFullscreen()).putBoolean("live_parallel",parallelMode())
                .putBoolean("live_parallel_controls_collapsed",parallelMode()&&!presentation.parallelControlsVisible())
                .putBoolean("live_parallel_edge_hidden",parallelMode()&&presentation.parallelEdgeHidden())
                .putInt("parallel_pair_axis",presentation.parallelPairAxis())
                .putFloat("parallel_columns",presentation.parallelFraction(activeParallelPreset,Axis.COLUMNS))
                .putFloat("parallel_rows",presentation.parallelFraction(activeParallelPreset,Axis.ROWS))
                .putFloat("parallel_trailing_rows",presentation.parallelFraction(activeParallelPreset,Axis.TRAILING_ROWS))
                .putInt("scene_width",scene.getWidth()).putInt("scene_height",scene.getHeight())
                .putString("rail_add",card.toString()).apply();
    }
    private void queueWorkspaceSave(){
        if(draft==null||!started)return;
        if(pendingJointParallelCommit){saveCurrentAndParallelLayouts();return;}
        WorkspaceDefinition snapshot=draft.snapshot();
        if(snapshot!=lastQueuedDraft){lastQueuedDraft=snapshot;persistence.saveCurrent(snapshot,this::saveFailed);}
    }
    private org.json.JSONArray projectedCorners(View view,int width,int height,float[] points)throws org.json.JSONException{
        points[0]=points[1]=points[3]=points[6]=0;
        points[2]=points[4]=width;
        points[5]=points[7]=height;
        view.getMatrix().mapPoints(points);
        int left=view.getLeft(),top=view.getTop();
        org.json.JSONArray result=new org.json.JSONArray();for(int i=0;i<points.length;i++)result.put(points[i]+(i%2==0?left:top));return result;
    }
    private void showWorkbenchDialog(android.app.Dialog dialog){
        if(splitDivider!=null)splitDivider.cancel();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        dismissDockInteraction();
        if(dialog instanceof WorkbenchDialog)((WorkbenchDialog)dialog).preferHostSurface();
        activeDialog=dialog;syncParallelEdgeGesture();
        dialog.setOnDismissListener(d->{
            if(activeDialog==dialog)activeDialog=null;
            if(stageMenuDialog==dialog){
                stageMenuDialog=null;
                setParallelControlsVisible(false);
                if(dialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)dialog);
                cancelStylePreview();
            }
            if(memoryDialog==dialog){memoryDialog=null;memoryRows=null;powerRows=null;}
            if(!memoryPolicy().active())main.removeCallbacks(memoryTick);
            if(!powerMonitoringActive())main.removeCallbacks(powerTick);
            recoverAfterDialog();
        });dialog.show();backGesture.watchDialog(dialog);focusPicker();updateDockHold();
    }
    private void manageWorkspaces(){if(draft==null)return;saveState();new WorkspaceManager(this,draft.snapshot(),this::showWorkbenchDialog,this::applyDefinition).display();}
    private void editStyle(){
        if(draft==null)return;
        String imePackage=ImeCanvasCompat.packageOf(activeDefaultIme);
        WorkspaceStylePanel.ImeCompatUi imeCompat=imePackage.isEmpty()?null:new WorkspaceStylePanel.ImeCompatUi(
                imePackage,
                imeDisplayLabel(imePackage),
                imeWidthCompatOverrides.getOrDefault(imePackage,cn.paperfly.workbench.model.ImeWidthCompatChoice.AUTO),
                autoImeCompat(),
                (choice,applyStyleAfterSave)->saveImeWidthCompat(imePackage,choice,applyStyleAfterSave));
        WorkspaceStylePanel.show(this,style,parallelMode(),imeCompat,this::showWorkbenchDialog,this::applyAppearance,this::chooseBackground);
    }
    private void applyAppearance(WorkspaceStyle value,boolean parallel){
        boolean modeChanged=presentation.setParallelMode(parallel);
        if(modeChanged){
            saveMenuPreferences();
            parallelLayoutChanged=true;
            if(splitDivider!=null)splitDivider.cancel();
            splitCommitting=false;splitPreview=null;pendingSelection=-1;
            clearSplitResizeMaskImmediate();
            onParallelModeChanged();
            liveReflow=true;
        }
        if(value!=style)applyStyle(value);
        else if(modeChanged){layoutDirty=true;relayout(true);}
    }
    private void setRailHidden(boolean hidden){
        if(ending||style.railHidden==hidden)return;
        applyStyle(style.withRailHidden(hidden));
    }
    private boolean isPortraitSceneNow(){
        if(scene!=null&&scene.getWidth()>0&&scene.getHeight()>0){
            return scene.getHeight()>scene.getWidth();
        }
        android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
        return bounds.height()>bounds.width();
    }
    private void previewStyle(WorkspaceStyle value){
        if(ending||draft==null||value==null)return;
        styleResizeFillPending=false;
        if(!stylePreviewing){
            styleBeforePreview=style;
            stylePreviewing=true;
            deactivateAllDisplayMirrors();
        }
        style=value;
        arrange(false);
        updateSplitDivider();
        updateStageControls();
    }
    private void commitStylePreview(WorkspaceStyle value){
        if(ending||draft==null||value==null)return;
        WorkspaceStyle previous=stylePreviewing&&styleBeforePreview!=null?styleBeforePreview:style;
        stylePreviewing=false;
        styleBeforePreview=null;
        style=previous;
        styleResizeFillPending=true;
        applyStyle(value);
        if(!canvasSettling())styleResizeFillPending=false;
    }
    private void cancelStylePreview(){
        styleResizeFillPending=false;
        if(!stylePreviewing)return;
        WorkspaceStyle restore=styleBeforePreview;
        stylePreviewing=false;
        styleBeforePreview=null;
        if(ending||draft==null||restore==null)return;
        style=restore;
        arrange(false);
        updateSplitDivider();
        updateStageControls();
        syncDisplayMirrors();
    }
    private void applyStyle(WorkspaceStyle value){
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        stylePreviewing=false;
        styleBeforePreview=null;
        boolean railVisibilityChanged=style.railHidden!=value.railHidden;
        boolean newlyHidden=!style.railHidden&&value.railHidden;
        if(railVisibilityChanged)cancelPresentationTouches();
        style=value;draft.style(value);background.apply(this,backdropHost,style);layoutDirty=true;
        applyingStyleLayout=true;
        try{relayout(true);}finally{applyingStyleLayout=false;}
        saveState();
        if(newlyHidden&&!parallelMode())notice("已隐藏侧栏，轻点顶部「···」打开菜单");
    }
    private void chooseBackground(){
        externalPicker=true;imagePicking=true;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(intent,501);}catch(Exception e){externalPicker=false;imagePicking=false;Toast.makeText(this,"无法打开图片选择器",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=501)return;externalPicker=false;imagePicking=false;
        if(result==RESULT_OK&&data!=null&&data.getData()!=null){
            try{getContentResolver().takePersistableUriPermission(data.getData(),Intent.FLAG_GRANT_READ_URI_PERMISSION);
                applyStyle(style.withBackground(style.backgroundStart,style.backgroundMiddle,style.backgroundEnd,data.getData().toString(),false));}
            catch(Exception e){Toast.makeText(this,"未能保存图片访问权限，请重新选择",Toast.LENGTH_LONG).show();}
        }
        focusCurrent();
    }
    private void applyDefinition(WorkspaceDefinition definition){
        if(ending||switchingDefinition)return;
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        switchingDefinition=true;
        clearSplitResizeMaskImmediate();
        syncKeepScreenOn();
        for(AppWindow w:windows)w.cancelTouch();
        syncTouchLayer();
        railActivity.invalidate();railActivity.clearCardOverrides();railActivityFailed=false;stopAnimation();loads.clear(android.os.SystemClock.uptimeMillis());main.removeCallbacks(loadTick);pendingSelection=-1;trackingRail=false;railMenuHolding=false;railOffset=0;
        dismissDockInteraction();
        parallelSelection=null;
        keyboard.release(service,session);
        parallelFocus=null;
        if(activeDialog!=null)activeDialog.dismiss();
        IWorkbenchService remote=service;
        worker.execute(()->{
            boolean closeSucceeded=remote==null;
            if(remote!=null){
                try{closeSucceeded=PlatformCapabilities.isLegacyCloseComplete(remote.closeLiveStage(session),false);}
                catch(android.os.RemoteException disconnected){closeSucceeded=true;}
                catch(Exception ignored){}
            }
            boolean completed=closeSucceeded;
            LiveStageCleanup.SessionOwnership ownership=completed?null:verifySessionOwnership(remote);
            main.post(()->{
                if(ending||isDestroyed()){switchingDefinition=false;return;}
                if(!completed){
                    switchingDefinition=false;
                    LiveStageCleanup.SessionOwnership effective=remote!=service
                            ?LiveStageCleanup.SessionOwnership.sessionEnded()
                            :ownership;
                    recoverAfterFailedClose(effective);
                    if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
                    if(!paused&&!stopped)Toast.makeText(this,"无法安全交还当前工作台，请重试",Toast.LENGTH_LONG).show();
                    return;
                }
                stageReclaimPending=false;stageReclaimRunning=false;stageSurfaceResumePending=false;stageSurfacesParked=false;
                pendingAppLockWindowId=null;
                stageSurfaceFailures.clear();stageSurfaceGeneration++;
                presentation.clearPrimaryCanvasRequest();
                parallelTiles.clear();
                for(AppWindow w:windows){railActivity.forget(w.display);w.activityPaused=false;w.clearRailFrame();w.cancelTouch();w.removed=true;scene.removeView(w);scene.removeView(w.badge);scene.removeView(w.chrome);}windows.clear();canvasBudget.clear();
                draft=new WorkspaceDraft(definition);slots.bind(draft);pendingJointParallelCommit=false;lastQueuedDraft=definition;persistence.saveCurrent(definition,this::saveFailed);style=definition.style;background.apply(this,backdropHost,style);
                initial=draft.targets();started=false;layoutDirty=true;relayout();connect();
                switchingDefinition=false;
                if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
            });
        });
    }
    private void editGroup(){
        AppWindow current=primary();if(current==null){pickApp();return;}
        WorkspaceCard card=slots.card(current.id);List<SplitCardPanel.Item> choices=new ArrayList<>();
        for(AppWindow w:windows)if(!slots.primaryCard(w.id)&&slots.representative(w.id)==w.id)choices.add(new SplitCardPanel.Item(w.id,cardName(w)));
        showWorkbenchDialog(SplitCardPanel.create(this,card,cardName(current),choices,
                ()->{slots.splitPrimary();groupChanged();},id->{AppWindow w=byId(id);if(w!=null)resumeRailCard(w,()->{slots.mergeIntoPrimary(id);groupChanged();},null);},
                (ratio,axis)->{
                    if(!card.effectiveFreeform()&&card.axis==axis&&!card.weights.equals(ratio)){
                        applySplitRatio(ratio,axis);
                    }else{
                        slots.splitOptions(ratio,axis);groupChanged();
                    }
                }));
    }
    private void applySplitRatio(List<Float> weights,int axis){
        slots.splitOptions(weights,axis);
        splitCommitting=true;splitPreview=slots.card(slots.primary());
        groupChanged();
        finishUncommittedResize();
    }
    private void groupChanged(){
        AppWindow w=primary();WorkspaceCard card=w==null?null:slots.card(w.id);
        if(splitCommitting&&(!sameSplitPreview(card)||!splitPreview.weights.equals(card.weights))){
            splitCommitting=false;splitPreview=null;
        }
        railActivity.invalidate();railActivityFailed=false;layoutDirty=true;relayout(true);arrange(true);ensurePrimaryCardLoading();focusCurrent();changed();finishSplitPreview();
    }

    private void detachSplitMember(WorkspaceCard original,AppWindow w){
        if(ending||paused||stopped||switchingDefinition||resizing||parallelMode()
                ||w==null||w.removed||w.closing)return;
        AppWindow mainWindow=primary();
        WorkspaceCard current=mainWindow==null?null:slots.card(mainWindow.id);
        if(current==null||current.effectiveFreeform()||!current.id.equals(original.id)
                ||!slots.primaryCard(w.id)||!slots.detach(w.id))return;
        splitPreview=null;splitCommitting=false;
        clearSplitResizeMaskImmediate();
        railOffset=0; // detach inserts after the primary, even when the rail was scrolled.
        groupChanged();
    }
    private void splitWindowActions(WorkspaceCard card,int boundary,boolean horizontal,View anchor){
        AppWindow current=primary();
        if(ending||resizing||current==null||!slots.card(current.id).id.equals(card.id)
                ||boundary<0||boundary+1>=card.apps.size())return;
        List<SplitWindowMenu.Item> items=new ArrayList<>();
        for(int i=boundary;i<=boundary+1;i++){
            String windowId=card.apps.get(i).id;
            for(AppWindow w:windows)if(w.windowId.equals(windowId)&&!w.removed&&!w.closing){
                String position=horizontal?(i==boundary?"左侧窗口":"右侧窗口"):(i==boundary?"上方窗口":"下方窗口");
                items.add(new SplitWindowMenu.Item(w.name,position,w.badge.icon.getDrawable(),
                        ()->detachSplitMember(card,w),()->{if(!ending&&!w.removed)remove(w);}));break;
            }
        }
        if(items.size()==2)showWorkbenchDialog(SplitWindowMenu.create(this,anchor,items,this::editGroup));
    }

    private void refreshDock(){
        if(dock==null||draft==null)return;
        WorkspaceOptions options=draft.snapshot().options;
        boolean parallel=parallelMode();
        if(parallel)dockShown=options.dockVisible;
        else{
            dockVisibility.configure(options.dockVisible,options.dockAutoHide);
            dockShown=dockVisibility.visible();
        }
        if(!stageChromeReady()){
            dock.setVisibility(View.INVISIBLE);
            dock.setChromeInteractive(false);
            if(dockReveal!=null)dockReveal.setVisibility(View.GONE);
            updateStageControls();
            return;
        }
        boolean dockAvailable=parallel?presentation.parallelControlsVisible():presentation.showsDock();
        boolean showDock=dockAvailable&&(parallel||dockShown);
        if(!showDock)dismissDockInteraction();
        updateDockHold();
        dock.showParallelActions(parallel,parallelTiles.size()>=2);
        if(parallel){
            dock.setRevealed(showDock);
            dock.setChromeInteractive(showDock);
            if(dockReveal!=null)dockReveal.setVisibility(View.GONE);
        }else renderFullscreenChrome();
        updateStageControls();
        List<StageDock.Item> items=new ArrayList<>();
        if(!parallel||options.dockVisible){
            List<DockModel.Window> running=new ArrayList<>();for(AppWindow w:windows)running.add(new DockModel.Window(w.id,w.component,w.userId));
            List<String> recent=recentAppsForPicker();
            recent.removeIf(component->dockCatalog.get(component,this::refreshDock).unavailable);
            for(DockModel.Entry entry:DockModel.entries(options,running,recent)){
                if(entry.fixed!=null&&entry.fixed.isFolder()){
                    List<StageDock.Item> children=new ArrayList<>();
                    for(DockModel.Entry member:entry.children)children.add(dockAppItem(member));
                    items.add(new StageDock.Item(entry.fixed.id,entry.fixed.name,children));
                }else items.add(dockAppItem(entry));
            }
            if(parallel)items.sort((a,b)->{
                if(a.slot>0!=b.slot>0)return a.slot>0?-1:1;
                return a.slot>0&&b.slot>0?Integer.compare(a.slot,b.slot):0;
            });
        }
        dock.render(items,(item,anchor)->{
            AppWindow w=byId(item.id);
            if(parallelMode()&&!item.isFolder()&&(w==null||parallelTile(w)<0))setParallelControlsVisible(false);
            selectDockItem(item,anchor);
        },this::showDockActions,this::pickApp);
        if(dockPopover.isShowing()){
            for(StageDock.Item item:items)if(item.isFolder())dockPopover.refreshFolder(item);
        }
    }

    private StageDock.Item dockAppItem(DockModel.Entry entry){
        AppWindow w=byId(entry.id);
        DockCatalog.Asset asset=w==null?dockCatalog.get(entry.component,this::refreshDock):null;
        AppWindow focus=parallelMode()?inputTarget():null;
        int tile=w==null?-1:parallelTile(w),members=tile<0?0:slots.card(w.id).apps.size();
        boolean selected=parallelMode()?(w!=null&&w==focus):(w!=null&&slots.primary()==w.id);
        return new StageDock.Item(entry.key,entry.id,entry.component,w==null?asset.name:w.name,
                w==null?asset.icon:w.badge.icon.getDrawable(),selected,entry.section,
                w==null?!asset.unavailable:w.available,tile+1,members);
    }
    private String dockAppLabel(String component){return dockCatalog.get(component,this::refreshDock).name;}
    private List<String> recentAppsForPicker(){
        List<String> recent=new ArrayList<>();
        if(draft!=null)recent.addAll(draft.snapshot().options.recentApps);
        recent.addAll(recentDockApps);
        return recent;
    }
    private void updateDockHold(){
        dockVisibility.hold(paused||dockDragging||dock!=null&&dock.pressing()
                ||dockPopover!=null&&dockPopover.isShowing()
                ||railRadialMenu!=null&&railRadialMenu.isShowing()
                ||splitDivider!=null&&splitDivider.dragging()
                ||activeDialog!=null&&activeDialog.isShowing());
    }
    private void dismissDockInteraction(){
        if(dock!=null)dock.cancelPress();
        if(dockPopover!=null)dockPopover.dismiss();
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        railMenuHolding=false;
        dockDragging=false;
        activeDockDragItem=null;
        if(dock!=null)dock.setDragHidden(false);
        if(dockDragOverlay!=null)dockDragOverlay.clearImmediate();
        updateDockHold();
    }
    private void pinApp(String component,boolean pinned){try{updateOptions(draft.snapshot().options.pin(component,pinned));}catch(IllegalArgumentException error){notice("最多固定 "+WorkspaceOptions.MAX_DOCK_APPS+" 个应用");}}
    private boolean pinnedInDock(String component){
        DockEntry entry=draft.snapshot().options.dockLocation(component);
        return entry!=null&&!entry.isFolder();
    }
    private void launcherActions(String component){WorkbenchDialog dialog=new WorkbenchDialog(this,dockCatalog.get(component,()->{}).name,"Dock 应用",320);
        dialog.row(WorkbenchIcon.Kind.APPS,"打开应用",null,false,false,()->addApp(component));boolean pinned=pinnedInDock(component);
        dialog.row(WorkbenchIcon.Kind.COLLECTION,pinned?"取消固定":"固定到 Dock",null,false,false,()->pinApp(component,!pinned));showWorkbenchDialog(dialog);
    }
    private void dockVisibilityChanged(boolean visible){dockShown=visible;if(dock!=null){refreshDock();arrange(true);}}
    private void loadDockRecents(){
        if(ending||service==null)return;
        dockRecents.load(apps->{
            if(ending)return;
            recentDockApps.clear();
            for(String app:apps)if(!new AppTarget(app).packageName.equals(getPackageName()))recentDockApps.add(app);
            refreshDock();
            if(activeDialog instanceof AppPanel)((AppPanel)activeDialog).refreshRecents();
        },message->{});
    }
    private void updateOptions(WorkspaceOptions options){
        if(ending||draft==null||options==draft.snapshot().options)return;
        StageLayout currentLayout=layout();
        boolean prevDockCanvas=reservesDockCanvas(currentLayout);
        draft.options(options);
        refreshDock();
        syncSideSecondaryAction();
        if(!parallelMode()&&prevDockCanvas!=reservesDockCanvas(currentLayout)){
            layoutDirty=true;
            relayout(true);
        }
        queueWorkspaceSave();
    }
    private void dockSettings(){
        new DockPreferencesPanel(this,()->draft.snapshot().options,this::updateOptions,
                this::showWorkbenchDialog,this::dockAppLabel,dockFolders,parallelMode()).display();
    }
    private boolean canShowDockPopover(View anchor){
        boolean dockVisible=parallelMode()?presentation.parallelControlsVisible():(dockShown&&presentation.showsDock());
        return !ending&&!paused&&draft!=null&&dockVisible
                &&anchor!=null&&anchor.isAttachedToWindow()&&(activeDialog==null||!activeDialog.isShowing());
    }
    private void selectDockItem(StageDock.Item item,View anchor){
        if(!item.isFolder()){
            activateDockApp(item);
            return;
        }
        if(!canShowDockPopover(anchor))return;
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        if(!dockPopover.isShowing())keyboard.release(service,session);
        dockPopover.showFolder(anchor,item,member->{
            dockPopover.dismiss();
            activateDockApp(member);
        },(member,child)->showDockActions(member,anchor));
        updateDockHold();
    }
    private void activateDockApp(StageDock.Item item){
        if(ending||!item.available)return;
        if(item.id>=0){
            AppWindow w=byId(item.id);
            WorkspaceCard card=dockCard(w);
            if(card!=null&&w.available){
                if(parallelMode()&&parallelTiles.needsReplacementTarget(card.id))showParallelSlotPicker(w,null);
                else selectTappedWindow(w,()->arrange(true));
            }
        }else addApp(item.component);
        dockVisibility.reveal();
    }
    private void showDockMenu(View anchor,String name,Drawable icon,List<DockPopover.Action> actions){
        if(!canShowDockPopover(anchor))return;
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(!dockPopover.isShowing())keyboard.release(service,session);
        dockPopover.showMenu(anchor,name,icon,actions);
        updateDockHold();
    }
    private void showDockActions(StageDock.Item item,View anchor){
        if(!canShowDockPopover(anchor))return;
        List<DockPopover.Action> actions=new ArrayList<>();
        if(item.isFolder()){
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPS,"编辑文件夹应用",false,()->dockFolders.edit(item.folderId,()->{})));
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.RENAME,"重命名",false,()->dockFolders.rename(item.folderId,()->{})));
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.REMOVE,"解散文件夹",false,
                    ()->updateOptions(draft.snapshot().options.dissolveDockFolder(item.folderId))));
        }else{
            WorkspaceCard card=dockCard(byId(item.id));
            if(item.running&&card==null)return;
            DockEntry location=draft.snapshot().options.dockLocation(item.component);
            boolean inFolder=location!=null&&location.isFolder();
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.FOLDER,inFolder?"移入其他文件夹":"移入文件夹",false,false,
                    ()->chooseDockFolder(item,anchor)));
            String fixed=location==null?"固定到 Dock":inFolder?"移回 Dock 固定区":"取消固定";
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CHECK,fixed,false,()->editDockPin(item.component)));
            if(item.component!=null&&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,item.component))
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPEARANCE,getString(R.string.window_adapt_title),false,false,
                        ()->showDockDisplayProfileMenu(item,anchor)));
            if(card!=null){
                AppWindow dockWindow=byId(item.id);
                if(!parallelMode()&&PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT)&&dockWindow!=null&&!slots.primaryCard(dockWindow.id)){
                    boolean active=railActivity.isCardKeptActive(card.id);
                    boolean globalKeep=railActivity.keepActive();
                    WorkbenchIcon.Kind activeIcon=WorkbenchIcon.Kind.LIVE;
                    String activeLabel=active?(globalKeep?"单独暂停此卡":"取消保持活跃"):(globalKeep?"恢复此卡活跃":"保持此卡活跃");
                    actions.add(new DockPopover.Action(activeIcon,activeLabel,false,
                            ()->withDockWindow(item.id,this::toggleRailCardActive)));
                }
                if(PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)&&dockWindow!=null&&dockWindow.display>0&&dockWindow.ready&&!dockWindow.removed&&!dockWindow.closing)
                    actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PHYSICAL_SCREEN,getString(R.string.dock_open_on_physical),false,
                            ()->withDockWindow(item.id,this::openOnPhysicalDisplay)));
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PLUS,"新建此应用窗口",false,
                        ()->withDockWindow(item.id,this::newInstance)));
                if(card.apps.size()>1)actions.add(new DockPopover.Action(WorkbenchIcon.Kind.SPLIT,"移出分屏组",false,
                        ()->withDockWindow(item.id,window->{if(slots.detach(window.id))groupChanged();})));
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CLOSE,"关闭此窗口",true,
                        ()->withDockWindow(item.id,this::remove)));
            }
        }
        Drawable icon=item.isFolder()?new WorkbenchIcon(WorkbenchIcon.Kind.FOLDER,WorkbenchUi.MUTED):item.icon;
        showDockMenu(anchor,item.name,icon,actions);
    }
    private void showDockDisplayProfileMenu(StageDock.Item item,View anchor){
        ComponentName parsed=ComponentName.unflattenFromString(item.component);
        if(parsed==null)return;
        String packageName=parsed.getPackageName();
        AppWindow window=byId(item.id);
        AppDisplayProfile profile=window!=null?window.displayProfile
                :displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
        showDockMenu(anchor,getString(R.string.window_adapt_title),item.icon,List.of(
                modeAction(packageName,profile,AppDisplayProfile.Mode.AUTO,R.string.window_mode_auto),
                modeAction(packageName,profile,AppDisplayProfile.Mode.PORTRAIT,R.string.window_mode_portrait),
                modeAction(packageName,profile,AppDisplayProfile.Mode.MODERATE,R.string.window_mode_moderate),
                modeAction(packageName,profile,AppDisplayProfile.Mode.FILL,R.string.window_mode_fill),
                new DockPopover.Action(WorkbenchIcon.Kind.APPEARANCE,
                        getString(R.string.window_scale_entry,scaleLabel(profile.scale)),false,false,
                        ()->showDockScaleChoices(item,anchor,packageName))));
    }
    private DockPopover.Action modeAction(String packageName,AppDisplayProfile current,
            AppDisplayProfile.Mode mode,int labelRes){
        boolean selected=current.mode==mode;
        return new DockPopover.Action(selected?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.APPEARANCE,
                getString(labelRes),()->saveDisplayProfile(packageName,current.withMode(mode)));
    }
    private void showDockScaleChoices(StageDock.Item item,View anchor,String packageName){
        AppWindow window=byId(item.id);
        AppDisplayProfile profile=window!=null?window.displayProfile
                :displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
        showDockMenu(anchor,getString(R.string.window_scale_title),item.icon,List.of(
                scaleAction(packageName,profile,AppDisplayProfile.Scale.COMPACT,R.string.window_scale_compact),
                scaleAction(packageName,profile,AppDisplayProfile.Scale.STANDARD,R.string.window_scale_standard),
                scaleAction(packageName,profile,AppDisplayProfile.Scale.LARGE,R.string.window_scale_large)));
    }
    private DockPopover.Action scaleAction(String packageName,AppDisplayProfile current,
            AppDisplayProfile.Scale scale,int labelRes){
        boolean selected=current.scale==scale;
        return new DockPopover.Action(selected?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.APPEARANCE,
                getString(labelRes),()->saveDisplayProfile(packageName,current.withScale(scale)));
    }
    private String scaleLabel(AppDisplayProfile.Scale scale){
        if(scale==AppDisplayProfile.Scale.COMPACT)return getString(R.string.window_scale_compact);
        if(scale==AppDisplayProfile.Scale.LARGE)return getString(R.string.window_scale_large);
        return getString(R.string.window_scale_standard);
    }
    private WorkspaceCard dockCard(AppWindow window){
        return window==null||window.closing||window.removed?null:slots.card(window.id);
    }
    private void withDockWindow(int id,java.util.function.Consumer<AppWindow> action){
        AppWindow w=byId(id);
        if(!ending&&dockCard(w)!=null)action.accept(w);
    }
    private void chooseDockFolder(StageDock.Item item,View anchor){
        WorkspaceOptions options=draft.snapshot().options;
        DockEntry location=options.dockLocation(item.component);
        List<DockPopover.Action> actions=new ArrayList<>();
        for(DockEntry entry:options.dockEntries)if(entry.isFolder()&&entry!=location){
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.FOLDER,entry.name,false,()->{
                try{updateOptions(draft.snapshot().options.moveToDockFolder(entry.id,item.component));}
                catch(IllegalArgumentException error){dockPinLimit();}
            }));
        }
        actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PLUS,"新建文件夹",false,
                ()->dockFolders.create(item.component,()->{})));
        showDockMenu(anchor,"移入文件夹",new WorkbenchIcon(WorkbenchIcon.Kind.FOLDER,WorkbenchUi.MUTED),actions);
    }
    private void editDockPin(String component){
        WorkspaceOptions options=draft.snapshot().options;
        DockEntry location=options.dockLocation(component);
        try{
            updateOptions(location!=null&&location.isFolder()?options.removeFromDockFolder(location.id,component)
                    :options.pin(component,location==null));
        }catch(IllegalArgumentException error){dockPinLimit();}
    }
    private void dockPinLimit(){notice("最多固定 "+WorkspaceOptions.MAX_DOCK_APPS+" 个应用");}

    private boolean beginDockDrag(StageDock.Item item,View anchor,float rawX,float rawY){
        if(ending||paused||item==null||item.isFolder()||!item.available||scene.getWidth()==0)return false;
        if(!parallelMode()&&(!dockShown||!presentation.showsDock()))return false;
        for(AppWindow w:windows)w.cancelTouch();
        dockDragging=true;
        activeDockDragItem=item;
        updateDockHold();
        scene.getLocationOnScreen(controlLocation);
        float sceneX=rawX-controlLocation[0],sceneY=rawY-controlLocation[1];
        int[] anchorLoc=new int[2];anchor.getLocationOnScreen(anchorLoc);
        float anchorX=anchorLoc[0]-controlLocation[0]+anchor.getWidth()/2f;
        float anchorY=anchorLoc[1]-controlLocation[1]+anchor.getHeight()/2f;
        if(parallelMode()){
            AppWindow source=byId(item.id);
            parallelDropSourceId=source==null?item.component:slots.card(source.id).id;
        }
        dockDragOverlay.begin(item.icon,anchorX,anchorY,sceneX,sceneY,parallelMode()?10f:16f);
        moveDockDrag(rawX,rawY);
        return true;
    }
    private boolean inRailArea(float sx,float sy){
        if(railHidden())return false;
        if(horizontalRail())return layout().inHorizontalRail(sy,dp(12));
        return style.railRight?sx>scene.getWidth()-railWidth():sx<railWidth();
    }
    private boolean railCardHit(StageLayout.Bounds b,float sx,float sy){
        return horizontalRail()?sx>=b.left&&sx<=b.right:sy>=b.top&&sy<=b.bottom;
    }
    private void moveDockDrag(float rawX,float rawY){
        if(!dockDragging||activeDockDragItem==null)return;
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        dockDragOverlay.move(sx,sy);
        if(parallelMode()){
            if(!hitsControl(dock,rawX,rawY))dock.setDragHidden(true);
            String target=parallelDropCardAt(sx,sy);
            setParallelDropTarget(target);
            return;
        }
        if(sy>scene.getHeight()-dp(72)){
            dockDragOverlay.setDropTarget(null,null);
            return;
        }
        AppWindow dragged=byId(activeDockDragItem.id);
        boolean inRail=inRailArea(sx,sy);
        if(inRail){
            AppWindow candidateHit=null;StageLayout.Bounds hitBounds=null;
            for(AppWindow candidate:windows)if(candidate!=dragged&&!candidate.closing&&!slots.primaryCard(candidate.id)){
                StageLayout.Bounds b=visualTarget(slots.slotOf(candidate.id));
                if(railCardHit(b,sx,sy)){candidateHit=candidate;hitBounds=b;break;}
            }
            if(candidateHit!=null){
                dockDragOverlay.setDropTarget(hitBounds,"加入 "+cardName(candidateHit)+" 分组");
            }else if(dragged!=null&&slots.primaryCard(dragged.id)&&slots.card(dragged.id).apps.size()>1){
                if(horizontalRail()){
                    dockDragOverlay.setDropTarget(new StageLayout.Bounds(railLeft(),railTop(),railRight(),railBottom()),bottomRail()?"移至底部栏":"移至顶部栏");
                }else{
                    float rl=style.railRight?scene.getWidth()-railWidth()+dp(8):dp(8);
                    dockDragOverlay.setDropTarget(new StageLayout.Bounds(rl,railTop(),rl+railWidth()-dp(16),railBottom()),"移至侧栏");
                }
            }else{
                dockDragOverlay.setDropTarget(null,null);
            }
            return;
        }
        AppWindow main=primary();
        if(main!=null&&(dragged==null||!slots.primaryCard(dragged.id))){
            String label=slots.card(main.id).apps.size()==1?"与 "+cardName(main)+" 分屏":"加入主分屏";
            dockDragOverlay.setDropTarget(target(0),label);
        }else{
            dockDragOverlay.setDropTarget(null,null);
        }
    }
    private void endDockDrag(float rawX,float rawY,boolean commit){
        if(!dockDragging)return;
        StageDock.Item item=activeDockDragItem;
        activeDockDragItem=null;
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        if(parallelMode()){
            String destination=commit&&item!=null?parallelDropCardAt(sx,sy):null;
            dock.setDragHidden(false);
            ParallelLayout geometry=parallelLayout(true);
            int insertion=ParallelSession.insertionSlot(destination);
            int drop=insertion>=0?insertion:parallelTiles.indexOf(destination);
            StageLayout.Bounds commitBounds=ParallelSession.ADD_NEW.equals(destination)?parallelDropAddBounds()
                    :(geometry==null||drop<0?null:geometry.tile(drop));
            dockDragging=false;
            parallelDropSourceId=null;
            setParallelDropTarget(null);
            syncParallelEdgeGesture();
            updateDockHold();
            if(destination==null||item==null){dockDragOverlay.cancelBack();return;}
            AppWindow source=byId(item.id);
            boolean added=source==null;
            if(added){
                if(dockCatalog.get(item.component,this::refreshDock).unavailable){dockDragOverlay.cancelBack();return;}
                source=addTarget(new AppTarget(item.component));
            }
            if(source==null){dockDragOverlay.cancelBack();return;}
            WorkspaceCard card=slots.card(source.id);
            if(card==null||card.id.equals(destination)){dockDragOverlay.cancelBack();return;}
            dockDragOverlay.commitTo(commitBounds);
            setParallelControlsVisible(false);
            requestParallelSelection(source,destination,true,added);
            return;
        }
        dock.setDragHidden(false);
        dockDragging=false;
        updateDockHold();
        if(!commit||item==null||sy>scene.getHeight()-dp(72)){dockDragOverlay.cancelBack();return;}
        AppWindow window=byId(item.id);
        if(item.id>=0&&(dockCard(window)==null||!window.available)){dockDragOverlay.cancelBack();return;}
        boolean inRail=inRailArea(sx,sy);
        AppWindow destination=inRail?null:primary();
        StageLayout.Bounds commitBounds=inRail?null:target(0);
        if(inRail)for(AppWindow candidate:windows)if(candidate!=window&&!candidate.closing&&!slots.primaryCard(candidate.id)){
            StageLayout.Bounds bounds=visualTarget(slots.slotOf(candidate.id));
            if(railCardHit(bounds,sx,sy)){destination=candidate;commitBounds=bounds;break;}
        }
        boolean valid=inRail?(destination!=null||(window!=null&&slots.primaryCard(window.id)&&slots.card(window.id).apps.size()>1))
                :(destination!=null&&(window==null||!slots.primaryCard(window.id)));
        if(!valid){dockDragOverlay.cancelBack();return;}
        boolean added=window==null;
        if(added){
            if(dockCatalog.get(item.component,this::refreshDock).unavailable){dockDragOverlay.cancelBack();return;}
            window=addTarget(new AppTarget(item.component));
            if(window==null){dockDragOverlay.cancelBack();return;}
        }
        dockDragOverlay.commitTo(commitBounds);
        final AppWindow dragged=window;final AppWindow target=destination;
        Runnable apply=()->{
            if(ending||paused||dragged.removed||dragged.closing||target!=null&&(target.removed||target.closing))return;
            if(inRail){if(target==null)slots.detach(dragged.id);else slots.moveMember(dragged.id,target.id);}
            else if(target!=null&&slots.primaryCard(target.id)&&!slots.primaryCard(dragged.id))slots.moveMember(dragged.id,target.id);
            if(added)pendingSelection=dragged.id;groupChanged();
        };
        resumeRailCard(dragged,()->{if(target!=null&&slots.card(target.id)!=slots.card(dragged.id))resumeRailCard(target,apply,null);else apply.run();},null);
    }
    private boolean handleDockDrag(android.view.DragEvent event){
        if(!(event.getLocalState() instanceof StageDock.Drag)||ending)return false;
        StageDock.Drag drag=(StageDock.Drag)event.getLocalState();
        AppWindow window=byId(drag.id);
        if(parallelMode())return handleParallelDockDrag(event,drag,window);
        int action=event.getAction();
        if(action==android.view.DragEvent.ACTION_DRAG_ENDED){dockDragging=false;updateDockHold();return true;}
        if(paused||!dockShown||!presentation.showsDock())return false;
        if(action==android.view.DragEvent.ACTION_DRAG_STARTED){dockDragging=true;updateDockHold();return true;}
        if(!dockDragging)return false;
        if(action!=android.view.DragEvent.ACTION_DROP)return true;
        if(event.getY()>scene.getHeight()-dp(72))return false;
        if(drag.id>=0&&(dockCard(window)==null||!window.available))return false;
        boolean added=window==null;
        if(added){
            if(dockCatalog.get(drag.component,this::refreshDock).unavailable)return false;
            window=addTarget(new AppTarget(drag.component));
            if(window==null)return false;
        }
        final AppWindow dragged=window;boolean inRail=inRailArea(event.getX(),event.getY());
        AppWindow destination=inRail?null:primary();
        if(inRail)for(AppWindow candidate:windows)if(candidate!=dragged&&!candidate.closing&&!slots.primaryCard(candidate.id)){
            StageLayout.Bounds bounds=visualTarget(slots.slotOf(candidate.id));
            if(railCardHit(bounds,event.getX(),event.getY())){destination=candidate;break;}
        }
        final AppWindow target=destination;Runnable apply=()->{
            if(ending||paused||dragged.removed||dragged.closing||target!=null&&(target.removed||target.closing))return;
            if(inRail){if(target==null)slots.detach(dragged.id);else slots.moveMember(dragged.id,target.id);}
            else if(target!=null&&slots.primaryCard(target.id)&&!slots.primaryCard(dragged.id))slots.moveMember(dragged.id,target.id);
            if(added)pendingSelection=dragged.id;groupChanged();
        };
        resumeRailCard(dragged,()->{if(target!=null&&slots.card(target.id)!=slots.card(dragged.id))resumeRailCard(target,apply,null);else apply.run();},null);
        return true;
    }
    private boolean handleParallelDockDrag(android.view.DragEvent event,StageDock.Drag drag,AppWindow source){
        switch(event.getAction()){
            case android.view.DragEvent.ACTION_DRAG_STARTED:
                dockDragging=true;
                parallelDropSourceId=source==null?drag.component:slots.card(source.id).id;
                parallelDropDebug="START source="+parallelDropSourceId+" size="+parallelTiles.size();
                if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("parallel_drop_debug",parallelDropDebug).apply();
                return true;
            case android.view.DragEvent.ACTION_DRAG_LOCATION:
                markParallelDragTravel(event,drag);
                String locationTarget=parallelDropCardAt(event.getX(),event.getY());
                parallelDropDebug="LOC x="+event.getX()+" y="+event.getY()+" source="+parallelDropSourceId
                        +" size="+parallelTiles.size()+" target="+locationTarget;
                setParallelDropTarget(locationTarget);
                return true;
            case android.view.DragEvent.ACTION_DRAG_EXITED:
                drag.moved=true;
                parallelDropDebug="EXIT source="+parallelDropSourceId;
                setParallelDropTarget(null);
                return true;
            case android.view.DragEvent.ACTION_DROP:
                markParallelDragTravel(event,drag);
                String destination=parallelDropCardAt(event.getX(),event.getY());
                parallelDropDebug="DROP x="+event.getX()+" y="+event.getY()+" source="+parallelDropSourceId
                        +" size="+parallelTiles.size()+" target="+destination;
                if(destination==null)return false;
                boolean added=source==null;
                if(added)source=addTarget(new AppTarget(drag.component));
                if(source==null)return false;
                WorkspaceCard card=slots.card(source.id);
                if(card==null||card.id.equals(destination))return false;
                setParallelControlsVisible(false);
                requestParallelSelection(source,destination,true,added);
                return true;
            case android.view.DragEvent.ACTION_DRAG_ENDED:
                dockDragging=false;
        activeDockDragItem=null;
        if(dock!=null)dock.setDragHidden(false);
        if(dockDragOverlay!=null)dockDragOverlay.clearImmediate();
                if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("parallel_drop_debug",parallelDropDebug+" END result="+event.getResult()).apply();
                syncParallelEdgeGesture();
                parallelDropSourceId=null;setParallelDropTarget(null);
                if(!drag.moved&&!event.getResult()){
                    setParallelControlsVisible(false);
                    if(source!=null)windowActions(source);else launcherActions(drag.component);
                }
                return true;
            default:
                return true;
        }
    }
    private void markParallelDragTravel(android.view.DragEvent event,StageDock.Drag drag){
        if(drag.moved)return;
        scene.getLocationOnScreen(controlLocation);
        float screenX=controlLocation[0]+event.getX(),screenY=controlLocation[1]+event.getY();
        if(!hitsControl(dock,screenX,screenY))drag.moved=true;
    }
    private String parallelDropCardAt(float x,float y){
        if(lastFrameNanos!=0||resizing)return null;
        scene.getLocationOnScreen(controlLocation);
        float screenX=controlLocation[0]+x,screenY=controlLocation[1]+y;
        if((!dock.isDragHidden()&&hitsControl(dock,screenX,screenY))||hitsControl(parallelTools,screenX,screenY))return null;
        if(parallelDropSourceId!=null&&parallelTiles.indexOf(parallelDropSourceId)<0&&parallelTiles.size()<ParallelSession.MAX_VISIBLE){
            ParallelEdgeDrop.Edge edge=ParallelEdgeDrop.at(x,y,scene.getWidth(),scene.getHeight(),getResources().getDisplayMetrics().density);
            if(edge!=null)return ParallelSession.insertionTarget(ParallelEdgeDrop.slot(edge,x,y,scene.getWidth(),scene.getHeight(),
                    parallelTiles.size()+1,presentation.parallelPairAxis()));
        }
        StageLayout.Bounds add=parallelDropAddBounds();
        if(add!=null&&x>=add.left&&x<add.right&&y>=add.top&&y<add.bottom)return ParallelSession.ADD_NEW;
        ParallelLayout geometry=parallelLayout(false);
        for(AppWindow w:windows){
            WorkspaceCard card=slots.card(w.id);int index=card==null?-1:parallelTiles.indexOf(card.id);
            if(index<0||w.closing)continue;
            StageLayout.Bounds tile=geometry.tile(index);
            if(x>=tile.left&&x<tile.right&&y>=tile.top&&y<tile.bottom)return card.id;
        }
        return null;
    }
    private StageLayout.Bounds parallelDropAddBounds(){
        if(parallelDropSourceId==null||parallelTiles.size()>=ParallelSession.MAX_VISIBLE||scene.getWidth()==0)return null;
        float width=dp(150),height=dp(44),bottom=Math.max(height,scene.getHeight()-(dock==null?0:dock.getHeight())-dp(12));
        float center=scene.getWidth()/2f;
        return new StageLayout.Bounds(center-width/2,bottom-height,center+width/2,bottom);
    }
    private String parallelDropLabelFor(String cardId){
        if(cardId==null||cardId.equals(parallelDropSourceId))return null;
        if(ParallelSession.isInsertionTarget(cardId))return "边缘分屏";
        if(ParallelSession.ADD_NEW.equals(cardId))return "添加新格";
        if(parallelTiles.indexOf(parallelDropSourceId)>=0)return "交换位置";
        for(AppWindow w:windows)if(slots.card(w.id).id.equals(cardId))return "替换 "+cardName(w);
        return "替换";
    }
    private void setParallelDropTarget(String cardId){
        parallelDropTarget=cardId;
        parallelDropLabel=parallelDropLabelFor(cardId);
        parallelInsertPreviewSlot=ParallelSession.isInsertionTarget(cardId)?ParallelSession.insertionSlot(cardId):
                parallelSelection!=null&&parallelSelection.drop()?parallelInsertPreviewSlot:-1;
        applyParallelResizePreview();
    }
    private void windowActions(AppWindow w){
        WorkbenchDialog d=new WorkbenchDialog(this,w.name,"窗口操作",320);
        d.row(WorkbenchIcon.Kind.APPS,"切换到窗口",null,false,false,()->select(w));
        d.row(WorkbenchIcon.Kind.PLUS,"新建此应用窗口",null,false,false,()->newInstance(w));
        boolean pinned=pinnedInDock(w.component);d.row(WorkbenchIcon.Kind.COLLECTION,pinned?"取消 Dock 固定":"固定到 Dock",null,false,false,()->pinApp(w.component,!pinned));
        if(slots.card(w.id).apps.size()>1)d.row(WorkbenchIcon.Kind.SPLIT,"移出分组，保留窗口",null,false,false,()->{slots.detach(w.id);groupChanged();});
        if(parallelMode()&&parallelTiles.size()==2&&parallelTile(w)>=0)
            d.row(WorkbenchIcon.Kind.SPLIT,"双窗排列",null,true,false,this::showParallelPairLayout);
        d.row(WorkbenchIcon.Kind.CLOSE,"关闭此窗口","仅移出这个应用，其他窗口保留",false,true,()->remove(w));showWorkbenchDialog(d);
    }
    private void showParallelDividerMenu(Axis axis,View anchor){
        if(!parallelMode()||ending)return;
        ParallelLayout current=parallelLayout(false);
        ParallelLayout.Preset preset=current.preset();
        if(preset==null||current.divider(axis)==null)return;
        float[] currentFractions=new float[Axis.values().length];
        presentation.copyParallelFractions(preset,currentFractions);
        ParallelDividerPlan plan=ParallelDividerPlan.build(preset,axis,parallelTiles.visibleCardIds(),parallelSlotNames(),currentFractions);
        if(plan==null)return;
        showWorkbenchDialog(ParallelDividerMenu.create(this,anchor,plan,new ParallelDividerMenu.Actions(){
            @Override public void swap(ParallelDividerPlan.SwapPlan swap){applyParallelSwap(swap);}
            @Override public void selectPreset(ParallelLayout.Preset target){applyParallelPreset(target.tileCount,target);}
            @Override public void moreLayouts(){showParallelLayoutPicker(anchor);}
            @Override public void resetAxis(ParallelLayout.Preset targetPreset,Axis targetAxis){
                if(!parallelMode()||ending||resizing)return;
                resetParallelAxis(targetPreset,targetAxis);
            }
            @Override public void saveWorkspaceSet(){manageWorkspaces();}
        }));
    }
    private void resetParallelAxis(ParallelLayout.Preset preset,Axis axis){
        if(!presentation.resetParallelAxis(preset,axis))return;
        saveParallelLayouts();
        liveReflow=true;
        layoutDirty=true;
        relayout(true);
    }
    private void applyParallelSwap(ParallelDividerPlan.SwapPlan swap){
        if(!parallelMode()||ending||swap==null||parallelTiles.size()!=swap.targetPreset.tileCount)return;
        ParallelLayout.Preset currentPreset=parallelLayout(false).preset();
        if(!parallelTiles.reorderVisible(swap.reorderedCardIds))return;
        syncParallelVisibleToDraft(false);
        boolean layoutChanged=false;
        if(swap.targetPreset!=currentPreset){
            layoutChanged|=presentation.setParallelPreset(swap.targetPreset.tileCount,swap.targetPreset);
        }
        layoutChanged|=presentation.setParallelFractions(swap.targetPreset,swap.targetFractions);
        if(layoutChanged)saveCurrentAndParallelLayouts();
        setParallelControlsVisible(false);
        liveReflow=true;
        layoutDirty=true;
        relayout(true);
        saveState();
    }
    private void applyParallelPreset(int count,ParallelLayout.Preset preset){
        if(!parallelMode()||ending||preset==null||parallelTiles.size()!=count)return;
        if(!presentation.setParallelPreset(count,preset))return;
        saveParallelLayouts();
        setParallelControlsVisible(false);
        liveReflow=true;
        layoutDirty=true;
        relayout(true);
    }
    private void showParallelPairLayout(){
        showParallelLayoutPicker(parallelMode()&&dock!=null&&dock.isShown()?dock.parallelLayoutAnchor():null);
    }
    private void showParallelLayoutPicker(View anchor){
        int count=parallelTiles.size();
        if(!parallelMode()||count<2||count>4)return;
        ParallelLayout.Preset current=parallelLayout(false).preset();
        ParallelLayoutPicker.show(this,anchor,count,current,this::showWorkbenchDialog,
                preset->applyParallelPreset(count,preset));
    }
    private void newInstance(AppWindow w){
        try{ActivityInfo info=AppLaunchEntries.find(getPackageManager(),ComponentName.unflattenFromString(w.component));
            if(info==null){notice("暂时无法新建窗口");return;}
            if(!InstancePolicy.supports(info.launchMode)){notice("此应用限制单一任务，无法新建独立窗口");return;}
            AppWindow created=addTarget(new AppTarget(java.util.UUID.randomUUID().toString(),w.component,w.userId));
            if(created!=null)ensureWindowLoading(created,true);
        }catch(Exception error){notice("暂时无法新建窗口");}
    }
    private void toggleFreeform(){AppWindow w=primary();if(w==null)return;WorkspaceCard card=slots.card(w.id);if(card.apps.size()<2)return;slots.freeform(w.id,!card.effectiveFreeform());groupChanged();}
    private void arrangementPanel(){AppWindow current=primary();if(current==null)return;WorkspaceCard card=slots.card(current.id);if(card.apps.size()<2)return;
        showWorkbenchDialog(WindowArrangementPanel.create(this,card.effectiveFreeform(),new WindowArrangementPanel.Actions(){
            public void split(){editGroup();}
            public void freeform(){toggleFreeform();}
            public void tile(){arrangeGroup(false);}public void cascade(){arrangeGroup(true);}
        }));
    }
    private void arrangeGroup(boolean cascade){AppWindow current=primary();if(current==null)return;List<AppWindow> members=cardMembers(current);
        if(members.size()<2)return;
        if(members.size()>36&&!cascade){notice("请先将此组拆分后平铺");return;}
        slots.freeform(current.id,true);for(int i=0;i<members.size();i++)slots.place(members.get(i).id,cascade?WindowPlacement.initial(i,members.size()):cn.paperfly.workbench.model.WindowArrangements.tile(i,members.size(),scene.getWidth()>scene.getHeight()));groupChanged();
    }
    private Drawable loadAppIcon(ActivityInfo info){
        try{return info.loadIcon(getPackageManager());}
        catch(RuntimeException unavailable){return null;}
    }
    private void flushPendingPackageChanges(){
        if(ending||paused||stopped)return;
        if(!pendingFullPackageRefresh&&pendingPackageChanges.isEmpty())return;
        boolean full=pendingFullPackageRefresh;
        List<String> batch=new ArrayList<>(pendingPackageChanges);
        pendingFullPackageRefresh=false;
        pendingPackageChanges.clear();
        if(full){
            dockCatalog.invalidate();
            loadDockRecents();
            refreshDock();
        }
        for(String pkg:batch)applyPackageChanged(pkg,!full);
    }
    private void packageChanged(String packageName){
        if(ending)return;
        if(paused||stopped){
            metadataReader.invalidate(packageName);
            if(packageName==null||packageName.isEmpty()||pendingPackageChanges.size()>=32){
                pendingFullPackageRefresh=true;
            }else{
                pendingPackageChanges.add(packageName);
            }
            return;
        }
        applyPackageChanged(packageName,true);
    }
    private void applyPackageChanged(String packageName,boolean refreshDockCatalog){
        if(ending)return;metadataReader.invalidate(packageName);
        if(refreshDockCatalog){dockCatalog.invalidatePackage(packageName);loadDockRecents();refreshDock();}
        PackageManager packages=getPackageManager();
        for(AppWindow w:new ArrayList<>(windows))if(w.packageName.equals(packageName)){int generation=++w.metadataGeneration;icons.execute(()->{
            ActivityInfo info=AppLaunchEntries.find(packages,ComponentName.unflattenFromString(w.component));
            AppCapabilitySignals refreshedSignals=metadataReader.read(w.component,w.userId);
            boolean readyToRetry=info!=null||w.userId!=0;
            String label=info==null?packageName+" · 暂不可用":AppLaunchEntries.label(packages,info);
            String title=label+(w.userId!=0?" · 分身":"")+(w.additionalInstance?" · 新窗口":"");
            Drawable loadedIcon=info==null?null:loadAppIcon(info);
            main.post(()->{if(ending||w.removed||generation!=w.metadataGeneration)return;w.available=readyToRetry;w.capabilitySignals=refreshedSignals;w.name=title;w.chrome.name(title);w.cover.name(title);w.setContentDescription("应用窗口："+title);namingDefinition=null;
                if(loadedIcon!=null){w.badge.icon.setImageDrawable(loadedIcon);w.cover.icon(loadedIcon);}
                if(!readyToRetry){w.cancelTouch();if(w.load!=null)loads.cancel(w.load,SystemClock.uptimeMillis());w.failed=true;w.ready=false;w.cover.showStatus("应用暂不可用 · 配置已保留");}
                else if(w.failed){
                    if(shouldAutoLoad(w))retryWindow(w,slots.primaryCard(w.id));
                    else{w.failed=false;w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,false));}
                }
                updateTitle();refreshDock();arrange(false);
            });
        });}
    }
    private void retryWindow(AppWindow w){retryWindow(w,true,false);}
    private void retryWindow(AppWindow w,boolean prioritize){retryWindow(w,prioritize,false);}
    private void retryWindow(AppWindow w,boolean prioritize,boolean allowDestructiveFallback){
        if(ending||w.removed||w.activeSurface==null||w.retrying||!w.available)return;
        int displayToClose=w.display>=0?w.display:w.pendingCloseDisplay;
        if(w.failed&&displayToClose>=0&&service!=null){
            w.retrying=true;
            boolean nonDestructive=w.emptyReleaseOnly;
            IWorkbenchService remote=service;
            int display=displayToClose;
            worker.execute(()->{
                boolean closed=false;
                boolean occupied=false;
                if(nonDestructive){
                    Bundle released=null;
                    boolean unsupported=false;
                    try{
                        released=remote.releaseEmptyLiveWindow(display,session);
                        // An older live helper ignores unknown AIDL transaction codes and returns null.
                        if(released==null&&remote.asBinder().isBinderAlive())unsupported=true;
                    }catch(android.os.DeadObjectException disconnected){
                        closed=true;
                    }catch(android.os.RemoteException|RuntimeException ignored){}
                    if(released!=null){
                        closed=released.getBoolean("success");
                        occupied=released.getBoolean("occupied");
                    }else if(unsupported&&allowDestructiveFallback){
                        try{
                            String result=remote.closeLiveWindow(display,session);
                            closed=LiveStageCleanup.isSingleWindowClosedForRetry(result);
                        }catch(android.os.RemoteException disconnected){closed=true;}catch(Exception ignored){}
                    }
                }else{
                    try{
                        String result=remote.closeLiveWindow(display,session);
                        closed=LiveStageCleanup.isSingleWindowClosedForRetry(result);
                    }catch(android.os.RemoteException disconnected){closed=true;}catch(Exception ignored){}
                }
                boolean completed=closed;
                boolean reappeared=occupied;
                main.post(()->{
                    w.retrying=false;
                    if(ending||w.removed)return;
                    if(reappeared){
                        w.emptyReleaseOnly=false;
                        w.failed=false;
                        w.ready=true;
                        w.showFrame();
                        if(w.display==display)railActivity.markResumeRequired(display);
                        if(!paused&&!stopped&&!switchingDefinition){
                            if(!finishLoadedSelection(w,null))focusCurrent();
                            railActivityFailed=false;
                            syncRailActivity();
                        }
                        return;
                    }
                    if(!completed){w.cover.showStatus(nonDestructive?"画面已失效 · 点按重试":"连接中断 · 点按重试");return;}
                    w.emptyReleaseOnly=false;
                    if(w.display==display)w.display=-1;
                    if(w.pendingCloseDisplay==display)w.pendingCloseDisplay=-1;
                    w.requested=false;w.resetFrameCount();
                    canvasBudget.release(w.id);w.qualityChosen=false;w.plannedBufferEdge=0;w.bufferEdge=0;
                    if(w.canvasCommits.interactionDeferred()){
                        // This is a fresh producer. Open it at the current layout instead of
                        // applying a frame condition that belonged to the released display.
                        w.canvasRevision++;w.canvasCommits.clear();w.requestedCanvas=null;
                        w.cover.showStatus("正在接续");
                        resizeSurface(w,false,presentation.workspaceFullscreen());
                        finishSplitPreview();
                    }
                    enqueueRetry(w,prioritize);
                });
            });
        }else enqueueRetry(w,prioritize);
    }
    private void enqueueRetry(AppWindow w,boolean prioritize){if(w.activeSurface==null||ending||w.removed||!w.available)return;
        if(w.load!=null)loads.cancel(w.load,SystemClock.uptimeMillis());w.failed=false;w.launchAuthorized=true;
        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,true));
        w.load=new LoadRequest(w,w.activeSurface);loads.add(w.load);if(prioritize)loads.prioritize(w.load);scheduleLoads();
    }
    private void dragWindow(AppWindow w,MotionEvent e,boolean resize){
        int action=e.getActionMasked();if(ending||resizing||!slots.primaryCard(w.id))return;
        if(action==MotionEvent.ACTION_DOWN){if(!slots.card(w.id).effectiveFreeform())return;select(w);w.cancelTouch();movingWindow=w;dragOriginal=slots.card(w.id).placements.get(w.windowId);dragX=e.getRawX();dragY=e.getRawY();return;}
        if(movingWindow!=w||dragOriginal==null)return;
        if(action==MotionEvent.ACTION_MOVE){StageLayout.Bounds area=target(0);float dx=(e.getRawX()-dragX)/area.width(),dy=(e.getRawY()-dragY)/area.height();
            slots.place(w.id,resize?WindowPlacement.bounded(dragOriginal.x,dragOriginal.y,dragOriginal.width+dx,dragOriginal.height+dy):WindowPlacement.bounded(dragOriginal.x+dx,dragOriginal.y+dy,dragOriginal.width,dragOriginal.height));
            StageLayout.Bounds to=windowTarget(w);w.x.snap(to.left);w.y.snap(to.top);w.width.snap(to.width());w.height.snap(to.height());applyFrame();}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            if(action==MotionEvent.ACTION_CANCEL)slots.place(w.id,dragOriginal);
            else if(!resize){int[] origin=new int[2];scene.getLocationOnScreen(origin);float x=e.getRawX()-origin[0],y=e.getRawY()-origin[1];
                if(inRailArea(x,y)){
                    AppWindow destination=null;for(AppWindow candidate:windows)if(!slots.primaryCard(candidate.id)){StageLayout.Bounds b=visualTarget(slots.slotOf(candidate.id));if(railCardHit(b,x,y)){destination=candidate;break;}}
                    if(destination!=null)slots.moveMember(w.id,destination.id);else slots.detach(w.id);layoutDirty=true;
                }}
            movingWindow=null;dragOriginal=null;if(resize||layoutDirty){layoutDirty=true;relayout(true);}arrange(true);syncSystemGestureExclusion();changed();focusCurrent();
        }
    }
    private void cycleWindow(boolean reverse){
        if(windows.isEmpty())return;int index=Math.max(0,windows.indexOf(inputTarget()));int next=(index+(reverse?-1:1)+windows.size())%windows.size();select(windows.get(next),()->arrange(true));
    }
    private void showShortcuts(){
        ShortcutsPanel.show(this,touchGesturesEnabled,()->{touchGesturesEnabled=!touchGesturesEnabled;saveMenuPreferences();},this::showWorkbenchDialog);
    }
    private boolean dispatchHostKey(KeyEvent event){
        // In-window menus can receive a modifier UP without a focus change.
        keyboard.discardPending();
        return super.dispatchKeyEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(ending||switchingDefinition){keyboard.discardPending();return true;}
        if(keyboard.commandRelease(e))return true;
        if(activeDialog!=null&&activeDialog.isShowing()||externalPicker)return dispatchHostKey(e);
        int key=e.getKeyCode();
        if(railRadialMenu!=null&&railRadialMenu.isShowing()){
            if(key==KeyEvent.KEYCODE_ESCAPE&&e.getAction()==KeyEvent.ACTION_DOWN){
                keyboard.commandDown(e);railRadialMenu.dismiss();return true;
            }
            dispatchHostKey(e);return true;
        }
        if(dockPopover!=null&&dockPopover.isShowing()){
            if(key==KeyEvent.KEYCODE_ESCAPE&&e.getAction()==KeyEvent.ACTION_DOWN){
                keyboard.commandDown(e);dockPopover.dismiss();return true;
            }
            dispatchHostKey(e);return true;
        }
        if(dock!=null&&dock.hasFocus()&&(key==KeyEvent.KEYCODE_MENU||key==KeyEvent.KEYCODE_F10&&e.isShiftPressed())){
            return dispatchHostKey(e);
        }
        boolean command=e.isAltPressed()&&(e.getKeyCode()==KeyEvent.KEYCODE_TAB||e.isCtrlPressed()&&(e.getKeyCode()==KeyEvent.KEYCODE_D||e.getKeyCode()==KeyEvent.KEYCODE_R||e.getKeyCode()==KeyEvent.KEYCODE_N));
        if(command){if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){keyboard.commandDown(e);keyboard.release(service,session);switch(e.getKeyCode()){
            case KeyEvent.KEYCODE_TAB:cycleWindow(e.isShiftPressed());break;
            case KeyEvent.KEYCODE_D:
                if(parallelMode())setParallelControlsVisible(!presentation.parallelControlsVisible());
                else updateOptions(draft.snapshot().options.visible(!draft.snapshot().options.dockVisible));
                break;
            case KeyEvent.KEYCODE_R:
                if(!parallelMode())setRailHidden(!railHidden());
                break;
            case KeyEvent.KEYCODE_N:pickApp();break;}}return true;}
        View focusedView=getCurrentFocus();
        if(parallelDividers!=null&&parallelDividers.handlesKey(focusedView,e.getKeyCode()))return dispatchHostKey(e);
        if((sideActions!=null&&sideActions.hasFocus()||parallelMode()&&(parallelTools.hasFocus()||dock.hasFocus()))
                &&(e.getKeyCode()==KeyEvent.KEYCODE_DPAD_CENTER||e.getKeyCode()==KeyEvent.KEYCODE_ENTER||e.getKeyCode()==KeyEvent.KEYCODE_SPACE))return dispatchHostKey(e);
        AppWindow w=inputTarget();if(w!=null&&w.ready&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&InputPolicy.allowedKey(e.getKeyCode())&&service!=null){
            if(keyboard.forward(service,session,w.display,e))return true;
        }
        return dispatchHostKey(e);
    }
    private boolean genericMotion(AppWindow w,MotionEvent e){
        if(ending||switchingDefinition||!w.ready||w.removed||w.closing||w.inputResize!=null||w.fullscreenPreview!=null||stageSurfaceBlocksInput(w)||railNeedsResume(w)||service==null)return false;
        if(parallelMode()?parallelTile(w)<0:!slots.primaryCard(w.id))return false;
        MotionEvent mapped=w.cropApplied?obtainUncroppedMotionEvent(w,e):null;
        try{service.liveTouch(w.display,mapped!=null?mapped:e,session);return true;}
        catch(Exception error){return false;}
        finally{if(mapped!=null)mapped.recycle();}
    }

    private void configurationFailed(String message){
        if(ending||isFinishing()||isDestroyed())return;
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();leave();
    }
    private void applyLoadedMenuPreferences(MenuPreferences preferences){
        lastQueuedMenuPreferences=preferences;
        railActivity.setKeepActive(preferences.railKeepActive);
        railActivity.setInteractive(preferences.parallelMode);
        presentation.setParallelMode(preferences.parallelMode);
        presentation.setParallelMenusPinned(preferences.parallelMenusPinned);
        presentation.setWorkspaceFullscreen(preferences.workspaceFullscreen);
        fullscreenMotion.snap(preferences.workspaceFullscreen);
        touchGesturesEnabled=preferences.touchGesturesEnabled;
        screenOnMode=preferences.screenOnMode;
        powerOverlayEnabled=preferences.powerOverlay;
        applyCanvasBudgetMode(preferences.unlimitedCanvasBudget);
        menuSlots=preferences.slots;
        boolean nowSideVisible=StageMenuCustomization.isSideSecondaryVisible(menuSlots.phoneSideAction,Build.VERSION.SDK_INT);
        if(nowSideVisible!=sideSecondaryActionVisible){
            sideSecondaryActionVisible=nowSideVisible;
            geometry=null;normalCanvasGeometry=null;fullscreenCanvasGeometry=null;
        }
        parallelTools.restore(preferences.dockPosition);
        syncKeepScreenOn();
        syncPowerOverlay();
        syncSideSecondaryAction();
        schedulePower(true);
        configureFullscreenWindow();
        if(!windows.isEmpty())enqueueDeferredWindows();
        updateStageControls();
        refreshDock();
    }
    private void applyCanvasBudgetMode(boolean unlimitedCanvasBudget){
        unlimitedCanvasBudgetEnabled=unlimitedCanvasBudget;
        canvasBudget=new CanvasBudget(unlimitedCanvasBudget?CanvasBudget.UNLIMITED_BUDGET:CanvasBudget.SESSION_PIXEL_BUDGET);
        for(AppWindow w:windows){w.qualityChosen=false;w.plannedBufferEdge=0;w.canvasStale=true;}
        layoutDirty=true;
    }
    /** Switch between the default 40MP session budget and unlimited native-pixel canvases. */
    private void toggleCanvasBudget(){
        boolean next=!unlimitedCanvasBudgetEnabled;
        applyCanvasBudgetMode(next);
        saveMenuPreferences();
        try{relayout(true);}catch(RuntimeException ignored){}
        notice(next?"已开启无预算限制：所有窗口按原生像素分配，内存占用更高":"已恢复 40MP 画布预算：超预算的新窗口回退到 1920 画布");
    }
    private void saveMenuPreferences(){
        if(draft==null)return;
        MenuPreferences snapshot=new MenuPreferences(
                railActivity.keepActive(),
                presentation.workspaceFullscreen(),
                parallelMode(),
                touchGesturesEnabled,
                screenOnMode,
                powerOverlayEnabled,parallelTools.position(),presentation.parallelMenusPinned(),menuSlots,unlimitedCanvasBudgetEnabled);
        if(snapshot.equals(lastQueuedMenuPreferences))return;
        lastQueuedMenuPreferences=snapshot;
        persistence.setMenuPreferences(snapshot,library->{},this::saveMenuPreferencesFailed);
    }
    private void saveMenuPreferencesFailed(String message){
        lastQueuedMenuPreferences=null;
        saveFailed(message);
    }
    private void applyLoadedParallelLayouts(cn.paperfly.workbench.model.ParallelLayoutPreferences layouts){
        pendingJointParallelCommit=false;
        lastQueuedParallelLayouts=layouts;
        presentation.restoreParallelLayouts(layouts);
    }
    private void saveParallelLayouts(){
        if(draft==null)return;
        if(pendingJointParallelCommit&&started){saveCurrentAndParallelLayouts();return;}
        cn.paperfly.workbench.model.ParallelLayoutPreferences snapshot=presentation.parallelLayoutPreferences();
        if(snapshot.equals(lastQueuedParallelLayouts))return;
        lastQueuedParallelLayouts=snapshot;
        persistence.setParallelLayouts(snapshot,library->{},this::saveParallelLayoutsFailed);
    }
    private void saveCurrentAndParallelLayouts(){
        if(draft==null||!started){
            saveParallelLayouts();
            return;
        }
        WorkspaceDefinition currentSnapshot=draft.snapshot();
        cn.paperfly.workbench.model.ParallelLayoutPreferences layoutsSnapshot=presentation.parallelLayoutPreferences();
        if(currentSnapshot==lastQueuedDraft&&layoutsSnapshot.equals(lastQueuedParallelLayouts))return;
        lastQueuedDraft=currentSnapshot;
        lastQueuedParallelLayouts=layoutsSnapshot;
        persistence.saveCurrentAndParallelLayouts(currentSnapshot,layoutsSnapshot,library->{
            if(currentSnapshot==lastQueuedDraft&&layoutsSnapshot.equals(lastQueuedParallelLayouts)){
                pendingJointParallelCommit=false;
            }
        },this::saveJointParallelLayoutsFailed);
    }
    private void saveJointParallelLayoutsFailed(String message){
        pendingJointParallelCommit=true;
        lastQueuedParallelLayouts=null;
        saveFailed(message);
    }
    private void saveParallelLayoutsFailed(String message){
        lastQueuedParallelLayouts=null;
        saveFailed(message);
    }
    private void saveFailed(String message){
        lastQueuedDraft=null;
        if(ending||isFinishing()||isDestroyed()||saveErrorShown)return;
        saveErrorShown=true;Toast.makeText(this,message,Toast.LENGTH_LONG).show();
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp){TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(Color.rgb(232,241,242));t.setGravity(Gravity.CENTER_VERTICAL);return t;}
}
