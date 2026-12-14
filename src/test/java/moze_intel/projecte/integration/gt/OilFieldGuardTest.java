package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

/**
 * 角色 63 的<b>纯算术</b>部分：范围数学、区块键打包、上限换算。全部不碰世界也不碰 GT 的表（{@link PeOilFieldGuard}
 * 的反射桥是惰性解析的，见它的 {@code Bridge#pe$ensure()}），所以这些用例在任何环境下都能跑。
 *
 * <p>数值口径（用户给的例子）：某流体配置 {@code MaxAmount = 625}，示数上限就是 625 × 1.25 = 781；一个示数 17 的区块
 * 应当能被抬到 781（暗物质）、2343（红物质）、7812（天界）。储量单位是示数 × {@link PeOilFieldGuard#PE_DIVIDER}。</p>
 */
public class OilFieldGuardTest {

    /** {@code MaxAmount = 625} 在缓冲值上的表示：625 × 5000，再让区块占满 1.25 倍。 */
    private static final int OIL_BUFFER_MAX = 625 * PeOilFieldGuard.PE_DIVIDER * 5 / 4;

    @Test
    public void darkTierGuardsOnlyItsOwnChunk() {
        final List<int[]> area = PeOilFieldGuard.pe$areaChunks(0, 100, -37);
        assertEquals(1, area.size());
        assertEquals(100, area.get(0)[0]);
        assertEquals(-37, area.get(0)[1]);
    }

    @Test
    public void redTierGuardsTheWholeEightByEightVein() {
        // 8x8 = 64 格，且整块落在以一个 8 的倍数开头的区域里——GT 的 getPristineAmount 用的就是 chunk>>3。
        final List<int[]> area = PeOilFieldGuard.pe$areaChunks(1, 100, -37);
        assertEquals(64, area.size());
        final Set<Long> keys = new HashSet<>();
        for (int[] chunk : area) {
            assertTrue(PeOilFieldGuard.pe$isInVein(100, -37, chunk[0], chunk[1]));
            // 与 GT 的算术右移同一套：-37 所在区域是 -40..-33。
            assertTrue(chunk[0] >= 96 && chunk[0] <= 103);
            assertTrue(chunk[1] >= -40 && chunk[1] <= -33);
            keys.add(PeOilFieldGuard.pe$key(chunk[0], chunk[1]));
        }
        assertEquals("64 个不同的区块", 64, keys.size());
    }

    @Test
    public void panTierGuardsFiveByFiveVeinsNotFiveByFiveChunks() {
        // 用户给的图口径：5x5 的单位是<b>大区域</b>（8x8 区块），所以一片 = 25 x 64 = 1600 个区块。
        final List<int[]> area = PeOilFieldGuard.pe$areaChunks(2, 100, -37);
        assertEquals("25 个 vein x 64 格", 1600, area.size());
        final int centerVeinX = 100 >> 3;
        final int centerVeinZ = -37 >> 3;
        final Set<Long> keys = new HashSet<>();
        final Set<Long> veins = new HashSet<>();
        for (int[] chunk : area) {
            final int veinX = chunk[0] >> 3;
            final int veinZ = chunk[1] >> 3;
            assertTrue("vein 落在中心的 5x5 之内", Math.abs(veinX - centerVeinX) <= 2);
            assertTrue("vein 落在中心的 5x5 之内", Math.abs(veinZ - centerVeinZ) <= 2);
            veins.add(PeOilFieldGuard.pe$key(veinX, veinZ));
            keys.add(PeOilFieldGuard.pe$key(chunk[0], chunk[1]));
        }
        assertEquals("25 个不同的大区域", 25, veins.size());
        assertEquals("1600 个不同的区块", 1600, keys.size());
    }

    @Test
    public void areaCountsAreOneSixtyFourAndSixteenHundred() {
        assertEquals(1, PeOilFieldGuard.pe$areaChunkCount(0));
        assertEquals(64, PeOilFieldGuard.pe$areaChunkCount(1));
        assertEquals(1600, PeOilFieldGuard.pe$areaChunkCount(2));
        assertEquals(PeOilFieldGuard.pe$areaChunkCount(2), PeOilFieldGuard.pe$areaChunks(2, 0, 0).size());
        assertEquals(0, PeOilFieldGuard.pe$areaChunkCount(3));
    }

    @Test
    public void sweepIsSplitIntoOneStepPerVein() {
        // 一期 25 片 = 25 个大区域；25 个 tick 走完，远小于 30 秒的 600 tick 窗口。
        assertEquals(25, PeOilFieldGuard.PE_SWEEP_STEPS);
        assertTrue("一期必须在 30 秒的窗口里摊得完",
            PeOilFieldGuard.PE_SWEEP_STEPS < PeOilFieldGuard.PE_PERIOD_TICKS);
        assertTrue("一片的区块数与总量对得上",
            PeOilFieldGuard.PE_SWEEP_STEPS * PeOilFieldGuard.PE_VEIN_CHUNKS * PeOilFieldGuard.PE_VEIN_CHUNKS
                == PeOilFieldGuard.PE_PAN_CHUNKS);
    }

