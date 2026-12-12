package moze_intel.projecte.integration.gt;

import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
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
import moze_intel.projecte.gameObjs.ObjHandler;

/**
 * <b>Role 56's heavenly research table</b> ({@link HatchRole#RESEARCH_TABLE_CELESTIAL}): Thaumcraft research notes in, one
 * {@link moze_intel.projecte.gameObjs.items.ItemPureNote} out per book, paid for with six primordial aspects of ten apiece out
 * of the node this block is bound to.
 *
 * <p><b>The page.</b> Slots {@link #PE_INPUT_SLOT} .. {@code PE_PATTERN_START - 1} are the nine notes - a 3x3 queue, one
 * conversion per slot per {@link #PE_SETTLE_PERIOD}, and the only thing a settlement spends - and a 3x9 pattern grid follows
 * at {@link #PE_PATTERN_START}, because AE2 must have somewhere to hold the encoded patterns this port advertises. The
 * pattern is <b>generic</b>: it declares a research note in and a pure note out, and which research gets finished is read
 * from the note <em>in the slot the settlement names</em>, never from the pushed stack, because the key lives in that note's
 * NBT and AE2's pushed table is a pattern declaration rather than the real note.</p>
 *
 * <p><b>One settlement's order is the acceptance rule of this wave</b> (see {@link #pe$craft}): the note, then the bound node,
 * then <b>all six aspects read and compared before anything is written</b> (one short aspect refuses the whole thing), then
 * the output is asked for and committed, then the essentia is drawn for real, and only then is the note spent. Nothing before
 * the commit writes anything, and after the commit nothing can answer {@code false}, so "essentia spent, no product" and
 * "product landed, note kept" are both impossible by construction.</p>
 *
 * <p><b>No Thaumcraft type is named in this file</b>, not even an api one: the node, its aspects and the draw all go through
 * {@link PeThaumcraftNodeLink}, and the note's key and the pure note itself through {@link PeHeavenlyResearchTable}. The mod's
 * presence is asked once, in {@link #functional()}.</p>
 */
