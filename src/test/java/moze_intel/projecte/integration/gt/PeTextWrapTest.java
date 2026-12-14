package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * 折行规则的单测：<b>纯函数 + 假测宽器</b>，所以这里不需要 {@code FontRenderer}、也不需要 {@code Minecraft}。
 *
 * <p>假测宽器是本次交付里"面板宽度"的唯一模型：<b>ASCII 6px、宽字符（码点 &gt;= 0x2E80）9px</b>，每行预算
 * {@link #WIDTH} = 228px，即面板 236px 减去左右各 4px 的边距。真实渲染用的是 {@code fontRendererObj.getStringWidth}，
 * 逐字宽度互有出入（{@code i} 只有 2px、空格 4px），所以这个模型是<b>保守的近似</b>：报告里的行数是"按模型算"，
 * 面板上真正的行数由运行时的测宽函数决定，而折行规则两边完全相同。</p>
 *
 * <p>zh_CN 的那几条长文案从 {@code src/main/resources/assets/projecte/lang/zh_CN.lang} 读出来，不在这里抄一份：
 * 抄一份的那天起，测试就不再证明"面板里那条文案放得下"了。</p>
 */
public class PeTextWrapTest {

    /** 面板内容宽度：{@code PE_PANEL_WIDTH} 236 减左右各 4px（{@code pe$drawBodyLine} 起点与右边距）。 */
    private static final int WIDTH = 228;

    /** 每行的像素宽：ASCII 6、宽字符 9（见类注释：这是模型，不是真实字形宽度）。 */
    private static final PeTextWrap.Measure FONT = new PeTextWrap.Measure() {

        @Override
        public int widthOf(String text) {
            int width = 0;
            for (int i = 0; i < text.length();) {
                final int codePoint = text.codePointAt(i);
                i += Character.charCount(codePoint);
                width += codePoint >= 0x2E80 ? 9 : 6;
            }
            return width;
        }
    };

    /**
     * 走 note pane 的 22 个角色（{@code PEGTHatchClient#pe$hasNotes} 的那张表），它们的说明文字就是这里要折的东西。
     */
    private static final List<String> NOTE_ROLES = Arrays.asList("catalyst", "bulk_catalyst", "data_orb", "data_access",
        "uncertainty_parser", "water_intake", "air_intake", "cloud_server", "probability_collapse", "multiverse_collapse",
        "cosmic_energy", "boundless_harmony", "celestial_divergence", "spacetime_stasis", "hyperspacetime_boost",
        "spectral_decomposition", "atom_spectral", "hot_ingot_zero_cooling", "hot_ingot_heat_transfer",
        "petrochem_dark_matter", "petrochem_red_matter", "petrochem_pan_galactic");

    // ---------------------------------------------------------------- 规则本身

    /** 纯 ASCII 按词断，行首行尾都不留空格。 */
    @Test
    public void asciiBreaksOnWordBoundaries() {
        assertEquals(Arrays.asList("aaa", "bbb", "ccc"), PeTextWrap.wrap("aaa bbb ccc", 24, FONT));
    }

    /** 纯 CJK 逐字断：18px 一行正好两个汉字。 */
    @Test
    public void cjkBreaksBetweenIdeographs() {
        assertEquals(Arrays.asList("石油", "原油"), PeTextWrap.wrap("石油原油", 18, FONT));
    }

    /** 中英混排：拉丁词之间的空格留在行内，换行处不带行首空格。 */
    @Test
    public void mixedTextKeepsTheWordSpaceAndNeverStartsALineWithOne() {
        final List<String> lines = PeTextWrap.wrap("EU/t \u6052 512", 40, FONT);
        assertEquals(Arrays.asList("EU/t \u6052", "512"), lines);
    }

    /** 一个词自己就比整行宽时按码点硬切，切出来每段都放得下——长标识符因此不会顶出面板。 */
    @Test
    public void anOverlongWordIsCutByCodePointAndNeedsAsManyLinesAsItFills() {
        final String word = pe$repeat('a', 100); // 600px
        final List<String> lines = PeTextWrap.wrap(word, WIDTH, FONT);
        assertEquals(3, lines.size()); // 38 + 38 + 24 个字符
        assertEquals(Arrays.asList(38, 38, 24), pe$lengths(lines));
        assertEquals(word, pe$join(lines));
    }

    /** 单个码点自己就比整行宽：它独占一行（唯一允许超宽的一行），内容仍然不丢。 */
    @Test
    public void aSingleGlyphWiderThanTheLineStillGetsItsOwnLine() {
        assertEquals(Arrays.asList("\u77f3"), PeTextWrap.wrap("\u77f3", 5, FONT));
        assertEquals(Arrays.asList("\u77f3", "\u6cb9"), PeTextWrap.wrap("\u77f3\u6cb9", 5, FONT));
    }

    /** 空串、null 与全空格都没有行可画。 */
    @Test
    public void blankTextProducesNoLine() {
        assertTrue(PeTextWrap.wrap("", WIDTH, FONT).isEmpty());
        assertTrue(PeTextWrap.wrap(null, WIDTH, FONT).isEmpty());
        assertTrue(PeTextWrap.wrap("   ", WIDTH, FONT).isEmpty());
    }

    /** 恰好等于行宽要保持一行：判据是 &gt; 而不是 &gt;=。 */
    @Test
    public void textExactlyAsWideAsTheLineStaysOnOneLine() {
        final String word = pe$repeat('a', WIDTH / 6); // 38 个字符 = 228px
        final List<String> lines = PeTextWrap.wrap(word, WIDTH, FONT);
        assertEquals(1, lines.size());
        assertEquals(WIDTH, FONT.widthOf(lines.get(0)));
    }

    /** 行数上限：只保留前 N 行，最后一行接省略号，且这一行仍然放得下。 */
    @Test
    public void theCapEndsTheLastKeptLineWithAnEllipsis() {
        final String text = pe$repeat('a', 100);
        final List<String> all = PeTextWrap.wrap(text, WIDTH, FONT);
        final List<String> capped = PeTextWrap.wrap(text, WIDTH, FONT, 2);
        assertEquals(2, capped.size());
        assertEquals(all.get(0), capped.get(0));
        assertTrue(capped.get(1).endsWith(PeTextWrap.ELLIPSIS));
        assertTrue(FONT.widthOf(capped.get(1)) <= WIDTH);
        // 被省略号顶掉的是行尾几个字符，不是整行内容：保留部分仍是原文的前缀。
        assertTrue(all.get(1).startsWith(capped.get(1).substring(0, capped.get(1).length() - 1)));
    }

    /** 行数本来就够时 cap 不动原表、也不加省略号。 */
    @Test
    public void theCapChangesNothingWhenTheTextAlreadyFits() {
        final List<String> all = PeTextWrap.wrap("aaa bbb", WIDTH, FONT);
        assertSame(all, PeTextWrap.cap(all, 4, WIDTH, FONT));
    }

    // ---------------------------------------------------------------- 面板里的真文案

    /**
     * 最长的那条 hint：zh_CN 的石化三行各 152 / 152 / 141 字，在 228px 下各是 5 行；每行字数记在断言里，
     * 报告里的预算表就是这几个数。
     *
     * <p>"最长"是<b>行数</b>意义上的：{@code petrochem_*_hint} 的 5 行是全仓室里最多的，其余 note 文案最多 3 行。</p>
     *
     * <p><b>重新钉过两次值。</b>① 极重油那一行进来时：时长系数从 {@code 64 / 32 / 21 / 100} 变成
     * {@code 64 / 32 / 21 / 100 / 150}、油品名从四个变五个；② 木化行（第六条配方）进来时：hint 多了"木化 = 原木数 ×
     * 5 ÷ 16 上取整（16 原木 5 tick）"一句、EU/t 由抄错的 512 订正为 {@code TierEU.RECIPE_HV} 的 480，同时把
     * "（石油 / 原油 / 轻油 / 重油 / 极重油）"这一串油品名与尾句"才接得住"压缩掉，**行数仍是 5**——8 行预算没有放宽。
     * 钉住的是<b>新文案</b>的断点，强度没变：每一行仍然要过下面的 228px 断言，body + hint 仍然要落在 8 行预算内。</p>
     */
    @Test
    public void theLongestNoteHintNeedsFiveLinesInsideThePanel() {
        final List<String> dark = PeTextWrap.wrap(pe$lang("pe.gt.hatch.gui.petrochem_dark_matter_hint"), WIDTH, FONT);
        assertEquals(5, dark.size());
        assertEquals(Arrays.asList(33, 34, 30, 27, 26), pe$lengths(dark));
        final List<String> red = PeTextWrap.wrap(pe$lang("pe.gt.hatch.gui.petrochem_red_matter_hint"), WIDTH, FONT);
        assertEquals(5, red.size());
        assertEquals(Arrays.asList(33, 34, 30, 27, 26), pe$lengths(red));
        final List<String> galactic = PeTextWrap.wrap(pe$lang("pe.gt.hatch.gui.petrochem_pan_galactic_hint"), WIDTH, FONT);
        assertEquals(5, galactic.size());
        assertEquals(Arrays.asList(33, 34, 29, 27, 16), pe$lengths(galactic));
    }

    /** 每一种 note 文案折出来的每一行都不超过面板内容宽度——"既有角色的文案反过来溢出"这件事因此不会发生。 */
    @Test
    public void everyNoteTextWrapsInsideThePanelWidth() {
        int checked = 0;
        for (String role : NOTE_ROLES) {
            for (String suffix : Arrays.asList("body", "hint")) {
                final String key = "pe.gt.hatch.gui." + role + "_" + suffix;
                final String text = pe$langOrNull(key);
                if (text == null) continue; // 熵寂零度 / 无损热量传递两行只有 body，没有 hint 键
                checked++;
                final List<String> lines = PeTextWrap.wrap(text, WIDTH, FONT);
                assertFalse(key + " 折出 0 行", lines.isEmpty());
                for (String line : lines) {
                    assertTrue(key + " 有一行 " + FONT.widthOf(line) + "px 超宽：" + line,
                        FONT.widthOf(line) <= WIDTH);
                }
                // 不设上限时一个码点都不丢：拼回去（去掉空格）等于原文（去掉空格）。
                assertEquals(key, pe$squeeze(text), pe$squeeze(pe$joinCjk(lines)));
            }
        }
        // 22 行 note 角色 × 2 段，减去热锭两行没有的 hint 键：42 条文案都真的量过。
        assertEquals(42, checked);
    }

    /**
     * 石化三行的 pane 在最短窗口（240 高）下有几行预算：{@code (panelBottom - 52 - bodyTop) / 12} =
     * {@code (220 - 52 - 68) / 12} = 8——body 3 行加 hint 5 行正好放得下，不触发省略号。
     *
     * <p>木化行进来之后，三条 body 仍是 3 行、三条 hint 仍是 5 行，合计 8 行：预算是<b>用满</b>而不是放宽（这条断言的
     * 上界一直是 8，没有跟着文案改过；多出来的"另有木化"与"木化时长"两句是靠压缩旧文案腾出的位置）。</p>
     */
    @Test
    public void theThreePetrochemPanesFitTheirHintInTheEightLineBudget() {
        for (String role : Arrays.asList("petrochem_dark_matter", "petrochem_red_matter", "petrochem_pan_galactic")) {
            final List<String> body = PeTextWrap.wrap(pe$lang("pe.gt.hatch.gui." + role + "_body"), WIDTH, FONT);
            final List<String> hint = PeTextWrap.wrap(pe$lang("pe.gt.hatch.gui." + role + "_hint"), WIDTH, FONT);
            assertTrue(role + " 需要 " + (body.size() + hint.size()) + " 行，超出 240 高窗口的 8 行预算",
                body.size() + hint.size() <= 8);
        }
    }

    // ---------------------------------------------------------------- 工具

    private static String pe$repeat(char value, int count) {
        final char[] chars = new char[count];
        Arrays.fill(chars, value);
        return new String(chars);
    }

    /** 每行的字符数（按码点算，不是 {@code String#length()}），报告里的"每行多少字"就是它。 */
    private static List<Integer> pe$lengths(List<String> lines) {
        final List<Integer> lengths = new ArrayList<Integer>(lines.size());
        for (String line : lines) lengths.add(line.codePointCount(0, line.length()));
        return lengths;
    }

    private static String pe$join(List<String> lines) {
        final StringBuilder joined = new StringBuilder();
        for (String line : lines) joined.append(line);
        return joined.toString();
    }

    /** 折行时 CJK 之间不插空格、拉丁词之间插了一个：比"不丢字"时两边都去掉空格即可。 */
    private static String pe$joinCjk(List<String> lines) {
        return pe$join(lines);
    }

    private static String pe$squeeze(String text) {
        return text.replace(" ", "").replace("\n", "");
    }

    private static String pe$lang(String key) {
        final String value = pe$langOrNull(key);
        assertNotNull("zh_CN.lang 里没有 " + key, value);
        return value;
    }

    /** 读 zh_CN.lang 的一条；文件按 {@code Gradle} 的约定（工程根目录为工作目录）去找，找不到就 fail 而不是静默跳过。 */
    private static String pe$langOrNull(String key) {
        final String[] roots = { ".", "..", "../.." };
        for (String root : roots) {
            final File file = new File(root, "src/main/resources/assets/projecte/lang/zh_CN.lang");
            if (!file.isFile()) continue;
            BufferedReader reader = null;
            try {
                reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith(key + "=")) continue;
                    return line.substring(key.length() + 1);
                }
                return null;
            } catch (IOException e) {
                fail("读不了 " + file + "：" + e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (IOException ignored) {
                        // 只读文件，关不掉也没有可丢的状态。
                    }
                }
            }
        }
        fail("找不到 src/main/resources/assets/projecte/lang/zh_CN.lang，工作目录是 " + new File(".").getAbsolutePath());
        return null;
    }
}
