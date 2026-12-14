package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicTank;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 66 of {@link HatchRole}: the <b>wireless send hatch</b> - the fluid half of the pair whose item half is
 * {@link MTEHatchWirelessSendPort}: {@code 25} tanks of {@code 12,800,000} mB each
 * ({@link MTEHatchDarkMatterSuper#PE_WIRELESS_SEND_HATCH_TANKS} × {@link #PE_TANK_SIZE}) that the block hands out
 * wirelessly to the <b>same</b> bound positions the item half delivers to - one shared binding, up to
 * {@link MTEHatchProjectEBase#PE_WIRELESS_MAX_TARGETS} targets, each with its own filter area (wave 26 D1/D2).
 *
 * <p><b>Why a subclass of {@code MTEHatchOutput}.</b> That family is what GregTech's fluid output path walks:
 * {@code MTEMultiBlockBase.dumpFluid} (:1532-1555) takes a {@code List<MTEHatchOutput>} and calls
 * {@code canStoreFluid} and {@code fill(FluidStack, boolean)} on each member. A subclass passes
 * {@code HatchRoles.pe$registerPortUnchecked}'s {@code case OUTPUT_HATCH}, which tests exactly this family
 * ({@code HatchRoles.java:344-378}, {@code port instanceof MTEHatchOutput}), so the block writes no list of its own.</p>
 *
 * <p><b>Why the tanks are overridden instead of used.</b> The parent is a <em>single</em>-tank hatch: one
 * {@code mFluid} of {@code getCapacity()} (:40, :108-128). Wave 25 asks for twenty-five tanks so the cache is the same
 * order as the manual input row, and the only honest way to get them is to answer the tank accessors from an array - a
 * single tank multiplied by 25 would be one fluid type, not twenty-five. The four methods GregTech's own output path
 * reaches ({@code canStoreFluid} unchanged, {@code fill(FluidStack, boolean)}, {@code getFluidAmount()},
 * {@code getTankInfo(ForgeDirection)}) are therefore answered here, and {@code mFluid} is deliberately never used: each
 * of the twenty-five tanks is a slot of {@link #pe$tanks}.</p>
 *
 * <p><b>Which targets are fluid containers.</b> In this GregTech version a fluid hatch is <em>not</em> an
 * {@link IFluidHandler} - {@code MetaTileEntity} does not implement it, and a hatch's fluid surface is
 * {@code MTEBasicTank.fill(FluidStack, boolean)}. So a bound position is accepted in three shapes, in this order:</p>
 * <ol>
 * <li>another hatch of this line - its role 65 manual tank row, looked up in that block's port map by
 * {@link HatchRole#MANUAL_FLUID_INPUT} so this class names no port type of another wave;</li>
 * <li>any {@link IFluidHandler} tile - Forge's own tanks and machines;</li>
 * <li>any other {@link MTEBasicTank} - a GregTech fluid hatch or a GregTech tank machine.</li>
 * </ol>
 * <p><b>Those three are the shapes this half can fill. The answers for everything else are not the same</b>, and the
 * difference is the user's rule for wave 25 D7, generalised to nine targets by {@link #pe$verdict}:</p>
 * <ul>
 * <li><b>a container, but not a fluid one</b> (a chest, an item bus) - this type is skipped for <b>that target</b> this
 * tick and <b>nothing is unbound</b>: the binding is shared with role 64, so a target the item half delivers into is a
 * legal binding, not a broken one;</li>
 * <li><b>no container at all</b> - the target is gone or was never usable: <b>that one target</b> is removed and both
 * caches keep their contents.</li>
 * </ul>
 * <p><b>That question is asked in exactly one place</b> - {@link WirelessSendBinder#pe$containerKinds}, which reports
 * both bits for the position - because two ports each answering "is this one of mine?" would let whichever looked first
 * remove a target the other half is still delivering into. A bound position whose chunk is not loaded is not gone either:
 * the port does nothing that tick and keeps the binding.</p>
 *
 * <p><b>The split is the item half's, literally</b>: per <b>fluid type</b>, over the targets that accept it, base share
 * plus a round-robin remainder ({@link PeWirelessSplit#pe$shareOf}), and a type no target accepts stays in the cache. The
 * filter compares the <b>fluid type only</b> (not NBT), which is the user's rule for the fluid page; grouping inside the
 * cache is by full {@link FluidStack#isFluidEqual} so two NBT variants of one fluid are two groups and neither can be
 * handed to a target as the other.</p>
 *
 * <p><b>Persistence is the host's</b>, for the same reason as on every port: nothing in the MTE NBT chain saves a port.
 * The host writes the twenty-five tanks into its own compound
 * ({@link MTEHatchProjectEBase#NBT_WIRELESS_SEND_HATCH}) through {@link #pe$writeToNBT}.</p>
 */
public class MTEHatchWirelessSendHatchPort extends MTEHatchOutput implements HatchPort {

    /** One tank of the cache: GT's own {@code MTEHatchInputHatch} tank size, and the manual row's ({@code 12,800,000}). */
    public static final int PE_TANK_SIZE = 12_800_000;
    /** The tank count the tag was written with: a block whose cache size changed reads its tanks at the right offsets. */
    public static final String NBT_TANK_COUNT = "tankCount";
    /** Non-empty tanks, one compound each: {@link #NBT_TANK} plus {@link #NBT_FLUID}. */
    public static final String NBT_TANKS = "tanks";
    public static final String NBT_TANK = "tank";
    public static final String NBT_FLUID = "fluid";

    /** This target's answer for this fluid: do nothing this tick, keep the binding. */
    private static final int PE_VERDICT_SKIP = 0;
    /** This target's answer for this fluid: it takes some of it. */
    private static final int PE_VERDICT_TAKE = 1;
    /** This target's answer: the position is loaded and is no container at all, so <b>this one</b> target goes. */
    private static final int PE_VERDICT_REMOVE = 2;

    /** The block this port belongs to: it holds the binding, and its active role set decides whether this port works. */
    private final MTEHatchProjectEBase pe$host;
    /** One slot per tank; a {@code null} slot is an empty tank. Never {@code mFluid} - see the class doc. */
    private final FluidStack[] pe$tanks;
    /** The rotating start of the remainder, advanced once per tick - see the item half's field of the same name. */
    private int pe$splitCursor;

    public MTEHatchWirelessSendHatchPort(MTEHatchProjectEBase host, int tankCount, int aTier, String[] aDescription) {
        // The per-block constructor of MTEHatchOutput (MTEHatchOutput.java:76-78): no meta tile id is burned, and the
        // inventory is empty on purpose - this port is a fluid cache with no container slot of its own.
        super("pe.wireless_send_hatch." + tankCount, aTier, 0, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$tanks = new FluidStack[Math.max(1, tankCount)];
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.WIRELESS_SEND_HATCH;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.WIRELESS_SEND_HATCH);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchWirelessSendHatchPort(pe$host, pe$tanks.length, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the cycle the host drives

    /**
     * One delivery round, run by the block from its own post-tick because GregTech never ticks a port (#GT-11). The early
     * returns are the same answers as on the item half and none of them changes state: an unbound block keeps its fluid for
     * the player to pump out by hand, an empty cache is not walked at all.
     */
    public void pe$tick(long aTick) {
        if (!functional()) return;
        if (pe$nothingToPush()) return;
        final MTEHatchProjectEBase host = pe$host;
        if (host == null || !host.pe$wirelessBound()) return;
        pe$splitCursor++;
        for (FluidStack proto : pe$distinctTypes()) {
            pe$deliverType(proto);
        }
    }

    /** The distinct fluids the cache holds right now, one {@code amount == 1} prototype each (full NBT equality). */
    private List<FluidStack> pe$distinctTypes() {
        final List<FluidStack> types = new ArrayList<>();
        for (int i = 0; i < pe$tanks.length; i++) {
            final FluidStack stack = pe$tanks[i];
            if (stack == null || stack.amount <= 0 || stack.getFluid() == null) continue;
            boolean known = false;
            for (int k = 0; k < types.size(); k++) {
                if (types.get(k)
                    .isFluidEqual(stack)) {
                    known = true;
                    break;
                }
            }
            if (known) continue;
            final FluidStack proto = stack.copy();
            proto.amount = 1;
            types.add(proto);
        }
        return types;
    }

    /** How much of that exact fluid the cache holds, in mB. */
    private int pe$countOf(FluidStack proto) {
        int total = 0;
        for (int i = 0; i < pe$tanks.length; i++) {
            final FluidStack stack = pe$tanks[i];
            if (stack == null || stack.amount <= 0) continue;
            if (!stack.isFluidEqual(proto)) continue;
            total += stack.amount;
        }
        return total;
    }

    /** Splits one fluid type over the targets that accept it; removals are applied last, because they shift the indices. */
    private void pe$deliverType(FluidStack proto) {
        final MTEHatchProjectEBase host = pe$host;
        final int bound = host.pe$wirelessTargetCount();
        final int total = pe$countOf(proto);
        if (bound <= 0 || total <= 0) return;
        final List<Integer> accepted = new ArrayList<>(bound);
        final List<Integer> removals = new ArrayList<>(0);
        for (int i = 0; i < bound; i++) {
            final int verdict = pe$verdict(i, proto);
            if (verdict == PE_VERDICT_REMOVE) {
                removals.add(i);
                continue;
            }
            if (verdict == PE_VERDICT_TAKE) accepted.add(i);
        }
        final int count = accepted.size();
        if (count > 0) {
            for (int k = 0; k < count; k++) {
                final int share = PeWirelessSplit.pe$shareOf(total, count, k, pe$splitCursor);
                if (share <= 0) continue;
                pe$move(accepted.get(k), proto, share);
            }
        }
        for (int k = removals.size() - 1; k >= 0; k--) {
            final int index = removals.get(k);
            PELogger.logWarn(
                "ProjectE wireless send hatch unbinding one target: the target at " + host.pe$wirelessWhereText(index)
                    + " is not a container; the cache keeps its fluid");
            host.pe$wirelessRemove(index);
        }
    }

    /** One target's answer for one fluid - the same four questions in the same order as the item half's. */
    private int pe$verdict(int index, FluidStack proto) {
        final MTEHatchProjectEBase host = pe$host;
        if (!host.pe$wirelessTargetLoaded(index)) return PE_VERDICT_SKIP;
        final TileEntity tile = host.pe$wirelessTargetTile(index);
        // "Is the target a container at all", never "is it one of mine": the binding is shared with role 64, so a target only
        // the item half can fill must leave it alone (see the class doc).
        final int kinds = WirelessSendBinder.pe$containerKinds(tile);
        if (kinds == 0) return PE_VERDICT_REMOVE;
        if ((kinds & WirelessSendBinder.PE_TARGET_CONTAINER_FLUIDS) == 0) {
            if (GTHatchConfig.debug()) {
                PELogger.logDebug(
                    "ProjectE wireless send hatch: the target at " + host.pe$wirelessWhereText(index)
                        + " takes no fluid; keeping the cache and the binding");
            }
            return PE_VERDICT_SKIP;
        }
        final PeWirelessFilter filter = host.pe$wirelessFilter(index);
        if (filter != null && !filter.pe$allowsFluid(proto)) return PE_VERDICT_SKIP;
        return pe$sinkOf(index, tile) != null ? PE_VERDICT_TAKE : PE_VERDICT_SKIP;
    }

    /**
     * Where fluid of one target actually goes, or {@code null} when there is nothing to write into <b>yet</b>. The MTE is
     * not the world's TileEntity, it hangs off the base tile: every class test here is made on
     * {@code getMetaTileEntity()} ({@code HatchRoles.pe$isProjectEHatch} :112-117), or a GT tank would never be recognised.
     */
    private Object pe$sinkOf(int index, TileEntity tile) {
        final IMetaTileEntity targetMte = tile instanceof IGregTechTileEntity
            ? ((IGregTechTileEntity) tile).getMetaTileEntity() : null;
        if (targetMte instanceof MTEHatchProjectEBase) {
            // Role 65 is lazy (#GT-06): a hatch that was just placed has no tank row yet, and waiting is the right answer
            // - dropping the binding because a port had not been built would lose it on every reload.
            final MetaTileEntity manual = ((MTEHatchProjectEBase) targetMte).pe$ports()
                .get(HatchRole.MANUAL_FLUID_INPUT);
            if (!(manual instanceof MTEBasicTank)) return null;
            // Symmetric with the item half, which hands pe$insert the port and lets it ask functional(): a row the
            // target's owner has switched off takes no fluid. Pushing straight into the tank would write a row that
            // host never reads back - the fluid would vanish into a port nothing serves.
            if (manual instanceof HatchPort && !((HatchPort) manual).functional()) return null;
            return manual;
        }
        if (tile instanceof IFluidHandler) return tile;
        return targetMte instanceof MTEBasicTank ? targetMte : null;
    }

    /** Moves at most {@code share} mB of that fluid into one target and subtracts exactly what it took from the cache. */
    private void pe$move(int index, FluidStack proto, int share) {
        final TileEntity tile = pe$host.pe$wirelessTargetTile(index);
        if (tile == null) return;
        final Object sink = pe$sinkOf(index, tile);
        if (sink == null) return;
        final int available = Math.min(share, pe$countOf(proto));
        if (available <= 0) return;
        final FluidStack payload = proto.copy();
        payload.amount = available;
        final int taken = sink instanceof IFluidHandler
            ? ((IFluidHandler) sink).fill(ForgeDirection.UNKNOWN, payload, true)
            : ((MTEBasicTank) sink).fill(payload, true);
        if (taken <= 0) return;
        pe$takeFromCache(proto, taken);
    }

    /** Removes {@code amount} mB of that exact fluid from the cache, tank by tank. */
    private void pe$takeFromCache(FluidStack proto, int amount) {
        int left = amount;
        boolean moved = false;
        for (int i = 0; i < pe$tanks.length && left > 0; i++) {
            final FluidStack stack = pe$tanks[i];
            if (stack == null || stack.amount <= 0) continue;
            if (!stack.isFluidEqual(proto)) continue;
            final int taken = Math.min(left, stack.amount);
            stack.amount -= taken;
            left -= taken;
            if (stack.amount <= 0) pe$tanks[i] = null;
            moved = true;
        }
        if (moved) markDirty();
    }

    private boolean pe$nothingToPush() {
        for (int i = 0; i < pe$tanks.length; i++) {
            if (pe$tanks[i] != null && pe$tanks[i].amount > 0) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- the twenty-five tanks

    /**
     * The whole cache in milli-buckets - {@code PE_TANK_SIZE * pe$tanks.length} - which is <b>the same measurement
     * {@link #getFluidAmount()} answers</b>, and that agreement is the entire point of this method.
     *
     * <p>GregTech subtracts one from the other to decide whether a fluid output hatch still has room:
     * {@code VoidProtectionHelper.calculateMaxFluidParallels} (:227) computes
     * {@code tSpaceLeft = tHatch.getCapacity() - tHatch.getFluidAmount()}, drops the hatch with
     * {@code if (tSpaceLeft <= 0) continue;} (:231) and re-enters only the hatches that are <em>empty and unrestricted</em>
     * ({@code if (tHatch.isEmptyAndAcceptsAnyFluid()) continue;}, :234, second pass :255-275, where it credits
     * {@code getCapacity()} in full). The parent needs no such care: it has one tank, so its {@code getCapacity()} (:40,
     * :108-128) and its {@code getFluidAmount()} are the same measurement and the subtraction is always the room left in
     * that one tank.</p>
     *
     * <p><b>Answering one tank here was a defect, not a matter of taste.</b> With {@code PE_TANK_SIZE} on this side and
     * the sum of {@link #pe$tanks} on the other, the subtraction turns negative the moment the cache holds more than
     * 12,800,000 mB - i.e. the moment the <em>first</em> tank fills. The hatch is then dropped by the first pass and not
     * rescued by the second ({@link #isEmptyAndAcceptsAnyFluid()} is false as soon as any tank carries fluid), parallels
     * come out 0, and the machine reports {@code GT5U.gui.text.fluid_output_full} and refuses to start - with twenty-four
     * empty tanks sitting behind it. Only the void-protection step reads this subtraction, so switching void protection
     * off made the very same cache work: that is the fingerprint of the bug, and it is also why it hides until a cache
     * has been used once.</p>
     *
     * <p>{@link #getTankInfo(ForgeDirection)} keeps answering {@link #PE_TANK_SIZE} <em>per tank</em> on purpose, and so
     * does {@link #fill}: those describe one tank each, while this method describes the hatch. Nothing in the output path
     * ({@code MTEMultiBlockBase.dumpFluid} :1532-1555, which only asks {@code canStoreFluid} and {@code fill}) reads this
     * number, so widening it changes no fill behaviour.</p>
     */
    @Override
    public int getCapacity() {
        // 25 x 12,800,000 = 320,000,000 for this line's row; the clamp only keeps a future, wider row from overflowing
        // into a negative capacity, which would reproduce the very symptom this method exists to fix.
        final long total = (long) PE_TANK_SIZE * pe$tanks.length;
        return total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    @Override
    public FluidStack getFillableStack() {
        return pe$tanks[0];
    }

    @Override
    public FluidStack setFillableStack(FluidStack aFluid) {
        pe$tanks[0] = aFluid;
        return aFluid;
    }

    @Override
    public FluidStack getDrainableStack() {
        return pe$tanks[0];
    }

    @Override
    public FluidStack setDrainableStack(FluidStack aFluid) {
        pe$tanks[0] = aFluid;
        return aFluid;
    }

    /** The whole cache: the parent answers its one tank, and a panel that shows a send hatch must show all of them. */
    @Override
    public int getFluidAmount() {
        int total = 0;
        for (int i = 0; i < pe$tanks.length; i++) {
            if (pe$tanks[i] != null && pe$tanks[i].amount > 0) total += pe$tanks[i].amount;
        }
        return total;
    }

    /**
     * The one method GregTech's fluid output path calls ({@code MTEMultiBlockBase.dumpFluid} :1543-1549): fill a stack of
     * the same fluid first, then the empty tanks, which is the arithmetic of the parent's single-tank {@code fill}
     * (:196-230) repeated over twenty-five slots.
     */
    @Override
    public int fill(FluidStack aFluid, boolean doFill) {
        if (aFluid == null || aFluid.getFluid() == null || aFluid.amount <= 0) return 0;
        if (!canStoreFluid(aFluid)) return 0;
        int left = aFluid.amount;
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < pe$tanks.length && left > 0; i++) {
                final FluidStack tank = pe$tanks[i];
                final boolean empty = tank == null || tank.amount <= 0;
                // Pass 0 tops up the tanks that already carry this fluid, pass 1 opens the empty ones: a second fluid type
                // must not be spread over tanks that could still hold more of the first.
                if (pass == 0 ? (empty || !tank.isFluidEqual(aFluid)) : !empty) continue;
                final int room = PE_TANK_SIZE - (empty ? 0 : tank.amount);
                if (room <= 0) continue;
                final int moved = Math.min(room, left);
                if (doFill) {
                    if (empty) {
                        pe$tanks[i] = aFluid.copy();
                        pe$tanks[i].amount = moved;
                    } else {
                        tank.amount += moved;
                    }
                }
                left -= moved;
            }
        }
        if (doFill && left < aFluid.amount) markDirty();
        return aFluid.amount - left;
    }

    @Override
    public FluidTankInfo[] getTankInfo(ForgeDirection side) {
        final FluidTankInfo[] info = new FluidTankInfo[pe$tanks.length];
        for (int i = 0; i < pe$tanks.length; i++) info[i] = new FluidTankInfo(pe$tanks[i], PE_TANK_SIZE);
        return info;
    }

    /**
     * How many tanks this cache carries. The length {@link #pe$tanks} was allocated with: the number this port was built
     * with ({@link MTEHatchDarkMatterSuper#PE_WIRELESS_SEND_HATCH_TANKS}), read back without allocating the array
     * {@link #getTankInfo} would answer - a page that walks all twenty-five tanks asks this once per sync, not once per
     * tank.
     */
    public final int pe$tankCount() {
        return pe$tanks.length;
    }

    /**
     * One tank by index, straight out of {@link #pe$tanks} and <b>ignoring the role switch</b> - the same reading role
     * 65's port offers ({@code MTEHatchManualFluidInputPort#pe$tank}). A {@code null} is an empty tank; an index outside
     * the cache is answered {@code null} rather than clamped into another tank.
     *
     * <p>This is the per-tank companion of the four whole-port readings above, not a second one: {@link #fill} spreads a
     * stack over every tank it fits in, {@link #getFluidAmount} is the sum of all twenty-five, and the
     * {@code getDrainableStack} family reaches tank 0 only. Only this pair addresses tank <i>i</i>, which is what a page
     * of twenty-five cells needs.</p>
     */
    public FluidStack pe$tank(int aIndex) {
        return aIndex < 0 || aIndex >= pe$tanks.length ? null : pe$tanks[aIndex];
    }

    /**
     * Writes one tank by index, ignoring the role switch - the write half of {@link #pe$tank(int)}, and the same
     * signature role 65's port answers.
     *
     * <p>The two edges belong here, so no caller has to restate them:</p>
     * <ul>
     * <li><b>A {@code null}, a stack with no fluid, or an amount of zero or less empties the tank</b>, and an empty tank
     * is stored as {@code null} rather than as a zero-amount stack - every reader in this class ({@link #fill},
     * {@link #pe$move}, {@link #pe$nothingToPush}, {@link #pe$writeToNBT}) treats {@code null} as "empty" and a
     * leftover zero stack would only have to be filtered out again.</li>
     * <li><b>No tank ever holds more than {@link #PE_TANK_SIZE}</b>: an amount above the cap is clamped down, the fluid
     * type is kept. A caller that already clipped its arithmetic (the pattern page does) is unaffected.</li>
     * </ul>
     *
     * <p>The stack is copied in: the port keeps its own instance, so nothing the caller still holds can be mutated
     * behind its back ({@link #fill} copies the same way when it opens a tank). An index outside the cache is ignored.
     * {@link #fill}/{@link #drain} stay the whole-port gestures - a bound target and GregTech's own output path use
     * those - and this method never sends anything by itself.</p>
     */
    public void pe$setTank(int aIndex, FluidStack aFluid) {
        if (aIndex < 0 || aIndex >= pe$tanks.length) return;
        if (aFluid == null || aFluid.getFluid() == null || aFluid.amount <= 0) {
            pe$tanks[aIndex] = null;
            markDirty();
            return;
        }
        final FluidStack stored = aFluid.copy();
        stored.amount = Math.min(stored.amount, PE_TANK_SIZE);
        pe$tanks[aIndex] = stored;
        markDirty();
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes the non-empty tanks into the compound the host hands this method. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setInteger(NBT_TANK_COUNT, pe$tanks.length);
        final NBTTagList tanks = new NBTTagList();
        for (int i = 0; i < pe$tanks.length; i++) {
            final FluidStack stack = pe$tanks[i];
            if (stack == null || stack.amount <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_TANK, i);
            entry.setTag(NBT_FLUID, stack.writeToNBT(new NBTTagCompound()));
            tanks.appendTag(entry);
        }
        aNBT.setTag(NBT_TANKS, tanks);
    }

    /** Reads it back; a tank index outside the cache this block now has is dropped rather than clamped into another. */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        for (int i = 0; i < pe$tanks.length; i++) pe$tanks[i] = null;
        final NBTTagList tanks = aNBT.getTagList(NBT_TANKS, 10);
        for (int k = 0; k < tanks.tagCount(); k++) {
            final NBTTagCompound entry = tanks.getCompoundTagAt(k);
            final int tank = entry.getInteger(NBT_TANK);
            if (tank < 0 || tank >= pe$tanks.length) continue;
            final FluidStack stack = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag(NBT_FLUID));
            if (stack == null || stack.amount <= 0) continue;
            pe$tanks[tank] = stack;
        }
    }
}
