package moze_intel.projecte.integration.gt;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * 无量鸿蒙仓把鸿蒙之眼的星阵上限从 8637 抬到 1024184，以及"上限 → 并行数 / EU 倍率"这一段纯算术。
 *
 * <p><b>为什么单开一个类。</b>GT 的 {@code ASTRAL_ARRAY_LIMIT} 是 {@code private static final long}
 * （{@code MTEEyeOfHarmony.java:126}），javac 已经把它内联成三处 {@code ldc2_w}，注入侧只能改指令、改不了数值来源；
 * 而"角色开不开 → 用哪个上限"在 {@code processRecipe} 与 {@code getInfoData} 两处都要问一遍。把上限与判定收在这里，
 * 注入侧就只剩"问一个数"，两个注入点不会各自长出一份 8637。</p>
 *
 * <p><b>1024184 是怎么来的。</b>GT 的并行指数是 {@code floor(ln(8 × min(星阵数, 上限)) / ln 1.7)}
 * （{@code :1262-1264}），星阵能给的并行数是 {@code 2^指数}。指数 30 要求 {@code 8L >= 1.7^30 = 8193465.72...}，
 * 即 {@code L >= 1024183.2157}：{@code L = 1024183} 只到指数 29（536870912），{@code 1024184} 才是指数 30 的最小
 * 整数上限（{@code 8 × 1024184 = 8193472 > 8193465.72}）。原生 {@code 8637} 走同一个公式得到 21
 * （{@code 8 × 8637 = 69096}）。</p>
 *
 * <p><b>天花板为什么停在指数 30。</b>不是公式的上限，是 GT 的收款口：{@code :1378-1380} 把
 * {@code (int) (10000 × 成功率)} 与 {@code (int) parallelAmount} 一起交给
 * {@code calculateIntegralChancedOutputMultiplier}，{@code 2^30 = 1073741824} 仍装得进 {@code int}，
 * {@code 2^31} 就装不下。再往上抬只会让 {@code parallelAmount} 溢出成负数，所以指数取到 30 为止。</p>
 *
 * <p><b>工具提示不在这一版里。</b>{@code createTooltip}（{@code :1056}）也写着 8637，但它在物品注册时生成一次静态串：
 * 按角色改它就必须生成两份物品说明，没开无量鸿蒙的存档同样会看到 1024184。所以工具提示保持原样，
 * 动态上限只作用于运行期与 HUD（{@code getInfoData}）——工具提示上的 8637 是"原生上限"的说明，不是本机当前上限。</p>
 *
 * <p><b>并行上限（角色 23 的第 4 个参数）默认 1，是刻意的。</b>它钳的是并行数，而并行数同时是 EU 账单、恒星等离子体需求
 * 与产物数量的倍率，所以默认值按"按错要赔多少"选，不按"看起来多慷慨"选：默认 1 意味着一台升级上来的机器只会单并行跑，
 * 而这一点在面板上就明写着（那三个数：上限 / 星阵可给 / 生效），玩家把上限调大才会吃到星阵的并行。调大是玩家的决定，
 * 不是这个构建替他做的决定——反过来一个"信任公式"的默认会让一台还没人看过的机器把一份没核对过的配方乘上 2^30。</p>
 *
 * <p><b>上限就是精确并行数，不向下取整到 2 的幂。</b>玩家填 100000，机器就跑 100000 并行：{@code 2^指数} 是 GT 的写法，
 * 不是玩家填的那个数的定义域，把一个"上限"悄悄缩成 65536 等于替玩家改了他的设定。代价是 GT 的 EU 倍率那一处
 * {@code powInt(2.3, 指数)} 必须同时按并行数插值，见 {@link #euMultiplier}：只把 {@code parallelAmount} 改小、指数留在
 * 21，玩家就会按 2^21 的电跑 100000 并行（多收），这正是注入侧第二个 {@code @Redirect} 存在的唯一理由。</p>
 */
public final class PeAstralOverflow {

    /** GT 的原生上限（{@code MTEEyeOfHarmony.ASTRAL_ARRAY_LIMIT}，{@code :126}），恰好给出 2^21 并行。 */
    public static final long NATIVE_LIMIT = 8637L;

    /** 无量鸿蒙仓抬到的上限：指数 30 的最小整数上限，推导见类注释。 */
    public static final long OVERFLOW_LIMIT = 1024184L;

    /** GT 的 {@code PARALLEL_FOR_FIRST_ASTRAL_ARRAY}（{@code :117}）：类型是 double，字节码里也是乘以 double。 */
    private static final double PARALLEL_FOR_FIRST_ASTRAL_ARRAY = 8;

    /** GT 的 {@code LOG_CONSTANT}（{@code :119}）：同一个表达式，所以逐位相同。 */
    private static final double LOG_CONSTANT = Math.log(1.7);

    /** GT 的 {@code POWER_INCREASE_CONSTANT}（{@code :122}）：EU 倍率的底数。 */
    private static final double POWER_INCREASE_CONSTANT = 2.3;

    /** {@code log2} 的分母。GT 取对数一律写成 {@code Math.log(x) / 常数}（{@code :1264}），这里照同一个写法。 */
    private static final double LOG_OF_TWO = Math.log(2);

    /** {@code log2(PE_HARMONY_PARALLEL_MAX)}：{@code 2^指数} 还装得进 {@code int} 的最大指数。 */
    private static final int MAX_EXPONENT = 30;

    private PeAstralOverflow() {}

    /**
     * 这台机器当前享有的星阵上限。
     *
     * <p>两个返回值就是全部行为：角色没开（或方块没装、{@code gt_hatch.cfg} 的总开关关着）拿到
     * {@value #NATIVE_LIMIT}，注入侧据此原样放行 GT 自己的循环与 {@code Math.min}；角色开了才拿到
     * {@value #OVERFLOW_LIMIT}。</p>
     */
    public static long limitFor(MTEMultiBlockBase machine) {
        return overLimit(machine) ? OVERFLOW_LIMIT : NATIVE_LIMIT;
    }

    /**
     * 本机是否享受超限：持有无量鸿蒙仓，且该角色此刻开启。
     *
     * <p>{@code moduleHost} 内部已经用 {@code pe$roleEnabled} 过滤过一次（{@code PeBigParallel.java:318}），
     * 这里的第二次判断不是冗余防御，而是把这个契约写在一眼能看见的地方：角色关掉就是 8637，
     * 与 {@code moduleHost} 将来是否放宽过滤无关。</p>
     */
    public static boolean overLimit(MTEMultiBlockBase machine) {
        final MTEHatchProjectEBase host = harmonyHost(machine);
        return host != null && host.pe$roleEnabled(HatchRole.BOUNDLESS_HARMONY);
    }

    /**
     * 这台机器身上那块无量鸿蒙仓，装不上或角色没开时 {@code null}。
     *
     * <p>注入侧要的不止"开没开"，还要那块方块上的数（并行上限、上游指数）。把查找收在这里，三处注入点就不会各自
     * 写一遍 {@code moduleHost + pe$roleEnabled}，也就不会有一处忘了问角色——而"忘了问角色"的后果不是少一个功能，
     * 是一个没装鸿蒙仓的存档被改了账。</p>
     */
    public static MTEHatchProjectEBase harmonyHost(MTEMultiBlockBase machine) {
        return machine == null ? null : PeBigParallel.moduleHost(machine, HatchRole.BOUNDLESS_HARMONY);
    }

    /**
     * GT 的并行指数公式：{@code (long) Math.floor(Math.log(8 × limit) / Math.log(1.7))}，与
     * {@code MTEEyeOfHarmony.java:1262-1264} 同式、同为 {@code double} 精度（那边是 {@code double} 常量 8.0 乘一个
     * {@code long}，这里也是），因此逐位一致。
     *
     * <p>0 与负数不是这条公式的定义域（GT 用 {@code astralArrayAmount != 0} 挡住那一支），这里回落 0，
     * 而不是让 {@code Math.log(0)} 的 {@code -Infinity} 变成 {@code Long.MIN_VALUE} 再交给 {@code 1L <<}。</p>
     */
    public static long exponentFor(long limit) {
        if (limit <= 0) return 0;
        return (long) Math.floor(Math.log(PARALLEL_FOR_FIRST_ASTRAL_ARRAY * limit) / LOG_CONSTANT);
    }

    /**
     * 星阵自己买到的并行数：{@code 2^指数}，指数封顶 {@value #MAX_EXPONENT}。
     *
     * <p>这里仍然是 2 的幂，因为这一半本来就是 GT 的公式——星阵给多少由指数决定。封顶不是防御性代码：
     * GT 的收款口把并行数转成 {@code int}，{@code 2^31} 装不下，所以指数根本到不了 31；照实封顶比让它溢出成负数
     * 更接近真值。</p>
     */
    public static long parallelForExponent(long exponent) {
        if (exponent <= 0) return 1L;
        return 1L << Math.min(exponent, MAX_EXPONENT);
    }

    /**
     * 玩家填的并行上限夹到 {@value MTEHatchProjectEBase#PE_HARMONY_PARALLEL_MIN}..{@value MTEHatchProjectEBase#PE_HARMONY_PARALLEL_MAX}。
     *
     * <p><b>全仓唯一的夹紧点。</b>{@code pe$applyFromGui}（面板提交）、{@code loadNBTData}（老存档）与
     * {@code onDescriptionPacket}（客户端那份副本）都走这一条：夹紧写在两处就一定会有一处先漂移，而漂移的那处
     * 要么让面板显示一个方块并不持有的数，要么让老存档里的 0 活下来变成"永远 1 并行"。</p>
     *
     * <p>0 与负数按最小值处理，不做"0 表示不限"的特例：{@code 0} 与"没填"在输入框里是同一串文本，给它第二个含义
     * 就变成了一个玩家看不见的模式开关。</p>
     */
    public static int clampParallel(int cap) {
        if (cap < MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MIN) return MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MIN;
        return Math.min(cap, MTEHatchProjectEBase.PE_HARMONY_PARALLEL_MAX);
    }

    /**
     * 上限之下真正能跑的并行数：{@code min(rawParallel, clampParallel(cap))}。
     *
     * <p><b>为什么钳的是并行数而不是指数。</b>GT 的 {@code parallelAmount} 只能是 {@code 2^指数}，所以"100000 并行"
     * 在用指数表达的世界里根本不存在——想要精确的 100000，就只能改 {@code parallelAmount} 本身，然后由
     * {@link #euMultiplier} 让账单读同一个数。反过来把指数钳成 {@code floor(log2(100000)) = 16} 虽然自洽，
     * 却是拿玩家的设定换自洽：上限写 100000 的存档会跑 65536 并行，面板上也印 65536，那个 100000 从此不生效。</p>
     *
     * <p>{@code rawParallel} 是 GT 算出来的 {@code 2^指数}（≥ 1），所以取 {@code min} 即"只压不抬"：
     * 上限比星阵能给的还大时原样返回，一个只攒到 2^10 星阵的机器把上限调到 2^30 也仍是 1024 并行。</p>
     */
    public static long cappedParallel(long rawParallel, int cap) {
        return Math.min(rawParallel, clampParallel(cap));
    }

    /** 还没有人量过星阵时，上限本身买到的并行数：精确值，不取整。 */
    public static long effectiveParallel(int cap) {
        return clampParallel(cap);
    }

    /**
     * 真正生效的并行数：星阵能给的 {@code 2^指数} 与上限，取小的那个。
     *
     * <p>面板上印的那个数与注入侧交给 GT 的那个数必须来自同一个函数，否则玩家会看到"生效 1073741824"
     * 而机器只跑 1 并行。返回值是精确值：{@code effectiveParallel(21, 100000)} 是 100000，不是 65536。</p>
     */
    public static long effectiveParallel(long rawExponent, int cap) {
        return cappedParallel(parallelForExponent(rawExponent), cap);
    }

    /**
     * 并行数对应的 EU 倍率：{@code max(1, 2.3^log2(parallel))}。
     *
     * <p><b>为什么按 {@code log2(并行数)} 插值，而不是按指数。</b>GT 的账单是
     * {@code powerMultiplier = max(1, powInt(2.3, 指数))}（{@code :1303}），而括号里的"指数"正是
     * {@code log2(2^指数)}。一旦并行数不再是 2 的幂，这两个量就对不上了：并行数 100000 的真值是
     * {@code 2^16.6}，按指数 21 收是 2.3^21（多收三十倍），按指数 16 收是 2.3^16（少收）。用对数把并行数换回
     * 连续的指数，恰好就是 GT 那条公式在 2 的幂上的取值，也是"按实际并行数收费"唯一自洽的写法。</p>
     *
     * <p>指数是 2 的幂时与 GT 逐位等价：{@code log2(2^k) = k}，于是 {@code pow(2.3, k)} 与
     * {@code powInt(2.3, k)} 是同一个调用。</p>
     *
     * <p>底数写死成 GT 的 {@code POWER_INCREASE_CONSTANT}（2.3，{@code :122}），不取注入点上的 {@code base} 参数：
     * 面板、单测与账单必须落在同一个公式上，而一个能改底数的邻居改的是"这一档多贵"，不是"该按哪个并行数收费"。</p>
     *
     * <p>{@code parallel <= 0} 落回 1：GT 的并行数永远 ≥ 1（{@code :1266} 那一支给的是 1），会走到这里说明上游给出了
     * 定义域外的数，而 {@code Math.pow(2.3, log2(0))} 是 0——那不是"便宜"，那是把账单清零。</p>
     */
    public static double euMultiplier(long parallel) {
        if (parallel <= 0) return 1d;
        return Math.max(1d, Math.pow(POWER_INCREASE_CONSTANT, Math.log(parallel) / LOG_OF_TWO));
    }

    /**
     * 给玩家看的数：十进制展开，千分位分组（{@code 2^21} 写成 {@code 2,097,152}）。
     *
     * <p>{@link java.util.Locale#ROOT} 是写死的：默认区域在部分语言下用不换行空格分组，而 Minecraft 的字体画不出
     * 那个字符，玩家会看到一个方框——同一个数值在两种语言下显示成两种东西，排查时最容易被当成两个数。</p>
     */
    public static String formatParallel(long value) {
        return String.format(java.util.Locale.ROOT, "%,d", value);
    }
}
