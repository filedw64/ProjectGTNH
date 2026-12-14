package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;

import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.PeIndustrialPatternsPKT;

/**
 * <b>「非等价交换」那一页的数据源：一张<b>此刻正躺在某个工业转化桌样板区里</b>的样板的全局视图。</b>它不是档案：
 * 页面上出现的行，永远等于"当前处于工业态的那几座仓室此刻 27 格样板区里的样板"——放进去就出现，<b>拿走就消失</b>。
 *
 * <p><b>为什么不做持久化清单。</b>样板本身已经随方块自己的 NBT 存读（{@code MTEHatchProjectEBase#pe$saveSlots} /
 * {@code pe$loadSlots} + {@code NBT_INDUSTRIAL_PATTERNS}），再存一份"档案"就必然出现"存档说 A、槽位里是 B"的两套数据。
 * 所以本类只在服务端<b>推导</b>：读当前槽位 → 归一化 → 去重 → 广播；没有第二份样板数据，也就没有它过期的问题。</p>
 *
 * <p><b>这个存档数据只留登记信息。</b>{@link #pe$hatches} 记的是"哪些坐标上的仓室处于工业态"（维度 + 坐标），
 * 用于跨维度与重启之后找回；<b>样板内容一行都不进存档</b>。登记表是活的：推导时碰到那个位置已经不是这座仓室的行就删掉，
 * 仓室退出工业态时 {@link #pe$detach} 会把它整条删掉。区块/维度没加载的位置这一秒先跳过，登记保留（读不到不等于不在）。</p>
 *
 * <p><b>去重对"当前集合"做，不对历史做。</b>同一个样板在两个仓室、甚至同一个仓室的两次位置上都只出一行；去重键是归一化
 * （尺寸 1）之后的 {@code ItemStack.areItemStacksEqual}（含 NBT）。上限 {@value #PE_MAX_ROWS} 行只是包体保护：实时集合
 * 一般远小于它。</p>
 *
 * <p><b>客户端只留镜像。</b>包 handler 收完最后一片就整体换掉 {@link #PE_CLIENT_ROWS}，NEI 的页面构建读它；客户端不存
 * NBT、也不落盘。清单为空时 NEI 自己补那条「1 石头 → 1 石头」的展示行（它不进任何合成，也不在服务端存在）。</p>
 *
 * <p><b>为什么不需要刷新钩子。</b>NEI 每次查询都 {@code newInstance()} 一个 handler 并重建 {@code arecipes}，所以页面直接读
 * 实时镜像就够了。</p>
 */
public class PeIndustrialPatternBook extends WorldSavedData {

    /** 这份存档数据的名字；{@code world.mapStorage.loadData} 用它找回同一份。 */
    public static final String PE_DATA_NAME = "ProjectE_IndustrialPatterns";
    /** 存档格式版本，写进 NBT 的第一个键；不认识就当登记表为空（它会随各仓室的下一次工业态刷新重新长出来）。 */
    public static final int PE_VERSION = 1;
    /** 一次广播最多带多少行：实时集合的上限，保护包体与广播耗时，不是"留存上限"。 */
    public static final int PE_MAX_ROWS = 1024;
    /** 登记表最多记多少座仓室；防一份被写坏的存档把推导变成一次长扫描。 */
    public static final int PE_MAX_HATCHES = 256;

    /** 存档里那四个键：版本、登记表、登记项里的三个整数与维度。 */
    private static final String PE_TAG_VERSION = "Version";
    private static final String PE_TAG_HATCHES = "Hatches";
    private static final String PE_TAG_DIM = "Dim";
    private static final String PE_TAG_X = "X";
    private static final String PE_TAG_Y = "Y";
    private static final String PE_TAG_Z = "Z";
    /** 广播行里的样板：每项 {@code { Pattern: <ItemStack 的 NBTTagCompound> }}。 */
    private static final String PE_TAG_PATTERN = "Pattern";

