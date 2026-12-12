package moze_intel.projecte.integration.NEI;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;

import codechicken.lib.gui.GuiDraw;
import codechicken.nei.NEIServerUtils;
import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.TemplateRecipeHandler;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeStarCrushing;

/**
 * <b>The {@code 粉碎星辰} NEI page, drawn by hand instead of by a GT recipe map.</b> What it replaces was a private
 * recipe map rendered by GT's large-table NEI frontend, and that frontend brought the two defects an in-game screenshot
 * showed: a row carrying ~20 products ran off the right edge of the window (NEI then paginated the row over and over and
 * each page still overflowed), and the header printed {@code 总计}/{@code 使用}/{@code 时间} lines for EU and a duration
 * although the ritual pays LP and items and consumes no EU at all.
 *
 * <p><b>Why a {@link TemplateRecipeHandler}.</b> The overflow is a layout the frontend chose, so the layout has to be
 * ours: one recipe per meteor focus item, the focus on the left, the products in a grid whose slot count this class
 * decides. Nothing here reads a recipe map, so there is no EU field, no duration field and no progress bar to print -
 * the page states what one offering pays out and nothing else.</p>
 *
 * <p><b>The grid, and why no product count can overflow it.</b> {@value #PE_COLS} columns by {@value #PE_ROWS} rows is
 * {@value #PE_SLOTS} slots. A meteor with more products than that is not laid out further right: the product list is cut
 * into pages of at most {@value #PE_SLOTS} stacks and the handler clock ({@code TemplateRecipeHandler#cycleticks})
 * decides which page is on screen, so every stack that is ever drawn sits on one of those twelve fixed coordinates and
 * the page keeps one size for every meteor. The widest meteor this pack ships has 36 ore components (measured on the
 * GTNH instance's {@code config/BloodMagic/meteors} table, 54 files; BloodMagic's own jar defaults are four meteors of at
 * most eight), which is three pages; a mod that registers a 100-component meteor needs more pages, never a wider page.</p>
 *
 * <p><b>Where the numbers come from.</b> {@link PeStarCrushing#pe$neiRows()}, i.e. the same
 * {@code PeStarCrushingBlood#pe$expected} the ritual itself pays with, for <em>one</em> offering and never multiplied by a
 * parallel count - so the page cannot drift from the payout. The rows are read from the live
 * {@code MeteorRegistry#meteorList} when the page is built, which is why a meteor registered by another mod (this pack's
 * own config files, and mods such as 123Technology and ScienceNotLeisure) appears with no change to this class.</p>
 */
public class NEIStarCrushingHandler extends TemplateRecipeHandler implements IPeFullOutputs {

    /** The page title. A literal because this module may not add a {@code .lang} key and a missing key would print itself. */
    private static final String PE_PAGE_NAME = "粉碎星辰";
    /** The handler id {@code loadCraftingRecipes} answers with "every meteor"; the old map used a similar key. */
    private static final String PE_RECIPE_ID = "pe.star_crushing";

    /** Six columns of 18 px: 32 + 5 * 18 + 18 = 140, inside the 166 px page. */
    private static final int PE_COLS = 6;
    /** Two rows of 18 px: 14 + 18 + 18 = 50, inside the 65 px page. */
    private static final int PE_ROWS = 2;
    /** How many products one page shows; the rest wait for the clock. */
    private static final int PE_SLOTS = PE_COLS * PE_ROWS;

    private static final int PE_SLOT = 18;
    private static final int PE_PAGE_W = 166;
    private static final int PE_PAGE_H = 65;
    /** Top-left of the input slot frame; the stack itself is drawn one pixel inside. */
    private static final int PE_INPUT_X = 7;
    private static final int PE_INPUT_Y = 23;
    /** Top-left of the first product slot frame. */
    private static final int PE_GRID_X = 32;
    private static final int PE_GRID_Y = 14;
    /** Ticks one product page stays on screen: two seconds at twenty ticks, long enough to read, short enough to see turn. */
    private static final int PE_CYCLE_TICKS = 40;

    private static final int PE_COLOR_PANEL = 0xFFC6C6C6;
    private static final int PE_COLOR_FRAME = 0xFF373737;
    private static final int PE_COLOR_SLOT = 0xFF8B8B8B;
    private static final int PE_COLOR_LABEL = 0x404040;

    /**
     * <b>One meteor, ready to draw.</b> Everything the page needs - the positioned input, one prebuilt
     * {@link PositionedStack} list per product page, the page labels - is computed here, once, when NEI builds its
     * recipe list. {@link #getOtherStacks(int)} then only picks a list, so the per-frame path allocates nothing and the
     * clock never rebuilds a position.
     */
    public class CachedStarCrushingRecipe extends CachedRecipe {

