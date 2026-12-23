package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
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
        default void setFullscreen(boolean fullscreen) { fullscreen(); }
        default void applyRailPosition(StageMenuPresentation.RailPosition position) {}
        default void applyCardMode(int cardMode) {}
        default void applyAspectRatio(float aspectRatio) {}
        default WorkspaceStyle currentStyle() { return WorkspaceStyle.DEFAULT; }
        default boolean isPhonePortrait() { return false; }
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

    private static final class DirectStyleBinding {
        final TextView posSummary;
        final List<SegmentButton<StageMenuPresentation.RailPosition>> posButtons = new ArrayList<>();
        final View cardRow;
        final List<SegmentButton<StageMenuPresentation.CardStyleOption>> cardButtons = new ArrayList<>();
        final TextView aspectSummary;
        final List<SegmentButton<StageMenuPresentation.AspectOption>> aspectButtons = new ArrayList<>();
        final boolean hasApp;

        DirectStyleBinding(TextView posSummary, View cardRow, TextView aspectSummary, boolean hasApp) {
            this.posSummary = posSummary;
            this.cardRow = cardRow;
            this.aspectSummary = aspectSummary;
            this.hasApp = hasApp;
        }

        void sync(Context c, WorkspaceStyle style, boolean phonePortrait, boolean fullscreen) {
            StageMenuPresentation.RailPosition pos = StageMenuPresentation.RailPosition.resolve(style, phonePortrait);
            StageMenuPresentation.CardStyleOption card = StageMenuPresentation.CardStyleOption.resolve(style.cardMode);
            StageMenuPresentation.AspectOption aspect = StageMenuPresentation.AspectOption.resolve(style.aspectRatio, fullscreen);
            boolean hidden = pos == StageMenuPresentation.RailPosition.HIDDEN;

            posSummary.setText(pos.summaryLabel);
            for (SegmentButton<StageMenuPresentation.RailPosition> btn : posButtons) {
                btn.apply(c, btn.value == pos, true);
            }
            cardRow.setAlpha(hidden ? .42f : 1f);
            for (SegmentButton<StageMenuPresentation.CardStyleOption> btn : cardButtons) {
                btn.apply(c, btn.value == card, !hidden);
            }
            aspectSummary.setText(aspect.summary);
            for (SegmentButton<StageMenuPresentation.AspectOption> btn : aspectButtons) {
                boolean optEnabled = !btn.value.fullscreen || hasApp || fullscreen;
                btn.apply(c, btn.value == aspect, optEnabled);
            }
        }
    }

    private static final class SegmentButton<T> {
        final T value;
        final LinearLayout container;
        final ImageView icon;
        final TextView label;
        final WorkbenchIcon.Kind iconKind;

        SegmentButton(T value, LinearLayout container, ImageView icon, TextView label, WorkbenchIcon.Kind iconKind) {
            this.value = value;
            this.container = container;
            this.icon = icon;
            this.label = label;
            this.iconKind = iconKind;
        }

        void apply(Context c, boolean selected, boolean enabled) {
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

        void bind(Context c, WorkbenchIcon.Kind iconKind, StageMenuPresentation.Row row) {
            card.setBackground(WorkbenchUi.touchBorder(c, row.backgroundColor(), row.borderColor(), 15));
            card.setEnabled(row.enabled);
            card.setAlpha(row.enabled ? 1f : .38f);
            card.setContentDescription(row.contentDescription(row.subtitle));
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
                parallelMode, showPairAxis, screenOnMode, powerOverlay, actions.parallelMenusPinned(), style, supportsTopRail, unlimitedBudget);
        String surfaceTitle = parallelMode ? "多任务" : "工作台";
        WorkbenchDialog d = new WorkbenchDialog(activity, surfaceTitle, null, 480).anchoredTo(anchor).menuSurface();

        headerRow(d, hasApp ? app : surfaceTitle, hasApp, memory, powerSummary, powerColor, actions::back, actions::memory);
        modeStrip(d, presentation.modeRow(), parallelMode, actions::multitask);
        heroCards(d, presentation.heroRows(), actions);

        if (presentation.showsStageDirectControls()) {
            stageDirectControls(d, style == null ? WorkspaceStyle.DEFAULT : style, supportsTopRail, hasApp, fullscreen, actions);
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
        if (dialog == null || dialog.body == null) return;
        Object binding = dialog.body.getTag(R.id.stage_direct_style);
        if (binding instanceof DirectStyleBinding) {
            ((DirectStyleBinding) binding).sync(dialog.getContext(), style == null ? WorkspaceStyle.DEFAULT : style, phonePortrait, fullscreen);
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

    private static void heroCards(WorkbenchDialog d, List<StageMenuPresentation.Row> rows, Actions actions) {
        if (rows.isEmpty()) return;
        Context c = d.getContext();
        LinearLayout container = new LinearLayout(c);
        container.setBaselineAligned(false);
        LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(-1, -2);
        containerParams.topMargin = WorkbenchUi.dp(c, 9);

        for (StageMenuPresentation.Row row : rows) {
            WorkbenchIcon.Kind iconKind;
            if (row.command == StageMenuPresentation.Command.RAIL_ACTIVITY) {
                iconKind = WorkbenchIcon.Kind.LIVE;
            } else if (row.command == StageMenuPresentation.Command.PIN_PARALLEL_MENUS) {
                iconKind = WorkbenchIcon.Kind.MORE;
            } else if (row.command == StageMenuPresentation.Command.OPEN_ON_PHYSICAL) {
                iconKind = WorkbenchIcon.Kind.PHYSICAL_SCREEN;
            } else {
                iconKind = WorkbenchIcon.Kind.FULLSCREEN;
            }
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
            views.bind(c, iconKind, row);

            if (row.command == StageMenuPresentation.Command.RAIL_ACTIVITY) {
                if (row.enabled) {
                    card.setOnClickListener(v -> {
                        actions.railActivity();
                        boolean nowActive = actions.isRailActive();
                        StageMenuPresentation.Row updated = new StageMenuPresentation.Row(
                                StageMenuPresentation.Command.RAIL_ACTIVITY, "侧栏活跃",
                                nowActive ? "实时" : "省电",
                                nowActive ? "实时运行中 · 耗电略增" : "已省电暂停 · 点此实时动",
                                true, nowActive, true, !nowActive);
                        views.bind(c, WorkbenchIcon.Kind.LIVE, updated);
                    });
                }
            } else if (row.command == StageMenuPresentation.Command.PIN_PARALLEL_MENUS) {
                card.setOnClickListener(v -> {
                    actions.setParallelMenusPinned(!actions.parallelMenusPinned());
                    views.bind(c, iconKind, StageMenuPresentation.parallelMenusRow(actions.parallelMenusPinned()));
                });
            } else if (row.command == StageMenuPresentation.Command.OPEN_ON_PHYSICAL) {
                if (row.enabled) {
                    card.setOnClickListener(v -> d.runAfterDismiss(actions::openOnPhysicalDisplay));
                }
            } else if (row.enabled) {
                card.setOnClickListener(v -> d.runAfterDismiss(actions::fullscreen));
            }

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0, -2, 1);
            if (container.getChildCount() > 0) cardParams.leftMargin = WorkbenchUi.dp(c, 8);
            container.addView(card, cardParams);
        }
        d.body.addView(container, containerParams);
    }

    private static void stageDirectControls(WorkbenchDialog d, WorkspaceStyle initialStyle,
                                            boolean supportsTopRail, boolean hasApp, boolean fullscreen, Actions actions) {
        Context c = d.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
        box.setBackground(WorkbenchUi.groupCard(c, 15));

        TextView posSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        posSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.addView(sectionHeader(c, "应用栏位置", posSummary));

        LinearLayout posGroup = new LinearLayout(c);
        posGroup.setBaselineAligned(false);
        LinearLayout.LayoutParams posGroupLp = new LinearLayout.LayoutParams(-1, -2);
        posGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        box.addView(posGroup, posGroupLp);

        LinearLayout cardRow = WorkbenchUi.column(c);
        LinearLayout.LayoutParams cardRowLp = new LinearLayout.LayoutParams(-1, -2);
        cardRowLp.topMargin = WorkbenchUi.dp(c, 10);
        cardRow.addView(sectionHeader(c, "卡片大小", null));
        LinearLayout cardGroup = new LinearLayout(c);
        cardGroup.setBaselineAligned(false);
        LinearLayout.LayoutParams cardGroupLp = new LinearLayout.LayoutParams(-1, -2);
        cardGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        cardRow.addView(cardGroup, cardGroupLp);
        box.addView(cardRow, cardRowLp);

        TextView aspectSummary = WorkbenchUi.text(c, "", 11, WorkbenchUi.INK);
        aspectSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout aspectHeader = sectionHeader(c, "主窗比例", aspectSummary);
        LinearLayout.LayoutParams aspectHeadLp = new LinearLayout.LayoutParams(-1, -2);
        aspectHeadLp.topMargin = WorkbenchUi.dp(c, 10);
        box.addView(aspectHeader, aspectHeadLp);

        LinearLayout aspectGrid = WorkbenchUi.column(c);
        LinearLayout.LayoutParams aspectGridLp = new LinearLayout.LayoutParams(-1, -2);
        aspectGridLp.topMargin = WorkbenchUi.dp(c, 6);
        box.addView(aspectGrid, aspectGridLp);

        DirectStyleBinding binding = new DirectStyleBinding(posSummary, cardRow, aspectSummary, hasApp);
        d.body.setTag(R.id.stage_direct_style, binding);

        for (StageMenuPresentation.RailPosition pos : StageMenuPresentation.RailPosition.options()) {
            WorkbenchIcon.Kind iconKind = iconForRailPosition(pos);
            SegmentButton<StageMenuPresentation.RailPosition> btn = buildIconSegment(c, pos, iconKind, pos.shortLabel);
            btn.container.setContentDescription("应用栏位置：" + pos.summaryLabel);
            btn.container.setOnClickListener(v -> {
                actions.applyRailPosition(pos);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (posGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            posGroup.addView(btn.container, lp);
            binding.posButtons.add(btn);
        }

        for (StageMenuPresentation.CardStyleOption opt : StageMenuPresentation.CardStyleOption.values()) {
            SegmentButton<StageMenuPresentation.CardStyleOption> btn = buildTextSegment(c, opt, opt.label);
            btn.container.setContentDescription("卡片大小：" + opt.label);
            btn.container.setOnClickListener(v -> {
                actions.applyCardMode(opt.mode);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (cardGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            cardGroup.addView(btn.container, lp);
            binding.cardButtons.add(btn);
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
                            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isFullscreen());
                        }
                        return;
                    }
                    actions.applyAspectRatio(opt.ratio);
                    binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isFullscreen());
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

        binding.sync(c, initialStyle, supportsTopRail, fullscreen);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(-1, -2);
        boxLp.topMargin = WorkbenchUi.dp(c, 9);
        d.body.addView(box, boxLp);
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
            case APP_COMBINATIONS: return WorkbenchIcon.Kind.COLLECTION;
            case APPEARANCE: return WorkbenchIcon.Kind.APPEARANCE;
            case MORE_SETTINGS: return WorkbenchIcon.Kind.MORE;
            case DOCK_SETTINGS: return WorkbenchIcon.Kind.DOCK;
            case KEEP_SCREEN_ON: return WorkbenchIcon.Kind.SCREEN_ON;
            case POWER_OVERLAY: return WorkbenchIcon.Kind.LIVE;
            case CANVAS_BUDGET: return WorkbenchIcon.Kind.APPEARANCE;
            case SHORTCUTS: return WorkbenchIcon.Kind.KEYBOARD;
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
            case APP_COMBINATIONS: return actions::combinations;
            case APPEARANCE: return actions::appearance;
            case MORE_SETTINGS: return actions::moreSettings;
            case DOCK_SETTINGS: return actions::dock;
            case KEEP_SCREEN_ON: return actions::keepScreenOn;
            case POWER_OVERLAY: return actions::powerOverlay;
            case CANVAS_BUDGET: return actions::canvasBudget;
            case SHORTCUTS: return actions::shortcuts;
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
