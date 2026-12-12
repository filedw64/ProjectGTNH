package moze_intel.projecte.integration.gt;

import java.util.HashSet;
import java.util.Set;

import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import bartworks.system.material.Werkstoff;
import bartworks.system.material.WerkstoffLoader;
import gregtech.api.enums.Materials;
import gregtech.api.enums.MaterialsKevlar;
import gtPlusPlus.core.fluids.GTPPFluids;
import gtPlusPlus.core.material.MaterialsElements;
import moze_intel.projecte.utils.PELogger;

/**
 * 运行期把 {@link PeAirIntakeRules.Kind} + 物态解析成 {@link Fluid}：GT 的四条材质在编译期就写死，
 * SNL 的末地空气走<b>反射</b>。
 *
 * <p><b>为什么 GT 的材质可以直接写、SNL 的不行。</b>GT5U 是本工程的真依赖（{@code dependencies.gradle} 的
 * dev 依赖），运行期也一定在；{@code sciencenotleisure} 是 {@code compileOnly files(...)} 的<b>软依赖</b>，
 * 玩家可以不装。软依赖的类一旦在字节码里出现字面引用，没装的那个整合包会在第一次执行到那一行时抛
 * {@code NoClassDefFoundError}——而这一行在 tick 里。所以本文件<b>不允许</b>出现任何
 * {@code com.science.gtnl.*} 的 import 或类型引用，只有 {@link #PE_SNL_MATERIALS} 这个类名字符串
 * （PLAN R5，同 {@code AEMixinPlugin.pe$classPresent} 的做法）。</p>
 *
 * <p><b>失败的答案是"普通空气"，不是 null、更不是异常。</b>素材表被整合包改写、SNL 装了但材质还没注册
 * （{@code WerkstoffLoader.fluids} 尚未 put，{@code Werkstoff.getFluidOrGas} 会 {@code Objects.requireNonNull}
 * 抛一个 NPE）、反射被安全阀拦住——任何一条都回落普通空气。父类的 {@code fill} 只认
 * {@code getFluidToGenerate()} 这一个答案（{@code MTEHatchFluidGenerator.java:155-160}），解析层交出 null
 * 等于让这一格永远不进料（PLAN R3 的同型坑）。</p>
 *
 * <p><b>本阶段（B）的边界。</b>方法签名、SNL 常量、GT 四条材质的映射与空兜底已经在这里；末地那一支的
 * {@link Class#forName} 反射与结果缓存留给 C（见 {@link #pe$snlFluid(boolean)} 的 TODO）。缓存不缓 null 这一点
 * 写在 {@link #pe$snlFluid(boolean)} 上：首次解析可能早于 SNL 的材质注册，把那次失败记成"永远没有"就是
 * 一个装不出末地空气的整合包。</p>
 */
public final class PeAirIntakeFluids {

    private PeAirIntakeFluids() {}

    /** SNL 的 mod id，与本工程 {@code Integration} 用的同一个（B 阶段只需要这一个字面量）。 */
    public static final String PE_SNL_MODID = "sciencenotleisure";
    /** TwistSpaceTechnology 的 mod id（与它自己 {@code mcmod.info} 里的 {@code modid} 一致）。 */
    public static final String PE_TST_MODID = "TwistSpaceTechnology";
    /**
     * SNL 的材质表类名。<b>只以字符串出现</b>：这是反射入口，写成 import 就是把软依赖变成硬依赖。
     */
    public static final String PE_SNL_MATERIALS = "com.science.gtnl.common.material.GTNLMaterials";
    /** SNL 末地空气的字段名（{@code GTNLMaterials.java:1551}）。 */
    public static final String PE_SNL_ENDER_AIR = "EnderAir";
    /** SNL 液态末地空气的字段名（{@code GTNLMaterials.java:1561}）。 */
    public static final String PE_SNL_LIQUID_ENDER_AIR = "LiquidEnderAir";

    /**
     * 解析成功的气态末地空气；{@code null} = 还没解析成功（不是"没有"）。<b>失败不写这里</b>，理由见
     * {@link #pe$snlFluid(boolean)}：首次解析可能早于 SNL 的材质注册。
     */
    private static Fluid pe$enderAir;
    /** 解析成功的液态末地空气，缓存规矩与 {@link #pe$enderAir} 相同。 */
    private static Fluid pe$liquidEnderAir;

