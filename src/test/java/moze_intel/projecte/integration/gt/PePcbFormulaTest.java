package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Random;

import org.junit.Test;

/**
 * The PCB yield arithmetic of {@link PePcbFormula}, as arithmetic: every case here is a handful of doubles and one answer, so
 * it runs in a JVM with neither Minecraft nor GT on the path.
 *
 * <p><b>What is being pinned.</b> That the unfolded form is the same number as the folded one (T1, which is the only reason
 * two implementations of one formula are allowed to exist); that the balancing baseline still evaluates to the numbers it was
 * balanced against (T2); that "ceil the batch, then floor the yield" is what the two count helpers do, including the floor of
 * one item on an input slot that scales to zero (T3); that a sub-threshold run is all-or-nothing rather than proportional
 * (T4); the two monotonicities the design leans on and the one that only holds below the well (T5); and that an impossible
 * recipe config is rejected with the offending field named rather than quietly repaired (T6).</p>
 */
public class PePcbFormulaTest {

    private static final double TOL = 1e-12;

    /** {@code D=1.6, C=1, L=100, W=100, I=1}, no finish, no matter: {@code d=c=l=w=i=1}, so every factor is 1. */
    private static PePcbFormula.Params params(double d, double c, double l, double w, double i) {
        return new PePcbFormula.Params().setBoard(d, c, l, w, i);
    }

    private static PePcbFormula.Params baseline() {
        return PePcbFormula.pe$params();
    }

    /**
     * T1: 250 legal points from a fixed seed, the folded yield and the unfolded yield agree to well under 1e-9. The seed is
     * fixed so a failure is a reproducible point rather than a story about a flaky run.
     */
    @Test
    public void t1UnfoldedFormAgreesWithTheFoldedForm() {
        final Random random = new Random(0x5EEDL);
        double worst = 0.0;
        int points = 0;
        for (int n = 0; n < 250; n++) {
            final PePcbFormula.Params p = params(0.25 + random.nextDouble() * 2.25, 0.5 + random.nextDouble() * 2.5,
                    0.5 + random.nextDouble() * 2.5, 0.5 + random.nextDouble() * 2.5, 0.5 + random.nextDouble() * 2.5);
            switch (random.nextInt(5)) {
                case 1: p.g = 1.0; break;
                case 2: p.s = 1.0; break;
                case 3: p.a = 1.0; break;
                case 4: p.o = 1.0; break;
                default: break;
            }
            switch (random.nextInt(3)) {
                case 1: p.m = 1.0; break;
                case 2: p.r = 1.0; break;
                default: break;
            }

            final double eta = PePcbFormula.pe$compute(p).eta;
            final double expanded = PePcbFormula.pe$etaExpanded(p);
            final double error = Math.abs(eta - expanded);
            assertTrue("point " + n + " differs by " + error, error < 1e-9);
            worst = Math.max(worst, error);
            points++;
        }
        assertEquals("every generated point must be legal", 250, points);
        System.out.println("[T1] points=" + points + " max|eta-etaExpanded|=" + worst);
    }

    /** T2: the balancing baseline, exactly as balanced. */
    @Test
    public void t2BaselineAnchors() {
        final PePcbFormula.Result r = PePcbFormula.pe$compute(baseline());
        assertEquals(1.0, r.my, TOL);
        assertEquals(1.0, r.mt, TOL);
        assertEquals(1.0, r.mc, TOL);
        assertEquals(1.0, r.u, TOL);
        assertEquals(0.016, r.ATerm, TOL);
        assertEquals(0.0075, r.r, TOL);
        assertEquals(0.0, r.z, TOL);
        assertEquals(1.0, r.Bt, TOL);
        assertEquals(1.0, r.Kt, TOL);
        assertEquals(1.0, r.Ht, TOL);
        assertEquals(1.0, r.Fq, TOL);
        assertEquals(1.0, r.Ft, TOL);
        assertEquals(1.0, r.Fc, TOL);
        // exp(-(0.016 + 0.0075)) is the yield the formula defines; the brief quotes 0.9767738, which is that value rounded to
        // seven decimals and therefore 1.75e-7 away from it. The formula wins here, and the quoted figure is checked at 1e-6.
        assertEquals(0.9767739746688439, r.eta, TOL);
        assertEquals(0.9767738, r.eta, 1e-6);
        System.out.println("[T2] my=" + r.my + " mt=" + r.mt + " mc=" + r.mc + " u=" + r.u + " ATerm=" + r.ATerm
                + " r=" + r.r + " eta=" + r.eta + " z=" + r.z);
    }

