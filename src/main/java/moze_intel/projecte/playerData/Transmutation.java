package moze_intel.projecte.playerData;

import moze_intel.projecte.api.event.PlayerKnowledgeChangeEvent;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.emc.SimpleStack;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.KnowledgeSyncPKT;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.ItemHelper;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

public final class Transmutation {
	private static final List<ItemStack> CACHED_TOME_KNOWLEDGE = new ArrayList<>();

	public static void clearCache() {
		CACHED_TOME_KNOWLEDGE.clear();
	}

	public static void cacheFullKnowledge() {
		CACHED_TOME_KNOWLEDGE.clear();
		for (SimpleStack stack : EMCMapper.emc.keySet()) {
			if (!stack.isValid()) continue;
			ItemStack is = stack.toItemStack();
			if (is == null) continue;
			is.stackSize = 1;

			//Apparently items can still not have EMC if they are in the EMC map.
			if (EMCHelper.doesItemHaveEmc(is) && EMCHelper.getEmcValue(is) > 0)
				CACHED_TOME_KNOWLEDGE.add(is);
		}
	}

	public static List<ItemStack> getKnowledge(EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		return data.getKnowledge();
	}

	public static void addKnowledge(ItemStack stack, EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		if (!hasKnowledgeForStack(stack, player))
		{
			data.getKnowledge().add(stack);
			if (!player.worldObj.isRemote)
			{
				MinecraftForge.EVENT_BUS.post(new PlayerKnowledgeChangeEvent(player));
			}
		}
	}

	public static void removeKnowledge(ItemStack stack, EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		if (hasKnowledgeForStack(stack, player))
		{
			Iterator<ItemStack> iter = data.getKnowledge().iterator();

			while (iter.hasNext())
			{
				if (ItemStack.areItemStacksEqual(stack, iter.next()))
				{
					iter.remove();
					if (!player.worldObj.isRemote)
					{
						MinecraftForge.EVENT_BUS.post(new PlayerKnowledgeChangeEvent(player));
					}
					break;
				}
			}
		}
	}

	public static void setInputsAndLocks(ItemStack[] stacks, EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		data.setInputLocks(stacks);
	}

	public static ItemStack[] getInputsAndLock(EntityPlayer player)
	{
		ItemStack[] locks = TransmutationProps.getDataFor(player).getInputLocks();
		return Arrays.copyOf(locks, locks.length);
	}

	/**
	 * 奥术桌的 24 格附属库存。逐格深拷贝：只复制数组还不够，ItemStack 实例共享时容器把格子置 null
	 * 只是断开自己那份引用，玩家数据那份仍指向已经被取走的堆——异常存档或崩溃会把它再写回去，物品凭空翻倍。
	 */
	public static ItemStack[] getArcaneExtra(EntityPlayer player)
	{
		ItemStack[] extra = TransmutationProps.getDataFor(player).getArcaneExtra();
		ItemStack[] copy = new ItemStack[extra.length];
		for (int i = 0; i < extra.length; i++)
			copy[i] = extra[i] == null ? null : extra[i].copy();
		return copy;
	}

	public static void setArcaneExtra(ItemStack[] arcaneExtra, EntityPlayer player)
	{
		TransmutationProps.getDataFor(player).setArcaneExtra(arcaneExtra);
	}

	public static boolean hasKnowledgeForStack(ItemStack stack, EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		for (ItemStack s : data.getKnowledge())
		{
            if (EMCMapper.enableNBTprocess) {
                if (ItemHelper.areItemStacksEqual(s, stack)) {
                    return true;
                }
            }
            else {
                if (ItemHelper.basicAreStacksEqual(s, stack)) {
                    return true;
                }
            }
		}
		return false;
	}

	public static void setFullKnowledge(EntityPlayer player) {
		List<ItemStack> knowledge = TransmutationProps.getDataFor(player).getKnowledge();
		knowledge.clear();
		knowledge.addAll(CACHED_TOME_KNOWLEDGE);
		if (!player.worldObj.isRemote) {
			MinecraftForge.EVENT_BUS.post(new PlayerKnowledgeChangeEvent(player));
		}
	}

	public static void clearKnowledge(EntityPlayer player)
	{
		TransmutationProps data = TransmutationProps.getDataFor(player);
		data.getKnowledge().clear();
		if (!player.worldObj.isRemote)
		{
			MinecraftForge.EVENT_BUS.post(new PlayerKnowledgeChangeEvent(player));
		}
	}

	public static double getEmc(EntityPlayer player)
	{
		return TransmutationProps.getDataFor(player).getTransmutationEmc();
	}

	public static void setEmc(EntityPlayer player, double emc)
	{
		TransmutationProps.getDataFor(player).setTransmutationEmc(emc);
	}

	/**
	 * Send Knowledge Sync Packet to player.<br>
	 * Call at Server side.
	 * @param player The player sync Knowledge for
	 */
	public static void sync(EntityPlayer player)
	{
		PacketHandler.sendTo(new KnowledgeSyncPKT(TransmutationProps.getDataFor(player).saveForPacket()), (EntityPlayerMP) player);
		PELogger.logDebug("** SENT TRANSMUTATION DATA **");
	}

}