    /**
     * SNL 在不在。{@code Loader.isModLoaded} 的答案取不到时<b>不当作"没装"</b>：FML 这一侧没就绪不等于 mod
     * 不在，返回 {@code true} 只是把判定交给解析本身（解析失败照样回落普通空气）。
     */
    public static boolean pe$snlPresent() {
        try {
            return cpw.mods.fml.common.Loader.isModLoaded(PE_SNL_MODID);
        } catch (Throwable loaderNotReady) {
            return true;
        }
    }

    /**
     * TwistSpaceTechnology 在不在。液态魔力是它注册的 Bartworks 材质（{@code bw.LiquidMana}），
     * <b>不是 GTNH 原生内容</b>；缺席时暮色森林的稀有档退成纯主世界那一组（见
     * {@link PeAirIntakeRules#pe$rareProducts(String, boolean, boolean)}）。
     *
     * <p>取不到 {@code Loader} 的答案时同样<b>不当作"没装"</b>：返回 {@code true}，把判定交给解析本身——
     * 解析不到液态魔力时那一条会被跳过，产物表不会因为一次过早的判定而永久降级。</p>
     */
    public static boolean pe$tstPresent() {
        try {
            return cpw.mods.fml.common.Loader.isModLoaded(PE_TST_MODID);
        } catch (Throwable loaderNotReady) {
            return true;
        }
    }

    /**
     * 一族 + 一个物态 → 一条流体；<b>永不返回 null</b>，解析失败回落普通空气（气态）。
     *
     * @param kind   产物族，{@code null} 按 {@link PeAirIntakeRules.Kind#AIR} 处理
     * @param liquid {@code true} 要液态那一半材质
     */
    public static Fluid pe$fluid(PeAirIntakeRules.Kind kind, boolean liquid) {
        final Fluid resolved = pe$vanillaFluid(kind, liquid);
        if (resolved != null) return resolved;
        // 兜底顺序：同物态的普通空气，再不行就气态普通空气。第二级只在整合包把 LiquidAir 也删掉时才走到。
        final Fluid samePhase = pe$vanillaFluid(PeAirIntakeRules.Kind.AIR, liquid);
        if (samePhase != null) return samePhase;
        return pe$vanillaFluid(PeAirIntakeRules.Kind.AIR, false);
    }

    /**
     * GT 侧的四条材质与末地那一支的分派。任何 {@code Throwable} 都变成 {@code null}，由
     * {@link #pe$fluid} 回落——{@code Materials.X} 为 null（被整合包删材质）时 {@code getFluid(1)} 就是 NPE。
     */
    private static Fluid pe$vanillaFluid(PeAirIntakeRules.Kind kind, boolean liquid) {
        final PeAirIntakeRules.Kind family = kind == null ? PeAirIntakeRules.Kind.AIR : kind;
        try {
            switch (family) {
                case NETHER_AIR:
                    // 同一表达式见 SNL 的配方池：NetherAir.getFluid(1) / NetherSemiFluid.getFluid(1)
                    // （GasCollectorRecipes.java:57、:67），只是物态不同。
                    return pe$of(liquid ? Materials.NetherSemiFluid.getFluid(1) : Materials.NetherAir.getFluid(1));
                case ENDER_AIR:
                    return pe$snlFluid(liquid);
                case AIR:
                default:
                    // 父类的原表达式（MTEHatchAirIntake.java:49-50）与 SNL 的液态写法（GasCollectorRecipes.java:33）。
                    return pe$of(liquid ? Materials.LiquidAir.getFluid(1) : Materials.Air.getGas(1));
            }
        } catch (Throwable brokenMaterial) {
            return null;
        }
    }

