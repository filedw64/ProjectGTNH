package moze_intel.projecte.integration.gt;

/**
 * What the machine panel may ask a wide-lane controller, plus the one line rule both sides share.
 *
 * <p><b>Why the batch is read from the ledger and not from {@code mOutputItems}.</b> GregTech copies those two arrays
 * into its own settlement ({@code MTEMultiBlockBase.runMachine:735-736}) and this path has already delivered the same
 * products through the ledger ({@code PeBatchOutputs} -> {@code pe$storeBulk}), so anything written there delivers the
 * batch twice. The panel therefore reads a text rendering of the settled ledger ({@link #pe$preview}), appended to a
 * line GregTech only synchronises for display ({@code MTEMultiBlockBase.generateCurrentRecipeInfoString}).</p>
 *
 * <p><b>What the numbers mean.</b> The rows below are the <em>settled</em> quantities, i.e. the ledger
 * {@code PeBigRecipeHelper} builds as {@code perCopy * P}, then amplifies in place ({@code outputs.amplify(rule, ...)}
 * at {@code PeBigRecipeHelper:118}) before handing the very same object to {@code pe$acceptOutputs} at
 * {@code :125}. They are never the recipe's own amount: GregTech's panel reads {@code mOutputItems}, which on this path
 * holds the <em>pre-amplification</em> recipe product (2.1e9 shown for a batch that really stores 9.87e16), and that
 * array must stay empty here anyway.</p>
 */
public interface PeWideController {
    /** How many ledger rows the line names before the rest is summarised as {@code …(+N)}. */
    int PE_PREVIEW_ROWS = 3;
    /** Cap of the whole appended line, overflow suffix and ellipsis included. */
    int PE_PREVIEW_CHARS = 120;
    /** Amounts below this print as ordinary integers; from here on they print with a K/M/G/T/P/E suffix. */
    int PE_PREVIEW_PLAIN_LIMIT = 10000;
    /** Written as an escape so the one glyph the line adds is the same on every source encoding. */
    String PE_PREVIEW_ELLIPSIS = "\u2026";

    boolean pe$hasPendingOutputs();
    boolean pe$completedOutputs();
    void pe$acceptOutputs(PeBatchOutputs outputs, MTEHatchProjectEBase destination, java.math.BigInteger parallels);
    void pe$deliverOutputs();

    /**
     * The ledger of the most recently settled batch, and empty when this machine never settled one.
     *
     * <p>Deliberately a copy, not the live {@code pe$goods}: that one is drained by {@link #pe$deliverOutputs()}, so a
     * panel reading it would go blank the moment delivery succeeded - which is exactly the batch the player wants to
     * see. Filled only on the success path ({@code pe$acceptOutputs}, reached from the settlement's own commit
     * callback), so a batch that rolled back leaves this empty and the recipe line untouched.</p>
     *
     * <p>The amounts are the amplified ones, at the full width: they are read straight out of this ledger's
     * {@code BigInteger} rows, so a batch that stores 9.9e13 reports 99.00T instead of the 2147483647 an
     * {@code ItemStack.stackSize} or a {@code long} would have saturated to.</p>
     *
     * <p>The parallel count is not repeated here: {@code PeBigSchedule.pe$plannedParallels()} already answers it and the
     * panel already prints it, so this accessor stays the one extra fact the summary needs - the settled rows.</p>
     */
    PeBatchOutputs pe$lastBatchOutputs();

    /**
     * The line {@link #pe$preview} already rendered for the batch {@link #pe$lastBatchOutputs()} holds, and the empty
     * string while this machine has none.
     *
     * <p>It answers the rendered string, not the ledger, because that is what a renderer outside this controller
     * needs: TecTech's tooltip ({@code TTMultiblockBase.getInfoData}) reaches this interface through the one class
     * every multiblock already descends from, so a single call is the whole of its share - no second formatter, no
     * second set of amount tiers, and no way for the panel and the tooltip to print different numbers for one batch.
     * The amount tiers, the row cap and the {@code …(+N)} suffix stay in {@link #pe$preview}.</p>
     *
     * <p>Empty is the "nothing to show, nothing changes" contract {@link #pe$preview} defines: the caller appends
     * this string only when it is non-empty, so a machine without a settled batch hands its own rows back
     * untouched.</p>
     */
    String pe$lastBatchLine();

    /**
     * Client half of {@link #pe$lastBatchLine()}: the line as the server rendered it, arriving by packet.
     *
     * <p><b>Why a setter has to exist.</b> In single player the client holds its own copy of the tile entity, so the
     * field the server filled is not the field this side reads - the panel answered "nothing produced" at the very
     * coordinates where a batch had just been booked. {@link PeBatchLineMessage} carries the string to that copy and
     * this method puts it where {@code generateCurrentProgress} already looks, so the renderer stays one field and one
     * injection.</p>
     *
     * <p>Never persisted: this is the line of the current session, and the server pushes a fresh one at the next
     * booking. {@code null} means "nothing to show" and is stored as the empty string.</p>
     */
    void pe$setLastBatchLine(String line);

