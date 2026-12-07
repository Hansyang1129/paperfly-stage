package cn.paperfly.workbench;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/**
 * App-layer read-only battery power and temperature sampler using public Android APIs.
 * Intended to run on a background executor so sticky-intent IPC never touches the UI thread.
 */
final class PowerSampler {
    private PowerSampler() {}

    static PowerMonitorPolicy.RawSample sample(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        long currentRaw = Long.MIN_VALUE;
        long chargeCounterRaw = Long.MIN_VALUE;
        try {
            BatteryManager manager = app.getSystemService(BatteryManager.class);
            if (manager != null) {
                long now = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (now != Long.MIN_VALUE && now != 0L) {
                    currentRaw = now;
                } else {
                    long avg = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                    if (avg != Long.MIN_VALUE && avg != 0L) currentRaw = avg;
                }
                long counter = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                if (counter != Long.MIN_VALUE && counter > 0L) {
                    chargeCounterRaw = counter;
                }
            }
        } catch (RuntimeException ignored) {}

        int voltageMv = -1;
        int tempDeciC = Integer.MIN_VALUE;
        int status = PowerMonitorPolicy.STATUS_UNKNOWN;
        int plugged = 0;
        int levelPercent = -1;
        try {
            Intent battery = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                voltageMv = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                tempDeciC = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, PowerMonitorPolicy.STATUS_UNKNOWN);
                plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    levelPercent = Math.max(0, Math.min(100, Math.round(level * 100f / scale)));
                }
            }
        } catch (RuntimeException ignored) {}

        return new PowerMonitorPolicy.RawSample(
                currentRaw, voltageMv, tempDeciC, status, plugged, levelPercent, chargeCounterRaw);
    }
}
