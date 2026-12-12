package moze_intel.projecte.integration.galacticraft;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import micdoodle8.mods.galacticraft.api.event.oxygen.GCCoreOxygenSuffocationEvent;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import net.minecraft.entity.player.EntityPlayer;

/**
 * 让宝石套装在 Galacticraft 里当宇航服用：穿齐四件之后，GC 的缺氧窒息伤害不再发生。
 *
 * <p><b>为什么是事件而不是 {@code IBreathableArmor}。</b>GC 的 {@code OxygenUtil.hasValidOxygenSetup} 确实会遍历
 * 护甲槽找 {@code IBreathableArmor}，让护甲替掉"氧气面罩 / 供氧装置 / 氧气罐"这三类装备；但
 * {@code GCPlayerHandler.checkOxygen} 在拿到这个结论之后还有一道独立的 {@code airEmpty} 判定：
 * {@code airRemaining} 直接从扩展背包 2/3 号槽的 {@code ItemOxygenTank} 上读耐久，盔甲接口拿不到氧气储量，
 * 没有罐子时它恒为 0，于是 {@code oxygenSetupValid = hasValidOxygenSetup && !airEmpty} 仍旧是 false，照样掉血。
 * 只实现 {@code IBreathableArmor} 会得到一个"看起来合规、实际还是窒息"的半成品，所以这里用 GC 自己在该分支里
 * 派发的 {@link GCCoreOxygenSuffocationEvent.Pre}——它的上游 Javadoc 就是写给附属模组取消用的。
 *
 * <p><b>取消之后会发生什么。</b>{@code checkOxygen} 的 {@code isCanceled()} 分支会把 {@code oxygenSetupValid}
 * 重新置回 true，随后 {@code GCPlayerHandler} 通过 {@code PacketSimple} 把新的值同步给客户端，所以 HUD 上
 * 既不会掉血，也不会出现 "OXYGEN SETUP INVALID!" 提示。氧气罐/面罩照常可以用，两条路互不干扰。
 *
 * <p><b>只做氧气。</b>极寒/极热的 {@code DamageSourceGC.thermal} 没有对应的公开事件（GC 只认扩展背包 6~9 号的
 * {@code IItemThermal} 隔热垫），本类不碰它——按需求宇航服只负责供氧。
 *
 * <p>本类只在 {@code Loader.isModLoaded("GalacticraftCore")} 时被 {@code PECore} 注册，GC 缺席时不会进 JVM，
 * 因此类里可以直接引用 GC 的类型。
 */
public final class PeSpaceSuitHandler {

	@SubscribeEvent
	public void onOxygenSuffocation(GCCoreOxygenSuffocationEvent.Pre event) {
		if (!ProjectEConfig.gemArmorSpacesuit) return;
		if (!(event.entityLiving instanceof EntityPlayer player)) return;
		// 只认整套：单件宝石甲不该替玩家省掉氧气设备
		if (!GemArmorBase.hasFullSet(player)) return;

		event.setCanceled(true);
	}
}
