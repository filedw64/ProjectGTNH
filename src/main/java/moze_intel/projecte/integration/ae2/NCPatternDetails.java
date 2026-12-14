package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/**
 * W49: the NC ("not consumed") view of an encoded pattern.
 * <p>
 * An NC input is an ingredient a recipe needs but does not use up. AE2's pattern NBT has no room for such a flag: the
 * payload is a vanilla stack plus one int amount ({@code Count}, read back over vanilla's byte at
 * appeng/util/Platform.java:1812-1818 and written at :1820-1824), so the encoder stores an NC cell as an ordinary entry
 * whose amount is zero and {@link #isNC(IAEItemStack)} reads exactly that.
 * <p>
 * The input accessors differ on purpose, and the difference is load bearing:
 * <ul>
 * <li>{@link #getCondensedInputs()} drops the NC entries. That is the list the planner turns into tree nodes
 * (appeng/crafting/CraftingTreeProcess.java:139-141 one node per condensed input keyed by {@code part.getStackSize()},
 * :149-153 divides the remaining amount by that size, so a zero would be a division by zero), and it is also what the
 * CPU's "can this run" question reads (appeng/me/cluster/implementations/CraftingCPUCluster.java:764, :935). Dropping
 * them means the network never has to plan for an NC item: one copy in storage is enough.</li>
 * <li>{@link #getInputs()} leaves them out as well, as a null cell so the indices stay the delegate's. W49 raised each
 * NC entry to one item here, and that was wrong: this list is what the CPU leases from when it runs a pattern -
 * CraftingCPUCluster.java:808-836 walks it slot by slot and extracts what it finds there - but the inventory it
 * extracts from is the CPU's own (appeng/crafting/MECraftingInventory.java,
 * created empty at :56-66, extracting from {@code localCache} alone at :178-210), and that cache only ever holds the
 * condensed inputs the planner put there (CraftingTreeNode.java:312, CraftingTreeProcess.java:139-141,
 * CraftingCPUCluster.java:1029-1047). So a lease from there is a dead end: the copy is neither replenished
 * (CraftingCPUCluster.java:552-562 updateCPU only feeds the status monitors) nor kept (:973-1001 storeItems drains the
 * CPU inventory back into the network), the second craft of the same pattern extracts nothing, and the whole job rolls
 * back (:848-865). Nothing on the CPU side can express "borrowed for exactly one craft", so the NC entries leave both
 * lists and the interface leases them itself, one push at a time: {@link #ncInputs()} is its list and the lease is taken
 * in the pushPattern hook of moze_intel.projecte.mixins.ae2.InterfaceMixin, which hands it to
 * {@link NCProcessor} - that component leases the copy and records it on the interface's own tag, so the item can be
 * recovered later.</li>
 * <li>{@link #ncInputs()} returns the NC entries, each at exactly one item: what one push has to hand to the machine
 * standing next to the interface. Only this accessor exposes them, so nothing that walks a pattern's inputs - the
 * planner, the CPU, the pattern multiplier - ever sees a zero amount (appeng/util/PatternMultiplierHelper.java:17-26 and
 * :44-53 shift an amount until a bit is set, which never terminates at zero).</li>
 * </ul>
 * A pattern that is craftable cannot carry NC entries at all and is refused here: see the constructor. Everything else is
 * delegated unchanged: outputs, craftability, pattern identity, priority and the two substitution flags. See
 * {@link #equals(Object)} for the identity contract.
 * <p>
 * <b>What this class deliberately does not own:</b> the pattern binding (which GregTech controller runs it) and the
 * lease ledger both live in {@link NCProcessor}, which is their only source of truth - it binds the tag at
 * {@code CONTROLLER_KEY}, records each hand-over on the interface's own tag and reclaims from there. This class parses
 * a pattern and exposes its NC entries ({@link #ncInputs()}); it caches no binding and keeps no copy of the ledger, so
 * there is exactly one place to change when either of them moves.
 */
public final class NCPatternDetails implements ICraftingPatternDetails {

