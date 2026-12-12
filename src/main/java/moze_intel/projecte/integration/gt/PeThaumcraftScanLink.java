package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import moze_intel.projecte.integration.Integration;
import moze_intel.projecte.integration.ae2.MatterDiskStorage;
import thaumcraft.api.research.ScanResult;
import thaumcraft.common.lib.research.ScanManager;

/**
 * 开阳 ME 磁盘被魔导透镜扫到一次，就把盘里每个物品各自的扫描结果也记下来。
 *
 * <p><b>为什么是这一层。</b>两个调用方，都在 {@code @Pseudo} 注入成功时才存在：客户端的
 * {@code PeThaumometerDiskMixin}（{@code ItemThaumometer#onUsingTick} 里那次 {@code completeScan}，
 * 它整段只在客户端跑）与服务端的 {@code PeScannedToServerDiskMixin}（{@code PacketScannedToServer#onMessage}
 * 里那次 {@code completeScan}）。本类里写满了 {@code thaumcraft.common.lib.research.ScanManager} 与
 * {@code thaumcraft.api.research.ScanResult} 这类神秘时代类型，所以它自己不能被无条件加载——没装神秘时代时
 * 它不是任何 mixin 的被调对象，一个字节都不会被读进来
 * （{@link Integration#thaumcraft} 的首行门控是第二道保险，不是第一道）。</p>
 *
 * <p><b>两侧分工，以及为什么不发包。</b>服务端那一次才是权威的：{@code ScanManager.completeScan} 里更新源质池、
 * 发知识同步包的那一段带 {@code !player.worldObj.isRemote} 前提（{@code ScanManager.java:441}），
 * 它 {@code :455} 调的 {@code checkAndSyncAspectKnowledge} 直接
 * {@code sendTo(…, (EntityPlayerMP) player)}（{@code :475} 发 {@code PacketAspectDiscovery}、
 * {@code :489} 发 {@code PacketAspectPool}），扫描记录本身由 {@code :406} / {@code :422} 的
 * {@code completeScannedObject} 写进服务端 ResearchManager。所以本类<b>一个包都不发</b>：
 * 知识同步是神秘时代在服务端 {@code completeScan} 内部完成的。客户端那一次只给玩家即时反馈——
 * 同一个方法在客户端走不到上面那段，也强转不成 {@code EntityPlayerMP}。</p>
 *
 * <p><b>有界批处理。</b>整盘展开跑在网络包线程里，所以每次调用最多新记下 {@link #PE_SCAN_BATCH} 个物品
 * （为什么是 64、为什么不做队列、再扫一次如何接着继续，都写在那个常量的注释里）。撞上限时诊断行带 {@code >=}，
 * 说明这一盘还有剩余、再扫一次就会继续。</p>
 *
 * <p><b>为什么从物品本身枚举。</b>{@code MatterDiskStorage} 按磁盘 NBT 里的 UUID 把内容存在世界数据里，
 * 所以不需要把磁盘放进驱动器：{@code MatterDiskStorage.current()} 拿到存档数据，{@code disk(disk)} 拿到
 * 那份 UUID 的记录。{@code MatterCellInventory} 走的是同一条路（它自己在 {@code :27-29} 就是这么取内容的），
 * 本类少建一层 {@code IMEInventory} 和它的 {@code ISaveProvider}，因为这里只读、不注入也不抽取。
 * {@code current()} 在「不加载 / 已卸载 / 客户端世界」三种情况下按约定返回 null
 * （{@code MatterDiskStorage.java:27-39}），所以下面必须判空。</p>
 *
 * <p><b>为什么只取 ITEMS 通道。</b>魔导透镜的对象是物品，流体源质不是它能记录的东西；
 * {@code Disk#list(StorageChannel)} 两个通道各有一张表（{@code MatterDiskStorage.java:102-106}），
 * 这里只要物品那张。</p>
 *
 * <p><b>为什么不需要 AspectList。</b>{@code ScanResult} 的构造器只有
 * {@code (byte type, int blockId, int blockMeta, Entity entity, String phenomena)} 一个
 * （{@code ScanResult.java:12}），源质表是 {@code ScanManager.completeScan} 自己按
 * {@code Item.getItemById(scan.id)} + {@code scan.meta} 现算的（{@code ScanManager.java:397-398}），
 * 所以 {@code getScanAspects} / {@code ThaumcraftApiHelper.getObjectAspects} 一个都不需要——
 * 传进来的 AspectList 没有地方可放，自己算一份还会和 {@code completeScan} 内部的 groupedObjectTags
 * 归并（{@code ScanManager.java:393-395}）走岔。</p>
 *
 * <p><b>失败方式。</b>整段包在 {@code try/catch (Throwable)} 里：这条链路是从
 * {@code ItemThaumometer#onUsingTick} 中间伸出来的，任何异常漏回去都会打断原版扫描流程。异常只进
 * {@link PEDiagnostics}，{@code gt_hatch.cfg: diagnostics=false} 时完全静默。</p>
 */
