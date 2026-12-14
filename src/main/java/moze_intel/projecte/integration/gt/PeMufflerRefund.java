package moze_intel.projecte.integration.gt;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 角色 7（消声仓，{@link HatchRole#MUFFLER}，<b>ordinal 6</b>）在 v4-b 下的<b>数值表与纯算术</b>：三档减污千分比、
 * 三档触发概率万分数、三档返还率千分比，以及这三个数的三次纯算术。
 *
 * <p><b>为什么单独一个类，而且一个 Forge/GT 类型都不 import。</b>这两条判定都长在服务端的热路径上（每次配方结算
 * 各一次），但它们本身只是查表和乘除。放在这里之后 {@code src/test/java} 的 JUnit 能直接调用，不需要注册表、不需要
 * 启动游戏、不构造 {@code ItemStack}——数字被改错时先被测试拦住，而不是等进游戏面对一个"1% 概率怎么都不触发"的
 * 消声仓（同 {@link PeAirIntakeRules} / {@link PeHatchArithmetic} 的分工）。</p>
 *
 * <p><b>为什么掷骰的随机源不在这个类里。</b>PLAN §0.0 HOLD 1 v4-b 要求"完全随机的一次判定"，点名 GT 自己的
 * {@code gregtech.api.objects.XSTR}，不许 {@code Math.random()}、也不许"计数到第 N 批"这种确定性替代。随机源是
 * 上游类型，进来就破坏了本类的可测试性——所以本类只收<b>已经掷出来的点数</b>（{@code roll}），由
 * {@code MTEHatchProjectEBase#pe$onInputsConsumed(ItemStack[])} 在注入点用
 * {@code XSTR.XSTR_INSTANCE.nextInt(PE_PERMYRIAD)} 产生。{@link #pe$rollPermyriad()} 是给调试/单测的一个方便源，
 * <b>不是</b>产品路径：产品路径必须是 XSTR（见方法注释）。</p>
 *
 * <p><b>三套单位，别互相代入。</b>减污与返还率是<b>千分比</b>（{@code 1000} = 100%），触发概率是<b>万分数</b>
 * （{@code 10000} = 100%）。分母常量写在这里（{@link #PE_PERMILLE} / {@link #PE_PERMYRIAD}），调用方不要自己写
 * {@code 1000}/{@code 10000} 字面量。</p>
 *
 * <p><b>v4-b 的语义（与已作废的 v4 累计版的分界）。</b>命中 → 按<b>本批实际被消耗的</b>物品输入乘以返还率，
 * 逐物品类型 {@code floor}，余数<b>丢弃、不跨批累计</b>。所以期望值极低（暗 0.001%、红 0.0125%、天界 0.05%），
 * 但单次命中在超大并行批次上是一整坨——"平时看不见、后期很有用"。不需要账本、不需要 NBT 键。</p>
 */
public final class PeMufflerRefund {

    private PeMufflerRefund() {}

    // ---------------------------------------------------------------- 分母

    /** 千分比的分母：{@code 1000} = 100%。减污与返还率用它。 */
    public static final int PE_PERMILLE = 1000;
    /** 万分数的分母：{@code 10000} = 100%。触发概率用它。 */
    public static final int PE_PERMYRIAD = 10000;

    // ---------------------------------------------------------------- 减污（固定比例，PLAN §0 第 2 条）

    /** 减污钩子的"沿用 GT 档位公式"返回值：基类默认，也是所有未覆写方块的答案。 */
    public static final int PE_REDUCE_PERMILLE_PARENT = -1;
    /** 暗物质档：减污 75%，即排放 {@code 1000-750 = 250}‰。 */
    public static final int PE_REDUCE_PERMILLE_DARK = 750;
    /** 红物质档：减污 87.5%，即排放 125‰。 */
    public static final int PE_REDUCE_PERMILLE_RED = 875;
    /** 泛银河档：减污 100%，排放 0——主机不再积累污染。 */
    public static final int PE_REDUCE_PERMILLE_PAN = 1000;

    // ---------------------------------------------------------------- 触发概率（v4-b，万分比）

    /** 概率钩子的"不触发"返回值：基类默认，也是所有未覆写方块（角色 7 关掉）的答案。 */
    public static final int PE_CHANCE_PERMYRIAD_OFF = 0;
    /** 暗物质档：1% = 100/10000。 */
    public static final int PE_CHANCE_PERMYRIAD_DARK = 100;
    /** 红物质档：2.5% = 250/10000。 */
    public static final int PE_CHANCE_PERMYRIAD_RED = 250;
    /** 泛银河档：5% = 500/10000。 */
    public static final int PE_CHANCE_PERMYRIAD_PAN = 500;

    // ---------------------------------------------------------------- 返还率（v4-b，千分比）

    /** 返还率钩子的"不返还"返回值：基类默认。 */
    public static final int PE_REFUND_PERMILLE_OFF = 0;
    /**
     * 暗物质档：<b>0.1% = 1‰</b>（同一组比例的万分比写法是 {@code 10}，即 {@code 10/10000}）。
     *
     * <p><b>为什么是 1 而不是 10。</b>PLAN §0.0 HOLD 1 v4-b 把三档返还率定成 <b>0.1% / 0.5% / 1%</b>，并给了期望值
     * 对账：暗物质 1% 概率 × 0.1% 返还 = 每批 <b>0.001%</b>。{@code 10‰} 是 1%，那会让实际返还比规格大十倍
     * （10‰ × 1% = 0.01%/批）。所以本类按<b>千分比</b>存（方法与钩子的名字都是 permille），要按万分比看就是
     * {@code 10 / 50 / 100}。</p>
     */
    public static final int PE_REFUND_PERMILLE_DARK = 1;
    /** 红物质档：<b>0.5% = 5‰</b>（万分比写法 50）。 */
    public static final int PE_REFUND_PERMILLE_RED = 5;
    /** 泛银河档：<b>1% = 10‰</b>（万分比写法 100）。 */
    public static final int PE_REFUND_PERMILLE_PAN = 10;

    // ---------------------------------------------------------------- 纯函数

    /**
     * 掷骰判定：{@code roll ∈ [0, PE_PERMYRIAD)} 时，{@code roll < chancePermyriad} 即命中。
     *
     * <p><b>边界是契约。</b>{@code roll == 0} 命中、{@code roll == chance-1} 命中、{@code roll == chance} 不命中，
     * 所以 1%（{@code chance=100}）的命中率正好是 {@code 100/10000}。概率 {@code <= 0} 恒不命中；
     * {@code >= PE_PERMYRIAD} 恒命中（大于分母的值在测试/调试开关里出现，语义上就是"必中"）。
     * 负的 {@code roll} 不命中：{@code nextInt} 不会给它，给了也当"这一批没有骰子"。</p>
     *
     * <p><b>接在哪。</b>产品路径是 {@code MTEHatchProjectEBase#pe$onInputsConsumed(ItemStack[])}：它用
     * {@code XSTR.XSTR_INSTANCE.nextInt(PE_PERMYRIAD)} 产生 {@code roll}，并且只在"角色开启 + 本批差量非空"时才掷
     * （PLAN §0.0 HOLD 1 的实现接入点第 3 条），避免空转的检查白白消耗 GT 的随机序列。调试开关
     * {@code GTHatchConfig.mufflerForceTrigger()} 为真时直接传 {@code 0}（必中），概率表本身不动。</p>
     */
    public static boolean pe$triggered(int roll, int chancePermyriad) {
        if (chancePermyriad <= 0) return false;
        if (chancePermyriad >= PE_PERMYRIAD) return true;
        return roll >= 0 && roll < chancePermyriad;
    }

    /**
     * 一次返还量：{@code floor(consumed × permille / 1000)}，<b>长整型</b>，逐物品类型调用一次。
     *
     * <p><b>为什么是 long。</b>2³¹ 并行 × 64 份输入时 {@code perCopy × P} 早就越过 int（PLAN §0.0 HOLD 1 的实现接入点
     * 第 4 条），乘法必须在 long 里做完，回写栈大小的一步才由调用方 saturate 回 int。{@code consumed == 0} 自然答
     * {@code 0}（"这一批没消耗"），{@code permille <= 0} 也答 {@code 0}（"这一档不返还"）。负的 {@code consumed}
     * 不会被提前截成 0：它走 {@code floorDiv}，所以语义唯一（见下一条）。</p>
     *
     * <p><b>为什么是 {@link Math#floorDiv(long, long)}。</b>PLAN 定的是"逐类型向下取整、余数丢弃、不跨批累计"。
     * 非负输入下 floorDiv 与整除同义，写 floorDiv 是为了让<b>负</b>输入也有唯一答案（{@code -1} 而不是靠
     * {@code /} 的向零截断说清楚），并让单测能钉住这个语义。调用方不要自己再包一层取整。</p>
     */
    public static long pe$refund(long consumed, int permille) {
        if (permille <= 0) return 0L;
        return Math.floorDiv(consumed * (long) permille, (long) PE_PERMILLE);
    }

    /**
     * <b>一整个批次的返还量：每种物品一枚，逐类型取整。</b>{@code out[i]} 就是 {@code pe$refund(consumed[i], permille)}，
     * 只做"批量"这件事，不引入任何一个额外规则——所以这里的结果与调用方自己循环调用 {@link #pe$refund(long, int)}
     * 逐项相等，与<b>合计之后</b>再取整<b>不</b>相等（见下面那条）。
     *
     * <p><b>为什么不能先合计再取整。</b>v4-b 定的是"逐物品类型向下取整、余数丢弃、不跨批累计"（PLAN §0.0 HOLD 1
     * 第 2 步）。三类各 1500 枚、返还 1‰ 时：逐类型 = 1 + 1 + 1 = <b>3</b>，而合计 4500 枚取整 = 4——后者等于拿余数
     * 去凑整，正好是规格说不许的那件事。所以这个函数按类型各自 floor，{@code 3} 就是唯一答案；单测
     * （{@code PeMufflerRefundTest#refundPerTypeBeatsOneRoundingOfTheTotal}）把这条钉住。</p>
     *
     * <p><b>{@code null} 与空数组。</b>答空数组而不是 {@code null}：调用方拿到的永远是"可以 foreach 的东西"，少一处
     * 空判就不会多一处 NPE；长度为 0 与"这一批没消耗"同义。</p>
     */
    public static long[] pe$refundAll(long[] consumed, int permille) {
        if (consumed == null || consumed.length == 0) return new long[0];
        final long[] out = new long[consumed.length];
        for (int i = 0; i < consumed.length; i++) out[i] = pe$refund(consumed[i], permille);
        return out;
    }

    /**
     * 减污后的<b>排放量</b>：{@code pollution × (1000 - permille) / 1000}，截断。
     *
     * <p>名字与 GT 的 {@code calculatePollutionReduction} 一致地指"还剩下多少要排出去"（{@code MTEHatchMuffler}
     * 返回的正是这个数，直接喂给 {@code Pollution.addPollution}），所以 <b>{@code permille=1000} 答 0</b>，
     * {@code permille=875} 把 10000 变成 1250，而不是 8750。</p>
     *
     * <p>负数（{@code PE_REDUCE_PERMILLE_PARENT = -1}）原样返回：那是"沿用 GT 档位公式"的暗号，调用方按
     * {@code < 0} 分支处理，绝不能把 {@code -1} 当成"减污 -0.1%"。大于 1000 的值同样按 1000 收拾
     * （多减的只能是"全减干净"，不是负排放——{@code Pollution.addPollution} 收到负数是倒着清污染）。</p>
     */
    public static int pe$applyReduction(int pollution, int permille) {
        if (permille < 0) return pollution;
        final int clamped = Math.min(permille, PE_PERMILLE);
        return (int) ((long) pollution * (long) (PE_PERMILLE - clamped) / (long) PE_PERMILLE);
    }

    /**
     * 一个 {@code [0, PE_PERMYRIAD)} 的点数，<b>只给调试与单测</b>用。
     *
     * <p><b>产品路径不要用它。</b>PLAN §0.0 HOLD 1 v4-b 明写随机源必须是 GT 的 {@code XSTR}（"不要
     * {@code Math.random()}"）：{@code XSTR} 是可复现的、别的 GT 逻辑也在用的序列，而这个方法是 JVM 的
     * {@link ThreadLocalRandom}，拿它对不上任何日志。之所以还是放在这个类里，是为了让"命中一次会返还多少"能在
     * 没有 Forge 的测试 JVM 里走完整条链（{@link #pe$triggered(int, int)} → {@link #pe$refund(long, int)}）。</p>
     */
    public static int pe$rollPermyriad() {
        return ThreadLocalRandom.current()
            .nextInt(PE_PERMYRIAD);
    }
}
