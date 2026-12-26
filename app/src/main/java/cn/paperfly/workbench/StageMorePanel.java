package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;

import android.app.Activity;
import android.view.View;
import java.util.List;

/** Level-2 panel for secondary workspace settings kept out of the primary Control Center menu. */
final class StageMorePanel {
    interface Actions {
        default void customizeMenu() {}
        void openOnPhysicalDisplay();
        default void railActivity() {}
        default void fullscreen() {}
        default void pinParallelMenus() {}
        default void split() {}
        default void freeform() {}
        default void combinations() {}
        default void appearance() {}
        void newWindow();
        void dock();
        void keepScreenOn();
        void powerOverlay();
        void canvasBudget();
        void shortcuts();
    }

    private StageMorePanel() {}

    static WorkbenchDialog create(Activity activity, View anchor, List<StageMenuPresentation.Row> rows, Actions actions) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "更多设置",
                "常用低频开关与操作指南", 420).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        for (StageMenuPresentation.Row row : rows) {
            switch (row.command) {
                case CUSTOMIZE_MENU:
                    dialog.row(WorkbenchIcon.Kind.RENAME, row.label, row.subtitle, true, false, actions::customizeMenu);
                    break;
                case OPEN_ON_PHYSICAL:
                    dialog.row(WorkbenchIcon.Kind.PHYSICAL_SCREEN, row.label, row.subtitle, false, false, actions::openOnPhysicalDisplay);
                    break;
                case RAIL_ACTIVITY:
                    android.widget.Switch railSwitch = dialog.switchRow(WorkbenchIcon.Kind.LIVE, row.label, row.subtitle, row.checked,
                            row.enabled ? actions::railActivity : null);
                    railSwitch.setEnabled(row.enabled);
                    break;
                case WORKSPACE_FULLSCREEN:
                    dialog.switchRow(WorkbenchIcon.Kind.FULLSCREEN, row.label, row.subtitle, row.checked, actions::fullscreen);
                    break;
                case PIN_PARALLEL_MENUS:
                    dialog.switchRow(WorkbenchIcon.Kind.MORE, row.label, row.subtitle, row.checked, actions::pinParallelMenus);
                    break;
                case SPLIT_CARD:
                    dialog.row(WorkbenchIcon.Kind.SPLIT, row.label, row.subtitle, true, false, actions::split);
                    break;
                case LAYOUT:
                    dialog.row(WorkbenchIcon.Kind.APPS, row.label, row.subtitle, true, false, actions::freeform);
                    break;
                case APP_COMBINATIONS:
                    dialog.row(WorkbenchIcon.Kind.COLLECTION, row.label, row.subtitle, true, false, actions::combinations);
                    break;
                case APPEARANCE:
                    dialog.row(WorkbenchIcon.Kind.APPEARANCE, row.label, row.subtitle, true, false, actions::appearance);
                    break;
                case NEW_WINDOW:
                    dialog.row(WorkbenchIcon.Kind.PLUS, row.label, row.subtitle, false, false, actions::newWindow);
                    break;
                case DOCK_SETTINGS:
                    dialog.row(WorkbenchIcon.Kind.DOCK, row.label, row.subtitle, true, false, actions::dock);
                    break;
                case KEEP_SCREEN_ON:
                    dialog.row(WorkbenchIcon.Kind.SCREEN_ON, row.label, row.subtitle, true, false, actions::keepScreenOn);
                    break;
                case POWER_OVERLAY:
                    dialog.switchRow(WorkbenchIcon.Kind.LIVE, row.label, row.subtitle, row.checked, actions::powerOverlay);
                    break;
                case CANVAS_BUDGET:
                    dialog.switchRow(WorkbenchIcon.Kind.APPEARANCE, row.label, row.subtitle, row.checked, actions::canvasBudget);
                    break;
                case SHORTCUTS:
                    dialog.row(WorkbenchIcon.Kind.KEYBOARD, row.label, row.subtitle, true, false, actions::shortcuts);
                    break;
                default:
                    break;
            }
        }
        return dialog;
    }

    static WorkbenchDialog screenOnPicker(Activity activity, ScreenOnMode current,
                                          java.util.function.Consumer<ScreenOnMode> select) {
        int sdk = android.os.Build.VERSION.SDK_INT;
        boolean automatic = sdk >= 33;
        String hint = automatic
                ? "应用取消常亮请求后，按系统设置自动息屏。"
                : "跟随应用的常亮请求需要 Android 13 及以上。";
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "息屏策略", hint, 420).panelSurface();
        for (ScreenOnMode mode : ScreenOnMode.values()) {
            if (!automatic && mode == ScreenOnMode.VISIBLE) continue;
            String detail;
            switch (mode) {
                case PRIMARY:
                    detail = automatic ? "只跟随当前操作的应用，切换窗口时同步切换" : "播放视频时也可能自动息屏";
                    break;
                case VISIBLE: detail = "包括分屏和活跃的侧栏预览，适合边看视频边记笔记"; break;
                case ALWAYS: detail = "工作台在前台时保持亮屏，停播后也不会自动息屏"; break;
                default: throw new AssertionError(mode);
            }
            boolean chosen = current == mode || (!automatic && current == ScreenOnMode.VISIBLE && mode == ScreenOnMode.PRIMARY);
            dialog.row(chosen ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.SCREEN_ON,
                    StageMenuPresentation.screenOnLabel(mode, sdk), (chosen ? "已选 · " : "") + detail,
                    false, false, () -> select.accept(mode));
        }
        return dialog;
    }
}
