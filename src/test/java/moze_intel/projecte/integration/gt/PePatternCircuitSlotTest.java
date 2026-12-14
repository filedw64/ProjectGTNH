package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Arrays;

import org.junit.Test;

/**
 * <b>The shared circuit cell of role 1's page: where it lives, and that the 81 catalogue cells did not move.</b> The block
 * inventory has always had a circuit slot right behind the patterns ({@code patternCount}, reported as
 * {@code getSharedItems()[0]} and handed to every pattern's search), but no window could reach it - the shared page mapped
 * only {@code sharedStart + local}. This pins the layout that exposes it.
 *
 * <p><b>Why the source.</b> {@code MTEHatchPatternInputPort} is a GregTech MTE and {@code PEGTHatchPatternContainer} builds
 * slots from a live port, so neither can be instantiated in a test JVM (the same limit every port test in this package
 * documents). The numbers below are therefore asserted on the two sources - and the table they encode is spelled out here so
 * a reader can check it without opening either file:</p>
 *
 * <pre>
 * P = patternCount (240 or 720)
 *   circuit slot        = P                    (port: pe$circuitSlot(P))
 *   shared catalogue    = P+1 .. P+81          (port: pe$sharedStart(P) + 0..80)   81 cells, unchanged
 *   shared circuit cell = P                    (the new extra content slot, local 81 of KIND_SHARED)
 *   per-pattern nine    = P+82 + index*9
 * </pre>
 */
public class PePatternCircuitSlotTest {

    private static final String PORT = "src/main/java/moze_intel/projecte/integration/gt/MTEHatchPatternInputPort.java";

    private static final String CONTAINER = "src/main/java/moze_intel/projecte/integration/gt/PEGTHatchPatternContainer.java";

    private static final String GUI = "src/main/java/moze_intel/projecte/integration/gt/PEGTHatchPatternGui.java";

    /**
     * <b>The inventory arithmetic the whole layout rests on.</b> The circuit slot is the first flat slot behind the
     * patterns and the shared catalogue starts one past it; every other index in the bus is derived from those two.
     */
    @Test
    public void theCircuitSlotIsTheFirstFlatSlotBehindThePatterns() {
        final String port = read(PORT);
        assertTrue("the circuit slot is patternCount", port.contains("public static int pe$circuitSlot(int patternCount) {\n        return patternCount;"));
        assertTrue("the catalogue starts one past it",
            port.contains("public static int pe$sharedStart(int patternCount) {\n        return patternCount + 1;"));
    }

    /**
     * <b>The extra cell is added, not inserted.</b> The shared kind keeps its 81 locals mapped to
     * {@code sharedStart + local}; the one additional local addresses the circuit slot. The kind boundary and the content
     * count both grew by exactly one, which is what keeps every catalogue cell on the coordinate it had.
     */
    @Test
    public void theEightyOneCatalogueCellsKeepTheirMapping() {
        final String container = read(CONTAINER);
        assertTrue("the extra cell is declared", container.contains("public static final int SHARED_CIRCUIT_SLOTS = 1;"));
        assertTrue("and counted", container
            .contains("CONTENT_SLOTS = PATTERN_PAGE + SHARED_SLOTS + SHARED_CIRCUIT_SLOTS + PER_PATTERN_SLOTS"));
        assertTrue("the kind boundary moved by exactly that one", container
            .contains("index < PATTERN_PAGE + SHARED_SLOTS + SHARED_CIRCUIT_SLOTS ? KIND_SHARED : KIND_PER_PATTERN"));
        // The 81 cells' formula is untouched: same call, same addition, in the same order.
        assertTrue("the catalogue still maps sharedStart + local", container
            .contains("return local < SHARED_SLOTS ? pattern.pe$sharedStart() + local : pattern.pe$circuitSlot();"));
        assertTrue("the extra cell is live on the same rule as the catalogue", container
            .contains("return pattern != null && local < SHARED_SLOTS + SHARED_CIRCUIT_SLOTS;"));
    }

    /**
     * <b>The cell is drawn beside the grid, not inside it.</b> A layout arm puts it one cell to the right of the 9x9, which
     * is why the page's nine rows and every catalogue coordinate stay as they were; the caption sits under it so the player
     * knows what the stray-looking cell is, in both languages.
     */
    @Test
    public void theCellIsPlacedBesideTheGridAndNamed() {
        final String container = read(CONTAINER);
        assertTrue("placed at the free corner under the grid's last row", container
            .contains("slot.local == SHARED_SLOTS) {\n                    slot.xDisplayPosition = pe$sharedCircuitX();"));
        assertTrue("nine columns are what the grid is", container.contains("public static final int SHARED_COLUMNS = 9;"));
        // The corner it takes: right end of the strip under the catalogue, clear of the inventory column and of the grid.
        assertTrue("x is the grid's ninth column", container.contains("return GRID_X + (SHARED_COLUMNS - 1) * CELL;"));
        assertTrue("y is one cell below the catalogue's last row",
            container.contains("return GRID_TOP + SHARED_COLUMNS * CELL;"));
        assertTrue("the explanation has its own line under the inventory",
            container.contains("return HOTBAR_TOP + CELL + 6;"));
        assertTrue("the circuit cell takes integrated circuits only",
            container.contains("return pattern != null && GTUtility.isAnyIntegratedCircuit(stack);"));
        final String gui = read(GUI);
        assertTrue("the caption is drawn", gui.contains("pe.gt.pattern.gui.shared_circuit"));
        for (String lang : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read("src/main/resources/assets/projecte/lang/" + lang);
            assertEquals(lang + " must name the cell exactly once", 1, count(text, "pe.gt.pattern.gui.shared_circuit="));
        }
    }

    private static int count(String text, String needle) {
        int found = 0;
        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + 1)) found++;
        return found;
    }

    /** The whole file as text, found from the project root with the same fallbacks the other source tests use. */
    private static String read(String path) {
        for (String root : Arrays.asList(".", "..", "../..")) {
            final File file = new File(root, path);
            if (!file.isFile()) continue;
            final StringBuilder text = new StringBuilder();
            BufferedReader reader = null;
            try {
                reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
                String line = reader.readLine();
                while (line != null) {
                    text.append(line)
                        .append('\n');
                    line = reader.readLine();
                }
            } catch (Exception e) {
                throw new AssertionError("cannot read " + file, e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Exception ignored) {
                        // The text is already in hand.
                    }
                }
            }
            return text.toString();
        }
        throw new AssertionError("file not found from any test root: " + path);
    }
}
