package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/**
 * A2: where an encoded pattern goes, and the one write into an interface's pattern inventory.
 *
 * <p>Two things live here and nowhere else: the resolution order of a delivery that has no explicit target (the upload
 * map of the terminal first, then a unique name or coordinate match, then nothing), and the single write that puts the
 * pattern into the free slot of one interface. The map itself is not stored here - it is the host's compound
 * ({@link TerminalHost#UPLOAD_MAP_KEY}), passed in on every call, so this class keeps no state and cannot become a
 * second copy of what the terminal remembers.</p>
 *
 * <p>Every answer is a code instead of an exception or a silence, because each one is a line the player has to read
 * ({@link TerminalContainer#reportUpload}) and because a refused delivery must leave the pattern exactly where it was:
 * the only mutation this class performs is the one write below, after every check has passed.</p>
 */
final class PatternUploader {

    /** The pattern was written into the target interface. */
    static final int OK = 0;
    /** The source slot is empty, so there is nothing to deliver. */
    static final int NOTHING = 1;
    /** The source stack is not an encoded pattern. */
    static final int NOT_PATTERN = 2;
    /** Every pattern slot of the target holds a stack: nothing was written. */
    static final int FULL = 3;
    /** The player may not build on the network of the target, so the interface would refuse the write anyway. */
    static final int NO_BUILD = 4;
    /** The target is gone: broken, unloaded, detached, or no longer on this terminal's grid. */
    static final int GONE = 5;
    /** Neither the map nor a name/coordinate match named an interface. */
    static final int NONE_MATCH = 6;
    /** More than one interface answers to the key, and a coin flip is not a target. */
    static final int AMBIGUOUS = 7;
    /**
     * The target already holds this exact pattern. A second copy is the most common way an interface ends up with
     * duplicates - every re-encode of an unchanged recipe used to add one - and it is not a delivery the player asked
     * for twice, so nothing is written and the source keeps its pattern.
     */
    static final int DUPLICATE = 8;
    /**
     * The source slot holds a whole stack of patterns (the Ctrl+Shift encode puts one there and the player can put it
     * back). An interface pattern slot holds one pattern, so a delivery of ten would either drop nine or leave a stack
     * AE2 misreads. The player splits the stack first - nothing is lost on either side of the refusal.
     */
    static final int MULTIPLE = 9;

    /** Results of the two map operations, which have no target at all. */
    static final int MAP_STORED = 0, MAP_REMOVED = 1, MAP_FULL = 2, MAP_INVALID = 3;

    /** Entries one map may hold, and the length of one search key (the same cap the search field enforces). */
    static final int MAP_MAX = 128, KEY_MAX = 64;

    private PatternUploader() {}

    /** Whether {@code stack} is something a delivery may move at all. */
    static int check(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return NOTHING;
        return stack.getItem() instanceof ICraftingPatternItem ? OK : NOT_PATTERN;
    }

    /**
     * One resolution: either the interface to write into ({@code failure == }{@link #OK}), or the reason there is none.
     * {@code candidates} is the number of interfaces the key matched, and is what the ambiguity line reports.
     */
    static final class Target {
        final TerminalContainer.InterfaceRef ref;
        final int failure;
        final int candidates;

        Target(TerminalContainer.InterfaceRef ref, int failure, int candidates) {
            this.ref = ref;
            this.failure = failure;
            this.candidates = candidates;
        }
    }

    /**
     * The resolution order of the plan, in one place: (a) the map answers for this search key, (b) otherwise exactly one
     * interface whose label or position the key names, (c) otherwise the pattern has no unique target.
     *
     * <p>(a) is a hit or a failure, never a fallthrough: a map entry the network lost names one interface on purpose,
     * and guessing a second target on top of that would put the pattern somewhere the player did not ask for. (c) is
     * the caller's business - the container stages the pattern in the cache area - so both of its shapes are reported
     * as a null ref with a code of their own.</p>
     */
    static Target resolve(List<TerminalContainer.InterfaceRef> refs, NBTTagCompound map, String key) {
        String wanted = key == null ? "" : key.trim();
        if (map != null && !wanted.isEmpty()) {
            String stored = map.getString(wanted).trim();
            if (!stored.isEmpty()) {
                for (TerminalContainer.InterfaceRef ref : refs) if (stored.equals(ref.key())) return new Target(ref, OK, 1);
                return new Target(null, GONE, 0);
            }
        }
        List<TerminalContainer.InterfaceRef> hits = new ArrayList<>();
        if (!wanted.isEmpty())
            for (TerminalContainer.InterfaceRef ref : refs) if (ref.named(wanted)) hits.add(ref);
        if (hits.size() == 1) return new Target(hits.get(0), OK, 1);
        return hits.isEmpty() ? new Target(null, NONE_MATCH, 0) : new Target(null, AMBIGUOUS, hits.size());
    }

