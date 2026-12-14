package moze_intel.projecte.integration.gt;

import net.minecraft.nbt.NBTTagCompound;

/**
 * <b>The nine PCB parameters a player sets in role 57's pane, and the one place their domain, their save format and their
 * clamping are written down.</b> Nothing in this class decides what a parameter is worth: {@link PePcbFormula} owns the
 * arithmetic, and the host side owns the line width, which is not one of the ten (wave 2-B). This class holds the numbers
 * in the units a recipe would carry, moves them on their own grid, and hands them to the formula through
 * {@link PePcbFormula.Params#setBoardRaw} - never through the normalised fields, whose four denominators are exactly what
 * a caller gets wrong.
 *
 * <p><b>The domain, as decided:</b></p>
 * <ul>
 * <li>{@code D} board thickness: 0.8 .. 3.2 mm, step 0.1, default 1.6 ({@link PePcbFormula#PE_DEFAULT_D})</li>
 * <li>{@code C} copper weight: 0.5 .. 2.0 oz, step 0.1, default 1.0 ({@link PePcbFormula#PE_DEFAULT_C})</li>
 * <li>{@code L} line spacing: 50 .. 200 um, step 1, default 100 ({@link PePcbFormula#PE_DEFAULT_L})</li>
 * <li>{@code G}/{@code S}/{@code A}/{@code O} immersion gold / hot-air tin / immersion silver / OSP: 0 or 1, default 0
 * each, and at most one of the four</li>
 * <li>{@code M}/{@code R} dark matter / red matter: 0 or 1, default 0 each, and at most one of the two</li>
 * </ul>
 *
 * <p><b>{@code I} is derived, not set:</b> {@code i = c*l}, {@code c = C} and {@code l = L/100}. With the two ranges above
 * it lands in {@code [0.25, 4]} by construction; the bound is still asserted, so widening either range later cannot
 * silently push the formula's current term out of domain.</p>
 *
 * <p><b>Three cross limits, refused rather than clamped</b> ({@link #pe$crossRefusal}): {@code c <= 2l} - fine work on
 * heavy copper; {@code c <= 2d} - heavy copper on a thin board; and the {@code i} range. The fourth, {@code c <= 2w},
 * needs the host's line width and is therefore the host's check ({@code PePcbHost#pe$result}): a block cannot see it.</p>
 *
 * <p><b>Two representations, one truth.</b> The values are stored in recipe units (mm, oz, um, unit current) because that
 * is what the save file and the panel show (mm, oz, um - the current is derived), and they are quantised onto their own
 * step grid, because every way in - a
 * click, a hand edited save, a packet - re-enters through {@link #pe$snap}. The formula's normalised numbers are derived,
 * here and nowhere else ({@link #pe$formula}).</p>
 *
 * <p><b>Exclusive flags are repaired, not refused - while the block's policy says they are exclusive.</b> G/S/A/O and
 * M/R are button groups in the panel, so {@link #pe$setFlag} clears the rest of the group before it sets one - a packet
 * that names {@code S} while {@code G} stands produces the combination the player's click would have produced. A save
 * file that carries two of a group is repaired while it is read, so a block can never hold, draw or hand over a
 * combination {@link PePcbFormula.Params#validate()} rejects. <b>{@link #pe$multiFlags()} is that policy, and the
 * celestial hatch turns it off:</b> its six switches are independent - S+O+M+R may stand at once - so nothing is cleared,
 * a save keeps every bit it carries, and {@link #pe$valid()} asks the formula's multi flag form of the same check. The
 * policy belongs to the block and is held here with the numbers, so one object answers both questions; it is never
 * written to the save, because whether two finishes may stand at once is a property of the tier and not a player's
 * choice.</p>
 *
 * <p><b>{@link #pe$celestial()} is the celestial hatch's own mode, and it is not one of the nine parameters:</b> while it
 * is on the host side settles a fixed output and ignores every number above, so this class only stores, saves and hands
 * the bit over. It has its own named key ({@link #NBT_PCB_CELESTIAL}), which keeps a save readable without the block
 * that wrote it.</p>
 */
public final class PePcbParams {

    // --- the nine parameter indices, which are also the indices the operation and the open packet carry -----------------

