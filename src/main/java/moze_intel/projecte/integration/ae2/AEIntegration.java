package moze_intel.projecte.integration.ae2;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import moze_intel.projecte.api.timewatch.ITimeWatchAccelerator;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Deliberately contains no AE classes: safe to load without either optional mod.
 *
 * <p><b>唯一的例外在最后：{@link AeBusAccelerator}。</b>它是 {@code static} 嵌套类，也就是<b>另一个
 * class 文件</b>（{@code AEIntegration$AeBusAccelerator.class}）。外层类本身仍然一个 {@code appeng.*}
 * 引用都不带——引用 AE2 类型的只有那个嵌套类的<b>方法体</b>，而方法体里的类型在 JVM 里是首次执行才解析的，
 * 所以 AE2 缺席时 {@link #register()} 连 {@code NoClassDefFoundError} 都不会抛（这个分支压根不进）。
 * 这也是它必须在这里而不是 {@code TimeWatch} 里的原因：{@code TimeWatch} 的类初始化无条件执行，
 * 而 {@code AeBusTimeWatchMixinTest.theTimeWatchItemCarriesNoAe2OrAcceleratorReference} 已经把
 * "{@code TimeWatch} 与外层 {@code AEIntegration} 都不许出现 appeng 引用"钉成了构建期规则。</p>
 */
public final class AEIntegration {

    /**
     * 怀表 AE2 总线加速器的 id。{@code TimeWatch} 用它分辨"AE 页这一格是谁认领的"；它是编译期常量
     * （JLS 13.1 内联），所以物品类接触它<b>不会</b>在字节码里留下任何本类或 AE2 的引用。
     */
    public static final String AE_BUS_ACCELERATOR_ID = "projecte:ae_bus";

    private AEIntegration() {}

    public static void register() {
        if (cpw.mods.fml.common.Loader.isModLoaded("appliedenergistics2")) {
            AEContent.register();
            // 怀表的 AE2 输入/输出总线加速器。注册点必须在这里、而不是 TimeWatch 的构造器里：
            // AeBusAccelerator 的方法体写满 appeng.* 类型，AE2 缺席时让它被 TimeWatch 的静态初始化碰一下
            // 就是 NoClassDefFoundError（启动直接崩）。这个分支是"AE2 已在"的唯一保证处。
            moze_intel.projecte.api.timewatch.TimeWatchAcceleratorRegistry.register(new AeBusAccelerator());
        }
    }

    public static boolean bind(net.minecraft.item.ItemStack stack, net.minecraft.entity.player.EntityPlayer player,
            net.minecraft.world.World world, int x, int y, int z, int side) {
        return cpw.mods.fml.common.Loader.isModLoaded("appliedenergistics2")
                && RemoteBinding.use(stack, player, world, x, y, z, side);
    }

    public static boolean fluids() {
        return cpw.mods.fml.common.Loader.isModLoaded("ae2fc");
    }

    /**
     * True when the essentia view can work: Thaumic Energistics puts its gasses on the Forge fluid channel, so it needs
     * AE2FC as well - without the fluid channel there is no essentia to list. TE's own modid is {@code thaumicenergistics}
     * (mcmod.info of 1.7.14-GTNH), lower case, and it must match or the view stays dark forever.
     */
    public static boolean essentia() {
        return cpw.mods.fml.common.Loader.isModLoaded("thaumicenergistics") && fluids();
    }

    // ---------------------------------------------------------------- 按件计费的量尺

    /**
     * "下一次 AE 扣电算在谁的账上"的窗口。
     * <p>
     * 怀表推进总线的那几轮里，{@code doBusWork()} 会按件去扣 AE 网格电，而<b>件数不产生返回值</b>
     * （{@code PartImportBus#importStuff} 只回 boolean、{@code PartExportBus#pushItemIntoTarget} 只回
     * void），所以件数只能从扣电处取。{@code PeTtAeEnergyMeterMixin} 挂在
     * {@code EnergyGridCache.extractAEPower(double, Actionable, PowerMultiplier)} 的头部，
     * 把每一次 {@code MODULATE} 的额度假手给这里——那个额度对物品就是件数
     * （{@code Platform.java:1252} 扣 {@code retrieved}、{@code :1282-1287} 扣 {@code ceilDiv(stored)}）。
     * <p>
     * 为什么用普通静态字段而不是 {@code ThreadLocal}：AE 的网格 tick 与总线搬运都只在服务端主线程上跑，
     * 而窗口的边界是<b>同步</b>的（{@code PeTtAeBusMixin.timewatch$advance} 里 open / 每轮 reset /
     * finally close），跨线程不成立。
     */
    private static boolean aeBusMeterOpen;
    private static double aeBusMeterItems;

    /** 开窗：此后每一次 AE 的 MODULATE 扣电都记在怀表这一轮账上。 */
    public static void aeBusMeterOpen() {
        aeBusMeterOpen = true;
        aeBusMeterItems = 0.0;
    }

    /**
     * 取走并清零本窗口累计的件数（每轮调一次）。窗口没开时返回 0——这条早退让这个钩子对
     * 全服所有其它 AE 扣电（空闲功耗、终端、机器）零影响、零分配。
     */
    public static long aeBusMeterReset() {
        if (!aeBusMeterOpen) return 0L;

        final long items = Math.round(aeBusMeterItems);

        aeBusMeterItems = 0.0;

        return items;
    }

    /** 关窗（{@code finally} 里调，绝不把窗口漏给下一个 tick 或下一条绑定）。 */
    public static void aeBusMeterClose() {
        aeBusMeterOpen = false;
        aeBusMeterItems = 0.0;
    }

    /** 由 {@code PeTtAeEnergyMeterMixin} 调用：一次 {@code MODULATE} 扣电量，对物品就是件数。 */
    public static void aeBusMeterAdd(double items) {
        if (!aeBusMeterOpen || items <= 0.0) return;

        aeBusMeterItems += items;
    }

    /**
     * 怀表的 AE2 输入/输出总线加速器。
     *
     * <p><b>为什么必须有这一层。</b>{@code TimeWatch} 的 GT 加速器只认 {@code BaseMetaTileEntity}
     * （{@code TimeWatch.java:1812-1823}），而 AE 总线不是 MTE——它甚至不是独立方块，而是挂在
     * {@code TileCableBus}（{@code appeng/tile/networking/TileCableBus.java:48}，实现
     * {@code AEMultiTile → IPartHost}）这个多部件宿主上的一个 {@code IPart}。
     * 认不出来就会掉进兜底的"重放 {@code updateEntity}"：总线自己不在 {@code updateEntity} 里搬东西
     * （搬运全在 {@code IGridTickable.tickingRequest → doBusWork()}），于是表现为"绑定成功、什么都没发生"。
     *
     * <p><b>认领与加速。</b>取坐标上的 {@code IPartHost}，遍历七个方向（六个面 + {@code UNKNOWN} 中线）找
     * {@code IPart}，只认被 {@code PeTtAeBusMixin} 加上了
     * {@link TimeWatchPaymentContext.Accelerable} 接口的那一个（= {@code PartImportBus} /
     * {@code PartExportBus}，两者都继承 {@code PartSharedItemBus}），把"多跑几轮"交给它自己那份
     * {@code timewatch$advance}。
     *
     * <p><b>为什么 {@link #getCostPerTick} 返回 0。</b>与 GT 机器加速器同一口径
     * （{@code TimeWatch.java:1779-1783}）：真正的钱在 {@code timewatch$advance} 里按<b>实际搬运件数</b>
     * 从 EU 额度扣（单价常量见 {@code PeTtAeBusMixin.AE_EU_PER_ITEM}）。{@code TimeWatch} 侧再按轮收一次
     * 就是双扣——这里没有"每轮固定价"这种东西，同一个总线一轮可能搬 1 件也可能搬 96 件。
     */
    public static final class AeBusAccelerator implements ITimeWatchAccelerator {

        @Override
        public boolean canAccelerate(World world, int x, int y, int z) {
            return busPart(world, x, y, z) != null;
        }

        @Override
        public long getCostPerTick(World world, int x, int y, int z) {
            return 0L;
        }

        @Override
        public int accelerate(World world, int x, int y, int z, int times) {
            final IPart part = busPart(world, x, y, z);

            if (part == null) return 0;

            return ((TimeWatchPaymentContext.Accelerable) part).timewatch$advance(times);
        }

        @Override
        public String getId() {
            return AE_BUS_ACCELERATOR_ID;
        }

        /**
         * 这一格上的可加速总线零件，没有就 null。
         * <p>
         * {@code ForgeDirection.values()} 是六个面 + {@code UNKNOWN}：总线是装在某个面上的部件，但中线
         * （线缆本体）也走同一个 {@code getPart} 查询。
         */
        private static IPart busPart(World world, int x, int y, int z) {
            if (world == null) return null;

            final TileEntity tile = world.getTileEntity(x, y, z);

            if (!(tile instanceof IPartHost host)) return null;

            for (ForgeDirection side : ForgeDirection.values()) {
                final IPart part = host.getPart(side);

                // Accelerable 只由 PeTtAeBusMixin 加到 PartSharedItemBus 上，所以这一句同时是
                // "是不是输入/输出总线"的判据与"能不能加速"的判据
                if (part instanceof TimeWatchPaymentContext.Accelerable) return part;
            }

            return null;
        }
    }
}
