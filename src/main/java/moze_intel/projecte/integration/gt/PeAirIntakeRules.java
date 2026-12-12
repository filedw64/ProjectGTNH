package moze_intel.projecte.integration.gt;

import java.util.HashMap;
import java.util.Map;

/**
 * 角色 15（{@link HatchRole#AIR_INTAKE}）的<b>数值表与纯算术</b>：三档容量/速率、三档免堵半径、气路模式三态、
 * 罐内气三族映射，以及<b>稀有档的 20 个维度键产物表</b>（PLAN §0.4 v5 与本切片）。
 *
 * <p><b>为什么单独一个类，而且一个 Forge/GT 类型都不 import。</b>这条线上的每一处判定都要在服务端 tick 里跑
 * （每 20 tick 一次 {@code addFluidToHatch}），可这些判定本身只是查表和除法。把它们放在这里之后，
 * {@code src/test/java} 的 JUnit 可以直接调用，不需要注册表、不需要启动游戏、不构造 {@code FluidStack}——
 * 数值被改错时会先被测试拦住而不是等进游戏才发现（同 {@link PeHatchArithmetic} 的分工）。</p>
 *
 * <p><b>三档数字的出处（见 PLAN §0 第 3 条）。</b>容量与"每秒"是两个独立的数：GT++ 的
 * {@code MTEHatchFluidGenerator} 每 {@code getMaxTickTime()} tick 调一次 {@code fill}，一次填
 * {@code getAmountOfFluidToGenerate()} L（{@code MTEHatchFluidGenerator.java:94-100}、:127-142），
 * 所以"每秒 X L" 就是 {@code getAmountOfFluidToGenerate()=X} + {@code getMaxTickTime()=20}，
 * 不需要另写 tick。三个方块把这四个数各覆写一次（{@code MTEHatchDarkMatterSuper} /
 * {@code MTEHatchRedMatterUltimate} / {@code MTEHatchPanGalactic}）。</p>
 *
 * <p><b>编号陷阱（R2）写在最前面。</b>本文件里的"角色 15"是 1-based 的说话方式；枚举里
 * {@link HatchRole#AIR_INTAKE} 的 {@code ordinal()} 是 {@code 14}，"角色 30"同理是
 * {@link HatchRole#HOT_INGOT_ZERO_COOLING} 的 {@code ordinal()} {@code 29}。包里的 {@code index} 用 ordinal，
 * op 号才是 {@code 30}（{@link MTEHatchProjectEBase#PE_OP_AIR_MODE}）。三套编号不要互相代入。</p>
 *
 * <p><b>气路三态（PLAN §0.0 覆盖 2）。</b>{@code 0} 气态 / {@code 1} 液态 / {@code 2} 稀有，三档各自独立存，
 * NBT 缺省 {@code 0} 就是本功能出现之前的行为。<b>暗/红两档</b>的稀有档只有下界有专属气体
 * （{@code Materials.NefariousGas}），主世界与末地回落气态（{@link #pe$applyMode}）——这一支本切片没有动；
 * <b>泛银河档</b>的稀有档走 {@link #pe$rareProducts} 那张 20 键的表，产物直排角色 5、不进罐。角色 30 的
 * "强制液态"不在这里判定——它读的是角色位（{@link MTEHatchProjectEBase#pe$airModeEffective()}），而角色位是
 * 方块的状态，不是纯算术。</p>
 *
 * <p><b>维度键（维度标记）。</b>标记物品是 GTNEI 的 {@code ItemDimensionDisplay}，两字母键照抄
 * {@code gtneioreplugin/util/DimensionHelper.java} 的 {@code DimNameDisplayed}（共 20 个，{@link #PE_RARE_DIMENSIONS}）。
 * <b>两套映射不要混用</b>：{@link #pe$kindFor} 只回答"罐里进哪一族空气"（{@code Ow}/{@code Ne}/{@code ED} 三族，
 * 其余维度回落主世界），稀有档则按 {@link #pe$dimensionKeyFor} 查出完整维度键、再查
 * {@link #pe$rareProducts} 那张 20 键的产物表（表外的键 = 空输出）。空槽（没有标记）两套都按方块所在维度判。</p>
 */
public final class PeAirIntakeRules {

    private PeAirIntakeRules() {}

    // ---------------------------------------------------------------- 三个方块

    /** 暗物质档的方块 token，与 {@code HatchRole#displayName(String)} / {@code pe$loreBlock()} 同一个串。 */
    public static final String BLOCK_DARK = "dark_matter";
    /** 红物质档的方块 token。 */
    public static final String BLOCK_RED = "red_matter";
    /** 泛银河档的方块 token；三档里唯一带维度标记格的一档。 */
    public static final String BLOCK_PAN = "pan_galactic";

    // ---------------------------------------------------------------- 容量与速率（PLAN §0 第 3 条）

    /** 暗物质档的罐容量：256,000 L，按 25,600 L/s 计 10 s 灌满。 */
    public static final int PE_CAPACITY_DARK = 256_000;
    /** 红物质档的罐容量：7,680,000 L，按 2,560,000 L/s 计 3 s 灌满。 */
    public static final int PE_CAPACITY_RED = 7_680_000;
    /** 泛银河档的罐容量：2,000,000,000 L，1 s 灌满；仍小于 {@code Integer.MAX_VALUE}。 */
    public static final int PE_CAPACITY_PAN = 2_000_000_000;
    /** 暗物质档每 20 tick 灌入的量 = 容量 / 10。 */
    public static final int PE_PER_SECOND_DARK = 25_600;
    /** 红物质档每 20 tick 灌入的量 = 容量 / 3。 */
    public static final int PE_PER_SECOND_RED = 2_560_000;
    /** 泛银河档每 20 tick 灌入的量 = 容量，即一次灌注正好灌满。 */
    public static final int PE_PER_SECOND_PAN = 2_000_000_000;
    /** GT++ 进气仓的周期：{@code getMaxTickTime()} 的默认值，也是三档共用的周期（{@code MTEHatchAirIntake.java:60-62}）。 */
    public static final int PE_TICKS_PER_FILL = 20;

    /** 容量钩子的"沿用父类"返回值：GT++ 的 128,000 L（{@code MTEHatchAirIntake.java:64-67}）。 */
    public static final int PE_CAPACITY_PARENT = -1;
    /** 速率钩子的"沿用父类"返回值：GT++ 的 5,000 L / 20 tick（{@code MTEHatchAirIntake.java:54-58}）。 */
    public static final int PE_PER_SECOND_PARENT = -1;

    // ---------------------------------------------------------------- 免堵半径（PLAN §0 第 1 条，属于进气仓的那一半）

    /** 免堵半径钩子的"沿用父类"返回值：GT 的"正前方那一格必须是空气"（{@code MTEHatchAirIntake.java:69-75}）。 */
    public static final int PE_RADIUS_PARENT = -1;
    /** 暗物质档：以方块为中心 ±2，即 5x5x5 内任意一格空气即可产气。 */
    public static final int PE_RADIUS_DARK = 2;
    /** 红物质档：±3，即 7x7x7。 */
    public static final int PE_RADIUS_RED = 3;
    /** 泛银河档：无条件，一次扫描都不做。 */
    public static final int PE_RADIUS_UNLIMITED = Integer.MAX_VALUE;

