package moze_intel.projecte.integration.NEI;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.TemplateRecipeHandler;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.emc.SimpleStack;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.utils.EMCHelper;

/**
 * <b>「贤者之石 → 任意有 EMC 的物品」：给 NEI 合成链提供一条「来源」。</b>
 *
 * <h3>为什么需要这一页</h3>
 * <p>NEI 的合成链（{@code codechicken.nei.recipe.chain.RecipeChainMath}）以 {@code Recipe$RecipeId} 为单位做拓扑展开，
 * 而它的「来源」只认 NEI 里<b>已注册的某条 recipe</b>。本模组的秘典台在此之前只注册了 overlay
 * （{@link NEIArcaneTransmutationHandler}，负责「?」自动填格），<b>没有任何配方页</b>，所以链里查不到它 ——
 * 玩家的物品只要只能从秘典台获得，链就会断在那里。本类补的就是那条来源。</p>
 *
 * <h3>为什么只有一个 handler 就够（不需要预枚举上千种物品）</h3>
 * <p>NEI 是<b>按被查看的那个物品</b>来问的：它调用 {@code IRecipeHandler#loadCraftingRecipes(ItemStack)}，handler 在那次
 * 调用里往 {@code arecipes} 填条目。{@code TemplateRecipeHandler#getRecipeHandler} 每次查询都会 {@code newInstance()}
 * 一个新 handler 并重建 {@code arecipes}（本工程 {@code NEIInit} 的注释里已记着这件事），所以这里只需为<b>当前这一个
 * 物品</b>填一条，不需要（也不可能）把「每个有 EMC 的物品」预先铺成配方表。</p>
 *
 * <h3>为什么链能把这条用起来（{@code RecipeId} 是稳定的）</h3>
 * <p>{@code Recipe$RecipeId} 是<b>内容寻址</b>的：它的字段就是 {@code handlerName + ingredients + result}，{@code hashCode}
 * 与 {@code equals} 也只由这三样算出（{@code javap -p} 实测，见 {@code Recipe$RecipeId} 的字段表）；{@code Recipe.of}
 * 取的 {@code handlerName} 来自 {@code HandlerInfo.getHandlerName()}，同样只取决于 handler 自身。<b>没有任何下标参与</b>，
 * 所以同一个物品每次被查看都会得到同一个 id，链的拓扑不会因为「第几条」而抖动。若将来需要更强的保证，
 * {@code Recipe#setCustomRecipeId(RecipeId)} 可以直接把 id 钉死。</p>
 *
 * <h3>配方形状与那个数量为什么是它</h3>
 * <p>「1 个贤者之石 → N 个该物品」。N 取 {@code min(64, 物品自己的堆叠上限)}，理由是两条：</p>
 * <ol>
 * <li>贤者之石在本建模里是<b>载体</b>而不是消耗品；但 NEI 的配方模型没有「催化剂」这个概念，写多少它就会按多少算消耗。
 * 把 N 取大一点，玩家想做的量被折算成的石头数才不至于荒谬（{@code 1 → 1} 会变成「做 1000 个要 1000 块石头」）。</li>
 * <li><b>不能取物品的上限本身</b>：本整合包装了 InfiniStack，{@code getMaxStackSize()} 可到 10 亿，那样一条配方会印出
 * 一个足以让链的算术与展示都失去意义的数字。64 是「一叠」这个概念的原始语义，也是不会随模组变化而漂移的上界。</li>
 * </ol>
 *
 * <h3>边界</h3>
 * <ul>
 * <li><b>只对有 EMC 的物品出配方</b>：{@code EMCHelper.getEmcValue(stack) <= 0}（含未映射）一律不出。秘典台产不出无 EMC 的东西，
 * 这一页也不许凭空造。</li>
 * <li><b>不出「贤者之石 → 贤者之石」</b>：那是个没有信息量的自环，只会把链展开成原地打转。</li>
 * <li><b>不注册 usage 方向</b>：{@code loadUsageRecipes} 留空。链需要的是「这个东西从哪来」，「石头能做什么」等于列全部
 * 有 EMC 的物品，既画不出来也没有用处。</li>
 * <li><b>不改任何 EMC 数值或映射类</b>（{@code AGENTS.md} §2 第 5 条）。本类只读 {@code EMCHelper}。</li>
 * </ul>
 */
public class NEIArcaneTableChainHandler extends TemplateRecipeHandler {

    /** 页签标题。字面量而不是 {@code .lang} 键：本特性不新增语言文件，缺键的键名会原样打在页签上。 */
    private static final String PE_PAGE_NAME = "贤者之石转化";

    /** 借一张已存在的原版纹理当背景；本特性不新增任何 png。 */
    private static final String PE_GUI_TEXTURE = "textures/gui/container/crafting_table.png";

    /** 载体的槽位与产物槽位（与 {@code NEIPhiloSmeltingHandler} 同一套坐标，玩家看起来是同一张合成页）。 */
    private static final int PE_INGREDIENT_X = 25;
    private static final int PE_INGREDIENT_Y = 6;
    private static final int PE_RESULT_X = 119;
    private static final int PE_RESULT_Y = 24;

    /** 一条配方最多印多少件产物，见类注释「那个数量为什么是它」第 2 条。 */
    private static final int PE_MAX_RESULT = 64;

    /** 一行配方：1 块贤者之石 → 若干该物品。 */
    public class CachedArcaneTransmute extends CachedRecipe {

        private final PositionedStack ingredient;
        private final PositionedStack result;

        CachedArcaneTransmute(ItemStack output) {
            ingredient = new PositionedStack(new ItemStack(ObjHandler.philosStone), PE_INGREDIENT_X, PE_INGREDIENT_Y);
            // 载体只有一块：NEI 只对 stackSize > 1 的栈画计数，写 1 等于这一页不会出现第二种字体。
            ingredient.setMaxSize(1);
            result = new PositionedStack(output, PE_RESULT_X, PE_RESULT_Y);
        }

