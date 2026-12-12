package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 角色 65 手灌的验收用例，逐条对应需求里的数字。本类不加载 GT、Minecraft 或任何外部类型——被测的
 * {@link PeFluidCellPour} 只有 int 算术，所以这些断言在任何环境下都能跑。
 */
public class PeFluidCellPourTest {

    /** 一个罐的容量，与 {@code MTEHatchManualFluidInputPort.PE_TANK_CAPACITY} 同一个数（那里是 int 常量）。 */
    private static final int TANK_CAP = 12_800_000;

    /**
     * 验收用例 1：罐内已有 12,799,000 mB 的 A（剩 1,000 mB），手持 1,000 个 A 单元（1,000 mB/个）→ 只灌 1 个。
     */
    @Test
    public void nearlyFullTankTakesExactlyOneCell() {
        assertEquals(1, PeFluidCellPour.cellsToPour(TANK_CAP - 12_799_000, TANK_CAP, 1_000, 1_000));
    }

    /**
     * 验收用例 2：罐全空，手持 1,000,000,000 个 B 单元（1,000 mB/个）→ 单次最多 12,800 个（= 12,800,000 mB）。
     */
    @Test
    public void clickIsCappedByOneTankNotByTheHand() {
        assertEquals(12_800, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 1_000_000_000, 1_000));
    }

    /** 同样的上限对熔融金属单元（144 mB）成立：12,800,000 / 144 = 88,888 枚，余 128 mB 空着。 */
    @Test
    public void capIsInMillibucketsNotInCells() {
        assertEquals(88_888, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 1_000_000_000, 144));
        // 压缩空气单元 2,000 mB：同样的上限只够 6,400 枚。
        assertEquals(6_400, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 1_000_000_000, 2_000));
    }

    /** 不撕开单元：手里只有 900 mB 的空位时一枚 1,000 mB 的单元也倒不进去。 */
    @Test
    public void neverTearsACellOpen() {
        assertEquals(0, PeFluidCellPour.cellsToPour(900, TANK_CAP, 64, 1_000));
        assertEquals(0, PeFluidCellPour.cellsToPour(1_500, TANK_CAP, 64, 2_000));
        // 刚好放得下一枚就是一枚，不多不少。
        assertEquals(1, PeFluidCellPour.cellsToPour(1_000, TANK_CAP, 64, 1_000));
    }

    /** 手持枚数是第三个上限：罐空、上限很大，但手里只有 3 枚。 */
    @Test
    public void handSizeIsTheThirdCap() {
        assertEquals(3, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 3, 1_000));
    }

    /** 「什么都不做」的四种输入：罐满、手里空、每枚 0 mB、总量上限 0。 */
    @Test
    public void nothingToDoAnswersZero() {
        assertEquals(0, PeFluidCellPour.cellsToPour(0, TANK_CAP, 64, 1_000));
        assertEquals(0, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 0, 1_000));
        assertEquals(0, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, 64, 0));
        assertEquals(0, PeFluidCellPour.cellsToPour(TANK_CAP, 0, 64, 1_000));
    }

    /**
     * 溢出闸门：{@code heldCount * perCell} 在 int 里会溢出成负数（1,000,000,000 × 1,000 = 10^12），
     * 那样 {@code min()} 会答负数、整枚数成 0。这正是 long 存在的理由。
     */
    @Test
    public void hugeHandsDoNotOverflow() {
        // 2,147,483,647 × 1,000 = 2.1 × 10^12：int 放不下，long 放得下。罐仍然是那个上限。
        assertEquals(12_800, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, Integer.MAX_VALUE, 1_000));
        assertEquals(6_400, PeFluidCellPour.cellsToPour(TANK_CAP, TANK_CAP, Integer.MAX_VALUE, 2_000));
    }
}
