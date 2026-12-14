package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

/**
 * The decoherence matrix of {@link PeQuantumBeamRegistry} and the two-word role mask of {@link HatchRole}.
 *
 * <p><b>No save compatibility is tested, on purpose.</b> This build has never been released, so wave 25 widened
 * the mask from one {@code long} to a {@code long[]} with no legacy half: the pre-widening {@code int} key is
 * simply not read any more. {@code aMaskRoundTripsAndNoLegacyIntKeyIsRead} pins that, so a later "helpful"
 * fallback cannot be added back without a red test.</p>
 *
 * <p><b>Why the ledger is driven through its package-private half.</b> A claim is filed with a block
 * ({@code MTEHatchProjectEBase}) and a band belongs to a {@code World}, and this JVM has neither: constructing a
 * {@code MetaTileEntity} needs a formed GregTech tile and a {@code World} needs a running Forge server. The ledger itself
 * never asks what a claimant is - it keys claims by identity and stores beams opaquely ({@code claim} and its three
 * siblings narrow those same calls to their real types, and nothing else in the mod may call the wide ones) - so the whole
 * matrix is driven here with plain objects standing in for the blocks and for the two worlds. What this file therefore
 * does <b>not</b> cover is the wiring on the block: that a role switch reaches the table at all
 * ({@code MTEHatchProjectEBase#pe$syncQuantumBeam}, called from {@code pe$mutate} and from {@code onPostTick}) can only be
 * seen in game, and no test here pretends otherwise.</p>
 *
 * <p><b>Every test releases what it claimed,</b> in a {@code finally} block: the rule the class under test implements is
 * deliberately <em>not</em> scoped to a world, so one duplicate left behind would answer every later assertion in this
 * file with {@code false}.</p>
 */
public class PeQuantumBeamRegistryTest {

    /** The mask key, spelled out so the test pins it rather than borrowing the constant it checks. */
    private static final String MASK_KEY = "peRegisteredRoles";

    // ---------------------------------------------------------------- the widened mask

    /**
     * <b>One row, one bit — and the bits now live in two words.</b> The table has 67 rows; {@link HatchRole#bit()} is the
     * bit <em>inside</em> the word {@link HatchRole#word()} names, so row 64 sits at word 0 bit 63 and rows 65 / 66 / 67
     * at word 1 bits 0 / 1 / 2. A single {@code long} stopped being enough at row 65, which is why the mask is an array.
     */
    @Test
    public void everyRoleBitIsDistinct() {
        final HatchRole[] all = HatchRole.values();
        assertEquals(67, all.length);
        assertEquals("67 rows need two words", 2, HatchRole.words());
        final long[] seen = HatchRole.newMask();
        for (HatchRole role : all) {
            assertEquals("the word is the ordinal divided by 64", role.ordinal() >>> 6, role.word());
            assertEquals("the bit is the ordinal inside its word", 1L << (role.ordinal() & 63), role.bit());
            assertFalse("one row, one bit", HatchRole.has(seen, role));
            HatchRole.set(seen, role);
        }
        assertEquals("every row is set", all.length, countBits(seen));
        assertEquals("word 0 holds all 64 of its rows", -1L, seen[0]);
        assertEquals("word 1 holds exactly rows 65, 66 and 67", 0x7L, seen[1]);
    }

    /**
     * Rows 65 and 66 share a bit index with rows 1 and 2 but not a word: the appended rows must not make the old ones
     * read as set, which is the failure mode a single-{@code long} table would have had.
     */
    @Test
    public void theRowsPastTheFirstWordDoNotShareABitWithRowOne() {
        final long[] mask = HatchRole.newMask();
        HatchRole.set(mask, HatchRole.WIRELESS_SEND_BUS);
        HatchRole.set(mask, HatchRole.MANUAL_FLUID_INPUT);
        HatchRole.set(mask, HatchRole.WIRELESS_SEND_HATCH);
        assertEquals("word 0 holds only row 64", 0x8000000000000000L, mask[0]);
        assertEquals("word 1 holds rows 65 and 66", 0x3L, mask[1]);
        assertTrue("row 65 reads set", HatchRole.has(mask, HatchRole.MANUAL_FLUID_INPUT));
        assertTrue("row 66 reads set", HatchRole.has(mask, HatchRole.WIRELESS_SEND_HATCH));
        assertFalse("row 1 stays clear", HatchRole.has(mask, HatchRole.PATTERN_INPUT));
        assertFalse("row 2 stays clear", HatchRole.has(mask, HatchRole.MANUAL_INPUT_4X4));
        // 第 67 行（NYAR_TOUCH_NET，ordinal 66）落在第 1 字第 <b>2</b> 位，与第 3 行（DUAL_INPUT_ME，ordinal 2）同
        // 「字内位号」而不同字——这正是本测试要钉的性质。上面那个 0x3L 故意不动：本方法只显式置了 65/66 两行，
        // 把第 67 行也置进 mask 才是错的。这里另开一张 mask 单验它。
        final long[] withNyar = HatchRole.newMask();
        HatchRole.set(withNyar, HatchRole.NYAR_TOUCH_NET);
        assertEquals("row 67 sits in word 1", 1, HatchRole.NYAR_TOUCH_NET.word());
        assertEquals("row 67 takes bit 2 of its word", 1L << 2, withNyar[1]);
        assertEquals("setting row 67 writes nothing into word 0", 0L, withNyar[0]);
        assertFalse("row 3 shares row 67's bit index but not its word",
            HatchRole.has(withNyar, HatchRole.byIndex(2)));
    }