    private final ICraftingPatternDetails delegate;
    /** Delegate inputs with the NC entries nulled out, so the length and the indices stay the delegate's. */
    private final IAEItemStack[] inputs;
    /** Delegate condensed inputs, NC entries removed. */
    private final IAEItemStack[] condensedInputs;
    /** The NC entries at one item each: the interface's lease list, never handed to a planner. */
    private final IAEItemStack[] ncInputs;

    public NCPatternDetails(ICraftingPatternDetails delegate) {
        if (delegate == null) throw new IllegalArgumentException("No pattern to wrap");
        this.delegate = delegate;
        // Both lists are built once, like PatternHelper caches its own (appeng/helpers/PatternHelper.java:129-133):
        // they are read on every crafting job and on every pattern listing, and the arrays must stay shared with the
        // delegate's contents, not re-derived per call.
        final IAEItemStack[] rawInputs = delegate.getInputs();
        final IAEItemStack[] consumed = new IAEItemStack[rawInputs.length];
        final List<IAEItemStack> notConsumed = new ArrayList<>();
        boolean hasConsumed = false;
        for (int i = 0; i < rawInputs.length; i++) {
            final IAEItemStack entry = rawInputs[i];
            if (isNC(entry)) {
                // Copy: the delegate hands out its own cached array, so raising the size in place would rewrite the
                // real pattern and every other holder of it.
                final IAEItemStack lease = entry.copy();
                lease.setStackSize(1);
                notConsumed.add(lease);
            } else {
                // Nulled, not removed: the array keeps the delegate's length and indices, so a pattern without NC
                // arrives at the CPU exactly as it did before and a reader that walks slots still walks the same slots.
                consumed[i] = entry;
                hasConsumed |= entry != null;
            }
        }
        this.inputs = consumed;
        if (!notConsumed.isEmpty()) {
            // A workbench pattern has no way to express this at all: AE2 fills a real 3x3 InventoryCrafting from these
            // inputs (CraftingCPUCluster.java:822, CraftingTreeProcess.java:57-64) and re-runs the vanilla recipe on that
            // grid for the output (:901-905, getOutput), and it asks isValidItemForSlot(x, ...) per slot (:831-832). A
            // not-consumed ingredient either sits in the grid, where vanilla consumes it and the result stops matching,
            // or is left out, where the grid no longer matches the recipe. Refused loudly rather than mis-crafted.
            // This encoder also cannot produce such a pattern: the workbench path writes every cell through
            // TerminalContainer.patternTag(cell, false), which drops a zero-count cell instead of writing it.
            if (delegate.isCraftable()) throw new IllegalArgumentException(
                    "A not-consumed input cannot be used in a workbench pattern: AE2 maps its inputs by 3x3 slot index");
            // A pattern that is nothing but NC entries would give the CPU an empty table (CraftingCPUCluster.java:823)
            // and still pay out the outputs, i.e. free items. The encoder never writes one (TerminalContainer.encode
            // asks for one consumed input beside the NC cells), so this only catches a hand-written tag.
            if (!hasConsumed) throw new IllegalArgumentException(
                    "A pattern needs at least one consumed input beside its not-consumed inputs");
        }
        this.ncInputs = notConsumed.toArray(new IAEItemStack[0]);
        final List<IAEItemStack> condensed = new ArrayList<>();
        for (IAEItemStack entry : delegate.getCondensedInputs()) {
            if (!isNC(entry)) condensed.add(entry);
        }
        this.condensedInputs = condensed.toArray(new IAEItemStack[0]);
    }

