package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

/**
 * What one settlement emits, and where the amount a stack cannot carry goes.
 *
 * <p>The numbers here are the reported failure: a merged 50e9 identity at the panel's 1.50 exponent amplifies to
 * 1.118e16, which the old loop cut into {@code Integer.MAX_VALUE} rows - 5,206,252 of them per completed recipe.
 * {@link #rowsDoNotFollowTheAmount()} pins that down from both sides: the exact old row count, and the one row the
 * settlement must emit instead.</p>
 */
public class PeSpectralOutputsTest {

    /** 50e9 units of one identity, split over rows because an {@code ItemStack} cannot hold more than 2^31-1. */
    private static final BigInteger FIFTY_G = BigInteger.valueOf(50_000_000_000L);
    /** ceil(50e9^1.5) = the smallest k with k^2 >= 50e9^3; 50e9^3 is not a square, so the ceiling adds one. */
    private static final BigInteger AMPLIFIED_AT_1_50 = new BigInteger("11180339887498949");
    /** The panel's 1.50 ceiling in milli, the exponent this failure was reported at. */
    private static final int EXPONENT_1_50 = 1500;
    /** Rows the old chunking loop emitted for {@link #AMPLIFIED_AT_1_50}. */
    private static final long OLD_ROWS_AT_1_50 = 5_206_252L;

