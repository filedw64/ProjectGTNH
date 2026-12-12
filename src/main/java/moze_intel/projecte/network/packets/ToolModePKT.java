package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.api.item.IModeSelectable;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 手持工具面板里点名跳到第 N 个模式。
 *
 * <p>{@link moze_intel.projecte.api.item.IModeChanger} 只有"下一个"，连按 N 次才能跳到第 N 个；面板上要直接点选，
 * 所以走这条包。越界由实现自己夹取（{@code setSelectableMode}），服务端这里只判"手上这件是不是能选模式的物品"。</p>
 *
 * <p>只有模式真的变了才同步背包：没变的那一次同步是白推的，而且会盖掉面板正在用的一帧数据。</p>
 */
public class ToolModePKT implements IMessage
{
	private int modeIndex;

	public ToolModePKT() {}

	public ToolModePKT(int modeIndex)
	{
		this.modeIndex = modeIndex;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		modeIndex = buf.readByte();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeByte(modeIndex);
	}

	public static class Handler implements IMessageHandler<ToolModePKT, IMessage>
	{
		@Override
		public IMessage onMessage(ToolModePKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final ItemStack held = player.getHeldItem();

			if (held == null || !(held.getItem() instanceof IModeSelectable))
				return null;

			final IModeSelectable selectable = (IModeSelectable) held.getItem();
			final int before = selectable.getSelectableMode(held);

			selectable.setSelectableMode(player, held, message.modeIndex);

			// 立刻把新模式推回客户端；模式没变就不必推
			if (selectable.getSelectableMode(held) != before && player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
