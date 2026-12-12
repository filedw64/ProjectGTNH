package moze_intel.projecte.integration.gt;

import java.util.Locale;

import net.minecraft.util.StatCollector;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * Role 60, <b>连续统化</b> (continuum mechanics): the row that replaces GregTech's stair-step stat coefficients with the
 * continuous curve they were sampled from.
 *
 * <p><b>What a stair-step coefficient is.</b> Three of GregTech's stat formulas quantise a continuous input into
 * integer steps before applying it - and each of the three is advertised in a tooltip in exactly that form:</p>
 * <ul>
 * <li>the blast furnace's heat discount, {@code OverclockCalculator.java:327-330}: {@code (machineHeat - recipeHeat) /
 * 900} whole steps of {@code x0.95} - "reduces EU usage by 5% every 900K above the recipe requirement"
 * ({@code MTEElectricBlastFurnace.java:119-129});</li>
 * <li>the same furnace's heat overclock, {@code OverclockCalculator.java:402}: {@code (machineHeat - recipeHeat) / 1800}
 * whole perfect overclocks - "every 1800K over the recipe requirement grants 1 perfect overclock"
 * ({@code MTEElectricBlastFurnace.java:130-136});</li>
 * <li>the regular overclock count, {@code OverclockCalculator.java:343/389}: {@code floor(log4(machinePower /
 * recipePower))} whole overclocks, whose remainder is thrown away.</li>
 * </ul>
 *
 * <p><b>What "continuous" means here.</b> The same curve, evaluated at the exact input instead of at the step below it:
 * {@code 0.95^(deltaK/900)} rather than {@code 0.95^floor(deltaK/900)}, {@code 4^(deltaK/1800)} rather than
 * {@code 4^floor(deltaK/1800)}, and a fractional {@code log4} instead of a floored one. The three curves agree with the
 * host's arithmetic at every multiple of their step and differ only in between, where the host leaves a value on the
 * table - so no recipe the host could run becomes slower, and every step boundary keeps the number the player has
 * learned. The per-kelvin forms of the first two are {@link #heatDiscountPercentPerKelvin()} and
 * {@link #heatOverclockPercentPerKelvin()}: 0.0057%/K and 0.0770%/K, i.e. exactly 5% per 900K and exactly one perfect
 * overclock per 1800K when multiplied back up.</p>
 *
 * <p><b>Graded by the block, one row.</b> The three blocks of the line do not need three rows: the row is one switch and
 * the <em>block</em> decides how deep the continuum goes ({@link #gradeOf}), the same way
 * {@code PeBigParallel#rank} decides the parallel ceiling. The three grades are named after the ladder of regularity they
 * walk - dark matter <b>连续化</b> (continuization: the heat discount), red matter <b>光滑化</b> (smoothification: plus
 * the fractional heat overclock) and the celestial block <b>全纯解析化</b> (holomorphization: plus the fractional regular
 * overclock) - so the row's title on a block already says both what the module is called and how far it goes
 * ({@code pe.gt.hatch.role.<block>.continuum_mechanics}).</p>
 *
 * <p><b>Where the grade is applied.</b> Nothing here computes a statistic: the arithmetic lives in
 * {@code PeGtOverclockContinuumMixin} (the three formulas) and this class only answers <em>which grade</em> a machine
 * runs and what the two derived percentages are for the tooltip. That split is deliberate - the mixin must be readable
 * as "same formula, no floor", while the grade table has to be readable as a table.</p>
 */
public final class PeContinuum {

    /** Dark matter: the heat discount only, i.e. the tooltip line the row was written for. */
    public static final int GRADE_HEAT_DISCOUNT = PeContinuumCalculator.GRADE_OFF + 1;
    /** Red matter: the heat discount plus a fractional share of the heat perfect overclock. */
    public static final int GRADE_HEAT_OVERCLOCK = GRADE_HEAT_DISCOUNT + 1;
    /** Pan-galactic: the two above plus a fractional regular overclock. */
    public static final int GRADE_REGULAR_OVERCLOCK = GRADE_HEAT_OVERCLOCK + 1;

    /**
     * GregTech's own heat-discount step, {@code OverclockCalculator.HEAT_DISCOUNT_THRESHOLD} (:74). Repeated as a
     * literal because that field is a {@code static final int} whose constant value javac inlines into every use - a
     * {@code @Shadow} of it would be a field the optimiser is free to have removed.
     */
    public static final int HEAT_DISCOUNT_STEP = 900;
    /**
     * GregTech's heat perfect-overclock step, {@code OverclockCalculator.HEAT_OVERCLOCK_THRESHOLD} (:75), inlined for
     * the reason above.
     */
    public static final int HEAT_OVERCLOCK_STEP = 1800;
    /**
     * GregTech's default per-step multiplier of the heat discount, {@code OverclockCalculator.heatDiscountExponent}
     * (:63). Only used for the tooltip percentage; the formula itself reads the calculator's own field, because
     * TecTech's smelting module overrides it per machine ({@code MTESmeltingModule.java:135}).
     */
    public static final double HEAT_DISCOUNT_BASE = 0.95;
    /** The heat overclock's per-step duration divisor, {@code OverclockCalculator.durationDecreasePerHeatOC} (:57). */
    public static final double HEAT_OVERCLOCK_DIVISOR = 4.0;

    private PeContinuum() {}

    /**
     * The row's grade on the block that carries it: dark matter is the first conversion, red matter the first two and the
     * celestial block all three.
     *
     * <p>Delegated to {@code PeBigParallel#rank}, which already answers exactly this ordering for the parallel ceiling -
     * one table, so a fourth block of the line cannot end up ranked differently in the two rows that read it. Read off the
     * class rather than off a field, so no save file, panel value or edit can disagree with the block the player placed.
     */
    public static int gradeOf(MTEHatchProjectEBase host) {
        return PeBigParallel.rank(host);
    }

    /**
     * The grade {@code machine} runs: the <b>highest</b> grade among the blocks of the line standing in it, or the one of
     * the controller it inherits from, or {@link PeContinuumCalculator#GRADE_OFF}.
     *
     * <p><b>Why the highest and not the first found.</b> A structure may hold two blocks of the line - nothing forbids a
     * dark matter block next to a pan-galactic one - and asking {@link PeBigParallel#moduleHost} would answer whichever
     * was attached first, i.e. a grade that depends on the order the player built in. The parallel ceiling next door
     * already settled that question the same way ({@code PeBigParallel#rank}: "highest installed tier wins; modifiers
     * never multiply each other"), so the two rows read the same rule and two blocks can never stack.</p>
     *
     * <p>The local answer comes from {@code PeBigParallel#highestRank}, which walks the same list {@code hostOf} walks,
     * without allocating, because this call runs once per recipe check of every machine in the pack. Only when no local
     * block carries the row does the question move to the controller a module inherits from
     * ({@link PeCelestialModules#inheritedHost}), which is what makes the row work on a Godforge module or a space
     * elevator module whose structure has no block of ours of its own.</p>
     */
    public static int grade(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase)) return PeContinuumCalculator.GRADE_OFF;
        final int local = PeBigParallel.highestRank((MTEMultiBlockBase) machine, HatchRole.CONTINUUM_MECHANICS);
        if (local != PeContinuumCalculator.GRADE_OFF) return local;
        final MTEHatchProjectEBase inherited = PeCelestialModules.inheritedHost(machine, HatchRole.CONTINUUM_MECHANICS);
        return inherited == null ? PeContinuumCalculator.GRADE_OFF : gradeOf(inherited);
    }

    /**
     * Marks {@code calculator} with the grade of {@code machine}, called once per recipe check from
     * {@code ProcessingLogic#validateAndCalculateRecipe}. A calculator that is not one of GT's own - a subclass that
     * replaced the interface away - is left alone, and so is a machine with no block of ours in it: this method writes
     * nothing on the common path.
     */
    public static void mark(IVoidable machine, Object calculator) {
        if (machine == null || !(calculator instanceof PeContinuumCalculator)) return;
        final int grade = grade(machine);
        if (grade == PeContinuumCalculator.GRADE_OFF) return;
        ((PeContinuumCalculator) calculator).pe$setContinuumGrade(grade);
    }

    /**
     * The heat discount per kelvin, in percent: {@code 5% / 900K} exactly, evaluated as the curve rather than as the
     * division ({@code 5.0/900.0} is the linear approximation and lands on 0.0056 instead of 0.0057).
     */
    public static double heatDiscountPercentPerKelvin() {
        return (1.0 - Math.pow(HEAT_DISCOUNT_BASE, 1.0 / HEAT_DISCOUNT_STEP)) * 100.0;
    }

    /**
     * The recipe-time cut per kelvin, in percent, from the heat perfect overclock: one whole {@code /4} per 1800K, so
     * the thousandth of the curve is {@code 1 - 4^(-1/1800)} = 0.0770%/K, i.e. time halves every 900K.
     */
    public static double heatOverclockPercentPerKelvin() {
        return (1.0 - Math.pow(HEAT_OVERCLOCK_DIVISOR, -1.0 / HEAT_OVERCLOCK_STEP)) * 100.0;
    }

    /**
     * The line the tooltip mixin appends to the machine that carries the first conversion
     * ({@code PeGtContinuumTooltipMixin}, host {@code MTEElectricBlastFurnace}).
     *
     * <p><b>Why the numbers are formatted here.</b> The two percentages are derived from the formulas, not typed into
     * the lang file: a wave that changes a step or a base changes one constant and both languages follow. The formatting
     * is pinned to {@link Locale#ROOT} because a locale that writes {@code 0,0057} would put a comma inside a sentence
     * this mod also prints in {@code en_US}.</p>
     */
    public static String tooltipLine() {
        return StatCollector.translateToLocalFormatted("pe.continuum.tooltip",
            pe$percent(heatDiscountPercentPerKelvin()), pe$percent(heatOverclockPercentPerKelvin()));
    }

    /** Four decimals, one dot, whatever the client's locale is. */
    private static String pe$percent(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
