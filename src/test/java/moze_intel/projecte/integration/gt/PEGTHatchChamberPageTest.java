package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import moze_intel.projecte.integration.gt.PEGTHatchPatternContainer.ChamberPage;

/**
 * 两个神秘时代核心那一页的形状：<b>奥术 29 格 / 2 个头部槽，坩埚 28 格 / 1 个头部槽</b>。
 *
 * <p>用户报过两件事，这里各钉一条：奥术页只画出 28 格（头部第二个槽——法杖/缸中节点那一格——从来没画出来），以及翻到
 * 第 2 页整片空白（翻页把 slot kind 落回 {@code KIND_PATTERNS}，{@code slotActive} 的第一句就全假）。前者要求"头部 +
 * 样板 = 页大小"这个等式在几何上成立，后者要求 kind 只由族决定。</p>
 *
 * <p>{@link ChamberPage} 只碰 {@code int}，静态初始化里没有 Forge 类型，所以这些断言在无游戏的测试 JVM 里跑得起来。</p>
 */
public class PEGTHatchChamberPageTest {

    /** 窗口坐标：{@code CELL}/{@code GRID_X}/{@code GRID_TOP} 是容器的私有常量，这里按规格写死。 */
    private static final int CELL = 18;
    private static final int GRID_X = 8;
    private static final int GRID_TOP = 44;
    /** 头部行与样板区之间的 4px，见 {@code CHAMBER_HEADER_GAP}。 */
    private static final int GAP = 4;

    private static final int ARCANE = PEGTHatchPatternContainer.KIND_ARCANE_PAGE;
    private static final int CRUCIBLE = PEGTHatchPatternContainer.KIND_CRUCIBLE_PAGE;

    @Test public void theArcanePageIsTwentyNineSlotsWithTwoHeaders() {
        assertEquals(2, ChamberPage.headers(ARCANE));
        assertEquals(27, ChamberPage.patterns(ARCANE));
        assertEquals(29, ChamberPage.pageSize(ARCANE));
        // 页大小必须就是槽表那一份：这两条一起错的时候，页面会整齐地少一格而不是画歪。
        assertEquals(29, PEGTHatchPatternContainer.ARCANE_PAGE);
        assertEquals(2, PEGTHatchPatternContainer.ARCANE_HEADERS);
    }

    @Test public void theCruciblePageIsTwentyEightSlotsWithOneHeader() {
        assertEquals(1, ChamberPage.headers(CRUCIBLE));
        assertEquals(27, ChamberPage.patterns(CRUCIBLE));
        assertEquals(28, ChamberPage.pageSize(CRUCIBLE));
        assertEquals(28, PEGTHatchPatternContainer.CRUCIBLE_PAGE);
        assertEquals(1, PEGTHatchPatternContainer.CRUCIBLE_HEADERS);
    }

    /** 两族都不能再让"头部 + 样板"与页大小分家——那正是头部槽少一个的来源。 */
    @Test public void headersPlusPatternsAreThePageSize() {
        assertEquals(ChamberPage.headers(ARCANE) + ChamberPage.patterns(ARCANE), ChamberPage.pageSize(ARCANE));
        assertEquals(ChamberPage.headers(CRUCIBLE) + ChamberPage.patterns(CRUCIBLE), ChamberPage.pageSize(CRUCIBLE));
    }

    /** 一页里恰好 headers 个位置是头部行，其余的 27 个都是样板格。 */
    @Test public void exactlyTheFirstPositionsAreTheHeaderRow() {
        assertEquals(2, headersIn(ARCANE));
        assertEquals(1, headersIn(CRUCIBLE));
        assertTrue(ChamberPage.isHeader(ARCANE, 0));
        assertTrue(ChamberPage.isHeader(ARCANE, 1));
        assertFalse(ChamberPage.isHeader(ARCANE, 2));
        assertFalse(ChamberPage.isHeader(ARCANE, 28));
        assertTrue(ChamberPage.isHeader(CRUCIBLE, 0));
        assertFalse(ChamberPage.isHeader(CRUCIBLE, 1));
        assertFalse(ChamberPage.isHeader(CRUCIBLE, 27));
    }

