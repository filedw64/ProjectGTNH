package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;

/**
 * Role 13 of {@link HatchRole}: the <b>data access hatch</b> of the four machines that read an assembly line recipe out
 * of the data sticks a player has programmed - {@code MTEAssemblyLine} (:68), {@code MTEDrillerBase} (:86),
 * {@code MTEDataBank} (:57) and {@code MTEAdvAssLine} (:110).
 *
 * <p><b>Why a subclass of GT's own hatch.</b> All four hosts type their list to the concrete family and dispatch on
 * {@code getMetaTileEntity()}: {@code MTEAssemblyLine.mDataAccessHatches} is
 * {@code ArrayList<MTEHatchDataAccess>} (:70) filled by {@code addDataAccessToMachineList} (:414-423, the
 * {@code instanceof} at :418), {@code MTEDrillerBase} does the same in its own adder (:732-741),
 * {@code MTEAdvAssLine} in :216-225, and {@code MTEDataBank.addDataBankHatchToMachineList} (:229-262) at :249-252. Every
 * read is a plain cast on that family: {@code getAssemblyLineRecipes()} (:207-209 and the three siblings),
 * {@code setActive(true)} on each hatch while the machine runs ({@code MTEAssemblyLine.java:387-389}) and the
 * {@code validMTEList} scans. A subclass therefore passes all of them and nothing in GT has to be told this mod
 * exists.</p>
 *
 * <p><b>Which constructor, and how many slots.</b> The per-block one ({@code MTEHatchDataAccess.java:47-49}), never the
 * registering {@code (ID, name, nameRegional, tier)} (:36-45) which would burn a meta tile id on a block that is never
 * placed. It is the constructor that decides the size, and its formula is GT's own: <b>4 slots on tier 4, 16 slots on
 * every other tier</b> ({@code aTier == 4 ? 4 : 16}). The three blocks of this line are tiers 6/7/8, so this port carries
 * <b>16</b> slots, one data stick each - the parent's inventory stack limit is 1 (:95-97) and it is the parent's number
 * that is used, not a constant of this mod.</p>
 *
 * <p><b>The role switch is a read gate.</b> The hosts ask the hatch for its recipes
 * ({@code getAssemblyLineRecipes()} :121-131, cached per inventory change at :115-119) and print/consume the answer. This
 * port answers an <b>empty</b> list while its role is off, so a machine next to a switched-off block sees exactly what it
 * sees next to a hatch with no data stick in it - and, unlike a dataless hatch, keeps what the player loaded for the day
 * the switch goes back on. Nothing is moved, voided or copied on the way (same shape as
 * {@code MTEHatchBulkCatalystPort.getItemStack}). The port keeps its place in the host's list either way, which is what
 * keeps the structure intact when a player flips a switch ({@link HatchPort#functional()}).</p>
 *
 * <p><b>Hand loading is the only route in this wave.</b> A port is not a world tile: GregTech ticks and opens only the
 * block's MTE, so the parent's own {@code onRightclick} (:76-80) window can never be reached for it.
 * {@link #pe$insert(ItemStack)} is therefore what the block's {@code pe$dataInsert} drives, and it takes exactly the
 * stack the parent's {@code getAssemblyLineRecipes()} would read, i.e. a data stick
 * ({@link ItemList#Tool_DataStick}, the same test the hosts use to recognise one, {@code MTEDrillerBase.java:698}) and
 * nothing else.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path saves its
 * {@code mInventory}. The block therefore writes this port into its own compound
 * ({@link MTEHatchProjectEBase#NBT_DATA_ACCESS}) through {@link #pe$writeToNBT}: the player's programmed sticks must
 * survive a chunk unload, and nothing else would do it.</p>
 */
public class MTEHatchDataAccessPort extends MTEHatchDataAccess implements HatchPort {

    /** Non-empty slots of the port, one compound each: absolute {@code slot} plus {@code item}. */
    public static final String NBT_SLOTS = "slots";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchDataAccessPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchDataAccess.java:47-49: no meta tile id is registered, and the
        // slot count is the parent's own tier formula (4 on tier 4, 16 everywhere else).
        super("pe.data_access", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.DATA_ACCESS;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.DATA_ACCESS);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchDataAccessPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * Switched off answers an empty list and nothing else: the port keeps its sticks and the four hosts simply read no
     * recipe from it (see the class doc). The parent's cache is left untouched - it is invalidated by a slot change
     * ({@code onContentsChanged} :114-119), not by a switch - so switching the role back on restores the answer at once,
     * with no tick and no rescan.
     */
    @Override
    public List<RecipeAssemblyLine> getAssemblyLineRecipes() {
        return functional() ? super.getAssemblyLineRecipes() : Collections.<RecipeAssemblyLine>emptyList();
    }

    // ---------------------------------------------------------------- hand loading

    /**
     * Loads one held stack of data sticks into this port and answers how many items moved, so the caller can take exactly
     * that many out of the player's hand.
     *
     * <p>Only a data stick is taken ({@link ItemList#Tool_DataStick}, the very test the hosts use themselves,
     * {@code MTEDrillerBase.java:698} / {@code MTEHatchDataAccess.getAssemblyLineRecipes} :125-127), and only one item
     * per slot: the parent's inventory stack limit is 1 (:95-97), so there is nothing to merge into and every free slot
     * takes exactly one stick. A programmed stick is a data stick like any other - its NBT is what the recipe search
     * reads ({@code AssemblyLineUtils.findALRecipeFromDataStick} :126), so the test ignores NBT on purpose.</p>
     *
     * <p>The argument is <b>not</b> mutated: the caller takes the returned amount out of the player's hand itself, so a
     * half-loaded stack and the hand slot it lives in stay consistent.</p>
     */
    public int pe$insert(ItemStack stack) {
        if (!functional() || stack == null || stack.stackSize <= 0) return 0;
        if (!ItemList.Tool_DataStick.isStackEqual(stack, false, true)) return 0;
        final int limit = Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
        int moved = 0;
        for (int i = 0; i < mInventory.length && moved < stack.stackSize; i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0) continue;
            final ItemStack copy = stack.copy();
            copy.stackSize = Math.min(limit, stack.stackSize - moved);
            mInventory[i] = copy;
            // The parent's cache is keyed to the inventory (:115-119): without this call the port would keep answering
            // with the recipe list of the slots it had before the player loaded a stick.
            onContentsChanged(i);
            moved += copy.stackSize;
        }
        if (moved > 0) markDirty();
        return moved;
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes every non-empty slot into the compound the host hands this method. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        final NBTTagList slots = new NBTTagList();
        for (int i = 0; i < mInventory.length; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_SLOT, i);
            // Vanilla's own writer: GTUtility.saveItem would apply the ore dictionary unification, and a programmed data
            // stick must come back with exactly the recipe tag it was written with.
            entry.setTag(NBT_ITEM, stack.writeToNBT(new NBTTagCompound()));
            slots.appendTag(entry);
        }
        aNBT.setTag(NBT_SLOTS, slots);
    }

    /** Reads it back; a slot index outside the array this port now has is dropped rather than clamped into it. */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        for (int i = 0; i < mInventory.length; i++) mInventory[i] = null;
        final NBTTagList slots = aNBT.getTagList(NBT_SLOTS, 10);
        for (int k = 0; k < slots.tagCount(); k++) {
            final NBTTagCompound entry = slots.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            if (slot < 0 || slot >= mInventory.length) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            mInventory[slot] = stack;
        }
    }
}