    /**
     * 旧"标记格在库存里的下标"约定的"本方块没有这一格"返回值（暗物质/红物质档，以及所有不是角色 15 的方块）。
     *
     * <p><b>已被 PLAN §0.3 第 2 条取代。</b>标记不再占 {@code mInventory} 的一格，所以没有"下标"可答；方块用
     * {@code MTEHatchProjectEBase#pe$dimensionMarkerSupported()} 答"有没有这一格"，库存对象是
     * {@link PeDimensionMarkerSlot}。常量保留只是为了 A 版计划里的引用还能解析，别在新代码里用它。
     */
    public static final int PE_NO_MARKER_SLOT = -1;

    // ---------------------------------------------------------------- 气路模式（PLAN §0.0 覆盖 2）

    /** 气路模式：气态。缺省值，也是旧存档/未触碰这一行的方块的行为。 */
    public static final int PE_AIR_MODE_GAS = 0;
    /** 气路模式：液态。角色 30 开启时被强制成这一档（{@link MTEHatchProjectEBase#pe$airModeEffective()}）。 */
    public static final int PE_AIR_MODE_LIQUID = 1;
    /** 气路模式：稀有。只有下界有专属气体（{@code Materials.NefariousGas}），其余维度回落气态。 */
    public static final int PE_AIR_MODE_RARE = 2;
    /** 合法模式数：按钮是 {@code 0 → 1 → 2 → 0} 的循环键，越界的数没有意义。 */
    public static final int PE_AIR_MODE_COUNT = 3;
    /** NBT 缺省与 {@code pe$airMode} 字段的初值：气态。 */
    public static final int PE_AIR_MODE_DEFAULT = PE_AIR_MODE_GAS;

    // ---------------------------------------------------------------- 维度键（gtneioreplugin 的标记方块）

    /*
     * 键表照抄 {@code gtneioreplugin/util/DimensionHelper.java} 的 {@code DimNameDisplayed}（NEI 的维度缩写，
     * 顺序是进度顺序而不是字母序）：{@code Ow} 主世界、{@code Ne} 下界、{@code TF} 暮色森林、{@code ED} 末地、
     * {@code EA} 末地小行星，随后 T1..T10 各个星球，最后 {@code DD} 是 Underdark（漆黑世界）。
     *
     * <p><b>键是字符串而不是枚举，是因为它们来自物品。</b>维度标记是 GTNEI 的 {@code ItemDimensionDisplay}
     * （{@code ItemDimensionDisplay.getDimension} 答的就是这几个两字母键，见
     * {@link PeDimensionMarker#pe$token}），而两字母键在整合包里可能被 GTNEI 的配置改写；把它们做成字符串常量，
     * 表外的键就自动是"空输出"，不需要为每一个新维度改代码。</p>
     */

    /** 维度键：主世界（{@code gtnop.world.Overworld}）。 */
    public static final String DIM_OVERWORLD = "Ow";
    /** 维度键：下界（{@code gtnop.world.Nether}）。 */
    public static final String DIM_NETHER = "Ne";
    /** 维度键：暮色森林（{@code gtnop.world.Twilight}）。 */
    public static final String DIM_TWILIGHT = "TF";
    /** 维度键：末地（{@code gtnop.world.TheEnd}）。 */
    public static final String DIM_END = "ED";
    /** 维度键：末地小行星（{@code gtnop.world.EndAsteroid}）。 */
    public static final String DIM_END_ASTEROID = "EA";
    /** 维度键：月球（{@code gtnop.world.Moon}）。 */
    public static final String DIM_MOON = "Mo";
    /** 维度键：火星（{@code gtnop.world.Mars}）。 */
    public static final String DIM_MARS = "Ma";
    /** 维度键：水星（{@code gtnop.world.Mercury}）。 */
    public static final String DIM_MERCURY = "Me";
    /** 维度键：金星（{@code gtnop.world.Venus}）。 */
    public static final String DIM_VENUS = "Ve";
    /** 维度键：小行星带（{@code gtnop.world.Asteroids}）。 */
    public static final String DIM_ASTEROIDS = "As";
    /** 维度键：罗斯128b（{@code gtnop.world.Ross128b}）。 */
    public static final String DIM_ROSS128B = "Rb";
    /** 维度键：罗斯128ba（{@code gtnop.world.Ross128ba}）。 */
    public static final String DIM_ROSS128BA = "Ra";
    /** 维度键：妊神星（{@code gtnop.world.Haumea}）。 */
    public static final String DIM_HAUMEA = "Ha";
    /** 维度键：巴纳德C（{@code gtnop.world.BarnardC}）。 */
    public static final String DIM_BARNARD_C = "BC";
    /** 维度键：巴纳德E（{@code gtnop.world.BarnardE}）。 */
    public static final String DIM_BARNARD_E = "BE";
    /** 维度键：巴纳德F（{@code gtnop.world.BarnardF}）。 */
    public static final String DIM_BARNARD_F = "BF";
    /** 维度键：鲸鱼座T星E（{@code gtnop.world.TcetiE}）。 */
    public static final String DIM_TAUCETI_E = "TE";
    /** 维度键：织女B（{@code gtnop.world.VegaB}）。 */
    public static final String DIM_VEGA_B = "VB";
    /** 维度键：迈罕带（AmunRa 的 MehenBelt；GTNEI 的 {@code DimNameDisplayed} 里也写作 {@code MB}）。 */
    public static final String DIM_MEHEN_BELT = "MB";
    /** 维度键：漆黑世界（{@code gtnop.world.Underdark}，GTNEI 里是最后一个 {@code DD}）。 */
    public static final String DIM_UNDERDARK = "DD";

    /** 主世界的维度标记键（{@link #DIM_OVERWORLD} 的旧名）。 */
    public static final String TOKEN_OVERWORLD = DIM_OVERWORLD;
    /** 下界的维度标记键（{@link #DIM_NETHER} 的旧名）。 */
    public static final String TOKEN_NETHER = DIM_NETHER;
    /** 末地的维度标记键（{@link #DIM_END} 的旧名）。 */
    public static final String TOKEN_END = DIM_END;

    /** 方块所在维度 id：下界。与 {@code MTEHatchAirIntake.getFluidToGenerate} 的 {@code id == -1} 同一个判定。 */
    public static final int DIMENSION_NETHER = -1;
    /** 方块所在维度 id：末地。SNL 的末地 mixin 用的是同一个 id（{@code MixinMTEHatchAirIntake}）。 */
    public static final int DIMENSION_END = 1;

    /**
     * 一条气路能产出哪一族空气。<b>只有三族</b>：主世界、下界、末地。稀有气体不是第四族，而是下界那一族的
     * 另一种模式（{@link #PE_AIR_MODE_RARE}）——所以"该档位是否支持稀有气"问的是这个枚举值，不是方块档位。
     */
    public enum Kind {

        /** {@code Materials.Air} / {@code Materials.LiquidAir}；所有没有专属气体的维度都回落这里。 */
        AIR,
        /** {@code Materials.NetherAir} / {@code Materials.NetherSemiFluid}；稀有档是 {@code Materials.NefariousGas}。 */
        NETHER_AIR,
        /** SNL 的 {@code GTNLMaterials.EnderAir} / {@code LiquidEnderAir}；未装 SNL 时由解析层回落 {@link #AIR}。 */
        ENDER_AIR
    }

