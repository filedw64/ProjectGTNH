package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTEIsaMill;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 艾萨研磨机（{@code MTEIsaMill}）的 {@code EXACT} 仓室数量要求：本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（行号已复核，与 {@code Temp/waiver/sites.md} S2 第 2 行一致）。</b>要求不在 {@code checkMachine} 里，而在
 * 宿主自己覆写的 {@code checkHatch()}（{@code MTEIsaMill.java:158-161}）：
 * {@code return super.checkHatch() && mMillingBallBuses.size() == 1;}。{@code checkMachine}
 * （{@code :151-156}）只算机壳数并调 {@code checkHatch()}，所以注入必须打在 {@code checkHatch} 上——打在
 * {@code checkMachine} 上会找不到那一次 {@code size()}（该方法里一个都没有）。</p>
 *
 * <p><b>为什么 {@code ordinal = 0} 而不是省略。</b>{@code javap -p -c} 实测 {@code MTEIsaMill.checkHatch()Z} 里
 * {@code Ljava/util/ArrayList;size()I} 只出现<b>一次</b>（偏移 {@code :11}，紧跟
 * {@code getfield mMillingBallBuses:Ljava/util/ArrayList;} 的 {@code :8}）。写 {@code ordinal = 0} 是为了把"第一处、
 * 也是唯一一处"这件事钉在源码里：{@code require = 1} 保的是"至少命中一次"，{@code ordinal} 保的是"命中的是这一处"，
 * 将来 {@code super.checkHatch()} 那条链上若多出一次同名调用，两者一起才会报出来。</p>
 *
 * <p><b>豁免值为什么是 1。</b>原文是 {@code == 1}，所以门卫为真时返回 {@code 1}：{@code 1 == 1} 为真。改的是对宿主自己
 * 那个列表的<b>计数答案</b>，没有构造任何列表、没有往 {@code mMillingBallBuses} 里塞任何对象。
 * {@code super.checkHatch()} 那一半（维护仓等）照旧由 GT 判，本类一个字都不改。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>注入体第一句是门卫的取反提前返回，未豁免时第二句<b>原样调用宿主的
 * {@code mMillingBallBuses.size()}</b>；门卫为真时那次 {@code size()} 连求值都不发生。这是
 * {@code PeGtOutputSpaceBypassMixin.java:43-52} 的 {@code A || stock()} 短路在"返回值是 int"时的等价写法。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，但第一行声明 {@code moze_intel.projecte.mixins.ae2}——GTNHGradle 只
 * 加载 {@code mixins.ProjectE.json} 一个配置文件，其 {@code package} 是 {@code moze_intel.projecte.mixins.ae2}（同
 * {@code PeGtInitMixin} 的类注释）。本类需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = MTEIsaMill.class, remap = false)
public abstract class PeGtStructureWaiverIsaMillMixin {

    /** {@code MTEIsaMill.java:160}：研磨球总线必须恰好 1 个。 */
    @Redirect(method = "checkHatch()Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveMillingBallBusCount(ArrayList<?> buses) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return buses.size();
        return 1;
    }
}
