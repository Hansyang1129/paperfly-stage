package cn.paperfly.workbench;

import android.app.Activity;
import android.view.View;
import java.util.List;

/** Level-2 panel for secondary workspace settings kept out of the primary Control Center menu. */
final class StageMorePanel {
    interface Actions {
        void openOnPhysicalDisplay();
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
                case OPEN_ON_PHYSICAL:
                    dialog.row(WorkbenchIcon.Kind.PHYSICAL_SCREEN, row.label, row.subtitle, false, false, actions::openOnPhysicalDisplay);
                    break;
                case NEW_WINDOW:
                    dialog.row(WorkbenchIcon.Kind.PLUS, row.label, row.subtitle, false, false, actions::newWindow);
                    break;
                case DOCK_SETTINGS:
                    dialog.row(WorkbenchIcon.Kind.DOCK, row.label, row.subtitle, true, false, actions::dock);
                    break;
                case KEEP_SCREEN_ON:
                    dialog.switchRow(WorkbenchIcon.Kind.SCREEN_ON, row.label, row.subtitle, row.checked, actions::keepScreenOn);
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
}