    // ---------------------------------------------------------------- 纯函数

    /**
     * 方块所在维度 → 产物档位：{@code -1} 下界、{@code 1} 末地、其余（含 {@code 0} 主世界与所有模组维度）主世界。
     *
     * <p>与 GT++ 的写法一致：{@code MTEHatchAirIntake.getFluidToGenerate}（:41-52）只认 {@code -1}，
     * 末地那一支是本模组自己加的（SNL 的 mixin 也走 {@code id == 1}）。</p>
     */
    public static Kind pe$kindOfDimension(int dimensionId) {
        if (dimensionId == DIMENSION_NETHER) return Kind.NETHER_AIR;
        if (dimensionId == DIMENSION_END) return Kind.ENDER_AIR;
        return Kind.AIR;
    }

    /**
     * 维度标记键 → 产物档位：{@code Ne} 下界、{@code ED} 末地、{@code Ow} 与其余一切（含 {@code null}/空串）
     * 主世界。
     *
     * <p>键表里还有 {@code TF}（暮色）、{@code Mo}/{@code Ma}/{@code As}/{@code EA} 等维度，本模组对它们没有
     * 专属气体，也不打算猜：回落主世界空气是计划里写死的答案（§0 第 6 条）。</p>
     */
    public static Kind pe$kindOfToken(String token) {
        if (token == null) return Kind.AIR;
        if (TOKEN_NETHER.equals(token)) return Kind.NETHER_AIR;
        if (TOKEN_END.equals(token)) return Kind.ENDER_AIR;
        return Kind.AIR;
    }

    /**
     * 标记优先、空槽退回方块所在维度：{@code markerToken} 非空就只信它。
     *
     * <p>"标记优先"是这条功能的语义本身：玩家放一枚下界标记在主世界，要的就是下界空气，而不是"主世界的空气
     * 加上一个标记"。{@code null}/空串 = 槽是空的 = 按方块所在维度（{@link #pe$kindOfDimension}）。</p>
     */
    public static Kind pe$kindFor(String markerToken, int dimensionId) {
        if (markerToken == null || markerToken.isEmpty()) return pe$kindOfDimension(dimensionId);
        return pe$kindOfToken(markerToken);
    }

    /** 该档位是否支持稀有气：<b>只有下界那一族</b>（{@code Materials.NefariousGas}）。 */
    public static boolean pe$rareSupported(Kind kind) {
        return kind == Kind.NETHER_AIR;
    }

    /**
     * 把模式套到产出一族上：气态/液态只改物态、不改族；稀有档在不支持的维度上回落<b>气态</b>。
     *
     * <p>回落的是"本维度的普通空气"而不是"留空"，因为父类 {@code fill} 的硬门槛是
     * {@code aFluid.getFluid() != getFluidToGenerate()}（{@code MTEHatchFluidGenerator.java:155-160}）：
     * 解析层返回 null 会让这一格永远不进料（R3 的同型坑）。</p>
     */
    public static Kind pe$applyMode(Kind kind, int mode) {
        final Kind base = kind == null ? Kind.AIR : kind;
        if (mode == PE_AIR_MODE_RARE) return pe$rareSupported(base) ? base : Kind.AIR;
        return base;
    }

    /** 该模式是否要求液态那一半材质：只有 {@link #PE_AIR_MODE_LIQUID}；稀有档是气体。 */
    public static boolean pe$liquidMode(int mode) {
        return mode == PE_AIR_MODE_LIQUID;
    }

    /** 模式是否合法（{@code 0..2}）；op 30 收到别的数一律<b>拒绝</b>而不是钳位（§3.4 E 的规矩）。 */
    public static boolean pe$validAirMode(int mode) {
        return mode >= PE_AIR_MODE_GAS && mode < PE_AIR_MODE_COUNT;
    }

    /**
     * 读档/读描述包时的归一：合法值原样返回，其余一律 {@link #PE_AIR_MODE_DEFAULT}。
     *
     * <p>与 {@link #pe$validAirMode} 分两处用：op 收到越界值要拒绝（客户端输入必须被挡），而存档里的越界值
     * 只能收拾成缺省——拒绝一个存档等于让方块带着坏数字活一辈子。</p>
     */
    public static int pe$normalizeAirMode(int mode) {
        return pe$validAirMode(mode) ? mode : PE_AIR_MODE_DEFAULT;
    }

    /** 循环按钮的下一档：{@code 0 → 1 → 2 → 0}。面板上那一个按钮每次点都问这一格。 */
    public static int pe$nextAirMode(int mode) {
        return (pe$normalizeAirMode(mode) + 1) % PE_AIR_MODE_COUNT;
    }

    // ---------------------------------------------------------------- 多气直排：按维度键查表（PLAN §0.4 v5 + 本切片任务书）

    /*
     * 这一节是稀有气路的<b>规格表</b>：只有泛银河档的稀有档（{@link #PE_AIR_MODE_RARE}）走它，暗/红两档的稀有档
     * 仍是"单项稀有气进罐"（本切片不动它们）。产物不再进罐，而是每 {@link #PE_TICKS_PER_FILL} tick 把这一维度的
     * <b>全部产物</b>直接推进角色 5（ME 流体输出仓，见
     * {@code MTEHatchOutputMEPort#pe$storeBulk(FluidStack, long)}）；角色 5 未开或不可用就整批丢弃
     * （宿主口径：不缓存、不回退、不掉地）。
     *
     * <p><b>v5 → 本切片：从"三族 Kind"改成"按维度键查表"。</b>v5 的稀有档只有主世界/下界/末地三族，其余维度一律
     * 回落主世界；宿主在 2026-11-12 把稀有档扩成 20 个维度键各有一张表（{@link #PE_RARE_DIMENSIONS}），表外的键是
     * <b>空输出</b>（页面印"无法捕集有效成分"）。气态/液态两档仍走 {@link Kind}——它们只改物态、不分维度。</p>
     *
     * <p><b>为什么 token 是字符串而不是 {@code Fluid}。</b>本类一个 Forge/GT 类型都不 import（见类注释）：这张表要在
     * 无游戏环境的 JUnit 里被逐条断言，而 {@code Fluid} 是 Forge 的类。token 到材质的翻译全在
     * {@link PeAirIntakeFluids#pe$stack(String, int)} 那一侧，本类只回答"哪个维度出哪几条、每秒多少"。
     * <b>表里的数字就是规格，翻译失败只影响那一条的产出，不影响别的条目</b>：液态魔力走注册名反射、碘走 GT++ 材质
     * 再退 {@code FluidRegistry}、"不明液体"走 GT 自己的注册名 {@code unknowwater}，三条退路都在解析层。</p>
     *
     * <p><b>单位：L/s 是规格，投递量就是它。</b>机器每 {@link #PE_TICKS_PER_FILL} tick 推一次，一次推
     * {@link Product#perDelivery()} = {@link Product#perSecond}，<b>不再要求整除 20</b>：{@code DD} 那一组是
     * 71,428,571 L/s（28 条合计 1,999,999,988 L/s），除不尽 20。{@link Product#perTick} 只是"按每 tick 平均"的
     * 参考值（{@code perSecond / 20} 向下取整），<b>没有任何调用点拿它投递</b>，所以那条余数不会丢。</p>
     */

