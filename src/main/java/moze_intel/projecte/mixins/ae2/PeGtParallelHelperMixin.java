package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeChanceCollapseHelper;

/**
 * <b>The one site the probability collapse is allowed to reword, and it rewords only its own case.</b>
 *
 * <p>{@code ParallelHelper.determineParallel} answers {@code INTERNAL_ERROR} when the settlement ends with no parallels at
 * all ({@code ParallelHelper.java:497-500}). For a collapsed recipe that outcome is reachable <em>by design</em>: the
 * rounded count is {@code P - P % L}, so an affordable {@code P_max} below one {@code L} rounds to zero. Reporting
 * {@code INTERNAL_ERROR} there would be false - nothing is broken, the batch simply cannot be made integer-exact at this
 * size - and it would send a player looking for a fault instead of for more input.</p>
 *
 * <p><b>Why a field redirect and not an {@code @Inject}.</b> The constant is a {@code public static final} field
 * ({@code CheckRecipeResultRegistry.INTERNAL_ERROR}), read once in that branch; a redirect on the {@code GETSTATIC} hands
 * this handler exactly that read and nothing else, so the branch's own control flow - including the {@code return} right
 * after it - stays GregTech's. An injection at the branch would have to reproduce the store and the return.</p>
 *
 * <p><b>The guard is the helper's own class.</b> Every other multiblock in the game shares this method; the handler
 * answers the original constant unless the helper on {@code this} is a {@link PeChanceCollapseHelper} that says it is the
 * reason (it also requires {@code P_max > 0} and {@code P_used == 0}, so the plain zero-parallel case - no recipe, no
 * inputs - keeps its stock answer). Guarded so a throwable answers the original: a diagnostic-level failure must never
 * turn a stopped machine into a crashed one.</p>
 *
 * <p><b>角色 7 的第二个用途：把"这一批属于哪台机器"桥出去。</b>消声仓的输入回收挂在
 * {@code SingleRecipeCheck#checkRecipeInputs} 上，而那个方法拿不到机器（{@code SingleRecipeCheck.java:59-67} 的字段只有
 * 配方与两张成本表）；机器在这一侧的 {@code machine} 字段（{@code ParallelHelper.java:29}）。两次真扣料调用
 * （{@code ParallelHelper.java:479} 与 :513）都在 {@code determineParallel} 体内，所以在它的 HEAD 上立一个线程内引用、
 * RETURN 上清掉，注入点只读那一份——<b>不新造第二张"机器 → 方块"表</b>，那张表只有
 * {@link moze_intel.projecte.integration.gt.PeBigParallel} 的 {@code PE_HOSTS} 一张。</p>
 *
 * <p><b>每一句都包在 try/catch 里，理由与上面那条 redirect 相同。</b>头一次写失败最多让这一批没有桥（注入点读到
 * {@code null} 后零效果退出），绝不能让一台与这个模组无关的机器因为一条诊断而结算失败。</p>
 */
@Mixin(value = ParallelHelper.class, remap = false)
public abstract class PeGtParallelHelperMixin {

    /** {@code ParallelHelper.java:49}: {@code protected int currentParallel}, still {@code 0} in the branch this patches. */
    @Shadow
    protected int currentParallel;

    /**
     * {@code ParallelHelper.java:29}: the machine this helper is settling for. Only read here - the field is GregTech's and
     * every write to it stays GregTech's ({@code setMachine}).
     */
    @Shadow
    protected IVoidable machine;

    @Redirect(
        method = "determineParallel()V",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/recipe/check/CheckRecipeResultRegistry;INTERNAL_ERROR:Lgregtech/api/recipe/check/CheckRecipeResult;"),
        require = 1)
    private CheckRecipeResult pe$zeroParallel() {
        final CheckRecipeResult original = CheckRecipeResultRegistry.INTERNAL_ERROR;
        try {
            if (currentParallel > 0) return original;
            // The type test lives on the collapse side: a class mixin cannot ask instanceof against a final class it does
            // not extend, and this handler must not widen that class just to be able to ask.
            final PeChanceCollapseHelper helper = PeChanceCollapseHelper.pe$asCollapse(this);
            if (helper == null) return original;
            final CheckRecipeResult custom = helper.pe$needParallelResult();
            return custom == null ? original : custom;
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtParallelHelperMixin.pe$zeroParallel", t);
            return original;
        }
    }

    /**
     * 桥的写口：{@code determineParallel} 开始之前，把这一侧的 {@code machine} 交给
     * {@link MTEHatchProjectEBase#pe$enterRecipeMachine(IVoidable)}。
     *
     * <p>放在 HEAD 而不是 {@code setMachine} 上：一次 helper 只结算一次，而 {@code setMachine} 可能在别的线程/别的时刻被
     * 调到（构造期、机器换主人），那时并没有一次结算在进行，记下来只会让桥说出一个过期答案。</p>
     */
    @Inject(method = "determineParallel()V", at = @At("HEAD"), require = 1)
    private void pe$enterRecipeMachine(CallbackInfo ci) {
        try {
            MTEHatchProjectEBase.pe$enterRecipeMachine(this.machine);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtParallelHelperMixin.pe$enterRecipeMachine", t);
            // 写失败时也要清：上一次调用留下的机器绝不能被这一批误用。
            MTEHatchProjectEBase.pe$leaveRecipeMachine();
        }
    }

    /**
     * 桥的读口之后的清理：无论这一批算出了几个并行、有没有早退，RETURN 都把引用摘掉。
     *
     * <p>{@code @Inject} 的 RETURN 在方法抛异常时不会跑，这是本注入唯一的缺口；下一次 HEAD 会覆盖它，而且桥的唯一读者
     * 只在 {@code checkRecipeInputs(true, ...)}（即本方法体内）里被调用，所以一条脏引用最多停留到下一次结算。</p>
     */
    @Inject(method = "determineParallel()V", at = @At("RETURN"), require = 1)
    private void pe$leaveRecipeMachine(CallbackInfo ci) {
        try {
            MTEHatchProjectEBase.pe$leaveRecipeMachine();
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtParallelHelperMixin.pe$leaveRecipeMachine", t);
        }
    }
}
