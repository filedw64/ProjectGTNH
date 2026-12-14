package moze_intel.projecte.utils;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 护甲防剥离：把"被别的模组从身上扒下来丢到地上"的宝石套装护甲装回去。
 *
 * <p><b>① 为什么不能"拦写"。</b>{@code InventoryPlayer.armorInventory} 是一个
 * {@code public ItemStack[4]} 裸数组，没有任何收敛的 setter，而写点散在原版五处
 * （{@code InventoryPlayer} 的护甲损坏、耐久归零、死亡掉落、读档、重建）。要在 Java 侧拦截，
 * 只能对 {@code InventoryPlayer} 做 @Overwrite 或专门点名的 mixin —— 本工程两条都不走
 * （@Overwrite 恒为 0，也不做跨模组混入）。于是只能<b>比快照 + 还原</b>：每 tick 末记下四格，
 * 下一 tick 发现"某个格子从有变空"时，自己决定要不要把那一件放回去。</p>
 *
 * <p><b>② 判据站在我们这一侧。</b>一次"被剥夺"的签名是：<i>格子从"有"变"空"，且同一 tick 内
 * 世界里出现了一个 item 实体，它抱着的就是刚消失的那个 {@link ItemStack}</i>。这条判据不看
 * "谁调了什么方法"，所以零模组特判。</p>
 *
 * <p><b>③ 为什么"找不到掉落物就不还原"是必需的。</b>玩家自己从容器里摘甲不会在地上留下任何物品，
 * 而判据要求"有掉落物"才算剥夺 —— 所以根本找不到对应物品时，返回 {@code false}、什么都不做，
 * 就是"玩家自己摘甲"被放行的唯一原因。少了这一条，摘甲会被当成剥夺，护甲会当场长回身上。
 * 同理，玩家死亡（原版 {@code dropAllItems}）与耐久耗尽都会留下掉落物，前者由下面的
 * {@code isDead} / 血量判断整段跳过，后者由宝石套装 {@code setMaxDamage(0)} 永不掉耐久 +
 * "被还原的那一件必须是 {@code getMaxDamage() == 0} 的宝石护甲"两道闸共同排除。</p>
 *
 * <p><b>④ 为什么快照按玩家名存。</b>{@code Entity.equals} 比的是 {@code entityId}，而玩家死亡重生
 * 会继承同一个 id —— 用 {@code Map<EntityPlayer, …>} 时旧实例的条目会被新实例原样取到（或反之），
 * 快照就在两个人之间互串。玩家名唯一且跨重生 / 换维度都不变。
 * 代价：玩家退出后条目残留，一个名字一条，数量上限 = 历史玩家人数（不为此新增登出钩子）。</p>
 *
 * <p>快照里存的是 {@link ItemStack#copyItemStack} 的拷贝，<b>不能存引用</b>：原数组里的那一格被
 * 别的代码就地改写后，存引用的快照会跟着一起变，永远比不出差异。开关
 * {@link ProjectEConfig#gemArmorNoStrip} 关掉时整段还原逻辑跳过，但快照照常更新。</p>
 */
public final class GemArmorStripGuard
{
	/** 玩家名 -> 上一 tick 的四格护甲拷贝。 */
	private static final Map<String, ItemStack[]> LAST = new HashMap<>();

	/** 掉落物的搜索半径（格）。 */
	private static final double RECLAIM_RADIUS = 4.0D;

	private GemArmorStripGuard()
	{
	}

	/** 每 tick 末对每个在线玩家调一次（服务端）。 */
	public static void tick(EntityPlayerMP player)
	{
		final String name = player.getCommandSenderName();
		final ItemStack[] was = LAST.get(name);
		final ItemStack[] current = player.inventory.armorInventory;

		// 死人放行：原版死亡掉落会在同一 tick 里留下同身份的掉落物，别把遗物抢回来。
		// 注意快照照常更新，否则重生后的第一次比较用的是死前的旧账。
		final boolean alive = !player.isDead && player.getHealth() > 0.0F;

		boolean restored = false;

		if (was != null && ProjectEConfig.gemArmorNoStrip && alive)
		{
			for (int i = 0; i < current.length; i++)
			{
				final ItemStack previous = was[i];

				if (previous == null || current[i] != null || !(previous.getItem() instanceof GemArmorBase))
					continue;

				// 宝石套装 setMaxDamage(0)，永不掉耐久；这一道只是防呆：万一别处塞进来一件可损坏护甲，
				// 它的耐久归零同样会"格子变空 + 掉出物品"，那不该由我们接管。
				if (previous.getMaxDamage() != 0)
					continue;

				// 只有在"世界那边真的多了一件同一件"时才还原；玩家自己摘甲时这里返回 false，放行。
				if (reclaim(player, previous))
				{
					current[i] = previous;
					restored = true;
				}
			}
		}

		if (restored)
			player.inventoryContainer.detectAndSendChanges();

		// 无条件用当前状态覆盖快照。存拷贝：原数组被就地改写时，存引用的快照会跟着变。
		final ItemStack[] snapshot = new ItemStack[current.length];

		for (int i = 0; i < current.length; i++)
			snapshot[i] = ItemStack.copyItemStack(current[i]);

		LAST.put(name, snapshot);
	}

	/**
	 * 在玩家周围找"抱着的就是 {@code was} 那一件"的掉落物，找到就抹掉并返回 true。
	 *
	 * <p>命中条件是身份优先、退化为数值相等：快照存的是拷贝，掉落物抱着的通常是原数组里那个对象，
	 * 两者不是同一个引用，所以身份比较只是先试一下最快的那条路。
	 * <b>找不到就返回 false，绝不还原</b> —— 这是"玩家自己摘甲"能放行的唯一原因。</p>
	 */
	private static boolean reclaim(EntityPlayerMP player, ItemStack was)
	{
		final List<EntityItem> drops = player.worldObj.getEntitiesWithinAABB(EntityItem.class,
			player.boundingBox.expand(RECLAIM_RADIUS, RECLAIM_RADIUS, RECLAIM_RADIUS));

		for (EntityItem drop : drops)
		{
			if (drop == null || drop.isDead)
				continue;

			final ItemStack dropped = drop.getEntityItem();

			if (dropped != was && !ItemStack.areItemStacksEqual(dropped, was))
				continue;

			drop.setDead();
			return true;
		}

		return false;
	}
}
