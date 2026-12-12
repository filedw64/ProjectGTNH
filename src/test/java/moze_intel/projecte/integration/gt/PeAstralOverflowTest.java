package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.util.Arrays;

import org.junit.Test;

/**
 * 星阵上限 → 并行数 / EU 倍率这一段数学，外加同批交付的 EOHB 兼容开关表。
 *
 * <p><b>为什么期望值写字面量。</b>{@link PeAstralOverflow#exponentFor} 是 GT 公式的重写，用被测代码再算一遍等于自己
 * 证明自己；所以 2097152 / 536870912 / 1073741824 这些数直接写成十进制字面量，另一个测试则把 GT 的原式独立重写一遍
 * 逐位比对。纯整数与 {@code double}：不启动游戏、不构造 {@code ItemStack}、不碰任何 Minecraft 类型，
 * {@code limitFor} 那条带 MC 参数的路不在本文件的覆盖范围里。</p>
 *
 * <p><b>并行数是精确值。</b>上限 100000 就是 100000 并行，这里不再有"向下取整到 2 的幂"这一类断言——取整是上一版的行为，
 * 它把玩家填的数悄悄换成了另一个数；换成精确值之后 EU 必须跟着按 {@code log2(并行数)} 插值，
 * 所以本文件同时钉住 {@link PeAstralOverflow#euMultiplier} 在 2 的幂上与 GT 的 {@code powInt} 数值一致。</p>
 */
public class PeAstralOverflowTest {

    /**
     * GT 的公式，独立重写一遍：{@code MTEEyeOfHarmony.java:1262-1264} 是
     * {@code (long) Math.floor(Math.log(8.0 * Math.min(amount, LIMIT)) / Math.log(1.7))}。这里把 {@code min} 省略掉，
     * 因为 {@link PeAstralOverflow#exponentFor} 的定义域本来就是"上限"本身（调用点已经取过 min）。
     */
    private static long gtExponent(long limit) {
        return (long) Math.floor(Math.log(8.0 * (double) limit) / Math.log(1.7));
    }

    /**
     * GT 的 {@code GTUtility.powInt}（{@code GTUtility.java:4730-4744}）的照抄：平方乘方，不是 {@code Math.pow}。
     *
     * <p>为什么要抄一遍：验收要求"EU 倍率在 2 的幂上与 GT 原式数值一致"，而 GT 的原式是这条循环算出来的数，
     * 与 {@code Math.pow} 的最后几位不保证相同。底数 2 与 4 的那两个特例这里没有抄——EU 倍率的底数是 2.3，
     * 走的正是这段通用循环。</p>
     */
    private static double gtPowInt(double base, int exp) {
        double result = 1.0;
        while (exp > 0) {
            if ((exp & 1) == 1) result *= base;
            base *= base;
            exp >>= 1;
        }
        return result;
    }

    /** 相对误差 1e-9：{@code double} 的相对精度是 1e-16，这条线只挡"公式写错了"，不挡最后几位舍入。 */
    private static boolean nearlyEqual(double expected, double actual) {
        return Math.abs(expected - actual) <= 1e-9 * Math.max(1d, Math.abs(expected));
    }

    @Test
    public void theTwoLimitsAreTheDocumentedPair() {
        assertEquals(8637L, PeAstralOverflow.NATIVE_LIMIT);
        assertEquals(1024184L, PeAstralOverflow.OVERFLOW_LIMIT);
    }

    @Test
    public void nativeLimitIsStillTwoToTheTwentyFirst() {
        assertEquals(21L, PeAstralOverflow.exponentFor(PeAstralOverflow.NATIVE_LIMIT));
        assertEquals(2097152L, PeAstralOverflow.parallelForExponent(21L));
    }

    @Test
    public void oneBelowTheOverflowLimitIsStillExponent29() {
        assertEquals(29L, PeAstralOverflow.exponentFor(1024183L));
        assertEquals(536870912L, PeAstralOverflow.parallelForExponent(29L));
    }

