package moze_intel.projecte.integration.gt;

import static moze_intel.projecte.integration.gt.PeHotIngotConversion.MILLIBUCKETS_PER_INGOT;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.MILLIBUCKETS_PER_NUGGET;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.canConvert;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.convert;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.isHotIngot;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.moltenAmount;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.splitAmount;
import static moze_intel.projecte.integration.gt.PeHotIngotConversion.targetAmounts;
import static org.junit.Assert.*;

import java.math.BigInteger;

import org.junit.Test;

import moze_intel.projecte.integration.gt.PeHotIngotConversion.Mode;

/**
 * 锭与粒换成冷却锭或熔融金属时，每件体积、那次切成多行的加法、缺形态时不动手的三条边界，以及两种模式各自的幂等。
 *
 * <p><b>为什么这里全是原始类型。</b>本仓库的 JUnit JVM 里没有 Forge 的流体注册表：构造
 * {@code ItemStack}/{@code FluidStack} 或让 {@code Materials}/{@code OrePrefixes} 做静态初始化，都会在跑到断言
 * 之前就失败（见 docs/celestial_modules_stasis_boost_spectral.md 里那次流体单测的记录）。所以被测的是
 * {@code long}/{@code boolean}/{@code String}/{@code BigInteger} 上的判定与算术，GT 适配那一层（{@code convert}
 * 里读 {@code GTOreDictUnificator.getAssociation}、造 ingot 与 molten 的部分）只能在游戏内验证 —— 本文件不假装
 * 覆盖了它，只覆盖它调用之前就已经定好的那部分决定。</p>
 */
public class PeHotIngotConversionTest {

    /** 一个 {@code stackSize} 能吃满的量：2e9 个锭 = 2.88e11 mB，任何一段都装不下，必须切行。 */
    private static final long TWO_BILLION = 2_000_000_000L;

    private static final Mode ZERO_COOLING = Mode.ZERO_COOLING;
    private static final Mode HEAT_TRANSFER = Mode.HEAT_TRANSFER;

    /** 这个前缀名的行算不算热锭 —— "非热锭行不动"与熵寂零度的 1:1 都用它数行。 */
    private static int hotRows(String... prefixNames) {
        int hot = 0;
        for (String prefixName : prefixNames) if (isHotIngot(prefixName, true)) hot++;
        return hot;
    }

    /** 这个前缀名的行在这个模式下会不会被换掉 —— 幂等与"其它形态不动"都用它数行。 */
    private static int convertingRows(Mode mode, String... prefixNames) {
        int rows = 0;
        for (String prefixName : prefixNames) if (targetAmounts(mode, 1L, prefixName, true).length > 0) rows++;
        return rows;
    }

    /** 一组"没有固定体积"的形态：它们在两种模式下都必须原样留下。 */
    private static final String[] NOT_INGOT_OR_NUGGET = { "dust", "dustSmall", "plate", "block", "gem", "gear",
        "wireFine", "stick", "ingotHot2" };

    /** 性质 1：k 个热锭换 k 个冷却锭，或 144k mB —— 熵寂零度仍是 1:1，不随批量、份数、并行变化。 */
    @Test public void oneHotIngotIsOneCoolingIngotOrOneHundredFortyFourMillibuckets() {
        for (long k = 1; k <= 5; k++) {
            assertArrayEquals(new long[] { k }, targetAmounts(ZERO_COOLING, k, "ingotHot", true));
            assertArrayEquals(
                new long[] { k * MILLIBUCKETS_PER_INGOT },
                targetAmounts(HEAT_TRANSFER, k, "ingotHot", true));
        }
    }