    /** Every bit of both words survives the codec, including the sign bit of each word. */
    @Test
    public void aMaskRoundTripsAndNoLegacyIntKeyIsRead() {
        final long[] all = HatchRole.newMask();
        for (HatchRole role : HatchRole.values()) HatchRole.set(all, role);
        final NBTTagCompound tag = new NBTTagCompound();
        HatchRole.pe$writeMask(tag, MASK_KEY, all);
        assertTrue("the word 0 key is written", tag.hasKey(MASK_KEY + "0"));
        assertTrue("the word 1 key is written", tag.hasKey(MASK_KEY + "1"));
        assertFalse("no single-long key", tag.hasKey(MASK_KEY));
        assertTrue("all 67 bits survive the codec", HatchRole.same(all, HatchRole.pe$readMask(tag, MASK_KEY)));

        final long[] sparse = HatchRole.newMask();
        HatchRole.set(sparse, HatchRole.PATTERN_INPUT);
        HatchRole.set(sparse, HatchRole.MANUAL_FLUID_INPUT);
        HatchRole.pe$writeMask(tag, MASK_KEY, sparse);
        assertTrue("a sparse mask round-trips too", HatchRole.same(sparse, HatchRole.pe$readMask(tag, MASK_KEY)));

        // The pre-widening int key is not a source any more (decision of wave 25, not an oversight).
        final NBTTagCompound legacy = new NBTTagCompound();
        legacy.setInteger(MASK_KEY, 0x7FFFFFFF);
        assertTrue("the legacy int key is ignored", HatchRole.isEmpty(HatchRole.pe$readMask(legacy, MASK_KEY)));
        assertTrue("a missing tag is no roles", HatchRole.isEmpty(HatchRole.pe$readMask(new NBTTagCompound(), MASK_KEY)));
        assertTrue("a null tag is no roles", HatchRole.isEmpty(HatchRole.pe$readMask(null, MASK_KEY)));
    }

    /** Set bits across every word. */
    private static int countBits(long[] mask) {
        int bits = 0;
        for (long word : mask) bits += Long.bitCount(word);
        return bits;
    }

    // ---------------------------------------------------------------- the decoherence matrix

    /** Two emitters on one frequency stop every frequency, not only the duplicated one. */
    @Test
    public void twoEmittersOnOneFrequencyDecohereEveryFrequency() {
        final String world = "two-emitters";
        final Object first = new Object();
        final Object second = new Object();
        try {
            claim(world, 5, true, first);
            assertTrue("one emitter is a working half", usable(world, 5));
            claim(world, 5, true, second);
            assertFalse(usable(world, 5));
            assertFalse("the duplication is not confined to its frequency", usable(world, 6));
            assertFalse(usable(world, 64));
            assertFalse("nor to the world it happened in", usable("two-emitters-elsewhere", 5));
        } finally {
            release(world, 5, true, first);
            release(world, 5, true, second);
        }
        assertTrue("both claims gone, the band is coherent again", usable(world, 5));
    }

    /** The same rule from the observing side. */
    @Test
    public void twoObserversOnOneFrequencyDecohereEveryFrequency() {
        final String world = "two-observers";
        final Object first = new Object();
        final Object second = new Object();
        try {
            claim(world, 5, false, first);
            assertTrue(usable(world, 5));
            claim(world, 5, false, second);
            assertFalse(usable(world, 5));
            assertFalse(usable(world, 9));
        } finally {
            release(world, 5, false, first);
            release(world, 5, false, second);
        }
        assertTrue(usable(world, 5));
    }

    /** One emitter next to one observer on the same frequency is the case the pair exists for. */
    @Test
    public void oneEmitterAndOneObserverOnOneFrequencyIsFine() {
        final String world = "pair";
        final Object emitter = new Object();
        final Object observer = new Object();
        try {
            claim(world, 5, true, emitter);
            claim(world, 5, false, observer);
            assertTrue(usable(world, 5));
            assertTrue(usable(world, 6));
        } finally {
            release(world, 5, true, emitter);
            release(world, 5, false, observer);
        }
    }

