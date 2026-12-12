package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 研究站（{@code MTEResearchStation}，TecTech）的"物体架必须恰好 1 个"要求，在本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/tectech/thing/metaTileEntity/multi/MTEResearchStation.java}，行号已复核、未漂）。</b>
 * {@code :204} 的方法收尾：{@code return eHolders.size() == 1;}（{@code checkMachine_EM}，源码 {@code :189} 起）。</p>
 *
 * <p><b>不动的部分。</b>{@code :190-194} 的 {@code eHolders} 停下机循环与 {@code :195} 的 {@code eHolders.clear()}、
 * {@code :197-199} 的 {@code structureCheck_EM("main", 1, 3, 4)}、{@code :201-203} 的重新 {@code setActive} 全部原样保留；
 * 本类只在 {@code ArrayList.size()} 上动手。另注：源码 {@code :735} 还有一处 {@code eHolders.size()}，但它在别的方法里，
 * 不在本注入点的 {@code method} 范围内。</p>
 *
 * <p><b>为什么这里不需要 {@code ordinal}，但仍写明了它。</b>{@code javap -p -c} 实测
 * {@code MTEResearchStation.checkMachine_EM} 里 {@code Ljava/util/ArrayList;size()I} <b>只出现一次</b>
 * （{@code :117 getfield eHolders} → {@code :120 size()}）；另外两处 {@code getfield eHolders}（{@code :46}、{@code :67}）
 * 是 {@code validMTEList(...)} 的迭代源，走 {@code Iterator}，不产生 {@code size()}。显式 {@code ordinal = 0} 与本批次其它
 * 站点写法一致，也把"以后若多出一次 {@code size()} 必须先复核"写在读代码就能看到的地方。</p>
 *
 * <p><b>"读到的 size 会不会是中间态"——不会。</b>{@code eHolders.clear()} 之后由 {@code structureCheck_EM} 重新收集，读取发生在
 * 结构检查返回之后（字节码 {@code :117 size()} 在 {@code structureCheck_EM} 调用之后）。拦的是最终比对。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}——{@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边原样调用 {@code size()}（不伪造数据、
 * 不改写列表），为真时右边不求值。豁免值 {@code 1}：原文要求"恰好 1 个"。</p>
 *
 * <p><b>为什么单独一个文件而不是塞进 {@code PeGtTTHatchRoleMixin}。</b>那个类不是 {@code @Mixin(MTEResearchStation.class)}，
 * 它只是在注释里提到本宿主；把结构检查打在它身上会张冠李戴，且 {@code require = 1} 会摊到它真正的目标类上。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}。需由
 * {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = tectech.thing.metaTileEntity.multi.MTEResearchStation.class, remap = false)
public abstract class PeGtStructureWaiverResearchStationMixin {

    /** {@code MTEResearchStation.java:204}：{@code eHolders.size() == 1}。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveObjectHolderCount(ArrayList<?> holders) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : holders.size();
    }
}
