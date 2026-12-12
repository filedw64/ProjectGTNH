package moze_intel.projecte.integration.gt;

/**
 * The arithmetic behind role 60: GregTech's two overclock coefficients with their floors removed, as pure functions.
 *
 * <p><b>Why the formulas live here and not in the mixin.</b> A mixin cannot be instantiated on its own - its
 * {@code @Shadow} fields are the host's, and only the mixin runtime can bind them - so a formula written inside one can
 * only be observed by launching a game with a formed machine. Everything that decides a number is therefore here, taking
 * the host's terms as plain parameters and answering plain results; {@code PeGtOverclockContinuumMixin} reads the
 * calculator's fields into a {@link PeTerms}, calls {@link #apply}, and writes the answer back. The whole feature is then
 * provable in a unit test ({@code PeContinuumRoleTest#theTwoSplitsMatchTheHostOnEveryStepBoundary} and its neighbours), and
 * the mixin is reduced to field plumbing - the same split {@code PeChanceCollapseMath} and {@code PEMaintenanceDuration}
 * use for the rows before it.</p>
 *
 * <p><b>The two coefficients, and the property that makes them safe.</b></p>
 * <ul>
 * <li><b>Heat discount</b> ({@link #heatDiscount}): {@code base^(deltaK/900)} instead of {@code base^floor(deltaK/900)}.
 * On every multiple of 900K it answers exactly what GregTech charges, so a furnace sitting on a boundary keeps the number
 * its tooltip taught the player ("5% every 900K").</li>
 * <li><b>Heat overclock</b> ({@link #apply}, grade 2+): {@code deltaK/1800} whole perfect overclocks become a fractional
 * share of one. The count the host split between heat and regular overclocks does not move, so the EU/t - which the host
 * charges per level of <em>total</em> overclock - does not move either; only the duration does.</li>
 * <li><b>Regular overclock</b> ({@link #apply}, grade 3): {@code log4(machinePower/recipePower)} stops being floored, so
 * the part of the machine's power that the host discarded between two tiers is spent. {@code 4^n} overclocks cost exactly
 * the available power by construction, which is why the result may never exceed it.</li>
 * </ul>
 *
 * <p><b>Why the grade is a number and not three methods.</b> The grades are cumulative - a block of the line that runs
 * grade 3 must also run the two conversions below it - so one function that branches on the grade cannot express a
 * partial grade by accident, and a caller cannot apply grade 1 twice.</p>
 */
public final class PeContinuumOverclockMath {

    private PeContinuumOverclockMath() {}

    /**
     * The terms {@code OverclockCalculator#calculateOverclock} reads before it floors anything
     * ({@code OverclockCalculator:332-340}). Filled by the mixin, which is the only place that can see them.
     *
     * <p>{@code recipePower} and {@code machinePower} are already scaled by the host exactly as it scales them (parallel,
     * modifiers, amperage rule, and the heat discount - which is continuous for every grade, see
     * {@link #heatDiscount}), so nothing here re-derives a term the host owns.</p>
     */
    public static final class PeTerms {

        /** The recipe duration after the host's modifier, or its supplier's answer; fractional by nature. */
        public double baseDuration;
        /** The batch's EU/t at the recipe's own speed, after parallel, modifiers and the heat discount. */
        public double recipePower;
        /** What the machine may spend: voltage x amperage (or x parallel when it cannot use more amperage). */
        public double machinePower;
        /** GT's default {@code 4}: EU/t multiplied by this per overclock level. */
        public double eutIncreasePerOC = 4.0;
        /** The host's own duration divisor per regular overclock - 2, or 4 on machines with perfect overclock. */
        public double durationDecreasePerOC = 2.0;
        /** Whether the host granted heat overclocks at all ({@code OverclockCalculator:402}). */
        public boolean heatOC;
        /** The host's no-overclock path, which spends nothing and shortens nothing. */
        public boolean noOverclock;
        /** The host's amperage rule: when false, the voltage-tier ceiling below applies. */
        public boolean amperageOC;
        /** The host's ceiling on overclock count ({@code maxOverclocks}). */
        public int maxOverclocks = Integer.MAX_VALUE;
        /** The heat the recipe requires ({@code recipeHeat}). */
        public int recipeHeat;
        /** The heat the machine has ({@code machineHeat}). */
        public int machineHeat;
        /** {@code max(log4ceil(machineVoltage/8), 1)}: the machine's own voltage tier. */
        public int voltageTierMachine;
        /** {@code max(log4ceil(recipeEUt/8), 1)}: the tier the recipe starts at. */
        public int voltageTierRecipe;
    }

    /** What the host's two result fields get, plus the overclock count it reports in its own {@code overclocks} field. */
    public static final class PeResult {

        /** EU/t the batch costs, after every overclock level bought. */
        public long consumption;
        /** Ticks the batch takes; never below one, as the host clamps it. */
        public int duration;
        /** The whole overclocks bought, i.e. what the host's own {@code overclocks} field would hold. */
        public int overclocks;
    }

    /**
     * The heat discount on the curve: {@code base^(deltaK/900)}, the host's {@code base^floor(deltaK/900)} without the
     * floor.
     *
     * <p>A recipe hotter than the machine (a negative delta) and a machine that never enabled the discount both answer
     * exactly {@code 1}, which is what the host answers for them: no step has been completed, and a negative one is not a
     * discount. The base is the caller's, because TecTech's smelting module hands in a per-machine multiplier
     * ({@code MTESmeltingModule:135}) instead of GregTech's default 0.95.</p>
     */
    public static double heatDiscount(double base, int deltaK) {
        if (deltaK <= 0) return 1.0;
        return Math.pow(base, deltaK / (double) PeContinuum.HEAT_DISCOUNT_STEP);
    }

