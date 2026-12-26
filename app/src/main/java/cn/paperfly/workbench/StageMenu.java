package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.List;

/** Visual Control Center menu with live in-place layout/ratio controls and explicit state clarity. */
final class StageMenu {
    interface Actions {
        void multitask();
        void freeform();
        void railActivity();
        boolean parallelMenusPinned();
        void setParallelMenusPinned(boolean pinned);
        default boolean isRailActive() { return false; }
        default boolean isFullscreen() { return false; }
        default boolean isDockVisible() { return true; }
        default void toggleDockVisible() {}
        default boolean isPowerOverlay() { return false; }
        default MenuSlots menuSlots() { return MenuSlots.DEFAULT; }
        default void editHeroSlot(int slotIndex) {}
        default void customizeMenu() {}
        default void setFullscreen(boolean fullscreen) { fullscreen(); }
        default void applyRailPosition(StageMenuPresentation.RailPosition position) {}
        default void applyCardMode(int cardMode) {}
        default void applyFlatRail(boolean flatRail) {}
        default void previewCustomRailDimension(boolean horizontal, boolean portrait, int dp) {}
        default void commitCustomRailDimension(boolean horizontal, boolean portrait, int dp) {}
        default void applyAspectRatio(float aspectRatio) {}
        default void previewPrimaryScale(float scale) {}
        default void commitPrimaryScale(float scale) {}
        default void cancelStylePreview() {}
        default WorkspaceStyle currentStyle() { return WorkspaceStyle.DEFAULT; }
        default boolean isPhonePortrait() { return false; }
        default boolean isPortraitScene() { return isPhonePortrait(); }
        default int customRailMaxDp(boolean horizontal) {
            return horizontal ? WorkspaceStyle.MAX_CUSTOM_HORIZONTAL_RAIL_DP : WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        }
        void pairAxis();
        void focusWorkbench();
        void replaceTile();
        default void moreSettings() {}
        void dock();
        void keepScreenOn();
        void powerOverlay();
        void canvasBudget();
        void shortcuts();
        void openOnPhysicalDisplay();
        void back();
        void fullscreen();
        void combinations();
        void appearance();
        void split();
        void newWindow();
        void memory();
        void remove();
        void exit();
    }

    private static final Object MEMORY_VALUE_TAG = new Object();
    private static final Object POWER_CHIP_TAG = new Object();
    private static final Object POWER_VALUE_TAG = new Object();
    private static StageMenuPresentation.DirectTab lastDirectTab = StageMenuPresentation.DirectTab.RAIL;

    private static final class TabButton {
        final StageMenuPresentation.DirectTab tab;
        final LinearLayout container;
        final TextView title;
        final TextView pill;
        Boolean appliedSelected;

        TabButton(StageMenuPresentation.DirectTab tab, LinearLayout container, TextView title, TextView pill) {
            this.tab = tab;
            this.container = container;
            this.title = title;
            this.pill = pill;
        }

