package moze_intel.projecte.utils;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

/**
 * 多流体桶的账本：一个 {@link ItemStack} 的 {@code stackTagCompound} 里记「若干种流体各自的存量」加上「当前选中第几条」。
 * <p>
 * 形状与参考实现一致：{@code Fluids} 是 {@code NBTTagList}（每项 {@code NBTTagCompound{FluidName, Amount}}），
 * {@code Selected} 是 0 基下标。这里是纯静态工具、不引用任何 Item 子类，所以单测不必实例化物品
 * （{@code ItemPE} 的构造器会读 {@code ObjHandler.tab}，一读就是全量静态初始化）。
 * <p>
 * <b>为什么分成「名字版核心」+「Forge 适配层」两层。</b>凡是碰 {@code Fluid}/{@code FluidStack} 的方法在这个仓库的
 * JUnit JVM 里都跑不起来：造一个 {@code FluidStack} 要先过 {@code FluidRegistry.isFluidRegistered}，而
 * {@code FluidRegistry} 的静态块要注册水与岩浆，那条路会走到 {@code Loader.instance()}，
 * {@code Loader} 的构造器又把父类加载器强转成 {@code LaunchClassLoader}——裸 JUnit 里必炸。
 * 所以真正做决定的算术全部落在 {@code *ByName} / {@code *Amount} 这些只吃 {@code String}/{@code int} 的方法上，
 * {@link #fill}, {@link #getSelected}, {@link #drainSelected}, {@link #drainFluid} 只是它们的薄壳。
 * {@code FluidStack} 本身已经保证了流体已注册（它的构造器就是这个校验），所以核心层不再重复查表。
 * <p>
 * 三条不变量：一种流体只占一条（同名条目不会被重复追加）；单条 {@code Amount} 永不超过调用方给的每种容量；
 * 下标在每次使用时夹紧到 {@code [0, typeCount-1]}，所以外部把 {@code Selected} 写坏也不会越界。
 */
public final class MultiFluidStorage
{
	/** 条目列表的键。{@code NBTTagList}，元素类型 10（compound）。 */
	public static final String TAG_FLUIDS = "Fluids";
	/** 选中的下标，int，0 基。 */
	public static final String TAG_SELECTED = "Selected";
	/** 条目里的流体名，String，{@link FluidRegistry} 的注册名（不是 fluid id）。 */
	public static final String TAG_FLUID_NAME = "FluidName";
	/** 条目里的存量，int（mB）。 */
	public static final String TAG_AMOUNT = "Amount";

	/** {@code NBTTagList} 的元素类型：compound。 */
	private static final int TAG_TYPE_COMPOUND = 10;

	private MultiFluidStorage()
	{
	}

	/** 已记了几种流体；没有 NBT 就是 0。 */
	public static int typeCount(ItemStack stack)
	{
		NBTTagList list = fluids(stack, false);
		return list == null ? 0 : list.tagCount();
	}

	/** 这一种流体一共存了多少 mB（同名条目理论上只有一条，这里仍按 long 求和后再收回）。 */
	public static int amountOf(ItemStack stack, Fluid fluid)
	{
		return fluid == null ? 0 : amountByName(stack, fluid.getName());
	}

	/** 名字版的 {@link #amountOf}：不碰流体注册表。 */
	public static int amountByName(ItemStack stack, String fluidName)
	{
		NBTTagList list = fluids(stack, false);

		if (list == null || fluidName == null) return 0;

		long total = 0L;

		for (int i = 0; i < list.tagCount(); i++)
		{
			NBTTagCompound entry = list.getCompoundTagAt(i);

			if (fluidName.equals(entry.getString(TAG_FLUID_NAME)))
				total += entry.getInteger(TAG_AMOUNT);
		}

		return total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
	}

	/**
	 * 灌进去，返回**实际接受**的量。
	 * <p>
	 * 类型已满（{@code typeCount == maxTypes} 且这是一种新流体）返回 0 且不新增条目；单条存量夹紧到 {@code capacityPerType}。
	 * {@code doFill} 为 false 时只算不写（连 NBT 都不建，模拟必须无副作用）。
	 */
	public static int fill(ItemStack stack, FluidStack resource, int maxTypes, int capacityPerType, boolean doFill)
	{
		if (resource == null || resource.getFluid() == null) return 0;

		return fillByName(stack, resource.getFluid().getName(), resource.amount, maxTypes, capacityPerType, doFill);
	}

