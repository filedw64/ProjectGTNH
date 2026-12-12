package moze_intel.projecte.integration.gt;

/**
 * <b>The four presets each PCB tier offers, as one table of two rows.</b> A preset is a whole parameter set plus the line
 * width it wants: the three numbers, the six switches, and the {@code W} that is <em>not</em> one of the ten
 * ({@code PePcbHost#pe$wUm}) and therefore has to be written to the controller rather than to the block
 * ({@code PePcbHost#pe$setLineWidthUm}).
 *
 * <p><b>One array, two rows, and the numbers for a reader.</b> Every entry carries the values it stands for and, beside
 * them, the yield the formula settles for it ({@code My}/{@code Mt}/{@code Mc}/{@code eta}) - {@code Mt} is the duration
 * multiplier, i.e. the time, and {@code Mc} the material per board, so those four are the whole "cost and speed" of an
 * entry. Re-tuning a preset is therefore one edit in one place; nothing else in the module knows a preset's numbers.</p>
 *
 * <p><b>Which row a block uses is the server's answer, never the click's.</b> It is chosen by
 * {@code MTEHatchProjectEBase#pe$celestialSupported()} - the same predicate that gives the celestial hatch its mode
 * switch - and a request only carries the column, so a client cannot ask the red matter hatch for a celestial row.
 * Both rows happen to hold the same column names in the same order, which is what lets one language key per column serve
 * both.</p>
 *
 * <p><b>A preset is a candidate, not a write.</b> {@link #pe$candidate} builds it through {@link
 * PePcbParams#pe$preset}, which snaps every number onto the grid this module stores ({@code 0.1} for {@code D} and
 * {@code C}, whole {@code um} for {@code L}) and into its domain, and then asks {@link PePcbParams#pe$valid()} -  the very
 * check a single click is held to. Only a valid candidate is ever handed back, so the block's write is one assignment of
 * a set that is already legal, and a refused preset leaves every field where it was.</p>
 *
 * <p><b>Every value of the table is on the grid already</b> - the four columns are {@code D} 0.80/1.60, {@code C}
 * 0.50/1.00, {@code L} 50/100/200 and {@code W} 50/100/200 - and the cross limits of {@link PePcbParams#pe$crossRefusal}
 * hold for each of the eight entries: {@code C <= 2L} (the tightest is {@code 0.50 <= 1.0} at {@code L = 50}), {@code C
 * <= 2D} (the tightest is {@code 0.50 <= 1.0} at {@code D = 0.80}), the derived current {@code i = C*L/100} is
 * {@code 0.25} at the lowest and {@code 1.0} at the highest, both inside {@code 0.25..4}, and the host side limit {@code c
 * <= 2w} holds as well ({@code 0.50 <= 1.0} at {@code W = 50}). The snapping above therefore never moves a shipped entry;
 * it is there for the editor of the next revision, who will type a value that is not on the grid.</p>
 */
public final class PePcbPresets {

    /** How many presets a block offers: every row of {@link #PE_TABLE} carries exactly this many entries. */
    public static final int PE_PRESET_COUNT = 4;

    /**
     * The cheapest board of its tier: the fewest items per board and the least treatment fluid, at the slowest duration
     * the tier can still call a preset.
     */
    public static final int PE_PRESET_LOW_MATERIAL = 0;
    /** The fastest board of its tier: the shortest duration, paid for with the finish and both matter grades. */
    public static final int PE_PRESET_MIN_TIME = 1;
    /** The low-material numbers at the fast preset's line width and finish: the middle of the two above. */
    public static final int PE_PRESET_COMPROMISE = 2;
    /**
     * The formula's own balancing baseline - every number at its default and no switch on - i.e. exactly the panel a
     * player who never touched the parameters sees.
     */
    public static final int PE_PRESET_BASELINE = 3;

    /** The red matter row of {@link #PE_TABLE}: {@code MTEHatchRedMatterUltimate}, finishes and grades exclusive. */
    private static final int PE_ROW_RED_MATTER = 0;
    /** The celestial row: {@code MTEHatchPanGalactic}, all six switches independent. */
    private static final int PE_ROW_CELESTIAL = 1;

