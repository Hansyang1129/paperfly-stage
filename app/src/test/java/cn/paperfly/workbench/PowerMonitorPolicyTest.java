package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PowerMonitorPolicyTest {
    @Test public void normalizesMicroampsAndMilliUnitHalIntoDischargingPowerAndTemperature() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        // Standard Android: -1,200,000 uA at 4,000 mV = 4.8 W, 37.5 C
        PowerMonitorPolicy.Snapshot micro = policy.record(new PowerMonitorPolicy.RawSample(
                -1_200_000L, 4000, 375, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 82, 7_730_000L));
        assertTrue(micro.hasPower());
        assertEquals(4.8, micro.smoothedWatts, 0.01);
        assertEquals(1200.0, micro.currentMa, 0.1);
        assertEquals(4.0, micro.voltageV, 0.001);
        assertEquals(37.5, micro.temperatureC, 0.01);
        assertEquals(PowerMonitorPolicy.PowerState.DISCHARGING, micro.powerState);
        assertEquals(PowerMonitorPolicy.ThermalLevel.NORMAL, micro.thermalLevel);
        assertEquals("4.8W · 37.5℃", PowerMonitorPolicy.compactSummary(micro));
        assertEquals("4.8 W（放电）", PowerMonitorPolicy.detailPowerValue(micro));
        assertEquals("37.5 ℃", PowerMonitorPolicy.detailTemperatureValue(micro));
        assertEquals("1200 mA · 4.00 V", PowerMonitorPolicy.detailElectricalValue(micro));

        // Second standard microamp sample: -1,000,000 uA at 4,000 mV = 4.0 W; smoothed with 4.8 W -> 4.4 W
        PowerMonitorPolicy.Snapshot second = policy.record(new PowerMonitorPolicy.RawSample(
                -1_000_000L, 4000, 395, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 81, 7_720_000L));
        assertEquals(4.4, second.smoothedWatts, 0.01);
        assertEquals(PowerMonitorPolicy.ThermalLevel.WARM, second.thermalLevel);
        assertEquals("4.4W · 39.5℃", PowerMonitorPolicy.compactSummary(second));
        assertEquals("39.5 ℃ · 偏热", PowerMonitorPolicy.detailTemperatureValue(second));

        // Separate session on an OEM HAL proven to report milli-units via mAh charge counter (e.g. 2677 mAh at 27%).
        PowerMonitorPolicy milliHal = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot milli = milliHal.record(new PowerMonitorPolicy.RawSample(
                -800L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(800.0, milli.currentMa, 0.1);
        assertEquals(3.2, milli.smoothedWatts, 0.01);

        // If a microamp-magnitude current ever arrives on that session (e.g. mixed HAL: mAh counter + uA current),
        // lock to microamps permanently and reset smoothing window immediately so prior milli-unit estimate is cleared.
        PowerMonitorPolicy.Snapshot switched = milliHal.record(new PowerMonitorPolicy.RawSample(
                -500_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(500.0, switched.currentMa, 0.1);
        assertEquals(2.0, switched.smoothedWatts, 0.01);
        PowerMonitorPolicy.Snapshot lowAfterLock = milliHal.record(new PowerMonitorPolicy.RawSample(
                -5_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(5.0, lowAfterLock.currentMa, 0.01);
    }

    @Test public void keepsLowMicroampCurrentsInMicroampsWithoutThousandfoldError() {
        assertEquals(5.0, PowerMonitorPolicy.normalizeCurrentMa(-5_000L), 0.001);
        assertEquals(10.0, PowerMonitorPolicy.normalizeCurrentMa(-10_000L), 0.001);
        assertEquals(1200.0, PowerMonitorPolicy.normalizeCurrentMa(-1_200_000L), 0.001);

        // Even with unknown charge counter, standard Android path treats -5000 uA as 5 mA (0.02 W at 4 V).
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot trickle = policy.record(new PowerMonitorPolicy.RawSample(
                -5_000L, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 99));
        assertEquals(5.0, trickle.currentMa, 0.001);
        assertEquals(0.02, trickle.instantWatts, 0.001);
        assertEquals("0.0W · 31.0℃", PowerMonitorPolicy.compactSummary(trickle));

        // Proven uAh HAL (e.g. OPPO 7,730,000 uAh) with 7,000 uA trickle stays 7 mA, never 7000 mA.
        PowerMonitorPolicy oppo = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot fullTrickle = oppo.record(new PowerMonitorPolicy.RawSample(
                7_000L, 4458, 253, PowerMonitorPolicy.STATUS_FULL, 2, 100, 7_730_000L));
        assertEquals(7.0, fullTrickle.currentMa, 0.001);
        assertTrue(fullTrickle.instantWatts < 0.1);
    }

    @Test public void resetsSmoothingWindowWhenSwitchingBetweenDischargingAndCharging() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        policy.record(new PowerMonitorPolicy.RawSample(
                -1_000_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 60));
        PowerMonitorPolicy.Snapshot charging = policy.record(new PowerMonitorPolicy.RawSample(
                3_000_000L, 4400, 432, PowerMonitorPolicy.STATUS_CHARGING, 1, 61));
        assertEquals(13.2, charging.smoothedWatts, 0.01);
        assertEquals(PowerMonitorPolicy.PowerState.CHARGING, charging.powerState);
        assertEquals(PowerMonitorPolicy.ThermalLevel.HOT, charging.thermalLevel);
        assertEquals("+13.2W · 43.2℃", PowerMonitorPolicy.compactSummary(charging));
        assertEquals("+13.2 W（充电中）", PowerMonitorPolicy.detailPowerValue(charging));
        assertEquals("43.2 ℃ · 偏高", PowerMonitorPolicy.detailTemperatureValue(charging));
    }

    @Test public void degradesGracefullyToTemperatureOnlyWhenCurrentUnavailable() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot tempOnly = policy.record(new PowerMonitorPolicy.RawSample(
                Long.MIN_VALUE, 4000, 368, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 75));
        assertFalse(tempOnly.hasPower());
        assertTrue(tempOnly.hasTemperature());
        assertEquals("36.8℃", PowerMonitorPolicy.compactSummary(tempOnly));
        assertEquals("36.8℃", PowerMonitorPolicy.overlayLabel(tempOnly));
        assertEquals("暂不可用", PowerMonitorPolicy.detailPowerValue(tempOnly));
        assertEquals("暂不可用", PowerMonitorPolicy.detailElectricalValue(tempOnly));

        PowerMonitorPolicy.Snapshot nothing = policy.record(new PowerMonitorPolicy.RawSample(
                0L, -1, Integer.MIN_VALUE, PowerMonitorPolicy.STATUS_UNKNOWN, 0, -1));
        assertFalse(nothing.hasAnyMetric());
        assertNull(PowerMonitorPolicy.compactSummary(nothing));
        assertEquals("采样中", PowerMonitorPolicy.overlayLabel(nothing));
    }

    @Test public void samplingPolicyRunsOnlyWhenVisibleAndForeground() {
        assertFalse(PowerMonitorPolicy.active(false, false, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(true, false, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(false, true, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(false, false, true, false, false, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, true, false, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, false, true, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, false, false, true));

        assertEquals(PowerMonitorPolicy.NONE, PowerMonitorPolicy.nextDelayMs(false, true));
        assertEquals(0L, PowerMonitorPolicy.nextDelayMs(true, true));
        assertEquals(PowerMonitorPolicy.INTERVAL_MS, PowerMonitorPolicy.nextDelayMs(true, false));
    }
}