    /** Board thickness {@code D}, in mm. */
    public static final int PE_PARAM_D = 0;
    /** Copper weight {@code C}, in oz. */
    public static final int PE_PARAM_C = 1;
    /** Line spacing {@code L}, in um. The last of the three numbers: the current is derived from {@code C} and {@code L}. */
    public static final int PE_PARAM_L = 2;
    /** Immersion gold {@code G}: the first of the four finish flags, which are exclusive as a group. */
    public static final int PE_PARAM_G = 3;
    /** Hot-air tin {@code S}. */
    public static final int PE_PARAM_S = 4;
    /** Immersion silver {@code A}. */
    public static final int PE_PARAM_A = 5;
    /** OSP {@code O}. */
    public static final int PE_PARAM_O = 6;
    /** Dark matter {@code M}: the first of the two matter grades, which are exclusive as a group. */
    public static final int PE_PARAM_M = 7;
    /** Red matter {@code R}. */
    public static final int PE_PARAM_R = 8;
    /** How many parameters there are: one past the last index, and the length of every table here. */
    public static final int PE_PARAM_COUNT = 9;
    /** How many flags there are, i.e. the members of the two groups together. */
    public static final int PE_FLAG_COUNT = PE_PARAM_COUNT - PE_PARAM_G;

    // --- the domain of the four numbers ---------------------------------------------------------------------------------

    public static final double PE_D_MIN = 0.8;
    public static final double PE_D_MAX = 3.2;
    public static final double PE_D_STEP = 0.1;
    public static final double PE_C_MIN = 0.5;
    public static final double PE_C_MAX = 2.0;
    public static final double PE_C_STEP = 0.1;
    public static final double PE_L_MIN = 50.0;
    public static final double PE_L_MAX = 200.0;
    public static final double PE_L_STEP = 1.0;
    /** The derived current's asserted range: {@code i = c*l}, never stored and never edited. */
    public static final double PE_I_MIN = 0.25;
    public static final double PE_I_MAX = 4.0;
    /** The left factor of the three cross limits: {@code c <= 2l}, {@code c <= 2d}, {@code c <= 2w}. */
    public static final double PE_CROSS_FACTOR = 2.0;
    /**
     * The largest step one click may carry, in grid units. The panel sends 1, or 10 with Shift held; a hand built packet
     * can name anything, and a step count the grid cannot honour is refused rather than folded into a jump.
     */
    public static final int PE_STEP_MAX = 64;

    /** {@link #pe$apply} answered: the write went in. */
    public static final int PE_APPLY_OK = 0;
    /** The intent named a parameter this build does not know, or a payload that is not legal for it. Nothing was written. */
    public static final int PE_APPLY_UNKNOWN = 1;
    /** Refused by {@code c <= 2l}: fine work on copper this heavy. */
    public static final int PE_APPLY_THICK_COPPER = 2;
    /** Refused by {@code c <= 2d}: copper this heavy on a board this thin. */
    public static final int PE_APPLY_THIN_BOARD = 3;
    /** Refused by {@code i = c*l} leaving {@link #PE_I_MIN}..{@link #PE_I_MAX}. */
    public static final int PE_APPLY_CURRENT = 4;

    // --- the save keys: one named tag per parameter, the rule every other field of this block follows --------------------

    /** NBT tag of {@code D}, in mm. */
    public static final String NBT_PCB_D = "pePcbD";
    /** NBT tag of {@code C}, in oz. */
    public static final String NBT_PCB_C = "pePcbC";
    /** NBT tag of {@code L}, in um. */
    public static final String NBT_PCB_L = "pePcbL";
    /** NBT tag of the immersion gold flag. */
    public static final String NBT_PCB_GOLD = "pePcbFinishGold";
    /** NBT tag of the hot-air tin flag. */
    public static final String NBT_PCB_TIN = "pePcbFinishTin";
    /** NBT tag of the immersion silver flag. */
    public static final String NBT_PCB_SILVER = "pePcbFinishSilver";
    /** NBT tag of the OSP flag. */
    public static final String NBT_PCB_OSP = "pePcbFinishOsp";
    /** NBT tag of the dark matter flag. */
    public static final String NBT_PCB_DARK = "pePcbMatterDark";
    /** NBT tag of the red matter flag. */
    public static final String NBT_PCB_RED = "pePcbMatterRed";

    /**
     * NBT tag of {@link #pe$celestial()}: the celestial hatch's own mode. It is not a parameter - the nine above are the
     * numbers the formula reads - so it has a key of its own and is written even while it is off, which keeps a save
     * readable without the block that wrote it.
     */
    public static final String NBT_PCB_CELESTIAL = "pePcbCelestial";

