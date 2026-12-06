package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Shell-side view of Android 11 stacks and Android 12+ root tasks. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LiveTaskCompat {
    private final Object manager;
    private final boolean legacy;

    static LiveTaskCompat connect() throws ReflectiveOperationException {
        Object manager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        return new LiveTaskCompat(manager, Build.VERSION.SDK_INT);
    }

    LiveTaskCompat(Object manager, int sdk) {
        this.manager = manager;
        legacy = sdk == Build.VERSION_CODES.R;
    }

    Object manager() { return manager; }

    List<Root> roots() throws ReflectiveOperationException { return roots(false); }

    List<Root> roots(boolean includeFocus) throws ReflectiveOperationException {
        List<?> infos = (List<?>) method(legacy ? "getAllStackInfos" : "getAllRootTaskInfos").invoke(manager);
        Root focused = legacy && includeFocus ? focusedRoot() : null;
        List<Root> result = new ArrayList<>(infos.size());
        for (Object info : infos) result.add(read(info, focused, false));
        return result;
    }

    List<Root> rootsOnDisplay(int displayId) throws ReflectiveOperationException {
        if (legacy) {
            List<Root> result = new ArrayList<>();
            for (Root root : roots()) if (root.displayId == displayId) result.add(root);
            return result;
        }
        List<?> infos = (List<?>) method("getAllRootTaskInfosOnDisplay", int.class).invoke(manager, displayId);
        List<Root> result = new ArrayList<>(infos.size());
        for (Object info : infos) result.add(read(info, null, false));
        return result;
    }

    Root focusedRoot() throws ReflectiveOperationException {
        Object info = method(legacy ? "getFocusedStackInfo" : "getFocusedRootTaskInfo").invoke(manager);
        return info == null ? null : read(info, null, true);
    }

    void moveRootToDisplay(Root root, int displayId) throws ReflectiveOperationException {
        method(legacy ? "moveStackToDisplay" : "moveRootTaskToDisplay", int.class, int.class)
                .invoke(manager, root.id, displayId);
    }

    void focusDisplay(int displayId, int hostTask, int ownerUser) throws ReflectiveOperationException {
        Method focusTop;
        try {
            focusTop = method("focusTopTask", int.class);
        } catch (NoSuchMethodException unavailable) {
            // Android 11–13 can focus a specific stack/root. Use only the verified host
            // on display 0, or a visible task belonging to the owner of our display.
            for (Root root : roots()) {
                if (root.displayId != displayId || root.userId != ownerUser || !root.visible || root.topActivity == null)
                    continue;
                if (displayId == 0 && root.id != hostTask) continue;
                method(legacy ? "setFocusedStack" : "setFocusedRootTask", int.class).invoke(manager, root.id);
                return;
            }
            return;
        }
        focusTop.invoke(manager, displayId);
    }

    private Method method(String name, Class<?>... parameters) throws NoSuchMethodException {
        return manager.getClass().getMethod(name, parameters);
    }

    private Root read(Object info, Root focused, boolean readingFocused) throws ReflectiveOperationException {
        Class<?> type = info.getClass();
        int id = type.getField(legacy ? "stackId" : "taskId").getInt(info);
        int displayId = type.getField("displayId").getInt(info);
        int userId = type.getField("userId").getInt(info);
        int[] children = (int[]) type.getField(legacy ? "taskIds" : "childTaskIds").get(info);
        ComponentName base;
        if (legacy) {
            String[] names = (String[]) type.getField("taskNames").get(info);
            base = children != null && children.length == 1 && names != null && names.length == 1
                    && names[0] != null ? ComponentName.unflattenFromString(names[0]) : null;
            int[] users = (int[]) type.getField("taskUserIds").get(info);
            userId = legacyOwner(children, users);
        } else {
            base = (ComponentName) type.getField("baseActivity").get(info);
        }
        Object token = type.getField(legacy ? "stackToken" : "token").get(info);
        boolean isFocused = legacy ? readingFocused || focused != null && focused.id == id
                && focused.displayId == displayId && token != null && token.equals(focused.token)
                : type.getField("isFocused").getBoolean(info);
        return new Root(id, displayId, userId, type.getField("visible").getBoolean(info), isFocused,
                (ComponentName) type.getField("topActivity").get(info), base, token, children,
                type.getField("configuration").get(info), info);
    }

    private static int legacyOwner(int[] children, int[] users) {
        // StackInfo.userId is the foreground profile, not the owner of each leaf task.
        if (children == null || users == null || users.length == 0 || children.length != users.length) return -1;
        int owner = users[0];
        for (int user : users) if (user != owner) return -1;
        return owner;
    }

    static final class Root {
        final int id, displayId, userId;
        final boolean visible, focused;
        final ComponentName topActivity, baseActivity;
        final Object token;
        private final int[] children;
        private final Object configuration;
        private final Object taskInfo;

        private Root(int id, int displayId, int userId, boolean visible, boolean focused,
                     ComponentName topActivity, ComponentName baseActivity, Object token,
                     int[] children, Object configuration, Object taskInfo) {
            this.id = id;
            this.displayId = displayId;
            this.userId = userId;
            this.visible = visible;
            this.focused = focused;
            this.topActivity = topActivity;
            this.baseActivity = baseActivity;
            this.token = token;
            this.children = children == null ? null : children.clone();
            this.configuration = configuration;
            this.taskInfo = taskInfo;
        }

        Object taskInfo() { return taskInfo; }

        int[] children() { return children == null ? null : children.clone(); }

        private Object windowConfiguration() throws ReflectiveOperationException {
            return configuration.getClass().getField("windowConfiguration").get(configuration);
        }

        int activityType() throws ReflectiveOperationException {
            Object window = windowConfiguration();
            return (int) window.getClass().getMethod("getActivityType").invoke(window);
        }

        int windowingMode() throws ReflectiveOperationException {
            Object window = windowConfiguration();
            return (int) window.getClass().getMethod("getWindowingMode").invoke(window);
        }

        String windowingModeName() {
            try {
                Object window = windowConfiguration();
                int mode = (int) window.getClass().getMethod("getWindowingMode").invoke(window);
                Object name = window.getClass()
                        .getMethod("windowingModeToString", int.class)
                        .invoke(null, mode);
                return name instanceof String ? (String) name : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        Rect bounds() throws ReflectiveOperationException {
            Object window = windowConfiguration();
            return new Rect((Rect) window.getClass().getMethod("getBounds").invoke(window));
        }
    }
}
