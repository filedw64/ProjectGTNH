package moze_intel.projecte.utils.mercurial;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 剪贴板存档：剪切掉的方块已经真的从世界里消失，玩家掉线后剪贴板再丢就等于方块永久丢失
 */
public class MercurialClipboardStore extends WorldSavedData {
	public static final String NAME = "projecte_mercurial_clipboards";

	private static final String TAG_PLAYERS = "Players";
	private static final String TAG_PLAYER_ID = "Id";
	private static final String TAG_SIZE_X = "SizeX";
	private static final String TAG_SIZE_Y = "SizeY";
	private static final String TAG_SIZE_Z = "SizeZ";
	private static final String TAG_BLOCKS = "Blocks";
	private static final String TAG_BLOCK_NAME = "Name";
	private static final String TAG_BLOCK_META = "Meta";
	private static final String TAG_BLOCK_X = "X";
	private static final String TAG_BLOCK_Y = "Y";
	private static final String TAG_BLOCK_Z = "Z";
	private static final String TAG_BLOCK_EMC = "Emc";
	private static final String TAG_BLOCK_TE = "Te";

	// 存档里最多保留这么多玩家的剪贴板：单人最多 32768 条方块，无上限会让存档无界增长
	private static final int MAX_PERSISTED = 64;

	private final Map<UUID, ClipboardData> clipboards = new HashMap<>();
	// 玩家 UUID -> 最近一次读写时间，只用于淘汰；不落盘，重启后按读档顺序重建基线
	private final Map<UUID, Long> lastAccess = new HashMap<>();

	// 1.7.10 的 MapStorage 用 (String) 构造反射实例化，无参构造给手动 new 用
	public MercurialClipboardStore() { this(NAME); }

	public MercurialClipboardStore(String name) { super(name); }

	public ClipboardData get(UUID playerId) {
		ClipboardData data = clipboards.get(playerId);
		if (data != null) {
			lastAccess.put(playerId, System.currentTimeMillis());
		}
		return data;
	}

	public void put(UUID playerId, ClipboardData data) {
		if (playerId == null || data == null || data.blocks.isEmpty()) return;
		clipboards.put(playerId, data);
		lastAccess.put(playerId, System.currentTimeMillis());
		prune();
		markDirty();
	}

	public void remove(UUID playerId) {
		lastAccess.remove(playerId);
		if (clipboards.remove(playerId) != null) {
			markDirty();
		}
	}

	// 超容量时逐个淘汰最久未访问的条目；条目数上限才 65，O(n) 扫描足够，不必再引入额外结构
	private void prune() {
		while (clipboards.size() > MAX_PERSISTED) {
			UUID oldest = null;
			long oldestTime = Long.MAX_VALUE;
			for (UUID id : clipboards.keySet()) {
				Long time = lastAccess.get(id);
				long accessed = time == null ? Long.MIN_VALUE : time;
				if (accessed < oldestTime) {
					oldestTime = accessed;
					oldest = id;
				}
			}
			if (oldest == null) return;
			clipboards.remove(oldest);
			lastAccess.remove(oldest);
		}
	}

	@Override
	public void writeToNBT(NBTTagCompound tag) {
		NBTTagList players = new NBTTagList();
		for (Map.Entry<UUID, ClipboardData> entry : clipboards.entrySet()) {
			ClipboardData data = entry.getValue();
			NBTTagCompound playerTag = new NBTTagCompound();
			playerTag.setString(TAG_PLAYER_ID, entry.getKey().toString());
			playerTag.setInteger(TAG_SIZE_X, data.sizeX);
			playerTag.setInteger(TAG_SIZE_Y, data.sizeY);
			playerTag.setInteger(TAG_SIZE_Z, data.sizeZ);

			NBTTagList blocks = new NBTTagList();
			for (ClipboardData.BlockInfo info : data.blocks) {
				// 落盘只认注册名，匿名方块读档时必然还原不出来，干脆不写
				String blockName = Block.blockRegistry.getNameForObject(info.block);
				if (blockName == null) continue;

				NBTTagCompound blockTag = new NBTTagCompound();
				blockTag.setString(TAG_BLOCK_NAME, blockName);
				blockTag.setInteger(TAG_BLOCK_META, info.meta);
				blockTag.setInteger(TAG_BLOCK_X, info.localX);
				blockTag.setInteger(TAG_BLOCK_Y, info.localY);
				blockTag.setInteger(TAG_BLOCK_Z, info.localZ);
				blockTag.setDouble(TAG_BLOCK_EMC, info.emcCost);
				if (info.nbt != null) {
					blockTag.setTag(TAG_BLOCK_TE, info.nbt);
				}
				blocks.appendTag(blockTag);
			}
			playerTag.setTag(TAG_BLOCKS, blocks);
			players.appendTag(playerTag);
		}
		tag.setTag(TAG_PLAYERS, players);
	}

	@Override
	public void readFromNBT(NBTTagCompound tag) {
		clipboards.clear();
		lastAccess.clear();
		NBTTagList players = tag.getTagList(TAG_PLAYERS, Constants.NBT.TAG_COMPOUND);
		for (int i = 0; i < players.tagCount(); i++) {
			NBTTagCompound playerTag = players.getCompoundTagAt(i);
			UUID playerId;
			try {
				playerId = UUID.fromString(playerTag.getString(TAG_PLAYER_ID));
			} catch (IllegalArgumentException e) {
				// 存档里的 UUID 坏了只丢掉这一条，不能让一份剪贴板读失败拖垮整个世界加载
				continue;
			}

			ClipboardData data = new ClipboardData(playerTag.getInteger(TAG_SIZE_X), playerTag.getInteger(TAG_SIZE_Y), playerTag.getInteger(TAG_SIZE_Z));
			NBTTagList blocks = playerTag.getTagList(TAG_BLOCKS, Constants.NBT.TAG_COMPOUND);
			for (int j = 0; j < blocks.tagCount(); j++) {
				NBTTagCompound blockTag = blocks.getCompoundTagAt(j);
				Block block = Block.getBlockFromName(blockTag.getString(TAG_BLOCK_NAME));
				// 方块所属模组被卸载后注册名解析为 null：跳过这一条，其余方块照常恢复
				if (block == null) continue;

				NBTTagCompound teNbt = blockTag.hasKey(TAG_BLOCK_TE) ? blockTag.getCompoundTag(TAG_BLOCK_TE) : null;
				data.addBlock(block, blockTag.getInteger(TAG_BLOCK_META), teNbt,
					blockTag.getInteger(TAG_BLOCK_X), blockTag.getInteger(TAG_BLOCK_Y), blockTag.getInteger(TAG_BLOCK_Z),
					blockTag.getDouble(TAG_BLOCK_EMC));
			}

			if (!data.blocks.isEmpty()) {
				clipboards.put(playerId, data);
			}
		}

		// 旧存档可能带着超量数据，统一打一个基线时间戳后再按容量裁一次
		long now = System.currentTimeMillis();
		for (UUID id : clipboards.keySet()) {
			lastAccess.put(id, now);
		}
		prune();
	}
}
