package moze_intel.projecte.integration.gt;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.apache.commons.lang3.tuple.Pair;

import gregtech.api.objects.GTUOFluid;
import gregtech.common.UndergroundOil;

/**
 * <b>角色 63 的机制层：地脉保护单元 / 压射反应仓 / 龙脉分析仪，三个档位共用这一份代码。</b>
 *
 * <p><b>它管的对象是 GT 的"地下油田"（虚拟油田）。</b>GTNH 的油田不是方块，是一张按区块保存的表：
 * {@code gregtech.common.UndergroundOil} 里的 {@code ChunkData}，键是区块坐标，值是这一格的流体种类与存量。
 * 两个事实决定了这里的全部范围数学：</p>
 * <ul>
 * <li><b>一个大区域 = 8x8 区块。</b>{@code UndergroundOil.getPristineAmount} 的随机种子是
 * {@code seed + dim*2 + (chunkX >> 3) + 8267*(chunkZ >> 3)}，也就是说同一个 {@code (chunkX>>3, chunkZ>>3)} 里的
 * 64 个区块由同一次抽取决定种类，再由 {@code 0.75 + rand/2} 各自浮动 ±25%。用户的六张 8x8 图（11L-19L、28L-45L、
 * 7L-12L、238L-390L、68L-113L、4L-6L）正是这个分布。</li>
 * <li><b>"理论上限"取该流体配置里的最大值，不是这一格自己的生成量。</b>用户的口径是一个示数 17 的区块应当能被一路抬到该
 * 流体的示数上限（再乘档位倍数）：配置的 {@code MaxAmount} 就是"示数"，单格存量是示数 × 5000，区块最多的 1.25 倍来自
 * {@code getPristineAmount} 的 {@code 0.75 + rand/2}。换算见 {@link #pe$capFor(int, int)}。</li>
 * </ul>
 *
 * <p><b>三个档位（数值由方块回答，见 {@code MTEHatchProjectEBase#pe$oilFieldTier()}）：</b></p>
 * <table>
 * <tr><th>档</th><th>作用范围</th><th>提升</th><th>上限</th><th>耗材</th></tr>
 * <tr><td>0 暗物质</td><td>本区块（1 格）</td><td>当前值 +5%</td><td>1x 流体上限</td><td>每 30 s 1 暗物质</td></tr>
 * <tr><td>1 红物质</td><td>所在大区域（8x8 = 64 格）</td><td>当前值 +10%</td><td>3x 流体上限</td><td>每 30 s 1 红物质</td></tr>
 * <tr><td>2 天界</td><td><b>以所在大区域为中心的 5x5 个大区域</b>（25 个 vein = 1600 格），并打通</td><td>当前值 +25%</td>
 * <td>10x 流体上限</td><td>Klein Star Omega 在位</td></tr>
 * </table>
 *
 * <p><b>"护脉"在这里是什么意思。</b>被护住的区块在被 {@link UndergroundOil#undergroundOil} 抽取时<b>照常出油，但存量
 * 不减</b>：{@link moze_intel.projecte.mixins.ae2.PeGtUndergroundOilMixin} 在抽取入口拦下这一格，按 GT 自己的公式
 * （{@code 存量 × 系数 / DIVIDER}）算出本次该出多少，然后只把这一份交出去、不写回扣减。所以"无限采"不是"多给油"，
 * 是"存量不再变化"——出油量仍随存量与油机档位变化，与 GT 原版一致。</p>
 *
 * <p><b>护脉按大区域登记，不按区块。</b>天界档一片是 1600 格，一秒一次逐格登记就是 1600 次写表；这里改成
 * <b>一格登记覆盖整片 vein</b>（{@link #pe$claimVein}），25 次写入换 1600 格的效果。查询侧仍然是 O(1)：
 * {@link #pe$isProtected} 先看这一格自己的登记（暗物质档那一格），再看它所在的 vein。</p>
 *
 * <p><b>与 GT 内部表的读写。</b>存量的读写只能走反射：{@code UndergroundOil.STORAGE} 是私有静态字段，它的元素类型
 * {@code UndergroundOil$ChunkData} 是私有内部类，本类的源码因此不能直接 naming 它们；{@code Bridge} 把
 * {@code Field} / {@code Method} 解析一次并缓存，解析失败只打印一条 {@link PEDiagnostics#note} 然后整个功能退化为
 * "不护脉、不提升"，不会让游戏崩。反射是 Java 8 下的 {@code setAccessible(true)}，没有模块系统挡路。</p>
 */
public final class PeOilFieldGuard {

    /**
     * GT 的换算因子 {@code UndergroundOil.DIVIDER}（5000）：示数 = 存量 / 5000。这里另存一份字面量而不是引 GT 的字段，
     * 是为了让本类的<b>纯算术</b>部分（{@link #pe$capFor(int, int)} 与区域数学）不必加载 GT 的类就能算——单元测试因此
     * 不需要跑一个 Minecraft 客户端。两个数必须一致：GT 改了这个常量，这里与它的 {@code undergroundOil} 公式一起失效。
     */
    public static final int PE_DIVIDER = 5000;

    /** 结算周期：30 秒。三档同一个节拍，用户的要求就是"每 30 秒判定一次"。 */
    public static final int PE_PERIOD_TICKS = 600;

    /** 护脉登记的有效期（tick）。方块每 20 tick 续一次，所以 60 留出了两次丢失的余量。 */
    public static final int PE_CLAIM_TTL_TICKS = 60;