    /** The six flag tags in {@link #PE_PARAM_G}..{@link #PE_PARAM_R} order, so a read and a write cannot disagree. */
    private static final String[] PE_FLAG_KEYS = { NBT_PCB_GOLD, NBT_PCB_TIN, NBT_PCB_SILVER, NBT_PCB_OSP,
        NBT_PCB_DARK, NBT_PCB_RED };

    // --- the two ints the open packet carries ---------------------------------------------------------------------------
    // A = D in tenths of a mm (8..32, bits 0..5) | C in tenths of an oz (5..20, bits 6..10) | L in um (50..200, bits 11..18)
    // B = the six flags (bits 0..5)
    // Both fit in an int with the top byte free, and a decode re-enters through pe$snap, so a packet that carries
    // anything at all lands on a legal value instead of on a number the buttons cannot reach back from.

    private static final int PE_WIRE_D_MASK = 0x3F;
    private static final int PE_WIRE_C_MASK = 0x1F;
    private static final int PE_WIRE_C_SHIFT = 6;
    private static final int PE_WIRE_L_MASK = 0xFF;
    private static final int PE_WIRE_L_SHIFT = 11;
    private static final int PE_WIRE_FLAG_SHIFT = 0;
    private static final int PE_WIRE_FLAG_MASK = 0x3F;

    private double dMm = PePcbFormula.PE_DEFAULT_D;
    private double cOz = PePcbFormula.PE_DEFAULT_C;
    private double lUm = PePcbFormula.PE_DEFAULT_L;
    /** The six flags in {@link #PE_PARAM_G}..{@link #PE_PARAM_R} order; see {@link #pe$setFlag} for their exclusion. */
    private final boolean[] flags = new boolean[PE_FLAG_COUNT];
    /**
     * Whether the six switches are independent ({@link #pe$multiFlags()}): {@code false} - the answer for the red matter
     * hatch - makes {@link #pe$setFlag} a button group, {@code true} - the celestial hatch - makes it six switches.
     */
    private boolean multiFlags;
    /**
     * The celestial hatch's mode ({@link #pe$celestial()}): the host side settles a fixed output and ignores the nine
     * parameters. Stored here so the save file, the panel and the host read one object, see {@link #NBT_PCB_CELESTIAL}.
     */
    private boolean celestial;

    /** The balancing baseline: {@link PePcbFormula}'s own defaults, with no finish and no matter grade. */
    public PePcbParams() {}

    /** A copy, so a caller can prepare a write and hand it over whole; {@code null} copies the defaults. */
    public PePcbParams(PePcbParams other) {
        if (other == null) return;
        this.dMm = other.dMm;
        this.cOz = other.cOz;
        this.lUm = other.lUm;
        System.arraycopy(other.flags, 0, this.flags, 0, PE_FLAG_COUNT);
        this.multiFlags = other.multiFlags;
        this.celestial = other.celestial;
    }

    // --- reading the numbers --------------------------------------------------------------------------------------------

    /** {@code D}, board thickness in mm. */
    public double pe$d() {
        return dMm;
    }

    /** {@code C}, copper weight in oz. */
    public double pe$c() {
        return cOz;
    }

    /** {@code L}, line spacing in um. */
    public double pe$l() {
        return lUm;
    }

    /** {@code I}, current in its own unit: derived as {@code c*l}, never stored and never edited. */
    public double pe$i() {
        return cOz * lUm / PePcbFormula.PE_DEFAULT_L;
    }

    /** One flag's state; {@code false} for an index that is not one of the six. */
    public boolean pe$flag(int index) {
        if (index < PE_PARAM_G || index >= PE_PARAM_COUNT) return false;
        return flags[index - PE_PARAM_G];
    }

    /**
     * Whether the six switches are independent on the block that holds this set: {@code true} on the celestial hatch,
     * {@code false} on the red matter one. What it changes is {@link #pe$setFlag}'s answer to a click and what
     * {@link #pe$valid()} asks the formula.
     */
    public boolean pe$multiFlags() {
        return multiFlags;
    }

    /**
     * Sets that policy. The block sets it once per lifecycle - on construction and again after every load - and never
     * from a packet: whether two finishes may stand at once is a property of the tier, not of the player's click.
     */
    public void pe$setMultiFlags(boolean on) {
        multiFlags = on;
    }

