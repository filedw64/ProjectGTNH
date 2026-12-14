package moze_intel.projecte.integration.NEI;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import codechicken.lib.gui.GuiDraw;
import codechicken.nei.NEIServerUtils;
import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.TemplateRecipeHandler;
import cpw.mods.fml.common.Loader;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeIndustrialPatternBook;

/**
 * <b>「非等价交换」那一页：此刻正躺在某个工业转化桌样板区里的样板，一行一张。</b>照 {@code NEIStarCrushingHandler} 的形状
 * 手绘——分类页标题、{@code getGuiTexture()} 只借一张已存在的 png、面板与槽位全用 {@code GuiDraw.drawRect} 画，所以本特性
 * 不新增任何纹理。
 *
 * <p><b>数据只读客户端镜像，而且它是活的。</b>{@link PeIndustrialPatternBook#pe$clientRows()} 是服务端按<b>当前</b>槽位内容
 * 推导出来的那一份（放进去就出现，拿走就消失）；NEI 每次查询都 {@code newInstance()} 一个 handler 并重建 {@code arecipes}
 * （{@code TemplateRecipeHandler#getRecipeHandler} → {@code newInstance()} + {@code loadCraftingRecipes(...)}），所以这里
 * 既不需要刷新钩子，也不需要自己做缓存。</p>
 *
 * <p><b>为什么清单空的时候还要有一行。</b>NEI 用 {@code IRecipeHandler#numRecipes()} 过滤掉零配方的 handler
 * （{@code RecipeHandlerQuery#getHandlersWithRecipes}），一个空页签根本不会出现——于是"还没人放过样板"的玩家会以为这个
 * 分类不存在。所以清单为空时补一条保底行：石头 → 石头，纯展示，从不进任何 {@code provideCrafting}，AE2 永远看不到它。</p>
 *
 * <p><b>本页没有 {@code IOverlayHandler}。</b>{@code getOverlayIdentifier()} 存在只是为了让 NEI 有一个稳定 id，
 * {@code loadTransferRects()} 为空，所以不会出现"?"按钮，也不会有东西被送进合成网格。</p>
 *
 * <p><b>槽里的数字必须是真的，而且整页只有一种画法。</b>配方页上印的数，玩家会照着它去备料；旧版这一页把数量夹到 64，
 * 一块 1e8 的产物就印成 64——那已经是另一个配方了，比崩溃更糟。</p>
 *
 * <p><b>数字全部由 {@link #drawExtras} 画，一个格子里只有一个数。</b>槽位栈的数量一律写 1：NEI 只对
 * {@code stackSize > 1} 的栈画它自己的计数，写 1 就等于这一页不再出现第二种字体。我们自己的画法照抄 NEI 画大数量的那一处
 * （{@code GuiContainerManager#drawBigStackSize}，{@code :362-364}）：{@code drawStringWithShadow}、白色
 * {@code 0xFFFFFF}、右对齐到 16 px 图标的右沿、文字上沿在图标上沿下方 9 px（NEI 的 {@code offsetY + 16 - 7}）；
 * <b>不补黑影、不缩字号</b>，宽了就向左长，放不下就伸进邻格的空隙。数量正好是 1 时按 NEI 的规矩不画
 * （{@code :323} 对 1 不画数字）。
 * 真值（long）始终来自样板，写法规则在 {@link #pe$amountText(long)}。</p>
 */
public class NEIIndustrialTransmutationHandler extends TemplateRecipeHandler {

    /** 分类页标题。字面量而不是 {@code .lang} 键：本特性不新增语言文件，而缺键的键名会原样打在页签上。 */
    private static final String PE_PAGE_NAME = "非等价交换";

    /** 这一页的 handler id：{@code loadCraftingRecipes(String, Object...)} 用它认出"展示整页"的那次查询。 */
    public static final String PE_RECIPE_ID = "pe.industrial_transmutation";

    /** 已经存在的那张纹理，只用于 {@link #getGuiTexture()}；页面本身全手绘。 */
    private static final String PE_TEXTURE = "projecte:textures/gui/nei.png";

