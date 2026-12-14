package moze_intel.projecte.gameObjs.items;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;

import org.junit.Test;

import moze_intel.projecte.utils.MultiFluidStorage;

/**
 * 三种多流体桶背后的账本：{@code Fluids} 列表 + {@code Selected} 下标上的全部算术与边界。
 *
 * <p><b>为什么被测的是「名字版」方法。</b>这个仓库的 JUnit JVM 里造不出 {@code FluidStack}：它的构造器要先过
 * {@code FluidRegistry.isFluidRegistered}，而 {@code FluidRegistry} 的静态块要注册水与岩浆，那条路走到
 * {@code Loader.instance()}，{@code Loader} 的构造器把父类加载器强转成 {@code LaunchClassLoader}——裸 JUnit
 * 里直接 {@code ClassCastException}（实测：{@code ModClassLoader.<init>} → {@code Loader.<init>}）。
 * 所以 Forge 适配层（{@code fill}/{@code getSelected}/{@code drainSelected}/{@code drainFluid}）只测它「没有东西」
 * 的那几条出口，真正做决定的夹紧、上限、删条目、修下标全在 {@code fillByName} / {@code selectedName} /
 * {@code drainSelectedAmount} / {@code drainFluidByName} 上测——生产代码里四个适配器就是它们的一行薄壳。</p>
 *
 * <p>这里也不实例化任何 {@code FluidBucket} 子类：{@code ItemPE} 的构造器读 {@code ObjHandler.tab}，
 * 一读就会把整个 {@code ObjHandler} 的静态初始化拖起来。三档的类型上限与每种容量直接当参数传进去，
 * 数值与三个物品的构造器逐字一致（4×640_000 / 12×25_600_000 / 36×1_024_000_000）。</p>
 */
public class MultiFluidStorageTest
{
	/** 暗物质桶。 */
	private static final int TYPES_DM = 4;
	private static final int CAP_DM = 640_000;

	/** 红物质桶。 */
	private static final int TYPES_RM = 12;
	private static final int CAP_RM = 25_600_000;

	/** 桶中宇宙。 */
	private static final int TYPES_UNIVERSE = 36;
	private static final int CAP_UNIVERSE = 1_024_000_000;

	/** 一个没有注册表参与的流体对象：{@code amountOf}/{@code drainFluid} 只读它的名字。 */
	private static final Item ITEM = new Item();

	private static String name(int index)
	{
		return "pe_multifluid_test_" + index;
	}

	private static Fluid fluid(int index)
	{
		return new Fluid(name(index));
	}

	private static ItemStack stack()
	{
		return new ItemStack(ITEM, 1);
	}

	private static NBTTagCompound tag(ItemStack stack)
	{
		return stack.stackTagCompound;
	}

	private static int fill(ItemStack stack, int index, int amount, int types, int capacity)
	{
		return MultiFluidStorage.fillByName(stack, name(index), amount, types, capacity, true);
	}

	/** 4 / 12 / 36 三档各自在自己的第 N+1 种上返回 0，且不新增条目。 */
	@Test
	public void eachTierStopsAtItsOwnTypeCount()
	{
		assertTypeLimit(TYPES_DM, CAP_DM);
		assertTypeLimit(TYPES_RM, CAP_RM);
		assertTypeLimit(TYPES_UNIVERSE, CAP_UNIVERSE);
	}

	private static void assertTypeLimit(int types, int capacity)
	{
		ItemStack stack = stack();

		for (int i = 0; i < types; i++)
			assertEquals("type " + i + " fits", 1000, fill(stack, i, 1000, types, capacity));

		assertEquals("every type is used", types, MultiFluidStorage.typeCount(stack));
		assertEquals("a new fluid is refused once the list is full", 0,
			MultiFluidStorage.fillByName(stack, name(types), 1000, types, capacity, true));
		assertEquals("and nothing was appended", types, MultiFluidStorage.typeCount(stack));
		assertEquals("nor was the refused fluid stored anywhere", 0,
			MultiFluidStorage.amountByName(stack, name(types)));
	}

	/** 同一种流体第二次灌装是加在原来那一条上，不新开一条。 */
	@Test
	public void theSameFluidKeepsASingleEntry()
	{
		ItemStack stack = stack();

		fill(stack, 0, 1000, TYPES_DM, CAP_DM);
		assertEquals("the second pour is added", 900, fill(stack, 0, 900, TYPES_DM, CAP_DM));
		assertEquals(1, MultiFluidStorage.typeCount(stack));
		assertEquals(1900, MultiFluidStorage.amountByName(stack, name(0)));
	}