    /** 产物 token：氦，{@code Materials.Helium}。 */
    public static final String PRODUCT_HELIUM = "helium";
    /** 产物 token：氖，{@code WerkstoffLoader.Neon}。 */
    public static final String PRODUCT_NEON = "neon";
    /** 产物 token：氩，{@code Materials.Argon}。 */
    public static final String PRODUCT_ARGON = "argon";
    /** 产物 token：氪，{@code WerkstoffLoader.Krypton}。 */
    public static final String PRODUCT_KRYPTON = "krypton";
    /** 产物 token：氙，{@code WerkstoffLoader.Xenon}。 */
    public static final String PRODUCT_XENON = "xenon";
    /** 产物 token：邪恶气体，{@code Materials.NefariousGas}（下界那一族唯一的稀有气）。 */
    public static final String PRODUCT_NEFARIOUS_GAS = "nefarious_gas";
    /**
     * 产物 token：蒽，{@code GTPPFluids.Anthracene}。
     *
     * <p><b>它不是稀有气体</b>：蒽是芳香烃（三个稠合苯环），只是 GT++ 把它当作非熔融流体注册，所以在下界这一族里
     * 与稀有气体同路产出。名字放这里的理由是"同一张表、同一条投递路径"，不是化学分类。</p>
     */
    public static final String PRODUCT_ANTHRACENE = "anthracene";
    /** 产物 token：氘，{@code Materials.Deuterium}。 */
    public static final String PRODUCT_DEUTERIUM = "deuterium";
    /** 产物 token：氚，{@code Materials.Tritium}。 */
    public static final String PRODUCT_TRITIUM = "tritium";
    /** 产物 token：氦-3，{@code Materials.Helium_3}（字段名带下划线，不是 {@code Helium3}）。 */
    public static final String PRODUCT_HELIUM_3 = "helium_3";
    /** 产物 token：氡，{@code Materials.Radon}。 */
    public static final String PRODUCT_RADON = "radon";
    /** 产物 token：氢，{@code Materials.Hydrogen}。 */
    public static final String PRODUCT_HYDROGEN = "hydrogen";
    /** 产物 token：氧，{@code Materials.Oxygen}。 */
    public static final String PRODUCT_OXYGEN = "oxygen";
    /** 产物 token：臭氧，{@code Materials.Ozone}。 */
    public static final String PRODUCT_OZONE = "ozone";
    /** 产物 token：过氧化氢，{@code GTPPFluids.HydrogenPeroxide}。 */
    public static final String PRODUCT_HYDROGEN_PEROXIDE = "hydrogen_peroxide";
    /** 产物 token：氮，{@code Materials.Nitrogen}。 */
    public static final String PRODUCT_NITROGEN = "nitrogen";
    /** 产物 token：一氧化氮，{@code Materials.NitricOxide}。 */
    public static final String PRODUCT_NITRIC_OXIDE = "nitric_oxide";
    /** 产物 token：一氧化二氮，{@code Materials.NitrousOxide}。 */
    public static final String PRODUCT_NITROUS_OXIDE = "nitrous_oxide";
    /** 产物 token：一氧化碳，{@code Materials.CarbonMonoxide}。 */
    public static final String PRODUCT_CARBON_MONOXIDE = "carbon_monoxide";
    /** 产物 token：二氧化碳，{@code Materials.CarbonDioxide}。 */
    public static final String PRODUCT_CARBON_DIOXIDE = "carbon_dioxide";
    /** 产物 token：甲烷，{@code Materials.Methane}。 */
    public static final String PRODUCT_METHANE = "methane";
    /**
     * 产物 token：乙炔，{@code MaterialsKevlar.Acetylene}。
     *
     * <p>它是 {@code MaterialBuilder} 建出来的流体（{@code MaterialsKevlar.java:243}），所以解析层先问
     * {@code getFluid(1)} 再拿 {@code getGas(1)} 兜底，与 GT 的气体材质相反（见
     * {@link PeAirIntakeFluids}）。</p>
     */
    public static final String PRODUCT_ACETYLENE = "acetylene";
    /** 产物 token：乙烯，{@code Materials.Ethylene}。 */
    public static final String PRODUCT_ETHYLENE = "ethylene";
    /** 产物 token：乙烷，{@code Materials.Ethane}。 */
    public static final String PRODUCT_ETHANE = "ethane";
    /** 产物 token：甲醛，{@code GTPPFluids.Formaldehyde}。 */
    public static final String PRODUCT_FORMALDEHYDE = "formaldehyde";
    /** 产物 token：氨，{@code Materials.Ammonia}。 */
    public static final String PRODUCT_AMMONIA = "ammonia";
    /**
     * 产物 token：硫化氢，{@code Materials.HydricSulfide}。
     *
     * <p><b>字段名是 {@code HydricSulfide}，不是 {@code HydrogenSulfide}</b>：GT 的命名沿用旧化学译名，
     * 照字面猜出来的那个字段在编译期就不存在（宿主已逐个核实，见任务书的材质映射表）。</p>
     */
    public static final String PRODUCT_HYDRIC_SULFIDE = "hydric_sulfide";
    /** 产物 token：二氧化硫，{@code Materials.SulfurDioxide}。 */
    public static final String PRODUCT_SULFUR_DIOXIDE = "sulfur_dioxide";
    /** 产物 token：氯化氢，{@code Materials.HydrochloricAcid}。 */
    public static final String PRODUCT_HYDROCHLORIC_ACID = "hydrochloric_acid";
    /** 产物 token：氟化氢，{@code Materials.HydrofluoricAcid}。 */
    public static final String PRODUCT_HYDROFLUORIC_ACID = "hydrofluoric_acid";
    /**
     * 产物 token：碘，{@code MaterialsElements#IODINE}（GT++，不是 GT 的 {@code Materials}）。
     *
     * <p>GT 5.09 的 {@code Materials} 里没有 Iodine（宿主核实），所以主解析走 GT++ 的材质，取不到再退
     * {@code FluidRegistry.getFluid("iodine")}（{@code gtPlusPlus} 自己的配方池也是这么找碘的，
     * {@code RecipeLoaderChemicalSkips.java:439}）。</p>
     */
    public static final String PRODUCT_IODINE = "iodine";
    /** 产物 token：异氙，{@code Materials.Xenoxene}（GT 的稀有气体化合物，不是把氙换个名字）。 */
    public static final String PRODUCT_XENOXENE = "xenoxene";
    /** 产物 token：熔融钾，{@code Materials.Kalium?} 不——是 {@code Materials.Potassium.getMolten(1)}。 */
    public static final String PRODUCT_MOLTEN_POTASSIUM = "molten_potassium";
    /** 产物 token：熔融铁，{@code Materials.Iron.getMolten(1)}。 */
    public static final String PRODUCT_MOLTEN_IRON = "molten_iron";
    /** 产物 token：熔融钙，{@code Materials.Calcium.getMolten(1)}。 */
    public static final String PRODUCT_MOLTEN_CALCIUM = "molten_calcium";
    /** 产物 token：熔融硅，{@code Materials.Silicon.getMolten(1)}。 */
    public static final String PRODUCT_MOLTEN_SILICON = "molten_silicon";
    /** 产物 token：熔融镁，{@code Materials.Magnesium.getMolten(1)}。 */
    public static final String PRODUCT_MOLTEN_MAGNESIUM = "molten_magnesium";
    /**
     * 产物 token：液态魔力。
     *
     * <p><b>本工程没有它的材质类</b>（GT 树里没有、Botania 也不是本工程的依赖），所以解析层只按注册名反射：
     * {@code FluidRegistry.getFluid("liquidmana")}，再试 {@code "fluidmana"}。两条都取不到就跳过这一条并只记一行
     * warn（不刷屏）——<b>禁止硬依赖任何一个整合包外的类</b>。本 token 只出现在 {@code TF}（暮色森林）。</p>
     */
    public static final String PRODUCT_LIQUID_MANA = "liquid_mana";
    /**
     * 产物 token：不明液体（{@code Unknown Liquid}，GT 的 UHV 抽取液）。
     *
     * <p><b>注册名是 {@code unknowwater}</b>——拼写不是笔误，GT 源码的注释就写着这一句
     * （{@code gregtech/api/enums/UndergroundFluidNames.java:33} 的 {@code unknownWater("unknowwater", …)}，
     * 另见 {@code gregtech/common/items/ItemComb.java:933}、{@code gtnhintergalactic/recipe/SpacePumpingRecipes.java:87}）。
     * 它没有可写的 GT 材质字段，所以解析层走 {@code FluidRegistry.getFluid("unknowwater")}；整合包把它删掉时
     * 这一条按普通"解析失败"处理（跳过并只记一次日志），页面印的是"缺材质"那一句。</p>
     */
    public static final String PRODUCT_UNKNOWN_LIQUID = "unknown_liquid";
    /**
     * 产物 token：气态末地空气（SNL 的 {@code GTNLMaterials.EnderAir}）。
     *
     * <p><b>v5 之后不再出现在任何产物表里</b>：末地稀有档在 SNL 缺席时整档回落成主世界那五条
     * （见 {@link #pe$rareProducts}），比合成一条凑数的气态空气更符合宿主口径。token 与解析分支保留，因为页面/
     * 文档还要能解释这条历史产物，且解析层对 {@code Kind#ENDER_AIR} 的那条回落链要一个名字。</p>
     */
    public static final String PRODUCT_ENDER_AIR = "ender_air";

