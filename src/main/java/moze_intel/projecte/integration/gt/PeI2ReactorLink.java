package moze_intel.projecte.integration.gt;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;

import moze_intel.projecte.utils.PELogger;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.items.ItemBreederCell;
import gregtech.api.metatileentity.MetaTileEntity;
import ic2.api.item.ICustomDamageItem;
import ic2.core.block.invslot.InvSlotReactor;
import ic2.core.block.reactor.tileentity.TileEntityNuclearReactorElectric;
import ic2.core.item.reactor.ItemReactorMOX;
import ic2.core.item.reactor.ItemReactorUranium;

/**
 * 三种超级仓室与 IC2 核反应堆之间的唯一桥：仓室侧（{@link #pe$refresh}）按 6 邻面找反应堆并登记，反应堆侧
 * （{@code PeI2ReactorMixin} / {@code PeI2FuelRodMixin}）按方块实体查回同一张登记表。本类不注入任何代码，只被两边调用。
 *
 * <p><b>登记表与清理。</b>键是方块实体实例（{@code TileEntity} 与 {@code IGregTechTileEntity} 都没有覆写
 * equals/hashCode，所以弱键表按恒等比较），两张表都用 {@link WeakHashMap} 且值不持有强引用：反应堆被 GC 时条目自己消失
 * （1.7.10 的区块卸载后是重新反序列化的新实例），不会有静态表把世界钉在内存里。除此之外还有三道显式清理：
 * {@code on == false}（玩家关模块）与找不到反应堆时立刻解绑；换反应堆时把旧的那条摘掉；以及 {@link #REFRESH_TIMEOUT}
 * ——{@code pe$refresh} 每 10 tick 一次，超过 400 tick 没再来过的条目不认（方块被拆后 refresh 不再被调用，这条是它
 * 唯一的清场路径），并在下一次查询时从两张表里摘掉。</p>
 *
 * <p><b>只写服务端。</b>{@link #pe$tick}、{@link #pe$addHeat}、{@link #pe$addOutput} 在 {@code world.isRemote}
 * 时直接返回。客户端保留纯读的两个接口：{@link #pe$sizeBonus} 与 {@link #pe$gaugeHeat} 必须在客户端也算，
 * 否则 {@code GuiNuclearReactor} 画不出扩出来的那一列（{@code GuiNuclearReactor.java:177}）、热量条也还原不了溢出。</p>
 *
 * <p><b>IC2 侧已核对的行号</b>（{@code ic2/core/block/reactor/tileentity/TileEntityNuclearReactorElectric.java}，下称 RTE）：
 * {@code public int heat} :152，{@code public int maxHeat} :157，{@code public float output} :142，
 * {@code gaugeHeatScaled} :134，字节码是 {@code (i * heat) / ((maxHeat / 100) * 85)}（纯 int，{@code maxHeat < 100}
 * 时 {@code maxHeat / 100} 为 0 → 除零）；{@code calculateHeatEffects} :452，字节码 :35-46 是 {@code i2f/i2f/fdiv}，
 * 说明 :457 是真正的浮点比值——**JD-Core 反编译的 .java 把强转丢了，那个文件这两处都不可信**——于是
 * :463/484/491/502 四档副作用（点燃/烧毁、辐射、蒸发、点燃可燃物）在 {@code heat >= 0.4 * maxHeat} 后全都可达，
 * {@code hem} 就是它们的乘数，而 {@code explode()} 在 :460 是它唯一的调用点；{@code processChambers} :543，{@code produceEnergy} :565，
 * {@code getReactorSize} :581，{@code getHeat} :684，{@code setHeat} :689，{@code addHeat} :694，
 * {@code explode} :714（先清槽位、再 setBlockToAir、最后才 new ExplosionIC2，所以只有 HEAD 拦截有效），
 * {@code addOutput} :785（{@code return this.output += energy}，所有燃料棒的发电量都从这里汇入）。</p>
 *
 * <p><b>为什么耐久读的是 IC2 的自定义耐久。</b>{@code ItemReactorUranium extends ItemGradualInt}，
 * {@code ItemGradualInt implements ICustomDamageItem}：真实进度存在 NBT 的 {@code advDmg} 里
 * （{@code ItemGradualInt.java:27-35}），{@code setCustomDamage} 只是把同一份进度映射到原版 damage 上供显示
 * （{@code :42-46}），IC2 自己的耗尽判定读的也是它（{@code ItemReactorUranium.processChamber} 第 88 行
 * {@code getCustomDamage(stack) >= getMaxCustomDamage(stack) - 1}）。所以百分比按 {@code ICustomDamageItem} 算，
 * 只有遇到不走这条通道的燃料棒（实际不存在）才退回原版 {@code getItemDamage/getMaxDamage}。</p>
 */
public final class PeI2ReactorLink {

    /** 模块未生效。 */
    public static final int MODE_NONE = 0;
    /** 核能自控。 */
    public static final int MODE_SELF_CONTROL = 1;
    /** MOX 之梦。 */
    public static final int MODE_HEAT_LOCK = 2;
    /** 声子循环。 */
    public static final int MODE_HEAT_UNBOUNDED = 3;

    /** 红物质模式里 MOX 棒每一次耐久消耗的放行概率，单位百分比。 */
    private static final int PE$MOX_WEAR_PERCENT = 25;
    /** 一次 {@link #pe$refresh} 之后登记还能活多久，单位 tick；refresh 每 10 tick 一次。 */
    private static final long REFRESH_TIMEOUT = 400L;
    /** 停机衰减的一步，单位 tick（1 秒）。 */
    private static final long DECAY_PERIOD = 20L;
    /** {@link #pe$readHeat} 的哨兵：走原版。 */
    private static final int STOCK = Integer.MIN_VALUE;
    /** 原版 {@code i * heat} 在 {@code i = 160} 时于 1340 万左右溢出，这里取一个远低于它的门槛。 */
    private static final int PE$GAUGE_STOCK_LIMIT = 1000000;

