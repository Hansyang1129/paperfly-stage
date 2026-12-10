package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class StageMenuPresentation {
    enum Command {LAYOUT,SPLIT_CARD,NEW_WINDOW,PARALLEL_PAIR_AXIS,FOCUS_WORKBENCH,REPLACE_TILE,BACK_APP,MULTITASK,WORKSPACE_FULLSCREEN,RAIL_ACTIVITY,APPEARANCE,FRESH_WINDOWS,KEEP_SCREEN_ON,POWER_OVERLAY,TOGGLE_RAIL,DOCK_SETTINGS,APP_COMBINATIONS,SHORTCUTS}
    static final class Row {
        final Command command;
        final String label;
        final boolean toggle,checked,enabled;
        Row(Command command,String label,boolean toggle,boolean checked){this(command,label,toggle,checked,true);}
        Row(Command command,String label,boolean toggle,boolean checked,boolean enabled){this.command=command;this.label=label;this.toggle=toggle;this.checked=checked;this.enabled=enabled;}
        private static final int ON_ACCENT=WorkbenchUi.ON_ACCENT;
        boolean accentBackground(){return toggle&&checked&&enabled;}
        int backgroundColor(){return accentBackground()?WorkbenchUi.ACCENT:WorkbenchUi.TILE;}
        int borderColor(){return accentBackground()?0x66ffffff:WorkbenchUi.LINE;}
        int iconColor(){return accentBackground()?ON_ACCENT:WorkbenchUi.ACCENT;}
        int labelColor(){return accentBackground()?ON_ACCENT:WorkbenchUi.INK;}
        String contentDescription(String description){return label+"，"+(toggle?(checked?"已开启":"已关闭")+"，":"")+description;}
    }
    private final List<Row> topRows,currentApplicationRows,workspaceRows;
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive){
        this(hasApp,multiMember,fullscreen,railActive,true);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable){
        this(hasApp,multiMember,fullscreen,railActive,railActivityEditable,true);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable,boolean cardCommands){
        this(hasApp,multiMember,fullscreen,railActive,railActivityEditable,cardCommands,!cardCommands,false);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis){
        this(hasApp,multiMember,fullscreen,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,false,false);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden){
        this(hasApp,multiMember,fullscreen,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,keepScreenOn,railHidden,false);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden,boolean powerOverlay){
        this(hasApp,multiMember,fullscreen,railActive,railActivityEditable,cardCommands,parallelMode,showPairAxis,keepScreenOn,railHidden,powerOverlay,false);
    }
    StageMenuPresentation(boolean hasApp,boolean multiMember,boolean fullscreen,boolean railActive,boolean railActivityEditable,boolean cardCommands,boolean parallelMode,boolean showPairAxis,boolean keepScreenOn,boolean railHidden,boolean powerOverlay,boolean freshWindows){
        List<Row> top=new ArrayList<>();
        top.add(new Row(Command.MULTITASK,"多任务",true,parallelMode,true));
        top.add(new Row(Command.WORKSPACE_FULLSCREEN,parallelMode?"沉浸全屏":"工作台全屏",true,fullscreen,hasApp||fullscreen));
        top.add(new Row(Command.RAIL_ACTIVITY,"侧栏活跃",true,railActive,railActivityEditable));
        top.add(new Row(Command.APPEARANCE,"外观比例",false,false));
        topRows=Collections.unmodifiableList(top);
        List<Row> current=new ArrayList<>();
        if(hasApp){
            if(cardCommands){
                if(multiMember)current.add(new Row(Command.LAYOUT,"布局方式",false,false));
                current.add(new Row(Command.SPLIT_CARD,"分屏卡片",false,false));
                if(!multiMember)current.add(new Row(Command.NEW_WINDOW,"新建窗口",false,false));
            }else{
                if(showPairAxis)current.add(new Row(Command.PARALLEL_PAIR_AXIS,"多窗布局",false,false));
                current.add(new Row(Command.FOCUS_WORKBENCH,"放大查看",false,false));
                current.add(new Row(Command.REPLACE_TILE,"替换此格应用",false,false));
            }
            current.add(new Row(Command.BACK_APP,"返回应用",false,false));
        }
        currentApplicationRows=Collections.unmodifiableList(current);
        List<Row> workspace=new ArrayList<>();
        if(!parallelMode)workspace.add(new Row(Command.TOGGLE_RAIL,railHidden?"显示侧栏":"隐藏侧栏",false,false));
        workspace.add(new Row(Command.KEEP_SCREEN_ON,"屏幕常亮",true,keepScreenOn,true));
        workspace.add(new Row(Command.POWER_OVERLAY,"功耗浮标",true,powerOverlay,true));
        workspace.add(new Row(Command.FRESH_WINDOWS,"启动时重建窗口",true,freshWindows,true));
        workspace.add(new Row(Command.DOCK_SETTINGS,"Dock 设置",false,false));
        workspace.add(new Row(Command.APP_COMBINATIONS,"应用组合",false,false));
        workspace.add(new Row(Command.SHORTCUTS,"手势快捷键",false,false));
        workspaceRows=Collections.unmodifiableList(workspace);
    }
    List<Row> topRows(){return topRows;}
    List<Row> currentApplicationRows(){return currentApplicationRows;}
    List<Row> workspaceRows(){return workspaceRows;}
    static String memorySummary(long availableKb,long totalKb,boolean hasReport){
        if(availableKb>=0&&totalKb>0){
            long shownAvailable=Math.min(availableKb,totalKb);
            if(shownAvailable>=1024*1024&&totalKb>=1024*1024){
                return String.format(java.util.Locale.ROOT,"%.1f / %.1f GB",shownAvailable/1048576d,totalKb/1048576d);
            }
            if(shownAvailable<1024*1024&&totalKb<1024*1024){
                return Math.round(shownAvailable/1024d)+" / "+Math.round(totalKb/1024d)+" MB";
            }
            return compactMemorySize(shownAvailable)+" / "+compactMemorySize(totalKb);
        }
        return hasReport?"暂不可用":"正在采样";
    }
    private static String compactMemorySize(long kb){
        if(kb<0)return "暂不可用";
        return kb>=1024*1024?String.format(java.util.Locale.ROOT,"%.1f GB",kb/1048576d):Math.round(kb/1024d)+" MB";
    }
    static String memorySize(long kb){
        if(kb<0)return "暂不可用";
        return kb>=1024*1024?String.format(java.util.Locale.ROOT,"%.2f GB",kb/1048576d):Math.round(kb/1024d)+" MB";
    }
}
