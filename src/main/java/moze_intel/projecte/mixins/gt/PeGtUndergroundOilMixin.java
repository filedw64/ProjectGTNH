package moze_intel.projecte.mixins.ae2;

import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.common.UndergroundOil;
import moze_intel.projecte.integration.gt.PeOilFieldGuard;

/**
 * <b>角色 63 的抽取入口：被护住的区块照常出油，存量不减。</b>
 *
 * <p><b>为什么打在 {@code UndergroundOil.undergroundOil} 上，而不是打在某台机器上。</b>这个静态方法是 GT 里"从区块
 * 油田取油"的唯一入口（{@code MTEOilDrillBase.pumpOil} 对每个区块调它，别的泵也是），所以在这里拦一次，护脉对油机、
 * 对任何调用方都成立，而且不需要知道宿主是谁。方法有四个重载，描述符把目标钉死在
 * {@code (World, int, int, float)} 那一个上：其余三个（{@code Chunk} 版、{@code IGregTechTileEntity} 版、读物版）都只是
 * 转调它，拦中间那一层等于全拦。</p>
 *
 * <p><b>为什么只拦 {@code coefficient >= 0}。</b>负系数是"读物"路径（油机用它算现值），它同样会改写这一格的存量
 * （{@code amount <= DIVIDER} 时清零，见 {@code UndergroundOil.java:110-118}）；护脉不应该连读都改语义，所以读物照旧
 * 走 GT 自己那一支，只有"抽取"被替换。替换产生的结果与 GT 的抽取分支逐项相同：{@code floor(存量 × 系数 / DIVIDER)}
 * 就是 GT 给的 {@code fluidExtracted}，唯一省掉的是后面那一次 {@code changeAmount(-decrease)}。</p>
 *
 * <p><b>幂等与无副作用。</b>没有登记护脉的区块（绝大多数）在第一行就返回，GT 的行为逐字节不变；{@code require = 1} 让
 * "这个方法没找到"变成构建期错误，而不是运行期一次静默的失效。</p>
 */
@Mixin(value = UndergroundOil.class, remap = false)
public abstract class PeGtUndergroundOilMixin {

    @Inject(
        method = "undergroundOil(Lnet/minecraft/world/World;IIF)Lnet/minecraftforge/fluids/FluidStack;",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private static void pe$keepField(World world, int chunkX, int chunkZ, float coefficient,
        CallbackInfoReturnable<FluidStack> cir) {
        if (world == null || world.isRemote || coefficient < 0.0F) return;
        if (!PeOilFieldGuard.pe$isProtected(world, chunkX, chunkZ)) return;
        cir.setReturnValue(PeOilFieldGuard.pe$pumpWithoutConsuming(world, chunkX, chunkZ, coefficient));
    }
}