    /** 两张表共用一把锁：客户端线程与服务端线程都会进来，跨两把锁的嵌套会产生锁序反转。 */
    private static final Object LOCK = new Object();
    /** 反应堆方块实体 -> 登记。 */
    private static final Map<Object, Binding> BY_REACTOR = new WeakHashMap<Object, Binding>();
    /** 仓室底座方块实体 -> 反应堆（弱引用；反应堆本身是上表的弱键）。 */
    private static final Map<Object, WeakReference<Object>> BY_HATCH =
            new WeakHashMap<Object, WeakReference<Object>>();
    /**
     * 反应堆 -> 上一次为它打过的 {@code (bound, mode, bonus)} 快照；{@link #pe$sizeBonus} 只在快照变化时打一行。
     *
     * <p><b>为什么必须记住上一次。</b>{@code getReactorSize} 在服务端每 tick 被调十几次、客户端渲染时每帧每面都被调
     * 一次，无条件打一行等于把日志变成帧率计。值（{@code String}）不持有键，弱键表，反应堆被回收后条目自己消失，
     * 表的大小跟着世界里的反应堆数量走。与上面两张表共用 {@link #LOCK}：客户端线程与服务端线程都会进来。</p>
     */
    private static final Map<Object, String> BY_REACTOR_SIZE_LOG = new WeakHashMap<Object, String>();
    /** 反应堆 -> 上次尝试惰性认领的 {@code getTotalWorldTime}：同一个 tick 只允许扫一次 6 邻面。 */
    private static final Map<Object, Long> BY_ADOPT = new WeakHashMap<Object, Long>();

    private PeI2ReactorLink() {}

    // ------------------------------------------------------------------ 仓室侧契约