    /**
     * 头部格与样板格是<b>同一个 18x18 足迹</b>，{@code x} 分别等于网格第 0/1 列的 {@code x}：第 2 个头部格就落在网格
     * 第 1 列上，不居中、不留间隙，头部行压在 {@code GRID_TOP} 这一行。
     */
    @Test public void theHeaderRowSitsOnTheGridsOwnFirstColumns() {
        assertEquals(GRID_X, ChamberPage.x(ARCANE, 0));
        assertEquals(GRID_TOP, ChamberPage.y(ARCANE, 0));
        assertEquals(GRID_X + CELL, ChamberPage.x(ARCANE, 1));
        assertEquals(GRID_TOP, ChamberPage.y(ARCANE, 1));
        // 样板区 0 号格：网格第 0 列，头部行下面隔 CELL + GAP。
        assertEquals(GRID_X, ChamberPage.x(ARCANE, 2));
        assertEquals(GRID_TOP + CELL + GAP, ChamberPage.y(ARCANE, 2));
        // 头部格与网格同一列的 x 逐字相等（第 0 列与第 1 列）。
        assertEquals(ChamberPage.x(ARCANE, 2), ChamberPage.x(ARCANE, 0));
        assertEquals(ChamberPage.x(ARCANE, 3), ChamberPage.x(ARCANE, 1));
        // 坩埚页只有一个头部格，同样压在网格第 0 列上。
        assertEquals(GRID_X, ChamberPage.x(CRUCIBLE, 0));
        assertEquals(GRID_TOP, ChamberPage.y(CRUCIBLE, 0));
        assertEquals(ChamberPage.x(CRUCIBLE, 1), ChamberPage.x(CRUCIBLE, 0));
        assertEquals(GRID_TOP + CELL + GAP, ChamberPage.y(CRUCIBLE, 1));
    }

    /** 每页的每一格都落在面板里：9 列 18px 加上 4 行 18px（含头部行）。 */
    @Test public void everyPositionFallsInsideThePanel() {
        for (int local = 0; local < ChamberPage.pageSize(ARCANE); local++) {
            assertInside(ARCANE, local);
        }
        for (int local = 0; local < ChamberPage.pageSize(CRUCIBLE); local++) {
            assertInside(CRUCIBLE, local);
        }
    }

    /**
     * 静态枚举表本身成了断言：奥术页 page 0 / page 1 的 29 个位置，{@code local} → 端口绝对槽号。区数按泛银河档的 5。
     */
    @Test public void theArcanePageAddressesItsOwnPortSlots() {
        // 区 a 的头部槽是 2a / 2a+1，样板区首槽是 2*areas + 27*a（端口 pe$workbenchSlotOf / pe$wandSlotOf / pe$patternStart）。
        assertEquals(0, ChamberPage.absolute(ARCANE, 0, 0, 5));
        assertEquals(1, ChamberPage.absolute(ARCANE, 0, 1, 5));
        assertEquals(10, ChamberPage.absolute(ARCANE, 0, 2, 5));
        assertEquals(36, ChamberPage.absolute(ARCANE, 0, 28, 5));
        assertEquals(2, ChamberPage.absolute(ARCANE, 1, 0, 5));
        assertEquals(3, ChamberPage.absolute(ARCANE, 1, 1, 5));
        assertEquals(37, ChamberPage.absolute(ARCANE, 1, 2, 5));
        assertEquals(63, ChamberPage.absolute(ARCANE, 1, 28, 5));
        for (int page = 0; page < 5; page++) {
            assertEquals(2 * page, ChamberPage.absolute(ARCANE, page, 0, 5));
            assertEquals(2 * page + 1, ChamberPage.absolute(ARCANE, page, 1, 5));
            for (int j = 0; j < 27; j++) {
                assertEquals(10 + 27 * page + j, ChamberPage.absolute(ARCANE, page, j + 2, 5));
            }
        }
    }

    /** 坩埚页同样一张表：区 a 的坩埚槽是 a，样板区首槽是 areas + 27*a。 */
    @Test public void theCruciblePageAddressesItsOwnPortSlots() {
        assertEquals(0, ChamberPage.absolute(CRUCIBLE, 0, 0, 3));
        assertEquals(3, ChamberPage.absolute(CRUCIBLE, 0, 1, 3));
        assertEquals(29, ChamberPage.absolute(CRUCIBLE, 0, 27, 3));
        assertEquals(1, ChamberPage.absolute(CRUCIBLE, 1, 0, 3));
        assertEquals(30, ChamberPage.absolute(CRUCIBLE, 1, 1, 3));
        assertEquals(56, ChamberPage.absolute(CRUCIBLE, 1, 27, 3));
        assertEquals(2, ChamberPage.absolute(CRUCIBLE, 2, 0, 3));
    }

