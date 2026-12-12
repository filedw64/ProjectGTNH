package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Objects;

import org.junit.Test;

/**
 * 仓室 61/62 宿主侧的纯算术与判定，逐条钉住 {@link PeBioVatHost}。
 *
 * <p>本文件刻意不构造任何 GT 对象，也不碰任何 mixin 类：{@link PeBioVatHost#scaledFluids}、{@link PeBioVatHost#cultureMatches}
 * 这些被注入体和测试共同调用的方法只接受 {@code int} / {@code long} / 任意 {@code T}，所以这里的每一条断言断的都是
 * 机器运行时真正走的那段代码，不是它的一份改写。需要 {@code GTRecipe} / {@code FluidStack} 的封装
 * （{@code multipliedCopy} / {@code multiplierOf}）只是把 {@link PeBioVatHost#scaledFluids} 的结果抄进一份
 * {@code copy()}，算术本身在这里已经全部覆盖。</p>
 */
public class PeBioVatHostTest {

    // ------------------------------------------------------------ 仲裁：两块同场时谁说了算

    /**
     * 仲裁只有一处实现（{@link PeBioVatMode#strongest}），这里把 3×3 的组合全跑一遍。
     *
     * <p>要求：HEAVEN 压过 BIOSPHERE，NONE 输给两者，{@code null} 等价于 NONE，且交换律成立——两块仓室谁先被问到
     * 都不影响结果，这正是"两块同场时不需要互相找到对方"的前提。</p>
     */
    @Test
    public void arbitrationCoversEveryCombination() {
        final PeBioVatMode[] modes = { PeBioVatMode.NONE, PeBioVatMode.BIOSPHERE, PeBioVatMode.HEAVEN };
        for (int i = 0; i < modes.length; i++) {
            for (int j = 0; j < modes.length; j++) {
                final PeBioVatMode strongest = PeBioVatMode.strongest(modes[i], modes[j]);
                assertEquals("commutative for " + modes[i] + "/" + modes[j], strongest,
                    PeBioVatMode.strongest(modes[j], modes[i]));
                assertEquals("idempotent for " + modes[i], modes[i], PeBioVatMode.strongest(modes[i], modes[i]));
                assertTrue("never weaker than either operand", strongest.ordinal() >= modes[i].ordinal()
                    && strongest.ordinal() >= modes[j].ordinal());
            }
        }
        // 唯一真正需要钉死的两格：HEAVEN 压过 BIOSPHERE，且谁在前都一样。
        assertEquals(PeBioVatMode.HEAVEN, PeBioVatMode.strongest(PeBioVatMode.HEAVEN, PeBioVatMode.BIOSPHERE));
        assertEquals(PeBioVatMode.HEAVEN, PeBioVatMode.strongest(PeBioVatMode.BIOSPHERE, PeBioVatMode.HEAVEN));
        // null 等价于 NONE：没有仓室的那一侧不参与仲裁。
        assertEquals(PeBioVatMode.NONE, PeBioVatMode.strongest(null, null));
        assertEquals(PeBioVatMode.BIOSPHERE, PeBioVatMode.strongest(null, PeBioVatMode.BIOSPHERE));
        assertEquals(PeBioVatMode.HEAVEN, PeBioVatMode.strongest(PeBioVatMode.HEAVEN, null));
    }

    // ------------------------------------------------------------ 倍率：两侧的倍率与上限

