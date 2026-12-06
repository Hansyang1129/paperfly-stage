package cn.paperfly.workbench;

import android.app.Activity;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.Collections;
import java.util.List;

/**
 * Non-focusable touch proxy sub-window over StageActivity.
 * Keeps the main StageActivity window focusable for physical-display navigation and ANR safety,
 * while preventing everyday app touches on display 0 from triggering onPointerDownOutsideFocus
 * focus bounces away from the active virtual display.
 */
final class HostTouchLayer implements AutoCloseable {
    interface Target {
        boolean dispatchTouch(MotionEvent event);
        boolean dispatchGenericMotion(MotionEvent event);
    }

    private final View decor;
    private final WindowManager manager;
    private final ProxyView surface;
    private final Target target;
    private final int[] layerOrigin = new int[2];
    private final int[] decorOrigin = new int[2];
    private float cachedOffsetX, cachedOffsetY;
    private boolean originValid;
    private final Runnable attach = this::attach;
    private WindowManager.LayoutParams params;
    private boolean closed, attached, interactive = true, dispatching;
    private float refreshRate;
    private List<Rect> exclusionRects = Collections.emptyList();
    private List<Rect> appliedExclusionRects = Collections.emptyList();

    HostTouchLayer(Activity activity, Target target) {
        this.decor = activity.getWindow().getDecorView();
        this.manager = activity.getWindowManager();
        this.target = target;
        this.surface = new ProxyView(activity);
        this.surface.setWillNotDraw(true);
        this.surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        this.surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> originValid = false);
        this.decor.post(attach);
    }

    boolean isAttached() {
        return attached && !closed;
    }

    boolean isDispatching() {
        return dispatching && attached && !closed;
    }

    void requestUnbufferedDispatch(MotionEvent event) {
        if (attached && !closed && event != null) {
            surface.requestUnbufferedDispatch(event);
        }
    }

    void setInteractive(boolean enabled) {
        if (closed || interactive == enabled) return;
        interactive = enabled;
        applyParams();
    }

    void setRefreshRate(float rate) {
        if (closed || rate <= 0f || Math.abs(refreshRate - rate) < 0.01f) return;
        refreshRate = rate;
        applyParams();
    }

    void setSystemGestureExclusionRects(List<Rect> rects) {
        List<Rect> normalized = rects == null || rects.isEmpty() ? Collections.emptyList() : rects;
        if (exclusionRects.equals(normalized)) return;
        exclusionRects = normalized;
        applyExclusionRects();
    }

    private void applyExclusionRects() {
        if (!attached || closed) return;
        List<Rect> desired = interactive ? exclusionRects : Collections.emptyList();
        if (appliedExclusionRects.equals(desired)) return;
        appliedExclusionRects = desired;
        surface.setSystemGestureExclusionRects(desired);
    }

    private void attach() {
        if (closed || attached || decor.getWindowToken() == null) return;
        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                buildFlags(interactive),
                PixelFormat.TRANSPARENT);
        params.token = decor.getWindowToken();
        params.gravity = Gravity.TOP | Gravity.START;
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        params.setFitInsetsTypes(0);
        if (refreshRate > 0f) params.preferredRefreshRate = refreshRate;
        params.setTitle("Workbench touch layer");
        try {
            manager.addView(surface, params);
            attached = true;
            originValid = false;
            surface.setVisibility(interactive ? View.VISIBLE : View.GONE);
            applyExclusionRects();
        } catch (RuntimeException ignored) {
            params = null;
            attached = false;
        }
    }

    private static int buildFlags(boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
                | WindowManager.LayoutParams.FLAG_SPLIT_TOUCH;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        return flags;
    }

    private void applyParams() {
        if (!attached || closed || params == null) return;
        params.flags = buildFlags(interactive);
        if (refreshRate > 0f) params.preferredRefreshRate = refreshRate;
        surface.setVisibility(interactive ? View.VISIBLE : View.GONE);
        applyExclusionRects();
        try {
            manager.updateViewLayout(surface, params);
        } catch (RuntimeException ignored) {}
    }

    private boolean forward(MotionEvent event, boolean generic) {
        if (closed || !interactive) return false;
        int action = event.getActionMasked();
        if (!originValid || action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_HOVER_ENTER) {
            surface.getLocationOnScreen(layerOrigin);
            decor.getLocationOnScreen(decorOrigin);
            cachedOffsetX = layerOrigin[0] - decorOrigin[0];
            cachedOffsetY = layerOrigin[1] - decorOrigin[1];
            originValid = true;
        }
        float dx = cachedOffsetX;
        float dy = cachedOffsetY;
        if (dx != 0f || dy != 0f) event.offsetLocation(dx, dy);
        boolean previous = dispatching;
        dispatching = true;
        try {
            return generic ? target.dispatchGenericMotion(event) : target.dispatchTouch(event);
        } finally {
            dispatching = previous;
            if (dx != 0f || dy != 0f) event.offsetLocation(-dx, -dy);
        }
    }

    @Override public void close() {
        closed = true;
        decor.removeCallbacks(attach);
        if (attached) {
            try {
                manager.removeViewImmediate(surface);
            } catch (RuntimeException ignored) {}
            attached = false;
        }
        params = null;
    }

    private final class ProxyView extends View {
        ProxyView(Activity activity) {
            super(activity);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return forward(event, false);
        }

        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return forward(event, true);
        }
    }
}
