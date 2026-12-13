package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class PeHatchTierNamesTest {

    private static final String ROLE = "pe.gt.hatch.role.";
    private static final String GUI = "pe.gt.hatch.gui.";
    private static final String DESC = "gt.blockmachines.pe.super_hatch.";

    @Test
    public void parallelUsesTheAmplifierNameUnlessPanGalactic() throws IOException {
        assertTierNames(
            "en_US",
            HatchRole.INFINITE_PARALLEL,
            "Parallel Amplifier Module",
            "Ouroboros Parallel Module",
            false);
        assertTierNames("zh_CN", HatchRole.INFINITE_PARALLEL, "并行增幅模块", "衔尾并行模块", false);
    }

    @Test
    public void manualInputKeepsTheDarkMatterBusAndNamesBothAssemblies() throws IOException {
        assertTierNames("en_US", HatchRole.MANUAL_INPUT_4X4, "Manual Input Bus", "Manual Input Assembly", true);
        assertTierNames("zh_CN", HatchRole.MANUAL_INPUT_4X4, "人工输入总线", "人工输入总成", true);
    }

    @Test
    public void stockingKeepsTheRedMatterNameAndGivesPanGalacticItsOwn() throws IOException {
        assertTierNames(
            "en_US",
            HatchRole.DUAL_INPUT_ME,
            "Super Stocking Input Assembly (ME)",
            "Ultimate Stocking Input Assembly",
            false);
        assertTierNames("zh_CN", HatchRole.DUAL_INPUT_ME, "超级存储输入总成(ME)", "究极存储输入总成", false);
    }

    @Test
    public void hatchTooltipsUseTheTierNamesAndNewTankCapacity() throws IOException {
        for (String locale : new String[] { "en_US", "zh_CN" }) {
            final Map<String, String> lang = readLocale(locale);
            for (String tier : new String[] { "dark_matter", "red_matter", "pan_galactic" }) {
                final String parallelKey = tier.equals("pan_galactic") ? ROLE + tier + ".infinite_parallel"
                    : HatchRole.INFINITE_PARALLEL.langKey();
                assertTrue(tier, lang.get(DESC + tier + ".desc.5").contains(lang.get(parallelKey)));
            }
            assertTrue(lang.get(DESC + "dark_matter.desc.2").contains("12,800,000"));
            for (String tier : new String[] { "red_matter", "pan_galactic" }) {
                final String input = lang.get(DESC + tier + ".desc.2");
                assertTrue(tier, input.contains("2,147,483,647"));
                assertFalse(tier, input.contains("4x4"));
            }
        }
    }

    @Test
    public void bothLocalesProvideTheNewControlsAndFormatTheirValues() throws IOException {
        for (String locale : new String[] { "en_US", "zh_CN" }) {
            final Map<String, String> lang = readLocale(locale);
            for (String suffix : new String[] { "input_circuit_unset", "input_circuit_hint", "input_isolation_on",
                "input_isolation_off", "input_isolation_hint", "atom_multiplier_hint", "manual_assembly_body",
                "manual_assembly_hint", "stocking_pan_hint" }) {
                assertTranslated(lang, locale, GUI + suffix);
            }
            assertTranslated(lang, locale, "pe.gt.stocking.gui.drag_hint");
            for (String suffix : new String[] { "name", "saved", "loaded", "invalid" }) {
                assertTranslated(lang, locale, "pe.gt.hatch.stick." + suffix);
            }
            assertTrue(String.format(lang.get("pe.gt.fluid_cell.amount"), "2,147,483,647").contains("2,147,483,647"));
            assertTrue(String.format(lang.get(GUI + "input_circuit_value"), "24").contains("24"));
            assertTrue(String.format(lang.get(GUI + "atom_multiplier_value"), "1.500").contains("1.500"));
        }
    }

    private static void assertTierNames(String locale, HatchRole role, String commonName, String panName,
        boolean redAssembly) throws IOException {
        final Map<String, String> lang = readLocale(locale);
        assertEquals(locale, commonName, lang.get(role.langKey()));
        assertNull(locale, lang.get(ROLE + "dark_matter." + role.suffix()));
        assertEquals(locale, redAssembly ? panName : null, lang.get(ROLE + "red_matter." + role.suffix()));
        assertEquals(locale, panName, lang.get(ROLE + "pan_galactic." + role.suffix()));
    }

    private static void assertTranslated(Map<String, String> lang, String locale, String key) {
        final String text = lang.get(key);
        assertNotNull(locale + " is missing " + key, text);
        assertFalse(locale + " has an empty value for " + key, text.isEmpty());
    }

    private static Map<String, String> readLocale(String locale) throws IOException {
        final InputStream resource = PeHatchTierNamesTest.class
            .getResourceAsStream("/assets/projecte/lang/" + locale + ".lang");
        assertNotNull(locale, resource);
        final Map<String, String> lang = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final int separator = line.indexOf('=');
                if (separator < 1 || line.charAt(0) == '#') continue;
                final String key = line.substring(0, separator);
                assertNull(locale + " has duplicate key " + key, lang.put(key, line.substring(separator + 1)));
            }
        }
        return lang;
    }
}
