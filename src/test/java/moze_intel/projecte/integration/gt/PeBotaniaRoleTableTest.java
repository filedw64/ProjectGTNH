package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.Test;

/**
 * The Botania wave of {@link HatchRole}: eight rows appended behind the BloodMagic four, and the three contracts they owe
 * once they are in the table - the bit each one occupies, the two language files that name it, and the single block of
 * the line that carries it.
 *
 * <p><b>Why the two halves are read differently.</b> {@code HatchRole} is loadable in this JVM (the other integration
 * tests pin it here), so the enum is asserted through its own accessors: {@code ordinal()} is the persisted bit position,
 * {@code target()} is the family, {@code langKey()} is built from the constructor's first argument. The three blocks are
 * not loadable - each extends a GregTech {@code MetaTileEntity}, so even class-loading one needs GregTech - and the rows
 * a block declares are named in one static {@code PE_SUPPORTED} literal of its own source. That mapping is therefore
 * pinned by reading the source as text, the way {@code PeTextWrapTest} reads a language file off the working tree: a row
 * added to the wrong block's list is a row that block does not carry, and here is the only place that can be seen without
 * a running game.</p>
 *
 * <p><b>Row numbers and ordinals.</b> This family's own javadoc counts the rows 44..51 and calls them "ordinals 43 to 50":
 * a row number is the ordinal plus one, because the forty-three rows below them are rows 1..43. Everything here is
 * asserted through {@code ordinal()}, never through the row number.</p>
 */
public class PeBotaniaRoleTableTest {

    /** The eight rows this wave appended, in the order the save format froze them: rows 44..51, ordinals 43..50. */
    private static final HatchRole[] BOTANIA_ROWS = { HatchRole.MANA_VACUUM_DARK, HatchRole.ENDOFLAME_ARRAY_RED,
        HatchRole.CELESTIAL_MANA_OVERFLOW, HatchRole.SAGE_ALCHEMY_RED, HatchRole.SOLAR_TRANSMUTE_CELESTIAL,
        HatchRole.GAIA_NIGHTMARE, HatchRole.PURE_DAISY_FIELD, HatchRole.VIOLENT_MOON };

    /** The row suffixes, in the same order: the constructor's first argument, and the tail of the key each row carries. */
    private static final String[] SUFFIXES = { "mana_vacuum_dark", "endoflame_array_red", "celestial_mana_overflow",
        "sage_alchemy_red", "solar_transmute_celestial", "gaia_nightmare", "pure_daisy_field", "violent_moon" };

    /** The ordinal of the first appended row; the other seven follow it. Row 44 is this ordinal plus one. */
    private static final int FIRST_NEW_ORDINAL = 43;

    /**
     * The table as this build has it, plus the rows appended behind this wave - the five Thaumcraft rows, the single PCB
     * factory row and the private bee pair: the forty-three rows below these eight.
     */
    private static final int TABLE_SIZE = 67;

    private static final String LANG = "src/main/resources/assets/projecte/lang/";
    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    /** The three blocks of the line, in the order the per-row table below lists them: dark, red, celestial. */
    private static final List<String> BLOCKS = Arrays.asList("MTEHatchDarkMatterSuper.java",
        "MTEHatchRedMatterUltimate.java", "MTEHatchPanGalactic.java");

