package moze_intel.projecte.gameObjs.items.tools;

import com.google.common.collect.Multimap;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.api.item.IExtraFunction;
import moze_intel.projecte.gameObjs.entity.EntityImmortalItem;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.block.Block;
import net.minecraft.block.BlockDirt;
import net.minecraft.block.BlockGrass;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLog;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EntityDamageSource;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

public class RedKatar extends PEToolBase implements IExtraFunction
{
	public RedKatar() {
		// 模式表清空：原来两档"虐杀敌对生物 / 虐杀一切生物"里，第二档改成了独立开关
		// （ToolSetting.KATAR_SLAY_ALL），第一档就是默认行为。numModes = 0 会让 G 键与父类的
		// "模式: xxx" tooltip 行自动失效，面板也不会再给拳剑画一张只有一页的模式页。
		super("rm_katar", (byte)4, new String[0]);
		this.setNoRepair();
		this.peToolMaterial = "rm_tools";
		this.pePrimaryToolClass = "katar";
		this.harvestMaterials.add(Material.wood);
		this.harvestMaterials.add(Material.web);
		this.harvestMaterials.add(Material.cloth);
		this.harvestMaterials.add(Material.plants);
		this.harvestMaterials.add(Material.leaves);
		this.harvestMaterials.add(Material.vine);

		this.secondaryClasses.add("sword");
		this.secondaryClasses.add("axe");
		this.secondaryClasses.add("hoe");
		this.secondaryClasses.add("shears");
	}

	private void ensureLooting(ItemStack stack) {
		if (EnchantmentHelper.getEnchantmentLevel(Enchantment.looting.effectId, stack) < 3)
			stack.addEnchantment(Enchantment.looting, 3);
	}

