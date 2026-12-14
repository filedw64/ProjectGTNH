package moze_intel.projecte.gameObjs.items.timewatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 世界时间页与临时加速页的<b>纯算术</b>：五态互斥的取值、跳转只向前、速率、时长档与计费。
 *
 * <p><b>为什么这些断言不会自己腐烂。</b>每条都从规格里的算式重新推一遍数，而不是把今天的输出抄进来：</p>
 * <ul>
 * <li>跳转增量用「目标时刻 - 当天时刻，&lt;= 0 再加一天」手算三个边界样例，其中一个恰好落在目标时刻上
 * （6000 求下个正午），它必须得到一整天而不是 0——那正是「只向前」这条要求的边界。</li>
 * <li>速率三条互相对照：{@code slowStep &lt;= fastStep}、{@code slowStep} 在倍率远大于基数时仍为 1、
 * {@code rewindStep} 与 {@code fastStep} 相等。任何一条被改错都会同时打破另一个方向。</li>
 * <li>计费用「时长秒数 × 20 × 256」独立重算，而不是复用 {@code tempCostEmc} 的内部实现。</li>
 * </ul>
 *
 * <p><b>只有算术在这里。</b>真正写 {@code worldTime}、找方块、扣玩家 EMC 的部分都需要世界对象，
 * 那边由 {@code TimeWatch} 承担，本类只碰 {@link TimeWatchTemporal} 的静态函数，
 * 所以在没有 Minecraft 运行时的 JVM 里也能跑。</p>
 */
public class TimeWatchTemporalTest {

    /**
     * 跳转只向前。三个边界样例（当前世界时间 -&gt; 下个正午）：
     * <ul>
     * <li>1000：还没到正午，6000 - 1000 = 5000；</li>
     * <li>7000：正午已过，24000 + 6000 - 7000 = 23000；</li>
     * <li>6000：<b>恰好</b>是正午，同样算「已过」，得到 24000（明天正午）。</li>
     * </ul>
     */
    @Test
    public void jumpOnlyMovesForward() {
        assertEquals("1000 -> 下个正午", 5000L, TimeWatchTemporal.jumpDelta(1000L, TimeWatchTemporal.JUMP_NOON));
        assertEquals("7000 -> 下个正午", 23000L, TimeWatchTemporal.jumpDelta(7000L, TimeWatchTemporal.JUMP_NOON));
        assertEquals("6000(恰好正午) -> 明天正午", 24000L,
            TimeWatchTemporal.jumpDelta(6000L, TimeWatchTemporal.JUMP_NOON));

        // 四个目标各自算出「到该时刻的增量」，全部落在 (0, 24000] 区间内：既不原地不动，也不越过一整天
        for (int mark = 0; mark < TimeWatchTemporal.JUMP_COUNT; mark++) {
            for (long worldTime = 0L; worldTime < TimeWatchTemporal.DAY_LENGTH; worldTime += 137L) {
                long delta = TimeWatchTemporal.jumpDelta(worldTime, mark);
                assertTrue("增量必须为正: mark=" + mark + " t=" + worldTime, delta > 0L);
                assertTrue("增量不得超过一天: mark=" + mark + " t=" + worldTime, delta <= TimeWatchTemporal.DAY_LENGTH);
                // 落点就是目标时刻本身（对 24000 取模）
                assertEquals("落点必须是目标时刻",
                    TimeWatchTemporal.markTime(mark), Math.floorMod(worldTime + delta, TimeWatchTemporal.DAY_LENGTH));
            }
        }

        // 负的 worldTime（旧存档/调试指令可能造出来）也必须向前，而不是往回跳
        assertEquals("负数世界时间同样只向前", 1L, TimeWatchTemporal.jumpDelta(-1L, TimeWatchTemporal.JUMP_DAWN));
    }

