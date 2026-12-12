package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.Test;

/** Source wiring checks for a screen that normally requires an initialized client and font renderer. */
public class PeNyarRolePaneTest {

    private static String source(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("src/main/java/moze_intel/projecte/integration/gt", name + ".java")),
            StandardCharsets.UTF_8);
    }

    @Test
    public void selectingNyarRoutesToItsOwnDrawAndSharesTheOverviewControls() throws IOException {
        String screen = source("PEGTHatchClient");
        assertTrue(screen.contains("if (role == HatchRole.NYAR_TOUCH_NET) return PE_PANE_NYAR;"));
        assertTrue(screen.matches("(?s).*case PE_PANE_NYAR:\\s*pe\\$drawNyarPane\\(\\);\\s*break;.*"));
        assertTrue(screen.contains("if (pe$pane() == PE_PANE_NYAR) pe$initNyarRow("));
        assertTrue(screen.matches("(?s).*if \\(nyarRow\\) \\{\\s*pe\\$initNyarRow\\(.*"));
        assertTrue(screen.contains("requestOpenPage(tileX, tileY, tileZ, HatchRole.NYAR_TOUCH_NET.ordinal())"));
    }

    @Test
    public void stockButtonUsesTheConfirmedFrequencyOnLayoutAndOnReply() throws IOException {
        String screen = source("PEGTHatchClient");
        assertTrue(screen.contains("nyarOpen.enabled = nyarFreq >= PeNyarNet.PE_MIN_FREQ"));
        assertTrue(screen.contains("nyarOpen.enabled = freq >= PeNyarNet.PE_MIN_FREQ"));
        assertTrue(screen.contains("if (nyarField != null && !nyarField.isFocused()) nyarField.setText(pe$nyarText())"));
    }

    @Test
    public void onlyRedAndPanGalacticOfferTheNyarRailEntry() throws IOException {
        assertFalse(supportsNyar("MTEHatchDarkMatterSuper"));
        assertTrue(supportsNyar("MTEHatchRedMatterUltimate"));
        assertTrue(supportsNyar("MTEHatchPanGalactic"));
    }

    /**
     * 那一行左侧的标签与右侧的控件不许各算一遍：详情页的控件从标签带右边起算（带宽由 {@code getStringWidth} 实测，
     * 与绘制读同一个数），总览那一行按控件真正落到的左边界裁自己的按钮。原来的 {@code Math.max(40, w - 122)} 与
     * 右锚定的框在窄窗口里各漂各的，标签会压在框上。
     */
    @Test
    public void nyarRowKeepsItsLabelBandOnNarrowPanels() throws IOException {
        String screen = source("PEGTHatchClient");
        assertTrue(screen.contains("final int contentLeft = pe$pane() == PE_PANE_NYAR"));
        assertTrue(screen.contains("left + 4 + pe$nyarLabelWidth() + PE_NYAR_ROW_GAP"));
        assertTrue(screen.contains("Math.min(font.getStringWidth(pe$nyarLabel()), Math.max(0, pe$panelWidth() / 2 - 4))"));
        assertTrue(screen.contains("Math.max(0, nyarField.xPosition - left - PE_NYAR_ROW_GAP)"));
        assertFalse(screen.contains("Math.max(40, w - PE_NYAR_FIELD_WIDTH"));
        assertTrue(screen.contains("pe$fitNyarLine(pe$nyarLabel(), pe$nyarLabelWidth())"));
    }

    /** 标题那一行"请先在总览里开启"与正文起点必须问同一个谓词，否则未登记的行会白留一行 12px。 */
    @Test
    public void headerHintAndBodyTopAskTheSameQuestion() throws IOException {
        String screen = source("PEGTHatchClient");
        assertTrue(screen.contains("return role != null && !pe$reachable(role) && role != HatchRole.NYAR_TOUCH_NET;"));
        assertTrue(screen.matches("(?s).*if \\(pe\\$headerHintShown\\(role\\)\\) \\{.*"));
        assertTrue(screen.contains("pe$panelTop() + (pe$headerHintShown(role) ? 46 : 34)"));
    }

    private static boolean supportsNyar(String hatch) throws IOException {
        String code = source(hatch);
        int start = code.indexOf("PE_SUPPORTED = HatchRole.setOf(");
        assertTrue(hatch, start >= 0);
        return code.substring(start, code.indexOf(");", start)).contains("HatchRole.NYAR_TOUCH_NET");
    }
}
