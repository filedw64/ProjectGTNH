package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.util.GTUtility;
import gregtech.common.items.ItemIntegratedCircuit;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchElementalDataOrbHolder;

/**
 * Role 12 of {@link HatchRole}: the <b>data orb repository</b> of GT++'s large elemental replicator
 * ({@code MTEElementalDuplicator.java:54}).
 *
 * <p><b>Why a subclass of the GT++ family.</b> The host types its list to that concrete class -
 * {@code private final ArrayList<MTEHatchElementalDataOrbHolder> mReplicatorDataOrbHatches}
 * ({@code MTEElementalDuplicator.java:57}) - and fills it only through its own private adder (:246-263), which tests
 * {@code instanceof MTEHatchElementalDataOrbHolder} (:254) and then hands the object to
 * {@code addToMachineListInternal} ({@code GTPPMultiBlockBase.java:482-555}); that method's only type test is the
 * unchecked {@code (E)} cast at :521 / :551, so a subclass passes everywhere. Every read is a plain cast as well:
 * {@code setupProcessingLogic} (:310-314) and {@code getStoredInputsForColor} (:340-345) iterate the list through
 * {@code validMTEList} ({@code ValidMTEList.java:27-36}, which keeps an entry only while {@code MetaTileEntity.isValid()}
 * answers {@code true} - {@code MetaTileEntity.java:161-164}, and that holds for a port because its base tile view
 * answers {@code getMetaTileEntity()} with the port itself, see
 * {@link MTEHatchProjectEBase#pe$portTileView}).</p>
 *
 * <p><b>Which constructor, and what it fixes.</b> The parent has two ({@code MTEHatchElementalDataOrbHolder.java:39-52}):
 * the registering one (:39-48), never used by a port because it would burn a meta tile id on a block that is never
 * placed, and the per-block one (:50-52) used below. It fixes the slot count at <b>17</b> in the parent's own body, and
 * the 17 slots are GT++'s own layout: <b>slots 0..15 are the orbs</b>, addressed by the circuit, and <b>slot 16 is the
 * circuit</b> itself ({@code getCircuitSlot()} :184-186 answers {@code getSlots(mTier)}, i.e. 16 for every tier of this
 * line - {@code MTEHatch.java:42-44}).</p>
 *
 * <p><b>The host reads one thing: {@code getOrbByCircuit()}.</b> The programmed circuit's damage picks the orb slot
 * (:143-155: {@code slot = aCirc.getItemDamage() - 1}, refused when {@code slot >= getSizeInventory() - 1}), and the
 * duplicator hands that stack to its recipe logic as the special slot item (:310-314). Every slot read goes through
 * {@code getBaseMetaTileEntity()}, i.e. through the port's tile view, which is what makes the port's own array the one
 * the host reads ({@link MTEHatchProjectEBase#pe$inventoryCall}: {@code getSizeInventory}, {@code getStackInSlot}).</p>
 *
 * <p><b>The role switch is a read gate.</b> {@code getOrbByCircuit()} answers {@code null} while the role is off, so the
 * duplicator's recipe check finds no orb and idles, and switching the role back on restores the answer at once - nothing
 * is moved, voided or copied on the way (same shape as {@code MTEHatchBulkCatalystPort.getItemStack}). The port keeps its
 * place in {@code mReplicatorDataOrbHatches} either way, which is what keeps the structure intact when a player flips a
 * switch ({@link HatchPort#functional()}).</p>
 *
 * <p><b>The circuit is loaded (and replaced) by hand, and that is the only way in this wave.</b> The port has no window
 * of its own: it is not a world tile and GregTech ticks and opens only the block's MTE. {@link #pe$insert(ItemStack)} is
 * therefore the whole loading route (driven by {@code MTEHatchProjectEBase.pe$dataInsert}), and it writes the circuit as
 * a <b>real</b> stack rather than GT's zero-amount ghost ({@code MetaTileEntity.java:544-553} stores
 * {@code GTUtility.copyAmount(0, stack)} for a measured circuit slot): a ghost of size 0 would be written back into
 * {@code mInventory} unchanged, and this port hands its content back to the player instead of keeping a phantom.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path saves its
 * {@code mInventory} (the parent's own {@code saveNBTData} :106-114 only chains to the super class and is never reached
 * from the world). The block therefore writes this port into its own compound
 * ({@link MTEHatchProjectEBase#NBT_DATA_ORB}) through {@link #pe$writeToNBT} - the player's orbs and the circuit
 * selection must survive a chunk unload, and nothing else would do it.</p>
 */
public class MTEHatchDataOrbPort extends MTEHatchElementalDataOrbHolder implements HatchPort {

    /** Non-empty slots of the port, one compound each: absolute {@code slot} plus {@code item}. Orbs and circuit. */
    public static final String NBT_SLOTS = "slots";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchDataOrbPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchElementalDataOrbHolder.java:50-52: no meta tile id is
        // registered, and the 17 slots are the parent's own literal (the registering constructor hard codes the same one).
        super("pe.data_orb", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.DATA_ORB;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.DATA_ORB);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchDataOrbPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the two regions of the parent's array