    /** A frequency claimed on one side only - and one claimed by nobody at all - is fine. */
    @Test
    public void aFrequencyClaimedOnOneSideOnlyIsFine() {
        final String world = "one-side";
        final Object block = new Object();
        try {
            claim(world, 9, true, block);
            assertTrue(usable(world, 9));
            assertTrue("nothing was ever claimed on that frequency", usable(world, 10));
        } finally {
            release(world, 9, true, block);
        }
    }

    /** Removing the duplicate restores everything, including the frequencies that were never duplicated. */
    @Test
    public void removingTheDuplicateRestoresEveryFrequency() {
        final String world = "removal";
        final Object first = new Object();
        final Object second = new Object();
        final Object observer = new Object();
        try {
            claim(world, 2, true, first);
            claim(world, 2, true, second);
            claim(world, 3, false, observer);
            assertFalse(usable(world, 2));
            assertFalse(usable(world, 3));
            release(world, 2, true, second);
            assertTrue(usable(world, 2));
            assertTrue(usable(world, 3));
        } finally {
            release(world, 2, true, first);
            release(world, 2, true, second);
            release(world, 3, false, observer);
        }
    }

    /**
     * A duplicate in a second dimension decoheres the first one as well; one emitter in each of two dimensions is two
     * halves of two bands and stays coherent, because a claim is counted inside the world it was filed in.
     */
    @Test
    public void aDuplicateInAnotherDimensionStillDecoheres() {
        final String here = "dim-here";
        final String there = "dim-there";
        final Object mine = new Object();
        final Object theirs = new Object();
        final Object theirSecond = new Object();
        try {
            claim(here, 5, true, mine);
            claim(there, 5, true, theirs);
            assertTrue("one per world is one half each", usable(here, 5));
            assertTrue(usable(there, 5));
            claim(there, 5, true, theirSecond);
            assertFalse("the other dimension's duplicate counts here", usable(here, 5));
            assertFalse(usable(there, 5));
        } finally {
            release(here, 5, true, mine);
            release(there, 5, true, theirs);
            release(there, 5, true, theirSecond);
        }
        assertTrue(usable(here, 5));
    }

    /**
     * The switch-off path: a duplicate is resolved by turning one of the two roles off, with the block staying exactly
     * where it is. The GUI's off is {@code PE_OP_DISABLE}, which keeps the role registered and clears only its active bit
     * ({@code MTEHatchProjectEBase#pe$applyFromGui}), so what the block does on that path is release the claim
     * ({@code pe$syncQuantumBeam}) - and the two claimants below stay alive and reachable for the whole test, which is
     * the point: the answer depends on the claim, never on whether the block still exists.
     */
    @Test
    public void switchingARoleOffRestoresEveryFrequencyWhileTheBlockStays() {
        final String world = "switch-off";
        final Object staying = new Object();
        final Object switchedOff = new Object();
        try {
            claim(world, 7, true, staying);
            claim(world, 7, true, switchedOff);
            assertFalse(usable(world, 7));
            // The switch: only the claim goes, the block object is untouched and still strongly held here.
            release(world, 7, true, switchedOff);
            assertTrue("every frequency, not only the one that was duplicated", usable(world, 7));
            assertTrue(usable(world, 8));
            // Switching the same row back on files the same claim again, which decoheres the band again.
            claim(world, 7, true, switchedOff);
            assertFalse(usable(world, 7));
            release(world, 7, true, switchedOff);
            assertTrue(usable(world, 7));
        } finally {
            release(world, 7, true, staying);
            release(world, 7, true, switchedOff);
        }
    }

    /** One block claiming twice - a post-tick re-file - is not a duplicate: the claim is a set, not a counter. */
    @Test
    public void theSameBlockClaimingTwiceIsNotADuplicate() {
        final String world = "idempotent";
        final Object block = new Object();
        try {
            claim(world, 3, true, block);
            claim(world, 3, true, block);
            claim(world, 3, true, block);
            assertTrue(usable(world, 3));
        } finally {
            release(world, 3, true, block);
        }
    }

