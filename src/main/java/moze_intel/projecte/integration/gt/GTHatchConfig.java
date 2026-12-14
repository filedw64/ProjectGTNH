package moze_intel.projecte.integration.gt;

import java.io.File;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import moze_intel.projecte.utils.PELogger;

/**
 * Configuration of the GregTech hatch line, kept in its own file so nothing here touches {@code ProjectE.cfg}.
 *
 * <p>Read from the hook that registers the hatches ({@code GTContent#register}), i.e. during GregTech's own preload
 * phase; every value is therefore already final by the time any hatch ticks.</p>
 */
public final class GTHatchConfig {

    private static final String CATEGORY = "gt.super_hatch";

    /** Lowest {@link #idCeiling} accepted: below this the band reaches into the ids GT and its addons already use. */
    public static final int MIN_ID_CEILING = 32100;
    /**
     * Highest {@link #idCeiling} accepted, which is also the last legal meta tile entity index:
     * {@code GregTechAPI.METATILEENTITIES} is allocated with {@code GregTechAPI.MAXIMUM_METATILE_IDS}
     * (= {@code Short.MAX_VALUE - 1} = 32766), so its legal indices are {@code 0..32765}.
     */
    public static final int MAX_ID_CEILING = 32765;
    /** Default {@link #idCeiling}: 65 free indices below the end of GT's array (see {@link #MAX_ID_CEILING}). */
    public static final int DEFAULT_ID_CEILING = 32700;

    /**
     * The value of a type cap or a flush budget that means "no cap at all". {@code 0} and not {@code -1}: the key is
     * read with {@code 0} as its lower bound, so a negative number typed into the file becomes "no cap" too.
     */
    public static final int NO_CAP = 0;
    /**
     * Default {@link #outputCacheTypes}: how many distinct item types the ME item output cache may hold at once.
     *
     * <p>Chosen far above anything a machine can produce rather than at a round number: the number of types one host
     * can emit is bounded by the outputs of the recipes it runs (a few thousand for a GregTech machine with every
     * recipe), so 65536 is "never in the way" while still keeping a broken network from growing the cache without
     * bound. The interesting case is not a batch, it is a grid that accepts nothing for hours - and that is what the
     * cap is for, see {@code MTEHatchProjectEBase#PE_MAX_CACHED_STACKS}.</p>
     */
    public static final int DEFAULT_OUTPUT_CACHE_TYPES = 65536;
    /** Default {@link #outputCacheFlushTypes}: item types one flush call may offer to the network (0 = no budget). */
    public static final int DEFAULT_OUTPUT_FLUSH_TYPES = 256;
    /** Default {@link #outputCacheFlushMillis}: milliseconds one flush call may spend (0 = no budget). */
    public static final int DEFAULT_OUTPUT_FLUSH_MILLIS = 3;

    /** Default of {@link #infusionStabilisers}: nothing listed, i.e. only the mod's own stabilisers count. */
    public static final String DEFAULT_INFUSION_STABILISERS = "";
    /**
     * Role 54's stabiliser whitelist, lower-cased registry names; empty unless {@code infusionStabilisers} lists some.
     * An item matches when its own registry name or the registry name of the block it places is on this set, with or
     * without the mod id - see {@code MTEHatchInfusionMatrixPort#pe$isStabiliser}.
     */
    private static java.util.Set<String> infusionStabilisers = java.util.Collections.emptySet();

    /** The one and only switch: off means no ProjectE hatch is a hatch at all (see {@link HatchRoles}). */
    private static boolean enabled = true;
    private static boolean debug = false;
    /**
     * The pattern input bus's own switch, separate from {@link #debug()} so a role log stays readable while the machine's
     * input path is traced: one line per link (pushPattern, inventories(), getItemInputs(), justUpdated(), call counts).
     */
    private static boolean patternDebug = false;
    /**
     * The ME item output's own switch, again separate from the other two so one path can be traced without the noise of
     * the others: one line per distinct answer of the output path (attach masks, storePartial, flushCache, the AE2
     * proxy), throttled inside {@code MTEHatchProjectEBase}.
     */
    private static boolean outputDebug = false;
    /**
     * How many distinct item types the ME item output cache may hold at once; {@link #NO_CAP} = no cap.
     *
     * <p><b>What it counts, and what it never counts.</b> Distinct item types, i.e. entries of the cache's
     * {@code IItemList}, not stacks and not amounts: the item output merges every stack of one type into the entry
     * that type already owns, so a batch at the {@code int} parallel ceiling (dozens of {@code Integer.MAX_VALUE}-sized
     * stacks, all of the same few outputs) adds nothing to this count, and one entry can carry more than a
     * {@code long} (see {@code MTEHatchProjectEBase#pe$absorb}). The cap therefore exists for exactly one failure: a
     * network that accepts nothing for a long time, where the cache grows one entry per type the machine produces and
     * nothing ever leaves. {@link #NO_CAP} removes even that bound.</p>
     *
     * <p><b>Where the number lands.</b> Written to {@code MTEHatchProjectEBase#PE_MAX_CACHED_STACKS} at load, because
     * two readers outside that class name the field directly (the void-protection answer in
     * {@code PeGtHatchRoleMixin} and the ME pane's cache line in {@code PEGTHatchClient}); the cache, the machine's
     * "the product really lands in ME" claim and the number the player reads are therefore one number, not three.</p>
     */
    private static int outputCacheTypes = DEFAULT_OUTPUT_CACHE_TYPES;
    /**
     * AE2 insert attempts one flush call may make, {@link #NO_CAP} = as many as the cache needs.
     *
     * <p>It counts attempts, not types: an ordinary type costs one, and a type holding more than a {@code long} costs
     * one more per whole {@code long} behind it ({@code MTEHatchProjectEBase#pe$refillFromOverflow}).</p>
     *
     * <p>A flush is one pass over the cache with an AE2 insert per type, and an insert into a large grid is not free
     * (simulate, modify, one monitor notification per listener). Unbudgeted, the first flush after a long offline
     * period would walk every type in one tick and stall the server; budgeted, the cache drains over several passes
     * because the flush resumes where it stopped ({@code MTEHatchProjectEBase#pe$flushSkip}). 256 per call is 12.8
     * per tick at the 20-tick flush cadence, i.e. far more drain rate than any machine produces new types - and each
     * type carries up to a {@code long} of items per attempt, so throughput is not what this budget limits.</p>
     */
    private static int outputCacheFlushTypes = DEFAULT_OUTPUT_FLUSH_TYPES;
    /**
     * Milliseconds one flush call may spend, {@link #NO_CAP} = no time budget. The second budget, because the first
     * one counts types, not their cost: one type on a grid with fifty storage cells and a busy terminal can cost more
     * than a hundred cheap ones. Whichever budget is reached first stops the pass.
     */
    private static int outputCacheFlushMillis = DEFAULT_OUTPUT_FLUSH_MILLIS;

    /**
     * Sticky not-consumed leases: a catalyst borrowed into the slots that belong to one pattern stays there while that
     * pattern stays installed, instead of being given back one second after the batch behind it went quiet (the
     * {@code pe$ncSticky} answer of {@code NcSlotLease.Host}).
     */
    private static boolean ncSticky = true;
    /** Quiet ticks after which a sticky lease is given back anyway, so an idle machine does not sit on catalysts. */
    private static int ncIdleTicks = 400;
    /** Ticks one successful network extraction is trusted, i.e. how long a repeated placement skips the SIMULATE. */
    private static int ncAvailabilityTicks = 100;

