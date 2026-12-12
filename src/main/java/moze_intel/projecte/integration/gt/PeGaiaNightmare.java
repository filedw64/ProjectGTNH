package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import moze_intel.projecte.integration.Integration;

import vazkii.botania.common.core.handler.ConfigHandler;
import vazkii.botania.common.item.ModItems;

/**
 * <b>Botania's Gaia Guardian drop table as data, plus one dice roll: no boss is spawned and no world is touched.</b>
 * The third class allowed to name {@code vazkii.botania.*}, next to {@link PeBotaniaLink} and {@link PeBotaniaRecipes}.
 * Like them it is loaded whether or not Botania is installed, so every public method starts with
 * {@link Integration#botania} and catches exactly one {@code LinkageError}.
 *
 * <p><b>Where the table comes from.</b> {@code EntityDoppleganger.dropFewItems(boolean, int)}
 * ({@code EntityDoppleganger.java:450-499}) is the whole drop code - there is no loot table and no shared drop list to
 * read. It runs only when the killer is a player ({@code :452}), it repeats its body once per attacking player
 * ({@code :453}), and it never reads its looting argument ({@code par2}, {@code :450}): looting changes nothing here.
 * Everything else is a hardcoded sequence of {@code entityDropItem(new ItemStack(...), 1F)} calls whose gates are
 * {@code Math.random() < p} and whose counts and metas are {@code rand.nextInt(n)} on the entity's own
 * {@code java.util.Random} ({@code Entity.rand}, SRG {@code field_70146_Z}). Both sources are uniform, so a single
 * caller-supplied {@link Random} reproduces the same distribution; that is the only liberty taken with the draws.
 *
 * <p><b>What distinguishes Gaia Guardian I from II.</b> They are the same entity class and the same method: one
 * {@code boolean} reaches {@code dropFewItems} through {@code isHardMode()}, which reads
 * {@code dataWatcher.getWatchableObjectByte(27) == 1} ({@code :296-298}); it is set from the {@code boolean hard}
 * argument of {@code EntityDoppleganger.spawn(...)} ({@code :149}), saved and reloaded as NBT
 * {@code TAG_HARD_MODE} ({@code :346}, {@code :362}). Gaia I (soft) therefore leaves the whole
 * {@code if(hard)} block ({@code :457-492}) unvisited, and only the two paths outside it run - the life essence drop and
 * the 20% Gaia I music disc ({@code :494-495}); Gaia II runs the block as well and picks {@code recordGaia2}
 * ({@code :495}). Nothing here branches on health, phase or a damage counter, so no phase logic needs modelling.
 *
 * <p><b>Checked against the shipped jar as well.</b> The mod jar of this repo's server pack
 * ({@code Botania-1.12.28-GTNH.jar}, the version {@code dependencies.gradle:53} compiles against) carries the identical
 * body under the SRG name {@code func_70628_a}: its bytecode shows the same gates 0.25 / 0.5 / 0.3 / 0.9 / 0.7 / 0.5 /
 * 0.3 / 0.2 / 0.3 / 0.2 and the same counts 16, 8, 10, 6, {@code nextInt(12)}, {@code nextInt(6)},
 * {@code nextInt(16)} in the same order, plus {@code ConfigHandler.relicsEnabled} guarding the relic die. The only
 * line-number anchors available are the 1.13.25 source extraction, which matches that bytecode value for value.
 *
 * <p><b>What is deliberately not modelled.</b> The drop loop runs once per attacker and the first attacker gets
 * {@code hard ? 16 : 8} life essence while every later one gets {@code hard ? 10 : 6} ({@code :454}); these tables are
 * the single-attacker kill. The relic die is bound to a player name in the real code
 * ({@code ItemRelic.bindToUsernameS}, {@code :462}) and is emitted here unbound, because a data row has no player.
 */
public final class PeGaiaNightmare {