    /**
     * The eight rows are the first eight of the appended tail, in the order they were declared: the first sits directly
     * behind the old tail - the star crushing ritual, still at ordinal 42, which is what "nothing below it moved" means -
     * and eight rows sit behind the last of them, so the wave is no longer the end of the table. Each bit is
     * {@code 1L << ordinal} and the eight are distinct, because a shared bit would make two rows one switch in the saved
     * mask.
     */
    @Test
    public void theEightBotaniaRowsAreTheAppendedTail() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table must be sixty-seven rows: forty-three before this wave, eight in it, sixteen behind it",
            TABLE_SIZE, all.length);
        assertEquals("the wave must start behind the old tail, which must not have moved",
            HatchRole.STAR_CRUSHING_PAN_GALACTIC, HatchRole.byIndex(FIRST_NEW_ORDINAL - 1));
        long seen = 0L;
        for (int i = 0; i < BOTANIA_ROWS.length; i++) {
            final int ordinal = FIRST_NEW_ORDINAL + i;
            assertSame("ordinal " + ordinal + " must be " + BOTANIA_ROWS[i].name(), BOTANIA_ROWS[i], all[ordinal]);
            assertEquals("row " + (ordinal + 1) + " must keep its ordinal", ordinal, BOTANIA_ROWS[i].ordinal());
            assertEquals(BOTANIA_ROWS[i].name() + " must occupy 1L << ordinal", 1L << ordinal, BOTANIA_ROWS[i].bit());
            assertEquals(BOTANIA_ROWS[i].name() + " shares a bit with another row", 0L, seen & BOTANIA_ROWS[i].bit());
            seen |= BOTANIA_ROWS[i].bit();
        }
        assertEquals("eight rows must occupy eight bits", 8, Long.bitCount(seen));
        // 表尾已不属于这一波:神秘时代五行、PCB 一行、蜜蜂两行与连续统化一行追加在它后面。两处都不再靠"表尾倒数第几行"
        // 这种魔法偏移,而是从这一波最后一行的 ordinal 反推:其后恰好九行,且这一行在自己序号上的位置一位不动。
        final HatchRole lastOfThisWave = BOTANIA_ROWS[BOTANIA_ROWS.length - 1];
        assertEquals("exactly sixteen rows must follow the last row of this wave (wave 25 appended three)", 16,
            TABLE_SIZE - (lastOfThisWave.ordinal() + 1));
        assertSame("the wave's last row must still sit where this wave put it", lastOfThisWave,
            all[lastOfThisWave.ordinal()]);
    }

    /**
     * Every one of the eight is a live row of one private family: {@code implemented()} answers true (an unimplemented
     * row is drawn as a placeholder and prints no body), the family is {@link HatchRole.Target#PRIVATE_BOTANIA}, which
     * carries no GT {@code HatchElement} and therefore never enters a GT host list, and the key is
     * {@code pe.gt.hatch.role.} plus the constructor's own suffix - which is also the row's name, lower case.
     */
    @Test
    public void everyRowIsALivePrivateBotaniaRow() {
        for (int i = 0; i < BOTANIA_ROWS.length; i++) {
            final HatchRole role = BOTANIA_ROWS[i];
            assertTrue(role.name() + " must be an implemented row", role.implemented());
            assertEquals(role.name() + " must be a private Botania row", HatchRole.Target.PRIVATE_BOTANIA,
                role.target());
            assertEquals(role.name() + " must be named after its suffix", SUFFIXES[i],
                role.name().toLowerCase(Locale.ROOT));
            assertEquals("pe.gt.hatch.role." + SUFFIXES[i], role.langKey());
        }
        // 私族不是 GT 家族:给它编一个 HatchElement,GT 就会自己去收这些仓,而它们只由所属方块自己懒创建。
        assertFalse("a private family must not be a GT family", HatchRole.Target.PRIVATE_BOTANIA.standard());
        assertNull("a private family must carry no HatchElement", HatchRole.Target.PRIVATE_BOTANIA.element());
    }

    /**
     * Both language files name every row exactly once. The key is derived from the enum, and the count is a count over the
     * whole file: a key defined twice is a file only the first of which the loader reads, and a missing one is a role the
     * panel prints as a raw key.
     */
    @Test
    public void bothLanguagesNameEveryRowExactlyOnce() {
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            for (String suffix : SUFFIXES) {
                final String key = "pe.gt.hatch.role." + suffix;
                assertEquals(file + " must define " + key + " exactly once", 1, count(text, key + "="));
            }
        }
    }

    /**
     * Which block carries which row, exactly: row 44 (the dark matter mana vacuum) on the dark matter block alone, rows
     * 45 (endoflame array) and 47 (sage alchemy) on the red matter block alone, rows 46 (celestial mana overflow), 48
     * (solar transmute) and 49 (gaia nightmare) on the celestial block alone, and rows 50 (daisy field) and 51 (violent
     * moon) on all three - one module at three tiers. A private row is named in {@code pe$supportedRoles()} and nowhere
     * else, so this list is the whole mapping, and an extra name is as much a defect as a missing one: it is a row the
     * panel would offer on a block that cannot drive it.
     */
    @Test
    public void everyRowIsCarriedByExactlyTheBlocksThatNameIt() {
        final String[] sources = new String[BLOCKS.size()];
        for (int b = 0; b < sources.length; b++) {
            sources[b] = read(SOURCE + BLOCKS.get(b));
            assertTrue(BLOCKS.get(b) + " must still declare the set this test reads",
                sources[b].contains("protected Set<HatchRole> pe$supportedRoles()"));
        }
        // 每一行"三个方块里谁有"就是这一波的分档,列顺序与 BLOCKS 一致:暗、红、天界。
        final boolean[][] carried = {
            { true, false, false }, // 44 MANA_VACUUM_DARK
            { false, true, false }, // 45 ENDOFLAME_ARRAY_RED
            { false, false, true }, // 46 CELESTIAL_MANA_OVERFLOW
            { false, true, false }, // 47 SAGE_ALCHEMY_RED
            { false, false, true }, // 48 SOLAR_TRANSMUTE_CELESTIAL
            { false, false, true }, // 49 GAIA_NIGHTMARE
            { true, true, true }, // 50 PURE_DAISY_FIELD
            { true, true, true } }; // 51 VIOLENT_MOON
        for (int i = 0; i < BOTANIA_ROWS.length; i++) {
            final String name = "HatchRole." + BOTANIA_ROWS[i].name();
            for (int b = 0; b < sources.length; b++) {
                final String where = "row " + (FIRST_NEW_ORDINAL + i + 1) + " (" + SUFFIXES[i] + ") in "
                    + BLOCKS.get(b);
                if (carried[i][b]) {
                    assertTrue(where + " must be declared", sources[b].contains(name));
                } else {
                    assertFalse(where + " must not be declared: another block of the line carries it",
                        sources[b].contains(name));
                }
            }
        }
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
                final char[] buffer = new char[8192];
                int read;
                while ((read = reader.read(buffer)) > 0) {
                    text.append(buffer, 0, read);
                }
                return text.toString();
            } catch (IOException e) {
                fail("cannot read " + file + ": " + e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (IOException ignored) {
                        // 只读文件,关不掉也没有可丢的状态。
                    }
                }
            }
        }
        fail("cannot find " + path + ", working directory is " + new File(".").getAbsolutePath());
        return null;
    }

    /** The number of non-overlapping occurrences of {@code needle} in {@code haystack}. */
    private static int count(String haystack, String needle) {
        int found = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) {
            found++;
        }
        return found;
    }
}
