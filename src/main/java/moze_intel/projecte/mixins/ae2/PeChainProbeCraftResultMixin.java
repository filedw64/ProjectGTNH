package moze_intel.projecte.mixins.ae2;

import net.minecraft.inventory.InventoryCraftResult;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import moze_intel.projecte.integration.NEI.PeChainProbe;

/**
 * 取证：结果槽被写入的直接证据（谁写、写了什么、从哪来）。
 *
 * <p>时间线是间接证据（每 tick 只能看到「那一刻槽里有什么」），这一条是直接证据：写入本身被记录下来，附带前 8 帧调用栈。</p>
 *
 * <p><b>{@code require = 0}</b>：原版类在运行期是 srg 名，名字写错时 {@code require = 1} 会让游戏启动即崩，
 * 而用户只肯重启一次。降到 0 后失败的后果是「这一段静默无输出」，可由 {@code Q|} 行缺失直接看出来。</p>
 */
@Mixin(value = InventoryCraftResult.class, remap = false)
public class PeChainProbeCraftResultMixin {

    @Inject(method = "func_70299_a", at = @At("HEAD"), require = 0)
    private void pe$probeResultWrite(int index, ItemStack stack, CallbackInfo ci) {
        try {
            final InventoryCraftResult self = (InventoryCraftResult) (Object) this;
            int slotLimit;
            int size;
            try {
                slotLimit = self.getInventoryStackLimit();
            } catch (Throwable t) {
                slotLimit = -1;
            }
            try {
                size = self.getSizeInventory();
            } catch (Throwable t) {
                size = -1;
            }
            PeChainProbe.kv("Q|write", "index=" + index,
                "stack=" + PeChainProbe.stack(stack),
                "slotLimit=" + slotLimit,
                "size=" + size,
                "invCls=" + getClass().getName(),
                "trace=" + PeChainProbe.trace8());
        } catch (Throwable ignored) {}
    }
}
