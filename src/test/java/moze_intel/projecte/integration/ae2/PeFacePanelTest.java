package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;

import org.junit.Test;

/** The push face panel is pure geometry, so the hit test the GUI relies on is checked here instead of in game. */
public class PeFacePanelTest {

    private static final int FACES = 6;
    /** The three empty cells of the flat cube layout: the middle and the two corners it leaves over. */
    private static final int EMPTY_CELLS = PeFacePanel.COLS * PeFacePanel.ROWS - FACES;

    /** A point inside one grid cell, addressed by column and row so the tests do not lean on the face mapping. */
    private static int gridX(int col) {
        return PeFacePanel.PAD + col * PeFacePanel.CELL + 1;
    }

    private static int gridY(int row) {
        return PeFacePanel.PAD + row * PeFacePanel.CELL + 1;
    }

    @Test
    public void sixCellsSitInsideThePanelAndNeverOverlap() {
        for (int face = 0; face < FACES; face++) {
            int x = PeFacePanel.cellX(face);
            int y = PeFacePanel.cellY(face);
            assertTrue("cellX(" + face + ") = " + x, x >= PeFacePanel.PAD && x + PeFacePanel.CELL <= PeFacePanel.WIDTH);
            assertTrue("cellY(" + face + ") = " + y, y >= PeFacePanel.PAD && y + PeFacePanel.CELL <= PeFacePanel.HEIGHT);
            for (int other = 0; other < FACES; other++) {
                if (other == face) continue;
                boolean apart = x + PeFacePanel.CELL <= PeFacePanel.cellX(other)
                        || PeFacePanel.cellX(other) + PeFacePanel.CELL <= x
                        || y + PeFacePanel.CELL <= PeFacePanel.cellY(other)
                        || PeFacePanel.cellY(other) + PeFacePanel.CELL <= y;
                assertTrue("cells " + face + " and " + other + " overlap", apart);
            }
        }
    }

    @Test
    public void panelIsTwoMarginsPlusThreeCellsEachWay() {
        assertEquals(PeFacePanel.PAD * 2 + PeFacePanel.COLS * PeFacePanel.CELL, PeFacePanel.WIDTH);
        assertEquals(PeFacePanel.PAD * 2 + PeFacePanel.ROWS * PeFacePanel.CELL, PeFacePanel.HEIGHT);
        // The GUI anchors the popup with these, so the size itself is worth pinning: 4*2 + 3*18.
        assertEquals(62, PeFacePanel.WIDTH);
        assertEquals(62, PeFacePanel.HEIGHT);
    }

    /** The layout the GUI draws: a cube unfolded flat, the middle and two corners left empty. */
    @Test
    public void theSixFacesSitWhereTheFlatCubePutsThem() {
        assertCell(1, 0, 0); // UP
        assertCell(2, 1, 0); // NORTH
        assertCell(4, 0, 1); // WEST
        assertCell(5, 2, 1); // EAST
        assertCell(3, 1, 2); // SOUTH
        assertCell(0, 2, 2); // DOWN
    }

    @Test
    public void theThreeEmptyCellsPickNoFace() {
        assertEquals(-1, PeFacePanel.faceAt(gridX(2), gridY(0)));
        assertEquals(-1, PeFacePanel.faceAt(gridX(1), gridY(1)));
        assertEquals(-1, PeFacePanel.faceAt(gridX(0), gridY(2)));
    }

    @Test
    public void sixOfTheNineCellsNameAFace() {
        int named = 0;
        for (int row = 0; row < PeFacePanel.ROWS; row++) {
            for (int col = 0; col < PeFacePanel.COLS; col++) {
                if (PeFacePanel.faceAt(gridX(col), gridY(row)) >= 0) named++;
            }
        }
        assertEquals(FACES, named);
        assertEquals(EMPTY_CELLS, PeFacePanel.COLS * PeFacePanel.ROWS - named);
    }

    @Test
    public void everyCellMapsBackToItsOwnFace() {
        for (int face = 0; face < FACES; face++) {
            assertEquals(face, PeFacePanel.faceAt(PeFacePanel.cellX(face) + 1, PeFacePanel.cellY(face) + 1));
        }
    }

    @Test
    public void marginsAndPointsOutsideThePanelNameNoFace() {
        assertEquals(-1, PeFacePanel.faceAt(0, 0));
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.PAD - 1, PeFacePanel.PAD));
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.PAD, PeFacePanel.PAD - 1));
        // The cell block ends where the margin starts again: both edges belong to the margin, not to a cell.
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.WIDTH - PeFacePanel.PAD, PeFacePanel.PAD));
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.PAD, PeFacePanel.HEIGHT - PeFacePanel.PAD));
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.WIDTH - 1, PeFacePanel.HEIGHT - 1));
        assertEquals(-1, PeFacePanel.faceAt(-1, -1));
        assertEquals(-1, PeFacePanel.faceAt(PeFacePanel.WIDTH + 40, PeFacePanel.HEIGHT + 40));
    }

    @Test
    public void theBottomRightCellIsDown() {
        assertEquals(0, PeFacePanel.faceAt(
                PeFacePanel.WIDTH - PeFacePanel.PAD - 1, PeFacePanel.HEIGHT - PeFacePanel.PAD - 1));
    }

    @Test
    public void aFaceOutsideTheSixHasNoCellAndNoName() {
        int[] invalid = {-1, FACES, 42, Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int face : invalid) {
            assertEquals("cellX(" + face + ")", -1, PeFacePanel.cellX(face));
            assertEquals("cellY(" + face + ")", -1, PeFacePanel.cellY(face));
            assertNull("langKey(" + face + ")", PeFacePanel.langKey(face));
        }
    }

    @Test
    public void theSixFacesHaveSixDistinctKeys() {
        for (int face = 0; face < FACES; face++) {
            String key = PeFacePanel.langKey(face);
            assertNotNull("langKey(" + face + ")", key);
            assertTrue(key, key.startsWith("pe.ae.push_face."));
            for (int other = 0; other < FACES; other++) {
                if (other == face) continue;
                assertNotEquals(key, PeFacePanel.langKey(other));
            }
        }
    }

    /** A face must sit at exactly its own column and row, and that cell must resolve back to it. */
    private static void assertCell(int face, int col, int row) {
        assertEquals("cellX(" + face + ")", PeFacePanel.PAD + col * PeFacePanel.CELL, PeFacePanel.cellX(face));
        assertEquals("cellY(" + face + ")", PeFacePanel.PAD + row * PeFacePanel.CELL, PeFacePanel.cellY(face));
        assertEquals("faceAt of the cell of " + face, face, PeFacePanel.faceAt(gridX(col), gridY(row)));
    }
}
