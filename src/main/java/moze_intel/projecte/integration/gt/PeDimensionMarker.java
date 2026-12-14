package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

import gtneioreplugin.plugin.item.ItemDimensionDisplay;

/**
 * 维度标记的识别与取值：角色 15 的标记格只收 GT 的「维度显示方块」物品
 * （{@code gtneioreplugin.plugin.item.ItemDimensionDisplay}），槽里那一枚就是"我要哪一族空气"的答案。
 *
 * <p><b>为什么是方块自己持有的真物品，而不是 NBT 里记一个键。</b>PLAN §0.0 覆盖 1：标记是<b>真物品</b>，玩家在方块的
 * <b>集气仓页面</b>里直接放入/取出（{@code Constants.PEGT_GAS_CHAMBER_GUI} → {@link PEGTHatchGasChamberContainer}）。
 * §0.3 第 2 条修正了它<b>住哪儿</b>：不是 {@code mInventory} 的多出来那一格（GT 会把它算成多一份输出空间），而是方块
 * 自己持有的 1 格适配器 {@link PeDimensionMarkerSlot}，存档走 {@code MTEHatchProjectEBase#NBT_DIMENSION_MARKER}。本类
 * 仍然只做两件事：认物品、把物品翻译成维度键——<b>不持有状态、不写 NBT</b>。</p>
 *
 * <p><b>为什么识别与取值分成两步。</b>{@code ItemDimensionDisplay.getDimension(ItemStack)} 是<b>静态</b>方法，
 * 对 {@code null} 会 NPE（它直接 {@code stack.getItem()}），对"物品是 ItemDimensionDisplay 但方块不是
 * BlockDimensionDisplay"的手改 NBT 也会抛 {@code ClassCastException}。识别（{@link #pe$isMarker}）走的是
 * {@code instanceof}，不碰任何可能抛的调用，所以库存校验 {@code isItemValidForSlot} 用它是安全的；
 * 取值（{@link #pe$token}）才需要那一次静态调用，并且必须包 try/catch。</p>
 *
 * <p><b>标记住在哪（PLAN §0.3 第 2 条）。</b>不是 {@code mInventory} 的一格——GT 会把多出来的一格算成多一份输出
 * 空间——而是方块自己持有的 1 格适配器 {@link PeDimensionMarkerSlot}，存档键
 * {@code MTEHatchProjectEBase#NBT_DIMENSION_MARKER}。本类因此仍不持有状态、不写 NBT，只认物品、翻键。</p>
 */
public final class PeDimensionMarker {

    private PeDimensionMarker() {}

    /**
     * 这一叠是不是维度标记；{@code null}/空叠答 {@code false}。
     *
     * <p>只用 {@code instanceof}：{@code getItem()} 是一个字段读，不触发维度解析，所以这个方法可以在
     * {@code isItemValidForSlot} 里每帧被问而不担心异常。</p>
     */
    public static boolean pe$isMarker(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemDimensionDisplay;
    }

    /**
     * 这一叠的维度键（{@code Ow}/{@code Ne}/{@code ED}/…），不是标记或解析失败答 {@code null}。
     *
     * <p><b>为什么先判 {@code pe$isMarker} 再调静态方法。</b>{@code ItemDimensionDisplay.getDimension(ItemStack)}
     * （{@code ItemDimensionDisplay.java:38-43}）第一行就是 {@code stack.getItem()}——对 {@code null} 直接 NPE；它随后
     * 把物品强转成 {@code BlockDimensionDisplay} 再问 {@code getDimension()}，所以"物品是维度显示器、方块却不是"这种
     * 手改过的 NBT 会抛 {@code ClassCastException}。两条都只能靠"{@code instanceof} 先筛 + {@code Throwable} 兜底"挡住，
     * 而这一行在服务端 tick 里（每 20 tick 的 {@code addFluidToHatch} 要问一次产物），抛出去就是主机停机。</p>
     *
     * <p><b>只回原始键。</b>键到产物族的翻译是 {@link PeAirIntakeRules#pe$kindOfToken(String)} 的事；本方法连"空串"
     * 都归一成 {@code null}，因为 {@code pe$kindFor} 把两者读成同一件事（空槽 = 按所在维度），而面板要分"没有标记"
     * 与"标记没有键"时也只需要一个空答案。</p>
     */
    public static String pe$token(ItemStack stack) {
        if (!pe$isMarker(stack)) return null;
        try {
            final String token = ItemDimensionDisplay.getDimension(stack);
            return token == null || token.isEmpty() ? null : token;
        } catch (Throwable brokenMarker) {
            // 手改的 NBT（物品与方块不匹配）与"方块被别的模组换掉"都走到这里：答案是没有标记，不是一次崩溃。
            return null;
        }
    }

    /**
     * 面板上印的标记名；空槽（或取不到名字）答空串。
     *
     * <p>取的是 {@code getItemStackDisplayName} 的结果——GTNEI 的维度方块把键翻译成"下界/末地/月球"，
     * 所以面板不必再维护一张键表。这里包 {@code Throwable} 的理由同上：手改的 NBT 可以在名字这一层就炸。</p>
     */
    public static String pe$name(ItemStack stack) {
        if (stack == null) return "";
        try {
            final String name = stack.getDisplayName();
            return name == null ? "" : name;
        } catch (Throwable brokenStack) {
            return "";
        }
    }
}