    /**
     * Writes {@code stack} into the first empty pattern slot of {@code ref} and answers {@link #OK}, or answers the
     * reason it wrote nothing. The whole stack goes into one empty slot - an occupied slot is never overwritten and no
     * slot is partially filled - so the pattern is either wholly delivered or wholly still in its source slot.
     */
    static int deposit(TerminalContainer.InterfaceRef ref, IGridNode node, EntityPlayer player, ItemStack stack) {
        int state = check(stack);
        if (state != OK) return state;
        if (stack.stackSize > 1) return MULTIPLE;
        if (ref == null || node == null || !node.isActive()) return GONE;
        IGrid grid = node.getGrid();
        // The checks are asked one by one instead of through InterfaceRef.usable, because each answer is its own line
        // in the chat: "gone" and "no BUILD permission" are different problems with different fixes.
        if (!ref.attached() || !ref.onGrid(grid)) return GONE;
        if (!ref.mayBuild(grid, player)) return NO_BUILD;
        IInventory patterns = ref.patterns();
        if (patterns == null) return GONE;
        if (holds(patterns, stack)) return DUPLICATE;
        int slot = freeSlot(patterns);
        if (slot < 0) return FULL;
        if (ref.dynamicRows()) {
            if (!patterns.isItemValidForSlot(slot, stack) || !ref.replace(slot, null, stack)) return GONE;
        } else patterns.setInventorySlotContents(slot, stack.copy());
        ref.dirty();
        return OK;
    }

    /**
     * True when {@code patterns} already holds this pattern. Identity is AE2's own: everything but the {@code author}
     * tag, which is the comparison {@code PatternHelper} itself makes (PatternHelper.java:70-72 removes the key before
     * building its own identity), so re-encoding a pattern written by another player still counts as the same one.
     */
    static boolean holds(IInventory patterns, ItemStack pattern) {
        for (int i = 0; i < patterns.getSizeInventory(); i++)
            if (samePattern(patterns.getStackInSlot(i), pattern)) return true;
        return false;
    }

    private static boolean samePattern(ItemStack a, ItemStack b) {
        if (a == null || b == null) return false;
        if (a.getItem() != b.getItem() || a.getItemDamage() != b.getItemDamage()) return false;
        if (a.stackSize != b.stackSize) return false;
        NBTTagCompound left = a.getTagCompound(), right = b.getTagCompound();
        if (left == right) return true;
        if (left == null || right == null) return false;
        NBTTagCompound x = (NBTTagCompound) left.copy(), y = (NBTTagCompound) right.copy();
        x.removeTag("author");
        y.removeTag("author");
        return appeng.util.Platform.NBTEqualityTest(x, y);
    }

    /** First empty slot of a pattern inventory, or -1 when all of them hold something. */
    static int freeSlot(IInventory patterns) {
        for (int i = 0; i < patterns.getSizeInventory(); i++) if (patterns.getStackInSlot(i) == null) return i;
        return -1;
    }

    /** Stores {@code key -> identity}; a full map refuses instead of dropping an entry the player already relies on. */
    static int mapPut(NBTTagCompound map, String key, String identity) {
        if (map == null || key == null || identity == null) return MAP_INVALID;
        String trimmed = key.trim();
        if (trimmed.isEmpty() || trimmed.length() > KEY_MAX || identity.isEmpty()) return MAP_INVALID;
        if (!map.hasKey(trimmed) && map.func_150296_c().size() >= MAP_MAX) return MAP_FULL;
        map.setString(trimmed, identity);
        return MAP_STORED;
    }

    /** Removes {@code key}; true when an entry was really removed. */
    static boolean mapRemove(NBTTagCompound map, String key) {
        if (map == null || key == null) return false;
        String trimmed = key.trim();
        if (trimmed.isEmpty() || !map.hasKey(trimmed)) return false;
        map.removeTag(trimmed);
        return true;
    }
}
