package moze_intel.projecte.mixins.ae2;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Uses resources rather than loading AE classes during coremod discovery. */
public final class AEMixinPlugin implements IMixinConfigPlugin {

    /** W65 宿主一：GT 的 ME 样板输入仓（36 样板 + 9 个全局手动槽）。 */
    private static final String PE$GT_CRAFTING_INPUT = "gregtech.common.tileentities.machines.MTEHatchCraftingInputME";
    /** W65 宿主二：SNL 的超级样板输入仓（360 样板 + 每样板 9 个手动槽）；不是本工程的依赖，只能按名字找。 */
    private static final String PE$SNL_CRAFTING_INPUT =
            "com.science.gtnl.common.machine.hatch.SuperCraftingInputHatchME";
    private static final String PE$SNL_PATTERN_SLOT = PE$SNL_CRAFTING_INPUT + "$PatternSlot";
    /** 魔导透镜的宿主类：扫完物品之后要往下展开磁盘内容（{@code PeThaumometerDiskMixin}）。 */
    private static final String PE$THAUMOMETER = "thaumcraft.common.items.relics.ItemThaumometer";
    /** 扫描包回到服务端后的处理类：这里才是源质知识落库的地方（{@code PeScannedToServerDiskMixin}）。 */
    private static final String PE$SCANNED_TO_SERVER =
            "thaumcraft.common.lib.network.playerdata.PacketScannedToServer";
    /** 神秘时代的节点方块实体：饕餮节点吃方块的那一处在这里（{@code PeNodeAnchorHungryMixin}）。 */
    private static final String PE$TILE_NODE = "thaumcraft.common.tiles.TileNode";
    /** 神秘时代的 mod id，与本工程 {@code Integration.thaumcraft} 用的同一个。 */
    private static final String PE$THAUMOMETER_MOD = "Thaumcraft";
    /** 第二台培养缸宿主所在的模组；modid 取自该 jar 的 {@code mcmod.info}（大小写照此）。 */
    private static final String PE$TST_MOD = "TwistSpaceTechnology";
    /** TwistSpaceTechnology 的 {@code TST_BiosphereIII}：仓室 61/62 的第二台宿主（{@code PeGtBioVatTstMixin}）。 */
    private static final String PE$TST_BIOSPHERE = "com.Nxer.TwistSpaceTechnology.common.machine.TST_BiosphereIII";
    /** GT5U 的防化服接口：{@code PeGemArmorHazmatMixin} 把它混合进宝石套装基类，GT 缺席时基类一个 gregtech 引用都不该有。 */
    private static final String PE$GT_HAZARD_IFACE = "gregtech.api.hazards.IHazardProtector";
    /** GT5U 的 mod id，与本工程 {@code Integration.gregtech} 用的同一个。 */
    private static final String PE$GT_MOD = "gregtech";
    /**
     * GT5U 的矿石方块实体：{@code mMetaData} / {@code shouldSilkTouch} 都声明在这里，
     * 也是矿石掉落真正算数的那一段（{@code getDrops}）。贫瘠矿折回普通矿与 4~16 倍都挂在这个类上，
     * 门槛取"这条类在不在"而不是某个方法——方法名由 GT 版本决定，类在不在由装配决定。
     */
    private static final String PE$GT_TILE_ORES = "gregtech.common.blocks.TileEntityOres";