    @Test
    public void panVeinClaimsAreTheFiveByFiveVeins() {
        // 一秒一次的续期登记只写 25 条，不是 1600 条。
        final List<int[]> veins = PeOilFieldGuard.pe$areaVeins(2, 100, -37);
        assertEquals(25, veins.size());
        assertEquals("红物质档只登记自己那一片", 1, PeOilFieldGuard.pe$areaVeins(1, 100, -37).size());
        assertTrue("暗物质档只登记一格，不走 vein 表", PeOilFieldGuard.pe$areaVeins(0, 100, -37).isEmpty());
    }

    @Test
    public void unknownTierGuardsNothing() {
        assertTrue(PeOilFieldGuard.pe$areaChunks(-1, 0, 0).isEmpty());
        assertTrue(PeOilFieldGuard.pe$areaChunks(3, 0, 0).isEmpty());
    }

    @Test
    public void veinOriginFloorsForNegativeChunks() {
        assertEquals(0, PeOilFieldGuard.pe$veinOrigin(0));
        assertEquals(8, PeOilFieldGuard.pe$veinOrigin(15));
        assertEquals(-8, PeOilFieldGuard.pe$veinOrigin(-1));
        assertEquals(-40, PeOilFieldGuard.pe$veinOrigin(-37));
        assertEquals(-8, PeOilFieldGuard.pe$veinOrigin(-8));
    }

    @Test
    public void chunkKeyRoundTripsAtTheSignBoundaries() {
        final int[][] samples = { { 0, 0 }, { 1, -1 }, { -1, 1 }, { 32767, -32768 }, { Integer.MIN_VALUE, Integer.MAX_VALUE } };
        for (int[] pair : samples) {
            final long key = PeOilFieldGuard.pe$key(pair[0], pair[1]);
            assertEquals(pair[0], PeOilFieldGuard.pe$keyX(key));
            assertEquals(pair[1], PeOilFieldGuard.pe$keyZ(key));
        }
    }

    @Test
    public void capIsTheFluidMaximumTimesTheTierMultiplier() {
        // 示数 781 的流体：缓冲上限 3,906,250；三档分别 1x / 3x / 10x。
        assertEquals(OIL_BUFFER_MAX, PeOilFieldGuard.pe$capFor(625, 0));
        assertEquals(OIL_BUFFER_MAX * 3L, PeOilFieldGuard.pe$capFor(625, 1));
        assertEquals(OIL_BUFFER_MAX * 10L, PeOilFieldGuard.pe$capFor(625, 2));
        assertEquals("示数上限 = MaxAmount x 1.25", 781, PeOilFieldGuard.pe$displayMax(625));
    }

    @Test
    public void capSaturatesInsteadOfOverflowing() {
        // 配置硬顶 80000 的 10 倍是 50 亿，超出 int：必须夹成 MAX_VALUE 而不是回绕成负数。
        assertEquals(Integer.MAX_VALUE, PeOilFieldGuard.pe$capFor(80000, 2));
        assertEquals(0, PeOilFieldGuard.pe$capFor(0, 0));
        assertEquals(0, PeOilFieldGuard.pe$capFor(-5, 1));
        assertEquals(0, PeOilFieldGuard.pe$capFor(625, 3));
        // TCetiE 的蒸馏水（10000）在天界档仍然在 int 之内：6.25 亿。
        assertEquals(625_000_000L, (long) PeOilFieldGuard.pe$capFor(10000, 2));
    }

    @Test
    public void aSmallFieldCanReachTheFluidMaximum() {
        // 用户的核心诉求：示数 17 的油田能被抬到 781，而不是停在 17。
        final int small = 17 * PeOilFieldGuard.PE_DIVIDER;
        final int cap = PeOilFieldGuard.pe$capFor(625, 0);
        assertTrue("17 的油田必须低于 781 的上限", small < cap);
        // 5% 复利从哪里开始、要几期到顶：17 * 1.05^n >= 781。
        int amount = small;
        int periods = 0;
        while (amount < cap && periods < 10_000) {
            final int next = Math.min(cap, amount + (int) Math.max(1L, Math.round(amount * 5.0D / 100.0D)));
            if (next <= amount) break;
            amount = next;
            periods++;
        }
        assertEquals("抬到上限", cap, amount);
        assertTrue("30 秒一期，应当在一小时内到顶", periods * 30 <= 3600);
    }

    @Test
    public void tierTokensMatchTheBlocks() {
        assertEquals("dark_matter", PeOilFieldGuard.pe$tierToken(0));
        assertEquals("red_matter", PeOilFieldGuard.pe$tierToken(1));
        assertEquals("pan_galactic", PeOilFieldGuard.pe$tierToken(2));
        assertEquals("", PeOilFieldGuard.pe$tierToken(-1));
        assertNull(PeOilFieldGuard.pe$fuelStack(-1));
        // 正档位那条路会碰 ObjHandler（真物品），单元测试环境不碰：它的构造走原版 Item，留给游戏里验证。
    }
}
