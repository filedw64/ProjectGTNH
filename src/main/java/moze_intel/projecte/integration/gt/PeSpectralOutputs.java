package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;


/** Aggregate by exact identity before rounding, without changing recipe templates or input arrays. */
public final class PeSpectralOutputs {
    private PeSpectralOutputs() {}

    /**
     * The widest amount one row may carry, and the reason the row count no longer follows the quantity.
     *
     * <p>{@code stackSize} is an {@code int}, so this is the largest number one {@link ItemStack} can hold at all and
     * the size this class already emitted for a row wider than an {@code int}. Everything above it cannot be carried by
     * a stack, so it goes to the exact ledger instead of being split into further stacks. Splitting was the bug: a
     * merged 50e9 identity at the panel's 1.50 exponent amplifies to 1.118e16, which became 5,206,252 rows - built,
     * {@code copy()}d and then trimmed back down by {@link PeSpectralSpaceGate} - on every completed recipe. Those rows
     * were never deliverable either, because an output bus holds slots and not 1e16 units.</p>
     */
    static final BigInteger ONE_ROW = BigInteger.valueOf(Integer.MAX_VALUE);

    /** The widest count the formula takes; a batch wider than this saturates here instead of wrapping. */
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * What one row carries out of an amplified total: everything a stack can hold.
     *
     * <p>A pure function of the amount, on purpose. The settlement split is the same for items and fluids, so both
     * channels call this one and a test can prove the split without constructing a {@code FluidStack} - reaching one
     * through its constructor initialises Forge's {@code FluidRegistry}, which a unit test JVM has no registry for.</p>
     */
    static BigInteger carriedOf(BigInteger total) {
        return total.min(ONE_ROW);
    }

    /** What one row cannot carry, i.e. exactly what the ledger must hold so the total is conserved. */
    static BigInteger queuedOf(BigInteger total) {
        return total.subtract(carriedOf(total));
    }

