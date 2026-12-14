package moze_intel.projecte.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * 转化桌输出槽 Shift+LMB「取一组」的两个数字闸门：{@link ItemHelper#getSpaceFor(ItemStack[], ItemStack)} 的容量累加，
 * 与 {@link EMCHelper#getAffordableCount} 的可买件数。
 *
 * <p><b>为什么这两个要单独钉住。</b>本包装了 InfiniStack：`Max stack size`=1e9（本机实测
 * `config/infinistack.cfg`），36 格背包的真实容量是 3.6e10。旧的 `getSpaceFor` 用 `int` 累加，
 * 7 个空格就翻成 -1589934592，调用方把它当「装不下」→ Shift+LMB 一件都拿不出来。溢出只跟**空格数**有关，
 * 所以症状是「时好时坏」，靠手感永远查不到。</p>
 *
 * <p>这里不实例化任何 Minecraft 注册表相关对象：`new Item()` 只在多流体桶的单测里已被证明可在裸 JUnit 里构造
 * （见 {@code MultiFluidStorageTest} 的类注释）。InfiniStack 的 1e9 用 `setMaxStackSize` 直接模拟。</p>
 */
public class TransmutationShiftClickCountTest
{
	/** InfiniStack 下的实测组上限（`config/infinistack.cfg` 的 `Max stack size`）。 */
	private static final int INFINISTACK_MAX = 1_000_000_000;

	/** InfiniStack 的 `Transmutation table limit`（本机实测 32768，默认 64）。 */
	private static final int TRANSMUTATION_LIMIT = 32_768;

	/** 一个可堆叠到 InfiniStack 上限的物品。 */
	private static Item hugeStackable()
	{
		return new Item().setMaxStackSize(INFINISTACK_MAX);
	}

	/** 一个原版 64 上限的物品，用来验证修复前后行为不变。 */
	private static Item vanillaStackable()
	{
		return new Item().setMaxStackSize(64);
	}

	private static ItemStack sample(Item item)
	{
		return new ItemStack(item, 1);
	}

	/** 另一件互不相干的物品，用来「占满」格子。 */
	private static ItemStack filler()
	{
		return new ItemStack(new Item().setMaxStackSize(64), 1);
	}

	/**
	 * 造一个 36 格背包：最后 {@code emptySlots} 格为空，前面的格子被互不相同的物品占满
	 * （既不同物、也不可合并，所以它们对 {@code getSpaceFor} 的贡献为 0）。
	 */
	private static ItemStack[] inventory(int emptySlots)
	{
		ItemStack[] inv = new ItemStack[36];
		for (int i = 0; i < 36 - emptySlots; i++)
			inv[i] = filler();
		return inv;
	}

	// ---------------------------------------------------------------- getSpaceFor

	/**
	 * InfiniStack 下 36 格全空的真实容量是 3.6e10，超出 `int`：出口必须是夹住的上限，
	 * 既不能是回绕后的 1640261632（旧行为），更不能是负数。
	 */
	@Test
	public void spaceForFullInventoryWithInfiniStackIsClampedNotWrapped()
	{
		ItemStack[] inv = new ItemStack[36];
		assertEquals(Integer.MAX_VALUE, ItemHelper.getSpaceFor(inv, sample(hugeStackable())));
	}

	/**
	 * 旧实现里 3、4、7、8、11、12、16、17、20… 个空格都会溢出成负数，调用方据此判定「没空间」。
	 * 这一组就是被实测复现的空格数，必须全部为正。
	 */
	@Test
	public void spaceForNeverGoesNegativeUnderInfiniStack()
	{
		Item item = hugeStackable();
		for (int empty = 0; empty <= 36; empty++)
		{
			ItemStack[] inv = inventory(empty);
			int space = ItemHelper.getSpaceFor(inv, sample(item));
			assertTrue("empty=" + empty + " 时容量为负：" + space, space >= 0);
		}
	}

	/** 7 个空格（旧实现返回 -1589934592）与 8 个空格（旧实现返回 -589934592）是两种典型溢出形状。 */
	@Test
	public void spaceForSevenOrEightEmptySlotsIsPositive()
	{
		Item item = hugeStackable();
		assertEquals(Integer.MAX_VALUE, ItemHelper.getSpaceFor(inventory(7), sample(item)));
		assertEquals(Integer.MAX_VALUE, ItemHelper.getSpaceFor(inventory(8), sample(item)));
	}

	/** 原版 64 上限的物品：容量本来就小于 int 上限，修复必须不改它的数。 */
	@Test
	public void spaceForVanillaStackSizeIsUnchanged()
	{
		Item item = vanillaStackable();
		assertEquals(36 * 64, ItemHelper.getSpaceFor(new ItemStack[36], sample(item)));
		assertEquals(7 * 64, ItemHelper.getSpaceFor(inventory(7), sample(item)));
	}

	/** 同物品的半满堆叠贡献剩余量；InfiniStack 下这个剩余量本身就接近 1e9，同样会溢出。 */
	@Test
	public void spaceForMatchingPartialStacksIsClamped()
	{
		Item item = hugeStackable();
		ItemStack[] inv = new ItemStack[36];
		for (int i = 0; i < 36; i++)
			inv[i] = new ItemStack(item, 30);
		assertEquals(Integer.MAX_VALUE, ItemHelper.getSpaceFor(inv, sample(item)));
	}

	/** 背包真的满了（没有空格、也没有同物品的半满堆叠）时必须是 0，不能因为夹紧变成"有空间"。 */
	@Test
	public void spaceForFullInventoryOfOtherItemsIsZero()
	{
		ItemStack[] inv = new ItemStack[36];
		for (int i = 0; i < 36; i++)
			inv[i] = filler();
		assertEquals(0, ItemHelper.getSpaceFor(inv, sample(hugeStackable())));
	}

	// ---------------------------------------------------------------- getAffordableCount

	/** 钱够时按组上限取，绝不按 EMC 全部额度取（旧式 `min(maxStack, emc/unit)` 在 unit 为 0 时会饱和到 int 上限）。 */
	@Test
	public void affordableCountIsCappedByGroupSizeNotByEmc()
	{
		assertEquals(TRANSMUTATION_LIMIT, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e15, 1.0));
		assertEquals(64, EMCHelper.getAffordableCount(64, 1e15, 2048.0));
	}

	/** 钱不够一组时按能付得起的件数取。 */
	@Test
	public void affordableCountFollowsEmcWhenShort()
	{
		assertEquals(100, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 100.0, 1.0));
		assertEquals(33, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 100.0, 3.0));
	}

	/** 一件都付不起：0，而不是 1（注释里那句"确保至少能提取1个"不能真的给 1）。 */
	@Test
	public void affordableCountIsZeroWhenEmcCannotPayOne()
	{
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 0.0, 1.0));
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 0.5, 1.0));
	}

	/**
	 * 免费物品（单件价值 0，含 {@code getEmcValue} 兜底成 0 的未知物品）：旧写法 {@code 0/0 = NaN} →
	 * {@code (int) NaN = 0}，一件也拿不出来；EMC 非 0 时又是 {@code x/0 = Inf} 被饱和。修复后两种都取满组。
	 */
	@Test
	public void affordableCountForFreeItemsIsTheGroupSize()
	{
		assertEquals(TRANSMUTATION_LIMIT, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 0.0, 0.0));
		assertEquals(TRANSMUTATION_LIMIT, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e9, 0.0));
	}

	/** 定价不可用（NaN / Infinity / 负）时不许拿：不能落进"免费物品"那一支，否则等于凭空造物品。 */
	@Test
	public void affordableCountRefusesUnpricedItems()
	{
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e9, Double.NaN));
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e9, Double.POSITIVE_INFINITY));
		// 负价：调用方按 unitEmc * moved 扣费，负价会让 EMC 反而上涨，所以必须拒绝而不是当免费处理
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e9, -1.0));
	}

	/** EMC 快照本身是坏值（NaN / 无穷）时拿不出，且不得抛异常。 */
	@Test
	public void affordableCountRefusesBadEmcSnapshot()
	{
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, Double.NaN, 1.0));
		assertEquals(0, EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, Double.NEGATIVE_INFINITY, 1.0));
	}

	/** 组上限本身是 0 / 负数（坏物品）时返回 0，而不是负数或被后续 min 带偏。 */
	@Test
	public void affordableCountWithBrokenGroupSizeIsZero()
	{
		assertEquals(0, EMCHelper.getAffordableCount(0, 1e9, 1.0));
		assertEquals(0, EMCHelper.getAffordableCount(-64, 1e9, 1.0));
	}

	/**
	 * 端到端算式（与 {@code TransmutationContainer.transferStackInSlot} 的输出槽分支同序）：
	 * 取 min(可买件数, 背包容量) 后必须 ≥ 1。修复前 emptySlots=7 时容量为负，算式得 0 ⇒ Shift+LMB 假死。
	 */
	@Test
	public void shiftClickCountIsPositiveForTheShapesThatUsedToFail()
	{
		Item item = hugeStackable();
		ItemStack template = sample(item);
		for (int empty = 1; empty <= 36; empty++)
		{
			int count = EMCHelper.getAffordableCount(TRANSMUTATION_LIMIT, 1e15, 1.0);
			count = Math.min(count, ItemHelper.getSpaceFor(inventory(empty), template));
			assertTrue("empty=" + empty + " 时取组件数为 " + count, count > 0);
			assertEquals(TRANSMUTATION_LIMIT, count);
		}
	}
}