    /** The celestial hatch's mode, see {@link #NBT_PCB_CELESTIAL}; always {@code false} on a block without the switch. */
    public boolean pe$celestial() {
        return celestial;
    }

    /**
     * Switches that mode. Nothing is validated here on purpose: the mode moves no parameter, and a block whose numbers
     * are out of range must still be able to leave it. A caller that stores this class replaces its set, never edits one
     * in place.
     */
    public void pe$setCelestial(boolean on) {
        celestial = on;
    }

    /** One parameter's value in its own unit, the flags as {@code 0.0}/{@code 1.0}; {@code 0} for an unknown index. */
    public double pe$raw(int index) {
        switch (index) {
            case PE_PARAM_D:
                return dMm;
            case PE_PARAM_C:
                return cOz;
            case PE_PARAM_L:
                return lUm;
            default:
                return pe$flag(index) ? 1.0 : 0.0;
        }
    }

    // --- writing one intent ---------------------------------------------------------------------------------------------

    /**
     * One change, as the panel asked for it: {@code index} is a {@code PE_PARAM_*} and {@code payload} is a signed number
     * of grid steps for a number or {@code 0}/{@code 1} for a flag.
     *
     * @return {@link #PE_APPLY_OK}, or the refusal code naming the limit that said no - one of {@link #PE_APPLY_UNKNOWN},
     *         {@link #PE_APPLY_THICK_COPPER}, {@link #PE_APPLY_THIN_BOARD}, {@link #PE_APPLY_CURRENT}. A refusal writes
     *         nothing at all, which is why the panel can show the reason instead of a number that quietly did not move.
     */
    public int pe$apply(int index, int payload) {
        if (index < 0 || index >= PE_PARAM_COUNT) return PE_APPLY_UNKNOWN;
        if (index <= PE_PARAM_L) return pe$step(index, payload);
        if (payload != 0 && payload != 1) return PE_APPLY_UNKNOWN;
        pe$setFlag(index, payload == 1);
        return PE_APPLY_OK;
    }

    /**
     * Moves one of the three numbers by whole grid steps, clamps it into its domain, and only then asks whether the
     * result still satisfies the cross limits: the ends of the range are reachable, the board never lands on a
     * combination the formula would reject, and a refused step leaves every field where it was. A step of zero is not a
     * step and is refused.
     */
    public int pe$step(int index, int steps) {
        if (steps == 0 || steps < -PE_STEP_MAX || steps > PE_STEP_MAX) return PE_APPLY_UNKNOWN;
        double nextD = dMm;
        double nextC = cOz;
        double nextL = lUm;
        switch (index) {
            case PE_PARAM_D:
                nextD = pe$snap(nextD + steps * PE_D_STEP, PE_D_MIN, PE_D_STEP, PE_D_MAX);
                break;
            case PE_PARAM_C:
                nextC = pe$snap(nextC + steps * PE_C_STEP, PE_C_MIN, PE_C_STEP, PE_C_MAX);
                break;
            case PE_PARAM_L:
                nextL = pe$snap(nextL + steps * PE_L_STEP, PE_L_MIN, PE_L_STEP, PE_L_MAX);
                break;
            default:
                return PE_APPLY_UNKNOWN;
        }
        final int refusal = pe$crossRefusal(nextD, nextC, nextL);
        if (refusal != PE_APPLY_OK) return refusal;
        dMm = nextD;
        cOz = nextC;
        lUm = nextL;
        return PE_APPLY_OK;
    }

    /**
     * Sets one flag. <b>The rest of its group moves only while the block says that group is exclusive</b>
     * ({@link #pe$multiFlags()}): then the answer is the combination a click on that button would have produced rather
     * than a set this class would then have to refuse; on the celestial hatch the six switches are independent and only
     * the bit that was named moves. Every way in - a click, a packet, a save file, a preset - re-enters here, so the
     * policy is applied once and nowhere else.
     */
    public void pe$setFlag(int index, boolean on) {
        if (index < PE_PARAM_G || index >= PE_PARAM_COUNT) return;
        if (!multiFlags) {
            final int from = pe$groupStart(index);
            final int to = pe$groupEnd(index);
            for (int i = from; i <= to; i++) flags[i - PE_PARAM_G] = false;
        }
        flags[index - PE_PARAM_G] = on;
    }