	/** 名字版的 {@link #fill}：全部夹紧与上限判定都在这里。 */
	public static int fillByName(ItemStack stack, String fluidName, int amount, int maxTypes, int capacityPerType,
		boolean doFill)
	{
		if (stack == null || fluidName == null || fluidName.isEmpty() || amount <= 0) return 0;
		if (maxTypes <= 0 || capacityPerType <= 0) return 0;

		NBTTagList list = fluids(stack, doFill);
		int index = indexOf(list, fluidName);

		if (index < 0)
		{
			if (list != null && list.tagCount() >= maxTypes) return 0;

			int accepted = (int) Math.min((long) capacityPerType, (long) amount);

			if (doFill)
			{
				NBTTagCompound entry = new NBTTagCompound();
				entry.setString(TAG_FLUID_NAME, fluidName);
				entry.setInteger(TAG_AMOUNT, accepted);
				list.appendTag(entry);
			}

			return accepted;
		}

		NBTTagCompound entry = list.getCompoundTagAt(index);
		long stored = entry.getInteger(TAG_AMOUNT);
		// 先转 long 再减：桶中宇宙那一档 1.024e9 + 1e9 会溢出 int。
		long room = Math.min((long) capacityPerType - stored, (long) amount);

		if (room <= 0) return 0;

		if (doFill) entry.setInteger(TAG_AMOUNT, (int) (stored + room));

		return (int) room;
	}

	/** 选中那条的注册名；空、无 NBT 都答 null。不碰流体注册表。 */
	public static String selectedName(ItemStack stack)
	{
		NBTTagList list = fluids(stack, false);

		if (list == null || list.tagCount() == 0) return null;

		return list.getCompoundTagAt(selectedIndex(stack, list.tagCount())).getString(TAG_FLUID_NAME);
	}

	/** 选中那条的存量；空、无 NBT 都答 0。不碰流体注册表。 */
	public static int selectedAmount(ItemStack stack)
	{
		NBTTagList list = fluids(stack, false);

		if (list == null || list.tagCount() == 0) return 0;

		return list.getCompoundTagAt(selectedIndex(stack, list.tagCount())).getInteger(TAG_AMOUNT);
	}

	/** 选中那条流体；空、无 NBT、名未注册、量为 0 都答 null。 */
	public static FluidStack getSelected(ItemStack stack)
	{
		String name = selectedName(stack);

		if (name == null) return null;

		Fluid fluid = FluidRegistry.getFluid(name);
		int amount = selectedAmount(stack);

		if (fluid == null || amount <= 0) return null;

		return new FluidStack(fluid, amount);
	}

	/**
	 * 只动选中那条。扣到 0 时把该条从列表里删掉，并把 {@code Selected} 修正回 {@code [0, typeCount-1]}（空列表置 0）。
	 */
	public static FluidStack drainSelected(ItemStack stack, int maxDrain, boolean doDrain)
	{
		String name = selectedName(stack);

		if (name == null) return null;

		// 先查表再扣：名未注册时扣了也造不出 FluidStack，等于把流体扣没了还什么都不给。
		Fluid fluid = FluidRegistry.getFluid(name);

		if (fluid == null) return null;

		int drained = drainSelectedAmount(stack, maxDrain, doDrain);

		return drained <= 0 ? null : new FluidStack(fluid, drained);
	}

	/** 名字版的核心：返回实际扣掉的量，删条目与修 {@code Selected} 都在这里。 */
	public static int drainSelectedAmount(ItemStack stack, int maxDrain, boolean doDrain)
	{
		if (stack == null || maxDrain <= 0) return 0;

		NBTTagList list = fluids(stack, false);

		if (list == null || list.tagCount() == 0) return 0;

		int index = selectedIndex(stack, list.tagCount());
		NBTTagCompound entry = list.getCompoundTagAt(index);
		int stored = entry.getInteger(TAG_AMOUNT);

		if (stored <= 0) return 0;

		int drained = Math.min(stored, maxDrain);

		if (doDrain)
		{
			int remaining = stored - drained;

			if (remaining <= 0)
			{
				list.removeTag(index);
				setSelected(stack, clampIndex(currentSelected(stack), list.tagCount()));
			}
			else
			{
				entry.setInteger(TAG_AMOUNT, remaining);
			}
		}

		return drained;
	}

