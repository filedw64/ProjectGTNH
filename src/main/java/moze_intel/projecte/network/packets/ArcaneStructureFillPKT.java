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
 * 客户端 -> 服务端：把 NEI 多方块结构页上「这块多方块要的方块」填进奥术转化桌的存储区。
 *
 * <p>与 {@link ArcaneStorageFillPKT} 的差别只有行数上限：那张是配方（至多 20 项产物），这张是结构
 * （方块种类轻松过 20），所以固定 20 行那套载荷装不下，必须另开一个包。上限 {@link #MAX_SLOTS} 与
 * {@code PeStructureBlocks.MAX_ROWS} 同值 —— 聚合那边超了就整份放弃，不会出现「发一半」的载荷。</p>
 *
 * <p>每行的 {@code stackSize} 就是这一格要的件数；同一行的多个候选是「同一位置可接受的多种身份」
 * （例如分级外壳的各 tier、矿物词典变体），顺序即优先级。服务端只把它当候选表：挑哪一件、收多少 EMC、
 * 从背包扣哪些槽，全部由 {@code PeArcaneStorageFill.pe$fill} 重算，本包的一个数字都不被信任。</p>
 */
public class ArcaneStructureFillPKT implements IMessage, IMessageHandler<ArcaneStructureFillPKT, IMessage> {

	/** 行数上限（= 结构方块种类上限 × 拆行数）。超出时聚合端整份放弃，不截断。 */
	public static final int MAX_SLOTS = 128;

	private static final int MAX_CANDIDATES = 8;

	public List<List<ItemStack>> ingredients = emptyIngredients();

	public ArcaneStructureFillPKT() {}

	public ArcaneStructureFillPKT(List<List<ItemStack>> ingredients) {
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
			// 读坏就当这次填充无效：绝不让异常冒到网络线程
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

		// 补齐到固定行数：pe$fill 把「空行」当「这一格没有配料」，不会当成失败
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
	public IMessage onMessage(ArcaneStructureFillPKT message, MessageContext ctx) {
		EntityPlayerMP player = ctx.getServerHandler().playerEntity;
		// 只认奥术转化桌：别的容器开着时这个包要么是错位要么是伪造，一律丢弃
		if (player.openContainer instanceof ArcaneTransmutationContainer)
			((ArcaneTransmutationContainer) player.openContainer).pe$storageFill(player, message.ingredients);
		else
			// 客户端判不出「奥术桌开着没」（NEI 页上 openContainer 是占位容器），由服务端在这里给一句可直接看见的反馈
			player.addChatMessage(new net.minecraft.util.ChatComponentText(
					net.minecraft.util.EnumChatFormatting.YELLOW + "[ProjectE] 先打开奥术转化桌再点这个按钮"));
		return null;
	}
}