    /**
     * 一条直排产物：{@link #token}（流体 token，翻译在 {@link PeAirIntakeFluids}）、{@link #perSecond}（L/s，规格
     * 单位）与 {@link #perTick}（L/tick，= 每秒 ÷ 20 向下取整，<b>仅供参考，不参与投递</b>）。
     *
     * <p><b>不可变。</b>表是 {@code static final} 的共享实例，页面与产出口都直接读它；任何一处改字段都会污染另一处，
     * 所以三个字段都是 {@code final}，表本身也只在本类的静态初始化器里构造一次。</p>
     */
    public static final class Product {

        /** 流体 token，取值是 {@code PRODUCT_*} 常量之一。 */
        public final String token;
        /** 规格速率：每秒多少 L（PLAN §0.4 v5 的表就是这一列）。 */
        public final int perSecond;
        /**
         * 参考速率：每 tick 平均多少 L，= {@link #perSecond} ÷ {@link #PE_TICKS_PER_FILL} <b>向下取整</b>。
         *
         * <p>本切片的规格里有除不尽 20 的条目（{@code DD} 的 71,428,571），所以这个数<b>不能</b>再乘回 20 当投递量：
         * 那会每次少 11 L。投递一律看 {@link #perDelivery()}。</p>
         */
        public final int perTick;

        private Product(String aToken, int aPerSecond) {
            this.token = aToken;
            this.perSecond = aPerSecond;
            this.perTick = aPerSecond / PE_TICKS_PER_FILL;
        }

        /**
         * 一次投递的量（= {@link #perSecond}）：产出口每 {@link #PE_TICKS_PER_FILL} tick 推这一次。
         *
         * <p><b>就是每秒的数，不再 ÷20×20。</b>旧版这里写的是 {@code perTick * 20}，在"必须整除 20"的口径下与
         * {@code perSecond} 相同；本切片放开整除要求后两者只在整除时相等，而规格给的是 L/s，所以投递量取
         * {@code perSecond}——{@code DD} 的 28 条各自 71,428,571 L，一条都不截断。</p>
         */
        public int perDelivery() {
            return perSecond;
        }
    }

    // ---------------------------------------------------------------- 产物表（20 个维度键，L/s）

    /** 主世界稀有档：氦 10,480、氖 36,360、氩 18,680,000、氪 2,280、氙 180（全部 L/s）。 */
    private static final Product[] PE_PRODUCTS_OVERWORLD = { new Product(PRODUCT_HELIUM, 10_480),
        new Product(PRODUCT_NEON, 36_360), new Product(PRODUCT_ARGON, 18_680_000), new Product(PRODUCT_KRYPTON, 2_280),
        new Product(PRODUCT_XENON, 180) };

    /**
     * 下界稀有档：邪恶气体 160,000,000、氖 720,000,000、蒽 1,320,000,000（全部 L/s）。
     *
     * <p>三条之和 2,200,000,000 超过 {@code Integer.MAX_VALUE}，<b>单条都在 int 里</b>，而这里从不求和。</p>
     */
    private static final Product[] PE_PRODUCTS_NETHER = { new Product(PRODUCT_NEFARIOUS_GAS, 160_000_000),
        new Product(PRODUCT_NEON, 720_000_000), new Product(PRODUCT_ANTHRACENE, 1_320_000_000) };

    /** 末地稀有档（需 SNL）：氘 400,000,000、氚 100,000,000、氦-3 120,000,000、氪/氙/氡各 10,000,000（L/s）。 */
    private static final Product[] PE_PRODUCTS_END = { new Product(PRODUCT_DEUTERIUM, 400_000_000),
        new Product(PRODUCT_TRITIUM, 100_000_000), new Product(PRODUCT_HELIUM_3, 120_000_000),
        new Product(PRODUCT_KRYPTON, 10_000_000), new Product(PRODUCT_XENON, 10_000_000),
        new Product(PRODUCT_RADON, 10_000_000) };

    /**
     * 未装 SNL 时末地稀有档的旧回落总量（L/s）：末地六条之和 650,000,000。
     *
     * <p><b>已不参与分派，只留作历史与断言。</b>宿主在 2026-11-11 把这支改成"回落到主世界那五条"
     * （见 {@link #pe$rareProducts}）：末地键在 SNL 缺席时不再合成一条气态空气，而是直接给主世界那一组，
     * 于是"选末地标记但没装 SNL"得到的产物与"选主世界"完全一致。这个常量仍被测试用来钉住"六条之和"这一事实，
     * 产物表本身不再是它。</p>
     */
    public static final int PE_END_FALLBACK_PER_SECOND = 650_000_000;

    /**
     * 暮色森林：<b>装了 TwistSpaceTechnology 时</b> = 主世界那五条 + 液态魔力 120,000,000 L/s；
     * <b>没装时</b> = 纯主世界那五条（见 {@link #pe$rareProducts}）。
     *
     * <p>液态魔力不是 GTNH 原生内容，来自 TST 注册的 Bartworks 材质（{@code bw.LiquidMana}）；没装那个模组时这一条
     * 根本没有流体可出，于是整档退成主世界那一组——而不是留一个永远解析失败的条目。</p>
     */
    private static final Product[] PE_PRODUCTS_TWILIGHT = { new Product(PRODUCT_HELIUM, 10_480),
        new Product(PRODUCT_NEON, 36_360), new Product(PRODUCT_ARGON, 18_680_000), new Product(PRODUCT_KRYPTON, 2_280),
        new Product(PRODUCT_XENON, 180), new Product(PRODUCT_LIQUID_MANA, 120_000_000) };

