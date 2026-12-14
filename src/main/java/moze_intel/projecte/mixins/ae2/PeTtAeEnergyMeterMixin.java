package moze_intel.projecte.mixins.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.me.cache.EnergyGridCache;
import moze_intel.projecte.integration.ae2.AEIntegration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 怀表的"按件计费"量尺：把 AE 网格的每一次 <b>{@code MODULATE}</b> 扣电量交给
 * {@link AEIntegration#aeBusMeterAdd(double)}。
 *
 * <p><b>为什么在这里，而不在总线里。</b>两个总线都不返回"这一轮搬了几件"：{@code PartImportBus#importStuff}
 * 只回 {@code boolean}、{@code PartExportBus#pushItemIntoTarget} 只回 {@code void}，件数被消化进私有字段
 * {@code itemToSend} 之后就没了。而 AE 自己<b>按件 1:1 扣电</b>，那个额度就是件数
 * （{@code Platform.java:1252} 扣 {@code retrieved}、{@code :1282-1287} 扣
 * {@code ceilDiv(stored, typeMultiplier)}），所以扣电点是唯一"件数一定经过"的地方。</p>
 *
 * <p><b>为什么取三参数这个重载。</b>{@code EnergyGridCache#extractAEPower(double, Actionable, PowerMultiplier)}
 * 是 {@code IEnergyGrid} 对外的入口（{@code EnergyGridCache.java:200-204}），它内部才把额度和乘子换算成
 * 原始电量并递归到 {@code Set} 版本（{@code :232-280}）。挂在入口上，收到的是<b>调用方视角的额度</b>
 * ——对物品正好是件数，不用自己除回 {@code PowerMultiplier.CONFIG.multiplier}；而且创造能源元件那条
 * {@code infinite} 早退（{@code :238-244}）在这条路的下游，同样被计数。</p>
 *
 * <p><b>对全服零影响。</b>{@link AEIntegration#aeBusMeterAdd} 在窗口没开时第一句就 return，窗口只由
 * {@code PeTtAeBusMixin.timewatch$advance} 打开（服务端主线程、同步、{@code finally} 关闭），
 * 所以空闲功耗（{@code EnergyGridCache.java:171-177}）、终端、机器的一切扣电都不进账。</p>
 *
 * <p><b>{@code require = 1}</b>：AE2 改结构时启动即失败，而不是静默变成"加速免费"。这一点尤其重要——
 * 这条 mixin 失效时的唯一症状是"东西在搬、钱没扣"。</p>
 */
@Mixin(value = EnergyGridCache.class, remap = false)
public abstract class PeTtAeEnergyMeterMixin {

    @Inject(method = "extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D",
        at = @At("HEAD"), require = 1)
    private void timewatch$meterBusPower(double amt, Actionable mode, PowerMultiplier multiplier,
        CallbackInfoReturnable<Double> result) {
        // SIMULATE 不扣电（EnergyGridCache.java:247-256 提前返回），只有 MODULATE 才是真花钱
        if (mode == Actionable.MODULATE) AEIntegration.aeBusMeterAdd(amt);
    }
}