    /**
     * The host's {@code calculateOverclock} with the two floors removed, for a calculator marked with {@code grade}.
     *
     * <p>A grade below {@link PeContinuum#GRADE_HEAT_OVERCLOCK} is answered with the <b>host's own numbers</b> (integer
     * heat share, integer count): the first conversion is a multiplier applied to the recipe power before any of this
     * runs ({@link #heatDiscount}), so such a machine must never have its split rewritten - and a caller that asks anyway
     * gets what GregTech would have given it rather than a grade it did not buy.</p>
     */
    public static PeResult apply(PeTerms terms, int grade) {
        final PeResult result = new PeResult();
        if (terms.noOverclock) {
            // The host's own first branch (:346-350): nothing is bought, nothing is shortened.
            result.consumption = (long) Math.ceil(terms.recipePower);
            result.duration = (int) Math.ceil(terms.baseDuration);
            result.overclocks = 0;
            return result;
        }
        // The host floors this through GTUtility.log4 (:343); kept exact so the grade decides the floor.
        final double log4Ratio = Math.log(terms.machinePower / Math.max(terms.recipePower, 32.0)) / Math.log(4.0);
        if (grade >= PeContinuum.GRADE_REGULAR_OVERCLOCK) return regularContinuous(terms, result, log4Ratio);
        return heatContinuous(terms, result, log4Ratio, grade >= PeContinuum.GRADE_HEAT_OVERCLOCK);
    }

    /**
     * The host's integer count, split into a heat share and the regular remainder.
     *
     * <p>The count is the host's ({@code :389-399}, voltage ceiling and all), and so is the EU/t - the host charges per
     * level of the total count, which is unchanged. Only the split moves: at grade 2 a furnace 900K over now shortens by
     * {@code /4^0.5 = /2} where the host shortened by nothing, and a furnace on a boundary gets the host's own numbers;
     * below grade 2 ({@code fractionalHeat == false}) even the split is the host's integer one.</p>
     */
    private static PeResult heatContinuous(PeTerms terms, PeResult result, double log4Ratio, boolean fractionalHeat) {
        int levels = (int) Math.floor(Math.max(log4Ratio, 0.0));
        levels = Math.min(terms.maxOverclocks, levels);
        if (!terms.amperageOC) levels = Math.min(levels, terms.voltageTierMachine - terms.voltageTierRecipe);
        levels = Math.max(levels, 0);

        final double heat = heatShare(terms, levels, fractionalHeat);
        final double regular = Math.max(levels - heat, 0.0);
        result.overclocks = levels;
        result.consumption = (long) Math.ceil(terms.recipePower * Math.pow(terms.eutIncreasePerOC, levels));
        result.duration = (int) Math.max(
            terms.baseDuration / Math.pow(PeContinuum.HEAT_OVERCLOCK_DIVISOR, heat)
                / Math.pow(terms.durationDecreasePerOC, regular),
            1.0);
        return result;
    }

    /**
     * Grade 3: the count itself is fractional, so the machine spends all of its power instead of the largest whole
     * multiple of four that fits.
     *
     * <p><b>The one guard.</b> {@code 4^n} overclocks cost exactly the machine's power, so the host's {@code Math.ceil}
     * on the result can land one EU/t above it and a machine then reports "not enough power" for a batch it can actually
     * run. The ceiling is therefore capped at the machine's own power whenever the machine can afford the bare recipe
     * ({@code log4Ratio > 0}, which is the only case the overshoot can bite: below it the cost is the recipe's own EU/t
     * and the machine must keep saying "not enough power").</p>
     */
    private static PeResult regularContinuous(PeTerms terms, PeResult result, double log4Ratio) {
        double levels = Math.max(log4Ratio, 0.0);
        if (!terms.amperageOC) levels = Math.min(levels, terms.voltageTierMachine - terms.voltageTierRecipe);
        levels = Math.min(levels, Math.max(terms.maxOverclocks, 0));
        levels = Math.max(levels, 0.0);

        final double heat = heatShare(terms, levels, true);
        final double regular = Math.max(levels - heat, 0.0);
        result.overclocks = (int) Math.floor(levels);

        final long powerCeiling = (long) terms.machinePower;
        long consumption = (long) Math.ceil(terms.recipePower * Math.pow(terms.eutIncreasePerOC, levels));
        if (log4Ratio > 0.0 && consumption > powerCeiling) consumption = powerCeiling;
        result.consumption = consumption;
        result.duration = (int) Math.max(
            terms.baseDuration / Math.pow(PeContinuum.HEAT_OVERCLOCK_DIVISOR, heat)
                / Math.pow(terms.durationDecreasePerOC, regular),
            1.0);
        return result;
    }

    /**
     * How many whole overclocks the heat difference covers, capped by what the host allows ({@code min(deltaK/1800,
     * available)}) - fractional from grade 2 on, which is the point of it here, and the host's own integer division below
     * that.
     *
     * <p>A negative heat difference contributes nothing rather than a negative share: a recipe above the machine's heat
     * is not runnable by the hosts that read this row, and a negative share would <em>lengthen</em> the batch.</p>
     */
    private static double heatShare(PeTerms terms, double available, boolean fractional) {
        if (!terms.heatOC) return 0.0;
        final int deltaK = Math.max(terms.machineHeat - terms.recipeHeat, 0);
        if (!fractional) return Math.min(deltaK / PeContinuum.HEAT_OVERCLOCK_STEP, (int) available);
        return Math.min(deltaK / (double) PeContinuum.HEAT_OVERCLOCK_STEP, available);
    }
}
