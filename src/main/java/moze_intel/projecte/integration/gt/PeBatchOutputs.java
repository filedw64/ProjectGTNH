package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Iterator;
import java.util.function.ObjIntConsumer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

/** Persistable completion ledger: memory scales with output identities, never with parallel count. */
public final class PeBatchOutputs {
    private final Map<Key, Entry> items = new LinkedHashMap<>();
    private final Map<Key, Entry> fluids = new LinkedHashMap<>();
    /** What the latest {@link #convertHotIngots} wrote into {@link #fluids}; see {@link #convertedMelt()}. */
    private BigInteger melt = BigInteger.ZERO;
    private static final class Key {
        final Object type;
        final int damage;
        final NBTTagCompound tag;
        Key(Object type, int damage, NBTTagCompound tag) {
            this.type = type; this.damage = damage;
            this.tag = tag == null ? null : (NBTTagCompound) tag.copy();
        }
        @Override public int hashCode() { return 31 * (31 * System.identityHashCode(type) + damage)
            + (tag == null ? 0 : tag.hashCode()); }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return type == key.type && damage == key.damage && java.util.Objects.equals(tag, key.tag);
        }
    }
    private static final class Entry {
        ItemStack item;
        FluidStack fluid;
        BigInteger amount = BigInteger.ZERO;
    }
    public void add(ItemStack item, BigInteger amount) {
        if (item == null || amount.signum() <= 0) return;
        Key key = new Key(item.getItem(), item.getItemDamage(), item.getTagCompound());
        Entry entry = items.get(key);
        if (entry == null) { entry = new Entry(); entry.item = item.copy(); entry.item.stackSize = 1; items.put(key, entry); }
        entry.amount = entry.amount.add(amount);
    }
    public void add(FluidStack fluid, BigInteger amount) {
        if (fluid == null || amount.signum() <= 0) return;
        Key key = new Key(fluid.getFluid(), 0, fluid.tag);
        Entry entry = fluids.get(key);
        if (entry == null) { entry = new Entry(); entry.fluid = fluid.copy(); entry.fluid.amount = 1; fluids.put(key, entry); }
        entry.amount = entry.amount.add(amount);
    }
    public void add(ItemStack[] stacks, FluidStack[] liquids) {
        if (stacks != null) for (ItemStack stack : stacks) if (stack != null && stack.stackSize > 0) {
            Key key = new Key(stack.getItem(), stack.getItemDamage(), stack.getTagCompound());
            Entry entry = items.get(key);
            if (entry == null) { entry = new Entry(); entry.item = stack.copy(); entry.item.stackSize = 1; items.put(key, entry); }
            entry.amount = entry.amount.add(BigInteger.valueOf(stack.stackSize));
        }
        if (liquids != null) for (FluidStack fluid : liquids) if (fluid != null && fluid.amount > 0) {
            Key key = new Key(fluid.getFluid(), 0, fluid.tag);
            Entry entry = fluids.get(key);
            if (entry == null) { entry = new Entry(); entry.fluid = fluid.copy(); entry.fluid.amount = 1; fluids.put(key, entry); }
            entry.amount = entry.amount.add(BigInteger.valueOf(fluid.amount));
        }
    }
    /** Ledger rows across both channels - the count the batch timing line prints, and nothing else reads it. */
    public int rows() {
        return items.size() + fluids.size();
    }
    public BigInteger itemAmount() {
        BigInteger total = BigInteger.ZERO;
        for (Entry entry : items.values()) total = total.add(entry.amount);
        return total;
    }
    /**
     * The millibuckets the latest {@link #convertHotIngots} call wrote into the fluid channel, or {@code 0} when that call
     * wrote none.
     *
     * <p><b>Why a second answer beside the consumed count.</b> How many rows were consumed and how much volume they became
     * are different quantities, and neither is derivable from the other: the form mapping pays 144 mB for an ingot and 16
     * for a nugget ({@link PeHotIngotConversion}, not a constant this class may repeat), and one batch holds both. A
     * diagnostic that printed {@code consumed * 144} was therefore nine times too large on a nugget row and meaningless on a
     * mixed one.
     *
     * <p><b>Why the figure is summed here and not at the call site.</b> The rows are the rewrite's own output:
     * {@link PeHotIngotConversion#convertEntry} computed each row's volume once, as it wrote it, so adding those rows up is
     * the written amount itself - no form mapping is consulted a second time and no row of an earlier tick can be counted
     * in, since the sum is taken before {@link #merge} hands them to the channel.
     *
     * <p><b>Every call resets it, including a call that converted nothing</b>, so it always answers for the call just made
     * and never for a previous one. It reports a call and is not data of the ledger: it is neither saved nor merged.
     */
    public BigInteger convertedMelt() {
        return melt;
    }
    public boolean isEmpty() { return items.isEmpty() && fluids.isEmpty(); }
    public boolean hasFluids() { return !fluids.isEmpty(); }
    /**
     * Apply the spectral formula of the given rule to every ledger row, exactly once per row, with this ledger's
     * parallel count.
     *
     * <p>The rule is passed in rather than looked up here: this ledger has no machine reference, so the caller
     * that owns the controller asks {@link PeCelestialModules#spectralRule} and hands the answer down - role,
     * exponent and order together, so every row of one settlement is paid with the same formula even if the panel
     * moves mid-tick. Since the ledger rows are per output identity, applying one formula in one pass keeps the bonus
     * from compounding, and a null rule (no spectral hatch) leaves every amount exactly as it was.
     *
     * <p><b>Why the count arrives as a parameter.</b> The rows hold the batch total, {@code perCopy * P}, and
     * {@link MTEHatchProjectEBase#PE_SPECTRAL_AMPLIFY_FIRST} can only pay one copy by dividing that factor back out -
     * so the number must come from the caller that counted the batch. Threading it through here is what makes the two
     * wide-lane ledgers ({@code PeBigRecipeHelper}, {@code PeGtDivergenceMixin}) settle the same numbers as the batch
     * settle and the Eye of Harmony, which have always reported their own count; before this overload existed both of
     * them amplified at the historical order whatever the panel said.
     */
    public void amplify(PeSpectralRule rule, long parallel) {
        if (rule == null) return;
        // The rule and parallel factor are fixed for this invocation. Equal amounts across identities/channels
        // therefore share one exact result; discard the cache at the end of this settlement.
        final Map<BigInteger, BigInteger> amplified = new java.util.HashMap<>();
        for (Entry entry : items.values()) entry.amount = amplified.computeIfAbsent(entry.amount,
            amount -> PeSpectralOutputs.amplified(amount, rule, parallel));
        for (Entry entry : fluids.values()) entry.amount = amplified.computeIfAbsent(entry.amount,
            amount -> PeSpectralOutputs.amplified(amount, rule, parallel));
    }

    /**
     * The same settlement for a ledger whose caller holds no batch, i.e. at
     * {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}.
     *
     * <p>Deliberately a delegation to {@code amplify(rule, 0L)} and not a second formula: {@code parallel <= 0} is the
     * arithmetic layer's own spelling of the historical order, so this overload cannot pay a number different from the
     * one this class paid before the count existed - it is the identical call with the identical argument.
     */
    public void amplify(PeSpectralRule rule) {
        amplify(rule, 0L);
    }

    /**
     * The count to hand {@link #amplify(PeSpectralRule, long)}, or {@code 0} for a settlement that has none - plus a
     * log line when the order in force needed one.
     *
     * <p><b>What is decided here and what is not.</b> Nothing, and that is the point: the three decisions (does the order in
     * force need a count at all, is the count usable, report a missing one once per machine) and the saturation a count above
     * {@link Long#MAX_VALUE} needs all live in that one method, which the batch settle and the Eye of Harmony completion call
     * too. Only <em>where the count comes from</em> is per boundary, and for a wide lane that is a {@code BigInteger}.
     */
    public static long pe$settleParallel(PeSpectralRule rule, BigInteger parallel, Object machine) {
        return PeSpectralOutputs.pe$needParallel(rule, parallel, machine);
    }
    /**
     * Rewrite every hot-ingot row of the item channel into the form the given module asks for, in place.
     *
     * <p><b>Why this counterpart is needed.</b> A settlement splits one output identity at
     * {@link PeSpectralOutputs#ONE_ROW}: what an {@code int} can carry goes into the machine's output array, and the rest
     * stays here as a {@code BigInteger} (see {@code PeSpectralOutputs.items:237-242}). The array half is rewritten by
     * {@link PeHotIngotConversion#convert} before it is installed, so without this the two halves of one batch would leave
     * as different forms - part molten metal, the remainder a hot ingot - and the ME output bus takes whatever it is
     * offered, because its capacity cannot be read at all (see {@link PeSpectralSpaceGate}). The rows here are also not
     * all from one settlement: what an earlier tick could not deliver is still queued, so rewriting at the delivery point
     * covers the old remainder with the same code as the fresh one.
     *
     * <p><b>Why the judgement does not live here.</b> Which row is a hot ingot, whether its material has the target form
     * and how much metal an amount of it becomes are {@link PeHotIngotConversion}'s answers, and they are the same answers
     * the array path gets. Testing the {@code ingotHot} prefix or multiplying by 144 mB here would be a second source of
     * truth, silently drifting from the first.
     *
     * <p><b>What is conserved.</b> A row is removed only after its target has been written to the collector, and the
     * amount is a {@code BigInteger} on both sides - {@code k} hot ingots become {@code k} cooled ingots or the same
     * {@code k} ingots' worth of molten metal, one volume per unit taken from the form mapping in
     * {@link PeHotIngotConversion} rather than from a constant written here - with no width to truncate at. A row whose
     * material has no target form is left exactly as it was, which is also why a second call finds nothing to do: the
     * rewritten identity is no longer a hot ingot, so no row is dropped by a caller that asks twice.
     *
     * @return the total amount of hot ingots this call consumed, or {@code null} when it rewrote nothing - the same
     *         "did anything move" answer the ledger needs before it reports, and one line of evidence for the caller. How
     *         much volume that count became is {@link #convertedMelt()}, which this call answers on every exit.
     */
    public BigInteger convertHotIngots(PeHotIngotConversion.Mode mode) {
        // Reset before the first exit: the figure belongs to the call being made, and a call that converts nothing has to
        // answer 0 rather than the volume of the conversion before it.
        melt = BigInteger.ZERO;
        if (mode == null || items.isEmpty()) return null;
        final PeBatchOutputs targets = new PeBatchOutputs();
        final List<Entry> rewritten = new ArrayList<>();
        BigInteger consumed = null;
        for (Entry entry : items.values()) {
            if (!PeHotIngotConversion.convertEntry(mode, entry.item, entry.amount, targets)) continue;
            rewritten.add(entry);
            consumed = consumed == null ? entry.amount : consumed.add(entry.amount);
        }
        if (consumed == null) return null;
        // The volume of the rows this call wrote, summed from the rows themselves and read before the merge below adopts
        // them: convertEntry already decided each one's mB as it wrote it, so this adds up the written amount instead of
        // deriving a second one from the consumed count - which has no single factor once a batch holds nuggets and ingots.
        for (Entry row : targets.fluids.values()) melt = melt.add(row.amount);
        // Every row is judged before any is removed, and the removals precede the merges: an exception thrown by the
        // material lookup therefore leaves the queue exactly as it was, instead of dropping a row that was taken out
        // before its target was in place.
        items.values().removeAll(rewritten);
        merge(items, targets.items);
        merge(fluids, targets.fluids);
        return consumed;
    }

    void pe$copyChannelTo(PeBatchOutputs target, boolean itemsOnly) {
        if (itemsOnly) {
            for (Entry entry : items.values()) target.add(entry.item, entry.amount);
        } else {
            for (Entry entry : fluids.values()) target.add(entry.fluid, entry.amount);
        }
    }

    // Holo Inventory's item Count and Forge's FluidStack amount are signed integers.
    private static final BigInteger MAX_DISPLAY_AMOUNT = BigInteger.valueOf(Integer.MAX_VALUE);

    public void pe$forEachItem(ObjIntConsumer<ItemStack> consumer) {
        for (Entry entry : items.values()) {
            consumer.accept(entry.item.copy(), entry.amount.min(MAX_DISPLAY_AMOUNT).intValue());
        }
    }

    public void pe$forEachFluid(ObjIntConsumer<FluidStack> consumer) {
        for (Entry entry : fluids.values()) {
            consumer.accept(entry.fluid.copy(), entry.amount.min(MAX_DISPLAY_AMOUNT).intValue());
        }
    }

    public void merge(PeBatchOutputs other) {
        merge(items, other.items); merge(fluids, other.fluids);
    }
    private static void merge(Map<Key, Entry> target, Map<Key, Entry> source) {
        for (Map.Entry<Key, Entry> row : source.entrySet()) {
            Entry existing = target.get(row.getKey());
            if (existing == null) target.put(row.getKey(), row.getValue());
            else existing.amount = existing.amount.add(row.getValue().amount);
        }
    }
    public void deliver(MTEHatchProjectEBase hatch) {
        for (Iterator<Entry> it = items.values().iterator(); it.hasNext();) {
            Entry entry = it.next();
            if (hatch.pe$storeBulk(entry.item, entry.amount)) it.remove();
        }
        final MTEHatchOutputMEPort port = hatch.pe$meOutputHatchPortIfAny();
        if (port != null) for (Iterator<Entry> it = fluids.values().iterator(); it.hasNext();) {
            Entry entry = it.next();
            if (port.pe$storeBulk(entry.fluid, entry.amount)) it.remove();
        }
    }
    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("items", saveEntries(items)); tag.setTag("fluids", saveEntries(fluids));
        return tag;
    }
    private static NBTTagList saveEntries(Map<Key, Entry> map) {
        NBTTagList list = new NBTTagList();
        for (Entry entry : map.values()) {
            NBTTagCompound tag = new NBTTagCompound();
            if (entry.item != null) entry.item.writeToNBT(tag); else entry.fluid.writeToNBT(tag);
            tag.setByteArray("peAmount", entry.amount.toByteArray()); list.appendTag(tag);
        }
        return list;
    }
    public static PeBatchOutputs load(NBTTagCompound tag) {
        PeBatchOutputs ledger = new PeBatchOutputs();
        ledger.read(tag.getTagList("items", 10), true); ledger.read(tag.getTagList("fluids", 10), false);
        return ledger;
    }
    private void read(NBTTagList list, boolean item) {
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            byte[] bytes = tag.getByteArray("peAmount");
            if (bytes.length == 0) continue;
            Entry entry = new Entry(); entry.amount = new BigInteger(bytes);
            if (entry.amount.signum() <= 0) continue;
            if (item) {
                entry.item = ItemStack.loadItemStackFromNBT(tag);
                if (entry.item != null) items.put(new Key(entry.item.getItem(), entry.item.getItemDamage(),
                    entry.item.getTagCompound()), entry);
            } else {
                entry.fluid = FluidStack.loadFluidStackFromNBT(tag);
                if (entry.fluid != null) fluids.put(new Key(entry.fluid.getFluid(), 0, entry.fluid.tag), entry);
            }
        }
    }
}
