package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.PeBioVatHost;

/**
 * <b>天国计划那一行的"物品输入不扣料"（NC / 催化剂），挂在两台宿主共用的唯一扣料点上。</b>
 *
 * <p><b>扣料点只有一个。</b>整条链是 {@code ProcessingLogic.validateAndCalculateRecipe} → {@code createParallelHelper}
 * → {@code helper.build()}；{@code ProcessingLogic} 在 {@code :546} 用 {@code .setConsumption(true)} 打开它，
 * {@code ParallelHelper.build()} 里四处 {@code inputConsumer.consume(...)}（{@code ParallelHelper.java:485,490,492,517}）
 * 是<b>全部</b>的扣料动作，而这个 consumer 的默认值是 {@code GTRecipe::consumeInput}
 * （{@code ParallelHelper.java:118}）。所以不需要碰配方对象，也不需要碰每台机器各自的扣料写法：换掉 consumer 就换掉了
 * 这一次检查的扣料行为。</p>
 *
 * <p><b>{@code GTRecipe.consumeInput} 自己就能只扣流体。</b>它在 {@code GTRecipe.java:487} 开头遍历
 * {@code mFluidInputs} 扣流体，然后 {@code if (aInputs == null || aInputs.length == 0) return;}
 * （{@code :511-513}）——物品那一半整段跳过。于是"只扣流体"不需要重写它，只要传一个空物品数组进去，流体那一侧的匹配与
 * {@code remainingCost} 账仍然逐字是 GT 自己的。这是本注入存在的唯一理由：把物品数组换成空的，而<b>不动</b>
 * {@code ParallelHelper.itemInputs} 字段本身——后者还代表"机器手上有这些物品"，并行数计算与产物计算都要读它。</p>
 *
 * <p><b>为什么不是 {@code ProcessingLogic.createParallelHelper}。</b>那条路被十台机器 override
 * （{@code MTEQuantumForceTransformer:444} 等，见 {@code PeGtProcessingLogicAccess} 的类注释），包括本任务的两台宿主
 * （{@code MTEBioVat$1}、{@code TST_BiosphereIII$1}）——在基类上注入根本收不到它们的调用。{@code ParallelHelper.build()}
 * 没有被任何子类 override，是这条链上唯一一个"不管谁建的 helper 都要经过"的点。</p>
 *
 * <p><b>那个 consumer 本体不住在这里。</b>{@link PeBioVatHost#fluidsOnlyConsumer()} 持有它：mixin 类在运行期被合并进目标类，
 * 而方法引用编译成的 {@code invokedynamic} 把实现方法的 {@code MethodHandle} 写在常量池里，那不是一条可重定位的调用指令。
 * 把这样的引用留在 mixin 里就押在"合并时会改写句柄 owner"上，押错的后果是只在游戏里走到 {@code build()} 那一刻才炸的
 * {@code NoSuchMethodError}。这个类因此只做一次字段赋值，引用的是普通类里的一个普通对象。</p>
 *
 * <p><b>零改变。</b>{@code build()} 在每次配方检查里被调用一次，helper 也是每次新建的
 * （{@code ProcessingLogic.java:537-547}），所以这里写下的 consumer 只活这一次检查，不会渗到下一炉、也不会渗到别的机器。
 * 第一个语句问 {@link PeBioVatHost#resolve}：不是培养缸宿主、或者不是天国计划，就直接返回，consumer 保持原生那个。</p>
 */
@Mixin(value = ParallelHelper.class, remap = false)
public abstract class PeGtBioVatNoConsumeMixin {

    /** {@code ParallelHelper.java:29}: {@code protected IVoidable machine}，用来问"这是不是培养缸宿主"。 */
    @Shadow
    protected IVoidable machine;

    /** {@code ParallelHelper.java:118}: 默认 {@code GTRecipe::consumeInput}，本注入在必要时换掉它。 */
    @Shadow
    protected ParallelHelper.InputConsumer inputConsumer;

    /**
     * 天国计划下手：这一次检查只扣流体，物品一件不动。
     *
     * <p>HEAD 而不是 TAIL：{@code build()} 一开始就要按输入算并行数、随后在 {@code :485-517} 分几次扣料，所有
     * {@code consume} 都发生在方法体内，HEAD 是唯一"还没扣过任何东西"的时刻。</p>
     */
    @Inject(method = "build()Lgregtech/api/util/ParallelHelper;", at = @At("HEAD"), require = 1)
    private void pe$spareItemInputs(CallbackInfoReturnable<ParallelHelper> cir) {
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve(this.machine);
        if (!snapshot.isHeaven()) return;
        this.inputConsumer = PeBioVatHost.fluidsOnlyConsumer();
    }
}