    private static final class Key {
        final Object type;
        final int damage;
        final NBTTagCompound tag;
        Key(Object type, int damage, NBTTagCompound tag) { this.type = type; this.damage = damage; this.tag = tag; }
        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(type) + damage) + (tag == null ? 0 : tag.hashCode());
        }
        @Override public boolean equals(Object object) {
            if (!(object instanceof Key)) return false;
            final Key other = (Key) object;
            return type == other.type && damage == other.damage && java.util.Objects.equals(tag, other.tag);
        }
    }

    /**
     * The per-rule formula dispatch, and the only place either formula or either order is named.
     *
     * <p>Which role applies, which exponent it pays and in which order was already decided by
     * {@link PeCelestialModules#spectralRule}; this method only maps that answer to its formula, so priority,
     * exponent, order and arithmetic cannot disagree. The pan-galactic row reads its exponent off the rule instead of
     * assuming 5/4: {@link PeHatchArithmetic#power} with the rule's milli is the same formula at the default 1250
     * and a different, wider or narrower one at any other panel setting. The red-matter row keeps its fixed linear
     * ceil(5n/4) and deliberately ignores both the exponent and the order - no panel may move it, and a linear formula
     * has no parallel factor to place. A null (or unexpected) rule returns the amount unchanged, which is what "no
     * bonus" has always meant at these boundaries.
     *
     * <p><b>The two orders.</b> GT multiplies the parallel count into the output amount before any of these
     * boundaries sees it ({@code MTEEyeOfHarmony.java:1383}, {@code stackSize *= yield * successfulParallelAmount}),
     * so {@code amount} is {@code perCopy * P} and the exponent can be paid in two places:
     * {@code (perCopy*P)^E} - {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}, the historical total - or
     * {@code perCopy^E * P} - {@link MTEHatchProjectEBase#PE_SPECTRAL_AMPLIFY_FIRST}, which pays the exponent on one
     * copy and lets the parallel factor multiply the bonus instead of compounding it. The second only exists because
     * the division is exact: dividing out the factor gives back exactly one copy, so nothing is lost and nothing is
     * invented.
     *
     * <p><b>When the division is not exact.</b> An amount that is not a multiple of {@code parallel} cannot be split
     * that way, and rounding it would silently change a total the player is owed. It falls back to the historical
     * total and says so once - a settlement runs every tick, and a per-tick warning would bury the log it is trying
     * to write into. A {@code parallel <= 0} means "this boundary has no batch and cannot count one"; that is the
     * documented meaning of {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}, and the callers that <em>can</em>
     * count one report when they cannot, see {@link #pe$warnNoParallel}.
     */
    static BigInteger amplified(BigInteger amount, PeSpectralRule rule, long parallel) {
        if (rule == null) return amount;
        if (rule.role() == HatchRole.ATOM_SPECTRAL) return PeHatchArithmetic.atomSpectral(amount);
        if (rule.role() != HatchRole.SPECTRAL_DECOMPOSITION) return amount;
        if (rule.order() == MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST && parallel > 0) {
            final BigInteger factor = BigInteger.valueOf(parallel);
            final BigInteger[] split = amount.divideAndRemainder(factor);
            if (split[1].signum() == 0) return PeHatchArithmetic.power(split[0], rule.exponentMilli()).multiply(factor);
            pe$warnOnce(PE_DIVISION, "Spectral AMPLIFY_FIRST needs a batch total that is parallel * per-copy, but this "
                + "total is not a multiple of " + parallel + "; paid as PE_SPECTRAL_PARALLEL_FIRST instead.");
        }
        return PeHatchArithmetic.power(amount, rule.exponentMilli());
    }

    /** The formula at {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}, for the ledgers that hold no batch. */
    static BigInteger amplified(BigInteger amount, PeSpectralRule rule) {
        return amplified(amount, rule, 0L);
    }

    /**
     * Chunk a long-sized completion bonus at the AE API boundary without rounding each chunk.
     *
     * <p>The rule replaces the former boolean: a null rule delivers {@code amount} as-is, which is exactly the
     * {@code bonus == false} path, so a machine without a spectral hatch still settles the same numbers, and a
     * non-null one carries both the role and the exponent so this boundary never has to ask again.
     */
    public static boolean deposit(long amount, PeSpectralRule rule, java.util.function.LongPredicate sink) {
        if (amount <= 0) return false;
        BigInteger left = amplified(BigInteger.valueOf(amount), rule, 0L);
        while (left.signum() > 0) {
            final long chunk = left.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
            if (!sink.test(chunk)) return false;
            left = left.subtract(BigInteger.valueOf(chunk));
        }
        return true;
    }

    /**
     * The same total at {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}, for a boundary that has no batch.
     *
     * <p>Not "no order": the rule's order is still honoured everywhere the rule carries one, this entry point only
     * fixes the missing parallel count at the order that does not need it.</p>
     */
    public static BigInteger amplifiedExact(BigInteger amount, PeSpectralRule rule) {
        return amplified(amount, rule, 0L);
    }

    /**
     * The same total, with the order applied against this batch's parallel count.
     *
     * <p>This is the entry point a settlement uses: it is the only one that knows how many copies the batch made,
     * and {@link MTEHatchProjectEBase#PE_SPECTRAL_AMPLIFY_FIRST} cannot be paid without that number.</p>
     */
    public static BigInteger amplifiedExact(BigInteger amount, PeSpectralRule rule, long parallel) {
        return amplified(amount, rule, parallel);
    }

    /**
     * Bulk spectral settlement keeps one exact amount instead of looping over long-sized chunks.
     *
     * <p>No parallel count, so {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}: see the four-argument form.
     */
    public static boolean depositExact(long amount, PeSpectralRule rule,
        java.util.function.Predicate<BigInteger> sink) {
        return depositExact(amount, rule, 0L, sink);
    }

    /**
     * The same delivery, with the order applied against this batch's parallel count.
     *
     * <p>The fluid counterpart of {@link #amplifiedExact(BigInteger, PeSpectralRule, long)}: one sink call carrying
     * the whole amplified amount, so an amount wider than a {@code long} still crosses the AE boundary in one piece.
     */
    public static boolean depositExact(long amount, PeSpectralRule rule, long parallel,
        java.util.function.Predicate<BigInteger> sink) {
        return amount > 0 && sink.test(amplified(BigInteger.valueOf(amount), rule, parallel));
    }

    /**
     * Aggregate, then apply the rule's formula; a null rule returns the caller's own array untouched.
     *
     * <p><b>One row per identity, whatever the amount.</b> The amplified total is emitted as at most one stack
     * ({@link #ONE_ROW} wide) and the excess is added to {@code overflow}, which is the exact BigInteger ledger GT
     * already delivers through {@code MTEHatchProjectEBase#pe$storeBulk(ItemStack, BigInteger)}. The row count is
     * therefore bounded by the number of output identities and never by the quantity, which is what keeps one
     * settlement inside a tick: the old loop emitted {@code ceil(amount / Integer.MAX_VALUE)} rows, 5,206,252 of them
     * at a merged 50e9 under the 1.50 exponent.
     *
     * <p><b>Nothing is lost, and nothing is truncated.</b> {@code emitted + overflow} is exactly
     * {@link #amplified} of the merged amount for every identity, so the bonus keeps its value and only its carrier
     * changes: a stack for what a stack can hold, the ledger for the rest. Every amount below {@link #ONE_ROW} still
     * produces the same single row it always did, so ordinary recipes are byte-for-byte unchanged.
     *
     * <p><b>Why the aggregation happens before the order.</b> GT hands over one row per recipe output, each already
     * carrying the parallel factor, so every row of one identity is {@code perCopy * P}: merging them first keeps the
     * sum divisible by {@code P} and lets the single division of the {@code AMPLIFY_FIRST} order stay exact. Dividing
     * row by row would lose the ceiling remainder once per row instead of once per identity.
     *
     * <p>{@code overflow} may be {@code null} only where the caller has no ledger to hand. The amount one row cannot
     * carry is then kept in the array as further {@code Integer.MAX_VALUE} rows - exact in total, linear in rows - so a
     * ledger-less caller still receives everything it is owed. That is the shape
     * {@code CelestialModuleTest#wideItemsRemainExact} asserts, and it is why the settlement's own entry point is the
     * four-argument one.
     */
    /**
     * The ledger-less entry point: the same formula, with the whole total kept in the returned array.
     *
     * <p>A caller without a machine has no ledger to hand, and quietly dropping what one row cannot carry would break
     * the single property this form exists for - that the array's own sum is {@link #amplified} of the merged amount.
     * The cost is the row count that made a 50e9 settlement unusable, so no tick path may call it; the settlement
     * passes its machine's ledger and gets one row per identity instead.</p>
     */
    /** As {@link #items(ItemStack[], PeSpectralRule, long, PeBatchOutputs)} with no parallel count and no ledger. */
    public static ItemStack[] items(ItemStack[] original, PeSpectralRule rule) {
        return items(original, rule, 0L, null);
    }

    /** As the four-argument form with no parallel count, i.e. at {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}. */
    public static ItemStack[] items(ItemStack[] original, PeSpectralRule rule, PeBatchOutputs overflow) {
        return items(original, rule, 0L, overflow);
    }

    public static ItemStack[] items(ItemStack[] original, PeSpectralRule rule, long parallel,
        PeBatchOutputs overflow) {
        if (original == null || original.length == 0) return original;
        if (rule == null) return original;
        final Map<Key, BigInteger> amounts = new LinkedHashMap<>();
        final Map<Key, ItemStack> templates = new LinkedHashMap<>();
        for (ItemStack stack : original) {
            if (stack == null || stack.stackSize <= 0) continue;
            final Key key = new Key(stack.getItem(), stack.getItemDamage(), stack.getTagCompound());
            amounts.merge(key, BigInteger.valueOf(stack.stackSize), BigInteger::add);
            templates.putIfAbsent(key, stack);
        }
        final ArrayList<ItemStack> result = new ArrayList<>(amounts.size());
        for (Map.Entry<Key, BigInteger> entry : amounts.entrySet()) {
            final BigInteger total = amplified(entry.getValue(), rule, parallel);
            final ItemStack template = templates.get(entry.getKey());
            if (overflow == null) {
                appendChunkedItems(result, template, total);
                continue;
            }
            final int carried = carriedOf(total).intValue();
            final ItemStack output = template.copy();
            output.stackSize = carried;
            result.add(output);
            final BigInteger rest = queuedOf(total);
            if (rest.signum() > 0) overflow.add(template, rest);
        }
        return result.toArray(new ItemStack[0]);
    }

    /** The ledger-less shape: exact in total, linear in rows, and therefore unusable on a tick path. */
    private static void appendChunkedItems(ArrayList<ItemStack> result, ItemStack template, BigInteger total) {
        BigInteger left = total;
        while (left.signum() > 0) {
            final int count = left.min(ONE_ROW).intValue();
            final ItemStack output = template.copy();
            output.stackSize = count;
            result.add(output);
            left = left.subtract(BigInteger.valueOf(count));
        }
    }

    /** The fluid counterpart of the ledger-less {@link #items(ItemStack[], PeSpectralRule)}. */
    public static FluidStack[] fluids(FluidStack[] original, PeSpectralRule rule) {
        return fluids(original, rule, 0L, null);
    }

    /**
     * The fluid counterpart of {@link #items(ItemStack[], PeSpectralRule, PeBatchOutputs)}, in milli-buckets, with no
     * parallel count and therefore at {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}.
     */
    public static FluidStack[] fluids(FluidStack[] original, PeSpectralRule rule, PeBatchOutputs overflow) {
        return fluids(original, rule, 0L, overflow);
    }

    public static FluidStack[] fluids(FluidStack[] original, PeSpectralRule rule, long parallel,
        PeBatchOutputs overflow) {
        if (original == null || original.length == 0) return original;
        if (rule == null) return original;
        final Map<Key, BigInteger> amounts = new LinkedHashMap<>();
        final Map<Key, FluidStack> templates = new LinkedHashMap<>();
        for (FluidStack stack : original) {
            if (stack == null || stack.amount <= 0) continue;
            final Key key = new Key(stack.getFluid(), 0, stack.tag);
            amounts.merge(key, BigInteger.valueOf(stack.amount), BigInteger::add);
            templates.putIfAbsent(key, stack);
        }
        final ArrayList<FluidStack> result = new ArrayList<>(amounts.size());
        for (Map.Entry<Key, BigInteger> entry : amounts.entrySet()) {
            final BigInteger total = amplified(entry.getValue(), rule, parallel);
            final FluidStack template = templates.get(entry.getKey());
            if (overflow == null) {
                appendChunkedFluids(result, template, total);
                continue;
            }
            final int carried = carriedOf(total).intValue();
            final FluidStack output = template.copy();
            output.amount = carried;
            result.add(output);
            final BigInteger rest = queuedOf(total);
            if (rest.signum() > 0) overflow.add(template, rest);
        }
        return result.toArray(new FluidStack[0]);
    }

    /** The fluid counterpart of {@link #appendChunkedItems}. */
    private static void appendChunkedFluids(ArrayList<FluidStack> result, FluidStack template, BigInteger total) {
        BigInteger left = total;
        while (left.signum() > 0) {
            final int count = left.min(ONE_ROW).intValue();
            final FluidStack output = template.copy();
            output.amount = count;
            result.add(output);
            left = left.subtract(BigInteger.valueOf(count));
        }
    }

    /** The one arithmetic anomaly that is reported to a human, keyed so that it is said once per process. */
    private static final String PE_DIVISION = "division";

    /** Machines already told that their batch carried no readable parallel count; a settle repeats every tick. */
    private static final Set<Object> PE_NO_PARALLEL = Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());

    private static final Set<String> PE_REPORTED = new HashSet<>();

    private static synchronized void pe$warnOnce(String key, String message) {
        if (PE_REPORTED.add(key)) PeWarn.LOG.warn(message);
    }

    /**
     * Says once per machine that a settlement wanted {@code AMPLIFY_FIRST} but could not learn how many copies the
     * batch made, and therefore pays the historical total.
     *
     * <p><b>Why the caller reports this and not the arithmetic.</b> The fallback itself is indistinguishable from
     * "this boundary has no batch" - the arithmetic layer only sees a {@code 0}. The machine is the only key that
     * makes the message actionable, so every boundary that does own one reports through here, via
     * {@link #pe$needParallel(PeSpectralRule, long, Object)}. The key is held
     * weakly, so a machine that is broken or picked up does not keep this set alive, and it warns once and not once
     * per tick, which is the difference between a log line and a log flood. The set is the whole guard: keying a
     * second, process-wide set on the machine's identity hash would both leak an entry per machine and let two
     * machines that collide suppress each other's line.</p>
     */
    public static void pe$warnNoParallel(Object machine) {
        if (!PE_NO_PARALLEL.add(machine)) return;
        PeWarn.LOG.warn("Spectral AMPLIFY_FIRST could not read this batch's parallel count ("
            + (machine == null ? "no machine" : machine.getClass().getName())
            + "); paid as PE_SPECTRAL_PARALLEL_FIRST instead.");
    }

    /**
     * The count a settlement may hand its formula, after the three decisions every boundary owes - or {@code 0}, which is
     * {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}, when it has none to hand.
     *
     * <p><b>The three decisions, in this order.</b> An order that needs no count must not read one:
     * {@link PeSpectralRule#amplifyFirst()} is false for the historical order and for the linear red-matter row, and that is
     * the default configuration, so the rule is asked before the number is looked at. A positive count is the answer. Zero or
     * a negative one is <em>not</em> a substitute for an unknown - the formula reads it as the historical total, which is a
     * real answer - and paying it silently would make a player's {@code AMPLIFY_FIRST} switch look broken on exactly the
     * machines that never told us their count, so {@link #pe$warnNoParallel} says so once per machine.</p>
     *
     * <p><b>Why one method.</b> The batch settle ({@code PeGtSpectralBatchMixin}), the Eye of Harmony completion
     * ({@code PeGtHarmonyModuleMixin}) and the wide lanes' settlement ({@code PeBatchOutputs.pe$settleParallel}) answered these
     * three decisions in three private copies. Only <em>where the number comes from</em> differs between them, so only that is
     * left at each call site, and the decisions live here where a fourth boundary cannot quietly disagree with them.</p>
     */
    public static long pe$needParallel(PeSpectralRule rule, long parallel, Object machine) {
        if (rule == null || !rule.amplifyFirst()) return 0L;
        if (parallel > 0L) return parallel;
        pe$warnNoParallel(machine);
        return 0L;
    }

    /**
     * The same decisions for a count a wide lane holds as a {@code BigInteger}.
     *
     * <p>Only the width differs: a batch is bounded by an {@code int} while a wide lane's count is not, so a count above
     * {@link Long#MAX_VALUE} saturates instead of wrapping through {@code longValue()} into a negative or a small positive
     * number the formula would pay as a wrong total. A saturated count is only ever a lower bound, and an amount that is
     * consequently not a multiple of it is refused the split and paid the historical total with one line naming the
     * division, so saturation cannot pay a wrong total either - it can only decline the split.</p>
     */
    public static long pe$needParallel(PeSpectralRule rule, BigInteger parallel, Object machine) {
        if (parallel != null && parallel.signum() > 0) {
            return pe$needParallel(rule, parallel.min(LONG_MAX).longValue(), machine);
        }
        return pe$needParallel(rule, 0L, machine);
    }

    /**
     * The logger, built on first use.
     *
     * <p>A holder class so that a settlement which never falls back never pays for a {@code LogManager} lookup, and
     * so that the unit-test JVM - which loads this class for its arithmetic - does not initialise one either unless a
     * fallback actually happens.</p>
     */
    private static final class PeWarn {
        private static final org.apache.logging.log4j.Logger LOG =
            org.apache.logging.log4j.LogManager.getLogger("ProjectE");
    }
}
