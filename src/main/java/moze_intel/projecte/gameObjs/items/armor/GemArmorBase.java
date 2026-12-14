package moze_intel.projecte.gameObjs.items.armor;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.entity.EntityImmortalItem;
import moze_intel.projecte.utils.EnumArmorType;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;
import net.minecraftforge.common.ISpecialArmor;

import java.util.Locale;

/**
 * 宝石套装四件的公共基类。除原有的伤害减免外，这里还挂了两套"跨模组外套"能力，两者都只认<b>四件齐全</b>。
 *
 * <h2>这一段代码里没有任何别的模组的类型</h2>
 * 两套能力都<b>不</b>依赖本类的 {@code implements} 子句，也不 import 任何 {@code gregtech.*} /
 * {@code micdoodle8.*} / {@code galaxyspace.*}：
 * <ul>
 *   <li><b>防化服（GT5U）</b>——接口由 {@code mixins.gt.PeGemArmorHazmatMixin} 在加载期混合进来。</li>
 *   <li><b>宇航服（Galacticraft / GalaxySpace）</b>——事件监听在 {@code integration.galacticraft.PeSpaceSuitHandler}
 *       （只在 GC 在场时实例化），白名单追加由 {@code mixins.galaxyspace.PeGalaxySpaceSuitMixin} 做。</li>
 * </ul>
 * 三个入口全部由 {@code AEMixinPlugin.shouldApplyMixin} 或 {@code Loader.isModLoaded} 按模组是否在场决定要不要
 * 参与，所以目标模组缺席时它们连类都不会被定义：本模组照常启动，两套能力自动失效，不抛
 * {@code NoClassDefFoundError}、也不在 tooltip 里留下"有这功能但用不了"的空头承诺。
 *
 * <p><b>为什么不能直接 {@code implements}</b>：{@code implements} 子句属于类链接期必须解析的类型，目标模组缺席时
 * 加载本类即刻崩，{@code @Optional.Interface} 也救不了（1.7.10 的 FML 不处理那个注解，它只是标注）。这条规则对
 * 三个模组一视同仁，本文件因此一个都不持有。
 *
 * <h2>防化服（GregTech 5 Unofficial）</h2>
 * 混合进来的 {@code IHazardProtector#protectsAgainst} 对 {@code Hazard} 枚举里的每一项危害（生物、气体、辐射、
 * 低温、高温、电气）都返回"提供防护"。GT 的 {@code isWearingFullHazmatAgainst} 会遍历 1~4 号护甲槽，四件全部
 * {@code protectsAgainstHazard} 为真才判定为穿了全套防化服（任一槽 false 就直接 return false，没有"单件全挡"的
 * 短路），所以单件不生效、四件齐全才生效——与 GT 给 IC2 防化服写的 {@code MixinIc2Hazmat} 一致。辐射覆盖 IC2
 * 核电、BartWorks 的放射/有毒材料与 GT 的放射性物品；热/冷/电覆盖 GT 的高温低温物品、特斯拉线圈与微波炉；
 * 气体覆盖污染。
 *
 * <h2>宇航服（Galacticraft + GalaxySpace）</h2>
 * 这条能力分两半，覆盖的是两套互不相干的氧气/气压系统：
 * <ul>
 *   <li><b>Galacticraft 本体</b>（月球/火星/空间站）：{@code PeSpaceSuitHandler} 取消
 *       {@code GCCoreOxygenSuffocationEvent.Pre}。GC 的 {@code IBreathableArmor} 盔甲接口<b>不足以</b>做到这件事，
 *       因为 {@code GCPlayerHandler.checkOxygen} 里还有一道独立的 {@code airEmpty} 判定，它要求扩展背包 2/3 号槽里
 *       真有带耐久的 {@code ItemOxygenTank}，盔甲接口拿不到氧气储量，没有罐子时该值恒为 0，照样窒息。而那个事件的
 *       上游 Javadoc 明确写出这是给"检查好世界类型与盔甲之后取消"用的入口，取消之后连 HUD 的
 *       "OXYGEN SETUP INVALID" 提示都不会显示。</li>
 *   <li><b>GalaxySpace 行星</b>：{@code PeGalaxySpaceSuitMixin} 把四件追加进 GS 的 {@code validSpaceSuit*} 白名单，
 *       GS 自己的 {@code GSEventHandler.onEntityUpdate} 按那份名单做气压判定。同一份名单也驱动 GS 的 tooltip——
 *       "提供宇航服功能"（{@code tooltip.spacesuit}）就是它加的，所以本类不自己写这一行。</li>
 * </ul>
 * 防化服那边同理：GT 的 {@code GTClient.onItemTooltip} 会对着 {@code IHazardProtector} 自动打
 * "防化效果与单件防化服一致"（{@code GT5U.providesfullhazmatprotection}），这里也不重复输出。
 */
