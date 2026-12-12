package moze_intel.projecte.integration.gt;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import forestry.api.apiculture.BeeManager;
import forestry.api.apiculture.IBee;
import forestry.api.apiculture.IBeeGenome;
import forestry.api.apiculture.IBeeRoot;
import forestry.api.apiculture.IAlleleBeeSpecies;
import forestry.apiculture.blocks.BlockApicultureType;
import forestry.apiculture.blocks.BlockRegistryApiculture;
import forestry.api.genetics.AlleleManager;
import forestry.api.genetics.EnumTolerance;
import forestry.api.genetics.IAllele;
import forestry.api.genetics.IAlleleArea;
import forestry.api.genetics.IAlleleFloat;
import forestry.api.genetics.IAlleleInteger;
import forestry.api.genetics.IAlleleRegistry;
import forestry.api.genetics.IAlleleSpecies;
import forestry.api.genetics.IAlleleTolerance;
import forestry.api.genetics.IChromosome;
import forestry.api.genetics.IChromosomeType;
import forestry.api.genetics.IMutation;
import forestry.api.genetics.IMutationCondition;
import forestry.core.genetics.mutations.Mutation;
import forestry.core.genetics.mutations.MutationConditionRequiresResource;
import forestry.core.genetics.mutations.MutationConditionRequiresResourceOreDict;
import forestry.plugins.PluginApiculture;

import moze_intel.projecte.integration.Integration;

/**
 * <b>The only seam between this mod's bee nests and Forestry, and the only class under {@code integration.gt} allowed to
 * import {@code forestry.*}.</b> Every public member is static and takes or returns only primitives, {@link String},
 * {@link ItemStack}, {@link List}, {@link Map} or {@link Object}, so the block side never names a Forestry type: the
 * static initialiser and every static field type here are Forestry-free, and each Forestry reference sits inside a method
 * body, which resolves on first call.
 *
 * <p><b>Nothing here reads a world.</b> A bee is an {@link ItemStack} whose whole genome lives in its own NBT
 * ({@code "Genome"}, {@code Genome.java:161}), so reading, purifying, recombining and building one are pure item
 * operations: {@code BeeHelper.getMember} builds a {@code Bee} straight from the tag ({@code BeeHelper.java:170}) and
 * {@code BeeHelper.getMemberStack} turns an individual plus a type ordinal back into a stack
 * ({@code BeeHelper.java:98}). {@code BeeHelper.getBee} ignores its world argument entirely
 * ({@code BeeHelper.java:184-190}), which is what lets the nest arithmetic run from a hatch with no greenhouse and no
 * queen in the world.</p>
 *
 * <p><b>The genome gate is the NBT, never {@code isMember}.</b> {@code Bee.readFromNBT} falls back to the default FOREST
 * genome when the tag has no {@code "Genome"} ({@code Bee.java:123-126}), so {@code getMember} answers a healthy forest
 * bee for an item that carries no genes at all - and {@code isMember} answers {@code true} for the bare bee item. Every
 * entry point below reads {@link #PE_GENOME} off the stack itself before asking Forestry anything.</p>
 *
 * <p><b>The twelve slots Forestry fills, and the one it leaves empty.</b> A branch template is an {@code IAllele[14]}
 * with only twelve entries set ({@code BeeBranchDefinition.java:149-166}); a species template adds the species allele on
 * top and nothing else ({@code BeeDefinition.java:992-994}), so slot 6 (HUMIDITY) is null in every bee template Forestry
 * builds. That is legal, not corrupt: {@code Genome.checkChromosomes} skips each chromosome listed in
 * {@code unusedChromsomes} ({@code Genome.java:34-39, 66-68}) and HUMIDITY is in that set. So the rule everywhere below
 * is the template's own shape - a slot the default template leaves empty may stay empty, and every slot it fills must
 * resolve, because {@code Genome.getActiveAllele} indexes the array with no null check ({@code Genome.java:287}) and
 * {@code checkChromosomes} rejects a missing one ({@code Genome.java:71-79}). A genome built here is a pure pair on every
 * chromosome unless the caller passes a secondary allele ({@code Chromosome.java:35-38}), which is how the six-state
 * inheritance cycle reaches a real bee without a world.</p>
 *
 * <p><b>Two layers of safety, and only two</b> - the pair {@link PeBotaniaLink} documents. {@link #pe$present()} covers
 * "Forestry is not installed"; a {@code LinkageError} catch covers the odd case where the flag says present but a class
 * cannot be linked yet. An NPE or an {@code IllegalArgumentException} raised by a real call is a bug in the caller and
 * surfaces instead of being swallowed.</p>
 *
 * <p><b>Checked against {@code ForestryMC-4.10.17-dev.jar} and {@code Forestry-4.10.17-sources}.</b> In this version
 * there is no {@code IProduct}, no {@code ITemplateManager}, no {@code Karyotype} and no {@code IAlleleSaturation}:
 * products are {@code Map<ItemStack,Float>} ({@code IAlleleBeeSpecies.getProductChances()},
 * {@code IAlleleBeeSpecies.java:32}), the chromosomes are the fourteen {@code EnumBeeChromosome} constants, and the
 * mutation table is reached through {@code ISpeciesRoot.getCombinations} / {@code getPaths}
 * ({@code SpeciesRoot.java:96-123}).</p>
 */
