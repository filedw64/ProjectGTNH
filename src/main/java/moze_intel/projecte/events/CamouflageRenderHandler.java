package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.items.armor.GemHelmet;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.RenderPlayerEvent;

/**
 * 光学迷彩的客户端部分：隐身期间连身上那 4 件宝石头甲也一起不画。
 *
 * <p>原版隐身只把皮肤层让出来，护甲照常渲染，所以这一层必须自己压掉。</p>
 */
@SideOnly(Side.CLIENT)
public class CamouflageRenderHandler
{
	/**
	 * {@link RenderPlayerEvent.SetArmorModel} 的 {@code result} 缺省是 -1（= 交回原版逻辑）；
	 * 设成 0 后 {@code RenderPlayer.shouldRenderPass} 直接返回 0，那一件护甲整个不画 ——
	 * 不需要 mixin，也不需要任何 GL 操作。
	 *
	 * <p>判据是<b>实时同步的隐身状态</b>（{@link EntityPlayer#isInvisible()}，走元数据 flag 5），
	 * 不是头盔上的 NBT。为什么不能用 NBT：1.7.10 的装备同步（{@code S04PacketEntityEquipment}）
	 * <b>只在开始追踪这个实体时发一次</b>，既没有周期性重发，也没有 NBT 变更检测 ——
	 * 于是"我先在线、你后打开迷彩"时，你的客户端永远收不到新 NBT，照样看得见我浮空的护甲：
	 * 单机（自己看自己）完全正常，多人必现。元数据是每 tick 同步的，不存在这个问题。</p>
	 *
	 * <p>为什么还要留 {@code instanceof GemHelmet} 这一层：物品类型走 {@code S04} 是可靠的，
	 * 留住它才能只隐藏"戴着宝石头盔且在迷彩状态"的玩家，不会把喝了隐身药水的普通玩家一起变成裸体。</p>
	 *
	 * <p>手持物品本次不做：{@code RenderPlayerEvent.Specials.Pre} 已经被 {@code RenderEvents} 占用。</p>
	 */
	@SubscribeEvent
	public void onSetArmorModel(RenderPlayerEvent.SetArmorModel event)
	{
		final EntityPlayer rendered = event.entityPlayer;
		final ItemStack helm = rendered.getCurrentArmor(3);

		if (helm == null || !(helm.getItem() instanceof GemHelmet))
			return;

		if (rendered.isInvisible())
			event.result = 0;
	}
}
