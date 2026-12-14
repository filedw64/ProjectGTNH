package moze_intel.projecte.integration.gt;

import javax.annotation.Nonnull;

import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;

import gregtech.api.interfaces.fluid.IFluidStore;
import gregtech.api.util.GTUtility;

/**
 * <b>One tank of a role 66 wireless send hatch, seen as one GregTech fluid output slot.</b>
 *
 * <p>Shape follows GregTech's own per-hatch wrapper {@code gregtech.api.util.OutputHatchWrapper}, which holds one
 * {@code MTEHatchOutput} and forwards every {@link IFluidStore} method to it. The difference is the unit: that wrapper
 * wraps <i>a hatch</i>, this one wraps <i>one tank of a hatch</i>.</p>
 *
 * <p><b>Why this view has to exist.</b> {@code VoidProtectionHelper.calculateMaxFluidParallels()}
 * ({@code VoidProtectionHelper.java:191-275}) asks the machine for its fluid output space and then does two things with
 * the answer:</p>
 * <ol>
 * <li>{@code if (hatches.size() < fluidOutputs.length) return 0;} ({@code :193-195}) - <b>counts elements</b>. The
 * machine's own {@code MTEMultiBlockBase#getFluidOutputSlots} ({@code :2713-2718}) returns {@code mOutputHatches}
 * <em>per hatch</em>, so one of our twenty-five-tank ports contributes exactly <b>one</b> element. A machine that makes
 * two fluids at once (GTSteamReborn's {@code MTEAtmosphericCentrifuge}: oxygen and nitrogen) therefore answers
 * {@code 1 < 2} and is refused before a single parallel is computed - the recipe reports "not enough fluid output
 * space" and never starts. GregTech has no multi-tank output hatch class to inherit from
 * ({@code MTEHatchOutput} / {@code MTEHatchOutputBattery} / {@code MTEHatchOutputBus} are all single-space), so the
 * element count cannot be fixed from inside the port: {@link IFluidStore} is per-hatch by construction and one object
 * can only answer one {@link #getCapacity()}.</li>
 * <li>{@code tSpaceLeft = tHatch.getCapacity() - tHatch.getFluidAmount();} ({@code :232-236}) - <b>subtracts the two
 * per element</b>. Spreading the twenty-five tanks into twenty-five stores makes both readings agree: the count is 25,
 * and each element subtracts its own tank's amount from its own {@code PE_TANK_SIZE}, so no element can ever answer a
 * negative or a double-counted space.</li>
 * </ol>
 * <p>Both passes of that loop then behave as if twenty-five independent output slots existed, which is exactly what the
 * port's cache is. The empty-tank pass ({@code :257-275}) adds {@code getCapacity()} - one tank, not the whole port -
 * for each empty element, so twenty-five empty tanks add twenty-five times {@code PE_TANK_SIZE} of space spread over the
 * recipe's fluid outputs instead of one tank's worth.</p>
 *
 * <p><b>Scope of every method below: exactly one tank, {@code index}.</b> Reads go through
 * {@link MTEHatchWirelessSendHatchPort#pe$tank(int)}, writes through
 * {@link MTEHatchWirelessSendHatchPort#pe$setTank(int, FluidStack)}; the port's own {@code fill} is <b>never</b>
 * called, because that one spreads a stack across all twenty-five tanks and would defeat the per-tank arithmetic above.
 * {@link #getCapacity()} is {@code PE_TANK_SIZE} - one tank's capacity, never the port's total.</p>
 *
 * <p>Instances are cheap, immutable views created on demand by {@code PeGtMultiTankFluidStoresMixin} and dropped with
 * the list they were built into; nothing here is persisted, the port keeps being the only owner of the fluid.</p>
 */
public class PeTankFluidStore implements IFluidStore {

    private final MTEHatchWirelessSendHatchPort port;
    private final int index;

    public PeTankFluidStore(MTEHatchWirelessSendHatchPort aPort, int aIndex) {
        this.port = aPort;
        this.index = aIndex;
    }

