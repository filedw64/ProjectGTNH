package moze_intel.projecte.integration.gt;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityFurnace;

import cpw.mods.fml.common.registry.GameRegistry;

/**
 * {@link HatchRole#ENDOFLAME_ARRAY_RED} (row 45), the red matter block's <b>superheated mana loop</b>: the whole arithmetic
 * of the module - the fire-lotus rate, the fuel buffer, the dandelifeon round and the overgrowth seed bonus.
 *
 * <p><b>Three counts and two ports.</b> 火红莲 ({@code type} {@value #PE_ENDOFLAME_TYPE}), 启命英
 * ({@value #PE_DANDELIFEON_TYPE}) and 增生之种 (registry name {@value #PE_SEED_NAME}) are counted on the block, the rule
 * role 50's daisy field follows. What the flowers <i>consume</i> is real items, and lives in two ports of its own: any
 * item with a furnace burn time in the fuel port, cell blocks in the dandelifeon port. AE2 and GT reach both of them
 * because each is an ordinary inventory - no AE2 type is named anywhere in this module.</p>
 *
 * <p><b>The endoflame rate, in the one unit that makes all three factors exact.</b> One fire lotus yields
 * {@code 2} mana per {@code 3} ticks times {@code log2(count)}, i.e. {@code n * (2/3) * log2(n)} mana per tick; one
 * overgrowth seed adds {@code 1/64} of the module's total, so {@code 64} seeds are exactly {@code +100%}; and the
 * full-state bonus is {@code x1.5 = 3/2}. The accumulator therefore counts <b>{@code 1/384} mana</b>
 * ({@value #PE_UNITS} = {@code 3 * 64 * 2}, the smallest unit all three divisors share), and one tick adds
 * {@code n * log2(n) * 2 * (64 + seeds) * (full ? 3 : 2)} of them. To the digit: {@code 1024} endoflame are
 * {@code 1024 * 10 * 2/3 = 6826.67} mana per tick, {@code 64} seeds double that to {@code 13653.33}, and the
 * {@code 3/2} brings it to exactly {@code 20480} - {@code 10240 * 6 * 128 = 7864320} units, {@code / 384 = 20480}.</p>
 *
 * <p><b>Fuel has no cap, on purpose.</b> Botania caps one item at {@code FUEL_CAP = 32000} and halves it
 * ({@code SubTileEndoflame.java:30} and {@code :55}); this module adds the item's full
 * {@code TileEntityFurnace.getItemBurnTime} instead, and the buffer is measured in <b>flower-ticks</b>: each burning
 * flower spends one per tick, so {@code n} flowers running at full spend {@code n} per tick and a short buffer simply runs
 * fewer flowers ({@code min(count, fuel)}).</p>
 *
 * <p><b>The dandelifeon round.</b> One round is {@value #PE_ROUND_TICKS} ticks (10 seconds), costs
 * {@value #PE_CELLS_PER_FLOWER} cell blocks per flower and yields {@value #PE_CELL_MANA} mana per flower times
 * {@code log2(count)} - so {@code 64} flowers are {@code 18880 * 6 = 113280} per flower per round, {@code 7249920} in
 * total. The seed bonus and the full-state bonus apply to it like they do to the endoflame half, which is why the round
 * is counted in {@code 1/128} mana: {@code 18880 * n * log2(n) * (64 + seeds) * (full ? 3 : 2)} units, and the fraction is
 * carried into the next round instead of being dropped.</p>
 */
public final class PeEndoflameArray {