    public void onLoad(String pkg) {}
    public String getRefMapperConfig() { return null; }
    public boolean shouldApplyMixin(String target, String mixin) {
        if (pe$isMixin(mixin, "PeGtNativeInterfaceTerminalMixin")) {
            // Coremod discovery can precede FML's populated mod list. Check both runtime class resources.
            return pe$classPresent("gregtech.api.interfaces.tileentity.IGregTechTileEntity") && pe$classPresent(target);
        }
        // 原版目标不能按这个查法决定：它假设编译期的类名与运行期的 class 文件名一致，而 InventoryCraftingMixin
        // 只加一个字段和一个接口、没有注入点，无条件放行是安全的——真合不上时 CraftingClusterMixin.pe$push 用
        // instanceof 兜住，折叠退回不折叠（N 走机器侧 setAssemblerSize 那条通道）。
        // 与兜底**不同**：目标为原版类，兜底在生产环境恒 false（原版类在运行期不叫这个名字）——激活后恒 true，即首次真正装上。
        if (pe$isMixin(mixin, "GemCruiseTravelMixin") || pe$isMixin(mixin, "GemCruiseTeleportMixin")
                || pe$isMixin(mixin, "GemCruiseClientReportMixin") || pe$isMixin(mixin, "GemCruiseClientTeleportMixin")
                || pe$isMixin(mixin, "GemCruiseWorldFovMixin")) return true;
        if (pe$isMixin(mixin, "InventoryCraftingMixin")) return true;
        // 砖模板的替换匹配挂在原版 CraftingManager 上，跟上面那条同一个失效模式：下面那条默认查法假设运行期的 class 文件名
        // 与编译期类名一致，而原版类是 srg 名，net/minecraft/item/crafting/CraftingManager.class 这个资源根本不存在 → 恒
        // false → mixin 被跳过。那种失效一声不响（游戏正常启动、配方就是匹配不上），所以这里显式放行。
        // 比较走 pe$isMixin：第二个参数是全限定名（MixinInfo 的 className = getMixinPackage() + name），拿简名比恒不成立。
        if (pe$isMixin(mixin, "CraftingManagerBrickFormMixin")) return true;
        // 水桶替换与留格的两条挂在原版 CraftingManager / SlotCrafting 上，与上面那条同一个失效模式：下面那条默认查法
        // 假设运行期的 class 文件名与编译期类名一致，而原版类是 srg 名，资源根本不存在 → 恒 false → mixin 被静默跳过
        // （游戏正常启动、暗物质桶就是顶替不了水桶，红物质桶那条漏洞也会照旧打开）。所以这里显式放行。
        if (pe$isMixin(mixin, "CraftingManagerWaterBucketMixin")) return true;
        if (pe$isMixin(mixin, "SlotCraftingWaterBucketMixin")) return true;
        // 混凝土批量结算的两条挂在原版 ContainerWorkbench / ContainerPlayer 上，与上面那条同一个失效模式：默认查法
        // 假设运行期 class 文件名与编译期类名一致，而原版类是 srg 名，资源根本不存在 → 恒 false → mixin 被静默跳过
        // （游戏照常启动、Shift 点击就是一次只转 1 个单位）。所以这里显式放行。
        if (pe$isMixin(mixin, "ContainerWorkbenchConcreteMixin")) return true;
        if (pe$isMixin(mixin, "ContainerPlayerConcreteMixin")) return true;
        // 合成矩阵格上限的夹回，挂在原版 InventoryCrafting 上，与上面那几条同一个失效模式：默认查法假设运行期
        // class 文件名与编译期类名一致，而原版类是 srg 名，资源根本不存在 → 恒 false → mixin 被静默跳过
        // （游戏照常启动、InfiniStack 的 1e9 上限照旧生效，一点痕迹都没有）。所以这里显式放行。
        if (pe$isMixin(mixin, "InventoryCraftingStackLimitMixin")) return true;
        // 合成结果槽（产物那一格）的上限夹回，挂在原版 InventoryCraftResult 上，与上面那条同一个失效模式：
        // 默认查法假设运行期 class 文件名与编译期类名一致，而原版类是 srg 名，资源根本不存在 → 恒 false →
        // mixin 被静默跳过（游戏照常启动、InfiniStack 给结果槽的 1e9 照旧生效，一点痕迹都没有）。所以这里显式放行。
        if (pe$isMixin(mixin, "InventoryCraftResultStackLimitMixin")) return true;
        // slotClick 的容量判据夹回，挂在原版 Container 上，与上面两条同一个失效模式：原版类是 srg 名 →
        // 默认查法恒 false → mixin 被静默跳过（游戏照常启动、InfiniStack 的十亿上限在点击算术里照旧生效）。
        // 一次性取证探针（临时，交付前随探针一起撤除）：挂在原版 Container / Minecraft 与 NEI 的三个类上。
        // 原版目标是 srg 名 → 默认查法恒 false（静默跳过，探针一行都不会写）；NEI 目标在 prepare 期不在盘上。
        // 两种都必须显式放行，否则"没数据"与"没生效"无法区分。
        if (pe$isMixin(mixin, "PeChainProbeContainerMixin")) return true;
        if (pe$isMixin(mixin, "PeChainProbeTickMixin")) return true;
        if (pe$isMixin(mixin, "PeChainProbeChainMathMixin")) return true;
        if (pe$isMixin(mixin, "PeChainProbeFastTransferMixin")) return true;
        if (pe$isMixin(mixin, "PeChainProbeCraftResultMixin")) return true;
        // W57：TaskProgressAccessorMixin 打开的是 CraftingCPUCluster$TaskProgress.value，折叠记全靠它。上面那条
        // 资源查法在它身上等于"查不到就**静默**不应用"，而这正是本任务要根除的失效方式（f 恒为 1 却毫无痕迹）。
        // 放行后 AE2 真改结构的话，Mixin 会在应用期抛 InvalidAccessorException（启动即失败），比静默降级好。
        // 与兜底**同**答案：兜底查的正是这条 AE2 内类的资源，AE2 在场时两者都 true；AE2 缺席时这里由 false 变 true
        // （那条 @Accessor 会在应用期抛错，这是 #GUARD-02 有意选的方向）。
        if (pe$isMixin(mixin, "TaskProgressAccessorMixin")) return true;
        // W65：两个样板仓的 mixin 要的是"宿主在这一侧存不存在"，查的正是它们的类；下面那条默认查法算出来的
        // 是同一个答案，所以这三个分支写出来只是为了让 SNL 的那一对能联动：宿主 mixin 靠 SnlPatternSlotNcMixin
        // 给样板槽对象加上的接口去认槽位（SuperCraftingInputHatchME$PatternSlot 的 slotIndex / patternDetails），
        // 槽位 mixin 一旦不应用，宿主 mixin 就全程空转而不报错——让它们同进同退，宁可两个都不应用。
        // 与兜底**同**答案（该 SNL 版本有 $PatternSlot 内类时）：兜底=外层类资源；激活后多要求内类，内类缺失时
        // true→false，正是这里要的联动。
        if (pe$isMixin(mixin, "SnlCraftingInputNcMixin")) {
            return pe$classPresent(PE$SNL_CRAFTING_INPUT) && pe$classPresent(PE$SNL_PATTERN_SLOT);
        }
        // 与兜底**同**答案：目标是那个内类本身，兜底与这里的 pe$classPresent 是同一个字符串判据，答案恒等。
        if (pe$isMixin(mixin, "SnlPatternSlotNcMixin")) return pe$classPresent(PE$SNL_PATTERN_SLOT);
        // 与兜底**同**答案：目标就是 PE$GT_CRAFTING_INPUT 那个类，兜底与这里同一判据。
        if (pe$isMixin(mixin, "GtCraftingInputNcMixin")) return pe$classPresent(PE$GT_CRAFTING_INPUT);
        // 魔导透镜扫磁盘：神秘时代是软依赖，没装就**不注册**这条 mixin（它自己写着 thaumcraft 类型，
        // 一旦注册上去而目标类不存在，@Pseudo 只会让它安静地什么也不做——那正是本工程要避免的失效方式）。
        // 两道判定都要成立：Loader 答"这个 mod 在不在"，pe$classPresent 答"目标类在这一侧存不存在"。
        // 与兜底**同**答案：兜底=ItemThaumometer 的资源存在性；激活后=「mod 在 && 类在」，Thaumcraft 在/不在两种情况下答案不变。
        if (pe$isMixin(mixin, "PeThaumometerDiskMixin")) {
            return pe$modLoaded(PE$THAUMOMETER_MOD) && pe$classPresent(PE$THAUMOMETER);
        }
        // 同一次扫描的服务端那一跳：磁盘内容在服务端的世界数据里，持久化也只能在这一侧发生。
        // 与兜底**同**答案：同理，目标就是 PE$SCANNED_TO_SERVER 那个类，两种情况下答案不变。
        if (pe$isMixin(mixin, "PeScannedToServerDiskMixin")) {
            return pe$modLoaded(PE$THAUMOMETER_MOD) && pe$classPresent(PE$SCANNED_TO_SERVER);
        }
        // 饕餮节点绕过：同一个软依赖、同一套两道判定。这条是**常开**效果（不看任何角色位），所以它在这里注册，
        // 而不是挂到某一行角色的创建路径上。
        // 与兜底**同**答案：同理，目标就是 PE$TILE_NODE 那个类，两种情况下答案不变。
        if (pe$isMixin(mixin, "PeNodeAnchorHungryMixin")) {
            return pe$modLoaded(PE$THAUMOMETER_MOD) && pe$classPresent(PE$TILE_NODE);
        }
        // 第二台培养缸宿主是 TwistSpaceTechnology 的软依赖：那台机器与培养缸是同一套语义，值得一份 mixin，但这个模组
        // 本身是可选内容，没装就不该有任何联动，也不该因为"注册了却找不到目标"而半失效。两道判定与上面那三条同构：
        // Loader 答"这个模组在不在"，pe$classPresent 答"目标类在这一侧存不存在"（只查 .class 资源，不加载类），
        // 两条都成立才注册。不成立时 PeGtBioVatTstMixin 连类都不会被定义，它里面的 @Pseudo 只是第二道保险。
        // 仓室 61/62 的四条核心逻辑不依赖这一条：放射量改判、虚拟培养皿检索、物品不扣料都在基类的两条通用注入上，
        // 对任何跑培养缸配方表的机器都生效；本 mixin 只补那台机器自己的倍率与放射源。
        // 与兜底**同**答案：兜底=TST_BiosphereIII 的资源存在性；激活后=「mod 在 && 类在」，两种情况下答案不变。
        if (pe$isMixin(mixin, "PeGtBioVatTstMixin")) {
            return pe$modLoaded(PE$TST_MOD) && pe$classPresent(PE$TST_BIOSPHERE);
        }
        // GalaxySpace 的宇航服白名单：这一条**不设门卫**，一律放行。
        // 它天生是 @Pseudo + @Mixin(targets = "…") 字符串目标，目标类不存在时 Mixin 自己就不应用，不会抛
        // NoClassDefFoundError；而设门卫反而引入一类查不出来的失效方式——shouldApplyMixin 在 mixin 配置准备期
        // 被调用，那个时机 classloader 里能不能 getResource 到 mod 的类并不由本工程掌握，一旦答 false，mixin
        // 就静默不应用、游戏不报错、玩家只发现宇航服能力没了（真机上已经踩到过一次）。放行之后由 @Pseudo 兜底，
        // 失败模式从"静默不应用"变成"要么应用、要么目标不存在"，后者是正确行为。
        // 兜底另有一条：Integration.init() 里调 PeGalaxySpaceSuitWhitelist.apply()，反射补一遍并落日志。
        // 与兜底**不同**：这条恒 true；兜底在 GalaxySpace 缺席时答 false——激活后缺席环境由 false 变 true，
        // 不应用由 @Pseudo 兜住（下一段注释说的那条路）。
        if (pe$isMixin(mixin, "PeGalaxySpaceSuitMixin")) {
            return true;
        }
        // 宝石套装的防化服接口：目标是我们自己的类（永远在），但本 mixin 的 implements 子句写着 GT 的接口——
        // 判定答 false 时它连类都不会被定义，GemArmorBase 的字节码里也就不存在任何 gregtech 类型。
        // 这是"本模组不依赖任何模组"这条要求在防化服这条线上的落点：没有 GT 就没有防化服，但模组照常启动。
        // 与兜底**不同**：兜底查的是我们自己的 GemArmorBase（永远在，恒 true）；激活后变成「GT 在 && 防化服接口在」，
        // GT 缺席时由 true 变 false——这正是这条分支存在的理由：没有 GT 就没有防化服。
        if (pe$isMixin(mixin, "PeGemArmorHazmatMixin")) {
            return pe$modLoaded(PE$GT_MOD) && pe$classPresent(PE$GT_HAZARD_IFACE);
        }
        // 矿石掉落的两个改造（贫瘠矿折回普通矿、4~16 倍、丝触桥）：两条的目标都是 GT5U 自带、永远在场的类，
        // 但类名与字段名都由 GT 版本决定，GT 缺席时这两条 mixin 的字节码里一个 gregtech 类型也不该被定义。
        // 两道判定与上面那几条同构：Loader 答"这个模组在不在"，pe$classPresent 答"目标类在这一侧存不存在"。
        // 与兜底**同**答案：兜底=目标类的资源存在性；激活后="mod 在 && 类在"，两种情况下答案不变。
        if (pe$isMixin(mixin, "PeGtOreDropMixin") || pe$isMixin(mixin, "PeGtOreHarvestMixin")) {
            return pe$modLoaded(PE$GT_MOD) && pe$classPresent(PE$GT_TILE_ORES);
        }
        return getClass().getClassLoader().getResource(target.replace('.', '/') + ".class") != null;
    }
    /**
     * 类在不在这一侧。只查资源不加载类，所以 GT/SNL 缺失时下面的 mixin 连类都不会被定义，也就不会抛
     * NoClassDefFoundError——GtCraftingInputNcMixin 里写满了 gregtech 类型，靠的就是这一点。
     */
    private boolean pe$classPresent(String className) {
        return getClass().getClassLoader().getResource(className.replace('.', '/') + ".class") != null;
    }

