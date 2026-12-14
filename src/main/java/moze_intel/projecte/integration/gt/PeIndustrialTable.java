package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.world.World;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.network.packets.PeIndustrialMultiplierPKT;
import moze_intel.projecte.utils.Constants;

/**
 * <b>工业转化桌的唯一形状判据、唯一开窗入口与这一页的全部文案。</b>
 *
 * <p><b>入口是仓室，不是桌子。</b>转化桌本身回到原版：右键它永远只开原版转化窗（{@code TransmutationStone} 里那一行
 * {@code openGui} 与这次改动之前逐字节相同）。桌在这套东西里只剩一个身份——<b>结构标记</b>：仓室正上方压着它，这座仓室就
 * 进入工业态。真正的右键入口是那座仓室（{@code MTEHatchProjectEBase#onRightclick} 的第一条分支），所以
 * {@link #pe$tryOpen} 收到的是<b>仓室的坐标</b>。</p>
 *
 * <p><b>为什么判据只写一份。</b>这件事有两个提问方——仓室自己（{@code MTEHatchProjectEBase#pe$industrialMode} 每秒问一次）
 * 与开窗的这一刻（{@link #pe$isIndustrialStructure}）。两处各写一遍"桌在不在"必然会长成两套答案，而两套答案的表现是
 * "窗口能点开、端口不广播样板"，这种人最难查。所以坐标判据只有 {@link #pe$covers}，开关只有 {@link #pe$enabled}。</p>
 *
 * <p><b>三个条件都是"与"。</b>配置总开关 {@code gt_hatch.cfg:enabled}、本特性的开关
 * {@code gt_hatch.cfg:industrialTransmutation}、以及 GT 与 AE2 两个模组都在。任何一个不成立，这一整套东西就完全不存在：
 * 仓室不分支、端口不建、样板不广播、NEI 不注册。缺 AE2FC / 缺 Thaumic Energistics 不在这里判——那两条按产物种类降级。</p>
 *
 * <p><b>签名只用原版类型。</b>本类没有父类，也不 import 任何 GT / AE2 / Thaumic Energistics 类型：它会被
 * {@code GuiHandler} 与 {@code NEIInit} 直接引用，模组守卫放进 {@link #pe$enabled} 的方法体里，方法签名里不出现任何一个
 * 可选依赖的名字。唯一的例外是那几个 private 帮手，GT 类型只出现在它们的方法体内（见 {@link #pe$tryOpen} 的说明）。</p>
 *
 * <p><b>不做的事。</b>不加 TileEntity 到转化桌、不加方块、不加物品、不加配方、不加 {@code .lang}（文案就是下面的常量）。</p>
 */
public final class PeIndustrialTable {

    /** 窗口标题。字面量而不是 {@code .lang} 键：本特性不新增语言文件，而缺键的键名会原样打在屏幕上。 */
    public static final String PE_TITLE = "工业转化桌";

    /** 标语第一行：这一页是干什么的。 */
    public static final String PE_LINE_1 = "把编码样板放进这 27 格，AE2 的合成 CPU 就会把产物直接送进制品网络。";

    /** 标语第二行：为什么它不花 EMC。 */
    public static final String PE_LINE_2 = "不消耗 EMC、不消耗时间：电费由合成 CPU 按样板自己付。";

    // 仪式（片头）的十六行。全部是字面量：本特性不新增 .lang，缺键的键名会原样打出来。
    // 这个数组<b>既是文案也是版式</b>：一条就是屏幕上的一行（{@code PeIndustrialTableGui#pe$wrapLore} 不再折行），
    // 所以顺序即屏幕顺序、条数即行数。末尾三条是刻意留白，不是漏写。

