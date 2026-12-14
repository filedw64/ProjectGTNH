package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gnu.trove.map.TMap;
import gnu.trove.map.hash.TCustomHashMap;
import gnu.trove.strategy.HashingStrategy;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.util.GTUtility;
import gtneioreplugin.plugin.block.BlockDimensionDisplay;
import gtneioreplugin.plugin.block.ModBlocks;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;
import tectech.recipe.EyeOfHarmonyRecipe;
import tectech.recipe.TecTechRecipeMaps;
import tectech.util.FluidStackLong;
import tectech.util.ItemStackLong;

/**
 * 暗物质 / 红物质两张鸿蒙之眼配方的汇总与查表。
 *
 * <p><b>为什么是"挂进去"而不是"注册"。</b>鸿蒙之眼根本不查 {@code RecipeMap}：{@code MTEEyeOfHarmony} 的
 * {@code checkProcessing_EM}（{@code :1180-1202}）只调 {@code EyeOfHarmonyRecipeStorage#recipeLookUp}，那张
 * {@code eyeOfHarmonyRecipes} 表只喂 NEI（{@code getRecipeMap()} 的注释就写着 "Only for visual"）。本类做三件事：
 * 在 GT 建完表之后汇总一次、给 {@code recipeLookUp} 一个 HEAD 拦截、把两张投影配方塞进 NEI 表。</p>
 *
 * <p><b>汇总源 = {@code recipeHashMap}，不是 {@code eyeOfHarmonyRecipes}。</b>前者是"这台机器真的会跑的那些
 * 配方"。第三方模组挂配方的位置也是它：ScienceNotLeisure 的
 * {@code MixinEyeOfHarmonyRecipeStorage:29-37} 用 {@code @Redirect} 截 {@code <init>} 里那次
 * {@code recipeHashMap.values()}，先把它的自定义配方 {@code putAll} 进同一张表，再让 GT 自己的循环把它们注册进
 * NEI 表。也就是说：<b>在 {@code <init>} 的 RETURN 时刻，{@code recipeHashMap} 已经是"全部已知配方"的超集</b>
 * （原版维度 + 任何用这个手法挂进来的模组），而且顺序是确定的——那个 {@code @Redirect} 位于循环之前，本类的
 * RETURN 注入必然在它之后执行，不受 mixin 应用顺序影响。所以"装了哪些模组"不需要探测，表里有多少就算多少。</p>
 *
 * <p><b>暗物质 = 逐项求和 ÷ 配方数，红物质 = 逐项求和。</b>分母是配方的条数（{@code sources.size()}），不产出
 * 某项的配方按 0 计入——所以暗物质恰好是红物质的 1/N。整数除法向下取整，这正是想要的："平均一颗行星"不该因为
 * 某一项在别的星球只出现一次就抬高。</p>
 *
 * <p><b>为什么不写死数值。</b>写死的代价不是"省事"，而是每次整合包换版本（5.09.51 → 5.09.52 就换过
 * {@code MaterialsUEVplus.RawStarMatter} → {@code Materials.RawStarMatter} 与
 * {@code Pair<Materials,Long>} → {@code Pair<IOreMaterial,Long>}）都要重新抄 71 项粉末和 12 项流体。实时汇总只在
 * 一个前提下失效：GT 把 {@code recipeHashMap} 挪到构造器体里、在循环之后才填——那样表是空的，本类会打一行
 * warning 然后什么都不注册（{@link #pe$buildUnchecked} 的第一道判断）。</p>
 *
 * <p><b>为什么把条目排序。</b>{@code TCustomHashMap} 的遍历顺序取决于流体/物品的身份哈希，每次启动都不同；
 * NEI 只画前 81 项（{@code EyeOfHarmonyFrontend.maxItemOutputs = 9 * 9}），顺序不稳定就意味着每次进游戏看到的
 * "前 81 项"都不一样。按数量降序（GT 自己也这么排）、同数量再按物品名，就稳定了。</p>
 */
public final class PeEohMatterRecipes {

