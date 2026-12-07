package cn.paperfly.workbench;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import static org.junit.Assert.*;

public class LivePowerTest {
    private static final class Backend implements LivePower.Backend {
        final List<String> calls=new ArrayList<>();
        boolean fail;
        @Override public void activity(int display) throws Exception {
            if(fail)throw new Exception("power unavailable");
            calls.add("activity:"+display);
        }
        @Override public void wake(int display) throws Exception {
            if(fail)throw new Exception("wake unavailable");
            calls.add("wake:"+display);
        }
    }
    private LivePower power(Backend backend,IntPredicate off){return new LivePower(backend,off);}

    @Test public void forwardedInputRefreshesOnlyItsOwnPowerGroup(){
        Backend backend=new Backend();LivePower power=power(backend,id->false);
        power.input(7);power.input(9);
        assertEquals(List.of("activity:7","activity:9"),backend.calls);
    }

    @Test public void focusWakesSleepingDisplayBeforeRefreshingActivity(){
        Backend backend=new Backend();LivePower power=power(backend,id->id==7);
        power.focus(7);
        assertEquals(List.of("wake:7","activity:7"),backend.calls);
    }

    @Test public void focusOnAwakeDisplayDoesNotWakeItAgain(){
        Backend backend=new Backend();LivePower power=power(backend,id->false);
        power.focus(7);
        assertEquals(List.of("activity:7"),backend.calls);
    }

    @Test public void missingDisplayKeepsTheExistingFocusPath(){
        Backend backend=new Backend();LivePower power=power(backend,id->false);
        power.focus(8);
        assertEquals(List.of("activity:8"),backend.calls);
    }

    @Test public void powerFailureDoesNotBlockInputAndLaterInputRetries(){
        Backend backend=new Backend();backend.fail=true;LivePower power=power(backend,id->false);
        power.input(7);power.focus(7);
        backend.fail=false;power.input(7);
        assertEquals(List.of("activity:7"),backend.calls);
    }

    @Test public void rapidInputWithinThrottleWindowAvoidsRedundantPowerIpcPerDisplay(){
        Backend backend=new Backend();
        long[] now={1000L};
        LivePower power=new LivePower(backend,id->false,()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.input(7);
        now[0]=1200L;power.input(7);
        now[0]=1500L;power.input(9);
        now[0]=1799L;power.input(7);
        now[0]=1800L;power.input(7);
        assertEquals(List.of("activity:7","activity:9","activity:7"),backend.calls);
    }

    @Test public void focusSeedsThrottleAndForgetRearmsClosedDisplay(){
        Backend backend=new Backend();
        long[] now={2000L};
        LivePower power=new LivePower(backend,id->false,()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.focus(7);
        now[0]=2100L;power.input(7);
        power.forget(7);
        now[0]=2150L;power.input(7);
        assertEquals(List.of("activity:7","activity:7"),backend.calls);
    }

    @Test public void failedThrottledInputDoesNotSuppressImmediateRetry(){
        Backend backend=new Backend();backend.fail=true;
        long[] now={3000L};
        LivePower power=new LivePower(backend,id->false,()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.input(7);
        backend.fail=false;
        now[0]=3050L;power.input(7);
        assertEquals(List.of("activity:7"),backend.calls);
    }

    @Test public void rapidFocusWithinThrottleWindowSkipsRedundantPowerIpc(){
        Backend backend=new Backend();
        long[] now={4000L};
        LivePower power=new LivePower(backend,id->false,()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.focus(7);
        now[0]=4200L;power.focus(7);
        now[0]=4800L;power.focus(7);
        assertEquals(List.of("activity:7","activity:7"),backend.calls);
    }

    @Test public void sleepingDisplayWithinThrottleWindowIsNeverSkippedByFocus(){
        Backend backend=new Backend();
        long[] now={5000L};
        boolean[] sleeping={false};
        LivePower power=new LivePower(backend,id->sleeping[0],()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.focus(7);
        sleeping[0]=true;
        now[0]=5100L;
        power.focus(7);
        sleeping[0]=false;
        now[0]=5200L;
        power.focus(7);
        assertEquals(List.of("activity:7","wake:7","activity:7"),backend.calls);
    }

    @Test public void multipleSleepingDisplaysEachWakeIndependentlyWithinThrottleWindow(){
        Backend backend=new Backend();
        long[] now={6000L};
        boolean[] sleeping={false};
        LivePower power=new LivePower(backend,id->sleeping[0],()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.input(7);
        power.input(8);
        power.input(9);
        sleeping[0]=true;
        now[0]=6100L;
        power.focus(7);
        power.focus(8);
        power.focus(9);
        assertEquals(List.of(
                "activity:7","activity:8","activity:9",
                "wake:7","activity:7","wake:8","activity:8","wake:9","activity:9"
        ),backend.calls);
    }

    @Test public void offProbeFailureDoesNotSuppressLaterWake(){
        Backend backend=new Backend();
        long[] now={7000L};
        boolean[] throwOnProbe={true};
        LivePower power=new LivePower(backend,id->{
            if(throwOnProbe[0])throw new RuntimeException("power service restarting");
            return true;
        },()->now[0],LivePower.DEFAULT_ACTIVITY_INTERVAL_MS);
        power.focus(7);
        throwOnProbe[0]=false;
        now[0]=7050L;
        power.focus(7);
        assertEquals(List.of("wake:7","activity:7"),backend.calls);
    }
}
