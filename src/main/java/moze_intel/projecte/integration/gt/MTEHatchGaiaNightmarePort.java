package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

import moze_intel.projecte.gameObjs.ObjHandler;

/**
 * {@link HatchRole#GAIA_NIGHTMARE} of {@link MTEHatchProjectEBase}: the <b>red matter katar and the two ingots</b> of row
 * 49 - terrasteel and the Gaia Ingot (盖亚魂锭) - held as real items in a hatch of this block.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchDaisyFieldPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape, same region API and the same owner-attach idiom: the port holds its block, is created lazily by it
 * ({@link MTEHatchProjectEBase#pe$gaiaPort()}) and answers {@link #functional()} from the block's own role switch, so a
 * port whose role is off keeps its place and does nothing ({@link HatchPort}). {@code disableSort} is on, because sorting
 * an input bus compacts items into the first slots and would shuffle the absolute indices below - slot 0 is the katar slot
 * and stays slot 0.</p>
 *
 * <p><b>The layout is one katar slot and nine input slots.</b> {@link #PE_KATAR_SLOT} is slot 0 and holds <b>a red matter
 * katar</b>, matched by <b>item identity</b> and not by size ({@link #pe$isKatar}: this mod's own {@code ObjHandler.rmKatar}
 * and nothing else - a stack of two would pass the same rule, which is what the code enforces); slots
 * {@link #PE_INPUT_START} to {@code + 8} hold the two ingots row 49 consumes. The accept rules below are the only way in:
 * the katar slot takes that one item and nothing else, an input slot takes one of the two ingots and nothing else, and the
 * block's own load path writes the array directly, so an old save is never filtered.</p>
 *
 * <p><b>{@link #pe$pending()} is loot that already exists.</b> When the ME output takes only part of one input's loot, the
 * rest is kept here - not re-rolled, not dropped - and saved under {@link #NBT_PENDING}, so a reload of the chunk resumes
 * the same emission instead of losing it. Only the conversion ({@link PeGaiaNightmareConversion}) writes that list, and it
 * only ever removes an entry it really emitted ({@code storePartial} ask-then-commit).</p>
 */
public class MTEHatchGaiaNightmarePort extends MTEHatchInputBus implements HatchPort {

