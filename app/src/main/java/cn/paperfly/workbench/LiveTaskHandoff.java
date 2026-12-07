package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shell adapter for returning only tasks currently on this session's owned displays. */
@SuppressLint({"PrivateApi","BlockedPrivateApi"})
final class LiveTaskHandoff implements TaskHandoff.Backend {
    private final LiveTaskCompat tasks;
    private final LiveTaskTransaction transactions;
    private final java.util.Set<Object> focusedTokens=new java.util.HashSet<>();
    private final java.util.Set<Object> pausedInput=new java.util.HashSet<>();
    private final java.util.Set<Object> topInsetTokens=new java.util.HashSet<>();
    private LiveTaskHandoff()throws Exception{
        tasks = LiveTaskCompat.connect();
        transactions = new LiveTaskTransaction();
    }
    static void returnBehind(Map<Integer,Integer> ownedDisplays)throws Exception{
        returnBehind(ownedDisplays,Collections.emptySet());
    }
    static void returnBehind(Map<Integer,Integer> ownedDisplays,java.util.Set<Object> inputTokens)throws Exception{
        LiveTaskHandoff backend=new LiveTaskHandoff();backend.focusedTokens.addAll(inputTokens);
        // Let the engine release the display normally if background ordering is unavailable.
        if (!backend.transactions.canReorder()) throw new NoSuchMethodException("WindowContainerTransaction.reorder");
        TaskHandoff.returnBehind(ownedDisplays,backend);
    }
    static void returnTasksBehind(List<TaskHandoff.Task> verifiedTasks)throws Exception{
        if(verifiedTasks==null||verifiedTasks.isEmpty())return;
        LiveTaskHandoff backend=new LiveTaskHandoff();
        if (!backend.transactions.canReorder()) throw new NoSuchMethodException("WindowContainerTransaction.reorder");
        TaskHandoff.returnVerifiedTasksBehind(verifiedTasks,backend);
    }
    @Override public List<TaskHandoff.Task> snapshot()throws Exception{
        List<TaskHandoff.Task> result=new ArrayList<>();
        for (LiveTaskCompat.Root root : tasks.roots(true)) {
            // A focused task is known to be focusable; don't overwrite an unknown task setting.
            if (root.focused && root.token != null) focusedTokens.add(root.token);
            if (root.token != null && (LiveTaskTransaction.hasTrackedTopInset(root.token)
                    || (root.baseActivity != null && LiveCanvasPolicy.needsSyntheticStatusBarInset(
                            android.os.Build.MANUFACTURER,
                            android.os.Build.VERSION.SDK_INT,
                            root.baseActivity.getPackageName())))) {
                topInsetTokens.add(root.token);
            }
            result.add(new TaskHandoff.Task(root.id, root.displayId, root.userId, root.token));
        }
        return result;
    }
    @Override public void hide(List<TaskHandoff.Task> tasks)throws Exception{
        apply(tasks,true,false);
        clearSyntheticTopInsets(tasks);
    }
    private void clearSyntheticTopInsets(List<TaskHandoff.Task> tasks) throws IllegalStateException {
        if(topInsetTokens.isEmpty())return;
        int insetType=LiveTaskTransaction.defaultStatusBarsInsetType();
        Object owner=LiveTaskTransaction.sharedInsetsOwner();
        for(TaskHandoff.Task task:tasks){
            if(task.token!=null&&topInsetTokens.contains(task.token)){
                boolean tracked=LiveTaskTransaction.hasTrackedTopInset(task.token);
                boolean cleared=transactions.clearTaskTopInset(
                        task.token,
                        owner,
                        LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                        insetType,
                        task.display,
                        task.id);
                if(!cleared){
                    cleared=transactions.clearTaskTopInset(
                            task.token,
                            owner,
                            LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                            insetType,
                            task.display,
                            task.id);
                }
                if(cleared){
                    topInsetTokens.remove(task.token);
                }else if(tracked){
                    throw new IllegalStateException("交还物理屏前未能清除任务顶部状态栏占位 task=" + task.id);
                }
            }
        }
    }
    @Override public void moveToMain(TaskHandoff.Task task)throws Exception{
        // Resolve immediately before moving; a stale task ID alone is not authority.
        LiveTaskCompat.Root current=find(task);
        if(current==null)return;
        if(current.displayId!=task.display||current.userId!=task.user)throw new IllegalStateException("交还前任务归属已变化");
        if(current.token!=null&&LiveTaskTransaction.hasTrackedTopInset(current.token)){
            boolean cleared=transactions.clearTaskTopInset(
                    current.token,
                    LiveTaskTransaction.sharedInsetsOwner(),
                    LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                    LiveTaskTransaction.defaultStatusBarsInsetType(),
                    current.displayId,
                    current.id);
            if(!cleared){
                throw new IllegalStateException("交还物理屏前未能清除任务顶部状态栏占位 task=" + current.id);
            }
            topInsetTokens.remove(current.token);
        }
        tasks.moveRootToDisplay(current,0);
        current=find(task);
        if(current!=null&&current.displayId!=0)throw new IllegalStateException("系统未交还应用任务");
    }
    private LiveTaskCompat.Root find(TaskHandoff.Task expected)throws Exception{
        for(LiveTaskCompat.Root task:tasks.roots())if(task.id==expected.id&&Objects.equals(task.token,expected.token))return task;
        return null;
    }
    @Override public void restoreBehind(List<TaskHandoff.Task> tasks)throws Exception{
        try{restoreBatch(tasks);}
        catch(Exception batchFailure){
            // A disappearing task/vendor transaction failure must not leave its peers hidden.
            for(TaskHandoff.Task task:tasks)try{restoreBatch(Collections.singletonList(task));}
            catch(Exception retryFailure){
                try{apply(Collections.singletonList(task),false,false);}
                catch(Exception visibilityFailure){batchFailure.addSuppressed(visibilityFailure);}
                batchFailure.addSuppressed(retryFailure);
            }
            throw batchFailure;
        }
    }
    private void restoreBatch(List<TaskHandoff.Task> tasks)throws Exception{
        // Order behind the host while still hidden first, then restore visibility so
        // wallpaper-backed hosts never flash the returning task on display 0.
        apply(tasks,true,true);
        apply(tasks,false,true);
    }
    private void apply(List<TaskHandoff.Task> tasks,boolean hidden,boolean behind)throws Exception{
        Object transaction=transactions.create();
        for(TaskHandoff.Task task:tasks){
            if(behind)transactions.putBehind(transaction,task.token);
            transactions.setHidden(transaction,task.token,hidden);
            // Keep the departing task unable to reclaim input during reparenting. An area-only
            // restriction is lost as soon as the task moves out, which can resurrect fallback IME.
            // Restore focusability together with background order and visibility, even on failure.
            if(hidden&&focusedTokens.contains(task.token))pausedInput.add(task.token);
            if(pausedInput.contains(task.token))transactions.setFocusableIfSupported(transaction,task.token,!hidden);
        }
        transactions.apply(transaction);
        Log.i("WorkbenchLive","HANDOFF "+(hidden?"hide":behind?"behind-and-show":"show")+" tasks="+tasks.size());
    }
}
