package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 天神锻炉（{@code MTEForgeOfGods}）的 {@code EXACT} 仓室数量要求，在本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（{@code Temp/w3/gtfull/tectech/thing/metaTileEntity/multi/godforge/MTEForgeOfGods.java}，行号已复核，与
 * {@code Temp/waiver/sites.md} 的 S3 表一致、未漂）。</b>三条要求全部写在 {@code checkMachine_EM} 里：</p>
 * <ul>
 * <li>{@code :410} {@code if (mInputBusses.size() != 1) return false;} → 豁免</li>
 * <li>{@code :416} {@code if (mOutputBusses.size() != 1) return false;} → 豁免</li>
 * <li>{@code :436} {@code if (mInputHatches.size() != 1) return false;} → 豁免</li>
 * </ul>
 *
 * <p><b>不动的部分（用户明令）。</b>{@code :424-433} 的「Make sure there are no energy hatches」块是对
 * {@code mEnergyHatches} / {@code mExoticEnergyHatches} 的 {@code isEmpty()} 判断——禁止型要求，不是数量要求，本类
 * 一个字都不碰（本类只 redirect {@code ArrayList.size()}，连 {@code isEmpty()} 都没在 target 里出现）。
 * {@code :421} 的 {@code instanceof MTEHatchOutputBusME} 是"这一格必须是 ME 输出总线"的类型要求，同样不动。</p>
 *
 * <p><b>为什么是这三个 {@code ordinal}。</b>{@code javap -p -c} 实测：{@code MTEForgeOfGods.checkMachine_EM} 里
 * {@code Ljava/util/ArrayList;size()I} 一共出现三次，顺序为 {@code :91 getfield mInputBusses} → {@code :94 size()}
 * （ordinal 0）、{@code :104 getfield mOutputBusses} → {@code :107 size()}（ordinal 1）、{@code :158 getfield
 * mInputHatches} → {@code :162 size()}（ordinal 2）。{@code mOutputBusses} 在 {@code :117} 还有第二次 {@code getfield}，
 * 但那里调的是 {@code ArrayList.get(I)} 不是 {@code size()}，所以不进 ordinal 计数。{@code mExoticEnergyHatches} 的静态
 * 类型是 {@code java/util/List}，它走 {@code invokeinterface java/util/List.isEmpty()Z}，与 {@code ArrayList.size()}
 * 是两个不同的 target，天然不可能被误伤。</p>
 *
 * <p><b>豁免值为什么是 1。</b>三条原文都是"必须恰好 1 个"，所以门卫为真时给出 {@code 1}：{@code 1 != 1} 为假 →
 * 不再 {@code return false}。给出任何别的值都会让兜底条件另有一半不成立。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>每个注入体都是
 * {@code PeStructureWaiver.pe$waived(machine) ? <豁免值> : list.size()}：三元的第一支就是
 * {@code PeGtOutputSpaceBypassMixin:43-52} 那个 {@code A || stock()} 短路在"返回值是 int 而不是 boolean"时的等价写法——
 * 门卫为假时右边<b>原样调用宿主/GT 的 {@code size()}</b>，没有中间量、没有改写列表（不伪造数据）；门卫为真时右边连求值
 * 都不发生。门卫为假覆盖三种情况：结构上没挂本模组仓室（{@link PeStructureWaiver#pe$waived} 的弱表里没有这台控制器）、
 * 配置开关关掉、{@code machine == null}。</p>
 *
 * <p><b>为什么单独一个文件而不是塞进 {@code PeGtCelestialParentMixin}。</b>那个类是多目标的
 * （{@code @Mixin(value = { MTEForgeOfGods.class, TileEntitySpaceElevator.class })}），而 {@code require = 1} 是<b>逐目标
 * 类</b>计数的：空间电梯的 {@code checkMachine_EM} 里没有这三个 {@code ArrayList.size()}，注入点找不到就会让整个 mixin
 * 在电梯上抛错。所以本类只声明一个目标类，{@code require = 1} 才只对本宿主生效。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，但第一行声明 {@code moze_intel.projecte.mixins.ae2}——GTNHGradle 只
 * 加载 {@code mixins.ProjectE.json} 一个配置文件，其 {@code package} 是 {@code moze_intel.projecte.mixins.ae2}，目录只是
 * 本模组自己的分树习惯（同 {@code PeGtInitMixin} 的类注释）。本类需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods.class, remap = false)
public abstract class PeGtStructureWaiverForgeOfGodsMixin {

    /** {@code MTEForgeOfGods.java:410}：输入总线必须恰好 1 个。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveInputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTEForgeOfGods.java:416}：ME 输出总线必须恰好 1 个（{@code :421} 的类型要求不动）。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveOutputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTEForgeOfGods.java:436}：输入仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveInputHatchCount(ArrayList<?> hatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : hatches.size();
    }
}
