package moze_intel.projecte.gameObjs.items.tools;

import com.google.common.collect.Multimap;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.config.ProjectEConfig;
	import moze_intel.projecte.gameObjs.ObjHandler;
	import moze_intel.projecte.gameObjs.entity.EntityImmortalItem;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ParticlePKT;
import moze_intel.projecte.network.packets.StarSectionDigPKT;
import moze_intel.projecte.rendering.StarSectionPreviewRenderer;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.ItemHelper;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.PlayerHelper;
import moze_intel.projecte.utils.ToolSetting;
import moze_intel.projecte.utils.WorldHelper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockClay;
import net.minecraft.block.BlockDirt;
import net.minecraft.block.BlockGrass;
import net.minecraft.block.BlockGravel;
import net.minecraft.block.BlockSand;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.ForgeDirection;

import java.util.ArrayList;
import java.util.List;

public class RedStar extends PEToolBase
{
	/** 挖掘等级：所有工具类与各材质的镐都按 12 算，比旧版的 4 高一大截（GT 的高级矿脉才挖得动）。 */
	private static final int HARVEST_LEVEL = 12;
	/** 精确挖掘的无法破坏窗口（tick）：10 tick = 0.5s，够挡住一次连点把机器削掉一片。 */
	private static final int PRECISION_BREAK_WINDOW = 10;
	/** 区段清理的一边长度，与区块对齐的 16。 */
	private static final int SECTION_SIZE = 16;
	/** 区段清理的服务端校验半径（格）：超过这个距离的段视为伪造包。 */
	public static final int SECTION_MAX_DISTANCE = 32;
	/** 流体湮灭的重扫间隔（tick）：5Hz，避免每 tick 扫 33³ 个方块。 */
	private static final int FLUID_SCAN_INTERVAL = 10;

	public RedStar()
	{
		// 模式表清空：挖掘范围改由"精确挖掘开关 + 深/宽/高三个数值"决定，原来的五档模式全部作废。
		// 第二个参数是充能等级（ItemMode.numModes 取自 modeDescrp.length，不是这个 byte），保持 4 不变；
		// 空数组会让 G 键与父类的"模式: xxx" tooltip 行自动失效（RedKatar 同一做法）。
		super("rm_morning_star", (byte) 4, new String[0]);
		this.setNoRepair();
		this.peToolMaterial = "rm_tools";
		this.pePrimaryToolClass = "morning_star";

		this.harvestMaterials.add(Material.grass);
		this.harvestMaterials.add(Material.ground);
		this.harvestMaterials.add(Material.sand);
		this.harvestMaterials.add(Material.snow);
		this.harvestMaterials.add(Material.clay);

		this.harvestMaterials.add(Material.iron);
		this.harvestMaterials.add(Material.anvil);
		this.harvestMaterials.add(Material.rock);

		this.harvestMaterials.add(Material.wood);
		this.harvestMaterials.add(Material.plants);
		this.harvestMaterials.add(Material.vine);

		this.secondaryClasses.add("pickaxe");
		this.secondaryClasses.add("chisel");
		this.secondaryClasses.add("shovel");
		this.secondaryClasses.add("axe");

		this.secondaryClasses.add("wrench");
		this.secondaryClasses.add("wirecutter");

		for (String str : secondaryClasses)
			setHarvestLevel(str, HARVEST_LEVEL);
		setHarvestLevel(pePrimaryToolClass, HARVEST_LEVEL);
	}

	/**
	 * 父类固定回答 4；这里跟着构造器一起抬到 12，否则 GT 判断"能不能挖"走的是这个方法。
	 */
	@Override
	public int getHarvestLevel(ItemStack stack, String toolClass)
	{
		if (this.pePrimaryToolClass.equals(toolClass) || this.secondaryClasses.contains(toolClass))
			return HARVEST_LEVEL;
		return -1;
	}

	private void ensureFortune(ItemStack stack) {
		if (EnchantmentHelper.getEnchantmentLevel(Enchantment.fortune.effectId, stack) < 3)
			stack.addEnchantment(Enchantment.fortune, 3);
	}

