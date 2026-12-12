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
 * <b>Role 53's crucible areas</b> ({@link HatchRole#AURA_CORE_CRUCIBLE}): {@code N} areas of nine items each, where
 * {@code N} is the block's own {@link MTEHatchProjectEBase#pe$crucibleAreas()} - none on the dark matter hatch, one on the
 * red matter one and three on the pan-galactic one, which is also why that hatch carries this row and the dark one does
 * not.
 *
 * <p><b>An area is one crucible slot plus a 3x9 pattern grid.</b> Slot {@code i} of area {@code i} takes the Thaumcraft
 * crucible the craft is boiled in ({@link PeThaumcraftLink#pe$isCrucible(ItemStack)}); the patterns of area {@code i} follow
 * the whole header, so slot {@code j} of area {@code i} is {@code pe$patternStart(areas, i) + j} - the same 3 rows x 9
 * columns area the arcane port next door lays out, and the same
 * {@link MTEHatchViolentMoonPort#PE_PATTERN_SLOTS}.</p>
 *
 * <p><b>A crucible needs no second header slot.</b> The arcane workbench needs a wand to pay its vis; a crucible craft pays
 * in aspects that the items themselves carry, so the only thing that has to be present is the crucible - the source of
 * those aspects is the crafting table's own contents ({@link PeAuraCoreCrucible#pe$craft}). That is also why this port is
 * one slot shorter per area than the arcane one: {@code 28*areas} against {@code 29*areas}.</p>
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchViolentMoonPort} and {@link MTEHatchAlchemyPatternPort}.</b> Same base
 * ({@code MTEHatchInputBus}), same constructor shape, same owner-attach idiom, same {@code disableSort}, same
 * {@link ICraftingProvider} contract. It is not in {@code mInputBusses}: {@link HatchRole.Target#PRIVATE_THAUMCRAFT} is a
 * private family whose host is not a GT multiblock, so {@code HatchRoles.pe$registerPort} answers every port of it with its
 * own {@code default:} branch ({@code HatchRoles.java:331}) and {@link MTEHatchProjectEBase#pe$attachPort} only files the
 * port in the block's own port map. Nothing here imports {@code thaumcraft.*}: every touch of the mod goes through
 * {@link PeThaumcraftLink} and {@link PeThaumcraftRecipes}.</p>
 */
public class MTEHatchThaumcraftCruciblePort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of one ghost pattern area; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one ghost pattern area; three. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Slots in one area: {@code 3 * 9 = 27}, the violent moon area by definition. */
    public static final int PE_PATTERN_SLOTS = MTEHatchViolentMoonPort.PE_PATTERN_SLOTS;
    /** Header slots of one area: the crucible alone. */
    public static final int PE_HEADER_SLOTS = 1;
    /** The most areas this class lays out; three, the celestial tier ({@link MTEHatchProjectEBase#pe$crucibleAreas()}). */
    public static final int PE_AREAS_MAX = 3;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** The number of areas laid out, {@code 1..}{@link #PE_AREAS_MAX}. */
    private final int pe$areas;
    /** The slots last announced to the network, aligned by slot; a replaced {@code ItemStack} object is a changed pattern. */
    private final ItemStack[] pe$announced;
    /** Whether the last announcement saw this role switched on; switching it off has to be announced too. */
    private boolean pe$announcedOn;
    /** Why the last push refused to craft, or {@code null}; rendered by {@link PeAuraCoreCrucible#pe$status}. */
    private String pe$refusalWhy;
    /** The area that refusal belongs to, or {@code -1} when it belongs to none. */
    private int pe$refusalArea = -1;

    public MTEHatchThaumcraftCruciblePort(MTEHatchProjectEBase host, int areas, int aTier, String[] aDescription) {
        super("pe.thaumcraft.crucible." + pe$clampAreas(areas), aTier, pe$inventorySize(areas), aDescription,
            new ITexture[0][0][0]);
        this.pe$host = host;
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

    /** Header slots of the whole inventory: {@code 1 * areas}, i.e. 1 / 3 for 1 / 3 areas. */
    public static int pe$headerSlots(int areas) {
        return PE_HEADER_SLOTS * pe$clampAreas(areas);
    }

    /** The crucible slot of area {@code i}: {@code i}, spelled out so the formula reads as one piece. */
    public static int pe$crucibleSlot(int area) {
        return Math.max(0, area);
    }

    /** First slot of area {@code i}'s 3x9 pattern grid: {@code areas + 27*i}. */
    public static int pe$patternStart(int areas, int area) {
        return pe$headerSlots(areas) + PE_PATTERN_SLOTS * Math.max(0, area);
    }

    /** Total inventory length: {@code areas + 27*areas = 28*areas}, i.e. 28 / 84 for 1 / 3 areas. */
    public static int pe$inventorySize(int areas) {
        final int clamped = pe$clampAreas(areas);
        return pe$headerSlots(clamped) + PE_PATTERN_SLOTS * clamped;
    }

    /**
     * <b>The inverse of {@link #pe$patternStart}</b>: the area a pattern slot belongs to, or {@code -1} for a header slot
     * and for any index outside this inventory. This is the only place the page layout is decoded.
     */
    public static int pe$areaOfPatternSlot(int areas, int slot) {
        final int clamped = pe$clampAreas(areas);
        final int header = pe$headerSlots(clamped);
        if (slot < header || slot >= pe$inventorySize(clamped)) return -1;
        return (slot - header) / PE_PATTERN_SLOTS;
    }

    public final int pe$areaCount() {
        return pe$areas;
    }

    public final int pe$inventorySize() {
        return pe$inventorySize(pe$areas);
    }

    public final int pe$headerSlots() {
        return pe$headerSlots(pe$areas);
    }

    /** {@link #pe$crucibleSlot(int)} of this port's own layout; a wrapper, not a second formula. */
    public final int pe$crucibleSlotOf(int area) {
        return pe$crucibleSlot(area);
    }

    public final int pe$patternStart(int area) {
        return pe$patternStart(pe$areas, area);
    }

    public final int pe$areaOfPatternSlot(int slot) {
        return pe$areaOfPatternSlot(pe$areas, slot);
    }

    // ---------------------------------------------------------------- the header

    /** Whether area {@code area}'s crucible slot really holds a crucible. */
    public final boolean pe$hasCrucible(int area) {
        return PeThaumcraftLink.pe$isCrucible(pe$slot(pe$crucibleSlotOf(area)));
    }

    /** The stack in one absolute slot of this port, or {@code null} for a missing slot. */
    public final ItemStack pe$slot(int slot) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || slot < 0 || slot >= inventory.length) return null;
        return inventory[slot];
    }

    /**
     * <b>The area the pushed pattern belongs to</b>, found by its <b>absolute slot</b> in this port's own inventory, or
     * {@code -1} when no area holds that very pattern. A push is never attributed to the first area: the pattern a push
     * names is the one the player left in a specific slot, and guessing would boil a different area's crucible for it.
     */
    public final int pe$areaOfPattern(ICraftingPatternDetails details) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || details == null) return -1;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        for (int slot = pe$headerSlots(); slot < size; slot++) {
            if (!pe$holdsPattern(slot, details)) continue;
            return pe$areaOfPatternSlot(slot);
        }
        return -1;
    }

    /**
     * Whether the stack in one slot <b>is</b> that very pattern: the encoded pattern item compares equal, and the stack
     * AE2 hands back in {@code pushPattern} is the one it was parsed from ({@code ICraftingPatternDetails#getPattern()}).
     */
    private boolean pe$holdsPattern(int slot, ICraftingPatternDetails details) {
        final ItemStack there = pe$slot(slot);
        if (there == null || !(there.getItem() instanceof ICraftingPatternItem)) return false;
        final ItemStack declared = details.getPattern();
        if (declared == null || declared.getItem() == null) return false;
        return there.getItem() == declared.getItem() && there.getItemDamage() == declared.getItemDamage()
            && ItemStack.areItemStackTagsEqual(there, declared);
    }

    // ---------------------------------------------------------------- the slot gate

    /**
     * <b>The gate on every slot.</b> A crucible slot takes the block item that places the crucible and a pattern slot takes
     * encoded patterns only, whichever route asked - the player's hand, a hopper, an AE2 export bus.
     * {@link MTEHatchProjectEBase#pe$loadSlots} writes {@code mInventory} directly, so a save is never filtered through
     * here.
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (aStack != null && !pe$accepts(aIndex, aStack)) return;
        super.setInventorySlotContents(aIndex, aStack);
    }

    /** The face path of the same gate; the parent still has the last word (front face, circuit slot, recipe filter). */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        if (aStack == null || !pe$accepts(aIndex, aStack)) return false;
        return super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
    }

    /**
     * Whether {@code stack} belongs in one absolute slot; see {@link #setInventorySlotContents(int, ItemStack)}.
     *
     * <p>Public for the same reason the arcane port's twin is: the window's {@code ContentSlot#isItemValid} asks this
     * <b>before</b> vanilla's click takes the stack out of the player's hand, and the refusal below can only return - it has
     * nothing to hand back.</p>
     */
    public boolean pe$accepts(int index, ItemStack stack) {
        if (stack == null || index < 0 || index >= pe$inventorySize()) return false;
        if (index >= pe$headerSlots()) return stack.getItem() instanceof ICraftingPatternItem;
        return PeThaumcraftLink.pe$isCrucible(stack);
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    // ---------------------------------------------------------------- why a pattern was not announced

    /** 状态行一行放得下的上限（字符）；超了截断——丢的是尾巴，不影响"哪一格"那半句。 */
    private static final int PE_SKIP_MAX = 120;
    /** 原因码：某一区的头部槽不齐。 */
    private static final int PE_SKIP_HEADER = 1;
    /** 原因码：头部齐了但样板本身不可服务（产物没有行 / 声明输入对不上 / 样板读不出）。 */
    private static final int PE_SKIP_SERVABILITY = 2;

    /** 上一次记下的跳过：原因码与指纹都不变就不重算字符串（provideCrafting 每次被网络问到都会跑）。 */
    private int pe$skipReason = -1;
    private long pe$skipFingerprint;
    /**
     * 最近一条<b>"这份样板为什么没被广播"</b>，面板的状态行直接读这一个字段，不用翻日志。只保最新一条、只落端口字段
     * （不新增包、不新增 NBT 键），退出重进丢失可以接受。
     */
    private String pe$lastSkip;

    public final String pe$lastSkip() {
        return pe$lastSkip;
    }

    /** 要不要重新拼一条：同一类原因 + 同一个产物已经记过就 false，调用方于是连字符串都不拼。 */
    private boolean pe$skipIsNew(int reason, long fingerprint) {
        return reason != pe$skipReason || fingerprint != pe$skipFingerprint;
    }

    private void pe$recordSkip(int reason, long fingerprint, String text) {
        pe$skipReason = reason;
        pe$skipFingerprint = fingerprint;
        pe$lastSkip = text == null || text.length() <= PE_SKIP_MAX ? text : text.substring(0, PE_SKIP_MAX - 1) + "…";
    }

    /** 一跳过就有的指纹：区 + 方块物品 id + 伤害值，全是整数运算，不拼字符串。 */
    private static long pe$fingerprint(int area, ItemStack stack) {
        final long id = stack == null || stack.getItem() == null ? 0L
            : net.minecraft.item.Item.getIdFromItem(stack.getItem());
        return (long) area * 1000003L + (id << 20) + (stack == null ? 0 : stack.getItemDamage());
    }

    /** 头部槽那一条：工作台缺就先说工作台，否则按档位说动力件（{@code no node} / {@code no wand}）。 */
    private void pe$noteHeaderSkip(int area, ItemStack pattern) {
        final long fingerprint = pe$fingerprint(area, pattern);
        if (!pe$skipIsNew(PE_SKIP_HEADER, fingerprint)) return;
        // 坩埚族只有一个头部格：缺了就是缺坩埚，没有档位之分（没有 node/wand 那两种说法）。
        final String why = area < 0 ? "pattern outside every area" : PeAuraCoreCrucible.PE_NO_CRUCIBLE;
        pe$recordSkip(PE_SKIP_HEADER, fingerprint, "area " + area + ": " + why);
    }

    /** 可服务性那一条：字符串只在真的要记一条新的时候才拼（{@code pe$unservableWhy}），热路径上不碰。 */
    private void pe$noteServabilitySkip(int area, ICraftingPatternDetails details) {
        final long fingerprint = pe$fingerprint(area, pe$firstOutput(details));
        if (!pe$skipIsNew(PE_SKIP_SERVABILITY, fingerprint)) return;
        final String why = PeAuraCoreCrucible.pe$unservableWhy(details);
        pe$recordSkip(PE_SKIP_SERVABILITY, fingerprint, "area " + area + ": " + (why == null ? "not servable" : why));
    }

    /** 一份样板的声明产物，只为了指纹；读不出来就 null（指纹退化成区，够去重了）。 */
    private static ItemStack pe$firstOutput(ICraftingPatternDetails details) {
        if (details == null) return null;
        final appeng.api.storage.data.IAEItemStack[] outputs = details.getOutputs();
        if (outputs == null) return null;
        for (int i = 0; i < outputs.length; i++) {
            if (outputs[i] == null) continue;
            final ItemStack stack = outputs[i].getItemStack();
            if (stack != null) return stack;
        }
        return null;
    }


    /**
     * <b>Advertises only what this port can really do</b> - the one gate that keeps AE2 from scheduling a job forever.
     *
     * <p>All three conditions must hold, and a pattern that fails any of them is <b>not</b> announced (the {@code continue}
     * at the top of the loop body and the two below it):</p>
     * <ol>
     * <li>its own area's crucible slot really holds a crucible ({@link #pe$hasCrucible(int)});</li>
     * <li>its declared product has a recipe row at all ({@link PeThaumcraftRecipes#pe$crucibleFor(ItemStack)} is empty for a
     * product nothing boils);</li>
     * <li>its declared inputs satisfy one of those rows - the first one is the catalyst, the rest melt into the aspect pool
     * the row asks for ({@link PeAuraCoreCrucible#pe$servable}).</li>
     * </ol>
     *
     * <p>A pattern that passes but whose push is refused later - the ME output is full this second - stays announced on
     * purpose: that changes every tick and is the push's business, where a refusal is a "try me again" rather than an
     * unservable pattern ({@code botania-waves-plan.md} §15).</p>
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        for (int slot = pe$headerSlots(); slot < size; slot++) {
            final ItemStack pattern = inventory[slot];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            final int area = pe$areaOfPatternSlot(slot);
            // 不满足就不广播:这一区的坩埚槽是空的,样板永远推不动。理由记进 pe$lastSkip（同一类同一个只拼一次）。
            if (area < 0 || !pe$hasCrucible(area)) {
                pe$noteHeaderSkip(area, pattern);
                continue;
            }
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                // 不满足就不广播:声明产物没有配方行,或声明输入(投入物 + 源质来源)命不中其中任何一行。
                if (details == null || !PeAuraCoreCrucible.pe$servable(details)) {
                    pe$noteServabilitySkip(area, details);
                    continue;
                }
                craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.crucible.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push. The area is decided <b>here</b> and only by the pattern's own slot: a push naming a
     * pattern this port does not hold is refused before anything is read, and the rest is settled by
     * {@link PeAuraCoreCrucible#pe$craft}, whose answer is handed straight back - {@code false} is "try me again" and AE2
     * restores the crafting table into the CPU's inventory rather than losing the task.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        if (pe$areaOfPattern(details) < 0) return false;
        try {
            return PeAuraCoreCrucible.pe$craft(pe$host, this, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.crucible.push", t);
            return false;
        }
    }

    /** Never busy: a push is settled inside {@link #pushPattern}, so no batch is ever in flight to collide with. */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether the slots the network should see differ from the ones last announced, and records the new set. Called by the
     * block once a second; a {@code true} makes it post one {@code MENetworkCraftingPatternChange}. The role bit and the
     * crucible slots are part of the answer, so switching the row off or pulling the crucible out is announced as well.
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
        if (changed) pe$clearRefusal();
        return changed;
    }

    // ---------------------------------------------------------------- the refusal line

    /** Records why a craft was refused, for the status line the block mirrors to its client. */
    public final void pe$refuse(String why, int area) {
        pe$refusalWhy = why;
        pe$refusalArea = area;
    }

    /** Forgets the recorded refusal; called by a settled craft and by any pattern change. */
    public final void pe$clearRefusal() {
        pe$refusalWhy = null;
        pe$refusalArea = -1;
    }

    /** The recorded refusal reason, or {@code null} when the last push settled (or none happened). */
    public final String pe$refusalWhy() {
        return pe$refusalWhy;
    }

    /** The area the recorded refusal belongs to, or {@code -1}. */
    public final int pe$refusalArea() {
        return pe$refusalArea;
    }

    /** The world of the block this port belongs to, or {@code null} while it is not in one. */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.AURA_CORE_CRUCIBLE;
    }

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}).
     * Thaumcraft itself is part of the answer: with the mod absent there is no crucible to place, so every pattern would be
     * advertised for a craft that can never run.
     */
    @Override
    public boolean functional() {
        return PeThaumcraftLink.pe$present() && pe$host != null
            && pe$host.pe$roleEnabled(HatchRole.AURA_CORE_CRUCIBLE);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchThaumcraftCruciblePort(pe$host, pe$areas, mTier, mDescriptionArray);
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
