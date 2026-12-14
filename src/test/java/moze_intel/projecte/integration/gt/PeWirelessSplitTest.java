package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 无线发送的两条<b>纯算术</b>：一型东西怎么分给多个目标（用户原话「按『接受该物品的目标数』均分，余数轮询均分」），
 * 以及筛选三态怎么判。
 *
 * <p>{@link PeWirelessSplit} 一个 Minecraft / GregTech 类型都不 import，所以这些断言跑在无 Forge 的测试 JVM 上（口径同
 * {@code OilFieldGuardTest}）。这一族里最容易做错的两件事都在这里被钉住：<b>余数不能全给靠前的目标</b>
 * （{@link #theRemainderRotatesInsteadOfPilingUpOnTheFirstTarget}），<b>空的白名单不能放行</b>
 * （{@link #anEmptyWhitelistSendsNothing}）。</p>
 */
public class PeWirelessSplitTest {

    private static int sum(int[] values) {
        int total = 0;
        for (int value : values) total += value;
        return total;
    }

    // ---------------------------------------------------------------- 均分

    @Test
    public void anEvenSplitGivesEveryoneTheSame() {
        final int[] shares = PeWirelessSplit.pe$shares(9, 3, 0);
        assertEquals(3, shares.length);
        assertEquals(3, shares[0]);
        assertEquals(3, shares[1]);
        assertEquals(3, shares[2]);
    }

    /** 均分只对<b>接受这一型的那几个</b>目标算：其余目标不参与，也就不会把份额摊薄。 */
    @Test
    public void theSplitIsOverTheAcceptingTargetsOnly() {
        // 100 枚分给 3 个接受者：33/33/34，剩下的第 4..9 个目标一分不拿（它们本来就不接受）。
        final int[] shares = PeWirelessSplit.pe$shares(100, 3, 0);
        assertEquals(3, shares.length);
        assertEquals(100, sum(shares));
        assertEquals(34, shares[0]);
        assertEquals(33, shares[1]);
        assertEquals(33, shares[2]);
    }

    /** 本任务最容易被做错的一条：余数<b>轮询</b>，同一个目标不会每 tick 都多拿那一个。 */
    @Test
    public void theRemainderRotatesInsteadOfPilingUpOnTheFirstTarget() {
        // 10 枚、3 个接受者：base 3、余 1。cursor 依次是 0/1/2，多出来的那枚跟着走。
        assertArrayEquals(new int[] { 4, 3, 3 }, PeWirelessSplit.pe$shares(10, 3, 0));
        assertArrayEquals(new int[] { 3, 4, 3 }, PeWirelessSplit.pe$shares(10, 3, 1));
        assertArrayEquals(new int[] { 3, 3, 4 }, PeWirelessSplit.pe$shares(10, 3, 2));
        // cursor 与目标数不必互质也不会退化：4 个接受者、余 2，每 tick 挪一格。
        assertArrayEquals(new int[] { 3, 3, 2, 2 }, PeWirelessSplit.pe$shares(10, 4, 0));
        assertArrayEquals(new int[] { 2, 3, 3, 2 }, PeWirelessSplit.pe$shares(10, 4, 1));
        assertArrayEquals(new int[] { 2, 2, 3, 3 }, PeWirelessSplit.pe$shares(10, 4, 2));
    }

    /** 九就是这个功能的实际上限：9 个目标分 100 枚 → 11/11/11/11/11/11/11/11/12，余数只有一枚。 */
    @Test
    public void nineTargetsSplitOneHundred() {
        final int[] shares = PeWirelessSplit.pe$shares(100, 9, 0);
        assertEquals(9, shares.length);
        assertEquals(100, sum(shares));
        assertEquals(12, shares[0]);
        for (int i = 1; i < 9; i++) assertEquals(11, shares[i]);
        assertEquals(100, sum(PeWirelessSplit.pe$shares(100, 9, 5)));
    }

    /** 不够分的时候：前 total 个各拿一枚，其余零。份额之和仍然守恒。 */
    @Test
    public void fewerItemsThanTargets() {
        assertArrayEquals(new int[] { 1, 1, 0, 0, 0 }, PeWirelessSplit.pe$shares(2, 5, 0));
        assertArrayEquals(new int[] { 0, 0, 1, 1, 0 }, PeWirelessSplit.pe$shares(2, 5, 2));
    }

    /** 一个目标都不接受（count = 0）：什么都不发，缓存原样留着——调用方拿到的每一份都是 0。 */
    @Test
    public void noAcceptingTargetMovesNothing() {
        assertEquals(0, PeWirelessSplit.pe$shareOf(64, 0, 0, 0));
        assertEquals(0, PeWirelessSplit.pe$shares(64, 0, 0).length);
        assertEquals(0, PeWirelessSplit.pe$shareOf(0, 3, 0, 0));
    }

    /** 份额守恒：任何 total/count/cursor 下，逐份之和恒等于 total（除非一个都不接受）。 */
    @Test
    public void everyShareIsAccountedFor() {
        for (int count = 1; count <= 9; count++) {
            for (int total = 1; total <= 200; total++) {
                for (int cursor = 0; cursor < 14; cursor++) {
                    assertEquals("total=" + total + " count=" + count + " cursor=" + cursor, total,
                        sum(PeWirelessSplit.pe$shares(total, count, cursor)));
                }
            }
        }
    }

    /** 越界的下标答 0，不会把别人的份额算到它头上。 */
    @Test
    public void anIndexOutsideTheAcceptingSetGetsNothing() {
        assertEquals(0, PeWirelessSplit.pe$shareOf(10, 3, -1, 0));
        assertEquals(0, PeWirelessSplit.pe$shareOf(10, 3, 3, 0));
    }

    /** 负数 cursor 也不该把余数算错（端口用的是自增 int，迟早有一天会回到负数那一侧去想，先把行为钉住）。 */
    @Test
    public void aNegativeCursorStillRotates() {
        assertEquals(10, sum(PeWirelessSplit.pe$shares(10, 3, -1)));
        assertEquals(10, sum(PeWirelessSplit.pe$shares(10, 3, Integer.MIN_VALUE)));
    }

    // ---------------------------------------------------------------- 筛选三态

    /** 白名单是默认值，而且<b>空着就什么都不发</b>——这是白名单的语义，不是"空=全过"。 */
    @Test
    public void anEmptyWhitelistSendsNothing() {
        assertEquals("白名单是默认值", PeWirelessSplit.MODE_WHITELIST, PeWirelessSplit.pe$clampMode(-1));
        assertFalse(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_WHITELIST, false));
        assertTrue(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_WHITELIST, true));
    }

    /** 黑名单反过来：空着 = 全发，标了的才不发。 */
    @Test
    public void anEmptyBlacklistSendsEverything() {
        assertTrue(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_BLACKLIST, false));
        assertFalse(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_BLACKLIST, true));
    }

    /** 不过滤：标没标都发。 */
    @Test
    public void noFilterSendsEverything() {
        assertTrue(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_NONE, false));
        assertTrue(PeWirelessSplit.pe$allows(PeWirelessSplit.MODE_NONE, true));
    }

    /** 按钮循环：白 → 黑 → 不过滤 → 白；认不出来的字节落回白名单，而不是停在一个非法值上。 */
    @Test
    public void theButtonCyclesAndClamps() {
        assertEquals(PeWirelessSplit.MODE_BLACKLIST, PeWirelessSplit.pe$nextMode(PeWirelessSplit.MODE_WHITELIST));
        assertEquals(PeWirelessSplit.MODE_NONE, PeWirelessSplit.pe$nextMode(PeWirelessSplit.MODE_BLACKLIST));
        assertEquals(PeWirelessSplit.MODE_WHITELIST, PeWirelessSplit.pe$nextMode(PeWirelessSplit.MODE_NONE));
        // 认不出的档位先夹回白名单（0），所以"下一档"是黑名单——这里钉的是先夹后翻。
        assertEquals(PeWirelessSplit.MODE_BLACKLIST, PeWirelessSplit.pe$nextMode(7));
        assertEquals(PeWirelessSplit.MODE_WHITELIST, PeWirelessSplit.pe$clampMode(99));
        assertEquals(PeWirelessSplit.MODE_NONE, PeWirelessSplit.pe$clampMode(PeWirelessSplit.MODE_NONE));
    }

    private static void assertArrayEquals(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("[" + i + "]", expected[i], actual[i]);
        }
    }
}
