package moze_intel.projecte.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import moze_intel.projecte.integration.NEI.PeChainProbe;

/** 取证：原版 {@code slotClick} 与矩阵重算，只在本模组秘典台容器上记录。只读。 */
@Mixin(value = Container.class, remap = false)
public class PeChainProbeContainerMixin {

    @Inject(method = "func_75144_a", at = @At("HEAD"), require = 0)
    private void pe$probeClickHead(int slotId, int mouseButton, int mode, EntityPlayer player,
        CallbackInfoReturnable<ItemStack> cir) {
        try {
            if (player == null || !(player.openContainer instanceof moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer))
                return;
            ItemStack cursor = player.inventory.getItemStack();
            Container c = (Container) (Object) this;
            Slot s = (slotId >= 0 && slotId < c.inventorySlots.size()) ? c.inventorySlots.get(slotId) : null;
            PeChainProbe.kv("K|before", "mode=" + mode, "btn=" + mouseButton, "slot=" + slotId,
                "slots=" + c.inventorySlots.size(), "resLimit=" + PeChainProbe.resultSlotLimit(c),
                "cursor=" + PeChainProbe.stack(cursor),
                "target=" + PeChainProbe.stack(s == null ? null : s.getStack()),
                "slotLimit=" + (s == null ? -1 : s.getSlotStackLimit()));
        } catch (Throwable ignored) {}
    }

    @Inject(method = "func_75144_a", at = @At("RETURN"), require = 0)
    private void pe$probeClickRet(int slotId, int mouseButton, int mode, EntityPlayer player,
        CallbackInfoReturnable<ItemStack> cir) {
        try {
            if (player == null || !(player.openContainer instanceof moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer))
                return;
            ItemStack cursor = player.inventory.getItemStack();
            Container c = (Container) (Object) this;
            Slot s = (slotId >= 0 && slotId < c.inventorySlots.size()) ? c.inventorySlots.get(slotId) : null;
            PeChainProbe.kv("K|after", "mode=" + mode, "btn=" + mouseButton, "slot=" + slotId,
                "cursor=" + PeChainProbe.stack(cursor),
                "target=" + PeChainProbe.stack(s == null ? null : s.getStack()),
                "ret=" + PeChainProbe.stack(cir.getReturnValue()));
            PeChainProbe.kv("P|inv", "at=slotClick", "dump=" + PeChainProbe.playerInv());
        } catch (Throwable ignored) {}
    }

    @Inject(method = "func_75130_a", at = @At("HEAD"), require = 0)
    private void pe$probeMatrixChanged(IInventory inv, CallbackInfo ci) {
        try {
            // 闸门：只在链活跃窗口内记（这是最吵的标签，旧版一启动就烧光配额）。
            if (!PeChainProbe.chainActive()) return;
            PeChainProbe.kv("M", "chg=" + (inv == null ? "null" : inv.getClass().getSimpleName()),
                PeChainProbe.matrixCounts(inv));
        } catch (Throwable ignored) {}
    }
}
