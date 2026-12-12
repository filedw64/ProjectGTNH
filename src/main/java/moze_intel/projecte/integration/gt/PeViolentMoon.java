package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;

/**
 * <b>The logic of role 51, Vazkii's violent moon: one ME push, settled here and nowhere else.</b> The hatch
 * ({@link MTEHatchViolentMoonPort}) only holds things - machine items and one 3x9 ghost pattern area per machine - and
 * the block only hands this class the push; everything that decides <em>what happens</em> is in this file, so the tier
 * arithmetic, the recipe families, the price in mana and the atomicity rule can each be read in one place.
 *
 * <p><b>The four machine kinds select four different rule sets.</b> A petal apothecary reads
 * {@link PeBotaniaRecipes#pe$petals()}, an elven gateway {@code pe$elvenTrade()}, a runic altar {@code pe$runeAltar()},
 * and the terrasteel plate has no recipe table at all - its rule is {@link PeBotaniaRecipes#pe$terrasteelInputs()},
 * {@link PeBotaniaRecipes#pe$terrasteelOutput()} and {@link PeBotaniaRecipes#PE_TERRASTEEL_MANA}, the three mana resources
 * the plate consumes, the one it creates and the mana it burns ({@code TileTerraPlate}). All four arrive here as one
 * {@link Rule}: an output, a mana price per application, and an atomic "may I take one application out of these items".</p>
 *
 * <p><b>Parallelism is a power of N, computed in {@code long} and clamped before it touches a stack size:</b>
 * {@code N} for the dark matter hatch, {@code N*N} for the red matter one and {@code N^4} for the pan-galactic one, where
 * {@code N} is the summed stack size of the machine items the hatch holds, clamped to 64. The ceiling is
 * {@link #PE_PARALLEL_MAX} = {@code 64^4} = 16777216, and every multiplication saturates at it rather than wrapping, so
 * even a hand-edited inventory cannot turn a parallel count negative.</p>
 *
 * <p><b>One push, one atomic decision.</b> The order is: find the machine that owns the pushed pattern's own 3x9 area
 * (the machine slots are per family, so this is the only machine the player could have meant), pick that kind's rules,
 * find the rule the pushed stacks satisfy, count how many applications the pushed stacks allow, cut that count down to
 * what the bound mana pool can pay, ask the ME output whether it accepts the whole product, and only then commit, consume
 * the ingredients and pay. <b>Every refusal happens before the first write</b> - no machine, no rule for that machine, no
 * complete application in the pushed stacks, or a pool that cannot cover one application - so a refused push consumes
 * nothing, emits nothing and charges nothing.</p>
 *
 * <p><b>No Botania type is named here.</b> The recipe tables, the plate's three facts and the kind constants come from
 * {@link PeBotaniaRecipes}; the pool's mana is read through {@link PeBotaniaLink#pe$poolMana(Object)} and paid through
 * {@link PeBotaniaLink#pe$takeMana(Object, int)}. Both are seam methods on an {@code Object}, so no type of Botania appears
 * in any signature this class writes. Nothing here
 * throws: both entry points catch {@code Throwable} into {@link PEDiagnostics}, because a recipe table or a tile built by
 * another feature phase is not this class's to trust and neither the block's tick nor AE2's push may be broken by it.</p>
 */
public final class PeViolentMoon {

    /**
     * <b>{@code N}'s ceiling:</b> the summed stack size of the machine items is clamped to this before the tier's power is
     * taken, so {@code N} is always {@code 0..64} whatever a save file or a hopper put into the slots.
     */
    public static final int PE_MACHINE_COUNT_MAX = 64;

    /**
     * <b>The parallel ceiling:</b> {@code 64^4 = 16777216}, the most the strongest tier reaches at the largest possible
     * {@code N}. Every product below saturates at it, which is what keeps {@code long} arithmetic from wrapping.
     */
    public static final long PE_PARALLEL_MAX = 16777216L;

    /**
     * How many applications one push may ever take: the crafting table AE2 hands over holds nine slots of at most 64
     * items, so 576 items is the hard ceiling and 1024 is a bound no legal table can pass. It only caps the counting loop,
     * never a real batch.
     */
    public static final int PE_APPLICATION_ROUNDS_MAX = 1024;

    /**
     * <b>How many patterns one area's audit may parse per second</b> - the round-robin budget that makes a per-area
     * reason readable without turning the status line into a parse of every pattern of every area. A 27-slot area is
     * therefore swept in nine seconds ({@code 27 / 3}), and a hatch holding all four areas spends at most twelve parses
     * a second, which is less than the one pass {@code provideCrafting} already makes when a pattern changes. Nothing is
     * parsed at all for an area whose machine slot is empty or holds something this tier refuses: that reason needs no
     * pattern read ({@code MTEHatchViolentMoonPort#pe$auditArea}).
     */
    public static final int PE_AUDIT_PATTERNS_PER_SECOND = 3;

    /** The machine slots of the red matter tier: the only tier that pays mana out of the bound pool. */
    public static final int PE_RED_MATTER_SLOTS = 2;

