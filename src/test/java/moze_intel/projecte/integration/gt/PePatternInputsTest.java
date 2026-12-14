package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * <b>Characterisation of role 1's shared catalogue, written before the allocation work and kept green through it.</b> The
 * rule ({@link PePatternInputs#pe$present}) is what {@code getSharedItems()} and {@code PatternSlot#getPatternInputs()} have
 * always answered: circuit slot first, catalogue after it, nulls and emptied stacks dropped, the stacks themselves handed
 * out by reference and in slot order.
 *
 * <p>These assertions are the contract the optimisation must not touch: the elements, their order, their count, their
 * identity, and (for the not-consumed accounting) the fact that nothing was copied.</p>
 */
public class PePatternInputsTest {

    /** The port whose hot paths these assertions defend. */
    private static final String PORT = "src/main/java/moze_intel/projecte/integration/gt/MTEHatchPatternInputPort.java";

    private static final Item ITEM = new Item();

    private static ItemStack stack(int size) {
        return new ItemStack(ITEM, size);
    }

    /** Holes and emptied stacks disappear; the order of the survivors is the inventory's order. */
    @Test
    public void holesAndEmptiedStacksAreDroppedInSlotOrder() {
        final ItemStack a = stack(3);
        final ItemStack b = stack(1);
        final ItemStack c = stack(64);
        final ItemStack[] answer = PePatternInputs.pe$present(new ItemStack[] { a, null, b, c });
        assertEquals("three present stacks", 3, answer.length);
        assertSame("slot order is kept", a, answer[0]);
        assertSame("slot order is kept", b, answer[1]);
        assertSame("slot order is kept", c, answer[2]);
        // A zero or negative size is "not there" - the same test getSharedItems always made.
        assertEquals("a zero sized stack is not present", 0,
            PePatternInputs.pe$present(new ItemStack[] { stack(0) }).length);
        assertEquals("nor is a negative one", 0, PePatternInputs.pe$present(new ItemStack[] { stack(-2) }).length);
    }

    /** The stacks are handed out by reference: a copy would break the not-consumed accounting. */
    @Test
    public void theStacksAreTheInventoriesOwnObjects() {
        final ItemStack a = stack(5);
        final ItemStack[] answer = PePatternInputs.pe$present(new ItemStack[] { a });
        assertSame("the very stack, not a copy", a, answer[0]);
        // Changing the size through the answer is therefore visible in the source, which is exactly what GregTech's
        // in-place consumption relies on.
        answer[0].stackSize = 2;
        assertEquals("the source saw it", 2, a.stackSize);
    }

    /** An empty or missing source answers an empty array, never null. */
    @Test
    public void anEmptyCatalogueAnswersAnEmptyArray() {
        assertNotNull(PePatternInputs.pe$present(null));
        assertEquals(0, PePatternInputs.pe$present(null).length);
        assertEquals(0, PePatternInputs.pe$present(new ItemStack[0]).length);
        assertEquals(0, PePatternInputs.pe$present(new ItemStack[] { null, null }).length);
    }

    /**
     * When nothing has to be filtered the source array itself is the answer - the property that makes the cached answer
     * cheap and that a later caller can observe by identity.
     */
    @Test
    public void anUnfilteredSourceIsItsOwnAnswer() {
        final ItemStack[] all = new ItemStack[] { stack(1), stack(2) };
        assertSame("no copy when nothing is filtered", all, PePatternInputs.pe$present(all));
    }

    /** Two answers are the same contents exactly when the same stack objects sit in the same positions. */
    @Test
    public void sameContentsComparesPositionsAndIdentity() {
        final ItemStack a = stack(1);
        final ItemStack b = stack(2);
        assertTrue(PePatternInputs.pe$sameContents(new ItemStack[] { a, b }, new ItemStack[] { a, b }));
        assertFalse("order matters", PePatternInputs.pe$sameContents(new ItemStack[] { a, b }, new ItemStack[] { b, a }));
        assertFalse("length matters", PePatternInputs.pe$sameContents(new ItemStack[] { a }, new ItemStack[] { a, b }));
        assertFalse("a different stack of the same item is a different entry",
            PePatternInputs.pe$sameContents(new ItemStack[] { a }, new ItemStack[] { stack(1) }));
        assertTrue("null is only the same as null", PePatternInputs.pe$sameContents(null, null));
        assertFalse(PePatternInputs.pe$sameContents(null, new ItemStack[0]));
        // Sizes are not part of the comparison: they move in place while the array holds the live stacks.
        final ItemStack[] same = new ItemStack[] { a };
        a.stackSize = 99;
        assertTrue(PePatternInputs.pe$sameContents(same, new ItemStack[] { a }));
    }

    /**
     * <b>The cache wiring, asserted on the source</b> because the class it lives in is a GregTech MTE that no test can
     * instantiate. Four things have to hold together, and each of them alone would be a defect: the answer is cached under a
     * generation, <b>every</b> inventory write raises that generation (the circuit slot and the 9x9 catalogue both live in
     * {@code mInventory}), a reload raises it too, and the pattern search reads the same cached answer instead of rebuilding
     * the staging array per pattern.
     */
    @Test
    public void theSharedCatalogueIsCachedUnderItsOwnGeneration() {
        final String port = read(PORT);
        assertTrue("a cached answer must exist", port.contains("private ItemStack[] pe$sharedCache;"));
        assertTrue("keyed by a generation", port.contains("pe$sharedGenSeen"));
        final int slotWritten = port.indexOf("private void pe$slotWritten(int slot)");
        assertTrue("the choke point must raise it", port.indexOf("pe$sharedGen++;", slotWritten) > slotWritten);
        final int invalidate = port.indexOf("public final void pe$invalidate()");
        assertTrue("and a reload must raise it too", port.indexOf("pe$sharedGen++;", invalidate) > invalidate);
        // The old eager staging array is gone, and the pattern search reads the same cached answer.
        assertFalse("no staging array may survive", port.contains("ItemStack[] pe$sharedRaw()"));
        assertTrue("the pattern search shares the cache", port.contains("for (ItemStack shared : pe$sharedCached())"));
    }

    /**
     * <b>The not-consumed copies must survive the optimisation.</b> A {@code getItemInputs} that handed out the source
     * stacks instead of copies would let GregTech's in-place {@code stackSize} lowering eat the items the lease borrowed
     * from the network - which is exactly what "not consumed" means here. Asserted on the source because the slot is
     * unreachable from a test JVM.
     */
    @Test
    public void theNotConsumedStacksAreStillCopies() {
        final String port = read(PORT);
        final int slot = port.indexOf("public ItemStack[] getItemInputs()");
        assertTrue("the slot's answer must exist", slot > 0);
        assertTrue("a copy is what goes into the list", port.indexOf("there.copy()", slot) > slot);
        assertTrue("and the bus still refuses extraction from its faces", port.contains("public boolean allowPullStack("));
    }

    /**
     * <b>Diagnostics cost nothing while they are off.</b> Every {@code pe$debugInputs} call has to sit behind
     * {@code GTHatchConfig.patternDebug()}, because its argument is a concatenation that would otherwise be built on every
     * recipe check just to be dropped.
     */
    @Test
    public void theDebugLinesAreBuiltOnlyWhenDebugIsOn() {
        final String port = read(PORT);
        int at = port.indexOf("pe$debugInputs(");
        int checked = 0;
        while (at > 0) {
            if (port.startsWith("pe$debugInputs(String line)", at)) break; // the definition, not a call
            final int from = Math.max(0, at - 220);
            assertTrue("an unguarded pe$debugInputs call near offset " + at,
                port.substring(from, at)
                    .contains("GTHatchConfig.patternDebug()"));
            checked++;
            at = port.indexOf("pe$debugInputs(", at + 1);
        }
        assertTrue("the calls must actually be found", checked >= 5);
    }

    /** The whole file as text, found from the project root with the same fallbacks the other source tests use. */
    private static String read(String path) {
        for (String root : java.util.Arrays.asList(".", "..", "../..")) {
            final java.io.File file = new java.io.File(root, path);
            if (!file.isFile()) continue;
            final StringBuilder text = new StringBuilder();
            java.io.BufferedReader reader = null;
            try {
                reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(file), "UTF-8"));
                String line = reader.readLine();
                while (line != null) {
                    text.append(line)
                        .append('\n');
                    line = reader.readLine();
                }
            } catch (Exception e) {
                throw new AssertionError("cannot read " + file, e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Exception ignored) {
                        // The text is already in hand.
                    }
                }
            }
            return text.toString();
        }
        throw new AssertionError("file not found from any test root: " + path);
    }
}