	/**
	 * 按流体精确扣，不要求它是选中项。成功 true；量不足 / 没有这一种 / 参数不合法都是 false 且**一点不扣**。
	 */
	public static boolean drainFluid(ItemStack stack, Fluid fluid, int amount, boolean doDrain)
	{
		return fluid != null && drainFluidByName(stack, fluid.getName(), amount, doDrain);
	}

	/** 名字版的核心：按名精确扣。 */
	public static boolean drainFluidByName(ItemStack stack, String fluidName, int amount, boolean doDrain)
	{
		if (stack == null || fluidName == null || amount <= 0) return false;

		NBTTagList list = fluids(stack, false);

		if (list == null || list.tagCount() == 0) return false;

		int index = indexOf(list, fluidName);

		if (index < 0) return false;

		NBTTagCompound entry = list.getCompoundTagAt(index);
		int stored = entry.getInteger(TAG_AMOUNT);

		if (stored < amount) return false;

		if (doDrain)
		{
			int remaining = stored - amount;

			if (remaining <= 0)
			{
				list.removeTag(index);
				setSelected(stack, clampIndex(currentSelected(stack), list.tagCount()));
			}
			else
			{
				entry.setInteger(TAG_AMOUNT, remaining);
			}
		}

		return true;
	}

	/** 把选中项推到下一条，到末尾绕回第 0 条。下标写坏时先夹紧再推，所以坏值也能救回来。 */
	public static void cycleSelected(ItemStack stack)
	{
		if (stack == null) return;

		NBTTagList list = fluids(stack, false);
		int count = list == null ? 0 : list.tagCount();

		if (count <= 0)
		{
			setSelected(stack, 0);
			return;
		}

		setSelected(stack, (selectedIndex(stack, count) + 1) % count);
	}

	/** {@code create} 为 true 时保证 NBT 里存在一个可写的 {@code Fluids} 列表，否则缺键就答 null。 */
	private static NBTTagList fluids(ItemStack stack, boolean create)
	{
		if (stack == null) return null;

		NBTTagCompound nbt = stack.stackTagCompound;

		if (nbt == null)
		{
			if (!create) return null;

			nbt = new NBTTagCompound();
			stack.stackTagCompound = nbt;
		}

		if (!nbt.hasKey(TAG_FLUIDS))
		{
			if (!create) return null;

			nbt.setTag(TAG_FLUIDS, new NBTTagList());
		}

		return nbt.getTagList(TAG_FLUIDS, TAG_TYPE_COMPOUND);
	}

	private static int indexOf(NBTTagList list, String name)
	{
		if (list == null || name == null) return -1;

		for (int i = 0; i < list.tagCount(); i++)
			if (name.equals(list.getCompoundTagAt(i).getString(TAG_FLUID_NAME))) return i;

		return -1;
	}

	private static int selectedIndex(ItemStack stack, int count)
	{
		return clampIndex(currentSelected(stack), count);
	}

	private static int currentSelected(ItemStack stack)
	{
		NBTTagCompound nbt = stack == null ? null : stack.stackTagCompound;

		return nbt == null || !nbt.hasKey(TAG_SELECTED) ? 0 : nbt.getInteger(TAG_SELECTED);
	}

	private static int clampIndex(int value, int count)
	{
		if (count <= 0) return 0;
		if (value < 0) return 0;
		if (value >= count) return count - 1;

		return value;
	}

	private static void setSelected(ItemStack stack, int value)
	{
		NBTTagCompound nbt = stack.stackTagCompound;

		if (nbt == null)
		{
			nbt = new NBTTagCompound();
			stack.stackTagCompound = nbt;
		}

		nbt.setInteger(TAG_SELECTED, value);
	}
}