    /**
     * {@link PEDiagnostics}' switch: on writes the {@code [PEDiag]} startup lines, off makes every mark and note return on
     * its first statement.
     *
     * <p>On by default, because a single start is enough to answer what those lines were added for; from then on the key is
     * the way to get a quiet log back without a recompile. Read first in {@link #load}, and pushed to
     * {@link PEDiagnostics#setEnabled} from its {@code finally} block, so that {@code false} silences the marks that ran
     * before the file was read as well.</p>
     */
    private static boolean diagnostics = true;

    /**
     * Top of the band {@code GTContent} allocates meta tile entity ids from; the bottom of that band is 32000 there.
     *
     * <p><b>Why the top is not the top of GT's id space.</b> {@code GregTechAPI.MAXIMUM_METATILE_IDS} is
     * {@code Short.MAX_VALUE - 1} (= 32766) and {@code GregTechAPI.METATILEENTITIES} is allocated with exactly that value,
     * so the legal indices are {@code 0..32765}. A build that allocated downwards from the very top really did take 32765
     * (dark matter), 32764 (red matter) and 32763 (pan-galactic) and crashed on 100% of starts - with {@code enabled} both
     * true and false; the same build allocating from 32700 downwards starts cleanly and logs not a single note, i.e. no
     * exception was caught anywhere. The default therefore stops at 32700, which leaves the 65 highest indices free for GT
     * and its addons - several of them walk the array with arithmetic such as {@code id + 1}.</p>
     *
     * <p><b>Why it is a key and not a constant.</b> The causal experiment ("does 32765 crash again?") has to be repeatable
     * and revertible by editing {@code ProjectE/gt_hatch.cfg}, not by recompiling. Out-of-range values are clamped to
     * {@link #MIN_ID_CEILING}..{@link #MAX_ID_CEILING} with one warning, see {@link #pe$readIdCeiling}.</p>
     */
    private static int idCeiling = DEFAULT_ID_CEILING;

    /** Lowest {@link #stockingItemCap()} / {@link #stockingFluidCap()} accepted: a cap of 0 would expose nothing at all. */
    public static final int MIN_STOCKING_CAP = 1;
    /**
     * Highest cap accepted, and the highest one that can reach a recipe check at all: {@code ItemStack.stackSize} and
     * {@code FluidStack.amount} are {@code int}s, so 2,147,483,647 is the largest count one slot can hand out. AE2's
     * {@code long} sizes (up to 9.2e18) are a storage quantity behind {@code IAEItemStack}, never an exposure.
     */
    public static final int MAX_STOCKING_CAP = Integer.MAX_VALUE;
    /**
     * Default {@link #stockingItemCap()}: {@code Integer.MAX_VALUE}, i.e. "no artificial cap" - an exposure is then simply
     * whatever the network holds, truncated at the width of an {@code ItemStack.stackSize}.
     */
    public static final int DEFAULT_STOCKING_ITEM_CAP = Integer.MAX_VALUE;
    /** The fluid counterpart of {@link #DEFAULT_STOCKING_ITEM_CAP}: {@code Integer.MAX_VALUE} mB, the width of an amount. */
    public static final int DEFAULT_STOCKING_FLUID_CAP = Integer.MAX_VALUE;

    /**
     * Lowest and highest {@link #stockingCapMultiplier()} accepted, and its default. The multiplier is the unit the stocking
     * page calls "x int32": the live cap of one slot is {@code multiplier * base cap}, so {@code 1} means the int width
     * ({@code 2,147,483,647}) and {@code 3} means about {@code 6.4e9}. The upper end is the one that reaches {@code 9.22e18}:
     * {@code 4294967296 * 2147483647 = 9223372034707292160}, just below {@code Long.MAX_VALUE} - the reason the multiplier is
     * a {@code long} and not an {@code int}.
     *
     * <p>The multiplier never makes one recipe check see a {@code long}: an {@code ItemStack.stackSize} stays an {@code int},
     * so a single exposure is still truncated at {@code 2147483647} and the rest of the budget is spent by the following
     * checks (see {@code MTEHatchStockingInputPort} for the accounting).</p>
     */
    public static final long MIN_STOCKING_MULTIPLIER = 1L;
    public static final long MAX_STOCKING_MULTIPLIER = 4294967296L;
    public static final long DEFAULT_STOCKING_MULTIPLIER = 1L;

    /** Lowest and highest {@link #stockingRefreshTicks()} accepted, and its default (one second, the port's old clock). */
    public static final int MIN_STOCKING_REFRESH = 1;
    public static final int MAX_STOCKING_REFRESH = 65535;
    public static final int DEFAULT_STOCKING_REFRESH = 20;

    /**
     * Lowest and highest {@link #stockingMinPerSlot()} accepted, and its default: {@code 0} means "no minimum", i.e. a
     * declaration is exposed as soon as the network has anything of it. The minimum is a count for items and milli-buckets
     * for fluids - one number per slot, the same unit its own channel counts in.
     */
    /** Shortest big parallel batch, in ticks; see {@link #bigParallelTargetDuration()}. */
    public static final int MIN_BIG_PARALLEL_TARGET_DURATION = 0;
    public static final int MAX_BIG_PARALLEL_TARGET_DURATION = 72000;
    public static final int DEFAULT_BIG_PARALLEL_TARGET_DURATION = 20;

    public static final int MIN_STOCKING_MIN_PER_SLOT = 0;
    public static final int MAX_STOCKING_MIN_PER_SLOT = Integer.MAX_VALUE;
    public static final int DEFAULT_STOCKING_MIN_PER_SLOT = 0;

    /**
     * Per-slot exposure cap of the stocking input port, in items; a block may override it in its own NBT. Read by the
     * port's exposure pass, so an edit here applies to every block that carries no override.
     */
    private static int stockingItemCap = DEFAULT_STOCKING_ITEM_CAP;
    /** The fluid counterpart of {@link #stockingItemCap}, in mB (1000 mB = 1 bucket). */
    private static int stockingFluidCap = DEFAULT_STOCKING_FLUID_CAP;
    /** The "x int32" multiplier of both caps; see {@link #stockingCapMultiplier()}. */
    private static long stockingCapMultiplier = DEFAULT_STOCKING_MULTIPLIER;
    /** How often the stocking port's free slots are declared from the network's type list, in ticks. */
    private static int stockingRefreshTicks = DEFAULT_STOCKING_REFRESH;
    /** Least of a type the stocking port exposes per slot, items and milli-buckets alike; {@code 0} is "no minimum". */
    private static int stockingMinPerSlot = DEFAULT_STOCKING_MIN_PER_SLOT;

    /** Lowest {@link #secondSelfSameTableMembers()}: {@code 1} is "one member per table", i.e. the same-table top-up off. */
    public static final int MIN_SECOND_SELF_TABLE_MEMBERS = 1;
    /** Highest {@link #secondSelfSameTableMembers()}: eight members of one table in one progress. */
    public static final int MAX_SECOND_SELF_TABLE_MEMBERS = 8;
    /** Default {@link #secondSelfSameTableMembers()}: four recipes of one table merged into one progress. */
    public static final int DEFAULT_SECOND_SELF_TABLE_MEMBERS = 4;

