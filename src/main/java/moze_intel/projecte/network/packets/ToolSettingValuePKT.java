package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 手持工具面板里提交一个数值：把某一项改成键入的那个值。
 *
 * <p>客户端只发"哪一项、想改成多少"，夹取全在服务端（{@link ToolSetting#setValue} 内部走
 * {@link ToolSetting#clampValue}）。所以输入框里敲 999 也只会得到该项上限，整数项还会被落成整数。</p>
 */
public class ToolSettingValuePKT implements IMessage
{
	private int settingIndex;
	private float value;

	public ToolSettingValuePKT() {}

	public ToolSettingValuePKT(int settingIndex, double value)
	{
		this.settingIndex = settingIndex;
		this.value = (float) value;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		settingIndex = buf.readByte();
		value = buf.readFloat();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeByte(settingIndex);
		buf.writeFloat(value);
	}

	public static class Handler implements IMessageHandler<ToolSettingValuePKT, IMessage>
	{
		@Override
		public IMessage onMessage(ToolSettingValuePKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final ToolSetting setting = ToolSetting.byIndex(message.settingIndex);

			if (setting == null || setting.type != ToolSetting.Type.VALUE)
				return null;

			final ItemStack held = player.getHeldItem();

			if (!setting.appliesTo(held))
				return null;

			setting.setValue(held, message.value);

			// 立刻把新 NBT 推回客户端：面板显示的是服务端夹取后的数字
			if (player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
