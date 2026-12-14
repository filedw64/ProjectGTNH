package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.integration.crafting.WaterBucketCrafting;
import moze_intel.projecte.integration.crafting.WaterBucketSubstitutedGrid;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让暗物质桶顶替水桶进任意合成台配方：网格里只要有一个持有 >=1000mB 水的暗物质桶，就用"把这个槽换成原版水桶"的副本
 * 网格再匹配一次，命中就把结果原样交回去。
 *
 * <p><b>为什么在 {@code findMatchingRecipe} 的入口做，而不是注册一批平行的配方。</b>写水桶的配方不止一条：原版自己就有
 * 若干条用 {@code Items.water_bucket} 的，GTNH 里还有 {@code OrePrefixes.bucket} / Water 那套 oreDict 水桶的第三方配方。
 * 逐条复制意味着每来一条新配方就要跟着抄一遍。换在匹配入口做替换，所有既有的、未来才加的、第三方注册的配方一律自动生效
 * ——它们的代码看到的就是一张写着普通水桶的网格。
 *
 * <p><b>为什么递归只有一层。</b>副本网格里的暗物质桶已经被换成水桶，所以这次重入在第 1 步的快速扫描就返回（副本里没有
 * 任何 {@code DarkMatterBucket}），不会再有第二层。
 *
 * <p><b>为什么不许动真实网格。</b>匹配只是一次试探：同一个 tick 里 {@code findMatchingRecipe} 可能被调很多次，玩家最终点
 * 下合成之前，真实网格必须一直是玩家摆的那一张。扣水与留格在 {@code SlotCraftingWaterBucketMixin} 里按真实网格做。
 *
 * <p><b>副本为什么要覆盖 {@code getStackInRowAndColumn}。</b>1.7.10 的 {@code InventoryCrafting} 没有宽/高取值方法，
 * 而有序配方正是按行/列查格子；副本的宽被设成"槽位数、高 1"只用来决定本地数组大小，行列查法则直接问真实网格要那一格。
 * 细节与行号见 {@code integration.crafting.WaterBucketSubstitutedGrid}。
 *
 * <p><b>为什么副本类不在本包里。</b>注入体合并进 {@code net.minecraft.item.crafting.CraftingManager} 之后才执行，它
 * {@code new} 一个声明在 mixin 包里的类会被 transformer 判成"直接引用 mixin 包内类型"并抛
 * {@code IllegalClassLoadError}。同一处理由的实机事故见 {@code CraftingManagerBrickFormMixin} 的类注释。
 */
@Mixin(CraftingManager.class)
public class CraftingManagerWaterBucketMixin {

    @Inject(method = "findMatchingRecipe", at = @At("HEAD"), cancellable = true)
    private void pe$substituteWaterBucket(InventoryCrafting craftMatrix, World world,
            CallbackInfoReturnable<ItemStack> cir) {
        // 快速路径：这个方法跟着网格每一次变动跑，绝大多数调用里连一个暗物质桶都没有，成本必须只有几次 instanceof。
        if (!WaterBucketCrafting.hasChargeableWaterBucket(craftMatrix)) return;

        ItemStack substituted = WaterBucketCrafting.matchSubstituted(craftMatrix, world);
        // 没命中就不 cancel：真实网格上的原版匹配必须照常跑，「红物质桶」那条配方就要靠它。
        if (substituted != null) cir.setReturnValue(substituted);
    }

    /**
     * 升桶时把源桶里的流体带进产物（暗物质桶 → 红物质桶 → 桶中宇宙）。
     *
     * <p><b>为什么盖章盖在匹配结果上，而不是在 {@code SlotCrafting} 那一侧改 result。</b>结果槽的槽位包永远不发
     * （{@code EntityPlayerMP.java:832-841}），客户端是拿自己那张网格本地重算结果的：只要服务端与客户端在同一份网格上
     * 算出同一个带 NBT 的结果，两侧天然一致，不需要任何额外发包，也不会出现"先空、点一次才有水"的闪烁。放在取走成品那一侧
     * 改 result 是次优的——那要等 {@code processClickWindow} 的 {@code updateHeldItem()}，而它恰好被
     * {@code isChangingQuantityOnly} 抑制（{@code NetHandlerPlayServer.java:960-963}）。
     *
     * <p>{@code ShapedRecipes.getCraftingResult} 每次返回 {@code recipeOutput.copy()}，所以在匹配阶段盖章不会污染配方本体。
     */
    @Inject(method = "findMatchingRecipe", at = @At("RETURN"), cancellable = true)
    private void pe$preserveBucketFluids(InventoryCrafting craftMatrix, World world,
            CallbackInfoReturnable<ItemStack> cir) {
        ItemStack result = cir.getReturnValue();
        if (result == null) return;
        // 替身网格里没有真正的源桶（那个槽已经被换成普通水桶了），别再往下走一层。
        if (craftMatrix instanceof WaterBucketSubstitutedGrid) return;

        // preserveFluids 就地往这份结果上盖章（它本来就是 recipeOutput.copy() 出来的新对象），再把同一个对象交回去。
        cir.setReturnValue(WaterBucketCrafting.preserveFluids(result, craftMatrix));
    }
}