    /** The first member of the group {@code index} belongs to: {@code G} for a finish, {@code M} for a matter grade. */
    private static int pe$groupStart(int index) {
        return index >= PE_PARAM_M ? PE_PARAM_M : PE_PARAM_G;
    }

    /** The last member of that group: {@code O} for the finishes, {@code R} for the grades. */
    private static int pe$groupEnd(int index) {
        return index >= PE_PARAM_M ? PE_PARAM_R : PE_PARAM_O;
    }

    // --- the cross limits -----------------------------------------------------------------------------------------------

    /**
     * <b>The three limits a pair of parameters can break on its own.</b> They are checked on a candidate before it is
     * stored, never repaired afterwards: {@code c <= 2l} refuses fine work on heavy copper, {@code c <= 2d} refuses heavy
     * copper on a thin board, and the derived current has to stay in {@link #PE_I_MIN}..{@link #PE_I_MAX}. The fourth
     * limit of the same family, {@code c <= 2w}, needs the host's line width, so it lives in {@code PePcbHost}.
     *
     * @return {@link #PE_APPLY_OK}, or the code of the first limit the combination breaks
     */
    public static int pe$crossRefusal(double dMm, double cOz, double lUm) {
        final double d = dMm / PePcbFormula.PE_DEFAULT_D;
        final double c = cOz / PePcbFormula.PE_DEFAULT_C;
        final double l = lUm / PePcbFormula.PE_DEFAULT_L;
        if (c > PE_CROSS_FACTOR * l) return PE_APPLY_THICK_COPPER;
        if (c > PE_CROSS_FACTOR * d) return PE_APPLY_THIN_BOARD;
        final double i = c * l;
        if (i < PE_I_MIN || i > PE_I_MAX) return PE_APPLY_CURRENT;
        return PE_APPLY_OK;
    }

    // --- the formula ----------------------------------------------------------------------------------------------------

    /**
     * The ten parameters as {@link PePcbFormula} reads them, with the line width the caller owns: {@code W} is not one of
     * the ten - the host side sets it (wave 2-B) - so it is passed in, in um, and this class stores nothing for it.
     */
    public PePcbFormula.Params pe$formula(double wUm) {
        return PePcbFormula.pe$params()
            .setBoardRaw(dMm, cOz, lUm, wUm, cOz * lUm / PePcbFormula.PE_DEFAULT_L)
            .setFinish(
                pe$flag(PE_PARAM_G) ? 1.0 : 0.0,
                pe$flag(PE_PARAM_S) ? 1.0 : 0.0,
                pe$flag(PE_PARAM_A) ? 1.0 : 0.0,
                pe$flag(PE_PARAM_O) ? 1.0 : 0.0)
            .setMatter(pe$flag(PE_PARAM_M) ? 1.0 : 0.0, pe$flag(PE_PARAM_R) ? 1.0 : 0.0);
    }

    /**
     * The server's check before a write is stored: the formula's own domain, on the numbers this object holds, asked in
     * the form the block's own flag policy needs ({@link PePcbFormula.Params#validate(boolean)}). It runs on the formula's
     * default line width because that parameter is not this class's to invent - the check asks of {@code w} only that it
     * is positive, so it is exact for the nine parameters it is about.
     */
    public boolean pe$valid() {
        return pe$crossRefusal(dMm, cOz, lUm) == PE_APPLY_OK
            && pe$formula(PePcbFormula.PE_DEFAULT_W)
                .validate(multiFlags);
    }

    // --- presets --------------------------------------------------------------------------------------------------------

    /**
     * <b>One preset, written over a copy of {@code base} and checked whole.</b> The three numbers are snapped onto their
     * own grids and into their domains by this class's own clamp, the six flags are replaced wholesale by {@code flagMask}
     * (bit {@code i} stands for {@link #PE_PARAM_G} + {@code i}), and the block's mode and flag policy travel along from
     * {@code base} unchanged - a preset chooses numbers, never the tier.
     *
     * <p><b>Nothing is stored here.</b> The result is a candidate: the caller asks {@link #pe$valid()} and only then
     * replaces its set with it, which is what makes a preset one write instead of ten and a refused preset no change at
     * all. {@code null} answers "there is no set to copy", so a caller never has to test {@code base} itself.</p>
     */
    public static PePcbParams pe$preset(PePcbParams base, double dMm, double cOz, double lUm, int flagMask) {
        final PePcbParams out = new PePcbParams(base);
        out.dMm = pe$snap(dMm, PE_D_MIN, PE_D_STEP, PE_D_MAX);
        out.cOz = pe$snap(cOz, PE_C_MIN, PE_C_STEP, PE_C_MAX);
        out.lUm = pe$snap(lUm, PE_L_MIN, PE_L_STEP, PE_L_MAX);
        for (int i = 0; i < PE_FLAG_COUNT; i++) out.pe$setFlag(PE_PARAM_G + i, (flagMask & (1 << i)) != 0);
        return out;
    }