    /** 每一页都恰好覆盖端口库存的一段，全部区合起来一格不多一格不少（29*areas / 28*areas）。 */
    @Test public void thePagesTogetherCoverTheWholePortInventory() {
        for (int areas = 1; areas <= 5; areas++) {
            assertCoverage(ARCANE, areas, ChamberPage.pageSize(ARCANE));
        }
        for (int areas = 1; areas <= 3; areas++) {
            assertCoverage(CRUCIBLE, areas, ChamberPage.pageSize(CRUCIBLE));
        }
    }

    /**
     * 翻页之后本族的 kind 不变——这是"第 2 页整片空白"的那一条：{@code stepPage} 曾经把两族落回 {@code KIND_PATTERNS}，
     * 于是 {@code slotActive} 的第一句 {@code slotKind != kind} 全假，29 格一起停到 OFFSCREEN。
     */
    @Test public void theSlotKindSurvivesAPageTurn() {
        assertEquals(ARCANE, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS));
        assertEquals(CRUCIBLE, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS));
        // 落回默认族的那一天，页上连一格都点不亮：这条断言就是那一天的失败点。
        assertNotEquals(PEGTHatchPatternContainer.KIND_PATTERNS, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS));
        assertNotEquals(PEGTHatchPatternContainer.KIND_PATTERNS, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS));
        // 翻页要走的那条映射必须答出本族自己的页大小，而不是 36 格样板页的量。
        assertEquals(29, ChamberPage.pageSize(ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS)));
        assertEquals(28, ChamberPage.pageSize(ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS)));
        // 其余分页族照旧，一族一种格子。
        assertEquals(PEGTHatchPatternContainer.KIND_PATTERNS, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_PATTERN));
        assertEquals(PEGTHatchPatternContainer.KIND_STOCKING, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_STOCKING));
        assertEquals(PEGTHatchPatternContainer.KIND_BLOOD_PATTERN, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN));
        assertEquals(PEGTHatchPatternContainer.KIND_VIOLENT_MOON, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON));
        assertEquals(PEGTHatchPatternContainer.KIND_ALCHEMY_PATTERNS, ChamberPage.pageKind(PEGTHatchPatternContainer.FAMILY_ALCHEMY_CHAMBERS));
    }

    private static int headersIn(int kind) {
        int headers = 0;
        for (int local = 0; local < ChamberPage.pageSize(kind); local++) {
            if (ChamberPage.isHeader(kind, local)) headers++;
        }
        return headers;
    }

    private static void assertInside(int kind, int local) {
        final int x = ChamberPage.x(kind, local);
        final int y = ChamberPage.y(kind, local);
        final String where = "kind " + kind + " local " + local + " -> (" + x + "," + y + ")";
        assertTrue(where + " 左边出格", x >= GRID_X);
        assertTrue(where + " 右边出格", x + CELL <= GRID_X + 9 * CELL);
        assertTrue(where + " 上边出格", y >= GRID_TOP);
        assertTrue(where + " 压到玩家背包", y + CELL <= GRID_TOP + 4 * CELL + GAP);
    }

    private static void assertCoverage(int kind, int areas, int pageSize) {
        final boolean[] seen = new boolean[pageSize * areas];
        for (int page = 0; page < areas; page++) {
            for (int local = 0; local < pageSize; local++) {
                final int absolute = ChamberPage.absolute(kind, page, local, areas);
                assertTrue("区数 " + areas + " 页 " + page + " 槽 " + local + " 指到 " + absolute + "（越界）",
                    absolute >= 0 && absolute < seen.length);
                assertFalse("区数 " + areas + " 端口槽 " + absolute + " 被两格同时占用", seen[absolute]);
                seen[absolute] = true;
            }
        }
        for (int slot = 0; slot < seen.length; slot++) {
            assertTrue("区数 " + areas + " 端口槽 " + slot + " 没有任何一格在用它", seen[slot]);
        }
    }
}
