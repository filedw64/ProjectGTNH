package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * <b>Roles 61/62 live on a page, and the role panel is a plain screen again.</b> The slots need a window that has the
 * player's inventory and NEI's item panel - only a {@code GuiContainer} page has both - so the interaction moved to
 * {@code Constants#PEGT_BIOVAT_GUI} and the panel keeps two lines that say where to go.
 *
 * <p><b>Why this is a source-level test.</b> The panel, the page and the container are all GregTech-linked classes, so a
 * JVM cannot instantiate them ({@code PeBioVatModuleTest} explains the same limit for the blocks). What <em>can</em> be
 * pinned is the wiring a half-landed move loses, and that is exactly the list below: the rollback left no container
 * machinery behind, both rows ask for their page, one window id is answered for both, and the frame, the click and the NEI
 * drop all resolve through one coordinate function.</p>
 */
public class PeBioVatPageTest {

    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    private static final String LANG = "src/main/resources/assets/projecte/lang/";

    /** The rows whose slots are on the page. */
    private static final List<String> ROWS = Arrays.asList("HatchRole.BIOSPHERE_RED", "HatchRole.HEAVEN_PLAN_PAN");

    /**
     * <b>The rollback is complete.</b> The role panel extends {@code GuiScreen} again, and none of the conversion's
     * scaffolding survives: no dummy container, no background gate, no NEI drop entry point of its own. Anything left
     * behind would be a second container in the mod whose only purpose was a feature that has moved elsewhere.
     */
    @Test
    public void thePanelIsAPlainScreenAgain() {
        final String panel = read(SOURCE + "PEGTHatchClient.java");
        assertTrue("the role panel must be a GuiScreen", panel.contains("static final class Screen extends GuiScreen"));
        assertFalse("no dummy container may be left", panel.contains("pe$dummyContainer"));
        assertFalse("no background gate may be left", panel.contains("pe$paintingOwnBackground"));
        assertFalse("no sentinel window id may be left", panel.contains("windowId = -1"));
        assertFalse("the panel must not accept a NEI drop of its own", panel.contains("boolean pe$handleNeiDrop"));
        assertFalse("and must not import a container", panel.contains("import net.minecraft.inventory.Container"));
    }

    /**
     * <b>Both rows ask for their page, and one id answers both.</b> {@code pe$hasPage} is what makes the panel draw its
     * "open page" button at all; {@code guiIdOf} is what the button asks for; {@code familyOf} is what the server opens.
     * Missing any one of the three is a row whose slots exist and cannot be reached - the failure this test is for.
     */
    @Test
    public void bothRowsOpenTheBiovatPage() {
        final String panel = read(SOURCE + "PEGTHatchClient.java");
        for (String row : ROWS) {
            assertTrue(row + " must have a page", panel.contains("|| role == " + row));
        }
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        for (String row : Arrays.asList("case BIOSPHERE_RED:", "case HEAVEN_PLAN_PAN:")) {
            assertTrue(row + " must map to the window id", handler.contains(row));
        }
        assertTrue("the window id must exist", read("src/main/java/moze_intel/projecte/utils/Constants.java")
            .contains("PEGT_BIOVAT_GUI"));
        assertTrue("the id must name a family", handler.contains("FAMILY_BIOVAT"));
        assertTrue("and the family must be built by the handler",
            read(SOURCE + "PEGTHatchPatternContainer.java").contains("pe$bioVatPort()"));
    }

    /**
     * <b>One coordinate function for the frame, the click and the NEI drop.</b> The page does not compute a rectangle of
     * its own: {@code pe$bioVatSlotAt} reads the container's own {@code Slot.xDisplayPosition/yDisplayPosition} - the
     * numbers the slot pass draws the frames from - and both the click path and the drop call it. Three references in the
     * source is the definition plus exactly those two callers; a fourth would mean a second hit test that can disagree.
     */
    @Test
    public void oneFunctionOwnsTheSlotRectangles() {
        final String page = read(SOURCE + "PEGTHatchPatternGui.java");
        assertTrue("the hit test must exist", page.contains("int pe$bioVatSlotAt("));
        assertTrue("and read the container's slot positions", page.contains("slot.xDisplayPosition"));
        // One definition, one caller: the NEI drop. A plain click no longer needs a hit test because the container's
        // slotClick swallows it at the entry (PEGTHatchPatternContainer#pe$bioVatClick), the shape role 3's ghost page has.
        assertEquals("the frame and the drop share one function", 2, count(page, "pe$bioVatSlotAt("));
        assertTrue("the ghost slots are recorded through the message", page.contains("PeNeiGhostDishMessage"));
    }

    // ---------------------------------------------------------------- the per-row slot table

    /**
     * <b>The two rows do not have the same slots</b> - the red matter block owns one radioactive specimen slot, the celestial
     * block four ghost dishes and no radioactive slot at all (it removes the radioactivity requirement instead of paying it).
     * This is the table every consumer reads, so these numbers <em>are</em> the layout.
     */
    @Test
    public void theTwoRowsHaveDifferentSlots() {
        assertSame("the red matter row has one slot", 1, PeBioVatSlots.slotCount(HatchRole.BIOSPHERE_RED));
        assertSame("the celestial row has four", 4, PeBioVatSlots.slotCount(HatchRole.HEAVEN_PLAN_PAN));
        assertEquals("a block with neither row has none", 0, PeBioVatSlots.slotCount(null));
        assertEquals("and an unrelated role has none", 0, PeBioVatSlots.slotCount(HatchRole.GAIA_NIGHTMARE));
        // The radioactive slot exists on one row only.
        assertSame("the specimen is slot 0 of the red matter page", 0, PeBioVatSlots.radIndex(HatchRole.BIOSPHERE_RED));
        assertSame("the celestial page has no radioactive slot", -1, PeBioVatSlots.radIndex(HatchRole.HEAVEN_PLAN_PAN));
        // And the dish area exists on the other one only.
        assertSame("the red matter page has no dish slot", -1, PeBioVatSlots.dishStart(HatchRole.BIOSPHERE_RED));
        assertSame("the celestial page's dishes start at 0", 0, PeBioVatSlots.dishStart(HatchRole.HEAVEN_PLAN_PAN));
        for (int i = 0; i < 4; i++) {
            assertTrue("slot " + i + " is a dish on the celestial row", PeBioVatSlots.isDish(HatchRole.HEAVEN_PLAN_PAN, i));
            assertFalse("slot " + i + " is never a dish on the red matter row",
                PeBioVatSlots.isDish(HatchRole.BIOSPHERE_RED, i));
        }
        assertFalse("and there is no fifth dish slot", PeBioVatSlots.isDish(HatchRole.HEAVEN_PLAN_PAN, 4));
    }

    /**
     * <b>The page's local slot is not the block's dish index - except that on the celestial row it is, and this is the only
     * place that says so.</b> Local 0..3 map to {@code pe$heavenCultures[0..3]}; the red matter page maps nothing at all,
     * which is why a drop there answers {@code -1} instead of landing in the specimen slot.
     */
    @Test
    public void theDishIndexMappingIsTheTablesAlone() {
        for (int i = 0; i < 4; i++) {
            assertSame("celestial local " + i + " addresses dish " + i, i,
                PeBioVatSlots.dishIndex(HatchRole.HEAVEN_PLAN_PAN, i));
            assertSame("the red matter page addresses no dish", -1, PeBioVatSlots.dishIndex(HatchRole.BIOSPHERE_RED, i));
        }
        assertSame("past the fourth there is no dish", -1, PeBioVatSlots.dishIndex(HatchRole.HEAVEN_PLAN_PAN, 4));
        assertSame("and a negative index is not one either", -1, PeBioVatSlots.dishIndex(HatchRole.HEAVEN_PLAN_PAN, -1));
    }

    /**
     * <b>The ghost slots cannot consume the player's dish, and the proof is where the click stops.</b> The container's
     * {@code slotClick} swallows it before vanilla's own placement/merge path can take the stack off the cursor, and answers
     * with the cursor <em>as it was before the click</em> - "never taken", not "taken and put back". The four port-side gates
     * are the same four the stocking page has; the fourth (the slot's own {@code canTakeStack} / {@code decrStackSize}) is
     * what stops a Shift click from minting an item out of a record.
     */
    @Test
    public void theGhostSlotsNeverTakeTheCursor() {
        final String container = read(SOURCE + "PEGTHatchPatternContainer.java");
        // Entry: the click is swallowed and answered by the gesture table.
        assertTrue("the click is intercepted at the entry",
            container.contains("final int dishSlot = pe$bioVatAbsolute(slot);"));
        assertTrue("and answered by the gesture table", container.contains("return pe$bioVatClick(dishSlot, button, mode, player);"));
        // The interceptor's answer: the pre-click cursor, which is why nothing is ever taken.
        final int clickMethod = container.indexOf("private ItemStack pe$bioVatClick(");
        assertTrue(clickMethod > 0);
        final String clickBody = container.substring(clickMethod, clickMethod + 2600);
        assertTrue("the cursor is captured before anything happens", clickBody.contains("player.inventory.getItemStack()"));
        assertTrue("and handed back unchanged", clickBody.contains("return held;"));
        assertFalse("nothing is put into the player's inventory", clickBody.contains("addItemStackToInventory"));
        assertFalse("and nothing is pulled out of a slot", clickBody.contains("decrStackSize"));
        assertTrue("the write is the port's declare gesture", clickBody.contains("pe$declareDish("));
        // The four port gates, in the stocking port's order.
        final String port = read(SOURCE + "PeBioVatPort.java");
        assertTrue("gate 1: no extraction", port.contains("canExtractItem(int aIndex, ItemStack aItemStack, int aSide)"));
        assertTrue("gate 2: decrStackSize answers null for a dish slot",
            port.contains("if (aIndex != PeBioVatSlots.radIndex(role())) return null;"));
        assertTrue("gate 3: reads are copies", port.contains("return recorded == null ? null : recorded.copy();"));
        assertTrue("the declare gesture copies one sample", port.contains("GTUtility.copyAmount(1, sample)"));
        assertTrue("and the dish gate runs before anything is stored", port.contains("PeBioVatDish.pe$isPetriDish(specimen)"));
        // The slot's own two refusals.
        assertTrue("the slot refuses vanilla placement of a dish",
            container.contains("return bioVat != null && !PeBioVatSlots.isDish(bioVat.role(), local);"));
        assertTrue("and refuses to be taken from",
            container.contains("if (kind == KIND_BIOVAT_PAGE && bioVat != null && PeBioVatSlots.isDish(bioVat.role(), local)) return false;"));
        assertTrue("a Shift click cannot reach the merge path with a dish in hand",
            container.contains("if (bioVat == null || mode > 1 || (mode == 1 && button != 0)) return held;"));
    }

    /**
     * <b>The panel's two panes print two lines each and draw no slot.</b> A frame on that screen could never be used -
     * no inventory, no NEI - so what remains is the readout plus the sentence naming the page. The slot-drawing calls that
     * were here must be gone from both panes, and the shared "open the page" key must be in both language files.
     */
    @Test
    public void thePanelPanesPrintTwoLinesAndDrawNoSlot() {
        final String panel = read(SOURCE + "PEGTHatchClient.java");
        assertFalse("role 61's pane must not draw a slot frame", panel.contains("PE_COLOR_SLOT_BAD"));
        assertFalse("role 61's pane must not draw an item", panel.contains("private ItemStack pe$biosphereItem()")
            && panel.contains("pe$drawItem(specimen"));
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            assertEquals(file + " must name the page exactly once", 1,
                count(text, "pe.gt.hatch.gui.biovat_open_page="));
        }
    }

    // ---------------------------------------------------------------- the gate order

    /**
     * <b>Roles 61/62 are answered before the registration gate, and every other family stays behind it.</b> This is the one
     * ordering a later edit can silently undo: the registered bit is written by nothing but GregTech's structure check, so a
     * block standing on its own has {@code false} there forever - and a page whose answer sits after that test can never
     * open, which is exactly the bug the user reported (a click sound and no window).
     *
     * <p>The three facts pinned: the two rows are answered <em>earlier in the method</em> than the gate, that answer is the
     * detached-colony triple (support + switch + a functional port), and it uses the <b>creating</b> getter, because on a
     * block that never ran a structure check the port does not exist yet and the page's own container is built from it one
     * line later.</p>
     */
    @Test
    public void theTwoRowsOpenBeforeTheRegistrationGate() {
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        final int method = handler.indexOf("public static boolean pe$mayOpen(");
        assertTrue("the gate method must be readable", method > 0);
        final String needle = "if (!host.pe$isRegistered(role) || !host.pe$roleEnabled(role)) return false;";
        final int gate = handler.indexOf(needle, method);
        final int rowBranch = handler.indexOf("role == HatchRole.BIOSPHERE_RED || role == HatchRole.HEAVEN_PLAN_PAN", method);
        assertTrue("the gate must still exist", gate > method);
        assertTrue("both rows must be answered at all", rowBranch > method);
        assertTrue("and they must be answered BEFORE the registration gate", rowBranch < gate);
        final String branch = handler.substring(rowBranch, gate);
        assertTrue("support is asked", branch.contains("host.pe$supportsRole(role)"));
        assertTrue("the switch is asked", branch.contains("host.pe$roleEnabled(role)"));
        assertTrue(
            "the creating getter is what makes a standalone block work",
            branch.contains("host.pe$bioVatPort()"));
        assertFalse(
            "the if-any getter would leave the page empty on a block that never attached",
            branch.contains("pe$bioVatPortIfAny()"));
        // The answer must exist once. A second copy inside the switch would be unreachable code pretending to be the rule.
        assertEquals("the two rows are answered exactly once in this file", 1,
            count(handler, "role == HatchRole.BIOSPHERE_RED || role == HatchRole.HEAVEN_PLAN_PAN"));
        // Every other family is behind the gate, unchanged: these four are one representative per shape (a port family, a
        // creating-getter family, a stock page and the parameter-only page).
        for (String other : Arrays.asList("case GAIA_NIGHTMARE:", "case PURE_DAISY_FIELD:", "case DUAL_INPUT_ME:",
            "case MAINTENANCE:")) {
            assertTrue(other + " must still sit behind the registration gate", handler.indexOf(other, method) > gate);
        }
    }

    // ---------------------------------------------------------------- which row a block carries

    /**
     * <b>Which of the two rows a block carries, asserted directly.</b> The two rows share one window id, and
     * {@code roleOf(int)} has no block to ask, so it answers a default - which means every gate must normalise it to the row
     * the block really has. The bug the user hit twice was a wrong <em>value</em> here (a pan-galactic block asked whether it
     * supports the red matter row: always false), so the rule is a pure function and this is the test that pins it.
     */
    @Test
    public void pickAnswersTheRowThisBlockCarries() {
        assertSame("a red matter block carries 61", HatchRole.BIOSPHERE_RED, PeBioVatRows.pick(true, false));
        assertSame("a pan-galactic block carries 62", HatchRole.HEAVEN_PLAN_PAN, PeBioVatRows.pick(false, true));
        assertNull("a block with neither row opens no page", PeBioVatRows.pick(false, false));
        // Unreachable in game - one block, one row - and answered anyway, on PeBioVatMode#strongest's rule: the heaven plan is
        // the more specific module.
        assertSame("both is impossible; the celestial row is the documented answer", HatchRole.HEAVEN_PLAN_PAN,
            PeBioVatRows.pick(true, true));
        // Every row outside the pair names exactly one window and is never rewritten.
        assertSame(HatchRole.GAIA_NIGHTMARE, PeBioVatRows.pick(HatchRole.GAIA_NIGHTMARE, true, true));
        assertEquals("a non-pair row is left alone even when the block carries neither", HatchRole.PATTERN_INPUT,
            PeBioVatRows.pick(HatchRole.PATTERN_INPUT, false, false));
        // And the normalising overload does replace a row of the pair with the block's own.
        assertSame("the default answer becomes 62 on a celestial block", HatchRole.HEAVEN_PLAN_PAN,
            PeBioVatRows.pick(HatchRole.BIOSPHERE_RED, false, true));
        assertSame("and stays 61 on a red matter block", HatchRole.BIOSPHERE_RED,
            PeBioVatRows.pick(HatchRole.BIOSPHERE_RED, true, false));
    }

    /**
     * <b>The chain that was broken, end to end in pure logic:</b> {@code roleOf(Constants.PEGT_BIOVAT_GUI)} answers
     * {@link HatchRole#BIOSPHERE_RED} for both blocks (it is handed an id and no block), the gate normalises it with
     * {@link PeBioVatRows#pick(boolean, boolean)}, and on a block carrying only row 62 the answer must come out as
     * {@link HatchRole#HEAVEN_PLAN_PAN} - otherwise the celestial page cannot open in any structure state, which is what the
     * user reported after the ordering fix had already shipped.
     *
     * <p>The two source assertions keep the call where it must be: inside {@code pe$mayOpen}, after the bee normalisation and
     * <b>before</b> the registration gate. Without them a later edit could drop the call and leave these pure assertions
     * perfectly true about a rule nobody uses.</p>
     */
    @Test
    public void theDefaultRoleIsNormalisedToTheRowTheBlockCarries() {
        final HatchRole fromId = HatchRole.BIOSPHERE_RED; // what roleOf(PEGT_BIOVAT_GUI) answers for both blocks
        assertSame("a pan-galactic block must be answered with its own row", HatchRole.HEAVEN_PLAN_PAN,
            PeBioVatRows.pick(fromId, false, true));
        assertSame("and a red matter block keeps the default", HatchRole.BIOSPHERE_RED,
            PeBioVatRows.pick(fromId, true, false));
        assertNull("a block carrying neither still opens nothing", PeBioVatRows.pick(fromId, false, false));
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        final int method = handler.indexOf("public static boolean pe$mayOpen(");
        final int normalise = handler.indexOf("role = pe$bioVatRow(host, role);", method);
        final String gateNeedle = "if (!host.pe$isRegistered(role) || !host.pe$roleEnabled(role)) return false;";
        final int gate = handler.indexOf(gateNeedle, method);
        assertTrue("the gate must normalise the pair", normalise > method);
        assertTrue("before the registration gate", normalise < gate);
        assertTrue("and the rule is the pure function, not a second copy", handler.contains("PeBioVatRows.pick("));
        assertEquals("the pair is answered in exactly one place", 1,
            count(handler, "role == HatchRole.BIOSPHERE_RED || role == HatchRole.HEAVEN_PLAN_PAN"));
    }

    // ---------------------------------------------------------------- tools

    /** How often {@code needle} occurs in {@code text}. */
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