    private static final int PE_SLOT = 18;
    private static final int PE_PAGE_W = 166;
    private static final int PE_PAGE_H = 65;
    /** 3 列 3 行：一张编码样板本身的输入/产物都不超过九格。 */
    private static final int PE_COLS = 3;
    private static final int PE_ROWS = 3;
    private static final int PE_SLOTS = PE_COLS * PE_ROWS;
    /** 左边输入区的左上角与右边产物区的左上角；中间留一条箭头。 */
    private static final int PE_IN_X = 7;
    private static final int PE_OUT_X = 89;
    private static final int PE_GRID_TOP = 5;
    /** 箭头：一条横杠加一个箭头块，全用 {@code drawRect} 画。 */
    private static final int PE_ARROW_X = 64;
    private static final int PE_ARROW_W = 18;
    private static final int PE_ARROW_Y = 31;

    private static final int PE_COLOR_PANEL = 0xFFC6C6C6;
    private static final int PE_COLOR_FRAME = 0xFF373737;
    private static final int PE_COLOR_SLOT = 0xFF8B8B8B;
    /** NEI 自己画计数用的就是白色（{@code GuiContainerManager#drawBigStackSize} 里那个 {@code 16777215}）。 */
    private static final int PE_COLOR_AMOUNT = 0xFFFFFF;

    /** 一页一行：翻页发生在样板之间，而不是把一行产物排出窗口（与碎星那一页同一个理由）。 */
    private static final int PE_ROWS_PER_PAGE = 1;

    /** 物品图标的边长：数量标签右对齐到这一条边（槽框 18 px 减去左右各 1 px 的边框）。 */
    private static final int PE_ICON = 16;
    /**
     * 标签相对物品栈的下移量：NEI 画大数量时文字上沿在 {@code offsetY + 16 - 7}，也就是这一条——图标下半部、
     * NEI 原生计数本来就占的那一行。
     */
    private static final int PE_LABEL_Y = 9;
    /** 缩写单位：国际单位 K/M/G/T/P/E = 10^3…10^18，正好盖住 long 的上限 9.2E18——本页的数量是 long，只能到这个量级。 */
    private static final String PE_UNITS = "KMGTPE";

    /**
     * 保底行的两边：同一个石头。{@code new ItemStack(Block, int, int)} 内部走 {@code Item.getItemFromBlock}，所以它等价于
     * {@code new ItemStack(Item.getItemFromBlock(Blocks.stone), 1, 0)}，同时省掉一次空判。纯展示，见类注释。
     */
    private static final ItemStack PE_FALLBACK = new ItemStack(Blocks.stone, 1, 0);

    /**
     * <b>一格里要写的数量标签。</b>数量 &gt; 1 的每一格都有一条：槽位栈的数量已经写死成 1，NEI 因此一个字都不画，
     * 这一页上的所有数字都从这里出。坐标就是那一格物品栈的坐标，文本在构建时算好，渲染路径只做测量和绘制。
     */
    private static final class PeAmountLabel {

        private final int x;
        private final int y;
        private final String text;

        private PeAmountLabel(int x, int y, String text) {
            this.x = x;
            this.y = y;
            this.text = text;
        }
    }

    /**
     * 一行：左边是样板的输入（最多九格排 3x3），右边是产物（同样最多九格）。样板解码失败时退化成"把样板物品本身画在左边"，
     * 所以一行永远不会是空白。
     *
     * <p>定位在构建时算好：{@link #getIngredients()} / {@link #getOtherStacks()} 每帧只返回同一份表，渲染路径不分配。
     * 原始 {@code ItemStack} 与 {@link PositionedStack} 并列留一份，是为了按物品查询时能直接比栈，而不去猜 NEI 内部
     * {@code PositionedStack#item} 此刻指向哪一个排列。</p>
     */
    public class CachedIndustrialRecipe extends CachedRecipe {

        private final List<PositionedStack> inputs = new ArrayList<PositionedStack>();
        private final List<PositionedStack> outputs = new ArrayList<PositionedStack>();
        private final List<ItemStack> inputStacks = new ArrayList<ItemStack>();
        private final List<ItemStack> outputStacks = new ArrayList<ItemStack>();
        /** 两边共用：槽里印不出真值的格子各自带一条标签，{@link #drawExtras} 照它写字。 */
        private final List<PeAmountLabel> amountLabels = new ArrayList<PeAmountLabel>();