    private static PeSpectralRule decomposition() {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, EXPONENT_1_50);
    }

    private static ItemStack[] fiftyGOfOneItem(Item item) {
        final ItemStack[] stacks = new ItemStack[25];
        for (int i = 0; i < stacks.length; i++) stacks[i] = new ItemStack(item, 2_000_000_000);
        return stacks;
    }

    @Test public void theReportedAmountAmplifiesToTheNumberThisClassBounded() {
        assertEquals(AMPLIFIED_AT_1_50, PeSpectralOutputs.amplifiedExact(FIFTY_G, decomposition()));
    }

    @Test public void rowsDoNotFollowTheAmount() {
        // What the settlement used to do with that amount, stated as the arithmetic it was: one row per chunk.
        assertEquals(OLD_ROWS_AT_1_50, AMPLIFIED_AT_1_50
            .add(BigInteger.valueOf(Integer.MAX_VALUE - 1L))
            .divide(BigInteger.valueOf(Integer.MAX_VALUE)).longValueExact());
        final Item item = new Item();
        final ItemStack[] emitted = PeSpectralOutputs.items(fiftyGOfOneItem(item), decomposition(),
            new PeBatchOutputs());
        assertEquals(1, emitted.length);
        assertEquals(Integer.MAX_VALUE, emitted[0].stackSize);
    }

    @Test public void doublingTheAmountDoesNotAddARow() {
        final Item item = new Item();
        final ItemStack[] doubled = new ItemStack[50];
        for (int i = 0; i < doubled.length; i++) doubled[i] = new ItemStack(item, 2_000_000_000);
        assertEquals(1, PeSpectralOutputs.items(fiftyGOfOneItem(item), decomposition(), new PeBatchOutputs()).length);
        assertEquals(1, PeSpectralOutputs.items(doubled, decomposition(), new PeBatchOutputs()).length);
    }

    @Test public void theAmountAStackCannotCarryIsQueuedAndNotLost() {
        final PeBatchOutputs overflow = new PeBatchOutputs();
        final ItemStack[] emitted = PeSpectralOutputs.items(fiftyGOfOneItem(new Item()), decomposition(), overflow);
        final BigInteger conserved = BigInteger.valueOf(emitted[0].stackSize).add(overflow.itemAmount());
        assertEquals(AMPLIFIED_AT_1_50, conserved);
        assertTrue(overflow.itemAmount().signum() > 0);
        assertFalse(overflow.isEmpty());
    }

    @Test public void theRowAndTheLedgerSplitTheAmplifiedTotalOnBothChannels() {
        // Both channels take this split from PeSpectralOutputs.carriedOf/queuedOf, so proving it here proves it for the
        // fluid channel too. No FluidStack is built: its constructor initialises Forge's FluidRegistry, which a unit
        // test JVM has no registry for - the reason every other test in this module only ever allocates FluidStack
        // arrays whose elements are null (PeSpectralLedgerTest:32,37).
        assertEquals(BigInteger.valueOf(Integer.MAX_VALUE), PeSpectralOutputs.carriedOf(AMPLIFIED_AT_1_50));
        assertEquals(AMPLIFIED_AT_1_50,
            PeSpectralOutputs.carriedOf(AMPLIFIED_AT_1_50).add(PeSpectralOutputs.queuedOf(AMPLIFIED_AT_1_50)));
        // 11180339887498949 - 2147483647: the exact amount the fluid channel queues for a 50e9 identity.
        assertEquals(new BigInteger("11180337740015302"), PeSpectralOutputs.queuedOf(AMPLIFIED_AT_1_50));
        // An amount one row can carry queues nothing, which is the unchanged case for ordinary recipes.
        assertEquals(BigInteger.valueOf(4), PeSpectralOutputs.carriedOf(BigInteger.valueOf(4)));
        assertEquals(BigInteger.ZERO, PeSpectralOutputs.queuedOf(BigInteger.valueOf(4)));
    }

    @Test public void everyIdentityKeepsOneRowOfItsOwn() {
        final Item item = new Item();
        final ItemStack[] original = new ItemStack[] { new ItemStack(item, 4), new ItemStack(item, 4, 4) };
        final ItemStack[] emitted = PeSpectralOutputs.items(original, decomposition(), new PeBatchOutputs());
        assertEquals(2, emitted.length);
        // ceil(4^1.5) = 8, because 8^2 = 64 >= 64 = 4^3 and 7^2 = 49 < 64.
        assertEquals(8, emitted[0].stackSize);
        assertEquals(8, emitted[1].stackSize);
        assertEquals(4, emitted[1].getItemDamage());
    }

    @Test public void anAmountBelowOneRowIsUnchanged() {
        final PeBatchOutputs overflow = new PeBatchOutputs();
        final PeSpectralRule rule = PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION,
            PeSpectralRule.DEFAULT_EXPONENT_MILLI);
        final ItemStack[] emitted = PeSpectralOutputs.items(new ItemStack[] { new ItemStack(new Item(), 4) }, rule,
            overflow);
        // ceil(4^1.25) = 6, because 6^4 = 1296 >= 1024 = 4^5 and 5^4 = 625 < 1024.
        assertEquals(1, emitted.length);
        assertEquals(6, emitted[0].stackSize);
        assertTrue(overflow.isEmpty());
    }

    @Test public void aNullRuleReturnsTheCallersOwnArray() {
        final Item item = new Item();
        final ItemStack[] original = new ItemStack[] { new ItemStack(item, 3) };
        final PeBatchOutputs overflow = new PeBatchOutputs();
        assertSame(original, PeSpectralOutputs.items(original, null, overflow));
        final FluidStack[] fluids = new FluidStack[2];
        assertSame(fluids, PeSpectralOutputs.fluids(fluids, null, overflow));
        final FluidStack[] emptyFluids = new FluidStack[0];
        assertSame(emptyFluids, PeSpectralOutputs.fluids(emptyFluids, decomposition(), new PeBatchOutputs()));
        assertTrue(overflow.isEmpty());
    }

    @Test public void anEmptyArrayIsReturnedWithoutBeingRebuilt() {
        final ItemStack[] empty = new ItemStack[0];
        assertSame(empty, PeSpectralOutputs.items(empty, decomposition(), new PeBatchOutputs()));
        assertNull(PeSpectralOutputs.items(null, decomposition(), new PeBatchOutputs()));
    }

    @Test public void theLedgerlessFormKeepsTheWholeTotalInTheArray() {
        final Item item = new Item();
        final PeSpectralRule rule = PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION,
            PeSpectralRule.DEFAULT_EXPONENT_MILLI);
        final ItemStack[] original = new ItemStack[] {
            new ItemStack(item, Integer.MAX_VALUE), new ItemStack(item, Integer.MAX_VALUE) };
        final ItemStack[] emitted = PeSpectralOutputs.items(original, rule);
        final BigInteger merged = BigInteger.valueOf(Integer.MAX_VALUE).multiply(BigInteger.valueOf(2));
        // No ledger to hand: the total still has to be in the array, which is what the chunking buys and what the
        // settlement therefore does not use.
        assertTrue(emitted.length > 1);
        BigInteger sum = BigInteger.ZERO;
        for (ItemStack stack : emitted) sum = sum.add(BigInteger.valueOf(stack.stackSize));
        assertEquals(PeHatchArithmetic.spectral(merged), sum);
    }

    @Test public void aNullLedgerIsTheSameAsTheLedgerlessForm() {
        final ItemStack[] original = new ItemStack[] { new ItemStack(new Item(), 6) };
        final ItemStack[] ledgerless = PeSpectralOutputs.items(original, decomposition());
        final ItemStack[] nullLedger = PeSpectralOutputs.items(original, decomposition(), null);
        assertEquals(ledgerless.length, nullLedger.length);
        for (int i = 0; i < ledgerless.length; i++) {
            assertEquals(ledgerless[i].stackSize, nullLedger[i].stackSize);
        }
    }

    @Test public void theOverflowRecordIsPerTargetAndDoesNotPolluteTheClaims() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        final Object machine = new Object();
        assertNull(ledger.overflowOf(machine));
        final PeBatchOutputs first = ledger.overflowFor(machine);
        assertSame(first, ledger.overflowFor(machine));
        assertSame(first, ledger.overflowOf(machine));
        assertNull(ledger.overflowOf(new Object()));
        assertNotSame(first, ledger.overflowFor(new Object()));
        // A queued amount is not a claim: the claim count is what "is this array paid" is read from.
        assertEquals(0, ledger.size());
    }
}