        void apply(Context c, boolean selected, String pillText) {
            String safePill = pillText == null ? "" : pillText;
            if (!safePill.contentEquals(pill.getText())) pill.setText(safePill);
            if (appliedSelected != null && appliedSelected == selected) return;
            appliedSelected = selected;
            container.setSelected(selected);
            container.setBackground(selected ? WorkbenchUi.shape(c, WorkbenchUi.ACCENT, 9) : null);
            title.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED);
            pill.setTextColor(selected ? 0xb8121418 : 0x80e0e4ea);
        }
    }

    private static final class DirectStyleBinding {
        final TabButton railTab;
        final TabButton primaryTab;
        final View railPane;
        final View primaryPane;
        final TextView posSummary;
        final List<SegmentButton<StageMenuPresentation.RailPosition>> posButtons = new ArrayList<>();
        final View cardRow;
        final TextView cardSummary;
        final List<SegmentButton<StageMenuPresentation.CardStyleOption>> cardButtons = new ArrayList<>();
        final LinearLayout customDrawer;
        final TextView customTitle;
        final TextView customValue;
        final TextView customReset;
        final SeekBar customSlider;
        final View tiltRow;
        final TextView tiltSummary;
        final List<SegmentButton<StageMenuPresentation.RailTiltOption>> tiltButtons = new ArrayList<>();
        final TextView aspectSummary;
        final List<SegmentButton<StageMenuPresentation.AspectOption>> aspectButtons = new ArrayList<>();
        final TextView scaleSummary;
        final LinearLayout scaleDrawer;
        final TextView scaleValue;
        final TextView scaleReset;
        final SeekBar scaleSlider;
        final WorkbenchDialog dialog;
        final Actions actions;
        final boolean hasApp;
        final Runnable onFullscreenSync;

        StageMenuPresentation.DirectTab activeTab = lastDirectTab;
        boolean horizontalRail;
        boolean portraitScene;
        int customMin = WorkspaceStyle.MIN_CUSTOM_SIDE_RAIL_DP;
        int customMax = WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        boolean dragHorizontal;
        boolean dragPortrait;
        int dragCustomMin = WorkspaceStyle.MIN_CUSTOM_SIDE_RAIL_DP;
        int dragCustomMax = WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        boolean draggingCustom;
        boolean draggingScale;
        boolean customDragCancelled;
        boolean scaleDragCancelled;
        boolean syncingSliders;

        DirectStyleBinding(WorkbenchDialog dialog, Actions actions,
                           TabButton railTab, TabButton primaryTab, View railPane, View primaryPane,
                           TextView posSummary, View cardRow, TextView cardSummary,
                           LinearLayout customDrawer, TextView customTitle, TextView customValue,
                           TextView customReset, SeekBar customSlider,
                           View tiltRow, TextView tiltSummary,
                           TextView aspectSummary, TextView scaleSummary,
                           LinearLayout scaleDrawer, TextView scaleValue, TextView scaleReset, SeekBar scaleSlider,
                           boolean hasApp, Runnable onFullscreenSync) {
            this.dialog = dialog;
            this.actions = actions;
            this.railTab = railTab;
            this.primaryTab = primaryTab;
            this.railPane = railPane;
            this.primaryPane = primaryPane;
            this.posSummary = posSummary;
            this.cardRow = cardRow;
            this.cardSummary = cardSummary;
            this.customDrawer = customDrawer;
            this.customTitle = customTitle;
            this.customValue = customValue;
            this.customReset = customReset;
            this.customSlider = customSlider;
            this.tiltRow = tiltRow;
            this.tiltSummary = tiltSummary;
            this.aspectSummary = aspectSummary;
            this.scaleSummary = scaleSummary;
            this.scaleDrawer = scaleDrawer;
            this.scaleValue = scaleValue;
            this.scaleReset = scaleReset;
            this.scaleSlider = scaleSlider;
            this.hasApp = hasApp;
            this.onFullscreenSync = onFullscreenSync;
        }

        void cancelActiveSliderPreview(Context c) {
            boolean hadDrag = draggingCustom || draggingScale;
            if (!hadDrag) return;
            if (draggingCustom) {
                draggingCustom = false;
                customDragCancelled = true;
                customDrawer.setBackground(WorkbenchUi.field(c, 11));
            }
            if (draggingScale) {
                draggingScale = false;
                scaleDragCancelled = true;
                scaleDrawer.setBackground(WorkbenchUi.field(c, 11));
            }
            dialog.setPreviewPeek(false, null);
            actions.cancelStylePreview();
        }

        // Only the slider is visible during a drag. Refresh the hidden summaries at commit/cancel.
        private static String railLabel(int dp) { return dp + " dp"; }
        private static String scaleLabel(int percent) { return percent + "%"; }

        static int effectiveDefaultCustomDp(boolean horiz, boolean portrait, int min, int max) {
            return Math.max(min, Math.min(max, WorkspaceStyle.defaultCustomRailDpFor(horiz, portrait)));
        }

        void selectTab(Context c, StageMenuPresentation.DirectTab tab, WorkspaceStyle style,
                       boolean phonePortrait, boolean portrait, boolean fullscreen) {
            activeTab = tab == null ? StageMenuPresentation.DirectTab.RAIL : tab;
            lastDirectTab = activeTab;
            sync(c, style, phonePortrait, portrait, fullscreen);
        }

        void sync(Context c, WorkspaceStyle style, boolean phonePortrait, boolean portrait, boolean fullscreen) {
            StageMenuPresentation.RailPosition pos = StageMenuPresentation.RailPosition.resolve(style, phonePortrait);
            StageMenuPresentation.CardStyleOption card = StageMenuPresentation.CardStyleOption.resolve(style.cardMode);
            StageMenuPresentation.RailTiltOption tilt = StageMenuPresentation.RailTiltOption.resolve(style.flatRail);
            StageMenuPresentation.AspectOption aspect = StageMenuPresentation.AspectOption.resolve(style.aspectRatio, fullscreen);
            boolean hidden = pos == StageMenuPresentation.RailPosition.HIDDEN;
            boolean horiz = pos == StageMenuPresentation.RailPosition.TOP || pos == StageMenuPresentation.RailPosition.BOTTOM;
            boolean tiltEnabled = !hidden && card != StageMenuPresentation.CardStyleOption.ICONS;
            boolean customVisible = !hidden && card == StageMenuPresentation.CardStyleOption.CUSTOM;

            if (draggingCustom && (horiz != dragHorizontal || portrait != dragPortrait || !customVisible)) {
                cancelActiveSliderPreview(c);
                style = actions.currentStyle();
            } else if (draggingScale && fullscreen) {
                cancelActiveSliderPreview(c);
                style = actions.currentStyle();
            }

            horizontalRail = horiz;
            portraitScene = portrait;
            customMin = StageLayout.customRailMinDp(horiz);
            customMax = Math.max(customMin, actions.customRailMaxDp(horiz));
            int customDp = Math.max(customMin, Math.min(customMax, style.customRailDpFor(horiz, portrait)));

            railTab.apply(c, activeTab == StageMenuPresentation.DirectTab.RAIL, pos.shortLabel);
            primaryTab.apply(c, activeTab == StageMenuPresentation.DirectTab.PRIMARY, aspect.label);
            boolean layoutHeightChanged = false;
            int nextRailVis = activeTab == StageMenuPresentation.DirectTab.RAIL ? View.VISIBLE : View.GONE;
            int nextPrimaryVis = activeTab == StageMenuPresentation.DirectTab.PRIMARY ? View.VISIBLE : View.GONE;
            if (railPane.getVisibility() != nextRailVis) { railPane.setVisibility(nextRailVis); layoutHeightChanged = true; }
            if (primaryPane.getVisibility() != nextPrimaryVis) { primaryPane.setVisibility(nextPrimaryVis); layoutHeightChanged = true; }

            posSummary.setText(pos.summaryLabel);
            for (SegmentButton<StageMenuPresentation.RailPosition> btn : posButtons) {
                btn.apply(c, btn.value == pos, true);
            }

            cardRow.setAlpha(hidden ? .42f : 1f);
            String railText = customVisible ? railLabel(customDp) : null;
            cardSummary.setText(hidden ? "已隐藏" : customVisible
                    ? c.getString(R.string.stage_custom_rail_summary, railText) : card.label);
            for (SegmentButton<StageMenuPresentation.CardStyleOption> btn : cardButtons) {
                btn.apply(c, btn.value == card, !hidden);
            }

            int nextCustomVis = customVisible ? View.VISIBLE : View.GONE;
            if (customDrawer.getVisibility() != nextCustomVis) {
                customDrawer.setVisibility(nextCustomVis);
                layoutHeightChanged = true;
            }
            if (customVisible && !draggingCustom) {
                boolean adjustable = customMax > customMin;
                customTitle.setText(horiz ? "主窗 / 顶底栏分隔" : "主窗 / 侧栏分隔");
                customValue.setText(railText);
                int defaultDp = effectiveDefaultCustomDp(horiz, portrait, customMin, customMax);
                customReset.setVisibility(adjustable && customDp != defaultDp ? View.VISIBLE : View.GONE);
                customSlider.setEnabled(adjustable);
                syncingSliders = true;
                try {
                    customSlider.setMax(Math.max(0, customMax - customMin));
                    customSlider.setProgress(Math.max(0, customDp - customMin));
                } finally {
                    syncingSliders = false;
                }
                customSlider.setContentDescription(horiz ? "主窗与顶底栏分隔高度" : "主窗与侧栏分隔宽度");
            }

            tiltRow.setAlpha(tiltEnabled ? 1f : .42f);
            if (!tiltEnabled) {
                tiltSummary.setText(hidden ? "隐藏时不可用" : "仅图标固定平放");
                tiltSummary.setTextColor(WorkbenchUi.MUTED);
            } else {
                tiltSummary.setText(tilt.label);
                tiltSummary.setTextColor(WorkbenchUi.INK);
            }
            for (SegmentButton<StageMenuPresentation.RailTiltOption> btn : tiltButtons) {
                boolean selected = tiltEnabled ? btn.value == tilt : (!hidden && btn.value == StageMenuPresentation.RailTiltOption.FLAT);
                btn.apply(c, selected, tiltEnabled);
            }

            aspectSummary.setText(aspect.summary);
            for (SegmentButton<StageMenuPresentation.AspectOption> btn : aspectButtons) {
                boolean optEnabled = !btn.value.fullscreen || hasApp || fullscreen;
                btn.apply(c, btn.value == aspect, optEnabled);
            }

            int scalePct = Math.max(60, Math.min(100, Math.round(style.primaryScale * 100f)));
            String scaleText = scaleLabel(scalePct);
            scaleSummary.setText(fullscreen ? "全屏下铺满显示" : scaleText);
            scaleSummary.setTextColor(fullscreen ? WorkbenchUi.MUTED : WorkbenchUi.INK);
            scaleDrawer.setAlpha(fullscreen ? .42f : 1f);
            scaleSlider.setEnabled(!fullscreen);
            scaleReset.setEnabled(!fullscreen);
            if (!draggingScale) {
                scaleValue.setText(scaleText);
                scaleReset.setVisibility(!fullscreen && scalePct != 100 ? View.VISIBLE : View.GONE);
                syncingSliders = true;
                try {
                    scaleSlider.setProgress(scalePct - 60);
                } finally {
                    syncingSliders = false;
                }
            }
            if (layoutHeightChanged && dialog.isShowing()) {
                dialog.fit();
            }
            if (onFullscreenSync != null) onFullscreenSync.run();
        }
    }

    private static final class SegmentButton<T> {
        final T value;
        final LinearLayout container;
        final ImageView icon;
        final TextView label;
        final WorkbenchIcon.Kind iconKind;
        Boolean appliedSelected;
        Boolean appliedEnabled;

        SegmentButton(T value, LinearLayout container, ImageView icon, TextView label, WorkbenchIcon.Kind iconKind) {
            this.value = value;
            this.container = container;
            this.icon = icon;
            this.label = label;
            this.iconKind = iconKind;
        }

        void apply(Context c, boolean selected, boolean enabled) {
            if (appliedSelected != null && appliedSelected == selected
                    && appliedEnabled != null && appliedEnabled == enabled) {
                return;
            }
            appliedSelected = selected;
            appliedEnabled = enabled;
            container.setEnabled(enabled);
            container.setSelected(selected);
            container.setAlpha(enabled ? 1f : .42f);
            int fill = selected ? WorkbenchUi.ACCENT : WorkbenchUi.GROUP;
            int stroke = selected ? 0x66ffffff : WorkbenchUi.LINE;
            int fg = selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
            int mutedIcon = selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED;
            container.setBackground(WorkbenchUi.touchBorder(c, fill, stroke, 11));
            label.setTextColor(fg);
            if (icon != null && iconKind != null) {
                icon.setImageDrawable(new WorkbenchIcon(iconKind, mutedIcon));
            }
        }
    }

    private static final class HeroCardViews {
        final LinearLayout card;
        final ImageView icon;
        final TextView title;
        final TextView badge;
        final TextView subtitle;

        HeroCardViews(LinearLayout card, ImageView icon, TextView title, TextView badge, TextView subtitle) {
            this.card = card;
            this.icon = icon;
            this.title = title;
            this.badge = badge;
            this.subtitle = subtitle;
        }

        void bind(Context c, WorkbenchIcon.Kind iconKind, StageMenuPresentation.Row row, boolean longClickable) {
            card.setBackground(WorkbenchUi.touchBorder(c, row.backgroundColor(), row.borderColor(), 15));
            card.setEnabled(row.enabled || longClickable);
            card.setClickable(row.enabled);
            card.setLongClickable(longClickable);
            card.setAlpha(row.enabled ? 1f : .38f);
            String desc = row.contentDescription(row.subtitle);
            card.setContentDescription(longClickable ? desc + "，长按可更换此快捷卡" : desc);
            card.setTooltipText(row.subtitle);
            icon.setImageDrawable(new WorkbenchIcon(iconKind, row.iconColor()));
            title.setText(row.label);
            title.setTextColor(row.labelColor());
            if (row.badge != null && !row.badge.isEmpty()) {
                badge.setVisibility(View.VISIBLE);
                badge.setText(row.badge);
                badge.setTextColor(row.badgeTextColor());
                badge.setBackground(WorkbenchUi.shape(c, row.badgeFillColor(), 99));
            } else {
                badge.setVisibility(View.GONE);
            }
            subtitle.setText(row.subtitle == null ? "" : row.subtitle);
            subtitle.setTextColor(row.subtitleColor());
        }
    }

    static WorkbenchDialog create(Activity activity, View anchor, String app, String memory,
                                  String powerSummary, int powerColor, boolean fullscreen,
                                  boolean multiMember, boolean railActive,
                                  boolean cardCommands, boolean parallelMode, boolean showPairAxis,
                                  ScreenOnMode screenOnMode, boolean powerOverlay, WorkspaceStyle style,
                                  boolean supportsTopRail, boolean unlimitedBudget, Actions actions) {
        boolean hasApp = app != null;
        StageMenuPresentation presentation = new StageMenuPresentation(
                hasApp, multiMember, fullscreen, railActive, android.os.Build.VERSION.SDK_INT, cardCommands,
                parallelMode, showPairAxis, screenOnMode, powerOverlay, actions.parallelMenusPinned(), style, supportsTopRail,
                actions.menuSlots(), actions.isDockVisible(), unlimitedBudget);
        String surfaceTitle = parallelMode ? "多任务" : "工作台";
        WorkbenchDialog d = new WorkbenchDialog(activity, surfaceTitle, null, 480).anchoredTo(anchor).menuSurface();

        headerRow(d, hasApp ? app : surfaceTitle, hasApp, memory, powerSummary, powerColor, actions::back, actions::memory);
        modeStrip(d, presentation.modeRow(), parallelMode, actions::multitask);
        Runnable heroFullscreenSync = heroCards(d, presentation.heroRows(), parallelMode, hasApp, actions);

        if (presentation.showsStageDirectControls()) {
            stageDirectControls(d, style == null ? WorkspaceStyle.DEFAULT : style, supportsTopRail, hasApp, fullscreen, actions, heroFullscreenSync);
        } else if (!presentation.modeActionRows().isEmpty()) {
            modeActionsBlock(d, "多任务操作", presentation.modeActionRows(), actions);
        }

        quickActionGrid(d, presentation.quickActionRows(), actions);

        hairline(d, 10);
        if (hasApp) {
            Button close = d.action("关闭当前窗口", false, () -> d.runAfterDismiss(actions::remove));
            styleFooterButton(close, WorkbenchUi.TILE, WorkbenchUi.LINE, WorkbenchUi.INK);
            close.setContentDescription("关闭当前应用窗口，保留其他窗口");
        }
        Button exit = d.action("退出工作台", false, () -> d.runAfterDismiss(actions::exit));
        styleFooterButton(exit, WorkbenchUi.DANGER_SURFACE, 0x44ff8c82, WorkbenchUi.DANGER);
        return d;
    }

    static void updateMemorySummary(WorkbenchDialog dialog, String memory) {
        TextView value = dialog.body.findViewWithTag(MEMORY_VALUE_TAG);
        if (value == null) return;
        value.setText(memory);
        View row = (View) value.getParent();
        row.setContentDescription("系统可用内存，" + memory + "，点击查看内存与功耗详情");
    }

    static void updatePowerSummary(WorkbenchDialog dialog, String powerSummary, int powerColor) {
        View chip = dialog.body.findViewWithTag(POWER_CHIP_TAG);
        TextView value = dialog.body.findViewWithTag(POWER_VALUE_TAG);
        if (chip == null || value == null) return;
        if (powerSummary == null || powerSummary.isEmpty()) {
            chip.setVisibility(View.GONE);
            return;
        }
        chip.setVisibility(View.VISIBLE);
        if (!powerSummary.contentEquals(value.getText())) value.setText(powerSummary);
        value.setTextColor(powerColor);
        chip.setContentDescription("实时功耗与温度，" + powerSummary + "，点击查看详情");
    }

    static void updateDirectStyle(WorkbenchDialog dialog, WorkspaceStyle style, boolean phonePortrait, boolean fullscreen) {
        updateDirectStyle(dialog, style, phonePortrait, phonePortrait, fullscreen);
    }

    static void updateDirectStyle(WorkbenchDialog dialog, WorkspaceStyle style, boolean phonePortrait, boolean portrait, boolean fullscreen) {
        if (dialog == null || dialog.body == null) return;
        Object binding = dialog.body.getTag(R.id.stage_direct_style);
        if (binding instanceof DirectStyleBinding) {
            ((DirectStyleBinding) binding).sync(dialog.getContext(), style == null ? WorkspaceStyle.DEFAULT : style, phonePortrait, portrait, fullscreen);
        }
    }

    static void cancelActiveSliderPreview(WorkbenchDialog dialog) {
        if (dialog == null || dialog.body == null) return;
        Object binding = dialog.body.getTag(R.id.stage_direct_style);
        if (binding instanceof DirectStyleBinding) {
            ((DirectStyleBinding) binding).cancelActiveSliderPreview(dialog.getContext());
        }
    }

    private static void headerRow(WorkbenchDialog d, String title, boolean hasApp, String memory,
                                  String powerSummary, int powerColor, Runnable backAction, Runnable memoryAction) {
        Context c = d.getContext();
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(WorkbenchUi.dp(c, 4), 0, WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 10));
        if (hasApp) {
            View dot = new View(c);
            dot.setBackground(WorkbenchUi.shape(c, WorkbenchUi.SUCCESS, 4));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 8));
            dotParams.rightMargin = WorkbenchUi.dp(c, 8);
            bar.addView(dot, dotParams);
        }
        TextView name = WorkbenchUi.text(c, title, 15, WorkbenchUi.INK);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));

        if (hasApp) {
            LinearLayout backChip = new LinearLayout(c);
            backChip.setGravity(Gravity.CENTER_VERTICAL);
            backChip.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 5));
            backChip.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.GROUP, WorkbenchUi.LINE, 99));
            backChip.setFocusable(true);
            backChip.setContentDescription("向当前应用发送一次返回");
            backChip.setTooltipText("向当前应用发送一次返回");
            backChip.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.BACK, WorkbenchUi.MUTED),
                    new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 13), WorkbenchUi.dp(c, 13)));
            TextView backLabel = WorkbenchUi.text(c, "返回", 11, WorkbenchUi.INK);
            backLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(-2, -2);
            backLp.leftMargin = WorkbenchUi.dp(c, 3);
            backChip.addView(backLabel, backLp);
            backChip.setOnClickListener(v -> d.runAfterDismiss(backAction));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
            chipLp.leftMargin = WorkbenchUi.dp(c, 6);
            bar.addView(backChip, chipLp);
        }

        LinearLayout powerChip = new LinearLayout(c);
        powerChip.setTag(POWER_CHIP_TAG);
        powerChip.setGravity(Gravity.CENTER_VERTICAL);
        powerChip.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 5));
        powerChip.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.GROUP, WorkbenchUi.LINE, 99));
        powerChip.setFocusable(true);
        powerChip.setTooltipText("查看内存与功耗详情");
        TextView powerValue = WorkbenchUi.text(c, powerSummary == null ? "" : powerSummary, 11, powerColor);
        powerValue.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        powerValue.setFontFeatureSettings("tnum");
        powerValue.setMaxLines(1);
        powerValue.setTag(POWER_VALUE_TAG);
        powerChip.addView(powerValue);
        powerChip.setOnClickListener(v -> d.runAfterDismiss(memoryAction));
        if (powerSummary == null || powerSummary.isEmpty()) {
            powerChip.setVisibility(View.GONE);
        } else {
            powerChip.setContentDescription("实时功耗与温度，" + powerSummary + "，点击查看详情");
        }
        LinearLayout.LayoutParams powerParams = new LinearLayout.LayoutParams(-2, -2);
        powerParams.leftMargin = WorkbenchUi.dp(c, 6);
        bar.addView(powerChip, powerParams);

        LinearLayout memChip = new LinearLayout(c);
        memChip.setGravity(Gravity.CENTER_VERTICAL);
        memChip.setPadding(WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 5));
        memChip.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.GROUP, WorkbenchUi.LINE, 99));
        memChip.setFocusable(true);
        memChip.setContentDescription("系统可用内存，" + memory + "，点击查看内存与功耗详情");
        memChip.setTooltipText("查看内存与功耗详情");
        TextView prefix = WorkbenchUi.text(c, "可用", 11, WorkbenchUi.MUTED);
        prefix.setMaxLines(1);
        memChip.addView(prefix);
        TextView value = WorkbenchUi.text(c, memory, 11, 0xe6eef2f7);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        value.setMaxLines(1);
        value.setTag(MEMORY_VALUE_TAG);
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
        valueParams.leftMargin = WorkbenchUi.dp(c, 4);
        memChip.addView(value, valueParams);
        ImageView next = WorkbenchUi.icon(c, WorkbenchIcon.Kind.NEXT, WorkbenchUi.MUTED);
        LinearLayout.LayoutParams nextParams = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 12));
        nextParams.leftMargin = WorkbenchUi.dp(c, 3);
        memChip.addView(next, nextParams);
        memChip.setOnClickListener(v -> d.runAfterDismiss(memoryAction));
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
        chipParams.leftMargin = WorkbenchUi.dp(c, 6);
        bar.addView(memChip, chipParams);

        d.body.addView(bar);
        hairline(d, 0);
    }

    private static void modeStrip(WorkbenchDialog d, StageMenuPresentation.Row row, boolean parallelMode, Runnable switchMode) {
        Context c = d.getContext();
        LinearLayout strip = new LinearLayout(c);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 9));
        strip.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 15));
        strip.setFocusable(true);
        strip.setContentDescription("当前模式：" + row.label + "，点击切换工作台模式");

        FrameLayout iconBox = new FrameLayout(c);
        iconBox.setBackground(WorkbenchUi.shape(c, 0x1cffffff, 10));
        iconBox.addView(WorkbenchUi.icon(c, parallelMode ? WorkbenchIcon.Kind.MULTITASK : WorkbenchIcon.Kind.APPS, WorkbenchUi.ACCENT),
                new FrameLayout.LayoutParams(WorkbenchUi.dp(c, 18), WorkbenchUi.dp(c, 18), Gravity.CENTER));
        strip.addView(iconBox, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 34), WorkbenchUi.dp(c, 34)));

        LinearLayout words = WorkbenchUi.column(c);
        TextView title = WorkbenchUi.text(c, row.label, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        words.addView(title);
        TextView desc = WorkbenchUi.text(c, row.subtitle == null ? "" : row.subtitle, 11, WorkbenchUi.MUTED);
        desc.setMaxLines(1);
        desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = WorkbenchUi.dp(c, 2);
        words.addView(desc, descLp);
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, -2, 1);
        wordsLp.leftMargin = WorkbenchUi.dp(c, 10);
        wordsLp.rightMargin = WorkbenchUi.dp(c, 8);
        strip.addView(words, wordsLp);

        LinearLayout pill = new LinearLayout(c);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 5));
        pill.setBackground(WorkbenchUi.shape(c, 0x22ffffff, 99));
        TextView pillText = WorkbenchUi.text(c, row.badge != null ? row.badge : "切换模式", 11, WorkbenchUi.ACCENT);
        pillText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.addView(pillText);
        ImageView arrow = WorkbenchUi.icon(c, WorkbenchIcon.Kind.NEXT, WorkbenchUi.ACCENT);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 12));
        arrowLp.leftMargin = WorkbenchUi.dp(c, 2);
        pill.addView(arrow, arrowLp);
        strip.addView(pill);

        strip.setOnClickListener(v -> d.runAfterDismiss(switchMode));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = WorkbenchUi.dp(c, 10);
        d.body.addView(strip, lp);
    }

    private static Runnable heroCards(WorkbenchDialog d, List<StageMenuPresentation.Row> rows, boolean parallelMode, boolean hasApp, Actions actions) {
        if (rows.isEmpty()) return null;
        Context c = d.getContext();
        LinearLayout container = new LinearLayout(c);
        container.setBaselineAligned(false);
        LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(-1, -2);
        containerParams.topMargin = WorkbenchUi.dp(c, 9);
        List<Runnable> fullscreenSyncs = new ArrayList<>();

        for (StageMenuPresentation.Row row : rows) {
            WorkbenchIcon.Kind iconKind = iconForCommand(row.command);
            LinearLayout card = WorkbenchUi.column(c);
            card.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
            card.setFocusable(true);

            LinearLayout topRow = new LinearLayout(c);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = WorkbenchUi.icon(c, iconKind, row.iconColor());
            topRow.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 17), WorkbenchUi.dp(c, 17)));
            TextView title = WorkbenchUi.text(c, row.label, 13, row.labelColor());
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1);
            titleLp.leftMargin = WorkbenchUi.dp(c, 6);
            titleLp.rightMargin = WorkbenchUi.dp(c, 4);
            topRow.addView(title, titleLp);

            TextView badge = WorkbenchUi.text(c, "", 10, row.badgeTextColor());
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setPadding(WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 2));
            topRow.addView(badge);
            card.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

            TextView subtitle = WorkbenchUi.text(c, "", 11, row.subtitleColor());
            subtitle.setMaxLines(1);
            subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = WorkbenchUi.dp(c, 5);
            card.addView(subtitle, subLp);

            HeroCardViews views = new HeroCardViews(card, icon, title, badge, subtitle);
            boolean canLongPress = row.slotIndex >= 0;

            if (row.command == StageMenuPresentation.Command.DOCK_VISIBLE) {
                // Always attach click listener so exiting fullscreen in the same menu re-enables tapping immediately.
                card.setOnClickListener(v -> {
                    if (!parallelMode && actions.isFullscreen()) {
                        views.bind(c, iconKind,
                                StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), true, false)
                                        .withSlotIndex(row.slotIndex), canLongPress);
                        return;
                    }
                    actions.toggleDockVisible();
                    views.bind(c, iconKind,
                            StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), actions.isFullscreen(), parallelMode)
                                    .withSlotIndex(row.slotIndex), canLongPress);
                });
            } else if (row.enabled) {
                if (row.command == StageMenuPresentation.Command.RAIL_ACTIVITY) {
                    card.setOnClickListener(v -> {
                        actions.railActivity();
                        views.bind(c, iconKind,
                                StageMenuPresentation.railActivityRow(actions.isRailActive(), parallelMode, android.os.Build.VERSION.SDK_INT)
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else if (row.command == StageMenuPresentation.Command.PIN_PARALLEL_MENUS) {
                    card.setOnClickListener(v -> {
                        actions.setParallelMenusPinned(!actions.parallelMenusPinned());
                        views.bind(c, iconKind,
                                StageMenuPresentation.parallelMenusRow(actions.parallelMenusPinned())
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else if (row.command == StageMenuPresentation.Command.POWER_OVERLAY) {
                    card.setOnClickListener(v -> {
                        actions.powerOverlay();
                        views.bind(c, iconKind,
                                StageMenuPresentation.powerOverlayRow(actions.isPowerOverlay())
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else {
                    Runnable handler = handlerFor(row.command, actions);
                    card.setOnClickListener(v -> d.runAfterDismiss(handler));
                }
            }
            if (canLongPress) {
                int slotIndex = row.slotIndex;
                card.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    d.runAfterDismiss(() -> actions.editHeroSlot(slotIndex));
                    return true;
                });
            }
            // Bind visual & clickable/longClickable states after attaching listeners so disabled cards stay non-clickable.
            views.bind(c, iconKind, row, canLongPress);

            if (row.command == StageMenuPresentation.Command.DOCK_VISIBLE) {
                int slotIndex = row.slotIndex;
                fullscreenSyncs.add(() -> views.bind(c, iconKind,
                        StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), actions.isFullscreen(), parallelMode)
                                .withSlotIndex(slotIndex), canLongPress));
            } else if (row.command == StageMenuPresentation.Command.WORKSPACE_FULLSCREEN) {
                int slotIndex = row.slotIndex;
                fullscreenSyncs.add(() -> views.bind(c, iconKind,
                        StageMenuPresentation.fullscreenRow(actions.isFullscreen(), hasApp, parallelMode)
                                .withSlotIndex(slotIndex), canLongPress));
            }

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0, -2, 1);
            if (container.getChildCount() > 0) cardParams.leftMargin = WorkbenchUi.dp(c, 8);
            container.addView(card, cardParams);
        }
        d.body.addView(container, containerParams);
        if (fullscreenSyncs.isEmpty()) return null;
        return () -> { for (Runnable sync : fullscreenSyncs) sync.run(); };
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private static void stageDirectControls(WorkbenchDialog d, WorkspaceStyle initialStyle,
                                            boolean supportsTopRail, boolean hasApp, boolean fullscreen, Actions actions,
                                            Runnable onFullscreenSync) {
        Context c = d.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
        box.setBackground(WorkbenchUi.groupCard(c, 15));

        LinearLayout tabBar = new LinearLayout(c);
        tabBar.setBaselineAligned(false);
        tabBar.setPadding(WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3));
        android.graphics.drawable.GradientDrawable tabBarBg = WorkbenchUi.shape(c, 0x45000000, 11);
        tabBarBg.setStroke(Math.max(1, WorkbenchUi.dp(c, .75f)), 0x16ffffff);
        tabBar.setBackground(tabBarBg);
        TabButton railTab = buildTabButton(c, StageMenuPresentation.DirectTab.RAIL);
        TabButton primaryTab = buildTabButton(c, StageMenuPresentation.DirectTab.PRIMARY);
        tabBar.addView(railTab.container, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rightTabLp = new LinearLayout.LayoutParams(0, -2, 1);
        rightTabLp.leftMargin = WorkbenchUi.dp(c, 4);
        tabBar.addView(primaryTab.container, rightTabLp);
        box.addView(tabBar, new LinearLayout.LayoutParams(-1, -2));

        // === Tab 1: Rail controls ===
        LinearLayout railPane = WorkbenchUi.column(c);
        LinearLayout.LayoutParams paneLp = new LinearLayout.LayoutParams(-1, -2);
        paneLp.topMargin = WorkbenchUi.dp(c, 10);

        TextView posSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        posSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        railPane.addView(sectionHeader(c, "方向", posSummary));

        LinearLayout posGroup = new LinearLayout(c);
        posGroup.setBaselineAligned(false);
        LinearLayout.LayoutParams posGroupLp = new LinearLayout.LayoutParams(-1, -2);
        posGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        railPane.addView(posGroup, posGroupLp);

        LinearLayout cardRow = WorkbenchUi.column(c);
        LinearLayout.LayoutParams cardRowLp = new LinearLayout.LayoutParams(-1, -2);
        cardRowLp.topMargin = WorkbenchUi.dp(c, 10);
        TextView cardSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        cardSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cardRow.addView(sectionHeader(c, "尺寸", cardSummary));
        LinearLayout cardGroup = new LinearLayout(c);
        cardGroup.setBaselineAligned(false);
        LinearLayout.LayoutParams cardGroupLp = new LinearLayout.LayoutParams(-1, -2);
        cardGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        cardRow.addView(cardGroup, cardGroupLp);

        LinearLayout customDrawer = buildSliderDrawer(c);
        LinearLayout.LayoutParams customDrawerLp = new LinearLayout.LayoutParams(-1, -2);
        customDrawerLp.topMargin = WorkbenchUi.dp(c, 7);
        TextView customTitle = WorkbenchUi.text(c, "主窗 / 侧栏分隔", 11, WorkbenchUi.MUTED);
        customTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView customValue = buildSliderValueView(c);
        TextView customReset = buildResetPill(c, "重置");
        customDrawer.addView(buildSliderHeader(c, customTitle, customValue, customReset));
        SeekBar customSlider = buildCompactSeekBar(c, "主窗与应用栏分隔");
        customDrawer.addView(customSlider, new LinearLayout.LayoutParams(-1, WorkbenchUi.dp(c, 34)));
        LinearLayout customEnds = new LinearLayout(c);
        customEnds.setPadding(WorkbenchUi.dp(c, 2), 0, WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 2));
        TextView mainMore = WorkbenchUi.text(c, "主窗更大", 10, 0x99e0e4ea);
        TextView railMore = WorkbenchUi.text(c, "应用栏更大", 10, 0x99e0e4ea);
        customEnds.addView(mainMore, new LinearLayout.LayoutParams(0, -2, 1));
        customEnds.addView(railMore);
        customDrawer.addView(customEnds);
        cardRow.addView(customDrawer, customDrawerLp);
        railPane.addView(cardRow, cardRowLp);

        LinearLayout tiltRow = WorkbenchUi.column(c);
        LinearLayout.LayoutParams tiltRowLp = new LinearLayout.LayoutParams(-1, -2);
        tiltRowLp.topMargin = WorkbenchUi.dp(c, 10);
        TextView tiltSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        tiltSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tiltRow.addView(sectionHeader(c, "倾斜角度", tiltSummary));
        LinearLayout tiltGroup = new LinearLayout(c);
        tiltGroup.setBaselineAligned(false);
        LinearLayout.LayoutParams tiltGroupLp = new LinearLayout.LayoutParams(-1, -2);
        tiltGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        tiltRow.addView(tiltGroup, tiltGroupLp);
        railPane.addView(tiltRow, tiltRowLp);
        box.addView(railPane, paneLp);

        // === Tab 2: Primary window controls ===
        LinearLayout primaryPane = WorkbenchUi.column(c);
        LinearLayout.LayoutParams primaryPaneLp = new LinearLayout.LayoutParams(-1, -2);
        primaryPaneLp.topMargin = WorkbenchUi.dp(c, 10);

        TextView aspectSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        aspectSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        primaryPane.addView(sectionHeader(c, "主窗比例", aspectSummary));

        LinearLayout aspectGrid = WorkbenchUi.column(c);
        LinearLayout.LayoutParams aspectGridLp = new LinearLayout.LayoutParams(-1, -2);
        aspectGridLp.topMargin = WorkbenchUi.dp(c, 6);
        primaryPane.addView(aspectGrid, aspectGridLp);

        TextView scaleSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        scaleSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout scaleHeader = sectionHeader(c, "显示缩放", scaleSummary);
        LinearLayout.LayoutParams scaleHeadLp = new LinearLayout.LayoutParams(-1, -2);
        scaleHeadLp.topMargin = WorkbenchUi.dp(c, 10);
        primaryPane.addView(scaleHeader, scaleHeadLp);

        LinearLayout scaleDrawer = buildSliderDrawer(c);
        LinearLayout.LayoutParams scaleDrawerLp = new LinearLayout.LayoutParams(-1, -2);
        scaleDrawerLp.topMargin = WorkbenchUi.dp(c, 6);
        TextView scaleTitle = WorkbenchUi.text(c, "纯显示缩放（不改应用分辨率）", 11, WorkbenchUi.MUTED);
        TextView scaleValue = buildSliderValueView(c);
        TextView scaleReset = buildResetPill(c, "100%");
        scaleDrawer.addView(buildSliderHeader(c, scaleTitle, scaleValue, scaleReset));
        SeekBar scaleSlider = buildCompactSeekBar(c, "主窗显示缩放");
        scaleSlider.setMax(40);
        scaleDrawer.addView(scaleSlider, new LinearLayout.LayoutParams(-1, WorkbenchUi.dp(c, 34)));
        primaryPane.addView(scaleDrawer, scaleDrawerLp);
        box.addView(primaryPane, primaryPaneLp);

        DirectStyleBinding binding = new DirectStyleBinding(
                d, actions,
                railTab, primaryTab, railPane, primaryPane,
                posSummary, cardRow, cardSummary,
                customDrawer, customTitle, customValue, customReset, customSlider,
                tiltRow, tiltSummary,
                aspectSummary, scaleSummary,
                scaleDrawer, scaleValue, scaleReset, scaleSlider,
                hasApp, onFullscreenSync);
        d.body.setTag(R.id.stage_direct_style, binding);

        railTab.container.setOnClickListener(v -> binding.selectTab(c, StageMenuPresentation.DirectTab.RAIL,
                actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen()));
        primaryTab.container.setOnClickListener(v -> binding.selectTab(c, StageMenuPresentation.DirectTab.PRIMARY,
                actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen()));

        for (StageMenuPresentation.RailPosition pos : StageMenuPresentation.RailPosition.options()) {
            WorkbenchIcon.Kind iconKind = iconForRailPosition(pos);
            SegmentButton<StageMenuPresentation.RailPosition> btn = buildIconSegment(c, pos, iconKind, pos.shortLabel);
            btn.container.setContentDescription("应用栏方向：" + pos.summaryLabel);
            btn.container.setOnClickListener(v -> {
                actions.applyRailPosition(pos);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (posGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            posGroup.addView(btn.container, lp);
            binding.posButtons.add(btn);
        }

        for (StageMenuPresentation.CardStyleOption opt : StageMenuPresentation.CardStyleOption.values()) {
            SegmentButton<StageMenuPresentation.CardStyleOption> btn = buildTextSegment(c, opt, opt.label);
            btn.container.setContentDescription("应用栏尺寸：" + opt.label);
            btn.container.setOnClickListener(v -> {
                actions.applyCardMode(opt.mode);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (cardGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            cardGroup.addView(btn.container, lp);
            binding.cardButtons.add(btn);
        }

        customReset.setOnClickListener(v -> {
            int defaultDp = DirectStyleBinding.effectiveDefaultCustomDp(
                    binding.horizontalRail, binding.portraitScene, binding.customMin, binding.customMax);
            actions.commitCustomRailDimension(binding.horizontalRail, binding.portraitScene, defaultDp);
            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
        });
        customSlider.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) binding.customDragCancelled = false;
            else if (action == MotionEvent.ACTION_CANCEL) binding.customDragCancelled = true;
            return false;
        });
        customSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                binding.customDragCancelled = false;
                binding.draggingCustom = true;
                binding.dragHorizontal = binding.horizontalRail;
                binding.dragPortrait = binding.portraitScene;
                binding.dragCustomMin = binding.customMin;
                binding.dragCustomMax = binding.customMax;
                customDrawer.setBackground(WorkbenchUi.glass(c, 12));
                d.setPreviewPeek(true, customDrawer);
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (binding.syncingSliders) return;
                boolean horiz = binding.draggingCustom ? binding.dragHorizontal : binding.horizontalRail;
                boolean portrait = binding.draggingCustom ? binding.dragPortrait : binding.portraitScene;
                int min = binding.draggingCustom ? binding.dragCustomMin : binding.customMin;
                int max = binding.draggingCustom ? binding.dragCustomMax : binding.customMax;
                int dp = min + progress;
                customValue.setText(DirectStyleBinding.railLabel(dp));
                int defaultDp = DirectStyleBinding.effectiveDefaultCustomDp(horiz, portrait, min, max);
                customReset.setVisibility(max > min && dp != defaultDp ? View.VISIBLE : View.GONE);
                if (fromUser) {
                    if (binding.draggingCustom) {
                        actions.previewCustomRailDimension(horiz, portrait, dp);
                    } else {
                        // Keyboard or accessibility adjustments do not emit start/stop tracking callbacks.
                        actions.commitCustomRailDimension(horiz, portrait, dp);
                        binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                    }
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                boolean wasDragging = binding.draggingCustom;
                boolean cancelled = binding.customDragCancelled;
                binding.draggingCustom = false;
                binding.customDragCancelled = false;
                customDrawer.setBackground(WorkbenchUi.field(c, 11));
                d.setPreviewPeek(false, customDrawer);
                if (!wasDragging || cancelled) {
                    actions.cancelStylePreview();
                } else {
                    int dp = binding.dragCustomMin + seekBar.getProgress();
                    actions.commitCustomRailDimension(binding.dragHorizontal, binding.dragPortrait, dp);
                }
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            }
        });

        for (StageMenuPresentation.RailTiltOption opt : StageMenuPresentation.RailTiltOption.values()) {
            WorkbenchIcon.Kind iconKind = opt.flat ? WorkbenchIcon.Kind.RAIL_FLAT : WorkbenchIcon.Kind.RAIL_TILTED;
            SegmentButton<StageMenuPresentation.RailTiltOption> btn = buildInlineIconSegment(c, opt, iconKind, opt.label);
            btn.container.setContentDescription("应用栏倾斜角度：" + opt.label);
            btn.container.setOnClickListener(v -> {
                actions.applyFlatRail(opt.flat);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (tiltGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            tiltGroup.addView(btn.container, lp);
            binding.tiltButtons.add(btn);
        }

        StageMenuPresentation.AspectOption[] aspectOptions = StageMenuPresentation.AspectOption.values();
        int columns = 3;
        for (int rowStart = 0; rowStart < aspectOptions.length; rowStart += columns) {
            LinearLayout row = new LinearLayout(c);
            row.setBaselineAligned(false);
            int rowEnd = Math.min(aspectOptions.length, rowStart + columns);
            for (int i = rowStart; i < rowEnd; i++) {
                StageMenuPresentation.AspectOption opt = aspectOptions[i];
                SegmentButton<StageMenuPresentation.AspectOption> btn = buildTextSegment(c, opt, opt.label);
                btn.container.setContentDescription("主窗比例：" + opt.summary);
                btn.container.setOnClickListener(v -> {
                    if (opt.fullscreen) {
                        if (!actions.isFullscreen()) {
                            actions.setFullscreen(true);
                            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                        }
                        return;
                    }
                    actions.applyAspectRatio(opt.ratio);
                    binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (i > rowStart) lp.leftMargin = WorkbenchUi.dp(c, 6);
                row.addView(btn.container, lp);
                binding.aspectButtons.add(btn);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (rowStart > 0) rowLp.topMargin = WorkbenchUi.dp(c, 6);
            aspectGrid.addView(row, rowLp);
        }

        scaleReset.setOnClickListener(v -> {
            actions.commitPrimaryScale(1f);
            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
        });
        scaleSlider.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) binding.scaleDragCancelled = false;
            else if (action == MotionEvent.ACTION_CANCEL) binding.scaleDragCancelled = true;
            return false;
        });
        scaleSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                binding.scaleDragCancelled = false;
                binding.draggingScale = true;
                scaleDrawer.setBackground(WorkbenchUi.glass(c, 12));
                d.setPreviewPeek(true, scaleDrawer);
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (binding.syncingSliders) return;
                int pct = 60 + progress;
                scaleValue.setText(DirectStyleBinding.scaleLabel(pct));
                scaleReset.setVisibility(pct != 100 ? View.VISIBLE : View.GONE);
                if (fromUser) {
                    if (binding.draggingScale) {
                        actions.previewPrimaryScale(pct / 100f);
                    } else {
                        actions.commitPrimaryScale(pct / 100f);
                        binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                    }
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                boolean wasDragging = binding.draggingScale;
                boolean cancelled = binding.scaleDragCancelled;
                binding.draggingScale = false;
                binding.scaleDragCancelled = false;
                scaleDrawer.setBackground(WorkbenchUi.field(c, 11));
                d.setPreviewPeek(false, scaleDrawer);
                if (!wasDragging || cancelled) {
                    actions.cancelStylePreview();
                } else {
                    int pct = 60 + seekBar.getProgress();
                    actions.commitPrimaryScale(pct / 100f);
                }
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            }
        });

        binding.sync(c, initialStyle, supportsTopRail, actions.isPortraitScene(), fullscreen);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(-1, -2);
        boxLp.topMargin = WorkbenchUi.dp(c, 9);
        d.body.addView(box, boxLp);
    }

    private static TabButton buildTabButton(Context c, StageMenuPresentation.DirectTab tab) {
        LinearLayout container = new LinearLayout(c);
        container.setGravity(Gravity.CENTER);
        container.setMinimumHeight(WorkbenchUi.dp(c, 32));
        container.setPadding(WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 6));
        container.setFocusable(true);
        container.setContentDescription(tab.label + "设置");
        TextView title = WorkbenchUi.text(c, tab.label, 12, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        container.addView(title);
        TextView pill = WorkbenchUi.text(c, "", 10, WorkbenchUi.MUTED);
        pill.setMaxLines(1);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
        pillLp.leftMargin = WorkbenchUi.dp(c, 5);
        container.addView(pill, pillLp);
        return new TabButton(tab, container, title, pill);
    }

    private static LinearLayout buildSliderDrawer(Context c) {
        LinearLayout drawer = WorkbenchUi.column(c);
        drawer.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 4));
        drawer.setBackground(WorkbenchUi.field(c, 11));
        return drawer;
    }

    private static TextView buildSliderValueView(Context c) {
        TextView value = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        value.setFontFeatureSettings("tnum");
        value.setMaxLines(1);
        return value;
    }

    private static TextView buildResetPill(Context c, String label) {
        TextView reset = WorkbenchUi.text(c, label, 10, WorkbenchUi.INK);
        reset.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        reset.setPadding(WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2));
        reset.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 99));
        reset.setFocusable(true);
        reset.setContentDescription("恢复默认" + label);
        return reset;
    }

    private static LinearLayout buildSliderHeader(Context c, TextView title, TextView value, TextView reset) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(-2, -2);
        valLp.leftMargin = WorkbenchUi.dp(c, 6);
        row.addView(value, valLp);
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-2, -2);
        resetLp.leftMargin = WorkbenchUi.dp(c, 6);
        row.addView(reset, resetLp);
        return row;
    }

    private static SeekBar buildCompactSeekBar(Context c, String description) {
        SeekBar bar = new SeekBar(c);
        bar.setProgressTintList(ColorStateList.valueOf(WorkbenchUi.ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x30ffffff));
        bar.setContentDescription(description);
        return bar;
    }

    private static <T> SegmentButton<T> buildInlineIconSegment(Context c, T value, WorkbenchIcon.Kind iconKind, String text) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(WorkbenchUi.dp(c, 34));
        box.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 6));
        box.setFocusable(true);
        ImageView icon = WorkbenchUi.icon(c, iconKind, WorkbenchUi.MUTED);
        box.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 15), WorkbenchUi.dp(c, 15)));
        TextView label = WorkbenchUi.text(c, text, 11, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setMaxLines(1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = WorkbenchUi.dp(c, 5);
        box.addView(label, lp);
        return new SegmentButton<>(value, box, icon, label, iconKind);
    }

    private static void modeActionsBlock(WorkbenchDialog d, String heading, List<StageMenuPresentation.Row> rows, Actions actions) {
        Context c = d.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
        box.setBackground(WorkbenchUi.groupCard(c, 15));
        box.addView(sectionHeader(c, heading, null));
        addTwoColumnGrid(d, box, rows, actions, 7);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = WorkbenchUi.dp(c, 9);
        d.body.addView(box, lp);
    }

    private static void quickActionGrid(WorkbenchDialog d, List<StageMenuPresentation.Row> rows, Actions actions) {
        if (rows.isEmpty()) return;
        addTwoColumnGrid(d, d.body, rows, actions, 9);
    }

    private static void addTwoColumnGrid(WorkbenchDialog d, LinearLayout parent, List<StageMenuPresentation.Row> rows,
                                         Actions actions, int topMarginDp) {
        Context c = d.getContext();
        LinearLayout grid = WorkbenchUi.column(c);
        for (int i = 0; i < rows.size(); i += 2) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lineLp.topMargin = WorkbenchUi.dp(c, 7);
            if (i + 1 == rows.size()) {
                line.addView(quickTile(d, rows.get(i), actions), new LinearLayout.LayoutParams(-1, -2));
            } else {
                for (int col = 0; col < 2; col++) {
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1);
                    if (col > 0) cellLp.leftMargin = WorkbenchUi.dp(c, 7);
                    line.addView(quickTile(d, rows.get(i + col), actions), cellLp);
                }
            }
            grid.addView(line, lineLp);
        }
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, -2);
        gridLp.topMargin = WorkbenchUi.dp(c, topMarginDp);
        parent.addView(grid, gridLp);
    }

    private static LinearLayout quickTile(WorkbenchDialog d, StageMenuPresentation.Row row, Actions actions) {
        Context c = d.getContext();
        LinearLayout tile = new LinearLayout(c);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setMinimumHeight(WorkbenchUi.dp(c, 46));
        tile.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8));
        tile.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 12));
        tile.setFocusable(true);
        tile.setContentDescription(row.contentDescription(row.subtitle));

        tile.addView(WorkbenchUi.icon(c, iconForCommand(row.command), WorkbenchUi.ACCENT),
                new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 17), WorkbenchUi.dp(c, 17)));

        LinearLayout words = WorkbenchUi.column(c);
        TextView label = WorkbenchUi.text(c, row.label, 13, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(label);
        if (row.subtitle != null && !row.subtitle.isEmpty()) {
            TextView sub = WorkbenchUi.text(c, row.subtitle, 10, WorkbenchUi.MUTED);
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = WorkbenchUi.dp(c, 1);
            words.addView(sub, subLp);
        }
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, -2, 1);
        wordsLp.leftMargin = WorkbenchUi.dp(c, 8);
        tile.addView(words, wordsLp);

        Runnable handler = handlerFor(row.command, actions);
        tile.setOnClickListener(v -> d.runAfterDismiss(handler));
        return tile;
    }

    private static LinearLayout sectionHeader(Context c, String title, TextView trailing) {
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = WorkbenchUi.text(c, title, 11, WorkbenchUi.MUTED);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) header.addView(trailing);
        return header;
    }

    private static <T> SegmentButton<T> buildIconSegment(Context c, T value, WorkbenchIcon.Kind iconKind, String text) {
        LinearLayout box = WorkbenchUi.column(c);
        box.setGravity(Gravity.CENTER);
        box.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 7));
        box.setFocusable(true);
        ImageView icon = WorkbenchUi.icon(c, iconKind, WorkbenchUi.MUTED);
        box.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 18), WorkbenchUi.dp(c, 18)));
        TextView label = WorkbenchUi.text(c, text, 11, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = WorkbenchUi.dp(c, 3);
        box.addView(label, lp);
        return new SegmentButton<>(value, box, icon, label, iconKind);
    }

    private static <T> SegmentButton<T> buildTextSegment(Context c, T value, String text) {
        LinearLayout box = WorkbenchUi.column(c);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(WorkbenchUi.dp(c, 34));
        box.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6));
        box.setFocusable(true);
        TextView label = WorkbenchUi.text(c, text, 11, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        box.addView(label, new LinearLayout.LayoutParams(-1, -2));
        return new SegmentButton<>(value, box, null, label, null);
    }

    private static WorkbenchIcon.Kind iconForRailPosition(StageMenuPresentation.RailPosition pos) {
        switch (pos) {
            case TOP: return WorkbenchIcon.Kind.RAIL_TOP;
            case BOTTOM: return WorkbenchIcon.Kind.RAIL_BOTTOM;
            case LEFT: return WorkbenchIcon.Kind.RAIL_LEFT;
            case RIGHT: return WorkbenchIcon.Kind.RAIL_RIGHT;
            case HIDDEN:
            default: return WorkbenchIcon.Kind.RAIL_HIDE;
        }
    }

    private static WorkbenchIcon.Kind iconForCommand(StageMenuPresentation.Command cmd) {
        switch (cmd) {
            case LAYOUT: return WorkbenchIcon.Kind.APPS;
            case SPLIT_CARD: return WorkbenchIcon.Kind.SPLIT;
            case NEW_WINDOW: return WorkbenchIcon.Kind.PLUS;
            case PARALLEL_PAIR_AXIS: return WorkbenchIcon.Kind.LAYOUT_GRID;
            case FOCUS_WORKBENCH: return WorkbenchIcon.Kind.FULLSCREEN;
            case REPLACE_TILE: return WorkbenchIcon.Kind.SWITCH_MODE;
            case OPEN_ON_PHYSICAL: return WorkbenchIcon.Kind.PHYSICAL_SCREEN;
            case WORKSPACE_FULLSCREEN: return WorkbenchIcon.Kind.FULLSCREEN;
            case RAIL_ACTIVITY: return WorkbenchIcon.Kind.LIVE;
            case PIN_PARALLEL_MENUS: return WorkbenchIcon.Kind.MORE;
            case DOCK_VISIBLE: return WorkbenchIcon.Kind.DOCK_APPS;
            case APP_COMBINATIONS: return WorkbenchIcon.Kind.COLLECTION;
            case APPEARANCE: return WorkbenchIcon.Kind.APPEARANCE;
            case MORE_SETTINGS: return WorkbenchIcon.Kind.MORE;
            case DOCK_SETTINGS: return WorkbenchIcon.Kind.DOCK;
            case KEEP_SCREEN_ON: return WorkbenchIcon.Kind.SCREEN_ON;
            case POWER_OVERLAY: return WorkbenchIcon.Kind.LIVE;
            case CANVAS_BUDGET: return WorkbenchIcon.Kind.APPEARANCE;
            case SHORTCUTS: return WorkbenchIcon.Kind.KEYBOARD;
            case CUSTOMIZE_MENU: return WorkbenchIcon.Kind.RENAME;
            default: return WorkbenchIcon.Kind.APPS;
        }
    }

    private static Runnable handlerFor(StageMenuPresentation.Command cmd, Actions actions) {
        switch (cmd) {
            case LAYOUT: return actions::freeform;
            case SPLIT_CARD: return actions::split;
            case NEW_WINDOW: return actions::newWindow;
            case PARALLEL_PAIR_AXIS: return actions::pairAxis;
            case FOCUS_WORKBENCH: return actions::focusWorkbench;
            case REPLACE_TILE: return actions::replaceTile;
            case OPEN_ON_PHYSICAL: return actions::openOnPhysicalDisplay;
            case WORKSPACE_FULLSCREEN: return actions::fullscreen;
            case RAIL_ACTIVITY: return actions::railActivity;
            case PIN_PARALLEL_MENUS: return () -> actions.setParallelMenusPinned(!actions.parallelMenusPinned());
            case DOCK_VISIBLE: return actions::toggleDockVisible;
            case APP_COMBINATIONS: return actions::combinations;
            case APPEARANCE: return actions::appearance;
            case MORE_SETTINGS: return actions::moreSettings;
            case DOCK_SETTINGS: return actions::dock;
            case KEEP_SCREEN_ON: return actions::keepScreenOn;
            case POWER_OVERLAY: return actions::powerOverlay;
            case CANVAS_BUDGET: return actions::canvasBudget;
            case SHORTCUTS: return actions::shortcuts;
            case CUSTOMIZE_MENU: return actions::customizeMenu;
            default: return () -> {};
        }
    }

    private static void hairline(WorkbenchDialog d, int topMarginDp) {
        Context c = d.getContext();
        View line = new View(c);
        line.setBackgroundColor(0x16ffffff);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, WorkbenchUi.dp(c, 1)));
        lp.topMargin = WorkbenchUi.dp(c, topMarginDp);
        d.body.addView(line, lp);
    }

    private static void styleFooterButton(Button button, int fill, int stroke, int textColor) {
        Context c = button.getContext();
        button.setTextColor(textColor);
        button.setMinHeight(WorkbenchUi.dp(c, 42));
        button.setMinimumHeight(WorkbenchUi.dp(c, 42));
        button.setBackground(WorkbenchUi.touchBorder(c, fill, stroke, 21));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) button.getLayoutParams();
        lp.height = WorkbenchUi.dp(c, 42);
        button.setLayoutParams(lp);
    }
}
