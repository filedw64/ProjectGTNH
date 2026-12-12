package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchAirIntake;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTELargeRocketEngine;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * 角色 15 的 2e9 容量在 GT++ 火箭引擎上溢出的根治（PLAN §0.0 覆盖 3、R1）。
 *
 * <p><b>目标：{@code gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTELargeRocketEngine}
 * （本工程编译依赖里的 GT5U 5.09.51.482 源码 {@code MTELargeRocketEngine.java}）。</b>包名按源码树读到的写，不是
 * 凭记忆：任务里"tileentities.multi.gtpp"那一条与同一棵源码树不符，以源码为准。</p>
 *
 * <p><b>为什么要动它。</b>这台机器是<b>唯一</b>消费 {@code mAirIntakes} 内容的机器，而它把每个进气仓的
 * {@code mFluid.amount} <b>用 int 累加</b>：{@code getAir()}（:237-252）一次、{@code checkProcessing}（:270-275）
 * 再一次。一条 hatch 链最多允许 8 个进气仓（:158、:166，{@code atLeast} 的 count 是上限），所以两个灌满的泛银河
 * 进气仓（2e9 + 2e9）就溢出成负数 → {@code aircount < aAirToConsume} 成立 → 机器 {@code no_air} 停机。
 * 暗/红物质档（256,000 / 7,680,000）加起来也离 {@code Integer.MAX_VALUE} 很远，不受影响。</p>
 *
 * <p><b>改的是什么（两处都是同一件事）。</b>求和先用 {@code long} 累加，再饱和回 {@code int}
 * （{@code (int) Math.min(Integer.MAX_VALUE, total)}）：{@code no_air} 的语义不变（"气不够"仍然停机），只有"气够却
 * 因为溢出被判成负数"这一条被修掉。液态/稀有模式在这台机器上仍然是没气——它只认 {@code Materials.Air.getGas(1)}
 * （:246、:303），那是玩家自选模式的结果，不是 bug，文档里写明。</p>
 *
 * <p><b>为什么两个注入点都是 HEAD + 整段接管。</b>要改的正是方法<b>自己算出来的那个数</b>（{@code getAir()} 的返回值、
 * {@code checkProcessing} 里第二次求和的结果），而那个数只存在于局部变量里：{@code @Redirect} 只能改"逐个 int 相加"，
 * 那仍然会溢出；{@code @ModifyVariable} 改不到累加过程。所以两处都从 HEAD 取消原方法并<b>等价重放</b>它的方法体，
 * 只把两处求和换成 long。{@code require = 1} 让"名字写错"变成启动即失败，而不是安静地什么都不做（同
 * {@code AEMixinPlugin} 里 {@code TaskProgressAccessorMixin} 的那条理由）。</p>
 *
 * <p><b>重放的范围与依据。</b>{@code getAir()} 只有那个求和；{@code checkProcessing()} 的方法体（GT++
 * {@code MTELargeRocketEngine.java:261-337}）逐行照抄，<b>只改</b>第 270-275 行那一个 {@code int aTotalAir} 累加：
 * 其余的顺序、早退、{@code stopMachine} 的原因、{@code freeFuelTicks}/{@code mEfficiency} 的归零、CO₂ 与液氢的
 * 消耗、燃料匹配与四个返回点全部保持原样。{@code int} 那一份在 8 个满仓时是负数，所以"气够却跳过扣气"这条也在
 * 这里一并修掉。{@code no_air}/{@code no_co2}/{@code NO_FUEL_FOUND} 三个答案的字面值一个都没改。</p>
 *
 * <p><b>两处等价性说明。</b>{@code Materials.Air.getGas(1)} 是原方法 {@code setAir()} 里给静态字段赋的同一个表达式
 * （:228-235），只是本类不去读写 GT++ 的私有静态字段——一条 {@code FluidStack} 比较用不着它。燃料那一侧
 * {@code hatchFluid1.isFluidEqual(sAirFluidStack)} 同样换成同一个表达式的结果。列表访问走
 * {@code MTELargeRocketEngine} 的 {@code public mAirIntakes}（{@code GTPPMultiBlockBase.java:105}），不需要反射。</p>
 *
 * <p><b>Package note.</b> 文件放在 {@code mixins/gt} 下，但声明的是 {@code moze_intel.projecte.mixins.ae2}——
 * {@code mixins.ProjectE.json} 的 {@code package} 只有这一个（:4），注册表 {@code AEMixinPlugin.getMixins()} 也在
 * 这个包里；{@code PeGtAirIntakeMixin} 用的是同一条约定。加载由 {@code shouldApplyMixin} 的默认分支决定
 * （目标类在 GT5U 里，永远在场），无额外门卫。</p>
 */
