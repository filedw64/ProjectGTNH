package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEElementalDuplicator;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 12 ({@link HatchRole#DATA_ORB}) on GT++'s large elemental replicator: lets the ProjectE block
 * hold the machine's data orb repository slot.
 *
 * <p><b>Target: {@code MTEElementalDuplicator.addDataOrbHatch} ({@code MTEElementalDuplicator.java:246-263}).</b> The
 * machine's data orb element is a hatch adder of its own (:162-169) - {@code hatchClass(MTEHatchElementalDataOrbHolder)}
 * (:164), {@code shouldReject(...)} (:165) and {@code adder(MTEElementalDuplicator::addDataOrbHatch)} - and
 * {@code HatchElementBuilder.build()} decides a position by that adder alone (:434-438): the {@code hatchClass} only feeds
 * the placement preview (:440-451) and {@code shouldReject} only the auto-build (:510). Stock tests
 * {@code instanceof MTEHatchElementalDataOrbHolder} (:254) on the block's MTE, which this mod's block can never be - its
 * data orb repository is a <b>port</b> ({@code MTEHatchDataOrbPort}).</p>
 *
 * <p><b>Why this host needs a mixin at all, while the four data access hosts need one only for the slot.</b> Their adders
 * are public, so the port reaches their lists by handing the machine its own adder plus a tile view
 * ({@code HatchRoles.pe$registerPort}, the pattern of {@code PeGtChemicalPlantMixin}). This one is <b>private</b>, so it
 * cannot be called from outside: the companion interface mixin {@code PeGtElementalDuplicatorAccess} re-opens the very
 * same method with {@code @Invoker}, and the machine keeps writing {@code mReplicatorDataOrbHatches} (:57) itself - through
 * {@code addToMachineListInternal} (:256, {@code GTPPMultiBlockBase.java:482-555}, whose {@code instanceof MTEHatch} test
 * at :513/:546 and unchecked {@code (E)} cast at :521/:551 the port passes because it is a real
 * {@code MTEHatchElementalDataOrbHolder}).</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers - which on the way back in is this very method, one recursion deeper, called by the
 * bridge with a tile view whose MTE is the port. That second entry returns at the guard below (the view is not a block of
 * this mod) and the stock body adds the port, so the list, its type and the {@code size() != 1} rule of
 * {@code checkMachine} (:185) stay GT++'s.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)}; a tile that is not ours returns before any field is read, a real
 * {@code MTEHatchElementalDataOrbHolder} keeps the stock answer, and a block of this mod without the role registered also
 * returns, so stock refuses the slot exactly as before.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtChemicalPlantMixin}.</p>
 */
@Mixin(value = MTEElementalDuplicator.class, remap = false)
public abstract class PeGtElementalDuplicatorMixin {

    @Inject(method = "addDataOrbHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataOrb(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.duplicator");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.DATA_ORB)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.duplicator", t);
        }
    }

    /**
     * <b>超级仓室豁免「数据球仓必须恰好 1 个」（{@code EXACT}）。</b>站点 {@code MTEElementalDuplicator.java:185}：
     * {@code if (this.mReplicatorDataOrbHatches.size() != 1) { return false; }}。
     *
     * <p>上面那个 {@code @Inject} 只负责把本模组的方块<b>当作</b>一个数据球仓收进这个列表（走宿主自己的
     * {@code addDataOrbHatch}），"恰好 1 个"这条数量要求本身仍是 GT++ 的；本方法就是让它在超级仓室挂在这座结构上时
     * 不再生效的那一半。</p>
     *
     * <p><b>为什么 {@code ordinal = 0}。</b>{@code javap -p -c} 实测 {@code MTEElementalDuplicator.checkMachine} 里
     * {@code Ljava/util/ArrayList;size()I} 只出现<b>一次</b>（偏移 {@code :19}，紧跟
     * {@code getfield mReplicatorDataOrbHatches:Ljava/util/ArrayList;} 的 {@code :16}）。同一方法里没有别的
     * {@code size()}／{@code isEmpty()}，所以这一处没有误伤别的要求的可能。</p>
     *
     * <p><b>豁免值为什么是 1。</b>原文是 {@code != 1}，所以门卫为真时返回 {@code 1}：{@code 1 != 1} 为假。改的是对宿主
     * 自己那个列表的<b>计数答案</b>——没有构造任何列表，也没有往 {@code mReplicatorDataOrbHatches} 里塞任何对象。
     * 同一个 {@code checkMachine} 里其余两项（{@code mCasing >= 120} 的机壳下界、{@code checkHatch()}）照旧。</p>
     *
     * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体第一句是门卫的取反提前返回，未豁免时第二句原样调用宿主的
     * {@code mReplicatorDataOrbHatches.size()}；门卫为真时那次 {@code size()} 连求值都不发生。这是
     * {@code PeGtOutputSpaceBypassMixin.java:43-52} 的 {@code A || stock()} 短路在"返回值是 int"时的等价写法。</p>
     */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveDataOrbCount(ArrayList<?> hatches) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return hatches.size();
        return 1;
    }
}
