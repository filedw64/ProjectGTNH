package moze_intel.projecte.integration.gt;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import WayofTime.alchemicalWizardry.api.altarRecipeRegistry.AltarRecipe;
import WayofTime.alchemicalWizardry.api.altarRecipeRegistry.AltarRecipeRegistry;
import WayofTime.alchemicalWizardry.api.soulNetwork.SoulNetworkHandler;
import WayofTime.alchemicalWizardry.common.tileEntity.TEAltar;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>The only seam between this mod's super hatches and BloodMagic, and it uses public API only.</b> The block side -
 * {@code MTEHatchProjectEBase} and the three block classes - calls in here and never names a BloodMagic type. Every
 * public method therefore takes {@link Object}: the reference is either this block's MTE or a
 * {@code WayofTime.alchemicalwizardry.common.tileEntity.TEAltar}, and only this package makes that decision. No
 * BloodMagic type appears in a signature - only inside bodies - because this class is loaded by
 * {@code MTEHatchProjectEBase} whether or not BloodMagic is installed, and a missing class must not break the block.
 *
 * <p><b>There is no mixin any more, and there cannot be one.</b> BloodMagic is a plain mod, not a coremod, so its classes
 * do not exist yet when Mixin prepares its targets at the earliest launch phase; the launch log answered every attempt
 * with {@code Error loading class: WayofTime/alchemicalwizardry/common/tileEntity/TEAltar}. Everything below is
 * therefore public API - the {@code capacity} field, {@code getTier}, {@code getCurrentBlood}, the getters,
 * {@code SoulNetworkHandler}'s two essence calls - plus two reflective field reads ({@code fluid}, {@code fluidInput}) and
 * {@link PeAltarRuneBoost}, which reproduces the derived effect of runes by reflection instead of injecting into the class
 * that computes it.</p>
 *
 * <p><b>The three rows and what they do.</b> All three raise the altar's capacity to {@code Integer.MAX_VALUE}
 * ({@link #pe$lockCapacity}) - a ceiling, not a supply. <b>Only the celestial row also pins the owner's soul network</b>
 * ({@link #pe$lockSoulNetwork}); the dark and red matter rows are QoL only - they lift the IO ceiling, the capacity, the
 * rune grant and the start gate, but never feed the altar. The rows differ in the rune grant they ask for - N = 8 on
 * {@link HatchRole#BLOOD_TIDE_DARK_MATTER}, 16 on {@link HatchRole#ALTAR_OVERCLOCK_RED_MATTER}, 32 on
 * {@link HatchRole#AMONK_HEART_PAN_GALACTIC} - and in the input group they feed: 64 real slots for the red matter row, a
 * 256 pattern group for the celestial one.</p>
 *
 * <p><b>Neither row drives the altar any more; both emulate the craft.</b> The altar is used for exactly two things: its
 * {@code getTier()} is the recipe gate, and its main tank is the pool the craft is paid from
 * ({@code AltarRecipe#getLiquidRequired} per item - the same total {@code TEAltar.updateEntity} charges for a whole stack).
 * One core ({@link #pe$craftStack}) resolves the recipe, charges the tank and hands the result to the ME output; the two
 * rows differ only in where the input stack comes from: the 64 real slots, swept once per {@link #PE_SWEEP_PERIOD}, or an
 * AE2 crafting push ({@link #pe$craft}), which is event driven and never scans.</p>
 *
 * <p><b>Registry shape.</b> One lock, two {@link WeakHashMap}s keyed by the tile instances themselves (neither
 * {@code TileEntity} nor {@code IGregTechTileEntity} overrides {@code equals}/{@code hashCode}, so a weak map compares by
 * identity), a first-come arbitration per altar, and a {@link #REFRESH_TIMEOUT} lease: {@link #pe$refresh} renews it once
 * per ten ticks from the block, and an entry that stops being renewed (block broken, chunk unloaded) is dropped at the
 * next query - the same discipline {@code PeI2ReactorLink} records for the IC2 reactor trio. {@link #pe$forget} is the
 * explicit unbind of the off path.</p>
 *
 * <p><b>Nothing bound means vanilla.</b> Every lock and every write here answers "no" for an altar with no live binding
 * and returns before touching a field, so an altar standing under a block whose row is switched off runs BloodMagic's
 * own code untouched, at its own speed.</p>
 *
 * <p><b>Every method swallows into {@link PEDiagnostics}.</b> An altar tile that is absent, half loaded or of another
 * version must cost this block a status line and never a tick (see {@link PEDiagnostics} for why an escaping throwable
 * must not reach the host).</p>
 */
public final class PeBloodMagicLink {

    /** 模块未生效：三条祭坛行都没开，或方块不是祭坛那一档。 */
    public static final int MODE_NONE = 0;
    /** 血潮：IO 上限 + 三条祭坛行共用的那把锁（容量 / 液量 / 灵魂网络 int32）。 */
    public static final int MODE_DARK_TIDE = 1;
    /** 祭坛超频：与血潮同一把锁 + 每种符文 +64 + 64 格实体输入组。 */
    public static final int MODE_RED_OVERCLOCK = 2;
    /** 天心：与血潮同一把锁 + 每种符文 +127 + 256 格样板组。 */
    public static final int MODE_CELESTIAL_HEART = 3;

    /**
     * 一次 {@link #pe$refresh} 之后登记还能活多久，单位 tick。refresh 每 10 tick 一次，400 tick 是
     * {@code PeI2ReactorLink#REFRESH_TIMEOUT} 的同一个取值：方块被拆后 refresh 不再被调用，这是它唯一的清场路径。
     */
    private static final long REFRESH_TIMEOUT = 400L;
    /** {@link #pe$reasonFor} 对"任何层数都查不到配方"的回答；红物质总线据此判定"这不是祭坛原料"。 */
    static final String PE_NO_RECIPE = "blocked: no recipe";
    /**
     * 红物质那一档扫一遍 64 格输入组的周期，单位 tick。<b>这也是这一档唯一的节拍旋钮</b>：20 是一秒一遍，改成 100
     * 就是五秒一遍，与产品的口径（1 秒到 5 秒之间）一致，除此之外没有任何计数器参与。
     */
    private static final long PE_SWEEP_PERIOD = 20L;

    /** 血潮：按 8 个"每种符文"抬高祭坛的派生数值。 */
    private static final int PE_RUNE_BONUS_DARK = 8;
    /** 祭坛超频：16。 */
    private static final int PE_RUNE_BONUS_RED = 16;
    /** 天心：32。 */
    private static final int PE_RUNE_BONUS_CELESTIAL = 32;

    /** 两张表共用一把锁：客户端线程与服务端线程都会进来，跨两把锁的嵌套会产生锁序反转。 */
    private static final Object LOCK = new Object();
    /** 祭坛方块实体 -&gt; 登记。 */
    private static final Map<Object, Binding> BY_ALTAR = new WeakHashMap<Object, Binding>();
    /** 仓室底座方块实体 -&gt; 祭坛（弱引用；祭坛本身是上表的弱键）。 */
    private static final Map<Object, WeakReference<Object>> BY_HATCH = new WeakHashMap<Object, WeakReference<Object>>();
    /** 祭坛 -&gt; 上次尝试惰性认领的 {@code getTotalWorldTime}：同一个 tick 只允许扫一次下方方块。 */
    private static final Map<Object, Long> BY_ADOPT = new WeakHashMap<Object, Long>();
    /**
     * 每个仓室已经打过的一次性证据（位图）。诊断行只在某个状态第一次出现时打一条：仓室每 10 tick 进来一次，
     * 没有这张表就会把日志刷成一秒一条。弱键，方块被回收即随表消失。
     */
    private static final Map<Object, Integer> BY_EVIDENCE = new WeakHashMap<Object, Integer>();
    /** 证据位：六个面都没有祭坛——三条行里唯一保留的"每格一条"诊断。 */
    private static final int EV_NO_ALTAR = 1;

    private PeBloodMagicLink() {}

    // ------------------------------------------------------------------ 仓室侧契约

    /**
     * The block's half of the binding: handed its own mode and whether that mode is switched on, once per ten ticks by
     * {@code MTEHatchProjectEBase#onPostTick}. {@code on == false} means "this block drives no altar" and is the
     * idempotent unbind.
     *
     * <p><b>Geometry.</b> A super hatch drives the altar standing <em>directly above</em> it, which is the placement the
     * three block classes describe and the only one the altar's own tick pings
     * ({@code TEAltar.updateEntity} calls {@code Block.onNeighborBlockChange} on the block below every 20 ticks). The
     * other five faces are accepted as a fallback so a player who places the block beside an altar instead of under it
     * is not silently ignored; the binding itself is keyed by the altar tile, so either placement drives exactly one
     * altar.</p>
     *
     * <p><b>First come, first served.</b> {@link #BY_ALTAR} holds one binding per altar, so the first block that
     * refreshes owns it; a later block finds an owner that is not itself and gives up without writing either table. Two
     * blocks refreshing every ten ticks would otherwise alternate the mode between two semantics and make the capacity,
     * the rune bonus and the lock flap.</p>
     *
     * @param hatch any hatch MTE of this line ({@code MTEHatchProjectEBase})
     * @param mode the mode this block currently plays ({@link #MODE_DARK_TIDE} etc.)
     * @param on whether that module is switched on
     */
    public static void pe$refresh(Object hatch, int mode, boolean on) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return;
            if (!on || !pe$knownMode(mode)) {
                pe$unbind(hatchKey);
                return;
            }
            final IGregTechTileEntity base = (IGregTechTileEntity) hatchKey;
            final World world = base.getWorld();
            if (world == null) {
                pe$unbind(hatchKey);
                return;
            }
            final Object altar = pe$findAltar(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
            if (altar == null) {
                // 保留的一行：一块本该接管祭坛的仓室找不到祭坛时，这是唯一的诊断，而且每格只打一次。
                if (pe$firstEvidence(hatch, EV_NO_ALTAR)) {
                    if (GTHatchConfig.debug()) PELogger.logInfo("[PEBlood] refresh: no altar around hatch " + pe$pos(hatchKey) + " mode=" + mode);
                }
                pe$unbind(hatchKey);
                return;
            }
            // 换了祭坛：旧的那条必须摘掉，否则它会带着旧模式活到租约过期。
            final Object previous = pe$altarOfKey(hatchKey);
            if (previous != null && previous != altar) pe$unbind(hatchKey);
            final long now = world.getTotalWorldTime();
            final boolean fresh;
            final Binding binding;
            synchronized (LOCK) {
                final Binding before = BY_ALTAR.get(altar);
                binding = pe$record(altar, hatchKey, mode, now);
                // 先到先得：已被别的仓室占住（pe$record 返回 null）就放弃，不覆盖登记、不写 BY_HATCH。
                if (binding == null) {
                    // 句柄也必须一起扔掉：它可能还指着这座祭坛上一条（现在属于别人的）登记，那会让本块用错模式去铺锁。
                    final Fast stale = pe$fastOf(hatchKey);
                    if (stale != null) stale.clear();
                    return;
                }
                fresh = binding != before;
            }
            // 热路径句柄：这条登记就是本块每 tick 要用的那一条。方块自己持有它，pe$tickBound 从此不进表、也不拿那把全局锁。
            final Fast fast = pe$fastOf(hatchKey);
            if (fast != null) fast.set(altar, binding);
            // 每个绑定一条：这条登记建立之后祭坛被压住的数字（容量 / 主人灵魂网络），以及符文档位。
            if (fresh) {
                if (GTHatchConfig.debug()) PELogger.logInfo("[PEBlood] refresh: bound hatch=" + pe$pos(hatchKey) + " -> altar " + pe$pos(altar)
                        + " mode=" + mode + " locks: capacity=" + Integer.MAX_VALUE + " soul=" + Integer.MAX_VALUE
                        + " runes=" + pe$runeBonus(mode));
            }
            // 祭坛侧：本模组没有任何东西 tick 那座祭坛，绑定建立的这一次就把符文增益与两个锁推进一步。
            pe$tick(altar);
            // 光谱行开着时产物先落进这块的合并缓冲（见 PeBloodSpectralBoost）：这里把到期的窗口结清，十 tick 一次。
            PeBloodSpectralBoost.pe$clock(PeBloodSpectralBoost.pe$blockOf(hatchKey));
        } catch (Throwable t) {
            pe$forget(hatch);
            PEDiagnostics.note("pe.bloodaltar.refresh", t);
        }
    }

    /**
     * The altar's half, asked at the block's own rhythm: the rune grant, the two locks and the input-buffer lift.
     *
     * <p><b>Who calls it.</b> {@link #pe$refresh} does, at the end of its own pass - that is the block's tick, which a
     * super hatch runs every ten ticks ({@code MTEHatchProjectEBase#onPostTick}). The per-tick copy of the same keep-up
     * runs from {@link #pe$tickBound}. The craft itself is <b>not</b> here: the red matter row sweeps on
     * {@link #PE_SWEEP_PERIOD} and the celestial row is driven by AE2's {@code pushPattern} ({@link #pe$craft}), so a
     * pass of this method is keep-up only.</p>
     *
     * <p><b>Nothing of ours ticks an altar tile</b> and no injection is left to do it, so these two entries are the whole
     * altar side. The signature stays {@code public static void pe$tick(Object)} because the surface is frozen.</p>
     */
    public static void pe$tick(Object altarTile) {
        try {
            final Binding binding = pe$bindingOrAdopt(altarTile);
            if (binding == null) return;
            if (!(altarTile instanceof TEAltar)) return;
            final TEAltar altar = (TEAltar) altarTile;
            final World world = altar.getWorldObj();
            if (world == null || world.isRemote) return;
            pe$keepUp(altar, binding);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.tick", t);
        }
    }

    /**
     * 符文增益与两个锁，<b>每 tick</b> 都要重铺一次。
     *
     * <p><b>为什么不能降到更慢的节拍。</b>{@code TEAltar.checkAndSetAltar} 会把九个由符文派生的字段按祭坛<em>真实</em>
     * 建成的符文重算一遍，而它每次起工都会跑，玩家的祭坛 <em>每 100 tick</em> 也会自己起工一次。只要中间隔了哪怕一个
     * tick，祭坛就按没强化的数字干活 —— 实测表现就是「一有 IO 就退化」：转位增益掉回 20 LP/t、四个乘数掉回 100%。</p>
     *
     * <p><b>稳态只要一次字段读。</b>{@code capacity} 就是那个哨兵：它是 {@code checkAndSetAltar} 每次都会重算的字段，
     * 而 {@code pe$lockCapacity} 把它压在 {@code Integer.MAX_VALUE}，所以"容量还是我们写进去的那个值"等价于"祭坛没有
     * 重算过"，十一次反射读整段跳过。两个锁是"读 + 条件写"，本来就每 tick 跑；输入缓冲的搬运也只多两次反射读。</p>
     */
    private static void pe$keepUp(TEAltar altar, Binding binding) {
        if (altar.capacity != Integer.MAX_VALUE || binding.appliedMode != binding.mode) {
            PeAltarRuneBoost.pe$apply(altar, pe$runeBonus(binding.mode));
            binding.appliedMode = binding.mode;
        }
        // 容量先于液量：下面的搬运按 capacity 封顶。
        pe$applyLocks(altar, binding.mode);
        pe$liftInputBuffer(altar);
    }

    /** 祭坛主罐与输入缓冲这两个受保护字段，解析一次；拿不到就整条搬运路径停用。 */
    private static Field PE_FLUID;
    private static Field PE_FLUID_INPUT;
    private static boolean PE_FLUIDS_RESOLVED;

    private static synchronized boolean pe$resolveFluidFields() {
        if (PE_FLUIDS_RESOLVED) return PE_FLUID != null && PE_FLUID_INPUT != null;
        PE_FLUIDS_RESOLVED = true;
        try {
            final Field main = TEAltar.class.getDeclaredField("fluid");
            main.setAccessible(true);
            final Field input = TEAltar.class.getDeclaredField("fluidInput");
            input.setAccessible(true);
            PE_FLUID = main;
            PE_FLUID_INPUT = input;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.fluidFields", t);
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEBlood] altar fluid fields unreachable (" + t.getClass().getName()
                + "); the input buffer will only be pumped by the altar itself");
        }
        return PE_FLUID != null && PE_FLUID_INPUT != null;
    }

    /**
     * 把玩家自己灌进输入缓冲的生命源质搬进主罐 —— 也就是替掉祭坛内部那道泵。
     *
     * <p><b>为什么必须由我们搬。</b>{@code TEAltar.updateEntity} 里的泵每档只搬
     * {@code (int)(20 * dislocationMultiplier)}：一根 6400 mB/t 的管道会把 <em>输入缓冲</em>灌满，而主罐
     * （WAILA 显示的那个「生命本质」）照样不动，卡住的从来不是管道。搬的是玩家给的液体，本模块一点东西都不产生，
     * 所以这仍是 QoL，不是供料。</p>
     */
    private static void pe$liftInputBuffer(TEAltar altar) {
        if (!pe$resolveFluidFields()) return;
        try {
            final FluidStack main = (FluidStack) PE_FLUID.get(altar);
            final FluidStack input = (FluidStack) PE_FLUID_INPUT.get(altar);
            if (main == null || input == null || input.amount <= 0) return;
            // 只搬同一种流体：缓冲里若不是主罐那种（另一个模组的同名流体），留给祭坛自己的 fill 去拒绝。
            if (main.getFluidID() != input.getFluidID()) return;
            final long room = (long) altar.capacity - (long) main.amount;
            if (room <= 0L) return;
            final int move = (int) Math.min(Math.min(room, (long) input.amount), (long) Integer.MAX_VALUE);
            if (move <= 0) return;
            main.amount += move;
            input.amount -= move;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.liftBuffer", t);
        }
    }

    /**
     * 每 tick 的入口，由仓室的 {@code onPostTick} 每 tick 调用一次。
     *
     * <p><b>三个时钟，这里是"每 tick"那一个。</b>符文增益、两个锁与输入缓冲的搬运必须每 tick 重铺（见
     * {@link #pe$keepUp}）：{@code TEAltar.checkAndSetAltar} 在任何一 tick 都可能把它们重算掉，少铺一 tick 在游戏里
     * 就是看得见的退化。红物质那一档的扫描按 {@link #PE_SWEEP_PERIOD} 从世界时间取模触发；天界那一档根本不在这里，
     * 它只由 AE2 的 {@code pushPattern} 触发（见 {@link #pe$craft}）。</p>
     *
     * <p><b>为什么不进表。</b>句柄由方块自己持有（{@link Fast}），十 tick 的 {@link #pe$refresh} 负责写它、失效时
     * {@link #pe$unbind} 负责清它，所以稳态这里只有字段比较：没有哈希表，也没有 {@link #LOCK}。扫描从世界时间取模
     * 触发，所以一遍只可能落在确定的 tick 上，重载或区块重读既不会漂移也不会双触发。</p>
     */
    public static void pe$tickBound(Object hatch) {
        if (!(hatch instanceof MTEHatchProjectEBase)) return;
        final MTEHatchProjectEBase block = (MTEHatchProjectEBase) hatch;
        final Fast fast = block.pe$bloodFast();
        final Object altarTile = fast.altar;
        final Binding binding = fast.binding;
        if (altarTile == null || binding == null || !(altarTile instanceof TEAltar)) return;
        final TEAltar altar = (TEAltar) altarTile;
        final World world = altar.getWorldObj();
        if (world == null || world.isRemote || altar.isInvalid()) return;
        try {
            pe$keepUp(altar, binding);
            if (binding.mode == MODE_RED_OVERCLOCK && world.getTotalWorldTime() % PE_SWEEP_PERIOD == 0L) {
                pe$sweep(altar, binding, block);
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.tickBound", t);
        }
    }

    /**
     * Which {@code MODE_*} the given block is driving, asked by the altar side so a tile that finds no registration can
     * still answer the mode of the block next to it.
     */
    public static int pe$modeOf(Object hatch) {
        try {
            final Binding binding = pe$bindingOf(hatch);
            return binding == null ? MODE_NONE : binding.mode;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.mode", t);
            return MODE_NONE;
        }
    }

    /**
     * Whether the altar's IO ceiling is off for the module driving it. True for all three rows: the ceiling is part of
     * what "a module is bound" means, exactly like the three locks the predicates below answer.
     *
     * <p>Frozen surface. The ceiling it names is the one-bucket input buffer that {@code TEAltar.updateEntity} pumps into
     * the main tank; these rows feed items through the driver instead of fluid pipes, and {@link PeAltarRuneBoost} lifts
     * both {@code bufferCapacity} and the pump budget anyway.</p>
     */
    public static boolean pe$limitLifted(Object altarTile) {
        try {
            return pe$bindingOrAdopt(altarTile) != null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.limit", t);
            return false;
        }
    }

    /**
     * The status line the block mirrors to its client for the panel ({@code MTEHatchProjectEBase#NBT_BLOOD_STATUS}):
     * empty while nothing is linked, plain ASCII, no translation key - the panel prints it verbatim and no lang file is
     * touched. Costs one binding lookup plus, when bound, two field reads off the altar.
     */
    public static String pe$statusOf(Object hatch) {
        try {
            final Binding binding = pe$bindingOf(hatch);
            if (binding == null) return "";
            final StringBuilder line = new StringBuilder(pe$modeName(binding.mode)).append(" bound");
            final Object altar = pe$altarOfKey(pe$hatchKey(hatch));
            if (altar instanceof TEAltar) {
                final TEAltar tile = (TEAltar) altar;
                line.append(" lp=").append(tile.getCurrentBlood()).append('/').append(tile.getCapacity());
                // 灵魂网络锁对三条行都生效，这一栏也就一律输出（祭坛里没有宝珠时 pe$ownerEssence 答 -1）。
                line.append(" soul=").append(pe$ownerEssence(tile));
                line.append(" runes=").append(pe$runeBonus(binding.mode));
                // 驱动器本轮被挡下的原因（只有真的被挡下才有内容），面板原样打印，不走语言文件。
                if (binding.blocked != null) line.append(' ').append(binding.blocked);
            }
            return line.toString();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.status", t);
            return "";
        }
    }

    /** Drops every registration this block owns; the block calls it when it is destroyed or its module is switched off. */
    public static void pe$forget(Object hatch) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey != null) pe$unbind(hatchKey);
        } catch (Throwable ignored) {
            // 调用点已经在 catch 里，这里不能再抛。
        }
    }


    // ------------------------------------------------------------------ 祭坛结算：两档共用一份核

    /**
     * <b>The celestial row's whole craft: one AE2 pattern push, resolved and settled on the spot.</b>
     *
     * <p><b>Event driven, never scanned.</b> The ME crafting CPU calls {@code ICraftingMedium#pushPattern} when it hands
     * this medium a pattern, and that call <i>is</i> the only trigger of this method: no period, no cursor, no sweep. A
     * push that cannot be settled this instant answers {@code false}, which is AE2's own "put the items back and try
     * again" - {@code CraftingCPUCluster#executeCrafting} restores the crafting table into its inventory and drops the
     * task back into its task list - so nothing is queued for a later pass.</p>
     *
     * <p><b>What one push is worth.</b> One push is one craft of the whole stack the CPU handed over, so the LP cost is
     * {@code AltarRecipe#getLiquidRequired} times that stack size - exactly what {@code TEAltar#updateEntity} charges for
     * the same stack. The pushed items are consumed by the craft itself; when this answers {@code true} AE2 stops
     * tracking them, and the product has already left through the ME output.</p>
     *
     * @param details the pushed pattern, used to check that its declared output is what the recipe really yields
     * @return {@code true} only when the pushed stack was consumed <b>and</b> its product really left through the ME
     *         output; every refusal leaves the network's items untouched and leaves the reason in the status line
     */
    public static boolean pe$craft(MTEHatchProjectEBase hatch, ICraftingPatternDetails details, InventoryCrafting table) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return false;
            final Binding binding = pe$bindingOf(hatch);
            if (binding == null || binding.mode != MODE_CELESTIAL_HEART) return false;
            final Object altarTile = pe$altarOfKey(hatchKey);
            if (!(altarTile instanceof TEAltar)) return false;
            final TEAltar altar = (TEAltar) altarTile;
            final World world = altar.getWorldObj();
            if (world == null || world.isRemote || altar.isInvalid()) return false;
            final ItemStack pushed = pe$pushedStack(table);
            if (pushed == null) {
                binding.blocked = "blocked: pattern shape";
                return false;
            }
            binding.blocked = null;
            final ItemStack product = pe$craftStack(altar, hatch, pushed, binding, details);
            if (product == null) return false;
            final Pass pass = new Pass(1);
            pass.add(product);
            if (pe$deposit(hatch, pass)) return true;
            // 产物交出去之前已经问过 pe$canEmit，走到这里是硬错误：不认这一推，AE2 会把物品放回网络，代价只有这一份 LP。
            PEDiagnostics.note("pe.bloodaltar.craft", new IllegalStateException("an accepted push could not be stored"));
            return false;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.craft", t);
            return false;
        }
    }

    /** 一张样板表里唯一的那一格物品；一格都没有、或者超过一格（祭坛一次只吃一种输入），返回 {@code null}。 */
    private static ItemStack pe$pushedStack(InventoryCrafting table) {
        ItemStack only = null;
        final int size = table.getSizeInventory();
        for (int i = 0; i < size; i++) {
            final ItemStack stack = table.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0) continue;
            if (only != null) return null;
            only = stack;
        }
        return only;
    }

    /**
     * 红物质那一档的扫描：整个输入组走一遍，逐格原子结算。
     *
     * <p><b>整格一次。</b>一格的代价是 {@code liquidRequired * stackSize}；罐里不够就整格跳过、本遍继续 —— 一个贵槽
     * 不许挡住它后面的便宜槽，也绝不做"半个槽"的结算把剩下的留在原地。<b>一遍最多 {@code slotCount} 次</b>（64），
     * 这就是"每次 pass 的工作量"的界；一遍的最坏代价是 64 格 x 每格 64 件 x 单价。</p>
     *
     * <p><b>一遍只报一条理由。</b>{@link #pe$refuse} 只在 {@code blocked} 还是 {@code null} 时才写，所以第一格挡下它的
     * 理由就是本遍的理由，而不是 64 条。</p>
     */
    private static void pe$sweep(TEAltar altar, Binding binding, MTEHatchProjectEBase hatch) {
        final MTEHatchBloodInputPort port = hatch.pe$bloodInputPort();
        if (port == null || !port.functional()) return;
        final ItemStack[] inventory = port.mInventory;
        if (inventory == null) return;
        final int size = Math.min(inventory.length, port.pe$slotCount());
        binding.blocked = null;
        Pass pass = null;
        for (int i = 0; i < size; i++) {
            final ItemStack candidate = inventory[i];
            if (candidate == null || candidate.stackSize <= 0) continue;
            final ItemStack product = pe$craftStack(altar, hatch, candidate, binding, null);
            if (product == null) {
                // 本格不是祭坛原料（任何层数都没有配方）：原样送回 ME 输出并腾出格子，与碎星总线同一条规则。
                // 必须按"本格自己"的理由判定，不能读 binding.blocked —— pe$refuse 只在它为 null 时写，
                // 所以第二格之后读到的是第一格的理由。
                // 只有"完全没配方"才搬走；层数不够 / 血珠配方 / 不可驱动 都留在原地等条件变化，
                // 把一件真原料搬走会让玩家以为模块把料吃掉了。
                if (PE_NO_RECIPE.equals(pe$reasonFor(candidate, altar.getTier()))
                    && pe$passThrough(hatch, candidate)) {
                    inventory[i] = null;
                    port.markDirty();
                }
                continue;
            }
            inventory[i] = null;
            if (pass == null) pass = new Pass(size);
            pass.add(product);
        }
        if (pass == null) return;
        port.markDirty();
        // 一遍只落一次账：64 个同种产物是一条 deposit，不是 64 次存储往返。
        if (!pe$deposit(hatch, pass) && GTHatchConfig.debug()) {
            if (GTHatchConfig.debug()) PELogger.logWarn("[PEBlood] a swept craft could not be stored in the ME output");
        }
    }

    /**
     * <b>一个栈的一次原子结算</b>：配方按祭坛真实层数解析，代价按整栈算，先问产物交不交得出去，再扣罐，最后交出。
     *
     * <p><b>为什么先问再扣。</b>扣完才发现 ME 输出那一行没开，就只剩"白扣"和"白送"两个坏结局；所以顺序是只读三步
     * （配方、代价、{@link #pe$canEmit}），然后扣罐，最后交出。任何一步返回 {@code null} 都表示这一栈没被动过。</p>
     *
     * @param details 天界那一档的样板（用来核对它声明的产物），红物质那一档传 {@code null}
     * @return 交出去的产物（数量 = 单件产物 x 整栈件数），或者 {@code null}，此时理由已写进 {@code binding.blocked}
     */
    private static ItemStack pe$craftStack(TEAltar altar, MTEHatchProjectEBase hatch, ItemStack input, Binding binding,
        ICraftingPatternDetails details) {
        final AltarRecipe recipe = pe$driveableRecipe(input, altar.getTier());
        if (recipe == null) {
            pe$refuse(binding, pe$reasonFor(input, altar.getTier()));
            return null;
        }
        // 样板声明的产物必须就是这条配方真正产出的东西：否则 AE2 会一直重推、我们一直烧 LP 与输入，而任务永远等不到货。
        if (details != null && !pe$declares(details, recipe)) {
            pe$refuse(binding, "blocked: pattern output mismatch");
            return null;
        }
        final long cost = pe$costOf(recipe.getLiquidRequired(), input.stackSize);
        final int have = pe$tank(altar);
        if (have < 0) {
            pe$refuse(binding, "blocked: altar tank unreadable");
            return null;
        }
        if (!pe$affordable(cost, have)) {
            pe$refuse(binding, pe$shortfall(cost, have));
            return null;
        }
        final ItemStack product = pe$productOf(recipe, input.stackSize);
        if (product == null) {
            pe$refuse(binding, "blocked: no result");
            return null;
        }
        if (!pe$canEmit(hatch, product)) {
            pe$refuse(binding, "blocked: output refused");
            return null;
        }
        if (!pe$spend(altar, cost)) {
            pe$refuse(binding, "blocked: altar tank unreadable");
            return null;
        }
        return product;
    }

    /** 本遍的第一条理由才算数：后面的槽被挡下不再覆盖它（一遍 64 条对玩家没有意义）。 */
    private static void pe$refuse(Binding binding, String reason) {
        if (binding == null || reason == null) return;
        if (binding.blocked == null) binding.blocked = reason;
        // 理由**变化**时打一行日志：面板只有打开方块时才看得见，而"为什么不干活"是玩家最先问的问题。
        // 只在变化时打，所以一个持续存在的问题整个会话只有一条，不构成刷屏。
        if (!reason.equals(binding.lastLogged)) {
            binding.lastLogged = reason;
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEBlood] craft blocked: " + reason);
        }
    }

    /** 样板声明的产物里有没有这条配方的结果（只比物品、损伤与 NBT，不比数量）。 */
    private static boolean pe$declares(ICraftingPatternDetails details, AltarRecipe recipe) {
        final ItemStack result = recipe.getResult();
        if (result == null) return false;
        final IAEItemStack[] outputs = details.getCondensedOutputs();
        if (outputs == null) return false;
        for (int i = 0; i < outputs.length; i++) {
            final IAEItemStack output = outputs[i];
            if (output == null) continue;
            if (pe$sameStack(output.getItemStack(), result)) return true;
        }
        return false;
    }

    /** 一整栈的 LP 代价：单价 x 件数。用 long 就是为了不溢出（{@code getLiquidRequired} 已经是 int）。 */
    static long pe$costOf(int liquidRequired, int count) {
        if (liquidRequired <= 0 || count <= 0) return 0L;
        return (long) liquidRequired * (long) count;
    }

    /** 罐里够不够这一次的整份代价；全有或全无，没有"先做一半"。 */
    static boolean pe$affordable(long cost, int have) {
        return cost <= (long) have;
    }

    /** 面板上那一行："blocked: needs 6400 lp, have 1200"。纯 ASCII，不走语言文件。 */
    static String pe$shortfall(long cost, int have) {
        return "blocked: needs " + cost + " lp, have " + have;
    }

    /** 单件产物 x 整栈件数，私有一份（{@code AltarRecipe#getResult} 交出来的是注册表手里那一份）。 */
    private static ItemStack pe$productOf(AltarRecipe recipe, int count) {
        final ItemStack result = recipe.getResult();
        if (result == null || count <= 0) return null;
        final ItemStack product = result.copy();
        product.stackSize = count;
        return product;
    }

    /** 产物交不交得出去：光谱行开着是缓冲（不会拒收），否则问一次 ME 输出那一行的模拟。 */
    private static boolean pe$canEmit(MTEHatchProjectEBase hatch, ItemStack product) {
        if (PeBloodSpectralBoost.pe$ruleFor(hatch) != null) return true;
        final ItemStack probe = product.copy();
        return hatch.storePartial(probe, true);
    }

    /** 一次落账：每种产物交一次。返回 {@code false} 说明某一类没交进去（那是 ME 输出那一行的事，不是本档的逻辑）。 */
    private static boolean pe$deposit(MTEHatchProjectEBase hatch, Pass pass) {
        boolean all = true;
        for (int i = 0; i < pass.size; i++) {
            final ItemStack merged = pass.kinds[i].copy();
            merged.stackSize = pass.counts[i];
            if (PeBloodSpectralBoost.pe$take(hatch, merged)) continue;
            final ItemStack commit = merged.copy();
            if (!hatch.storePartial(commit, true) || !hatch.storePartial(commit, false)) all = false;
        }
        return all;
    }

    /** 主罐里现在有多少 LP；-1 表示反射拿不到这个字段 —— 那一整档就停用，绝不猜。 */
    private static int pe$tank(TEAltar altar) {
        if (!pe$resolveFluidFields()) return -1;
        try {
            final FluidStack main = (FluidStack) PE_FLUID.get(altar);
            return main == null ? 0 : main.amount;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.tank", t);
            return -1;
        }
    }

    /**
     * 唯一一处扣减：先核对罐里够这一整份，再写一次字段；写不进去就一个字节都不动。
     *
     * <p>写的是 {@code fluid} 那个字段本身（{@link #pe$resolveFluidFields}），不是 {@code fillMainTank} —— 那个方法的
     * 方向是"补"。</p>
     */
    private static boolean pe$spend(TEAltar altar, long cost) {
        if (cost <= 0L) return true;
        if (!pe$resolveFluidFields()) return false;
        try {
            final FluidStack main = (FluidStack) PE_FLUID.get(altar);
            if (main == null || (long) main.amount < cost) return false;
            main.amount -= (int) cost;
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.bloodaltar.spend", t);
            return false;
        }
    }

    /** 这块仓室的热路径句柄；键不是本模组的方块就是 {@code null}。 */
    private static Fast pe$fastOf(Object hatchKey) {
        if (!(hatchKey instanceof IGregTechTileEntity)) return null;
        final IMetaTileEntity mte = ((IGregTechTileEntity) hatchKey).getMetaTileEntity();
        return mte instanceof MTEHatchProjectEBase ? ((MTEHatchProjectEBase) mte).pe$bloodFast() : null;
    }

    /**
     * 一遍之内按物品类型合并的产物：扫描结束才落账，于是 64 格同种产物是一条 deposit。
     *
     * <p>数组长度就是这一遍可能产出的条数上限（红物质那一档 = 槽位数，天界那一档 = 1），而且只在真的产出第一件时才
     * 创建 —— 一遍什么都没做时这里不会被碰到，也就没有分配。</p>
     */
    private static final class Pass {

        private final ItemStack[] kinds;
        private final int[] counts;
        private int size;

        Pass(int slots) {
            this.kinds = new ItemStack[slots];
            this.counts = new int[slots];
        }

        void add(ItemStack product) {
            for (int i = 0; i < this.size; i++) {
                if (pe$sameStack(this.kinds[i], product)) {
                    this.counts[i] += product.stackSize;
                    return;
                }
            }
            this.kinds[this.size] = product;
            this.counts[this.size] = product.stackSize;
            this.size++;
        }
    }

    /**
     * 按行施加锁：<b>只有容量是三行共有的</b>，因为容量是天花板而不是供给 —— 抬高它不会凭空生出生命源质。
     *
     * <p><b>灵魂网络只有天界那一档写。</b>它把值直接补到 {@code Integer.MAX_VALUE}，也就是模块自己产生生命源质；
     * 按产品口径，暗物质（鲜血横流）与红物质（极限超容化祭坛）只做 QoL：解 IO、抬容量、给符文，<b>不供料</b>。</p>
     *
     * <p><b>天界档连主罐液量也锁满</b>（{@link #pe$lockAltarLp}）：一次性配方不值得为它编样板，玩家会想直接在祭坛边
     * 手动做，罐子常满才让那种用法成立。副作用是这一档的合成成本下一 tick 就被补回，等于近似免费 —— 产品口径。</p>
     */
    private static void pe$applyLocks(TEAltar altar, int mode) {
        pe$lockCapacity(altar);
        if (mode != MODE_CELESTIAL_HEART) return;
        pe$lockSoulNetwork(altar);
        pe$lockAltarLp(altar);
    }

    /**
     * 天界档：主罐液量补回 {@code Integer.MAX_VALUE}，走 public 的 {@link TEAltar#fillMainTank(int)}。
     *
     * <p><b>为什么这一档要一直满。</b>不少灌注配方是一次性的，为一个只用一次的产物去编 AE 样板是小题大做 ——
     * 玩家更愿意直接站在祭坛边手动做，罐子常满才让那种用法成立。代价是这一档的合成成本会在下一 tick 被补回来，
     * 也就是天界档的 LP 消耗近似免费：这是产品口径，不是漏算。暗物质与红物质不锁，那两档的 LP 需要自己灌
     * （管道或献祭匕首），它们的成本是真的。</p>
     *
     * <p>差额用 {@code long} 算再夹到 {@code int}，绝不把负数交给 {@code fillMainTank}；那个方法自己按
     * {@code capacity} 封顶，而容量已被 {@link #pe$lockCapacity} 压到同一个值。</p>
     */
    private static void pe$lockAltarLp(TEAltar altar) {
        final long delta = (long) Integer.MAX_VALUE - (long) altar.getCurrentBlood();
        if (delta <= 0L) return;
        altar.fillMainTank((int) Math.min((long) Integer.MAX_VALUE, delta));
    }

    /**
     * <b>Why an item cannot be infused, in one plain-ASCII clause.</b> Called only when
     * {@link #pe$driveableRecipe} has already refused the item, so a settled pass never pays for it; it is the difference
     * between "the module is broken" and "the altar is one tier short", which is exactly the failure a player cannot see
     * otherwise.
     *
     * <p>The tier-agnostic lookup is {@code AltarRecipe#doesRequiredItemMatch(stack, Integer.MAX_VALUE)} - the registry's
     * own predicate with the tier check satisfied ({@code tierCheck >= minTier}), so it finds a recipe the current altar
     * is too low for while never inventing a match. Registering {@code minTier}=3 for an item and asking this about a
     * tier-1 altar is what a test pins.</p>
     *
     * @return {@code "blocked: no recipe"}, {@code "blocked: tier (needs N, have M)"}, {@code "blocked: orb recipe"}
     *         (orbs are filled, never infused - see {@link #pe$driveableRecipe}) or {@code "blocked: not driveable"} for
     *         the leftover rejections; never {@code null}
     */
    static String pe$reasonFor(ItemStack candidate, int tier) {
        AltarRecipe anywhere = null;
        for (AltarRecipe recipe : AltarRecipeRegistry.altarRecipes) {
            if (recipe == null || !recipe.doesRequiredItemMatch(candidate, Integer.MAX_VALUE)) continue;
            if (anywhere == null) anywhere = recipe;
            if (!recipe.doesRequiredItemMatch(candidate, tier)) continue;
            return pe$refusalText(recipe.getMinTier(), tier, recipe.getCanBeFilled());
        }
        return pe$refusalText(anywhere == null ? -1 : anywhere.getMinTier(), tier, false);
    }

    /**
     * The wording of a refusal, split out so it can be pinned by a test without a registry or an {@code ItemStack}:
     * {@code minTier < 0} means "no recipe mentions this item at all"; a recipe that does match at this tier is refused
     * only for the two reasons {@link #pe$driveableRecipe} documents, i.e. a fill-only orb or a result equal to the input.
     *
     * @return one of {@code "blocked: no recipe"}, {@code "blocked: tier (needs N, have M)"},
     *         {@code "blocked: orb recipe"}, {@code "blocked: not driveable"}; never {@code null}
     */
    static String pe$refusalText(int minTier, int tier, boolean fillOnly) {
        if (minTier < 0) return PE_NO_RECIPE;
        if (minTier > tier) return "blocked: tier (needs " + minTier + ", have " + tier + ")";
        if (fillOnly) return "blocked: orb recipe";
        return "blocked: not driveable";
    }

    /**
     * The recipe the craft core may run for the given input, or {@code null} when it must leave it alone.
     *
     * <p>Three refusals, all of them checked against {@code AltarRecipeRegistry} and {@code AltarRecipe}:
     * <ul>
     * <li>{@code getCanBeFilled()} - an orb recipe. Its {@code result} is {@code null} by construction
     * ({@code AltarRecipeRegistry.registerAltarOrbRecipe} registers {@code null}), so crafting one would consume the orb
     * and emit nothing. Orbs are filled, never infused, and this module has no business filling one.</li>
     * <li>{@code result == null} for any other reason - nothing to emit, so nothing to craft.</li>
     * <li>a result equal to the input - the craft would charge LP for handing the same item back, which is
     * indistinguishable from a refusal, and a player could not tell a working row from a broken one.</li>
     * </ul>
     */
    private static AltarRecipe pe$driveableRecipe(ItemStack candidate, int tier) {
        if (candidate == null) return null;
        final AltarRecipe recipe = AltarRecipeRegistry.getAltarRecipeForItemAndTier(candidate, tier);
        if (recipe == null) return null;
        if (recipe.getCanBeFilled()) return null;
        final ItemStack result = recipe.getResult();
        if (result == null) return null;
        if (pe$sameStack(result, candidate)) return null;
        return recipe;
    }

    // ------------------------------------------------------------------ 内部

    /**
     * 三条祭坛行共用：{@code TEAltar.capacity} 压在 {@code Integer.MAX_VALUE}。
     *
     * <p>{@code capacity} 在 runtime jar 上是 public 字段，所以直接写；判等而不是无条件写，是因为
     * {@code checkAndSetAltar} 会从 {@code capacityMultiplier} 把它重算出来（每次 {@code startCycle} 都跑一遍），
     * 而一个已经压住的祭坛每 tick 只该花一次字段读。写进去的是一个常量，没有任何算术，因此不存在溢出成负数的路径，
     * 单写者也只有这一处。</p>
     */
    private static void pe$lockCapacity(TEAltar altar) {
        if (altar.capacity != Integer.MAX_VALUE) altar.capacity = Integer.MAX_VALUE;
    }

    /**
     * 三条祭坛行共用：主人灵魂网络液量锁在 {@code Integer.MAX_VALUE}。
     *
     * <p>主人只可能从祭坛 0 号槽的宝珠 NBT（{@code ownerName}）读出来——那是 {@code TEAltar.updateEntity} 宝珠分支
     * 自己认人的唯一依据。写用 {@code SoulNetworkHandler.setCurrentEssence}（不夹取、不做加法），所以也不存在
     * {@code current + amount} 溢出成负数的路径；先读后写，已经满值就不再 markDirty。</p>
     */
    /**
     * 把一件非祭坛原料原样交进本块的 ME 输出；只有真的交出去才答 true，拒收时物品留在原处，绝不丢件。
     *
     * <p><b>透传不过增产。</b>它走 {@code storePartial} 的模拟再提交，不经过 {@link PeBloodSpectralBoost} 那条缓冲 ——
     * 一件放错的物品不该被 {@code ceil(n^E)} 放大成天文数字。</p>
     */
    private static boolean pe$passThrough(MTEHatchProjectEBase hatch, ItemStack stack) {
        if (hatch == null || stack == null || stack.stackSize <= 0) return false;
        final ItemStack probe = stack.copy();
        if (!hatch.storePartial(probe, true)) return false;
        final ItemStack commit = stack.copy();
        return hatch.storePartial(commit, false);
    }

    private static void pe$lockSoulNetwork(TEAltar altar) {
        final String owner = pe$ownerName(altar);
        if (owner.isEmpty()) return;
        if (SoulNetworkHandler.getCurrentEssence(owner) != Integer.MAX_VALUE) {
            SoulNetworkHandler.setCurrentEssence(owner, Integer.MAX_VALUE);
        }
    }

    /** The owner of the orb in the altar slot; empty when there is none, which is every altar without an orb. */
    private static String pe$ownerName(TEAltar altar) {
        final ItemStack slot = altar.getStackInSlot(0);
        if (slot == null || !slot.hasTagCompound()) return "";
        return slot.getTagCompound().getString("ownerName");
    }

    /** The owner's network essence, or {@code -1} when the altar holds no orb: the number the panel shows for the lock. */
    private static int pe$ownerEssence(TEAltar altar) {
        final String owner = pe$ownerName(altar);
        return owner.isEmpty() ? -1 : SoulNetworkHandler.getCurrentEssence(owner);
    }

    /** 三条行各自的 N：暗物质 8、红物质 16、天界 32——{@link PeAltarRuneBoost} 的入参，未绑定答 0。 */
    private static int pe$runeBonus(int mode) {
        if (mode == MODE_DARK_TIDE) return PE_RUNE_BONUS_DARK;
        if (mode == MODE_RED_OVERCLOCK) return PE_RUNE_BONUS_RED;
        if (mode == MODE_CELESTIAL_HEART) return PE_RUNE_BONUS_CELESTIAL;
        return 0;
    }

    private static boolean pe$knownMode(int mode) {
        return mode >= MODE_DARK_TIDE && mode <= MODE_CELESTIAL_HEART;
    }

    private static String pe$modeName(int mode) {
        if (mode == MODE_DARK_TIDE) return "blood_tide";
        if (mode == MODE_RED_OVERCLOCK) return "overclock";
        if (mode == MODE_CELESTIAL_HEART) return "amonk_heart";
        return "none";
    }

    /**
     * 这条证据第一次出现就返回 {@code true}，之后恒 {@code false}；{@code key} 为 null 时一律不打印。
     *
     * <p>诊断行必须是"每条状态一条"，而不是"每十 tick 一条"：{@code pe$refresh} 的频率就是块 tick 的频率，
     * 没有这张位图表，日志会被自己刷没。键是仓室 MTE 本身（同样是弱键），方块被拆后随表回收。</p>
     */
    private static boolean pe$firstEvidence(Object key, int bit) {
        if (key == null) return false;
        synchronized (LOCK) {
            final Integer seen = BY_EVIDENCE.get(key);
            final int mask = seen == null ? 0 : seen.intValue();
            if ((mask & bit) != 0) return false;
            BY_EVIDENCE.put(key, Integer.valueOf(mask | bit));
            return true;
        }
    }

    /** 方块实体坐标，只给诊断行用；拿不到坐标就答 {@code "?"}（例如还没放进世界）。 */
    private static String pe$pos(Object tile) {
        if (!(tile instanceof TileEntity)) return "?";
        final TileEntity entity = (TileEntity) tile;
        return "(" + entity.xCoord + "," + entity.yCoord + "," + entity.zCoord + ")";
    }

    /**
     * Item identity without the stack size: the same item, the same damage and the same tags. Both the craft core and the
     * per-pass merge of {@link Pass} compare with it, so "the same product" never means "the same object".
     */
    private static boolean pe$sameStack(ItemStack left, ItemStack right) {
        if (left == null || right == null) return left == right;
        return left.getItem() == right.getItem() && left.getItemDamage() == right.getItemDamage()
                && ItemStack.areItemStackTagsEqual(left, right);
    }

    /** 登记表的身份键：仓室的底座方块实体（{@code IGregTechTileEntity} 同样没有覆写 equals/hashCode）。 */
    private static Object pe$hatchKey(Object hatch) {
        if (!(hatch instanceof MetaTileEntity)) return null;
        return ((MetaTileEntity) hatch).getBaseMetaTileEntity();
    }

    /**
     * 活的登记，或 {@code null}；失效条目在这里顺手清掉。存在性先判（主人被回收、方块实体已失效就立刻摘表，不等租约），
     * 租约后判（主人还在但长期不刷新），与 {@code PeI2ReactorLink} 的两道网逐条一致。
     */
    private static Binding pe$binding(Object altarTile) {
        if (!(altarTile instanceof TEAltar)) return null;
        final World world = ((TEAltar) altarTile).getWorldObj();
        synchronized (LOCK) {
            final Binding binding = BY_ALTAR.get(altarTile);
            if (binding == null) return null;
            final Object hatchKey = binding.hatch.get();
            if (hatchKey == null || pe$hatchGone(hatchKey)) {
                BY_ALTAR.remove(altarTile);
                if (hatchKey != null) BY_HATCH.remove(hatchKey);
                return null;
            }
            if (world != null) {
                final long age = world.getTotalWorldTime() - binding.lastRefresh;
                if (age > REFRESH_TIMEOUT || -age > REFRESH_TIMEOUT) {
                    BY_ALTAR.remove(altarTile);
                    BY_HATCH.remove(hatchKey);
                    return null;
                }
            }
            return binding;
        }
    }

    /** 主人这个方块实体还在不在。纯字段读；判定本身出错一律当作"还在"，让租约去兜。 */
    private static boolean pe$hatchGone(Object hatchKey) {
        try {
            return hatchKey instanceof TileEntity && ((TileEntity) hatchKey).isInvalid();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * gate 侧取登记：查不到就地按邻接关系认领一次。
     *
     * <p><b>为什么祭坛不能只查表。</b>登记由仓室每 10 tick 建一次，而祭坛的 tick 早于第一次 refresh 完全正常——那时
     * 只查表就等于"最前面 10 tick 什么都不做"，而且结果取决于 tick 顺序。改成查不到时按几何关系认领，行为只取决于
     * "上面有没有携带并开启祭坛角色的仓室"。{@link #BY_ADOPT} 记下这个祭坛本次尝试的世界时间，同一个 tick 只扫一次。</p>
     */
    private static Binding pe$bindingOrAdopt(Object altarTile) {
        try {
            final Binding bound = pe$binding(altarTile);
            if (bound != null) return bound;
            if (!(altarTile instanceof TEAltar)) return null;
            final TEAltar altar = (TEAltar) altarTile;
            final World world = altar.getWorldObj();
            if (world == null || world.isRemote) return null;
            final long now = world.getTotalWorldTime();
            synchronized (LOCK) {
                final Long attempted = BY_ADOPT.get(altarTile);
                if (attempted != null && attempted.longValue() == now) return BY_ALTAR.get(altarTile);
                BY_ADOPT.put(altarTile, Long.valueOf(now));
            }
            return pe$adopt(altar, world, now);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 在祭坛正下方（其余五面为退路）找第一个"携带并开启祭坛角色"的仓室并登记；一个都没有就 {@code null}。 */
    private static Binding pe$adopt(TEAltar altar, World world, long now) {
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            final int nx = altar.xCoord + direction.offsetX;
            final int ny = altar.yCoord + direction.offsetY;
            final int nz = altar.zCoord + direction.offsetZ;
            if (!world.blockExists(nx, ny, nz)) continue;
            final TileEntity tile = world.getTileEntity(nx, ny, nz);
            if (!(tile instanceof IGregTechTileEntity)) continue;
            final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            if (!(mte instanceof MTEHatchProjectEBase)) continue;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) mte;
            // pe$bloodMode 已经把"携带哪个角色 + 该角色是否开启 + 总开关"全判完，MODE_NONE 就是"这个方块不该接管"。
            final int mode = hatch.pe$bloodMode();
            if (!pe$knownMode(mode)) continue;
            synchronized (LOCK) {
                final Binding adopted = pe$record(altar, tile, mode, now);
                return adopted != null ? adopted : BY_ALTAR.get(altar);
            }
        }
        return null;
    }

    /**
     * 建立或刷新一条登记——{@link #pe$refresh} 与惰性认领（{@link #pe$adopt}）共用这一段；调用者必须已持 {@link #LOCK}。
     *
     * <p><b>先到先得。</b>已被别的仓室占住就返回 {@code null}，调用者放弃：不覆盖登记、也不写 {@link #BY_HATCH}，于是
     * 后来者的 {@link #pe$modeOf} 恒为 {@code MODE_NONE}，面板如实显示"未联动"。</p>
     *
     * <p><b>换模式就新开一条。</b>驱动器状态（游标、在手投入）属于上一套语义，不能带过来；{@code owner == null} 说明
     * 原主已被回收，直接接管。</p>
     */
    private static Binding pe$record(Object altar, Object hatchKey, int mode, long now) {
        final Binding existing = BY_ALTAR.get(altar);
        final Object owner = existing == null ? null : existing.hatch.get();
        if (owner != null && owner != hatchKey) return null;
        final Binding binding = existing == null || owner == null || existing.mode != mode
                ? new Binding(hatchKey, mode)
                : existing;
        binding.lastRefresh = now;
        BY_ALTAR.put(altar, binding);
        BY_HATCH.put(hatchKey, new WeakReference<Object>(altar));
        return binding;
    }

    /** 仓室当前的登记；键对不上（已被别的仓室顶掉）也算未绑定。 */
    private static Binding pe$bindingOf(Object hatch) {
        final Object hatchKey = pe$hatchKey(hatch);
        if (hatchKey == null) return null;
        final Object altar = pe$altarOfKey(hatchKey);
        if (altar == null) return null;
        final Binding binding = pe$binding(altar);
        return binding != null && binding.hatch.get() == hatchKey ? binding : null;
    }

    /** 仓室手上记的祭坛，不判活。 */
    private static Object pe$altarOfKey(Object hatchKey) {
        synchronized (LOCK) {
            final WeakReference<Object> ref = BY_HATCH.get(hatchKey);
            return ref == null ? null : ref.get();
        }
    }

    private static void pe$unbind(Object hatchKey) {
        // 摘登记之前先结清这块攒下的光谱产物：登记一没，缓冲就没人过问了。
        PeBloodSpectralBoost.pe$flush(hatchKey);
        final Fast fast = pe$fastOf(hatchKey);
        if (fast != null) fast.clear();
        synchronized (LOCK) {
            final WeakReference<Object> ref = BY_HATCH.remove(hatchKey);
            if (ref == null) return;
            final Object altar = ref.get();
            if (altar == null) return;
            final Binding binding = BY_ALTAR.get(altar);
            if (binding != null && binding.hatch.get() == hatchKey) BY_ALTAR.remove(altar);
        }
    }

    /**
     * 祭坛：正上方优先（本模组方块立在祭坛正下方），其余五面作为退路。
     *
     * <p>{@code TEAltar.updateEntity} 每 20 tick 对下方方块调一次 {@code Block.onNeighborBlockChange}，所以这里的查找
     * 必须是"一次 {@code blockExists} + 一次 {@code getTileEntity}"级别的开销，不能顺势扫结构。</p>
     */
    private static Object pe$findAltar(World world, int x, int y, int z) {
        final Object above = pe$altarAt(world, x, y + 1, z);
        if (above != null) return above;
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            if (direction.offsetY > 0) continue;
            final Object found = pe$altarAt(world, x + direction.offsetX, y + direction.offsetY, z + direction.offsetZ);
            if (found != null) return found;
        }
        return null;
    }

    /** 先 {@code blockExists} 再取 tile：不强制加载区块。 */
    private static Object pe$altarAt(World world, int x, int y, int z) {
        if (!world.blockExists(x, y, z)) return null;
        final TileEntity tile = world.getTileEntity(x, y, z);
        return tile instanceof TEAltar ? tile : null;
    }

    /**
     * 每块仓室自己的热路径句柄：{@link #pe$refresh} 每十 tick 写一次，{@link #pe$tickBound} 每 tick 只读。
     *
     * <p>方块持有它，所以"当前登记"这件事在稳态下是两次字段读 —— 而不是 hatch -&gt; BY_HATCH -&gt; altar -&gt; BY_ALTAR
     * 三次哈希表查找外加 {@link #LOCK}。存在性与租约这两道网留在十 tick 的 {@link #pe$refresh} 上（见 {@link #pe$binding}），
     * 所以句柄最多陈旧十 tick，而它的失效由 {@link #pe$unbind} 与 {@link #pe$refresh} 明确清掉。</p>
     */
    public static final class Fast {

        private Object altar;
        private Binding binding;

        void set(Object altar, Binding binding) {
            this.altar = altar;
            this.binding = binding;
        }

        void clear() {
            this.altar = null;
            this.binding = null;
        }
    }

    /** 一次登记。可变字段只在服务端线程上按 tick 读写；读侧容忍瞬时旧值。 */
    private static final class Binding {

        /** 仓室的底座方块实体（弱引用；BY_HATCH 的键）。 */
        final WeakReference<Object> hatch;
        final int mode;
        long lastRefresh;
        /** 上一次真的铺进祭坛的符文那一档；与 {@link #mode} 不同就是"还没铺过/换了档"，锁不动也要重铺。 */
        int appliedMode;
        /**
         * 本轮被挡下的原因（{@link #pe$reasonFor} 或 {@link #pe$shortfall} 的一句话，ASCII）；{@code null} 表示本遍没有
         * 被挡下。红物质一档每遍开头清空、只记第一条，所以热路径不付任何格式化的代价。
         */
        String blocked;
        /**
         * 上一次写进日志的理由：只在**理由真的变了**时再打一行，所以一个持续存在的问题只留一条记录，
         * 而玩家换料/改建之后新出现的问题又一定会留下痕迹。
         */
        String lastLogged;

        Binding(Object hatchKey, int mode) {
            this.hatch = new WeakReference<Object>(hatchKey);
            this.mode = mode;
        }

    }
}