        @Override
        public List<PositionedStack> getIngredients() {
            List<PositionedStack> list = new ArrayList<>(1);
            list.add(ingredient);
            return list;
        }

        @Override
        public PositionedStack getResult() {
            return result;
        }
    }

    @Override
    public String getRecipeName() {
        return PE_PAGE_NAME;
    }

    @Override
    public String getGuiTexture() {
        return PE_GUI_TEXTURE;
    }

    /** 空表：这一页没有「?」按钮，也不会有东西被送进合成网格。 */
    @Override
    public void loadTransferRects() {}

    /** 「展示整页」那次查询不归本页管，交回模板的默认分发。 */
    @Override
    public void loadCraftingRecipes(String outputId, Object... results) {
        super.loadCraftingRecipes(outputId, results);
    }

    /**
     * <b>查询入口：直接把「已装好配方」的实例交出去。</b>
     *
     * <p>模板的默认实现是 {@code newInstance()} 之后再 {@code loadCraftingRecipes(...)}；NEI 的
     * {@code RecipeHandlerQuery} 随后会用 <b>{@code numRecipes() > 0}</b> 过滤掉「拿不出任何配方」的 handler。
     * 那条判据要求返回的实例<b>当场就有配方</b>，所以这里显式保证：新建实例 → 立刻装填 → 再返回。
     * 行为与默认实现一致（同样调 {@code loadCraftingRecipes}），差别只在于我们把「装填」这件事写在明处，
     * 不会因为某条分支提前返回而交出一个空实例。</p>
     */
    @Override
    public codechicken.nei.recipe.ICraftingHandler getRecipeHandler(String outputId, Object... results) {
        final TemplateRecipeHandler fresh = newInstance();
        if (fresh == null) return null;
        try {
            moze_intel.projecte.integration.NEI.PeChainProbe.kv("R|getRecipeHandler",
                "outputId=" + outputId, "args=" + (results == null ? -1 : results.length),
                "cls=" + getClass().getName());
        } catch (Throwable ignored) {
            // 探针失败绝不影响查询本身。
        }
        fresh.loadCraftingRecipes(outputId, results);
        return fresh;
    }

    /**
     * <b>按物品的入口，也是本页唯一的出口。</b>只为 {@code result} 这一个物品填一条配方，见类注释。
     */
    @Override
    public void loadCraftingRecipes(ItemStack result) {
        try {
            // 探针（临时）：确认这个入口有没有被 NEI 调用、入参是什么、最终往 arecipes 里加了几条。
            moze_intel.projecte.integration.NEI.PeChainProbe.snapshotOnce();
            moze_intel.projecte.integration.NEI.PeChainProbe.kv("H|loadCraftingRecipes",
                "item=" + moze_intel.projecte.integration.NEI.PeChainProbe.stack(result),
                "arecipesBefore=" + (arecipes == null ? -1 : arecipes.size()), "cls=" + getClass().getName());
            if (result == null || result.getItem() == null) {
                PeChainProbe.kv("G|skip", "why=nullItem");
                return;
            }
            if (ObjHandler.philosStone == null) {
                PeChainProbe.kv("G|skip", "why=noPhilosStone");
                return;
            }
            // 不自环：石头 → 石头会把链展开成原地打转。
            if (result.getItem() == ObjHandler.philosStone) {
                PeChainProbe.kv("G|skip", "why=selfStone");
                return;
            }
            // 无 EMC（含未映射）就没有「转化」这回事：秘典台产不出它，本页也不许凭空造。
            final double emc = EMCHelper.getEmcValue(result);
            PeChainProbe.kv("G|emc", "v=" + emc, "mapped=" + EMCMapper.mapContains(SimpleStack.getFor(result)));
            if (!(emc > 0.0D) || Double.isNaN(emc) || Double.isInfinite(emc)) {
                PeChainProbe.kv("G|skip", "why=emc");
                return;
            }

            final int max = result.getMaxStackSize();
            final int amount = Math.max(1, Math.min(PE_MAX_RESULT, max > 0 ? max : 1));
            final ItemStack shown = result.copy();
            shown.stackSize = amount;
            // 单独包一层：`arecipes.add` 或 `CachedArcaneTransmute` 构造抛异常时，外层 catch 只会留下
            // 一个「加了 0 条」的假象，而这里能把异常类型记下来。
            try {
                arecipes.add(new CachedArcaneTransmute(shown));
                PeChainProbe.kv("G|added", "amount=" + amount, "size=" + arecipes.size());
            } catch (Throwable t) {
                PeChainProbe.kv("G|addFail", "cls=" + t.getClass().getName(), "msg=" + t.getMessage());
                throw t;
            }
        } catch (Throwable t) {
            // 这一页画不出来最多是「链里少一条来源」；让异常冒出去会把链的那一步连同整个查询一起带走。
            PEDiagnostics.note("NEIArcaneTableChainHandler.loadCraftingRecipes", t);
        } finally {
            // 探针（临时）：无论从哪条 return 出去，都把 arecipes 全表倒出来。
            moze_intel.projecte.integration.NEI.PeChainProbe.dumpArecipes(arecipes);
        }
    }

    /**
     * <b>故意留空。</b>「贤者之石能做什么」等于把全部有 EMC 的物品列出来，既画不出来也对合成链没有用处 —— 链要的是
     * 「这个东西从哪来」，那一条走 {@link #loadCraftingRecipes(ItemStack)}。
     */
    @Override
    public void loadUsageRecipes(ItemStack ingredient) {}
}