    /**
     * <b>整条解析链：族 + 三态模式 → 一条流体。</b>端口与面板都走这一个入口，所以"面板印的名字"与"端口灌进去的流体"
     * 永远是同一个函数的两份输出（PLAN §0.0 覆盖 2 的唯一实现点）。
     *
     * <p><b>稀有档在这里分叉。</b>{@link PeAirIntakeRules#pe$applyMode} 只回答"哪一族还成立"（下界那一族成立，其余回落
     * 气态），它不回答"稀有气体是哪一条材质"——那是本类的事：稀有档在下界是 {@code Materials.NefariousGas}，在其它维度
     * 回到该维度的<b>气态</b>产物（主世界普通空气、末地末地空气）。这也解释了为什么稀有档不能走
     * {@code pe$fluid(kind, liquid=false)}：那条路对下界给的是普通下界空气，不是稀有气。</p>
     *
     * <p>三段兜底，顺序固定：稀有气取不到 → 本族的气态材质；本族的气态材质也取不到 → {@link #pe$fluid} 自己的兜底
     * （同物态普通空气，再不行气态普通空气）。所以本方法<b>只在 GT 材质表被整个删掉时</b>才可能答 {@code null}。</p>
     */
    public static Fluid pe$fluidFor(PeAirIntakeRules.Kind kind, int mode) {
        final int normalized = PeAirIntakeRules.pe$normalizeAirMode(mode);
        if (normalized == PeAirIntakeRules.PE_AIR_MODE_RARE) {
            final Fluid rare = pe$rareFluid(kind);
            if (rare != null) return rare;
            // "其它维度回落 0"（PLAN §0.0 覆盖 2 的表）：稀有档在不支持的维度上就是气态那一档。
            return pe$fluid(PeAirIntakeRules.pe$applyMode(kind, PeAirIntakeRules.PE_AIR_MODE_GAS), false);
        }
        return pe$fluid(PeAirIntakeRules.pe$applyMode(kind, normalized), PeAirIntakeRules.pe$liquidMode(normalized));
    }

    /**
     * 稀有气：<b>只有下界那一族有</b>（{@code Materials.NefariousGas}，{@code MaterialsInit1.java:1031-1038}）。
     *
     * <p>取的是 {@code getFluid(1)} 而不是 {@code getGas(1)}：这条材质是用 {@code addFluid()} 注册的流体，没有
     * {@code setGas(true)}，所以 {@code mGas} 是 null 而 {@code mFluid} 不是——{@code getGas} 会答 null。这同时也是
     * SNL 配方池对 {@code NetherAir} 的写法（{@code GasCollectorRecipes.java:57}）。{@code getGas} 作为第二级兜底，
     * 是给"某个整合包把它改成真正的气体"留的面子。</p>
     */
    private static Fluid pe$rareFluid(PeAirIntakeRules.Kind kind) {
        if (kind != PeAirIntakeRules.Kind.NETHER_AIR) return null;
        try {
            final FluidStack direct = Materials.NefariousGas.getFluid(1);
            if (direct != null && direct.getFluid() != null) return direct.getFluid();
            return pe$of(Materials.NefariousGas.getGas(1));
        } catch (Throwable brokenMaterial) {
            // 材质被删：回到本族的气态产物（下界空气），不是让这一格永远不进料。
            return null;
        }
    }

    /** {@link FluidStack} → {@link Fluid}，空栈答 null（{@code FluidStack} 的构造器可能被整合包喂空材质）。 */
    private static Fluid pe$of(FluidStack stack) {
        return stack == null ? null : stack.getFluid();
    }

    /**
     * SNL 的末地空气：{@code GTNLMaterials.EnderAir / LiquidEnderAir} → {@code Werkstoff#getFluidOrGas(1)}
     * （{@code Werkstoff.java:582-584}）→ {@code FluidStack#getFluid}。
     *
     * <p><b>为什么这条只能反射。</b>{@code GTNLMaterials}（{@code GTNLMaterials.java:1551-1569}，两个字段都是
     * {@code Werkstoff}）属于 {@code compileOnly} 的 SNL：写成一个 import，没装 SNL 的整合包会在执行到这一行的第一
     * 次就抛 {@code NoClassDefFoundError}——而这一行在 tick 里。类是 {@link Class#forName} 找的，字段是
     * {@link Class#getField} 取的，值再用 GT5U 自己的 {@code bartworks.system.material.Werkstoff} 强转（那个类型
     * 一定在，因为 GT5U 是真依赖）。</p>
     *
     * <p><b>失败不缓存，成功才缓存。</b>首次解析可能早于 SNL 的材质注册：{@code WerkstoffLoader.fluids} 里还没有这两个
     * 键，{@code getFluidOrGas} 的 {@code Objects.requireNonNull} 会抛 NPE（{@code Werkstoff.java:583}）。把那次失败
     * 记成"永远没有"，装了 SNL 的整合包也会永远产不出末地空气（PLAN R5）。所以缓存只在解析成功时写；失败的那一次
     * 每次重问——20 tick 问一次的代价可以忽略，而它换的是"加载顺序不会把这一支永久关掉"。</p>
     *
     * <p>成功结果的缓存是<b>单槽</b>（气态一个、液态一个），因为 SNL 的材质表在运行期不会把同一个 {@code Werkstoff}
     * 换成另一条 {@code Fluid}；整合包即使换了，重进一次存档就重新解析。</p>
     */
    private static Fluid pe$snlFluid(boolean liquid) {
        final Fluid cached = liquid ? pe$liquidEnderAir : pe$enderAir;
        if (cached != null) return cached;
        // 没装 SNL 就不必走 Class.forName 抛一次异常：那是 tick 里的路径，异常只该留给"装了但还没注册好"。
        if (!pe$snlPresent()) return null;
        final Fluid resolved = pe$resolveSnlFluid(liquid);
        if (resolved == null) return null;
        if (liquid) pe$liquidEnderAir = resolved;
        else pe$enderAir = resolved;
        return resolved;
    }

