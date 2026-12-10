package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** Two-column tablet command centre with four quick-toggle cards and mode-aware actions. */
final class StageMenu {
    interface Actions {
        void multitask();
        void freeform();
        void railActivity();
        void pairAxis();
        void focusWorkbench();
        void replaceTile();
        void toggleRailVisibility();
        void dock();
        void keepScreenOn();
        void powerOverlay();
        void shortcuts();
        void back();
        void fullscreen();
        void combinations();
        void appearance();
        void canvasMode();
        void split();
        void newWindow();
        void memory();
        void remove();
        void exit();
    }
    private static final Object MEMORY_VALUE_TAG=new Object();
    private static final Object POWER_CHIP_TAG=new Object();
    private static final Object POWER_VALUE_TAG=new Object();
    private static final class Action {
        final WorkbenchIcon.Kind icon;final String label,description,status;final Runnable action;
        Action(WorkbenchIcon.Kind icon,String label,String description,Runnable action){this(icon,label,description,null,action);}
        Action(WorkbenchIcon.Kind icon,String label,String description,String status,Runnable action){this.icon=icon;this.label=label;this.description=description;this.status=status;this.action=action;}
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,Actions actions){
        return create(activity,anchor,app,memory,fullscreen,false,actions);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,boolean multiMember,Actions actions){
        return create(activity,anchor,app,memory,fullscreen,multiMember,true,actions);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,boolean multiMember,boolean railActive,Actions actions){
        return create(activity,anchor,app,memory,fullscreen,multiMember,railActive,true,true,actions);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,boolean multiMember,boolean railActive,boolean railActivityEditable,boolean cardCommands,Actions actions){
        return create(activity,anchor,app,memory,fullscreen,multiMember,railActive,railActivityEditable,cardCommands,false,false,actions,null,null);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,boolean multiMember,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,Actions actions,Runnable collapseControls,String revealHint){
        return create(activity,anchor,app,memory,fullscreen,multiMember,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,false,false,actions,collapseControls,revealHint);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,boolean fullscreen,boolean multiMember,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden,Actions actions,Runnable collapseControls,String revealHint){
        return create(activity,anchor,app,memory,null,0xe6eef2f7,fullscreen,multiMember,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,keepScreenOn,railHidden,false,actions,collapseControls,revealHint);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,String powerSummary,int powerColor,boolean fullscreen,boolean multiMember,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden,boolean powerOverlay,Actions actions,Runnable collapseControls,String revealHint){
        return create(activity,anchor,app,memory,powerSummary,powerColor,fullscreen,multiMember,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,keepScreenOn,railHidden,powerOverlay,false,actions,collapseControls,revealHint);
    }
    static WorkbenchDialog create(Activity activity,View anchor,String app,String memory,String powerSummary,int powerColor,boolean fullscreen,boolean multiMember,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden,boolean powerOverlay,boolean nativeCanvas,Actions actions,Runnable collapseControls,String revealHint){
        boolean hasApp=app!=null;
        StageMenuPresentation presentation=new StageMenuPresentation(hasApp,multiMember,fullscreen,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,keepScreenOn,railHidden,powerOverlay,nativeCanvas);
        WorkbenchDialog d=new WorkbenchDialog(activity,parallelMode?"多任务":"工作台",null,480).anchoredTo(anchor).menuSurface();
        headerRow(d,hasApp?app:(parallelMode?"多任务":"工作台"),hasApp,memory,powerSummary,powerColor,actions::memory);
        topCards(d,presentation.topRows(),parallelMode,railHidden,actions);
        LinearLayout columns=new LinearLayout(d.getContext());columns.setBaselineAligned(false);
        LinearLayout.LayoutParams columnsParams=new LinearLayout.LayoutParams(-1,-2);
        columnsParams.topMargin=WorkbenchUi.dp(d.getContext(),12);
        if(hasApp){
            LinearLayout current=group(d,parallelMode?"当前窗口":"当前应用",presentation.currentApplicationRows(),parallelMode,railHidden,actions);
            columns.addView(current,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout workspace=group(d,parallelMode?"多任务":"工作台",presentation.workspaceRows(),parallelMode,railHidden,actions);
        LinearLayout.LayoutParams workspaceParams=new LinearLayout.LayoutParams(0,-2,1);
        if(hasApp)workspaceParams.leftMargin=WorkbenchUi.dp(d.getContext(),10);
        columns.addView(workspace,workspaceParams);
        d.body.addView(columns,columnsParams);
        hairline(d,10);
        if(hasApp){
            Button close=d.action("关闭当前窗口",false,()->d.runAfterDismiss(actions::remove));
            styleFooterButton(close,WorkbenchUi.TILE,WorkbenchUi.LINE,WorkbenchUi.INK);
            close.setContentDescription("关闭当前应用窗口，保留其他窗口");
        }
        Button exit=d.action("退出工作台",false,()->d.runAfterDismiss(actions::exit));
        styleFooterButton(exit,WorkbenchUi.DANGER_SURFACE,0x44ff8c82,WorkbenchUi.DANGER);
        return d;
    }
    static void updateMemorySummary(WorkbenchDialog dialog,String memory){
        TextView value=dialog.body.findViewWithTag(MEMORY_VALUE_TAG);if(value==null)return;
        value.setText(memory);View row=(View)value.getParent();row.setContentDescription("系统可用内存，"+memory+"，点击查看内存与功耗详情");
    }
    static void updatePowerSummary(WorkbenchDialog dialog,String powerSummary,int powerColor){
        View chip=dialog.body.findViewWithTag(POWER_CHIP_TAG);
        TextView value=dialog.body.findViewWithTag(POWER_VALUE_TAG);
        if(chip==null||value==null)return;
        if(powerSummary==null||powerSummary.isEmpty()){
            chip.setVisibility(View.GONE);
            return;
        }
        chip.setVisibility(View.VISIBLE);
        if(!powerSummary.contentEquals(value.getText()))value.setText(powerSummary);
        value.setTextColor(powerColor);
        chip.setContentDescription("实时功耗与温度，"+powerSummary+"，点击查看详情");
    }
    private static void headerRow(WorkbenchDialog d,String title,boolean hasApp,String memory,String powerSummary,int powerColor,Runnable memoryAction){
        Context c=d.getContext();
        LinearLayout bar=new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(WorkbenchUi.dp(c,4),0,WorkbenchUi.dp(c,2),WorkbenchUi.dp(c,10));
        if(hasApp){
            View dot=new View(c);
            dot.setBackground(WorkbenchUi.shape(c,WorkbenchUi.SUCCESS,4));
            LinearLayout.LayoutParams dotParams=new LinearLayout.LayoutParams(WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,8));
            dotParams.rightMargin=WorkbenchUi.dp(c,8);
            bar.addView(dot,dotParams);
        }
        TextView name=WorkbenchUi.text(c,title,15,WorkbenchUi.INK);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        name.setMaxLines(1);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(name,new LinearLayout.LayoutParams(0,-2,1));

        LinearLayout powerChip=new LinearLayout(c);
        powerChip.setTag(POWER_CHIP_TAG);
        powerChip.setGravity(Gravity.CENTER_VERTICAL);
        powerChip.setPadding(WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,6),WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,6));
        powerChip.setBackground(WorkbenchUi.touchBorder(c,WorkbenchUi.GROUP,WorkbenchUi.LINE,99));
        powerChip.setFocusable(true);
        powerChip.setTooltipText("查看内存与功耗详情");
        TextView powerValue=WorkbenchUi.text(c,powerSummary==null?"":powerSummary,12,powerColor);
        powerValue.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        powerValue.setFontFeatureSettings("tnum");
        powerValue.setMaxLines(1);powerValue.setTag(POWER_VALUE_TAG);
        powerChip.addView(powerValue);
        powerChip.setOnClickListener(v->d.runAfterDismiss(memoryAction));
        if(powerSummary==null||powerSummary.isEmpty()){
            powerChip.setVisibility(View.GONE);
        }else{
            powerChip.setContentDescription("实时功耗与温度，"+powerSummary+"，点击查看详情");
        }
        LinearLayout.LayoutParams powerParams=new LinearLayout.LayoutParams(-2,-2);
        powerParams.leftMargin=WorkbenchUi.dp(c,8);
        bar.addView(powerChip,powerParams);

