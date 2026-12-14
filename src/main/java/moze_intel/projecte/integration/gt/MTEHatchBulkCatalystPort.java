package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchBulkCatalystHousing;
import gregtech.api.util.GTUtility;

/**
 * Role 11 of {@link HatchRole}: the bulk catalyst housing of the quantum force transformer
 * ({@code MTEQuantumForceTransformer}), whose catalyst family is a <b>private enum</b> and not a GT family at all.
 *
 * <p><b>Why a subclass of the plain GT class.</b> The host types its list to the concrete class -
 * {@code catalystHounsings} is {@code private final ArrayList<MTEHatchBulkCatalystHousing>}
 * ({@code MTEQuantumForceTransformer.java:95}) - fills it only through its own adder (:649-658, guarded by that same
 * {@code instanceof}) and reads it in {@code validateRecipe} (:381-393) through {@code getItemStack()},
 * {@code getStoredCatalystMeta()} (:32-35) and {@code getItemCount()}. A subclass passes every one of those checks, so a
 * stock bulk housing and this port are indistinguishable to the machine.</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchBulkCatalystHousing.java:21-25}:
 * {@code name, description, textures, tier, itemCapacity}), never the registering
 * {@code (ID, name, nameRegional, tier, itemCapacity)} (:16-19), which would burn a meta tile id on a block that is never
 * placed. The capacity is GT's own: the stock hatch is registered with {@code Integer.MAX_VALUE}
 * ({@code LoaderMetaTileEntities.java:11012-11018}), i.e. the housing is bounded by the item's stack size and not by the
 * hatch, and the tier is the owning block's.</p>
 *
 * <p><b>The parent's state machine needs a tick, and a port is never ticked.</b>
 * {@code MTEHatchNonConsumableBase.onPostTick} (:236-282) is what keeps the two fields the transformer reads - it copies
 * {@code mInventory[0]} into its private {@code itemStack} (:243-245), merges further stacks up to the capacity (:250-259)
 * and keeps {@code itemCount}. GregTech ticks only the block's own MTE, so this port is driven from the host's tick
 * instead ({@link #pe$tick(long)}, called by {@code MTEHatchProjectEBase.onPostTick}), and {@link #pe$insert(ItemStack)}
 * writes that same pair of fields directly: a port has no automation and no GUI slot, so the slot-0 route the parent
 * expects can never happen for it, and writing the fields keeps the parent's own arithmetic out of the picture - which is
 * exactly what avoids counting a catalyst twice.</p>
 *
 * <p><b>The role switch is a read gate here, and it is enough in this direction.</b> The transformer asks the housing for
 * its catalyst, so a port whose role is off answers {@link #getItemStack()} {@code null} and {@link #getItemCount()}
 * {@code 0} while keeping what it holds; the machine then reports {@code no_catalyst} (:381-397) instead of running on a
 * catalyst the player switched off. The parent's {@code saveNBTData}/{@code loadNBTData} (:316-326) persist the pair
 * itself, which is why this port needs no NBT code of its own - the host writes the parent's compound
 * ({@link MTEHatchProjectEBase#NBT_BULK_CATALYST}).</p>
 */
public class MTEHatchBulkCatalystPort extends MTEHatchBulkCatalystHousing implements HatchPort {

    /** GT's own housing is registered with this capacity ({@code LoaderMetaTileEntities.java:11012-11018}). */
    public static final int PE_CAPACITY = Integer.MAX_VALUE;

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchBulkCatalystPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super("pe.bulk_catalyst", aDescription, new ITexture[0][0][0], aTier, PE_CAPACITY);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.BULK_CATALYST;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.BULK_CATALYST);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchBulkCatalystPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * Switched off answers {@code null} and nothing else: the housing keeps its catalyst, the machine does not see it
     * (see the class doc). The parent's field is not touched, so switching the role back on restores the answer at once -
     * no tick is needed to make the state consistent.
     */
    @Override
    public ItemStack getItemStack() {
        return functional() ? super.getItemStack() : null;
    }

    /** The same gate for the number the transformer uses as its parallel count (:391). */
    @Override
    public int getItemCount() {
        return functional() ? super.getItemCount() : 0;
    }

    // ---------------------------------------------------------------- the tick the port does not get

    /**
     * The parent's own state machine, run from the host's tick - see the class doc. Switched off means it does not run at
     * all: the housing keeps whatever it holds and reports none of it through the two getters above.
     */
    public final void pe$tick(long aTick) {
        if (!functional()) return;
        super.onPostTick(getBaseMetaTileEntity(), aTick);
    }

    // ---------------------------------------------------------------- hand loading

    /**
     * Loads catalysts into the pair of fields the transformer reads and answers how many items moved.
     *
     * <p>One type per housing, which is the parent's own rule: its {@code allowPutStack} (:336-343) accepts slot 0 only
     * while the slot holds nothing or the same stack, and its capacity - {@link #PE_CAPACITY} - never cuts a stack. The
     * merge arithmetic is the parent's too (:250-259): add to the count while the capacity and the stack limit allow.</p>
     */
    public int pe$insert(ItemStack stack) {
        if (!functional() || stack == null || stack.stackSize <= 0) return 0;
        if (!isValidItem(stack)) return 0;
        final int limit = Math.min(Math.min(getInventoryStackLimit(), stack.getMaxStackSize()), getItemCapacity());
        final ItemStack stored = super.getItemStack();
        final int count = super.getItemCount();
        if (stored == null || count <= 0) {
            final ItemStack copy = stack.copy();
            copy.stackSize = Math.min(limit, stack.stackSize);
            setItemStack(copy);
            setItemCount(copy.stackSize);
            pe$tick(0);
            return copy.stackSize;
        }
        if (!GTUtility.areStacksEqual(stored, stack)) return 0;
        final int room = limit - count;
        if (room <= 0) return 0;
        final int moved = Math.min(room, stack.stackSize);
        setItemCount(count + moved);
        pe$tick(0);
        return moved;
    }
}
