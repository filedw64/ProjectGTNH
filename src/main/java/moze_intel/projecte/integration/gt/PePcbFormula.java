package moze_intel.projecte.integration.gt;

/**
 * The PCB yield arithmetic: five doubles in, one {@link Result} out, with no Minecraft, GT or Forge class anywhere on the
 * path, so the whole module runs in a plain JVM and a test can pin it without a game.
 *
 * <p><b>Which form is the implementation.</b> {@link #pe$compute} folds the process correction into
 * {@code r = 0.015u/(1+u)} and answers {@code exp(-(ATerm + r)/H)}. {@link #pe$etaExpanded} instead keeps the polynomial
 * form {@code exp(-(ATerm*P + (ATerm+0.015)*Q) / (H*(P+Q)))}; the two are the same number because {@code u == Q/P}, and the
 * expanded form exists only so a test can prove that identity over random points. No caller ever receives it as the yield.</p>
 *
 * <p><b>Clamping.</b> A legal-but-extreme parameter (a 0.001 mm board, a 1000 um line) can push an intermediate past
 * {@code double} range. Every {@link Result} field therefore leaves through {@link #clampFinite}, which saturates at
 * {@code +-Double.MAX_VALUE} and maps NaN to {@code 0}; the yield itself is {@code exp(-x)} for {@code x >= 0}, so it
 * underflows to {@code 0} rather than to NaN. The clamp points are: {@code my}, {@code mt}, {@code mc}, the two terms of
 * {@code ATerm} (summed with a saturating add), {@code u}, {@code r}, and the exponent of {@code eta}.</p>
 *
 * <p>Validation is a reject, never a repair: {@link Params#validate()} answers, {@link Params#validateOrThrow()} explains.</p>
 */
public final class PePcbFormula {

    public static final double PE_DEFAULT_D = 1.6;
    public static final double PE_DEFAULT_C = 1.0;
    public static final double PE_DEFAULT_L = 100.0;
    public static final double PE_DEFAULT_W = 100.0;
    public static final double PE_DEFAULT_I = 1.0;

    /**
     * At or above this yield the craft pays {@code floor(P * eta)} on every run and never rolls; below it one roll decides
     * the whole batch, all-or-nothing. The threshold is a decision about feel, not a numeric accident, so it is a constant.
     */
    public static final double PE_ETA_DETERMINISTIC_THRESHOLD = 0.75;

    private PePcbFormula() {}

    /** A fresh {@link Params} at the balancing baseline: 1.6 mm, 1 oz, 100 um line and spacing, 1 A, no finish, no matter. */
    public static Params pe$params() {
        return new Params();
    }

    /**
     * A result fixed by the caller instead of computed, for the one process that does not run this formula at all: the
     * celestial override answers {@code My}/{@code Mt}/{@code Mc}/{@code eta} directly and reads none of the nine inputs.
     * The six factors and the four intermediates carry their neutral values ({@code 1} and {@code 0}) because no parameter
     * set produced them - every reader of those fields belongs to the arithmetic above and is not reached from that path.
     * The four arguments pass through {@link #clampFinite} like every field {@link #pe$compute} produces, so a fixed result
     * keeps the class invariant that no field is ever NaN.
     */
    public static Result pe$of(double my, double mt, double mc, double eta) {
        return new Result(clampFinite(my), clampFinite(mt), clampFinite(mc), clampFinite(eta), 1.0, 1.0, 1.0, 1.0, 1.0,
            1.0, 0.0, 0.0, 0.0, 0.0);
    }

    /**
     * The authoritative evaluation of the whole formula chain.
     *
     * @throws IllegalArgumentException if {@code p} is outside the legal domain; nothing is clamped or corrected first
     */
    public static Result pe$compute(Params p) {
        p.validateOrThrow();
        return pe$evaluate(p);
    }

    /**
     * The same evaluation with the two exclusion rules switched off, for a block whose six flags are independent
     * ({@link Params#validate(boolean)}). Every flag is already a term of {@code Fq}/{@code Ft}/{@code Fc} and of
     * {@code z}, so a second flag of the same group is a sum this arithmetic prices like any other; the exclusion rule is a
     * statement about the panel, not about the maths. {@link #pe$compute(Params)} is this method with the rules on, so a
     * parameter set that was refused before is still refused there.
     */
    public static Result pe$compute(Params p, boolean allowMultipleFlags) {
        p.validateOrThrow(allowMultipleFlags);
        return pe$evaluate(p);
    }