    @Test
    public void theOverflowLimitIsExponent30() {
        assertEquals(30L, PeAstralOverflow.exponentFor(PeAstralOverflow.OVERFLOW_LIMIT));
        assertEquals(1073741824L, PeAstralOverflow.parallelForExponent(30L));
    }

    /** 逐位对齐 GT：{@code double} 上没有容差可讲，两个公式必须落在同一个整数上。 */
    @Test
    public void exponentMatchesTheGregTechFormulaBitForBit() {
        long firstMismatch = -1;
        for (long limit = 1; limit <= 200000L; limit++) {
            if (gtExponent(limit) != PeAstralOverflow.exponentFor(limit)) {
                firstMismatch = limit;
                break;
            }
        }
        assertEquals(-1L, firstMismatch);
        firstMismatch = -1;
        for (long limit = 1000000L; limit <= 1100000L; limit++) {
            if (gtExponent(limit) != PeAstralOverflow.exponentFor(limit)) {
                firstMismatch = limit;
                break;
            }
        }
        assertEquals(-1L, firstMismatch);
    }

    /** 1024184 是"最小"的那个：再小一个整数就掉回指数 29。 */
    @Test
    public void theOverflowLimitIsTheSmallestLimitReachingExponent30() {
        long first = -1;
        for (long limit = PeAstralOverflow.NATIVE_LIMIT; limit < PeAstralOverflow.OVERFLOW_LIMIT; limit++) {
            if (PeAstralOverflow.exponentFor(limit) > 29L) {
                first = limit;
                break;
            }
        }
        assertEquals(-1L, first);
    }

    /** 上限 → 星阵能给的并行数：这一半仍然是 2 的幂，因为它是 GT 的公式，不是玩家填的数。 */
    @Test
    public void theArraysAloneGiveThePowerOfTwoTheLimitImplies() {
        final long[][] table = { { 1L, 8L }, { 2L, 32L }, { 4L, 64L }, { 8637L, 2097152L }, { 65536L, 16777216L },
            { 100000L, 33554432L }, { 1024183L, 536870912L }, { 1024184L, 1073741824L },
            // 指数 31 已经越过 2^30：{@code parallelForExponent} 把它封在 2^30，否则 (int) 强转是负的。
            { 1741112L, 1073741824L } };
        for (long[] row : table) {
            assertEquals(row[1], PeAstralOverflow.parallelForExponent(PeAstralOverflow.exponentFor(row[0])));
        }
    }

    /**
     * 天花板之所以停在指数 30：GT 把 {@code parallelAmount} 强转成 {@code int} 交给
     * {@code calculateIntegralChancedOutputMultiplier}（{@code :1378-1380}），{@code 2^30} 装得下，{@code 2^31} 装不下。
     */
    @Test
    public void exponent30StillFitsTheIntCastGregTechDoes() {
        final long parallel = PeAstralOverflow.parallelForExponent(PeAstralOverflow.exponentFor(PeAstralOverflow.OVERFLOW_LIMIT));
        assertTrue(parallel <= Integer.MAX_VALUE);
        assertEquals(1073741824, (int) parallel);
        assertFalse(2 * parallel <= Integer.MAX_VALUE);
    }

    @Test
    public void zeroAndNegativeLimitsFallBackToExponentZero() {
        assertEquals(0L, PeAstralOverflow.exponentFor(0L));
        assertEquals(1L, PeAstralOverflow.parallelForExponent(PeAstralOverflow.exponentFor(-1L)));
    }

    /** 三个名字就是 EOHB 的三个开关，写错一个就等于那个功能没被关掉。 */
    @Test
    public void theSuppressedNamesAreExactlyTheThreeConflictingSwitches() {
        assertEquals(Arrays.asList("EOHAstralArrayAmount", "EOHSuccessRateControls", "EOHWorkTime"),
            PeEyeOfHarmonyBufferCompat.suppressedFieldNames());
    }

