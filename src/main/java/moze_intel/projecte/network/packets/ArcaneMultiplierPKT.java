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
 * 奥术转化桌的两个倍率同步（S -> C）：服务端下发权威的「合成倍率 + 转移倍率」，客户端只回填输入框。
 * <p>
 * 倍率只有服务端说了算：它会决定 3x3 每格摆多少、存储区每格填多少以及收多少 EMC，客户端能证明的
 * 最多只是「我想设成多少」—— 那条走 {@link Request}（C -> S），服务端 clamp 之后再用这个包回发。
 * 形状与 {@link ArcaneStoragePagePKT} 的 page/pages 一问一答完全同构。
 */
public class ArcaneMultiplierPKT implements IMessage {
	public int craft;
	public int transfer;

	public ArcaneMultiplierPKT() {}

	public ArcaneMultiplierPKT(int craft, int transfer) {
		this.craft = craft;
		this.transfer = transfer;
	}

	@Override
	public void fromBytes(ByteBuf buf) {
		try {
			craft = buf.readInt();
			transfer = buf.readInt();
		} catch (Exception e) {
			// 读坏就当这一包没来：倍率是视图与手感状态，服务端下一 tick 会重发，不值得让异常冒到网络线程
			craft = 1;
			transfer = 1;
		}
	}

	@Override
	public void toBytes(ByteBuf buf) {
		buf.writeInt(craft);
		buf.writeInt(transfer);
	}

	public static class Handler implements IMessageHandler<ArcaneMultiplierPKT, IMessage> {
		@Override
		public IMessage onMessage(ArcaneMultiplierPKT message, MessageContext ctx) {
			EntityPlayer player = Minecraft.getMinecraft().thePlayer;
			if (player != null && player.openContainer instanceof ArcaneTransmutationContainer)
				((ArcaneTransmutationContainer) player.openContainer).pe$applyMultipliers(message.craft, message.transfer);
			return null;
		}
	}

	/**
	 * C -> S：客户端请求把两个倍率设成这两个值。包里只有两个数字，夹紧与生效全在服务端 ——
	 * 客户端不自己改字段，否则服务端夹紧之后两边会一直显示不同的数。
	 */
	public static class Request implements IMessage {
		public int craft;
		public int transfer;

		public Request() {}

		public Request(int craft, int transfer) {
			this.craft = craft;
			this.transfer = transfer;
		}

		@Override
		public void fromBytes(ByteBuf buf) {
			try {
				craft = buf.readInt();
				transfer = buf.readInt();
			} catch (Exception e) {
				craft = 1;
				transfer = 1;
			}
		}

		@Override
		public void toBytes(ByteBuf buf) {
			buf.writeInt(craft);
			buf.writeInt(transfer);
		}
	}

	public static class RequestHandler implements IMessageHandler<Request, IMessage> {
		@Override
		public IMessage onMessage(Request message, MessageContext ctx) {
			EntityPlayerMP player = ctx.getServerHandler().playerEntity;
			// 只认奥术转化桌：别的容器开着时这个包要么是错位要么是伪造，一律丢弃
			if (player != null && player.openContainer instanceof ArcaneTransmutationContainer)
				((ArcaneTransmutationContainer) player.openContainer).pe$setMultipliers(message.craft, message.transfer);
			return null;
		}
	}
}
