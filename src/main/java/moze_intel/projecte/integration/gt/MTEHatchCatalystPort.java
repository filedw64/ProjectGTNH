package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.util.GTUtility;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.nbthandlers.MTEHatchCatalysts;

/**
 * Role 10 of {@link HatchRole}: the catalyst hatch of GT++'s ExxonMobil chemical plant
 * ({@code MTEChemicalPlant}), which is <b>not</b> a GT hatch family this mod's block could ever be.
 *
 * <p><b>Why a subclass of the GT++ class and not a wrapper.</b> The host reads its catalysts with plain casts on the
 * concrete family: {@code mCatalystBuses} is an {@code ArrayList<MTEHatchCatalysts>}
 * ({@code MTEChemicalPlant.java:109}), it is filled only by that machine's own adder
 * ({@code addToMachineList} :541-551 hands the object to {@code addToMachineListInternal}, whose only type check is the
 * unchecked {@code (E)} cast at {@code GTPPMultiBlockBase.java:482/487/521}), and every read side iterates that very list
 * ({@code getCatalystInputs} :689-698). A subclass therefore passes all of them and nothing in GT++ has to be told this
 * mod exists.</p>
 *
 * <p><b>Which constructor, and what it fixes.</b> The parent has exactly two ({@code MTEHatchCatalysts.java:19-25}): the
 * registering one {@code (aID, aName, aNameRegional)} - never used by a port, it would burn a meta tile id on a block that
 * is never placed - and the per-block one {@code (aName, aDescription, aTextures)}, which is the one below. It fixes the
 * tier at {@code 0} and the slot count at {@code 16} in the parent's own body (:24), and the duplicate-type flag at
 * {@code false}, which is why {@link #pe$insert(ItemStack)} takes one catalyst type at a time. The array the parent
 * allocates is twice that ({@code MTEHatchNbtConsumable.java:33}, {@code aInputSlots * 2} = 32).</p>
 *
 * <p><b>The half the host reads is the <i>usage</i> half.</b> {@code getContentUsageSlots}
 * ({@code MTEHatchNbtConsumable.java:164-172}) walks {@code mInputslotCount..mTotalSlotCount-1}, i.e. slots 16..31; the
 * move from the input half into it is the parent's tick work ({@code onPostTick} :82-88 -> {@code tryFillUsageSlots}
 * :131-146, one item per usage slot, {@code moveItemFromStockToUsageSlots} :174-226). A port is never ticked by GregTech
 * (it is not the block's MTE, see {@link MTEHatchProjectEBase#pe$attachPort}), so {@link #pe$insert(ItemStack)} writes the
 * usage half itself and applies the parent's two rules - a valid catalyst, and no second type while one is present -
 * spelled out from the parent's own test (:182-185, :197-216).</p>
 *
 * <p><b>The role switch is enforced by moving the catalyst out of the half the host reads.</b>
 * {@code getContentUsageSlots()} is {@code final}, and the chemical plant calls it directly, so there is no read method to
 * gate. A port whose role is switched off therefore <b>parks</b> its usage half in the input half - which the host never
 * reads - and restores it when the role comes back ({@link #pe$tick(long)}, driven by
 * {@code MTEHatchProjectEBase.onPostTick}). Nothing is consumed, voided or copied on the way: the player's catalyst is
 * exactly where it was, in the same inventory, and a machine holding a parked port answers
 * {@code getCatalystInputs()} with no catalyst at all, which is what "the role is off" has to mean. A park that finds
 * the input half full keeps the rest in {@code pe$overflow} - a second parking place outside {@code mInventory}, so it is
 * just as unreadable to the host and the usage half empties either way - and restores it before the input half.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GregTech NBT path saves its
 * {@code mInventory} (the parent has no {@code saveNBTData} at all); the host writes <b>both halves</b> into its own
 * compound ({@link MTEHatchProjectEBase#NBT_CATALYST}) through {@link #pe$writeToNBT} - both, and the overflow under
 * {@link #NBT_OVERFLOW}, because a parked catalyst sits in the input half or in the overflow. The damage value travels
 * with the stack: {@code MTEChemicalPlant.setDamage} (:682-684) spends
 * the catalyst's durability through {@code ItemGenericChemBase.setCatalystDamage}, so a slot written without its tag would
 * hand the player a fresh catalyst back.</p>
 */