    // --- the save file --------------------------------------------------------------------------------------------------

    /** Writes the nine values in their own units; nothing is normalised, so a save stays readable without this class. */
    public void pe$writeToNBT(NBTTagCompound tag) {
        if (tag == null) return;
        tag.setDouble(NBT_PCB_D, dMm);
        tag.setDouble(NBT_PCB_C, cOz);
        tag.setDouble(NBT_PCB_L, lUm);
        for (int i = 0; i < PE_FLAG_COUNT; i++) tag.setBoolean(PE_FLAG_KEYS[i], flags[i]);
        // The one bit that is not a parameter, under its own key: a block's mode, not a player's number.
        tag.setBoolean(NBT_PCB_CELESTIAL, celestial);
    }

    /**
     * Reads the nine values back for a block whose groups are exclusive, i.e. {@link #pe$readFromNBT(NBTTagCompound,
     * boolean)} with {@code false}.
     */
    public static PePcbParams pe$readFromNBT(NBTTagCompound tag) {
        return pe$readFromNBT(tag, false);
    }

    /**
     * Reads the values back under the block's own flag policy. An absent key is the parameter's default - the state every
     * save written before this module is in - a stored number is snapped onto its grid and into its domain, and the flags
     * go through {@link #pe$setFlag}, so a save file that carries two of one exclusive group is repaired into the last
     * one it lists while an independent set keeps every bit it carries. The celestial mode is read beside them and
     * survives the reset below: it is the block's mode, not one of the numbers that reset is about.
     */
    public static PePcbParams pe$readFromNBT(NBTTagCompound tag, boolean multiFlags) {
        final PePcbParams out = new PePcbParams();
        out.multiFlags = multiFlags;
        if (tag == null) return out;
        out.dMm = pe$snap(
            tag.hasKey(NBT_PCB_D) ? tag.getDouble(NBT_PCB_D) : PePcbFormula.PE_DEFAULT_D,
            PE_D_MIN,
            PE_D_STEP,
            PE_D_MAX);
        out.cOz = pe$snap(
            tag.hasKey(NBT_PCB_C) ? tag.getDouble(NBT_PCB_C) : PePcbFormula.PE_DEFAULT_C,
            PE_C_MIN,
            PE_C_STEP,
            PE_C_MAX);
        out.lUm = pe$snap(
            tag.hasKey(NBT_PCB_L) ? tag.getDouble(NBT_PCB_L) : PePcbFormula.PE_DEFAULT_L,
            PE_L_MIN,
            PE_L_STEP,
            PE_L_MAX);
        for (int i = 0; i < PE_FLAG_COUNT; i++) {
            if (tag.hasKey(PE_FLAG_KEYS[i]) && tag.getBoolean(PE_FLAG_KEYS[i])) out.pe$setFlag(PE_PARAM_G + i, true);
        }
        // A tag that carries a combination the panel can no longer produce (an older build's ranges, or a hand edit)
        // is not repaired field by field: the whole set falls back to the balancing baseline and says so in the log.
        out.celestial = tag.hasKey(NBT_PCB_CELESTIAL) && tag.getBoolean(NBT_PCB_CELESTIAL);
        if (pe$crossRefusal(out.dMm, out.cOz, out.lUm) != PE_APPLY_OK) {
            PEDiagnostics.note(
                "PePcbParams.read",
                new IllegalArgumentException("stored PCB parameters break a cross limit; reset to the defaults"));
            final PePcbParams reset = new PePcbParams();
            reset.multiFlags = out.multiFlags;
            reset.celestial = out.celestial;
            return reset;
        }
        return out;
    }

    // --- the open packet ------------------------------------------------------------------------------------------------

    /**
     * The three numbers and the six flags in the two ints the panel is opened with; see {@link #pe$fromWire} for the other
     * direction and for what each field of the two words is.
     */
    public int pe$wireA() {
        return pe$tenths(dMm) | (pe$tenths(cOz) << PE_WIRE_C_SHIFT) | (pe$whole(lUm) << PE_WIRE_L_SHIFT);
    }

