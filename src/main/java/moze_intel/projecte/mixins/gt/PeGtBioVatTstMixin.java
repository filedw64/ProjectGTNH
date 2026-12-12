package moze_intel.projecte.mixins.ae2;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import bartworks.common.tileentities.tiered.MTERadioHatch;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.GTRecipe;
import moze_intel.projecte.integration.gt.PeBioVatHost;

/**
 * <b>第二台培养缸宿主（TwistSpaceTechnology 的 {@code TST_BiosphereIII}）那一侧的三个注入——软依赖写法。</b>
 *
 * <p><b>本文件不 import 那个模组的任何一个类。</b>目标是字符串（{@link Mixin#targets()}），字段按名字 {@code @Shadow}，
 * 方法按全描述符字符串注入，所以整个文件在编译期不需要 TwistSpaceTechnology 在场，运行期它不在时也不会留下任何
 * {@code com.Nxer.*} 的常量池引用——不会 {@code NoClassDefFoundError}。这是照本工程已有的 TST 软依赖先例
 * （{@code PeTstStasisMixin} 的 {@code @Pseudo + @Mixin(targets = "…")}）抄的。</p>
 *
 * <p><b>两道判定决定它到底加不加载。</b>{@code AEMixinPlugin.shouldApplyMixin} 里有一条 TST 分支：{@code pe$modLoaded} 答
 * "这个模组在不在"（{@code Loader.isModLoaded}，取不到答案按 true），{@code pe$classPresent} 答"目标类在这一侧存不存在"
 * （只查 {@code .class} 资源、不加载类）。两条都成立才注册；不成立时这条 mixin 连类都不会被定义。{@code @Pseudo} 是第二道
 * 保险：万一目标真的缺失而判定又答了 true，Mixin 会安静地跳过而不是抛异常。</p>
 *
 * <p><b>为什么它单独一份。</b>{@code recipeAfterEfficiencyCalculation} 与 {@code mSievert} 都是它自己的私有成员
 * （{@code private GTRecipe recipeAfterEfficiencyCalculation(GTRecipe, FluidStack[])}、{@code private int}），与
 * {@code MTEBioVat} 没有共用祖先也没有共用上游：唯一的共同点"都是从培养缸抄来的"不是一条注入能表达的关系。反过来，
 * 与类无关的四件事——放射量判定的改判、虚拟培养皿的检索、物品不扣料——已经全部落在
 * {@code PeGtBioVatValidationMixin} / {@code PeGtBioVatNoConsumeMixin} 那两个通用注入上，对两台宿主同时生效，本文件不含
 * 任何一条通用逻辑，也不含任何数字。</p>
 *
 * <p><b>它比 {@code MTEBioVat} 多出来的东西：四档机器模式。</b>{@code getRecipeMap()} 的字节码是
 * {@code machineMode} 0/1 → {@code BartWorksRecipeMaps.bacterialVatRecipes}、2 → {@code brewingRecipes}、
 * 其余 → {@code fermentingRecipes}。所以本文件三处注入都以 {@link PeBioVatHost#resolve} 的第一道门
 * （{@code getRecipeMap() == bacterialVatRecipes}）为准：切到酿造/发酵那两档时它答
 * {@link PeBioVatHost.Snapshot#NONE}，三处全部原样放行——正是任务书要的"机器模式不参与仲裁，只看这一档跑的是不是
 * 培养缸的表"。</p>
 *
 * <p><b>注入点一：{@code recipeAfterEfficiencyCalculation}。</b>原生先复制配方，再按模式算 {@code efficiency}
 * （模式 0 读 {@code getExpectedMultiplier(copy.mFluidOutputs[0])}，模式 1 读
 * {@code ((mGlassTier - mNeededGlassTier) * 600 + 1601.0) / 1000.0 * bioVatMaxParallelBonus}），然后用
 * {@code min(efficiency, 流体总量 / 每份需求)} 与 {@code max(…, 1)} 钳位，最后把同一个 {@code efficiency} 同时乘到输入与
 * 输出的第一个流体上。我们的两个模式要求两个侧面不同倍率，原生的"一个数"装不下，所以模式 0/1 下整段接管；模式 2/3
 * 原生本来就 {@code areturn} 原配方（不复制、不放大），而它在那两档根本不进本注入。</p>
 *
 * <p><b>与自适应效率算法的关系（任务书第 11 条要的那条冲突说明）。</b>模式 1 的 {@code efficiency} 是"玻璃等级越高、
 * 效率越高"的自适应公式，它乘出来的倍数上限同样是 {@code bioVatMaxParallelBonus} 那一套（1000 → 倍率 1001），与培养缸
 * 一致。本注入在模式 1 上接管倍率，等于<b>用仓室固定的 1001 覆盖掉那套自适应公式</b>——这正是任务书"输出 1001 倍"的要求，
 * 不是遗漏；代价是这台机器在模式 1 下不再因玻璃等级而得到低于 1001 的倍率。{@code efficiency} 字段仍被写回（见
 * {@link #pe$multiply}），所以面板读数与真正跑的那一炉一致，不会出现"面板写 400、实际跑 1001"。</p>
 */
