package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.util.VoidProtectionHelper;

/**
 * <b>GT 输出空间计算里的整数溢出：把「溢出成负数」饱和成「无穷大」，而不是被读成「一格都没有」。</b>
 *
 * <p><b>问题（2026-11-23 实机实测，工业高炉）。</b>{@code VoidProtectionHelper#calculateMaxItemParallels} 每见到一个
 * 空槽位就做一次</p>
 *
 * <pre>batch += (partial + stack.getMaxStackSize()) / tCraftSize;   // batch 是 int</pre>
 *
 * <p>而 GT 自己在 {@code :326} 写下了这段算术的前提：「we ignore the bus inventory stack limit here as no one set it
 * to anything other than 64」。整合包里装了 <b>InfiniStack</b>，{@code getMaxStackSize()} 因此返回
 * <b>1,000,000,000</b>（实测：探针读到 {@code outMax=1000000000}），前提不再成立：</p>
 *
 * <pre>32 个空槽 × (1e9 / 4) = 8,000,000,000        → int 截断 → -589,934,592
 * Math.min(-589934592, 128) = -589934592        → maxParallel <= 0
 * isItemFull = true                             → 机器报「物品输出空间不足」，一配都不跑</pre>
 *
 * <p>实测的 {@code calcReturn=-589934592} 与上式逐位相同。这不是本模组仓室的问题：任何开了防溢出、空输出槽位足够多、
 * 且产物每配件数够小的多方块机器都会撞上，与装的是哪家的总线无关。</p>
 *
 * <p><b>为什么饱和是「忠实」的修法而不是糊一层。</b>{@code batch} 从 0 起，累加项恒 {@code >= 0}
 * （{@code tCraftSize} 在前面已被 {@code if (itemStackSize <= 0) continue} 挡掉非正值，
 * {@code getMaxStackSize()} 不可能为负），另一处赋值只有 {@code Integer.MAX_VALUE}（{@code voidStacks} 那一支）。
 * 所以<b>负数当且仅当溢出</b>；而溢出意味着真实容量已经超过 {@code Integer.MAX_VALUE}，也就是「随便放」。
 * 把它读成 {@code Integer.MAX_VALUE} 与 GT 在不溢出时会给出的答案完全一致（{@code min(MAX, maxParallel)} 仍是
 * {@code maxParallel}），既不放宽也不收紧任何真实场景。</p>
 *
 * <p><b>为什么两处都修。</b>流体那一支的加法形式完全相同（{@code batch += (partial + tSpaceLeft) / tCraftSize}），
 * 而 {@code tSpaceLeft} 对一台 ME 输出仓直接取 {@code Integer.MAX_VALUE}（{@code :223/:265}）—— 两个 ME 仓就足以
 * 溢出成负数。同一个 bug 的两个实例，用同一条判据修。</p>
 *
 * <p><b>为什么注入在 RETURN 而不是改那个循环。</b>循环体是 GT 的私有实现，改它要么伪造数据、要么 @Overwrite
 * （本工程对 {@code @Overwrite} 的纪律是 0）。RETURN 上的 {@code setReturnValue} 只否决一个数值，控制流、早退
 * （{@code tItemOutputMap} 为空时返回 {@code maxParallel}）与「一格都没有 → 0」这三种出口全部保持 GT 自己的。</p>
 *
 * <p><b>为什么不加配置开关。</b>负返回值的可达路径只有溢出这一条，饱和不改变任何非溢出结果，因此没有「玩家想关掉」的
 * 场景。开关的代价是又多一个默认值要靠猜，而这条判据是可以用上面的枚举证死的。</p>
 */
@Mixin(value = VoidProtectionHelper.class, remap = false)
public abstract class PeGtVoidParallelOverflowMixin {

    /** 物品侧：{@code batch} 溢出成负数 = 真实容量超过 {@code int}，答「无限」。 */
    @Inject(method = "calculateMaxItemParallels", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$saturateItemParallels(CallbackInfoReturnable<Integer> cir) {
        final Integer value = cir.getReturnValue();
        if (value != null && value.intValue() < 0) cir.setReturnValue(Integer.valueOf(Integer.MAX_VALUE));
    }

    /** 流体侧：同一个加法形式，同一个判据（{@code tSpaceLeft} 对 ME 输出仓是 {@code Integer.MAX_VALUE}）。 */
    @Inject(method = "calculateMaxFluidParallels", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$saturateFluidParallels(CallbackInfoReturnable<Integer> cir) {
        final Integer value = cir.getReturnValue();
        if (value != null && value.intValue() < 0) cir.setReturnValue(Integer.valueOf(Integer.MAX_VALUE));
    }
}
