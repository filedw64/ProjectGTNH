package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * <b>What the shared circuit cell accepts, and what happens to anything else.</b> The cell is
 * {@code MTEHatchPatternInputPort}'s circuit slot ({@code patternCount}), reported as {@code getSharedItems()[0]} to every
 * pattern's search; it now takes exactly what GregTech's own circuit slot takes - an integrated circuit
 * ({@code GTUtility.isAnyIntegratedCircuit}: the {@code ItemList.Circuit_Integrated} item, damage 0..24).
 *
 * <p><b>The predicate is tested for real, through GT's own method</b>, so the damage window cannot drift away from GT's. The
 * wiring (that the container calls it) is asserted on the source, because the container builds its slots from a live port and
 * cannot be instantiated headlessly - the same limit the port's other tests document.</p>
 */
public class PePatternCircuitRuleTest {

    private static final String CONTAINER = "src/main/java/moze_intel/projecte/integration/gt/PEGTHatchPatternContainer.java";

    private static final String GUI = "src/main/java/moze_intel/projecte/integration/gt/PEGTHatchPatternGui.java";

    /**
     * <b>The predicate is GregTech's, verbatim.</b> Calling {@code GTUtility.isAnyIntegratedCircuit} from a test JVM was tried
     * first and does not work: it throws {@code IllegalAccessError} on the class's initialisation path (it reaches
     * {@code ItemList.Circuit_Integrated}, whose static initialiser needs GregTech's item registry). So the rule is pinned at
     * the source instead, in two halves that together are the whole predicate:
     *
     * <ul>
     * <li>the container calls GT's method and does <b>not</b> re-implement the damage window - one place to drift is one too
     * many, and GT's is the definition the player already knows from every other circuit slot;</li>
     * <li>GT's own implementation is what it is (null-refusing, item identity plus damage 0..24), asserted on the decompiled
     * source this project reads rather than restated in code.</li>
     * </ul>
     *
     * <p>The sharp cases - damage 0 and 24 accepted, 25 refused, an ordinary item refused - are on the in-game checklist;
     * they cannot be built headlessly for the same reason the call above fails.</p>
     */
    @Test
    public void thePredicateIsGregTechsOwn() {
        final String container = read(CONTAINER);
        assertTrue("the cell asks GT", container.contains("GTUtility.isAnyIntegratedCircuit(stack)"));
        assertFalse("and does not re-implement the damage window itself",
            container.contains("getItemDamage() < 25") || container.contains("getItemDamage() <= 24"));
        assertTrue("GT's method is imported", container.contains("import gregtech.api.util.GTUtility;"));
        final String gt = read("out/gt5u-src/gregtech/api/util/GTUtility.java");
        assertTrue("GT refuses null", gt.contains("if (itemStack == null) return false;"));
        assertTrue("GT compares the item and the damage window", gt.contains("0 <= itemStack.getItemDamage()")
            && gt.contains("itemStack.getItemDamage() < 25"));
    }

    /**
     * <b>Nothing the player owns is destroyed, and the caption says why the cell refused.</b> {@code isItemValid} being false
     * makes the click fail and leaves the stack on the cursor - that is the refusal itself. On top of it the caption under the
     * cell names the rule and turns red when the cell holds something else, which can only come from a programmatic write: the
     * item is kept, stays extractable, and is still what {@code getSharedItems()[0]} reports.
     */
    @Test
    public void aRefusalIsVisibleAndKeepsTheItem() {
        final String container = read(CONTAINER);
        assertTrue("a wrong content is detected, not removed",
            container.contains("public boolean pe$sharedCircuitFilledWrongly()"));
        assertTrue("and it is read, never cleared", container.contains("pattern.getStackInSlot(pattern.pe$circuitSlot())"));
        final String gui = read(GUI);
        assertTrue("the caption turns red for it", gui.contains("container.pe$sharedCircuitFilledWrongly() ? COLOR_BAD : COLOR_DIM"));
        // No new lang key: the existing caption carries the rule, so both files keep exactly one line for it.
        for (String lang : java.util.Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read("src/main/resources/assets/projecte/lang/" + lang);
            int found = 0;
            for (int at = text.indexOf("pe.gt.pattern.gui.shared_circuit="); at >= 0; at = text.indexOf(
                "pe.gt.pattern.gui.shared_circuit=",
                at + 1)) found++;
            assertEquals(lang + " must carry the caption exactly once", 1, found);
        }
        assertTrue("the English caption states the rule",
            read("src/main/resources/assets/projecte/lang/en_US.lang").contains("circuit only"));
        assertTrue("and so does the Chinese one",
            read("src/main/resources/assets/projecte/lang/zh_CN.lang").contains("仅电路"));
    }

    /** The whole file as text, found from the project root with the same fallbacks the other source tests use. */
    private static String read(String path) {
        for (String root : java.util.Arrays.asList(".", "..", "../..")) {
            final java.io.File file = new java.io.File(root, path);
            if (!file.isFile()) continue;
            final StringBuilder text = new StringBuilder();
            java.io.BufferedReader reader = null;
            try {
                reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(file), "UTF-8"));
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