    /** 月球：甲烷 / 氨 / 二氧化碳，各 12,000,000 L/s。 */
    private static final Product[] PE_PRODUCTS_MOON = { new Product(PRODUCT_METHANE, 12_000_000),
        new Product(PRODUCT_AMMONIA, 12_000_000), new Product(PRODUCT_CARBON_DIOXIDE, 12_000_000) };

    /** 火星：氮 54,000,000、氩 32,000,000、氧 2,600,000、一氧化碳 1,500,000、一氧化氮 200,000（L/s）。 */
    private static final Product[] PE_PRODUCTS_MARS = { new Product(PRODUCT_NITROGEN, 54_000_000),
        new Product(PRODUCT_ARGON, 32_000_000), new Product(PRODUCT_OXYGEN, 2_600_000),
        new Product(PRODUCT_CARBON_MONOXIDE, 1_500_000), new Product(PRODUCT_NITRIC_OXIDE, 200_000) };

    /** 水星：熔融钾 10,000,000 L/s（橙字提示"表面溅射现象明显"，见 {@link #pe$rareNotes}）。 */
    private static final Product[] PE_PRODUCTS_MERCURY = { new Product(PRODUCT_MOLTEN_POTASSIUM, 10_000_000) };

    /** 金星：二氧化硫 300,000、氩 140,000、一氧化碳 47,000、氦 24,000、氖 14,000（L/s）。 */
    private static final Product[] PE_PRODUCTS_VENUS = { new Product(PRODUCT_SULFUR_DIOXIDE, 300_000),
        new Product(PRODUCT_ARGON, 140_000), new Product(PRODUCT_CARBON_MONOXIDE, 47_000),
        new Product(PRODUCT_HELIUM, 24_000), new Product(PRODUCT_NEON, 14_000) };

    /** 罗斯128b：氖 1,600,000、氩 300,000、甲烷 80,000、一氧化二氮 20,000、一氧化碳 10,000（L/s）。 */
    private static final Product[] PE_PRODUCTS_ROSS128B = { new Product(PRODUCT_NEON, 1_600_000),
        new Product(PRODUCT_ARGON, 300_000), new Product(PRODUCT_METHANE, 80_000),
        new Product(PRODUCT_NITROUS_OXIDE, 20_000), new Product(PRODUCT_CARBON_MONOXIDE, 10_000) };

    /**
     * 罗斯128ba：熔融钾 20,000,000、熔融铁 16,000,000、熔融钙 3,000,000、熔融硅 1,000,000（L/s）。
     * 橙字提示同 {@code Me}。
     */
    private static final Product[] PE_PRODUCTS_ROSS128BA = { new Product(PRODUCT_MOLTEN_POTASSIUM, 20_000_000),
        new Product(PRODUCT_MOLTEN_IRON, 16_000_000), new Product(PRODUCT_MOLTEN_CALCIUM, 3_000_000),
        new Product(PRODUCT_MOLTEN_SILICON, 1_000_000) };

    /** 巴纳德C：异氙 120,000,000、熔融镁 16,000,000、熔融铁 4,000,000（L/s）；橙 + 蓝两条提示。 */
    private static final Product[] PE_PRODUCTS_BARNARD_C = { new Product(PRODUCT_XENOXENE, 120_000_000),
        new Product(PRODUCT_MOLTEN_MAGNESIUM, 16_000_000), new Product(PRODUCT_MOLTEN_IRON, 4_000_000) };

    /**
     * 鲸鱼座T星E：不明液体 24,000,000、碘 3,000,000（L/s）。
     *
     * <p>不明液体是 GT 的真流体（注册名 {@code unknowwater}，见 {@link #PRODUCT_UNKNOWN_LIQUID}）；碘的解析见
     * {@link #PRODUCT_IODINE}。两条都在 {@code DD} 里以同一个 token 复现。</p>
     */
    private static final Product[] PE_PRODUCTS_TAUCETI_E = { new Product(PRODUCT_UNKNOWN_LIQUID, 24_000_000),
        new Product(PRODUCT_IODINE, 3_000_000) };

    /**
     * 漆黑世界（Underdark）：28 条，各 71,428,571 L/s，合计 1,999,999,988 L/s（≈ 2e9）。
     *
     * <p><b>除不尽 20 是刻意的。</b>28 等分 2e9 得到的就是这个数，规格就是它；投递量取
     * {@link Product#perDelivery()}（= 每条的每秒数），所以一条都不截断。28 条里 26 条来自 GT 的
     * {@code Materials} / Bartworks 的 {@code Werkstoff} / GT++ 的 {@code GTPPFluids}，另两条是不明液体
     * （{@code unknowwater}）与碘（GT++ 材质，再退注册名）。</p>
     */
    private static final Product[] PE_PRODUCTS_UNDERDARK = { new Product(PRODUCT_HYDROGEN, 71_428_571),
        new Product(PRODUCT_OXYGEN, 71_428_571), new Product(PRODUCT_OZONE, 71_428_571),
        new Product(PRODUCT_HYDROGEN_PEROXIDE, 71_428_571), new Product(PRODUCT_NITROGEN, 71_428_571),
        new Product(PRODUCT_NITRIC_OXIDE, 71_428_571), new Product(PRODUCT_NITROUS_OXIDE, 71_428_571),
        new Product(PRODUCT_HELIUM, 71_428_571), new Product(PRODUCT_NEON, 71_428_571),
        new Product(PRODUCT_ARGON, 71_428_571), new Product(PRODUCT_KRYPTON, 71_428_571),
        new Product(PRODUCT_XENON, 71_428_571), new Product(PRODUCT_RADON, 71_428_571),
        new Product(PRODUCT_CARBON_MONOXIDE, 71_428_571), new Product(PRODUCT_CARBON_DIOXIDE, 71_428_571),
        new Product(PRODUCT_METHANE, 71_428_571), new Product(PRODUCT_ACETYLENE, 71_428_571),
        new Product(PRODUCT_ETHYLENE, 71_428_571), new Product(PRODUCT_ETHANE, 71_428_571),
        new Product(PRODUCT_FORMALDEHYDE, 71_428_571), new Product(PRODUCT_AMMONIA, 71_428_571),
        new Product(PRODUCT_HYDRIC_SULFIDE, 71_428_571), new Product(PRODUCT_SULFUR_DIOXIDE, 71_428_571),
        new Product(PRODUCT_HYDROCHLORIC_ACID, 71_428_571), new Product(PRODUCT_HYDROFLUORIC_ACID, 71_428_571),
        new Product(PRODUCT_IODINE, 71_428_571), new Product(PRODUCT_XENOXENE, 71_428_571),
        new Product(PRODUCT_UNKNOWN_LIQUID, 71_428_571) };