    /**
     * How many <b>different recipes of one table</b> role 29 may merge into one progress, e.g. the magnesium and the
     * beryllium recipe of the same furnace table.
     *
     * <p><b>Why it is per table and not per merge.</b> The union has always taken one member per table, so the number
     * that bounds "several recipes of the same table" is a count of that table's members; a merge then carries at most
     * {@code tables * this} members. {@link #MIN_SECOND_SELF_TABLE_MEMBERS} is therefore the switch: at {@code 1} every
     * table contributes the one member it always contributed, no remaining view is built, no table is searched a second
     * time, and the merge is the one this file built before the top-up existed.</p>
     *
     * <p><b>Why the top-up is bounded at all.</b> Every extra member is content that really is consumed from the same
     * input view, so the bound is a throughput choice and not a safety one - but an unbounded walk would turn one recipe
     * check into "everything this table can do with these items", which is neither what the player asked for nor cheap.
     * The value is clamped into {@link #MIN_SECOND_SELF_TABLE_MEMBERS}..{@link #MAX_SECOND_SELF_TABLE_MEMBERS} at load;
     * a value of {@code 0} or below is read as {@code 1} (off), so a hand-edited file cannot switch the feature on by
     * accident.</p>
     */
    private static int secondSelfSameTableMembers = DEFAULT_SECOND_SELF_TABLE_MEMBERS;

    private static boolean loaded = false;

    /**
     * TEMP-DIAG (W3a bisect, remove with the switches): the two wave 3 ports - the ME fluid output (role 5) and the
     * muffler (role 7) - are never created, so neither {@code MTEHatchOutputMEPort} nor {@code MTEHatchMufflerPort} enters
     * the load path. Everything else - the pattern port, the role table, the structure check - behaves exactly as before.
     */
    private static boolean diagSkipWave3Ports = false;
    /** TEMP-DIAG (W3a bisect, remove with the switches): the port's tile view stops declaring AE2's {@code IActionHost}. */
    private static boolean diagOmitActionHost = false;
    /** TEMP-DIAG (W3a bisect, remove with the switches): the {@code addMufflerToMachineList} injection takes no slot. */
    private static boolean diagSkipMufflerCollect = false;

    /**
     * The big parallel switch; see {@link PeBigParallel}. Default {@code false}, which is what makes the whole feature
     * free for a server that does not want it: the injected {@code ProcessingLogic} call site returns GregTech's own
     * helper on the first statement.
     */
    private static boolean bigParallel = false;
    /** Shortest duration a big parallel batch may run, in ticks; {@code 0} means "as fast as the resources allow". */
    private static int bigParallelTargetDuration = DEFAULT_BIG_PARALLEL_TARGET_DURATION;
    /**
     * The probability-collapse switch; see {@link PeChanceCollapseHelper}. Default {@code false}, and read only after
     * {@code bigParallel} has already answered yes: the collapse rides on the same helper, so it can never be on while the
     * feature it extends is off.
     */
    private static boolean probabilityCollapse = false;
    /**
     * Whether a role 24 machine fed by patterns may run its cross-parallel lanes off the pattern slots. The lane loop
     * re-opens one input view per lane and a pattern bus offers none, so without this such a machine answers
     * {@code blocked=no-stocking} and runs one recipe; off restores exactly that.
     */
    private static boolean divergencePatternLanes = true;
    /**
     * 工业转化桌的开关：桌压在本仓室上方时，本块失去全部原有职能，只当那张桌的样板宿主与 ME 桥。
     *
     * <p>默认 {@code true}，与 {@link #enabled} 是"与"关系：总开关关掉时它没有意义，总开关开着时它只决定这一个特性。
     * 关掉之后桌不分支、端口不建、样板不广播、NEI 也不注册——与这个特性从来没有存在过完全相同，所以这是"我现在不想
     * 要它"的那一个键。放在这个文件而不是 {@code ProjectE.cfg}：本特性没有 GT 就完全不存在（它的判据就是"下面那个
     * GT 仓室"），而 {@code ProjectE.cfg} 是纯 ProjectE 内容开关，一个永远无效的键不该出现在没有 GT 的整合包里。</p>
     */
    private static boolean industrialTransmutation = true;
    /**
     * Role 63's own switch - the underground-oil guard (地脉保护单元 / 压射反应仓 / 龙脉分析仪). On by default: the row already
     * costs dark matter, red matter or a Klein Star Omega, so it is a player decision and not a config decision. Off: the row
     * still exists and can be switched on in the panel, but it does nothing - no claim is filed, so
     * {@code PeGtUndergroundOilMixin} never sees a protected chunk and the fields behave exactly like stock GregTech - and no
     * settlement is paid, so no fuel is spent. ANDed with {@link #enabled()}.
     */
    private static boolean oilFieldGuard = true;
    /**
     * The forensic switch. {@code debug} answers "tell me what the machines decide"; this answers "tell me what the game
     * handed each block" - the AE proxy state, the inventory walk, the structure attach line. Those are read once per
     * tick per block, so leaving them on buries the decisions: one ten-minute session measured 629 proxy lines and
     * about 150 more of the same kind against 18 divergence lines. Off by default; turn it on for one session when the
     * question is about wiring rather than about scheduling.
     */
    private static boolean diagForensic = false;
    /**
     * 功能开关（<b>不是</b>诊断开关）：超级仓室（{@link MTEHatchProjectEBase} 的三个子类）让宿主多方块豁免
     * "仓室数量强制要求"。
     *
     * <p><b>开（默认 {@code true}）</b>：一座结构上只要挂着超级仓室，它的宿主就不必再满足 {@code HatchElement}
     * 声明的仓室数量下限——超级仓室本身就是那些仓位的替代。判定与登记都在 {@link PeStructureWaiver}，本开关是它
     * 唯一的总闸。</p>
     *
     * <p><b>关</b>：完全回到原版结构检查。所有调用点都会在 {@link PeStructureWaiver#pe$waived} 里先看到 false，于是
     * 与"这座结构上没装超级仓室"走同一条路径——不是"少判一次"，而是一次都不判。它的用途是把本功能<b>彻底</b>摘出去，
     * 让原版行为成为对照：一台结构莫名成形、或莫名拒绝成形时，先关它再复现一次，就能确定问题在不在本功能上。</p>
     *
     * <p>为什么默认开：这是本功能的正常形态，装了超级仓室的玩家预期就是"它顶替了那些仓室"。关掉是排查手段，
     * 不是产品状态，所以默认值与 {@link #diagForensic} 那种"默认关、开着烧日志输出"的诊断开关正好相反。</p>
     */
    private static boolean structureWaiver = true;
    /**
     * <b>仅调试</b>：强制消声仓（角色 7，{@link HatchRole#MUFFLER}）的输入回收掷骰命中。
     *
     * <p>默认 {@code false}（= 按 1% / 2.5% / 5% 正常掷）。打开后每一次"本批有物品消耗"的结算都算命中，用来验证<b>返还额</b>：
     * 1% 概率的机制在手工测试里没法凑出可观察的样本，而"到底返还了多少枚"正是 v4-b 唯一需要人眼确认的数字
     * （PLAN §0.0 HOLD 1 的"风险"最后一句要求一条可复现的对照）。它<b>不改</b>概率表本身——表在
     * {@link PeMufflerRefund} 里，这个开关改的是调用方传进去的那一次点数。</p>
     *
     * <p>不要在没有确认返还额的时候把它留在 {@code true} 上：那等于把消声仓变成一台持续产出（虽然极小）的机器。</p>
     */
    private static boolean mufflerForceTrigger = false;