    /** 暗物质：{@code Matter} 的 0 号损伤值。 */
    private static final int PE$DARK_META = 0;
    /** 红物质：{@code Matter} 的 1 号损伤值。 */
    private static final int PE$RED_META = 1;
    /** 期望的"9 级"火箭等级（DD / Gallifreyan）。取模板时用它打日志，不做强制。 */
    private static final long PE$EXPECTED_TIER = 9L;

    /** 流体归并口径：同一个 {@link Fluid} 实例即同一项。EOH 的流体产物都不带 NBT。 */
    private static final HashingStrategy<FluidStack> PE$FLUID_STRATEGY = new HashingStrategy<FluidStack>() {

        private static final long serialVersionUID = 5563781922670355311L;

        @Override
        public int computeHashCode(FluidStack stack) {
            return System.identityHashCode(stack.getFluid());
        }

        @Override
        public boolean equals(FluidStack left, FluidStack right) {
            return left.getFluid() == right.getFluid();
        }
    };

    /** 物品归并口径与 {@link PeEohAggregateRecipe} 的 NEI 表一致。 */
    private static final HashingStrategy<ItemStack> PE$STACK_STRATEGY = new HashingStrategy<ItemStack>() {

        private static final long serialVersionUID = 8110417266312399207L;

        @Override
        public int computeHashCode(ItemStack stack) {
            return 31 * System.identityHashCode(stack.getItem()) + stack.getItemDamage();
        }

        @Override
        public boolean equals(ItemStack left, ItemStack right) {
            return left.getItem() == right.getItem() && left.getItemDamage() == right.getItemDamage();
        }
    };

    /** 建好的两张配方；{@link #pe$lookup} 只在这两张里挑。 */
    private static final List<PeEohAggregateRecipe> PE$RECIPES = new ArrayList<>(2);
    private static boolean pe$built;

    private PeEohMatterRecipes() {}

    /**
     * 这一叠是不是暗物质/红物质；不是（或还没建好）答 {@code null}。
     *
     * <p>挂载点是 {@code EyeOfHarmonyRecipeStorage#recipeLookUp} 的 HEAD：那段原逻辑是
     * {@code blocksMapInverted.get(Block.getBlockFromItem(stack.getItem()))}，对普通 {@link Item} 拿到的是
     * {@code Blocks.air}，倒排表里没有它，永远查不到——所以普通物品当标记必须在这里先答。反过来这也正是本项目能
     * 按损伤值分派的原因：原版那张表只认方块，元数据完全没有参与。</p>
     */
    public static EyeOfHarmonyRecipe pe$lookup(ItemStack stack) {
        if (stack == null || PE$RECIPES.isEmpty()) return null;
        for (PeEohAggregateRecipe recipe : PE$RECIPES) {
            if (recipe.pe$matches(stack)) return recipe;
        }
        return null;
    }

    /**
     * 汇总"已知所有配方"并建出两张投影配方，随后把它们注册进 NEI 表。
     *
     * <p>只在 {@code EyeOfHarmonyRecipeStorage} 的构造器 RETURN 处调用一次；{@link #pe$built} 是重入保护
     * （TecTech 只在 {@code FMLLoadCompleteEvent} 建一个实例，但真被建第二次时不该把 NEI 表塞两遍）。任何一步不
     * 成立都只记日志并放弃，绝不让异常冒进 GT 的构造器——那会在加载期把整个存档打死。</p>
     */
    public static void pe$build(Collection<EyeOfHarmonyRecipe> stock) {
        if (pe$built) return;
        pe$built = true;
        try {
            pe$buildUnchecked(stock);
        } catch (Throwable broken) {
            PELogger.logWarn("Could not build the Eye of Harmony matter recipes: " + broken);
        }
    }