        /** 一张编码样板解码出来的那一行。 */
        public CachedIndustrialRecipe(ItemStack pattern) {
            final ItemStack copy = pattern == null ? null : pattern.copy();
            final ICraftingPatternDetails details = pe$decode(copy);
            if (details != null) {
                pe$add(inputs, inputStacks, amountLabels, details.getCondensedInputs(), PE_IN_X, PE_GRID_TOP);
                pe$add(outputs, outputStacks, amountLabels, details.getCondensedOutputs(), PE_OUT_X, PE_GRID_TOP);
            }
            // 解码不了（缺 AE2、主菜单里还没有世界、样板 NBT 损坏）：把样板本身画在左边——行永不空白。
            if (inputs.isEmpty() && outputs.isEmpty() && copy != null) {
                inputs.add(new PositionedStack(copy, PE_IN_X + 1, PE_GRID_TOP + 1));
                inputStacks.add(copy);
            }
        }

        /** 保底行与退化行：左右各一格，不经过任何解码，也不进任何别的清单；数量就是 1，没有标签。 */
        private CachedIndustrialRecipe(ItemStack left, ItemStack right) {
            pe$addOne(inputs, inputStacks, amountLabels, left, 1L, PE_IN_X, PE_GRID_TOP);
            pe$addOne(outputs, outputStacks, amountLabels, right, 1L, PE_OUT_X, PE_GRID_TOP);
        }

        /**
         * 产物由 {@link #getOtherStacks()} 按各自坐标画，{@code getResult()} 因此是 {@code null}：给它一个真栈只会让 NEI
         * 把同一格再画一遍。
         */
        @Override
        public PositionedStack getResult() {
            return null;
        }

        @Override
        public List<PositionedStack> getIngredients() {
            return inputs;
        }

        @Override
        public List<PositionedStack> getOtherStacks() {
            return outputs;
        }

        /** 这一行是否符合一次按物品的查询：{@code byFocus} 为真比输入（U 键），为假比产物（R 键）。 */
        private boolean pe$matches(ItemStack filter, boolean byFocus) {
            if (filter == null) return true;
            final List<ItemStack> stacks = byFocus ? inputStacks : outputStacks;
            for (int i = 0; i < stacks.size(); i++) {
                if (NEIServerUtils.areStacksSameTypeCrafting(stacks.get(i), filter)) return true;
            }
            return false;
        }
    }

    @Override
    public String getRecipeName() {
        return PE_PAGE_NAME;
    }

    @Override
    public String getGuiTexture() {
        return PE_TEXTURE;
    }

    @Override
    public String getOverlayIdentifier() {
        return PE_RECIPE_ID;
    }

    @Override
    public int recipiesPerPage() {
        return PE_ROWS_PER_PAGE;
    }

    /** 本页不接任何 GUI，没有转移矩形可画。 */
    @Override
    public void loadTransferRects() {}

    /** 面板、边框、左右两片 3x3 槽井与中间那条箭头；纹理只当背景底，其余全画。 */
    @Override
    public void drawBackground(int recipe) {
        // 先归位颜色：上一页可能留下了带色调的 GL 状态。
        GL11.glColor4f(1, 1, 1, 1);
        GuiDraw.drawRect(0, 0, PE_PAGE_W, PE_PAGE_H, PE_COLOR_PANEL);
        GuiDraw.drawRect(0, 0, PE_PAGE_W, 1, PE_COLOR_FRAME);
        GuiDraw.drawRect(0, PE_PAGE_H - 1, PE_PAGE_W, 1, PE_COLOR_FRAME);
        GuiDraw.drawRect(0, 0, 1, PE_PAGE_H, PE_COLOR_FRAME);
        GuiDraw.drawRect(PE_PAGE_W - 1, 0, 1, PE_PAGE_H, PE_COLOR_FRAME);
        for (int i = 0; i < PE_SLOTS; i++) {
            drawSlot(PE_IN_X + (i % PE_COLS) * PE_SLOT, PE_GRID_TOP + (i / PE_COLS) * PE_SLOT);
            drawSlot(PE_OUT_X + (i % PE_COLS) * PE_SLOT, PE_GRID_TOP + (i / PE_COLS) * PE_SLOT);
        }
        GuiDraw.drawRect(PE_ARROW_X, PE_ARROW_Y, PE_ARROW_W, 3, PE_COLOR_FRAME);
        GuiDraw.drawRect(PE_ARROW_X + PE_ARROW_W, PE_ARROW_Y - 3, 4, 9, PE_COLOR_FRAME);
    }