    private static Result pe$evaluate(Params p) {
        final double b = bOf(p);
        final double k = kOf(p);
        final double h = hOf(p);
        final double fq = fqOf(p);
        final double ft = ftOf(p);
        final double fc = fcOf(p);
        final double lw = p.l * p.w;
        final double dc = p.d * p.c;
        final double my = clampFinite(b / lw);
        final double mt = clampFinite((ft / b) * sq(dc / lw));
        final double mc = clampFinite((fc / k) * dc * Math.sqrt(p.l / p.w));
        final double at = aTermOf(p);
        final double u = uOf(p, fq);
        final double r = clampFinite(0.015 * u / (1.0 + u));
        final double eta = Math.exp(-clampFinite(addSat(at, r) / h));
        return new Result(my, mt, mc, eta, b, k, h, fq, ft, fc, zOf(p), at, u, r);
    }

    /**
     * The unfolded yield, evaluated from {@code P = Fq*(l*w)^2} and {@code Q} directly. This is a cross-check of
     * {@link #pe$compute}, never a production value; on a point whose polynomials overflow it answers {@code 0} rather than
     * a meaningless ratio.
     */
    public static double pe$etaExpanded(Params p) {
        p.validateOrThrow();
        final double lw = p.l * p.w;
        final double sqLw = lw * lw;
        final double pterm = clampFinite(fqOf(p) * sqLw);
        final double qterm = clampFinite(clampFinite(0.6 / sq(p.i) + 0.4 * sq(sq(p.c / p.w))) * sqLw + 0.4 * p.s * fqOf(p));
        final double aTerm = aTermOf(p);
        final double denominator = hOf(p) * (pterm + qterm);
        final double ratio = (aTerm * pterm + (aTerm + 0.015) * qterm) / denominator;
        if (!isFinite(ratio)) {
            return 0.0;
        }
        return Math.exp(-Math.max(0.0, ratio));
    }

    /**
     * How many items a run pays out. Above {@link #PE_ETA_DETERMINISTIC_THRESHOLD} the answer is {@code floor(P*eta)} and
     * {@code roll} is ignored; below it {@code roll} decides all-or-nothing and the surviving batch pays the full {@code P}.
     *
     * @param roll the draw, in {@code [0,1)}; only read on the all-or-nothing branch
     */
    public static long pe$outputCount(long base, double my, double eta, double roll) {
        if (base <= 0L) {
            return 0L;
        }
        final long produced = toLongClamped(Math.ceil(base * my));
        if (produced <= 0L) {
            return 0L;
        }
        if (eta >= PE_ETA_DETERMINISTIC_THRESHOLD) {
            return Math.max(0L, toLongClamped(Math.floor(produced * eta)));
        }
        return pe$swallow(eta, roll) ? 0L : produced;
    }

    /**
     * How much of one non-zero input a run charges. A scaled amount of {@code 0} would drop the slot out of the recipe's item
     * list entirely, so a slot that is configured at all costs at least one item - hence the floor of 1, not a clamp to 0.
     */
    public static long pe$inputCount(long base, double mc) {
        if (base <= 0L) {
            return 1L;
        }
        final long scaled = toLongClamped(Math.floor(base * mc));
        return scaled < 1L ? 1L : scaled;
    }

    /**
     * Whether the batch is swallowed whole: {@code roll < 1 - eta}. Pure, so a caller can draw the number wherever it likes
     * and tests can hand it a constant; the boundary matters only on the deterministic branch, where it is not consulted.
     */
    public static boolean pe$swallow(double eta, double roll) {
        return roll < 1.0 - eta;
    }

    // --- the individual factors, shared by both yield forms -----------------------------------------------------------------

    private static double bOf(Params p) {
        return 1.0 + 0.15 * p.m + 0.3 * p.r;
    }

    private static double kOf(Params p) {
        return 1.0 + 0.1 * p.m + 0.2 * p.r;
    }

    private static double hOf(Params p) {
        return 1.0 + 0.25 * p.m + 0.5 * p.r;
    }

    private static double fqOf(Params p) {
        return 1.0 + 0.8 * p.g + 0.25 * p.s + 0.5 * p.a + 0.1 * p.o;
    }

    private static double ftOf(Params p) {
        return 1.0 + 0.4 * p.g + 0.1 * p.s + 0.15 * p.a - 0.15 * p.o;
    }

    private static double fcOf(Params p) {
        return 1.0 + 0.6 * p.g - 0.1 * p.s + 0.25 * p.a - 0.2 * p.o;
    }