    /**
     * 第 13 条：一个休止符。它是 <b>U+1D13D（MUSICAL SYMBOL QUARTER REST，非 BMP）</b>，所以写成代理对转义而不是原字：
     * 源码编码由构建脚本决定（本工程没有把 {@code -encoding UTF-8} 钉死），而一个落在 BMP 之外的字面量一旦被 javac 按
     * 平台默认编码读进来就会变成问号或直接报错——这一行是这套东西唯一的画面收尾，不该赌构建机的 locale。
     * 两份转义拼起来正好是 {@code 「𝄽」}（U+300C / U+1D13D / U+300D）。
     *
     * <p>它必须写在 {@link #PE_LORE} <b>之前</b>：静态字段按源码顺序初始化，数组那一条要是先跑，取到的就是 null。
     * 也因为需要被 {@code @link} 指到（{@code PeIndustrialTableGui} 的类注释与手绘点阵两处都引了它），
     * 它是数组外唯一具名的 {@code String}。</p>
     */
    public static final String PE_LORE_REST = "\u300C\uD834\uDD3D\u300D";

    /**
     * 仪式独白，<b>恰好十六条，一条一行，顺序即屏幕顺序</b>。
     *
     * <p>留白是文案的一部分：第 14 条是一对空引号（"什么都没说"）、第 15 条只有一个左引号（句子永远说不完）、
     * 第 16 条是空串（连引号都没有了）。三条都照样占一行、照样占行高，空串那一条只是宽度为零——它不许被跳过，
     * 否则整段的节奏就断了。</p>
     */
    public static final String[] PE_LORE = {
        // 1 这一页存在的那一句理由。
        "「炼金术与科技的完美结合」",
        // 2 上一句换个说法。
        "「魔法与技术的天合之作」",
        // 3 三句里唯一提到"回来"的：转化桌本来就是这个模组的原点。
        "「被遗忘者自天堂归来」",
        // 4 走到头的那一句。
        "「长路尽头此世之巅」",
        // 5 从这里起一句比一句短：句子在收窄，最后收成下面那三片留白。
        "「天堂陨落的机器」",
        // 6
        "「不再畏惧时间」",
        // 7
        "「宏伟的神迹」",
        // 8
        "「最终答案」",
        // 9
        "「门之匙」",
        // 10
        "「终点」",
        // 11
        "「爱」",
        // 12 一个数字。它在这里什么也不指，就是"答案退化成一个字符"。
        "「0」",
        // 13 休止符：见上面那个 PE_LORE_REST（非 BMP，所以只能以转义拼出来）。
        PE_LORE_REST,
        // 14 空引号对："说完了，但什么也没说"。
        "「」",
        // 15 只有一个左引号：这句话永远不会有右半边。
        "「",
        // 16 空串：连引号都没有了。宽度为零，但照样占一行（见 PeIndustrialTableGui 的居中口径）。
        "",
    };

    /** 三个选项的标签。三者<b>效果完全相同</b>：点任一个都只是关掉镜头并把这个存档永久标记为"已看过"。 */
    public static final String PE_CHOICE_ETERNAL = "「接受永恒」";
    /** 第二个选项，作用同 {@link #PE_CHOICE_ETERNAL}。 */
    public static final String PE_CHOICE_FATE = "「拒绝宿命」";
    /** 第三个选项，作用同 {@link #PE_CHOICE_ETERNAL}。 */
    public static final String PE_CHOICE_STARS = "「触摸群星」";

    /**
     * 法阵带左上角那个「重现」按钮的文案：把那一场片头<b>再放一遍</b>。
     *
     * <p><b>重播是纯客户端的一件事。</b>服务端那个"这个存档看过没有"的布尔（{@code PeIndustrialRite} 的 {@code Seen}）
     * 一个字节都不动，所以新存档仍然自动播且只播一次；重播结束时也<b>不发</b> {@code PeIndustrialChoicePKT}——那一条
     * 见 {@code PeIndustrialTableGui#pe$choose}。</p>
     */
    public static final String PE_REPLAY_LABEL = "重现";

    // 放大倍数（样板区那一屏底部的输入框 + 五个预制按钮）。倍数表本身在端口上
    // （{@code MTEHatchIndustrialPort.PE_MULTIPLIERS}），这里只有它的中文标题与预制按钮的显示标签：
    // 文案归文案，数值归数值，两处都不抄对方的那一半。