    /**
     * {@link #pe$snlFluid(boolean)} 的一次反射尝试：任何 {@code Throwable}（类不在、字段改名、材质未注册、安全阀拦住）
     * 都答 {@code null}，由调用方决定要不要重问。
     */
    private static Fluid pe$resolveSnlFluid(boolean liquid) {
        try {
            final Class<?> materials = Class.forName(PE_SNL_MATERIALS);
            final Object value = materials.getField(liquid ? PE_SNL_LIQUID_ENDER_AIR : PE_SNL_ENDER_AIR)
                .get(null);
            if (!(value instanceof Werkstoff)) return null;
            // getFluidOrGas(1)：与 SNL 配方池同一个表达式（GasCollectorRecipes.java:40、:50），只是量取 1。
            final FluidStack stack = ((Werkstoff) value).getFluidOrGas(1);
            return stack == null ? null : stack.getFluid();
        } catch (Throwable absentOrUnregistered) {
            // 未装 SNL / 材质还没注册 / 整合包删了这两条材质：答案都是"没有"，由 pe$fluid 回落普通空气。
            return null;
        }
    }

    // ---------------------------------------------------------------- 多气直排：token → 流体（PLAN §0.4 v5）

    /*
     * 表在 {@link PeAirIntakeRules}（一个 Forge/GT 类型都不 import），翻译在这里：本类是唯一知道"氦是哪条材质"的地方。
     *
     * <p><b>为什么每条各自解析、失败各自跳过。</b>产物来自五个不同的注册表（GT 的 {@code Materials}、Bartworks 的
     * {@code WerkstoffLoader.fluids}、GT++ 的 {@code GTPPFluids} 与 {@code MaterialsElements}、Forge 的
     * {@code FluidRegistry}、SNL 的反射），任何一个整合包都可能删掉其中一条。一条解析不出来只该让那一条缺席，不该
     * 让其余二十几条一起停摆——所以 {@link #pe$stack} 逐条答 null，调用方跳过它。</p>
     *
     * <p><b>失败只记一次日志。</b>产出口每 20 tick 问一次、页面每帧问一次，同一句"这条材质没有"能把日志刷成一片；所以
     * 每个 token 只在<b>第一次</b>解析失败时记一行（{@link #PE_LOGGED_MISSING}），之后静默重试——不缓存失败的原因是
     * 加载顺序：材质注册可能晚于本类的第一次询问（{@link #pe$snlFluid} 上有同一条论证）。</p>
     *
     * <p><b>材质取法的出处。</b>调用形态照 GT 自己的抽气配方
     * {@code gtnhintergalactic/recipe/SpacePumpingRecipes.java}（{@code getGas} / {@code getFluid} /
     * {@code getMolten} / {@code Werkstoff#getFluidOrGas} / {@code FluidRegistry.getFluidStack("...")}），
     * <b>只沿用写法，速率一律用 {@link PeAirIntakeRules} 那张宿主表</b>——参照表里的数字比我们的小得多，
     * 照抄它就是改规格。</p>
     */