    /** 一个 GT 大区域 = 8x8 区块，与 {@code getPristineAmount} 的 {@code >> 3} 用同一个数。 */
    public static final int PE_VEIN_CHUNKS = 8;

    /** 天界档打通的正方形边长，单位是<b>大区域</b>：5x5 = 25 个大区域 = 1600 个区块。 */
    public static final int PE_PAN_VEINS = 5;

    /** 天界档 5x5 的半径（大区域）：2。 */
    public static final int PE_PAN_VEIN_RADIUS = (PE_PAN_VEINS - 1) / 2;

    /** 天界档一片的区块数：25 × 64 = 1600。 */
    public static final int PE_PAN_CHUNKS = PE_PAN_VEINS * PE_PAN_VEINS * PE_VEIN_CHUNKS * PE_VEIN_CHUNKS;

    /** 三档的提升百分比（每个结算周期按当前值算）。 */
    public static final int[] PE_BOOST_PERCENT = new int[] { 5, 10, 25 };
    /** 三档的上限倍数（相对<b>该流体配置的最大值</b>，不是这一格自己的生成量）。 */
    public static final int[] PE_CAP_MULTIPLIER = new int[] { 1, 3, 10 };

    /** 档位数。 */
    public static final int PE_TIERS = 3;

    // ---------------------------------------------------------------- 登记表

    /** 维度号 → 区块键 → 过期时刻。只给暗物质档（一格）用。 */
    private static final Map<Integer, Map<Long, Long>> PE_PROTECT_CHUNK = new ConcurrentHashMap<>();
    /** 维度号 → 大区域键 → 过期时刻。红物质档（1 片）与天界档（25 片）都走这张表。 */
    private static final Map<Integer, Map<Long, Long>> PE_PROTECT_VEIN = new ConcurrentHashMap<>();
    /** 维度号 → 打通区<b>中心大区域</b>的键 → 过期时刻。 */
    private static final Map<Integer, Map<Long, Long>> PE_CONNECT = new ConcurrentHashMap<>();

    private PeOilFieldGuard() {}

    /** 坐标打包成一个 {@code long}，正负都安全（区块与大区域共用）。 */
    public static long pe$key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** 打包键的 X 分量。 */
    public static int pe$keyX(long key) {
        return (int) (key >> 32);
    }

    /** 打包键的 Z 分量。 */
    public static int pe$keyZ(long key) {
        return (int) key;
    }

    /** 区块所在大区域的序号（{@code chunk >> 3}），负数用算术右移，与 GT 的种子算法一致。 */
    public static int pe$veinOf(int chunk) {
        return chunk >> 3;
    }

    /** 区块所在大区域的起点（8 的倍数）。 */
    public static int pe$veinOrigin(int chunk) {
        return (chunk >> 3) << 3;
    }

    /**
     * 两格是否属于同一个 GT 大区域。GT 的 {@code getPristineAmount} 用 {@code chunkX >> 3} 与 {@code chunkZ >> 3} 做随机
     * 种子，所以"同一个 {@code >> 3}"就是"同一片油田"。
     */
    public static boolean pe$isInVein(int chunkX, int chunkZ, int otherX, int otherZ) {
        return (chunkX >> 3) == (otherX >> 3) && (chunkZ >> 3) == (otherZ >> 3);
    }

    // ---------------------------------------------------------------- 登记 / 查询

    /** 登记<b>一格</b>护脉（暗物质档），由方块每秒续期。 */
    public static void pe$claimChunk(World world, int chunkX, int chunkZ, long expiresAt) {
        if (world == null || world.isRemote) return;
        pe$claimIn(PE_PROTECT_CHUNK, world.provider.dimensionId, pe$key(chunkX, chunkZ), expiresAt);
    }

    /**
     * 登记<b>一整片大区域</b>护脉（红物质档一片、天界档 25 片）。{@code veinX/veinZ} 是区块坐标，函数自己取
     * {@code >> 3}，调用方不必先换算。
     */
    public static void pe$claimVein(World world, int chunkX, int chunkZ, long expiresAt) {
        if (world == null || world.isRemote) return;
        pe$claimIn(PE_PROTECT_VEIN, world.provider.dimensionId, pe$key(pe$veinOf(chunkX), pe$veinOf(chunkZ)), expiresAt);
    }

    /** 登记一处打通区的<b>中心大区域</b>（天界档）：覆盖中心 ± {@link #PE_PAN_VEIN_RADIUS} 的 5x5 片。 */
    public static void pe$claimConnection(World world, int chunkX, int chunkZ, long expiresAt) {
        if (world == null || world.isRemote) return;
        pe$claimIn(PE_CONNECT, world.provider.dimensionId, pe$key(pe$veinOf(chunkX), pe$veinOf(chunkZ)), expiresAt);
    }

    private static void pe$claimIn(Map<Integer, Map<Long, Long>> table, int dimension, long key, long expiresAt) {
        final Map<Long, Long> map = pe$map(table, dimension, true);
        map.put(key, expiresAt);
        // 过期条目在写入时顺手清掉：一个方块自己过期之后不会再有谁来删它，不清就会一直躺着。
        if (map.size() > 256) pe$prune(map, expiresAt);
    }

    private static void pe$prune(Map<Long, Long> map, long now) {
        final List<Long> dead = new ArrayList<>();
        for (Map.Entry<Long, Long> entry : map.entrySet()) {
            if (entry.getValue() < now) dead.add(entry.getKey());
        }
        for (Long key : dead) map.remove(key);
    }

