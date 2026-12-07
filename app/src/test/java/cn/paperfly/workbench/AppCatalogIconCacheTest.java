package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppCatalogIconCacheTest {
    @Test public void iconCacheBudgetClampsBetween8MbAnd24Mb() {
        assertEquals(8 * 1024, AppCatalog.iconCacheBudgetKb(64L * 1024 * 1024));
        assertEquals(16 * 1024, AppCatalog.iconCacheBudgetKb(256L * 1024 * 1024));
        assertEquals(24 * 1024, AppCatalog.iconCacheBudgetKb(1024L * 1024 * 1024));
        assertEquals(8 * 1024, AppCatalog.iconCacheBudgetKb(0L));
    }

    @Test public void targetIconSizeScalesWithDensityAndClamps() {
        assertEquals(48, AppCatalog.targetIconSizePx(0f));
        assertEquals(48, AppCatalog.targetIconSizePx(1.0f));
        assertEquals(96, AppCatalog.targetIconSizePx(2.0f));
        assertEquals(126, AppCatalog.targetIconSizePx(2.625f));
        assertEquals(144, AppCatalog.targetIconSizePx(3.0f));
        assertEquals(192, AppCatalog.targetIconSizePx(4.5f));
    }

    @Test public void keyMatchesPackageIsolatesExactPackageAcrossUsers() {
        assertTrue(AppCatalog.keyMatchesPackage("0:com.example.app/.MainActivity", "com.example.app"));
        assertTrue(AppCatalog.keyMatchesPackage("999:com.example.app/com.example.app.Launcher", "com.example.app"));
        assertFalse(AppCatalog.keyMatchesPackage("0:com.example.app.pro/.MainActivity", "com.example.app"));
        assertFalse(AppCatalog.keyMatchesPackage("0:com.other/.MainActivity", "com.example.app"));
        assertFalse(AppCatalog.keyMatchesPackage("", "com.example.app"));
        assertFalse(AppCatalog.keyMatchesPackage(null, "com.example.app"));
        assertFalse(AppCatalog.keyMatchesPackage("0:com.example.app/.MainActivity", ""));
    }

    @Test public void pickerIconCornerRadiusTracksIconSize() {
        assertEquals(0f, AppPanelGeometry.iconCornerRadiusPx(0, 100), 0.001f);
        assertEquals(0f, AppPanelGeometry.iconCornerRadiusPx(100, -1), 0.001f);
        assertEquals(22.5f, AppPanelGeometry.iconCornerRadiusPx(100, 100), 0.001f);
        assertEquals(22.5f, AppPanelGeometry.iconCornerRadiusPx(100, 120), 0.001f);
    }

    @Test public void iconRebindRefreshesSameComponentAfterPackageInvalidation() {
        // Same component & same version in READY/MISSING state skips redundant rebind.
        assertTrue(AppCatalog.shouldSkipIconRebind(false, true, AppCatalog.IconState.READY, 3, 3));
        assertTrue(AppCatalog.shouldSkipIconRebind(false, true, AppCatalog.IconState.MISSING, 3, 3));
        // Still loading, different key, or forced rebind must not skip.
        assertFalse(AppCatalog.shouldSkipIconRebind(false, true, AppCatalog.IconState.LOADING, 3, 3));
        assertFalse(AppCatalog.shouldSkipIconRebind(false, false, AppCatalog.IconState.READY, 3, 3));
        assertFalse(AppCatalog.shouldSkipIconRebind(true, true, AppCatalog.IconState.READY, 3, 3));
        // After invalidatePackage bumps iconVersion (3 -> 4), same component MUST rebind!
        assertFalse(AppCatalog.shouldSkipIconRebind(false, true, AppCatalog.IconState.READY, 3, 4));
        assertFalse(AppCatalog.shouldSkipIconRebind(false, true, AppCatalog.IconState.MISSING, 3, 4));
    }
}