    /*
     * <b>面板那一行的拒绝词表。</b>每条理由都是纯 ASCII、最多十二个字符、而且不含客户端折行用的 ", "，所以一条理由
     * 永远落在同一行里、也永远不会被折行截成省略号 —— 与角色 42 印在面板上的理由（PeBloodMagicLink#pe$refuse）同一个
     * 形状：短、英文、一眼就懂。理由与数字争的不是同一个位置：有理由时面板只说理由，理由消失后数字自己回来。
     */
    /** 这一区（或这仓）里没有本档能用的机器。 */
    public static final String PE_REFUSAL_NO_MACHINE = "no machine";
    /** 那一区的机器槽里放着的不是本档认的机器（别的方块，或本档不收的那台机器）。 */
    public static final String PE_REFUSAL_WRONG_KIND = "wrong kind";
    /** 这台机器的配方表里没有一行吃得下推来的料。 */
    public static final String PE_REFUSAL_NO_RECIPE = "no recipe";
    /** 推来的料凑不满一整份配方。 */
    public static final String PE_REFUSAL_NO_ITEMS = "needs items";
    /** 绑定的池子付不起一份配方的魔力。 */
    public static final String PE_REFUSAL_NO_MANA = "needs mana";
    /** ME 输出那一行不收这份产物。 */
    public static final String PE_REFUSAL_OUTPUT_FULL = "output full";
    /** 转发进来的样板声明的产物与本模块这条规则产出的不是同一样东西。 */
    public static final String PE_REFUSAL_WRONG_OUTPUT = "wrong output";
    /** 机器槽拒收了一台本档不运行的机器（理由的全文走聊天栏，见 MTEHatchViolentMoonPort#pe$refuseTier）。 */
    public static final String PE_REFUSAL_TIER = "tier refused";

    /** 一个机器槽都还没有机器时状态行的开头：宁可说"没有机器"，也不留一个空白行（面板会以为还没读到）。 */
    public static final String PE_STATUS_NO_MACHINE = "@pe.gt.hatch.status.violent_moon.no_machine@";
    /** 状态行里一区（一台机器自己的 3x9 样板区）的名字；{@code "area 2"} 就是机器下标 1。 */
    public static final String PE_STATUS_AREA = "area ";

    private PeViolentMoon() {}

    // ---------------------------------------------------------------- the tier arithmetic

    /**
     * <b>Applications one push is worth on this tier:</b> {@code N} with one machine slot, {@code N*N} with two,
     * {@code N^4} with four - {@code 64 / 4096 / 16777216} at {@code N = 64}. Saturating and clamped:
     * {@link #pe$square(long)} returns {@link #PE_PARALLEL_MAX} instead of overflowing, and the answer is bounded by it.
     * {@code 0} while the hatch holds no machine.
     */
    public static long pe$parallelFor(int machineSlots, int machineCount) {
        final long n = Math.max(0L, Math.min((long) machineCount, (long) PE_MACHINE_COUNT_MAX));
        if (n <= 0L) return 0L;
        final long parallel;
        if (machineSlots >= 4) {
            parallel = pe$square(pe$square(n));
        } else if (machineSlots >= PE_RED_MATTER_SLOTS) {
            parallel = pe$square(n);
        } else {
            parallel = n;
        }
        return Math.min(parallel, PE_PARALLEL_MAX);
    }

    /** {@code v * v} with saturation at {@link #PE_PARALLEL_MAX}: never a wrapped negative product. */
    private static long pe$square(long v) {
        if (v <= 0L) return 0L;
        return v > PE_PARALLEL_MAX / v ? PE_PARALLEL_MAX : v * v;
    }

    /**
     * <b>The mana one application costs on this tier:</b> the recipe's own price on the red matter hatch, and nothing on
     * either of the others. The dark matter hatch runs the petal apothecary alone, whose rows carry {@code 0} mana, so its
     * answer is the same number by construction; the pan-galactic hatch is free by spec, which is why the runic altar's
     * {@code getManaUsage()} and the plate's {@link PeBotaniaRecipes#PE_TERRASTEEL_MANA} - both only reachable there -
     * never appear in a bill.
     */
    public static int pe$manaPerApplication(int machineSlots, int recipeMana) {
        if (machineSlots != PE_RED_MATTER_SLOTS) return 0;
        return Math.max(0, recipeMana);
    }

    /** The mana a kind's own rule charges per application, before the tier's free/paid rule is applied. */
    public static int pe$baseMana(int kind) {
        switch (kind) {
            case PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY:
                return PeBotaniaRecipes.PE_ELVEN_OPEN_MANA;
            case PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE:
                return PeBotaniaRecipes.PE_TERRASTEEL_MANA;
            default:
                return 0;
        }
    }

