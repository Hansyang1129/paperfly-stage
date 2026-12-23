package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Pure presentation model for the Stage Control Center menu and its Level-2 "More" panel. */
final class StageMenuPresentation {
    enum Command {
        WORKSPACE_MODE,
        LAYOUT,
        SPLIT_CARD,
        NEW_WINDOW,
        PARALLEL_PAIR_AXIS,
        FOCUS_WORKBENCH,
        REPLACE_TILE,
        OPEN_ON_PHYSICAL,
        BACK_APP,
        WORKSPACE_FULLSCREEN,
        PIN_PARALLEL_MENUS,
        RAIL_ACTIVITY,
        APPEARANCE,
        KEEP_SCREEN_ON,
        POWER_OVERLAY,
        CANVAS_BUDGET,
        DOCK_SETTINGS,
        APP_COMBINATIONS,
        SHORTCUTS,
        MORE_SETTINGS
    }

    enum RailPosition {
        TOP("顶部", "顶部栏"),
        BOTTOM("底部", "底部栏"),
        LEFT("左侧", "左侧栏"),
        RIGHT("右侧", "右侧栏"),
        HIDDEN("隐藏", "已隐藏");

        final String shortLabel;
        final String summaryLabel;

        RailPosition(String shortLabel, String summaryLabel) {
            this.shortLabel = shortLabel;
            this.summaryLabel = summaryLabel;
        }

        static List<RailPosition> options() {
            return Collections.unmodifiableList(Arrays.asList(TOP, BOTTOM, LEFT, RIGHT, HIDDEN));
        }

        static RailPosition resolve(WorkspaceStyle style, boolean phonePortrait) {
            WorkspaceStyle s = style == null ? WorkspaceStyle.DEFAULT : style;
            if (s.railHidden) return HIDDEN;
            WorkspaceStyle.RailEdge edge = s.edgeFor(phonePortrait);
            if (edge == WorkspaceStyle.RailEdge.TOP) return TOP;
            if (edge == WorkspaceStyle.RailEdge.BOTTOM) return BOTTOM;
            return s.railRight ? RIGHT : LEFT;
        }

        static WorkspaceStyle apply(WorkspaceStyle style, RailPosition target, boolean phonePortrait) {
            WorkspaceStyle s = style == null ? WorkspaceStyle.DEFAULT : style;
            if (target == null) return s;
            if (target == HIDDEN) return s.withRailHidden(true);
            WorkspaceStyle.RailEdge edge = switch (target) {
                case TOP -> WorkspaceStyle.RailEdge.TOP;
                case BOTTOM -> WorkspaceStyle.RailEdge.BOTTOM;
                default -> WorkspaceStyle.RailEdge.SIDE;
            };
            boolean right = edge == WorkspaceStyle.RailEdge.SIDE ? target == RIGHT : s.railRight;
            return s.withRailPosition(false, phonePortrait ? edge : s.phonePortraitEdge,
                    right, phonePortrait ? s.railEdge : edge);
        }
    }

    enum CardStyleOption {
        DEFAULT(WorkspaceStyle.CARDS_DEFAULT, "默认"),
        COMPACT(WorkspaceStyle.CARDS_COMPACT, "紧凑"),
        ICONS(WorkspaceStyle.CARDS_ICONS, "仅图标");

        final int mode;
        final String label;

        CardStyleOption(int mode, String label) {
            this.mode = mode;
            this.label = label;
        }

        static CardStyleOption resolve(int cardMode) {
            for (CardStyleOption opt : values()) {
                if (opt.mode == cardMode) return opt;
            }
            return DEFAULT;
        }
    }

    enum AspectOption {
        AUTO(0f, "自动", "自动铺满", false),
        FULLSCREEN(-1f, "全屏", "全屏铺满 · 隐藏 Dock", true),
        RATIO_16_9(16f / 9f, "16:9", "16:9 居中", false),
        RATIO_16_10(1.6f, "16:10", "16:10 居中", false),
        RATIO_4_3(4f / 3f, "4:3", "4:3 居中", false),
        RATIO_1_1(1f, "1:1", "1:1 居中", false);

        final float ratio;
        final String label;
        final String summary;
        final boolean fullscreen;

