package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

public class PeSpectralAtomTest {
    @Test
    public void role27WinsUsingItsOwnExponentAndOrder() {
        final int order = MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST;
        final PeSpectralRule celestial = PeCelestialModules.spectralRule(true, 1450, order, true, 1379);
        assertEquals(PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, 1450, order), celestial);
        assertTrue(celestial.amplifyFirst());
        assertEquals(PeSpectralRule.atom(1379), PeCelestialModules.spectralRule(false, 1450, order, true, 1379));
        assertNull(PeCelestialModules.spectralRule(false, 1450, order, false, 1379));
    }

    @Test
    public void ruleIdentityChangesWithTheEffectiveMultiplier() {
        assertNotEquals(PeSpectralRule.atom(1378), PeSpectralRule.atom(1379));
        assertEquals(PeSpectralRule.atom(1500), PeSpectralRule.atom(1501));
        assertEquals(PeSpectralRule.atom(1500).hashCode(), PeSpectralRule.atom(1501).hashCode());
        assertEquals(PeSpectralRule.atom(1500), PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, 1250));
    }

    @Test
    public void mergesItemsBeforeRoundingWithTheSelectedMultiplier() {
        final PeSpectralRule rule = PeSpectralRule.atom(1379);
        final Item item = new Item();
        final ItemStack[] items = PeSpectralOutputs.items(
            new ItemStack[] { new ItemStack(item, 1), new ItemStack(item, 1) }, rule);
        assertEquals(1, items.length);
        assertEquals(3, items[0].stackSize);
    }

    @Test
    public void aMultiplierEditPreservesRefusedBloodOutputAtItsOriginalRate() {
        final Object hatch = new Object();
        final ItemStack stack = new ItemStack(new Item());
        final PeSpectralRule before = PeSpectralRule.atom(1000);
        final PeSpectralRule after = PeSpectralRule.atom(1500);
        final List<Integer> deliveries = new ArrayList<>();
        final PeBloodSpectralBoost.Deposit deposit = (template, count) -> deliveries.add(count);
        try {
            PeBloodSpectralBoost.pe$buffer(hatch, before, stack, BigInteger.valueOf(3), 0, deposit);
            PeBloodSpectralBoost.pe$clock(hatch, after, 1, (template, count) -> false);
            assertTrue(deliveries.isEmpty());
            PeBloodSpectralBoost.pe$clock(hatch, after, 1 + PeBloodSpectralBoost.PE_WINDOW_TICKS, deposit);
            assertEquals(Arrays.asList(3), deliveries);
            PeBloodSpectralBoost.pe$buffer(hatch, after, stack, BigInteger.valueOf(3), 50, deposit);
            PeBloodSpectralBoost.pe$clock(hatch, after, 50 + PeBloodSpectralBoost.PE_WINDOW_TICKS, deposit);
            assertEquals(Arrays.asList(3, 5), deliveries);
        } finally {
            PeBloodSpectralBoost.pe$flush(hatch, deposit);
        }
    }
}