    /**
     * 一片同步包带几行。一张编码样板最多自带 18 个堆的 NBT，而 MC 的包体安全线是 32 KB 量级：8 行一片时即便每行 4 KB
     * 也不会越线，同时 {@value #PE_MAX_ROWS} 行最多 128 片，仍在一次登录可以接受的量级。
     */
    private static final int PE_ROWS_PER_PART = 8;

    /** 客户端镜像：包 handler 收到最后一片时整体换掉内容，NEI 的页面构建读它。 */
    private static final List<ItemStack> PE_CLIENT_ROWS = new ArrayList<ItemStack>();
    /** 客户端正在拼的那一份；最后一片到达时整份搬进 {@link #PE_CLIENT_ROWS}。 */
    private static final List<ItemStack> PE_CLIENT_INCOMING = new ArrayList<ItemStack>();
    /** 客户端刚收下的片号，{@code -1} 表示"没有半份在拼"；断片就靠它对不上号来发现。 */
    private static int PE_CLIENT_PART = -1;

    /** 推导时"这个位置先不算"的空答案：维度/区块没加载、工业态缓存还没刷新、端口还没建出来。 */
    private static final ItemStack[] PE_NONE = new ItemStack[0];

    /** 登记表：只有位置，每项 {@code {dim, x, y, z}}，按登记顺序。样板内容一行都不在这里。 */
    private final List<int[]> pe$hatches = new ArrayList<int[]>();

    /** {@code mapStorage.loadData} 反射用的无参构造。 */
    public PeIndustrialPatternBook() {
        super(PE_DATA_NAME);
    }

    /** 首次登记时用的构造；名字恒为 {@link #PE_DATA_NAME}。 */
    public PeIndustrialPatternBook(String name) {
        super(name);
    }

    // ---------------------------------------------------------------- 存档：只有登记表

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        pe$hatches.clear();
        if (nbt == null) return;
        // 版本对不上就当空登记表：它是可再生的（每座仓室下一次工业态刷新会自己登记回来），而硬读未知格式只会读歪。
        if (nbt.getInteger(PE_TAG_VERSION) != PE_VERSION) return;
        final NBTTagList list = nbt.getTagList(PE_TAG_HATCHES, 10);
        for (int i = 0; i < list.tagCount() && pe$hatches.size() < PE_MAX_HATCHES; i++) {
            final NBTTagCompound entry = list.getCompoundTagAt(i);
            if (entry == null) continue;
            final int[] at = new int[] { entry.getInteger(PE_TAG_DIM), entry.getInteger(PE_TAG_X),
                entry.getInteger(PE_TAG_Y), entry.getInteger(PE_TAG_Z) };
            if (pe$find(at[0], at[1], at[2], at[3]) < 0) pe$hatches.add(at);
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        if (nbt == null) return;
        nbt.setInteger(PE_TAG_VERSION, PE_VERSION);
        final NBTTagList list = new NBTTagList();
        for (int i = 0; i < pe$hatches.size(); i++) {
            final int[] at = pe$hatches.get(i);
            if (at == null || at.length < 4) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(PE_TAG_DIM, at[0]);
            entry.setInteger(PE_TAG_X, at[1]);
            entry.setInteger(PE_TAG_Y, at[2]);
            entry.setInteger(PE_TAG_Z, at[3]);
            list.appendTag(entry);
        }
        nbt.setTag(PE_TAG_HATCHES, list);
    }

    // ---------------------------------------------------------------- 服务端：登记与推导

    /**
     * <b>这座仓室此刻起处于工业态</b>：把它的坐标记进登记表（幂等），然后按<b>所有</b>登记仓室当前的槽位内容重算整页并发给
     * 所有人。由 {@code MTEHatchProjectEBase#pe$refreshIndustrialMode} 在工业态翻开的同一秒调用，<b>端口必须已经建出来</b>
     * （没有端口就没有槽位可读），所以那边先 {@code pe$industrialPort()} 再进来。
     */
    public static void pe$attach(World world, int x, int y, int z) {
        if (!PeIndustrialTable.pe$enabled()) return;
        try {
            final PeIndustrialPatternBook book = pe$book();
            if (book == null) return;
            if (book.pe$enrol(world, x, y, z)) book.markDirty();
            // 整页重算走同一个出口（pe$broadcastAll）：登记表变了与槽位变了是同一件事——页面要按当前槽位重画。
            pe$broadcastAll();
        } catch (Throwable t) {
            // 一页 NEI 数据算不出来，不该让一次方块 tick 变成异常。
            PEDiagnostics.note("pe.industrial.attach", t);
        }
    }

