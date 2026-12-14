package moze_intel.projecte.playerData;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.PELogger;
import moze_intel.projecte.utils.ItemHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.IExtendedEntityProperties;
import net.minecraftforge.common.util.Constants;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class TransmutationProps implements IExtendedEntityProperties {
	private final EntityPlayer player;

	private double transmutationEmc;
	private final List<ItemStack> knowledge = new ArrayList<>();
	private ItemStack[] inputLocks = new ItemStack[9];
	// 长度 = ArcaneExtraInventory.MELT_COUNT + 页数 × STORAGE_COUNT：0..3 熔炼槽、4 起是存储区，
	// 存储区现在是多页的，所以这个数组只保证「至少一页」（24 格 = 旧存档长度）
	private ItemStack[] arcaneExtra = new ItemStack[24];
	public static final String PROP_NAME = "ProjectETransmutation";

	public static void register(EntityPlayer player) {
		player.registerExtendedProperties(PROP_NAME, new TransmutationProps(player));
	}

	public static TransmutationProps getDataFor(EntityPlayer player) {
		return (TransmutationProps) player.getExtendedProperties(PROP_NAME);
	}

	public TransmutationProps(EntityPlayer player) {
		this.player = player;
	}

	public ItemStack[] getInputLocks() {
		return inputLocks;
	}

	public void setInputLocks(ItemStack[] inputLocks) {
		this.inputLocks = inputLocks;
	}

	public ItemStack[] getArcaneExtra() {
		return arcaneExtra;
	}

	public void setArcaneExtra(ItemStack[] arcaneExtra) {
		this.arcaneExtra = arcaneExtra;
	}

	protected double getTransmutationEmc() {
		return transmutationEmc;
	}

	protected void setTransmutationEmc(double transmutationEmc) {
		this.transmutationEmc = transmutationEmc;
	}

	protected List<ItemStack> getKnowledge() {
		pruneStaleKnowledge();
		return knowledge;
	}

	/**
	 * 读盘时解析不出来的知识条目（物品 id 在当前注册表里已不存在）。
	 *
	 * <p>1.7.10 的 {@link ItemStack#loadItemStackFromNBT} 在 item id 解析不到时返回 {@code null}，
	 * 原实现直接 {@code continue} 丢掉——<b>永久丢失</b>，且盘上的数据在下次保存时就没了。
	 * 2026-11-26 实测事故：932 条读成 226 条，EMC 表同期是增长的（29620→30157），
	 * 说明丢的不是"没价值的物品"，而是"解析不到的物品"。</p>
	 *
	 * <p>所以把这类条目的原始 NBT 原样留住，保存时再写回去：这样模组装回来 / id 恢复后
	 * 知识能自己长回来，也不会因为一次读盘就把存档里的数据抹平。</p>
	 */
	private final List<NBTTagCompound> unresolvedKnowledge = new ArrayList<>();

	private void pruneDuplicateKnowledge() {
		ItemHelper.compactItemListIgnoreStacksize(knowledge);
		for (ItemStack s : knowledge) {
			if (s.stackSize > 1)
				s.stackSize = 1;
		}
	}

	/**
	 * 剪掉「当前 EMC 表里没有值」的知识条目。
	 *
	 * <p><b>这是破坏性操作</b>（`knowledge.removeIf` 直接改内存列表，随后落盘），而它的判据是
	 * 运行期 EMC 表。2026-11-26 实测过一次事故：玩家 knowledge 从 932 条掉到 230 条，
	 * 而当时 EMC 表规模是增长的（29620→30157），事后无从判断是哪一批、为什么被剪——
	 * 因为原实现<b>删了什么都不记录</b>。</p>
	 *
	 * <p>删掉的条目<b>写日志并完整落盘</b>（日志打前 8 个 id/damage + 总数，清单进 dump 文件），
	 * 下次出事有据可查——这是唯一保留的护栏，它不改变剪枝行为。</p>
	 */
	private void pruneStaleKnowledge() {
		// 2026-11-27 更正：这里原先写着「实测一个存档在数次启动里从 932 条掉到 215 条」，
		// 那条结论是误判——当时回档回错了文件（以为知识在存档目录的 player 文件夹里，
		// 实际持久化在玩家 NBT / level.dat 一侧），所以掉的是"回档回丢的"，不是剪枝剪掉的。
		// 判据始终是运行期 EMC 表，没有证据表明它对正常存档会误杀。
		if (!ProjectEConfig.pruneStaleKnowledgeOnSave) return;
		if (knowledge.isEmpty()) return;
		int before = knowledge.size();
		int stale = 0;
		StringBuilder sample = new StringBuilder();
		List<String> staleNames = new ArrayList<>();
		for (ItemStack is : knowledge) {
			if (is == null || EMCHelper.doesItemHaveEmc(is)) continue;
			stale++;
			if (is != null) {
				String name = String.valueOf(Item.itemRegistry.getNameForObject(is.getItem()))
					+ '#' + is.getItemDamage();
				staleNames.add(name);
				if (stale <= 8) sample.append('[').append(name).append(']');
			}
		}
		if (stale == 0) return;

		// 完整清单落盘：日志只打样本，出了问题需要"全部被剪条目"才能反查它们的 EMC 依赖链断在哪。
		// 追加写、每条一行，格式 `<modid:name>#<damage>`，方便 grep / 排序去重。
		dumpPrunedNames(staleNames);
		// 2026-11-27 按用户裁定拆掉「一轮删除超过 35% 就整轮跳过」的闸门：
		// 那条护栏的立论（932→215）已证实是回档误判，不再需要。
		PELogger.logInfo("EMC prune removed %d of %d knowledge entries. Sample: %s", stale, before, sample);
		knowledge.removeIf(itemStack -> itemStack == null || !EMCHelper.doesItemHaveEmc(itemStack));
	}

	/**
	 * 把本轮将被剪掉的知识条目全名追加进 `logs/projecte-pruned-knowledge.log`。
	 *
	 * <p>只写文件、不打聊天栏；失败静默（取证功能不能影响存档流程）。每轮一个
	 * `--- <时间戳> <数量> 条（本轮共 <总数>）` 分隔头，后面每行一个 `modid:name#damage`，
	 * 同一条目可能跨轮重复出现（没被真正删掉的那些），去重看 stamp 之外的集合即可。</p>
	 */
	private static void dumpPrunedNames(List<String> names) {
		try {
			File dir = new File("logs");
			if (!dir.isDirectory()) dir.mkdirs();
			File out = new File(dir, "projecte-pruned-knowledge.log");
			try (Writer w = new BufferedWriter(new OutputStreamWriter(
				new FileOutputStream(out, true), StandardCharsets.UTF_8))) {
				w.write("--- " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())
					+ " stale=" + names.size() + System.lineSeparator());
				for (String n : names) {
					w.write(n);
					w.write(System.lineSeparator());
				}
			}
		} catch (Throwable ignored) {
			// 取证失败不影响存档
		}
	}

	protected NBTTagCompound saveForPacket() {
		NBTTagCompound nbt = new NBTTagCompound();
		nbt.setDouble("transmutationEmc", transmutationEmc);

		pruneStaleKnowledge();
		NBTTagList knowledgeList = new NBTTagList();
		for (ItemStack is : knowledge) {
			knowledgeList.appendTag(is.writeToNBT(new NBTTagCompound()));
		}

		NBTTagList inputLockList = ItemHelper.toIndexedNBTList(inputLocks);
		nbt.setTag("knowledge", knowledgeList);
		nbt.setTag("inputlocks", inputLockList);
		return nbt;
	}

	public void readFromPacket(NBTTagCompound nbt) {
		transmutationEmc = nbt.getDouble("transmutationEmc");

		NBTTagList knowledgeList = nbt.getTagList("knowledge", Constants.NBT.TAG_COMPOUND);
		int length = knowledgeList.tagCount();
		knowledge.clear();
		for (int i = 0; i < length; i++) {
			ItemStack is = ItemStack.loadItemStackFromNBT(knowledgeList.getCompoundTagAt(i));
			if (is == null) continue;
			knowledge.add(is);
		}
		pruneDuplicateKnowledge();

		NBTTagList inputLockList = nbt.getTagList("inputlocks", Constants.NBT.TAG_COMPOUND);
		inputLocks = ItemHelper.copyIndexedNBTToArray(inputLockList, new ItemStack[9]);
	}

	@Override
	public void saveNBTData(NBTTagCompound playerData) {
		NBTTagCompound data = new NBTTagCompound();
		data.setDouble("transmutationEmc", transmutationEmc);

		pruneStaleKnowledge();
		NBTTagList knowledgeList = new NBTTagList();
		for (ItemStack is : knowledge) {
			knowledgeList.appendTag(is.writeToNBT(new NBTTagCompound()));
		}
		for (NBTTagCompound raw : unresolvedKnowledge) {
			knowledgeList.appendTag(raw);
		}

		NBTTagList inputLockList = ItemHelper.toIndexedNBTList(inputLocks);
		data.setTag("knowledge", knowledgeList);
		data.setTag("inputlock", inputLockList);
		data.setTag("arcaneextra", indexedList(arcaneExtra));
		playerData.setTag(PROP_NAME, data);
	}

	/**
	 * 带下标写法与 {@link ItemHelper#toIndexedNBTList} 相同，只是下标写成 int：
	 * 存储区已经是「页数 × 20」，最多 16 页 = 324 格，byte 下标一到 128 就回绕成负数，
	 * 读回来会指向负下标直接炸开（ArrayIndexOutOfBoundsException，进服即崩）。
	 * 读取侧两种下标都认（见 {@link #indexOf}），旧存档不用迁移。
	 */
	private static NBTTagList indexedList(ItemStack[] stacks) {
		NBTTagList list = new NBTTagList();
		for (int i = 0; i < stacks.length; i++) {
			if (stacks[i] == null) continue;
			NBTTagCompound entry = new NBTTagCompound();
			entry.setInteger("index", i);
			stacks[i].writeToNBT(entry);
			list.appendTag(entry);
		}
		return list;
	}

	/** 旧存档的下标是 byte，新存档是 int：两种都读，取非零的那个（下标 0 两种写法都得 0）。 */
	private static int indexOf(NBTTagCompound entry) {
		return Math.max(entry.getInteger("index"), entry.getByte("index"));
	}

	@Override
	public void loadNBTData(NBTTagCompound playerData) {
		NBTTagCompound data = playerData.getCompoundTag(PROP_NAME);
		transmutationEmc = data.getDouble("transmutationEmc");

		NBTTagList knowledgeList = data.getTagList("knowledge", Constants.NBT.TAG_COMPOUND);
		int length = knowledgeList.tagCount();
		int unresolved = 0;
		StringBuilder sample = new StringBuilder();
		for (int i = 0; i < length; i++) {
			NBTTagCompound entry = knowledgeList.getCompoundTagAt(i);
			ItemStack is = ItemStack.loadItemStackFromNBT(entry);
			if (is == null) {
				unresolved++;
				if (unresolved <= 8)
					sample.append("[id=").append(entry.getShort("id")).append(",dmg=")
						.append(entry.getShort("Damage")).append(']');
				unresolvedKnowledge.add(entry);
				continue;
			}
			knowledge.add(is);
		}
		PELogger.logInfo("Knowledge load: %d in NBT, %d resolved, %d unresolved%s", length, knowledge.size(), unresolved,
			unresolved > 0 ? " (kept as raw NBT, they will survive the next save). Sample: " + sample : "");
		pruneDuplicateKnowledge();

		NBTTagList inputLockList = data.getTagList("inputlock", Constants.NBT.TAG_COMPOUND);
		inputLocks = ItemHelper.copyIndexedNBTToArray(inputLockList, new ItemStack[9]);

		NBTTagList arcaneExtraList = data.getTagList("arcaneextra", Constants.NBT.TAG_COMPOUND);
		arcaneExtra = readIndexed(arcaneExtraList);
	}

	/**
	 * 读带下标的物品清单：长度按最大下标 + 1 算，至少 24（一页，旧存档就是这个长度）。
	 * 不复用 {@link ItemHelper#copyIndexedNBTToArray} —— 它只认 byte 下标、且对下标不做越界检查：
	 * 存储区已是「页数 × 20」，多页存档会被它全塞到第 0 格，或者在 128 格之后直接
	 * ArrayIndexOutOfBoundsException（进服即崩）。
	 */
	private static ItemStack[] readIndexed(NBTTagList list) {
		int slots = 24;
		for (int i = 0; i < list.tagCount(); i++)
			slots = Math.max(slots, indexOf(list.getCompoundTagAt(i)) + 1);

		ItemStack[] stacks = new ItemStack[slots];
		for (int i = 0; i < list.tagCount(); i++) {
			NBTTagCompound entry = list.getCompoundTagAt(i);
			int index = indexOf(entry);
			if (index < 0 || index >= slots) continue;
			stacks[index] = ItemStack.loadItemStackFromNBT(entry);
		}
		return stacks;
	}

	@Override
	public void init(Entity entity, World world) {}
}