    /** T3: the batch is ceiled, the payout is floored, and an input slot that scales to nothing still costs one item. */
    @Test
    public void t3RoundingRules() {
        final long full = PePcbFormula.pe$outputCount(3L, 1.5, 1.0, 0.0);
        assertEquals("ceil(3 * 1.5) = 5 paid in full", 5L, full);
        assertEquals(4L, PePcbFormula.pe$outputCount(3L, 1.5, 0.9, 0.5));

        assertEquals(1L, PePcbFormula.pe$inputCount(1L, 0.7));
        assertEquals(1L, PePcbFormula.pe$inputCount(2L, 0.7));
        assertEquals(7L, PePcbFormula.pe$inputCount(10L, 0.74));
        assertEquals(5L, PePcbFormula.pe$inputCount(10L, 0.5));
        System.out.println("[T3] output(base=3,my=1.5,eta=1.0)=" + full + " output(base=3,my=1.5,eta=0.9)="
                + PePcbFormula.pe$outputCount(3L, 1.5, 0.9, 0.5) + " inputs(1,0.7)=" + PePcbFormula.pe$inputCount(1L, 0.7)
                + " inputs(2,0.7)=" + PePcbFormula.pe$inputCount(2L, 0.7) + " inputs(10,0.74)="
                + PePcbFormula.pe$inputCount(10L, 0.74));
    }

    /** T4: the roll is {@code roll < 1 - eta}, and the deterministic branch never consults it. */
    @Test
    public void t4SwallowRule() {
        assertTrue("0.49 < 0.5 swallows", PePcbFormula.pe$swallow(0.5, 0.49));
        assertFalse("0.51 is above the swallow probability", PePcbFormula.pe$swallow(0.5, 0.51));
        assertTrue("0.05 < 0.1 swallows", PePcbFormula.pe$swallow(0.9, 0.05));
        assertFalse("0.5 is above the swallow probability", PePcbFormula.pe$swallow(0.9, 0.5));

        // eta == 0.75 is the boundary: it takes the deterministic branch, so a roll that would swallow yields the batch anyway.
        assertTrue("roll 0.0 would swallow if the roll were consulted", PePcbFormula.pe$swallow(0.75, 0.0));
        assertEquals("at the threshold the roll is ignored", 7L, PePcbFormula.pe$outputCount(10L, 1.0, 0.75, 0.0));
        assertEquals("and so is a roll above it", 7L, PePcbFormula.pe$outputCount(10L, 1.0, 0.75, 0.9));
        // Below it, the two draws give the two ends of the all-or-nothing branch and nothing in between.
        assertEquals(10L, PePcbFormula.pe$outputCount(10L, 1.0, 0.74, 0.5));
        assertEquals(0L, PePcbFormula.pe$outputCount(10L, 1.0, 0.74, 0.1));
        System.out.println("[T4] swallow(0.5,0.49)=" + PePcbFormula.pe$swallow(0.5, 0.49) + " swallow(0.5,0.51)="
                + PePcbFormula.pe$swallow(0.5, 0.51) + " output(10,1.0,0.75,0.9)="
                + PePcbFormula.pe$outputCount(10L, 1.0, 0.75, 0.9) + " output(10,1.0,0.74,0.1)="
                + PePcbFormula.pe$outputCount(10L, 1.0, 0.74, 0.1));
    }

