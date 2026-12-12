package moze_intel.projecte.handlers;

import gnu.trove.map.hash.TObjectIntHashMap;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.items.IFireProtector;
import moze_intel.projecte.gameObjs.items.IFlightProvider;
import moze_intel.projecte.gameObjs.items.IStepAssister;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.PlayerHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;

import java.util.HashSet;
import java.util.Set;

public final class PlayerChecks
{
	private static final Set<EntityPlayerMP> swrgOverrides = new HashSet<>();
	private static final Set<EntityPlayerMP> wearGemHelmet = new HashSet<>();
	private static final TObjectIntHashMap<EntityPlayerMP> projectileCooldowns = new TObjectIntHashMap<>();

	public static void resetProjectileCooldown(EntityPlayerMP player) {
		projectileCooldowns.put(player, ProjectEConfig.projectileCooldown);
	}

	public static int getProjectileCooldown(EntityPlayerMP player) {
		return projectileCooldowns.containsKey(player) ? projectileCooldowns.get(player) : -1;
	}

	// Checks if the server state of player capas mismatches with what ProjectE determines. If so, change it serverside and send a packet to client
	public static void update(EntityPlayerMP player) {
		if (projectileCooldowns.containsKey(player) && projectileCooldowns.get(player) > 0)
			projectileCooldowns.adjustValue(player, -1);

		final boolean shouldFly = shouldPlayerFly(player);
		if (shouldFly != player.capabilities.allowFlying)
			PlayerHelper.updateClientServerFlight(player, shouldFly);

		final ItemStack helmet = player.inventory.armorInventory[3];
		if (helmet != null && helmet.getItem() == ObjHandler.gemHelmet)
			wearGemHelmet.add(player);
		else if (wearGemHelmet.remove(player))
			player.removePotionEffect(Potion.nightVision.id);

		final boolean shouldResistFire = shouldPlayerResistFire(player);
		if (shouldResistFire != player.isImmuneToFire())
			PlayerHelper.setPlayerFireImmunity(player, shouldResistFire);

		// 灭火：免疫火焰只挡伤害，身上的火还在烧；这里把火真正灭掉。
		// 必须用 setFire(0)：它把 fire 计数清零，并通过 DataWatcher 的 flag(0) 广播；
		// 只把 fire 计数置零、不带广播的那个老写法不清 flag，客户端照旧显示着火。
		if (shouldResistFire && player.isBurning())
		{
			final ItemStack chest = player.getCurrentArmor(2);

			if (chest != null && GemArmorSetting.AUTO_EXTINGUISH.isEnabled(chest))
				player.setFire(0);
		}

		// 宝石靴子的速度：档位存在靴子自己的 NBT 上（GemArmorSetting），界面在 GUIGemConfig。
		// 移速/飞行都按倍率写进 capabilities，走 S39 同步；档 1 且没被本模组改过时整段不做，
		// 免得每 tick 把别的飞行物品设好的 flySpeed 抢回原版。
		updateGemBootsSpeed(player);

		if (!shouldPlayerStep(player)) {
			if (player.stepHeight > 0.5F)
				PlayerHelper.updateClientServerStepHeight(player, 0.5F);
		}
		else {
			if (player.stepHeight < 1.0F)
				PlayerHelper.updateClientServerStepHeight(player, 1.0F);
		}
	}


	public static void onPlayerChangeDimension(EntityPlayerMP playerMP)
	{
		// Resend everything needed on clientside (all except fire resist)
		PlayerHelper.updateClientServerFlight(playerMP, playerMP.capabilities.allowFlying);
		PlayerHelper.updateClientServerStepHeight(playerMP, shouldPlayerStep(playerMP) ? 1.0F : 0.5F);
	}

	private static final float VANILLA_FLY_SPEED = 0.05F;
	private static final float VANILLA_WALK_SPEED = 0.1F;
	/** 行走减弱时只保留 1/5 的移速加成（只削加成部分，基准 1.0 不动）。 */
	private static final float WEAKEN_FACTOR = 0.2F;
	/** 已经被本模组改过速度的玩家：用来在靴子脱下/档位回到 1 时还原，且默认状态下完全不接管 capabilities。 */
	private static final Set<EntityPlayerMP> gemBootsSpeedOverride = new HashSet<>();