    private GTHatchConfig() {}

    public static void load(File configDir) {
        if (loaded) return;
        loaded = true;
        Configuration cfg = null;
        try {
            cfg = new Configuration(new File(configDir, "ProjectE/gt_hatch.cfg"));
            cfg.load();
            enabled = cfg.getBoolean(
                "enabled",
                CATEGORY,
                true,
                "Master switch for every ProjectE GregTech hatch. Off: the hatches are registered but no multiblock"
                    + " treats them as a hatch, so they can be placed and configured without affecting any machine.");
            debug = cfg.getBoolean(
                "debug",
                CATEGORY,
                false,
                "Log every hatch role decision to the ProjectE log. Noisy; leave off unless diagnosing.");
            patternDebug = cfg.getBoolean(
                "patternDebug",
                CATEGORY,
                false,
                "Log the pattern input bus's link to its multiblock: pushPattern (with the reason a push was refused),"
                    + " inventories() slot count, getItemInputs() length and first stack, justUpdated() and how often"
                    + " GregTech asks. Off (default): one boolean read per call, no formatting, no allocation.");
            outputDebug = cfg.getBoolean(
                "outputDebug",
                CATEGORY,
                false,
                "Log the ME item output path: one line per distinct answer of attach (registered/active role masks,"
                    + " whether the block is in the machine's output bus list, whether the node is on a grid), storePartial"
                    + " (simulate, stack, roleEnabled, active, cache depth, result), flushCache (entries, active, inserted,"
                    + " kept) and the AE2 proxy (ready, node, active). Each distinct answer prints 3 times, then every"
                    + " 200th time. Off (default): one boolean read per call, nothing else.");
            // The three item-output cache keys. Read with 0 as the lower bound on purpose: a flush budget of 0 is
            // "unlimited" here, and a negative number is then reported as 0 by the reader rather than turning into a
            // budget of -1 that compares as always reached and stops every pass before it starts.
            outputCacheTypes = cfg.getInt(
                "outputCacheTypes",
                CATEGORY,
                DEFAULT_OUTPUT_CACHE_TYPES,
                NO_CAP,
                Integer.MAX_VALUE,
                "How many distinct item types the ME item output cache may hold at once. 0 = no cap. It counts types,"
                    + " never stacks or amounts: every stack of one type merges into that type's entry, and one entry"
                    + " may carry more than a long (the excess is kept exactly and drained over several flushes)."
                    + " Reaching the cap makes the cache flush first and refuse only if the network still takes nothing,"
                    + " i.e. the cap protects against an unplugged network, not against a big batch. Default "
                    + DEFAULT_OUTPUT_CACHE_TYPES + ".");
            outputCacheFlushTypes = cfg.getInt(
                "outputCacheFlushTypes",
                CATEGORY,
                DEFAULT_OUTPUT_FLUSH_TYPES,
                NO_CAP,
                Integer.MAX_VALUE,
                "AE2 insert attempts one flush call may make (one per item type, plus one more per whole long a type"
                    + " still holds above its entry). 0 = no budget. The flush resumes where the previous one stopped, so"
                    + " a cache with more types than this drains over several calls instead of only ever draining its"
                    + " first N. One flush runs every 20 ticks, so the default " + DEFAULT_OUTPUT_FLUSH_TYPES + " is "
                    + (DEFAULT_OUTPUT_FLUSH_TYPES / 20.0) + " attempts per tick.");
            outputCacheFlushMillis = cfg.getInt(
                "outputCacheFlushMillis",
                CATEGORY,
                DEFAULT_OUTPUT_FLUSH_MILLIS,
                NO_CAP,
                Integer.MAX_VALUE,
                "Milliseconds one flush call may spend; 0 = no budget. Whichever budget is reached first stops the pass."
                    + " The default " + DEFAULT_OUTPUT_FLUSH_MILLIS + " ms per 20 ticks is about "
                    + (DEFAULT_OUTPUT_FLUSH_MILLIS / 20.0) + " ms per tick, i.e. well under one percent of a 50 ms tick.");
            // Role 54's stabiliser whitelist. Empty by default and empty when blank: with no name listed, only Thaumcraft's own
            // IInfusionStabiliser blocks, the vanilla head and anything carrying the peInfusionStabilizer ore dictionary entry
            // count as stabilisers. Read as text and parsed by hand because it is a list, and because the parser
            // (PeInfusionMatrixCore#pe$parseNames) is the same one the port asks - one definition, not two.
            try {
                infusionStabilisers = PeInfusionMatrixCore.pe$parseNames(cfg.getString(
                    "infusionStabilisers",
                    CATEGORY,
                    DEFAULT_INFUSION_STABILISERS,
                    "Role 54 (infusion matrix): item registry names that count as an infusion stabiliser, comma"
                        + " separated, e.g. \"Thaumcraft:blockJar,Thaumcraft:blockStoneDevice\". Names are matched"
                        + " case-insensitively, with or without the mod id, against the held item and against the block"
                        + " it places, and each item loaded is worth one tenth of stability. Empty by default: only"
                        + " Thaumcraft's own IInfusionStabiliser blocks, the vanilla head and anything carrying the"
                        + " peInfusionStabilizer ore dictionary entry count then."));
            } catch (Throwable t) {
                PEDiagnostics.note("GTHatchConfig.infusionStabilisers", t);
            }
            // Read before every value that can throw on the way out: the diagnostic channel needs this answer even when the
            // rest of the file turns out to be unreadable (see the finally block).
            diagnostics = cfg.getBoolean(
                "diagnostics",
                CATEGORY,
                false,
                "Print the [PEDiag] startup lines (every reached/exception mark) on stderr. On by default: one start is"
                    + " enough to answer what they were added for. Off: nothing is printed and each mark costs one"
                    + " boolean read.");
            ncSticky = cfg.getBoolean(
                "ncSticky",
                CATEGORY,
                true,
                "Keep a not-consumed (catalyst) input in the slots of its own pattern for as long as that pattern"
                    + " stays in the bus, instead of giving it back one second after the batch behind it went quiet."
                    + " This is what stops a machine from borrowing and returning the same catalyst on every push;"
                    + " the copy is still given back as soon as its pattern is removed or replaced. Off: the old"
                    + " one-second recall, i.e. the timing the GregTech and SNL crafting inputs always had.");
            ncIdleTicks = cfg.getInt(
                "ncIdleTicks",
                CATEGORY,
                400,
                20,
                72000,
                "Quiet ticks after which a sticky lease is given back anyway (400 = 20 s), so a machine that stopped"
                    + " working does not keep catalysts it will not use. Ignored while ncSticky is off, which uses one"
                    + " second.");
            ncAvailabilityTicks = cfg.getInt(
                "ncAvailabilityTicks",
                CATEGORY,
                100,
                0,
                7200,
                "Ticks one successful extraction is trusted (100 = 5 s): a repeated placement of the same item skips"
                    + " the simulate round trip and only runs the real extraction. 0 turns the shortcut off.");
            bigParallel = cfg.getBoolean(
                "bigParallel",
                CATEGORY,
                false,
                "Let a host machine ask for far more parallels than its own getTrueParallel() reports, when this mod's"
                    + " block in that machine carries the infinite_parallel role. The number asked for is only an upper"
                    + " bound: GregTech's own settlement still decides what the EU per tick, the inputs actually present,"
                    + " void protection, batch mode and the one-tick overclock allow. Off (default): the injected call"
                    + " site hands back GregTech's own helper, so every machine in the game behaves exactly as before.");
            structureWaiver = cfg.getBoolean(
                "structureWaiver",
                CATEGORY,
                structureWaiver,
                "Let a structure's super hatch waive its host's mandatory hatch-count requirement: a host carrying one"
                    + " no longer has to meet the HatchElement minimums it declares, the super hatch standing in for"
                    + " them. On (default) is the intended shape of the feature. Off hands the machine back to the stock"
                    + " structure check untouched - the switch to flip when a structure forms, or refuses to form, and"
                    + " you need the vanilla behaviour as a control.");
            diagForensic = cfg.getBoolean(
                "diagForensic",
                CATEGORY,
                false,
                "Print the forensic lines - AE proxy state, the inventory walk, the structure attach line - that say what"
                    + " the game handed each block. They run once per tick per block: a ten minute session measured 629"
                    + " of the proxy line alone, against 18 lines of what the machines actually decided. Off by default;"
                    + " switch it on for one session when the question is about wiring rather than scheduling.");
            mufflerForceTrigger = cfg.getBoolean(
                "mufflerForceTrigger",
                CATEGORY,
                false,
                "DEBUG ONLY: force the role 7 (muffler) input-recycle roll to hit on every settlement that consumed"
                    + " items, so the refund amount can be checked by hand - the real chances are 1%/2.5%/5% per batch"
                    + " and cannot be observed reliably in a manual session. It does not change the chance table (that"
                    + " lives in PeMufflerRefund), only the one roll handed to the settlement. Leave it off: with it on,"
                    + " the muffler becomes a (tiny but steady) producer.");
            divergencePatternLanes = cfg.getBoolean(
                "divergencePatternLanes",
                CATEGORY,
                true,
                "Let a role 24 (celestial) machine fed by patterns run its cross-parallel lanes off the pattern slots,"
                    + " one lane per pattern. The pattern input and the stocking input cannot both feed one machine, so"
                    + " a machine carrying the pattern role has no stocking window to re-open per lane and would"
                    + " otherwise stop at one recipe. Off: the pre-existing behaviour, where only a stocking window"
                    + " can drive lanes.");
            bigParallelTargetDuration = pe$readBigParallelTargetDuration(cfg);
            industrialTransmutation = cfg.getBoolean(
                "industrialTransmutation",
                CATEGORY,
                true,
                "Turn the industrial transmutation table on: with a transmutation table sitting on top of this hatch, the"
                    + " block drops every role it has and serves as that table's pattern host and ME bridge - an AE2"
                    + " crafting CPU pushing a pattern into it gets the pattern's products injected into the network on the"
                    + " spot. On by default. Off: the table does not branch, no port is built, no pattern is broadcast and"
                    + " NEI does not register the page, i.e. the feature does not exist. ANDed with 'enabled'.");
            oilFieldGuard = cfg.getBoolean(
                "oilFieldGuard",
                CATEGORY,
                true,
                "Turn the underground-oil guard on (role 63): a hatch of this line standing next to - or inside - an oil field"
                    + " keeps the GregTech underground oil of its area from depleting, grows that oil by a percentage of the"
                    + " current value every 30 seconds (capped at 1x / 3x / 10x the fluid's configured maximum by tier), and on the"
                    + " pan-galactic tier connects the 5x5 veins around its own vein (25 x 8x8 = 1600 chunks) so one oil drill"
                    + " pumps all of them, rotating between the fluid kinds it finds (one kind per operation, because a"
                    + " GT output hatch holds one fluid). It pays one dark"
                    + " matter, one red matter or a Klein Star Omega per period. On by default. Off: the row does nothing at"
                    + " all - no claim is filed, no fuel is spent, no drill is widened - and the fields behave like stock"
                    + " GregTech. ANDed with 'enabled'.");
            probabilityCollapse = cfg.getBoolean(
                "probabilityCollapse",
                CATEGORY,
                false,
                "Turn every chanced item output of a host machine into its exact expectation: the parallel count is"
                    + " rounded down to the smallest multiple that makes all of the recipe's item outputs integers, and"
                    + " the batch then produces exactly stackSize x chance/10000 x parallels - no roll, and no drift"
                    + " across batches. Off (default): GregTech's own random chances, unchanged. Ignored while"
                    + " bigParallel is off. Cannot apply to a machine with void protection on, or to a recipe-locked"
                    + " machine whose settled count is not a multiple; both fall back to GregTech's own chances and say"
                    + " so in the log.");
            if (probabilityCollapse) {
                // One line per start, never per check: the arithmetic is a pure function, so a broken solver is a
                // start-up fact, not a per-tick one.
                final String collapseFailure = PeChanceCollapseMath.selfCheck();
                if (collapseFailure != null) PEDiagnostics.mark(collapseFailure);
            }
            stockingItemCap = pe$readStockingCap(
                cfg,
                "stockingItemCap",
                DEFAULT_STOCKING_ITEM_CAP,
                "Most of one declared item the stocking input port exposes to a recipe check, per slot, in items."
                    + " Range " + MIN_STOCKING_CAP + ".." + MAX_STOCKING_CAP + ". The ceiling is not a choice: an ItemStack's"
                    + " stackSize is an int, so one slot can never expose more than " + MAX_STOCKING_CAP + "; set the key to"
                    + " " + MAX_STOCKING_CAP + " for \"no artificial cap\", i.e. whatever the network actually holds"
                    + " (truncated at that same int width). More exposed input means GregTech's own EU-limited parallelism"
                    + " decides what really runs.");
            stockingFluidCap = pe$readStockingCap(
                cfg,
                "stockingFluidCap",
                DEFAULT_STOCKING_FLUID_CAP,
                "The fluid counterpart of stockingItemCap, in mB (1000 mB = 1 bucket). Range " + MIN_STOCKING_CAP + ".."
                    + MAX_STOCKING_CAP + "; a FluidStack's amount is an int as well, so " + MAX_STOCKING_CAP + " mB"
                    + " (about 2.1 million buckets) is both the highest possible value and the way to say \"no artificial"
                    + " cap\". The GT parallelism note of stockingItemCap applies here too.");
            stockingCapMultiplier = pe$readStockingMultiplier(cfg);
            stockingRefreshTicks = pe$readStockingInt(
                cfg,
                "stockingRefreshTicks",
                DEFAULT_STOCKING_REFRESH,
                MIN_STOCKING_REFRESH,
                MAX_STOCKING_REFRESH,
                "Ticks between two automatic declaration passes of the stocking input port: how fast an empty marker"
                    + " slot of the active group is filled with a type the network holds. Range " + MIN_STOCKING_REFRESH
                    + ".." + MAX_STOCKING_REFRESH + "; one block may override it on its own page.");
            stockingMinPerSlot = pe$readStockingInt(
                cfg,
                "stockingMinPerSlot",
                DEFAULT_STOCKING_MIN_PER_SLOT,
                MIN_STOCKING_MIN_PER_SLOT,
                MAX_STOCKING_MIN_PER_SLOT,
                "Least of a declared type the stocking input port exposes per slot: a declaration the network holds less"
                    + " of than this is not offered to the recipe check at all (items are counted in items, fluids in"
                    + " mB). Range " + MIN_STOCKING_MIN_PER_SLOT + ".." + MAX_STOCKING_MIN_PER_SLOT
                    + "; 0 (the default) exposes whatever is there. One block may override it on its own page.");
            secondSelfSameTableMembers = pe$readStockingInt(
                cfg,
                "secondSelfSameTableMembers",
                DEFAULT_SECOND_SELF_TABLE_MEMBERS,
                MIN_SECOND_SELF_TABLE_MEMBERS,
                MAX_SECOND_SELF_TABLE_MEMBERS,
                "How many different recipes of ONE table role 29 may merge into a single progress (range "
                    + MIN_SECOND_SELF_TABLE_MEMBERS + ".." + MAX_SECOND_SELF_TABLE_MEMBERS + "). 1 (and anything below)"
                    + " switches the same-table top-up off: every table then contributes the one recipe it always did."
                    + " 4 (the default) is what makes material that one table smelts in two different ways - magnesium"
                    + " and beryllium dust in one furnace table - run as one batch. The top-up only ever takes a"
                    + " recipe the input view can still pay for after the members already collected, so a higher value"
                    + " cannot make one batch consume more than the machine holds.");
            idCeiling = pe$readIdCeiling(cfg);
            // TEMP-DIAG (W3a bisect): three behaviour-only switches, so one crash hypothesis can be tested per run without
            // a recompile. Each defaults to false, i.e. the shipped behaviour is unchanged. They are still consulted (role
            // 5/7 creation and the IActionHost view in MTEHatchProjectEBase, the muffler collect in PeGtHatchRoleMixin),
            // so they stay rather than being commented out.
            diagSkipWave3Ports = cfg.getBoolean(
                "diagSkipWave3Ports",
                CATEGORY,
                false,
                "TEMP-DIAG: never create or register the wave 3 ports (role 5 ME fluid output, role 7 muffler).");
            diagOmitActionHost = cfg.getBoolean(
                "diagOmitActionHost",
                CATEGORY,
                false,
                "TEMP-DIAG: the port's tile view does not declare appeng IActionHost (the pre-wave-3 shape).");
            diagSkipMufflerCollect = cfg.getBoolean(
                "diagSkipMufflerCollect",
                CATEGORY,
                false,
                "TEMP-DIAG: addMufflerToMachineList is left to GregTech, the ProjectE muffler is never collected.");
            // The one place that decides whether this mod prints its diagnostics: any switch asking for detail opens the
            // [PE...] gate in PELogger, and with all of them off every diagnostic line is dropped before it is rendered.
            PELogger.setDiagnostics(debug || outputDebug || patternDebug || diagForensic || diagnostics);
            // Pushed, not read on demand: the cap lives on the cache as a field because two readers outside
            // MTEHatchProjectEBase name that field (PeGtHatchRoleMixin's void-protection answer and PEGTHatchClient's
            // cache line), and the MTE has no tick of its own on the client to refresh a getter from.
            MTEHatchProjectEBase.pe$applyCacheTypeLimit(outputCacheTypes);
        } catch (RuntimeException e) {
            PELogger.logWarn("Could not read ProjectE/gt_hatch.cfg, using defaults: " + e);
        } finally {
            // Whatever happened above, PEDiagnostics has to learn which side of its switch it is on: until this call it
            // holds every line it produced, so a file that could not be read would swallow the whole diagnostic channel
            // instead of falling back to the defaults this method just fell back to.
            PEDiagnostics.setEnabled(diagnostics);
            // Saved even when nothing reports a change: on a first start nothing has changed yet, and a file that is never
            // written is a key nobody can find - let alone the one that has to be flipped back to 32765 for the test.
            if (cfg != null) cfg.save();
        }
    }

