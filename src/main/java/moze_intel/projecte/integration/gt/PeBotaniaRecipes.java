package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import moze_intel.projecte.integration.Integration;

import vazkii.botania.api.BotaniaAPI;
import vazkii.botania.api.recipe.RecipeElvenTrade;
import vazkii.botania.api.recipe.RecipeManaInfusion;
import vazkii.botania.api.recipe.RecipePetals;
import vazkii.botania.api.recipe.RecipePureDaisy;
import vazkii.botania.api.recipe.RecipeRuneAltar;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.item.ModItems;

/**
 * <b>The Botania recipe seam for the Pure Daisy, neutral to the rest of the mod.</b> Nothing outside this class names a
 * Botania type: {@link #pe$pureDaisy()} returns the package's own {@link DaisyRecipe} rows, so a caller keeps working
 * with Botania absent. This class is loaded whether or not Botania is installed, so every public method returns its
 * neutral value when {@code Integration.botania} is {@code false}, and a {@code LinkageError} catch covers the case
 * where the flag says present but a Botania class cannot be linked yet. Nothing else is caught.
 *
 * <p><b>Checked against {@code Botania-1.12.28-GTNH-sources.jar}.</b> The recipe type is
 * {@code vazkii.botania.api.recipe.RecipePureDaisy}: constructed as {@code RecipePureDaisy(Object input, Block output,
 * int outputMeta)} ({@code :25}) and read back through {@code getInput()}, {@code getOutput()},
 * {@code getOutputMeta()} ({@code :70-80}). Its constructor admits only three input shapes - {@code null}, an
 * ore-dictionary {@link String} and a {@link Block} - and throws {@code IllegalArgumentException} for anything else
 * ({@code "input must be an oredict String or a Block."}, {@code :30-31}); an {@link ItemStack} or {@link net.minecraft.item.Item}
 * input therefore cannot occur, but {@link DaisyRecipe#matches(ItemStack)} still understands a stack input as a
 * fallback. The daisy matches a block input by identity, ignoring metadata ({@code :38-39}), and an ore-dictionary
 * input through {@code OreDictionary.getOres(entry, false)} plus {@code OreDictionary.itemMatches} ({@code :46-57}).
 * The recipe list is {@code BotaniaAPI.pureDaisyRecipes} ({@code BotaniaAPI.java:74}), filled by
 * {@code registerPureDaisyRecipe} ({@code :407-410}); it is a plain {@code ArrayList}, so its size is the only change
 * signal Botania offers.
 *
 * <p><b>A running registry, read on a shelf life.</b> Every table this class publishes is live state a pack may mutate
 * at any time: rows appended after our first read, a row replaced in place at an unchanged size, an ore-dictionary
 * entry populated later. So a snapshot is given a shelf life of {@link #PE_REFRESH_MS} rather than being treated as
 * final - a change becomes visible within that window and needs no restart, while no path re-maps a whole table per
 * call. That is the contract, not a cache miss. Beside it, an entry that was empty when the snapshot was built is
 * resolved again at match time: an unregistered name answers a frozen empty list, while a registered one answers a
 * live view of the registry's own list.
 *
 * <p><b>The three item patterns.</b> The petal apothecary ({@code BotaniaAPI.petalRecipes}, {@code BotaniaAPI.java:73}),
 * the runic altar ({@code :76}) and the elven gateway ({@code :77}) all consume an unordered bag of items: every recipe
 * is a {@code List<Object>} of ore-dictionary {@link String}s and {@link ItemStack}s whose constructor admits nothing
 * else and throws {@code IllegalArgumentException} otherwise ({@code RecipePetals.java:25-36},
 * {@code RecipeElvenTrade.java:14-25}), and each is read back through {@code getInputs()} / {@code getOutput()}
 * ({@code RecipePetals.java:88-94}, {@code RecipeElvenTrade.java:82-88}). {@code RecipeRuneAltar} adds only
 * {@code getManaUsage()} ({@code RecipeRuneAltar.java:24-26}). {@link #pe$petals()}, {@link #pe$runeAltar()} and
 * {@link #pe$elvenTrade()} publish those three tables as {@link PatternRecipe} rows, so a machine that can hold any of
 * them reads one shape.
 *
 * <p><b>The mana pool.</b> {@code BotaniaAPI.manaInfusionRecipes} ({@code BotaniaAPI.java:75}) is one list holding all
 * three kinds of pool row, told apart by two flags and never by name: {@code registerManaInfusionRecipe} appends
 * ({@code :434-437}), while {@code registerManaAlchemyRecipe} and {@code registerManaConjurationRecipe} insert at index
 * zero ({@code :445-449}, {@code :457-461}) so a catalyst row is met before an older plain row on the same input. The
 * pool walks that list once and acts on the first row it meets, then stops ({@code TilePool.java:142-159}), so the
 * order is the matching rule. {@code RecipeManaInfusion} keeps one input ({@code RecipeManaInfusion.java:26-30}) and
 * admits only an {@link ItemStack} or an ore-dictionary {@link String} - anything else falls through to {@code false}
 * ({@code :32-55}); it compares exactly one offered stack, and adopts the offered damage when its own damage is the
 * {@code Short.MAX_VALUE} wildcard ({@code :35-36}, {@code :46-47}). {@link #pe$manaInfusion()} and
 * {@link #pe$manaAlchemy()} publish the two tables a chamber selects, each row carrying its own
 * {@code getManaToConsume()} ({@code :81-82}) undiscounted.
 *
 * <p><b>The two machines without a recipe class.</b> Terrasteel has no recipe object: {@code areItemsValid}
 * ({@code TileTerraPlate.java:139-163}) demands exactly three single items of {@code ModItems.manaResource} with
 * metadata {@code 0}, {@code 1} and {@code 2} ({@code :143-163}) in no particular order, and the plate burns
 * {@code MAX_MANA} ({@code TileTerraPlate.java:36}, half of {@code TilePool.java:62}) before it does so. The elven
 * gateway spends {@code 75000} mana at the tick its portal opens ({@code TileAlfPortal.java:415}). Both rules are
 * published as data ({@link #pe$terrasteelInputs()}, {@link #PE_TERRASTEEL_MANA}, {@link #PE_ELVEN_OPEN_MANA}) so no
 * caller repeats a metadata or a mana figure.
 *
 * <p><b>The four machines, as kinds.</b> {@link #pe$machineKind(ItemStack)} answers one of the {@code PE_MACHINE_*}
 * constants for a stack holding one of the four blocks ({@code ModBlocks.altar} {@code ModBlocks.java:182},
 * {@code runeAltar} {@code :188}, {@code alfPortal} {@code :206}, {@code terraPlate} {@code :226}), by block-item
 * identity, and {@code 0} for anything else without reading a recipe table.
 */
