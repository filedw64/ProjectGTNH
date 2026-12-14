package moze_intel.projecte.integration.gt;

import java.util.Map;
import java.util.WeakHashMap;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * 超级仓室让<b>宿主多方块豁免"仓室数量强制要求"</b>的共享引擎：一张"哪个控制器身上挂着超级仓室"的弱表，加一次
 * "下一 tick 再来一遍"的握手。
 *
 * <p><b>为什么标记记在控制器上，而不是记在仓室上。</b>判定发生在宿主那一侧——结构检查问的是"这台机器有没有足够的
 * 输入/输出仓室"，而答案取决于这座结构上<b>有没有</b>超级仓室。但
 * {@code checkMachine} 是抽象方法（{@code MTEMultiBlockBase.java:1203}），每个宿主自己走自己的方块、自己收集自己的
 * 仓室列表，检查期间一个具体仓室实例不一定可达。控制器则是每次检查都必然在场的那个对象，所以标记的归属是控制器：
 * 谁写、谁读、谁清空都落在同一个地方，后续几个分片只 import 本类，不各自维护一份平行的表。</p>
 *
 * <p><b>为什么是 {@link WeakHashMap}。</b>键是控制器，也就是世界里的结构本身：这张表<b>不许</b>成为结构收集不掉的
 * 理由。工程内同一考虑的先例是 {@code MTEHatchProjectEBase#pe$host}，字段声明在
 * {@code MTEHatchProjectEBase.java:1308-1312}，注释写明"weak, because a controller is a structure in the world and
 * this block must never be the reason one cannot be collected"。弱表把这条反过来也钉住：结构没了条目自己消失，不需要
 * 任何卸载钩子。另外 {@code MetaTileEntity} / {@code MTEMultiBlockBase} 都没有覆写 {@code equals}/{@code hashCode}，
 * 所以 {@link WeakHashMap} 的 {@code equals} 语义在这个键类型上退化成<b>实例同一性</b>——正是这里要的，不存在
 * "两台机器被判成同一台"的风险。</p>
 *
 * <p><b>线程前提：只在主线程用，因此不加锁。</b>结构检查（{@code checkMachine}）、方块更新派发、以及
 * {@code onPostTick} 里的重查排程，全部发生在服务端主线程。本类据此<b>不加锁、也不用并发容器</b>：
 * {@link WeakHashMap} 在并发写下的行为是未定义的（迭代中结构变化会抛 {@code ConcurrentModificationException}）。
 * 这也不是"顺手加个 {@code synchronized} 就好"的取舍——加锁会把主线程的结构检查与其它线程绑在一起。真有跨线程需求
 * 时应当另写一个类，而不是改这里。</p>
 *
 * <p><b>{@link #pe$noteAttach} 为什么必须排一次重查。</b>结构检查里"走到某个方块"与"判定本座结构的要求是否满足"
 * 是<b>交错</b>的：宿主一边遍历方块、一边收集 {@code mInputHatches}/{@code mOutputBusses} 之类的列表、一边累计数量，
 * 最后才拿这些列表去比对各 {@code HatchElement} 的下限。首次成形时列表可能在这一轮还没收集全就已经被比对过（各宿主的
 * 顺序并不统一），于是那一轮按"仓室数量不够"失败，<b>而结构其实已经搭对了</b>，必须再查一次。</p>
 *
 * <p><b>为什么不能用"把 {@code mStructureChanged} 置真"那条路排。</b>那个方法（{@code MTEMultiBlockBase.java:471-473}）
 * 唯一的动作就是置 {@code mStructureChanged = true;}，而这个标志在<b>同一次</b> {@code checkStructure} 调用的末尾就被
 * 无条件清零：{@code :505-517} 里，{@code :508} 判 {@code if ((mStructureChanged || aForceReset))}、走完
 * {@code checkMachine}（{@code :511}，本类的登记就在这条链上）之后，{@code :515} 直接
 * {@code mStructureChanged = false;}，<b>没有任何条件、也不看这次检查的结果</b>。所以在登记时置真等于什么都没排：
 * 机器会停在"放了超级仓室仍然不成形"，而且不报错、不留日志——最容易被后来人误判成"mixin 没生效"的形态。</p>
 *
 * <p><b>所以排的是 {@code onPostTick} 的那条路。</b>真正能发起重查的入口是 {@code :582} 起的 {@code onPostTick}：
 * {@code :587-591} 先消化 {@code mUpdated}（{@code if (mUpdate <= 0) mUpdate = 50;} 之后清零），随后 {@code :592} 的
 * {@code if (--mUpdate == 0 || --mStartUpCheck == 0)} 才调用 {@code checkStructure(true, ...)}。把 {@code mUpdate}
 * 置 1，就是"下一 tick 必然重查一次"；而那里的 {@code aForceReset = true} 直接绕过 {@code :508} 的标志判断，
 * 所以这次重查不依赖任何会被抹掉的状态。</p>
 *
 * <p><b>代价，以及为什么顺手清 {@code mUpdated}。</b>只排一次，且只在<b>首次</b>登记时排——重复 attach 每次都排会把
 * 一台稳定的结构变成每 tick 一次全量扫描（{@code clearHatches()} 加一次全结构遍历）。另外若放任 {@code mUpdated}
 * 为真，{@code :589} 会把刚置成 1 的 {@code mUpdate} 重置成 50，重查被推迟 50 tick，时序就不确定了；先清它之后
 * {@code :587} 的整段直接跳过。这个副作用是安全的：{@code mUpdated} 的语义只是"结构变了、需要一次重查"，而这里排的
 * 正是一次<b>立即</b>的强制重查，比被推迟 50 tick 的那次更早也更强，不会丢失任何一次检查。</p>
 *
 * <p><b>本类不写任何 mixin、不认识任何宿主机器。</b>豁免的生效点在宿主一侧，由后续分片在各自的结构检查里问
 * {@link #pe$waived}，本类只负责"记"和"答"。写在这里的只有判定，没有结构、没有方块、没有注册表。</p>
 */
public final class PeStructureWaiver {

    /**
     * 挂着超级仓室的控制器。值恒为 {@link Boolean#TRUE}，用 {@link Map} 而不是 {@code Set} 是为了让
     * {@link Map#put} 的返回值直接回答"是不是第一次"（一次查找同时完成判定与登记，见 {@link #pe$noteAttach}）。
     */
    private static final Map<MTEMultiBlockBase, Boolean> PE_ATTACHED = new WeakHashMap<>();

    private PeStructureWaiver() {}

    /**
     * 登记"这台控制器身上有超级仓室"，并让它在下一 tick 强制重查一次结构。
     *
     * <p><b>为什么 {@code null} 直接返回而不是抛。</b>调用方是结构检查的热路径，外面还包着 mixin 的
     * {@code catch (Throwable)}（{@code HatchRoles.java:190-195} 的写法），一个空指针在那里会变成一条
     * "not a hatch" 的静默 false，把真正的原因埋掉。直接返回等于"没有机器，就没有可记的东西"，语义完整。</p>
     *
     * <p><b>为什么重复登记要提前返回。</b>唯一挂点是 {@code HatchRoles#pe$attachUnchecked}，它<b>每次</b>结构检查都会
     * 跑；不提前返回就等于给一台本就成形的机器每 tick 塞一次全量结构重查。{@link Map#put} 的返回值把"是否首次"和
     * "写入"合并成一次查找，中间没有窗口。</p>
     *
     * <p><b>为什么首次登记要排重查，排的是哪一条。</b>理由在类注释：结构检查的"遍历"与"比对"交错，首次成形可能第一轮
     * 失败、第二轮才通过。这里排的是 {@code onPostTick} 的重查（{@code MTEMultiBlockBase.java:592}），
     * <b>不是</b>置 {@code mStructureChanged}——那个标志在同一次检查的末尾被 {@code :515} 无条件清零，置了就没了。
     * {@code mUpdate = 1} 使下一 tick 的 {@code --mUpdate == 0} 成立，从而调 {@code checkStructure(true, ...)}，
     * 其中的 {@code aForceReset = true} 让这次重查不依赖任何会被抹掉的状态。先清 {@code mUpdated} 的理由见类注释：
     * 否则 {@code :589} 会把它重置成 50。</p>
     */
    public static void pe$noteAttach(MTEMultiBlockBase machine) {
        if (machine == null) return;
        // 一次 put 同时回答"此前是否已登记"和"登记进去"：非 null 返回值 = 之前就在表里，重查已经安排过了。
        if (PE_ATTACHED.put(machine, Boolean.TRUE) != null) return;
        // 先清 mUpdated：否则 onPostTick:587-591 会把下面置成 1 的 mUpdate 重置成 50（:589），重查被推迟 50 tick。
        machine.mUpdated = false;
        // mUpdate = 1 → 下一 tick 的 --mUpdate == 0（:592）触发 checkStructure(true, ...)，即强制重查一次。
        machine.mUpdate = 1;
    }

    /**
     * 这台控制器当前是否应当豁免宿主的仓室数量强制要求。
     *
     * <p><b>为什么配置开关读在这里，而不是让调用方自己先判一次。</b>开关的语义是"关掉 = 完全回到原版结构检查"，
     * 那是本类唯一的对外承诺。把 {@link GTHatchConfig#structureWaiver()} 放进本方法，调用点就只剩一个问题
     * "要不要豁免"，任何分片都不可能忘记判开关、也不可能判反——关掉之后每个调用点自动回到 false，与"没装配超级仓室"
     * 走同一条路径。</p>
     *
     * <p><b>为什么 {@code null} 给 false。</b>没有控制器就没有可豁免的对象；false 是"按原版检查"这一侧的安全答案。</p>
     *
     * <p><b>为什么不缓存结果。</b>登记只发生在 attach 时、查询只发生在结构检查时，两者同在主线程且都是低频事件
     * （结构检查由 {@code mStructureChanged} 驱动）。多一层缓存只会多一个要失效的状态，换不来可测的收益。</p>
     */
    public static boolean pe$waived(MTEMultiBlockBase machine) {
        if (machine == null) return false;
        // 开关关掉 = 完全回到原版结构检查：连"有没有登记"都不必看，直接给 false。
        if (!GTHatchConfig.structureWaiver()) return false;
        return PE_ATTACHED.containsKey(machine);
    }

    // ───────────────────────────────────────────────────────────────────────────────────────────────
    // 高度上限豁免：蒸馏塔族的结构高度天花板（DT/AdvDT/Mega 的 {@code while (mHeight < 12)}，见
    // {@link #pe$cap}）与建造工具的高度夹取（{@code getValueClamped(stack, 3, 12)}，{@link #pe$displayMax}）。
    //
    // 为什么放在本类而不是各自的主机 mixin 里：四个蒸馏塔宿主里三个吃同一张石化配方表（17 个流体产物），
    // 上限必须"一处定义、三处引用"，否则"某一台塔解了、另一台没解"这种漂移要靠人眼发现。本类仍然不写任何
    // mixin、不认识任何宿主机器——两个 {@code For} 重载是这条规则唯一会被人测到的实现点。
    // ───────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * 豁免时的高度上限 = <b>不设上限</b>。{@code while (mHeight < cap)} 这个形态里，{@code Integer.MAX_VALUE}
     * 就是"循环只由结构自身终止"：{@code checkPiece} 一旦返回 false 或顶层被找到，循环立刻结束——塔能搭多高，
     * 上限就是多高，天然受世界高度约束。
     */
    public static final int PE_UNBOUNDED = Integer.MAX_VALUE;

    /**
     * 豁免时 <b>tooltip</b> 显示的高度天花板：1.7.10 的世界高度上限（y 0..255）。
     *
     * <p><b>为什么不显示 {@link #PE_UNBOUNDED}。</b>tooltip 是人读的，2147483647 既无意义也不是可达值；塔的物理
     * 上限就是世界高度。</p>
     *
     * <p><b>为什么这里没有"门卫未开时保持原值"之外的选择。</b>tooltip 由 {@code createTooltip} 在机器<b>构造时</b>
     * 生成一次，那一刻这台机器还没成形、身上没有任何仓室，{@link #pe$waived} 必然答 false。所以 tooltip 这一处
     * 只能按<b>开关</b>判，不能按"这台机器挂着超级仓室"判——按后者写出来的效果是"永远是原字号"，而不是"跟着机器变"。
     * 同一个取舍在 {@code PeGtEyeOfHarmonyAstralMixin} 的类注释里也有记载。</p>
     */
    public static final int PE_DISPLAY_MAX = 255;

    /**
     * <b>"这台机器的高度上限该是多少"的唯一实现点。</b>未豁免时原样返回宿主自己的常数，豁免时答
     * {@link #PE_UNBOUNDED}。
     *
     * <p>三个宿主各有一条 {@code @ModifyConstant} 注入体调它，参数就是宿主字节码里那个常数（DT/AdvDT/Mega 都是
     * 12；{@code construct} / {@code survivalConstruct} 里的 {@code getValueClamped(stack, 3, 12)} 同一个数）。
     * 于是"未豁免 = 一个字节都没变"不依赖任何注释，而是这条 {@code waived ? UNBOUNDED : stock} 的字面行为。</p>
     */
    public static int pe$capFor(boolean waived, int stock) {
        return waived ? PE_UNBOUNDED : stock;
    }

    /** {@link #pe$capFor} 的取门卫重载：{@code machine} 为 {@code null} 或未登记时原样返回 {@code stock}。 */
    public static int pe$cap(MTEMultiBlockBase machine, int stock) {
        return pe$capFor(pe$waived(machine), stock);
    }

    /**
     * <b>建造工具侧的高度上限：32 层</b>——与 {@link #PE_UNBOUNDED} 不是同一个答案，理由是两侧的"天然界"不一样。
     *
     * <p><b>为什么结构检查可以不设上限。</b>{@code checkMachine} 的循环条件里还有 {@code checkPiece}：塔一断，方法
     * 立刻返回 false 结束，所以"不设上限"只是"由结构自己终止"，不是"会跑无穷多轮"。</p>
     *
     * <p><b>为什么建造工具必须有界。</b>{@code construct} / {@code survivalConstruct} 的层数是
     * {@code getValueClamped(stack, 3, max)} 算出来的：{@code Math.min(max, channelData + min - 1)}，也就是说
     * <b>层数由玩家在建造工具里设定的 channel 值决定</b>。<b>没有</b> {@code checkPiece} 那样的天然界——把 max 写成
     * {@link #PE_UNBOUNDED}，一个手滑设成 60000 的 channel 就会让 {@code for (int i = 1; i < tTotalHeight - 1; i++)}
     * 去遍历 60000 层、每层 {@code buildPiece} 一整层方块。这是"把玩家输入直接放大成卡顿"，不能留着。</p>
     *
     * <p><b>为什么是 32。</b>三层需求叠起来的最小值：石化表最宽 17 个流体产物要 17 层；17 层之上留一倍余量给以后更宽的
     * 表；同时 32 层在三个宿主里都还在世界高度内（DT/AdvDT 每层 1 格；bartworks 巨型塔每层 5 格，32 层 = 160 格，
     * 从常规底座高度起算仍在 y&lt;256 之内）。手搭超过 32 层的塔照旧能成形——{@code checkMachine} 那一侧没有被这个
     * 常数限制，这里只约束"建造工具愿意替你盖多高"。</p>
     */
    public static final int PE_BUILD_MAX = 32;

    /** {@link #PE_BUILD_MAX} 的纯函数形态：未豁免答宿主自己的上限，豁免答 32。 */
    public static int pe$buildCapFor(boolean waived, int stock) {
        return waived ? PE_BUILD_MAX : stock;
    }

    /** {@link #pe$buildCapFor} 的取门卫重载：{@code construct} / {@code survivalConstruct} 两处用它。 */
    public static int pe$buildCap(MTEMultiBlockBase machine, int stock) {
        return pe$buildCapFor(pe$waived(machine), stock);
    }

    /**
     * tooltip 那一处的同一规则，<b>按开关判</b>（理由见 {@link #PE_DISPLAY_MAX}）：开关关掉时原样返回宿主自己的
     * 上限，打开时答 {@link #PE_DISPLAY_MAX}。
     */
    public static int pe$displayFor(boolean waiverEnabled, int stock) {
        return waiverEnabled ? PE_DISPLAY_MAX : stock;
    }

    /** {@link #pe$displayFor} 的默认重载：直接读本模组自己的开关。 */
    public static int pe$displayMax(int stock) {
        return pe$displayFor(GTHatchConfig.structureWaiver(), stock);
    }

    /**
     * 清掉这台控制器的登记，供测试在两个用例之间复位。
     *
     * <p><b>为什么需要它。</b>{@link #PE_ATTACHED} 是进程级静态状态，而弱表的回收时机由 GC 决定——单测不能靠
     * "等一次 GC"来获得一个干净起点。产品路径不调用本方法：结构被拆时条目随键一起被回收，不需要显式清理。</p>
     */
    public static void pe$reset(MTEMultiBlockBase machine) {
        PE_ATTACHED.remove(machine);
    }
}
