package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ValidMTEList;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>不再把「不收东西的方块」自己的库存格算成 GregTech 的可用输出空间。</b>
 *
 * <p><b>问题。</b>{@code MTEMultiBlockBase#getItemOutputSlots}（源码 {@code :2664-2696}）遍历
 * {@code mOutputBusses}：非 {@code MTEHatchOutputBusME} 的 bus 按其
 * {@code getBaseMetaTileEntity().getSizeInventory()} 逐格 {@code ret.add(...)}，不问那些格子能不能被填上
 * （字节码 {@code :59} {@code MTEHatch.getBaseMetaTileEntity()} → {@code :71}
 * {@code IInventory.getSizeInventory()} → {@code :83} {@code MTEHatch.getStackInSlot}）。本模组的方块
 * 是 {@code MTEHatchOutputBus} 的子类而不是 GT 自己的 {@code MTEHatchOutputBusME}，所以它永远走这条普通路径，
 * 而它的 {@code storePartial} 只往 AE2 缓存或角色 64 的端口缓存里放东西、从不碰 {@code mInventory}
 * （{@code MTEHatchProjectEBase#pe$storePartial} 的第一道门就是 {@code pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)}，
 * 角色 4 关着时它改走 {@code pe$storePartialIntoWirelessBus}）。
 * 于是本模组的方块贡献的是一串恒为 {@code null} 的幽灵格（哪条角色开着都一样）：{@code calculateMaxItemParallels}
 * （{@code VoidProtectionHelper.java:282-372}）把每个 {@code null} 算作一格空位，并行数与「输出满了没有」
 * 的判定因此建立在不存在的空间上。</p>
 *
 * <p><b>注入点为什么是 {@code validMTEList} 的返回列表，而不是另外两种手法。</b></p>
 * <ol>
 * <li><b>不 {@code @Redirect} {@code getSizeInventory()}（本可以一行答 0）。</b>那个调用的字节码 owner 是
 * {@code net/minecraft/inventory/IInventory}，成员名在运行期是 srg 名（本工程的 refmap 只有 1 条映射，
 * 见 {@code 03-Mixin注册与布局.md} #MIXIN-09），写 MCP 名会 {@code Scanned 0 target(s)}、写 srg 名则不可读且
 * dev/prod 两头都要赌——{@code 05-Mixin注入手法手册.md} #INJECT-10 明令不要在 {@code @At} 里写原生成员名。
 * 更关键的是它的 handler 只拿得到 {@code IInventory}（方块的真实 {@code IGregTechTileEntity}），
 * 拿不到那个 {@code MTEHatch} 对象，也就无法用 {@code instanceof MTEHatchProjectEBase} 圈定作用域。</li>
 * <li><b>不 {@code @Redirect} {@code MTEHatch.getBaseMetaTileEntity()} 去换一张空库存表。</b>这个目标名是纯
 * GT 名（安全），但它要返回 {@code IGregTechTileEntity}——一个上百个方法的接口，为了骗过一次
 * {@code getSizeInventory()} 就得伪造或代理一个 tile，注入体从一行变成一整个假对象，代价与恢复路径都不成比例
 * （#INJECT-09：拦「不必算」，不要伪造数据）。</li>
 * <li><b>选这里。</b>{@code validMTEList(mOutputBusses)} 是该方法里唯一一处取 bus 集合的调用，由 GT 自己的
 * {@code GTUtility} 持有（非混淆命名），{@code require = 1} 能把它钉死；handler 拿到的正是
 * {@code Collection<MTEHatch>}，可以逐个用 {@code instanceof} 判定，返回的列表交给 GT 原封不动地遍历——
 * 循环体、锁定格的假栈、{@code MTEHatchOutputBusME} 那条无限分支全都还是 GT 的代码（本工程 {@code @Overwrite}
 * = 0 的同一条纪律）。</li>
 * </ol>
 *
 * <p><b>判定口径。</b>只有一条：{@code instanceof MTEHatchProjectEBase}（类字面量，无类名字符串、无包名前缀）。
 * 本模组方块的自身库存<b>永远是</b>幽灵格，理由不是「哪条角色开着」，而是<b>容量根本不在方块自己的库存里</b>：
 * 方块那 16 格（{@code PE_SLOTS}）是 GT 父类 {@code MTEHatchOutputBus} 留下的形状，没有任何写入路径。
 * 角色 4 把物品收进 AE 缓存（无上限）；角色 64 转交给 {@code MTEHatchWirelessSendPort} 的 121 格
 * （{@code MTEHatchProjectEBase#pe$storePartialIntoWirelessBus}）；角色 65/66 在各自的罐里。三条路都不碰
 * {@code mInventory}，所以「角色开着」从来不能成为把这 16 格计入的理由：那 16 格在任何配置下都是永久的 {@code null}。
 * 三类方块的结果：</p>
 * <ul>
 * <li>别的模组 / GT 自己的 bus：{@code instanceof} 答 false，一个字节都不动，返回的仍是
 * {@code GTUtility.validMTEList(原集合)}（同一个对象、同样的裁剪语义）。</li>
 * <li>{@code MTEHatchWirelessSendPort}（角色 64 的端口）：{@code extends MTEHatchOutputBus}，<b>不是</b>
 * {@code MTEHatchProjectEBase}，所以同样答 false、<b>照常计入</b>——它的 121 格是真实容量，不是幽灵格。GT 读一个
 * hatch 的槽位走的是它的 base tile（{@code getSizeInventory()} / {@code getStackInSlot(i)}），而这个端口的 base tile
 * 是 {@code MTEHatchProjectEBase#pe$tileView} 造的视图，把 {@code IInventory} 那一面路由到端口本身，
 * 所以被计入的是 121 格，不是宿主方块的那 16 格。</li>
 * <li>本模组的方块：被移出这一次遍历。{@code calculateMaxItemParallels}
 * （{@code VoidProtectionHelper.java:282-372}）把每个 {@code null} 算作一格空位，于是这 16 格凭空变成 16 格空位：
 * 角色 64 开着时 GT 会恒定多算约 16×64 件余量，缓存真满时会多放并行、边界上可能丢物品。</li>
 * </ul>
 *
 * <p><b>代价。</b>总开关关掉时是一次静态字段读；开着但没有这类方块时是一次 {@code instanceof} 遍历
 * （{@code mOutputBusses} 通常个位数），两者都不分配。只有真的存在幽灵方块时才建一份过滤后的列表，并交给
 * {@code ValidMTEList}。一份副本意味着这一次遍历里 {@code ValidMTEList} 的迭代器裁剪发生在副本上、
 * 不发生在 {@code mOutputBusses} 上——那只影响「顺手删掉失效 hatch」这个副作用，而 {@code validMTEList} 在
 * GT 里还有很多别的调用点，失效 hatch 照样会被删，且这条路径只在幽灵方块存在时才走。异常一律吞掉并交回
 * GT 的原答案（{@link PEDiagnostics}），因为这里的失败不该让任何一台机器的配方检查跟着失败。</p>
 *
 * <p><b>加载。</b>目标是 GT5U 自带的 {@code MTEMultiBlockBase}，整合包里恒在，门卫走
 * {@code AEMixinPlugin.shouldApplyMixin} 的兜底（{@code getResource(target + ".class")}）——GT 缺席时那个资源
 * 不存在，这条 mixin 连类都不会被定义，本文件里的 gregtech 类型也就不会被解析。</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtPhantomOutputSlotMixin {

    /**
     * 把「不收东西的本模组方块」从这次输出空间遍历里拿掉。GT 的循环体一个字都没改：拿到的仍是它要的那个
     * {@code Iterable<MTEHatch>}，只是少了几个不可能被填上的方块。
     */
    @Redirect(method = "getItemOutputSlots([Lnet/minecraft/item/ItemStack;)Ljava/util/List;",
        at = @At(value = "INVOKE",
            target = "Lgregtech/api/util/GTUtility;validMTEList(Ljava/util/Collection;)Lgregtech/api/util/ValidMTEList;"),
        require = 1)
    private static ValidMTEList<Collection<MTEHatch>, MTEHatch> pe$dropPhantomOutputBuses(Collection<MTEHatch> buses) {
        try {
            if (!GTHatchConfig.enabled()) return GTUtility.validMTEList(buses);
            if (!pe$hasPhantom(buses)) return GTUtility.validMTEList(buses);
            final List<MTEHatch> kept = new ArrayList<>(buses.size());
            for (MTEHatch bus : buses) {
                if (!pe$phantom(bus)) kept.add(bus);
            }
            return new ValidMTEList<Collection<MTEHatch>, MTEHatch>(kept);
        } catch (Throwable t) {
            // 注入体出错时 GT 的答案一个字节不变，与没有这条 mixin 相同；痕迹留在 PEDiagnostics。
            PEDiagnostics.note("getItemOutputSlots.validMTEList", t);
            return GTUtility.validMTEList(buses);
        }
    }

    /** 先只问「有没有」，让没有幽灵方块的那条路一次分配都不做。 */
    @Unique
    private static boolean pe$hasPhantom(Collection<MTEHatch> buses) {
        for (MTEHatch bus : buses) {
            if (pe$phantom(bus)) return true;
        }
        return false;
    }

    /**
     * 这个 bus 的库存格是不是永远填不上的幽灵格：本模组方块的自身库存恒是幽灵格，判据只看类型。
     */
    @Unique
    private static boolean pe$phantom(MTEHatch bus) {
        if (!(bus instanceof MTEHatchProjectEBase)) return false;
        final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) bus;
        // 只有两条物品输出角色都没开时才排除。这不是「精确记账」，是一个有意的偏向：
        //  · 排掉一个其实还能收东西的方块（角色 4 = 无上限 AE 缓存）会让 getItemOutputSlots 变空，GT 立刻判 isItemFull、配方不启动；
        //    红物质仓 / 天界仓的 ME 输出正是靠这 16 格兜底（角色 4 没有自己的端口，方块本身就是那条 ME 总线）。
        //  · 保留它则最多多算 16 格（约 1024 件）余量，只在 121 格缓存真的填满那一刻才可能让 GT 多放并行，
        //    而那时未绑定缓存的产物本来就要玩家手动取。
        // 两个方向都有代价，这里选「机器能跑」那一侧。
        return !(hatch.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)
            || hatch.pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS));
    }
}
