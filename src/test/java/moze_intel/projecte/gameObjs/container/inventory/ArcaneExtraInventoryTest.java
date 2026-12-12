package moze_intel.projecte.gameObjs.container.inventory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * 奥术转化桌存储区「多页」的全部纯算术：存档长度 ↔ 页数、格位 ↔ 页内位置、N 种要几页、
 * 压缩后某页落到哪，以及压缩的搬运本身。
 *
 * <p>为什么能测：这几条坏掉都不报错，只会「悄悄丢东西」——存档长度算错一页就截掉一整页物品，
 * 压缩映射写反会让前移变成覆盖，页数上限没夹紧会被一份大配方撑爆玩家数据。它们全部只吃 int / 数组，
 * 不构造 {@code EntityPlayer} / {@code ItemStack}，也不加载 {@code ArcaneTransmutationContainer}
 * （它在裸 JVM 里的静态初始化会抛 {@code ClassCastException}，见 {@code #CONTAINER-17}）。
 *
 * <p>已知边界：真正的「谁在什么时候调 compaction」只有实机（服务端 tick / 关界面）才验得到，
 * 这里钉的是搬运结果本身；界面观感与多人同步不在本文件的射程内。
 */
public class ArcaneExtraInventoryTest {

	// ---------- 旧存档兼容：长度 24 的数组就是「一页」 ----------

	@Test
	public void legacySaveLengthIsExactlyOnePage() {
		// 旧存档是定长 24（熔炼 4 + 存储 20）：读进来就是一页，格位一个不少
		assertEquals(1, ArcaneExtraInventory.pagesFromLength(24));
		assertEquals(24, ArcaneExtraInventory.slotsOfPages(1));
		assertEquals(24, ArcaneExtraInventory.TOTAL);
	}

	@Test
	public void missingSaveFallsBackToOnePage() {
		// 首次进服 / 空存档：null 与空数组都得按一页算，绝不能算出 0 页（那会让 20 个可见槽全指空）
		assertEquals(1, ArcaneExtraInventory.pagesFromLength(0));
		assertEquals(1, ArcaneExtraInventory.pagesFromLength(-1));
		assertEquals(1, ArcaneExtraInventory.pagesFromLength(ArcaneExtraInventory.MELT_COUNT));
	}

	@Test
	public void partialPageIsNotCounted() {
		// 只有整页才作数：多出来的半页格位读的时候当 null
		assertEquals(1, ArcaneExtraInventory.pagesFromLength(43));
		assertEquals(2, ArcaneExtraInventory.pagesFromLength(44));
		assertEquals(2, ArcaneExtraInventory.pagesFromLength(63));
		assertEquals(3, ArcaneExtraInventory.pagesFromLength(64));
	}

	@Test
	public void pageCountIsClampedToTheCap() {
		assertEquals(ArcaneExtraInventory.MAX_PAGES, ArcaneExtraInventory.pagesFromLength(ArcaneExtraInventory.slotsOfPages(ArcaneExtraInventory.MAX_PAGES)));
		// 超过上限的存档（被改过的或未来更宽的版本）按上限读，不崩也不无限开数组
		assertEquals(ArcaneExtraInventory.MAX_PAGES, ArcaneExtraInventory.pagesFromLength(4000));
		assertEquals(ArcaneExtraInventory.MAX_PAGES, ArcaneExtraInventory.clampPages(99));
		assertEquals(1, ArcaneExtraInventory.clampPages(0));
	}

	@Test
	public void capIsSixteenPagesOfTwentySlots() {
		assertEquals(16, ArcaneExtraInventory.MAX_PAGES);
		assertEquals(20, ArcaneExtraInventory.STORAGE_COUNT);
		assertEquals(ArcaneExtraInventory.MELT_COUNT + 16 * 20, ArcaneExtraInventory.slotsOfPages(16));
	}

	// ---------- 格位 ↔ 页 ----------

	@Test
	public void slotOfLaysPagesOutBackToBack() {
		// 第一页从槽位 4 起（熔炼段占 0..3），第二页紧接其后，索引不许重排
		assertEquals(4, ArcaneExtraInventory.slotOf(0, 0));
		assertEquals(23, ArcaneExtraInventory.slotOf(0, 19));
		assertEquals(24, ArcaneExtraInventory.slotOf(1, 0));
		assertEquals(49, ArcaneExtraInventory.slotOf(2, 5));
	}

	@Test
	public void pageOfIsTheInverseOfSlotOf() {
		for (int page = 0; page < 4; page++)
			for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++) {
				int index = page * ArcaneExtraInventory.STORAGE_COUNT + pos;
				assertEquals(page, ArcaneExtraInventory.pageOf(index));
				assertEquals(ArcaneExtraInventory.slotOf(page, pos), ArcaneExtraInventory.MELT_COUNT + index);
			}
	}

	@Test
	public void pageOfNegativeIndexIsTheFirstPage() {
		assertEquals(0, ArcaneExtraInventory.pageOf(-1));
		assertEquals(0, ArcaneExtraInventory.pageOf(0));
		assertEquals(0, ArcaneExtraInventory.pageOf(19));
		assertEquals(1, ArcaneExtraInventory.pageOf(20));
	}

	// ---------- 需要几页 ----------

	@Test
	public void pagesNeededRoundsUpWholePages() {
		assertEquals(1, ArcaneExtraInventory.pagesNeeded(0));
		assertEquals(1, ArcaneExtraInventory.pagesNeeded(1));
		assertEquals(1, ArcaneExtraInventory.pagesNeeded(20));
		assertEquals(2, ArcaneExtraInventory.pagesNeeded(21));
		assertEquals(2, ArcaneExtraInventory.pagesNeeded(40));
	}

	@Test
	public void pagesNeededReportsOverflowInsteadOfHidingIt() {
		// 恰好装满上限是合法的，多一种就必须报出 > 上限（调用方据此整份失败），不能悄悄夹成 16
		assertEquals(ArcaneExtraInventory.MAX_PAGES, ArcaneExtraInventory.pagesNeeded(320));
		assertEquals(ArcaneExtraInventory.MAX_PAGES + 1, ArcaneExtraInventory.pagesNeeded(321));
	}

	// ---------- 压缩后的页码映射 ----------

	@Test
	public void compactedPageShiftsPagesAfterTheRemovedOne() {
		// 三页、删掉中间那页：第 3 页的内容落到第 2 页
		assertEquals(1, ArcaneExtraInventory.compactedPage(1, 2));
		// 删掉的是自己那一页：留在原位置，接住原来的下一页
		assertEquals(1, ArcaneExtraInventory.compactedPage(1, 1));
		// 前面的页不受影响
		assertEquals(0, ArcaneExtraInventory.compactedPage(1, 0));
	}

	@Test
	public void compactedPageToleratesSillyArguments() {
		assertEquals(3, ArcaneExtraInventory.compactedPage(-1, 3));
		assertEquals(0, ArcaneExtraInventory.compactedPage(0, -1));
	}

	// ---------- 压缩搬运：不丢件 ----------

	/**
	 * 3 页、中间页清空 → 第 3 页整体前移到第 2 页，页数变 2，一格都没丢。
	 * 载荷用「页号 * 100 + 格号」当标记，覆盖或错位都会在断言里露出来。
	 */
	@Test
	public void compactingMiddlePageMovesThirdPageDownWithoutLoss() {
		Integer[] slots = new Integer[ArcaneExtraInventory.slotsOfPages(3)];
		for (int i = 0; i < ArcaneExtraInventory.MELT_COUNT; i++) slots[i] = -1;
		for (int page = 0; page < 3; page++) {
			for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++) {
				// 第 2 页（page == 1）全空：它就是要被销毁的那一页
				slots[ArcaneExtraInventory.slotOf(page, pos)] = page == 1 ? null : page * 100 + pos;
			}
		}

		ArcaneExtraInventory.compactPage(slots, 3, 1);
		int pages = 2;

		// 第 1 页原样
		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertEquals(Integer.valueOf(pos), slots[ArcaneExtraInventory.slotOf(0, pos)]);
		// 第 3 页（标记 200+）整体前移到第 2 页，一件不少、顺序不变
		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertEquals(Integer.valueOf(200 + pos), slots[ArcaneExtraInventory.slotOf(1, pos)]);
		// 熔炼段没被碰过
		for (int i = 0; i < ArcaneExtraInventory.MELT_COUNT; i++)
			assertEquals(Integer.valueOf(-1), slots[i]);
		// 缩容后多出来的尾页必须清空，否则残留引用会被当成第 3 页的内容
		for (int i = ArcaneExtraInventory.slotsOfPages(pages); i < slots.length; i++)
			assertNull(slots[i]);
	}

	/** 删掉最后一页时没有东西要搬，但只要把它清空 —— 尾页残留等于凭空多出一页旧货。 */
	@Test
	public void compactingLastPageOnlyClearsTheTail() {
		Integer[] slots = new Integer[ArcaneExtraInventory.slotsOfPages(2)];
		for (int i = 0; i < ArcaneExtraInventory.MELT_COUNT; i++) slots[i] = -1;
		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++) {
			slots[ArcaneExtraInventory.slotOf(0, pos)] = pos;
			slots[ArcaneExtraInventory.slotOf(1, pos)] = 100 + pos;
		}

		ArcaneExtraInventory.compactPage(slots, 2, 1);

		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertEquals(Integer.valueOf(pos), slots[ArcaneExtraInventory.slotOf(0, pos)]);
		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertNull(slots[ArcaneExtraInventory.slotOf(1, pos)]);
	}

	/** 连续压两页（第 2、3 页都空）：第 4 页要一路前移两格，仍在的页一格不动。 */
	@Test
	public void compactingTwiceKeepsTheSurvivingPageIntact() {
		Integer[] slots = new Integer[ArcaneExtraInventory.slotsOfPages(4)];
		for (int i = 0; i < ArcaneExtraInventory.MELT_COUNT; i++) slots[i] = -1;
		for (int page = 0; page < 4; page++)
			for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
				slots[ArcaneExtraInventory.slotOf(page, pos)] = (page == 0 || page == 3) ? page * 100 + pos : null;

		ArcaneExtraInventory.compactPage(slots, 4, 2);
		ArcaneExtraInventory.compactPage(slots, 3, 1);

		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertEquals(Integer.valueOf(pos), slots[ArcaneExtraInventory.slotOf(0, pos)]);
		for (int pos = 0; pos < ArcaneExtraInventory.STORAGE_COUNT; pos++)
			assertEquals(Integer.valueOf(300 + pos), slots[ArcaneExtraInventory.slotOf(1, pos)]);
		for (int i = ArcaneExtraInventory.slotsOfPages(2); i < slots.length; i++)
			assertNull(slots[i]);
	}
}