    /**
     * <b>The English name of a machine kind, as an ASCII fragment.</b> One caller keeps it: the status line
     * {@link #pe$statusText} mirrors to the client, whose two rows are measured on Latin characters. The botanical English
     * name is wider than this one - {@code "Terrestrial Agglomeration Plate x64, area 4"} is 43 characters and 258px
     * against this name's 28 characters and 168px - so a translated name there would fold the line and cut the second row.
     * Everything a player reads uses {@link #pe$kindLabel}.
     */
    public static String pe$kindName(int kind) {
        switch (kind) {
            case PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY:
                return "Petal apothecary";
            case PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY:
                return "Elven gateway";
            case PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR:
                return "Runic altar";
            case PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE:
                return "Terrasteel plate";
            default:
                return "No machine";
        }
    }

    /**
     * <b>The name of a machine kind in the reader's own language</b> - the one a chat sentence prints, so a zh_CN player
     * reads 花药台 where {@link #pe$kindName} would print {@code "Petal apothecary"}. The key goes through
     * {@link StatCollector}, the helper the panes already translate with, and the ASCII name is the fallback for a side
     * whose language files carry no entry: a name is never allowed to reach a player as a bare key.
     */
    public static String pe$kindLabel(int kind) {
        final String key = pe$kindLabelKey(kind);
        return StatCollector.canTranslate(key) ? StatCollector.translateToLocal(key) : pe$kindName(kind);
    }

    /** The language key of one kind's name; {@link #pe$kindLabel} is the only reader, so a name is spelled once. */
    private static String pe$kindLabelKey(int kind) {
        switch (kind) {
            case PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY:
                return "pe.gt.violent_moon.machine.petal_apothecary";
            case PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY:
                return "pe.gt.violent_moon.machine.elven_gateway";
            case PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR:
                return "pe.gt.violent_moon.machine.rune_altar";
            case PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE:
                return "pe.gt.violent_moon.machine.terra_plate";
            default:
                return "pe.gt.violent_moon.machine.none";
        }
    }

    // ---------------------------------------------------------------- the push