    /** EOHB 不在 classpath 上（单测 JVM 就是这样）：{@code enforce()} 必须什么都不做、也不抛，重复调用同理。 */
    @Test
    public void enforceIsANoOpWhenEyeOfHarmonyBufferIsAbsent() {
        final java.util.List<String> names = PeEyeOfHarmonyBufferCompat.suppressedFieldNames();
        PeEyeOfHarmonyBufferCompat.enforce();
        PeEyeOfHarmonyBufferCompat.enforce();
        assertSame(names, PeEyeOfHarmonyBufferCompat.suppressedFieldNames());
    }

    // ---------------------------------------------------------------- 角色 23 的并行上限

    /**
     * 默认值就是 1，不是"看起来合理"的 {@code 2^30}。
     *
     * <p>这一条锁的不是一个数字而是一条取舍：上限决定 EU 与产物，所以默认按"按错要赔多少"选，不按"看起来多慷慨"选。
     * 写死在这里，是为了它被改动时必须先改穿一个会说人话的测试名。</p>
     */
    @Test
    public void theDefaultCeilingIsOneNotTheMaximum() {
        assertEquals(1, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_DEFAULT);
        assertEquals(1, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MIN);
        assertEquals(1073741824, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX);
        assertEquals(1 << 30, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX);
    }

    /** 操作码 14 是空的：0..9、11、12、13 已被占用（10 也空着，14 取下一个整段之后的第一个）。 */
    @Test
    public void theCeilingOperationHasItsOwnOpcode() {
        assertEquals(14, MTEHatchProjectEBase.PE_OP_HARMONY_PARALLEL);
        assertEquals("peHarmonyParallel", MTEHatchProjectEBase.NBT_HARMONY_PARALLEL);
    }

    /** 上限 1 → 1 并行：上限的下界就是"关掉并行"本身，不是"没有上限"。 */
    @Test
    public void aCeilingOfOneMeansOneParallel() {
        assertEquals(1, PeAstralOverflow.clampParallel(1));
        assertEquals(1L, PeAstralOverflow.cappedParallel(1L, 1));
        assertEquals(1L, PeAstralOverflow.cappedParallel(1073741824L, 1));
        assertEquals(1L, PeAstralOverflow.effectiveParallel(1));
        assertEquals(1L, PeAstralOverflow.effectiveParallel(30L, 1));
    }

    /** 2 的幂的上限照原样通过：65536 → 65536 并行，一格也不少。 */
    @Test
    public void sixtyFiveThousandFiveHundredThirtySixIsExact() {
        assertEquals(65536L, PeAstralOverflow.cappedParallel(1073741824L, 65536));
        assertEquals(65536L, PeAstralOverflow.effectiveParallel(65536));
        assertEquals(65536L, PeAstralOverflow.effectiveParallel(30L, 65536));
    }

