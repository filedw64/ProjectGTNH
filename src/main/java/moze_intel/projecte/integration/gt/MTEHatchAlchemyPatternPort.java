package moze_intel.projecte.integration.gt;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * <b>One alchemy chamber's pattern area</b>: {@link HatchRole#SAGE_ALCHEMY_RED} (row 47) on the red matter block with one
 * area, {@link HatchRole#SOLAR_TRANSMUTE_CELESTIAL} (row 48) on the celestial one with two - so 27 or 54 slots.
 *
 * <p><b>No machine slots.</b> The violent moon hatch ({@link MTEHatchViolentMoonPort}) puts a real Botania machine in
 * front of each pattern area; a chamber has no machine of its own, because the machine is the bounded mana pool the block
 * is bound to. The whole inventory is therefore pattern area, and slot {@code j} of area {@code a} is
 * {@code a * 27 + j}, a 3 rows x 9 columns area read row by row (the violent moon area, {@link #PE_PATTERN_SLOTS}).</p>
 *
 * <p><b>Two areas on the celestial block, one on the red matter block.</b> Row 47 converts the plain infusion rows of the
 * pool; row 48 converts them in its first area and the alchemy-catalyst rows in its second
 * ({@link PeAlchemyChambers#pe$rows(int)}). Which area a push runs is decided by the bridge, not here - this class only
 * says how many areas exist and where each one starts.</p>
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchViolentMoonPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape, same owner-attach idiom, same {@code disableSort}, same {@link ICraftingProvider} contract and the
 * same laziness: the block creates the port ({@link MTEHatchProjectEBase#pe$alchemyPort()}) and the port answers
 * {@link #functional()} from the block's own role switch. It is not in {@code mInputBusses}: target
 * {@link HatchRole.Target#PRIVATE_BOTANIA} is a private family whose host is not a GT multiblock, so
 * {@code HatchRoles.pe$registerPort} has no case for it and {@link MTEHatchProjectEBase#pe$attachPort} only files it in
 * the block's own port map.</p>
 */
public class MTEHatchAlchemyPatternPort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of one ghost pattern area; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one ghost pattern area; three. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Slots in one area: {@code 3 * 9 = 27}, the violent moon area by definition. */
    public static final int PE_PATTERN_SLOTS = MTEHatchViolentMoonPort.PE_PATTERN_SLOTS;
    /** Areas of the red matter chamber (row 47): the plain infusion rows alone. */
    public static final int PE_AREAS_RED = 1;
    /** Areas of the celestial chamber (row 48): conversion first, alchemy second. */
    public static final int PE_AREAS_CELESTIAL = 2;
    /** The most areas this class lays out; two, the celestial tier. */
    public static final int PE_AREAS_MAX = PE_AREAS_CELESTIAL;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** The row this port fills; also the row {@link #functional()} asks the block about. */
    private final HatchRole pe$role;
    /** The number of 3x9 areas laid out, {@code 1..2}. */
    private final int pe$areas;
    /** The slots last announced to the network, aligned by slot; a replaced {@code ItemStack} object is a changed pattern. */
    private final ItemStack[] pe$announced;
    /** Whether the last announcement saw this role switched on; switching it off has to be announced too. */
    private boolean pe$announcedOn;

    public MTEHatchAlchemyPatternPort(MTEHatchProjectEBase host, HatchRole role, int areas, int aTier,
        String[] aDescription) {
        super("pe.alchemy." + pe$clampAreas(areas), aTier, pe$inventorySize(areas), aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$role = role == null ? HatchRole.SAGE_ALCHEMY_RED : role;
        this.pe$areas = pe$clampAreas(areas);
        this.pe$announced = new ItemStack[pe$inventorySize(this.pe$areas)];
        // Sorting would compact the patterns into the first slots and shuffle every absolute index below.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the slot formula

    /** The area count, {@code 1..}{@link #PE_AREAS_MAX}. */
    public static int pe$clampAreas(int areas) {
        return Math.max(1, Math.min(PE_AREAS_MAX, areas));
    }

    /** Total inventory length: {@code areas * 27}, i.e. 27 on row 47 and 54 on row 48. */
    public static int pe$inventorySize(int areas) {
        return pe$clampAreas(areas) * PE_PATTERN_SLOTS;
    }

    /** First slot of area {@code area}: {@code area * 27}. */
    public static int pe$areaStart(int area) {
        return Math.max(0, Math.min(PE_AREAS_MAX - 1, area)) * PE_PATTERN_SLOTS;
    }

    public final HatchRole pe$role() {
        return pe$role;
    }

    public final int pe$areaCount() {
        return pe$areas;
    }

    public final int pe$inventorySize() {
        return pe$inventorySize(pe$areas);
    }

    /** Slots of one area, always {@value #PE_PATTERN_SLOTS}. */
    public final int pe$areaSlots() {
        return PE_PATTERN_SLOTS;
    }

    /** The area a slot belongs to, {@code slot / 27}, or {@code -1} outside the inventory. */
    public final int pe$areaOf(int slot) {
        if (slot < 0 || slot >= pe$inventorySize()) return -1;
        return slot / PE_PATTERN_SLOTS;
    }

    // ---------------------------------------------------------------- the slot gate

    /**
     * <b>Encoded patterns only.</b> A pattern area holds {@code ICraftingPatternItem}s and nothing else, whichever route
     * asked - the player's hand, a hopper, an AE2 export bus. {@link MTEHatchProjectEBase#pe$loadSlots} writes
     * {@code mInventory} directly, so a save is never filtered through here.
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (aStack != null && !(aStack.getItem() instanceof ICraftingPatternItem)) return;
        super.setInventorySlotContents(aIndex, aStack);
    }

    /** The face path of the same gate; the parent still has the last word (front face, circuit slot, recipe filter). */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        if (aStack == null || !(aStack.getItem() instanceof ICraftingPatternItem)) return false;
        return super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /** Advertises every encoded pattern of every area to the network, with <b>this port</b> as the medium. */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        for (int i = 0; i < size; i++) {
            final ItemStack pattern = inventory[i];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                if (details != null) craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.alchemy.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push: the whole batch is settled on the spot by {@link PeAlchemyChambers#pe$craft}, and
     * {@code false} is "try me again" - AE2 restores the crafting table into the CPU's inventory and keeps the task for the
     * next tick, never "lost". Every refusal - the role switched off, nothing in the pushed stacks that any area converts,
     * a bound pool that cannot pay, the ME output refusing the product - is answered before anything is written.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        try {
            return PeAlchemyChambers.pe$craft(pe$host, this, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.alchemy.push", t);
            return false;
        }
    }

    /** Never busy: a push is settled inside {@link #pushPattern}, so no batch is ever in flight to collide with. */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether the pattern slots the network should see differ from the ones last announced, and records the new set.
     * Called by the block once a second; a {@code true} makes it post one {@code MENetworkCraftingPatternChange}. The role
     * bit is part of the answer, so switching the row off is announced too.
     */
    public final boolean pe$patternsChanged() {
        final boolean on = functional();
        boolean changed = on != pe$announcedOn;
        pe$announcedOn = on;
        final ItemStack[] inventory = mInventory;
        for (int i = 0; i < pe$announced.length; i++) {
            final ItemStack now = on && inventory != null && i < inventory.length ? inventory[i] : null;
            if (now != pe$announced[i]) {
                pe$announced[i] = now;
                changed = true;
            }
        }
        return changed;
    }

    /** The world of the block this port belongs to, or {@code null} while it is not in one. */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return pe$role;
    }

    /** A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(pe$role);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchAlchemyPatternPort(pe$host, pe$role, pe$areas, mTier, mDescriptionArray);
    }

    /** One past the last slot: the parent would otherwise turn a real pattern slot into a ghost circuit slot. */
    @Override
    public int getCircuitSlot() {
        return pe$inventorySize();
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$inventorySize();
    }
}
