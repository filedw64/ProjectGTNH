package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * W57 · 把 {@code CraftingCPUCluster$TaskProgress.value} 变成一个带编译期/应用期校验的访问面。
 *
 * <p>目标类：AE2 rv3-beta-695 {@code me/cluster/implementations/CraftingCPUCluster.java:1799-1802}
 * <pre>
 *     private static class TaskProgress {
 *         private long value;
 *     }
 * </pre>
 * 它是私有静态内部类，源码里写不出类型名，所以用 {@code @Mixin(targets = "...")} 的字符串形式——按 Mixin 的约定，
 * targets 形式只按名字找类，不要求编译期可见（{@code remap = false}：AE2 不在 srg 映射里，名字就是运行期名字）。
 * 同项目里science 在完全相同的目标类上用的就是这个写法：science
 * mixins/late/AppliedEnergistics/MixinCraftingCPUCluster.java:344-352。
 *
 * <p>为什么值得多一个 mixin：W54 用 {@code getDeclaredField("value")} 的反射读它，失败时静默降级成"每次 f=1"，
 * 于是折叠整体失效而没有任何痕迹（实机表现：578 次/tick、永远做不完）。{@code @Accessor} 的字段名与字段类型在
 * <b>mixin 应用期</b>（启动时）校验：AE2 一旦改名/改类型，得到的是 {@code InvalidAccessorException} 的硬失败，
 * 而不是运行期一句"读不到，算了"。
 *
 * <p>读它的人：{@code CraftingClusterMixin.pe$selectTask}（:762 拿到本任务剩余配方数 → 折叠数 f 的上界）与
 * {@code pe$consumeTask}（:922 处 {@code craftingEntry.getValue().value--} 前面那次 getValue，把 -1 换成 -(f-1)）。
 * 调用方一律走 {@code instanceof} + try/catch，且失败只降级 + 报一次日志，见 CraftingClusterMixin.pe$progress。
 *
 * <p>放在 {@code mixins.ae2} 下是因为它本身是 mixin（该包只允许 @Mixin 顶层类型）；供普通代码使用的接口不在这里。
 */
@Mixin(targets = "appeng.me.cluster.implementations.CraftingCPUCluster$TaskProgress", remap = false)
public interface TaskProgressAccessorMixin {
    /** 该任务表项还剩几条配方。 */
    @Accessor("value")
    long getValue();

    /** 直接改写剩余配方数（:922 的折叠记账用它一次扣掉 f-1）。 */
    @Accessor("value")
    void setValue(long value);
}
