package moze_intel.projecte.gameObjs.items.timewatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 加速方式（三态）与临时加速倍率的<b>纯值语义</b>。
 *
 * <p><b>为什么这些断言不会自己腐烂。</b>每条都从口径独立重推一遍，而不是抄今天的输出：</p>
 * <ul>
 * <li>{@code ACCEL_AUTO} 必须是 <b>0</b>：旧存档没有 {@code accelMode} 键时 {@code getInteger} 返回 0，
 * 只有 0 是「自动」才能保证「加这个字段之前的行为逐字节不变」；</li>
 * <li>缺省构造出来的绑定（同步包、临时加速页合出来的那几条）三态必须是 AUTO，不是 STEP/JUMP——
 * 否则任何一条走网络往返的绑定都会悄悄换掉加速语义；</li>
 * <li>临时加速倍率的上下限：1..256，且 {@code (dim,x,y,z,ticks,rate)} 里的 rate 允许 0（= 旧档没记过，
 * 运行时退回通用倍率），但不允许负数或超过 256。</li>
 * </ul>
 *
 * <p><b>本文件不覆盖的部分。</b>三态真的被 mixin 读成「跳进度 / 逐 tick」的那一半要在游戏里跑
 * （{@code TimeWatchPaymentContext} 一 import 就拖进 GT 的 {@code MetaTileEntity}，测试 JVM 起不来），
 * 这里只钉住可静态判定的那一半：取值、夹取、缺省。</p>
 */
public class TimeWatchAccelModeTest {

    /** 缺省的加速方式必须是 AUTO(0)，并且越界值也折回它。 */
    @Test
    public void accelModeDefaultsToAuto() {
        assertEquals("AUTO 必须是 0（旧档缺键时 getInteger 返回 0）", 0, TimeWatchBindings.ACCEL_AUTO);
        assertEquals("AUTO / JUMP / STEP 是连续的三档", 2, TimeWatchBindings.ACCEL_STEP);
        assertEquals("三态只有三档", 3, TimeWatchBindings.ACCEL_MODE_COUNT);

        // 坏值与越界值一律折回 AUTO：不能因为读坏一个数字就改变一台机器的加速语义
        assertEquals("负数折回 AUTO", TimeWatchBindings.ACCEL_AUTO, TimeWatchBindings.clampAccelMode(-7));
        assertEquals("越界折回 AUTO", TimeWatchBindings.ACCEL_AUTO, TimeWatchBindings.clampAccelMode(3));
        assertEquals("JUMP 原样", TimeWatchBindings.ACCEL_JUMP, TimeWatchBindings.clampAccelMode(1));

        // 不带 accelMode 的构造器 = AUTO（同步包 / NBT / 临时加速页都是这条路）
        TimeWatchBindings.Binding plain =
            new TimeWatchBindings.Binding(TimeWatchBindings.MODE_TILE, 0, 1, 2, 3, 0, TimeWatchBindings.TYPE_ACCELERATE, false, false);

        assertEquals("缺省构造出来的是 AUTO", TimeWatchBindings.ACCEL_AUTO, plain.getAccelMode());

        // 改三态不能顺手改掉别的字段，改别的也不能顺手改掉三态
        TimeWatchBindings.Binding stepped = plain.withAccelMode(TimeWatchBindings.ACCEL_STEP);

        assertEquals("三态被写进去了", TimeWatchBindings.ACCEL_STEP, stepped.getAccelMode());
        assertEquals("坐标不动", 1, stepped.getX());
        assertEquals("倍率不动", TimeWatchBindings.FOLLOW_SPEED, stepped.getSpeed());
        assertFalse("极限开关不动", stepped.isExtreme());
        assertEquals("改倍率后三态还在", TimeWatchBindings.ACCEL_STEP, stepped.withSpeed(16).getAccelMode());
        assertTrue("改极限后三态还在", stepped.withExtreme(true).getAccelMode() == TimeWatchBindings.ACCEL_STEP);
    }

    /** 临时加速倍率：范围 1..256；记录里允许 0 = 跟随，运行时退回通用倍率。 */
    @Test
    public void tempRateIsClampedTo1Through256() {
        assertEquals("下限 1", 1, TimeWatchTemporal.clampTempRate(0));
        assertEquals("负数夹到 1", 1, TimeWatchTemporal.clampTempRate(-40));
        assertEquals("上限 256", 256, TimeWatchTemporal.clampTempRate(999));
        assertEquals("中间值原样", 32, TimeWatchTemporal.clampTempRate(32));

        // 记录里 rate = 0 是「旧档没记过」：运行时退回通用倍率（不是夹到 1）
        assertEquals("0 = 跟随通用倍率", 40, TimeWatchTemporal.tempRate(0, 40));
        assertEquals("自己的倍率优先", 200, TimeWatchTemporal.tempRate(200, 40));
        assertEquals("超过 256 仍是 256", 256, TimeWatchTemporal.tempRate(1000, 40));
        // 临时加速没有「极限」开关：不走 effectiveSpeed 的 16 那一层夹取
        assertEquals("不夹到 16", 200, TimeWatchTemporal.tempRate(200, 1));

        TimeWatchTemporal.TempBoost boost = new TimeWatchTemporal.TempBoost(0, 1, 2, 3, 600, 128);

        assertEquals("记录带着自己的倍率", 128, boost.getRate());
        assertEquals("递减剩余时间不改倍率", 128, boost.withRemainingTicks(599).getRate());
        assertEquals("旧签名构造的记录 rate = 0（跟随）", 0,
            new TimeWatchTemporal.TempBoost(0, 1, 2, 3, 600).getRate());
        assertEquals("负倍率存成 0 而不是负数", 0,
            new TimeWatchTemporal.TempBoost(0, 1, 2, 3, 600, -5).getRate());
    }
}
