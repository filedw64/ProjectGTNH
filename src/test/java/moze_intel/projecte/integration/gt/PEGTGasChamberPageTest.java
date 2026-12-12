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
 * <b>角色 15 的集气仓页面：真标记格住在那里，样板窗口回到原形。</b>
 *
 * <p><b>为什么是源码级测试。</b>面板、两个容器与两个 GUI 都是 GregTech/Forge 链接的类，JVM 里造不出来；能钉住的是"改了一半"
 * 会丢掉的那几处接线，而这一轮恰好全是一根线：窗口 id、族号、门禁、op 31 的分派、按钮与那一格的门禁。任何一处漏了，表现
 * 都是玩家点按钮没反应、或者标记格又悄悄挂回样板窗口——两种症状都无法在无游戏环境里跑出来，但都能在这里被读出来。</p>
 *
 * <p>纸面上的编号（R2）：角色 15 = {@code HatchRole.AIR_INTAKE} 的 ordinal {@code 14}；op 30 是气路三态；<b>op 31 才是
 * 打开这一页</b>；窗口 id 是 {@code Constants.PEGT_GAS_CHAMBER_GUI = 0x4718}。四者互不代替，下面的断言按名字对，不按数字
 * 猜。</p>
 */
public class PEGTGasChamberPageTest {

    private static final String SOURCE = "src/main/java/moze_intel/projecte/integration/gt/";

    private static final String CONSTANTS = "src/main/java/moze_intel/projecte/utils/Constants.java";

    private static final String LANG = "src/main/resources/assets/projecte/lang/";

    /** 集气仓页面自己那一批键；两份语言文件都必须有（缺一条，中文玩家就会看到英文兜底）。 */
    private static final List<String> PAGE_KEYS = Arrays.asList(
        "pe.gt.hatch.gui.gas_chamber_title",
        "pe.gt.hatch.gui.gas_chamber_path",
        "pe.gt.hatch.gui.gas_chamber_stock",
        "pe.gt.hatch.gui.gas_chamber_dimension",
        "pe.gt.hatch.gui.gas_chamber_marker",
        "pe.gt.hatch.gui.gas_chamber_cycle",
        "pe.gt.hatch.gui.gas_chamber_forced",
        "pe.gt.hatch.gui.gas_chamber_hint");

    /**
     * <b>样板窗口回到加入那一格之前的形状。</b>常驻带那一套符号一个都不能剩：只要还剩一个，窗口高度或按钮栏就会为它让路，
     * 翻页箭头的命中区也跟着漂——用户实机报的"翻不了页"两个版本都出在这条线上（布局被推下去 / 客户端没建端口）。这里钉住
     * "没有第二份布局"，{@link #theClientAndServerBuildTheSamePatternPort()} 钉住"两端同一个端口"。
     */
    @Test
    public void thePatternWindowIsBackToItsOldShape() {
        final String container = read(SOURCE + "PEGTHatchPatternContainer.java");
        for (String removed : Arrays.asList("dimensionMarkerSlot", "DIMENSION_MARKER_X", "DIMENSION_MARKER_BAND",
            "pe$markerBand", "pe$shiftIntoMarker", "pe$addDimensionMarkerSlot")) {
            assertFalse("样板容器里不能留下 " + removed, container.contains(removed));
        }
        final String page = read(SOURCE + "PEGTHatchPatternGui.java");
        assertFalse("样板页面不能再画标记格的标签", page.contains("pe$dimensionMarkerX"));
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        assertFalse("样板窗口的门禁不能再有「标记格放宽」那一支", handler.contains("&& !(familyOf(id)"));
        assertTrue(
            "样板窗口的门禁回到原来那一条",
            handler.contains("if (!pe$mayOpen(host, roleOf(id))) return null;"));
    }

    /**
     * <b>两端建同一个样板端口。</b>C2 曾在客户端的 {@code pe$ensurePort} 里加过"角色 1 没开就不建"的闸，而那一道闸与
     * 服务端容器里的端口可以不一致：方块关掉角色后端口对象仍留在方块上，服务端照旧有 720 个样板，客户端却答 0 →
     * {@code pageCount()} 一端 20、一端 1 → 下一页箭头在客户端恒灰、点了也什么都不发生。这一格搬走之后那道闸没有理由
     * 存在，这条断言钉住它不会再被加回来。
     */
    @Test
    public void theClientAndServerBuildTheSamePatternPort() {
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        final int ensure = handler.indexOf("private static void pe$ensurePort(");
        assertTrue("pe$ensurePort 必须还在", ensure > 0);
        final int patternCase = handler.indexOf("case PEGTHatchPatternContainer.FAMILY_PATTERN:", ensure);
        assertTrue("样板端口那一支必须还在", patternCase > ensure);
        final String tail = handler.substring(patternCase);
        assertTrue("样板端口照旧无条件补建", tail.contains("if (host.pe$patternPortIfAny() == null) host.pe$patternPort();"));
        assertFalse("客户端不能再按角色开关决定建不建", tail.contains("if (!host.pe$isOn(HatchRole.PATTERN_INPUT)) return;"));
    }

