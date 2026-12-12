package moze_intel.projecte.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ItemQuery} 的语法闸门。这几个前缀的怪癖都是既有行为，坏了不报错，只会让搜索结果悄悄变多或变少，所以要在
 * 没有游戏运行时的裸 JVM 里逐条钉住：{@code $} 只认第一次、{@code !} 是整条查询的取反、{@code @} 空 payload 不改已有
 * 值、{@code #} 的非法值由调用方吞掉并保留上一个有效值。
 *
 * <p>这个类不构造任何 Minecraft / AE2 对象，也不引用终端容器：数字折叠那一侧的逻辑在
 * {@code TerminalContainer.Query.parse} 里，这里用一个同形的 {@link #atLeast(ItemQuery)} 复刻它，把「解析器只交
 * payload、数字留给调用方」这条分工连同折叠语义一起钉住。
 */
public class ItemQueryTest {

	/** 与 {@code TerminalContainer.Query.parse} 里的折叠循环同形：非法值吞掉，保留上一个有效值。 */
	private static long atLeast(ItemQuery q) {
		long atLeast = -1;
		for (String count : q.counts()) {
			try {
				atLeast = Math.max(0, Long.parseLong(count));
			} catch (NumberFormatException ignored) {
				// 半个 # 不是条件：这一条什么都不加。
			}
		}
		return atLeast;
	}

	@Test
	public void nullQueryGivesAllDefaults() {
		ItemQuery q = ItemQuery.parse(null);
		assertEquals("", q.text());
		assertNull(q.mod());
		assertFalse(q.negated());
		assertFalse(q.flag());
		assertEquals(0, q.counts().length);
		assertTrue(q.isEmpty());
		assertEquals(-1, atLeast(q));
	}

	@Test
	public void emptyStringIsEmptyQuery() {
		ItemQuery q = ItemQuery.parse("");
		assertEquals("", q.text());
		assertTrue(q.isEmpty());
		assertEquals(0, q.counts().length);
	}

	@Test
	public void whitespaceOnlyIsEmptyQuery() {
		ItemQuery q = ItemQuery.parse("   \t  ");
		assertEquals("", q.text());
		assertNull(q.mod());
		assertFalse(q.negated());
		assertFalse(q.flag());
		assertTrue(q.isEmpty());
	}

	@Test
	public void wordsJoinWithSingleSpaceAndTrim() {
		ItemQuery q = ItemQuery.parse("  Greg   tech \t iron  ");
		assertEquals("Greg tech iron", q.text());
		assertFalse(q.isEmpty());
		assertNull(q.mod());
	}

	@Test
	public void modSingleToken() {
		ItemQuery q = ItemQuery.parse("@gregtech");
		assertEquals("gregtech", q.mod());
		assertEquals("", q.text());
		assertFalse(q.isEmpty());
	}

	@Test
	public void modLastTokenWins() {
		ItemQuery q = ItemQuery.parse("@gregtech @ic2");
		assertEquals("ic2", q.mod());
		assertEquals("", q.text());
	}

	@Test
	public void modEmptyPayloadKeepsPreviousMod() {
		ItemQuery q = ItemQuery.parse("@gregtech @ iron");
		assertEquals("gregtech", q.mod());
		assertEquals("iron", q.text());
	}

	@Test
	public void countsAreCollectedInOrder() {
		ItemQuery q = ItemQuery.parse("#3 #12");
		assertArrayEquals(new String[] { "3", "12" }, q.counts());
		assertEquals("", q.text());
		assertEquals(12, atLeast(q));
	}

	@Test
	public void countPayloadIsHandedOverVerbatim() {
		ItemQuery q = ItemQuery.parse("#007");
		assertArrayEquals(new String[] { "007" }, q.counts());
		assertEquals(7, atLeast(q));
	}

	@Test
	public void invalidCountKeepsPreviousValidValue() {
		ItemQuery q = ItemQuery.parse("#5 #x");
		assertArrayEquals(new String[] { "5", "x" }, q.counts());
		assertEquals(5, atLeast(q));
	}

	@Test
	public void invalidCountAloneAddsNoCondition() {
		ItemQuery q = ItemQuery.parse("#x");
		assertArrayEquals(new String[] { "x" }, q.counts());
		assertEquals(-1, atLeast(q));
		assertEquals("", q.text());
		assertFalse(q.isEmpty());
	}

	@Test
	public void negativeCountClampsToZero() {
		ItemQuery q = ItemQuery.parse("#-4");
		assertEquals(0, atLeast(q));
	}

	@Test
	public void negateIsGlobalOverJoinedText() {
		ItemQuery q = ItemQuery.parse("!dust !ore");
		assertTrue(q.negated());
		assertEquals("dust ore", q.text());
		assertFalse(q.flag());
	}

	@Test
	public void negateWithEmptyPayloadStillSetsTheFlag() {
		ItemQuery q = ItemQuery.parse("!");
		assertTrue(q.negated());
		assertEquals("", q.text());
		// isEmpty() 的契约里没有 negated 这一项，所以光打一个 ! 仍算空查询；这是既有口径，不是漏写。
		assertTrue(q.isEmpty());
	}

	@Test
	public void flagFirstTokenApplies() {
		ItemQuery q = ItemQuery.parse("$solar");
		assertTrue(q.flag());
		assertEquals("solar", q.text());
	}

	@Test
	public void secondFlagTokenFallsBackIntoTextWithDollar() {
		ItemQuery q = ItemQuery.parse("$solar $water");
		assertTrue(q.flag());
		assertEquals("solar $water", q.text());
		assertFalse(q.negated());
	}

	@Test
	public void combinedQuerySplitsAllFiveFactors() {
		ItemQuery q = ItemQuery.parse("@gregtech #5 !dust $");
		assertEquals("gregtech", q.mod());
		assertArrayEquals(new String[] { "5" }, q.counts());
		assertTrue(q.negated());
		assertTrue(q.flag());
		assertEquals("dust", q.text());
		assertFalse(q.isEmpty());
		assertEquals(5, atLeast(q));
	}

	@Test
	public void containsIgnoreCaseIgnoresCase() {
		assertTrue(ItemQuery.containsIgnoreCase("GregTech", "tech"));
		assertTrue(ItemQuery.containsIgnoreCase("gregtech", "GREG"));
		assertTrue(ItemQuery.containsIgnoreCase("GregTech", "TECH"));
		assertFalse(ItemQuery.containsIgnoreCase("gregtech", "iron"));
	}

	@Test
	public void containsIgnoreCaseWithEmptyNeedleIsAlwaysTrue() {
		assertTrue(ItemQuery.containsIgnoreCase("gregtech", ""));
		assertTrue(ItemQuery.containsIgnoreCase("", ""));
	}

	@Test
	public void containsIgnoreCaseWithNullOnEitherSideIsTrue() {
		assertTrue(ItemQuery.containsIgnoreCase(null, "tech"));
		assertTrue(ItemQuery.containsIgnoreCase("gregtech", null));
		assertTrue(ItemQuery.containsIgnoreCase(null, null));
	}

	@Test
	public void containsIgnoreCaseWithLongerNeedleIsFalse() {
		assertFalse(ItemQuery.containsIgnoreCase("gt", "gregtech"));
		assertFalse(ItemQuery.containsIgnoreCase("GregTech", "GregTechX"));
		assertTrue(ItemQuery.containsIgnoreCase("GregTech", "GregTech"));
	}
}
