package moze_intel.projecte.mixins.ae2;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.NEI.PeChainProbe;

/** 取证：NEI 取产物那一步的守卫与实际点击。只读。 */
@Mixin(targets = "codechicken.nei.FastTransferManager", remap = false)
public class PeChainProbeFastTransferMixin {

    @Inject(method = "retrieveItem", at = @At("HEAD"), require = 1)
    private static void pe$probeRetrieve(GuiContainer gui, int idx, CallbackInfo ci) {
        try {
            Slot slot = (gui == null || gui.inventorySlots == null) ? null : gui.inventorySlots.getSlot(idx);
            ItemStack st = slot == null ? null : slot.getStack();
            int slotLimit = slot == null ? -1 : slot.getSlotStackLimit();
            int max = st == null ? -1 : st.getMaxStackSize();
            int size = st == null ? -1 : st.stackSize;
            boolean guard = st != null && size != slotLimit && size != max;
            PeChainProbe.kv("R", "who=retrieveItem", "idx=" + idx, "stack=" + PeChainProbe.stack(st),
                "slotLimit=" + slotLimit, "max=" + max, "guardPass=" + guard,
                "slotCls=" + (slot == null ? "null" : slot.getClass().getName()),
                "invCls=" + (slot == null ? "null" : slot.inventory.getClass().getName()),
                "trace=" + PeChainProbe.trace());
            PeChainProbe.kv("P|inv", "at=retrieveItem", "dump=" + PeChainProbe.playerInv());
        } catch (Throwable ignored) {}
    }

    @Inject(method = "retrieveItemFromZone", at = @At("HEAD"), require = 1)
    private static void pe$probeRetrieveZone(GuiContainer gui, int start, int end, CallbackInfoReturnable<Boolean> cir) {
        try {
            PeChainProbe.kv("R", "who=retrieveItemFromZone", "range=" + start + ".." + end,
                "trace=" + PeChainProbe.trace());
            PeChainProbe.kv("P|inv", "at=retrieveItemFromZone", "dump=" + PeChainProbe.playerInv());
        } catch (Throwable ignored) {}
    }
}