    /**
     * <b>Settles one ME crafting push</b> and answers whether anything happened.
     *
     * <p>Called by {@link MTEHatchViolentMoonPort#pushPattern} with this block's own port, so the machine slots, the tier
     * and the role switch read here are the ones the push was offered to. {@code false} is "try me again": AE2 restores
     * the crafting table and keeps the task, so a refusal costs the network nothing. Nothing in here may reach the caller
     * as an exception - the port's own catch is the belt, this one is the braces.</p>
     *
     * <p><b>{@code details} is the pushed pattern, and it is what names the machine.</b> The crafting table only carries
     * the ingredients; without the pattern every push had to be run by "the first machine in slot order", so a
     * terrasteel pattern was refused for ever on a hatch whose first slot held an apothecary. {@code null} keeps the old
     * answer ({@link MTEHatchViolentMoonPort#pe$machineKindPresent}) for a caller that forwards a push without a
     * pattern.</p>
     */
    public static boolean pe$craft(MTEHatchProjectEBase host, MTEHatchViolentMoonPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        if (host == null || port == null || table == null || !port.functional()) return false;
        try {
            return pe$push(host, port, details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.violentmoon.push", t);
            return false;
        }
    }

    /**
     * The body of one push. Every step before the first {@code storePartial} only reads: the machine the pattern names,
     * the rule, the number of complete applications the pushed stacks allow and the number the pool can pay for. A
     * {@code false} anywhere up to that point leaves the crafting table, the ME output and the pool exactly as they were.
     */
    private static boolean pe$push(MTEHatchProjectEBase host, MTEHatchViolentMoonPort port,
        ICraftingPatternDetails details, InventoryCrafting table) {
        // 推的是哪份样板，就由它自己那台机器结算；样板不属于本仓（方块转发路径、或玩家刚把样板抽走）时才退回“先装满的那台”。
        // 每一次拒绝都留一条理由给面板（port.pe$refuse，与角色 42 的 binding.blocked 同一个用法）：这条路径上的每个
        // false 从此都是一句玩家看得见的话，而不是一个安静的 no-op。area 是这份样板自己那一区，-1 表示这一推与某一区
        // 无关（方块转发进来的样板、档位拒收的一台机器）。
        final int area = port.pe$areaOfPattern(details);
        final int kind = port.pe$machineKindForPattern(details);
        if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) {
            port.pe$refuse(PE_REFUSAL_NO_MACHINE, area);
            return false;
        }
        final List<ItemStack> offered = pe$offered(table, false);
        if (offered.isEmpty()) {
            port.pe$refuse(PE_REFUSAL_NO_ITEMS, area);
            return false;
        }
        final Rule rule = pe$ruleFor(kind, offered);
        if (rule == null || rule.output == null || rule.output.stackSize <= 0) {
            port.pe$refuse(PE_REFUSAL_NO_RECIPE, area);
            return false;
        }
        // <b>转发路径上的产物核对。</b>不是本仓自己收着的那份样板（方块把推转给每个端口、或玩家中途把样板抽走了）必须
        // 核对它声明的产物：它声明 X 而这条规则出 Y 时，AE2 会一直重推、这里一直重算，任务永远等不到货。本仓自己那份
        // 样板不在这里二次设卡 —— provideCrafting 只会报出 pe$canServe 放过的样板，产物核对在那一关已经做过一次。
        if (details != null && area < 0 && !pe$declares(details, rule.output)) {
            port.pe$refuse(PE_REFUSAL_WRONG_OUTPUT, -1);
            return false;
        }
        // N 只数这一族自己的机器：一台花药台挡在凝聚板前面，不会把并行度算成花药台的。
        final long parallel = pe$parallelFor(port.pe$machineSlots(), port.pe$machineCountOf(kind));
        if (parallel <= 0L) {
            port.pe$refuse(PE_REFUSAL_NO_MACHINE, area);
            return false;
        }
        // 料先数：一整份配方能凑出几回，最多到本档的 parallel。
        int applications = pe$capacity(rule, table, parallel);
        if (applications <= 0) {
            port.pe$refuse(PE_REFUSAL_NO_ITEMS, area);
            return false;
        }
        // 再按池子能付的回合数裁一次；一次都付不起就是拒绝，什么都不写。
        final int perApplication = pe$manaPerApplication(port.pe$machineSlots(), rule.mana);
        Object pool = null;
        if (perApplication > 0) {
            pool = host.pe$boundPool();
            final long affordable = Math.max(0L, (long) PeBotaniaLink.pe$poolMana(pool)) / perApplication;
            if (affordable < applications) applications = (int) Math.min(applications, affordable);
            if (applications <= 0) {
                port.pe$refuse(PE_REFUSAL_NO_MANA, area);
                return false;
            }
        }
        // 产物切成不超过一组上限的块，先全部问一遍 ME 输出：任何一块不收就整份拒绝，此时还一件都没写。
        final int appsPerChunk = pe$appsPerChunk(rule.output);
        final int chunks = (applications + appsPerChunk - 1) / appsPerChunk;
        if (chunks <= 0) {
            port.pe$refuse(PE_REFUSAL_OUTPUT_FULL, area);
            return false;
        }
        for (int chunk = 0; chunk < chunks; chunk++) {
            final int chunkApps = Math.min(appsPerChunk, applications - chunk * appsPerChunk);
            final ItemStack probe = pe$product(rule.output, chunkApps);
            if (probe == null) {
                port.pe$refuse(PE_REFUSAL_OUTPUT_FULL, area);
                return false;
            }
            // 27/28 行开着时这一块按同一套整数规则放大（见 MTEHatchProjectEBase#pe$spectralAmount）；块数、料与魔力账目都不变。
            probe.stackSize = host.pe$spectralAmount(probe, probe.stackSize);
            if (!host.storePartial(probe, true)) {
                port.pe$refuse(PE_REFUSAL_OUTPUT_FULL, area);
                return false;
            }
        }
        // 问过了，现在提交。中途被拒只按已提交的回合记账，绝不把没交出去的那部分算成产出。
        // 契约：这里一旦真交出去又扣了料，答案就只能是 true —— false 会被 AE2 读成"一件都没收"，于是它把已经取走的
        // 原料重新注入，一次部分提交就成了多倍的货；没交出去的那部分就是没生产，不补。
        int committed = 0;
        for (int chunk = 0; chunk < chunks; chunk++) {
            final int chunkApps = Math.min(appsPerChunk, applications - chunk * appsPerChunk);
            final ItemStack commit = pe$product(rule.output, chunkApps);
            if (commit == null) break;
            // 与上面那轮模拟问的是同一个数；交付的回合数仍按 chunkApps 记，放大只改这一堆的大小。
            commit.stackSize = host.pe$spectralAmount(commit, commit.stackSize);
            if (!host.storePartial(commit, false)) break;
            committed += chunkApps;
        }
        if (committed <= 0) {
            port.pe$refuse(PE_REFUSAL_OUTPUT_FULL, area);
            return false;
        }
        final int consumed = pe$consume(rule, table, committed);
        if (perApplication > 0) {
            // 货已经交出去了，账就不能再按扣料算：pe$consume 交回 0 时按交付的回合收钱，短收的部分进诊断而不是静默免单。
            final int billed = consumed > 0 ? consumed : committed;
            if (consumed < committed) {
                PEDiagnostics.note("pe.violentmoon.charge", new IllegalStateException("delivered " + committed
                    + " applications but consumed " + consumed + "; charged for " + billed));
            }
            // 付款走 seam 的扣除路径：永远向上取整到 int 以内，只会少收不会多收。
            final long owed = (long) perApplication * Math.min(billed, committed);
            PeBotaniaLink.pe$takeMana(pool, (int) Math.min(owed, (long) Integer.MAX_VALUE));
        }
        // committed 已经 > 0（见上），确有交付与扣除，所以到这里只可能是 true；契约见提交循环上方。
        // 这一推结算成功：上一次的理由到此为止作废，面板上的那一行回到 kind/parallel/mana。
        port.pe$clearRefusal();
        return true;
    }

    /** How many applications fit in one output stack: {@code maxStackSize / output.stackSize}, at least one. */
    private static int pe$appsPerChunk(ItemStack output) {
        final int perStack = Math.max(1, output.getMaxStackSize());
        final int size = Math.max(1, output.stackSize);
        return Math.max(1, perStack / size);
    }

