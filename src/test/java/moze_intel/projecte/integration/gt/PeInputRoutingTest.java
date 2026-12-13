package moze_intel.projecte.integration.gt;

import static moze_intel.projecte.integration.gt.PeInputRouting.*;
import static org.junit.Assert.*;

import org.junit.Test;

public class PeInputRoutingTest {
    @Test public void darkFluidOnlyHasAnIndependentCircuit() {
        assertEquals(TANKS, routes(false, false, false, false, true, false, false, false));
        assertEquals(TANKS | BUS, routes(false, false, false, false, true, true, false, false));
        assertEquals(DUAL, routes(false, true, false, false, true, true, false, false));
    }

    @Test public void assemblyTanksFollowTheManualRoleOnBothRoutes() {
        assertEquals(BUS | TANKS, routes(false, false, false, true, false, false, true, false));
        assertEquals(DUAL, routes(false, true, false, true, false, false, true, false));
        assertEquals(0, routes(false, false, false, false, false, false, true, false));
    }

    @Test public void standaloneAndDerivedStockUseOneWindowOwner() {
        assertEquals(STOCK, routes(false, false, false, false, false, false, true, true));
        assertEquals(DUAL, routes(false, true, false, false, false, false, true, true));
        assertEquals(DUAL | BUS | TANKS | STOCK, routes(false, false, true, true, false, false, true, true));
        assertEquals(DUAL, routes(false, true, true, true, false, false, true, true));
    }

    @Test public void fluidAdmissionDependsOnTierAndRegistrationEvenBeforePortsExist() {
        assertFalse(HatchRoles.pe$acceptsFluidInput(role -> role == HatchRole.MANUAL_INPUT_4X4, false));
        assertTrue(HatchRoles.pe$acceptsFluidInput(role -> role == HatchRole.MANUAL_INPUT_4X4, true));
        assertTrue(HatchRoles.pe$acceptsFluidInput(role -> role == HatchRole.MANUAL_FLUID_INPUT, false));
        assertTrue(HatchRoles.pe$acceptsFluidInput(role -> role == HatchRole.DUAL_INPUT_ME, true));
        assertFalse(HatchRoles.pe$acceptsFluidInput(role -> role == HatchRole.PATTERN_INPUT, true));
    }

    @Test public void eyeKeepsItsPhysicalBusAndForbidsCraftingBuffers() {
        for (boolean isolated : new boolean[] { true, false }) {
            assertEquals(BUS, routes(true, isolated, true, true, false, false, true, true));
            assertEquals(BUS | TANKS, routes(true, isolated, true, true, true, false, false, true));
        }
    }
}