    /** 已经报过"这条产物解析不出来"的 token；只用于压日志，不参与任何判定。 */
    private static final Set<String> PE_LOGGED_MISSING = new HashSet<>();

    /** 不明液体的注册名。拼写不是笔误（{@code gregtech/api/enums/UndergroundFluidNames.java:33}）。 */
    private static final String PE_FLUID_UNKNOWN_WATER = "unknowwater";
    /** 液态魔力的第一候选注册名。它<b>不是 GTNH 原生</b>：来自 TwistSpaceTechnology 注册的 Bartworks 材质。 */
    private static final String PE_FLUID_LIQUID_MANA = "liquidmana";
    /** 液态魔力的第二候选注册名（同一个模组在不同版本的另一种拼写）。 */
    private static final String PE_FLUID_MANA = "fluidmana";
    /** 碘退到注册名那一级时用的名字（{@code RecipeLoaderChemicalSkips.java:439} 的写法）。 */
    private static final String PE_FLUID_IODINE = "iodine";

    /**
     * 一条产物 token → 一条 {@link FluidStack}（{@code amount} L）；<b>解析不出来答 {@code null}</b>，由调用方跳过这一条。
     *
     * <p><b>永不抛。</b>整合包删材质、Bartworks 的 {@code fluids} 表还没建好、GT++ 的静态字段还是 null、Forge 的流体
     * 注册表还没就绪——每一种都变成 {@code null} 加一行只记一次的 warn。产出口在 tick 里，异常会把整个方块打停，
     * 而"少产一条气"不该有那种后果。</p>
     *
     * <p>token 的取值面就是 {@link PeAirIntakeRules} 的 {@code PRODUCT_*} 常量；未知 token 同样答 {@code null}
     * 并记一行（那是本工程的 bug，不是整合包的问题，但同样不该炸 tick）。</p>
     */
    public static FluidStack pe$stack(String token, int amount) {
        if (token == null || token.isEmpty() || amount <= 0) return null;
        try {
            final Fluid fluid = pe$productFluid(token);
            if (fluid != null) return new FluidStack(fluid, amount);
        } catch (Throwable brokenMaterial) {
            // 落到下面的记日志；具体是哪一个 Throwable 不重要——对调用方来说"这条没有"就是全部信息。
        }
        pe$reportMissing(token);
        return null;
    }