    /**
     * One beam per (world, frequency), replaced on every publish, and none at all while the band is decohered.
     *
     * <p>An emitter claim is filed first, because a beam is only readable while one stands: that is the rule
     * {@code PeQuantumBeamRegistry#pe$poll} implements and the next test is about, and the claim here is the one a
     * switched-on role 31 files ({@code MTEHatchProjectEBase#pe$syncQuantumBeam}).</p>
     */
    @Test
    public void oneBeamPerFrequencyAndNoneWhileTheBandIsDecohered() {
        final String world = "beams";
        final Object emitter = new Object();
        final Object first = new Object();
        final Object second = new Object();
        try {
            claim(world, 4, true, emitter);
            PeQuantumBeamRegistry.pe$publish(world, 4, "beam-a");
            assertSame("beam-a", PeQuantumBeamRegistry.pe$poll(world, 4));
            assertNull("another frequency has no beam", PeQuantumBeamRegistry.pe$poll(world, 5));
            PeQuantumBeamRegistry.pe$publish(world, 4, "beam-b");
            assertSame("the last publish wins", "beam-b", PeQuantumBeamRegistry.pe$poll(world, 4));
            // A duplicate drops the stored beam, refuses the next one, and poll answers nothing either way: one rule,
            // three consequences of the same decoherence.
            claim(world, 4, false, first);
            claim(world, 4, false, second);
            assertNull(PeQuantumBeamRegistry.pe$poll(world, 4));
            PeQuantumBeamRegistry.pe$publish(world, 4, "beam-c");
            assertNull(PeQuantumBeamRegistry.pe$poll(world, 4));
            release(world, 4, false, second);
            PeQuantumBeamRegistry.pe$publish(world, 4, "beam-d");
            assertSame("coherent again, and the slot takes a new beam", "beam-d", PeQuantumBeamRegistry.pe$poll(world, 4));
            PeQuantumBeamRegistry.pe$publish(world, 4, null);
            assertNull("null clears the slot", PeQuantumBeamRegistry.pe$poll(world, 4));
        } finally {
            release(world, 4, true, emitter);
            release(world, 4, false, first);
            release(world, 4, false, second);
        }
    }

    /**
     * <b>A beam without a live emitter claim is not readable.</b> The payload is held strongly and the claims weakly, so
     * before this rule an emitter that was broken, unloaded or switched off between two of its own ticks left its beam in
     * the table for good, and an observer would have been fed by a machine that no longer exists.
     *
     * <p>The path under test is the switch-off / removal one: the emitter's claim is dropped and the block object itself
     * stays reachable for the whole test, so the answer depends on the claim and not on a garbage collection. The band is
     * coherent throughout - this is the stale payload, not decoherence - and a claim filed again must publish its own beam
     * instead of inheriting the old one.</p>
     */
    @Test
    public void aBeamWithoutALiveEmitterClaimIsNotReadable() {
        final String world = "stale-beam";
        final Object emitter = new Object();
        final Object observer = new Object();
        try {
            claim(world, 12, true, emitter);
            PeQuantumBeamRegistry.pe$publish(world, 12, "beam");
            assertSame("a live emitter makes the beam readable", "beam", PeQuantumBeamRegistry.pe$poll(world, 12));
            release(world, 12, true, emitter);
            assertTrue("the switch-off path leaves the band coherent", usable(world, 12));
            assertNull("and the beam of the machine that stopped emitting is not", PeQuantumBeamRegistry.pe$poll(world, 12));
            // The observing side never makes a beam readable: only the emitter's claim does.
            claim(world, 12, false, observer);
            assertNull("an observer alone reads nothing back", PeQuantumBeamRegistry.pe$poll(world, 12));
            release(world, 12, false, observer);
            // A claim filed again is a machine that must publish again before anything is read back.
            claim(world, 12, true, emitter);
            assertNull("the old payload is gone, not merely hidden", PeQuantumBeamRegistry.pe$poll(world, 12));
            PeQuantumBeamRegistry.pe$publish(world, 12, "new-beam");
            assertSame("a fresh publish is readable again", "new-beam", PeQuantumBeamRegistry.pe$poll(world, 12));
        } finally {
            release(world, 12, true, emitter);
            release(world, 12, false, observer);
        }
    }

    /** A frequency outside the range, and a question without a world, is never usable. */
    @Test
    public void aFrequencyOutsideTheRangeOrWithoutAWorldIsNeverUsable() {
        assertFalse(usable("range", 0));
        assertFalse(usable("range", PeQuantumBeamRegistry.PE_FREQUENCY_MAX + 1));
        assertFalse(usable(null, 1));
        assertTrue(usable("range", PeQuantumBeamRegistry.PE_FREQUENCY_MIN));
        assertTrue(usable("range", PeQuantumBeamRegistry.PE_FREQUENCY_MAX));
    }

    // ---------------------------------------------------------------- the two wide entry points under test

    private static void claim(Object world, int frequency, boolean emitter, Object block) {
        PeQuantumBeamRegistry.pe$claim(world, frequency, emitter, block);
    }

    private static void release(Object world, int frequency, boolean emitter, Object block) {
        PeQuantumBeamRegistry.pe$release(world, frequency, emitter, block);
    }

    private static boolean usable(Object world, int frequency) {
        return PeQuantumBeamRegistry.pe$usable(world, frequency);
    }
}
