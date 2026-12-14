package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.items.tools.RedStar;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 区段清理的发车包：客户端上膛确认之后，把要清的段（16³）坐标交给服务端。
 *
 * <h2>为什么坐标要重算一遍</h2>
 * 客户端发的是段原点（已经是 16 的倍数），但服务端并不相信它——{@code >>4<<4} 再对齐一次，
 * 于是伪造包既没法指定"非对齐"的区域，也没法把范围撑大。
 *
 * <h2>校验全在服务端</h2>
 * 四个条件（手持的是本工具、区段清理开关打开、精确挖掘没开、服务器没关半径挖掘）加上距离上限
 * {@link RedStar#SECTION_MAX_DISTANCE}，任一条不满足就直接丢弃这个包。清 4096 个方块是不可撤销的操作，
 * 客户端只说"我想清这一段"，能不能清由这里裁决。
 */
public class StarSectionDigPKT implements IMessage
{
	private int x;
	private int y;
	private int z;

	public StarSectionDigPKT() {}

	public StarSectionDigPKT(int x, int y, int z)
	{
		this.x = x;
		this.y = y;
		this.z = z;
	}

	@Override
	public void fromBytes(ByteBuf buf)
	{
		x = buf.readInt();
		y = buf.readInt();
		z = buf.readInt();
	}

	@Override
	public void toBytes(ByteBuf buf)
	{
		buf.writeInt(x);
		buf.writeInt(y);
		buf.writeInt(z);
	}

	/** 玩家到目标区段的距离：玩家在段内时为 0，所以站着不动清脚下那一格不会被误判成伪造包。 */
	private static double distanceToSection(EntityPlayer player, int startX, int startY, int startZ)
	{
		final double dx = player.posX - Math.min(Math.max(player.posX, startX), startX + 16.0D);
		final double dy = player.posY - Math.min(Math.max(player.posY, startY), startY + 16.0D);
		final double dz = player.posZ - Math.min(Math.max(player.posZ, startZ), startZ + 16.0D);

		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	public static class Handler implements IMessageHandler<StarSectionDigPKT, IMessage>
	{
		@Override
		public IMessage onMessage(StarSectionDigPKT message, MessageContext ctx)
		{
			final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			final ItemStack held = player.getHeldItem();

			if (held == null || held.getItem() != ObjHandler.rmStar)
				return null;

			if (!ToolSetting.STAR_SECTION_DIG.isEnabled(held))
				return null;

			// 精确挖掘开着时区段清理是禁用的：客户端已经不给发车，这里再挡一次伪造包
			if (ToolSetting.STAR_PRECISION.isEnabled(held))
				return null;

			if (ProjectEConfig.disableAllRadiusMining)
				return null;

			final int startX = (message.x >> 4) << 4;
			final int startY = (message.y >> 4) << 4;
			final int startZ = (message.z >> 4) << 4;

			if (distanceToSection(player, startX, startY, startZ) > RedStar.SECTION_MAX_DISTANCE)
				return null;

			RedStar.digSection(held, player.worldObj, player, message.x, message.y, message.z);
			return null;
		}
	}
}
