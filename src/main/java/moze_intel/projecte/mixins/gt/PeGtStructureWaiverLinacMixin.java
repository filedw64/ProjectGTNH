package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 直线加速器（{@code MTELINAC}，gtnhlanth）的两条光束线仓数量要求，在本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/gtnhlanth/common/tileentity/MTELINAC.java}，行号已复核、未漂）。</b>
 * {@code :372} 一行里两条：{@code return this.mInputBeamline.size() == 1 && this.mOutputBeamline.size() == 1}
 * → 两条都豁免（本站点表把这一处的 {@code &&} 两个合取项<b>都</b>列为要豁免的，逐项 redirect 与整句等价：两项都取
 * {@code 1} 之后 {@code 1 == 1 && 1 == 1} 为真，正是"该要求不生效"）。</p>
 *
 * <p><b>不动的部分（用户明令）。</b>{@code :373} 的 {@code this.mEnergyHatches.size() <= 2} 是能源仓族的上界，且
 * 上界（{@code <=}）不在本分片的豁免口径内——它的 {@code ArrayList.size()}（ordinal 2）没有注入点。{@code :374} 的
 * {@code glassTier >= VoltageIndex.LuV} 与结构层数循环（{@code :360-369}）也不动。</p>
 *
 * <p><b>为什么是这两个 {@code ordinal}。</b>{@code javap -p -c} 实测 {@code MTELINAC.checkMachine} 里
 * {@code Ljava/util/ArrayList;size()I} 共三次：{@code :134 mInputBeamline} → {@code :137 size()}（ordinal 0）、
 * {@code :145 mOutputBeamline} → {@code :148 size()}（ordinal 1）、{@code :156 mEnergyHatches} → {@code :159 size()}
 * （ordinal 2）。方法前半段的 {@code length} 字段读写是 {@code getfield/putfield int}，不进 {@code size()} 计数。</p>
 *
 * <p><b>"读到的 size 会不会是中间态"——不会。</b>两条 {@code size()} 在层数循环（每层一次 {@code checkPiece}）全部结束
 * 之后才读（字节码 {@code :134}/{@code :145} 位于循环出口之后），本方法对这两张表没有任何 {@code clear()}。拦的是最终比对。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}——{@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边原样调用 {@code size()}（不伪造数据、
 * 不改写列表），为真时右边不求值。豁免值 {@code 1}：两条原文都要求"恰好 1 个"。</p>
 *
 * <p><b>为什么在宿主类而不是基类。</b>{@code mInputBeamline} / {@code mOutputBeamline} 是本宿主自有字段，基类
 * {@code MTEEnhancedMultiBlockBase} 不认识；{@code checkMachine} 由本宿主覆写（源码 {@code :345} 起），注入点只存在于
 * {@code MTELINAC} 自身的字节码里。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}。需由
 * {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = gtnhlanth.common.tileentity.MTELINAC.class, remap = false)
public abstract class PeGtStructureWaiverLinacMixin {

    /** {@code MTELINAC.java:372}（前半）：输入光束线仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveInputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }

    /** {@code MTELINAC.java:372}（后半）：输出光束线仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveOutputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }
}
