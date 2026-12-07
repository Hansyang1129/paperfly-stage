package cn.paperfly.workbench;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;

/** Reuses the scene's display lists to frost the small region beneath an open Dock folder. */
final class StageScene extends FrameLayout {
    private static final int BLUR_RADIUS_DP = 18;
    private FolderBackdrop backdrop;
    private boolean recordingBackdrop;
    private boolean backdropDirty = true;

    StageScene(Context context) {
        super(context);
    }

    boolean supportsFolderBackdrop() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isHardwareAccelerated();
    }

    void setFolderBackdrop(View overlay, int left, int top, int width, int height) {
        if (!supportsFolderBackdrop() || width <= 0 || height <= 0) {
            clearFolderBackdrop();
            return;
        }
        if (backdrop == null) {
            backdrop = new FolderBackdrop(WorkbenchUi.dp(getContext(), BLUR_RADIUS_DP));
        }
        if (backdrop.update(overlay, left, top, width, height)) {
            backdropDirty = true;
            invalidate();
        }
    }

    void invalidateFolderBackdrop() {
        if (backdrop != null && backdrop.overlay != null) {
            backdropDirty = true;
        }
    }

    void clearFolderBackdrop() {
        if (backdrop == null || backdrop.overlay == null) return;
        backdrop.overlay = null;
        backdrop.node.discardDisplayList();
        backdropDirty = true;
        invalidate();
    }

    boolean hasFolderBackdrop(Canvas canvas) {
        return canvas.isHardwareAccelerated() && backdrop != null
                && backdrop.overlay != null && backdrop.node.hasDisplayList();
    }

    void drawFolderBackdrop(Canvas canvas) {
        if (hasFolderBackdrop(canvas)) canvas.drawRenderNode(backdrop.node);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        FolderBackdrop region = backdrop;
        if (region != null && region.overlay != null && canvas.isHardwareAccelerated()
                && (backdropDirty || !region.node.hasDisplayList())) {
            backdropDirty = false;
            recordFolderBackdrop(region);
        }
        super.dispatchDraw(canvas);
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (recordingBackdrop && child == backdrop.overlay) return false;
        return super.drawChild(canvas, child, drawingTime);
    }

    private void recordFolderBackdrop(FolderBackdrop region) {
        RecordingCanvas recording = region.node.beginRecording();
        recordingBackdrop = true;
        try {
            // Keep the node origin fixed relative to the folder, including at scene edges.
            recording.translate(region.padding - region.left, region.padding - region.top);
            if (getParent() instanceof InsetBackdropHost) {
                Drawable background = ((InsetBackdropHost) getParent()).getBackground();
                if (background != null) {
                    int restore = recording.save();
                    recording.translate(-getLeft(), -getTop());
                    background.draw(recording);
                    recording.restoreToCount(restore);
                }
            }
            super.dispatchDraw(recording);
        } finally {
            recordingBackdrop = false;
            region.node.endRecording();
        }
    }

    @Override protected void onDetachedFromWindow() {
        clearFolderBackdrop();
        super.onDetachedFromWindow();
    }

    @TargetApi(Build.VERSION_CODES.S)
    private static final class FolderBackdrop {
        final RenderNode node = new RenderNode("DockFolderBackdrop");
        final int padding;
        View overlay;
        int left, top, width, height;

        FolderBackdrop(int radius) {
            padding = 2 * radius;
            node.setClipToBounds(true);
            node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }

        boolean update(View overlay, int left, int top, int width, int height) {
            if (this.overlay == overlay && this.left == left && this.top == top
                    && this.width == width && this.height == height) return false;
            this.overlay = overlay;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            node.setPosition(-padding, -padding, width + padding, height + padding);
            return true;
        }
    }
}