    /** 倍数输入框前面那几个字（画在框上方，框里只有数字）。 */
    public static final String PE_MULTIPLIER_TITLE = "放大倍数";

    /**
     * 五个预制按钮的显示标签，与 {@code MTEHatchIndustrialPort.PE_MULTIPLIERS} 一一对应
     * （{@code 1 / 10^3 / 10^6 / 10^12 / 10^18}）。
     *
     * <p>用科学计数法而不是把数字写全：{@code ×1000000000000000000} 是 19 位数字，按钮只有 18px 宽。{@code ×} 是
     * U+00D7，BMP 内，1.7.10 的字体画得出来（同页那个休止符就画不出来，见 {@code PeIndustrialTableGui}）。</p>
     */
    public static final String[] PE_MULTIPLIER_LABELS = { "×1", "×1e3", "×1e6", "×1e12", "×1e18" };

    /** 标题行左边那个开关的文案：这张样板的输入可以由矿典等价物满足。 */
    public static final String PE_SWITCH_ORE_DICT = "矿典输入";

    /** 标题行右边那个开关的文案：任意一个输入到货就够。 */
    public static final String PE_SWITCH_MULTI_INPUT = "多重输入";

    /**
     * 客户端：这一场仪式还有没有播。服务端那一包（{@code PeIndustrialRitePKT}）到达时置位，玩家点过任一选择时清位。
     *
     * <p>它<b>只在客户端有意义</b>，但字段留在本类而不是某个 {@code @SideOnly} 类里：1.7.10 的 {@code @SideOnly} 会把成员
     * 从另一侧的类里删掉，一个 boolean 用不着为它冒两侧签名不一致的风险。服务端永远不读它。</p>
     */
    private static boolean pe$ritePending;

    private PeIndustrialTable() {}

    /**
     * 本特性此刻是否开：总开关、本特性的键、GT 与 AE2 缺一不可。
     *
     * <p>放在方法体里的 {@link Loader#isModLoaded} 是硬要求：一个没有 GT 的整合包也要能加载 {@code GuiHandler} 与
     * {@code NEIInit} 这两个引用本类的类。</p>
     */
    public static boolean pe$enabled() {
        if (!Loader.isModLoaded("gregtech") || !Loader.isModLoaded("appliedenergistics2")) return false;
        return GTHatchConfig.enabled() && GTHatchConfig.industrialTransmutation();
    }

    /** 本处理的是不是它自己的那一个 GUI id；仓室与 {@code GuiHandler} 的四个路由入口都先问这一句。 */
    public static boolean handles(int id) {
        return id == Constants.PEGT_INDUSTRIAL_TABLE_GUI;
    }

    /**
     * 该坐标上是不是一张转化桌——<b>这一整套特性的物理判据，两个提问方共用</b>。
     *
     * <p>仓室问的是 {@code pe$covers(world, x, y + 1, z)}（它自己的正上方一格）；桌的方向没有别的提问方了——桌自己不再
     * 分支（右键桌永远开原版窗），所以这里只剩"桌在不在"这一个问题。</p>
     */
    public static boolean pe$covers(World world, int x, int y, int z) {
        if (world == null) return false;
        // 判据就是"这一格是那张桌的方块实例"：不比 id、不比名字，所以别处再放一张同 id 的方块也不会误判。
        return world.getBlock(x, y, z) == ObjHandler.transmuteStone;
    }

    /**
     * <b>这个坐标上的仓室此刻是不是工业结构</b>：它就是那座仓室，且它正处在工业态（= 这一档支持 + 配置开 + 正上方压着
     * 一张转化桌，见 {@code MTEHatchProjectEBase#pe$refreshIndustrialMode}）。
     *
     * <p>仓室的右键分支问的就是这一句。GT 类型只在 private 帮手的方法体里，异常在这一句里就被吞成 {@code false}，所以
     * 缺 GT 的整合包里这个坐标只是"什么都没有"。</p>
     */
    public static boolean pe$isIndustrialStructure(World world, int x, int y, int z) {
        if (world == null) return false;
        try {
            return pe$structureAt(world, x, y, z);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.structure", t);
            return false;
        }
    }

