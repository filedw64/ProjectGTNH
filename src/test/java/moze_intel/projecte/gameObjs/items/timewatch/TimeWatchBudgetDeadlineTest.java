package moze_intel.projecte.gameObjs.items.timewatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 注入路径吃自适应预算（<b>2026-11-24 反转</b>）的纯逻辑闸门：预算 -> 截止时刻 -> 「还准不准再跑一轮」。
 *
 * <p><b>为什么要有这个文件。</b>反转前 GT 机器的额外 tick 注入「不吃预算」，于是极速 256 倍就是每 tick
 * 最多 255 次真实 tick 重入（每次含一次 {@code checkRecipe} 全表扫描），一台 1 tick 配方的机器单独就能把
 * MSPT 顶穿。反转后的核心验收点是<b>「预算为 0 时 GT 加速完全不推进」</b>，而那句话在运行期由三处
 * {@code PeTtTimeWatch*} mixin 的循环执行——那些循环要 GT 与 Minecraft 才能跑，普通 JVM 里起不来。
 * 所以把判定本身抽成两个纯函数（{@link TimeWatchPaymentContext#deadlineFor} 与
 * {@link TimeWatchPaymentContext#exhaustedBy}），在这里用假时钟重演同一个循环形状：
 * <b>每轮之前判一次 {@code exhaustedBy(now, deadline)}，为真就 break</b>。</p>
 *
 * <p><b>这些断言不会自己腐烂。</b>每一条都从「截止时刻 = 起点 + 预算」这个定义重新推数，而不是抄一遍
 * 今天的实现输出：</p>
 * <ul>
 * <li>{@code 预算 0 -> 截止时刻 == 起点}，于是<b>第一轮</b>判定就成立、轮数为 0——这就是「不推进」；</li>
 * <li>预算 = k 个步长时轮数<b>恰好</b>是 k（不多一轮、不少一轮），这对上「跑满预算就停」；</li>
 * <li>空闲服务器上玩家仍拿满倍率（255 轮一条不少），证明反转是<b>加刹车、不是封顶</b>；</li>
 * <li>饱和加法：{@code Long.MAX_VALUE} 附近不绕成负数，否则一个早已超支的窗口会变成永不过期。</li>
 * </ul>
 *
 * <p><b>这里不覆盖什么。</b>三处 mixin 是否真的在循环里调了它、注入循环里 break 之后机器有没有被停机、
 * 实际 MSPT 是否被压在目标值以下——都需要 GT 与游戏运行时，本文件一概不断言。</p>
 */
public class TimeWatchBudgetDeadlineTest {

    /** 一轮注入的工作耗时（假时钟的步长，纳秒）。数字本身不重要，只要它是正的常数。 */
    private static final long STEP_NANOS = 1_000L;

    /**
     * 预算为 0（MSPT 已越过目标值）：<b>GT 加速完全不推进</b>，一轮都不跑。
     * <p>
     * 这是本次反转的核心验收点，与方块重放路径的 {@code replayStopped} 同形：重放那边
     * {@code budget == 0} 直接 {@code continue}，一个 {@code updateEntity} 都不调用；注入这边靠
     * 「截止时刻 == 起点」让第一轮判定就为真。
     */
    @Test
    public void zeroBudgetMeansZeroRounds() {
        long start = 1_000_000L;

        assertEquals("预算 0 时截止时刻必须等于起点本身", start, TimeWatchPaymentContext.deadlineFor(start, 0L));
        assertTrue("起点就必须已经到点", TimeWatchPaymentContext.exhaustedBy(start, TimeWatchPaymentContext.deadlineFor(start, 0L)));

        // 极速 256 倍 / 极限开关下最多 255 轮，预算为 0 时一次都不许发生
        assertEquals("预算为 0 时 255 轮的注入循环必须一轮都不跑", 0, roundsWithBudget(start, 0L, 255));
        // 负数预算（上游算错方向时的防御）同样一轮不跑，绝不因为「负预算」反向变成无限窗口
        assertEquals("负预算不得放行", 0, roundsWithBudget(start, -1L, 255));
    }

    /**
     * 预算 = k 个步长时，轮数<b>恰好</b>是 k —— 不多跑一轮（超支），也不少跑一轮（白留预算）。
     */
    @Test
    public void roundsMatchBudgetUpToTheDeadline() {
        long start = 4_000_000L;

        for (int k = 0; k <= 8; k++) {
            assertEquals("预算 = " + k + " 个步长 -> 恰好 " + k + " 轮", k,
                roundsWithBudget(start, k * STEP_NANOS, 255));
        }

        // 到点那一刻（now == deadline）算到点：预算刚好用尽，下一轮不再放行
        long deadline = TimeWatchPaymentContext.deadlineFor(start, 3 * STEP_NANOS);
        assertTrue("now == deadline 算到点", TimeWatchPaymentContext.exhaustedBy(deadline, deadline));
        assertFalse("到点前一纳秒仍可跑一轮", TimeWatchPaymentContext.exhaustedBy(deadline - 1L, deadline));
    }

    /**
     * 反转是<b>加刹车，不是封顶</b>：空闲服务器预算充足时，玩家申请的 255 轮一条不少。
     * <p>
     * 这条断言防止后来者用「给注入路径设个固定轮数上限」来实现同一个目的——那会让面板倍率与实际产能对不上，
     * 而用户裁定的是「服务器吃得住就跑满，吃不住自动降」。
     */
    @Test
    public void generousBudgetStillAllowsTheFullMultiplier() {
        long start = 8_000_000L;

        // 255 轮各花一个步长，预算正好给够
        assertEquals("预算够就该跑满 255 轮（不封顶）", 255, roundsWithBudget(start, 255 * STEP_NANOS, 255));
    }

    /**
     * 窗口开在 {@code nanoTime} 的负数段时（1.7.10 的 JVM 上 {@code nanoTime} 原点任意，可能为负）行为不变：
     * 判据只比较大小，绝不靠「now &gt;= 0」这种巧合。
     */
    @Test
    public void negativeClockOriginBehavesTheSame() {
        long start = -500_000L;

        assertEquals("负起点同样只前进", 3, roundsWithBudget(start, 3 * STEP_NANOS, 255));
        assertEquals("负起点的零预算同样一轮不跑", 0, roundsWithBudget(start, 0L, 255));
    }

    /**
     * 饱和加法：{@code 起点 + 预算} 溢出时钉在 {@code Long.MAX_VALUE}，绝不绕成负数。
     * <p>
     * 绕回负数就是「一个早已超支的窗口永不过期」——注入路径会一路跑到轮数上限，刹车彻底失效。
     */
    @Test
    public void deadlineSaturatesInsteadOfWrappingNegative() {
        long deadline = TimeWatchPaymentContext.deadlineFor(Long.MAX_VALUE - 10L, 1_000L);

        assertEquals("溢出必须钉在 Long.MAX_VALUE", Long.MAX_VALUE, deadline);
        assertFalse("钉住之后仍未到点", TimeWatchPaymentContext.exhaustedBy(Long.MAX_VALUE - 10L, deadline));
        assertTrue("走到上限就到点", TimeWatchPaymentContext.exhaustedBy(Long.MAX_VALUE, deadline));
    }

    /**
     * 用假时钟重演三处 mixin 注入循环的形状：<b>每轮之前判一次截止时刻，到点就 break</b>。
     *
     * @param startNanos  窗口开始的时刻（{@code System.nanoTime()}）
     * @param budgetNanos 本轮自适应预算（纳秒）；{@code <= 0} 表示 MSPT 已越过目标值
     * @param maxRounds   幂级上限（倍率 - 1，极限开关下最多 255）
     * @return 真正跑成的轮数
     */
    private static int roundsWithBudget(long startNanos, long budgetNanos, int maxRounds) {
        long deadline = TimeWatchPaymentContext.deadlineFor(startNanos, budgetNanos);
        long now = startNanos;
        int done = 0;

        for (int i = 0; i < maxRounds; i++) {
            if (TimeWatchPaymentContext.exhaustedBy(now, deadline)) break;

            done++;
            now += STEP_NANOS;
        }

        return done;
    }
}
