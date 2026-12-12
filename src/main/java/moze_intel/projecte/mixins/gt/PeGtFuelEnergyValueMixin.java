package moze_intel.projecte.mixins.ae2;

import gregtech.api.metatileentity.BaseMetaTileEntity;
import ic2.api.info.IEnergyValueProvider;
import moze_intel.projecte.api.ProjectEAPI;
import moze_intel.projecte.api.proxy.IEMCProxy;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 让本模组三种燃料在 GT5u 单方块电力机器的电力槽里换电：1 EMC = 12.5 EU。
 *
 * <p><b>为什么注入这里。</b>GT 的电放循环只有一处，
 * {@code BaseMetaTileEntity.updateEntityProfiled()}（反编译源码 {@code BaseMetaTileEntity.java:491-518}）里
 * 那一段：先 {@code dischargeItem(stack)}（只认 {@code IElectricItem}），再问三次
 * {@code ic2.api.info.Info.itemEnergy.getEnergyValue(stack)}，
 * 值 {@code > 0} 且 {@code getStoredEU()+v < getEUCapacity()} 时 {@code increaseStoredEnergyUnits((long)v,false)}
 * 并把 {@code stackSize} 减 1（每 tick 吃一个）。电力槽就是 {@code MTEBasicMachine} 的槽 1
 * （{@code MTEBasicMachine.java:378} {@code dechargerSlotStartIndex(){return 1;}}，{@code :388} 的 count 由 mDecharge 控制）。
 * 那三次调用是整类里 {@code getEnergyValue} 的全部出现处，{@code javap -p -c} 三次都落在
 * {@code updateEntityProfiled} 内、目标都是
 * {@code InterfaceMethod ic2/api/info/IEnergyValueProvider.getEnergyValue:(Lnet/minecraft/item/ItemStack;)D}。</p>
 *
 * <p><b>为什么是 {@code @Redirect} 而不是改 provider。</b>用户明确否决改 IC2 的类；换 {@code Info.itemEnergy}
 * 那张表等于替全服改红石的值。这里只拦这三次调用：本模组的燃料返回自己的数，<b>其余一切物品原样委托给原
 * provider</b>（{@code provider.getEnergyValue(stack)}），所以红石仍然是他自己的 800 EU，行为一个字节没变。</p>
 *
 * <p><b>为什么不会和 {@code dischargeItem} 双计。</b>{@code dischargeItem}
 * （{@code BaseMetaTileEntity.java:232-241}）只调 {@code GTModHandler.dischargeElectricItem}，而它的第一层判断是
 * {@code isElectricItem(aStack)}＝{@code aStack.getItem() instanceof IElectricItem}（{@code GTModHandler.java:1950-1952}）；
 * {@code AlchemicalFuel} 只继承 {@code ItemPE}，不是 {@code IElectricItem}，所以那里恒返回 0
 * （{@code GTModHandler.java:1779}），{@code increaseStoredEnergyUnits(0,true)} 不改变任何东西——一格电量只会由
 * 下面这一条路径进来。</p>
 *
 * <p><b>判定为什么不看 meta。</b>三种燃料是同一个 item 的 meta 0/1/2（{@code AlchemicalFuel.java:16}），
 * 而换电率对所有 meta 一致，所以只需要 item 身份：{@code stack.getItem() == ObjHandler.fuels}。EMC 不写死，
 * 每次取 {@code ProjectEAPI.getEMCProxy().getValue(stack)}（{@code IEMCProxy.java:85}）——本工程 EMC 每次启动重算，
 * 缓存下来就是错的。取不到、为 0、或代理还没建好（{@code ProjectEAPI.getEMCProxy()} 在实现类缺失时返回 null，
 * {@code ProjectEAPI.java:22-38}）时一律答 0，落回 GT 原逻辑，绝不抛异常。</p>
 *
 * <p><b>门卫。</b>目标类是 GT5U 自带的 {@code BaseMetaTileEntity}，永远在场，所以不写具名分支，走
 * {@code AEMixinPlugin.shouldApplyMixin} 的兜底 {@code getResource(...)} 查法（GT 侧其余 mixin 都是这条路）：
 * GT 缺席时这条 mixin 连类都不会被定义，不会出现 {@code NoClassDefFoundError}。</p>
 */
@Mixin(value = BaseMetaTileEntity.class, remap = false)
public abstract class PeGtFuelEnergyValueMixin {

    /** 用户定的换电率：1 EMC = 12.5 EU。常量值，javac 会把它折叠进注入体。 */
    private static final double PE$EU_PER_EMC = 12.5D;

    /**
     * 那三次 {@code getEnergyValue} 的全替换点。{@code require = 3, allow = 3} 把「GT 恰好问三次」钉住：
     * 上游多一次或少一次都变成启动期大声失败（{@link org.spongepowered.asm.mixin.injection.Redirect} 的匹配数
     * 语义，写法照 {@code ExactPlatformMixin.java:15-20} 的 {@code require = 2, allow = 2}），而不是静默少烧一格。
     *
     * @param provider 目标字节码里 {@code Info.itemEnergy} 的静态类型（{@code javap} 常量池 #742）
     * @param stack 电力槽里的那一叠（实例调用的接收者在前，参数在后）
     * @return 燃料的 EU 值；其它一切物品是原 provider 的原话
     */
    @Redirect(method = "updateEntityProfiled()V",
        at = @At(value = "INVOKE",
            target = "Lic2/api/info/IEnergyValueProvider;getEnergyValue(Lnet/minecraft/item/ItemStack;)D"),
        require = 3, allow = 3)
    private double pe$fuelEnergyValue(IEnergyValueProvider provider, ItemStack stack) {
        if (stack != null && stack.getItem() == ObjHandler.fuels) {
            final double emc = pe$emcValue(stack);
            if (emc > 0.0D) return emc * PE$EU_PER_EMC;
        }
        // 原 provider 说什么就是什么：红石 800 EU、没有能量的物品 0，一个都不改。
        return provider == null ? 0.0D : provider.getEnergyValue(stack);
    }

    /** 运行时取 EMC：EMC 每次启动重算，所以这里不缓存；任何取不到的情形都答 0。 */
    private static double pe$emcValue(ItemStack stack) {
        try {
            final IEMCProxy proxy = ProjectEAPI.getEMCProxy();
            return proxy == null ? 0.0D : proxy.getValue(stack);
        } catch (Throwable ignored) {
            return 0.0D;
        }
    }
}
