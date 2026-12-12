package moze_intel.projecte.handlers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.FoodStats;

/**
 * 携带身之宝石/生命宝石时让 needFood() 恒为 true，从而绕过 EntityPlayer.canEat 的饱食度门槛。
 * 仅覆写 needFood()：regen 与饿死逻辑读的是 foodLevel 字段，不受影响。
 */
public final class StoneFoodStats extends FoodStats
{
	// 反射替换一旦失败就不再重试：字段的解析结果在运行时是固定的，重试只会每 tick 刷警告
	private static volatile boolean swapFailed;

	// 解析成功后的字段句柄；安装成功后每 tick 只做引用比较，不再有任何反射查找
	private static volatile Field foodStatsField;

	// AppleCore 的鸭子接口。本工程不声明 AppleCore 依赖（见 #DEP-09：依赖表不是碰过的模组清单），只能按名字找
	private static final String APPLE_CORE_FOOD_STATS_EXT = "squeek.applecore.mixinplugin.ducks.FoodStatsExt";

	// 以下两个只在 ensureApplied 的类锁内读写，解析一次即定型：null 且已解析 = 混入没应用，无需认领
	private static Method appleCoreSetPlayer;
	private static boolean appleCoreResolved;

	private final EntityPlayer player;

	public StoneFoodStats(EntityPlayer player) {
		this.player = player;
	}

	@Override
	public boolean needFood() {
		return super.needFood() || PlayerChecks.hasAlwaysEdibleStone(player);
	}

	/**
	 * 按类型定位 EntityPlayer 的 foodStats 字段。
	 * 运行时该成员的字段名是 SRG（不是 MCP 名 "foodStats"），所以任何按名字查找都不可靠；而字段的声明类型
	 * net.minecraft.util.FoodStats 由 FML 的反混淆保证稳定。本反编译源全库仅 EntityPlayer.java:109 一处
	 * 声明该类型字段，其父类链上也没有，故按类型匹配不存在歧义。
	 */
	private static Field resolveFoodStatsField() throws NoSuchFieldException {
		for (Class<?> c = EntityPlayer.class; c != null && c != Object.class; c = c.getSuperclass()) {
			for (Field f : c.getDeclaredFields()) {
				if (f.getType() == FoodStats.class && !Modifier.isStatic(f.getModifiers())) {
					f.setAccessible(true);
					return f;
				}
			}
		}
		throw new NoSuchFieldException("no FoodStats-typed field declared on " + EntityPlayer.class.getName() + " or its superclasses");
	}

	public static void ensureApplied(EntityPlayer player) {
		// 最廉价的一步：失败后此处直接返回，不再有每 tick 的反射与异常构造开销
		if (swapFailed) return;
		if (player == null || player.worldObj == null) return;

		// 客户端/服务端线程都可能走到这里，用类锁把"尝试一次 + 置位"做成单次决定；成功路径不进入下一次
		synchronized (StoneFoodStats.class) {
			if (swapFailed) return;

			FoodStats current = player.getFoodStats();
			// clonePlayer 用引用赋值复制 foodStats，换维度/重生后旧实例的 player 字段会失效，需按玩家身份重新绑定
			if (current instanceof StoneFoodStats stone && stone.player == player) return;

			try {
				StoneFoodStats fresh = new StoneFoodStats(player);
				if (current != null) {
					NBTTagCompound tag = new NBTTagCompound();
					current.writeNBT(tag);
					fresh.readNBT(tag);
				}
				// 只用 JDK 反射：FML 的 ObfuscationReflectionHelper 会在抛出前自己 FMLLog.log(ERROR, e, ...) 打一条堆栈
				Field field = foodStatsField;
				if (field == null) {
					field = resolveFoodStatsField();
					foodStatsField = field;
				}
				field.set(player, fresh);
				if (!claimForAppleCore(player, fresh)) {
					// 认领失败 = 下一次进食必崩（AppleCore 在自己的 addStats 里解析不到主人就抛），
					// 退回原实例比留一个没人认的 FoodStats 安全；代价是身之宝石不再绕过饥饿闸门
					if (current != null) field.set(player, current);
					swapFailed = true;
					PELogger.logWarn("Giving up on StoneFoodStats: AppleCore is present but the FoodStats owner claim failed,"
							+ " so the food object was rolled back to the vanilla instance (eating would otherwise crash on"
							+ " \"Cannot find non-null EntityPlayer that should belong to FoodStats\") and inventory stones"
							+ " no longer bypass the hunger gate for the rest of this JVM.");
					return;
				}
			} catch (Throwable t) {
				// 失败只留一条警告（不含堆栈），并置位以终止后续所有尝试
				swapFailed = true;
				PELogger.logWarn("Giving up on StoneFoodStats: no writable " + FoodStats.class.getName()
						+ " field on " + EntityPlayer.class.getName() + " or its superclasses, so the food object stays vanilla"
						+ " for the rest of this JVM and inventory stones no longer bypass the hunger gate. Cause: " + t);
			}
		}
	}

	/**
	 * 把反射换上来的实例补登记到 AppleCore 名下。
	 * AppleCore 的归属只在 EntityPlayer 构造器里写一次（EntityPlayerMixin.redirectNewFoodStats 调
	 * FoodStatsExt.setPlayer），之后 appleCore$getEntityPlayer 只认那个字段，兜底也只是反射读 FoodStats
	 * 自己声明的 entityplayer（不搜子类）——所以本类 new 出来的实例在它眼里没有主人，玩家一进食就会被
	 * "Cannot find non-null EntityPlayer that should belong to FoodStats" 打死（实测崩溃报告：Ticking player）。
	 *
	 * @return false 表示 AppleCore 在场却认领失败，调用方必须回滚，否则进食必崩。
	 */
	private static boolean claimForAppleCore(EntityPlayer player, StoneFoodStats fresh) {
		if (!appleCoreResolved) {
			try {
				Class<?> duck = Class.forName(APPLE_CORE_FOOD_STATS_EXT);
				// 混入没应用（配置关掉/版本不匹配）时这条链根本不存在，替换实例也就无需认领
				if (duck.isInstance(fresh)) appleCoreSetPlayer = duck.getMethod("setPlayer", EntityPlayer.class);
				appleCoreResolved = true;
			} catch (ClassNotFoundException e) {
				appleCoreResolved = true;   // 没装 AppleCore：原版 FoodStats 不要求主人
			} catch (Throwable t) {
				PELogger.logWarn("Cannot resolve the AppleCore FoodStats ownership interface, rolling StoneFoodStats back. Cause: " + t);
				return false;
			}
		}
		if (appleCoreSetPlayer == null) return true;
		try {
			appleCoreSetPlayer.invoke(fresh, player);
			return true;
		} catch (Throwable t) {
			PELogger.logWarn("Cannot claim FoodStats ownership from AppleCore, rolling StoneFoodStats back. Cause: " + t);
			return false;
		}
	}
}
