package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMapBuilder;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.maps.LargeNEIFrontend;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.utils.PELogger;

/**
 * 石化模块的三张私有配方表、十八条配方的注册、仲裁与时长 / 润滑油 / 木化换算。
 *
 * <p><b>为什么是三张私有表而不是给蒸馏塔表加行。</b>模块的语义是"这台机器的蒸馏塔配方表被整体替换"——加了行的
 * 蒸馏塔表仍然会把原生四条油配方放进来，而接管要做的是"只看得见这五条"。私有表还解决了一个硬约束：GT 的蒸馏塔表是
 * {@code maxIO(2, 1, 1, 11)}（{@code RecipeMaps.java:854-856}），最多 11 个流体输出，本模块的 16/17 流体放不进去；
 * 三张私有表是 {@code maxIO(2, 2, 1, 17)}（{@link #PE_MAX_ITEM_INPUTS} 起算），容量刚好够。</p>
 *
 * <p><b>第六条是木化行，输入是矿辞而不是流体。</b>三张表各多一条"原木 → 小堆木炭粉 + 17 种流体"的配方：输入按
 * {@code logWood} 的<b>每一个</b>条目各建一条 GT 配方（理由见 {@link #pe$addToMap} 那一段的注释），输入量是原木个数、
 * 时长由 {@link #woodDurationTicks(long)} 从"16 个原木折 5 tick"算出来，且<b>不产润滑油</b>
 * （{@link PePetrochemicalTables.Recipe#lubricantPerKilolitre} 为 0 时 {@link #pe$resolveFluids} 直接早退）。</p>
 *
 * <p><b>润滑油是每条油料行的最后一个流体输出，量不抄在表里。</b>每条油料行额外产出一份 {@code Materials.Lubricant}，
 * 量 = 输入量 × 每千升系数 ÷ 1000（向下取整），系数按表给暗物质 250 / 红物质 750 / 泛银河 4000，全仓库唯一的换算点是
 * {@link #lubricantLitres(long, int)}；{@code PePetrochemicalTables} 里因此只有系数，没有十五条油料行的十五个数字。
 * 木化行的系数是 0：它既不产润滑油，也不会交出一条 0 mB 的流体。</p>
 *
 * <p><b>极重油那一条的 1.5 是通分掉的。</b>"1 kL 极重油按 1.5 kL 重油计"在表里表现为"2 倍输入体积、3 倍产物、
 * 每千升 150 tick、润滑油系数 × 1.5"（{@code 2 kL 极重油 ≡ 3 kL 重油}），所以时长与产物量两个口径都不出现分数，
 * 也不用另一种取整规则。</p>
 *
 * <p><b>为什么不用 {@code DistillationTowerFrontend}。</b>它的槽位贴图数组只到 11 个流体输出
 * （{@code RecipeMaps.java:857-870} 的 {@code OVERLAY_SLOTS_NUMBER[index + 1]}），16 槽会越界。这里用 GT 的
 * {@code LargeNEIFrontend}：它按 {@code maxIO} 把槽位摆成"一行三个"
 * （{@code LargeNEIFrontend.java} 的 {@code xDirMaxCount = 3}），并按行数长高背景，17 个流体槽因此是 3 列 ×
 * 6 行、背景 136 高，而不是默认前端那样排成一条溢出背景的长龙。行数与背景高度由
 * {@link #pe$neiRowCount(int, int)} / {@link #pe$neiBackgroundHeight(int, int)} 给出，测试直接断言这两个数。</p>
 *
 * <p><b>"一页一条"不需要 IMC。</b>{@code LargeNEIFrontend} 的类注释写着"行数 ≥ 6 时一页放不下两条配方，要通过 IMC
 * 改分页"。这条提醒对本模块不成立，因为它描述的是"一页两条"的处理器，而 GT 的每个 {@code RecipeCategory} 都挂在
 * {@code GTNEIDefaultHandler} 上，那个类的 {@code recipiesPerPage()}（{@code GTNEIDefaultHandler.java:369-371}）
 * <b>恒返回 1</b>：一页只画一条配方，背景永远不叠。所以 6 行只让背景长到 136，不会让两条配方互相压住，既不用改页容量、
 * 也不用发 IMC 消息（GT 在 NEI 那一层唯一的 IMC 是 {@code NEIGTConfig#addHandler} 发的
 * {@code register-crafting-handler}，与分页无关）。</p>
 *
 * <p><b>注册时机。</b>与 {@code GTRecipes.pe$schedule()} 同一处挂法：
 * {@link GregTechAPI#sAfterGTPostload} 是 GT 在
 * {@code GTModHandler.stopBufferingCraftingRecipes()} 之后排空的那张表（{@code GTMod.java:547}），此时
 * {@code GTValues.RA} 已经在（{@code GTMod.java:225}），NEI 又是惰性读后端
 * （{@code GTNEIDefaultHandler.getCache()}）。表已经排空过时（本类被更晚地初始化）走同步兜底，与
 * {@code GTRecipes.pe$schedule()} 的兜底一字不差。{@code RecipeMap} 的构造器按 {@code unlocalizedName} 自己写进
 * {@code RecipeMap.ALL_RECIPE_MAPS}（{@code RecipeMap.java:60-71}），所以 NEI 分类不需要第二处注册；这里唯一要做的是
 * 把表建出来、把行加进去。</p>
 *
 * <p><b>幂等。</b>一条 {@code pe$done} 位护住整次注册：钩子那一遍与兜底那一次、或者两个加载阶段各问一次，都只会得到
 * 一份表。{@link #pe$registerOnce(PeRecipeSink)} 是这条规则的唯一实现点，游戏内那一次与测试用的是同一个方法。</p>
 *
 * <p><b>为什么判定函数按配方表身份认主机。</b>与 {@code PeCelestialModules.hotIngotMode} 同一条理由：这一族在 GTNH
 * 里有好几个宿主（GT 的蒸馏塔、bartworks 的巨型蒸馏塔、GT++ 的喷淋塔与高级蒸馏塔），它们共同的东西只有
 * {@code MTEMultiBlockBase#getRecipeMap()} 交出的那张表对象，所以一句
 * {@code host.getRecipeMap() == RecipeMaps.distillationTowerRecipes} 就覆盖全部，按类名判定则要维护一张会过期的名单。</p>
 */
