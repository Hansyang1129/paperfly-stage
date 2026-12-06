package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import cn.paperfly.workbench.model.*;
import java.util.*;

/** Responsive Aero Frosted home presentation. Actions are delegated; no persistence or live-window operations. */
@SuppressLint("ViewConstructor")
final class HomeScreen extends ScrollView implements AutoCloseable {
    static final int PAPER=0xfff4f5f7,INK=0xff14161a,MUTED=0xff606670,GRAPHITE=0xff252930,SOFT=0xfff2f4f7;
    interface Actions {
        void resume();void recent();void open(String id);void create();void manage();void activate();void help();void retry();
    }
    private final Actions actions;
    private final LinearLayout center,box;
    private final HomeAppAssets assetLoader;
    private Map<String,HomeAppAssets.Entry> assets=Collections.emptyMap();
    private WorkspaceLibrary library;
    private boolean authorized,loaded,launching,recentLoading,closed;
    private String error;
    private HomePresentation presentation=HomePresentation.create(false,false,false,false,false,false,null);
    private TextView status;
    private Button resume,recent;
    private final List<View> configurationActions=new ArrayList<>(),openActions=new ArrayList<>();
    private int lastWidth;
    HomeScreen(Context c,Actions actions){
        super(c);this.actions=actions;assetLoader=new HomeAppAssets(c);
        setFillViewport(true);setVerticalScrollBarEnabled(false);setBackgroundColor(paper());
        center=column();center.setGravity(Gravity.CENTER_HORIZONTAL);addView(center);
        box=column();center.addView(box,new LinearLayout.LayoutParams(-1,-2));render();
    }
    static boolean isDark(Context c){return (c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;}
    static int paperColor(Context c){return isDark(c)?0xff101216:PAPER;}
    static int inkColor(Context c){return isDark(c)?0xfff5f6f8:INK;}
    private boolean dark(){return isDark(getContext());}
    private int paper(){return paperColor(getContext());}
    private int ink(){return inkColor(getContext());}
    private int muted(){return dark()?0xff9ca2ac:MUTED;}
    private int cardBg(){return dark()?0xff191c21:0xffffffff;}
    private int cardBorder(){return dark()?0x1effffff:0x1414161a;}
    private int emptyBg(){return dark()?0xff15181d:0xffeceef1;}
    private int accentInk(){return dark()?0xfff2f4f7:0xff1e2228;}
    void library(WorkspaceLibrary value){
        library=value;error=null;render();
        assetLoader.load(value,result->{assets=result;render();});
    }
    void error(String message){error=message;render();}
    void state(boolean authorized,boolean loaded,boolean launching,boolean recentLoading){
        this.authorized=authorized;this.loaded=loaded;this.launching=launching;this.recentLoading=recentLoading;updateState();
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);if(w!=lastWidth){lastWidth=w;post(()->{if(!closed)render();});}
    }
    private void render(){
        int scroll=getScrollY();box.removeAllViews();configurationActions.clear();openActions.clear();
        setBackgroundColor(paper());
        int width=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
        int panelWidth=Math.min(width,dp(1080));boolean wide=panelWidth>=dp(840),small=panelWidth<dp(540)||getResources().getConfiguration().orientation==Configuration.ORIENTATION_PORTRAIT;
        box.getLayoutParams().width=panelWidth;int padding=small?20:wide?36:28;box.setPadding(dp(padding),dp(22),dp(padding),dp(28));
        header(small);
        View hero=hero(small);LinearLayout.LayoutParams heroParams=new LinearLayout.LayoutParams(-1,-2);heroParams.topMargin=dp(24);box.addView(hero,heroParams);
        sectionHeading(small);
        if(library==null)add(box,text(R.string.home_loading,14,muted(),false),24);
        else if(library.saved.isEmpty())add(box,emptySets(small),18);
        else savedSets(panelWidth-dp(2*padding));
        updateState();box.requestLayout();post(()->{if(!closed)scrollTo(0,scroll);});
    }
    private void header(boolean small){
        LinearLayout header=row();
        ImageView mark=new ImageView(getContext());mark.setImageResource(R.drawable.ic_workbench);mark.setScaleType(ImageView.ScaleType.FIT_CENTER);mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(mark,new LinearLayout.LayoutParams(dp(46),dp(46)));
        LinearLayout words=column();words.addView(text(R.string.home_name,small?21:24,ink(),true));if(!small)add(words,text(R.string.home_tagline,12,muted(),false),5);
        LinearLayout.LayoutParams wl=new LinearLayout.LayoutParams(0,-2,1);wl.leftMargin=dp(14);header.addView(words,wl);
        status=text("",12,ink(),true);status.setGravity(Gravity.CENTER);status.setPadding(dp(14),0,dp(14),0);status.setOnClickListener(v->actions.activate());status.setFocusable(true);header.addView(status,new LinearLayout.LayoutParams(-2,dp(42)));
        ImageButton help=new ImageButton(getContext());help.setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.MORE,ink()));help.setPadding(dp(12),dp(12),dp(12),dp(12));help.setBackground(touch(0,24));help.setContentDescription(s(R.string.home_help));help.setTooltipText(s(R.string.home_help));help.setOnClickListener(v->actions.help());LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(46),dp(46));hp.leftMargin=dp(6);header.addView(help,hp);box.addView(header);
    }
    private View hero(boolean small){
        LinearLayout hero=column();hero.setPadding(dp(26),dp(26),dp(26),dp(26));
        GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff1e2127,0xff171a1f,0xff121418});
        background.setCornerRadius(dp(26));background.setStroke(Math.max(1,dp(.75f)),0x26ffffff);hero.setBackground(background);
        hero.setElevation(dp(8));
        WorkspaceDefinition current=library==null?null:library.current;boolean empty=current!=null&&current.cards.isEmpty(),connect=presentation.connecting()&&error==null;
        LinearLayout content=small?column():row();content.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words=column();words.addView(text(connect||empty||error!=null?R.string.home_workspace:R.string.home_last,12,0xffb4bac4,true));
        add(words,text(connect?R.string.home_connect_title:error!=null?R.string.home_error_title:empty?R.string.home_empty_title:R.string.home_continue_title,small?25:28,0xfff5f6f8,true),12);
        String detail=connect?s(R.string.home_activation_detail):error!=null?error:current==null?s(R.string.home_loading):
                empty?s(R.string.home_empty_detail):summary(current);
        TextView description=text(detail,13,0xffc8cdd6,false);description.setMaxLines(error!=null?4:2);description.setEllipsize(TextUtils.TruncateAt.END);description.setLineSpacing(dp(4),1);add(words,description,10);
        if(presentation.showWorkspace&&current!=null&&!empty)add(words,text(countLabel(current),11,0xffdce0e7,true),8);
        if(small&&presentation.showWorkspace&&current!=null&&!empty)add(words,appStrip(current),16);
        LinearLayout entryActions=small?column():row();if(small)entryActions.setGravity(Gravity.CENTER_HORIZONTAL);
        resume=button(R.string.home_continue,SOFT,WorkbenchUi.ON_ACCENT);glyph(resume,WorkbenchIcon.Kind.NEXT,WorkbenchUi.ON_ACCENT);resume.setOnClickListener(v->primaryAction(presentation));
        LinearLayout.LayoutParams primaryParams=new LinearLayout.LayoutParams(small?-1:-2,dp(48));entryActions.addView(resume,primaryParams);
        recent=button(R.string.home_recent_action,0x1effffff,0xfff0f5fc);recent.setGravity(Gravity.CENTER);recent.setBackground(WorkbenchUi.touchBorder(getContext(),0x1cffffff,0x28ffffff,14));glyph(recent,WorkbenchIcon.Kind.NEXT,0xfff0f5fc);recent.setOnClickListener(v->actions.recent());
        LinearLayout.LayoutParams recentParams=new LinearLayout.LayoutParams(-2,dp(48));recentParams.leftMargin=small?0:dp(10);recentParams.topMargin=small?dp(10):0;entryActions.addView(recent,recentParams);
        add(words,entryActions,22);
        if(small||!presentation.showWorkspace)content.addView(words,new LinearLayout.LayoutParams(-1,-2));
        else{content.addView(words,new LinearLayout.LayoutParams(0,-2,1.08f));HomeWorkspacePreview preview=new HomeWorkspacePreview(getContext(),current,assets);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,dp(206),1);pp.leftMargin=dp(12);content.addView(preview,pp);}
        hero.addView(content,new LinearLayout.LayoutParams(-1,-2));return hero;
    }
    private View appStrip(WorkspaceDefinition definition){
        LinearLayout strip=row();int count=0;for(WorkspaceCard card:definition.cards)for(AppTarget app:card.apps){if(count>=5)continue;count++;ImageView icon=appIcon(app,38);icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(38),dp(38));if(count>1)ip.leftMargin=dp(8);strip.addView(icon,ip);}return strip;
    }
    private void sectionHeading(boolean small){
        LinearLayout heading=small?column():row();LinearLayout labels=column();labels.addView(text(R.string.home_sets,21,ink(),true));add(labels,text(R.string.home_saved_hint,12,muted(),false),5);
        LinearLayout controls=row();Button manage=button(R.string.home_manage,0,muted());manage.setOnClickListener(v->actions.manage());configurationActions.add(manage);controls.addView(manage);
        if(library!=null&&!library.saved.isEmpty()){
            Button create=button(R.string.home_new,dark()?0x1effffff:0xffe4e6eb,accentInk());glyph(create,WorkbenchIcon.Kind.PLUS,accentInk());create.setContentDescription(s(R.string.home_new_accessibility));create.setOnClickListener(v->actions.create());configurationActions.add(create);controls.addView(create);
        }
        if(small){heading.addView(labels,new LinearLayout.LayoutParams(-1,-2));controls.setGravity(Gravity.END);add(heading,controls,10);}
        else{heading.addView(labels,new LinearLayout.LayoutParams(0,-2,1));heading.addView(controls);}
        add(box,heading,28);
    }
    private View emptySets(boolean small){
        LinearLayout empty=new LinearLayout(getContext());empty.setOrientation(small?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);empty.setGravity(Gravity.CENTER_VERTICAL);empty.setPadding(dp(24),dp(24),dp(24),dp(24));
        GradientDrawable bg=shape(emptyBg(),22);bg.setStroke(Math.max(1,dp(1)),cardBorder());empty.setBackground(bg);
        FrameLayout badge=new FrameLayout(getContext());badge.setBackground(shape(dark()?0x18ffffff:0xffe0e3e8,14));
        badge.addView(icon(WorkbenchIcon.Kind.COLLECTION,accentInk()),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        empty.addView(badge,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout words=column();words.addView(text(R.string.home_sets_empty,17,ink(),true));TextView detail=text(R.string.home_sets_detail,13,muted(),false);detail.setLineSpacing(dp(4),1);add(words,detail,6);
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(small?-1:0,-2,small?0:1);wp.leftMargin=small?0:dp(18);wp.topMargin=small?dp(12):0;empty.addView(words,wp);
        Button create=button(R.string.home_new,cardBg(),accentInk());glyph(create,WorkbenchIcon.Kind.PLUS,accentInk());create.setContentDescription(s(R.string.home_new_accessibility));create.setOnClickListener(v->actions.create());configurationActions.add(create);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,dp(48));cp.leftMargin=small?0:dp(20);cp.topMargin=small?dp(16):0;empty.addView(create,cp);return empty;
    }
    private void savedSets(int width){
        int columns=width>=dp(900)?3:width>=dp(560)?2:1;
        for(int start=0;start<library.saved.size();start+=columns){
            LinearLayout row=new LinearLayout(getContext());
            for(int i=0;i<columns;i++){
                int index=start+i;View tile=index<library.saved.size()?setTile(library.saved.get(index)):new View(getContext());
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i>0)lp.leftMargin=dp(16);row.addView(tile,lp);
            }
            add(box,row,16);
        }
    }
    private View setTile(WorkspaceDefinition definition){
        LinearLayout tile=column();tile.setPadding(dp(22),dp(22),dp(22),dp(20));
        GradientDrawable fill=shape(cardBg(),22);fill.setStroke(Math.max(1,dp(.75f)),cardBorder());
        tile.setBackground(new RippleDrawable(ColorStateList.valueOf(dark()?0x22ffffff:0x142864b8),fill,shape(0xffffffff,22)));
        tile.setMinimumHeight(dp(174));
        LinearLayout icons=row();int count=0;for(WorkspaceCard card:definition.cards)for(AppTarget app:card.apps){if(count>=4)continue;count++;ImageView icon=appIcon(app,36);icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(36),dp(36));if(count>1)ip.leftMargin=dp(10);icons.addView(icon,ip);}
        icons.addView(new View(getContext()),new LinearLayout.LayoutParams(0,1,1));icons.addView(icon(WorkbenchIcon.Kind.NEXT,muted()),new LinearLayout.LayoutParams(dp(18),dp(18)));tile.addView(icons);
        TextView title=text(definition.name,18,ink(),true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);add(tile,title,18);
        TextView apps=text(summary(definition),12,muted(),false);apps.setMaxLines(2);apps.setEllipsize(TextUtils.TruncateAt.END);apps.setLineSpacing(dp(3),1);add(tile,apps,7);add(tile,text(countLabel(definition),11,accentInk(),true),10);
        tile.setContentDescription(getResources().getString(R.string.home_set_open,definition.name,appCount(definition)));tile.setFocusable(true);tile.setOnClickListener(v->{if(authorized)actions.open(definition.id);else actions.activate();});openActions.add(tile);return tile;
    }
    private ImageView appIcon(AppTarget app,int size){
        ImageView view=new ImageView(getContext());HomeAppAssets.Entry asset=assets.get(app.component);if(asset!=null&&asset.icon!=null)view.setImageBitmap(asset.icon);else view.setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.APPS,accentInk()));return view;
    }
    private void primaryAction(HomePresentation value){
        switch(value.primary){
            case RETRY:actions.retry();break;
            case ACTIVATE:actions.activate();break;
            case OPEN:case CONTINUE:actions.resume();break;
            case LOADING:break;
        }
    }
    private void updateState(){
        if(status==null)return;
        boolean hasCurrent=library!=null&&!library.current.cards.isEmpty();
        HomePresentation previous=presentation;
        presentation=HomePresentation.create(authorized,loaded,launching,recentLoading,hasCurrent,false,error);
        if(previous.primary!=presentation.primary||previous.showWorkspace!=presentation.showWorkspace){render();return;}
        status.setText(authorized?R.string.home_ready:R.string.home_inactive);
        int dotColor=authorized?(dark()?WorkbenchUi.SUCCESS:0xff168a56):(dark()?0xfff2b45a:0xffb56e18);
        int pillBg=authorized?(dark()?0x205ce0a0:0x18168a56):(dark()?0x20f2b45a:0x18b56e18);
        int pillBorder=authorized?(dark()?0x445ce0a0:0x30168a56):(dark()?0x44f2b45a:0x30b56e18);
        status.setTextColor(dotColor);
        GradientDrawable pill=shape(pillBg,21);pill.setStroke(Math.max(1,dp(.75f)),pillBorder);
        status.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20ffffff),pill,shape(0xffffffff,21)));
        GradientDrawable dot=new GradientDrawable();dot.setShape(GradientDrawable.OVAL);dot.setColor(dotColor);dot.setSize(dp(7),dp(7));dot.setBounds(0,0,dp(7),dp(7));status.setCompoundDrawablesRelative(dot,null,null,null);status.setCompoundDrawablePadding(dp(8));
        int primaryText=presentation.primaryOpening?R.string.home_opening:presentation.primary==HomePresentation.Primary.RETRY?R.string.home_retry:presentation.primary==HomePresentation.Primary.ACTIVATE?R.string.home_activate_enter:presentation.primary==HomePresentation.Primary.OPEN?R.string.home_start:presentation.primary==HomePresentation.Primary.LOADING?R.string.home_loading:R.string.home_continue;
        resume.setText(primaryText);resume.setContentDescription(resume.getText());recent.setText(presentation.recentOpening?R.string.home_recent_loading:R.string.home_recent_action);recent.setVisibility(presentation.showRecent?VISIBLE:GONE);
        enable(resume,presentation.primaryEnabled());enable(recent,presentation.recentEnabled());for(View v:openActions)enable(v,presentation.actionsEnabled);for(View v:configurationActions)enable(v,presentation.actionsEnabled);
    }
    private static int appCount(WorkspaceDefinition definition){int count=0;for(WorkspaceCard card:definition.cards)count+=card.apps.size();return count;}
    private String countLabel(WorkspaceDefinition definition){boolean split=definition.cards.stream().anyMatch(c->c.apps.size()>1);return getResources().getString(split?R.string.home_split_count:R.string.home_apps_count,appCount(definition));}
    private String summary(WorkspaceDefinition definition){if(assets.isEmpty()&&appCount(definition)>0)return s(R.string.home_loading_apps);List<String> labels=new ArrayList<>();for(WorkspaceCard card:definition.cards)for(AppTarget app:card.apps){HomeAppAssets.Entry entry=assets.get(app.component);labels.add(entry==null?app.packageName:entry.label);}return TextUtils.join(" · ",labels);}
    private void enable(View v,boolean enabled){v.setEnabled(enabled);v.setAlpha(enabled?1:.45f);}
    private int dp(float value){return WorkbenchUi.dp(getContext(),value);}
    private String s(int id){return getResources().getString(id);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView text(int id,int sp,int color,boolean medium){return text(s(id),sp,color,medium);}
    private TextView text(String value,int sp,int color,boolean medium){TextView t=WorkbenchUi.text(getContext(),value,sp,color);if(medium)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    private GradientDrawable shape(int color,int radius){return WorkbenchUi.shape(getContext(),color,radius);}
    private RippleDrawable touch(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(dark()?0x20ffffff:0x18344153),shape(color,radius),shape(0xffffffff,radius));}
    private ImageView icon(WorkbenchIcon.Kind kind,int color){return WorkbenchUi.icon(getContext(),kind,color);}
    private Button button(int id,int color,int ink){Button b=WorkbenchUi.button(getContext(),s(id),false);b.setTextColor(ink);b.setBackground(touch(color,14));b.setTextSize(13);return b;}
    private void glyph(Button b,WorkbenchIcon.Kind kind,int color){WorkbenchIcon icon=new WorkbenchIcon(kind,color);icon.setBounds(0,0,dp(17),dp(17));b.setCompoundDrawablesRelative(null,null,icon,null);b.setCompoundDrawablePadding(dp(8));}
    private void add(LinearLayout parent,View child,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);parent.addView(child,lp);}
    @Override public void close(){closed=true;assetLoader.close();}
}
