package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

/**
 * 两个神秘时代核心的状态串，纯算术部分：<b>按区报告就绪进度</b>（{@code PeAuraCoreArcane#pe$progress}）与<b>节点列出全部
 * 非零源质</b>（{@code PeThaumcraftLink#pe$nodeStatus(Map)}）。
 *
 * <p>用户报过两件：只填了一个区的泛银河档直接印 {@code no wand}（节点档还说"没有法杖"），以及节点只印三种源质让玩家以为
 * 只读到三种。两条都在这里钉住。</p>
 */
public class PeAuraCoreStatusTest {

    // ---------------------------------------------------------------- 就绪进度

    @Test public void nothingFilledReportsEverySlotMissing() {
        assertEquals("areas 0/5 ready - 5x no workbench - 5x no node", PeAuraCoreArcane.pe$progress(5, 0, 0, true));
        assertEquals("areas 0/5 ready - 5x no workbench - 5x no wand", PeAuraCoreArcane.pe$progress(5, 0, 0, false));
    }

    @Test public void halfFilledReportsTheProgressAndBothGaps() {
        // 3 个区有工作台、1 个区有节点：就绪的是两件事同时到位的那些，所以是 1/5。
        assertEquals("areas 1/5 ready - 2x no workbench - 4x no node", PeAuraCoreArcane.pe$progress(5, 3, 1, true));
        assertEquals("areas 3/5 ready - 2x no workbench - 2x no wand", PeAuraCoreArcane.pe$progress(5, 3, 3, false));
    }

    /** 全就绪时这半行不印任何东西（{@code null}），调用方再去看端口记下的拒因。 */
    @Test public void everyAreaReadyLeavesTheLineToTheRefusal() {
        assertNull(PeAuraCoreArcane.pe$progress(5, 5, 5, true));
        assertNull(PeAuraCoreArcane.pe$progress(1, 1, 1, false));
        // 多于区数的计数不会把进度撑过 100%。
        assertNull(PeAuraCoreArcane.pe$progress(3, 9, 9, true));
    }

    /** 节点档永远不说"没有法杖"：同一个空槽在两种档位上是两句话。 */
    @Test public void theNodeTierNeverSaysNoWand() {
        final String node = PeAuraCoreArcane.pe$progress(5, 5, 0, true);
        assertTrue(node, node.contains(PeAuraCoreArcane.PE_NO_NODE));
        assertFalse(node, node.contains(PeAuraCoreArcane.PE_NO_WAND));
        final String wand = PeAuraCoreArcane.pe$progress(5, 5, 0, false);
        assertTrue(wand, wand.contains(PeAuraCoreArcane.PE_NO_WAND));
        assertFalse(wand, wand.contains(PeAuraCoreArcane.PE_NO_NODE));
    }

    // ---------------------------------------------------------------- 节点的源质

    /** 六个原质都非零就印六个——不是"前三个"，也不是"三种"。 */
    @Test public void aNodeListsEveryNonZeroAspect() {
        final Map<String, Integer> aspects = new LinkedHashMap<String, Integer>();
        aspects.put("aer", 500);
        aspects.put("aqua", 500);
        aspects.put("ignis", 500);
        aspects.put("ordo", 500);
        aspects.put("perditio", 500);
        aspects.put("terra", 500);
        assertEquals("node aer 500 aqua 500 ignis 500 ordo 500 perditio 500 terra 500",
            PeThaumcraftLink.pe$nodeStatus(aspects));
    }

    /** 量多的排前面；零与 null 不算种类。 */
    @Test public void theLargestComesFirstAndZeroesAreNotAspects() {
        final Map<String, Integer> aspects = new LinkedHashMap<String, Integer>();
        aspects.put("terra", 5);
        aspects.put("aer", 300);
        aspects.put("ordo", 0);
        assertEquals("node aer 300 terra 5", PeThaumcraftLink.pe$nodeStatus(aspects));
        assertEquals("node", PeThaumcraftLink.pe$nodeStatus(new LinkedHashMap<String, Integer>()));
        assertEquals("node", PeThaumcraftLink.pe$nodeStatus((Map<String, Integer>) null));
    }

    /** 放不下面板时退化成"种类数 + 总量"，绝不只截前几个而不给总量。 */
    @Test public void tooManyAspectsDegradeToKindsAndTotal() {
        final Map<String, Integer> aspects = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < 12; i++) {
            aspects.put("aspect" + i + "long", 100);
        }
        final String line = PeThaumcraftLink.pe$nodeStatus(aspects);
        assertEquals("node 12 aspects 1200", line);
    }
}
