package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.LookupSwitchInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TableSwitchInsnNode;

/**
 * The petrochemical module's delivery to the player: three role names, three pane bodies, three flavour rows and three
 * NEI category names, in both languages, with the wording the user fixed.
 *
 * <p><b>What is pinned here, and what is not.</b> The rules the three rows follow are pinned by
 * {@code PePetrochemicalTest} (twelve table rows, the arbitration, the duration arithmetic) and by
 * {@code PeLayeredFluidOverflowTest}; this class only checks that what the code says about them reaches a language file
 * - and that the two cannot drift apart, because every expected key is <b>derived from the enum and the bytecode</b>
 * rather than copied into the test:</p>
 * <ul>
 * <li>role name: {@code HatchRole#langKey()} is {@code pe.gt.hatch.role.} plus the constant's own suffix, so the key is
 * built from the enum itself;</li>
 * <li>pane body and hint: {@code Screen.pe$noteKey} builds {@code pe.gt.hatch.gui.<enum name, lower case>_body}, again
 * derived, so a renamed constant breaks this test instead of silently emptying the pane;</li>
 * <li>NEI category name: the three constants {@code PePetrochemical.PE_MAP_*} are the {@code unlocalizedName} of the
 * private {@code RecipeMap}s and the i18n key NEI translates, and they are <b>plain text</b> - the row asks for no
 * section sign and no rainbow there, so the value may not carry one either;</li>
 * <li>flavour row: {@code Screen.pe$recipeFlavorName} builds its key from {@code pe.gt.hatch.role.} plus the role's own
 * suffix, so the row exists exactly when the language file names it - no table in the code to fall behind. The compiled
 * method is read here because the class cannot be loaded without GregTech.</li>
 * </ul>
 *
 * <p>The language files are read off the test classpath, the way {@code PeFuelTooltipTest} reads them: the same files
 * the build packages into the jar, so "it compiles" and "the player sees it" are one check.</p>
 */
public class PePetrochemicalLangTest {

    private static final String EN_LANG = "assets/projecte/lang/en_US.lang";
    private static final String ZH_LANG = "assets/projecte/lang/zh_CN.lang";
    /** The role panel, whose handlers live in the {@code Screen} - GT-linked, so only its bytes are readable here. */
    private static final String SCREEN = "moze_intel/projecte/integration/gt/PEGTHatchClient$Screen";
    private static final String FLAVOR_METHOD = "pe$recipeFlavorName";

    private static final List<HatchRole> ROLES = Arrays.asList(
        HatchRole.PETROCHEM_DARK_MATTER,
        HatchRole.PETROCHEM_RED_MATTER,
        HatchRole.PETROCHEM_PAN_GALACTIC);

    /** The row suffixes, in the same order as {@link #ROLES}; the keys of all three groups end in one of these. */
    private static final List<String> SUFFIXES = Arrays.asList(
        "petrochem_dark_matter",
        "petrochem_red_matter",
        "petrochem_pan_galactic");

    /** The player's own wording for the role names, verbatim. */
    private static final List<String> ZH_ROLE = Arrays.asList(
        "极限石化热蒸脱硫优化结构",
        "全局最优蒸馏与整流石化模块",
        "中华石化模块");

    /**
     * The player's own wording for the flavour rows, verbatim - the same string the NEI category carries. Since this
     * version that is the <b>recipe</b> name and no longer the row name: the module keeps its own name, the table it
     * publishes is called something else.
     */
    private static final List<String> ZH_FLAVOR = Arrays.asList(
        "超临界碳链解离",
        "烃类整流",
        "中国石油化工集团");

    /**
     * The English half: one name per row, used by the flavour row's fallback, by {@code en_US.lang} and by NEI, so the
     * three can never disagree. Not a translation of the Chinese - the Chinese names the module, this names the recipe
     * class it publishes.
     */
    private static final List<String> EN_NAMES = Arrays.asList(
        "Supercritical Carbon-Chain Dissociation",
        "Hydrocarbon Rectification",
        "Sinopec Petrochemical Complex");

    /**
     * The NEI category keys: the {@code unlocalizedName} of the three private recipe maps, which is what NEI translates.
     * They are <b>not</b> the row suffixes - the map names drop the {@code petrochem_} prefix the enum carries - so they
     * are taken from the constants themselves rather than rebuilt from a suffix.
     */
    private static final List<String> NEI_KEYS = Arrays.asList(
        PePetrochemical.PE_MAP_DARK,
        PePetrochemical.PE_MAP_RED,
        PePetrochemical.PE_MAP_GALACTIC);

    /** The section sign; a translated NEI category must not carry one (no colour, no obfuscation). */
    private static final char SECTION_SIGN = 0x00A7;

