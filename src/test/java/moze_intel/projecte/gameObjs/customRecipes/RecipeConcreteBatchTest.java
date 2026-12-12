package moze_intel.projecte.gameObjs.customRecipes;

import static org.junit.Assert.assertEquals;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import moze_intel.projecte.utils.MultiFluidStorage;

/**
 * Shift 批量结算的三个纯方法：{@code batchUnits(int…)} 的上限算术、{@code unitsFromBucket} 的读账、
 * {@code applyToBucket} 的记账。
 *
 * <p><b>为什么全走字符串与普通 ItemStack。</b>这三个方法只用 {@link MultiFluidStorage} 的按名 API，
 * 从不碰 {@code FluidRegistry}——本仓库的 JUnit JVM 造不出 {@code FluidStack}（见 {@code MultiFluidStorage} 类注释）。
 * 也不实例化 {@code FluidBucket}：子类构造器会走 {@code ItemPE()} → {@code ObjHandler.tab}，一读就是全量静态初始化；
 * 档位参数因此直接当参数传（4 / 640_000，与三个物品的构造器一致）。</p>
 */
public class RecipeConcreteBatchTest
{
	private static final int TYPES = 4;
	private static final int CAP = 640_000;
	private static final int COST = 1000;

	private static final String WATER = "pe_batch_water";
	private static final String CONCRETE = "pe_batch_concrete";
	private static final String LAVA = "pe_batch_lava";

	private static final Item ITEM = new Item();

	private static ItemStack bucket()
	{
		return new ItemStack(ITEM, 1);
	}

	private static ItemStack withFluids(String... namesAndAmounts)
	{
		ItemStack stack = bucket();

		for (int i = 0; i < namesAndAmounts.length; i += 2)
			MultiFluidStorage.fillByName(stack, namesAndAmounts[i], Integer.parseInt(namesAndAmounts[i + 1]), TYPES, CAP,
				true);

		return stack;
	}

	private static int units(int water, int concrete, int capacity, int typeCount, int maxTypes, int calcite,
		int stone, int quartz, int clay)
	{
		return RecipeConcreteFromWaterBucket.batchUnits(water, concrete, capacity, typeCount, maxTypes, calcite, stone,
			quartz, clay, COST);
	}

	/** 上限 1：水量。 */
	@Test
	public void waterIsTheCeiling()
	{
		assertEquals(2, units(2000, 0, CAP, 1, TYPES, 64, 64, 64, 64));
		assertEquals("999 mB of water is not a unit", 0, units(999, 0, CAP, 1, TYPES, 64, 64, 64, 64));
		assertEquals("water is not rounded up", 2, units(2999, 0, CAP, 1, TYPES, 64, 64, 64, 64));
	}

	/** 上限 2：混凝土剩余空间（已有混凝土 → 每种容量 − 已装）。 */
	@Test
	public void concreteSpaceIsTheCeiling()
	{
		// 容量 10_000、已装 8_000 → 只剩 2_000 → 2 个单位，水量再多也没用。
		assertEquals(2, units(999_999, 8000, 10_000, TYPES, TYPES, 64, 64, 64, 64));
		// 只剩 999 mB 空间 → 一个单位都不行。
		assertEquals(0, units(999_999, 9901, 10_000, TYPES, TYPES, 64, 64, 64, 64));
	}

	/** 上限 3：方解石除以 2 向下取整。 */
	@Test
	public void calciteIsHalvedAndFloored()
	{
		assertEquals(2, units(999_999, 0, CAP, 1, TYPES, 5, 64, 64, 64));
		assertEquals(1, units(999_999, 0, CAP, 1, TYPES, 3, 64, 64, 64));
		assertEquals("a single calcite cannot make a unit", 0, units(999_999, 0, CAP, 1, TYPES, 1, 64, 64, 64));
	}

	/** 上限 4：石头 / 石英矿砂 / 粘土各一（按件数，不按槽数）。 */
	@Test
	public void eachSingleItemIngredientIsACeiling()
	{
		assertEquals(3, units(999_999, 0, CAP, 1, TYPES, 64, 3, 64, 64));
		assertEquals(4, units(999_999, 0, CAP, 1, TYPES, 64, 64, 4, 64));
		assertEquals(5, units(999_999, 0, CAP, 1, TYPES, 64, 64, 64, 5));
	}

	/** 任一为 0（或为负）→ 0。 */
	@Test
	public void anyEmptyIngredientMeansZeroUnits()
	{
		assertEquals(0, units(0, 0, CAP, 1, TYPES, 64, 64, 64, 64));
		assertEquals(0, units(999_999, 0, CAP, 1, TYPES, 0, 64, 64, 64));
		assertEquals(0, units(999_999, 0, CAP, 1, TYPES, 64, 0, 64, 64));
		assertEquals(0, units(999_999, 0, CAP, 1, TYPES, 64, 64, 0, 64));
		assertEquals(0, units(999_999, 0, CAP, 1, TYPES, 64, 64, 64, 0));
		assertEquals("negative input cannot become units", 0, units(999_999, 0, CAP, 1, TYPES, -2, -1, -1, -1));
		assertEquals("a non-positive cost is never a unit", 0,
			RecipeConcreteFromWaterBucket.batchUnits(999_999, 0, CAP, 1, TYPES, 64, 64, 64, 1, 0));
	}

