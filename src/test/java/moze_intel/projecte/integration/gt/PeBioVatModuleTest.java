package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import bartworks.common.loaders.RadioHatchMaterialLoader.RadioHatchMaterial;

/**
 * <b>The two bacterial vat rows (61/62), as far as a JVM without GregTech can see them.</b> Five things are pinned here:
 * the two rows' <em>place in the save format</em>, the three blocks' <em>carried-row sets</em>, the arbitration between the
 * two modes, the radioactive lookup that row 61 answers with, and the two language files' keys.
 *
 * <p><b>Why the sources and not the blocks.</b> {@link HatchRole} is loadable in this JVM (every role-table test here pins
 * it) but a block is not: {@code MTEHatchRedMatterUltimate} extends a GregTech {@code MetaTileEntity} and constructing one
 * needs a formed tile, so {@code pe$supportedRoles()}, {@code pe$bioVatMode()} and the slot movers can only be seen in
 * game. What <em>can</em> be pinned here is everything they are built out of - the row table, the pure lookup
 * ({@link PeBioVatSievert}), the pure arbitration ({@link PeBioVatMode#strongest}) and the source-level wiring that has to
 * exist for the rows to reach a block at all. The carried-row sets are therefore read off the block sources as text,
 * exactly the way {@code PeBotaniaRoleTableTest} reads them: a row named in a block's {@code pe$supportedRoles()} and
 * nowhere else is the whole mapping, and an extra name is as much a defect as a missing one.</p>
 *
 * <p><b>What is deliberately not asserted.</b> The four-state answer of {@code pe$bioVatMode()} (row off / slot empty /
 * item not in the table / all three satisfied) lives in the block and is re-derived from the two accessors plus
 * {@link PeBioVatSievert}; the parts of it that are pure - the lookup's hit and its four misses - are pinned below.</p>
 */
public class PeBioVatModuleTest {

    /** The two rows of this wave, in the order they must appear at the end of the table. */
    private static final HatchRole BIOSPHERE = HatchRole.BIOSPHERE_RED;

    private static final HatchRole HEAVEN = HatchRole.HEAVEN_PLAN_PAN;

    /** The ordinal of row 61: the table is sixty-two rows and these two are the last. */
    private static final int BIOSPHERE_ORDINAL = 60;

    private static final int HEAVEN_ORDINAL = 61;

    /** Suffixes of the two rows, i.e. the tail of every language key they own. */
    private static final String BIOSPHERE_SUFFIX = "biosphere_red";

    private static final String HEAVEN_SUFFIX = "heaven_plan_pan";

    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    private static final String LANG = "src/main/resources/assets/projecte/lang/";

    /** The three blocks of the line: dark matter carries neither of the two rows. */
    private static final List<String> BLOCKS = Arrays.asList("MTEHatchDarkMatterSuper.java",
        "MTEHatchRedMatterUltimate.java", "MTEHatchPanGalactic.java");

    // ---------------------------------------------------------------- (a) the two rows in the save format