    private static Map<Long, Long> pe$map(Map<Integer, Map<Long, Long>> table, int dimension) {
        return pe$map(table, dimension, false);
    }

    private static Map<Long, Long> pe$map(Map<Integer, Map<Long, Long>> table, int dimension, boolean create) {
        Map<Long, Long> map = table.get(dimension);
        if (map == null && create) {
            map = new ConcurrentHashMap<>();
            final Map<Long, Long> existing = table.putIfAbsent(dimension, map);
            if (existing != null) map = existing;
        }
        return map;
    }

    /**
     * 这一格是否正被某一档护着：先看它自己的登记（暗物质档一格），再看它所在的大区域。登记过期即答否，所以方块被拆、
     * 断电、区块卸载之后油田会自动回到 GT 原版行为。
     */
    public static boolean pe$isProtected(World world, int chunkX, int chunkZ) {
        if (world == null || world.isRemote) return false;
        final long now = world.getTotalWorldTime();
        final int dimension = world.provider.dimensionId;
        final Map<Long, Long> chunks = pe$map(PE_PROTECT_CHUNK, dimension);
        if (chunks != null) {
            final Long expiresAt = chunks.get(pe$key(chunkX, chunkZ));
            if (expiresAt != null && expiresAt >= now) return true;
        }
        final Map<Long, Long> veins = pe$map(PE_PROTECT_VEIN, dimension);
        if (veins == null || veins.isEmpty()) return false;
        final Long expiresAt = veins.get(pe$key(pe$veinOf(chunkX), pe$veinOf(chunkZ)));
        return expiresAt != null && expiresAt >= now;
    }