    /**
     * <b>这座仓室退出了工业态</b>（桌被拆、配置关、本档不支持）：坐标从登记表里删掉，然后重算整页——它的样板立刻从页面上
     * 消失，但方块 NBT 里那 27 格一个都不动，桌放回来就再出现。
     */
    public static void pe$detach(World world, int x, int y, int z) {
        if (!PeIndustrialTable.pe$enabled()) return;
        try {
            final PeIndustrialPatternBook book = pe$book();
            if (book == null) return;
            if (book.pe$remove(world, x, y, z)) book.markDirty();
            pe$broadcastAll();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.detach", t);
        }
    }

    /**
     * 样板区某一次变化：与"进入工业态"是同一条路——登记位置（幂等，顺带自愈一次漏登记）+ 按当前槽位重算整页。
     *
     * <p>三个调用点覆盖了样板区的全部写口：{@code MTEHatchIndustrialPort#setInventorySlotContents}（人/漏斗/导出总线放入、
     * 换掉、清空）、同一类的 {@code decrStackSize}（玩家或 AE2 把样板<b>拿走</b>），以及
     * {@code MTEHatchIndustrialPort#pe$patternsChanged} 那一秒一次的兜底比较（任何绕开前两者的改写）。</p>
     */
    public static void pe$hatchChanged(World world, int x, int y, int z) {
        pe$attach(world, x, y, z);
    }

    /** 全量重发给所有玩家：用当前推导结果，不读任何历史。 */
    public static void pe$broadcastAll() {
        if (!PeIndustrialTable.pe$enabled()) return;
        try {
            final PeIndustrialPatternBook book = pe$book();
            if (book != null) pe$send(book.pe$derived(), null);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.broadcast", t);
        }
    }

    /** 登录时给一个玩家的全量；{@code PlayerEvents#onPlayerJoin} 的末尾一行就是它。 */
    public static void pe$syncTo(EntityPlayerMP player) {
        if (player == null || !PeIndustrialTable.pe$enabled()) return;
        try {
            final PeIndustrialPatternBook book = pe$book();
            if (book != null) pe$send(book.pe$derived(), player);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.sync", t);
        }
    }

    /**
     * 一片同步包到达：{@code part} 递增写客户端镜像，{@code parts} 的最后一片到达时整体换掉内容。包 handler 只调这一个
     * 方法，所以镜像的写法只有一份。
     */
    public static void pe$acceptPart(int part, int parts, NBTTagList rows) {
        if (part < 0 || parts <= 0 || part >= parts) return;
        if (part == 0) {
            PE_CLIENT_INCOMING.clear();
        } else if (part != PE_CLIENT_PART + 1) {
            // 断片（丢包、重登、两次全量交错）：丢掉半份等下一份全量，绝不把两代内容拼成一份。
            PE_CLIENT_INCOMING.clear();
            PE_CLIENT_PART = -1;
            return;
        }
        if (rows != null) {
            for (int i = 0; i < rows.tagCount(); i++) {
                final ItemStack row = pe$row(rows.getCompoundTagAt(i));
                if (row != null) PE_CLIENT_INCOMING.add(row);
            }
        }
        PE_CLIENT_PART = part;
        if (part != parts - 1) return;
        PE_CLIENT_ROWS.clear();
        PE_CLIENT_ROWS.addAll(PE_CLIENT_INCOMING);
        PE_CLIENT_INCOMING.clear();
        PE_CLIENT_PART = -1;
    }

    /** 客户端镜像（只读视图）；NEI 的页面构建与刷新都读它，服务端线程无关。 */
    public static List<ItemStack> pe$clientRows() {
        return Collections.unmodifiableList(PE_CLIENT_ROWS);
    }

    // ---------------------------------------------------------------- 推导

