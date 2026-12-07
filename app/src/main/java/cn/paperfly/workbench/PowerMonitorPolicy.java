package cn.paperfly.workbench;

import java.util.Locale;

/**
 * Pure-Java battery power/temperature normalization, smoothing, formatting and sampling policy.
 * Kept free of Android dependencies so unit tests and architecture checks verify all edge cases.
 */
final class PowerMonitorPolicy {
    static final long INTERVAL_MS = 2000L;
    static final long NONE = -1L;

    /** BatteryManager.BATTERY_STATUS_* constants mirrored for pure-Java evaluation. */
    static final int STATUS_UNKNOWN = 1;
    static final int STATUS_CHARGING = 2;
    static final int STATUS_DISCHARGING = 3;
    static final int STATUS_NOT_CHARGING = 4;
    static final int STATUS_FULL = 5;

    private static final long IMPOSSIBLE_MILLIAMP_CURRENT = 25_000L;
    private static final long MICROAMP_HOUR_COUNTER_THRESHOLD = 50_000L;
    private static final int MIN_LEVEL_FOR_MILLI_COUNTER = 5;
    private static final int MIN_VOLTAGE_MV = 2500;
    private static final int MAX_VOLTAGE_MV = 16000;
    private static final double MAX_REASONABLE_WATTS = 250.0;
    private static final double WARM_TEMP_C = 39.0;
    private static final double HOT_TEMP_C = 43.0;
    private static final int SMOOTH_WINDOW = 3;

    enum ThermalLevel { NORMAL, WARM, HOT }
    enum PowerState { DISCHARGING, CHARGING, EXTERNAL_POWER, UNKNOWN }
    enum CurrentUnit { UNKNOWN, MICROAMPS, MILLIAMPS }

    static final class RawSample {
        final long currentRaw;
        final int voltageMv;
        final int temperatureDeciC;
        final int batteryStatus;
        final int plugged;
        final int levelPercent;
        final long chargeCounterRaw;

        RawSample(long currentRaw, int voltageMv, int temperatureDeciC,
                  int batteryStatus, int plugged, int levelPercent) {
            this(currentRaw, voltageMv, temperatureDeciC, batteryStatus, plugged, levelPercent, Long.MIN_VALUE);
        }

        RawSample(long currentRaw, int voltageMv, int temperatureDeciC,
                  int batteryStatus, int plugged, int levelPercent, long chargeCounterRaw) {
            this.currentRaw = currentRaw;
            this.voltageMv = voltageMv;
            this.temperatureDeciC = temperatureDeciC;
            this.batteryStatus = batteryStatus;
            this.plugged = plugged;
            this.levelPercent = levelPercent;
            this.chargeCounterRaw = chargeCounterRaw;
        }
    }