        private final List<PositionedStack> focus;
        private final List<List<PositionedStack>> pages;
        private final String[] labels;
        /** The whole payout, for the transfer path: the visible page is one slice of this list. */
        private final List<ItemStack> products;

        public CachedStarCrushingRecipe(ItemStack focusStack, List<ItemStack> products) {
            this.products = products;
            focus = new ArrayList<PositionedStack>(1);
            focus.add(new PositionedStack(focusStack, PE_INPUT_X + 1, PE_INPUT_Y + 1));
            final int count = products.size();
            final int pageCount = (count + PE_SLOTS - 1) / PE_SLOTS;
            pages = new ArrayList<List<PositionedStack>>(pageCount);
            labels = new String[pageCount];
            for (int p = 0; p < pageCount; p++) {
                final int from = p * PE_SLOTS;
                final int to = Math.min(count, from + PE_SLOTS);
                final List<PositionedStack> page = new ArrayList<PositionedStack>(to - from);
                for (int i = from; i < to; i++) {
                    // 网格坐标只由"页内第几个"决定:一页最多 PE_SLOTS 个槽,产物再多也只加页,不加宽页面。
                    final int slot = i - from;
                    page.add(new PositionedStack(
                        products.get(i),
                        PE_GRID_X + 1 + (slot % PE_COLS) * PE_SLOT,
                        PE_GRID_Y + 1 + (slot / PE_COLS) * PE_SLOT));
                }
                pages.add(page);
                // 单页不写页码:一行流星没有翻页时,页面上不该多出任何字。
                labels[p] = pageCount <= 1 ? null : (p + 1) + "/" + pageCount;
            }
        }

        /** The products on screen now; {@code clock} is {@code cycleticks}, so this is the only place the cycle is read. */
        List<PositionedStack> page(int clock) {
            final int pageCount = pages.size();
            if (pageCount <= 1) return pages.get(0);
            // cycleticks 只增不减:先除再取模,并通过加一个周期保证负数(整数溢出回绕)也落在 [0, pageCount)。
            return pages.get(((clock / PE_CYCLE_TICKS) % pageCount + pageCount) % pageCount);
        }

        /** The whole payout, for a transfer: the visible page is one slice of it, so a page-scoped read loses the rest. */
        List<ItemStack> allProducts() {
            return products;
        }

        /** The {@code n/m} label of the page on screen, or {@code null} when the row fits on one page. */
        String label(int clock) {
            final int pageCount = labels.length;
            if (pageCount <= 1) return labels.length == 0 ? null : labels[0];
            return labels[((clock / PE_CYCLE_TICKS) % pageCount + pageCount) % pageCount];
        }

        @Override
        public PositionedStack getIngredient() {
            return focus.get(0);
        }

        @Override
        public List<PositionedStack> getIngredients() {
            return focus;
        }

        /** No single result: the payout is a list, drawn through {@link #getOtherStacks(int)}. */
        @Override
        public PositionedStack getResult() {
            return null;
        }

        /** The first product page; the visible page is chosen by the handler's clock, see {@code page(int)}. */
        @Override
        public List<PositionedStack> getOtherStacks() {
            return pages.get(0);
        }
    }

    @Override
    public String getRecipeName() {
        return PE_PAGE_NAME;
    }

    @Override
    public String getGuiTexture() {
        return "projecte:textures/gui/nei.png";
    }

    @Override
    public String getOverlayIdentifier() {
        return PE_RECIPE_ID;
    }

    /** One meteor per page: NEI then pages between meteors instead of stacking rows that could not fit. */
    @Override
    public int recipiesPerPage() {
        return 1;
    }

    /** No GUI takes this page's items, so there is no transfer rect and nothing to overlay. */
    @Override
    public void loadTransferRects() {}

    @Override
    public List<PositionedStack> getOtherStacks(int recipe) {
        return ((CachedStarCrushingRecipe) arecipes.get(recipe)).page(cycleticks);
    }

    /**
     * The whole payout of one row, for the terminal's pattern transfer.
     *
     * <p>{@link #getOtherStacks(int)} answers with the page on screen - NEI's transfer API reads that - so a meteor with
     * three product pages used to deliver twelve products and drop the other twenty-four into a pattern that could never
     * produce them. The display keeps cycling; the transfer asks here instead.</p>
     */
    @Override
    public List<ItemStack> pe$allOutputs(int recipeIndex) {
        final List<ItemStack> out = new ArrayList<ItemStack>();
        if (recipeIndex < 0 || recipeIndex >= arecipes.size()) return out;
        final Object cached = arecipes.get(recipeIndex);
        if (!(cached instanceof NEIStarCrushingHandler.CachedStarCrushingRecipe)) return out;
        final List<ItemStack> products = ((CachedStarCrushingRecipe) cached).allProducts();
        if (products == null) return out;
        for (ItemStack stack : products) if (stack != null) out.add(stack.copy());
        return out;
    }

