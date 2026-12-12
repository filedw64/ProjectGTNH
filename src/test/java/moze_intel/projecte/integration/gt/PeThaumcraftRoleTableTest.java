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
import java.util.Locale;

import org.junit.Test;

/**
 * The Thaumcraft family of {@link HatchRole}: the five rows appended behind the Botania eight, and the four contracts
 * they owe once they are in the table - the ordinals the save format froze them at, the family they belong to, the two
 * language files that name them, and the bits they occupy.
 *
 * <p><b>Why this test reads the table and not the blocks.</b> {@code HatchRole} is loadable in this JVM (the other
 * integration tests pin it here), so the enum is asserted through its own accessors: {@code ordinal()} is the persisted
 * bit position, {@code target()} is the family, {@code langKey()} is built from the constructor's first argument. The two
 * Thaumcraft blocks do not exist yet - this wave is the base layer, and no block carries either row - so there is no
 * source list to pin here, and the family contract is asserted instead: a private family carries no GT
 * {@code HatchElement}, which is what keeps these rows out of every GT host list.</p>
 *
 * <p><b>Row numbers and ordinals.</b> This family's own javadoc counts the rows 52 to 56 and calls them "ordinals 51 to
 * 55": a row number is the ordinal plus one, because the fifty-one rows below them are rows 1..51. Everything here is
 * asserted through {@code ordinal()}, never through the row number.</p>
 *
 * <p><b>Two landings, one family.</b> Rows 52 and 53 (the aura core pair) landed in wave 18 with a port, a bridge and a
 * window each; rows 54 to 56 (the celestial three) landed in wave 19 as the <b>base layer</b> only - the rows, their
 * language keys and the two seams behind them, no block, no port, no GUI. Both halves answer the same family, so both are
 * asserted here; the tier each is carried by lives with the blocks, not in this table.</p>
 */
public class PeThaumcraftRoleTableTest {

    /** The five rows of this family, in the order the save format froze them: rows 52..56, ordinals 51..55. */
    private static final HatchRole[] THAUMCRAFT_ROWS = { HatchRole.AURA_CORE_ARCANE, HatchRole.AURA_CORE_CRUCIBLE,
        HatchRole.INFUSION_MATRIX_CELESTIAL, HatchRole.NODE_ANCHOR_CELESTIAL, HatchRole.RESEARCH_TABLE_CELESTIAL };

    /** The row suffixes, in the same order: the constructor's first argument, and the tail of the key each row carries. */
    private static final String[] SUFFIXES = { "aura_core_arcane", "aura_core_crucible", "infusion_matrix_celestial",
        "node_anchor_celestial", "research_table_celestial" };

    /** The three celestial rows wave 19 appended, in the order they were declared: ordinals 53, 54 and 55. */
    private static final HatchRole[] CELESTIAL_ROWS = { HatchRole.INFUSION_MATRIX_CELESTIAL,
        HatchRole.NODE_ANCHOR_CELESTIAL, HatchRole.RESEARCH_TABLE_CELESTIAL };

    /** The ordinal of the first row of this family; the other four follow it. Row 52 is this ordinal plus one. */
    private static final int FIRST_NEW_ORDINAL = 51;

    /**
     * The table as this build has it: the fifty-one rows below, these five, the one PCB factory row and the two private
     * bee rows that were appended after them.
     */
    private static final int TABLE_SIZE = 67;

    private static final String LANG = "src/main/resources/assets/projecte/lang/";

