package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.FluidState;
import gregtech.api.enums.GTValues;
import gregtech.api.fluid.GTFluidFactory;
import gregtech.api.recipe.RecipeMaps;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>暗流质与红流质：两个流体，一对一，唯一的产出路径是 GT 的流体提取机。</b>本类只做两件事 —— 注册这两个流体，再给它们各挂
 * 一条 {@code fluidExtractionRecipes} 配方。除此之外没有任何方块、桶、贴图、匠魂浇铸或熔炼。
 *
 * <p><b>注册名不能改。</b>{@code molten_dark_matter} / {@code molten_red_matter} 就是四处 mixin 按
 * {@link Fluid#getName()} 匹配的那两个字符串：{@code PeGtDieselEngineMixin}（柴油引擎）、
 * {@code PeGtMultiNqGeneratorMixin}（多 NQ 发电机）、{@code PeGtUniversalChemicalFuelEngineMixin}（通用化学燃料引擎）
 * 与 {@code PeGtFuelTooltipMixin}（tooltip）。名字一改，那套「暗流质 / 红流质作辅助燃料 ×ln(x) / ×∛(x)」的加成会静默
 * 退回 ×1 —— 不报错、不打日志，只是玩家发现加了燃料也没变化。{@code zh_CN.lang} 的 {@code pe.fuel.tooltip1} 已经
 * 向玩家写明这条加成，所以名字是契约的一部分。</p>
 *
 * <p><b>为什么走 GT 的 {@link GTFluidFactory} 而不是裸 {@code new Fluid(name)}。</b>一是图标：{@code withTextureName}
 * 直接指向 GT 自己那套动画流体贴图（暗用 {@code molten.darksteel}、红用 {@code molten.redstone}），因此<b>不需要新增任何
 * png</b>；一个裸 {@code Fluid} 的 still/flowing 图标是 null，GT 的储罐与 GUI 渲染会画不出来。二是本地化：
 * {@code GTFluid#addFluid} 会把 {@code getUnlocalizedName()}（= {@code "fluid." + 注册名}，见 Forge
 * {@code Fluid.getUnlocalizedName()}）连同 {@code localizedName} 塞进 {@code GTLanguageManager} 作为服务端兜底
 * —— 客户端仍然以 {@code assets/projecte/lang/*.lang} 里的 {@code fluid.molten_*} 为准，因为
 * {@code GTLanguageManager.getTranslation} 先问 {@code StatCollector.canTranslate}，问不到才用自己那张表。</p>
 *
 * <p><b>不注册方块，也不注册桶。</b>这两种流体只经过 GT 的管道与储罐，玩家没有「舀一桶」的操作需求；而要出方块就得有
 * still/flowing 两张贴图加 blockstate，正是上一版整套被撤掉的那批资源
 * （{@code docs/task-gt-matter-materials-and-tools.md} §5.2）。同理，这里<b>不许</b>再出现
 * {@code Smeltery.addMelting} 或浇铸/熔炼配方：匠魂侧在本包里只负责材料与部件（{@code TConstructInit.java:23-25}），
 * 物质的产出只有 GT 压模机与本类这两条。</p>
 *
 * <p><b>用量与速度都抄 GT 自己的数。</b>1 个物质 → {@value #PE_LITRES} L，是 GT「1 锭 = 144 L」的惯例；时长
 * {@value #PE_DURATION} tick；{@code EU/t} 照 {@code GTRecipeRegistrator.registerReverseFluidSmelting} 的公式
 * {@code max(8, √(2 × 温度))} 由流体的熔融温度算出来（见 {@link #pe$eut}），所以玩家看到的数字和 GT 原生熔融金属是同一种
 * 口径，不会突然多出一个手写常数。EMC 不在这里写：{@code GTMapper} 会拿 {@code fluidExtractionRecipes} 反推出流体的
 * EMC（{@code GTMapper.java:159}）。</p>
 *
 * <p><b>降级：注册名已被别人占用就复用，解析不出来就只跳过那一条。</b>{@code FluidRegistry.registerFluid} 返回
 * {@code false} 时 GT 会改取注册表里已有的那个流体（{@code GTFluid#addFluid}），本类照常给它挂配方 —— 那是「整合包里
 * 已经有同名的暗流质」的情形，不是错误。任何一步抛异常都只吞掉那一步并留一行 WARN，别的步骤照跑。</p>
 */
public final class PeMatterFluids {

    /** 暗流质的注册名。四处 mixin 按这个名字匹配，见类注释。 */
    public static final String PE_DARK_MATTER = "molten_dark_matter";
    /** 红流质的注册名。 */
    public static final String PE_RED_MATTER = "molten_red_matter";

    /** 一个物质压出多少流体：GT 的 1 锭 = 144 L。 */
    private static final int PE_LITRES = 144;
    /** 一条配方的时长（tick）。 */
    private static final int PE_DURATION = 24;

    /**
     * 两个流体的熔融温度（K）。红物质按设定是极炽热的物质，{@code 1_000_000 K} 就是这么来的 —— 它不是一个凑出来的显示值，
     * 而是直接进 {@link #pe$eut} 的输入，所以它决定了红流质的提取功率（见下）。
     *
     * <p><b>它的两处实际后果。</b>一是发光：{@link FluidState#MOLTEN} 的发光等级在 3500 K 就封顶
     * （{@code GTFluid#configureFromStateTemperature}），暗物质的 3000 K 与红物质的 1M K 因此都亮到 15，视觉上没有更亮
     * 的余地。二是功率：{@link #pe$eut} 给出 √(2 × 1,000,000) ≈ 1414 EU/t，也就是<b>红流质的提取机配方落在 EV 档</b>
     * （暗物质是 √(2 × 3000) ≈ 77 EU/t，MV 档），红物质的提取机需要一个 EV 以上等级的能源仓才跑得起来。
     * GT 自己那条 15/16 安培钳制（{@code GTRecipeRegistrator} 里的 {@code VP}）在这个值上不生效：1414 &lt; 1920，
     * 所以不会有第二次下调。</p>
     *
     * <p>除功率与发光之外，温度在 GT 里没有被别处使用 —— 全库 {@code getTemperature()} 的调用点只有
     * {@code GTRecipeRegistrator.java:228} 这一处算式（以及 {@code GTFluid.java:106} 判"是否仍是默认 300 K"），所以
     * 1M K 不会触发任何高温特判、爆炸、相变或管道限制。</p>
     */
    private static final int PE_DARK_TEMPERATURE = 3000;
    private static final int PE_RED_TEMPERATURE = 1_000_000;

    /** 暗流质的图标来源：GT 自带的深色动画流体贴图，零新增资源。 */
    private static final String PE_DARK_TEXTURE = "molten.darksteel";
    /** 红流质的图标来源。 */
    private static final String PE_RED_TEXTURE = "molten.redstone";

    private PeMatterFluids() {}

    /**
     * 注册两个流体并为各自挂一条流体提取机配方。只在 GT 存在时调用（{@code Integration.init} 的 {@code gregtech} 分支），
     * 重复调用安全：第二次注册同一名字时 GT 会复用已有的流体。
     */
    public static void register() {
        final Fluid dark = pe$fluid(PE_DARK_MATTER, "Dark Flux", PE_DARK_TEMPERATURE, PE_DARK_TEXTURE);
        final Fluid red = pe$fluid(PE_RED_MATTER, "Red Flux", PE_RED_TEMPERATURE, PE_RED_TEXTURE);
        // 物质物品的 meta：0 = 暗物质、1 = 红物质（ObjHandler.matter，与 PeGtMaterials 的 ingotDarkMatter/ingotRedMatter 同序）。
        pe$extraction(dark, 0);
        pe$extraction(red, 1);
    }

    /**
     * 注册一个流体并返回它；失败时返回 {@code null} 让调用方跳过配方。{@code localizedName} 只是服务端兜底，客户端仍由
     * {@code fluid.<注册名>} 这条 lang 键决定显示名。
     */
    private static Fluid pe$fluid(String name, String localizedName, int temperature, String texture) {
        try {
            // buildAndRegister 在名字已被占用时不抛异常，而是把注册表里已有那个流体交回来（GTFluid#addFluid）。
            return GTFluidFactory.builder(name)
                .withLocalizedName(localizedName)
                .withStateAndTemperature(FluidState.MOLTEN, temperature)
                .withTextureName(texture)
                .buildAndRegister()
                .asFluid();
        } catch (Throwable t) {
            PELogger.logWarn("Could not register the fluid " + name + ": " + t);
            return null;
        }
    }

    /** 一条流体提取机配方：1 个物质 → {@value #PE_LITRES} L 流体。失败只丢这一条。 */
    private static void pe$extraction(Fluid fluid, int matterMeta) {
        if (fluid == null) return;
        try {
            GTValues.RA.stdBuilder()
                .itemInputs(new ItemStack(ObjHandler.matter, 1, matterMeta))
                .fluidOutputs(new FluidStack(fluid, PE_LITRES))
                .duration(PE_DURATION)
                .eut(pe$eut(fluid.getTemperature()))
                .addTo(RecipeMaps.fluidExtractionRecipes);
        } catch (Throwable t) {
            PELogger.logWarn("Could not add the fluid extraction recipe for " + fluid.getName() + ": " + t);
        }
    }

    /**
     * GT 自己算熔融提取功率的那条式子：{@code max(8, √(2 × 温度))}，见
     * {@code GTRecipeRegistrator.registerReverseFluidSmelting}。抄它的意义在于同一个温度在两个模组里给出同一个 EU/t，
     * 玩家不必区分「这个数是 GT 算的还是 ProjectE 编的」。
     */
    private static long pe$eut(int temperature) {
        return Math.max(8L, (long) Math.sqrt(2.0 * temperature));
    }
}