	@Override
	public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> list) {
		ItemStack star = new ItemStack(this);
		star.addEnchantment(Enchantment.fortune, 3);
		list.add(star);
	}

	@Override
	public void onCreated(ItemStack stack, World world, EntityPlayer player) {
		super.onCreated(stack, world, player);
		ensureFortune(stack);
	}

	@Override
	public void onUpdate(ItemStack stack, World world, Entity entity, int slot, boolean isHeld)
	{
		// 父类保证 NBT 存在，之后的 getMode / getTagCompound 才不会 NPE
		super.onUpdate(stack, world, entity, slot, isHeld);

		if (world.isRemote)
			return;

		if (!(entity instanceof EntityPlayer player))
			return;

		syncSilkTouch(stack);
		annihilateFluids(stack, world, player, isHeld);
	}

	// 模式表已清空，Mode 键不再被读取，故迁移代码一并移除

	/**
	 * 精准采集开关与附魔对齐。{@code addEnchantment} 是无条件 append 的，所以先读等级再决定加不加，
	 * 否则每 tick 都会往 ench 里堆一条精准采集。
	 */
	private static void syncSilkTouch(ItemStack stack)
	{
		final boolean wanted = ToolSetting.STAR_SILK_TOUCH.isEnabled(stack);
		final int level = EnchantmentHelper.getEnchantmentLevel(Enchantment.silkTouch.effectId, stack);

		if (wanted)
		{
			if (level < 1)
				stack.addEnchantment(Enchantment.silkTouch, 1);
			return;
		}

		if (level >= 1)
			removeSilkTouch(stack);
	}

	/** 倒序遍历 ench 列表按 id 摘除，覆盖历史上已经被堆出来的重复项。 */
	private static void removeSilkTouch(ItemStack stack)
	{
		final NBTTagCompound nbt = stack.stackTagCompound;

		if (nbt == null)
			return;

		final NBTTagList ench = nbt.getTagList("ench", 10);

		for (int i = ench.tagCount() - 1; i >= 0; i--)
		{
			if (ench.getCompoundTagAt(i).getShort("id") == Enchantment.silkTouch.effectId)
				ench.removeTag(i);
		}
	}

	/**
	 * 流体湮灭：拿着工具、开关开、精确挖掘关时，每 10 tick 把玩家周围半径内的液体方块清成空气。
	 * 半径是 [-r..r]³ 的立方体（面板可调 1..16），所以 5Hz 节流是必须的——每 tick 扫一遍就是 33³ 次读取。
	 */
	private void annihilateFluids(ItemStack stack, World world, EntityPlayer player, boolean isHeld)
	{
		if (!isHeld || !ToolSetting.STAR_FLUID_ANNIHILATION.isEnabled(stack))
			return;

		// 精确挖掘要求"什么都不许顺手破坏"，流体湮灭属于顺手破坏
		if (ToolSetting.STAR_PRECISION.isEnabled(stack))
			return;

		if (world.getTotalWorldTime() % FLUID_SCAN_INTERVAL != 0L)
			return;

		final int radius = ToolSetting.STAR_FLUID_RADIUS.getInt(stack);
		final int centerX = MathHelper.floor_double(player.posX);
		final int centerY = MathHelper.floor_double(player.posY);
		final int centerZ = MathHelper.floor_double(player.posZ);

		for (int x = centerX - radius; x <= centerX + radius; x++)
		{
			for (int z = centerZ - radius; z <= centerZ + radius; z++)
			{
				if (!world.blockExists(x, 0, z))
					continue;

				for (int y = centerY - radius; y <= centerY + radius; y++)
				{
					final Block block = world.getBlock(x, y, z);

					// 硬度 < 0 的是技术方块（世界边界、传送门块一类），不许蒸发
					if (!block.getMaterial().isLiquid() || block.getBlockHardness(world, x, y, z) < 0.0F)
						continue;

					world.setBlockToAir(x, y, z);

					// 粒子只发一小部分，否则 5Hz × 上百格是纯粹的带宽浪费
					if (world.rand.nextInt(24) == 0)
						PacketHandler.sendToAllAround(new ParticlePKT("largesmoke", x, y, z),
							new NetworkRegistry.TargetPoint(world.provider.dimensionId, x + 0.5D, y + 0.5D, z + 0.5D, 32));
				}
			}
		}
	}

	@Override
	public boolean hitEntity(ItemStack stack, EntityLivingBase damaged, EntityLivingBase damager)
	{
		if (!damager.worldObj.isRemote) {
			damaged.hurtResistantTime = 0; // 清除无敌帧
			attackWithCharge(stack, damaged, damager, STAR_BASE_ATTACK);
		}
		return true;
	}

	@Override
	public boolean onBlockStartBreak(ItemStack stack, int x, int y, int z, EntityPlayer player)
	{
		// 精确挖掘：客户端拦断，挖穿一个方块后 0.5s 内再点左键不会破坏任何东西
		if (player.worldObj.isRemote && ToolSetting.STAR_PRECISION.isEnabled(stack))
		{
			if (stack.stackTagCompound == null)
				stack.stackTagCompound = new NBTTagCompound();

			final long lastBreak = stack.stackTagCompound.getLong("PE_LastPrecisionBreak");
			final long currentTime = player.worldObj.getTotalWorldTime();

			if (currentTime - lastBreak < PRECISION_BREAK_WINDOW)
				return true;

			stack.getTagCompound().setLong("PE_LastPrecisionBreak", currentTime);
		}
		return false;
	}

	@Override
	public boolean onBlockDestroyed(ItemStack stack, World world, Block block, int x, int y, int z, EntityLivingBase eLiving)
	{
		if (world.isRemote || !(eLiving instanceof EntityPlayer player))
			return true;

		// 精确挖掘：只挖命中的那一个方块，深/宽/高整组失效
		if (!ToolSetting.STAR_PRECISION.isEnabled(stack))
			digCustomVolume(stack, world, player, x, y, z);

		return true;
	}

	/**
	 * 左键的成盒挖掘。
	 *
	 * <p><b>三轴的量纲不一样</b>（这是用户明确指定的口径，改之前先看这条）：</p>
	 * <ul>
	 *   <li><b>深度</b> = 参数本身。沿"挖进去"的方向（命中面法线的反方向）从命中方块起算，n 就是 n 格。</li>
	 *   <li><b>宽度 / 高度</b> = 半宽。实际跨度是 <b>2n-1</b> 格，<b>以命中方块为中心</b>两侧对称展开
	 *       （n=1 → 只有命中方块，n=2 → 3 格，n=3 → 5 格）。</li>
	 * </ul>
	 *
	 * <p>轴口径：深度轴落在 Y 轴上时，高度轴取玩家水平朝向轴（yaw 0/180 → Z，90/270 → X），宽度轴取另一条水平轴；
	 * 深度轴在水平面上时，高度轴 = Y，宽度轴 = 与深度轴不同的那条水平轴。</p>
	 *
	 * <p>默认 1/1/1 时盒子只有命中方块本身，而它在 {@code onBlockDestroyed} 被调用时已经被原版挖掉了，
	 * 所以这里什么都不做——旧行为不变。</p>
	 */
	private void digCustomVolume(ItemStack stack, World world, EntityPlayer player, int x, int y, int z)
	{
		// 配置的本义是"关掉所有半径挖掘"：左键这个盒子也是半径挖掘，与 AOE 成盒挖掘保持同一道闸门
		if (ProjectEConfig.disableAllRadiusMining)
			return;

		final int depth = ToolSetting.STAR_DEPTH.getInt(stack);
		final int width = ToolSetting.STAR_WIDTH.getInt(stack);
		final int height = ToolSetting.STAR_HEIGHT.getInt(stack);

		// 命中面：与父类 AOE 成盒挖掘同一套取法（方块已被挖掉，射线打到的是它后面的那个面，法线方向不变）
		final MovingObjectPosition mop = this.getMovingObjectPositionFromPlayer(world, player, false);
		final ForgeDirection face = mop != null && mop.typeOfHit == MovingObjectType.BLOCK
			? ForgeDirection.getOrientation(mop.sideHit) : ForgeDirection.UP;

		// 深度轴 = 命中面法线的反方向（挖上面 → -Y）
		final int depthX = -face.offsetX;
		final int depthY = -face.offsetY;
		final int depthZ = -face.offsetZ;

		final int heightX;
		final int heightY;
		final int heightZ;
		final int widthX;
		final int widthY;
		final int widthZ;

		if (depthY != 0)
		{
			final int dir = MathHelper.floor_double(player.rotationYaw * 4.0F / 360.0F + 0.5D) & 3;

			if (dir == 0 || dir == 2)
			{
				heightX = 0; heightY = 0; heightZ = 1;
				widthX = 1; widthY = 0; widthZ = 0;
			}
			else
			{
				heightX = 1; heightY = 0; heightZ = 0;
				widthX = 0; widthY = 0; widthZ = 1;
			}
		}
		else
		{
			heightX = 0; heightY = 1; heightZ = 0;

			if (depthX != 0)
			{
				widthX = 0; widthY = 0; widthZ = 1;
			}
			else
			{
				widthX = 1; widthY = 0; widthZ = 0;
			}
		}

		// 宽度/高度是"半宽 n"，实际跨度是 2n-1（n=1 只有命中方块本身，n=2 是 3 格），以命中方块为中心；
		// 深度不是：它从命中方块起往挖进去的方向数，n 就是 n 格。
		final int heightReach = height - 1;
		final int widthReach = width - 1;

		// 三条正交轴各自贡献一段区间（区间用"相对命中方块的偏移"表示），合并成世界坐标上的闭区间，
		// 再按 x→z→y 遍历（缓存友好）
		final int[] xs = {x, x};
		final int[] ys = {y, y};
		final int[] zs = {z, z};
		accumulateAxis(xs, ys, zs, depthX, depthY, depthZ, 0, depth - 1);
		accumulateAxis(xs, ys, zs, heightX, heightY, heightZ, -heightReach, heightReach);
		accumulateAxis(xs, ys, zs, widthX, widthY, widthZ, -widthReach, widthReach);

		final List<ItemStack> drops = new ArrayList<>();

		for (int i = xs[0]; i <= xs[1]; i++)
		{
			for (int k = zs[0]; k <= zs[1]; k++)
			{
				if (!world.blockExists(i, 0, k))
					continue;

				for (int j = ys[0]; j <= ys[1]; j++)
				{
					final Block target = world.getBlock(i, j, k);

					if (target == Blocks.air || target.getBlockHardness(world, i, j, k) < 0.0F)
						continue;

					if (!PlayerHelper.hasBreakPermission((EntityPlayerMP) player, i, j, k))
						continue;

					drops.addAll(WorldHelper.getBlockDrops(world, player, target, stack, i, j, k));
					world.setBlockToAir(i, j, k);
				}
			}
		}

		handleDropsDirectly(world, player, drops, x, y, z);
	}

	/**
	 * 把一条轴向量的区间 [from, to] 并进包围盒：因为三条轴互相正交，每个世界轴的最小/最大值可以各自独立累加。
	 */
	private static void accumulateAxis(int[] xs, int[] ys, int[] zs, int axisX, int axisY, int axisZ, int from, int to)
	{
		final int low = Math.min(axisX * from, axisX * to);
		final int high = Math.max(axisX * from, axisX * to);
		xs[0] += low;
		xs[1] += high;

		final int lowY = Math.min(axisY * from, axisY * to);
		final int highY = Math.max(axisY * from, axisY * to);
		ys[0] += lowY;
		ys[1] += highY;

		final int lowZ = Math.min(axisZ * from, axisZ * to);
		final int highZ = Math.max(axisZ * from, axisZ * to);
		zs[0] += lowZ;
		zs[1] += highZ;
	}

	/**
	 * 区段清理的落点：把 (x,y,z) 所在的 16³ 区段一次性挖空。校验（手持本工具、区段清理开关开、精确挖掘关、
	 * 服务器允许半径挖掘、目标段落在玩家附近）在 {@code StarSectionDigPKT.Handler} 里，这里只管挖。
	 *
	 * <p>做成 static 是因为包线程里没有 {@code RedStar} 的实例引用，而 {@code handleDropsDirectly}
	 * 是父类的 protected 实例方法；{@code stack.getItem()} 就是注册表里那把唯一的钉头锤，从它上面取实例最省。</p>
	 */
	public static void digSection(ItemStack stack, World world, EntityPlayer player, int x, int y, int z)
	{
		if (world.isRemote || !(player instanceof EntityPlayerMP) || !(stack.getItem() instanceof RedStar star))
			return;

		// >>4<<4 等价于 &~15，但对负坐标也是向下取整到段边界，不会因补码把段算到隔壁去
		final int startX = (x >> 4) << 4;
		final int startY = (y >> 4) << 4;
		final int startZ = (z >> 4) << 4;

		final List<ItemStack> drops = new ArrayList<>();

		for (int i = startX; i < startX + SECTION_SIZE; i++)
		{
			for (int k = startZ; k < startZ + SECTION_SIZE; k++)
			{
				if (!world.blockExists(i, 0, k))
					continue;

				for (int j = startY; j < startY + SECTION_SIZE; j++)
				{
					final Block target = world.getBlock(i, j, k);

					if (target == Blocks.air || target.getBlockHardness(world, i, j, k) < 0.0F)
						continue;

					if (!PlayerHelper.hasBreakPermission((EntityPlayerMP) player, i, j, k))
						continue;

					drops.addAll(WorldHelper.getBlockDrops(world, player, target, stack, i, j, k));
					world.setBlockToAir(i, j, k);
				}
			}
		}

		star.handleDropsDirectly(world, player, drops, player.posX, player.posY, player.posZ);
		PlayerHelper.swingItem(player);
		world.playSoundAtEntity(player, "projecte:item.pedestruct", 1.0F, 1.0F);
	}

	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		// 精确挖掘开着时右键全禁：批量挖掘、矿脉、区段清理一个都不许发生
		if (ToolSetting.STAR_PRECISION.isEnabled(stack))
			return stack;

		if (ToolSetting.STAR_SECTION_DIG.isEnabled(stack))
		{
			// 区段清理：客户端负责上膛/发车，服务端只在收到包后（Handler 里）才动手
			if (world.isRemote)
				handleSectionRightClick(world, player);

			return stack;
		}

		if (world.isRemote)
			return stack;

		if (ProjectEConfig.pickaxeAoeVeinMining)
			mineOreVeinsInAOE(stack, player);

		MovingObjectPosition mop = this.getMovingObjectPositionFromPlayer(world, player, true);
		if (mop == null) return stack;

		if (mop.typeOfHit != MovingObjectType.BLOCK) return stack;

		Block block = world.getBlock(mop.blockX, mop.blockY, mop.blockZ);

		if (block instanceof BlockGravel || block instanceof BlockClay) {
			if (ProjectEConfig.pickaxeAoeVeinMining)
				digAOE(stack, world, player, false, 0);
			else tryVeinMine(stack, player, mop);
		}
		else if (ItemHelper.isOre(block, world.getBlockMetadata(mop.blockX, mop.blockY, mop.blockZ))) {
			if (!ProjectEConfig.pickaxeAoeVeinMining)
				tryVeinMine(stack, player, mop);
		}
		else if (block instanceof BlockGrass || block instanceof BlockDirt || block instanceof BlockSand)
			digAOE(stack, world, player, false, 0);
		else digAOE(stack, world, player, true, 0);
		return stack;
	}

	/**
	 * 客户端右键盘点：第一次只上膛（记下段号 + 画线框 + 聊天提示），再对同一段右键才发车。
	 * 换段就等于重新上膛到新的那一段，不会拿旧段去挖。
	 *
	 * <p>这一段只在客户端执行；服务端侧这个方法会被 FML 按 {@code @SideOnly} 剥掉。</p>
	 */
	@SideOnly(Side.CLIENT)
	private void handleSectionRightClick(World world, EntityPlayer player)
	{
		final MovingObjectPosition mop = this.getMovingObjectPositionFromPlayer(world, player, false);

		if (mop == null || mop.typeOfHit != MovingObjectType.BLOCK)
			return;

		final int cellX = (mop.blockX >> 4) << 4;
		final int cellY = (mop.blockY >> 4) << 4;
		final int cellZ = (mop.blockZ >> 4) << 4;

		if (!StarSectionPreviewRenderer.isArmedAt(cellX, cellY, cellZ))
		{
			StarSectionPreviewRenderer.arm(cellX, cellY, cellZ);
			player.addChatComponentMessage(new ChatComponentTranslation("pe.tool.star.section.armed"));
			return;
		}

		StarSectionPreviewRenderer.disarm();
		PacketHandler.sendToServer(new StarSectionDigPKT(cellX, cellY, cellZ));
	}

	@Override
	public float getDigSpeed(ItemStack stack, Block block, int metadata)
	{
		if (block == ObjHandler.matterBlock || block == ObjHandler.dmFurnaceOff || block == ObjHandler.dmFurnaceOn
			|| block == ObjHandler.rmFurnaceOff || block == ObjHandler.rmFurnaceOn)
		{
			return 1200000.0F;
		}

		// 强制破坏不在这里做：这个方法拿不到世界与坐标，GT 方块的 getBlockHardness 会 deref world（NPE 或恒 0）。
		// 1.0s 的提速挪到 RedStarBreakSpeedHandler 的 PlayerEvent.BreakSpeed 上。
		return baseDigSpeed(stack, block, metadata) + 48.0F;
	}

	/**
	 * 按父类 rm_tools 的公式自己算一遍"原速"。
	 *
	 * <p>不能直接调 {@code super.getDigSpeed}：它里面是 {@code canHarvestBlock(block, stack)} 的<b>虚调用</b>，
	 * 而本类为了强制破坏把那个方法覆写成了"开关开就恒真"，于是 super 会把它当成"什么都能采"，
	 * 原速永远走 16 + 14 × 充能 那一支，任何方块都会变成一秒内挖穿（甚至更快），1.0s 的指标形同虚设。
	 * 这里用父类同一套判据（材质表 + ForgeHooks 的工具判定，两者都不经过 {@code canHarvestBlock}）自算。</p>
	 */
	private float baseDigSpeed(ItemStack stack, Block block, int metadata)
	{
		if (harvestMaterials.contains(block.getMaterial()) || ForgeHooks.canToolHarvestBlock(block, metadata, stack))
			return 16.0F + 14.0F * getCharge(stack);

		return 1.0F;
	}

	@Override
	public boolean canHarvestBlock(Block block, ItemStack stack)
	{
		// 强制破坏的"什么都能挖"就是靠这一句：拿到 canHarvest 的 30 除数与正常掉落
		if (ToolSetting.STAR_FORCE_BREAK.isEnabled(stack) && !ToolSetting.STAR_PRECISION.isEnabled(stack))
			return true;

		return super.canHarvestBlock(block, stack);
	}

	/**
	 * 掉落物不朽：钉头锤挖出来的东西不许被岩浆、爆炸或时间抹掉。
	 * Forge 的自定义实体机制会在生成 ItemEntity 时改走这里的工厂方法。
	 */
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
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltips, boolean unused)
	{
		// 模式表为空，父类（ItemMode）不会输出"模式: xxx"那一行
		super.addInformation(stack, player, tooltips, unused);

		// 顺序与面板枚举一致，便于逐项对照
		addToggleLine(tooltips, stack, ToolSetting.STAR_PRECISION);
		addToggleLine(tooltips, stack, ToolSetting.STAR_ENRICH);
		addToggleLine(tooltips, stack, ToolSetting.STAR_SECTION_DIG);
		addToggleLine(tooltips, stack, ToolSetting.STAR_FLUID_ANNIHILATION);
		addToggleLine(tooltips, stack, ToolSetting.STAR_FORCE_BREAK);
		addToggleLine(tooltips, stack, ToolSetting.STAR_SILK_TOUCH);

		// 成盒挖掘的三个维度分开显示：lang 里只有单项键，没有 "深度×宽度×高度" 的合并键
		addValueLine(tooltips, stack, ToolSetting.STAR_DEPTH);
		addValueLine(tooltips, stack, ToolSetting.STAR_WIDTH);
		addValueLine(tooltips, stack, ToolSetting.STAR_HEIGHT);
		addValueLine(tooltips, stack, ToolSetting.STAR_FLUID_RADIUS);

		tooltips.add(StatCollector.translateToLocalFormatted("pe.tool.hint.panel",
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
	}

	private static void addToggleLine(List<String> tooltips, ItemStack stack, ToolSetting setting)
	{
		final boolean enabled = setting.isEnabled(stack);

		tooltips.add(StatCollector.translateToLocal(setting.langKey) + ": "
			+ (enabled ? EnumChatFormatting.GREEN : EnumChatFormatting.RED)
			+ StatCollector.translateToLocal(enabled ? "pe.gem.enabled" : "pe.gem.disabled"));
	}

	private static void addValueLine(List<String> tooltips, ItemStack stack, ToolSetting setting)
	{
		final int value = setting.getInt(stack);
		final int span = setting.spanOf(value);
		String line = StatCollector.translateToLocal(setting.langKey) + ": " + EnumChatFormatting.AQUA + value;

		// 宽度/高度存的是"半宽 n"，实际跨度 2n-1；把算出来的跨度直接写在括号里，免得玩家以为 n 就是格数
		if (span != value)
			line += " (" + span + " " + StatCollector.translateToLocal("pe.gem.unit.blocks") + ")";

		tooltips.add(line);
	}

	@Override
	public Multimap<String, AttributeModifier> getAttributeModifiers(ItemStack stack)
	{
		byte charge = stack.stackTagCompound == null ? 0 : getCharge(stack);
		float damage = STAR_BASE_ATTACK + charge;

		Multimap<String, AttributeModifier> multimap = super.getAttributeModifiers(stack);
		multimap.put(SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName(), new AttributeModifier(field_111210_e, "Weapon modifier", damage, 0));
		return multimap;
	}
}