public final class PeBeeLink {

    /**
     * How {@code EnumBeeType} is ordered - drone, princess, queen, larvae, none. Spelled as literals because a static
     * field may not touch a Forestry class: this file has to load on a server without the mod.
     */
    public static final int PE_TYPE_DRONE = 0;
    /** The type A2 counts as one female. */
    public static final int PE_TYPE_PRINCESS = 1;
    /** The type A2 counts as one male and one female at once. */
    public static final int PE_TYPE_QUEEN = 2;
    /** "Not a bee at all", the answer {@link #pe$beeType} gives for everything that is not one. */
    public static final int PE_TYPE_NONE = 4;

    /**
     * The {@code EnumBeeChromosome} ordinals {@link #pe$alleleEffect} keys its formulas by, spelled as literals for the
     * reason {@link #PE_TYPE_DRONE} gives: a static field may not touch a Forestry class, because this file still has to
     * load on a server without the mod. The order is the API's own declaration order - SPECIES, SPEED, LIFESPAN,
     * FERTILITY, TEMPERATURE_TOLERANCE, NOCTURNAL, HUMIDITY, HUMIDITY_TOLERANCE, TOLERANT_FLYER, CAVE_DWELLING,
     * FLOWER_PROVIDER, FLOWERING, TERRITORY, EFFECT ({@code EnumBeeChromosome.java}, Forestry 4.10.17) - which is the
     * same order the port's row table {@code MTEHatchBeePort#PE_ROW_CHROMOSOME} is written against.
     */
    private static final int PE_CHROMOSOME_SPEED = 1;
    private static final int PE_CHROMOSOME_LIFESPAN = 2;
    private static final int PE_CHROMOSOME_FERTILITY = 3;
    private static final int PE_CHROMOSOME_TEMPERATURE_TOLERANCE = 4;
    private static final int PE_CHROMOSOME_HUMIDITY_TOLERANCE = 7;
    private static final int PE_CHROMOSOME_FLOWERING = 11;
    private static final int PE_CHROMOSOME_TERRITORY = 12;

    /** The NBT key Forestry writes a genome under; a stack without it carries no genes. */
    private static final String PE_GENOME = "Genome";

    /**
     * The sorted UID list already built for one chromosome ordinal, keyed by that ordinal.
     *
     * <p><b>Why it exists.</b> {@code IAlleleRegistry.getRegisteredAlleles(IChromosomeType)} walks every allele the game
     * registered and filters it by chromosome ({@code AlleleRegistry}, Forestry 4.10.17), and the answer is then sorted
     * because that order <i>is</i> what a picker's index means. The panel reads all twelve rows on every draw, so without
     * this the screen would re-scan and re-sort the registry twelve times a frame - the per-tick registry scan an earlier
     * wave removed.</p>
     *
     * <p><b>An empty answer is never stored.</b> Forestry fills that registry during mod loading, so a caller that asks
     * too early gets nothing back; remembering that nothing would hide the chromosome for the rest of the session - the
     * pickers would step through zero alleles and every apply would answer {@code PE_BEE_STATUS_NO_ALLELES} until the game
     * restarted. A missing entry simply keeps asking.</p>
     *
     * <p><b>Once an entry exists, keeping it is safe.</b> Registration only ever adds, every mod that registers an allele
     * does so from its own {@code preInit}/{@code postInit}, and no hatch can put this panel in front of a player before mod
     * loading has finished - so the first non-empty answer was taken from a registry that is already complete, and a
     * restart is the only thing that can change it. That completeness is also what makes the sorted order, and therefore
     * every saved pick, stable.</p>
     *
     * <p>Concurrent because the two sides ask from different threads (the server tick reads a pick, the client draws its
     * name). Entries are unmodifiable and published whole, and a lost race only recomputes the same list.</p>
     */
    private static final Map<Integer, List<String>> PE_ALLELE_CACHE = new ConcurrentHashMap<>();

    private PeBeeLink() {}

    /** Whether Forestry is installed in this game; {@code false} makes every method below answer its neutral value. */
    public static boolean pe$present() {
        return Integration.forestry;
    }

    /**
     * The apiary as an item, for the two bee module rows of the hatch's role rail ({@code PEGTHatchIcons}): the picture of
     * a bee module is the box a player puts the bees in.
     *
     * <p><b>Why it is here and not at the icon table.</b> The rule on this class is that nothing under
     * {@code integration.gt} but this one names a {@code forestry.*} type, so the two forestry references this answer
     * needs - the plugin's block registry and the apiary's meta - live inside this method body. The caller in
     * {@code PEGTHatchIcons} therefore only ever sees an {@link ItemStack}, and a pack without Forestry gets
     * {@code null} (the row keeps its two letters) instead of a resolution failure.</p>
     *
     * <p>The block is {@code Forestry}'s {@code apiculture} block ({@code BlockRegistryApiculture.apiculture},
     * {@code PluginApiculture.blocks}) and the meta is {@code BlockApicultureType.APIARY}'s, i.e. the plain apiary and not
     * the apiarist's chest or the bee house it shares that block with.</p>
     */
    public static ItemStack pe$apiaryIcon() {
        if (!pe$present()) return null;
        try {
            final BlockRegistryApiculture blocks = PluginApiculture.blocks;
            if (blocks == null || blocks.apiculture == null) return null;
            return new ItemStack(blocks.apiculture, 1, BlockApicultureType.APIARY.getMeta());
        } catch (LinkageError absent) {
            return null;
        }
    }

