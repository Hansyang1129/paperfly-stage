package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.UUID;

/** Loaded from the installed APK by an authorized ADB shell or Root manager. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
public final class StandaloneServer {
    private static final String APP = "cn.paperfly.workbench";
    private static final String ROOT_TAG = "WorkbenchRoot";
    private static final long ROOT_ATTACH_LIMIT_MS = 35000;
    public static void main(String[] args) {
        int uid = android.os.Process.myUid();
        boolean root = uid == 0;
        try {
            if (uid != 2000 && !root) throw new SecurityException("Start this helper from an authorized session");
            if (root && (Build.VERSION.SDK_INT < 34 || args.length != 1))
                throw new SecurityException("Root helper requires Android 14 and an in-app activation request");
            String request = root ? UUID.fromString(args[0]).toString() : null;
            long rootDeadline = SystemClock.elapsedRealtime() + ROOT_ATTACH_LIMIT_MS;
            // Leave the bootstrap shell's session before starting the helper's worker threads.
            try { android.system.Os.setsid(); }
            catch(android.system.ErrnoException alreadyLeader) { System.out.println("Session detach: "+alreadyLeader.errno); }
            android.os.Process.class.getMethod("setArgV0", String.class)
                    .invoke(null, root ? "paperfly_workbench_root" : "paperfly_workbench_server");
            Looper.prepareMainLooper();
            Context context = PrivilegedServiceContext.create(true);
            if (!root) ServerValidation.attach(context);
            PackageInfo initial = context.getPackageManager().getPackageInfo(APP, 0);
            ApplicationInfo info = initial.applicationInfo;
            WorkbenchService service = new WorkbenchService(info.uid, context, !root);
            service.recoverLocal();
            String started = "OpenWorkbench " + BuildConfig.VERSION_NAME + " helper UID=" + uid;
            if (root) Log.i(ROOT_TAG, started); else System.out.println(started);
            Runtime.getRuntime().addShutdownHook(new Thread(service::cleanupLocal));
            new Thread(() -> watch(context, service, info.uid, initial.lastUpdateTime, uid, request, rootDeadline),
                    "workbench-client-watch").start();
            Looper.loop();
        } catch (Throwable error) {
            if (root) Log.e(ROOT_TAG, "Root helper startup failed", error); else error.printStackTrace();
            System.exit(1);
        }
    }

    private static void watch(Context context, WorkbenchService service, int ownerUid, long installedAt,
                              int uid, String request, long rootDeadline) {
        int deliveredPid = -1;
        StandaloneWatchPolicy policy = new StandaloneWatchPolicy();
        java.lang.reflect.Method getPidsMethod = null;
        android.os.PowerManager powerManager = context.getSystemService(android.os.PowerManager.class);
        while (true) {
            if (request != null && SystemClock.elapsedRealtime() >= rootDeadline) System.exit(0);
            long delayMs;
            try {
                PackageInfo pkg = context.getPackageManager().getPackageInfo(APP, 0);
                if (pkg.getLongVersionCode() != BuildConfig.VERSION_CODE || pkg.applicationInfo.uid != ownerUid
                        || pkg.lastUpdateTime != installedAt) {
                    service.cleanupLocal();
                    System.out.println("APK updated; activation is required for the new version.");
                    System.exit(0);
                }
                int pid;
                if (deliveredPid >= 0 && isOwnerProcessAlive(deliveredPid, ownerUid)) {
                    pid = deliveredPid;
                } else {
                    if (getPidsMethod == null) {
                        getPidsMethod = android.os.Process.class.getMethod("getPidsForCommands", String[].class);
                    }
                    int[] pids = (int[]) getPidsMethod.invoke(null, (Object) new String[]{APP});
                    pid = resolveOwnerPid(pids, ownerUid);
                }
                if (pid < 0) {
                    if (deliveredPid >= 0) service.cleanupLocal();
                    deliveredPid = -1;
                } else if (pid != deliveredPid && (pkg.applicationInfo.flags & ApplicationInfo.FLAG_STOPPED) == 0) {
                    Bundle extras = new Bundle();
                    extras.putInt("version", BuildConfig.VERSION_CODE);
                    extras.putBinder("service", service.asBinder());
                    if (request != null) extras.putString("root_request", request);
                    Bundle response = deliver(extras, uid, ownerUid / 100000);
                    if (response != null && response.getBoolean("attached")) {
                        deliveredPid = pid;
                        request = null;
                        if (uid == 0) Log.i(ROOT_TAG, "Attached to app process " + pid);
                        else System.out.println("Attached to app process " + pid);
                    } else if (response != null && response.getBoolean("in_use")) {
                        System.out.println("Another workbench helper is already attached.");
                        System.exit(0);
                    } else if (request != null && response != null && !response.getBoolean("pending")) {
                        System.exit(0);
                    }
                }
                boolean interactive = true;
                if (powerManager != null) {
                    try { interactive = powerManager.isInteractive(); } catch (RuntimeException ignored) {}
                }
                delayMs = policy.onSuccess(pid >= 0 && pid == deliveredPid, interactive);
            } catch (PackageManager.NameNotFoundException removed) {
                System.exit(0);
                return;
            } catch (Throwable error) {
                delayMs = policy.onFailure();
                if (policy.shouldLogFailure(android.os.SystemClock.elapsedRealtime())) {
                    if (uid == 0) Log.w(ROOT_TAG, "Waiting for app", error);
                    else System.err.println("Waiting for app: " + error.getClass().getSimpleName() + ": " + error.getMessage());
                }
            }
            if (request != null) delayMs = Math.min(delayMs, Math.max(1, rootDeadline - SystemClock.elapsedRealtime()));
            try { Thread.sleep(delayMs); }
            catch (InterruptedException stopped) { return; }
        }
    }

    private static boolean isOwnerProcessAlive(int pid, int ownerUid) {
        try {
            if (android.system.Os.stat("/proc/" + pid).st_uid != ownerUid) return false;
            try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/" + pid + "/cmdline")) {
                byte[] buf = new byte[APP.length() + 1];
                int read = in.read(buf);
                if (read < APP.length()) return false;
                for (int i = 0; i < APP.length(); i++) {
                    if (buf[i] != APP.charAt(i)) return false;
                }
                return read == APP.length() || buf[APP.length()] == 0;
            }
        } catch (android.system.ErrnoException | java.io.IOException ignored) {
            return false;
        }
    }

    private static int resolveOwnerPid(int[] pids, int ownerUid) {
        if (pids == null || pids.length == 0) return -1;
        if (pids.length == 1) return pids[0];
        int match = -1;
        for (int candidate : pids) {
            try {
                if (android.system.Os.stat("/proc/" + candidate).st_uid == ownerUid) {
                    if (match >= 0) return -1;
                    match = candidate;
                }
            } catch (android.system.ErrnoException ignored) { }
        }
        return match;
    }

    /** Same external-provider acquisition as Android's shell `content` command. */
    private static Bundle deliver(Bundle extras, int uid, int user) throws Exception {
        String authority = APP + ".bridge";
        Object manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        android.os.IBinder token = new android.os.Binder();
        Object holder = manager.getClass().getMethod("getContentProviderExternal", String.class,
                int.class, android.os.IBinder.class, String.class)
                .invoke(manager, authority, user, token, "workbench-activation");
        if (holder == null) return null;
        try {
            Object provider = holder.getClass().getField("provider").get(holder);
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                // Match the system content command's attribution for privileged callers.
                android.content.AttributionSource source = new android.content.AttributionSource.Builder(uid)
                        .setPackageName(uid == 0 ? "root" : "com.android.shell").build();
                return (Bundle) provider.getClass().getMethod("call", android.content.AttributionSource.class,
                        String.class, String.class, String.class, Bundle.class)
                        .invoke(provider, source, authority, "attach", null, extras);
            }
            return (Bundle) provider.getClass().getMethod("call", String.class, String.class,
                    String.class, String.class, String.class, Bundle.class)
                    .invoke(provider, "com.android.shell", null, authority, "attach", null, extras);
        } finally {
            manager.getClass().getMethod("removeContentProviderExternalAsUser", String.class,
                    android.os.IBinder.class, int.class).invoke(manager, authority, token, user);
        }
    }
}
