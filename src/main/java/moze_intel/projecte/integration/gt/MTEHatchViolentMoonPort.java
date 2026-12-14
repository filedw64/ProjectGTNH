package moze_intel.projecte.integration.gt;

import java.util.Arrays;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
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
 * Role 51 of {@link HatchRole}: <b>Vazkii's violent moon</b> - the machines of Botania held as real items in a hatch of
 * this block, each with its own 3x9 ghost pattern area beside it, so the ME crafting CPU can order a petal, an elven
 * trade, a rune altar craft or a terrasteel plate run through this block.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchBloodPatternPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape, same owner-attach idiom, same {@code disableSort}: the port holds this block, is created lazily by it
 * ({@link MTEHatchProjectEBase#pe$violentMoonPort()}) and answers {@link #functional()} from the block's own role switch,
 * so a port whose role is off keeps its place and does nothing ({@link HatchPort}). Sorting an input bus compacts items
 * into the first slots and would shuffle every absolute index below.</p>
 *
 * <p><b>The slot formula: M machine slots, then a 3x9 pattern area behind each of them.</b> For {@code M = 1 / 2 / 4}
 * ({@link MTEHatchProjectEBase#pe$violentMoonSlots()}) that is {@code 28 * M} slots - 28 on the dark matter hatch, 56 on
 * the red matter one and 112 on the pan-galactic one:</p>
 * <ul>
 * <li>machine slot {@code i} is slot {@code i}, for {@code i < M};</li>
 * <li>pattern slot {@code j} of machine {@code i} is slot {@code M + i * 27 + j}, a 3 rows x 9 columns area read row by
 * row;</li>
 * <li>the end of the region is {@code M + M * 27}, which is also the circuit slot ({@link #getCircuitSlot()}), so no slot
 * of this port can be taken for a ghost circuit.</li>
 * </ul>
 *
 * <p><b>Which machine a slot accepts is a fact of the block, not of this class.</b> A machine slot takes an item whose
 * {@code PeBotaniaRecipes.pe$machineKind} is one of the kinds the block hands in ({@link MTEHatchProjectEBase#pe$violentMoonKinds()}):
 * the petal apothecary alone on the dark matter hatch, plus the elven gateway on the red matter one, plus the runic altar
 * and the terrasteel plate on the pan-galactic one. The gate sits in {@link #setInventorySlotContents(int, ItemStack)}
 * (the write path any holder uses) and in {@link #allowPutStack} (the face path), so an item of a kind this tier does not
 * allow never lands in a machine slot at all. Stacks are left alone: a slot holding 64 apothecaries is exactly what makes
 * {@code N = 64}.</p>
 *
 * <p><b>{@code N} and the parallel count are read from this inventory, computed elsewhere.</b>
 * {@link #pe$machineCount()} sums the stack sizes of the machine slots whose kind is the one
 * {@link #pe$machineKindPresent()} names, and clamps to 64; that method answers the kind of the first allowed machine
 * slot; the arithmetic that turns those into applications per push lives in
 * {@link PeViolentMoon#pe$parallelFor(int, int)}. Nothing here decides a recipe: the whole push is settled by
 * {@link PeViolentMoon}, which is also where every Botania recipe table is read.</p>
 *
 * <p><b>It is an {@link ICraftingProvider}, and AE2 reaches it through the block</b> - the same route role 42 takes:
 * {@code CraftingGridCache#addNode} collects providers from the grid machine set, the machine of this node is the block
 * ({@code MTEHatchProjectEBase#getProxy} builds the proxy against it), the block carries {@code ICraftingProvider} and
 * forwards {@link #provideCrafting} here, and {@code addCraftingOption} then names <b>this port</b> as the
 * {@code ICraftingMedium} so {@link #pushPattern} and {@link #isBusy} are asked here directly.</p>
 *
 * <p><b>Why it is not in {@code mInputBusses}.</b> Target {@link HatchRole.Target#PRIVATE_BOTANIA} is a private family
 * whose host is not a GT multiblock at all: no structure check collects this port, {@code HatchRoles.pe$registerPort} has
 * no case for it and {@code MTEHatchProjectEBase#pe$attachPort} only files it in this block's own port map.</p>
 */
public class MTEHatchViolentMoonPort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of one machine's ghost pattern area; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one machine's ghost pattern area; three, so one machine's patterns never reach its neighbour's. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Slots in one machine's pattern area: {@code 3 * 9 = 27}. */
    public static final int PE_PATTERN_SLOTS = PE_PATTERN_ROWS * PE_PATTERN_COLUMNS;
    /** Slots one machine costs in the region: its own slot plus its pattern area. */
    public static final int PE_SLOTS_PER_MACHINE = 1 + PE_PATTERN_SLOTS;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$machineSlots;
    /** The {@code PeBotaniaRecipes.PE_MACHINE_*} kinds this block accepts, copied so the block's array cannot change it. */
    private final int[] pe$allowedKinds;
    /**
     * 上一次告诉网络的那一份槽位清单，按槽位对齐；比较用引用而不是 NBT，因为一次写入换掉的是整个 {@code ItemStack}
     * 对象，所以"引用变了"正是"样板变了"。
     */
    private final ItemStack[] pe$announced;
    /** 上一次告诉网络时这个角色是不是开着；关掉也要说一次，否则网络会一直记得这些样板。 */
    private boolean pe$announcedOn;
    /**
     * <b>本模块上一次拒绝的那一推的理由</b>，以及它属于哪一区（机器下标；{@code -1} 表示与某一区无关：方块转发进来的
     * 样板，或者机器槽拒收的一台机器）。用法与角色 42 的 {@code PeBloodMagicLink#pe$refuse} 一样：每一次结算写自己那条，
     * 一次成功结算把它清掉；{@code PeViolentMoon#pe$statusText} 每秒读它一次，于是"为什么不干活"在面板上有了字。
     */
    private String pe$refusalWhy;
    private int pe$refusalArea = -1;
    /** 上一次已经用聊天栏播报过的档位拒收机器种类：同一种只播一次（一格格拖 64 件不该刷出 64 行聊天）。 */
    private int pe$toldTierKind = PeBotaniaRecipes.PE_MACHINE_NONE;
    /**
     * <b>区内省查的进度与结论，一区一格。</b>{@code pe$areaCursor[i]} 是这一区的样板区里下一份要解析的槽位偏移，走到
     * {@link #PE_PATTERN_SLOTS} 就是"这一区走完了"；{@code pe$areaWhy[i]} 是查出来的那一条理由，{@code null} 表示还没
     * 查到。两者都按 {@link PeViolentMoon#PE_AUDIT_PATTERNS_PER_SECOND} 的预算一格一格往前挪，槽位一换就整片作废
     * （{@link #pe$patternsChanged}）：样板或机器变了，旧结论就不再是这段话的事实。
     */
    private final int[] pe$areaCursor;
    private final String[] pe$areaWhy;

    public MTEHatchViolentMoonPort(MTEHatchProjectEBase host, int machineSlots, int[] allowedKinds, int aTier,
        String[] aDescription) {
        // 与 MTEHatchBloodPatternPort 同一个父类构造：库存长度恒等于 pe$inventorySize(machineSlots)。
        super(
            "pe.violent_moon." + Math.max(1, machineSlots),
            aTier,
            pe$inventorySize(machineSlots),
            aDescription,
            new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$machineSlots = Math.max(1, machineSlots);
        this.pe$allowedKinds = allowedKinds == null ? new int[0] : Arrays.copyOf(allowedKinds, allowedKinds.length);
        this.pe$announced = new ItemStack[pe$inventorySize(this.pe$machineSlots)];
        this.pe$areaCursor = new int[this.pe$machineSlots];
        this.pe$areaWhy = new String[this.pe$machineSlots];
        // 排序会把物品压到最前面的槽位，那会覆盖机器槽/样板区并打乱下面每个绝对下标。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the slot formula

    /** The slot of machine {@code index}; always {@code index}, spelled out so the formula reads as one piece. */
    public static int pe$machineSlot(int index) {
        return index;
    }

    /** First slot of machine {@code index}'s 3x9 pattern area: {@code M + index * 27}. */
    public static int pe$patternStart(int machineSlots, int index) {
        return Math.max(1, machineSlots) + index * PE_PATTERN_SLOTS;
    }

    /** Total inventory length: {@code 28 * M}, i.e. 28 / 56 / 112 for the three blocks. */
    public static int pe$inventorySize(int machineSlots) {
        return Math.max(1, machineSlots) * PE_SLOTS_PER_MACHINE;
    }

    public final int pe$machineSlots() {
        return pe$machineSlots;
    }

    public final int pe$inventorySize() {
        return pe$inventorySize(pe$machineSlots);
    }

    public final int pe$patternStart(int index) {
        return pe$patternStart(pe$machineSlots, index);
    }

    /** First slot of the pattern regions, i.e. one past the last machine slot. */
    public final int pe$patternRegionStart() {
        return pe$machineSlots;
    }

    /** Whether the index is one of the machine slots (and not a pattern slot). */
    public final boolean pe$isMachineSlot(int index) {
        return index >= 0 && index < pe$machineSlots;
    }

    /** The kinds this block's role 51 accepts; a copy, so a caller cannot widen the gate behind this port's back. */
    public final int[] pe$allowedKinds() {
        return Arrays.copyOf(pe$allowedKinds, pe$allowedKinds.length);
    }

    /** Whether this tier allows that {@code PeBotaniaRecipes.PE_MACHINE_*} kind. {@code PE_MACHINE_NONE} never is. */
    public final boolean pe$isAllowedKind(int kind) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) return false;
        for (int i = 0; i < pe$allowedKinds.length; i++) {
            if (pe$allowedKinds[i] == kind) return true;
        }
        return false;
    }

    /**
     * The kind of the first machine slot that holds an allowed machine, or {@link PeBotaniaRecipes#PE_MACHINE_NONE} while
     * none does. This is the answer for a push that does not name a pattern of this port (the block forwards a push to
     * every port), and the answer the status line describes; <b>a push that does name one of these patterns runs the
     * machine that owns that pattern's area</b> ({@link #pe$machineKindForPattern}), so a
     * pan-galactic hatch holding all four serves a terrasteel pattern through the plate even while the apothecary sits in
     * the first slot. Empty and disallowed slots are both skipped, so a slot that once held an item of a kind this tier
     * refuses cannot keep steering the push.
     */
    public final int pe$machineKindPresent() {
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return PeBotaniaRecipes.PE_MACHINE_NONE;
        final int size = Math.min(pe$machineSlots, inventory.length);
        for (int i = 0; i < size; i++) {
            final int kind = pe$machineKindAt(i);
            if (kind != PeBotaniaRecipes.PE_MACHINE_NONE) return kind;
        }
        return PeBotaniaRecipes.PE_MACHINE_NONE;
    }

    /**
     * <b>The kind of one machine slot</b>, or {@link PeBotaniaRecipes#PE_MACHINE_NONE} while that slot is empty, holds
     * something that is not one of the four machines, or holds a kind this block's tier refuses. The one place the
     * slot-to-kind question is answered: the "which family runs here" scan, the {@code N} count and a pattern area's
     * own attribution all read it, so no two of them can disagree about a slot.
     */
    public final int pe$machineKindAt(int index) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || index < 0 || index >= Math.min(pe$machineSlots, inventory.length)) {
            return PeBotaniaRecipes.PE_MACHINE_NONE;
        }
        final ItemStack stack = inventory[index];
        if (stack == null || stack.stackSize <= 0) return PeBotaniaRecipes.PE_MACHINE_NONE;
        final int kind = PeBotaniaRecipes.pe$machineKind(stack);
        return pe$isAllowedKind(kind) ? kind : PeBotaniaRecipes.PE_MACHINE_NONE;
    }

    /**
     * <b>N:</b> the summed stack size of the machine slots holding <b>the kind {@link #pe$machineKindPresent()} names</b> -
     * the family of the first machine slot, which is what the status line reports - clamped to
     * {@link PeViolentMoon#PE_MACHINE_COUNT_MAX} so the tier's arithmetic can never be fed more than 64. A stack of 64
     * apothecaries in one slot counts as 64, which is the whole point of letting the slots stack; an elven gateway beside
     * them does not count, because the table being described is the apothecary's. A push reads
     * {@link #pe$machineCountOf(int)} for the kind its own pattern names instead.
     */
    public final int pe$machineCount() {
        return pe$machineCountOf(pe$machineKindPresent());
    }

    /**
     * <b>{@code N} of one kind:</b> the summed stack size of the machine slots holding that kind, clamped to
     * {@link PeViolentMoon#PE_MACHINE_COUNT_MAX}. {@link #pe$machineCount()} is this method for the kind of the first
     * machine slot - what the status line reads - while a push counts <b>the machines of the kind its own pattern names</b>,
     * so a plate behind an apothecary is counted as the plate it is instead of borrowing the apothecary's stacks.
     */
    public final int pe$machineCountOf(int kind) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) return 0;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return 0;
        final int size = Math.min(pe$machineSlots, inventory.length);
        int total = 0;
        for (int i = 0; i < size; i++) {
            final ItemStack stack = inventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            if (PeBotaniaRecipes.pe$machineKind(stack) != kind) continue;
            total += stack.stackSize;
            if (total >= PeViolentMoon.PE_MACHINE_COUNT_MAX) return PeViolentMoon.PE_MACHINE_COUNT_MAX;
        }
        return Math.min(total, PeViolentMoon.PE_MACHINE_COUNT_MAX);
    }

    /** The parallel count of this block's tier for the machines it holds now; {@code 0} while it holds none. */
    public final long pe$parallel() {
        return PeViolentMoon.pe$parallelFor(pe$machineSlots, pe$machineCount());
    }

    // ---------------------------------------------------------------- which machine owns a pattern

    /**
     * <b>The machine whose own 3x9 area a slot belongs to</b>, or {@code -1} for a machine slot and for any index
     * outside this inventory. The area of machine {@code i} is {@link #pe$patternStart(int) patternStart(i)} through
     * {@code patternStart(i) + 26}, so this is the inverse of that formula and the only place the page layout is decoded.
     */
    public final int pe$machineOfPatternSlot(int slot) {
        if (slot < pe$machineSlots || slot >= pe$inventorySize()) return -1;
        return (slot - pe$machineSlots) / PE_PATTERN_SLOTS;
    }

    /**
     * <b>Which machine's rule set one push runs.</b> The pushed pattern is looked up in this port's own areas: a machine
     * whose area holds that very pattern <em>and</em> whose recipes can turn its declared inputs into its declared output
     * is the answer, because that is the machine the player put in that slot. A pattern whose own machine cannot serve it
     * right now (the slot was emptied, or this tier refuses that kind) falls back to the first machine this block can run
     * that can serve it, and only then to that first holder's own kind - a refusal the push answers honestly.
     * {@link PeBotaniaRecipes#PE_MACHINE_NONE} means "nothing here can run this".
     *
     * <p>A push that names a pattern this port does not hold at all (the block's own forwarding path, or a pattern the
     * player pulled out while the job was running) gets the first machine in slot order, exactly as before: the block
     * forwards a push to every port, and this is the answer that costs one lookup.</p>
     */
    public final int pe$machineKindForPattern(ICraftingPatternDetails details) {
        if (details == null) return pe$machineKindPresent();
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return pe$machineKindPresent();
        final int size = Math.min(pe$inventorySize(), inventory.length);
        boolean held = false;
        int holderKind = PeBotaniaRecipes.PE_MACHINE_NONE;
        for (int slot = pe$patternRegionStart(); slot < size; slot++) {
            if (!pe$holdsPattern(slot, details)) continue;
            held = true;
            final int own = pe$machineKindAt(pe$machineOfPatternSlot(slot));
            if (own != PeBotaniaRecipes.PE_MACHINE_NONE && PeViolentMoon.pe$canServe(own, details)) return own;
            if (holderKind == PeBotaniaRecipes.PE_MACHINE_NONE) holderKind = own;
        }
        final int present = pe$machineKindPresent();
        if (!held) return present;
        if (present != PeBotaniaRecipes.PE_MACHINE_NONE && PeViolentMoon.pe$canServe(present, details)) return present;
        return holderKind;
    }

    /**
     * <b>这一区里的样板是不是本仓自己收着的那一份</b>，答机器下标，{@code -1} 表示本仓没有这份样板（方块转发进来的、或
     * 玩家在任务跑的时候把它抽走了）。{@link PeViolentMoon#pe$push} 用它把"自己那份样板"和"转发进来的样板"分开：只有后
     * 者需要核对声明的产物，前者在报给网络那一关（{@link PeViolentMoon#pe$canServe}）已经核对过一次。
     */
    public final int pe$areaOfPattern(ICraftingPatternDetails details) {
        if (details == null) return -1;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return -1;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        for (int slot = pe$patternRegionStart(); slot < size; slot++) {
            if (pe$holdsPattern(slot, details)) return pe$machineOfPatternSlot(slot);
        }
        return -1;
    }

    /**
     * <b>一条拒绝理由</b>，留给 {@link PeViolentMoon#pe$statusText} 印到面板上；{@code area} 是它属于哪一区，{@code -1}
     * 表示与某一区无关。最近一次结算的理由才算数，所以后写的那条覆盖前一条 - 同一遍里没有第二条理由，一次推也只结算一次。
     */
    public final void pe$refuse(String why, int area) {
        if (why == null) return;
        this.pe$refusalWhy = why;
        this.pe$refusalArea = area;
    }

    /** 一次成功结算：理由作废，面板那一行回到 kind / parallel / mana。 */
    public final void pe$clearRefusal() {
        this.pe$refusalWhy = null;
        this.pe$refusalArea = -1;
    }

    /** 上一次结算留下的理由，{@code null} 表示没有；只给状态行读。 */
    public final String pe$refusalWhy() {
        return pe$refusalWhy;
    }

    /** 那条理由属于哪一区（机器下标），{@code -1} 表示与某一区无关。 */
    public final int pe$refusalArea() {
        return pe$refusalArea;
    }

    /**
     * <b>第一区"有样板、却没有能收它的机器的区"</b>，机器下标，全都没有时 {@code -1}。判据与
     * {@link #provideCrafting} 跳过一份样板的判据是同一个（那一区的机器槽里没有本档运行的机器，
     * {@link #pe$machineKindAt}），所以状态行说出的正是网络看不到的那一区：一块样板放在空槽后面、或者放在一台本档不收的
     * 机器后面，从此在面板上有一句话，而不是悄无声息地待着。整片区域没有样板时不算问题：那是玩家还没放样板。
     */
    public final int pe$idleArea() {
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return -1;
        for (int i = 0; i < pe$machineSlots; i++) {
            if (!pe$areaHasPattern(i)) continue;
            if (pe$machineKindAt(i) == PeBotaniaRecipes.PE_MACHINE_NONE) return i;
        }
        return -1;
    }

    /**
     * 那一区为什么不能用：机器槽是空的（{@link PeViolentMoon#PE_REFUSAL_NO_MACHINE}），或者里面放着的不是本档认的机器
     * （{@link PeViolentMoon#PE_REFUSAL_WRONG_KIND}）。
     */
    public final String pe$idleReason(int index) {
        final ItemStack[] inventory = mInventory;
        final int slot = pe$machineSlot(index);
        if (inventory == null || slot < 0 || slot >= inventory.length) return PeViolentMoon.PE_REFUSAL_NO_MACHINE;
        final ItemStack stack = inventory[slot];
        return stack == null || stack.stackSize <= 0 ? PeViolentMoon.PE_REFUSAL_NO_MACHINE
            : PeViolentMoon.PE_REFUSAL_WRONG_KIND;
    }

    /** 这一区（一台机器自己的 3x9 区域）里有没有一份编码样板；不看能不能用，只看有没有东西。 */
    private boolean pe$areaHasPattern(int index) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return false;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        final int start = pe$patternStart(index);
        for (int slot = start; slot < start + PE_PATTERN_SLOTS && slot < size; slot++) {
            final ItemStack there = inventory[slot];
            if (there != null && there.stackSize > 0 && there.getItem() instanceof ICraftingPatternItem) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- the per-area audit and its dump

    /**
     * <b>One second of the audit, and the first area it has an answer for</b> - machine index, or {@code -1} while no area
     * has a reason yet. Called once a second by {@link PeViolentMoon#pe$statusText}, and only after that method has found
     * nothing more direct to say, so <b>an area whose machine slot is empty, or holds something this tier refuses, never
     * parses a pattern here</b>: that area is marked done without a single read, because its reason is the slot's.
     *
     * <p>Each unfinished area advances by at most {@link PeViolentMoon#PE_AUDIT_PATTERNS_PER_SECOND} pattern slots per
     * call, round-robin from where its own cursor stands, so a full 27-slot area is swept in nine seconds and no rebuild
     * ever parses more than three patterns of one area. The conclusion is cached ({@link #pe$areaWhy}) and invalidated by
     * {@link #pe$patternsChanged}, which compares the very slot objects the audit reads.</p>
     */
    public final int pe$auditArea() {
        if (mInventory == null || !functional()) return -1;
        for (int i = 0; i < pe$machineSlots; i++) {
            if (pe$areaCursor[i] >= PE_PATTERN_SLOTS || pe$areaWhy[i] != null) continue;
            final int kind = pe$machineKindAt(i);
            // 机器都没有、或者这一区压根没放样板：这两件都不需要解析，直接记成"走完了"（规则见方法说明）。
            if (kind == PeBotaniaRecipes.PE_MACHINE_NONE || !pe$areaHasPattern(i)) {
                pe$areaCursor[i] = PE_PATTERN_SLOTS;
                continue;
            }
            pe$advanceArea(i, kind, PeViolentMoon.PE_AUDIT_PATTERNS_PER_SECOND);
        }
        for (int i = 0; i < pe$machineSlots; i++) {
            if (pe$areaWhy[i] != null) return i;
        }
        return -1;
    }

    /** 一区的结论，{@code null} 表示还没查到（或者这一区走完了也没问题）；只给状态行读，先问 {@link #pe$auditArea()}。 */
    public final String pe$auditReason(int index) {
        if (index < 0 || index >= pe$areaWhy.length) return null;
        return pe$areaWhy[index];
    }

    /**
     * <b>One step of one area</b>: walk at most {@code budget} of its 27 pattern slots from the area's own cursor and
     * remember the first reason found. {@code budget < 0} walks the rest of the area - that is the on-demand dump, which
     * is one click and answers everything it can instead of one slice a second.
     */
    private void pe$advanceArea(int index, int kind, int budget) {
        final ItemStack[] inventory = mInventory;
        final World world = pe$world();
        if (inventory == null || world == null) return;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        final int start = pe$patternStart(index);
        int cursor = Math.max(0, Math.min(pe$areaCursor[index], PE_PATTERN_SLOTS));
        int spent = 0;
        while (cursor < PE_PATTERN_SLOTS && (budget < 0 || spent < budget)) {
            final int at = start + cursor;
            cursor++;
            spent++;
            final ItemStack pattern = at < size ? inventory[at] : null;
            if (pattern == null || pattern.stackSize <= 0 || !(pattern.getItem() instanceof ICraftingPatternItem)) {
                continue;
            }
            final String why;
            try {
                why = PeViolentMoon.pe$patternVerdict(kind,
                    ((ICraftingPatternItem) pattern.getItem()).getPatternForItem(pattern, world));
            } catch (Throwable t) {
                PEDiagnostics.note("pe.violentmoon.audit", t);
                continue;
            }
            if (why != null) {
                pe$areaCursor[index] = cursor;
                pe$areaWhy[index] = why;
                return;
            }
        }
        pe$areaCursor[index] = cursor;
    }

    /**
     * <b>The sneak click's answer: one chat line per area this block cannot serve, to the one player who asked</b>
     * ({@code MTEHatchProjectEBase#onRightclick} with an empty hand). Each line carries the area number, the machine kind
     * standing in that area's slot ({@link PeViolentMoon#pe$kindLabel} answers the none case when the item there is
     * none this tier runs) and the reason: the area's machine-slot problem ({@link #pe$idleReason}) or the first pattern in
     * slot order that fails ({@link PeViolentMoon#pe$patternVerdict}) - all three of that method's answers, so the line
     * always names the smallest fix.
     *
     * <p><b>Full, not budgeted.</b> The click finishes every area it can (the cursor walks to the end of the area), and
     * what it learned stays in the cache the once-a-second audit reads, so a second click is nearly free. Nothing is said
     * about an area holding no pattern - that is not a defect - and one line says so when there is nothing to report at
     * all, because a silent click cannot be told from a broken click. Server side, one recipient, never a log line.</p>
     */
    public final void pe$dumpAreas(EntityPlayer player) {
        if (player == null || !functional() || mInventory == null) return;
        final World world = pe$world();
        if (world == null || world.isRemote) return;
        int printed = 0;
        for (int i = 0; i < pe$machineSlots; i++) {
            if (!pe$areaHasPattern(i)) continue;
            final int kind = pe$machineKindAt(i);
            if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) {
                pe$sayArea(player, i, kind, pe$idleReason(i));
                printed++;
                continue;
            }
            if (pe$areaWhy[i] == null) pe$advanceArea(i, kind, -1);
            if (pe$areaWhy[i] == null) continue;
            pe$sayArea(player, i, kind, pe$areaWhy[i]);
            printed++;
        }
        if (printed == 0) player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.violent_moon.areas_ok"));
    }

    /** 一区一行：区号、机器那一格是什么、为什么。三者都在语言文件里，由客户端自己翻。 */
    private void pe$sayArea(EntityPlayer player, int index, int kind, String why) {
        player.addChatMessage(new ChatComponentTranslation(PeViolentMoon.pe$reasonKey(why), index + 1,
            PeViolentMoon.pe$kindLabel(kind)));
    }

    /** 区内省查整片重来：机器或样板一换，旧结论就不能再印在面板上。 */
    private void pe$forgetAudit() {
        Arrays.fill(pe$areaCursor, 0);
        Arrays.fill(pe$areaWhy, null);
    }

    /**
     * Whether the stack in one slot <b>is</b> that very pattern: the encoded pattern item compares equal, and the stack
     * AE2 hands back in {@code pushPattern} is the one it was parsed from ({@code ICraftingPatternDetails#getPattern()}).
     * No parse and no recipe read - ownership and "can it be served" are two separate answers.
     */
    private boolean pe$holdsPattern(int slot, ICraftingPatternDetails details) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || slot < 0 || slot >= inventory.length) return false;
        final ItemStack there = inventory[slot];
        if (there == null || !(there.getItem() instanceof ICraftingPatternItem)) return false;
        final ItemStack declared = details.getPattern();
        if (declared == null || declared.getItem() == null) return false;
        return there.getItem() == declared.getItem() && there.getItemDamage() == declared.getItemDamage()
            && ItemStack.areItemStackTagsEqual(there, declared);
    }

    // ---------------------------------------------------------------- the slot gate

    /**
     * <b>The gate on a machine slot.</b> A stack of a kind this block's tier does not allow is refused here, before it is
     * written - so an elven gateway never lands on a dark matter hatch and a runic altar never lands on a red matter one,
     * whichever route asked. Pattern slots keep the parent's behaviour; a pattern area is written by the player's hand and
     * by a save file, and {@link #allowPutStack} is where the face path is closed.
     *
     * <p><b>A refusal here is never a silent no-op.</b> The item does not move, so the player has to be told why: the very
     * refusal is recorded ({@link #pe$refuse}) and printed by {@link PeViolentMoon#pe$statusText} on the module's status
     * line, and the full sentence - which machine was refused and which kinds this tier does run - goes to the chat of the
     * player standing at the block ({@link #pe$refuseTier}). One reason is told once: a player dragging sixty-four of the
     * same item must not get sixty-four lines.</p>
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (pe$isMachineSlot(aIndex) && aStack != null && !pe$isAllowedKind(PeBotaniaRecipes.pe$machineKind(aStack))) {
            pe$refuseTier(aStack);
            return;
        }
        super.setInventorySlotContents(aIndex, aStack);
        // 一台机器收下了：档位拒收的那条话重新变得值得说一次（玩家换了台机器再试，应该再听到一次）。
        if (pe$isMachineSlot(aIndex)) pe$toldTierKind = PeBotaniaRecipes.PE_MACHINE_NONE;
    }

    /**
     * <b>机器槽拒收一台机器时，玩家该听到的那句话。</b>两条通道，都不重复：状态行上留一条短理由
     * （本档不收的机器是 {@link PeViolentMoon#PE_REFUSAL_TIER}，压根不是机器的东西是
     * {@link PeViolentMoon#PE_REFUSAL_WRONG_KIND}，面板随时能看到），聊天栏里给它全文 —— 哪个物品被拒了、本档到底收哪几种
     * 机器（{@link #pe$allowedKindNames()}，由 {@code PeViolentMoon#pe$kindLabel} 拼出，走语言文件的键
     * {@code pe.gt.hatch.violent_moon.tier_refused}）。同一台机器只播一次：这类拒收是玩家一格格拖出来的，一条一条播
     * 就是刷屏。
     *
     * <p>客户端那一份库存也走这个方法，所以只在服务端说话；附近没有玩家（存档载入、漏斗、别的端口写进来）时也没有人可
     * 告诉，那时留下的是状态行上的那一条。</p>
     */
    private void pe$refuseTier(ItemStack aStack) {
        final int refused = PeBotaniaRecipes.pe$machineKind(aStack);
        // 本档不收的一台机器说"tier"，压根不是机器的东西说"wrong kind"：两条理由指向两种不同的补救。
        pe$refuse(refused == PeBotaniaRecipes.PE_MACHINE_NONE ? PeViolentMoon.PE_REFUSAL_WRONG_KIND
            : PeViolentMoon.PE_REFUSAL_TIER, -1);
        if (refused == pe$toldTierKind) return;
        pe$toldTierKind = refused;
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        final World world = base == null ? null : base.getWorld();
        if (world == null || world.isRemote || world.playerEntities == null) return;
        final String allowed = pe$allowedKindNames();
        // 一种机器都不收的档位没有名单可念：状态行上的那条 tag 已经是理由，不必再发一句只有冒号的话。
        if (allowed.isEmpty()) return;
        for (int i = 0; i < world.playerEntities.size(); i++) {
            final Object entry = world.playerEntities.get(i);
            if (!(entry instanceof EntityPlayer)) continue;
            final EntityPlayer player = (EntityPlayer) entry;
            // 站在这块方块边上的人才是刚放手的那位：八格以内，含隔一堵墙。
            if (player.getDistanceSq(base.getXCoord() + 0.5D, base.getYCoord() + 0.5D, base.getZCoord() + 0.5D) > 64.0D) {
                continue;
            }
            // 一台机器用自己的名字说，"不是机器"的东西用它自己的显示名说（物品名本来就跟着语言文件走）。
            player.addChatMessage(new ChatComponentTranslation("pe.gt.hatch.violent_moon.tier_refused", pe$refusedName(aStack),
                allowed));
        }
    }

    /** 被拒的那个栈叫什么：一台机器用它自己的名字，别的东西用它自己的显示名。 */
    private String pe$refusedName(ItemStack aStack) {
        final int refused = PeBotaniaRecipes.pe$machineKind(aStack);
        if (refused != PeBotaniaRecipes.PE_MACHINE_NONE) return PeViolentMoon.pe$kindLabel(refused);
        final String name = aStack == null ? null : aStack.getDisplayName();
        return name == null ? PeViolentMoon.pe$kindLabel(PeBotaniaRecipes.PE_MACHINE_NONE) : name;
    }

    /** 本档收哪几种机器，拼成一句话用：{@code "Petal Apothecary, Elven Gateway Core"}，一种都不收时是空串。 */
    private String pe$allowedKindNames() {
        final StringBuilder names = new StringBuilder();
        for (int i = 0; i < pe$allowedKinds.length; i++) {
            if (i > 0) names.append(", ");
            names.append(PeViolentMoon.pe$kindLabel(pe$allowedKinds[i]));
        }
        return names.toString();
    }

    /**
     * The face path of the same gate: a machine slot takes an allowed machine only, a pattern slot an encoded pattern
     * only, and the parent still has the last word (front face, circuit slot, recipe filter). Detached ports never see a
     * face, so this is the belt beside {@link #setInventorySlotContents}'s braces rather than a second rule.
     */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        if (aStack == null) return false;
        if (pe$isMachineSlot(aIndex)) return pe$isAllowedKind(PeBotaniaRecipes.pe$machineKind(aStack));
        if (!(aStack.getItem() instanceof ICraftingPatternItem)) return false;
        return super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /**
     * Advertises the encoded patterns of every machine's area to the network, with <b>this port</b> as the medium - the
     * same shape role 42 uses: it runs on every pattern change rather than per tick, and one unreadable pattern is
     * skipped instead of hiding the rest.
     *
     * <p><b>Only what this block can serve.</b> A pattern is advertised when its own machine slot holds a machine this
     * tier allows <em>and</em> that machine's recipes can turn the pattern's declared inputs into its declared output
     * ({@link PeViolentMoon#pe$canServe}). A pattern without its machine, or of a kind this
     * tier refuses, or one no row of that machine's table can produce, can <b>never</b> be accepted - and an advertised
     * pattern AE2 can never have accepted keeps its job at {@code Scheduled} for ever, which is the one answer that is
     * never honest. Not advertising it turns that into "no CPU can take this job" on the spot.</p>
     *
     * <p>The filter is live, not frozen: the machine slots are part of {@link #pe$patternsChanged()}'s comparison, so
     * putting the machine in (or taking it out) re-announces the set on the same second. What is <b>not</b> filtered is
     * anything that changes between pushes - the ingredients in the network, the bound pool's mana, the ME output's room
     * - because those are the push's business and a refusal there is a "try me again", not an unservable pattern.</p>
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(pe$inventorySize(), inventory.length);
        for (int i = pe$patternRegionStart(); i < size; i++) {
            final ItemStack pattern = inventory[i];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            // 这台机器的槽里没有本档允许的机器：这份样板永远推不动，所以根本不报给网络。
            final int kind = pe$machineKindAt(pe$machineOfPatternSlot(i));
            if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) continue;
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                if (details == null || !PeViolentMoon.pe$canServe(kind, details)) continue;
                craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.violentmoon.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push: the whole batch is settled on the spot by {@link PeViolentMoon#pe$craft}, and
     * {@code false} is "try me again" - AE2 restores the crafting table into the CPU's inventory and keeps the task for
     * the next tick ({@code CraftingCPUCluster#executeCrafting}), never "lost". Every refusal - this role switched off,
     * no machine for the pattern, no recipe in that machine's family, not enough ingredients, not enough mana, the ME
     * output refusing the product - is answered before anything is written, so the network's items are untouched.
     *
     * <p><b>The pattern decides which machine runs.</b> {@code details} is handed to
     * {@link PeViolentMoon#pe$craft} rather than dropped: a terrasteel pattern whose plate sits in the fourth slot is the
     * plate's craft, not the apothecary's ({@link #pe$machineKindForPattern}). Dropping it here was why such a push
     * could never be accepted while another machine was first in slot order.</p>
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        try {
            return PeViolentMoon.pe$craft(pe$host, this, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.violentmoon.push", t);
            return false;
        }
    }

    /**
     * Never busy: a push is settled inside {@link #pushPattern} - the recipe resolved, the ingredients taken and the
     * product handed to the ME output before that call returns - so no batch is ever in flight that a second push could
     * collide with. "Cannot right now" is a refused push, which AE2 retries on its own clock, not busy-ness.
     */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether the pattern slots the network should see differ from the ones last announced, and records the new set.
     * Called by the block once a second; a {@code true} makes it post one {@code MENetworkCraftingPatternChange}, which is
     * the only way AE2 re-reads a provider's patterns. The role bit is part of the answer, so switching the row off is
     * announced too and the network stops offering patterns that can no longer be pushed.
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
        // 槽位（或者这一行角色开关）变了：区内省查的结论不再是现在这段话的事实，整片作废，下一遍从第一槽重新走。
        if (changed) pe$forgetAudit();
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
        return HatchRole.VIOLENT_MOON;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.VIOLENT_MOON);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchViolentMoonPort(pe$host, pe$machineSlots, pe$allowedKinds, mTier, mDescriptionArray);
    }

    /** One past the last slot: the parent would otherwise turn a real slot of this region into a ghost circuit slot. */
    @Override
    public int getCircuitSlot() {
        return pe$inventorySize();
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$inventorySize();
    }
}