    /**
     * Books the real totals of one settlement, for the paths that settle GregTech's own output arrays instead of the
     * wide ledger ({@code PeGtSpectralBatchMixin}: one recipe, amplified in place, the excess queued as
     * {@code BigInteger}).
     *
     * <p>The caller must pass the <em>sum</em> of both carriers - what a stack can hold plus the rows only the exact
     * output channel can - because either half alone understates the batch. Empty input is ignored rather than
     * recorded: a settlement that produced nothing must not blank a batch the panel is already showing.</p>
     */
    void pe$recordSettledOutputs(PeBatchOutputs settled);

    /** One ledger row: {@code name x amount}. */
    static String pe$previewRow(String name, java.math.BigInteger amount) {
        return (name == null || name.isEmpty() ? "?" : name) + " x " + pe$amount(amount);
    }

    /**
     * The quantity as it really is, in three tiers: below {@link #PE_PREVIEW_PLAIN_LIMIT} an ordinary integer, up to
     * {@code Long.MAX_VALUE} two decimals plus a K/M/G/T/P/E suffix ({@code 10.00K}, {@code 2.15G}, {@code 9.22E}),
     * and past that rung scientific notation ({@code 9.22e18}).
     *
     * <p>Never {@code int}, {@code long} or {@code double}, in the comparisons or in the mantissa: a settled row is a
     * {@code BigInteger}, a saturated {@code 2147483647} printed as a quantity would be a false number on the panel,
     * and {@code double} holds 53 bits, so a 9.87e16 row would lose the very digits this line exists to state. The
     * tiers are therefore compared as {@code BigInteger}s and the mantissa divided out as a {@code BigDecimal}.</p>
     *
     * <p>Zero and a negative stay literal: {@code 0} is not a magnitude of any tier, and a negative quantity (which a
     * settled row must never hold) would otherwise lose its sign to a suffix.</p>
     */
    static String pe$amount(java.math.BigInteger amount) {
        if (amount == null) return "0";
        // Any negative sorts below the limit, so the sign and every digit survive untouched.
        if (amount.compareTo(java.math.BigInteger.valueOf(PE_PREVIEW_PLAIN_LIMIT)) < 0) return amount.toString();
        if (amount.compareTo(java.math.BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
            final java.math.BigDecimal magnitude = new java.math.BigDecimal(amount);
            int exponent = magnitude.precision() - magnitude.scale() - 1;
            java.math.BigDecimal mantissa = magnitude.movePointLeft(exponent)
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            if (mantissa.compareTo(java.math.BigDecimal.TEN) >= 0) {
                // 9.999e18 rounds to 10.00e18: keep one digit in front of the point.
                mantissa = magnitude.movePointLeft(++exponent).setScale(2, java.math.RoundingMode.HALF_UP);
            }
            return mantissa.toPlainString() + "e" + exponent;
        }
        final String ladder = "KMGTPE";
        final java.math.BigInteger kilo = java.math.BigInteger.valueOf(1000L);
        java.math.BigInteger step = kilo;
        int tier = 0;
        while (tier < ladder.length() - 1 && amount.compareTo(step.multiply(kilo)) >= 0) {
            step = step.multiply(kilo);
            tier++;
        }
        java.math.BigDecimal mantissa = new java.math.BigDecimal(amount)
                .divide(new java.math.BigDecimal(step), 2, java.math.RoundingMode.HALF_UP);
        if (mantissa.compareTo(java.math.BigDecimal.valueOf(1000L)) >= 0) {
            // 999.996K rounds to 1000.00K, which is not a number of that tier: it is 1.00M. The top rung cannot be
            // left this way - it holds nothing above Long.MAX_VALUE = 9.22E - so this never walks past 'E'.
            step = step.multiply(kilo);
            tier++;
            mantissa = new java.math.BigDecimal(amount).divide(new java.math.BigDecimal(step), 2,
                    java.math.RoundingMode.HALF_UP);
        }
        return mantissa.toPlainString() + ladder.charAt(tier);
    }

    /**
     * The one line the panel appends: at most {@link #PE_PREVIEW_ROWS} rows, at most {@link #PE_PREVIEW_CHARS}
     * characters, one line, and empty when there is nothing settled.
     *
     * <p>Empty is the whole "no batch, nothing changes" contract on this side: the caller appends this string only when
     * it is non-empty, so a machine without a settled batch hands GregTech's own recipe line back untouched.</p>
     */
    static String pe$preview(String label, java.util.List<String> rows) {
        if (rows == null || rows.isEmpty()) return "";
        final StringBuilder text = new StringBuilder();
        if (label != null && !label.isEmpty()) text.append(label).append(": ");
        final int shown = Math.min(rows.size(), PE_PREVIEW_ROWS);
        for (int i = 0; i < shown; i++) {
            if (i > 0) text.append(", ");
            text.append(rows.get(i));
        }
        final int hidden = rows.size() - shown;
        if (hidden > 0) text.append(PE_PREVIEW_ELLIPSIS).append("(+").append(hidden).append(')');
        final String line = text.toString();
        return line.length() <= PE_PREVIEW_CHARS ? line
            : line.substring(0, PE_PREVIEW_CHARS - 1) + PE_PREVIEW_ELLIPSIS;
    }
}
