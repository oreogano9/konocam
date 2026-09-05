package com.konocam.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KonoHardwareShutterGateTest {
    @Test
    public void programmableKeyAndLaunchIntentAreOnePress() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("programmableKey", 1_000));
        assertFalse(gate.shouldAccept("jellyProgrammableButtonIntent", 1_100));
    }

    @Test
    public void launchIntentAndProgrammableKeyAreOnePressInReverseOrder() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("jellyProgrammableButtonIntent", 1_000));
        assertFalse(gate.shouldAccept("programmableKey", 1_100));
    }

    @Test
    public void rapidSeparateKeyPressesRemainAccepted() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("programmableKey", 1_000));
        assertFalse(gate.shouldAccept("jellyProgrammableButtonIntent", 1_100));
        assertTrue(gate.shouldAccept("programmableKey", 1_300));
        assertFalse(gate.shouldAccept("jellyProgrammableButtonIntent", 1_400));
    }

    @Test
    public void rapidSeparatePressAfterIntentFirstRemainsAccepted() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("jellyProgrammableButtonIntent", 1_000));
        assertFalse(gate.shouldAccept("programmableKey", 1_100));
        assertTrue(gate.shouldAccept("programmableKey", 1_300));
        assertFalse(gate.shouldAccept("jellyProgrammableButtonIntent", 1_400));
    }

    @Test
    public void volumeShutterIsNotDebounced() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("volumeKeys", 1_000));
        assertTrue(gate.shouldAccept("volumeKeys", 1_001));
    }

    @Test
    public void duplicateProgrammableDriverEventsAreDebounced() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("programmableKey", 1_000));
        assertFalse(gate.shouldAccept("programmableKey", 1_050));
        assertTrue(gate.shouldAccept("programmableKey", 1_250));
    }

    @Test
    public void rapidSeparateIntentOnlyPressesRemainAccepted() {
        KonoHardwareShutterGate gate = new KonoHardwareShutterGate();

        assertTrue(gate.shouldAccept("jellyProgrammableButtonIntent", 1_000));
        assertFalse(gate.shouldAccept("jellyProgrammableButtonIntent", 1_050));
        assertTrue(gate.shouldAccept("jellyProgrammableButtonIntent", 1_300));
    }
}