    /** 性质 1 的常数来源：1296 mB 是一个熔融块，144 mB 就是一个材料，所以锭的倍率只可能是 144。 */
    @Test public void theMoltenRatioIsOneHundredFortyFourMillibucketsPerIngot() {
        assertEquals(144L, MILLIBUCKETS_PER_INGOT);
        assertEquals(144L * 7L, moltenAmount(7L));
        assertEquals(0L, moltenAmount(0L));
        assertEquals(0L, moltenAmount(-5L));
        // 饱和而不是回绕：负数会让上游把它当成"没有产物"
        assertEquals(Long.MAX_VALUE, moltenAmount(Long.MAX_VALUE));
    }

    /** 性质 2：缺形态时判定必须落到"保留"，而不是删行、回落或抛异常。 */
    @Test public void aMissingFormKeepsTheRow() {
        // 熔融模式：材料没有 mStandardMoltenFluid 就换不出来，哪怕 ingot 拿得到
        assertFalse(canConvert(HEAT_TRANSFER, false, true));
        assertTrue(canConvert(HEAT_TRANSFER, true, false));
        // 冷却锭模式相反：只有 ingot 取得到才换
        assertFalse(canConvert(ZERO_COOLING, true, false));
        assertTrue(canConvert(ZERO_COOLING, false, true));
        // 模式缺失：一行都不换
        assertFalse(canConvert(null, true, true));
    }

    /** 性质 3：熔融总量越过 int 时要切行，且切完的和必须精确等于原值 —— 少 1 就是丢产物。 */
    @Test public void aMoltenTotalBeyondAnIntIsSplitExactly() {
        final long total = 3L * TWO_BILLION * MILLIBUCKETS_PER_INGOT;
        final long[] parts = splitAmount(total);
        assertEquals(403, parts.length);
        long sum = 0L;
        for (long part : parts) sum += part;
        assertEquals(total, sum);
        assertEquals(Integer.MAX_VALUE, parts[0]);
        assertEquals(total - (long) (parts.length - 1) * Integer.MAX_VALUE, parts[parts.length - 1]);
    }

    /** 性质 3 与 5：每一行都装得进 {@code FluidStack.amount}，也都不为 0（不留空行）。 */
    @Test public void everySplitRowFitsAnIntAndIsNotEmpty() {
        final long[] parts = splitAmount(moltenAmount(TWO_BILLION));
        assertEquals(135, parts.length);
        for (long part : parts) {
            assertTrue("参与换算的行必须为正: " + part, part > 0L);
            assertTrue("一行超过 Integer.MAX_VALUE: " + part, part <= Integer.MAX_VALUE);
        }
        assertEquals(1, splitAmount(Integer.MAX_VALUE).length);
        assertEquals(2, splitAmount(Integer.MAX_VALUE + 1L).length);
    }

    /** 性质 5：没有数量就没有行；null 模式、0 件、负件数都不该凭空造出一行。 */
    @Test public void zeroAmountsProduceNoRows() {
        assertEquals(0, splitAmount(0L).length);
        assertEquals(0, splitAmount(-1L).length);
        assertEquals(0, targetAmounts(ZERO_COOLING, 0L, "ingotHot", true).length);
        assertEquals(0, targetAmounts(HEAT_TRANSFER, 0L, "ingotHot", true).length);
        assertEquals(0, targetAmounts(HEAT_TRANSFER, 0L, "nugget", true).length);
        assertEquals(0, targetAmounts(null, 42L, "ingotHot", true).length);
    }

    /** 性质 3 的兜底：行数超过 int 索引能装下的量时拒绝，而不是悄悄切出一个错的和。 */
    @Test(expected = ArithmeticException.class)
    public void anUnsplittableTotalIsRefusedInsteadOfLying() {
        splitAmount(Long.MAX_VALUE);
    }