    /**
     * <b>仓室被右键时的那一条分支</b>：它返回 true 的唯一含义是"这一次点击已经由工业转化桌受理"，调用方
     * （{@code MTEHatchProjectEBase#onRightclick}）于是不再往下走角色总线/角色面板那两条路。
     *
     * <p>返回 false 是常态而不是错误：这不是那座仓室、它不在工业态、配置关着、本档不支持——每一种都让仓室的右键行为
     * 逐字节不变。</p>
     *
     * @param x 仓室的坐标（<b>不是</b>桌的坐标：桌是结构标记，入口是仓室）
     */
    public static boolean pe$tryOpen(EntityPlayer player, World world, int x, int y, int z) {
        if (player == null || world == null || world.isRemote || !pe$enabled()) return false;
        try {
            if (!pe$structureAt(world, x, y, z)) return false;
            // 八格，与这座仓室其它窗口同一个口子（PEGTHatchNetwork.PE_MAX_DISTANCE_SQ）。右键本身就隔着这一步，但
            // 服务端这一侧从不相信客户端的手够得着。
            if (player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) > 64.0D) return false;
            if (!(player instanceof EntityPlayerMP)) return false;
            // 先发仪式那一包、再开窗：两包走的不是同一个通道，顺序没有保证，所以客户端的镜头要能容忍"窗先到"——标志
            // 到了再播（C3 在 updateScreen 里读 pe$ritePending()，不要只在构造函数里读一次）。
            PeIndustrialRite.pe$offer((EntityPlayerMP) player);
            player.openGui(PECore.instance, Constants.PEGT_INDUSTRIAL_TABLE_GUI, world, x, y, z);
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.open", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- 客户端的仪式标志（片头由 C3 画）

    /** 服务端说"这个存档还没看过仪式"：客户端置起待播标志。由 {@code PeIndustrialRitePKT} 的 handler 调。 */
    public static void pe$riteOffered() {
        pe$ritePending = true;
    }

    /** 还有没有一场仪式没播；C3 的窗口每帧读它（包可能比窗口晚到，所以不是只读一次）。 */
    public static boolean pe$ritePending() {
        return pe$ritePending;
    }

    /** 玩家点过任一个选择：镜头收起，本存档不再播（服务端那一侧由 {@code PeIndustrialRite#pe$chosen} 落盘）。 */
    public static void pe$riteConsumed() {
        pe$ritePending = false;
    }

    /**
     * 客户端：这一场仪式是不是<b>重播</b>（样板区里点了法阵带上那个「重现」）。它与上面三个标志并列，但<b>两件事
     * 互不相干</b>：待播（{@link #pe$ritePending}）只由服务端那一包置位，重播只由玩家这一下点击置位。所以重播的
     * 退出路径既不调 {@link #pe$riteConsumed()}、也不发 {@code PeIndustrialChoicePKT}——服务端那个"这个存档看过了"的
     * 布尔（{@code PeIndustrialRite} 的 {@code Seen}）在重播里一个字节都不动，新存档照旧自动播一次、且只播一次。
     *
     * <p><b>只在客户端有意义</b>，但同 {@code pe$ritePending} 一样留在本类：1.7.10 的 {@code @SideOnly} 会把成员从另一侧
     * 的类里删掉，一个 boolean 不值得为它冒两侧签名不一致的风险。服务端永远不读它。</p>
     */
    private static boolean pe$replay;

    /** 玩家点了「重现」：进重播。镜头本体仍是同一台状态机（{@code PeIndustrialTableGui#pe$enterRite}）。 */
    public static void pe$replayStarted() {
        pe$replay = true;
    }

    /** 这一场仪式是不是重播；窗口每 tick 读它一次（{@code updateScreen} 里判"还该不该待在仪式里"）。 */
    public static boolean pe$replaying() {
        return pe$replay;
    }

    /**
     * 重播结束（点了任一选择，或者直接把窗口关了）：<b>只清这一个局部标志</b>，不碰任何服务端的存档标记、不发任何包。
     * 它同时是幂等的：没在重播时调它等于什么都没做。
     */
    public static void pe$replayEnded() {
        pe$replay = false;
    }

    /**
     * 客户端：仪式音效开不开，<b>缺省开</b>。
     *
     * <p>这一轮<b>不接任何配置文件</b>，位子先留着：将来接配置的人只要调一次 {@link #pe$setSoundEnabled(boolean)} 就能
     * 整段静音，不必改 {@code PeIndustrialTableGui} 一行。服务端永远不读它。</p>
     */
    private static boolean pe$riteSound = true;

    /** 仪式音效此刻开不开；窗口每响一声之前问一次。 */
    public static boolean pe$soundEnabled() {
        return pe$riteSound;
    }

    /** 将来的配置项落点（当前没有调用方）：关掉之后整段镜头安静，画面一个字都不变。 */
    public static void pe$setSoundEnabled(boolean on) {
        pe$riteSound = on;
    }

    // ---------------------------------------------------------------- 服务端线程的交接（两包 handler 共用）

    /**
     * <b>把一包 handler 的活儿挪回服务端线程。</b>网络 handler 跑在 netty 线程上，而它要做的事（写
     * {@code WorldSavedData}、翻方块的 NBT）都归服务端 tick 线程所有；这是本工程既有的那条队列
     * （{@code PEGTHatchNetwork#pe$tasks}，它自己的十二个 handler 与 {@code PeNeiGhostDishMessage} 都从这里过，
     * 形状与 {@code integration/ae2/AENetwork} 相同），所以这里不新开第二个调度器。
     *
     * <p>签名只用原版类型：调用方是 {@code network/packets} 里的两个 handler，它们不该看见本包的任何可选依赖类型。</p>
     */
    public static void pe$onServerThread(Runnable task) {
        if (task == null) return;
        PEGTHatchNetwork.pe$tasks.add(task);
    }

    /**
     * <b>窗口里的一个设置控件被动了：把新值落进端口。</b>包 handler 只负责把这一句排进服务端线程；真正的那一步在 tick 里
     * 做——它要读玩家当前打开的容器、找到那座仓室、改端口的字段并 {@code markDirty()}（方块 NBT 随后落盘，重载后还在）。
     *
     * <p>{@code field} 是 {@code PeIndustrialMultiplierPKT} 里那三个常量之一：倍数收十进制文本，两个开关收
     * {@code "1"}/{@code "0"}。<b>倍数在这里没有上限</b>——{@code 10^30} 的封顶只在
     * {@code PeIndustrialOutputs#pe$amount} 里。</p>
     *
     * <p>两个开关不必在这里通知 AE2：端口每秒被问一次的 {@code pe$patternsChanged()} 已经把这两个值算进"样板区变了"
     * 的答案里，所以下一次 {@code MENetworkCraftingPatternChange} 最晚一秒后自己会来。</p>
     *
     * <p>没有第二次校验的余地：容器不是本特性那一扇、方块已经不在、端口还没建，都只是"这一下没有发生"——这些控件不是
     * 一条可以被伪造来改别人机器的命令，它们只改自己窗口背后那一座方块。</p>
     */
    public static void pe$applySetting(final EntityPlayerMP player, final byte field, final String value) {
        if (player == null) return;
        pe$onServerThread(new Runnable() {

            @Override
            public void run() {
                try {
                    if (!(player.openContainer instanceof PeIndustrialTableContainer)) return;
                    final PeIndustrialTableContainer container = (PeIndustrialTableContainer) player.openContainer;
                    // 同 PEGTHatchNetwork 每一个 container 型 handler 的前置：窗口还是那一扇、玩家还在八格以内。
                    if (!container.canInteractWith(player)) return;
                    final MTEHatchProjectEBase host = container.pe$host();
                    if (host == null) return;
                    final MTEHatchIndustrialPort port = host.pe$industrialPort();
                    if (field == PeIndustrialMultiplierPKT.PE_FIELD_MULTIPLIER) {
                        port.pe$setMultiplierText(value);
                    } else if (field == PeIndustrialMultiplierPKT.PE_FIELD_ORE_DICT) {
                        port.pe$setOreDictInput(pe$on(value));
                    } else if (field == PeIndustrialMultiplierPKT.PE_FIELD_MULTI_INPUT) {
                        port.pe$setMultiInput(pe$on(value));
                    } else {
                        return;
                    }
                    // 端口是子 MTE，方块的存档是它唯一的落盘路径：改完必须让这一块变脏，否则要等下一次别的改动。
                    host.markDirty();
                } catch (Throwable t) {
                    PEDiagnostics.note("pe.industrial.setting", t);
                }
            }
        });
    }

    /** 开关的包体只有 {@code "1"}/{@code "0"} 两种；别的值按"关"处理（宁可少开，不凭空开）。 */
    private static boolean pe$on(String value) {
        return "1".equals(value);
    }

    // ---------------------------------------------------------------- 窗口的两半

    /**
     * 服务端的容器：27 格样板区来自<b>这个坐标上那座仓室</b>的端口，所以这里要去方块上把它取出来。
     *
     * <p>{@code null} 是合法答案（不是那座仓室、端口还没建、世界未加载），{@code GuiHandler} 原样把 {@code null} 交回去，
     * 玩家看到的就只是"窗口没开"。</p>
     */
    public static Object server(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (!handles(id) || !pe$enabled() || world == null || player == null) return null;
        try {
            final IInventory patterns = pe$patternArea(world, x, y, z);
            if (patterns == null) return null;
            // 坐标一起交进去：容器要用它们做距离校验、在一秒后确认桌还压着（见 PeIndustrialTableContainer#canInteractWith），
            // 也要靠它们把这座方块自己的角色清单交给仪式的镜头。窗口的槽位同步不需要它们（原版的槽位包就够，见那个类）。
            return new PeIndustrialTableContainer(player, patterns, world, x, y, z);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.container", t);
            return null;
        }
    }

    /** 客户端的窗口：容器是服务端那一份的镜像，屏幕只负责画（{@link PeIndustrialTableGui}，纯代码窗口）。 */
    @SideOnly(Side.CLIENT)
    public static Object client(int id, EntityPlayer player, World world, int x, int y, int z) {
        final Object container = server(id, player, world, x, y, z);
        return container instanceof PeIndustrialTableContainer
            ? new PeIndustrialTableGui((PeIndustrialTableContainer) container) : null;
    }

    /** 这个坐标上那座仓室是否真的处于工业态；GT 类型只在这一段里，见 {@link #pe$isIndustrialStructure}。 */
    private static boolean pe$structureAt(World world, int x, int y, int z) {
        final MTEHatchProjectEBase host = PEGTHatchGuiHandler.host(world, x, y, z);
        return host != null && host.pe$industrialMode();
    }

    /**
     * 那个坐标上那座仓室的 27 格样板区，以原版 {@link IInventory} 的形状交出去（端口本身就是它）；{@code null} 表示这一页
     * 此刻没有内容可显示。
     *
     * <p><b>客户端也照样建端口。</b>端口不是 TileEntity，它的 27 格内容不走方块描述包；但容器的槽位同步与原版任何
     * 容器一样走 {@code S2FPacketSetSlot}，前提只是两边都能 <b>拿同一个端口对象</b>——所以客户端这一侧也要问一次
     * {@code pe$industrialPort()}（懒建，问到了就归那座方块所有）。详见 {@code PeIndustrialTableContainer} 的类注释。
     * 槽位表在两边恒为 27 + 36 格，端口为 {@code null} 时那 27 格建在一个空库存上，所以两边的槽号永远不会错位。</p>
     */
    private static IInventory pe$patternArea(World world, int x, int y, int z) {
        final MTEHatchProjectEBase host = PEGTHatchGuiHandler.host(world, x, y, z);
        if (host == null) return null;
        if (!world.isRemote && !host.pe$industrialMode()) return null;
        return host.pe$industrialPort();
    }
}