    /**
     * 仓室每 10 tick 调一次。{@code on == false}（玩家关掉模块）等价解绑。
     *
     * <p><b>同一个反应堆只认一个仓室，先到先得。</b>{@link #BY_REACTOR} 以反应堆为键、单值，所以第一个刷到的仓室
     * 成为主人；之后来的仓室若发现主人不是自己，立刻放弃——不覆盖登记、也不写 {@link #BY_HATCH}，于是它自己的
     * {@link #pe$reactorOf} 恒为 {@code null}，面板如实显示"未联动"。不让后来者覆盖，是因为两个仓室各每 10 tick 刷一次，
     * 互相顶掉会让 {@link Binding#mode} 在两种语义之间来回跳，停机状态机、热锁、热量上限全部跟着抖；先到先得只取决于
     * 世界 tick 的先后，结果是确定的。客户端与服务端各自独立仲裁这两张表（两侧互不可见，谁赢可能不同），但两边都只
     * +1 列（见 {@link #pe$sizeBonus}），所以列数不会因为仲裁结果不同而不一致。</p>
     *
     * @param hatch 任一投影式超级仓室的 MTE 实例（{@code MTEHatchProjectEBase}）
     * @param mode 本模块当前生效的模式（{@link #MODE_SELF_CONTROL} 等）
     * @param overclock 超频散热是否打开
     * @param thresholdPercent 停机后热量回落到多少百分比就恢复，夹到 1..99
     * @param on 模块是否打开
     */
    public static void pe$refresh(Object hatch, int mode, boolean overclock, int thresholdPercent, boolean on) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) {
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: hatchKey null");
                return;
            }
            if (!on || mode < MODE_SELF_CONTROL || mode > MODE_HEAT_UNBOUNDED) {
                // 必须打在 unbind 之前：unbind 会把"绑过没有"这条唯一线索一并擦掉。
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: skip on=" + on + " mode=" + mode);
                pe$unbind(hatchKey);
                return;
            }
            final IGregTechTileEntity base = (IGregTechTileEntity) hatchKey;
            final World world = base.getWorld();
            if (world == null) {
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: world null");
                pe$unbind(hatchKey);
                return;
            }
            final TileEntityNuclearReactorElectric reactor =
                    pe$findReactor(world, base.getXCoord(), base.getYCoord(), base.getZCoord());
            if (reactor == null) {
                if (GTHatchConfig.debug()) {
                    if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: no reactor at (" + base.getXCoord() + "," + base.getYCoord()
                            + "," + base.getZCoord() + "); neighbors: "
                            + pe$neighborDump(world, base.getXCoord(), base.getYCoord(), base.getZCoord()));
                }
                pe$unbind(hatchKey);
                return;
            }
            // 换了反应堆：旧的那条必须摘掉，否则它会带着旧模式活到超时。
            final Object previous = pe$reactorKeyOf(hatchKey);
            if (previous != null && previous != reactor) pe$unbind(hatchKey);
            final long now = world.getTotalWorldTime();
            synchronized (LOCK) {
                // 夹阈值、先到先得仲裁、写两张表全在 pe$record 里：惰性认领（pe$adopt）走同一段，两条路径的结果必须一致。
                final Binding before = BY_REACTOR.get(reactor);
                final Binding binding = pe$record(reactor, hatchKey, mode, overclock, thresholdPercent, now);
                // 先到先得：已被别的仓室占住（pe$record 返回 null）就放弃，不覆盖、不写 BY_HATCH，理由见方法注释。
                if (binding == null) return;
                // 换了个对象 = 这次刚绑上（原来没有、原主已被回收、或换了模式）。
                if (binding != before && GTHatchConfig.debug()) {
                    if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: bound hatch=(" + base.getXCoord() + "," + base.getYCoord() + ","
                            + base.getZCoord() + ") reactor=(" + reactor.xCoord + "," + reactor.yCoord + ","
                            + reactor.zCoord + ") mode=" + mode);
                }
            }
        } catch (Throwable t) {
            pe$forget(hatch);
            PEDiagnostics.note("pe.i2reactor.refresh", t);
            if (GTHatchConfig.debug()) {
                if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] refresh: threw " + t.getClass().getName() + ": " + t.getMessage());
            }
        }
    }

    /** 当前绑定的反应堆方块实体，未绑定返回 {@code null}。 */
    public static Object pe$reactorOf(Object hatch) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) return null;
            final Object reactor = pe$reactorKeyOf(hatchKey);
            if (reactor == null) return null;
            final Binding binding = pe$binding(reactor);
            return binding != null && binding.hatch.get() == hatchKey ? reactor : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 暗物质停机状态；其它模式与未绑定恒 {@code false}。 */
    public static boolean pe$isShutdown(Object hatch) {
        try {
            final Binding binding = pe$bindingOf(hatch);
            return binding != null && binding.mode == MODE_SELF_CONTROL && binding.shutdown;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 停机已持续秒数；未停机返回 0。 */
    public static int pe$shutdownSeconds(Object hatch) {
        try {
            final Binding binding = pe$bindingOf(hatch);
            return binding == null || !binding.shutdown ? 0 : binding.shutdownSeconds;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 反应堆当前热量百分比，未绑定返回 -1。 */
    public static int pe$heatPercent(Object hatch) {
        try {
            final Object reactor = pe$reactorOf(hatch);
            if (!(reactor instanceof TileEntityNuclearReactorElectric)) return -1;
            return pe$percent((TileEntityNuclearReactorElectric) reactor);
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 燃料棒这一次耐久消耗是否放行，按当前模式与燃料棒种类掷骰：
     * <ul>
     * <li>{@link #MODE_HEAT_LOCK}（MOX 之梦）：MOX 棒 {@value #PE$MOX_WEAR_PERCENT}%，其余燃料棒 100%。
     * 热量锁在 99% 时 MOX 的发电量已经很高，这四分之一就是它的代价。</li>
     * <li>{@link #MODE_HEAT_UNBOUNDED}（声子循环）：所有燃料棒 50%。</li>
     * <li>其余模式与未绑定：100%，原版行为。</li>
     * </ul>
     *
     * <p>IC2 的耐久扣除每个反应堆周期只发生一次（{@code ItemReactorUranium.processChamber} 第 90-91 行的
     * {@code applyCustomDamage(stack, 1, null)}，只在 {@code heatRun} 那一趟里跑；同一方法第 88 行的耗尽判定不受影响），
     * 所以这个方法的调用频率就是"每周期一次"。</p>
     *
     * <p>骰子用 {@link ThreadLocalRandom}：不碰世界状态、不分配、天然线程安全。只会在服务端的反应堆周期里被调用。</p>
     *
     * @param reactor 反应堆（{@code IReactor}，实际是 {@link TileEntityNuclearReactorElectric}）
     * @param fuelRod 这一次要扣耐久的那根棒（{@code processChamber} 的接收者，铀棒与 MOX 棒跑同一段字节码）
     */
    public static boolean pe$fuelWearAllowed(Object reactor, Object fuelRod) {
        try {
            final Binding binding = pe$binding(reactor);
            if (binding == null) return true;
            if (binding.mode == MODE_HEAT_LOCK) {
                // MOX 之外的棒保持原版 100% 消耗。
                return !(fuelRod instanceof ItemReactorMOX)
                        || ThreadLocalRandom.current().nextInt(100) < PE$MOX_WEAR_PERCENT;
            }
            if (binding.mode == MODE_HEAT_UNBOUNDED) return ThreadLocalRandom.current().nextBoolean();
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.i2reactor.fuelwear", t);
            return true;
        }
    }

    // ------------------------------------------------------------------ 反应堆侧（mixin 用）

    /**
     * {@code getReactorSize()} 的列数加成：这个反应堆上有任何绑定就 +1，与 {@link Binding#mode} 无关——暗物质、红物质、
     * 天界三个模块都扩一列。上限仍由调用点的 {@code Math.min(9, ...)} 负责（{@code PeI2ReactorMixin:56}），这里不管。
     *
     * <p><b>为什么不需要"全场最多只加 1 列"的计数逻辑。</b>{@link #BY_REACTOR} 是以反应堆为键的单值映射，一个反应堆
     * 同时只可能存在一条登记（{@link #pe$refresh} 的先到先得仲裁保证了这一点），所以这里的返回值天然被夹在 0/1，
     * 三个仓室贴在同一个反应堆上也不会变成 +3。</p>
     */
    public static int pe$sizeBonus(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            final int bonus = binding != null ? 1 : 0;
            if (GTHatchConfig.debug()) pe$logSizeBonus(reactor, binding, bonus);
            return bonus;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * {@link #pe$sizeBonus} 的诊断行：只在 {@code (bound, mode, bonus)} 变化时打一行，相同则静默。
     *
     * <p>稳态零输出是这条日志能留下的前提（调用频率见 {@link #BY_REACTOR_SIZE_LOG}）。先比后打：比较在 {@link #LOCK}
     * 里做，打印挪到锁外——日志的 IO 不该占着这把客户端与服务端共用的锁。绑定被摘掉时 {@code (bound, mode)} 从
     * 有到无，快照照样变化，所以解绑也一定会留一行。</p>
     */
    private static void pe$logSizeBonus(Object reactor, Binding binding, int bonus) {
        final String snapshot = (binding == null ? "-" : String.valueOf(binding.mode)) + '/' + bonus;
        synchronized (LOCK) {
            if (snapshot.equals(BY_REACTOR_SIZE_LOG.put(reactor, snapshot))) return;
        }
        if (GTHatchConfig.debug()) PELogger.logWarn("[PEI2] sizeBonus: reactor=" + pe$className(reactor) + " side=" + pe$sideOf(reactor)
                + " bound=" + (binding != null) + " mode=" + (binding == null ? "-" : String.valueOf(binding.mode))
                + " bonus=" + bonus);
    }

    /** {@code explode()} 是否整段取消：任何绑定都取消，并把暗物质的停机状态踢起来。 */
    public static boolean pe$blockExplosion(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return false;
            if (binding.mode == MODE_SELF_CONTROL) pe$trip(binding);
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.i2reactor.explode", t);
            return false;
        }
    }

    /**
     * {@code calculateHeatEffects()} 是否整段取消——只有天界模式取消，一次压掉爆炸与四档副作用。
     *
     * <p>三档策略（{@code power = (float) heat / (float) maxHeat}，见本类顶部关于 i2f/fdiv 的核对）：
     * 天界的热量可以远超 maxHeat，{@code power} 经常 >= 1，四档副作用与爆炸都必须压掉，所以返回 {@code true} 让整个
     * 方法跳过（不靠 {@code setHeatEffectModifier(0)}：{@code nextFloat() <= 0} 仍有 1/2^24 的概率命中，不是严格零）。
     * 红物质把热量锁在 99%，{@code power = 0.99} 会稳定命中四档——这是用户要的行为，不能压制；暗物质也不改副作用
     * 行为。这两个模式的爆炸由 {@code explode()} 的 HEAD 兜底，{@code power < 1} 时本来也不会走到 :460。</p>
     */
    public static boolean pe$suppressHeatEffects(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return false;
            return binding.mode == MODE_HEAT_UNBOUNDED;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.i2reactor.heateffects", t);
            return false;
        }
    }

    /** {@code processChambers()} 是否整段取消：停机期间不烧燃料、不产热、不发电。 */
    public static boolean pe$haltProcessing(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            return binding != null && binding.shutdown;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code produceEnergy()} 是否强制 false：停机期间无视红石。 */
    public static boolean pe$haltEnergy(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            return binding != null && binding.shutdown;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code getHeat()} 的替代返回值；{@code Integer.MIN_VALUE} 表示走原版。 */
    public static int pe$readHeat(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return STOCK;
            return binding.overclock ? 0 : ((TileEntityNuclearReactorElectric) reactor).heat;
        } catch (Throwable t) {
            return STOCK;
        }
    }

    /** {@code setHeat(int)} 是否整段否决：这些模式下热量只由 {@link #pe$tick} 写。 */
    public static boolean pe$vetoHeatWrite(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return false;
            return binding.overclock || binding.shutdown || binding.mode == MODE_HEAT_LOCK;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code addHeat(int)} 的替代返回值；{@code null} 表示走原版。 */
    public static Integer pe$addHeat(Object reactor, int amount) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return null;
            final TileEntityNuclearReactorElectric rte = (TileEntityNuclearReactorElectric) reactor;
            if (binding.overclock) {
                rte.heat = 0;
                return Integer.valueOf(0);
            }
            if (binding.shutdown) return Integer.valueOf(rte.heat);
            if (binding.mode == MODE_HEAT_LOCK) {
                rte.heat = pe$lockedHeat(rte);
                return Integer.valueOf(rte.heat);
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * {@code addOutput(float)} 的替代返回值；{@code null} 表示走原版。优先级：停机丢弃 &gt; 超频散热缩放 &gt; 模式指数。
     * <ul>
     * <li>停机：丢弃（返回当前 {@code output}）。</li>
     * <li>超频散热（{@link Binding#overclock}）：按燃料棒剩余耐久均值缩放后在这里自行累加，指数不参与。</li>
     * <li>{@link #MODE_HEAT_LOCK}：{@code E -&gt; E^1.04}（热量锁在 99%，MOX 的 E = 4*0.99 + 1 = 4.96）。</li>
     * <li>{@link #MODE_HEAT_UNBOUNDED}：{@code E -&gt; E^1.07}。两个指数互斥——一个反应堆只有一个仓室生效，不叠加。</li>
     * </ul>
     *
     * <p><b>{@code E <= 1} 一律走原版。</b>铀棒恒为 {@code addOutput(1.0F)}（{@code ItemReactorUranium}），1 的任何次幂都是 1，
     * 而 {@code Math.pow} 会把它带成 1.0000001 这样的浮点噪声；只有 {@code ItemReactorMOX}
     * （{@code 4.0F * heat / maxHeat + 1.0F}）能超过 1。返回的就是新的 {@code output}。</p>
     */
    public static Float pe$addOutput(Object reactor, float energy) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return null;
            final TileEntityNuclearReactorElectric rte = (TileEntityNuclearReactorElectric) reactor;
            if (binding.shutdown) return Float.valueOf(rte.output);
            if (binding.overclock) {
                final World world = rte.getWorld();
                final float factor = pe$fuelFactor(binding, rte, world == null ? 0L : world.getTotalWorldTime());
                rte.output += energy * factor;
                return Float.valueOf(rte.output);
            }
            final double exponent = pe$outputExponent(binding.mode);
            if (exponent <= 0.0D || energy <= 1.0F) return null;
            rte.output += (float) Math.pow(energy, exponent);
            return Float.valueOf(rte.output);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.i2reactor.output", t);
            return null;
        }
    }

    /** 发电量指数：红物质 1.04、天界 1.07；其余模式 0（不接管，走原版）。 */
    private static double pe$outputExponent(int mode) {
        if (mode == MODE_HEAT_LOCK) return 1.04D;
        if (mode == MODE_HEAT_UNBOUNDED) return 1.07D;
        return 0.0D;
    }

    /**
     * {@code gaugeHeatScaled(int)} 的替代返回值；{@code null} 表示走原版。原版字节码是
     * {@code (i * heat) / ((maxHeat / 100) * 85)}：{@code i = 160}、{@code heat = 100000000} 时 {@code i * heat} 是
     * 1.6e10，早于任何除法就溢出 int；{@code maxHeat < 100} 时 {@code maxHeat / 100 == 0}，除法抛
     * {@link ArithmeticException}（客户端 GUI 直接调用）。这里严格按同一个式子用 long 重算，只把"除数为 0"兜成 0。
     *
     * <p><b>算之前先把热量夹到 maxHeat。</b>天界的热量可以远超 maxHeat，而 GUI 把这个返回值当条形长度用
     * （{@code GuiNuclearReactor.java:186-189}：起点 {@code 26 + 160 - i2}、宽度 {@code i2}，同一段连画 7 次），
     * 不夹的话 1e8 会返回 188 万像素、整屏花掉。夹的是热量而不是返回值：原版 {@code heat == maxHeat}、{@code scale = 160}
     * 时返回 188（本来就略超 160 的轨道），所以"满热"与"超满热"渲染得完全一样，{@code heat < maxHeat} 时与未改动前
     * 逐像素相同——夹到 {@code scale} 反而会把 188 改成 160、改掉满热外观。热量数值本身仍由 IC2 的文本显示，这里只管条形。
     */
    public static Integer pe$gaugeHeat(Object reactor, int scale) {
        try {
            if (!(reactor instanceof TileEntityNuclearReactorElectric)) return null;
            final TileEntityNuclearReactorElectric rte = (TileEntityNuclearReactorElectric) reactor;
            // 未绑定时也接：热量高到能让 i * heat 溢出 int 的任何一个反应堆（原版最大 maxHeat 22000，再高早就炸了）
            // 都交给 long 版公式，于是这条修正不依赖"客户端也调过 pe$refresh"，也不依赖绑定表已经建好。
            if (pe$bindingOrAdopt(reactor) == null && rte.heat <= PE$GAUGE_STOCK_LIMIT) return null;
            final long divisor = ((long) rte.maxHeat / 100L) * 85L;
            if (divisor == 0L) return Integer.valueOf(0);
            final long heat = Math.min((long) rte.heat, (long) Math.max(1, rte.maxHeat));
            final long scaled = (long) scale * heat / divisor;
            if (scaled <= 0L) return Integer.valueOf(0);
            return Integer.valueOf(scaled > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) scaled);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 每 tick 一次的模式执行器：{@code updateEntityServer} 的 RETURN 注入点。 */
    public static void pe$tick(Object reactor) {
        try {
            final Binding binding = pe$bindingOrAdopt(reactor);
            if (binding == null) return;
            final TileEntityNuclearReactorElectric rte = (TileEntityNuclearReactorElectric) reactor;
            final World world = rte.getWorld();
            if (world == null || world.isRemote) return;
            final long now = world.getTotalWorldTime();
            if (binding.overclock) {
                // 超频散热：热量恒 0，主模式自然不生效，停机状态随之作废。
                rte.heat = 0;
                binding.shutdown = false;
                binding.shutdownSeconds = 0;
                return;
            }
            if (binding.mode == MODE_SELF_CONTROL) {
                pe$selfControlTick(binding, rte, now);
            } else if (binding.mode == MODE_HEAT_LOCK) {
                rte.heat = pe$lockedHeat(rte);
            } else if (binding.mode == MODE_HEAT_UNBOUNDED) {
                // 上限按当前 maxHeat 现算：散热板会把 maxHeat 从 10000 改到 22000 等值。
                final int cap = pe$heatCap(rte);
                if (rte.heat > cap) rte.heat = cap;
                pe$breedTick(binding, rte, now);
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.i2reactor.tick", t);
        }
    }

    // ------------------------------------------------------------------ 内部

    /**
     * 暗物质主模式的每 tick 状态机：热量到顶就进入停机，之后每秒一步
     * {@code heat = heat * (1 - t/100)}（t 从 1 起每秒 +1，t >= 100 时归零），降到 threshold% 就复位。
     *
     * <p>停机期间 {@code processChambers} 被拦，RTE 在每个周期的开头把 {@code maxHeat} 写成 10000 那一步也就没跑，
     * 所以这里读到的 {@code maxHeat} 可能是"没装散热板"的值——方向是保守的（阈值更低、恢复更晚），不会提前恢复。</p>
     */
    private static void pe$selfControlTick(Binding binding, TileEntityNuclearReactorElectric rte, long now) {
        if (!binding.shutdown) {
            if (rte.maxHeat > 0 && rte.heat < rte.maxHeat) return;
            pe$trip(binding);
            binding.nextDecay = now + DECAY_PERIOD;
            return;
        }
        if (now >= binding.nextDecay) {
            final int step = binding.shutdownSeconds + 1;
            binding.shutdownSeconds = step;
            binding.nextDecay = now + DECAY_PERIOD;
            if (step >= 100) {
                rte.heat = 0;
            } else {
                rte.heat = (int) (rte.heat * (100.0D - step) / 100.0D);
            }
            if (rte.heat < 0) rte.heat = 0;
        }
        final int exitAt = (int) ((long) Math.max(0, rte.maxHeat) * Math.max(1, binding.threshold) / 100L);
        if (rte.heat <= exitAt) {
            binding.shutdown = false;
            binding.shutdownSeconds = 0;
            binding.nextDecay = 0L;
        }
    }

    /**
     * 进入停机。已经是停机就什么都不做：{@link #pe$suppressHeatEffects} 每个周期都会调到这里（{@code calculateHeatEffects}
     * 每 20 tick 跑一次），重置秒数会让衰减永远停在 t = 1，停机就再也走不完了。
     */
    private static void pe$trip(Binding binding) {
        if (binding.shutdown) return;
        binding.shutdown = true;
        binding.shutdownSeconds = 0;
        binding.nextDecay = 0L;
    }

    private static int pe$lockedHeat(TileEntityNuclearReactorElectric rte) {
        final long max = Math.max(1, rte.maxHeat);
        return (int) (max * 99L / 100L);
    }

    /**
     * 天界模式的热量上限：当前 {@code maxHeat} 的 10007%，即 {@code maxHeat * 10007 / 100}。
     *
     * <p><b>每次现算，不缓存。</b>{@code maxHeat} 会被散热板改（{@code processChambers} 每个周期按散热板数量重写一次），
     * 缓存下来就会拿旧上限去压热量。{@code maxHeat} 为 0 时上限 0；超过 {@code int} 时夹到 {@link Integer#MAX_VALUE}。</p>
     */
    private static int pe$heatCap(TileEntityNuclearReactorElectric rte) {
        final long cap = (long) Math.max(0, rte.maxHeat) * 10007L / 100L;
        return cap > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) cap;
    }

    /**
     * 天界模式的增殖抽热：每 {@link #DECAY_PERIOD} tick 一次，用一 tick 的时间把反应堆热量按 1:1 灌进增殖组件的进度。
     *
     * <p><b>为什么先把进度推到 {@code getMaxDamage()} 再调 {@code acceptUraniumPulse}。</b>GT 的
     * {@code ItemBreederCell.acceptUraniumPulse} 在 {@code heatrun} 为 true 时先算 {@code myLevel = getNewDamage()}，
     * 一旦 {@code myLevel >= getMaxDamage()} 就走 {@code reactor.setItemAt(x, y, mProduct.copy())}——进度填满之后，
     * GT 自己那段代码就完成了"荧石棒 -&gt; 枯竭荧石棒"（锂棒同理）的替换，不用碰 protected 的 {@code mProduct}，
     * 更不用反射。没填满时只把进度写回。</p>
     *
     * <p>热量先扣再判定：{@code rte.heat <= 0} 立刻停下，热量的消耗量恒等于写回的进度量，不会出现负热量。</p>
     */
    private static void pe$breedTick(Binding binding, TileEntityNuclearReactorElectric rte, long now) {
        if (now < binding.nextBreed) return;
        binding.nextBreed = now + DECAY_PERIOD;
        final InvSlotReactor slots = rte.reactorSlot;
        if (slots == null) return;
        final int cols = Math.min(9, (int) rte.getReactorSize());
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < 6; y++) {
                if (rte.heat <= 0) return;
                final ItemStack stack = slots.get(x, y);
                if (stack == null || !(stack.getItem() instanceof ItemBreederCell)) continue;
                final int max = stack.getMaxDamage();
                final int dmg = stack.getItemDamage();
                // max 为 0 说明这不是一次"有进度"的增殖组件，跳过而不是把 0 当上限。
                if (max <= 0 || dmg >= max) continue;
                final int draw = Math.min(max - dmg, rte.heat);
                if (draw <= 0) continue;
                rte.heat -= draw;
                final int next = dmg + draw;
                if (next >= max) {
                    stack.setItemDamage(max);
                    ((ItemBreederCell) stack.getItem()).acceptUraniumPulse(rte, stack, stack, x, y, x, y, true);
                } else {
                    stack.setItemDamage(next);
                }
            }
        }
    }

    /**
     * 这一次 {@code World.setBlock} 的目标坐标上是不是本模组三大仓室之一——给 {@code PeI2ReactorMixin} 的
     * {@code @Redirect} 用。
     *
     * <p>IC2 的 {@code calculateHeatEffects} 在 {@code heat >= 0.85 * maxHeat} 时会随机挑半径 2 内的一个坐标，
     * 那里的方块材质若是 rock/iron/anvil/sand/tnt 就被 {@code Blocks.flowing_lava} 覆盖。三大仓室的材质是铁，必中，
     * 而岩浆会把仓室连同里面的 ME 网络一起烧掉。这里只回答"坐标上是三仓室之一"，与要放的方块无关——岩浆判定留在 mixin
     * 里，于是同一个描述符上的另外三处 {@code Blocks.fire} 完全不受影响。</p>
     *
     * <p>任何异常返回 {@code false}：宁可变岩浆也不要崩。</p>
     */
    public static boolean pe$protectedBlock(World world, int x, int y, int z) {
        try {
            if (world == null) return false;
            final TileEntity tile = world.getTileEntity(x, y, z);
            if (!(tile instanceof IGregTechTileEntity)) return false;
            final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            if (!(mte instanceof MTEHatchProjectEBase)) return false;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) mte;
            return hatch.pe$supportsRole(HatchRole.SELF_CONTROL_REACTOR)
                    || hatch.pe$supportsRole(HatchRole.MOX_REACTOR_DREAM)
                    || hatch.pe$supportsRole(HatchRole.PHONON_CIRCULATION);
        } catch (Throwable t) {
            return false;
        }
    }

    private static int pe$percent(TileEntityNuclearReactorElectric rte) {
        if (rte.maxHeat <= 0) return -1;
        final long percent = (long) rte.heat * 100L / rte.maxHeat;
        return percent > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) percent;
    }

    /** 反应堆里所有燃料棒剩余耐久百分比的平均值；没有燃料棒时 1.0。按 tick 记忆，一圈最多扫一次 54 个槽位。 */
    private static float pe$fuelFactor(Binding binding, TileEntityNuclearReactorElectric rte, long now) {
        if (binding.fuelTick == now) return binding.fuelFactor;
        float sum = 0.0F;
        int rods = 0;
        final int slots = rte.reactorSlot == null ? 0 : rte.reactorSlot.size();
        for (int i = 0; i < slots; i++) {
            final ItemStack stack = rte.reactorSlot.get(i);
            if (stack == null || !(stack.getItem() instanceof ItemReactorUranium)) continue;
            rods++;
            sum += pe$remaining(stack);
        }
        binding.fuelTick = now;
        binding.fuelFactor = rods == 0 ? 1.0F : sum / rods;
        return binding.fuelFactor;
    }

    private static float pe$remaining(ItemStack stack) {
        final Object item = stack.getItem();
        if (item instanceof ICustomDamageItem) {
            final ICustomDamageItem custom = (ICustomDamageItem) item;
            final int max = custom.getMaxCustomDamage(stack);
            if (max <= 0) return 1.0F;
            return pe$ratio(max - custom.getCustomDamage(stack), max);
        }
        final int max = stack.getMaxDamage();
        if (max <= 0) return 1.0F;
        return pe$ratio(max - stack.getItemDamage(), max);
    }

    private static float pe$ratio(int left, int max) {
        final float ratio = left / (float) max;
        return ratio < 0.0F ? 0.0F : (ratio > 1.0F ? 1.0F : ratio);
    }

    /** 6 邻面里找反应堆方块实体。先 {@code blockExists} 再取 tile：不强制加载区块。 */
    private static TileEntityNuclearReactorElectric pe$findReactor(World world, int x, int y, int z) {
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            final int nx = x + direction.offsetX;
            final int ny = y + direction.offsetY;
            final int nz = z + direction.offsetZ;
            if (!world.blockExists(nx, ny, nz)) continue;
            final TileEntity tile = world.getTileEntity(nx, ny, nz);
            if (tile instanceof TileEntityNuclearReactorElectric) return (TileEntityNuclearReactorElectric) tile;
        }
        return null;
    }

    /**
     * 诊断用：6 邻面各自是什么方块实体。{@code null} 表示那里没有方块实体，{@code unloaded} 表示那个坐标所在区块没加载
     * （{@link #pe$findReactor} 同样会跳过它，所以这是"找不到反应堆"的一种独立成因，不能和"那里是空气"混在一起读），
     * {@code err} 表示取的时候抛了。只用 {@code offsetX/offsetY/offsetZ} 判面名，不依赖 {@link ForgeDirection} 的
     * 枚举名。只在 {@code GTHatchConfig.debug()} 打开时被调用。
     */
    private static String pe$neighborDump(World world, int x, int y, int z) {
        final StringBuilder out = new StringBuilder();
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            if (out.length() > 0) out.append(' ');
            out.append(pe$faceLabel(direction)).append('=');
            final int nx = x + direction.offsetX;
            final int ny = y + direction.offsetY;
            final int nz = z + direction.offsetZ;
            try {
                // 先 blockExists 再取 tile：和 pe$findReactor 同一套语义，也避免这条诊断自己把区块加载起来。
                if (!world.blockExists(nx, ny, nz)) {
                    out.append("unloaded");
                    continue;
                }
                final TileEntity tile = world.getTileEntity(nx, ny, nz);
                out.append(tile == null ? "null" : tile.getClass().getName());
            } catch (Throwable t) {
                out.append("err");
            }
        }
        return out.toString();
    }

    /** 面的日志名：1.7.10 的 {@link ForgeDirection} 面名取值不跨版本一致，这里只按偏移判。 */
    private static String pe$faceLabel(ForgeDirection direction) {
        if (direction.offsetY < 0) return "DOWN";
        if (direction.offsetY > 0) return "UP";
        if (direction.offsetZ < 0) return "NORTH";
        if (direction.offsetZ > 0) return "SOUTH";
        if (direction.offsetX < 0) return "WEST";
        return "EAST";
    }

    /** 类名，{@code null} 安全；给诊断行用。 */
    private static String pe$className(Object value) {
        return value == null ? "null" : value.getClass().getName();
    }

    /** {@code client} / {@code server} / {@code ?}（没有世界）；给诊断行区分同一方法在两侧的不同结果。 */
    private static String pe$sideOf(Object value) {
        // 只用本类已经在别处调用过的 IC2 访问器：{@code TileEntity} 的 worldObj 在 Forge 1.7.10 里是 protected。
        if (!(value instanceof TileEntityNuclearReactorElectric)) return "?";
        final World world = ((TileEntityNuclearReactorElectric) value).getWorld();
        return world == null ? "?" : (world.isRemote ? "client" : "server");
    }

    /** 登记表的身份键：仓室的底座方块实体（{@code IGregTechTileEntity} 同样没有覆写 equals/hashCode）。 */
    private static Object pe$hatchKey(Object hatch) {
        if (!(hatch instanceof MetaTileEntity)) return null;
        return ((MetaTileEntity) hatch).getBaseMetaTileEntity();
    }

    /**
     * 活的登记，或 {@code null}；失效条目在这里顺手清掉。两道网，先判主人在不在、再判租约过没过期。
     *
     * <p><b>存在性先判。</b>租约本身有 {@link #REFRESH_TIMEOUT} 那么长，而拆仓室只是让 {@link #pe$refresh} 不再续租，
     * 租约还挂着——只判租约就等于"方块拆了还继续生效最长 400 tick（20 秒）"，用户实机复现过。所以先看
     * {@link Binding#hatch}：主人已被回收（弱引用取不到）或方块实体已失效（拆块/被替换时 {@code invalidate()} 置位）
     * 就立刻摘表，不等租约。</p>
     *
     * <p><b>租约后判。</b>主人还在但长期不刷新（区块卸载、仓室 tick 不到）仍然过期，这条原样保留。</p>
     *
     * <p>摘表一律在 {@link #LOCK} 内，动作与原过期分支逐字一致；判定只用纯字段读（弱引用 {@code get()}、
     * {@code isInvalid()}），不做世界访问、不阻塞。判定自身抛异常时按"主人还在"处理，交给租约网——宁可按旧行为慢
     * 一拍，也不把一条正常绑定误摘。</p>
     */
    private static Binding pe$binding(Object reactor) {
        if (!(reactor instanceof TileEntityNuclearReactorElectric)) return null;
        final World world = ((TileEntityNuclearReactorElectric) reactor).getWorld();
        synchronized (LOCK) {
            final Binding binding = BY_REACTOR.get(reactor);
            if (binding == null) return null;
            final Object hatchKey = binding.hatch.get();
            if (hatchKey == null || pe$hatchGone(hatchKey)) {
                BY_REACTOR.remove(reactor);
                if (hatchKey != null) BY_HATCH.remove(hatchKey);
                return null;
            }
            if (world != null) {
                final long age = world.getTotalWorldTime() - binding.lastRefresh;
                if (age > REFRESH_TIMEOUT || -age > REFRESH_TIMEOUT) {
                    BY_REACTOR.remove(reactor);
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
     * gate 侧的取登记入口：{@link #pe$binding} 查不到就地按邻接关系认领一次（{@link #pe$adopt}）。
     *
     * <p><b>为什么 gate 不能只查表。</b>登记表由仓室的 {@link #pe$refresh} 每 10 tick 建一次，而反应堆在存档里已经
     * 接近熔毁时，载入后的第一个 tick 就能走到 {@code explode()}——那早于仓室第一次 refresh，也不受任何 tick 顺序保证。
     * 只查表等于"保护取决于谁先 tick"，用户实机已复现两次。改成查不到时按几何关系认领，保护只取决于"邻面有没有携带
     * 并开启反应堆角色的仓室"，与 tick 顺序无关。</p>
     *
     * <p><b>节流。</b>gate 每 tick 被调十几次，6 邻面不能每次都扫，所以 {@link #BY_ADOPT} 记下这个反应堆本次尝试的
     * {@code getTotalWorldTime}，同一个 tick 再进来直接返回表里现在的内容（通常仍是 {@code null}）。认领成功后表里已有
     * 登记，后续调用在 {@link #pe$binding} 就返回了，根本走不到这里。</p>
     *
     * <p>异常一律吞成 {@code null}：调用点在 mixin 里，不能抛出去。</p>
     */
    private static Binding pe$bindingOrAdopt(Object reactor) {
        try {
            final Binding bound = pe$binding(reactor);
            if (bound != null) return bound;
            if (!(reactor instanceof TileEntityNuclearReactorElectric)) return null;
            final TileEntityNuclearReactorElectric rte = (TileEntityNuclearReactorElectric) reactor;
            final World world = rte.getWorld();
            if (world == null) return null;
            final long now = world.getTotalWorldTime();
            synchronized (LOCK) {
                final Long attempted = BY_ADOPT.get(reactor);
                if (attempted != null && attempted.longValue() == now) return BY_REACTOR.get(reactor);
                BY_ADOPT.put(reactor, Long.valueOf(now));
            }
            return pe$adopt(rte, world, now);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 6 邻面里找第一个"携带且开启了反应堆角色"的仓室，按 {@link #pe$record} 的规则把它登记成这个反应堆的主人并返回；
     * 一个合格的都没有就 {@code null}（＝gate 照原版走）。
     *
     * <p>{@link MTEHatchProjectEBase#pe$reactorMode()} 已经把"本方块携带哪个角色 + 该角色是否开启 + 总开关"全判完，
     * {@link #MODE_NONE} 就是"这个方块不该接管"，所以这里不再自己拼模式。overclock 与 threshold 属于仓室，用它的公开
     * getter 读——默认 0 会得出"热量锁在 0 / 停机永远不恢复"这种谁都没配过的语义。</p>
     */
    private static Binding pe$adopt(TileEntityNuclearReactorElectric rte, World world, long now) {
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            final int nx = rte.xCoord + direction.offsetX;
            final int ny = rte.yCoord + direction.offsetY;
            final int nz = rte.zCoord + direction.offsetZ;
            // 与 pe$findReactor 同一套语义：先 blockExists，不靠这条路径把区块加载起来。
            if (!world.blockExists(nx, ny, nz)) continue;
            final TileEntity tile = world.getTileEntity(nx, ny, nz);
            if (!(tile instanceof IGregTechTileEntity)) continue;
            final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            if (!(mte instanceof MTEHatchProjectEBase)) continue;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) mte;
            final int mode = hatch.pe$reactorMode();
            if (mode <= MODE_NONE || mode > MODE_HEAT_UNBOUNDED) continue;
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey == null) continue;
            synchronized (LOCK) {
                final Binding adopted = pe$record(rte, hatchKey, mode, hatch.pe$reactorOverclock(),
                        hatch.pe$reactorThresholdPercent(), now);
                // 仲裁失败说明这一瞬间已有别的主人在表里：把它交出去，gate 只关心"有没有模式在生效"。
                return adopted != null ? adopted : BY_REACTOR.get(rte);
            }
        }
        return null;
    }

    /**
     * 建立或刷新一条登记——{@link #pe$refresh} 与惰性认领（{@link #pe$adopt}）共用这一段。
     *
     * <p><b>先到先得。</b>已被别的仓室占住就返回 {@code null}，调用者放弃：不覆盖登记、也不写 {@link #BY_HATCH}，
     * 于是后来者的 {@link #pe$reactorOf} 恒为 {@code null}，面板如实显示"未联动"。不让后来者覆盖，是因为两个仓室各每
     * 10 tick 刷一次，互相顶掉会让 {@link Binding#mode} 在两种语义之间来回跳。</p>
     *
     * <p><b>阈值夹到 1..99。</b>上界 99：100% 等于"停机后立刻恢复"，而恢复的下一 tick 热量仍在 maxHeat 上，会变成每
     * tick 一次的进停机/退停机振荡。</p>
     *
     * <p><b>换模式就新开一条。</b>停机秒数属于上一套语义，不能带过来；{@code owner == null} 说明原主已被回收，
     * 直接接管。</p>
     *
     * <p>调用者必须已持 {@link #LOCK}（{@code synchronized} 可重入，认领路径可能从已持锁的调用点进来）。</p>
     */
    private static Binding pe$record(Object reactor, Object hatchKey, int mode, boolean overclock,
            int thresholdPercent, long now) {
        final Binding existing = BY_REACTOR.get(reactor);
        final Object owner = existing == null ? null : existing.hatch.get();
        if (owner != null && owner != hatchKey) return null;
        final Binding binding = existing == null || owner == null || existing.mode != mode
                ? new Binding(hatchKey, mode) : existing;
        binding.overclock = overclock;
        binding.threshold = thresholdPercent < 1 ? 1 : (thresholdPercent > 99 ? 99 : thresholdPercent);
        binding.lastRefresh = now;
        BY_REACTOR.put(reactor, binding);
        BY_HATCH.put(hatchKey, new WeakReference<Object>(reactor));
        return binding;
    }

    /** 仓室当前的登记；键对不上（已被别的仓室顶掉）也算未绑定。 */
    private static Binding pe$bindingOf(Object hatch) {
        final Object hatchKey = pe$hatchKey(hatch);
        if (hatchKey == null) return null;
        final Object reactor = pe$reactorKeyOf(hatchKey);
        if (reactor == null) return null;
        final Binding binding = pe$binding(reactor);
        return binding != null && binding.hatch.get() == hatchKey ? binding : null;
    }

    /** 仓室手上记的反应堆，不判活。 */
    private static Object pe$reactorKeyOf(Object hatchKey) {
        synchronized (LOCK) {
            final WeakReference<Object> ref = BY_HATCH.get(hatchKey);
            return ref == null ? null : ref.get();
        }
    }

    private static void pe$unbind(Object hatchKey) {
        synchronized (LOCK) {
            final WeakReference<Object> ref = BY_HATCH.remove(hatchKey);
            if (ref == null) return;
            final Object reactor = ref.get();
            if (reactor == null) return;
            final Binding binding = BY_REACTOR.get(reactor);
            if (binding != null && binding.hatch.get() == hatchKey) BY_REACTOR.remove(reactor);
        }
    }

    private static void pe$forget(Object hatch) {
        try {
            final Object hatchKey = pe$hatchKey(hatch);
            if (hatchKey != null) pe$unbind(hatchKey);
        } catch (Throwable ignored) {
            // 调用点已经在 catch 里，这里不能再抛。
        }
    }

    /** 一次登记。可变字段只在 {@link #LOCK} 之外被单线程读写（服务端线程），读侧容忍瞬时旧值。 */
    private static final class Binding {

        final WeakReference<Object> hatch;
        final int mode;
        boolean overclock;
        int threshold = 30;
        long lastRefresh;
        boolean shutdown;
        int shutdownSeconds;
        long nextDecay;
        /** 下一次增殖抽热的时刻（{@code getTotalWorldTime}）；0 表示还没跑过。 */
        long nextBreed;
        long fuelTick = Long.MIN_VALUE;
        float fuelFactor = 1.0F;

        Binding(Object hatchKey, int mode) {
            this.hatch = new WeakReference<Object>(hatchKey);
            this.mode = mode;
        }
    }
}
