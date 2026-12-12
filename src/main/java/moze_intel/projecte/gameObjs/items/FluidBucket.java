package moze_intel.projecte.gameObjs.items;

import java.util.List;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.MultiFluidStorage;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;
import net.minecraftforge.fluids.IFluidContainerItem;
import net.minecraftforge.fluids.IFluidHandler;

/**
 * 多流体桶的公共部分：N 种流体 × 每种 M mB，外加「选中第几种」。
 * <p>
 * 三档只在两个数字和「世界里能不能动手」上不同，所以档位由子类在构造器里给：{@link DarkMatterBucket} 4 / 640_000 且能收能倒，
 * {@link RedMatterBucket} 12 / 25_600_000、{@link UniverseBucket} 36 / 1_024_000_000 都只在机器与 AE2 流体终端里进出。
 * <p>
 * 名称只传<b>裸名</b>：{@link ItemPE#setUnlocalizedName(String)} 自己加 {@code pe_}，贴图路径也由裸名拼
 * （{@code projecte:} + 裸名，<b>不带</b> {@code items/}——那层由原版 {@code TextureMap} 的基路径给）。
 */
public abstract class FluidBucket extends ItemPE implements IFluidContainerItem
{
	/** 一次世界内交互搬运的体积（mB）：一个源方块、一次储罐抽取、一次倒出。 */
	protected static final int BUCKET_VOLUME = 1000;

	private final int maxTypes;
	private final int capacityPerType;

	protected FluidBucket(String bareUnlocalizedName, int maxTypes, int capacityPerType)
	{
		this.maxTypes = maxTypes;
		this.capacityPerType = capacityPerType;
		this.setUnlocalizedName(bareUnlocalizedName);
		this.setTextureName("projecte:" + bareUnlocalizedName);
		this.setMaxStackSize(1);
		this.setMaxDamage(0);
		this.setNoRepair();
	}

	/** 能装几种。 */
	public int getMaxTypes()
	{
		return maxTypes;
	}

	/** 每种能装多少 mB（不是总和）。 */
	public int getCapacityPerType()
	{
		return capacityPerType;
	}

	/** 世界里有没有普通右键行为；只有暗物质桶有。 */
	protected boolean hasWorldInteraction()
	{
		return false;
	}

	/** Start IFluidContainerItem **/
	@Override
	public FluidStack getFluid(ItemStack container)
	{
		return MultiFluidStorage.getSelected(container);
	}

	@Override
	public int getCapacity(ItemStack container)
	{
		return capacityPerType;
	}

	@Override
	public int fill(ItemStack container, FluidStack resource, boolean doFill)
	{
		return MultiFluidStorage.fill(container, resource, maxTypes, capacityPerType, doFill);
	}

	@Override
	public FluidStack drain(ItemStack container, int maxDrain, boolean doDrain)
	{
		return MultiFluidStorage.drainSelected(container, maxDrain, doDrain);
	}
	/** End IFluidContainerItem **/

	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		// 潜行右键换选中项：客户端与服务端都推进，两边的 NBT 各自 +1 之后再同步，结果一致。
		if (player.isSneaking())
		{
			MultiFluidStorage.cycleSelected(stack);
			return stack;
		}

		if (!hasWorldInteraction()) return stack;

		// 世界内交互只在一侧做：客户端不碰方块、不碰储罐，也不发多余的光线追踪。
		if (world.isRemote) return stack;

		MovingObjectPosition hit = getMovingObjectPositionFromPlayer(world, player, true);

		if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return stack;

		int x = hit.blockX;
		int y = hit.blockY;
		int z = hit.blockZ;

		if (collectFromTank(stack, world, x, y, z)) return stack;
		if (collectSourceBlock(stack, world, x, y, z)) return stack;

		placeSelected(stack, world, x, y, z, hit.sideHit);

