package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.integration.crafting.WaterBucketCrafting;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「暗物质桶顶替水桶」的留格那一半：每次从结果槽取走成品时，把这一格的水按 1000mB 扣掉、桶留在原处，且不返还空桶。
 *
 * <p><b>为什么不用 container item（这是本次返工的主因）。</b>{@code Item.hasContainerItem}/{@code getContainerItem}
 * 会被原版对<b>每一个</b>原料都问一遍（{@code SlotCrafting.onPickupFromSlot} 的循环，见
 * {@code SlotCrafting.java:129-158}）。「红物质桶」那条配方正是把暗物质桶当普通原料用的
 * （{@code ObjHandler.java:779-786} 的 {@code new ItemStack(darkMatterBucket, 1, 32767)}），于是桶里有 >=1000mB 水时
 * 原版会把桶还回来：4 个红物质无限换红物质桶。桶不再实现 container item 之后，它当普通原料时会被原版正常消耗，
 * 只有"这张网格确实是靠水桶替身才成立"的时候才由下面两个注入点留格（判定在
 * {@code WaterBucketCrafting.rememberChargeableSlots} 的第 3 步）。
 *
 * <p><b>为什么是 HEAD + RETURN 而不是 cancel 后抄一遍原版。</b>抄一遍原版消耗循环等于 {@code @Overwrite} 换皮，本工程
 * {@code @Overwrite} = 0 是成文纪律；HEAD/RETURN 两个锚不写 {@code target} 字符串，也就绕开了"refmap 缺条目 → 运行期
 * 扫不到注入点 → 卡在 {@code Initializing game}"那个实测过的致命形态。
 */
@Mixin(SlotCrafting.class)
public class SlotCraftingWaterBucketMixin {

    /** 这张结果槽对应的真实合成网格（{@code SlotCrafting.java:16-22}，private final）。 */
    @Shadow @Final private IInventory craftMatrix;
    /** 预留：取玩家的背包与掉落出口时用，本阶段两条注入都直接从参数拿 player。 */
    @Shadow private EntityPlayer thePlayer;

    @Inject(method = "onPickupFromSlot", at = @At("HEAD"))
    private void pe$rememberWaterBuckets(EntityPlayer player, ItemStack result, CallbackInfo ci) {
        // 只服务端动账：客户端那张网格的 NBT 会由同步覆盖，两边各扣一次就是双扣。
        if (player == null || player.worldObj == null || player.worldObj.isRemote) return;
        // 字段声明是 IInventory（SlotCrafting.java:19），而配方匹配只吃 InventoryCrafting：别的容器实现（第三方 UI
        // 自己接的一张 IInventory）在这里必须原样走开，不能强转。
        if (!(craftMatrix instanceof InventoryCrafting)) return;
        WaterBucketCrafting.rememberChargeableSlots((InventoryCrafting) craftMatrix, player.worldObj);
    }

    @Inject(method = "onPickupFromSlot", at = @At("RETURN"))
    private void pe$restoreWaterBuckets(EntityPlayer player, ItemStack result, CallbackInfo ci) {
        if (player == null || player.worldObj == null || player.worldObj.isRemote) return;
        WaterBucketCrafting.restoreChargeableSlots(craftMatrix, player);
    }
}
