package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import gregtech.api.util.OverclockCalculator;
import org.junit.Test;

public class CelestialModuleTest {
    @Test public void mergeBeforeRoundingWithoutMutatingInput() {
        final Item item = new Item();
        final ItemStack a = new ItemStack(item, 1);
        final ItemStack b = new ItemStack(item, 3);
        // Linear row on purpose: 1 + 3 merge to 4 and ceil(5*4/4) = 5 - rounding each stack first would give 2 + 4.
        // The pan-galactic power row is asserted in wideItemsRemainExact and mergeBeforeRoundingAtAnyExponent.
        final ItemStack[] output = PeSpectralOutputs.items(new ItemStack[] { a, b },
            PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, 1250));
        assertEquals(1, output.length);
        assertEquals(5, output[0].stackSize);
        assertEquals(1, a.stackSize);
        assertEquals(3, b.stackSize);
    }

    @Test public void mergeBeforeRoundingAtAnyExponent() {
        final Item item = new Item();
        final ItemStack a = new ItemStack(item, 1);
        final ItemStack b = new ItemStack(item, 3);
        // Same merge as above on a non-default exponent: 1 + 3 merge to 4 and 4^1.5 = 8 exactly, while rounding each
        // stack first would give 1 + 6 - so the rule sees the merged amount at any exponent.
        final ItemStack[] output = PeSpectralOutputs.items(new ItemStack[] { a, b },
            PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, 1500));
        assertEquals(1, output.length);
        assertEquals(8, output[0].stackSize);
        assertEquals(1, a.stackSize);
        assertEquals(3, b.stackSize);
    }

    @Test public void keepTaggedProductsSeparate() {
        final Item item = new Item();
        final ItemStack a = new ItemStack(item, 1);
        final ItemStack b = new ItemStack(item, 1);
        a.setTagCompound(new NBTTagCompound());
        b.setTagCompound(new NBTTagCompound());
        a.getTagCompound().setInteger("variant", 1);
        b.getTagCompound().setInteger("variant", 2);
        // Linear row again: each identity is rounded on its own and 1 -> 2 keeps the split visible; under the power
        // row both would stay 1 and the assertion could no longer tell separate from merged.
        final ItemStack[] output = PeSpectralOutputs.items(new ItemStack[] { a, b },
            PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, 1250));
        assertEquals(2, output.length);
        assertEquals(2, output[0].stackSize);
        assertEquals(2, output[1].stackSize);
    }

    @Test public void wideItemsRemainExact() {
        final Item item = new Item();
        final ItemStack[] items = PeSpectralOutputs.items(new ItemStack[] {
            new ItemStack(item, Integer.MAX_VALUE), new ItemStack(item, Integer.MAX_VALUE) },
            PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, 1250));
        BigInteger sum = BigInteger.ZERO;
        for (ItemStack stack : items) {
            assertTrue(stack.stackSize > 0);
            sum = sum.add(BigInteger.valueOf(stack.stackSize));
        }
        // The power row is requested explicitly at the default exponent: the total must be ceil(n^(5/4)) however the
        // merged amount is chunked into int stacks, and spectral() is exactly power(amount, 1250) (the linear row is
        // atomSpectral and ignores the exponent).
        assertEquals(PeHatchArithmetic.spectral(BigInteger.valueOf(Integer.MAX_VALUE).multiply(BigInteger.valueOf(2))), sum);
    }

    @Test public void prepaidEnergyUsesEachLaneDurationWithoutLongOverflow() {
        final BigInteger first = PeWirelessPrepayment.cost(100, 10);
        final BigInteger second = PeWirelessPrepayment.cost(20, 50);
        assertEquals(BigInteger.valueOf(2000), first.add(second));
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(Integer.MAX_VALUE)),
            PeWirelessPrepayment.cost(Long.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test public void aggregateLedgerCrossesIntAndRoundsOnlyOnce() {
        final Item item = new Item();
        final PeBatchOutputs ledger = new PeBatchOutputs();
        for (int i = 0; i < 4; i++) ledger.add(new ItemStack[] { new ItemStack(item, Integer.MAX_VALUE) }, null);
        final BigInteger expected = BigInteger.valueOf(Integer.MAX_VALUE).multiply(BigInteger.valueOf(4));
        assertEquals(expected, ledger.itemAmount());
        // The rule is explicit since the split: both callers of amplify() (PeBigRecipeHelper, PeGtDivergenceMixin) pass
        // down PeCelestialModules.spectralRule's answer. 1250 is the old default, so spectral() stays the reference.
        ledger.amplify(PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, 1250));
        assertEquals(PeHatchArithmetic.spectral(expected), ledger.itemAmount());
        assertTrue(ledger.save().hasKey("items"));
    }

    @Test public void nativeCalculatorUsesFourSpeedTwoPower() {
        final OverclockCalculator calculator = new OverclockCalculator().setRecipeEUt(32).setEUt(128)
            .setDuration(64).setParallel(1).setCurrentParallel(1)
            .setEUtIncreasePerOC(2).setDurationDecreasePerOC(4);
        calculator.calculate();
        assertEquals(64, calculator.getConsumption());
        assertEquals(16, calculator.getDuration());
    }

    @Test public void nativeSubTickMultiplierRemainsAvailable() {
        final OverclockCalculator calculator = new OverclockCalculator().setRecipeEUt(32).setEUt(512)
            .setDuration(2).setParallel(1).setEUtIncreasePerOC(2).setDurationDecreasePerOC(4);
        assertEquals(8d, calculator.calculateMultiplierUnderOneTick(), 0d);
    }
}