    /**
     * Slot 0, and the whole gate of row 49: while this slot holds no red matter katar the conversion does nothing at all -
     * no consumption, no output ({@link PeGaiaNightmareConversion#pe$tick}).
     */
    public static final int PE_KATAR_SLOT = 0;
    /** The input area: nine slots, walked in order, one item consumed per tick out of the first one that holds one. */
    public static final int PE_INPUT_SLOTS = 9;
    /** First input slot; always {@link #PE_KATAR_SLOT} + 1, spelled out so the region reads as one piece. */
    public static final int PE_INPUT_START = PE_KATAR_SLOT + 1;
    /** The whole inventory: {@code 1 + 9} slots. */
    public static final int PE_SLOT_COUNT = PE_INPUT_START + PE_INPUT_SLOTS;
    /**
     * NBT list of the stacks that were rolled and are still owed to the ME output ({@link #pe$pending()}), written by
     * {@link #pe$writePending} into the block's own tag: a port is a child MTE, so the base tile would never save it.
     */
    public static final String NBT_PENDING = "peGaiaPending";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** Rolled loot the ME output has not taken yet, oldest first; see {@link #NBT_PENDING}. */
    private final List<ItemStack> pe$pending = new ArrayList<ItemStack>();

    public MTEHatchGaiaNightmarePort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // 与 MTEHatchDaisyFieldPort 同一个父类构造：库存就是这一段区域，所以传的是槽位数，不是 getSlots(tier)。
        super("pe.gaia_nightmare", aTier, PE_SLOT_COUNT, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        // 排序会把物品压到最前面的槽位，那会把卡塔纳槽和输入区的绝对下标打乱。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the region

    public final int pe$slotCount() {
        return PE_SLOT_COUNT;
    }

    /**
     * One past the last slot: the parent points this at {@code getSlots(mTier)}, which would turn a real slot of this
     * region into a ghost circuit slot ({@code MTEHatchInputBus}).
     */
    @Override
    public int getCircuitSlot() {
        return PE_SLOT_COUNT;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < PE_SLOT_COUNT;
    }

    // ---------------------------------------------------------------- the accept rules

    /** Whether the stack is this mod's own red matter katar ({@code ObjHandler.rmKatar}, registry name {@code pe_rm_katar}). */
    public static boolean pe$isKatar(ItemStack stack) {
        return stack != null && stack.stackSize > 0 && stack.getItem() == ObjHandler.rmKatar;
    }

    /**
     * The one accept rule of this port: slot {@link #PE_KATAR_SLOT} takes the katar alone, an input slot takes one of the
     * two ingots alone ({@link PeGaiaNightmareConversion#pe$isInput}), every other slot takes nothing.
     */
    public boolean pe$accepts(int slot, ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return false;
        if (slot == PE_KATAR_SLOT) return pe$isKatar(stack);
        if (slot >= PE_INPUT_START && slot < PE_SLOT_COUNT) return PeGaiaNightmareConversion.pe$isInput(stack);
        return false;
    }

    /** The button of a hatch slot in a container reads this; the automation path is {@link #allowPutStack}. */
    @Override
    public boolean isItemValidForSlot(int aIndex, ItemStack aStack) {
        return pe$accepts(aIndex, aStack);
    }

    /**
     * The automation path (GT's item handler, hoppers, AE export): this port's own accept rule <b>and</b> whatever the input
     * bus already refused (its facing, its circuit slot, a recipe filter), never this rule instead of it.
     */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return pe$accepts(aIndex, aStack)
            && super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
    }

    // ---------------------------------------------------------------- the slots

    /** The block this port belongs to, for the conversion's {@code storePartial} asks. */
    public final MTEHatchProjectEBase pe$host() {
        return pe$host;
    }

    /** Whether the katar slot holds the katar; the one question row 49 asks before every tick of work. */
    public boolean pe$hasKatar() {
        return mInventory != null && PE_KATAR_SLOT < mInventory.length && pe$isKatar(mInventory[PE_KATAR_SLOT]);
    }

    /** The stack in one input slot, or {@code null} for a slot that is empty or outside the region. */
    public ItemStack pe$inputAt(int slot) {
        if (mInventory == null || slot < PE_INPUT_START || slot >= PE_SLOT_COUNT || slot >= mInventory.length) return null;
        final ItemStack there = mInventory[slot];
        return there == null || there.stackSize <= 0 ? null : there;
    }

    /** The first input slot holding something, or {@code -1}: slots are walked in order, the daisy port's rule. */
    public int pe$firstInput() {
        if (mInventory == null) return -1;
        final int end = Math.min(PE_SLOT_COUNT, mInventory.length);
        for (int slot = PE_INPUT_START; slot < end; slot++) {
            final ItemStack there = mInventory[slot];
            if (there != null && there.stackSize > 0) return slot;
        }
        return -1;
    }

    /**
     * Takes exactly one item out of an input slot. Called only after the loot that item paid for reached the ME output -
     * in whole or in part, the rest then being in {@link #pe$pending()} - so nothing here can delete an item whose product
     * never left.
     */
    public void pe$consume(int slot) {
        if (mInventory == null || slot < PE_INPUT_START || slot >= PE_SLOT_COUNT || slot >= mInventory.length) return;
        final ItemStack there = mInventory[slot];
        if (there == null) return;
        there.stackSize--;
        if (there.stackSize <= 0) mInventory[slot] = null;
        markDirty();
    }

    // ---------------------------------------------------------------- the remainder

    /** Rolled loot the ME output has not taken yet, oldest first; the conversion appends and removes, nothing else does. */
    public List<ItemStack> pe$pending() {
        return pe$pending;
    }

    public int pe$pendingCount() {
        return pe$pending.size();
    }

    /**
     * Writes {@link #pe$pending()} into the block's tag under {@link #NBT_PENDING}, and only while there is something to
     * write: an empty remainder and an absent key stay one fact, so a save written before this row existed loads as "nothing
     * owed".
     */
    public void pe$writePending(NBTTagCompound host) {
        if (host == null || pe$pending.isEmpty()) return;
        final NBTTagList list = new NBTTagList();
        for (int i = 0; i < pe$pending.size(); i++) {
            final ItemStack stack = pe$pending.get(i);
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            stack.writeToNBT(entry);
            list.appendTag(entry);
        }
        host.setTag(NBT_PENDING, list);
    }

    /** Reads {@link #NBT_PENDING} back, replacing whatever this port holds; an absent key leaves an empty remainder. */
    public void pe$readPending(NBTTagCompound host) {
        pe$pending.clear();
        if (host == null || !host.hasKey(NBT_PENDING)) return;
        final NBTTagList list = host.getTagList(NBT_PENDING, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            final ItemStack stack = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
            if (stack != null && stack.stackSize > 0) pe$pending.add(stack);
        }
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.GAIA_NIGHTMARE;
    }

    /** A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.GAIA_NIGHTMARE);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchGaiaNightmarePort(pe$host, mTier, mDescriptionArray);
    }
}
