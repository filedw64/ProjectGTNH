package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.VoidProtectionHelper;
import moze_intel.projecte.integration.gt.PeOutputSpaceBypass;

/**
 * 角色 4 / 5 的全局输出豁免的唯一注入点：{@code VoidProtectionHelper.determineParallel()} 里那两个
 * "能不能倒进 ME" 的提问。
 *
 * <p><b>目标与行号。</b>{@code VoidProtectionHelper.java:173}
 * （{@code machine.canDumpItemToME()}，物品那一支）与 {@code :180}（流体那一支）。这两行决定 GT 要不要再算
 * "输出空间够不够"，而它们对 ME 输出总线族一共只答两种结果——所以让本模组答"是"，效果与"这台机器装的是 GT 的 ME
 * 总线"逐字相同：并行数不再被输出空间压小，配方不再卡在"输出空间不足"。</p>
 *
 * <p><b>为什么 redirect 而不是在 {@code getItemOutputSlots}/{@code getFluidOutputSlots}（:283/:192）上动手。</b>
 * 那两条是<b>计算空间</b>的入口，改它们要伪造一张"无限大"的输出槽列表（分配、且要替四个蒸馏塔宿主各假造一遍层映射），
 * 而 GT 自己已经给了"不必算"的开关：上面这两行。改这里等于复用 GT 的既有语义，注入体也只有一行。</p>
 *
 * <p><b>一个 helper 覆盖全部调用者。</b>{@code MTEMultiBlockBase#canOutputAll}（:2564-2574）、
 * {@code ParallelHelper}（:454）与 GT 的装配线/高级装配线都只经过这个 helper，所以并行规划与实际产出前的检查走的是
 * 同一处判断——不存在"规划时豁免了、投递时又卡住"的半边效果。</p>
 *
 * <p><b>零影响。</b>注入体的第一个子句是 {@link PeOutputSpaceBypass#itemSpace} / {@link PeOutputSpaceBypass#fluidSpace}，
 * 它们对没有本模组仓室的机器只付一次类型判断加两次 {@code instanceof}；答 {@code false} 时原方法照旧被调用
 * （{@code ||} 的短路在右边，所以 GT 自己的答案一个字节都没变）。逐侧独立：物品侧豁免不会带动流体侧，反之亦然。</p>
 *
 * <p><b>为什么声明在 {@code moze_intel.projecte.mixins.ae2} 而文件在 {@code mixins/gt}。</b>见
 * {@code PeGtInitMixin} 的类注释：GTNHGradle 只加载 {@code mixins.ProjectE.json} 这一个配置文件，Mixin 按
 * {@code package + name} 拼类名，而那个文件的 {@code package} 是 {@code moze_intel.projecte.mixins.ae2} —— 目录只是
 * 本模组自己的分树习惯。</p>
 */
@Mixin(value = VoidProtectionHelper.class, remap = false)
public abstract class PeGtOutputSpaceBypassMixin {

    /** 物品侧：仓室里有一个开着角色 4 的方块，就当作"这台机器能倒进 ME"，GT 于是跳过物品空间计算。 */
    @Redirect(method = "determineParallel", at = @At(value = "INVOKE",
        target = "Lgregtech/api/interfaces/tileentity/IVoidable;canDumpItemToME()Z"), require = 1)
    private boolean pe$itemSpace(IVoidable machine) {
        return PeOutputSpaceBypass.itemSpace(machine) || machine.canDumpItemToME();
    }

    /** 流体侧：同上，角色 5。两支分开 redirect，逐侧判定不是靠一个联合开关装出来的。 */
    @Redirect(method = "determineParallel", at = @At(value = "INVOKE",
        target = "Lgregtech/api/interfaces/tileentity/IVoidable;canDumpFluidToME()Z"), require = 1)
    private boolean pe$fluidSpace(IVoidable machine) {
        return PeOutputSpaceBypass.fluidSpace(machine) || machine.canDumpFluidToME();
    }
}
