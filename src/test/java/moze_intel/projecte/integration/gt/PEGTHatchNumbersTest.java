package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 页面上那个"至多六个字符"的数：配额那一行曾经把 {@code 2.147e10} 印成 {@code 2.15e9}，十倍。
 *
 * <p>{@link GTHatchConfig#stockingCapAmount(int, long)} 只碰 {@code long}/{@code int}，静态初始化全是原始类型，所以
 * 这两条断言在无 Forge 的测试 JVM 里跑得起来。</p>
 */
public class PEGTHatchNumbersTest {

    @Test public void smallNumbersKeepEveryDigit() {
        assertEquals("0", PEGTHatchNumbers.shortNumber(0L));
        assertEquals("99999", PEGTHatchNumbers.shortNumber(99999L));
        assertEquals("1.00e5", PEGTHatchNumbers.shortNumber(100000L));
    }

    /** 十位数读成 {@code e10}，不是 {@code e9}：指数从 0 起算。 */
    @Test public void theExponentCountsTheDigitsMinusOne() {
        assertEquals("1.00e9", PEGTHatchNumbers.shortNumber(1_000_000_000L));
        assertEquals("2.15e10", PEGTHatchNumbers.shortNumber(21_474_836_470L));
        assertEquals("9.22e18", PEGTHatchNumbers.shortNumber(9_223_372_034_707_292_160L));
    }

    /**
     * 页面上那行绿字：{@code 上限（× int32）= 10} 解出来的数是 {@code 21,474,836,470}，写成 {@code 2.15e10}。
     *
     * <p>用户读到的是 {@code 2.15e9}——同一个数小十倍，正好让他以为流体页的 {@code 640000} 是错的。</p>
     */
    @Test public void theStockingCapLineReadsTenTimesSmallerThanItWas() {
        assertEquals("2.15e10", PEGTHatchNumbers.shortNumber(GTHatchConfig.stockingCapAmount(Integer.MAX_VALUE, 10L)));
        // 流体页的配额是 64,000 mB × 10（gt_hatch.cfg 的 stockingFluidCap × 页面上的倍数）。
        assertEquals("6.40e5", PEGTHatchNumbers.shortNumber(GTHatchConfig.stockingCapAmount(64_000, 10L)));
        assertEquals(640_000L, GTHatchConfig.stockingCapAmount(64_000, 10L));
    }
}
