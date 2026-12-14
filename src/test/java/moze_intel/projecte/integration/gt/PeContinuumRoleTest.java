package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import org.junit.Test;

import gregtech.api.enums.HatchElement;

/**
 * Role 60, 连续统化: the row itself, the two derived percentages it advertises, and the wiring that has to exist for the
 * row to reach a machine at all.
 *
 * <p><b>Why the table and the sources, and not a machine.</b> {@link HatchRole} is loadable in this JVM (every role-table
 * test here pins it), but a block is not: constructing an {@code MTEHatchProjectEBase} needs a formed GregTech tile, so
 * the grade a block answers ({@link PeContinuum#gradeOf} via {@code instanceof}) can only be seen in game. The
 * <em>arithmetic</em> however is not in the mixin but in {@link PeContinuumOverclockMath}, as plain functions over plain
 * terms - which is what makes the formulas provable here, without a world. This file therefore asserts three things: the
 * row's place in the save format, the formulas themselves (on their step boundaries and between them), and the wiring
 * that has to exist for the row to reach a machine at all - the five places a half-landed row fails silently.</p>
 *
 * <p><b>The percentages are asserted as identities, not as literals.</b> "0.0057% per kelvin" is only meaningful if 900
 * of them are exactly the host's 5%, and "0.0770% per kelvin" only if 1800 of them are exactly one perfect overclock -
 * so the two assertions below multiply back up to 5% and to {@code /4} and check those, which is what the lang text
 * promises the player. The two literals are then pinned as the four-decimal strings the language files print.</p>
 */
public class PeContinuumRoleTest {

    /** The row this file is about; the ordinal it must keep for every existing world's saved mask. */
    private static final HatchRole ROLE = HatchRole.CONTINUUM_MECHANICS;

    /** The row's ordinal: the table is sixty-two rows, so this row keeps the ordinal it shipped with. */
    private static final int ORDINAL = 59;

    /** The suffix the constructor's first argument gives it, i.e. the tail of every language key it owns. */
    private static final String SUFFIX = "continuum_mechanics";

    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    private static final String MIXINS = "src/main/java/moze_intel/projecte/mixins/";

    private static final String LANG = "src/main/resources/assets/projecte/lang/";

    // ---------------------------------------------------------------- the row in the save format

