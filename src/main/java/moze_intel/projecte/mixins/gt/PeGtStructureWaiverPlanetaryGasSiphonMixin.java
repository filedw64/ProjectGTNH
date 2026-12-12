package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 行星气体虹吸器（{@code TileEntityPlanetaryGasSiphon}，gtnhintergalactic）的 {@code EXACT} 仓室数量要求，在本模组超级
 * 仓室挂在这座结构上时不再生效。
 *
 * <p><b>类名带 {@code TileEntity}，但它确实是 {@code MTEMultiBlockBase} 的子类——已按字节码确认，可注入。</b>
 * {@code javap} 实测继承链：
 * {@code TileEntityPlanetaryGasSiphon extends MTEEnhancedMultiBlockBase<TileEntityPlanetaryGasSiphon>}
 * （{@code gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase}），而
 * {@code MTEEnhancedMultiBlockBase<T> extends MTEExtendedPowerMultiBlockBase<T> extends MTEMultiBlockBase}。所以本站点
 * <b>不需要</b>协调侧决策：{@link PeStructureWaiver#pe$waived(MTEMultiBlockBase)} 的入参类型成立，与其它十个宿主同一形状。
 * 这个名字是 gtnhintergalactic 的历史包袱（该 mod 的部分多方块控制器仍用 {@code TileEntity*} 命名，例如
 * {@code TileEntitySpaceElevator}），与"它是不是 MTE"无关。</p>
 *
 * <p><b>站点（{@code Temp/w3/gtfull/gtnhintergalactic/tile/multi/TileEntityPlanetaryGasSiphon.java}，行号已复核、未漂）。</b>
 * 两条要求是 {@code checkMachine} 那个单 {@code return} 表达式的一部分（{@code :371-378}）：</p>
 * <ul>
 * <li>{@code :374} {@code && mInputBusses.size() == 1} → 豁免</li>
 * <li>{@code :375} {@code && mOutputHatches.size() == 1} → 豁免</li>
 * </ul>
 *
 * <p><b>不动的部分（用户明令）。</b>{@code :373} 的 {@code mMaintenanceHatches.size() == 1}、{@code :376} 的
 * {@code mEnergyHatches.size() == 1}（能源仓族硬闸）、{@code :377} 的 {@code mInputHatches.isEmpty()} 与 {@code :378} 的
 * {@code mOutputBusses.isEmpty()}（禁止型要求）全部原样保留——后两条是 {@code isEmpty()} 不是 {@code size()}，连 target
 * 都不匹配。</p>
 *
 * <p><b>为什么是这两个 {@code ordinal}。</b>{@code javap -p -c} 实测 {@code TileEntityPlanetaryGasSiphon.checkMachine} 里
 * {@code Ljava/util/ArrayList;size()I} 共四次：{@code :14 mMaintenanceHatches} → {@code :17 size()}（ordinal 0）、
 * {@code :25 mInputBusses} → {@code :28 size()}（ordinal 1）、{@code :36 mOutputHatches} → {@code :39 size()}
 * （ordinal 2）、{@code :47 mEnergyHatches} → {@code :50 size()}（ordinal 3）。后面两次 {@code invokevirtual
 * ArrayList.isEmpty()}（{@code :61}、{@code :71}）是另一个 target。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体是
 * {@code PeStructureWaiver.pe$waived(machine) ? 1 : list.size()}——{@code PeGtOutputSpaceBypassMixin:43-52} 的
 * {@code A || stock()} 短路在"返回 int 而非 boolean"时的等价写法：门卫为假时右边原样调用 {@code size()}（不伪造数据、
 * 不改写列表），为真时右边不求值。豁免值 {@code 1}：两条原文都要求"恰好 1 个"。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，第一行声明 {@code moze_intel.projecte.mixins.ae2}。需由
 * {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = gtnhintergalactic.tile.multi.TileEntityPlanetaryGasSiphon.class, remap = false)
public abstract class PeGtStructureWaiverPlanetaryGasSiphonMixin {

    /** {@code TileEntityPlanetaryGasSiphon.java:374}：输入总线必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveInputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code TileEntityPlanetaryGasSiphon.java:375}：输出仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveOutputHatchCount(ArrayList<?> hatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : hatches.size();
    }
}