    /**
     * Metadata of {@code ModItems.manaResource} the boss itself drops in both tables
     * ({@code EntityDoppleganger.java:454}): {@code lifeEssence}, index 5 of
     * {@code LibItemNames.MANA_RESOURCE_NAMES}, which Botania displays as "Gaia Spirit". It is what row 49 <b>hands out</b>;
     * it is no row 49 input.
     */
    private static final int PE_LIFE_ESSENCE_META = 5;
    /**
     * Metadata of {@code ModItems.manaResource} of the <b>Gaia Ingot</b> the player crafts (盖亚魂锭, "Gaia Spirit Ingot"):
     * {@code gaiaIngot}, index 14 of the same array. This is the ingot row 49 consumes - see {@link #pe$gaiaIngot()}.
     */
    private static final int PE_GAIA_INGOT_META = 14;

    /** Chain id of the black lotus pair: one 0.5 gate, then void lotus or an ordinary one. */
    private static final int CHAIN_LOTUS = 1;

    /** Chain id of the two music discs: the vanilla disc wins over the Gaia II disc. */
    private static final int CHAIN_RECORD = 2;

    private PeGaiaNightmare() {}

    /**
     * The Gaia Guardian I (soft) drop table: one row per possible drop, in the order the boss rolls them. Empty when
     * Botania is absent; never {@code null}, never throwing.
     */
    public static List<Row> pe$gaiaOne() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            return Collections.unmodifiableList(pe$build(false));
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The Gaia Guardian II (hard) drop table: one row per possible drop, in the order the boss rolls them. Empty when
     * Botania is absent; never {@code null}, never throwing.
     */
    public static List<Row> pe$gaiaTwo() {
        if (!Integration.botania) return Collections.emptyList();
        try {
            return Collections.unmodifiableList(pe$build(true));
        } catch (LinkageError absent) {
            return Collections.emptyList();
        }
    }

    /**
     * The <b>Gaia Ingot</b> stack (盖亚魂锭, "Gaia Spirit Ingot") - one {@code ModItems.manaResource} of metadata
     * {@value #PE_GAIA_INGOT_META}, the index {@code gaiaIngot} names - or {@code null} when Botania is absent. This is the
     * ingot the player crafts, and the one row 49 consumes.
     *
     * <p><b>Not the boss's own drop.</b> {@code dropFewItems} hands out {@link #PE_LIFE_ESSENCE_META} ({@code lifeEssence},
     * displayed "Gaia Spirit"): the same item class, a different stack, and no row 49 input at all - it is what row 49
     * pays out. This seam named that drop's metadata instead, so every real Gaia Ingot was refused. Published here so row
     * 49 names no metadata of its own, exactly the rule {@code PeBotaniaRecipes.pe$terrasteelOutput()} follows for the
     * terrasteel ingot.</p>
     */
    public static ItemStack pe$gaiaIngot() {
        if (!Integration.botania) return null;
        try {
            final Item resource = ModItems.manaResource;
            return resource == null ? null : new ItemStack(resource, 1, PE_GAIA_INGOT_META);
        } catch (LinkageError absent) {
            return null;
        }
    }

