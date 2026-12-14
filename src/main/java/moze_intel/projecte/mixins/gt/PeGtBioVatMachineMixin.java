package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import bartworks.common.tileentities.multis.MTEBioVat;
import bartworks.common.tileentities.tiered.MTERadioHatch;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe;
import moze_intel.projecte.integration.gt.PeBioVatHost;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * <b>BartWorks 培养缸宿主那一侧的三个注入：倍率、放射源、放射量的落地。</b>
 *
 * <p>这个文件只做"这台机器特有的三件事"，与 CT 无关的四件事里有两件（放射量判定、虚拟培养皿检索）已经落在
 * {@code PeGtBioVatValidationMixin} 与 {@code PeGtBioVatNoConsumeMixin} 上，对两台宿主同时生效。剩下一件（物品不扣料）
 * 也在那边。这里的三处之所以必须一台一份，是因为它们读写的都是 <b>这台机器的私有字段</b>，没有共用的上游：
 * {@code mFluidInputs}/{@code mFluidOutputs} 的倍率副本由各自的私有方法造，{@code mSievert} 由各自的
 * {@code onPostTick} 写。TwistSpaceTechnology 的 {@code TST_BiosphereIII} 是同样的三处，落在一个同名方法拆开的文件里
 * （{@code PeGtBioVatTstMixin}）。</p>
 *
 * <p><b>注入点一：{@code recipeWithMultiplier}（{@code MTEBioVat.java:285}）。</b>原生在这里造副本、算倍率、把同一个倍率
 * 同时乘到输入与输出的第一个流体上（{@code :300-301}），并把倍率记进 {@code mExpectedMultiplier} 与 {@code mTimes}。
 * 我们的两个模式要求两个侧面<b>不同</b>的倍率（生物圈 1001/1001、天国计划 1/1001），原生的"一个倍率"装不下，
 * 所以整段接管：写的是同一份 {@code recipe.copy()}，共享缓存对象一个字节没动。</p>
 *
 * <p><b>注入点二与三：{@code onPostTick}（{@code MTEBioVat.java:612}）。</b>原生这一段的语义是"机器这一 tick 的放射量 =
 * 真实放射仓给的量"，而且只在 {@code mRadHatches.size() == 1} 成立时才跑（{@code :616}），紧接着一句
 * "放射量不够就把输出清掉"（{@code :619}）。两处注入正好对应这个 {@code if} 的内外：</p>
 * <ul>
 * <li>二（{@link #pe$sievertSource}）拦 {@code mRadHatches.get(0).getSievert()} 这一次调用——
 * {@code MTEBioVat.java:617-618}，{@code if} 内部，放射仓在场的那一支。它同时管住了 {@code :617} 的赋值与 {@code :619}
 * 的比较：生物圈返回模块的恒定值（"真实放射仓也在场时以模块为准"），天国计划返回一个不小于配方需求的数（放射量需求已
 * 整条作废，{@code :619} 不许再清输出）。</li>
 * <li>三（{@link #pe$publishSievert}）在 {@code RETURN} 补写 {@code mSievert}——{@code if} 之外，放射仓不在场的那一支。
 * 玩家用生物圈时通常不会同时装放射仓，{@code :616} 的判定不成立、赋值永不发生，{@code mSievert} 会一直是 0；任务书要求
 * "机器拿到的辐射量等于模块值"，所以这里无条件把它落成模块值。{@code RETURN} 晚于 {@code :619}，但那一句在
 * {@code if} 内、这一支根本没进去过，没有"清完再补"的问题。</li>
 * </ul>
 *
 * <p><b>零改变。</b>三处都在第一个语句问 {@link PeBioVatHost#resolve}：这台机器不是培养缸宿主（结构里没有本模组仓室 61/62）
 * 时它答 {@link PeBioVatHost.Snapshot#NONE}，注入一只把 {@code hatch.getSievert()} 原样交回、注入三直接返回、
 * 注入一不设返回值让原方法跑完——逐字等于没有本文件。</p>
 */
@Mixin(value = MTEBioVat.class, remap = false)
public abstract class PeGtBioVatMachineMixin {

    /** {@code MTEBioVat.java:118}: 机器这一 tick 生效的放射量。 */
    @Shadow
    private int mSievert;

    /** {@code MTEBioVat.java:119}: 当前配方要求的放射量，由 {@code validateRecipe} 写入（{@code :260}）。 */
    @Shadow
    private int mNeededSievert;

    /** {@code MTEBioVat.java:121}: 机器显示的"这一炉产出几份"，原生写于 {@code :288}。 */
    @Shadow
    private int mExpectedMultiplier;

    /** {@code MTEBioVat.java:122}: 同上，原生写于 {@code :299}；空闲时由 {@code :622} 清零。 */
    @Shadow
    private int mTimes;

    /**
     * <b>注入点一：倍率。</b>{@code MTEBioVat.java:285}，{@code recipeWithMultiplier(GTRecipe, FluidStack[])}。
     *
     * <p>HEAD + cancellable：整段接管而不是"再改一次"。原生的钳位与 {@code max(…,1)} 已经被
     * {@link PeBioVatHost#scaledFluids} 完整覆盖（同样的 {@code available / perUnit} 口径、同样的下限 1），在它算完之后
     * 再乘一次只会得到 1001 的平方。{@code mExpectedMultiplier} 与 {@code mTimes} 照原生语义写回，让机器的读数与它真正
     * 跑的那一炉一致。</p>
     */
    @Inject(
        method = "recipeWithMultiplier(Lgregtech/api/util/GTRecipe;[Lnet/minecraftforge/fluids/FluidStack;)Lgregtech/api/util/GTRecipe;",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$multiply(GTRecipe recipe, FluidStack[] fluidInputs, CallbackInfoReturnable<GTRecipe> cir) {
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve((IVoidable) (Object) this);
        if (snapshot.isNone()) return;
        final GTRecipe scaled = PeBioVatHost.multipliedCopy(recipe, snapshot.mode(), fluidInputs);
        if (scaled == null) return;
        final int multiplier = PeBioVatHost.multiplierOf(recipe, snapshot.mode(), fluidInputs);
        this.mExpectedMultiplier = multiplier;
        this.mTimes = multiplier;
        cir.setReturnValue(scaled);
    }

    /**
     * <b>注入点二：放射量的来源。</b>{@code MTEBioVat.java:617-618}，{@code mRadHatches.get(0).getSievert()}。
     *
     * <p>{@code getSievert()} 是纯计算（{@code MTERadioHatch.java:124}，只读 {@code sievert} 与 {@code coverage}，没有副作用），
     * 所以先照原样调一次、再决定返回谁，不会漏掉任何"调用本身也算数"的行为。</p>
     *
     * <p>天国计划返回 {@code max(原值, mNeededSievert)} 而不是一个巨大的哨兵：{@code :619} 的判定是严格大于
     * {@code mNeededSievert > mSievert}，取到配方需求本身就够了，同时这个数会经 {@code saveNBTData}（{@code :638}）写进存档，
     * 有界的数比 {@code Integer.MAX_VALUE} 更不容易在别处（HUD、WAILA、第三方读数）露出怪值。</p>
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
     * <b>注入点三：放射量的落地（放射仓不在场的那一支）。</b>{@code MTEBioVat.java:616} 的 {@code if} 只在
     * {@code mRadHatches.size() == 1} 时进入，而生物圈的用法恰恰是"不装放射仓、由模块供辐射"。所以光有注入二不够：
     * 没有放射仓时 {@code mSievert} 永远是 0。
     *
     * <p>只对生物圈写。天国计划没有放射量需求，把模块的 sievert 写进这里只会让它看起来像"还要求辐射"，与它的语义相反。</p>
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

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 结构豁免（分片 S3，站点 8）：培养缸的多方块"输出仓数量"强制要求，在超级仓室挂着时不再生效。
    //
    // 站点（Temp/w3/gtfull/bartworks/common/tileentities/multis/MTEBioVat.java，行号已复核、与 sites.md 一致、未漂）：
    //   :341  && this.mOutputHatches.size() == 1      ← 豁免（checkMachine，源码 :331 起）
    // 不动的（同一 return 表达式里的其它项，逐条按站点表）：
    //   :339  this.mRadHatches.size() <= 1            上界，不豁免
    //   :340  !this.mEnergyHatches.isEmpty()          能源仓族（禁止型），不豁免
    //   :338  this.mCasing >= 19                      结构等级，与本分片无关
    //   :340 后半 this.mMaintenanceHatches.size() == 1 维护仓，不豁免
    //
    // 为什么是 ordinal 2：javap -p -c 实测 MTEBioVat.checkMachine 里 Ljava/util/ArrayList;size()I 共三次，顺序为
    // :45 mRadHatches（ordinal 0）、:66 mMaintenanceHatches（ordinal 1）、:77 mOutputHatches（ordinal 2）。
    // ordinal 0 与 1 刻意缺席，正好对应上面两条"不动的"。mEnergyHatches 那里是 ArrayList.isEmpty()，另一个 target。
    //
    // "读到的 size 会不会是中间态"——不会：mOutputHatches 在本方法里没有任何 clear()，它在 checkPiece 收集结构方块时被
    // 填好，:77 的读取在 checkPiece 返回之后（字节码 :26 checkPiece → :77 size()），拦的是最终比对。
    //
    // 门卫第一行，未豁免时原答案一个字节都不变：
    //     PeStructureWaiver.pe$waived(machine) ? 1 : hatches.size()
    // 即 PeGtOutputSpaceBypassMixin:43-52 的 "A || stock()" 短路在"返回 int 而非 boolean"时的等价写法。豁免值 1：
    // 原文要求"恰好 1 个"。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** {@code MTEBioVat.java:341}：输出仓必须恰好 1 个（ordinal 2）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveOutputHatchCount(ArrayList<?> hatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : hatches.size();
    }
}