    /**
     * <b>当前整页</b>：遍历登记表，逐座仓室读它 27 格样板区里<b>此刻</b>的内容，归一化、跨仓室去重、截到
     * {@value #PE_MAX_ROWS} 行。
     *
     * <p>三种"读不到"的答案是不同的（见 {@link #pe$hatchPatterns}）：位置已经不是这座仓室 → 登记项删掉；维度/区块没加载、
     * 工业态缓存这一秒还没刷新、端口还没建 → 这一次跳过但<b>登记保留</b>，下一秒它自己会回来。</p>
     */
    private List<ItemStack> pe$derived() {
        boolean pruned = false;
        final List<ItemStack> rows = new ArrayList<ItemStack>();
        final Iterator<int[]> it = pe$hatches.iterator();
        while (it.hasNext()) {
            final int[] at = it.next();
            if (at == null || at.length < 4) {
                it.remove();
                pruned = true;
                continue;
            }
            final ItemStack[] slots;
            try {
                slots = pe$hatchPatterns(at[0], at[1], at[2], at[3]);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.industrial.derive", t);
                continue;
            }
            if (slots == null) {
                it.remove();
                pruned = true;
                continue;
            }
            for (int i = 0; i < slots.length; i++) {
                pe$addRow(rows, pe$normalise(slots[i]));
            }
        }
        // 删掉的登记项也要落盘，否则它下一轮又会从存档里长回来。
        if (pruned) markDirty();
        return rows;
    }

    /**
     * 一座仓室的样板区内容，三种答案：
     * <ul>
     * <li>数组（可能为空）——这个位置是这座仓室，内容就是它此刻的样板；</li>
     * <li>{@link #PE_NONE}——位置还在，但这一秒读不到（维度/区块没加载、工业态缓存未刷新、端口未建）：<b>登记保留</b>；</li>
     * <li>{@code null}——那个位置已经不是这座仓室了：<b>登记项删掉</b>。</li>
     * </ul>
     */
    private static ItemStack[] pe$hatchPatterns(int dim, int x, int y, int z) {
        final World world = pe$worldOf(dim);
        if (world == null || !world.blockExists(x, y, z)) return PE_NONE;
        final MTEHatchProjectEBase host = PEGTHatchGuiHandler.host(world, x, y, z);
        if (host == null) return null;
        if (!host.pe$industrialMode()) return PE_NONE;
        final MTEHatchIndustrialPort port = host.pe$industrialPortIfAny();
        return port == null || port.mInventory == null ? PE_NONE : port.mInventory;
    }

    /**
     * 那个维度当前加载着的那一个世界，没加载就是 {@code null}。扫 {@code worldServers} 而不是叫
     * {@code MinecraftServer#worldServerForDimension}：那一句会<b>创造一个还不存在的维度</b>，一条登记记录永远不该是加载世界的理由
     * （与 {@code NCProcessor#worldOf} 同一条口径）。
     */
    private static World pe$worldOf(int dim) {
        final MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return null;
        for (WorldServer world : server.worldServers) {
            if (world != null && world.provider.dimensionId == dim) return world;
        }
        return null;
    }

    /** 把一行并进当前页：归一化之后的相等即同一张样板（跨仓室去重），到 {@value #PE_MAX_ROWS} 就不再收。 */
    private static void pe$addRow(List<ItemStack> rows, ItemStack row) {
        if (row == null || rows.size() >= PE_MAX_ROWS) return;
        for (int i = 0; i < rows.size(); i++) {
            if (pe$sameRow(rows.get(i), row)) return;
        }
        rows.add(row);
    }

    // ---------------------------------------------------------------- 登记表