public final class PeThaumcraftScanLink {

    /**
     * 每次调用最多<b>新记下</b>多少个物品（已扫过的不占配额）。
     *
     * <p>为什么是 64：一次 {@code completeScan} 在服务端至少写一次 ResearchManager、还可能连发
     * {@code PacketAspectDiscovery} 与 {@code PacketAspectPool}（{@code ScanManager.java:475}/{@code :489}），
     * 而这条链路跑在网络包线程里——整盘上千种就是上千次串行写+发包，一个 tick 里做完会直接卡住甚至撞看门狗。
     * 64 让常见盘（几十种）一次扫完，海量盘则拆成若干次，每次的突发量有上界。</p>
     *
     * <p>为什么不做队列 / 不用 tick hook：那两者都要在"包线程返回之后"还活着地记住"这个玩家扫了这个盘还有哪一段没做"，
     * 也就是要新存档键 + 新状态机，改动面比这条缝大一个量级。而这里天然可续：已扫过的物品
     * {@code hasBeenScanned} 会廉价地跳过且不占配额，玩家再扫一次盘，就从上次停下的地方接着往后续。</p>
     */
    private static final int PE_SCAN_BATCH = 64;

    private PeThaumcraftScanLink() {}

    /**
     * 把 {@code disk} 里每个物品（只取物品通道）当成一次独立扫描交给神秘时代记下来。
     *
     * <p>对每个物品按 {@code hasBeenScanned → isValidScanTarget → completeScan} 的顺序问一遍，前缀用魔导透镜
     * 自己的 {@code "@"}（{@code ItemThaumometer.java:150}）；{@code completeScan} 返回 true 才算真的新记下一条。</p>
     *
     * <p>每次调用最多新记下 {@link #PE_SCAN_BATCH} 个：已扫过的照旧廉价跳过、不占配额，配额只数"真的新记下来"的那几次；
     * 撞上上限就收手，剩下的留给玩家再扫一次（已扫过的会被跳过，于是自然接着上次停的地方继续）。</p>
     *
     * @param player 正在用透镜的玩家，非 null
     * @param disk   被扫到的开阳 ME 磁盘，非 null；内容来自 {@link MatterDiskStorage}，不读它的 NBT
     */
    public static void pe$scanDiskContents(EntityPlayer player, ItemStack disk) {
        if (!Integration.thaumcraft) return;
        if (player == null || disk == null) return;
        int seen = 0;
        int already = 0;
        int unscanned = 0;
        int newly = 0;
        boolean capped = false;
        try {
            MatterDiskStorage storage = MatterDiskStorage.current();
            if (storage == null) {
                // 专用服务器上的客户端：盘的内容在服务端的世界数据里，这一侧够不到。记一行，别装作扫过。
                // 区分调用侧：服务端还拿不到存档数据说明真出了问题，客户端拿不到才是常态。
                PEDiagnostics.mark("[PEScan] disk scan skipped: storage not reachable on "
                    + (player.worldObj != null && player.worldObj.isRemote ? "client" : "server"));
                return;
            }
            IItemList contents = storage.disk(disk).list(StorageChannel.ITEMS);
            if (contents == null) return;
            for (Object entry : contents) {
                if (!(entry instanceof IAEItemStack)) continue;
                ItemStack stack = ((IAEItemStack) entry).getItemStack();
                if (stack == null || stack.getItem() == null) continue;
                seen++;
                // 与魔导透镜扫方块时构造 item 型 ScanResult 的方式一致（ItemThaumometer.java:105）。
                ScanResult scan = new ScanResult((byte) 1, Item.getIdFromItem(stack.getItem()), stack.getItemDamage(), null, "");
                if (ScanManager.hasBeenScanned(player, scan)) {
                    already++;
                    continue;
                }
                unscanned++;
                // 配额只数"真的新记下来"的那几次；到顶立刻收手，剩余部分留给玩家再扫一次。
                if (newly >= PE_SCAN_BATCH) {
                    capped = true;
                    break;
                }
                if (!ScanManager.isValidScanTarget(player, scan, "@")) continue;
                if (ScanManager.completeScan(player, scan, "@")) newly++;
            }
        } catch (Throwable t) {
            // 一条都不许往上抛：调用点就在神秘时代自己的方法体里（透镜的 onUsingTick / 扫描包的 onMessage）。
            PEDiagnostics.note("[PEScan] disk scan failed", t);
        }
        // 撞上上限时 seen/unscanned 只是"走到哪儿算到哪儿"，所以两处计数都写成下界：
        // 为了一个准确数字再空跑一遍全盘，正是这条批处理要躲开的那种停顿。
        PEDiagnostics.mark("[PEScan] disk scanned: types=" + (capped ? ">=" : "") + seen
            + " newly=" + newly + " batch=" + PE_SCAN_BATCH
            + " remaining=" + (capped ? ">=" : "") + (unscanned - newly));
    }
}
