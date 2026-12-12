package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTEIndustrialMolecularTransformer;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 工业分子转换器（{@code MTEIndustrialMolecularTransformer}）的 {@code EXACT} 仓室数量要求：本模组超级仓室挂在这座
 * 结构上时不再生效。
 *
 * <p><b>站点（行号已复核，与 {@code Temp/waiver/sites.md} S2 第 1 行一致、未漂）。</b>
 * {@code MTEIndustrialMolecularTransformer.java:136}：
 * {@code if (this.mOutputBusses.size() != 1 || this.mEnergyHatches.size() != 1) return false;} —— 本类<b>只</b>豁免
 * 前一半（{@code mOutputBusses.size() != 1}）。</p>
 *
 * <p><b>同一行后半的 {@code mEnergyHatches.size() != 1} 一个字都不碰（用户明令）。</b>"恰好 1 个能源仓"是防止玩家用两个
 * 能源仓升压跳阶段的硬闸，豁免它等于开作弊口。字节码层面这两半天然分得开：{@code javap -p -c} 实测
 * {@code checkMachine} 里 {@code Ljava/util/ArrayList;size()I} 一共出现<b>两次</b>——偏移 {@code :19} 紧跟在
 * {@code getfield mOutputBusses:Ljava/util/ArrayList;}（{@code :16}）之后，是 <b>ordinal 0</b>，也就是本类拦的那一次；
 * 偏移 {@code :30} 紧跟在 {@code getfield mEnergyHatches:Ljava/util/ArrayList;}（{@code :27}）之后，是 ordinal 1，不碰。
 * {@code mOutputBusses} 与 {@code mEnergyHatches} 的静态类型都是 {@code ArrayList}
 * （{@code MTEMultiBlockBase.java:200} / {@code :205}），所以两半落在同一个 {@code target} 上，只能靠 {@code ordinal}
 * 分辨——这正是本类必须写 {@code ordinal = 0} 的原因，也是它<b>不能</b>写成不带 {@code ordinal} 的原因：不带就会同时命中
 * 能源仓那一次。</p>
 *
 * <p><b>豁免值为什么是 1。</b>原文是"必须恰好 1 个"，所以门卫为真时返回 {@code 1}：{@code 1 != 1} 为假 → 不再
 * {@code return false}。返回任何别的值都会让这一半另有一半不成立。这里改的是<b>对宿主自己那个列表的计数答案</b>，
 * 没有构造任何列表、没有往 {@code mOutputBusses} 里塞任何对象。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体第一句就是
 * {@code PeStructureWaiver.pe$waived(...)} 的取反提前返回，未豁免时第二句<b>原样调用宿主的
 * {@code mOutputBusses.size()}</b>，没有中间量；门卫为真时那一次 {@code size()} 连求值都不发生。门卫为假覆盖三种情况：
 * 结构上没挂本模组仓室、配置开关关掉、{@code machine == null}。这是
 * {@code PeGtOutputSpaceBypassMixin.java:43-52} 的 {@code A || stock()} 短路在"返回值是 int 而不是 boolean"时的等价写法
 * ——三元/提前返回的第一支是豁免值，原答案留在另一支（与 {@code PeGtStructureWaiverForgeOfGodsMixin} 同一形状）。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，但第一行声明 {@code moze_intel.projecte.mixins.ae2}——GTNHGradle 只
 * 加载 {@code mixins.ProjectE.json} 一个配置文件，其 {@code package} 是 {@code moze_intel.projecte.mixins.ae2}，目录只是
 * 本模组自己的分树习惯（同 {@code PeGtInitMixin} 的类注释）。本类需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = MTEIndustrialMolecularTransformer.class, remap = false)
public abstract class PeGtStructureWaiverIndustrialMolecularTransformerMixin {

    /** {@code MTEIndustrialMolecularTransformer.java:136} 前半：ME 输出总线必须恰好 1 个（同一行的能源仓那一半不动）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveOutputBusCount(ArrayList<?> busses) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return busses.size();
        return 1;
    }
}