    /**
     * 覆盖这一格的打通区<b>中心大区域</b>（打包键），或 {@code null}：一处 5x5 大区域只要把这一格所在的 vein 包在里面，
     * 这里就答它的中心。油机在 {@code PeGtOilDrillFieldMixin} 里问这一条。
     *
     * <p><b>为什么答 {@code Long} 而不是 {@code long}。</b>打包键 {@code 0} 是合法坐标（大区域 {@code (0,0)} 完全可以是
     * 一处打通区的中心），所以 {@code 0} 不能拿来当"没有"。</p>
     */
    public static Long pe$connectionKey(World world, int chunkX, int chunkZ) {
        if (world == null || world.isRemote) return null;
        final Map<Long, Long> map = pe$map(PE_CONNECT, world.provider.dimensionId);
        if (map == null || map.isEmpty()) return null;
        final long now = world.getTotalWorldTime();
        final int veinX = pe$veinOf(chunkX);
        final int veinZ = pe$veinOf(chunkZ);
        for (Map.Entry<Long, Long> entry : map.entrySet()) {
            if (entry.getValue() < now) continue;
            final int cx = pe$keyX(entry.getKey());
            final int cz = pe$keyZ(entry.getKey());
            if (Math.abs(veinX - cx) <= PE_PAN_VEIN_RADIUS && Math.abs(veinZ - cz) <= PE_PAN_VEIN_RADIUS) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** 以 {@code (centerVeinX, centerVeinZ)} 大区域为中心的 5x5 <b>大区域</b>里的全部区块，每项 {@code {chunkX, chunkZ}}。 */
    public static List<int[]> pe$connectedChunks(int centerVeinX, int centerVeinZ) {
        final List<int[]> out = new ArrayList<>(PE_PAN_CHUNKS);
        for (int vx = -PE_PAN_VEIN_RADIUS; vx <= PE_PAN_VEIN_RADIUS; vx++) {
            for (int vz = -PE_PAN_VEIN_RADIUS; vz <= PE_PAN_VEIN_RADIUS; vz++) {
                final int originX = (centerVeinX + vx) << 3;
                final int originZ = (centerVeinZ + vz) << 3;
                for (int dx = 0; dx < PE_VEIN_CHUNKS; dx++) {
                    for (int dz = 0; dz < PE_VEIN_CHUNKS; dz++) out.add(new int[] { originX + dx, originZ + dz });
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 范围

    /**
     * <b>一个档位的全部作用区块</b>，按"提升/护脉用的是同一批"返回，每一项是 {@code {chunkX, chunkZ}}：
     *
     * <ul>
     * <li>档 0（暗物质）：<b>只有本区块</b>——用户的原话是"所在区块"。</li>
     * <li>档 1（红物质）：<b>所在的 8x8 大区域</b>，64 格——"所在大区域"，与 GT 自己的 vein 边界同一套 {@code >> 3}。</li>
     * <li>档 2（天界）：<b>以所在大区域为中心的 5x5 个大区域</b>，25 × 64 = <b>1600 格</b>——用户给的那张 5x5 面板图就是
     * 25 个 vein，而不是 25 个区块。</li>
     * </ul>
     *
     * <p><b>为什么护脉范围与提升范围是同一个方法。</b>天界档若只护住自己那一格，它刚打通的另外一千多格会在几次抽取内被
     * 抽干，于是"一台油机同时采 25 个油田"变成一个只能说一次的功能；把同一批格子一起护住，模块的承诺才自洽。三档的差别
     * 因此只有半径与倍数，没有第二套范围。</p>
     */
    public static List<int[]> pe$areaChunks(int tier, int chunkX, int chunkZ) {
        if (tier == 0) {
            final List<int[]> single = new ArrayList<>(1);
            single.add(new int[] { chunkX, chunkZ });
            return single;
        }
        if (tier == 1) {
            final List<int[]> vein = new ArrayList<>(PE_VEIN_CHUNKS * PE_VEIN_CHUNKS);
            final int originX = pe$veinOrigin(chunkX);
            final int originZ = pe$veinOrigin(chunkZ);
            for (int dx = 0; dx < PE_VEIN_CHUNKS; dx++) {
                for (int dz = 0; dz < PE_VEIN_CHUNKS; dz++) vein.add(new int[] { originX + dx, originZ + dz });
            }
            return vein;
        }
        if (tier == 2) return pe$connectedChunks(pe$veinOf(chunkX), pe$veinOf(chunkZ));
        return new ArrayList<>(0);
    }

    /**
     * 三档各自要登记护脉的<b>大区域清单</b>（每项是该 vein 起点区块的 {@code {chunkX, chunkZ}}），档 0 答空（它只登记
     * 一格，走 {@link #pe$claimChunk}）。天界档答 25 项——一秒 25 次写表换 1600 格的效果，这是护脉能做大的原因。
     */
    public static List<int[]> pe$areaVeins(int tier, int chunkX, int chunkZ) {
        final List<int[]> out = new ArrayList<>();
        if (tier == 1) {
            out.add(new int[] { pe$veinOrigin(chunkX), pe$veinOrigin(chunkZ) });
            return out;
        }
        if (tier == 2) {
            final int centerX = pe$veinOf(chunkX);
            final int centerZ = pe$veinOf(chunkZ);
            for (int vx = -PE_PAN_VEIN_RADIUS; vx <= PE_PAN_VEIN_RADIUS; vx++) {
                for (int vz = -PE_PAN_VEIN_RADIUS; vz <= PE_PAN_VEIN_RADIUS; vz++) {
                    out.add(new int[] { (centerX + vx) << 3, (centerZ + vz) << 3 });
                }
            }
            return out;
        }
        return out;
    }

    /**
     * 上面那个方法的<b>只数不建表</b>版本：1 / 64 / 1600。页面每帧都要印"作用范围"，对着
     * {@link #pe$areaChunks(int, int, int)} 数大小等于每帧分配 1600 个数组。
     */
    public static int pe$areaChunkCount(int tier) {
        if (tier == 0) return 1;
        if (tier == 1) return PE_VEIN_CHUNKS * PE_VEIN_CHUNKS;
        if (tier == 2) return PE_PAN_CHUNKS;
        return 0;
    }

    // ---------------------------------------------------------------- 结算与抽取

    /**
     * 天界档一期结算被拆成多少片：<b>一片一个大区域</b>，25 片，一片一次推进。方块每 tick 走一片，于是 1600 格的活摊在
     * 25 个 tick 里（远小于 30 秒的 600 tick 窗口），单 tick 只有 64 格的反射读+写。
     */
    public static final int PE_SWEEP_STEPS = PE_PAN_VEINS * PE_PAN_VEINS;

    /**
     * <b>分批推进的第 {@code step} 片：一个大区域（64 格）。</b>顺序是"先 X 后 Z"，与 {@link #pe$connectedChunks} 同一
     * 个走法，所以"第几片"在两处指的是同一片。
     *
     * <p><b>为什么要有它。</b>天界档一片 1600 格，一口气做完是一次 1600 次反射读 + 1600 次反射写 + 25 次
     * {@code getPristineAmount}（后者每次都跑一遍生成用的 RNG）的尖峰，实测在 1~3 ms 量级：单次不至于卡，但"每 30 秒一次
     * 3 ms 尖峰 × 玩家摆了几台"就该摊开了。结算窗口有 600 tick，拆成 25 个 tick 之后每 tick 只有 64 格。</p>
     *
     * <p><b>上限按 vein 算一次，不按区块算</b>：同一片 vein 里 64 格是同一个流体配置，所以 1600 格只做 25 次
     * {@code getPristineAmount}，不是 1600 次。</p>
     *
     * @param step {@code 0..24}，越界答 0（不做事）
     * @return 这一片本次写进去的总量（L）
     */
    public static int pe$sweepStep(World world, int chunkX, int chunkZ, int step) {
        if (world == null || world.isRemote || step < 0 || step >= PE_SWEEP_STEPS) return 0;
        final int originX = (pe$veinOf(chunkX) + step / PE_PAN_VEINS - PE_PAN_VEIN_RADIUS) << 3;
        final int originZ = (pe$veinOf(chunkZ) + step % PE_PAN_VEINS - PE_PAN_VEIN_RADIUS) << 3;
        final int cap = pe$capAtVein(world, originX, originZ, 2);
        if (cap <= 0) return 0;
        long total = 0L;
        for (int dx = 0; dx < PE_VEIN_CHUNKS; dx++) {
            for (int dz = 0; dz < PE_VEIN_CHUNKS; dz++) {
                total += pe$boostWithCap(world, originX + dx, originZ + dz, 2, cap);
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /**
     * <b>一次结算：按档位把作用范围整体抬一遍</b>，返回这一期真实写进去的总量（L）。<b>一次性版本</b>——方块自己走的是
     * 分批的 {@link #pe$sweepStep}（天界档）与逐格 {@link #pe$boost}（前两档），这个方法留给"必须当场算完"的调用方，
     * 两条路共用同一份算术，不会漂。
     */
    public static int pe$applyPeriod(World world, int tier, int chunkX, int chunkZ) {
        if (world == null || world.isRemote || tier < 0 || tier >= PE_TIERS) return 0;
        long total = 0L;
        if (tier == 2) {
            for (int step = 0; step < PE_SWEEP_STEPS; step++) {
                total += pe$sweepStep(world, chunkX, chunkZ, step);
                if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
            }
            return (int) Math.min(Integer.MAX_VALUE, total);
        }
        for (int[] chunk : pe$areaChunks(tier, chunkX, chunkZ)) {
            total += pe$boost(world, chunk[0], chunk[1], tier);
            if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) total;
    }

    /**
     * <b>一次结算：把一格按档位往上抬。</b>返回真实写进去的增量（0 = 什么也没做）。
     *
     * <p>抬多少：当前值的 {@link #PE_BOOST_PERCENT}%，至少 1 L（不然小油田永远抬不动）；上限见
     * {@link #pe$cap(World, int, int, int)}。已经到顶、这一格没有油田、或者存量已经是 0（模块装上之前就被抽干的地，
     * 回到 0 之后不再复活），一律答 0。</p>
     */
    public static int pe$boost(World world, int chunkX, int chunkZ, int tier) {
        if (world == null || world.isRemote || tier < 0 || tier >= PE_TIERS) return 0;
        return pe$boostWithCap(world, chunkX, chunkZ, tier, pe$cap(world, chunkX, chunkZ, tier));
    }

    /** {@link #pe$boost} 的算术本体：上限已经算好时用这个（天界档按 vein 复用同一个上限）。 */
    public static int pe$boostWithCap(World world, int chunkX, int chunkZ, int tier, int cap) {
        if (world == null || world.isRemote || cap <= 0) return 0;
        final int current = pe$amount(world, chunkX, chunkZ);
        if (current <= 0) return 0;
        if (current >= cap) return 0;
        final int increment = (int) Math.max(1L, Math.round(current * (double) PE_BOOST_PERCENT[tier] / 100.0D));
        final int next = (int) Math.min((long) cap, (long) current + increment);
        if (next <= current) return 0;
        if (!pe$setAmount(world, chunkX, chunkZ, next)) return 0;
        return next - current;
    }

    /**
     * <b>这一格的上限：该流体配置里的最大值 × 倍率。</b>用户的口径是"流体 A 的示数最多 750，一个示数 17 的油田应当能被
     * 一路抬到 750 / 2250 / 7500"，所以上限跟着<b>流体</b>走，而不是跟着这一格自己生成时的量走——否则一个 17 的格子
     * 上限就是 17，模块一点用都没有。
     *
     * <p>换算链（见 {@link #pe$displayMax(int)}）：配置的 {@code MaxAmount} 是"满油田、系数 1.0 时每操作出多少升"，也就是
     * 示数本身；单格存量 = 示数 × 5000，单格还能比区域基准高 25%（{@code 0.75 + rand/2}）。</p>
     *
     * <p><b>退化。</b>配置里 {@code MaxAmount <= 0}（改坏的配置）时退回这一格自己的 pristine 值——那仍然是一个自洽的上限，
     * 只是抬不动而已；没有油田（{@code pristine == null}）答 0。</p>
     */
    public static int pe$cap(World world, int chunkX, int chunkZ, int tier) {
        if (world == null || world.isRemote || tier < 0 || tier >= PE_TIERS) return 0;
        final Pair<GTUOFluid, Integer> pristine;
        try {
            pristine = UndergroundOil.getPristineAmount(world, chunkX, chunkZ);
        } catch (Throwable t) {
            return 0;
        }
        return pe$capOf(pristine, tier);
    }

    /**
     * 一片大区域的上限：在它的起点格问一次 {@code getPristineAmount}（同一片里 64 格共用同一份流体配置），再把上限算出来。
     * 天界档 1600 格因此只跑 25 次生成用的 RNG。
     */
    public static int pe$capAtVein(World world, int originChunkX, int originChunkZ, int tier) {
        if (world == null || world.isRemote || tier < 0 || tier >= PE_TIERS) return 0;
        final Pair<GTUOFluid, Integer> pristine;
        try {
            pristine = UndergroundOil.getPristineAmount(world, originChunkX, originChunkZ);
        } catch (Throwable t) {
            return 0;
        }
        return pe$capOf(pristine, tier);
    }

    private static int pe$capOf(Pair<GTUOFluid, Integer> pristine, int tier) {
        if (pristine == null) return 0;
        final GTUOFluid vein = pristine.getLeft();
        if (vein != null && vein.MaxAmount > 0) return pe$capFor(vein.MaxAmount, tier);
        // 退化：配置里没有可用的 MaxAmount 时退回这一格自己的 pristine 值（仍然自洽，只是抬不动而已）。
        if (pristine.getRight() == null || pristine.getRight() <= 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE, (long) pristine.getRight() * PE_CAP_MULTIPLIER[tier]);
    }

    /**
     * <b>上限的纯算术部分</b>：{@code MaxAmount × 5000 × 1.25 × 倍率}，夹在 int 以内。抽出来是因为它不碰世界也不碰 GT 的
     * 表，单元测试可以直接对着它算——示例：{@code MaxAmount = 625}（主世界油）→ 示数上限 781，天界档 7812。
     *
     * <p>中间的乘法全部走 {@code long}：{@code 10000 × 5000 × 1.25 × 10} 是 6.25 亿，仍在 int 内，但再大一点的配置
     * （{@code MaxAmount = 80000} 的硬顶）乘到 10 倍就是 50 亿，必须在夹紧之前用 long 算，否则先溢出再夹等于没夹。</p>
     */
    public static int pe$capFor(int maxAmount, int tier) {
        if (maxAmount <= 0 || tier < 0 || tier >= PE_TIERS) return 0;
        final long base = (long) maxAmount * PE_DIVIDER * 5L / 4L;
        return (int) Math.min(Integer.MAX_VALUE, base * PE_CAP_MULTIPLIER[tier]);
    }

    /**
     * 那个"示数"的上限：该流体配置里 {@code MaxAmount} 的 1.25 倍（区块量可以比区域基准高 25%）。给页面印"最多能到多少"
     * 用，与 {@link #pe$cap(World, int, int, int)} 逐项一致。
     */
    public static int pe$displayMax(int maxAmount) {
        return maxAmount <= 0 ? 0 : (int) Math.round(maxAmount * 1.25D);
    }

    /** 档位对应的方块代号（{@code dark_matter} / {@code red_matter} / {@code pan_galactic}），给多语言键拼名字用。 */
    public static String pe$tierToken(int tier) {
        if (tier == 0) return "dark_matter";
        if (tier == 1) return "red_matter";
        if (tier == 2) return "pan_galactic";
        return "";
    }

    /** 档位对应的耗材，空槽时页面靠它告诉玩家该放什么；{@code null} = 这一档没有（不可能发生，保险用）。 */
    public static net.minecraft.item.ItemStack pe$fuelStack(int tier) {
        if (tier == 0) return new net.minecraft.item.ItemStack(moze_intel.projecte.gameObjs.ObjHandler.matter, 1, 0);
        if (tier == 1) return new net.minecraft.item.ItemStack(moze_intel.projecte.gameObjs.ObjHandler.matter, 1, 1);
        if (tier == 2) return new net.minecraft.item.ItemStack(moze_intel.projecte.gameObjs.ObjHandler.kleinStars, 1, 5);
        return null;
    }

    /**
     * 档位对应的耗材的<b>语言键</b>（{@code item.pe_matter_dark.name} 这一类），空串表示没有这一档。
     *
     * <p><b>必须带 {@code .name}。</b>1.7.10 的物品名不是注册在 {@code getUnlocalizedName()} 那个键上的：语言文件里写的是
     * {@code item.pe_matter_dark.name}，而 {@code ItemStack#getUnlocalizedName()} 只答 {@code item.pe_matter_dark}。少了
     * 这个后缀直接交给 {@code StatCollector} 会拿不到翻译、把原始键印在 GUI 上。</p>
     */
    public static String pe$fuelKey(int tier) {
        final net.minecraft.item.ItemStack stack = pe$fuelStack(tier);
        return stack == null ? "" : stack.getUnlocalizedName() + ".name";
    }

    // ---------------------------------------------------------------- 抽取

    /**
     * <b>被护住的一格照常出油的那一半。</b>在 {@code UndergroundOil.undergroundOil} 的入口被调用：按 GT 的公式算本次该
     * 出多少，然后<b>不写回扣减</b>，直接返回这一份。
     *
     * <p>返回 {@code null} 表示这一格根本没有油田（与 GT 自己的答案一致）；有油田但没有可出的量时返回一份
     * {@code amount == 0} 的栈，也正是 GT 在"快枯竭"那一支给出的形状。</p>
     */
    public static FluidStack pe$pumpWithoutConsuming(World world, int chunkX, int chunkZ, float coefficient) {
        if (world == null || world.isRemote || coefficient < 0) return null;
        final int amount = pe$amount(world, chunkX, chunkZ);
        if (amount < 0) return null;
        final Fluid fluid = pe$fluid(world, chunkX, chunkZ);
        if (fluid == null) return null;
        final int extracted = (int) Math.floor(amount * (double) coefficient / PE_DIVIDER);
        return new FluidStack(fluid, Math.max(0, extracted));
    }

    /**
     * <b>天界档的"打通"：一处 5x5 大区域，一台油机<b>轮流</b>把里面每一种流体都抽走。</b>由
     * {@code PeGtOilDrillFieldMixin} 在 {@code MTEOilDrillBase.pumpOil} 的头部调用，替换 GT 自己那张区块表。
     *
     * <p><b>为什么是轮转，而不是"一次吐出所有种类"。</b>GT 的多块输出是一仓一种流体
     * （{@code MTEMultiBlockBase#addFluidOutputs} → {@code addOutput} 逐个往输出仓里灌，而一个
     * {@code MTEHatchOutput} 只装一种），所以一次操作只能产出一种。轮转的语义是：第 1 次操作抽重油、第 2 次抽天然气、第 3 次
     * 抽原油……然后回到第一种。一台油机因此不需要为每种流体各摆一台，这正是用户要的"不想布置一堆矿机"。</p>
     *
     * <p><b>必须在一次调用内跳到"还有油"的那一种。</b>{@code MTEOilDrillBase.workingAtBottom} 在看到
     * {@code tFluid == null || tFluid.amount <= 电路阈值} 时会释放区块票据、把井架收起来并停机（"drill_exhausted"）。
     * 所以某一种抽空之后不能让这一次操作返回 0，而要立刻换下一种：本方法按 {@code cursor} 起转，最多试遍所有种类。</p>
     *
     * <p><b>按坐标抽，不建区块对象。</b>GT 原来的循环手里是 {@code ArrayList<Chunk>}，那是靠
     * {@code world.getChunkFromChunkCoords} 换来的——1600 格那么铺开等于一次加载 1600 个区块。而
     * {@code UndergroundOil} 的数据本来与区块解耦（类注释写着 "can pump oil from unloaded chunks"），所以这里直接用它的
     * {@code (World, int, int, float)} 重载。种类也只看 25 个 vein 的起点格：同一片 vein 里 64 格流体相同。</p>
     *
     * <p><b>仿真与真抽共用同一个 cursor。</b>GT 的 {@code tryPumpOil} 先 {@code simulate = true} 试算、再真抽；两趟必须落在
     * 同一种流体上，否则虚空保护检查的是另一种油。所以只有真抽那一趟推进 {@code cursor[0]}。</p>
     *
     * @param centerVeinKey {@link #pe$connectionKey} 答的中心大区域键
     * @param speed         抽取速度（GT 的 {@code computeSpeed()}）
     * @param simulate      {@code true} 时按 GT 的仿真口径（负系数）只读不扣
     * @param cursor        长度 1 的输入输出参数：进入时是这一趟从第几种开始，真抽成功后写回下一种的下标
     * @return 本次该出的油；{@code null} 表示调用方应当退回 GT 自己的逻辑（一片油田都没有）
     */
    public static FluidStack pe$pumpWideField(World world, long centerVeinKey, float speed, boolean simulate,
        int[] cursor) {
        if (world == null || world.isRemote) return null;
        final int centerX = pe$keyX(centerVeinKey);
        final int centerZ = pe$keyZ(centerVeinKey);
        // 25 个 vein：各自的起点区块，以及它属于"第几种流体"。一片 vein 里 64 格同种，所以这里只读 25 次。
        final List<int[]> veins = new ArrayList<>(PE_PAN_VEINS * PE_PAN_VEINS);
        final List<Fluid> kinds = new ArrayList<>(PE_PAN_VEINS * PE_PAN_VEINS);
        for (int vx = -PE_PAN_VEIN_RADIUS; vx <= PE_PAN_VEIN_RADIUS; vx++) {
            for (int vz = -PE_PAN_VEIN_RADIUS; vz <= PE_PAN_VEIN_RADIUS; vz++) {
                final int originX = (centerX + vx) << 3;
                final int originZ = (centerZ + vz) << 3;
                final Fluid kind = pe$fluid(world, originX, originZ);
                if (kind == null) continue;
                int index = -1;
                for (int i = 0; i < kinds.size(); i++) {
                    if (kinds.get(i)
                        .getID() == kind.getID()) {
                        index = i;
                        break;
                    }
                }
                if (index < 0) {
                    kinds.add(kind);
                    index = kinds.size() - 1;
                }
                veins.add(new int[] { originX, originZ, index });
            }
        }
        if (kinds.isEmpty()) return null;
        final float coefficient = simulate ? -Math.abs(speed) : Math.abs(speed);
        final int start = Math.floorMod(cursor == null ? 0 : cursor[0], kinds.size());
        for (int i = 0; i < kinds.size(); i++) {
            final int index = (start + i) % kinds.size();
            final Fluid kind = kinds.get(index);
            long total = 0L;
            for (int[] vein : veins) {
                if (vein[2] != index) continue;
                total += pe$pumpVein(world, vein[0], vein[1], kind, coefficient);
                if (total >= Integer.MAX_VALUE) break;
            }
            if (total > 0L) {
                // 只有真抽那一趟推进轮转；仿真趟必须让随后那一趟落在同一种流体上。
                if (!simulate && cursor != null) cursor[0] = (index + 1) % kinds.size();
                return new FluidStack(kind, (int) Math.min(Integer.MAX_VALUE, total));
            }
        }
        // 全都抽空了：返回一份 0，让 GT 走它自己的"枯竭"分支（收井、停机），与它原本的语义一致。
        return new FluidStack(kinds.get(start), 0);
    }

    /**
     * <b>这片 5x5 大区域里第一个有油田的流体种类</b>，{@code null} 表示一片都没有。
     *
     * <p>给"油机站在空白区块上"这一种情况用：GT 的 {@code mOil} 是从<b>油机自己那一格</b>读出来的，那一格没有油田就永远
     * 读不到、{@code tryFillChunkList} 恒 false、机器根本起不来——而 5x5 里空 vein 很常见（用户那张总图上就有整片没数字的
     * 面板）。由本方法替它挑一个种类，机器就能开起来，随后每一次操作仍按轮转决定抽哪一种。</p>
     */
    public static Fluid pe$firstKind(World world, long centerVeinKey) {
        if (world == null || world.isRemote) return null;
        final int centerX = pe$keyX(centerVeinKey);
        final int centerZ = pe$keyZ(centerVeinKey);
        for (int vx = -PE_PAN_VEIN_RADIUS; vx <= PE_PAN_VEIN_RADIUS; vx++) {
            for (int vz = -PE_PAN_VEIN_RADIUS; vz <= PE_PAN_VEIN_RADIUS; vz++) {
                final Fluid kind = pe$fluid(world, (centerX + vx) << 3, (centerZ + vz) << 3);
                if (kind != null) return kind;
            }
        }
        return null;
    }

    /** 一片 vein（8x8 区块）里同种流体的抽取，返回这一片本次出了多少。 */
    private static long pe$pumpVein(World world, int originX, int originZ, Fluid kind, float coefficient) {
        long total = 0L;
        for (int dx = 0; dx < PE_VEIN_CHUNKS; dx++) {
            for (int dz = 0; dz < PE_VEIN_CHUNKS; dz++) {
                final FluidStack pumped;
                try {
                    pumped = UndergroundOil.undergroundOil(world, originX + dx, originZ + dz, coefficient);
                } catch (Throwable t) {
                    continue;
                }
                if (pumped == null || pumped.amount < 1 || pumped.getFluid() == null) continue;
                if (pumped.getFluid()
                    .getID() != kind.getID()) continue;
                total += pumped.amount;
                if (total >= Integer.MAX_VALUE) return total;
            }
        }
        return total;
    }

    // ---------------------------------------------------------------- 存量读写

    /** 这一格的存量，{@code -1} 表示没有油田。 */
    public static int pe$amount(World world, int chunkX, int chunkZ) {
        final Object data = Bridge.pe$data(world, chunkX, chunkZ);
        if (data == null) return -1;
        try {
            return (Integer) Bridge.PE_GET_AMOUNT.invoke(data);
        } catch (Throwable t) {
            Bridge.pe$fail(t);
            return -1;
        }
    }

    /** 写这一格的存量；{@code true} 表示写成功。 */
    public static boolean pe$setAmount(World world, int chunkX, int chunkZ, int amount) {
        final Object data = Bridge.pe$data(world, chunkX, chunkZ);
        if (data == null) return false;
        try {
            Bridge.PE_SET_AMOUNT.invoke(data, Math.max(0, amount));
            return true;
        } catch (Throwable t) {
            Bridge.pe$fail(t);
            return false;
        }
    }

    /** 这一格的流体，{@code null} 表示没有油田。 */
    public static Fluid pe$fluid(World world, int chunkX, int chunkZ) {
        final Object data = Bridge.pe$data(world, chunkX, chunkZ);
        if (data == null) return null;
        try {
            return (Fluid) Bridge.PE_GET_FLUID.invoke(data);
        } catch (Throwable t) {
            Bridge.pe$fail(t);
            return null;
        }
    }

    /**
     * <b>GT 内部表的反射桥。</b>解析一次、缓存三件东西：{@code UndergroundOil.STORAGE} 字段、
     * {@code GTChunkAssociatedData#get(World,int,int)} 方法、以及元素上的 {@code getAmount / setAmount / getFluid}。
     * 元素类型是私有的 {@code UndergroundOil$ChunkData}，本模组不能在源代码里命名它，所以元素上的方法也走反射；但
     * 三个方法名与签名是 GT 那份类里写死的 public 方法（{@code UndergroundOil.java:303/307/296}），不是猜测。
     *
     * <p>失败语义：任何一步抛异常都只记一条 {@link PEDiagnostics#note}，然后把整条功能关掉（读答 -1、写答 false、
     * 护脉照常登记但没有效果），绝不把异常抛给调用方——它跑在 GT 的抽取循环里。</p>
     */
    private static final class Bridge {

        static boolean PE_RESOLVED;
        static boolean PE_OK;
        static Object PE_STORAGE;
        static Method PE_GET_CHUNK;
        static Method PE_GET_AMOUNT;
        static Method PE_SET_AMOUNT;
        static Method PE_GET_FLUID;
        private static boolean pe$reported;

        /**
         * 惰性解析：<b>第一次真正要用的时候才碰 GT 的类</b>。写成静态初始化块会让"加载本类"就等于"加载 GT 的
         * UndergroundOil"，而那件事一旦失败（单元测试没有 Minecraft、GT 被替换、类名变了）整类就以
         * {@code ExceptionInInitializerError} 倒下——连区域数学也一起用不了。
         */
        static void pe$ensure() {
            if (PE_RESOLVED) return;
            PE_RESOLVED = true;
            try {
                final Class<?> oil = Class.forName("gregtech.common.UndergroundOil");
                final Field storage = oil.getDeclaredField("STORAGE");
                storage.setAccessible(true);
                PE_STORAGE = storage.get(null);
                final Class<?> store = Class.forName("gregtech.api.util.GTChunkAssociatedData");
                PE_GET_CHUNK = store.getMethod("get", World.class, int.class, int.class);
                PE_OK = PE_STORAGE != null;
                PEDiagnostics.mark("oilfield.bridge");
            } catch (Throwable t) {
                PE_OK = false;
                PEDiagnostics.note("oilfield.bridge", t);
            }
        }

        static Object pe$data(World world, int chunkX, int chunkZ) {
            if (world == null || world.isRemote) return null;
            pe$ensure();
            if (!PE_OK) return null;
            final Object data;
            try {
                data = PE_GET_CHUNK.invoke(PE_STORAGE, world, chunkX, chunkZ);
            } catch (Throwable t) {
                pe$fail(t);
                return null;
            }
            if (data == null) return null;
            if (PE_GET_AMOUNT == null) pe$resolveElement(data.getClass());
            return PE_GET_AMOUNT == null ? null : data;
        }

        private static void pe$resolveElement(Class<?> element) {
            try {
                PE_GET_AMOUNT = element.getMethod("getAmount");
                PE_SET_AMOUNT = element.getMethod("setAmount", int.class);
                PE_GET_FLUID = element.getMethod("getFluid");
                PE_GET_AMOUNT.setAccessible(true);
                PE_SET_AMOUNT.setAccessible(true);
                PE_GET_FLUID.setAccessible(true);
            } catch (Throwable t) {
                PE_GET_AMOUNT = null;
                pe$fail(t);
            }
        }

        static void pe$fail(Throwable t) {
            if (pe$reported) return;
            pe$reported = true;
            PE_OK = false;
            PEDiagnostics.note("oilfield.bridge", t);
        }
    }
}
