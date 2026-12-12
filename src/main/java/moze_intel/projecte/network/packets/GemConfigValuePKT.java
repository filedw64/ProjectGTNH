package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.GemArmorSetting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 连续数值的一次提交：把某一项改成键入的那个值。
 *
 * <p>客户端只发"哪一项、想改成多少"，范围夹取全在服务端（{@link GemArmorSetting#setValue} 内部走
 * {@code clampValue}，连服务端配置的全局上限也一起算进去）。所以玩家在输入框里敲 999 也只会得到上限值，
 * 敲非数字字符输入框本身就不接受。</p>
 */
public class GemConfigValuePKT implements IMessage
{
	private int settingIndex;
	private float value;

	public GemConfigValuePKT() {}

	public GemConfigValuePKT(int settingIndex, double value)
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

	public static class Handler implements IMessageHandler<GemConfigValuePKT, IMessage>
	{
		@Override
		public IMessage onMessage(GemConfigValuePKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final GemArmorSetting setting = GemArmorSetting.byIndex(message.settingIndex);

			if (setting == null || setting.type != GemArmorSetting.Type.VALUE)
				return null;

			final ItemStack target = player.getCurrentArmor(setting.armorSlot);

			if (target == null || !(target.getItem() instanceof GemArmorBase))
				return null;

			setting.setValue(target, message.value);

			// 立刻把新 NBT 推回客户端：面板显示的是服务端夹取后的数字
			if (player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