    /** 生物圈两个侧面都是 1001；天国计划摄入 1 倍、产出 1001 倍；没有仓室时两侧都是 1。 */
    @Test
    public void factorsMatchTheTwoRows() {
        assertEquals(1, PeBioVatHost.inputFactor(PeBioVatMode.NONE));
        assertEquals(1, PeBioVatHost.outputFactor(PeBioVatMode.NONE));

        assertEquals(PeBioVatHost.MAX_MULTIPLIER, PeBioVatHost.inputFactor(PeBioVatMode.BIOSPHERE));
        assertEquals(PeBioVatHost.MAX_MULTIPLIER, PeBioVatHost.outputFactor(PeBioVatMode.BIOSPHERE));

        assertEquals(1, PeBioVatHost.inputFactor(PeBioVatMode.HEAVEN));
        assertEquals(PeBioVatHost.MAX_MULTIPLIER, PeBioVatHost.outputFactor(PeBioVatMode.HEAVEN));

        // 1001 的出处：Configuration.Multiblocks.bioVatMaxParallelBonus (1000) + calcMod 的 +1。
        assertEquals(1001, PeBioVatHost.MAX_MULTIPLIER);
    }

    /** 1001 顶格与 {@code int} 溢出：负数一旦流进 {@code amount}，GT 会把它当"输入充足"而白产出。 */
    @Test
    public void scaleAmountSaturatesInsteadOfOverflowing() {
        assertEquals(0, PeBioVatHost.scaleAmount(0, PeBioVatHost.MAX_MULTIPLIER));
        assertEquals(1001, PeBioVatHost.scaleAmount(1, PeBioVatHost.MAX_MULTIPLIER));
        assertEquals(1_001_000, PeBioVatHost.scaleAmount(1000, 1001));

        // 顶格的那一格仍然精确：2145338 × 1001 = 2147483338，离 Integer.MAX_VALUE 只差 309。
        assertEquals(2_147_483_338, PeBioVatHost.scaleAmount(2_145_338, PeBioVatHost.MAX_MULTIPLIER));
        // 再大一格就差 692 装不下（2145339 × 1001 = 2147484339），必须钳住而不是变成负数。
        assertEquals(Integer.MAX_VALUE, PeBioVatHost.scaleAmount(2_145_339, PeBioVatHost.MAX_MULTIPLIER));
        assertEquals(Integer.MAX_VALUE, PeBioVatHost.scaleAmount(Integer.MAX_VALUE, 1001));
        assertTrue(PeBioVatHost.scaleAmount(Integer.MAX_VALUE, 1001) > 0);

        // 倍率 1 与负数倍率都不该改动原值；负数基数是调用方的 bug，原样返回而不是放成大正数。
        assertEquals(777, PeBioVatHost.scaleAmount(777, 1));
        assertEquals(777, PeBioVatHost.scaleAmount(777, 0));
        assertEquals(-5, PeBioVatHost.scaleAmount(-5, 1001));
    }

    /** 付不起 1001 份时按 {@code available / perUnit} 结算，下限 1：不停机、也不空转。 */
    @Test
    public void payableMultiplierClampsToWhatIsAffordable() {
        // 付得起：顶格 1001。
        assertEquals(1001, PeBioVatHost.payableMultiplier(1001, 1_000_000L, 1));
        assertEquals(1001, PeBioVatHost.payableMultiplier(1001, 1001L, 1));
        // 刚好差一份：按实际可用钳。
        assertEquals(1000, PeBioVatHost.payableMultiplier(1001, 1000L, 1));
        assertEquals(500, PeBioVatHost.payableMultiplier(1001, 1000L, 2));
        // 一份都不够，但还有一点：下限 1（不是在 0 上跑一炉）。
        assertEquals(1, PeBioVatHost.payableMultiplier(1001, 1L, 2));
        assertEquals(1, PeBioVatHost.payableMultiplier(1001, 0L, 2));
        assertEquals(1, PeBioVatHost.payableMultiplier(1001, -5L, 2));
        // 每份不要流体：没有可付的概念，目标就是答案。
        assertEquals(1001, PeBioVatHost.payableMultiplier(1001, 0L, 0));
        assertEquals(1001, PeBioVatHost.payableMultiplier(1001, 7L, 0));
        // 目标本来就不放大。
        assertEquals(1, PeBioVatHost.payableMultiplier(1, 0L, 1));
        assertEquals(1, PeBioVatHost.payableMultiplier(0, 0L, 1));
        // 大数不溢出：available 是 long，perUnit 是 int。
        assertEquals(1001, PeBioVatHost.payableMultiplier(1001, Long.MAX_VALUE, Integer.MAX_VALUE));
    }

