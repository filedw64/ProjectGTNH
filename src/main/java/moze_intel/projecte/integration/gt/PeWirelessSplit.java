package moze_intel.projecte.integration.gt;

/**
 * 无线发送的<b>纯算术</b>：一型东西怎么分给多个目标，以及筛选三态怎么判。
 *
 * <p><b>为什么单独一个类，而且一个 Minecraft / GregTech 类型都不 import。</b>本模组的 {@code src/test} 跑在一个没有
 * Forge、没有 GT 的裸 JVM 上（口径见 {@code OilFieldGuardTest}：能断言的只有"静态初始化全是原始类型"的类）。均分与
 * 筛选判定是这个功能里唯一会被写错的部分——余数全给靠前的目标就是"靠前的那个越积越多"，白名单空着放行就是"玩家标了
 * 一个东西却全发"——所以它们必须被真断言钉住，而钉住的前提是这段逻辑不碰任何游戏类。端口
 * （{@link MTEHatchWirelessSendPort} / {@link MTEHatchWirelessSendHatchPort}）只从
 * {@link PeWirelessFilter} 问"这个目标接受吗"，{@link PeWirelessFilter} 只从本类问"这个模式下放行吗"。</p>
 *
 * <p><b>均分规则逐字来自用户</b>：「按『接受该物品的目标数』均分，余数轮询均分」——先求出这一型被哪几个已绑目标接受
 * （过筛），再把这一型的总数尽量均分给这几个目标，余数<b>轮询</b>发放。{@code cursor} 是那个轮询起点：它每 tick 加一，
 * 于是同一 tick 里的各个目标轮流拿到那一个多出来的，靠前的目标不会永远多拿。</p>
 */
public final class PeWirelessSplit {

    /** 白名单：只有列出来的才发。<b>空名单 = 什么都不发</b>（这就是白名单的语义，不是"空=全过"）。 */
    public static final byte MODE_WHITELIST = 0;
    /** 黑名单：列出来的不发，其余都发。<b>空名单 = 全发</b>。 */
    public static final byte MODE_BLACKLIST = 1;
    /** 不过滤：全发。与空黑名单同义，但玩家看得懂。 */
    public static final byte MODE_NONE = 2;
    /** 三态，用于循环与夹紧。 */
    public static final int MODE_COUNT = 3;

    private PeWirelessSplit() {}

    /** 任何来源（存档、网络包、手写 NBT）的字节都夹进三态；认不出来的落回默认的白名单。 */
    public static byte pe$clampMode(int raw) {
        return raw >= 0 && raw < MODE_COUNT ? (byte) raw : MODE_WHITELIST;
    }

    /** 按钮按一下之后的下一档：白 → 黑 → 不过滤 → 白。 */
    public static byte pe$nextMode(int mode) {
        return (byte) ((pe$clampMode(mode) + 1) % MODE_COUNT);
    }

    /**
     * 这个模式下，一个"标了 / 没标"的东西放不放行。
     *
     * @param mode   三态之一，先夹紧
     * @param listed 这种东西在 9 个筛选格里被标过没有
     */
    public static boolean pe$allows(int mode, boolean listed) {
        switch (pe$clampMode(mode)) {
            case MODE_BLACKLIST:
                return !listed;
            case MODE_NONE:
                return true;
            default:
                return listed;
        }
    }

    /**
     * 一型东西这一 tick 分给"第 {@code index} 个接受者"的份额，共 {@code count} 个接受者。
     *
     * <p>{@code base = total / count}，余数 {@code total % count} 个"多一枚"从 {@code cursor} 起按顺序发：第
     * {@code (index - cursor) mod count} 个接受者在 {@code < remainder} 时拿 {@code base + 1}。所有份额之和恒等于
     * {@code total}（只要 {@code count > 0}），一个都不接受（{@code count == 0}）时答 0，调用方据此把东西原样留在缓存里。</p>
     */
    public static int pe$shareOf(int total, int count, int index, int cursor) {
        if (count <= 0 || total <= 0) return 0;
        if (index < 0 || index >= count) return 0;
        final int base = total / count;
        final int remainder = total % count;
        if (remainder == 0) return base;
        final int start = ((cursor % count) + count) % count;
        final int slot = ((index - start) % count + count) % count;
        return slot < remainder ? base + 1 : base;
    }

    /**
     * 一次算完 {@code count} 份，便于测试断言"和守恒 + 余数轮询"。{@code count <= 0} 或 {@code total <= 0} 答空数组。
     */
    public static int[] pe$shares(int total, int count, int cursor) {
        if (count <= 0 || total <= 0) return new int[0];
        final int[] out = new int[count];
        for (int i = 0; i < count; i++) out[i] = pe$shareOf(total, count, i, cursor);
        return out;
    }
}