    /** 空输出的答案：{@code null} 与表外的键都答这个数组（<b>不要</b>返回 {@code null}，调用点会忘了判）。 */
    private static final Product[] PE_PRODUCTS_NONE = new Product[0];

    /**
     * 20 个有定义的维度键，顺序与 GTNEI 的 {@code DimNameDisplayed} 一致（进度序）：
     * {@code Ow Ne TF ED EA / Mo Ma Me Ve / As Rb Ra / Ha BC BE BF TE VB MB / DD}。
     *
     * <p>表外的键（例如 {@code De} 火卫二、{@code Pl} 冥王星）与空键都是<b>空输出</b>：宿主只给了这 20 个维度
     * 的产物表，其余维度没有可捕集的成分，页面印"无法捕集有效成分"。</p>
     */
    public static final String[] PE_RARE_DIMENSIONS = { DIM_OVERWORLD, DIM_NETHER, DIM_TWILIGHT, DIM_END,
        DIM_END_ASTEROID, DIM_MOON, DIM_MARS, DIM_MERCURY, DIM_VENUS, DIM_ASTEROIDS, DIM_ROSS128B, DIM_ROSS128BA,
        DIM_HAUMEA, DIM_BARNARD_C, DIM_BARNARD_E, DIM_BARNARD_F, DIM_TAUCETI_E, DIM_VEGA_B, DIM_MEHEN_BELT,
        DIM_UNDERDARK };

    /**
     * 空输出的七个维度键：末地小行星、小行星带、妊神星、巴纳德E、巴纳德F、织女B、迈罕带。
     *
     * <p>页面/面板对这几个维度印"无法捕集有效成分"；{@code BF} 与 {@code VB} 另外各多一行说明（"悖论" /
     * "离子化大气"），那两行在 {@link #pe$rareNotes} 里，<b>不是产物</b>。</p>
     */
    public static final String[] PE_RARE_EMPTY_DIMENSIONS = { DIM_END_ASTEROID, DIM_ASTEROIDS, DIM_HAUMEA,
        DIM_BARNARD_E, DIM_BARNARD_F, DIM_VEGA_B, DIM_MEHEN_BELT };

    /** 维度键 → 产物表；{@link #DIM_END} 也在表里，SNL 的回落只在 {@link #pe$rareProducts} 里分叉。 */
    private static final Map<String, Product[]> PE_RARE_TABLE = new HashMap<>();

    static {
        PE_RARE_TABLE.put(DIM_OVERWORLD, PE_PRODUCTS_OVERWORLD);
        PE_RARE_TABLE.put(DIM_NETHER, PE_PRODUCTS_NETHER);
        PE_RARE_TABLE.put(DIM_TWILIGHT, PE_PRODUCTS_TWILIGHT);
        PE_RARE_TABLE.put(DIM_END, PE_PRODUCTS_END);
        PE_RARE_TABLE.put(DIM_END_ASTEROID, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_MOON, PE_PRODUCTS_MOON);
        PE_RARE_TABLE.put(DIM_MARS, PE_PRODUCTS_MARS);
        PE_RARE_TABLE.put(DIM_MERCURY, PE_PRODUCTS_MERCURY);
        PE_RARE_TABLE.put(DIM_VENUS, PE_PRODUCTS_VENUS);
        PE_RARE_TABLE.put(DIM_ASTEROIDS, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_ROSS128B, PE_PRODUCTS_ROSS128B);
        PE_RARE_TABLE.put(DIM_ROSS128BA, PE_PRODUCTS_ROSS128BA);
        PE_RARE_TABLE.put(DIM_HAUMEA, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_BARNARD_C, PE_PRODUCTS_BARNARD_C);
        PE_RARE_TABLE.put(DIM_BARNARD_E, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_BARNARD_F, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_TAUCETI_E, PE_PRODUCTS_TAUCETI_E);
        PE_RARE_TABLE.put(DIM_VEGA_B, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_MEHEN_BELT, PE_PRODUCTS_NONE);
        PE_RARE_TABLE.put(DIM_UNDERDARK, PE_PRODUCTS_UNDERDARK);
    }

    // ---------------------------------------------------------------- 提示行（不是产物）

    /** 提示行 token：橙字"表面溅射现象明显"（{@code Me} / {@code Ra} / {@code BC}）。 */
    public static final String NOTE_SPUTTER = "sputter";
    /** 提示行 token：蓝字"检测到异常物质"（{@code BC}）。 */
    public static final String NOTE_ANOMALY = "anomaly";
    /** 提示行 token：{@code BF} 的说明"悖论"。 */
    public static final String NOTE_PARADOX = "paradox";
    /** 提示行 token：{@code VB} 的说明"离子化大气"。 */
    public static final String NOTE_IONIZED_ATMOSPHERE = "ionized_atmosphere";

    /** 提示行颜色：橙（现象）。页面/面板把它翻成自己的 {@code §6} 或 {@code 0xFFCC55}。 */
    public static final String NOTE_COLOR_ORANGE = "orange";
    /** 提示行颜色：蓝（异常）。 */
    public static final String NOTE_COLOR_BLUE = "blue";
    /** 提示行颜色：灰（纯说明）。 */
    public static final String NOTE_COLOR_DIM = "dim";

    /**
     * 一条提示行：{@link #token}（语言键后缀，<b>不是产物</b>）与 {@link #color}（{@code NOTE_COLOR_*} 之一）。
     *
     * <p><b>提示不影响产出。</b>它们只是页面/面板上多印的一行，不进表、不进 {@code pe$multiRareOutlet}；
     * 本类只回答"这个维度要印哪几行、各什么颜色"，具体文字在语言文件里（中英双份）。</p>
     */
    public static final class Note {

        /** 提示 token，取值是 {@code NOTE_*} 常量之一；语言键是 {@code pe.gt.hatch.gui.gas_chamber_note_<token>}。 */
        public final String token;
        /** 颜色 token，取值是 {@code NOTE_COLOR_*} 常量之一。 */
        public final String color;

        private Note(String aToken, String aColor) {
            this.token = aToken;
            this.color = aColor;
        }
    }

    /** 没有提示行的维度（也是表外键的答案）：共享空数组。 */
    private static final Note[] PE_NOTES_NONE = new Note[0];

    /** 表面溅射：{@code Me} / {@code Ra}。 */
    private static final Note[] PE_NOTES_SPUTTER = { new Note(NOTE_SPUTTER, NOTE_COLOR_ORANGE) };

    /** 表面溅射 + 异常物质：{@code BC}。 */
    private static final Note[] PE_NOTES_SPUTTER_ANOMALY = { new Note(NOTE_SPUTTER, NOTE_COLOR_ORANGE),
        new Note(NOTE_ANOMALY, NOTE_COLOR_BLUE) };

    /** 悖论：{@code BF}。 */
    private static final Note[] PE_NOTES_PARADOX = { new Note(NOTE_PARADOX, NOTE_COLOR_DIM) };

    /** 离子化大气：{@code VB}。 */
    private static final Note[] PE_NOTES_IONIZED = { new Note(NOTE_IONIZED_ATMOSPHERE, NOTE_COLOR_DIM) };

    /** 维度键 → 提示行；表里没有的维度（含 20 个键中不需要提示的那些）答 {@link #PE_NOTES_NONE}。 */
    private static final Map<String, Note[]> PE_RARE_NOTE_TABLE = new HashMap<>();