    /**
     * The one tank this view addresses, read live - the same object {@code pe$tank} hands out, not a copy, which is what
     * GregTech's own {@code OutputHatchWrapper#getFluid} does with {@code MTEHatchOutput#getFluid}. {@code null} means an
     * empty tank.
     */
    @Override
    public FluidStack getFluid() {
        return port.pe$tank(index);
    }

    /** This tank's amount only, clamped to its own capacity; never the sum over the port. */
    @Override
    public int getFluidAmount() {
        final FluidStack stored = port.pe$tank(index);
        if (stored == null || stored.amount <= 0) return 0;
        return Math.min(stored.amount, MTEHatchWirelessSendHatchPort.PE_TANK_SIZE);
    }

    /** <b>One</b> tank's capacity. Answering the port's total here would multiply the space by twenty-five again. */
    @Override
    public int getCapacity() {
        return MTEHatchWirelessSendHatchPort.PE_TANK_SIZE;
    }

    @Override
    public FluidTankInfo getInfo() {
        return new FluidTankInfo(getFluid(), MTEHatchWirelessSendHatchPort.PE_TANK_SIZE);
    }

    /**
     * Fills <b>this tank only</b> and answers what it actually took: at most {@code resource.amount}, at most the room
     * left in this tank, and nothing at all when the tank already holds a different fluid or is full.
     */
    @Override
    public int fill(FluidStack resource, boolean doFill) {
        if (resource == null || resource.getFluid() == null || resource.amount <= 0) return 0;
        final FluidStack stored = port.pe$tank(index);
        final int held = stored == null || stored.amount <= 0 ? 0 : Math.min(stored.amount, MTEHatchWirelessSendHatchPort.PE_TANK_SIZE);
        // One tank holds one fluid, which is what makes twenty-five tanks twenty-five slots.
        if (held > 0 && !GTUtility.areFluidsEqual(stored, resource)) return 0;
        final int room = MTEHatchWirelessSendHatchPort.PE_TANK_SIZE - held;
        if (room <= 0) return 0;
        final int moved = Math.min(resource.amount, room);
        if (!doFill) return moved;
        final FluidStack next = resource.copy();
        next.amount = held + moved;
        port.pe$setTank(index, next);
        return moved;
    }

    /** Drains <b>this tank only</b> and answers what it actually released. */
    @Override
    public FluidStack drain(int maxDrain, boolean doDrain) {
        if (maxDrain <= 0) return null;
        final FluidStack stored = port.pe$tank(index);
        if (stored == null || stored.getFluid() == null || stored.amount <= 0) return null;
        final int moved = Math.min(maxDrain, stored.amount);
        if (moved <= 0) return null;
        final FluidStack drained = stored.copy();
        drained.amount = moved;
        if (doDrain) {
            if (moved >= stored.amount) {
                port.pe$setTank(index, null);
            } else {
                final FluidStack left = stored.copy();
                left.amount = stored.amount - moved;
                port.pe$setTank(index, left);
            }
        }
        return drained;
    }

    /**
     * {@code MTEHatchOutput.java:376-378} answers {@code mMode == 0 && getFluidAmount() == 0} - unrestricted and empty -
     * but its {@code getFluidAmount()} is the <b>sum over all twenty-five tanks</b> in this subclass, so it cannot be
     * forwarded: it would turn every tank of a half-filled port into "not empty". The mode test is kept and the empty
     * test is asked of one tank. The consequence in {@code calculateMaxFluidParallels} is the intended one: an empty
     * tank is deferred to the second pass ({@code :257-275}), which credits it exactly one {@code getCapacity()}.
     */
    @Override
    public boolean isEmptyAndAcceptsAnyFluid() {
        return port.getMode() == 0 && getFluidAmount() == 0;
    }

    /**
     * Forwarded to the port's own inherited {@code MTEHatchOutput#canStoreFluid}, never re-derived here: the lock
     * (modes 8/9), the empty-name case and the fluid equality test are GregTech's rules and stay in one place.
     */
    @Override
    public boolean canStoreFluid(@Nonnull FluidStack fluidStack) {
        return port.canStoreFluid(fluidStack);
    }
}