    /**
     * The five rows sit behind the old tail in the order they were declared: the first sits directly behind it - the
     * Botania wave's violent moon, still at ordinal 50, which is what "nothing below them moved" means - and the three
     * rows behind them are the PCB factory row and the bee pair, so the family no longer ends the table. Inserting any
     * of the five anywhere earlier would shift them all and silently rewrite the saved mask of every existing block.
     */
    @Test
    public void theFiveThaumcraftRowsAreTheAppendedTail() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table must be sixty-seven rows: fifty-one before this family, five in it, eleven after it",
            TABLE_SIZE, all.length);
        assertEquals("the wave must start behind the old tail, which must not have moved",
            HatchRole.VIOLENT_MOON, HatchRole.byIndex(FIRST_NEW_ORDINAL - 1));
        for (int i = 0; i < THAUMCRAFT_ROWS.length; i++) {
            final int ordinal = FIRST_NEW_ORDINAL + i;
            assertSame("ordinal " + ordinal + " must be " + THAUMCRAFT_ROWS[i].name(), THAUMCRAFT_ROWS[i],
                all[ordinal]);
            assertEquals("row " + (ordinal + 1) + " must keep its ordinal", ordinal, THAUMCRAFT_ROWS[i].ordinal());
        }
        // 表尾:这一波之后追加了 PCB 一行与蜜蜂两行,所以钉的是"其后恰好三行"——首位是 PCB 行(紧接本族末行),
        // 末位是失乐园那一行收尾。三行都按名字钉,位置不是猜出来的。
        final HatchRole lastOfThisWave = THAUMCRAFT_ROWS[THAUMCRAFT_ROWS.length - 1];
        assertEquals("exactly eleven rows may follow the last row of this wave (wave 25 appended three)", 11,
            TABLE_SIZE - (lastOfThisWave.ordinal() + 1));
        assertSame("the first row behind this wave must be the PCB factory row", HatchRole.PCB_FACTORY,
            all[lastOfThisWave.ordinal() + 1]);
        assertSame("the second must be the red matter bee row", HatchRole.BEE_EDEN_RED,
            all[lastOfThisWave.ordinal() + 2]);
        assertSame("the third must be the celestial bee row", HatchRole.BEE_PARADISE_PAN,
            all[lastOfThisWave.ordinal() + 3]);
        // 表尾三行按序:连续统化,然后是两行细菌培养缸模块(人造生物圈、天国计划)。
        assertSame("the wave-24 tail starts at the continuum row", HatchRole.CONTINUUM_MECHANICS, all[59]);
        assertSame("then the red matter bacterial vat row", HatchRole.BIOSPHERE_RED, all[60]);
        assertSame("then the pan-galactic one", HatchRole.HEAVEN_PLAN_PAN, all[61]);
        assertSame("then the underground-oil guard", HatchRole.OIL_FIELD_GUARD, all[62]);
        assertSame("row 64 is the wireless send bus", HatchRole.WIRELESS_SEND_BUS, all[63]);
        assertSame("row 65 is the manual fluid input hatch", HatchRole.MANUAL_FLUID_INPUT, all[64]);
        assertSame("row 67 ends the table", HatchRole.NYAR_TOUCH_NET, all[66]);
    }

    /**
     * The three celestial rows wave 19 appended sit at ordinals <b>53, 54 and 55</b> - directly behind the aura core
     * pair, at the tail, in the order they were declared - each answering {@link HatchRole.Target#PRIVATE_THAUMCRAFT},
     * each an implemented row, and each named exactly once by both language files.
     *
     * <p><b>Why three rows and not one.</b> They are three different machines of one tier: the infusion matrix that reads
     * {@code PeThaumcraftRecipes.pe$infusion()}, the node anchor that draws essentia through {@link PeEssentiaNetwork},
     * and the research table. One row for three machines would leave the saved mask unable to say which of them a block
     * plays - and the mask is the save format.</p>
     *
     * <p><b>Base layer, and the row still counts as implemented.</b> {@code implemented()} answers "this build has code
     * behind the row": today that code is the two seams, and the ports land in a later wave without this table moving
     * again.</p>
     */
    @Test
    public void theThreeCelestialRowsSitAtTheTailOfTheFamily() {
        final int[] ordinals = { 53, 54, 55 };
        final HatchRole[] all = HatchRole.values();
        for (int i = 0; i < CELESTIAL_ROWS.length; i++) {
            final HatchRole role = CELESTIAL_ROWS[i];
            assertEquals(role.name() + " must sit at the appended ordinal", ordinals[i], role.ordinal());
            assertSame("ordinal " + ordinals[i] + " must be " + role.name(), role, all[ordinals[i]]);
            assertTrue(role.name() + " must be an implemented row", role.implemented());
            assertEquals(role.name() + " must be a private Thaumcraft row", HatchRole.Target.PRIVATE_THAUMCRAFT,
                role.target());
            assertEquals("pe.gt.hatch.role." + SUFFIXES[i + 2], role.langKey());
        }
        // 三行紧接在奥术/坩埚之后并且连续,末位由最后一行收尾:中间插进任何一行都会把序号与掩码一起挪。
        assertEquals("the three must follow the aura core pair directly", HatchRole.AURA_CORE_CRUCIBLE.ordinal() + 1,
            CELESTIAL_ROWS[0].ordinal());
        for (int i = 1; i < CELESTIAL_ROWS.length; i++) {
            assertEquals("the three must be contiguous", CELESTIAL_ROWS[i - 1].ordinal() + 1,
                CELESTIAL_ROWS[i].ordinal());
        }
        assertEquals("the PCB row must sit directly behind the last celestial row",
            CELESTIAL_ROWS[CELESTIAL_ROWS.length - 1].ordinal() + 1, HatchRole.PCB_FACTORY.ordinal());
        // 族内末行不再收尾:PCB 之后又追加了蜜蜂两行与连续统化一行,所以"全表末位"这条改钉连续统化那一行,而 PCB、
        // 蜜蜂两行与族内末行的相邻关系不变。
        assertEquals("the bee pair must sit directly behind the PCB row", HatchRole.PCB_FACTORY.ordinal() + 1,
            HatchRole.BEE_EDEN_RED.ordinal());
        assertEquals("the continuum row must sit directly behind the bee pair",
            HatchRole.BEE_PARADISE_PAN.ordinal() + 1, HatchRole.CONTINUUM_MECHANICS.ordinal());
        // 表尾三行按序(同一条规则在另一处再钉一次):连续统化在前,人造生物圈其次,天国计划收尾。
        assertEquals("behind the continuum row: the bacterial vat pair, the oil guard, and wave 25's three rows plus the"
            + " networking row", 8, all.length - HatchRole.CONTINUUM_MECHANICS.ordinal());
        assertEquals("the continuum row must be followed by the red matter bacterial vat row",
            HatchRole.CONTINUUM_MECHANICS.ordinal() + 1, HatchRole.BIOSPHERE_RED.ordinal());
        assertEquals("and by the pan-galactic one right after it", HatchRole.BIOSPHERE_RED.ordinal() + 1,
            HatchRole.HEAVEN_PLAN_PAN.ordinal());
        assertEquals("then the underground-oil guard row", HatchRole.HEAVEN_PLAN_PAN.ordinal() + 1,
            HatchRole.OIL_FIELD_GUARD.ordinal());
        assertEquals("the oil guard no longer closes it: wave 25 appended the three send rows behind it, and the"
            + " networking row closes the table", HatchRole.NYAR_TOUCH_NET, all[all.length - 1]);
        // 两份 lang 各恰好一次:同一个键写两次只有第一个会被读到,漏一个则面板印出原始键。
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String text = read(LANG + file);
            for (int i = 0; i < CELESTIAL_ROWS.length; i++) {
                final String key = "pe.gt.hatch.role." + SUFFIXES[i + 2];
                assertEquals(file + " must define " + key + " exactly once", 1, count(text, key + "="));
            }
        }
    }

    /**
     * Every row of the family is a live row of a private family: {@code implemented()} answers true (an unimplemented
     * row is drawn as a placeholder and prints no body), the family is {@link HatchRole.Target#PRIVATE_THAUMCRAFT},
     * which carries no GT
     * {@code HatchElement} and therefore never enters a GT host list, and the key is {@code pe.gt.hatch.role.} plus the
     * constructor's own suffix - which is also the row's name, lower case.
     */
    @Test
    public void everyRowIsALivePrivateThaumcraftRow() {
        for (int i = 0; i < THAUMCRAFT_ROWS.length; i++) {
            final HatchRole role = THAUMCRAFT_ROWS[i];
            assertTrue(role.name() + " must be an implemented row", role.implemented());
            assertEquals(role.name() + " must be a private Thaumcraft row", HatchRole.Target.PRIVATE_THAUMCRAFT,
                role.target());
            assertEquals(role.name() + " must be named after its suffix", SUFFIXES[i],
                role.name().toLowerCase(Locale.ROOT));
            assertEquals("pe.gt.hatch.role." + SUFFIXES[i], role.langKey());
        }
        // 私族不是 GT 家族:给它编一个 HatchElement,GT 就会自己去收这些仓,而它们只该由所属方块自己懒创建。
        assertFalse("a private family must not be a GT family", HatchRole.Target.PRIVATE_THAUMCRAFT.standard());
        assertNull("a private family must carry no HatchElement", HatchRole.Target.PRIVATE_THAUMCRAFT.element());
        // 神秘时代族与 Botania 族是两个常量:"detached" 按族常量记账,复用会把这两行默认打开。
        assertFalse("the Thaumcraft pair must not reuse another family's constant",
            HatchRole.Target.PRIVATE_THAUMCRAFT == HatchRole.Target.PRIVATE_BOTANIA);
    }

    /**
     * Both language files name every row exactly once. The key is derived from the enum, and the count is a count over
     * the whole file: a key defined twice is a file only the first of which the loader reads, and a missing one is a role
     * the panel prints as a raw key.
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
     * No row of the family shares a bit with any other row of the table, and each sits exactly at its own
     * {@code 1L << ordinal} - {@code 1L << 51} to {@code 1L << 55}. A shared bit would make two rows one switch in the
     * saved mask, and a moved bit is a moved switch in every save that already carries it.
     */
    @Test
    public void noThaumcraftBitIsSharedWithAnExistingRow() {
        for (int i = 0; i < THAUMCRAFT_ROWS.length; i++) {
            final HatchRole role = THAUMCRAFT_ROWS[i];
            final long bit = 1L << (FIRST_NEW_ORDINAL + i);
            assertEquals(role.name() + " must occupy 1L << " + (FIRST_NEW_ORDINAL + i), bit, role.bit());
            assertEquals(role.name() + " must keep the bit its ordinal names", role.ordinal(),
                Long.numberOfTrailingZeros(role.bit()));
            for (HatchRole other : HatchRole.values()) {
                if (other == role) continue;
                assertEquals(role.name() + " shares a bit with " + other.name(), 0L, other.bit() & role.bit());
            }
        }
        long seen = 0L;
        for (HatchRole role : THAUMCRAFT_ROWS) {
            seen |= role.bit();
        }
        assertEquals("the five rows must occupy five distinct bits", 5, Long.bitCount(seen));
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
        fail("the language files must be readable from the working tree: " + LANG);
        return "";
    }

    /** How many times {@code needle} occurs in {@code text}, non-overlapping, so {@code "a"} in {@code "aa"} is 2. */
    private static int count(String text, String needle) {
        int seen = 0;
        int from = text.indexOf(needle);
        while (from >= 0) {
            seen++;
            from = text.indexOf(needle, from + needle.length());
        }
        return seen;
    }
}