@Pseudo
@Mixin(targets = "com.Nxer.TwistSpaceTechnology.common.machine.TST_BiosphereIII", remap = false)
public abstract class PeGtBioVatTstMixin {

    /** 目标的 {@code private int mSievert}：这一 tick 生效的放射量。 */
    @Shadow
    private int mSievert;

    /** 目标的 {@code private int mNeededSievert}：当前配方要求的放射量。 */
    @Shadow
    private int mNeededSievert;

    /** 目标的 {@code private int efficiency}：面板上的"倍率/效率"读数。 */
    @Shadow
    private int efficiency;

    /**
     * <b>注入点一：倍率。</b>HEAD + cancellable 整段接管，理由与 {@code PeGtBioVatMachineMixin#pe$multiply} 逐字相同：
     * 原生那套钳位已经被 {@link PeBioVatHost#scaledFluids} 完整覆盖，在它算完之后再乘一次只会得到 1001 的平方。
     */
    @Inject(
        method = "recipeAfterEfficiencyCalculation(Lgregtech/api/util/GTRecipe;[Lnet/minecraftforge/fluids/FluidStack;)Lgregtech/api/util/GTRecipe;",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$multiply(GTRecipe recipe, FluidStack[] fluidInputs, CallbackInfoReturnable<GTRecipe> cir) {
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve((IVoidable) (Object) this);
        if (snapshot.isNone()) return;
        final GTRecipe scaled = PeBioVatHost.multipliedCopy(recipe, snapshot.mode(), fluidInputs);
        if (scaled == null) return;
        this.efficiency = PeBioVatHost.multiplierOf(recipe, snapshot.mode(), fluidInputs);
        cir.setReturnValue(scaled);
    }

    /**
     * <b>注入点二：放射量的来源。</b>{@code onPostTick} 里 {@code mRadHatches.get(0).getSievert()} 那一次调用——与
     * {@code MTEBioVat.java:617-618} 同一句、同一语义。先照原样调一次再决定返回谁（{@code MTERadioHatch.getSievert()} 是
     * 纯计算，只读 {@code sievert} 与 {@code coverage}，没有副作用）。
     *
     * <p>天国计划返回 {@code max(原值, mNeededSievert)} 而不是巨大哨兵：原生那一句是严格大于
     * {@code mNeededSievert > mSievert}，取到需求本身就够了，而且这个数会写进存档，有界的数比 {@code Integer.MAX_VALUE}
     * 更不容易在 HUD / WAILA / 第三方读数里露出怪值。</p>
     */
    @Redirect(
        method = "onPostTick(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V",
        at = @At(
            value = "INVOKE",
            target = "Lbartworks/common/tileentities/tiered/MTERadioHatch;getSievert()I"),
        require = 1)
    private int pe$sievertSource(MTERadioHatch hatch) {
        final int stock = hatch.getSievert();
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve((IVoidable) (Object) this);
        if (snapshot.isBiosphere()) return snapshot.sievert();
        if (snapshot.isHeaven()) return Math.max(stock, this.mNeededSievert);
        return stock;
    }

    /**
     * <b>注入点三：放射量的落地（放射仓不在场的那一支）。</b>它的 {@code onPostTick} 与 {@code MTEBioVat} 一样，只在
     * {@code mRadHatches.size() == 1} 时给 {@code mSievert} 赋值；生物圈的用法是不装放射仓，那一支永远不进，所以这里
     * 在 {@code RETURN} 无条件落成模块值。只对生物圈写，天国计划没有放射量需求。
     */
    @Inject(
        method = "onPostTick(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V",
        at = @At("RETURN"),
        require = 1)
    private void pe$publishSievert(IGregTechTileEntity baseTileEntity, long tick, CallbackInfo ci) {
        if (!baseTileEntity.isServerSide()) return;
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve((IVoidable) (Object) this);
        if (!snapshot.isBiosphere()) return;
        this.mSievert = snapshot.sievert();
    }
}
