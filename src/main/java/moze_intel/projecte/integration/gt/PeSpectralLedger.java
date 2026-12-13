package moze_intel.projecte.integration.gt;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/**
 * The record of which output arrays already carry the spectral bonus, by identity.
 *
 * <p><b>Why the bonus needs a record at all.</b> {@link PeSpectralOutputs} applies the formula to whatever array it is
 * handed, so applying it twice compounds the bonus: the red-matter multiplier or pan-galactic exponent
 * would be applied to already boosted output. The settlement sits between GregTech's recipe logic and its delivery, and the same array
 * is offered to it more than once: the mixins settle from {@code checkProcessing}, {@code checkRecipe} and
 * {@code runMachine}, a controller keeps an unfinished batch in its own fields, and {@code loadNBTData} rebuilds the
 * arrays from a save. A boolean, or one remembered array, answers "was the last one paid", which is not the question: a
 * batch that is re-installed after a different one was settled in between would be forgotten and paid again. So every
 * array whose amounts are final is remembered here, and each boundary asks "is <em>this</em> array paid?".</p>
 *
 * <p><b>Identity, and why arrays key a {@link WeakHashMap}.</b> An array does not override
 * {@link Object#equals(Object)}, so {@code key.equals(other)} is {@code key == other}, and an array's own
 * {@link Object#hashCode()} is the identity hash its allocation gave it: two arrays holding equal stacks are two keys,
 * and one array is one key however its contents change afterwards. That is exactly the granularity the bonus needs -
 * one amplification per array, never per content and never per machine.</p>
 *
 * <p><b>Bounded, and readable from more than one thread.</b> Keys are weak, so an entry disappears with the array itself,
 * and GregTech allocates a fresh output array per recipe and drops it after delivery: the record is proportional to the
 * batches in flight, not to the batches a server ever ran. {@link #size()} counts the live entries, because a
 * {@code WeakHashMap} expunges stale entries whenever it is touched. There is deliberately no cap - expiring a live claim
 * would let a live batch be paid a second time, which is the one failure this class exists to prevent. Each operation
 * takes a single monitor, so a claim is atomic between the server thread and any machine tick that runs beside it, and no
 * method holds that monitor while calling out.</p>
 *
 * <p><b>What a claim means, and what it must never mean.</b> A claim says "the amounts in this array are final". A
 * settlement therefore claims the raw array before amplifying it and the amplified array after, so a second read of
 * either one is refused. An array that no formula was applied to must never be claimed: a claim buys that array for the
 * rest of its life, so claiming one that still owes its bonus would withhold it silently. That is why
 * {@link #claimItems} and {@link #claimFluids} are only reached once the rule is known to be non-null - with no spectral
 * hatch there is nothing to pay and nothing to record.</p>
 */
public final class PeSpectralLedger {

    /**
     * The record the game uses. Every settlement boundary - both mixins, the reload and the space gate - claims through
     * this one instance, so the answer cannot depend on which hook a batch happened to reach first.
     */
    public static final PeSpectralLedger SHARED = new PeSpectralLedger();

    /** Claimed arrays, weakly keyed; the value never references its key, so no entry can pin its own array. */
    private final Map<Object, Boolean> claimed = new WeakHashMap<>();
    /** The one monitor; {@link WeakHashMap} is not thread-safe and no compound operation is exposed. */
    private final Object lock = new Object();
    /**
     * Exact amounts a settlement could not hand to a stack, weakly keyed by the machine that owes them.
     *
     * <p>Beside the claims and never inside them: a claim answers "is this array paid", this answers "what is still
     * owed", and one map for both would make {@link #size()} report arrays it never saw.</p>
     */
    private final Map<Object, PeBatchOutputs> overflow = new WeakHashMap<>();

    /**
     * A record of its own; the game wants {@link #SHARED}.
     *
     * <p>It exists so a test can claim and drop arrays without a claim made by one test deciding the answer of the
     * next.</p>
     */
    public PeSpectralLedger() {}

    /** Claims an item output array; see {@link #claim(Object)} for the meaning of the answer. */
    public boolean claimItems(ItemStack[] array) {
        return claim(array);
    }

    /** Claims a fluid output array; see {@link #claim(Object)} for the meaning of the answer. */
    public boolean claimFluids(FluidStack[] array) {
        return claim(array);
    }

    /**
     * Whether an item output array was claimed before.
     *
     * <p>{@code null} answers {@code true}: an absent array owes nothing, and "there is nothing to settle" is the same
     * answer the caller gives itself when it sees one.</p>
     */
    public boolean isClaimedItems(ItemStack[] array) {
        return isClaimed(array);
    }

    /** Whether a fluid output array was claimed before; the {@code null} rule of {@link #isClaimedItems} applies. */
    public boolean isClaimedFluids(FluidStack[] array) {
        return isClaimed(array);
    }

    /** The number of arrays still claimed, i.e. still referenced; stale entries were already dropped by the map. */
    public int size() {
        synchronized (lock) {
            return claimed.size();
        }
    }

    /** Forgets every claim. Only a test has a use for this; the game never does. */
    public void clear() {
        synchronized (lock) {
            claimed.clear();
            overflow.clear();
        }
    }

    /**
     * The amounts {@code target} still owes, or {@code null} when it owes none.
     *
     * <p>Deliberately not creating: the common path is a machine with nothing queued, and it must pay one weak-map
     * read rather than an allocation per tick. The ledger that comes back is owned by the settling thread for the
     * duration of that settlement - {@link PeBatchOutputs} holds no lock of its own.</p>
     */
    public PeBatchOutputs overflowOf(Object target) {
        if (target == null) return null;
        synchronized (lock) {
            return overflow.get(target);
        }
    }

    /**
     * The overflow ledger of one machine, created on first use.
     *
     * <p>Only a settlement that already found a rule reaches this, so a machine without a spectral hatch never
     * allocates one. The entry is weak like a claim: a broken machine takes its queued amounts with it, and the
     * amounts are per output identity instead of per unit, so the ledger stays proportional to the product types a
     * machine makes and not to how much of them it owes.</p>
     */
    public PeBatchOutputs overflowFor(Object target) {
        if (target == null) return new PeBatchOutputs();
        synchronized (lock) {
            PeBatchOutputs existing = overflow.get(target);
            if (existing == null) {
                existing = new PeBatchOutputs();
                overflow.put(target, existing);
            }
            return existing;
        }
    }

    /**
     * @return {@code true} the first time this array is seen and {@code false} for every later call with it, and
     *         {@code false} for {@code null} - i.e. "yes for exactly one caller, so amplify at most once".
     */
    private boolean claim(Object array) {
        if (array == null) return false;
        synchronized (lock) {
            return claimed.put(array, Boolean.TRUE) == null;
        }
    }

    private boolean isClaimed(Object array) {
        if (array == null) return true;
        synchronized (lock) {
            return claimed.containsKey(array);
        }
    }
}