    /**
     * Sixty rows, this one last: the ordinal is the bit position of the saved mask ({@code HatchRole#bit}), so a row that
     * moved would silently rewrite what every placed block of ours has switched on. The row is a live row (an
     * unimplemented one is drawn as a placeholder and prints no body), and it is a <b>standard</b> row: it lives in the
     * output-bus slot of its host, which is how the block is collected without owning a port.
     */
    @Test
    public void theRowClosesTheFrozenTable() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table must be sixty-seven rows", 67, all.length);
        assertEquals("the continuum row must still sit on its own ordinal", ROLE, all[ORDINAL]);
        // 表尾是这一波之后追加的两行细菌培养缸模块，顺序就是声明顺序：连续统化、人造生物圈、天国计划。
        // By ordinal rather than by distance from the end: the ordinal is the save format and never moves, while
        // "N rows from the end" has to be re-derived every time a wave appends rows - which is what broke here.
        assertSame("the continuum row sits on ordinal 59", HatchRole.CONTINUUM_MECHANICS, all[59]);
        assertSame("behind it the red matter bacterial vat row", HatchRole.BIOSPHERE_RED, all[60]);
        assertSame("then the pan-galactic one", HatchRole.HEAVEN_PLAN_PAN, all[61]);
        assertSame("then the underground-oil guard", HatchRole.OIL_FIELD_GUARD, all[62]);
        assertSame("row 64 is the wireless send bus", HatchRole.WIRELESS_SEND_BUS, all[63]);
        assertSame("row 65 is the manual fluid input hatch", HatchRole.MANUAL_FLUID_INPUT, all[64]);
        assertSame("row 67 ends the table", HatchRole.NYAR_TOUCH_NET, all[66]);
        assertSame("nothing is declared behind it", HatchRole.NYAR_TOUCH_NET, all[all.length - 1]);
        assertEquals("the row's ordinal is the save format", ORDINAL, ROLE.ordinal());
        assertEquals("one row, one bit", 1L << ORDINAL, ROLE.bit());
        assertTrue("the row must have code behind it", ROLE.implemented());
        assertEquals("pe.gt.hatch.role." + SUFFIX, ROLE.langKey());
        assertEquals(SUFFIX, ROLE.suffix());
        assertEquals("the row adds a capability to its host, so it lives in the output bus slot", HatchRole.Target.OUTPUT_BUS,
            ROLE.target());
        assertTrue("the output bus is a GregTech family", ROLE.target().standard());
        assertEquals(HatchElement.OutputBus, ROLE.target().element());
    }

    // ---------------------------------------------------------------- the two percentages

    /**
     * {@code 0.0057%} per kelvin is the host's "5% every 900K" curve, sampled per kelvin: 900 of them must be exactly a
     * 5% cut, and the four-decimal form the language files print must be {@code 0.0057}.
     */
    @Test
    public void theHeatDiscountPerKelvinIsTheHostsFivePercentPerNineHundred() {
        final double perKelvin = PeContinuum.heatDiscountPercentPerKelvin();
        assertEquals("900 kelvin must cost exactly what GregTech charges for 900 kelvin", 0.05,
            1.0 - Math.pow(1.0 - perKelvin / 100.0, PeContinuum.HEAT_DISCOUNT_STEP), 1.0e-12);
        assertEquals("the number both language files print", "0.0057",
            String.format(Locale.ROOT, "%.4f", perKelvin));
        // The curve is not the linear 5/900 division it rounds to: sampling a geometric curve is the whole point.
        assertTrue("the curve must not be the linear 5/900 division", Math.abs(perKelvin - 5.0 / 900.0) > 1.0e-7);
        assertTrue(perKelvin > 0.0 && perKelvin < 0.05);
    }

    /**
     * {@code 0.0770%} per kelvin becomes one whole perfect overclock per 1800K: 900 kelvin must halve the duration
     * exactly, and the four-decimal form is {@code 0.0770}.
     */
    @Test
    public void theHeatOverclockPerKelvinHalvesTheDurationEveryNineHundred() {
        final double perKelvin = PeContinuum.heatOverclockPercentPerKelvin();
        // speedup after n kelvin = 1/(1-perKelvin/100)^n; after 900 of them it must be exactly 2.
        assertEquals("900 kelvin must be exactly one halving of the recipe time", 2.0,
            Math.pow(1.0 / (1.0 - perKelvin / 100.0), PeContinuum.HEAT_OVERCLOCK_STEP / 2.0), 1.0e-9);
        assertEquals("1800 kelvin must be exactly the host's one perfect overclock", 4.0,
            Math.pow(1.0 / (1.0 - perKelvin / 100.0), PeContinuum.HEAT_OVERCLOCK_STEP), 1.0e-9);
        assertEquals("the number both language files print", "0.0770",
            String.format(Locale.ROOT, "%.4f", perKelvin));
    }

    /**
     * The two conversions are graded, and the grades are ordered as the row documents them: dark matter samples the first,
     * red matter the first two, the celestial block all three. The constants are read instead of the blocks (which cannot
     * be built here), so what is pinned is that the grade table can express three depths and starts above zero.
     */
    @Test
    public void theGradesAreThreeOrderedDepthsAboveOff() {
        assertEquals(0, PeContinuumCalculator.GRADE_OFF);
        assertEquals(1, PeContinuum.GRADE_HEAT_DISCOUNT);
        assertEquals(2, PeContinuum.GRADE_HEAT_OVERCLOCK);
        assertEquals(3, PeContinuum.GRADE_REGULAR_OVERCLOCK);
        // One step per conversion, in the order the mixin applies them: each grade is the previous one plus a row.
        assertEquals(PeContinuum.GRADE_HEAT_DISCOUNT + 1, PeContinuum.GRADE_HEAT_OVERCLOCK);
        assertEquals(PeContinuum.GRADE_HEAT_OVERCLOCK + 1, PeContinuum.GRADE_REGULAR_OVERCLOCK);
    }

    // ---------------------------------------------------------------- the arithmetic

    /**
     * <b>Conversion 1 agrees with the host on every step boundary.</b> On a multiple of 900K the curve answers exactly the
     * host's {@code 0.95^steps}, which is the property that makes the row safe: a furnace on a boundary pays what the
     * tooltip said it would. Between two boundaries it samples the same curve - 450K over is {@code sqrt(0.95)}, not the
     * host's nothing - and a recipe hotter than the machine, or a machine that never enabled the discount, answers
     * exactly 1.
     */
    @Test
    public void theHeatDiscountCurveMatchesTheHostOnEveryStepBoundary() {
        final double base = PeContinuum.HEAT_DISCOUNT_BASE;
        assertEquals("no heat difference is no discount", 1.0, PeContinuumOverclockMath.heatDiscount(base, 0), 0.0);
        assertEquals("a hotter recipe is no discount", 1.0, PeContinuumOverclockMath.heatDiscount(base, -1800), 0.0);
        assertEquals("900K is the host's one step", 0.95, PeContinuumOverclockMath.heatDiscount(base, 900), 1.0e-12);
        assertEquals("1800K is the host's two steps", 0.95 * 0.95, PeContinuumOverclockMath.heatDiscount(base, 1800),
            1.0e-12);
        assertEquals("450K is half a step on the curve", Math.sqrt(0.95),
            PeContinuumOverclockMath.heatDiscount(base, 450), 1.0e-12);
        // Strictly between the host's answers, everywhere between two boundaries: never worse than the step below it.
        for (int deltaK = 1; deltaK < 3600; deltaK++) {
            final double curve = PeContinuumOverclockMath.heatDiscount(base, deltaK);
            final double host = Math.pow(base, deltaK / PeContinuum.HEAT_DISCOUNT_STEP);
            assertTrue("the curve must never cost more than the host at deltaK=" + deltaK, curve <= host + 1.0e-12);
        }
    }

    /**
     * <b>Conversions 2 and 3 agree with the host on every step boundary and differ only between them.</b> One whole heat
     * overclock is the host's {@code /4} and no heat at all is the host's batch untouched; half of one is
     * {@code /4^0.5}; and a fractional regular count of 0.5 charges exactly the power it was given and runs
     * {@code /2^0.5}.
     */
    @Test
    public void theTwoSplitsMatchTheHostOnEveryStepBoundary() {
        // Grade 2, one whole heat overclock: the host's own numbers, because the share happens to be an integer.
        PeContinuumOverclockMath.PeResult grade2 = PeContinuumOverclockMath
            .apply(terms(1000.0, 64.0, 64.0 * 4.0, 1800), PeContinuum.GRADE_HEAT_OVERCLOCK);
        assertEquals("one whole heat overclock is the host's fourth", 250, grade2.duration);
        assertEquals("the host's EU/t for one level", 256L, grade2.consumption);
        assertEquals(1, grade2.overclocks);

        // Grade 2, half a heat overclock: the budget allows one level, the heat covers half of it.
        grade2 = PeContinuumOverclockMath.apply(terms(1000.0, 64.0, 64.0 * 4.0, 900),
            PeContinuum.GRADE_HEAT_OVERCLOCK);
        assertEquals("half a heat share: /4^0.5 then /2^0.5", (int) (1000.0 / Math.pow(4.0, 0.5) / Math.pow(2.0, 0.5)),
            grade2.duration);
        assertEquals("the host's EU/t must not move with the split", 256L, grade2.consumption);

        // Grade 3 on a boundary: 4x the power is exactly one whole level, i.e. the host's own answer.
        final PeContinuumOverclockMath.PeResult grade3 = PeContinuumOverclockMath
            .apply(terms(1000.0, 64.0, 64.0 * 4.0, 0), PeContinuum.GRADE_REGULAR_OVERCLOCK);
        assertEquals("4x power is one whole overclock", 1, grade3.overclocks);
        assertEquals(500, grade3.duration);
        assertEquals(256L, grade3.consumption);

        // Grade 3 in between: 2x the power is log4(2) = 0.5 levels, and it charges all of it.
        final PeContinuumOverclockMath.PeResult half = PeContinuumOverclockMath
            .apply(terms(1000.0, 64.0, 64.0 * 2.0, 0), PeContinuum.GRADE_REGULAR_OVERCLOCK);
        assertEquals("half a level is no whole level", 0, half.overclocks);
        assertEquals("half a level halves the time", (int) (1000.0 / Math.pow(2.0, 0.5)), half.duration);
        assertEquals("half a level costs exactly the power offered", 128L, half.consumption);
    }

    /**
     * <b>A power-starved machine keeps saying so.</b> When the machine cannot afford the bare recipe the count is zero
     * and the batch costs the recipe's own EU/t - above the machine's power, which is exactly what GregTech reads as "not
     * enough power". The grade-3 power ceiling must not paper over that.
     */
    @Test
    public void aPowerStarvedMachineKeepsTheHostsConsumption() {
        final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath
            .apply(terms(1000.0, 512.0, 64.0, 0), PeContinuum.GRADE_REGULAR_OVERCLOCK);
        assertEquals("no level is affordable", 0, result.overclocks);
        assertEquals("the batch must cost the recipe's EU/t, not the machine's", 512L, result.consumption);
        assertTrue("which is more than the machine has", result.consumption > 64L);
    }

    /**
     * <b>The continuous count never overcharges.</b> Across a sweep of power ratios - exactly where the host's floor leaves
     * a remainder behind - the grade-3 EU/t never lands above the machine's own power, and never below what an exact
     * {@code 4^n} would cost.
     */
    @Test
    public void theContinuousCountNeverOvercharges() {
        for (double ratio = 1.0; ratio <= 64.0; ratio += 0.125) {
            // A machine's power is a product of whole numbers (voltage x amperage/parallel), so the sweep floors it too:
            // a fractional ceiling is not a state GregTech can be in, and the one-EU/t overshoot only shows on integral
            // power anyway.
            final double machinePower = Math.floor(100.0 * ratio);
            final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath
                .apply(terms(1000.0, 100.0, machinePower, 0), PeContinuum.GRADE_REGULAR_OVERCLOCK);
            assertTrue("ratio " + ratio + " must not cost more than the machine has",
                result.consumption <= (long) machinePower);
            assertTrue("ratio " + ratio + " must cost what the recipe plus its overclocks cost",
                result.consumption >= 100L);
            assertTrue("ratio " + ratio + " must still shorten the recipe", result.duration <= 1000);
            assertTrue("ratio " + ratio + " must never go below a tick", result.duration >= 1);
        }
    }

    /**
     * <b>The heat share can never exceed the overclocks the power bought.</b> Heat is free but it is not extra: the host
     * splits a fixed count into a heat part and a regular part, and the continuous version may only move where the split
     * sits.
     */
    @Test
    public void theHeatShareIsCappedByTheOverclocksBought() {
        // 10 perfect overclocks' worth of heat, but only one level of power: the share is one, not ten.
        final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath
            .apply(terms(18000.0, 64.0, 64.0 * 4.0, 18000), PeContinuum.GRADE_HEAT_OVERCLOCK);
        assertEquals("one level bought is one level spent", 1, result.overclocks);
        assertEquals("all of it may be heat", 18000 / 4, result.duration);
    }

    /**
     * <b>A grade below the second conversion is answered with the host's own numbers.</b> 900K of heat buys no heat share
     * - the host's integer division grants nothing below 1800K - so the one level the power bought is spent as a regular
     * overclock ({@code /2}), not as a perfect one ({@code /4}), and the EU/t is the host's. A caller that asks for a grade
     * the block does not have must not be paid for it.
     */
    @Test
    public void aGradeBelowTheHeatOverclockKeepsTheHostsIntegerSplit() {
        final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath
            .apply(terms(1000.0, 64.0, 64.0 * 4.0, 900), PeContinuum.GRADE_HEAT_DISCOUNT);
        assertEquals("no heat share below 1800K, so the level is a regular one", 500, result.duration);
        assertEquals("one level bought, so the host's EU/t", 256L, result.consumption);
        assertEquals(1, result.overclocks);
        // And on a boundary the integer split is the same as the fractional one, which is the row's safety property.
        final PeContinuumOverclockMath.PeResult boundary = PeContinuumOverclockMath
            .apply(terms(1000.0, 64.0, 64.0 * 4.0, 1800), PeContinuum.GRADE_HEAT_DISCOUNT);
        assertEquals("1800K is one whole heat overclock even for the host", 250, boundary.duration);
    }

    /**
     * The no-overclock path is the host's: nothing bought, nothing shortened. A machine that opts out of overclocking is
     * not a machine the row changes.
     */
    @Test
    public void aMachineWithoutOverclockingKeepsBothOfTheHostsNumbers() {
        final PeContinuumOverclockMath.PeTerms terms = terms(1000.0, 64.0, 64.0 * 16.0, 0);
        terms.noOverclock = true;
        final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath
            .apply(terms, PeContinuum.GRADE_REGULAR_OVERCLOCK);
        assertEquals("the recipe's own EU/t", 64L, result.consumption);
        assertEquals("the recipe's own duration", 1000, result.duration);
        assertEquals("nothing was bought", 0, result.overclocks);
    }

    // ---------------------------------------------------------------- the wiring

    /**
     * Every place a row has to be named for it to work, in one test: the three blocks that carry it (and only those three,
     * one naming each), the mixin list that has to load both of its mixins, and the panel branch that decides the row's
     * pane. A row added to the enum alone is stored, synced and shown, and does nothing - which is exactly the failure
     * this file exists to catch.
     */
    @Test
    public void theRowIsCarriedByExactlyTheThreeBlocksAndItsMixinsAreRegistered() throws IOException {
        for (String block : Arrays.asList("MTEHatchDarkMatterSuper.java", "MTEHatchRedMatterUltimate.java",
            "MTEHatchPanGalactic.java")) {
            // The needle dropped its closing paren when rows 61/62 were appended behind this one: what the assertion is
            // about is "named exactly once in this block's supported set", and the row that ends that set is no longer this
            // one. Counting the bare reference keeps the strength (once per block) without pinning the row's position in it.
            assertEquals(block + " must carry the row exactly once", 1,
                count(read(SOURCE + block), "HatchRole.CONTINUUM_MECHANICS"));
        }
        final String plugin = read(MIXINS + "ae2/AEMixinPlugin.java");
        assertEquals("the arithmetic mixin must be registered", 1, count(plugin, "\"PeGtOverclockContinuumMixin\""));
        assertEquals("the tooltip mixin must be registered", 1, count(plugin, "\"PeGtContinuumTooltipMixin\""));
        assertEquals("the panel must give the row its notes pane", 1,
            count(read(SOURCE + "PEGTHatchClient.java"), "case CONTINUUM_MECHANICS:"));
        assertEquals("the grade hand-off must happen on the calculator path", 1,
            count(read(MIXINS + "gt/PeGtCelestialOverclockMixin.java"), "PeContinuum.mark(machine, calculator)"));
        // Both conversions must hang off the two host methods and capture nothing else: one injection each, or a machine
        // whose numbers moved for a reason the row does not document.
        final String overclock = read(MIXINS + "gt/PeGtOverclockContinuumMixin.java");
        assertEquals("one injection on the heat discount", 1, count(overclock, "method = \"calculateHeatDiscountMultiplier\""));
        assertEquals("one injection on the overclock split", 1, count(overclock, "method = \"calculateOverclock\""));
    }

    /**
     * Both language files name the row - its plain title, its three tiered titles, its body and its hint - exactly once,
     * and the tooltip line the blast furnace prints exactly once. A key written twice is a file only the first of which
     * the loader reads; a missing one is a panel printing a raw key, or a tooltip line printing {@code %s}.
     */
    @Test
    public void bothLanguagesNameTheRowAndItsTooltip() throws IOException {
        final List<String> keys = Arrays.asList("pe.gt.hatch.role." + SUFFIX,
            "pe.gt.hatch.role.dark_matter." + SUFFIX, "pe.gt.hatch.role.red_matter." + SUFFIX,
            "pe.gt.hatch.role.pan_galactic." + SUFFIX, "pe.gt.hatch.gui." + SUFFIX + "_body",
            "pe.gt.hatch.gui." + SUFFIX + "_hint", "pe.continuum.tooltip");
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            for (String key : keys) {
                assertEquals(file + " must define " + key + " exactly once", 1, count(text, key + "="));
            }
            // The tooltip is a format string with the two percentages in it; a key without both would print one number.
            final String line = line(text, "pe.continuum.tooltip=");
            assertEquals(file + " must print both percentages", 2, count(line, "%s"));
        }
    }

    /**
     * <b>Every tier has a title of its own.</b> One row deepens by tier, so the tier's name is the only thing that tells
     * the player which depth a block runs - 连续化 / 光滑化 / 全纯解析化 on the three blocks of the line. A tier left on the
     * family's plain name would hide that it is a tier at all, and two tiers sharing a title would make three different
     * blocks read the same in the panel; both are one forgotten lang line, which is what this pins.
     */
    @Test
    public void everyTierNamesItselfAndTheTitlesAreDistinct() throws IOException {
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            final List<String> titles = Arrays.asList(value(text, "pe.gt.hatch.role." + SUFFIX + "="),
                value(text, "pe.gt.hatch.role.dark_matter." + SUFFIX + "="),
                value(text, "pe.gt.hatch.role.red_matter." + SUFFIX + "="),
                value(text, "pe.gt.hatch.role.pan_galactic." + SUFFIX + "="));
            for (String title : titles) {
                assertFalse(file + " must name every tier, the family first", title.isEmpty());
            }
            assertEquals(file + " must give each tier its own title", 4, new HashSet<String>(titles).size());
        }
    }

    // ---------------------------------------------------------------- helpers

    /**
     * One set of host terms for {@link PeContinuumOverclockMath}, with the two fields a machine would otherwise have to
     * supply: {@code amperageOC} is on so the voltage ceiling is out of the way and the power ratio alone decides the
     * count, and the heat difference is {@code deltaK} above a zero requirement.
     */
    private static PeContinuumOverclockMath.PeTerms terms(double baseDuration, double recipePower, double machinePower,
        int deltaK) {
        final PeContinuumOverclockMath.PeTerms terms = new PeContinuumOverclockMath.PeTerms();
        terms.baseDuration = baseDuration;
        terms.recipePower = recipePower;
        terms.machinePower = machinePower;
        terms.machineHeat = deltaK;
        terms.recipeHeat = 0;
        terms.heatOC = true;
        terms.amperageOC = true;
        terms.voltageTierMachine = 8;
        terms.voltageTierRecipe = 1;
        terms.maxOverclocks = 64;
        terms.eutIncreasePerOC = 4.0;
        terms.durationDecreasePerOC = 2.0;
        return terms;
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static int count(String haystack, String needle) {
        int count = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) count++;
        return count;
    }

    /** The single line of {@code text} that starts with {@code prefix}, or an empty string. */
    private static String line(String text, String prefix) {
        for (String candidate : text.split("\n")) {
            if (candidate.startsWith(prefix)) return candidate;
        }
        return "";
    }

    /** What the line starting with {@code prefix} says after it, trimmed; empty when the key is absent. */
    private static String value(String text, String prefix) {
        final String found = line(text, prefix);
        return found.isEmpty() ? "" : found.substring(prefix.length())
            .trim();
    }
}