    /**
     * <b>The whole table: one row per tier, one column per preset, in {@link #PE_PRESET_LOW_MATERIAL}..{@link
     * #PE_PRESET_BASELINE} order.</b> Each entry names the numbers it sets, the switches it turns on and the yield the
     * formula settles for it, so this array is the one place a revision has to touch.
     */
    private static final Preset[][] PE_TABLE = new Preset[][] {
        // --- row 0: the red matter hatch. One finish and one grade at most, so O + R is the widest switch set it has. --
        {
            // 最低耗材 / least material: D 0.80 mm, C 0.50 oz, L 50 um, W 50 um, O + R
            //   My 5.200   Mt 0.6539   Mc 0.167   eta 90.99%
            new Preset("low_material", 0.80, 0.50, 50.0, 50.0, pe$mask(PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_R)),
            // 最短时间 / shortest time: D 0.80 mm, C 0.50 oz, L 200 um, W 200 um, O + R
            //   My 0.325   Mt 0.00255  Mc 0.167   eta 91.45%
            new Preset("min_time", 0.80, 0.50, 200.0, 200.0, pe$mask(PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_R)),
            // 折中 / compromise: D 0.80 mm, C 0.50 oz, L 50 um, W 200 um, O + R
            //   My 1.300   Mt 0.04087  Mc 0.083   eta 90.99%
            new Preset("compromise", 0.80, 0.50, 50.0, 200.0, pe$mask(PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_R)),
            // 基准中性 / balanced baseline: every default, no switch
            //   My 1.000   Mt 1.000    Mc 1.000   eta 97.68%
            new Preset("baseline", 1.60, 1.00, 100.0, 100.0, 0) },
        // --- row 1: the celestial hatch. The six switches are independent here, so a preset may light four of them. ----
        {
            // 最低耗材 / least material: D 0.80 mm, C 0.50 oz, L 50 um, W 50 um, S + O + M + R
            //   My 5.800   Mt 0.6552   Mc 0.135   eta 92.15%
            new Preset("low_material", 0.80, 0.50, 50.0, 50.0,
                pe$mask(PePcbParams.PE_PARAM_S, PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_M, PePcbParams.PE_PARAM_R)),
            // 最短时间 / shortest time: D 0.80 mm, C 0.50 oz, L 200 um, W 200 um, O + M + R
            //   My 0.362   Mt 0.00229  Mc 0.154   eta 92.63%
            new Preset("min_time", 0.80, 0.50, 200.0, 200.0,
                pe$mask(PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_M, PePcbParams.PE_PARAM_R)),
            // 折中 / compromise: D 0.80 mm, C 0.50 oz, L 50 um, W 200 um, S + O + M + R
            //   My 1.450   Mt 0.04095  Mc 0.067   eta 92.15%
            new Preset("compromise", 0.80, 0.50, 50.0, 200.0,
                pe$mask(PePcbParams.PE_PARAM_S, PePcbParams.PE_PARAM_O, PePcbParams.PE_PARAM_M, PePcbParams.PE_PARAM_R)),
            // 基准中性 / balanced baseline: every default, no switch
            //   My 1.000   Mt 1.000    Mc 1.000   eta 97.68%
            new Preset("baseline", 1.60, 1.00, 100.0, 100.0, 0) } };

    private PePcbPresets() {}

    /**
     * One preset, as the block writes it: the numbers in recipe units, the line width in um, and the six switches as a
     * bit mask over {@link PePcbParams#PE_PARAM_G}..{@link PePcbParams#PE_PARAM_R} (bit {@code i} for {@code G + i}).
     */
    public static final class Preset {

        /** The suffix of this column's two language keys; the names are the same in both rows. */
        private final String name;
        private final double dMm;
        private final double cOz;
        private final double lUm;
        private final double wUm;
        private final int flagMask;

        private Preset(String name, double dMm, double cOz, double lUm, double wUm, int flagMask) {
            this.name = name;
            this.dMm = dMm;
            this.cOz = cOz;
            this.lUm = lUm;
            this.wUm = wUm;
            this.flagMask = flagMask;
        }