    /**
     * 性质 4：同一模式走第二遍必然是 no-op。冷却锭模式把热锭行改成了 {@code ingot}，熔融模式把整行取走了
     * （数组里是 null），两种结果都不再满足该模式的换算条件，所以再调一次什么都换不到、也就一行都丢不了。
     */
    @Test public void theSecondPassHasNothingLeftToConvert() {
        assertEquals(2, hotRows("ingotHot", "dust", "ingotHot"));
        assertEquals(0, hotRows("ingot", "ingot"));
        assertEquals(0, hotRows("dust", "ingotHot2", null));
        // 熵寂零度的产物是普通锭与粒：它自己不再认领，另一模式认不认与它无关
        assertEquals(1, convertingRows(ZERO_COOLING, "ingotHot"));
        assertEquals(0, convertingRows(ZERO_COOLING, "ingot"));
        assertEquals(0, convertingRows(ZERO_COOLING, "nugget"));
        // 热传递的产物是一行流体：物品位置已经空了，第二遍连前缀都没有
        assertEquals(1, convertingRows(HEAT_TRANSFER, "ingot"));
        assertEquals(1, convertingRows(HEAT_TRANSFER, "nugget"));
        assertEquals(0, convertingRows(HEAT_TRANSFER, (String) null));
    }

    /** 性质 6：不是热锭的行一概不动 —— 前缀不同即不同身份，材料缺失的行同样不算。 */
    @Test public void nonHotRowsAreNeverTouched() {
        assertTrue(isHotIngot("ingotHot", true));
        assertFalse(isHotIngot("ingot", true));
        assertFalse(isHotIngot("dust", true));
        assertFalse(isHotIngot(null, true));
        assertFalse(isHotIngot("ingotHot", false));
    }

    /** null 模式与空数组：原样返回、{@code changed()} 为 false，也不去碰任何 GT 类型。 */
    @Test public void aNullModeIsANoOp() {
        final PeHotIngotConversion.Result nulled = convert(null, null, null);
        assertFalse(nulled.changed());
        assertEquals(0, nulled.items().length);
        assertEquals(0, nulled.fluids().length);

        final PeHotIngotConversion.Result empty = convert(null, null, ZERO_COOLING);
        assertFalse(empty.changed());
        assertEquals(0, empty.items().length);
        assertEquals(0, empty.fluids().length);
    }

    /** 性质 3 的第一条：每种形态逐值折算 —— 锭与热锭 144，粒 16，且九粒恰好一锭。 */
    @Test public void everyFormHasItsOwnRatio() {
        assertArrayEquals(new long[] { 144L }, targetAmounts(HEAT_TRANSFER, 1L, "ingotHot", true));
        assertArrayEquals(new long[] { 144L }, targetAmounts(HEAT_TRANSFER, 1L, "ingot", true));
        assertArrayEquals(new long[] { 16L }, targetAmounts(HEAT_TRANSFER, 1L, "nugget", true));
        assertEquals(144L, MILLIBUCKETS_PER_INGOT);
        assertEquals(16L, MILLIBUCKETS_PER_NUGGET);
        assertEquals(MILLIBUCKETS_PER_INGOT, 9L * MILLIBUCKETS_PER_NUGGET);
        // 热锭不多也不少：它与冷却锭是同一锭金属
        assertArrayEquals(
            targetAmounts(HEAT_TRANSFER, 4L, "ingot", true),
            targetAmounts(HEAT_TRANSFER, 4L, "ingotHot", true));
    }

    /** 性质 5：九粒恰是一锭，k 个粒就是精确的 16k mB —— 既不能少 16，也不能按锭算成 144k。 */
    @Test public void nineNuggetsAreExactlyOneIngot() {
        assertArrayEquals(new long[] { MILLIBUCKETS_PER_INGOT }, targetAmounts(HEAT_TRANSFER, 9L, "nugget", true));
        for (long k = 1L; k <= 12L; k++) {
            long sum = 0L;
            for (long part : targetAmounts(HEAT_TRANSFER, k, "nugget", true)) sum += part;
            assertEquals(16L * k, sum);
        }
    }