    /** The {@code type} NBT value of Botania's endoflame ({@code SubTileEndoflame}), read through the seam. */
    public static final String PE_ENDOFLAME_TYPE = "endoflame";
    /** The {@code type} NBT value of Botania's dandelifeon ({@code SubTileDandelifeon}), read through the seam. */
    public static final String PE_DANDELIFEON_TYPE = "dandelifeon";
    /** Registry name of 增生之种 ({@code ModItems.overgrowthSeed}), the item that adds {@code 1/64} each. */
    public static final String PE_SEED_NAME = "overgrowthSeed";
    /** The endoflame cap: how many 火红莲 this module counts, {@code 0..1024}. */
    public static final int PE_ENDOFLAME_CAP = 1024;
    /** The dandelifeon cap: how many 启命英 this module counts, {@code 0..64}. */
    public static final int PE_DANDELIFEON_CAP = 64;
    /** The seed cap: how many 增生之种 this module counts, {@code 0..64} - i.e. up to exactly {@code +100%}. */
    public static final int PE_SEED_CAP = 64;
    /** The module's internal mana cache; what neither the machine nor the pool took stays here. */
    public static final int PE_CACHE = 25600000;
    /** One dandelifeon round, in ticks: 10 seconds. */
    public static final int PE_ROUND_TICKS = 200;
    /** Cell blocks one flower spends per round. */
    public static final int PE_CELLS_PER_FLOWER = 8;
    /** Mana one flower yields per round, before the log2, seed and full-state factors. */
    public static final int PE_CELL_MANA = 18880;
    /** The endoflame accumulator's unit: {@code 1/384} mana = {@code 1/(3 * 64 * 2)}. */
    public static final int PE_UNITS = 384;
    /** The round's unit: {@code 1/128} mana, because {@code 18880 * 2 / 128} is the plain round of one flower. */
    public static final int PE_ROUND_SCALE = 128;
    /** How many items one refuel pass may take from the fuel port; a bound, not a cap on the buffer. */
    public static final int PE_REFUEL_ITEMS = 16;
    /**
     * <b>The buffer's own cap, in flower-ticks:</b> one refuel pass tops up to {@link #PE_ENDOFLAME_CAP} flowers and then
     * adds at most {@link #PE_REFUEL_ITEMS} items <b>whole</b>, each at most the {@code 32000} ticks this class already
     * cites as the ceiling of one item's fuel - so no pass can build a buffer past this line, and a hand-edited tag is
     * clamped into it on load instead of buying free burning.
     */
    public static final int PE_FUEL_CAP = PE_ENDOFLAME_CAP + PE_REFUEL_ITEMS * 32000;

    private PeEndoflameArray() {}

    // ---------------------------------------------------------------- the counts

    /** {@code n} clamped to {@code 0..cap}. */
    public static int pe$clamp(int n, int cap) {
        return Math.max(0, Math.min(n, cap));
    }

    /** Whether the module is in the "all full, all running" state that carries the {@code x1.5} bonus. */
    public static boolean pe$fullState(int endoflame, int dandelifeon, int seeds, int fuel, int cells) {
        final int flowers = pe$clamp(endoflame, PE_ENDOFLAME_CAP);
        final int dand = pe$clamp(dandelifeon, PE_DANDELIFEON_CAP);
        return flowers >= PE_ENDOFLAME_CAP && dand >= PE_DANDELIFEON_CAP && pe$clamp(seeds, PE_SEED_CAP) >= PE_SEED_CAP
            && fuel >= flowers && cells >= dand * PE_CELLS_PER_FLOWER;
    }

    // ---------------------------------------------------------------- the endoflame half

    /**
     * One tick of {@code flowers} burning endoflame, in {@value #PE_UNITS}ths of a mana:
     * {@code n * log2(n) * 2 * (64 + seeds) * (full ? 3 : 2)}.
     */
    public static int pe$endoflameUnits(int flowers, int seeds, boolean full) {
        final int n = pe$clamp(flowers, PE_ENDOFLAME_CAP);
        if (n <= 0) return 0;
        final int s = pe$clamp(seeds, PE_SEED_CAP);
        return n * PeManaVacuum.pe$log2(n) * 2 * (64 + s) * (full ? 3 : 2);
    }

    // ---------------------------------------------------------------- the dandelifeon round

