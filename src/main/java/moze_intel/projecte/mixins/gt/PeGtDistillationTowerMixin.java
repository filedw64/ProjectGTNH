package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.tileentities.machines.multi.MTEDistillationTower;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeLayeredFluidOverflow;
import moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 5 ({@link HatchRole#ME_OUTPUT_HATCH}) on GregTech's distillation tower: lets this mod's
 * block hold a layered output hatch slot, and puts the port where that tower actually reads it.
 *
 * <p><b>Target: {@code MTEDistillationTower.addLayerOutputHatch} ({@code MTEDistillationTower.java:205-212}).</b> The
 * tower's layer element {@code 'l'} ({@code :84-95}) is built from {@code OutputHatch.withCount(:199-203)
 * .withAdder(MTEDistillationTower::addLayerOutputHatch)} ({@code :67-69}), and the element's whole slot decision is that
 * adder call ({@code HatchElementBuilder.build}, the same rule as every other collector of this line). Its
 * {@code instanceof MTEHatchOutput} ({@code :207}) can never be true for this mod's block - an
 * {@code MTEHatchOutputBus} - so the layer slot is refused, the layer keeps no hatch and
 * {@code checkMachine} fails it ({@code :252-255}): the tower does not form.</p>
 *
 * <p><b>Why the flat list would be worse than a refusal.</b> The tower's fluid path reads
 * {@code mOutputHatchesByLayer} and nothing else - {@code addFluidOutputs} ({@code :270-278}),
 * {@code getFluidOutputSlots} ({@code :215-217}), {@code canDumpFluidToME} ({@code :281-287}) - while the top centre
 * element {@code 'c'} ({@code :104-115}) collects through {@code addOutputToMachineList} ({@code :109} = GT's
 * {@code :2067-2070} -> {@code addOutputBusToMachineList} {@code :2095-2106}), which this mod's GT mixin answers for a
 * block of ours by writing {@code mOutputHatches} ({@code MTEMultiBlockBase.java:198}). That is the silent case: the
 * block is accepted at the top centre, the structure forms, and the port sits in a list the tower never asks, so every
 * fluid of the recipe is dropped. {@link PeLayeredOutputHatchAdder} and case {@code OUTPUT_HATCH} of
 * {@code HatchRoles.pe$registerPort} are what redirect that same attach into the layer list, so the top centre works with
 * no patch of its own.</p>
 *
 * <p><b>The layer index is the host's, not ours.</b> The injected body never touches {@code mHeight} ({@code :119}) or
 * {@code mOutputHatchesByLayer} ({@code :118}): it calls {@link HatchRoles#pe$attach}, whose output-hatch case hands the
 * port's tile view ({@code MTEHatchProjectEBase#pe$portTileView}) to the method shadowed above, i.e. back into this very
 * method one recursion deeper. The recursion stops on this body's first line - the view's
 * {@code getMetaTileEntity()} is the port, not an {@code MTEHatchProjectEBase} - and the stock body then does exactly what
 * it does for a stock hatch: {@code while (mOutputHatchesByLayer.size() < mHeight) add(new ArrayList<>())} ({@code :208})
 * and {@code mOutputHatchesByLayer.get(mHeight - 1).add(tHatch)} ({@code :210-211}). Inside {@code checkMachine} that
 * index is the layer being checked ({@code :248-261}, reset at {@code :239}), so the port lands on the height the recipe
 * slot names.</p>
 *
 * <p><b>Zero effect on other blocks.</b> First statement: {@code HatchRoles.pe$isProjectEHatch(tile)}. A stock
 * {@code MTEHatchOutput}, a block of another mod or a block of this mod without the role returns immediately and the
 * stock {@code instanceof} answers, so a tower with no block of ours is bit-for-bit unchanged. {@code require = 1} plus the
 * {@code @Shadow} of the same method mean the class fails to apply rather than applying half of itself.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}) can reach; the class is registered by name in
 * {@code AEMixinPlugin.getMixins()}, the same note as {@code PeGtUncertaintyMixin}.</p>
 */
@Mixin(value = MTEDistillationTower.class, remap = false)
public abstract class PeGtDistillationTowerMixin implements PeLayeredOutputHatchAdder {

