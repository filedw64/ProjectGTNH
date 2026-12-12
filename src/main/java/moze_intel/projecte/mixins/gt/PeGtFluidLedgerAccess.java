package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IItemList;
import gregtech.common.tileentities.machines.MTEHatchOutputME;

/** Access to the 2.8.4 fluid ledger, shared with GT's lock, display and persistence code. */
@Mixin(value = MTEHatchOutputME.class, remap = false)
public interface PeGtFluidLedgerAccess {
    @Accessor("fluidCache")
    IItemList<IAEFluidStack> pe$fluidLedger();
}
