package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import moze_intel.projecte.integration.Integration;

import thaumcraft.api.ThaumcraftApi;
import thaumcraft.api.ThaumcraftApiHelper;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.crafting.CrucibleRecipe;
import thaumcraft.api.crafting.IArcaneRecipe;
import thaumcraft.api.crafting.InfusionRecipe;
import thaumcraft.api.crafting.ShapedArcaneRecipe;
import thaumcraft.api.crafting.ShapelessArcaneRecipe;

/**
 * <b>The Thaumcraft recipe seam: the arcane workbench, crucible and infusion tables, neutral to the rest of the mod.</b>
 * Nothing outside this class names a Thaumcraft type: {@link #pe$arcane()}, {@link #pe$crucible()} and
 * {@link #pe$infusion()} return the package's own {@link ArcaneRow}, {@link CrucibleRow} and {@link InfusionRow} rows, so
 * a caller keeps working with Thaumcraft absent. Every public method answers its neutral value - an empty list - when
 * {@code Integration.thaumcraft} is {@code false}, and a {@code LinkageError} catch covers the case where the flag says
 * present but a Thaumcraft class cannot be linked yet.
 *
 * <p><b>One live table, three recipe kinds.</b> The runtime source of truth is {@code ThaumcraftApi.getCraftingRecipes()}
 * - the private {@code ArrayList craftingRecipes} itself, handed out rather than copied ({@code ThaumcraftApi.java:117}
 * and {@code :159-160}) - and every arcane, crucible and infusion registration appends to it ({@code :172}, {@code :185},
 * {@code :204}, {@code :221}, {@code :251}). Nothing tags a row with its kind, so a kind is an {@code instanceof}: the
 * tables here are one pass each over that list filtered by {@code CrucibleRecipe} ({@code CrucibleRecipe.java:13}) and
 * {@code IArcaneRecipe} ({@code IArcaneRecipe.java:9}), and the infusion rows - the third kind - are the third pass,
 * filtered by {@link InfusionRecipe} ({@code InfusionRecipe.java:15}). No kind is a second registry: all three are reads
 * of the one live list.</p>
 *
 * <p><b>A running registry, read on a shelf life.</b> A pack registers its recipes during load, but a later mod may append
 * to the same list at any time - and a row may be replaced in place without the size moving. So a snapshot is given the
 * same two-second shelf life the Botania seam uses ({@link PeBotaniaRecipes}'s {@code PE_REFRESH_MS},
 * {@code botania-waves-plan.md} §17): the source list's size, a version counter and an epoch are all part of the
 * currency test, so a change becomes visible within that window and needs no restart, while a machine calling
 * {@code provideCrafting} in a loop rebuilds at most once per two seconds. That is the contract, not a cache miss.</p>
 *
 * <p><b>The arcane rows count items, never stacks.</b> {@link ArcaneRow#matches(List)} and
 * {@link ArcaneRow#consume(List)} follow {@code PeBotaniaRecipes.PatternRecipe} ({@code PeBotaniaRecipes.java:595-720})
 * exactly: one requirement takes exactly one item, so a stack of {@code k} offers {@code k} chances to satisfy
 * {@code k} requirements, which is the only shape that can read AE2's condensed pattern inputs. The arcane dialect is
 * the strict one - an offered item the recipe does not take, or an item left over once it is satisfied, refuses the craft
 * ({@code RecipePetals.java:41-44} is the same rule for the apothecary) - because an arcane workbench consumes exactly the
 * grid it was given.</p>
 *
 * <p><b>Ore-dictionary entries, and the one case they cannot be healed.</b> An arcane recipe never keeps an ore name: both
 * constructors resolve it once and bake the resulting list into the recipe
 * ({@code ShapedArcaneRecipe.java:109}, {@code ShapelessArcaneRecipe.java:48}), and so does the crucible
 * ({@code CrucibleRecipe.java:26-28}). A name registered <i>before</i> that construction answers a live view of the
 * registry's own list, which fills itself in later ({@code OreDictionary.java:446-456}); a name registered <i>after</i>
 * answers the shared frozen empty list ({@code :396-401}), which can never fill - and the name that would have healed it
 * is gone. Every empty entry is therefore re-read once per match call rather than frozen at snapshot time (the §17 rule,
 * {@code PeBotaniaRecipes.java:555-567}), which heals the first case and honestly fails the second.</p>
 *
 * <p><b>Nothing is mutated.</b> {@code IArcaneRecipe.getAspects()} returns the recipe's own {@code AspectList}, not a copy
 * ({@code ShapedArcaneRecipe.java:248-250}), so it is read into an {@code int} and an independent map and never kept,
 * edited or handed on. The same holds for the crucible's {@code aspects} field.</p>
 */
public final class PeThaumcraftRecipes {

    private PeThaumcraftRecipes() {}

    /**
     * How long a snapshot of the crafting table is served before the running registry is read again: two seconds. The
     * size alone misses a row replaced in place, so the snapshot has a shelf life instead - the same figure, for the same
     * reason, as {@code PeBotaniaRecipes.PE_REFRESH_MS} ({@code botania-waves-plan.md} §17).
     */
    private static final long PE_REFRESH_MS = 2000L;

