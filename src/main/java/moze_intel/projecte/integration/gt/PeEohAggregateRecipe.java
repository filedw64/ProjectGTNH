package moze_intel.projecte.integration.gt;

import java.util.ArrayList;

import net.minecraft.item.ItemStack;

import gnu.trove.map.TMap;
import gnu.trove.map.hash.TCustomHashMap;
import gnu.trove.strategy.HashingStrategy;
import gtneioreplugin.plugin.block.BlockDimensionDisplay;
import tectech.recipe.EyeOfHarmonyRecipe;
import tectech.util.FluidStackLong;
import tectech.util.ItemStackLong;

/**
 * 鸿蒙之眼的「投影配方」：产物表不是从矿脉算出来的，而是把别的配方汇总出来的（暗物质 = 平均，红物质 = 总和）。
 *
 * <p><b>为什么是子类，而不是像 ScienceNotLeisure 那样用一个 accessor 改私有字段。</b>
 * {@code tectech.recipe.EyeOfHarmonyRecipe} 的构造器只有两条：喂矿脉材料（产物只能是粉末 + 石粉 +
 * 等离子体，{@code validDustGenerator} / {@code getStoneDustType}），或者喂 {@code NormalOreDimensionWrapper}。
 * 两者都表达不了 ProjectE 的物质。SNL 的做法是 new 一个空配方的壳，再用 {@code @Accessor + @Mutable} 逐个
 * 字段写回；那条路要求给 {@link EyeOfHarmonyRecipe} 加一层 {@code @Mutable} 访问器，而 SNL 已经在那同一个类上
 * 挂了自己的访问器，两套访问器写的是同一批 final 字段——谁先谁后、谁覆盖谁没有可验证的保证。这里改成子类覆写：
 * 父类的 final 字段留在原处（值无意义但没人读），机器与 NEI 只走 getter，而 getter 全是 public 非 final。</p>
 *
 * <p><b>父类构造器仍然必须跑一次，而且参数要选对版本。</b>它会被喂一个空材料表和一个
 * {@link BlockDimensionDisplay}，于是内部 {@code sumOfItems == 0}、产物表里只有一项 0 数量的石粉、概率表里
 * 有一项 {@code 0/0 → NaN → round → 0}。这些值一个都不会流出去：{@link #pe$items}、{@link #pe$fluids}、
 * {@link #pe$sumOfItems} 与两张数量表全部覆写。之所以不复用父类的表，是因为 NEI 的前端
 * （{@code EyeOfHarmonyFrontend.java:78/107/120/145}）拿的是 {@code mSpecialItems} 强转后的对象，读的正是
 * 这几个 getter——只有让它们自洽，NEI 上那几行数字才不会撒谎。</p>
 *
 * <p><b>为什么不写 {@code ArrayList<Pair<IOreMaterial, Long>>}。</b>那个泛型参数是 5.09.52 才改的类名
 * （5.09.51 是 {@code Pair<Materials, Long>}），而本工程编译钉的是 5.09.51.482、运行期整合包是 5.09.52.594。
 * 泛型在字节码里被擦成 {@code Ljava/util/ArrayList;}，两版构造器的描述符完全一致，所以直接传一个钻石
 * {@code new ArrayList<>()} 交给目标类型推断：编译期按 5.09.51 推断，运行期在 5.09.52 上也连得上。
 * 代价只有一个——不能显式引用那个泛型类型，本类也不需要引用它。</p>
 *
 * <p><b>流体末尾两项的位置是硬约束。</b>{@code MTEEyeOfHarmony#processRecipe}（{@code :1350-1354}）直接取
 * {@code outputFluids.get(size-1)} 当星物质、{@code get(size-2)} 当恒星等离子体，少于两项就是
 * {@code IndexOutOfBoundsException}；HUD 那两行（{@code :1639-1658}）也按这个位置读。汇总逻辑因此在
 * {@link PeEohMatterRecipes} 里把「星物质」与「特殊物质」固定摆到尾部。</p>
 *
 * <p><b>{@code stackSize} 与长整型。</b>{@link ItemStackLong} 把数量放在一个 {@code long} 字段里，内层
 * {@link ItemStack} 的 {@code stackSize} 保持 1（GT 自己也是这么造的），所以 NEI 不会把数量画成 64 的截断值，
 * 真实数量走 {@link #getItemStackToTrueStackSizeMap()} 的覆层；{@code processRecipe} 会就地乘
 * {@code yield × successfulParallelAmount}，因此两个 getter 每次都必须回新的拷贝。</p>
 */