        AspectOption(float ratio, String label, String summary, boolean fullscreen) {
            this.ratio = ratio;
            this.label = label;
            this.summary = summary;
            this.fullscreen = fullscreen;
        }

        static AspectOption resolve(float aspectRatio) {
            return resolve(aspectRatio, false);
        }

        static AspectOption resolve(float aspectRatio, boolean fullscreen) {
            if (fullscreen) return FULLSCREEN;
            for (AspectOption opt : values()) {
                if (!opt.fullscreen && Math.abs(opt.ratio - aspectRatio) < .01f) return opt;
            }
            return AUTO;
        }
    }

    static final class Row {
        private static final int ON_ACCENT = WorkbenchUi.ON_ACCENT;
        static final int WARN_BORDER = 0x70f5b85c;

        final Command command;
        final String label;
        final String badge;
        final String subtitle;
        final boolean toggle;
        final boolean checked;
        final boolean enabled;
        final boolean warmHint;

        Row(Command command, String label, boolean toggle, boolean checked) {
            this(command, label, null, null, toggle, checked, true, false);
        }

        Row(Command command, String label, boolean toggle, boolean checked, boolean enabled) {
            this(command, label, null, null, toggle, checked, enabled, false);
        }

        Row(Command command, String label, String badge, String subtitle,
            boolean toggle, boolean checked, boolean enabled, boolean warmHint) {
            this.command = command;
            this.label = label;
            this.badge = badge;
            this.subtitle = subtitle;
            this.toggle = toggle;
            this.checked = checked;
            this.enabled = enabled;
            this.warmHint = warmHint;
        }

        boolean accentBackground() { return toggle && checked && enabled; }
        int backgroundColor() { return accentBackground() ? WorkbenchUi.ACCENT : WorkbenchUi.TILE; }
        int borderColor() {
            if (accentBackground()) return 0x66ffffff;
            if (warmHint && enabled) return WARN_BORDER;
            return WorkbenchUi.LINE;
        }
        int iconColor() { return accentBackground() ? ON_ACCENT : WorkbenchUi.ACCENT; }
        int labelColor() { return accentBackground() ? ON_ACCENT : WorkbenchUi.INK; }
        int subtitleColor() { return accentBackground() ? 0xc0121418 : WorkbenchUi.MUTED; }
        int badgeFillColor() { return accentBackground() ? 0x1c121418 : 0x1cffffff; }
        int badgeTextColor() { return accentBackground() ? ON_ACCENT : (warmHint ? 0xfff6c76d : WorkbenchUi.MUTED); }

        String contentDescription(String description) {
            String detail = description != null && !description.isEmpty() ? description : (subtitle != null ? subtitle : "");
            return label + "，" + (toggle ? (checked ? "已开启" : "已关闭") + "，" : "") + detail;
        }
    }

