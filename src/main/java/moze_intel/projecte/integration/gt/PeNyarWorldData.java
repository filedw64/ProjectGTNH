package moze_intel.projecte.integration.gt;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.util.Constants;

/**
 * <b>组网池的存档记录：一个频率一个池，一个记录管全部频率。</b>写法照抄 {@code PeBeeWorldData}——{@code extends
 * WorldSavedData}，挂在全局 {@link MapStorage} 上（{@code server.worldServers[0].mapStorage}，与
 * {@code MercurialClipboard} 同一个入口），{@code loadData}/{@code setData} 拿实例，每次写都 {@code markDirty()}。
 *
 * <p><b>为什么不是方块 NBT。</b>池按频率全局共享（{@link PeNyarNet}），属于"这个世界"，不属于任何一台方块：拆掉一台
 * 登记过它的方块，料必须还在。方块 NBT 做不到这件事——它随方块消失。</p>
 *
 * <p><b>只有一个实例。</b>{@link #pe$get()} 每次都问同一个 {@link MapStorage}，于是同一个世界在内存里只有这一份
 * {@code pe$pools}；{@link PeNyarNet#pe$pool(int)} 交给调用方的对象永远是这张表里的那一个，于是"同频同对象"成立。</p>
 *
 * <p><b>没有服务端就静默降级。</b>{@code MinecraftServer.getServer() == null}（客户端世界、还没启动、存档已卸载）时拿不到
 * {@link MapStorage}，此时用一份不落盘的记录顶上：{@link PeNyarNet} 的每个入口在那种环境下都能答话（读档前的自检、
 * 单元测试），只是什么都不会被写进存档。<b>它不会被提升成存档记录</b>——这条路径上建出来的池随着进程结束而消失，
 * 而真正的游戏里第一次 {@link PeNyarNet#pe$pool(int)} 就已经走的是存档记录。</p>
 */
public class PeNyarWorldData extends WorldSavedData {

    /** 存档文件名与 {@link MapStorage} 的键。 */
    public static final String PE_NAME = "projecte_nyar_pools";

    private static final String PE_TAG_POOLS = "pePools";
    private static final String PE_TAG_FREQ = "peFreq";
    private static final String PE_TAG_POOL = "pePool";

    /** 没有 {@link MapStorage} 时顶上的那份记录，见类注释。 */
    private static PeNyarWorldData PE_DETACHED;

    private final Map<Integer, PeNyarPool> pe$pools = new LinkedHashMap<>();

    // 1.7.10 的 MapStorage 反射实例化要走 (String) 构造器；无参那个是给直接 new 用的。
    public PeNyarWorldData() {
        this(PE_NAME);
    }

    public PeNyarWorldData(String name) {
        super(name);
    }

    /** 世界的那一份记录，<b>永不为 {@code null}</b>：拿不到存档就给不落盘的那份，见类注释。 */
    public static PeNyarWorldData pe$get() {
        MapStorage storage = null;
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null && server.worldServers.length > 0) {
            storage = server.worldServers[0].mapStorage;
        }
        if (storage == null) {
            if (PE_DETACHED == null) PE_DETACHED = new PeNyarWorldData(PE_NAME);
            return PE_DETACHED;
        }
        PeNyarWorldData data = (PeNyarWorldData) storage.loadData(PeNyarWorldData.class, PE_NAME);
        if (data == null) {
            data = new PeNyarWorldData(PE_NAME);
            storage.setData(PE_NAME, data);
        }
        return data;
    }

    /**
     * 这个频率的池，按需创建：第一次问到就建，之后问的永远是同一个对象。
     *
     * <p>空池会先在内存里占一个位置，直到被问到的东西真的存进去——{@link #writeToNBT} 会跳过仍然是空的池，所以
     * "只是打开过界面"不会往存档里塞垃圾。</p>
     */
    public PeNyarPool pe$pool(int freq) {
        PeNyarPool pool = pe$pools.get(freq);
        if (pool == null) {
            pool = new PeNyarPool();
            pe$pools.put(freq, pool);
        }
        return pool;
    }

    /**
     * 写盘：一个 {@link NBTTagList}，每项 = 频率 + 池（{@link PeNyarPool#pe$writeNBT}）。
     *
     * <p>仍然是空的池不写——{@code pe$pool(f)} 建出来的空壳不是数据。</p>
     */
    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList pools = new NBTTagList();
        for (Map.Entry<Integer, PeNyarPool> entry : pe$pools.entrySet()) {
            if (entry.getValue().pe$isEmpty()) continue;
            NBTTagCompound poolTag = new NBTTagCompound();
            entry.getValue().pe$writeNBT(poolTag);
            NBTTagCompound record = new NBTTagCompound();
            record.setInteger(PE_TAG_FREQ, entry.getKey().intValue());
            record.setTag(PE_TAG_POOL, poolTag);
            pools.appendTag(record);
        }
        tag.setTag(PE_TAG_POOLS, pools);
    }

    /**
     * 读盘：<b>读到已有池里，不重建池对象</b>，于是 {@link PeNyarNet#pe$pool(int)} 之前发给调用方的引用在本方法之后仍然
     * 指向同一个池；池自己的内容与白名单由 {@link PeNyarPool#pe$readNBT} 整体覆盖。
     */
    @Override
    public void readFromNBT(NBTTagCompound tag) {
        NBTTagList pools = tag.getTagList(PE_TAG_POOLS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < pools.tagCount(); index++) {
            NBTTagCompound record = pools.getCompoundTagAt(index);
            final int freq = PeNyarNet.pe$clamp(record.getInteger(PE_TAG_FREQ));
            if (freq <= 0) continue;
            pe$pool(freq).pe$readNBT(record.getCompoundTag(PE_TAG_POOL));
        }
    }
}