	/**
	 * 把宝石靴子的档位写到 {@code capabilities} 上。
	 *
	 * <p>移速走 {@code walkSpeed} 而不是 movementSpeed 属性上的修饰符：客户端算 FOV 用的是
	 * {@code (属性值 / walkSpeed + 1) / 2}，而 {@code EntityPlayer.onLivingUpdate}（:613-618，只在服务端）
	 * 每 tick 把属性基值写成 walkSpeed，所以<b>稳态下</b>同比例改这两者不影响 FOV，
	 * 而 {@code setAIMoveSpeed} 拿到的属性值照旧变大。</p>
	 *
	 * <p>稳态之外还有一个窗口：walkSpeed 走 S39 立即到客户端（{@code NetHandlerPlayClient:1573}），
	 * 属性基值只能靠 S20 追赶 1~2 tick（{@code NetHandlerPlayClient:1848-1856}），这期间客户端会按错的比值
	 * 采样一次 FOV 再回弹。客户端侧的校正在 {@code events/GemFeetFovHandler}（把分母换成属性基值）。</p>
	 *
	 * <p>飞行速度走 {@code flySpeed}：它同时是 {@code EntityPlayer.moveEntityWithHeading} 里的
	 * {@code jumpMovementFactor}。两个值都由 S39 随 {@code sendPlayerAbilities()} 同步到客户端。</p>
	 *
	 * <p><b>写入必须走反射</b>：{@code PlayerCapabilities#setFlySpeed} 与 {@code #setPlayerWalkSpeed}
	 * 都标了 {@code @SideOnly(Side.CLIENT)}，Forge 的 {@code SideTransformer} 在专用服务器的字节码里会把它们删掉，
	 * 直接调用会抛 {@code NoSuchMethodError}（单人/局域网是 CLIENT JVM 所以只是侥幸不炸）。
	 * 而 {@code getFlySpeed} / {@code getWalkSpeed} 没有该注解，可以继续直接调。</p>
	 */
	private static void updateGemBootsSpeed(EntityPlayerMP player)
	{
		final ItemStack boots = player.inventory.armorInventory[0];
		final boolean worn = boots != null && boots.getItem() == ObjHandler.gemFeet;

		final float flyMultiplier = worn ? (float) GemArmorSetting.FLY_SPEED.getValue(boots) : 1.0F;
		float walkMultiplier = worn ? (float) GemArmorSetting.MOVE_SPEED.getValue(boots) : 1.0F;
		final ItemStack legs = player.getCurrentArmor(1);

		// 行走减弱：只削"加成部分"，不动基准 1.0 —— 所以 MOVE_SPEED 保持默认 1.0 时这里什么都不变。
		// 飞行速度（flyMultiplier）不参与减弱，保持原语义。
		if (legs != null && legs.getItem() instanceof GemArmorBase
			&& GemArmorSetting.WALK_WEAKEN_LEGS.isEnabled(legs)
			&& !player.isSprinting() && !player.isSneaking())
		{
			walkMultiplier = 1.0F + (walkMultiplier - 1.0F) * WEAKEN_FACTOR;
		}
		final boolean vanilla = flyMultiplier == 1.0F && walkMultiplier == 1.0F;

		// 默认态（档 1、配置也没压）什么都不做：别的飞行物品设好的 flySpeed 不该被我们每 tick 抢回原版
		if (vanilla && !gemBootsSpeedOverride.contains(player))
			return;

		final float flySpeed = VANILLA_FLY_SPEED * flyMultiplier;
		final float walkSpeed = VANILLA_WALK_SPEED * walkMultiplier;
		boolean changed = false;

		if (player.capabilities.getFlySpeed() != flySpeed)
		{
			PlayerHelper.setPlayerFlySpeed(player, flySpeed);
			changed = true;
		}

		if (player.capabilities.getWalkSpeed() != walkSpeed)
		{
			PlayerHelper.setPlayerWalkSpeed(player, walkSpeed);
			changed = true;
		}

		if (changed)
			player.sendPlayerAbilities();

		if (vanilla)
			gemBootsSpeedOverride.remove(player);
		else
			gemBootsSpeedOverride.add(player);
	}

	private static boolean shouldPlayerFly(EntityPlayerMP player)
	{
		if (!hasSwrg(player)) {
			disableSwrgFlightOverride(player);
		}

		if (player.capabilities.isCreativeMode || swrgOverrides.contains(player)) {
			return true;
		}

		for (ItemStack stack : player.inventory.armorInventory) {
			if (stack != null && stack.getItem() instanceof IFlightProvider ifp && ifp.canProvideFlight(stack, player))
				return true;
		}

		for (int i = 0; i <= 8; i++) {
			ItemStack stack = player.inventory.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IFlightProvider ifp && ifp.canProvideFlight(stack, player))
				return true;
		}

