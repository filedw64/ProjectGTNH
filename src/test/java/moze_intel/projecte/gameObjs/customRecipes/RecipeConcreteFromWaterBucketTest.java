package moze_intel.projecte.gameObjs.customRecipes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import moze_intel.projecte.utils.MultiFluidStorage;

/**
 * 「水换混凝土」那条配方的两个纯静态方法：前置条件的两条分支与转形的加减。
 *
 * <p><b>为什么不实例化 {@code FluidBucket}。</b>子类的构造器会走 {@code ItemPE()} → {@code ObjHandler.tab}，
 * 一读就把整个 {@code ObjHandler} 的静态初始化拖起来；这里只喂一个光秃秃的 {@code ItemStack}，
 * 三档的上限与每种容量当参数传（4×640_000 与三个物品构造器逐字一致）。</p>
 *
 * <p><b>为什么名字是自造的字符串。</b>这两个方法只走 {@link MultiFluidStorage} 的按名 API，
 * 从不碰 {@code FluidRegistry}——本仓库的 JUnit JVM 造不出 {@code FluidStack}（见 {@code MultiFluidStorage} 类注释），
 * 一旦碰了注册表，这个文件就只能全红或全跳过，等于什么都没验。</p>
 */
public class RecipeConcreteFromWaterBucketTest
{
	private static final int TYPES = 4;
	private static final int CAP = 640_000;

	private static final String WATER = "pe_test_water";
	private static final String CONCRETE = "pe_test_concrete";
	private static final String LAVA = "pe_test_lava";
	private static final String MILK = "pe_test_milk";

	private static final Item ITEM = new Item();

	private static ItemStack bucket()
	{
		return new ItemStack(ITEM, 1);
	}

	private static ItemStack filled(String... namesAndAmounts)
	{
		ItemStack stack = bucket();

		for (int i = 0; i < namesAndAmounts.length; i += 2)
			MultiFluidStorage.fillByName(stack, namesAndAmounts[i], Integer.parseInt(namesAndAmounts[i + 1]), TYPES, CAP, true);

		return stack;
	}

	private static boolean canTake(ItemStack stack)
	{
		return RecipeConcreteFromWaterBucket.canTakeConcrete(stack, TYPES, CAP, WATER, CONCRETE,
			RecipeConcreteFromWaterBucket.COST);
	}

	/** 分支 1：水不足 1,000 mB —— 空桶与 999 mB 都不行。 */
	@Test
	public void waterBelowTheCostIsRefused()
	{
		assertFalse("an empty bucket has no water", canTake(bucket()));
		assertFalse("999 mB is one short", canTake(filled(WATER, "999")));
		assertTrue("1000 mB is exactly enough", canTake(filled(WATER, "1000")));
	}

	/** 分支 2：水够、还有空闲种类位 —— 可以。 */
	@Test
	public void aFreeTypeSlotIsEnough()
	{
		assertTrue("water only, 1 of 4 types used", canTake(filled(WATER, "1000")));
		assertTrue("water + 2 others, 3 of 4 types used", canTake(filled(WATER, "1000", LAVA, "4000", MILK, "1000")));
	}