    /**
     * One round of {@code flowers} dandelifeon, in {@value #PE_ROUND_SCALE}ths of a mana:
     * {@code 18880 * n * log2(n) * (64 + seeds) * (full ? 3 : 2)}. A {@code long}: the full state is
     * {@code 2783969280} units, past what an {@code int} holds.
     */
    public static long pe$roundUnits(int flowers, int seeds, boolean full) {
        final int n = pe$clamp(flowers, PE_DANDELIFEON_CAP);
        if (n <= 0) return 0L;
        final int s = pe$clamp(seeds, PE_SEED_CAP);
        return (long) PE_CELL_MANA * n * PeManaVacuum.pe$log2(n) * (64 + s) * (full ? 3 : 2);
    }

    /** Cell blocks one round of {@code flowers} flowers needs, i.e. what its port must hold to run. */
    public static int pe$cellsPerRound(int flowers) {
        return pe$clamp(flowers, PE_DANDELIFEON_CAP) * PE_CELLS_PER_FLOWER;
    }

    // ---------------------------------------------------------------- the items

    /**
     * The furnace burn time of the stack in ticks, {@code 0} for anything that does not burn. This is the only fuel
     * question this module asks, the same one Botania asks ({@code SubTileEndoflame.java:53}); the answer is added to the
     * buffer <b>whole</b>, never clamped to {@code FUEL_CAP} and never halved.
     */
    public static int pe$burnTicks(ItemStack stack) {
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) return 0;
        return Math.max(0, TileEntityFurnace.getItemBurnTime(stack));
    }

    /** Whether the fuel port should burn the stack: any item with a furnace burn time. */
    public static boolean pe$isFuel(ItemStack stack) {
        return PeBotaniaLink.pe$present() && pe$burnTicks(stack) > 0;
    }

    /** Whether the stack is 增生之种, matched by registry name so no Botania type is named and an absent mod fails the test. */
    public static boolean pe$isOvergrowthSeed(ItemStack stack) {
        if (!PeBotaniaLink.pe$present() || stack == null) return false;
        final Item item = stack.getItem();
        if (item == null) return false;
        final GameRegistry.UniqueIdentifier id = GameRegistry.findUniqueIdentifierFor(item);
        return id != null && "Botania".equalsIgnoreCase(id.modId) && PE_SEED_NAME.equals(id.name);
    }

    /** Adds {@code mana} to the cache and clamps at {@link #PE_CACHE}; the excess is refused, never silently deleted. */
    public static int pe$addCache(int cache, int mana) {
        final long sum = (long) Math.max(0, cache) + Math.max(0, mana);
        return (int) Math.min(PE_CACHE, sum);
    }

    // ---------------------------------------------------------------- the status line

    /** The separator the line joins its facts with: one drawn glyph instead of the two of {@code ", "}. */
    private static final String PE_STATUS_SEPARATOR = " \u00b7 ";

    /**
     * The line the block mirrors to its client for the panel; rebuilt once a second and sent only when it changed.
     * {@code fuel} is the fuel the last burn used ({@code MTEHatchProjectEBase#pe$endoflameBurned}), not the buffer's
     * residue, and the rate carries the two fractional digits the vacuum panel prints too.
     *
     * <p><b>Only the facts that have no row of their own.</b> The pane prints the three counts - endoflame, dandelifeon
     * and overgrowth seed - each on its own row beside its own two clicks ({@code PEGTHatchClient#pe$drawEndoflamePane}),
     * so repeating them here spent the line's whole width on numbers already on screen and pushed the tail off the panel.
     * What is left is the fuel of the last burn, the dandelifeon cell count, the rate of one tick, the {@code x1.5}
     * multiplier of the full state and the mana buffer against its cap - the state where the buffer is full is exactly
     * the one where production stops, so it cannot be the value this line drops. It is the <b>last</b> fact on purpose:
     * the pane's second row is the narrow one (the clicks beside the counts bound it to
     * {@code PEGTHatchClient#pe$statusRestWidth}), so the fuel and the rate take the wide first row and the buffer, the
     * shortest fact of the five ({@link #pe$compact}), is what is left for the row under it.</p>
     *
     * <p><b>The buffer fact drops its label in the full state.</b> The second row is the narrow one - the two clicks
     * beside it bound it to {@code PEGTHatchClient#pe$manaTextWidth}, 108px at the nominal width - and the full state
     * puts {@code x1.5} in front of the buffer on that row, where {@code x1.5 · buf 13994/25.6M} measures 111px and
     * gets its cap cut. Without the label the same two values measure 90px, so the label is what goes: the digits,
     * the cap and the {@code x1.5} marker all stay, and the state with room for the label keeps it.</p>
     *
     * <p>The counts still decide whether there is a line at all: an array with no flower, no dandelifeon and no seed
     * mirrors the empty string, and the pane prints its own sentence for that ({@code pe.gt.hatch.gui.endoflame_empty}).
     * </p>
     */
    public static String pe$statusText(int endoflame, int dandelifeon, int seeds, int fuel, int cells, int cache,
        boolean full) {
        final int flowers = pe$clamp(endoflame, PE_ENDOFLAME_CAP);
        final int dand = pe$clamp(dandelifeon, PE_DANDELIFEON_CAP);
        final int seedCount = pe$clamp(seeds, PE_SEED_CAP);
        if (flowers <= 0 && dand <= 0 && seedCount <= 0) return "";
        return "fuel " + fuel + "t" + PE_STATUS_SEPARATOR + "cells " + cells + PE_STATUS_SEPARATOR
            + pe$rateText(pe$endoflameUnits(Math.min(flowers, fuel), seedCount, full)) + " mana/t"
            + (full ? PE_STATUS_SEPARATOR + "x1.5" : "")
            + (full ? PE_STATUS_SEPARATOR : PE_STATUS_SEPARATOR + "buf ") + pe$compact(cache) + "/"
            + pe$compact(PE_CACHE);
    }

    /**
     * One rate in {@value #PE_UNITS}ths as whole mana plus two fractional digits ({@code 6826.67}), so the panel shows
     * the rate the tick really produced and not its whole part alone. Rounded half up in integer arithmetic -
     * {@code (units * 100 + PE_UNITS / 2) / PE_UNITS} - so an exact half of a hundredth goes <b>up</b> ({@code 12.5}
     * hundredths print as {@code 13}), and the whole digits are that same number over a hundred, which is why a fraction
     * that rounds up to a full hundred prints {@code 1.00} and never {@code .100}.
     */
    public static String pe$rateText(int units) {
        final long hundredths = ((long) Math.max(0, units) * 100L + PE_UNITS / 2L) / PE_UNITS;
        final long fraction = hundredths % 100L;
        return (hundredths / 100L) + "." + (fraction < 10L ? "0" : "") + fraction;
    }

    /**
     * <b>One of the line's values in the fewest characters.</b> The plain digits, or the same number over {@code K} or
     * {@code M} with one decimal - and only where that is <b>strictly shorter</b>, so a value the suffix cannot shorten
     * keeps every digit it has: {@code 13994} prints {@code 13994} and not the five-character {@code 13.9K}. Truncated
     * rather than rounded, in integer arithmetic, so the figure is a prefix of the value and a buffer never reads
     * fuller than it is. The cap goes through this same helper, which is why {@code 25600000} prints {@code 25.6M} and
     * {@code 640000} prints {@code 640K}.
     */
    public static String pe$compact(int value) {
        final int v = Math.max(0, value);
        String best = String.valueOf(v);
        final int[] scales = { 1000, 1000000 };
        final char[] suffixes = { 'K', 'M' };
        for (int i = 0; i < scales.length; i++) {
            if (v < scales[i]) continue;
            final int tenths = v / (scales[i] / 10);
            final String candidate = (tenths / 10) + (tenths % 10 == 0 ? "" : "." + tenths % 10) + suffixes[i];
            if (candidate.length() < best.length()) best = candidate;
        }
        return best;
    }
}