    /**
     * The NC test of this segment: an input whose amount is zero.
     * <p>
     * The encoder writes such an entry as the item identity plus {@code Count 0} ({@code TerminalContainer.patternTag}),
     * which is the same zero GregTech marks a not-consumed ingredient with on its own recipe pages
     * (GT5-Unofficial-5.09.51.482 gregtech/nei/GTNEIDefaultHandler.java:546-548 reads {@code item.stackSize == 0}; the
     * surviving original amount is the {@code realStackSize} field at :514, assigned at :529) and the same zero this
     * terminal already carried as a ghost count (TerminalContainer.ghostCount).
     * <p>
     * Limits, so the lease knows what it inherits:
     * <ul>
     * <li>It cannot tell "GregTech says NC" from "the player typed 0 into a ghost" - in this encoder both mean the same
     * thing, which is what makes encoding work without GregTech loaded.</li>
     * <li>It is not {@code realStackSize}. That field lives in GregTech's recipe object, is never serialised into a
     * pattern, and can only be read through GregTech's NEI handler classes; a pattern has to replay from its own NBT
     * after a restart and must keep loading on a pack without GregTech, so the marker has to be in the pattern itself.
     * Resolving the real GregTech recipe - the way {@code GtCatalyst.isNotConsumed} does for the NEI bridge
     * (NeiTerminalBridge.java:283-289) - is not attempted, because the lease does not need it: GregTech only asks that
     * the marked ingredient be present in the machine, and one copy satisfies every craft count.</li>
     * <li>It says nothing about how many of the NC item a recipe wants: the lease is always exactly one
     * (see {@link #ncInputs()}).</li>
     * <li>A zero amount is "not meaningful" to AE2's stack bookkeeping (appeng/util/item/AEStack.java:111), so an NC
     * entry must never be routed through a storage list; that is another reason it only ever appears here, never in the
     * condensed form.</li>
     * </ul>
     */
    public static boolean isNC(IAEItemStack stack) {
        return stack != null && stack.getStackSize() <= 0;
    }

    @Override
    public ItemStack getPattern() {
        return delegate.getPattern();
    }

    @Override
    public boolean isValidItemForSlot(int slotIndex, ItemStack itemStack, World world) {
        return delegate.isValidItemForSlot(slotIndex, itemStack, world);
    }

    @Override
    public boolean isCraftable() {
        return delegate.isCraftable();
    }

    /** The consumed inputs: what the CPU may lease from its own inventory. NC cells are null (see the class comment). */
    @Override
    public IAEItemStack[] getInputs() {
        return inputs;
    }

    @Override
    public IAEItemStack[] getCondensedInputs() {
        return condensedInputs;
    }

    /**
     * The NC entries at one item each, or an empty array. Read only, like {@link #getInputs()}: the array is the one
     * built in the constructor and the entries are this instance's copies, so handing the array out cannot rewrite the
     * pattern the delegate parsed.
     */
    public IAEItemStack[] ncInputs() {
        return ncInputs;
    }

    /** True when this pattern leases at least one not-consumed item per push. */
    public boolean hasNC() {
        return ncInputs.length != 0;
    }

    @Override
    public IAEItemStack[] getCondensedOutputs() {
        return delegate.getCondensedOutputs();
    }

    @Override
    public IAEItemStack[] getOutputs() {
        return delegate.getOutputs();
    }

    @Override
    public boolean canSubstitute() {
        return delegate.canSubstitute();
    }

    @Override
    public boolean canBeSubstitute() {
        return delegate.canBeSubstitute();
    }

    @Override
    public ItemStack getOutput(InventoryCrafting craftingInv, World world) {
        return delegate.getOutput(craftingInv, world);
    }

    @Override
    public int getPriority() {
        return delegate.getPriority();
    }

    @Override
    public void setPriority(int priority) {
        delegate.setPriority(priority);
    }

    /**
     * AE2 identifies a pattern by its item stack (appeng/helpers/PatternHelper.java:292-312 hashes and compares an
     * AEItemStack built from the pattern item, with the {@code author} tag stripped) and keys its per-pattern maps and
     * caches by these two methods (CraftingGridCache.java:105, CraftingCPUCluster.java:135-136, CraftingContext.java:109),
     * so two wrappers of the same pattern have to answer equal and hash alike - comparing through the delegate gives
     * exactly the delegate's notion of sameness.
     * <p>
     * A wrapper never equals the bare delegate, and that direction is symmetric: PatternHelper.equals rejects another
     * class (:302), so {@code wrapper.equals(delegate)} and {@code delegate.equals(wrapper)} both answer false.
     * Delegating to the delegate's own hash cannot break the contract either way, because hash equality alone never
     * makes two objects equal.
     */
    @Override
    public int hashCode() {
        return delegate.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof NCPatternDetails other)) return false;
        return delegate.equals(other.delegate);
    }
}
