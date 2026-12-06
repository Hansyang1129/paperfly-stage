package cn.paperfly.workbench.activation;

final class ShizukuAccess {
    /** Official Shizuku first, then managers that implement the same client protocol. */
    static final String[] MANAGER_PACKAGES = {
            "moe.shizuku.privileged.api",
            "roro.stellar.manager", // Stellar, Shizuku API compatibility layer
    };

    private ShizukuAccess() {}

    /**
     * The Shizuku entry is shown for a known manager package, or for any manager that has already
     * delivered a live Shizuku binder, so compatible managers with unknown package names still work.
     */
    static boolean visible(boolean knownManagerInstalled, boolean binderAlive) {
        return knownManagerInstalled || binderAlive;
    }

    /**
     * When a live Binder is already present, the client protocol does not identify which manager
     * delivered it; even a single installed known manager may not be the active one (for example an
     * unknown compatible manager alongside official Shizuku), so prompt the user to confirm instead
     * of silently launching a guess.
     */
    static boolean shouldChooseManager(int launchableManagerCount, boolean liveBinder) {
        return launchableManagerCount > 1 || (liveBinder && launchableManagerCount > 0);
    }

    static boolean supported(int shizukuVersion, int uid, int androidSdk, boolean primaryUser) {
        return primaryUser && shizukuVersion >= 13
                && (uid == 2000 && androidSdk >= 30 || uid == 0 && androidSdk >= 34);
    }
}