public final class PeBotaniaRecipes {

    private PeBotaniaRecipes() {}

    private static List<DaisyRecipe> pe$cache = Collections.emptyList();
    private static int pe$cacheSize = -1;
    private static int pe$cacheVersion = -1;
    private static int pe$cacheEpoch;
    private static int pe$version;

    /**
     * How long a snapshot of a Botania recipe table is served before the running registry is read again: two seconds.
     * Neither the list size nor {@link #pe$invalidate()} notices a row replaced in place, so the snapshot is given a
     * shelf life instead; two seconds makes such a row visible before the next craft, and re-mapping a few dozen rows
     * once per two seconds is nothing beside the calls this seam serves.
     */
    private static final long PE_REFRESH_MS = 2000L;

    private static long pe$epochAt;
    private static int pe$epoch;

    /**
     * The generation a snapshot belongs to, advanced at most once per {@link #PE_REFRESH_MS} so that every snapshot
     * taken before the last lapse is stale at once. A snapshot is current only while its size, the version counter and
     * this value are all unchanged, which is what makes an in-place row replacement expire on its own.
     */
    private static int pe$epoch() {
        final long now = System.currentTimeMillis();
        if (now - pe$epochAt < PE_REFRESH_MS) return pe$epoch;
        pe$epochAt = now;
        pe$epoch++;
        return pe$epoch;
    }

