package moze_intel.projecte.gameObjs.items;

import baubles.api.BaubleType;
import baubles.api.IBauble;
import cofh.api.energy.IEnergyReceiver;
import com.google.common.collect.Sets;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IEnergyConnected;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.util.GTModHandler;
import ic2.api.energy.tile.IEnergySink;
import moze_intel.projecte.api.item.IItemEmc;
import moze_intel.projecte.api.item.IModeChanger;
import moze_intel.projecte.api.timewatch.ITimeWatchAccelerator;
import moze_intel.projecte.api.timewatch.TimeWatchAcceleratorRegistry;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.gui.GUITimeWatch;
import moze_intel.projecte.gameObjs.items.timewatch.MeasuredPollAccelerator;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchBindings;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchContainer;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchEnergy;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPlayerData;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchTemporal;
import moze_intel.projecte.gameObjs.tiles.AEGUTile;
import moze_intel.projecte.integration.ae2.AEIntegration;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.TimeWatchActionPKT;
import moze_intel.projecte.network.packets.TimeWatchSyncPKT;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.PEKeybind;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;
import net.minecraftforge.fluids.IFluidHandler;
import org.lwjgl.input.Keyboard;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 时间洪流怀表：<b>四个模式 + 四页面板</b>的单件物品。
 * <ul>
 *   <li>模式 0 世界时间：五态（倒流/静止/减速/加速 + 不干预）+ 只向前的跳转，见 {@link #applyWorldTime}；</li>
 *   <li>模式 1 Tile 加速：潜行右键方块绑定，按绑定表加速（{@link #accelerateTargets}）；</li>
 *   <li>模式 2 AE 加速：本任务只做占位页，绑定表复用（{@code mode = 2}），加速逻辑不在这里；</li>
 *   <li>模式 3 临时加速：非潜行右键那格应用、潜行右键那格收回，按 {@code tick × 256 EMC} 一次付清。</li>
 * </ul>
 * 模式（item damage 0..3）只决定<b>绑定归哪张表、面板画哪一页</b>；四个模式的加速状态各自独立、同时生效，
 * 所以没有「开/关总闸」——某一路要不要跑，由它自己的状态说话（见 {@link #applyAcceleration}）。
 * <p>
 * 潜行右键空气 = 打开当前模式那一页；潜行右键方块 = 各模式自己的操作（绑定 / 收回），永不开面板。
 * <p>
 * 无线系统分两类绑定：type=0 被加速的机器（消耗怀表额度），type=1 被抽电的动力源。
 * 动力源有两种：GT 的 EU 输出方块（drainEnergyUnits 抽电）与 AEGU/UEGA 的 EMC 缓存
 * （1 EMC → 2.5 EU，走 {@link AEGUTile#withdrawEmc(long)}），见 {@link #siphonAt}。
 * <b>抽取只有一条通道</b>：面板上逐行打开的 [汲取] 开关，每秒（20 tick）跑一轮，见 {@link #siphonSources}；
 * 没有任何每 tick 遍历绑定抽方块的电的路径。
 * 绑定与额度都挂在玩家身上（同一玩家的所有怀表共享一份），读写见 {@link TimeWatchPlayerData}；额度全程 BigInteger。
 */
@Optional.Interface(iface = "baubles.api.IBauble", modid = "Baubles")
public class TimeWatch extends ItemCharge implements IModeChanger, IBauble, IFluidContainerItem
{
	/**
	 * 蒸汽罐容量（mB，long）。存量必须是 long：{@link IFluidContainerItem} 的 int 只该限制<b>单次吞吐</b>，
	 * 不该限制累计存量，所以内部给到 1e12，只有 NBT 与显示会约束它（验收 6）。
	 */
	public static final long STEAM_CAPACITY_MB = 1_000_000_000_000L;
	/** 蒸汽罐的 NBT 键。写 long；旧存档写的是 int，按 tag 类型回退读得出来（见 {@link #getSteamMB(ItemStack)}）。 */
	private static final String NBT_STEAM = "SteamMB";
	/** 怀表 EMC 缓存的 NBT 键（long）。它是怀表<b>唯一</b>的 EMC 池，不看玩家转化 EMC。 */
	private static final String NBT_WATCH_EMC = "WatchEmc";
	/**
	 * 缓存的标称容量，同时是「低于半满才抽星」的那条半满线。
	 * <p>
	 * 面板把它显示成「几乎无限」：它不是物理上限，只是给 6 级终焉之星以外的数值一个可见参照，
	 * 也是 {@link #addWatchEmc} 饱和加的封顶值（没有它，燃料/星光反复灌会溢出成负数）。
	 */
	public static final long WATCH_EMC_CAPACITY = 1_000_000_000_000_000_000L;
	/**
	 * 单次从能量之星抽取的上限。巨星星（6 级终焉 = 5.9e22 EMC）一次抽干会把 long 和这一 tick 的
	 * 时间预算一起顶爆；按每 {@link #SLOT_SERVICE_INTERVAL_TICKS} tick 一批算，2e6 EMC/秒已经远超
	 * 任何机器的电费量级。
	 */
	private static final long STAR_EXTRACT_MAX = 1_000_000L;
	/**
	 * 槽位服务的节流间隔（tick）：星的抽取与燃料的燃烧都按它走，10 = 每秒两次。
	 * <p>
	 * 为什么不是每 tick：{@code IItemEmc.extractEmc} 与 {@code EMCHelper.getEmcValue} 都可能分配对象，
	 * 而缓存是个 e18 的池子，每 0.5 秒灌一批完全够付账；把频率降 10 倍，收益是这 10 倍的成本。
	 */
	private static final long SLOT_SERVICE_INTERVAL_TICKS = 10L;
	// 保留字段与 blacklist(Class) 公开方法：语义已从「跳过加速」改为「拒绝绑定该类方块」
	private static final Set<String> internalBlacklist = Sets.newHashSet(
		"moze_intel.projecte.gameObjs.tiles.DMPedestalTile",
		"Reika.ChromatiCraft.TileEntity.AOE.TileEntityAccelerator",
		"com.sci.torcherino.tile.TileTorcherino",
		"com.sci.torcherino.tile.TileCompressedTorcherino"
	);

	// 一毫秒的纳秒数：全局预算按「毫秒档位 × 本常量」折算（规格 21.4）。
	// 同时是一次 onUpdate 里所有绑定共享的默认预算窗口
	public static final long TICK_BUDGET_NANOS = 1_000_000L;
	// 注册表没有匹配项时使用的兜底加速器：实测倍率 + 等时间片 + MSPT 熔断（规格第二十一节）
	private static final ITimeWatchAccelerator FALLBACK = MeasuredPollAccelerator.INSTANCE;
	// 轮询起点（规格 21.5）：上一次在本玩家的加速目标列表里停下的位置。
	// 该位置属于玩家/怀表维度（不是方块维度），所以键是玩家，弱引用防止玩家下线后残留
	private static final Map<EntityPlayer, Integer> POLL_CURSOR = new WeakHashMap<>();
	// GT 机器的加速器：真正的付款在 mixin 里发生，所以 getCostPerTick 恒为 0（规格 12.8）
	private static final ITimeWatchAccelerator GT_ACCELERATOR = new GTMachineAccelerator();
	// 绑定与额度挂在玩家身上，同一玩家的每块怀表都会走 onUpdate：本表保证一个游戏 tick 只推进一遍
	private static final Map<EntityPlayer, Long> LAST_APPLIED_TICK = new WeakHashMap<>();
	// 上一 tick 真的被加速过的机器（按玩家、按对象同一性）。绑定被移除时靠它清掉那台机器缓存的单价，
	// 见 TimeWatchPaymentContext 与 PeTtTimeWatchMultiBlockMixin 的停止条件清单
	private static final Map<EntityPlayer, Set<Object>> LAST_ACCELERATED = new WeakHashMap<>();
	// 客户端只渲染服务端快照，持有怀表时按秒推一次
	private static final Map<EntityPlayer, Long> LAST_SYNC_TICK = new WeakHashMap<>();
	/**
	 * 汲取按「秒」去重：同一玩家同一秒只抽一轮。键是玩家、弱引用，玩家下线即回收
	 * （与 {@link #LAST_APPLIED_TICK} / {@link #LAST_SYNC_TICK} 同一写法）。
	 */
	private static final Map<EntityPlayer, Long> LAST_SIPHON_SECOND = new WeakHashMap<>();
	private static final long SYNC_INTERVAL_TICKS = 20L;
	/**
	 * 「静止」的冻结锚点：世界 -> {冻结时刻, 最近一次写入时的 totalWorldTime}。
	 * <p>
	 * 每 tick 写回<b>同一个</b>数，世界时间才停住；如果每 tick 现取一次 {@code worldTime} 再写回，
	 * 取到的就是这一 tick 已经走过去的值，等于什么都没做。所以<b>抓一次、之后一直用那一个</b>。
	 * <p>
	 * 第二个分量是失效判据：离开「静止」或整块怀表脱离热键栏之后，锚点会留在表里；
	 * 隔了很久再进「静止」若直接用旧锚点，世界会被一把拽回几分钟前。因此「上一次写入不是上一 tick」
	 * 就当作新的一轮，重新抓当前时刻。
	 */
	private static final Map<World, long[]> STILL_ANCHOR = new WeakHashMap<>();

	/**
	 * [汲取] 的间隔：每 20 tick（1 秒）跑一轮。判据是 {@code getTotalWorldTime() % 20 == 0}，
	 * 所以同一 tick 内所有玩家、所有开关都只跑一轮，不存在「按绑定条数放大频率」。
	 */
	private static final long SIPHON_INTERVAL_TICKS = 20L;
	/**
	 * 「单次抽干」的循环上限。每轮取一批（动力仓按输出电流一批、流体按 1e9 mB 一批），
	 * 所以这个数字是「最多抽几批」，<b>不是</b>无界 while —— 即使方块每轮都被重新填满，
	 * 一轮汲取最多也只做这么多次抽干，绝不会把服务端卡在这个循环里。
	 */
	private static final int SIPHON_MAX_ROUNDS = 64;
	/** 流体一轮最多抽 1e9 mB（int 量级，远小于蒸汽罐 1e12 的容量）：抽不完就下一轮继续 */
	private static final long SIPHON_FLUID_BATCH_MB = 1_000_000_000L;
	/** 绑定行显示名的长度上限：面板一行放不下更长的名字，也避免包被撑大 */
	private static final int NAME_MAX_CHARS = 32;
	/**
	 * 抽流体时依次尝试的面。{@code UNKNOWN} 排第一：GT 的 {@code BaseMetaTileEntity.drain} 对
	 * {@code UNKNOWN} 直接跳过「这个面能不能输出」的检查（只认 {@code isLiquidOutput} 的机器
	 * 否则永远抽不出来），非 GT 的 {@code IFluidHandler} 拿它当「任意面」的通常写法。
	 */
	private static final ForgeDirection[] SIPHON_SIDES = new ForgeDirection[] {
		ForgeDirection.UNKNOWN, ForgeDirection.DOWN, ForgeDirection.UP,
		ForgeDirection.NORTH, ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.EAST
	};

	/**
	 * 怀表把 AEGU / UEGA 当动力源时的汇率：<b>1 EMC → 2.5 EU</b>。全工程只此一处，改汇率只改这一行。
	 * <p>
	 * 与 {@code AEGUTile.EU_PER_EMC}（12.5 EU/EMC，AEGU → GT 机器灌电）是<b>两条互不相干的路</b>：
	 * 那条是 AEGU 往自己绑定的 GT 机器灌电，这条是怀表从 AEGU 的缓存里取能进玩家额度。
	 * 所以这里绝不复用 AEGUTile 的常量，也不要让两边互相「对齐」。
	 * <p>
	 * 实际运算全部走整数（见 {@link #euFromEmc(long)}），
	 * double 只作为汇率的事实来源写在注释与文档里。
	 */
	private static final double EU_PER_EMC = 2.5D;
	// 由上面那条汇率推出来的整数比例：分子 = round(EU_PER_EMC × 2) = 5、分母 2，即 5/2 = 2.5。
	// 整数除法天然向下取整，绝不凭空多发 EU；改汇率只改 EU_PER_EMC 一行，这里跟着走。
	private static final long EMC_TO_EU_NUM = Math.round(EU_PER_EMC * 2.0D);
	private static final long EMC_TO_EU_DEN = 2L;

	// ---------------------------------------------------------------- 临时取证开关（Bug C）
	/**
	 * <b>临时</b>探针开关：只往<b>聊天栏</b>打 {@code [PE TW]} 行，用于定位「GT 机器完全不加速」。
	 * <p>
	 * 为什么必须走聊天栏：本整合包里 {@code PELogger}（log4j）与 {@code System.out} 都不进
	 * {@code latest.log}，写日志等于什么都没发生；聊天栏 / 写文件才是唯一看得见的通道。
	 * <p>
	 * 定位结束后把它改成 {@code false}（{@code private static final} 常量在编译期折叠，改掉后三处探针
	 * 整条语句被消除，不剩任何运行期开销），或直接删掉本段与三处引用。
	 */
	private static final boolean DEBUG_ACCEL = false;
	/** 探针节流：每 20 tick（约 1 秒）最多一条，避免刷屏把聊天栏冲掉 */
	private static final long PROBE_INTERVAL_TICKS = 20L;

	/**
	 * 打印一条 {@code [PE TW]} 探针。调用点自己用 {@code if (DEBUG_ACCEL)} 包住，
	 * 这样常量翻成 false 时连字符串拼接都不会留下。
	 * <p>
	 * 只在服务端推：客户端的 {@code onUpdate} 根本不推进加速（见那里的 isRemote 早退），
	 * 在客户端打出来的一律是没人更新的旧数据。
	 */
	private static void pe$probe(EntityPlayer player, String text)
	{
		World world = player.worldObj;

		if (world == null || world.isRemote) return;
		if (world.getTotalWorldTime() % PROBE_INTERVAL_TICKS != 0L) return;

		player.addChatComponentMessage(new ChatComponentText("[PE TW] " + text));
	}

	@SideOnly(Side.CLIENT)
	private IIcon ringOff;
	@SideOnly(Side.CLIENT)
	private IIcon ringOn;

	public TimeWatch()
	{
		super("time_watch", (byte)2);
		this.setNoRepair();
		// damage 现在是模式索引（0..3），也就是四个真正的变体：与 RingToggle / AlchemicalFuel
		// 用 damage 当变体的写法一致。maxDamage 仍是 0（那不是耐久，是模式），所以不显示耐久条。
		this.setHasSubtypes(true);

		// 物品注册表初始化时一定会跑到这里，比第一次 find 早
		TimeWatchAcceleratorRegistry.register(GT_ACCELERATOR);
	}

	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		// 潜行 + 右键空气 = 打开<b>当前模式</b>那一页，四个模式完全一样：
		// 空气没有指向任何方块，不存在「这一下是绑定还是应用」的歧义。
		// 潜行 + 右键方块走不到这里（{@link #onItemUse} 返回 true 把它挡住了），那一格留给各模式自己的操作。
		if (player.isSneaking())
		{
			if (world.isRemote)
			{
				if (ProjectEConfig.enableTimeWatchWireless)
					openWirelessGui(stack);
				else player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.wireless.disabled"));
			}

			return stack;
		}

		// 非潜行右键空气：旧的「开/关总闸」已随四模式状态机删除，这里什么都不做。
		// 昼夜三态已搬进面板，不再用右键循环；方块上的非潜行右键由 onItemUse 按模式分流。
		return stack;
	}

	/**
	 * 非潜行右键方块（临时加速页）= 对那一格应用限时加速。
	 * <p>
	 * <b>为什么必须写在这里而不是 {@link #onItemUse}</b>：1.7.10 的调用顺序是
	 * {@code Item.onItemUseFirst} → {@code Block.onBlockActivated} → {@code Item.onItemUse}
	 * （{@code ItemInWorldManager.activateBlockOrUseItem}：onItemUseFirst 在第一条语句，随后才
	 * {@code block.onBlockActivated}，最后才 {@code tryPlaceItemIntoWorld}；而且
	 * onBlockActivated 一旦返回 true，onItemUse 根本不执行）。功能性方块（GT 单方块 / 多方块机器）
	 * 的 GUI 就是在 onBlockActivated 里打开的，所以留在 onItemUse 里永远晚一步：GUI 先开，
	 * 玩家看到的是机器界面，加速一次都没应用上。
	 * <p>
	 * <b>为什么客户端返回 false、只有服务端返回 true</b>：{@code PlayerControllerMP.onPlayerRightClick}
	 * 里 onItemUseFirst 返回 true 会<b>在 {@code addToSendQueue(C08PacketPlayerBlockPlacement)} 之前</b>
	 * 就 return，服务端收不到这一下右键 —— 客户端若也返回 true，服务端既不会截断 GUI、也不会应用加速，
	 * 等于没修。所以客户端保持 false 把 C08 发出去；服务端那一次 onItemUseFirst 返回 true，
	 * {@code activateBlockOrUseItem} 在 onBlockActivated 之前就结束，机器 GUI 不再打开。
	 * <p>
	 * 潜行手势一律不碰：潜行时 {@code useBlock = false}（{@code Item.doesSneakBypassUse} 用默认的 false），
	 * onBlockActivated 本来就不执行，这一下照旧经 {@code tryPlaceItemIntoWorld} 落到
	 * {@link #onItemUse} 的潜行分支——绑定 / 改写 / 收回全留在原处。
	 */
	@Override
	public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side, float hitX, float hitY, float hitZ)
	{
		if (player.isSneaking()) return false;
		if (TimeWatchBindings.clampMode(stack.getItemDamage()) != TimeWatchBindings.MODE_TEMP) return false;

		// 客户端只负责把右键发到服务端（见上面那段 why），绝不在本地改世界状态
		if (world.isRemote) return false;

		applyTempBoost(player, world, x, y, z, stack);

		// 返回 true = 这一下右键到此为止：方块不会再响应，机器 GUI 不会打开
		return true;
	}

	@Override
	public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side, float hitX, float hitY, float hitZ)
	{
		int mode = TimeWatchBindings.clampMode(stack.getItemDamage());

		if (player.isSneaking())
		{
			// 潜行 + 右键方块<b>永远不开面板</b>（面板只认潜行 + 右键空气），这一格按模式分流：
			// 临时加速页 = 提前收回那一格；Tile / AE 页 = 建/改绑定；世界时间页没有绑定表，什么都不做。
			if (mode == TimeWatchBindings.MODE_TEMP)
			{
				if (!world.isRemote) cancelTempBoost(player, world, x, y, z, stack);

				return true;
			}

			if (mode == TimeWatchBindings.MODE_TILE || mode == TimeWatchBindings.MODE_AE)
			{
				// 返回 true 阻止同一次右键继续触发 onItemRightClick
				if (!world.isRemote) bindAt(player, world, x, y, z, mode, stack);

				return true;
			}

			return false;
		}

		// 非潜行：临时加速页的「应用」已经挪到 {@link #onItemUseFirst}（那里才抢得在机器 GUI 之前），
		// 这里不能再做一遍 —— applyTempBoost 会再扣一次 EMC。其它页保持原样返回 false，
		// 把这一下交回原版逻辑。
		return false;
	}

	@Override
	public void onUpdate(ItemStack stack, World world, Entity entity, int invSlot, boolean isHeld)
	{
		if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
		if (!ProjectEConfig.enableTimeWatch || !(entity instanceof EntityPlayer player)) return;

		// 客户端只渲染快照，不碰世界状态：昼夜推进只在服务端做。
		// 客户端也推的话，本地时间会和 S03PacketTimeUpdate 下发的服务端时间互相踩，玩家看到时间来回跳。
		if (world.isRemote) return;

		// 世界时间页：只在热键栏(含 Baubles)里生效，且要世界自己的昼夜循环开着。
		// 它<b>与怀表模式无关</b>——模式只决定面板画哪一页，世界时间的效果在任何一页都照样生效。
		if (invSlot <= 8 && world.getGameRules().getGameRuleBooleanValue("doDaylightCycle"))
			applyWorldTime(world, player, stack);

		// 额度与绑定在玩家身上，客户端看不到：持有怀表时每秒推一份快照
		if (ProjectEConfig.enableTimeWatchWireless) pushSnapshot(player, stack);

		// ★ 汲取必须排在下面两道门之前：它本身就是给怀表灌燃料的（EU 额度 / 蒸汽罐），
		//   排在「模式关闭」或「EMC 燃料」之后的话，额度为 0 且玩家 EMC 见底时永远汲取不到，
		//   而汲取又正是唯一能把额度灌起来的路 —— 结构性死锁（2026-11-24 实机复现：
		//   缸里 4,000,000 L 蒸汽、额度 0 EU，蒸汽一动不动）。
		//   频率由 siphonClaim 按「秒」去重 + siphonSources 内部 % 20 判据一起保证是每秒一轮。
		if (ProjectEConfig.enableTimeWatchWireless && player.worldObj != null && siphonClaim(player))
		{
			// 汲取按<b>整张表</b>扫（不分模式）：开关是逐条绑定的，与当前显示哪一页无关
			List<TimeWatchBindings.Binding> all = TimeWatchPlayerData.getBindings(player);

			if (!all.isEmpty()) siphonSources(player.worldObj, player, all, stack);
		}

		// 数据共享：本 tick 已经由另一块怀表推进过就跳过，否则背包里两块怀表等于双倍推进
		if (!claimsTick(player)) return;

		applyAcceleration(world, player, stack);
	}

	/**
	 * 这一刻该推进的东西：Tile 页的绑定 + 临时加速页那几条（合成成同形状的 {@link TimeWatchBindings.Binding}）。
	 * <p>
	 * <b>「总闸」的替代物就在这里</b>：以前是 item damage == 0 一刀切地什么都不做；现在每个模式自己说话——
	 * Tile 页看「有没有 Tile 绑定」，临时加速页看「那几条还剩多少 tick」。
	 * 两者互不影响，所以「切到世界时间页」不会让已经绑好的机器停下来。
	 * <p>
	 * 为什么两路必须合成<b>一次</b> {@link #accelerateTargets} 调用：那个方法用整份目标表算等时间片与轮询起点，
	 * 并把「这一 tick 仍在表里的机器」提交给 {@code LAST_ACCELERATED} 用于清缓存单价。分成两次调用，
	 * 后一次会把前一次提交的表整个换掉，于是 GT 机器缓存的单价每 tick 失效一次。
	 */
	private void applyAcceleration(World world, EntityPlayer player, ItemStack stack)
	{
		List<TimeWatchBindings.Binding> tile = TimeWatchPlayerData.getBindings(player, TimeWatchBindings.MODE_TILE);
		// AE 页的绑定一直在表里存着，但从来没人遍历它：不进 targets 就等于整页不生效。
		// 它们和 Tile 页走同一条 accelerateTargets 通道（同一份等时间片、同一个轮询起点），
		// 具体怎么加速由注册表里认领它的加速器决定——AE2 输入/输出总线由 AEIntegration.AeBusAccelerator 认领。
		List<TimeWatchBindings.Binding> ae = TimeWatchPlayerData.getBindings(player, TimeWatchBindings.MODE_AE);
		List<TimeWatchTemporal.TempBoost> boosts = TimeWatchPlayerData.getTempBoosts(player);

		// ---------------------------------------------------------------- EMC 运行费：已取消
		// 调用点<b>保留</b>：这正是「改价/恢复只动 getEmcPerTick 一个函数」的落点 ——
		// 它现在恒返回 0，ItemPE.consumeFuel 的第一句就是 `amount <= 0 -> return true`，
		// 所以这一行既不扣玩家 EMC，也不占任何轮次。
		// 上一轮为「付不出运行费」加的聊天栏提示与节流表已删除：现在不存在付不出的情形。
		if (!(tile.isEmpty() && ae.isEmpty())) consumeFuel(player, stack, getEmcPerTick(this.getCharge(stack)), true);

		// ★ 槽位服务排在付款之前：这一 tick 抽进来的 EMC，这一 tick 就该能用来抵账。
		//   返回的 boolean 是「电池槽里是不是六级终焉之星」，下面一路传进付款口当短路开关。
		boolean emcInfinite = serviceWatchSlots(world, stack);

		// 预算在这里取一次，探针与 accelerateTargets 用的是同一个数
		long budget = budgetNanos(player);
		// ★ 两条路各有一份截止时刻，**不再共用**同一个瞬间（2026-11-24 实机教训）：
		//   共用时，目标列表里排在前面的 GT 机器（极速下十几轮重入、每轮可能带一次 checkRecipe）会把整个窗口
		//   烧光，轮到后面的普通方块时 replayStopped 已经为真 —— 表现就是「只有 GT 机器能动，方块加速整条停摆」。
		//   现在注入最多用一半，重放拿剩下的：两条路都不会被对方饿死。
		final long now = System.nanoTime();
		final long deadlineInjection = TimeWatchPaymentContext.deadlineFor(now, budget / 2L);
		final long deadlineReplay = TimeWatchPaymentContext.deadlineFor(now, budget);

		if (DEBUG_ACCEL)
			pe$probe(player, "entry tile=" + tile.size() + " ae=" + ae.size() + " boosts=" + boosts.size()
				+ " emc=" + (emcInfinite ? "INF(无限)" : Long.toString(getWatchEmc(stack)))
				+ " budgetNs=" + budget + " globalSpeed=" + TimeWatchPlayerData.getGlobalSpeed(player));

		if (tile.isEmpty() && ae.isEmpty() && boosts.isEmpty()) return;

		List<TimeWatchBindings.Binding> targets = new ArrayList<>(tile.size() + ae.size() + boosts.size());
		targets.addAll(tile);
		targets.addAll(ae);

		for (TimeWatchTemporal.TempBoost boost : boosts)
		{
			// 倍率跟随<b>那条记录自己</b>填的值（1..256，0 = 旧档没记过 → 退回通用倍率）、无极限开关、单格：
			// 这就是一条「只有坐标 + 自己的倍率」的绑定，走完全相同的加速路径。
			// 加速方式固定 AUTO：临时加速页没有三态可填，它就是一个「限时的方块加速」。
			targets.add(new TimeWatchBindings.Binding(TimeWatchBindings.MODE_TEMP,
				boost.getDimension(), boost.getX(), boost.getY(), boost.getZ(),
				boost.getRate(), TimeWatchBindings.TYPE_ACCELERATE, false, false,
				TimeWatchBindings.ACCEL_AUTO));
		}

		accelerateTargets(world, player, targets, budget, deadlineInjection, deadlineReplay, stack, emcInfinite);

		// 递减放在加速之后：剩最后 1 tick 的那一条这一 tick 仍然被加速，下一 tick 才消失
		if (!boosts.isEmpty()) stepTempBoosts(player, boosts);
	}

	// ---------------------------------------------------------------- 世界时间页

	/**
	 * 世界时间页的五态（互斥，见 {@link TimeWatchTemporal}）。
	 * <p>
	 * 速率口径：基数 = {@code (charge + 1) * 4}（沿用原来那行昼夜推进），通用倍率记作 N：
	 * <ul>
	 *   <li>加速 = +N × 基数</li>
	 *   <li>倒流 = -N × 基数</li>
	 *   <li>减速 = +基数 / N（向下取整，最小 1）</li>
	 *   <li>静止 = 每 tick 写回冻结值</li>
	 * </ul>
	 */
	private void applyWorldTime(World world, EntityPlayer player, ItemStack stack)
	{
		int worldMode = TimeWatchPlayerData.getWorldMode(player);

		// 「不干预」什么都不做，包括<b>不清锚点</b>：锚点是按世界共享的，别的玩家可能正靠它冻结本世界，
		// 任何一个人切到「不干预」就去清一次，别人的静止会当场失效。锚点靠时间戳自己失效（见 stillAnchor）。
		if (!TimeWatchTemporal.isWorldEffect(worldMode)) return;

		int base = (getCharge(stack) + 1) * 4;
		int speed = TimeWatchPlayerData.getGlobalSpeed(player);

		switch (worldMode)
		{
			case TimeWatchTemporal.WORLD_STILL -> world.setWorldTime(stillAnchor(world));
			case TimeWatchTemporal.WORLD_REWIND -> rewindWorldTime(world, TimeWatchTemporal.rewindStep(base, speed));
			case TimeWatchTemporal.WORLD_SLOW -> advanceWorldTime(world, TimeWatchTemporal.slowStep(base, speed));
			case TimeWatchTemporal.WORLD_FAST -> advanceWorldTime(world, TimeWatchTemporal.fastStep(base, speed));
			default -> { }
		}
	}

	/**
	 * 「静止」的冻结值：第一次进入时抓一次，之后一直用它。
	 * <p>
	 * <b>为什么必须先抓再写</b>：每 tick 现抓一次 {@code worldTime} 拿到的已经是这一 tick 走完的值，
	 * 再写回去等于原地不动地放行，世界照常前进；只有「抓一次、之后每 tick 写同一个数」才真的停住。
	 * <p>
	 * 锚点带一个 totalWorldTime 时间戳：上一次写入不是上一 tick 就重新抓（见 {@link #STILL_ANCHOR}）。
	 */
	private static long stillAnchor(World world)
	{
		long now = world.getTotalWorldTime();

		synchronized (STILL_ANCHOR)
		{
			long[] anchor = STILL_ANCHOR.get(world);

			if (anchor == null || now - anchor[1] > 1L)
			{
				anchor = new long[] { world.getWorldTime(), now };
				STILL_ANCHOR.put(world, anchor);
			}
			else anchor[1] = now;

			return anchor[0];
		}
	}

	/** 只向前推：饱和到 Long.MAX_VALUE 而不是让它溢出成负的世界时间。 */
	private static void advanceWorldTime(World world, long delta)
	{
		if (delta <= 0L) return;

		long now = world.getWorldTime();

		world.setWorldTime(Long.MAX_VALUE - now < delta ? Long.MAX_VALUE : now + delta);
	}

	/** 只向后推：到 0 就停，绝不绕回成一天的最后（那会让世界倒流一整轮）。 */
	private static void rewindWorldTime(World world, long delta)
	{
		if (delta <= 0L) return;

		long now = world.getWorldTime();

		world.setWorldTime(now - delta < 0L ? 0L : now - delta);
	}

	/**
	 * 跳到「下一个该时刻」（面板上的跳转按钮）。服务端执行，客户端只发「我要下个正午」。
	 * <p>
	 * 目标时刻用 {@code worldTime % 24000} 算<b>增量</b>，只向前：当前已经过了该时刻就跳到明天的同一时刻。
	 */
	public static void jumpWorldTime(EntityPlayer player, int mark)
	{
		if (player == null || player.worldObj == null || player.worldObj.isRemote) return;

		World world = player.worldObj;
		long delta = TimeWatchTemporal.jumpDelta(world.getWorldTime(), mark);

		advanceWorldTime(world, delta);

		player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.world.jumped",
			new ChatComponentTranslation(jumpNameKey(mark)).getUnformattedTextForChat()));
	}

	private static String jumpNameKey(int mark)
	{
		return switch (mark)
		{
			case TimeWatchTemporal.JUMP_NOON -> "pe.timewatch.world.jump.noon";
			case TimeWatchTemporal.JUMP_DUSK -> "pe.timewatch.world.jump.dusk";
			case TimeWatchTemporal.JUMP_NIGHT -> "pe.timewatch.world.jump.night";
			default -> "pe.timewatch.world.jump.dawn";
		};
	}

	// ---------------------------------------------------------------- 临时加速页

	/**
	 * 临时加速：对点中的<b>那一格</b>开一段限时加速。
	 * <p>
	 * 计费 = 时长(tick) × {@link TimeWatchTemporal#TEMP_EMC_PER_TICK} EMC，<b>一次性</b>从
	 * <b>怀表自己的 EMC 缓存</b>扣（{@link #spendWatchEmc}）—— 不是玩家的转化 EMC，也不是每 tick 的燃料。
	 * 扣不起就什么都不做：不建条目、不扣半价、不占名额。
	 * <p>
	 * <b>电池槽是六级终焉之星时免费</b>：那等于无限 EMC，照常收费只会把「无限」变成一个还要维护的数字。
	 * 免费也就不存在退款（见 {@link #cancelTempBoost}）。
	 * <p>
	 * 同一格重复点 = <b>续时长</b>（替换那一条），不占新名额；已满且不是续时长直接拒绝并提示。
	 */
	private void applyTempBoost(EntityPlayer player, World world, int x, int y, int z, ItemStack stack)
	{
		if (!ProjectEConfig.enableTimeWatch)
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.disabled"));
			return;
		}

		int dimension = world.provider.dimensionId;
		int tier = TimeWatchPlayerData.getTempTier(player);
		long cost = TimeWatchTemporal.tempCostEmc(tier);

		// 名额判定必须在扣钱之前：否则玩家付了钱才发现满了，还得手工找服务端要退款
		boolean refill = TimeWatchPlayerData.findTempBoost(player, dimension, x, y, z) != null;

		if (!refill && TimeWatchPlayerData.getTempBoosts(player).size() >= TimeWatchTemporal.MAX_TEMP_BOOSTS)
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.full",
				TimeWatchTemporal.MAX_TEMP_BOOSTS));
			return;
		}

		// 无限 EMC（六级终焉之星）时完全免费：不读缓存、不写 NBT
		if (!TimeWatchContainer.batteryIsInfiniteStar(stack) && !spendWatchEmc(stack, cost))
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.no_emc",
				formatEmc(cost)));

			return;
		}

		// 倍率在<b>上车这一刻</b>定下来，逐条存进记录（玩家之后改输入框不会回头改已付钱的条目）。
		// 有效倍率另受时间预算钳制：预算不足时加速循环当场少跑几轮（见付款上下文与重放窗口），
		// 不再额外加一层固定上限。
		int rate = TimeWatchPlayerData.getTempRate(player);

		TimeWatchPlayerData.putTempBoost(player, dimension, x, y, z, (int) TimeWatchTemporal.tempTicks(tier), rate);

		player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.applied",
			x, y, z, TimeWatchTemporal.tempDurationSeconds(tier), formatEmc(cost), rate));
	}

	/**
	 * Shift+右键那一格：提前收回，只收回这一格，并按<b>剩余 tick × 单价</b>把没用掉的那部分 EMC
	 * 退回怀表缓存（{@link #addWatchEmc} 自带容量封顶，退不成负数、也退不出容量）。
	 * <p>
	 * 到期自然结束（{@link #stepTempBoosts}）<b>不退</b>：那时没有「剩余」，钱已经花在已用掉的时长上。
	 * 电池槽是六级终焉之星时上车就没收费，所以这里退 0。
	 */
	private void cancelTempBoost(EntityPlayer player, World world, int x, int y, int z, ItemStack stack)
	{
		int dimension = world.provider.dimensionId;
		// 退款额要先读出剩余 tick —— 条目一旦被移除就再也问不到它还剩多少了
		TimeWatchTemporal.TempBoost boost = TimeWatchPlayerData.findTempBoost(player, dimension, x, y, z);

		if (!TimeWatchPlayerData.removeTempBoost(player, dimension, x, y, z))
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.none", x, y, z));

			return;
		}

		if (boost != null && !TimeWatchContainer.batteryIsInfiniteStar(stack))
		{
			long refund = boost.getRemainingTicks() * TimeWatchTemporal.TEMP_EMC_PER_TICK;

			if (refund > 0L) addWatchEmc(stack, refund);
		}

		player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.cancelled", x, y, z));
	}

	/**
	 * 递减 + 回收：剩余 tick 归零的那一条当场消失并提示。空表时 NBT 里不留键。
	 * <p>
	 * 递减而不是记绝对结束时刻：绝对时刻要靠某个世界的 {@code getTotalWorldTime()} 比较，
	 * 玩家跨维度后那个计数会跳到另一个世界的值上，剩余时间就会忽长忽短。
	 */
	private static void stepTempBoosts(EntityPlayer player, List<TimeWatchTemporal.TempBoost> boosts)
	{
		List<TimeWatchTemporal.TempBoost> kept = new ArrayList<>(boosts.size());

		for (TimeWatchTemporal.TempBoost boost : boosts)
		{
			int left = boost.getRemainingTicks() - 1;

			if (left <= 0)
			{
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.temp.expired",
					boost.getX(), boost.getY(), boost.getZ()));
				continue;
			}

			kept.add(boost.withRemainingTicks(left));
		}

		TimeWatchPlayerData.setTempBoosts(player, kept);
	}

	/** EMC 数额的可读化文本：与额度/蒸汽共用同一套 1.2k / 3.4M 缩写。 */
	public static String formatEmc(long emc)
	{
		return TimeWatchEnergy.formatEU(BigInteger.valueOf(Math.max(0L, emc)));
	}

	/**
	 * 本玩家本 tick 的真实预算（纳秒）：玩家在面板里选的只是「上限」，实际值由软刹车算（规格 22.1）。
	 */
	public static long budgetNanos(EntityPlayer player)
	{
		return budgetNanos(TimeWatchPlayerData.getBudgetMs(player));
	}

	/**
	 * <b>预算 = 本怀表允许给服务器增加的毫秒数</b>（2026-11-24 改口径）。
	 * <p>
	 * 以前这里是"到 50 ms 目标还剩多少余量 x 安全系数"，于是预算随全局 MSPT 缩水：原版服务器本来就 15.7 ms 时
	 * 预算只剩 (50-15.7)*0.5 ≈ 17 ms 再被玩家上限夹；负载一高就直接归零、加速停摆 —— 玩家看到的是"我明明把上限
	 * 设成 10 ms，却什么也没发生"，而真正的原因是他控制不了别人的 MSPT。
	 * <p>
	 * 现在的语义是<b>"增量"而不是"目标"</b>：玩家设 10 ms 就意味着"怀表这一 tick 最多花 10 ms"，
	 * 与服务器原本是 5 ms 还是 40 ms 无关（原本 40 ms 的服务器加 10 ms 就是 50 ms，那是玩家的选择）。
	 * 于是这里不再读 MSPT，直接换算成纳秒。
	 * <p>
	 * 仍然保留的护栏：{@link MeasuredPollAccelerator.Safety} 的硬熔断（连续多 tick 越过
	 * {@code timeWatchHardCeilingMspt} 才停，属于"服务器快死了"的兜底，不属于预算口径）。
	 */
	public static long budgetNanos(double upperBoundMs)
	{
		return (long) (Math.max(0.0D, upperBoundMs) * TICK_BUDGET_NANOS);
	}

	/**
	 * 玩家上限档位（纳秒），取值来自配置。加速器在没有任何人调用 beginCycle 时用它兜底。
	 */
	public static long tickBudgetNanos()
	{
		return ProjectEConfig.snapBudgetMs(ProjectEConfig.timeWatchBudgetMs) * TICK_BUDGET_NANOS;
	}

	/**
	 * [汲取]：把每条开着开关的绑定方块<b>每秒抽干一次</b>（蒸汽 / EU / EMC），单次直接抽到底，
	 * 抽到怀表装不下为止，剩下的留在方块里。
	 * <p>
	 * 这是<b>唯一</b>会去碰绑定方块的路径：旧版「每 tick 抽动力源」已删除，所以非汲取 tick 上
	 * 这里连一次 {@code getTileEntity} 都不会做（判据在方法第一行，见下）。
	 * <p>
	 * 不吃自适应时间预算：一条绑定一次抽干是 O(1) 到 O({@link #SIPHON_MAX_ROUNDS})，真正的工作量上限是
	 * 绑定条数与每秒一次这个频率。
	 */
	private void siphonSources(World current, EntityPlayer player, List<TimeWatchBindings.Binding> bindings, ItemStack stack)
	{
		// ★ 每秒一次的唯一判据：不在这一 tick 就直接返回，一个方块都不查。
		//   getTotalWorldTime 是同一个世界的共享计数，所以「同 tick 内所有开关只跑一轮」是天然成立的。
		if (current == null || current.getTotalWorldTime() % SIPHON_INTERVAL_TICKS != 0L) return;

		int lastDimension = Integer.MIN_VALUE;
		World world = null;

		for (TimeWatchBindings.Binding binding : bindings)
		{
			if (!binding.isSiphon()) continue;

			int dimension = binding.getDimension();

			// 同一维度的连续条目只解析一次世界
			if (dimension != lastDimension)
			{
				lastDimension = dimension;
				world = resolveWorld(current, dimension);
			}

			if (world == null) continue;

			int x = binding.getX();
			int y = binding.getY();
			int z = binding.getZ();

			// 区块没加载就不抽，绝不为此加载区块
			if (!world.blockExists(x, y, z)) continue;

			try {
				siphonAt(world, player, stack, x, y, z);
			} catch (Exception | LinkageError e) {
				// 单个方块出错只丢弃这一条，不影响其它绑定
			}
		}
	}

	/**
	 * 抽干一个坐标。分支顺序不可交换（GT 是软依赖）：
	 * <ol>
	 *   <li><b>AEGU / UEGA</b>：EMC 缓存，判在 GT 之前且该分支里没有 gregtech.* 名称；</li>
	 *   <li><b>流体</b>：Forge 的 {@link IFluidHandler}（GT 的机器全部实现了它 ——
	 *       {@code IGregTechTileEntity extends IFluidHandler}），只认蒸汽；</li>
	 *   <li><b>EU</b>：{@code BaseMetaTileEntity}，动力仓按输出电流抽，其它机器直接扣内部缓冲。</li>
	 * </ol>
	 */
	private static void siphonAt(World world, EntityPlayer player, ItemStack stack, int x, int y, int z)
	{
		TileEntity tile = world.getTileEntity(x, y, z);

		if (tile == null) return;

		// ★ AEGU / UEGA 分支必须在 GT 的 instanceof 之前：GT 是软依赖，先判到 EMC 缓存型动力源就
		//   直接算完返回，GT 缺席时这条路径根本不会去解析 BaseMetaTileEntity。
		if (tile instanceof AEGUTile aegu)
		{
			siphonEmc(player, aegu);
			return;
		}

		// 流体走 Forge 接口，不出现任何 gregtech.* 名称，GT 缺席时照常工作
		siphonFluid(tile, stack);
		// EU 分支才碰 GT 类型；类解析失败由 siphonSources 的 catch (LinkageError) 兜住
		siphonEnergy(tile, player);
	}

	/**
	 * 抽干流体：<b>只抽蒸汽</b>。其它流体一点都不动 —— 先干读一次确认是蒸汽，再真抽，
	 * 所以「读出来不是蒸汽」时方块里的东西一点都没少（绝不把别的流体倒进蒸汽罐）。
	 * <p>
	 * 一次抽一批（{@link #SIPHON_FLUID_BATCH_MB}），抽不完就下一轮，最多 {@link #SIPHON_MAX_ROUNDS} 轮。
	 */
	private static void siphonFluid(TileEntity tile, ItemStack stack)
	{
		if (!(tile instanceof IFluidHandler handler)) return;

		for (ForgeDirection side : SIPHON_SIDES)
		{
			// 这一面到底给出过蒸汽没有：给不出就换下一面，给出过就不再试别的面
			// （否则同一台机器的多个面会被连着抽，重复记账）
			boolean gotSteam = false;

			for (int round = 0; round < SIPHON_MAX_ROUNDS; round++)
			{
				long stored = getSteamMB(stack);
				long space = STEAM_CAPACITY_MB - stored;

				// 怀表装不下了就停，剩下的留在方块里
				if (space <= 0L) return;

				int batch = (int) Math.min(space, SIPHON_FLUID_BATCH_MB);
				FluidStack wet = handler.drain(side, batch, false);

				// 这一面没有蒸汽：换下一面（第一轮就空的话，这一面本来也抽不到东西）
				if (wet == null || wet.amount <= 0 || !isSteam(wet)) break;

				FluidStack taken = handler.drain(side, Math.min(wet.amount, batch), true);

				if (taken == null || taken.amount <= 0) return;

				// 抽上来的量以「怀表还能装多少」与「真的抽到多少」中小的那个为准
				long accepted = Math.min(space, (long) taken.amount);

				if (accepted <= 0L) return;

				setSteamMB(stack, stored + accepted);
				gotSteam = true;

				// 方块给不满一批 = 已经被抽干了，不必再来一轮
				if (taken.amount < wet.amount) return;
			}

			if (gotSteam) return;
		}
	}

	/**
	 * 抽干 EU：沿用旧版抽电的算法（输出电流、minimumStoredEU、额度余量反推的电流数），
	 * 但没有每 tick 预算 —— 上限只有玩家额度余量与方块实存量，所以是「抽到方块空或怀表满」。
	 * <ul>
	 *   <li><b>EU 输出型</b>（{@code isEnetOutput}）：一批 {@code amperage} 个电流，走 drainEnergyUnits；</li>
	 *   <li><b>其余 GT 机器</b>（EU 消费者 / 缓冲）：直接扣内部缓冲，走 {@code decreaseStoredEU}
	 *       —— 不用 {@code decreaseStoredEnergyUnits}，它会把 GT 机器的蒸汽也一起扣掉。</li>
	 * </ul>
	 * 每轮重算额度余量，所以额度满就停，剩下的电留在方块里。
	 */
	private static void siphonEnergy(TileEntity tile, EntityPlayer player)
	{
		if (!(tile instanceof BaseMetaTileEntity base)) return;

		IMetaTileEntity mte = base.getMetaTileEntity();

		// isEnetOutput/getMinimumStoredEU 声明在 MetaTileEntity 上（IMetaTileEntity 接口没有这两个方法）
		if (!(mte instanceof MetaTileEntity meta)) return;

		for (int round = 0; round < SIPHON_MAX_ROUNDS; round++)
		{
			// 容量余量必须用 BigInteger 算：20 位额度放 long 里会溢出
			BigInteger room = TimeWatchPlayerData.getCapacity(player)
				.subtract(TimeWatchPlayerData.getStoredEU(player))
				.max(BigInteger.ZERO);

			if (room.signum() <= 0) return;

			long usable = base.getStoredEU() - meta.getMinimumStoredEU();

			if (usable <= 0L) return;

			long pulled;

			if (meta.isEnetOutput())
			{
				// 动力仓只有正面输出，drainEnergyUnits 内部要求 outputsEnergyTo(side)，
				// 所以第一参数必须是 base.getFrontFacing()，传别的方向会静默返回 false
				long voltage = base.getOutputVoltage();
				long amperage = base.getOutputAmperage();

				if (voltage <= 0L || amperage <= 0L) return;

				long amps = Math.min(amperage, usable / voltage);

				if (amps <= 0L) return;

				long roomAmps = room.divide(BigInteger.valueOf(voltage))
					.min(BigInteger.valueOf(amps))
					.longValue();

				if (roomAmps <= 0L) return;

				// 内部已 decreaseStoredEU，这里不要再手动扣
				if (!base.drainEnergyUnits(base.getFrontFacing(), voltage, roomAmps)) return;

				pulled = voltage * roomAmps;
			}
			else
			{
				long roomLong = room.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
				long want = Math.min(usable, roomLong);

				if (want <= 0L) return;

				if (!base.decreaseStoredEU(want, false)) return;

				pulled = want;
			}

			// 只有真的从机器里扣掉了，才记进额度（I4/I5）
			BigInteger accepted = TimeWatchPlayerData.acceptEU(player, BigInteger.valueOf(pulled));

			// 额度没吃下这一整批：剩下的留在方块里，别再抽
			if (accepted.compareTo(BigInteger.valueOf(pulled)) < 0) return;
		}
	}

	/**
	 * AEGU / UEGA 分支：从它们的 EMC 缓存里取能，按 <b>1 EMC → 2.5 EU</b> 记进玩家额度。
	 * 汇率与旧的「每 tick 抽电」路径一模一样（{@link #EU_PER_EMC} / {@link #euFromEmc(long)}），
	 * 区别只在没有每 tick 预算了：一次 {@link AEGUTile#withdrawEmc(long)} 就把缓存抽到底
	 * （它自己取 min(缓存实有, 上限)），上限只剩玩家额度余量反推的 EMC 与防溢出天花板。
	 * <b>只有真的从 AEGU 扣掉了 EMC 才记 EU</b>（不许先记账后扣，同 I4/I5）。
	 */
	private static void siphonEmc(EntityPlayer player, AEGUTile aegu)
	{
		// ① 额度余量是 BigInteger（20 位额度放 long 会溢出）→ 反推「最多还能吃多少 EMC」= floor(room × 2/5)。
		//    floor(room × 2/5) 与 floor(emc × 5/2) 互为逆运算，于是取走 emc 后
		//    eu = floor(emc × 2.5) ≤ room 恒成立，acceptEU 不会被容量截断
		//    —— 不会出现「EMC 扣了、EU 没记满」的差额。
		BigInteger room = TimeWatchPlayerData.getCapacity(player)
			.subtract(TimeWatchPlayerData.getStoredEU(player))
			.max(BigInteger.ZERO);
		long maxEmcByRoom = room.multiply(BigInteger.valueOf(EMC_TO_EU_DEN))
			.divide(BigInteger.valueOf(EMC_TO_EU_NUM))
			.min(BigInteger.valueOf(Long.MAX_VALUE))
			.longValue();

		if (maxEmcByRoom <= 0L) return;

		// ② 防溢出天花板：emc × 5 不许溢出（UEGA 的缓冲上限就是 Long.MAX_VALUE 本身），
		//    过线就截断，而不是让 emc × 5 溢出成负数反而「多发」EU。
		long limitEmc = Math.min(maxEmcByRoom, Long.MAX_VALUE / EMC_TO_EU_NUM);

		if (limitEmc <= 0L) return;

		// ③ 真正从 AEGU 缓存里扣 EMC：返回值就是实际取走量（<= 缓存实有值，永不为负）。
		long emc = aegu.withdrawEmc(limitEmc);

		if (emc <= 0L) return;

		// ④ 扣到了才记账：eu = floor(emc × 2.5) = emc × 5 / 2，整数除法向下取整。
		long eu = euFromEmc(emc);

		if (eu <= 0L) return;

		TimeWatchPlayerData.acceptEU(player, BigInteger.valueOf(eu));
	}

	/** EMC → EU：floor(emc × 2.5) = (emc × 5) / 2。向下取整，绝不会多于 emc × 2.5。 */
	private static long euFromEmc(long emc)
	{
		if (emc <= 0L) return 0L;

		return (emc * EMC_TO_EU_NUM) / EMC_TO_EU_DEN;
	}

	/**
	 * type=0：加速机器并扣费。扣费额度与 accelerate 的返回值严格一一对应。
	 * <p>
	 * 两条路径的成本性质不同，但<b>2026-11-24 起共用同一份自适应预算</b>：
	 * <ul>
	 *   <li><b>进度注入</b>（GT 加速器与注册表里的 addon）：钱从 EU 额度 / 蒸汽罐出，{@code getCostPerTick}
	 *       为 0；<b>但每一轮都是一次真实 tick 重入</b>（含 {@code checkRecipe} 全表扫描），极速 256 倍就是
	 *       每 tick 最多 255 次重入，一台 1 tick 配方的机器足以单独顶穿 MSPT。所以注入路径也吃这份预算：
	 *       超时就少推几轮，并由 mixin 上报「花过预算」给熔断（旧口径「不花预算、不受熔断影响」已作废）；</li>
	 *   <li><b>实测重放</b>（{@link #FALLBACK}）：真的重放 {@code updateEntity}，单次成本不可预测，
	 *       由自适应预算与每 tick 的时间窗口封顶（规格 21.3 / 21.4 / 22.1，验收 76）。</li>
	 * </ul>
	 * 两路各读自己那份 {@code deadline}（{@code applyAcceleration} 每 tick 各算一次；注入那份只有一半预算），所以谁先花完
	 * 这一 tick 剩下的绑定都一起安静下来。
	 *
	 * @param budget   本轮自适应预算（纳秒，规格 22.1 的软刹车结果）
	 * @param deadlineInjection 注入路径的截止时刻（起点 + budget/2）：付款上下文的 {@code deadlineNanos} 用它
	 * @param deadlineReplay    重放路径的截止时刻（起点 + budget）：{@code stopTime} 用它
	 */
	private void accelerateTargets(World current, EntityPlayer player, List<TimeWatchBindings.Binding> bindings,
		long budget, long deadlineInjection, long deadlineReplay, ItemStack stack, boolean emcInfinite)
	{
		int globalSpeed = TimeWatchPlayerData.getGlobalSpeed(player);
		// 只有 type=0 的条目分享这份预算：时间片与轮询位置都按这个列表算（规格 21.4 / 21.5）
		List<TimeWatchBindings.Binding> targets = new ArrayList<>();

		for (TimeWatchBindings.Binding candidate : bindings)
		{
			if (candidate.getType() == TimeWatchBindings.TYPE_ACCELERATE) targets.add(candidate);
		}

		if (targets.isEmpty()) return;

		// 等时间片（规格 21.3）：预算 / 绑定数 在这里一次算好，加速器只读这个值
		MeasuredPollAccelerator.beginCycle(budget, targets.size());

		// 本轮时间窗口（规格 21.4「总耗时不超过 B」）。它由 applyAcceleration 一次算好，注入路径的付款上下文
		// 重放用它自己那份（更晚）的截止时刻：注入只被允许花掉一半，剩下的都归它
		long stopTime = deadlineReplay;
		boolean replayStopped = budget <= 0L;

		int lastDimension = Integer.MIN_VALUE;
		World world = null;
		// 这一 tick 仍在绑定表里、且确实是一台 GT 机器的那些机器（对象同一性）。
		// 循环结束时与上一 tick 的表比对，少掉的就是「绑定已被移除」的机器，它们的缓存单价要丢掉
		Set<Object> touched = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
		// 轮询起点（规格 21.5）：从上次停下的位置继续，别让列表前几个方块永远吃满预算
		int cursor = pollCursor(player) % targets.size();
		// 重放路径停下时下一条该跑的绑定下标；-1 表示整圈都轮到了
		int replayResume = -1;

		for (int step = 0; step < targets.size(); step++)
		{
			int index = (cursor + step) % targets.size();
			TimeWatchBindings.Binding binding = targets.get(index);

			int dimension = binding.getDimension();

			// 探针一行的公共前缀（拼接只在 DEBUG_ACCEL 时发生，翻成 false 后编译期就没了）
			String probeTag = DEBUG_ACCEL
				? ("dim=" + dimension + " (" + binding.getX() + "," + binding.getY() + "," + binding.getZ()
					+ ") mode=" + binding.getMode() + " type=" + binding.getType()
					+ " speed=" + binding.getSpeed() + " extreme=" + binding.isExtreme())
				: null;

			// 同一维度的连续条目只解析一次世界
			if (dimension != lastDimension)
			{
				lastDimension = dimension;
				world = resolveWorld(current, dimension);
			}

			if (world == null)
			{
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=world_null");

				continue;
			}

			int x = binding.getX();
			int y = binding.getY();
			int z = binding.getZ();

			// 区块没加载就不加速，绝不为此加载区块
			if (!world.blockExists(x, y, z))
			{
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=chunk_unloaded");

				continue;
			}

			// 这台坐标上的机器对象（不是 GT 可加速机器时给 null）。记在「仍在绑定里」那一侧，
			// 而且必须记在「倍率 / 预算 / 单价」任何一道 continue 之前：那些情况下机器依然绑着，
			// 不能算成「绑定已被移除」，否则它的缓存单价会被每 tick 清掉一次
			Object machine = GTMachineAccelerator.accelerable(world, x, y, z);

			if (machine != null) touched.add(machine);

			// 一机一速（规格第十七节）：绑定指定 >0 就覆写通用倍率，否则跟随通用倍率，**不是相乘**。
			// 上限按这台机器自己的极限开关夹（16 / 256），所以开关要一路传到 effectiveSpeed 里。
			// 临时加速页没有「极限」这个开关，倍率是**那条记录自己**上车时记下的数（0 = 旧档没记过，
			// 退回通用倍率）；它同样封顶 256，但不再额外夹到 16 —— 见 TimeWatchTemporal#tempRate(int, int)。
			// 机器自己这一 tick 还会走一次（那 1 个 tick 永远由机器自付），所以怀表只买 倍率-1 个虚拟 tick。
			int want = (binding.getMode() == TimeWatchBindings.MODE_TEMP
				? TimeWatchTemporal.tempRate(binding.getSpeed(), globalSpeed)
				: TimeWatchBindings.effectiveSpeed(binding.getSpeed(), globalSpeed, binding.isExtreme())) - 1;

			if (want <= 0)
			{
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=want_le0 want=" + want
					+ " globalSpeed=" + globalSpeed);

				continue;
			}

			ITimeWatchAccelerator accelerator = TimeWatchAcceleratorRegistry.find(world, x, y, z);

			// AE 页只走「AE 自己的通道」（见 TimeWatchBindings.Binding#mode 的注释）。认不出来就跳过，
			// 否则它会掉进下面那条兜底的 updateEntity 重放：AE 总线的搬运全在 doBusWork 里，
			// updateEntity 里什么都没有 —— 表现就是「绑上了、也在跑、就是一件不搬」。
			// 顺带挡住第二件事：同一格在 Tile 页与 AE 页各绑一条时，GT 机器不会因此双倍加速。
			if (binding.getMode() == TimeWatchBindings.MODE_AE
				&& (accelerator == null || !AEIntegration.AE_BUS_ACCELERATOR_ID.equals(accelerator.getId())))
			{
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=ae_not_bus acc="
					+ (accelerator == null ? "null" : accelerator.getId()));

				continue;
			}

			// 注册表没有匹配项 = 走兜底的实测轮询。它是单次成本唯一「不可预测」的那条路（注入路径的每轮成本
			// 由机器自己的配方决定，只有重放的成本必须实测），所以也是唯一需要在这里判时间窗口的路；
			// 注入路径的时间上限由付款上下文里的 deadline 把关（见三处 PeTtTimeWatch* 的注入循环）
			boolean replay = accelerator == null;

			if (replay) accelerator = FALLBACK;

			// 探针用：这一条到底被注册表认领了，还是掉进了兜底重放
			String accId = DEBUG_ACCEL ? (replay ? "none->FALLBACK" : String.valueOf(accelerator.getId())) : null;

			// 规格 22.1 / 验收 76：预算为 0（MSPT 已越过目标值）或窗口用尽时，一个 updateEntity 都不跑
			if (replay)
			{
				if (!replayStopped && System.nanoTime() > stopTime)
				{
					replayStopped = true;
					replayResume = index;
				}

				if (replayStopped)
				{
					if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=replay_stopped budgetNs=" + budget);

					continue;
				}
			}

			long cost;

			try {
				cost = accelerator.getCostPerTick(world, x, y, z);
			} catch (Exception | LinkageError e) {
				// 单价算不出来的加速器直接跳过，绝不做免费加速
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=cost_throw acc=" + accId + " ex=" + e);

				continue;
			}

			// 临时加速在上车时已经按 tick × 256 EMC 一次付清，这里再按轮扣 EU 额度就是双扣。
			// （GT 机器的付款窗口仍然要开：不开的话 mixin 根本不会推进虚拟 tick，
			//   那一笔是机器自己烧的电，不是怀表收的费。）
			if (binding.getMode() == TimeWatchBindings.MODE_TEMP) cost = 0L;

			if (cost < 0L) cost = 0L;

			int affordable = affordableRounds(player, cost, want);

			if (affordable <= 0)
			{
				if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=unaffordable acc=" + accId
					+ " cost=" + cost + " want=" + want + " storedEU=" + TimeWatchPlayerData.getStoredEU(player));

				continue;
			}

			int done;

			if (replay)
			{
				// 重放跑的是方块自己的 updateEntity，不经过怀表的付款上下文：
				// 付款窗口只服务于进度注入路径里被拦截的 drainEnergy*（规格 12.7）。
				// 窗口在这里开着的话，被重放的 GT 方块会顺手多花掉一轮额度
				try {
					done = accelerator.accelerate(world, x, y, z, affordable);
				} catch (Exception | LinkageError e) {
					// 加速失败（或抛错）就当作一次都没做成：不扣费
					if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=accelerate_throw acc=" + accId + " ex=" + e);

					continue;
				}
			}
			else
			{
				// 规格 12.7 付款上下文：GT 机器的钱是在 mixin 拦下的 drainEnergy* 里扣的，
				// 这段窗口就是"这一轮谁付钱"的唯一来源。try/finally 保证窗口一定关掉，
				// 绝不让它漏给下一条绑定或下一个 tick。
				// deadline 一并带进去：注入循环每轮靠它刹车（2026-11-24 起注入路径也吃自适应预算）
				// accelMode（三态）也在这条路上进去：mixin 只认语义化判定，不认识 Binding 类
				TimeWatchPaymentContext.begin(player, stack, affordable, binding.isExtreme(), emcInfinite,
					deadlineInjection, binding.getAccelMode());

				try {
					done = accelerator.accelerate(world, x, y, z, affordable);
				} catch (Exception | LinkageError e) {
					// 加速失败（或抛错）就当作一次都没做成：不扣费
					if (DEBUG_ACCEL) pe$probe(player, probeTag + " skip=accelerate_throw acc=" + accId + " ex=" + e);

					continue;
				} finally {
					TimeWatchPaymentContext.end();
				}
			}

			// 加速器返回值不得超过被允许的次数，按允许次数计费
			if (done > affordable) done = affordable;

			// 关键那条：认领到谁、付不付得起、实际推进了几个虚拟 tick（done=0 就是「绑着但一点没动」）
			if (DEBUG_ACCEL) pe$probe(player, probeTag + " acc=" + accId + " replay=" + replay
				+ " costPerTick=" + cost + " want=" + want + " affordable=" + affordable + " done=" + done);

			if (done <= 0) continue;

			// 规格 22.7.1：只有「预算 > 0 且真的执行过追加」的 tick 才算花过预算，熔断计数据此累加。
			// 2026-11-24 反转后注入路径也上报，只是上报点在它自己的派发处（GTMachineAccelerator.accelerate）：
			// 那里才知道机器实际推进了几轮。两条路都上报，熔断才看得见「这一 tick 真的有人花了预算」
			if (replay) MeasuredPollAccelerator.Safety.reportBudgetSpent();

			// 扣费严格对应 done：cost x done 先转 BigInteger 再运算（long 在这里可能溢出），
			// 且 accelerate 抛错/返回 0 的路径上面已经 continue，绝不会先扣后失败。
			// 余额必须在 accelerate 之后重读：付款上下文可能已经在同一 tick 里从同一个账上花掉过钱，
			// 拿 accelerate 之前的快照去减，等于把那笔钱又补回来了
			if (cost > 0L)
			{
				BigInteger charge = BigInteger.valueOf(cost).multiply(BigInteger.valueOf(done));

				TimeWatchPlayerData.setStoredEU(player, TimeWatchPlayerData.getStoredEU(player).subtract(charge));
			}
		}

		// 整圈都轮到了就保持原来的起点（每个加速目标本 tick 都拿到了自己的时间片）；
		// 重放中途停下则从下一条继续（规格 21.5）
		setPollCursor(player, replayResume >= 0 ? replayResume : cursor);
		pe$forgetDroppedMachines(player, touched);
	}

	/**
	 * 这一条绑定本 tick 最多能买几轮：先被倍率封到 {@code want}，再被余额封到 {@code floor(余额 / 单价)}。
	 * 全程 BigInteger 比较与运算 —— 20 位额度转 long 会截断成负数。
	 */
	private static int affordableRounds(EntityPlayer player, long cost, int want)
	{
		if (cost <= 0L) return want;

		BigInteger max = TimeWatchPlayerData.getStoredEU(player).divide(BigInteger.valueOf(cost));

		return max.compareTo(BigInteger.valueOf(want)) < 0 ? max.intValue() : want;
	}

	/**
	 * 轮询起点（规格 21.5）：上一次遍历停下的位置。位置属于玩家/怀表维度，
	 * 所以存在按玩家的弱引用表里，而不是挂在任何方块上。
	 */
	private static int pollCursor(EntityPlayer player)
	{
		Integer cursor = POLL_CURSOR.get(player);

		return cursor == null ? 0 : Math.max(0, cursor);
	}

	private static void setPollCursor(EntityPlayer player, int index)
	{
		POLL_CURSOR.put(player, Math.max(0, index));
	}

	/**
	 * 绑定被移除后清掉那台机器缓存的单价（规格第十八节的停止条件之一）。
	 * <p>
	 * 加速只遍历<b>现存</b>绑定，所以绑定一被移除，那台机器当场就不再被扣款；这里补的是另一半：
	 * 缓存里那条旧单价必须一起消失，否则重新绑定时第一笔扣款用的是重建前的价格，而且一台已经
	 * 没人认领的机器会一直挂在缓存里。缓存本身是弱引用键（见 {@code TimeWatchPaymentContext}），
	 * 这一句只是让失效来得更早，不是防泄漏的唯一手段。
	 * <p>
	 * 上一 tick 被加速过、这一 tick 不在 {@code touched} 里的机器 = 绑定被移除、或它所在区块卸载
	 * （区块卸载时 tile 对象会重建，缓存本来也就跟着失效了）。
	 * <p>
	 * {@code touched} 由 {@code accelerateTargets} 在一次<b>完整</b>遍历之后提交：它登记的是「仍绑着且
	 * 区块已加载」的机器，与该 tick 有没有轮到它无关，所以这里比对出的差集确实只剩「绑定被移除」。
	 */
	private static void pe$forgetDroppedMachines(EntityPlayer player, Set<Object> touched)
	{
		Set<Object> previous;

		synchronized (LAST_ACCELERATED)
		{
			previous = LAST_ACCELERATED.put(player, touched);
		}

		if (previous == null) return;

		for (Object machine : previous)
		{
			if (!touched.contains(machine)) TimeWatchPaymentContext.forgetUnitPrice(machine);
		}
	}

	/**
	 * 绑定与额度现在挂在玩家身上，同一玩家的每一块怀表都会走到 onUpdate。
	 * 若各自都推进一遍，背包里两块怀表就是双倍加速、双倍抽电，所以一个游戏 tick 只认先到的那一块。
	 */
	private static boolean claimsTick(EntityPlayer player)
	{
		long now = player.worldObj.getTotalWorldTime();
		Long last = LAST_APPLIED_TICK.get(player);

		if (last != null && last.longValue() == now) return false;

		LAST_APPLIED_TICK.put(player, now);

		return true;
	}

	/**
	 * 抢这一秒的汲取权限：同一玩家同一秒只给一次 true。
	 * <p>
	 * <b>为什么按秒而不是按 tick</b>：{@link #siphonSources} 里的 {@code % 20 == 0} 只保证「这一 tick 是秒边界」，
	 * 一个玩家背包里有两块怀表时两块都会在那个边界 tick 走到那里，各自跑一轮，同一个方块一秒就被抽两次
	 * （抽干量翻倍，等于凭空多发）。把「是不是秒边界」和「这一秒是否已经抽过」合在同一个方法里判断，
	 * 既不消耗非边界 tick 的配额，也不与 {@link #claimsTick} 混用 —— 那个去重的是每 tick 的加速推进。
	 * <p>
	 * 表用 {@link WeakHashMap}：玩家下线后键可回收，不会因为挂在静态表里泄漏
	 * （与 {@code LAST_APPLIED_TICK} / {@code LAST_SYNC_TICK} 同一写法）。
	 */
	private static boolean siphonClaim(EntityPlayer player)
	{
		long now = player.worldObj.getTotalWorldTime();

		// 非秒边界：直接否，且不占这一秒的配额（否则第一个非边界 tick 就把配额花掉了）
		if (now % SIPHON_INTERVAL_TICKS != 0L) return false;

		long second = now / SIPHON_INTERVAL_TICKS;
		Long last = LAST_SIPHON_SECOND.get(player);

		if (last != null && last.longValue() == second) return false;

		LAST_SIPHON_SECOND.put(player, second);

		return true;
	}

	/**
	 * 客户端只渲染服务端快照（{@link TimeWatchSyncPKT}）。额度与绑定存在服务端的玩家数据里，
	 * 不主动推客户端就没有可显示的值：持有怀表时每秒一次。
	 * <p>
	 * 快照里带的是<b>这块怀表的模式</b>与该模式那一页的绑定：同一玩家背包里有第二块怀表、
	 * 模式又不同时，两份快照会轮流覆盖（一秒一次），打开面板时手里那块的最新一次会赢。
	 */
	private static void pushSnapshot(EntityPlayer player, ItemStack stack)
	{
		if (!(player instanceof EntityPlayerMP mp)) return;

		long now = player.worldObj.getTotalWorldTime();
		Long last = LAST_SYNC_TICK.get(player);

		if (last != null && now - last.longValue() < SYNC_INTERVAL_TICKS) return;

		LAST_SYNC_TICK.put(player, now);
		PacketHandler.sendTo(new TimeWatchSyncPKT(player, TimeWatchBindings.clampMode(stack.getItemDamage())), mp);
	}

	private static World resolveWorld(World current, int dimension)
	{
		if (current != null && current.provider != null && current.provider.dimensionId == dimension)
			return current;

		return DimensionManager.getWorld(dimension);
	}

	/**
	 * 服务端解析一条绑定的显示名，返回 {@code {未本地化 key 或 "", 服务端本地化文本}}。
	 * <p>
	 * 名字必须由服务端算好随快照下发：客户端可能站在没加载这块区块的地方，
	 * {@code world.getBlock} 只会拿到空气，所以面板绝不自己现查。
	 * <p>
	 * 优先级（需求原文）：GT MTE 名 &gt; {@code Block} 的本地化名 &gt; 方块对应物品的显示名。
	 * GT 这一档发<b>未本地化 key</b>，客户端用自己的语言翻 —— 见 {@link #gtNameKey} 的证据。
	 * 同时带上服务端算好的文本：客户端翻不出 key 时拿它兜底，绝不把裸 key 显示给玩家。
	 */
	public static String[] bindingDisplayName(EntityPlayer player, TimeWatchBindings.Binding binding)
	{
		String[] out = new String[] { "", "" };

		if (player == null || binding == null) return out;

		World world = resolveWorld(player.worldObj, binding.getDimension());

		if (world == null) return out;

		int x = binding.getX();
		int y = binding.getY();
		int z = binding.getZ();

		// 区块没加载就不取名：绝不为取个名字去加载区块
		if (!world.blockExists(x, y, z)) return out;

		String key = gtNameKey(world, x, y, z);
		String text = null;

		if (key != null && StatCollector.canTranslate(key)) text = StatCollector.translateToLocal(key);

		if (text == null) text = blockDisplayName(world, x, y, z);

		out[0] = truncateName(key);
		out[1] = truncateName(text);

		return out;
	}

	/**
	 * GT 机器的未本地化名 key，取不到返回 null。
	 * <p>
	 * 证据（GT5-Unofficial 5.09.51.482 源码）：
	 * {@code MetaTileEntity.getLocalName()} 就是
	 * {@code GTLanguageManager.getTranslation("gt.blockmachines." + mName + ".name")}；
	 * {@code CommonMetaTileEntity.getMetaName()} 直接返回那个 {@code mName}（{@code public final String mName}）；
	 * 而 {@code GTLanguageManager.getTranslation} 自己是先 {@code StatCollector.canTranslate(key)}
	 * 再 {@code translateToLocal(key)}（它把条目注入 StringTranslate 的私有表）。
	 * 所以把同样的 key 发给客户端，客户端能用<b>自己的语言</b>翻出同一个名字。
	 */
	private static String gtNameKey(World world, int x, int y, int z)
	{
		try {
			TileEntity tile = world.getTileEntity(x, y, z);

			if (!(tile instanceof BaseMetaTileEntity base)) return null;

			IMetaTileEntity mte = base.getMetaTileEntity();

			if (mte == null) return null;

			String metaName = mte.getMetaName();

			if (metaName == null || metaName.isEmpty()) return null;

			return "gt.blockmachines." + metaName + ".name";
		} catch (Exception | LinkageError e) {
			// GT 缺席时 instanceof 就抛 LinkageError：按「没有 GT 名」处理，继续走方块名
			return null;
		}
	}

	/**
	 * 方块自己的本地化名，再退到「方块对应物品的显示名」。
	 * <p>
	 * 这里写 {@code StatCollector.translateToLocal(block.getUnlocalizedName() + ".name")}，
	 * 与 Forge 给 {@code Block} 补的 {@code getLocalizedName()} 是同一行实现，语义完全等价。
	 */
	private static String blockDisplayName(World world, int x, int y, int z)
	{
		try {
			Block block = world.getBlock(x, y, z);

			if (block == null) return null;

			String key = block.getUnlocalizedName() + ".name";

			if (StatCollector.canTranslate(key)) return StatCollector.translateToLocal(key);

			// 最后一条兜底：方块对应物品的显示名
			Item item = Item.getItemFromBlock(block);

			if (item == null) return null;

			return new ItemStack(item, 1, world.getBlockMetadata(x, y, z)).getDisplayName();
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	private static String truncateName(String name)
	{
		if (name == null) return "";

		return name.length() <= NAME_MAX_CHARS ? name : name.substring(0, NAME_MAX_CHARS);
	}

	/**
	 * 服务端绑定。两类目标：
	 * <ul>
	 *   <li><b>有 TileEntity</b>：拒绝 blacklist 里登记的类；EU 输出型方块记成供电来源（type=1），
	 *       正面接了线缆的拒绝绑定；</li>
	 *   <li><b>没有 TileEntity</b>：任何方块都能绑（空气除外），它的行为写在 {@code Block.updateTick} 里，
	 *       由随机 tick 重放加速（见 {@link MeasuredPollAccelerator#allowsBlock(Block)}）。</li>
	 * </ul>
	 * 已绑定同一坐标（同一页）时<b>打开面板并定位到那一行</b>（旧语义「该条倍率 +1」已删除，见方法体里的注释）；
	 * 移除统一走面板。
	 * <p>
	 * {@code mode} 是怀里这只表当前的模式（{@link TimeWatchBindings#MODE_TILE} /
	 * {@link TimeWatchBindings#MODE_AE}）：绑定<b>记在自己那一页上</b>，唯一键是 {@code (mode, dim, x, y, z)}，
	 * 所以同一格可以在两页里各有一条。上限是全局的一个数字，不分模式各算一份。
	 */
	private void bindAt(EntityPlayer player, World world, int x, int y, int z, int mode, ItemStack stack)
	{
		// 整块怀表被配置关掉时连绑定都不该收：onItemRightClick 已经挡了昼夜切换，
		// 绑定入口（onItemUse）是另一条路，得自己挡一次
		if (!ProjectEConfig.enableTimeWatch)
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.disabled"));
			return;
		}

		if (!ProjectEConfig.enableTimeWatchWireless)
		{
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.wireless.disabled"));
			return;
		}

		TileEntity tile = world.getTileEntity(x, y, z);
		int type;

		if (tile == null)
		{
			// 没有 TileEntity 的方块：行为写在 Block.updateTick 里（草/菌丝蔓延、作物生长、藤蔓这类），
			// 走随机 tick 重放。默认全部可绑，只挡空气 —— 要收紧由整合包用 TimeWatch.denyBlockAcceleration 点名
			Block block = world.blockExists(x, y, z) ? world.getBlock(x, y, z) : null;

			if (!MeasuredPollAccelerator.allowsBlock(block))
			{
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.no_block"));
				return;
			}

			type = TimeWatchBindings.TYPE_ACCELERATE;

			// 仍然允许绑定（全方块开放），但先说清楚：updateTick 是空实现的方块绑了也不会动，
			// 否则玩家会当成"怀表坏了"。判定见 MeasuredPollAccelerator.hasUpdateTick
			if (!MeasuredPollAccelerator.hasUpdateTick(block))
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.no_tick"));
		}
		else
		{
			if (isBlacklisted(tile.getClass()))
			{
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.blacklisted"));
				return;
			}

			type = bindingType(tile);

			// 正面接了能接电的方块：动力仓会自己把电推给邻居，怀表就抽不到，直接拒绝。
			// AEGU/UEGA 没有「正面输出」这个概念（EMC 是从缓冲池里按需取的，不分正反面），
			// 这个检查对它们无意义，必须整条跳过，否则正常摆法会被 pe.timewatch.bind.front_blocked 误拒。
			if (type == TimeWatchBindings.TYPE_POWER_SOURCE
				&& !(tile instanceof AEGUTile)
				&& isFrontConnected(world, x, y, z))
			{
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.front_blocked"));
				return;
			}
		}

		int dimension = world.provider.dimensionId;
		TimeWatchBindings.Binding existing = TimeWatchPlayerData.find(player, mode, dimension, x, y, z);

		if (existing != null)
		{
			// 潜行 + 右键一个<b>已绑定</b>方块 = 打开面板并定位到那一行。
			// <b>旧语义（该条倍率 +1）已删除</b>：倍率现在从面板的输入框里填，右键循环 +1 既慢又容易误触
			// （上限抬到 256 之后想加 100 得按 100 次右键，而每一下都会真的改存档）。
			List<TimeWatchBindings.Binding> tilePage =
				TimeWatchPlayerData.getBindings(player, TimeWatchBindings.MODE_TILE);
			int row = indexOfBinding(tilePage, dimension, x, y, z);

			// 这一格只绑在别的页（例如 AE 页）：方块加速页里没有它，按规格忽略 —— 不打开面板
			if (row < 0) return;

			openBoundPanel(player, row);

			return;
		}

		// 上限随电池槽里的星档位走：无星回落配置值，有星按 ⌈32×2^(N/3)⌉，六级终焉给 int32
		int max = maxBindings(stack);
		String addedKey;

		// AE 页的两条提示。判定走加速器 id（字符串常量，编译期内联）：本类不引用任何 appeng.* 类型，
		// AE2 缺席时这条分支连类加载都不会触发。
		boolean aeBus = false;

		if (mode == TimeWatchBindings.MODE_AE)
		{
			ITimeWatchAccelerator acc = TimeWatchAcceleratorRegistry.find(world, x, y, z);

			// AE 页不走兜底重放（见 accelerateTargets 里那条 continue），所以"认不出来的格"绑了确实不会动。
			// 这里先说明白，而不是让玩家自己发现——与 pe.timewatch.bind.no_tick 同一个用意。
			if (acc == null)
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.ae_no_bus"));
			else aeBus = AEIntegration.AE_BUS_ACCELERATOR_ID.equals(acc.getId());
		}

		if (aeBus)
		{
			// AE2 输入/输出总线按"实际搬运件数"从 EU 额度扣费，与 GT 机器（拦扣电口代付）不是一个口径，
			// 所以不复用 pe.timewatch.bind.added
			addedKey = "pe.timewatch.bind.ae_bus";
		}
		else if (type != TimeWatchBindings.TYPE_POWER_SOURCE)
		{
			addedKey = "pe.timewatch.bind.added";
		}
		else
		{
			// AEGU/UEGA 是 EMC 缓存型动力源：汇率（1 EMC → 2.5 EU）与「无正面输出」都和 GT 动力仓不同，
			// 所以给它们单独一条提示，而不是复用 pe.timewatch.bind.source。
			addedKey = tile instanceof AEGUTile
				? "pe.timewatch.bind.source.emc"
				: "pe.timewatch.bind.source";
		}

		// 新条目的初始倍率写 0 = 未指定，跟随通用倍率（规格 17.2 / 验收 43）。
		// 写 0 而不是当时那个数值，通用倍率后来变了这条也跟着变。
		if (TimeWatchPlayerData.addBinding(player, mode, dimension, x, y, z, TimeWatchBindings.FOLLOW_SPEED, type, max))
			player.addChatComponentMessage(new ChatComponentTranslation(addedKey, dimension, x, y, z));
		// 六级终焉是 int32：把 "已达上限(2147483647)" 打给玩家毫无意义，单独一条文案
		else if (max == Integer.MAX_VALUE)
			player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.full.infinite"));
		else player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.bind.full", max));
	}

	/** 一页绑定里第几条是这一格（按坐标比）；没有返回 -1。面板发的下标就是这里的返回值。 */
	private static int indexOfBinding(List<TimeWatchBindings.Binding> page, int dimension, int x, int y, int z)
	{
		for (int i = 0; i < page.size(); i++)
		{
			TimeWatchBindings.Binding binding = page.get(i);

			if (binding.getDimension() == dimension && binding.getX() == x
				&& binding.getY() == y && binding.getZ() == z) return i;
		}

		return -1;
	}

	/**
	 * 让客户端打开怀表面板、切到方块加速页、并把第 {@code focusRow} 行滚到中间 + 高亮
	 * （潜行 + 右键一个已绑定方块走这里）。
	 * <p>
	 * <b>为什么复用 {@link TimeWatchSyncPKT} 而不是新造一个"打开面板"包。</b>面板要显示的一切
	 * （行序、名字、每行是不是 GT 宿主、三态值）都在这份快照里，而 {@code focusIndex} 是它的一个字段：
	 * 客户端收到时数据与定位请求是<b>同一个原子</b>，不存在「收到定位请求但快照还是旧的」那一帧
	 * ——那种帧会把「定位到第 3 行」定到别人身上。分成两个包就得让客户端自己等一帧才能定位。
	 * <p>
	 * 连续右键另一个已绑定方块 = 再发一份快照、覆盖定位目标（不做队列：玩家想看的是<b>最后</b>点的那个）。
	 */
	private static void openBoundPanel(EntityPlayer player, int focusRow)
	{
		if (!(player instanceof EntityPlayerMP mp)) return;

		PacketHandler.sendTo(new TimeWatchSyncPKT(player, TimeWatchBindings.MODE_TILE, focusRow), mp);
	}

	/**
	 * 这条绑定是不是<b>GT 注入宿主</b> —— 也就是「加速方式」三态唯一有意义的那一类。
	 * <p>
	 * 判据只有一个：那一格上的机器实现了 {@link TimeWatchPaymentContext.Accelerable}
	 * （由三处 {@code PeTtTimeWatch*} mixin 加到 GT 类上）。它决定了加速是「跳进度 / 逐 tick 重入」
	 * 还是「兜底重放 {@code updateEntity}」——后者根本没有这两种语义，所以非 GT 行必须置灰。
	 * <p>
	 * AE 总线的认领结果<b>不</b>让它变 true：AE 页走的是 AE 自己的通道（{@code AeBusAccelerator}），
	 * 没有注入循环可切，给它一个能点却什么都不改变的下拉只会误导玩家。判不出（区块没加载 / GT 缺席 /
	 * 抛错）一律 false，与「认得但不是 GT」同一个出口。
	 */
	public static boolean isGtInjectionHost(EntityPlayer player, TimeWatchBindings.Binding binding)
	{
		if (player == null || binding == null) return false;

		try {
			World world = resolveWorld(player.worldObj, binding.getDimension());

			if (world == null) return false;

			int x = binding.getX();
			int y = binding.getY();
			int z = binding.getZ();

			// 区块没加载就不判（绝不为了一次判定去加载区块）：客户端会把该行置灰，这是安全方向
			if (!world.blockExists(x, y, z)) return false;

			return GTMachineAccelerator.accelerable(world, x, y, z) != null;
		} catch (Exception | LinkageError e) {
			// GT 缺席时 instanceof 就抛 LinkageError：按「不是 GT 宿主」处理
			return false;
		}
	}

	/**
	 * 绑定类型：EU 输出型 GT 方块（动力仓/电池缓冲/发电机）与 EMC 缓存型的 AEGU/UEGA
	 * 当作供电来源，其余方块当作加速目标。
	 */
	/**
	 * 这只怀表当前允许的绑定数。
	 * <p>
	 * <b>有星就按星的档位算</b>（{@link TimeWatchTemporal#bindingLimitForTier}：{@code 32 × 2^⌈N/3⌉}，
	 * 六级终焉 = int32）；<b>没有星</b>就回落到配置里的 {@code timeWatchMaxBindings}——那是"裸表"的额度，
	 * 也是所有人一开始拿到的额度。星放在电池槽里，所以这个上限跟着物品走：摘下来立刻回落，
	 * 但**已经绑好的条目不会被删**（上限只挡新增），换回星就又能用。
	 */
	public static int maxBindings(ItemStack watch)
	{
		int tier = TimeWatchContainer.batteryTier(watch);
		int limit = TimeWatchTemporal.bindingLimitForTier(tier);

		return limit > 0 ? limit : Math.max(1, ProjectEConfig.timeWatchMaxBindings);
	}

	private static int bindingType(TileEntity tile)
	{
		// ★ AEGU / UEGA 判在 GT 之前，且这一行不出现任何 gregtech.* 名称：
		//   它们不是 GT 类，所以 GT 缺席时这条分支照样生效，也不会触发下面那段的类解析。
		//   否则 AEGU 会掉进下面的 instanceof，被记成 TYPE_ACCELERATE（当加速目标，抽不到电）。
		if (tile instanceof AEGUTile) return TimeWatchBindings.TYPE_POWER_SOURCE;

		try {
			if (!(tile instanceof BaseMetaTileEntity base)) return TimeWatchBindings.TYPE_ACCELERATE;

			IMetaTileEntity mte = base.getMetaTileEntity();

			if (!(mte instanceof MetaTileEntity meta) || !meta.isEnetOutput())
				return TimeWatchBindings.TYPE_ACCELERATE;
		} catch (LinkageError e) {
			// 没有 GT 时走不到这里；万一走到，当普通方块处理
			return TimeWatchBindings.TYPE_ACCELERATE;
		}

		return TimeWatchBindings.TYPE_POWER_SOURCE;
	}

	/**
	 * 动力仓正面（getFrontFacing）那一格是否接了能接电的方块。
	 */
	private static boolean isFrontConnected(World world, int x, int y, int z)
	{
		try {
			TileEntity tile = world.getTileEntity(x, y, z);

			if (!(tile instanceof BaseMetaTileEntity base)) return false;

			ForgeDirection front = base.getFrontFacing();

			return connectsEnergy(world.getTileEntity(x + front.offsetX, y + front.offsetY, z + front.offsetZ));
		} catch (LinkageError e) {
			return false;
		}
	}

	private static boolean connectsEnergy(TileEntity neighbour)
	{
		if (neighbour == null) return false;

		return neighbour instanceof IEnergyConnected
			|| neighbour instanceof IEnergySink
			|| neighbour instanceof IEnergyReceiver;
	}

	@SideOnly(Side.CLIENT)
	private static void openWirelessGui(ItemStack stack)
	{
		PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_REQUEST_SYNC));
		// 打开的就是当前模式那一页：damage 现在承载模式索引 0..3，不再有「开/关」
		Minecraft.getMinecraft().displayGuiScreen(
			new GUITimeWatch(TimeWatchBindings.clampMode(stack.getItemDamage())));
	}

	/** 模式的显示名 key。四个模式与面板四页一一对应。 */
	private static String modeNameKey(int mode)
	{
		return switch (TimeWatchBindings.clampMode(mode))
		{
			case TimeWatchBindings.MODE_WORLD -> "pe.timewatch.page.world";
			case TimeWatchBindings.MODE_AE -> "pe.timewatch.page.ae";
			case TimeWatchBindings.MODE_TEMP -> "pe.timewatch.page.temp";
			default -> "pe.timewatch.page.tile";
		};
	}

	/**
	 * 怀表替机器付电时<b>额外收的 EMC 运行费（每 tick）</b>。
	 * <p>
	 * <b>现在恒为 0 —— 运行费已取消。</b>怀表只按机器真实的电费结账（EU 额度 / 蒸汽罐，
	 * 其中一半可由缓存里的 EMC 抵掉，见 {@link TimeWatchPaymentContext#payMachineEnergy}），
	 * 不再有「用时间洪流要额外烧 EMC」这一层。
	 * <p>
	 * 本方法是这笔费用的<b>唯一价格表</b>：将来要恢复或调价，只动这一个函数，调用点
	 * （{@code applyAcceleration} 里那句 {@code consumeFuel}）不用改 —— 它拿到 0 就直接放行，
	 * {@code ItemPE.consumeFuel} 对 {@code amount <= 0} 的第一句就是 {@code return true}。
	 */
	public double getEmcPerTick(int charge) {
		return 0.0D;
	}

	// ---------------------------------------------------------------- EMC 缓存（怀表唯一的 EMC 池）

	/**
	 * 缓存存量（long，clamp 到 {@code [0, WATCH_EMC_CAPACITY]}）。
	 * <p>
	 * 读坏值不抛也不信任：旧存档/手改 NBT 里的负数会被折成 0，超过容量的折到容量 —— 付款口拿到的
	 * 永远是一个可以安全参与减法的非负数。
	 */
	public static long getWatchEmc(ItemStack stack) {
		if (stack == null || !stack.hasTagCompound()) return 0L;

		long stored = stack.getTagCompound().getLong(NBT_WATCH_EMC);

		if (stored <= 0L) return 0L;

		return Math.min(WATCH_EMC_CAPACITY, stored);
	}

	private static void setWatchEmc(ItemStack stack, long value) {
		if (stack == null) return;

		if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());

		stack.getTagCompound().setLong(NBT_WATCH_EMC, value <= 0L ? 0L : Math.min(WATCH_EMC_CAPACITY, value));
	}

	/**
	 * 往缓存里灌 EMC（星光、燃料、临时加速退款都走它）。返回真正装进去的量。
	 * 饱和加：到容量就停，绝不回绕成负数。
	 */
	public static long addWatchEmc(ItemStack stack, long delta) {
		if (stack == null || delta <= 0L) return 0L;

		long now = getWatchEmc(stack);
		long added = Math.min(WATCH_EMC_CAPACITY - now, delta);

		if (added <= 0L) return 0L;

		setWatchEmc(stack, now + added);

		return added;
	}

	/** 从缓存扣 EMC：够就扣并返回 true，不够<b>一分不扣</b>。 */
	public static boolean spendWatchEmc(ItemStack stack, long cost) {
		if (cost <= 0L) return true;

		long now = getWatchEmc(stack);

		if (now < cost) return false;

		setWatchEmc(stack, now - cost);

		return true;
	}

	/**
	 * 槽位服务：<b>每 tick 一次</b>，由 {@link #applyAcceleration} 在付款之前调用。
	 * <p>
	 * 返回值是「电池槽里是不是六级终焉之星」—— 付款口那条短路就读这一个 boolean。
	 * 它必须在这里判（每 tick 一次），不能在 {@code payMachineEnergy} 里现查：那是每条目标每 tick 的最热路径。
	 * <p>
	 * 抽取与燃烧都按 {@link #SLOT_SERVICE_INTERVAL_TICKS} 节流，判据是一次取模，不建任何表。
	 */
	private static boolean serviceWatchSlots(World world, ItemStack stack) {
		boolean infinite = TimeWatchContainer.batteryIsInfiniteStar(stack);

		if (world.getTotalWorldTime() % SLOT_SERVICE_INTERVAL_TICKS != 0L) return infinite;

		// 无限星在电池槽里时，抽与烧都没有意义（也不该去动那颗星的 NBT）
		if (infinite) return true;

		serviceBatterySlot(stack);
		serviceFuelSlot(stack);

		return false;
	}

	/** 电池槽：缓存低于半满时抽一批（单次上限 {@link #STAR_EXTRACT_MAX}），抽到半满即停。 */
	private static void serviceBatterySlot(ItemStack stack) {
		long cache = getWatchEmc(stack);

		if (cache >= WATCH_EMC_CAPACITY / 2L) return;

		ItemStack star = TimeWatchContainer.readSlot(stack, TimeWatchContainer.SLOT_BATTERY);

		if (star == null || !(star.getItem() instanceof IItemEmc starEmc)) return;

		// getStoredEmc 每轮只读一次：先看还剩多少，再决定抽多少（读它要走 NBT 解析，别调两遍）
		double stored = starEmc.getStoredEmc(star);

		if (stored <= 0.0D) return;

		double want = Math.min((double) STAR_EXTRACT_MAX, (double) (WATCH_EMC_CAPACITY / 2L - cache));
		double taken = starEmc.extractEmc(star, want);

		if (taken <= 0.0D) return;

		if (addWatchEmc(stack, (long) taken) <= 0L) return;

		// 星自己的 EMC 变了，写回槽位（星是 NBT 里的一份拷贝，不写回等于白抽）
		TimeWatchContainer.writeSlot(stack, TimeWatchContainer.SLOT_BATTERY, star);
	}

	/**
	 * 燃料槽：每次服务<b>烧掉至多 1 个</b>，按 EMC 值灌进缓存。
	 * <p>
	 * 1 件 / {@link #SLOT_SERVICE_INTERVAL_TICKS} tick = 2 件/秒，与「每秒一次汲取」同量级；
	 * 再快就是一味的 EMC 泵，再慢则一件炼金燃料的 EMC 值跟不上 50% 抵账的需求。
	 * 缓存已经到半满就停手 —— 燃料是玩家烧出来的，不该在没用处的时候烧掉。
	 */
	/**
	 * 把燃料槽里的<b>整组</b>燃料一次性烧成 EMC（用户口径：入门即焚，不做逐件循环）。
	 * <p>
	 * <b>为什么不逐件 {@code addWatchEmc}</b>：那是 ProjectE 那边的写法（一件一次），在 e18 量级的缓存上
	 * 纯属把 64 次乘法与 64 次 NBT 写塞进同一个 tick。这里一次除法算出"装得下几件"、一次饱和加、
	 * 一次写回，件数只用于决定格子剩多少。
	 * <p>
	 * <b>装不下的部分原样留在格里</b>：满缓存时塞一组永恒燃料进去，如果直接清空就等于白吃玩家的东西。
	 *
	 * @return {@code true} 表示缓存装不下整组，格子里还剩（调用方据此提示玩家）
	 */
	public static boolean burnFuelSlot(ItemStack stack) {
		ItemStack fuel = TimeWatchContainer.readSlot(stack, TimeWatchContainer.SLOT_FUEL);

		if (fuel == null || fuel.getItem() != ObjHandler.fuels) return false;

		long per = (long) EMCHelper.getEmcValue(fuel);

		if (per <= 0L) return false;

		long room = WATCH_EMC_CAPACITY - getWatchEmc(stack);
		long fit = Math.min((long) fuel.stackSize, room / per);

		if (fit <= 0L) return true;

		// 饱和乘：per 来自配方表，第三方 mapper 可以把它改到很大
		long gain = per > Long.MAX_VALUE / fit ? Long.MAX_VALUE : per * fit;

		addWatchEmc(stack, gain);

		int left = fuel.stackSize - (int) fit;

		if (left > 0) {
			fuel.stackSize = left;
			TimeWatchContainer.writeSlot(stack, TimeWatchContainer.SLOT_FUEL, fuel);
		} else {
			TimeWatchContainer.writeSlot(stack, TimeWatchContainer.SLOT_FUEL, null);
		}

		return left > 0;
	}

	/** 每 10 tick 的安全网：槽里若还有燃料（例如旧存档或别处塞进来的），按同一套整组烧掉。 */
	private static void serviceFuelSlot(ItemStack stack) {
		burnFuelSlot(stack);
	}

	// ---------------------------------------------------------------- 蒸汽罐(第二货币)

	/**
	 * 怀表蒸汽罐的存量（mB）。罐子挂在物品 NBT 上 —— 规格第十四节：怀表本身可以当流体容器预先装蒸汽。
	 * 蒸汽时代没有动力仓，EU 额度在那里攒不到东西，所以两套货币并存、互不换算（规格 14.9）。
	 */
	public static long getSteamMB(ItemStack stack) {
		if (stack == null || !stack.hasTagCompound()) return 0L;

		NBTTagCompound tag = stack.getTagCompound();
		// 新存档写 long；旧存档写的是 int，按 tag 类型回退读，不丢存档（验收 7）
		long stored = tag.hasKey(NBT_STEAM, Constants.NBT.TAG_LONG)
			? tag.getLong(NBT_STEAM)
			: tag.getInteger(NBT_STEAM);

		if (stored <= 0L) return 0L;

		return Math.min(STEAM_CAPACITY_MB, stored);
	}

	private static void setSteamMB(ItemStack stack, long milliBuckets) {
		if (stack == null) return;

		if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());

		// setLong 直接把旧存档那条 int 换成 long，写一次即完成迁移
		stack.getTagCompound().setLong(NBT_STEAM, Math.max(0L, Math.min(STEAM_CAPACITY_MB, milliBuckets)));
	}

	/** 蒸汽存量的可读化文本（验收 8）：与额度共用一套 1.2k / 3.4M / 1.0T 缩写。 */
	public static String formatSteamMB(long milliBuckets) {
		return TimeWatchEnergy.formatEU(BigInteger.valueOf(Math.max(0L, milliBuckets)));
	}

	/**
	 * 从蒸汽罐扣 {@code milliBuckets} mB。罐子不够就<b>一点都不扣</b>并返回 false ——
	 * 付款方据此事先判定，绝不出现"只扣一半"的中间态（规格 I5）。
	 */
	public static boolean drainSteam(ItemStack stack, long milliBuckets) {
		if (milliBuckets <= 0L) return true;

		long have = getSteamMB(stack);

		if (milliBuckets > have) return false;

		setSteamMB(stack, have - milliBuckets);

		return true;
	}

	@Override
	public FluidStack getFluid(ItemStack container) {
		long stored = getSteamMB(container);

		// 流体栈的 amount 是 int：超过 int 的部分在这里截断对外显示，罐里实际存量不受影响
		return stored <= 0L ? null : steamStack((int) Math.min(stored, Integer.MAX_VALUE));
	}

	@Override
	public int getCapacity(ItemStack container) {
		// 接口签名不能改：对外只报 int 能表达的上限，内部容量仍是 long
		return (int) Math.min(STEAM_CAPACITY_MB, Integer.MAX_VALUE);
	}

	@Override
	public int fill(ItemStack container, FluidStack resource, boolean doFill) {
		if (resource == null || resource.amount <= 0 || !isSteam(resource)) return 0;

		long stored = getSteamMB(container);
		long space = STEAM_CAPACITY_MB - stored;

		if (space <= 0L) return 0;

		// resource.amount 是 int：单次最多灌 Integer.MAX_VALUE，多次调用在 long 里累加（验收 5）
		int accepted = (int) Math.min(space, resource.amount);

		if (doFill) setSteamMB(container, stored + accepted);

		return accepted;
	}

	@Override
	public FluidStack drain(ItemStack container, int maxDrain, boolean doDrain) {
		long stored = getSteamMB(container);

		if (stored <= 0L || maxDrain <= 0) return null;

		int taken = (int) Math.min(stored, maxDrain);

		// 先把流体栈造出来再扣罐子：造不出来（GT 缺席 / 蒸汽流体注册缺失）时宁可一份都不给，
		// 也不能出现「罐里的蒸汽少了、调用方什么都没拿到」这种凭空蒸发
		FluidStack drained = steamStack(taken);

		if (drained == null || drained.amount <= 0) return null;

		// 扣的量以流体栈实际装下的为准（上游可能把超长部分截断过）
		long consumed = Math.min((long) taken, (long) drained.amount);

		if (doDrain) setSteamMB(container, stored - consumed);

		return drained;
	}

	/** 只接蒸汽：GT 的蒸汽判定，GT 不在时一律不接（宁可罐子装不进去，也不装错东西）。 */
	private static boolean isSteam(FluidStack fluid) {
		// 这两个方法会被别的模组的流体管道 / 储罐代码直接调到，抛出去就是崩在别人那边，所以一律吞掉
		try {
			return GTModHandler.isSteam(fluid);
		} catch (Exception | LinkageError e) {
			return false;
		}
	}

	/** mB -> 蒸汽流体栈，只用于显示与容器往返。 */
	private static FluidStack steamStack(int milliBuckets) {
		try {
			return GTModHandler.getSteam(milliBuckets);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	@Override
	public byte getMode(ItemStack stack) {
		// damage 就是模式索引 0..3（不再有「开/关」这一层）
		return (byte) TimeWatchBindings.clampMode(stack.getItemDamage());
	}

	@Override
	public void changeMode(EntityPlayer player, ItemStack stack)
	{
		// 顺序循环四个模式：damage 只承载模式索引，写进去的是 0..3
		int next = (TimeWatchBindings.clampMode(stack.getItemDamage()) + 1) % TimeWatchBindings.MODE_COUNT;

		stack.setItemDamage(next);

		if (next == TimeWatchBindings.MODE_WORLD) playUnChargeSound(player);
		else playChargeSound(player);

		player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.mode_switch",
			new ChatComponentTranslation(modeNameKey(next)).getUnformattedTextForChat()));

		// 服务端改完立刻回一份快照：客户端按 G 时是「先预测下一页、再发包」，回程到了两边就一致。
		// 不带这一份的话，面板要等下一次每秒快照才拿到新的模式（那就是 1 秒的空窗）。
		if (player instanceof EntityPlayerMP mp && !player.worldObj.isRemote)
			PacketHandler.sendTo(new TimeWatchSyncPKT(player, next), mp);
	}

	public void playChargeSound(EntityPlayer player) {
		// 声音名必须是 sounds.json 里的键（"<modid>:<键>"）。这里原先写的 "projecte:clock"
		// 在 sounds.json 里没有对应条目，等于静音；本模组其它物品都用 item.pe*/item.peuncharge
		player.worldObj.playSoundAtEntity(player, "projecte:item.pecharge", 0.8F, 1.25F);
	}

	public void playUnChargeSound(EntityPlayer player) {
		player.worldObj.playSoundAtEntity(player, "projecte:item.peuncharge", 0.8F, 0.85F);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public IIcon getIconFromDamage(int dmg) {
		// 只有两张贴图，而模式有四个：世界时间页（0）是「不加速方块」的那一页，用 off 那张；
		// 另外三页都会（或将）加速方块，用 on 那张。多画两张贴图不在本次范围内。
		if (TimeWatchBindings.clampMode(dmg) == TimeWatchBindings.MODE_WORLD) return ringOff;
		return ringOn;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void registerIcons(IIconRegister register) {
		ringOff = register.registerIcon(this.getTexture("rings", "time_watch_off"));
		ringOn = register.registerIcon(this.getTexture("rings", "time_watch_on"));
	}

	/**
	 * 模式切换键（{@link PEKeybind#MODE}）<b>当前</b>绑定的键名。
	 * <p>
	 * tooltip 里写死 "G" 会骗人：玩家把小键盘 4 绑上去之后，文案还在说按 G。
	 * 这是纯客户端文案（{@link #addInformation} 只在客户端跑），直接用 {@link ClientKeyHelper}
	 * 读运行期键位即可，不需要为此走网络包。
	 * <p>
	 * 两级兜底：键位表要等客户端初始化才建好（{@code ClientKeyHelper.registerMCBindings}），
	 * 之前 {@code peToMc} 是 null；即便表建好了，{@code get(MODE)} 也可能取不到 KeyBinding。
	 * 两种情况都退回<b>枚举里的默认键码</b>的键名——绝不直接解引用，否则 tooltip 一渲染就是 NPE。
	 */
	@SideOnly(Side.CLIENT)
	private static String modeKeyName()
	{
		if (ClientKeyHelper.peToMc != null)
		{
			KeyBinding bound = ClientKeyHelper.peToMc.get(PEKeybind.MODE);

			if (bound != null) return ClientKeyHelper.getKeyName(bound);
		}

		return Keyboard.getKeyName(PEKeybind.MODE.defaultKeyCode);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean bool) {
		list.add(StatCollector.translateToLocal("pe.timewatch.tooltip1"));
		// 键名走参数：文案在 lang 里是「按[%s]键…」，键位改了文案跟着变（与宝石护甲那类提示同一写法）
		list.add(StatCollector.translateToLocalFormatted("pe.timewatch.tooltip2", modeKeyName()));
		list.add(StatCollector.translateToLocal("pe.timewatch.tooltip3"));
		list.add(StatCollector.translateToLocal("pe.timewatch.tooltip4"));

		// 模式 = damage，永远读得到，不再依赖「有没有 NBT」（旧版那是「开/关」的标记）
		list.add(String.format(StatCollector.translateToLocal("pe.timewatch.mode"),
			StatCollector.translateToLocal(modeNameKey(stack.getItemDamage()))));

		if (stack.hasTagCompound()) {
			// 蒸汽罐挂在物品自己身上，客户端直接读得到
			list.add(String.format(StatCollector.translateToLocal("pe.timewatch.steam"),
				formatSteamMB(getSteamMB(stack)), formatSteamMB(STEAM_CAPACITY_MB)));

			// 怀表自己的 EMC 池：缓存与两个槽位都在物品 NBT 上，客户端直接读得到（与蒸汽罐同一条路）
			list.add(String.format(StatCollector.translateToLocal("pe.timewatch.emc"),
				TimeWatchEnergy.formatCache(getWatchEmc(stack))));

			// 额度与绑定在服务端玩家数据里，客户端只能读服务端下发的快照
			list.add(String.format(StatCollector.translateToLocal("pe.timewatch.energy"),
				TimeWatchEnergy.formatEU(TimeWatchSyncPKT.getClientStoredEU()),
				TimeWatchEnergy.formatEU(TimeWatchSyncPKT.getClientCapacityEU())));

			// 快照只带当前模式那一页的绑定，所以这里数的是「这一页绑了几个」
			int bound = TimeWatchSyncPKT.getClientBindings().size();

			if (bound > 0) {
				list.add(String.format(StatCollector.translateToLocal("pe.timewatch.bound"),
					bound, TimeWatchSyncPKT.getClientGlobalSpeed()));
			}
		}
	}

	@Override
	@Optional.Method(modid = "Baubles")
	public baubles.api.BaubleType getBaubleType(ItemStack itemstack) {
		return BaubleType.BELT;
	}

	@Override
	@Optional.Method(modid = "Baubles")
	public void onWornTick(ItemStack stack, EntityLivingBase player) {
		this.onUpdate(stack, player.worldObj, player, 0, false);
	}

	@Override
	@Optional.Method(modid = "Baubles")
	public void onEquipped(ItemStack itemstack, EntityLivingBase player) {}

	@Override
	@Optional.Method(modid = "Baubles")
	public void onUnequipped(ItemStack itemstack, EntityLivingBase player) {}

	@Override
	@Optional.Method(modid = "Baubles")
	public boolean canEquip(ItemStack itemstack, EntityLivingBase player) {
		return true;
	}

	@Override
	@Optional.Method(modid = "Baubles")
	public boolean canUnequip(ItemStack itemstack, EntityLivingBase player) {
		return true;
	}

	public static void blacklist(Class<? extends TileEntity> clazz) {
		if (clazz != null) internalBlacklist.add(clazz.getName());
	}

	/**
	 * 禁止某个方块类被怀表按随机 tick 重放（默认全部允许，见
	 * {@link MeasuredPollAccelerator#denyBlock(Class)}）。
	 * <p>
	 * 1.7.10 的随机 tick 与调度 tick 共用 {@code Block.updateTick}：火蔓延、冰融化、落沙、水流、岩浆、红石、
	 * 活塞都挂在上面；而作物、树苗、甘蔗、仙人掌重放出来的产物在 ProjectE 里都能换成 EMC。
	 * 默认全开是整合包自己的选择，要收紧就点名这几类：
	 * <pre>
	 * TimeWatch.denyBlockAcceleration(BlockLiquid.class);   // 水流 / 岩浆
	 * TimeWatch.denyBlockAcceleration(BlockFire.class);     // 火蔓延
	 * TimeWatch.denyBlockAcceleration(BlockCrops.class);    // 作物 = EMC 印刷机
	 * </pre>
	 */
	public static void denyBlockAcceleration(Class<? extends Block> clazz) {
		MeasuredPollAccelerator.denyBlock(clazz);
	}

	/**
	 * 该类方块不允许被怀表绑定。绑定入口用它做拒绝校验。
	 */
	public static boolean isBlacklisted(Class<?> clazz) {
		return clazz != null && internalBlacklist.contains(clazz.getName());
	}

	/**
	 * GT 机器加速器：认任何被 {@code PeTtTimeWatch*} mixin 加上了
	 * {@link TimeWatchPaymentContext.Accelerable} 接口的机器（单方块与多方块都算），
	 * 把"推进虚拟 tick"交给机器自己那份实现。
	 * <p>
	 * {@link #getCostPerTick} **必须返回 0**：GT 机器的钱是在 mixin 拦下的 drainEnergy* 里扣的，
	 * 再在 TimeWatch 侧结算一次就是双扣（规格 12.8 / 验收 26）。它的残留用途只剩
	 * "非 GT 加速器表达每步价格"和 GUI 预估。
	 */
	private static final class GTMachineAccelerator implements ITimeWatchAccelerator
	{
		@Override
		public boolean canAccelerate(World world, int x, int y, int z)
		{
			return accelerable(world, x, y, z) != null;
		}

		@Override
		public long getCostPerTick(World world, int x, int y, int z)
		{
			return 0L;
		}

		@Override
		public int accelerate(World world, int x, int y, int z, int times)
		{
			TimeWatchPaymentContext.Accelerable target = accelerable(world, x, y, z);
			int done = target == null ? 0 : target.timewatch$advance(times);

			// 规格 22.7.1 的新口径（2026-11-24 反转）：注入路径真推进过轮次，就是「这一 tick 花过预算」。
			// 上报点选在这一处、而不是三处 mixin 的循环里：reportBudgetSpent 只置一个每 tick 的布尔量，
			// 按轮（最多 255 次/机）去写纯属热循环上的冗余写；done > 0 后再报一次，既不会漏也不会重复。
			if (done > 0) MeasuredPollAccelerator.Safety.reportBudgetSpent();

			return done;
		}

		@Override
		public String getId()
		{
			return "projecte:gt_machine";
		}

		private static TimeWatchPaymentContext.Accelerable accelerable(World world, int x, int y, int z)
		{
			TileEntity tile = world.getTileEntity(x, y, z);

			if (!(tile instanceof BaseMetaTileEntity base)) return null;

			IMetaTileEntity mte = base.getMetaTileEntity();

			if (mte instanceof TimeWatchPaymentContext.Accelerable target) return target;

			return null;
		}
	}

}
