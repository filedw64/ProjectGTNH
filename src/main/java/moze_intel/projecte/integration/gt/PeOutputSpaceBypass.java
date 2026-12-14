package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * 角色 4 与角色 5 的<b>全局输出豁免</b>：这台机器的物品（或流体）输出空间是否视为无限。逐侧独立判定。
 *
 * <p><b>豁免的是什么，不豁免什么。</b>只豁免"输出空间/种类不足"这一条——配方产物的种类数或总量超过输出槽位与仓容量
 * 时，GT 的掉落保护会把并行数压到 0、机器卡停，超出部分还会被丢。开着对应角色的机器上，这一条不再成立：产物全部落进
 * 本模组仓室的缓存并照旧进 ME（{@code MTEHatchProjectEBase#pe$storePartial} 与
 * {@code MTEHatchOutputMEPort} 的缓存本来就无上限，见 {@code pe$unboundedOutput}）。<b>不改</b>
 * {@code IVoidable#protectsExcessItem/Fluid}（那是玩家的设置，属于 GUI 与存档），<b>不改</b>任何结构定义，
 * <b>不碰</b>激光/数据/源质这些专用输出：那三类不是物品也不是流体，它们的"空间不足"走各自的父类逻辑。</p>
 *
 * <p><b>注入点只有一处，而且问的是同一个问题。</b>{@code VoidProtectionHelper.determineParallel()}
 * （{@code VoidProtectionHelper.java:173} 物品、{@code :180} 流体）本来就是 GT 判断"这次能不能跑"的那一处：它对
 * {@code machine.canDumpItemToME()} / {@code canDumpFluidToME()} 的答案决定要不要再算输出空间。ME 输出总线之所以
 * 天生不受掉落保护限制，靠的就是这两个方法——它们也只在这两行被读过（全 GT 树里另外只有 GT++ 的反应堆问过一次）。
 * 注入点因此就是这两处调用：本模组答"是"的效果与"这台机器装的是 GT 的 ME 总线"逐字等价，而且它同时覆盖三种调用者
 * （{@code MTEMultiBlockBase#canOutputAll} :2564-2574、{@code ParallelHelper} :454 的并行规划、
 * {@code MTEAssemblyLine}/{@code MTEAdvAssLine} 的自有检查），因为这些调用者都只经过这一个 helper。</p>
 *
 * <p><b>为什么按输出总线列表认仓室，而不是按流体输出仓列表。</b>角色 4 的方块本身就是一条输出总线
 * （{@code MTEHatchProjectEBase extends MTEHatchOutputBus}），而 {@code HatchRoles.pe$attachUnchecked}
 * （:213-226）把任何注册了 {@code OUTPUT_BUS} 行（角色 4 就是其中一行）的方块写进 {@code mOutputBusses} —— 在
 * <b>每一个</b>宿主上都一样，包括四个把流体输出按层收起来的蒸馏塔宿主。角色 5 的端口（
 * {@code MTEHatchOutputMEPort}）是同一个方块的另一个对象，它落在 {@code mOutputHatches}（平铺宿主）或层列表
 * （蒸馏塔族）里；层列表从外部读不到（{@code PeLayeredOutputHatchAdder} 的类注释就是讲这件事），而它的<b>主人</b>
 * 在每台机器上都读得到。所以两个问题问同一张表，答案取仓室自己的位（{@code pe$roleEnabled}，含
 * {@code gt_hatch.cfg} 的总开关），与所有其它读者一致。</p>
 *
 * <p><b>成本。</b>先做一次类型判断，非多方块直接返回；然后是这台机器自己的输出总线表（通常一到两个元素），每个元素
 * 一次 {@code instanceof} 加一次位与。<b>不扫全表、不查注册表、不分配</b>：没有本模组仓室的机器付的是"一次类型判断
 * 加两次 {@code instanceof}"，与 {@code PeCelestialModules.hotIngotMode} 那一处同价（那里也是先比配方表再扫自己的
 * 输出总线）。</p>
 */
public final class PeOutputSpaceBypass {

    private PeOutputSpaceBypass() {}

    /**
     * 物品侧：这台机器的物品输出空间是否视为无限，即它的仓室里是否有一个开着角色 4 的方块。
     *
     * <p>与流体侧分开问是这一整块功能的边界之一：只开角色 4 的机器流体侧仍然按 GT 的规则算，反过来也一样，
     * 两个答案不会互相带动。</p>
     */
    public static boolean itemSpace(IVoidable machine) {
        return pe$carries(machine, HatchRole.ME_OUTPUT_BUS);
    }

    /** 流体侧：它的仓室里是否有一个开着角色 5 的方块。 */
    public static boolean fluidSpace(IVoidable machine) {
        return pe$carries(machine, HatchRole.ME_OUTPUT_HATCH);
    }

    /** 两个问题共用的那一遍扫描，见类注释的"成本"。 */
    private static boolean pe$carries(IVoidable machine, HatchRole role) {
        if (!(machine instanceof MTEMultiBlockBase)) return false;
        final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
        if (host.mOutputBusses == null) return false;
        for (int i = 0, size = host.mOutputBusses.size(); i < size; i++) {
            final MTEHatchOutputBus bus = host.mOutputBusses.get(i);
            if (bus instanceof MTEHatchProjectEBase && ((MTEHatchProjectEBase) bus).pe$roleEnabled(role)) return true;
        }
        return false;
    }
}