    /**
     * Reads {@code idCeiling}, clamps it into {@link #MIN_ID_CEILING}..{@link #MAX_ID_CEILING} and reports that once.
     *
     * <p>The raw text is read first on purpose: {@code Configuration#getInt} clamps silently, and a value that was quietly
     * repaired is exactly what sends the next reader hunting a bug in the allocator instead of in the file they edited.
     * The clamped value is written back, so the file and the log agree on what was used.</p>
     */
    private static int pe$readIdCeiling(Configuration cfg) {
        final Property prop = cfg.get(CATEGORY, "idCeiling", Integer.toString(DEFAULT_ID_CEILING));
        // Written into the file on the next save, right above the key: whoever has to run the causal test should not need
        // this class to find out which numbers are legal and which one reproduces the crash.
        prop.comment = "Top of the meta tile entity id band the ProjectE super hatches allocate from, downwards; "
            + MIN_ID_CEILING + ".." + MAX_ID_CEILING + ", where " + MAX_ID_CEILING + " is MAXIMUM_METATILE_IDS - 1."
            + " The old build started at the top and crashed on every start, so the default " + DEFAULT_ID_CEILING
            + " leaves the top 65 indices free. " + MAX_ID_CEILING + " is the last legal index but collided with other"
            + " mods in testing; " + DEFAULT_ID_CEILING + " leaves a " + (MAX_ID_CEILING - DEFAULT_ID_CEILING)
            + "-slot margin. Set it to " + MAX_ID_CEILING + " to reproduce the old id range without recompiling, or back"
            + " to the default to undo it. ids reserved by gregtech.api.enums.MetaTileEntityIDs are skipped"
            + " (e.g. 32763..32765 are NeutronAcceleratorUIV/UMV and Hatch_Air_Intake_Atmospheric), so a ceiling on top"
            + " of them costs candidates, never correctness.";
        final int raw;
        try {
            raw = prop.getInt();
        } catch (RuntimeException e) {
            PELogger.logWarn(
                "gt_hatch.cfg: idCeiling=\"" + prop.getString() + "\" is not a whole number, using "
                    + DEFAULT_ID_CEILING);
            prop.set(Integer.toString(DEFAULT_ID_CEILING));
            return DEFAULT_ID_CEILING;
        }
        final int clamped = raw < MIN_ID_CEILING ? MIN_ID_CEILING : (raw > MAX_ID_CEILING ? MAX_ID_CEILING : raw);
        if (clamped != raw) {
            PELogger.logWarn(
                "gt_hatch.cfg: idCeiling=" + raw + " is outside " + MIN_ID_CEILING + ".." + MAX_ID_CEILING
                    + " and was clamped to " + clamped);
            prop.set(Integer.toString(clamped));
        }
        return clamped;
    }

