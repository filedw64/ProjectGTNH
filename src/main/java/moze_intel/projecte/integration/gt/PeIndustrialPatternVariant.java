package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>广播给 AE2 的样板外壳：只改三个答案，其余一律转给真正的样板。</b>两件事在这里落地——
 *
 * <ul>
 * <li><b>矿典输入</b>：{@link #canSubstitute()} 答端口的那个开关。AE2 rv3（GTNH 分支）的合成计算把这个答案翻成
 * 「这条样板的输入请求可以用矿典等价物满足」：{@code CraftableItemResolver$CraftFromPatternTask#calculateOneStep}
 * 的字节码 {@code 34: invokeinterface ICraftingPatternDetails.canSubstitute:()Z} 直接决定子请求是
 * {@code ACCEPT_FUZZY} 还是 {@code PRECISE}，与样板是不是 crafting 无关（{@code isValidSubstitute} 对非 craftable
 * 的样板甚至直接返回 true）。所以这里不需要把输入展开成"每个矿典成员一张样板"——<b>展开才是错的</b>：它会把 AE2 的
 * 合成缓存按矿典成员数乘一遍。</li>
 * <li><b>多重输入</b>：{@code getInputs()}/{@code getCondensedInputs()} 改答"只有一个输入"，那一张是原样板的第
 * {@link #pe$source} 个输入，产物照旧。于是 AE2 看到的是同一份产物的 N 条备选途径，任意一条的输入到货就能推。</li>
 * </ul>
 *
 * <p><b>顺序（两个开关都开时）：先多重输入展开（N 张），再对每一张套矿典开关</b>——见
 * {@link #pe$variants}。反过来做就得先展开矿典再展开输入，组合数是乘积而不是和。</p>
 *
 * <p><b>两个名字很像的方法，问的是两件不同的事（每一个都由 javap 钉在字节码上）。</b></p>
 *
 * <ul>
 * <li>{@code canSubstitute()}——<b>输入侧</b>。唯一读它的是
 * {@code CraftableItemResolver$CraftFromPatternTask#calculateOneStep}（字节码 {@code 34: invokeinterface
 * ICraftingPatternDetails.canSubstitute:()Z}），它把这条样板的每个子请求标成 {@code ACCEPT_FUZZY}；随后
 * {@code ExtractItemResolver$ExtractItemTask#calculateOneStep}（{@code 80-131}）对这些子请求走 {@code extractFuzzy}，
 * 而 {@code ItemList#findFuzzy} 在请求栈属于矿典组时会遍历整组 {@code OreReference.getAEEquivalents()}——这就是
 * "网络里另一把铜锭能顶替这一把"的那条路。</li>
 * <li>{@code canBeSubstitute()}——<b>产物侧</b>。读它的是 {@code CraftingContext#getFuzzyPatternsFor}（字节码
 * {@code 70: invokeinterface ...canBeSubstitute:()Z}，填 {@code fuzzyPatternCache}）与
 * {@code CraftingGridCache#setPatternsFromCraftingMethods}（字节码 {@code 99}，填 {@code craftableItemSubstitutes}），
 * 两张表问的都是"<b>这张样板产出的东西</b>能不能顶替别人的请求"，与它自己的输入无关。</li>
 * </ul>
 *
 * <p><b>两个都跟同一个开关走，谁也不转发被包住那张样板。</b>理由：这张外壳是<b>我们在广播期造出来的视图</b>，它进不进那
 * 两张模糊合成表该由玩家在工业桌窗口里按的那个开关决定，而不是由他当初编码样板时有没有勾 AE2 的那个 substitute 勾选框
 * 决定。那个勾选框落成样板 NBT 的两个布尔值，{@code PatternHelper} 在构造器里把它们读进字段
 * （{@code 122: ldc "substitute"} → {@code canSubstitute}，{@code 132: ldc "beSubstitute"} → {@code canBeSubstitute}），
 * 而 {@code canBeSubstitute()} 只是把后一个字段返回（{@code 0-4: getfield canBeSubstitute}）。转发它会有两个说不通的
 * 状态：<b>开关开着而编码时没勾</b>——按产物找替代的那条路径里查不到我们（{@code getFuzzyPatternsFor} 直接跳过）；
 * <b>开关关着而编码时勾了</b>——我们的产物继续留在模糊合成表里，替别人顶替矿典等价物。所以：开 → 两个都 {@code true}；
 * 关 → 两个都 {@code false}（{@code false} 是唯一让两条路径都干净的取值）。</p>
 *
 * <p><b>注意接口里那两个 default。</b>{@code canBeSubstitute()} 在 {@code ICraftingPatternDetails} 里是 default 方法，
 * 缺省体是 {@code iconst_1 / ireturn}（恒 {@code true}）——所以<b>不覆写它就会无条件进模糊合成表</b>；本类必须显式覆写，
 * 否则"开关关"这一侧永远不成立。</p>
 *
 * <p><b>{@code isValidItemForSlot} 跟着输入走。</b>变体只声明一个输入，所以只有 0 号格存在；它对应原样板
 * {@code getCondensedInputs()} 里的 {@link #pe$source} 号——AE2 用这个下标问"这一格收不收这个物品"
 * （{@code CraftFromPatternTask#isValidSubstitute}），答错就会出现"接受了这个变体、倒进缓冲区时却填不进去"。
 * 不展开的那一层（{@code pe$inputs == null}）整段转发。</p>
 *
 * <p><b>这张外壳不持有状态、不被缓存。</b>每次 {@code provideCrafting} 现造一批，AE2 的网格缓存重建后旧的一批
 * 自然被丢掉；所以这里没有 {@code equals}/{@code hashCode}，也不需要清理。</p>
 */
public final class PeIndustrialPatternVariant implements ICraftingPatternDetails {

    /** 被包住的那张样板：所有没被改写的答案都问它。 */
    private final ICraftingPatternDetails pe$wrapped;
    /**
     * 这个变体声明的输入；{@code null} 表示"输入照原样板"（只翻矿典开关，或本来就没有可展开的输入）。
     */
    private final IAEItemStack[] pe$inputs;
    /** 那一个输入在原样板 {@code getCondensedInputs()} 里的下标；{@link #pe$inputs} 为 {@code null} 时无意义。 */
    private final int pe$source;
    /**
     * 矿典输入开关在这一刻的值。<b>同时供给两个方法</b>（它们是两个问题，见类注释）：{@link #canSubstitute()} 管输入侧，
     * {@link #canBeSubstitute()} 管产物侧；开关关时两者都答 {@code false}，于是两条路径都不会冒出替代行为。
     */
    private final boolean pe$canSubstitute;

    private PeIndustrialPatternVariant(ICraftingPatternDetails wrapped, IAEItemStack[] inputs, int source,
        boolean canSubstitute) {
        this.pe$wrapped = wrapped;
        this.pe$inputs = inputs;
        this.pe$source = source;
        this.pe$canSubstitute = canSubstitute;
    }

    // 零输入样板 AE2 派发不了：CraftingCPUCluster#executeCrafting 的 found 在输入为空时恒 false → break，到不了 pushPattern。

    /**
     * <b>一张样板 → 这次广播要交给 AE2 的若干张。</b>
     *
     * <p>顺序固定：先按 {@code multiInput} 展开成"每个输入一张"，再给每一张套上 {@code oreDict}。{@code multiInput}
     * 关（或这张样板本来只有一个输入）时不展开，只套矿典开关。</p>
     *
     * @param details   原样板（由 {@code ICraftingPatternItem#getPatternForItem} 解出来）
     * @param oreDict   矿典输入开关
     * @param multiInput 多重输入开关
     * @param slotCap   单格变体上限；输入数超过它就不展开（返回 {@code null}）
     * @return 变体清单；<b>{@code null} 表示"这一格会超过上限"</b>，调用方据此播原样板并记一条诊断——上限是硬的，
     *         无界展开会把 AE2 的合成缓存按输入数乘一遍
     */
    public static List<ICraftingPatternDetails> pe$variants(ICraftingPatternDetails details, boolean oreDict,
        boolean multiInput, int slotCap) {
        final List<ICraftingPatternDetails> variants = new ArrayList<ICraftingPatternDetails>();
        if (details == null) return variants;
        final IAEItemStack[] condensed = details.getCondensedInputs();
        // 不展开的两种情形：开关没开，或者本来就没有第二个输入可拆。两者都只需要一张外壳。
        if (!multiInput || condensed == null || condensed.length <= 1) {
            variants.add(new PeIndustrialPatternVariant(details, null, 0, oreDict));
            return variants;
        }
        if (condensed.length > slotCap) return null;
        for (int i = 0; i < condensed.length; i++) {
            final IAEItemStack input = condensed[i];
            if (input == null) continue;
            variants.add(new PeIndustrialPatternVariant(details, new IAEItemStack[] { input.copy() }, i, oreDict));
        }
        // 全是 null 的样板（理论上不存在）：一张都不展开，交回原样板，免得这一格从网络上消失。
        if (variants.isEmpty()) variants.add(new PeIndustrialPatternVariant(details, null, 0, oreDict));
        return variants;
    }

    // ---------------------------------------------------------------- 被改写的三个答案

    /**
     * 矿典输入开关。{@code CraftFromPatternTask#calculateOneStep} 只读这一个答案就决定子请求是不是
     * {@code ACCEPT_FUZZY}（见类注释），所以这一行就是"矿典输入"的全部实现。
     */
    @Override
    public boolean canSubstitute() {
        return pe$canSubstitute;
    }

    /**
     * <b>产物侧</b>的模糊合成：这张样板会不会被放进 {@code fuzzyPatternCache}
     * （{@code CraftingContext#getFuzzyPatternsFor}，字节码 {@code 70}）与 {@code craftableItemSubstitutes}
     * （{@code CraftingGridCache#setPatternsFromCraftingMethods}，字节码 {@code 99}）——即"它产出的东西能不能顶替
     * 别人请求的矿典等价物"。与 {@link #canSubstitute()}（输入侧）<b>不是一件事</b>，见类注释。
     *
     * <p>跟矿典开关走：开 → {@code true}，关 → {@code false}。<b>不转发</b>被包住那张样板的 {@code beSubstitute}
     * （样板 NBT 里那个编码勾选框）：这张外壳是广播期造出来的视图，它该不该参与模糊合成由工业桌窗口里的开关说了算。
     * 转发会让"开关开、编码时没勾"的样板进不了缓存，"开关关、编码时勾了"的样板又留着。</p>
     */
    @Override
    public boolean canBeSubstitute() {
        return pe$canSubstitute;
    }

    /** 变体的输入：一张是 {@link #pe$source} 号原输入；没展开时整段转发。 */
    @Override
    public IAEItemStack[] getInputs() {
        return pe$inputs == null ? pe$wrapped.getInputs() : pe$copy(pe$inputs);
    }

    /** 同上，压缩形态。AE2 的合成计算读的是这一个（{@code CraftFromPatternTask} 的构造器）。 */
    @Override
    public IAEItemStack[] getCondensedInputs() {
        return pe$inputs == null ? pe$wrapped.getCondensedInputs() : pe$copy(pe$inputs);
    }

    /**
     * 这一格收不收这个物品。<b>必须与 {@link #getInputs()} 说同一件事</b>：变体只有一个输入，所以只有 0 号格存在，
     * 它落到原样板的 {@link #pe$source} 号输入上；其余一律 {@code false}（绝不能转发一个不存在的格号）。
     */
    @Override
    public boolean isValidItemForSlot(int slot, ItemStack stack, World world) {
        if (pe$inputs == null) return pe$wrapped.isValidItemForSlot(slot, stack, world);
        if (slot != 0) return false;
        return pe$wrapped.isValidItemForSlot(pe$source, stack, world);
    }

    // ---------------------------------------------------------------- 原样转发

    @Override
    public ItemStack getPattern() {
        return pe$wrapped.getPattern();
    }

    @Override
    public boolean isCraftable() {
        return pe$wrapped.isCraftable();
    }

    @Override
    public IAEItemStack[] getOutputs() {
        return pe$wrapped.getOutputs();
    }

    @Override
    public IAEItemStack[] getCondensedOutputs() {
        return pe$wrapped.getCondensedOutputs();
    }

    @Override
    public ItemStack getOutput(InventoryCrafting table, World world) {
        return pe$wrapped.getOutput(table, world);
    }

    @Override
    public int getPriority() {
        return pe$wrapped.getPriority();
    }

    @Override
    public void setPriority(int priority) {
        pe$wrapped.setPriority(priority);
    }

    /**
     * 输入数组的副本。<b>AE2 不会改这几个栈</b>（它在建子请求时先 {@code copy()}），但这次广播的这一批外壳会被
     * 下一次 {@code provideCrafting} 丢掉，而原样板的数组是共享的：交副本出去，外面谁改了都不会污染样板本身。
     */
    private static IAEItemStack[] pe$copy(IAEItemStack[] source) {
        final IAEItemStack[] copy = new IAEItemStack[source.length];
        for (int i = 0; i < source.length; i++) copy[i] = source[i] == null ? null : source[i].copy();
        return copy;
    }
}