public final class PePetrochemical {

    /**
     * 三张表的 {@code maxIO}：2 物品输入、2 物品输出、1 流体输入、<b>17</b> 流体输出。
     *
     * <p>17 是三张表里流体最多的那一条：<b>木化行</b>（17 条产物、0 条润滑油）。此前最宽的是红物质后四条与泛银河四条
     * （15 条产物 + 一条润滑油 = 16），木化行比它多一条。{@code maxIO} 只喂 NEI / GUI 的槽位表、不参与运行时匹配
     * （{@code RecipeMapBackend#doAdd} 只校验输入下限），所以三张表共用这一份、其余十五条按 17 个槽位排，多出来的槽位
     * 空着。</p>
     */
    public static final int PE_MAX_ITEM_INPUTS = 2;
    public static final int PE_MAX_ITEM_OUTPUTS = 2;
    public static final int PE_MAX_FLUID_INPUTS = 1;
    public static final int PE_MAX_FLUID_OUTPUTS = 17;

    /**
     * 润滑油的材料键，也就是 {@code Materials.get} 的键（{@code MaterialsInit1.java:462} 的 {@code aName}）。
     *
     * <p>表里没有这条产物行：量由 {@link #lubricantLitres(long, int)} 从输入量与表里的系数算出来，所以键也只有这一处。
     * 游戏内它走与其它流体同一个双入口（{@code getFluid} 优先、{@code getGas} 兜底），因此"是不是气体"不影响它出现。</p>
     */
    public static final String PE_LUBRICANT = "Lubricant";

    /**
     * 三张表的 NEI 布局：{@code LargeNEIFrontend} 的 {@code xDirMaxCount}，即"一行三个槽位"。
     *
     * <p>抽成常量是因为那个类的字段是 {@code private static final}：NEI 的槽位排布要能被无图形环境地断言，
     * 就只能把"一行几个"和下面两个数写成这里的一份（见 {@link #pe$neiRowCount(int, int)}）。</p>
     */
    public static final int PE_NEI_SLOTS_PER_ROW = 3;
    /** {@code LargeNEIFrontend} 的行距，同时也是它背景高度里的一项。 */
    public static final int PE_NEI_ROW_HEIGHT = 18;
    /** {@code LargeNEIFrontend} 背景高度的基数（四行以内不再加高）。 */
    public static final int PE_NEI_BASE_HEIGHT = 82;

    /** 三张表的 {@code unlocalizedName}，同时是 NEI 分类名的 i18n 键（纯文本，不带任何格式化码）。 */
    public static final String PE_MAP_DARK = "pe.recipe.petrochemical.dark_matter";
    public static final String PE_MAP_RED = "pe.recipe.petrochemical.red_matter";
    public static final String PE_MAP_GALACTIC = "pe.recipe.petrochemical.pan_galactic";

    /** 注册位与地图的锁；只护住一次写入，日志在锁外打（与 {@code PeSpectralLedger} 的约定一致）。 */
    private static final Object PE_LOCK = new Object();

    /**
     * 三张表，下标与 {@link PePetrochemicalTables#roles()} 一一对应。声明成通配数组是刻意的：
     * {@code new RecipeMap<?>[3]} 不需要 unchecked 转换，而不带初始化器的声明也不会在类初始化时把 GT 拉进来
     * （测试 JVM 里没有 Forge，见 {@link PePetrochemicalTables} 的类注释）。
     */
    private static RecipeMap<?>[] pe$maps = new RecipeMap<?>[3];

    /** 幂等位；见类注释的"幂等"。 */
    private static boolean pe$done;

    private PePetrochemical() {}

    // ---------------------------------------------------------------- 仲裁

