package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import appeng.api.AEApi;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IItemList;
import moze_intel.projecte.mixins.ae2.PeGtFluidLedgerAccess;
import net.minecraftforge.fluids.FluidStack;

import appeng.me.helpers.AENetworkProxy;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.common.tileentities.machines.MTEHatchOutputME;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 5 of {@link HatchRole}: the host's fluid output goes into the ME network.
 *
 * <p>A real, unregistered {@link MTEHatchOutputME} owned by {@link MTEHatchProjectEBase}, sharing its block, its base
 * tile and its AE2 node, and never ticked by GT - the host ticks it from {@code onPostTick} ({@link #pe$tick}). It is
 * <b>not</b> the {@code MTEHatchOutputME} a player places: that block is the host, and one block cannot be two MTEs.</p>
 *
 * <p><b>Two hard blockers in the parent, and how each is answered.</b></p>
 * <ol>
 * <li>{@code MTEHatchOutputME.getProxy()} (:416-432) only builds a proxy when
 * {@code getBaseMetaTileEntity() instanceof IGridProxyable}. The tile this port is attached to is
 * {@link MTEHatchProjectEBase#pe$tileView}, a forwarding view that is not an {@code IGridProxyable}, so the parent would
 * answer {@code null} for ever and {@code onFirstTick} (:134-137, {@code getProxy().onReady()}) would throw. This class
 * therefore overrides {@link #getProxy()} and returns the host's proxy
 * ({@link MTEHatchProjectEBase#getProxy()}, waiting for the host's tile). One block has one ME node: the host's node is
 * created against the host MTE, which is the {@code IGridProxyable} AE2 knows
 * ({@code BaseMetaTileEntity.java:2129-2141} delegates to its MTE), so a second node here would be a second channel -
 * and {@code AENetworkProxy.onReady()} (:108-119) is idempotent, it only flags readiness and asks for the node.</li>
 * <li>{@code MTEHatchOutputME.getRequest()} (:326-329) casts the base tile entity to {@code IActionHost} and is private,
 * so the cast cannot be intercepted here. The view the host hands us therefore implements
 * {@code IActionHost} as well ({@link MTEHatchProjectEBase#pe$tileView}); the cast now lands on that view, and its
 * {@code getActionableNode()} forwards to the real {@code BaseMetaTileEntity}
 * ({@code BaseMetaTileEntity.java:2123-2126}), i.e. the action source names the host block - which is the machine AE2
 * sees in the grid.</li>
 * </ol>
 *
 * <p><b>Persistence lives in a sub tag.</b> The parent writes {@code cachedFluids}, {@code lockedFluids},
 * {@code additionalConnection}, {@code baseCapacity} and {@code hadCell} at the top level of whatever tag it is given
 * (:577-606), and {@code saveNBTData} ends with {@code getProxy().writeToNBT(aNBT)} - a key named {@value #NBT_PROXY}.
 * The host therefore hands the port its own compound ({@link MTEHatchProjectEBase#NBT_ME_OUTPUT_HATCH}), and this class
 * drops that one key afterwards: the node is the host's and the host writes it at its own top level
 * ({@link MTEHatchProjectEBase#saveNBTData}), so a second copy would only be read back into a live node, which
 * {@code GridNode.loadFromNBT} refuses ({@code GridNode.java:308-319}, "Loading data after part of a grid").</p>
 *
 * <p><b>Switched off is not the same as absent.</b> A port whose role is off stays in the host's list, so the host
 * structure keeps its slot, and every functional path here short-circuits ({@link HatchPort#functional()}): no fluid is
 * accepted, nothing is flushed and the block does not report itself active. The cached fluid is kept - it is the
 * player's, and switching a role off must not void it.</p>
 */
public class MTEHatchOutputMEPort extends MTEHatchOutputME implements HatchPort {

    /** The proxy key {@code AENetworkProxy} uses; the host owns that node, see the class doc. */
    public static final String NBT_PROXY = "proxy";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;

    private final Map<IAEFluidStack, BigInteger> pe$excess = new HashMap<>();

    private IItemList<IAEFluidStack> pe$ledger() {
        return ((PeGtFluidLedgerAccess) this).pe$fluidLedger();
    }

    void pe$collectStoredFluids(PeBatchOutputs contents) {
        for (IAEFluidStack entry : pe$ledger()) {
            contents.add(entry.getFluidStack(), BigInteger.valueOf(entry.getStackSize()));
        }
        for (Map.Entry<IAEFluidStack, BigInteger> entry : pe$excess.entrySet()) {
            contents.add(entry.getKey().getFluidStack(), entry.getValue());
        }
    }

    /** Keep GT's long ledger readable while the celestial tier retains the exact excess. */
    @Override
    public int tryFillAE(FluidStack fluid) {
        if (!functional() || fluid == null || fluid.amount <= 0) return 0;
        // 组网开启：流体进同频私有池，父类的 fluidCache 与它的 flush 整段不参与。这个端口从不 tick，所以这里<b>不</b>
        // 复用父类的 {@code canAcceptFluid() || lastInputTick == tickCounter} 判据——那个判据靠 tick 计数，在此恒不成立。
        if (pe$host.pe$nyarActive()) return pe$host.pe$nyarStoreFluid(fluid, true);
        if (super.fill(fluid, false) <= 0) return 0;
        final IAEFluidStack probe = AEApi.instance().storage().createFluidStack(fluid);
        if (probe == null) return 0;
        final IAEFluidStack entry = pe$ledger().findPrecise(probe);
        if (entry == null) {
            pe$ledger().add(probe);
            pe$drainCursor = null;
            return fluid.amount;
        }
        final long room = Long.MAX_VALUE - Math.max(0L, entry.getStackSize());
        final int accepted = pe$host instanceof MTEHatchPanGalactic
            ? fluid.amount : (int) Math.min(room, fluid.amount);
        final long stored = Math.min(room, accepted);
        entry.setStackSize(entry.getStackSize() + stored);
        if (accepted > stored) pe$excess.merge(probe.copy().setStackSize(1),
            BigInteger.valueOf(accepted - stored), BigInteger::add);
        return accepted;
    }

    public boolean pe$storeBulk(FluidStack fluid, BigInteger amount) {
        if (amount == null || amount.signum() <= 0 || !functional() || fluid == null) return false;
        if (pe$host.pe$nyarActive()) return pe$host.pe$nyarPool().pe$storeFluid(fluid, amount, false);
        final long first = amount.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
        if (!pe$storeBulk(fluid, first)) return false;
        final BigInteger rest = amount.subtract(BigInteger.valueOf(first));
        if (rest.signum() > 0) {
            final IAEFluidStack key = AEApi.instance().storage().createFluidStack(fluid).setStackSize(1);
            pe$excess.merge(key, rest, BigInteger::add);
        }
        pe$host.markDirty();
        return true;
    }

    public boolean pe$storeBulk(FluidStack fluid, long amount) {
        if (!functional() || fluid == null || amount <= 0) return false;
        if (pe$host.pe$nyarActive()) return pe$host.pe$nyarPool().pe$storeFluid(fluid, BigInteger.valueOf(amount), false);
        final IAEFluidStack probe = AEApi.instance().storage().createFluidStack(fluid);
        if (probe == null) return false;
        final IAEFluidStack live = pe$ledger().findPrecise(probe);
        if (live == null) {
            pe$ledger().add(probe.setStackSize(amount));
            pe$drainCursor = null;
        } else {
            final long fits = PeHatchArithmetic.fits(live.getStackSize(), amount);
            live.setStackSize(live.getStackSize() + fits);
            if (fits < amount) pe$excess.merge(probe.copy().setStackSize(1),
                BigInteger.valueOf(amount - fits), BigInteger::add);
        }
        pe$host.markDirty();
        return true;
    }

    private void pe$refill() {
        final java.util.Iterator<Map.Entry<IAEFluidStack, BigInteger>> entries = pe$excess.entrySet().iterator();
        while (entries.hasNext()) {
            final Map.Entry<IAEFluidStack, BigInteger> pending = entries.next();
            IAEFluidStack live = pe$ledger().findPrecise(pending.getKey());
            if (live == null) {
                pe$ledger().add(pending.getKey().copy().setStackSize(1));
                live = pe$ledger().findPrecise(pending.getKey());
                live.setStackSize(0);
            }
            final long room = Long.MAX_VALUE - Math.max(0L, live.getStackSize());
            final long moved = pending.getValue().min(BigInteger.valueOf(room)).longValue();
            live.setStackSize(live.getStackSize() + moved);
            final BigInteger rest = pending.getValue().subtract(BigInteger.valueOf(moved));
            if (rest.signum() == 0) entries.remove();
            else pending.setValue(rest);
        }
    }

    public MTEHatchOutputMEPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The most complete constructor of the parent, MTEHatchOutputME.java:109-111; it fixes the inventory at one slot
        // (the fluid storage cell of :190-263), which is why no slot count is passed here.
        super("pe.me_output_hatch", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.ME_OUTPUT_HATCH;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.ME_OUTPUT_HATCH);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchOutputMEPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the host's node

    /**
     * The host's proxy, never a second one: the block has one ME node, created against the host MTE
     * (see the class doc). {@code null} only while the host is not placed yet, which every caller of the parent already
     * treats as "offline" ({@code MTEHatchOutputME.isActive()} :458-461 and {@code flushCachedStack} :434-435).
     */
    @Override
    public AENetworkProxy getProxy() {
        return pe$host == null ? null : pe$host.getProxy();
    }

    // ---------------------------------------------------------------- fluid path

    /**
     * The parent's answer, gated: an inactive role accepts nothing, so the host machine keeps the fluid and simply has
     * one usable output less ({@code MTEMultiBlockBase.dumpFluid} :1532-1555 asks {@link #fill} and walks on).
     *
     * <p>A successful fill also arms the flush of the <b>next</b> host tick ({@link #pe$tick(long)}): this method is the
     * only place that knows the cache has something in it, and the parent's own gate would otherwise hold it back for up
     * to 41 ticks.</p>
     */
    @Override
    public int fill(FluidStack aFluid, boolean doFill) {
        if (!functional() || aFluid == null || aFluid.amount <= 0) return 0;
        // 组网开启：进池，不进父类的 fluidCache。返回"已交付量"而不动 aFluid——dumpFluid :1544-1551 按返回值扣减，
        // 父类 fill :159-164 的 doFill==false 支也是照 aFluid.amount 作答，两边语义一致。
        if (pe$host.pe$nyarActive()) return canStoreFluid(aFluid) ? pe$host.pe$nyarStoreFluid(aFluid, doFill) : 0;
        if (!doFill && super.fill(aFluid, false) <= 0) return 0;
        if (!doFill && !pe$host.pe$unboundedOutput()) {
            final IAEFluidStack probe = AEApi.instance().storage().createFluidStack(aFluid);
            final IAEFluidStack entry = probe == null ? null : pe$ledger().findPrecise(probe);
            if (entry != null) return (int) Math.min(aFluid.amount,
                Long.MAX_VALUE - Math.max(0L, entry.getStackSize()));
        }
        final int accepted = super.fill(aFluid, doFill);
        if (doFill && accepted > 0) pe$host.markDirty();
        if (GTHatchConfig.outputDebug()) pe$debugFill(aFluid, doFill, accepted);
        return accepted;
    }

    /** {@code dumpFluid} :1540-1542 skips an ME hatch that cannot take more; a switched off one can take nothing. */
    @Override
    public boolean canFillFluid() {
        return functional() && super.canFillFluid();
    }

    /**
     * <b>No cache limit: a bounded buffer is what stalls the production line, and not stalling it is this port's whole
     * job.</b> The parent's bound is real and closed - {@code MTEHatchOutputME.java:78-79} sets
     * {@code DEFAULT_CAPACITY = 128_000} into a {@code private long baseCapacity}, {@code getCacheCapacity()} (:279-285)
     * is private so it cannot be widened from here, and {@code canAcceptFluid()} itself is (:290-292)
     * {@code getCachedAmount() < getCacheCapacity()}. That one boolean is the gate of three separate paths:
     * {@code tryFillAE} (:312-324) only accumulates while {@code canAcceptFluid() || lastInputTick == tickCounter} and
     * otherwise returns 0, i.e. the machine keeps the fluid and the line backs up; {@code canFillFluid()} (:297-299)
     * builds on it, and {@code MTEMultiBlockBase.dumpFluid} (:1540-1542) skips a hatch that answers false; and void
     * protection reads it as a whole hatch worth of space ({@code VoidProtectionHelper.java:220-231} and :263-267 set
     * {@code tSpaceLeft = Integer.MAX_VALUE} when it is true). {@code canAcceptFluid()} is the only public seam in that
     * chain, so answering it here lifts all three at once.
     *
     * <p>What this buys is the item side's behaviour, unchanged in the network and unbounded in the cache: the parent's
     * {@code fluidCache} is an AE2 {@code IItemList} keyed by fluid, so repeats accumulate into one entry by long and
     * reach {@code Long.MAX_VALUE} instead of stopping at 128kL. Draining is still entirely the parent's:
     * {@code onPostTick} (:463-474) flushes once {@code tickCounter > lastOutputTick + 40}. Nothing else is bypassed -
     * {@link #fill} keeps the parent's {@code lockedFluids} filter (:141-157) and {@code canStoreFluid} keeps
     * {@code mMode == 10} (:168-187), so the fluid lock still decides what may enter; only the amount is unlimited.
     * {@code tryFillAE} is deliberately not overridden: the parent's cache-then-flush is the mechanism, the limit was
     * the only thing in the way.</p>
     *
     * <p>Switched off still means refused - {@link #functional()} is the outer gate of {@link #fill} and
     * {@link #canFillFluid}, so a role-off port takes nothing even though {@code lastInputTick == tickCounter} could
     * still let the parent's own gate through.</p>
     */
    @Override
    public boolean canAcceptFluid() {
        return functional();
    }

    /** Offline while the role is off; the parent's definition is "a proxy exists and is active" (:458-461). */
    @Override
    public boolean isActive() {
        return functional() && super.isActive();
    }

    // ---------------------------------------------------------------- tick, called by the host

    /**
     * The host's tick. A port is not the base tile's MTE, so GT never ticks it, and the parent's flush timing only works
     * if it is driven with the host's own absolute tick count: {@code MTEHatchOutputME.onPostTick} (:463-474) stores it
     * and flushes once the counter is more than 40 ticks ahead of the last output, and sets the block's active flag every
     * 20 ticks. Both are the parent's own semantics - this method only supplies the entry point.
     *
     * <p><b>Why the 40 tick gate is opened for one tick after a fill.</b> {@code flushCachedStack} (:434-451) ends with
     * {@code lastOutputTick = tickCounter} only when it really walked the cache, and {@code onPostTick} (:467) only calls
     * it while {@code tickCounter > lastOutputTick + 40}. After a flush the cache therefore sits untouched for 41 ticks,
     * i.e. fluid the machine handed over is invisible to the network for up to two seconds. The cache is unbounded here
     * ({@link #canAcceptFluid()}), so that delay never stalls the machine - it only delays the delivery, which is exactly
     * the thing this port exists for. {@code lastOutputTick} is package private in {@code gregtech.common.tileentities
     * .machines} and cannot be reached from this package, so the gate is opened through the field itself, once, on the
     * tick after a fill; a GT that renames it leaves {@link #PE_LAST_OUTPUT_TICK} {@code null} and the port falls back to
     * the parent's own 41 tick cadence, i.e. to the behaviour before this method existed.</p>
     *
     * <p>Nothing else is changed: the parent still does the insert, still republishes the active flag every 20 ticks, and
     * an idle hatch (nothing taken in since the last attempt) is not touched at all - the arming flag is cleared before
     * every attempt, so a hatch whose node is offline goes back to the parent's cadence instead of hammering AE2 every
     * tick. A switched off role returns on the first line, as everywhere else.</p>
     */
    private java.util.Iterator<IAEFluidStack> pe$drainCursor;
    private appeng.api.networking.security.BaseActionSource pe$fluidSource;

    public void pe$tick(long aTick) {
        if (!functional() || pe$host.pe$nyarActive() || getBaseMetaTileEntity() == null) return;
        super.onPostTick(getBaseMetaTileEntity(), aTick);
    }

    /** Called instead of the parent's unbounded flush, retaining its lock and active-state tick. */
    public void pe$drainBudget() {
        if (!functional() || pe$host.pe$nyarActive() || !isActive()) return;
        final AENetworkProxy proxy = getProxy();
        if (proxy == null) return;
        if (pe$fluidSource == null) pe$fluidSource = new appeng.api.networking.security.MachineSource(
            (appeng.api.networking.security.IActionHost) pe$host.getBaseMetaTileEntity());
        final long budget = GTHatchConfig.outputCacheFlushMillis() * 1000000L;
        final long started = System.nanoTime();
        final int limit = GTHatchConfig.outputCacheFlushTypes();
        int visited = 0;
        try {
            final appeng.api.storage.IMEMonitor<IAEFluidStack> monitor = proxy.getStorage().getFluidInventory();
            final appeng.api.networking.energy.IEnergySource energy = proxy.getEnergy();
            if (pe$drainCursor == null) pe$drainCursor = pe$ledger().iterator();
            while (pe$drainCursor.hasNext()) {
                final IAEFluidStack entry = pe$drainCursor.next();
                final BigInteger offered = BigInteger.valueOf(entry.getStackSize())
                    .add(pe$excess.getOrDefault(entry, BigInteger.ZERO));
                final IAEFluidStack request = entry.copy();
                moze_intel.projecte.integration.ae2.ExactAmounts.set(request, offered);
                final IAEFluidStack rest = monitor.injectItems(request, appeng.api.config.Actionable.MODULATE, pe$fluidSource);
                final BigInteger kept = moze_intel.projecte.integration.ae2.ExactAmounts.get(rest)
                    .max(BigInteger.ZERO).min(offered);
                if (kept.compareTo(offered) < 0) pe$host.markDirty();
                final long visible = kept.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
                entry.setStackSize(visible);
                final BigInteger excess = kept.subtract(BigInteger.valueOf(visible));
                if (excess.signum() == 0) pe$excess.remove(entry);
                else pe$excess.put(entry.copy().setStackSize(1), excess);
                if (entry.getStackSize() == 0) pe$drainCursor.remove();
                visited++;
                if ((limit > 0 && visited >= limit) || (budget > 0 && System.nanoTime() - started >= budget)) return;
            }
            pe$drainCursor = null;
        } catch (appeng.me.GridAccessException ignored) {
            // Nothing is removed until AE confirms insertion; retry after the grid returns.
        } catch (java.util.ConcurrentModificationException ignored) {
            pe$drainCursor = null;
        }
    }

    private void pe$refillEntry(IAEFluidStack live) {
        final BigInteger pending = pe$excess.get(live);
        if (pending == null) return;
        final long room = Long.MAX_VALUE - Math.max(0L, live.getStackSize());
        final long moved = pending.min(BigInteger.valueOf(room)).longValue();
        live.setStackSize(live.getStackSize() + moved);
        final BigInteger rest = pending.subtract(BigInteger.valueOf(moved));
        if (rest.signum() == 0) pe$excess.remove(live);
        else pe$excess.put(live.copy().setStackSize(1), rest);
    }

    // ---------------------------------------------------------------- diagnostics (GTHatchConfig#outputDebug)

    /** How often one distinct answer of this path is printed before it goes quiet; the item path uses the same rule. */
    private static final int PE_OUT_REPEATS = 3;
    /** After that, every this many-th occurrence of the same answer is printed again. */
    private static final int PE_OUT_INTERVAL = 200;
    /** Upper bound of the answer table, so a diagnostic cannot grow a map without limit on a long running server. */
    private static final int PE_OUT_MAX_KEYS = 16;
    /** One counter per distinct answer, keyed by the answer and never by the amount of fluid that produced it. */
    private static final Map<String, int[]> PE_OUT_SEEN = new HashMap<>();

    /**
     * <b>The one line that answers "did GregTech hand this port any fluid".</b> {@code fill} is the method
     * {@code MTEMultiBlockBase.dumpFluid} (:1544-1551) calls, so a line here is proof the host reached this port, and its
     * absence while the machine reads a different list is the proof it did not. {@code canFill} and {@code active} are
     * the two answers the same call would have given GT, and {@code inserted} is what the parent's cache actually took
     * ({@code tryFillAE} :312-324).
     *
     * <p>Only the real fill is reported: the {@code doFill == false} probe that {@code dumpFluid} runs first always
     * answers the full amount ({@code MTEHatchOutputME.fill} :159-164), so printing it would only double the lines.</p>
     */
    private void pe$debugFill(FluidStack aFluid, boolean doFill, int accepted) {
        if (!doFill) return;
        try {
            final boolean canFill = canFillFluid();
            final boolean active = isActive();
            final String answer = "fill|" + canFill + "|" + active + "|" + (accepted > 0);
            pe$debug(
                answer,
                "[PEOut] fluidHatch fill=" + (aFluid == null ? 0 : aFluid.amount)
                    + " canFill=" + canFill
                    + " active=" + active
                    + " inserted=" + accepted
                    + " fluid=" + (aFluid == null || aFluid.getFluid() == null ? "none" : aFluid.getFluid().getName()));
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the machine is told.
        }
    }

    /** Prints one answer the first {@value #PE_OUT_REPEATS} times, then every {@value #PE_OUT_INTERVAL}th of them. */
    private static void pe$debug(String answer, String line) {
        final int seen;
        synchronized (PE_OUT_SEEN) {
            int[] counter = PE_OUT_SEEN.get(answer);
            if (counter == null) {
                if (PE_OUT_SEEN.size() >= PE_OUT_MAX_KEYS) return;
                counter = new int[1];
                PE_OUT_SEEN.put(answer, counter);
            }
            seen = counter[0]++;
        }
        if (seen < PE_OUT_REPEATS || seen % PE_OUT_INTERVAL == 0) PELogger.logInfo(line);
    }

    // ---------------------------------------------------------------- persistence

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        // The node belongs to the host and is written at the host's top level; see the class doc for why a second copy
        // would be read back into a live node.
        aNBT.removeTag(NBT_PROXY);
        final NBTTagList excess = new NBTTagList();
        for (Map.Entry<IAEFluidStack, BigInteger> entry : pe$excess.entrySet()) {
            final NBTTagCompound saved = new NBTTagCompound();
            entry.getKey().writeToNBT(saved);
            saved.setByteArray("quantity", entry.getValue().toByteArray());
            excess.appendTag(saved);
        }
        aNBT.setTag("peFluidExcess", excess);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        // A tag written before the key was dropped would make the parent read the host's node a second time, so the key
        // goes before the parent sees the tag. The host calls this before it reads its own proxy, which is what keeps the
        // parent's pending-proxy stash pointing at the host's tag (AENetworkProxy.readFromNBT :131-143).
        aNBT.removeTag(NBT_PROXY);
        super.loadNBTData(aNBT);
        pe$excess.clear();
        pe$drainCursor = null;
        final NBTTagList excess = aNBT.getTagList("peFluidExcess", 10);
        for (int i = 0; i < excess.tagCount(); i++) {
            final NBTTagCompound saved = excess.getCompoundTagAt(i);
            final IAEFluidStack key = appeng.util.item.AEFluidStack.loadFluidStackFromNBT(saved);
            final byte[] encoded = saved.getByteArray("quantity");
            if (key == null || encoded.length == 0) continue;
            final BigInteger amount = new BigInteger(encoded);
            if (amount.signum() > 0) pe$excess.put(key.setStackSize(1), amount);
        }
        if (!pe$excess.isEmpty()) pe$refill();
    }
}