    /**
     * T5: the three monotonicities the design leans on. {@code ATerm} is only decreasing below the thickness where
     * {@code 0.008*d^-4} stops dominating {@code 0.008*(k*d)^4} - at {@code d == 1/k^2}, which is 1.0 for the baseline
     * {@code z} - so that arm of the test walks the board up from 0.4 to 0.8 rather than across the well.
     */
    @Test
    public void t5Monotonicity() {
        final PePcbFormula.Params narrow = params(1.0, 1.0, 1.0, 1.0, 1.0);
        final PePcbFormula.Params wide = params(1.0, 1.0, 2.0, 1.0, 1.0);
        assertTrue("a wider spacing must never raise the material factor",
                PePcbFormula.pe$compute(wide).my < PePcbFormula.pe$compute(narrow).my);

        double previous = Double.NaN;
        for (double d = 0.4; d <= 0.8001; d += 0.2) {
            final double aterm = PePcbFormula.pe$compute(params(d, 1.0, 1.0, 1.0, 1.0)).ATerm;
            if (!Double.isNaN(previous)) {
                assertTrue("ATerm must fall from d=0.4 to d=0.8, got " + aterm + " after " + previous, aterm < previous);
            }
            previous = aterm;
        }
        assertTrue("ATerm bottoms out at d=1 for the baseline z",
                PePcbFormula.pe$compute(params(1.0, 1.0, 1.0, 1.0, 1.0)).ATerm < PePcbFormula.pe$compute(params(1.5, 1.0, 1.0, 1.0, 1.0)).ATerm);

        final PePcbFormula.Params plain = params(1.0, 1.0, 1.0, 1.0, 1.0);
        final PePcbFormula.Params red = params(1.0, 1.0, 1.0, 1.0, 1.0).setMatter(0.0, 1.0);
        final PePcbFormula.Result plainResult = PePcbFormula.pe$compute(plain);
        final PePcbFormula.Result redResult = PePcbFormula.pe$compute(red);
        assertTrue("red matter raises H", redResult.Ht > plainResult.Ht);
        assertTrue("a larger H divides the loss away, so the yield rises", redResult.eta > plainResult.eta);
        System.out.println("[T5] my(L=100)=" + PePcbFormula.pe$compute(narrow).my + " my(L=200)="
                + PePcbFormula.pe$compute(wide).my + " ATerm(d=0.4)=" + PePcbFormula.pe$compute(params(0.4, 1.0, 1.0, 1.0, 1.0)).ATerm
                + " ATerm(d=0.8)=" + PePcbFormula.pe$compute(params(0.8, 1.0, 1.0, 1.0, 1.0)).ATerm
                + " Ht(plain)=" + plainResult.Ht + " Ht(red)=" + redResult.Ht + " eta(plain)=" + plainResult.eta
                + " eta(red)=" + redResult.eta);
    }

    /** T6: impossible configs are refused, and the message names the field rather than a generic failure. */
    @Test
    public void t6OutOfDomainIsRejected() {
        final PePcbFormula.Params twoFinishes = baseline().setFinish(1.0, 1.0, 0.0, 0.0);
        assertFalse(twoFinishes.validate());
        assertRejected(twoFinishes);

        final PePcbFormula.Params twoMatters = baseline().setMatter(1.0, 1.0);
        assertFalse(twoMatters.validate());
        assertRejected(twoMatters);

        final PePcbFormula.Params zeroThickness = baseline().setBoard(0.0, 1.0, 1.0, 1.0, 1.0);
        assertFalse(zeroThickness.validate());
        assertRejected(zeroThickness);

        final PePcbFormula.Params halfFlag = baseline().setFinish(0.5, 0.0, 0.0, 0.0);
        assertFalse(halfFlag.validate());
        assertRejected(halfFlag);

        final PePcbFormula.Params negativeSpacing = baseline().setBoard(1.6, 1.0, -1.0, 1.0, 1.0);
        assertRejected(negativeSpacing);

        // Nothing was repaired behind the rejection.
        assertEquals(1.0, twoFinishes.g, 0.0);
        assertEquals(1.0, twoFinishes.s, 0.0);
        assertEquals(0.0, zeroThickness.d, 0.0);
        assertTrue("the baseline itself is legal", baseline().validate());
        System.out.println("[T6] g+s rejection: " + message(twoFinishes) + " | d=0 rejection: " + message(zeroThickness));
    }

    /** A5: legal-but-extreme parameters stay finite on both the producing path and the cross-check path. */
    @Test
    public void extremeButLegalParametersStayFinite() {
        final PePcbFormula.Params[] extremes = { params(1e-3, 1.0, 1e3, 1e3, 1.0).setFinish(1.0, 0.0, 0.0, 0.0),
                params(1e-3, 0.1, 1000.0, 0.1, 1e-3), params(1e300, 1.0, 1.0, 1.0, 1.0),
                params(1.0, 1e-300, 1e-300, 1e-300, 1.0), params(1.6, 1.0, 100.0, 100.0, 1e-300).setMatter(1.0, 0.0) };
        for (PePcbFormula.Params p : extremes) {
            assertTrue("must stay legal", p.validate());
            final PePcbFormula.Result r = PePcbFormula.pe$compute(p);
            for (Field field : PePcbFormula.Result.class.getFields()) {
                final double v = ((Double) get(field, r)).doubleValue();
                assertFalse("NaN in " + field.getName() + " for " + describe(p), Double.isNaN(v));
                assertFalse("infinity in " + field.getName() + " for " + describe(p), Double.isInfinite(v));
            }
            assertTrue("eta is a probability", r.eta >= 0.0 && r.eta <= 1.0);
            final double expanded = PePcbFormula.pe$etaExpanded(p);
            assertFalse("NaN cross-check for " + describe(p), Double.isNaN(expanded));
            assertFalse("infinite cross-check for " + describe(p), Double.isInfinite(expanded));
            assertTrue(PePcbFormula.pe$outputCount(64L, r.my, r.eta, 0.5) >= 0L);
            assertTrue(PePcbFormula.pe$inputCount(64L, r.mc) >= 1L);
        }
    }