	/** 单种容量夹紧：超量只收容量那么多，收满之后再灌返回 0。 */
	@Test
	public void oneTypeNeverHoldsMoreThanItsCapacity()
	{
		ItemStack stack = stack();

		assertEquals(CAP_DM, fill(stack, 0, CAP_DM + 500, TYPES_DM, CAP_DM));
		assertEquals(CAP_DM, MultiFluidStorage.amountByName(stack, name(0)));
		assertEquals("a full type accepts nothing more", 0, fill(stack, 0, 1000, TYPES_DM, CAP_DM));
		assertEquals(CAP_DM, MultiFluidStorage.amountByName(stack, name(0)));

		// 红物质那一档同样夹紧，只是数字大一个量级。
		ItemStack red = stack();
		assertEquals(CAP_RM, fill(red, 1, CAP_RM + 1, TYPES_RM, CAP_RM));
		assertEquals(0, fill(red, 1, 1, TYPES_RM, CAP_RM));
	}

	/** 桶中宇宙那一档：1e9 + 1e9 的第二次灌装只有转 long 才拿得到正的余量 24_000_000。 */
	@Test
	public void theUniverseTierNeedsTheLongPath()
	{
		ItemStack stack = stack();

		assertEquals(1_000_000_000, fill(stack, 0, 1_000_000_000, TYPES_UNIVERSE, CAP_UNIVERSE));
		assertEquals("the remainder is positive, not an int overflow", 24_000_000,
			fill(stack, 0, 1_000_000_000, TYPES_UNIVERSE, CAP_UNIVERSE));
		assertEquals(CAP_UNIVERSE, MultiFluidStorage.amountByName(stack, name(0)));
		assertEquals(0, fill(stack, 0, 1_000_000_000, TYPES_UNIVERSE, CAP_UNIVERSE));
		assertEquals("the clamped amount is not negative", CAP_UNIVERSE,
			MultiFluidStorage.amountByName(stack, name(0)));
	}

	/** 模拟灌装（doFill=false）连 NBT 都不该建。 */
	@Test
	public void aSimulatedFillWritesNothing()
	{
		ItemStack stack = stack();

		assertEquals(1000, MultiFluidStorage.fillByName(stack, name(0), 1000, TYPES_DM, CAP_DM, false));
		assertNull("no tag was created", tag(stack));
		assertEquals(0, MultiFluidStorage.typeCount(stack));

		// 已有内容时也一样：只算不改。
		fill(stack, 0, 1000, TYPES_DM, CAP_DM);
		assertEquals(900, MultiFluidStorage.fillByName(stack, name(0), 900, TYPES_DM, CAP_DM, false));
		assertEquals(1000, MultiFluidStorage.amountByName(stack, name(0)));
	}

	/** drainSelected 只动选中那条；扣空时删条目。 */
	@Test
	public void drainSelectedDrainsTheSelectedEntryAndDropsItWhenEmpty()
	{
		ItemStack stack = stack();
		fill(stack, 0, 3000, TYPES_DM, CAP_DM);
		fill(stack, 1, 5000, TYPES_DM, CAP_DM);

		assertEquals(name(0), MultiFluidStorage.selectedName(stack));
		assertEquals(1000, MultiFluidStorage.drainSelectedAmount(stack, 1000, true));
		assertEquals(2000, MultiFluidStorage.amountByName(stack, name(0)));
		assertEquals("the other type is untouched", 5000, MultiFluidStorage.amountByName(stack, name(1)));

		assertEquals("a simulated drain reports but does not take", 2000,
			MultiFluidStorage.drainSelectedAmount(stack, 10_000, false));
		assertEquals(2000, MultiFluidStorage.amountByName(stack, name(0)));

		assertEquals(2000, MultiFluidStorage.drainSelectedAmount(stack, 10_000, true));
		assertEquals("the emptied entry is gone", 1, MultiFluidStorage.typeCount(stack));
		assertEquals(0, MultiFluidStorage.amountByName(stack, name(0)));

		assertEquals("the surviving type is the one that drains", name(1), MultiFluidStorage.selectedName(stack));
		assertEquals(5000, MultiFluidStorage.drainSelectedAmount(stack, 5000, true));
		assertEquals(0, MultiFluidStorage.typeCount(stack));
	}