public class PeEohAggregateRecipe extends EyeOfHarmonyRecipe {

    /**
     * 物品归并口径：物品实例 + 损伤值，不看 NBT。
     *
     * <p>与 GT 自己的 {@code EyeOfHarmonyRecipe#itemStackHashingStrategy} 同一个量级，只是把
     * {@code getUnlocalizedName()} 换成 {@code getItem()} 的身份比较——GT 那个口径会把两个不同物品但同名的
     * 情形并在一起，在"汇总 40 多张表"这个尺度上那是真的会串味。NBT 不参与：EOH 的产物全是矿辞粉尘。</p>
     */
    private static final HashingStrategy<ItemStack> PE$STACK_STRATEGY = new HashingStrategy<ItemStack>() {

        private static final long serialVersionUID = -4302193463197315521L;

        @Override
        public int computeHashCode(ItemStack stack) {
            return 31 * System.identityHashCode(stack.getItem()) + stack.getItemDamage();
        }

        @Override
        public boolean equals(ItemStack left, ItemStack right) {
            return left.getItem() == right.getItem() && left.getItemDamage() == right.getItemDamage();
        }
    };

    /** 这张配方认哪个标记（暗物质 / 红物质的物品 + 损伤值）。 */
    private final ItemStack pe$marker;
    private final ArrayList<ItemStackLong> pe$items;
    private final ArrayList<FluidStackLong> pe$fluids;
    private final long pe$sumOfItems;
    private final long pe$hydrogen;
    private final long pe$helium;
    private final long pe$seconds;
    private final long pe$rocketTier;
    private final double pe$chance;
    private final double pe$efficiency;
    private final long pe$euStart;
    private final long pe$euOutput;
    private final TMap<ItemStack, Double> pe$probability = new TCustomHashMap<>(PE$STACK_STRATEGY);
    private final TMap<ItemStack, Long> pe$trueSize = new TCustomHashMap<>(PE$STACK_STRATEGY);

    /**
     * @param marker     塞进控制器槽的那一枚标记（数量无关，只比物品与损伤值）
     * @param items      已经汇总好的产物，{@code stackSize} 是真实数量
     * @param fluids     已经汇总好的流体，<b>末尾两项按 GT 的约定</b>：倒数第二是星物质、最后是"特殊物质"
     * @param sumOfItems 全部物品数量的和（NEI 上那行「总计物品」）
     * @param fallback   父类构造器要的一个维度方块；只用于生成一个马上就被覆写的壳
     */
    public PeEohAggregateRecipe(ItemStack marker, ArrayList<ItemStackLong> items, ArrayList<FluidStackLong> fluids,
        long sumOfItems, long hydrogen, long helium, long seconds, long rocketTier, double chance, double efficiency,
        long euStart, long euOutput, BlockDimensionDisplay fallback) {
        // 父类构造器的产物与概率表全部作废（见类注释），这里只借它的字段宽度与下标语义。
        super(new ArrayList<>(), fallback, efficiency, hydrogen, helium, seconds, rocketTier, chance);
        this.pe$marker = marker;
        this.pe$items = items;
        this.pe$fluids = fluids;
        this.pe$sumOfItems = sumOfItems;
        this.pe$hydrogen = hydrogen;
        this.pe$helium = helium;
        this.pe$seconds = seconds;
        this.pe$rocketTier = rocketTier;
        this.pe$chance = chance;
        this.pe$efficiency = efficiency;
        this.pe$euStart = euStart;
        this.pe$euOutput = euOutput;
        pe$fillNeiMaps();
    }