    /**
     * token → {@link Fluid}。<b>每个 case 一行，取值面就是 {@link PeAirIntakeRules} 的 {@code PRODUCT_*} 常量</b>，
     * 所以"表里有、解析层没有"在编译期就能被 switch 的 {@code default} 与测试同时盯住。
     *
     * <p><b>取气用 {@code getGas}、取流体用 {@code getFluid}，另一级兜底。</b>GT 的气体材质填的是 {@code mGas}
     * （{@code Materials.java:3222-3224}；GT 自己的读法见 {@code SpacePumpingRecipes.java:40-70}），而邪恶气体、
     * 氟化氢、乙炔这几条是用 {@code addFluid()} / {@code MaterialBuilder} 注册的、只有 {@code mFluid}。两边各留一级
     * 反查：某个整合包把材质改成另一种物态时仍然出得来。熔融态一律 {@code getMolten(1)}（{@code Materials.java:3232}，
     * GT 的写法见 {@code SpacePumpingRecipes.java:30、:35}）。</p>
     *
     * <p><b>三条特殊退路。</b>碘走 GT++ 的 {@code MaterialsElements#IODINE}（{@code Material#getFluid}）再退
     * {@code FluidRegistry.getFluid("iodine")}；液态魔力<b>没有材质类</b>，只按注册名 {@code liquidmana} / {@code fluidmana}
     * 反射，取不到就跳过并只记一行 warn（<b>禁止硬依赖任何一个整合包外的类</b>）；不明液体是 GT 的真流体，注册名
     * {@code unknowwater}。</p>
     */
    private static Fluid pe$productFluid(String token) {
        switch (token) {
            // ---- 稀有气体（GT + Bartworks）
            case PeAirIntakeRules.PRODUCT_HELIUM:
                return pe$material(Materials.Helium, false);
            case PeAirIntakeRules.PRODUCT_NEON:
                return pe$werkstoff(WerkstoffLoader.Neon);
            case PeAirIntakeRules.PRODUCT_ARGON:
                return pe$material(Materials.Argon, false);
            case PeAirIntakeRules.PRODUCT_KRYPTON:
                return pe$werkstoff(WerkstoffLoader.Krypton);
            case PeAirIntakeRules.PRODUCT_XENON:
                return pe$werkstoff(WerkstoffLoader.Xenon);
            case PeAirIntakeRules.PRODUCT_RADON:
                return pe$material(Materials.Radon, false);
            case PeAirIntakeRules.PRODUCT_XENOXENE:
                return pe$material(Materials.Xenoxene, false);
            // ---- 下界那一族（邪恶气体 + 蒽）
            case PeAirIntakeRules.PRODUCT_NEFARIOUS_GAS:
                return pe$material(Materials.NefariousGas, true);
            case PeAirIntakeRules.PRODUCT_ANTHRACENE:
                return GTPPFluids.Anthracene;
            // ---- 末地那一族（SNL 在就给出末地空气，不在就回落普通空气）
            case PeAirIntakeRules.PRODUCT_DEUTERIUM:
                return pe$material(Materials.Deuterium, false);
            case PeAirIntakeRules.PRODUCT_TRITIUM:
                return pe$material(Materials.Tritium, false);
            case PeAirIntakeRules.PRODUCT_HELIUM_3:
                return pe$material(Materials.Helium_3, false);
            case PeAirIntakeRules.PRODUCT_ENDER_AIR:
                return pe$fluid(PeAirIntakeRules.Kind.ENDER_AIR, false);
            // ---- 空气成分（月球/火星/金星/罗斯128b/漆黑世界）
            case PeAirIntakeRules.PRODUCT_HYDROGEN:
                return pe$material(Materials.Hydrogen, false);
            case PeAirIntakeRules.PRODUCT_OXYGEN:
                return pe$material(Materials.Oxygen, false);
            case PeAirIntakeRules.PRODUCT_OZONE:
                return pe$material(Materials.Ozone, false);
            case PeAirIntakeRules.PRODUCT_HYDROGEN_PEROXIDE:
                return GTPPFluids.HydrogenPeroxide;
            case PeAirIntakeRules.PRODUCT_NITROGEN:
                return pe$material(Materials.Nitrogen, false);
            case PeAirIntakeRules.PRODUCT_NITRIC_OXIDE:
                return pe$material(Materials.NitricOxide, false);
            case PeAirIntakeRules.PRODUCT_NITROUS_OXIDE:
                return pe$material(Materials.NitrousOxide, false);
            case PeAirIntakeRules.PRODUCT_CARBON_MONOXIDE:
                return pe$material(Materials.CarbonMonoxide, false);
            case PeAirIntakeRules.PRODUCT_CARBON_DIOXIDE:
                return pe$material(Materials.CarbonDioxide, false);
            case PeAirIntakeRules.PRODUCT_METHANE:
                return pe$material(Materials.Methane, false);
            case PeAirIntakeRules.PRODUCT_ACETYLENE:
                // MaterialBuilder 建的真流体：先问 getFluid(1)，再拿 getGas(1) 兜底（与其它 GT 气体相反）。
                return pe$material(MaterialsKevlar.Acetylene, true);
            case PeAirIntakeRules.PRODUCT_ETHYLENE:
                return pe$material(Materials.Ethylene, false);
            case PeAirIntakeRules.PRODUCT_ETHANE:
                return pe$material(Materials.Ethane, false);
            case PeAirIntakeRules.PRODUCT_FORMALDEHYDE:
                return GTPPFluids.Formaldehyde;
            case PeAirIntakeRules.PRODUCT_AMMONIA:
                return pe$material(Materials.Ammonia, false);
            // 硫化氢的字段名是 HydricSulfide（不是 HydrogenSulfide），宿主已逐个核实。
            case PeAirIntakeRules.PRODUCT_HYDRIC_SULFIDE:
                return pe$material(Materials.HydricSulfide, false);
            case PeAirIntakeRules.PRODUCT_SULFUR_DIOXIDE:
                return pe$material(Materials.SulfurDioxide, false);
            case PeAirIntakeRules.PRODUCT_HYDROCHLORIC_ACID:
                return pe$material(Materials.HydrochloricAcid, false);
            case PeAirIntakeRules.PRODUCT_HYDROFLUORIC_ACID:
                // GT 的写法是 getFluid（SpacePumpingRecipes.java:72），不是 getGas。
                return pe$material(Materials.HydrofluoricAcid, true);
            case PeAirIntakeRules.PRODUCT_IODINE:
                return pe$iodine();
            // ---- 熔融态（水星/罗斯128ba/巴纳德C）
            case PeAirIntakeRules.PRODUCT_MOLTEN_POTASSIUM:
                return pe$molten(Materials.Potassium);
            case PeAirIntakeRules.PRODUCT_MOLTEN_IRON:
                return pe$molten(Materials.Iron);
            case PeAirIntakeRules.PRODUCT_MOLTEN_CALCIUM:
                return pe$molten(Materials.Calcium);
            case PeAirIntakeRules.PRODUCT_MOLTEN_SILICON:
                return pe$molten(Materials.Silicon);
            case PeAirIntakeRules.PRODUCT_MOLTEN_MAGNESIUM:
                return pe$molten(Materials.Magnesium);
            // ---- 没有材质类的两条：按注册名找
            case PeAirIntakeRules.PRODUCT_LIQUID_MANA:
                return pe$liquidMana();
            case PeAirIntakeRules.PRODUCT_UNKNOWN_LIQUID:
                return FluidRegistry.getFluid(PE_FLUID_UNKNOWN_WATER);
            default:
                return null;
        }
    }