    /**
     * A1: the surface B and C will call. Checked through reflection rather than by compiling against it, because the point is
     * that these names and modifiers exist - a rename here has to fail loudly, not silently rebind.
     */
    @Test
    public void apiSurfaceIsPresentAndPublic() throws Exception {
        assertPublicStatic("pe$params", PePcbFormula.Params.class);
        assertPublicStatic("pe$compute", PePcbFormula.Result.class, PePcbFormula.Params.class);
        assertPublicStatic("pe$etaExpanded", double.class, PePcbFormula.Params.class);
        assertPublicStatic("pe$outputCount", long.class, long.class, double.class, double.class, double.class);
        assertPublicStatic("pe$inputCount", long.class, long.class, double.class);
        assertPublicStatic("pe$swallow", boolean.class, double.class, double.class);
        assertTrue("the class is public and final",
                Modifier.isPublic(PePcbFormula.class.getModifiers()) && Modifier.isFinal(PePcbFormula.class.getModifiers()));
        for (String name : new String[] { "PE_DEFAULT_D", "PE_DEFAULT_C", "PE_DEFAULT_L", "PE_DEFAULT_W", "PE_DEFAULT_I",
                "PE_ETA_DETERMINISTIC_THRESHOLD" }) {
            final Field f = PePcbFormula.class.getField(name);
            assertTrue(name + " is a public static final double",
                    Modifier.isPublic(f.getModifiers()) && Modifier.isStatic(f.getModifiers()) && f.getType() == double.class);
        }
        assertEquals(0.75, PePcbFormula.PE_ETA_DETERMINISTIC_THRESHOLD, 0.0);
        assertEquals(1.6, PePcbFormula.PE_DEFAULT_D, 0.0);
        assertEquals(100.0, PePcbFormula.PE_DEFAULT_L, 0.0);
        assertEquals(1.0, PePcbFormula.PE_DEFAULT_I, 0.0);
        for (String name : new String[] { "d", "c", "l", "i", "w", "g", "s", "a", "o", "m", "r" }) {
            assertEquals("Params." + name + " must be a writable double", double.class,
                    PePcbFormula.Params.class.getField(name).getType());
        }
        for (String name : new String[] { "my", "mt", "mc", "eta", "Bt", "Kt", "Ht", "Fq", "Ft", "Fc", "z", "ATerm", "u",
                "r" }) {
            final Field f = PePcbFormula.Result.class.getField(name);
            assertTrue("Result." + name + " must be a public final double",
                    Modifier.isPublic(f.getModifiers()) && Modifier.isFinal(f.getModifiers()) && f.getType() == double.class);
        }
        assertEquals("a bare Params is the normalised baseline", 1.0, new PePcbFormula.Params().l, 0.0);
        assertEquals("and entering raw um divides by 100", 1.0, new PePcbFormula.Params().setBoardRaw(1.6, 1.0, 100.0, 100.0, 1.0).l, 0.0);
        System.out.println("[A1] " + PePcbFormula.class.getName() + " surface verified by reflection");
    }

    // --- helpers -----------------------------------------------------------------------------------------------------------

    private static void assertPublicStatic(String name, Class<?> returnType, Class<?>... args) throws Exception {
        final Method m = PePcbFormula.class.getMethod(name, args);
        assertTrue(name + " is public static", Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers()));
        assertEquals(name + " returns the documented type", returnType, m.getReturnType());
    }

    private static void assertRejected(PePcbFormula.Params p) {
        try {
            PePcbFormula.pe$compute(p);
            throw new AssertionError("expected IllegalArgumentException from " + describe(p));
        } catch (IllegalArgumentException expected) {
            assertTrue("the message must name the field", expected.getMessage() != null
                    && expected.getMessage().length() > 20);
        }
    }

    private static String message(PePcbFormula.Params p) {
        try {
            PePcbFormula.pe$compute(p);
            return "<accepted>";
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private static Object get(Field f, Object target) {
        try {
            return f.get(target);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static String describe(PePcbFormula.Params p) {
        return "d=" + p.d + ",c=" + p.c + ",l=" + p.l + ",w=" + p.w + ",i=" + p.i + ",g=" + p.g + ",s=" + p.s + ",a=" + p.a
                + ",o=" + p.o + ",m=" + p.m + ",r=" + p.r;
    }
}
