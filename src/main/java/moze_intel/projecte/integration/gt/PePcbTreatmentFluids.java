package moze_intel.projecte.integration.gt;

import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

/**
 * <b>The three fluid tables the PCB pane's finish and matter flags are charged from, and the one name lookup they are
 * resolved through.</b> Nothing here decides when a charge applies: {@link PePcbHost} reads the flags off a
 * {@link PePcbParams}, asks this class which fluid a flag stands for and how much one recipe (or one execution) of it
 * costs, and then does the counting. This class is therefore a pure query over three constant tables plus
 * {@code FluidRegistry} - it holds no state, writes to no field and touches no machine.
 *
 * <p><b>The three tables.</b></p>
 * <ul>
 * <li><b>Surface treatment</b> ({@code G}/{@code S}/{@code A}/{@code O}, at most one of the four): charged per
 * <em>recipe</em>, so a batch of {@code n} parallels pays {@code n} times the row's amount. The first three are one
 * fluid each - immersion gold {@code molten.gold} 144 L, hot-air tin {@code molten.tin} 144 L, immersion silver
 * {@code molten.silver} 144 L. {@code O} (OSP) accepts <em>any</em> of the polymers in
 * {@link #PE_POLYMERS}.</li>
 * <li><b>The polymer family</b> ({@code O}): one of nine fluids, listed in {@link #PE_POLYMERS} in strictly ascending
 * amount order - {@code molten.radoxpoly} 18 L, {@code molten.kevlar} 36 L, {@code molten.polybenzimidazole} 72 L,
 * {@code molten.epoxid} 144 L, {@code molten.silicone} 288 L, {@code molten.styrenebutadienerubber} 288 L,
 * {@code molten.polytetrafluoroethylene} 432 L, {@code molten.plastic} 576 L, {@code molten.polyvinylchloride}
 * 576 L. The player supplies <em>one</em> of them; the choice is "the first row the machine can pay for the whole batch
 * for", which is the cheapest one, and one execution consumes that one only. Two rows share 288 L and two share 576 L;
 * equal amounts are equal cost, so the listed order settles them.</li>
 * <li><b>Matter grade</b> ({@code M}/{@code R}, at most one of the two): charged per <em>execution</em>, not per recipe -
 * dark matter {@code molten_dark_matter} {@value #PE_MATTER_LITRES} L and red matter {@code molten_red_matter}
 * {@value #PE_MATTER_LITRES} L, whatever the parallel count is ({@link #PE_DARK_MATTER} / {@link #PE_RED_MATTER}).
 * The two fluids are registered by {@code PeMatterFluids} and their only source is GT's fluid extractor, so a matter
 * grade costs a machine a trip through the extractor rather than a stack of items - see the class note below.</li>
 * </ul>
 *
 * <p><b>Resolved by registration name, never by a {@code Materials} constant.</b> Every row is looked up through
 * {@link FluidRegistry#getFluid(String)} ({@link #pe$fluid}). Two reasons, both learned in this project: the
 * {@code build/gtsrc} {@code Materials} enum is a partial decompile whose constant list cannot be trusted, and the two
 * matter names are registered by this mod itself ({@code PeMatterFluids}, {@code molten_dark_matter} /
 * {@code molten_red_matter}, the GT fluid extractor's product), so a class reference to a TConstruct type would be a hard
 * dependency on a mod the pack may not ship. Matching a name string is the same convention {@code PeGtDieselEngineMixin}
 * already follows for exactly those two names.
 *
 * <p><b>There is exactly one pair of matter fluids and no smeltery route.</b> {@code molten_dark_matter} /
 * {@code molten_red_matter} (暗流质 / 红流质) are registered by {@code PeMatterFluids} and produced only by GT's fluid
 * extractor; the {@code _gt} duplicate names and the Tinkers' smeltery melting/casting chain are gone
 * ({@code TConstructInit.java:23-25}). Those two fluids therefore serve two applications and only two: the auxiliary
 * fuel of the diesel engine / multi generators ({@code PeGtDieselEngineMixin} and siblings match them by registration
 * name), and the {@code M}/{@code R} surcharge of this table.</p>
 *
 * <p><b>The documented degradation: an absent name costs nothing.</b> {@link #pe$fluid} answers {@code null} when this
 * pack registers no fluid under that name - the polymer family is named after GTNH fluids a different mod pack may not
 * have, and the matter pair only exists when {@code PeMatterFluids} managed to register it (a pack without GregTech never
 * reaches that class). A row that resolves to {@code null} is treated by
 * the caller as <em>free</em>: it neither blocks a recipe nor is anything deducted for it, and the absence is reported
 * once per name through {@code PEDiagnostics.note} rather than once per recipe check. A PCB factory therefore keeps
 * running on a pack without one of these mods instead of refusing every recipe the moment a flag is switched on. The
 * polymer family has one extra rule that follows from the same fact: a name that does not resolve cannot be supplied, so
 * it is skipped when the cheapest affordable polymer is chosen, and only a family with <em>no</em> resolvable name at all
 * degrades to free (had it degraded row by row, {@code O} would have been free on every pack that lacks the cheapest
 * polymer).</p>
 */
