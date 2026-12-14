package moze_intel.projecte.integration.gt;

import net.minecraft.world.World;

/**
 * {@link HatchRole#MANA_VACUUM_DARK} (row 44), the dark matter block's <b>free mana vacuum</b>: the whole arithmetic of the
 * module, and the 7x7x7 sweep that keeps passive flowers out of its own field.
 *
 * <p><b>Two counts, not two inventories.</b> 太阳花 ({@code type} {@value #PE_DAYBLOOM_TYPE}) and 夜颠茄
 * ({@value #PE_NIGHTSHADE_TYPE}) are counted on the block itself under {@link MTEHatchProjectEBase#NBT_VACUUM_DAYBLOOM}
 * and {@code NBT_VACUUM_NIGHTSHADE}, the rule role 50's daisy field already follows: "how many are there" <i>is</i> the
 * whole content of the field, every rate is a function of it, and a stack rebuilt on every read would only be a second
 * copy of the number.</p>
 *
 * <p><b>The rate, and why the accumulator is not in mana.</b> One flower of either kind yields Botania's own passive rate -
 * {@value #PE_PASSIVE_TICKS} ticks per mana ({@code SubTileGenerating.getDelayBetweenPassiveGeneration()}) - times
 * {@code log2(count)}, so a field of {@code n} flowers yields {@code n * (1/12) * log2(n)} mana per tick. Two factors are
 * fractional and one of them is not even in twelfths: the full-field bonus is {@code x1.25 = 5/4}. The accumulator is
 * therefore counted in <b>{@code 1/48} mana</b> ({@value #PE_SCALE} = 12 x 4) and only divided down when mana is written,
 * so a fraction of a mana is carried instead of lost and a single flower still produces its {@code 1/12} mana per tick
 * instead of rounding to zero.</p>
 *
 * <p>The numbers of the spec, to the digit: 256 daybloom in daylight is {@code 256 * 8 = 2048} flower-ticks, i.e.
 * {@code 2048 * 4 / 48 = 170.67} mana per tick; with both counts at their cap the {@code 5/4} bonus makes that
 * {@code 2048 * 5 / 48 = 213.33} mana per tick - and the remainder carries {@code 2048 * 5 = 10240 = 213 * 48 + 16}, so
 * three ticks deliver exactly {@code 640}.</p>
 */
public final class PeManaVacuum {

    /** The {@code type} NBT value of Botania's daybloom ({@code SubTileDaybloom}), read through the seam. */
    public static final String PE_DAYBLOOM_TYPE = "daybloom";
    /** The {@code type} NBT value of Botania's nightshade ({@code SubTileNightshade}, a {@code SubTileDaybloom}). */
    public static final String PE_NIGHTSHADE_TYPE = "nightshade";
    /** The daybloom cap: how many 太阳花 this module counts, {@code 0..256}. */
    public static final int PE_DAYBLOOM_CAP = 256;
    /** The nightshade cap: how many 夜颠茄 this module counts, {@code 0..256}. */
    public static final int PE_NIGHTSHADE_CAP = 256;
    /** Botania's passive rate: one mana per this many ticks, per flower, before the log2 factor. */
    public static final int PE_PASSIVE_TICKS = 12;
    /** The accumulator's unit: {@code 1/48} mana, the common denominator of {@code 1/12} and the {@code 5/4} bonus. */
    public static final int PE_SCALE = 48;
    /** Numerator of the plain rate, i.e. {@code x1}: {@code n * log2(n) * 4 / 48} mana per tick. */
    public static final int PE_PLAIN_NUMERATOR = 4;
    /** Numerator of the full-field bonus, i.e. {@code x1.25 = 5/4}: {@code n * log2(n) * 5 / 48} mana per tick. */
    public static final int PE_FULL_NUMERATOR = 5;
    /** The module's internal mana cache; what neither the bound pool nor the tick consumed stays here. */
    public static final int PE_CACHE = 640000;
    /** Half the edge of the wither cube: 3 gives the 7x7x7 centred on the block. */
    public static final int PE_SWEEP_RADIUS = 3;

    private PeManaVacuum() {}

    // ---------------------------------------------------------------- the rate

    /** {@code floor(log2(n))}, and at least 1 so that a single flower is not zero. */
    public static int pe$log2(int n) {
        return n <= 1 ? 1 : 31 - Integer.numberOfLeadingZeros(n);
    }

    /** {@code n} clamped to {@code 0..cap}. */
    public static int pe$clamp(int n, int cap) {
        return Math.max(0, Math.min(n, cap));
    }

    /** {@code n * log2(n)}, the part of the rate a field of {@code n} of one flower contributes. */
    public static int pe$group(int n) {
        final int count = Math.max(0, n);
        return count <= 0 ? 0 : count * pe$log2(count);
    }

    /** Whether <b>both</b> counts sit at their cap, which is the {@code x1.25} of the full field. */
    public static boolean pe$boosted(int daybloom, int nightshade) {
        return pe$clamp(daybloom, PE_DAYBLOOM_CAP) >= PE_DAYBLOOM_CAP
            && pe$clamp(nightshade, PE_NIGHTSHADE_CAP) >= PE_NIGHTSHADE_CAP;
    }

