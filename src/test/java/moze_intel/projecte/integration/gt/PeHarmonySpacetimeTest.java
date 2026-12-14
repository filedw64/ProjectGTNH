package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * 无量鸿蒙仓补出来的那一份时空：{@link PeHarmonySpacetime#amountFor} 与 GT 的失败时空公式逐位对照。
 *
 * <p><b>为什么把 GT 的公式独立抄一遍。</b>被测的算式是 {@code MTEEyeOfHarmony.java:1444-1451} 里那一行的改写，
 * 用被测代码再算一遍等于自己证明自己。所以这里按 GT 的写法重写一份（{@code gtAmount}），
 * 连 {@code GTUtility.powInt} 对底数 2 的位拼法（{@code GTUtility.java:4733}）也照抄，
 * 在整张参数网格上逐位比对；另有几个十进制字面量钉住手算结果，防止"两边一起改错"。
 * 纯 {@code double} 与 {@code long}：不启动游戏、不构造 {@code FluidStack}、不碰任何 Minecraft 类型。</p>
 *
 * <p><b>并行数是可加的。</b>角色 23 的口径是"失败部分 GT 出、成功部分我们补，合计正好是整批并行"，
 * 所以本文件除了逐位对照，还钉住"拆开的两份相加等于整批"这一条——它是这个功能的语义本身，不是优化。</p>
 */
public class PeHarmonySpacetimeTest {

    /**
     * GT 的 {@code GTUtility.powInt(2.0d, exp)}（{@code GTUtility.java:4731-4733}）的照抄。
     *
     * <p>底数 2 走的是位拼法（{@code (exp + 1023L) << 52}），不是循环乘，也不是 {@code Math.pow}；
     * {@code exp > 1023} 时 GT 给正无穷。</p>
     */
    private static double gtPowInt2(long exp) {
        if (exp > 0) return exp > 1023 ? Double.POSITIVE_INFINITY : Double.longBitsToDouble((exp + 1023L) << 52);
        if (exp < 0) return 1.0 / gtPowInt2(-exp);
        return 1.0;
    }

    /**
     * GT 的失败时空那一行（{@code MTEEyeOfHarmony.java:1450-1451}），参数换成"成功的那部分并行数"：
     * {@code (long) ((successChance * 14,400 * powInt(2, 火箭等级 + 1)) * 并行数)}。
     */
    private static long gtAmount(double successChance, long rocketTier, long parallel) {
        return (long) ((successChance * 14400L * gtPowInt2(rocketTier + 1)) * parallel);
    }

    /** GT 的 {@code MOLTEN_SPACETIME_PER_FAILURE_TIER}（{@code MTEEyeOfHarmony.java:102}）。 */
    @Test
    public void theConstantIsGtsConstant() {
        assertEquals(14_400L, PeHarmonySpacetime.MOLTEN_SPACETIME_PER_FAILURE_TIER);
    }

    /** 拿得到手算的十进制值：成功率 100%、火箭等级 8（2^9 = 512）、5 并行。 */
    @Test
    public void fullSuccessPaysTheWholeBatch() {
        assertEquals(36_864_000L, PeHarmonySpacetime.amountFor(1d, 8L, 5L));
    }

    /** 成功率减半，产量减半：0.5 × 14,400 × 512 × 5。 */
    @Test
    public void halfChanceIsHalfTheAmount() {
        assertEquals(18_432_000L, PeHarmonySpacetime.amountFor(0.5d, 8L, 5L));
    }

    /** 等级 0 时指数是 1（{@code rocketTier + 1}），也就是基准量的两倍。 */
    @Test
    public void rocketTierZeroDoublesTheBaseline() {
        assertEquals(28_800L, PeHarmonySpacetime.amountFor(1d, 0L, 1L));
    }

    /** 没有成功的并行、成功率为 0、甚至传入 NaN，都必须是 0 L：那是"这一支不出时空"，不是"出一份负数"。 */
    @Test
    public void nothingSucceededMeansNoSpacetime() {
        assertEquals(0L, PeHarmonySpacetime.amountFor(1d, 8L, 0L));
        assertEquals(0L, PeHarmonySpacetime.amountFor(1d, 8L, -3L));
        assertEquals(0L, PeHarmonySpacetime.amountFor(0d, 8L, 5L));
        assertEquals(0L, PeHarmonySpacetime.amountFor(-1d, 8L, 5L));
        assertEquals(0L, PeHarmonySpacetime.amountFor(Double.NaN, 8L, 5L));
    }

    /** 每上一级火箭等级翻一倍，独立于被测代码的 {@code powerOfTwo}：{@code 14,400 << (等级 + 1)}。 */
    @Test
    public void everyRocketTierDoublesTheAmount() {
        for (long tier = 0; tier <= 30; tier++) {
            assertEquals(14_400L << (tier + 1), PeHarmonySpacetime.amountFor(1d, tier, 1L));
        }
    }

    /** 整批 = 失败部分（GT 出）+ 成功部分（本类出），这是这个功能的语义本身。 */
    @Test
    public void theTwoHalvesCoverTheWholeBatch() {
        final double chance = 1d;
        final long tier = 8L;
        final long parallel = 7L;
        final long successful = 3L;
        assertEquals(
            gtAmount(chance, tier, parallel),
            gtAmount(chance, tier, parallel - successful) + PeHarmonySpacetime.amountFor(chance, tier, successful));
    }

    /** 与 GT 那一行在整张参数网格上逐位相同；成功率与等级取的是真实面板可能给出的值。 */
    @Test
    public void matchesGtFormulaBitForBit() {
        final double[] chances = { 1d, 0.5d, 0.37d, 0.99d, 0.0049d, 0.0001d };
        final long[] tiers = { 0L, 1L, 2L, 5L, 8L, 12L, 16L };
        final long[] parallels = { 1L, 7L, 1_000L, 1_024L, 1_000_000L, 2_097_152L, 1_073_741_824L };
        for (double chance : chances) {
            for (long tier : tiers) {
                for (long parallel : parallels) {
                    assertEquals(
                        "chance=" + chance + " tier=" + tier + " parallel=" + parallel,
                        gtAmount(chance, tier, parallel),
                        PeHarmonySpacetime.amountFor(chance, tier, parallel));
                }
            }
        }
    }

    /**
     * 溢出停在 {@code Long.MAX_VALUE}，不绕成负数：等级大到 {@code 2^n} 已经是正无穷，并行数顶格也一样。
     *
     * <p>这不是防御性代码——{@code double -> long} 的窄化转换本来就这么定义，GT 那一行 {@code (long) (...)} 用的
     * 也是它。断言写在这里是为了钉住"两边一起撞墙"，而不是"一边撞墙一边绕圈"。</p>
     */
    @Test
    public void overflowSaturatesInsteadOfWrapping() {
        // 有限的 double、但已超出 long 的量程：7,372,800 × Long.MAX_VALUE。
        assertEquals(Long.MAX_VALUE, PeHarmonySpacetime.amountFor(1d, 8L, Long.MAX_VALUE));
        // 等级已经让 2^n 变成正无穷。
        assertEquals(Long.MAX_VALUE, PeHarmonySpacetime.amountFor(1d, 1_000L, 1L));
        assertTrue(PeHarmonySpacetime.amountFor(1d, 20L, 1L) > 0L);
    }
}