    /**
     * Reads one stocking cap, clamps it into {@link #MIN_STOCKING_CAP}..{@link #MAX_STOCKING_CAP} and reports that once.
     *
     * <p>Same reasoning as {@link #pe$readIdCeiling}: the raw text is read first, because a value the file reader repaired
     * silently sends its author hunting a bug somewhere else. The clamp compares against the bounds directly and multiplies
     * nothing, so a cap of {@code Integer.MAX_VALUE} cannot wrap negative on its way through.</p>
     */
    private static int pe$readStockingCap(Configuration cfg, String name, int defaultValue, String comment) {
        final Property prop = cfg.get(CATEGORY, name, Integer.toString(defaultValue));
        prop.comment = comment;
        final int raw;
        try {
            raw = prop.getInt();
        } catch (RuntimeException e) {
            PELogger.logWarn(
                "gt_hatch.cfg: " + name + "=\"" + prop.getString() + "\" is not a whole number, using " + defaultValue);
            prop.set(Integer.toString(defaultValue));
            return defaultValue;
        }
        final int clamped = clampStockingCap(raw);
        if (clamped != raw) {
            PELogger.logWarn(
                "gt_hatch.cfg: " + name + "=" + raw + " is outside " + MIN_STOCKING_CAP + ".." + MAX_STOCKING_CAP
                    + " and was clamped to " + clamped);
            prop.set(Integer.toString(clamped));
        }
        return clamped;
    }