    static {
        PE_RARE_NOTE_TABLE.put(DIM_MERCURY, PE_NOTES_SPUTTER);
        PE_RARE_NOTE_TABLE.put(DIM_ROSS128BA, PE_NOTES_SPUTTER);
        PE_RARE_NOTE_TABLE.put(DIM_BARNARD_C, PE_NOTES_SPUTTER_ANOMALY);
        PE_RARE_NOTE_TABLE.put(DIM_BARNARD_F, PE_NOTES_PARADOX);
        PE_RARE_NOTE_TABLE.put(DIM_VEGA_B, PE_NOTES_IONIZED);
    }

    // ---------------------------------------------------------------- 纯函数

    /**
     * 标记优先、空槽退回方块所在维度，答案是一个<b>维度键</b>（{@code Ow}/{@code Ne}/{@code ED}/…）。
     *
     * <p>与 {@link #pe$kindFor} 的分工：那条回答"罐里进哪一族空气"（三族），这条回答"稀有档查哪一张产物表"
     * （20 个键）。标记非空就原样返回——<b>表外的键（例如 {@code De}）也原样返回</b>，由
     * {@link #pe$rareProducts} 答空输出；不在这里把它折叠成 {@code Ow}，否则"其它任何维度键 = 空输出"就不成立。</p>
     *
     * <p>空槽（{@code null}/空串）按方块所在维度：{@code -1} 下界、{@code 1} 末地、其余（含模组维度）主世界。
     * 与 {@link #pe$kindOfDimension} 同一套 id 判定，不另立一张表。</p>
     */
    public static String pe$dimensionKeyFor(String markerToken, int dimensionId) {
        if (markerToken != null && !markerToken.isEmpty()) return markerToken;
        if (dimensionId == DIMENSION_NETHER) return DIM_NETHER;
        if (dimensionId == DIMENSION_END) return DIM_END;
        return DIM_OVERWORLD;
    }

    /**
     * 这一维度键在稀有档下产出哪几条（{@code static final} 共享数组，<b>不要改它</b>）。
     *
     * <p><b>空键/表外的键答空数组</b>，不答 {@code null}：调用点（产出口、页面、面板）可以直接 {@code for} 它。
     * 20 个键里有 7 个本来就是空输出（{@link #PE_RARE_EMPTY_DIMENSIONS}），所以"空"是一条<b>正常</b>答案，
     * 页面据此印"无法捕集有效成分"。</p>
     *
     * <p><b>末地那一支要问 SNL 在不在，缺席时回落到主世界那一组。</b>末地稀有档的六条产物是"在末地空气之上再
     * 分出来的"，SNL 缺席时那套材质根本不在，所以整档退成 {@link #PE_PRODUCTS_OVERWORLD}（氦 / 氖 / 氩 / 氪 / 氙）
     * ——宿主口径：宁可给一组真能产出的稀有气，也不要合成一条凑数的气态空气（v5 已定，本切片保持）。主世界与
     * 下界不看 SNL：它们要的材质来自 GT5U 与 GT++，本工程是真依赖。</p>
     *
     * @param dimensionKey {@link #pe$dimensionKeyFor} 的答案，或 {@code PE_RARE_DIMENSIONS} 里的键
     * @param snlPresent   装了 ScienceNotLeisure 并且它的末地材质可用
     */
    public static Product[] pe$rareProducts(String dimensionKey, boolean snlPresent, boolean tstPresent) {
        if (dimensionKey == null || dimensionKey.isEmpty()) return PE_PRODUCTS_NONE;
        // 末地：六条产物建立在"末地空气"之上，SNL 缺席就退成主世界那一组。
        if (DIM_END.equals(dimensionKey)) return snlPresent ? PE_PRODUCTS_END : PE_PRODUCTS_OVERWORLD;
        // 暮色森林：液态魔力来自 TwistSpaceTechnology，缺席时退成纯主世界那一组（宿主口径 2026-11-11）。
        if (DIM_TWILIGHT.equals(dimensionKey)) return tstPresent ? PE_PRODUCTS_TWILIGHT : PE_PRODUCTS_OVERWORLD;
        final Product[] products = PE_RARE_TABLE.get(dimensionKey);
        return products == null ? PE_PRODUCTS_NONE : products;
    }

    /**
     * 只看维度键的旧入口：假定 SNL 与 TST 都在。**仅供测试与纯算术使用**，生产代码一律用三参数那个。
     */
    public static Product[] pe$rareProducts(String dimensionKey, boolean snlPresent) {
        return pe$rareProducts(dimensionKey, snlPresent, true);
    }

    /**
     * 这一维度要印的提示行（橙/蓝/灰），<b>与产物无关</b>；没有提示就是空数组。
     *
     * <p>提示只影响页面/面板的文字：{@code Me}/{@code Ra}/{@code BC} 的"表面溅射现象明显"、{@code BC} 的"检测到
     * 异常物质"、{@code BF} 的"悖论"、{@code VB} 的"离子化大气"。<b>它们不进 {@link #pe$rareProducts}，也不影响
     * 产出口</b>——产出仍然只有表里那几条。</p>
     */
    public static Note[] pe$rareNotes(String dimensionKey) {
        if (dimensionKey == null || dimensionKey.isEmpty()) return PE_NOTES_NONE;
        final Note[] notes = PE_RARE_NOTE_TABLE.get(dimensionKey);
        return notes == null ? PE_NOTES_NONE : notes;
    }

    /**
     * 这一维度键是不是"空输出"（表里一条产物都没有，含表外的键）。
     *
     * <p>页面据此在产物清单那一块印"无法捕集有效成分"；{@code BF}/{@code VB} 的说明行仍由
     * {@link #pe$rareNotes} 提供，两者互不替代。</p>
     */
    public static boolean pe$rareEmpty(String dimensionKey) {
        return pe$rareProducts(dimensionKey, true).length == 0;
    }

    /**
     * 这一档方块走不走多气直排：<b>只有泛银河</b>（{@link #BLOCK_PAN}）。
     *
     * <p>判据是方块 token（{@code MTEHatchProjectEBase#pe$loreBlock()} 的返回值），不是 {@code instanceof}：三档方块
     * 共用同一个端口类，档位在运行期才由方块那一侧回答，而 token 是同一个串（{@code pe.super_hatch.pan_galactic} 的
     * 末段）。暗/红两档因此逐字节保持旧行为：稀有档仍是单项稀有气进罐。</p>
     */
    public static boolean pe$multiRareSupported(String blockToken) {
        return BLOCK_PAN.equals(blockToken);
    }

    /**
     * "泛银河 + 稀有档"这一件事的<b>唯一判据</b>：三个调用点（端口的产气闸门、方块的产出口、页面的清单）都问它，
     * 免得"页面说有、端口说没有"。
     *
     * <p>与 {@link #pe$multiRareSupported} 分开的理由：页面在角色关着时也要能说清"这一档会产出什么"，而产出口必须先
     * 问角色开关；后者是方块的状态，不是纯算术（见 {@code MTEHatchProjectEBase#pe$airMultiRareActive()}）。</p>
     */
    public static boolean pe$multiRareTier(String blockToken, int mode) {
        return pe$multiRareSupported(blockToken) && pe$normalizeAirMode(mode) == PE_AIR_MODE_RARE;
    }
}
