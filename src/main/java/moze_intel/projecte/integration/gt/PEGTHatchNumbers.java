package moze_intel.projecte.integration.gt;

import java.util.Locale;

/**
 * 页面上放不下的那些数：一个配额写成至多六个字符，指数用 {@code e} 记。
 *
 * <p>纯函数，没有任何 GT/Forge 依赖——这条规则原先长在 {@code PEGTHatchPatternGui} 里，既测不到也改不动，而它把
 * {@code 21,474,836,470} 印成 {@code 2.15e9}（正确是 {@code 2.15e10}）：指数从 {@code -1} 起算、每除一次加一，于是
 * 最后一个数总差一位，正好十倍。那一行绿字就写在"上限（× int32）"字段右边，与流体页的"可拉取数量"并排，十倍误差
 * 把两个本来就不同的量读成了同一件事。</p>
 */
public final class PEGTHatchNumbers {

    private PEGTHatchNumbers() {}

    /** A count as at most six characters: {@code 2147483647} is 10 digits and {@code 9223372034707292160} is 19. */
    public static String shortNumber(long value) {
        if (value < 100000L) return Long.toString(value);
        int exponent = 0;
        double scaled = value;
        while (scaled >= 10.0D) {
            scaled /= 10.0D;
            exponent++;
        }
        return String.format(Locale.ROOT, exponent >= 99 ? "%.1fe%d" : "%.2fe%d", scaled, exponent);
    }
}
