package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.GemArmorSetting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;

/**
 * 清理列表的一次勾选：把某个状态效果 id 加进/移出"自动清除"名单。
 *
 * <p>与 {@link GemConfigPKT} 同一条规矩：包里只带"动哪一项、哪个药水 id"，目标物品由服务端按设置项声明的
 * 护甲槽位自己取，槽位里不是宝石套装就什么都不做。"哪些效果会被清掉"这件事完全由玩家的勾选决定——
 * 有些模组把增益注册成负面、把负面注册成正面，所以这里不做任何"好/坏"判断。</p>
 */
public class GemConfigListPKT implements IMessage
{
	private int settingIndex;
	private int potionId;

	public GemConfigListPKT() {}

	public GemConfigListPKT(int settingIndex, int potionId)
	{
		this.settingIndex = settingIndex;
		this.potionId = potionId;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		settingIndex = buf.readByte();
		potionId = buf.readShort();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeByte(settingIndex);
		buf.writeShort(potionId);
	}

	public static class Handler implements IMessageHandler<GemConfigListPKT, IMessage>
	{
		@Override
		public IMessage onMessage(GemConfigListPKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final GemArmorSetting setting = GemArmorSetting.byIndex(message.settingIndex);

			if (setting == null || setting.type != GemArmorSetting.Type.LIST)
				return null;

			// 药水 id 必须真的注册过：伪造的 id 既进不了名单，也不会在清理时被当成真效果
			if (message.potionId <= 0 || message.potionId >= Potion.potionTypes.length
				|| Potion.potionTypes[message.potionId] == null)
				return null;

			final ItemStack target = player.getCurrentArmor(setting.armorSlot);

			if (target == null || !(target.getItem() instanceof GemArmorBase))
				return null;

			setting.toggleEffect(target, message.potionId);

			if (player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
