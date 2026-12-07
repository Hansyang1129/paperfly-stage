package cn.paperfly.workbench;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import cn.paperfly.workbench.ParallelLayout.Axis;

/** Draws the gutter controls and handles touches around their seams. */
@SuppressLint("ViewConstructor")
final class ParallelDividers extends FrameLayout {
    interface Listener {
        boolean begin(Axis axis);
        void move(Axis axis, float sceneCoordinate);
        void end(boolean commit);
        void step(Axis axis, int direction);
        default void reset(Axis axis) {}
    }

    private final Listener listener;
    private final Handle columns, rows, trailingRows, secondColumns, secondRows;
    private final Paint dropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dropFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint maskFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.text.TextPaint labelText = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final int[] sceneOrigin = new int[2];
    private Handle active;
    private ParallelLayout layout;
    private StageLayout.Bounds dropTarget, addTarget;
    private String dropLabel;

    ParallelDividers(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setWillNotDraw(false);
        float density = getResources().getDisplayMetrics().density;
        dropPaint.setStyle(Paint.Style.STROKE);
        dropPaint.setColor(WorkbenchUi.ACCENT);
        dropPaint.setStrokeWidth(2 * density);
        dropFill.setStyle(Paint.Style.FILL);
        dropFill.setColor(0x16f2f4f7);
        maskFill.setStyle(Paint.Style.FILL);
        maskFill.setColor(0x28000000);
        labelBackground.setColor(WorkbenchUi.SURFACE);
        labelText.setColor(WorkbenchUi.INK);
        labelText.setTextAlign(Paint.Align.CENTER);
        labelText.setTextSize(12 * density);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        columns = new Handle(context, Axis.COLUMNS, "多任务窗口列宽");
        rows = new Handle(context, Axis.ROWS, "多任务窗口行高");
        trailingRows = new Handle(context, Axis.TRAILING_ROWS, "右列窗口行高");
        secondColumns = new Handle(context, Axis.SECOND_COLUMNS, "右侧列宽");
        secondRows = new Handle(context, Axis.SECOND_ROWS, "下侧行高");
        addView(columns, new LayoutParams(1, 1));
        addView(rows, new LayoutParams(1, 1));
        addView(trailingRows, new LayoutParams(1, 1));
        addView(secondColumns, new LayoutParams(1, 1));
        addView(secondRows, new LayoutParams(1, 1));
        setVisibility(GONE);
    }

    void update(ParallelLayout layout, float columnFraction, float rowFraction, float trailingRowFraction) {
        if (layout == null && this.layout == null && getVisibility() == GONE && active == null) return;
        update(layout, new float[]{columnFraction, rowFraction, trailingRowFraction, 2f / 3f, 2f / 3f});
    }

    void update(ParallelLayout layout, float[] fractions) {
        if (layout == null && this.layout == null && getVisibility() == GONE && active == null) return;
        this.layout = layout;
        columns.position(fractions[Axis.COLUMNS.ordinal()]);
        rows.position(fractions[Axis.ROWS.ordinal()]);
        trailingRows.position(fractions[Axis.TRAILING_ROWS.ordinal()]);
        secondColumns.position(fractions[Axis.SECOND_COLUMNS.ordinal()]);
        secondRows.position(fractions[Axis.SECOND_ROWS.ordinal()]);
        setVisibility(layout == null ? GONE : VISIBLE);
        if (active != null && active.getVisibility() != VISIBLE) cancel();
    }

    void showDropTarget(StageLayout.Bounds bounds, String label) {
        if (sameBounds(dropTarget, bounds) && java.util.Objects.equals(dropLabel, label)) return;
        dropTarget = bounds;
        dropLabel = label;
        invalidate();
    }

    void showAddTarget(StageLayout.Bounds bounds) {
        if (sameBounds(addTarget, bounds)) return;
        addTarget = bounds;
        invalidate();
    }

    private static boolean sameBounds(StageLayout.Bounds a, StageLayout.Bounds b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom;
    }