    /**
     * Clamps a stocking cap - or one block's override of it - into {@link #MIN_STOCKING_CAP}..{@link #MAX_STOCKING_CAP}:
     * the one definition the config reader, {@code MTEHatchStockingInputPort}'s two setters and its NBT read all share.
     */
    /**
     * Reads {@code bigParallelTargetDuration} and refuses to leave it outside its range.
     *
     * <p>The default is {@value #DEFAULT_BIG_PARALLEL_TARGET_DURATION} ticks, which is one second: a batch that would
     * otherwise finish inside a single tick is the shape that makes a huge parallel count invisible to the player and
     * impossible to interrupt. {@code 0} turns the floor off, for a server that wants pure throughput. The read is
     * clamped here rather than at the use site so a hand-edited file can never put a negative duration in front of
     * GregTech.</p>
     */
    private static int pe$readBigParallelTargetDuration(Configuration cfg) {
        final Property prop = cfg.get(
            CATEGORY,
            "bigParallelTargetDuration",
            Integer.toString(DEFAULT_BIG_PARALLEL_TARGET_DURATION),
            "Shortest duration a big parallel batch may run, in ticks (0 = no floor, i.e. pure throughput). Raising this"
                + " floor makes the affected recipes consume MORE EU in total: the power per tick is unchanged and the"
                + " batch simply runs longer. Range "
                + MIN_BIG_PARALLEL_TARGET_DURATION
                + ".."
                + MAX_BIG_PARALLEL_TARGET_DURATION
                + ". Applied after the maintenance hatch's own duration multiplier, as a max() over its result.");
        final int value;
        try {
            value = prop.getInt(DEFAULT_BIG_PARALLEL_TARGET_DURATION);
        } catch (Throwable t) {
            PEDiagnostics.note("GTHatchConfig.bigParallelTargetDuration", t);
            return DEFAULT_BIG_PARALLEL_TARGET_DURATION;
        }
        if (value < MIN_BIG_PARALLEL_TARGET_DURATION) {
            prop.set(MIN_BIG_PARALLEL_TARGET_DURATION);
            return MIN_BIG_PARALLEL_TARGET_DURATION;
        }
        if (value > MAX_BIG_PARALLEL_TARGET_DURATION) {
            prop.set(MAX_BIG_PARALLEL_TARGET_DURATION);
            return MAX_BIG_PARALLEL_TARGET_DURATION;
        }
        return value;
    }

    public static int clampStockingCap(int aCap) {
        return aCap < MIN_STOCKING_CAP ? MIN_STOCKING_CAP : (aCap > MAX_STOCKING_CAP ? MAX_STOCKING_CAP : aCap);
    }

    /**
     * Clamps the "x int32" multiplier into {@link #MIN_STOCKING_MULTIPLIER}..{@link #MAX_STOCKING_MULTIPLIER}.
     *
     * <p>The same one definition as {@link #clampStockingCap}: the config reader, the port's setter (which the stocking page
     * writes through) and its NBT read all call this, so a value typed into the page and a value edited into the file end up
     * bounded by the same two numbers.</p>
     */
    public static long clampStockingMultiplier(long aMultiplier) {
        if (aMultiplier < MIN_STOCKING_MULTIPLIER) return MIN_STOCKING_MULTIPLIER;
        return aMultiplier > MAX_STOCKING_MULTIPLIER ? MAX_STOCKING_MULTIPLIER : aMultiplier;
    }

    /**
     * The cap of one slot in <b>amounts</b>: {@code base cap * multiplier}, clamped into
     * {@code 1..Long.MAX_VALUE}.
     *
     * <p>This is the number the exposure pass compares the network's availability against, and it is a {@code long} precisely
     * so the multiplier can reach {@code 9.2e18}. It is <b>not</b> the number one recipe check sees: an
     * {@code ItemStack.stackSize} is an {@code int}, so a single exposure hands out at most {@code 2147483647} of it and the
     * budget is spent by the checks that follow (see {@code MTEHatchStockingInputPort#pe$exposeItems}). The product cannot
     * overflow a {@code long}: {@code 4294967296 * 2147483647 = 9223372034707292160 < Long.MAX_VALUE}.</p>
     */
    public static long stockingCapAmount(int baseCap, long multiplier) {
        final long base = clampStockingCap(baseCap);
        final long factor = clampStockingMultiplier(multiplier);
        final long product = base * factor;
        return product < 1L ? 1L : product;
    }

    /** Clamps ticks between two declaration passes into {@link #MIN_STOCKING_REFRESH}..{@link #MAX_STOCKING_REFRESH}. */
    public static int clampStockingRefresh(int aTicks) {
        if (aTicks < MIN_STOCKING_REFRESH) return MIN_STOCKING_REFRESH;
        return aTicks > MAX_STOCKING_REFRESH ? MAX_STOCKING_REFRESH : aTicks;
    }

    /** Clamps the per-slot minimum into {@link #MIN_STOCKING_MIN_PER_SLOT}..{@link #MAX_STOCKING_MIN_PER_SLOT}. */
    public static int clampStockingMin(int aAmount) {
        if (aAmount < MIN_STOCKING_MIN_PER_SLOT) return MIN_STOCKING_MIN_PER_SLOT;
        return aAmount > MAX_STOCKING_MIN_PER_SLOT ? MAX_STOCKING_MIN_PER_SLOT : aAmount;
    }

    /**
     * Reads {@code stockingCapMultiplier}. Read as <b>text</b> and parsed by hand, because the value range is a
     * {@code long} one and {@code Configuration#getInt} would clamp {@code 4294967296} down to {@code Integer.MAX_VALUE}
     * without a word - the same trap {@link #pe$readIdCeiling} avoids by reading the property's own string.
     */
    private static long pe$readStockingMultiplier(Configuration cfg) {
        final Property prop = cfg.get(CATEGORY, "stockingCapMultiplier", Long.toString(DEFAULT_STOCKING_MULTIPLIER));
        prop.comment = "The stocking input port's cap as a multiple of int32: one slot may be supplied with"
            + " multiplier * base cap (" + MIN_STOCKING_MULTIPLIER + ".." + MAX_STOCKING_MULTIPLIER + "), so 1 means"
            + " 2,147,483,647 and 3 means about 6.4e9. Range " + MIN_STOCKING_MULTIPLIER + ".." + MAX_STOCKING_MULTIPLIER
            + "; " + MAX_STOCKING_MULTIPLIER + " reaches about 9.2e18, the largest cap a long can hold. A single recipe check"
            + " still sees at most 2,147,483,647 per slot, because an ItemStack's stackSize is an int - the rest of the"
            + " budget is spent by the checks that follow. One block may override it on its own stocking page.";
        final String raw = prop.getString();
        final long parsed;
        try {
            parsed = Long.parseLong(raw == null ? "" : raw.trim());
        } catch (RuntimeException e) {
            PELogger.logWarn(
                "gt_hatch.cfg: stockingCapMultiplier=\"" + raw + "\" is not a whole number, using "
                    + DEFAULT_STOCKING_MULTIPLIER);
            prop.set(Long.toString(DEFAULT_STOCKING_MULTIPLIER));
            return DEFAULT_STOCKING_MULTIPLIER;
        }
        final long clamped = clampStockingMultiplier(parsed);
        if (clamped != parsed) {
            PELogger.logWarn(
                "gt_hatch.cfg: stockingCapMultiplier=" + parsed + " is outside " + MIN_STOCKING_MULTIPLIER + ".."
                    + MAX_STOCKING_MULTIPLIER + " and was clamped to " + clamped);
            prop.set(Long.toString(clamped));
        }
        return clamped;
    }

