package moze_intel.projecte.integration.gt;

/**
 * {@link HatchRole#CELESTIAL_MANA_OVERFLOW} (row 46), the celestial block's <b>heavenly mana vault</b>: the clock and the
 * status line of the module, which is the only one of the three with no count and no arithmetic of its own.
 *
 * <p><b>What it does, once a second.</b> The bound pool is filled to its capacity in one receive
 * ({@link MTEHatchProjectEBase#pe$fillBoundPool()} - the seam's {@code recieveMana(cap - current)}), and nothing is
 * consumed: this module is a source, not a buffer. The pool is the only sink it needs, so an unbound block does nothing at
 * all and says so in its line.</p>
 *
 * <p><b>And what it finishes instantly.</b> A 泰拉凝聚板 or 符文祭坛 standing on one of its faces is brought to done in one
 * call by {@link PeBotaniaReach#pe$finishMachine(PeBotaniaReach.Target)}: the plate to its stored maximum, the altar to the
 * {@code getManaUsage()} of the recipe it is already running. That is a separate sink from the pool -
 * {@code pe$fillBoundPool} never writes into it - so a block with both still fills both.</p>
 */
public final class PeCelestialOverflow {

    /** One pass of the pool fill, in ticks: 20 ticks are one second. */
    public static final int PE_PERIOD_TICKS = 20;

    private PeCelestialOverflow() {}

    /** Whether the pool-fill pass is due on this absolute tick. */
    public static boolean pe$due(long tick) {
        return tick % PE_PERIOD_TICKS == 0;
    }

    /** The separator the line joins its facts with: one drawn glyph instead of the two of {@code ", "}. */
    private static final String PE_STATUS_SEPARATOR = " \u00b7 ";

    /**
     * The line the block mirrors to its client for the panel; rebuilt once a second and sent only when it changed.
     * Nothing on it has a row of its own - the pane carries neither a count nor a click - so only the separator moves:
     * the same facts in the same order, packed into one glyph between them so the line fits the panel instead of being
     * cut at its right edge.
     */
    public static String pe$statusText(boolean bound, PeBotaniaReach.Target machine) {
        // Every part below is a language key plus its arguments, resolved on the client by PEGTHatchClient#pe$status:
        // the server only ever loads the English file, so the words have to be chosen where the player's file is.
        if (machine == null) {
            return bound ? "pe.gt.hatch.status.overflow.pool|" + PE_PERIOD_TICKS
                : "pe.gt.hatch.status.overflow.nopool";
        }
        final String kind = machine.kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE ? "pe.gt.hatch.status.kind.terra"
            : "pe.gt.hatch.status.kind.rune";
        return (bound ? "pe.gt.hatch.status.overflow.machine" : "pe.gt.hatch.status.overflow.nopool_machine") + "|"
            + PE_PERIOD_TICKS + "|@" + kind + "@|" + PeBotaniaReach.pe$machineMana(machine) + "|"
            + (PeBotaniaReach.pe$machineFull(machine) ? "@pe.gt.hatch.status.done@" : "");
    }
}