    private static void pe$buildUnchecked(Collection<EyeOfHarmonyRecipe> stock) {
        if (stock == null || stock.isEmpty()) {
            // 这条就是"实时汇总失效"的唯一征兆：GT 把表挪到循环之后填了。届时改用写死数值即可。
            PELogger.logWarn("Eye of Harmony recipe table is empty; the dark/red matter recipes are not built");
            return;
        }
        // ProjectE 的 Matter 物品在 preInit 就注册完了，这里拿到 null 只可能是有人把注册挪走了。
        final Item matter = ObjHandler.matter;
        if (matter == null) {
            PELogger.logWarn("ProjectE matter item is not registered; the dark/red matter recipes are not built");
            return;
        }

        final List<EyeOfHarmonyRecipe> sources = new ArrayList<>(stock.size());
        EyeOfHarmonyRecipe template = null;
        for (EyeOfHarmonyRecipe candidate : stock) {
            if (candidate == null || candidate instanceof PeEohAggregateRecipe) continue;
            if (candidate.getOutputItems()
                .isEmpty()
                && candidate.getOutputFluids()
                    .isEmpty()) {
                continue;
            }
            sources.add(candidate);
            if (template == null || candidate.getRocketTier() > template.getRocketTier()) template = candidate;
        }
        if (sources.isEmpty() || template == null) {
            PELogger.logWarn("No usable Eye of Harmony recipe to aggregate; the dark/red matter recipes are not built");
            return;
        }
        if (template.getRocketTier() != PE$EXPECTED_TIER) {
            PELogger.logWarn(
                "The highest Eye of Harmony recipe tier is " + template.getRocketTier()
                    + ", not the expected "
                    + PE$EXPECTED_TIER
                    + "; the dark/red matter recipes copy that tier's cost");
        }

        final BlockDimensionDisplay fallback = pe$fallbackBlock(template);
        if (fallback == null) {
            PELogger.logWarn("No dimension display block available; the dark/red matter recipes are not built");
            return;
        }

        final int count = sources.size();
        final TMap<ItemStack, Long> itemTotals = new TCustomHashMap<>(PE$STACK_STRATEGY);
        final TMap<FluidStack, Long> fluidTotals = new TCustomHashMap<>(PE$FLUID_STRATEGY);
        long largestItem = 0L;
        long largestFluid = 0L;
        for (EyeOfHarmonyRecipe source : sources) {
            for (ItemStackLong entry : source.getOutputItems()) {
                if (entry == null || entry.itemStack == null || entry.stackSize <= 0) continue;
                // 归并键必须是数量 1 的拷贝：内层 ItemStack 的数量不一定是 1，而键只比物品与损伤值。
                final ItemStack key = GTUtility.copyAmount(1, entry.itemStack);
                final Long previous = itemTotals.get(key);
                final long merged = previous == null ? entry.stackSize : pe$add(previous, entry.stackSize);
                itemTotals.put(key, merged);
                largestItem = Math.max(largestItem, merged);
            }
            for (FluidStackLong entry : source.getOutputFluids()) {
                if (entry == null || entry.fluidStack == null || entry.amount <= 0) continue;
                final FluidStack key = new FluidStack(entry.fluidStack, 1);
                final Long previous = fluidTotals.get(key);
                final long merged = previous == null ? entry.amount : pe$add(previous, entry.amount);
                fluidTotals.put(key, merged);
                largestFluid = Math.max(largestFluid, merged);
            }
        }

        final PeEohAggregateRecipe dark = pe$create(
            new ItemStack(matter, 1, PE$DARK_META),
            itemTotals,
            fluidTotals,
            count,
            true,
            template,
            fallback);
        final PeEohAggregateRecipe red = pe$create(
            new ItemStack(matter, 1, PE$RED_META),
            itemTotals,
            fluidTotals,
            count,
            false,
            template,
            fallback);
        if (dark == null || red == null) {
            PELogger.logWarn("The Eye of Harmony matter recipes came out empty; they are not registered");
            return;
        }

        PE$RECIPES.add(dark);
        PE$RECIPES.add(red);
        pe$registerNei(dark);
        pe$registerNei(red);
        PELogger.logInfo(
            "Added the Eye of Harmony matter recipes: dark matter = average of " + count
                + " recipes ("
                + dark.getOutputItems()
                    .size()
                + " items, "
                + dark.getOutputFluids()
                    .size()
                + " fluids), red matter = their total ("
                + red.getSumOfItems()
                + " items); largest per-entry sums: "
                + largestItem
                + " items, "
                + largestFluid
                + " L (carried as long - GT splits a stack at "
                + Integer.MAX_VALUE
                + ", so nothing is truncated)");
    }

