package moze_intel.projecte.gameObjs.items.timewatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 「EMC 抵电费」「缓存显示」「账单减半」的<b>纯整数算术</b>。
 *
 * <p><b>为什么这些断言不会自己腐烂。</b>每条都从口径里的算式独立重推一遍，而不是把今天的输出抄进来：</p>
 * <ul>
 * <li>EU 侧按 {@code 1 EMC = 2.5 EU} 手算：{@code X = 100 EU} 抵 50 EU（20 EMC），余额 50 EU；</li>
 * <li>蒸汽侧按 {@code 1 EMC = 5 点}、{@code 1 点 = 2 mB} 手算：{@code X = 20 点} 抵 10 点（2 EMC），
 * 剩下 10 点 = 20 mB；</li>
 * <li>{@code halfBill} 用「账单 - 账单/2」独立重算，含奇数额（101 -&gt; 51，抵掉的仍是 50，不超过一半）。</li>
 * </ul>
 *
 * <p><b>为什么不测付款口本身。</b>{@code TimeWatchPaymentContext} 一 import 就拖进 GT 的
 * {@code MetaTileEntity}，没有 Minecraft 运行时的 JVM 起不来；这里只钉住它调用的那三个纯函数，
 * 付款口那一侧靠「它只调这三个」这条结构约束保证。</p>
 */
public class TimeWatchEmcMathTest {

    private static final boolean STEAM = true;
    private static final boolean EU = false;

    /** EU：X = 100 EU，缓存充足 —— 抵一半（50 EU），余下 50 EU 走额度。 */
    @Test
    public void euCreditIsHalfOfTheBill() {
        long credit = TimeWatchEnergy.emcCredit(100L, EU, 1_000_000L);

        assertEquals("100 EU 的账单只抵一半", 50L, credit);
        assertEquals("抵 50 EU 需要 20 EMC(1 EMC = 2.5 EU)", 20L, TimeWatchEnergy.emcNeededForCredit(credit, EU));
        assertEquals("剩下那一半照旧付", 50L, 100L - credit);
    }

    /** 蒸汽：X = 20 蒸汽点，缓存充足 —— 抵 10 点（= 20 mB），余下 10 点 = 20 mB。 */
    @Test
    public void steamCreditIsHalfOfTheBill() {
        long credit = TimeWatchEnergy.emcCredit(20L, STEAM, 1_000_000L);

        assertEquals("20 蒸汽点只抵一半", 10L, credit);
        assertEquals("抵 10 点需要 2 EMC(1 EMC = 5 点)", 2L, TimeWatchEnergy.emcNeededForCredit(credit, STEAM));
        assertEquals("抵掉的那一半按 2 mB/点 折算是 20 mB", 20L, credit * 2L);
        assertEquals("剩下那一半同样是 20 mB", 20L, (20L - credit) * 2L);
    }

    /** 缓存不够时按「有多少抵多少」，绝不越过一半。 */
    @Test
    public void cacheShortageNeverExceedsHalf() {
        // 只有 4 EMC = 10 EU：账单 100 EU 的一半是 50，这里只能抵 10
        assertEquals("缓存只够 4 EMC", 10L, TimeWatchEnergy.emcCredit(100L, EU, 4L));
        assertEquals("抵 10 EU 花 4 EMC", 4L, TimeWatchEnergy.emcNeededForCredit(10L, EU));

        // 0 缓存 = 改造前的行为
        assertEquals("没有缓存就一分不抵", 0L, TimeWatchEnergy.emcCredit(100L, EU, 0L));
        assertEquals("没有抵扣就不花 EMC", 0L, TimeWatchEnergy.emcNeededForCredit(0L, EU));
    }

    /** 抵扣额永远 <= 账单的一半，且消耗的 EMC 永远 <= 手里有的（这是「不多扣」的硬边界）。 */
    @Test
    public void creditAndSpendStayInsideTheirBounds() {
        long[] bills = { 0L, 1L, 2L, 3L, 7L, 20L, 101L, 4096L, 1_000_003L };
        long[] caches = { 0L, 1L, 2L, 3L, 5L, 17L, 1_000L, 10_000_000L };

        for (boolean steam : new boolean[] { STEAM, EU }) {
            for (long bill : bills) {
                for (long cache : caches) {
                    long credit = TimeWatchEnergy.emcCredit(bill, steam, cache);
                    long spend = TimeWatchEnergy.emcNeededForCredit(credit, steam);

                    assertTrue("抵账不能超过账单的一半: bill=" + bill + " cache=" + cache,
                        credit <= bill / 2L);
                    assertTrue("抵账不能是负数: bill=" + bill,
                        credit >= 0L);
                    assertTrue("不能花掉比手里更多的 EMC: bill=" + bill + " cache=" + cache,
                        spend <= cache);
                    assertTrue("花掉的 EMC 不能为负: bill=" + bill,
                        spend >= 0L);
                    // 反过来：花掉的 EMC 必须真的换来等值的抵扣，不许白花
                    long worth = steam
                        ? spend * TimeWatchEnergy.STEAM_POINTS_PER_EMC
                        : spend * 5L / 2L;

                    assertTrue("花掉的 EMC 必须至少换回等值的抵扣: bill=" + bill
                            + " cache=" + cache + " spend=" + spend,
                        worth >= credit);
                }
            }
        }
    }

    /** 六级终焉之星：账单固定减半，不碰缓存（奇数额也只抵 floor(n/2)，不会多抵）。 */
    @Test
    public void halfBillIsExactlyOneHalf() {
        assertEquals("偶数账单", 50L, TimeWatchEnergy.halfBill(100L));
        assertEquals("奇数账单：抵 floor(101/2) = 50", 51L, TimeWatchEnergy.halfBill(101L));
        assertEquals("0 账单", 0L, TimeWatchEnergy.halfBill(0L));
        assertEquals("负值按 0 处理", 0L, TimeWatchEnergy.halfBill(-7L));
    }

    /** 缓存显示：两位小数 + K/M/G 后缀（需求给的三个例子逐个钉住）。 */
    @Test
    public void cacheDisplayUsesTwoDecimals() {
        assertEquals("1.71K", TimeWatchEnergy.formatCache(1710L));
        assertEquals("2.85M", TimeWatchEnergy.formatCache(2_850_000L));
        assertEquals("4.21G", TimeWatchEnergy.formatCache(4_210_000_000L));

        assertEquals("整数不进位不加小数点", "999", TimeWatchEnergy.formatCache(999L));
        assertEquals("一千起用 K", "1.00K", TimeWatchEnergy.formatCache(1000L));
        assertEquals("0", TimeWatchEnergy.formatCache(0L));
        assertEquals("负数折成 0", "0", TimeWatchEnergy.formatCache(-5L));
        assertEquals("百万下一位", "1.00M", TimeWatchEnergy.formatCache(1_000_000L));
    }
}
