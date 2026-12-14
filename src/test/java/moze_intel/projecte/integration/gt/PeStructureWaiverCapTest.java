package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 蒸馏塔族高度豁免的那一条算术：{@code waived ? 不设上限 : 宿主自己的常数}。
 *
 * <p><b>为什么被测的只有这几个纯函数重载。</b>{@code PeStructureWaiver} 里高度规则有六个入口，其中
 * {@link PeStructureWaiver#pe$capFor}、{@link PeStructureWaiver#pe$buildCapFor} 与
 * {@link PeStructureWaiver#pe$displayFor} 是唯一不含外部状态的实现点，{@link PeStructureWaiver#pe$cap}、
 * {@link PeStructureWaiver#pe$buildCap} 与 {@link PeStructureWaiver#pe$displayMax} 只是把门卫／开关喂给它们。取门卫的那
 * 三个重载需要一台 GT 控制器实例、并且跑在服务端主线程上（{@code MTEMultiBlockBase} 在 JUnit JVM 里没有 Forge 注册表，
 * 见 {@code PeLayeredFluidOverflowTest} 的类注释），所以单测不覆盖它们——那几层只能在游戏内验。</p>
 *
 * <p><b>为什么还要断常量本身。</b>{@code PE_UNBOUNDED} 不是"够大就行"：{@code while (mHeight < cap)} 这个形态里它必须
 * 是 {@code Integer.MAX_VALUE}，写成别的数就是给塔重新加了一个天花板。{@code PE_DISPLAY_MAX} 是给人读的 tooltip 值，
 * 必须停在 1.7.10 的世界高度（255），不是 {@code 2147483647}。{@code PE_BUILD_MAX} 反过来：它<b>必须</b>有界，被悄悄
 * 改回 {@code Integer.MAX_VALUE} 就是本轮修掉的那条放大路径又回来了。这三条都是"改错了不会报错、只会静默失效"的那一类，
 * 所以在这里钉住字面值。</p>
 *
 * <p><b>建造侧与结构检查侧的答案是相反的，这是本类唯一一处"同一个豁免给两个不同答案"的地方，所以两条都要有断言。</b>
 * 结构检查侧无界（{@code PE_UNBOUNDED}）：{@code checkMachine} 的 {@code while} 里 {@code checkPiece} 答 false 与
 * {@code mTopLayerFound} 为真是天然终止条件，循环次数由世界里的方块决定。建造侧有界（{@code PE_BUILD_MAX} = 32）：
 * {@code construct} / {@code survivalConstruct} 的 {@code for (int i = 1; i < tTotalHeight - 1; i++)} 不看
 * {@code buildPiece} 的返回值、没有退出条件，层数来自玩家在建造工具里设的 channel 值——玩家输入直接决定循环次数，
 * 所以只能夹住。只断言一侧就会让另一侧静默漂移。</p>
 */
public class PeStructureWaiverCapTest {

    /** 宿主字节码里那个常数：{@code MTEDistillationTower} 的 {@code while (mHeight < 12)} 与两处 {@code getValueClamped(..., 3, 12)}。 */
    private static final int STOCK = 12;

    /** 另一台宿主的上限（GT++ 喷淋塔是 8；GT++ 极限蒸馏塔与 bartworks 巨型塔同样是 12），用来证明豁免的答案与 stock 无关。 */
    private static final int OTHER_STOCK = 8;

    /** 1.7.10 的世界高度上限；tooltip 的 y 天花板。 */
    private static final int WORLD_HEIGHT = 255;

    /** 建造工具侧的上限：17 个流体产物要的 17 个槽位（塔总高 18）加上近一倍余量。 */
    private static final int BUILD_MAX = 32;

    /** 未豁免：原样交回宿主自己的常数，一个字节都没变。 */
    @Test
    public void withoutTheWaiverTheHostsOwnCapComesBack() {
        assertEquals(STOCK, PeStructureWaiver.pe$capFor(false, STOCK));
        assertEquals(OTHER_STOCK, PeStructureWaiver.pe$capFor(false, OTHER_STOCK));
        // 连 0 / 负数也原样回去：本方法不许"顺手修正"宿主的常数。
        assertEquals(0, PeStructureWaiver.pe$capFor(false, 0));
        assertEquals(-1, PeStructureWaiver.pe$capFor(false, -1));
    }

    /** 豁免：不管宿主原本是多少，答案都是"不设上限"。 */
    @Test
    public void withTheWaiverTheCapIsUnboundedWhateverTheStockWas() {
        assertEquals(Integer.MAX_VALUE, PeStructureWaiver.pe$capFor(true, STOCK));
        assertEquals(Integer.MAX_VALUE, PeStructureWaiver.pe$capFor(true, OTHER_STOCK));
        assertEquals(Integer.MAX_VALUE, PeStructureWaiver.pe$capFor(true, 0));
        // 三台宿主的 stock 不同，豁免后必须落到同一个数，否则"某一台塔解了、另一台没解"要靠人眼发现。
        assertEquals(PeStructureWaiver.pe$capFor(true, STOCK), PeStructureWaiver.pe$capFor(true, OTHER_STOCK));
    }

    /** tooltip 那一处按开关判：关掉时原样交回 maxY，打开时答世界高度，与传进来的 stock 无关。 */
    @Test
    public void theTooltipCapIsTheWorldHeightWhenTheSwitchesOn() {
        assertEquals(STOCK, PeStructureWaiver.pe$displayFor(false, STOCK));
        assertEquals(OTHER_STOCK, PeStructureWaiver.pe$displayFor(false, OTHER_STOCK));
        assertEquals(WORLD_HEIGHT, PeStructureWaiver.pe$displayFor(true, STOCK));
        assertEquals(WORLD_HEIGHT, PeStructureWaiver.pe$displayFor(true, OTHER_STOCK));
        // 不能说"豁免时也显示 2147483647"：tooltip 是人读的，而且那个值不是塔能达到的高度。
        assertTrue(PeStructureWaiver.pe$displayFor(true, STOCK) < PeStructureWaiver.PE_UNBOUNDED);
    }

    /**
     * 建造工具侧是<b>有界</b>的：豁免后答 32，不是"不设上限"。这一侧与上面那条恰好相反，因为
     * {@code construct} / {@code survivalConstruct} 的循环次数来自玩家在建造工具里设的 channel 值，且循环里
     * {@code buildPiece} 的返回值被直接丢掉、没有退出条件——max 写成 {@code Integer.MAX_VALUE} 就是"手滑设成 60000
     * 的 channel 让建造工具遍历 60000 层"的放大路径。
     */
    @Test
    public void theBuildToolCapIsBoundedNotUnbounded() {
        assertEquals(STOCK, PeStructureWaiver.pe$buildCapFor(false, STOCK));
        assertEquals(BUILD_MAX, PeStructureWaiver.pe$buildCapFor(true, STOCK));
        assertEquals(BUILD_MAX, PeStructureWaiver.pe$buildCapFor(true, OTHER_STOCK));
        assertEquals(BUILD_MAX, PeStructureWaiver.pe$buildCapFor(true, 4));
        // 豁免后同一个答案，与宿主原本的上限无关。
        assertEquals(PeStructureWaiver.pe$buildCapFor(true, STOCK), PeStructureWaiver.pe$buildCapFor(true, OTHER_STOCK));
        // 建造侧必须明显小于结构检查侧，并且装得下 17 个流体产物要的 18 层塔。
        assertTrue(PeStructureWaiver.pe$buildCapFor(true, STOCK) < PeStructureWaiver.pe$capFor(true, STOCK));
        assertTrue(PeStructureWaiver.pe$buildCapFor(true, STOCK) >= 18);
        // 也别越过 1.7.10 的世界高度：超过它就是给出了一个搭不出来的层数。
        assertTrue(PeStructureWaiver.pe$buildCapFor(true, STOCK) <= WORLD_HEIGHT);
    }

    /** 两条常量的字面值：改错了不会报错，只会静默换掉天花板，所以在测试里钉住。 */
    @Test
    public void theTwoConstantsAreTheValuesTheInjectionBodiesRelyOn() {
        assertEquals(255, PeStructureWaiver.PE_DISPLAY_MAX);
        assertEquals(Integer.MAX_VALUE, PeStructureWaiver.PE_UNBOUNDED);
        assertEquals(255, WORLD_HEIGHT);
    }

    /** {@link #theBuildToolCapIsBoundedNotUnbounded} 里断言的 {@code 32} 就是契约里的那个字面值，不是就近取的数。 */
    @Test
    public void theBuildCapConstantIsBoundedAtThirtyTwo() {
        assertEquals(BUILD_MAX, PeStructureWaiver.PE_BUILD_MAX);
        assertEquals(32, PeStructureWaiver.PE_BUILD_MAX);
        // 改回无界就等于把放大路径放回来：这一条专门挡住那种"顺手统一成 PE_UNBOUNDED"的改法。
        assertTrue(PeStructureWaiver.PE_BUILD_MAX < PeStructureWaiver.PE_UNBOUNDED);
        assertTrue(PeStructureWaiver.PE_BUILD_MAX < PeStructureWaiver.PE_DISPLAY_MAX);
    }
}