    @Test
    public void roleNamesAndPaneBodiesAreDefinedInBothLanguages() throws Exception {
        for (HatchRole role : ROLES) {
            final String roleKey = role.langKey();
            assertTrue(roleKey + " must read the suffix the enum was built with", roleKey.endsWith("." + suffix(role)));
            assertDefined(roleKey);
            assertDefined("pe.gt.hatch.gui." + suffix(role) + "_body");
            // The hint is the pane's second line; pe$drawNotesPane prints nothing when it is missing, so a missing
            // translation would be invisible rather than wrong.
            assertDefined("pe.gt.hatch.gui." + suffix(role) + "_hint");
        }
    }

    @Test
    public void theRoleNamesReadAsTheUserWroteThem() throws Exception {
        for (int i = 0; i < ROLES.size(); i++) {
            final String key = ROLES.get(i).langKey();
            assertEquals("zh_CN must carry the agreed role name", ZH_ROLE.get(i), entry(ZH_LANG, key));
            final String english = entry(EN_LANG, key);
            assertNotNull("en_US.lang must define " + key, english);
            assertFalse("the English role name must not be the Chinese one", ZH_ROLE.get(i).equals(english));
        }
    }

    @Test
    public void theFlavorRowsAndTheNeiCategoriesShareOneName() throws Exception {
        for (int i = 0; i < SUFFIXES.size(); i++) {
            final String flavor = "pe.gt.hatch.gui.recipe_flavor." + SUFFIXES.get(i);
            final String nei = NEI_KEYS.get(i);
            assertEquals("zh_CN must carry the agreed flavour row", ZH_FLAVOR.get(i), entry(ZH_LANG, flavor));
            assertEquals("en_US must carry the agreed flavour row", EN_NAMES.get(i), entry(EN_LANG, flavor));
            // One name per recipe class: the flavour row the player reads in the panel and the NEI category the same
            // recipes are filed under are the same words, in both languages.
            assertEquals("the NEI category must read like the flavour row (zh_CN)", entry(ZH_LANG, flavor),
                entry(ZH_LANG, nei));
            assertEquals("the NEI category must read like the flavour row (en_US)", entry(EN_LANG, flavor),
                entry(EN_LANG, nei));
        }
    }

    @Test
    public void theNeiCategoriesArePlainText() throws Exception {
        for (String key : NEI_KEYS) {
            assertTrue(key + " must sit in the pe.recipe.petrochemical namespace NEI translates",
                key.startsWith("pe.recipe.petrochemical."));
            for (String path : Arrays.asList(EN_LANG, ZH_LANG)) {
                final String name = entry(path, key);
                assertNotNull(path + " must define " + key, name);
                assertFalse(key + " of " + path + " must not carry a section sign: " + name,
                    name.indexOf(SECTION_SIGN) >= 0);
            }
        }
    }

    @Test
    public void theRecipeMapsAreKeyedByTheConstantNeiTranslates() {
        // The three constants are what PePetrochemical hands recipe maps as their unlocalizedName; the test above then
        // pins the translation of exactly those three strings.
        assertEquals("pe.recipe.petrochemical.dark_matter", PePetrochemical.PE_MAP_DARK);
        assertEquals("pe.recipe.petrochemical.red_matter", PePetrochemical.PE_MAP_RED);
        assertEquals("pe.recipe.petrochemical.pan_galactic", PePetrochemical.PE_MAP_GALACTIC);
    }

    @Test
    public void thePetrochemicalRowsKeepTheirOrdinals() {
        final HatchRole[] all = HatchRole.values();
        assertEquals("the table the language keys are derived from must be 67 rows", 67, all.length);
        for (int i = 0; i < ROLES.size(); i++) {
            final HatchRole role = ROLES.get(i);
            assertEquals("row " + (33 + i) + " is the petrochemical row of " + SUFFIXES.get(i), 33 + i, role.ordinal());
            assertTrue("the row must be implemented, or its pane says so instead of printing the body",
                role.implemented());
            assertEquals("pe.gt.hatch.role." + SUFFIXES.get(i), role.langKey());
        }
        // The three petrochemical rows are no longer near the tail: the reactor trio, the BloodMagic four and the Botania
        // eight were appended behind them, so the trio is pinned where that wave put it and the end of the table is named
        // too - a row added at the top, or any of those moving, breaks one of these lines.
        assertEquals(HatchRole.SELF_CONTROL_REACTOR, all[36]);
        assertEquals(HatchRole.MOX_REACTOR_DREAM, all[37]);
        assertEquals(HatchRole.PHONON_CIRCULATION, all[38]);
        // Botania 最后一行仍是 ordinal 50（行号 51）；表尾已被神秘时代两行接走，但这一行的位置一位不动。
        assertEquals("the Botania wave's last row must keep its ordinal", HatchRole.VIOLENT_MOON, all[50]);
    }

