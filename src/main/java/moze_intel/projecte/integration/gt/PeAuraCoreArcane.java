package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>The logic of role 52, the arcane workbench area: one ME push, settled here and nowhere else.</b> The port
 * ({@link MTEHatchThaumcraftArcanePort}) only holds the workbench, the power item and the ghost patterns; this class is
 * where a push is priced, checked, committed and finally paid, so the whole order lives in one place.
 *
 * <p><b>What makes a craft possible.</b> The pushed pattern declares a product and a bag of ingredients
 * ({@link #pe$declared(ICraftingPatternDetails)}); the product selects the candidate rows
 * ({@link PeThaumcraftRecipes#pe$arcaneFor(ItemStack)}, compared by item and damage and never by stack size), and the first
 * row the crafting table's own contents satisfy is the craft ({@link PeThaumcraftRecipes.ArcaneRow#matches(List)}, which
 * counts <em>items</em> and refuses a leftover). Nothing else is ever considered: a push of an item no row of that product
 * takes is refused, and the recipe table is never walked to see what else could be made.</p>
 *
 * <p><b>Vis.</b> The row carries a per-aspect cost ({@link PeThaumcraftRecipes.ArcaneRow#cost}, never the {@code vis} total,
 * because 100 aer never pays 50 terra). A wand tier pays it out of the wand in the area's power slot:
 * {@link PeThaumcraftLink#pe$wandCanPay(ItemStack, Map)} decides <b>before</b> anything is written and answers
 * {@code false} for a cost it cannot cover, so a refused push takes no vis at all; the payment itself is the last write of
 * the craft. A node tier ({@link MTEHatchProjectEBase#pe$arcaneUsesNode()}, the pan-galactic hatch) treats vis as
 * infinite: the jarred node has to be in the slot, and then nothing is checked and nothing is paid.</p>
 *
 * <p><b>One push, one atomic decision.</b> The order is: the area, the two header slots, the offered items, the row, the
 * vis, the ME output's answer for the product, the commit, the ingredients, and only then the vis. <b>Every refusal happens
 * before the first write</b>, so a refused push consumes nothing, emits nothing and charges nothing. Once the commit has
 * succeeded the answer is always {@code true} - AE2 reads {@code false} as "nothing was crafted" and re-offers the press,
 * which would turn one committed product into two ({@code PeAlchemyChambers.java:134-141}). Nothing here throws: the entry
 * point catches {@code Throwable} into {@link PEDiagnostics}, because neither the block's tick nor AE2's push may be broken
 * by a recipe table built by another mod.</p>
 */
public final class PeAuraCoreArcane {

    /** The status token of an area whose workbench slot does not hold an arcane workbench. */
    public static final String PE_NO_WORKBENCH = "no workbench";
    /** The status token of an area whose power slot is empty <b>on a wand tier</b>: no wand. */
    public static final String PE_NO_WAND = "no wand";
    /** The status token of an area whose power slot is empty <b>on a node tier</b>: no jarred node. */
    public static final String PE_NO_NODE = "no node";
    /** The prefix of the status token of a wand that cannot cover the row's cost; the shortfall is appended. */
    public static final String PE_VIS_SHORT = "vis short";
    /** The status token of a push whose declared product has no arcane row, or whose ingredients match none of them. */
    public static final String PE_NO_RECIPE = "no recipe";
    /** The status token of a port whose areas are ready and whose last push was not refused. */
    public static final String PE_READY = "ready";

    /** 已经为哪个产物记过"没有一条行匹配"，诊断只记一次：{@code provideCrafting} 每次被网络问到都会跑。 */
    private static final Set<String> PE_UNMATCHED_NOTED = new HashSet<String>();
    /** 这份记忆的上限：产物再多也不会长过它，诊断本身不该变成内存问题。 */
    private static final int PE_UNMATCHED_NOTES_MAX = 64;

    private PeAuraCoreArcane() {}

    // ---------------------------------------------------------------- the push

    /** <b>Settles one ME crafting push</b> and answers whether anything happened; {@code false} is "try me again". */
    public static boolean pe$craft(MTEHatchProjectEBase host, MTEHatchThaumcraftArcanePort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        if (host == null || port == null || details == null || table == null || !port.functional()) return false;
        try {
            return pe$push(host, port, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.arcane.push", t);
            return false;
        }
    }

    /**
     * The body of one push. Everything up to the first {@code storePartial} only reads, so a {@code false} anywhere in here
     * leaves the crafting table, the ME output and the wand exactly as they were.
     */
    private static boolean pe$push(MTEHatchProjectEBase host, MTEHatchThaumcraftArcanePort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        final int area = port.pe$areaOfPattern(details);
        if (area < 0) return false;
        // 1. 头部两格:工作台与大功率件。缺一个就什么都不做(此时还没读过样板,更没动过任何东西)。
        if (!port.pe$hasWorkbench(area)) {
            port.pe$refuse(PE_NO_WORKBENCH, area);
            return false;
        }
        if (!port.pe$hasPower(area)) {
            // 动力件的说法跟档位走：节点档说 no node，法杖档说 no wand。同一个槽两种档，只留一种说法就是在说谎。
            port.pe$refuse(port.pe$usesNode() ? PE_NO_NODE : PE_NO_WAND, area);
            return false;
        }
        final ItemStack power = port.pe$slot(port.pe$wandSlotOf(area));
        final boolean node = port.pe$usesNode();
        // 2. 声明的产物定位候选行,桌面上真正摆着的物品决定是哪一行。
        final ItemStack declaredOutput = pe$declaredOutput(details);
        if (declaredOutput == null) return false;
        final List<ItemStack> offered = pe$offered(table, true);
        if (offered.isEmpty()) return false;
        final PeThaumcraftRecipes.ArcaneRow row = pe$find(PeThaumcraftRecipes.pe$arcaneFor(declaredOutput),
            declaredOutput, offered);
        if (row == null) {
            port.pe$refuse(PE_NO_RECIPE, area);
            return false;
        }
        if (row.output == null || row.output.stackSize <= 0) return false;
        // 3. vis:非天界档先问价(只读),天界档视作无限。
        final Map<String, Integer> cost = row.cost;
        if (!node && !PeThaumcraftLink.pe$wandCanPay(power, cost)) {
            port.pe$refuse(PE_VIS_SHORT + " " + pe$visShort(power, cost), area);
            return false;
        }
        // 4. 先问 ME 输出(模拟),再提交;两次都要自己的副本,因为提交会把这个堆清零。
        //    27/28 行开着时交出去的是这两行四舍五入后的数量(见 MTEHatchProjectEBase#pe$spectralAmount)。
        final int amount = host.pe$spectralAmount(row.output, row.output.stackSize);
        if (!host.storePartial(pe$product(row.output, amount), true)) return false;
        if (!host.storePartial(pe$product(row.output, amount), false)) return false;
        // 5. 已提交:此后答案只能是 true。扣料本该必然成功(匹配与扣料用的是同一份槽位内容),即便失败也不能答 false。
        final List<ItemStack> live = pe$offered(table, false);
        if (!row.consume(live)) {
            PEDiagnostics.note("pe.thaumcraft.arcane.consume",
                new IllegalStateException("ArcaneRow.consume refused after the emit was committed"));
            return true;
        }
        pe$prune(table);
        table.markDirty();
        // 6. 最后才扣 vis,而且只在提交之后;付不起已在第 3 步拒绝,这里不可能失败。
        if (!node && !PeThaumcraftLink.pe$wandPay(power, cost)) {
            PEDiagnostics.note("pe.thaumcraft.arcane.pay",
                new IllegalStateException("the wand refused a cost it accepted one line earlier"));
        }
        port.pe$clearRefusal();
        return true;
    }

    // ---------------------------------------------------------------- what the network may see

    /**
     * <b>Whether a pushed pattern is servable at all</b> - the read-only half of {@link #pe$push}, used by
     * {@link MTEHatchThaumcraftArcanePort#provideCrafting} so that a pattern no row can ever settle is not announced. Two
     * facts and nothing else: the declared product has arcane rows, and the declared ingredients satisfy one of them whose
     * own product is that declared one. Ingredients in the network, wand vis and the ME output's room are deliberately not
     * part of the answer - they change every second and are the push's business.
     */
    public static boolean pe$servable(ICraftingPatternDetails details) {
        if (details == null) return false;
        try {
            final ItemStack declaredOutput = pe$declaredOutput(details);
            if (declaredOutput == null) return false;
            final List<ItemStack> declared = pe$declared(details);
            if (declared.isEmpty()) return false;
            final List<PeThaumcraftRecipes.ArcaneRow> rows = PeThaumcraftRecipes.pe$arcaneFor(declaredOutput);
            if (pe$find(rows, declaredOutput, declared) != null) return true;
            // 有候选行却一条都匹配不上：这正是"这份样板永远不可计划"的形状，记一行指出是哪一格（同一产物只记一次）。
            if (!rows.isEmpty()) pe$noteUnmatched(declaredOutput, rows, declared);
            return false;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.arcane.serve", t);
            return false;
        }
    }

    /**
     * <b>为什么这份样板不可服务</b>，一行字，给面板的状态行用——{@code provideCrafting} 跳过一个样板时把这句话记进端口的
     * {@code pe$lastSkip}，玩家在角色面板上就能看见是哪一格，不用翻日志。答案三种，与 {@link #pe$servable} 判的是同一件事：
     * <ul>
     * <li>产物在配方表里没有行：{@code no recipe for <item> dmg=<n>}；</li>
     * <li>有行但声明输入对不上：{@code <item> dmg=<n> rows=<k> firstUnmatched=<第一条没人满足的原料>}；</li>
     * <li>样板本身读不出来：{@code no declared product} / {@code <item> dmg=<n> rows=<k> no declared input}。</li>
     * </ul>
     *
     * <p><b>会拼字符串，所以只在新跳过时才调</b>（端口先用指纹去重问过）：{@code provideCrafting} 每次被网络问到都会跑，
     * 热路径上不许有第二次拼装。可服务时答 {@code null}（那种情况本来也不会有人问）。</p>
     */
    public static String pe$unservableWhy(ICraftingPatternDetails details) {
        if (details == null) return "pattern unreadable";
        try {
            final ItemStack declaredOutput = pe$declaredOutput(details);
            if (declaredOutput == null) return "no declared product";
            final String product = PeThaumcraftRecipes.pe$nameOf(declaredOutput) + " dmg="
                + declaredOutput.getItemDamage();
            final List<PeThaumcraftRecipes.ArcaneRow> rows = PeThaumcraftRecipes.pe$arcaneFor(declaredOutput);
            if (rows.isEmpty()) return "no recipe for " + product;
            final List<ItemStack> declared = pe$declared(details);
            if (declared.isEmpty()) return product + " rows=" + rows.size() + " no declared input";
            if (pe$find(rows, declaredOutput, declared) != null) return null;
            String firstUnmatched = null;
            for (int i = 0; i < rows.size() && firstUnmatched == null; i++) {
                final PeThaumcraftRecipes.ArcaneRow row = rows.get(i);
                if (row != null) firstUnmatched = row.pe$firstUnmatched(declared);
            }
            return product + " rows=" + rows.size() + " firstUnmatched="
                + (firstUnmatched == null ? "none" : firstUnmatched);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.arcane.why", t);
            return null;
        }
    }

    /**
     * <b>一条诊断线：这份样板的产物有候选行，却没有一条吃得下它声明的原料。</b>内容三件——声明产物（注册名 + 伤害值）、
     * 这个产物命中的候选行数、以及第一条候选行里第一条没有任何一件能满足的原料（注册名 + 要求的伤害值 + 是否通配）。
     * 最后那一项就是玩家要回去改的那一格：{@code firstUnmatched=minecraft:cauldron dmg=32767 wildcard} 说的正是
     * "这一格在配方里是通配方块，样板编码的伤害值对不上"。
     *
     * <p>同一产物只记一次，且这份记忆有上限（{@value #PE_UNMATCHED_NOTES_MAX}）：{@code provideCrafting} 每次被网络问到
     * 都会跑，一行一问答只会把要报告的事实埋掉。诊断关掉时 {@link PEDiagnostics#mark(String)} 自己就是静默的。</p>
     */
    private static void pe$noteUnmatched(ItemStack declaredOutput, List<PeThaumcraftRecipes.ArcaneRow> rows,
        List<ItemStack> declared) {
        final String product = PeThaumcraftRecipes.pe$nameOf(declaredOutput) + "#" + declaredOutput.getItemDamage();
        if (PE_UNMATCHED_NOTED.size() >= PE_UNMATCHED_NOTES_MAX || !PE_UNMATCHED_NOTED.add(product)) return;
        String firstUnmatched = null;
        for (int i = 0; i < rows.size() && firstUnmatched == null; i++) {
            final PeThaumcraftRecipes.ArcaneRow row = rows.get(i);
            if (row != null) firstUnmatched = row.pe$firstUnmatched(declared);
        }
        PEDiagnostics.mark(
            "thaumcraft arcane row unmatched: product=" + PeThaumcraftRecipes.pe$nameOf(declaredOutput) + " dmg="
                + declaredOutput.getItemDamage() + " rows=" + rows.size() + " firstUnmatched="
                + (firstUnmatched == null ? "none" : firstUnmatched));
    }

    /**
     * The first candidate row the offered items satisfy, in the table's registration order - the order the workbench
     * itself would resolve the grid in - or {@code null} when none does. The row's output is compared with the declared
     * product by item and damage as well: {@link PeThaumcraftRecipes#pe$arcaneFor(ItemStack)} already selected on that
     * pair, and a craft must never pay for a different product than the pattern promised.
     */
    private static PeThaumcraftRecipes.ArcaneRow pe$find(List<PeThaumcraftRecipes.ArcaneRow> rows,
        ItemStack declaredOutput, List<ItemStack> offered) {
        if (rows == null || declaredOutput == null || offered == null || offered.isEmpty()) return null;
        for (int i = 0; i < rows.size(); i++) {
            final PeThaumcraftRecipes.ArcaneRow row = rows.get(i);
            if (row == null || row.output == null) continue;
            if (row.output.getItem() != declaredOutput.getItem()) continue;
            if (row.output.getItemDamage() != declaredOutput.getItemDamage()) continue;
            if (row.matches(offered)) return row;
        }
        return null;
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
     * crafting table AE2 fills from exactly these inputs. Copied, because a row's match is allowed to read a count and a
     * pattern is nobody's to write (the same shape as {@code PeViolentMoon.pe$declared}).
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

    // ---------------------------------------------------------------- the vis shortfall

    /**
     * <b>How much vis the wand is short of the row's cost</b>, added up over the aspects it cannot cover: {@code 0} when it
     * can pay everything. This is the number the status line prints after {@link #PE_VIS_SHORT}, and it is read through
     * {@link PeThaumcraftLink#pe$wandVis(ItemStack, String)} - the seam's own view of one aspect of one wand - never by
     * touching the stack's NBT here.
     */
    public static int pe$visShort(ItemStack wand, Map<String, Integer> cost) {
        if (cost == null || cost.isEmpty()) return 0;
        long missing = 0L;
        for (Map.Entry<String, Integer> entry : cost.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int need = entry.getValue().intValue();
            if (need <= 0) continue;
            final int have = PeThaumcraftLink.pe$wandVis(wand, entry.getKey());
            if (have < need) missing += (long) need - (long) have;
        }
        return (int) Math.min((long) Integer.MAX_VALUE, missing);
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

    /** One application's product: the row's own output stack, as its own copy, offered at the amount the emit carries. */
    private static ItemStack pe$product(ItemStack output, int amount) {
        if (output == null) return null;
        final ItemStack product = output.copy();
        product.stackSize = amount;
        return product;
    }

    // ---------------------------------------------------------------- the status line

    /**
     * The line the block mirrors to its client: <b>which of the six blocking reasons stops this port right now</b>, or
     * {@link #PE_READY} when none does. At most one line, and it never answers {@code null}.
     *
     * <p><b>Where the answer comes from.</b> The header slots are read here - they are one slot per area and cheap - and
     * the last push's refusal, recorded by the port ({@link MTEHatchThaumcraftArcanePort#pe$refusalWhy()}), supplies the
     * rest ({@link #PE_VIS_SHORT} plus the shortfall, {@link #PE_NO_RECIPE}). Nothing here parses a pattern or walks the
     * recipe table: a status line rebuilt once a second must not cost what a craft costs.</p>
     *
     * <p><b>It reports progress, not the first gap.</b> One area with a workbench and four without used to answer
     * {@code no workbench} as if the port were empty; the line now says {@code areas 1/5 ready - 4x no workbench - 4x no
     * node}, so "one filled, four to go" is what the player reads. The power token follows the tier
     * ({@code no node} on a node tier, {@code no wand} on a wand tier) and a node tier never says "no wand".</p>
     */
    public static String pe$status(MTEHatchThaumcraftArcanePort port, MTEHatchProjectEBase host) {
        if (port == null || host == null) return "";
        try {
            final int areas = Math.max(1, port.pe$areaCount());
            int workbenches = 0;
            int powers = 0;
            for (int area = 0; area < areas; area++) {
                if (port.pe$hasWorkbench(area)) workbenches++;
                if (port.pe$hasPower(area)) powers++;
            }
            final String refused = port.pe$refusalWhy();
            final String progress = pe$progress(areas, workbenches, powers, port.pe$usesNode());
            final String base = progress != null ? (refused == null ? progress : progress + " | " + refused)
                : (refused == null ? PE_READY : refused);
            // 最后追加"最近一份被跳过的样板"的理由：状态行本来就每 20 tick 推到客户端，这一条因此不用新包、不用新键就上得了面板。
            final String skip = port.pe$lastSkip();
            return skip == null ? base : base + " | skip: " + skip;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.arcane.status", t);
            return "";
        }
    }

    /**
     * 就绪进度那半行，纯算术：{@code areas 1/5 ready - 4x no workbench - 4x no node}；<b>每个区都齐了才答
     * {@code null}</b>（调用方再去问端口记下的拒因，于是"全就绪+被拒"仍读作 {@code vis short 40}）。
     *
     * <p>一次答两件事：填好了几个区，还差几个工作台、几个动力件。就绪的区是"工作台与动力件同时到位"的那些，所以它
     * 永远不会大于两个计数里小的那个；动力件的说法按档位走（法杖档 {@link #PE_NO_WAND}、节点档 {@link #PE_NO_NODE}），
     * 节点档因此一个 "no wand" 都不会印。这里不碰任何 Minecraft 类型，所以三段（未填/填一半/全就绪）都能直接断言。</p>
     */
    public static String pe$progress(int areas, int workbenches, int powers, boolean nodeTier) {
        final int total = Math.max(1, areas);
        final int haveWorkbenches = Math.min(Math.max(0, workbenches), total);
        final int havePowers = Math.min(Math.max(0, powers), total);
        final int ready = Math.min(haveWorkbenches, havePowers);
        if (ready >= total) return null;
        final StringBuilder out = new StringBuilder("areas ").append(ready).append('/').append(total).append(" ready");
        if (haveWorkbenches < total) {
            out.append(" - ").append(total - haveWorkbenches).append("x ").append(PE_NO_WORKBENCH);
        }
        if (havePowers < total) {
            out.append(" - ").append(total - havePowers).append("x ").append(nodeTier ? PE_NO_NODE : PE_NO_WAND);
        }
        return out.toString();
    }
}