    @Override protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        if (addTarget != null) {
            drawFill(canvas, addTarget, density, dropFill);
            drawOutline(canvas, addTarget, density);
            drawBadge(canvas, "添加新格", addTarget, density, true);
        }
        if (dropTarget != null) {
            drawFill(canvas, dropTarget, density, maskFill);
            drawOutline(canvas, dropTarget, density);
            if (dropLabel != null) drawBadge(canvas, dropLabel, dropTarget, density, false);
        }
    }

    private void drawFill(Canvas canvas, StageLayout.Bounds bounds, float density, Paint paint) {
        float inset = 1.5f * density, radius = 10 * density;
        canvas.drawRoundRect(bounds.left + inset, bounds.top + inset,
                bounds.right - inset, bounds.bottom - inset, radius, radius, paint);
    }

    private void drawOutline(Canvas canvas, StageLayout.Bounds bounds, float density) {
        float inset = 1.5f * density, radius = 10 * density;
        canvas.drawRoundRect(bounds.left + inset, bounds.top + inset,
                bounds.right - inset, bounds.bottom - inset, radius, radius, dropPaint);
    }

    private void drawBadge(Canvas canvas, String label, StageLayout.Bounds bounds, float density, boolean above) {
        ParallelDropFeedback.Lines lines = ParallelDropFeedback.lines(label);
        StageLayout.Bounds badge = ParallelDropFeedback.badge(bounds, density, above);
        float maxWidth = Math.max(0, badge.width() - 24 * density);
        String title = android.text.TextUtils.ellipsize(lines.title, labelText, maxWidth,
                android.text.TextUtils.TruncateAt.END).toString();
        float width = Math.min(maxWidth, labelText.measureText(title) + 24 * density);
        float left = (badge.left + badge.right) / 2 - width / 2;
        canvas.drawRoundRect(left, badge.top, left + width, badge.bottom, 9 * density, 9 * density, labelBackground);
        canvas.drawText(title, left + width / 2, badge.top + 20 * density, labelText);
    }

    void cancel() {
        if (active != null) active.finish(false);
    }

    boolean dragging() {
        return active != null && active.resizing;
    }

    boolean handlesKey(View focus, int code) {
        return focus == columns && columns.handlesKey(code) || focus == rows && rows.handlesKey(code)
                || focus == trailingRows && trailingRows.handlesKey(code)
                || focus == secondColumns && secondColumns.handlesKey(code)
                || focus == secondRows && secondRows.handlesKey(code);
    }

    private final class Handle extends View {
        private final Axis axis;
        private final boolean column;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF gutter = new RectF();
        private float center, grabOffset, downCoordinate, emphasis;
        private boolean resizing;
        private long lastTapMs;
        private ValueAnimator highlight;
        private int percentage = -1;
        private float lastGutterL, lastGutterT, lastGutterR, lastGutterB;

        Handle(Context context, Axis axis, String label) {
            super(context);
            this.axis = axis;
            column = axis.isColumn();
            setVisibility(GONE);
            setFocusable(true);
            setContentDescription(label);
            setTooltipText(column ? "左右拖动调整列宽" : "上下拖动调整行高");
            setPointerIcon(PointerIcon.getSystemIcon(context, column
                    ? PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW : PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW));
        }

        void position(float fraction) {
            StageLayout.Bounds hit = layout == null ? null : layout.dividerHit(axis);
            if (hit == null) {
                setVisibility(GONE);
                return;
            }
            int width = (int) Math.ceil(hit.width()), height = (int) Math.ceil(hit.height());
            float x = hit.left, y = hit.top;
            StageLayout.Bounds draw = layout.divider(axis);
            float gl = draw.left - x, gt = draw.top - y, gr = draw.right - x, gb = draw.bottom - y;
            gutter.set(gl, gt, gr, gb);
            center = column ? x + gutter.centerX() : y + gutter.centerY();
            boolean changed = getVisibility() != VISIBLE
                    || Math.abs(lastGutterL - gl) > 0.25f || Math.abs(lastGutterT - gt) > 0.25f
                    || Math.abs(lastGutterR - gr) > 0.25f || Math.abs(lastGutterB - gb) > 0.25f;
            LayoutParams params = (LayoutParams) getLayoutParams();
            if (params.width != width || params.height != height) {
                params.width = width;
                params.height = height;
                setLayoutParams(params);
                changed = true;
            }
            if (Math.abs(getTranslationX() - x) > 0.25f) { setTranslationX(x); changed = true; }
            if (Math.abs(getTranslationY() - y) > 0.25f) { setTranslationY(y); changed = true; }
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            if (changed) {
                lastGutterL = gl; lastGutterT = gt; lastGutterR = gr; lastGutterB = gb;
                invalidate();
            }
            int nextPercentage = Math.round(ParallelLayout.clampFraction(fraction) * 100);
            if (percentage != nextPercentage) {
                percentage = nextPercentage;
                setStateDescription(percentage + "%");
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float halfThickness = pixels(1.05f + .45f * emphasis);
            float halfLength = pixels((column ? 22 : 17) + 3 * emphasis);
            paint.setColor(0xff07111a);
            paint.setAlpha(26 + Math.round(22 * emphasis));
            canvas.drawRect(gutter, paint);
            paint.setAlpha(106 + Math.round(25 * emphasis));
            drawGrip(canvas, halfThickness + pixels(.75f), halfLength + pixels(.75f));
            paint.setColor(0xffeef3f7);
            paint.setAlpha(168 + Math.round(72 * emphasis));
            drawGrip(canvas, halfThickness, halfLength);
        }

        private void drawGrip(Canvas canvas, float halfThickness, float halfLength) {
            float x = gutter.centerX(), y = gutter.centerY();
            float halfWidth = Math.min(gutter.width() / 2, column ? halfThickness : halfLength);
            float halfHeight = Math.min(gutter.height() / 2, column ? halfLength : halfThickness);
            float radius = Math.min(halfWidth, halfHeight);
            canvas.drawRoundRect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight,
                    radius, radius, paint);
        }

        private void updateHighlight() {
            float target = active == this ? 1 : isFocused() || isHovered() ? .5f : 0;
            if (highlight != null) highlight.cancel();
            if (emphasis == target) return;
            highlight = ValueAnimator.ofFloat(emphasis, target);
            highlight.setDuration(target > emphasis ? 90 : 140);
            highlight.addUpdateListener(animator -> {
                emphasis = (float) animator.getAnimatedValue();
                invalidate();
            });
            highlight.start();
        }

        @Override protected void onFocusChanged(boolean gainFocus, int direction, Rect oldFocus) {
            super.onFocusChanged(gainFocus, direction, oldFocus);
            updateHighlight();
        }

        @Override public void onHoverChanged(boolean hovered) {
            super.onHoverChanged(hovered);
            updateHighlight();
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (active != null || layout == null) return false;
                ParallelDividers.this.getLocationOnScreen(sceneOrigin);
                float x = event.getRawX() - sceneOrigin[0], y = event.getRawY() - sceneOrigin[1];
                if (layout.dividerAt(x, y) != axis) return false;
                active = this;
                downCoordinate = column ? x : y;
                grabOffset = downCoordinate - center;
                requestDisallowAncestors(true);
                updateHighlight();
                return true;
            }
            if (active != this) return false;
            if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() > 1) {
                finish(false);
            } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                float coordinate = sceneCoordinate(event);
                float slop = event.isFromSource(InputDevice.SOURCE_MOUSE) ? 0 : pixels(2);
                if (!resizing && Math.abs(coordinate - downCoordinate) > slop) {
                    resizing = listener.begin(axis);
                    if (resizing && !event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                }
                if (resizing) listener.move(axis, coordinate - grabOffset);
                if (action == MotionEvent.ACTION_UP && active == this) {
                    boolean wasResizing = resizing;
                    finish(true);
                    if (!wasResizing) {
                        long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastTapMs <= 320) {
                            lastTapMs = 0;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            listener.reset(axis);
                        } else {
                            lastTapMs = now;
                        }
                    }
                }
            }
            return true;
        }

        private float sceneCoordinate(MotionEvent event) {
            ParallelDividers.this.getLocationOnScreen(sceneOrigin);
            return column ? event.getRawX() - sceneOrigin[0] : event.getRawY() - sceneOrigin[1];
        }

        private void requestDisallowAncestors(boolean disallow) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(disallow);
        }

        private void finish(boolean commit) {
            active = null;
            requestDisallowAncestors(false);
            updateHighlight();
            if (resizing) {
                resizing = false;
                listener.end(commit);
            }
        }

        boolean handlesKey(int code) {
            return column ? code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    : code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        }

        @Override public boolean onKeyDown(int code, KeyEvent event) {
            if (!handlesKey(code)) return super.onKeyDown(code, event);
            listener.step(axis, code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
            return true;
        }

        @Override public boolean onKeyUp(int code, KeyEvent event) {
            return handlesKey(code) || super.onKeyUp(code, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(SeekBar.class.getName());
            info.setScrollable(true);
            info.setRangeInfo(new AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                    Math.round(ParallelLayout.clampFraction(0) * 100), Math.round(ParallelLayout.clampFraction(1) * 100),
                    percentage));
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (isShown() && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                listener.step(axis, action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : -1);
                return true;
            }
            return super.performAccessibilityAction(action, arguments);
        }

        private float pixels(float dp) {
            return dp * getResources().getDisplayMetrics().density;
        }
    }
}
