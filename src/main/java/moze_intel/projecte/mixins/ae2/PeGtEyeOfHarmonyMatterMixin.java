package moze_intel.projecte.mixins.ae2;

import java.util.HashMap;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.PeEohMatterRecipes;
import tectech.recipe.EyeOfHarmonyRecipe;
import tectech.recipe.EyeOfHarmonyRecipeStorage;

/**
 * 鸿蒙之眼的暗物质 / 红物质标记。两处注入，一处在建表之后，一处在查表之前。
 *
 * <p><b>{@code <init>} 的 RETURN：为什么是"之后"而不是"之前"。</b>TecTech 的构造器干两件事——先由字段初始化
 * 把每个维度算成一张 {@code EyeOfHarmonyRecipe} 塞进 {@code recipeHashMap}（{@code :58-103}），再由构造器体
 * 把这张表里的每条配方 {@code addTo(eyeOfHarmonyRecipes)}（{@code :110-141}）。要汇总"已知所有配方"就必须
 * 站在这两件事都做完的时刻，而且必须晚于第三方模组的插队：ScienceNotLeisure 用
 * {@code @Redirect} 改的是那次 {@code HashMap#values()} 调用（{@code MixinEyeOfHarmonyRecipeStorage:29-37}），
 * 它在字节码里位于循环之前，所以无论两个 mixin 谁先应用，运行期都必然是"它 putAll → GT 遍历 → 本注入"。
 * 这也正是 {@code require = 1} 的意义：GT 换了构造器形状就在应用期报错，而不是安静地汇总出一张少了几条的
 * 表（那种失效没有日志、没有异常，只有玩家发现暗物质的平均对不上）。</p>
 *
 * <p><b>{@code recipeLookUp} 的 HEAD：普通物品必须在这一层答。</b>原逻辑是
 * {@code blocksMapInverted.get(Block.getBlockFromItem(stack.getItem()))}（{@code :105-108}）：暗物质/红物质是
 * 普通 {@code Item}，{@code getBlockFromItem} 返回 {@code Blocks.air}，倒排表里没有它，于是永远
 * {@code NO_RECIPE}。HEAD 注入因此不只是"方便"，它是这类标记唯一能成立的挂载点。命中才
 * {@code setReturnValue}，其余一律放行——包括 ScienceNotLeisure 自己那张按
 * {@code unlocalizedName + "_" + damage} 键查同一张表的注入（它查不到就 {@code return}，不 cancel，
 * 两条 HEAD 注入因此可以共存而不互相遮挡）。</p>
 *
 * <p><b>不改 {@code processRecipe}。</b>并行、星阵、成功率、产率、失败吐时空、EU 记账全部沿用 GT 自己的代码；
 * 本模组只是在"查哪张配方"这一步换了个答案。唯一需要遵守的约定是流体表末尾两项的位置（星物质 / 特殊物质），
 * 那一条由 {@link PeEohMatterRecipes} 在造表时保证。</p>
 */
@Mixin(value = EyeOfHarmonyRecipeStorage.class, remap = false)
public abstract class PeGtEyeOfHarmonyMatterMixin {

    /** GT 的维度 → 配方表；ScienceNotLeisure 的自定义配方也在里面（它的 {@code @Redirect} 在循环前 putAll）。 */
    @Shadow
    @Final
    private HashMap<String, EyeOfHarmonyRecipe> recipeHashMap;

    /**
     * 汇总全部已知配方，建出暗物质（平均）与红物质（总和）两张，并把它们注册进 NEI 表。
     *
     * <p>包 {@code Throwable}：这段跑在 GT 的构造器里，而构造器跑在 {@code FMLLoadCompleteEvent}。让一个
     * 汇总异常冒出去就是整局加载失败，代价远大于"少了两个标记"。</p>
     */
    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void pe$buildMatterRecipes(CallbackInfo callback) {
        PeEohMatterRecipes.pe$build(recipeHashMap.values());
    }

    /** 暗物质/红物质当标记：命中就取代原查表（原查表对普通物品必然答 null）。 */
    @Inject(method = "recipeLookUp", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$lookupMatterRecipe(ItemStack stack, CallbackInfoReturnable<EyeOfHarmonyRecipe> callback) {
        final EyeOfHarmonyRecipe recipe = PeEohMatterRecipes.pe$lookup(stack);
        if (recipe != null) callback.setReturnValue(recipe);
    }
}