    /** Reads one bounded {@code int} key of this file, reporting a clamped or unreadable value once (see the cap reader). */
    private static int pe$readStockingInt(Configuration cfg, String name, int defaultValue, int min, int max,
        String comment) {
        final Property prop = cfg.get(CATEGORY, name, Integer.toString(defaultValue));
        prop.comment = comment;
        final int raw;
        try {
            raw = prop.getInt();
        } catch (RuntimeException e) {
            PELogger.logWarn(
                "gt_hatch.cfg: " + name + "=\"" + prop.getString() + "\" is not a whole number, using " + defaultValue);
            prop.set(Integer.toString(defaultValue));
            return defaultValue;
        }
        final int clamped = raw < min ? min : (raw > max ? max : raw);
        if (clamped != raw) {
            PELogger.logWarn("gt_hatch.cfg: " + name + "=" + raw + " is outside " + min + ".." + max + " and was clamped to "
                + clamped);
            prop.set(Integer.toString(clamped));
        }
        return clamped;
    }

    /** Role 54's stabiliser whitelist; never {@code null}, and empty when the key lists nothing. */
    public static java.util.Set<String> pe$infusionStabilisers() {
        return infusionStabilisers;
    }

    public static boolean enabled() {
        return enabled;
    }

    /**
     * 工业转化桌的开关；见字段。与 {@link #enabled()} 是"与"关系：总开关关掉时本特性同样不存在，所以调用方
     * （{@code PeIndustrialTable#pe$enabled()}）两个都要问。
     */
    public static boolean industrialTransmutation() {
        return industrialTransmutation;
    }

    /**
     * Role 63's own switch; see the field. Callers AND it with {@link #enabled()} (through
     * {@code MTEHatchProjectEBase#pe$roleEnabled}) - off costs one {@code boolean} read per tick per block and nothing else.
     */
    public static boolean oilFieldGuard() {
        return oilFieldGuard;
    }

    public static boolean debug() {
        return debug;
    }

    /** The pattern input bus's own switch; see the field, and {@code MTEHatchPatternInputPort} for what it prints. */
    public static boolean patternDebug() {
        return patternDebug;
    }

    /**
     * The ME item output path's own switch; see the field, and {@code MTEHatchProjectEBase} for what it prints. Off (the
     * default) costs one {@code boolean} read per call and nothing else.
     */
    public static boolean outputDebug() {
        return outputDebug;
    }

    /**
     * AE2 insert attempts one flush call may make; {@link #NO_CAP} = no budget, in which case the flush walks the
     * whole cache. Read once per flush (once per 20 ticks), so no caching is needed here.
     */
    public static int outputCacheFlushTypes() {
        return outputCacheFlushTypes;
    }

    /** Milliseconds one flush call may spend; {@link #NO_CAP} = no budget. Read once per flush. */
    public static int outputCacheFlushMillis() {
        return outputCacheFlushMillis;
    }

    /** Sticky not-consumed leases; see the field, and {@code NcSlotLease.Host#pe$ncSticky}. */
    public static boolean ncSticky() {
        return ncSticky;
    }

    /** Quiet ticks before a sticky lease is given back anyway; see the field. */
    public static int ncIdleTicks() {
        return ncIdleTicks;
    }

    /** Ticks one successful extraction is trusted by the not-consumed lease's availability cache; see the field. */
    public static int ncAvailabilityTicks() {
        return ncAvailabilityTicks;
    }

    /** {@link PEDiagnostics}' switch; true (the default) until the config file says otherwise. */
    public static boolean diagnostics() {
        return diagnostics;
    }

    /** Top of the meta tile entity id band, clamped into {@link #MIN_ID_CEILING}..{@link #MAX_ID_CEILING}. */
    public static int idCeiling() {
        return idCeiling;
    }

    /**
     * Per-slot item exposure cap of the stocking input port, clamped into {@link #MIN_STOCKING_CAP}..{@link #MAX_STOCKING_CAP}.
     */
    public static int stockingItemCap() {
        return stockingItemCap;
    }

    /** The fluid counterpart of {@link #stockingItemCap()}, in mB; see the field for the unit and the int ceiling. */
    public static int stockingFluidCap() {
        return stockingFluidCap;
    }

    /** The "x int32" multiplier both caps are scaled by; see the field and {@link #stockingCapAmount}. */
    public static long stockingCapMultiplier() {
        return stockingCapMultiplier;
    }

    /** Ticks between two automatic declaration passes; one block may override it on its own page. */
    public static int stockingRefreshTicks() {
        return stockingRefreshTicks;
    }

    /** Least of a type one slot exposes, in that channel's own unit; {@code 0} is "no minimum". */
    public static int stockingMinPerSlot() {
        return stockingMinPerSlot;
    }

    /**
     * How many recipes of one table one merge may carry; {@link #MIN_SECOND_SELF_TABLE_MEMBERS} means "one, i.e. no
     * same-table merge". Clamped at load into {@code 1..8}; see the field.
     */
    public static int secondSelfSameTableMembers() {
        return secondSelfSameTableMembers;
    }

    /** TEMP-DIAG (W3a bisect): see the field; defaults to false and disappears with the switches. */
    public static boolean diagSkipWave3Ports() {
        return diagSkipWave3Ports;
    }

    /** TEMP-DIAG (W3a bisect): see the field; defaults to false and disappears with the switches. */
    public static boolean diagOmitActionHost() {
        return diagOmitActionHost;
    }

    /** TEMP-DIAG (W3a bisect): see the field; defaults to false and disappears with the switches. */
    /** Whether a host machine may be given a far larger parallel ceiling than its own {@code getTrueParallel()}. */
    /** See the field: role 24's lanes off the pattern slots, for a machine that is fed by patterns. */
    /** See the field: the forensic lines, off unless a session asks for them. */
    public static boolean diagForensic() {
        return diagForensic;
    }

    /** See the field: the super-hatch structure waiver, on unless a session turns it off. */
    public static boolean structureWaiver() {
        return structureWaiver;
    }

    public static boolean divergencePatternLanes() {
        return divergencePatternLanes;
    }

    public static boolean bigParallel() {
        return bigParallel;
    }

    /** The shortest duration a big parallel batch may run, in ticks; {@code 0} means no floor. */
    public static int bigParallelTargetDuration() {
        return bigParallelTargetDuration;
    }

    /** Whether chanced item outputs are collapsed to their exact expectation; only meaningful while {@link #bigParallel()}. */
    public static boolean probabilityCollapse() {
        return probabilityCollapse;
    }

    public static boolean diagSkipMufflerCollect() {
        return diagSkipMufflerCollect;
    }

    /**
     * <b>仅调试</b>：消声仓的回收掷骰是否强制命中（默认 {@code false} = 按 1%/2.5%/5% 正常掷）。
     * 用来验证返还额，见字段注释；不改概率表本身。
     */
    public static boolean mufflerForceTrigger() {
        return mufflerForceTrigger;
    }
}