        /** {@code D}, board thickness in mm. */
        public double pe$dMm() {
            return dMm;
        }

        /** {@code C}, copper weight in oz. */
        public double pe$cOz() {
            return cOz;
        }

        /** {@code L}, line spacing in um. */
        public double pe$lUm() {
            return lUm;
        }

        /** {@code W}, the line width in um this preset wants the controller to run at. */
        public double pe$wUm() {
            return wUm;
        }

        /** The six switches, as {@link PePcbParams} packs them; see {@link #pe$flag(int)}. */
        public int pe$flagMask() {
            return flagMask;
        }

        /** Whether this preset switches {@code index} on; {@code false} for an index that is not one of the six. */
        public boolean pe$flag(int index) {
            return index >= PePcbParams.PE_PARAM_G && index < PePcbParams.PE_PARAM_COUNT
                && (flagMask & (1 << (index - PePcbParams.PE_PARAM_G))) != 0;
        }

        /** This column's name, in English: the fallback of {@link #pe$langKey()} and nothing the panel prints untranslated. */
        public String pe$name() {
            switch (name) {
                case "baseline":
                    return "Balanced baseline";
                case "compromise":
                    return "Compromise";
                case "min_time":
                    return "Shortest time";
                default:
                    return "Least material";
            }
        }

        /** The language key of this column's button; one key per column, shared by the two rows. */
        public String pe$langKey() {
            return pe$langKeyOf(name);
        }
    }

    /**
     * The preset in {@code column} of {@code celestial}'s row, or {@code null} for a column this build does not have -
     * the answer a hand built request gets, so an index one past the last costs a click and nothing else.
     */
    public static Preset pe$preset(int column, boolean celestial) {
        if (column < 0 || column >= PE_PRESET_COUNT) return null;
        return PE_TABLE[celestial ? PE_ROW_CELESTIAL : PE_ROW_RED_MATTER][column];
    }

    /**
     * <b>The set a preset writes, or {@code null} when it would not survive the block's own checks.</b> Every number
     * enters {@link PePcbParams#pe$preset}, i.e. the grid clamp and the domain, and the result is put through
     * {@link PePcbParams#pe$valid()} in the block's own flag form before it is handed over: the caller therefore has one
     * legal set in its hands or nothing at all, which is what makes the write atomic.
     *
     * @param preset the entry to write; {@code null} answers {@code null}
     * @param base   the block's current set, whose flag policy and celestial mode the preset keeps; {@code null} starts
     *               from the defaults, which are an exclusive, non celestial baseline
     */
    public static PePcbParams pe$candidate(Preset preset, PePcbParams base) {
        if (preset == null) return null;
        final PePcbParams out = PePcbParams.pe$preset(
            base == null ? new PePcbParams() : base,
            preset.dMm,
            preset.cOz,
            preset.lUm,
            preset.flagMask);
        return out.pe$valid() ? out : null;
    }

    /** The name of one column, for a panel that has the column but not a row (see {@link Preset#pe$name()}). */
    public static String pe$name(int column, boolean celestial) {
        final Preset preset = pe$preset(column, celestial);
        return preset == null ? "" : preset.pe$name();
    }

    /** The language key of one column, fallback included in the panel; see {@link Preset#pe$langKey()}. */
    public static String pe$langKey(int column, boolean celestial) {
        final Preset preset = pe$preset(column, celestial);
        return preset == null ? "" : preset.pe$langKey();
    }

    /** The shared key suffix of a column: the two names travel as {@code pe.gt.hatch.gui.pcb_preset_<name>}. */
    private static String pe$langKeyOf(String name) {
        return "pe.gt.hatch.gui.pcb_preset_" + name;
    }

    /** The bit mask of {@link PePcbParams#PE_PARAM_G}..{@link PePcbParams#PE_PARAM_R} a table entry names. */
    private static int pe$mask(int... indices) {
        int mask = 0;
        for (int i = 0; i < indices.length; i++) mask |= 1 << (indices[i] - PePcbParams.PE_PARAM_G);
        return mask;
    }
}
