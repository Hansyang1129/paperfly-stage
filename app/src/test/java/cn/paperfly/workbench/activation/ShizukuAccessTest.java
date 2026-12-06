package cn.paperfly.workbench.activation;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ShizukuAccessTest {
    @Test public void supportsShellOnEveryAppSdkFromShizuku13() {
        assertTrue(ShizukuAccess.supported(13, 2000, 30, true));
        assertTrue(ShizukuAccess.supported(14, 2000, 37, true));
        assertFalse(ShizukuAccess.supported(12, 2000, 37, true));
        assertFalse(ShizukuAccess.supported(13, 2000, 29, true));
    }

    @Test public void rootRequiresAndroid14OrNewer() {
        assertFalse(ShizukuAccess.supported(13, 0, 33, true));
        assertTrue(ShizukuAccess.supported(13, 0, 34, true));
    }

    @Test public void secondaryUsersAndUnexpectedUidsAreIneligible() {
        assertFalse(ShizukuAccess.supported(13, 2000, 37, false));
        assertFalse(ShizukuAccess.supported(13, 0, 37, false));
        assertFalse(ShizukuAccess.supported(13, 1000, 37, true));
        assertFalse(ShizukuAccess.supported(13, 10001, 37, true));
    }

    @Test public void compatibleManagersAreVisibleByPackageOrLiveBinder() {
        assertTrue(ShizukuAccess.visible(true, false));
        assertTrue(ShizukuAccess.visible(false, true));
        assertFalse(ShizukuAccess.visible(false, false));
        assertTrue(java.util.Arrays.asList(ShizukuAccess.MANAGER_PACKAGES).contains("roro.stellar.manager"));
        assertTrue(ShizukuAccess.MANAGER_PACKAGES[0].equals("moe.shizuku.privileged.api"));
    }

    @Test public void managerChooserAvoidsGuessingWhenMultipleOrLiveBinderPresent() {
        assertFalse(ShizukuAccess.shouldChooseManager(0, false));
        assertFalse(ShizukuAccess.shouldChooseManager(1, false));
        assertTrue(ShizukuAccess.shouldChooseManager(2, false));
        // Live binder source is unknown to the client: do not silently launch official Shizuku
        // when an unknown compatible manager may be providing the active service.
        assertFalse(ShizukuAccess.shouldChooseManager(0, true));
        assertTrue(ShizukuAccess.shouldChooseManager(1, true));
        assertTrue(ShizukuAccess.shouldChooseManager(2, true));
    }
}