    /**
     * <b>窗口 id、族号、容器与 GUI 四样都在。</b>打开这一页要经过 {@code Constants}（id）、{@code PEGTHatchGuiHandler}
     * （handles/familyOf/roleOf/guiIdOf 与两半的构建）、{@code PEGTHatchGasChamberContainer}（族号 + 那一格）和
     * {@code PEGTHatchGasChamberGui}（画与按钮）。少一样就是"按钮有声音、页面不弹"或"页面弹了、格子不在"。
     */
    @Test
    public void thePageHasItsOwnIdFamilyAndClasses() {
        assertTrue(
            "0x4718 必须是下一个空号",
            read(CONSTANTS).contains("PEGT_GAS_CHAMBER_GUI = 0x4718"));
        final String handler = read(SOURCE + "PEGTHatchGuiHandler.java");
        assertTrue("handles 必须认这个 id", handler.contains("|| id == Constants.PEGT_GAS_CHAMBER_GUI"));
        assertTrue("roleOf 必须答角色 15", handler.contains("return HatchRole.AIR_INTAKE;"));
        assertTrue("guiIdOf 必须给出这一页的 id", handler.contains("case AIR_INTAKE:"));
        assertTrue("族号必须由容器提供", handler.contains("PEGTHatchGasChamberContainer.FAMILY_GAS_CHAMBER"));
        assertTrue("服务端建自己的容器", handler.contains("new PEGTHatchGasChamberContainer(player, host, x, y, z)"));
        assertTrue("客户端建自己的 GUI", handler.contains("new PEGTHatchGasChamberGui("));
        final String container = read(SOURCE + "PEGTHatchGasChamberContainer.java");
        assertTrue("族号是 20（样板容器的族号到 19 为止）", container.contains("FAMILY_GAS_CHAMBER = 20"));
        assertTrue("容器注册那一格", container.contains("PEGTHatchGuiHandler.pe$dimensionMarkerInventory(host)"));
        assertTrue("页面自己的 GUI 存在", read(SOURCE + "PEGTHatchGasChamberGui.java").contains("extends GuiContainer"));
    }

    /**
     * <b>入口是 op 31，而且只在集气仓页面里能开。</b>面板的按钮发 {@code PE_OP_OPEN_GAS_CHAMBER}，方块在
     * {@code pe$applyFromGui} 里重新问角色与支持位，再走 {@code pe$openGasChamber} 开窗——包里没有一个数字被直接交给
     * {@code openGui}。op 30 仍然只属于气路三态，不许被这一页借走。
     */
    @Test
    public void theButtonOpensThatPageWithOp31() {
        final String base = read(SOURCE + "MTEHatchProjectEBase.java");
        assertTrue("op 31 是这一页的编号", base.contains("public static final byte PE_OP_OPEN_GAS_CHAMBER = 31;"));
        assertTrue("分派链里有这一条", base.contains("if (op == PE_OP_OPEN_GAS_CHAMBER)"));
        assertTrue("开窗方法走方块自己的坐标", base.contains("public final boolean pe$openGasChamber(EntityPlayer player)"));
        final String panel = read(SOURCE + "PEGTHatchClient.java");
        assertTrue("面板上有这一颗按钮", panel.contains("PE_BUTTON_OPEN_GAS_CHAMBER = 162"));
        assertTrue("点击发的是 op 31", panel.contains("MTEHatchProjectEBase.PE_OP_OPEN_GAS_CHAMBER"));
        assertTrue("按钮在角色 15 的窗格里", panel.contains("pe$pane() == PE_PANE_AIR_INTAKE"));
        assertFalse("面板不再有气路循环按钮", panel.contains("PE_BUTTON_AIR_MODE"));
        assertFalse("面板不再自己发 op 30", panel.contains("MTEHatchProjectEBase.PE_OP_AIR_MODE"));
        final String page = read(SOURCE + "PEGTHatchGasChamberGui.java");
        assertTrue("气路按钮搬到页面里", page.contains("MTEHatchProjectEBase.PE_OP_AIR_MODE"));
        assertTrue("页面发的是绝对状态（下一档）", page.contains("PeAirIntakeRules.pe$nextAirMode("));
        assertTrue("强制液态时按钮置灰", page.contains("button.enabled = !pe$forced();"));
    }

    /**
     * <b>那一格只有泛银河有。</b>门禁是方块的方法：只有 {@code MTEHatchPanGalactic} 覆写
     * {@code pe$dimensionMarkerSupported()} 答 {@code true}；暗/红两档保持基类默认 {@code false}，所以它们打开同一页面时
     * 容器一个 {@code Slot} 都不注册，读数照常显示。
     */
    @Test
    public void theMarkerSlotIsOnlyRegisteredForTheTierThatHasIt() {
        assertTrue(
            "泛银河必须答 true",
            read(SOURCE + "MTEHatchPanGalactic.java").contains("public boolean pe$dimensionMarkerSupported()"));
        for (String tier : Arrays.asList("MTEHatchDarkMatterSuper.java", "MTEHatchRedMatterUltimate.java")) {
            assertFalse(tier + " 不能带这一格", read(SOURCE + tier).contains("pe$dimensionMarkerSupported"));
        }
        final String container = read(SOURCE + "PEGTHatchGasChamberContainer.java");
        assertTrue("没有这一格就不注册", container.contains("if (marker != null)"));
        assertTrue("页面据此决定画不画它", container.contains("public boolean pe$markerShown()"));
    }

    /** 两份语言文件都带这一页的键（缺一份，中文玩家就会看到英文兜底）。 */
    @Test
    public void bothLanguagesCarryThePageKeys() {
        for (String file : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            final String lang = read(LANG + file);
            for (String key : PAGE_KEYS) {
                assertTrue(file + " 缺 " + key, lang.contains(key + "="));
            }
        }
    }

    // ---------------------------------------------------------------- tools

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
