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
 * <b>Role 52's arcane workbench areas</b> ({@link HatchRole#AURA_CORE_ARCANE}): {@code N} areas of nine items each, where
 * {@code N} is the block's own {@link MTEHatchProjectEBase#pe$arcaneAreas()} - one on the dark matter hatch, three on the
 * red matter one and five on the pan-galactic one.
 *
 * <p><b>An area is a header plus a 3x9 pattern grid.</b> The header is the two slots every area needs before a single craft
 * in it can run: slot {@code 2*i} takes the Thaumcraft arcane workbench the craft is placed on
 * ({@link PeThaumcraftLink#pe$isArcaneWorkbench(ItemStack)}), and slot {@code 2*i+1} takes the "power" item
 * ({@link #pe$wandSlot(int)}). Which power item depends on the block - a casting wand
 * ({@link PeThaumcraftLink#pe$isWand(ItemStack)}) on the two lower tiers and a jarred node on the celestial one, where
 * {@link MTEHatchProjectEBase#pe$arcaneUsesNode()} is true and vis is infinite. The patterns of area {@code i} follow the
 * whole header, so slot {@code j} of area {@code i} is {@code pe$patternStart(areas, i) + j} - the same 3 rows x 9 columns
 * area the violent moon hatch and the two alchemy chambers lay out ({@link MTEHatchViolentMoonPort#PE_PATTERN_SLOTS}).</p>
 *
 * <p><b>Why the header sits before every area rather than beside it.</b> The pattern slots of an area are a contiguous run,
 * so one push can be mapped back to its area by arithmetic alone ({@link #pe$areaOfPatternSlot(int, int)}) and never by a
 * second pass over the inventory: {@code (slot - 2*areas) / 27}. A header per area is also what makes "this area has no
 * workbench" a fact of one slot instead of a shared flag between five areas.</p>
 *
 * <p><b>Two real hatches, modelled on {@link MTEHatchViolentMoonPort} and {@link MTEHatchAlchemyPatternPort}.</b> Same base
 * ({@code MTEHatchInputBus}), same constructor shape, same owner-attach idiom, same {@code disableSort}, same
 * {@link ICraftingProvider} contract. They are not in {@code mInputBusses}: {@link HatchRole.Target#PRIVATE_THAUMCRAFT} is
 * a private family whose host is not a GT multiblock, so {@code HatchRoles.pe$registerPort} answers every port of it with
 * its own {@code default:} branch ({@code HatchRoles.java:331}) and {@link MTEHatchProjectEBase#pe$attachPort} only files
 * the port in the block's own port map. Nothing here imports {@code thaumcraft.*}: every touch of the mod goes through
 * {@link PeThaumcraftLink} and {@link PeThaumcraftRecipes}.</p>
 */
public class MTEHatchThaumcraftArcanePort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of one ghost pattern area; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one ghost pattern area; three. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Slots in one area: {@code 3 * 9 = 27}, the violent moon area by definition. */
    public static final int PE_PATTERN_SLOTS = MTEHatchViolentMoonPort.PE_PATTERN_SLOTS;
    /** Header slots of one area: the workbench and the power item, in that order. */
    public static final int PE_HEADER_SLOTS = 2;
    /** The most areas this class lays out; five, the celestial tier ({@link MTEHatchProjectEBase#pe$arcaneAreas()}). */
    public static final int PE_AREAS_MAX = 5;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** The number of areas laid out, {@code 1..}{@link #PE_AREAS_MAX}. */
    private final int pe$areas;
    /** The slots last announced to the network, aligned by slot; a replaced {@code ItemStack} object is a changed pattern. */
    private final ItemStack[] pe$announced;
    /** Whether the last announcement saw this role switched on; switching it off has to be announced too. */
    private boolean pe$announcedOn;
    /** Why the last push (or the last area audit) refused to craft, or {@code null}; rendered by {@link PeAuraCoreArcane#pe$status}. */
    private String pe$refusalWhy;
    /** The area that refusal belongs to, or {@code -1} when it belongs to none. */
    private int pe$refusalArea = -1;

    public MTEHatchThaumcraftArcanePort(MTEHatchProjectEBase host, int areas, int aTier, String[] aDescription) {
        super("pe.thaumcraft.arcane." + pe$clampAreas(areas), aTier, pe$inventorySize(areas), aDescription,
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

    /** Header slots of the whole inventory: {@code 2 * areas}, i.e. 2 / 6 / 10 for 1 / 3 / 5 areas. */
    public static int pe$headerSlots(int areas) {
        return PE_HEADER_SLOTS * pe$clampAreas(areas);
    }

    /** The workbench slot of area {@code i}: {@code 2*i}. */
    public static int pe$workbenchSlot(int area) {
        return PE_HEADER_SLOTS * Math.max(0, area);
    }

    /** The power slot of area {@code i}: {@code 2*i + 1} - a wand, or the jarred node on a node tier. */
    public static int pe$wandSlot(int area) {
        return PE_HEADER_SLOTS * Math.max(0, area) + 1;
    }

    /** First slot of area {@code i}'s 3x9 pattern grid: {@code 2*areas + 27*i}. */
    public static int pe$patternStart(int areas, int area) {
        return pe$headerSlots(areas) + PE_PATTERN_SLOTS * Math.max(0, area);
    }

    /** Total inventory length: {@code 2*areas + 27*areas = 29*areas}, i.e. 29 / 87 / 145 for 1 / 3 / 5 areas. */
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

    /** {@link #pe$workbenchSlot(int)} of this port's own layout; a wrapper, not a second formula. */
    public final int pe$workbenchSlotOf(int area) {
        return pe$workbenchSlot(area);
    }

    /** {@link #pe$wandSlot(int)} of this port's own layout; a wrapper, not a second formula. */
    public final int pe$wandSlotOf(int area) {
        return pe$wandSlot(area);
    }

    public final int pe$patternStart(int area) {
        return pe$patternStart(pe$areas, area);
    }

    public final int pe$areaOfPatternSlot(int slot) {
        return pe$areaOfPatternSlot(pe$areas, slot);
    }

    /** Whether this block's areas are powered by a jarred node (infinite vis) instead of a wand. */
    public final boolean pe$usesNode() {
        return pe$host != null && pe$host.pe$arcaneUsesNode();
    }

    // ---------------------------------------------------------------- the header

    /** Whether area {@code area}'s workbench slot really holds an arcane workbench. */
    public final boolean pe$hasWorkbench(int area) {
        return PeThaumcraftLink.pe$isArcaneWorkbench(pe$slot(pe$workbenchSlotOf(area)));
    }

    /** Whether area {@code area}'s power slot holds what this block's tier asks for: a wand, or a jarred node. */
    public final boolean pe$hasPower(int area) {
        final ItemStack power = pe$slot(pe$wandSlotOf(area));
        return pe$usesNode() ? PeThaumcraftLink.pe$isJarNode(power) : PeThaumcraftLink.pe$isWand(power);
    }

    /** Whether one craft in area {@code area} can run at all: both header slots hold the right item. */
    public final boolean pe$headerReady(int area) {
        return pe$hasWorkbench(area) && pe$hasPower(area);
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
     * names is the one the player left in a specific slot, and guessing would run a different area's header against it.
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
     * <b>The gate on every slot.</b> A workbench slot takes the block item that places the arcane workbench, a power slot
     * takes the wand (or the jarred node, on a node tier) and a pattern slot takes encoded patterns only, whichever route
     * asked - the player's hand, a hopper, an AE2 export bus. {@link MTEHatchProjectEBase#pe$loadSlots} writes
     * {@code mInventory} directly, so a save is never filtered through here.
     *
     * <p><b>What a refusal does: nothing.</b> The line below returns without writing the slot and without handing the stack
     * back, because it cannot - a caller that already took the item out of the player's hand would lose it right here. So the
     * guarantee "no item is ever swallowed" lives one layer up: the window asks {@link #pe$accepts} before vanilla moves
     * anything ({@code PEGTHatchPatternContainer.ContentSlot#isItemValid}), and the face path is gated by
     * {@link #allowPutStack}. Every rule enforced below is a rule the window asks first, which is why this method stays a
     * plain "refuse and return" and never a partial write.</p>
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
     * <p><b>Public because two gates share it.</b> The port refuses here, and the window asks the same question before
     * vanilla's click can take the stack from the player ({@code PEGTHatchPatternContainer.ContentSlot#isItemValid}), so a
     * stack this method answers {@code false} for never leaves the player's hand in the first place.</p>
     */
    public boolean pe$accepts(int index, ItemStack stack) {
        if (stack == null || index < 0 || index >= pe$inventorySize()) return false;
        if (index >= pe$headerSlots()) return stack.getItem() instanceof ICraftingPatternItem;
        // 每区两格:偶数是工作台,奇数是大功率件(法杖或缸中节点),由本档决定要哪一种。
        if (index % PE_HEADER_SLOTS == 0) return PeThaumcraftLink.pe$isArcaneWorkbench(stack);
        return pe$usesNode() ? PeThaumcraftLink.pe$isJarNode(stack) : PeThaumcraftLink.pe$isWand(stack);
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
        // 头部槽的两问在端口自己身上（pe$hasWorkbench/pe$usesNode），只有 token 在 PeAuraCoreArcane。
        final String why = area < 0 ? "pattern outside every area"
            : !pe$hasWorkbench(area) ? PeAuraCoreArcane.PE_NO_WORKBENCH
                : pe$usesNode() ? PeAuraCoreArcane.PE_NO_NODE : PeAuraCoreArcane.PE_NO_WAND;
        pe$recordSkip(PE_SKIP_HEADER, fingerprint, "area " + area + ": " + why);
    }

    /** 可服务性那一条：字符串只在真的要记一条新的时候才拼（{@code pe$unservableWhy}），热路径上不碰。 */
    private void pe$noteServabilitySkip(int area, ICraftingPatternDetails details) {
        final long fingerprint = pe$fingerprint(area, pe$firstOutput(details));
        if (!pe$skipIsNew(PE_SKIP_SERVABILITY, fingerprint)) return;
        final String why = PeAuraCoreArcane.pe$unservableWhy(details);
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
     * <li>its own area's header holds the right items ({@link #pe$headerReady(int)}) - no workbench or no power item means
     * no craft in that area, however good the pattern is;</li>
     * <li>its declared product has a recipe row at all ({@link PeThaumcraftRecipes#pe$arcaneFor(ItemStack)} is empty for a
     * product nothing makes);</li>
     * <li>its declared inputs satisfy one of those rows, with the row's own product being the declared one
     * ({@link PeAuraCoreArcane#pe$servable}).</li>
     * </ol>
     *
     * <p>A pattern that passes but whose push is refused later - the wand happens to be short of vis this second, the ME
     * output is full - stays announced on purpose: those change every tick and are the push's business, where a refusal is
     * a "try me again" rather than an unservable pattern ({@code botania-waves-plan.md} §15).</p>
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
            // 不满足就不广播:这一区的头部槽没有工作台/大功率件,样板永远推不动。理由记进 pe$lastSkip（同一类同一个只拼一次）。
            if (area < 0 || !pe$headerReady(area)) {
                pe$noteHeaderSkip(area, pattern);
                continue;
            }
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                // 不满足就不广播:声明产物没有配方行,或声明输入命不中其中任何一行。
                if (details == null || !PeAuraCoreArcane.pe$servable(details)) {
                    pe$noteServabilitySkip(area, details);
                    continue;
                }
                craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.arcane.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push. The area is decided <b>here</b> and only by the pattern's own slot: a push naming a
     * pattern this port does not hold is refused before anything is read, and the rest is settled by
     * {@link PeAuraCoreArcane#pe$craft}, whose answer is handed straight back - {@code false} is "try me again" and AE2
     * restores the crafting table into the CPU's inventory rather than losing the task.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        if (pe$areaOfPattern(details) < 0) return false;
        try {
            return PeAuraCoreArcane.pe$craft(pe$host, this, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.arcane.push", t);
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
     * header slots are part of the answer, so switching the row off or pulling the workbench out is announced as well.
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
        return HatchRole.AURA_CORE_ARCANE;
    }

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}).
     * Thaumcraft itself is part of the answer: with the mod absent there is no workbench to place and no wand to store, so
     * every pattern would be advertised for a craft that can never run.
     */
    @Override
    public boolean functional() {
        return PeThaumcraftLink.pe$present() && pe$host != null && pe$host.pe$roleEnabled(HatchRole.AURA_CORE_ARCANE);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchThaumcraftArcanePort(pe$host, pe$areas, mTier, mDescriptionArray);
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
