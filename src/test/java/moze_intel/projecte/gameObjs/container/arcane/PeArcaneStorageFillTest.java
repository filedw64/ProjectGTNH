package moze_intel.projecte.gameObjs.container.arcane;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 存储区一键填充的四条纯算术：背包取几件（{@code takeFrom}）、还缺几件（{@code missingOf}）、欠多少 EMC
 * （{@code costOf}）、流体折算几件单元物品（{@code cellCountFor}）。
 *
 * <p>抽出来测的理由是这四条坏掉都不报错，只会「填得不对」：取多一件就多扣玩家的料，缺额算少一件就少收 EMC，
 * 流体向上取整退化成截断则会填进不够量的单元物品让配方匹配不上。这里只用普通 {@code int[]} / {@code long}
 * 断言，不构造 {@code EntityPlayer} / {@code ItemStack} / GT 类型，也不加载 {@code ArcaneTransmutationContainer}
 * （它在裸 JVM 里的静态初始化会抛 {@code ClassCastException}，见 {@code #CONTAINER-17}）。
 *
 * <p>已知边界：真正的扣件（{@code InventoryPlayer.decrStackSize}）与流体单元物品的身份只有实机才能验，
 * 这里钉的是「该扣几件」这个数字本身。
 */
public class PeArcaneStorageFillTest {

	// ---------- takeFrom：背包优先时每个槽各扣几件 ----------

	@Test
	public void takeFromSingleSlotWhenOneStackIsEnough() {
		assertArrayEquals(new int[] {5, 0, 0}, PeArcaneStorageFill.takeFrom(new int[] {10, 3, 1}, 5));
	}

	@Test
	public void takeFromSpreadsAcrossSlotsInOrder() {
		assertArrayEquals(new int[] {2, 4, 0, 0}, PeArcaneStorageFill.takeFrom(new int[] {2, 4, 9, 9}, 6));
	}

	/** 背包不够就只取到能取的上限，缺额交给 EMC —— 绝不能凭空多取。 */
	@Test
	public void takeFromNeverExceedsWhatIsAvailable() {
		int[] take = PeArcaneStorageFill.takeFrom(new int[] {1, 2, 0}, 10);
		assertArrayEquals(new int[] {1, 2, 0}, take);
		assertEquals(3, sum(take));
	}

	@Test
	public void takeFromExactTotalLeavesNothingBehind() {
		int[] take = PeArcaneStorageFill.takeFrom(new int[] {3, 4}, 7);
		assertArrayEquals(new int[] {3, 4}, take);
		assertEquals(7, sum(take));
	}

	@Test
	public void takeFromZeroRequiredTakesNothing() {
		assertArrayEquals(new int[] {0, 0}, PeArcaneStorageFill.takeFrom(new int[] {8, 8}, 0));
	}

	@Test
	public void takeFromNullAvailabilityIsAnEmptyTake() {
		assertEquals(0, PeArcaneStorageFill.takeFrom(null, 5).length);
	}

	/** 空槽不参与取料；可用量为负（读坏的镜像）按 0 处理，不能反过来变成余额。 */
	@Test
	public void takeFromSkipsEmptyAndNegativeSlots() {
		assertArrayEquals(new int[] {0, 0, 4}, PeArcaneStorageFill.takeFrom(new int[] {0, -3, 4}, 4));
	}

	/** 纯函数：不能改动调用方传进来的可用量数组，否则同一份计划会被算两遍扣两遍。 */
	@Test
	public void takeFromDoesNotMutateInput() {
		int[] available = {2, 3};
		PeArcaneStorageFill.takeFrom(available, 4);
		assertArrayEquals(new int[] {2, 3}, available);
	}

	// ---------- missingOf：取完之后还欠几件 ----------

	@Test
	public void missingOfIsZeroWhenInventoryCoversEverything() {
		assertEquals(0, PeArcaneStorageFill.missingOf(5, new int[] {2, 3}));
	}

	@Test
	public void missingOfIsTheGapWhenInventoryIsShort() {
		assertEquals(7, PeArcaneStorageFill.missingOf(10, new int[] {1, 2}));
	}

	@Test
	public void missingOfIsEverythingWhenInventoryIsEmpty() {
		assertEquals(4, PeArcaneStorageFill.missingOf(4, new int[] {0, 0}));
	}

	@Test
	public void missingOfNullTakeIsTheWholeRequirement() {
		assertEquals(4, PeArcaneStorageFill.missingOf(4, null));
	}

	@Test
	public void missingOfNeverGoesNegativeOnOverTake() {
		assertEquals(0, PeArcaneStorageFill.missingOf(2, new int[] {5}));
	}

	// ---------- costOf：只对背包补不上的差额收 EMC ----------

	@Test
	public void costOfIsZeroWhenNothingIsOwed() {
		assertEquals(0.0, PeArcaneStorageFill.costOf(960.97, 0), 0.0);
	}

	@Test
	public void costOfChargesOnlyTheMissingPart() {
		// 熔融玻璃单元实测 513：背包给了 3 件、欠 2 件 → 只收 2 件的钱
		assertEquals(1026.0, PeArcaneStorageFill.costOf(513.0, 2), 1e-9);
	}

	/** 没有 EMC 价值的候选不该被算成「免费补足」，否则整份计划会变成白送。 */
	@Test
	public void costOfIsZeroForUnpricedCandidate() {
		assertEquals(0.0, PeArcaneStorageFill.costOf(0.0, 5), 0.0);
	}

	// ---------- 组合：AC3 ③④ 的两条口径 ----------

	/** 背包有料 → 先扣背包、不扣 EMC。 */
	@Test
	public void inventoryFirstChargesNoEmcWhenBackpackCoversTheSlot() {
		int[] take = PeArcaneStorageFill.takeFrom(new int[] {0, 6}, 4);
		int missing = PeArcaneStorageFill.missingOf(4, take);
		assertArrayEquals(new int[] {0, 4}, take);
		assertEquals(0, missing);
		assertEquals(0.0, PeArcaneStorageFill.costOf(513.0, missing), 0.0);
	}

	/** 背包不够 → 背包全扣 + 差额按 EMC 补。 */
	@Test
	public void inventoryShortfallIsPaidInEmc() {
		int[] take = PeArcaneStorageFill.takeFrom(new int[] {1, 1}, 5);
		int missing = PeArcaneStorageFill.missingOf(5, take);
		assertArrayEquals(new int[] {1, 1}, take);
		assertEquals(3, missing);
		assertEquals(1539.0, PeArcaneStorageFill.costOf(513.0, missing), 1e-9);
	}

	// ---------- cellCountFor：流体折算成流体单元物品的件数 ----------

	@Test
	public void cellCountForZeroOrNegativeIsNoCell() {
		assertEquals(0, PeArcaneStorageFill.cellCountFor(0));
		assertEquals(0, PeArcaneStorageFill.cellCountFor(-144));
	}

	/** 144mB 正好一单元：向上取整不能把整单元抬成两件。 */
	@Test
	public void cellCountForOneFullUnitIsExactlyOneCell() {
		assertEquals(1, PeArcaneStorageFill.cellCountFor(1));
		assertEquals(1, PeArcaneStorageFill.cellCountFor(144));
	}

	@Test
	public void cellCountForRoundsUp() {
		assertEquals(2, PeArcaneStorageFill.cellCountFor(145));
		assertEquals(2, PeArcaneStorageFill.cellCountFor(288));
		assertEquals(3, PeArcaneStorageFill.cellCountFor(289));
	}

	/** 气体一单元是 1000mB，统一按 144 折算：只会多给不会少给。 */
	@Test
	public void cellCountForGasUsesTheConservativeMoltenUnit() {
		assertEquals(7, PeArcaneStorageFill.cellCountFor(1000));
	}

	@Test
	public void cellCountForSaturatesInsteadOfOverflowing() {
		assertEquals(Integer.MAX_VALUE, PeArcaneStorageFill.cellCountFor(Long.MAX_VALUE));
	}

	private static int sum(int[] values) {
		int total = 0;
		for (int value : values) total += value;
		return total;
	}

	// ---------- 倍率 clamp：这是「输入框能填到多少」的产品上限，与「一组有多少件」无关 ----------

	@Test
	public void clampCraftMultiplierIsOneToTheProductCap() {
		assertEquals(1, PeArcaneStorageFill.clampCraftMultiplier(0));
		assertEquals(1, PeArcaneStorageFill.clampCraftMultiplier(-7));
		assertEquals(1, PeArcaneStorageFill.clampCraftMultiplier(1));
		assertEquals(PeArcaneStorageFill.CRAFT_MULTIPLIER_MAX, PeArcaneStorageFill.clampCraftMultiplier(PeArcaneStorageFill.CRAFT_MULTIPLIER_MAX));
		assertEquals(PeArcaneStorageFill.CRAFT_MULTIPLIER_MAX, PeArcaneStorageFill.clampCraftMultiplier(PeArcaneStorageFill.CRAFT_MULTIPLIER_MAX + 1));
		assertEquals(PeArcaneStorageFill.CRAFT_MULTIPLIER_MAX, PeArcaneStorageFill.clampCraftMultiplier(Integer.MAX_VALUE));
	}

	@Test
	public void clampTransferMultiplierIsOneToOneMillion() {
		assertEquals(1, PeArcaneStorageFill.clampTransferMultiplier(0));
		assertEquals(1, PeArcaneStorageFill.clampTransferMultiplier(-1));
		assertEquals(1000000, PeArcaneStorageFill.clampTransferMultiplier(1000000));
		assertEquals(1000000, PeArcaneStorageFill.clampTransferMultiplier(1000001));
		assertEquals(PeArcaneStorageFill.TRANSFER_MULTIPLIER_MAX, PeArcaneStorageFill.clampTransferMultiplier(Integer.MAX_VALUE));
	}

	// ---------- scaled：基数 × 倍率，再夹到「一格物理上放得下多少」 ----------

	@Test
	public void scaledWithMultiplierOneIsIdentity() {
		assertEquals(1, PeArcaneStorageFill.scaled(1, 1, 64));
		assertEquals(7, PeArcaneStorageFill.scaled(7, 1, 64));
		assertEquals(64, PeArcaneStorageFill.scaled(64, 1, 64));
	}

	/** 基数就是候选栈自己的 stackSize（工作台恒 1）；夹的是这一件自己的组上限，不是任何写死的常数。 */
	@Test
	public void scaledMultipliesThenClampsToTheStackLimit() {
		assertEquals(8, PeArcaneStorageFill.scaled(1, 8, 64));
		// 16 件的堆（鸡蛋一类）就是物理上限：倍率再大也只能落 16
		assertEquals(16, PeArcaneStorageFill.scaled(1, 64, 16));
		assertEquals(64, PeArcaneStorageFill.scaled(1, 64, 64));
	}

	/** InfiniStack 一类模组把一组抬到 1e9：倍率 64 必须原样落下去，不能被任何写死的常数截断。 */
	@Test
	public void scaledDoesNotTruncateAgainstAHugeStackLimit() {
		assertEquals(64, PeArcaneStorageFill.scaled(1, 64, 1_000_000_000));
		assertEquals(1_000_000_000, PeArcaneStorageFill.scaled(1_000_000_000, 64, 1_000_000_000));
	}

	@Test
	public void scaledIsZeroForNonPositiveAmount() {
		assertEquals(0, PeArcaneStorageFill.scaled(0, 64, 64));
		assertEquals(0, PeArcaneStorageFill.scaled(-3, 64, 64));
	}

	/** 乘积溢出 int 时按上限饱和，绝不绕回成一个小数（那等于少收钱又少给料）。 */
	@Test
	public void scaledSaturatesInsteadOfOverflowing() {
		assertEquals(64, PeArcaneStorageFill.scaled(Integer.MAX_VALUE, 64, 64));
		assertEquals(Integer.MAX_VALUE, PeArcaneStorageFill.scaled(Integer.MAX_VALUE, 1000000, Integer.MAX_VALUE));
	}

	@Test
	public void scaledTreatsNonPositiveMultiplierAsOne() {
		assertEquals(3, PeArcaneStorageFill.scaled(3, 0, 64));
		assertEquals(3, PeArcaneStorageFill.scaled(3, -5, 64));
	}

	// ---------- cellCountFor 的倍率版：ceil(mB × 倍率 / 144) ----------

	@Test
	public void cellCountForMultiplierOneIsTheOldArithmetic() {
		assertEquals(1, PeArcaneStorageFill.cellCountFor(144, 1));
		assertEquals(2, PeArcaneStorageFill.cellCountFor(145, 1));
		assertEquals(2, PeArcaneStorageFill.cellCountFor(288, 1));
	}

	/** 先乘再向上取整：144×2 = 288 正好两单元，145×2 = 290 → 三单元。 */
	@Test
	public void cellCountForMultipliesBeforeRoundingUp() {
		assertEquals(2, PeArcaneStorageFill.cellCountFor(144, 2));
		assertEquals(3, PeArcaneStorageFill.cellCountFor(145, 2));
		assertEquals(4, PeArcaneStorageFill.cellCountFor(288, 2));
	}

	@Test
	public void cellCountForScalesIntoTheMillionsWithoutOverflow() {
		assertEquals(1000000, PeArcaneStorageFill.cellCountFor(144, 1000000));
		assertEquals(Integer.MAX_VALUE, PeArcaneStorageFill.cellCountFor(Long.MAX_VALUE, 1000000));
	}
}