        LinearLayout chip=new LinearLayout(c);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(WorkbenchUi.dp(c,10),WorkbenchUi.dp(c,6),WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,6));
        chip.setBackground(WorkbenchUi.touchBorder(c,WorkbenchUi.GROUP,WorkbenchUi.LINE,99));
        chip.setFocusable(true);
        chip.setContentDescription("系统可用内存，"+memory+"，点击查看内存与功耗详情");
        chip.setTooltipText("查看内存与功耗详情");
        TextView prefix=WorkbenchUi.text(c,"可用",12,WorkbenchUi.MUTED);
        prefix.setMaxLines(1);
        chip.addView(prefix);
        TextView value=WorkbenchUi.text(c,memory,12,0xe6eef2f7);
        value.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        value.setMaxLines(1);value.setTag(MEMORY_VALUE_TAG);
        LinearLayout.LayoutParams valueParams=new LinearLayout.LayoutParams(-2,-2);
        valueParams.leftMargin=WorkbenchUi.dp(c,5);
        chip.addView(value,valueParams);
        ImageView next=WorkbenchUi.icon(c,WorkbenchIcon.Kind.NEXT,WorkbenchUi.MUTED);
        LinearLayout.LayoutParams nextParams=new LinearLayout.LayoutParams(WorkbenchUi.dp(c,13),WorkbenchUi.dp(c,13));
        nextParams.leftMargin=WorkbenchUi.dp(c,4);
        chip.addView(next,nextParams);
        chip.setOnClickListener(v->d.runAfterDismiss(memoryAction));
        LinearLayout.LayoutParams chipParams=new LinearLayout.LayoutParams(-2,-2);
        chipParams.leftMargin=WorkbenchUi.dp(c,6);
        bar.addView(chip,chipParams);
        d.body.addView(bar);
        hairline(d,0);
    }
    private static void hairline(WorkbenchDialog d,int topMarginDp){
        Context c=d.getContext();
        View line=new View(c);
        line.setBackgroundColor(0x16ffffff);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,WorkbenchUi.dp(c,1)));
        lp.topMargin=WorkbenchUi.dp(c,topMarginDp);
        d.body.addView(line,lp);
    }
    private static void styleFooterButton(Button button,int fill,int stroke,int textColor){
        Context c=button.getContext();
        button.setTextColor(textColor);
        button.setMinHeight(WorkbenchUi.dp(c,42));
        button.setMinimumHeight(WorkbenchUi.dp(c,42));
        button.setBackground(WorkbenchUi.touchBorder(c,fill,stroke,21));
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)button.getLayoutParams();
        lp.height=WorkbenchUi.dp(c,42);
        button.setLayoutParams(lp);
    }
    private static void topCards(WorkbenchDialog d,List<StageMenuPresentation.Row> rows,boolean parallelMode,boolean railHidden,Actions actions){
        Context c=d.getContext();LinearLayout cards=new LinearLayout(c);cards.setBaselineAligned(false);
        LinearLayout.LayoutParams cardsParams=new LinearLayout.LayoutParams(-1,-2);
        cardsParams.topMargin=WorkbenchUi.dp(c,12);
        for(StageMenuPresentation.Row row:rows){
            Action action=action(row,parallelMode,railHidden,actions);LinearLayout card=WorkbenchUi.column(c);card.setGravity(Gravity.CENTER);
            card.setPadding(WorkbenchUi.dp(c,6),WorkbenchUi.dp(c,10),WorkbenchUi.dp(c,6),WorkbenchUi.dp(c,10));
            card.setBackground(WorkbenchUi.touchBorder(c,row.backgroundColor(),row.borderColor(),16));
            card.setFocusable(true);card.setEnabled(row.enabled);card.setAlpha(row.enabled?1f:.38f);
            card.setContentDescription(row.contentDescription(action.description));card.setTooltipText(action.description);
            card.addView(WorkbenchUi.icon(c,action.icon,row.iconColor()),new LinearLayout.LayoutParams(WorkbenchUi.dp(c,20),WorkbenchUi.dp(c,20)));
            TextView label=WorkbenchUi.text(c,action.label,12,row.labelColor());label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));label.setGravity(Gravity.CENTER);label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(-1,-2);labelParams.topMargin=WorkbenchUi.dp(c,7);card.addView(label,labelParams);
            card.setOnClickListener(v->d.runAfterDismiss(action.action));
            LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(0,WorkbenchUi.dp(c,78),1);if(cards.getChildCount()>0)cardParams.leftMargin=WorkbenchUi.dp(c,7);cards.addView(card,cardParams);
        }
        d.body.addView(cards,cardsParams);
    }
    private static LinearLayout group(WorkbenchDialog d,String label,List<StageMenuPresentation.Row> rows,boolean parallelMode,boolean railHidden,Actions actions){
        Context c=d.getContext();LinearLayout group=WorkbenchUi.column(c);
        TextView heading=WorkbenchUi.text(c,label,11,0x85e0e4ea);heading.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));heading.setPadding(WorkbenchUi.dp(c,8),0,0,WorkbenchUi.dp(c,4));group.addView(heading);
        for(StageMenuPresentation.Row row:rows)command(d,group,row,action(row,parallelMode,railHidden,actions));
        return group;
    }
    private static Action action(StageMenuPresentation.Row row,boolean parallelMode,boolean railHidden,Actions actions){
        switch(row.command){
            case MULTITASK:return new Action(WorkbenchIcon.Kind.MULTITASK,row.label,row.checked?"返回工作台侧栏布局":"最多四个窗口同时平铺",row.checked?"已开启":"工作台",actions::multitask);
            case LAYOUT:return new Action(WorkbenchIcon.Kind.APPS,row.label,"分屏或自由排列",actions::freeform);
            case SPLIT_CARD:return new Action(WorkbenchIcon.Kind.SPLIT,row.label,"编辑组内应用",actions::split);
            case NEW_WINDOW:return new Action(WorkbenchIcon.Kind.PLUS,row.label,"多开一个同应用窗口",actions::newWindow);
            case PARALLEL_PAIR_AXIS:return new Action(WorkbenchIcon.Kind.LAYOUT_GRID,row.label,"切换 2 / 3 / 4 窗排列",actions::pairAxis);
            case FOCUS_WORKBENCH:return new Action(WorkbenchIcon.Kind.FULLSCREEN,row.label,"切回工作台并聚焦此应用",actions::focusWorkbench);
            case REPLACE_TILE:return new Action(WorkbenchIcon.Kind.SWITCH_MODE,row.label,"选择新应用放入此格",actions::replaceTile);
            case BACK_APP:return new Action(WorkbenchIcon.Kind.BACK,row.label,"发送一次返回",actions::back);
            case WORKSPACE_FULLSCREEN:return new Action(WorkbenchIcon.Kind.FULLSCREEN,row.label,
                    parallelMode?(row.checked?"恢复顶部状态栏":"隐藏顶部状态栏"):(row.checked?"恢复 Dock 与普通布局":"收起 Dock，铺满主区"),
                    parallelMode?(row.checked?"已隐藏状态栏":"显示状态栏"):(row.checked?"已开启":"常规视图"),actions::fullscreen);
            case RAIL_ACTIVITY:return new Action(WorkbenchIcon.Kind.LIVE,row.label,
                    !row.enabled?"多任务模式无侧栏":row.checked?"侧栏画面持续更新，功耗增加":"暂停侧栏画面，降低功耗，点选时恢复",
                    !row.enabled?"无侧栏":row.checked?"功耗增加":"降低功耗",actions::railActivity);
            case APPEARANCE:return new Action(WorkbenchIcon.Kind.APPEARANCE,row.label,"外观、背景与显示比例","定制样式",actions::appearance);
            case CANVAS_MODE:return new Action(WorkbenchIcon.Kind.APPEARANCE,row.label,
                    row.checked?"应用按真实像素渲染，更清晰，内存占用更高":"按预算缩放画布，省内存但键盘类应用可能裁边",
                    row.checked?"已开启":"已关闭",actions::canvasMode);
            case KEEP_SCREEN_ON:return new Action(WorkbenchIcon.Kind.SCREEN_ON,row.label,
                    row.checked?"工作台前台期间保持屏幕常亮，点按关闭":"工作台前台期间保持屏幕常亮，默认跟随系统息屏",
                    row.checked?"已开启":"已关闭",actions::keepScreenOn);
            case POWER_OVERLAY:return new Action(WorkbenchIcon.Kind.LIVE,row.label,
                    row.checked?"在工作台角落悬浮显示实时功耗与温度，点按关闭":"在工作台角落悬浮显示实时功耗与温度，排查发热时开启",
                    row.checked?"已开启":"已关闭",actions::powerOverlay);
            case TOGGLE_RAIL:return new Action(WorkbenchIcon.Kind.SIDEBAR,row.label,
                    railHidden?"恢复侧边卡片栏":"隐藏侧边卡片栏，扩展主应用横向宽度",actions::toggleRailVisibility);
            case DOCK_SETTINGS:return new Action(WorkbenchIcon.Kind.DOCK,row.label,"固定与自动隐藏",actions::dock);
            case APP_COMBINATIONS:return new Action(WorkbenchIcon.Kind.COLLECTION,row.label,"保存与一键打开",actions::combinations);
            case SHORTCUTS:return new Action(WorkbenchIcon.Kind.KEYBOARD,row.label,"查看操作方式",actions::shortcuts);
            default:throw new AssertionError(row.command);
        }
    }
    private static void command(WorkbenchDialog d,LinearLayout group,StageMenuPresentation.Row spec,Action action){
        Context c=d.getContext();LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(WorkbenchUi.dp(c,44));row.setPadding(WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,6),WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,6));
        row.setBackground(WorkbenchUi.touch(c,0,11));row.setFocusable(true);row.setContentDescription(spec.contentDescription(action.description));row.setTooltipText(action.description);
        boolean activeToggle=spec.toggle&&spec.checked&&spec.enabled;
        ImageView icon=WorkbenchUi.icon(c,action.icon,activeToggle?WorkbenchUi.ACCENT:0xc8e4e8ef);
        row.addView(icon,new LinearLayout.LayoutParams(WorkbenchUi.dp(c,18),WorkbenchUi.dp(c,18)));
        TextView label=WorkbenchUi.text(c,action.label,14,WorkbenchUi.INK);label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,-2,1);labelParams.leftMargin=WorkbenchUi.dp(c,10);row.addView(label,labelParams);
        if(action.status!=null){
            TextView status=WorkbenchUi.text(c,action.status,11,activeToggle?WorkbenchUi.ACCENT:WorkbenchUi.MUTED);
            status.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            status.setMaxLines(1);
            LinearLayout.LayoutParams statusParams=new LinearLayout.LayoutParams(-2,-2);
            statusParams.leftMargin=WorkbenchUi.dp(c,6);
            row.addView(status,statusParams);
        }
        group.addView(row);row.setOnClickListener(v->d.runAfterDismiss(action.action));
    }
}
