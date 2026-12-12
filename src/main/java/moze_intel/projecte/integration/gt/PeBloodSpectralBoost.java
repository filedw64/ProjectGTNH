package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>The two spectral rows applied to the products of this block's own BloodMagic module.</b> The altar bridge
 * ({@link PeBloodMagicLink}) and the star-crushing bridge ({@link PeStarCrushing}) both hand finished products to
 * {@code MTEHatchProjectEBase#storePartial} as they come, one craft at a time - so {@code ceil(5n/4)} of a row of 1 and
 * {@code ceil(n^E)} of a single item could never be paid as the row documents it: the ceiling belongs to the merged
 * per-type total of one block, not to each craft and not to each deposit. This class is the only place that holds that
 * total, and the only place either formula is reached from these two modules.
 *
 * <p><b>Which rule, and why it is read off this block alone.</b> A block carries at most one of the two spectral rows
 * ({@code MTEHatchPanGalactic#pe$supportedRoles} has row 27, {@code MTEHatchRedMatterUltimate#pe$supportedRoles} has row
 * 28, {@code MTEHatchDarkMatterSuper#pe$supportedRoles} has neither), so there is nothing to arbitrate across blocks and
 * the answer is local: the pan-galactic row wins if it is switched on, then the atom row, else {@code null}. That is the
 * same priority {@code PeCelestialModules#spectralRule} gives the recipe boundaries, and it is deliberately the same
 * {@link PeSpectralRule} value object, so the exponent and the order this class pays can never disagree with what a GT
 * settlement pays on the very same block. The exponent and the order are read on every resolution rather than cached:
 * both are panel parameters of the block, and a settlement made one tick after the player moved the slider must already
 * carry the new value.</p>
 *
 * <p><b>Why the total is buffered instead of paid on arrival.</b> {@code PeSpectralRule} carries one rounding rule per
 * settlement and {@code PeSpectralOutputs#amplifiedExact} applies it to whatever total it is handed, so handing it a
 * single craft's row pays {@code ceil(1^E)} = 1 - the row would be invisible. Buffering the merged per-type total is
 * what makes the formula mean what {@link HatchRole#SPECTRAL_DECOMPOSITION} documents.</p>
 *
 * <p><b>The window, and the one rounding per type per settlement.</b> {@value #PE_WINDOW_TICKS} ticks: both bridges run
 * on the block's own ten-tick clock ({@code MTEHatchProjectEBase#pe$tickBloodLink}), so a window of four passes is the
 * smallest span that always contains a full clock period (a settle is therefore never late by more than one pass), it is
 * shorter than the altar's own {@code TEAltar.BASE_RECIPE_DELAY} of 100 ticks, so a finished infusion is never held for
 * longer than one vanilla recipe interval, and it is long enough that several altar cycles of the same product merge into
 * one ceiling instead of being rounded up once per cycle. A settle computes {@code amplifiedExact(rawTotal, rule)} once
 * per type and moves the result to {@link Entry#settled}; an amount that has been through the formula never returns to
 * {@link Entry#raw}, so no total is ever amplified twice and a rule edit between two windows cannot re-round stock that
 * was already paid.</p>
 *
 * <p><b>A refusal is not a loss.</b> The delivery keeps {@code storePartial}'s simulate-then-commit contract (see
 * {@link #pe$store}): the network is asked first, and only an accepted row is really stored, so a refusal never leaves a
 * half-deposit in the ME ledger. What the network refuses stays in {@link Entry#settled} and is offered again on the next
 * clock pass - the buffer only gives an amount up when the block itself is going away, and that case is logged
 * ({@link #pe$closeLocked}) because a block that is being broken has nowhere left to keep it.</p>
 *
 * <p><b>What the common case costs.</b> {@link #pe$take} asks {@link #pe$ruleFor} first and returns {@code false} when
 * no spectral row is switched on, which is one role-bit test on the block and no allocation at all; both bridges then run
 * their emission path exactly as they did before this class existed. The dark matter tier carries neither row, so it is
 * the standing regression test for "this feature changed nothing when it is off".</p>
 */
public final class PeBloodSpectralBoost {

    /**
     * {@value} ticks: the span one merged per-type total is allowed to grow in before it is rounded once. Four passes of
     * the block's ten-tick BloodMagic clock ({@code MTEHatchProjectEBase#pe$tickBloodLink}), i.e. delivery is late by at
     * most one further pass; shorter than {@code TEAltar.BASE_RECIPE_DELAY} (100 ticks) so a finished infusion is held at
     * most one vanilla recipe interval; long enough that consecutive crafts of the same product merge into one ceiling.
     */
    public static final int PE_WINDOW_TICKS = 40;

    /** 一行最多这么多：{@code ItemStack.stackSize} 是 {@code int}，再宽的一笔只能拆成多行交。 */
    private static final BigInteger PE_ROW_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final BigInteger PE_ZERO = BigInteger.ZERO;

    /** 每块仓室一个窗口：键是底座方块实体（{@code TileEntity} 不覆写 equals/hashCode，就是按身份比），弱键免得留下方块。 */
    private static final Map<Object, Window> PE_WINDOWS = new WeakHashMap<Object, Window>();
    private static final Object PE_LOCK = new Object();
    private static final Object[] PE_NO_KEYS = new Object[0];

    /** 世界/区块卸载那条兜底只装一次；装不上也记住，同一个失败不重复试。 */
    private static boolean pe$unloadHook;

    private PeBloodSpectralBoost() {}

    // ------------------------------------------------------------------ (a) 规则解析

    /**
     * The rule this block pays on the products of its own BloodMagic module, or {@code null} when it pays nothing.
     *
     * <p>Read in the priority {@code PeCelestialModules#spectralRule} documents - pan-galactic first, then atom, else
     * none - but off this block instead of off a machine: these two modules already hold the block
     * ({@code PeBloodMagicLink#pe$hatchOf}, {@code PeStarCrushing#pe$mteOf}), and {@code PeBigParallel.moduleHost} needs
     * a controller this module does not have. A block with neither row switched on - the dark matter tier always, the
     * other two until the player enables the row - answers {@code null}, and every caller then emits exactly what it
     * emitted before.</p>
     */
    public static PeSpectralRule pe$ruleFor(MTEHatchProjectEBase block) {
        if (block == null) return null;
        return pe$rule(block.pe$roleEnabled(HatchRole.SPECTRAL_DECOMPOSITION), block.pe$spectralExponent(),
            block.pe$spectralOrder(), block.pe$roleEnabled(HatchRole.ATOM_SPECTRAL));
    }

    /**
     * The priority, separated from the block so it can be pinned without a tile entity: pan-galactic (adjustable
     * ceil(n^E), this block's own exponent and order) beats atom (the fixed linear ceil(5n/4), which
     * {@code PeSpectralOutputs#amplified} pays for {@link HatchRole#ATOM_SPECTRAL} regardless of either parameter).
     */
    static PeSpectralRule pe$rule(boolean panGalactic, int exponentMilli, int order, boolean atom) {
        if (panGalactic) return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli, order);
        if (atom) return PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, PeSpectralRule.DEFAULT_EXPONENT_MILLI);
        return null;
    }

    // ------------------------------------------------------------------ (b) 合并与结清

    /**
     * Takes one product into this block's buffer.
     *
     * @return whether it was taken; {@code false} means "no spectral row is switched on here", and the caller must emit
     *         the product exactly as it did before this class existed
     */
    public static boolean pe$take(MTEHatchProjectEBase block, ItemStack product) {
        final PeSpectralRule rule = pe$ruleFor(block);
        if (rule == null) return false;
        if (product == null || product.stackSize <= 0) return false;
        final Object hatchKey = pe$keyOf(block);
        if (hatchKey == null) return false;
        pe$installUnloadHook();
        pe$buffer(hatchKey, rule, product, BigInteger.valueOf(product.stackSize), pe$now(hatchKey),
            pe$deposit(hatchKey));
        return true;
    }

    /**
     * Settles the window once it is due, and closes it when the rule it was filled under no longer holds.
     *
     * <p>Called from both bridges' ten-tick refresh, i.e. even on a pass that produced nothing, so a buffer filled by the
     * last craft of a run is settled on schedule instead of waiting for the next product.</p>
     */
    public static void pe$clock(MTEHatchProjectEBase block) {
        final PeSpectralRule rule = pe$ruleFor(block);
        final Object hatchKey = pe$keyOf(block);
        if (hatchKey == null) return;
        pe$clock(hatchKey, rule, pe$now(hatchKey), pe$deposit(hatchKey));
    }

    /**
     * Settles everything this block still holds and drops its window: the module was switched off, the binding was
     * replaced or lost, or the block itself is going away. Whatever the network refuses here is reported by
     * {@link #pe$closeLocked}; it cannot be kept past the block's life.
     */
    public static void pe$flush(Object hatchKey) {
        if (hatchKey == null) return;
        synchronized (PE_LOCK) {
            final Window window = PE_WINDOWS.get(hatchKey);
            if (window == null) return;
            pe$closeLocked(hatchKey, window, pe$deposit(hatchKey));
        }
    }

    /** One merged total, rounded exactly once by the row's own formula; a {@code null} rule hands the amount back. */
    static BigInteger pe$settled(BigInteger raw, PeSpectralRule rule) {
        return PeSpectralOutputs.amplifiedExact(raw, rule);
    }

    static void pe$buffer(Object hatchKey, PeSpectralRule rule, ItemStack template, BigInteger amount, long now,
        Deposit deposit) {
        if (hatchKey == null || rule == null || template == null || amount == null || amount.signum() <= 0) return;
        synchronized (PE_LOCK) {
            Window window = PE_WINDOWS.get(hatchKey);
            if (window == null) {
                window = new Window(rule, now);
                PE_WINDOWS.put(hatchKey, window);
            } else if (!window.rule.equals(rule)) {
                // 面板改了指數/順序，或者光譜行換了一條：舊規則下攒的那筆必須按舊規則結清，不能拿新規則重算。
                pe$settleLocked(window, deposit);
                window.rule = rule;
                window.since = now;
            } else if (now < 0L || now - window.since >= PE_WINDOW_TICKS) {
                pe$settleLocked(window, deposit);
                window.since = now;
            }
            final Key key = new Key(template);
            Entry entry = window.entries.get(key);
            if (entry == null) {
                entry = new Entry(template);
                window.entries.put(key, entry);
            }
            entry.raw = entry.raw.add(amount);
            // 没有世界时间的方块攒不了：立刻结清，产物不会停在没人再过问的缓冲里。
            if (now < 0L) pe$settleLocked(window, deposit);
            pe$pruneLocked(hatchKey, window);
        }
    }

    static void pe$clock(Object hatchKey, PeSpectralRule rule, long now, Deposit deposit) {
        if (hatchKey == null) return;
        synchronized (PE_LOCK) {
            final Window window = PE_WINDOWS.get(hatchKey);
            if (window == null) return;
            if (rule == null || !window.rule.equals(rule)) {
                // 行關了、或規則變了：按攒的時候那條規則結清並拆窗口，攒下的東西不按新規則重算。
                pe$closeLocked(hatchKey, window, deposit);
                return;
            }
            if (now < 0L || now - window.since >= PE_WINDOW_TICKS) {
                pe$settleLocked(window, deposit);
                window.since = now;
            }
            pe$pruneLocked(hatchKey, window);
        }
    }

    static void pe$flush(Object hatchKey, Deposit deposit) {
        if (hatchKey == null) return;
        synchronized (PE_LOCK) {
            final Window window = PE_WINDOWS.get(hatchKey);
            if (window == null) return;
            pe$closeLocked(hatchKey, window, deposit);
        }
    }

    /**
     * One type's settle: the raw total is rounded once, and the rounded amount is what gets delivered.
     *
     * <p>The two fields are what make "never amplify an amount that has already been amplified" structural rather than a
     * promise: {@link Entry#raw} is the only input of {@link #pe$settled} and it is emptied by that call, so a second
     * settle of the same stock can only deliver {@link Entry#settled}, never re-round it. A refused row therefore keeps
     * the exact amount the network was offered, which is also what makes the retry idempotent.</p>
     *
     * @return what is still held for this type after the attempt, {@code 0} when the whole total left
     */
    private static BigInteger pe$settleEntryLocked(Entry entry, PeSpectralRule rule, Deposit deposit) {
        if (entry.raw.signum() > 0) {
            entry.settled = entry.settled.add(pe$settled(entry.raw, rule));
            entry.raw = PE_ZERO;
        }
        while (entry.settled.signum() > 0) {
            final int row = entry.settled.min(PE_ROW_MAX).intValue();
            // 拒絕就停在這裡：這一筆原樣留在 settled 裡，下個窗口再問一次，既不丟也不重複記賬。
            if (!deposit.accept(entry.template, row)) return entry.settled;
            entry.settled = entry.settled.subtract(BigInteger.valueOf(row));
        }
        return PE_ZERO;
    }

    /** Settles every type of one window; {@code deposit == null} means "nowhere to deliver", i.e. every row is held. */
    private static BigInteger pe$settleLocked(Window window, Deposit deposit) {
        final Deposit sink = deposit == null ? PE_NOWHERE : deposit;
        BigInteger held = PE_ZERO;
        for (Entry entry : window.entries.values()) {
            held = held.add(pe$settleEntryLocked(entry, window.rule, sink));
        }
        return held;
    }

    /** Settles and drops the window; whatever the network would not take is reported, because the block is going away. */
    private static void pe$closeLocked(Object hatchKey, Window window, Deposit deposit) {
        final BigInteger held = pe$settleLocked(window, deposit);
        PE_WINDOWS.remove(hatchKey);
        if (held.signum() <= 0) return;
        // 方塊正在消失，ME 又收不下：只能把丟掉的數量吵出來，絕不靜默吞產物。
        if (GTHatchConfig.debug()) PELogger.logWarn("[PEBlood] spectral stock dropped: the ME refused " + held);
        PEDiagnostics.note("PeBloodSpectralBoost.pe$closeLocked",
            new IllegalStateException("spectral stock refused and dropped: " + held));
    }

    /** Drops the types that are fully delivered, and the window itself once nothing is held. */
    private static void pe$pruneLocked(Object hatchKey, Window window) {
        final Iterator<Map.Entry<Key, Entry>> iterator = window.entries.entrySet().iterator();
        while (iterator.hasNext()) {
            final Entry entry = iterator.next().getValue();
            if (entry.raw.signum() <= 0 && entry.settled.signum() <= 0) iterator.remove();
        }
        if (window.entries.isEmpty()) PE_WINDOWS.remove(hatchKey);
    }

    // ------------------------------------------------------------------ 交付

    /**
     * One row, offered to the network the way both bridges already did it: ask with {@code simulate = true}, and only a
     * "yes, the whole row" is followed by a real store. Each call gets its own copy because a successful store zeroes the
     * stack it is handed, and the buffer's template must survive for the retry.
     */
    static boolean pe$store(MTEHatchProjectEBase block, ItemStack template, int count) {
        if (block == null || template == null || count <= 0) return false;
        final ItemStack probe = template.copy();
        probe.stackSize = count;
        if (!block.storePartial(probe, true)) return false;
        final ItemStack commit = template.copy();
        commit.stackSize = count;
        return block.storePartial(commit, false);
    }

    /** Where a settled row goes: the block's ME output, or a test's own ledger. */
    public interface Deposit {
        boolean accept(ItemStack template, int count);
    }

    /** 交不出去的兜底：沒有方塊可交時每一行都算被拒，於是原樣留在緩衝裡。 */
    private static final Deposit PE_NOWHERE = new Deposit() {
        @Override public boolean accept(ItemStack template, int count) {
            return false;
        }
    };

    /** 一塊倉室的交付口：每次真正要交的時候才解開方塊，方塊被換掉也不會交到舊的那一個。 */
    private static final class MeDeposit implements Deposit {
        private final Object hatchKey;

        MeDeposit(Object hatchKey) {
            this.hatchKey = hatchKey;
        }

        @Override public boolean accept(ItemStack template, int count) {
            return pe$store(pe$blockOf(hatchKey), template, count);
        }
    }

    private static Deposit pe$deposit(Object hatchKey) {
        return new MeDeposit(hatchKey);
    }

    // ------------------------------------------------------------------ 世界卸載

    /**
     * 世界/區塊卸載的兜底，只裝一次：一個區塊被卸下來之後這塊倉室不再 tick，綁定的租約也就不會再到期，
     * 所以這是"最後一次还能把攒下的產物交出去"的機會。
     */
    private static void pe$installUnloadHook() {
        if (pe$unloadHook) return;
        pe$unloadHook = true;
        try {
            MinecraftForge.EVENT_BUS.register(new PeUnloadHook());
        } catch (Throwable t) {
            // 裝不上就少了這一道兜底，其余四个刷新点照样結清；这里只留证据，绝不把产物路径炸掉。
            PEDiagnostics.note("PeBloodSpectralBoost.pe$installUnloadHook", t);
        }
    }

    /**
     * 具名公開類，不是匿名類：Forge 用 ASM 生成事件調用器，匿名子類會被判成包私有合成類，調用時炸
     * {@code IllegalAccessError}（見 {@code PEGTHatchNetwork.TickHandler} 的同一條註釋）。
     */
    public static final class PeUnloadHook {

        @SubscribeEvent
        public void pe$onWorldUnload(WorldEvent.Unload event) {
            pe$flushWorld(event.world);
        }

        @SubscribeEvent
        public void pe$onChunkUnload(ChunkEvent.Unload event) {
            pe$flushChunk(event.getChunk());
        }
    }

    private static void pe$flushWorld(World world) {
        if (world == null) return;
        for (Object hatchKey : pe$keys()) {
            if (hatchKey instanceof TileEntity && ((TileEntity) hatchKey).getWorldObj() == world) pe$flush(hatchKey);
        }
    }

    private static void pe$flushChunk(Chunk chunk) {
        if (chunk == null) return;
        for (Object hatchKey : pe$keys()) {
            if (!(hatchKey instanceof TileEntity)) continue;
            final TileEntity tile = (TileEntity) hatchKey;
            if (tile.getWorldObj() != chunk.worldObj) continue;
            if ((tile.xCoord >> 4) != chunk.xPosition || (tile.zCoord >> 4) != chunk.zPosition) continue;
            pe$flush(hatchKey);
        }
    }

    /** 快照：結清會改這張表，邊遍歷邊改會炸 {@code ConcurrentModificationException}。 */
    private static Object[] pe$keys() {
        synchronized (PE_LOCK) {
            return PE_WINDOWS.isEmpty() ? PE_NO_KEYS : PE_WINDOWS.keySet().toArray();
        }
    }

    // ------------------------------------------------------------------ 身份与时钟

    /** 登記表的身份鍵：倉室的底座方塊實體，與兩個橋用的鍵是同一個對象。 */
    static Object pe$keyOf(MTEHatchProjectEBase block) {
        if (block == null) return null;
        final IGregTechTileEntity base = block.getBaseMetaTileEntity();
        return base == null ? null : base;
    }

    /** 底座方塊實體背後的方塊；拿不到就是 {@code null}，交付一律按"被拒"處理。 */
    static MTEHatchProjectEBase pe$blockOf(Object hatchKey) {
        if (!(hatchKey instanceof IGregTechTileEntity)) return null;
        final IMetaTileEntity mte = ((IGregTechTileEntity) hatchKey).getMetaTileEntity();
        return mte instanceof MTEHatchProjectEBase ? (MTEHatchProjectEBase) mte : null;
    }

    /** 這塊倉室的世界時間；沒有世界就是 {@code -1}，表示"攢不了、立刻結清"。 */
    static long pe$now(Object hatchKey) {
        if (!(hatchKey instanceof TileEntity)) return -1L;
        final World world = ((TileEntity) hatchKey).getWorldObj();
        return world == null ? -1L : world.getTotalWorldTime();
    }

    // ------------------------------------------------------------------ 内部结构

    /** 一塊倉室的窗口：攒的規則、窗口起點、以及按類型分開的兩段數量。 */
    private static final class Window {
        private PeSpectralRule rule;
        private long since;
        private final Map<Key, Entry> entries = new LinkedHashMap<Key, Entry>();

        Window(PeSpectralRule rule, long since) {
            this.rule = rule;
            this.since = since;
        }
    }

    /** 一個類型的帳：{@link #raw} 還沒取整，{@link #settled} 已經取過整、只等著交出去。 */
    private static final class Entry {
        private final ItemStack template;
        private BigInteger raw = PE_ZERO;
        private BigInteger settled = PE_ZERO;

        Entry(ItemStack template) {
            final ItemStack copy = template.copy();
            copy.stackSize = 1;
            this.template = copy;
        }
    }

    /** 類型身份與 {@code PeSpectralOutputs.Key} 同一個判據：物品按身份、傷害值、以及 NBT 的內容相等。 */
    private static final class Key {
        private final Item item;
        private final int damage;
        private final NBTTagCompound tag;

        Key(ItemStack stack) {
            this.item = stack.getItem();
            this.damage = stack.getItemDamage();
            this.tag = stack.getTagCompound();
        }

        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(item) + damage) + (tag == null ? 0 : tag.hashCode());
        }

        @Override public boolean equals(Object object) {
            if (!(object instanceof Key)) return false;
            final Key other = (Key) object;
            return item == other.item && damage == other.damage && Objects.equals(tag, other.tag);
        }
    }
}