    private static int pe$version;
    private static long pe$epochAt;
    private static int pe$epoch;

    /**
     * The generation a snapshot belongs to, advanced at most once per {@link #PE_REFRESH_MS} so that every snapshot taken
     * before the last lapse is stale at once. A snapshot is current only while the source list's size, the version
     * counter and this value are all unchanged, which is what makes an in-place row replacement expire on its own.
     */
    private static int pe$epoch() {
        final long now = System.currentTimeMillis();
        if (now - pe$epochAt < PE_REFRESH_MS) return pe$epoch;
        pe$epochAt = now;
        pe$epoch++;
        return pe$epoch;
    }

    private static List<ArcaneRow> pe$arcaneCache = Collections.emptyList();
    private static int pe$arcaneSize = -1;
    private static int pe$arcaneVersion = -1;
    private static int pe$arcaneEpoch;

    private static List<CrucibleRow> pe$crucibleCache = Collections.emptyList();
    private static int pe$crucibleSize = -1;
    private static int pe$crucibleVersion = -1;
    private static int pe$crucibleEpoch;

    private static List<InfusionRow> pe$infusionCache = Collections.emptyList();
    private static int pe$infusionSize = -1;
    private static int pe$infusionVersion = -1;
    private static int pe$infusionEpoch;

    /**
     * The arcane workbench recipes in registration order, immutable, or an empty list when Thaumcraft is absent. The
     * snapshot is rebuilt when the size of {@code ThaumcraftApi.getCraftingRecipes()} changes, when the version counter
     * is bumped by {@link #pe$invalidate()}, or when it is older than {@link #PE_REFRESH_MS}.
     *
     * <p>Each row carries the vis one craft costs, read once out of the recipe's own {@code AspectList}
     * ({@code IArcaneRecipe.java:18}) as a per-aspect table plus its total, and its requirements as ore-dictionary
     * {@link String}s and {@link ItemStack}s.</p>
     */
    public static List<ArcaneRow> pe$arcane() {
        if (!Integration.thaumcraft) return Collections.emptyList();
        try {
            final List<?> recipes = ThaumcraftApi.getCraftingRecipes();
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$arcaneSize && pe$version == pe$arcaneVersion && epoch == pe$arcaneEpoch) {
                return pe$arcaneCache;
            }
            final List<ArcaneRow> mapped = new ArrayList<ArcaneRow>();
            for (Object entry : recipes) {
                if (!(entry instanceof IArcaneRecipe)) continue;
                final ArcaneRow row = pe$arcaneRow((IArcaneRecipe) entry);
                if (row != null) mapped.add(row);
            }
            pe$arcaneCache = Collections.unmodifiableList(mapped);
            pe$arcaneSize = size;
            pe$arcaneVersion = pe$version;
            pe$arcaneEpoch = epoch;
            return pe$arcaneCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The arcane rows whose <b>declared output</b> is this stack, in registration order, immutable - the candidates for
     * one craft, exactly as {@link #pe$crucibleFor(ItemStack)} answers for the crucible.
     *
     * <p>A pattern declares what it produces ({@code ICraftingPatternDetails.getOutputs()[0]}), and the machine asks for
     * that product only: a gate that has to decide "can this pattern really be made" reads its candidates here instead of
     * walking {@link #pe$arcane()} itself, so the selection rule lives in one place. A product with no row answers an
     * empty list, which means the machine must do nothing at all.</p>
     *
     * <p>Compared by item and damage, never by stack size: a recipe registered at size {@code 1} still answers a pattern
     * declaring size {@code 4}, and the caller decides how many crafts its offer is worth.</p>
     */
    public static List<ArcaneRow> pe$arcaneFor(ItemStack declaredOutput) {
        if (!Integration.thaumcraft || declaredOutput == null) return Collections.emptyList();
        final List<ArcaneRow> all = pe$arcane();
        if (all.isEmpty()) return Collections.emptyList();
        final List<ArcaneRow> out = new ArrayList<ArcaneRow>();
        for (ArcaneRow row : all) {
            if (row.output == null || row.output.getItem() != declaredOutput.getItem()) continue;
            if (row.output.getItemDamage() != declaredOutput.getItemDamage()) continue;
            out.add(row);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * The crucible recipes in registration order, immutable, or an empty list when Thaumcraft is absent. Rebuilt on the
     * same three-way currency test as {@link #pe$arcane()}.
     */
    public static List<CrucibleRow> pe$crucible() {
        if (!Integration.thaumcraft) return Collections.emptyList();
        try {
            final List<?> recipes = ThaumcraftApi.getCraftingRecipes();
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$crucibleSize && pe$version == pe$crucibleVersion && epoch == pe$crucibleEpoch) {
                return pe$crucibleCache;
            }
            final List<CrucibleRow> mapped = new ArrayList<CrucibleRow>();
            for (Object entry : recipes) {
                if (!(entry instanceof CrucibleRecipe)) continue;
                final CrucibleRow row = pe$crucibleRow((CrucibleRecipe) entry);
                if (row != null) mapped.add(row);
            }
            pe$crucibleCache = Collections.unmodifiableList(mapped);
            pe$crucibleSize = size;
            pe$crucibleVersion = pe$version;
            pe$crucibleEpoch = epoch;
            return pe$crucibleCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The crucible rows whose <b>declared output</b> is this stack, in registration order - the candidates for one craft,
     * never a scan of what a pool could make.
     *
     * <p>A pattern declares what it produces ({@code ICraftingPatternDetails.getOutputs()[0]}), and the machine asks for
     * that product only: this seam answers "which registered rows produce this stack" and nothing else, so one pushed
     * pattern settles at most one recipe and the table is never walked to see what a pool might afford. A product with no
     * row answers an empty list, which means the machine must do nothing at all.</p>
     *
     * <p>Compared by item and damage, never by stack size: a recipe registered at size {@code 1} still answers a pattern
     * declaring size {@code 4}, and the caller decides how many crafts its offer is worth.</p>
     */
    public static List<CrucibleRow> pe$crucibleFor(ItemStack declaredOutput) {
        if (!Integration.thaumcraft || declaredOutput == null) return Collections.emptyList();
        final List<CrucibleRow> all = pe$crucible();
        if (all.isEmpty()) return Collections.emptyList();
        final List<CrucibleRow> out = new ArrayList<CrucibleRow>();
        for (CrucibleRow row : all) {
            if (row.output == null || row.output.getItem() != declaredOutput.getItem()) continue;
            if (row.output.getItemDamage() != declaredOutput.getItemDamage()) continue;
            out.add(row);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * The infusion recipes in registration order, immutable, or an empty list when Thaumcraft is absent.
     *
     * <p><b>Same snapshot, not a second cache.</b> The currency test is the one {@link #pe$arcane()} and
     * {@link #pe$crucible()} already use - the size of {@code ThaumcraftApi.getCraftingRecipes()}, the version counter
     * {@link #pe$invalidate()} bumps and the {@link #PE_REFRESH_MS} generation {@link #pe$epoch()} advances - so the
     * three tables expire together and a caller reads one shelf life, never three. Infusion rows live in the same live
     * list as the arcane and crucible ones and are told apart by nothing but {@code instanceof InfusionRecipe}.</p>
     */
    public static List<InfusionRow> pe$infusion() {
        if (!Integration.thaumcraft) return Collections.emptyList();
        try {
            final List<?> recipes = ThaumcraftApi.getCraftingRecipes();
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$infusionSize && pe$version == pe$infusionVersion && epoch == pe$infusionEpoch) {
                return pe$infusionCache;
            }
            final List<InfusionRow> mapped = new ArrayList<InfusionRow>();
            for (Object entry : recipes) {
                if (!(entry instanceof InfusionRecipe)) continue;
                final InfusionRow row = pe$infusionRow((InfusionRecipe) entry);
                if (row != null) mapped.add(row);
            }
            pe$infusionCache = Collections.unmodifiableList(mapped);
            pe$infusionSize = size;
            pe$infusionVersion = pe$version;
            pe$infusionEpoch = epoch;
            return pe$infusionCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The infusion rows whose <b>centre item</b> is this stack, in registration order - the candidates for one cast,
     * selected through {@link InfusionRow#centerMatches(ItemStack)} so the wildcard rule lives in one place. A centre
     * with no row answers an empty list, which means the machine must do nothing at all.
     *
     * <p>Compared by item and damage, never by stack size, and the components are not consulted here: a centre may
     * carry several recipes, and which of them an altar can actually settle is decided per candidate afterwards.</p>
     */
    public static List<InfusionRow> pe$infusionFor(ItemStack center) {
        if (!Integration.thaumcraft || center == null) return Collections.emptyList();
        final List<InfusionRow> all = pe$infusion();
        if (all.isEmpty()) return Collections.emptyList();
        final List<InfusionRow> out = new ArrayList<InfusionRow>();
        for (InfusionRow row : all) {
            if (row.centerMatches(center)) out.add(row);
        }
        return Collections.unmodifiableList(out);
    }

    /** Drops all three cached snapshots - arcane, crucible and infusion - so the next call maps the list again. */
    static void pe$invalidate() {
        pe$version++;
    }

    /** Maps one arcane recipe, or {@code null} when it has no output, no requirement, or an input shape it cannot read. */
    private static ArcaneRow pe$arcaneRow(IArcaneRecipe recipe) {
        if (recipe == null) return null;
        final ItemStack output = recipe.getRecipeOutput();
        if (output == null) return null;
        final List<Matcher> matchers = new ArrayList<Matcher>();
        final List<Object> described = new ArrayList<Object>();
        if (!pe$inputs(pe$rawInputs(recipe), matchers, described)) return null;
        if (matchers.isEmpty()) return null;
        // 一次 getAspects() 解析出"逐 aspect 成本"与"总量":两者同源,总量只是把这张表加起来,绝不第二次读配方。
        final Map<String, Integer> cost = pe$aspectsOf(recipe.getAspects());
        final String research = recipe.getResearch() == null ? "" : recipe.getResearch();
        return new ArcaneRow(output.copy(), pe$sum(cost), cost, research, described, matchers);
    }

    /**
     * The raw grid of an arcane recipe: an {@code Object[]} for the shaped form, an {@code ArrayList} for the shapeless
     * one. A row of any other implementation reads as no requirements at all and is skipped by
     * {@link #pe$arcaneRow(IArcaneRecipe)} - it could never be matched, so publishing it would advertise a craft no
     * machine can settle.
     */
    private static List<Object> pe$rawInputs(IArcaneRecipe recipe) {
        final List<Object> raw = new ArrayList<Object>();
        if (recipe instanceof ShapedArcaneRecipe) {
            final Object[] input = ((ShapedArcaneRecipe) recipe).getInput();
            if (input != null) Collections.addAll(raw, input);
        } else if (recipe instanceof ShapelessArcaneRecipe) {
            final List<?> input = ((ShapelessArcaneRecipe) recipe).getInput();
            if (input != null) raw.addAll(input);
        }
        return raw;
    }

    /**
     * Turns one raw grid into matchers and their described form. A {@code null} cell is an empty slot of the shaped grid,
     * not a requirement, and is skipped ({@code ShapedArcaneRecipe.java:210-213} only forbids an item there, a rule an
     * unordered bag cannot express). Answers {@code false} for an entry shape neither arcane class could have built.
     */
    private static boolean pe$inputs(List<Object> raw, List<Matcher> matchers, List<Object> described) {
        for (Object input : raw) {
            if (input == null) continue;
            final Matcher matcher;
            if (input instanceof ItemStack) {
                matcher = new Matcher((ItemStack) input);
            } else if (input instanceof List) {
                matcher = new Matcher((List<?>) input);
            } else if (input instanceof String) {
                matcher = new Matcher((String) input);
            } else {
                return false;
            }
            matchers.add(matcher);
            described.add(matcher.pe$describe());
        }
        return true;
    }

    /** Maps one crucible recipe, or {@code null} when it has no output or a catalyst shape it cannot read. */
    private static CrucibleRow pe$crucibleRow(CrucibleRecipe recipe) {
        if (recipe == null) return null;
        final ItemStack output = recipe.getRecipeOutput();
        if (output == null) return null;
        final Object catalyst = recipe.catalyst;
        final String research = recipe.key == null ? "" : recipe.key;
        ItemStack catalystStack = null;
        List<ItemStack> catalystOres = Collections.emptyList();
        if (catalyst instanceof ItemStack) {
            catalystStack = ((ItemStack) catalyst).copy();
        } else if (catalyst instanceof List) {
            final List<ItemStack> copied = new ArrayList<ItemStack>();
            for (Object entry : (List<?>) catalyst) {
                if (entry instanceof ItemStack) copied.add(((ItemStack) entry).copy());
            }
            catalystOres = Collections.unmodifiableList(copied);
        } else {
            return null;
        }
        return new CrucibleRow(output.copy(), research, pe$aspectsOf(recipe.aspects), catalystStack, catalystOres);
    }

    /**
     * Maps one infusion recipe, or {@code null} when it has no centre, a component list that cannot be read, or an
     * output in neither of the two shapes the mod writes.
     *
     * <p><b>Both output shapes are read here, once.</b> {@code getRecipeOutput()} answers the recipe's own field
     * ({@code InfusionRecipe.java:99-101} and {@code :123-125}), which is either an {@link ItemStack} - the centre is
     * replaced - or an {@code Object[]{String label, Object value}} - the centre is kept and the value is written into
     * its NBT under that label. Only an {@link ItemStack} value can be carried by {@link InfusionRow}, so a pair whose
     * value is anything else is read as an output this seam cannot express and the row is dropped rather than published
     * half-read.</p>
     *
     * <p>The aspects and the instability are read through the no-argument accessors, which the mod itself answers by
     * delegating to the centre ({@code :103-107}): one read each, and the {@code AspectList} is copied into a map and
     * never kept, exactly as {@link #pe$arcaneRow(IArcaneRecipe)} does it.</p>
     */
    private static InfusionRow pe$infusionRow(InfusionRecipe recipe) {
        if (recipe == null) return null;
        final ItemStack center = recipe.getRecipeInput();
        if (center == null) return null;
        final Object output = recipe.getRecipeOutput();
        final boolean nbtPatch;
        final String label;
        final ItemStack product;
        if (output instanceof ItemStack) {
            nbtPatch = false;
            label = "";
            product = ((ItemStack) output).copy();
        } else if (output instanceof Object[]) {
            final Object[] pair = (Object[]) output;
            if (pair.length < 2 || !(pair[0] instanceof String) || !(pair[1] instanceof ItemStack)) return null;
            nbtPatch = true;
            label = (String) pair[0];
            product = ((ItemStack) pair[1]).copy();
        } else {
            return null;
        }
        if (product == null) return null;
        final ItemStack[] raw = recipe.getComponents();
        final int count = raw == null ? 0 : raw.length;
        final ItemStack[] components = new ItemStack[count];
        final List<Matcher> matchers = new ArrayList<Matcher>(count);
        for (int i = 0; i < count; i++) {
            // 一格未填的祭品永远匹配不上:发布它等于宣传一份谁也做不出来的配方。
            if (raw[i] == null) return null;
            components[i] = raw[i].copy();
            matchers.add(new Matcher(raw[i]));
        }
        final String research = recipe.getResearch() == null ? "" : recipe.getResearch();
        return new InfusionRow(center.copy(), components, pe$aspectsOf(recipe.getAspects()), recipe.getInstability(),
            research, nbtPatch, label, product, new Matcher(center), matchers);
    }

    /**
     * The total vis a cost table adds up to, {@code 0} for an empty one. <b>Derived from the same map
     * {@link #pe$aspectsOf(AspectList)} answered</b> and never from a second read of the recipe, so
     * {@link ArcaneRow#cost} and {@link ArcaneRow#vis} can never disagree.
     */
    private static int pe$sum(Map<String, Integer> cost) {
        int total = 0;
        for (Integer amount : cost.values()) {
            if (amount != null) total += amount.intValue();
        }
        return total;
    }

    /** The same {@code AspectList} as an independent map keyed {@code Aspect.getTag()}; never mutates the argument. */
    private static Map<String, Integer> pe$aspectsOf(AspectList aspects) {
        if (aspects == null) return Collections.emptyMap();
        final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (Aspect aspect : aspects.getAspects()) {
            if (aspect == null) continue;
            final int amount = aspects.getAmount(aspect);
            if (amount > 0) out.put(aspect.getTag(), Integer.valueOf(amount));
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * The one matching core {@link ArcaneRow} and {@link InfusionRow} share: <b>one entry per consumed item</b>, holding
     * the offered slot that item comes from - a stack matched three times appears three times - or {@code null} when the
     * requirements are not met.
     *
     * <p>Counting is in items, never in stacks, so a stack of {@code k} offers {@code k} chances. The dialect is the
     * strict one: an offered item nothing takes refuses the match, and an item left over once every requirement is
     * satisfied refuses it too. Decides only and writes nothing, which is what makes both rows' matches atomic - a
     * refused offer leaves every stack exactly as it was.</p>
     */
    private static int[] pe$plan(List<Matcher> matchers, List<ItemStack> offered) {
        if (offered == null) return null;
        final int need = matchers.size();
        for (int i = 0; i < need; i++) matchers.get(i).pe$resolve();
        final boolean[] used = new boolean[need];
        final int[] plan = new int[need];
        int consumed = 0;
        int offeredItems = 0;
        for (int slot = 0; slot < offered.size(); slot++) {
            final ItemStack stack = offered.get(slot);
            if (stack == null) break;
            final int size = stack.stackSize;
            for (int item = 0; item < size; item++) {
                offeredItems++;
                if (consumed >= need) continue;
                int found = -1;
                for (int i = 0; i < need; i++) {
                    if (!used[i] && matchers.get(i).pe$matches(stack)) {
                        found = i;
                        break;
                    }
                }
                if (found < 0) return null;
                used[found] = true;
                plan[consumed++] = slot;
            }
        }
        if (consumed < need) return null;
        // A strict row admits the recipe's own bag and nothing else.
        if (offeredItems > consumed) return null;
        return plan;
    }

    /** Set by the first late ore-dictionary resolution that succeeds; see {@link #pe$noteLateOre(String)}. */
    private static boolean pe$lateOreNoted;

    /**
     * The one diagnostic line the late ore-dictionary resolution ever writes: the first time an entry that was empty when
     * the snapshot was built turns out to have stacks, which is the signature of a registry populated after our first
     * read. Once only, so a paste carries the cause without a line per craft.
     */
    private static void pe$noteLateOre(String ore) {
        if (pe$lateOreNoted) return;
        pe$lateOreNoted = true;
        PEDiagnostics.mark("thaumcraft oreDictionary entry resolved late: " + ore);
    }

    /**
     * 一个堆的注册名，只给诊断用：{@code Item.itemRegistry.getNameForObject}，取不到就退到未本地化名
     * （极早的加载阶段注册表还不是这张名字表）。<b>只印日志，不参与任何判定</b>。
     */
    public static String pe$nameOf(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return "null";
        try {
            final Object name = net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem());
            if (name != null) return String.valueOf(name);
        } catch (Throwable ignored) {
            // 名字取不到也照样能指认那一格：下面的未本地化名同样是稳定的标识。
        }
        return stack.getUnlocalizedName();
    }

    /**
     * One requirement of an arcane recipe. Three shapes exist and only two are ever built by the mod's own classes: an
     * {@link ItemStack} (compared exactly the way {@code ShapedArcaneRecipe.checkItemEquals} compares it, {@code :221-227}
     * - item, then <b>wildcard damage</b>, then crafting tags), an ore name (kept for the shape; neither arcane class stores
     * one), and the ore list a name was resolved into at construction. An empty list is re-read once per match call when a
     * name is available; a baked list has no name left to ask with, so it is simply read as it stands.
     *
     * <p><b>Why the wildcard matters.</b> Thaumcraft stores a requirement registered with a {@code Block} as
     * {@code new ItemStack((Block) in, 1, 32767)} ({@code ShapedArcaneRecipe.java:105}), so a recipe that takes a cauldron
     * asks for damage {@code 32767}. A pattern always declares damage {@code 0}, and a literal {@code 32767 == 0} is false
     * for ever - which is how one cauldron in a nine item recipe made the whole pattern unplannable in AE2.</p>
     */
    private static final class Matcher {

        private final String ore;
        private final ItemStack stack;

        /** Empty for a stack requirement; the baked or resolved list for an ore requirement. */
        private List<?> ores;

        private Matcher(String ore) {
            this.ore = ore;
            this.stack = null;
            this.ores = OreDictionary.getOres(ore, false);
        }

        private Matcher(ItemStack stack) {
            this.ore = null;
            this.stack = stack.copy();
            this.ores = Collections.emptyList();
        }

        private Matcher(List<?> baked) {
            this.ore = null;
            this.stack = null;
            this.ores = baked;
        }

        /**
         * Replaces an empty named entry with a fresh answer when there is one, and does nothing otherwise - neither
         * caching an empty answer nor reporting it. Called once per match call, never per offered stack.
         */
        private void pe$resolve() {
            if (ore == null || !ores.isEmpty()) return;
            final List<ItemStack> resolved = OreDictionary.getOres(ore, false);
            if (resolved.isEmpty()) return;
            ores = resolved;
            pe$noteLateOre(ore);
        }

        private boolean pe$matches(ItemStack offered) {
            if (offered == null) return false;
            if (stack != null) {
                // 与 ShapedArcaneRecipe.checkItemEquals（:221-227）同一口径：物品相同；
                // 要求方伤害值是 OreDictionary.WILDCARD_VALUE（32767，神秘时代给"用 Block 注册的原料"存的就是它）时当通配，
                // 否则要求相等；要求方带 NBT 时还要 NBT 相等（要求方没有 NBT 就保持宽松）。
                if (stack.getItem() != offered.getItem()) return false;
                if (stack.getItemDamage() != OreDictionary.WILDCARD_VALUE
                    && stack.getItemDamage() != offered.getItemDamage()) {
                    return false;
                }
                return stack.getTagCompound() == null || ItemStack.areItemStackTagsEqual(stack, offered);
            }
            for (Object entry : ores) {
                if (entry instanceof ItemStack && OreDictionary.itemMatches((ItemStack) entry, offered, false)) return true;
            }
            return false;
        }

        /**
         * 这一条原料的判据文字，给"一条行都匹配不上"那条诊断指认格子用：注册名 + 要求的伤害值（通配时标出来），
         * 矿辞条目印名字。只读，不参与判定。
         */
        private String pe$requirement() {
            if (stack != null) {
                final int damage = stack.getItemDamage();
                return PeThaumcraftRecipes.pe$nameOf(stack) + " dmg=" + damage
                    + (damage == OreDictionary.WILDCARD_VALUE ? " wildcard" : "");
            }
            if (ore != null) return "ore:" + ore;
            for (Object entry : ores) {
                if (entry instanceof ItemStack) return PeThaumcraftRecipes.pe$nameOf((ItemStack) entry) + " (ore list)";
            }
            return "empty ore entry";
        }

        /** The stack, the ore name, or the first stack of an ore list; {@code null} for a list that resolved to nothing. */
        private Object pe$describe() {
            if (stack != null) return stack.copy();
            if (ore != null) return ore;
            for (Object entry : ores) {
                if (entry instanceof ItemStack) return ((ItemStack) entry).copy();
            }
            return null;
        }
    }

    /**
     * One row of the arcane workbench: the output, the vis one craft costs (per aspect and as a total), the research that
     * unlocks it and the ordered requirements. Nothing here names a Thaumcraft type.
     */
    public static final class ArcaneRow {

        /** The stack the workbench produces, size and metadata as the mod registered it, as a copy. */
        public final ItemStack output;

        /**
         * <b>The vis one craft costs, aspect by aspect</b>, keyed {@code Aspect.getTag()} exactly as
         * {@link CrucibleRow#aspects} is, immutable and possibly empty - the table a payment is made from, because a wand
         * is judged aspect by aspect ({@code PeThaumcraftLink.pe$wandCanPay}) and 100 aer never pays 50 terra.
         */
        public final Map<String, Integer> cost;

        /**
         * The same cost added up: <b>display and logging only</b>. It is derived from {@link #cost} in the one parse that
         * built it, so the two can never disagree - but a total is not a payment (50 aer plus 50 terra and 100 aer plus
         * nothing add up alike, and a wand may hold only the first).
         */
        public final int vis;

        /** The research key that unlocks the row, {@code ""} when it needs no research. */
        public final String research;

        /**
         * The requirements in the order the recipe stores them, each an ore-dictionary {@link String}, an
         * {@link ItemStack} copy, or {@code null} for an ore entry that has no stacks at all - the display form only;
         * the matching is done by the row's own matchers.
         */
        public final List<Object> inputs;

        private final List<Matcher> matchers;

        private ArcaneRow(ItemStack output, int vis, Map<String, Integer> cost, String research, List<Object> inputs,
                List<Matcher> matchers) {
            this.output = output;
            this.vis = vis;
            this.cost = cost;
            this.research = research;
            this.inputs = Collections.unmodifiableList(inputs);
            this.matchers = matchers;
        }

        /**
         * Whether the offered items satisfy this row: <b>counted in items, never in stacks</b>, exactly as
         * {@code PeBotaniaRecipes.PatternRecipe.matches} counts them. One requirement takes one item, so a stack of
         * {@code k} contributes {@code k} items. The dialect is strict: a {@code null} entry ends the offer, an item no
         * requirement takes refuses the row, and an item left over once every requirement is satisfied refuses it too.
         */
        public boolean matches(List<ItemStack> offered) {
            return pe$plan(offered) != null;
        }

        /**
         * <b>The first requirement nothing on the table satisfies</b>, as the text {@link Matcher#pe$requirement()} builds -
         * or {@code null} when every one of them has a candidate. Diagnostic only: it asks "does any offered stack meet
         * this requirement", the same {@link Matcher#pe$matches} the plan uses, without the one-to-one allocation, which is
         * all a wrong pattern needs to point at the cell to re-encode.
         */
        public String pe$firstUnmatched(List<ItemStack> offered) {
            if (offered == null) return null;
            for (int i = 0; i < matchers.size(); i++) {
                final Matcher matcher = matchers.get(i);
                matcher.pe$resolve();
                boolean found = false;
                for (int slot = 0; slot < offered.size() && !found; slot++) {
                    found = matcher.pe$matches(offered.get(slot));
                }
                if (!found) return matcher.pe$requirement();
            }
            return null;
        }

        /**
         * Takes one craft out of the offered items: <b>exactly one item</b> for each plan entry
         * {@link #matches(List)} matched, or nothing at all when the row does not apply. Atomic - {@link #pe$plan(List)}
         * decides and writes nothing, so a refused offer leaves every stack exactly as it was. A stack that reaches
         * {@code 0} stays in the list; the caller owns the list's shape.
         */
        public boolean consume(List<ItemStack> offered) {
            final int[] plan = pe$plan(offered);
            if (plan == null) return false;
            for (int i = 0; i < plan.length; i++) {
                final ItemStack stack = offered.get(plan[i]);
                if (stack != null && stack.stackSize > 0) stack.stackSize--;
            }
            return true;
        }

        /**
         * The one matching core both {@link #matches(List)} and {@link #consume(List)} read: the shared
         * {@link PeThaumcraftRecipes#pe$plan(List, List)} over this row's own matchers, so the arcane and the infusion
         * rows count items the same way and only one copy of that rule exists. Decides only, writes nothing.
         */
        private int[] pe$plan(List<ItemStack> offered) {
            return PeThaumcraftRecipes.pe$plan(matchers, offered);
        }
    }

    /**
     * One row of the crucible: the output, the research that unlocks it, the aspects one craft boils away, and the
     * catalyst the aspects are boiled in. Nothing here names a Thaumcraft type.
     */
    public static final class CrucibleRow {

        /** The stack the crucible produces, size and metadata as the mod registered it, as a copy. */
        public final ItemStack output;

        /** The research key that unlocks the row, {@code ""} when it needs no research ({@code CrucibleRecipe.key}). */
        public final String research;

        /** The aspects one craft consumes, keyed {@code Aspect.getTag()}, read off the recipe and never mutated. */
        public final Map<String, Integer> aspects;

        /** The catalyst in the shape the recipe stores it: an {@link ItemStack} copy, or a list of them. */
        public final Object catalyst;

        private final ItemStack catalystStack;
        private final List<ItemStack> catalystOres;

        private CrucibleRow(ItemStack output, String research, Map<String, Integer> aspects, ItemStack catalystStack,
                List<ItemStack> catalystOres) {
            this.output = output;
            this.research = research;
            this.aspects = aspects;
            this.catalystStack = catalystStack;
            this.catalystOres = catalystOres;
            this.catalyst = catalystStack != null ? catalystStack : catalystOres;
        }

        /**
         * Whether this row's catalyst is the offered stack, under the mod's own comparison: a single catalyst by item,
         * damage and crafting tags ({@code ThaumcraftApiHelper.itemMatches}, used by {@code CrucibleRecipe} at
         * {@code :64}), an ore catalyst against every entry it was resolved into ({@code :68-69}). {@code false} for a
         * {@code null} stack and for an ore catalyst whose list is empty - a name registered after the recipe was built
         * can never fill that list again, because the constructor kept the list and not the name
         * ({@code CrucibleRecipe.java:26-28}).
         */
        public boolean catalystMatches(ItemStack cat) {
            if (cat == null) return false;
            if (catalystStack != null) return ThaumcraftApiHelper.itemMatches(catalystStack, cat, false);
            for (ItemStack ore : catalystOres) {
                if (ThaumcraftApiHelper.itemMatches(ore, cat, false)) return true;
            }
            return false;
        }

        /**
         * Whether an available aspect pool covers what one craft needs, keyed the same way {@link #aspects} is. An empty
         * requirement is covered by any pool, including an empty one; an aspect the pool does not list counts as
         * {@code 0}, so a caller needs to offer only what it actually has.
         */
        public boolean atmosphereOk(Map<String, Integer> pool) {
            if (aspects.isEmpty()) return true;
            if (pool == null) return false;
            for (Map.Entry<String, Integer> entry : aspects.entrySet()) {
                final Integer have = pool.get(entry.getKey());
                if (have == null || have.intValue() < entry.getValue().intValue()) return false;
            }
            return true;
        }
    }

    /**
     * One row of the infusion altar: the centre stack it is cast on, the exact components drawn around it, the aspects
     * they cost, the instability the recipe declared, the research that unlocks it, and the output in one of the two
     * shapes the mod itself uses. Nothing here names a Thaumcraft type.
     *
     * <p><b>The output has two shapes and they are not interchangeable.</b> {@code InfusionRecipe.getRecipeOutput}
     * returns an {@link Object}: an {@link ItemStack} means the centre is <b>replaced</b> by it, while an
     * {@code Object[]{String label, Object value}} means the centre is <b>kept</b> and a value is written into its NBT
     * under that label ({@code InfusionRecipe.java:99-101} hands back the field either way). The two are therefore
     * carried apart - {@link #nbtPatch} says which one this row is, {@link #label} and {@link #product} carry the two
     * halves - because "replace" and "patch" are different writes, and a caller that swapped them would either swallow
     * the centre or overwrite the centre's own tag.</p>
     *
     * <p><b>Its own matching dialect.</b> {@link #centerMatches(ItemStack)} is the mod's comparison for the centre
     * ({@code InfusionRecipe.matches}, {@code :36-47}: item, wildcard damage, crafting tags), and
     * {@link #componentsMatch(List)} is <b>multiset equality in items</b>: the components are an exact list that may
     * repeat, so two of one item and one of another is a different recipe from one of each, and an offer must hold
     * exactly those items and nothing else.</p>
     */
    public static final class InfusionRow {

        /** The centre stack as the mod registered it, as a copy; its damage may be {@code 32767} (wildcard). */
        public final ItemStack center;

        /** The components in registration order, as copies; may repeat, and an empty array is a recipe with none. */
        public final ItemStack[] components;

        /** The aspects one craft costs, keyed {@code Aspect.getTag()}, immutable and possibly empty. */
        public final Map<String, Integer> aspects;

        /** The instability (risk) the recipe declared, exactly as registered - {@code 0} is a stable recipe. */
        public final int instability;

        /** The research key that unlocks the row, {@code ""} when it needs no research. */
        public final String research;

        /** True when the output is an NBT patch on the centre rather than a replacement stack. */
        public final boolean nbtPatch;

        /** The NBT label of the patch, or {@code ""} when {@link #nbtPatch} is false. */
        public final String label;

        /** The stack the row writes: the replacement when {@link #nbtPatch} is false, else the patch's own value. */
        public final ItemStack product;

        private final Matcher centerMatcher;
        private final List<Matcher> componentMatchers;

        private InfusionRow(ItemStack center, ItemStack[] components, Map<String, Integer> aspects, int instability,
                String research, boolean nbtPatch, String label, ItemStack product, Matcher centerMatcher,
                List<Matcher> componentMatchers) {
            this.center = center;
            this.components = components;
            this.aspects = aspects;
            this.instability = instability;
            this.research = research;
            this.nbtPatch = nbtPatch;
            this.label = label;
            this.product = product;
            this.centerMatcher = centerMatcher;
            this.componentMatchers = componentMatchers;
        }

        /**
         * Whether this row is cast on the offered stack, under the mod's own comparison for the centre
         * ({@code InfusionRecipe.matches}, {@code :42-47}): the item, the damage - where a requirement of {@code 32767}
         * is the wildcard, which is what the mod stores for a centre registered with a {@code Block} - and the crafting
         * tags when the requirement carries any. {@code false} for a {@code null} stack.
         */
        public boolean centerMatches(ItemStack offered) {
            return centerMatcher.pe$matches(offered);
        }

        /**
         * Whether the offered items are <b>exactly</b> this row's components: counted in items, never in stacks, so a
         * stack of {@code 3} carries three of them and a component registered twice needs two. The rule is the mod's own
         * ({@code InfusionRecipe.matches}, {@code :54-69}): one component takes one offered item, an item the recipe does
         * not take refuses the row, and an item left over once every component is satisfied refuses it too.
         *
         * <p><b>Atomic, and it takes nothing.</b> A refused offer leaves every stack exactly as it was, and a matched one
         * leaves it as it was as well - consumption belongs to the caller, which is also why a container item a component
         * carries is never swallowed here.</p>
         */
        public boolean componentsMatch(List<ItemStack> offered) {
            return PeThaumcraftRecipes.pe$plan(componentMatchers, offered) != null;
        }
    }
}