    /**
     * 五态互斥：{@code worldMode} 是一个 int，四个效果态各占一个互不相等的值，且都不等于「不干预」。
     * 越界的值一律折回 {@link TimeWatchTemporal#WORLD_OFF}（宁可不干预，也不变成玩家看不懂的加速）。
     */
    @Test
    public void worldStatesAreMutuallyExclusive() {
        for (int i = 0; i < TimeWatchTemporal.WORLD_MODE_COUNT - 1; i++) {
            int state = TimeWatchTemporal.worldModeAt(i);

            assertTrue("第 " + i + " 档必须是效果态", TimeWatchTemporal.isWorldEffect(state));
            assertNotEquals("第 " + i + " 档不能是「不干预」", TimeWatchTemporal.WORLD_OFF, state);

            for (int j = i + 1; j < TimeWatchTemporal.WORLD_MODE_COUNT - 1; j++) {
                assertNotEquals("两个档不能是同一个值", state, TimeWatchTemporal.worldModeAt(j));
            }
        }

        assertTrue("「不干预」不是效果态", !TimeWatchTemporal.isWorldEffect(TimeWatchTemporal.WORLD_OFF));

        // 读坏的值折回「不干预」，不会凭空变成某个加速档
        assertEquals(TimeWatchTemporal.WORLD_OFF, TimeWatchTemporal.clampWorldMode(-7));
        assertEquals(TimeWatchTemporal.WORLD_OFF, TimeWatchTemporal.clampWorldMode(99));
    }

    /**
     * 速率口径：基数 = {@code (charge + 1) * 4}（这里直接用 4 与 12 当基数值），N = 通用倍率。
     * 加速 = N × 基数；倒流 = 同量；减速 = 基数 / N 向下取整、最小 1。
     */
    @Test
    public void ratesFollowGlobalSpeed() {
        assertEquals("加速 = 倍率 x 基数", 20L, TimeWatchTemporal.fastStep(4, 5));
        assertEquals("倒流 = 与加速同量", 20L, TimeWatchTemporal.rewindStep(4, 5));
        assertEquals("减速 = 基数 / 倍率", 4L, TimeWatchTemporal.slowStep(12, 3));
        assertEquals("减速不到 1 也算 1", 1L, TimeWatchTemporal.slowStep(4, 5));
        assertEquals("倍率 1 时减速等于基数", 12L, TimeWatchTemporal.slowStep(12, 1));

        // 同一组数下，减速永远不快于加速；倍率越大加速越快
        for (int speed = 1; speed <= TimeWatchBindings.MAX_SPEED; speed += 7) {
            assertTrue("减速不得快于加速: speed=" + speed,
                TimeWatchTemporal.slowStep(12, speed) <= TimeWatchTemporal.fastStep(12, speed));
            assertTrue("减速至少 1", TimeWatchTemporal.slowStep(12, speed) >= 1L);
        }

        assertTrue("倍率越大加速越快", TimeWatchTemporal.fastStep(4, 2) < TimeWatchTemporal.fastStep(4, 8));
    }

    /**
     * 临时加速的计费：{@code 时长(tick) × 256 EMC}，一次付清。
     * 15 秒 = 300 tick = 76,800 EMC；600 秒 = 12,000 tick = 3,072,000 EMC。
     */
    @Test
    public void temporaryBoostCostsTicksTimesEmcPerTick() {
        assertEquals("15 秒 = 300 tick", 300L, TimeWatchTemporal.tempTicks(0));
        assertEquals("15 秒的价钱", 300L * 256L, TimeWatchTemporal.tempCostEmc(0));
        assertEquals("600 秒 = 12000 tick", 12000L, TimeWatchTemporal.tempTicks(5));
        assertEquals("600 秒的价钱", 12000L * 256L, TimeWatchTemporal.tempCostEmc(5));

        // 六档严格递增，且每一档的价钱都能用「秒数 x 20 x 256」独立算出来
        for (int tier = 0; tier < TimeWatchTemporal.TEMP_TIER_COUNT; tier++) {
            long seconds = TimeWatchTemporal.tempDurationSeconds(tier);

            assertEquals("档位 " + tier + " 的时长", seconds * 20L, TimeWatchTemporal.tempTicks(tier));
            assertEquals("档位 " + tier + " 的价钱", seconds * 20L * 256L, TimeWatchTemporal.tempCostEmc(tier));

            if (tier > 0) {
                assertTrue("档位必须递增", TimeWatchTemporal.tempDurationSeconds(tier - 1)
                    < TimeWatchTemporal.tempDurationSeconds(tier));
            }
        }

        assertEquals("同时最多 8 条", 8, TimeWatchTemporal.MAX_TEMP_BOOSTS);

        // 越界档折到第一档，不会出现「第 9 档」这种不存在的价钱
        assertEquals(TimeWatchTemporal.tempCostEmc(0), TimeWatchTemporal.tempCostEmc(-3));
        assertEquals(TimeWatchTemporal.tempCostEmc(0), TimeWatchTemporal.tempCostEmc(99));
    }
}