    /** How many orb slots this port offers: the parent's 17 minus the circuit slot (see the class doc). */
    public int pe$orbSlots() {
        return mInventory.length - 1;
    }

    /**
     * The circuit slot, i.e. the last of the parent's 17 slots. Spelled as {@code mInventory.length - 1} rather than the
     * parent's {@code getSlots(mTier)} (:184-186): the two agree on every tier of this line (16), and the parent's own
     * {@code allowPutStack}/{@code canInsertItem}/{@code canExtractItem} (:126-132, :158-176) already address this slot as
     * {@code mInventory.length - 1}, so the formula cannot disagree with the rest of the parent on a lower tier.
     */
    @Override
    public int getCircuitSlot() {
        return mInventory.length - 1;
    }

    /** The circuit the player loaded into the last slot, or {@code null} - what the host's orb selection is read from. */
    public ItemStack pe$circuit() {
        final ItemStack stack = mInventory[mInventory.length - 1];
        return stack == null || stack.stackSize <= 0 ? null : stack;
    }

    /**
     * Takes the circuit out and answers it, so a different one can be put in without voiding the old
     * ({@code MTEHatchProjectEBase.pe$dataInsert} hands it back to the player). Nothing happens while the slot is empty.
     */
    public ItemStack pe$takeCircuit() {
        final int slot = mInventory.length - 1;
        final ItemStack stack = mInventory[slot];
        if (stack == null || stack.stackSize <= 0) return null;
        mInventory[slot] = null;
        markDirty();
        return stack;
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * Switched off answers {@code null} and nothing else: the port keeps its orbs and its circuit, the host simply sees
     * no orb (see the class doc). The parent's fields are not touched, so switching the role back on restores the answer
     * at once - no tick is needed to make the state consistent.
     */
    @Override
    public ItemStack getOrbByCircuit() {
        return functional() ? super.getOrbByCircuit() : null;
    }

    // ---------------------------------------------------------------- hand loading

    /**
     * Loads one held stack into this port and answers how many items moved, so the caller can take exactly that many out
     * of the player's hand.
     *
     * <p>Two destinations, decided by the stack, and both follow the parent's own rules:</p>
     * <ul>
     * <li>An <b>integrated circuit</b> goes into the last slot, which is the only slot the parent accepts one in
     * ({@code allowPutStack} :126-132 / {@code canInsertItem} :158-167 test
     * {@code aIndex == mInventory.length - 1 && aStack.getItem() instanceof ItemIntegratedCircuit}). Exactly one item is
     * taken and an occupied slot answers {@code 0} - a different setting is a <em>swap</em>, which
     * {@link #pe$takeCircuit()} plus this call performs, never a second circuit in the same slot.</li>
     * <li>Anything the parent's own GUI filter accepts, i.e. a data orb
     * ({@code ItemList.Tool_DataOrb.isStackEqual(stack, false, true)}, the filter of its {@code buildUI} :210-213), goes
     * into the orb region 0..{@code pe$orbSlots()-1} - first merged into a matching stack, then into the free slots, the
     * same arithmetic as every GT hatch ({@code MTEHatchOutputBus.storePartial} :187-215).</li>
     * </ul>
     *
     * <p>The argument is <b>not</b> mutated: the caller takes the returned amount out of the player's hand itself, so a
     * half-loaded stack and the hand slot it lives in stay consistent.</p>
     */
    public int pe$insert(ItemStack stack) {
        if (!functional() || stack == null || stack.stackSize <= 0) return 0;
        if (stack.getItem() instanceof ItemIntegratedCircuit) {
            final int slot = mInventory.length - 1;
            final ItemStack there = mInventory[slot];
            if (there != null && there.stackSize > 0) return 0;
            // Written by hand instead of through the parent's setInventorySlotContents: that method stores a zero-amount
            // ghost for a measured circuit slot (MetaTileEntity.java:544-553) and the player would be left with a slot
            // that looks filled and holds nothing (see the class doc).
            mInventory[slot] = GTUtility.copyAmount(1, stack);
            markDirty();
            return 1;
        }
        if (!ItemList.Tool_DataOrb.isStackEqual(stack, false, true)) return 0;
        final int orbSlots = pe$orbSlots();
        final int limit = Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
        int left = stack.stackSize;
        for (int i = 0; i < orbSlots && left > 0; i++) {
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(there, stack)) continue;
            final int room = limit - there.stackSize;
            if (room <= 0) continue;
            final int moved = Math.min(room, left);
            there.stackSize += moved;
            left -= moved;
        }
        for (int i = 0; i < orbSlots && left > 0; i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0) continue;
            final ItemStack copy = stack.copy();
            copy.stackSize = Math.min(limit, left);
            mInventory[i] = copy;
            left -= copy.stackSize;
        }
        final int moved = stack.stackSize - left;
        if (moved > 0) markDirty();
        return moved;
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes every non-empty slot - orbs and circuit, so the orb selection survives - into the host's compound. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        final NBTTagList slots = new NBTTagList();
        for (int i = 0; i < mInventory.length; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_SLOT, i);
            // Vanilla's own writer, like every other tag this mod's ports save: GTUtility.saveItem would apply the ore
            // dictionary unification, and a data orb carries its element in its own tag - it must come back unchanged.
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
