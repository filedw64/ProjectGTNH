package moze_intel.projecte.integration.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.security.PlayerSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.AEFluidStack;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.apache.commons.lang3.tuple.ImmutablePair;
import thaumcraft.api.aspects.Aspect;
import thaumicenergistics.api.IThEEssentiaGas;
import thaumicenergistics.api.storage.IAspectStack;
import thaumicenergistics.common.integration.tc.EssentiaConversionHelper;
import thaumicenergistics.common.integration.tc.EssentiaItemContainerHelper;
import thaumicenergistics.common.storage.AspectStack;

/**
 * The Thaumic Energistics half of the essentia view, and the only class in this package that names a TE or Thaumcraft
 * type. Every caller reaches it behind {@link AEIntegration#essentia()}, so a client without TE never loads it - the
 * same arrangement {@link FluidBridge} uses for AE2FC.
 *
 * <p><b>Why essentia is not a channel of its own.</b> TE stores essentia as ordinary Forge fluids:
 * {@code GaseousEssentia extends Fluid implements IThEEssentiaGas} (verified against
 * {@code thaumicenergistics-1.7.14-GTNH.jar} with javap, not from memory). The AE2FC fluid channel therefore already
 * carries essentia, and the terminal's fluid grid already lists it - what a fluid cannot express is the unit (one
 * essentia is many milli-buckets), the aspect, and containers that are not Forge fluid containers. Those three are what
 * this class converts and hands to the container helpers.</p>
 *
 * <p>Amounts cross this boundary in <b>essentia units</b>, never milli-buckets: the conversions go through TE's own
 * ratio, so a change of it in a future TE version moves with the mod instead of being baked in here.</p>
 */
final class EssentiaBridge {

    private EssentiaBridge() {}

    /** True when this fluid is one of TE's aspect gases. */
    static boolean isEssentia(FluidStack stack) {
        return stack != null && stack.getFluid() instanceof IThEEssentiaGas;
    }

    /** Milli-buckets to essentia units, in TE's own ratio. */
    static long toEssentia(long fluidAmount) {
        return fluidAmount <= 0 ? 0 : EssentiaConversionHelper.INSTANCE.convertFluidAmountToEssentiaAmount(fluidAmount);
    }

    /** Essentia units to milli-buckets, in TE's own ratio. */
    static long toFluid(long essentiaAmount) {
        return essentiaAmount <= 0 ? 0
                : EssentiaConversionHelper.INSTANCE.convertEssentiaAmountToFluidAmount(essentiaAmount);
    }

    /** What one click did, in terms the container can act on without naming a TE type. */
    static final class Outcome {
        /** The container to hand back to the cursor (an emptied or a filled one), or null when nothing moved. */
        final ItemStack result;
        /** Chat key describing the outcome, never null. */
        final String key;
        /** Arguments of that key. */
        final Object[] args;

        Outcome(ItemStack result, String key, Object... args) {
            this.result = result;
            this.key = key;
            this.args = args;
        }
    }

    private static Outcome refused() {
        return new Outcome(null, "pe.ae.essentia_rejected");
    }

    /**
     * One click on an aspect row: essentia moves between the network's fluid channel and the container the player holds.
     *
     * <p>A phial or a warded jar is not a Forge fluid container - TE registers it in its own whitelist - so
     * {@link TerminalFluidTransfer} cannot see it and the ordinary fluid click never fires for one. The direction is
     * decided by the cursor item, exactly like the fluid path: a container with essentia in it goes into the network, an
     * empty whitelisted container is filled from it.</p>
     *
     * <p>Every amount is settled twice: the network side moves milli-buckets (that is what the channel stores), the
     * container side moves essentia units, and the two are reconciled by re-reading what the container really took.
     * Anything it refused goes back into the network, so a phial that can only take one unit never eats eight.</p>
     */
    static Outcome transfer(IMEMonitor<IAEFluidStack> fluids, PlayerSource source, ItemStack one,
            IAEFluidStack selected, boolean inject, boolean extract) {
        if (fluids == null || one == null || selected == null || selected.getFluidStack() == null) return refused();
        FluidStack gas = selected.getFluidStack();
        if (!isEssentia(gas)) return refused();
        if (!EssentiaItemContainerHelper.INSTANCE.isContainerWhitelisted(one))
            return new Outcome(null, "pe.ae.essentia_no_container");
        long inside = EssentiaItemContainerHelper.INSTANCE.getContainerStoredAmount(one);
        return inside > 0
                ? deposit(fluids, source, one, gas, inside, inject)
                : withdraw(fluids, source, one, gas, extract);
    }

