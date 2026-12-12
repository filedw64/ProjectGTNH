package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.util.GTUtility;

/**
 * {@link HatchRole#ENDOFLAME_ARRAY_RED}'s <b>two material ports</b> (row 45): the fuel port that accepts anything with a
 * furnace burn time, and the dandelifeon port that accepts cell blocks.
 *
 * <p><b>One class, two instances, because only the accept rule differs.</b> The shape is
 * {@link MTEHatchDaisyFieldPort}'s - an ordinary {@code MTEHatchInputBus} of {@value #PE_SLOTS} slots with sorting disabled,
 * owned by the block, attached through the block's tile view and never collected by a structure check - so this class
 * extends it instead of copying it: the region API, the slot count, the {@code getCircuitSlot} fix and the save/load the
 * host already performs on {@code mInventory} all come from there, and the only thing that changes is
 * {@link #pe$mode}.</p>
 *
 * <p><b>AE2 and GT may push in.</b> Both ports are ordinary inventories, which is what lets a GT bus or an AE2 export bus
 * fill them; {@link #pe$accepts(ItemStack)} is the accept rule the module applies when it <em>consumes</em>, so an item it
 * cannot burn is left where it lies instead of being eaten.</p>
 *
 * <p><b>And the network may be pulled from.</b> A port remembers the <em>type</em> of the last stack inserted into it - a
 * size-1 template, its damage and NBT included - and {@link #pe$refillFromNetwork()} asks the grid for exactly what is
 * missing to fill the port ({@link #pe$missingToFull(ItemStack)}: the empty slots plus the room left in the stacks of that
 * type), once per call. The block drives it from its once-a-second block, and only while {@link HatchRole#DUAL_INPUT_ME}
 * is on: that role is this block's grid node, so "no cable, no pull" needs no second switch. There is no AE2 entry point of
 * its own here - it is role 3's ({@code MTEHatchStockingInputPort#pe$chargeItem} :1301-1313), made against the block's
 * own {@code AENetworkProxy} and {@code BaseActionSource} so AE2 attributes the extraction to this machine, exactly as it
 * attributes role 3's.</p>
 */
public class MTEHatchBotaniaManaPort extends MTEHatchDaisyFieldPort {

    /** The fuel port's mode: anything with a furnace burn time. */
    public static final int PE_MODE_FUEL = 0;
    /** The dandelifeon port's mode: Botania's cell block, the item the flower places and eats. */
    public static final int PE_MODE_CELL = 1;
    /** Slots of each of the two ports: the same 64 (8x8) the daisy field's material port has. */
    public static final int PE_SLOTS = 64;

    /**
     * The NBT key the remembered type rides under, inside this port's own tag - the one the host already writes for the
     * slots ({@code NBT_ENDOFLAME_FUEL_PORT} / {@code NBT_DANDELIFEON_CELL_PORT}), so no second top-level key exists.
     */
    public static final String NBT_TEMPLATE = "template";

    private final MTEHatchProjectEBase pe$owner;
    private final int pe$mode;
    /**
     * The <b>template</b>: a size-1 copy of the last stack inserted here, and the only thing a refill asks the network for.
     * It lives in a field of its own and <b>never</b> in {@code mInventory}, so {@link #pe$drainFuel} emptying the port -
     * or the player doing it by hand - cannot consume it (see {@link #pe$template()}).
     */
    private ItemStack pe$template;

    public MTEHatchBotaniaManaPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription,
        int mode) {
        super(host, slotCount, aTier, aDescription);
        this.pe$owner = host;
        this.pe$mode = mode;
    }

    /** {@link #PE_MODE_FUEL} or {@link #PE_MODE_CELL}. */
    public final int pe$mode() {
        return pe$mode;
    }

    /** Whether this port's module would consume that stack: a burnable item, or a cell block. */
    public final boolean pe$accepts(ItemStack stack) {
        return pe$mode == PE_MODE_FUEL ? PeEndoflameArray.pe$isFuel(stack) : PeBotaniaReach.pe$isCellBlock(stack);
    }

    /**
     * <b>One refuel pass</b>: burns items out of the region, in slot order, until {@code fuel} reaches {@code target} or
     * {@value PeEndoflameArray#PE_REFUEL_ITEMS} items have gone. Every item adds its <b>full</b> furnace burn time - no
     * {@code FUEL_CAP}, no halving - and answers the buffer the pass ends with, clamped to
     * {@link PeEndoflameArray#PE_FUEL_CAP} so one item with a huge burn time cannot outgrow the load clamp.
     */
    public final int pe$drainFuel(int fuel, int target) {
        if (mInventory == null || target <= 0) return Math.max(0, fuel);
        long buffer = Math.max(0, fuel);
        int taken = 0;
        for (int slot = 0; slot < mInventory.length && buffer < target && taken < PeEndoflameArray.PE_REFUEL_ITEMS;
            slot++) {
            while (buffer < target && taken < PeEndoflameArray.PE_REFUEL_ITEMS) {
                final ItemStack there = mInventory[slot];
                final int burn = PeEndoflameArray.pe$burnTicks(there);
                if (burn <= 0) break;
                there.stackSize--;
                if (there.stackSize <= 0) mInventory[slot] = null;
                buffer += burn;
                taken++;
            }
        }
        if (taken > 0) markDirty();
        return Math.min(PeEndoflameArray.PE_FUEL_CAP, (int) Math.min(Integer.MAX_VALUE, buffer));
    }

    /** How many cell blocks the region holds right now. */
    public final int pe$countCells() {
        if (mInventory == null) return 0;
        int cells = 0;
        for (int slot = 0; slot < mInventory.length; slot++) {
            final ItemStack there = mInventory[slot];
            if (there == null || !PeBotaniaReach.pe$isCellBlock(there)) continue;
            cells += Math.max(0, there.stackSize);
        }
        return cells;
    }

    /**
     * Consumes up to {@code want} cell blocks from the region, in slot order, and answers how many really left. The caller
     * asks {@link #pe$countCells()} first, so a round either has its whole bill or is not fired at all.
     */
    public final int pe$consumeCells(int want) {
        if (mInventory == null || want <= 0) return 0;
        int left = want;
        for (int slot = 0; slot < mInventory.length && left > 0; slot++) {
            final ItemStack there = mInventory[slot];
            if (there == null || !PeBotaniaReach.pe$isCellBlock(there)) continue;
            final int take = Math.min(left, there.stackSize);
            there.stackSize -= take;
            left -= take;
            if (there.stackSize <= 0) mInventory[slot] = null;
        }
        final int consumed = want - left;
        if (consumed > 0) markDirty();
        return consumed;
    }

    // ---------------------------------------------------------------- the template

    /**
     * <b>The template is remembered on insertion, whatever put the stack there</b> - a player, a GT bus, an AE2 export bus:
     * all of them write through {@code IInventory.setInventorySlotContents}, and this is that gate. A stack the module would
     * not accept ({@link #pe$accepts(ItemStack)}) is never remembered, so an item this port cannot burn cannot become the
     * type it stocks from.
     *
     * @param aStack the inserted stack, or {@code null} for "the slot was emptied"
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        super.setInventorySlotContents(aIndex, aStack);
        if (aStack != null && aStack.stackSize > 0 && isValidSlot(aIndex)) pe$rememberTemplate(aStack);
    }

    /**
     * Stores {@code stack}'s type as the template - item, damage and NBT, the whole identity minus its size - and does
     * nothing at all when the remembered type already is that one, so a bus pushing the same item in nine times a second
     * costs one comparison and no dirty flag.
     */
    private void pe$rememberTemplate(ItemStack stack) {
        if (!pe$accepts(stack)) return;
        if (pe$template != null && GTUtility.areStacksEqual(pe$template, stack)) return;
        pe$template = pe$one(stack);
        markDirty();
    }

    /**
     * The remembered type as a size-1 stack, or {@code null} while nothing was ever inserted.
     *
     * <p><b>Emptying the port by hand does not clear it.</b> The template is the type the player <em>chose</em>, and it has
     * to outlive the port running dry - that is exactly the moment a refill is needed - so neither a hand-emptied slot nor
     * the burn logic takes it away. Only inserting a different accepted type replaces it.</p>
     *
     * @return a copy, so a caller cannot reach the field through it
     */
    public final ItemStack pe$template() {
        return pe$template == null ? null : pe$template.copy();
    }

    /** A size-1 copy of {@code stack}: the identity a request is shaped from, never a second share of the port's stack. */
    private static ItemStack pe$one(ItemStack stack) {
        final ItemStack copy = stack.copy();
        copy.stackSize = 1;
        return copy;
    }

    /**
     * Writes the template into this port's own tag, under {@link #NBT_TEMPLATE}. Absent when there is no template, so an
     * old save and "nothing remembered yet" stay one fact.
     */
    public final void pe$writeTemplate(NBTTagCompound tag) {
        if (tag == null || pe$template == null) return;
        final NBTTagCompound template = new NBTTagCompound();
        pe$template.writeToNBT(template);
        tag.setTag(NBT_TEMPLATE, template);
    }

    /**
     * Reads it back as a size-1 template: an unregistered item loads as {@code null} and a missing key as "no template". A
     * loaded type this port no longer accepts is <b>not</b> refused here but at the next refill
     * ({@link #pe$templateForNetwork}), so a load stays a pure read of the save.
     */
    public final void pe$readTemplate(NBTTagCompound tag) {
        pe$template = null;
        if (tag == null || !tag.hasKey(NBT_TEMPLATE)) return;
        final ItemStack loaded = ItemStack.loadItemStackFromNBT(tag.getCompoundTag(NBT_TEMPLATE));
        if (loaded != null) pe$template = pe$one(loaded);
    }

    // ---------------------------------------------------------------- the native refill

    /**
     * <b>One refill attempt</b>: ask the grid for exactly what is missing to fill this port with the template, take it, and
     * place it. One extract per call and no loop of its own - the block calls this once a second, never once a tick.
     *
     * <p><b>Every quiet case returns before AE2 is touched at all</b>: no template (or a type this port no longer accepts,
     * which is dropped right there), a port that is already full ({@link #pe$missingToFull} answers {@code 0}), a block with
     * no tile to name, no proxy, an inactive proxy, and no action source. An <em>empty</em> grid is the one case that has to
     * ask: the extraction then answers {@code null} or {@code 0} and nothing is placed. None of these is an exception and
     * none of them logs - the one diagnostic below is for a genuine error, not for a network that is merely absent.</p>
     *
     * <p>The call is role 3's, unchanged ({@code MTEHatchStockingInputPort#pe$chargeItem} :1301-1313): a request shaped with
     * {@code AEApi.instance().storage().createItemStack(template)}, its size set to the shortfall, then
     * {@code IMEMonitor.extractItems(request, Actionable.MODULATE, source)}, where {@code source} is the block's own
     * {@code MachineSource} ({@link MTEHatchProjectEBase#pe$actionSource()}). The extraction therefore belongs to this
     * machine in AE2's own accounting, exactly as role 3's stock does.</p>
     *
     * @return how many items the network really gave, {@code 0} for every no-op
     */
    public final int pe$refillFromNetwork() {
        final ItemStack template = pe$templateForNetwork();
        if (template == null) return 0;
        final long missing = pe$missingToFull(template);
        if (missing <= 0) return 0;
        final MTEHatchProjectEBase host = pe$owner;
        if (host == null) return 0;
        final AENetworkProxy proxy = host.getProxy();
        if (proxy == null || !proxy.isActive()) return 0;
        final BaseActionSource source = host.pe$actionSource();
        if (source == null) return 0;
        try {
            // The same monitor role 3 reads; getStorage() throws while the node is off its grid.
            final IMEMonitor<IAEItemStack> monitor = proxy.getStorage().getItemInventory();
            final IAEItemStack request = AEApi.instance().storage().createItemStack(template);
            if (request == null) return 0;
            request.setStackSize(missing);
            final IAEItemStack got = monitor.extractItems(request, Actionable.MODULATE, source);
            if (got == null || got.getStackSize() <= 0) return 0;
            return pe$place(template, got.getStackSize());
        } catch (GridAccessException ignored) {
            // No grid right now (unloaded chunk, cable cut): the port keeps what it has and asks again next second.
            return 0;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.endoflame.port.refill", t);
            return 0;
        }
    }

    /**
     * The template, or {@code null} after dropping one this port no longer accepts (a save from a build whose fuel rule was
     * wider). Dropping costs one write and no log line: a stale template and its accept rule are both this port's business.
     */
    private ItemStack pe$templateForNetwork() {
        final ItemStack template = pe$template;
        if (template == null) return null;
        if (pe$accepts(template)) return template;
        pe$template = null;
        markDirty();
        return null;
    }

    /**
     * <b>The fill count</b>: how many items are missing to carry as many of {@code template} as this port can hold - one
     * {@link #pe$stackLimit(ItemStack)} for every empty slot, plus the room left in every existing stack of that exact type
     * (item, damage and NBT). A slot holding something else contributes nothing and is not asked to make room.
     */
    public final long pe$missingToFull(ItemStack template) {
        if (template == null || mInventory == null) return 0L;
        final int limit = pe$stackLimit(template);
        long missing = 0L;
        for (int slot = 0; slot < mInventory.length; slot++) {
            final ItemStack there = mInventory[slot];
            if (there == null) missing += limit;
            else if (GTUtility.areStacksEqual(there, template)) missing += Math.max(0, limit - there.stackSize);
        }
        return missing;
    }

    /** One stack of this type, bounded by the port's own inventory limit as well as by the item's. */
    private int pe$stackLimit(ItemStack template) {
        return Math.max(1, Math.min(getInventoryStackLimit(), template.getMaxStackSize()));
    }

    /**
     * Places {@code amount} of {@code template} into the port: the existing stacks of that type first, then the empty slots.
     * What it places is what the network really gave - the caller has already taken it, and {@link #pe$missingToFull} is
     * what sized the request - so the room is always found here.
     *
     * @return how many items were really placed
     */
    private int pe$place(ItemStack template, long amount) {
        if (mInventory == null || amount <= 0) return 0;
        final int limit = pe$stackLimit(template);
        long left = amount;
        for (int slot = 0; slot < mInventory.length && left > 0; slot++) {
            final ItemStack there = mInventory[slot];
            if (there == null || !GTUtility.areStacksEqual(there, template)) continue;
            final int room = limit - there.stackSize;
            if (room <= 0) continue;
            final int add = (int) Math.min(left, room);
            there.stackSize += add;
            left -= add;
        }
        for (int slot = 0; slot < mInventory.length && left > 0; slot++) {
            if (mInventory[slot] != null) continue;
            final int add = (int) Math.min(left, limit);
            final ItemStack placed = template.copy();
            placed.stackSize = add;
            mInventory[slot] = placed;
            left -= add;
        }
        final int placed = (int) (amount - left);
        if (placed > 0) markDirty();
        return placed;
    }

    /** Both ports answer for the row that owns them; a row switched off keeps its slots and does nothing. */
    @Override
    public HatchRole role() {
        return HatchRole.ENDOFLAME_ARRAY_RED;
    }

    @Override
    public boolean functional() {
        return pe$owner != null && pe$owner.pe$roleEnabled(HatchRole.ENDOFLAME_ARRAY_RED);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchBotaniaManaPort(pe$owner, pe$slotCount(), mTier, mDescriptionArray, pe$mode);
    }
}
