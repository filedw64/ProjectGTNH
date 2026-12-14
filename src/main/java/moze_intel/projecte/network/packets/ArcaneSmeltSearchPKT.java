package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import net.minecraft.entity.player.EntityPlayerMP;

/**
 * 客户端 -> 服务端：点「检索熔炼配方」。无载荷——4 个熔炼槽的内容走槽位同步，服务端读自己的那份才是权威值。
 */
public class ArcaneSmeltSearchPKT implements IMessage, IMessageHandler<ArcaneSmeltSearchPKT, IMessage> {

	public ArcaneSmeltSearchPKT() {}

	@Override
	public void fromBytes(ByteBuf buf) {}

	@Override
	public void toBytes(ByteBuf buf) {}

	@Override
	public IMessage onMessage(ArcaneSmeltSearchPKT message, MessageContext ctx) {
		EntityPlayerMP player = ctx.getServerHandler().playerEntity;
		// 只认奥术转化桌：别的容器开着时这个包要么是错位要么是伪造，一律丢弃
		if (player.openContainer instanceof ArcaneTransmutationContainer)
			((ArcaneTransmutationContainer) player.openContainer).pe$smeltSearch(player);
		return null;
	}
}
