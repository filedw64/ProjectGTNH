package moze_intel.projecte.mixins.ae2;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import moze_intel.projecte.integration.ae2.ItemMatterCell;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeThaumcraftScanLink;
import thaumcraft.common.lib.network.PacketHandler;
import thaumcraft.common.lib.network.playerdata.PacketScannedToServer;
import thaumcraft.api.research.ScanResult;
import thaumcraft.common.lib.research.ScanManager;

/**
 * 魔导透镜扫完一个物品之后，如果那个物品是开阳 ME 磁盘，就让 {@link PeThaumcraftScanLink} 把盘里的物品也扫一遍。
 *
 * <p><b>这是即时反馈的那一半，不是权威的那一半。</b>{@code onUsingTick} 的整段逻辑都在客户端
 * （{@code ItemThaumometer.java:144} 的 {@code if(p.worldObj.isRemote …)}），所以这里学到的只是
 * {@code EntityPlayerSP} 手里那份会话副本；真正落库的是同一份扫描回到服务端后
 * {@code PeScannedToServerDiskMixin} 做的事。两条都要有：只留客户端，重登就丢；只留服务端，
 * 玩家要等服务端那一跳才有反应。</p>
 *
 * <p><b>注入点。</b>{@code ItemThaumometer#onUsingTick} 里唯一的
 * {@code ScanManager.completeScan(EntityPlayer, ScanResult, String)Z} 调用——源文件是
 * {@code ItemThaumometer.java:150}，字节码里是 {@code onUsingTick} 的 {@code invokestatic}
 * （偏移 75，常量池 #78，全类仅此一处）。用 {@code @Redirect} 而不是 {@code @Inject + locals}，
 * 因为这里要的正是那一次的<b>返回值</b>：原方法只在扫成功时才给服务端发包
 * （{@code ItemThaumometer.java:151}），磁盘展开也该守同一条线。</p>
 *
 * <p><b>为什么 {@code @Pseudo} + 字符串目标。</b>神秘时代是软依赖，这个类在没装它的环境里必须连
 * 目标类都不用加载；{@code targets = "..."} 让目标只以字符串出现，{@code AEMixinPlugin} 的
 * {@code shouldApplyMixin} 再用 {@code Loader.isModLoaded("Thaumcraft")} 与目标类资源两道判定
 * 决定这条 mixin 到底注不注入。{@code remap = false}：神秘时代的名字不是混淆名，不该进 refmap。</p>
 *
 * <p><b>{@code require = 1}</b>：目标方法一改名、那个调用点一被重构，启动期就大声失败，
 * 而不是安静地退化成"扫磁盘不再展开"。</p>
 *
 * <p><b>异常。</b>原调用必须原样执行且不被包住（那才是原版行为本身），只把展开那一段包进
 * {@code try/catch (Throwable)}：这段代码跑在 {@code ItemThaumometer} 的方法体中间，
 * 漏一个异常出去就是替神秘时代抛的。异常只进 {@link PEDiagnostics}。</p>
 */
@Pseudo
@Mixin(targets = "thaumcraft.common.items.relics.ItemThaumometer", remap = false)
public abstract class PeThaumometerDiskMixin {

