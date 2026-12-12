package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.lang.ref.WeakReference;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

/** Identity, idempotence and weakness of the settlement record; no machine and no registry is touched. */
public class PeSpectralLedgerTest {

    @Test public void equalLengthArraysAreDifferentKeys() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        final Item item = new Item();
        final ItemStack[] first = new ItemStack[] { new ItemStack(item, 3) };
        final ItemStack[] second = new ItemStack[] { new ItemStack(item, 3) };
        assertEquals(first.length, second.length);
        // Equal length is not equal identity: the record keys on the array object, which is what one settlement owns.
        assertTrue(ledger.claimItems(first));
        assertTrue(ledger.claimItems(second));
        assertEquals(2, ledger.size());
        assertTrue(ledger.isClaimedItems(first));
        assertTrue(ledger.isClaimedItems(second));
    }

    @Test public void secondClaimOfOneArrayAnswersFalse() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        final FluidStack[] array = new FluidStack[2];
        assertTrue(ledger.claimFluids(array));
        assertFalse(ledger.claimFluids(array));
        assertEquals(1, ledger.size());
        assertTrue(ledger.isClaimedFluids(array));
        assertFalse(ledger.isClaimedFluids(new FluidStack[2]));
    }

    @Test public void nullArrayIsNeverClaimedAndIsTriviallySettled() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        assertFalse(ledger.claimItems(null));
        assertFalse(ledger.claimFluids(null));
        assertEquals(0, ledger.size());
        // Nothing to settle is the same answer as already settled, which is why the null case answers true.
        assertTrue(ledger.isClaimedItems(null));
        assertTrue(ledger.isClaimedFluids(null));
    }

    @Test public void clearForgetsEveryClaim() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        final ItemStack[] array = new ItemStack[1];
        assertTrue(ledger.claimItems(array));
        ledger.clear();
        assertEquals(0, ledger.size());
        assertFalse(ledger.isClaimedItems(array));
        assertTrue(ledger.claimItems(array));
    }

    @Test public void weakKeyIsCollected() {
        final PeSpectralLedger ledger = new PeSpectralLedger();
        final WeakReference<ItemStack[]> reference = claimThenDrop(ledger);
        // A request, not a guarantee: a JVM that refuses to collect on System.gc() is the only way this fails, and 50
        // requests with two allocations behind them are as far as a test can go without pinning the collector.
        for (int attempt = 0; attempt < 50 && reference.get() != null; attempt++) {
            System.gc();
            System.runFinalization();
            // Give the collector a small, bounded allocation hint when the full suite leaves the heap otherwise idle.
            byte[][] pressure = new byte[2][];
            pressure[0] = new byte[256 * 1024];
            pressure[1] = new byte[256 * 1024];
            Thread.yield();
        }
        assertNull(reference.get());
        assertEquals(0, ledger.size());
    }

    /** Claims in its own frame, so the array is unreachable as soon as this returns. */
    private static WeakReference<ItemStack[]> claimThenDrop(PeSpectralLedger ledger) {
        final ItemStack[] array = new ItemStack[] { new ItemStack(new Item(), 1) };
        assertTrue(ledger.claimItems(array));
        return new WeakReference<>(array);
    }
}