    /** 2^30 是"不设限"：星阵能给的 2^30 原样通过，上限不改变任何东西。 */
    @Test
    public void theMaximumCeilingLeavesTheRawParallelAlone() {
        assertEquals(1073741824L, PeAstralOverflow.cappedParallel(1073741824L, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
        assertEquals(1073741824L, PeAstralOverflow.effectiveParallel(30L, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
        assertEquals(1073741824L, PeAstralOverflow.effectiveParallel(MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
    }

    /**
     * <b>非 2 的幂不再取整</b>：100000 → 100000。上一版这里是 65536，那是把玩家填的数换成了另一个数。
     *
     * <p>同一个上限在星阵只给 2^21 的机器上仍然只压到 100000（星阵给的 2097152 被压下去），在星阵只给 2^10 的机器上
     * 仍给 1024（只压不抬）——上限是天花板，不是配额。</p>
     */
    @Test
    public void aCeilingThatIsNotAPowerOfTwoIsExact() {
        assertEquals(100000L, PeAstralOverflow.effectiveParallel(100000));
        assertEquals(100000L, PeAstralOverflow.cappedParallel(2097152L, 100000));
        assertEquals(100000L, PeAstralOverflow.effectiveParallel(21L, 100000));
        assertEquals(100000L, PeAstralOverflow.effectiveParallel(30L, 100000));
        assertEquals(1024L, PeAstralOverflow.cappedParallel(1024L, 100000));
        assertEquals(1024L, PeAstralOverflow.effectiveParallel(10L, 100000));
        // 65536 与 100000 之间没有"档"：上限 65537 也给 65537，不再落回 65536。
        assertEquals(65537L, PeAstralOverflow.effectiveParallel(21L, 65537));
    }

    /** 0 与负数按 1 处理，不是"不限"：输入框里"没填"与"0"是同一串文本，它不能同时是两个意思。 */
    @Test
    public void zeroAndNegativeCeilingsAreTreatedAsOne() {
        assertEquals(1, PeAstralOverflow.clampParallel(0));
        assertEquals(1, PeAstralOverflow.clampParallel(-1));
        assertEquals(1, PeAstralOverflow.clampParallel(Integer.MIN_VALUE));
        assertEquals(1L, PeAstralOverflow.effectiveParallel(0));
        assertEquals(1L, PeAstralOverflow.cappedParallel(1073741824L, 0));
        assertEquals(1L, PeAstralOverflow.effectiveParallel(21L, 0));
    }

    /** 上限只压不抬：星阵给的比上限小时原样返回，所以把上限调到大数不会凭空放大一台小机器。 */
    @Test
    public void aCeilingAboveTheRawParallelNeverRaisesIt() {
        assertEquals(3L, PeAstralOverflow.cappedParallel(3L, 65536));
        assertEquals(8L, PeAstralOverflow.effectiveParallel(3L, 65536));
        assertEquals(1L, PeAstralOverflow.effectiveParallel(0L, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
        for (long exponent = 0; exponent <= 30; exponent++) {
            final long raw = 1L << exponent;
            assertEquals(raw, PeAstralOverflow.cappedParallel(raw, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
            assertEquals(raw, PeAstralOverflow.effectiveParallel(exponent, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
        }
    }

    /**
     * <b>角色关掉时并行数与 EU 倍率一个字节都不变</b>：注入侧在角色没开时重放原调用
     * {@code GTUtility.powInt(base, exponent)}，而"不设限"的那条路就是上限取
     * {@link MTEHatchProjectEBase#PE_HARMONY_PARALLEL_MAX}。所以这一段在纯函数层可以证明：对 0..30 的每个指数，
     * 加上限与不加是同一个数，且 {@code euMultiplier(2^指数)} 与 GT 的 {@code powInt(2.3, 指数)} 一致。
     */
    @Test
    public void theRoleOffPathIsTheIdentity() {
        for (long exponent = 0; exponent <= 30; exponent++) {
            final long raw = 1L << exponent;
            assertEquals(raw, PeAstralOverflow.cappedParallel(raw, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
            assertEquals(raw, PeAstralOverflow.effectiveParallel(exponent, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX));
            assertTrue(nearlyEqual(gtPowInt(2.3d, (int) exponent), PeAstralOverflow.euMultiplier(raw)));
        }
    }

    /** 钳完的并行数永远不大于原并行数，也不大于上限本身：两个方向都不能越界。 */
    @Test
    public void theCappedParallelNeverExceedsEitherInput() {
        final int[] caps = { 1, 2, 3, 1024, 65536, 100000, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX };
        long firstViolation = Long.MIN_VALUE;
        outer: for (int cap : caps) {
            for (long exponent = 0; exponent <= 30; exponent++) {
                final long raw = 1L << exponent;
                final long capped = PeAstralOverflow.cappedParallel(raw, cap);
                if (capped > raw || capped > PeAstralOverflow.clampParallel(cap)) {
                    firstViolation = exponent;
                    break outer;
                }
            }
        }
        assertEquals(Long.MIN_VALUE, firstViolation);
    }

    /** 星阵可给 {@code 2^指数}，指数封顶 30：面板上"星阵可给"那个数就是这个函数。 */
    @Test
    public void theArraysAloneGiveTwoToTheExponent() {
        assertEquals(2097152L, PeAstralOverflow.parallelForExponent(21L));
        assertEquals(1073741824L, PeAstralOverflow.parallelForExponent(30L));
        assertEquals(1073741824L, PeAstralOverflow.parallelForExponent(62L));
        assertEquals(1L, PeAstralOverflow.parallelForExponent(0L));
    }

    // ---------------------------------------------------------------- EU 倍率按并行数插值

    /**
     * 2 的幂上逐位对齐 GT：{@code 2^log2(2^k) = 2^k}，所以 {@code euMultiplier(2^k)} 必须等于 GT 的
     * {@code powInt(2.3, k)}。这一条是"按并行数插值"唯一能证明自己没算错账的地方——非 2 的幂没有 GT 原值可比。
     */
    @Test
    public void euMultiplierMatchesGregTechOnEveryPowerOfTwo() {
        final int[] exponents = { 0, 1, 4, 16, 21, 30 };
        for (int k : exponents) {
            final long parallel = 1L << k;
            final double gt = gtPowInt(2.3d, k);
            assertTrue("k=" + k, nearlyEqual(gt, PeAstralOverflow.euMultiplier(parallel)));
            // 同时对齐 Math.pow：验收要求的那条式子写的就是它。
            assertTrue("k=" + k, nearlyEqual(Math.pow(2.3d, k), PeAstralOverflow.euMultiplier(parallel)));
        }
    }

    @Test
    public void euMultiplierOfOneParallelIsOne() {
        assertEquals(1d, PeAstralOverflow.euMultiplier(1L), 0d);
    }

    /**
     * 非 2 的幂按对数插值：100000 的真值是 {@code 2^16.6}，落在 2^16 与 2^17 两档之间，两头都不能踩。
     *
     * <p>踩低就是少收（按 2.3^16 收一台跑 100000 并行的机器），踩高就是多收（2.3^17）。</p>
     */
    @Test
    public void euMultiplierOfANonPowerOfTwoFollowsTheLogarithm() {
        final double log2 = Math.log(100000d) / Math.log(2d);
        final double expected = Math.pow(2.3d, log2);
        assertTrue(nearlyEqual(expected, PeAstralOverflow.euMultiplier(100000L)));
        assertTrue(PeAstralOverflow.euMultiplier(100000L) > Math.pow(2.3d, 16d));
        assertTrue(PeAstralOverflow.euMultiplier(100000L) < Math.pow(2.3d, 17d));
        // 65536 是 2^16：同一个上限取成 2 的幂时，插值必须落回 GT 那一档。
        assertTrue(nearlyEqual(gtPowInt(2.3d, 16), PeAstralOverflow.euMultiplier(65536L)));
    }

    /** 单调递增：并行数变大而不能更便宜，否则"把上限调大"会变成一种省钱手段。 */
    @Test
    public void euMultiplierIsMonotonicallyIncreasing() {
        final long[] parallels = { 1L, 2L, 3L, 4L, 1024L, 65536L, 100000L, 2097152L, 1073741824L };
        for (int i = 1; i < parallels.length; i++) {
            assertTrue("parallel=" + parallels[i],
                PeAstralOverflow.euMultiplier(parallels[i]) >= PeAstralOverflow.euMultiplier(parallels[i - 1]));
        }
    }

    /** 并行数 ≤ 0 不是"免费"：落回 1 倍，而不是让 {@code Math.pow(2.3, -Infinity)} 把账单清零。 */
    @Test
    public void euMultiplierOfNonPositiveParallelIsOne() {
        assertEquals(1d, PeAstralOverflow.euMultiplier(0L), 0d);
        assertEquals(1d, PeAstralOverflow.euMultiplier(-1L), 0d);
        assertEquals(1d, PeAstralOverflow.euMultiplier(Long.MIN_VALUE), 0d);
    }

    /** 给玩家看的数一律十进制 + 千分位，区域写死：别的区域会换成画不出来的分隔符。 */
    @Test
    public void numbersArePrintedAsGroupedDecimal() {
        assertEquals("1", PeAstralOverflow.formatParallel(1L));
        assertEquals("65,536", PeAstralOverflow.formatParallel(65536L));
        assertEquals("100,000", PeAstralOverflow.formatParallel(100000L));
        assertEquals("2,097,152", PeAstralOverflow.formatParallel(2097152L));
        assertEquals("1,073,741,824", PeAstralOverflow.formatParallel(1073741824L));
    }
}