public abstract class GemArmorBase extends ItemArmor implements ISpecialArmor
{
	private final EnumArmorType armorPiece;
	private final static ArmorProperties[] armorProperties = new ArmorProperties[4];

	static {
		// 提前缓存伤害减免效果
		armorProperties[0] = new ArmorProperties(1, 1.0D, 750);
		armorProperties[1] = new ArmorProperties(1, 1.0D, 15);
		armorProperties[2] = new ArmorProperties(0, 0.2D, 400);
		armorProperties[3] = new ArmorProperties(0, 0.3D, 500);
	}

	public GemArmorBase(EnumArmorType armorType) {
		super(ArmorMaterial.DIAMOND, 0, armorType.ordinal());
		this.setCreativeTab(ObjHandler.tab);
		this.setUnlocalizedName("pe_gem_armor_" + armorType.ordinal());
		this.setHasSubtypes(false);
		this.setMaxDamage(0);
		this.armorPiece = armorType;
	}

	/**
	 * 四件护甲槽全部是宝石套装。宇航服的供氧判定建立在这个条件上（防化服那半边由 GT 自己遍历护甲槽）。
	 */
	public static boolean hasFullSet(EntityPlayer player) {
		for (ItemStack i : player.inventory.armorInventory) {
			if (i == null || !(i.getItem() instanceof GemArmorBase))
				return false;
		}
		return true;
	}

	public static boolean hasAnyPiece(EntityPlayer player) {
		for (ItemStack i : player.inventory.armorInventory) {
			if (i != null && i.getItem() instanceof GemArmorBase)
				return true;
		}
		return false;
	}

	// ==================== 伤害减免：原版逻辑 ====================

	@Override
	public ArmorProperties getProperties(EntityLivingBase player, ItemStack armor, DamageSource source, double damage, int slot)
	{
		EnumArmorType type = ((GemArmorBase) armor.getItem()).armorPiece;

		if (source.isExplosion())
			return armorProperties[0];

		if (type == EnumArmorType.FEET && source == DamageSource.fall)
			return armorProperties[1];

		if (type == EnumArmorType.HEAD || type == EnumArmorType.FEET)
			return armorProperties[2];

		return armorProperties[3];
	}

	@Override
	public int getArmorDisplay(EntityPlayer player, ItemStack armor, int slot)
	{
		EnumArmorType type = ((GemArmorBase) armor.getItem()).armorPiece;
		return (type == EnumArmorType.HEAD || type == EnumArmorType.FEET) ? 4 : 6;
	}

	@Override
	public void damageArmor(EntityLivingBase entity, ItemStack stack, DamageSource source, int damage, int slot) {}

	/**
	 * 宝石套装四件的掉落物一律换成 {@link EntityImmortalItem}：不烧、不炸、不过期。
	 * 走的是 Forge 的 {@code Item.hasCustomEntity / createEntity} 补丁，调用点
	 * {@code ForgeInternalHandler.onEntityJoinWorld}（MCP 源码 {@code ForgeInternalHandler.java:48}）——
	 * 那里只在实体类<b>恰好</b>是 {@code EntityItem.class} 时才换，本类返回的自定义实体不会被二次包装。
	 */
	@Override
	public boolean hasCustomEntity(ItemStack stack) {
		return true;
	}

	@Override
	public Entity createEntity(World world, Entity location, ItemStack itemstack) {
		return new EntityImmortalItem(world, location, itemstack);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void registerIcons(IIconRegister par1IconRegister) {
		String type = this.armorPiece.name.toLowerCase(Locale.ROOT);
		this.itemIcon = par1IconRegister.registerIcon("projecte:gem_armor/" + type);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public String getArmorTexture(ItemStack stack, Entity entity, int slot, String type) {
		char index = this.armorPiece == EnumArmorType.LEGS ? '2' : '1';
		return "projecte:textures/armor/gem_" + index + ".png";
	}
}