public class MTEHatchHeavenlyResearchPort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of the note area: three, and the page lays the nine books out 3 wide. */
    public static final int PE_INPUT_COLUMNS = 3;
    /** Rows of the note area: three, so {@code 3 * 3 = 9} books queue up in front of the pattern area. */
    public static final int PE_INPUT_ROWS = 3;
    /** Note slots of the row: {@code 9}, one book each, and at most one conversion per slot per settlement round. */
    public static final int PE_INPUT_SLOTS = PE_INPUT_COLUMNS * PE_INPUT_ROWS;
    /** Columns of one ghost pattern page; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one ghost pattern page; three, the same page every other pattern port of this mod lays out. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Pattern slots of the row: {@code 3 * 9 = 27}, the user's ruling for this row. */
    public static final int PE_PATTERN_SLOTS = PE_PATTERN_COLUMNS * PE_PATTERN_ROWS;
    /** First note slot: the head of the queue, and the slot a settlement walks to first. */
    public static final int PE_INPUT_SLOT = 0;
    /** First pattern slot; the nine note slots sit before it, and pattern {@code i} is {@code this + i}. */
    public static final int PE_PATTERN_START = PE_INPUT_SLOT + PE_INPUT_SLOTS;
    /** Whole inventory: {@code 9 + 27 = 36}. */
    public static final int PE_INVENTORY_SIZE = PE_PATTERN_START + PE_PATTERN_SLOTS;
    /**
     * <b>One settlement round per second, at most one book per slot</b>: 20 ticks are the server's second, and on that clock
     * {@link #pe$tick} walks the nine note slots in order and converts one book in each - at most nine a round, never two out
     * of the same slot, and nothing carried over to the next round. AE2's push is not bound to it - a push is a request, and
     * it is answered when it arrives.
     */
    public static final int PE_SETTLE_PERIOD = 20;

    /** Registry name of the mod's research notes ({@code ConfigItems.itemResearchNotes}); compared by name, never imported. */
    public static final String PE_RESEARCH_NOTES = "ResearchNotes";

    /** NBT key of the last status line inside this port's own tag. */
    public static final String NBT_STATUS = "peHeavenlyResearchStatus";

    /** 状态行一行放得下的上限（字符）；超了截断，丢的是尾巴。 */
    private static final int PE_STATUS_MAX = 120;

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** Whether a node is bound at all; every other node field is meaningless while this is {@code false}. */
    private boolean pe$nodeBound;
    /** The bound node's coordinates; only read while {@link #pe$nodeBound}. */
    private int pe$nodeX;
    private int pe$nodeY;
    private int pe$nodeZ;
    /** Why the last push (or the last audit) refused, or {@code null}; the status row the block mirrors to its client. */
    private String pe$status;
    /** The slots last announced to the network, aligned by slot; a replaced {@code ItemStack} object is a changed page. */
    private final ItemStack[] pe$announced;
    /** Whether the last announcement saw this role switched on; switching it off has to be announced too. */
    private boolean pe$announcedOn;
    /** The binding last announced: a dead or new node changes what this port can settle, so it is announced as well. */
    private boolean pe$announcedBound;
    private int pe$announcedNodeX;
    private int pe$announcedNodeY;
    private int pe$announcedNodeZ;
    /** 上一次记下的跳过：同一个槽 + 同一句原因就不重拼字符串（provideCrafting 每次被网络问到都会跑）。 */
    private int pe$skipSlot = -1;
    private String pe$skipText;
    /**
     * <b>Per note slot, the world tick of the last committed settlement there</b>, or {@code -1} while none has. One
     * conversion belongs to exactly one path: the passive clock ({@link #pe$tick}) and AE2's push ({@link #pushPattern}) both
     * enter {@link #pe$craft}, and the first one to commit in a slot stamps <em>that slot's</em> tick - the other one gives
     * way for that tick instead of settling the same note a second time. The stamp is per slot because one round settles up
     * to nine books: two different slots converting in the same tick is the normal case, one note converting twice is not.
     */
    private final long[] pe$settledAt;

    public MTEHatchHeavenlyResearchPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super("pe.thaumcraft.heavenly", aTier, PE_INVENTORY_SIZE, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$announced = new ItemStack[PE_INVENTORY_SIZE];
        this.pe$settledAt = new long[PE_INPUT_SLOTS];
        for (int slot = 0; slot < pe$settledAt.length; slot++) pe$settledAt[slot] = -1L;
        // Sorting would compact the note into a pattern slot and shuffle every absolute index below.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the page

    /** The stack in one absolute slot of this port, or {@code null} for a missing slot. */
    public final ItemStack pe$slot(int slot) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || slot < 0 || slot >= inventory.length) return null;
        return inventory[slot];
    }

    /** The research note in one note slot ({@code PE_INPUT_SLOT} .. {@code PE_PATTERN_START - 1}), or {@code null}. */
    public final ItemStack pe$noteAt(int slot) {
        if (slot < PE_INPUT_SLOT || slot >= PE_PATTERN_START) return null;
        final ItemStack stack = pe$slot(slot);
        return pe$isResearchNote(stack) ? stack : null;
    }

    /** The note at the head of the queue - the first note slot that holds one - or {@code null}. */
    public final ItemStack pe$note() {
        final int slot = pe$firstNoteSlot();
        return slot < 0 ? null : pe$noteAt(slot);
    }

    /** The first note slot holding a research note, or {@code -1}; AE2's push settles that one. */
    public final int pe$firstNoteSlot() {
        for (int slot = PE_INPUT_SLOT; slot < PE_PATTERN_START; slot++) {
            if (pe$noteAt(slot) != null) return slot;
        }
        return -1;
    }

    /** Whether that stack is a Thaumcraft research note: by the mod's own item where it can be resolved, by name always. */
    public static boolean pe$isResearchNote(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return false;
        if (stack.getItem() == PeHeavenlyResearchTable.pe$researchNote()) return true;
        return pe$sameName(pe$itemName(stack), PE_RESEARCH_NOTES);
    }

    private static String pe$itemName(ItemStack stack) {
        final String name = Item.itemRegistry.getNameForObject(stack.getItem());
        return name == null ? "" : name;
    }

    /** Registry-name comparison, case-insensitive and tolerant of a {@code modid:} prefix - the same rule the altar uses. */
    private static boolean pe$sameName(String live, String wanted) {
        if (live == null || live.isEmpty()) return false;
        final String a = live.toLowerCase(java.util.Locale.ROOT);
        final String b = wanted.toLowerCase(java.util.Locale.ROOT);
        if (a.equals(b)) return true;
        final int colon = a.indexOf(':');
        return colon >= 0 && a.substring(colon + 1).equals(b);
    }

    // ---------------------------------------------------------------- the binding

    /** Whether a node is bound to this port. */
    public final boolean pe$nodeBound() {
        return pe$nodeBound;
    }

    public final int pe$nodeX() {
        return pe$nodeX;
    }

    public final int pe$nodeY() {
        return pe$nodeY;
    }

    public final int pe$nodeZ() {
        return pe$nodeZ;
    }

    /**
     * <b>Binds this port to the first node along the block's facing.</b> The search, the chat line and the refusal are
     * {@link PeThaumcraftNodeLink#pe$bind}; this only keeps the triple. A click that finds no node leaves the previous
     * binding alone - the mana pool's rule, and the reason a failed bind answers {@code false} here instead of clearing.
     *
     * @param facing the block's {@code getFrontFacing().ordinal()}
     * @return whether a node was bound by this click
     */
    public final boolean pe$bind(EntityPlayer player, World world, int x, int y, int z, int facing) {
        final int[] hit = PeThaumcraftNodeLink.pe$bind(player, world, x, y, z, facing);
        if (hit == null) return false;
        pe$nodeX = hit[0];
        pe$nodeY = hit[1];
        pe$nodeZ = hit[2];
        pe$nodeBound = true;
        pe$clear();
        return true;
    }

    /** Forgets the binding; the node is gone, or never was there. */
    public final void pe$unbind() {
        pe$nodeBound = false;
        pe$nodeX = 0;
        pe$nodeY = 0;
        pe$nodeZ = 0;
        pe$clear();
    }

    /**
     * Loads one held research note into the note queue - the only route into it this wave has, since the row ships no window.
     * The click is this row's when a note is held and the role is on; anything else answers {@code false} and falls through to
     * the windows below it.
     */
    public final boolean pe$insert(EntityPlayer player) {
        if (player == null || player.inventory == null) return false;
        final ItemStack held = player.inventory.getCurrentItem();
        if (!pe$isResearchNote(held)) return false;
        if (!functional()) return false;
        // 九格排成一条队列:同一种笔记先并进已经有它的那一摞,否则落到第一个空槽;两样都没有才是"放满了"。
        int target = -1;
        int empty = -1;
        for (int slot = PE_INPUT_SLOT; slot < PE_PATTERN_START; slot++) {
            final ItemStack there = pe$slot(slot);
            if (there == null) {
                if (empty < 0) empty = slot;
                continue;
            }
            if (pe$sameNote(there, held) && there.stackSize < getInventoryStackLimit()) {
                target = slot;
                break;
            }
        }
        if (target < 0) target = empty;
        if (target < 0) {
            pe$note("input full", false);
            return true;
        }
        final ItemStack there = pe$slot(target);
        final int room = getInventoryStackLimit() - (there == null ? 0 : there.stackSize);
        if (room <= 0) {
            pe$note("input full", false);
            return true;
        }
        final int moved = Math.min(room, held.stackSize);
        final ItemStack loading = held.copy();
        loading.stackSize = PeInfiniStackCompat.saturatedAdd(there == null ? 0 : there.stackSize, moved);
        setInventorySlotContents(target, loading);
        player.inventory.decrStackSize(player.inventory.currentItem, moved);
        pe$clear();
        return true;
    }

    /** Whether two stacks are the same research note: item, damage and NBT, i.e. the same key in the same kind of book. */
    private static boolean pe$sameNote(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage() && ItemStack.areItemStackTagsEqual(a, b);
    }

    // ---------------------------------------------------------------- the slot gate

    /** The gate on every slot; see {@link MTEHatchInfusionMatrixPort#setInventorySlotContents} for the reasoning. */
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
     * Whether {@code stack} belongs in one absolute slot: the nine note slots take a research note and nothing else, and the
     * pattern area takes encoded patterns only.
     */
    public boolean pe$accepts(int index, ItemStack stack) {
        if (stack == null || index < 0 || index >= PE_INVENTORY_SIZE) return false;
        if (index >= PE_PATTERN_START) return stack.getItem() instanceof ICraftingPatternItem;
        return pe$isResearchNote(stack);
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /**
     * <b>Advertises only patterns this row can really settle.</b> A pattern is announced when, and only when, a node is bound
     * (and stands in a loaded chunk) and the input slot holds a research note that carries a key; every other one is skipped
     * with its reason in {@link #pe$lastSkip()}. The node's aspects and the ME output are deliberately not part of this
     * answer: they change between the announcement and the push, which is the push's own business.
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        final int size = Math.min(PE_INVENTORY_SIZE, inventory.length);
        for (int slot = PE_PATTERN_START; slot < size; slot++) {
            final ItemStack pattern = inventory[slot];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                final String why = pe$unservable(details, world);
                if (why != null) {
                    pe$noteSkip(slot, why);
                    continue;
                }
                craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.heavenly.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push. The pattern must be one this port holds (its absolute slot decides), and everything after
     * that is {@link #pe$craft}: {@code false} is "try me again", so AE2 restores the crafting table into the CPU rather than
     * losing the task.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        if (pe$patternSlotOf(details) < 0) return false;
        // AE2 那一推只转队首那一本:一个请求换一个产物,后面的槽留给被动那一拍(它按槽序走整条队列)。
        final int noteSlot = pe$firstNoteSlot();
        try {
            return pe$craft(details, table, noteSlot < 0 ? PE_INPUT_SLOT : noteSlot);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.heavenly.push", t);
            return false;
        }
    }

    /** Never busy: a push is settled inside {@link #pushPattern}, so no batch is ever in flight to collide with. */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether what the network should see differs from what it was last told, and records the new state. Called by the block
     * once a second; a {@code true} makes it post one {@code MENetworkCraftingPatternChange}. The role bit, the input slot, the
     * pattern area and the binding are all part of the answer, because any of them can make an announced pattern unservable.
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
        // 绑定不是槽位:节点绑上或失效时必须自己算一次变化,否则样板早已广播、网络却不知道它现在能不能做。
        if (pe$nodeBound != pe$announcedBound || pe$nodeX != pe$announcedNodeX || pe$nodeY != pe$announcedNodeY
            || pe$nodeZ != pe$announcedNodeZ) {
            changed = true;
        }
        pe$announcedBound = pe$nodeBound;
        pe$announcedNodeX = pe$nodeX;
        pe$announcedNodeY = pe$nodeY;
        pe$announcedNodeZ = pe$nodeZ;
        return changed;
    }

    /** The absolute pattern slot holding that very pattern, or {@code -1} when this port holds none of it. */
    public final int pe$patternSlotOf(ICraftingPatternDetails details) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || details == null) return -1;
        final int size = Math.min(PE_INVENTORY_SIZE, inventory.length);
        for (int slot = PE_PATTERN_START; slot < size; slot++) {
            if (pe$holdsPattern(slot, details)) return slot;
        }
        return -1;
    }

    private boolean pe$holdsPattern(int slot, ICraftingPatternDetails details) {
        final ItemStack there = pe$slot(slot);
        if (there == null || !(there.getItem() instanceof ICraftingPatternItem)) return false;
        final ItemStack declared = details.getPattern();
        if (declared == null || declared.getItem() == null) return false;
        return there.getItem() == declared.getItem() && there.getItemDamage() == declared.getItemDamage()
            && ItemStack.areItemStackTagsEqual(there, declared);
    }

    // ---------------------------------------------------------------- why a pattern was not announced

    /** The last "this pattern was not announced, because..." line, or {@code null}. Read by the status row. */
    public final String pe$lastSkip() {
        return pe$skipText;
    }

    private void pe$noteSkip(int slot, String why) {
        if (slot == pe$skipSlot && why != null && why.equals(pe$skipText)) return;
        pe$skipSlot = slot;
        pe$skipText = "slot " + slot + ": " + why;
    }

    // ---------------------------------------------------------------- one craft

    /** <b>Whether a pushed pattern can be settled at all</b> - the read-only half of {@link #pe$craft}. */
    public final String pe$unservable(ICraftingPatternDetails details, World world) {
        if (details == null) return "pattern unreadable";
        final ItemStack note = pe$note();
        if (note == null) return PeHeavenlyResearchTable.PE_NO_INPUT;
        if (PeHeavenlyResearchTable.pe$researchKey(note) == null) return PeHeavenlyResearchTable.PE_NO_KEY;
        if (!pe$nodeBound) return PeHeavenlyResearchTable.PE_NO_NODE;
        if (!PeThaumcraftNodeLink.pe$checkable(world, pe$nodeX, pe$nodeY, pe$nodeZ)) {
            return PeHeavenlyResearchTable.PE_NODE_UNLOADED;
        }
        if (PeThaumcraftNodeLink.pe$aspectsAt(world, pe$nodeX, pe$nodeY, pe$nodeZ) == null) {
            return PeHeavenlyResearchTable.PE_NO_NODE;
        }
        return null;
    }

    /**
     * <b>The body of one push</b>, and the order is the rule of this wave - every step says why it sits where it does:
     * <ol>
     * <li>the note - no research note in the input slot refuses before anything is read (and one without a key refuses with
     * {@link PeHeavenlyResearchTable#PE_NO_KEY}, because the pure note it would become could never finish anything);</li>
     * <li>the node - no binding refuses with {@code no bound node}; a binding whose node is <b>gone</b> is dropped here, while
     * one whose chunk is merely not loaded is <b>kept</b> and reported as {@code node unloaded};</li>
     * <li>the six aspects - <b>all of them are compared first</b> ({@link PeHeavenlyResearchTable#pe$shortfall}) and one short
     * aspect refuses the whole settlement with {@code essentia short}: nothing written, nothing drawn, note kept;</li>
     * <li>the output - asked for (simulate) and then committed, each on its own copy;</li>
     * <li>the bill - the essentia is drawn for real now, and a shortfall beyond this point is only ever <em>diagnosed</em>,
     * because the product has already landed and nothing may answer {@code false} after the commit;</li>
     * <li>the note - spent last, one item, again diagnosis only.</li>
     * </ol>
     * The one path that can still answer {@code false} after the commit is a store refusal itself, which returns before the
     * draw - so "essentia spent, no product" cannot happen, and neither can "product landed, note kept".
     *
     * <p><b>Which book it settles is an argument</b>: {@code noteSlot} names one of the nine note slots, so AE2's push can
     * settle the head of the queue while the passive clock walks the whole queue slot by slot. Everything else - the order
     * above, the aspect bill, the product - is the same for every slot, and the only state that is per slot is the stamp the
     * commit leaves behind ({@link #pe$settledAt}).</p>
     */
    private boolean pe$craft(ICraftingPatternDetails details, InventoryCrafting table, int noteSlot) {
        if (!functional() || pe$host == null) return false;
        // 输入的槽号只可能是那九格之一:越界就是调用方写错了,此时不花任何东西。
        if (noteSlot < PE_INPUT_SLOT || noteSlot >= PE_PATTERN_START) return false;
        // 不推料的那一条（{@link #pe$tick} 传的是 null）没有“样板区里这一张”可言：样板槽只是 AE2 这条的前提。
        if (details != null && pe$patternSlotOf(details) < 0) return false;
        final World world = pe$world();
        final ItemStack note = pe$noteAt(noteSlot);
        if (note == null) {
            pe$note(PeHeavenlyResearchTable.PE_NO_INPUT, false);
            return false;
        }
        if (world == null || !pe$nodeBound) {
            pe$note(PeHeavenlyResearchTable.PE_NO_NODE, false);
            return false;
        }
        final Map<String, Integer> held = PeThaumcraftNodeLink.pe$aspectsAt(world, pe$nodeX, pe$nodeY, pe$nodeZ);
        if (held == null) {
            // 失效即解绑;但"区块没加载"不是失效,那种情况绑定留着,只报状态。
            if (PeThaumcraftNodeLink.pe$checkable(world, pe$nodeX, pe$nodeY, pe$nodeZ)) {
                pe$unbind();
                pe$note(PeHeavenlyResearchTable.PE_NO_NODE, false);
            } else {
                pe$note(PeHeavenlyResearchTable.PE_NODE_UNLOADED, false);
            }
            return false;
        }
        final String shortTag = PeHeavenlyResearchTable.pe$shortfall(held, PeThaumcraftNodeLink.PE_PRIMAL,
            PeHeavenlyResearchTable.PE_PRIMAL_COST);
        if (shortTag != null) {
            pe$note(PeHeavenlyResearchTable.pe$shortfallText(shortTag,
                PeHeavenlyResearchTable.pe$amount(held, shortTag), PeHeavenlyResearchTable.PE_PRIMAL_COST), false);
            return false;
        }
        // 一次转化只归一条路,而且是<b>按槽</b>算的:被动那一拍与 AE2 的推料都走到这里,谁先在某一格成交谁就给那一格盖下
        // tick 戳,同 tick 的另一条对这一格到此让位。不同槽之间互不影响——一拍转九本正是靠这一点。
        // 让位不改状态串、不花一本笔记:AE2 拿到 false 就是“稍后再试”(见 {@link #pushPattern}),任务不会被丢。
        final long tick = pe$tickNow();
        if (tick >= 0 && pe$settledAt[noteSlot] == tick) return false;
        // 产物是转化物,不是配方产物:数量恒为 1,不过光谱增产(见 PeHeavenlyResearchTable#pe$pure)。
        final ItemStack product = PeHeavenlyResearchTable.pe$pure(ObjHandler.pureNote, note);
        if (product == null) {
            pe$note(PeHeavenlyResearchTable.PE_NO_KEY, false);
            return false;
        }
        if (!pe$host.storePartial(product.copy(), true)) {
            pe$note(PeHeavenlyResearchTable.PE_NO_OUTPUT, false);
            return false;
        }
        if (!pe$host.storePartial(product.copy(), false)) {
            pe$note(PeHeavenlyResearchTable.PE_NO_OUTPUT, false);
            return false;
        }
        // ---- 这里是提交点:以下每一步都不再回答 false。戳在这里落下:本 tick 这一格的转化从此归这条路。
        pe$settledAt[noteSlot] = tick;
        pe$draw(world);
        pe$spend(noteSlot);
        pe$note(null, true);
        return true;
    }

    /** Draws the six aspects of ten, one at a time; a shortfall is diagnosed and never un-settles the craft. */
    private void pe$draw(World world) {
        final String[] tags = PeThaumcraftNodeLink.PE_PRIMAL;
        for (int i = 0; i < tags.length; i++) {
            final int got = PeThaumcraftNodeLink.pe$takeAt(world, pe$nodeX, pe$nodeY, pe$nodeZ, tags[i],
                PeHeavenlyResearchTable.PE_PRIMAL_COST);
            if (got < PeHeavenlyResearchTable.PE_PRIMAL_COST) {
                PEDiagnostics.note("pe.thaumcraft.heavenly.draw", new IllegalStateException(
                    "committed output but drew " + got + "/" + PeHeavenlyResearchTable.PE_PRIMAL_COST + " " + tags[i]));
            }
        }
    }

    /** Spends one research note of the slot this settlement named. Nothing here can refuse - the product has landed already. */
    private void pe$spend(int noteSlot) {
        try {
            decrStackSize(noteSlot, 1);
            markDirty();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.heavenly.spend", t);
        }
    }

    // ---------------------------------------------------------------- the clock

    /**
     * <b>The once-a-second round, driven by the block</b> (GregTech ticks the block's MTE and never a port, so nothing else
     * would ever run it): every {@link #PE_SETTLE_PERIOD} ticks the nine note slots are walked in order and <b>one book in
     * each</b> is settled - at most nine a round, never two out of one slot, nothing carried over.
     *
     * <p>A slot that cannot pay stops the round <b>at that book</b> instead of being skipped: the queue stays predictable
     * (the head is always the first thing to be served), and what is left simply waits for the next round. An empty queue is
     * <b>not</b> a refusal: the row has not been asked yet, and {@link #pe$statusText()} already ends its ready line with
     * {@code no note}.</p>
     *
     * <p>It is the <b>same settlement</b> AE2's push runs - {@link #pe$craft} with no pushed pattern, only a slot - so "there
     * is a note, the node is bound and stands in a loaded chunk, all six aspects are there, who lands last" has one
     * implementation and one order, and the page's status string is written by that one implementation as well
     * ({@code no research note} / {@code no bound node} / {@code essentia short <tag>}).</p>
     */
    public final void pe$tick(long aTick) {
        if (!functional() || pe$host == null) return;
        if (aTick % PE_SETTLE_PERIOD != 0) return;
        if (pe$firstNoteSlot() < 0) return;
        final long now = pe$tickNow();
        for (int slot = PE_INPUT_SLOT; slot < PE_PATTERN_START; slot++) {
            if (pe$noteAt(slot) == null) continue;
            // 这一格在本 tick 已经成交过(另一条路先到):跳过它,别的槽照转——"同一本笔记只转一次"就靠这一句与
            // pe$craft 里那一句同一条戳({@link #pe$settledAt})。
            if (now >= 0 && pe$settledAt[slot] == now) continue;
            try {
                // 成交不了就停在这一本:后面的槽等下一轮,而不是跳过去把队首晾着。
                if (!pe$craft(null, null, slot)) return;
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.heavenly.passive", t);
                return;
            }
        }
    }

    /** The world tick a settlement is stamped with, or {@code -1} while this port is in no world. */
    private long pe$tickNow() {
        final World world = pe$world();
        return world == null ? -1L : world.getTotalWorldTime();
    }

    // ---------------------------------------------------------------- the status line

    /** Records why the row refused; the block mirrors this string to its client once a second. */
    private void pe$note(String why, boolean settled) {
        final String text = why == null ? "" : why;
        pe$status = settled || text.length() <= PE_STATUS_MAX ? text : text.substring(0, PE_STATUS_MAX - 1) + "…";
        if (settled) pe$clear();
    }

    /** Forgets everything recorded about why something did not happen; a settled craft and a new binding both do. */
    private void pe$clear() {
        pe$status = "";
        pe$skipSlot = -1;
        pe$skipText = null;
    }

    /**
     * <b>那种原初源质在节点上还有多少</b>（只读访问器），{@code index} 是 {@code PeThaumcraftNodeLink#PE_PRIMAL} 的下标。
     * 这正是 {@link #pe$craft} 结算前比较的那个数，所以页上的“代价 / 存量”与真正的结算读的是同一份事实。
     * 没绑定、区块没加载或那里没有节点时答 0：那一页要的是“现在能不能结算”，解释由 {@link #pe$statusText()} 给。
     */
    public final int pe$nodeAmount(int index) {
        if (index < 0 || index >= PeThaumcraftNodeLink.PE_PRIMAL.length || !pe$nodeBound) return 0;
        final World world = pe$world();
        if (world == null) return 0;
        final Map<String, Integer> held = PeThaumcraftNodeLink.pe$aspectsAt(world, pe$nodeX, pe$nodeY, pe$nodeZ);
        return PeHeavenlyResearchTable.pe$amount(held, PeThaumcraftNodeLink.PE_PRIMAL[index]);
    }

    /** The recorded refusal, or {@code null} when the last push settled. */
    public final String pe$refusal() {
        return pe$status;
    }

    /**
     * <b>The line the panel prints</b>: the last refusal, else the last skip, else what the row is ready with. Empty while the
     * row is switched off, so a block that does not carry it prints nothing.
     */
    public final String pe$statusText() {
        if (!functional()) return "";
        if (pe$status != null && !pe$status.isEmpty()) return pe$status;
        final String skip = pe$skipText;
        if (skip != null) return skip;
        if (!pe$nodeBound) return "ready, unbound";
        return "ready node " + pe$nodeX + ", " + pe$nodeY + ", " + pe$nodeZ + (pe$note() == null ? " no note" : "");
    }

    // ---------------------------------------------------------------- NBT

    /** Writes the binding and the status line; the slots travel through the block's own slot codec. */
    public final void pe$writeToNBT(NBTTagCompound tag) {
        if (tag == null) return;
        PeThaumcraftNodeLink.pe$write(tag, pe$nodeX, pe$nodeY, pe$nodeZ, pe$nodeBound);
        tag.setString(NBT_STATUS, pe$status == null ? "" : pe$status);
    }

    /**
     * Reads them back; an absent binding flag loads as "unbound", which is what a save written before this row carries.
     * The slots are already in place when the block calls this (it loads them into {@code mInventory} first), so the page is
     * lifted into the queue layout here - see {@link #pe$migratePage()}.
     */
    public final void pe$readFromNBT(NBTTagCompound tag) {
        if (tag == null) return;
        final int[] triple = PeThaumcraftNodeLink.pe$read(tag);
        if (triple == null) {
            pe$unbind();
        } else {
            pe$nodeX = triple[0];
            pe$nodeY = triple[1];
            pe$nodeZ = triple[2];
            pe$nodeBound = true;
        }
        pe$status = tag.hasKey(NBT_STATUS) ? tag.getString(NBT_STATUS) : "";
        pe$migratePage();
    }

    /**
     * <b>Lifts a page saved before the note queue existed into the layout this wave has.</b> That page was one note at slot 0
     * with the 27 ghost patterns following at 1..27, so a <em>pattern</em> read out of slots 1..8 is now sitting where a note
     * belongs - the slot codec writes the absolute index and knows nothing about what a slot accepts. Such a stack is moved to
     * a free slot of the pattern area, which is empty in exactly that case (19 patterns land at 9..27, 8 more fit at 28..35).
     * Anything that cannot be placed is left where it is instead of being dropped: a lost pattern is a lost recipe.
     */
    private void pe$migratePage() {
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        for (int slot = PE_INPUT_SLOT + 1; slot < PE_PATTERN_START && slot < inventory.length; slot++) {
            final ItemStack stack = inventory[slot];
            if (stack == null || pe$isResearchNote(stack)) continue;
            final int free = pe$freePatternSlot();
            if (free < 0) return;
            inventory[free] = stack;
            inventory[slot] = null;
        }
    }

    /** The first empty pattern slot, or {@code -1} when the whole pattern area is taken. */
    private int pe$freePatternSlot() {
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return -1;
        final int size = Math.min(PE_INVENTORY_SIZE, inventory.length);
        for (int slot = PE_PATTERN_START; slot < size; slot++) {
            if (inventory[slot] == null) return slot;
        }
        return -1;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.RESEARCH_TABLE_CELESTIAL;
    }

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}).
     * Thaumcraft itself is part of the answer: with the mod absent there is no note to spend and no node to draw from.
     */
    @Override
    public boolean functional() {
        return PeThaumcraftLink.pe$present() && pe$host != null
            && pe$host.pe$roleEnabled(HatchRole.RESEARCH_TABLE_CELESTIAL);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchHeavenlyResearchPort(pe$host, mTier, mDescriptionArray);
    }

    /** The world of the block this port belongs to, or {@code null} while it is not in one. */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }
}
