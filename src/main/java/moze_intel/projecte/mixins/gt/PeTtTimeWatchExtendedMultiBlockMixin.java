package moze_intel.projecte.mixins.ae2;

import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 扩展多方块的怀表扣电拦截（{@code MTEExtendedPowerMultiBlockBase.drainEnergyInput(long)}，{@code :92-94}）。
 *
 * <p><b>为什么必须单独一处。</b>这个覆盖体把电交给
 * {@code ExoticEnergyInputHelper.drainEnergy(aEU, getExoticAndNormalEnergyHatchList())}（{@code :93}），
 * 完全不经过基类 {@code MTEMultiBlockBase.drainEnergyInput}（{@code :1511}）的实现；打基类那一处对
 * GT++ / TecTech 的机器一律不生效（规格 12.3 的注意事项、验收 20）。</p>
 *
 * <p><b>与既有 cosmic mixin 的条件互斥。</b>{@code PeGtExtendedCosmicEnergyMixin} 也注在同一个方法头，
 * 但它的守卫是「cosmic 可达才付款」，这里的守卫是「cosmic 不可达且怀表付款窗口开着才付款」，
 * 两者条件互补，同一笔 drain 只有一方扣款；<b>不依赖</b> {@code @Inject} 的 priority 去抢顺序
 * （规格 13.3 第 3 条、验收 30）。</p>
 *
 * <p>进度注入不在这里：扩展多方块没有覆盖 {@code runMachine}，基类那份
 * {@code PeTtTimeWatchMultiBlockMixin} 加上的 {@code Accelerable} 接口与实现由子类原样继承。</p>
 */
@Mixin(value = MTEExtendedPowerMultiBlockBase.class, remap = false)
public abstract class PeTtTimeWatchExtendedMultiBlockMixin {

    /**
     * 拦截扣电：cosmic 可达就让位（不设返回值），否则怀表付款窗口开着时由怀表付（规格 14.4）。
     */
    @Inject(method = "drainEnergyInput(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void timewatch$pay(long aEU, CallbackInfoReturnable<Boolean> result) {
        if (TimeWatchPaymentContext.cosmicReachable(this)) return;
        if (!TimeWatchPaymentContext.isActive()) return;
        if (aEU <= 0L) {
            result.setReturnValue(true);
            return;
        }
        result.setReturnValue(
            TimeWatchPaymentContext.payMachineEnergy(aEU, TimeWatchPaymentContext.isSteamPowered(this)));
    }
}
