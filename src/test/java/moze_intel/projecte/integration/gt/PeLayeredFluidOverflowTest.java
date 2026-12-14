package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import moze_intel.projecte.integration.gt.PePetrochemicalTables.Recipe;

/**
 * "哪些下标没有层"这一个纯函数：四个蒸馏塔宿主的注入体都只调它，所以这里断的就是那四份注入的全部算术。
 *
 * <p><b>为什么全是原始类型。</b>本仓库的 JUnit JVM 里没有 Forge 注册表，构造 {@code FluidStack} 或让
 * {@code MTEHatchOutput} 参与判定的那一层跑不起来（见 {@code PeHotIngotConversionTest:22-27}）；被测的是
 * {@code int} 上的下标集合，投递那一层（在层列表里找端口、{@code fill}）只能在游戏内验。</p>
 */
public class PeLayeredFluidOverflowTest {

    /** 油料行最宽的一条配方：15 条声明产物 + 润滑油 = 16 个流体产物。 */
    private static final int SIXTEEN = 16;

    /** 全模块最宽的一条：木化行 17 条声明产物 + 0 条润滑油（见 {@code PePetrochemical.PE_MAX_FLUID_OUTPUTS}）。 */
    private static final int SEVENTEEN = 17;

    /** 蒸馏塔族的层数上界：12 层（{@code MTEDistillationTower.checkMachine} 的 {@code mHeight < 12}）。 */
    private static final int TWELVE = 12;

    /** 层数够：一个下标都不超出，而且不分配（返回同一个空数组）。 */
    @Test public void layersCoveringEveryFluidLeaveNothingOver() {
        assertEquals(0, PeLayeredFluidOverflow.extras(SIXTEEN, SIXTEEN).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(SIXTEEN, SEVENTEEN).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(SEVENTEEN, SEVENTEEN).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(SIXTEEN - 1, 15).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(5, TWELVE).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(1, 1).length);
        assertArrayEquals(new int[0], PeLayeredFluidOverflow.extras(SIXTEEN, SIXTEEN));
    }

    /** 验收场景：16 / 17 个流体、12 层的塔 —— 超出的正好是最后几个下标，不是一个区间近似。 */
    @Test public void sixteenFluidsOnTwelveLayersLeaveTheLastFour() {
        assertArrayEquals(new int[] { 12, 13, 14, 15 }, PeLayeredFluidOverflow.extras(SIXTEEN, TWELVE));
        // 木化行 17 个流体：超出的是最后五个。
        assertArrayEquals(new int[] { 12, 13, 14, 15, 16 }, PeLayeredFluidOverflow.extras(SEVENTEEN, TWELVE));
        // 红物质第 1 条是 14 条声明产物 + 润滑油 = 15 个流体：超出的是最后三个。
        assertArrayEquals(new int[] { 12, 13, 14 }, PeLayeredFluidOverflow.extras(SIXTEEN - 1, TWELVE));
        // 11 层（原生蒸馏塔表的上界 maxIO(...,11)）时，16 个流体超出五个。
        assertArrayEquals(new int[] { 11, 12, 13, 14, 15 }, PeLayeredFluidOverflow.extras(SIXTEEN, 11));
    }

    /** 0 层：全部下标都没有层 —— 但那时层列表里也不可能有端口，{@code deliver} 会在找端口那一步原样返回。 */
    @Test public void zeroLayersLeaveEveryIndexOver() {
        final int[] all = PeLayeredFluidOverflow.extras(3, 0);
        assertArrayEquals(new int[] { 0, 1, 2 }, all);
        assertEquals(SIXTEEN, PeLayeredFluidOverflow.extras(SIXTEEN, 0).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(0, 0).length);
        // 负的层数按 0 处理：同样全部超出，绝不出现负下标。
        assertArrayEquals(new int[] { 0, 1 }, PeLayeredFluidOverflow.extras(2, -7));
    }

    /** 没有流体就没有下标；负数同理。 */
    @Test public void noFluidsMeansNoIndices() {
        assertEquals(0, PeLayeredFluidOverflow.extras(0, 5).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(0, 0).length);
        assertEquals(0, PeLayeredFluidOverflow.extras(-3, TWELVE).length);
    }

    /** 定义的边界：每个下标都 >= 层数、< 流体数，长度正好是 {@code fluidCount - layerCount}，且严格递增。 */
    @Test public void everyIndexIsAValidTailAndTheCountIsTheDifference() {
        for (int fluids = 0; fluids <= 20; fluids++) {
            for (int layers = 0; layers <= 20; layers++) {
                final int[] extra = PeLayeredFluidOverflow.extras(fluids, layers);
                final int covered = Math.min(layers, fluids);
                assertEquals("count for " + fluids + "/" + layers, fluids - covered, extra.length);
                for (int i = 0; i < extra.length; i++) {
                    assertEquals("index " + i + " of " + fluids + "/" + layers, covered + i, extra[i]);
                    assertTrue(extra[i] >= layers);
                    assertTrue(extra[i] < fluids);
                }
            }
        }
    }

    /** 把十八条配方接到这个函数上：每一行的超出数就是它在 11/12 层塔上今天会被丢掉的那几个流体（含末尾那条润滑油）。 */
    @Test public void theEighteenRecipeRowsLoseExactlyTheirTailOnATwelveLayerTower() {
        int checked = 0;
        for (HatchRole role : PePetrochemicalTables.roles()) {
            for (Recipe row : PePetrochemicalTables.forRole(role)) {
                final int fluids = row.fluidOutputCount();
                final int[] onTwelve = PeLayeredFluidOverflow.extras(fluids, TWELVE);
                final int[] onEleven = PeLayeredFluidOverflow.extras(fluids, 11);
                assertEquals(role + " " + row.input, Math.max(0, fluids - TWELVE), onTwelve.length);
                assertEquals(role + " " + row.input, Math.max(0, fluids - 11), onEleven.length);
                if (onTwelve.length > 0) assertEquals(TWELVE, onTwelve[0]);
                if (onEleven.length > 0) assertEquals(11, onEleven[0]);
                checked++;
            }
        }
        // 三张表各六条：五条油料 + 一条木化。
        assertEquals(18, checked);
        // 木化行在 12 层塔上丢的是最后五个（17 - 12），在 11 层塔上丢最后六个。
        for (HatchRole role : PePetrochemicalTables.roles()) {
            final Recipe wood = PePetrochemicalTables.forRole(role)[5];
            assertEquals(SEVENTEEN, wood.fluidOutputCount());
            assertEquals(5, PeLayeredFluidOverflow.extras(wood.fluidOutputCount(), TWELVE).length);
            assertEquals(6, PeLayeredFluidOverflow.extras(wood.fluidOutputCount(), 11).length);
        }
    }
}