		IInventory baubles = PlayerHelper.getBaubles(player);
		if (baubles == null) return false;

		for (int i = 0; i < baubles.getSizeInventory(); i++) {
			ItemStack stack = baubles.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IFlightProvider ifp && ifp.canProvideFlight(stack, player))
				return true;
		}

		return false;
	}

	private static boolean shouldPlayerResistFire(EntityPlayerMP player) {
		if (player.capabilities.isCreativeMode)
			return true;


		for (ItemStack stack : player.inventory.armorInventory) {
			if (stack != null && stack.getItem() instanceof IFireProtector ifr && ifr.canProtectAgainstFire(stack, player))
				return true;
		}

		for (int i = 0; i <= 8; i++) {
			ItemStack stack = player.inventory.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IFireProtector ifr && ifr.canProtectAgainstFire(stack, player))
				return true;
		}

		IInventory baubles = PlayerHelper.getBaubles(player);
		if (baubles == null) return false;

		for (int i = 0; i < baubles.getSizeInventory(); i++) {
			ItemStack stack = baubles.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IFireProtector ifr && ifr.canProtectAgainstFire(stack, player))
				return true;
		}

		return false;
	}

	private static boolean shouldPlayerStep(EntityPlayerMP player) {
		for (ItemStack stack : player.inventory.armorInventory) {
			if (stack != null && stack.getItem() instanceof IStepAssister isa && isa.canAssistStep(stack, player))
				return true;
		}

		for (int i = 0; i <= 8; i++) {
			ItemStack stack = player.inventory.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IStepAssister isa && isa.canAssistStep(stack, player))
				return true;
		}

		IInventory baubles = PlayerHelper.getBaubles(player);
		if (baubles == null) return false;

		for (int i = 0; i < baubles.getSizeInventory(); i++) {
			ItemStack stack = baubles.getStackInSlot(i);
			if (stack != null && stack.getItem() instanceof IStepAssister isa && isa.canAssistStep(stack, player))
				return true;
		}

		return false;
	}

	private static boolean hasSwrg(EntityPlayerMP player) {
		for (int i = 0; i <= 8; i++) {
			if (player.inventory.mainInventory[i] != null && player.inventory.mainInventory[i].getItem() == ObjHandler.swrg)
				return true;
		}

		IInventory baubles = PlayerHelper.getBaubles(player);
		if (baubles == null) return false;

		for (int i = 0; i < baubles.getSizeInventory(); i++) {
			if (baubles.getStackInSlot(i) != null && baubles.getStackInSlot(i).getItem() == ObjHandler.swrg)
				return true;
		}

		return false;
	}

	// 主背包（含快捷栏）或饰品栏内携带身之宝石/生命宝石即可，不看开关状态、不消耗 EMC
	public static boolean hasAlwaysEdibleStone(EntityPlayer player) {
		if (!ProjectEConfig.enableStoneAlwaysEdible || player == null) return false;

		for (ItemStack stack : player.inventory.mainInventory) {
			if (stack != null && (stack.getItem() == ObjHandler.bodyStone || stack.getItem() == ObjHandler.lifeStone))
				return true;
		}

		IInventory baubles = PlayerHelper.getBaubles(player);
		if (baubles == null) return false;

		for (int i = 0; i < baubles.getSizeInventory(); i++) {
			ItemStack stack = baubles.getStackInSlot(i);
			if (stack != null && (stack.getItem() == ObjHandler.bodyStone || stack.getItem() == ObjHandler.lifeStone))
				return true;
		}

		return false;
	}

	// 别用 foodStats.needFood()：它已被 StoneFoodStats 覆写（携带宝石时恒为 true），
	// 自动喂食需要的是「饥饿条未满」这一原版语义
	public static boolean isHungerBarNotFull(EntityPlayer player) {
		return player != null && player.getFoodStats().getFoodLevel() < 20;
	}

	public static void enableSwrgFlightOverride(EntityPlayerMP player) {
		swrgOverrides.add(player);
	}

	public static void disableSwrgFlightOverride(EntityPlayerMP player) {
		swrgOverrides.remove(player);
	}

	public static void clearLists() {
		swrgOverrides.clear();
		wearGemHelmet.clear();
		projectileCooldowns.clear();
		gemBootsSpeedOverride.clear();
	}

	public static void removePlayerFromLists(EntityPlayerMP player) {
		swrgOverrides.remove(player);
		wearGemHelmet.remove(player);
		projectileCooldowns.remove(player);
		gemBootsSpeedOverride.remove(player);
	}
}