    /**
     * 按一份总量表造一张投影配方。
     *
     * @param divide   {@code true} 出平均（暗物质），{@code false} 出总和（红物质）
     * @param template 最高等级模板：起步 EU、产出 EU、时间、氢氦、成功率、效率全部照抄它
     */
    private static PeEohAggregateRecipe pe$create(ItemStack marker, TMap<ItemStack, Long> itemTotals,
        TMap<FluidStack, Long> fluidTotals, int count, boolean divide, EyeOfHarmonyRecipe template,
        BlockDimensionDisplay fallback) {

        final ArrayList<ItemStackLong> items = new ArrayList<>(itemTotals.size());
        long sumOfItems = 0;
        for (ItemStack key : itemTotals.keySet()) {
            final Long total = itemTotals.get(key);
            if (total == null) continue;
            final long amount = divide ? total / count : total;
            if (amount <= 0) continue;
            items.add(new ItemStackLong(GTUtility.copyAmount(1, key), amount));
            sumOfItems = pe$add(sumOfItems, amount);
        }
        if (items.isEmpty()) return null;
        // 数量降序、同数量按物品名，NEI 那 81 格才是稳定的（见类注释）。
        items.sort(
            Comparator.comparingLong(ItemStackLong::getStackSize)
                .reversed()
                .thenComparing(entry -> pe$nameOf(entry.itemStack)));

        final ArrayList<FluidStackLong> fluids = pe$fluids(fluidTotals, count, divide, template);
        if (fluids.size() < 2) return null;

        return new PeEohAggregateRecipe(
            marker,
            items,
            fluids,
            sumOfItems,
            template.getHydrogenRequirement(),
            template.getHeliumRequirement(),
            Math.max(template.getRecipeTimeInTicks() / 20L, 1L),
            template.getRocketTier(),
            template.getBaseRecipeSuccessChance(),
            template.getRecipeEnergyEfficiency(),
            template.getEUStartCost(),
            template.getEUOutput(),
            fallback);
    }

    /**
     * 汇总流体，并把尾部两项摆成 GT 约定的位置。
     *
     * <p>{@code processRecipe:1350-1354} 直接取 {@code get(size-1)} 当星物质、{@code get(size-2)} 当恒星等离子体；
     * HUD（{@code :1639-1658}）也按这个位置读。所以这里把"星物质"与"特殊物质"单独拎出来固定在末尾。</p>
     *
     * <p><b>这两项按位置取，不按名字取。</b>5.09.51 是 {@code MaterialsUEVplus.RawStarMatter/Universium}，
     * 5.09.52 是 {@code Materials.*}；写名字就得跟着版本改。模板配方自己的产物表末两项本来就是 GT 认定的那一对
     * （{@code EyeOfHarmonyRecipe:175-196} 依次追加星物质与 {@code SPECIAL_FLUIDS[tier+1]}），照抄位置即可。</p>
     */
    private static ArrayList<FluidStackLong> pe$fluids(TMap<FluidStack, Long> fluidTotals, int count, boolean divide,
        EyeOfHarmonyRecipe template) {

        final ArrayList<FluidStackLong> templateTail = template.getOutputFluids();
        if (templateTail.size() < 2) return new ArrayList<>();
        final FluidStackLong templateStar = templateTail.get(templateTail.size() - 2);
        final FluidStackLong templateSpecial = templateTail.get(templateTail.size() - 1);
        if (templateStar == null || templateStar.fluidStack == null
            || templateSpecial == null
            || templateSpecial.fluidStack == null) {
            return new ArrayList<>();
        }
        final Fluid starFluid = templateStar.fluidStack.getFluid();
        final Fluid specialFluid = templateSpecial.fluidStack.getFluid();
        if (starFluid == null || specialFluid == null) return new ArrayList<>();

        long starMatter = 0L;
        long special = 0L;
        final ArrayList<FluidStackLong> middle = new ArrayList<>(fluidTotals.size());
        for (FluidStack key : fluidTotals.keySet()) {
            final Long total = fluidTotals.get(key);
            if (total == null) continue;
            final long amount = divide ? total / count : total;
            if (amount <= 0) continue;
            final Fluid fluid = key.getFluid();
            if (fluid == starFluid) {
                starMatter = amount;
            } else if (fluid == specialFluid) {
                special = amount;
            } else {
                middle.add(new FluidStackLong(new FluidStack(fluid, 1), amount));
            }
        }
        // 中间那些也排序：理由同物品（Trove 的遍历顺序跟身份哈希走）。
        middle.sort(
            Comparator.comparingLong((FluidStackLong entry) -> entry.amount)
                .reversed()
                .thenComparing((FluidStackLong entry) -> pe$nameOf(entry.fluidStack)));

        final ArrayList<FluidStackLong> fluids = new ArrayList<>(middle.size() + 2);
        fluids.addAll(middle);
        // 汇总表里没有这两项（例如有人把 DD 那张总表挪走）时，用模板自己的数量兜底，
        // 免得 HUD 那两行读到 0 或越界；数量按"平均/总和"同口径缩放。
        if (starMatter <= 0L) starMatter = pe$scaled(templateStar.amount, divide, count);
        if (special <= 0L) special = pe$scaled(templateSpecial.amount, divide, count);
        fluids.add(new FluidStackLong(new FluidStack(starFluid, 1), starMatter));
        fluids.add(new FluidStackLong(new FluidStack(specialFluid, 1), special));
        return fluids;
    }