    /** The second word: the six flags alone, the current being derived rather than carried. */
    public int pe$wireB() {
        int mask = 0;
        for (int i = 0; i < PE_FLAG_COUNT; i++) {
            if (flags[i]) mask |= 1 << i;
        }
        return (mask << PE_WIRE_FLAG_SHIFT) & PE_WIRE_FLAG_MASK;
    }

    /**
     * Reads back what {@link #pe$wireA} and {@link #pe$wireB} wrote. Every field is masked and then re-enters the domain
     * through {@link #pe$snap} or {@link #pe$setFlag}, so the client draws a legal set whatever the words carry.
     */
    public static PePcbParams pe$fromWire(int a, int b) {
        return pe$fromWire(a, b, false);
    }

    /**
     * The same decode under the block's own flag policy ({@link #pe$multiFlags()}), which a panel must pass: a celestial
     * hatch holding S and O would otherwise draw the last one it lists and hide the other, i.e. the panel would contradict
     * the block it is looking at.
     */
    public static PePcbParams pe$fromWire(int a, int b, boolean multiFlags) {
        final PePcbParams out = new PePcbParams();
        out.multiFlags = multiFlags;
        out.dMm = pe$snap((a & PE_WIRE_D_MASK) / 10.0, PE_D_MIN, PE_D_STEP, PE_D_MAX);
        out.cOz = pe$snap(((a >> PE_WIRE_C_SHIFT) & PE_WIRE_C_MASK) / 10.0, PE_C_MIN, PE_C_STEP, PE_C_MAX);
        out.lUm = pe$snap((a >> PE_WIRE_L_SHIFT) & PE_WIRE_L_MASK, PE_L_MIN, PE_L_STEP, PE_L_MAX);
        final int mask = (b >> PE_WIRE_FLAG_SHIFT) & PE_WIRE_FLAG_MASK;
        for (int i = 0; i < PE_FLAG_COUNT; i++) {
            if ((mask & (1 << i)) != 0) out.pe$setFlag(PE_PARAM_G + i, true);
        }
        return out;
    }

    // --- the intents the operation carries ------------------------------------------------------------------------------

    /**
     * The {@code value} of {@code MTEHatchProjectEBase.PE_OP_PCB_PARAM}: the parameter index in the high byte and the
     * payload in the low one - a signed number of grid steps for {@link #PE_PARAM_D}..{@link #PE_PARAM_L}, {@code 0} or
     * {@code 1} for a flag. Keeping the two in one int means one operation covers the whole block of nine, and an index this
     * build does not know is dropped by {@link #pe$apply}, so a client that names one parameter too many costs a click and
     * nothing else.
     */
    public static int pe$intent(int index, int payload) {
        return ((index & 0xFF) << 8) | (payload & 0xFF);
    }

    /** The parameter index an intent names, as an unsigned byte ({@code 0}..{@code 255}). */
    public static int pe$intentIndex(int value) {
        return (value >>> 8) & 0xFF;
    }

    /** The payload an intent carries, as the signed byte it was packed from. */
    public static int pe$intentPayload(int value) {
        return (byte) (value & 0xFF);
    }

    // --- grid and packing helpers ---------------------------------------------------------------------------------------

    /**
     * One value, moved onto its own grid and clamped into its domain: {@code min + k*step} for a whole {@code k}, which is
     * also what keeps the binary tail of a step ({@code 0.1*15 == 1.5000000000000002}) out of the save file and off the
     * label. A value that is not finite lands on {@code min}, the one answer a corrupt tag can be repaired into.
     */
    private static double pe$snap(double value, double min, double step, double max) {
        final double last = Math.round((max - min) / step);
        double k = Math.floor((value - min) / step + 0.5);
        if (!(k >= 0.0)) k = 0.0;
        if (k > last) k = last;
        final double scale = Math.round(1.0 / step);
        return Math.round((min + k * step) * scale) / scale;
    }

    /** {@code D} and {@code C} on the wire: tenths of their unit, which is the grid they are stored on anyway. */
    private static int pe$tenths(double v) {
        return (int) Math.round(v * 10.0);
    }

    /** {@code L} on the wire: whole units. */
    private static int pe$whole(double v) {
        return (int) Math.round(v);
    }
}
