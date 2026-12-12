package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 源仓（{@code MTESourceChamber}，gtnhlanth）的 {@code EXACT} 仓室数量要求，在本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/gtnhlanth/common/tileentity/MTESourceChamber.java}，行号已复核、未漂）。</b>三条要求
 * 是 {@code checkMachine} 末尾那个单 {@code return} 表达式的一部分（{@code :375-379}）：</p>
 * <ul>
 * <li>{@code :376} {@code && this.mInputBusses.size() == 1} → 豁免</li>
 * <li>{@code :377} {@code && this.mOutputBusses.size() == 1} → 豁免</li>
 * <li>{@code :378} {@code && this.mOutputBeamline.size() == 1} → 豁免</li>
 * </ul>
 *
 * <p><b>不动的两条（用户明令，按本站点表逐条照办）。</b>{@code :375} 的 {@code mMaintenanceHatches.size() == 1} 与
 * {@code :379} 的 {@code mEnergyHatches.size() == 1} 都<b>保留原样</b>——后者是「恰好 1 个能源仓」这道防双仓升压跳阶段的
 * 硬闸。本类只 redirect {@code ArrayList.size()} 的第 1/2/3 次出现，第 0 次（维护仓）与第 4 次（能源仓）没有注入点。</p>
 *
 * <p><b>为什么是这三个 {@code ordinal}。</b>{@code javap -p -c} 实测 {@code MTESourceChamber.checkMachine} 里
 * {@code Ljava/util/ArrayList;size()I} 共出现五次，顺序为：{@code :23 getfield mMaintenanceHatches} → {@code :26 size()}
 * （ordinal 0）、{@code :31 mInputBusses} → {@code :34 size()}（ordinal 1）、{@code :42 mOutputBusses} → {@code :45 size()}
 * （ordinal 2）、{@code :53 mOutputBeamline} → {@code :56 size()}（ordinal 3）、{@code :64 mEnergyHatches} →
 * {@code :67 size()}（ordinal 4）。方法开头 {@code :1 mOutputBeamline.clear()} 调的是 {@code clear()}，不进
 * {@code size()} 的计数。</p>
 *
 * <p><b>"读到的 size 会不会是中间态"——不会，已按字节码确认。</b>{@code mOutputBeamline} 在方法第一行被
 * {@code clear()}（{@code MTESourceChamber.java:373}，源码注释写明"Necessary due to the nature of the beamline hatch
 * adder"），随后 {@code checkPiece} 在收集结构方块的过程中把光束线仓加回这张表；{@code size() == 1} 的读取发生在
 * {@code checkPiece} 返回之后（字节码 {@code :13 checkPiece} 在 {@code :56 size()} 之前），所以拦的是<b>最终比对</b>，
 * 不是被清空的那一刻。{@code mInputBusses} / {@code mOutputBusses} 同理：本方法没有任何 {@code clear()} 作用于它们，
 * 两张表由基类的结构检查填好后才被读。</p>
 *
 * <p><b>注入点为什么在宿主类而不是基类。</b>{@code MTESourceChamber} 自有
 * {@code public boolean checkMachine(IGregTechTileEntity, ItemStack)} 覆写（源码 {@code :372}），基类
 * {@code MTEEnhancedMultiBlockBase} 上没有任何 {@code mOutputBeamline} 概念（那是本宿主的私有字段
 * {@code :5 private final ArrayList<MTEHatchOutputBeamline> mOutputBeamline}），所以三条比较只存在于这个子类里——打在基类
 * 既覆盖不到、也认不出这个字段。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}：这是 {@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回值是 int 而非 boolean"时的等价写法。门卫为假时右边原样调用 {@code size()}，不造假数据、
 * 不改写列表；门卫为真时右边不求值。豁免值是 {@code 1}，因为三条原文都要求"恰好 1 个"。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}（唯一被加载的
 * {@code mixins.ProjectE.json} 的 {@code package}）。需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = gtnhlanth.common.tileentity.MTESourceChamber.class, remap = false)
public abstract class PeGtStructureWaiverSourceChamberMixin {

    /** {@code MTESourceChamber.java:376}：输入总线必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveInputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTESourceChamber.java:377}：输出总线必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveOutputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTESourceChamber.java:378}：输出光束线仓必须恰好 1 个（{@code clear()} 之后、收集完成时的最终比对）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 3), require = 1)
    private int pe$waiveOutputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }
}