    private static double zOf(Params p) {
        return 0.55 * Math.log(p.c) + 0.9 * Math.log(p.l) + 0.35 * Math.log(p.w)
                + 0.45 * p.g - 0.2 * p.s + 0.2 * p.a - 0.15 * p.o;
    }

    /**
     * {@code 0.008*d^-4 + 0.008*(1.18^(2*tanh z) * d)^4}: a well that bottoms out at the board thickness the exponent of
     * {@code d} makes unity, which is why "a thicker board is always cheaper" is only true below that point.
     */
    private static double aTermOf(Params p) {
        final double z = zOf(p);
        final double thin = clampFinite(0.008 / sq(sq(p.d)));
        final double thick = clampFinite(0.008 * sq(sq(Math.pow(1.18, 2.0 * Math.tanh(z)) * p.d)));
        return addSat(thin, thick);
    }

    private static double uOf(Params p, double fq) {
        final double lw = p.l * p.w;
        final double loss = clampFinite((0.6 / sq(p.i) + 0.4 * sq(sq(p.c / p.w))) / fq);
        // Written as a guarded add: with s == 0 the silver term is 0 by definition, and the bare 0/0 an underflowed lw would
        // produce is a NaN this module must never return.
        final double silver = p.s == 0.0 ? 0.0 : clampFinite(0.4 * p.s / sq(lw));
        return clampFinite(addSat(loss, silver));
    }

    // --- numeric guards ----------------------------------------------------------------------------------------------------

    private static double sq(double v) {
        return v * v;
    }

    private static boolean isFinite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    /** Saturates at the largest finite double; NaN - unreachable in the legal domain - reads as {@code 0}. */
    private static double clampFinite(double v) {
        if (Double.isNaN(v)) {
            return 0.0;
        }
        if (v == Double.POSITIVE_INFINITY) {
            return Double.MAX_VALUE;
        }
        if (v == Double.NEGATIVE_INFINITY) {
            return -Double.MAX_VALUE;
        }
        return v;
    }

    private static double addSat(double a, double b) {
        final double sum = a + b;
        if (sum == Double.POSITIVE_INFINITY) {
            return Double.MAX_VALUE;
        }
        return clampFinite(sum);
    }

