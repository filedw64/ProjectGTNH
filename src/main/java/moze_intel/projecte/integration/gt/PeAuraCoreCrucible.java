package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>The logic of role 53, the crucible area: one ME push, settled here and nowhere else.</b> The port
 * ({@link MTEHatchThaumcraftCruciblePort}) only holds the crucibles and the ghost patterns; this class is where a push is
 * read, boiled, committed and finally settled, so the whole order lives in one place.
 *
 * <p><b>One pattern, one recipe, one craft.</b> The pushed pattern declares a product; that product selects the candidate
 * rows ({@link PeThaumcraftRecipes#pe$crucibleFor(ItemStack)}, compared by item and damage and never by stack size), and
 * the <b>first</b> row of that list whose catalyst is the table's first item and whose aspects the rest of the table can
 * boil is <em>the</em> craft ({@link #pe$select}). The recipe table is never walked to see what a pool might make, and the
 * table is never asked to run two rows: a crucible boils one recipe per craft, so a push settles one row or none.</p>
 *
 * <p><b>How the table is read.</b> Slot order is the pattern's own: the <b>first</b> item is what is dropped into the
 * crucible and comes back out (<em>投入物</em> - the catalyst, and it is consumed one at a time), and <b>every item behind
 * it</b> is an aspect source (<em>材料</em>) that melts into the pool. The pool is
 * {@link PeThaumcraftLink#pe$aspectsOf(ItemStack)} merged item by item through {@link PeAspectPool#merge}, and the seam has
 * already multiplied each item's aspects by its stack size, so nothing here multiplies a second time
 * ({@link PeAspectPool}). A row applies when {@link PeThaumcraftRecipes.CrucibleRow#catalystMatches(ItemStack)} accepts the
 * first item and {@link PeThaumcraftRecipes.CrucibleRow#atmosphereOk(Map)} is covered by that pool.</p>
 *
 * <p><b>What is left over is thrown away.</b> A crucible does not store what it did not boil: after the commit one item of
 * the catalyst is taken, <b>every material stack is dissolved whole</b> and any aspect the row did not need is gone - no
 * carry-over to the next craft and no refund. The quantity is written to {@link PEDiagnostics} on the way out, so a player
 * wondering where a stack of amber went has an answer that costs nothing when diagnostics are off.</p>
 *
 * <p><b>One push, one atomic decision.</b> The order is: the area, the crucible slot, the offered items, the pool, the row,
 * the ME output's answer for the product, the commit, the ingredients. <b>Every refusal happens before the first write</b>,
 * so a refused push consumes nothing and emits nothing. Once the commit has succeeded the answer is always {@code true}
 * ({@code PeAlchemyChambers.java:134-141}): a {@code false} there would have AE2 re-offer a press whose product was already
 * handed over. Nothing here throws - the entry point catches {@code Throwable} into {@link PEDiagnostics}.</p>
 */
public final class PeAuraCoreCrucible {

    /** The status token of an area whose crucible slot does not hold a crucible. */
    public static final String PE_NO_CRUCIBLE = "no crucible";
    /** The status token of a push whose first item is no candidate row's catalyst. */
    public static final String PE_CATALYST_MISMATCH = "catalyst mismatch";
    /** The status token of a push whose catalyst fits a row but whose materials do not boil enough aspects. */
    public static final String PE_ASPECTS_SHORT = "aspects short";
    /** The status token of a push whose declared product no crucible row makes. */
    public static final String PE_NO_RECIPE = "no recipe";
    /** The status token of a port whose areas are ready and whose last push was not refused. */
    public static final String PE_READY = "ready";

    private PeAuraCoreCrucible() {}

    // ---------------------------------------------------------------- the push

    /** <b>Settles one ME crafting push</b> and answers whether anything happened; {@code false} is "try me again". */
    public static boolean pe$craft(MTEHatchProjectEBase host, MTEHatchThaumcraftCruciblePort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        if (host == null || port == null || details == null || table == null || !port.functional()) return false;
        try {
            return pe$push(host, port, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.crucible.push", t);
            return false;
        }
    }

    /**
     * The body of one push. Everything up to the first {@code storePartial} only reads, so a {@code false} anywhere in here
     * leaves the crafting table and the ME output exactly as they were.
     */
    private static boolean pe$push(MTEHatchProjectEBase host, MTEHatchThaumcraftCruciblePort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        final int area = port.pe$areaOfPattern(details);
        if (area < 0) return false;
        // 1. 区头部那一格:没有坩埚就什么都不做(此时还没读过样板,更没动过任何东西)。
        if (!port.pe$hasCrucible(area)) {
            port.pe$refuse(PE_NO_CRUCIBLE, area);
            return false;
        }
        // 2. 投入物 = 桌面上与"样板第一个声明输入"按 item+damage 匹配的那一件（AE2 把声明输入铺进合成台时顺序不保证与
        //    玩家在样板里写的顺序一致），找不到才回落到桌面槽序的第一件。其余所有件都是源质来源。
        final ItemStack declaredOutput = pe$declaredOutput(details);
        if (declaredOutput == null) return false;
        final List<ItemStack> offered = pe$offered(table, true);
        if (offered.isEmpty()) return false;
        final int catalyst = pe$catalystIndex(offered, pe$firstDeclared(details));
        // 3. 源质池:pe$aspectsOf 已经乘过 stackSize,这里不再乘第二次。
        final Map<String, Integer> pool = pe$pool(offered, catalyst);
        // 4. 声明产物定位候选行,投入物与源质池决定是其中哪一行(第一条同时成立的;绝不跨配方,绝不并跑两条)。
        final List<PeThaumcraftRecipes.CrucibleRow> rows = PeThaumcraftRecipes.pe$crucibleFor(declaredOutput);
        if (rows.isEmpty()) {
            port.pe$refuse(PE_NO_RECIPE, area);
            return false;
        }
        final String[] why = new String[1];
        final PeThaumcraftRecipes.CrucibleRow row = pe$select(rows, offered.get(catalyst), pool, why);
        if (row == null) {
            port.pe$refuse(why[0] == null ? PE_NO_RECIPE : why[0], area);
            return false;
        }
        if (row.output == null || row.output.stackSize <= 0) return false;
        // 5. 先问 ME 输出(模拟),再提交;两次都要自己的副本,因为提交会把这个堆清零。
        //    27/28 行开着时交出去的是这两行四舍五入后的数量(见 MTEHatchProjectEBase#pe$spectralAmount)。
        final int amount = host.pe$spectralAmount(row.output, row.output.stackSize);
        if (!host.storePartial(pe$product(row.output, amount), true)) return false;
        if (!host.storePartial(pe$product(row.output, amount), false)) return false;
        // 6. 已提交:此后答案只能是 true。扣料本该必然成功(选行与扣料用的是同一份槽位内容),即便失败也只记诊断。
        if (!pe$takeIngredients(table, catalyst)) {
            PEDiagnostics.note("pe.thaumcraft.crucible.consume",
                new IllegalStateException("the crafting table emptied before the ingredients could be taken"));
        }
        pe$discard(pool, row);
        port.pe$clearRefusal();
        return true;
    }

    /**
     * <b>The one row this push runs, or {@code null}.</b> One pass over the candidate rows, in the table's registration
     * order: a row whose catalyst is {@code input} <em>and</em> whose aspects the pool covers wins, and the first such row
     * is the answer. Nothing else is scanned - a row of a different product is not in {@code rows} to begin with - and
     * nothing is written: this only reports which row would run.
     *
     * <p>{@code input} is handed in rather than taken as the table's first item: which of the table's stacks is the input is
     * {@link #pe$catalystIndex}'s question (the sample matching the pattern's first declared input), not a slot-order
     * assumption. {@code pool} is every other stack on the table, already melted.</p>
     *
     * <p>{@code why} receives the reason when no row wins: {@link #PE_CATALYST_MISMATCH} when not one candidate takes that
     * input, {@link #PE_ASPECTS_SHORT} when one does but the pool cannot boil what it asks for. That is the whole
     * difference between the two refusals a player can act on, and it is decided in the same pass rather than a second.</p>
     */
    private static PeThaumcraftRecipes.CrucibleRow pe$select(List<PeThaumcraftRecipes.CrucibleRow> rows,
        ItemStack input, Map<String, Integer> pool, String[] why) {
        if (rows == null || input == null) {
            if (why != null && why.length > 0) why[0] = PE_NO_RECIPE;
            return null;
        }
        boolean catalyst = false;
        for (int i = 0; i < rows.size(); i++) {
            final PeThaumcraftRecipes.CrucibleRow row = rows.get(i);
            if (row == null || row.output == null) continue;
            if (!row.catalystMatches(input)) continue;
            catalyst = true;
            if (row.atmosphereOk(pool)) return row;
        }
        if (why != null && why.length > 0) why[0] = catalyst ? PE_ASPECTS_SHORT : PE_CATALYST_MISMATCH;
        return null;
    }

    /**
     * The aspect pool the materials of one offer boil into: every item <b>except the catalyst</b> merged through
     * {@link PeAspectPool#merge} with {@link PeThaumcraftLink#pe$aspectsOf(ItemStack)} - which has already multiplied an
     * item's aspects by its stack size, so a stack of {@code k} contributes {@code k} times its own aspects and nothing here
     * multiplies again.
     *
     * <p>{@code catalyst} is the index {@link #pe$catalystIndex} answered, so "which stack is the input" is decided once and
     * the pool is every <em>other</em> stack - not "everything behind slot 0", which is only the same thing when AE2 happens
     * to lay the table out in the pattern's order.</p>
     */
    public static Map<String, Integer> pe$pool(List<ItemStack> offered, int catalyst) {
        final Map<String, Integer> pool = new LinkedHashMap<String, Integer>();
        if (offered == null) return pool;
        for (int i = 0; i < offered.size(); i++) {
            if (i == catalyst) continue;
            final ItemStack material = offered.get(i);
            if (material == null || material.stackSize <= 0) continue;
            PeAspectPool.merge(pool, PeThaumcraftLink.pe$aspectsOf(material));
        }
        return pool;
    }

    /**
     * The same pool for a list whose <b>first</b> entry is known to be the catalyst - the declaration order
     * {@link #pe$servable} reads, where index 0 <em>is</em> the pattern's first declared input by construction.
     */
    public static Map<String, Integer> pe$pool(List<ItemStack> offered) {
        return pe$pool(offered, 0);
    }

    /**
     * <b>Which stack on the table is the input.</b> The sample matching the pattern's first declared input by item and
     * damage wins, at whatever slot AE2 laid it down in; only when the table holds no such sample does this fall back to
     * slot order ({@code 0}), which is what the push always used to do. Never answers an index outside {@code offered}.
     */
    private static int pe$catalystIndex(List<ItemStack> offered, ItemStack declaredFirst) {
        if (offered == null || offered.isEmpty()) return 0;
        if (declaredFirst != null && declaredFirst.getItem() != null) {
            for (int i = 0; i < offered.size(); i++) {
                final ItemStack stack = offered.get(i);
                if (stack == null || stack.getItem() == null) continue;
                if (stack.getItem() == declaredFirst.getItem()
                    && stack.getItemDamage() == declaredFirst.getItemDamage()) {
                    return i;
                }
            }
        }
        return 0;
    }

    /** 样板里第一个声明的输入（副本）；没有就 {@code null}，于是 {@link #pe$catalystIndex} 回落到槽序第一件。 */
    private static ItemStack pe$firstDeclared(ICraftingPatternDetails details) {
        final List<ItemStack> declared = pe$declared(details);
        return declared.isEmpty() ? null : declared.get(0);
    }

    // ---------------------------------------------------------------- what the network may see

    /**
     * <b>Whether a pushed pattern is servable at all</b> - the read-only half of {@link #pe$push}, used by
     * {@link MTEHatchThaumcraftCruciblePort#provideCrafting} so that a pattern no row can ever settle is not announced. Two
     * facts and nothing else: the declared product has crucible rows, and the declared items satisfy one of them (first item
     * = catalyst, the rest = the pool). The ME output's room is deliberately not part of the answer - that changes every
     * second and is the push's business.
     */
    public static boolean pe$servable(ICraftingPatternDetails details) {
        if (details == null) return false;
        try {
            final ItemStack declaredOutput = pe$declaredOutput(details);
            if (declaredOutput == null) return false;
            final List<ItemStack> declared = pe$declared(details);
            if (declared.isEmpty()) return false;
            final List<PeThaumcraftRecipes.CrucibleRow> rows = PeThaumcraftRecipes.pe$crucibleFor(declaredOutput);
            if (rows.isEmpty()) return false;
            return pe$select(rows, declared.isEmpty() ? null : declared.get(0), pe$pool(declared), null) != null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.crucible.serve", t);
            return false;
        }
    }

    /**
     * <b>为什么这份样板不可服务</b>，一行字，给面板的状态行用（与 {@link #pe$servable} 判的是同一件事）：
     * {@code no recipe for <item> dmg=<n>} / {@code <item> dmg=<n> rows=<k> catalyst mismatch} /
     * {@code ... aspects short} / {@code ... no declared input}。会拼字符串，所以只在端口确认要记一条新跳过时才调。
     */
    public static String pe$unservableWhy(ICraftingPatternDetails details) {
        if (details == null) return "pattern unreadable";
        try {
            final ItemStack declaredOutput = pe$declaredOutput(details);
            if (declaredOutput == null) return "no declared product";
            final String product = PeThaumcraftRecipes.pe$nameOf(declaredOutput) + " dmg="
                + declaredOutput.getItemDamage();
            final List<PeThaumcraftRecipes.CrucibleRow> rows = PeThaumcraftRecipes.pe$crucibleFor(declaredOutput);
            if (rows.isEmpty()) return "no recipe for " + product;
            final List<ItemStack> declared = pe$declared(details);
            if (declared.isEmpty()) return product + " rows=" + rows.size() + " no declared input";
            final String[] why = new String[1];
            if (pe$select(rows, declared.get(0), pe$pool(declared), why) != null) return null;
            return product + " rows=" + rows.size() + " " + (why[0] == null ? PE_NO_RECIPE : why[0]);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.crucible.why", t);
            return null;
        }
    }

    /**
     * The one product a pushed pattern declares, or {@code null} when it declares none. Read off
     * {@code ICraftingPatternDetails#getOutputs()} the way {@code PeAlchemyChambers.pe$alchemyOnly} reads a pattern's
     * products - the first non-empty stack, as its own copy.
     */
    private static ItemStack pe$declaredOutput(ICraftingPatternDetails details) {
        final IAEItemStack[] outputs = details.getOutputs();
        if (outputs == null) return null;
        for (int i = 0; i < outputs.length; i++) {
            final IAEItemStack output = outputs[i];
            if (output == null || output.getStackSize() <= 0L) continue;
            final ItemStack stack = output.getItemStack();
            if (stack == null || stack.stackSize <= 0) continue;
            return stack.copy();
        }
        return null;
    }

    /**
     * The items a pattern declares, in its own index order and without the empty cells - the bag a push would find in the
     * crafting table AE2 fills from exactly these inputs, and the order that makes the first one the catalyst. Copied,
     * because a pattern is nobody's to write (the same shape as {@code PeViolentMoon.pe$declared}).
     */
    private static List<ItemStack> pe$declared(ICraftingPatternDetails details) {
        final List<ItemStack> declared = new ArrayList<ItemStack>();
        final IAEItemStack[] inputs = details.getInputs();
        if (inputs == null) return declared;
        for (int i = 0; i < inputs.length; i++) {
            final IAEItemStack input = inputs[i];
            if (input == null || input.getStackSize() <= 0L) continue;
            final ItemStack stack = input.getItemStack();
            if (stack == null || stack.stackSize <= 0) continue;
            declared.add(stack.copy());
        }
        return declared;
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

    /**
     * <b>Takes the ingredients after the commit</b>: one item of the catalyst and <b>every material stack whole</b> - a
     * crucible dissolves what it is given, so a stack of eight amber is eight amber gone, not one. Answers {@code false}
     * when the table no longer holds the catalyst, which the caller only reports: by then the product has been handed over
     * and the answer to AE2 can no longer be {@code false}.
     *
     * <p>{@code catalyst} is the same index {@link #pe$catalystIndex} answered before the commit, read again on the live
     * stacks: the table is not written between the two reads, so it still names the same sample.</p>
     */
    private static boolean pe$takeIngredients(InventoryCrafting table, int catalyst) {
        if (table == null) return false;
        final List<ItemStack> live = pe$offered(table, false);
        if (live.isEmpty() || catalyst < 0 || catalyst >= live.size()) return false;
        final ItemStack input = live.get(catalyst);
        if (input == null || input.stackSize <= 0) return false;
        input.stackSize--;
        for (int i = 0; i < live.size(); i++) {
            if (i == catalyst) continue;
            final ItemStack material = live.get(i);
            if (material != null) material.stackSize = 0;
        }
        pe$prune(table);
        table.markDirty();
        return true;
    }

    /**
     * <b>Writes down what the crucible threw away</b>: the pool minus what the row asked for, which is dissolved with the
     * materials and never carried over or refunded. One diagnostic line, silent while diagnostics are off, and one that
     * says nothing when nothing was left over.
     */
    private static void pe$discard(Map<String, Integer> pool, PeThaumcraftRecipes.CrucibleRow row) {
        if (pool == null || pool.isEmpty() || row == null) return;
        final Map<String, Integer> left = PeAspectPool.scaled(pool, 1);
        PeAspectPool.take(left, row.aspects);
        final StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> entry : left.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            if (entry.getValue().intValue() <= 0) continue;
            if (text.length() > 0) text.append(' ');
            text.append(entry.getKey()).append(' ').append(entry.getValue().intValue());
        }
        if (text.length() == 0) return;
        PEDiagnostics.note("pe.thaumcraft.crucible.discard",
            new IllegalStateException("aspects dissolved and dropped: " + text));
    }

    /** Clears the table's slots that reached zero, so an emptied stack is never restored as a ghost. */
    private static void pe$prune(InventoryCrafting table) {
        final int size = table.getSizeInventory();
        for (int i = 0; i < size; i++) {
            final ItemStack stack = table.getStackInSlot(i);
            if (stack != null && stack.stackSize <= 0) table.setInventorySlotContents(i, null);
        }
    }

    /** One application's product: the row's own output stack, as its own copy, offered at the amount the emit carries. */
    private static ItemStack pe$product(ItemStack output, int amount) {
        if (output == null) return null;
        final ItemStack product = output.copy();
        product.stackSize = amount;
        return product;
    }

    // ---------------------------------------------------------------- the status line

    /**
     * The line the block mirrors to its client: <b>which of the five blocking reasons stops this port right now</b>, or
     * {@link #PE_READY} when none does. At most one line, and it never answers {@code null}.
     *
     * <p><b>Where the answer comes from.</b> The crucible slots are read here - one slot per area and cheap - and the last
     * push's refusal, recorded by the port ({@link MTEHatchThaumcraftCruciblePort#pe$refusalWhy()}), supplies the rest
     * ({@link #PE_CATALYST_MISMATCH}, {@link #PE_ASPECTS_SHORT}, {@link #PE_NO_RECIPE}). Nothing here parses a pattern or
     * walks the recipe table: a status line rebuilt once a second must not cost what a craft costs.</p>
     */
    public static String pe$status(MTEHatchThaumcraftCruciblePort port, MTEHatchProjectEBase host) {
        if (port == null || host == null) return "";
        try {
            final int areas = port.pe$areaCount();
            for (int area = 0; area < areas; area++) {
                if (!port.pe$hasCrucible(area)) return PE_NO_CRUCIBLE;
            }
            final String refused = port.pe$refusalWhy();
            final String base = refused == null ? PE_READY : refused;
            // 同弧那族：最后追加"最近一份被跳过的样板"的理由，面板不用翻日志就能看见是哪一格。
            final String skip = port.pe$lastSkip();
            return skip == null ? base : base + " | skip: " + skip;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.crucible.status", t);
            return "";
        }
    }
}