    /** Container → network. The network's answer decides how much leaves the container, never the other way round. */
    private static Outcome deposit(IMEMonitor<IAEFluidStack> fluids, PlayerSource source, ItemStack one, FluidStack gas,
            long inside, boolean inject) {
        if (!inject) return new Outcome(null, "pe.ae.essentia_no_permission");
        Aspect aspect = ((IThEEssentiaGas) gas.getFluid()).getAspect();
        long wouldBe = toFluid(inside);
        if (wouldBe <= 0) return refused();
        IAEFluidStack request = AEFluidStack.create(gas.copy());
        if (request == null) return refused();
        request.setStackSize(wouldBe);
        IAEFluidStack left = fluids.injectItems(request, Actionable.MODULATE, source);
        long accepted = wouldBe - (left == null ? 0 : left.getStackSize());
        if (accepted <= 0) return refused();
        long moved = Math.min(inside, toEssentia(accepted));
        IAspectStack wanted = aspectStack(aspect, moved);
        ImmutablePair<Integer, ItemStack> result = wanted == null ? null
                : EssentiaItemContainerHelper.INSTANCE.extractFromContainer(one, wanted);
        if (result == null || result.getLeft() == null || result.getLeft() <= 0 || result.getRight() == null) {
            // The container handed nothing over, so give the network back what was already counted into it.
            refund(fluids, source, gas, accepted);
            return refused();
        }
        return new Outcome(result.getRight(), "pe.ae.essentia_deposited", moved, gas.getLocalizedName());
    }

    /** Network → container. Whatever the container refuses goes straight back into the channel. */
    private static Outcome withdraw(IMEMonitor<IAEFluidStack> fluids, PlayerSource source, ItemStack one, FluidStack gas,
            boolean extract) {
        if (!extract) return new Outcome(null, "pe.ae.essentia_no_permission");
        long capacity = EssentiaItemContainerHelper.INSTANCE.getContainerCapacity(one);
        long stored = EssentiaItemContainerHelper.INSTANCE.getContainerStoredAmount(one);
        long room = Math.max(0, capacity - stored);
        if (room <= 0) return new Outcome(null, "pe.ae.essentia_container_full");
        long wanted = toFluid(room);
        if (wanted <= 0) return refused();
        IAEFluidStack request = AEFluidStack.create(gas.copy());
        if (request == null) return refused();
        request.setStackSize(wanted);
        IAEFluidStack got = fluids.extractItems(request, Actionable.MODULATE, source);
        long taken = got == null ? 0 : got.getStackSize();
        if (taken <= 0) return new Outcome(null, "pe.ae.essentia_empty");
        Aspect aspect = ((IThEEssentiaGas) gas.getFluid()).getAspect();
        long offered = toEssentia(taken);
        IAspectStack pour = aspectStack(aspect, offered);
        ImmutablePair<Integer, ItemStack> result = pour == null ? null
                : EssentiaItemContainerHelper.INSTANCE.injectIntoContainer(one, pour);
        if (result == null || result.getLeft() == null || result.getLeft() <= 0 || result.getRight() == null) {
            refund(fluids, source, gas, taken);
            return refused();
        }
        // The container may take less than the channel gave; the difference is refunded so nothing evaporates.
        long took = Math.max(0, EssentiaItemContainerHelper.INSTANCE.getContainerStoredAmount(result.getRight()) - stored);
        if (took <= 0) {
            refund(fluids, source, gas, taken);
            return refused();
        }
        long refundEssentia = Math.max(0, offered - took);
        if (refundEssentia > 0) refund(fluids, source, gas, toFluid(refundEssentia));
        return new Outcome(result.getRight(), "pe.ae.essentia_withdrawn", took, gas.getLocalizedName());
    }

    private static IAspectStack aspectStack(Aspect aspect, long essentia) {
        if (aspect == null || essentia <= 0) return null;
        AspectStack stack = new AspectStack();
        stack.setAll(aspect, essentia, false);
        return stack;
    }

    /** Puts back an amount the container would not take. */
    private static void refund(IMEMonitor<IAEFluidStack> fluids, PlayerSource source, FluidStack gas, long amount) {
        if (amount <= 0) return;
        IAEFluidStack back = AEFluidStack.create(gas.copy());
        if (back == null) return;
        back.setStackSize(amount);
        fluids.injectItems(back, Actionable.MODULATE, source);
    }
}