    /** 一个 18x18 槽框；格里的物品是由 {@link PositionedStack} 自己按坐标画的，所以这里只画框。 */
    private static void drawSlot(int x, int y) {
        GuiDraw.drawRect(x, y, PE_SLOT, PE_SLOT, PE_COLOR_FRAME);
        GuiDraw.drawRect(x + 1, y + 1, PE_SLOT - 2, PE_SLOT - 2, PE_COLOR_SLOT);
    }

    /**
     * <b>这一页上的每一个数量都在这里画。</b>进位规则在 {@link #pe$amountText(long)}：缩写只是书写形式，值必须还是
     * 那个值。槽位栈的数量已经写死成 1（见 {@link #pe$addOne}），NEI 的原生计数因此不会出现在这一页上——一格一个数，
     * 不存在两种字体混排。
     */
    @Override
    public void drawExtras(int recipe) {
        if (recipe < 0 || recipe >= arecipes.size()) return;
        final List<PeAmountLabel> labels = ((CachedIndustrialRecipe) arecipes.get(recipe)).amountLabels;
        for (int i = 0; i < labels.size(); i++) {
            pe$drawAmount(labels.get(i));
        }
    }

    /**
     * 一个数量标签：<b>与 NEI 画大数量时同一处调用、同一种颜色、同一个右下角锚点</b>
     * ——{@code GuiContainerManager#drawBigStackSize}（{@code :362-364}）在 {@code scale == 1} 时就是
     * {@code drawStringWithShadow(text, offsetX + 16 - width, offsetY + 16 - 7, 0xFFFFFF)}。
     *
     * <p>本页只取这三样，不取它的缩放：字号永远 1，宽了就向左长（右沿钉在图标右沿），比槽还宽就伸进邻格之间的空隙。
     * 也不补自己的黑影——{@code drawStringWithShadow} 自带的那一层就是 NEI 的字。数量为 1 时根本没有标签
     * （{@link #pe$addOne} 不记），所以这里不必特判。</p>
     */
    private static void pe$drawAmount(PeAmountLabel label) {
        final int width = GuiDraw.fontRenderer.getStringWidth(label.text);
        GuiDraw.fontRenderer.drawStringWithShadow(
            label.text,
            label.x + PE_ICON - width,
            label.y + PE_LABEL_Y,
            PE_COLOR_AMOUNT);
    }

    /**
     * 整页入口：{@code outputId} 为 {@code null}（NEI 2.8 的页签路径可能不带 id 直接实例化）或等于
     * {@link #PE_RECIPE_ID} 时展示整页（{@code filter == null}），其余交回父类。
     */
    @Override
    public void loadCraftingRecipes(String outputId, Object... results) {
        if (outputId == null || PE_RECIPE_ID.equals(outputId)) {
            pe$addRows(null, false);
            return;
        }
        super.loadCraftingRecipes(outputId, results);
    }

    /** R 点一个物品：产物含它的那些行。 */
    @Override
    public void loadCraftingRecipes(ItemStack result) {
        pe$addRows(result, false);
    }

    /** U 点一个物品：输入含它的那些行。两个按物品过滤的重载都不补保底行。 */
    @Override
    public void loadUsageRecipes(ItemStack ingredient) {
        pe$addRows(ingredient, true);
    }

