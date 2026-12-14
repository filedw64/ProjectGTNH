package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.interfaces.tileentity.IVoidable;

@Mixin(value = ProcessingLogic.class, remap = false)
public interface PeProcessingMachineAccess {
    @Accessor("machine") IVoidable pe$processingMachine();
}
