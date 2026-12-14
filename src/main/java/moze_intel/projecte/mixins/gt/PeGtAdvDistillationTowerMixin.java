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
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.MultiblockTooltipBuilder;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.advanced.MTEAdvDistillationTower;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeLayeredFluidOverflow;
import moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 5 ({@link HatchRole#ME_OUTPUT_HATCH}) on GT++'s advanced distillation tower
 * ({@code MTEAdvDistillationTower.java:60}).
 *
 * <p><b>Target: {@code MTEAdvDistillationTower.addLayerOutputHatch} ({@code MTEAdvDistillationTower.java:157-164}).</b>
 * The layered element is offered by three elements at once: {@code 'l'} ({@code :112-121}, {@code :115}), {@code 't'}
 * ({@code :139-145}, {@code :141}) and - through {@code OutputHatch.withCount(:151-155).withAdder(...)}
 * ({@code :94-96}) - both of them again, and every one of those decides the slot by this adder alone, whose
 * {@code instanceof MTEHatchOutput} ({@code :159}) refuses this mod's block.</p>
 *
 * <p><b>Top centre is a different method.</b> The element {@code 'c'} ({@code :122-138}) collects the top centre through
 * GT++'s {@code addOutputToMachineList} ({@code :128-130}) and a muffler adder ({@code :125-127}), which is what
 * {@code PeGtGtppHatchMixin} answers; that answer reaches this layer list through
 * {@link PeLayeredOutputHatchAdder}, so the top centre needs no patch of its own.</p>
 *
 * <p><b>Why the flat list would silently void the fluid - and why this host is the worst of the four.</b>
 * {@code addOutput} ({@code :318-329}) walks the layer lists <b>only</b>, in both of its passes, and so do
 * {@code addFluidOutputs} ({@code :332-346}), {@code getFluidOutputSlots} ({@code :349-350}) and
 * {@code canDumpFluidToME} ({@code :404-407}). The stock adder itself writes both lists ({@code :162-163}), which is the one
 * place in this family where {@code mOutputHatches} is not dead - and it is the proof that this mod's port belonged there
 * anyway: without it, the port that the GT collector would have put into {@code mOutputHatches} is never read by anything
 * this machine does.</p>
 *
 * <p><b>The layer index stays the host's.</b> The injected body reads no field: {@link HatchRoles#pe$attach} hands the
 * port's tile view back to the shadowed adder, whose stock body grows the outer list to {@code mHeight} ({@code :160}) and
 * appends to index {@code mHeight - 1} ({@code :162-163}). The recursion ends on this body's first line - the view's
 * {@code getMetaTileEntity()} is the port, not an {@code MTEHatchProjectEBase}.</p>
 *
 * <p><b>Zero effect on other blocks.</b> First statement: {@code HatchRoles.pe$isProjectEHatch(tile)}. A stock
 * {@code MTEHatchOutput}, another mod's block, or a block of this mod without role 5 returns at once and the host's own
 * {@code instanceof MTEHatchOutput} answers, so a tower without a block of ours is unchanged. {@code require = 1} plus the
 * {@code @Shadow} of the bridged method mean the class fails to apply instead of applying half of itself.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach; registered by name in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTEAdvDistillationTower.class, remap = false)
public abstract class PeGtAdvDistillationTowerMixin implements PeLayeredOutputHatchAdder {

    /** The host's own per-layer adder; this bridge only re-opens it. */
    @Shadow
    protected abstract boolean addLayerOutputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex);

    @Override
    public boolean pe$addLayeredOutputHatch(IGregTechTileEntity portView, int casing) {
        return addLayerOutputHatch(portView, casing);
    }

    /**
     * {@code MTEAdvDistillationTower.addLayerOutputHatch} - full JVM descriptor. HEAD + cancellable: the stock body's
     * {@code instanceof MTEHatchOutput} can never accept this mod's block, so the slot decision is made here.
     */
    @Inject(method = "addLayerOutputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectLayerOutput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.dtLayer");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // Only the fluid role claims a layered output slot; every other role keeps the host's own answer here.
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
     * 宿主自己的当前层号（{@code MTEAdvDistillationTower.java:72}）。豁免要让 {@code size() < mHeight} 这一半不成立，
     * 就必须读到宿主在<b>同一次判定</b>里用的那个 {@code mHeight}——自己另算一份会把"第几层"算错。
     */
    @Shadow
    protected int mHeight;

    /**
     * <b>"下标 ≥ 层数"的流体交给本模组仓室（角色 5）</b>。注入点是
     * {@code MTEAdvDistillationTower.addFluidOutputs}（{@code MTEAdvDistillationTower.java:331-346}，
     * 塔模式的循环界在 {@code :335}，Distillery 那一支在 {@code :340-345}）：宿主自己的循环只走到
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
        // Distillery 模式（:340-345）对每个流体调 addOutput，而 addOutput（:318-329）自己走遍所有层，本来就全投了：
        // 只处理塔模式，否则这一支会把同一批流体投第二遍。Mode.Distillery 的配方表是 RecipeMaps.distilleryRecipes
        // （:412-431），所以这一句就是"现在是不是塔模式"。
        final MTEMultiBlockBase self = (MTEMultiBlockBase) (Object) this;
        if (self.getRecipeMap() != RecipeMaps.distillationTowerRecipes) return;
        PeLayeredFluidOverflow.deliver(outputFluids, mOutputHatchesByLayer);
    }

    /**
     * <b>超级仓室豁免「每层必须有流体输出仓」（LAYERED）。</b>站点 {@code MTEAdvDistillationTower.java:252-255}：
     * {@code if (mOutputHatchesByLayer.size() < mHeight || mOutputHatchesByLayer.get(mHeight - 1).isEmpty()) return false;}
     * ——与 {@code MTEDistillationTower} 同形态，因此同样是三个 {@code @Redirect}，理由一致，这里只记本宿主的差异。
     *
     * <p><b>为什么要三个而不是两个。</b>要让 {@code A || B} 整体为假，{@code A}（{@code size() < mHeight}）与
     * {@code B}（本层非空）必须同时为假；而把 {@code A} 改成假会让 {@code get(mHeight - 1)} 首次变得<b>可达</b>，在"外层
     * 列表比 {@code mHeight} 短"的豁免场合直接抛 {@code IndexOutOfBoundsException}（结构检查跑在服务端主线程上）。
     * {@link #pe$waiveLayerLookup} 就是挡这一下的，越界时交回宿主自己的 {@code mOutputHatches}——一个真实对象，且紧接着的
     * {@code isEmpty()} 由 {@link #pe$waiveLayerEmpty} 直接答 {@code false}，所以它不会被读到；不 {@code new} 任何列表，
     * 也不往层映射里写任何东西（详见 {@code PeGtDistillationTowerMixin#pe$waiveLayerCoverage} 的同一段说明）。</p>
     *
     * <p><b>三个 {@code ordinal = 0} 的依据是 {@code javap -p -c} 实测。</b>{@code MTEAdvDistillationTower.checkMachine} 里
     * {@code Ljava/util/List;size()I} 出现一次（偏移 {@code :68}）、{@code Ljava/util/List;get(I)Ljava/lang/Object;}
     * 一次（{@code :90}）、{@code Ljava/util/List;isEmpty()Z} 一次（{@code :98}）。<b>注意同一方法里还有一次
     * {@code isEmpty()}</b>（偏移 {@code :119}，{@code mMufflerHatches}），但那个字段的静态类型是
     * {@code ArrayList}（{@code MTEMultiBlockBase.java:204}），走的是
     * {@code invokevirtual Ljava/util/ArrayList;isEmpty()Z}——与 {@code java/util/List} 不是同一个 target，天然分得开。
     * 也就是说 {@code :256} 的 {@code !mMufflerHatches.isEmpty()} 照旧生效，消声仓那一条要求一个字都没动。</p>
     *
     * <p><b>门卫第一行。</b>三个注入体都以门卫的取反提前返回开头，未豁免时第二句原样是宿主原来的那一句
     * （{@code layers.size()} / {@code layers.get(layer)} / {@code layer.isEmpty()}）。</p>
     */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;size()I", ordinal = 0), require = 1)
    private int pe$waiveLayerCoverage(List<List<MTEHatchOutput>> layers) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return layers.size();
        // 豁免：把"已有输出仓的层数"答成至少当前层号，使 size() < mHeight 这一半不成立（另一半见 pe$waiveLayerEmpty）。
        return Math.max(layers.size(), mHeight);
    }

    /** 上面那个 {@code size()} 被抬高之后的配套闸：越界时交回宿主自己的平铺输出仓列表，不让宿主抛越界。 */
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

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 高度天花板：装了超级仓室时解除"塔最多 12 层"。
    //
    // 塔的第 i 层只输出第 i 个流体，可用输出层槽位 = mHeight（下标 0..mHeight-1），塔总高 = mHeight + 1；原来
    // mHeight < 12 只给得出 11 个槽位，而石化模块在塔模式下吃的那张表有 17 个流体产物。四个站点里三个是同一个数 12，
    // 但**匹配手法必须逐个判断**（tooltip 那处不能用 @ModifyConstant，理由写在 pe$tooltipStructHeight 上）。
    // 上限值本身不写在这里：PeStructureWaiver 是"豁免时该是多少"的唯一实现点，本段只负责把宿主的常数转交给它，
    // 因此"未豁免 = 一个字节都没变"是那个三元表达式的字面行为，不依赖任何注释。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * <b>站点 1：结构检查的循环界。</b>{@code MTEAdvDistillationTower.checkMachine} 里的 {@code while (mHeight < 12)}。
     *
     * <p><b>javap 依据（本机 {@code javap -p -c} 复核）。</b>偏移 {@code :38 aload_0} / {@code :39 getfield mHeight}
     * / {@code :42 bipush 12} / {@code :44 if_icmpge 141}——整个 {@code checkMachine} 里 {@code bipush 12}
     * <b>恰好一次</b>，就是这条界，所以 {@code intValue = 12} 加 {@code require = 1} 命中唯一目标。</p>
     *
     * <p><b>同一方法里的 {@code bipush 11} 一个字都不能动。</b>偏移 {@code :177 bipush 11} 是
     * {@code if (check && mHeight < 11)}（"塔高不满 11 层就切回 DistillationTower 模式"）的判据，
     * {@code onModeChangeByScrewdriver} 里还有一条偏移 {@code :4 bipush 11} 的同形判据——塔长高之后这两条照旧成立，
     * 改掉会把模式判定弄坏。{@code intValue = 12} 天然不匹配 11；本注入也<b>不是</b> {@code @ModifyConstant} 裸用，
     * 它带着方法限定，只落在这一个方法上。</p>
     *
     * <p><b>未豁免时逐字不变。</b>处理体只有一句 {@link PeStructureWaiver#pe$cap}：门卫为假时它原样返回传进来的
     * {@code original}，也就是 {@code 12} 自己，字节码里那个 {@code bipush 12} 落回原位。</p>
     */
    @ModifyConstant(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$unboundTowerHeight(int original) {
        return PeStructureWaiver.pe$cap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * <b>站点 2：建造工具的高度夹取（正常建造）。</b>{@code construct} 里的
     * {@code GTStructureChannels.STRUCTURE_HEIGHT.getValueClamped(stackSize, 3, 12)}，{@code 12} 是 max 参数，
     * 不放开则"塔能长多高"由结构检查答应、"建造工具愿意搭多高"却被这里夹回 12 层。
     *
     * <p><b>javap 依据。</b>偏移 {@code :15 aload_1} / {@code :16 iconst_3} / {@code :17 bipush 12}
     * / {@code :19 invokevirtual getValueClamped}——三参数的压栈顺序证明 {@code 12} 就是 max；
     * 整个 {@code construct} 里 {@code bipush 12} <b>恰好一次</b>。</p>
     *
     * <p><b>三个站点三种上限，判据是"这条路径有没有天然终止条件"，不是那个常数长得一样。</b>
     * 同一个 {@code 12} 在本宿主里出现三次，约束来源却完全不同。</p>
     *
     * <p><b>一、结构检查（站点 1）可以真·不设上限。</b>{@code while (mHeight < 12)} 的循环体第一件事就是
     * {@code checkPiece}，它返回 false 或顶层被找到，循环立刻结束——{@code checkPiece} 本身就是天然终止条件，
     * 塔能搭多高上限就是多高（物理上再受世界高度约束）。所以那里用 {@link PeStructureWaiver#pe$cap} 答
     * {@link PeStructureWaiver#PE_UNBOUNDED}，不担心放大。</p>
     *
     * <p><b>二、建造工具（本处与站点 3）必须夹在 32。</b>{@code getValueClamped} 的实现是
     * {@code Math.min(max, channelData + min - 1)}，层数<b>完全来自玩家在建造工具里填的那个 channel 值</b>；
     * 而 {@code construct} 的 {@code for (int i = 1; i < tTotalHeight - 1; i++)} 里<b>没有</b> {@code checkPiece}
     * 那样的提前终止——每一层都是一次 {@code buildPiece}，把整层方块真的放下去。若 max 写成
     * {@link PeStructureWaiver#PE_UNBOUNDED}，玩家手滑填 60000 就等于"遍历 60000 层、放 60000 层方块"，
     * 一次输入被放大成卡死。<b>所以这一处不能用 {@code pe$cap}</b>，用
     * {@link PeStructureWaiver#pe$buildCap}：豁免时答 {@link PeStructureWaiver#PE_BUILD_MAX}（32 层）——
     * 十七个流体产物的塔总高 18 层，32 够用且留有余量，同时让手滑值不直接生效（`Math.min` 夹住）。
     * 这不是"保守"，而是这条路径唯一缺的东西就是终止条件。</p>
     *
     * <p><b>三、tooltip 按开关判。</b>理由见 {@link #pe$tooltipStructHeight}：{@code createTooltip} 在机器
     * <b>构造时</b>生成一次，那一刻身上没有任何仓室，只能按开关而不是按"这台机器挂着超级仓室"判。</p>
     *
     * <p><b>未豁免时逐字不变。</b>{@code pe$buildCap} 门卫为假时原样返回 {@code original}，即 {@code 12}。</p>
     */
    @ModifyConstant(method = "construct(Lnet/minecraft/item/ItemStack;Z)V",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$unboundConstructHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * <b>站点 3：建造工具的高度夹取（生存建造）。</b>与站点 2 是同一条 {@code getValueClamped(stackSize, 3, 12)}，
     * 但长在另一个方法里，必须各自注入一次（{@code require = 1} 是按方法算的，站点 2 的注入不会替这个方法兜底）。
     *
     * <p><b>javap 依据。</b>偏移 {@code :32 aload_1} / {@code :33 iconst_3} / {@code :34 bipush 12}
     * / {@code :36 invokevirtual getValueClamped}——整个 {@code survivalConstruct} 里 {@code bipush 12}
     * <b>恰好一次</b>。</p>
     *
     * <p><b>未豁免时逐字不变。</b>{@code pe$buildCap} 门卫为假时返回 {@code original}。用 {@code pe$buildCap}
     * 而不是 {@code pe$cap} 的理由与站点 2 完全一致——生存建造的循环同样没有 {@code checkPiece} 那样的天然终止条件，
     * 层数同样来自玩家填的 channel 值，所以同样夹在 {@link PeStructureWaiver#PE_BUILD_MAX}。三点对比见站点 2 的 javadoc。</p>
     */
    @ModifyConstant(
        method = "survivalConstruct(Lnet/minecraft/item/ItemStack;ILcom/gtnewhorizon/structurelib/structure/ISurvivalBuildEnvironment;)I",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$unboundSurvivalConstructionHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * <b>站点 4：tooltip 的高度提示。</b>源码站点 {@code MTEAdvDistillationTower.java:187} 的
     * {@code .beginVariableStructureBlock(3, 3, 3, 12, 3, 3, true)}，第 4 个 int（maxY）是本 shard 要放开的那一个。
     *
     * <p><b>javap 依据。</b>偏移 {@code :110 iconst_3} / {@code :111 iconst_3} / {@code :112 iconst_3}
     * / {@code :113 bipush 12} / {@code :115 iconst_3} / {@code :116 iconst_3} / {@code :117 iconst_1}
     * / {@code :118 invokevirtual beginVariableStructureBlock(IIIIIIZ)}——七个实参的压栈顺序与源码
     * {@code (3, 3, 3, 12, 3, 3, true)} 逐字对得上，{@code :113} 就是 maxY。</p>
     *
     * <p><b>为什么这里必须是 {@code @Redirect}，绝不能像站点 1-3 那样用 {@code @ModifyConstant}——这是本 shard 与
     * 一般蒸馏塔（S-DT）最大的一处差异。</b>{@code createTooltip} 里<b>有两个 {@code bipush 12}</b>：一个是上面的 maxY
     * （{@code :113}），另一个是 {@code :84 bipush 12 → :86 Integer.valueOf → :89 addStaticParallelInfo}
     * ——{@code protected static final int DT_MODE_MAX_PARALLELS = 12} 被编译期内联进了 {@code createTooltip}。
     * {@code @ModifyConstant(intValue = 12)} 会<b>两处都命中</b>：{@code require = 1} 只保证"至少匹配一次"，
     * 匹配到两个时它<b>不会失败</b>，于是并行度那一行被静默改成 {@code 2147483647} 或 {@code 255}。所以这一处按"调用点"
     * 定位，{@code target} 就是那条 {@code beginVariableStructureBlock} 调用本身；{@code createTooltip} 里另一处
     * {@code :130 bipush 7}（{@code addCasingInfoMin}）因此没被牵连（那一个是 7，本来也不同值）。另外
     * {@code getMaxParallelRecipes} 的 {@code switch} 分支里还有一个 {@code :44 bipush 12}——它不在本注入的方法限定内，
     * 也不是 {@code createTooltip} 的东西，这里只是把它记下来，免得下一个读 javap 的人以为漏了一处。</p>
     *
     * <p><b>为什么这里用 {@code pe$displayMax} 而不是 {@code pe$cap}。</b>{@code createTooltip} 在机器<b>构造时</b>
     * 生成一次，那一刻机器还没成形、身上没有任何仓室，{@link PeStructureWaiver#pe$waived} 必然答 false——按"挂着超级仓室"
     * 判会写成"永远是原字号"。所以这一处按<b>开关</b>判，且答的是人读得懂的 255（世界高度上限）而不是 2147483647。</p>
     *
     * <p><b>未豁免时逐字不变。</b>处理体把收到的七个实参按原顺序原样重放，只有 {@code maxY} 一个位置换成
     * {@code pe$displayMax(maxY)}：开关关掉时它返回 {@code maxY} 即 {@code 12}，与宿主原来的调用<b>完全等价</b>。
     * 这里连 {@code allowSub} 都不改写，就是为了让"未豁免"这条路径没有任何可观察差异。</p>
     */
    @Redirect(method = "createTooltip()Lgregtech/api/util/MultiblockTooltipBuilder;",
        at = @At(value = "INVOKE",
            target = "Lgregtech/api/util/MultiblockTooltipBuilder;beginVariableStructureBlock(IIIIIIZ)Lgregtech/api/util/MultiblockTooltipBuilder;"),
        require = 1)
    private MultiblockTooltipBuilder pe$tooltipStructHeight(MultiblockTooltipBuilder builder, int minX, int maxX, int minY,
        int maxY, int minZ, int maxZ, boolean allowSub) {
        return builder.beginVariableStructureBlock(minX, maxX, minY, PeStructureWaiver.pe$displayMax(maxY), minZ, maxZ,
            allowSub);
    }
}