    /**
     * Botania's Pure Daisy conversions in registration order, immutable, or an empty list when Botania is absent. The
     * snapshot is rebuilt when the size of {@code BotaniaAPI.pureDaisyRecipes} changes, when the version counter is
     * bumped by {@link #pe$invalidate()}, or when it is older than {@link #PE_REFRESH_MS}.
     */
    public static List<DaisyRecipe> pe$pureDaisy() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipePureDaisy> recipes = BotaniaAPI.pureDaisyRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$cacheSize && pe$version == pe$cacheVersion && epoch == pe$cacheEpoch) return pe$cache;
            final List<DaisyRecipe> mapped = new ArrayList<DaisyRecipe>(size);
            for (RecipePureDaisy recipe : recipes) {
                final DaisyRecipe daisy = pe$map(recipe);
                if (daisy != null) mapped.add(daisy);
            }
            pe$cache = Collections.unmodifiableList(mapped);
            pe$cacheSize = size;
            pe$cacheVersion = pe$version;
            pe$cacheEpoch = epoch;
            return pe$cache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /** Drops the cached snapshot, so the next {@link #pe$pureDaisy()} call maps Botania's list again. */
    static void pe$invalidate() {
        pe$version++;
    }

    /** Maps one Botania recipe, or {@code null} when its input or output has no stack representation. */
    private static DaisyRecipe pe$map(RecipePureDaisy recipe) {
        if (recipe == null) return null;
        final Object source = recipe.getInput();
        final ItemStack input = pe$input(source);
        if (input == null) return null;
        final Block output = recipe.getOutput();
        if (output == null) return null;
        return new DaisyRecipe(input, new ItemStack(output, 1, recipe.getOutputMeta()), source);
    }

    /**
     * The representative input stack of an admitted recipe input: the block's own item, the recipe's stack, or the
     * first ore-dictionary entry. {@code null} for a {@code null} or unrecognised input and for an ore-dictionary
     * entry that has no entries registered yet - such a recipe could never match anything.
     */
    private static ItemStack pe$input(Object source) {
        if (source instanceof Block) return new ItemStack((Block) source, 1, 0);
        if (source instanceof ItemStack) return ((ItemStack) source).copy();
        if (source instanceof String) {
            final List<ItemStack> ores = OreDictionary.getOres((String) source, false);
            return ores.isEmpty() ? null : ores.get(0).copy();
        }
        return null;
    }

    /** One Pure Daisy conversion: the stack that triggers it, and the block it turns into. */
    public static final class DaisyRecipe {

        /** A representative input stack, as described by {@link #matches(ItemStack)}. */
        public final ItemStack input;

        /** The block the daisy places, as a stack of size one carrying the recipe's metadata. */
        public final ItemStack output;

        private final Object source;

        private DaisyRecipe(ItemStack input, ItemStack output, Object source) {
            this.input = input;
            this.output = output;
            this.source = source;
        }

        /**
         * Whether the stack is this recipe's input, under the same rules the daisy applies to a placed block: a block
         * input matches every metadata of that block, an ore-dictionary input matches its entries, and a stack input
         * matches by item and damage.
         */
        public boolean matches(ItemStack stack) {
            if (stack == null || stack.getItem() == null) return false;
            if (source instanceof Block) return Block.getBlockFromItem(stack.getItem()) == source;
            if (source instanceof String) {
                for (ItemStack ore : OreDictionary.getOres((String) source, false)) {
                    if (OreDictionary.itemMatches(ore, stack, false)) return true;
                }
                return false;
            }
            return source instanceof ItemStack && OreDictionary.itemMatches((ItemStack) source, stack, false);
        }
    }

    /** Mana the elven gateway spends at the tick its portal opens ({@code TileAlfPortal.java:415}): one trade cycle. */
    public static final int PE_ELVEN_OPEN_MANA = 75000;

    /**
     * Mana the terrasteel plate fills before it consumes its three items: {@code TileTerraPlate.MAX_MANA}
     * ({@code TileTerraPlate.java:36}), half of {@code TilePool.MAX_MANA = 1000000} ({@code TilePool.java:62}).
     */
    public static final int PE_TERRASTEEL_MANA = 500000;

    /** No machine: not one of the four blocks below, {@code null}, or Botania absent. */
    public static final int PE_MACHINE_NONE = 0;

    /** The petal apothecary, {@code ModBlocks.altar} ({@code ModBlocks.java:182}). */
    public static final int PE_MACHINE_PETAL_APOTHECARY = 1;

    /** The elven gateway's core block, {@code ModBlocks.alfPortal} ({@code ModBlocks.java:206}). */
    public static final int PE_MACHINE_ELVEN_GATEWAY = 2;

    /** The runic altar, {@code ModBlocks.runeAltar} ({@code ModBlocks.java:188}). */
    public static final int PE_MACHINE_RUNE_ALTAR = 3;

    /** The terrasteel plate, {@code ModBlocks.terraPlate} ({@code ModBlocks.java:226}). */
    public static final int PE_MACHINE_TERRA_PLATE = 4;

    private static List<PatternRecipe> pe$petalCache = Collections.emptyList();
    private static int pe$petalSize = -1;
    private static int pe$petalVersion = -1;
    private static int pe$petalEpoch;

    private static List<PatternRecipe> pe$runeCache = Collections.emptyList();
    private static int pe$runeSize = -1;
    private static int pe$runeVersion = -1;
    private static int pe$runeEpoch;

    private static List<PatternRecipe> pe$elvenCache = Collections.emptyList();
    private static int pe$elvenSize = -1;
    private static int pe$elvenVersion = -1;
    private static int pe$elvenEpoch;

    private static List<PatternRecipe> pe$infusionCache = Collections.emptyList();
    private static int pe$infusionSize = -1;
    private static int pe$infusionVersion = -1;
    private static int pe$infusionEpoch;

    private static List<PatternRecipe> pe$alchemyCache = Collections.emptyList();
    private static int pe$alchemySize = -1;
    private static int pe$alchemyVersion = -1;
    private static int pe$alchemyEpoch;

    /**
     * The petal apothecary's flower patterns in registration order, immutable, or an empty list when Botania is absent.
     * Every row carries {@code 0} mana. The snapshot is rebuilt when the size of {@code BotaniaAPI.petalRecipes}
     * changes, when the version counter is bumped by {@code pe$invalidate()}, or when it is older than
     * {@link #PE_REFRESH_MS}.
     */
    public static List<PatternRecipe> pe$petals() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipePetals> recipes = BotaniaAPI.petalRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$petalSize && pe$version == pe$petalVersion && epoch == pe$petalEpoch) return pe$petalCache;
            final List<PatternRecipe> mapped = new ArrayList<PatternRecipe>(size);
            for (RecipePetals recipe : recipes) {
                final PatternRecipe row = recipe == null ? null : pe$pattern(recipe.getOutput(), recipe.getInputs(), 0, true);
                if (row != null) mapped.add(row);
            }
            pe$petalCache = Collections.unmodifiableList(mapped);
            pe$petalSize = size;
            pe$petalVersion = pe$version;
            pe$petalEpoch = epoch;
            return pe$petalCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The runic altar's patterns in registration order, immutable, or an empty list when Botania is absent. Every row
     * carries that recipe's own {@code getManaUsage()}. Rebuilt like {@link #pe$petals()}, against
     * {@code BotaniaAPI.runeAltarRecipes}.
     */
    public static List<PatternRecipe> pe$runeAltar() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipeRuneAltar> recipes = BotaniaAPI.runeAltarRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$runeSize && pe$version == pe$runeVersion && epoch == pe$runeEpoch) return pe$runeCache;
            final List<PatternRecipe> mapped = new ArrayList<PatternRecipe>(size);
            for (RecipeRuneAltar recipe : recipes) {
                final PatternRecipe row = recipe == null ? null
                        : pe$pattern(recipe.getOutput(), recipe.getInputs(), recipe.getManaUsage(), true);
                if (row != null) mapped.add(row);
            }
            pe$runeCache = Collections.unmodifiableList(mapped);
            pe$runeSize = size;
            pe$runeVersion = pe$version;
            pe$runeEpoch = epoch;
            return pe$runeCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The elven gateway's trade patterns in registration order, immutable, or an empty list when Botania is absent.
     * Every row carries {@link #PE_ELVEN_OPEN_MANA}, the cost of the portal opening that admits the trade. Rebuilt like
     * {@link #pe$petals()}, against {@code BotaniaAPI.elvenTradeRecipes}.
     */
    public static List<PatternRecipe> pe$elvenTrade() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipeElvenTrade> recipes = BotaniaAPI.elvenTradeRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$elvenSize && pe$version == pe$elvenVersion && epoch == pe$elvenEpoch) return pe$elvenCache;
            final List<PatternRecipe> mapped = new ArrayList<PatternRecipe>(size);
            for (RecipeElvenTrade recipe : recipes) {
                final PatternRecipe row = recipe == null ? null
                        : pe$pattern(recipe.getOutput(), recipe.getInputs(), PE_ELVEN_OPEN_MANA, false);
                if (row != null) mapped.add(row);
            }
            pe$elvenCache = Collections.unmodifiableList(mapped);
            pe$elvenSize = size;
            pe$elvenVersion = pe$version;
            pe$elvenEpoch = epoch;
            return pe$elvenCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The mana pool's plain infusions in list order, immutable, or an empty list when Botania is absent: the rows that
     * neither flag claims, i.e. {@code !isAlchemy()} ({@code RecipeManaInfusion.java:61-62}) and {@code !isConjuration()}
     * ({@code :69-70}). Every row carries that recipe's own {@code getManaToConsume()} ({@code :81-82}), undiscounted -
     * a caller applying a catalyst discount owns that decision. Rebuilt like {@link #pe$petals()}, against
     * {@code BotaniaAPI.manaInfusionRecipes} ({@code BotaniaAPI.java:75}).
     *
     * <p>A conjuration row is skipped even though {@code isAlchemy()} is {@code false} for it, because the pool runs it
     * only with a conjuration catalyst below ({@code !recipe.isConjuration() || conjuration},
     * {@code TilePool.java:143}): publishing it here would hand a plain chamber a craft Botania requires a catalyst
     * for, and eleven such rows exist ({@code ModManaConjurationRecipes.java:40-47}).
     */
    public static List<PatternRecipe> pe$manaInfusion() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipeManaInfusion> recipes = BotaniaAPI.manaInfusionRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$infusionSize && pe$version == pe$infusionVersion && epoch == pe$infusionEpoch)
                return pe$infusionCache;
            final List<PatternRecipe> mapped = new ArrayList<PatternRecipe>(size);
            for (RecipeManaInfusion recipe : recipes) {
                final PatternRecipe row = pe$infusion(recipe, false);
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
     * The mana pool's alchemy infusions in list order, immutable, or an empty list when Botania is absent: the rows
     * {@code isAlchemy()} claims ({@code RecipeManaInfusion.java:61-62}) and {@code isConjuration()} does not
     * ({@code :69-70}), so every row here is one an alchemy catalyst admits ({@code TilePool.java:143}). Mana follows
     * the same rule as {@link #pe$manaInfusion()}: each row's own {@code getManaToConsume()}, no discount applied.
     * Rebuilt like {@link #pe$petals()}, against {@code BotaniaAPI.manaInfusionRecipes}.
     */
    public static List<PatternRecipe> pe$manaAlchemy() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final List<RecipeManaInfusion> recipes = BotaniaAPI.manaInfusionRecipes;
            final int size = recipes.size();
            final int epoch = pe$epoch();
            if (size == pe$alchemySize && pe$version == pe$alchemyVersion && epoch == pe$alchemyEpoch)
                return pe$alchemyCache;
            final List<PatternRecipe> mapped = new ArrayList<PatternRecipe>(size);
            for (RecipeManaInfusion recipe : recipes) {
                final PatternRecipe row = pe$infusion(recipe, true);
                if (row != null) mapped.add(row);
            }
            pe$alchemyCache = Collections.unmodifiableList(mapped);
            pe$alchemySize = size;
            pe$alchemyVersion = pe$version;
            pe$alchemyEpoch = epoch;
            return pe$alchemyCache;
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * One mana-infusion row for the table its catalyst flags select, or {@code null} when the recipe belongs to the
     * other table, needs the conjuration catalyst, or has an input or output with no stack representation. The row has
     * exactly one requirement, because {@code RecipeManaInfusion} stores one input ({@code :26-30}, {@code :73-74}); it
     * is a lenient row that admits the wildcard-damage dialect, since the pool compares a single offered stack and never
     * sees a surplus or a gap ({@code :32-55}).
     */
    private static PatternRecipe pe$infusion(RecipeManaInfusion recipe, boolean alchemy) {
        if (recipe == null || recipe.isAlchemy() != alchemy || recipe.isConjuration()) return null;
        final ItemStack output = recipe.getOutput();
        if (output == null) return null;
        final Matcher matcher = pe$matcher(recipe.getInput());
        if (matcher == null) return null;
        final List<Object> inputs = new ArrayList<Object>(1);
        inputs.add(matcher.pe$describe());
        final List<Matcher> matchers = new ArrayList<Matcher>(1);
        matchers.add(matcher);
        return new PatternRecipe(output.copy(), inputs, matchers, recipe.getManaToConsume(), false, true);
    }

    /**
     * The three stacks the terrasteel plate consumes, in metadata order {@code 0}, {@code 1}, {@code 2} of
     * {@code ModItems.manaResource} - one each of mana steel ingot, mana pearl and mana diamond
     * ({@code TileTerraPlate.java:143-163}) - or an empty list when Botania is absent. Each stack is size one, as
     * {@code areItemsValid} requires ({@code :148-149}).
     */
    public static List<ItemStack> pe$terrasteelInputs() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            final Item resource = ModItems.manaResource;
            if (resource == null) return Collections.emptyList();
            final List<ItemStack> inputs = new ArrayList<ItemStack>(3);
            inputs.add(new ItemStack(resource, 1, 0));
            inputs.add(new ItemStack(resource, 1, 1));
            inputs.add(new ItemStack(resource, 1, 2));
            return Collections.unmodifiableList(inputs);
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * <b>The stack the terrasteel plate creates</b> when its three items are consumed: one {@code ModItems.manaResource}
     * of metadata {@code 4}, exactly the stack {@code TileTerraPlate} builds as it finishes
     * ({@code new ItemStack(ModItems.manaResource, 1, 4)}), or {@code null} when Botania is absent. Published as data
     * beside {@link #pe$terrasteelInputs()} and {@link #PE_TERRASTEEL_MANA} so no caller repeats a metadata: the plate has
     * no recipe object, and its three facts - three inputs, one product, one mana bill - all belong here.
     */
    public static ItemStack pe$terrasteelOutput() {
        if (!Integration.botania) return null;
        try {
            final Item resource = ModItems.manaResource;
            return resource == null ? null : new ItemStack(resource, 1, 4);
        } catch (LinkageError absent) {
            return null;
        }
    }

    /**
     * Which of the four machines the stack places, by block-item identity, or {@link #PE_MACHINE_NONE} for anything
     * else, for {@code null}, and when Botania is absent. Reads no recipe table.
     */
    public static int pe$machineKind(ItemStack stack) {
        if (stack == null) return PE_MACHINE_NONE;
        final Item item = stack.getItem();
        if (item == null || !Integration.botania) return PE_MACHINE_NONE;
        try {
            if (item == Item.getItemFromBlock(ModBlocks.altar)) return PE_MACHINE_PETAL_APOTHECARY;
            if (item == Item.getItemFromBlock(ModBlocks.alfPortal)) return PE_MACHINE_ELVEN_GATEWAY;
            if (item == Item.getItemFromBlock(ModBlocks.runeAltar)) return PE_MACHINE_RUNE_ALTAR;
            if (item == Item.getItemFromBlock(ModBlocks.terraPlate)) return PE_MACHINE_TERRA_PLATE;
            return PE_MACHINE_NONE;
        } catch (LinkageError absent) {
            return PE_MACHINE_NONE;
        }
    }

    /**
     * One row of a pattern table, or {@code null} when its output is missing, it has no input at all, or an input is
     * neither an ore-dictionary {@link String} nor an {@link ItemStack}. Such a row cannot be described and is skipped.
     */
    private static PatternRecipe pe$pattern(ItemStack output, List<Object> inputs, int mana, boolean exact) {
        if (output == null || inputs == null || inputs.isEmpty()) return null;
        final List<Object> described = new ArrayList<Object>(inputs.size());
        final List<Matcher> matchers = new ArrayList<Matcher>(inputs.size());
        for (Object input : inputs) {
            final Matcher matcher = pe$matcher(input);
            if (matcher == null) return null;
            matchers.add(matcher);
            described.add(matcher.pe$describe());
        }
        return new PatternRecipe(output.copy(), described, matchers, mana, exact);
    }

    /** The matcher for one admitted input, or {@code null} for a shape Botania's constructor would have rejected. */
    private static Matcher pe$matcher(Object input) {
        if (input instanceof String) return new Matcher((String) input);
        if (input instanceof ItemStack) return new Matcher((ItemStack) input);
        return null;
    }

    /** Set by the first late ore-dictionary resolution that succeeds; see {@link #pe$noteLateOre(String)}. */
    private static boolean pe$lateOreNoted;

    /**
     * The one diagnostic line the late ore-dictionary resolution ever writes: the first time an entry that was empty
     * when the snapshot was built turns out to have stacks, which is the signature of a registry populated after our
     * first read. Once only, so a paste carries the cause without a line per craft, and nothing is written at all while
     * an entry stays empty - a name the pack never registers is a misconfiguration, not an event.
     */
    private static void pe$noteLateOre(String ore) {
        if (pe$lateOreNoted) return;
        pe$lateOreNoted = true;
        PEDiagnostics.mark("botania oreDictionary entry resolved late: " + ore);
    }

    /**
     * One input requirement. An ore-dictionary entry resolves {@code OreDictionary.getOres(entry, false)} when the
     * matcher is built and keeps that answer, so a comparison never rebuilds it - except that an answer which is still
     * empty at match time is resolved again, once per match call. The two shapes of that answer are why: a name nothing
     * has registered yet answers the shared empty-list constant ({@code OreDictionary.java:396-401}), which can never
     * fill itself in, while a registered name answers a live view of the registry's own list ({@code :446-456}), which
     * does. Keeping an empty answer forever is therefore wrong in one case and pointless in the other.
     */
    private static final class Matcher {

        private final String ore;
        private final ItemStack stack;

        /** Empty while this matcher's entry has no stacks yet; replaced only by a later non-empty resolution. */
        private List<ItemStack> ores;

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

        /**
         * Replaces an empty entry with a fresh answer from the OreDictionary when there is one, and does nothing at all
         * otherwise - neither caching an empty answer nor reporting it. Called once per match call from
         * {@link PatternRecipe#pe$plan(List)}, never per offered stack: an entry that is still empty leaves the matcher
         * exactly as it was, so a later call asks again and a late registration heals the row without a restart.
         */
        private void pe$resolve() {
            if (ore == null || !ores.isEmpty()) return;
            final List<ItemStack> resolved = OreDictionary.getOres(ore, false);
            if (resolved.isEmpty()) return;
            ores = resolved;
            pe$noteLateOre(ore);
        }

        private Object pe$describe() {
            return stack != null ? stack.copy() : ore;
        }

        /**
         * A stack input by item and damage ({@code RecipePetals.java:84-86}), an ore-dictionary input through
         * {@code OreDictionary.itemMatches} with the entry as its target, so the entry's own wildcard damage applies
         * ({@code RecipeElvenTrade.java:46}). A {@code wildcard} row additionally accepts any damage for a stack input
         * registered at {@code Short.MAX_VALUE} ({@code RecipeManaInfusion.java:35-36}).
         */
        private boolean pe$matches(ItemStack offered, boolean wildcard) {
            if (stack != null) {
                return stack.getItem() == offered.getItem() && (stack.getItemDamage() == offered.getItemDamage()
                        || (wildcard && stack.getItemDamage() == Short.MAX_VALUE));
            }
            for (ItemStack entry : ores) {
                if (OreDictionary.itemMatches(entry, offered, false)) return true;
            }
            return false;
        }
    }

    /**
     * One pattern of a Botania machine that consumes an unordered bag of items: the output, the ordered input
     * requirements, and the mana one craft costs. Nothing here names a Botania type.
     */
    public static final class PatternRecipe {

        /** The stack the machine produces, size and metadata as Botania registered it, as a copy. */
        public final ItemStack output;

        /**
         * The ordered inputs as Botania stores them, each an ore-dictionary {@link String} or an {@link ItemStack}
         * copy - the same shape {@code RecipePetals.getInputs()} reports ({@code RecipePetals.java:88-90}).
         */
        public final List<Object> inputs;

        /** The mana the machine spends on one craft, {@code 0} where the machine spends none per craft. */
        public final int mana;

        private final List<Matcher> matchers;
        private final boolean exact;
        private final boolean wildcard;

        private PatternRecipe(ItemStack output, List<Object> inputs, List<Matcher> matchers, int mana, boolean exact) {
            this(output, inputs, matchers, mana, exact, false);
        }

        /**
         * The dialect-carrying constructor. {@code wildcard} is the third input dialect beside {@code exact} and
         * lenient: a mana-infusion row admits an input registered at {@code Short.MAX_VALUE} as "any damage"
         * ({@code RecipeManaInfusion.java:35-36}), while a petal, rune-altar or elven row never does.
         */
        private PatternRecipe(ItemStack output, List<Object> inputs, List<Matcher> matchers, int mana, boolean exact,
                boolean wildcard) {
            this.output = output;
            this.inputs = Collections.unmodifiableList(inputs);
            this.matchers = matchers;
            this.mana = mana;
            this.exact = exact;
            this.wildcard = wildcard;
        }

        /**
         * Whether the offered items satisfy this recipe, under the semantics of the table the row came from.
         *
         * <p><b>Counted in items, never in stacks.</b> One matcher takes exactly one item, so a stack of size {@code k}
         * offers {@code k} chances to satisfy {@code k} matchers - which is the only shape that can work, because AE2
         * hands a machine the pattern's <i>condensed</i> inputs ({@code ICraftingPatternDetails.getCondensedInputs()}:
         * identical items collapse into one stack whose size is the count). A recipe needing four white petals therefore
         * arrives as a single stack of four, and one needing a petal and three tulips as a stack of one and a stack of
         * three; a matcher-per-stack reading could never place more than one of them.
         *
         * <p>The bag is unordered, and neither source compares order. A {@code null} entry is a gap: in an exact row it
         * ends the offer, as a null slot ends {@code RecipePetals.matches} ({@code RecipePetals.java:41-44}), and in an
         * elven row it is skipped ({@code RecipeElvenTrade.java:31-34}). An exact row fails on an offered <i>item</i> no
         * matcher can take and on an item left over once every matcher is satisfied
         * ({@code RecipePetals.java:74-78}); an elven row ignores both and only asks that every matcher be found
         * ({@code RecipeElvenTrade.java:65-75}). A wildcard row also accepts any damage for an input registered at
         * {@code Short.MAX_VALUE}.
         */
        public boolean matches(List<ItemStack> offered) {
            return pe$plan(offered) != null;
        }

        /**
         * Takes one craft out of the offered items: <b>exactly one item</b> for each plan entry {@link #matches(List)}
         * matched, or nothing at all when the recipe does not apply. Atomic - {@link #pe$plan(List)} decides and writes
         * nothing, and only a slot that decision named is touched, so a refused offer leaves every stack exactly as it
         * was. A stack that reaches {@code 0} stays in the list; the caller owns the list's shape.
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
         * The one matching core both {@link #matches(List)} and {@link #consume(List)} read: <b>one entry per consumed
         * item</b>, holding the offered slot that item comes from - a stack matched three times appears three times -
         * or {@code null} when the recipe does not apply. Two arrays of the recipe's own size and nothing else: no copy
         * of the matcher list, no boxing, no stream, because a machine runs this once per craft it settles. The offered
         * list is only read, never written, which is what makes {@link #consume(List)} a dry run followed by a commit.
         * The gap and surplus rules are the row's own, exactly as {@link #matches(List)} documents them.
         */
        private int[] pe$plan(List<ItemStack> offered) {
            if (offered == null) return null;
            final int need = matchers.size();
            for (int i = 0; i < need; i++) matchers.get(i).pe$resolve();
            final boolean[] used = new boolean[need];
            final int[] plan = new int[need];
            int consumed = 0;
            int offeredItems = 0;
            for (int slot = 0; slot < offered.size(); slot++) {
                final ItemStack stack = offered.get(slot);
                if (stack == null) {
                    if (exact) break;
                    continue;
                }
                final int size = stack.stackSize;
                for (int item = 0; item < size; item++) {
                    offeredItems++;
                    if (consumed >= need) continue;
                    int found = -1;
                    for (int i = 0; i < need; i++) {
                        if (!used[i] && matchers.get(i).pe$matches(stack, wildcard)) {
                            found = i;
                            break;
                        }
                    }
                    if (found < 0) {
                        if (exact) return null;
                        continue;
                    }
                    used[found] = true;
                    plan[consumed++] = slot;
                }
            }
            if (consumed < need) return null;
            // An exact row admits the recipe's own bag and nothing else: an item the craft did not take refuses it.
            if (exact && offeredItems > consumed) return null;
            return plan;
        }
    }
}