    /** 存档里的那一份登记表，第一次问的时候加载；{@code null} 表示还没有服务端（主菜单、尚未进入世界）。 */
    private static PeIndustrialPatternBook pe$book() {
        final MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers.length == 0) return null;
        // 所有维度共用这一个 MapStorage，取主世界那一份就是全局那一份（PeBeeWorldData#pe$get 同一口径）。
        final MapStorage storage = server.worldServers[0].mapStorage;
        if (storage == null) return null;
        final WorldSavedData stored = storage.loadData(PeIndustrialPatternBook.class, PE_DATA_NAME);
        if (stored instanceof PeIndustrialPatternBook) return (PeIndustrialPatternBook) stored;
        final PeIndustrialPatternBook book = new PeIndustrialPatternBook(PE_DATA_NAME);
        storage.setData(PE_DATA_NAME, book);
        return book;
    }

    /** 登记一座仓室；本来就已经登记过时答 {@code false}（调用方据此决定要不要 {@code markDirty}）。 */
    private boolean pe$enrol(World world, int x, int y, int z) {
        if (world == null || world.provider == null) return false;
        final int dim = world.provider.dimensionId;
        if (pe$find(dim, x, y, z) >= 0) return false;
        if (pe$hatches.size() >= PE_MAX_HATCHES) return false;
        pe$hatches.add(new int[] { dim, x, y, z });
        return true;
    }

    /** 注销一座仓室；本来就不在登记表里时答 {@code false}。 */
    private boolean pe$remove(World world, int x, int y, int z) {
        if (world == null || world.provider == null) return false;
        final int index = pe$find(world.provider.dimensionId, x, y, z);
        if (index < 0) return false;
        pe$hatches.remove(index);
        return true;
    }

    /** 这个坐标在登记表里的下标，没有就是 {@code -1}。 */
    private int pe$find(int dim, int x, int y, int z) {
        for (int i = 0; i < pe$hatches.size(); i++) {
            final int[] at = pe$hatches.get(i);
            if (at != null && at.length >= 4 && at[0] == dim && at[1] == x && at[2] == y && at[3] == z) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- 打包与广播

    /**
     * 把整页切片发出去：{@code only} 非空时只发给那一个玩家（登录同步），否则发给所有人。空页面也发一片，否则客户端会
     * 一直留着上一份镜像。
     */
    private static void pe$send(List<ItemStack> rows, EntityPlayerMP only) {
        final List<ItemStack> source = rows == null ? Collections.<ItemStack>emptyList() : rows;
        final int total = source.size();
        final int parts = Math.max(1, (total + PE_ROWS_PER_PART - 1) / PE_ROWS_PER_PART);
        for (int part = 0; part < parts; part++) {
            final NBTTagList slice = new NBTTagList();
            final int from = part * PE_ROWS_PER_PART;
            final int to = Math.min(total, from + PE_ROWS_PER_PART);
            for (int i = from; i < to; i++) {
                final ItemStack row = source.get(i);
                if (row == null) continue;
                final NBTTagCompound entry = new NBTTagCompound();
                final NBTTagCompound value = new NBTTagCompound();
                row.writeToNBT(value);
                entry.setTag(PE_TAG_PATTERN, value);
                slice.appendTag(entry);
            }
            final PeIndustrialPatternsPKT packet = new PeIndustrialPatternsPKT(part, parts, slice);
            if (only == null) PacketHandler.sendToAll(packet);
            else PacketHandler.sendTo(packet, only);
        }
    }

    /** 一行 NBT 读回一张样板；尺寸归一化成 1，认不出的行答 {@code null}（读的一方跳过它，不猜）。 */
    private static ItemStack pe$row(NBTTagCompound entry) {
        if (entry == null || !entry.hasKey(PE_TAG_PATTERN)) return null;
        return pe$normalise(ItemStack.loadItemStackFromNBT(entry.getCompoundTag(PE_TAG_PATTERN)));
    }

    /** 尺寸 1 的副本；这是"同一张样板"的唯一口径，去重与打包用的都是它。 */
    private static ItemStack pe$normalise(ItemStack pattern) {
        if (pattern == null || pattern.getItem() == null) return null;
        final ItemStack one = pattern.copy();
        one.stackSize = 1;
        return one;
    }

    /** 两行是不是同一张样板：物品、损伤、尺寸与 NBT 全参与（尺寸已归一化，所以比较不会因数量不同而失败）。 */
    private static boolean pe$sameRow(ItemStack a, ItemStack b) {
        if (a == null || b == null) return a == b;
        return ItemStack.areItemStacksEqual(a, b);
    }
}