    @Test
    public void theFlavorMethodDerivesItsKeyFromTheRole() throws Exception {
        final MethodNode method = only(bytes(SCREEN), FLAVOR_METHOD);
        final List<String> constants = constants(method);
        // One prefix, no per-role key: the row exists exactly when the language file names it, which is what lets a new
        // recipe name ship as a language edit instead of a code change.
        assertEquals("the method must build every flavour key from one prefix", 1,
            countPrefix(constants, "pe.gt.hatch.gui.recipe_flavor."));
        assertTrue("the method must ask the role for its own suffix instead of listing roles in a table",
            calls(method, "pe$roleSuffix"));
        assertEquals("a switch in this method is the table this version replaced with the language file", -1,
            switchLabels(method));
        // The three rows this class is about are still named in both languages, derived from the enum as above.
        for (String suffix : SUFFIXES) {
            assertDefined("pe.gt.hatch.gui.recipe_flavor." + suffix);
        }
    }

    /** Whether {@code method} invokes a method of that name on this build. */
    private static boolean calls(MethodNode method, String name) {
        for (AbstractInsnNode instruction : code(method)) {
            if (instruction instanceof MethodInsnNode && name.equals(((MethodInsnNode) instruction).name)) return true;
        }
        return false;
    }

    /** Both languages define {@code key} with a non-empty value. */
    private static void assertDefined(String key) throws Exception {
        for (String path : Arrays.asList(EN_LANG, ZH_LANG)) {
            final String value = entry(path, key);
            assertNotNull(path + " must define " + key, value);
            assertFalse(path + " must not leave " + key + " empty", value.trim().isEmpty());
        }
    }

    /** The suffix of {@code role} - its name, lower case, which is what every key of all three groups ends in. */
    private static String suffix(HatchRole role) {
        return role.name().toLowerCase(Locale.ROOT);
    }

    /** The value of {@code key} in the {@code KEY=value} line of {@code path}, or null when the file has no such line. */
    private static String entry(String path, String key) throws Exception {
        final InputStream in = loader().getResourceAsStream(path);
        assertNotNull(path + " must be on the test classpath", in);
        if (in == null) return null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(key + "=")) return line.substring(key.length() + 1);
            }
        }
        return null;
    }

    private static ClassLoader loader() {
        return PePetrochemicalLangTest.class.getClassLoader();
    }

    /** The bytes of a class of this build by internal name - the only way a GT-linked class can be read here. */
    private static ClassNode bytes(String internalName) throws Exception {
        final ClassNode node = new ClassNode();
        final InputStream in = loader().getResourceAsStream(internalName + ".class");
        assertNotNull(internalName + ".class is not on the test classpath", in);
        try {
            new ClassReader(in).accept(node, 0);
        } finally {
            if (in != null) in.close();
        }
        return node;
    }

    private static MethodNode only(ClassNode node, String name) {
        MethodNode found = null;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(name)) continue;
            assertEquals(name + " is declared once", null, found);
            found = method;
        }
        assertNotNull(name + " is declared", found);
        return found;
    }

    /** The string constants of {@code method}, in bytecode order. */
    private static List<String> constants(MethodNode method) {
        final List<String> out = new ArrayList<>();
        for (AbstractInsnNode instruction : code(method)) {
            if (instruction instanceof LdcInsnNode && ((LdcInsnNode) instruction).cst instanceof String) {
                out.add((String) ((LdcInsnNode) instruction).cst);
            }
        }
        return out;
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        final List<AbstractInsnNode> out = new ArrayList<>();
        for (AbstractInsnNode instruction = method.instructions.getFirst(); instruction != null;
            instruction = instruction.getNext()) {
            out.add(instruction);
        }
        return out;
    }

    private static int countPrefix(List<String> constants, String prefix) {
        int count = 0;
        for (String constant : constants) {
            if (constant.startsWith(prefix)) count++;
        }
        return count;
    }

    /**
     * The number of case labels of the one switch in {@code method}, or -1 when the method has none. A {@code switch} on
     * an enum compiles to a lookup on a synthetic map, so the shape to look for is the two switch instructions javac
     * emits, not the enum constants; and a dense {@code tableswitch} pads the gaps of that map with the default label,
     * which is why the default is not counted.
     */
    private static int switchLabels(MethodNode method) {
        for (AbstractInsnNode instruction : code(method)) {
            if (instruction instanceof LookupSwitchInsnNode) {
                return nonDefault(((LookupSwitchInsnNode) instruction).labels, ((LookupSwitchInsnNode) instruction).dflt);
            }
            if (instruction instanceof TableSwitchInsnNode) {
                return nonDefault(((TableSwitchInsnNode) instruction).labels, ((TableSwitchInsnNode) instruction).dflt);
            }
        }
        return -1;
    }

    private static int nonDefault(List<? extends AbstractInsnNode> labels, AbstractInsnNode dflt) {
        int count = 0;
        for (AbstractInsnNode label : labels) {
            if (label != dflt) count++;
        }
        return count;
    }
}