    private static long toLongClamped(double v) {
        if (Double.isNaN(v)) {
            return 0L;
        }
        if (v >= (double) Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        if (v <= (double) Long.MIN_VALUE) {
            return Long.MIN_VALUE;
        }
        return (long) v;
    }

    // --- parameter set -----------------------------------------------------------------------------------------------------

    /**
     * The five continuous inputs (normalised: {@code d} in 1.6 mm, {@code c} in 1 oz, {@code l}/{@code w} in 100 um,
     * {@code i} in unit current) and the six process flags, which are exactly {@code 0} or {@code 1}.
     *
     * <p><b>These fields are already normalised</b> - {@code d} is the thickness in 1.6 mm, {@code c} the copper in 1 oz,
     * {@code l}/{@code w} the spacing and width in 100 um, {@code i} the current in its unit - which is why the baseline is
     * all ones and not {@code 1.6 / 1 / 100 / 100}. A caller holding recipe numbers in mm, oz and um should enter through
     * {@link #setBoardRaw} and let this class divide, rather than dividing at the call site and getting one of the four
     * denominators wrong.</p>
     *
     * <p>A bare {@code new Params()} is the legal baseline rather than an all-zero struct, so the one constructor is also the
     * one documented starting point.</p>
     */
    public static final class Params {

        public double d = PE_DEFAULT_D / 1.6;
        public double c = PE_DEFAULT_C;
        public double l = PE_DEFAULT_L / 100.0;
        public double w = PE_DEFAULT_W / 100.0;
        public double i = PE_DEFAULT_I;

        /** Immersion gold: {@code g}, hot-air tin: {@code s}, immersion silver: {@code a}, OSP: {@code o}. */
        public double g;
        public double s;
        public double a;
        public double o;

        /** Dark matter: {@code m}, red matter: {@code r}. */
        public double m;
        public double r;

        /** The same five fields, entered in the units a recipe actually carries: mm, oz, um, um, unit current. */
        public Params setBoardRaw(double dMm, double cOz, double lUm, double wUm, double iAmp) {
            return setBoard(dMm / 1.6, cOz, lUm / 100.0, wUm / 100.0, iAmp);
        }

        /** The five normalised fields, as the formula itself reads them. */
        public Params setBoard(double d, double c, double l, double w, double i) {
            this.d = d;
            this.c = c;
            this.l = l;
            this.w = w;
            this.i = i;
            return this;
        }

        public Params setFinish(double g, double s, double a, double o) {
            this.g = g;
            this.s = s;
            this.a = a;
            this.o = o;
            return this;
        }

        public Params setMatter(double m, double r) {
            this.m = m;
            this.r = r;
            return this;
        }

        /** {@code true} when the parameters are in the legal domain; no field is modified either way. */
        public boolean validate() {
            return validate(false);
        }

        /**
         * The same domain check with the two exclusion rules optionally switched off, for the block whose six flags are
         * independent ({@code S+O+M+R} at once). The value domain and the {@code 0}/{@code 1} shape of every flag are
         * checked either way - only "at most one finish" and "at most one matter grade" are the panel's rule rather than
         * the arithmetic's. No field is modified, and {@link #validate()} is this method with both rules on.
         */
        public boolean validate(boolean allowMultipleFlags) {
            return problems(allowMultipleFlags).length() == 0;
        }

        /**
         * The rejecting form of {@link #validate()}.
         *
         * @throws IllegalArgumentException naming every offending field, so a bad recipe config is diagnosable from the log
         */
        public void validateOrThrow() {
            validateOrThrow(false);
        }

        /** The rejecting form of {@link #validate(boolean)}; the message names every offending field the same way. */
        public void validateOrThrow(boolean allowMultipleFlags) {
            final StringBuilder problems = problems(allowMultipleFlags);
            if (problems.length() > 0) {
                throw new IllegalArgumentException("PCB parameters out of domain: " + problems);
            }
        }

        private StringBuilder problems(boolean allowMultipleFlags) {
            final StringBuilder sb = new StringBuilder();
            positive(sb, "d (board thickness, mm)", d);
            positive(sb, "c (copper, oz)", c);
            positive(sb, "l (spacing, 100um)", l);
            positive(sb, "w (width, 100um)", w);
            positive(sb, "i (current)", i);
            flag(sb, "g", g);
            flag(sb, "s", s);
            flag(sb, "a", a);
            flag(sb, "o", o);
            flag(sb, "m", m);
            flag(sb, "r", r);
            if (!allowMultipleFlags) {
                if (g + s + a + o > 1.0) {
                    sb.append("finishes are exclusive (g+s+a+o = ").append(g + s + a + o).append(" > 1); ");
                }
                if (m + r > 1.0) {
                    sb.append("matter grades are exclusive (m+r = ").append(m + r).append(" > 1); ");
                }
            }
            return sb;
        }

        private static void positive(StringBuilder sb, String name, double v) {
            if (!(v > 0.0)) {
                sb.append(name).append(" = ").append(v).append(" must be > 0; ");
            } else if (!isFinite(v)) {
                sb.append(name).append(" = ").append(v).append(" must be finite; ");
            }
        }

        private static void flag(StringBuilder sb, String name, double v) {
            if (v != 0.0 && v != 1.0) {
                sb.append(name).append(" = ").append(v).append(" must be 0 or 1; ");
            }
        }
    }

    // --- result ------------------------------------------------------------------------------------------------------------

    /**
     * One evaluation, all of it read-only: the three material factors ({@code my}/{@code mt}/{@code mc}), the yield, the six
     * finishing and matter factors, the log-strength {@code z}, the absorption term, the loss term {@code u} and its fold
     * {@code r}. Nothing here can be set after construction, so a caller can hold a result across a tick without it moving.
     */
    public static final class Result {

        public final double my;
        public final double mt;
        public final double mc;
        public final double eta;
        public final double Bt;
        public final double Kt;
        public final double Ht;
        public final double Fq;
        public final double Ft;
        public final double Fc;
        public final double z;
        public final double ATerm;
        public final double u;
        public final double r;

        private Result(double my, double mt, double mc, double eta, double bt, double kt, double ht, double fq, double ft,
                double fc, double z, double aTerm, double u, double r) {
            this.my = my;
            this.mt = mt;
            this.mc = mc;
            this.eta = eta;
            this.Bt = bt;
            this.Kt = kt;
            this.Ht = ht;
            this.Fq = fq;
            this.Ft = ft;
            this.Fc = fc;
            this.z = z;
            this.ATerm = aTerm;
            this.u = u;
            this.r = r;
        }
    }
}