    /** One product stack for {@code applications} applications, or {@code null} when that is not a stack at all. */
    private static ItemStack pe$product(ItemStack output, int applications) {
        if (output == null || applications <= 0) return null;
        final long size = (long) Math.max(1, output.stackSize) * (long) applications;
        if (size <= 0L || size > (long) Math.max(1, output.getMaxStackSize())) return null;
        final ItemStack product = output.copy();
        product.stackSize = (int) size;
        return product;
    }

    // ---------------------------------------------------------------- the rules

    /**
     * <b>One machine's rule:</b> what it makes, what one application costs, whether the offered items allow one
     * application, and taking that application out. A table row (petal, elven, rune) is one
     * {@link PeBotaniaRecipes.PatternRecipe}, atomic in itself; the plate is the seam's three inputs plus the metadata of
     * the product, matched the same way (one of each, order irrelevant) because Botania has no recipe object for it.
     */
    private abstract static class Rule {

        final ItemStack output;
        final int mana;

        Rule(ItemStack output, int mana) {
            this.output = output;
            this.mana = mana;
        }

        /** Whether one complete application can be taken out of the offered items; writes nothing. */
        abstract boolean applies(List<ItemStack> offered);

        /** Takes one application out of the offered items, decrementing them in place; only called after {@link #applies}. */
        abstract boolean take(List<ItemStack> offered);
    }

    /** A row of one of the three published tables; matching and consumption are the row's own, so nothing is re-derived. */
    private static final class TableRule extends Rule {

        private final PeBotaniaRecipes.PatternRecipe recipe;

        TableRule(PeBotaniaRecipes.PatternRecipe recipe) {
            super(recipe.output, recipe.mana);
            this.recipe = recipe;
        }

        @Override
        boolean applies(List<ItemStack> offered) {
            return recipe.matches(offered);
        }

        @Override
        boolean take(List<ItemStack> offered) {
            return recipe.consume(offered);
        }
    }

    /** The terrasteel plate: three single mana resources, one each, in no particular order, extras ignored. */
    private static final class PlateRule extends Rule {

        private final List<ItemStack> required;

        PlateRule(ItemStack output, List<ItemStack> required) {
            super(output, PeBotaniaRecipes.PE_TERRASTEEL_MANA);
            this.required = required;
        }

        @Override
        boolean applies(List<ItemStack> offered) {
            return pe$plan(required, offered) != null;
        }

        @Override
        boolean take(List<ItemStack> offered) {
            final int[] plan = pe$plan(required, offered);
            if (plan == null) return false;
            for (int i = 0; i < plan.length; i++) {
                final ItemStack stack = offered.get(plan[i]);
                if (stack.stackSize > 0) stack.stackSize--;
            }
            return true;
        }
    }

