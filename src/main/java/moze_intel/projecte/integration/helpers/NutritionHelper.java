package moze_intel.projecte.integration.helpers;

import cpw.mods.fml.common.Loader;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayer;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 把 ProjectE 恢复饱食度的物品接入 Nutrition 模组。
 * 所有 ca.wescook.nutrition.* 的引用都收在私有嵌套类里，未安装 Nutrition 时本类被加载也不会解析那些类。
 *
 * <p>Nutrition 的两代 API 不是同一条调用链，而运行期只会有一代在场：本工程的编译目标（GTNH Maven 的 1.0.1）
 * 才引入 {@code ca.wescook.nutrition.api.NutritionManager}，GTNH 2.8.4 随包附带的 0.1.3 没有 api 包，
 * 只能用 {@code data.PlayerDataHandler} + {@code data.NutrientManager}。所以按类在不在选通路：
 * 1.0.x 直接调用（保留编译期类型检查），0.1.3 走反射。选错通路的代价是玩家每次进食都被
 * {@code NoClassDefFoundError} 打死（见 #ITEM2-13）。</p>
 */
public final class NutritionHelper {

	private static final String MODID = "nutrition";
	private static final int PEDESTAL_HUNGER_MULTIPLIER = 4;

	private NutritionHelper() {}

	public static boolean isEnabled() {
		return ProjectEConfig.enableNutritionIntegration && Loader.isModLoaded(MODID);
	}

	// 必须紧跟 player.getFoodStats().addStats(...) 之后调用：同一 tick 内 set/setAll/addAll 会抵消 Nutrition 的非食物饥饿惩罚
	public static void addNutrition(EntityPlayer player, int hungerRestored) {
		if (player == null || player.worldObj == null || player.worldObj.isRemote || hungerRestored <= 0 || !isEnabled()) {
			return;
		}
		Internal.add(player, hungerRestored);
	}

	public static void addPedestalNutrition(EntityPlayer player, int hungerRestored) {
		if (player == null || player.worldObj == null || player.worldObj.isRemote || hungerRestored <= 0 || !isEnabled()) {
			return;
		}
		Internal.add(player, hungerRestored * PEDESTAL_HUNGER_MULTIPLIER);
	}

	// 只在 isEnabled() 通过后才被触达，Nutrition 缺失时不会触发类解析
	private static final class Internal {

		/** 1.0.0 起才有 api 包；0.1.3 及更早只有 data 包。 */
		private static final boolean HAS_MODERN_API = present("ca.wescook.nutrition.api.NutritionManager");

		/** 没有 api 包时的后备通路；解析不到为 null（此后静默不做事）。 */
		private static final Legacy LEGACY = HAS_MODERN_API ? null : Legacy.resolve();

		// 任一通路失败过一次就永久停用：喂食是每 tick 都走得到的路径，重试只会刷堆栈
		private static boolean disabled;

		private Internal() {}

		private static void add(EntityPlayer player, int hungerRestored) {
			if (disabled) return;
			try {
				// 两代的换算实现相同（都读 Config.nutritionMultiplier / lossPerNutrient），直接调用换不出问题
				float value = ca.wescook.nutrition.nutrients.NutrientUtils.getNutrientValue(hungerRestored, 1);
				if (HAS_MODERN_API) {
					Api.add(player, value);
				} else if (LEGACY != null) {
					LEGACY.add(player, value);
				}
			} catch (Throwable t) {
				disabled = true;
				PELogger.logWarn("Disabling the Nutrition integration after a failed call (" + t
						+ "); the Body and Life Stones will restore hunger but not Nutrition nutrient values.");
			}
		}

		private static boolean present(String className) {
			try {
				Class.forName(className, false, NutritionHelper.class.getClassLoader());
				return true;
			} catch (Throwable t) {
				return false;
			}
		}
	}

	/** Nutrition 1.0.0+：本工程的编译目标，直接调用，由 javac 检查签名。 */
	private static final class Api {

		private Api() {}

		private static void add(EntityPlayer player, float value) {
			ca.wescook.nutrition.api.NutritionManager.instance().addAll(player, value);
		}
	}

	/**
	 * Nutrition 0.1.3 的后备通路（GTNH 2.8.4 随包附带的正是这一版）。这一代没有公开 API 类，等价操作是
	 * {@code getForPlayer(player) → add(NutrientList.get(), value) → setForPlayer(player, manager, true)}；
	 * 最后一步不能省：1.0.x 的 addAll 内部会发 SPacketNutrients 同步客户端，而 0.1.3 只有
	 * setForPlayer(..., true) 才会同步。方法句柄解析一次后缓存，解析不到只警告一次并永久走空实现。
	 */
	private static final class Legacy {

		private static final String PLAYER_DATA_HANDLER = "ca.wescook.nutrition.data.PlayerDataHandler";
		private static final String NUTRIENT_MANAGER = "ca.wescook.nutrition.data.NutrientManager";

		private final Method getForPlayer;
		private final Method addNutrients;
		private final Method setForPlayerSync;

		private Legacy(Method getForPlayer, Method addNutrients, Method setForPlayerSync) {
			this.getForPlayer = getForPlayer;
			this.addNutrients = addNutrients;
			this.setForPlayerSync = setForPlayerSync;
		}

		private static Legacy resolve() {
			try {
				Class<?> handler = Class.forName(PLAYER_DATA_HANDLER);
				Class<?> manager = Class.forName(NUTRIENT_MANAGER);
				Legacy legacy = new Legacy(
						handler.getMethod("getForPlayer", EntityPlayer.class),
						manager.getMethod("add", List.class, float.class),
						handler.getMethod("setForPlayer", EntityPlayer.class, manager, boolean.class));
				// 只打一次（类初始化时）：实机上「不崩」有歧义——可能是走通了，也可能是静默降级；这行用来分辨
				PELogger.logInfo("Nutrition 0.1.3 detected: the Body and Life Stones add nutrient values through"
						+ " PlayerDataHandler/NutrientManager (the 1.0.x api package is absent).");
				return legacy;
			} catch (Throwable t) {
				PELogger.logWarn("Nutrition is present but neither its API nor its 0.1.3 data classes could be"
						+ " resolved (" + t + "); the Body and Life Stones will restore hunger but not Nutrition"
						+ " nutrient values.");
				return null;
			}
		}

		private void add(EntityPlayer player, float value) throws ReflectiveOperationException {
			Object manager = getForPlayer.invoke(null, player);
			if (manager == null) return;
			// 0.1.3 的 add(List, float) 与 1.0.x 的 addAll(player, float) 等价：每个营养项各自 +value，上限 100
			addNutrients.invoke(manager, ca.wescook.nutrition.nutrients.NutrientList.get(), value);
			setForPlayerSync.invoke(null, player, manager, Boolean.TRUE);
		}
	}
}
