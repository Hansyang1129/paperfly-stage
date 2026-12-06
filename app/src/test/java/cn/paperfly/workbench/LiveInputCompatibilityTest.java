package cn.paperfly.workbench;

import java.lang.reflect.InvocationTargetException;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LiveInputCompatibilityTest {
    @Test public void xiaomiShellWithSecureSettingDisabledNeedsGuide(){
        assertTrue(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"0",false));
        assertTrue(LiveInputCompatibility.needsSecureInputGuide("xiaomi",2000,"false",false));
        assertTrue(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"FALSE",false));
    }
    @Test public void enabledOrUnknownPropertyDoesNotWarn(){
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"1",false));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"true",false));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"",false));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,null,false));
    }
    @Test public void rootAndOtherManufacturersAreNotMisreported(){
        assertTrue(LiveInputCompatibility.mayNeedSecureInputGuide("Xiaomi",2000));
        assertFalse(LiveInputCompatibility.mayNeedSecureInputGuide("Xiaomi",0));
        assertFalse(LiveInputCompatibility.mayNeedSecureInputGuide("HONOR",2000));
        assertFalse(LiveInputCompatibility.mayNeedSecureInputGuide("Google",2000));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",0,"0",false));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("HONOR",2000,"0",false));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Google",2000,"0",false));
    }
    @Test public void actualSecurityRejectionIsARuntimeFallback(){
        assertTrue(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,"1",true));
        assertTrue(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",2000,null,true));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("Xiaomi",0,"1",true));
        assertFalse(LiveInputCompatibility.needsSecureInputGuide("HONOR",2000,"1",true));
    }
    @Test public void reflectionWrappersAreIdentifiedAsSecurityRejections(){
        SecurityException denied=new SecurityException("INJECT_EVENTS denied");
        assertTrue(LiveInputCompatibility.isSecurityRejection(denied));
        assertTrue(LiveInputCompatibility.isSecurityRejection(new InvocationTargetException(denied)));
        assertFalse(LiveInputCompatibility.isSecurityRejection(new InvocationTargetException(new IllegalStateException("unavailable"))));
        assertFalse(LiveInputCompatibility.isSecurityRejection(null));
    }
}