	/** Selected 越界/为负都被夹回列表里；删条目后 Selected 被写回新的合法范围。 */
	@Test
	public void anOutOfRangeSelectionIsPulledBackIntoTheList()
	{
		ItemStack stack = stack();
		fill(stack, 0, 1000, TYPES_DM, CAP_DM);
		fill(stack, 1, 1000, TYPES_DM, CAP_DM);

		tag(stack).setInteger(MultiFluidStorage.TAG_SELECTED, 99);
		assertEquals("a stale index reads as the last entry", name(1), MultiFluidStorage.selectedName(stack));

		tag(stack).setInteger(MultiFluidStorage.TAG_SELECTED, -7);
		assertEquals("a negative index reads as the first entry", name(0), MultiFluidStorage.selectedName(stack));

		tag(stack).setInteger(MultiFluidStorage.TAG_SELECTED, 1);
		assertEquals(1000, MultiFluidStorage.drainSelectedAmount(stack, 1000, true));
		assertEquals(1, MultiFluidStorage.typeCount(stack));
		assertEquals("Selected is rewritten into the shrunken range", 0,
			tag(stack).getInteger(MultiFluidStorage.TAG_SELECTED));
	}

	/** cycleSelected 环绕，并且先夹紧再推（坏下标也能救回来）。 */
	@Test
	public void cycleSelectedWrapsAround()
	{
		ItemStack stack = stack();

		for (int i = 0; i < 3; i++)
			fill(stack, i, 1000, TYPES_DM, CAP_DM);

		assertEquals(name(0), MultiFluidStorage.selectedName(stack));

		MultiFluidStorage.cycleSelected(stack);
		assertEquals(name(1), MultiFluidStorage.selectedName(stack));

		MultiFluidStorage.cycleSelected(stack);
		assertEquals(name(2), MultiFluidStorage.selectedName(stack));

		MultiFluidStorage.cycleSelected(stack);
		assertEquals("the cycle wraps back to the first entry", name(0), MultiFluidStorage.selectedName(stack));

		tag(stack).setInteger(MultiFluidStorage.TAG_SELECTED, 99);
		MultiFluidStorage.cycleSelected(stack);
		assertEquals("a stale index is clamped before stepping", name(0), MultiFluidStorage.selectedName(stack));
	}

	/** drainFluid 按流体精确扣，不要求它是选中项；量不足返回 false 且一点不扣。 */
	@Test
	public void drainFluidTakesExactlyTheNamedFluidAndRefusesWhenShort()
	{
		ItemStack stack = stack();
		fill(stack, 0, 3000, TYPES_DM, CAP_DM);
		fill(stack, 1, 5000, TYPES_DM, CAP_DM);

		assertTrue("an unselected type can still be drained",
			MultiFluidStorage.drainFluid(stack, fluid(1), 2000, true));
		assertEquals(3000, MultiFluidStorage.amountOf(stack, fluid(1)));
		assertEquals("the other type is untouched", 3000, MultiFluidStorage.amountOf(stack, fluid(0)));

		assertFalse("too much is refused", MultiFluidStorage.drainFluid(stack, fluid(1), 3001, true));
		assertEquals("and nothing was taken", 3000, MultiFluidStorage.amountOf(stack, fluid(1)));

		assertFalse("an absent fluid is refused", MultiFluidStorage.drainFluid(stack, fluid(2), 1, true));
		assertFalse("a simulation of too much is refused too",
			MultiFluidStorage.drainFluid(stack, fluid(1), 3001, false));

		assertTrue(MultiFluidStorage.drainFluid(stack, fluid(1), 3000, true));
		assertEquals("the emptied entry is removed", 1, MultiFluidStorage.typeCount(stack));
	}

	/** 空 stack：每个入口都答「没有」，且不抛。 */
	@Test
	public void anEmptyStackAnswersEmptyEverywhere()
	{
		ItemStack stack = stack();

		assertEquals(0, MultiFluidStorage.typeCount(stack));
		assertNull(MultiFluidStorage.selectedName(stack));
		assertEquals(0, MultiFluidStorage.selectedAmount(stack));
		assertNull(MultiFluidStorage.getSelected(stack));
		assertNull(MultiFluidStorage.drainSelected(stack, 1000, true));
		assertEquals(0, MultiFluidStorage.drainSelectedAmount(stack, 1000, true));
		assertEquals(0, MultiFluidStorage.amountOf(stack, fluid(0)));
		assertFalse(MultiFluidStorage.drainFluid(stack, fluid(0), 1, true));
		assertEquals("a null FluidStack is refused", 0,
			MultiFluidStorage.fill(stack, null, TYPES_DM, CAP_DM, true));

		MultiFluidStorage.cycleSelected(stack);
		assertEquals(0, MultiFluidStorage.typeCount(stack));
		assertNull(MultiFluidStorage.getSelected(stack));
	}
}
