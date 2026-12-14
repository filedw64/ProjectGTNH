package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端 -> 服务端：把 NEI 的配方产物填进奥术转化桌的存储区。
 * 每格是一串候选 ItemStack（候选的 stackSize 就是该格需要的数量），服务端按候选顺序自行结算，
 * 因此服务端从不信任客户端给出的具体结果。
 */
public class ArcaneStorageFillPKT implements IMessage, IMessageHandler<ArcaneStorageFillPKT, IMessage> {
	private static final int MAX_SLOTS = 20;
	private static final int MAX_CANDIDATES = 8;

	public List<List<ItemStack>> ingredients = emptyIngredients();

	public ArcaneStorageFillPKT() {}

	public ArcaneStorageFillPKT(List<List<ItemStack>> ingredients) {
		this.ingredients = ingredients;
	}

	private static List<List<ItemStack>> emptyIngredients() {
		List<List<ItemStack>> empty = new ArrayList<>();
		for (int i = 0; i < MAX_SLOTS; i++)
			empty.add(new ArrayList<ItemStack>());
		return empty;
	}

	@Override
	public void fromBytes(ByteBuf buf) {
		try {
			readPayload(buf);
		} catch (Exception e) {
			// 载荷格式在版本间变过：读坏就当这次填充无效，避免异常冒到网络线程
			ingredients = emptyIngredients();
		}
	}

	private void readPayload(ByteBuf buf) {
		List<List<ItemStack>> read = new ArrayList<>();
		int slots = buf.readInt();
		if (slots < 0) slots = 0;
		if (slots > MAX_SLOTS) slots = MAX_SLOTS;

		for (int i = 0; i < slots; i++) {
			int count = buf.readShort();
			if (count < 0) count = 0;
			int keep = Math.min(count, MAX_CANDIDATES);
			List<ItemStack> candidates = new ArrayList<>();
			for (int j = 0; j < count; j++) {
				// 超限的多余候选也必须读完，否则字节流会错位
				ItemStack stack = ByteBufUtils.readItemStack(buf);
				if (j < keep && stack != null)
					candidates.add(stack);
			}
			read.add(candidates);
		}

		while (read.size() < MAX_SLOTS)
			read.add(new ArrayList<ItemStack>());

		ingredients = read;
	}

	@Override
	public void toBytes(ByteBuf buf) {
		buf.writeInt(MAX_SLOTS);
		for (int i = 0; i < MAX_SLOTS; i++) {
			List<ItemStack> candidates = i < ingredients.size() ? ingredients.get(i) : null;
			int count = candidates == null ? 0 : Math.min(candidates.size(), MAX_CANDIDATES);
			buf.writeShort(count);
			for (int j = 0; j < count; j++)
				ByteBufUtils.writeItemStack(buf, candidates.get(j));
		}
	}

	@Override
	public IMessage onMessage(ArcaneStorageFillPKT message, MessageContext ctx) {
		EntityPlayerMP player = ctx.getServerHandler().playerEntity;
		// 只认奥术转化桌：别的容器开着时这个包要么是错位要么是伪造，一律丢弃
		if (player.openContainer instanceof ArcaneTransmutationContainer)
			((ArcaneTransmutationContainer) player.openContainer).pe$storageFill(player, message.ingredients);
		return null;
	}
}
