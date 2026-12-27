package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputEvent;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Helper-owned displays feed app-owned Surfaces directly. No screenshots or video encoding. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LiveWindowEngine {
    private final Context context;
    private final int ownerUid;
    private final int ownerUser;
    private final Map<Integer, Window> windows = new java.util.concurrent.ConcurrentHashMap<>();
    private Object inputManager;
    private Method inject, setDisplay;
    private MethodHandle injectHandle, setDisplayHandle;
    private volatile Method cachedMirrorDisplayMethod;
    private volatile Method cachedSetCornerRadiusMethod;
    private volatile Constructor<SurfaceControl> cachedSurfaceControlCtor;
    private volatile boolean mirrorMethodsResolved;
    private int host = -1;
    private volatile int focusedDisplay = -1;
    private int focusGeneration;
    private long focusRequestGeneration;
    private volatile boolean stagePresented = true;
    /** Last time the user interacted with the stage; gates the escaped-task watchdog. */
    private volatile long lastStageActiveAt;
    private volatile boolean imeOnPhone, externalStage;
    private final RecentTaskAccess recentTasks;
    private final CloneApplications cloneApps;
    private final LivePower power;
    private final LiveInputSync inputSync = new LiveInputSync();
    private final LiveTouchTracker touchTracker = new LiveTouchTracker();
    private LiveScrollMirror scrollMirror;
    private final LiveTaskOrientationWatcher orientationWatcher = new LiveTaskOrientationWatcher();
    private final LiveSecureWindowWatcher secureWindowWatcher = new LiveSecureWindowWatcher();
    private volatile Object cachedWindowManager;
    private final java.util.concurrent.ScheduledExecutorService recoveryScheduler =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "WorkbenchEmptyRecovery");
                t.setDaemon(true);
                return t;
            });
    private final Object appLockWatchLock = new Object();
    private final Object handoffLock = new Object();
    private final java.util.concurrent.ConcurrentHashMap<Integer, PendingExternalActivation> pendingExternalActivations =
            new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean backgroundHandoffInFlight;
    private volatile long handoffEpoch;
    private java.util.concurrent.ScheduledFuture<?> appLockWatchFuture;
    private final AppLockPolicy.UnlockResult appLockResult = new AppLockPolicy.UnlockResult();
    private static final class PendingExternalActivation {
        volatile ExternalTaskActivationPolicy.EventKind kind;
        PendingExternalActivation(ExternalTaskActivationPolicy.EventKind kind) { this.kind = kind; }
        void merge(ExternalTaskActivationPolicy.EventKind next) {
            if (next == ExternalTaskActivationPolicy.EventKind.ACTIVITY_RESTART
                    || (next == ExternalTaskActivationPolicy.EventKind.MOVED_TO_FRONT
                            && kind == ExternalTaskActivationPolicy.EventKind.DISPLAY_CHANGED)) {
                kind = next;
            }
        }
    }
    private static final class Window implements LiveWindowActivity.Window {
        volatile VirtualDisplay display;
        LiveCanvasArea area;
        Surface surface;
        final String component;
        final int user;
        final java.util.Set<Object> inputTokens=java.util.concurrent.ConcurrentHashMap.newKeySet();
        final EmptyDisplayRecovery.State recovery = new EmptyDisplayRecovery.State();
        java.util.concurrent.ScheduledFuture<?>[] recoveryChecks;
        String windowId;
        int width,height,density;
        int taskId = -1;
        Object taskToken;
        TaskHandoff.Task physicalHandoff;
        volatile boolean physicalHandoffInProgress;
        boolean restoringPhysicalRoot;
        volatile long lastSelfMutationUptimeMs;
        volatile long lastActivationNotifyUptimeMs;
        volatile Object appliedInsetToken;
        volatile int appliedInsetWidth;
        volatile int appliedInsetTop;
        final AppOrientationPolicy.TaskTracker orientationTracker = new AppOrientationPolicy.TaskTracker();
        volatile boolean surfaceAttached = true;
        volatile boolean restorePending;
        volatile boolean displaySecure;
        boolean reusedTask, frameRecoveryRequested, ignoreSizeRestrictions;
        volatile LiveImePolicy imePolicy = LiveImePolicy.SYSTEM;
        volatile boolean active=true;
        volatile long escapeDetectedAt;
        volatile String escapeDiag;
        Window(VirtualDisplay d, Surface s, String c,int w,int h,int dpi,int user) {
            display=d; surface=s; component=c; width=w; height=h; density=dpi; this.user=user;
            displaySecure=LiveDisplay.isSecure(d);
            lastSelfMutationUptimeMs=SystemClock.uptimeMillis();
        }
        void recordSelfMutation(long nowMs) {
            if (nowMs > lastSelfMutationUptimeMs) lastSelfMutationUptimeMs = nowMs;
        }
        @Override public int displayId(){return display.getDisplay().getDisplayId();}
        @Override public int userId(){return user;}
        @Override public boolean matchesRememberedTask(LiveWindowActivity.Task task) {
            return surfaceAttached && !restorePending && taskId == task.id
                    && taskToken != null && taskToken.equals(task.token);
        }
        @Override public boolean isActive(){return active;}
        boolean hasUsableSurface() {
            return surfaceAttached && surface != null && surface.isValid();
        }
        @Override public void setActive(boolean value){active=value;}
        @Override public java.util.Set<Object> inputTokens(){return inputTokens;}
        synchronized boolean matchesAppliedTopInset(Object token, int w, int top) {
            return appliedInsetToken != null
                    && appliedInsetToken.equals(token)
                    && appliedInsetWidth == w
                    && appliedInsetTop == top
                    && LiveTaskTransaction.hasTrackedTopInset(token);
        }
        synchronized void recordAppliedTopInset(Object token, int w, int top) {
            appliedInsetToken = token;
            appliedInsetWidth = w;
            appliedInsetTop = top;
        }
        synchronized Object consumeAppliedTopInsetToken() {
            Object token = appliedInsetToken;
            appliedInsetToken = null;
            appliedInsetWidth = 0;
            appliedInsetTop = 0;
            return token;
        }
    }
    LiveWindowEngine(Context context,RecentTaskAccess recentTasks,int ownerUid) {
        this.context=context;this.recentTasks=recentTasks;this.ownerUid=ownerUid;
        ownerUser=ownerUid / 100000;power=LivePower.create(context);
        cloneApps = new CloneApplications(context, ownerUser);
        orientationWatcher.setActivationListener(this::onTrackedTaskEvent);
        recoveryScheduler.scheduleWithFixedDelay(this::watchEscapedTasks, 2000, 250,
                java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private volatile IStageSession playerSession;

    void setPlayerSession(IStageSession session) {
        playerSession = session;
    }

    void setScreenOnListener(java.util.function.Consumer<int[]> listener) {
        secureWindowWatcher.setScreenOnListener(listener);
    }

    Bundle open(String value, Surface surface, int width, int height, int density, int hostTask) {
        return openInstance(new cn.paperfly.workbench.model.AppTarget(value).id,value,surface,width,height,density,hostTask);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask){
        return openInstance(windowId,value,surface,width,height,density,hostTask,LiveCanvasArea.BUFFER_EDGE);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,int bufferEdge){
        return openInstance(windowId,value,surface,width,height,density,hostTask,bufferEdge,ownerUser);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,int bufferEdge,int targetUser){
        ComponentName parsed = value == null ? null : ComponentName.unflattenFromString(value);
        boolean defaultIgnore = parsed != null && LiveCanvasPolicy.ignoreActivitySizeRestrictions(
                Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT, parsed.getPackageName());
        return openInstance(windowId,value,surface,width,height,density,hostTask,bufferEdge,targetUser,defaultIgnore,0f);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,
            int bufferEdge,int targetUser,boolean ignoreSizeRestrictions,float outputHz){
        Bundle result = new Bundle();
        VirtualDisplay display = null;
        LiveCanvasArea area = null;
        boolean watchingLaunch = false;
        try {
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            if (surface == null || !surface.isValid() || !CanvasSize.validLiveBounds(width, height)
                    || density < 100 || density > 640)
                throw new IllegalArgumentException("窗口画面参数无效");
            if(targetUser!=ownerUser&&!cloneApps.isCloneUser(targetUser))throw new SecurityException("目标用户不是本机分身");
            cn.paperfly.workbench.model.AppTarget target=new cn.paperfly.workbench.model.AppTarget(windowId,value,targetUser);
            boolean additional=target.additionalInstance();
            ComponentName component = ComponentName.unflattenFromString(value);
            if (component == null || TaskTerminationPolicy.isProtectedWorkbenchPackage(component.getPackageName()))
                throw new IllegalArgumentException("应用无效");
            ActivityInfo info = targetUser==ownerUser?AppLaunchEntries.find(context.getPackageManager(),component):cloneApps.find(component,targetUser);
            if (info == null) throw new SecurityException("此应用入口不可用");
            if(additional&&!InstancePolicy.supports(info.launchMode))throw new IllegalArgumentException("此应用不支持独立多窗口");
            for(Window window:windows.values())if(windowId.equals(window.windowId))throw new IllegalArgumentException("窗口已在工作台中");
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> beforeLaunch = tasks.roots();
            boolean hostFound = false;
            for (LiveTaskCompat.Root task : beforeLaunch) {
                if (isVisibleHost(task, hostTask)) hostFound = true;
            }
            if (!hostFound || (host >= 0 && host != hostTask)) throw new SecurityException("工作台任务已变化");
            host = hostTask;
            synchronized (appLockWatchLock) {
                appLockResult.opening(windowId);
            }
            watchingLaunch = true;
            ensureWindowWatchers();
            Map<Integer, LiveTaskCompat.Root> priorTasks = new java.util.HashMap<>();
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            if (additional) for (LiveTaskCompat.Root task : beforeLaunch) {
                Window previous = windows.get(task.displayId);
                if (previous != null && previous.user == task.userId && (!requireToken || task.token != null)) priorTasks.put(task.id, task);
            }
            int flags = virtualDisplayFlagsForDevice();
            // No DESTROY_CONTENT_ON_REMOVAL: Android returns tasks to the physical display on release/death.
            DisplayManager dm = context.getSystemService(DisplayManager.class);
            boolean effectiveIgnore = Build.VERSION.SDK_INT >= 36 && ignoreSizeRestrictions;
            LiveDisplay.Created createdDisplay = LiveDisplay.createResult(
                    dm, component.getPackageName(), width, height, density, surface, flags, effectiveIgnore, playerSession, outputHz);
            display = createdDisplay == null ? null : createdDisplay.display;
            boolean ignoreSizeApplied = createdDisplay != null && createdDisplay.ignoreSizeRestrictionsApplied;
            if (display == null) throw new IllegalStateException("系统未创建应用显示器");
            int id = display.getDisplay().getDisplayId();
            // Observe before launch: an app may set KEEP_SCREEN_ON in its very first window.
            secureWindowWatcher.trackDisplay(id);
            Object wm = windowManagerCached();
            // WindowManager lazily creates DisplayContent; establish it before creating our area.
            boolean trusted = LiveDisplay.isTrusted(display);
            LiveImePolicy imePolicy = LiveImePolicy.configure(trusted, imeOnPhone,
                    policy -> setDisplayImePolicy(wm, id, policy.value));
            if (bufferEdge != 0 && (bufferEdge < LiveCanvasArea.BUFFER_EDGE || bufferEdge > LiveCanvasArea.MAX_BUFFER_EDGE))
                throw new IllegalArgumentException("窗口缓冲参数无效");
            boolean stable = trusted && LiveCanvasPolicy.stableCanvasAllowed(Build.MANUFACTURER, Build.DEVICE,
                    Build.VERSION.SDK_INT, component.getPackageName());
            if (stable) {
                LiveCanvasArea.Creation creation = LiveCanvasArea.createResult(id, width, height, density, bufferEdge);
                area = creation.area;
                if (creation.highResolutionRejected)
                    throw new IllegalStateException("高分辨率稳定画布不可用");
            }
            if (area != null) display.resize(area.bufferEdge(), area.bufferEdge(), 160);
            // The stable buffer extends beyond the app viewport. Never put keys in its clipped area.
            if (area != null && imePolicy != LiveImePolicy.PHONE) {
                imePolicy = LiveImePolicy.PHONE;
                setDisplayImePolicy(wm, id, imePolicy.value);
            }
            long[] revealAtNanos = { 0L };
            int resumedTask = -1;
            if (!additional) {
                try {
                    resumedTask = recentTasks.resumeOnDisplay(component, targetUser, id, area, revealAtNanos);
                } catch (RecentTaskAccess.ActiveMultiWindowException | SecurityException hardReject) {
                    throw hardReject;
                } catch (Exception resumeError) {
                    if (LiveLaunchPolicy.isSecurityFailure(resumeError)) {
                        throw resumeError;
                    }
                    Log.w("WorkbenchLive", "RESUME_FALLBACK_COLD_LAUNCH pkg=" + component.getPackageName()
                            + " display=" + id + " reason=" + resumeError.getMessage(), resumeError);
                    revealAtNanos[0] = 0L;
                    if (!tasks.rootsOnDisplay(id).isEmpty()) {
                        throw resumeError;
                    }
                    resumedTask = -1;
                }
            }
            boolean retriedLauncher = false;
            boolean retryEligible = false;
            WorkbenchService.CommandResult initialLaunch = null;
            if (resumedTask < 0) {
                revealAtNanos[0] = System.nanoTime();
                initialLaunch = submitOnDisplay(tasks, AppLaunchEntries.component(info), targetUser, id, additional);
                retryEligible = initialLaunch != null && LiveLaunchPolicy.allowLauncherRetry(Build.MANUFACTURER,
                        component.getPackageName(), targetUser, additional)
                        && LiveLaunchPolicy.retryableStart(initialLaunch.exit, initialLaunch.output, initialLaunch.error);
                if (initialLaunch != null && !initialLaunch.ok() && !retryEligible) throw new IllegalStateException(initialLaunch.describe());
            }
            final int maxSettleAttempts = resumedTask >= 0
                    ? LiveLaunchPolicy.RESUMED_SETTLE_MAX_ATTEMPTS
                    : LiveLaunchPolicy.SETTLE_MAX_ATTEMPTS;
            final List<LiveTaskCompat.Root>[] lastRoots = new List[] { java.util.Collections.emptyList() };
            LiveLaunchPolicy.SettleBackend<Object> settle = new LiveLaunchPolicy.SettleBackend<Object>() {
                @Override public Object pollOnce() throws Exception {
                    List<LiveTaskCompat.Root> afterLaunch = tasks.roots();
                    lastRoots[0] = afterLaunch;
                    if (additional) {
                        // A launcher redirect must not steal a task from another owned window.
                        boolean stolen = false;
                        for (LiveTaskCompat.Root task : afterLaunch) {
                            LiveTaskCompat.Root previous = priorTasks.get(task.id);
                            if (previous == null || previous.displayId == task.displayId || previous.userId != task.userId
                                    || (requireToken && !previous.token.equals(task.token))) continue;
                            stolen = true;
                            if (task.displayId == id) tasks.moveRootToDisplay(task, previous.displayId);
                        }
                        if (stolen) {
                            result.putString("userMessage", "此应用无法保持两个独立窗口");
                            throw new IllegalStateException("Application redirected an existing owned task");
                        }
                    }
                    LiveTaskCompat.Root matched = null;
                    for (LiveTaskCompat.Root task : afterLaunch) {
                        if (task.displayId == id && task.userId == targetUser && task.baseActivity != null
                                && task.baseActivity.getPackageName().equals(component.getPackageName())) {
                            matched = task;
                        }
                    }
                    if (matched != null) {
                        if (matched.topActivity != null && AppLockPolicy.isAppLockActivity(
                                matched.topActivity.getPackageName(), matched.topActivity.getClassName())) {
                            return new AppLockPolicy.Intercept(matched.id, id, true,
                                    matched.topActivity.flattenToString());
                        }
                        return matched;
                    }
                    AppLockPolicy.Intercept intercept = AppLockPolicy.findIntercept(
                            id, component.getPackageName(), targetUser, hostTask, appLockSnapshots(afterLaunch));
                    if (intercept != null) return intercept;
                    return null;
                }

                @Override public void sleep(long millis) {
                    SystemClock.sleep(millis);
                }
            };
            Object settled = LiveLaunchPolicy.awaitRoot(settle, maxSettleAttempts, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
            // Retry a missing cold start without forcing fullscreen mode. Require an
            // empty target, no redirected/sibling task and the original host still visible.
            if (retryEligible && settled == null && stagePresented
                    && LiveLaunchPolicy.canRetryLauncher(component.getPackageName(), targetUser, id,
                            lastRoots[0].stream().anyMatch(root -> isVisibleHost(root, hostTask)),
                            launchRootSnapshots(lastRoots[0]))) {
                retriedLauncher = true;
                Log.i("WorkbenchLive", "LAUNCHER_RETRY pkg=" + component.getPackageName() + " display=" + id);
                revealAtNanos[0] = System.nanoTime();
                WorkbenchService.CommandResult retry = launchWithLauncherFlags(
                        AppLaunchEntries.component(info), targetUser, id);
                if (!retry.ok()) throw new IllegalStateException("桌面入口重试失败：" + retry.describe());
                settled = LiveLaunchPolicy.awaitRoot(settle, maxSettleAttempts, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
            } else if (settled == null && initialLaunch != null && !initialLaunch.ok()) {
                throw new IllegalStateException(initialLaunch.describe());
            }
            if (settled instanceof AppLockPolicy.Intercept) {
                AppLockPolicy.Intercept intercept = (AppLockPolicy.Intercept) settled;
                Log.i("WorkbenchLive", "APP_LOCK_INTERCEPT pkg=" + component.getPackageName()
                        + " user=" + targetUser + " display=" + id + " lockDisplay=" + intercept.displayId
                        + " lockTask=" + intercept.taskId + " cmp=" + intercept.component);
                if (intercept.onTargetDisplay) {
                    LiveTaskTermination.removeTask(intercept.taskId);
                }
                secureWindowWatcher.untrackDisplay(id);
                display.release();
                display = null;
                if (area != null) {
                    area.close();
                    area = null;
                }
                surface.release();
                surface = null;
                if (intercept.onTargetDisplay) {
                    launchOnPhysicalDisplay(AppLaunchEntries.component(info), targetUser);
                }
                startAppLockWatch(windowId, component.getPackageName(), targetUser, hostTask);
                result.putBoolean("success", false);
                result.putBoolean("appLockPending", true);
                result.putString("userMessage", "请在主屏解锁应用 · 解锁后将自动返回");
                result.putString("detail", "系统应用锁已转至主屏验证: " + intercept.component);
                return result;
            }
            LiveTaskCompat.Root found = (LiveTaskCompat.Root) settled;
            if (found == null) {
                String missing = describeMissingLaunch(
                        component.getPackageName(), targetUser, id, beforeLaunch, lastRoots[0]);
                Log.w("WorkbenchLive", "LAUNCH_MISSING pkg=" + component.getPackageName()
                        + " user=" + targetUser + " display=" + id + " reason=" + missing);
                throw new IllegalStateException((retriedLauncher ? "桌面入口重试后，" : "") + missing);
            }
            if (area != null && resumedTask < 0) area.attach(found.token);
            if (resumedTask >= 0 && found.id != resumedTask) throw new IllegalStateException("后台任务已变化，已撤销窗口");
            // HyperOS can keep a resumed task temporarily non-focusable and block IME binding.
            if (resumedTask >= 0 && LiveFocusPolicy.restoreTaskFocusability(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                recentTasks.restoreFocusability(found.token);
            }
            Window window = new Window(display, surface, value, width, height, density, targetUser);
            window.windowId = windowId;
            window.area = area;
            window.imePolicy = imePolicy;
            window.ignoreSizeRestrictions = ignoreSizeApplied && trusted && area == null;
            rememberTask(window, found);
            windows.put(id, window);
            syncWindowStatusBarInset(window, found);
            focusedDisplay = -1;
            result.putBoolean("success", true);
            result.putInt("bufferEdge",area==null?0:area.bufferEdge());
            if (imePolicy.phoneImeFailed(imeOnPhone)) result.putBoolean("phoneImeFailed", true);
            window.reusedTask = resumedTask >= 0;
            result.putBoolean("reusedTask",window.reusedTask);
            if (revealAtNanos[0] > 0L) result.putLong("frameAfterNanos", revealAtNanos[0]);
            result.putInt("displayId", id); result.putInt("taskId", found.id);
            result.putString("detail", "实时窗口 " + id + " · 任务 " + found.id
                    + (retriedLauncher ? " · 桌面入口重试成功" : ""));
            System.out.println("OPEN display="+id+" task="+found.id+" "+value);
        } catch (Exception | LinkageError e) {
            if (display != null){
                secureWindowWatcher.untrackDisplay(display.getDisplay().getDisplayId());
                // A failed launch may still have created a task. Hand it back behind the host
                // before releasing this newly-created display, using only its owned identity.
                if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                    try {
                        int id = display.getDisplay().getDisplayId();
                        LiveTaskHandoff.returnBehind(java.util.Collections.singletonMap(id, targetUser));
                    } catch (Exception | LinkageError cleanup) {
                        Log.w("WorkbenchLive", "Unable to hand off failed launch", cleanup);
                    }
                }
                display.release();
            }
            if(area!=null)area.close();
            if (surface != null) surface.release();
            Throwable cause=e; while(cause.getCause()!=null) cause=cause.getCause();
            String detail = cause.toString();
            result.putString("detail", detail);
            if (!result.containsKey("userMessage")) {
                result.putString("userMessage", LiveLaunchPolicy.userMessageForFailure(detail));
            }
            Log.e("WorkbenchLive", "Open failed", e);
            e.printStackTrace();
        } finally {
            // WorkbenchService serializes open/close/activation RPCs. Keep observing until the
            // launch has either published its window or finished cleanup (including app lock).
            if (watchingLaunch && !result.getBoolean("success")) unregisterIdleWindowWatchers();
        }
        return result;
    }

    private static int virtualDisplayFlagsForDevice() {
        // Do not set VIRTUAL_DISPLAY_FLAG_PRESENTATION: these displays host embedded
        // app windows rather than external presentations, and advertising presentation
        // causes SystemUI KeyguardDisplayManager to spawn secondary lockscreen clocks.
        int baseFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
        int flags = LiveDisplay.virtualDisplayFlags(DisplayManager.class, baseFlags);
        // On this ZUXOS build a public display leaves system window decorations
        // associated with a released display after the launcher reuses the task.
        if (LiveCanvasPolicy.lenovoY700Gen4OnApi36(Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT))
            flags &= ~DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
        return flags;
    }

    private boolean isHostRoot(LiveTaskCompat.Root root, int taskId) {
        return root.displayId == 0 && root.topActivity != null
                && SpatialDisplayPolicy.matchesStage(
                        taskId, ownerUser, BuildConfig.APPLICATION_ID, root.id, root.userId, true,
                        root.topActivity.getPackageName(), root.topActivity.getClassName());
    }

    private boolean isVisibleHost(LiveTaskCompat.Root root, int taskId) {
        return root.topActivity != null && SpatialDisplayPolicy.matchesStage(
                taskId, ownerUser, BuildConfig.APPLICATION_ID, root.id, root.userId, root.visible,
                root.topActivity.getPackageName(), root.topActivity.getClassName())
                && (root.displayId == 0 || (!windows.containsKey(root.displayId)
                && StageExternalDisplay.authorized(context, root.displayId)));
    }

    private static WorkbenchService.CommandResult launchWithLauncherFlags(ComponentName launcher, int user,
            int display) {
        // MAIN + LAUNCHER, NEW_TASK | RESET_TASK_IF_NEEDED, with windowing left to the
        // owned display. Never start on the desktop or bring the host back to front.
        // The caller already waits for and verifies the root. Do not block the service
        // for another full -W timeout after the first launch attempt.
        return WorkbenchService.runWithTimeout(3,
                "/system/bin/am", "start", "--user", Integer.toString(user),
                "--display", Integer.toString(display), "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", "0x10200000");
    }

    private enum LaunchCompletion { SUBMITTED, WAITED }

    private LaunchCompletion launchOnDisplay(LiveTaskCompat tasks, ComponentName launcher,
            int user, int display, boolean additional) throws ReflectiveOperationException {
        WorkbenchService.CommandResult result = submitOnDisplay(tasks, launcher, user, display, additional);
        if (result == null) return LaunchCompletion.SUBMITTED;
        if (!result.ok()) throw new IllegalStateException(result.describe());
        return LaunchCompletion.WAITED;
    }

    // A direct OEM Binder submission has no am result and must not be dispatched a second time.
    private WorkbenchService.CommandResult submitOnDisplay(LiveTaskCompat tasks, ComponentName launcher,
            int user, int display, boolean additional) throws ReflectiveOperationException {
        CloneDirectLaunch.Target directRoute = CloneDirectLaunch.routeFor(
                Build.MANUFACTURER, Build.BRAND, ownerUser, user,
                () -> cloneApps.hasCloneOf(launcher.getPackageName()));
        if (directRoute != CloneDirectLaunch.Target.NONE) {
            if (CloneDirectLaunch.tryStart(() -> CloneDirectLaunch.submit(directRoute, tasks.manager(),
                    context.getPackageName(), launcher, user, display, additional))) {
                return null;
            }
            Log.w("WorkbenchLive", "OEM clone routing unavailable (" + directRoute + "), using am start");
        }
        return WorkbenchService.runWithTimeout(LiveLaunchPolicy.LAUNCH_TIMEOUT_SECONDS,
                "/system/bin/am", "start", "-W", "--user", Integer.toString(user),
                "--display", Integer.toString(display), "--windowingMode", "1", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", additional ? "0x18000000" : "0x10000000");
    }

    // Unlike am start -W, ZUI submission can return before the root is observable. Keep the
    // entire snapshot for handoff validation and do not hold the engine monitor while waiting.
    private static List<LiveTaskCompat.Root> restoredRoots(LaunchCompletion completion, LiveTaskCompat tasks,
            int display, int user, String packageName, java.util.Set<Integer> priorIds) throws Exception {
        if (completion == LaunchCompletion.WAITED) return tasks.rootsOnDisplay(display);
        boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
        List<LiveTaskCompat.Root> found = LiveLaunchPolicy.awaitRoot(
                new LiveLaunchPolicy.SettleBackend<List<LiveTaskCompat.Root>>() {
                    @Override public List<LiveTaskCompat.Root> pollOnce() throws Exception {
                        List<LiveTaskCompat.Root> roots = tasks.rootsOnDisplay(display);
                        for (LiveTaskCompat.Root task : roots) {
                            if (task.displayId == display && task.userId == user && task.baseActivity != null
                                    && packageName.equals(task.baseActivity.getPackageName())
                                    && (!requireToken || task.token != null)
                                    && (priorIds == null || !priorIds.contains(task.id))) return roots;
                        }
                        return null;
                    }

                    @Override public void sleep(long millis) { SystemClock.sleep(millis); }
                }, 4, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
        return found != null ? found : java.util.Collections.emptyList();
    }

    private static WorkbenchService.CommandResult launchOnPhysicalDisplay(ComponentName launcher, int user) {
        return WorkbenchService.runWithTimeout(5,
                "/system/bin/am", "start", "--user", Integer.toString(user),
                "--display", "0", "--windowingMode", "1", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", "0x10000000");
    }

    private void bringHostToFront(int hostTask) {
        if (hostTask >= 0) {
            try {
                Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
                if (am != null) {
                    am.getClass().getMethod("moveTaskToFront", int.class, int.class, Bundle.class)
                            .invoke(am, hostTask, 0, null);
                    return;
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "AM.moveTaskToFront failed hostTask=" + hostTask, error);
            }
        }
        WorkbenchService.runWithTimeout(5,
                "/system/bin/am", "start", "--user", Integer.toString(ownerUser),
                "--display", "0", "-n", BuildConfig.APPLICATION_ID + "/cn.paperfly.workbench.MainActivity");
    }

    private void reportAppLockResult(Bundle result) {
        synchronized (appLockWatchLock) {
            String unlockedId = appLockResult.forResume();
            if (unlockedId != null) result.putString("appLockUnlockedWindowId", unlockedId);
        }
    }

    private static List<AppLockPolicy.RootSnapshot> appLockSnapshots(List<LiveTaskCompat.Root> roots) {
        List<AppLockPolicy.RootSnapshot> snapshots = new ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            snapshots.add(new AppLockPolicy.RootSnapshot(
                    root.id,
                    root.displayId,
                    root.userId,
                    root.visible,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.baseActivity == null ? null : root.baseActivity.getClassName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getClassName()));
        }
        return snapshots;
    }

    private void cancelAppLockWatch() {
        synchronized (appLockWatchLock) {
            if (appLockWatchFuture != null) {
                appLockWatchFuture.cancel(false);
                appLockWatchFuture = null;
            }
            appLockResult.clear();
        }
    }

    private void startAppLockWatch(String windowId, String packageName, int targetUser, int hostTask) {
        cancelAppLockWatch();
        final long startMs = SystemClock.uptimeMillis();
        final boolean[] sawLock = { false };
        final int[] consecutiveHost = { 0 };
        final int[] consecutiveAway = { 0 };
        final java.util.concurrent.ScheduledFuture<?>[] holder = new java.util.concurrent.ScheduledFuture<?>[1];
        Runnable tick = () -> {
            long elapsed = SystemClock.uptimeMillis() - startMs;
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                List<AppLockPolicy.RootSnapshot> snapshots = appLockSnapshots(tasks.rootsOnDisplay(0));
                boolean lockNow = AppLockPolicy.isAppLockVisibleOnPrimary(hostTask, snapshots);
                if (lockNow) {
                    sawLock[0] = true;
                    consecutiveHost[0] = 0;
                    consecutiveAway[0] = 0;
                } else {
                    boolean hostNow = false;
                    boolean targetNow = false;
                    for (AppLockPolicy.RootSnapshot s : snapshots) {
                        if (s.displayId != 0 || !s.visible) continue;
                        if (s.taskId == hostTask) hostNow = true;
                        if (s.userId == targetUser && packageName.equals(s.basePackage)) targetNow = true;
                    }
                    if (!targetNow) {
                        if (hostNow) {
                            consecutiveHost[0]++;
                            consecutiveAway[0] = 0;
                        } else {
                            consecutiveAway[0]++;
                            consecutiveHost[0] = 0;
                        }
                    }
                }
                AppLockPolicy.WaitState state = AppLockPolicy.evaluateUnlockWait(
                        packageName, targetUser, hostTask, snapshots,
                        sawLock[0], consecutiveHost[0], consecutiveAway[0], elapsed);
                if (state == AppLockPolicy.WaitState.STILL_WAITING) return;
                synchronized (appLockWatchLock) {
                    if (appLockWatchFuture != holder[0]) return;
                    appLockWatchFuture.cancel(false);
                    appLockWatchFuture = null;
                    if (state == AppLockPolicy.WaitState.UNLOCKED) appLockResult.record(windowId);
                }
                if (state == AppLockPolicy.WaitState.UNLOCKED) {
                    Log.i("WorkbenchLive", "APP_LOCK_UNLOCKED pkg=" + packageName
                            + " user=" + targetUser + " window=" + windowId + " elapsedMs=" + elapsed);
                    bringHostToFront(hostTask);
                } else {
                    Log.i("WorkbenchLive", "APP_LOCK_WAIT_END state=" + state + " pkg=" + packageName
                            + " user=" + targetUser + " elapsedMs=" + elapsed);
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "App-lock unlock watch error", error);
                if (elapsed >= AppLockPolicy.UNLOCK_TIMEOUT_MS) {
                    synchronized (appLockWatchLock) {
                        if (appLockWatchFuture == holder[0]) {
                            appLockWatchFuture.cancel(false);
                            appLockWatchFuture = null;
                        }
                    }
                }
            }
        };
        synchronized (appLockWatchLock) {
            holder[0] = recoveryScheduler.scheduleWithFixedDelay(
                    tick, AppLockPolicy.UNLOCK_POLL_INTERVAL_MS,
                    AppLockPolicy.UNLOCK_POLL_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            appLockWatchFuture = holder[0];
        }
    }

    private static String describeMissingLaunch(String packageName, int targetUser, int targetDisplay,
                                                List<LiveTaskCompat.Root> beforeRoots,
                                                List<LiveTaskCompat.Root> afterRoots) {
        return LiveLaunchPolicy.describeMissingTask(
                packageName, targetUser, targetDisplay,
                launchRootSnapshots(beforeRoots), launchRootSnapshots(afterRoots));
    }

    private static List<LiveLaunchPolicy.RootSnapshot> launchRootSnapshots(List<LiveTaskCompat.Root> roots) {
        if (roots == null) return null;
        List<LiveLaunchPolicy.RootSnapshot> snapshots = new java.util.ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            snapshots.add(new LiveLaunchPolicy.RootSnapshot(
                    root.id,
                    root.displayId,
                    root.userId,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.visible,
                    false));
        }
        return snapshots;
    }

    private Object windowManagerCached() {
        Object wm = cachedWindowManager;
        if (wm == null) {
            wm = windowManager();
            if (wm != null) cachedWindowManager = wm;
        }
        return wm;
    }

    static Object windowManager() {
        try {
            android.os.IBinder windowBinder = (android.os.IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "window");
            if (windowBinder == null) return null;
            return Class.forName("android.view.IWindowManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class).invoke(null, windowBinder);
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.w("WorkbenchLive", "WindowManager service unavailable", unavailable);
            return null;
        }
    }

    // WorkbenchService serializes these transitions with opens, resizes and display release.
    void resetImePreference() {
        imeOnPhone = externalStage = false;
    }

    boolean canRequestExternalMode() { return stagePresented && externalStage; }

    boolean staleWindowIme(int id) {
        synchronized (this) {
            Window window = windows.get(id);
            if (!externalStage || !imeOnPhone || window == null || !canPresentInput(id) || !window.active
                    || window.imePolicy != LiveImePolicy.PHONE) return false;
        }
        return Boolean.TRUE.equals(LiveActivityLayout.readImeVisibility(windowManagerCached(), id));
    }

    int setImeRoute(boolean extended, boolean enabled) {
        externalStage = extended;
        imeOnPhone = enabled;
        int result = 0;
        for (Window window : windows.values()) {
            Object wm = windowManagerCached();
            int id = window.displayId();
            LiveImePolicy route = window.imePolicy;
            // A ROM can accept the setter and silently retain its own policy, or reset it
            // after a display reconfiguration. Re-read only on a route request, never per tap.
            int actual = route == LiveImePolicy.SYSTEM || window.area != null ? -1 : readDisplayImePolicy(wm, id);
            route = route.observed(actual);
            if (route != window.imePolicy) {
                window.imePolicy = route;
                result |= LiveImePolicy.CHANGED;
            }
            result |= route.change(window.area != null, enabled, actual, next -> {
                if (!setDisplayImePolicy(wm, id, next.value)) return false;
                window.imePolicy = next;
                return true;
            });
            if (window.imePolicy.systemManaged(enabled)) result |= LiveImePolicy.SYSTEM_MANAGED;
        }
        return result;
    }

    private static int readDisplayImePolicy(Object wm, int displayId) {
        if (wm == null || PlatformCapabilities.usesLegacyImeBooleanPolicy(Build.VERSION.SDK_INT)) return -1;
        try {
            return (int) wm.getClass().getMethod("getDisplayImePolicy", int.class).invoke(wm, displayId);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return -1;
        }
    }

    private static boolean setDisplayImePolicy(Object wm, int displayId, int policy) {
        if (wm == null) return false;
        try {
            if (PlatformCapabilities.usesLegacyImeBooleanPolicy(Build.VERSION.SDK_INT)) {
                wm.getClass().getMethod("setShouldShowIme", int.class, boolean.class)
                        .invoke(wm, displayId, policy == LiveImePolicy.LOCAL.value);
            } else {
                wm.getClass().getMethod("setDisplayImePolicy", int.class, int.class).invoke(wm, displayId, policy);
                int applied = readDisplayImePolicy(wm, displayId);
                if (applied >= 0 && applied != policy) return false;
            }
            return true;
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.w("WorkbenchLive", "Display IME policy unavailable display=" + displayId + " policy=" + policy, unavailable);
            return false;
        }
    }

    Bundle activityLayout(int id) {
        final String component;
        final int user, width, height, density, imeDisplayId, windowCount, probeFocusGeneration;
        final boolean displaySecure, focusedAtProbeStart;
        final Window snapshotWindow;
        synchronized (this) {
            Window window = windows.get(id);
            if (window == null || !stagePresented || !window.active || !window.surfaceAttached || window.restorePending)
                return new Bundle();
            snapshotWindow = window;
            lastStageActiveAt = SystemClock.uptimeMillis();
            component = window.component;
            user = window.user;
            width = window.width;
            height = window.height;
            density = window.density;
            imeDisplayId = window.imePolicy.layoutDisplay(id, externalStage);
            windowCount = windows.size();
            displaySecure = window.displaySecure;
            focusedAtProbeStart = focusedDisplay == id;
            probeFocusGeneration = focusGeneration;
        }
        ComponentName expected = ComponentName.unflattenFromString(component);
        if (expected == null) return new Bundle();
        String packageName = expected.getPackageName();
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> onDisplay = tasks.rootsOnDisplay(id);
            if (windowCount > 1 && hasForeignRoot(snapshotWindow, packageName, onDisplay)) {
                Bundle handoff = handoffCrossAppLaunch(id, snapshotWindow, packageName, onDisplay, tasks);
                if (handoff != null) return handoff;
            }
            LiveTaskCompat.Root visible = null;
            for (LiveTaskCompat.Root task : onDisplay) {
                if (task.displayId != id || !task.visible) continue;
                // Another task can render in the margins, so only trust a single owned root.
                if (visible != null || task.userId != user) return new Bundle();
                visible = task;
            }
            if (visible == null || visible.baseActivity == null || visible.topActivity == null)
                return new Bundle();
            if (!packageName.equals(visible.baseActivity.getPackageName())) return new Bundle();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !visible.focused) {
                synchronized (this) {
                    if (LiveFocusPolicy.shouldInvalidateStaleFocus(
                            focusedAtProbeStart, probeFocusGeneration, focusGeneration,
                            focusedDisplay, id, windows.get(id) == snapshotWindow)) {
                        focusedDisplay = -1;
                        focusGeneration++;
                    }
                }
            }
            boolean sameTopPackage = packageName.equals(visible.topActivity.getPackageName());
            Bundle result = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sameTopPackage)
                    ? LiveActivityLayout.read(visible.taskInfo(), visible.topActivity,
                            width, height, density)
                    : new Bundle();
            reportRequestedOrientation(result, snapshotWindow, visible, sameTopPackage);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Object wm = cachedWindowManager;
                if (wm == null) {
                    wm = windowManager();
                    if (wm != null) cachedWindowManager = wm;
                }
                LiveActivityLayout.reportImeVisibility(result, wm, imeDisplayId);
            }
            reportSecureWindow(result, id, displaySecure, visible.topActivity);
            return result;
        } catch (Exception | LinkageError unavailable) {
            return new Bundle();
        }
    }

    private void reportSecureWindow(Bundle result, int id, boolean displaySecure, ComponentName topActivity) {
        if (displaySecure) {
            result.putInt("secureWindowKind", SecureWindowPolicy.KIND_NONE);
            return;
        }
        int kind = secureWindowWatcher.protectionKind(id);
        if (kind != SecureWindowPolicy.KIND_NONE || secureWindowWatcher.isActive()) {
            result.putInt("secureWindowKind", kind);
            if (kind != SecureWindowPolicy.KIND_NONE && topActivity != null && !result.containsKey("component")) {
                result.putString("component", topActivity.flattenToShortString());
            }
        }
    }

    private void reportRequestedOrientation(Bundle result, Window snapshotWindow,
                                            LiveTaskCompat.Root visible, boolean sameTopPackage) {
        String topComponent = visible.topActivity.flattenToShortString();
        int manifestOrientation = result.containsKey("manifestOrientation")
                ? result.getInt("manifestOrientation", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
                : LiveActivityLayout.readManifestOrientation(visible.taskInfo());
        LiveTaskOrientationWatcher.Record dynamic = orientationWatcher.latest(visible.id);
        int effectiveOrientation;
        synchronized (snapshotWindow.orientationTracker) {
            effectiveOrientation = snapshotWindow.orientationTracker.observe(
                    topComponent,
                    sameTopPackage,
                    manifestOrientation,
                    dynamic != null,
                    dynamic != null ? dynamic.orientation : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                    dynamic != null ? dynamic.sequence : 0L,
                    dynamic != null && dynamic.fromTaskLevel);
        }
        // The full layout report can be unavailable (notably before API 31).
        if (sameTopPackage && !result.containsKey("component")) result.putString("component", topComponent);
        result.putInt("requestedOrientation", effectiveOrientation);
    }

    private static boolean hasForeignRoot(Window source, String sourcePackage,
                                          List<LiveTaskCompat.Root> onDisplay) {
        for (LiveTaskCompat.Root task : onDisplay) {
            if (task.displayId != source.displayId() || task.baseActivity == null) continue;
            if (task.id == source.taskId) continue;
            if (task.userId == source.user && sourcePackage.equals(task.baseActivity.getPackageName())) continue;
            return true;
        }
        return false;
    }

    private Bundle handoffCrossAppLaunch(int sourceDisplayId, Window snapshotWindow,
                                         String sourcePackage, List<LiveTaskCompat.Root> onDisplay,
                                         LiveTaskCompat tasks) throws Exception {
        synchronized (handoffLock) {
            final List<CrossAppLaunchPolicy.WindowSnapshot> windowSnapshots;
            synchronized (this) {
                Window current = windows.get(sourceDisplayId);
                if (current != snapshotWindow || !stagePresented || !current.active
                        || !current.surfaceAttached || current.restorePending
                        || windows.size() <= 1 || !hasForeignRoot(current, sourcePackage, onDisplay)) {
                    return null;
                }
                windowSnapshots = snapshotWindows();
            }
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            List<LiveTaskCompat.Root> allRoots = tasks.roots();
            CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(
                    sourceDisplayId, windowSnapshots, snapshotRoots(allRoots), requireToken);
            if (plan == null) return null;
            final Window target;
            final ComponentName targetComponent;
            final LiveCanvasArea targetArea;
            final int targetUser;
            final boolean needsRestoreFocus;
            synchronized (this) {
                target = windows.get(plan.targetDisplayId);
                if (target == null || !stagePresented || !plan.targetWindowId.equals(target.windowId)
                        || !target.surfaceAttached || target.restorePending) {
                    return null;
                }
                targetComponent = ComponentName.unflattenFromString(target.component);
                if (targetComponent == null) return null;
                targetArea = target.area;
                targetUser = target.user;
                needsRestoreFocus = plan.targetWasPaused || !target.inputTokens.isEmpty();
            }
            boolean moved = recentTasks.moveTaskToOwnedDisplay(targetComponent, plan.taskId, plan.taskToken,
                    plan.sourceDisplayId, plan.targetDisplayId, targetArea, false, targetUser);
            if (!moved) return null;
            LiveTaskCompat.Root arrivedRoot = null;
            for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(plan.targetDisplayId)) {
                if (root.id == plan.taskId
                        && root.userId == targetUser
                        && root.baseActivity != null
                        && targetComponent.getPackageName().equals(root.baseActivity.getPackageName())
                        && (!requireToken || (plan.taskToken != null && plan.taskToken.equals(root.token)))) {
                    arrivedRoot = root;
                    break;
                }
            }
            if (needsRestoreFocus && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)
                    && plan.taskToken != null) {
                try { recentTasks.restoreFocusability(plan.taskToken); }
                catch (Exception | LinkageError ignored) {}
            }
            final String targetWindowId;
            synchronized (this) {
                if (windows.get(plan.targetDisplayId) != target) return null;
                if (arrivedRoot != null) rememberTask(target, arrivedRoot);
                if (needsRestoreFocus) target.active = true;
                if (power != null) power.focus(plan.targetDisplayId);
                if (focusedDisplay == sourceDisplayId || focusedDisplay == plan.targetDisplayId) {
                    focusedDisplay = -1;
                    focusGeneration++;
                }
                targetWindowId = target.windowId;
            }
            syncWindowStatusBarInset(target, arrivedRoot);
            Bundle result = new Bundle();
            result.putBoolean("handoff", true);
            result.putString("handoffWindowId", targetWindowId);
            result.putInt("handoffDisplayId", plan.targetDisplayId);
            result.putBoolean("handoffResumed", plan.targetWasPaused);
            result.putLong("handoffFrameAfterNanos", System.nanoTime());
            Log.i("WorkbenchLive", "CROSS_APP_HANDOFF from=" + sourceDisplayId
                    + " to=" + plan.targetDisplayId + " window=" + targetWindowId
                    + " task=" + plan.taskId + " resumed=" + plan.targetWasPaused);
            return result;
        }
    }

    private void reclaimDisplacedTasksBeforeResume(int[] displayIds) {
        if (displayIds == null || displayIds.length == 0 || !stagePresented) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<CrossAppLaunchPolicy.WindowSnapshot> windowSnapshots = null;
            List<CrossAppLaunchPolicy.RootSnapshot> rootSnapshots = null;
            for (int displayId : displayIds) {
                Window window = windows.get(displayId);
                if (window == null || !window.surfaceAttached || window.restorePending) continue;
                if (!tasks.rootsOnDisplay(displayId).isEmpty()) continue;
                if (windowSnapshots == null) {
                    windowSnapshots = snapshotWindows();
                    rootSnapshots = snapshotRoots(tasks.roots());
                }
                CrossAppLaunchPolicy.WindowSnapshot targetSnapshot = snapshotWindow(window);
                if (targetSnapshot == null) continue;
                boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
                CrossAppLaunchPolicy.RootSnapshot displaced = CrossAppLaunchPolicy.findDisplacedTask(
                        targetSnapshot, windowSnapshots, rootSnapshots, requireToken);
                if (displaced == null) continue;
                ComponentName component = ComponentName.unflattenFromString(window.component);
                if (component == null) continue;
                boolean moved = recentTasks.moveTaskToOwnedDisplay(component, displaced.taskId, displaced.token,
                        displaced.displayId, displayId, window.area, false, window.user);
                if (!moved) continue;
                LiveTaskCompat.Root arrivedRoot = null;
                for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(displayId)) {
                    if (root.id == displaced.taskId
                            && root.userId == window.user
                            && root.baseActivity != null
                            && component.getPackageName().equals(root.baseActivity.getPackageName())
                            && (!requireToken || (displaced.token != null && displaced.token.equals(root.token)))) {
                        rememberTask(window, root);
                        arrivedRoot = root;
                        break;
                    }
                }
                syncWindowStatusBarInset(window, arrivedRoot);
                if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT) && displaced.token != null) {
                    try { recentTasks.restoreFocusability(displaced.token); }
                    catch (Exception | LinkageError ignored) {}
                }
                Log.i("WorkbenchLive", "RECLAIM_DISPLACED_ON_RESUME from=" + displaced.displayId
                        + " to=" + displayId + " window=" + window.windowId + " task=" + displaced.taskId);
                rootSnapshots = snapshotRoots(tasks.roots());
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to reclaim displaced task before resume", error);
        }
    }

    private List<CrossAppLaunchPolicy.WindowSnapshot> snapshotWindows() {
        List<CrossAppLaunchPolicy.WindowSnapshot> result = new ArrayList<>(windows.size());
        for (Window window : windows.values()) {
            CrossAppLaunchPolicy.WindowSnapshot snapshot = snapshotWindow(window);
            if (snapshot != null) result.add(snapshot);
        }
        return result;
    }

    private static CrossAppLaunchPolicy.WindowSnapshot snapshotWindow(Window window) {
        if (window == null) return null;
        ComponentName component = ComponentName.unflattenFromString(window.component);
        if (component == null) return null;
        boolean additional = window.windowId != null && new cn.paperfly.workbench.model.AppTarget(
                window.windowId, window.component, window.user).additionalInstance();
        return new CrossAppLaunchPolicy.WindowSnapshot(
                window.windowId, window.displayId(), component.getPackageName(),
                window.user, window.taskId, window.taskToken, window.active, additional);
    }

    private static List<CrossAppLaunchPolicy.RootSnapshot> snapshotRoots(List<LiveTaskCompat.Root> roots) {
        List<CrossAppLaunchPolicy.RootSnapshot> result = new ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            boolean isolated = false;
            try {
                isolated = CrossAppLaunchPolicy.isIsolatedOnDisplay(root.id, root.displayId, root.displayId,
                        root.userId, root.userId, root.activityType(), root.windowingMode(), root.children());
            } catch (ReflectiveOperationException ignored) {}
            result.add(new CrossAppLaunchPolicy.RootSnapshot(
                    root.id, root.displayId, root.userId, root.visible,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.token, isolated));
        }
        return result;
    }

    private long lastUnsupportedSourceLogAt;

    private static boolean hasStylusPointer(MotionEvent event, int pointerCount) {
        int source = event.getSource();
        for (int i = 0; i < pointerCount; i++) {
            if (StylusInputPolicy.isStylusPointer(event.getToolType(i), source)) return true;
        }
        return false;
    }

    synchronized boolean touch(int id, MotionEvent event) {
        return touch(id, event, null);
    }

    synchronized boolean touch(int id, MotionEvent event, LiveFocusPolicy.ImeHandoff handoff) {
        if (event == null) return false;
        Window window = windows.get(id);
        if (window == null) {
            touchTracker.forget(id);
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_OUTSIDE) return false;
        boolean activePresentable = canPresentInput(id) && window.active;
        int pointerCount = event.getPointerCount();
        boolean incomingStylus = false;
        if (activePresentable) {
            if (pointerCount <= 0 || pointerCount > LiveTouchTracker.MAX_POINTERS) return false;
            int source = event.getSource();
            if (source == 0) {
                source = InputDevice.SOURCE_TOUCHSCREEN;
                event.setSource(source);
            }
            if (!InputPolicy.allowedPointerSource(source)) {
                long now = SystemClock.uptimeMillis();
                if (now - lastUnsupportedSourceLogAt >= 2000L) {
                    lastUnsupportedSourceLogAt = now;
                    Log.w("WorkbenchLive", "Dropped unsupported pointer source=0x" + Integer.toHexString(source)
                            + " action=" + action + " display=" + id);
                }
                return false;
            }
            int normalizedSource = InputPolicy.normalizedPointerSource(source);
            if (normalizedSource != source) {
                event.setSource(normalizedSource);
            }
            if (action != MotionEvent.ACTION_HOVER_MOVE && action != MotionEvent.ACTION_HOVER_ENTER
                    && action != MotionEvent.ACTION_HOVER_EXIT) {
                incomingStylus = hasStylusPointer(event, pointerCount);
                if (touchTracker.ignoresTouch(id, incomingStylus, action, event.getEventTime())) return false;
            }
        }
        LiveTouchTracker.Action decision = touchTracker.decide(
                id, action, activePresentable, pointerCount,
                action == MotionEvent.ACTION_CANCEL ? event::getPointerId : null);
        if (decision == LiveTouchTracker.Action.IGNORE) return false;
        try {
            if (decision == LiveTouchTracker.Action.SYNTHESIZE_CANCEL_ONLY) {
                touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
                return false;
            }
            if (decision == LiveTouchTracker.Action.SYNTHESIZE_CANCEL_THEN_INJECT) {
                // Keep tracked state if cancel is rejected; still probing DOWN avoids permanent
                // self-deadlock if InputDispatcher already cleared its state, while a genuinely
                // stuck pointer will also reject DOWN and preserve tracker state for retry.
                touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
            }
            boolean implicitFocus = false;
            if (action == MotionEvent.ACTION_DOWN) {
                window.recordSelfMutation(SystemClock.uptimeMillis());
                if (focusedDisplay != id) {
                    implicitFocus = true;
                    focus(id, handoff);
                }
            }
            if (inject(id, event)) {
                if (implicitFocus && handoff != null && handoff.pending()) {
                    if (LiveFocusPolicy.ImeHandoff.isSupportedPointer(
                            pointerCount, event.getToolType(0), event.getButtonState())) {
                        handoff.recordImplicitDown(
                                id, event.getDownTime(), event.getX(), event.getY(), SystemClock.uptimeMillis());
                    } else {
                        handoff.clear();
                    }
                }
                if (LiveTouchTracker.isTrackedTransition(action)) {
                    touchTracker.recordInjected(id, action, motionEventReader(event));
                }
                // Hover, scroll and buttons must not prolong a missing pen UP.
                if (incomingStylus && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_DOWN
                        || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)) {
                    touchTracker.noteStylusActivity(id, event.getEventTime());
                }
                if (action == MotionEvent.ACTION_DOWN) schedulePowerInputRefresh(window, id);
                return true;
            }
        } catch (Exception e) { Log.e("WorkbenchLive", "Touch failed", e); }
        return false;
    }
    boolean canCheckKeyboardVisibility() {
        return LiveActivityLayout.readImeVisibility(windowManagerCached(), 0) != null;
    }

    // Only the opt-in path runs this code. The original app remains the keyboard and Back target.
    synchronized boolean linkedTouch(int id, int peer, int slop, boolean scroll, boolean tapCandidate,
                                  MotionEvent event, LiveFocusPolicy.ImeHandoff handoff) {
        if (scrollMirror == null) scrollMirror = new LiveScrollMirror(new LiveScrollMirror.Output() {
            private final java.util.function.IntFunction<Boolean> keyboardVisible =
                    display -> LiveActivityLayout.readImeVisibility(windowManagerCached(), display);

            public boolean keyboardsHidden(int source, int peer) {
                return SyncScrollPolicy.keyboardsHidden(source, peer, keyboardVisible);
            }
            public boolean send(int display, MotionEvent mirror) throws Exception {
                int action = mirror.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN ? touchTracker.hasActivePointers(display)
                        : !touchTracker.ownsSingleTouch(display, mirror.getDownTime())) return false;
                if (!inject(display, mirror)) return false;
                if (LiveTouchTracker.isTrackedTransition(action)) {
                    touchTracker.recordInjected(display, action, motionEventReader(mirror));
                }
                return true;
            }
            public void cancel(int display, long downTime) {
                if (touchTracker.ownsSingleTouch(display, downTime)) cancelTrackedTouch(display);
            }
            public void finish(int source, int peer) { restoreScrollFocus(source, peer); }
        });
        boolean down = event.getActionMasked() == MotionEvent.ACTION_DOWN;
        if (down || !scrollMirror.matches(id, peer)) scrollMirror.cancel();
        boolean delivered = touch(id, event, handoff);
        Window from = windows.get(id), to = windows.get(peer);
        if (!delivered || id <= 0 || peer <= 0 || peer == id || focusedDisplay != id
                || from == null || to == null || !from.active || !to.active || from.user != to.user
                || !canPresentInput(id) || !canPresentInput(peer)) {
            // A source injection failure can occur after the peer accepted DOWN.
            // End that stream and repair only a still-owned focus handoff.
            scrollMirror.finish(false);
            return false;
        }
        if (down) {
            if (!touchTracker.hasActivePointers(peer)) {
                scrollMirror.begin(id, peer, event, from.width, from.height, to.width, to.height,
                        slop, from.density, to.density, scroll, tapCandidate);
            }
        } else if (scrollMirror.matches(id, peer)) {
            try {
                scrollMirror.accept(event, tapCandidate);
            } catch (Exception error) {
                scrollMirror.finish(false);
                Log.w("WorkbenchLive", "Linked scroll interrupted", error);
            }
        }
        return scrollMirror.pendingTap();
    }

    synchronized boolean commitLinkedTap(int source, int peer) {
        if (scrollMirror == null || !scrollMirror.matches(source, peer) || !scrollMirror.pendingTap()) return false;
        if (focusedDisplay != source || !canPresentInput(source) || !canPresentInput(peer)
                || !windows.get(source).active || !windows.get(peer).active
                || windows.get(source).user != windows.get(peer).user) {
            scrollMirror.cancel();
            return false;
        }
        try {
            return scrollMirror.commitTap(SystemClock.uptimeMillis());
        } catch (Exception error) {
            scrollMirror.finish(false);
            Log.w("WorkbenchLive", "Linked tap interrupted", error);
            return false;
        }
    }

    // Android may implicitly focus the peer on its DOWN even though we never requested it.
    // Only repair that particular handoff, once per gesture. Don't reclaim focus from a dialog,
    // another app or a new selection, or start recovery of a task which has just exited.
    synchronized void restoreScrollFocus(int source, int peer) {
        if (focusedDisplay != source || !canPresentInput(source) || !canPresentInput(peer)) return;
        Window from = windows.get(source), to = windows.get(peer);
        if (!from.active || !to.active || from.user != to.user) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            LiveTaskCompat.Root actual = tasks.focusedRoot();
            if (actual != null && actual.displayId == source && actual.userId == from.user) return;
            focusedDisplay = -1;
            focusGeneration++;
            if (actual == null || actual.displayId != peer || actual.userId != to.user
                    || !hasVisibleTaskOnDisplay(tasks, source) || !isHostVisible(tasks)) return;
            tasks.focusDisplay(source, host, from.user);
            LiveTaskCompat.Root restored = tasks.focusedRoot();
            if (restored != null && restored.displayId == source && restored.userId == from.user) {
                focusedDisplay = source;
                focusGeneration++;
                if (restored.token != null) from.inputTokens.add(restored.token);
            }
        } catch (Exception error) {
            focusedDisplay = -1;
            focusGeneration++;
            Log.w("WorkbenchLive", "Unable to restore scroll focus", error);
        }
    }

    private boolean injectSynthesizedCancel(int id, LiveTouchTracker.CancelSpec spec) throws Exception {
        MotionEvent cancel = obtainTrackedCancel(spec);
        try {
            boolean accepted = inject(id, cancel);
            if (!accepted) {
                Log.w("WorkbenchLive", "Synthesized touch cancel rejected display=" + id + " count=" + spec.count);
            }
            return accepted;
        } finally {
            cancel.recycle();
        }
    }
    private void cancelActiveTouches(int id) {
        if (scrollMirror != null && scrollMirror.involves(id)) scrollMirror.cancel();
        cancelTrackedTouch(id);
    }
    private void cancelTrackedTouch(int id) {
        try {
            touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
        } catch (Exception error) {
            Log.w("WorkbenchLive", "Synthesized touch cancel failed display=" + id, error);
        }
    }
    private static LiveTouchTracker.EventReader motionEventReader(MotionEvent event) {
        return new LiveTouchTracker.EventReader() {
            @Override public int pointerCount() { return event.getPointerCount(); }
            @Override public int actionIndex() { return event.getActionIndex(); }
            @Override public long downTime() { return event.getDownTime(); }
            @Override public int source() { return event.getSource(); }
            @Override public int metaState() { return event.getMetaState(); }
            @Override public int buttonState() { return event.getButtonState(); }
            @Override public int pointerId(int index) { return event.getPointerId(index); }
            @Override public float x(int index) { return event.getX(index); }
            @Override public float y(int index) { return event.getY(index); }
            @Override public int toolType(int index) { return event.getToolType(index); }
        };
    }
    private static MotionEvent obtainTrackedCancel(LiveTouchTracker.CancelSpec spec) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[spec.count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[spec.count];
        for (int i = 0; i < spec.count; i++) {
            MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
            p.id = spec.pointerIds[i];
            p.toolType = spec.toolTypes[i];
            props[i] = p;
            MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
            c.x = spec.xs[i];
            c.y = spec.ys[i];
            c.pressure = 1f;
            c.size = 1f;
            coords[i] = c;
        }
        long downTime = LiveTouchTracker.rebuiltCancelDownTime(spec.downTime);
        return MotionEvent.obtain(downTime, Math.max(downTime, SystemClock.uptimeMillis()), MotionEvent.ACTION_CANCEL,
                spec.count, props, coords, spec.metaState, spec.buttonState,
                1f, 1f, 0, 0, spec.source, 0);
    }
    synchronized void keyEvent(int id,KeyEvent event){
        if(event==null||!canPresentInput(id))return;
        Window window=windows.get(id);
        if(window==null||!window.active)return;
        if(!InputPolicy.allowedKey(event.getKeyCode())||event.getRepeatCount()>1000)return;
        if(event.getAction()!=KeyEvent.ACTION_DOWN&&event.getAction()!=KeyEvent.ACTION_UP)return;
        try{
            if(inject(id,event)&&event.getAction()==KeyEvent.ACTION_DOWN)schedulePowerInputRefresh(window,id);
        }catch(Exception error){Log.w("WorkbenchLive","Keyboard input failed",error);}
    }
    static boolean supportsKeyPair(int code) {
        return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_TAB
                || code == KeyEvent.KEYCODE_PASTE;
    }

    boolean key(int id, int code) {
        if (!supportsKeyPair(code)) return false;
        final String[] expectedWindowId = {null};
        final boolean[] imeVisibleBeforeBack = {false};
        try {
            return LiveKeyCoordinator.run(code == KeyEvent.KEYCODE_BACK, new LiveKeyCoordinator.Backend() {
                @Override public boolean prepare(boolean isBackKey) throws Exception {
                    int imeDisplay = -1;
                    boolean needFocus;
                    synchronized (LiveWindowEngine.this) {
                        if (!canPresentInput(id)) return false;
                        Window current = windows.get(id);
                        if (current == null || !current.active) return false;
                        expectedWindowId[0] = current.windowId;
                        needFocus = focusedDisplay != id;
                        if (isBackKey) imeDisplay = current.imePolicy.keyboardDisplay(id);
                    }
                    if (needFocus) focus(id);
                    else if (power != null) power.input(id);
                    if (isBackKey && imeDisplay >= 0) {
                        Boolean imeVisible = LiveActivityLayout.readImeVisibility(
                                windowManagerCached(), imeDisplay);
                        imeVisibleBeforeBack[0] = Boolean.TRUE.equals(imeVisible);
                    }
                    return true;
                }

                @Override public boolean imeWasVisible() {
                    return imeVisibleBeforeBack[0];
                }

                @Override public void injectKey(boolean waitForFinish) throws Exception {
                    int mode = waitForFinish ? 2 : 1;
                    if (!waitForFinish) {
                        synchronized (LiveWindowEngine.this) {
                            if (!canPresentInput(id)) return;
                            Window current = windows.get(id);
                            if (current == null || !current.active || expectedWindowId[0] == null
                                    || !expectedWindowId[0].equals(current.windowId)) return;
                            sendKeyPair(id, code, mode);
                        }
                        return;
                    }
                    // Wait outside the engine monitor so concurrent touch streams never stall.
                    synchronized (LiveWindowEngine.this) {
                        Window current = windows.get(id);
                        if (!canPresentInput(id) || current == null || !current.active
                                || expectedWindowId[0] == null || !expectedWindowId[0].equals(current.windowId)) {
                            return;
                        }
                    }
                    sendKeyPair(id, code, mode);
                }

                @Override public void waitForRootExit() {
                    SystemClock.sleep(180);
                }

                @Override public boolean isDisplayOccupied() throws Exception {
                    LiveTaskCompat tasks = LiveTaskCompat.connect();
                    for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(id)) {
                        if (task.displayId == id && task.visible && task.topActivity != null) return true;
                    }
                    return false;
                }

                @Override public boolean restoreRootIfStillEmpty() throws Exception {
                    // MAIN activities may finish at their root on a presentation display, which has no launcher.
                    // Restore only this owned app into the same display when Back leaves it empty.
                    final Window window;
                    final String windowId, componentFlat;
                    final int user;
                    synchronized (LiveWindowEngine.this) {
                        window = windows.get(id);
                        if (!canPresentInput(id) || window == null || !window.active
                                || expectedWindowId[0] == null || !expectedWindowId[0].equals(window.windowId)) {
                            return false;
                        }
                        windowId = window.windowId;
                        componentFlat = window.component;
                        user = window.user;
                    }
                    LiveTaskCompat tasks = LiveTaskCompat.connect();
                    java.util.Set<Integer> priorTaskIds = new java.util.HashSet<>();
                    for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(id)) {
                        priorTaskIds.add(task.id);
                        if (task.displayId == id && task.visible && task.topActivity != null) return true;
                    }
                    ComponentName component = ComponentName.unflattenFromString(componentFlat);
                    if (component == null) return false;
                    ActivityInfo info = user == ownerUser
                            ? AppLaunchEntries.find(context.getPackageManager(), component)
                            : cloneApps.find(component, user);
                    if (info == null) return false;
                    boolean additional = new cn.paperfly.workbench.model.AppTarget(
                            windowId, componentFlat, user).additionalInstance();
                    synchronized (LiveWindowEngine.this) {
                        if (!canPresentInput(id) || windows.get(id) != window
                                || !window.active || !windowId.equals(window.windowId)) {
                            return false;
                        }
                    }
                    LaunchCompletion restored = launchOnDisplay(tasks,
                            AppLaunchEntries.component(info), user, id, additional);
                    Log.i("WorkbenchLive", "BACK_ROOT_RESTORE display=" + id + " start=" + restored);
                    boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
                    List<LiveTaskCompat.Root> spawnedRoots = new ArrayList<>();
                    for (LiveTaskCompat.Root task : restoredRoots(restored, tasks, id, user,
                            component.getPackageName(), priorTaskIds)) {
                        if (!priorTaskIds.contains(task.id) && task.displayId == id && task.userId == user
                                && (!requireToken || task.token != null) && task.baseActivity != null
                                && component.getPackageName().equals(task.baseActivity.getPackageName())) {
                            spawnedRoots.add(task);
                        }
                    }
                    boolean valid;
                    synchronized (LiveWindowEngine.this) {
                        boolean sameWindow = windows.get(id) == window && windowId.equals(window.windowId);
                        valid = stagePresented && sameWindow;
                        if (sameWindow) {
                            for (LiveTaskCompat.Root task : spawnedRoots) {
                                if (valid && window.area != null) window.area.attach(task.token);
                                rememberTask(window, task);
                            }
                        }
                    }
                    if (!valid) {
                        if (!spawnedRoots.isEmpty() && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                            List<TaskHandoff.Task> orphaned = new ArrayList<>(spawnedRoots.size());
                            for (LiveTaskCompat.Root task : spawnedRoots) {
                                orphaned.add(new TaskHandoff.Task(task.id, id, user, task.token));
                            }
                            try { LiveTaskHandoff.returnTasksBehind(orphaned); }
                            catch (Exception | LinkageError cleanup) {
                                Log.w("WorkbenchLive", "Unable to hand off orphaned back-restore task display=" + id, cleanup);
                            }
                        }
                        return false;
                    }
                    if (!spawnedRoots.isEmpty()) {
                        syncWindowStatusBarInset(window, spawnedRoots.get(spawnedRoots.size() - 1));
                    }
                    return true;
                }
            });
        } catch (Exception e) { Log.e("WorkbenchLive", "Key failed", e); return false; }
    }

    /**
     * A workspace app can start a NEW_TASK activity from its own service/application context; the
     * system then lands it on the default display, so the app jumps out of its virtual display and
     * covers the stage. Reclaim it while the user is still interacting with the stage.
     */
    private void watchEscapedTasks() {
        try {
            if (windows.isEmpty() || !stagePresented) return;
            if (SystemClock.uptimeMillis() - lastStageActiveAt > 15000L) return;
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> roots = tasks.roots();
            logDisplayZeroCandidates(roots);
            for (Map.Entry<Integer, Window> entry : windows.entrySet()) {
                int displayId = entry.getKey();
                Window window = entry.getValue();
                if (displayId <= 0 || window == null || !window.active) continue;
                // Deliberate "open on physical display" handoff: the task is meant to live on
                // display 0 now. Never reclaim it; only an unexpected escape (no handoff in
                // progress) is the watchdog's to undo.
                if (window.physicalHandoff != null || window.restoringPhysicalRoot) {
                    window.escapeDetectedAt = 0;
                    continue;
                }
                ComponentName component = ComponentName.unflattenFromString(window.component);
                if (component == null) continue;
                // The old card task can linger as a hidden root; only a visible root means the app
                // is still rendering inside its own virtual display.
                if (hasVisibleRoot(tasks.rootsOnDisplay(displayId))) {
                    window.escapeDetectedAt = 0;
                    continue;
                }
                LiveTaskCompat.Root escaped = null;
                int visibleCandidates = 0, hiddenCandidates = 0;
                for (LiveTaskCompat.Root root : roots) {
                    if (root == null || root.displayId != 0 || root.token == null) continue;
                    if (root.userId != window.user) continue;
                    if (root.baseActivity == null
                            || !component.getPackageName().equals(root.baseActivity.getPackageName())) continue;
                    if (!root.visible) {
                        hiddenCandidates++;
                        continue;
                    }
                    visibleCandidates++;
                    escaped = root;
                }
                if (visibleCandidates == 0) {
                    window.escapeDetectedAt = 0;
                    continue;
                }
                if (visibleCandidates > 1) {
                    window.escapeDetectedAt = 0;
                    Log.i("WorkbenchLive", "ESCAPE_AMBIGUOUS pkg=" + component.getPackageName()
                            + " target=" + displayId + " candidates=" + visibleCandidates
                            + " hidden=" + hiddenCandidates);
                    continue;
                }
                long now = SystemClock.uptimeMillis();
                if (window.escapeDetectedAt == 0) {
                    window.escapeDetectedAt = now;
                    Log.i("WorkbenchLive", "ESCAPE_SEEN task=" + escaped.id
                            + " pkg=" + component.getPackageName() + " target=" + displayId
                            + " remembered=" + window.taskId + " hidden=" + hiddenCandidates);
                    continue;
                }
                if (now - window.escapeDetectedAt < 400L) continue;
                window.escapeDetectedAt = 0;
                try {
                    tasks.moveRootToDisplay(escaped, displayId);
                } catch (Exception | LinkageError error) {
                    Log.w("WorkbenchLive", "ESCAPE_MOVE_FAILED task=" + escaped.id
                            + " pkg=" + component.getPackageName() + " to=" + displayId, error);
                    continue;
                }
                LiveTaskCompat.Root arrived = null;
                for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(displayId)) {
                    if (root.id == escaped.id && escaped.token.equals(root.token)) {
                        arrived = root;
                        break;
                    }
                }
                if (arrived == null) {
                    Log.w("WorkbenchLive", "ESCAPE_MOVE_UNVERIFIED task=" + escaped.id + " to=" + displayId);
                    continue;
                }
                rememberTask(window, arrived);
                try {
                    recentTasks.restoreFocusability(escaped.token);
                } catch (Exception | LinkageError ignored) {
                }
                Log.i("WorkbenchLive", "RECLAIM_ESCAPED_TASK task=" + escaped.id + " from=0 to=" + displayId
                        + " pkg=" + component.getPackageName());
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "ESCAPE_WATCH error", error);
        }
    }

    private static boolean hasVisibleRoot(List<LiveTaskCompat.Root> roots) {
        if (roots == null) return false;
        for (LiveTaskCompat.Root root : roots) {
            if (root != null && root.visible) return true;
        }
        return false;
    }

    /** Diagnostic only: log when a tracked workspace app shows up as a root on display 0. */
    private void logDisplayZeroCandidates(List<LiveTaskCompat.Root> roots) {
        if (roots == null || roots.isEmpty()) return;
        boolean hostVisible = false;
        for (LiveTaskCompat.Root root : roots) {
            if (root != null && root.id == host && root.displayId == 0 && root.visible) hostVisible = true;
        }
        for (Window window : windows.values()) {
            if (window == null) continue;
            ComponentName component = ComponentName.unflattenFromString(window.component);
            if (component == null) continue;
            for (LiveTaskCompat.Root root : roots) {
                if (root == null || root.displayId != 0 || root.baseActivity == null) continue;
                if (!component.getPackageName().equals(root.baseActivity.getPackageName())) continue;
                String signature = root.id + "|" + root.topActivity + "|" + root.visible + "|" + root.focused;
                if (signature.equals(window.escapeDiag)) continue;
                window.escapeDiag = signature;
                Log.i("WorkbenchLive", "ESCAPE_DIAG task=" + root.id
                        + " display=" + root.displayId
                        + " visible=" + root.visible
                        + " focused=" + root.focused
                        + " user=" + root.userId
                        + " base=" + root.baseActivity
                        + " top=" + root.topActivity
                        + " window=" + window.windowId
                        + " remembered=" + window.taskId
                        + " active=" + window.active
                        + " surface=" + window.surfaceAttached
                        + " presented=" + stagePresented
                        + " idleMs=" + (SystemClock.uptimeMillis() - lastStageActiveAt)
                        + " hostVisible=" + hostVisible);
            }
        }
    }

    void focus(int id) { focus(id, null, -1L); }

    void focus(int id, LiveFocusPolicy.ImeHandoff handoff) { focus(id, handoff, -1L); }

    private void focus(int id, LiveFocusPolicy.ImeHandoff handoff, long expectedFocusGeneration) {
        int previous = -1;
        int localDensity = 0;
        int confirmedGeneration = 0;
        boolean syncVirtualFocus = false;
        synchronized (this) {
            if (expectedFocusGeneration >= 0L
                    && (!stagePresented
                    || !EmptyDisplayRecovery.shouldRestoreFocus(
                            id, focusedDisplay, expectedFocusGeneration, focusRequestGeneration))) {
                return;
            }
            focusRequestGeneration++;
            if (scrollMirror != null && scrollMirror.leavingSource(id)) scrollMirror.cancel();
            if(id!=0&&(!canPresentInput(id)||!windows.get(id).active))return;
            if(id!=0)lastStageActiveAt=SystemClock.uptimeMillis();
            if(id!=0&&power!=null)power.focus(id);
            try{
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                Window window = windows.get(id);
                if (id == 0) {
                    if (handoff != null) handoff.clear();
                    boolean hostVisible = false;
                    for (LiveTaskCompat.Root task : tasks.roots())
                        if (task.displayId == 0 && isVisibleHost(task, host)) {
                            hostVisible = true;
                        } else if (task.displayId > 0 && isVisibleHost(task, host)) {
                            // Zero is the protocol's host sentinel. Never focus an arbitrary task
                            // on a shared monitor, even if it is now topmost.
                            focusedDisplay = -1;
                            focusGeneration++;
                            if (tasks.focusExternalHost(task)) {
                                focusedDisplay = 0;
                                focusGeneration++;
                            }
                            return;
                        }
                    if (!hostVisible) return;
                }
                previous = focusedDisplay;
                focusedDisplay = -1;
                focusGeneration++;
                int expectedUser=window==null?ownerUser:window.user;
                LiveTaskCompat.Root resumed = null;
                if (handoff != null && id != 0 && previous == id) {
                    LiveTaskCompat.Root before = tasks.focusedRoot();
                    if (before == null || before.displayId != id || before.userId != expectedUser) {
                        previous = before == null ? -1 : before.displayId;
                    } else if (externalStage) {
                        resumed = before;
                    }
                }
                LiveTaskCompat.Root visible = id != 0 && window != null && stagePresented
                        ? visibleTaskOnDisplay(tasks, id) : null;
                if (id != 0 && window != null && stagePresented && visible == null
                        && isHostVisible(tasks)
                        && window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) {
                    String expectedWindowId = window.windowId;
                    long expectedFocusGen = focusRequestGeneration;
                    recoveryScheduler.execute(() -> recoverEmptyDisplay(
                            id, window, expectedWindowId, id, "FOCUS_EMPTY_RESTORE", null, expectedFocusGen));
                    return;
                }
                if (resumed == null || !tasks.refocusResumedWindow(id, expectedUser, resumed, visible)) {
                    tasks.focusDisplay(id, host, expectedUser);
                }
                LiveTaskCompat.Root focused = tasks.focusedRoot();
                if (focused == null || focused.displayId != id || focused.userId != expectedUser) return;
                focusedDisplay = id;
                confirmedGeneration = ++focusGeneration;
                if (window != null) window.recordSelfMutation(SystemClock.uptimeMillis());
                // Retain confirmed input ownership after a host menu takes focus.
                if (window != null && focused.token != null) window.inputTokens.add(focused.token);
                if (window != null && window.imePolicy.settleFocus(externalStage)) localDensity = window.density;
                syncVirtualFocus = id != 0;
            }
            catch(Exception e){System.err.println("Unable to focus live display "+id);e.printStackTrace();return;}
        }
        if (syncVirtualFocus) {
            Object wm = cachedWindowManager;
            if (wm == null) {
                wm = windowManager();
                if (wm != null) cachedWindowManager = wm;
            }
            inputSync.sync(wm);
            if (handoff != null) {
                boolean stillCurrent;
                synchronized (this) {
                    stillCurrent = focusedDisplay == id && focusGeneration == confirmedGeneration;
                }
                if (stillCurrent) {
                    handoff.start(previous, id, localDensity, SystemClock.uptimeMillis(), externalStage);
                }
            }
        }
    }
    private boolean canPresentInput(int id) {
        Window window = windows.get(id);
        return stagePresented && window != null && window.surfaceAttached && !window.restorePending;
    }
    private void sendKeyPair(int id, int code, int mode) throws Exception {
        long down = SystemClock.uptimeMillis();
        inject(id, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD), mode);
        inject(id, new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD), mode);
    }
    private void schedulePowerInputRefresh(Window window, int id) {
        if (power == null || window == null || !power.needsInputRefresh(id)) return;
        long epoch = power.currentEpoch(id);
        try {
            recoveryScheduler.execute(() -> {
                synchronized (LiveWindowEngine.this) {
                    if (windows.get(id) != window || !canPresentInput(id) || !window.active) return;
                }
                power.input(id, epoch);
            });
        } catch (RuntimeException ignored) {
            power.input(id, epoch);
        }
    }

    private volatile boolean inputSecurityRejected;
    private static volatile Method cachedSystemPropertiesGet;
    private boolean inject(int id, InputEvent event) throws Exception { return inject(id,event,0); }
    private boolean inject(int id, InputEvent event,int mode) throws Exception {
        if (inputManager == null) {
            Class<?> type;
            try { type=Class.forName("android.hardware.input.InputManagerGlobal"); }
            catch (ClassNotFoundException ignored) { type=Class.forName("android.hardware.input.InputManager"); }
            inputManager=type.getMethod("getInstance").invoke(null);
            inject=type.getMethod("injectInputEvent",InputEvent.class,int.class);
            setDisplay=InputEvent.class.getMethod("setDisplayId",int.class);
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                setDisplayHandle = lookup.unreflect(setDisplay)
                        .asType(MethodType.methodType(void.class, InputEvent.class, int.class));
                injectHandle = lookup.unreflect(inject).bindTo(inputManager)
                        .asType(MethodType.methodType(boolean.class, InputEvent.class, int.class));
            } catch (Throwable ignored) {
                setDisplayHandle = null;
                injectHandle = null;
            }
        }
        try {
            if (setDisplayHandle != null) {
                setDisplayHandle.invokeExact(event, id);
            } else {
                setDisplay.invoke(event, id);
            }
            boolean accepted = injectHandle != null
                    ? (boolean) injectHandle.invokeExact(event, mode)
                    : (Boolean) inject.invoke(inputManager, event, mode);
            if (accepted) {
                inputSecurityRejected=false;
                return true;
            }
            Log.w("WorkbenchLive","Input rejected display="+id);
            return false;
        } catch (Throwable error) {
            if (LiveInputCompatibility.isSecurityRejection(error)) {
                inputSecurityRejected=true;
                Log.e("WorkbenchLive","Input injection denied by system display="+id,error);
            }
            if (error instanceof Exception exception) throw exception;
            if (error instanceof Error err) throw err;
            throw new RuntimeException(error);
        }
    }

    private void resolveMirrorMethods(Object wm) {
        if (mirrorMethodsResolved) return;
        try {
            Method mirror = wm.getClass().getMethod("mirrorDisplay", int.class, SurfaceControl.class);
            Constructor<SurfaceControl> ctor = SurfaceControl.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Method corner = null;
            try {
                corner = SurfaceControl.Transaction.class.getMethod("setCornerRadius", SurfaceControl.class, float.class);
            } catch (NoSuchMethodException | SecurityException ignored) {}
            cachedMirrorDisplayMethod = mirror;
            cachedSurfaceControlCtor = ctor;
            cachedSetCornerRadiusMethod = corner;
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.d("WorkbenchLive", "Display mirroring unavailable", unavailable);
            cachedMirrorDisplayMethod = null;
            cachedSurfaceControlCtor = null;
            cachedSetCornerRadiusMethod = null;
        } finally {
            mirrorMethodsResolved = true;
        }
    }

    int[] sliceBounds(int id, String windowId) {
        if (id <= 0 || windowId == null) return null;
        Window source;
        synchronized (this) {
            source = windows.get(id);
            if (source == null || !windowId.equals(source.windowId) || !canPresentInput(id)
                    || !source.active || !source.surfaceAttached || source.displaySecure
                    || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) return null;
        }
        int[] bounds = LiveSecureWindowWatcher.sliceBounds(id);
        synchronized (this) {
            return windows.get(id) == source && canPresentInput(id) && source.active && source.surfaceAttached
                    && !source.displaySecure && secureWindowWatcher.protectionKind(id) == SecureWindowPolicy.KIND_NONE
                    ? bounds : null;
        }
    }

    boolean canGrabContent(int id, String windowId) {
        Window source;
        synchronized (this) {
            source = windows.get(id);
            if (id <= 0 || windowId == null || source == null || !windowId.equals(source.windowId)
                    || !canPresentInput(id) || !source.active || !source.surfaceAttached || source.displaySecure
                    || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) return false;
        }
        if (LiveSecureWindowWatcher.checkDisplaySecurity(id)
                != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR) return false;
        synchronized (this) {
            return windows.get(id) == source && canPresentInput(id) && source.active && source.surfaceAttached
                    && !source.displaySecure && secureWindowWatcher.protectionKind(id) == SecureWindowPolicy.KIND_NONE;
        }
    }

    Bundle inspectContent(int id, String windowId, int x, int y) {
        Bundle blocked = new Bundle();
        blocked.putBoolean(LiveContentInspector.KEY_OK, false);
        if (id <= 0 || windowId == null) {
            blocked.putString(LiveContentInspector.KEY_REASON, "窗口无效");
            return blocked;
        }
        final Window source;
        final String expectedPkg;
        final int width;
        final int height;
        synchronized (this) {
            source = windows.get(id);
            if (source == null || !windowId.equals(source.windowId) || !canPresentInput(id)
                    || !source.active || !source.surfaceAttached) {
                blocked.putString(LiveContentInspector.KEY_REASON, "窗口尚未就绪");
                return blocked;
            }
            if (source.displaySecure || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) {
                blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
                blocked.putString(LiveContentInspector.KEY_REASON, "隐私保护窗口不支持抓取");
                return blocked;
            }
            expectedPkg = windowPackageName(source);
            width = source.width;
            height = source.height;
        }
        SecureWindowPolicy.DisplaySecurityState beforeSec = LiveSecureWindowWatcher.checkDisplaySecurity(id);
        if (beforeSec != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR) {
            blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
            blocked.putString(LiveContentInspector.KEY_REASON,
                    beforeSec == SecureWindowPolicy.DisplaySecurityState.PROTECTED
                            ? "隐私保护窗口不支持抓取" : "无法确认窗口安全状态");
            return blocked;
        }
        Bundle result = LiveContentInspector.inspect(context, id, expectedPkg, x, y, width, height);
        SecureWindowPolicy.DisplaySecurityState afterSec = LiveSecureWindowWatcher.checkDisplaySecurity(id);
        synchronized (this) {
            if (afterSec != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR
                    || windows.get(id) != source || !canPresentInput(id) || !source.active || !source.surfaceAttached
                    || source.displaySecure || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) {
                blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
                blocked.putString(LiveContentInspector.KEY_REASON, "窗口状态已变化");
                return blocked;
            }
        }
        return result;
    }

    SurfaceControl mirrorDisplay(int id, float cornerRadiusPx) {
        if (Build.VERSION.SDK_INT < LiveMirrorPolicy.MIN_SDK || id <= 0) return null;
        synchronized (this) {
            Window window = windows.get(id);
            if (window == null || !canPresentInput(id) || !window.active) return null;
        }
        Object wm = windowManagerCached();
        if (wm == null) return null;
        resolveMirrorMethods(wm);
        Method mirrorMethod = cachedMirrorDisplayMethod;
        Constructor<SurfaceControl> ctor = cachedSurfaceControlCtor;
        if (mirrorMethod == null || ctor == null) return null;
        float radius = Float.isFinite(cornerRadiusPx) && cornerRadiusPx > 0f ? cornerRadiusPx : 0f;
        Method cornerMethod = cachedSetCornerRadiusMethod;
        if (radius > 0f && cornerMethod == null) return null;
        SurfaceControl out = null;
        try {
            out = ctor.newInstance();
            boolean mirrored = Boolean.TRUE.equals(mirrorMethod.invoke(wm, id, out));
            if (!mirrored || !out.isValid()) {
                out.release();
                return null;
            }
            synchronized (this) {
                Window window = windows.get(id);
                if (window == null || !canPresentInput(id) || !window.active) {
                    out.release();
                    return null;
                }
            }
            if (radius > 0f) {
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    cornerMethod.invoke(tx, out, radius);
                    tx.apply();
                }
            }
            return out;
        } catch (Throwable error) {
            if (out != null) {
                try { out.release(); } catch (RuntimeException ignored) {}
            }
            Log.w("WorkbenchLive", "Unable to mirror display=" + id, error);
            return null;
        }
    }
    Bundle inputStatus() {
        Bundle result=new Bundle();
        int uid=android.os.Process.myUid();
        if(!LiveInputCompatibility.mayNeedSecureInputGuide(Build.MANUFACTURER,uid)){
            result.putBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED,false);
            result.putBoolean(LiveInputCompatibility.SECURE_INPUT_NOT_NEEDED,true);
            return result;
        }
        String property="";
        try {
            Method getProp=cachedSystemPropertiesGet;
            if(getProp==null){
                getProp=Class.forName("android.os.SystemProperties")
                        .getMethod("get",String.class,String.class);
                cachedSystemPropertiesGet=getProp;
            }
            property=(String)getProp.invoke(null,LiveInputCompatibility.SECURE_INPUT_PROPERTY,"");
        } catch (Exception | LinkageError unavailable) {
            Log.d("WorkbenchLive","Secure input property unavailable");
        }
        result.putBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED,
                LiveInputCompatibility.needsSecureInputGuide(
                        Build.MANUFACTURER,uid,property,inputSecurityRejected));
        return result;
    }

    synchronized Bundle setLiveWindowsActive(int[] displayIds,boolean active){
        if (!stagePresented) {
            Bundle result = new Bundle();
            result.putBoolean("success", false);
            result.putString("detail", "工作台已暂离");
            return result;
        }
        // Registration does not replay the first orientation event from a restored task.
        if (active) ensureWindowWatchers();
        Bundle result = changeActive(displayIds,active,true,!active);
        syncWindowWatchers();
        return result;
    }

    private void ensureWindowWatchers() {
        orientationWatcher.ensureRegistered();
        secureWindowWatcher.ensureRegistered();
    }

    private void unregisterWindowWatchers() {
        orientationWatcher.unregister();
        secureWindowWatcher.unregister();
    }

    private void unregisterIdleWindowWatchers() {
        if (!LiveWindowActivity.hasActiveWindow(windows.values())) unregisterWindowWatchers();
    }

    private void syncWindowWatchers() {
        if (stagePresented && LiveWindowActivity.hasActiveWindow(windows.values())) ensureWindowWatchers();
        else unregisterWindowWatchers();
    }

    /** One explicit rail selection only. Never close the display or terminate the package. */
    Bundle recoverPausedTask(int id, String expectedWindowId) {
        Window window;
        CrossAppLaunchPolicy.WindowSnapshot snapshot;
        Bundle failed = new Bundle();
        synchronized (this) {
            window = windows.get(id);
            if (id <= 0 || !canPresentInput(id) || window.active || window.user != ownerUser
                    || expectedWindowId == null || !expectedWindowId.equals(window.windowId)
                    || window.surface == null || !window.surface.isValid()) return failed;
            snapshot = snapshotWindow(window);
            if (snapshot == null || !window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) return failed;
        }
        try {
            ComponentName component = ComponentName.unflattenFromString(window.component);
            if (component == null) return failed;
            ActivityInfo info = AppLaunchEntries.find(context.getPackageManager(), component);
            if (info == null) return failed;
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)
                    || !EmptyDisplayRecovery.missingPausedTask(snapshot, snapshotRoots(tasks.roots())))
                return failed;
            // WorkbenchService serializes session and display changes. Leave input processing unblocked.
            LaunchCompletion launch = launchOnDisplay(tasks, AppLaunchEntries.component(info), window.user, id, false);
            List<LiveTaskCompat.Root> afterRoots = restoredRoots(launch, tasks, id, window.user,
                    component.getPackageName(), null);
            synchronized (this) {
                if (!canPresentInput(id) || windows.get(id) != window || window.active
                        || !expectedWindowId.equals(window.windowId)) return failed;
                LiveTaskCompat.Root root = ownedRoot(window, afterRoots, false);
                if (root == null) return failed;
                if (window.area != null) window.area.attach(root.token);
                rememberTask(window, root);
                syncWindowStatusBarInset(window, root);
                Log.i("WorkbenchLive", "RAIL_EMPTY_RESTORE display=" + id + " task=" + root.id);
                return setLiveWindowsActive(new int[]{id}, true);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Paused task recovery failed display=" + id, error);
            return failed;
        } finally {
            synchronized (this) { window.recovery.finishRecovery(); }
        }
    }

    Bundle dispatchShare(int displayId, String packageName, int userId, String action, String mimeType,
            String text, String[] uris) {
        return dispatchShareTarget(displayId, packageName, null, userId, action, mimeType, text, uris);
    }

    Bundle dispatchShareTarget(int displayId, String packageName, String activityClass, int userId,
            String action, String mimeType, String text, String[] uris) {
        if (!LiveIntentDispatcher.validRequest(displayId, packageName, userId, action, text, uris)) {
            return LiveIntentDispatcher.result(false, "分享请求无效", false);
        }
        if (activityClass != null && !activityClass.isEmpty() && !TransferPolicy.isValidActivityClass(activityClass)) {
            return LiveIntentDispatcher.result(false, "分享入口无效", false);
        }
        if (userId != ownerUser && !new CloneApplications(context, ownerUser).isCloneUser(userId)) {
            return LiveIntentDispatcher.result(false, "目标分身用户已变化", false);
        }
        final Window window;
        final LiveCanvasArea area;
        final boolean resumed;
        synchronized (this) {
            window = windows.get(displayId);
            if (window == null || userId != window.user || !packageName.equals(windowPackageName(window))) {
                return LiveIntentDispatcher.result(false, "分享目标不属于当前工作台窗口", false);
            }
            if (!canPresentInput(displayId) || !window.display.getDisplay().isValid()) {
                return LiveIntentDispatcher.result(false, "目标窗口尚未恢复", true);
            }
            resumed = !window.active;
            if (resumed) {
                Bundle changed = setLiveWindowsActive(new int[]{displayId}, true);
                if (!changed.getBoolean("success")) {
                    return LiveIntentDispatcher.result(false, changed.getString("detail"), true);
                }
            }
            area = window.area;
        }
        Bundle result;
        try {
            LiveTaskCompat.Root root = ownedRoot(window, LiveTaskCompat.connect().rootsOnDisplay(displayId));
            int taskId = root == null ? -1 : root.id;
            if (root != null && Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
                int[] children = root.children();
                // Android 11's StackInfo.id identifies the stack. ActivityOptions requires its leaf task.
                taskId = children != null && children.length == 1 ? children[0] : -1;
            }
            result = taskId < 0
                    ? LiveIntentDispatcher.result(false, "无法核实目标应用任务", true)
                    : LiveIntentDispatcher.dispatch(context, displayId, packageName, activityClass, userId,
                            action, mimeType, text, uris, ownerUid, taskId, area);
        } catch (Exception | LinkageError error) {
            result = LiveIntentDispatcher.result(false, "无法核实目标应用任务", true);
        }
        if (resumed) result.putBoolean("resumed", true);
        return result;
    }

    private enum ReclaimOutcome { PRESENT, RECLAIMED, HOST_NOT_VISIBLE, MISSING }

    synchronized Bundle setStagePresented(boolean presented) {
        if (!presented) handoffEpoch++;
        stagePresented = presented;
        focusedDisplay = -1;
        long batchFrameAfterNanos = 0L;
        syncWindowWatchers();
        List<LiveTaskCompat.Root> roots = parkedTaskSnapshot(presented);
        List<Integer> reclaimed = new ArrayList<>();
        List<Long> reclaimedFrameAfter = new ArrayList<>();
        List<Integer> failed = new ArrayList<>();
        boolean hostPending = false;
        for (Window window : windows.values()) {
            int id = window.displayId();
            try {
                if (presented) {
                    long[] revealAtNanos = { 0L };
                    ReclaimOutcome outcome = resumePresentation(window, true, revealAtNanos);
                    if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE) {
                        hostPending = true;
                    } else if (revealAtNanos[0] > 0L) {
                        reclaimed.add(id);
                        reclaimedFrameAfter.add(revealAtNanos[0]);
                        batchFrameAfterNanos = Math.max(batchFrameAfterNanos, revealAtNanos[0]);
                    }
                } else {
                    cancelActiveTouches(id);
                    LiveTaskCompat.Root root = ownedRoot(window, roots);
                    if (root != null) rememberTask(window, root);
                    window.restorePending = true;
                    if (window.surfaceAttached) {
                        // DisplayManager no longer asks SurfaceFlinger to dequeue from the
                        // app-owned queue, which may stop answering while the host is frozen.
                        window.display.setSurface(null);
                        window.surfaceAttached = false;
                    }
                }
            } catch (Exception | LinkageError error) {
                failed.add(id);
                Log.w("WorkbenchLive", "Stage presentation failed display=" + id + " presented=" + presented, error);
            }
        }
        Bundle result = new Bundle();
        result.putBoolean("success", failed.isEmpty() && !hostPending);
        result.putBoolean("hostPending", hostPending);
        if (!failed.isEmpty()) markPhysicalRecovery(result, failed);
        if (presented) {
            if (!hostPending) reportAppLockResult(result);
            result.putIntArray("reclaimedDisplays", toIntArray(reclaimed));
            result.putLongArray("reclaimedFrameAfterNanos", toLongArray(reclaimedFrameAfter));
            if (batchFrameAfterNanos > 0L) result.putLong("frameAfterNanos", batchFrameAfterNanos);
        }
        result.putIntArray("failedDisplays", toIntArray(failed));
        if (!failed.isEmpty()) result.putString("detail", presented ? "部分应用窗口暂时无法接续" : "部分应用窗口暂离失败");
        Log.i("WorkbenchLive", "STAGE_PRESENTED presented=" + presented + " windows=" + windows.size()
                + " failures=" + failed + " hostPending=" + hostPending);
        return result;
    }

    synchronized Bundle reconcileStage(boolean snapshotOnly) {
        Bundle result = new Bundle();
        if (snapshotOnly) {
            handoffEpoch++;
            unregisterWindowWatchers();
            List<LiveTaskCompat.Root> roots = parkedTaskSnapshot(false);
            for (Window window : windows.values()) {
                LiveTaskCompat.Root root = ownedRoot(window, roots);
                if (root != null) rememberTask(window, root);
                window.restorePending = true;
            }
            focusedDisplay = -1;
            result.putBoolean("success", true);
            result.putIntArray("reclaimedDisplays", new int[0]);
            result.putIntArray("failedDisplays", new int[0]);
            return result;
        }
        long batchFrameAfterNanos = 0L;
        syncWindowWatchers();
        List<Integer> reclaimed = new ArrayList<>();
        List<Long> reclaimedFrameAfter = new ArrayList<>();
        List<Integer> failed = new ArrayList<>();
        List<Integer> wakeDisplays = new ArrayList<>();
        boolean hostPending = false;
        if (stagePresented && !windows.isEmpty()) {
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                boolean hostVisible = isHostVisible(tasks);
                for (Window window : windows.values()) {
                    int id = window.displayId();
                    try {
                        long[] revealAtNanos = { 0L };
                        ReclaimOutcome outcome = reclaimWindowTask(window, tasks, hostVisible, revealAtNanos);
                        if (outcome == ReclaimOutcome.PRESENT) {
                            window.restorePending = false;
                            if (StageReclaimPolicy.shouldWakeReconciledDisplay(
                                    window.active, window.surfaceAttached, window.restorePending)) {
                                wakeDisplays.add(id);
                            }
                        } else if (outcome == ReclaimOutcome.RECLAIMED) {
                            window.restorePending = false;
                            long after = revealAtNanos[0] > 0L ? revealAtNanos[0] : System.nanoTime();
                            reclaimed.add(id);
                            reclaimedFrameAfter.add(after);
                            batchFrameAfterNanos = Math.max(batchFrameAfterNanos, after);
                            if (StageReclaimPolicy.shouldWakeReconciledDisplay(
                                    window.active, window.surfaceAttached, window.restorePending)) {
                                wakeDisplays.add(id);
                            }
                        } else if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE) {
                            hostPending = true;
                        } else {
                            window.restorePending = true;
                            failed.add(id);
                        }
                    } catch (Exception | LinkageError error) {
                        window.restorePending = true;
                        failed.add(id);
                        Log.w("WorkbenchLive", "Stage task reconcile failed display=" + id, error);
                    }
                }
            } catch (Exception | LinkageError error) {
                for (Window window : windows.values()) {
                    window.restorePending = true;
                    failed.add(window.displayId());
                }
                Log.w("WorkbenchLive", "Stage task reconcile failed", error);
            }
        }
        if (power != null && !hostPending) {
            for (int displayId : wakeDisplays) {
                power.focus(displayId);
            }
        }
        if (!reclaimed.isEmpty() || !failed.isEmpty()) focusedDisplay = -1;
        result.putBoolean("success", failed.isEmpty() && !hostPending);
        result.putBoolean("hostPending", hostPending);
        if (!failed.isEmpty()) markPhysicalRecovery(result, failed);
        if (batchFrameAfterNanos > 0L) result.putLong("frameAfterNanos", batchFrameAfterNanos);
        result.putIntArray("reclaimedDisplays", toIntArray(reclaimed));
        result.putLongArray("reclaimedFrameAfterNanos", toLongArray(reclaimedFrameAfter));
        result.putIntArray("failedDisplays", toIntArray(failed));
        if (!hostPending) reportAppLockResult(result);
        if (!failed.isEmpty()) result.putString("detail", "部分应用窗口暂时无法接续");
        if (!reclaimed.isEmpty() || !failed.isEmpty() || hostPending) {
            Log.i("WorkbenchLive", "STAGE_RECONCILE windows=" + windows.size()
                    + " reclaimed=" + reclaimed + " failures=" + failed + " hostPending=" + hostPending);
        }
        return result;
    }

    private void markPhysicalRecovery(Bundle result, List<Integer> failed) {
        for (int display : failed) {
            Window window = windows.get(display);
            if (window != null && (window.restoringPhysicalRoot || window.physicalHandoff != null)) {
                result.putBoolean("physicalRootPending", true);
                return;
            }
        }
    }

    private static int[] toIntArray(List<Integer> values) {
        int[] result = new int[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i);
        return result;
    }

    private static long[] toLongArray(List<Long> values) {
        long[] result = new long[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i);
        return result;
    }

    private boolean isHostVisible(LiveTaskCompat tasks) throws ReflectiveOperationException {
        for (LiveTaskCompat.Root candidate : tasks.rootsOnDisplay(0)) {
            if (isVisibleHost(candidate, host)) return true;
        }
        if (Build.VERSION.SDK_INT >= 31) for (LiveTaskCompat.Root candidate : tasks.roots()) {
            if (candidate.displayId > 0 && isVisibleHost(candidate, host)) return true;
        }
        return false;
    }

    /** Repair an already attached task without replacing its display or Surface. */
    synchronized boolean recoverFirstFrame(int id) {
        Window window = windows.get(id);
        if (!canPresentInput(id) || !window.active || window.area != null
                || !window.surface.isValid()) return false;
        long nowMs = SystemClock.uptimeMillis();
        if (!window.recovery.tryBeginFrameRecovery(nowMs)) return false;

        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)) return false;
            if (power != null) power.focus(id);
            boolean wantsFocus = focusedDisplay == id || focusedDisplay < 0;
            long expectedFocusGen = focusRequestGeneration;
            List<LiveTaskCompat.Root> roots = tasks.rootsOnDisplay(id);
            LiveTaskCompat.Root root = roots.size() == 1 ? ownedRoot(window, roots) : null;
            if (!hasVisibleTaskOnDisplay(tasks, id)) {
                if (root != null && root.topActivity != null && root.token != null
                        && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                    LiveTaskTransaction transactions = new LiveTaskTransaction();
                    transactions.show(root.token, LiveCanvasPolicy.needsTaskRevealTransition(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT));
                    if (wantsFocus) tasks.focusDisplay(id, host, window.user);
                    Log.i("WorkbenchLive", "FRAME_RECOVERY_SHOW display=" + id + " task=" + root.id);
                    return true;
                }
                if (window.recovery.tryBeginFocusRecovery(nowMs)) {
                    String expectedWindowId = window.windowId;
                    int restoreFocus = wantsFocus ? id : -1;
                    recoveryScheduler.execute(() -> recoverEmptyDisplay(
                            id, window, expectedWindowId, restoreFocus, "FRAME_EMPTY_RESTORE", null, expectedFocusGen));
                    Log.i("WorkbenchLive", "FRAME_RECOVERY_RELAUNCH display=" + id);
                    return true;
                }
                return false;
            }
            if (root == null || root.id != window.taskId || !Objects.equals(root.token, window.taskToken)) {
                return false;
            }
            if (LiveCanvasPolicy.needsTaskRevealTransition(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT) && root.token != null) {
                LiveTaskTransaction transactions = new LiveTaskTransaction();
                Object hide = transactions.create();
                transactions.setHidden(hide, root.token, true);
                window.frameRecoveryRequested = true;
                try { transactions.apply(hide); }
                finally { transactions.show(root.token, true); }
                if (wantsFocus) tasks.focusDisplay(id, host, window.user);
                Log.i("WorkbenchLive", "FRAME_RECOVERY display=" + id + " task=" + root.id);
                return true;
            }
            if (wantsFocus) tasks.focusDisplay(id, host, window.user);
            Log.i("WorkbenchLive", "FRAME_RECOVERY_FOCUS display=" + id + " task=" + root.id);
            return true;
        } catch (Exception | LinkageError failure) {
            Log.w("WorkbenchLive", "Frame recovery failed display=" + id, failure);
            return false;
        }
    }

    synchronized DesktopGestureMonitor.HotReturnResult tryHotReturnFromPhysicalDisplay(
            int foregroundTaskId, String foregroundPackage) {
        if (!stagePresented || windows.isEmpty() || host < 0
                || foregroundTaskId < 0 || foregroundPackage == null || foregroundPackage.isEmpty()) {
            return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
        Window target = null;
        ComponentName targetComponent = null;
        for (Window window : windows.values()) {
            if (window == null || !window.active || !window.surfaceAttached || !window.hasUsableSurface()
                    || window.area != null || window.restoringPhysicalRoot || window.user != ownerUser) {
                continue;
            }
            if (!matchesPhysicalHandoff(window.physicalHandoff, window.displayId(), window.user,
                    foregroundTaskId, window.taskToken)) {
                continue;
            }
            ComponentName component = ComponentName.unflattenFromString(window.component);
            if (component != null && foregroundPackage.equals(component.getPackageName())) {
                target = window;
                targetComponent = component;
                break;
            }
        }
        if (target == null || targetComponent == null) {
            return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
        int id = target.displayId();
        boolean movedToVirtual = false;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!tasks.rootsOnDisplay(id).isEmpty()) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            List<LiveTaskCompat.Root> roots = tasks.roots();
            LiveTaskCompat.Root stageRoot = null;
            LiveTaskCompat.Root appRoot = null;
            for (LiveTaskCompat.Root root : roots) {
                if (root.displayId != 0) continue;
                if (isHostRoot(root, host) && root.token != null) {
                    stageRoot = root;
                } else if (root.id == target.taskId && root.userId == target.user
                        && target.taskToken != null && target.taskToken.equals(root.token)
                        && root.visible && root.focused
                        && root.baseActivity != null
                        && foregroundPackage.equals(root.baseActivity.getPackageName())) {
                    appRoot = root;
                }
            }
            if (stageRoot == null || appRoot == null) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            if (!recentTasks.restoreMovedTask(targetComponent, target.taskId, target.taskToken,
                    id, null, false, target.user, null, true, true)) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            LiveTaskCompat.Root arrived = ownedRoot(target, tasks.rootsOnDisplay(id), true);
            if (arrived == null) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            movedToVirtual = true;
            rememberTask(target, arrived);
            syncWindowStatusBarInset(target, arrived);
            target.physicalHandoff = null;
            target.restorePending = false;
            if (LiveFocusPolicy.restoreTaskFocusability(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                recentTasks.restoreFocusability(arrived.token);
            }
            if (power != null) power.focus(id);
            focusedDisplay = -1;
            final int expectedHostId = stageRoot.id;
            final Object expectedHostToken = stageRoot.token;
            boolean stageFront = LiveTaskHandoff.bringHostStageToFront(expectedHostId, expectedHostToken,
                    () -> verifyHostStageOnMainDisplay(tasks, expectedHostId, expectedHostToken));
            Log.i("WorkbenchLive", "HOT_RETURN_PHYSICAL display=" + id + " task=" + arrived.id
                    + " stage=" + expectedHostId + " stageFront=" + stageFront);
            IStageSession client = playerSession;
            if (stageFront && client != null) {
                try { client.onGestureReturn(id); }
                catch (android.os.RemoteException | RuntimeException ignored) {
                    // A failed callback must not launch the already visible host a second time.
                }
            }
            return stageFront
                    ? DesktopGestureMonitor.HotReturnResult.HANDLED
                    : DesktopGestureMonitor.HotReturnResult.FALLBACK_MOVED;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Hot return from physical display failed display=" + id, error);
            if (!movedToVirtual) {
                try {
                    LiveTaskCompat check = LiveTaskCompat.connect();
                    if (ownedRoot(target, check.rootsOnDisplay(id), true) != null) {
                        movedToVirtual = true;
                    }
                } catch (Exception | LinkageError ignored) {}
            }
            return movedToVirtual
                    ? DesktopGestureMonitor.HotReturnResult.FALLBACK_MOVED
                    : DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
    }

    private LiveTaskCompat.Root verifyHostStageOnMainDisplay(LiveTaskCompat tasks, int expectedHostId,
            Object expectedHostToken) throws ReflectiveOperationException {
        for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(0)) {
            if (isHostRoot(root, expectedHostId)
                    && expectedHostToken != null && expectedHostToken.equals(root.token)) {
                return root;
            }
        }
        return null;
    }

    /** Move one session-owned task to physical display 0 foreground so the user can view protected screens. */
    synchronized Bundle openOnPhysicalDisplay(int id) {
        handoffEpoch++;
        Bundle result = new Bundle();
        Window window = windows.get(id);
        if (window == null) {
            result.putString("detail", "当前窗口尚未打开");
            return result;
        }
        ComponentName component = ComponentName.unflattenFromString(window.component);
        if (component == null) {
            result.putString("detail", "当前窗口信息无效");
            return result;
        }
        cancelActiveTouches(id);
        window.physicalHandoffInProgress = true;
        window.recordSelfMutation(SystemClock.uptimeMillis());
        try {
            if (!window.active) {
                ensureWindowWatchers();
                Bundle resumed = changeActive(new int[]{id}, true, false);
                syncWindowWatchers();
                if (!resumed.getBoolean("success")) {
                    String detail = resumed.getString("detail");
                    result.putString("detail", detail != null && !detail.isEmpty() ? detail : "恢复窗口状态失败");
                    return result;
                }
            }
            TaskHandoff.ForegroundResult handoff = LiveTaskHandoff.openOnPhysicalDisplay(
                    id, window.user, component.getPackageName(), window.taskId, window.taskToken, window.inputTokens,
                    root -> isVisibleHost(root, host));
            if (!handoff.movedToMain || handoff.task == null) {
                result.putString("detail", "未找到可移出的应用窗口");
                return result;
            }
            TaskHandoff.Task moved = handoff.task;
            // Once moveToMain has submitted the move, preserve the original verified reclaim identity
            // and pending state even if post-move verification or bringing to front failed so Stage
            // can safely verify/reclaim or offer tap-to-retry without losing the moved task.
            window.consumeAppliedTopInsetToken();
            int oldTaskId = window.taskId;
            window.taskId = moved.id;
            window.taskToken = moved.token;
            orientationWatcher.trackTask(oldTaskId, moved.id);
            window.restorePending = true;
            window.recordSelfMutation(SystemClock.uptimeMillis());
            focusedDisplay = -1;
            result.putInt("taskId", moved.id);
            result.putBoolean("movedToMain", true);
            if (!handoff.broughtToFront) {
                String message = unwrapErrorMessage(handoff.failure);
                result.putString("detail", message != null && !message.isEmpty() ? message : "未能将应用置顶到原屏幕");
                Log.w("WorkbenchLive", "Open on physical display moved task but failed to bring to front display="
                        + id + " task=" + moved.id + " pkg=" + component.getPackageName()
                        + " user=" + window.user, handoff.failure);
                return result;
            }
            window.physicalHandoff = moved;
            result.putBoolean("success", true);
            Log.i("WorkbenchLive", "OPEN_ON_PHYSICAL display=" + id + " task=" + moved.id
                    + " pkg=" + component.getPackageName() + " user=" + window.user);
        } catch (Exception | LinkageError error) {
            String message = unwrapErrorMessage(error);
            result.putString("detail", message != null && !message.isEmpty() ? message : "暂时无法在原屏幕打开");
            Log.w("WorkbenchLive", "Open on physical display failed display=" + id, error);
        } finally {
            window.physicalHandoffInProgress = false;
            window.recordSelfMutation(SystemClock.uptimeMillis());
        }
        return result;
    }

    private static String unwrapErrorMessage(Throwable error) {
        if (error == null) return null;
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage();
    }

    private void handoffTasksForBackground() {
        if (!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) return;
        handoffEpoch++;
        backgroundHandoffInFlight = true;
        long now = SystemClock.uptimeMillis();
        for (Window window : windows.values()) window.recordSelfMutation(now);
        try {
            Map<Integer, Integer> owned = new java.util.HashMap<>();
            java.util.Set<Object> inputTokens = new java.util.HashSet<>();
            for (Window window : windows.values()) {
                window.consumeAppliedTopInsetToken();
                owned.put(window.displayId(), window.user);
                inputTokens.addAll(window.inputTokens);
            }
            if (!owned.isEmpty()) {
                // Keep paused side-rail tasks hidden while moving them behind display 0;
                // returnBehind clears hidden and restores inputTokens only after ordering them
                // behind the foreground task, avoiding spurious onRestart/onStart splash ads.
                LiveTaskHandoff.returnBehind(owned, inputTokens);
                Log.i("WorkbenchLive", "BACKGROUND_HANDOFF displays=" + owned.keySet());
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to hand off tasks for background", error);
            try {
                LiveWindowActivity.Result restored = LiveWindowActivity.restoreForBackground(
                        new ArrayList<LiveWindowActivity.Window>(windows.values()), new LiveTaskVisibility());
                if (!restored.success) {
                    Log.w("WorkbenchLive", "Unable to release paused tasks for background: " + restored.detail);
                }
            } catch (Exception | LinkageError restoreError) {
                Log.w("WorkbenchLive", "Fallback paused-task restore failed", restoreError);
            }
        } finally {
            backgroundHandoffInFlight = false;
            long endNow = SystemClock.uptimeMillis();
            for (Window window : windows.values()) window.recordSelfMutation(endNow);
        }
    }

    private List<LiveTaskCompat.Root> parkedTaskSnapshot(boolean presented) {
        if (!presented && !windows.isEmpty()) {
            List<LiveTaskCompat.Root> snapshot = java.util.Collections.emptyList();
            try {
                snapshot = LiveTaskCompat.connect().roots();
                for (Window window : windows.values()) {
                    LiveTaskCompat.Root root = ownedRoot(window, snapshot);
                    if (root != null) rememberTask(window, root);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to read tasks before parking display surfaces", error);
            }
            handoffTasksForBackground();
            return snapshot;
        }
        return java.util.Collections.emptyList();
    }

    private ReclaimOutcome resumePresentation(Window window, boolean deferWhenHostHidden,
                                              long[] revealAtNanos) throws Exception {
        if (!window.surfaceAttached) {
            // If the host recreated its TextureView, rebind() will supply the new queue
            // and finish any task recovery while keeping this display.
            if (!window.surface.isValid()) return ReclaimOutcome.PRESENT;
            if (revealAtNanos != null && revealAtNanos.length > 0 && revealAtNanos[0] == 0L) {
                revealAtNanos[0] = System.nanoTime();
            }
            window.display.setSurface(window.surface);
            window.surfaceAttached = true;
        }
        if (!window.restorePending) return ReclaimOutcome.PRESENT;

        LiveTaskCompat tasks = LiveTaskCompat.connect();
        ReclaimOutcome outcome = reclaimWindowTask(window, tasks, isHostVisible(tasks), revealAtNanos);
        if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE && deferWhenHostHidden) return outcome;
        if (outcome != ReclaimOutcome.PRESENT && outcome != ReclaimOutcome.RECLAIMED)
            throw new IllegalStateException("无法核实当前应用任务");
        window.restorePending = false;
        return outcome;
    }

    private ReclaimOutcome reclaimWindowTask(Window window, LiveTaskCompat tasks, boolean hostVisible)
            throws Exception {
        return reclaimWindowTask(window, tasks, hostVisible, null);
    }

    private ReclaimOutcome reclaimWindowTask(Window window, LiveTaskCompat tasks, boolean hostVisible,
                                             long[] revealAtNanos)
            throws Exception {
        int id = window.displayId();
        if (window.restoringPhysicalRoot) return ReclaimOutcome.MISSING;
        TaskHandoff.Task handoff = window.physicalHandoff;
        List<LiveTaskCompat.Root> destination = tasks.rootsOnDisplay(id);
        if (hostVisible) window.physicalHandoff = null;
        LiveTaskCompat.Root root = ownedRoot(window, destination);
        if (root != null) {
            rememberTask(window, root);
            syncWindowStatusBarInset(window, root);
            return pauseForPresentation(window, null) ? ReclaimOutcome.PRESENT : ReclaimOutcome.MISSING;
        }
        if (destination.isEmpty()) {
            if (!hostVisible) return ReclaimOutcome.HOST_NOT_VISIBLE;
            ComponentName component = ComponentName.unflattenFromString(window.component);
            boolean hotPhysicalReturn = matchesPhysicalHandoff(
                    handoff, id, window.user, window.taskId, window.taskToken);
            if (component != null && recentTasks.restoreMovedTask(
                    component, window.taskId, window.taskToken, id, window.area, !window.active, window.user,
                    revealAtNanos, hotPhysicalReturn)) {
                root = ownedRoot(window, tasks.rootsOnDisplay(id), true);
                if (root != null) {
                    rememberTask(window, root);
                    syncWindowStatusBarInset(window, root);
                    // The Stage requests focus after the restore reply. Waking the
                    // display here can black out the game during Surface reattachment.
                    if (window.active && LiveFocusPolicy.restoreTaskFocusability(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                        recentTasks.restoreFocusability(root.token);
                    }
                    Log.i("WorkbenchLive", "STAGE_RECLAIM display=" + id + " task=" + root.id);
                    return pauseForPresentation(window, root.token) ? ReclaimOutcome.RECLAIMED : ReclaimOutcome.MISSING;
                }
            } else if (component != null && matchesPhysicalHandoff(handoff, id, window.user, window.taskId, window.taskToken)) {
                if (!window.active || !window.hasUsableSurface()) {
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                List<LiveTaskCompat.Root> roots = tasks.roots();
                if (physicalRootFinishing(handoff, roots)) {
                    // Stage can resume before the exiting task has left display 0. Keep the
                    // exact identity for the bounded resume retry, never launch over it.
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                if (!canReopenPhysicalRoot(handoff, component.getPackageName(), roots))
                    return ReclaimOutcome.MISSING;
                if (!window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) {
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                // A root Back can finish the task outright. Reuse this display, never another
                // same-package task, and keep the potentially slow cold launch off the Binder lock.
                String windowId = window.windowId;
                window.restoringPhysicalRoot = true;
                recoveryScheduler.execute(() -> recoverEmptyDisplay(id, window, windowId, -1,
                        "PHYSICAL_ROOT_RESTORE", handoff));
            }
        }
        return ReclaimOutcome.MISSING;
    }

    static boolean matchesPhysicalHandoff(TaskHandoff.Task handoff, int displayId, int user, int taskId, Object token) {
        return handoff != null && handoff.display == displayId && handoff.user == user
                && handoff.id == taskId && handoff.token != null && handoff.token.equals(token);
    }

    static boolean physicalRootFinishing(TaskHandoff.Task handoff, List<LiveTaskCompat.Root> roots) {
        for (LiveTaskCompat.Root root : roots) {
            if (root.id == handoff.id && root.displayId == 0 && root.userId == handoff.user
                    && handoff.token.equals(root.token) && root.topActivity == null) return true;
        }
        return false;
    }

    static boolean canReopenPhysicalRoot(TaskHandoff.Task handoff, String pkg, List<LiveTaskCompat.Root> roots) {
        if (handoff == null || handoff.token == null || handoff.id < 0 || handoff.display <= 0
                || pkg == null || roots == null) return false;
        for (LiveTaskCompat.Root root : roots) {
            if (root.displayId == handoff.display || root.id == handoff.id || handoff.token.equals(root.token))
                return false;
            if (root.userId == handoff.user && ((root.baseActivity != null && pkg.equals(root.baseActivity.getPackageName()))
                    || (root.topActivity != null && pkg.equals(root.topActivity.getPackageName())))) return false;
        }
        return true;
    }

    private boolean pauseForPresentation(Window window, Object reclaimedToken) {
        if (window.active || !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) return true;
        try {
            Object reveal = reclaimedToken != null && window.area == null && window.surfaceAttached
                    && StageReclaimPolicy.needsRevealBeforePause(Build.MANUFACTURER, Build.DEVICE,
                            Build.VERSION.SDK_INT, window.restorePending) ? reclaimedToken : null;
            LiveWindowActivity.Result paused = LiveWindowActivity.reapplyActive(
                    new ArrayList<LiveWindowActivity.Window>(windows.values()),
                    new int[]{window.displayId()}, false, new LiveTaskVisibility(reveal));
            if (paused.success) return true;
            // A failed hide may roll back to an active window.
            if (window.active && stagePresented) ensureWindowWatchers();
            window.restorePending = true;
            Log.w("WorkbenchLive", "Unable to restore paused presentation: " + paused.detail);
        } catch (Exception | LinkageError error) {
            window.restorePending = true;
            Log.w("WorkbenchLive", "Unable to restore paused presentation", error);
        }
        return false;
    }

    private static LiveTaskCompat.Root ownedRoot(Window window, List<LiveTaskCompat.Root> roots) {
        return ownedRoot(window, roots, window.restorePending);
    }

    private static LiveTaskCompat.Root ownedRoot(Window window, List<LiveTaskCompat.Root> roots,
                                                 boolean requireExactIfKnown) {
        ComponentName component = ComponentName.unflattenFromString(window.component);
        if (component == null) return null;
        if (!PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT)) {
            LiveTaskCompat.Root candidate = null;
            boolean ambiguous = false;
            for (LiveTaskCompat.Root root : roots) {
                if (root.displayId != window.displayId() || root.userId != window.user
                        || root.baseActivity == null
                        || !component.getPackageName().equals(root.baseActivity.getPackageName())) continue;
                if (root.id == window.taskId) return root;
                if (candidate != null) ambiguous = true;
                candidate = root;
            }
            return ambiguous ? null : candidate;
        }
        return matchOwnedRoot(
                window.displayId(),
                window.user,
                component.getPackageName(),
                window.taskId,
                window.taskToken,
                requireExactIfKnown,
                roots,
                root -> root.baseActivity == null ? null : root.baseActivity.getPackageName());
    }

    static LiveTaskCompat.Root matchOwnedRoot(int displayId, int userId, String packageName,
                                              int expectedTaskId, Object expectedToken,
                                              boolean requireExactIfKnown,
                                              List<LiveTaskCompat.Root> roots,
                                              LiveTaskHandoff.PackageResolver packageResolver) {
        if (packageName == null || roots == null || packageResolver == null) return null;
        boolean hasExpectedId = expectedTaskId >= 0;
        boolean hasExpectedToken = expectedToken != null;
        if (requireExactIfKnown && hasExpectedId != hasExpectedToken) return null;
        boolean hasExpectedIdentity = hasExpectedId && hasExpectedToken;
        LiveTaskCompat.Root found = null;
        boolean ambiguous = false;
        for (LiveTaskCompat.Root root : roots) {
            if (root == null || root.displayId != displayId || root.userId != userId || root.token == null) continue;
            if (!packageName.equals(packageResolver.packageName(root))) continue;
            if (hasExpectedIdentity) {
                if (root.id == expectedTaskId && Objects.equals(expectedToken, root.token)) {
                    return root;
                }
                if (requireExactIfKnown) continue;
            }
            if (found != null) ambiguous = true;
            found = root;
        }
        if (requireExactIfKnown && hasExpectedIdentity) return null;
        return ambiguous ? null : found;
    }

    private void rememberTask(Window window, LiveTaskCompat.Root task) {
        int previous = window.taskId;
        window.taskId = task.id;
        window.taskToken = task.token;
        window.recordSelfMutation(SystemClock.uptimeMillis());
        orientationWatcher.trackTask(previous, task.id);
    }

    private void onTrackedTaskEvent(int taskId, int reportedDisplayId,
                                    ExternalTaskActivationPolicy.EventKind kind) {
        if (taskId < 0 || !stagePresented || backgroundHandoffInFlight) return;
        PendingExternalActivation existing = pendingExternalActivations.get(taskId);
        if (existing != null) {
            existing.merge(kind);
            return;
        }
        PendingExternalActivation created = new PendingExternalActivation(kind);
        PendingExternalActivation raced = pendingExternalActivations.putIfAbsent(taskId, created);
        if (raced != null) {
            raced.merge(kind);
            return;
        }
        try {
            recoveryScheduler.schedule(() -> {
                PendingExternalActivation entry = pendingExternalActivations.remove(taskId);
                if (entry != null) {
                    processExternalTaskActivation(taskId, entry.kind);
                }
            }, ExternalTaskActivationPolicy.EVENT_COALESCE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (RuntimeException rejected) {
            pendingExternalActivations.remove(taskId, created);
        }
    }

    private void processExternalTaskActivation(int taskId, ExternalTaskActivationPolicy.EventKind kind) {
        synchronized (handoffLock) {
            final Window target;
            final ExternalTaskActivationPolicy.WindowState state;
            final boolean presentedSnapshot;
            final boolean handoffInFlightSnapshot;
            final int focusedSnapshot;
            final long startEpoch;
            final ComponentName targetComponent;
            final LiveCanvasArea targetArea;
            final int targetUser;
            final java.util.Set<Object> targetInputTokens;
            synchronized (this) {
                target = findWindowByTaskId(taskId);
                presentedSnapshot = stagePresented;
                handoffInFlightSnapshot = backgroundHandoffInFlight;
                focusedSnapshot = focusedDisplay;
                startEpoch = handoffEpoch;
                if (target == null || !presentedSnapshot || handoffInFlightSnapshot) return;
                targetComponent = ComponentName.unflattenFromString(target.component);
                if (targetComponent == null) return;
                targetArea = target.area;
                targetUser = target.user;
                targetInputTokens = new java.util.HashSet<>(target.inputTokens);
                state = new ExternalTaskActivationPolicy.WindowState(
                        target.windowId, target.displayId(), targetComponent.getPackageName(),
                        target.user, target.taskId, target.taskToken, target.active,
                        target.surfaceAttached && target.hasUsableSurface(),
                        target.restorePending, target.restoringPhysicalRoot,
                        target.physicalHandoff != null, target.physicalHandoffInProgress,
                        target.lastSelfMutationUptimeMs, target.lastActivationNotifyUptimeMs);
            }
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            long nowMs = SystemClock.uptimeMillis();
            if (!ExternalTaskActivationPolicy.canProceed(
                    presentedSnapshot, handoffInFlightSnapshot, nowMs, requireToken, state)) {
                return;
            }
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                boolean hostVisible = isHostVisible(tasks);
                List<LiveTaskCompat.Root> allRoots = tasks.roots();
                ExternalTaskActivationPolicy.Decision decision = ExternalTaskActivationPolicy.decide(
                        presentedSnapshot, hostVisible, handoffInFlightSnapshot, focusedSnapshot,
                        kind, SystemClock.uptimeMillis(), requireToken, state, snapshotRoots(allRoots));
                if (decision.action == ExternalTaskActivationPolicy.Action.IGNORE) return;

                if (decision.action == ExternalTaskActivationPolicy.Action.RECLAIM_HIDDEN_AND_SELECT) {
                    final IStageSession client;
                    final long frameAfterNanos;
                    final LiveTaskCompat.Root arrivedRoot;
                    synchronized (this) {
                        if (handoffEpoch != startEpoch || windows.get(decision.displayId) != target
                                || !stagePresented || backgroundHandoffInFlight || target.restorePending
                                || target.restoringPhysicalRoot || target.physicalHandoff != null
                                || target.physicalHandoffInProgress || !target.hasUsableSurface()
                                || target.active || target.taskId != decision.taskId
                                || (requireToken && !Objects.equals(target.taskToken, decision.taskToken))
                                || !isHostVisible(tasks)) {
                            return;
                        }
                        boolean moved = recentTasks.moveHiddenTaskToEmptyOwnedDisplay(
                                targetComponent, decision.taskId, decision.taskToken,
                                0, decision.displayId, targetArea, targetUser);
                        if (!moved) return;
                        LiveTaskCompat.Root found = null;
                        for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(decision.displayId)) {
                            if (root.id == decision.taskId && root.userId == targetUser
                                    && root.baseActivity != null
                                    && targetComponent.getPackageName().equals(root.baseActivity.getPackageName())
                                    && (!requireToken || Objects.equals(decision.taskToken, root.token))) {
                                found = root;
                                break;
                            }
                        }
                        arrivedRoot = found;
                        if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                            Object primaryToken = arrivedRoot != null ? arrivedRoot.token : decision.taskToken;
                            if (primaryToken != null) {
                                try { recentTasks.restoreFocusability(primaryToken); }
                                catch (Exception | LinkageError ignored) {}
                            }
                            for (Object token : targetInputTokens) {
                                if (token != null && !token.equals(primaryToken)) {
                                    try { recentTasks.restoreFocusability(token); }
                                    catch (Exception | LinkageError ignored) {}
                                }
                            }
                        }
                        if (arrivedRoot != null) rememberTask(target, arrivedRoot);
                        target.active = true;
                        long now = SystemClock.uptimeMillis();
                        target.recordSelfMutation(now);
                        target.lastActivationNotifyUptimeMs = now;
                        focusedDisplay = -1;
                        focusGeneration++;
                        if (power != null) power.focus(decision.displayId);
                        ensureWindowWatchers();
                        frameAfterNanos = System.nanoTime();
                        client = playerSession;
                    }
                    syncWindowStatusBarInset(target, arrivedRoot);
                    Log.i("WorkbenchLive", "EXTERNAL_TASK_RECLAIM display=" + decision.displayId
                            + " window=" + decision.windowId + " task=" + decision.taskId + " event=" + kind);
                    if (client != null) {
                        try {
                            client.onExternalWindowActivated(
                                    decision.displayId, decision.windowId, true, frameAfterNanos);
                        } catch (Exception ignored) {}
                    }
                    return;
                }

                if (decision.action == ExternalTaskActivationPolicy.Action.SELECT_IN_PLACE) {
                    boolean resumed = false;
                    long frameAfterNanos = System.nanoTime();
                    final IStageSession client;
                    synchronized (this) {
                        if (handoffEpoch != startEpoch || windows.get(decision.displayId) != target
                                || !stagePresented || backgroundHandoffInFlight || target.restorePending
                                || target.restoringPhysicalRoot || target.physicalHandoff != null
                                || target.physicalHandoffInProgress || target.taskId != decision.taskId) {
                            return;
                        }
                        if (decision.needsResume && !target.active) {
                            ensureWindowWatchers();
                            Bundle wake = changeActive(new int[]{decision.displayId}, true, true, false);
                            syncWindowWatchers();
                            if (!wake.getBoolean("success")) return;
                            resumed = true;
                            frameAfterNanos = System.nanoTime();
                        }
                        long now = SystemClock.uptimeMillis();
                        target.recordSelfMutation(now);
                        target.lastActivationNotifyUptimeMs = now;
                        if (power != null) power.focus(decision.displayId);
                        client = playerSession;
                    }
                    Log.i("WorkbenchLive", "EXTERNAL_TASK_SELECT display=" + decision.displayId
                            + " window=" + decision.windowId + " task=" + decision.taskId
                            + " resumed=" + resumed + " event=" + kind);
                    if (client != null) {
                        try {
                            client.onExternalWindowActivated(
                                    decision.displayId, decision.windowId, resumed, frameAfterNanos);
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to handle external task activation task=" + taskId, error);
            }
        }
    }

    private Window findWindowByTaskId(int taskId) {
        if (taskId < 0) return null;
        for (Window window : windows.values()) {
            if (window != null && window.taskId == taskId) return window;
        }
        return null;
    }
    private Bundle changeActive(int[] displayIds,boolean active,boolean wake){
        return changeActive(displayIds,active,wake,false);
    }
    private Bundle changeActive(int[] displayIds,boolean active,boolean wake,boolean force){
        if(!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)){
            Bundle unsupported=new Bundle();
            unsupported.putBoolean("success",active);
            unsupported.putString("detail",active?"当前系统版本保持窗口活跃":"当前系统版本不支持暂停侧栏窗口");
            return unsupported;
        }
        if(!active&&displayIds!=null)for(int id:displayIds)cancelActiveTouches(id);
        long mutationStart = SystemClock.uptimeMillis();
        if (displayIds != null) {
            for (int id : displayIds) {
                Window w = windows.get(id);
                if (w != null) w.recordSelfMutation(mutationStart);
            }
        }
        // Wake sleeping owned virtual displays before applying task reveal transitions so
        // WindowManager / SurfaceFlinger does not drop or stall the first post-wake frame.
        if(active&&wake&&power!=null&&displayIds!=null){
            for(int id:displayIds)if(windows.containsKey(id))power.focus(id);
        }
        LiveWindowActivity.Result changed;
        try{
            int[] target=displayIds==null?null:displayIds.clone();
            List<LiveWindowActivity.Window> list=new ArrayList<LiveWindowActivity.Window>(windows.values());
            LiveTaskVisibility visibility = new LiveTaskVisibility();
            if (active && stagePresented && !force) {
                changed = LiveWindowActivity.resume(list, target, visibility,
                        () -> reclaimDisplacedTasksBeforeResume(target));
            } else {
                changed = force ? LiveWindowActivity.reapplyActive(list, target, active, visibility)
                        : LiveWindowActivity.setActive(list, target, active, visibility);
            }
        }catch(Exception|LinkageError error){
            Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();
            changed=new LiveWindowActivity.Result(false,"窗口状态事务不可用："+cause);
        }
        Bundle result=new Bundle();result.putBoolean("success",changed.success);result.putString("detail",changed.detail);
        result.putBoolean("stateChanged",changed.stateChanged);
        int[] changedDisplays=changed.changedDisplays();
        if(changed.success||changedDisplays.length>0)result.putIntArray("changedDisplays",changedDisplays);
        int[] emptyDisplays=changed.emptyDisplays();
        int[] missing=changed.missingDisplays();
        if(!changed.success&&(emptyDisplays.length>0||missing.length>0)){
            result.putIntArray("emptyDisplays",emptyDisplays);
            result.putIntArray("missingDisplays",missing);
        }
        if (changed.emptyDisplay > 0 && wake && canPresentInput(changed.emptyDisplay)) {
            Window window = windows.get(changed.emptyDisplay);
            if (!window.active) result.putString("emptyWindowId", window.windowId);
        }
        if(changed.success&&active&&wake&&power!=null)for(int id:displayIds)if(windows.containsKey(id))power.focus(id);
        long mutationEnd = SystemClock.uptimeMillis();
        if (displayIds != null) {
            for (int id : displayIds) {
                Window w = windows.get(id);
                if (w != null) w.recordSelfMutation(mutationEnd);
            }
        }
        Log.i("WorkbenchLive","SET_ACTIVE active="+active+" success="+changed.success+" "+changed.detail);
        return result;
    }
    private void restoreBeforeHandoff(List<Window> candidates){
        List<Integer> paused=new ArrayList<>();
        for(Window window:candidates)if(!window.active)paused.add(window.displayId());
        if(paused.isEmpty())return;
        int[] displays=new int[paused.size()];for(int i=0;i<displays.length;i++)displays[i]=paused.get(i);
        Bundle restored=changeActive(displays,true,false);
        if(!restored.getBoolean("success")){
            int[] empty=restored.getIntArray("emptyDisplays");
            if(empty!=null&&empty.length>0){
                int[] surviving=new int[displays.length];
                int count=0;
                for(int id:displays){
                    boolean missing=false;
                    for(int emptyId:empty)if(emptyId==id){missing=true;break;}
                    if(!missing)surviving[count++]=id;
                }
                if(count>0)restored=changeActive(java.util.Arrays.copyOf(surviving,count),true,false);
            }
        }
        if(!restored.getBoolean("success"))Log.w("WorkbenchLive","Unable to restore paused tasks before handoff: "+restored.getString("detail"));
    }

    /** Return one owned window to the background without terminating any application tasks. */
    synchronized boolean returnWindow(int id, String expectedWindowId) {
        handoffEpoch++;
        if (id <= 0 || expectedWindowId == null || expectedWindowId.isEmpty()) return false;
        Window window = windows.get(id);
        if (window == null) return true;
        if (!expectedWindowId.equals(window.windowId)) return false;
        cancelActiveTouches(id);
        if (!clearWindowStatusBarInset(window, id)) return false;
        Map<Integer, Integer> owned = java.util.Collections.singletonMap(id, window.user);
        LegacyHandoff legacy = null;
        try {
            if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                if (!window.active && !changeActive(new int[]{id}, true, false).getBoolean("success"))
                    return false;
                LiveTaskHandoff.returnBehind(owned, window.inputTokens);
            } else {
                legacy = prepareLegacyHandoff(owned, true);
                if (!legacy.success) return false;
            }
            return LiveStageCleanup.WINDOW_RETURNED.equals(remove(id, false));
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to return window display=" + id, error);
            return false;
        } finally {
            if (legacy != null) restoreLegacyForeground(legacy);
        }
    }

    synchronized String remove(int id) {
        handoffEpoch++;
        return remove(id,true);
    }

    /** Non-destructive release for a verified-empty display: never removes tasks or force-stops apps. */
    synchronized Bundle releaseEmpty(int id) {
        Bundle result = new Bundle();
        Window window = windows.get(id);
        EmptyDisplayRecovery.ReleaseStatus status = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() {
                        return window != null;
                    }

                    @Override public boolean isDisplayEmpty() throws Exception {
                        return LiveTaskCompat.connect().rootsOnDisplay(id).isEmpty();
                    }

                    @Override public boolean clearInset() {
                        if (window == null) return true;
                        Object appliedToken = window.appliedInsetToken;
                        if (appliedToken == null) return true;
                        if (clearWindowStatusBarInset(window, id)) return true;
                        // Task may already be gone; drop only local tracking when no task lives on this display.
                        LiveTaskTransaction.untrackTopInset(appliedToken);
                        window.consumeAppliedTopInsetToken();
                        return true;
                    }

                    @Override public void releaseDisplayOnly() {
                        cancelActiveTouches(id);
                        touchTracker.forget(id);
                        windows.remove(id);
                        cancelPostResizeRecovery(window);
                        if (focusedDisplay == id) focusedDisplay = -1;
                        if (power != null) power.forget(id);
                        orientationWatcher.forget(window.taskId);
                        secureWindowWatcher.untrackDisplay(id);
                        unregisterIdleWindowWatchers();
                        if (window.surfaceAttached) {
                            try { window.display.setSurface(null); } catch (Exception ignored) {}
                            window.surfaceAttached = false;
                        }
                        try { window.display.release(); }
                        finally {
                            if (window.area != null) window.area.close();
                            window.surface.release();
                        }
                        Log.i("WorkbenchLive", "RELEASE_EMPTY display=" + id + " window=" + window.windowId);
                    }
                });
        if (status == EmptyDisplayRecovery.ReleaseStatus.RELEASED
                || status == EmptyDisplayRecovery.ReleaseStatus.ALREADY_REMOVED) {
            result.putBoolean("success", true);
            result.putBoolean("released", status == EmptyDisplayRecovery.ReleaseStatus.RELEASED);
            result.putBoolean("alreadyRemoved", status == EmptyDisplayRecovery.ReleaseStatus.ALREADY_REMOVED);
            return result;
        }
        result.putBoolean("success", false);
        if (status == EmptyDisplayRecovery.ReleaseStatus.OCCUPIED) {
            result.putBoolean("occupied", true);
            result.putString("detail", "显示器已重新出现应用任务");
            Log.i("WorkbenchLive", "RELEASE_EMPTY_ABORTED display=" + id + " reason=occupied");
        } else {
            result.putString("detail", "无法核实显示器为空");
            Log.w("WorkbenchLive", "RELEASE_EMPTY_ABORTED display=" + id + " reason=" + status);
        }
        return result;
    }
    private String remove(int id,boolean keepHost) {
        return remove(id,keepHost,false);
    }
    private String remove(int id,boolean keepHost,boolean force) {
        boolean effectiveForce = force && PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT);
        if (effectiveForce && !keepHost) return forceRemove(id);
        cancelActiveTouches(id);
        touchTracker.forget(id);
        Window window=windows.get(id);
        if (window == null) return LiveStageCleanup.WINDOW_REMOVED;
        boolean insetCleared=clearWindowStatusBarInset(window,id);
        if(!keepHost){
            if(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(insetCleared,true)){
                Log.w("WorkbenchLive","ABORT_CLOSE display="+id+" reason=synthetic top inset removal failed");
                return LiveStageCleanup.INSET_CLEAR_FAILED;
            }
            windows.remove(id);
            cancelPostResizeRecovery(window);
            if(focusedDisplay==id)focusedDisplay=-1;
            if(power!=null)power.forget(id);
            orientationWatcher.forget(window.taskId);
            secureWindowWatcher.untrackDisplay(id);
            unregisterIdleWindowWatchers();
            try { window.display.release(); }
            finally { if(window.area!=null)window.area.close();window.surface.release(); }
            Log.i("WorkbenchLive","CLOSE display="+id);
            return LiveStageCleanup.WINDOW_RETURNED;
        }
        ComponentName component=ComponentName.unflattenFromString(window.component);
        String targetPackage=component==null?null:component.getPackageName();
        List<TaskTerminationPolicy.PeerWindow> peers=new ArrayList<>();
        java.util.Set<Integer> remainingTaskIds=new java.util.HashSet<>();
        for(Map.Entry<Integer,Window> entry:windows.entrySet()){
            if(entry.getKey()==id)continue;
            Window other=entry.getValue();
            ComponentName otherComponent=ComponentName.unflattenFromString(other.component);
            String otherPkg=otherComponent==null?null:otherComponent.getPackageName();
            if(otherPkg!=null)peers.add(new TaskTerminationPolicy.PeerWindow(otherPkg,other.user));
            if(other.taskId>=0)remainingTaskIds.add(other.taskId);
        }
        LiveTaskTermination.Result terminated=LiveTaskTermination.terminate(
                id,targetPackage,window.user,window.taskId,peers,remainingTaskIds);
        if(!insetCleared&&terminated.needsFallbackHandoff){
            insetCleared=clearWindowStatusBarInset(window,id);
        }
        if(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(insetCleared,terminated.needsFallbackHandoff)){
            Log.w("WorkbenchLive","ABORT_CLOSE display="+id+" pkg="+targetPackage
                    +" reason=inset removal and task termination both failed; keeping display for retry");
            return LiveStageCleanup.INSET_CLEAR_FAILED;
        }
        if(!insetCleared&&!terminated.needsFallbackHandoff){
            // Task was terminated/removed so no live container can escape to Display 0; drop stale token.
            Object staleToken=window.consumeAppliedTopInsetToken();
            if(staleToken!=null)LiveTaskTransaction.untrackTopInset(staleToken);
            if(window.taskToken!=null)LiveTaskTransaction.untrackTopInset(window.taskToken);
        }
        LegacyHandoff legacyHandoff = null;
        if (terminated.needsFallbackHandoff && !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
            legacyHandoff = prepareLegacyHandoff(java.util.Collections.singletonMap(id, window.user), false);
            if (!legacyHandoff.success) {
                Log.w("WorkbenchLive", "Legacy single-window handoff failed; releasing display best effort display=" + id);
            }
        }
        windows.remove(id);
        cancelPostResizeRecovery(window);
        if(focusedDisplay==id)focusedDisplay=-1;
        if(power!=null)power.forget(id);
        orientationWatcher.forget(window.taskId);
        secureWindowWatcher.untrackDisplay(id);
        unregisterIdleWindowWatchers();
        if (window.surfaceAttached) {
            try { window.display.setSurface(null); } catch (Exception ignored) {}
            window.surfaceAttached = false;
        }
        if(terminated.needsFallbackHandoff && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)){
            try{LiveTaskHandoff.returnBehind(java.util.Collections.singletonMap(id,window.user),window.inputTokens);}
            catch(Exception|LinkageError error){Log.w("WorkbenchLive","Unable to return remaining task behind host",error);}
        }
        try { window.display.release(); }
        finally { if(window.area!=null)window.area.close();window.surface.release(); }
        if (legacyHandoff != null) restoreLegacyForeground(legacyHandoff);
        Log.i("WorkbenchLive","CLOSE display="+id+" pkg="+targetPackage+" user="+window.user
                +" removedTasks="+terminated.removedTasks+" forceStopped="+terminated.forceStopped
                +" fallbackHandoff="+terminated.needsFallbackHandoff);
        return "应用已关闭";
    }

    private String forceRemove(int id) {
        if (!PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT)) {
            return remove(id, false, false);
        }
        Window window = windows.get(id);
        if (window == null) return LiveStageCleanup.WINDOW_REMOVED;
        try { cancelActiveTouches(id); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force touch cleanup failed", error); }
        touchTracker.forget(id);
        windows.remove(id);
        try { cancelPostResizeRecovery(window); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force resize cleanup failed", error); }
        if (focusedDisplay == id) focusedDisplay = -1;
        if (power != null) power.forget(id);
        orientationWatcher.forget(window.taskId);
        secureWindowWatcher.untrackDisplay(id);
        unregisterIdleWindowWatchers();
        try { window.display.release(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force display release failed", error); }
        if (window.area != null) {
            try { window.area.close(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force area release failed", error); }
        }
        try { window.surface.release(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force surface release failed", error); }
        Log.i("WorkbenchLive", "FORCE_CLOSE display=" + id);
        return LiveStageCleanup.WINDOW_RETURNED;
    }

    Bundle memory() {
        java.util.Set<String> packages = new java.util.LinkedHashSet<>();
        for (Window window : windows.values()) {
            ComponentName component = ComponentName.unflattenFromString(window.component);
            if (component != null) packages.add(component.getPackageName());
        }
        return MemorySampler.sample(context, packages);
    }

    // A manual refresh supplies a fresh handle for the same queue. Detaching first
    // can power the display off and stop the app even if both calls run back to back.
    synchronized boolean refreshSurface(int id,String windowId,Surface surface){
        Window w=windows.get(id);
        if(w==null||!w.windowId.equals(windowId)||!canPresentInput(id)||!w.active
                ||!w.hasUsableSurface()||surface==null||!surface.isValid())return false;
        w.display.setSurface(surface);
        Surface old=w.surface;
        w.surface=surface;
        old.release();
        return true;
    }

    synchronized Bundle rebind(String component,Surface surface){
        Bundle result=new Bundle();boolean adopted=false;
        try{
            if(surface==null||!surface.isValid())throw new IllegalArgumentException("画面 Surface 不可用");
            for(Window w:windows.values())if(w.windowId.equals(component)){
                cancelActiveTouches(w.displayId());
                if (w.surfaceAttached) {
                    w.display.setSurface(null);
                    w.surfaceAttached = false;
                }
                long[] revealAtNanos = { System.nanoTime() };
                if (stagePresented) {
                    w.display.setSurface(surface);
                    w.surfaceAttached = true;
                }
                Surface old = w.surface;
                w.surface = surface;
                adopted = true;
                old.release();
                if (stagePresented) resumePresentation(w, false, revealAtNanos);
                result.putBoolean("success",true);result.putBoolean("reusedTask",true);result.putInt("displayId",w.display.getDisplay().getDisplayId());
                result.putLong("frameAfterNanos", revealAtNanos[0]);
                result.putInt("bufferEdge",w.area==null?0:w.area.bufferEdge());
                result.putString("detail","已恢复应用画面");System.out.println("REBIND display="+w.display.getDisplay().getDisplayId()+" "+component);return result;
            }
            throw new IllegalStateException("应用窗口已移出");
        }catch(Exception | LinkageError e){result.putString("detail",e.toString());Log.e("WorkbenchLive","Surface rebind failed",e);return result;}
        finally{if(!adopted&&surface!=null)surface.release();}
    }

    // Resize may resume a paused window without going through setLiveWindowsActive.
    // Subscribe before it becomes visible, including when the last active peer just closed.
    private final LiveWindowActivity.BackendFactory resizeVisibility = () -> {
        ensureWindowWatchers();
        return new LiveTaskVisibility();
    };

    private LiveWindowActivity.Result runResize(List<Window> owned, int[] ids,
                                                LiveWindowActivity.CheckedOperation operation) {
        LiveWindowActivity.Result result = LiveWindowActivity.runResumed(owned, ids, resizeVisibility, operation);
        if (!result.success) unregisterIdleWindowWatchers();
        return result;
    }

    Bundle resizeOne(int id,int width,int height,int density,boolean fullscreen){
        Bundle result=new Bundle();result.putBoolean("resumed",false);Window w=windows.get(id);
        try{
            if(w==null||!CanvasSize.validLiveBounds(width,height)||density<100||density>640)throw new IllegalArgumentException("窗口参数无效");
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            boolean changed=w.width!=width||w.height!=height||w.density!=density;long[] frameAfter={0};
            LiveWindowActivity.Result resized=runResize(
                    new ArrayList<>(windows.values()),new int[]{id},()->{
                        if(changed)frameAfter[0]=fullscreen&&w.area==null&&PlatformCapabilities.usesLegacyFullscreenSurfaceReattach(Build.VERSION.SDK_INT)
                                ?reattachResizedSurface(w,width,height,density):resizeWindow(w,width,height,density);
                        w.width=width;w.height=height;w.density=density;
                        if(changed)syncWindowStatusBarInset(w,null);
                    });
            for(int display:resized.resumedDisplays())if(display==id)result.putBoolean("resumed",true);
            result.putBoolean("success",resized.success);
            result.putInt("displayId",id);
            if(resized.success&&changed){
                result.putLong("frameAfterNanos",frameAfter[0]);
                schedulePostResizeRecovery(w,id);
            }
            if(!resized.success)result.putString("detail",resized.detail);
        }catch(Exception e){result.putString("detail",e.toString());}return result;
    }
    Bundle reconfigureOne(int id,int width,int height,int density,boolean fullscreen,boolean ignoreSizeRestrictions){
        Window w=windows.get(id);
        if(w==null||!CanvasSize.validLiveBounds(width,height)||density<100||density>640){
            Bundle invalid=new Bundle();invalid.putString("detail","窗口参数无效");return invalid;
        }
        if(!stagePresented){
            Bundle parked=new Bundle();parked.putString("detail","工作台已暂离");return parked;
        }
        boolean targetIgnore=Build.VERSION.SDK_INT>=36&&ignoreSizeRestrictions&&w.area==null;
        if(Build.VERSION.SDK_INT<36||w.area!=null||w.ignoreSizeRestrictions==targetIgnore){
            return resizeOne(id,width,height,density,fullscreen);
        }
        Bundle result=new Bundle();result.putBoolean("resumed",false);
        int[] resultingDisplay={id};
        long[] frameAfter={0};
        try{
            LiveWindowActivity.Result swapped=runResize(
                    new ArrayList<>(windows.values()),new int[]{id},()->{
                        ComponentName component=ComponentName.unflattenFromString(w.component);
                        LiveTaskCompat tasks=LiveTaskCompat.connect();
                        List<LiveTaskCompat.Root> currentRoots=tasks.rootsOnDisplay(id);
                        LiveTaskCompat.Root root=currentRoots.size()==1?ownedRoot(w,currentRoots):null;
                        if(component==null||!isHostVisible(tasks)||root==null||root.token==null||w.surface==null||!w.surface.isValid()){
                            if(w.width!=width||w.height!=height||w.density!=density){
                                frameAfter[0]=resizeWindow(w,width,height,density);
                                w.width=width;w.height=height;w.density=density;
                                syncWindowStatusBarInset(w,root);
                            }
                            return;
                        }
                        VirtualDisplay oldDisplay=w.display;
                        Object wm=windowManagerCached();
                        boolean oldTrusted=LiveDisplay.isTrusted(oldDisplay);
                        if(oldTrusted)setDisplayImePolicy(wm,id,2);
                        boolean wasAttached;
                        synchronized(LiveWindowEngine.this){
                            wasAttached=w.surfaceAttached;
                            if(wasAttached){
                                oldDisplay.setSurface(null);
                                w.surfaceAttached=false;
                            }
                        }
                        VirtualDisplay newDisplay=null;
                        boolean committed=false;
                        try{
                            DisplayManager dm=context.getSystemService(DisplayManager.class);
                            LiveDisplay.Created createdDisplay=LiveDisplay.createResult(
                                    dm,component.getPackageName(),width,height,density,
                                    wasAttached?w.surface:null,virtualDisplayFlagsForDevice(),targetIgnore,playerSession,
                                    oldDisplay.getDisplay().getRefreshRate());
                            newDisplay=createdDisplay==null?null:createdDisplay.display;
                            boolean ignoreSizeApplied=createdDisplay!=null&&createdDisplay.ignoreSizeRestrictionsApplied;
                            if(newDisplay==null)throw new IllegalStateException("系统未创建应用显示器");
                            int newId=newDisplay.getDisplay().getDisplayId();
                            secureWindowWatcher.trackDisplay(newId);
                            boolean newTrusted=LiveDisplay.isTrusted(newDisplay);
                            LiveImePolicy newIme = LiveImePolicy.configure(newTrusted, imeOnPhone,
                                    policy -> setDisplayImePolicy(wm, newId, policy.value));
                            LiveTaskTransaction transactions=new LiveTaskTransaction();
                            boolean transitionReveal=LiveCanvasPolicy.needsTaskRevealTransition(
                                    Build.MANUFACTURER,Build.DEVICE,Build.VERSION.SDK_INT);
                            LiveTaskCompat.Root[] migratedRoot={null};
                            TaskRestore.run(new TaskRestore.Backend(){
                                @Override public void hide()throws Exception{
                                    Object tx=transactions.create();
                                    transactions.setHidden(tx,root.token,true);
                                    transactions.apply(tx);
                                }
                                @Override public void move()throws Exception{
                                    tasks.moveRootToDisplay(root,newId);
                                    for(LiveTaskCompat.Root candidate:tasks.rootsOnDisplay(newId)){
                                        if(candidate.id==root.id&&candidate.userId==w.user&&root.token.equals(candidate.token)){
                                            migratedRoot[0]=candidate;
                                            break;
                                        }
                                    }
                                    if(migratedRoot[0]==null)throw new IllegalStateException("显示器迁移后未找到目标任务");
                                }
                                @Override public void show()throws Exception{
                                    transactions.show(root.token,transitionReveal);
                                }
                            });
                            synchronized(LiveWindowEngine.this){
                                windows.remove(id);
                                w.display=newDisplay;
                                w.displaySecure=LiveDisplay.isSecure(newDisplay);
                                w.surfaceAttached=wasAttached;
                                w.width=width;w.height=height;w.density=density;
                                w.ignoreSizeRestrictions=ignoreSizeApplied&&newTrusted;
                                w.imePolicy=newIme;
                                rememberTask(w,migratedRoot[0]);
                                windows.put(newId,w);
                                secureWindowWatcher.untrackDisplay(id);
                                focusedDisplay=-1;
                                if(power!=null)power.forget(id);
                            }
                            committed=true;
                            resultingDisplay[0]=newId;
                            frameAfter[0]=System.nanoTime();
                            oldDisplay.release();
                            syncWindowStatusBarInset(w,migratedRoot[0]);
                            Log.i("WorkbenchLive","RECONFIGURE_DISPLAY old="+id+" new="+newId+" ignoreRestrictions="+w.ignoreSizeRestrictions);
                        }finally{
                            if(!committed){
                                if(newDisplay!=null){
                                    secureWindowWatcher.untrackDisplay(newDisplay.getDisplay().getDisplayId());
                                    try{newDisplay.setSurface(null);}catch(Exception ignored){}
                                    try{newDisplay.release();}catch(Exception ignored){}
                                }
                                synchronized(LiveWindowEngine.this){
                                    if(wasAttached&&!w.surfaceAttached&&w.surface.isValid()){
                                        oldDisplay.setSurface(w.surface);
                                        w.surfaceAttached=true;
                                    }
                                }
                                if(oldTrusted)setDisplayImePolicy(wm,id,w.imePolicy.value);
                            }
                        }
                    });
            for(int display:swapped.resumedDisplays())if(display==id)result.putBoolean("resumed",true);
            result.putBoolean("success",swapped.success);
            result.putInt("displayId",resultingDisplay[0]);
            if(swapped.success&&resultingDisplay[0]!=id&&w.imePolicy.phoneImeFailed(imeOnPhone))
                result.putBoolean("phoneImeFailed",true);
            if(swapped.success&&frameAfter[0]>0){
                result.putLong("frameAfterNanos",frameAfter[0]);
                schedulePostResizeRecovery(w,resultingDisplay[0]);
            }
            if(!swapped.success)result.putString("detail",swapped.detail);
        }catch(Exception e){result.putString("detail",e.toString());}
        return result;
    }
    Bundle resize(int width,int height,int density){
        Bundle result=new Bundle();result.putIntArray("resumedDisplays",new int[0]);List<Window> changed=new ArrayList<>();
        try{
            if(!CanvasSize.validLiveBounds(width,height)||density<100||density>640)throw new IllegalArgumentException("画布尺寸无效");
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            List<Window> targets=new ArrayList<>(windows.values());int[] displays=new int[targets.size()];
            for(int i=0;i<displays.length;i++)displays[i]=targets.get(i).displayId();
            LiveWindowActivity.Result resized=runResize(targets,displays,()->{
                        try{
                            for(Window w:targets){resizeWindow(w,width,height,density);changed.add(w);}
                            for(Window w:changed){w.width=width;w.height=height;w.density=density;syncWindowStatusBarInset(w,null);}
                        }catch(Exception error){
                            for(Window w:changed)try{resizeWindow(w,w.width,w.height,w.density);}catch(Exception rollback){Log.e("WorkbenchLive","Resize rollback failed",rollback);}
                            throw error;
                        }
                    });
            result.putBoolean("success",resized.success);result.putIntArray("resumedDisplays",resized.resumedDisplays());
            if(!resized.success){result.putString("detail",resized.detail);Log.e("WorkbenchLive","Resize failed: "+resized.detail);}
            else {
                System.out.println("RESIZE windows="+changed.size()+" "+width+"x"+height+" density="+density);
                for(Window w:changed)schedulePostResizeRecovery(w,w.displayId());
            }
        }catch(Exception e){
            result.putString("detail",e.toString());Log.e("WorkbenchLive","Resize failed",e);
        }
        return result;
    }
    private boolean hasVisibleTaskOnDisplay(LiveTaskCompat tasks, int displayId) throws Exception {
        return visibleTaskOnDisplay(tasks, displayId) != null;
    }
    private LiveTaskCompat.Root visibleTaskOnDisplay(LiveTaskCompat tasks, int displayId) throws Exception {
        for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(displayId)) {
            if (task.displayId == displayId && task.visible && task.topActivity != null) return task;
        }
        return null;
    }
    private void cancelPostResizeRecovery(Window window) {
        if (window == null || window.recoveryChecks == null) return;
        for (java.util.concurrent.ScheduledFuture<?> check : window.recoveryChecks) {
            if (check != null) check.cancel(false);
        }
        window.recoveryChecks = null;
    }
    private void schedulePostResizeRecovery(Window window, int displayId) {
        final int epoch;
        final String expectedWindowId;
        synchronized (this) {
            if (windows.get(displayId) != window) return;
            cancelPostResizeRecovery(window);
            epoch = window.recovery.onResizeCompleted(true);
            expectedWindowId = window.windowId;
            if (epoch <= 0 || expectedWindowId == null) return;
            java.util.concurrent.ScheduledFuture<?>[] scheduled =
                    new java.util.concurrent.ScheduledFuture<?>[EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS.length];
            for (int i = 0; i < EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS.length; i++) {
                scheduled[i] = recoveryScheduler.schedule(
                        () -> checkAndRecoverAfterResize(displayId, window, expectedWindowId, epoch),
                        EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS[i],
                        java.util.concurrent.TimeUnit.MILLISECONDS);
            }
            window.recoveryChecks = scheduled;
        }
    }
    private boolean canRecoverInPlace(int displayId, Window window, String expectedWindowId) {
        return stagePresented && windows.get(displayId) == window && expectedWindowId.equals(window.windowId)
                && EmptyDisplayRecovery.canRecoverInPlace(window.active, window.hasUsableSurface(), window.restorePending);
    }
    private void checkAndRecoverAfterResize(int displayId, Window window, String expectedWindowId, int expectedEpoch) {
        synchronized (this) {
            if (!canRecoverInPlace(displayId, window, expectedWindowId)
                    || !window.recovery.canCheckResize(expectedEpoch)) {
                return;
            }
        }
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            // The common case needs no query of the physical display. Recovery still
            // verifies the host, epoch and destination again before a new launch.
            if (hasVisibleTaskOnDisplay(tasks, displayId) || !isHostVisible(tasks)) return;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Empty-display check failed display=" + displayId, error);
            return;
        }
        final int restoreFocusDisplay;
        synchronized (this) {
            if (!canRecoverInPlace(displayId, window, expectedWindowId)
                    || !window.recovery.tryBeginResizeRecovery(expectedEpoch, SystemClock.uptimeMillis())) {
                return;
            }
            restoreFocusDisplay = focusedDisplay >= 0 ? focusedDisplay : -1;
        }
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, "RESIZE_EMPTY_RESTORE");
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag) {
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, tag, null, -1L);
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag, TaskHandoff.Task handoff) {
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, tag, handoff, -1L);
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag, TaskHandoff.Task handoff,
                                     long expectedFocusGeneration) {
        long identity = android.os.Binder.clearCallingIdentity();
        boolean deferHandoff = false;
        try {
            ComponentName component;
            int user;
            boolean additional;
            synchronized (this) {
                if (windows.get(displayId) != window || !expectedWindowId.equals(window.windowId)) return;
                if (!stagePresented || !window.active || !window.hasUsableSurface()) {
                    deferHandoff = true;
                    return;
                }
                component = ComponentName.unflattenFromString(window.component);
                user = window.user;
                additional = new cn.paperfly.workbench.model.AppTarget(
                        window.windowId, window.component, window.user).additionalInstance();
            }
            if (component == null) return;
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)) {
                deferHandoff = true;
                return;
            }
            if (hasVisibleTaskOnDisplay(tasks, displayId)) return;
            ActivityInfo info = user == ownerUser
                    ? AppLaunchEntries.find(context.getPackageManager(), component)
                    : cloneApps.find(component, user);
            if (info == null) return;
            if (handoff != null) {
                if (!canReopenPhysicalRoot(handoff, component.getPackageName(), tasks.roots())) return;
                if (!isHostVisible(tasks)) {
                    deferHandoff = true;
                    return;
                }
                synchronized (this) {
                    if (windows.get(displayId) != window || !window.restorePending || !expectedWindowId.equals(window.windowId)
                            || !matchesPhysicalHandoff(handoff, displayId, window.user, window.taskId, window.taskToken)) return;
                    if (!stagePresented || !window.active || !window.hasUsableSurface()) {
                        deferHandoff = true;
                        return;
                    }
                }
            } else {
                synchronized (this) {
                    if (!canRecoverInPlace(displayId, window, expectedWindowId)) return;
                }
            }
            LaunchCompletion restored = launchOnDisplay(tasks,
                    AppLaunchEntries.component(info), user, displayId, additional);
            Log.i("WorkbenchLive", tag + " display=" + displayId + " pkg=" + component.getPackageName()
                    + " start=" + restored);
            List<LiveTaskCompat.Root> afterRoots = restoredRoots(restored, tasks, displayId, user,
                    component.getPackageName(), null);
            LiveTaskCompat.Root recoveredTask = null;
            synchronized (this) {
                if (windows.get(displayId) != window || !expectedWindowId.equals(window.windowId)) return;
                if (handoff != null && (afterRoots.size() != 1 || afterRoots.get(0).token == null
                        || handoff.id != window.taskId || !handoff.token.equals(window.taskToken))) return;
                for (LiveTaskCompat.Root task : afterRoots) {
                    if (task.displayId == displayId && task.userId == user && task.baseActivity != null
                            && component.getPackageName().equals(task.baseActivity.getPackageName())) {
                        if (window.area != null) window.area.attach(task.token);
                        rememberTask(window, task);
                        recoveredTask = task;
                        if (window.active && LiveFocusPolicy.restoreTaskFocusability(
                                Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                            recentTasks.restoreFocusability(task.token);
                        }
                    }
                }
            }
            if (recoveredTask != null) {
                syncWindowStatusBarInset(window, recoveredTask);
            }
            if (restoreFocusDisplay >= 0) {
                focus(restoreFocusDisplay, null, expectedFocusGeneration);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", tag + " failed display=" + displayId, error);
        } finally {
            synchronized (this) {
                if (handoff != null) {
                    if (deferHandoff && windows.get(displayId) == window && window.restorePending
                            && window.physicalHandoff == null && expectedWindowId.equals(window.windowId)
                            && matchesPhysicalHandoff(handoff, displayId, window.user, window.taskId, window.taskToken)) {
                        window.physicalHandoff = handoff;
                    }
                    window.restoringPhysicalRoot = false;
                }
                window.recovery.finishRecovery();
            }
            android.os.Binder.restoreCallingIdentity(identity);
        }
    }
    private long resizeWindow(Window window,int width,int height,int density)throws Exception{
        int id=window.displayId();
        synchronized (this) {
            // A pending tap uses the pre-resize mapping. Never replay it onto a new layout.
            if (scrollMirror != null && scrollMirror.involves(id)) scrollMirror.cancel();
        }
        if(window.area!=null)return window.area.resize(width,height,density);
        boolean refreshHiddenLocalIme=(window.width!=width||window.height!=height)
                &&window.imePolicy==LiveImePolicy.LOCAL;
        Object wm=refreshHiddenLocalIme?windowManagerCached():null;
        if(wm!=null&&Boolean.TRUE.equals(LiveActivityLayout.readImeVisibility(wm,id))){
            wm=null;
        }
        // Hidden OEM SoftInputWindows skip ViewRoot traversal while GONE, retaining stale
        // mWinFrame / mSourceFrame across display resizes and breaking bottom IME insets or
        // clipping keys. Cycling local IME policy while hidden drops the stale IME WindowToken
        // so the next show binds to the updated DisplayFrames.
        if(wm!=null)setDisplayImePolicy(wm,id,2);
        boolean detachSurface=window.surfaceAttached&&window.surface!=null&&window.surface.isValid()
                &&LiveCanvasPolicy.needsSurfaceDetachForResize(Build.MANUFACTURER,Build.VERSION.SDK_INT);
        if(detachSurface){
            window.display.setSurface(null);
            synchronized(this){window.surfaceAttached=false;}
            android.os.SystemClock.sleep(16);
        }
        try{
            // Ordinary displays have no synchronized WM transaction. Frames queued before the
            // resize call completes can still contain the previous display geometry.
            window.display.resize(width,height,density);
            // Keep the original frame fence. A static app's only new frame may
            // already have its timestamp by the time WM reports the new size.
            long frameAfter=System.nanoTime();
            if(detachSurface&&(window.width!=width||window.height!=height)){
                awaitDetachedDisplaySize(windowManagerCached(),id,width,height);
            }
            return frameAfter;
        }finally{
            if(detachSurface&&window.surface!=null&&window.surface.isValid()){
                window.display.setSurface(window.surface);
                synchronized(this){window.surfaceAttached=true;}
            }
            if(wm!=null){
                setDisplayImePolicy(wm,id,window.imePolicy.value);
                synchronized(this){
                    if(focusedDisplay==id)focusedDisplay=-1;
                }
            }
        }
    }
    // On HyperOS a resize and an immediate reattach can reach WM together as an
    // ON display change. Its transition snapshot then flashes at (0,0) on display 0.
    // Only the resize worker waits, and the caller restores the surface in finally.
    private static void awaitDetachedDisplaySize(Object wm,int displayId,int width,int height){
        long deadline=android.os.SystemClock.uptimeMillis()+24;
        if(wm!=null)try{
            android.graphics.Point size=new android.graphics.Point();
            Method readSize=wm.getClass().getMethod("getBaseDisplaySize",int.class,android.graphics.Point.class);
            for(int attempt=0;attempt<3;attempt++){
                readSize.invoke(wm,displayId,size);
                if(size.x==width&&size.y==height)return;
                if(android.os.SystemClock.uptimeMillis()>=deadline)return;
                if(attempt<2)android.os.SystemClock.sleep(4);
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            // A vendor without this query still needs a traversal before reattaching.
        }
        long remaining=deadline-android.os.SystemClock.uptimeMillis();
        if(remaining>0)android.os.SystemClock.sleep(remaining);
    }
    private long reattachResizedSurface(Window window,int width,int height,int density)throws Exception{
        // Android 11 can keep the previous compositor projection after resizing in place.
        // Give its detached state a display traversal before reattaching the same producer.
        if (!window.surfaceAttached) return resizeWindow(window,width,height,density);
        window.display.setSurface(null);
        try{
            android.os.SystemClock.sleep(50);
            window.display.resize(width,height,density);
            return System.nanoTime();
        }finally{window.display.setSurface(window.surface);}
    }
    synchronized boolean hasWindows() {
        return !windows.isEmpty();
    }

    synchronized int windowCount() {
        return windows.size();
    }

    synchronized Bundle liveWindowsSnapshot() {
        List<String> ids = new ArrayList<>();
        List<Integer> displays = new ArrayList<>();
        for (Map.Entry<Integer, Window> entry : windows.entrySet()) {
            Integer displayId = entry.getKey();
            Window window = entry.getValue();
            if (displayId == null || displayId <= 0 || window == null) continue;
            ids.add(window.windowId == null ? "" : window.windowId);
            displays.add(displayId);
        }
        Bundle result = new Bundle();
        result.putStringArray("windowIds", ids.toArray(new String[0]));
        result.putIntArray("displayIds", toIntArray(displays));
        return result;
    }

    synchronized String close() {
        handoffEpoch++;
        return closeInternal(false);
    }

    synchronized String forceClose() {
        handoffEpoch++;
        return closeInternal(PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT));
    }

    private String closeInternal(boolean force) {
        long identity = android.os.Binder.clearCallingIdentity();
        final LegacyHandoff[] legacyHandoff = { null };
        try {
            return LiveStageCleanup.closeStage(Build.VERSION.SDK_INT, force, new LiveStageCleanup.CloseBackend() {
                @Override public void cancelAppLockWatch() { LiveWindowEngine.this.cancelAppLockWatch(); }
                @Override public void restorePausedBeforeHandoff() { restoreBeforeHandoff(new ArrayList<>(windows.values())); }
                @Override public void prepareHandoff(boolean effectiveForce) {
                    Map<Integer, Integer> owned = new java.util.HashMap<>();
                    java.util.Set<Object> inputTokens = new java.util.HashSet<>();
                    for (Map.Entry<Integer, Window> entry : windows.entrySet()) {
                        owned.put(entry.getKey(), entry.getValue().user);
                        inputTokens.addAll(entry.getValue().inputTokens);
                    }
                    if (owned.isEmpty()) return;
                    if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                        try { LiveTaskHandoff.returnBehind(owned, inputTokens); }
                        catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Background handoff unavailable; returning displays normally", error); }
                    } else {
                        legacyHandoff[0] = prepareLegacyHandoff(owned, !effectiveForce);
                        if (!legacyHandoff[0].success && !effectiveForce) {
                            restoreLegacyForeground(legacyHandoff[0]);
                            throw new IllegalStateException("无法安全交还应用任务，请重试");
                        }
                    }
                }
                @Override public List<Integer> snapshotDisplayIds() { return new ArrayList<>(windows.keySet()); }
                @Override public String removeDisplay(int displayId, boolean effectiveForce) {
                    return remove(displayId, false, effectiveForce);
                }
                @Override public void forceRemoveDisplay(int displayId) { forceRemove(displayId); }
                @Override public boolean containsDisplay(int displayId) { return windows.containsKey(displayId); }
                @Override public boolean hasWindows() { return !windows.isEmpty(); }
                @Override public void finishHandoff() {
                    if (legacyHandoff[0] != null) restoreLegacyForeground(legacyHandoff[0]);
                }
                @Override public void resetPartialClose(boolean hasRemainingWindows) {
                    focusedDisplay = -1;
                    if (!hasRemainingWindows) {
                        host = -1;
                        stagePresented = true;
                        touchTracker.clearAll();
                    }
                    syncWindowWatchers();
                }
                @Override public void resetAllState() {
                    host = -1;
                    focusedDisplay = -1;
                    stagePresented = true;
                    touchTracker.clearAll();
                    pendingExternalActivations.clear();
                    orientationWatcher.clearTrackedTasks();
                    orientationWatcher.unregister();
                    secureWindowWatcher.clearTrackedDisplays();
                    secureWindowWatcher.unregister();
                }
                @Override public void clearAllWindowsAndResetState() {
                    windows.clear();
                    resetAllState();
                }
                @Override public void logReleaseFailure(int displayId, Throwable error) {
                    Log.e("WorkbenchLive", "Release failed", error);
                }
                @Override public void logUnexpectedForceFailure(Throwable error) {
                    Log.w("WorkbenchLive", "Unexpected force-close failure", error);
                }
                @Override public void logFinalCleanupFailure(int displayId, Throwable error) {
                    Log.w("WorkbenchLive", "Final display cleanup failed", error);
                }
            });
        } finally {
            android.os.Binder.restoreCallingIdentity(identity);
        }
    }

    private static final class LegacyMovedTask {
        final LiveTaskCompat.Root original;
        final int sourceDisplay;
        LegacyMovedTask(LiveTaskCompat.Root original, int sourceDisplay) {
            this.original = original;
            this.sourceDisplay = sourceDisplay;
        }
    }

    private static final class LegacyHandoff {
        LiveTaskCompat.Root foreground;
        final List<LegacyMovedTask> moved = new ArrayList<>();
        boolean success = true;
    }

    private LegacyHandoff prepareLegacyHandoff(Map<Integer, Integer> owned, boolean rollbackOnFailure) {
        LegacyHandoff result = new LegacyHandoff();
        if (owned == null || owned.isEmpty()) {
            result.success = false;
            return result;
        }
        LiveTaskCompat tasks = null;
        try {
            tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> snapshot = tasks.roots(true);
            List<LiveTaskCompat.Root> pending = new ArrayList<>();
            for (LiveTaskCompat.Root root : snapshot) {
                Integer expectedUser = owned.get(root.displayId);
                if (expectedUser != null && root.userId == expectedUser) pending.add(root);
            }
            if (pending.isEmpty()) return result;
            result.foreground = legacyForeground(snapshot);
            if (result.foreground == null) {
                if (rollbackOnFailure) throw new IllegalStateException("无法核实主屏当前前台任务");
                result.success = false;
            }
            for (LiveTaskCompat.Root root : pending) {
                try {
                    refreshLegacyForeground(tasks, result);
                    moveLegacyRootAndAwait(tasks, root, 0, result);
                    Log.i("WorkbenchLive", "HANDOFF_LEGACY_RETURN task=" + root.id + " from=" + root.displayId);
                } catch (Exception | LinkageError error) {
                    result.success = false;
                    Log.w("WorkbenchLive", "Legacy handoff task failed task=" + root.id, error);
                    if (rollbackOnFailure) break;
                }
            }
        } catch (Exception | LinkageError error) {
            result.success = false;
            Log.w("WorkbenchLive", "Legacy handoff failed", error);
        }
        if (!result.success && rollbackOnFailure && tasks != null) rollbackLegacyHandoff(tasks, result);
        return result;
    }

    private void moveLegacyRootAndAwait(LiveTaskCompat tasks, LiveTaskCompat.Root expected,
                                        int targetDisplay, LegacyHandoff result) throws Exception {
        LiveTaskCompat.Root fresh = requireLegacyRoot(tasks, expected.id, expected.userId,
                expected.displayId, expected.topActivity);
        tasks.moveRootToDisplay(fresh, targetDisplay);
        result.moved.add(new LegacyMovedTask(fresh, fresh.displayId));
        awaitLegacyRoot(tasks, fresh.id, fresh.userId, targetDisplay, fresh.topActivity);
    }

    private void rollbackLegacyHandoff(LiveTaskCompat tasks, LegacyHandoff result) {
        for (int index = result.moved.size() - 1; index >= 0; index--) {
            LegacyMovedTask moved = result.moved.get(index);
            try {
                LiveTaskCompat.Root current = requireLegacyRoot(tasks, moved.original.id,
                        moved.original.userId, 0, moved.original.topActivity);
                tasks.moveRootToDisplay(current, moved.sourceDisplay);
                awaitLegacyRoot(tasks, current.id, current.userId, moved.sourceDisplay, current.topActivity);
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to roll back legacy handoff task=" + moved.original.id, error);
            }
        }
    }

    private LiveTaskCompat.Root requireLegacyRoot(LiveTaskCompat tasks, int taskId, int userId,
                                                   int displayId, android.content.ComponentName top) throws Exception {
        String expectedPackage = top == null ? null : top.getPackageName();
        String currentPackage;
        for (LiveTaskCompat.Root root : tasks.roots()) {
            currentPackage = root.topActivity == null ? null : root.topActivity.getPackageName();
            if (root.id == taskId && root.userId == userId && root.displayId == displayId
                    && PlatformCapabilities.sameLegacyTaskPackage(expectedPackage, currentPackage)) return root;
        }
        throw new IllegalStateException("应用任务归属已变化 task=" + taskId + " display=" + displayId);
    }

    private LiveTaskCompat.Root awaitLegacyRoot(LiveTaskCompat tasks, int taskId, int userId,
                                                 int displayId, android.content.ComponentName top) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 600L;
        while (SystemClock.uptimeMillis() < deadline) {
            try { return requireLegacyRoot(tasks, taskId, userId, displayId, top); }
            catch (IllegalStateException pending) { SystemClock.sleep(25L); }
        }
        return requireLegacyRoot(tasks, taskId, userId, displayId, top);
    }

    private LiveTaskCompat.Root legacyForeground(List<LiveTaskCompat.Root> roots) {
        LiveTaskCompat.Root visible = null;
        for (LiveTaskCompat.Root root : roots) {
            if (root.displayId != 0 || !root.visible || root.id < 0 || root.topActivity == null) continue;
            if (root.focused) return root;
            if (visible == null) visible = root;
        }
        return visible;
    }

    private void refreshLegacyForeground(LiveTaskCompat tasks, LegacyHandoff handoff) throws Exception {
        LiveTaskCompat.Root current = legacyForeground(tasks.roots(true));
        if (current == null || handoff.foreground == null || current.id == handoff.foreground.id) return;
        java.util.Set<Integer> movedTaskIds = new java.util.HashSet<>();
        for (LegacyMovedTask moved : handoff.moved) movedTaskIds.add(moved.original.id);
        if (!movedTaskIds.contains(current.id)) handoff.foreground = current;
    }

    private void restoreLegacyForeground(LegacyHandoff handoff) {
        if (handoff == null || handoff.foreground == null) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            LiveTaskCompat.Root current = legacyForeground(tasks.roots(true));
            if (current == null) return;
            java.util.Set<Integer> movedTaskIds = new java.util.HashSet<>();
            for (LegacyMovedTask moved : handoff.moved) movedTaskIds.add(moved.original.id);
            if (!PlatformCapabilities.shouldRestoreLegacyForeground(
                    handoff.foreground.id, current.id, movedTaskIds)) return;
            if (!tasks.focusRootOnDisplay0(handoff.foreground)) return;
            long deadline = SystemClock.uptimeMillis() + 300L;
            while (SystemClock.uptimeMillis() < deadline) {
                LiveTaskCompat.Root restored = legacyForeground(tasks.roots(true));
                if (restored != null && restored.id == handoff.foreground.id
                        && sameLegacyTaskPackage(handoff.foreground.topActivity, restored.topActivity)) {
                    Log.i("WorkbenchLive", "HANDOFF_LEGACY_FOREGROUND_RESTORED task=" + restored.id);
                    return;
                }
                SystemClock.sleep(25L);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to restore foreground after legacy handoff", error);
        }
    }

    private static boolean sameLegacyTaskPackage(android.content.ComponentName expected,
                                                  android.content.ComponentName current) {
        return PlatformCapabilities.sameLegacyTaskPackage(
                expected == null ? null : expected.getPackageName(),
                current == null ? null : current.getPackageName());
    }

    private static String windowPackageName(Window window) {
        if (window == null || window.component == null) return null;
        ComponentName parsed = ComponentName.unflattenFromString(window.component);
        return parsed == null ? null : parsed.getPackageName();
    }

    private static boolean needsWindowStatusBarInset(Window window) {
        return LiveCanvasPolicy.needsSyntheticStatusBarInset(
                Build.MANUFACTURER, Build.VERSION.SDK_INT, windowPackageName(window));
    }

    private static boolean prefersPortraitStatusBarInset(Window window) {
        return LiveCanvasPolicy.prefersPortraitStatusBarInset(
                Build.MANUFACTURER, Build.VERSION.SDK_INT, windowPackageName(window));
    }

    @SuppressLint({"DiscouragedApi", "InternalInsetResource"})
    private int resolveSystemStatusBarTopInset(int displayWidth, int displayHeight, int displayDensity, boolean preferPortrait) {
        if (displayHeight <= 0) return 0;
        int currentPx = 0;
        int portraitPx = 0;
        try {
            android.content.res.Resources baseRes = context != null ? context.getResources() : null;
            if (baseRes == null) baseRes = android.content.res.Resources.getSystem();
            if (baseRes != null) {
                if (context != null && baseRes.getConfiguration() != null) {
                    android.content.res.Configuration windowConfig =
                            new android.content.res.Configuration(baseRes.getConfiguration());
                    if (displayDensity > 0) {
                        windowConfig.densityDpi = displayDensity;
                    }
                    int effectiveDpi = windowConfig.densityDpi > 0 ? windowConfig.densityDpi : 160;
                    if (displayWidth > 0 && displayHeight > 0) {
                        windowConfig.orientation = displayWidth > displayHeight
                                ? android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                : android.content.res.Configuration.ORIENTATION_PORTRAIT;
                        int wDp = Math.max(1, Math.round(displayWidth * 160f / effectiveDpi));
                        int hDp = Math.max(1, Math.round(displayHeight * 160f / effectiveDpi));
                        windowConfig.screenWidthDp = wDp;
                        windowConfig.screenHeightDp = hDp;
                        windowConfig.smallestScreenWidthDp = Math.min(wDp, hDp);
                    }
                    Context windowContext = context.createConfigurationContext(windowConfig);
                    android.content.res.Resources windowRes =
                            windowContext != null ? windowContext.getResources() : null;
                    if (windowRes != null) {
                        int id = windowRes.getIdentifier("status_bar_height", "dimen", "android");
                        if (id > 0) currentPx = windowRes.getDimensionPixelSize(id);
                    }
                    if (preferPortrait || currentPx <= 0) {
                        android.content.res.Configuration portraitConfig =
                                new android.content.res.Configuration(windowConfig);
                        portraitConfig.orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT;
                        if (portraitConfig.screenWidthDp > 0 && portraitConfig.screenHeightDp > 0
                                && portraitConfig.screenWidthDp > portraitConfig.screenHeightDp) {
                            int minDp = portraitConfig.screenHeightDp;
                            portraitConfig.screenHeightDp = portraitConfig.screenWidthDp;
                            portraitConfig.screenWidthDp = minDp;
                        }
                        Context portraitContext = context.createConfigurationContext(portraitConfig);
                        android.content.res.Resources portraitRes =
                                portraitContext != null ? portraitContext.getResources() : null;
                        if (portraitRes != null) {
                            int portraitId = portraitRes.getIdentifier("status_bar_height", "dimen", "android");
                            if (portraitId > 0) portraitPx = portraitRes.getDimensionPixelSize(portraitId);
                        }
                    }
                }
                if (currentPx <= 0) {
                    int currentId = baseRes.getIdentifier("status_bar_height", "dimen", "android");
                    if (currentId > 0) {
                        currentPx = baseRes.getDimensionPixelSize(currentId);
                    }
                }
                if (portraitPx <= 0) {
                    int directPortraitId = baseRes.getIdentifier("status_bar_height_portrait", "dimen", "android");
                    if (directPortraitId > 0) {
                        portraitPx = baseRes.getDimensionPixelSize(directPortraitId);
                    }
                }
            }
        } catch (RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to query system status_bar_height resources", error);
        }
        int resolved = LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(
                currentPx, portraitPx, displayHeight, preferPortrait);
        if (resolved <= 0) {
            Log.w("WorkbenchLive", "TASK_TOP_INSET_ZERO currentPx=" + currentPx
                    + " portraitPx=" + portraitPx + " displayHeight=" + displayHeight
                    + " displayDensity=" + displayDensity);
        }
        return resolved;
    }

    private void syncWindowStatusBarInset(Window window, LiveTaskCompat.Root verifiedRoot) {
        if (!needsWindowStatusBarInset(window)) return;
        final int displayId;
        final int width;
        final int height;
        final int density;
        try {
            displayId = window.displayId();
            width = window.width;
            height = window.height;
            density = window.density;
        } catch (RuntimeException error) {
            return;
        }
        int topInset = resolveSystemStatusBarTopInset(width, height, density, prefersPortraitStatusBarInset(window));
        if (topInset <= 0 || width <= 0) return;
        try {
            LiveTaskCompat.Root root = verifiedRoot;
            if (root == null || root.token == null || root.displayId != displayId) {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                root = ownedRoot(window, tasks.rootsOnDisplay(displayId));
                if (root != null) rememberTask(window, root);
            }
            if (root == null || root.token == null) {
                Log.w("WorkbenchLive", "TASK_TOP_INSET_DEFERRED display=" + displayId
                        + " reason=no verified root task on owned display");
                return;
            }
            if (window.matchesAppliedTopInset(root.token, width, topInset)) {
                return;
            }
            Object previousToken = window.appliedInsetToken;
            LiveTaskTransaction transactions = new LiveTaskTransaction();
            int insetType = LiveTaskTransaction.defaultStatusBarsInsetType();
            Object owner = LiveTaskTransaction.sharedInsetsOwner();
            if (previousToken != null && !previousToken.equals(root.token)
                    && LiveTaskTransaction.hasTrackedTopInset(previousToken)) {
                transactions.clearTaskTopInset(
                        previousToken, owner, LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                        insetType, displayId, window.taskId);
            }
            if (transactions.applyTaskTopInset(
                    root.token, owner, LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                    insetType, width, topInset, displayId, root.id)) {
                window.recordAppliedTopInset(root.token, width, topInset);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to sync synthetic status-bar inset display=" + displayId, error);
        }
    }

    private static boolean clearWindowStatusBarInset(Window window, int displayId) {
        if (window == null) return true;
        Object appliedToken = window.appliedInsetToken;
        Object targetToken = appliedToken != null
                ? appliedToken
                : (needsWindowStatusBarInset(window) ? window.taskToken : null);
        if (targetToken == null || !LiveTaskTransaction.hasTrackedTopInset(targetToken)) {
            window.consumeAppliedTopInsetToken();
            return true;
        }
        try {
            LiveTaskTransaction transactions = new LiveTaskTransaction();
            boolean cleared = transactions.clearTaskTopInset(
                    targetToken,
                    LiveTaskTransaction.sharedInsetsOwner(),
                    LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                    LiveTaskTransaction.defaultStatusBarsInsetType(),
                    displayId,
                    window.taskId);
            if (!cleared) {
                cleared = transactions.clearTaskTopInset(
                        targetToken,
                        LiveTaskTransaction.sharedInsetsOwner(),
                        LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                        LiveTaskTransaction.defaultStatusBarsInsetType(),
                        displayId,
                        window.taskId);
            }
            if (cleared) {
                window.consumeAppliedTopInsetToken();
                return true;
            }
            return false;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to clear synthetic status-bar inset display=" + displayId, error);
            return false;
        }
    }
}