@Mixin(value = MTELargeRocketEngine.class, remap = false)
public abstract class PeGtRocketEngineMixin {

    /**
     * 本机当前产出的 EU/t：原方法体把它除 100 当作 {@code aAirToConsume}（:265），也就是每批要扣的"空气"量。
     * {@code protected} 且声明在目标类自己身上，所以只能 {@code @Shadow}。
     */
    @Shadow(remap = false)
    protected int euProduction;

    /** 免费燃料还剩几 tick（:263、:273、:290、:326、:335）；一次 tick 级别的簿记，重放必须写同一个字段。 */
    @Shadow(remap = false)
    protected int freeFuelTicks;

    /** 液氢助推状态（:300、:306）：{@code consumeLOH()} 的答案，决定 {@code setEUProduction} 与 {@code consumeFuel} 的倍率。 */
    @Shadow(remap = false)
    protected boolean boostEu;

    /** 当前燃料值（:314，由 {@code aFuel.mSpecialValue * 3} 算出）；重放里写同一个字段。 */
    @Shadow(remap = false)
    protected int fuelValue;

    /** 当前燃料余量（:315，本次燃料的升数）；重放里写同一个字段。 */
    @Shadow(remap = false)
    protected int fuelRemaining;

    /**
     * {@code getAir()}（:237-252）的整段接管：只有那一处 int 求和。
     *
     * <p>原方法的三个分支逐个重放：没有进气仓答 0、空栈跳过、{@code isFluidEqual} 只认气态空气、最终答案饱和回
     * {@code int}。抛出去的异常（材质表被改写之类）不改回调：目标方法体照常执行，机器退回到它自己的 int 求和——
     * 与未装本 mixin 完全一致。</p>
     */
    @Inject(method = "getAir", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$longAirTotal(CallbackInfoReturnable<Integer> cir) {
        try {
            PEDiagnostics.mark("rocket.getAir");
            final int total = pe$saturatedAir();
            cir.setReturnValue(Integer.valueOf(total));
        } catch (Throwable t) {
            // 回调未设置返回值：机器仍然按自己的 int 求和回答，与本次注入之前一样。
            PEDiagnostics.note("rocket.getAir", t);
        }
    }

    /**
     * {@code getAir()} 的答案：所有"装的是气态空气"的进气仓的 {@code mFluid.amount} 之和，{@code long} 累加、饱和回
     * {@code int}。
     *
     * <p>饱和点是 {@code Integer.MAX_VALUE} 而不是钳到某个"够用"的值：{@code aAirToConsume} 是
     * {@code euProduction / 100}，本身也是 int，所以只要真实总量超过 {@code Integer.MAX_VALUE}，饱和值一定
     * {@code >=} 任何一个可能的 {@code aAirToConsume}——这正好是 {@code no_air} 判据想要的答案。</p>
     */
    private int pe$saturatedAir() {
        final ArrayList<MTEHatchAirIntake> intakes = pe$self().mAirIntakes;
        if (intakes == null || intakes.isEmpty()) return 0;
        final FluidStack air = Materials.Air.getGas(1);
        long total = 0L;
        for (MTEHatchAirIntake intake : intakes) {
            if (intake == null) continue;
            final FluidStack held = intake.mFluid;
            // 原方法是 f.isFluidEqual(sAirFluidStack)：null 栈跳过，别族流体不算空气。
            if (held != null && held.isFluidEqual(air)) total += held.amount;
        }
        return (int) Math.min((long) Integer.MAX_VALUE, total);
    }

    /**
     * {@code checkProcessing()}（:261-337）的整段接管：第二次求和改 long，其余逐行等价。
     *
     * <p>原方法体里的每个早退点都原样保留，包括 {@code no_air}（两种：总量不够、某仓扣不动）与 {@code no_co2}；
     * 最后的 {@code lEUt = 0; mEfficiency = 0; freeFuelTicks = 0;} 与 {@code NO_FUEL_FOUND} 也在原位置。唯一的"新"
     * 东西是 {@code long totalAir} 与那条"进气仓列表为空时不做除法"的守卫——原方法在那种情况下会
     * {@code ArithmeticException}（{@code aAirToConsume} 为 0 且列表为空时 {@code 0/0}），而这一台机器本来就不该
     * 走进那个分支。</p>
     */
    @Inject(method = "checkProcessing", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$longCheckProcessing(CallbackInfoReturnable<CheckRecipeResult> cir) {
        try {
            PEDiagnostics.mark("rocket.checkProcessing");
            cir.setReturnValue(pe$checkWithLongAir());
        } catch (Throwable t) {
            // 回调未设置返回值：目标方法体照常执行（它的 int 求和仍是昨晚的行为），宁可少一个修复也不要停一台机器。
            PEDiagnostics.note("rocket.checkProcessing", t);
        }
    }

    /**
     * {@code checkProcessing()} 的等价重放，两处 int 求和换成 long 累加后饱和。
     *
     * <p>原源码的行号都写在注释里，方便与 {@code MTELargeRocketEngine.java:261-337} 逐行对照；一行逻辑都没有增删，
     * 除了 {@link #pe$saturatedAir()} 与 {@link #pe$saturatedIntakeTotal()} 取代那两个 {@code int} 累加。</p>
     */
    private CheckRecipeResult pe$checkWithLongAir() {
        final MTELargeRocketEngine self = pe$self();
        final MTEMultiBlockBase multi = (MTEMultiBlockBase) (Object) this;
        final ArrayList<FluidStack> tFluids = self.getStoredFluids();
        self.clearRecipeMapForAllInputHatches();
        // :264-265
        final int aircount = self.getAir();
        final int aAirToConsume = this.euProduction / 100;
        // :266-268
        if (aircount < aAirToConsume) {
            // 原方法写的是 new FluidStack(sAirFluid, aAirToConsume)，sAirFluid 就是 Materials.Air 的流体（:228-235）。
            final FluidStack air = Materials.Air.getGas(1);
            self.stopMachine(ShutDownReasonRegistry.outOfFluid(new FluidStack(air.getFluid(), aAirToConsume)));
            return SimpleCheckRecipeResult.ofFailure("no_air");
        }
        // :270-287：第二次求和。原版这里用 int 累加，8 个满仓时会溢出成负数，于是下面那道 >= 判据把"扣气"整段跳过；
        // 改成 long 之后判据与真实总量一致。
        final ArrayList<MTEHatchAirIntake> intakes = self.mAirIntakes;
        final long totalAir = pe$saturatedIntakeTotal(intakes);
        if (totalAir >= aAirToConsume && intakes != null && !intakes.isEmpty()) {
            final int aSplitAmount = aAirToConsume / intakes.size();
            if (aSplitAmount > 0) {
                for (MTEHatchAirIntake aAirHatch : intakes) {
                    final boolean hasIntakeAir = aAirHatch.drain(aSplitAmount, true) != null;
                    if (!hasIntakeAir) {
                        this.freeFuelTicks = 0;
                        return SimpleCheckRecipeResult.ofFailure("no_air");
                    }
                }
            }
        }
        // :290
        if (this.freeFuelTicks != 0 && multi.mProgresstime == 0 && multi.mEfficiency == 0) this.freeFuelTicks = 0;
        // :292-332
        final RecipeMap<?> recipeMap = self.getRecipeMap();
        if (!tFluids.isEmpty() && recipeMap != null) {
            if (multi.mRuntime % 72 == 0) {
                if (!self.consumeCO2()) {
                    this.freeFuelTicks = 0;
                    return SimpleCheckRecipeResult.ofFailure("no_co2");
                }
            }
            if (this.freeFuelTicks == 0) {
                this.boostEu = self.consumeLOH();
            }
            final FluidStack air = Materials.Air.getGas(1);
            for (final FluidStack hatchFluid1 : tFluids) {
                if (hatchFluid1.isFluidEqual(air)) continue;
                if (this.freeFuelTicks == 0) {
                    for (final GTRecipe aFuel : recipeMap.getAllRecipes()) {
                        final FluidStack tLiquid = aFuel.mFluidInputs[0];
                        if (!hatchFluid1.isFluidEqual(tLiquid)) continue;
                        if (!self.consumeFuel(aFuel, hatchFluid1.amount)) continue;
                        this.fuelValue = aFuel.mSpecialValue * 3;
                        this.fuelRemaining = hatchFluid1.amount;
                        setLEUt(multi, ((multi.mEfficiency < 2000) ? 0 : GTValues.V[5] << 1));
                        multi.mProgresstime = 1;
                        multi.mMaxProgresstime = 1;
                        multi.mEfficiencyIncrease = this.euProduction / 2000;
                        return CheckRecipeResultRegistry.GENERATING;
                    }
                } else {
                    multi.mEfficiencyIncrease = this.euProduction / 2000;
                    this.freeFuelTicks--;
                    setLEUt(multi, ((multi.mEfficiency < 1000) ? 0 : GTValues.V[5] << 1));
                    multi.mProgresstime = 1;
                    multi.mMaxProgresstime = 1;
                    return CheckRecipeResultRegistry.GENERATING;
                }
            }
        }
        // :333-336
        setLEUt(multi, 0L);
        multi.mEfficiency = 0;
        this.freeFuelTicks = 0;
        return CheckRecipeResultRegistry.NO_FUEL_FOUND;
    }

    /**
     * 第二次求和的答案：所有"装着流体"的进气仓的 {@code getFluidAmount()} 之和，{@code long} 累加后饱和回 int。
     *
     * <p>与 {@link #pe$saturatedAir()} 的差别照原源码：那一处只算气态空气，这一处算<b>任何</b>装了东西的仓（原版
     * {@code :271-275} 只看 {@code mFluid != null}）。判据 {@code totalAir >= aAirToConsume} 在饱和值上仍然成立——
     * 真实总量越大，饱和值越靠近 {@code Integer.MAX_VALUE}。</p>
     */
    private long pe$saturatedIntakeTotal(ArrayList<MTEHatchAirIntake> intakes) {
        if (intakes == null || intakes.isEmpty()) return 0L;
        long total = 0L;
        for (MTEHatchAirIntake intake : intakes) {
            if (intake == null || intake.mFluid == null) continue;
            total += intake.getFluidAmount();
        }
        return total;
    }

    /**
     * {@code lEUt} 的写入：它声明在 {@code MTEExtendedPowerMultiBlockBase}（{@code :35}，{@code public long}），
     * 不在这台机器自己身上，所以走 {@code MTEMultiBlockBase} 引用会看不见它；这里用 {@code instanceof} 把它取出来。
     *
     * <p>为什么不 {@code @Shadow}：那个字段在<b>父类</b>里，{@code @Shadow} 只保证目标类自己那一层被解析；一个
     * {@code instanceof} 加一次强转在编译期就能验证，而它对目标是同一个对象（目标的继承链里一定有那个类）。</p>
     */
    private static void setLEUt(MTEMultiBlockBase multi, long value) {
        if (multi instanceof MTEExtendedPowerMultiBlockBase) {
            ((MTEExtendedPowerMultiBlockBase<?>) multi).lEUt = value;
        }
    }

    /** 目标实例：mixin 的方法在目标对象上执行，所以这个转换在运行期恒真（同 {@code PeGtAirIntakeMixin} 的写法）。 */
    private MTELargeRocketEngine pe$self() {
        return (MTELargeRocketEngine) (Object) this;
    }
}