    /**
     * 重建 NEI 那两张数量表：概率 = 该物品占全部物品的千分比，真实数量 = 长整型数量。
     *
     * <p>算式逐句照抄 {@code EyeOfHarmonyRecipe:138-144}（SNL 的工厂 {@code EyeOfHarmonyRecipeFactory:51-58}
     * 同样照抄），因为前端用 {@code getOrDefault(stack, -1.0)} 判"这个格子要不要画数"。</p>
     */
    private void pe$fillNeiMaps() {
        if (pe$sumOfItems <= 0) return;
        for (ItemStackLong entry : pe$items) {
            if (entry == null || entry.itemStack == null || entry.stackSize <= 0) continue;
            final double probability = Math.round(100_000 * (double) entry.stackSize / pe$sumOfItems) / 1000.0;
            pe$probability.put(entry.itemStack, probability);
            pe$trueSize.put(entry.itemStack, entry.stackSize);
        }
    }

    /** 这一叠是不是本配方的标记。 */
    public boolean pe$matches(ItemStack stack) {
        return stack != null && stack.getItem() == pe$marker.getItem()
            && stack.getItemDamage() == pe$marker.getItemDamage();
    }

    /** 本配方对应的标记（NEI 的输入格要它，数量会被置 0 显示）。 */
    public ItemStack pe$marker() {
        return pe$marker;
    }

    /**
     * 产物深拷贝。
     *
     * <p>{@link ItemStackLong} 的拷贝构造器只拷 {@code stackSize}、共享内层 {@link ItemStack}，而
     * {@code processRecipe} 只改 {@code stackSize}，所以共享内层物品是安全的；不拷贝这一层的话，每跑一次配方
     * 原始数量就会被 {@code yield × 并行} 再乘一次。</p>
     */
    @Override
    public ArrayList<ItemStackLong> getOutputItems() {
        final ArrayList<ItemStackLong> copy = new ArrayList<>(pe$items.size());
        for (ItemStackLong entry : pe$items) copy.add(new ItemStackLong(entry));
        return copy;
    }

    /** @see #getOutputItems() */
    @Override
    public ArrayList<FluidStackLong> getOutputFluids() {
        final ArrayList<FluidStackLong> copy = new ArrayList<>(pe$fluids.size());
        for (FluidStackLong entry : pe$fluids) copy.add(new FluidStackLong(entry));
        return copy;
    }

    @Override
    public TMap<ItemStack, Double> getItemStackToProbabilityMap() {
        return pe$probability;
    }

    @Override
    public TMap<ItemStack, Long> getItemStackToTrueStackSizeMap() {
        return pe$trueSize;
    }

    @Override
    public long getSumOfItems() {
        return pe$sumOfItems;
    }

    @Override
    public ItemStack getRecipeTriggerItem() {
        return pe$marker;
    }

    @Override
    public long getHydrogenRequirement() {
        return pe$hydrogen;
    }

    @Override
    public long getHeliumRequirement() {
        return pe$helium;
    }

    @Override
    public long getEUStartCost() {
        return pe$euStart;
    }

    @Override
    public long getEUOutput() {
        return pe$euOutput;
    }

    @Override
    public long getRecipeTimeInTicks() {
        return pe$seconds * 20L;
    }

    @Override
    public double getBaseRecipeSuccessChance() {
        return pe$chance;
    }

    @Override
    public long getSpacetimeCasingTierRequired() {
        return Math.min(8L, pe$rocketTier);
    }

    @Override
    public long getRocketTier() {
        return pe$rocketTier;
    }

    @Override
    public double getRecipeEnergyEfficiency() {
        return pe$efficiency;
    }
}
