package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Service-side lightweight {@code ITaskStackListener} that records runtime orientation changes
 * per task without polling. Listens to both {@code onActivityRequestedOrientationChanged} and
 * {@code onTaskRequestedOrientationChanged} when available on the host Android release.
 */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LiveTaskOrientationWatcher extends Binder {
    private static final String TAG = "WorkbenchLive";
    private static final String DESCRIPTOR = "android.app.ITaskStackListener";

    static final class Record {
        final int orientation;
        final long sequence;
        final boolean fromTaskLevel;

        Record(int orientation, long sequence, boolean fromTaskLevel) {
            this.orientation = orientation;
            this.sequence = sequence;
            this.fromTaskLevel = fromTaskLevel;
        }
    }

    private final Map<Integer, Record> taskOrientations = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private int txActivityOrientationChanged = -1;
    private int txTaskOrientationChanged = -1;
    private int txTaskRemoved = -1;
    private Object registeredManager;
    private Object registeredEndpoint;
    private boolean registrationAttempted;

    synchronized void ensureRegistered() {
        if (registeredEndpoint != null || registrationAttempted) return;
        registrationAttempted = true;
        try {
            Class<?> listenerType = Class.forName(DESCRIPTOR);
            Class<?> stubType = Class.forName(DESCRIPTOR + "$Stub");
            txActivityOrientationChanged = readTransactionCode(
                    stubType, "TRANSACTION_onActivityRequestedOrientationChanged");
            txTaskOrientationChanged = readTransactionCode(
                    stubType, "TRANSACTION_onTaskRequestedOrientationChanged");
            if (txActivityOrientationChanged <= 0 && txTaskOrientationChanged <= 0) {
                Log.w(TAG, "TaskStackListener orientation transaction unavailable");
                return;
            }
            txTaskRemoved = readTransactionCode(stubType, "TRANSACTION_onTaskRemoved");
            Object endpoint = stubType.getMethod("asInterface", IBinder.class).invoke(null, this);
            Object manager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            manager.getClass().getMethod("registerTaskStackListener", listenerType).invoke(manager, endpoint);
            registeredManager = manager;
            registeredEndpoint = endpoint;
            Log.i(TAG, "Registered TaskStackListener for runtime orientation changes"
                    + " (activityTx=" + txActivityOrientationChanged
                    + " taskTx=" + txTaskOrientationChanged + ")");
        } catch (Throwable error) {
            Log.w(TAG, "Unable to register TaskStackListener; falling back to manifest orientation", error);
        }
    }

    synchronized void unregister() {
        Object manager = registeredManager;
        Object endpoint = registeredEndpoint;
        registeredManager = null;
        registeredEndpoint = null;
        registrationAttempted = false;
        taskOrientations.clear();
        if (manager == null || endpoint == null) return;
        try {
            Class<?> listenerType = Class.forName(DESCRIPTOR);
            manager.getClass().getMethod("unregisterTaskStackListener", listenerType).invoke(manager, endpoint);
        } catch (Throwable ignored) {
        }
    }

    Record latest(int taskId) {
        return taskId >= 0 ? taskOrientations.get(taskId) : null;
    }

    void forget(int taskId) {
        if (taskId >= 0) taskOrientations.remove(taskId);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == INTERFACE_TRANSACTION) {
            if (reply != null) reply.writeString(DESCRIPTOR);
            return true;
        }
        if (code == txActivityOrientationChanged && txActivityOrientationChanged > 0) {
            data.enforceInterface(DESCRIPTOR);
            int taskId = data.readInt();
            int requestedOrientation = data.readInt();
            taskOrientations.put(taskId, new Record(requestedOrientation, sequence.incrementAndGet(), false));
            return true;
        }
        if (code == txTaskOrientationChanged && txTaskOrientationChanged > 0) {
            data.enforceInterface(DESCRIPTOR);
            int taskId = data.readInt();
            int requestedOrientation = data.readInt();
            taskOrientations.put(taskId, new Record(requestedOrientation, sequence.incrementAndGet(), true));
            return true;
        }
        if (code == txTaskRemoved && txTaskRemoved > 0) {
            data.enforceInterface(DESCRIPTOR);
            int taskId = data.readInt();
            taskOrientations.remove(taskId);
            return true;
        }
        if (code >= FIRST_CALL_TRANSACTION && code <= LAST_CALL_TRANSACTION) {
            // Ignore all other oneway ITaskStackListener callbacks cleanly.
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    private static int readTransactionCode(Class<?> stubType, String fieldName) {
        try {
            Field field = stubType.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.getInt(null);
        } catch (ReflectiveOperationException unavailable) {
            return -1;
        }
    }
}
