package cn.paperfly.workbench;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.activation.RootActivation;
import cn.paperfly.workbench.activation.ShizukuActivation;
import cn.paperfly.workbench.activation.WirelessActivationActivity;
import cn.paperfly.workbench.update.UpdateClient;
import cn.paperfly.workbench.data.WorkspacePersistence;
import cn.paperfly.workbench.model.ReloadAppPolicy;
import cn.paperfly.workbench.model.WorkspaceLibrary;

/** A short entry screen. App selection and window management happen inside the workbench. */
public final class MainActivity extends Activity {
    public static final String EXTRA_SHOW_HOME="show_workbench_home";
    private EntryRoute route;
    private WorkbenchController controller;
    private HomeScreen home;
    private View entryLoading;
    private TextView entryStatus;
    private View cancelRoot;
    private RootActivation rootActivation;
    private ShizukuActivation shizukuActivation;
    private boolean recentLoading;
    private final RecentEntry recentEntry=new RecentEntry();
    private WorkspaceLibrary library;
    private WorkspaceLibrary renderedHomeLibrary;
    private Dialog activeDialog;
    private boolean active,launching,routingStage,autoEntryFallback;
    private boolean waitingForShizukuAtFallback;
    private int loadGeneration;
    private int entryGeneration;
    private boolean authorized,workspaceLoaded,shortcutLoaded,resumingRetained;
    private String shortcutId;
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private final RootActivation.Listener rootChanged=this::onRootChanged;
    private final Runnable shizukuChanged=this::onShizukuChanged;
    private final Runnable tryAutoShizuku=()->{
        if(active&&route.pending()&&!ActivationHost.ready())shizukuActivation.activateAutomatically();
    };
    private final Runnable autoEntryTimeout=()->{
        tryAutoShizuku.run();
        autoEntryFallback=true;
        waitingForShizukuAtFallback=shizukuActivation.isActivating();
        if(active&&route.pending()&&!waitingForShizukuAtFallback&&rootActivation.activateAutomatically())return;
        if(home!=null)renderEntry();
    };
    private void armAutoEntryFallback(){
        autoEntryFallback=false;waitingForShizukuAtFallback=false;cancelAutoEntryFallback();
        main.postDelayed(tryAutoShizuku,1050);
        main.postDelayed(autoEntryTimeout,1500);
    }
    private void cancelAutoEntryFallback(){
        main.removeCallbacks(tryAutoShizuku);main.removeCallbacks(autoEntryTimeout);
    }

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);shortcutId=getIntent().getStringExtra(WorkspaceShortcuts.EXTRA_ID);
        boolean showHome=getIntent().getBooleanExtra(EXTRA_SHOW_HOME,false);
        if(saved==null&&!showHome&&shortcutId==null&&StageActivity.resumeRetained(this)){resumingRetained=true;finish();return;}
        route=new EntryRoute(saved==null?!showHome:saved.getBoolean("auto_entry"));
        rootActivation=RootActivation.get(this);
        shizukuActivation=ShizukuActivation.get(this);
        try{Activation.writeScript(this);}catch(Exception e){Toast.makeText(this,"激活脚本未生成，请重开 App 重试",Toast.LENGTH_LONG).show();}
        int paper=HomeScreen.paperColor(this);
        getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);
        home=new HomeScreen(this,new HomeScreen.Actions(){
            public void resume(){enterWorkspace();}
            public void recent(){enterRecent(false);}
            public void open(String id){openSet(id);}
            public void create(){createSet();}
            public void manage(){manageSets();}
            public void activate(){openActivation();}
            public void help(){helpPanel();}
            public void retry(){reloadLibrary();}
        });
        FrameLayout entry=new FrameLayout(this);
        entry.setBackgroundColor(paper);
        entry.addView(home,new FrameLayout.LayoutParams(-1,-1));
        TextView opening=WorkbenchUi.text(this,getString(R.string.home_entering_workspace),18,HomeScreen.inkColor(this));
        opening.setGravity(Gravity.CENTER);
        Drawable icon=getDrawable(R.drawable.ic_workbench);
        int iconSize=WorkbenchUi.dp(this,48);
        icon.setBounds(0,0,iconSize,iconSize);
        opening.setCompoundDrawables(null,icon,null,null);
        opening.setCompoundDrawablePadding(WorkbenchUi.dp(this,14));
        opening.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        entryStatus=opening;
        LinearLayout loading=new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);loading.setGravity(Gravity.CENTER);
        loading.addView(opening,new LinearLayout.LayoutParams(-2,-2));
        cancelRoot=WorkbenchUi.button(this,"取消激活",false);
        cancelRoot.setOnClickListener(v->rootActivation.cancel());
        LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(-2,-2);
        cancelParams.topMargin=WorkbenchUi.dp(this,14);loading.addView(cancelRoot,cancelParams);
        entryLoading=loading;
        entry.addView(entryLoading,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        renderEntry();
        setContentView(entry);
        int lightMask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if(getWindow().getInsetsController()!=null)getWindow().getInsetsController().setSystemBarsAppearance(
                HomeScreen.isDark(this)?0:lightMask,lightMask);
        controller=new WorkbenchController(this,new WorkbenchController.Listener(){
            @Override public void onStatus(String message,boolean ready){authorized=ready;updateEnter();}
            @Override public void onResult(String title,String detail){new AlertDialog.Builder(MainActivity.this).setTitle(title).setMessage(detail).setPositiveButton("完成",null).show();}
        });
    }
    private void enterWorkspace(){
        if(!active||!authorized||!workspaceLoaded||launching)return;
        route.stayHome();
        ReloadAppPolicy policy=library.reloadAppPolicy;
        if(policy==ReloadAppPolicy.RESTORE_LAST||library.current.cards.isEmpty()){
            launching=true;updateEnter();startStage();
            return;
        }
        int request=++entryGeneration;
        launching=true;updateEnter();
        if(policy==ReloadAppPolicy.START_EMPTY){
            applyReloadAndStart(request,null);
            return;
        }
        recentEntry.loadRunningBackground(runningKeys->{
            if(!active||isFinishing()||isDestroyed()||request!=entryGeneration)return;
            applyReloadAndStart(request,runningKeys);
        },()->{
            if(active&&!isFinishing()&&!isDestroyed()&&request==entryGeneration)startStage();
        });
    }
    private void applyReloadAndStart(int request, java.util.Set<String> runningKeys){
        WorkspacePersistence.get(this).prepareReloadDraft(runningKeys,definition->{
            if(active&&!isFinishing()&&!isDestroyed()&&request==entryGeneration)startStage();
        },message->{
            if(request==entryGeneration)recentFailed(message==null?"无法更新工作台状态，请重试":message);
        });
    }
    private void renderEntry(){
        RootActivation.Snapshot root=rootActivation.snapshot();
        boolean waitingRoot=route.pending()&&root.busy;
        boolean waitingShizuku=route.pending()&&shizukuActivation.isActivating();
        boolean routing=EntryPresentation.hideHome(route.pending(),autoEntryFallback,routingStage,
                BridgeState.service()!=null,waitingRoot||waitingShizuku);
        entryStatus.setText(waitingRoot?R.string.home_root_activating:
                waitingShizuku?R.string.home_shizuku_activating:R.string.home_entering_workspace);
        cancelRoot.setVisibility(waitingRoot?View.VISIBLE:View.GONE);
        home.setVisibility(routing?View.INVISIBLE:View.VISIBLE);
        entryLoading.setVisibility(routing?View.VISIBLE:View.GONE);
        if(!routing&&library!=null&&renderedHomeLibrary!=library){
            renderedHomeLibrary=library;
            home.library(library);
        }
    }
    private void onRootChanged(RootActivation.Snapshot state){
        if(!active||isFinishing()||isDestroyed())return;
        if(route.pending()&&state.automatic&&!state.busy){
            autoEntryFallback=true;
            if(!ActivationHost.ready())Toast.makeText(this,state.message,Toast.LENGTH_LONG).show();
        }
        updateEnter();
    }
    private void onShizukuChanged(){
        if(!active||isFinishing()||isDestroyed())return;
        if(waitingForShizukuAtFallback&&!shizukuActivation.isActivating()){
            waitingForShizukuAtFallback=false;
            if(route.pending()&&rootActivation.activateAutomatically())return;
        }
        updateEnter();
    }
    private void tryShortcut(){
        if(!authorized||!workspaceLoaded||!active||shortcutLoaded||shortcutId==null||launching)return;
        shortcutLoaded=true;openSet(shortcutId);
    }
    private void enterRecent(boolean automatic){
        if(!active||launching||!authorized||!workspaceLoaded)return;
        int request=++entryGeneration;launching=true;recentLoading=!automatic;updateEnter();
        recentEntry.load(components->{
            if(!active||isFinishing()||isDestroyed()||request!=entryGeneration)return;
            WorkspacePersistence.get(this).enterRecent(components,automatic,definition->{
                if(active&&!isFinishing()&&!isDestroyed()&&request==entryGeneration)startStage();
            },message->{if(request==entryGeneration)recentFailed(message);});
        },message->{
            if(request!=entryGeneration)return;
            if(automatic)startStage();
            else recentFailed(message);
        });
    }
    private void recentFailed(String message){
        launching=false;recentLoading=false;routingStage=false;route.stayHome();
        if(active){Toast.makeText(this,message,Toast.LENGTH_LONG).show();reloadLibrary();updateEnter();}
    }
    private void openSet(String id){
        if(!active||launching||!workspaceLoaded||!authorized)return;
        launching=true;updateEnter();StageActivity.closeForLaunch();
        WorkspacePersistence.get(this).activate(id,definition->{
            if(!active||isFinishing()||isDestroyed()){launching=false;return;}startStage();
        },message->{launching=false;shortcutId=null;if(active){Toast.makeText(this,message,Toast.LENGTH_LONG).show();reloadLibrary();}});
    }
    private void startStage(){
        if(!active||isFinishing()||isDestroyed()){launching=false;return;}
        route.stayHome();routingStage=true;renderEntry();
        if(activeDialog!=null&&activeDialog.isShowing())activeDialog.dismiss();
        startActivity(new Intent(this,StageActivity.class));
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        entryGeneration++;recentEntry.cancel();
        shortcutId=intent.getStringExtra(WorkspaceShortcuts.EXTRA_ID);
        if(!intent.getBooleanExtra(EXTRA_SHOW_HOME,false)&&shortcutId==null&&StageActivity.resumeRetained(this)){resumingRetained=true;return;}
        resumingRetained=false;route.launch(intent.getBooleanExtra(EXTRA_SHOW_HOME,false));armAutoEntryFallback();
        shortcutLoaded=false;launching=false;recentLoading=false;routingStage=false;
        workspaceLoaded=false;StageActivity.closeForLaunch();renderEntry();reloadLibrary();if(controller!=null)controller.refresh();
    }
    @Override protected void onStart(){
        super.onStart();if(resumingRetained){resumingRetained=false;active=true;return;}
        rootActivation.observe(rootChanged);
        shizukuActivation.addListener(shizukuChanged);
        armAutoEntryFallback();active=true;launching=false;recentLoading=false;routingStage=false;workspaceLoaded=false;updateEnter();if(controller!=null)controller.refresh();reloadLibrary();
    }
    private void reloadLibrary(){
        int generation=++loadGeneration;
        WorkspacePersistence.get(this).library(loaded->showLibrary(generation,loaded),
                message->{if(active&&!isFinishing()&&!isDestroyed()&&generation==loadGeneration){route.stayHome();home.error(message);workspaceLoaded=false;updateEnter();}});
    }
    private void showLibrary(int generation, WorkspaceLibrary loaded) {
        if(!active||isFinishing()||isDestroyed()||generation!=loadGeneration)return;
        library=loaded;workspaceLoaded=true;updateEnter();
        if(home.getVisibility()==View.VISIBLE&&renderedHomeLibrary!=loaded){
            renderedHomeLibrary=loaded;
            home.library(loaded);
        }
    }
    private void setReloadAppPolicy(ReloadAppPolicy policy) {
        int generation=++loadGeneration;
        workspaceLoaded=false;
        updateEnter();
        WorkspacePersistence.get(this).setReloadAppPolicy(policy,loaded->showLibrary(generation,loaded),message->{
            if(!active||isFinishing()||isDestroyed()||generation!=loadGeneration)return;
            Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            reloadLibrary();
        });
    }
    private String reloadPolicyLabel(ReloadAppPolicy policy) {
        if (policy == ReloadAppPolicy.START_EMPTY) return getString(R.string.home_reload_start_empty);
        if (policy == ReloadAppPolicy.RESTORE_LAST) return getString(R.string.home_reload_restore_last);
        return getString(R.string.home_reload_keep_running);
    }
    private void reloadPolicyPanel() {
        ReloadAppPolicy current = library == null ? ReloadAppPolicy.DEFAULT : library.reloadAppPolicy;
        WorkbenchDialog dialog = new WorkbenchDialog(this, getString(R.string.home_reload_policy),
                getString(R.string.home_reload_policy_subtitle), 400);
        addReloadPolicyOption(dialog, ReloadAppPolicy.KEEP_RUNNING, current,
                R.string.home_reload_keep_running, R.string.home_reload_keep_running_detail);
        addReloadPolicyOption(dialog, ReloadAppPolicy.START_EMPTY, current,
                R.string.home_reload_start_empty, R.string.home_reload_start_empty_detail);
        addReloadPolicyOption(dialog, ReloadAppPolicy.RESTORE_LAST, current,
                R.string.home_reload_restore_last, R.string.home_reload_restore_last_detail);
        showDialog(dialog);
    }
    private void addReloadPolicyOption(WorkbenchDialog dialog, ReloadAppPolicy option, ReloadAppPolicy current,
                                       int titleRes, int detailRes) {
        WorkbenchIcon.Kind icon = option == current ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.APPS;
        dialog.row(icon, getString(titleRes), getString(detailRes), false, false, () -> setReloadAppPolicy(option));
    }
    private void createSet(){if(library!=null)new ApplicationSetEditor(this,library.current.style,this::showDialog,this::reloadLibrary).display();}
    private void manageSets(){if(library!=null)new WorkspaceManager(this,library.current,this::showDialog,definition->{
        if(!active)return;if(authorized){launching=true;updateEnter();startStage();}else{reloadLibrary();Toast.makeText(this,"已选择应用组合，请先完成激活",Toast.LENGTH_LONG).show();}
    }).display();}
    private void showDialog(Dialog dialog){
        activeDialog=dialog;dialog.setOnDismissListener(d->{if(activeDialog==dialog){activeDialog=null;if(active&&!launching)reloadLibrary();}});dialog.show();
    }
    private void updateEnter(){
        renderEntry();
        home.state(authorized,workspaceLoaded,launching,recentLoading);
        boolean entryReady=authorized&&!rootActivation.snapshot().busy;
        if(entryReady&&workspaceLoaded&&!launching)tryShortcut();
        if(route.take(active,entryReady,workspaceLoaded,launching,shortcutId!=null)){routingStage=true;enterWorkspace();}
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("auto_entry",route.pending());}
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);home.requestLayout();
        if(activeDialog instanceof AppPanel)((AppPanel)activeDialog).configurationChanged();
        if(activeDialog instanceof WorkbenchDialog)((WorkbenchDialog)activeDialog).fit();
    }
    private void openActivation(){startActivity(new Intent(this,WirelessActivationActivity.class));}
    private void helpPanel(){
        WorkbenchDialog dialog=new WorkbenchDialog(this,"帮助与设置","纸飞工作台 · "+BuildConfig.VERSION_NAME,400);
        if(workspaceLoaded){
            dialog.row(WorkbenchIcon.Kind.APPS,getString(R.string.home_reload_policy),
                    reloadPolicyLabel(library.reloadAppPolicy),true,false,this::reloadPolicyPanel);
        }
        dialog.row(WorkbenchIcon.Kind.PLUS,getString(R.string.home_qs_tile_title),
                QuickSettingsTilePolicy.subtitle(Build.VERSION.SDK_INT),true,false,()->{dialog.dismiss();requestAddQuickSettingsTile();});
        String updateSource=UpdateClient.usesGitHub()?"从 GitHub 检查并安装新版本":"从 NAS 检查并安装新版本";
        dialog.row(WorkbenchIcon.Kind.NEXT,"软件更新",updateSource,true,false,()->{dialog.dismiss();startActivity(new Intent(this,SoftwareUpdateActivity.class));});
        dialog.row(WorkbenchIcon.Kind.CHECK,authorized?"连接状态":"激活工作台",authorized?"已连接，可查看激活设置":"在这台平板上完成，无需电脑",true,false,this::openActivation);
        dialog.row(WorkbenchIcon.Kind.SHORTCUT,"USB 激活说明","使用电脑连接平板激活",true,false,this::activation);
        dialog.divider();dialog.row(WorkbenchIcon.Kind.MEMORY,"诊断记录","查看最近的窗口运行情况",true,false,this::report);
        showDialog(dialog);
    }
    @Override protected void onStop(){active=false;entryGeneration++;cancelAutoEntryFallback();
        if(rootActivation!=null)rootActivation.unobserve(rootChanged);
        if(shizukuActivation!=null)shizukuActivation.removeListener(shizukuChanged);recentEntry.cancel();super.onStop();}
    private void requestAddQuickSettingsTile(){
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU){
            StatusBarManager manager=getSystemService(StatusBarManager.class);
            if(manager==null){showQuickSettingsManualGuide();return;}
            try{
                manager.requestAddTileService(
                        new ComponentName(this,WorkbenchTileService.class),
                        getString(R.string.app_name),
                        Icon.createWithResource(this,R.drawable.ic_tile_workbench),
                        getMainExecutor(),
                        resultCode->{
                            if(isFinishing()||isDestroyed())return;
                            int normalized=resultCode==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED?QuickSettingsTilePolicy.RESULT_TILE_ADDED
                                    :resultCode==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED?QuickSettingsTilePolicy.RESULT_TILE_ALREADY_ADDED
                                    :resultCode==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED?QuickSettingsTilePolicy.RESULT_TILE_NOT_ADDED:-1;
                            QuickSettingsTilePolicy.Outcome outcome=QuickSettingsTilePolicy.classifyResult(normalized);
                            Toast.makeText(this,QuickSettingsTilePolicy.messageFor(outcome),
                                    outcome==QuickSettingsTilePolicy.Outcome.FAILED?Toast.LENGTH_LONG:Toast.LENGTH_SHORT).show();
                        });
            }catch(RuntimeException error){
                Toast.makeText(this,QuickSettingsTilePolicy.messageFor(QuickSettingsTilePolicy.Outcome.FAILED),Toast.LENGTH_LONG).show();
            }
            return;
        }
        showQuickSettingsManualGuide();
    }
    private void showQuickSettingsManualGuide(){
        new AlertDialog.Builder(this).setTitle(R.string.home_qs_tile_title)
                .setMessage(QuickSettingsTilePolicy.manualGuide())
                .setPositiveButton("知道了",null).show();
    }
    private void activation(){new AlertDialog.Builder(this).setTitle("USB 激活一次")
        .setMessage("1. 平板开启 USB 调试，连接电脑并允许调试。\n2. 在电脑运行随安装包提供的激活脚本，或运行：\n\n"+Activation.COMMAND+"\n\n显示已激活后即可拔线使用。设备重启、更新 APK 或服务被系统终止后，需要再次激活。")
        .setPositiveButton("检查激活",(d,w)->controller.refresh()).setNeutralButton("复制命令",(d,w)->getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("USB 激活",Activation.COMMAND))).show();}
    private void report(){String details=getSharedPreferences("workspace",MODE_PRIVATE).getString("last_stage_report","尚无窗口记录。");new AlertDialog.Builder(this).setTitle("最近的窗口记录").setMessage(details)
        .setPositiveButton("完成",null).setNeutralButton("设备诊断",(d,w)->controller.diagnose()).show();}
    @Override protected void onDestroy(){active=false;loadGeneration++;cancelAutoEntryFallback();recentEntry.close();if(activeDialog!=null)activeDialog.dismiss();if(controller!=null)controller.close();if(home!=null)home.close();super.onDestroy();}
}