    /**
     * Whether the stack is a Forestry bee carrying a genome.
     *
     * <p>The NBT is asked first, because a gene-less bee item is indistinguishable by type alone ({@code Bee.java:123}).
     * The type is asked second, because a tree genome uses the same two NBT keys on a sapling and must not pass as a
     * bee.</p>
     */
    public static boolean pe$isBee(ItemStack stack) {
        if (!pe$present() || stack == null || stack.getItem() == null) return false;
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(PE_GENOME)) return false;
        try {
            IBeeRoot root = pe$root();
            return root != null && root.isMember(stack);
        } catch (LinkageError absent) {
            return false;
        }
    }

    /** The stack's {@code EnumBeeType} ordinal, or {@link #PE_TYPE_NONE} for anything that is not a bee. */
    public static int pe$beeType(ItemStack stack) {
        if (!pe$isBee(stack)) return PE_TYPE_NONE;
        try {
            IBeeRoot root = pe$root();
            return root == null ? PE_TYPE_NONE : root.getType(stack).ordinal();
        } catch (LinkageError absent) {
            return PE_TYPE_NONE;
        }
    }

    /** The species allele UID of the stack, or {@code null} when the stack is not a bee. */
    public static String pe$speciesUid(ItemStack stack) {
        IBee bee = pe$bee(stack);
        if (bee == null) return null;
        IBeeGenome genome = bee.getGenome();
        if (genome == null) return null;
        IAlleleSpecies species = genome.getPrimary();
        return species == null ? null : species.getUID();
    }

    /** The localized name of a bee species allele, or {@code null} when the UID names no species. */
    public static String pe$speciesName(String uid) {
        IAllele allele = pe$allele(uid);
        return allele instanceof IAlleleSpecies ? allele.getName() : null;
    }

    /** The localized name of any allele, or {@code null} when the UID is unknown to the registry. */
    public static String pe$alleleName(String uid) {
        IAllele allele = pe$allele(uid);
        return allele == null ? null : allele.getName();
    }

    /**
     * The allele's own value, written the way the GTNH wiki's trait tables write that chromosome - {@code 34:22} for a
     * lifespan, {@code x1.13} for a speed, {@code 9x6x9} for a territory - or {@code null} when the chromosome carries no
     * number a player can read.
     *
     * <p><b>Why a name is not enough.</b> A picker's index is alphabetical over UIDs, so a panel that printed only
     * {@link #pe$alleleName} would say <i>which</i> allele gets written and nothing about what it does: "Fast" and
     * "Fastest" differ by a factor no name spells out. Forestry keeps the raw number and the wiki publishes the
     * conversion from it, but the page may not do that arithmetic itself - this file is the only one allowed to name a
     * Forestry type, so the conversion lives here.</p>
     *
     * <p><b>Seven chromosomes answer a number, the rest answer {@code null} on purpose.</b> Species, humidity, nocturnal,
     * tolerant flyer, cave dwelling, flower provider and effect have no second column in the wiki's tables because their
     * name <i>is</i> the content, so they answer {@code null} and the row keeps its name alone - a wikilink's worth of
     * prose does not fit in forty pixels. Each of the seven that do carry a number is a distinct typed allele interface
     * ({@code EnumBeeChromosome.java}, Forestry 4.10.17) and that type is the guard: an allele whose shape is not what
     * its chromosome's formula expects answers {@code null} rather than a number derived from something else. Six of the
     * seven are the <b>base</b> formula, which is what the wiki's speed, flowering, fertility and territory columns
     * publish.</p>
     *
     * <p><b>Lifespan is the one that is not base, and that is what makes the column useful.</b> The table a player holds a
     * lifespan against is the GTNH wiki's own, and every row of it is the HARD rule: one cell is 27.5 s of settled queen
     * life, but HARD first multiplies the count of cells by 1.5 and rounds it up, because a count is whole - {@code 50} is
     * 75 cells ({@code 34:22}), {@code 45} is 68 ({@code 31:10}), {@code 600} is 900 ({@code 6:52:30}) - and that table is
     * the HARD one because GTNH ships bees on HARD by default. A base-mode column would answer a question nobody asked: a
     * bee the player had just looked up as {@code 34:22} would read {@code 22:55} here (50 cells, nothing multiplied), and
     * the panel would look wrong about the bee in its own slot. This class can see the mod but not the world's difficulty,
     * so the rule it prints is the one the pack it ships in actually runs.</p>
     *
     * <p>The remaining {@code null}s are all "nothing to show": a {@code null} or unknown UID (a pack change), a
     * chromosome outside the karyotype, a typed allele whose value is {@code null} (tolerance, area), and Forestry being
     * absent - the same two layers ({@link #pe$present()} and a {@code LinkageError} catch) the rest of the file
     * uses.</p>
     */
    public static String pe$alleleEffect(int chromosome, String uid) {
        IAllele allele = pe$allele(uid);
        if (allele == null) return null;
        try {
            switch (chromosome) {
                case PE_CHROMOSOME_SPEED:
                    return allele instanceof IAlleleFloat ? pe$speed(((IAlleleFloat) allele).getValue()) : null;
                case PE_CHROMOSOME_LIFESPAN: {
                    if (!(allele instanceof IAlleleInteger)) return null;
                    final long cells = (((IAlleleInteger) allele).getValue() * 3L + 1) / 2;
                    return pe$clock(cells * 55 / 2);
                }
                case PE_CHROMOSOME_FERTILITY:
                    return allele instanceof IAlleleInteger ? Integer.toString(((IAlleleInteger) allele).getValue())
                        : null;
                case PE_CHROMOSOME_TEMPERATURE_TOLERANCE:
                case PE_CHROMOSOME_HUMIDITY_TOLERANCE:
                    return allele instanceof IAlleleTolerance ? pe$tolerance(((IAlleleTolerance) allele).getValue())
                        : null;
                case PE_CHROMOSOME_FLOWERING:
                    return allele instanceof IAlleleInteger ? ((IAlleleInteger) allele).getValue() + "%" : null;
                case PE_CHROMOSOME_TERRITORY:
                    return allele instanceof IAlleleArea ? pe$territory(((IAlleleArea) allele).getValue()) : null;
                default:
                    return null;
            }
        } catch (LinkageError absent) {
            return null;
        }
    }

    /**
     * {@link #pe$alleleEffect}'s lifespan column: one cell is 27.5 s of settled queen life, so a count in cells is turned
     * into a clock reading - carried in half-seconds, {@code cells * 55 / 2}, because an odd cell count ends mid-second.
     *
     * <p>Integer arithmetic on purpose, and <b>not</b> a flat rate per settlement. HARD's 1.5 multiplies the <i>count</i>,
     * which is whole, so the cells are rounded up before any seconds exist; folding the 1.5 into the second instead, as a
     * flat 41.25 s per settlement, reaches eight of the wiki's ten rows and misses exactly the two where {@code n * 1.5}
     * is fractional - {@code 45} reads {@code 30:56} against {@code 31:10}, {@code 35} reads {@code 24:03} against
     * {@code 24:17}. {@code (n * 3 + 1) / 2} is that ceiling in {@code long} arithmetic: whole for a whole {@code n}, so
     * no rounding mode can move it, and unreachable for overflow ({@code int} tops out at {@code 3 * n + 1} well inside a
     * {@code long}, and {@code cells * 55} at {@code 1.8e11}). {@code cells * 55 / 2} then drops the odd half-second the
     * way the wiki's tables do - a lifespan that ends mid-second reads as the whole second it reached.</p>
     */
    private static String pe$clock(long seconds) {
        if (seconds < 0) return null;
        final long hours = seconds / 3600;
        final long minutes = seconds / 60 % 60;
        final long rest = seconds % 60;
        final String tail = (rest < 10 ? "0" : "") + rest;
        return hours > 0 ? hours + ":" + (minutes < 10 ? "0" : "") + minutes + ":" + tail : minutes + ":" + tail;
    }

    /** {@link #pe$alleleEffect}'s speed column: the wiki's production multiplier {@code value ^ 0.37}, two decimals. */
    private static String pe$speed(float value) {
        return String.format(Locale.ROOT, "x%.2f", Math.pow(value, 0.37));
    }

    /**
     * {@link #pe$alleleEffect}'s tolerance column: {@code +-3} / {@code +2} / {@code -2} / {@code 0}.
     *
     * <p>Read off the constant's name, not its ordinal: {@code EnumTolerance} exposes no amount accessor (its
     * {@code BOTH_3} / {@code UP_2} names are the whole API), and name arithmetic keeps working if Forestry ever reorders
     * the declaration - while an ordinal split would silently swap up for down.</p>
     */
    private static String pe$tolerance(EnumTolerance tolerance) {
        if (tolerance == null) return null;
        if (tolerance == EnumTolerance.NONE) return "0";
        final String name = tolerance.name();
        final int amount = Integer.parseInt(name.substring(name.lastIndexOf('_') + 1));
        if (name.startsWith("BOTH")) return "+-" + amount;
        if (name.startsWith("UP")) return "+" + amount;
        return "-" + amount;
    }

    /** {@link #pe$alleleEffect}'s territory column: the wiki's {@code h x v x h} box, in blocks. */
    private static String pe$territory(int[] area) {
        if (area == null || area.length < 2) return null;
        return area[0] + "x" + area[1] + "x" + area[0];
    }

    /**
     * Whether both copies of every filled chromosome are the same allele.
     *
     * <p>An empty slot is skipped rather than counted as impure: the one slot Forestry itself leaves empty is the
     * deprecated HUMIDITY ({@code Genome.java:37}), which carries no trait, so counting it would make every wild bee
     * permanently impure.</p>
     */
    public static boolean pe$isPureSpecies(ItemStack stack) {
        IBee bee = pe$bee(stack);
        if (bee == null) return false;
        IChromosome[] chromosomes = bee.getGenome() == null ? null : bee.getGenome().getChromosomes();
        if (chromosomes == null || chromosomes.length == 0) return false;
        for (IChromosome chromosome : chromosomes) {
            if (chromosome == null) continue;
            IAllele primary = chromosome.getPrimaryAllele();
            IAllele secondary = chromosome.getSecondaryAllele();
            if (primary == null || secondary == null) return false;
            if (!primary.getUID().equals(secondary.getUID())) return false;
        }
        return true;
    }

    /**
     * Rewrites the stack into a pure breed, in place: every chromosome keeps the allele it currently expresses and loses
     * the hidden one.
     *
     * <p><b>Only the genome is replaced, never the whole tag.</b> Purification changes what the bee expresses - nothing
     * of what it has lived through - so the item, the stack size, the health it has left and the partner it was mated to
     * all stay: {@code getMemberStack} rebuilds an individual from scratch (its "Mate" is dropped,
     * {@code IndividualLiving.java:51-55}; its generation and natural flag are re-derived, {@code Bee.java:139-146}), so
     * replacing the tag with that one would un-mate a mated princess - the offspring would lose their father - and reset
     * her generation. Writing the genome alone leaves every other key of the tag exactly as it was.</p>
     *
     * <p><b>What still blocks the write.</b> A slot the default template fills but this could not is a genome the
     * constructor rejects ({@code Genome.java:71-79}), so nothing is written; a slot that template leaves empty is
     * HUMIDITY, which {@code Genome.checkChromosomes} skips ({@code Genome.java:66-68}), and demanding it - as the first
     * version did - failed on every vanilla bee, whose slot 6 is null by construction
     * ({@code BeeBranchDefinition.java:149-166}).</p>
     */
    public static void pe$purifySpecies(ItemStack stack) {
        IBee bee = pe$bee(stack);
        IBeeRoot root = pe$root();
        if (bee == null || root == null) return;
        IBeeGenome genome = bee.getGenome();
        if (genome == null) return;
        IAllele[] base = pe$template(genome.getPrimary() == null ? null : genome.getPrimary().getUID());
        IChromosome[] current = genome.getChromosomes();
        if (base == null || current == null) return;

        IAllele[] pure = Arrays.copyOf(base, base.length);
        for (int slot = 0; slot < pure.length && slot < current.length; slot++) {
            IAllele expressed = current[slot] == null ? null : current[slot].getActiveAllele();
            if (expressed != null) pure[slot] = expressed;
        }
        IAllele[] defaults = root.getDefaultTemplate();
        if (pe$unfilled(pure, defaults)) return;

        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) return;
        try {
            NBTTagCompound genomeTag = new NBTTagCompound();
            root.templateAsGenome(pure, pure).writeToNBT(genomeTag);
            // Copied and then installed rather than edited in place: the write must not rest on reading the stack's tag
            // by reference, or an edit that silently reached a copy would leave the bee untouched while the nest
            // announced success - which is this operation's own first bug, one layer down.
            NBTTagCompound kept = (NBTTagCompound) tag.copy();
            kept.setTag(PE_GENOME, genomeTag);
            stack.setTagCompound(kept);
        } catch (LinkageError absent) {
            // nothing was written; the slot keeps the bee it had
        }
    }

    /** The allele the given chromosome expresses, as a UID, or {@code null} when the slot is empty or out of range. */
    public static String pe$activeAllele(ItemStack stack, int chromosome) {
        return pe$alleleUid(stack, chromosome, true);
    }

    /** The allele the given chromosome hides, as a UID, or {@code null} when the slot is empty or out of range. */
    public static String pe$inactiveAllele(ItemStack stack, int chromosome) {
        return pe$alleleUid(stack, chromosome, false);
    }

    /**
     * Every species this pair can mutate into, sorted by UID and with each one listed once (D14).
     *
     * <p><b>Why the whole list and not one answer.</b> Forestry's registry lets one parent pair carry several results at
     * once - A+B into C and A+B into D - and {@code getCombinations} answers in the registry's own order, which is not a
     * promise: taking the first one both hid the other species from the player and put the pan nest's stored choice at
     * the mercy of that order. Reading the candidate set here once and fixing the order by UID makes index 0 the same
     * species on the client, on the server and in every save.</p>
     *
     * <p><b>Which paths count.</b> Path by path, a path counts when its template names a species and either
     * {@code ignoreConditions} is set (the pan nest reads the table and nothing else, D12) or every readable resource
     * condition of that path is met by {@code dSlot} (D13). A {@code null} {@code dSlot} meets no condition at all, so a
     * nest without that slot has to ask with {@code ignoreConditions}.</p>
     *
     * @param ignoreConditions whether the resource conditions are ignored (the pan nest) rather than judged against
     *            {@code dSlot} (the red nest)
     * @return a fresh list, never {@code null}: empty when this pair has no result at all, which is the port's
     *         {@code PE_BEE_STATUS_NO_MUTATION} and a different answer from "results exist but none is admissible"
     *         ({@code PE_BEE_STATUS_MUTATION_BLOCK})
     */
    public static List<String> pe$mutationResults(ItemStack parentA, ItemStack parentB, ItemStack dSlot,
        boolean ignoreConditions) {
        List<String> uids = new ArrayList<>();
        if (!pe$present()) return uids;
        String uidA = pe$speciesUid(parentA);
        String uidB = pe$speciesUid(parentB);
        if (uidA == null || uidB == null) return uids;
        try {
            IBeeRoot root = pe$root();
            IAllele alleleA = pe$allele(uidA);
            IAllele alleleB = pe$allele(uidB);
            if (root == null || !(alleleA instanceof IAlleleSpecies) || !(alleleB instanceof IAlleleSpecies)) return uids;

            int speciesSlot = root.getKaryotypeKey().ordinal();
            for (IMutation path : root.getCombinations((IAlleleSpecies) alleleA, (IAlleleSpecies) alleleB, false)) {
                IAllele[] template = path.getTemplate();
                if (template == null || speciesSlot >= template.length || template[speciesSlot] == null) continue;
                if (!ignoreConditions && !pe$conditionsMet(path, dSlot)) continue;
                String uid = template[speciesSlot].getUID();
                if (uid != null) uids.add(uid);
            }
        } catch (LinkageError absent) {
            uids.clear();
        }
        Collections.sort(uids);
        // Two paths into one species are one candidate: the panel picks by index, so a duplicate would be two indices
        // that cannot be told apart. Sorted first, then squeezed, which is also what makes the order uid order.
        for (int index = uids.size() - 1; index > 0; index--) {
            if (uids.get(index).equals(uids.get(index - 1))) uids.remove(index);
        }
        return uids;
    }

    /**
     * Every allele UID registered for one chromosome ordinal, sorted so the selector band cannot reorder itself.
     *
     * <p>Answered from {@link #PE_ALLELE_CACHE} after the first call for that chromosome, and every caller gets its own
     * copy of the list: that order <b>is</b> the meaning of a picker's index, so a caller handed the cached list itself
     * could renumber every saved pick by sorting or trimming it. The empty-list-instead-of-null contract is unchanged -
     * it is what the port reads as {@code PE_BEE_STATUS_NO_ALLELES}.</p>
     */
    public static List<String> pe$allelesOf(int chromosome) {
        final List<String> cached = PE_ALLELE_CACHE.get(chromosome);
        if (cached != null) return new ArrayList<>(cached);
        if (!pe$present()) return Collections.emptyList();
        List<String> uids = new ArrayList<>();
        try {
            IBeeRoot root = pe$root();
            IAlleleRegistry registry = pe$registry();
            if (root == null || registry == null) return uids;
            IChromosomeType[] karyotype = root.getKaryotype();
            if (chromosome < 0 || chromosome >= karyotype.length) return uids;
            for (IAllele allele : registry.getRegisteredAlleles(karyotype[chromosome])) {
                if (allele != null && allele.getUID() != null) uids.add(allele.getUID());
            }
        } catch (LinkageError absent) {
            uids.clear();
        }
        Collections.sort(uids);
        // "Not filled yet" is not an answer, so it is never stored (see PE_ALLELE_CACHE).
        if (!uids.isEmpty()) PE_ALLELE_CACHE.put(chromosome, Collections.unmodifiableList(new ArrayList<>(uids)));
        return uids;
    }

    /**
     * The species' normal products and its specialties, one unit each (D2: both channels pay in full).
     *
     * <p>The keys of {@code getProductChances()} are prototypes shared across every stack of that comb, so each entry is
     * copied before it leaves this class: a caller that merged two entries would otherwise rewrite Forestry's own
     * table.</p>
     */
    public static List<ItemStack> pe$productsOf(String speciesUid) {
        List<ItemStack> products = new ArrayList<>();
        if (!pe$present()) return products;
        IAllele allele = pe$allele(speciesUid);
        if (!(allele instanceof IAlleleBeeSpecies)) return products;
        try {
            IAlleleBeeSpecies species = (IAlleleBeeSpecies) allele;
            pe$collect(species.getProductChances(), products);
            pe$collect(species.getSpecialtyChances(), products);
        } catch (LinkageError absent) {
            products.clear();
        }
        return products;
    }

    /**
     * The species' first comb, at most one stack of it (D2's preview row).
     *
     * <p>A preview, not a payout: the amount is clamped to what one stack holds, and a nest paying more splits rows
     * itself out of {@link #pe$productsOf} and {@code PeBeeSwarm.pe$combAmount}.</p>
     */
    public static ItemStack pe$combFor(String speciesUid, int amount) {
        List<ItemStack> products = pe$productsOf(speciesUid);
        if (products.isEmpty()) return null;
        ItemStack comb = products.get(0);
        comb.stackSize = Math.max(1, Math.min(amount, comb.getMaxStackSize()));
        return comb;
    }

    /**
     * A complete bee of the given species and type (D9: the third slot's output is conjured, never taken from a slot).
     *
     * <p>{@code beeType} is an {@code EnumBeeType} ordinal - {@link #PE_TYPE_DRONE}, {@link #PE_TYPE_PRINCESS} or
     * {@link #PE_TYPE_QUEEN}. {@code chromosomes} maps a chromosome ordinal to its allele pair
     * {@code [primaryUid, secondaryUid]}; a pair of one element, or a null secondary, means a pure breed. Any chromosome
     * the map does not name keeps the species template's own allele ({@code SpeciesRoot.java:73-80} keys those templates
     * by the species UID), and the species chromosome is always the requested species, so an entry for it is ignored.</p>
     *
     * <p><b>What is required, and what is allowed to stay empty.</b> Every slot the default template fills must resolve,
     * because {@code Genome.checkChromosomes} rejects a missing chromosome or a missing half of one
     * ({@code Genome.java:71-101}), and {@code Genome.getActiveAllele} would NPE on a slot that slipped through
     * ({@code Genome.java:287}). A slot the default template leaves empty is not such a slot: it is HUMIDITY, skipped by
     * that same check ({@code Genome.java:34-39, 66-68}), and a vanilla bee carries it empty too - demanding it made this
     * method answer {@code null} for every species, every press. Hence an unresolvable <i>required</i> slot returns
     * {@code null} instead of a broken bee, while an empty optional slot is left empty.</p>
     */
    public static ItemStack pe$buildBee(String speciesUid, int beeType, Map<Integer, List<String>> chromosomes) {
        if (!pe$present() || speciesUid == null) return null;
        if (beeType < PE_TYPE_DRONE || beeType > PE_TYPE_QUEEN) return null;
        try {
            IBeeRoot root = pe$root();
            IAlleleRegistry registry = pe$registry();
            IAllele species = pe$allele(speciesUid);
            if (root == null || registry == null || !(species instanceof IAlleleBeeSpecies)) return null;

            IAllele[] template = root.getTemplate(speciesUid);
            int slots = root.getKaryotype().length;
            if (template == null || template.length != slots) return null;

            IAllele[] primary = Arrays.copyOf(template, slots);
            IAllele[] secondary = Arrays.copyOf(template, slots);
            int speciesSlot = root.getKaryotypeKey().ordinal();
            primary[speciesSlot] = species;
            secondary[speciesSlot] = species;

            if (chromosomes != null) {
                for (Map.Entry<Integer, List<String>> entry : chromosomes.entrySet()) {
                    Integer ordinal = entry.getKey();
                    if (ordinal == null || ordinal.intValue() == speciesSlot) continue;
                    if (ordinal.intValue() < 0 || ordinal.intValue() >= slots) continue;
                    List<String> pair = entry.getValue();
                    if (pair == null || pair.isEmpty()) continue;

                    IAllele first = registry.getAllele(pair.get(0));
                    if (first == null) return null;
                    IAllele second = first;
                    if (pair.size() > 1 && pair.get(1) != null) {
                        second = registry.getAllele(pair.get(1));
                        if (second == null) return null;
                    }
                    primary[ordinal.intValue()] = first;
                    secondary[ordinal.intValue()] = second;
                }
            }

            // The default template is the requirement itself, not a list of ordinals: what it fills must resolve, what
            // it leaves empty is HUMIDITY - the slot Genome.checkChromosomes skips (Genome.java:66-68) and the one every
            // vanilla genome carries empty - so requiring all fourteen refused every species.
            IAllele[] fallback = root.getDefaultTemplate();
            if (fallback == null || fallback.length != slots) return null;
            for (int slot = 0; slot < slots; slot++) {
                if (primary[slot] == null) primary[slot] = fallback[slot];
                if (secondary[slot] == null) secondary[slot] = fallback[slot];
            }
            if (pe$unfilled(primary, fallback) || pe$unfilled(secondary, fallback)) return null;

            return root.getMemberStack(root.getBee(null, root.templateAsGenome(primary, secondary)), beeType);
        } catch (LinkageError absent) {
            return null;
        }
    }

    private static String pe$alleleUid(ItemStack stack, int chromosome, boolean active) {
        IBee bee = pe$bee(stack);
        if (bee == null) return null;
        IBeeGenome genome = bee.getGenome();
        IChromosome[] chromosomes = genome == null ? null : genome.getChromosomes();
        if (chromosomes == null || chromosome < 0 || chromosome >= chromosomes.length) return null;
        IChromosome slot = chromosomes[chromosome];
        // Read through the chromosome itself: IGenome.getActiveAllele would dereference this slot (Genome.java:287).
        if (slot == null) return null;
        IAllele allele = active ? slot.getActiveAllele() : slot.getInactiveAllele();
        return allele == null ? null : allele.getUID();
    }

    private static void pe$collect(Map<ItemStack, Float> chances, List<ItemStack> out) {
        if (chances == null) return;
        for (ItemStack product : chances.keySet()) {
            if (product == null || product.getItem() == null) continue;
            ItemStack copy = product.copy();
            copy.stackSize = 1;
            out.add(copy);
        }
    }

    /**
     * Whether one registered path's own conditions are all met by {@code dSlot}.
     *
     * <p>Only the two resource conditions ask about a slot; every other condition class asks about the world -
     * temperature, humidity, biome, daytime, date range - and is no slot's business here. A path that is not Forestry's
     * own {@link Mutation} has no condition list to read at all ({@code Mutation.java:180}), and a field that this
     * cannot read is not a demand either: both are answered as met (D13), because refusing an unreadable requirement
     * would brick every mod that keeps its own, while the old result-keyed rule was merely permissive about it.</p>
     */
    private static boolean pe$conditionsMet(IMutation path, ItemStack dSlot) {
        if (!(path instanceof Mutation)) return true;
        for (IMutationCondition condition : ((Mutation) path).getMutationConditions()) {
            if (condition instanceof MutationConditionRequiresResource) {
                ItemStack required = pe$requiredStack(condition);
                if (required != null && !pe$sameItem(required, dSlot)) return false;
            } else if (condition instanceof MutationConditionRequiresResourceOreDict) {
                Object oreDictId = pe$readField(condition, MutationConditionRequiresResourceOreDict.class, "oreDictId");
                if (oreDictId instanceof Integer && !pe$sameOre((Integer) oreDictId, dSlot)) return false;
            }
        }
        return true;
    }

    private static boolean pe$sameItem(ItemStack required, ItemStack held) {
        if (required == null || held == null || required.getItem() == null) return false;
        // A slot holds an item, not a placed block, so the comparison is the item and its damage; the requirement is
        // built from (Block, meta) and never names NBT.
        return required.getItem() == held.getItem() && required.getItemDamage() == held.getItemDamage();
    }

    /** Whether the stack carries the ore-dictionary entry {@code oreDictId}, read once by {@link #pe$conditionsMet}. */
    private static boolean pe$sameOre(int oreDictId, ItemStack held) {
        if (held == null) return false;
        int[] ids = OreDictionary.getOreIDs(held);
        if (ids == null) return false;
        for (int id : ids) {
            if (id == oreDictId) return true;
        }
        return false;
    }

    private static ItemStack pe$requiredStack(IMutationCondition condition) {
        Object value = pe$readField(condition, MutationConditionRequiresResource.class, "blockRequired");
        return value instanceof ItemStack ? (ItemStack) value : null;
    }

    private static Object pe$readField(Object owner, Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException unreadable) {
            return null;
        } catch (SecurityException unreadable) {
            return null;
        }
    }

    /** The fourteen-allele template of one species, or Forestry's default one when that species has none. */
    private static IAllele[] pe$template(String speciesUid) {
        IBeeRoot root = pe$root();
        if (root == null) return null;
        IAllele[] template = speciesUid == null ? null : root.getTemplate(speciesUid);
        if (template == null || template.length != root.getKaryotype().length) template = root.getDefaultTemplate();
        return template;
    }

    /**
     * Whether a slot the yardstick template fills is still empty in the candidate.
     *
     * <p>The yardstick is Forestry's own default template rather than a list of ordinals this class would have to keep
     * in step with the mod: it is the array every genome is built and checked against, so a slot it leaves empty is a
     * slot {@code Genome.checkChromosomes} accepts empty ({@code Genome.java:66-68}) and a slot it fills is one the same
     * check rejects when missing ({@code Genome.java:71-79}). Anything else would be this class inventing a requirement
     * Forestry does not have - which is exactly how a legitimate genome came to be refused.</p>
     */
    private static boolean pe$unfilled(IAllele[] candidate, IAllele[] yardstick) {
        for (int slot = 0; slot < candidate.length; slot++) {
            if (candidate[slot] != null) continue;
            if (yardstick == null || slot >= yardstick.length || yardstick[slot] == null) continue;
            return true;
        }
        return false;
    }

    private static IBee pe$bee(ItemStack stack) {
        if (!pe$isBee(stack)) return null;
        try {
            IBeeRoot root = pe$root();
            return root == null ? null : root.getMember(stack);
        } catch (LinkageError absent) {
            return null;
        }
    }

    private static IAllele pe$allele(String uid) {
        if (uid == null) return null;
        IAlleleRegistry registry = pe$registry();
        return registry == null ? null : registry.getAllele(uid);
    }

    private static IAlleleRegistry pe$registry() {
        if (!pe$present()) return null;
        try {
            return AlleleManager.alleleRegistry;
        } catch (LinkageError absent) {
            return null;
        }
    }

    private static IBeeRoot pe$root() {
        if (!pe$present()) return null;
        try {
            return BeeManager.beeRoot;
        } catch (LinkageError absent) {
            return null;
        }
    }
}
