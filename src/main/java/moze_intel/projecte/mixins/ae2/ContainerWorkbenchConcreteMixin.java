package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.gameObjs.customRecipes.RecipeConcreteFromWaterBucket;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 工作台里的「混凝土批量结算」：Shift 点结果槽时，把这一次点击能转的<b>全部</b>单位一次转完，桶留在网格里。
 *
 * <p><b>为什么必须取消原版、而不是放大结果 stack。</b>Shift 路径是
 * {@code ContainerWorkbench.transferStackInSlot}（{@code :133-147}）：它<b>先</b>{@code mergeItemStack} 把结果放进背包
 * （{@code Container.mergeItemStack} 用 {@code slot.putStack(stack.copy())}，{@code ItemStack.copy()} 深拷贝 NBT），
 * <b>再</b>叫 {@code SlotCrafting.onPickupFromSlot}。所以在 {@code onPickupFromSlot} 里改 {@code result} 的 NBT
 * 改不到背包里那一份：材料扣了、混凝土不会出现。只有在 {@code transferStackInSlot} 这一层截胡、
 * 由 {@link RecipeConcreteFromWaterBucket#applyBatch} 在网格上原地结算，才能做到「材料扣多少、桶里就多多少」。
 *
 * <p><b>为什么返回 null。</b>{@code Container.slotClick} 的 mode==1 分支只在
 * {@code transferStackInSlot} 返回非 null 时才继续走 {@code retrySlotClick}
 * （{@code Container.java:274-288}），所以 {@code setReturnValue(null)} 同时把那条递归连点关掉了——
 * 这条配方的结果就是输入那只桶，递归连点会凭空复制桶。
 */
@Mixin(ContainerWorkbench.class)
public class ContainerWorkbenchConcreteMixin {

    /** 这张容器自己的合成网格（{@code ContainerWorkbench.java:13}，public）。 */
    @Shadow public InventoryCrafting craftMatrix;

    @Inject(method = "transferStackInSlot", at = @At("HEAD"), cancellable = true)
    private void pe$batchConcrete(EntityPlayer player, int index, CallbackInfoReturnable<ItemStack> cir) {
        // 只接管「合成结果槽」的 Shift 点击；网格区域与背包区域的搬运原样交给原版。
        if (index != 0) return;
        // 只服务端动账：客户端那张网格会被槽位包覆盖，两边各扣一次就是双扣。
        if (player == null || player.worldObj == null || player.worldObj.isRemote) return;

        int units = RecipeConcreteFromWaterBucket.batchUnits(craftMatrix);

        // 不是这条配方的形状（或一个单位都装不下）→ 原版照常，这里什么都不做。
        if (units <= 0) return;

        RecipeConcreteFromWaterBucket.applyBatch(craftMatrix, units, player);

        // 不发行任何物品：桶留在网格里，只是 NBT 变了。
        cir.setReturnValue(null);
        cir.cancel();
    }
}
