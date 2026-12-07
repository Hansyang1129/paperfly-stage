package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/** Structured touch-gesture and hardware-keyboard shortcuts reference panel with keycap badges. */
final class ShortcutsPanel {
    private ShortcutsPanel() {}

    static void show(Activity activity, boolean gesturesEnabled, Runnable toggleGestures, Consumer<android.app.Dialog> show) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "手势与快捷键", "触控手势与外接键盘效率操作", 480);
        Context c = dialog.getContext();
        LinearLayout box = dialog.body;

        dialog.switchRow(WorkbenchIcon.Kind.SHORTCUT, "多指手势",
                "四指或五指横滑切窗、捏合回桌面；三指横滑切换侧栏位置", gesturesEnabled, toggleGestures);

        WorkbenchUi.section(box, "触控手势");
        LinearLayout gestures = groupBox(c);
        gestureRow(c, gestures, "四指 / 五指横滑", "切换相邻应用窗口", true);
        gestureRow(c, gestures, "四指 / 五指捏合", "返回系统桌面", true);
        gestureRow(c, gestures, "三指在侧栏上左右横滑", "侧栏在左 / 右之间切换", true);
        gestureRow(c, gestures, "Dock 上滑 / 长按拖出", "拖拽分屏或替换指定格位", true);
        gestureRow(c, gestures, "双击分屏分隔条", "恢复 50% 等分比例", false);
        box.addView(gestures);

        WorkbenchUi.section(box, "外接键盘快捷键");
        LinearLayout keys = groupBox(c);
        shortcutRow(c, keys, "切换到下一个窗口", new String[]{"Alt", "Tab"}, true);
        shortcutRow(c, keys, "切换到上一个窗口", new String[]{"Alt", "Shift", "Tab"}, true);
        shortcutRow(c, keys, "显示 / 隐藏 Dock 栏", new String[]{"Ctrl", "Alt", "D"}, true);
        shortcutRow(c, keys, "显示 / 隐藏侧栏", new String[]{"Ctrl", "Alt", "R"}, true);
        shortcutRow(c, keys, "添加应用到工作台", new String[]{"Ctrl", "Alt", "N"}, false);
        box.addView(keys);

        dialog.action("完成", false, dialog::dismiss);
        show.accept(dialog);
    }

    private static LinearLayout groupBox(Context c) {
        LinearLayout group = WorkbenchUi.column(c);
        group.setBackground(WorkbenchUi.groupCard(c, 16));
        group.setPadding(WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 4));
        return group;
    }

    private static void gestureRow(Context c, LinearLayout parent, String gesture, String effect, boolean divider) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(WorkbenchUi.dp(c, 44));
        row.setPadding(0, WorkbenchUi.dp(c, 6), 0, WorkbenchUi.dp(c, 6));
        TextView title = WorkbenchUi.text(c, gesture, 13, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView desc = WorkbenchUi.text(c, effect, 12, WorkbenchUi.MUTED);
        desc.setGravity(Gravity.END);
        row.addView(desc, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(row);
        if (divider) addHairline(c, parent);
    }

    private static void shortcutRow(Context c, LinearLayout parent, String action, String[] caps, boolean divider) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(WorkbenchUi.dp(c, 44));
        row.setPadding(0, WorkbenchUi.dp(c, 6), 0, WorkbenchUi.dp(c, 6));
        TextView title = WorkbenchUi.text(c, action, 13, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout capRow = new LinearLayout(c);
        capRow.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < caps.length; i++) {
            if (i > 0) {
                TextView plus = WorkbenchUi.text(c, "+", 11, WorkbenchUi.MUTED);
                plus.setPadding(WorkbenchUi.dp(c, 4), 0, WorkbenchUi.dp(c, 4), 0);
                capRow.addView(plus);
            }
            TextView cap = WorkbenchUi.text(c, caps[i], 11, WorkbenchUi.ACCENT);
            cap.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            cap.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 3));
            android.graphics.drawable.GradientDrawable capBg = WorkbenchUi.shape(c, WorkbenchUi.TILE, 7);
            capBg.setStroke(Math.max(1, WorkbenchUi.dp(c, 1)), WorkbenchUi.RIM);
            cap.setBackground(capBg);
            capRow.addView(cap);
        }
        row.addView(capRow);
        parent.addView(row);
        if (divider) addHairline(c, parent);
    }

    private static void addHairline(Context c, LinearLayout parent) {
        android.view.View line = new android.view.View(c);
        line.setBackgroundColor(WorkbenchUi.LINE);
        parent.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, WorkbenchUi.dp(c, .6f))));
    }
}