public class MTEHatchCatalystPort extends MTEHatchCatalysts implements HatchPort {

    /** Non-empty slots of the port, one compound each: absolute {@code slot} plus {@code item}. Both halves. */
    public static final String NBT_SLOTS = "slots";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";
    /**
     * The parking place of a park whose input half was full: one compound per stashed catalyst, {@code slot} being its
     * overflow index. Outside {@code mInventory}, so the host cannot read it any more than it can read the input half.
     */
    public static final String NBT_OVERFLOW = "overflow";

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    /**
     * Second parking place, sized like the usage half: parking needs one free slot per catalyst and the usage half holds at
     * most {@code getInputSlotCount()} of them, so input half and overflow together can always take a whole usage half.
     */
    private final ItemStack[] pe$overflow;

    void pe$collectOverflow(PeBatchOutputs contents) {
        contents.add(pe$overflow, null);
    }

    public MTEHatchCatalystPort(MTEHatchProjectEBase host, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchCatalysts.java:23-25: no meta tile id is registered, and the
        // tier (0) and slot count (16) are the parent's own - the registering constructor hard codes the same two.
        super("pe.catalyst", aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$overflow = new ItemStack[getInputSlotCount()];
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.CATALYST;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.CATALYST);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchCatalystPort(pe$host, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the two halves

    /** First usage slot: the parent's {@code mInputslotCount} ({@code MTEHatchNbtConsumable.java:156-158}). */
    private int pe$usageStart() {
        return getInputSlotCount();
    }

    /** One past the last usage slot: the parent's {@code mTotalSlotCount} (:160-162, {@code getInputSlotCount() * 2}). */
    private int pe$usageEnd() {
        return getInputSlotCount() * 2;
    }

    /** How many catalysts this port currently offers the host, i.e. how many usage slots are filled. */
    public final int pe$loaded() {
        int filled = 0;
        for (int i = pe$usageStart(); i < pe$usageEnd(); i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0) filled++;
        }
        return filled;
    }

    /**
     * Loads up to one catalyst stack, one item per usage slot, and answers how many items moved so the caller can take
     * exactly that many out of the player's hand.
     *
     * <p>Two rules, both the parent's: only a stack {@link #isItemValidForUsageSlot} accepts is taken (that is
     * {@code MTEHatchCatalysts.isItemValidForUsageSlot} :73-76 -> {@code MTEChemicalPlant.isCatalyst} :700-706), and a
     * second <em>type</em> is refused while one is already loaded - the parent's {@code mAllowDuplicateUsageTypes} is
     * {@code false} ({@code MTEHatchCatalysts.java:20}), which is the {@code !aFoundMatching ||
     * aAllowMultiOfSameTypeInUsageSlots} test of its own move ({@code MTEHatchNbtConsumable.java:197-216}). What is
     * reproduced here is that verdict, not the move: the port is never ticked, so nothing else would fill the usage half.
     * </p>
     */
    public int pe$insert(ItemStack stack) {
        if (!functional() || stack == null || stack.stackSize <= 0) return 0;
        if (!isItemValidForUsageSlot(stack)) return 0;
        for (int i = pe$usageStart(); i < pe$usageEnd(); i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0 && GTUtility.areStacksEqual(there, stack, true)) return 0;
        }
        int moved = 0;
        for (int i = pe$usageStart(); i < pe$usageEnd() && moved < stack.stackSize; i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0) continue;
            final ItemStack copy = stack.copy();
            copy.stackSize = 1;
            mInventory[i] = copy;
            moved++;
        }
        if (moved > 0) markDirty();
        return moved;
    }

    // ---------------------------------------------------------------- the tick the port does not get

    /**
     * The role switch, run from the host's tick - see the class doc. Two directions, and both are moves inside this
     * port's own array: switched off parks the usage half in the input half (which the host never reads), switched on
     * restores it into the usage half.
     */
    public final void pe$tick(long aTick) {
        if (pe$host == null) return;
        if (functional()) pe$restore(); else pe$park();
    }

    /**
     * Moves every usage slot into a free input slot, and - when that half is full - into the overflow. Never back into the
     * usage half and never voided, so the host reads an empty usage half whatever the input half happens to hold.
     */
    private void pe$park() {
        for (int i = pe$usageStart(); i < pe$usageEnd(); i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final int free = pe$freeInputSlot();
            if (free >= 0) {
                mInventory[free] = stack;
            } else {
                final int stashed = pe$freeOverflowSlot();
                // Left in the usage half rather than dropped; unreachable as long as the capacity invariant above holds.
                if (stashed < 0) return;
                pe$overflow[stashed] = stack;
            }
            mInventory[i] = null;
            markDirty();
        }
    }

    /**
     * Moves every parked input slot back into the usage half, one slot per stack - where {@link #pe$insert} put it - and the
     * overflow first, since those are the catalysts a full input half pushed aside.
     */
    private void pe$restore() {
        for (int i = 0; i < pe$overflow.length; i++) {
            final ItemStack stack = pe$overflow[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final int free = pe$freeUsageSlot();
            if (free < 0) break;
            mInventory[free] = stack;
            pe$overflow[i] = null;
            markDirty();
        }
        for (int i = 0; i < pe$usageStart(); i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0 || !isItemValidForUsageSlot(stack)) continue;
            final int free = pe$freeUsageSlot();
            if (free < 0) return;
            mInventory[free] = stack;
            mInventory[i] = null;
            markDirty();
        }
    }

    private int pe$freeInputSlot() {
        for (int i = 0; i < pe$usageStart(); i++) {
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) return i;
        }
        return -1;
    }

    private int pe$freeUsageSlot() {
        for (int i = pe$usageStart(); i < pe$usageEnd(); i++) {
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) return i;
        }
        return -1;
    }

    private int pe$freeOverflowSlot() {
        for (int i = 0; i < pe$overflow.length; i++) {
            final ItemStack there = pe$overflow[i];
            if (there == null || there.stackSize <= 0) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /**
     * Writes every non-empty slot - both halves, so a parked catalyst survives - and the overflow into the host's
     * compound: a stashed catalyst is exactly as much the player's as a loaded one.
     */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        final NBTTagList slots = new NBTTagList();
        for (int i = 0; i < pe$usageEnd(); i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            slots.appendTag(pe$entry(i, stack));
        }
        aNBT.setTag(NBT_SLOTS, slots);
        final NBTTagList overflow = new NBTTagList();
        for (int i = 0; i < pe$overflow.length; i++) {
            final ItemStack stack = pe$overflow[i];
            if (stack == null || stack.stackSize <= 0) continue;
            overflow.appendTag(pe$entry(i, stack));
        }
        aNBT.setTag(NBT_OVERFLOW, overflow);
    }

    private static NBTTagCompound pe$entry(int aSlot, ItemStack aStack) {
        final NBTTagCompound entry = new NBTTagCompound();
        entry.setInteger(NBT_SLOT, aSlot);
        // Vanilla's own writer: a catalyst is identified by its item plus its durability damage, and the ore dictionary
        // unification GTUtility.saveItem would additionally apply must not rewrite what the player loaded.
        entry.setTag(NBT_ITEM, aStack.writeToNBT(new NBTTagCompound()));
        return entry;
    }

    /** Reads it back; a slot index outside the array this port now has is dropped rather than clamped into it. */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        for (int i = 0; i < pe$usageEnd(); i++) mInventory[i] = null;
        final NBTTagList slots = aNBT.getTagList(NBT_SLOTS, 10);
        for (int k = 0; k < slots.tagCount(); k++) {
            final NBTTagCompound entry = slots.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            if (slot < 0 || slot >= pe$usageEnd()) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            mInventory[slot] = stack;
        }
        for (int i = 0; i < pe$overflow.length; i++) pe$overflow[i] = null;
        final NBTTagList overflow = aNBT.getTagList(NBT_OVERFLOW, 10);
        for (int k = 0; k < overflow.tagCount(); k++) {
            final NBTTagCompound entry = overflow.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            if (slot < 0 || slot >= pe$overflow.length) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            pe$overflow[slot] = stack;
        }
    }
}
