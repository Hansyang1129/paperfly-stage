package cn.paperfly.workbench;

import android.annotation.SuppressLint;

import java.lang.reflect.Method;

/** WindowOrganizer operations used to pause and hand off service-owned tasks. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LiveTaskTransaction {
    private final Class<?> transactionType;
    private final Object organizer;
    private final Method hidden, focusable, reorder, windowingMode, apply;

    LiveTaskTransaction() throws ReflectiveOperationException {
        Class<?> tokenType = Class.forName("android.window.WindowContainerToken");
        transactionType = Class.forName("android.window.WindowContainerTransaction");
        Class<?> organizerType = Class.forName("android.window.WindowOrganizer");
        organizer = organizerType.getConstructor().newInstance();
        hidden = transactionType.getMethod("setHidden", tokenType, boolean.class);
        focusable = optionalMethod("setFocusable", tokenType, boolean.class);
        reorder = optionalMethod("reorder", tokenType, boolean.class);
        windowingMode = optionalMethod("setWindowingMode", tokenType, int.class);
        apply = organizerType.getMethod("applyTransaction", transactionType);
    }

    private Method optionalMethod(String name, Class<?>... parameterTypes) {
        try {
            return transactionType.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException unavailable) {
            return null;
        }
    }

    Object create() throws ReflectiveOperationException { return transactionType.getConstructor().newInstance(); }
    boolean canReorder() { return reorder != null; }

    void setHidden(Object transaction, Object token, boolean value) throws ReflectiveOperationException {
        hidden.invoke(transaction, token, value);
    }

    void setFocusableIfSupported(Object transaction, Object token, boolean value) throws ReflectiveOperationException {
        if (focusable != null) focusable.invoke(transaction, token, value);
    }

    void setWindowingModeIfSupported(Object transaction, Object token, int mode) throws ReflectiveOperationException {
        if (windowingMode != null) windowingMode.invoke(transaction, token, mode);
    }

    void putBehind(Object transaction, Object token) throws ReflectiveOperationException {
        reorder.invoke(transaction, token, false);
    }

    void apply(Object transaction) throws ReflectiveOperationException { apply.invoke(organizer, transaction); }

    void show(Object token, boolean withTransition) throws ReflectiveOperationException {
        Object transaction = create();
        setHidden(transaction, token, false);
        if (withTransition) {
            try {
                Class<?> windowManager = Class.forName("android.view.WindowManager");
                int transitionType = windowManager.getField(LiveCanvasPolicy.taskRevealTransitionField()).getInt(null);
                organizer.getClass().getMethod("startNewTransition", int.class, transactionType)
                        .invoke(organizer, transitionType, transaction);
                return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // A vendor rejection must never leave the task forced hidden.
                android.util.Log.w("WorkbenchLive", "Task reveal transition unavailable", unavailable);
            }
        }
        apply(transaction);
    }
}
