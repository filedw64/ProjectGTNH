package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.fluid.IFluidStore;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.MTEHatchWirelessSendHatchPort;
import moze_intel.projecte.integration.gt.PeTankFluidStore;

/**
 * <b>Makes the twenty-five tanks of a role 66 wireless send hatch count as twenty-five fluid output slots.</b>
 *
 * <p>Target: {@code MTEMultiBlockBase#getFluidOutputSlots(FluidStack[])} ({@code MTEMultiBlockBase.java:2712-2718},
 * descriptor confirmed by {@code javap}: {@code ([Lnet/minecraftforge/fluids/FluidStack;)Ljava/util/List;}). It builds
 * its answer from {@code filterValidMTEs(mOutputHatches)} and returns the list unmodified, so <b>one hatch is one
 * element</b> no matter how many tanks it carries.</p>
 *
 * <p><b>The breakage that fixes.</b> {@code VoidProtectionHelper.calculateMaxFluidParallels()}
 * ({@code VoidProtectionHelper.java:191-275}) opens with
 * {@code if (hatches.size() < fluidOutputs.length) return 0;} ({@code :193-195}) - a <b>count</b> - and then computes
 * space as {@code tHatch.getCapacity() - tHatch.getFluidAmount()} <b>per element</b> ({@code :232-236},
 * {@code :268}). With one port and two products the count reads {@code 1 < 2} and the parallel count is zero before any
 * space is looked at: GTSteamReborn's {@code MTEAtmosphericCentrifuge} (oxygen + nitrogen) reports "not enough fluid
 * output space" and never starts. GT has no multi-tank output hatch class
 * ({@code MTEHatchOutput} / {@code MTEHatchOutputBattery} / {@code MTEHatchOutputBus} are all single-space), so the
 * count cannot be raised from inside the port.</p>
 *
 * <p><b>Why the port itself cannot fix it.</b> {@link IFluidStore} is a per-hatch contract: one object answers one
 * {@code getCapacity()} and one {@code getFluidAmount()}, and the consumer reads that pair as one slot's space. The port
 * cannot answer "25" to a question whose unit is "slots", and answering its total capacity from a single element would
 * misreport the space as one slot holding {@code 25 × PE_TANK_SIZE} while the count stays 1 - the arithmetic GT does
 * ({@code capacity - amount}) would then disagree with what the port can actually accept. The unit has to be broken at
 * the point where the list is produced, which is here.</p>
 *
 * <p><b>What this injection does.</b> At {@code RETURN} it walks the list the base method produced. If <b>no</b> element
 * is a {@link MTEHatchWirelessSendHatchPort} it returns without touching anything - no list is allocated, and the whole
 * cost paid by every other machine in the pack is one {@code instanceof} per output hatch. Only a machine that actually
 * carries one of these ports builds a new {@code ArrayList}, in which each such port is replaced by its
 * {@code pe$tankCount()} {@link PeTankFluidStore} views and every other element is passed through unchanged. All
 * elements are {@code IFluidStore} already ({@code MTEHatchOutput} implements it), so the substitution is type-safe and
 * the consumer's own loop ({@code instanceof MTEHatchOutputME}, {@code OutputHatchWrapper} unwrapping,
 * {@code canStoreFluid}, {@code isEmptyAndAcceptsAnyFluid}) keeps working on the untouched entries.</p>
 *
 * <p><b>Why this reaches GTSteamReborn.</b> Neither GT++'s {@code MTESteamMultiBase} nor
 * {@code MTEExtendedPowerMultiBlockBase} overrides {@code getFluidOutputSlots}, so the {@code MTEAtmosphericCentrifuge}
 * inherits this very implementation and the injection applies to it.</p>
 *
 * <p><b>Not on the filling path.</b> The block is filled by {@code MTEMultiBlockBase#dumpFluid}
 * ({@code :1532-1555}), which {@code addOutput} ({@code :1557-1562}) calls with {@code mOutputHatches} itself - it never
 * goes through {@code getFluidOutputSlots}, so fluid still lands in all twenty-five tanks via the port's own
 * {@code fill}. Only the space <i>accounting</i> changes.</p>
 *
 * <p><b>{@code require = 1}:</b> if GregTech ever changes this method's shape the mod fails at startup instead of
 * silently reverting to "one hatch is one slot".</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}</b> - see
 * {@code AEMixinPlugin} and {@code 03-Mixin注册与布局.md} (#MIXIN-01): the single loaded config
 * ({@code mixins.ProjectE.json}) resolves entries as {@code package + name}, so the package is the load-bearing part;
 * the directory is only this mod's GregTech corner.</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtMultiTankFluidStoresMixin {

    @Inject(
        method = "getFluidOutputSlots([Lnet/minecraftforge/fluids/FluidStack;)Ljava/util/List;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$countEveryTank(FluidStack[] toOutput,
        CallbackInfoReturnable<List<? extends IFluidStore>> cir) {
        final List<? extends IFluidStore> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) return;
        boolean hasPort = false;
        for (IFluidStore slot : original) {
            if (slot instanceof MTEHatchWirelessSendHatchPort) {
                hasPort = true;
                break;
            }
        }
        // Every other machine in the pack stops here: one instanceof per output hatch, no list, no allocation.
        if (!hasPort) return;
        final List<IFluidStore> expanded = new ArrayList<>(original.size());
        for (IFluidStore slot : original) {
            if (slot instanceof MTEHatchWirelessSendHatchPort port) {
                final int tankCount = port.pe$tankCount();
                for (int tank = 0; tank < tankCount; tank++) {
                    expanded.add(new PeTankFluidStore(port, tank));
                }
            } else {
                expanded.add(slot);
            }
        }
        cir.setReturnValue(expanded);
    }
}