    /** 性质 5 的账本一半：{@code BigInteger} 那条路径精确到最后一 mB，粒的 16 也不例外。 */
    @Test public void theLedgerPathIsExactForNuggets() {
        assertEquals(BigInteger.valueOf(16L), moltenAmount(BigInteger.ONE, MILLIBUCKETS_PER_NUGGET));
        assertEquals(BigInteger.valueOf(16L * 9L), moltenAmount(BigInteger.valueOf(9L), 16L));
        // 账本不饱和：一粒的量级到 1e30 也要一位不差
        final BigInteger huge = BigInteger.TEN.pow(30);
        assertEquals(huge.multiply(BigInteger.valueOf(16L)), moltenAmount(huge, MILLIBUCKETS_PER_NUGGET));
        // 没有件数、没有比例就没有量
        assertEquals(BigInteger.ZERO, moltenAmount(BigInteger.ZERO, 16L));
        assertEquals(BigInteger.ZERO, moltenAmount(huge, 0L));
        // 单参版本是"一锭 144 mB"的特例，诊断行依赖它
        assertEquals(moltenAmount(BigInteger.TEN), moltenAmount(BigInteger.TEN, MILLIBUCKETS_PER_INGOT));
    }

    /** 性质 2 的熵寂零度一侧：它只认热锭，普通锭、粒、粉都不认，材料取不到时同样不动手。 */
    @Test public void zeroCoolingIgnoresEverythingButHotIngots() {
        for (String other : NOT_INGOT_OR_NUGGET) {
            assertEquals(other, 0, targetAmounts(ZERO_COOLING, 5L, other, true).length);
        }
        assertEquals(0, targetAmounts(ZERO_COOLING, 5L, "ingot", true).length);
        assertEquals(0, targetAmounts(ZERO_COOLING, 5L, "nugget", true).length);
        assertEquals(0, targetAmounts(ZERO_COOLING, 5L, "ingotHot", false).length);
        assertArrayEquals(new long[] { 5L }, targetAmounts(ZERO_COOLING, 5L, "ingotHot", true));
    }

    /** 性质 2 与 6 的保留规则：非锭非粒、材料缺失的行一律原样保留，一行都不换。 */
    @Test public void formsOutsideIngotsAndNuggetsStayAsTheyAre() {
        for (String other : NOT_INGOT_OR_NUGGET) {
            assertEquals(other, 0, targetAmounts(HEAT_TRANSFER, 5L, other, true).length);
            assertEquals(other, 0, convertingRows(HEAT_TRANSFER, other));
        }
        assertEquals(0, targetAmounts(HEAT_TRANSFER, 5L, null, true).length);
        // 材料取不到：有比例也不换，因为换不出同材料的熔融金属
        assertEquals(0, targetAmounts(HEAT_TRANSFER, 5L, "ingot", false).length);
        assertEquals(0, targetAmounts(HEAT_TRANSFER, 5L, "nugget", false).length);
        // 有熔融金属却没有形态（canConvert 的那个 false）由 aMissingFormKeepsTheRow 覆盖
        assertTrue(canConvert(HEAT_TRANSFER, true, false));
    }

    /** 性质 5 的数组路径一半：k 件的总量精确等于 k × 每件体积，切行之后也一样。 */
    @Test public void theLongPathConservesEveryForm() {
        final String[] prefixes = { "ingotHot", "ingot", "nugget" };
        final long[] perUnit = { MILLIBUCKETS_PER_INGOT, MILLIBUCKETS_PER_INGOT, MILLIBUCKETS_PER_NUGGET };
        for (int p = 0; p < prefixes.length; p++) {
            for (long k = 1L; k <= 7L; k++) {
                long sum = 0L;
                for (long part : targetAmounts(HEAT_TRANSFER, k, prefixes[p], true)) sum += part;
                assertEquals(prefixes[p] + " x " + k, k * perUnit[p], sum);
            }
        }
        long sum = 0L;
        for (long part : targetAmounts(HEAT_TRANSFER, TWO_BILLION, "nugget", true)) sum += part;
        assertEquals(TWO_BILLION * MILLIBUCKETS_PER_NUGGET, sum);
    }
}