    /**
     * <b>Two rows, appended at the end, on ordinals 60 and 61.</b> The ordinal is the bit position of the saved mask
     * ({@link HatchRole#bit()}), so a row that moved would silently rewrite what every placed block has switched on - which
     * is why these two may only ever be appended, and why the assertion is on the numbers and not on "the last two".
     *
     * <p>Both are <b>live</b> rows ({@code implemented}, or the panel would draw a placeholder and print no status), both
     * are <b>standard</b> output-bus rows - the family {@code HatchRoles.pe$attach} files the block into the host's
     * {@code mOutputBusses} with, which is the only reason the host-side injection can find the block - and neither owns a
     * port, so the row must not bring a whitelist entry of its own.</p>
     */
    @Test
    public void theTwoRowsCloseTheFrozenTable() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table must be sixty-seven rows: wave 25 appended the send rows behind the oil guard", 67, all.length);
        assertSame("row 61 must be the red matter bacterial vat row", BIOSPHERE, all[BIOSPHERE_ORDINAL]);
        assertSame("row 62 must be the pan-galactic one", HEAVEN, all[HEAVEN_ORDINAL]);
        assertEquals("the ordinal is the save format", BIOSPHERE_ORDINAL, BIOSPHERE.ordinal());
        assertEquals("the ordinal is the save format", HEAVEN_ORDINAL, HEAVEN.ordinal());
        assertEquals("one row, one bit", 1L << BIOSPHERE_ORDINAL, BIOSPHERE.bit());
        assertEquals("one row, one bit", 1L << HEAVEN_ORDINAL, HEAVEN.bit());
        // The bit of the row that used to close the table must not have moved: that is the whole promise of "append only".
        assertEquals("the previous tail must keep its bit", 59, HatchRole.CONTINUUM_MECHANICS.ordinal());
        for (HatchRole role : Arrays.asList(BIOSPHERE, HEAVEN)) {
            assertTrue(role.name() + " must have code behind it", role.implemented());
            assertEquals(role.name() + " lives in the output bus slot", HatchRole.Target.OUTPUT_BUS, role.target());
            assertTrue(role.name() + " must be a GregTech family", role.target().standard());
            assertEquals("the wave that added it", 23, role.wave());
        }
        assertEquals("pe.gt.hatch.role." + BIOSPHERE_SUFFIX, BIOSPHERE.langKey());
        assertEquals("pe.gt.hatch.role." + HEAVEN_SUFFIX, HEAVEN.langKey());
        assertEquals(BIOSPHERE_SUFFIX, BIOSPHERE.suffix());
        assertEquals(HEAVEN_SUFFIX, HEAVEN.suffix());
        assertEquals("a suffix is the constant's own name, lower case", BIOSPHERE_SUFFIX,
            BIOSPHERE.name().toLowerCase(Locale.ROOT));
        assertEquals("a suffix is the constant's own name, lower case", HEAVEN_SUFFIX,
            HEAVEN.name().toLowerCase(Locale.ROOT));
        assertEquals("the index is the ordinal", BIOSPHERE, HatchRole.byIndex(BIOSPHERE_ORDINAL));
        assertEquals("the index is the ordinal", HEAVEN, HatchRole.byIndex(HEAVEN_ORDINAL));
    }

    // ---------------------------------------------------------------- (b) which block carries which row

    /**
     * <b>Row 61 on the red matter block alone, row 62 on the pan-galactic block alone, and neither on the dark matter
     * block</b> - which is the row of the line that carries no bacterial vat module at all. The sets are read off the
     * sources because a block cannot be built here; a name in the wrong file is the defect this test exists for, since a
     * row the panel offers on a block that cannot drive it is worse than a missing row.
     *
     * <p>Both blocks must also declare the frozen contract and implement its three methods, because the host side reads
     * them and nothing else ({@code PeBioVatModule}'s javadoc): a block that carried a row without implementing the
     * interface would be a vat that silently never hears from it.</p>
     */
    @Test
    public void everyRowIsCarriedByExactlyTheBlocksThatNameIt() {
        final boolean[][] carried = {
            { false, true, false }, // 61 BIOSPHERE_RED - the red matter block alone
            { false, false, true } }; // 62 HEAVEN_PLAN_PAN - the pan-galactic block alone
        final HatchRole[] rows = { BIOSPHERE, HEAVEN };
        final String[] sources = new String[BLOCKS.size()];
        for (int b = 0; b < sources.length; b++) {
            sources[b] = read(SOURCE + BLOCKS.get(b));
            assertTrue(BLOCKS.get(b) + " must still declare the set this test reads",
                sources[b].contains("protected Set<HatchRole> pe$supportedRoles()"));
        }
        for (int i = 0; i < rows.length; i++) {
            final String name = "HatchRole." + rows[i].name();
            for (int b = 0; b < sources.length; b++) {
                final String where = "row " + (rows[i].ordinal() + 1) + " (" + rows[i].suffix() + ") in "
                    + BLOCKS.get(b);
                if (carried[i][b]) {
                    assertTrue(where + " must be declared", sources[b].contains(name));
                } else {
                    assertFalse(where + " must not be declared: another block of the line carries it",
                        sources[b].contains(name));
                }
            }
        }
        // The contract itself: declared on both carriers, and all three methods answered by each of them.
        for (String block : Arrays.asList("MTEHatchRedMatterUltimate.java", "MTEHatchPanGalactic.java")) {
            final String source = read(SOURCE + block);
            assertTrue(block + " must implement the frozen contract", source.contains("implements PeBioVatModule"));
            for (String method : Arrays.asList("pe$bioVatMode", "pe$bioVatSievert", "pe$bioVatCultures")) {
                assertTrue(block + " must answer " + method, source.contains(method));
            }
        }
        // And the dark matter block must stay out of it entirely: it carries neither row, so it must not implement either.
        final String dark = read(SOURCE + "MTEHatchDarkMatterSuper.java");
        assertFalse("the dark matter block must not carry a bacterial vat row",
            dark.contains("HatchRole." + BIOSPHERE.name()) || dark.contains("HatchRole." + HEAVEN.name()));
    }

    // ---------------------------------------------------------------- (c) the arbitration

    /**
     * <b>{@link PeBioVatMode#strongest} over every combination, including {@code null}.</b> The rule is the whole of the
     * arbitration between the two blocks: a structure may hold both modules and nobody asks them to find each other, so
     * the host folds their answers with this one function. HEAVEN beats BIOSPHERE, NONE loses to both, and every pair is
     * commutative - a fold that depended on the order would make the machine's behaviour depend on hatch list order.
     */
    @Test
    public void theArbitrationIsTotalAndCommutative() {
        final PeBioVatMode[] modes = PeBioVatMode.values();
        assertEquals("three modes, no more", 3, modes.length);
        final PeBioVatMode none = PeBioVatMode.NONE;
        final PeBioVatMode biosphere = PeBioVatMode.BIOSPHERE;
        final PeBioVatMode heaven = PeBioVatMode.HEAVEN;
        // The nine combinations, spelled out: the answer is the stronger of the two, and NONE is the identity.
        assertEquals(none, PeBioVatMode.strongest(none, none));
        assertEquals(biosphere, PeBioVatMode.strongest(none, biosphere));
        assertEquals(heaven, PeBioVatMode.strongest(none, heaven));
        assertEquals(biosphere, PeBioVatMode.strongest(biosphere, none));
        assertEquals(heaven, PeBioVatMode.strongest(heaven, none));
        assertEquals(biosphere, PeBioVatMode.strongest(biosphere, biosphere));
        assertEquals("HEAVEN must beat BIOSPHERE", heaven, PeBioVatMode.strongest(biosphere, heaven));
        assertEquals("HEAVEN must beat BIOSPHERE in either order", heaven, PeBioVatMode.strongest(heaven, biosphere));
        assertEquals(heaven, PeBioVatMode.strongest(heaven, heaven));
        // A null answer counts as NONE, which is what an unattached or switched off module may hand over.
        assertEquals(none, PeBioVatMode.strongest(null, null));
        assertEquals(biosphere, PeBioVatMode.strongest(null, biosphere));
        assertEquals(heaven, PeBioVatMode.strongest(null, heaven));
        assertEquals(biosphere, PeBioVatMode.strongest(biosphere, null));
        assertEquals(heaven, PeBioVatMode.strongest(heaven, null));
        // Commutative and associative over the whole domain: a fold must not depend on the order the hatches are listed in.
        for (PeBioVatMode a : modes) {
            for (PeBioVatMode b : modes) {
                assertEquals(a + "/" + b + " must not depend on the order", PeBioVatMode.strongest(a, b),
                    PeBioVatMode.strongest(b, a));
                for (PeBioVatMode c : modes) {
                    assertEquals(a + "/" + b + "/" + c + " must not depend on the grouping",
                        PeBioVatMode.strongest(PeBioVatMode.strongest(a, b), c),
                        PeBioVatMode.strongest(a, PeBioVatMode.strongest(b, c)));
                }
            }
        }
        // The declared order is the strength order: strongest() reads ordinals, so the constants are the rule.
        assertEquals(none, modes[0]);
        assertEquals(biosphere, modes[1]);
        assertEquals("HEAVEN must be the strongest mode", heaven, modes[2]);
    }

    // ---------------------------------------------------------------- (d) the radioactive lookup

    /**
     * <b>Row 61's only arithmetic: the table's own {@code recipeSievert} for the stack in the slot, or {@code 0}.</b> The
     * hit is a material the table knows; the four misses are an empty slot, a stack of a different item, an empty table and
     * no table at all - each of which is a state the row must answer {@code NONE} in, so each is pinned here rather than
     * left to the block.
     *
     * <p>The table is a parameter of the rule on purpose ({@link PeBioVatSievert}), so this test builds its own two-row
     * table and never depends on how far Bartworks' preinit has got: what is asserted is the <em>rule</em>, and the
     * production overload is the same call with the loader's live list.</p>
     */
    @Test
    public void theRadioactiveLookupAnswersTheMaterialsOwnSievert() {
        final Item radioactive = new Item();
        final Item harmless = new Item();
        final ItemStack rod = new ItemStack(radioactive, 1);
        final List<RadioHatchMaterial> table = new ArrayList<>();
        table.add(new RadioHatchMaterial(new ItemStack(harmless, 1), 5, (byte) 1));
        table.add(new RadioHatchMaterial(rod, 83, (byte) 2));
        assertEquals("the material's own recipeSievert, unchanged", 83, PeBioVatSievert.pe$sievertOf(rod, table));
        // Size is not radioactivity: one specimen and a stack of them stand for the same material and the same number.
        assertEquals("a stack of the same item answers the same", 83,
            PeBioVatSievert.pe$sievertOf(new ItemStack(radioactive, 64), table));
        assertEquals("the first matching row wins, in table order", 5,
            PeBioVatSievert.pe$sievertOf(new ItemStack(harmless, 1), table));
        // The four misses: a wrong item, an empty slot, an empty table, no table at all.
        assertEquals("an item outside the table is 0 sievert", 0,
            PeBioVatSievert.pe$sievertOf(new ItemStack(new Item(), 1), table));
        assertEquals("an empty slot is 0 sievert", 0, PeBioVatSievert.pe$sievertOf(null, table));
        assertEquals("a zero sized stack is no specimen", 0,
            PeBioVatSievert.pe$sievertOf(new ItemStack(radioactive, 0), table));
        assertEquals("an empty table answers nothing", 0,
            PeBioVatSievert.pe$sievertOf(rod, new ArrayList<RadioHatchMaterial>()));
        assertEquals("a missing table answers nothing", 0, PeBioVatSievert.pe$sievertOf(rod, null));
        // The rule does not mutate what it is handed: a second call must answer the same, and the stack is untouched.
        assertEquals("the lookup must not consume or change the specimen", 1, rod.stackSize);
        assertEquals("and it answers the same twice", 83, PeBioVatSievert.pe$sievertOf(rod, table));
    }

    // ---------------------------------------------------------------- (d2) the dish gate

    /**
     * <b>Only a culture dish may be recorded in role 62's ghost slots.</b> Without the gate a player could record any item,
     * the panel would print "1 dish" and the row would switch on against a specimen no Bacterial Vat recipe can match -
     * a module that looks enabled and never works. The predicate is the item <em>identity</em> of Bartworks' dish; its NBT
     * carries only which culture, which is the host's business.
     *
     * <p>Two bare {@link Item} instances stand in for "a dish" and "not a dish": identity is the whole of the rule
     * ({@link PeBioVatDish}), so no Bartworks registry has to be up for this to be provable.</p>
     */
    @Test
    public void theGhostSlotsOnlyTakePetriDishes() {
        final Item dish = new Item();
        final Item notADish = new Item();
        assertTrue("a stack of the dish item is a dish", PeBioVatDish.pe$isPetriDish(new ItemStack(dish, 1), dish));
        // NBT and size are not the identity: a dish with a culture and a stack of them are both dishes.
        final ItemStack culture = new ItemStack(dish, 1);
        culture.setTagCompound(new NBTTagCompound());
        assertTrue("a dish carrying a culture is still a dish", PeBioVatDish.pe$isPetriDish(culture, dish));
        assertTrue("a whole stack of dishes is still a dish", PeBioVatDish.pe$isPetriDish(new ItemStack(dish, 64), dish));
        assertFalse("another item is not a dish", PeBioVatDish.pe$isPetriDish(new ItemStack(notADish, 1), dish));
        assertFalse("an empty slot is not a dish", PeBioVatDish.pe$isPetriDish(null, dish));
        assertFalse("a zero sized stack is no dish", PeBioVatDish.pe$isPetriDish(new ItemStack(dish, 0), dish));
        // An unresolved dish item (no Bartworks dish row) must refuse everything rather than accept everything.
        assertFalse("an unknown dish item accepts nothing", PeBioVatDish.pe$isPetriDish(new ItemStack(dish, 1), null));
    }

    // ---------------------------------------------------------------- (e) the language keys
    /**
     * <b>Both files name the two rows and every string their two slot panes print, each exactly once.</b> A key defined
     * twice is a file only the first line of which the loader reads, and a missing one is raw text on the panel - which is
     * why the count is over the whole file and not "contains". The key names are built from the row's own suffix and the
     * pane's use sites, so a renamed constant breaks this test instead of silently emptying a pane.
     */
    @Test
    public void bothLanguagesNameTheTwoRowsAndTheirSlotPanes() {
        final List<String> keys = new ArrayList<>();
        for (String suffix : Arrays.asList(BIOSPHERE_SUFFIX, HEAVEN_SUFFIX)) {
            keys.add("pe.gt.hatch.role." + suffix);
            keys.add("pe.gt.hatch.gui." + suffix + "_slot_hint");
        }
        // The strings each pane prints itself, on top of the two above.
        keys.add("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_slot_empty");
        keys.add("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_no_sievert");
        keys.add("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_sievert");
        keys.add("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_not_radioactive");
        keys.add("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_held");
        keys.add("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_count");
        keys.add("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_enabled");
        keys.add("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_missing");
        // The refusal line: a slot holding something that is not a dish says so instead of leaving a red frame unexplained.
        keys.add("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_needs_dish");
        // The sentence only the ghost row has: it takes nothing, so it is the one row that must say so.
        keys.add("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_ghost");
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            for (String key : keys) {
                assertEquals(file + " must define " + key + " exactly once", 1, count(text, key + "="));
            }
        }
        // The one sentence the two rows differ in has to be there: one slot holds the item, the other only copies it.
        assertTrue("the biosphere pane must say the block holds the item",
            read(LANG + "en_US.lang").contains("pe.gt.hatch.gui." + BIOSPHERE_SUFFIX + "_held="));
        assertTrue("the heaven pane must say nothing is taken from the player",
            read(LANG + "en_US.lang").contains("pe.gt.hatch.gui." + HEAVEN_SUFFIX + "_ghost="));
    }

    // ---------------------------------------------------------------- (f) the NEI drag path

    /**
     * <b>The ghost-dish message has a discriminator of its own, and no two messages of this mod share one.</b> A duplicate
     * id is not a compile error and not a test error either - it is a silent decode of one message's bytes as another's
     * class at runtime, which is exactly the class of defect a table like this pins cheaply. The ids are read out of the
     * source rather than the compiled classes because the registration lives in a static init that needs Forge.
     */
    @Test
    public void theGhostDishMessageOwnsItsDiscriminator() {
        final String network = read(SOURCE + "PEGTHatchNetwork.java");
        final java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("registerMessage\\([^;]*?,\\s*(\\d+),\\s*Side\\.")
            .matcher(network);
        final List<Integer> ids = new ArrayList<>();
        while (matcher.find()) ids.add(Integer.valueOf(matcher.group(1)));
        assertFalse("the registration table must be readable", ids.isEmpty());
        final java.util.Set<Integer> unique = new java.util.HashSet<>(ids);
        assertEquals("every message must have its own discriminator: " + ids, ids.size(), unique.size());
        assertTrue("the ghost-dish message must be registered with a discriminator of its own (10)",
            unique.contains(Integer.valueOf(10)));
        assertTrue("and it must be the one that names PeNeiGhostDishMessage",
            network.contains("PeNeiGhostDishMessage.Handler.class"));
        assertTrue("client to server", network.contains("PeNeiGhostDishMessage.class, 10, Side.SERVER"));
    }

    /**
     * <b>NEI stays out of the panel's own classes.</b> {@code PeNeiGhostDishBridge} extends a NEI type, so it may only ever
     * be resolved after NEI has been found present; that is what {@code PeNeiGhostDishHook} is for, and the proof is that
     * the hook (the class the panel calls) and the panel itself import nothing from {@code codechicken}. If a NEI import
     * ever appears in either of them, a pack without NEI would fail to load the role panel at all - the failure this test
     * exists to prevent.
     */
    @Test
    public void neiIsConfinedToTheBridgeClass() {
        for (String plain : Arrays.asList("PeNeiGhostDishHook.java", "PEGTHatchClient.java")) {
            assertFalse(plain + " must not import a NEI type", read(SOURCE + plain).contains("import codechicken"));
        }
        final String hook = read(SOURCE + "PeNeiGhostDishHook.java");
        // The two string checks, in the order they have to happen: the mod, then the API type, and the API type only as a
        // resource name (no class is loaded by asking the class loader for a .class entry).
        assertTrue("the hook must ask whether NEI is loaded", hook.contains("NotEnoughItems"));
        assertTrue("the hook must ask for the adapter as a resource", hook.contains("codechicken.nei.api.INEIGuiAdapter"));
        assertTrue("and only then reach the bridge", hook.contains("PeNeiGhostDishBridge.pe$install()"));
        assertTrue("a NEI type is allowed exactly here", read(SOURCE + "PeNeiGhostDishBridge.java").contains("import codechicken.nei.api.INEIGuiAdapter"));
    }

    // ---------------------------------------------------------------- tools

    /** How often {@code needle} occurs in {@code text} - the whole file, so a duplicated key counts twice. */
    private static int count(String text, String needle) {
        int found = 0;
        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + 1)) {
            found++;
        }
        return found;
    }

    /**
     * The whole file as text, found the way {@code Gradle} launches the tests (the project root is the working directory)
     * with a fallback for an IDE that runs them from the module or the repository root. A missing file fails the test
     * rather than silently asserting on an empty string.
     */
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
                        // A failed close is not worth failing the assertion over; the text is already in hand.
                    }
                }
            }
            return text.toString();
        }
        throw new AssertionError("file not found from any test root: " + path);
    }
}
