package moze_intel.projecte.gameObjs.container.inventory;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import moze_intel.projecte.utils.ItemQuery;
import moze_intel.projecte.utils.ModNames;

import org.junit.Test;

/**
 * 转化桌搜索的两条语义闸门：整条查询对单条物品是否命中（{@code matchesQuery}），以及「能否在上次结果上继续筛」
 * （{@code canNarrow}）。
 *
 * <p>抽出来测的理由是这两条坏掉都不报错：前者只是少几行或偶尔多几行，后者会把一个筛空的中间态永久传下去——用户实测
 * 的 {@code @tinker} 全程无结果就是这么来的。这里不造任何 {@code ItemStack} / {@code EntityPlayer}：显示名、模组键
 * 与 EMC 都由参数喂进来，所以用例能直接钉住语义，不需要游戏运行时。
 *
 * <p>已知边界：{@code @tinker} 真正命中的是人类可读名 {@code Tinkers' Construct}，那个名字来自 Forge 模组表，裸 JVM
 * 里没有内容（也没有踩它的方法），所以「名命中」这一行只能在实机验证；这里能钉的是 id 子串与降级路径。
 */
public class TransmutationFilterTest {

	// ---------- canNarrow：只有在旧结果上继续筛是安全的收窄时才返回 true ----------

	@Test
	public void nullPreviousNeverNarrows() {
		assertFalse(TransmutationInventory.canNarrow(null, ItemQuery.parse("foo")));
	}

	/** 用户实测的 bug：先打一个裸 {@code @}（它匹配不到任何东西），再逐字补成 {@code @tinker}。 */
	@Test
	public void bareModToTypedModDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("@"), ItemQuery.parse("@tinker")));
	}

	@Test
	public void countWideningDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("#100"), ItemQuery.parse("#1000")));
	}

	@Test
	public void negatedTextExtensionDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("!x"), ItemQuery.parse("!xy")));
	}

	@Test
	public void plainTextExtensionNarrows() {
		assertTrue(TransmutationInventory.canNarrow(ItemQuery.parse("foo"), ItemQuery.parse("foobar")));
	}

	/** mod 与 # 都没变、文本延长，所以是收窄——这一行是按规则推出来的，不是照抄字符串前缀。 */
	@Test
	public void modAndCountKeptWithTextExtendedNarrows() {
		assertTrue(TransmutationInventory.canNarrow(ItemQuery.parse("@a #5"), ItemQuery.parse("@a #5 x")));
	}

	@Test
	public void modChangeDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("@a foo"), ItemQuery.parse("@ab foo")));
	}

	@Test
	public void flagAppearanceDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("foo"), ItemQuery.parse("$foobar")));
	}

	@Test
	public void shorterTextDoesNotNarrow() {
		assertFalse(TransmutationInventory.canNarrow(ItemQuery.parse("foobar"), ItemQuery.parse("foo")));
	}

	/** 空查询的结果就是全量列表本身，所以从空查询进入任何查询都是收窄。 */
	@Test
	public void emptyQueryToAnyQueryNarrows() {
		assertTrue(TransmutationInventory.canNarrow(ItemQuery.parse(""), ItemQuery.parse("foo")));
	}

	// ---------- matchesQuery：单条物品是否命中 ----------

	/**
	 * {@code @tinker} 在裸 JVM 里只比 id：{@code TConstruct} 不含 {@code tinker}，所以这一行不命中。实机上模组表
	 * 给出可读名 {@code Tinkers' Construct} 之后它才会命中——那条路径没有在 JVM 里验证。
	 */
	@Test
	public void tinkerQueryOnlyReachesModIdInBareJvm() {
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("@tinker"), "Iron Pickaxe Head", "TConstruct", 100));
	}

	@Test
	public void modIdSubstringMatchesIgnoringCase() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct"), "Iron Pickaxe Head", "TConstruct", 100));
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("@TCONS"), "Iron Pickaxe Head", "TConstruct", 100));
	}

	@Test
	public void modIdMissExcludesRow() {
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct"), "Iron Ingot", "minecraft", 100));
	}

	/** 查不到所属模组的物品不参与任何 {@code @} 查询，否则一条无模组信息的物品会被任意模组词放进来。 */
	@Test
	public void unknownModKeyExcludesRow() {
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct"), "Iron Ingot", null, 100));
	}

	@Test
	public void emptyQueryMatchesEverything() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse(""), "Redstone Dust", "minecraft", 1e9));
	}

	@Test
	public void negationExcludesTextMatch() {
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("!dust"), "Redstone Dust", "minecraft", 64));
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("!dust"), "Iron Ingot", "minecraft", 64));
	}

	@Test
	public void emcCapKeepsCheapRowsOnly() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("#1000"), "Iron Ingot", "minecraft", 1000));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("#1000"), "Diamond", "minecraft", 1000.5));
	}

	@Test
	public void emcCapAcceptsExponentForm() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("#1e6"), "Diamond", "minecraft", 1000000));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("#1e6"), "Diamond Block", "minecraft", 1000001));
	}

	@Test
	public void negativeEmcCountAddsNoCondition() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("#-5"), "Diamond Block", "minecraft", 1e9));
	}

	@Test
	public void invalidEmcCountAddsNoCondition() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("#x"), "Diamond Block", "minecraft", 1e9));
	}

	/** 非法值吞掉但保留上一个有效值，所以这里仍然是 #1000 在起作用。 */
	@Test
	public void invalidEmcCountKeepsPreviousValidValue() {
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("#1000 #x"), "Diamond", "minecraft", 2000));
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("#1000 #x"), "Iron Ingot", "minecraft", 100));
	}

	/** {@code $} 在转化桌这边没有语义：符号被吞掉，剩下的是普通文本。 */
	@Test
	public void dollarIsPlainText() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("$foo"), "Foo Bar", "minecraft", 1));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("$foo"), "Bar", "minecraft", 1));
	}

	@Test
	public void latinTextMatchesAsCaseInsensitiveSubstring() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("iron"), "Iron Ingot", "minecraft", 1));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("iron"), "Gold Ingot", "minecraft", 1));
	}

	/** mod 与文本是按 AND 叠加的，任何一项不命中就整行不命中。 */
	@Test
	public void modAndTextCombineWithAnd() {
		assertTrue(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct ingot"), "Iron Ingot", "TConstruct", 1));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct ingot"), "Iron Cog", "TConstruct", 1));
		assertFalse(TransmutationInventory.matchesQuery(ItemQuery.parse("@tconstruct ingot"), "Iron Ingot", "minecraft", 1));
	}

	// ---------- ModNames：降级路径 ----------

	/** id 比对与空查询不依赖模组表，所以在裸 JVM 里也必须成立。 */
	@Test
	public void modNamesComparesModIdWithoutModTable() {
		assertTrue(ModNames.matches("TConstruct", "tconstruct"));
		assertTrue(ModNames.matches("TConstruct", "CONSTRUCT"));
		assertFalse(ModNames.matches("TConstruct", "zz"));
		assertTrue(ModNames.matches("TConstruct", ""));
		assertFalse(ModNames.matches(null, "zz"));
	}
}