    private final boolean parallelMode;
    private final boolean hasApp;
    private final boolean fullscreen;
    private final boolean supportsTopRail;
    private final RailPosition railPosition;
    private final List<RailPosition> availableRailPositions;
    private final CardStyleOption cardStyle;
    private final AspectOption aspectOption;
    private final Row modeRow;
    private final List<Row> heroRows;
    private final List<Row> modeActionRows;
    private final List<Row> quickActionRows;
    private final List<Row> moreRows;

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive) {
        this(hasApp, multiMember, fullscreen, railActive, PlatformCapabilities.ANDROID_11, true, false, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, boolean parallelMode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail) {
        this(hasApp, multiMember, fullscreen, railActive, sdkInt, cardCommands, parallelMode,
                showPairAxis, screenOnMode, powerOverlay, parallelMenusPinned, style, supportsTopRail, false);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, boolean parallelMode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail, boolean unlimitedBudget) {
        boolean canReturnToPhysical = PlatformCapabilities.supportsWindowTransactions(sdkInt);
        this.parallelMode = parallelMode;
        this.hasApp = hasApp;
        this.fullscreen = fullscreen;
        this.supportsTopRail = supportsTopRail;
        WorkspaceStyle resolvedStyle = style == null ? WorkspaceStyle.DEFAULT : style;

        this.railPosition = RailPosition.resolve(resolvedStyle, supportsTopRail);
        this.availableRailPositions = RailPosition.options();
        this.cardStyle = CardStyleOption.resolve(resolvedStyle.cardMode);
        this.aspectOption = AspectOption.resolve(resolvedStyle.aspectRatio, fullscreen);

        this.modeRow = new Row(Command.WORKSPACE_MODE,
                parallelMode ? "多任务平铺" : "台前调度",
                parallelMode ? "切台前" : "切多任务",
                parallelMode ? "同屏并行多窗口" : "主窗口 + 侧边应用栏",
                false, parallelMode, true, false);

        List<Row> heroes = new ArrayList<>();
        if (parallelMode) {
            String fsSubtitle = fullscreen ? "已隐藏顶部状态栏" : "显示顶部状态栏";
            heroes.add(new Row(Command.WORKSPACE_FULLSCREEN,
                    "沉浸全屏",
                    fullscreen ? "已开" : "关", fsSubtitle,
                    true, fullscreen, hasApp || fullscreen, false));
            heroes.add(parallelMenusRow(parallelMenusPinned));
        } else {
            if (canReturnToPhysical) {
                heroes.add(new Row(Command.OPEN_ON_PHYSICAL,
                        "切回原屏",
                        null,
                        hasApp ? "当前应用移至物理主屏" : "打开应用后可切回原屏",
                        false, false, hasApp, false));
            }
            if (PlatformCapabilities.isRailActivityEditable(parallelMode, sdkInt)) {
                heroes.add(new Row(Command.RAIL_ACTIVITY, "侧栏活跃",
                        railActive ? "实时" : "省电",
                        railActive ? "实时运行中 · 耗电略增" : "已省电暂停 · 点此实时动",
                        true, railActive, true, !railActive));
            } else {
                heroes.add(new Row(Command.RAIL_ACTIVITY, "侧栏活跃",
                        "常开", "当前系统保持实时运行",
                        true, railActive, false, false));
            }
        }
        this.heroRows = Collections.unmodifiableList(heroes);

        List<Row> modeActions = new ArrayList<>();
        if (hasApp && parallelMode) {
            if (showPairAxis) modeActions.add(new Row(Command.PARALLEL_PAIR_AXIS, "多窗布局", null, "12 种排布", false, false, true, false));
            modeActions.add(new Row(Command.REPLACE_TILE, "替换此格", null, "换其他应用", false, false, true, false));
            modeActions.add(new Row(Command.FOCUS_WORKBENCH, "放大查看", null, "切台前聚焦", false, false, true, false));
        }
        this.modeActionRows = Collections.unmodifiableList(modeActions);

        List<Row> quick = new ArrayList<>();
        if (hasApp && cardCommands && !parallelMode) {
            if (multiMember) {
                quick.add(new Row(Command.LAYOUT, "分屏与布局", null, "分屏 / 自由", false, false, true, false));
            } else {
                quick.add(new Row(Command.SPLIT_CARD, "分屏卡片", null, "合并应用", false, false, true, false));
            }
        }
        quick.add(new Row(Command.APP_COMBINATIONS, "应用组合", null, "一键切换", false, false, true, false));
        quick.add(new Row(Command.APPEARANCE, parallelMode ? "背景与输入法" : "背景与微调", null,
                parallelMode ? "壁纸 / 输入法" : "壁纸 / 宽度 / 输入法", false, false, true, false));
        quick.add(new Row(Command.MORE_SETTINGS, "更多设置", null,
                hasApp && parallelMode && canReturnToPhysical ? "原屏 / Dock / 息屏" : "Dock / 息屏 / 功耗", false, false, true, false));
        this.quickActionRows = Collections.unmodifiableList(quick);

        List<Row> more = new ArrayList<>();
        if (hasApp && parallelMode && canReturnToPhysical) {
            more.add(new Row(Command.OPEN_ON_PHYSICAL, "切回原屏", null, "将当前应用移回物理主屏继续使用", false, false, true, false));
        }
        if (hasApp && !multiMember && cardCommands && !parallelMode) {
            more.add(new Row(Command.NEW_WINDOW, "多开同应用窗口", null, "独立新建一个同应用窗口", false, false, true, false));
        }
        more.add(new Row(Command.DOCK_SETTINGS, "Dock 栏设置", null, "显示、自动隐藏与固定应用", false, false, true, false));
        more.add(new Row(Command.KEEP_SCREEN_ON, "息屏策略", null, screenOnLabel(screenOnMode, sdkInt), false, false, true, false));
        more.add(new Row(Command.POWER_OVERLAY, "功耗悬浮胶囊", null, "在角落悬浮显示实时功耗与温度", true, powerOverlay, true, false));
        more.add(new Row(Command.CANVAS_BUDGET, "无预算限制", null, "所有窗口按原生像素分配画布，不再受 40MP 预算限制", true, unlimitedBudget, true, false));
        more.add(new Row(Command.SHORTCUTS, "手势与快捷键", null, "查看多指手势与键盘操作方式", false, false, true, false));
        this.moreRows = Collections.unmodifiableList(more);
    }

    static String screenOnLabel(ScreenOnMode mode, int sdkInt) {
        if (sdkInt < 33 && mode != ScreenOnMode.ALWAYS) return "按系统超时息屏";
        switch (mode) {
            case PRIMARY: return "跟随主应用";
            case VISIBLE: return "跟随所有可见应用";
            case ALWAYS: return "始终常亮";
            default: throw new AssertionError(mode);
        }
    }

    boolean parallelMode() { return parallelMode; }
    boolean hasApp() { return hasApp; }
    boolean showsBackButton() { return hasApp; }
    boolean showsStageDirectControls() { return !parallelMode; }
    boolean supportsTopRail() { return supportsTopRail; }
    RailPosition railPosition() { return railPosition; }
    List<RailPosition> availableRailPositions() { return availableRailPositions; }
    CardStyleOption cardStyle() { return cardStyle; }
    boolean cardStyleEnabled() { return showsStageDirectControls() && railPosition != RailPosition.HIDDEN; }
    AspectOption aspectOption() { return aspectOption; }
    boolean aspectRatioEnabled() { return showsStageDirectControls(); }
    boolean aspectOptionEnabled(AspectOption option) {
        if (!showsStageDirectControls() || option == null) return false;
        return !option.fullscreen || hasApp || fullscreen;
    }
    String aspectRatioSummary() { return aspectOption.summary; }
    Row modeRow() { return modeRow; }
    static Row parallelMenusRow(boolean pinned) {
        return new Row(Command.PIN_PARALLEL_MENUS, "三点常驻", pinned ? "已开" : "关",
                pinned ? "窗口顶部始终显示" : "随 Dock 显示", true, pinned, true, false);
    }

    List<Row> heroRows() { return heroRows; }
    List<Row> modeActionRows() { return modeActionRows; }
    List<Row> quickActionRows() { return quickActionRows; }
    List<Row> moreRows() { return moreRows; }

    static String memorySummary(long availableKb, long totalKb, boolean hasReport) {
        if (availableKb >= 0 && totalKb > 0) {
            long shownAvailable = Math.min(availableKb, totalKb);
            if (shownAvailable >= 1024 * 1024 && totalKb >= 1024 * 1024) {
                return String.format(java.util.Locale.ROOT, "%.1f / %.1f GB", shownAvailable / 1048576d, totalKb / 1048576d);
            }
            if (shownAvailable < 1024 * 1024 && totalKb < 1024 * 1024) {
                return Math.round(shownAvailable / 1024d) + " / " + Math.round(totalKb / 1024d) + " MB";
            }
            return compactMemorySize(shownAvailable) + " / " + compactMemorySize(totalKb);
        }
        return hasReport ? "暂不可用" : "正在采样";
    }

    private static String compactMemorySize(long kb) {
        if (kb < 0) return "暂不可用";
        return kb >= 1024 * 1024 ? String.format(java.util.Locale.ROOT, "%.1f GB", kb / 1048576d) : Math.round(kb / 1024d) + " MB";
    }

    static String memorySize(long kb) {
        if (kb < 0) return "暂不可用";
        return kb >= 1024 * 1024 ? String.format(java.util.Locale.ROOT, "%.2f GB", kb / 1048576d) : Math.round(kb / 1024d) + " MB";
    }
}