	/** 上限 5：种类位满了又没有混凝土 → 空间为 0；已有混凝土则按余量继续。 */
	@Test
	public void aFullTypeListWithoutConcreteHasNoSpace()
	{
		assertEquals("4 of 4 type slots taken, no concrete", 0, units(999_999, 0, CAP, TYPES, TYPES, 64, 64, 64, 64));
		// 已有混凝土 → 那一条还能长：空间 640_000−5_000 足够，这里的天花板换成方解石 64/2 = 32。
		assertEquals("with concrete present the entry can still grow", 32,
			units(999_999, 5000, CAP, TYPES, TYPES, 64, 64, 64, 64));
	}

	/** 读账：unitsFromBucket 与 batchUnits(int…) 必须同口径。 */
	@Test
	public void unitsFromBucketReadsTheLedger()
	{
		ItemStack stack = withFluids(WATER, "3000", LAVA, "1000");

		assertEquals(3, RecipeConcreteFromWaterBucket.unitsFromBucket(stack, TYPES, CAP, WATER, CONCRETE, 8, 9, 9, 9,
			COST));
		assertEquals("water is the ceiling here", 3,
			RecipeConcreteFromWaterBucket.unitsFromBucket(stack, TYPES, CAP, WATER, CONCRETE, 64, 64, 64, 64, COST));
		assertEquals("one short of water", 2,
			RecipeConcreteFromWaterBucket.unitsFromBucket(stack, TYPES, CAP, WATER, CONCRETE, 64, 2, 64, 64, COST));
		assertEquals("an empty stack has no water", 0,
			RecipeConcreteFromWaterBucket.unitsFromBucket(bucket(), TYPES, CAP, WATER, CONCRETE, 64, 64, 64, 64, COST));
		assertEquals("null is refused", 0,
			RecipeConcreteFromWaterBucket.unitsFromBucket(null, TYPES, CAP, WATER, CONCRETE, 64, 64, 64, 64, COST));

		// 种类位满 + 没有混凝土 → 读账也必须答 0（与 batchUnits 的 concreteSpace 口径一致）。
		ItemStack full = withFluids(WATER, "5000", LAVA, "1000", "pe_batch_x", "1000", "pe_batch_y", "1000");

		assertEquals(TYPES, MultiFluidStorage.typeCount(full));
		assertEquals(0, RecipeConcreteFromWaterBucket.unitsFromBucket(full, TYPES, CAP, WATER, CONCRETE, 64, 64, 64, 64,
			COST));
	}

	/** 记账：units=3 → 水 −3000、混凝土 +3000，其它流体与 Selected 不动。 */
	@Test
	public void applyToBucketMovesThreeUnits()
	{
		ItemStack stack = withFluids(WATER, "5000", LAVA, "3000");
		stack.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, 1);

		RecipeConcreteFromWaterBucket.applyToBucket(stack, TYPES, CAP, WATER, CONCRETE, 3, COST);

		assertEquals("5000 - 3000", 2000, MultiFluidStorage.amountByName(stack, WATER));
		assertEquals("0 + 3000", 3000, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertEquals("the other fluid is untouched", 3000, MultiFluidStorage.amountByName(stack, LAVA));
		assertEquals("a new type was appended", 3, MultiFluidStorage.typeCount(stack));
		assertEquals("the selection still points at lava", LAVA, MultiFluidStorage.selectedName(stack));
	}

	/** units=0 与「水不够」都是一字节不动。 */
	@Test
	public void applyToBucketChangesNothingWhenItCannotPay()
	{
		ItemStack stack = withFluids(WATER, "1500", LAVA, "3000");
		stack.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, 1);

		RecipeConcreteFromWaterBucket.applyToBucket(stack, TYPES, CAP, WATER, CONCRETE, 0, COST);

		assertEquals("units=0 changes nothing", 1500, MultiFluidStorage.amountByName(stack, WATER));
		assertEquals(0, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertEquals(2, MultiFluidStorage.typeCount(stack));

		// 1500 mB 水只够 1 个单位：要 3 个就必须整笔失败、一滴不扣。
		RecipeConcreteFromWaterBucket.applyToBucket(stack, TYPES, CAP, WATER, CONCRETE, 3, COST);

		assertEquals("insufficient water drains nothing", 1500, MultiFluidStorage.amountByName(stack, WATER));
		assertEquals("and no concrete appears", 0, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertEquals(2, MultiFluidStorage.typeCount(stack));
		assertEquals(LAVA, MultiFluidStorage.selectedName(stack));
	}

	/** 水刚好够：水那一条被删掉，混凝土接手（Selected 按名字仍然指向原来的流体）。 */
	@Test
	public void applyToBucketDropsAnEmptiedWaterEntry()
	{
		ItemStack stack = withFluids(WATER, "3000", LAVA, "3000");
		stack.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, 1);

		RecipeConcreteFromWaterBucket.applyToBucket(stack, TYPES, CAP, WATER, CONCRETE, 3, COST);

		assertEquals("the water entry is gone", 0, MultiFluidStorage.amountByName(stack, WATER));
		assertEquals(3000, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertEquals(2, MultiFluidStorage.typeCount(stack));
		assertEquals("still pointing at lava", LAVA, MultiFluidStorage.selectedName(stack));
	}
}