    /** 两个侧面的整份结算：生物圈双 1001、天国计划 1/1001、没有仓室时原样。 */
    @Test
    public void scaledFluidsAppliesTheRightSideFactors() {
        // 生物圈：输入与输出都是 ×1001。
        PeBioVatHost.Fluids biosphere = PeBioVatHost.scaledFluids(PeBioVatMode.BIOSPHERE, 100, 50, 1_000_000L, 100);
        assertEquals(100_100, biosphere.input());
        assertEquals(50_050, biosphere.output());
        assertEquals(1001, biosphere.multiplier());

        // 天国计划：摄入不动，产出 ×1001。
        PeBioVatHost.Fluids heaven = PeBioVatHost.scaledFluids(PeBioVatMode.HEAVEN, 100, 50, 1_000_000L, 100);
        assertEquals(100, heaven.input());
        assertEquals(50_050, heaven.output());
        assertEquals(1001, heaven.multiplier());

        // 没有仓室：逐字原样，注入体在它身上根本不会走到这里。
        PeBioVatHost.Fluids none = PeBioVatHost.scaledFluids(PeBioVatMode.NONE, 100, 50, 1_000_000L, 100);
        assertEquals(100, none.input());
        assertEquals(50, none.output());
        assertEquals(1, none.multiplier());

        // 生物圈付不起：两个侧面一起按同一个倍率降级（一份配方只有一个倍数）。
        PeBioVatHost.Fluids poor = PeBioVatHost.scaledFluids(PeBioVatMode.BIOSPHERE, 100, 50, 250L, 100);
        assertEquals(2, poor.multiplier());
        assertEquals(200, poor.input());
        assertEquals(100, poor.output());

        // 一份都付不起：下限 1，机器照常跑一炉而不是停在 0。
        PeBioVatHost.Fluids broke = PeBioVatHost.scaledFluids(PeBioVatMode.BIOSPHERE, 100, 50, 0L, 100);
        assertEquals(1, broke.multiplier());
        assertEquals(100, broke.input());
        assertEquals(50, broke.output());

        // 天国计划不付 1001 份输入，所以 available=0 也照样 1001 产出。
        PeBioVatHost.Fluids heavenBroke = PeBioVatHost.scaledFluids(PeBioVatMode.HEAVEN, 100, 50, 0L, 100);
        assertEquals(100, heavenBroke.input());
        assertEquals(50_050, heavenBroke.output());
    }

    /** 溢出边界走完整条结算：输入量已经顶到 int 时，生物圈的两个侧面都必须饱和而不是翻负。 */
    @Test
    public void scaledFluidsSaturatesAtTheIntCeiling() {
        final PeBioVatHost.Fluids plan =
            PeBioVatHost.scaledFluids(PeBioVatMode.BIOSPHERE, Integer.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE, 1);
        assertEquals(1001, plan.multiplier());
        assertEquals(Integer.MAX_VALUE, plan.input());
        assertEquals(Integer.MAX_VALUE, plan.output());
        assertTrue(plan.input() > 0 && plan.output() > 0);

        final PeBioVatHost.Fluids heaven =
            PeBioVatHost.scaledFluids(PeBioVatMode.HEAVEN, Integer.MAX_VALUE, Integer.MAX_VALUE, 0L, 1);
        assertEquals(Integer.MAX_VALUE, heaven.input());
        assertEquals(Integer.MAX_VALUE, heaven.output());
    }

    // ------------------------------------------------------------ 培养皿：4 格 ∪ 控制器槽