    @Redirect(method = "onUsingTick",
        at = @At(value = "INVOKE",
            target = "Lthaumcraft/common/lib/research/ScanManager;completeScan(Lnet/minecraft/entity/player/EntityPlayer;Lthaumcraft/api/research/ScanResult;Ljava/lang/String;)Z"),
        require = 1)
    private boolean pe$scanDiskContents(EntityPlayer player, ScanResult scan, String prefix) {
        // 原调用照旧执行，返回值原样还回去：这一次扫描本身的行为一点没变。
        boolean scanned = ScanManager.completeScan(player, scan, prefix);
        try {
            // 不拿 scanned 当闸门：磁盘自己早扫过一次、或者它本身没登记源质（completeScan 于是返回 false，
            // 神秘时代只会提示 unknown object）时，盘里还没学过的物品照样该学。要不要跳过由 seam 里
            // 逐件的 hasBeenScanned 决定——那才是正确的粒度。
            // 透镜扫实体时构造的是 type == 2 的 ScanResult，被扫的物品在 entity 里（ItemThaumometer.java:66）。
            ItemStack target = scan != null && scan.type == 2 && scan.entity instanceof EntityItem
                ? ((EntityItem) scan.entity).getEntityItem() : null;
            boolean disk = target != null && target.getItem() instanceof ItemMatterCell;
            if (disk) {
                PeThaumcraftScanLink.pe$scanDiskContents(player, target);
                // 为什么必须在客户端自己补发一次：开阳磁盘自己很可能没有源质登记，于是上面那次 completeScan 返回 false，
                // 而原版只在 if (ScanManager.completeScan(...)) 成立时才发包（ItemThaumometer.java:150-152）——
                // 没有那个包，服务端那条 mixin 永远收不到，盘内物品就只剩这份会话内的客户端知识（重登即失）。
                // scanned == true 时原版已经发过，这里不重发。
                if (!scanned) {
                    PacketHandler.INSTANCE.sendToServer(new PacketScannedToServer(scan, player, "@"));
                }
            }
        } catch (Throwable t) {
            PEDiagnostics.note("[PEScan] thaumometer hook failed", t);
        }
        // 原值原样返回：透镜的 if (completeScan(...)) 决定要不要发包，这个值不能被我改掉。
        return scanned;
    }

    /**
     * 让"已经扫过一次的磁盘"依然产出 ScanResult——上游那道闸不去掉，下面那条展开永远等不到调用。
     *
     * <p>{@code doScan} 先问 {@code isValidScanTarget(p, sr, "@")}，为假就 {@code return null}（实体那处是
     * {@code ItemThaumometer.java:67}）；type 2 + EntityItem 的那次判定问的正是"这个物品是否已经在玩家的
     * {@code "@"} 扫描表里"（{@code ScanManager.java:316-328}）。磁盘只要被扫过一次，之后每一次右键都不再产生
     * ScanResult，{@code onUsingTick} 连 {@code completeScan} 都不会调——两个 mixin 和补发全被旁路，且毫无报错。</p>
     *
     * <p><b>三处共用这一个 handler。</b>{@code doScan} 里有三次 {@code isValidScanTarget}：指向的实体、节点、
     * 方块/物品（javap 里就是这三处 {@code invokestatic}，全类仅此三次）。{@code @Redirect} 按描述符匹配，
     * 于是这三处全部由本方法接管——所以非磁盘的情形<b>必须</b>原样转调原方法 {@code return
     * ScanManager.isValidScanTarget(player, scan, prefix);}，任何一处漏掉都会改掉原版的可扫性判断。</p>
     *
     * <p><b>粒度与展开侧一致。</b>"是不是我们的磁盘"只决定要不要放行这一次扫描；"这个物品是否已经学会"
     * 仍由 seam 里逐件的 {@code hasBeenScanned} 决定。</p>
     */
    @Redirect(method = "doScan",
        at = @At(value = "INVOKE",
            target = "Lthaumcraft/common/lib/research/ScanManager;isValidScanTarget(Lnet/minecraft/entity/player/EntityPlayer;Lthaumcraft/api/research/ScanResult;Ljava/lang/String;)Z"),
        require = 1)
    private boolean pe$keepDiskScannable(EntityPlayer player, ScanResult scan, String prefix) {
        if (scan != null && scan.type == 2 && scan.entity instanceof EntityItem) {
            ItemStack stack = ((EntityItem) scan.entity).getEntityItem();
            // 我们的磁盘：无视"已扫过"，让这一次扫描照常走完。
            if (stack != null && stack.getItem() instanceof ItemMatterCell) return true;
        }
        // 其它所有目标（实体 / 节点 / 方块 / 普通物品）：原样交回神秘时代判断。
        return ScanManager.isValidScanTarget(player, scan, prefix);
    }
}
