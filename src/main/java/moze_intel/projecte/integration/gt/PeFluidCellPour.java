package moze_intel.projecte.integration.gt;

/**
 * 「手持整枚流体单元右键，把它的流体倒进角色 65 的一个罐」这一步的<b>全部算术</b>，抽出来以便用纯 JUnit 用例钉住。
 *
 * <p><b>为什么这里没有流体量常量。</b>单元与单元的容量并不相同——流体单元 1,000 mB、熔融金属单元 144 mB、压缩空气单元
 * 2,000 mB——真实数量只有一个来源：{@code FluidStack.amount}（由 {@code GTUtility.getFluidForFilledItem} 从 GT 自己的
 * 灌装容器表里读出来）。把 1000 写成常量会让熔融金属单元多倒 6 倍、压缩空气单元少倒一半，而且不会报错。本类因此把
 * 「每枚多少 mB」当作<b>入参</b>，一行常量都不留。</p>
 *
 * <p><b>为什么上限是「一个罐」而不是「一枚单元」。</b>用户规定的单次右键总量上限是罐的容量本身
 * （{@link MTEHatchManualFluidInputPort#PE_TANK_CAPACITY} = 12,800,000 mB），所以手持再多单元也只灌满一个罐。
 * 这个上限由调用方以 {@code clickCap} 传进来，本类不认识罐、不认识 GT，只做取小与整除。</p>
 *
 * <p><b>为什么必须向下取整。</b>单元是整枚容器：倒半枚就等于撕开它，玩家手里会留下一个「半空单元」这种不存在的东西。
 * 因此算出来的是<b>整枚数</b>，罐里剩下的零头空间（比如还剩 500 mB）这一次就空着，下一次右键连整枚都放不下时同样空着。</p>
 */
public final class PeFluidCellPour {

    private PeFluidCellPour() {}

    /**
     * 这一次右键能倒进去几<b>整枚</b>单元：
     * {@code min(罐剩余空间, 单次上限, 手持枚数 × 每枚 mB) / 每枚 mB}，向下取整。
     *
     * @param tankRoom  目标罐的剩余空间，mB（罐满 = 0）
     * @param clickCap  单次右键的总量上限，mB（= 一个罐的容量）
     * @param heldCount 玩家手里这一格的枚数
     * @param perCell   一枚单元里真实的流体量，mB（{@code FluidStack.amount}）
     * @return 整枚数；任何一项不允许时答 0，调用方据此把点击交还给后面的分支
     */
    public static int cellsToPour(int tankRoom, int clickCap, int heldCount, int perCell) {
        if (perCell <= 0 || heldCount <= 0) return 0;
        // long 是必要的：手持枚数可以到 Integer.MAX_VALUE，乘上每枚 mB 就在 int 里溢出成负数，min() 会因此答 0，
        // 于是「手里有一整箱单元」这种最正常的情形反而什么都不倒。
        final long room = Math.min(Math.min(tankRoom, (long) clickCap), heldCount * (long) perCell);
        if (room <= 0) return 0;
        // room <= heldCount * perCell，所以整枚数不会超过 heldCount，不需要再夹一次 int。
        return (int) (room / perCell);
    }
}