    /**
     * 把行填进 {@link #arecipes}：{@code null} 表示"展示整页"，{@code byFocus} 决定过滤的是输入还是产物。
     *
     * <p>整页且一行都没建起来时补上 {@link #PE_FALLBACK} 那一行（{@code filter == null && arecipes.isEmpty()}）。整段不得抛出：
     * NEI 在自己的搜索路径上建这些列表，一次异常代价是玩家整个 NEI 窗口，而不是这一页。</p>
     */
    private void pe$addRows(ItemStack filter, boolean byFocus) {
        try {
            final List<ItemStack> rows = PeIndustrialPatternBook.pe$clientRows();
            for (int i = 0; i < rows.size(); i++) {
                final ItemStack pattern = rows.get(i);
                if (pattern == null || pattern.getItem() == null) continue;
                final CachedIndustrialRecipe row = new CachedIndustrialRecipe(pattern);
                if (!row.pe$matches(filter, byFocus)) continue;
                arecipes.add(row);
            }
            // 还一张样板都没有：补那条 1 石头 → 1 石头的纯展示行，否则这个页签连出现的机会都没有。
            if (filter == null && arecipes.isEmpty()) {
                arecipes.add(new CachedIndustrialRecipe(PE_FALLBACK, PE_FALLBACK));
            }
        } catch (Throwable t) {
            PEDiagnostics.note("NEIIndustrialTransmutationHandler.addRows", t);
        }
    }

    /**
     * 一行里的一片格子：{@code IAEItemStack} 逐项还原成显示的 {@link ItemStack}，最多 {@value #PE_SLOTS} 格。
     *
     * <p>数量走 long 全宽：样板能编码到 long，页面就必须能把它说出来。槽位栈装不下真值，所以数量一律不进栈
     * （见 {@link #pe$addOne}），每一格由 {@link #drawExtras} 自己写。</p>
     */
    private void pe$add(List<PositionedStack> placed, List<ItemStack> raw, List<PeAmountLabel> labels,
        IAEItemStack[] stacks, int x, int y) {
        if (stacks == null) return;
        for (int i = 0; i < stacks.length && placed.size() < PE_SLOTS; i++) {
            final IAEItemStack ae = stacks[i];
            if (ae == null) continue;
            pe$addOne(placed, raw, labels, pe$display(ae), pe$amount(ae), x, y);
        }
    }

    /**
     * 一格：{@code index} 决定它在 3x3 里的位置，所以同一格永远同一个坐标；{@code amount} 是样板里这一格的真实数量。
     *
     * <p><b>槽位栈的数量在这里写死成 1，而且是无条件的。</b>NEI 只对 {@code stackSize > 1} 的栈画数字
     * （{@code GuiContainerManager#drawItem} → {@code :323}），写 1 就让它在这一页上一个字都不画——于是不存在"NEI 的小数
     * + 我们的大数"两种字体并排的画面，也不可能同一格画两遍。真值改由标签承担：数量 &gt; 1 的每一格都记一条，
     * 1 按 NEI 的规矩什么都不画。</p>
     */
    private void pe$addOne(List<PositionedStack> placed, List<ItemStack> raw, List<PeAmountLabel> labels,
        ItemStack stack, long amount, int x, int y) {
        if (stack == null || stack.getItem() == null) return;
        final int index = placed.size();
        final int sx = x + 1 + (index % PE_COLS) * PE_SLOT;
        final int sy = y + 1 + (index / PE_COLS) * PE_SLOT;
        final ItemStack shown = stack.copy();
        shown.stackSize = 1;
        placed.add(new PositionedStack(shown, sx, sy));
        raw.add(stack);
        if (amount > 1L) {
            labels.add(new PeAmountLabel(sx, sy, pe$amountText(amount)));
        }
    }

    /** 一条 AE 栈的真实数量：只把 ≤0 的脏值抬到 1（AE2 的 condensed 列表本来就不放空栈）。 */
    private static long pe$amount(IAEItemStack ae) {
        return ae == null ? 1L : Math.max(1L, ae.getStackSize());
    }

    /**
     * {@code IAEItemStack} 的显示栈：AE2 的 {@code getItemStack()} 已经是玩家该看到的那一种表示（AE2FC 的流体 drop 也是
     * 一个物品）。
     *
     * <p><b>数量不写进显示栈。</b>{@code ItemStack.stackSize} 是 {@code int}，样板却能编码到 {@code long}；这一页又要求
     * 所有数字同一种画法，所以栈量统一在 {@link #pe$addOne} 里压成 1（NEI 对 1 不画数），真值由
     * {@link #pe$amountText} 写的标签负责。旧代码在这里 {@code Math.min(64L, …)}，把 1e8 的产物印成 64——夹取"好画"的
     * 显示值，等于在页面上写一句假话。</p>
     */
    private static ItemStack pe$display(IAEItemStack ae) {
        if (ae == null) return null;
        final ItemStack stack = ae.getItemStack();
        if (stack == null || stack.getItem() == null) return null;
        return stack.copy();
    }