public final class PePcbTreatmentFluids {

    /**
     * One row of one table: the fluid's registration name and what it costs. Immutable and cheap to share - the constant
     * tables below are the only instances, and a caller compares rows by identity.
     */
    public static final class Row {

        /** The {@code FluidRegistry} registration name this row is resolved through. */
        public final String name;
        /** Litres per recipe for a surface row, litres per execution for a matter row. */
        public final int amount;

        private Row(String name, int amount) {
            this.name = name;
            this.amount = amount;
        }

        @Override
        public String toString() {
            return name + " x" + amount;
        }
    }

    /** {@code G}: immersion gold, and the amount one recipe of it costs. */
    private static final Row[] PE_GOLD = { new Row("molten.gold", 144) };
    /** {@code S}: hot-air tin. */
    private static final Row[] PE_TIN = { new Row("molten.tin", 144) };
    /** {@code A}: immersion silver. */
    private static final Row[] PE_SILVER = { new Row("molten.silver", 144) };
    /**
     * {@code O}: the polymer family, in strictly ascending amount order, which is also the order the cheapest affordable
     * one is picked in. Two pairs share an amount; the cheaper pair is the one listed first and the choice between two
     * rows of equal amount is therefore the listed order and nothing else.
     */
    public static final Row[] PE_POLYMERS = { new Row("molten.radoxpoly", 18), new Row("molten.kevlar", 36),
        new Row("molten.polybenzimidazole", 72), new Row("molten.epoxid", 144), new Row("molten.silicone", 288),
        new Row("molten.styrenebutadienerubber", 288), new Row("molten.polytetrafluoroethylene", 432),
        new Row("molten.plastic", 576), new Row("molten.polyvinylchloride", 576), };

    /**
     * <b>What one execution of a matter grade costs, in litres.</b>{@value #PE_MATTER_LITRES} is {@code 16 x 144}: the
     * item price this row used to carry ({@code 16} matter items, {@code 144} L being GT's one-ingot unit) expressed in the
     * fluid those items melt into. Keeping the two equal is deliberate - switching the row from items back to litres must
     * not move the price a player pays, only the shape of the payment.
     */
    public static final int PE_MATTER_LITRES = 2304;

    /** {@code M}: dark matter, one row, fixed per execution. */
    private static final Row[] PE_DARK_MATTER = { new Row("molten_dark_matter", PE_MATTER_LITRES) };
    /** {@code R}: red matter, one row, fixed per execution. */
    private static final Row[] PE_RED_MATTER = { new Row("molten_red_matter", PE_MATTER_LITRES) };

    private PePcbTreatmentFluids() {}

    /**
     * The rows {@code flag} stands for, in the order a choice is made: one row for {@code G}, {@code S}, {@code A},
     * {@code M} and {@code R}, the whole ascending family for {@code O}, and {@code null} for an index that is not a flag.
     * The returned array is the constant itself and must not be written; a caller that has to remember which row it
     * settled for keeps the {@link Row}, never an index into this array.
     *
     * <p><b>{@code M}/{@code R} differ from the other four in when they are charged, not in how they are looked up.</b>
     * Their rows are fixed per execution, so the caller must not scale {@link Row#amount} by the parallel count the way it
     * scales a surface row ({@code PePcbHost#pe$demands} is where that distinction lives).</p>
     */
    public static Row[] pe$rows(int flag) {
        switch (flag) {
            case PePcbParams.PE_PARAM_G:
                return PE_GOLD;
            case PePcbParams.PE_PARAM_S:
                return PE_TIN;
            case PePcbParams.PE_PARAM_A:
                return PE_SILVER;
            case PePcbParams.PE_PARAM_O:
                return PE_POLYMERS;
            case PePcbParams.PE_PARAM_M:
                return PE_DARK_MATTER;
            case PePcbParams.PE_PARAM_R:
                return PE_RED_MATTER;
            default:
                return null;
        }
    }

    /**
     * The fluid registered under {@code name}, or {@code null} when this pack has none - see the class note on the
     * degradation that {@code null} stands for. A missing or empty name is {@code null} too, and a registry that throws
     * while being read is answered with {@code null} rather than allowed to escape a recipe check.
     */
    public static Fluid pe$fluid(String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            return FluidRegistry.getFluid(name);
        } catch (Throwable unreadableRegistry) {
            return null;
        }
    }
}
