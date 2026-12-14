package moze_intel.projecte.integration.gt;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * Role 42 of {@link HatchRole}: the pan-galactic block's <b>BloodMagic pattern</b> bus - 256 encoded patterns the ME
 * crafting CPU can order an altar product through, on the same block that plays every other role of the line.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchPatternInputPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape, the same slot formula and the same owner-attach idiom: the port holds this block, is created lazily
 * by the block ({@link MTEHatchProjectEBase#pe$bloodPatternPort()}) and answers {@link #functional()} from the block's own
 * role switch, so a port whose role is off keeps its place and does nothing ({@link HatchPort}).</p>
 *
 * <p><b>The formula is copied, not shared.</b> One encoded pattern region, then the circuit slot, then a shared
 * not-consumed catalogue, then nine slots per pattern - the arithmetic {@code MTEHatchPatternInputPort} writes down for
 * its own bus. It is repeated here on purpose: the two buses carry different roles and give this one its own readers, and
 * a shared helper would tie the pattern bus of a GT structure to one that never enters a GT structure at all (this role is
 * detached, see {@code MTEHatchProjectEBase#pe$detached}).</p>
 *
 * <p><b>It is an {@link ICraftingProvider}, and AE2 reaches it through the block.</b> AE2 collects providers from the grid
 * machine set - {@code CraftingGridCache#addNode} tests {@code machine instanceof ICraftingProvider} - and the machine of
 * this node is the block, because {@code MTEHatchProjectEBase#getProxy} builds the proxy against it. The block therefore
 * carries {@code ICraftingProvider} and forwards {@link #provideCrafting} here; {@code addCraftingOption} then names
 * <b>this port</b> as the {@code ICraftingMedium}, so {@link #pushPattern} and {@link #isBusy} are asked here directly,
 * exactly like {@code MTEHatchPatternInputPort} does it.</p>
 *
 * <p><b>Why it is not in {@code mInputBusses}.</b> Target {@link HatchRole.Target#PRIVATE_BLOOD_ALTAR} is a private family
 * whose host is a BloodMagic altar tile and not a GregTech machine: no structure check collects this port and
 * {@code HatchRoles.pe$registerPort} has no case for it.</p>
 */
public class MTEHatchBloodPatternPort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Nine not-consumed item slots per pattern, the same contract the pattern bus of the line follows. */
    public static final int PE_PER_PATTERN_SLOTS = 9;
    /** The shared not-consumed catalogue is 9x9, the shape {@code MTEHatchPatternInputPort} writes down. */
    public static final int PE_SHARED_COLUMNS = 9;
    public static final int PE_SHARED_ROWS = 9;
    public static final int PE_SHARED_SLOTS = PE_SHARED_COLUMNS * PE_SHARED_ROWS;
    /** Everything between the pattern region and the per-pattern regions: the circuit slot plus the shared 81. */
    public static final int PE_FLAT_AFTER_PATTERNS = 1 + PE_SHARED_SLOTS;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$patternCount;
    /**
     * 上一次告诉网络的那一份样板清单，按槽位对齐；比较用引用而不是 NBT，因为一次写入换掉的是整个 {@code ItemStack}
     * 对象（{@code PEGTHatchPatternContainer} 的槽位 {@code putStack} 交上来的就是新对象），所以"引用变了"正是
     * "样板变了"。
     */
    private final ItemStack[] pe$announced;
    /** 上一次告诉网络时这个角色是不是开着；关掉也要说一次，否则网络会一直记得这些样板。 */
    private boolean pe$announcedOn;

    public MTEHatchBloodPatternPort(MTEHatchProjectEBase host, int patternCount, int aTier, String[] aDescription) {
        // 与 MTEHatchPatternInputPort 同一个父类构造：库存长度恒等于 pe$inventorySize(patternCount)。
        super(
            "pe.blood_pattern." + patternCount,
            aTier,
            pe$inventorySize(patternCount),
            aDescription,
            new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$patternCount = patternCount;
        this.pe$announced = new ItemStack[patternCount];
        // 排序会把物品压到最前面的槽位，那会覆盖样板区并打乱下面每个绝对下标。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the slot formula

    /** First slot of the pattern region; always 0, spelled out so the formula reads as one piece. */
    public static int pe$patternStart() {
        return 0;
    }

    /** The circuit slot, right behind the patterns. */
    public static int pe$circuitSlot(int patternCount) {
        return patternCount;
    }

    /** First slot of the shared not-consumed catalogue: P+1. */
    public static int pe$sharedStart(int patternCount) {
        return patternCount + 1;
    }

    /** First slot of pattern {@code index}'s own nine slots: P+82 + index*9. */
    public static int pe$perPatternStart(int patternCount, int index) {
        return patternCount + PE_FLAT_AFTER_PATTERNS + index * PE_PER_PATTERN_SLOTS;
    }

    /** Total inventory length: 2642 for P=256. */
    public static int pe$inventorySize(int patternCount) {
        return patternCount + PE_FLAT_AFTER_PATTERNS + patternCount * PE_PER_PATTERN_SLOTS;
    }

    public final int pe$patternCount() {
        return pe$patternCount;
    }

    public final int pe$inventorySize() {
        return pe$inventorySize(pe$patternCount);
    }

    public final int pe$circuitSlot() {
        return pe$circuitSlot(pe$patternCount);
    }

    public final int pe$sharedStart() {
        return pe$sharedStart(pe$patternCount);
    }

    public final int pe$perPatternStart(int index) {
        return pe$perPatternStart(pe$patternCount, index);
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /**
     * Advertises every installed pattern to the network, with <b>this port</b> as the medium.
     *
     * <p>Called on the block for every provider the grid collects and again on every
     * {@code MENetworkCraftingPatternChange} ({@code CraftingGridCache#updatePatterns} clears its tables and calls
     * {@code provideCrafting} on each of them), so it is a burst of at most 256 pattern parses per change - never a per
     * tick cost. A pattern that cannot be parsed is skipped, one at a time: one broken pattern must not hide the other
     * 255, and nothing here may throw into AE2's grid thread.</p>
     *
     * <p><b>Nothing is filtered.</b> The altar's tier is a fact of the moment, and the tier that matters is the one at
     * the instant of the craft, so a pattern is advertised on the strength of being readable and refused in
     * {@link #pushPattern} with the reason (see {@code PeBloodMagicLink#pe$craft}). Filtering here would freeze today's
     * tier into the network's pattern cache and hide a pattern the player could run after upgrading the altar.</p>
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(pe$patternCount, inventory.length);
        for (int i = 0; i < size; i++) {
            final ItemStack pattern = inventory[i];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                if (details != null) craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.bloodpattern.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push: the whole stack it hands over is settled on the spot by
     * {@code PeBloodMagicLink#pe$craft}.
     *
     * <p><b>Honest refusals, and why {@code false} is the right answer.</b> AE2 restores the crafting table into the CPU's
     * inventory and keeps the task for the next tick when a push fails
     * ({@code CraftingCPUCluster#executeCrafting}), so {@code false} is "try me again", never "lost". It is answered when
     * this role is switched off, when there is no altar bound, when the table does not carry exactly one input stack (an
     * altar eats one kind of item at a time), when the pattern's input has no recipe this altar's tier can run, when the
     * pattern's declared output is not what that recipe yields, when the altar's tank cannot cover
     * {@code liquidRequired * stackSize} of the whole stack, and when the ME output refuses the product. Every one of
     * those leaves the network's items untouched; the reason is left in the block's status line.</p>
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        try {
            return PeBloodMagicLink.pe$craft(pe$host, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodpattern.push", t);
            return false;
        }
    }

    /**
     * Never busy: a push is <b>settled inside {@link #pushPattern}</b> - the recipe is resolved, the tank charged and the
     * product handed to the ME output before that call returns - so there is never a batch in flight that a second push
     * could collide with. AE2 reads {@code isBusy()} to decide whether it may send another pattern
     * ({@code CraftingCPUCluster#executeCrafting} skips a busy medium and records it), and a medium that finishes
     * synchronously has nothing to protect. "Cannot right now" is not busy-ness here: it is a refused push, which AE2
     * retries on its own clock.
     */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether the set of patterns the network should see differs from the one last announced, and records the new set.
     *
     * <p>Called by the block on its ten-tick blood tick; a {@code true} makes it post one
     * {@code MENetworkCraftingPatternChange}, which is the only way AE2 re-reads a provider's patterns
     * ({@code CraftingGridCache#updatePatterns}). It is a reference comparison per pattern slot - 256 field reads, no
     * allocation - so it can afford to run that often, while an <b>event</b> per write cannot: a player filling 256 slots
     * would re-scan every provider on the grid 256 times.</p>
     *
     * <p>The role bit is part of the answer: switching the role off has to be announced too, otherwise the network keeps
     * offering patterns that can no longer be pushed.</p>
     */
    public final boolean pe$patternsChanged() {
        final boolean on = functional();
        boolean changed = on != pe$announcedOn;
        pe$announcedOn = on;
        final ItemStack[] inventory = mInventory;
        for (int i = 0; i < pe$patternCount; i++) {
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
        return HatchRole.AMONK_HEART_PAN_GALACTIC;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.AMONK_HEART_PAN_GALACTIC);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchBloodPatternPort(pe$host, pe$patternCount, mTier, mDescriptionArray);
    }

    /** The circuit slot of the live count, one behind the pattern region. */
    @Override
    public int getCircuitSlot() {
        return pe$circuitSlot(pe$patternCount);
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$inventorySize();
    }
}