    /**
     * <b>一格的数量文本：先把真值按 1000 的幂缩放到 [1, 1000)，再按缩放后数值的整数位数决定小数位——两位及以上不取小数
     * （四舍五入到整数），一位则保留一位小数，且小数正好是 0 时省略 {@code .0}（1000 是 "1K"，不是 "1.0K"）。</b>
     * 想改格式的人看这一条就够了，别处不再换算。
     *
     * <p>单位序列 {@link #PE_UNITS} 是国际单位（10^3…10^18）。到 E 就够了：本页的数量来自
     * {@code IAEItemStack.getStackSize()}，是 {@code long}，上限 9.2E18；1e21 以上的量级在本页不存在，所以这里不编造
     * Z/Y 之类的单位。进位跨单位：999999 是 "1M"，不是 "1000K"。</p>
     *
     * <p>缩写只是书写形式，值仍是那个值：{@code 999 → "999"}、{@code 1234 → "1.2K"}、{@code 684000 → "684K"}、
     * {@code 100000000 → "100M"}、{@code 9223372036854775807 → "9.2E"}。低于 1000 原样输出，不加千分位分隔符。</p>
     */
    private static String pe$amountText(long amount) {
        if (amount < 1000L) return Long.toString(amount);
        // 找出不超过 amount 的最大一档单位；1e3…1e18 都在 long 里，乘到这里不会溢出。
        long unit = 1L;
        int step = 0;
        while (step < PE_UNITS.length()) {
            final long next = unit * 1000L;
            if (next > amount) break;
            unit = next;
            step++;
        }
        final char suffix = PE_UNITS.charAt(step - 1);
        final long whole = amount / unit;
        final long rest = amount % unit;
        if (whole >= 10L) {
            // 两位及以上整数：不取小数，四舍五入。999.x 被抬到 1000 就换下一档（999999 是 "1M"，不是 "1000K"）。
            final long rounded = rest * 2L >= unit ? whole + 1L : whole;
            if (rounded < 1000L) return Long.toString(rounded) + suffix;
            final int next = step + 1;
            if (next <= PE_UNITS.length()) return "1" + PE_UNITS.charAt(next - 1);
            // long 最大 9.2e18，到不了 1000E = 1e21；真到了就照实写，不编一个不存在的单位。
            return "1000" + suffix;
        }
        // 一位整数：保留一位小数，正好是 0 就省略 .0。
        final long tenth = unit / 10L;
        long tenths = rest / tenth;
        if (rest % tenth * 2L >= tenth) tenths++;
        if (tenths < 10L) {
            return tenths == 0L ? Long.toString(whole) + suffix : whole + "." + tenths + suffix;
        }
        // 9.96 进位成 10.0：整数变成两位，按"两位及以上不取小数"那条重写（9.96K → "10K"）。
        return Long.toString(whole + 1L) + suffix;
    }

    /**
     * 把一张编码样板解成 AE2 的 {@code ICraftingPatternDetails}；失败一律答 {@code null}（调用方退化成"画样板本身"）。
     *
     * <p>需要一个世界：AE2 的 PatternHelper 会拿它问 {@code isValidItemForSlot}。主菜单里没有世界，那一秒的页面就按退化行
     * 显示——比抛异常让玩家丢掉整个 NEI 窗口好得多。</p>
     */
    private static ICraftingPatternDetails pe$decode(ItemStack pattern) {
        if (pattern == null || pattern.getItem() == null || !Loader.isModLoaded("appliedenergistics2")) return null;
        try {
            if (!(pattern.getItem() instanceof ICraftingPatternItem)) return null;
            final World world = pe$world();
            if (world == null) return null;
            return ((ICraftingPatternItem) pattern.getItem()).getPatternForItem(pattern, world);
        } catch (Throwable t) {
            PEDiagnostics.note("NEIIndustrialTransmutationHandler.decode", t);
            return null;
        }
    }

    /** 客户端当前那个世界；主菜单里是 {@code null}（见 {@link #pe$decode}）。 */
    private static World pe$world() {
        final Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft == null ? null : minecraft.theWorld;
    }
}