    /**
     * GT 材质 → 流体；{@code fluidFirst} 决定先问 {@code getFluid(1)} 还是 {@code getGas(1)}，另一级是反查。
     *
     * <p>材质被整合包删掉时字段是 {@code null}（{@code getGas} 会 NPE），所以先判空再取。</p>
     */
    private static Fluid pe$material(Materials material, boolean fluidFirst) {
        if (material == null) return null;
        final FluidStack primary = fluidFirst ? material.getFluid(1) : material.getGas(1);
        if (primary != null && primary.getFluid() != null) return primary.getFluid();
        return pe$of(fluidFirst ? material.getGas(1) : material.getFluid(1));
    }

    /**
     * GT 材质 → 熔融态流体（{@code Materials#getMolten(1)}，{@code Materials.java:3232}）。
     *
     * <p>不写 {@code getFluid}：熔融金属在 GT 里是 {@code mFluid} 的另一个副本（"Molten X"），{@code getFluid(1)}
     * 给的是常温那一条，投进 ME 网络就成了另一种物质。</p>
     */
    private static Fluid pe$molten(Materials material) {
        if (material == null) return null;
        return pe$of(material.getMolten(1));
    }

    /** Bartworks {@code Werkstoff} → 流体；{@code getFluidOrGas} 在 {@code fluids} 表还没建好时抛 NPE（{@code Werkstoff.java:583}）。 */
    private static Fluid pe$werkstoff(Werkstoff werkstoff) {
        if (werkstoff == null) return null;
        return pe$of(werkstoff.getFluidOrGas(1));
    }

    /**
     * 碘：先 GT++ 的 {@code MaterialsElements#IODINE}（{@code Material#getFluid}），取不到再退
     * {@code FluidRegistry.getFluid("iodine")}。
     *
     * <p><b>GT 5.09 的 {@code Materials} 里没有 Iodine</b>（宿主核实），所以没有 {@code Materials.Iodine} 这一手；
     * GT++ 的材质在 {@code MaterialsElements} 的单例上（{@code MaterialsElements.java:185、:468-477}），
     * 而它的 {@code getFluid()} 可能因为加载顺序还是 null，于是第二级按注册名找——{@code gtPlusPlus} 自己的
     * 配方池也是这么找碘的（{@code RecipeLoaderChemicalSkips.java:439}）。两级都失败由 {@link #pe$stack} 记一行。</p>
     */
    /**
     * 碘：<b>先按注册名 {@code iodine}，再退 GT++ 的 {@code MaterialsElements#IODINE}</b>。
     *
     * <p>顺序是宿主实机核对后改的：NEI 里那张"碘"页（来源模组 Gregtech、UHV）对应的是
     * {@code fluid.iodine} 这条注册名（{@code GregTech_zh_CN.lang} 里 {@code S:fluid.iodine=碘}），
     * 而 GT++ 的 {@code MaterialsElements.IODINE} 有可能吐出熔融态而不是 NEI 展示的那一条。
     * 所以注册名优先，材质退第二级；两级都空就跳过该产物并只记一行 warn。</p>
     */
    private static Fluid pe$iodine() {
        final Fluid byName = FluidRegistry.getFluid(PE_FLUID_IODINE);
        if (byName != null) return byName;
        try {
            return MaterialsElements.getInstance().IODINE.getFluid();
        } catch (Throwable brokenMaterial) {
            // 材质表还没建好 / 整合包删了它：这一条跳过（调用方记一次 warn 并静默重试）。
            return null;
        }
    }

