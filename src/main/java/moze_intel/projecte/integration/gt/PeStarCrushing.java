package moze_intel.projecte.integration.gt;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>The only seam between this mod's super hatches and the BloodMagic ritual master stone.</b> Same shape as
 * {@link PeBloodMagicLink} and the same reason for it: the block side calls in here and never names a BloodMagic type, and
 * the ritual side reaches this class from {@code PeStarRitualEffect} (the public-API wrapper installed into
 * {@code Rituals.ritualMap}), so every reference crossing the boundary is an
 * {@link Object} - this block's MTE, or a {@code WayofTime.alchemicalWizardry.common.tileEntity.TEMasterStone} and the
 * {@code WayofTime.alchemicalWizardry.common.rituals.RitualEffectSummonMeteor} the falling-tower ritual runs.
 *
 * <p><b>What this module does.</b> {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC} takes over the falling-tower ritual
 * ({@code Rituals.ritualMap} key {@value #RITUAL_KEY_FALLING_TOWER}, "Mark of the Falling Tower") for a super hatch that
 * stands <em>directly below</em> the master stone: instead of summoning an {@code EntityMeteor} that buries the
 * neighbourhood in blocks, the ritual hands the meteor's <b>expected products</b> to that hatch's ME output. Everything
 * this file decides is decided on the block's side of the table; the meteor table, the soul network and the arithmetic
 * are in {@link PeStarCrushingBlood}, which is the only class here that names a BloodMagic type and is only ever loaded
 * from the ritual side (i.e. when BloodMagic itself is loaded).</p>
 *
 * <p><b>The binding table, and why it is shaped like this</b> (the shape is copied from {@link PeI2ReactorLink}): the key
 * is the master stone <em>tile entity instance</em> - {@code TileEntity} overrides neither {@code equals} nor
 * {@code hashCode}, so a {@link WeakHashMap} compares by identity, which is what a tile of a reloaded chunk needs - and
 * both tables are weak-keyed with weak values so that an unloaded world is never pinned by a static map. Three rules ride
 * on top of that:</p>
 * <ul>
 * <li><b>First come, first served per stone.</b> {@link #BY_STONE} is single-valued, so the first hatch that refreshes
 * claims the stone; a second hatch under the same stone finds a foreign claim and registers nothing, therefore never
 * produces anything and honestly reports "nothing linked" in its panel. Two hatches fighting over one stone would
 * otherwise flip the products between two output buses every ten ticks.</li>
 * <li><b>{@link #REFRESH_TIMEOUT}.</b> {@code MTEHatchProjectEBase#pe$tickBloodLink} calls {@link #pe$refresh} once per
 * ten ticks; an entry that has not been refreshed for 400 ticks (20 s) is treated as gone. A block that is broken never
 * refreshes again, and this is the only path that can clear its entry - {@link #pe$forget} is a courtesy, not a
 * guarantee.</li>
 * <li><b>Binding is positional, not remembered.</b> Both halves re-derive the partner from the world on every refresh
 * ({@link #pe$refresh} looks at the block above the hatch) and the ritual half re-derives the hatch from the stone's own
 * coordinates ({@code (x, y - 1, z)}), so moving either block unbinds instead of leaving a stale partner behind.</li>
 * </ul>
 *
 * <p><b>The expected-value arithmetic, stated once and proved.</b> {@code Meteor.createMeteorImpact} walks every lattice
 * point {@code (i, j, k)} in {@code [-r, r]^3} and skips the ones with {@code i*i + j*j + k*k >= (r + 0.5)^2}; at every
 * surviving point it first decides ore-or-filler with one {@code world.rand.nextFloat()} against
 * {@code Meteor.fillerChance} and, on the ore branch, rolls {@code world.rand.nextInt(totalWeight)} over
 * {@code Meteor.ores} once. Nothing is ever dropped as an item - blocks are placed - so the products are counted in placed
 * blocks:</p>
 * <pre>
 * N           = #{(i, j, k) : i*i + j*j + k*k &lt; (r + 0.5)^2}          ({@link #pe$latticeCount})
 * oreShare    = (100 - min(max(fillerChance, 0), 100)) / 100           (the ore branch's probability)
 * expected[c] = floor(N * oreShare * weight[c] / totalWeight)          ({@link #pe$expectedCount})
 * </pre>
 * <p><b>Rounding rule: floor per component, never round-half-up and never a residual correction.</b> The proof that the
 * emitted sum can never exceed {@code N} is then a one-liner: the weights sum to {@code totalWeight} exactly, so
 * {@code sum(weight[c]/totalWeight) = 1} and therefore
 * {@code sum(floor(N * oreShare * weight[c] / totalWeight)) <= floor(N * oreShare * sum(weight[c]/totalWeight))
 * = floor(N * oreShare) <= N}. What the floor throws away stays on the filler side of the impact - filler is simulated
 * but never emitted, which is why it cannot inflate the sum either. The {@code oreShare} factor is deliberately
 * <em>not</em> dropped: three of the four shipped meteors have a non-zero {@code fillerChance} (the field
 * {@code Meteor.maxWeightToFillerChance} derives from {@code maxWeight}), so ignoring it would pay out up to 75 % more ore
 * than the meteor would have placed. The per-meteor numbers are in {@link PeStarCrushingBlood}.</p>
 *
 * <p><b>Emission: simulate first, commit second, buffer the rest.</b> {@code MTEHatchProjectEBase#storePartial(ItemStack,
 * boolean)} is asked with {@code simulate = true} before anything is consumed, and the ritual is refused (its focus item
 * is left on the ground, no meteor, nothing emitted) when neither the network nor this class's own per-binding queue can
 * take the whole product set. The queue is bounded at {@value #PE_QUEUE_MAX_ENTRIES} entries per binding; while it holds
 * that many entries the ritual is refused <em>before</em> the focus item is consumed, so "full" costs a delayed ritual,
 * never an item. The bound is enforced at planning time; a product that is refused after the decision to consume was taken
 * is appended and logged loudly instead of dropped - the queue is a safety net, not a second decision point.</p>
 *
 * <p><b>Parallel, and the offering bus.</b> One activation may pay for more than one offering, and every offering of that
 * activation is one unit of parallel: the products of one offering are computed once
 * ({@link PeStarCrushingBlood#pe$expected}), multiplied by that count ({@link #pe$batch}) and amplified once, with the
 * count going to the block's own order rule through {@link PeSpectralOutputs#items} - which is the only implementation of
 * either order. {@link #pe$maxParallel} bounds the count - by product packing alone, never by a fixed item count - and
 * {@link #PE_BUS_PERIOD} bounds how often the slot-fed path may run. Two inputs feed it and they never overlap: the
 * {@code EntityItem} above the stone, which the ritual itself consumes ({@link PeStarCrushingBlood#pe$perform}), and the
 * block's own {@code MTEHatchStarInputPort}, which
 * {@link PeStarCrushingBlood#pe$busPass} sweeps once per second and which never reads the ground. Each pays only for what
 * it removed, and the ritual's own activation is still the one {@code setActive(false)} spends.</p>
 *
 * <p><b>The public signatures are frozen</b>: {@link #pe$refresh}, {@link #pe$enabled}, {@link #pe$tryPerform},
 * {@link #pe$statusOf} and {@link #pe$forget} are what the block and the ritual wrapper already call. {@link #pe$initNei} is
 * the one addition, and it stays public, idempotent and self-swallowing because its caller lives outside this module (it
 * is the load-time moment the ritual wrapper is swapped in). {@link #pe$neiRows} and {@link PeStarNeiRow} are the second
 * addition: the {@code 粉碎星辰} NEI page is a handler outside this package and reads its rows through them. Every method
 * swallows into {@link PEDiagnostics} for the reason spelled out there.</p>
 *
 * <p><b>How the ritual is hooked now, and why not with a mixin.</b> {@code @Inject} into a BloodMagic class can never apply
 * in this pack: mixin resolves its targets at the earliest launch phase and BloodMagic is a plain mod whose classes are not
 * on the classpath yet ({@code Error loading class: WayofTime/alchemicalwizardry/common/tileEntity/TEAltar},
 * {@code ClassNotFoundException} in the game log; the GregTech and IC2 targets survive only because those mods are
 * coremods). The takeover therefore rides the public API: {@link #pe$installRitualHook()} - called from {@link #pe$refresh},
 * i.e. the block's own ten-tick clock ({@code MTEHatchProjectEBase#pe$tickBloodLink}), and from {@link #pe$initNei} - asks
 * {@link PeStarCrushingBlood#pe$installRitualWrapper()} to swap the {@value #RITUAL_KEY_FALLING_TOWER} entry of
 * {@code Rituals.ritualMap} for an equal entry whose effect is a {@code PeStarRitualEffect}. That runs only after a super
 * hatch has ticked, which is well after {@code AlchemicalWizardry#postInit} registered the ritual; it is done once and only on
 * success, and the installer itself refuses an entry that is already wrapped, so a reload can never nest two wrappers. In a
 * world where no super hatch ever ticks the swap never happens at all and the ritual remains the very object BloodMagic
 * registered - the strongest possible form of "no hatch means vanilla".</p>
 */
public final class PeStarCrushing {

    /** The ritual's key in {@code Rituals.ritualMap}, registered by {@code AlchemicalWizardry#postInit}. */
    public static final String RITUAL_KEY_FALLING_TOWER = "AW019FallingTower";

    /**
     * Class name of the stone tile, checked by name and never by reference: this file must stay loadable with BloodMagic
     * absent, so it may not even mention the type. {@code TEMasterStone} is {@code extends TileEntity implements
     * IMasterRitualStone}, and the ritual effect is handed that very instance ({@code TEMasterStone#performRitual} calls
     * {@code Rituals.performEffect(this, currentRitualString)}), which is what makes identity keying work.
     */
    private static final String MASTER_STONE_CLASS = "WayofTime.alchemicalWizardry.common.tileEntity.TEMasterStone";

    /** How long a binding survives without a refresh, in ticks; {@link #pe$refresh} runs once per ten ticks. */
    private static final long REFRESH_TIMEOUT = 400L;

    /** Entries the per-binding product queue may hold; while it is full the ritual is refused before the item is used. */
    static final int PE_QUEUE_MAX_ENTRIES = 128;

    /**
     * <b>The offering bus's own clock: one sweep per second.</b> A tick count compared against
     * {@code World#getTotalWorldTime} - the house value for a module whose work is not event driven, and a world clock
     * rather than a counter on the block, so a reload cannot restart or hurry it.
     *
     * <p>The comparison hangs on {@link #pe$refresh}, which the block already calls once per ten ticks, so a settled
     * block pays one modulo per ten ticks and nothing else: no scan, no allocation, no log line. Twenty ticks is also
     * five times the ritual's own slowest re-check (400 ticks) - the bus is meant to be the automation path, and a
     * second per activation is what makes eight offerings feel like a machine rather than a ritual.</p>
     */
    public static final int PE_BUS_PERIOD = 20;
    /** 存活探针的一次性标志：只为了让"总线时钟是否在转"这件事在日志里留下一条证据。 */
    private static boolean PE_BUS_ALIVE;
    /** 没有登记时上一次写进日志的那句话，用于"只在变化时打一行"。 */
    private static String PE_BUS_NO_BINDING;
    /** 正上方那件东西上一次被报出来的类名，只在变化时打一行。 */
    private static String PE_ABOVE_SEEN;
    /** pe$refresh 被调用过的一次性标志：区分"调用方没跑"与"本方法的某道门没通过"。 */
    private static boolean PE_REFRESH_ALIVE;
    /** 上一次记进日志的异常摘要，只在新摘要出现时打一条。 */
    private static String PE_REFRESH_THREW;
    /** 正上方确认是主仪式石的一次性标志（目前只作为"第一道门通过了"的隐含证据，不单独打日志）。 */
    private static boolean PE_ABOVE_OK;

    /**
     * One lock for both tables: the hatch tick and the ritual tick both reach them, and nesting two locks invites a
     * lock-order inversion.
     */
    private static final Object LOCK = new Object();
    /** Master stone tile -> binding. Weak keys: an unloaded world must not be pinned by this table. */
    private static final Map<Object, Binding> BY_STONE = new WeakHashMap<Object, Binding>();
    /** Hatch base tile -> the stone it is bound to, weakly. */
    private static final Map<Object, WeakReference<Object>> BY_HATCH = new WeakHashMap<Object, WeakReference<Object>>();

    /**
     * Whether the ritual wrapper is in force. Only a successful install sets it, so a failed attempt (BloodMagic's rituals not
     * registered yet, a BloodMagic class that would not link) is retried on the next clock instead of being remembered as a
     * verdict.
     */
    private static volatile boolean PE_RITUAL_HOOK_INSTALLED;

    /**
     * Whether BloodMagic's ritual API is on this side; {@code null} until asked. Deliberately not a {@code static final}: a
     * field initialiser that called {@link #pe$detectBloodMagic()} would put a method call into this class's static
     * initialiser, and a throw there would cost the whole module rather than one hook.
     */
    private static volatile Boolean PE_BLOOD_MAGIC_PRESENT;

    private PeStarCrushing() {}

    /** One hatch-to-stone binding, plus the products the network refused and still owes the player. */
    /**
     * The one line the offering bus leaves in the status row while its last pass could not hand a non-offering stack to
     * the network. A fixed string on purpose: the pass runs every second, and a per-pass message would allocate once per
     * second on every loaded block of the line.
     */
    static final String PE_BUS_REFUSED = "bus: output refused";

    private static final class Binding {

        /** Weak on purpose: the MTE is owned by its base tile, and a broken block must be collectable. */
        private final WeakReference<Object> hatch;
        private final int stoneX;
        private final int stoneY;
        private final int stoneZ;
        private long stamp;
        private final List<ItemStack> queue = new ArrayList<ItemStack>();
        /** {@link #PE_BUS_REFUSED} while the last bus pass was refused, {@code null} otherwise; see {@link #pe$noteBus}. */
        private String busNote;
    /** 上一次总线扫描的世界时间：与相位无关的节流，见 pe$refresh。 */
    private long lastBus;

        private Binding(Object hatch, int stoneX, int stoneY, int stoneZ) {
            this.hatch = new WeakReference<Object>(hatch);
            this.stoneX = stoneX;
            this.stoneY = stoneY;
            this.stoneZ = stoneZ;
        }
    }

    // ------------------------------------------------------------------ the block's half

    /**
     * The block's half of the binding: whether the star crushing row of this block is switched on, once per ten ticks by
     * {@code MTEHatchProjectEBase#pe$tickBloodLink}. {@code on == false} is the idempotent unbind.
     *
     * <p>The partner is re-derived here, not remembered: the block directly <em>above</em> this hatch has to be a master
     * ritual stone, and the only way to be sure is to look at it. A hatch whose stone was replaced therefore drops its old
     * binding and, if the new neighbour is a stone too, claims that one instead.</p>
     *
     * <p>The queue drain hangs on this call for the same reason {@link PeI2ReactorLink} hangs its retries on the refresh:
     * it is the only thing in this module that runs on a clock, so "later ticks" has a concrete meaning here - at most ten
     * ticks after the products were refused.</p>
     */
    public static void pe$refresh(Object hatch, boolean on) {
        try {
            // 这一段是"接管仪式"的全部安装点：仓室每十 tick 的时钟，远在血魔法 postInit 之后，而且只要一个仓室存在就会跑到。
            pe$installRitualHook();
            final Object hatchKey = pe$hatchKey(hatch);
            // 最外层的一次性探针：这条日志证明"仓室真的在把碎星时钟推给桥"。它不出现，问题就在调用方
            // （pe$tickBloodLink 没跑到、或方块的 MTE 没在 tick），而不是本方法的任何一道门。
            if (!PE_REFRESH_ALIVE && hatchKey != null) {
                PE_REFRESH_ALIVE = true;
                if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] refresh reached, star role enabled = " + on);
            }
            if (hatchKey == null) return;
            if (!on) {
                pe$unbind(hatchKey);
                return;
            }
            final IGregTechTileEntity base = (IGregTechTileEntity) hatchKey;
            final World world = base.getWorld();
            if (world == null) {
                pe$unbind(hatchKey);
                return;
            }
            final TileEntity above = world.getTileEntity(base.getXCoord(), base.getYCoord() + 1, base.getZCoord());
            if (!pe$isMasterStone(above)) {
                // 这一格不报出来，"祭品总线为什么不动"就永远是静默的 —— 而它恰恰是第一道门。
                // 打出正上方那件东西的**实际类名**：是空、是符文仪式石、还是别的版本的主仪式石，一看就知道。
                final String seen = above == null ? "nothing (air)" : above.getClass().getName();
                if (!seen.equals(PE_ABOVE_SEEN)) {
                    PE_ABOVE_SEEN = seen;
                    if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] block above is not a master ritual stone: " + seen);
                }
                pe$unbind(hatchKey);
                return;
            }
            final long now = world.getTotalWorldTime();
            boolean busDue = false;
            synchronized (LOCK) {
                final Object bound = pe$stoneKeyLocked(hatchKey);
                // 换了一块石头：旧登记下攒的光谱产物先结清再摘，产物不跟着登记一起消失。
                if (bound != null && bound != above) {
                    PeBloodSpectralBoost.pe$flush(hatchKey);
                    pe$unbindLocked(hatchKey);
                }
                Binding binding = BY_STONE.get(above);
                if (binding == null) {
                    binding = new Binding(hatchKey, base.getXCoord(), base.getYCoord() + 1, base.getZCoord());
                    BY_STONE.put(above, binding);
                    BY_HATCH.put(hatchKey, new WeakReference<Object>(above));
                } else if (binding.hatch.get() != hatchKey) {
                    // 先到先得，但**死的登记必须让位**：这条路径早先直接 return，于是只要一座石头被任何一台仓室
                    // 登记过一次（哪怕那台后来被拆掉、弱引用被回收成 null），之后所有仓室都再也绑不上它 ——
                    // 表现恰好是"坐标对、仪式对、角色已启用、每一样都对，但什么都不发生"，而且日志一个字都没有。
                    // 与查询路径同一套两道网：主人还在吗（存在性），它最近来过吗（租约）。
                    final Object owner = binding.hatch.get();
                    final boolean stale = owner == null || now - binding.stamp > REFRESH_TIMEOUT;
                    if (!stale) {
                        if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] stone already claimed by another hatch");
                        return;
                    }
                    if (owner != null && owner != hatchKey) pe$unbindLocked(owner);
                    binding = new Binding(hatchKey, base.getXCoord(), base.getYCoord() + 1, base.getZCoord());
                    BY_STONE.put(above, binding);
                    BY_HATCH.put(hatchKey, new WeakReference<Object>(above));
                }
                binding.stamp = now;
                // 到点了吗：用"距上次多久"判断，不用 now % 周期。调用方每 10 tick 一次，而周期是 20 tick，
                // 20 是 10 的整数倍 —— now % 20 == 0 一旦踩错相位就永远不成立，总线从此再也不会触发，
                // 而且完全静默。这跟坐标、仪式、料都没有关系，纯粹是相位。
                busDue = now - binding.lastBus >= PE_BUS_PERIOD;
                if (busDue) binding.lastBus = now;
            }
            pe$drain(hatchKey);
            // 光谱行开着时产物先落进本块的合并缓冲（见 PeBloodSpectralBoost）：这里把到期的窗口结清，十 tick 一次。
            PeBloodSpectralBoost.pe$clock(pe$mteOf(hatch));
            // 祭品总线自己的周期：世界总时间驱动，一秒一次（见 PE_BUS_PERIOD）。空闲方块只多一次取模。
            if (busDue) {
                // 一次性的存活探针：这条日志出现，就证明"总线时钟"真的在转。它不出现，说明 pe$refresh 根本没走到
                // 这里（多半是碎星那一行没开，on=false 时 pe$refresh 在更上面就 unbind 返回了）。
                if (!PE_BUS_ALIVE) {
                    PE_BUS_ALIVE = true;
                    if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] bus clock alive (role on, block bound)");
                }
                pe$busPass(hatchKey, above, world);
            }
        } catch (Throwable t) {
            // 诊断要留痕：否则"开了却什么都不发生"在日志里完全静默，而这正是最难查的情形。
            // 只记录类型与消息、只在该消息首次出现时记一条，不刷屏也不带栈。
            final String why = t.getClass().getName() + ": " + t.getMessage();
            if (!why.equals(PE_REFRESH_THREW)) {
                PE_REFRESH_THREW = why;
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] refresh threw " + why);
            }
            PEDiagnostics.note("PeStarCrushing.pe$refresh", t);
        }
    }

    /**
     * The offering bus's entry point: one sweep of the block's star crushing bus, once per {@link #PE_BUS_PERIOD}, from
     * {@link #pe$refresh}.
     *
     * <p><b>Why the BloodMagic half is asked by name and not reached directly.</b> This method runs on every super hatch of
     * the line, including ones in a pack without BloodMagic; {@link PeStarCrushingBlood} names BloodMagic types, so it may
     * only be defined once {@link #pe$bloodMagicPresent()} proved the mod is on this side. The cached boolean is the whole
     * cost of the check on a pack that does not ship the mod.</p>
     *
     * <p>The sweep itself is {@link PeStarCrushingBlood#pe$busPass}: the offering recipe, the meteor table and the soul
     * network are BloodMagic's, and the one thing this file contributes is the emission the block already owns.</p>
     */
    private static void pe$busPass(Object hatchKey, Object masterStoneTile, World world) {
        if (!pe$bloodMagicPresent()) return;
        final MTEHatchProjectEBase mte = pe$mteOf(hatchKey);
        if (mte == null) return;
        try {
            PeStarCrushingBlood.pe$busPass(mte, masterStoneTile, world);
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$busPass", t);
        }
    }

    /**
     * Whether the ritual running on the given master stone is one this mod took over, asked by the ritual side before it
     * does anything at all. This is the guard that makes an unbound world byte-for-byte vanilla: no registration, no
     * takeover, and the ritual spawns its meteor exactly as before.
     */
    public static boolean pe$enabled(Object masterStoneTile) {
        try {
            if (masterStoneTile == null) return false;
            synchronized (LOCK) {
                final Binding binding = BY_STONE.get(masterStoneTile);
                if (binding == null) return false;
                final long now = pe$now(masterStoneTile);
                if (now < 0L) return false;
                if (now - binding.stamp > REFRESH_TIMEOUT) {
                    // 唯一能清掉"方块被拆"那条登记的路径：拆掉的仓室不再 refresh，只有这里会注意到它过期了。
                    pe$dropLocked(masterStoneTile, binding);
                    return false;
                }
                return true;
            }
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$enabled", t);
            return false;
        }
    }

    /**
     * The ritual's own execution point: {@code ritualKey} names the ritual exactly as BloodMagic names it, and the
     * position is the stone the ritual is performed on.
     *
     * <p>Every rejection is a {@code false}: a foreign ritual key, a client-side call, a stone this block does not serve,
     * or a hatch that lost the first-come arbitration. In all of those the caller lets the ritual run its stock
     * behaviour, which is what "no module bound means vanilla" has to look like from the ritual side.</p>
     *
     * @return whether this call produced the ritual's products itself, so the ritual must not run its stock behaviour
     */
    public static boolean pe$tryPerform(Object masterStoneTile, String ritualKey, World world, int x, int y, int z) {
        try {
            if (!RITUAL_KEY_FALLING_TOWER.equals(ritualKey)) return false;
            if (world == null || world.isRemote) return false;
            final Object hatch = pe$hatchUnder(world, x, y - 1, z);
            if (hatch == null) return false;
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return false;
            synchronized (LOCK) {
                final Binding binding = BY_STONE.get(masterStoneTile);
                if (binding == null) return false;
                final long now = world.getTotalWorldTime();
                if (now - binding.stamp > REFRESH_TIMEOUT) {
                    pe$dropLocked(masterStoneTile, binding);
                    return false;
                }
                // 登记必须是"这块石头正下方那个仓室"自己做的：位置对不代表主人对。
                if (binding.hatch.get() != hatchKey) return false;
            }
            return PeStarCrushingBlood.pe$perform(hatch, masterStoneTile, world, x, y, z);
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$tryPerform", t);
            return false;
        }
    }

    /**
     * The status line the block mirrors to its client for the panel ({@code MTEHatchProjectEBase#NBT_STAR_STATUS}): empty
     * while nothing is linked, otherwise the stone's coordinates and, when it is not empty, the queue depth - plain ASCII
     * on purpose, because the panel is drawn from a field a description packet carried and no lang entry is added for
     * this string.
     */
    public static String pe$statusOf(Object hatch) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return "";
            synchronized (LOCK) {
                final Object stone = pe$stoneKeyLocked(hatchKey);
                if (stone == null) return "";
                final Binding binding = BY_STONE.get(stone);
                if (binding == null) return "";
                final String where = "stone " + binding.stoneX + " " + binding.stoneY + " " + binding.stoneZ;
                final String line = binding.queue.isEmpty() ? where : where + ", queued " + binding.queue.size();
                // 没有总线提示时这一行与原来逐字相同：空闲方块不因为这条新路径多分配一个字符串。
                return binding.busNote == null ? line : line + ", " + binding.busNote;
            }
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$statusOf", t);
            return "";
        }
    }

    /**
     * Sets or clears the offering bus's one status line on this block's binding ({@link #PE_BUS_REFUSED}), called once per
     * bus pass by {@code PeStarCrushingBlood#pe$passThrough}.
     *
     * <p>No binding means nothing to say: a pass that runs after the lease expired has no panel to speak to, and this is a
     * status line, not a log - the evidence path for a real anomaly is {@link PEDiagnostics}.</p>
     */
    static void pe$noteBus(Object hatch, String note) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return;
            synchronized (LOCK) {
                final Binding binding = pe$bindingLocked(hatchKey);
                if (binding == null) {
                    // 没有登记也要留痕：否则"总线不动"在日志里完全静默，而这一格恰恰是排查的起点。
                    if (note != null && !note.equals(PE_BUS_NO_BINDING)) {
                        PE_BUS_NO_BINDING = note;
                        if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] bus (no binding): " + note);
                    }
                    return;
                }
                // 只在**变化**时打一行日志：面板要打开方块才看得见，而"总线为什么不干活"是玩家最先问的问题。
                // 一个持续存在的问题整个会话只留一条，换料或改建之后新出现的原因又一定会留痕。
                if (note != null && !note.equals(binding.busNote)) if (GTHatchConfig.debug()) PELogger.logInfo("[PEStar] bus: " + note);
                binding.busNote = note;
            }
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$noteBus", t);
        }
    }

    /** Drops every registration this block owns; the block calls it when it is destroyed or its module is switched off. */
    public static void pe$forget(Object hatch) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return;
            pe$unbind(hatchKey);
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$forget", t);
        }
    }

    /**
     * Wires the ritual takeover in, once, and is cheap enough for any server-side tick: with no BloodMagic on this side it
     * answers on one cached boolean, with the wrapper already in force on another, and a failure is forgotten rather than
     * cached so the next clock tries again. Nothing here names a BloodMagic type - the swap itself is
     * {@link PeStarCrushingBlood#pe$installRitualWrapper()}, which is only reached after the resource lookup below proved the
     * mod is loaded, so {@link PeStarCrushingBlood} and {@code PeStarRitualEffect} (both full of BloodMagic types) are never
     * defined in a pack that does not ship it.
     */
    private static void pe$installRitualHook() {
        if (PE_RITUAL_HOOK_INSTALLED || !pe$bloodMagicPresent()) return;
        try {
            if (PeStarCrushingBlood.pe$installRitualWrapper()) PE_RITUAL_HOOK_INSTALLED = true;
        } catch (Throwable t) {
            // 类在、但链接不上（版本差异）：这一次放弃，下一次时钟再试；仪式本身仍是原版。
            PEDiagnostics.note("PeStarCrushing.pe$installRitualHook", t);
        }
    }

    /** {@link #PE_BLOOD_MAGIC_PRESENT}, asked once per session by resource lookup. */
    private static boolean pe$bloodMagicPresent() {
        final Boolean cached = PE_BLOOD_MAGIC_PRESENT;
        if (cached != null) return cached.booleanValue();
        final boolean present = pe$detectBloodMagic();
        PE_BLOOD_MAGIC_PRESENT = Boolean.valueOf(present);
        return present;
    }

    /**
     * Whether {@code WayofTime.alchemicalWizardry.api.rituals.Rituals} is on this side, asked as a resource because the answer
     * must not load a single BloodMagic class: {@link PeStarCrushingBlood} and {@code PeStarRitualEffect} both name BloodMagic
     * types, and a pack without the mod has to be able to run every method of this file.
     */
    private static boolean pe$detectBloodMagic() {
        try {
            return PeStarCrushing.class.getClassLoader()
                .getResource("WayofTime/alchemicalWizardry/api/rituals/Rituals.class") != null;
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$detectBloodMagic", t);
            return false;
        }
    }

    /**
     * <b>Puts the NEI half of this module in force.</b> Only the ritual wrapper is left here: the {@code 粉碎星辰} page is a
     * hand-drawn {@code NEIStarCrushingHandler} that {@code NEIInit#init} registers itself and that builds its rows from
     * {@link #pe$neiRows()} when NEI asks, so there is no recipe map to create and no ordering constraint against NEI's own
     * category scan. The call stays because the caller is a load-time hook and this is usually the earliest moment the
     * falling-tower ritual is registered at all, which is when the wrapper can first be swapped in; it is idempotent and
     * self-swallowing, and a pack without BloodMagic just leaves it as "not now, ask again on the next clock".
     */
    public static void pe$initNei() {
        // 调用方是 NEI 初始化:这一刻比仓室的时钟更早装好包装器;装不上也不要紧,pe$refresh 会再试。
        pe$installRitualHook();
    }

    /**
     * <b>One row of the {@code 粉碎星辰} NEI page: the focus a player offers and the products one offering pays.</b> A
     * nested type because it is the element of {@link #pe$neiRows()} and nothing else, and deliberately free of BloodMagic
     * types so that the NEI handler - a class that has to load in every pack NEI runs in - can hold one without pulling
     * {@code WayofTime} classes onto its own class-load path.
     */
    public static final class PeStarNeiRow {

        /** The meteor focus item, one per row; never {@code null} in a list this class returns. */
        public final ItemStack focus;
        /** One stack per ore component, counts as the ritual pays them for one offering; never empty in a returned row. */
        public final List<ItemStack> products;

        public PeStarNeiRow(ItemStack focus, List<ItemStack> products) {
            this.focus = focus;
            this.products = products;
        }
    }

    /**
     * <b>The rows the {@code 粉碎星辰} page is drawn from, built on demand from the live meteor table.</b> The page is owned
     * by {@code NEIStarCrushingHandler}, which lives in the NEI package and cannot name {@link PeStarCrushingBlood} (this
     * package's reader of the BloodMagic table, and a type this side of the seam never names), so the table walk stays
     * behind the same wall {@link #pe$busPass} and {@link #pe$tryPerform} keep: a BloodMagic type is only ever touched after
     * {@link #pe$bloodMagicPresent()} proved the mod is here.
     *
     * <p><b>Never throws.</b> An absent BloodMagic, a table that cannot be walked or a single unreadable meteor costs the
     * page and nothing else - the caller is NEI's own recipe-build path, and an exception there would take the whole NEI
     * window down rather than one page.</p>
     *
     * @return one row per readable meteor focus item, in {@code MeteorRegistry#meteorList} order; empty when BloodMagic is
     *         not on this side
     */
    public static List<PeStarNeiRow> pe$neiRows() {
        if (!pe$bloodMagicPresent()) return Collections.emptyList();
        try {
            return PeStarCrushingBlood.pe$neiRows();
        } catch (Throwable t) {
            if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] no star crushing NEI rows: " + t);
            PEDiagnostics.note("PeStarCrushing.pe$neiRows", t);
            return Collections.emptyList();
        }
    }

    // ------------------------------------------------------------------ emission

    /** Whether this block can take items at all; the ritual falls back to vanilla while the ME output row is off. */
    static boolean pe$canStore(Object hatch) {
        final MTEHatchProjectEBase mte = pe$mteOf(hatch);
        return mte != null && mte.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS);
    }

    /**
     * Whether the whole product set fits: the network is asked with {@code simulate = true} (which mutates nothing, see
     * {@code MTEHatchProjectEBase#pe$storePartial}) and only what the network refuses is counted against the queue.
     *
     * <p>This is the gate the ritual consults <em>before</em> it consumes the focus item, which is what makes "the queue
     * is full" cost a delayed ritual instead of an item. This method and {@link #pe$emit} both run on the server thread
     * only - the ritual tick and the hatch tick are the same thread - so the plan cannot be invalidated between the two
     * calls; the lock guards the table, not the product set.</p>
     */
    static boolean pe$plan(Object hatch, List<ItemStack> products) {
        final MTEHatchProjectEBase mte = pe$mteOf(hatch);
        if (mte == null || !mte.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)) return false;
        final Object hatchKey = pe$hatchKey(hatch);
        if (hatchKey == null) return false;
        final List<ItemStack> refused = new ArrayList<ItemStack>();
        for (int i = 0; i < products.size(); i++) {
            final ItemStack product = products.get(i);
            if (product == null || product.stackSize <= 0) continue;
            final ItemStack probe = product.copy();
            if (!mte.storePartial(probe, true)) refused.add(product);
        }
        synchronized (LOCK) {
            final Binding binding = pe$bindingLocked(hatchKey);
            if (binding == null) return false;
            int entries = binding.queue.size();
            for (int i = 0; i < refused.size(); i++) {
                if (!pe$queueHolds(binding.queue, refused.get(i))) entries++;
            }
            return entries <= PE_QUEUE_MAX_ENTRIES;
        }
    }

    /**
     * Hands every product to the ME output, one simulate-then-commit pair each, and buffers whatever the network refuses.
     * {@code storePartial} zeroes the stack it accepts, so both calls get their own copy: the product in this list stays
     * intact for the queue.
     *
     * <p><b>With a spectral row switched on, one branch earlier.</b> {@link PeBloodSpectralBoost#pe$take} answers
     * {@code true} when this block carries an enabled row 27 or 28, and then the product goes into the block's merged
     * per-type buffer instead of straight to the network - the ceiling those rows document belongs to the merged total of
     * one settlement, so paying it per product would pay {@code ceil(1^E)} for every single craft. That branch is the
     * only difference: with no row on, {@code pe$take} returns before allocating anything and the code below runs exactly
     * as it always did, which is why the dark matter tier - carrying neither row - keeps emitting byte for byte the same.
     * A product the buffer holds is retried by {@link PeBloodSpectralBoost#pe$clock} on this bridge's own ten-tick pass,
     * so a full network delays the amplifier instead of dropping it.</p>
     */
    static void pe$emit(Object hatch, List<ItemStack> products) {
        final MTEHatchProjectEBase mte = pe$mteOf(hatch);
        final Object hatchKey = pe$hatchKey(hatch);
        for (int i = 0; i < products.size(); i++) {
            final ItemStack product = products.get(i);
            if (product == null || product.stackSize <= 0) continue;
            // 光谱行开着：本块自己产出的这一件先进合并缓冲，一个窗口只取一次整；关着就走下面原样的老路径。
            if (mte != null && PeBloodSpectralBoost.pe$take(mte, product)) continue;
            pe$storeOrQueue(mte, hatchKey, product);
        }
    }

    /**
     * <b>The same delivery without the spectral buffer</b>, for a caller that already amplified its own batch: the
     * offering bus hands over rows that came out of
     * {@link PeSpectralOutputs#items(ItemStack[], PeSpectralRule, long, PeBatchOutputs)} with the activation's real
     * parallel count, so buffering them a second time would either round twice or pay {@code ceil(1^E)} per row.
     *
     * <p>Everything else is the ritual's own emission, unchanged: one simulate-then-commit pair per row and the bounded
     * per-binding queue behind it, so a network that refuses a row delays it instead of dropping it.</p>
     */
    static void pe$emitDirect(Object hatch, List<ItemStack> products) {
        final MTEHatchProjectEBase mte = pe$mteOf(hatch);
        final Object hatchKey = pe$hatchKey(hatch);
        for (int i = 0; i < products.size(); i++) {
            final ItemStack product = products.get(i);
            if (product == null || product.stackSize <= 0) continue;
            pe$storeOrQueue(mte, hatchKey, product);
        }
    }

    /**
     * One row offered to the network exactly as both callers above offer it: ask with {@code simulate = true}, commit only
     * on a whole yes, and buffer what is refused. The two calls get their own copies because a successful store zeroes the
     * stack it is handed, and the caller's row has to survive for the queue.
     */
    private static void pe$storeOrQueue(MTEHatchProjectEBase mte, Object hatchKey, ItemStack product) {
        if (mte != null) {
            final ItemStack probe = product.copy();
            if (mte.storePartial(probe, true)) {
                final ItemStack commit = product.copy();
                if (mte.storePartial(commit, false)) return;
            }
        }
        pe$queueAdd(hatchKey, product);
    }

    /**
     * Appends one refused product to this binding's queue, merging counts of the same type so a dead network cannot
     * fragment it.
     */
    private static void pe$queueAdd(Object hatchKey, ItemStack product) {
        synchronized (LOCK) {
            final Binding binding = hatchKey == null ? null : pe$bindingLocked(hatchKey);
            if (binding == null) {
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] product refused and the binding is gone: " + product);
                PEDiagnostics.note(
                    "PeStarCrushing.pe$queueAdd",
                    new IllegalStateException("no binding for a refused product"));
                return;
            }
            for (int i = 0; i < binding.queue.size(); i++) {
                final ItemStack held = binding.queue.get(i);
                if (pe$sameType(held, product)) {
                    held.stackSize += product.stackSize;
                    return;
                }
            }
            if (binding.queue.size() >= PE_QUEUE_MAX_ENTRIES) {
                // 到不了这里（pe$plan 已经在消耗祭品之前拦住），所以宁可让它溢出一条并留下证据，也不静默丢产物。
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEStar] product queue past its bound: " + product);
            }
            binding.queue.add(product.copy());
        }
    }

    /**
     * Retries the queue head first, in order: the first product the network still refuses ends this round, so a full
     * network cannot shuffle the queue. Called from {@link #pe$refresh}, i.e. at most ten ticks after the refusal.
     */
    private static void pe$drain(Object hatchKey) {
        final MTEHatchProjectEBase mte = pe$mteOf(hatchKey);
        if (mte == null || !mte.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)) return;
        while (true) {
            final ItemStack head;
            synchronized (LOCK) {
                final Binding binding = pe$bindingLocked(hatchKey);
                if (binding == null || binding.queue.isEmpty()) return;
                head = binding.queue.get(0);
            }
            final ItemStack probe = head.copy();
            if (!mte.storePartial(probe, true)) return;
            final ItemStack commit = head.copy();
            if (!mte.storePartial(commit, false)) return;
            synchronized (LOCK) {
                final Binding binding = pe$bindingLocked(hatchKey);
                // 按对象身份摘掉刚交出去的那一条：同一线程里它就是队首，合并路径不会换掉它。
                if (binding != null && !binding.queue.isEmpty() && binding.queue.get(0) == head) binding.queue.remove(0);
            }
        }
    }

    // ------------------------------------------------------------------ pure arithmetic

    /**
     * {@code N}: the number of integer lattice points strictly inside the sphere {@code Meteor.createMeteorImpact} can
     * fill. The loop below is that method's loop verbatim - {@code -r..r} on all three axes, skip when
     * {@code i*i + j*j + k*k >= (r + 0.5)^2} - with the radius {@code Meteor.getNewRadius} hands it. There is no
     * randomness in that radius: it is {@code max(radius + largestIncrease + largestDecrease, 1)}, and both reagent terms
     * come from iterating the reagent list ({@code MeteorReagentRegistry.getLargestRadiusIncrease} /
     * {@code getLargestRadiusDecrease}), which this module passes empty because it drains no reagent - so the impact
     * radius is the config radius, no mean is involved, and this count is exact.
     *
     * <p>The comparison is done in {@code double} while the impact loop uses {@code float}; the two agree for every radius
     * these meteors use, because {@code (r + 0.5)^2 = r*r + r + 0.25} is never an integer and every lattice distance is
     * one, so no representable rounding error can move a point across the boundary.</p>
     */
    static int pe$latticeCount(int radius) {
        final int r = Math.max(radius, 1);
        final double limit = (r + 0.5d) * (r + 0.5d);
        int count = 0;
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                for (int k = -r; k <= r; k++) {
                    if (i * i + j * j + k * k < limit) count++;
                }
            }
        }
        return count;
    }

    /**
     * One ore component's expected count: {@code floor(lattice * oreShare * weight / totalWeight)}. Floor and not round,
     * because the floor is what makes the sum provably stay under {@code lattice} (see the class comment) and because a
     * half diamond is not a product. A component whose expectation is below one block yields nothing at all.
     *
     * @param lattice      {@code N} from {@link #pe$latticeCount}
     * @param weight       this component's {@code MeteorComponent#getWeight()}
     * @param totalWeight  the sum of the weights of every ore component that survives
     * @param fillerChance {@code Meteor#fillerChance}, clamped to 0..100 the way {@code Meteor#clampNumericalValues} does
     */
    static int pe$expectedCount(int lattice, int weight, int totalWeight, float fillerChance) {
        if (lattice <= 0 || weight <= 0 || totalWeight <= 0) return 0;
        final double clamped = Math.min(Math.max(fillerChance, 0.0f), 100.0f);
        final double oreShare = (100.0d - clamped) / 100.0d;
        final double expected = lattice * oreShare * ((double) weight / (double) totalWeight);
        if (expected < 1.0d) return 0;
        return (int) Math.floor(expected);
    }

    /**
     * <b>The parallel count's only real bound: one activation's products must pack into {@code int} counts, and nothing
     * else.</b> There is deliberately no fixed constant any more, and this method is where a reader learns why. A constant
     * of 4096 used to stand in this class, justified as "the bus capacity: 64 slots x 64 items" - and that premise is
     * false in this pack: InfiniStack raises the per-slot stack limit to {@code 1e9}, so 64 slots hold far more than 4096
     * and the constant quietly defeated the product rule ("however many groups the player loaded, one activation eats
     * them all"). Work is not a bound either: counting costs one pass over the bus slots, and that pass reads stack sizes
     * only - it never loops per item - while consuming costs at most one write per slot, so a huge count is cheap.
     *
     * <p>What is left is packing. {@link #pe$batch} multiplies every per-copy product by the parallel count into an
     * {@code int}, so {@code widestPerCopy * parallel} has to stay inside {@link Integer#MAX_VALUE}; hence
     * {@code Integer.MAX_VALUE / widestPerCopy}, computed from the very list the batch is built from. The spectral
     * amplification afterwards may split one row across several {@link ItemStack}s and does so on purpose
     * ({@link PeSpectralOutputs#items}), which is why amplification is never a reason to refuse anything here.</p>
     *
     * @param perCopy one offering's products, as {@link PeStarCrushingBlood#pe$expected} computes them; {@code null} or an
     *                empty list means there is nothing to multiply
     * @return the largest parallel count whose pre-amplification batch cannot wrap an {@code int}
     *         ({@link Integer#MAX_VALUE} when there is no positive product to multiply)
     */
    public static int pe$maxParallel(List<ItemStack> perCopy) {
        long widest = 0L;
        if (perCopy != null) {
            for (int i = 0; i < perCopy.size(); i++) {
                final ItemStack unit = perCopy.get(i);
                if (unit == null || unit.stackSize <= 0) continue;
                if (unit.stackSize > widest) widest = unit.stackSize;
            }
        }
        if (widest <= 0L) return Integer.MAX_VALUE;
        return (int) ((long) Integer.MAX_VALUE / widest);
    }

    /**
     * <b>One activation's parallel count</b>: how many offerings of the same focus one bus pass may consume, i.e. the
     * {@code P} that goes into the spectral order rule.
     *
     * <p>Three things bound it and none of them is optional. {@code available} is what the bus actually holds of this
     * focus (a pass may not invent a unit) - a {@code long}, because one slot may hold {@code 1e9} items under InfiniStack
     * and 64 of them can exceed {@code Integer.MAX_VALUE}, where an {@code int} sum would wrap to a negative count.
     * {@code affordable} is what the caller can pay for: the soul network where a ritual is billed, and
     * {@link Long#MAX_VALUE} on the bus path, which is not billed. {@code cap} is {@link #pe$maxParallel}. The minimum is
     * taken in {@code long} and clamped to {@link Integer#MAX_VALUE} on the way out, so neither an availability near
     * {@code Long.MAX_VALUE} nor a cap of {@code Integer#MAX_VALUE} can overflow into a negative count.</p>
     */
    static int pe$parallel(long available, long affordable, int cap) {
        if (available <= 0L || affordable <= 0L || cap <= 0) return 0;
        final long bounded = Math.min(available, Math.min(affordable, (long) cap));
        return bounded <= 0L ? 0 : (int) Math.min(bounded, (long) Integer.MAX_VALUE);
    }

    /**
     * <b>The batch of one activation: one offering's products, once, multiplied by the parallel count.</b> The product
     * set of a focus is computed once and never per copy - that is what makes the amplified total
     * {@code perCopy * P}, the exact multiple the {@code AMPLIFY_FIRST} order needs to divide out one copy again.
     *
     * <p>The templates in {@code perCopy} are not touched: every entry of the answer is a copy, because the same
     * {@code perCopy} list is what the next activation multiplies again, and a mutated template would pay twice. The
     * clamp is a guard and never fires at {@link #pe$maxParallel}, which is derived from this very list: that is what the
     * derivation buys - {@code widest * parallel <= Integer.MAX_VALUE} holds by construction, so the clamp stays a proof
     * aid rather than a behaviour.</p>
     */
    static ItemStack[] pe$batch(List<ItemStack> perCopy, int parallel) {
        if (perCopy == null || parallel <= 0) return new ItemStack[0];
        int rows = 0;
        for (int i = 0; i < perCopy.size(); i++) {
            final ItemStack unit = perCopy.get(i);
            if (unit != null && unit.stackSize > 0) rows++;
        }
        if (rows == 0) return new ItemStack[0];
        final ItemStack[] batch = new ItemStack[rows];
        int next = 0;
        for (int i = 0; i < perCopy.size(); i++) {
            final ItemStack unit = perCopy.get(i);
            if (unit == null || unit.stackSize <= 0) continue;
            // 只乘拷贝：模板留作"一份祭品的产量"，下一轮激活还要按它重算。
            final ItemStack copy = unit.copy();
            copy.stackSize = (int) Math.min((long) unit.stackSize * (long) parallel, (long) Integer.MAX_VALUE);
            batch[next++] = copy;
        }
        return batch;
    }

    /**
     * <b>What a non-offering stack leaves in its bus slot after one pass-through</b>: the count the output refused, which
     * is the whole stack when it refused everything (that is the ordinary refusal {@code storePartial}'s simulate call
     * answers) and zero when it took all of it.
     *
     * <p>The rule exists in one place because it is a conservation law and not an arithmetic detail - {@code left +
     * min(accepted, before) == before} for every input - and because its two failure modes are both silent: a pass that
     * cleared the slot on a refusal voids the player's item, and an {@code accepted} above {@code before} would let a
     * future edit clear a slot twice. Clamping here means neither is expressible.</p>
     */
    static int pe$passThroughLeft(int before, int accepted) {
        if (before <= 0) return 0;
        return before - Math.max(0, Math.min(accepted, before));
    }

    // ------------------------------------------------------------------ plumbing

    /**
     * The block's base tile entity, which is the identity this module keys on:
     * {@code MetaTileEntity#getBaseMetaTileEntity}.
     */
    private static Object pe$hatchKey(Object hatch) {
        if (!(hatch instanceof MetaTileEntity)) return null;
        return ((MetaTileEntity) hatch).getBaseMetaTileEntity();
    }

    /** The MTE behind either a base tile entity or the MTE itself; {@code null} when it is not one of ours. */
    private static MTEHatchProjectEBase pe$mteOf(Object hatch) {
        try {
            if (hatch instanceof MTEHatchProjectEBase) return (MTEHatchProjectEBase) hatch;
            if (!(hatch instanceof IGregTechTileEntity)) return null;
            final IMetaTileEntity mte = ((IGregTechTileEntity) hatch).getMetaTileEntity();
            return mte instanceof MTEHatchProjectEBase ? (MTEHatchProjectEBase) mte : null;
        } catch (Throwable t) {
            PEDiagnostics.note("PeStarCrushing.pe$mteOf", t);
            return null;
        }
    }

    /**
     * The hatch that serves this stone: the block at {@code (x, y - 1, z)}, accepted only when its MTE is a
     * {@link MTEHatchProjectEBase} whose star crushing row is switched on. Reading it from the world instead of trusting
     * the binding alone is what makes "a foreign block below the stone" a clean non-event:
     * {@code Rituals.checkDirectionOfRitualValid} never inspects that position (none of this ritual's
     * {@code RitualComponent}s sit there), so the structure is valid either way and only the takeover depends on what is
     * actually standing there.
     */
    private static Object pe$hatchUnder(World world, int x, int y, int z) {
        final TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return null;
        final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
        if (!(mte instanceof MTEHatchProjectEBase)) return null;
        return ((MTEHatchProjectEBase) mte).pe$roleEnabled(HatchRole.STAR_CRUSHING_PAN_GALACTIC) ? mte : null;
    }

    /** Whether this tile is a master ritual stone, decided by class name so this file never links the BloodMagic type. */
    private static boolean pe$isMasterStone(TileEntity tile) {
        if (tile == null) return false;
        Class<?> type = tile.getClass();
        while (type != null) {
            if (MASTER_STONE_CLASS.equals(type.getName())) return true;
            type = type.getSuperclass();
        }
        return false;
    }

    /** The stone's world time, or {@code -1} when it has no world (unloaded tile): the clock the decay rule reads. */
    private static long pe$now(Object stone) {
        if (!(stone instanceof TileEntity)) return -1L;
        final World world = ((TileEntity) stone).getWorldObj();
        return world == null ? -1L : world.getTotalWorldTime();
    }

    private static Object pe$stoneKeyLocked(Object hatchKey) {
        final WeakReference<Object> reference = BY_HATCH.get(hatchKey);
        return reference == null ? null : reference.get();
    }

    private static Binding pe$bindingLocked(Object hatchKey) {
        final Object stone = pe$stoneKeyLocked(hatchKey);
        if (stone == null) return null;
        final Binding binding = BY_STONE.get(stone);
        return binding != null && binding.hatch.get() == hatchKey ? binding : null;
    }

    private static void pe$unbind(Object hatchKey) {
        // 摘登记之前先结清这块攒下的光谱产物：登记一没，缓冲就没人过问了。
        PeBloodSpectralBoost.pe$flush(hatchKey);
        synchronized (LOCK) {
            pe$unbindLocked(hatchKey);
        }
    }

    private static void pe$unbindLocked(Object hatchKey) {
        final Object stone = pe$stoneKeyLocked(hatchKey);
        BY_HATCH.remove(hatchKey);
        if (stone == null) return;
        final Binding binding = BY_STONE.get(stone);
        if (binding != null && binding.hatch.get() == hatchKey) BY_STONE.remove(stone);
    }

    private static void pe$dropLocked(Object stone, Binding binding) {
        final Object hatchKey = binding.hatch.get();
        // 租约到期，或者方块已经没了：这条登记之后再也不会被刷新，攒下的光谱产物先结清。
        PeBloodSpectralBoost.pe$flush(hatchKey);
        BY_STONE.remove(stone);
        if (hatchKey != null) BY_HATCH.remove(hatchKey);
    }

    private static boolean pe$queueHolds(List<ItemStack> queue, ItemStack product) {
        for (int i = 0; i < queue.size(); i++) {
            if (pe$sameType(queue.get(i), product)) return true;
        }
        return false;
    }

    /** Type equality as the ME path compares it: item and damage, never the count. */
    private static boolean pe$sameType(ItemStack left, ItemStack right) {
        return left != null && right != null && left.getItem() == right.getItem()
            && left.getItemDamage() == right.getItemDamage();
    }
}
