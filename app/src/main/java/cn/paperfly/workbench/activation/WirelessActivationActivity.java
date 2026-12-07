package cn.paperfly.workbench.activation;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import cn.paperfly.workbench.ActivationHost;
import cn.paperfly.workbench.MainActivity;
import cn.paperfly.workbench.R;

/** A task-oriented connection wizard; all pairing and service behavior stays in the activation model. */
public final class WirelessActivationActivity extends Activity implements WirelessActivation.Listener {
    private WirelessActivation activation;
    private RootActivation rootActivation;
    private ShizukuActivation shizukuActivation;
    private final RootActivation.Listener rootChanged=state->changed(activation.snapshot());
    private final Runnable shizukuChanged=()->changed(activation.snapshot());
    private TextView statusHeadline,status,advancedToggle;
    private View statusDot;
    private EditText pairingPort,code,connectPort;
    private Button prepare,pair,connect,automaticConnect,cancel,rootConnect;
    private LinearLayout advanced;
    private boolean launchSettingsAfterPermission,resumed,returnAfterActivation,navigatingHome,advancedVisible,rootRequested;
    private LinearLayout shizukuCard;
    private TextView shizukuStatus;
    private Button shizukuAction;
    private boolean shizukuRequested;
    static final String RETURN_AFTER_ACTIVATION="return_after_activation";
    private static final String SHOW_ADVANCED="show_advanced";
    private static final String ROOT_REQUESTED="root_requested";
    private static final String SHIZUKU_REQUESTED="shizuku_requested";
    private static final int PAPER=0xfff4f5f7,INK=0xff14161a,MUTED=0xff606670,STEEL=0xff22252b,ICE=0xffeaecf0;
    private View step1Bar,step2Bar,step3Bar;
    private LinearLayout actions,connectCard,guide;
    private TextView connectDetail;
    private Boolean appliedFirstPairing;
    private static final int FIELD=0xffeef1f5,GUIDE_NORMAL=0xffeceef2,GUIDE_FIRST=0xffe4e9f2;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);returnAfterActivation=(state!=null&&state.getBoolean(RETURN_AFTER_ACTIVATION))||getIntent().getBooleanExtra(RETURN_AFTER_ACTIVATION,false);
        rootRequested=state!=null&&state.getBoolean(ROOT_REQUESTED);rootActivation=RootActivation.get(this);
        shizukuRequested=state!=null&&state.getBoolean(SHIZUKU_REQUESTED);
        shizukuActivation=ShizukuActivation.get(this);
        advancedVisible=state!=null&&state.getBoolean(SHOW_ADVANCED);activation=WirelessActivation.get(this);getWindow().setStatusBarColor(PAPER);getWindow().setNavigationBarColor(PAPER);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.setBackgroundColor(PAPER);
        LinearLayout outer=column();outer.setGravity(Gravity.CENTER_HORIZONTAL);scroll.addView(outer);
        int width=getWindowManager().getCurrentWindowMetrics().getBounds().width();boolean wide=width>=dp(760);
        LinearLayout box=column();box.setPadding(dp(24),dp(16),dp(24),dp(28));outer.addView(box,new LinearLayout.LayoutParams(Math.min(width,dp(980)),-2));setContentView(scroll);
        LinearLayout navigation=row();Button back=button("‹  首页",false,Color.WHITE);back.setOnClickListener(v->home());navigation.addView(back,new LinearLayout.LayoutParams(-2,dp(48)));
        TextView local=text("安全连接 · 仅限本机",13,MUTED,false);local.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);navigation.addView(local,new LinearLayout.LayoutParams(0,dp(48),1));box.addView(navigation);

        LinearLayout content=new LinearLayout(this);content.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);content.setGravity(Gravity.TOP);add(box,content,20);
        LinearLayout intro=column();actions=column();
        if(wide){content.addView(intro,new LinearLayout.LayoutParams(0,-2,.9f));LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,-2,1.1f);ap.leftMargin=dp(32);content.addView(actions,ap);}
        else{content.addView(intro,new LinearLayout.LayoutParams(-1,-2));content.addView(actions,new LinearLayout.LayoutParams(-1,-2));}

        ImageView mark=new ImageView(this);mark.setImageResource(cn.paperfly.workbench.R.drawable.ic_workbench);intro.addView(mark,new LinearLayout.LayoutParams(dp(64),dp(64)));
        add(intro,text("开启工作台",32,INK,true),20);add(intro,text("在这台平板上完成一次安全连接，即可把多个应用放在一起使用。",16,MUTED,false),12);
        LinearLayout stateCard=card(ICE);stateCard.setPadding(dp(18),dp(16),dp(18),dp(16));
        LinearLayout stateRow=row();statusDot=new View(this);GradientDrawable dot=round(STEEL);dot.setShape(GradientDrawable.OVAL);statusDot.setBackground(dot);stateRow.addView(statusDot,new LinearLayout.LayoutParams(dp(10),dp(10)));
        statusHeadline=text("正在检查连接…",17,INK,true);LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(0,-2,1);hp.leftMargin=dp(12);stateRow.addView(statusHeadline,hp);
        cancel=button("取消",false);cancel.setOnClickListener(v->{
            if(rootActivation.snapshot().busy)rootActivation.cancel();else service(WirelessActivationService.CANCEL,null,0);
        });cancel.setVisibility(View.GONE);stateRow.addView(cancel,new LinearLayout.LayoutParams(dp(76),dp(44)));stateCard.addView(stateRow);
        status=text("",14,MUTED,false);status.setPadding(dp(22),dp(8),0,0);stateCard.addView(status);add(intro,stateCard,24);
        TextView privacy=text("配对信息仅保存在本机，不会上传。连接完成后即可进入工作台。",13,MUTED,false);add(intro,privacy,18);

        connectCard=card(Color.WHITE);connectCard.setPadding(dp(22),dp(22),dp(22),dp(22));
        connectCard.addView(text("无线调试",21,INK,true));connectDetail=text("",14,MUTED,false);add(connectCard,connectDetail,8);
        automaticConnect=button("连接并继续",true);automaticConnect.setOnClickListener(v->{if(ActivationPresentation.primaryAction(activation.snapshot().ready)==ActivationPresentation.PrimaryAction.ENTER_WORKBENCH)enterWorkbench();else service(WirelessActivationService.CONNECT,null,0);});add(connectCard,automaticConnect,18);
        prepare=button("重新配对",false);prepare.setOnClickListener(v->requestPreparation());add(connectCard,prepare,10);add(actions,connectCard,0);

        guide=card(GUIDE_NORMAL);guide.setPadding(dp(20),dp(18),dp(20),dp(18));guide.addView(text("3 步完成首次连接",17,INK,true));
        LinearLayout steps=row();
        step1Bar=stepPill(STEEL);step2Bar=stepPill(0x2822252b);step3Bar=stepPill(0x2822252b);
        steps.addView(step1Bar,stepParams(false));steps.addView(step2Bar,stepParams(true));steps.addView(step3Bar,stepParams(true));
        add(guide,steps,10);
        add(guide,text("1. 在开发者选项中开启“无线调试”\n2. 选择“使用配对码配对”，保持弹窗打开\n3. 下拉通知，在激活通知中输入 6 位配对码\n（若看不到通知，可与系统设置分屏并在下方“高级选项”手动输入）",14,INK,false),12);
        if(AdbPrerequisites.needsChargingGuide(android.os.Build.MANUFACTURER))add(guide,text("荣耀 / 华为还需开启“仅充电模式下允许 ADB 调试”，避免拔线后调试服务停止。",13,MUTED,false),12);
        if(AdbPrerequisites.needsXiaomiSecurityGuide(android.os.Build.MANUFACTURER))add(guide,text("小米 / Redmi / MIUI 还需在开发者选项同时开启“USB 调试”和“USB 调试（安全设置）”，否则应用可以显示，但无法触摸、滑动或返回。无线调试、USB 调试和非 Root 的 Shizuku 都需要此开关。",13,MUTED,false),12);
        Button settings=button("打开无线调试设置",false,Color.WHITE);settings.setOnClickListener(v->openSettings());add(guide,settings,12);
        add(actions,makeShizukuCard(),14);
        if(RootActivation.supported())add(actions,rootCard(),14);
        add(actions,guide,14);

        advancedToggle=text("高级选项  ›",14,STEEL,true);advancedToggle.setGravity(Gravity.CENTER_VERTICAL);advancedToggle.setPadding(dp(4),dp(14),dp(4),dp(14));advancedToggle.setFocusable(true);advancedToggle.setBackground(touch(0,12));advancedToggle.setOnClickListener(v->showAdvanced(!advancedVisible));actions.addView(advancedToggle);
        advanced=column();advanced.setPadding(dp(16),dp(4),dp(16),dp(16));advanced.setBackground(round(Color.WHITE));
        add(advanced,text("仅在自动发现不可用时填写端口。手动配对时请分屏显示系统设置和本页，并保持配对弹窗打开。",13,MUTED,false),8);
        pairingPort=field(advanced,"配对端口（通常自动发现）",false);code=field(advanced,"6 位配对码",true);code.setSaveEnabled(false);code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        pair=button("配对并连接",true);pair.setOnClickListener(v->{
            try{int port=PairingInput.port(pairingPort.getText().toString());String input=code.getText().toString();PairingInput.parse(input,port);code.setText("");service(WirelessActivationService.PAIR,input,port);}
            catch(IllegalArgumentException error){Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();}
        });add(advanced,pair,10);
        connectPort=field(advanced,"连接端口（不是配对端口）",false);
        connect=button("使用连接端口连接",false);connect.setOnClickListener(v->{try{service(WirelessActivationService.CONNECT,null,PairingInput.port(connectPort.getText().toString()));}
            catch(IllegalArgumentException error){Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();}});add(advanced,connect,10);
        Button copyDiagnostics=button("复制激活诊断信息",false);copyDiagnostics.setOnClickListener(v->copyDiagnostics());add(advanced,copyDiagnostics,8);
        Button licenses=button("开源组件许可",false);licenses.setOnClickListener(v->showLicenses());add(advanced,licenses,8);actions.addView(advanced);showAdvanced(advancedVisible);
        applyPairingLayout(ActivationPresentation.firstPairing(activation.snapshot().paired,activation.snapshot().ready));
    }
    private LinearLayout makeShizukuCard() {
        shizukuCard=card(Color.WHITE);
        shizukuCard.setPadding(dp(22),dp(18),dp(22),dp(18));
        shizukuCard.addView(text(getString(R.string.activation_shizuku_title),21,INK,true));
        shizukuStatus=text("",14,MUTED,false);
        shizukuStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(shizukuCard,shizukuStatus,8);
        shizukuAction=button("",false);
        shizukuAction.setOnClickListener(view->onShizukuAction(shizukuActivation.state()));
        add(shizukuCard,shizukuAction,10);
        shizukuCard.setVisibility(View.GONE);
        return shizukuCard;
    }
    private void onShizukuAction(ShizukuActivation.State state) {
        switch(state) {
            case NOT_RUNNING -> openShizuku(false);
            case PERMISSION_DENIED, UNSUPPORTED -> openShizuku(true);
            case CONNECTED, IN_USE -> {
                IBinder current=ActivationHost.connectedHelper();
                if(current==null)return;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.activation_disconnect_title)
                        .setMessage(R.string.activation_disconnect_detail)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.activation_disconnect,(dialog,which)->{
                            if(shizukuActivation.state()!=state||ActivationHost.connectedHelper()!=current)return;
                            shizukuRequested=false;
                            rootRequested=false;
                            returnAfterActivation=false;
                            getIntent().removeExtra(RETURN_AFTER_ACTIVATION);
                            shizukuActivation.disconnect();
                        }).show();
            }
            case NEEDS_PERMISSION, READY, FAILED -> {
                shizukuRequested=true;
                rootRequested=false;
                returnAfterActivation=false;
                getIntent().removeExtra(RETURN_AFTER_ACTIVATION);
                shizukuActivation.activate();
                changed(activation.snapshot());
            }
            default -> { }
        }
    }
    private void openShizuku(boolean liveBinder) {
        PackageManager pm=getPackageManager();
        java.util.List<String> packages=ShizukuActivation.installedManagers(this);
        java.util.List<Intent> intents=new java.util.ArrayList<>();
        java.util.List<CharSequence> labels=new java.util.ArrayList<>();
        for(String pkg:packages) {
            Intent launch=pm.getLaunchIntentForPackage(pkg);
            if(launch==null)continue;
            intents.add(launch);
            try { labels.add(pm.getApplicationLabel(pm.getApplicationInfo(pkg,0))); }
            catch(PackageManager.NameNotFoundException absent) { labels.add(pkg); }
        }
        if(ShizukuAccess.shouldChooseManager(intents.size(),liveBinder)) {
            showShizukuManagerChooser(intents,labels,liveBinder);
            return;
        }
        for(int i=0;i<intents.size();i++) {
            try { startActivity(intents.get(i));return; }
            catch(ActivityNotFoundException | SecurityException unavailable) { }
        }
        Toast.makeText(this,R.string.activation_shizuku_open_unavailable,Toast.LENGTH_LONG).show();
    }
    private void showShizukuManagerChooser(java.util.List<Intent> intents,java.util.List<CharSequence> labels,boolean liveBinder) {
        java.util.List<CharSequence> items=new java.util.ArrayList<>(labels);
        if(liveBinder)items.add(getString(R.string.activation_shizuku_other_manager));
        new AlertDialog.Builder(this)
                .setTitle(R.string.activation_shizuku_choose_manager)
                .setItems(items.toArray(new CharSequence[0]),(dialog,which)->{
                    if(which>=intents.size()) {
                        Toast.makeText(this,R.string.activation_shizuku_open_other_hint,Toast.LENGTH_LONG).show();
                        return;
                    }
                    try { startActivity(intents.get(which)); }
                    catch(ActivityNotFoundException | SecurityException unavailable) {
                        intents.remove(which);
                        labels.remove(which);
                        if(!intents.isEmpty())showShizukuManagerChooser(intents,labels,liveBinder);
                        else Toast.makeText(this,R.string.activation_shizuku_open_unavailable,Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel,null)
                .show();
    }
    private void renderShizuku(ShizukuActivation.State state,boolean ready,boolean busy) {
        shizukuCard.setVisibility(state==ShizukuActivation.State.NOT_INSTALLED?View.GONE:View.VISIBLE);
        if(state==ShizukuActivation.State.NOT_INSTALLED)return;
        int detail=switch(state) {
            case NOT_RUNNING -> R.string.activation_shizuku_not_running;
            case NEEDS_PERMISSION -> R.string.activation_shizuku_needs_permission;
            case PERMISSION_DENIED -> R.string.activation_shizuku_permission_denied;
            case UNSUPPORTED -> shizukuActivation.rootRequiresAndroid14()
                    ? R.string.activation_shizuku_unsupported_root_sdk
                    : R.string.activation_shizuku_unsupported;
            case READY -> R.string.activation_shizuku_ready;
            case CONNECTING -> R.string.activation_shizuku_connecting;
            case CONNECTED -> R.string.activation_shizuku_connected;
            case FAILED -> R.string.activation_shizuku_failed;
            case IN_USE -> ready?R.string.activation_shizuku_in_use:R.string.activation_shizuku_busy;
            case NOT_INSTALLED -> 0;
        };
        String message=getString(detail);
        if(!TextUtils.equals(shizukuStatus.getText(),message))shizukuStatus.setText(message);
        int action=switch(state) {
            case NOT_RUNNING, PERMISSION_DENIED, UNSUPPORTED -> R.string.activation_shizuku_open;
            case NEEDS_PERMISSION -> R.string.activation_shizuku_authorize;
            case READY -> R.string.activation_shizuku_connect;
            case FAILED -> R.string.activation_shizuku_retry;
            case CONNECTED -> R.string.activation_disconnect;
            case IN_USE -> ready?R.string.activation_disconnect:0;
            default -> 0;
        };
        shizukuAction.setVisibility(action==0?View.GONE:View.VISIBLE);
        if(action!=0)shizukuAction.setText(action);
        shizukuAction.setEnabled(!busy);
        shizukuAction.setAlpha(busy?.45f:1);
    }
    private LinearLayout rootCard(){
        LinearLayout card=card(Color.WHITE);card.setPadding(dp(22),dp(18),dp(22),dp(18));
        card.addView(text("Root 激活",21,INK,true));
        add(card,text("设备已 Root 时，可通过 Root 管理器授权。",14,MUTED,false),8);
        rootConnect=button("使用 Root 直接激活",false);
        rootConnect.setOnClickListener(v->{
            shizukuRequested=false;
            rootRequested=true;returnAfterActivation=false;getIntent().removeExtra(RETURN_AFTER_ACTIVATION);
            if(!rootActivation.activate()){
                rootRequested=false;
                Toast.makeText(this,ActivationHost.ready()?"已有连接，可以进入工作台":"已有激活操作正在处理，请稍候",Toast.LENGTH_SHORT).show();
            }
        });
        add(card,rootConnect,10);
        Switch autoRoot=new Switch(this);autoRoot.setText(R.string.activation_auto_root);autoRoot.setTextColor(INK);
        autoRoot.setTextSize(14);autoRoot.setMinHeight(dp(48));autoRoot.setChecked(rootActivation.autoEnabled());
        autoRoot.setOnCheckedChangeListener((view,enabled)->rootActivation.setAutoEnabled(enabled));
        add(card,autoRoot,4);add(card,text("Root 激活成功后生效。服务断开时，打开 App 即可尝试恢复。",13,MUTED,false),3);
        return card;
    }
    private void requestPreparation(){
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            launchSettingsAfterPermission=true;requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},92);
            return;
        }
        if(!pairingNotificationAvailable()){
            showNotificationGuide();
            return;
        }
        prepare();
    }
    private boolean pairingNotificationAvailable(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm==null||!nm.areNotificationsEnabled())return false;
        NotificationChannel channel=nm.getNotificationChannel(WirelessActivationService.CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private void showNotificationGuide(){
        new AlertDialog.Builder(this)
                .setTitle("未开启配对通知")
                .setMessage("系统当前限制了本应用的通知，可能无法弹出配对码输入框。建议开启“无线激活”通知并允许横幅/弹出，或使用分屏在“高级选项”中手动输入配对码。")
                .setPositiveButton("去开启通知",(dialog,which)->openNotificationSettings())
                .setNeutralButton("分屏手动配对",(dialog,which)->{showAdvanced(true);service(WirelessActivationService.PREPARE,null,0);})
                .setNegativeButton(android.R.string.cancel,null)
                .show();
    }
    private void openNotificationSettings(){
        Intent intent=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
        try{startActivity(intent);}catch(Exception unavailable){Toast.makeText(this,"请在系统设置中开启纸飞工作台的通知权限",Toast.LENGTH_LONG).show();}
    }
    private void copyDiagnostics(){
        String report=ActivationDiagnostics.get(this).exportReport(this);
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("纸飞工作台激活诊断",report));
        Toast.makeText(this,"已复制激活诊断信息（不含配对码与密钥）",Toast.LENGTH_LONG).show();
    }
    private void showAdvanced(boolean show){advancedVisible=show;if(advanced!=null)advanced.setVisibility(show?View.VISIBLE:View.GONE);if(advancedToggle!=null)advancedToggle.setText(show?"收起高级选项  ⌃":"高级选项  ›");}
    private void home(){startActivity(new Intent(this,MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_HOME,true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();}
    private void prepare(){service(WirelessActivationService.PREPARE,null,0);openSettings();}
    private void openSettings(){
        Intent direct=new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try{startActivity(direct);}catch(Exception error){try{startActivity(new Intent().setClassName("com.android.settings","com.android.settings.Settings$WirelessDebuggingActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
        catch(Exception unavailable){try{startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).putExtra(":settings:fragment_args_key","toggle_adb_wireless").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
            catch(Exception e){startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}}}
    }
    private void service(String action,String code,int port){
        shizukuRequested=false;
        rootRequested=false;
        returnAfterActivation=!WirelessActivationService.CANCEL.equals(action);getIntent().putExtra(RETURN_AFTER_ACTIVATION,returnAfterActivation);
        Intent intent=new Intent(this,WirelessActivationService.class).setAction(action).putExtra("port",port);if(code!=null)intent.putExtra("code",code);
        try{startForegroundService(intent);}catch(RuntimeException error){Toast.makeText(this,"无法启动连接，请保持 App 在前台后重试",Toast.LENGTH_LONG).show();}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);if(request==92&&launchSettingsAfterPermission){launchSettingsAfterPermission=false;
            if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED){if(pairingNotificationAvailable())prepare();else showNotificationGuide();}
            else{showNotificationGuide();}}
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean(RETURN_AFTER_ACTIVATION,returnAfterActivation);out.putBoolean(SHOW_ADVANCED,advancedVisible);out.putBoolean(ROOT_REQUESTED,rootRequested);out.putBoolean(SHIZUKU_REQUESTED,shizukuRequested);}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);returnAfterActivation|=intent.getBooleanExtra(RETURN_AFTER_ACTIVATION,false);changed(activation.snapshot());}
    @Override protected void onResume(){super.onResume();resumed=true;changed(activation.snapshot());}
    @Override protected void onPause(){resumed=false;super.onPause();}
    private void enterWorkbench(){
        if(navigatingHome)return;
        navigatingHome=true;startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();
    }
    @Override protected void onStart(){super.onStart();rootActivation.observe(rootChanged);shizukuActivation.addListener(shizukuChanged);activation.discover(this,!ActivationHost.ready());activation.observe(this);}
    @Override protected void onStop(){rootActivation.unobserve(rootChanged);shizukuActivation.removeListener(shizukuChanged);activation.unobserve(this);activation.discover(this,false);super.onStop();}
    @Override public void changed(WirelessActivation.Snapshot state){
        RootActivation.Snapshot root=rootActivation.snapshot();
        ShizukuActivation.State shizuku=shizukuActivation.state();
        boolean shizukuBusy=shizuku==ShizukuActivation.State.CONNECTING;
        boolean shizukuConnected=shizuku==ShizukuActivation.State.CONNECTED;
        if(!shizukuBusy&&!shizukuConnected)shizukuRequested=false;
        boolean nativeBusy=state.busy||root.busy;
        boolean busy=nativeBusy||shizukuBusy;
        boolean ready=state.ready&&!busy;
        if(resumed)activation.discover(this,!ready);
        boolean firstPairing=ActivationPresentation.firstPairing(state.paired,state.ready);
        applyPairingLayout(firstPairing);
        statusHeadline.setText(ready?"连接已就绪":shizukuBusy?"正在处理连接":nativeBusy?"正在连接":firstPairing?"首次使用，先完成一次配对":"还需要一次连接");
        if(shizukuBusy||shizukuConnected)status.setText(R.string.activation_shizuku_method);
        else if(firstPairing&&!busy&&!rootRequested&&state.message.startsWith("尚未激活"))status.setText("点击“开始首次配对”，按步骤在系统设置中操作即可。");
        else status.setText(root.busy||rootRequested&&!root.message.isEmpty()?root.message:state.message);
        status.setTextColor(ready?0xff168a56:MUTED);((GradientDrawable)statusDot.getBackground()).setColor(ready?0xff168a56:busy?0xffd99438:0xff8b96a6);
        if(step1Bar!=null){
            ((GradientDrawable)step1Bar.getBackground()).setColor(ready?0xff168a56:STEEL);
            ((GradientDrawable)step2Bar.getBackground()).setColor(ready?0xff168a56:nativeBusy?STEEL:0x2822252b);
            ((GradientDrawable)step3Bar.getBackground()).setColor(ready?0xff168a56:0x2822252b);
        }
        automaticConnect.setText(ready?"进入工作台":busy?"正在连接…":firstPairing?"已配对过？直接连接":state.message.contains("未接受")||state.message.contains("失败")?"重试连接":"连接并继续");
        prepare.setText(firstPairing?"开始首次配对":"重新配对");
        connectDetail.setText(firstPairing?"只需配对一次，配对信息会保留，之后可直接连接。按下方 3 步操作，约 1 分钟完成。":"之前连接过这台平板，直接继续即可。");
        style(prepare,firstPairing,FIELD);style(automaticConnect,!firstPairing,FIELD);
        for(Button button:new Button[]{prepare,pair,connect,automaticConnect}){button.setEnabled(!busy);button.setAlpha(busy?.45f:1);}
        if(rootConnect!=null){rootConnect.setVisibility(state.ready?View.GONE:View.VISIBLE);rootConnect.setEnabled(!busy);}
        cancel.setVisibility(nativeBusy?View.VISIBLE:View.GONE);
        renderShizuku(shizuku,state.ready,busy);
        boolean completed=shizukuRequested?shizukuConnected:
                rootRequested?root.successful&&ActivationHost.rootReady():returnAfterActivation;
        if(resumed&&ready&&completed)enterWorkbench();
    }
    private void showLicenses(){
        try {
            String licenses=readNotice("third_party_notices.txt")+"\n\n"+readNotice("licenses/Shizuku-MIT.txt");
            TextView notice=text(licenses,12,INK,false);notice.setPadding(dp(16),dp(12),dp(16),dp(12));ScrollView view=new ScrollView(this);view.addView(notice);
            new AlertDialog.Builder(this).setTitle("开源组件许可").setView(view).setPositiveButton("完成",null).show();
        }catch(Exception error){Toast.makeText(this,"无法读取组件许可",Toast.LENGTH_SHORT).show();}
    }
    private String readNotice(String path) throws java.io.IOException {
        try(java.io.InputStream in=getAssets().open(path)) {
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[2048];
            int count;
            while((count=in.read(buffer))!=-1)bytes.write(buffer,0,count);
            return bytes.toString("UTF-8");
        }
    }
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private LinearLayout card(int color){LinearLayout v=column();v.setBackground(round(color));return v;}
    private TextView text(String value,int sp,int color,boolean medium){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);v.setIncludeFontPadding(false);v.setLineSpacing(dp(4),1);if(medium)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;}
    /** Secondary buttons sit on white cards, so they get a visible filled shape instead of reading as plain text. */
    private Button button(String value,boolean primary){return button(value,primary,FIELD);}
    private Button button(String value,boolean primary,int secondaryFill){Button b=new Button(this);b.setText(value);b.setTextSize(15);b.setAllCaps(false);b.setIncludeFontPadding(false);b.setGravity(Gravity.CENTER);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setPadding(dp(16),dp(10),dp(16),dp(10));b.setMinHeight(dp(50));b.setMinimumHeight(dp(50));b.setMinWidth(0);b.setMinimumWidth(0);b.setStateListAnimator(null);style(b,primary,secondaryFill);return b;}
    /** Synchronizes button order and guide placement whenever first-pairing mode changes in-place. */
    private void applyPairingLayout(boolean firstPairing){
        if(Boolean.valueOf(firstPairing).equals(appliedFirstPairing))return;
        appliedFirstPairing=firstPairing;
        View focused=getCurrentFocus();
        connectCard.removeView(prepare);connectCard.removeView(automaticConnect);
        if(firstPairing){connectCard.addView(prepare,connectParams(18));connectCard.addView(automaticConnect,connectParams(10));}
        else{connectCard.addView(automaticConnect,connectParams(18));connectCard.addView(prepare,connectParams(10));}
        actions.removeView(guide);
        guide.setBackground(round(firstPairing?GUIDE_FIRST:GUIDE_NORMAL));
        int target=firstPairing?actions.indexOfChild(connectCard)+1:actions.indexOfChild(advancedToggle);
        actions.addView(guide,Math.max(0,target),connectParams(14));
        if(focused!=null&&focused.isAttachedToWindow()&&!focused.hasFocus())focused.requestFocus();
    }
    private void style(Button b,boolean primary,int secondaryFill){
        String key=primary?"primary":"secondary:"+secondaryFill;if(key.equals(b.getTag()))return;b.setTag(key);
        b.setTextColor(primary?Color.WHITE:STEEL);b.setBackground(touch(primary?STEEL:secondaryFill,15));
    }
    private LinearLayout.LayoutParams connectParams(int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);return lp;}
    private GradientDrawable round(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(18));return d;}
    private RippleDrawable touch(int color,int radius){GradientDrawable shape=round(color);shape.setCornerRadius(dp(radius));GradientDrawable mask=round(Color.WHITE);mask.setCornerRadius(dp(radius));return new RippleDrawable(ColorStateList.valueOf(0x18425c7c),shape,mask);}
    private EditText field(LinearLayout parent,String hint,boolean password){EditText v=new EditText(this);v.setHint(hint);v.setHintTextColor(MUTED);v.setSingleLine();v.setTextColor(INK);v.setTextSize(15);v.setPadding(dp(16),dp(12),dp(16),dp(12));v.setBackground(round(0xffeef1f5));v.setInputType(InputType.TYPE_CLASS_NUMBER|(password?InputType.TYPE_NUMBER_VARIATION_PASSWORD:0));add(parent,v,10);return v;}
    private void add(LinearLayout parent,View child,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);parent.addView(child,lp);}
    private View stepPill(int color){View v=new View(this);v.setBackground(round(color));return v;}
    private LinearLayout.LayoutParams stepParams(boolean gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(4),1);if(gap)lp.leftMargin=dp(6);return lp;}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
