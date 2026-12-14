package moze_intel.projecte.gameObjs.items.timewatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link TimeWatchTemporal#bindingLimitForTier} 的逐档断言。
 *
 * <p>公式是 {@code ⌈32 × 2^(N/3)⌉}（N = 星档位 1..24），第六档终焉是 int32。这条公式用 {@code Math.pow}
 * 实现，所以这里把 24 个值<strong>全部写死</strong>对一遍：浮点 ceil 一旦在某个档位跳了一格，这里立刻红，
 * 而不是等到玩家在游戏里发现"我换了更好的星反而少了一条"。</p>
 *
 * <p>纯函数、不碰 Minecraft 类型，所以能在没有游戏运行时的 JVM 里跑。</p>
 */
public class TimeWatchBindingLimitTest {

    /** 24 档的期望值（口径：{@code ⌈32 × 2^(N/3))}，第 24 档特殊为 int32）。 */
    private static final int[] EXPECTED = {
        41, 51, 64,          // 卡莱恩 1..3
        81, 102, 128,        // 卡莱恩 4..6
        162, 204, 256,       // 马格南 1..3
        323, 407, 512,       // 马格南 4..6
        646, 813, 1024,      // 葛甘图 1..3
        1291, 1626, 2048,    // 葛甘图 4..6
        2581, 3251, 4096,    // 终焉 1..3
        5161, 6502,          // 终焉 4..5
        Integer.MAX_VALUE,   // 终焉 6（特殊）
    };

    @Test
    public void everyTierMatchesTheFormula() {
        assertEquals(24, EXPECTED.length);

        for (int tier = 1; tier <= 24; tier++) {
            assertEquals("tier " + tier, EXPECTED[tier - 1], TimeWatchTemporal.bindingLimitForTier(tier));
        }
    }

    @Test
    public void noStarOrOutOfRangeAnswersZero() {
        assertEquals(0, TimeWatchTemporal.bindingLimitForTier(0));
        assertEquals(0, TimeWatchTemporal.bindingLimitForTier(-3));
        assertEquals(0, TimeWatchTemporal.bindingLimitForTier(25));
    }

    @Test
    public void betterStarNeverLowersTheLimit() {
        int previous = 0;

        for (int tier = 1; tier <= 24; tier++) {
            int limit = TimeWatchTemporal.bindingLimitForTier(tier);

            assertTrue("tier " + tier + " 比上一档更小", limit >= previous);
            previous = limit;
        }
    }
}