	/** 分支 3：水够、种类位满了且还没有混凝土 —— 不行（不能挤掉别的流体）。 */
	@Test
	public void aFullTypeListWithoutConcreteIsRefused()
	{
		ItemStack stack = filled(WATER, "1000", LAVA, "1000", MILK, "1000", "pe_test_other", "1000");

		assertEquals("all 4 type slots are taken", TYPES, MultiFluidStorage.typeCount(stack));
		assertEquals("and none of them is concrete", 0, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertFalse(canTake(stack));
	}

	/** 分支 4：种类位满了但已有混凝土、且装得下 1,000 mB —— 可以。 */
	@Test
	public void aFullTypeListWithRoomForMoreConcreteIsAllowed()
	{
		ItemStack stack = filled(WATER, "5000", CONCRETE, "1000", LAVA, "1000", MILK, "1000");

		assertEquals(TYPES, MultiFluidStorage.typeCount(stack));
		assertTrue("concrete can grow inside its own entry", canTake(stack));
	}

	/** 分支 5：已有混凝土但该种余量不足 1,000 mB —— 不行。 */
	@Test
	public void concreteWithoutRoomIsRefused()
	{
		ItemStack stack = filled(WATER, "5000", CONCRETE, String.valueOf(CAP - 500), LAVA, "1000", MILK, "1000");

		assertEquals(CAP - 500, MultiFluidStorage.amountByName(stack, CONCRETE));
		assertFalse("500 mB of room is not 1000", canTake(stack));

		// 刚好贴着容量上限（CAP - 1000）时仍然可以，多 1 mB 就不行 —— 边界是 <=。
		assertTrue(canTake(filled(WATER, "5000", CONCRETE, String.valueOf(CAP - 1000), LAVA, "1000", MILK, "1000")));
		assertFalse(canTake(filled(WATER, "5000", CONCRETE, String.valueOf(CAP - 999), LAVA, "1000", MILK, "1000")));
	}

	/** 转形：水 −1,000、混凝土 +1,000，其它流体与 Selected 原样保留，原 stack 不动。 */
	@Test
	public void withConcreteSwapsWaterForConcrete()
	{
		ItemStack source = filled(WATER, "2000", LAVA, "3000");
		source.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, 1);

		ItemStack result = RecipeConcreteFromWaterBucket.withConcrete(source, TYPES, CAP, WATER, CONCRETE,
			RecipeConcreteFromWaterBucket.COST);

		assertNotNull(result);
		assertEquals("1000 mB of water left", 1000, MultiFluidStorage.amountByName(result, WATER));
		assertEquals("1000 mB of concrete added", 1000, MultiFluidStorage.amountByName(result, CONCRETE));
		assertEquals("the third fluid is untouched", 3000, MultiFluidStorage.amountByName(result, LAVA));
		assertEquals("a new type was appended", 3, MultiFluidStorage.typeCount(result));
		assertEquals("the selection still points at lava", LAVA, MultiFluidStorage.selectedName(result));

		assertEquals("the source keeps all of its water", 2000, MultiFluidStorage.amountByName(source, WATER));
		assertEquals("the source gained no concrete", 0, MultiFluidStorage.amountByName(source, CONCRETE));
		assertEquals("the source keeps its 2 types", 2, MultiFluidStorage.typeCount(source));
	}

	/** 水刚好 1,000：那一条被删掉，剩下的流体仍是选中项（下标被迫夹紧，按名字看没变）。 */
	@Test
	public void drainingTheLastWaterDropsTheEntryAndKeepsASelection()
	{
		ItemStack source = filled(WATER, "1000", LAVA, "3000");
		source.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, 1);

		ItemStack result = RecipeConcreteFromWaterBucket.withConcrete(source, TYPES, CAP, WATER, CONCRETE,
			RecipeConcreteFromWaterBucket.COST);

		assertNotNull(result);
		assertEquals("the water entry is gone", 0, MultiFluidStorage.amountByName(result, WATER));
		assertEquals(2, MultiFluidStorage.typeCount(result));
		assertEquals("still pointing at lava", LAVA, MultiFluidStorage.selectedName(result));
		assertEquals(1000, MultiFluidStorage.amountByName(result, CONCRETE));
	}

	/** 没有水：返回 null，且两次调用都不改原 stack（无副作用、幂等）。 */
	@Test
	public void withConcreteRefusesWithoutWaterAndTouchesNothing()
	{
		ItemStack source = filled(LAVA, "3000");

		assertNull(RecipeConcreteFromWaterBucket.withConcrete(source, TYPES, CAP, WATER, CONCRETE,
			RecipeConcreteFromWaterBucket.COST));
		assertNull("the second call refuses the same way", RecipeConcreteFromWaterBucket.withConcrete(source, TYPES,
			CAP, WATER, CONCRETE, RecipeConcreteFromWaterBucket.COST));

		assertEquals("nothing was drained", 3000, MultiFluidStorage.amountByName(source, LAVA));
		assertEquals("no concrete appeared", 0, MultiFluidStorage.amountByName(source, CONCRETE));
		assertEquals(1, MultiFluidStorage.typeCount(source));
	}

	/** 参数不合法一律拒绝：null 桶、null 名、非正 cost。 */
	@Test
	public void nonsenseArgumentsAreRefused()
	{
		ItemStack stack = filled(WATER, "2000");

		assertFalse(RecipeConcreteFromWaterBucket.canTakeConcrete(null, TYPES, CAP, WATER, CONCRETE, 1000));
		assertFalse(RecipeConcreteFromWaterBucket.canTakeConcrete(stack, TYPES, CAP, null, CONCRETE, 1000));
		assertFalse(RecipeConcreteFromWaterBucket.canTakeConcrete(stack, TYPES, CAP, WATER, null, 1000));
		assertFalse(RecipeConcreteFromWaterBucket.canTakeConcrete(stack, TYPES, CAP, WATER, CONCRETE, 0));
		assertNull(RecipeConcreteFromWaterBucket.withConcrete(null, TYPES, CAP, WATER, CONCRETE, 1000));
	}
}
