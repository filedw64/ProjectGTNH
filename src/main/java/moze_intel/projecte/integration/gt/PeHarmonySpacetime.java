package moze_intel.projecte.integration.gt;

/**
 * 无量鸿蒙仓（角色 23）给鸿蒙之眼补出的那一份时空。
 *
 * <p><b>GT 原本只在失败时出时空。</b>{@code MTEEyeOfHarmony#outputFailedChance}（{@code :1444-1451}）把"没成功的
 * 那部分并行"折算成熔融时空：
 * {@code (long) ((successChance * 14,400 * powInt(2, 火箭等级 + 1)) * failedParallelAmount)}，
 * 而 {@code failedParallelAmount = parallelAmount - successfulParallelAmount}（{@code :1445}）。
 * 整批成功时这个数是 0，一滴都不出——这正是本类要补的那一格：失败的那部分仍由 GT 自己出，成功的那部分按同一个公式
 * 由本类算出来，两份合起来正好是"整批并行 × 单位量"，于是角色开着时无论配方成功还是失败都有时空。</p>
 *
 * <p><b>口径必须与 GT 逐位同式。</b>两份时空进的是同一个 ME 输出仓、同一种流体，玩家会把它们加起来当一次配方的账。
 * 只要有一处口径不同（漏乘 14,400、把 {@code 2^(等级+1)} 写成 {@code 2^等级}、先把并行数取整），
 * "合计 = 整批并行 × 单位量"就永远对不上，而对不上时没人能分辨是功能坏了还是本来就这么设计。所以乘法的结合顺序也
 * 照抄 GT：{@code double} 从左到右结合，写成 {@code (成功率 * 14,400 * 2^n) * 并行数}，换一个结合顺序就可能差最后一位。</p>
 *
 * <p><b>为什么单开一个类。</b>与 {@link PeAstralOverflow} 同一个理由：算式要能被纯 JVM 单测逐位比对，而单测里没有 GT 的
 * {@code GTUtility}、也不该启动游戏。注入侧因此只剩"问一个数"，两条产出路径不会各自长出一份 14,400。</p>
 *
 * <p><b>溢出由 {@code double -> long} 的窄化转换接住，不是这里写的判断。</b>那个转换在超出范围时给
 * {@code Long.MAX_VALUE}（{@code NaN} 给 0），GT 那一行 {@code (long) (...)} 用的就是它；本类照同一个写法，
 * 所以超限时两边一起停在 {@code Long.MAX_VALUE}，不会有一边绕成负数。</p>
 *
 * <p><b>成功率 0% 就是 0 L，这是 GT 的口径。</b>公式乘的就是成功率，0% 的机器连 GT 自己的失败时空都是 0。
 * 无量鸿蒙仓允许把成功率设到 0（面板范围 0..100%，{@code MTEHatchProjectEBase#pe$harmonyChance}），
 * 那是拿产量换时长，不是"反正必出时空"——本类不绕过这一条。</p>
 */
public final class PeHarmonySpacetime {

    /** GT 的 {@code MOLTEN_SPACETIME_PER_FAILURE_TIER}（{@code MTEEyeOfHarmony.java:102}）：每份并行的基准量，L。 */
    public static final long MOLTEN_SPACETIME_PER_FAILURE_TIER = 14_400L;

    /** {@code double} 能精确表示的 2 的最大指数：GT 的 {@code powInt} 在 {@code exp > 1023} 时给正无穷（{@code GTUtility.java:4733}）。 */
    private static final long MAX_EXACT_EXPONENT = 1023L;

    /** 最小的非零 {@code double} 是 {@code 2^-1074}，再往下只能给 0，与 GT 的 {@code 1 / powBySquaring(...)} 同值。 */
    private static final long MIN_EXACT_EXPONENT = -1074L;

    private PeHarmonySpacetime() {}

    /**
     * 成功的那部分并行该额外产出的熔融时空，单位 L；没有成功并行时是 0。
     *
     * <p>参数逐个对应 GT 在 {@code outputFailedChance} 里用到的三样东西，注入侧照抄字段即可：
     * {@code successChance} 是 GT 已经过 {@code recipeChanceCalculator()} 的成功率（{@code :1439}，
     * 也就是角色 21/23 交上来的那个值），{@code rocketTier} 是配方等级（{@code :1442}），
     * {@code successfulParallel} 是本次真正成功的并行数（{@code :1196}）。</p>
     */
    public static long amountFor(double successChance, long rocketTier, long successfulParallel) {
        if (successfulParallel <= 0L) return 0L;
        if (!(successChance > 0d)) return 0L;
        return (long) (successChance * MOLTEN_SPACETIME_PER_FAILURE_TIER
            * powerOfTwo(rocketTier + 1L)
            * successfulParallel);
    }

    /**
     * {@code 2^exponent}，与 {@code GTUtility.powInt(2.0d, exponent)}（{@code GTUtility.java:4731-4733}）同值。
     *
     * <p>底数 2 在 GT 那边不是循环乘出来的：{@code powBySquaring} 对底数 2 直接按 {@code double} 的指数位拼出结果
     * （{@code (exp + 1023L) << 52}）。{@code Math.scalb(1d, exponent)} 拼的是同一个位模式，所以这里逐位相同，
     * 而单测不必加载 GT：{@code 2^n} 的翻倍性质由 {@code 14,400 << (n)} 独立对照。</p>
     */
    private static double powerOfTwo(long exponent) {
        if (exponent > MAX_EXACT_EXPONENT) return Double.POSITIVE_INFINITY;
        if (exponent < MIN_EXACT_EXPONENT) return 0d;
        return Math.scalb(1d, (int) exponent);
    }
}
