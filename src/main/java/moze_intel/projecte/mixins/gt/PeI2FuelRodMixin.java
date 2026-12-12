package moze_intel.projecte.mixins.ae2;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import ic2.api.reactor.IReactor;
import ic2.core.item.reactor.ItemReactorUranium;
import moze_intel.projecte.integration.gt.PeI2ReactorLink;

/**
 * 燃料棒耐久消耗的改造：MOX 之梦下 MOX 棒每次只有 25% 的概率真的扣那 1 点耐久（铀棒仍 100%），
 * 声子循环下所有燃料棒 50%，其余情况走原版。概率本身不在这里，全在
 * {@link PeI2ReactorLink#pe$fuelWearAllowed(Object, Object)}——本类只负责把"这一次要扣耐久的棒"也递进去，
 * 因为 25% 那条规则必须区分 MOX 与铀棒。
 *
 * <p><b>注入点。</b>{@code ic2.core.item.reactor.ItemReactorUranium#processChamber} 的第 90-91 行
 * {@code else if (heatRun) { applyCustomDamage(stack, 1, null); }} 是全类唯一的耐久扣除处（第 88 行的耗尽判定不动，
 * 它只是"耐久见底就变成枯竭燃料棒"的收尾，正好也是跳过若干次扣除之后该发生的事）。{@code processChambers}
 * 每个周期跑两趟（{@code RTE:543-557}，{@code heatRun} 为 {@code pass == 0}），所以这个调用点每周期只会命中一次
 * ——"每跳 25%/50%"就是每 20 game tick 一次。</p>
 *
 * <p><b>为什么 {@code @At} 的 owner 写的是 {@code ItemReactorUranium} 而不是 {@code ItemGradualInt}。</b>
 * {@code applyCustomDamage} 的声明类确实是 {@code ItemGradualInt}（{@code ItemGradualInt.java:50}），但这颗 jar 里
 * {@code processChamber} 那一次 {@code INVOKEVIRTUAL} 的常量池 Methodref owner 就是 {@code ItemReactorUranium}：
 * {@code #118 = Methodref #2.#117 // ic2/core/item/reactor/ItemReactorUranium.applyCustomDamage:(...)Z}，
 * 而 {@code #2 = Class // ic2/core/item/reactor/ItemReactorUranium}（{@code javap -v}）。Mixin 的 {@code @At} 按常量池里
 * 的 owner 精确匹配，写错只会得到 {@code Scanned 0 target(s)} + {@code require = 1} 的启动失败。handler 的第一个参数
 * 也按这个 owner 取类型。</p>
 *
 * <p><b>为什么 MOX 也覆盖。</b>{@code ItemReactorMOX extends ItemReactorUranium} 只覆写了 {@code getFinalHeat} 与
 * {@code getDepletedStack}，没有覆写 {@code processChamber}——铀棒与 MOX 棒跑的是同一段字节码，改基类这一处即两者皆改。
 * 于是 {@code self} 的静态类型是 {@code ItemReactorUranium}、运行期类型可能是 {@code ItemReactorMOX}，
 * 桥里就是拿这个区别做 25% 的判定。</p>
 */
@Mixin(value = ItemReactorUranium.class, remap = false)
public abstract class PeI2FuelRodMixin {

    /**
     * 掷骰失败就跳过这一次耐久扣除。{@code applyCustomDamage} 的返回值在原版调用点被丢弃（语句），所以这里返回
     * {@code false} 与返回 {@code true} 在语义上等价于"跳过/执行"，不会影响别的分支。
     *
     * @param self 目标实例（Mixin 的实例 handler 把调用接收者作为第一个参数传进来；MOX 棒也会走到这里）
     * @param stack 燃料棒
     * @param damage 原版要扣的量（1）
     * @param src 原版传的 null
     * @param reactor 目标方法的第一个参数：反应堆，用来查本模组的登记
     */
    @Redirect(method = "processChamber(Lic2/api/reactor/IReactor;Lnet/minecraft/item/ItemStack;IIZ)V",
            at = @At(value = "INVOKE",
                    target = "Lic2/core/item/reactor/ItemReactorUranium;applyCustomDamage(Lnet/minecraft/item/ItemStack;ILnet/minecraft/entity/EntityLivingBase;)Z"),
            require = 1)
    private boolean pe$fuelWear(ItemReactorUranium self, ItemStack stack, int damage, EntityLivingBase src,
            IReactor reactor) {
        if (PeI2ReactorLink.pe$fuelWearAllowed(reactor, self)) return self.applyCustomDamage(stack, damage, src);
        return false;
    }
}
