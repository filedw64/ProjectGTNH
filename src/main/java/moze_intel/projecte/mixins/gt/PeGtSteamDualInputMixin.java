package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.PeNyarInputs;
import moze_intel.projecte.integration.gt.MTEHatchManualInputPort;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/** SNL overrides both GT colour readers and the single-stack depletion method. */
@Mixin(value = SteamMultiMachineBase.class, remap = false)
public abstract class PeGtSteamDualInputMixin {

    @Inject(method = "getStoredInputsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;", at = @At("RETURN"), require = 1)
    private void pe$uniqueItems(Optional<Byte> color, CallbackInfoReturnable<ArrayList<ItemStack>> cir) {
        PeNyarInputs.deduplicateItems((MTEMultiBlockBase) (Object) this, cir.getReturnValue());
    }

    @Inject(method = "getStoredFluidsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;", at = @At("RETURN"), require = 1)
    private void pe$uniqueFluids(Optional<Byte> color, CallbackInfoReturnable<ArrayList<FluidStack>> cir) {
        PeNyarInputs.deduplicateFluids((MTEMultiBlockBase) (Object) this, cir.getReturnValue());
    }

    /** (ii) 消耗：先确认总量够，够了才一次扣完；不够就一件不扣、原样落回基类。 */
    @Inject(
        method = "depleteInput(Lnet/minecraft/item/ItemStack;)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$depleteDualInputs(ItemStack probe, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (GTUtility.isStackInvalid(probe) || probe.stackSize <= 0) return;
            if (pe$consumeFromDual((IVoidable) (Object) this, probe)) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtSteamDualInputMixin.pe$depleteDualInputs", t);
        }
    }

    /**
     * 从方块的人工输入格里扣掉 {@code probe.stackSize} 件同类物品。<b>全有或全无</b>：先算总量，不够就一件不扣。
     *
     * @return 是否已经完整扣掉（true 时调用方应直接答 {@code true} 并阻止基类再跑）
     */
    private static boolean pe$consumeFromDual(IVoidable machine, ItemStack probe) {
        if (!(machine instanceof MTEMultiBlockBase)) return false;
        final List<?> buses = ((MTEMultiBlockBase) machine).mInputBusses;
        if (buses == null || buses.isEmpty()) return false;

        // 第一遍：只清点，不动手。
        long available = 0;
        for (int d = 0; d < buses.size(); d++) {
            if (!(buses.get(d) instanceof MTEHatchManualInputPort port) || !port.functional()) continue;
            final int slots = port.getSizeInventory();
            for (int i = 0; i < slots; i++) {
                final ItemStack there = port.getStackInSlot(i);
                if (there != null && there.stackSize > 0 && GTUtility.areStacksEqual(there, probe)) {
                    available += there.stackSize;
                }
            }
        }
        if (available < probe.stackSize) return false;

        // 第二遍：够了，实扣。
        int left = probe.stackSize;
        for (int d = 0; d < buses.size() && left > 0; d++) {
            if (!(buses.get(d) instanceof MTEHatchManualInputPort port) || !port.functional()) continue;
            final int slots = port.getSizeInventory();
            for (int i = 0; i < slots && left > 0; i++) {
                final ItemStack there = port.getStackInSlot(i);
                if (there == null || there.stackSize <= 0) continue;
                if (!GTUtility.areStacksEqual(there, probe)) continue;
                final int take = Math.min(there.stackSize, left);
                left -= take;
                ((IInventory) port).setInventorySlotContents(i,
                    there.stackSize - take <= 0 ? null : GTUtility.copyAmount(there.stackSize - take, there));
            }
            port.markDirty();
        }
        return left <= 0;
    }

}
