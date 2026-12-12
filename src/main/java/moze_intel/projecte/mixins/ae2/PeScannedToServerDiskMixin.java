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
import thaumcraft.api.research.ScanResult;
import thaumcraft.common.lib.research.ScanManager;

/**
 * 权威的那一半：扫描包回到服务端后，磁盘里的每个物品也各自记进服务端的研究数据。
 *
 * <p><b>为什么权威在服务端。</b>{@code ScanManager.completeScan} 里更新源质池、给玩家发知识同步包的那一段
 * 带 {@code !player.worldObj.isRemote} 的前提（{@code ScanManager.java:441}），而它调的
 * {@code checkAndSyncAspectKnowledge} 又是直接 {@code sendTo(…, (EntityPlayerMP) player)} 的
 * （{@code ScanManager.java:475}、{@code :489}）——客户端那边同一个方法根本走不到这段、
 * 也强转不成 {@code EntityPlayerMP}。所以持久化只可能发生在这里；客户端那条
 * {@code PeThaumometerDiskMixin} 只管即时反馈。</p>
 *
 * <p><b>为什么不自己发包。</b>{@code completeScan} 在服务端会自己发：{@code :455} 调
 * {@code checkAndSyncAspectKnowledge}，它 {@code :475} 发 {@code PacketAspectDiscovery}、
 * {@code :489} 发 {@code PacketAspectPool}；扫描结果本身由 {@code :406} / {@code :422} 的
 * {@code completeScannedObject} 写进服务端 ResearchManager。本 mixin 一个包都不发。</p>
 *
 * <p><b>被扫实体从哪来。</b>不自己解析 id：{@code onMessage} 已经用包里的 {@code entityid} 把实体取回来了
 * （{@code PacketScannedToServer.java:68-70} 的 {@code world.getEntityByID(message.entityid)}），
 * 再原样塞进交给 {@code completeScan} 的那个 {@code ScanResult}
 * （{@code PacketScannedToServer.java:73}）。所以 {@code @Redirect} 拿到形参 {@code scan} 时，
 * {@code scan.entity} 就是服务端这一侧的实体对象，{@code instanceof EntityItem} 即可判定——
 * 不需要再取 {@code WorldServer}、也不需要 {@code DimensionManager.getWorld}。</p>
 *
 * <p><b>方法签名要写全。</b>{@code onMessage} 在字节码里有两个：泛型擦除后的桥接
 * {@code onMessage(IMessage, MessageContext)}（javap 第二处）与这个具体重载。只写名字会让
 * {@code require = 1} 在桥接方法上落空，所以这里用完整描述符把注入点钉在一个方法上。</p>
 *
 * <p><b>{@code require = 1}</b>：{@code onMessage} 里那次 {@code completeScan} 是唯一一处
 * （反编译源码 {@code :73}，javap 常量池 #78 / 偏移 91），目标一改名就启动期大声失败。</p>
 */
@Pseudo
@Mixin(targets = "thaumcraft.common.lib.network.playerdata.PacketScannedToServer", remap = false)
public abstract class PeScannedToServerDiskMixin {

    @Redirect(method = "onMessage(Lthaumcraft/common/lib/network/playerdata/PacketScannedToServer;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
        at = @At(value = "INVOKE",
            target = "Lthaumcraft/common/lib/research/ScanManager;completeScan(Lnet/minecraft/entity/player/EntityPlayer;Lthaumcraft/api/research/ScanResult;Ljava/lang/String;)Z"),
        require = 1)
    private boolean pe$scanDiskContents(EntityPlayer player, ScanResult scan, String prefix) {
        // 原调用照旧执行，返回值原样还回去：这一次扫描本身的行为一点没变。
        boolean scanned = ScanManager.completeScan(player, scan, prefix);
        try {
            // 同客户端那条：不看 scanned。服务端拿到的 ScanResult 里已经带着由包 entityid 取回的实体
            // （PacketScannedToServer.java:68-73），所以这里判的就是服务端这一侧真正被扫的那个 EntityItem。
            ItemStack target = scan != null && scan.type == 2 && scan.entity instanceof EntityItem
                ? ((EntityItem) scan.entity).getEntityItem() : null;
            boolean disk = target != null && target.getItem() instanceof ItemMatterCell;
            if (disk) PeThaumcraftScanLink.pe$scanDiskContents(player, target);
        } catch (Throwable t) {
            PEDiagnostics.note("[PEScan] server hook failed", t);
        }
        // 原值原样返回（这里原方法丢弃了这个值，但仍不改语义）。
        return scanned;
    }
}
