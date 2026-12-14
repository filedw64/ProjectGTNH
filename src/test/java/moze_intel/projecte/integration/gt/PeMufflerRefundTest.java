package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 角色 7（消声仓）v4-b 的纯算术：三档减污/概率/返还率，以及掷骰与逐类型取整的边界。
 *
 * <p><b>为什么这些用例能跑在无游戏环境的 JVM 里。</b>被测类 {@link PeMufflerRefund} 一个 Forge/GT 类型都不 import：
 * 没有 {@code ItemStack}、没有 {@code XSTR}、没有注册表。随机源是<b>传进来的点数</b>，所以"1% 命中率"这件事在这里
 * 是可判定的，而不是等进游戏撞运气（同 {@code PeAirIntakeRulesTest} 的分工）。</p>
 *
 * <p><b>本文件覆盖的三层。</b>B 阶段钉住的是<b>三档常量之间的比例关系</b>与三个纯函数的主路径/边界；C 补上
 * <b>多类型</b>（逐类型 floor ≠ 合计后 floor，{@link PeMufflerRefund#pe$refundAll(long[], int)} 是那条语义的实现）、
 * <b>大并行</b>（2³¹ × 64 的 long 算术，超过 {@code Integer.MAX_VALUE} 的返还款）与<b>只发整件</b>
 * （余数丢弃、不跨批累计）。断言里的十进制字面量是规格本身（PLAN §0.0 HOLD 1 v4-b），改它们等于改需求，不要为了
 * "让它绿"而改。</p>
 */
public class PeMufflerRefundTest {

    // ---------------------------------------------------------------- 分母与三档常数

    /** 两套分母不能混：减污/返还是千分比，概率是万分比。 */
    @Test
    public void denominatorsArePermilleAndPermyriad() {
        assertEquals(1000, PeMufflerRefund.PE_PERMILLE);
        assertEquals(10000, PeMufflerRefund.PE_PERMYRIAD);
    }

    /** 减污三档就是规格里的 75% / 87.5% / 100%，父默认 -1 = 用 GT 档位公式。 */
    @Test
    public void reductionPermillesAreTheSpecNumbers() {
        assertEquals(-1, PeMufflerRefund.PE_REDUCE_PERMILLE_PARENT);
        assertEquals(750, PeMufflerRefund.PE_REDUCE_PERMILLE_DARK);
        assertEquals(875, PeMufflerRefund.PE_REDUCE_PERMILLE_RED);
        assertEquals(1000, PeMufflerRefund.PE_REDUCE_PERMILLE_PAN);
    }

    /** 概率三档就是 1% / 2.5% / 5%，默认 0 = 永不命中。 */
    @Test
    public void chancePermyriadsAreTheSpecNumbers() {
        assertEquals(0, PeMufflerRefund.PE_CHANCE_PERMYRIAD_OFF);
        assertEquals(100, PeMufflerRefund.PE_CHANCE_PERMYRIAD_DARK);
        assertEquals(250, PeMufflerRefund.PE_CHANCE_PERMYRIAD_RED);
        assertEquals(500, PeMufflerRefund.PE_CHANCE_PERMYRIAD_PAN);
        // 1% = 100/10000，2.5% = 250/10000，5% = 500/10000：三档正好成 1:2.5:5 的比例（整数关系）。
        assertEquals(PeMufflerRefund.PE_CHANCE_PERMYRIAD_DARK * 5, PeMufflerRefund.PE_CHANCE_PERMYRIAD_PAN);
    }

    /** 返还率三档就是 0.1% / 0.5% / 1%，默认 0 = 不返还（千分比：1 / 5 / 10）。 */
    @Test
    public void refundPermillesAreTheSpecNumbers() {
        assertEquals(0, PeMufflerRefund.PE_REFUND_PERMILLE_OFF);
        assertEquals(1, PeMufflerRefund.PE_REFUND_PERMILLE_DARK);
        assertEquals(5, PeMufflerRefund.PE_REFUND_PERMILLE_RED);
        assertEquals(10, PeMufflerRefund.PE_REFUND_PERMILLE_PAN);
        // 0.1% / 0.5% / 1%：泛银河正好是暗物质的十倍，红物质是五倍。
        assertEquals(PeMufflerRefund.PE_REFUND_PERMILLE_DARK * 10, PeMufflerRefund.PE_REFUND_PERMILLE_PAN);
        assertEquals(PeMufflerRefund.PE_REFUND_PERMILLE_DARK * 5, PeMufflerRefund.PE_REFUND_PERMILLE_RED);
    }

    // ---------------------------------------------------------------- 掷骰（pe$triggered）

    /** 1% 那一档的边界：roll=0 命中、99 命中、100 不命中（区间是 [0, chance)）。 */
    @Test
    public void triggerBoundariesForOnePercent() {
        final int chance = PeMufflerRefund.PE_CHANCE_PERMYRIAD_DARK;
        assertTrue(PeMufflerRefund.pe$triggered(0, chance));
        assertTrue(PeMufflerRefund.pe$triggered(99, chance));
        assertFalse(PeMufflerRefund.pe$triggered(100, chance));
        assertFalse(PeMufflerRefund.pe$triggered(9999, chance));
    }

    /** 2.5% 与 5% 那一档用同一套边界：chance-1 命中、chance 不命中。 */
    @Test
    public void triggerBoundariesForTheOtherTiers() {
        assertTrue(PeMufflerRefund.pe$triggered(249, PeMufflerRefund.PE_CHANCE_PERMYRIAD_RED));
        assertFalse(PeMufflerRefund.pe$triggered(250, PeMufflerRefund.PE_CHANCE_PERMYRIAD_RED));
        assertTrue(PeMufflerRefund.pe$triggered(499, PeMufflerRefund.PE_CHANCE_PERMYRIAD_PAN));
        assertFalse(PeMufflerRefund.pe$triggered(500, PeMufflerRefund.PE_CHANCE_PERMYRIAD_PAN));
    }

    /** 关掉（0‰/0‱）恒不命中；大于等于分母在调试开关里等于"必中"；负点数当"没有骰子"。 */
    @Test
    public void triggerDegenerateInputs() {
        assertFalse(PeMufflerRefund.pe$triggered(0, PeMufflerRefund.PE_CHANCE_PERMYRIAD_OFF));
        assertFalse(PeMufflerRefund.pe$triggered(5000, -1));
        assertTrue(PeMufflerRefund.pe$triggered(0, PeMufflerRefund.PE_PERMYRIAD));
        assertTrue(PeMufflerRefund.pe$triggered(0, PeMufflerRefund.PE_PERMYRIAD + 1));
        assertFalse(PeMufflerRefund.pe$triggered(-1, PeMufflerRefund.PE_CHANCE_PERMYRIAD_DARK));
    }

    /** 调试用的点数源必须落在 [0, PE_PERMYRIAD)：它是"一次掷骰"的形状，不是第二个概率表。 */
    @Test
    public void rollStaysInsideThePerMyriadRange() {
        for (int i = 0; i < 1000; i++) {
            final int roll = PeMufflerRefund.pe$rollPermyriad();
            assertTrue(roll >= 0);
            assertTrue(roll < PeMufflerRefund.PE_PERMYRIAD);
        }
    }

    // ---------------------------------------------------------------- 返还量（pe$refund）

    /** 逐类型向下取整、余数丢弃：暗物质 0.1% 下 999 枚只返 0，1000 枚才返 1。 */
    @Test
    public void refundTruncatesPerType() {
        final int permille = PeMufflerRefund.PE_REFUND_PERMILLE_DARK; // 1‰ = 0.1%
        assertEquals(0L, PeMufflerRefund.pe$refund(999L, permille));
        assertEquals(1L, PeMufflerRefund.pe$refund(1000L, permille));
        assertEquals(1L, PeMufflerRefund.pe$refund(1999L, permille));
        assertEquals(2L, PeMufflerRefund.pe$refund(2000L, permille));
    }

    /** 零消耗与零返还率都答 0：不记账、不掉地、下次重新掷骰的语义从这里开始。 */
    @Test
    public void refundIsZeroForNothingConsumedOrNoRate() {
        assertEquals(0L, PeMufflerRefund.pe$refund(0L, PeMufflerRefund.PE_REFUND_PERMILLE_PAN));
        assertEquals(0L, PeMufflerRefund.pe$refund(1234567L, PeMufflerRefund.PE_REFUND_PERMILLE_OFF));
    }

    /**
     * <b>floor 语义</b>而不是向零截断：负消耗（真实路径不会出现，但语义必须唯一）向下取整。
     * {@code -50 × 10 / 1000 = -0.5 → -1}，而 {@code /} 会给出 0。
     */
    @Test
    public void refundUsesFloorDivision() {
        assertEquals(-1L, PeMufflerRefund.pe$refund(-50L, PeMufflerRefund.PE_REFUND_PERMILLE_DARK));
        assertEquals(-1L, PeMufflerRefund.pe$refund(-1000L, PeMufflerRefund.PE_REFUND_PERMILLE_DARK));
    }

    /** 2³¹ 并行 × 64 份输入下乘法不能溢出 int：返还算在 long 里（结果本身钉住，不靠"看上去很大"）。 */
    @Test
    public void refundSurvivesHugeBatches() {
        final long batch = (1L << 31) * 64L; // 137,438,953,472 - already far outside int
        assertTrue(batch > Integer.MAX_VALUE);
        final long refund = PeMufflerRefund.pe$refund(batch, PeMufflerRefund.PE_REFUND_PERMILLE_PAN); // 10‰ = 1%
        assertEquals(batch / 100L, refund);
        // 再大一个量级，返还款本身也越过 int：这条用例专门拦"中间步骤被悄悄转成 int"的写法。
        final long huge = 1L << 40; // 1,099,511,627,776
        assertTrue(PeMufflerRefund.pe$refund(huge, PeMufflerRefund.PE_REFUND_PERMILLE_PAN) > Integer.MAX_VALUE);
    }

    // ---------------------------------------------------------------- 多类型：逐类型取整（pe$refundAll）

    /**
     * <b>逐类型 floor ≠ 合计后 floor。</b>三类各 1500 枚、返还 1‰：逐类型是 1 + 1 + 1 = 3，合计 4500 枚取整是 4。
     * 规格只认前者（"逐物品类型向下取整、余数丢弃、不跨批累计"），所以 4 就是那一类错误实现的指纹。
     */
    @Test
    public void refundPerTypeBeatsOneRoundingOfTheTotal() {
        final long[] consumed = { 1500L, 1500L, 1500L };
        final int permille = PeMufflerRefund.PE_REFUND_PERMILLE_DARK; // 1‰
        final long[] refunds = PeMufflerRefund.pe$refundAll(consumed, permille);
        assertArrayEquals("per-type floor", new long[] { 1L, 1L, 1L }, refunds);
        long summed = 0L;
        for (long refund : refunds) summed += refund;
        assertEquals(3L, summed);
        assertTrue(summed < PeMufflerRefund.pe$refund(4500L, permille));
    }

    /** {@code pe$refundAll} 就是逐项调用 {@code pe$refund} 的批量形状：没有第二条规则、也没有顺序依赖。 */
    @Test
    public void refundAllMatchesOneCallPerType() {
        final long[] consumed = { 0L, 999L, 1000L, 1999L, (1L << 31) * 64L };
        final int[] rates = { PeMufflerRefund.PE_REFUND_PERMILLE_DARK, PeMufflerRefund.PE_REFUND_PERMILLE_RED,
            PeMufflerRefund.PE_REFUND_PERMILLE_PAN, PeMufflerRefund.PE_REFUND_PERMILLE_OFF };
        for (int permille : rates) {
            final long[] batched = PeMufflerRefund.pe$refundAll(consumed, permille);
            assertEquals(consumed.length, batched.length);
            for (int i = 0; i < consumed.length; i++) {
                assertEquals(PeMufflerRefund.pe$refund(consumed[i], permille), batched[i]);
            }
        }
        // 空批次/缺批次都答"可以 foreach 的空数组"，调用方不必再判 null。
        assertEquals(0, PeMufflerRefund.pe$refundAll(null, PeMufflerRefund.PE_REFUND_PERMILLE_PAN).length);
        assertEquals(0, PeMufflerRefund.pe$refundAll(new long[0], PeMufflerRefund.PE_REFUND_PERMILLE_PAN).length);
    }

    /** 大并行 × 多类型：每一项都在 long 里算，合计也还在 long 里（三类各 2³¹ × 64 枚、1% 档）。 */
    @Test
    public void refundAllSurvivesHugeMultiTypeBatches() {
        final long batch = (1L << 31) * 64L;
        final long[] consumed = { batch, batch, batch };
        final long[] refunds = PeMufflerRefund.pe$refundAll(consumed, PeMufflerRefund.PE_REFUND_PERMILLE_PAN);
        assertArrayEquals("huge batch per type", new long[] { batch / 100L, batch / 100L, batch / 100L }, refunds);
        // 再大一个量级，单项返还款本身也越过 int：multi-type 的批量形状同样不能把中间步骤截成 int。
        final long huge = 1L << 40;
        final long[] wide = PeMufflerRefund.pe$refundAll(new long[] { huge, huge }, PeMufflerRefund.PE_REFUND_PERMILLE_PAN);
        assertEquals(huge / 100L, wide[0]);
        assertTrue(wide[0] > Integer.MAX_VALUE);
    }

    // ---------------------------------------------------------------- 只发整件：余数丢弃、不跨批累计

    /**
     * <b>余数不进下一批。</b>1999 枚在 1‰ 档只发 1 件（余 999 枚丢弃）；同样的两批各自取整还是 1 + 1 = 2，而不是
     * 3——累计账本正是 v4-b 取消的东西（PLAN §0.0 HOLD 1 第 3 条"不需要账本类"）。
     */
    @Test
    public void refundDropsRemainderAndNeverCarriesItToTheNextBatch() {
        final int permille = PeMufflerRefund.PE_REFUND_PERMILLE_DARK; // 1‰
        final long once = PeMufflerRefund.pe$refund(1999L, permille);
        assertEquals(1L, once);
        final long[] twoBatches = PeMufflerRefund.pe$refundAll(new long[] { 1999L, 1999L }, permille);
        assertArrayEquals("no cross-batch carry", new long[] { 1L, 1L }, twoBatches);
        assertEquals(2L, twoBatches[0] + twoBatches[1]);
        // 若跨批累计，3998 枚会凑出 3 件：这条断言就是那个错误实现的指纹。
        assertTrue(twoBatches[0] + twoBatches[1] < PeMufflerRefund.pe$refund(3998L, permille));
        // 一件都凑不齐的批次发 0 件，且不改动下一批的答案。
        assertEquals(0L, PeMufflerRefund.pe$refund(999L, permille));
        assertEquals(1L, PeMufflerRefund.pe$refund(1000L, permille));
    }

    // ---------------------------------------------------------------- 减污（pe$applyReduction）

    /** 减污返回的是<b>还排出去多少</b>：10000 在 75% 档变 2500、87.5% 档变 1250、100% 档变 0。 */
    @Test
    public void reductionReturnsWhatIsStillEmitted() {
        assertEquals(2500, PeMufflerRefund.pe$applyReduction(10000, PeMufflerRefund.PE_REDUCE_PERMILLE_DARK));
        assertEquals(1250, PeMufflerRefund.pe$applyReduction(10000, PeMufflerRefund.PE_REDUCE_PERMILLE_RED));
        assertEquals(0, PeMufflerRefund.pe$applyReduction(10000, PeMufflerRefund.PE_REDUCE_PERMILLE_PAN));
    }

    /** 截断（不是四舍五入）：9999 在 87.5% 档变 1249；0 消耗恒 0；父默认 -1 原样返回。 */
    @Test
    public void reductionTruncatesAndPassesThroughTheParentSentinel() {
        assertEquals(1249, PeMufflerRefund.pe$applyReduction(9999, PeMufflerRefund.PE_REDUCE_PERMILLE_RED));
        assertEquals(0, PeMufflerRefund.pe$applyReduction(0, PeMufflerRefund.PE_REDUCE_PERMILLE_RED));
        assertEquals(12345, PeMufflerRefund.pe$applyReduction(12345, PeMufflerRefund.PE_REDUCE_PERMILLE_PARENT));
    }

    /** 大于 1000 的比例按"全减干净"收拾，绝不产生负排放（负数会让 GT 倒着清污染）。 */
    @Test
    public void reductionNeverGoesNegative() {
        assertEquals(0, PeMufflerRefund.pe$applyReduction(10000, 1500));
        assertEquals(0, PeMufflerRefund.pe$applyReduction(1, PeMufflerRefund.PE_REDUCE_PERMILLE_PAN));
    }
}
