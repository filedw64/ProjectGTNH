package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 量子计算机（{@code MTEQuantumComputer}，TecTech）的"不确定仓必须恰好 1 个"要求，在本模组超级仓室挂在这座结构上时不再
 * 生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/tectech/thing/metaTileEntity/multi/MTEQuantumComputer.java}，行号已复核、未漂）。</b>
 * {@code :219} 的方法收尾：{@code return eUncertainHatches.size() == 1;}（{@code checkMachine_EM}，源码 {@code :185} 起）。
 * </p>
 *
 * <p><b>不动的部分。</b>{@code :190-195} 的 {@code eRacks} 停下机循环、{@code :196} 的 {@code eRacks.clear()}、六次
 * {@code structureCheck_EM}（{@code :197-217}）与 {@code :218} 的 {@code eCertainMode} 计算全部原样保留——本类只在
 * {@code ArrayList.size()} 上动手，而这些行里没有 {@code size()} 调用。</p>
 *
 * <p><b>为什么这里不需要 {@code ordinal}，但仍写明了它。</b>{@code javap -p -c} 实测
 * {@code MTEQuantumComputer.checkMachine_EM} 里 {@code Ljava/util/ArrayList;size()I} <b>只出现一次</b>
 * （{@code :236 getfield eUncertainHatches} → {@code :239 size()}），所以 ordinal 只能是 0。显式写出 {@code ordinal = 0}
 * 是为了与本批次其它站点的写法一致，也让"同一方法以后多出一次 {@code size()} 时该改哪一行"变得可读——真出现那种情况，
 * 这里必须先复核 ordinal，否则 {@code require = 1} 会命中错误的那一次。</p>
 *
 * <p><b>"读到的 size 会不会是中间态"——不会。</b>{@code eUncertainHatches} 由结构收集（{@code structureCheck_EM} 链）填好后
 * 才被读；本方法对它只有一次 {@code eRacks.clear()}（另一个字段）。此外角色 9 的端口（
 * {@code PeGtUncertaintyMixin} 所补的 {@code MTEHatchUncertaintyPort}）也会被 {@code HatchRoles} 写进这张表，两者共同
 * 决定最终值——豁免只让"数量必须等于 1"不生效，不影响表里到底有什么。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}——{@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边原样调用 {@code size()}（不伪造数据、
 * 不改写列表），为真时右边不求值。豁免值 {@code 1}：原文要求"恰好 1 个"。</p>
 *
 * <p><b>为什么单独一个文件而不是塞进 {@code PeGtUncertaintyMixin}。</b>那个类 {@code @Mixin(TTMultiblockBase.class)}——
 * 是 TecTech 全部机器的公共基类之一，不是本宿主；把"量子计算机的结构检查"打在基类上会把 {@code require = 1} 摊到所有
 * TecTech 机器，而那些机器的 {@code checkMachine_EM} 里未必有这次 {@code size()}，mixin 会在它们身上抛错。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}。需由
 * {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = tectech.thing.metaTileEntity.multi.MTEQuantumComputer.class, remap = false)
public abstract class PeGtStructureWaiverQuantumComputerMixin {

    /** {@code MTEQuantumComputer.java:219}：{@code eUncertainHatches.size() == 1}。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveUncertainHatchCount(ArrayList<?> hatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : hatches.size();
    }
}