	@Override
	public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> list) {
		ItemStack katar = new ItemStack(this);
		katar.addEnchantment(Enchantment.looting, 3);
		list.add(katar);
	}

	@Override
	public void onCreated(ItemStack stack, World world, EntityPlayer player) {
		super.onCreated(stack, world, player);
		ensureLooting(stack);
	}

	@Override
	public boolean hitEntity(ItemStack stack, EntityLivingBase damaged, EntityLivingBase damager)
	{
		if (!damager.worldObj.isRemote) {
			// 戮神：命中即置死，连无敌帧都不必清——已处理就不再走普通伤害
			if (tryGodslay(stack, damaged, damager))
				return true;

			damaged.hurtResistantTime = 0; // 清除无敌帧
			attackWithCharge(stack, damaged, damager, KATAR_BASE_ATTACK);
		}
		return true;
	}

	@Override
	public boolean onBlockStartBreak(ItemStack stack, int x, int y, int z, EntityPlayer player)
	{
		shearBlock(stack, x, y, z, player);
		return false;
	}

	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		player.setItemInUse(stack, this.getMaxItemUseDuration(stack));
		if (world.isRemote) return stack;

		MovingObjectPosition mop = this.getMovingObjectPositionFromPlayer(world, player, false);
		if (mop != null) {
			if (mop.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK)
			{
				Block blockHit = world.getBlock(mop.blockX, mop.blockY, mop.blockZ);
				if (blockHit instanceof BlockGrass || blockHit instanceof BlockDirt) {
					tillAOE(stack, player, world, mop.blockX, mop.blockY, mop.blockZ,
						world.getBlockMetadata(mop.blockX, mop.blockY, mop.blockZ), 0);
				}
				else if (blockHit instanceof BlockLog)
					clearOdAOE(world, stack, player, "logWood", 0);
				else if (blockHit instanceof BlockLeaves)
					clearOdAOE(world, stack, player, "treeLeaves", 0);
			}
		}
		else shearEntityAOE(stack, player, 0);
		return stack;
	}

	@Override
	public void doExtraFunction(ItemStack stack, EntityPlayer player) {
		// 打不打被动生物由开关决定（原来是第二个模式），范围系数从 NBT 现读：面板改了立刻生效
		final boolean slayAll = ToolSetting.KATAR_SLAY_ALL.isEnabled(stack);
		final float rangePerCharge = (float) ToolSetting.KATAR_ATTACK_RANGE.getValue(stack);

		// 戮神与普通 AOE 互斥：开启时逐个目标置死，不走 attackAOE 的伤害通道
		if (ToolSetting.KATAR_GODSLAY.isEnabled(stack)) {
			godslayAOE(stack, player, slayAll, rangePerCharge);
			return;
		}

		attackAOE(stack, player, slayAll, Float.MAX_VALUE, 0, rangePerCharge);
	}

	/**
	 * AOE 版戮神：扫一圈活体目标，逐个交给 {@link #tryGodslay}。
	 *
	 * <p>{@code PEToolBase.attackAOE} 没有"逐目标回调"的入口，也不许改它，所以这里自己扫。
	 * 半径那两行照抄 {@code attackAOE}（{@code max(0, 系数) × 充能}）——含负数兜底的理由也一样：
	 * 负半径会让 {@code AxisAlignedBB.expand} 把盒子翻成负体积从而静默失效。</p>
	 *
	 * <p>过滤器与既有 AOE 语义对齐：排除自己、排除已死目标、{@code slayAll} 关闭时只碰
	 * {@link IMob}。<b>玩家不在这里排除</b>——能不能杀由 {@link #tryGodslay} 里的宝石套豁免判据决定。</p>
	 */
	private void godslayAOE(ItemStack stack, EntityPlayer player, boolean slayAll, float rangePerCharge) {
		if (player.worldObj.isRemote)
			return;

		final byte charge = getCharge(stack);
		final float factor = Math.max(0.0F, rangePerCharge) * charge;

		List<EntityLivingBase> candidates = player.worldObj.getEntitiesWithinAABB(EntityLivingBase.class,
			player.boundingBox.expand(factor, factor, factor));

		for (EntityLivingBase target : candidates) {
			if (target == player || target.isDead || target.getHealth() <= 0F) continue;
			if (!slayAll && !(target instanceof IMob)) continue;

			tryGodslay(stack, target, player);
		}

		// 手感与普通 AOE 一致。挥手包（PlayerHelper.swingItem）要额外 import，本轮 import 有配额，故不给
		player.worldObj.playSoundAtEntity(player, "projecte:item.pecharge", 0.5F, 1.0F);
	}

	/**
	 * 戮神：绕过全部伤害计算直接置死。
	 *
	 * <p>对<b>玩家</b>不用 setDead()：那会把玩家从世界里移除却不走死亡流程，
	 * 客户端会处于"人没了但没死"的幽灵态。玩家走 attackEntityFrom + 自定义伤害源，
	 * 于是它仍然经过正常死亡流程，也天然被宝石套装的全免疫/免死挡住。</p>
	 *
	 * <p>对<b>生物</b>按需求走 setHealth(0) + setDead()：目标直接消失，不掉落、不给经验。</p>
	 *
	 * @return 是否已经处理（true 表示调用方不要再走普通伤害）
	 */
	private static boolean tryGodslay(ItemStack stack, EntityLivingBase victim, EntityLivingBase attacker) {
		// 1. 开关没开就不是戮神，交回给调用方
		if (!ToolSetting.KATAR_GODSLAY.isEnabled(stack))
			return false;

		// 2. 客户端什么都不做，但也不许普通伤害在客户端再跑一遍
		if (attacker.worldObj.isRemote)
			return true;

		// 3. 玩家：豁免判据必须排在最前，命中就回落普通伤害
		if (victim instanceof EntityPlayer target) {
			final ItemStack chest = target.getCurrentArmor(2);
			if (GemArmorBase.hasFullSet(target) && chest != null && GemArmorSetting.DEATH_IMMUNITY.isEnabled(chest))
				return false;

			// 刻意用 attackEntityFrom 而不是 setDead()，理由见方法注释。
			// 伤害源名字必须是 "godslay"，死亡信息才会命中 death.attack.godslay
			final EntityDamageSource src = new EntityDamageSource("godslay", attacker);
			src.setDamageBypassesArmor(); // 与 PEToolBase:327 同款写法，不依赖它的返回值
			target.hurtResistantTime = 0;
			target.attackEntityFrom(src, Float.MAX_VALUE);
			return true;
		}

		// 4. 非玩家：直接抹除，不掉落不给经验
		victim.setHealth(0);
		victim.setDead();
		return true;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean par4) {
		// 先让父类把模式行写进来（拳剑现在没有模式了，这一句实际什么都不加，但保留调用以免父类以后加东西）
		super.addInformation(stack, player, list, par4);

		// 开关：打不打被动生物（原来的第二个模式）
		final boolean slayAll = ToolSetting.KATAR_SLAY_ALL.isEnabled(stack);
		list.add(StatCollector.translateToLocal(ToolSetting.KATAR_SLAY_ALL.langKey) + ": "
			+ (slayAll ? EnumChatFormatting.GREEN : EnumChatFormatting.RED)
			+ StatCollector.translateToLocal(slayAll ? "pe.gem.enabled" : "pe.gem.disabled"));

		// 开关：戮神模式（左键与特殊攻击都直接置死，绕过全部伤害计算）
		final boolean godslay = ToolSetting.KATAR_GODSLAY.isEnabled(stack);
		list.add(StatCollector.translateToLocal(ToolSetting.KATAR_GODSLAY.langKey) + ": "
			+ (godslay ? EnumChatFormatting.GREEN : EnumChatFormatting.RED)
			+ StatCollector.translateToLocal(godslay ? "pe.gem.enabled" : "pe.gem.disabled"));

		list.add(StatCollector.translateToLocal(ToolSetting.KATAR_ATTACK_RANGE.langKey) + ": "
			+ EnumChatFormatting.AQUA
			+ String.format(java.util.Locale.ROOT, "%.2f", ToolSetting.KATAR_ATTACK_RANGE.getValue(stack))
			+ " " + StatCollector.translateToLocal("pe.gem.unit.blocks"));

		// 这一行告诉玩家去哪儿调：面板键位由客户端键位表决定，所以只能在客户端算
		list.add(String.format(StatCollector.translateToLocal("pe.tool.hint.panel"),
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
	}

	@Override
	public void onUpdate(ItemStack stack, World world, Entity entity, int slot, boolean isHeld) {
		// 父类保证 NBT 存在
		super.onUpdate(stack, world, entity, slot, isHeld);

		if (world.isRemote)
			return;

		migrateLegacyMode(stack);
	}

	/**
	 * 一次性迁移：老存档里 {@code Mode=1} 是"虐杀一切生物"那一档，现在它变成了
	 * {@link ToolSetting#KATAR_SLAY_ALL} 开关。不迁的话，升级后拳剑会静默退回"只打敌对生物"，
	 * 玩家会以为自己没改过设置却被改了。迁完把 Mode 归零并写标记，之后永不再动。
	 */
	private static void migrateLegacyMode(ItemStack stack) {
		final NBTTagCompound nbt = stack.stackTagCompound;

		if (nbt == null || nbt.getBoolean("PeModeMigrated"))
			return;

		if (nbt.getByte("Mode") == 1)
			nbt.setInteger(ToolSetting.KATAR_SLAY_ALL.nbtKey, 1);

		nbt.setByte("Mode", (byte) 0);
		nbt.setBoolean("PeModeMigrated", true);
	}

	@Override
	public EnumAction getItemUseAction(ItemStack par1ItemStack) {
		return EnumAction.block;
	}

	// 掉在地上永不 despawn、且任何伤害源都损坏不了（EntityImmortalItem 里已实现）。
	// 注意：EntityImmortalItem 必须已在 ObjHandler.registerEntities() 注册，否则区块卸载时
	// 实体无法按类名写回 NBT，物品会静默消失。
	@Override
	public boolean hasCustomEntity(ItemStack stack)
	{
		return true;
	}

	@Override
	public Entity createEntity(World world, Entity location, ItemStack itemstack)
	{
		return new EntityImmortalItem(world, location, itemstack);
	}

	@Override
	public int getMaxItemUseDuration(ItemStack par1ItemStack) {
		return 72000;
	}

	@Override
	public Multimap<String, AttributeModifier> getAttributeModifiers(ItemStack stack)
	{
		byte charge = stack.stackTagCompound == null ? 0 : getCharge(stack);
		float damage = KATAR_BASE_ATTACK + charge; // Sword

		Multimap<String, AttributeModifier> multimap = super.getAttributeModifiers(stack);
		multimap.put(SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName(), new AttributeModifier(field_111210_e, "Weapon modifier", damage, 0));
		return multimap;
	}
}
