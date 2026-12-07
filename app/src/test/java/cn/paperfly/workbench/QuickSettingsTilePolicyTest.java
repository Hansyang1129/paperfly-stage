package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class QuickSettingsTilePolicyTest {
    @Test
    public void directRequestRequiresAndroid13() {
        assertFalse(QuickSettingsTilePolicy.supportsDirectRequest(30));
        assertFalse(QuickSettingsTilePolicy.supportsDirectRequest(31));
        assertFalse(QuickSettingsTilePolicy.supportsDirectRequest(32));
        assertTrue(QuickSettingsTilePolicy.supportsDirectRequest(33));
        assertTrue(QuickSettingsTilePolicy.supportsDirectRequest(34));
        assertTrue(QuickSettingsTilePolicy.supportsDirectRequest(37));
    }

    @Test
    public void classifiesStandardAndErrorResults() {
        assertEquals(QuickSettingsTilePolicy.Outcome.ADDED,
                QuickSettingsTilePolicy.classifyResult(QuickSettingsTilePolicy.RESULT_TILE_ADDED));
        assertEquals(QuickSettingsTilePolicy.Outcome.ALREADY_ADDED,
                QuickSettingsTilePolicy.classifyResult(QuickSettingsTilePolicy.RESULT_TILE_ALREADY_ADDED));
        assertEquals(QuickSettingsTilePolicy.Outcome.DENIED,
                QuickSettingsTilePolicy.classifyResult(QuickSettingsTilePolicy.RESULT_TILE_NOT_ADDED));
        assertEquals(QuickSettingsTilePolicy.Outcome.FAILED,
                QuickSettingsTilePolicy.classifyResult(1000));
        assertEquals(QuickSettingsTilePolicy.Outcome.FAILED,
                QuickSettingsTilePolicy.classifyResult(-1));
    }

    @Test
    public void providesClearMessagesForEveryOutcomeAndFallback() {
        assertTrue(QuickSettingsTilePolicy.messageForResult(QuickSettingsTilePolicy.RESULT_TILE_ADDED).contains("已添加"));
        assertTrue(QuickSettingsTilePolicy.messageForResult(QuickSettingsTilePolicy.RESULT_TILE_ALREADY_ADDED).contains("已有"));
        assertTrue(QuickSettingsTilePolicy.messageForResult(QuickSettingsTilePolicy.RESULT_TILE_NOT_ADDED).contains("已取消"));
        assertTrue(QuickSettingsTilePolicy.messageForResult(1005).contains("下拉控制中心"));
        assertTrue(QuickSettingsTilePolicy.messageFor(null).contains("下拉控制中心"));
    }

    @Test
    public void adaptsSubtitleAndManualGuideByApiLevel() {
        assertTrue(QuickSettingsTilePolicy.subtitle(33).contains("一键添加"));
        assertTrue(QuickSettingsTilePolicy.subtitle(32).contains("下拉控制中心"));
        assertTrue(QuickSettingsTilePolicy.manualGuide().contains("纸飞工作台"));
        assertTrue(QuickSettingsTilePolicy.manualGuide().contains("编辑"));
    }
}