    /**
     * The rule one push runs, or {@code null} when nothing in the pushed stacks satisfies the present machine's family.
     * The first matching row wins, in the table's registration order - the order Botania itself resolves a recipe in.
     */
    private static Rule pe$ruleFor(int kind, List<ItemStack> offered) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE) {
            final List<ItemStack> required = PeBotaniaRecipes.pe$terrasteelInputs();
            final ItemStack output = PeBotaniaRecipes.pe$terrasteelOutput();
            if (output == null || required.isEmpty()) return null;
            final PlateRule rule = new PlateRule(output, required);
            return rule.applies(offered) ? rule : null;
        }
        final List<PeBotaniaRecipes.PatternRecipe> family = pe$family(kind);
        if (family == null || family.isEmpty()) return null;
        for (int i = 0; i < family.size(); i++) {
            final PeBotaniaRecipes.PatternRecipe recipe = family.get(i);
            if (recipe == null) continue;
            if (recipe.matches(offered)) return new TableRule(recipe);
        }
        return null;
    }

    /** The recipe table of one machine kind; {@code null} for a kind with no table (the plate has its own rule). */
    private static List<PeBotaniaRecipes.PatternRecipe> pe$family(int kind) {
        switch (kind) {
            case PeBotaniaRecipes.PE_MACHINE_PETAL_APOTHECARY:
                return PeBotaniaRecipes.pe$petals();
            case PeBotaniaRecipes.PE_MACHINE_ELVEN_GATEWAY:
                return PeBotaniaRecipes.pe$elvenTrade();
            case PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR:
                return PeBotaniaRecipes.pe$runeAltar();
            default:
                return null;
        }
    }

    /**
     * <b>Whether one machine kind can serve that pattern at all</b> - the question the port asks before telling the
     * network that this block holds it. Two read-only facts: the pattern's <b>declared inputs</b> satisfy one of that
     * kind's rules (the very {@code pe$ruleFor} the push runs), and the pattern's <b>declared product</b> is
     * what that rule yields. A pattern that fails either can never be accepted, however long AE2 keeps the job
     * {@code Scheduled}, so it is not advertised at all ({@code MTEHatchViolentMoonPort#provideCrafting}).
     *
     * <p><b>Deliberately not</b> a look at the ingredients in the network, the bound pool's mana or the ME output's room:
     * those change every second and are the push's own business, which is exactly why a push refused for one of them stays
     * a "try me again" instead of costing the pattern its advertisement.</p>
     */
    public static boolean pe$canServe(int kind, ICraftingPatternDetails details) {
        if (details == null || kind == PeBotaniaRecipes.PE_MACHINE_NONE) return false;
        try {
            final Rule rule = pe$ruleFor(kind, pe$declared(details));
            if (rule == null || rule.output == null || rule.output.stackSize <= 0) return false;
            return pe$declares(details, rule.output);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.violentmoon.serve", t);
            return false;
        }
    }

    /**
     * The items a pattern declares, in its own index order and without the empty cells - the bag a push would find in
     * the crafting table AE2 fills from exactly these inputs. Copied, because a rule's dry run is allowed to decrement
     * what it is offered and a pattern is nobody's to write.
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

    /**
     * Whether a pattern declares that product among its outputs. Item and damage decide - the same two fields
     * {@code pe$plan} matches an ingredient on, and the two a plate's product is identified by
     * ({@code manaResource} damage {@code 4}) - while a count is the plan's business and NBT is not part of a recipe.
     */
    private static boolean pe$declares(ICraftingPatternDetails details, ItemStack product) {
        if (product == null || product.getItem() == null) return false;
        final IAEItemStack[] outputs = details.getCondensedOutputs();
        if (outputs == null) return false;
        for (int i = 0; i < outputs.length; i++) {
            final IAEItemStack output = outputs[i];
            if (output == null || output.getStackSize() <= 0L) continue;
            final ItemStack there = output.getItemStack();
            if (there == null || there.getItem() != product.getItem()) continue;
            if (there.getItemDamage() == product.getItemDamage()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- the audit: why a pattern is not served

    /**
     * <b>Why one encoded pattern can never be served by one machine kind</b> - the answer the status line prints and the
     * sneak-click dump explains - or {@code null} when it <em>can</em> be served, i.e. when {@link #pe$canServe} would
     * advertise it. The three answers, cheapest question first:
     * <ol>
     * <li>{@link #PE_REFUSAL_NO_ITEMS}: the pattern is blank, or it declares fewer input stacks than the smallest recipe
     * of that machine consumes. <b>That is a proof, not a guess:</b> a row consumes one offered stack per requirement and
     * keeps its requirements and its inputs one to one ({@code PeBotaniaRecipes#pe$pattern}), so a bag smaller than the
     * smallest row satisfies no row at all - the pattern's own inputs are not a full recipe;</li>
     * <li>{@link #PE_REFUSAL_WRONG_OUTPUT}: a row <em>does</em> match its declared inputs, but its declared product is not
     * what that row yields - the pattern is a recipe of some other machine;</li>
     * <li>{@link #PE_REFUSAL_NO_RECIPE}: there were enough items to have matched a row and none of them does, so the
     * pattern's contents are not a recipe of this machine at all.</li>
     * </ol>
     *
     * <p>The two facts are exactly the ones {@link #pe$canServe} decides the advertisement with, read in the same order,
     * so "servable" means one thing in both places and reporting can never turn into advertising. Nothing is cached here:
     * the caller owns the budget ({@link #PE_AUDIT_PATTERNS_PER_SECOND}), and a {@code Throwable} answers {@code null} -
     * a pattern this module cannot read is not evidence against the player.</p>
     */
    public static String pe$patternVerdict(int kind, ICraftingPatternDetails details) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_NONE) return PE_REFUSAL_NO_MACHINE;
        if (details == null) return PE_REFUSAL_NO_ITEMS;
        try {
            final List<ItemStack> declared = pe$declared(details);
            if (declared.size() < pe$smallestRecipe(kind)) return PE_REFUSAL_NO_ITEMS;
            final Rule rule = pe$ruleFor(kind, declared);
            if (rule == null || rule.output == null || rule.output.stackSize <= 0) return PE_REFUSAL_NO_RECIPE;
            return pe$declares(details, rule.output) ? null : PE_REFUSAL_WRONG_OUTPUT;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.violentmoon.verdict", t);
            return null;
        }
    }

    /**
     * The fewest input stacks any recipe of one machine kind consumes - {@code 1} for a table whose cheapest row takes a
     * single item, {@code 3} for the terrasteel plate ({@link PeBotaniaRecipes#pe$terrasteelInputs()}) - i.e. the smallest
     * bag that could match a row at all. Answers {@code 0} for a kind with no row whatsoever, which
     * {@link #pe$patternVerdict} then reports as "no recipe": no bag is too small for a table that does not exist.
     */
    private static int pe$smallestRecipe(int kind) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE) return PeBotaniaRecipes.pe$terrasteelInputs().size();
        final List<PeBotaniaRecipes.PatternRecipe> family = pe$family(kind);
        if (family == null || family.isEmpty()) return 0;
        int smallest = Integer.MAX_VALUE;
        for (int i = 0; i < family.size(); i++) {
            final PeBotaniaRecipes.PatternRecipe recipe = family.get(i);
            if (recipe == null || recipe.inputs == null || recipe.inputs.isEmpty()) continue;
            smallest = Math.min(smallest, recipe.inputs.size());
        }
        return smallest == Integer.MAX_VALUE ? 0 : smallest;
    }

    /**
     * <b>The chat line of one reason tag</b>, so the twelve-character tag the panel prints and the sentence a player reads
     * in chat can never drift apart: {@link #PE_REFUSAL_NO_RECIPE} is {@code "no recipe"} on the status line and
     * {@code pe.gt.hatch.violent_moon.area.no_recipe} in the dump
     * ({@code MTEHatchViolentMoonPort#pe$dumpAreas}). Both placeholders are always the area number and the machine kind's
     * name in the reader's own language ({@link #pe$kindLabel}), so one call shape prints every line; an unknown tag answers the generic
     * recipe key rather than {@code null}, because a reason the panel can hold is a reason chat must be able to say.
     */
    public static String pe$reasonKey(String why) {
        if (PE_REFUSAL_NO_MACHINE.equals(why)) return "pe.gt.hatch.violent_moon.area.no_machine";
        if (PE_REFUSAL_WRONG_KIND.equals(why)) return "pe.gt.hatch.violent_moon.area.wrong_kind";
        if (PE_REFUSAL_NO_ITEMS.equals(why)) return "pe.gt.hatch.violent_moon.area.needs_items";
        if (PE_REFUSAL_WRONG_OUTPUT.equals(why)) return "pe.gt.hatch.violent_moon.area.wrong_output";
        return "pe.gt.hatch.violent_moon.area.no_recipe";
    }

    // ---------------------------------------------------------------- counting, taking, emitting

    /**
     * <b>How many applications the pushed stacks allow,</b> counted on copies so the table is untouched: repeatedly ask the
     * rule whether one application applies, take it on the copy, and drop the stacks that reached zero (a zero-sized stack
     * would otherwise match again). Bounded by {@code min(parallel, PE_APPLICATION_ROUNDS_MAX)}.
     */
    private static int pe$capacity(Rule rule, InventoryCrafting table, long parallel) {
        final int bound = (int) Math.min(Math.max(0L, parallel), (long) PE_APPLICATION_ROUNDS_MAX);
        if (bound <= 0) return 0;
        final List<ItemStack> scratch = pe$offered(table, true);
        int done = 0;
        while (done < bound) {
            if (!rule.applies(scratch)) break;
            if (!rule.take(scratch)) break;
            pe$dropEmpty(scratch);
            done++;
        }
        return done;
    }

    /**
     * Takes {@code applications} applications out of the real crafting table and answers how many it could take. The list
     * is rebuilt from the live stacks before every application, so a stack that reached zero can never be matched again,
     * and every slot emptied by the take is cleared afterwards - the table AE2 restores is exactly what is left.
     */
    private static int pe$consume(Rule rule, InventoryCrafting table, int applications) {
        int done = 0;
        for (int i = 0; i < applications; i++) {
            final List<ItemStack> live = pe$offered(table, false);
            if (live.isEmpty() || !rule.take(live)) break;
            done++;
        }
        if (done > 0) {
            pe$prune(table);
            table.markDirty();
        }
        return done;
    }

    /**
     * The three distinct mana resources the plate demands, found one each among the offered stacks -
     * {@code TileTerraPlate.areItemsValid} checks them by item and metadata and in no particular order, and extra items in
     * the table are ignored exactly as an elven row ignores them. Answers the indexes to decrement, or {@code null}.
     */
    private static int[] pe$plan(List<ItemStack> required, List<ItemStack> offered) {
        if (required == null || offered == null || required.isEmpty()) return null;
        final int[] plan = new int[required.size()];
        final boolean[] used = new boolean[offered.size()];
        for (int r = 0; r < required.size(); r++) {
            final ItemStack want = required.get(r);
            if (want == null || want.getItem() == null) return null;
            int found = -1;
            for (int o = 0; o < offered.size(); o++) {
                if (used[o]) continue;
                final ItemStack there = offered.get(o);
                if (there == null || there.stackSize <= 0) continue;
                if (there.getItem() == want.getItem() && there.getItemDamage() == want.getItemDamage()) {
                    found = o;
                    break;
                }
            }
            if (found < 0) return null;
            used[found] = true;
            plan[r] = found;
        }
        return plan;
    }

    /**
     * The stacks the crafting table offers: the table's own objects when {@code copy} is false (so a take is a real
     * consumption) and copies when it is true (so counting writes nothing). Null slots and empty stacks are skipped.
     */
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

    /** Drops the stacks that reached zero from a scratch list; a zero-sized stack would match the same input twice. */
    private static void pe$dropEmpty(List<ItemStack> stacks) {
        for (int i = stacks.size() - 1; i >= 0; i--) {
            final ItemStack stack = stacks.get(i);
            if (stack == null || stack.stackSize <= 0) stacks.remove(i);
        }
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
     * <b>The line the block mirrors to its client for the panel.</b> Facts in this order, joined with the {@code ", "}
     * the client folds at ({@code PEGTHatchClient#pe$statusFacts}):
     * <ol>
     * <li>the machine summary - {@code "Petal apothecary x64"}, or {@link #PE_STATUS_NO_MACHINE} while the slots hold no
     * machine this tier runs (<b>never an empty line</b>: to the panel an empty line means "the block has not answered
     * yet", so a hatch holding nothing printed nothing at all);</li>
     * <li>at most one <b>problem</b>, in two facts - the area it belongs to ({@code "area 2"}) and the reason
     * ({@link #PE_REFUSAL_WRONG_OUTPUT} and the other {@code PE_REFUSAL_*} tags). Three sources, asked in this order and
     * only until one of them answers: the last push this module refused
     * ({@code MTEHatchViolentMoonPort#pe$refusalWhy()}); then the live scan for an occupied 3x9 area whose own machine slot
     * holds no machine this tier runs ({@code MTEHatchViolentMoonPort#pe$idleArea()}) - the one case an advert is skipped
     * for a slot reason, i.e. the pattern that would otherwise sit there invisible; then, only while both are silent, the
     * audit of the patterns of an area whose machine <em>is</em> there ({@code MTEHatchViolentMoonPort#pe$auditArea()},
     * {@link #pe$patternVerdict}) - the case where the block looks healthy and the pattern is simply not one of that
     * machine's recipes;</li>
     * <li>only while there is no problem - {@code "parallel 16777216"} and, on the paying tier, {@code "mana 64/4096"}.</li>
     * </ol>
     *
     * <p><b>Why the numbers step aside for a reason.</b> The client folds this line onto two rows: 228px for the first
     * and 108px for the second, i.e. 38 and 18 ASCII characters on the 6px-per-character model {@code PeTextWrapTest}
     * pins. A reason appended to the full line would be cut into an ellipsis exactly when it is what the player needs. The
     * longest line this method can build is {@code 20 + 2 + 6 + 2 + 12 = 42} characters: the fold then closes the first
     * row after {@code kind xN, area N} (28 characters, 168px) and puts the twelve-character reason on the second row
     * (72px) - both well inside their budgets. Every reason the audit adds comes from that same twelve-character set
     * ({@code "no recipe"} is 9, {@code "needs items"} 11, {@code "wrong output"} 12), so the audit changes what this line
     * <em>says</em> and never how wide it is. With no problem the line is the one it always was.</p>
     *
     * <p>Rebuilt once a second by the block, which posts a description packet only when the line changed, so a reason
     * that stays the same costs nothing and nothing here logs.</p>
     */
    public static String pe$statusText(MTEHatchViolentMoonPort port, MTEHatchProjectEBase host) {
        if (port == null || host == null) return "";
        try {
            final int kind = port.pe$machineKindPresent();
            final int machines = port.pe$machineCount();
            final long parallel = pe$parallelFor(port.pe$machineSlots(), machines);
            final boolean running = kind != PeBotaniaRecipes.PE_MACHINE_NONE && machines > 0 && parallel > 0L;
            final StringBuilder text = new StringBuilder();
            // ASCII on purpose: this one line is mirrored to every viewer at once and its two rows are measured on Latin
            // characters (see pe$kindName); only chat carries the translated name.
            text.append(running ? pe$kindName(kind) + " x" + machines : PE_STATUS_NO_MACHINE);
            // 问题优先于数字：一条被拒的推、或者一区空着的机器，正是玩家打开这个面板要问的那句话。
            int area = port.pe$refusalArea();
            String why = port.pe$refusalWhy();
            if (why == null) {
                area = port.pe$idleArea();
                why = area < 0 ? null : port.pe$idleReason(area);
            }
            // 第三关才是样板本身，而且只在前两关都没话说时才解析：一区一秒只解析几份（PE_AUDIT_PATTERNS_PER_SECOND），
            // 27 槽的区九秒走完一遍。机器没装、或者装的不是本档认的机器，永远走不到这里 —— 那两种理由不需要读样板。
            if (why == null) {
                area = port.pe$auditArea();
                why = area < 0 ? null : port.pe$auditReason(area);
            }
            if (why != null) {
                if (area >= 0) text.append(", ").append(PE_STATUS_AREA).append(area + 1);
                // 领句已经是"没有机器"时不再重复一遍 "no machine"：那一行的宽度要留给别的事实。
                if (running || !PE_REFUSAL_NO_MACHINE.equals(why)) text.append(", ").append(why);
                return text.toString();
            }
            if (!running) return text.toString();
            text.append(", parallel ").append(parallel);
            final int perApplication = pe$manaPerApplication(port.pe$machineSlots(), pe$baseMana(kind));
            if (perApplication > 0) {
                text.append(", mana ")
                    .append(PeBotaniaLink.pe$poolMana(host.pe$boundPool()))
                    .append("/")
                    .append((long) perApplication * parallel);
            }
            return text.toString();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.violentmoon.status", t);
            // 出错也不留空白行：空白对面板等于"还没读到"，比一句"没有机器"更误导。
            return PE_STATUS_NO_MACHINE;
        }
    }
}