    /**
     * One tick's production in {@value #PE_SCALE}ths of a mana: the daybloom half only in daylight, the nightshade half
     * only outside it ({@code SubTileNightshade.canGeneratePassively} is {@code !isDaytime()}), each multiplied by its own
     * {@code log2}, and the whole thing by the {@code 5/4} bonus while both counts are at their cap.
     */
    public static int pe$rateUnits(int daybloom, int nightshade, boolean daytime) {
        final int day = daytime ? pe$group(pe$clamp(daybloom, PE_DAYBLOOM_CAP)) : 0;
        final int night = daytime ? 0 : pe$group(pe$clamp(nightshade, PE_NIGHTSHADE_CAP));
        final int flowers = day + night;
        if (flowers <= 0) return 0;
        return flowers * (pe$boosted(daybloom, nightshade) ? PE_FULL_NUMERATOR : PE_PLAIN_NUMERATOR);
    }

    /** Adds {@code mana} to the cache and clamps at {@link #PE_CACHE}; nothing is lost at the top, it is simply refused. */
    public static int pe$addCache(int cache, int mana) {
        final long sum = (long) Math.max(0, cache) + Math.max(0, mana);
        return (int) Math.min(PE_CACHE, sum);
    }

    // ---------------------------------------------------------------- the 7x7x7 wither sweep

    /**
     * <b>One sweep of the 7x7x7 cube centred on the module</b>, every tick: each position is handed to
     * {@link PeBotaniaReach#pe$witherPassiveFlower}, which withers exactly the flowers whose subtile answers
     * {@code isPassiveFlower()} - a functional flower, a generator that is not passive, and a prime daybloom all survive -
     * and reproduces Botania's own death sequence rather than deleting the block. Answers how many flowers it withered.
     *
     * <p>Server side only ({@code world.isRemote} is answered by the seam as well, this is the cheap early exit) and the
     * module's own position is skipped: a hatch is not a flower, but a sweep must not depend on that.</p>
     */
    public static int pe$witherSweep(World world, int x, int y, int z) {
        if (world == null || world.isRemote) return 0;
        int withered = 0;
        for (int dx = -PE_SWEEP_RADIUS; dx <= PE_SWEEP_RADIUS; dx++) {
            for (int dy = -PE_SWEEP_RADIUS; dy <= PE_SWEEP_RADIUS; dy++) {
                for (int dz = -PE_SWEEP_RADIUS; dz <= PE_SWEEP_RADIUS; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    if (PeBotaniaReach.pe$witherPassiveFlower(world, x + dx, y + dy, z + dz)) withered++;
                }
            }
        }
        return withered;
    }

    // ---------------------------------------------------------------- the status line

    /** The separator the line joins its facts with: one drawn glyph instead of the two of {@code ", "}. */
    private static final String PE_STATUS_SEPARATOR = " \u00b7 ";

    /**
     * The line the block mirrors to its client for the panel; rebuilt once a second and sent only when it changed.
     *
     * <p><b>Only the facts that have no row of their own.</b> The pane prints both counts - daybloom and nightshade -
     * each on its own row beside its own two clicks ({@code PEGTHatchClient#pe$drawManaVacuumPane}), so repeating them
     * here spent the line's whole width on numbers already on screen and pushed the tail off the panel. What is left is
     * the cache against its cap, the rate of one tick, which half of the day the sweep is in, and the {@code x1.25}
     * multiplier of the both-fields-full state.</p>
     *
     * <p>The counts still decide whether there is a line at all: a chamber with no flower of either half mirrors the
     * empty string, and the pane prints its own sentence for that ({@code pe.gt.hatch.gui.vacuum_empty}).</p>
     */
    public static String pe$statusText(int daybloom, int nightshade, int cache, boolean daytime) {
        final int day = pe$clamp(daybloom, PE_DAYBLOOM_CAP);
        final int night = pe$clamp(nightshade, PE_NIGHTSHADE_CAP);
        if (day <= 0 && night <= 0) return "";
        return "cache " + cache + "/" + PE_CACHE + PE_STATUS_SEPARATOR + pe$rateText(day, night, daytime) + " mana/t"
            + PE_STATUS_SEPARATOR + (daytime ? "day" : "night")
            + (pe$boosted(day, night) ? PE_STATUS_SEPARATOR + "x1.25" : "");
    }

    /**
     * One tick's rate as the status line prints it, remainder included: {@code 213.33} for {@code 2048 * 5 / 48}, the
     * number the class documents above, instead of the {@code 213} a truncation shows. The leftover is
     * {@code units % }{@value #PE_SCALE}, and its hundredths are that leftover times a hundred plus half the scale, all
     * over the scale - rounded half up, so {@code 6} leftover ({@code 12.5} hundredths) prints {@code 13} and not the
     * {@code 12} its truncation would show. Display only: production still writes {@code units / PE_SCALE} and carries the
     * rest in the accumulator.
     */
    public static String pe$rateText(int daybloom, int nightshade, boolean daytime) {
        final int units = pe$rateUnits(daybloom, nightshade, daytime);
        final int hundredths = ((units % PE_SCALE) * 100 + PE_SCALE / 2) / PE_SCALE;
        return (units / PE_SCALE) + (hundredths < 10 ? ".0" : ".") + hundredths;
    }
}
