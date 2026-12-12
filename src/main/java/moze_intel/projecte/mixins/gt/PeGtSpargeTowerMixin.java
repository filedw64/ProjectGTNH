package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTESpargeTower;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeLayeredFluidOverflow;
import moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 5 ({@link HatchRole#ME_OUTPUT_HATCH}) on GT++'s gas sparge tower
 * ({@code MTESpargeTower.java:53}).
 *
 * <p><b>Target: {@code MTESpargeTower.addLayerOutputHatch} ({@code MTESpargeTower.java:225-239}).</b> The layer element
 * {@code 'l'} ({@code :78-88}) offers the slot through {@code OutputHatch.withCount(:219-223)
 * .withAdder(MTESpargeTower::addLayerOutputHatch)} ({@code :62-64}), and that adder's
 * {@code instanceof MTEHatchOutput} ({@code :227}) refuses this mod's block, so the layer keeps no hatch and
 * {@code checkMachine} fails the tower ({@code :273-276}).</p>
 *
 * <p><b>Top centre is a different method.</b> The element {@code 'c'} ({@code :89-99}) collects through GT++'s
 * {@code addOutputToMachineList} ({@code :92-94}), which is what {@code PeGtGtppHatchMixin} answers for role 5 - and that
 * answer is routed into this same layer list by {@link PeLayeredOutputHatchAdder}, so the top centre does not need a patch
 * of its own.</p>
 *
 * <p><b>Why the flat list would silently void the fluid.</b> The tower reads {@code mOutputHatchesByLayer}
 * ({@code :103}) and nothing else - {@code addFluidOutputs} ({@code :292-300}), {@code getFluidOutputSlots}
 * ({@code :242-243}), layer invariant ({@code :273-276}), reset ({@code :260}), and even its own clear routine
 * ({@code :349-350}). A port written into {@code mOutputHatches} ({@code MTEMultiBlockBase.java:198}) is never asked.</p>
 *
 * <p><b>The layer index stays the host's.</b> The injected body reads no field: {@link HatchRoles#pe$attach} hands the
 * port's tile view back to the shadowed adder, whose stock body grows the outer list to {@code mHeight} ({@code :231-233})
 * and appends to index {@code mHeight - 1} ({@code :235-236}). The recursion ends on this body's first line - the view's
 * {@code getMetaTileEntity()} is the port, not an {@code MTEHatchProjectEBase}. GT++'s own {@code Logger.INFO} lines in
 * that body are stock behaviour and are left untouched.</p>
 *
 * <p><b>Zero effect on other blocks.</b> First statement: {@code HatchRoles.pe$isProjectEHatch(tile)}. A stock
 * {@code MTEHatchOutput}, another mod's block, or a block of this mod without role 5 returns at once and the host's own
 * {@code instanceof MTEHatchOutput} answers, so a tower without a block of ours is unchanged. {@code require = 1} plus the
 * {@code @Shadow} of the bridged method mean the class fails to apply instead of applying half of itself.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach; registered by name in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTESpargeTower.class, remap = false)
public abstract class PeGtSpargeTowerMixin implements PeLayeredOutputHatchAdder {

    /** The host's own per-layer adder; this bridge only re-opens it. */
    @Shadow
    protected abstract boolean addLayerOutputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex);

    @Override
    public boolean pe$addLayeredOutputHatch(IGregTechTileEntity portView, int casing) {
        return addLayerOutputHatch(portView, casing);
    }

    /**
     * {@code MTESpargeTower.addLayerOutputHatch} - full JVM descriptor. HEAD + cancellable: the stock body's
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
     * <b>"下标 ≥ 层数"的流体交给本模组仓室（角色 5）</b>。注入点是
     * {@code MTESpargeTower.addFluidOutputs}（{@code MTESpargeTower.java:291-302}，
     * 循环界在 {@code :293}）：宿主自己的循环只走到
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
     * <b>超级仓室豁免「每层必须有流体输出仓」（LAYERED）。</b>站点 {@code MTESpargeTower.java:273-278}：
     * {@code if (mOutputHatchesByLayer.get(mHeight - 1).isEmpty()) { … return false; }}
     *
     * <p><b>这个宿主<b>只</b>需要一次 {@code isEmpty()} redirect。</b>与蒸馏塔那个宿主不同，SpargeTower 的层判定
     * <b>没有</b> {@code size() < mHeight} 那一半——{@code javap -p -c} 实测 {@code MTESpargeTower.checkMachine} 里
     * {@code Ljava/util/List;size()I} <b>一次都不出现</b>（唯一的 {@code size()} 是偏移 {@code :304} 的
     * {@code Ljava/util/ArrayList;size()}，{@code mMaintenanceHatches}，末尾那条要求，不在本类 target 里）。所以这里
     * 不需要给 {@code size()} 打补丁，也就不存在"抬高 size() 之后 get() 越界"的问题：{@code get(mHeight - 1)} 的可达性
     * 与宿主今天<b>逐字相同</b>（它在宿主里本来就没有 size 护栏，靠 {@code addLayerOutputHatch}
     * 的 {@code while (size() < mHeight) add(...)} 维持不越界）。</p>
     *
     * <p><b>为什么 {@code ordinal = 0}。</b>{@code MTESpargeTower.checkMachine} 里
     * {@code Ljava/util/List;isEmpty()Z} 只出现<b>一次</b>（偏移 {@code :117}，紧跟
     * {@code invokeinterface Ljava/util/List;get(I)Ljava/lang/Object;} 的 {@code :109}）。写 {@code ordinal = 0} 把
     * "第一处、也是唯一一处"钉在源码里。</p>
     *
     * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
     * {@code !门卫 && layer.isEmpty()}：未豁免时右边<b>原样调用宿主那一句 {@code isEmpty()}</b> 并原样返回它的答案；
     * 门卫为真时短路到 {@code false}，右边连求值都不发生。这是 {@code PeGtOutputSpaceBypassMixin.java:43-52} 的
     * {@code A || stock()} 在"豁免要答 false"时的对偶写法（{@code !A && stock()}），短路方向同样保证原答案只在另一支上
     * 出现一次。</p>
     */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z", ordinal = 0), require = 1)
    private boolean pe$waiveLayerEmpty(List<MTEHatchOutput> layer) {
        return !PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) && layer.isEmpty();
    }
}
