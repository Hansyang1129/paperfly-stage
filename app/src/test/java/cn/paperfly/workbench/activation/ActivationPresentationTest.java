package cn.paperfly.workbench.activation;

import static org.junit.Assert.*;
import org.junit.Test;

public final class ActivationPresentationTest {
    @Test public void connectedPrimaryActionOpensWorkbenchDirectly(){
        assertEquals(ActivationPresentation.PrimaryAction.ENTER_WORKBENCH,
                ActivationPresentation.primaryAction(true));
    }

    @Test public void disconnectedPrimaryActionStartsConnection(){
        assertEquals(ActivationPresentation.PrimaryAction.CONNECT,
                ActivationPresentation.primaryAction(false));
    }

    @Test public void firstPairingOnlyWhenNeverPairedAndNotConnected(){
        assertTrue(ActivationPresentation.firstPairing(false,false));
        assertFalse(ActivationPresentation.firstPairing(true,false));
        assertFalse(ActivationPresentation.firstPairing(false,true));
        assertFalse(ActivationPresentation.firstPairing(true,true));
    }
}