    /** The host's own per-layer adder; this bridge only re-opens it, it implements nothing. */
    @Shadow
    protected abstract boolean addLayerOutputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex);

    @Override
    public boolean pe$addLayeredOutputHatch(IGregTechTileEntity portView, int casing) {
        return addLayerOutputHatch(portView, casing);
    }

    /**
     * {@code MTEDistillationTower.addLayerOutputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z} - full descriptor,
     * because this family of hosts has several same-named adders. HEAD + cancellable: for a block of this mod the stock
     * body can never answer (its {@code instanceof MTEHatchOutput} is false for an {@code MTEHatchOutputBus} subclass), so
     * the whole decision has to be made here.
     */
    @Inject(method = "addLayerOutputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectLayerOutput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.dtLayer");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // Only the fluid role claims a layered output slot: a block registered for another role keeps the stock
            // answer, i.e. this position is then offered to the rest of the structure element chain as before.
            if (!hatch.pe$isRegistered(HatchRole.ME_OUTPUT_HATCH)) return;
            final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
            final boolean attached = HatchRoles.pe$attach(machine, aTileEntity, aBaseCasingIndex);
            HatchRoles.pe$debugCollect("dt.layer", machine, aTileEntity, HatchRole.ME_OUTPUT_HATCH, attached);
            cir.setReturnValue(attached);
        } catch (Throwable t) {
            // Callback untouched: the stock body refuses the slot, which is what this host answers without this mod.
            PEDiagnostics.note("collect.dtLayer", t);
        }
    }

    /**
     * 宿主自己的层列表，只读。<b>超出的下标要在这里找本模组角色 5 的端口</b>，不去读继承的平铺 {@code mOutputHatches}：
     * 四个蒸馏塔宿主都不保证往那张表里写（{@code PeLayeredOutputHatchAdder} 的类注释讲的就是这件事）。
     */
    @Shadow
    protected List<List<MTEHatchOutput>> mOutputHatchesByLayer;

    /**
     * 宿主自己的当前层号（{@code MTEDistillationTower.java:119}）。豁免要让 {@code size() < mHeight} 这一半不成立，
     * 就必须读到宿主在<b>同一次判定</b>里用的那个 {@code mHeight}——自己另算一份会把"第几层"算错。
     */
    @Shadow
    protected int mHeight;

    /**
     * <b>"下标 ≥ 层数"的流体交给本模组仓室（角色 5）</b>。注入点是
     * {@code MTEDistillationTower.addFluidOutputs}（{@code MTEDistillationTower.java:269-278}，
     * 循环界 {@code i < outputFluids.length && i < mOutputHatchesByLayer.size()} 在 {@code :271}）：宿主自己的循环只走到
     * {@code min(流体数, 层数)}，而石化模块的配方带 14/15 个流体产物、塔只有 11/12 层——那几个尾部下标在宿主那里
     * <b>连 dumpFluid 都没被调用过</b>，只豁免空间检查救不回来。
     *
     * <p><b>为什么在 RETURN 上。宿主自己的循环先跑完，它已经投过 0..层数-1 的每一个下标</b>，这里只处理它走不到的尾部
     * 下标，所以不可能重复投递（{@code PeLayeredFluidOverflow.extras} 是这条规则的唯一实现点，带单元测试）。
     * 层数够时整个注入体是一次整数比较；层列表里扫不到开着角色 5 的端口时原样返回——流体仍按宿主今天的行为被丢弃，
     * 一个字节都没改。</p>
     */
    @Inject(method = "addFluidOutputs([Lnet/minecraftforge/fluids/FluidStack;)V", at = @At("RETURN"), require = 1)
    private void pe$deliverOverflowFluids(FluidStack[] outputFluids, CallbackInfo ci) {
        PeLayeredFluidOverflow.deliver(outputFluids, mOutputHatchesByLayer);
    }

    /**
     * <b>超级仓室豁免「每层必须有流体输出仓」（LAYERED）。</b>站点
     * {@code MTEDistillationTower.java:252-255}：{@code if (mOutputHatchesByLayer.size() < mHeight
     * || mOutputHatchesByLayer.get(mHeight - 1).isEmpty()) return false;}
     *
     * <p><b>为什么是三个 {@code @Redirect} 而不是两个。</b>这条要求是 {@code A || B} 形态的合取式失败判定：
     * {@code A} = "已有输出仓的层数还不够高"，{@code B} = "这一层自己没有输出仓"。要让"该要求不生效"，两者必须同时为假。
     * {@code B} 由 {@link #pe$waiveLayerEmpty} 答 {@code false}；{@code A} 是 {@code size() < mHeight}，只有让 {@code size()}
     * 答 {@code >= mHeight} 才能为假。</p>
     *
     * <p><b>而 {@code A} 一为假，{@code B} 的接收者就会被求值。</b>{@code ||} 的短路方向决定了：{@code A} 为真时宿主
     * <b>根本不会</b>调 {@code get(mHeight - 1)}（这正是它今天的形态——层不够就直接 {@code return false}）；我们把
     * {@code A} 改成假之后 {@code get(mHeight - 1)} <b>会</b>跑。而豁免恰恰发生在"外层列表比 {@code mHeight} 短"的场合
     * （新建的塔、或超级仓室只放在高层、下面的层没放任何输出仓），此时 {@code get(mHeight - 1)} 会抛
     * {@code IndexOutOfBoundsException}——结构检查在服务端主线程上抛异常，比"结构不成形"坏得多。所以第三个 redirect
     * 必须存在：它挡住下标越界，不让被抬高过的 {@code size()} 把宿主送进越界。</p>
     *
     * <p><b>越界时交回什么，为什么这不算伪造数据。</b>交回这台控制器自己的平铺输出仓列表
     * {@code MTEMultiBlockBase#mOutputHatches}（{@code MTEMultiBlockBase.java:198}）——一个<b>真实存在、宿主自己持有</b>的
     * 对象：没有 {@code new} 任何列表，也没有往 {@code mOutputHatchesByLayer} 里写任何东西。它同时<b>不会被任何人读到</b>：
     * 这个返回值的唯一消费者就是紧跟着的 {@code List.isEmpty()}，而那一次调用由 {@link #pe$waiveLayerEmpty} 直接答
     * {@code false}。越界分支上的返回值只是一个"必须交出去、但立刻被丢弃"的占位。</p>
     *
     * <p><b>为什么不"把层映射补到 mHeight 个空表"来绕开。</b>那才是真正的伪造数据（{@code #INJECT-09}）：补过的内层空表会
     * 被 {@code addFluidOutputs} / {@code getFluidOutputSlots} / 下一次结构检查继续读到，等于把这台机器的状态改写成一个它
     * 不曾有过的样子。三个 redirect 只在<b>这一次判定</b>里改变答案，宿主的数据结构一个字节都没动。</p>
     *
     * <p><b>三个 {@code ordinal = 0} 的依据是 {@code javap -p -c} 实测。</b>{@code MTEDistillationTower.checkMachine} 里
     * {@code Ljava/util/List;size()I} 出现一次（偏移 {@code :73}）、{@code Ljava/util/List;get(I)Ljava/lang/Object;}
     * 一次（{@code :95}）、{@code Ljava/util/List;isEmpty()Z} 一次（{@code :103}）。同一方法里另有一次
     * {@code Ljava/util/ArrayList;size()}（偏移 {@code :175}，{@code mMaintenanceHatches}），字段静态类型是
     * {@code ArrayList}，与这三个 {@code java/util/List} 的 target <b>不是同一个描述符</b>，天然不可能被误伤——
     * 末尾那条"维护仓必须 1 个"的要求照旧生效。</p>
     *
     * <p><b>门卫第一行。</b>三个注入体都以门卫的取反提前返回开头，未豁免时第二句<b>原样就是宿主原来的那一句</b>：
     * {@code layers.size()}、{@code layers.get(layer)}（越界就照原样抛 {@code IndexOutOfBoundsException}）、
     * {@code layer.isEmpty()}。未豁免路径上原答案与异常行为一个字节都不变。</p>
     */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;size()I", ordinal = 0), require = 1)
    private int pe$waiveLayerCoverage(List<List<MTEHatchOutput>> layers) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return layers.size();
        // 豁免：把"已有输出仓的层数"答成至少当前层号，使 size() < mHeight 这一半不成立（另一半见 pe$waiveLayerEmpty）。
        return Math.max(layers.size(), mHeight);
    }

    /** 上面那个 {@code size()} 被抬高之后的配套闸：越界时交回宿主自己的平铺输出仓列表，不让宿主抛越界（见类注释）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;get(I)Ljava/lang/Object;", ordinal = 0), require = 1)
    private Object pe$waiveLayerLookup(List<List<MTEHatchOutput>> layers, int layer) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return layers.get(layer);
        return layer >= 0 && layer < layers.size() ? layers.get(layer)
            : ((MTEMultiBlockBase) (Object) this).mOutputHatches;
    }

    /** "这一层必须有输出仓"这一半：门卫为真时答 {@code false}，即"这层不空"，于是不再 {@code return false}。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z", ordinal = 0), require = 1)
    private boolean pe$waiveLayerEmpty(List<MTEHatchOutput> layer) {
        return !PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) && layer.isEmpty();
    }

    // ───────────────────────────────────────────────────────────────────────────────────────────────
    // 高度豁免：把这座塔的「12 层」天花板换成 PeStructureWaiver 的答案。塔的第 i 层只输出第 i 个流体，可用输出层
    // 槽位数 = mHeight、塔总高 = mHeight+1，所以 12 这个界只有 11 个槽位；石化模块最宽的一条配方带 17 个流体产物
    // （PePetrochemical.PE_MAX_FLUID_OUTPUTS），要 17 个槽位 / 塔总高 18。
    //
    // 四个站点不是同一个答案，而是三个：结构检查（checkMachine）→ pe$cap，不设上限，因为那里 checkPiece /
    // mTopLayerFound 是天然终止条件；建造工具（construct / survivalConstruct 两处）→ pe$buildCap，夹在 32，因为那里的
    // 循环次数来自玩家在建造工具里设的 channel 值、且不看 buildPiece 的返回值；tooltip → pe$displayMax，按开关判 255，
    // 因为它在机器构造时生成一次、那一刻必然没有仓室。三个答案各自的推理写在对应方法的 javadoc 里，唯一实现在
    // PeStructureWaiver（pe$capFor / pe$buildCapFor / pe$displayFor，前两个带单测），这里只负责把宿主字节码里的那个
    // 常数递进去。
    // ───────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * <b>结构高度天花板：{@code checkMachine} 里的 {@code while (mHeight < 12)}。</b>
     *
     * <p><b>javap 凭什么认出这一个常数。</b>{@code javap -p -c} 上
     * {@code MTEDistillationTower.checkMachine} 里 {@code bipush 12} <b>恰好 1 次</b>（偏移 {@code :47}，紧跟在
     * {@code getfield mHeight} 之后、{@code if_icmpge} 之前，正是循环界）。同方法末尾那组结构判定用的是
     * {@code bipush 7}（{@code mCasing >= 7*(mHeight+1)-5}）、{@code iconst_5} 与 {@code iconst_3}
     * （{@code mHeight+1 >= 3}）——{@code -1..5} 在字节码里就是 {@code iconst_*}，与 {@code 12} 不是同一个常数，
     * 所以 {@code @Constant(intValue = 12)} 碰不到它们，"维护仓必须 1 个"那几条照旧生效。</p>
     *
     * <p><b>为什么抬高上限不会变成死循环。</b>这个 {@code while} 有两个不受上限控制的出口：{@code checkPiece} 答 false
     * 就 {@code return false}（偏移 {@code :64-68}），{@code mTopLayerFound} 为真就 {@code goto} 出循环
     * （偏移 {@code :113-120}）。{@code 12} 只是第三个出口——"没搭到顶层也硬停"，而停完 {@code mTopLayerFound} 仍是
     * false，末尾那条判定就答 false。所以今天塔高 > 12 是<b>必然不成形</b>；把界抬到 {@code Integer.MAX_VALUE} 只是
     * 去掉这个硬停，剩下两个出口照旧，世界高度本身是物理上限。</p>
     *
     * <p><b>未豁免时逐字不变。</b>处理体只有一句 {@link PeStructureWaiver#pe$cap}，门卫为假时返回的就是传进来的
     * {@code original}，也就是 {@code 12}。{@code require = 1} 让这条常数一旦改名或被 GT 改值就在应用期报错，而不是
     * 安静地什么都不做。</p>
     */
    @ModifyConstant(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$waiveHeightCap(int original) {
        return PeStructureWaiver.pe$cap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * <b>建造工具的高度夹取，两个方法各一处：{@code construct} 与 {@code survivalConstruct}。</b>两处都是
     * {@code GTStructureChannels.STRUCTURE_HEIGHT.getValueClamped(stack, 3, 12)}，第三个实参 {@code 12} 是 max。
     *
     * <p><b>javap 凭什么各认一个。</b>{@code construct} 里 {@code bipush 12} 恰好 1 次（偏移 {@code :17}）、
     * {@code survivalConstruct} 里恰好 1 次（偏移 {@code :43}）；两次都紧跟在 {@code iconst_3}（min）之后、
     * {@code getValueClamped} 之前。每个方法一个 {@code @ModifyConstant}，各带 {@code require = 1}——一处消失不该被
     * 另一处掩盖。</p>
     *
     * <p><b>为什么这里答 {@link PeStructureWaiver#pe$buildCap}（32），而不是结构检查那处的
     * {@link PeStructureWaiver#pe$cap}（无上限），也不是 tooltip 那处的 {@link PeStructureWaiver#pe$displayMax}。</b>
     * 同一个"装了超级仓室就解除高度上限"的豁免，在这座塔身上<b>要有三个不同的答案</b>，区别在于<b>谁决定循环次数、以及
     * 循环有没有天然终止条件</b>：</p>
     *
     * <ul>
     * <li><b>结构检查 → 不设上限，安全。</b>{@code checkMachine} 的 {@code while (mHeight < cap)} 有两个不受上限控制的
     * 出口：{@code checkPiece} 答 false 就 {@code return false}（偏移 {@code :64-68}），{@code mTopLayerFound} 为真就
     * {@code goto} 出循环（偏移 {@code :113-120}）。循环次数由<b>世界里实际有多少方块</b>决定，世界高度是物理上限。</li>
     * <li><b>建造工具 → 必须夹在 32。</b>{@code getValueClamped} 是 {@code Math.min(max, channelData + min - 1)}，层数
     * 于是由<b>玩家在建造工具里设的 channel 值</b>决定——这是玩家输入，不是结构。而 {@code construct} 的
     * {@code for (int i = 1; i < tTotalHeight - 1; i++)} 里 {@code buildPiece} 的返回值被直接 {@code pop}
     * （{@code javap} 偏移 {@code :34-47}：{@code invokevirtual buildPiece} 紧跟 {@code pop}），<b>没有任何退出条件</b>：
     * 循环次数就是 {@code tTotalHeight - 2}。两个相乘，max 写成 {@code Integer.MAX_VALUE} 就是一条"玩家手滑设成 60000
     * 的 channel → 遍历 60000 层、每层 buildPiece 一整层"的放大路径。{@code 32} = 17 个流体产物的 17 个槽位（塔总高 18）
     * 加上近一倍余量，同时留在 1.7.10 的世界高度（255）之内——三个宿主都不需要更多。</li>
     * <li><b>tooltip → 按开关判 255。</b>它在机器<b>构造时</b>生成一次，那一刻身上没有任何仓室，{@code pe$waived} 必然
     * 答 false；按门卫判写出来就是"永远显示 12"。理由见 {@link #pe$waiveTooltipHeight} 与
     * {@code PeStructureWaiver.PE_DISPLAY_MAX} 的 javadoc。</li>
     * </ul>
     *
     * <p><b>未豁免时逐字不变。</b>{@link PeStructureWaiver#pe$buildCap} 在门卫为假时返回的就是传进来的
     * {@code original}，也就是 {@code 12}，与今天一模一样。</p>
     */
    @ModifyConstant(method = "construct(Lnet/minecraft/item/ItemStack;Z)V",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$waiveBuildHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * {@link #pe$waiveBuildHeight} 的潜行建造对应站点：同一个 {@code 12}、同一句处理、同一个 {@code 32} 的上限。
     *
     * <p><b>为什么这里同样是 {@code pe$buildCap} 而不是 {@code pe$cap}。</b>{@code survivalConstruct} 是同一段建造循环的
     * 存活模式版本：{@code getValueClamped(stack, 3, 12)} 之后是 {@code for (int i = 1; i < tTotalHeight - 1; i++)}
     * 包着 {@code survivalBuildPiece}，同样<b>不看返回值、没有退出条件</b>（{@code javap} 偏移 {@code :38-45} 取层数、
     * {@code :53-59} 是循环界），所以"层数来自玩家输入"这条放大路径在这里一模一样。两个方法各带
     * {@code require = 1}，一处消失不该被另一处掩盖。</p>
     */
    @ModifyConstant(method = "survivalConstruct(Lnet/minecraft/item/ItemStack;ILcom/gtnewhorizon/structurelib/structure/ISurvivalBuildEnvironment;)I",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$waiveSurvivalBuildHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * <b>tooltip 里的高度提示（{@code MTEDistillationTower.java:142}）</b>：
     * {@code .beginVariableStructureBlock(3, 3, 3, 12, 3, 3, true)}，第四个 int 是 maxY。
     *
     * <p><b>为什么这里必须是 {@code @Redirect} 而不是 {@code @ModifyConstant}。</b>{@code createTooltip} 里没有可比对的
     * 常数可挑：那一串实参里只有 maxY 是 {@code bipush 12}，其余是 {@code iconst_3} / {@code iconst_1}，而同一个方法里
     * {@code addMaintenanceHatch} 的层位数组也写着 {@code iconst_3}、{@code addOutputHatch} 写 {@code iconst_2} 与
     * {@code iconst_3}——按常数改会误伤那几个仓室的层位数组。反过来，{@code beginVariableStructureBlock} 在整类里
     * <b>只出现 1 次</b>（{@code javap} 实测），按调用点重放没有第二个目标可命中，比按常数稳。</p>
     *
     * <p><b>为什么必须用 {@link PeStructureWaiver#pe$displayMax}、不能用 {@code pe$cap}。</b>tooltip 由
     * {@code createTooltip()} 在机器<b>构造时</b>生成一次，那一刻机器还没成形、身上没有任何仓室，
     * {@link PeStructureWaiver#pe$waived} 必然答 false——用它会得到"永远显示 12"，即注入写了却看不出效果。这一处只能
     * 按<b>开关</b>判，取舍的完整理由写在 {@code PeStructureWaiver.PE_DISPLAY_MAX} 的 javadoc 里：开关关掉时原样传回
     * {@code maxY}（{@code 12}），打开时答 255（1.7.10 的世界高度 y 0..255，而不是 {@code 2147483647} 那种不可达值）。</p>
     *
     * <p><b>target 字符串里没有 {@code net.minecraft}。</b>owner 是 {@code Lgregtech/api/util/MultiblockTooltipBuilder;}，
     * 无 srg 名，编译期与运行期是同一个字符串，不依赖 refmap（{@code #INJECT-10} 的闸门
     * {@code PeGtTargetChamberMixinTest} 守的就是这条）。{@code require = 1} 让这条调用一旦被 GT 换掉就报错。</p>
     */
    @Redirect(method = "createTooltip()Lgregtech/api/util/MultiblockTooltipBuilder;",
        at = @At(value = "INVOKE",
            target = "Lgregtech/api/util/MultiblockTooltipBuilder;beginVariableStructureBlock(IIIIIIZ)Lgregtech/api/util/MultiblockTooltipBuilder;"),
        require = 1)
    private MultiblockTooltipBuilder pe$waiveTooltipHeight(MultiblockTooltipBuilder builder, int minX, int maxX, int minY,
        int maxY, int minZ, int maxZ, boolean allowSub) {
        return builder.beginVariableStructureBlock(minX, maxX, minY, PeStructureWaiver.pe$displayMax(maxY), minZ, maxZ,
            allowSub);
    }
}
