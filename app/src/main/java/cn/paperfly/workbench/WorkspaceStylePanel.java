package cn.paperfly.workbench;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class WorkspaceStylePanel {
    static final class ImeCompatUi {
        final String imePackage;
        final String imeLabel;
        final ImeWidthCompatChoice currentChoice;
        final ImeCanvasCompat.Resolution autoResolution;
        final BiConsumer<ImeWidthCompatChoice, Runnable> applyChoice;

        ImeCompatUi(String imePackage, String imeLabel, ImeWidthCompatChoice currentChoice,
                    ImeCanvasCompat.Resolution autoResolution,
                    BiConsumer<ImeWidthCompatChoice, Runnable> applyChoice) {
            this.imePackage = imePackage == null ? "" : imePackage;
            this.imeLabel = (imeLabel == null || imeLabel.trim().isEmpty()) ? this.imePackage : imeLabel.trim();
            this.currentChoice = currentChoice == null ? ImeWidthCompatChoice.AUTO : currentChoice;
            this.autoResolution = autoResolution == null ? ImeCanvasCompat.Resolution.INACTIVE : autoResolution;
            this.applyChoice = applyChoice;
        }
    }

    private static final int[][] PALETTES={{0xff141d2b,0xff274049,0xff162131},{0xff202124,0xff202124,0xff202124},
            {0xff122b25,0xff345b45,0xff152a22},{0xff665e55,0xff665e55,0xff665e55},{0xff201b38,0xff514466,0xff211d34}};
    static void show(Activity activity,WorkspaceStyle value,Consumer<Dialog> show,Consumer<WorkspaceStyle> apply,Runnable image){
        show(activity,value,false,null,show,(style,parallel)->apply.accept(style),image);
    }
    static void show(Activity activity,WorkspaceStyle value,boolean parallel,Consumer<Dialog> show,BiConsumer<WorkspaceStyle,Boolean> apply,Runnable image){
        show(activity,value,parallel,null,show,apply,image);
    }
    static void show(Activity activity,WorkspaceStyle value,boolean parallel,ImeCompatUi imeCompat,Consumer<Dialog> show,BiConsumer<WorkspaceStyle,Boolean> apply,Runnable image){
        WorkbenchDialog dialog=new WorkbenchDialog(activity,"外观与比例",
                parallel?"多任务模式下背景即时生效，侧栏与比例仅工作台生效":"调整布局，让工作台更顺手",480);Context c=dialog.getContext();LinearLayout box=dialog.body;
        BackgroundChoices backgrounds=new BackgroundChoices(c,value);
        if(parallel){
            WorkbenchUi.section(box,"背景");box.addView(backgrounds);
            WorkbenchUi.space(box,8);dialog.row(WorkbenchIcon.Kind.IMAGE,"选择背景图片",value.wallpaperBackground?"当前：桌面壁纸 · 虚化":value.backgroundUri.isEmpty()?"当前：颜色背景":"当前：自选图片",true,false,image);
        }
        WorkbenchUi.section(box,parallel?"侧栏（仅工作台生效）":"侧栏");
        Switch hideRail=WorkbenchUi.toggle(c,box,"隐藏侧栏","隐藏侧边卡片栏以扩展主应用宽度，轻点顶部「···」打开菜单",value.railHidden);
        Switch topPhoneRail=WorkbenchUi.toggle(c,box,"手机竖屏使用顶部卡片栏","窄屏竖屏时将卡片栏置顶，主应用铺满宽度",value.topRailInPhonePortrait);
        Switch right=WorkbenchUi.toggle(c,box,"侧栏放在右侧",null,value.railRight);
        TextView cardLabel=WorkbenchUi.text(c,"卡片样式",14,WorkbenchUi.INK);cardLabel.setPadding(WorkbenchUi.dp(c,4),WorkbenchUi.dp(c,12),0,WorkbenchUi.dp(c,8));box.addView(cardLabel);
        WorkbenchUi.Choices cards=new WorkbenchUi.Choices(c,new String[]{"默认","紧凑","仅图标"},value.cardMode);cards.setContentDescription("卡片样式");box.addView(cards);
        TextView cardHint=WorkbenchUi.text(c,"紧凑与仅图标均收窄侧栏、扩大主区；卡片间距保持一致",12,WorkbenchUi.MUTED);cardHint.setPadding(WorkbenchUi.dp(c,4),WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,4),0);cardHint.setMaxLines(2);box.addView(cardHint);
        WorkbenchUi.space(box,12);SeekBar width=WorkbenchUi.slider(c,box,"侧栏宽度",value.landscapeRailDp,70,260," dp");
        int initialWidthProgress=width.getProgress();
        WorkbenchUi.section(box,parallel?"主窗口（仅工作台生效）":"主窗口");SeekBar scale=WorkbenchUi.slider(c,box,"显示比例",Math.round(value.primaryScale*100),60,100,"%");
        float[] aspects={0,1.6f,16f/9f,4f/3f,1};int selectedAspect=0;for(int i=0;i<aspects.length;i++)if(Math.abs(aspects[i]-value.aspectRatio)<.01f)selectedAspect=i;
        int initialAspect=selectedAspect;
        WorkbenchUi.Choices aspect=new WorkbenchUi.Choices(c,new String[]{"自动","16:10","16:9","4:3","1:1"},selectedAspect);aspect.setContentDescription("主窗宽高比");box.addView(aspect);
        final WorkbenchUi.Choices imeChoices;
        if(imeCompat!=null&&!imeCompat.imePackage.isEmpty()){
            WorkbenchUi.section(box,"输入法兼容");
            LinearLayout imeHeader=new LinearLayout(c);imeHeader.setGravity(Gravity.CENTER_VERTICAL);
            imeHeader.setPadding(WorkbenchUi.dp(c,4),0,WorkbenchUi.dp(c,4),WorkbenchUi.dp(c,8));
            TextView imeTitle=WorkbenchUi.text(c,"当前输入法宽度兼容",14,WorkbenchUi.INK);
            imeHeader.addView(imeTitle,new LinearLayout.LayoutParams(0,-2,1));
            TextView imeName=WorkbenchUi.text(c,imeCompat.imeLabel,12,WorkbenchUi.MUTED);
            imeName.setMaxLines(1);imeName.setEllipsize(TextUtils.TruncateAt.END);
            imeName.setPadding(WorkbenchUi.dp(c,8),0,0,0);
            imeHeader.addView(imeName,new LinearLayout.LayoutParams(-2,-2));
            box.addView(imeHeader);
            TextView imeHint=WorkbenchUi.text(c,ImeCanvasCompat.hintFor(imeCompat.currentChoice,imeCompat.autoResolution),12,WorkbenchUi.MUTED);
            imeHint.setPadding(WorkbenchUi.dp(c,4),WorkbenchUi.dp(c,8),WorkbenchUi.dp(c,4),0);imeHint.setMaxLines(2);
            imeChoices=new WorkbenchUi.Choices(c,new String[]{"自动","宽度对齐","原生 1:1"},
                    imeChoiceIndex(imeCompat.currentChoice),
                    index->imeHint.setText(ImeCanvasCompat.hintFor(imeChoiceAt(index),imeCompat.autoResolution)));
            imeChoices.setContentDescription("当前输入法宽度兼容");
            box.addView(imeChoices);
            box.addView(imeHint);
        }else{
            imeChoices=null;
        }
        if(!parallel){
            WorkbenchUi.section(box,"背景");box.addView(backgrounds);
            WorkbenchUi.space(box,8);dialog.row(WorkbenchIcon.Kind.IMAGE,"选择背景图片",value.wallpaperBackground?"当前：桌面壁纸 · 虚化":value.backgroundUri.isEmpty()?"当前：颜色背景":"当前：自选图片",true,false,image);
        }
        dialog.action("取消",false,dialog::dismiss);dialog.action("应用",true,()->{
            int selected=backgrounds.selected,rail=width.getProgress()==initialWidthProgress?value.landscapeRailDp:width.getProgress()+70;int[] colors=selected<2?new int[]{value.backgroundStart,value.backgroundMiddle,value.backgroundEnd}:PALETTES[selected-2];
            ImeWidthCompatChoice nextImeChoice=imeChoices==null?null:imeChoiceAt(imeChoices.selected());
            boolean imeChoiceChanged=imeCompat!=null&&nextImeChoice!=null&&nextImeChoice!=imeCompat.currentChoice;
            boolean styleUnchanged=selected==0&&rail==value.landscapeRailDp&&right.isChecked()==value.railRight&&topPhoneRail.isChecked()==value.topRailInPhonePortrait&&hideRail.isChecked()==value.railHidden&&cards.selected()==value.cardMode
                    &&scale.getProgress()+60==Math.round(value.primaryScale*100)&&aspect.selected()==initialAspect;
            if(styleUnchanged){
                dialog.runAfterDismiss(()->{
                    if(imeChoiceChanged&&imeCompat.applyChoice!=null)imeCompat.applyChoice.accept(nextImeChoice,null);
                    else apply.accept(value,parallel);
                });
                return;
            }
            WorkspaceStyle changed=new WorkspaceStyle(colors[0],colors[1],colors[2],rail==value.landscapeRailDp?value.portraitRailDp:Math.max(70,Math.round(rail*.59f)),rail,
                    rail==value.landscapeRailDp?value.maxRailFraction:Math.max(.35f,value.maxRailFraction),right.isChecked(),cards.selected(),(scale.getProgress()+60)/100f,
                    selected==0?value.backgroundUri:"",aspects[aspect.selected()],selected==1||(selected==0&&value.wallpaperBackground),topPhoneRail.isChecked(),hideRail.isChecked());
            dialog.runAfterDismiss(()->{
                if(imeChoiceChanged&&imeCompat.applyChoice!=null){
                    imeCompat.applyChoice.accept(nextImeChoice,()->apply.accept(changed,parallel));
                }else{
                    apply.accept(changed,parallel);
                }
            });
        });show.accept(dialog);
    }
    private static int imeChoiceIndex(ImeWidthCompatChoice choice){
        if(choice==ImeWidthCompatChoice.ALIGN_WIDTH)return 1;
        if(choice==ImeWidthCompatChoice.NATIVE_1_1)return 2;
        return 0;
    }
    private static ImeWidthCompatChoice imeChoiceAt(int index){
        if(index==1)return ImeWidthCompatChoice.ALIGN_WIDTH;
        if(index==2)return ImeWidthCompatChoice.NATIVE_1_1;
        return ImeWidthCompatChoice.AUTO;
    }
    private static final class BackgroundChoices extends LinearLayout {
        int selected;final View[] options=new View[7];
        BackgroundChoices(Context c,WorkspaceStyle style){super(c);setOrientation(VERTICAL);
            String[] names={"保留当前","桌面壁纸","深海","石墨","森林","暖灰","紫夜"};
            for(int start=0;start<7;start+=3){LinearLayout row=new LinearLayout(c);LayoutParams rl=new LayoutParams(-1,-2);rl.bottomMargin=WorkbenchUi.dp(c,8);addView(row,rl);
                for(int col=0;col<3;col++){int index=start+col;LayoutParams lp=new LayoutParams(0,WorkbenchUi.dp(c,60),1);if(col>0)lp.leftMargin=WorkbenchUi.dp(c,8);
                    if(index>=7){row.addView(new View(c),lp);continue;}
                    LinearLayout tile=WorkbenchUi.column(c);tile.setGravity(Gravity.CENTER);tile.setContentDescription(names[index]+"背景");tile.setFocusable(true);
                    int[] colors=index==0?new int[]{style.backgroundStart,style.backgroundMiddle,style.backgroundEnd}:index==1?new int[]{0xff5bbba8,0xff567cba,0xff9c71b6}:PALETTES[index-2];
                    View swatch=new View(c);GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);gradient.setCornerRadius(WorkbenchUi.dp(c,5));swatch.setBackground(gradient);tile.addView(swatch,new LayoutParams(WorkbenchUi.dp(c,38),WorkbenchUi.dp(c,18)));
                    TextView label=WorkbenchUi.text(c,names[index],12,WorkbenchUi.INK);label.setGravity(Gravity.CENTER);label.setPadding(0,WorkbenchUi.dp(c,6),0,0);tile.addView(label);row.addView(tile,lp);options[index]=tile;tile.setOnClickListener(v->select(index));
                }
            }select(0);
        }
        void select(int value){selected=value;for(int i=0;i<options.length;i++){GradientDrawable bg=WorkbenchUi.shape(getContext(),i==selected?0x26ffffff:WorkbenchUi.TILE,14);bg.setStroke(WorkbenchUi.dp(getContext(),i==selected?1.5f:.75f),i==selected?WorkbenchUi.ACCENT:WorkbenchUi.LINE);options[i].setBackground(bg);options[i].setSelected(i==selected);}}
    }
}
