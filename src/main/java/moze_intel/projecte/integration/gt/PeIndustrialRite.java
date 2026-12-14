package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;

import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.PeIndustrialRitePKT;

/**
 * <b>「这个存档看过那场仪式没有」——一个存档一个布尔，别的什么都没有。</b>第一次在工业态下打开泛银河天界仓室时，服务端给
 * 那一个玩家下发 {@link PeIndustrialRitePKT}，客户端的镜头据此播放；玩家点过任一个选择（{@link #PE_TAG_SEEN} 落盘）之后，
 * <b>这个存档再也不会播第二次</b>。
 *
 * <p><b>为什么是第二份存档数据，而不是塞进 {@code PeIndustrialPatternBook}。</b>那个类现在是样板页的活映射（登记表 +
 * 推导 + 广播），它的每一条写入路径都在"当前槽位"这条链上；一个与样板毫无关系的一次性布尔混进去，只会让那边每一处
 * {@code markDirty} 都要问一句"我动的是哪一半"。两份数据、两个 {@code mapStorage} 键，各自只回答自己的问题。</p>
 *
 * <p><b>三个选项效果完全相同。</b>{@link #pe$chosen} 把传来的选项号只当诊断信息：不判断是哪一句、不做分支、不给任何
 * 奖励或代价。它的全部工作就是"永久标记这个存档"。</p>
 *
 * <p><b>存哪里。</b>与样板页同一口径：{@code worldServers[0].mapStorage} 在所有维度上都是同一份，且随存档落盘；所以
 * 主世界开一次、下界再开，看到的还是"已经看过"。</p>
 */
public class PeIndustrialRite extends WorldSavedData {

    /** 这份存档数据的名字；{@code world.mapStorage.loadData} 用它找回同一份。 */
    public static final String PE_DATA_NAME = "ProjectE_IndustrialRite";
    /** 存档格式版本；不认识就当"还没看过"（它最多让这个存档多播一次镜头，不会丢任何东西）。 */
    public static final int PE_VERSION = 1;

    private static final String PE_TAG_VERSION = "Version";
    private static final String PE_TAG_SEEN = "Seen";

    /** 这个存档有没有看过那场仪式。 */
    private boolean pe$seen;

    /** {@code mapStorage.loadData} 反射用的无参构造。 */
    public PeIndustrialRite() {
        super(PE_DATA_NAME);
    }

    /** 首次登记时用的构造；名字恒为 {@link #PE_DATA_NAME}。 */
    public PeIndustrialRite(String name) {
        super(name);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        pe$seen = nbt != null && nbt.getInteger(PE_TAG_VERSION) == PE_VERSION && nbt.getBoolean(PE_TAG_SEEN);
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        if (nbt == null) return;
        nbt.setInteger(PE_TAG_VERSION, PE_VERSION);
        nbt.setBoolean(PE_TAG_SEEN, pe$seen);
    }

    /**
     * <b>服务端查询：这个存档看过仪式没有。</b>没有服务端（主菜单、单人还没进存档）答 {@code false}——那不是一个错误，
     * 只是"还没有存档可问"。任何异常也答 {@code false}：一个镜头标记不该让调用方进异常路径。
     */
    public static boolean pe$seen() {
        try {
            final PeIndustrialRite rite = pe$data();
            return rite != null && rite.pe$seen;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.rite.query", t);
            return false;
        }
    }

    /**
     * 第一次打开工业窗口时的那一包：<b>只有没看过才发</b>，所以看过一次的存档此后每次开窗都是零流量。
     *
     * <p>由 {@code PeIndustrialTable#pe$tryOpen} 在 {@code openGui} 之前调用。两包走的不是同一个网络通道，到达顺序没有保证，
     * 所以客户端那一侧必须能容忍"窗口先到、标志后到"（见 {@code PeIndustrialTable#pe$ritePending()}）。</p>
     */
    public static void pe$offer(EntityPlayerMP player) {
        if (player == null || !PeIndustrialTable.pe$enabled()) return;
        try {
            final PeIndustrialRite rite = pe$data();
            if (rite == null || rite.pe$seen) return;
            PacketHandler.sendTo(new PeIndustrialRitePKT(), player);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.rite.offer", t);
        }
    }

    /**
     * 客户端说"玩家点了一个选项"：<b>永久标记这个存档</b>然后收工。{@code choice} 三个值效果完全一样，所以它<b>不参与任何
     * 判断</b>（只留给将来可能的分支，用户明确要求三个按钮是纯风味），这里一个字都不按它分叉。
     */
    public static void pe$chosen(int choice) {
        try {
            final PeIndustrialRite rite = pe$data();
            if (rite == null || rite.pe$seen) return;
            rite.pe$seen = true;
            rite.markDirty();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.rite.chosen", t);
        }
    }

    /** 存档里的那一份，第一次问的时候加载；{@code null} 表示还没有服务端。 */
    private static PeIndustrialRite pe$data() {
        final MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers.length == 0) return null;
        // 所有维度共用这一个 MapStorage，取主世界那一份就是全局那一份（PeIndustrialPatternBook#pe$book 同一口径）。
        final MapStorage storage = server.worldServers[0].mapStorage;
        if (storage == null) return null;
        final WorldSavedData stored = storage.loadData(PeIndustrialRite.class, PE_DATA_NAME);
        if (stored instanceof PeIndustrialRite) return (PeIndustrialRite) stored;
        final PeIndustrialRite rite = new PeIndustrialRite(PE_DATA_NAME);
        storage.setData(PE_DATA_NAME, rite);
        return rite;
    }
}