    /**
     * Simulates <b>one</b> kill against {@code table} and appends every stack it dropped to {@code into}, honouring the
     * chances and count ranges the boss itself uses. Answers {@code false} - without touching the list - when Botania is
     * absent, when the table or the accumulator is {@code null} or the table empty, or when a Botania class cannot be
     * linked.
     *
     * <p>One row is one trial, except that a row may ask for several ({@link Row#pe$trialsMin()}); a standalone row
     * passes with {@link Row#pe$chance()}. Rows that share a {@link Row#pe$chain() id} are the code's nested
     * {@code if}/{@code else} pairs - they are entered once, with the first member's {@link Row#pe$entry()}, and then
     * tried in table order with the first pass winning, which keeps them mutually exclusive exactly as the boss keeps
     * them.</p>
     */
    public static boolean pe$roll(Random random, List<Row> table, List<ItemStack> into) {
        if (!Integration.botania || random == null || into == null || table == null || table.isEmpty()) return false;
        try {
            int i = 0;
            while (i < table.size()) {
                final Row head = table.get(i);
                if (head == null) {
                    i++;
                    continue;
                }
                int end = i + 1;
                if (head.chain == 0) {
                    pe$emit(random, head, into);
                } else {
                    while (end < table.size() && table.get(end) != null && table.get(end).chain == head.chain) end++;
                    if (random.nextDouble() < head.entry) {
                        for (int j = i; j < end; j++) {
                            if (random.nextDouble() < table.get(j).chance) {
                                pe$append(random, table.get(j), into);
                                break;
                            }
                        }
                    }
                }
                i = end;
            }
            return true;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /** One row's worth of draws for a row that is its own group: the trial count, then one gate per trial. */
    private static void pe$emit(Random random, Row row, List<ItemStack> into) {
        final int trials = pe$spread(random, row.trialsMin, row.trialsMax);
        for (int t = 0; t < trials; t++) {
            if (random.nextDouble() < row.chance) pe$append(random, row, into);
        }
    }

    /** The stack of one passed trial: the item (with the disc's id spread), then the meta and the count. */
    private static void pe$append(Random random, Row row, List<ItemStack> into) {
        Item item = row.template.getItem();
        if (row.idSpread > 0) item = Item.getItemById(Item.getIdFromItem(item) + random.nextInt(row.idSpread + 1));
        if (item == null) return;
        final int meta = pe$spread(random, row.metaMin, row.metaMax);
        final ItemStack stack = new ItemStack(item, 1, meta);
        stack.stackSize = pe$spread(random, row.countMin, row.countMax);
        into.add(stack);
    }

    /** Uniform {@code min..max} inclusive; a fixed range draws nothing, exactly like the hardcoded boss values. */
    private static int pe$spread(Random random, int min, int max) {
        return max > min ? min + random.nextInt(max - min + 1) : min;
    }

    /** The table itself, one row per {@code entityDropItem} call in {@code dropFewItems}, in the boss's own order. */
    private static List<Row> pe$build(boolean hard) {
        final List<Row> rows = new ArrayList<Row>();
        pe$add(rows, pe$row(new ItemStack(ModItems.manaResource, 1, PE_LIFE_ESSENCE_META), 1.0D, hard ? 16 : 8,
            hard ? 16 : 8, PE_LIFE_ESSENCE_META, PE_LIFE_ESSENCE_META));
        if (!hard) {
            pe$add(rows, pe$row(new ItemStack(ModItems.recordGaia1), 0.2D, 1, 1));
            return rows;
        }
        pe$add(rows, pe$row(new ItemStack(ModItems.ancientWill), 1.0D, 1, 1, 0, 5));
        if (ConfigHandler.relicsEnabled) pe$add(rows, pe$row(new ItemStack(ModItems.dice), 1.0D, 1, 1));
        pe$add(rows, pe$row(new ItemStack(ModItems.overgrowthSeed), 0.25D, 1, 3));
        pe$add(rows, pe$row(new ItemStack(ModItems.blackLotus, 1, 1), 0.3D, 1, 1).pe$inChain(CHAIN_LOTUS, 0.5D));
        pe$add(rows, pe$row(new ItemStack(ModItems.blackLotus), 1.0D, 1, 3).pe$inChain(CHAIN_LOTUS, 0.5D));
        pe$add(rows, pe$row(new ItemStack(ModItems.manaResource), 0.9D, 16, 27));
        pe$add(rows, pe$row(new ItemStack(ModItems.manaResource, 1, 1), 0.7D, 8, 13));
        pe$add(rows, pe$row(new ItemStack(ModItems.manaResource, 1, 2), 0.5D, 4, 6));
        pe$add(rows, pe$row(new ItemStack(ModItems.rune), 0.3D, 2, 4, 0, 15).pe$withTrials(1, 6));
        pe$add(rows, pe$row(new ItemStack(ModItems.pinkinator), 0.2D, 1, 1));
        pe$add(rows, pe$row(new ItemStack(Items.record_13), 0.3D, 1, 1).pe$withSpread(
            Item.getIdFromItem(Items.record_wait) - Item.getIdFromItem(Items.record_13)).pe$inChain(CHAIN_RECORD, 1.0D));
        pe$add(rows, pe$row(new ItemStack(ModItems.recordGaia2), 0.2D, 1, 1).pe$inChain(CHAIN_RECORD, 1.0D));
        return rows;
    }

    /** Keeps a row out of the table when the item it names is missing (a Botania that was configured away). */
    private static void pe$add(List<Row> rows, Row row) {
        if (row != null) rows.add(row);
    }

    /** A one-stack row at the template's own meta. */
    private static Row pe$row(ItemStack template, double chance, int countMin, int countMax) {
        return pe$row(template, chance, countMin, countMax, template == null ? 0 : template.getItemDamage(),
            template == null ? 0 : template.getItemDamage());
    }

    /** A one-stack row with an explicitly rolled meta range. */
    private static Row pe$row(ItemStack template, double chance, int countMin, int countMax, int metaMin, int metaMax) {
        if (template == null || template.getItem() == null) return null;
        return new Row(template, chance, 1.0D, 0, countMin, countMax, metaMin, metaMax, 1, 1, 0);
    }

    /**
     * One possible drop of the Gaia Guardian: what it is, and the numbers the boss rolls to decide whether, how many and
     * with which metadata it appears. Immutable, and {@link #pe$stack()} hands out a copy so a caller cannot write back
     * into the table.
     */
    public static final class Row {

        private final ItemStack template;
        private final double chance;
        private final double entry;
        private final int chain;
        private final int countMin;
        private final int countMax;
        private final int metaMin;
        private final int metaMax;
        private final int trialsMin;
        private final int trialsMax;
        private final int idSpread;

        private Row(ItemStack template, double chance, double entry, int chain, int countMin, int countMax,
            int metaMin, int metaMax, int trialsMin, int trialsMax, int idSpread) {
            this.template = template;
            this.chance = chance;
            this.entry = entry;
            this.chain = chain;
            this.countMin = countMin;
            this.countMax = countMax;
            this.metaMin = metaMin;
            this.metaMax = metaMax;
            this.trialsMin = trialsMin;
            this.trialsMax = trialsMax;
            this.idSpread = idSpread;
        }

        /** A copy of the item this row drops, at the low end of its meta range and with a stack size of 1. */
        public ItemStack pe$stack() {
            final ItemStack copy = template.copy();
            copy.stackSize = 1;
            copy.setItemDamage(metaMin);
            return copy;
        }

        /** The probability of one trial passing; for a chained row, the probability given the chain was entered. */
        public double pe$chance() {
            return chance;
        }

        /** The probability of entering this row's chain at all; exactly {@code 1.0} for a row that is its own group. */
        public double pe$entry() {
            return entry;
        }

        /** {@code 0} for a row rolled on its own, otherwise the id grouping the alternatives that exclude each other. */
        public int pe$chain() {
            return chain;
        }

        /** The smallest stack size one passed trial drops. */
        public int pe$countMin() {
            return countMin;
        }

        /** The largest stack size one passed trial drops. */
        public int pe$countMax() {
            return countMax;
        }

        /** The smallest metadata one passed trial drops. */
        public int pe$metaMin() {
            return metaMin;
        }

        /** The largest metadata one passed trial drops. */
        public int pe$metaMax() {
            return metaMax;
        }

        /** The smallest number of independent trials this row rolls. */
        public int pe$trialsMin() {
            return trialsMin;
        }

        /** The largest number of independent trials this row rolls; {@code 1} for everything but the runes. */
        public int pe$trialsMax() {
            return trialsMax;
        }

        /**
         * How many registry ids above {@link #pe$stack()} the item may be drawn from, uniformly: {@code 0} for a fixed
         * item, {@code 11} for the music disc the boss picks between {@code record_13} and {@code record_wait}.
         */
        public int pe$idSpread() {
            return idSpread;
        }

        /** The same row as one alternative of a chain entered with {@code entry}. */
        private Row pe$inChain(int chain, double entry) {
            return new Row(template, chance, entry, chain, countMin, countMax, metaMin, metaMax, trialsMin,
                trialsMax, idSpread);
        }

        /** The same row rolled {@code trialsMin..trialsMax} times, each trial independent. */
        private Row pe$withTrials(int trialsMin, int trialsMax) {
            return new Row(template, chance, entry, chain, countMin, countMax, metaMin, metaMax, trialsMin,
                trialsMax, idSpread);
        }

        /** The same row drawn from a range of consecutive registry ids, not from one item. */
        private Row pe$withSpread(int idSpread) {
            return new Row(template, chance, entry, chain, countMin, countMax, metaMin, metaMax, trialsMin,
                trialsMax, idSpread);
        }
    }
}
