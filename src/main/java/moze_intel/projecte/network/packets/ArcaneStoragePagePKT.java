package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;

/**
 * 奥术转化桌存储区的页码同步（S -> C）：服务端下发权威的「当前页 + 总页数」。
 * <p>
 * 页数只有服务端说了算 —— 填充会加页、整页拿空会压缩，客户端照抄并夹紧即可。
 * 客户端想翻页走 {@link Request}（C -> S），服务端重算后再用这个包回发。
 */
public class ArcaneStoragePagePKT implements IMessage {
	public int page;
	public int pages;

	public ArcaneStoragePagePKT() {}

	public ArcaneStoragePagePKT(int page, int pages) {
		this.page = page;
		this.pages = pages;
	}

	@Override
	public void fromBytes(ByteBuf buf) {
		try {
			page = buf.readInt();
			pages = buf.readInt();
		} catch (Exception e) {
			// 读坏就当这一包没来：页码是视图状态，下一 tick 服务端会重发，不值得让异常冒到网络线程
			page = 0;
			pages = 0;
		}
	}

	@Override
	public void toBytes(ByteBuf buf) {
		buf.writeInt(page);
		buf.writeInt(pages);
	}

	public static class Handler implements IMessageHandler<ArcaneStoragePagePKT, IMessage> {
		@Override
		public IMessage onMessage(ArcaneStoragePagePKT message, MessageContext ctx) {
			EntityPlayer player = Minecraft.getMinecraft().thePlayer;
			if (player != null && player.openContainer instanceof ArcaneTransmutationContainer)
				((ArcaneTransmutationContainer) player.openContainer).pe$applyPage(message.page, message.pages);
			return null;
		}
	}

	/**
	 * C -> S：客户端请求翻到第 page 页。包里只有页码，页数由服务端按自己的存储区重算 ——
	 * 客户端能证明的最多只是「我想看第几页」，绝不许决定一共有几页。
	 */
	public static class Request implements IMessage {
		public int page;

		public Request() {}

		public Request(int page) {
			this.page = page;
		}

		@Override
		public void fromBytes(ByteBuf buf) {
			try {
				page = buf.readInt();
			} catch (Exception e) {
				page = 0;
			}
		}

		@Override
		public void toBytes(ByteBuf buf) {
			buf.writeInt(page);
		}
	}

	public static class RequestHandler implements IMessageHandler<Request, IMessage> {
		@Override
		public IMessage onMessage(Request message, MessageContext ctx) {
			EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			// 只认奥术转化桌：别的容器开着时这个包要么是错位要么是伪造，一律丢弃
			if (player != null && player.openContainer instanceof ArcaneTransmutationContainer)
				((ArcaneTransmutationContainer) player.openContainer).pe$setPage(message.page);
			return null;
		}
	}
}
