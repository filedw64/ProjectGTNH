package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.gameObjs.customRecipes.RecipeConcreteFromWaterBucket;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家自带 2x2 合成格里的同一条批量结算。形状与 {@link ContainerWorkbenchConcreteMixin} 一致，
 * 理由（为什么要取消 {@code transferStackInSlot}、为什么返回 null、为什么不改 {@code result} 的 NBT）见那个类的注释。
 *
 * <p><b>2x2 为什么也要挂。</b>这条配方要 6 格，2x2 永远匹配不上，{@code batchUnits} 会答 0、这里直接放行原版；
 * 挂它是为了口径一致——将来若出现 2x2 形状的同族配方，不需要再找一个注入点。挂错的代价是每次 Shift 点击多一次
 * 9 格扫描，仅在服务端且只在这个容器里。
 */
@Mixin(ContainerPlayer.class)
public class ContainerPlayerConcreteMixin {

    /** 玩家自带的那张 2x2 网格（{@code ContainerPlayer.java:18}，public）。 */
    @Shadow public InventoryCrafting craftMatrix;

    @Inject(method = "transferStackInSlot", at = @At("HEAD"), cancellable = true)
    private void pe$batchConcrete(EntityPlayer player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (index != 0) return;
        if (player == null || player.worldObj == null || player.worldObj.isRemote) return;

        int units = RecipeConcreteFromWaterBucket.batchUnits(craftMatrix);

        if (units <= 0) return;

        RecipeConcreteFromWaterBucket.applyBatch(craftMatrix, units, player);

        cir.setReturnValue(null);
        cir.cancel();
    }
}