    /** 模板数量按"平均/总和"同口径缩放，至少留 1，免得 HUD 那一行是 0。 */
    private static long pe$scaled(long amount, boolean divide, int count) {
        return Math.max(divide ? amount / count : amount, 1L);
    }

    /**
     * 长整型饱和加法。
     *
     * <p>真实数据到不了 {@code 9.2e18}（单个配方的单项产出是 1e9 量级，四十多张表相加是 1e10 量级），但"汇总"是
     * 本模组唯一一处会把外部数据反复相加的地方，溢出一次的结果是<em>负数</em>，而下游每个 {@code amount <= 0}
     * 判断都会把它当成"没有这项产出"——静默丢东西比崩更糟。两个正数相加出负数只有溢出一种可能，饱和到
     * {@code Long.MAX_VALUE} 保住了"只许多、不许少"这条底线。</p>
     *
     * <p>顺带说明为什么 <b>{@code int} 不需要处理</b>：数量从 {@code ItemStackLong.stackSize} /
     * {@code FluidStackLong.amount} 到 {@code sumOfItems} 全是 {@code long}，GT 的输出口
     * （{@code MTEEyeOfHarmony:1547-1575}，5.09.51 与 5.09.52 都是这样）按
     * {@code while (amount >= Integer.MAX_VALUE)} 把一份长数量切成多叠
     * {@code Integer.MAX_VALUE} 再逐叠入库，所以单个 {@code ItemStack.stackSize} 装不下 2^31 这件事不会丢输出——
     * 它只是"一叠最多 2^31-1 个"。</p>
     */
    private static long pe$add(long left, long right) {
        final long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    /**
     * 父类构造器要一个 {@link BlockDimensionDisplay}（它只用来造一个立刻被覆写的壳）。
     *
     * <p>优先用模板配方自己的触发方块（DD 的维度方块，{@code gtneioreplugin} 注册的
     * {@code blockDimensionDisplay_DD}）；万一模板的触发物不是维度方块（第三方配方的标记通常是任意物品——
     * SNL 那张就是 {@code combined_singularity}），就退回 {@code DD} 那一枚。两者都拿不到才答 {@code null}。</p>
     */
    private static BlockDimensionDisplay pe$fallbackBlock(EyeOfHarmonyRecipe template) {
        try {
            final ItemStack trigger = template.getRecipeTriggerItem();
            if (trigger != null && trigger.getItem() != null) {
                final Block block = Block.getBlockFromItem(trigger.getItem());
                if (block instanceof BlockDimensionDisplay display) return display;
            }
        } catch (Throwable ignored) {
            // 第三方配方的触发物可以是任何东西，取方块这一步失败不是错误。
        }
        final Object deepDark = ModBlocks.blocks.get("DD");
        return deepDark instanceof BlockDimensionDisplay display ? display : null;
    }

    /**
     * 把配方注册进 NEI 表，字段组合逐项对齐 GT 自己那段 {@code stdBuilder}
     * （{@code EyeOfHarmonyRecipeStorage:128-139}）：输入是数量 0 的标记（前端靠
     * {@code FixedPositionedStack#setMaxSize(0)} 画成"不消耗"）、{@code eut(0)}、时长取配方时长、
     * {@code special(recipe)} 让前端能把 {@code mSpecialItems} 强转回配方对象。
     *
     * <p>只影响 NEI：{@code MTEEyeOfHarmony} 的执行完全不读这张表，所以这里失败最多是 NEI 上少一页，
     * 机器照样能跑。</p>
     */
    private static void pe$registerNei(PeEohAggregateRecipe recipe) {
        try {
            final ItemStack input = recipe.pe$marker()
                .copy();
            input.stackSize = 0;

            final ArrayList<ItemStack> itemOutputs = new ArrayList<>();
            for (ItemStackLong entry : recipe.getOutputItems()) itemOutputs.add(entry.itemStack);

            final ArrayList<FluidStackLong> rawFluids = recipe.getOutputFluids();
            final ArrayList<FluidStack> fluidOutputs = new ArrayList<>();
            for (FluidStackLong entry : rawFluids) {
                // 内层 FluidStack 的 amount 是 int，这是 NEI 的格子容量，不是机器的输出量：机器读的是
                // FluidStackLong.amount（long），并经 MTEEyeOfHarmony 的分片逻辑逐 2^31-1 入库。超过 2^31 的流体在
                // NEI 上只能显示到 2^31-1（一个 FluidStack 装不下更多），但实际产出一点都不少。
                // 不做"拆成多格"处理：EyeOfHarmonyFrontend.maxFluidOutputs 只有 18 格，拆格会把别的产物挤出显示区。
                fluidOutputs.add(new FluidStack(entry.fluidStack, (int) Math.min(entry.amount, Integer.MAX_VALUE)));
            }

            // 第三个 0 数量输入照抄 GT 的"星物质"格，按位置从本配方自己的产物表里取，不写版本相关的类名。
            final FluidStack[] fluidInputs = rawFluids.size() >= 2
                ? new FluidStack[] { Materials.Hydrogen.getGas(0), Materials.Helium.getGas(0),
                    new FluidStack(rawFluids.get(rawFluids.size() - 2).fluidStack, 0) }
                : new FluidStack[] { Materials.Hydrogen.getGas(0), Materials.Helium.getGas(0) };

            GTValues.RA.stdBuilder()
                .itemInputs(input)
                .itemOutputs(itemOutputs.toArray(new ItemStack[0]))
                .fluidInputs(fluidInputs)
                .fluidOutputs(fluidOutputs.toArray(new FluidStack[0]))
                .duration(recipe.getRecipeTimeInTicks())
                .eut(0)
                .special(recipe)
                .addTo(TecTechRecipeMaps.eyeOfHarmonyRecipes);
        } catch (Throwable broken) {
            PELogger.logWarn("Could not register the Eye of Harmony NEI page of " + recipe.pe$marker() + ": " + broken);
        }
    }

    /** 排序用的显示名；取不到就答空串，绝不让排序抛异常。 */
    private static String pe$nameOf(ItemStack stack) {
        try {
            final String name = stack == null ? null : stack.getUnlocalizedName();
            return name == null ? "" : name + '@' + (stack == null ? 0 : stack.getItemDamage());
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** @see #pe$nameOf(ItemStack) */
    private static String pe$nameOf(FluidStack stack) {
        try {
            final Fluid fluid = stack == null ? null : stack.getFluid();
            final String name = fluid == null ? null : fluid.getUnlocalizedName();
            return name == null ? "" : name;
        } catch (Throwable ignored) {
            return "";
        }
    }
}
