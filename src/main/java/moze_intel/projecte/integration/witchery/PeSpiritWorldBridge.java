package moze_intel.projecte.integration.witchery;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/**
 * Witchery「精神世界」桥：只做三件事——问它灵界是哪个维度、读它存在玩家身上的灵界背包、
 * 用完把那格删掉。判断与结算都在 {@code GemArmorEvents} 里，本类不含任何游戏逻辑。
 *
 * <h2>这是能力，不是防护</h2>
 * 「穿梭灵界」是本模组<b>给玩家的特权</b>：穿齐宝石套装且面板开关打开时，进出灵界不必失去背包与护甲。
 * 因为是我们主动去借对方的存档结构，所以允许贴着它的 NBT 契约写死键名——这跟"防护/兼容补丁"的谨慎标准不同：
 * 契约一旦被它改动，退化成"没有这个能力"，不会把玩家的东西弄丢或弄多。
 *
 * <h2>为什么整条走反射</h2>
 * 零硬依赖：本模组不 import 任何 Witchery 的类，它缺席时连类都加载不到，
 * 反射在这里会把异常吞成 {@link Integer#MIN_VALUE}，整条能力静默关闭（只打一条日志，不每 tick 刷屏）。
 * 另一个好处是它的 {@code Config} 是混淆名不可靠的第三方代码，反射按真正的运行期类解析，不必重新混淆。
 *
 * <h2>风险声明</h2>
 * 键名与流程全部抄自 Witchery 的实现（{@code Infusion.getNBT} 与
 * {@code WorldProviderDreamWorld.sendPlayerToSpiritWorld / returnPlayerToOverworld}），
 * 一旦它改名或改流程，本能力<b>静默失效</b>：读不到 tag 就当没有，不会崩、也不会复制物品——
 * 因为调用方（{@code GemArmorEvents}）进出两次都是整份覆盖，从不做合并。
 */
public final class PeSpiritWorldBridge
{
	/** Witchery 的维度配置类；不在场时为 null。 */
	private static final String CONFIG_CLASS = "com.emoniph.witchery.util.Config";
	/** 存档根：{@code Infusion.getNBT} 写的那一层（{@code player.getEntityData()} 的子 compound）。 */
	private static final String PLAYER_PERSISTED = "PlayerPersisted";
	/** Witchery 自己那格：{@code PlayerPersisted} 下的子 compound，灵界的全套记录都在里面。 */
	private static final String SPIRIT_DATA = "WITCSpiritWorld";
	/** 灵界背包键：{@code sendPlayerToSpiritWorld} / {@code returnPlayerToOverworld} 用的原文。 */
	private static final String SPIRIT_INVENTORY = "SpiritInventory";

	private static boolean resolved;
	private static int dreamDim = Integer.MIN_VALUE;

	private PeSpiritWorldBridge() {}

	/**
	 * 灵界维度 id；Witchery 缺席或反射失败时返回 {@link Integer#MIN_VALUE}（调用方据此静默跳过）。
	 *
	 * <p>只解析一次，结果缓存——{@code dimensionDreamID} 来自配置文件，运行期不会变；
	 * 而且它可配置（默认值不是 0），所以这里绝不能写死。
	 */
	public static int dreamDimensionId()
	{
		if (!resolved)
		{
			resolved = true;

			try
			{
				final Class<?> config = Class.forName(CONFIG_CLASS);
				final Object instance = config.getMethod("instance").invoke(null);
				final Field field = config.getField("dimensionDreamID");
				dreamDim = field.getInt(instance);
			}
			catch (Throwable t)
			{
				// Witchery 未在场：整条能力关闭，不抛、不刷屏
				dreamDim = Integer.MIN_VALUE;
				PELogger.logInfo("[GemArmor] 未找到 Witchery 的灵界维度配置，穿梭灵界关闭");
			}
		}

		return dreamDim;
	}

	/** 玩家身上 Witchery 那份 NBT（{@code PlayerPersisted} 下的子 compound）；不可用时返回 null。 */
	public static NBTTagCompound spiritData(EntityPlayer player)
	{
		if (player == null)
			return null;

		final NBTTagCompound entityData = player.getEntityData();

		if (entityData == null || !entityData.hasKey(PLAYER_PERSISTED))
			return null;

		final NBTTagCompound persisted = entityData.getCompoundTag(PLAYER_PERSISTED);

		return persisted != null && persisted.hasKey(SPIRIT_DATA) ? persisted.getCompoundTag(SPIRIT_DATA) : null;
	}

	/** 读 Witchery 存在玩家身上的"灵界背包"tag；没有/不可用时返回 null。 */
	public static NBTTagList readSpiritInventory(EntityPlayer player)
	{
		final NBTTagCompound data = spiritData(player);

		// 10 = TAG_List 的 type id，与 Witchery 自己 getTagList("SpiritInventory", 10) 一致
		return data == null ? null : data.getTagList(SPIRIT_INVENTORY, 10);
	}

	/**
	 * 删掉那个 tag；不可用时什么都不做。
	 *
	 * <p>必须在消费完之后立刻调用：留着它，下次进灵界时 Witchery 的
	 * {@code readFromNBT(SpiritInventory)} 会把上一轮的灵界背包再塞一遍。
	 */
	public static void clearSpiritInventory(EntityPlayer player)
	{
		final NBTTagCompound data = spiritData(player);

		if (data != null)
			data.removeTag(SPIRIT_INVENTORY);
	}
}