    /**
     * 液态魔力：<b>不是 GTNH 原生内容，来自 TwistSpaceTechnology（TST）</b>，以 Bartworks {@code Werkstoff}
     * 的形式注册（TST 自己的 {@code assets/gtnhcommunitymod/lang/zh_CN.lang} 里有
     * {@code bw.LiquidMana.notTrans=Liquid Mana}，机器页是"液态魔力仓"）。
     *
     * <p><b>为什么不能只用注册名。</b>Werkstoff 的流体名由 Bartworks 生成，TST 用的是哪一条拼写（{@code liquidmana}
     * 还是 {@code fluidmana}）随版本可能变；而 {@code WerkstoffLoader#getWerkstoff} 只反射 {@code WerkstoffLoader}
     * 自己的字段，<b>找不到别的 mod 注册的 werkstoff</b>。所以这里三级：
     * ① 两个注册名（便宜、最常见）；② 遍历 {@link Werkstoff#werkstoffHashMap}，按
     * {@code getDefaultName()} 归一化（小写、去空格与下划线）等于 {@code liquidmana} / {@code fluidmana} 的那一条，
     * 取 {@code getFluidOrGas(1)}；③ 都失败就答 {@code null}——那一条被跳过，调用方只记一行 warn。</p>
     *
     * <p><b>TST 缺席时</b>（宿主明确：该项非 GTNH 原生）这条路自然答 {@code null}，暮色森林的稀有气就成了空输出，
     * 页面按既有的"缺材质"行呈现。本类<b>不引入 TST 的任何 import</b>：Bartworks 在 GT5U 里是编译期可见的，
     * 而 TST 本身永远是运行期才会出现的软依赖。</p>
     */
    private static Fluid pe$liquidMana() {
        final Fluid direct = FluidRegistry.getFluid(PE_FLUID_LIQUID_MANA);
        if (direct != null) return direct;
        final Fluid byOtherName = FluidRegistry.getFluid(PE_FLUID_MANA);
        if (byOtherName != null) return byOtherName;
        try {
            for (Werkstoff werkstoff : Werkstoff.werkstoffHashMap.values()) {
                if (werkstoff == null) continue;
                final String normalized = pe$normalizeMaterialName(werkstoff.getDefaultName());
                if (!PE_FLUID_LIQUID_MANA.equals(normalized) && !PE_FLUID_MANA.equals(normalized)) continue;
                final FluidStack stack = werkstoff.getFluidOrGas(1);
                if (stack != null && stack.getFluid() != null) return stack.getFluid();
            }
        } catch (Throwable brokenRegistry) {
            // Bartworks 的表还没建好 / TST 不在：落到"这一条跳过"。
        }
        return null;
    }

    /** {@code "Liquid Mana"} / {@code "liquid_mana"} / {@code "LiquidMana"} 都归一成 {@code liquidmana}。 */
    private static String pe$normalizeMaterialName(String name) {
        if (name == null) return "";
        return name.replace(" ", "")
            .replace("_", "")
            .toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 一个 token 的第一条失败日志。{@code 每 token 一行}，之后静默——产出口与页面都会反复问同一个 token
     * （见本节的类注释）。日志里只印 token，不印异常：token 足够定位，而异常栈在每 20 tick 的路径上只会淹掉有用的行。
     */
    private static void pe$reportMissing(String token) {
        synchronized (PE_LOGGED_MISSING) {
            if (!PE_LOGGED_MISSING.add(token)) return;
        }
        PELogger.logWarn(
            "[PEGas] rare air product '" + token + "' could not be resolved to a fluid and is skipped; the other products of this dimension are unaffected");
    }
}
