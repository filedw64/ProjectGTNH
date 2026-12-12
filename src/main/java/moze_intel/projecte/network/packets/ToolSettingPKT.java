package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 手持工具面板里翻一个开关：动哪一项、翻一次。
 *
 * <p>包里不带物品：服务端自己读玩家手上那件，再让设置项用 {@link ToolSetting#appliesTo} 判断"这条是不是它的"。
 * 所以伪造包既改不到别人背包里的工具，也改不动不属于该项的物品。</p>
 *
 * <p>数值项不许走这个包（{@code type != TOGGLE} 直接丢包），改值走 {@link ToolSettingValuePKT}。</p>
 */
public class ToolSettingPKT implements IMessage
{
	private int settingIndex;

	public ToolSettingPKT() {}

	public ToolSettingPKT(int settingIndex)
	{
		this.settingIndex = settingIndex;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		settingIndex = buf.readByte();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeByte(settingIndex);
	}

	public static class Handler implements IMessageHandler<ToolSettingPKT, IMessage>
	{
		@Override
		public IMessage onMessage(ToolSettingPKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final ToolSetting setting = ToolSetting.byIndex(message.settingIndex);

			if (setting == null || setting.type != ToolSetting.Type.TOGGLE)
				return null;

			final ItemStack held = player.getHeldItem();

			if (!setting.appliesTo(held))
				return null;

			setting.toggle(held);

			// 立刻把新 NBT 推回客户端：面板靠这次同步刷新，自己不做本地写入
			if (player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