		return stack;
	}

	/** 从 {@link IFluidHandler} 方块抽 1000 mB。先模拟，桶装不下的部分根本不去抽（抽出来又塞不回去就是销毁流体）。 */
	private boolean collectFromTank(ItemStack stack, World world, int x, int y, int z)
	{
		TileEntity tile = world.getTileEntity(x, y, z);

		if (!(tile instanceof IFluidHandler)) return false;

		IFluidHandler handler = (IFluidHandler) tile;
		FluidStack simulated = handler.drain(ForgeDirection.UNKNOWN, BUCKET_VOLUME, false);

		if (simulated == null || simulated.amount <= 0) return false;

		if (MultiFluidStorage.fill(stack, simulated, maxTypes, capacityPerType, false) <= 0) return false;

		FluidStack drained = handler.drain(ForgeDirection.UNKNOWN, simulated.amount, true);

		if (drained == null || drained.amount <= 0) return false;

		int accepted = MultiFluidStorage.fill(stack, drained, maxTypes, capacityPerType, true);

		if (accepted < drained.amount)
		{
			// 只可能发生在模拟与真扣之间状态变了：多出来的原样塞回去，塞不进去的也认了（比丢 1000 mB 好）。
			handler.fill(ForgeDirection.UNKNOWN, new FluidStack(drained.getFluid(), drained.amount - accepted), true);
		}

		return accepted > 0;
	}

	/** 把任意流体源方块收成 1000 mB。收不下就<b>不</b>销毁方块。 */
	private boolean collectSourceBlock(ItemStack stack, World world, int x, int y, int z)
	{
		Block block = world.getBlock(x, y, z);
		Fluid fluid = FluidRegistry.lookupFluidForBlock(block);

		if (fluid == null || !isSourceBlock(world, x, y, z)) return false;

		FluidStack one = new FluidStack(fluid, BUCKET_VOLUME);

		if (MultiFluidStorage.fill(stack, one, maxTypes, capacityPerType, false) < BUCKET_VOLUME) return false;

		MultiFluidStorage.fill(stack, one, maxTypes, capacityPerType, true);
		world.setBlockToAir(x, y, z);

		return true;
	}

	/** 把选中流体倒成源方块，扣 1000 mB。下界的水照参考实现走 fizz 冒烟、不放置。 */
	private boolean placeSelected(ItemStack stack, World world, int x, int y, int z, int side)
	{
		FluidStack selected = MultiFluidStorage.getSelected(stack);

		if (selected == null || selected.amount < BUCKET_VOLUME) return false;

		Block fluidBlock = selected.getFluid().getBlock();

		if (fluidBlock == null) return false;

		ForgeDirection dir = ForgeDirection.getOrientation(side);
		int px = x + dir.offsetX;
		int py = y + dir.offsetY;
		int pz = z + dir.offsetZ;

		if (world.provider.isHellWorld && selected.getFluid() == FluidRegistry.WATER)
		{
			world.playSoundEffect(px + 0.5D, py + 0.5D, pz + 0.5D, "random.fizz", 0.5F,
				2.6F + (world.rand.nextFloat() - world.rand.nextFloat()) * 0.8F);

			for (int i = 0; i < 8; i++)
				world.spawnParticle("largesmoke", px + world.rand.nextDouble(), py + world.rand.nextDouble(),
					pz + world.rand.nextDouble(), 0.0D, 0.0D, 0.0D);

			return true;
		}

		Material material = world.getBlock(px, py, pz).getMaterial();
		boolean replaceable = world.isAirBlock(px, py, pz) || (!material.isSolid() && !material.isLiquid());

		if (!replaceable || !fluidBlock.canPlaceBlockAt(world, px, py, pz)) return false;

		world.setBlock(px, py, pz, fluidBlock, 0, 3);
		MultiFluidStorage.drainSelected(stack, BUCKET_VOLUME, true);

		return true;
	}

	/** 源方块判定：模组流体问 {@link IFluidBlock#canDrain}，原版方块看 metadata 是不是 0（0 才是源，流动的从 1 起）。 */
	private static boolean isSourceBlock(World world, int x, int y, int z)
	{
		Block block = world.getBlock(x, y, z);

		if (block instanceof IFluidBlock) return ((IFluidBlock) block).canDrain(world, x, y, z);

		return world.getBlockMetadata(x, y, z) == 0;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean advanced)
	{
		NBTTagCompound nbt = stack.stackTagCompound;
		NBTTagList entries = nbt == null ? null : nbt.getTagList(MultiFluidStorage.TAG_FLUIDS, 10);
		int count = entries == null ? 0 : entries.tagCount();
		int selected = pe$selectedIndex(nbt == null ? 0 : nbt.getInteger(MultiFluidStorage.TAG_SELECTED), count);

		list.add(StatCollector.translateToLocalFormatted("pe.fluid_bucket.types", count, maxTypes));
		// 每种容量只在头部出现一次：GT 的流体名可以很长（例如熔融磁流体约束恒星物质），每行再带一遍容量会把 tooltip 撑到
		// 贴着屏幕边缘。每行因此只剩「名字 + 当前量」。
		list.add(StatCollector.translateToLocalFormatted("pe.fluid_bucket.capacity", pe$thousands(capacityPerType)));

		if (count == 0)
		{
			list.add(StatCollector.translateToLocal("pe.fluid_bucket.empty"));
		}
		else
		{
			// 选中项由三件事共同表达：这行「当前流体」摘要 + 选中行整行绿色 + 行尾的文字标签。不用任何行首符号。
			list.add(StatCollector.translateToLocalFormatted("pe.fluid_bucket.current",
				pe$fluidName(entries.getCompoundTagAt(selected))));

			for (int i = 0; i < count; i++)
			{
				NBTTagCompound entry = entries.getCompoundTagAt(i);
				String line = StatCollector.translateToLocalFormatted("pe.fluid_bucket.entry",
					pe$fluidName(entry), pe$thousands(entry.getInteger(MultiFluidStorage.TAG_AMOUNT)));

				list.add(i == selected ? "§a" + line + StatCollector.translateToLocal("pe.fluid_bucket.selected")
					: "§7" + line);
			}
		}

		list.add(StatCollector.translateToLocal("pe.fluid_bucket.cycle"));
	}

	/** 注册名换成可读名；查不到就退回来原名字串（流体被取消注册的整合包不该让整行 tooltip 消失）。 */
	private static String pe$fluidName(NBTTagCompound entry)
	{
		String stored = entry.getString(MultiFluidStorage.TAG_FLUID_NAME);
		Fluid fluid = FluidRegistry.getFluid(stored);

		return fluid == null ? stored : fluid.getLocalizedName();
	}

	/** 千分位：20,000。 */
	private static String pe$thousands(int value)
	{
		return String.format("%,d", value);
	}

	/** 与 MultiFluidStorage 的夹紧口径一致：负归 0，超出上界归最后一条（NBT 被外部写坏也能显示）。 */
	private static int pe$selectedIndex(int value, int count)
	{
		if (count <= 0) return 0;
		if (value < 0) return 0;
		if (value >= count) return count - 1;

		return value;
	}
}