    /**
     * 门卫的第二个参数是全限定名（MixinInfo: className = getMixinPackage() + name），简名比较一律不成立。
     * 两个写法都收：全限定名与简名，这样写死的那个名字在两边都能命中。
     */
    private static boolean pe$isMixin(String mixin, String simpleName) {
        return simpleName.equals(mixin) || mixin.endsWith("." + simpleName);
    }

    /**
     * {@code Loader.isModLoaded(modId)}，取不到答案时**不当作"没装"**：FML 的 Loader 这一侧要是还没就绪，
     * 抛出来的异常不代表 mod 不在，返回 true 只是把判定交给 {@code pe$classPresent}——目标类资源存在，
     * 就说明那个 mod 装了。真的没装时两条路都会说不在，混合在启动期被跳过，不会出现 NoClassDefFoundError。
     */
    private boolean pe$modLoaded(String modId) {
        try {
            return cpw.mods.fml.common.Loader.isModLoaded(modId);
        } catch (Throwable loaderNotReady) {
            return true;
        }
    }

    public void acceptTargets(Set<String> mine, Set<String> others) {}

    /**
     * Which recipe logics are currently building the per-pattern recipe cache.
     *
     * <p><b>Why this marker has to be shared.</b> Both role 29 hooks hang off {@code ProcessingLogic}, and the cache build
     * makes a match of its own: the pattern hook isolates that one, and the union hook must not append its rows to it - a
     * recipe cached against a pattern slot would later be applied with the pattern's inputs instead of the inputs it was
     * matched against. Telling one mixin "be quiet while the other runs" needs a value neither of them owns: a mixin's
     * statics are merged into its target class and are two objects to two mixins.
     * The pattern hook raises it around the single match the cache build makes and clears it in a {@code finally}, so the
     * marker's window is exactly the call it guards and nothing can be left set behind it.</p>
     */
    private static final Set<Object> PE$IN_PATTERN_CACHE = Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());

    /** Marks {@code logic} as being inside the per-pattern cache build. */
    public static void pe$secondSelfCacheEnter(Object logic) {
        if (logic == null) return;
        synchronized (PE$IN_PATTERN_CACHE) {
            PE$IN_PATTERN_CACHE.add(logic);
        }
    }

    /** Clears the marker {@link #pe$secondSelfCacheEnter} set. */
    public static void pe$secondSelfCacheLeave(Object logic) {
        if (logic == null) return;
        synchronized (PE$IN_PATTERN_CACHE) {
            PE$IN_PATTERN_CACHE.remove(logic);
        }
    }

    /** Whether {@code logic} is inside the per-pattern cache build, i.e. the match being made is a cached-pattern match. */
    public static boolean pe$secondSelfCacheBuild(Object logic) {
        if (logic == null) return false;
        synchronized (PE$IN_PATTERN_CACHE) {
            return PE$IN_PATTERN_CACHE.contains(logic);
        }
    }
    /**
     * The config's own {@code mixins} array lists the three {@code PeGt*} files; this list is additive and is how a mixin
     * is registered without editing {@code mixins.ProjectE.json}. {@code PeGtProcessingLogicMixin} (wave 4, role 8's
     * duration rewrite) is here for exactly that reason: a new class name, no change to the config file. The six wave 7
     * entries are the per-host patches of roles 12 and 13 - one small HEAD injection per host that opens a hatch slot
     * whose adder tests {@code instanceof MTEHatchDataAccess} / {@code MTEHatchElementalDataOrbHolder} on the block's MTE
     * ({@code PeGtAssemblyLineMixin}, {@code PeGtDrillerMixin}, {@code PeGtDataBankMixin}, {@code PeGtAdvAssLineMixin},
     * {@code PeGtElementalDuplicatorMixin}) plus the {@code @Invoker} bridge that re-opens the elemental replicator's
     * private adder ({@code PeGtElementalDuplicatorAccess}). Wave 7's role 9 entry ({@code PeGtUncertaintyMixin}) is here for
     * the third reason: it patches TecTech's own machine base ({@code TTMultiblockBase#addUncertainToMachineList}) instead of
     * GregTech, so it too is a new class name and no change to the config file. Wave 8's three entries are the same three
     * kinds again: {@code PeGtAirIntakeMixin} opens GT++'s air intake slot ({@code GTPPMultiBlockBase#addAirIntakeToMachineList}),
     * {@code PeGtWirelessOutputMixin} opens TecTech's wireless computation output slot
     * ({@code MTEQuantumComputer#addWirelessDataOutputToMachineList}) and {@code PeGtDataOutputAccess} is the read-only
     * {@code @Shadow} bridge the cloud role needs to ask that machine whether its port is already in {@code eOutputData}.
     * The water row needs no entry of its own: its slot is opened by {@code PeGtHatchRoleMixin}, which is already listed.
     * {@code PeGtMultiBlockStockingMixin} patches the recipe loop itself
     * ({@code MTEMultiBlockBase.startRecipeProcessing}/{@code endRecipeProcessing}) rather than a hatch slot, to open and
     * close role 3's exposure window around every recipe check - see that class for the GT line numbers and the guard that
     * leaves every other machine untouched. The five wave 9 entries are the "silent host" fixes:
     * {@code PeGtGtppHatchMixin} opens GT++'s own output hatch and muffler collectors
     * ({@code GTPPMultiBlockBase.addOutputToMachineList} / {@code addMufflerToMachineList}), and the four distillation-tower
     * hosts - {@code PeGtDistillationTowerMixin}, {@code PeGtMegaDistillTowerMixin}, {@code PeGtSpargeTowerMixin},
     * {@code PeGtAdvDistillationTowerMixin} - open one layer-output adder each. Those four are what a per-layer fluid output
     * list needs: see {@code moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder}. The two role 29 entries are
     * that role's injection points, new class names again: {@code PeGtSecondSelfPatternMixin} replaces the map of the one
     * match GregTech makes while it caches a pattern-owned inventory, and {@code PeGtSecondSelfUnionMixin} appends the rows
     * of every claimed recipe map to what {@code findRecipeMatches} answered - the host's own search is the only thing that
     * runs a recipe for role 29, so there is no second executor left to keep in step with it. The last two entries are
     * the tooltip row: {@code PeGtFuelTooltipMixin} appends one line to the information list of GT's
     * {@code MTETooltipMultiBlockBase}, and {@code PeGtFuelTooltipMixinEm} does the same on GoodGenerator's own
     * {@code MTETooltipMultiBlockBaseEM}. Two names are needed because the diesel engine and the two GoodGenerator
     * machines do not share a tooltip base class; the class comments carry the injection path and the line numbers.
     * {@code PeTtWailaBatchMixin} is the same kind once more, on the third renderer: TecTech's
     * {@code TTMultiblockBase} overrides {@code getInfoData} ({@code TTMultiblockBase.java:367}), so the batch line the
     * wide controller appends to {@code MTEMultiBlockBase}'s rows never reaches a Forge of the Gods module's tooltip -
     * that override needs an append point of its own. {@code PeMeltingWailaBatchMixin} is the same append point once
     * more for the one module that overrides {@code getInfoData} itself ({@code MTESmeltingModule.java:207}: its own
     * {@code ArrayList}, no {@code super} call, so TT's rows - and TT's append) are never executed for that machine. It
     * is a separate class and not a second target on the TT mixin: the two targets would be an ancestor and its
     * descendant, a shape no other class here uses and one whose merge result cannot be checked without launching.
     * {@code PeGtGuiOpenDiagMixin} is the last one and changes no behaviour at all: it only names the machine and the
     * GUI class of a panel being built, which is the pair that says where a rendered line has to be appended in this GT
     * generation - {@code buildUI}/{@code getGui} rather than {@code getInfoData}.
     * {@code PeGtTargetChamberMixin} 是波次 15 的最后一条，开的是碰撞靶室的束线仓槽：它挂在私有加法器
     * {@code MTETargetChamber.addBeamLineInputHatch}（{@code MTETargetChamber.java:115-126}）的头部，让站在 Dot 5 的
     * 本模组方块把 32 号角色的观测口写进 {@code mInputBeamline}（:67）并自己回答 true——结构元素只看加法器的返回值
     * （{@code HatchElementBuilder.java:434-438}），少这一步靶室不成形。
     * {@code PeGtOutputSpaceBypassMixin} 是波次 16 的第一条，而且它一个宿主都不改：石化模块那三行没有端口，真正要动的
     * 是"这台机器的输出空间算不算够"——注入点是 {@code VoidProtectionHelper.determineParallel()} 里那两处问"能不能
     * 倒进 ME"的调用（{@code :173} 物品、{@code :180} 流体），开了角色 4 / 5 的机器在这里答"是"，GT 于是跳过输出空间
     * 计算；改 {@code getItemOutputSlots}/{@code getFluidOutputSlots} 就得替四个蒸馏塔宿主各伪造一张无限大的层映射，
     * 而 GT 本来就是用这一个答案给 ME 总线开后门的。
     * {@code PeGtPetrochemicalTakeoverMixin} 是同一波的最后一条，接管的是 {@code ProcessingLogic.findRecipeMatches} 的
     * HEAD：石化模块生效时交给 GT 自己检索的是那个模块的私有 {@code RecipeMap}，而不是
     * {@code RecipeMaps.distillationTowerRecipes}——换 {@code getRecipeMap()} 会让 NEI、拓扑与配方锁定看见一张不存在的
     * 表，换这一处只改"查哪张表"，匹配、缓存、并行与结算仍是 GT 的代码。它另外 {@code @Redirect} 掉配方锁定的那一次
     * 读取（字段一个字节都不写，代价是 GUI 图标仍显示已锁），并在 {@code process()} 每次进入时比一次仲裁结果，变了就
     * 清 {@code lastRecipe} 与样板缓存。
     */
    public List<String> getMixins() {
        return Arrays.asList("GemCruiseTravelMixin", "GemCruiseTeleportMixin", "ExactAEStackMixin", "ExactAEItemStackMixin", "ExactAEFluidStackMixin",
                "ExactItemListMixin", "ExactFluidListMixin", "ExactPlatformMixin", "ExactItemRepoSortMixin", "CraftingClusterMixin", "CraftingCacheMixin", "CraftingTileMixin", "InterfaceMixin", "PeGtNativeInterfaceTerminalMixin",
                "ChannelNodeMixin", "InventoryCraftingMixin", "InventoryCraftingStackLimitMixin", "InventoryCraftResultStackLimitMixin", "TaskProgressAccessorMixin", "GtCraftingInputNcMixin",
                "SnlCraftingInputNcMixin", "SnlPatternSlotNcMixin", "PeGtProcessingLogicMixin", "PeGtAssemblyLineMixin",
                "PeGtDrillerMixin", "PeGtDataBankMixin", "PeGtAdvAssLineMixin", "PeGtElementalDuplicatorMixin",
                "PeGtElementalDuplicatorAccess", "PeGtUncertaintyMixin", "PeGtDataOutputAccess", "PeGtAirIntakeMixin",
                // 角色 7 的输入回收（v4-b）：SingleRecipeCheck#checkRecipeInputs 的 HEAD 快照 + RETURN 差量。
                // 目标类是 GT5U 自带的配方锁定检查器，永远在场，不需要门卫；本阶段注入体是空壳（快照与宿主都留给 C），
                // 所以零效果。签名按本机源码的四参数形（PLAN 里的五/六参数转述已核对作废，见类注释）。
                "PeGtRecipeInputMixin",
                // 角色 7 的输入回收在未锁定配方上的另一半：GTRecipe#consumeInput 的 HEAD 快照 + RETURN 差量。
                // 目标类 GT5U 自带、永远在场。与上一条共用线程内桥，并用桥里的 path 去重（同一批只认一条路）。
                "PeGtRecipeConsumeMixin",
                "PeGtWirelessOutputMixin", "PeGtMultiBlockStockingMixin", "PeGtGtppHatchMixin",
                "PeGtDistillationTowerMixin", "PeGtMegaDistillTowerMixin", "PeGtSpargeTowerMixin",
                "PeGtAdvDistillationTowerMixin", "PeGtProcessingLogicAccess", "PeGtBigParallelMixin", "PeGtParallelHelperMixin", "PeGtFluidLedgerAccess", "PeGtCosmicEnergyMixin", "PeGtHarmonyModuleMixin", "PeGtDivergenceMixin", "PeGtQftCollapseMixin", "PeGtFluidDrainMixin", "PeGtExtendedCosmicEnergyMixin", "PeGtCelestialParentMixin", "PeGtStasisMixin",
                "PeTstStasisMixin", "PeGtCelestialOverclockMixin", "PeGtSpectralBatchMixin", "PeTtSpectralBatchMixin", "PeGtCelestialConnectionMixin", "PeGtPrepaidHelperMixin", "PeGtPrepaidProcessingMixin", "PeGtWideControllerMixin", "PeTtWailaBatchMixin", "PeProcessingMachineAccess", "PeGtQftExactMixin", "PeGtRecipeInputsAccess", "PeGtTTCosmicEnergyMixin", "PeGtTTMaintenanceDurationMixin", "PeGtTTCelestialParentPortsMixin",
                "PeGtSecondSelfPatternMixin", "PeGtSecondSelfUnionMixin", "PeGtUniversalChemicalFuelEngineMixin",
                "PeGtDieselEngineMixin", "PeGtMultiNqGeneratorMixin",
                "PeGtFuelTooltipMixin", "PeGtFuelTooltipMixinEm", "PeMeltingWailaBatchMixin",
                "PeGtGuiOpenDiagMixin", "PeGtTargetChamberMixin",
                "PeGtOutputSpaceBypassMixin", "PeGtPetrochemicalTakeoverMixin", "PeGtPcbFactoryMixin", "PeGtPcbHelperMixin", "PeI2ReactorMixin", "PeI2FuelRodMixin",
                "PeThaumometerDiskMixin", "PeScannedToServerDiskMixin", "PeNodeAnchorHungryMixin",
                // 时间洪流怀表阶段 B:三处扣电拦截(MTEBasicMachine / MTEMultiBlockBase /
                // MTEExtendedPowerMultiBlockBase)与两处进度注入,见各自的类注释。
                // MTEFusionComputer 那一处已删除:它拦的 drainEnergyInput 原体恒返回 false(真实电账走
                // mEUStore),注入不改变任何行为,却会把第三方 addon 的恒假方法改成可能返回 true;
                // 又因为聚变堆的扣电口不经过被拦的两处,PeTtTimeWatchMultiBlockMixin 用
                // paysThroughIntercept 把这台机器整台排除在加速之外,不再需要那个兜底
                "PeTtTimeWatchBasicMachineMixin", "PeTtTimeWatchMultiBlockMixin",
                "PeTtTimeWatchExtendedMultiBlockMixin",
                // 土高炉(MTEBrickedBlastFurnace)是第四个宿主:它直接继承 MetaTileEntity,与上面三个没有共同祖先,
                // 也没有它们 @Shadow 的 mEUt / 扣电口,所以只能另起一个类。零付款:煤在 checkRecipe 里一次性按配方扣掉,
                // 进度注入对它同样是 1:1,没有可以代为支付的账(见 PeTtTimeWatchBrickedBlastFurnaceMixin 的类注释)。
                "PeTtTimeWatchBrickedBlastFurnaceMixin",
                // 时间洪流怀表的 AE2 侧，两条：
                // PeTtAeBusMixin —— 输入/输出总线（PartImportBus / PartExportBus）的 PartSharedItemBus
                //   上挂 timewatch$advance(int)，同一 tick 内多跑几次 doBusWork()；
                // PeTtAeEnergyMeterMixin —— "这一轮搬了几件"的量尺，挂在 EnergyGridCache 唯一的对外扣电口
                //   extractAEPower(double, Actionable, PowerMultiplier) 的 MODULATE 分支上。
                // 两条都放在这里、不是 mixins.ProjectE.json，理由与上面那批相同：都是**新类名**，且目标是 AE2
                // 的可选类——本方法末尾那条兜底判定查的正是各自目标（PartSharedItemBus / EnergyGridCache）的
                // .class 资源，AE2 缺席时返回 false、这两条连类都不会被定义（它们里面有 appeng.* 的
                // @Shadow 与方法签名），因此不需要具名分支。
                "PeTtAeBusMixin", "PeTtAeEnergyMeterMixin",
                // 角色 60 的两条：一条是 OverclockCalculator 上的连续统化算术（它同时给那台计算器加上标记接口
                // PeContinuumCalculator），一条给高炉的说明列表追加"每 1K"的条件行。打标记本身写在已有的
                // PeGtCelestialOverclockMixin 里，因为那个注入点已经同时拿着机器与计算器，不必为同一处再叠一层 Redirect。
                "PeGtOverclockContinuumMixin", "PeGtContinuumTooltipMixin",
                // 仓室 61/62（人造生物圈 / 天国计划）对"正在执行细菌培养缸配方表的机器"的注入。前两条挂基类，两台宿主
                // 共用；后两条各挂一台宿主，因为它们读写的是各自的私有字段与私有倍率方法。
                // PeGtBioVatValidationMixin：ProcessingLogic 上唯一那个"接受还是拒绝"的岔口 + 培养皿敏感的配方检索。
                // PeGtBioVatNoConsumeMixin：ParallelHelper 上唯一的扣料点（天国计划不扣物品）。
                "PeGtBioVatValidationMixin", "PeGtBioVatNoConsumeMixin",
                // PeGtBioVatMachineMixin：BartWorks MTEBioVat（GT5U 自带，永远在场，无需判定）。
                // PeGtBioVatTstMixin：TwistSpaceTechnology 的 TST_BiosphereIII，软依赖。它的加载由本类
                // shouldApplyMixin 里那条 "PeGtBioVatTstMixin" 分支决定，两道判定缺一不可：
                // pe$modLoaded("TwistSpaceTechnology") && pe$classPresent("com.Nxer...TST_BiosphereIII")。
                // 不成立时这条 mixin 连类都不会被定义——那个文件是 @Pseudo + @Mixin(targets = "…") 字符串目标，
                // 不含任何 com.Nxer.* 的 import 或类型引用，所以"没装"这条路上不会出现 NoClassDefFoundError。
                "PeGtBioVatMachineMixin", "PeGtBioVatTstMixin",
                // 宝石套装的两项跨模组外套能力，都靠 mixin 承载"外来类型"以免变成硬依赖：
                // PeGemArmorHazmatMixin 把 GT 的 IHazardProtector 混进 GemArmorBase（GT 缺席时基类零 gregtech 引用）；
                // PeGalaxySpaceSuitMixin 把宝石四件追加进 GalaxySpace 的宇航服白名单（那四个 public static List<Item>
                // 同时喂 tooltip 与 GS 行星的气压判定）。两条的加载分别由上面 shouldApplyMixin 的两个分支决定，
                // 都是 pe$modLoaded(...) && pe$classPresent(...) 两道判定，缺一个就整条不注册。
                "PeGalaxySpaceSuitMixin", "PeGemArmorHazmatMixin",
                // 角色 15 的 2e9 容量在 GT++ 火箭引擎上溢出（PLAN 覆盖 3）：getAir() 与 checkProcessing 里两处
                // int 求和改成 long 累加后饱和。目标类是 GT5U 自带的 MTELargeRocketEngine，永远在场，不需要门卫；
                // 本阶段注入体是空壳（不设置返回值即零效果），long 累加由 C 补。
                "PeGtRocketEngineMixin",
                // 鸿蒙之眼的暗物质/红物质标记：两处注入，<init> 的 RETURN（汇总全部已知配方——含 SNL 用
                // @Redirect 在循环前塞进 recipeHashMap 的那些）与 recipeLookUp 的 HEAD（普通物品当标记
                // 必须在这一层答，原逻辑按方块查表对 Item 永远答 null）。目标类 GT5U 自带、永远在场，
                // 不需要门卫；两处都 require = 1，GT 改形状时启动即失败而不是静默算错。
                "PeGtEyeOfHarmonyMatterMixin",
                // 角色 63（地脉保护单元 / 压射反应仓 / 龙脉分析仪）：两条，目标都是 GT5U 自带、永远在场的类，不需要门卫。
                // PeGtUndergroundOilMixin 拦 UndergroundOil.undergroundOil(World,int,int,float) 的 HEAD——被护住的区块
                // 只出油、不扣存量；PeGtOilDrillFieldMixin 拦 MTEOilDrillBase.tryFillChunkList 的 HEAD——天界档把油机
                // 的区块表换成它那处 5x5。两条都写死 require = 1：GT 改形状时启动即失败，而不是静默失效。
                "PeGtUndergroundOilMixin", "PeGtOilDrillFieldMixin",
                // 结构豁免批：GT 多块机器的结构检查放行，本批新增 11 条。
                "PeGtStructureWaiverForgeOfGodsMixin",
                "PeGtStructureWaiverSourceChamberMixin",
                "PeGtStructureWaiverSynchrotronMixin",
                "PeGtStructureWaiverLinacMixin",
                "PeGtStructureWaiverPlanetaryGasSiphonMixin",
                "PeGtStructureWaiverQuantumComputerMixin",
                "PeGtStructureWaiverResearchStationMixin",
                "PeGtStructureWaiverIndustrialMolecularTransformerMixin",
                "PeGtStructureWaiverIsaMillMixin",
                "PeGtStructureWaiverSteamWaterPumpMixin",
                "PeGtStructureWaiverLargerTurbineMixin",
                // 幽灵输出格（波次 25 收尾）：暗物质仓本波次起不再携带角色 4，方块自身那 16 格库存（PE_SLOTS）因此永远填不上，
                // 却仍被 MTEMultiBlockBase#getItemOutputSlots :2664-2696 当空位逐格算进「可用输出空间」——记账因此比真实
                // 发送端口总数多出 16 格，并行数被高估。PeGtPhantomOutputSlotMixin 只把「本模组且角色 4 关着」的方块从那次
                // 遍历里拿掉：判定是 instanceof MTEHatchProjectEBase 类字面量，别的模组方块与角色 4 开着的本模组方块零影响。
                // 目标类是 GT5U 自带的 MTEMultiBlockBase，永远在场，门卫走本方法兜底的 getResource 查法（与上面七条同目标
                // 的 mixin 一样），GT 缺席时它连类都不会被定义，所以没有具名分支。
                "PeGtPhantomOutputSlotMixin",
                // 角色 66 的 25 罐发送仓在 GT 的流体输出空间计算里必须算成 25 个独立槽：
                // VoidProtectionHelper.calculateMaxFluidParallels 先按元素个数判 hatches.size() < fluidOutputs.length,
                // 再逐元素做 getCapacity() - getFluidAmount()。MTEMultiBlockBase#getFluidOutputSlots 是逐 hatch 返回的，
                // 一个 25 罐的仓只贡献 1 个元素，于是同时产两种流体的机器（GTSteamReborn 的大气离心机）直接返回 0。
                // 本 mixin 只把本模组那种仓摊成 25 个 PeTankFluidStore，其余元素原样放行；没有该仓时零分配早退。
                "PeGtMultiTankFluidStoresMixin",
                // 三种燃料在 GT5u 电力槽里换电（1 EMC = 12.5 EU）。唯一注入点是 BaseMetaTileEntity.updateEntityProfiled
                // 里那三处 Info.itemEnergy.getEnergyValue(ItemStack)：@Redirect 之后，本模组燃料答自己的数（EMC×12.5），
                // 其余一切物品原样委托给原 provider，所以红石仍是 800 EU 那套原生行为，没有替换 Info.itemEnergy 那张表。
                // 目标类是 GT5U 自带的 BaseMetaTileEntity、永远在场，门卫走本方法兜底的 getResource 查法（GT 侧其余
                // mixin 都是这条路），GT 缺席时它连类都不会被定义，所以没有具名分支。
                "PeGtFuelEnergyValueMixin",
                // GT++ 的蒸汽多方块基类（MTESteamMultiBase）把三个物品方法整个重写了，且只读它自己收集的两张表
                // mSteamInputs / mSteamOutputs（javap -c：常量池 #14 / #20），而本模组的方块走 GT 的
                // addOutputBusToMachineList 进的是 mOutputBusses —— 蒸汽机器眼里它因此不存在，
                // VoidProtectionHelper 把每一件产物都算成「放不下」，玩家一开防溢出就整批销毁。
                // 三处注入各自在 RETURN 处追加本模组方块的有效输出格 / 人工输入格，无本模组方块时早退零分配；
                // require = 1，GT 改形状时启动即失败，而不是静默回到「没有输出空间」。
                "PeGtSteamItemBusesMixin",
                // 整数溢出饱和：batch 是 int，InfiniStack 把 getMaxStackSize() 抬到 1e9，空槽一多就把并行数加成负数，
                // 于是 min(负, maxParallel) <= 0 → isItemFull → 机器报「输出空间不足」、一配不跑。RETURN 上把负值饱和成
                // Integer.MAX_VALUE（非溢出返回值一个字节不变）。物品与流体两支各一处。
                "PeGtVoidParallelOverflowMixin",
                // 蒸汽族的舱位收集器：GT++ 的 MTESteamMultiBase.addToMachineList 是完整覆写且不调 super，只认四种原生
                // 蒸汽舱，本模组方块一律答 false → 结构把它们当空舱位 → mOutputBusses 里没有本模组方块 → 蒸汽机器的
                // getItemOutputSlots 返回空表 → isItemFull（大型蒸汽破碎机实机实测 size=0/roleCount=0）。
                "PeGtSteamHatchRoleMixin",
                // 取证探针（临时）：链输入/结论、NEI 取产物守卫、原版 slotClick 与矩阵重算、逐 tick 时间线。
                // 交付前连同 integration/NEI/PeChainProbe.java 一起撤除。
                "PeChainProbeChainMathMixin", "PeChainProbeFastTransferMixin",
                "PeChainProbeContainerMixin", "PeChainProbeTickMixin", "PeChainProbeCraftResultMixin",
                // InfiniStack 的大堆搬运：GT 把每格上限写死成 (byte)64（CoverConveyor、MTEBasicMachine 的调用点），
                // 而那四个参数是 byte —— (byte)1e9 == 0，这套 API 天生装不下 1e9。于是在 moveMultipleItemStacks 的
                // 干活重载 HEAD 上接管：按真实 getMaxStackSize()/getInventoryStackLimit() 搬，只在确实搬得更多时
                // 才 cancel，搬不到就原样落回 GT。InfiniStack 缺席时一句 return，行为逐字不变。
                "PeGtInfiniStackTransferMixin",
                // 蒸汽族读/扣流体：SNL 的 SteamMultiMachineBase 匹配时只读 mInputHatches（角色 14/65 的端口在
                // 那里），但 depleteInput(:580) 只从三张蒸汽专用表 drain —— 我们的两个流体端口一张都不在。
                // 于是：匹配时按对象同一性去重后补进返回值（已在表里则 no-op），扣料时先自己扣、扣满才答 true。
                "PeGtSteamWaterIntakeMixin",
                // SNL 蒸汽机器的物品输入只有两条腿（getStoredInputsForColor:712 与 depleteInput:616），两条都只读
                // mInputBusses/mSteamInputs，而本模组方块在 mDualInputHatches —— 匹配与扣料都看不见它，症状是
                // 「未找到可用合成表」。本 mixin 在 SNL 的覆写上补这两条腿（父类的 PeGtSteamItemBusesMixin 被覆盖挡住）。
                "PeGtSteamDualInputMixin",
                // 矿石掉落：这两条挂的是 GT5U 的矿石方块（TileEntityOres / BlockOres），不是 AE2 也不是本模组的类，
                // 所以放在这个插件里注册（本工程的 GT 类只能由这里或 integration/gt 装载），
                // 由上面 shouldApplyMixin 里那条 PE$GT_TILE_ORES 分支决定 GT 缺席时不注册。
                // Drop 负责 mMetaData 折算与 4~16 倍；Harvest 负责把"玩家手里那把工具"带进单块挖掘那条路。
                "PeGtOreDropMixin", "PeGtOreHarvestMixin");
    }
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
