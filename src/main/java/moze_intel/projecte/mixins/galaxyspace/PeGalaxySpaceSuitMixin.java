package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraft.item.Item;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * <b>把宝石套装四件塞进 GalaxySpace 的"合法宇航服"白名单——软依赖写法。</b>
 *
 * <p><b>本文件不 import GalaxySpace 的任何一个类。</b>目标是字符串（{@link Mixin#targets()}），字段按名字
 * {@code @Shadow}，方法按简单名注入（{@code remap = false}，目标是模组自有方法、不受 SRG 影响）。所以编译期
 * 不需要 GalaxySpace 在场，运行期它不在时 {@code AEMixinPlugin} 会把这条 mixin 整个跳过，常量池里也不会有任何
 * {@code galaxyspace.*} 类型引用。</p>
 *
 * <h2>为什么白名单就是全部</h2>
 * {@code GSSpaceSuitHandler} 在 GalaxySpace 一侧同时管两件事，而两件事共用同一份数据：
 * <ul>
 *   <li><b>显示</b>：{@code onItemTooltip(ItemTooltipEvent)} 遍历这四个列表，命中就往 tooltip 追加
 *       {@code LIGHT_PURPLE + GCCoreUtil.translate("tooltip.spacesuit")}（英文原文 "Provides SpaceSuit capability."）。</li>
 *   <li><b>生效</b>：{@code GSEventHandler.onEntityUpdate(LivingUpdateEvent)} 在实现 {@code IHostileBody} 的
 *       GS 行星上逐个问 {@code isValidHelmet/isValidChestPlate/isValidLeggings/isValidBoots}，缺一件就 +1，
 *       再按 {@code AtmosphericPressure()} 上失明/反胃等 debuff。</li>
 * </ul>
 * 两个 {@code isValid*} 都很直白：堆栈为 null 答 false；带 {@code ForceValidSpaceSuit} 这个 NBT 标志直接答 true；
 * 否则拿 {@code stack.getItem()} 与列表里的 {@code Item} 做同一性比较。所以把四件 {@code add} 进去，显示和判定
 * 同时到位，不需要再碰 GS 的其它任何地方——这份列表就是它的全部接口（没有公开注册方法，四个字段是
 * {@code public static List<Item>}，本身就是留给外部改的）。
 *
 * <h2>时机</h2>
 * {@code registerValidSpaceSuits()} 由 {@code galaxyspace.GalaxySpace#init(FMLInitializationEvent)} 调用；FML 里
 * 所有模组的 {@code preInit} 都跑在任何一个 {@code init} 之前，而宝石四件是 {@code ObjHandler} 的静态字段、在
 * {@code ObjHandler.register()} 之前的类初始化里就建好了（ProjectE 的 preInit）。所以 {@code @At("TAIL")} 注入时
 * {@code ObjHandler.gemHelmet} 等一定非 null，不存在"塞进去的是 null"的窗口。
 *
 * <p><b>不去碰 GC 的氧气系统。</b>GalaxySpace 这一套只管 GS 自己的 {@code IHostileBody} 行星；Galacticraft 本体的
 * 月球/火星/空间站走的是 {@code GCPlayerHandler.checkOxygen}，那条路由
 * {@code integration.galacticraft.PeSpaceSuitHandler} 取消窒息事件来覆盖。两边管的是不同维度，互不重复也互不覆盖。</p>
 *
 * <p><b>配置。</b>{@code gemArmorSpacesuit} 为 false 时四件都不进白名单：GS 那边的 tooltip 行与气压判定就都不认它，
 * 和"没有这项能力"保持一致。配置在 ProjectE 的 preInit 里读过，本注入跑在上面的 {@code init}，读到的一定是最终值。</p>
 */
@Pseudo
@Mixin(targets = "galaxyspace.core.handler.GSSpaceSuitHandler", remap = false)
public abstract class PeGalaxySpaceSuitMixin {

    /** 头盔白名单，GS 原字段 {@code public static List<Item> validSpaceSuitHelmets}。 */
    @Shadow
    public static List<Item> validSpaceSuitHelmets;

    /** 胸甲白名单，GS 原字段 {@code public static List<Item> validSpaceSuitChestPlates}。 */
    @Shadow
    public static List<Item> validSpaceSuitChestPlates;

    /** 护腿白名单，GS 原字段 {@code public static List<Item> validSpaceSuitLeggings}。 */
    @Shadow
    public static List<Item> validSpaceSuitLeggings;

    /** 靴子白名单，GS 原字段 {@code public static List<Item> validSpaceSuitBoots}。 */
    @Shadow
    public static List<Item> validSpaceSuitBoots;

    /**
     * 在 GS 自己那份白名单装完之后追加宝石四件。
     *
     * <p>{@code require = 1}：注入点必须找得到。找不到就让 Mixin 在启动期报出来，而不是安静地少注册四件、
     * 等到玩家在 GS 行星上莫名掉血才发现。
     */
    @Inject(method = "registerValidSpaceSuits", at = @At("TAIL"), require = 1)
    private static void pe$addGemArmor(CallbackInfo ci) {
        if (!ProjectEConfig.gemArmorSpacesuit) return;

        pe$add(validSpaceSuitHelmets, ObjHandler.gemHelmet);
        pe$add(validSpaceSuitChestPlates, ObjHandler.gemChest);
        pe$add(validSpaceSuitLeggings, ObjHandler.gemLegs);
        pe$add(validSpaceSuitBoots, ObjHandler.gemFeet);
    }

    /**
     * 顺手做去重：{@code registerValidSpaceSuits()} 在 GS 里只被 {@code init} 调一次，但重复条目会让判定做无用的
     * 多轮比较；真正会重入的是别人的附属也在同一个点上追加，或本工程的反射兜底
     * （{@code integration.galaxyspace.PeGalaxySpaceSuitWhitelist}）已经先填过一遍。
     *
     * <p>只有真正坏了才出声：列表为 null 是 GS 改了初始化顺序，物品为 null 是本模组的注册顺序被打乱——两种都属于
     * "该修代码"，不该像正常路径那样每局刷一行。
     */
    private static void pe$add(List<Item> list, Item item) {
        if (list == null) {
            PELogger.logWarn("[GemArmor] GalaxySpace 宇航服白名单字段为 null，这一件没能加进去");
            return;
        }
        if (item == null) {
            PELogger.logWarn("[GemArmor] 宝石护甲物品尚未创建，无法加入 GalaxySpace 白名单");
            return;
        }
        if (!list.contains(item)) list.add(item);
    }
}