    /**
     * 这台机器该用哪一张石化表，或 {@code null}（这个模块没有开）。
     *
     * <p><b>为什么扫自己的输出总线。</b>三条都是 {@link HatchRole.Target#OUTPUT_BUS} 行，只由方块自己携带，
     * 而 {@code HatchRoles.pe$attachUnchecked}（:213-226）正是把任何注册了 {@code OUTPUT_BUS} 行的方块写进
     * {@code mOutputBusses} 的那一处——所以这张表就是它们的权威列表，且它在<b>每一个</b>宿主上都被填过，包括
     * 把流体输出按层收起来的四个蒸馏塔宿主（它们的层列表拿不到，输出总线却拿得到）。这里读的是仓室自己的位
     * （{@code pe$roleEnabled}，含 {@code gt_hatch.cfg} 的总开关），与所有其它读者一致。</p>
     *
     * <p><b>成本。</b>非蒸馏塔的主机每次早退在一次虚调用加一次引用比较上（配方表身份），一秒也走不到总线扫描；
     * 蒸馏塔则走一遍自己的输出总线表（通常一到两个元素），每个元素只做一次 {@code instanceof} 和三次位与。
     * 天界一票否定优先，所以一旦读到它就 {@code break}——剩下的仓室改变不了下面的仲裁。</p>
     *
     * <p><b>为什么是天界 &gt; 红物质 &gt; 暗物质且只生效一个。</b>三张表互斥地描述同一台机器的蒸馏塔行为，同时生效
     * 只能让产物取决于遍历顺序。优先级只有这一处实现：没有任何互斥开关，也不做 rival 拒绝（切换时的拒绝属于
     * {@code MTEHatchProjectEBase#pe$rival}，这三条不参与）。</p>
     */
    public static HatchRole mode(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase)) return null;
        final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
        if (host.getRecipeMap() != RecipeMaps.distillationTowerRecipes) return null;
        if (host.mOutputBusses == null) return null;
        boolean dark = false;
        boolean red = false;
        boolean galactic = false;
        for (int i = 0, size = host.mOutputBusses.size(); i < size; i++) {
            final MTEHatchOutputBus bus = host.mOutputBusses.get(i);
            if (!(bus instanceof MTEHatchProjectEBase)) continue;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) bus;
            dark |= hatch.pe$roleEnabled(HatchRole.PETROCHEM_DARK_MATTER);
            red |= hatch.pe$roleEnabled(HatchRole.PETROCHEM_RED_MATTER);
            galactic |= hatch.pe$roleEnabled(HatchRole.PETROCHEM_PAN_GALACTIC);
            if (galactic) break;
        }
        return arbitrate(dark, red, galactic);
    }

    /**
     * 仲裁本体：<b>天界 &gt; 红物质 &gt; 暗物质 &gt; 无</b>。与 {@link #mode(IVoidable)} 拆开是因为这条规则要能被无机器地
     * 断言（本仓库的 JUnit JVM 里既没有 {@code MTEMultiBlockBase} 也没有配方表），而"谁赢"是纯布尔函数；扫描只负责
     * 把三个答案收上来。
     */
    public static HatchRole arbitrate(boolean dark, boolean red, boolean galactic) {
        if (galactic) return HatchRole.PETROCHEM_PAN_GALACTIC;
        if (red) return HatchRole.PETROCHEM_RED_MATTER;
        if (dark) return HatchRole.PETROCHEM_DARK_MATTER;
        return null;
    }

    /** 角色对应的表，或 {@code null}（未注册、或这个角色不归石化模块）。 */
    public static RecipeMap<?> mapOf(HatchRole role) {
        final int index = pe$indexOf(role);
        if (index < 0) return null;
        final RecipeMap<?>[] maps = pe$maps;
        return maps == null ? null : maps[index];
    }

    // ---------------------------------------------------------------- NEI 布局

    /**
     * {@code LargeNEIFrontend} 的行数：{@code (max(输入上限, 输出上限) - 1) / 3 + 1}，与那个类同一口径。
     *
     * <p>我们的三张表是 {@code maxIO(2, 2, 1, 17)}：物品 {@code max(2,2)} 得 1 行，流体 {@code max(1,17)} 得 6 行。
     * 6 行正好踩在 {@code LargeNEIFrontend} 类注释提醒的那条界上（"行数 ≥ 6 时一页放不下两条配方"），而这条提醒对本
     * 模块不成立：GT 的每个 {@code RecipeCategory} 都挂在 {@code GTNEIDefaultHandler} 上，那个类的
     * {@code recipiesPerPage()}（{@code GTNEIDefaultHandler.java:369-371}）恒返回 1，也就是<b>一页一条</b>，行数只
     * 决定背景高度、不会让两条配方叠在一起。结论：不需要 IMC，也不需要调页容量。</p>
     */
    public static int pe$neiRowCount(int maxInputs, int maxOutputs) {
        return (Math.max(maxInputs, maxOutputs) - 1) / PE_NEI_SLOTS_PER_ROW + 1;
    }

    /**
     * NEI 配方背景的高度：{@code 82 + max(物品行 + 流体行 - 4, 0) * 18}，同 {@code LargeNEIFrontend}。
     *
     * <p>本表算出来是 {@code 82 + (1 + 6 - 4) * 18 = 136}：<b>17</b> 个流体槽排成 3 列 × 6 行，行的起点是
     * {@code 8 + 物品行 1 × 18 = 26}、行距 18，所以六行是 {@code y = 26, 44, 62, 80, 98, 116}；三个槽的横坐标是
     * {@code x = 106, 124, 142}（{@code LargeNEIFrontend.java:39-56} 的 {@code UIHelper.getGridPositions(…, 106, 26, 3)}）。
     * 17 个槽正好铺满 5 行加第 6 行的前两格：第 17 格在 {@code (124, 116)}，右缘 {@code 124 + 16 = 140}；整表的右缘仍是
     * 第 3 列的 {@code 142 + 16 = 158 < 170}（那个类的背景宽 170），底边 {@code 116 + 16 = 132 < 136} 仍在背景框内。
     * EU/t 与时长那几行由 {@code GTNEIDefaultHandler#getDescriptionYOffset()} 画在背景之下（{@code 136 + 3 = 139}），
     * 所以最后一个槽与文字也不重叠——这就是"6 行、136 高仍然完整可见"的数值依据。</p>
     */
    public static int pe$neiBackgroundHeight(int itemRows, int fluidRows) {
        return PE_NEI_BASE_HEIGHT + Math.max(itemRows + fluidRows - 4, 0) * PE_NEI_ROW_HEIGHT;
    }

    // ---------------------------------------------------------------- 时长换算

    /**
     * 配方时长：<b>每千升 tick 数 × 输入千升数，向上取整</b>，全仓库唯一的换算点。
     *
     * <p>口径与 GT 原生的四个油蒸馏配方一致（{@code DistilleryRecipes.java:502-552}：石油 64、原油 32、轻油 21、
     * 重油 100 每千升），所以一张表的十二个时长不是抄进去的常量，而是同一处算术的十二次取值——抄十二个数字迟早会
     * 与口径对不上，而测试只测这一个方法。</p>
     *
     * <p><b>不溢出。</b>中间量 {@code 升数 × 系数} 用 {@code long} 算：本模块最大的输入是 13,120,000 L、最大系数
     * 100，即 1.312e9。返回值钳在 {@code Integer.MAX_VALUE} 之下而不是回绕：GT 的时长字段是 {@code int}，且
     * {@code ProcessingLogic.applyRecipe}（:472-474）本来就把 {@code Integer.MAX_VALUE} 当作溢出处死整条配方——
     * 钳到天花板是同一件事的可读版本，而且这个分支对现有十二条永远不成立（最大 1,312,000 tick）。</p>
     */
    public static int durationTicks(long litres, int ticksPerKilolitre) {
        if (litres <= 0L || ticksPerKilolitre <= 0) return 0;
        if (litres > Long.MAX_VALUE / ticksPerKilolitre) return Integer.MAX_VALUE;
        final long product = litres * (long) ticksPerKilolitre;
        final long ticks = (product + 999L) / 1000L;
        return ticks >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) ticks;
    }

    /**
     * 木化行的时长：<b>{@code ceil(原木数 × 5 ÷ 16)}</b>，全仓库唯一的实现点。
     *
     * <p>口径来自 GT 原生木料配方"16 个原木折 5 tick"，被 {@link PePetrochemicalTables#WOOD_LOGS_PER_UNIT} 与
     * {@link PePetrochemicalTables#WOOD_TICKS_PER_UNIT} 记在表一侧，算术只在这里：{@code 24 → 8}、{@code 2000 → 625}、
     * {@code 160000 → 50000}，边界 {@code 1 → 1}、{@code 16 → 5}、{@code 17 → 6}。向上取整与
     * {@link #durationTicks(long, int)} 同一方向（tick 不能是小数），中间量用 {@code long}——{@code 160000 × 5} 仍在
     * {@code int} 内，但下一次改动不一定，所以按 {@code long} 写、并按整数上取整 {@code (n + 15) / 16} 而不是浮点。</p>
     *
     * <p>上限钳在 {@code Integer.MAX_VALUE} 之下而不是回绕，理由与 {@link #durationTicks(long, int)} 相同。</p>
     */
    public static int woodDurationTicks(long logs) {
        if (logs <= 0L) return 0;
        final long ticksPerUnit = PePetrochemicalTables.WOOD_TICKS_PER_UNIT;
        final long logsPerUnit = PePetrochemicalTables.WOOD_LOGS_PER_UNIT;
        if (logs > (Long.MAX_VALUE - (logsPerUnit - 1L)) / ticksPerUnit) return Integer.MAX_VALUE;
        final long ticks = (logs * ticksPerUnit + (logsPerUnit - 1L)) / logsPerUnit;
        return ticks >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) ticks;
    }

    /**
     * 润滑油量：<b>输入量 × 每千升系数 ÷ 1000，向下取整</b>，全仓库唯一的换算点。
     *
     * <p>形状与 {@link #durationTicks(long, int)} 一样（同样只有这一处算术、同样用 {@code long} 装中间量），取舍方向
     * 相反：时长向上取整是因为 GT 的 tick 不能是小数，产物量向下取整是因为不可分的一毫升不该凭空多出来。<b>现有
     * 十五条油料行全部整除</b>（1,640,000 × 4000 ÷ 1000 = 6,560,000、2,584,000 × 1125 ÷ 1000 = 2,907,000 之类），所以取整
     * 分支只是给后来加的行兜底；除以 1000 用的是整数除法本身（{@code (long) 1 / 1000 = 0}），不需要第二个方法。</p>
     *
     * <p><b>不溢出。</b>中间量 {@code 输入量 × 系数} 用 {@code long}：本模块最大的输入是 26,240,000，最大系数 6000，
     * 即 1.5744e11；结果最大 157,440,000，{@code int} 装得下。上限钳在 {@code Integer.MAX_VALUE} 而不是回绕，与
     * {@link #durationTicks(long, int)} 同一个理由（这个分支对现有十五条不可达）。</p>
     */
    public static int lubricantLitres(long litres, int perKilolitre) {
        if (litres <= 0L || perKilolitre <= 0) return 0;
        if (litres > Long.MAX_VALUE / perKilolitre) return Integer.MAX_VALUE;
        final long product = litres * (long) perKilolitre;
        final long amount = product / 1000L;
        return amount >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) amount;
    }

    // ---------------------------------------------------------------- 注册

    /** 注册的一次交付点：游戏内是 GT 的配方表，测试里是一个计数器——两条路径走的是同一段注册代码。 */
    interface PeRecipeSink {

        void add(HatchRole role, PePetrochemicalTables.Recipe recipe);
    }

    /**
     * 把十八条配方交给 {@code sink}，<b>整次注册只成功一次</b>。
     *
     * <p>幂等位与 {@code GTRecipes.pe$register} 同一个形状：先占位再做活，钩子那一遍与兜底那一次因此不会各加一遍
     * （GT 的 {@code RecipeMapBackend#addRecipe} 对重复行不报错，会安静地变成八条）。失败与成功的差别只体现在日志上，
     * 位本身不回退——一条加了一半的表重试一次会得到两倍的行，那比重试更糟。</p>
     *
     * @return 这一次是否真的交过行（{@code false} 表示之前已经注册过）
     */
    static boolean pe$registerOnce(PeRecipeSink sink) {
        if (sink == null) return false;
        synchronized (PE_LOCK) {
            if (pe$done) return false;
            pe$done = true;
        }
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final PePetrochemicalTables.Recipe[] rows = PePetrochemicalTables.forRole(role);
            if (rows == null) continue;
            for (int i = 0; i < rows.length; i++) sink.add(role, rows[i]);
        }
        return true;
    }

    /** 挂到 GT 的 after-postload 排空上，或（已经排空过时）就地注册一次。 */
    public static void pe$schedule() {
        final List<Runnable> hook = GregTechAPI.sAfterGTPostload;
        if (hook != null) {
            hook.add(PePetrochemical::pe$register);
            return;
        }
        PELogger.logWarn(
            "GregTechAPI.sAfterGTPostload is gone already, adding the petrochemical recipe maps synchronously");
        pe$register();
    }

    /**
     * 建三张表并加入十八条配方（幂等）。失败只留一行日志：一张没有行或者根本没有的表会让接管退回原生行为，
     * 而一个在加载期内抛出去的异常会带走整个启动。
     */
    public static boolean pe$register() {
        // 这一行是"我到底加载了哪个产物"的答案：类来自哪个 jar（或哪个 classes 目录）由它自己说出来。
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEPetro] module loaded from " + pe$where());
        try {
            return pe$registerOnce(PePetrochemical::pe$addToMap);
        } catch (Throwable t) {
            PELogger.logWarn("Could not register the petrochemical recipe maps: " + t);
            PEDiagnostics.note("PePetrochemical.pe$register", t);
            return false;
        }
    }

    /**
     * 游戏内的那一行：表还没有就建出来，然后加一条配方。
     *
     * <p>材质/形态的解析都在这里，也只有在游戏内才跑：{@link PePetrochemicalTables} 那一侧是纯字符串，测试 JVM 里
     * 碰不到 {@code Materials}（本仓库的单测没有 Forge 注册表，见 {@code PeHotIngotConversionTest:22-27}）。解析不到
     * 的材质只让这一行少一个产物并打一行 warn——静默丢掉的话，游戏内看到的会是一条"配方能跑但产物不对"的记录。</p>
     */
    private static void pe$addToMap(HatchRole role, PePetrochemicalTables.Recipe recipe) {
        final RecipeMap<?> map = pe$mapFor(role);
        if (map == null) return;
        if (recipe.isWood()) {
            pe$addWoodToMap(role, recipe, map);
            return;
        }
        final Materials input = Materials.get(recipe.input);
        if (input == Materials._NULL) {
            PELogger.logWarn("Petrochemical recipe skipped: unknown material '" + recipe.input + "'");
            return;
        }
        final FluidStack inputStack = pe$fluidOf(input, recipe.litres);
        if (inputStack == null) {
            PELogger.logWarn("Petrochemical recipe skipped: '" + recipe.input + "' has neither a fluid nor a gas");
            return;
        }
        final FluidStack[] fluidOutputs = pe$fluids(recipe);
        final ItemStack[] itemOutputs = pe$items(recipe);
        final int ticks = durationTicks(recipe.litres, recipe.ticksPerKilolitre);
        try {
            final Collection<GTRecipe> built = GTValues.RA.stdBuilder()
                .fluidInputs(inputStack)
                .fluidOutputs(fluidOutputs)
                .itemOutputs(itemOutputs)
                .duration(ticks)
                .eut(TierEU.RECIPE_HV)
                .addTo(map);
            pe$diagnose(role, recipe, ticks, inputStack, built);
        } catch (Throwable t) {
            PELogger.logWarn("Could not add a petrochemical recipe of " + role.name() + " to " + map.unlocalizedName
                + ": " + t);
            PEDiagnostics.note("PePetrochemical.pe$addToMap", t);
        }
    }

    /**
     * 一次流体解析的两个入口：液态（{@code Materials#getFluid}）与气态（{@code Materials#getGas}）。
     *
     * <p><b>为什么必须问两个。</b>GT 的流体按状态只挂在材质的一个字段上：{@code GTFluid#configureMaterials}
     * （{@code GTFluid.java:158-165}）把 {@code GAS} 写进 {@code mGas}、其余写进 {@code mFluid}，于是
     * {@code Materials#getFluid}（{@code Materials.java:3217-3220}）对气态材质返回 {@code null}，唯一入口是
     * {@code Materials#getGas}（:3222-3225）。此前这里只问液态入口，十条气体产物（丁烯/丁二烯/丁烷/丙烷/丙烯/
     * 乙烷/乙烯/甲烷/氢气/氦）因此整条消失，泛银河那两条只剩五个非气体产物。</p>
     */
    interface PeFluidSource<T> {

        T liquid(String material, int millibuckets);

        T gas(String material, int millibuckets);
    }

    /**
     * 一行配方的全部流体产物：表里声明的那些按次序走一遍，末尾再接一条折算出来的润滑油。
     *
     * <p>每一行都<b>先问液态入口，再问气态入口</b>，只有两个都答不出才跳过这一条。纯函数，{@code source} 由调用方给
     * ——所以"气态材质只有气态入口"这条 GT 语义能在没有 Forge 的测试 JVM 里用一个假 source 复现，见
     * {@code PePetrochemicalTest} 的流体条数断言。</p>
     *
     * <p>润滑油也走这两个入口（它就是一个普通流体材质，键是 {@link #PE_LUBRICANT}），排在<b>最后</b>：油料行的每一行
     * 都是"先重油产物、后润滑油"，NEI 的第十六个槽因此固定是润滑油。产物条数与材质状态无关这条性质对它同样成立。</p>
     *
     * <p><b>木化行在这里不产出润滑油那一条。</b>它的 {@code lubricantPerKilolitre} 是 0，
     * {@link #lubricantLitres(long, int)} 因此回 0，下面那段 {@code if (lubricant > 0)} 直接跳过——所以 17 条声明就
     * 交 17 条，不多一条 0 mB 的 {@code FluidStack}（一个 0 量的流体在 GT 的产物结算里是"什么都不写"的移动靶：
     * 有时占一个输出槽，有时吃掉一个槽却什么都不产出）。</p>
     */
    static <T> List<T> pe$resolveFluids(PePetrochemicalTables.Recipe recipe, PeFluidSource<T> source) {
        final List<T> out = new ArrayList<T>(recipe.fluidOutputCount());
        for (int i = 0; i < recipe.fluids.length; i++) {
            final PePetrochemicalTables.Fluid row = recipe.fluids[i];
            T stack = source.liquid(row.material, row.millibuckets);
            if (stack == null) stack = source.gas(row.material, row.millibuckets);
            if (stack == null) continue;
            out.add(stack);
        }
        final int lubricant = lubricantLitres(recipe.litres, recipe.lubricantPerKilolitre);
        if (lubricant > 0) {
            T stack = source.liquid(PE_LUBRICANT, lubricant);
            if (stack == null) stack = source.gas(PE_LUBRICANT, lubricant);
            if (stack != null) out.add(stack);
        }
        return out;
    }

    /** 游戏内的那两个入口：表里写的键解析不到材质时两个都返回 {@code null}。 */
    private static final PeFluidSource<FluidStack> PE_LIVE_FLUIDS = new PeFluidSource<FluidStack>() {

        @Override
        public FluidStack liquid(String material, int millibuckets) {
            final Materials resolved = pe$material(material);
            return resolved == null ? null : resolved.getFluid(millibuckets);
        }

        @Override
        public FluidStack gas(String material, int millibuckets) {
            final Materials resolved = pe$material(material);
            return resolved == null ? null : resolved.getGas(millibuckets);
        }
    };

    /** 表里的材质键解析后的材质，或 {@code null}（这个键没有对应材质）。 */
    private static Materials pe$material(String name) {
        final Materials resolved = Materials.get(name);
        return resolved == Materials._NULL ? null : resolved;
    }

    /** 一个材质的流体：液态入口优先（四个输入都是油，走的是这一支），气态入口兜底。 */
    private static FluidStack pe$fluidOf(Materials material, int millibuckets) {
        final FluidStack liquid = material.getFluid(millibuckets);
        return liquid == null ? material.getGas(millibuckets) : liquid;
    }

    /**
     * 一行配方的全部流体产物（见 {@link #pe$resolveFluids}）；只有真的解析不到时才少一条并留一行日志。
     *
     * <p>日志从"每条跳过的产物一行"改成"这一行少了几个一行"：正常路径一行也不打，而异常路径仍然说得清是哪条配方。</p>
     */
    private static FluidStack[] pe$fluids(PePetrochemicalTables.Recipe recipe) {
        final List<FluidStack> resolved = pe$resolveFluids(recipe, PE_LIVE_FLUIDS);
        if (resolved.size() < recipe.fluidOutputCount()) {
            PELogger.logWarn(
                "Petrochemical fluid outputs of '" + recipe.label()
                    + "' resolved "
                    + resolved.size()
                    + " of "
                    + recipe.fluidOutputCount()
                    + ": a material of that recipe has neither a fluid nor a gas");
        }
        return resolved.toArray(new FluidStack[resolved.size()]);
    }

    /**
     * 木化行的一行 → <b>每个 {@code logWood} 条目各一条 GT 配方</b>，输入量是那一行的原木个数。
     *
     * <p><b>为什么不能只写一条配方。</b>GT 的多方块按物品身份匹配输入：{@code GTRecipe.RecipeItemInput#matchesRecipe}
     * （{@code GTRecipe.java:848-853}）先把玩家交进来的那摞过 {@code GTOreDictUnificator.getAssociation} 归一，
     * 再用 {@code GTUtility.areStacksEqual}（{@code GTUtility.java:1831-1839}）比较，而那个比较只把"同一个物品的不同
     * meta"当同一个东西（{@code WILDCARD = 32767} 那一支），<b>不同物品永远不相等</b>——一条写着某个原木的配方只认
     * 那一个原木。</p>
     *
     * <p><b>为什么 {@code GTOreDictUnificator.get(OrePrefixes.log, Materials.Wood, n)} 也不够。</b>{@code log} 在 GT 里是
     * <b>不可归一</b>的前缀（{@code OrePrefixes.java:315}：构造参数 {@code aIsUnificatable = false}、
     * {@code aIsMaterialBased = false}），于是 {@code GTProxy.registerUnificationEntries}（{@code GTProxy.java:2383-2400}）
     * 只给可归一的前缀建关联，{@code sName2StackMap} 里没有 {@code logWood} 这个名字；那个 {@code get(...)}
     * （{@code GTOreDictUnificator.java:131-142}）于是退到 {@code getFirstOre}，交出来的只是矿辞里的<b>第一个</b>原木。
     * 换句话说：它拿得到"一个代表栈"，拿不到"任何原木都算"。</p>
     *
     * <p><b>GT 自己的写法就是这个循环。</b>{@code ProcessingLog} 对每个 {@code logWood} 条目各调一次
     * {@code addPyrolyeOvenRecipes(ItemStack logStack)}（{@code ProcessingLog.java:21-28} 的 ore 注册入口、
     * {@code :246-332} 的"Add Pyrolyse Oven Recipes for Logs"），每个原木各自一条；gtPlusPlus 的木炭/热解也是这个形状
     * （{@code CokeAndPyrolyseOven.java:40-50}：{@code OreDictionary.getOres("logWood")} 循环 +
     * {@code GTUtility.copyAmount(20, stack)}）。矿辞条目自身可以带 {@code meta = 32767}（例如 BOP 的原木，
     * {@code gtPlusPlus/xmod/bop/blocks/LogBase.java:35}），那一条在那种情况下覆盖该物品的<b>所有</b> meta——这就是
     * "任意原木都算、含模组原木"的完整口径。</p>
     *
     * <p><b>为什么是 {@code itemInputsUnsafe}。</b>原木数最大 160,000，而 {@code GTUtility.copyAmount} 在 64 处截断
     * （{@code GTUtility.java:2862-2870}），{@code itemInputs} 与 {@code itemInputs(Object...)} 两条路都走它
     * （{@code GTRecipeBuilder.java:265-272}、{@code :289-322}）。{@code itemInputsUnsafe}
     * （{@code GTRecipeBuilder.java:277-284}）走 {@code copyAmountUnsafe}（{@code GTUtility.java:2887-2893}），数量按
     * {@code int} 原样带下去；大数量的 GT 配方本来就这么写（{@code ComponentAssemblyLineLoader.java:139} 起），而匹配侧
     * 的合并输入按 {@code long} 累加（{@code GTRecipe.java:418-463}、{@code :549-619}），一格堆叠输入仓就能提供很大的
     * 数量。</p>
     *
     * <p><b>产物数组每条各建一份。</b>{@code GTRecipe} 只存数组引用（{@code GTRecipe.java:168-192}），共用一份会让
     * 同一张表里的几条木化配方在结算时互相看见。</p>
     */
    private static void pe$addWoodToMap(HatchRole role, PePetrochemicalTables.Recipe recipe, RecipeMap<?> map) {
        final List<ItemStack> logs = OreDictionary.getOres(recipe.oreDictInput);
        if (logs.isEmpty()) {
            PELogger.logWarn(
                "Petrochemical wood recipe skipped: the ore dictionary has no '" + recipe.oreDictInput + "'");
            return;
        }
        final int ticks = woodDurationTicks(recipe.logs);
        int added = 0;
        for (int i = 0; i < logs.size(); i++) {
            final ItemStack input = GTUtility.copyAmountUnsafe(recipe.logs, logs.get(i));
            if (input == null) continue;
            try {
                final Collection<GTRecipe> built = GTValues.RA.stdBuilder()
                    .itemInputsUnsafe(input)
                    .fluidOutputs(pe$fluids(recipe))
                    .itemOutputs(pe$items(recipe))
                    .duration(ticks)
                    .eut(TierEU.RECIPE_HV)
                    .addTo(map);
                if (built != null) added += built.size();
            } catch (Throwable t) {
                PELogger.logWarn(
                    "Could not add a petrochemical wood recipe of " + (role == null ? "-" : role.name()) + " to "
                        + map.unlocalizedName
                        + ": "
                        + t);
                PEDiagnostics.note("PePetrochemical.pe$addWoodToMap", t);
            }
        }
        if (GTHatchConfig.diagnostics()) {
            PELogger.logInfo(
                "[PEPetro] "
                    + (role == null ? "-" : role.name())
                    + " "
                    + recipe.label()
                    + " ticksPassed="
                    + ticks
                    + " ores="
                    + logs.size()
                    + " recipes="
                    + added
                    + " fluidOut="
                    + recipe.fluidOutputCount());
        }
    }

    /**
     * 时长诊断：输入量、交给 {@code .duration()} 的整数、GT 最后存进配方的 {@code mDuration}，一行三个数
     * （受 {@code gt_hatch.cfg} 的 {@code diagnostics} 约束）。
     *
     * <p>三个数写在同一行，是因为三者之间的差额只可能出现在中间那一跳上：{@code GTRecipeBuilder#duration(int)}
     * 就是 {@code this.duration = duration}（{@code GTRecipeBuilder.java:376-378}），{@code GTRecipe} 的构造器
     * 原样存（{@code GTRecipe.java:178}），{@code RecipeMapBackend#doAdd} 的两个 transformer 默认是 {@code null}
     * （{@code RecipeMapBackendProperties.java:89-97} 的 {@code transformBuilder}/{@code transformRecipe}）。</p>
     */
    private static void pe$diagnose(HatchRole role, PePetrochemicalTables.Recipe recipe, int ticks, FluidStack inputStack,
        Collection<GTRecipe> built) {
        if (!GTHatchConfig.diagnostics()) return;
        int count = 0;
        int stored = -1;
        if (built != null) {
            for (GTRecipe recipeBuilt : built) {
                stored = recipeBuilt.mDuration;
                count++;
            }
        }
        PELogger.logInfo(
            "[PEPetro] "
                + (role == null ? "-" : role.name())
                + " "
                + recipe.label()
                + " input="
                + recipe.inputAmount()
                + " litres="
                + recipe.litres
                + " ticksPerKilolitre="
                + recipe.ticksPerKilolitre
                + " lubricantPerKilolitre="
                + recipe.lubricantPerKilolitre
                + " lubricant="
                + lubricantLitres(recipe.litres, recipe.lubricantPerKilolitre)
                + " fluidIn="
                + (inputStack == null ? -1 : inputStack.amount)
                + " ticksPassed="
                + ticks
                + " recipes="
                + count
                + " mDuration="
                + stored);
    }

    /**
     * 一行配方的全部物品产物；认不出的形态/材质跳过，理由同 {@link #pe$fluids}。
     *
     * <p><b>数量走 {@code copyAmountUnsafe}，不走 {@code get(prefix, material, count)}。</b>后者的最后一步是
     * {@code GTUtility.copyAmount}（{@code GTOreDictUnificator.java:131-142} → {@code GTUtility.java:2862-2870}），它在
     * 64 处截断：{@code get(prefix, material, 890_403)} 交出来的是一个 <b>64</b> 个的栈。表里十八条配方的物品数量是
     * 109 / 822 / 890_403 / 600 / 60000 这些数，全部由用户给定，所以这里先取"1 个"的栈、再用
     * {@code GTUtility.copyAmountUnsafe}（{@code GTUtility.java:2887-2893}）把表里的个数原样装回去——与输入侧
     * {@code itemInputsUnsafe} 同一个理由（见 {@link #pe$addWoodToMap}）。多块产出大于 64 的栈在 GT 里是常规形态
     * （并行与增产都会乘出这种栈），输出仓按槽拆分存放。</p>
     */
    private static ItemStack[] pe$items(PePetrochemicalTables.Recipe recipe) {
        final ItemStack[] out = new ItemStack[recipe.items.length];
        int size = 0;
        for (int i = 0; i < recipe.items.length; i++) {
            final PePetrochemicalTables.Item row = recipe.items[i];
            final OrePrefixes prefix = pe$prefix(row.prefix);
            final Materials material = Materials.get(row.material);
            if (prefix == null || material == Materials._NULL) {
                PELogger.logWarn("Petrochemical item output skipped: '" + row.prefix + "' x '" + row.material + "'");
                continue;
            }
            final ItemStack single = GTOreDictUnificator.get(prefix, material, 1);
            final ItemStack stack = single == null ? null : GTUtility.copyAmountUnsafe(row.count, single);
            if (stack == null) {
                PELogger.logWarn("Petrochemical item output skipped: no item for '" + row.prefix + "' of '"
                    + row.material + "'");
                continue;
            }
            out[size++] = stack;
        }
        if (size == out.length) return out;
        final ItemStack[] compact = new ItemStack[size];
        System.arraycopy(out, 0, compact, 0, size);
        return compact;
    }

    /**
     * 形态名到 {@code OrePrefixes} 的映射，<b>只认这张表用到的三个</b>：硫粉是 {@code dust}、小撮碳粉是
     * {@code dustTiny}、小堆木炭粉是 {@code dustSmall}。按名字查表要靠 {@code OrePrefixes} 的私有索引，而这三个名字是
     * 写死在表里的常量——多认一个等于给表开了个没有测试的口子。
     */
    private static OrePrefixes pe$prefix(String name) {
        if ("dust".equals(name)) return OrePrefixes.dust;
        if ("dustTiny".equals(name)) return OrePrefixes.dustTiny;
        if ("dustSmall".equals(name)) return OrePrefixes.dustSmall;
        return null;
    }

    /** 角色对应的表，没有就建一张（{@code RecipeMap} 的构造器会自己写进 {@code ALL_RECIPE_MAPS}）。 */
    private static RecipeMap<?> pe$mapFor(HatchRole role) {
        final int index = pe$indexOf(role);
        if (index < 0) return null;
        if (pe$maps == null) pe$maps = new RecipeMap<?>[3];
        RecipeMap<?> map = pe$maps[index];
        if (map != null) return map;
        map = RecipeMapBuilder.of(pe$mapName(role))
            .maxIO(PE_MAX_ITEM_INPUTS, PE_MAX_ITEM_OUTPUTS, PE_MAX_FLUID_INPUTS, PE_MAX_FLUID_OUTPUTS)
            // 大表格前端：一行三个槽位，背景按行数长高（见类注释与 pe$neiRowCount/pe$neiBackgroundHeight）。
            .frontend(LargeNEIFrontend::new)
            .build();
        pe$maps[index] = map;
        PELogger.logInfo("Created the petrochemical recipe map " + map.unlocalizedName);
        return map;
    }

    private static int pe$indexOf(HatchRole role) {
        if (role == HatchRole.PETROCHEM_DARK_MATTER) return 0;
        if (role == HatchRole.PETROCHEM_RED_MATTER) return 1;
        if (role == HatchRole.PETROCHEM_PAN_GALACTIC) return 2;
        return -1;
    }

    /** 本类此刻来自哪里：游戏内是模组 jar 的路径，开发环境是 {@code build/classes} 目录。 */
    private static String pe$where() {
        try {
            final java.security.CodeSource source = PePetrochemical.class.getProtectionDomain().getCodeSource();
            return source == null || source.getLocation() == null ? "?" : source.getLocation().toString();
        } catch (Throwable t) {
            return "?" + t;
        }
    }

    private static String pe$mapName(HatchRole role) {
        if (role == HatchRole.PETROCHEM_DARK_MATTER) return PE_MAP_DARK;
        if (role == HatchRole.PETROCHEM_RED_MATTER) return PE_MAP_RED;
        return PE_MAP_GALACTIC;
    }
}
