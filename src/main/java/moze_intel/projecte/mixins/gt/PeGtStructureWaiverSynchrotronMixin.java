package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 同步加速器（{@code MTESynchrotron}，gtnhlanth）的两条光束线仓数量要求，在本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/gtnhlanth/common/tileentity/MTESynchrotron.java}，行号已复核、未漂）。</b>
 * {@code :777} 一行里有两条：{@code return this.mInputBeamline.size() == 1 && this.mOutputBeamline.size() == 1}
 * → 两条都豁免。</p>
 *
 * <p><b>不动的三条（用户明令，按本站点表逐条照办）。</b></p>
 * <ul>
 * <li>{@code :779} 的 {@code (this.mEnergyHatches.size() == 4 || this.mExoticEnergyHatches.size() == 4)}：能源仓族的
 * <b>"恰好 4 个"</b>是防双仓升压跳阶段的硬闸，一个字不动。字节码里它是 {@code ArrayList.size()} 的第 3 次出现
 * （ordinal 2）与一次 {@code invokeinterface java/util/List.size()}，两个都没有注入点。</li>
 * <li>声明式的 {@code atLeast(...)} 三处（{@code HatchElement} 构建器里，不在 {@code checkMachine} 内）：那是结构
 * 元素的声明，不是本类改动对象。</li>
 * </ul>
 *
 * <p><b>为什么是这两个 {@code ordinal}。</b>{@code javap -p -c} 实测 {@code MTESynchrotron.checkMachine} 里
 * {@code Ljava/util/ArrayList;size()I} 共三次：{@code :115 mInputBeamline} → {@code :118 size()}（ordinal 0）、
 * {@code :126 mOutputBeamline} → {@code :129 size()}（ordinal 1）、{@code :144 mEnergyHatches} → {@code :147 size()}
 * （ordinal 2）。{@code mExoticEnergyHatches} 的静态类型是 {@code java/util/List}（{@code :155 invokeinterface
 * java/util/List.size()}），与 {@code ArrayList.size()} 是两个 target。方法开头那几行是 {@code putfield} 与一次
 * {@code invokeinterface java/util/List.clear()}（{@code :32}，作用于 {@code mExoticEnergyHatches}），都不进
 * {@code size()} 的 ordinal 计数。</p>
 *
 * <p><b>"读到的 size 会不会是中间态"——不会。</b>两条 {@code size()} 都在两次 {@code checkPiece}（字节码 {@code :17} 与
 * {@code :22}）之后读，此时结构方块遍历已完成、两张光束线表也已填好；本方法里没有任何 {@code clear()} 作用于它们。拦的是
 * 最终比对。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}——{@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边原样调用 {@code size()}（不伪造数据、
 * 不改写列表），为真时右边不求值。豁免值 {@code 1}：两条原文都要求"恰好 1 个"。</p>
 *
 * <p><b>为什么在宿主类而不是基类。</b>{@code mInputBeamline} / {@code mOutputBeamline} 是 gtnhlanth 这四个光束线宿主各自
 * 声明的字段，基类 {@code MTEExtendedPowerMultiBlockBase} 不认识它们；{@code checkMachine} 由本宿主覆写（源码
 * {@code :756} 起），所以注入点只存在于 {@code MTESynchrotron} 自身的字节码里。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}。需由
 * {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = gtnhlanth.common.tileentity.MTESynchrotron.class, remap = false)
public abstract class PeGtStructureWaiverSynchrotronMixin {

    /** {@code MTESynchrotron.java:777}（前半）：输入光束线仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveInputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }

    /** {@code MTESynchrotron.java:777}（后半）：输出光束线仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveOutputBeamlineCount(ArrayList<?> beamlines) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : beamlines.size();
    }
}