    @Override
    public void drawBackground(int recipe) {
        // 先归位颜色:上一页可能留下了带色调的 GL 状态,面板和槽位必须画成自己的颜色。
        GL11.glColor4f(1, 1, 1, 1);
        GuiDraw.drawRect(0, 0, PE_PAGE_W, PE_PAGE_H, PE_COLOR_PANEL);
        // 一像素边框:页面底色和相邻的 NEI 页面之间需要一条界线。
        GuiDraw.drawRect(0, 0, PE_PAGE_W, 1, PE_COLOR_FRAME);
        GuiDraw.drawRect(0, PE_PAGE_H - 1, PE_PAGE_W, 1, PE_COLOR_FRAME);
        GuiDraw.drawRect(0, 0, 1, PE_PAGE_H, PE_COLOR_FRAME);
        GuiDraw.drawRect(PE_PAGE_W - 1, 0, 1, PE_PAGE_H, PE_COLOR_FRAME);
        drawSlot(PE_INPUT_X, PE_INPUT_Y);
        for (int i = 0; i < PE_SLOTS; i++) {
            drawSlot(PE_GRID_X + (i % PE_COLS) * PE_SLOT, PE_GRID_Y + (i / PE_COLS) * PE_SLOT);
        }
    }

    @Override
    public void drawExtras(int recipe) {
        final CachedStarCrushingRecipe cached = (CachedStarCrushingRecipe) arecipes.get(recipe);
        final String label = cached.label(cycleticks);
        if (label == null) return;
        GuiDraw.drawString(
            label,
            PE_PAGE_W - 4 - GuiDraw.getStringWidth(label),
            PE_PAGE_H - 12,
            PE_COLOR_LABEL);
    }

    /** One 18x18 slot frame; the item inside it is positioned one pixel in, which is why every stack above is +1. */
    private static void drawSlot(int x, int y) {
        GuiDraw.drawRect(x, y, PE_SLOT, PE_SLOT, PE_COLOR_FRAME);
        GuiDraw.drawRect(x + 1, y + 1, PE_SLOT - 2, PE_SLOT - 2, PE_COLOR_SLOT);
    }

    @Override
    public void loadCraftingRecipes(String outputId, Object... results) {
        if (PE_RECIPE_ID.equals(outputId) && getClass() == NEIStarCrushingHandler.class) {
            addRows(null, false);
        } else {
            super.loadCraftingRecipes(outputId, results);
        }
    }

    /** R on an item: every meteor whose payout contains it. */
    @Override
    public void loadCraftingRecipes(ItemStack result) {
        addRows(result, false);
    }

    /** U on an item: the meteor that pays it out when offered, i.e. the row whose focus it is. */
    @Override
    public void loadUsageRecipes(ItemStack ingredient) {
        addRows(ingredient, true);
    }

    /**
     * <b>Fills {@link #arecipes} from the live meteor table.</b> A {@code null} filter adds every row (the "show the whole
     * page" query); otherwise {@code byFocus} decides whether the filter is matched against the row's focus (usage) or
     * against any product (result). A row whose products are empty or unreadable is skipped rather than drawn empty, and
     * nothing here may throw: NEI builds its recipe lists on its own search path, so an exception would cost the player
     * the whole NEI window instead of one page.
     */
    private void addRows(ItemStack filter, boolean byFocus) {
        final List<PeStarCrushing.PeStarNeiRow> rows;
        try {
            rows = PeStarCrushing.pe$neiRows();
        } catch (Throwable t) {
            PEDiagnostics.note("NEIStarCrushingHandler.addRows", t);
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            final PeStarCrushing.PeStarNeiRow row = rows.get(i);
            if (row == null || row.focus == null || row.products == null || row.products.isEmpty()) continue;
            if (filter != null && !matches(row, filter, byFocus)) continue;
            try {
                arecipes.add(new CachedStarCrushingRecipe(row.focus, row.products));
            } catch (Throwable t) {
                PEDiagnostics.note("NEIStarCrushingHandler.addRows", t);
            }
        }
    }

    private static boolean matches(PeStarCrushing.PeStarNeiRow row, ItemStack filter, boolean byFocus) {
        if (byFocus) return NEIServerUtils.areStacksSameTypeCrafting(row.focus, filter);
        for (int i = 0; i < row.products.size(); i++) {
            if (NEIServerUtils.areStacksSameTypeCrafting(row.products.get(i), filter)) return true;
        }
        return false;
    }
}
