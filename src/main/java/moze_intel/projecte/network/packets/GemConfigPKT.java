package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.GemArmorUpgrade;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 宝石套装设置面板的一次操作：动哪一项、往哪个方向动。
 *
 * <p>包里不带目标物品：服务端按设置项自己声明的护甲槽位去取那件装备，客户端既没法靠伪造包改别人/
 * 别的槽位，也改不到不是宝石套装的东西。合法值由服务端裁决——档位钳制在
 * {@link GemArmorSetting#step}，升级的代价扣在 {@link GemArmorUpgrade#tryUpgrade}。</p>
 */
public class GemConfigPKT implements IMessage
{
	private int settingIndex;
	private int delta;

	public GemConfigPKT() {}

	public GemConfigPKT(int settingIndex, int delta)
	{
		this.settingIndex = settingIndex;
		this.delta = delta;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		settingIndex = buf.readByte();
		delta = buf.readByte();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeByte(settingIndex);
		buf.writeByte(delta);
	}

	public static class Handler implements IMessageHandler<GemConfigPKT, IMessage>
	{
		@Override
		public IMessage onMessage(GemConfigPKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final GemArmorSetting setting = GemArmorSetting.byIndex(message.settingIndex);

			if (setting == null)
				return null;

			final ItemStack target = player.getCurrentArmor(setting.armorSlot);

			if (target == null || !(target.getItem() instanceof GemArmorBase))
				return null;

			final boolean changed;

			switch (setting.type)
			{
				case TOGGLE:
					changed = setting.toggle(target);
					break;
				case UPGRADE:
					changed = GemArmorUpgrade.tryUpgrade(player, target);
					break;
				default:
					changed = false;
					break;
			}

			// 立刻把新 NBT 推回客户端：界面靠这次同步刷新，自己不做本地写入
			if (changed && player.inventoryContainer != null)
				player.inventoryContainer.detectAndSendChanges();

			return null;
		}
	}
}
