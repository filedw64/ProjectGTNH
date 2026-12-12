package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>The logic of rows 47 and 48, the two alchemy chambers: one ME push, settled here and nowhere else.</b> The port
 * ({@link MTEHatchAlchemyPatternPort}) only holds ghost patterns and the block only hands this class the push, so the
 * tables, the 66% bill, the two areas of the celestial chamber and the atomicity rule can each be read in one place.
 *
 * <p><b>What a chamber converts.</b> Both read the mana pool's own infusion rows: {@link PeBotaniaRecipes#pe$manaInfusion()}
 * in the first (only) area, and {@link PeBotaniaRecipes#pe$manaAlchemy()} in the celestial chamber's second area. Neither
 * list carries a conjuration row - {@code pe$manaInfusion()} drops them by design and {@code pe$manaAlchemy()} refuses
 * every {@code isConjuration()} recipe - so a conjuration catalyst craft can never be pushed into either chamber.</p>
 *
 * <p><b>Which area a celestial push runs.</b> By the pushed pattern's own output: when one of the pattern's outputs is the
 * product of an alchemy row and of <em>no</em> plain infusion row, the alchemy area is asked first, and in every other case
 * - a conversion-only product, a product both tables know, a product neither knows - the conversion area is asked first.
 * If the first area has no row that the pushed stacks satisfy, the other area is asked inside the same push. The bill is
 * still one application and the write order below is unchanged, so the fallback cannot produce two products.</p>
 *
 * <p><b>The bill.</b> Row 47 pays {@value #PE_MANA_PERCENT}% of the recipe's own mana per application, taken from the bound
 * pool: {@code cost = recipe.mana * 66 / 100} in integer arithmetic. Row 48 is free by spec and <b>never looks at the
 * pool</b> - every statement here that names {@code MTEHatchProjectEBase#pe$boundPool()} or a {@link PeBotaniaLink} mana
 * method sits behind the {@code pays} flag of {@link #pe$apply}, which is the paying row alone.</p>
 *
 * <p><b>One push, one atomic decision.</b> The order is: the area order, the first row the pushed stacks satisfy, the bill,
 * whether the pool can pay it, the ME output's answer for the product, the commit, the ingredients, and only then the mana.
 * <b>Every refusal happens before the first write</b>, so a refused push consumes nothing, emits nothing and charges
 * nothing. Nothing here throws: the entry point catches {@code Throwable} into {@link PEDiagnostics}, because neither the
 * block's tick nor AE2's push may be broken by a recipe table or a tile built by another feature phase.</p>
 */
public final class PeAlchemyChambers {

    /**
     * <b>The discount of the red matter chamber:</b> one application costs {@code recipe.mana * 66 / 100}, the integer
     * expression the spec states (truncating, never rounding up). The celestial chamber pays nothing.
     */
    public static final int PE_MANA_PERCENT = 66;

    /** Area 0 of both chambers: the pool's plain infusion rows {@link PeBotaniaRecipes#pe$manaInfusion()}. */
    public static final int PE_AREA_CONVERSION = 0;

    /** Area 1 of the celestial chamber: the alchemy-catalyst rows {@link PeBotaniaRecipes#pe$manaAlchemy()}. */
    public static final int PE_AREA_ALCHEMY = 1;

    private PeAlchemyChambers() {}

    /** The English name of the recipe rows a chamber reads, for the port's description and the status line. */
    public static String pe$kindName(HatchRole role) {
        return role == HatchRole.SOLAR_TRANSMUTE_CELESTIAL ? "infusion + alchemy" : "infusion";
    }

    // ---------------------------------------------------------------- the price

    /** {@code recipeMana * 66 / 100}, in {@code long} so no recipe can overflow the product before the division. */
    public static int pe$manaFor(int recipeMana) {
        if (recipeMana <= 0) return 0;
        return (int) Math.min((long) Integer.MAX_VALUE, (long) recipeMana * (long) PE_MANA_PERCENT / 100L);
    }

    /**
     * The mana one application costs <b>on this chamber</b>: {@link #pe$manaFor(int)} on row 47 and {@code 0} on row 48.
     * The role, not the area count, is the whole question - the celestial chamber is free in both of its areas.
     */
    public static int pe$manaPerApplication(HatchRole role, int recipeMana) {
        if (role != HatchRole.SAGE_ALCHEMY_RED) return 0;
        return pe$manaFor(recipeMana);
    }

    // ---------------------------------------------------------------- the push

    /** <b>Settles one ME crafting push</b> and answers whether anything happened; {@code false} is "try me again". */
    public static boolean pe$craft(MTEHatchProjectEBase host, MTEHatchAlchemyPatternPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        if (host == null || port == null || details == null || table == null || !port.functional()) return false;
        try {
            return pe$push(host, port, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.alchemy.push", t);
            return false;
        }
    }

    /**
     * The body of one push. Everything up to the first {@code storePartial} only reads, so a {@code false} anywhere in here
     * leaves the crafting table, the ME output and the bound pool exactly as they were.
     */
    private static boolean pe$push(MTEHatchProjectEBase host, MTEHatchAlchemyPatternPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        final List<ItemStack> offered = pe$offered(table, true);
        if (offered.isEmpty()) return false;
        final int[] order = pe$areaOrder(port, details);
        for (int i = 0; i < order.length; i++) {
            final PeBotaniaRecipes.PatternRecipe recipe = pe$find(pe$rows(order[i]), offered);
            if (recipe == null) continue;
            return pe$apply(host, port, recipe, table);
        }
        return false;
    }

    /**
     * <b>One application against one row:</b> price it, refuse while the pool cannot pay, ask the ME output, commit,
     * consume, and only then take the mana. Every step before the commit is read only, and <b>after it the answer is
     * always {@code true}</b>: AE2 reads {@code false} as "nothing was crafted" and re-offers the press, which would turn a
     * committed product into two.
     */
    private static boolean pe$apply(MTEHatchProjectEBase host, MTEHatchAlchemyPatternPort port,
        PeBotaniaRecipes.PatternRecipe recipe, InventoryCrafting table) {
        final ItemStack output = recipe.output;
        if (output == null || output.stackSize <= 0) return false;
        // The paying row and the free one differ here and nowhere else.
        final boolean pays = port.pe$role() == HatchRole.SAGE_ALCHEMY_RED;
        final int cost = pays ? pe$manaPerApplication(port.pe$role(), recipe.mana) : 0;
        Object pool = null;
        if (cost > 0) {
            pool = host.pe$boundPool();
            // 付不起就拒绝：此时料、产物、魔力都还没动过。
            if (PeBotaniaLink.pe$poolMana(pool) < cost) return false;
        }
        // 先问 ME 输出（模拟），再提交；两次都要自己的副本，因为提交会把这个堆清零。
        // 27/28 行开着时交出去的是这两行四舍五入后的数量（见 MTEHatchProjectEBase#pe$spectralAmount），两行都关时原样；
        // 两次问的都是同一个数，否则模拟检查的容量与真正交出去的那堆不是一回事。
        final int amount = host.pe$spectralAmount(output, output.stackSize);
        if (!host.storePartial(pe$product(output, amount), true)) return false;
        if (!host.storePartial(pe$product(output, amount), false)) return false;
        // 提交成功了才扣料；匹配与扣料用的是同一份槽位内容，所以这一次扣料本该必然成功。但即便它失败，答案也不能再是
        // false：产物已经交出去，false 会让 AE2 把它当成"什么都没发生"而重新派发同一份推入。
        final List<ItemStack> live = pe$offered(table, false);
        if (!recipe.consume(live)) {
            PEDiagnostics.note("pe.alchemy.consume",
                new IllegalStateException("recipe.consume refused after the emit was committed"));
            return true;
        }
        pe$prune(table);
        table.markDirty();
        if (cost > 0) PeBotaniaLink.pe$takeMana(pool, cost);
        return true;
    }

    /** One application's product: the recipe's own output stack, as its own copy (the commit zeroes what it accepts). */
    private static ItemStack pe$product(ItemStack output) {
        return output == null ? null : output.copy();
    }

    /** The same copy, offered with the amount roles 27/28 round the product to; the recipe's own stack is not read. */
    private static ItemStack pe$product(ItemStack output, int amount) {
        final ItemStack product = pe$product(output);
        if (product != null) product.stackSize = amount;
        return product;
    }

    // ---------------------------------------------------------------- the areas

    /**
     * The areas this push tries, in order. One area is one answer; two areas are ordered by {@link #pe$alchemyOnly} - the
     * alchemy area first only when the pushed pattern's product is one no plain infusion row makes.
     */
    public static int[] pe$areaOrder(MTEHatchAlchemyPatternPort port, ICraftingPatternDetails details) {
        if (port == null || port.pe$areaCount() <= 1) return new int[] { PE_AREA_CONVERSION };
        return pe$alchemyOnly(details) ? new int[] { PE_AREA_ALCHEMY, PE_AREA_CONVERSION }
            : new int[] { PE_AREA_CONVERSION, PE_AREA_ALCHEMY };
    }

    /**
     * Whether the pushed pattern makes <b>an alchemy product and no plain infusion product</b> - the one answer that puts
     * the celestial chamber's alchemy area first. A pattern whose outputs are unknown, empty, or produce anything a plain
     * infusion row also makes answers {@code false}, which is the conversion-first rule the spec asks for in the ambiguous
     * case.
     */
    public static boolean pe$alchemyOnly(ICraftingPatternDetails details) {
        if (details == null) return false;
        try {
            final IAEItemStack[] outputs = details.getOutputs();
            if (outputs == null || outputs.length <= 0) return false;
            boolean seen = false;
            boolean conversion = false;
            boolean alchemy = false;
            for (int i = 0; i < outputs.length; i++) {
                final IAEItemStack entry = outputs[i];
                final ItemStack stack = entry == null ? null : entry.getItemStack();
                if (stack == null) continue;
                seen = true;
                if (pe$makes(PeBotaniaRecipes.pe$manaInfusion(), stack)) conversion = true;
                if (pe$makes(PeBotaniaRecipes.pe$manaAlchemy(), stack)) alchemy = true;
            }
            return seen && alchemy && !conversion;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.alchemy.pattern", t);
            return false;
        }
    }

    /** Whether any row of that table makes that stack, by item and metadata - the comparison the seam's matcher uses. */
    private static boolean pe$makes(List<PeBotaniaRecipes.PatternRecipe> rows, ItemStack stack) {
        if (rows == null || stack == null) return false;
        for (int i = 0; i < rows.size(); i++) {
            final PeBotaniaRecipes.PatternRecipe row = rows.get(i);
            if (row == null || row.output == null) continue;
            if (row.output.getItem() == stack.getItem() && row.output.getItemDamage() == stack.getItemDamage()) {
                return true;
            }
        }
        return false;
    }

    /** The recipe table of one area: the plain infusion rows in area 0, the alchemy rows in area 1. */
    public static List<PeBotaniaRecipes.PatternRecipe> pe$rows(int area) {
        final List<PeBotaniaRecipes.PatternRecipe> rows = area == PE_AREA_ALCHEMY
            ? PeBotaniaRecipes.pe$manaAlchemy() : PeBotaniaRecipes.pe$manaInfusion();
        return rows == null ? Collections.<PeBotaniaRecipes.PatternRecipe>emptyList() : rows;
    }

    /**
     * The first row of that table the pushed stacks satisfy, in the table's registration order - the order the pool
     * itself resolves an infusion in - or {@code null} when none does. Matching is the row's own
     * ({@link PeBotaniaRecipes.PatternRecipe#matches(List)}) and writes nothing.
     */
    private static PeBotaniaRecipes.PatternRecipe pe$find(List<PeBotaniaRecipes.PatternRecipe> rows,
        List<ItemStack> offered) {
        if (rows == null || offered == null || offered.isEmpty()) return null;
        for (int i = 0; i < rows.size(); i++) {
            final PeBotaniaRecipes.PatternRecipe recipe = rows.get(i);
            if (recipe == null) continue;
            if (recipe.matches(offered)) return recipe;
        }
        return null;
    }

    // ---------------------------------------------------------------- the crafting table

    /** The stacks the table offers: the table's own objects when {@code copy} is false, copies when it is true. */
    private static List<ItemStack> pe$offered(InventoryCrafting table, boolean copy) {
        final List<ItemStack> offered = new ArrayList<ItemStack>();
        if (table == null) return offered;
        final int size = table.getSizeInventory();
        for (int i = 0; i < size; i++) {
            final ItemStack stack = table.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0) continue;
            offered.add(copy ? stack.copy() : stack);
        }
        return offered;
    }

    /** Clears the table's slots that reached zero, so an emptied stack is never restored as a ghost. */
    private static void pe$prune(InventoryCrafting table) {
        final int size = table.getSizeInventory();
        for (int i = 0; i < size; i++) {
            final ItemStack stack = table.getStackInSlot(i);
            if (stack != null && stack.stackSize <= 0) table.setInventorySlotContents(i, null);
        }
    }

    // ---------------------------------------------------------------- the status line

    /**
     * The line the block mirrors to its client for the panel - <b>which recipe kind the chamber reads and whether the bound
     * pool can pay</b> - or an empty string while the role is off (the block passes that case itself). Rebuilt once a
     * second by the block, which posts a description packet only when the line changed.
     */
    public static String pe$statusText(MTEHatchAlchemyPatternPort port, MTEHatchProjectEBase host) {
        if (port == null || host == null) return "";
        try {
            if (port.pe$role() != HatchRole.SAGE_ALCHEMY_RED) {
                return "pe.gt.hatch.status.alchemy.free";
            }
            final int cheapest = pe$cheapest(PeBotaniaRecipes.pe$manaInfusion());
            final int mana = PeBotaniaLink.pe$poolMana(host.pe$boundPool());
            // The line travels as a key plus arguments; PEGTHatchClient#pe$status picks the player's words for it.
            return (mana < cheapest ? "pe.gt.hatch.status.alchemy.short" : "pe.gt.hatch.status.alchemy.cost") + "|" + mana
                + "|" + cheapest;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.alchemy.status", t);
            return "";
        }
    }

    /** The cheapest application the table offers - the smallest {@link #pe$manaFor(int)} over its rows, {@code 0} if empty. */
    private static int pe$cheapest(List<PeBotaniaRecipes.PatternRecipe> rows) {
        if (rows == null || rows.isEmpty()) return 0;
        int cheapest = Integer.MAX_VALUE;
        for (int i = 0; i < rows.size(); i++) {
            final PeBotaniaRecipes.PatternRecipe row = rows.get(i);
            if (row == null || row.output == null) continue;
            cheapest = Math.min(cheapest, pe$manaFor(row.mana));
        }
        return cheapest == Integer.MAX_VALUE ? 0 : Math.max(0, cheapest);
    }
}
