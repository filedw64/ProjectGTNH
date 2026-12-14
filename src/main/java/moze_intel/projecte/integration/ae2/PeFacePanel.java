package moze_intel.projecte.integration.ae2;

/**
 * Geometry of the six cells the Yuheng ME interface opens to pick the face it pushes pattern ingredients into.
 *
 * <p>Only ints and key names here, on purpose: the GUI needs a hit test that is worth testing without a Minecraft
 * runtime, so the layout lives in this class and {@code InterfaceGui} draws and hit tests it in GUI relative pixels.</p>
 *
 * <p>The six faces are the faces of a cube laid out flat, which leaves the middle and two corners empty
 * (COLS columns, ROWS rows, the ForgeDirection ordinal of each cell):</p>
 *
 * <pre>
 *   row 0:  UP   (1)  NORTH (2)    -
 *   row 1:  WEST (4)    -      EAST (5)
 *   row 2:    -       SOUTH (3)  DOWN (0)
 * </pre>
 */
public final class PeFacePanel {

    /** One cell in pixels: a whole cell, so a click anywhere inside it picks that face. */
    public static final int CELL = 18;
    /** Margin around the cell block, in pixels; clicks there belong to no face. */
    public static final int PAD = 4;
    public static final int COLS = 3;
    public static final int ROWS = 3;

    /** Width of the cell block including both margins (62). */
    public static final int WIDTH = PAD * 2 + COLS * CELL;
    /** Height of the cell block including both margins (62). */
    public static final int HEIGHT = PAD * 2 + ROWS * CELL;

    /** The six real ForgeDirection ordinals, spelled out because this class must not see ForgeDirection itself. */
    private static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    /** An empty cell: no face there, and a click on it picks nothing. */
    private static final int NONE = -1;

    /** Cell contents in reading order, row by row: a face ordinal, or {@link #NONE} for the three empty cells. */
    private static final int[] CELLS = {UP, NORTH, NONE, WEST, NONE, EAST, NONE, SOUTH, DOWN};

    /** {@code pe.ae.push_face.<name>}: the six face names, indexed by ForgeDirection ordinal. */
    private static final String LANG_PREFIX = "pe.ae.push_face.";
    private static final String[] NAMES = {"down", "up", "north", "south", "west", "east"};

    /** The face under a panel relative point: {@link #NONE} for a margin, an empty cell, and anything outside. */
    public static int faceAt(int relX, int relY) {
        if (relX < PAD || relY < PAD || relX >= PAD + COLS * CELL || relY >= PAD + ROWS * CELL) return NONE;
        return CELLS[((relY - PAD) / CELL) * COLS + (relX - PAD) / CELL];
    }

    /** Left edge of a face's cell relative to the panel corner; -1 when {@code face} is not one of the six. */
    public static int cellX(int face) {
        final int index = cell(face);
        return index < 0 ? NONE : PAD + (index % COLS) * CELL;
    }

    /** Top edge of a face's cell relative to the panel corner; -1 when {@code face} is not one of the six. */
    public static int cellY(int face) {
        final int index = cell(face);
        return index < 0 ? NONE : PAD + (index / COLS) * CELL;
    }

    /** Localisation key of a face name; null when {@code face} is not one of the six. */
    public static String langKey(int face) {
        return PePushFace.valid(face) ? LANG_PREFIX + NAMES[face] : null;
    }

    /** Index of a face in {@link #CELLS}, or -1: never matched against an empty cell, which is -1 itself. */
    private static int cell(int face) {
        if (!PePushFace.valid(face)) return NONE;
        for (int index = 0; index < CELLS.length; index++) {
            if (CELLS[index] == face) return index;
        }
        return NONE;
    }

    private PeFacePanel() {}
}
