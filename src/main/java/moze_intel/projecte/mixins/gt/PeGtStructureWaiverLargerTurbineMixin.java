package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.turbines.MTELargerTurbineBase;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 大涡轮（{@code MTELargerTurbineBase} 及其全部子类）的 {@code EXACT} 仓室数量要求：本模组超级仓室挂在这座结构上时不再
 * 生效。
 *
 * <p><b>站点（行号已复核，与 {@code Temp/waiver/sites.md} S2 第 5 行一致）。</b>
 * {@code MTELargerTurbineBase.java:213}：
 * {@code if (mTurbineRotorHatches.size() != 12 || mMaintenanceHatches.size() != 1 || ...)} —— 本类<b>只</b>豁免第一个
 * 析取项 {@code mTurbineRotorHatches.size() != 12}。</p>
 *
 * <p><b>同一条 {@code if} 里其余每一项都不动（用户明令 + 口径）。</b>{@code mMaintenanceHatches.size() != 1}
 * （维护仓，明令不动）、{@code (mDynamoHatches.isEmpty() && mTecTechDynamoHatches.isEmpty())}（动力仓族，明令不动）、
 * {@code requiresMufflers() && mMufflerHatches.size() != 4}（消声仓，明令不动）、{@code mInputBusses.isEmpty()} /
 * {@code mInputHatches.isEmpty()} / {@code requiresOutputHatch() && mOutputHatches.isEmpty()}（禁止型 "must be empty"
 * 的镜像，按口径不动）。这些字段名在本文件里<b>一个都没有出现</b>；本类只 {@code redirect}
 * {@code Ljava/util/ArrayList;size()I} 的 ordinal 0。</p>
 *
 * <p><b>为什么 {@code ordinal = 0} 就是转子仓那一次。</b>{@code javap -p -c} 实测
 * {@code MTELargerTurbineBase.checkMachine} 里 {@code Ljava/util/ArrayList;size()I} 一共出现<b>十次</b>，顺序与偏移为：
 * {@code :37} {@code mTurbineRotorHatches}（<b>ordinal 0</b>，紧跟 {@code getfield :34}）→ {@code :49}
 * {@code mMaintenanceHatches}（1）→ {@code :87} {@code mMufflerHatches}（2）→ 之后 {@code :149/:165/:181/:197/:213/:229/:245}
 * 是 {@code log("Bad Hatches - ...")} 拼接串里的七次。所以 ordinal 0 唯一对应转子仓，而 {@code log} 那七次（同一批字段的
 * 第二次读取）由 ordinal 天然排除——日志里打印的仍是<b>真实</b>转子仓数量。同一条 {@code if} 里另有三次
 * {@code ArrayList.isEmpty()}（{@code mDynamoHatches :60}、{@code mTecTechDynamoHatches :70}、{@code mInputBusses :98} 等），
 * 那是另一个 {@code target}，本类不可能误伤。</p>
 *
 * <p><b>为什么 {@code aTurbineAssemblies.size() < 12} 不动。</b>那是下界（{@code >=}）而不是 {@code EXACT}，按口径
 * {@code >=N} 下界一律不豁免；本类的 {@code target} 与 {@code ordinal} 也只指向 {@code mTurbineRotorHatches} 那一次。</p>
 *
 * <p><b>豁免值为什么是 12。</b>原文是 {@code != 12}，所以门卫为真时返回 {@code 12}：{@code 12 != 12} 为假。改的是对宿主
 * 自己那个列表的<b>计数答案</b>，没有构造任何列表、没有往 {@code mTurbineRotorHatches} 里塞任何对象——这与覆写整个
 * {@code checkMachine}、或伪造 12 个假转子仓是两件不同的事，结构里真正放着的仓室一个都没变。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体第一句是门卫的取反提前返回，未豁免时第二句<b>原样调用宿主的
 * {@code mTurbineRotorHatches.size()}</b>；门卫为真时那次 {@code size()} 连求值都不发生。这是
 * {@code PeGtOutputSpaceBypassMixin.java:43-52} 的 {@code A || stock()} 短路在"返回值是 int"时的等价写法。</p>
 *
 * <p><b>为什么打在抽象基类上而不是每个子类。</b>{@code checkMachine} 声明在 {@code MTELargerTurbineBase}
 * （{@code :209}）里、子类不覆写，所以一个 {@code @Mixin} 覆盖全部涡轮型号；{@code require = 1} 只对这一个目标类计数，
 * 不涉及多目标。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，但第一行声明 {@code moze_intel.projecte.mixins.ae2}——GTNHGradle 只
 * 加载 {@code mixins.ProjectE.json} 一个配置文件，其 {@code package} 是 {@code moze_intel.projecte.mixins.ae2}（同
 * {@code PeGtInitMixin} 的类注释）。本类需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = MTELargerTurbineBase.class, remap = false)
public abstract class PeGtStructureWaiverLargerTurbineMixin {

    /** {@code MTELargerTurbineBase.java:213} 第一项：涡轮转子仓必须恰好 12 个（同一条 if 里其余各项不动）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveTurbineRotorCount(ArrayList<?> hatches) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return hatches.size();
        return 12;
    }
}