    /** 四个虚拟格与控制器槽是同一张候选表；配方挑中任意一个都算匹配。 */
    @Test
    public void cultureMatchesEveryDishAndTheControllerSlot() {
        final String[] dishes = { "alpha", "beta", null, "delta" };
        final java.util.function.BiPredicate<String, String> same = Objects::equals;

        // 四个虚拟格（含落在空格上的 null）。
        assertTrue(PeBioVatHost.cultureMatches(dishes, "controller", "alpha", same));
        assertTrue(PeBioVatHost.cultureMatches(dishes, "controller", "beta", same));
        assertTrue(PeBioVatHost.cultureMatches(dishes, "controller", "delta", same));
        // 控制器槽仍然算数：仓室 62 的四个虚拟格是"另外几个"，不是替代品。
        assertTrue(PeBioVatHost.cultureMatches(dishes, "controller", "controller", same));
        // 谁都没有的那个不匹配。
        assertFalse(PeBioVatHost.cultureMatches(dishes, "controller", "gamma", same));
        // 一个虚拟格都没挑时，控制器槽独自成立。
        assertTrue(PeBioVatHost.cultureMatches(null, "controller", "controller", same));
        assertFalse(PeBioVatHost.cultureMatches(null, "controller", "alpha", same));
        // 双方都是 null：GT 的 areStacksEqualOrNull 答 true，这里必须同答 true（"配方不挑、机器也没有"）。
        assertTrue(PeBioVatHost.cultureMatches(new String[] { null, null, null, null }, null, null, same));
        // 配方不挑培养皿时，机器手上有什么都不该成为拒绝的理由。
        assertTrue(PeBioVatHost.cultureMatches(dishes, "controller", null, same));
        assertTrue(PeBioVatHost.cultureMatches(null, null, null, same));
        // 红物质方块给的是长度 0 的数组（它那一行没有虚拟格），所以"随手按下标读"会挂：这里必须仍然只看控制器槽。
        assertTrue(PeBioVatHost.cultureMatches(new String[0], "controller", "controller", same));
        assertFalse(PeBioVatHost.cultureMatches(new String[0], "controller", "alpha", same));
        assertTrue(PeBioVatHost.cultureMatches(new String[0], null, null, same));
    }

    /**
     * 候选表：虚拟格在前、控制器槽在后，空格被丢掉，重复的不出现两次。
     *
     * <p>只断"没有任何培养皿"这一格：控制器槽永远进候选表一次（它是 {@code specialSlotItem}，配方检索原生就只用它一个），
     * 所以空结构下答案是长度 1 的 {@code {null}}——查询会原样退回原生那次 {@code specialSlot(null)}。其余组合需要真正构造
     * {@code ItemStack}，而那要在测试里拉起物品注册表，代价与收益不成比例；并集与去重的语义已经由
     * {@link #cultureMatchesEveryDishAndTheControllerSlot} 用 {@code String} 覆盖。</p>
     */
    @Test
    public void cultureCandidatesKeepsTheControllerSlotEvenWhenEmpty() {
        final net.minecraft.item.ItemStack[] candidates = PeBioVatHost.cultureCandidates(null, null);
        assertEquals(1, candidates.length);
        assertEquals(null, candidates[0]);
        // 长度 0 的虚拟格（红物质方块那一行的形状）同样只产出控制器槽这一项，不会越界。
        final net.minecraft.item.ItemStack[] fromEmpty = PeBioVatHost
            .cultureCandidates(new net.minecraft.item.ItemStack[0], null);
        assertEquals(1, fromEmpty.length);
        assertEquals(null, fromEmpty[0]);
    }

    // ------------------------------------------------------------ 扣料：只有天国计划不扣物品

    /** 生物圈照常扣料（它只改倍率与放射量），天国计划的 NC / 催化剂一件不动。 */
    @Test
    public void onlyHeavenSparesItemInputs() {
        assertTrue(PeBioVatHost.consumesItems(PeBioVatMode.NONE));
        assertTrue(PeBioVatHost.consumesItems(PeBioVatMode.BIOSPHERE));
        assertFalse(PeBioVatHost.consumesItems(PeBioVatMode.HEAVEN));
    }
}