    static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                PowerState.UNKNOWN, ThermalLevel.NORMAL, -1);

        final double smoothedWatts;
        final double instantWatts;
        final double currentMa;
        final double voltageV;
        final double temperatureC;
        final PowerState powerState;
        final ThermalLevel thermalLevel;
        final int levelPercent;

        Snapshot(double smoothedWatts, double instantWatts, double currentMa, double voltageV,
                 double temperatureC, PowerState powerState, ThermalLevel thermalLevel, int levelPercent) {
            this.smoothedWatts = smoothedWatts;
            this.instantWatts = instantWatts;
            this.currentMa = currentMa;
            this.voltageV = voltageV;
            this.temperatureC = temperatureC;
            this.powerState = powerState;
            this.thermalLevel = thermalLevel;
            this.levelPercent = levelPercent;
        }

        boolean hasPower() { return !Double.isNaN(smoothedWatts); }
        boolean hasTemperature() { return !Double.isNaN(temperatureC); }
        boolean hasCurrentAndVoltage() { return !Double.isNaN(currentMa) && !Double.isNaN(voltageV); }
        boolean hasAnyMetric() { return hasPower() || hasTemperature(); }
    }

    private final double[] recentWatts = new double[SMOOTH_WINDOW];
    private int windowCount;
    private int windowCursor;
    private PowerState lastState = PowerState.UNKNOWN;
    private CurrentUnit detectedUnit = CurrentUnit.UNKNOWN;
    private Snapshot latest = Snapshot.EMPTY;

    void reset() {
        windowCount = 0;
        windowCursor = 0;
        lastState = PowerState.UNKNOWN;
        detectedUnit = CurrentUnit.UNKNOWN;
        latest = Snapshot.EMPTY;
    }

    Snapshot latest() {
        return latest;
    }

    Snapshot record(RawSample raw) {
        if (raw == null) return latest;
        PowerState state = classifyPowerState(raw.batteryStatus, raw.plugged);
        if (state != lastState) {
            windowCount = 0;
            windowCursor = 0;
            lastState = state;
        }
        CurrentUnit nextUnit = inferCurrentUnit(detectedUnit, raw.currentRaw, raw.chargeCounterRaw, raw.levelPercent);
        if (nextUnit != detectedUnit) {
            windowCount = 0;
            windowCursor = 0;
            detectedUnit = nextUnit;
        }
        double voltageV = normalizeVoltageV(raw.voltageMv);
        double currentMa = normalizeCurrentMa(raw.currentRaw, detectedUnit);
        double instantWatts = Double.NaN;
        if (!Double.isNaN(voltageV) && !Double.isNaN(currentMa)) {
            double watts = voltageV * (currentMa / 1000.0);
            if (watts > 0.0 && watts <= MAX_REASONABLE_WATTS) {
                instantWatts = watts;
            }
        }
        double smoothedWatts = Double.NaN;
        if (!Double.isNaN(instantWatts)) {
            recentWatts[windowCursor] = instantWatts;
            windowCursor = (windowCursor + 1) % SMOOTH_WINDOW;
            if (windowCount < SMOOTH_WINDOW) windowCount++;
            double sum = 0.0;
            for (int i = 0; i < windowCount; i++) sum += recentWatts[i];
            smoothedWatts = sum / windowCount;
        }
        double tempC = normalizeTemperatureC(raw.temperatureDeciC);
        ThermalLevel thermal = classifyThermal(tempC);
        int level = raw.levelPercent >= 0 && raw.levelPercent <= 100 ? raw.levelPercent : -1;
        latest = new Snapshot(smoothedWatts, instantWatts, currentMa, voltageV, tempC, state, thermal, level);
        return latest;
    }

    static boolean active(boolean menuShowing, boolean detailShowing, boolean overlayVisible,
                          boolean paused, boolean stopped, boolean ending) {
        return !paused && !stopped && !ending && (menuShowing || detailShowing || overlayVisible);
    }

    static long nextDelayMs(boolean active, boolean immediate) {
        if (!active) return NONE;
        return immediate ? 0L : INTERVAL_MS;
    }

    static PowerState classifyPowerState(int batteryStatus, int plugged) {
        if (plugged > 0) {
            if (batteryStatus == STATUS_CHARGING) return PowerState.CHARGING;
            if (batteryStatus == STATUS_FULL || batteryStatus == STATUS_NOT_CHARGING) {
                return PowerState.EXTERNAL_POWER;
            }
        }
        if (batteryStatus == STATUS_DISCHARGING || plugged == 0) {
            return PowerState.DISCHARGING;
        }
        return PowerState.UNKNOWN;
    }

    static double normalizeVoltageV(int voltageMv) {
        if (voltageMv <= 0) return Double.NaN;
        int mv = voltageMv < 100 ? voltageMv * 1000 : voltageMv;
        if (mv < MIN_VOLTAGE_MV || mv > MAX_VOLTAGE_MV) return Double.NaN;
        return mv / 1000.0;
    }

    /**
     * Infers HAL current unit across a session without mistaking low microamp readings (e.g. -5000 uA)
     * for milliamps. Standard Android API always reports microamps; milliamp scaling is enabled only
     * when {@code BATTERY_PROPERTY_CHARGE_COUNTER} independently confirms a milli-unit HAL (e.g. mAh
     * counter < 50,000 at >= 5% battery) and no microamp-magnitude current has been observed.
     */
    static CurrentUnit inferCurrentUnit(CurrentUnit previous, long currentRaw,
                                        long chargeCounterRaw, int levelPercent) {
        if (previous == CurrentUnit.MICROAMPS) return CurrentUnit.MICROAMPS;
        if (currentRaw != Long.MIN_VALUE && Math.abs((double) currentRaw) >= IMPOSSIBLE_MILLIAMP_CURRENT) {
            return CurrentUnit.MICROAMPS;
        }
        if (chargeCounterRaw != Long.MIN_VALUE && chargeCounterRaw >= MICROAMP_HOUR_COUNTER_THRESHOLD) {
            return CurrentUnit.MICROAMPS;
        }
        if (chargeCounterRaw > 0L && chargeCounterRaw < MICROAMP_HOUR_COUNTER_THRESHOLD
                && levelPercent >= MIN_LEVEL_FOR_MILLI_COUNTER) {
            return CurrentUnit.MILLIAMPS;
        }
        return previous == null ? CurrentUnit.UNKNOWN : previous;
    }

    /**
     * Normalizes standard Android {@code BATTERY_PROPERTY_CURRENT_NOW} (microamps) into positive milliamps.
     */
    static double normalizeCurrentMa(long currentRaw) {
        return normalizeCurrentMa(currentRaw, CurrentUnit.MICROAMPS);
    }

    static double normalizeCurrentMa(long currentRaw, CurrentUnit unit) {
        if (currentRaw == Long.MIN_VALUE || currentRaw == 0L) return Double.NaN;
        double abs = Math.abs((double) currentRaw);
        if (unit == CurrentUnit.MILLIAMPS && abs < IMPOSSIBLE_MILLIAMP_CURRENT) {
            return abs;
        }
        return abs / 1000.0;
    }

    static double normalizeTemperatureC(int temperatureDeciC) {
        if (temperatureDeciC <= -500 || temperatureDeciC >= 1500) return Double.NaN;
        return temperatureDeciC / 10.0;
    }

    static ThermalLevel classifyThermal(double temperatureC) {
        if (Double.isNaN(temperatureC)) return ThermalLevel.NORMAL;
        if (temperatureC >= HOT_TEMP_C) return ThermalLevel.HOT;
        if (temperatureC >= WARM_TEMP_C) return ThermalLevel.WARM;
        return ThermalLevel.NORMAL;
    }

    static String formatWattsCompact(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasPower()) return null;
        String value = String.format(Locale.ROOT, "%.1fW", snapshot.smoothedWatts);
        if (snapshot.powerState == PowerState.CHARGING) return "+" + value;
        return value;
    }

    static String formatTempCompact(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasTemperature()) return null;
        return String.format(Locale.ROOT, "%.1f℃", snapshot.temperatureC);
    }

    /** Compact text for the floating overlay badge and stage menu header chip. */
    static String compactSummary(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasAnyMetric()) return null;
        String power = formatWattsCompact(snapshot);
        String temp = formatTempCompact(snapshot);
        if (power != null && temp != null) return power + " · " + temp;
        return power != null ? power : temp;
    }

    static String overlayLabel(Snapshot snapshot) {
        String summary = compactSummary(snapshot);
        return summary != null ? summary : "采样中";
    }

    static String detailPowerValue(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasPower()) return "暂不可用";
        String watts = String.format(Locale.ROOT, "%.1f W", snapshot.smoothedWatts);
        switch (snapshot.powerState) {
            case CHARGING:
                return "+" + watts + "（充电中）";
            case EXTERNAL_POWER:
                return watts + "（外接供电）";
            case DISCHARGING:
                return watts + "（放电）";
            default:
                return watts;
        }
    }

    static String detailTemperatureValue(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasTemperature()) return "暂不可用";
        String base = String.format(Locale.ROOT, "%.1f ℃", snapshot.temperatureC);
        switch (snapshot.thermalLevel) {
            case HOT:
                return base + " · 偏高";
            case WARM:
                return base + " · 偏热";
            default:
                return base;
        }
    }

    static String detailElectricalValue(Snapshot snapshot) {
        if (snapshot == null || !snapshot.hasCurrentAndVoltage()) return "暂不可用";
        return String.format(Locale.ROOT, "%d mA · %.2f V", Math.round(snapshot.currentMa), snapshot.voltageV);
    }
}
