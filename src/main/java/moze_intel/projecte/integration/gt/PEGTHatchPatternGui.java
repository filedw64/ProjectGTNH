package moze_intel.projecte.integration.gt;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.PELogger;

/**
 * The screen of {@link PEGTHatchPatternContainer}: vanilla slot rendering, no texture of its own (the panel and the slot
 * wells are {@code drawRect} calls), and one button bar whose baseline is the same on every page. The same window draws
 * every family of the container - the three pattern pages, role 2's manual grid, role 3's stocking buffer and role 8's
 * time multiplier with its optional duration lock - and only the widgets and the body of the current family differ (see
 * {@link #pe$title()}).
 *
 * <p><b>Everything is a request.</b> Page turns, the shared catalogue, the per-pattern page and the search all leave as
 * {@link PEGTHatchNetwork#requestPage}; the answer arrives as the container's page state through the vanilla progress
 * bar channel, and this screen only re-lays itself out when the state it was built for is gone
 * ({@link #updateScreen}). The client therefore cannot page itself into a view the server does not have.</p>
 *
 * <p><b>Right click on a pattern</b> opens that pattern's nine not-consumed slots; the same button still splits and
 * places stacks everywhere else, because the pattern page is the only page where a right click means something else -
 * encoded patterns do not stack, so there is nothing to split there.</p>
 *
 * <p><b>角色 15 的维度标记格不在这里。</b>它属于方块自己的集气仓页面
 * （{@code Constants.PEGT_GAS_CHAMBER_GUI} → {@code PEGTHatchGasChamberContainer} /
 * {@code PEGTHatchGasChamberGui}），那条页面由角色 15 面板上的「打开页面」按钮进入；本屏不为它加任何分支——这一页的
 * 高度、按钮栏与箭头位置与加入这一格之前逐像素相同。</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchPatternGui extends GuiContainer {

    private static final int BUTTON_PREV = 1;
    private static final int BUTTON_NEXT = 2;
    private static final int BUTTON_STOCK_AUTO = 33;
    private static final int BUTTON_SHARED = 3;
    private static final int BUTTON_BACK = 4;
    /** Role 8's page keeps one button, the lock switch of its first row; the two number rows are typed. */
    private static final int BUTTON_LOCK_TOGGLE = 12;
    /**
     * 角色 55 的十一个按钮：五种类别（{@value #BUTTON_NODE_TYPE_COUNT} 个）、一个“应用”、五个开关。
     * <b>没有循环切换按钮</b>——类别是“先选中、再应用”两段，见 {@code PEGTHatchNetwork#PE_NODE_TYPE_SELECT}
     * 与 {@code PE_NODE_TYPE_APPLY}。
     */
    private static final int BUTTON_NODE_TYPE_BASE = 40;
    private static final int BUTTON_NODE_TYPE_COUNT = 5;
    private static final int BUTTON_NODE_APPLY = 45;
    private static final int BUTTON_NODE_SWITCH_BASE = 46;
    /** 一行五格：前四格是开关，第五格是「视界半径」那一对 {@code -}/{@code +}（见下面两个 id）。 */
    private static final int BUTTON_NODE_SWITCH_COUNT = 5;
    /** 四个开关（精炼/充能/稳定化/高级稳定化）：第五格不再是开关，所以只有四个位。 */
    private static final int BUTTON_NODE_TOGGLE_COUNT = 4;
    /** 半径那一格的 {@code -}：一个 op（{@code PE_NODE_RADIUS_DOWN}），服务端步进 1 并夹紧。 */
    private static final int BUTTON_NODE_RADIUS_DOWN = BUTTON_NODE_SWITCH_BASE + BUTTON_NODE_TOGGLE_COUNT;
    /** 半径那一格的 {@code +}：一个 op（{@code PE_NODE_RADIUS_UP}）。 */
    private static final int BUTTON_NODE_RADIUS_UP = BUTTON_NODE_RADIUS_DOWN + 1;
    /** 半径那一格里两个按钮各自的宽度：中间留出的空隙正好写一个两位数。 */
    private static final int NODE_RADIUS_STEP_WIDTH = 18;
    /** 两个新页面的行高：一格按钮，与 {@code PEGTHatchPatternContainer#NODE_ROWS} 的第一行对齐后的间距。 */
    private static final int NODE_BUTTON_HEIGHT = 20;
    private static final int NODE_TYPE_WIDTH = 56;
    private static final int NODE_TYPE_GAP = 2;
    private static final int NODE_SWITCH_GAP = 2;

    /**
     * <b>角色 57/58 的五十五个控件 id，一段 210..264。</b>200 是角色面板的完成键、300 起是模块行、100..161 是面板上的
     * 按钮与角色号，本页自己用掉 1..4、12、33 与 40..51（角色 55），所以这一段是唯一一段既连续又不撞号的空位。
     *
     * <p>编号顺序就是用途顺序：页签在最前，然后三个“确定”，再是十二个箭头（前 / 后各一段）、十三个六态选择器、
     * 蜂型、两个演化键、三个冻结、三个灭绝 / 安乐，然后是一键清空，最后是 D14 的结果选择器（264，追加在尾而不是插在中间：
     * 按下标算出来的那几段互相依赖，插进去就等于把后面每一段都改号）。</p>
     */
    private static final int BUTTON_BEE_TAB_BASE = 210;
    private static final int BUTTON_BEE_CONFIRM = 216;
    private static final int BUTTON_BEE_ALLELE_PREV_BASE = 217;
    private static final int BUTTON_BEE_ALLELE_NEXT_BASE = 229;
    private static final int BUTTON_BEE_CYCLE_BASE = 241;
    private static final int BUTTON_BEE_TYPE = 254;
    private static final int BUTTON_BEE_EVOLVE = 255;
    private static final int BUTTON_BEE_SEND = 256;
    private static final int BUTTON_BEE_FREEZE_BASE = 257;
    private static final int BUTTON_BEE_DESTROY_BASE = 260;
    private static final int BUTTON_BEE_KILL_SIX = 263;
    /**
     * D14 的结果选择器：这一对父本有多个杂交结果时，天界那一行由玩家在这里选一个。
     *
     * <p>放在控件带新增的第八行（{@code PEGTHatchPatternContainer#BEE_ROWS}），因为它只在一个页签、只在候选数 ≥2 时可见，
     * 挤进第 2 页签原来的七行里没有位置——那七行的十四格正好被十三个选择器和蜂型占满。</p>
     */
    private static final int BUTTON_BEE_CROSS = 264;

    /** 六个操作页签；页签行右边那个“确定”同时占掉这一行剩下的宽度。 */
    private static final int BEE_TAB_COUNT = MTEHatchBeePort.PE_TAB_COUNT;
    private static final int BEE_TAB_GAP = 2;
    private static final int BEE_CONFIRM_WIDTH = 54;
    /** 十二个等位基因步进器一列六个；十三个六态选择器左列七个、右列六个，蜂型坐右列第七行。 */
    private static final int BEE_HALF_ROWS = 6;
    private static final int BEE_FIRST_RIGHT = 7;
    /** 两根箭头的宽度，以及它们与行名之间留的缝。 */
    private static final int BEE_STEP = 18;
    private static final int BEE_TEXT_GAP = 2;
    /** 种群行右边那两个按钮（冻结 / 灭绝）各多宽。 */
    private static final int BEE_SWARM_BUTTON = 56;

    /** Width of that switch: it fills the column the removed step buttons used to hold, so the row still starts page left. */
    private static final int STEP_BUTTON = 20;
    /** Left edge of the lock text of that row: right of the switch. */
    private static final int STEP_TEXT = 2 * STEP_BUTTON + 8;

    private static final int BUTTON_HEIGHT = 20;
    private static final int SMALL_BUTTON = 20;
    private static final int WIDE_BUTTON = 56;
    private static final int BUTTON_GAP = 4;
    private static final int EDGE = 8;
    private static final int SEARCH_WIDTH = 162;
    private static final int SEARCH_HEIGHT = 18;

    private static final int COLOR_PANEL = 0xC0101010;
    private static final int COLOR_WELL_EDGE = 0xFF373737;
    private static final int COLOR_WELL = 0xFF8B8B8B;
    /** 一个井的边长：18px，与格子同大，所以井里正好坐一个 16x16 的物品。 */
    private static final int WELL_SIDE = 18;
    /** 描边宽度：四周各外扩 1px（不是只往右多 1px），格子里 16x16 的物品左右留白因此相等。 */
    private static final int WELL_BORDER = 1;
    private static final int COLOR_RULE = 0xFF404040;
    private static final int COLOR_TEXT = 0xFFFFFF;
    private static final int COLOR_DIM = 0xA0A0A0;
    private static final int COLOR_GOOD = 0x60FF60;
    private static final int COLOR_BAD = 0xFF6060;
    /** Role 3's group digits: an annotation on the slot, not part of it, so a colour the markers never use. */
    private static final int COLOR_CODE = 0xFFFF80;

    private final PEGTHatchPatternContainer container;
    private GuiTextField search;
    /**
     * Role 3's three settings, typed instead of stepped: the "x int32" cap multiplier, the declaration interval in ticks and
     * the least amount one slot exposes. All three are requests - the text leaves as
     * {@link PEGTHatchPatternContainer#PE_STOCK_MULTIPLIER} and its two siblings, the server parses, clamps and writes, and
     * the value that comes back through the bars replaces whatever was typed. A field that is not focused therefore always
     * shows the block's number, never the player's guess.
     */
    private GuiTextField stockCap;
    private GuiTextField stockRefresh;
    private GuiTextField stockMin;
    /**
     * Role 8's two typed numbers, on the same mechanism as the three above: the time multiplier of the first row and the
     * lock's tick count of the third. A null field means this block does not let the window edit that row, which is also
     * why the row then prints its value as one read-only line - a field nobody may type into would be a promise the page
     * cannot keep.
     */
    private GuiTextField maintenancePercentField;
    private GuiTextField maintenanceLockTicksField;
    /** The page state the widgets were built for; a change means the window has to be laid out again. */
    private int layoutKey = -1;
    /** Set by a submitted search, cleared by every page move, so "no match" is only ever printed for a real search. */
    private boolean searched;
    /** One {@code [PEPattern] bg} line per window: proof the layer runs, and where the slots currently are. */
    private boolean bgLogged;
    /** Markers either side of the draws: "enter" without "drawn" pins a throw inside this layer, neither pins a skip. */
    private boolean bgEnterLogged;
    private boolean bgDrawnLogged;

    /**
     * 玩家最后按下的那条性状行（第 2 页签的 0..11），没按过是 {@code -1}。
     *
     * <p><b>为什么要有它。</b>那条行只有 {@code beeColumnWidth() - 2 * BEE_STEP - BEE_TEXT_GAP}（约 126px）宽，行名 +
     * 等位基因名 + 数值塞不进去，尾巴被 {@code trimStringToWidth} 裁掉；而十二条染色体里有两条是分类性的（采蜜对象 /
     * 特殊效果），它们连数值那一列都没有，页上只剩一个名字，而林业对这些名字不给任何说明（{@code IAlleleEffect} 只
     * 暴露 {@code isCombinable}，{@code AlleleCategorized} 只有 {@code getName}）。控件带底下那条状态行左侧本来就大片
     * 空着，于是把刚按过那一行的完整读数写到那里——要改的是"这一行说不完的话在哪说"，不是那一行的几何。</p>
     *
     * <p>文字由 {@link #pe$beeAlleleText(int, MTEHatchBeePort)} 拼：那一行自己用的也是这一个方法，于是屏幕上两处不可能
     * 说成两样。</p>
     *
     * <p><b>纯客户端状态。</b>它记的是一次点击，不是方块状态，所以不进网络、不进容器，窗口一关就没了。页签一变、页一开
     * 就退回 {@code -1}：上一页签按过的行名不能被当成这一页的行来念。</p>
     */
    private int beeAlleleRow = -1;

    public PEGTHatchPatternGui(PEGTHatchPatternContainer container) {
        super(container);
        this.container = container;
        xSize = container.guiWidth();
        ySize = container.guiHeight();
    }

    @Override
    public void initGui() {
        // The window height follows the page (the 9x9 catalogue is taller than the other two), so the size is re-read
        // before the inherited layout computes guiLeft/guiTop from it.
        xSize = container.guiWidth();
        ySize = container.guiHeight();
        super.initGui();
        beeAlleleRow = -1;
        layoutKey = container.layoutKey();
        buttonList.clear();
        if (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING
            || container.family() == PEGTHatchPatternContainer.FAMILY_BIOVAT) PeNeiGhostDishHook.pe$ensure();
        final int top = guiTop + container.buttonTop();
        // 蜂巢那一页没有上一页/下一页（pageCount 恒为 1），所以那一对箭头不建：控件带占满了格区下面的整片地方。
        if (container.family() != PEGTHatchPatternContainer.FAMILY_MAINTENANCE
            && container.family() != PEGTHatchPatternContainer.FAMILY_BEE) {
            buttonList
                .add(new GuiButton(BUTTON_PREV, guiLeft + container.gridX(), top, SMALL_BUTTON, BUTTON_HEIGHT, "<"));
            buttonList.add(
                new GuiButton(
                    BUTTON_NEXT,
                    guiLeft + container.gridX() + SMALL_BUTTON + 2,
                    top,
                    SMALL_BUTTON,
                    BUTTON_HEIGHT,
                    ">"));
        }
        if (container.family() == PEGTHatchPatternContainer.FAMILY_PATTERN) {
            buttonList.add(
                new GuiButton(
                    BUTTON_SHARED,
                    guiLeft + xSize - EDGE - WIDE_BUTTON * 2 - BUTTON_GAP,
                    top,
                    WIDE_BUTTON,
                    BUTTON_HEIGHT,
                    label("pe.gt.pattern.gui.shared", "Shared 9x9")));
        }
        buttonList.add(
            new GuiButton(
                BUTTON_BACK,
                guiLeft + xSize - EDGE - WIDE_BUTTON,
                top,
                WIDE_BUTTON,
                BUTTON_HEIGHT,
                label("pe.gt.pattern.gui.back", "Overview")));
        if (container.family() == PEGTHatchPatternContainer.FAMILY_MAINTENANCE) pe$initLockButton();
        // 角色 55：类型列表 + 应用 + 五个开关，全部长在容器保留的那块控制带里（见 pe$nodeBlockReserved）。
        if (container.pe$nodeBlockReserved()) pe$initNodeControls();
        // 角色 57/58：六个页签 + 十三个动作键，同样长在容器保留的那条控件带里（见 pe$beeReserved）。
        if (container.pe$beeReserved()) pe$initBeeControls();
        // The search field belongs to the pattern list; the other pages have nothing to search.
        if (container.family() == PEGTHatchPatternContainer.FAMILY_PATTERN || container.pe$oreFilterSupported()) {
            final String kept = search == null ? "" : search.getText();
            // The font renderer is passed in explicitly: the inherited field is only filled once the screen has a world,
            // and a text field built before that would draw with null. 1.7.10's constructor takes no id (compare
            // GUIArcaneTransmutation:55).
            search = new GuiTextField(Minecraft.getMinecraft().fontRenderer, guiLeft + container.gridX(),
                guiTop + container.searchTop(), SEARCH_WIDTH, SEARCH_HEIGHT);
            search.setMaxStringLength(container.pe$oreFilterSupported() ? 128 : 50);
            search.setText(container.pe$oreFilterSupported() ? container.pe$fluidSummary().filter : kept);
        } else {
            search = null;
        }
        if (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING) {
            buttonList.add(new GuiButton(BUTTON_STOCK_AUTO, guiLeft + container.gridX() + 82,
                guiTop + container.gridTop(), 84, 20, pe$autoLabel()));
        }
        pe$initStockFields();
        pe$initMaintenanceFields();
        pe$updateButtons();
    }

    /** 半径那一格的左边与宽度，画中间那个数字时要用（与按钮同一套坐标，见 {@link #pe$initNodeControls()}）。 */
    private int nodeRadiusCellX;
    private int nodeRadiusCellWidth;
    private int nodeRadiusTop;

    /**
     * <b>角色 55 的按钮</b>：五个类别一行（右边留出“应用”）、四个开关加一格半径。位置全部来自容器的保留带
     * （{@link PEGTHatchPatternContainer#nodeRowTop(int)}），所以页高变了按钮跟着走，不在这里另算一套坐标。
     *
     * <p>第五格<b>不再是开关</b>：「视界半径」是 0..32 的数值，所以那一格放两个按钮（左 {@code -}、右 {@code +}），
     * 中间空出来写当前值。两次点击各发一个 op，服务端步进一并在 {@code PeNodeAnchorCore#pe$radiusStep} 里夹紧。</p>
     */
    private void pe$initNodeControls() {
        final int left = guiLeft + container.gridX();
        final int typeTop = guiTop + container.nodeRowTop(0);
        for (int i = 0; i < BUTTON_NODE_TYPE_COUNT; i++) {
            buttonList.add(
                new GuiButton(
                    BUTTON_NODE_TYPE_BASE + i,
                    left + i * (NODE_TYPE_WIDTH + NODE_TYPE_GAP),
                    typeTop,
                    NODE_TYPE_WIDTH,
                    NODE_BUTTON_HEIGHT,
                    pe$nodeTypeLabel(i)));
        }
        final int applyX = left + BUTTON_NODE_TYPE_COUNT * (NODE_TYPE_WIDTH + NODE_TYPE_GAP) + NODE_TYPE_GAP;
        buttonList.add(
            new GuiButton(
                BUTTON_NODE_APPLY,
                applyX,
                typeTop,
                guiLeft + xSize - EDGE - applyX,
                NODE_BUTTON_HEIGHT,
                label("pe.gt.hatch.gui.node_apply", "Apply")));
        // 五个开关排成一行：整页宽（348px）分五份，每份 64px——名字用的是短键（Refined / Stab. / Radius），
        // 后面那个 ": ON" 也一起算得下，于是两行按钮就够，页高留在 240 高的小窗里。
        final int rowWidth = xSize - 2 * EDGE;
        final int switchWidth = (rowWidth - (BUTTON_NODE_SWITCH_COUNT - 1) * NODE_SWITCH_GAP)
            / BUTTON_NODE_SWITCH_COUNT;
        for (int i = 0; i < BUTTON_NODE_TOGGLE_COUNT; i++) {
            buttonList.add(
                new GuiButton(
                    BUTTON_NODE_SWITCH_BASE + i,
                    left + i * (switchWidth + NODE_SWITCH_GAP),
                    guiTop + container.nodeRowTop(1),
                    switchWidth,
                    NODE_BUTTON_HEIGHT,
                    pe$nodeSwitchLabel(i)));
        }
        // 第五格：左 - 、右 + ，中间留给那个数字（见 pe$drawNodeBlock）。
        nodeRadiusCellX = left + BUTTON_NODE_TOGGLE_COUNT * (switchWidth + NODE_SWITCH_GAP);
        nodeRadiusCellWidth = switchWidth;
        nodeRadiusTop = guiTop + container.nodeRowTop(1);
        buttonList.add(
            new GuiButton(BUTTON_NODE_RADIUS_DOWN, nodeRadiusCellX, nodeRadiusTop, NODE_RADIUS_STEP_WIDTH,
                NODE_BUTTON_HEIGHT, "-"));
        buttonList.add(
            new GuiButton(BUTTON_NODE_RADIUS_UP, nodeRadiusCellX + switchWidth - NODE_RADIUS_STEP_WIDTH, nodeRadiusTop,
                NODE_RADIUS_STEP_WIDTH, NODE_BUTTON_HEIGHT, "+"));
        pe$updateNodeButtons();
    }

    /** 四个开关在容器位集里的位，顺序与按钮 id 的顺序一致（见 {@code PEGTHatchPatternContainer#NODE_BIT_*}）。 */
    private static final int[] NODE_BITS = { PEGTHatchPatternContainer.NODE_BIT_REFINED,
        PEGTHatchPatternContainer.NODE_BIT_CHARGED, PEGTHatchPatternContainer.NODE_BIT_STABILISED,
        PEGTHatchPatternContainer.NODE_BIT_ADVANCED };

    /** 四个开关各自的 op 码，顺序与 {@link #NODE_BITS} 一致：按一下发一个，服务端再按依赖复核。 */
    private static final byte[] NODE_SWITCH_OPS = { PEGTHatchNetwork.PE_NODE_REFINED, PEGTHatchNetwork.PE_NODE_CHARGED,
        PEGTHatchNetwork.PE_NODE_STABILISED, PEGTHatchNetwork.PE_NODE_STABILISED_ADVANCED };

    /** 一种类别按钮的名字：键由常量名小写拼出来，缺键就退回常量本身（{@code PeNodeAnchorCore#PE_TYPES}）。 */
    private static String pe$nodeTypeLabel(int index) {
        if (index < 0 || index >= PeNodeAnchorCore.PE_TYPES.length) return "";
        final String type = PeNodeAnchorCore.PE_TYPES[index];
        return label("pe.gt.hatch.gui.node_type_" + type.toLowerCase(Locale.ROOT), type);
    }

    /** 一个开关的名字；{@code +} 那一个是“高级稳定化”，与端口自己的两个位一一对应。 */
    private static String pe$nodeSwitchLabel(int index) {
        switch (index) {
            case 0:
                return label("pe.gt.hatch.gui.node_switch_refined", "Refined");
            case 1:
                return label("pe.gt.hatch.gui.node_switch_charged", "Charged");
            case 2:
                // 64px 一个按钮，所以英文用短写：整行五个开关加 ": ON" 都要放得下（中文键本来就更短）。
                return label("pe.gt.hatch.gui.node_switch_stabilised", "Stab.");
            case 3:
                return label("pe.gt.hatch.gui.node_switch_stabilised_advanced", "Stab.+");
            default:
                return "";
        }
    }

    /**
     * <b>这一行开关现在能不能按</b>，用的是服务端复核的同一条规则（{@code PeNodeAnchorCore#pe$advancedAllowed} /
     * {@code pe$radiusAllowed}）：开着的一律能关（关掉永远允许，否则就是一个关不掉的陷阱），关着的要问依赖。
     */
    private boolean pe$nodeSwitchEnabled(int index) {
        if (!container.pe$nodeAnchorPage()) return false;
        if (index < 0 || index >= NODE_BITS.length) return false;
        // 开着的一律能关:关不掉就是陷阱(与服务端同一条规则)。
        if (container.pe$nodeBit(NODE_BITS[index])) return true;
        // 充能节点上没有 nodeLock 这个字段:两个稳定器开关对它没有意义,服务端也是同一条拒绝。
        if ((index == 2 || index == 3) && container.pe$nodeEnergized()) return false;
        // 换能器只接受被稳定器保护着的节点:所以"充能"要先把两个稳定化之一打开。
        if (index == 1) {
            return container.pe$nodeBit(PEGTHatchPatternContainer.NODE_BIT_STABILISED)
                || container.pe$nodeBit(PEGTHatchPatternContainer.NODE_BIT_ADVANCED);
        }
        if (index == 3) return PeNodeAnchorCore.pe$advancedAllowed(container.pe$nodeBit(PEGTHatchPatternContainer.NODE_BIT_STABILISED), true);
        return true;
    }

    /**
     * 置灰那一行的原因，是完整的一句话（不再拼按钮上的短名）：它印在开关下面两行里，是玩家唯一能读到的解释，
     * 而服务端用的是同一条规则（{@code PeNodeAnchorCore#pe$advancedAllowed} / {@code pe$radiusAllowed}）。
     */
    private String pe$nodeReason(int index) {
        if (index == 1) return label("pe.gt.hatch.gui.node_need_stabilised_any", "Needs a stabiliser first");
        if (index == 2 || index == 3) {
            if (container.pe$nodeEnergized()) return label("pe.gt.hatch.gui.node_need_normal_node", "Needs a normal node");
            if (index == 3) return label("pe.gt.hatch.gui.node_need_stabilised", "Stabilised+ needs stabilised first");
            return "";
        }
        if (index == 4) {
            if (container.pe$nodeEnergized()) return label("pe.gt.hatch.gui.node_need_normal_node", "Needs a normal node");
            return label("pe.gt.hatch.gui.node_need_hungry", "View radius needs a hungry node");
        }
        return "";
    }

    /**
     * <b>把十一个按钮刷成服务端刚推来的状态</b>：类别那一行标出“选中的”（{@code > }）与“节点当前的”（{@code  *}），
     * 开关那一行标出开/关，两个有依赖的开关按同一规则置灰。每拍都刷，因为选中值与五个位都是从进度条回来的。
     */
    private void pe$updateNodeButtons() {
        final boolean live = container.pe$nodeAnchorPage();
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            final int type = button.id - BUTTON_NODE_TYPE_BASE;
            if (type >= 0 && type < BUTTON_NODE_TYPE_COUNT) {
                button.enabled = live;
                button.displayString = (container.pe$nodeSelect() == type ? "> " : "")
                    + pe$nodeTypeLabel(type)
                    + (container.pe$nodeTypeView() == type ? " *" : "");
                continue;
            }
            if (button.id == BUTTON_NODE_APPLY) {
                // 没选就没有可应用的东西：按钮灰着，玩家一眼看出这是两段式。
                button.enabled = live && container.pe$nodeSelect() >= 0;
                continue;
            }
            final int index = button.id - BUTTON_NODE_SWITCH_BASE;
            if (index >= 0 && index < BUTTON_NODE_TOGGLE_COUNT) {
                button.enabled = pe$nodeSwitchEnabled(index);
                button.displayString = pe$nodeSwitchLabel(index) + ": "
                    + label(container.pe$nodeBit(NODE_BITS[index]) ? "pe.gt.hatch.gui.on" : "pe.gt.hatch.gui.off",
                        container.pe$nodeBit(NODE_BITS[index]) ? "ON" : "OFF");
                continue;
            }
            // 半径那一对:能不能按由容器一条规则说了算(饥饿的普通节点),数字本身画在两个按钮中间。
            if (button.id == BUTTON_NODE_RADIUS_DOWN || button.id == BUTTON_NODE_RADIUS_UP) {
                button.enabled = container.pe$nodeRadiusUsable();
            }
        }
    }

    // ---------------------------------------------------------------- roles 57 and 58: the bee pages

    /**
     * <b>角色 57/58 的五十五个按钮</b>：六个页签、页签行右端那一个“确定”、十二对等位基因箭头、十三个六态选择器、
     * 一个蜂型、两个演化键、三个冻结与三个灭绝 / 安乐、一个一键清空，以及 D14 的结果选择器。
     *
     * <p><b>全部一次建完，按页签显隐</b>（{@link #pe$updateBeeButtons()}）。页签是从服务端推来的，所以"当前是第几页"
     * 一改就会变；如果按页签重建按钮，每换一次页签都要重新布局，而 {@code initGui} 的存在理由是"页状态变了"，
     * 不是"玩家点了一个按钮"。{@link GuiButton#visible} 同时管住绘制与点击，于是隐藏的键一个事件也收不到。</p>
     *
     * <p>坐标全部来自容器的保留带（{@code beeTabTop} / {@code beeRowTop} / {@code beeColumnX}），所以窗口高度跟着页高走，
     * 这里不另算一套。</p>
     */
    private void pe$initBeeControls() {
        final int left = guiLeft + container.gridX();
        final int rowWidth = container.beeRowWidth();
        final int column = container.beeColumnWidth();
        final int tabTop = guiTop + container.beeTabTop();
        final int tabWidth = (rowWidth - BEE_CONFIRM_WIDTH - BEE_TAB_GAP - (BEE_TAB_COUNT - 1) * BEE_TAB_GAP)
            / BEE_TAB_COUNT;
        for (int tab = 0; tab < BEE_TAB_COUNT; tab++) {
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_TAB_BASE + tab,
                    left + tab * (tabWidth + BEE_TAB_GAP),
                    tabTop,
                    tabWidth,
                    BUTTON_HEIGHT,
                    pe$beeTabLabel(tab)));
        }
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_CONFIRM,
                left + rowWidth - BEE_CONFIRM_WIDTH,
                tabTop,
                BEE_CONFIRM_WIDTH,
                BUTTON_HEIGHT,
                label("pe.gt.hatch.gui.bee_confirm", "Confirm")));
        // 第 2 个页签：十二个等位基因步进器，前六个在左列。两根箭头贴列的右端，行名由 pe$drawBeeBand 写在它们左侧。
        for (int row = 0; row < MTEHatchBeePort.PE_ALLELE_ROWS; row++) {
            final int x = left + container.beeColumnX(row / BEE_HALF_ROWS);
            final int y = guiTop + container.beeRowTop(row % BEE_HALF_ROWS);
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_ALLELE_PREV_BASE + row,
                    x + column - 2 * BEE_STEP,
                    y,
                    BEE_STEP,
                    BUTTON_HEIGHT,
                    label("pe.gt.hatch.gui.bee_allele_prev", "<")));
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_ALLELE_NEXT_BASE + row,
                    x + column - BEE_STEP,
                    y,
                    BEE_STEP,
                    BUTTON_HEIGHT,
                    label("pe.gt.hatch.gui.bee_allele_next", ">")));
        }
        // 第 3 个页签：十三个六态选择器（左七右六），蜂型坐右列第七行。
        for (int row = 0; row < MTEHatchBeePort.PE_ROW_COUNT; row++) {
            final boolean right = row >= BEE_FIRST_RIGHT;
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_CYCLE_BASE + row,
                    left + container.beeColumnX(right ? 1 : 0),
                    guiTop + container.beeRowTop(right ? row - BEE_FIRST_RIGHT : row),
                    column,
                    BUTTON_HEIGHT,
                    ""));
        }
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_TYPE,
                left + container.beeColumnX(1),
                guiTop + container.beeRowTop(MTEHatchBeePort.PE_ROW_COUNT - BEE_FIRST_RIGHT),
                column,
                BUTTON_HEIGHT,
                ""));
        // 第 4 个页签：蜂群演化与送进种群，一格一个。
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_EVOLVE,
                left + container.beeColumnX(0),
                guiTop + container.beeRowTop(0),
                column,
                BUTTON_HEIGHT,
                label("pe.gt.hatch.gui.bee_evolve", "Evolve the swarm")));
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_SEND,
                left + container.beeColumnX(1),
                guiTop + container.beeRowTop(0),
                column,
                BUTTON_HEIGHT,
                label("pe.gt.hatch.gui.bee_send", "Send to the world")));
        // 第 5 个页签：三行种群，右边一对按钮（冻结 / 灭绝或安乐），行名与两个繁殖度画在它们左侧。
        for (int row = 0; row < MTEHatchBeePort.PE_SPECIES_ROWS; row++) {
            final int y = guiTop + container.beeRowTop(row);
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_FREEZE_BASE + row,
                    left + rowWidth - 2 * BEE_SWARM_BUTTON - BEE_TEXT_GAP,
                    y,
                    BEE_SWARM_BUTTON,
                    BUTTON_HEIGHT,
                    ""));
            buttonList.add(
                new GuiButton(
                    BUTTON_BEE_DESTROY_BASE + row,
                    left + rowWidth - BEE_SWARM_BUTTON,
                    y,
                    BEE_SWARM_BUTTON,
                    BUTTON_HEIGHT,
                    ""));
        }
        // 第 6 个页签：一键清空（红物质那一行付 2^10 个蜂巢，天界那一行付安乐）。
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_KILL_SIX,
                left,
                guiTop + container.beeRowTop(0),
                column,
                BUTTON_HEIGHT,
                label("pe.gt.hatch.gui.bee_kill_six", "Harvest the 6th row")));
        // 第 3 个页签的第八行：D14 的结果选择器，横跨整条控件带（品种名可能很长，一列放不下）。
        buttonList.add(
            new GuiButton(
                BUTTON_BEE_CROSS,
                left,
                guiTop + container.beeRowTop(MTEHatchBeePort.PE_ROW_COUNT - BEE_FIRST_RIGHT + 1),
                rowWidth,
                BUTTON_HEIGHT,
                ""));
        pe$updateBeeButtons();
    }

    /** 六种操作的名字，下标就是端口的 {@code PE_TAB_*} 顺序（页签编号与动作编号一致，见 {@code MTEHatchBeePort}). */
    private static String pe$beeTabLabel(int tab) {
        switch (tab) {
            case 0:
                return label("pe.gt.hatch.gui.bee_tab_purify", "Purify");
            case 1:
                return label("pe.gt.hatch.gui.bee_tab_modify", "Modify");
            case 2:
                return label("pe.gt.hatch.gui.bee_tab_equalize", "Equalize");
            case 3:
                return label("pe.gt.hatch.gui.bee_tab_evolve", "Evolve");
            case 4:
                return label("pe.gt.hatch.gui.bee_tab_swarm", "Swarm");
            case 5:
                return label("pe.gt.hatch.gui.bee_tab_kill", "Kill");
            default:
                return "";
        }
    }

    /**
     * 十二条性状的名字，顺序与端口自己的 {@code PE_ROW_CHROMOSOME} 一致：寿命、工作速度、授粉速度、采蜜对象、生育能力、
     * 活动范围、特殊效果、温度适应性、湿度适应性、昼夜型、耐雨飞行、穴居（见 {@code docs/bee-wave-plan.md} 的 A12）。
     */
    private static final String[] BEE_TRAIT_KEYS = { "pe.gt.hatch.gui.bee_trait_lifespan",
        "pe.gt.hatch.gui.bee_trait_speed", "pe.gt.hatch.gui.bee_trait_flowering",
        "pe.gt.hatch.gui.bee_trait_flower_provider", "pe.gt.hatch.gui.bee_trait_fertility",
        "pe.gt.hatch.gui.bee_trait_territory", "pe.gt.hatch.gui.bee_trait_effect",
        "pe.gt.hatch.gui.bee_trait_temperature", "pe.gt.hatch.gui.bee_trait_humidity",
        "pe.gt.hatch.gui.bee_trait_nocturnal", "pe.gt.hatch.gui.bee_trait_tolerant_flyer",
        "pe.gt.hatch.gui.bee_trait_cave_dwelling" };

    private static final String[] BEE_TRAIT_FALLBACK = { "Lifespan", "Speed", "Pollination", "Flowers", "Fertility",
        "Territory", "Effect", "Temperature", "Humidity", "Nocturnal", "Rain", "Cave" };

    /** 第 {@code row} 行（0..12）的名字：0 是品种行，1..12 是那十二条染色体。 */
    private static String pe$beeRowLabel(int row) {
        if (row <= 0) return label("pe.gt.hatch.gui.bee_row_species", "Species");
        final int index = row - 1;
        if (index >= BEE_TRAIT_KEYS.length) return "";
        return label(BEE_TRAIT_KEYS[index], BEE_TRAIT_FALLBACK[index]);
    }

    /**
     * 选择态的名字。0-5 是十二个性状行与物种行共用的六态（D8），第 6 格"杂交"只有物种行有（D11）；回退值就是遗传学的写法
     * 本身，于是没翻译的客户端也不会把状态读错。
     */
    private static final String[] BEE_STATE_KEYS = { "pe.gt.hatch.gui.bee_state_a_asis",
        "pe.gt.hatch.gui.bee_state_b_asis", "pe.gt.hatch.gui.bee_state_a_dominant",
        "pe.gt.hatch.gui.bee_state_a_recessive", "pe.gt.hatch.gui.bee_state_b_dominant",
        "pe.gt.hatch.gui.bee_state_b_recessive", "pe.gt.hatch.gui.bee_state_cross" };

    private static final String[] BEE_STATE_FALLBACK = { "A", "B", "AA", "aa", "BB", "bb", "AxB" };

    /**
     * 一行的选择态印成什么。<b>行号要进来</b>：物种行比性状行多一态（D11），于是同一个下标在两类行上不一定是同一句话。
     * 物种行的上限是上面那张键表，性状行的上限是端口自己的 {@code PE_STATE_COUNT}——第 6 格是它永远到不了的地方，钳在这里
     * 而不是让它印出"杂交"。
     */
    private static String pe$beeStateLabel(int row, int state) {
        final int count = row <= 0 ? BEE_STATE_KEYS.length : MTEHatchBeePort.PE_STATE_COUNT;
        if (state < 0 || state >= count) return "";
        return label(BEE_STATE_KEYS[state], BEE_STATE_FALLBACK[state]);
    }

    /** 蜂型：雄蜂 / 公主蜂（下一只凭空生成的蜂由这里定，D9）。 */
    private static String pe$beeTypeLabel(int type) {
        return type == PeBeeLink.PE_TYPE_PRINCESS ? label("pe.gt.hatch.gui.bee_type_princess", "Princess")
            : label("pe.gt.hatch.gui.bee_type_drone", "Drone");
    }

    /**
     * 品种的显示名。{@code PeBeeLink} 是唯一碰林业的类，它答不出来（林业缺失 / uid 不认识）时退回 uid 本身——页上因此
     * 永远有字，而不是一行空白。
     *
     * <p>整段包在 {@code Throwable} 里而不是只判 null：一个存档里留着品种 uid、而林业后来被卸掉的世界会让林业的注册表
     * 直接抛 {@code LinkageError}，而那是一个<b>绘制</b>路径——一格文字换来整个界面崩掉不划算。</p>
     */
    private static String pe$beeSpeciesName(String uid) {
        if (uid == null) return "";
        try {
            final String name = PeBeeLink.pe$speciesName(uid);
            return name == null || name.isEmpty() ? uid : name;
        } catch (Throwable absent) {
            return uid;
        }
    }

    /**
     * 一个等位基因选择器现在的读数：<b>等位基因的名字</b>。用户看着“寿命 #13”问“这个数字对应的文本是什么”——那个数字
     * 是这一条染色体的等位基因按 uid 排序后的第几项，玩家读不出任何东西。
     *
     * <p>名字由端口答（{@link MTEHatchBeePort#pe$alleleChoiceName(int)} 与
     * {@link MTEHatchBeePort#pe$alleleNameAt(int, int)}），因为“行号到染色体”那张表是端口的私有常量
     * （{@code PE_ROW_CHROMOSOME}）；在这里再抄一份，屏上的名字和真正写进蜂里的那一项就有机会分家。</p>
     *
     * <p>端口答不出来（这一侧还没有端口、林业缺失、uid 已经不在注册表里）时退回 {@code #n}：那个数字一直是对的，只是
     * 不好读，所以它是最合适的后备，而不是一行空白。名字太长时由 {@link #pe$drawBeeBand()} 那一句
     * {@code trimStringToWidth} 按这一行真实的宽度裁掉尾巴——行名印在前面，被裁掉的总是名字。</p>
     *
     * <p><b>名字后面跟的是这一项自己的数值</b>（{@link MTEHatchBeePort#pe$alleleEffectAt(int, int)}，D16）：wiki 的性状
     * 表给出的正是“这个名字到底换成多少”——{@code Fast} 与 {@code Fastest} 差多少没有任何名字说得出来。数值取不到时这
     * 一行就只剩名字：分隔符跟着数值一起出现，绝不留下一个孤零零的空格。{@code -1} 是“还没动过这一行”，应用那一侧会跳过
     * 这条染色体，所以这一行印“不改”（{@code pe.gt.hatch.gui.bee_keep}）——一个短横读起来像个数值。</p>
     */
    private String pe$beeAlleleText(int row, MTEHatchBeePort port) {
        final int index = container.pe$beeAllele(row);
        if (index < 0) return label("pe.gt.hatch.gui.bee_keep", "keep");
        final String name = pe$beeAlleleName(row, index, port);
        final String effect = pe$beeAlleleEffect(row, index, port);
        final String text = name == null ? "#" + (index + 1) : name;
        // Word and number, never a dangling separator: no number means the row is the name alone.
        return effect == null ? text : text + " " + effect;
    }

    /**
     * 端口答出来的名字，或者 {@code null}。整段包在 {@code Throwable} 里：这是一条<b>绘制</b>路径，而一个存档里留着
     * uid、林业后来被卸掉的世界会让林业的注册表抛 {@code LinkageError}——一条读数换来整个界面崩掉不划算（与
     * {@link #pe$beeSpeciesName} 同一条理由）。
     *
     * <p><b>两条路都要走。</b>先问端口自己记住的那一项（{@code pe$alleleChoiceName}）：服务端与单人局的宿主副本上
     * 它就是页上这个数，因为快照正是从那份下标写出来的。端口的那个数组在纯客户端上永远是 {@code -1}（快照只进窗口，
     * 不上端口，见 {@link MTEHatchBeePort#pe$alleleNameAt(int, int)} 的说明），于是再拿页正在印的这个下标问一次——
     * 否则客户端只会看到 {@code #n} 不变，也就是这次要修的那句话本身。</p>
     */
    private static String pe$beeAlleleName(int row, int index, MTEHatchBeePort port) {
        if (port == null) return null;
        try {
            final String own = port.pe$alleleChoiceName(row);
            final String name = own == null ? port.pe$alleleNameAt(row, index) : own;
            return name == null || name.isEmpty() ? null : name;
        } catch (Throwable absent) {
            return null;
        }
    }

    /**
     * 端口答出来的数值，或者 {@code null}；取值的方式与 {@link #pe$beeAlleleName} 逐条相同，理由也相同。
     *
     * <p><b>两条路都要走。</b>先问端口自己记住的那一项（它的 {@code pe$alleleIndex(row)} 就是这个页上印的数，服务端与单人局
     * 的宿主副本上确实如此）。纯客户端那一侧这个数组永远是 {@code -1}（快照只进窗口，不上端口），所以再拿页正在印的这个
     * 下标问一次——否则客户端只会看到名字，永远看不到数值。整段包在 {@code Throwable} 里同样是“这是一条<b>绘制</b>路径”的
     * 理由：林业被卸掉的世界里注册表会抛 {@code LinkageError}，一个数值换整个界面崩掉不划算。</p>
     */
    private static String pe$beeAlleleEffect(int row, int index, MTEHatchBeePort port) {
        if (port == null) return null;
        try {
            final String own = port.pe$alleleEffectAt(row, port.pe$alleleIndex(row));
            final String effect = own == null ? port.pe$alleleEffectAt(row, index) : own;
            return effect == null || effect.isEmpty() ? null : effect;
        } catch (Throwable absent) {
            return null;
        }
    }

    /**
     * 这个方块上的蜂巢仓，或 {@code null}。<b>坐标到方块走的是模块里那一条解析</b>（{@code PEGTHatchGuiHandler#host}：
     * GT 的砖块是 {@code BaseMetaTileEntity}，我们的机器挂在 {@code getMetaTileEntity()} 上），所以这里不再写第二套
     * 转换；只读的 {@code pe$beePortIfAny()} 也不会顺手建端口。世界还没给到、方块已被拆、这一侧还没造出端口，都只是
     * {@code null}，于是读数退回 {@code #n}。
     */
    private MTEHatchBeePort pe$beePort() {
        try {
            final MTEHatchProjectEBase block = PEGTHatchGuiHandler
                .host(Minecraft.getMinecraft().theWorld, container.pe$x(), container.pe$y(), container.pe$z());
            return block == null ? null : block.pe$beePortIfAny();
        } catch (Throwable absent) {
            return null;
        }
    }

    /**
     * <b>把五十五个按钮刷成快照里那一页的样子</b>：页签标出当前那一页，确定键只在有东西可确定的三页出现，选择器印
     * “性状: 状态”，冻结印 ON/OFF，灭绝 / 安乐按这一行自己的那一个词。每拍都刷，因为页签与选择值都是从消息回来的。
     */
    private void pe$updateBeeButtons() {
        if (!container.pe$beeReserved()) return;
        final int tab = container.pe$beeTab();
        final boolean live = container.pe$beeLive();
        final boolean confirmShown = tab >= 0 && tab <= 2;
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            if (button.id < BUTTON_BEE_TAB_BASE || button.id > BUTTON_BEE_CROSS) continue;
            button.visible = false;
            button.enabled = live;
            final int tabIndex = button.id - BUTTON_BEE_TAB_BASE;
            if (tabIndex >= 0 && tabIndex < BEE_TAB_COUNT) {
                button.visible = true;
                button.displayString = (tab == tabIndex ? "> " : "") + pe$beeTabLabel(tabIndex);
                continue;
            }
            if (button.id == BUTTON_BEE_CONFIRM) {
                button.visible = confirmShown;
                continue;
            }
            final int previous = button.id - BUTTON_BEE_ALLELE_PREV_BASE;
            if (previous >= 0 && previous < MTEHatchBeePort.PE_ALLELE_ROWS) {
                button.visible = tab == 1;
                continue;
            }
            final int next = button.id - BUTTON_BEE_ALLELE_NEXT_BASE;
            if (next >= 0 && next < MTEHatchBeePort.PE_ALLELE_ROWS) {
                button.visible = tab == 1;
                continue;
            }
            final int cycle = button.id - BUTTON_BEE_CYCLE_BASE;
            if (cycle >= 0 && cycle < MTEHatchBeePort.PE_ROW_COUNT) {
                button.visible = tab == 2;
                button.displayString = pe$beeRowLabel(cycle) + ": "
                    + pe$beeStateLabel(cycle, container.pe$beeSelection(cycle));
                continue;
            }
            if (button.id == BUTTON_BEE_TYPE) {
                button.visible = tab == 2;
                button.displayString = pe$beeTypeLabel(container.pe$beeType());
                continue;
            }
            if (button.id == BUTTON_BEE_EVOLVE || button.id == BUTTON_BEE_SEND) {
                button.visible = tab == 3;
                continue;
            }
            final int freeze = button.id - BUTTON_BEE_FREEZE_BASE;
            if (freeze >= 0 && freeze < MTEHatchBeePort.PE_SPECIES_ROWS) {
                button.visible = tab == 4;
                button.displayString = label("pe.gt.hatch.gui.bee_freeze", "Freeze") + ": "
                    + label(
                        container.pe$beeFrozen(freeze) ? "pe.gt.hatch.gui.on" : "pe.gt.hatch.gui.off",
                        container.pe$beeFrozen(freeze) ? "ON" : "OFF");
                continue;
            }
            final int destroy = button.id - BUTTON_BEE_DESTROY_BASE;
            if (destroy >= 0 && destroy < MTEHatchBeePort.PE_SPECIES_ROWS) {
                button.visible = tab == 4;
                button.displayString = container.pe$beeCelestial()
                    ? label("pe.gt.hatch.gui.bee_mercy", "Mercy")
                    : label("pe.gt.hatch.gui.bee_destroy", "Destroy");
                // 空着的种群行没有东西可灭绝 / 安乐：按钮灰着，玩家一眼看出这一行还没有品种。
                button.enabled = live && container.pe$beeSpeciesUid(destroy) != null;
                continue;
            }
            if (button.id == BUTTON_BEE_KILL_SIX) button.visible = tab == 5;
            if (button.id == BUTTON_BEE_CROSS) {
                // D14：列表少于两项就没有可选的东西（红物质那一行的列表恒空），键整个不画——visible 同时管绘制与点击。
                final String[] cross = container.pe$beeCrossResults();
                final int pick = container.pe$beeCrossIndex();
                button.visible = tab == 2 && cross.length >= 2;
                final String uid = pick >= 0 && pick < cross.length ? cross[pick] : null;
                button.displayString = label("pe.gt.hatch.gui.bee_cross", "Result")
                    + (uid == null ? "" : ": " + pe$beeSpeciesName(uid));
            }
        }
    }

    /**
     * <b>控件带上那几行“只有文字”的东西</b>：第 2 页签每个选择器左侧的性状名与它当前的读数，第 5 页签三行种群的品种名
     * 与两个繁殖度，以及页签行下面那条状态行。
     *
     * <p>状态行是<b>端口的回答</b>（{@link PEGTHatchPatternContainer#pe$beeStatusKey()}）：二十条状态各有一句话，于是每一次拒绝都在页上
     * 自己解释清楚。红物质那一行还多一个十秒闸门的读数——那是它独有的（D4），天界那一行没有闸门。</p>
     */
    private void pe$drawBeeBand() {
        final int tab = container.pe$beeTab();
        final int left = container.gridX();
        final int column = container.beeColumnWidth();
        final MTEHatchBeePort port = tab == 1 ? pe$beePort() : null;
        if (tab == 1) {
            final int width = column - 2 * BEE_STEP - BEE_TEXT_GAP;
            for (int row = 0; row < MTEHatchBeePort.PE_ALLELE_ROWS; row++) {
                final String text = pe$beeRowLabel(row + 1) + " " + pe$beeAlleleText(row, port);
                fontRendererObj.drawString(
                    fontRendererObj.trimStringToWidth(text, width),
                    left + container.beeColumnX(row / BEE_HALF_ROWS),
                    container.beeRowTop(row % BEE_HALF_ROWS) + 6,
                    COLOR_TEXT);
            }
        }
        if (tab == 4) {
            final int width = container.beeRowWidth() - 2 * BEE_SWARM_BUTTON - BEE_TEXT_GAP - 4;
            for (int row = 0; row < MTEHatchBeePort.PE_SPECIES_ROWS; row++) {
                final String uid = container.pe$beeSpeciesUid(row);
                final String name = uid == null ? label("pe.gt.hatch.gui.bee_row_empty", "<empty>")
                    : pe$beeSpeciesName(uid);
                final String text = name + "  " + label("pe.gt.hatch.gui.bee_male", "M")
                    + Long.toString(container.pe$beeMale(row)) + " / " + label("pe.gt.hatch.gui.bee_female", "F")
                    + Long.toString(container.pe$beeFemale(row));
                fontRendererObj.drawString(
                    fontRendererObj.trimStringToWidth(text, width),
                    left,
                    container.beeRowTop(row) + 6,
                    uid == null ? COLOR_DIM : COLOR_TEXT);
            }
        }
        // 状态行落在标准按钮栏那一行：蜂巢这一页没有上一页 / 下一页，所以那一段整片空着，只留着右边的“总览”。
        final String status = label(
            container.pe$beeStatusKey(),
            PEGTHatchPatternContainer.pe$beeStatusFallback(container.pe$beeStatus()));
        final int gate = container.pe$beeCelestial() ? 0 : container.pe$beeCooldown();
        final String line = gate > 0
            ? status + "  " + label("pe.gt.hatch.gui.bee_gate", "Gate") + " " + (gate + 19) / 20 + "s"
            : status;
        // D15 的“本页用哪些槽位”：容器从格子自己的标签反推，答 null 就是这一侧还算不出来，那时整行保持原样。
        final String slots = container.pe$beeSlotHint();
        final String hint = slots == null ? null
            : slots.isEmpty() ? label("pe.gt.hatch.gui.bee_no_slots", "No slots")
                : label("pe.gt.hatch.gui.bee_use_slots", "Slots") + ": " + slots;
        final int rowWidth = xSize - 2 * EDGE - WIDE_BUTTON - 8;
        final int hintWidth = hint == null ? 0 : fontRendererObj.getStringWidth(hint);
        // 状态让出提示那一段宽度：两句都要读得懂，而不是压在一起（提示答不出来时这一行就是原来那一行）。
        final int statusRoom = hint == null ? rowWidth : Math.max(0, rowWidth - hintWidth - 2 * BEE_TEXT_GAP);
        // 刚按过的那一条性状行在这里把它在那 126px 里说不完的话说完（理由见 beeAlleleRow）；状态那一句仍然跟在后面，
        // 被拒的那一按照样有话说。没有按过、或按的不是性状行时，这一行就是原来那一句。
        final String said = port != null && beeAlleleRow >= 0 && beeAlleleRow < MTEHatchBeePort.PE_ALLELE_ROWS
            ? pe$beeRowLabel(beeAlleleRow + 1) + ": " + pe$beeAlleleText(beeAlleleRow, port) + "  " + line
            : line;
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(said, statusRoom),
            left,
            container.buttonTop() + 6,
            container.pe$beeStatus() == MTEHatchBeePort.PE_BEE_STATUS_OK ? COLOR_GOOD : COLOR_DIM);
        if (hint != null) {
            // 贴在那一段的右端、与状态行同一行：页上没有翻页箭头，这一行的左边归状态，右边这一段本来就空着。
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(hint, rowWidth),
                left + rowWidth - Math.min(hintWidth, rowWidth),
                container.buttonTop() + 6,
                COLOR_DIM);
        }
    }

    /**
     * 蜂巢页每一格自己报的那一栏（{@code 1} / {@code 2} / {@code 3A}…{@code 6}），写在格子左上角里侧一格。
     *
     * <p>十格 / 九格在这一页长得一模一样，玩家对不上"这一格是第几栏"，而格子没有 tooltip 能说明自己，所以字只能贴在格
     * 子上。字从容器答（{@link PEGTHatchPatternContainer#pe$beeSlotTag(int)}），也就是从端口答：D 槽、4 号栏与 6 号栏
     * 的位置都由端口自己说，端口还没建出来时容器答 {@code null}，这里一样不写。</p>
     *
     * <p>只写活动格：停到窗口外的格子（{@code xDisplayPosition < 0}）与本页不判活的格子都不画——那种格子上放不下东西，
     * 贴一个号码只会让人以为那里能放。字用 {@link #COLOR_DIM}：它压在蜂的图标上，要比图标暗才不挡品种辨认。</p>
     */
    private void pe$drawBeeTags() {
        if (!container.pe$beeReserved()) return;
        for (int i = 0; i < container.contentSlots(); i++) {
            final Object object = container.inventorySlots.get(i);
            if (!(object instanceof PEGTHatchPatternContainer.ContentSlot)) continue;
            final PEGTHatchPatternContainer.ContentSlot slot = (PEGTHatchPatternContainer.ContentSlot) object;
            if (slot.kind() != PEGTHatchPatternContainer.KIND_BEE_PAGE) continue;
            if (slot.xDisplayPosition < 0 || !slot.pe$isActive()) continue;
            final String tag = container.pe$beeSlotTag(slot.local());
            if (tag == null) continue;
            // Screen space, because this runs after the inherited pass (see drawScreen): the well's inside is exactly 16x16,
            // so one pixel in from the slot origin keeps the glyph inside it and off the neighbouring slot 18 pixels away.
            fontRendererObj.drawStringWithShadow(
                tag,
                guiLeft + slot.xDisplayPosition + 1,
                guiTop + slot.yDisplayPosition + 1,
                COLOR_DIM);
        }
    }

    /**
     * <b>五十五个键的点击</b>都只发一个请求，页上一格都不自己算：页签走 {@code PE_BEE_TAB}，箭头走
     * {@code PE_BEE_ALLELE}（{@code (row << 16) | delta}），六态选择器走 {@code PE_BEE_CYCLE}
     * （{@code (row << 3) | direction}），其余各走自己那一个 op。服务端复核行、端口与开关，被拒绝的那一按由状态行回答。
     */
    private boolean pe$beePressed(GuiButton button) {
        final int tabIndex = button.id - BUTTON_BEE_TAB_BASE;
        if (tabIndex >= 0 && tabIndex < BEE_TAB_COUNT) {
            beeAlleleRow = -1;
            pe$request(PEGTHatchNetwork.PE_BEE_TAB, tabIndex, "");
            return true;
        }
        if (button.id == BUTTON_BEE_CONFIRM) {
            // 一个确定键三个意思，因为三页各只有一个动作；页签越界（手搓）就什么都不发。
            final int tab = container.pe$beeTab();
            if (tab == 0) pe$request(PEGTHatchNetwork.PE_BEE_PURIFY, 0, "");
            else if (tab == 1) pe$request(PEGTHatchNetwork.PE_BEE_MODIFY, 0, "");
            else if (tab == 2) pe$request(PEGTHatchNetwork.PE_BEE_EQUALIZE, 0, "");
            return true;
        }
        final int previous = button.id - BUTTON_BEE_ALLELE_PREV_BASE;
        if (previous >= 0 && previous < MTEHatchBeePort.PE_ALLELE_ROWS) {
            // delta is masked into the low half: a bare (row << 16) | -1 collapses to -1 for row 0, which the port
            // refuses as BAD_REQUEST - the same encoding the port documents.
            beeAlleleRow = previous;
            pe$request(PEGTHatchNetwork.PE_BEE_ALLELE, (previous << 16) | (-1 & 0xFFFF), "");
            return true;
        }
        final int next = button.id - BUTTON_BEE_ALLELE_NEXT_BASE;
        if (next >= 0 && next < MTEHatchBeePort.PE_ALLELE_ROWS) {
            beeAlleleRow = next;
            pe$request(PEGTHatchNetwork.PE_BEE_ALLELE, (next << 16) | (1 & 0xFFFF), "");
            return true;
        }
        final int cycle = button.id - BUTTON_BEE_CYCLE_BASE;
        if (cycle >= 0 && cycle < MTEHatchBeePort.PE_ROW_COUNT) {
            // D8 wants both directions on one row: the left click steps to the next of that row's states (six on a trait
            // row, seven on the species row - D11) and the right click back; Shift + left stays as the alias the first
            // version shipped (see pe$beeCycle).
            pe$beeCycle(button, Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT));
            return true;
        }
        if (button.id == BUTTON_BEE_TYPE) {
            pe$request(
                PEGTHatchNetwork.PE_BEE_BEETYPE,
                container.pe$beeType() == PeBeeLink.PE_TYPE_PRINCESS ? PeBeeLink.PE_TYPE_DRONE
                    : PeBeeLink.PE_TYPE_PRINCESS,
                "");
            return true;
        }
        if (button.id == BUTTON_BEE_EVOLVE) {
            pe$request(PEGTHatchNetwork.PE_BEE_DUPLICATE, 0, "");
            return true;
        }
        if (button.id == BUTTON_BEE_SEND) {
            pe$request(PEGTHatchNetwork.PE_BEE_SEND, 0, "");
            return true;
        }
        final int freeze = button.id - BUTTON_BEE_FREEZE_BASE;
        if (freeze >= 0 && freeze < MTEHatchBeePort.PE_SPECIES_ROWS) {
            pe$request(PEGTHatchNetwork.PE_BEE_FREEZE, freeze, "");
            return true;
        }
        final int destroy = button.id - BUTTON_BEE_DESTROY_BASE;
        if (destroy >= 0 && destroy < MTEHatchBeePort.PE_SPECIES_ROWS) {
            // One button, two meanings, decided by the row this window belongs to - and re-checked on the server.
            pe$request(
                container.pe$beeCelestial() ? PEGTHatchNetwork.PE_BEE_MERCY : PEGTHatchNetwork.PE_BEE_EXTINCT,
                destroy,
                "");
            return true;
        }
        if (button.id == BUTTON_BEE_KILL_SIX) {
            pe$request(PEGTHatchNetwork.PE_BEE_KILL_SIX, 0, "");
            return true;
        }
        if (button.id == BUTTON_BEE_CROSS) {
            pe$beeCross(false);
            return true;
        }
        return false;
    }

    /**
     * D14 的结果选择器那一下：左键往前（{@code +1}）、右键与 Shift + 左键往后（{@code -1}），与其它几个蜂巢循环键同一个手势规则。
     *
     * <p>候选不足两个时什么都不发：那一格根本没画出来，走到这里只可能是手搓的点击，而服务端也会用自己的列表再拒一次。
     * 下标不进这个值——往哪边走一次是页的事，绕回到哪一项是端口的事（它才知道列表现在有多长）。</p>
     */
    private void pe$beeCross(boolean back) {
        if (container.pe$beeCrossResults().length < 2) return;
        pe$request(PEGTHatchNetwork.PE_BEE_CROSS, back ? -1 : 1, "");
    }

    /**
     * <b>选择器的那一下：左键下一态、右键上一态</b>（性状行六态、物种行七态，D8 / D11）。方向位只在这里算：{@code 1} 就是页上原有的 Shift + 左键
     * 那一支的编码，端口按 {@code (row << 3) | dir} 读它。右键因此不只是换个手势，走的是同一条早就被验证过的路。
     */
    private void pe$beeCycle(GuiButton button, boolean back) {
        pe$request(PEGTHatchNetwork.PE_BEE_CYCLE, ((button.id - BUTTON_BEE_CYCLE_BASE) << 3) | (back ? 1 : 0), "");
    }

    /**
     * 光标底下的那一格六态选择器，或 {@code null}。<b>右键必须先落到某一行上</b>：{@code PE_BEE_CYCLE} 的值里带着行号，
     * 猜一行就是替玩家按了他没按的那一格。所以这里照{@link #pe$updateBeeButtons()} 写下的那两位（enabled / visible）
     * 再判一次：右键只落在玩家眼睛看得见、按得动的那一格上。
     */
    private GuiButton pe$beeCycleAt(int mouseX, int mouseY) {
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            final int cycle = button.id - BUTTON_BEE_CYCLE_BASE;
            if (cycle < 0 || cycle >= MTEHatchBeePort.PE_ROW_COUNT) continue;
            if (!button.visible || !button.enabled) continue;
            if (pe$inside(mouseX, mouseY, button.xPosition, button.yPosition, button.width, button.height)) return button;
        }
        return null;
    }

    /**
     * 光标底下那一格结果选择器，或 {@code null}。与 {@link #pe$beeCycleAt} 同一条规则：右键只落在玩家眼睛看得见、按得动的那一格上，
     * 隐藏的键（候选不足两个、或不在第 3 个页签上）绝不能吃到一个右键。
     */
    private GuiButton pe$beeCrossAt(int mouseX, int mouseY) {
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            if (button.id != BUTTON_BEE_CROSS) continue;
            if (!button.visible || !button.enabled) continue;
            if (pe$inside(mouseX, mouseY, button.xPosition, button.yPosition, button.width, button.height)) return button;
        }
        return null;
    }

    /**
     * Role 3's three text fields, built where the container reserves their rows ({@link PEGTHatchPatternContainer#stockParamRowTop}).
     *
     * <p>A field that already exists keeps the text the player is in the middle of typing; otherwise it is filled with the
     * value the block currently holds, so a re-layout (a page turn, a window resize) never invents a number.</p>
     */
    private void pe$initStockFields() {
        if (!container.pe$stockParamsReserved()) {
            stockCap = null;
            stockRefresh = null;
            stockMin = null;
            return;
        }
        final String capText = pe$keepText(stockCap, container.stockingCapMultiplier());
        final String refreshText = pe$keepText(stockRefresh, container.stockingRefreshTicks());
        final String minText = pe$keepText(stockMin, container.stockingMinPerSlot());
        stockCap = pe$stockField(0, capText);
        stockRefresh = pe$stockField(1, refreshText);
        stockMin = pe$stockField(2, minText);
    }

    /** What one field keeps across a re-layout: the focused field's own text, else the number the container holds. */
    private static String pe$keepText(GuiTextField field, long stored) {
        if (field != null && field.isFocused()) return field.getText();
        return Long.toString(stored);
    }

    /** One text field of that block: the row is the container's, the width is the container's, the rest is vanilla. */
    private GuiTextField pe$stockField(int row, String text) {
        final GuiTextField field = new GuiTextField(
            Minecraft.getMinecraft().fontRenderer,
            guiLeft + container.stockParamFieldX(),
            guiTop + container.stockParamRowTop(row),
            container.stockParamFieldWidth(),
            container.stockParamFieldHeight());
        // 19 digits is the longest long this page accepts; the server parses the text itself, so this is a comfort limit.
        field.setMaxStringLength(19);
        field.setText(text == null ? "" : text);
        return field;
    }

    /** The three fields as a list, in row order, so the click, the key and the draw paths all walk the same three. */
    private GuiTextField[] pe$stockFields() {
        if (stockCap == null || stockRefresh == null || stockMin == null) return new GuiTextField[0];
        return new GuiTextField[] { stockCap, stockRefresh, stockMin };
    }

    /** Which of the three fields the cursor is over, or -1. */
    private int pe$stockFieldAt(int mouseX, int mouseY) {
        final GuiTextField[] fields = pe$stockFields();
        for (int row = 0; row < fields.length; row++) {
            if (pe$inside(
                mouseX,
                mouseY,
                guiLeft + container.stockParamFieldX(),
                guiTop + container.stockParamRowTop(row),
                container.stockParamFieldWidth(),
                container.stockParamFieldHeight())) {
                return row;
            }
        }
        return -1;
    }

    /**
     * Sends one field as a request. Empty text is ignored (a cleared field is not a number the block should be asked to
     * store); everything else is the server's to validate - this method neither parses nor clamps, so the two sides can never
     * disagree about what a legal value is.
     */
    private void pe$submitStock(int row) {
        final GuiTextField[] fields = pe$stockFields();
        if (row < 0 || row >= fields.length) return;
        final String text = fields[row].getText() == null ? "" : fields[row].getText().trim();
        fields[row].setFocused(false);
        if (text.isEmpty()) {
            pe$syncStockFields();
            return;
        }
        final byte op = row == 0 ? PEGTHatchPatternContainer.PE_STOCK_MULTIPLIER
            : row == 1 ? PEGTHatchPatternContainer.PE_STOCK_REFRESH : PEGTHatchPatternContainer.PE_STOCK_MIN;
        pe$request(op, 0, text);
    }

    /** Abandons what was typed in a field and shows the block's number again (a rejected input, a page turn). */
    private void pe$syncStockFields() {
        final GuiTextField[] fields = pe$stockFields();
        final long[] stored = { container.stockingCapMultiplier(), container.stockingRefreshTicks(),
            container.stockingMinPerSlot() };
        for (int row = 0; row < fields.length; row++) {
            if (fields[row].isFocused()) continue;
            final String wanted = Long.toString(stored[row]);
            if (!wanted.equals(fields[row].getText())) fields[row].setText(wanted);
        }
    }

    /**
     * Role 8's two typed rows, on the rows the container places for them
     * ({@link PEGTHatchPatternContainer#maintenanceRowTop(int)}) and in role 3's parameter column, so a number field sits
     * at the same place on every page of this window.
     */
    private void pe$initMaintenanceFields() {
        maintenancePercentField = container.maintenancePercentEditable()
            ? pe$numberField(0, pe$keepText(maintenancePercentField, container.maintenancePercent()))
            : null;
        maintenanceLockTicksField = container.maintenanceLockEditable()
            ? pe$numberField(2, pe$keepText(maintenanceLockTicksField, container.maintenanceLockTicks()))
            : null;
    }

    /** One typed number of that page: the row is the container's, the column is role 3's, the rest is vanilla. */
    private GuiTextField pe$numberField(int row, String text) {
        final GuiTextField field = new GuiTextField(
            Minecraft.getMinecraft().fontRenderer,
            guiLeft + container.stockParamFieldX(),
            guiTop + container.maintenanceRowTop(row),
            container.stockParamFieldWidth(),
            container.stockParamFieldHeight());
        // 19 digits is the longest number this page accepts; the server parses the text itself, so this is a comfort limit.
        field.setMaxStringLength(19);
        field.setText(text == null ? "" : text);
        return field;
    }

    /**
     * Both fields in row order, an unbuilt one as {@code null}: index 0 is the multiplier row and index 1 the lock's tick
     * row, so an index survives a row this block does not let the window edit.
     */
    private GuiTextField[] pe$maintenanceFields() {
        return new GuiTextField[] { maintenancePercentField, maintenanceLockTicksField };
    }

    /** Screen row of field {@code index}: the multiplier row of the page, or its lock duration row. */
    private static int pe$maintenanceRow(int index) {
        return index == 0 ? 0 : 2;
    }

    /** Which of the two fields the cursor is over, or -1. */
    private int pe$maintenanceFieldAt(int mouseX, int mouseY) {
        final GuiTextField[] fields = pe$maintenanceFields();
        for (int index = 0; index < fields.length; index++) {
            if (fields[index] == null) continue;
            if (pe$inside(
                mouseX,
                mouseY,
                guiLeft + container.stockParamFieldX(),
                guiTop + container.maintenanceRowTop(pe$maintenanceRow(index)),
                container.stockParamFieldWidth(),
                container.stockParamFieldHeight())) {
                return index;
            }
        }
        return -1;
    }

    /** Every typed field of this window, so the escape, the click and the draw paths walk the same list. */
    private GuiTextField[] pe$textFields() {
        final GuiTextField[] stock = pe$stockFields();
        final GuiTextField[] maintenance = pe$maintenanceFields();
        final GuiTextField[] all = new GuiTextField[stock.length + maintenance.length];
        System.arraycopy(stock, 0, all, 0, stock.length);
        System.arraycopy(maintenance, 0, all, stock.length, maintenance.length);
        return all;
    }

    /**
     * Sends one of role 8's rows as a request, the way {@link #pe$submitStock} sends one of role 3's: empty text is
     * ignored, everything else is the server's to parse and clamp, so the two sides cannot disagree about what a legal
     * value is.
     */
    private void pe$submitMaintenance(int index) {
        final GuiTextField[] fields = pe$maintenanceFields();
        if (index < 0 || index >= fields.length || fields[index] == null) return;
        final String text = fields[index].getText() == null ? "" : fields[index].getText().trim();
        fields[index].setFocused(false);
        if (text.isEmpty()) {
            pe$syncMaintenanceFields();
            return;
        }
        pe$request(
            index == 0 ? PEGTHatchPatternContainer.PE_PARAM_PERCENT_TEXT : PEGTHatchPatternContainer.PE_PARAM_LOCK_TEXT,
            0,
            text);
    }

    /** Abandons what was typed in a row of role 8's page and shows the block's number again. */
    private void pe$syncMaintenanceFields() {
        final GuiTextField[] fields = pe$maintenanceFields();
        final int[] stored = { container.maintenancePercent(), container.maintenanceLockTicks() };
        for (int index = 0; index < fields.length; index++) {
            final GuiTextField field = fields[index];
            if (field == null || field.isFocused()) continue;
            final String wanted = Integer.toString(stored[index]);
            if (!wanted.equals(field.getText())) field.setText(wanted);
        }
    }

    /**
     * Role 8's one remaining button: the lock switch of its first row. It stays a button because it is a boolean - there
     * is no number to type - while the two rows above and below it are fields ({@link #pe$initMaintenanceFields()}).
     */
    private void pe$initLockButton() {
        if (!container.maintenanceLockSupported()) return;
        buttonList.add(
            new GuiButton(
                BUTTON_LOCK_TOGGLE,
                guiLeft + container.gridX(),
                guiTop + container.maintenanceRowTop(1),
                2 * STEP_BUTTON + 2,
                BUTTON_HEIGHT,
                label("pe.gt.maintenance.gui.lock_off", "OFF")));
    }

    /** A lang key with an English fallback, so an untranslated client still shows a label and not a key. */
    private static String label(String key, String fallback) {
        final String text = StatCollector.translateToLocal(key);
        return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
    }

    /**
     * {@link #label(String, String)} with arguments: an untranslated key falls back to the English line formatted with the
     * same arguments, so a client in one of the eight languages this mod ships never reads a raw key in the tooltip.
     */
    private static String label(String key, String fallback, Object... args) {
        final String text = StatCollector.translateToLocalFormatted(key, args);
        return text == null || text.isEmpty() || key.equals(text) ? String.format(fallback, args) : text;
    }

    /**
     * 角色 65/66 的流体格：格子的井由 {@link #drawGuiContainerBackgroundLayer} 那一圈通用绘制画好（流体格也是
     * {@link PEGTHatchPatternContainer.ContentSlot}，位置与别的格子一样），这里只把<b>流体本身</b>与罐里的量画上去。
     *
     * <p>画法照 {@code pe$drawFluidBlock}（角色 3 的流体块）：同一个 {@code drawTexturedModelRectFromIcon} 画 16x16 的
     * 静止材质、同一个半尺寸的 {@code shortNumber} 压在井左上角。坐标只取格子的
     * {@code xDisplayPosition/yDisplayPosition}，不另建一套流体坐标——那一套正是"格子与背包重叠"那类毛病的来源。</p>
     */
    private void pe$drawFluidCells() {
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            if (!(slot instanceof PEGTHatchPatternContainer.ContentSlot)) continue;
            final PEGTHatchPatternContainer.ContentSlot content = (PEGTHatchPatternContainer.ContentSlot) slot;
            if (!pe$fluidCellKind(content.kind())) continue;
            final FluidStack stack = container.pe$fluidCell(content.local());
            if (stack == null || stack.getFluid() == null) continue;
            final Fluid fluid = stack.getFluid();
            final int x = slot.xDisplayPosition;
            final int y = slot.yDisplayPosition;
            if (fluid.getStillIcon() != null) {
                mc.getTextureManager()
                    .bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
                final int color = fluid.getColor();
                org.lwjgl.opengl.GL11.glColor4f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F,
                    (color & 255) / 255F, 1F);
                drawTexturedModelRectFromIcon(x, y, fluid.getStillIcon(), 16, 16);
                org.lwjgl.opengl.GL11.glColor4f(1F, 1F, 1F, 1F);
            }
            org.lwjgl.opengl.GL11.glPushMatrix();
            org.lwjgl.opengl.GL11.glTranslatef(x, y, 0F);
            org.lwjgl.opengl.GL11.glScalef(0.5F, 0.5F, 1F);
            fontRendererObj.drawStringWithShadow(PEGTHatchNumbers.shortNumber(container.pe$fluidCellAmount(content.local())),
                0, 0, 0xFFFFFF);
            org.lwjgl.opengl.GL11.glPopMatrix();
        }
    }

    /** Whether a content kind is one of the two fluid pages. */
    private static boolean pe$fluidCellKind(int kind) {
        return kind == PEGTHatchPatternContainer.KIND_MANUAL_FLUID
            || kind == PEGTHatchPatternContainer.KIND_WIRELESS_SEND_HATCH;
    }

    /**
     * 显示流体名、当前存量、该档位单罐容量和装卸手势。GT 的 L 和 Forge 的 mB 等量。
     */
    private void pe$drawFluidCellHover(int mouseX, int mouseY) {
        if (container.pe$fluidCellCount() <= 0) return;
        final int mx = mouseX - guiLeft;
        final int my = mouseY - guiTop;
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            if (!(slot instanceof PEGTHatchPatternContainer.ContentSlot)) continue;
            final PEGTHatchPatternContainer.ContentSlot content = (PEGTHatchPatternContainer.ContentSlot) slot;
            if (!pe$fluidCellKind(content.kind())) continue;
            if (!pe$inside(mx, my, slot.xDisplayPosition, slot.yDisplayPosition, 16, 16)) continue;
            final FluidStack stack = container.pe$fluidCell(content.local());
            final java.util.List<String> lines = new java.util.ArrayList<String>();
            lines.add(
                stack == null || stack.getFluid() == null ? label("pe.gt.fluid_cell.empty", "Empty")
                    : stack.getFluid()
                        .getLocalizedName(stack));
            lines.add(label("pe.gt.fluid_cell.amount", "Stored: %1$s L",
                String.format("%,d", container.pe$fluidCellAmount(content.local()))));
            lines.add(
                label(
                    "pe.gt.fluid_cell.capacity",
                    "Capacity: %1$s L",
                    String.format("%,d", container.pe$fluidCellCapacity())));
            lines.add(
                label(
                    "pe.gt.fluid_cell.fill_hint",
                    "Hold a fluid container and %1$s to fill or empty this slot",
                    "\u00A7a" + label("pe.gt.fluid_cell.lmb", "<Left click>") + "\u00A7r"));
            lines.add(
                label(
                    "pe.gt.fluid_cell.one_hint",
                    "%1$s handles one item per click",
                    "\u00A7a" + label("pe.gt.fluid_cell.rmb", "<Right click>") + "\u00A7r"));
            drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
            return;
        }
    }

    /**
     * The pages that walk a list: the pattern list, the stocking buffer, role 41's patterns, role 51's machines and the two
     * port pages of roles 45 and 47/48. Role 51's page does not walk a {@value PEGTHatchPatternContainer#PATTERN_PAGE}
     * window any more - one page is one machine plus that machine's own pattern area - but it is still a page with an
     * arrow on each side of it ({@code pageCount()} is the block's machine count), so its arrows are the same two.
     */
    private static boolean pe$pagedKind(int kind) {
        return kind == PEGTHatchPatternContainer.KIND_PATTERNS || kind == PEGTHatchPatternContainer.KIND_STOCKING
            || kind == PEGTHatchPatternContainer.KIND_BLOOD_PATTERN
            || kind == PEGTHatchPatternContainer.KIND_VIOLENT_MOON
            // 角色 45 的两页就是两个端口：箭头在这两者之间走，和上面两条样板列表同一个机制。
            || kind == PEGTHatchPatternContainer.KIND_ENDOFLAME_FUEL
            || kind == PEGTHatchPatternContainer.KIND_ENDOFLAME_CELL
            // 角色 47/48 的页是一个整 3x9 区那么大：天界档两个区就是两页（红物质档 pageCount 为 1，箭头自身为灰）。
            || kind == PEGTHatchPatternContainer.KIND_ALCHEMY_PATTERNS
            // 两个神秘时代核心同理：一区一页，多区档的箭头才亮（单区档 pageCount 为 1，箭头自身为灰）。
            || kind == PEGTHatchPatternContainer.KIND_ARCANE_PAGE
            || kind == PEGTHatchPatternContainer.KIND_CRUCIBLE_PAGE
            // 角色 54 的 5 页同理：pageCount 为 5，箭头在这 5 个样板窗口之间走。
            || kind == PEGTHatchPatternContainer.KIND_INFUSION_PAGE;
    }

    private void pe$updateButtons() {
        final int kind = container.kind();
        final boolean locked = container.maintenanceLocked();
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            switch (button.id) {
                case BUTTON_STOCK_AUTO:
                    button.displayString = pe$autoLabel();
                    break;
                case BUTTON_PREV:
                    button.enabled = pe$pagedKind(kind) && container.page() > 0;
                    break;
                case BUTTON_NEXT:
                    button.enabled = pe$pagedKind(kind) && container.page() < container.pageCount() - 1;
                    break;
                case BUTTON_SHARED:
                    button.enabled = kind != PEGTHatchPatternContainer.KIND_SHARED;
                    break;
                case BUTTON_BACK:
                    // Always live: it leaves the container for the role panel, which every page of it can reach.
                    button.enabled = true;
                    break;
                case BUTTON_LOCK_TOGGLE:
                    button.enabled = container.maintenanceLockEditable();
                    button.displayString = locked ? label("pe.gt.maintenance.gui.lock_on", "ON")
                        : label("pe.gt.maintenance.gui.lock_off", "OFF");
                    break;
                default:
                    break;
            }
        }
        // 角色 55 的十一行：选中值与五个位都是从进度条回来的，所以每拍都要重刷一遍。
        pe$updateNodeButtons();
        // 角色 57/58 的五十五个：页签、选择值、蜂型与 D14 的结果候选都来自服务端推来的那一份快照，同样每拍重刷。
        pe$updateBeeButtons();
    }

    /** The page state is server owned, so the window follows it instead of the other way round. */
    @Override
    public void updateScreen() {
        super.updateScreen();
        if (container.layoutKey() != layoutKey) {
            searched = false;
            initGui();
        } else {
            pe$updateButtons();
        }
        // A field that is not being typed in always shows what the block holds, so a rejected or clamped request corrects
        // itself without a word from the server beyond the push it already sent.
        pe$syncStockFields();
        pe$syncMaintenanceFields();
        if (search != null && container.pe$oreFilterSupported() && !search.isFocused())
            search.setText(container.pe$fluidSummary().filter);
    }

    private String pe$autoLabel() {
        return label("pe.gt.stocking.gui.auto", "Auto markers") + ": "
            + (container.pe$fluidSummary().automatic ? "ON" : "OFF");
    }

    /** Every page move is one message; the container's own state is what comes back, never a local guess. */
    private void pe$request(byte op, int value, String text) {
        PEGTHatchNetwork.requestPage(container, op, value, text);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        searched = false;
        // 角色 57/58 的五十五个键：一次点击一个请求，页上自己一格都不算（见 pe$beePressed）。
        if (pe$beePressed(button)) return;
        // 角色 55 的两行：类别那一行只<b>选中</b>（节点一个字节都没动），应用是单独那一个按钮；开关那一行按一下发一个。
        final int nodeType = button.id - BUTTON_NODE_TYPE_BASE;
        if (nodeType >= 0 && nodeType < BUTTON_NODE_TYPE_COUNT) {
            pe$request(PEGTHatchNetwork.PE_NODE_TYPE_SELECT, nodeType, "");
            return;
        }
        final int nodeSwitch = button.id - BUTTON_NODE_SWITCH_BASE;
        if (nodeSwitch >= 0 && nodeSwitch < BUTTON_NODE_TOGGLE_COUNT) {
            pe$request(NODE_SWITCH_OPS[nodeSwitch], container.pe$nodeBit(NODE_BITS[nodeSwitch]) ? 0 : 1, "");
            return;
        }
        // 视界半径那一对:各发一个 op,服务端步进 1 并夹 0..32;页面本地一个数都不算。
        if (button.id == BUTTON_NODE_RADIUS_DOWN) {
            pe$request(PEGTHatchNetwork.PE_NODE_RADIUS_DOWN, 0, "");
            return;
        }
        if (button.id == BUTTON_NODE_RADIUS_UP) {
            pe$request(PEGTHatchNetwork.PE_NODE_RADIUS_UP, 0, "");
            return;
        }
        switch (button.id) {
            case BUTTON_STOCK_AUTO:
                pe$request(PEGTHatchNetwork.PE_STOCK_AUTO, 0, "");
                break;
            case BUTTON_PREV:
                pe$request(PEGTHatchNetwork.PE_PAGE_PREV, 0, "");
                break;
            case BUTTON_NEXT:
                pe$request(PEGTHatchNetwork.PE_PAGE_NEXT, 0, "");
                break;
            case BUTTON_SHARED:
                pe$request(PEGTHatchNetwork.PE_PAGE_SHARED, 0, "");
                break;
            case BUTTON_BACK:
                // Not a page turn: the server closes this window and opens the role panel (see PageHandler).
                pe$request(PEGTHatchNetwork.PE_PAGE_OVERVIEW, 0, "");
                break;
            case BUTTON_LOCK_TOGGLE:
                pe$request(PEGTHatchNetwork.PE_PARAM_LOCK_ONOFF, container.maintenanceLocked() ? 0 : 1, "");
                break;
            case BUTTON_NODE_APPLY:
                // 第二段：把选中的那一种交给端口。值不带——服务端读它自己记下的选中值。
                pe$request(PEGTHatchNetwork.PE_NODE_TYPE_APPLY, 0, "");
                break;
            default:
                break;
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            // A typed setting is abandoned before the screen is: Escape in a focused field drops what was typed and shows the
            // block's number again, and only the next Escape closes the window.
            for (GuiTextField field : pe$textFields()) {
                if (field == null || !field.isFocused()) continue;
                field.setFocused(false);
                pe$syncStockFields();
                pe$syncMaintenanceFields();
                return;
            }
        }
        if (key == Keyboard.KEY_ESCAPE) {
            // A sub page of the pattern window goes back to the pattern list; only the list itself closes the window.
            // The other three windows have nothing to go back to inside themselves, so ESC closes them like any screen.
            if (container.family() == PEGTHatchPatternContainer.FAMILY_PATTERN
                && container.kind() != PEGTHatchPatternContainer.KIND_PATTERNS) {
                searched = false;
                pe$request(PEGTHatchNetwork.PE_PAGE_PATTERNS, 0, "");
                return;
            }
            super.keyTyped(typed, key);
            return;
        }
        if (search != null && search.isFocused()) {
            if (key == Keyboard.KEY_RETURN) {
                searched = true;
                pe$request(container.pe$oreFilterSupported() ? PEGTHatchNetwork.PE_STOCK_ORE_FILTER
                    : PEGTHatchNetwork.PE_PAGE_SEARCH, 0, search.getText());
                search.setFocused(false);
            } else {
                search.textboxKeyTyped(typed, key);
            }
            return;
        }
        // Role 3's three fields: Enter submits the one being typed in, anything else is the field's own text handling.
        final GuiTextField[] fields = pe$stockFields();
        for (int row = 0; row < fields.length; row++) {
            if (!fields[row].isFocused()) continue;
            if (key == Keyboard.KEY_RETURN) pe$submitStock(row);
            else fields[row].textboxKeyTyped(typed, key);
            return;
        }
        // Role 8's two rows answer the same key: Enter submits, anything else is the field's own text handling.
        final GuiTextField[] maintenance = pe$maintenanceFields();
        for (int index = 0; index < maintenance.length; index++) {
            if (maintenance[index] == null || !maintenance[index].isFocused()) continue;
            if (key == Keyboard.KEY_RETURN) pe$submitMaintenance(index);
            else maintenance[index].textboxKeyTyped(typed, key);
            return;
        }
        super.keyTyped(typed, key);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        // NEI dispatches panel drags inside GuiContainer.mouseClicked. Do not swallow a fluid drop as a cursor edit.
        if (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING && PeNeiGhostDishHook.pe$dragActive()) {
            super.mouseClicked(mouseX, mouseY, button);
            return;
        }
        // Roles 61/62's ghost dish slots are not handled here on purpose: the container's slotClick swallows the click at
        // the entry and applies the gesture table (PEGTHatchPatternContainer#pe$bioVatClick), which is the shape role 3's
        // ghost page has had all along. The one thing this screen still owns is the NEI drop, which never passes through a
        // slot click at all (pe$handleNeiDrop below).
        // The field's own hit box is the layout's, not the widget's: the same rule the tablet window uses
        // (GUIArcaneTransmutation:124) and the one the field itself tests against (GuiTextField.mouseClicked:446-457).
        if (search != null && pe$inside(
            mouseX,
            mouseY,
            guiLeft + container.gridX(),
            guiTop + container.searchTop(),
            SEARCH_WIDTH,
            SEARCH_HEIGHT)) {
            search.mouseClicked(mouseX, mouseY, button);
            search.setFocused(true);
            return;
        }
        if (search != null) {
            if (container.pe$oreFilterSupported() && search.isFocused())
                pe$request(PEGTHatchNetwork.PE_STOCK_ORE_FILTER, 0, search.getText());
            search.setFocused(false);
        }
        // The three typed fields of role 3's page: a click inside focuses that one, a click anywhere else submits what was
        // typed there (so a value is never lost because the player clicked the next field instead of pressing Enter).
        final int stockRow = pe$stockFieldAt(mouseX, mouseY);
        final int maintenanceRow = pe$maintenanceFieldAt(mouseX, mouseY);
        final GuiTextField[] fields = pe$stockFields();
        for (int row = 0; row < fields.length; row++) {
            if (row == stockRow) continue;
            if (fields[row].isFocused()) pe$submitStock(row);
        }
        // Role 8's two rows follow the same rule: a click that lands anywhere else must not swallow what was typed in
        // them.
        final GuiTextField[] maintenance = pe$maintenanceFields();
        for (int index = 0; index < maintenance.length; index++) {
            if (index == maintenanceRow || maintenance[index] == null) continue;
            if (maintenance[index].isFocused()) pe$submitMaintenance(index);
        }
        if (stockRow >= 0) {
            for (int row = 0; row < fields.length; row++) {
                fields[row].setFocused(row == stockRow);
                if (row == stockRow) fields[row].mouseClicked(mouseX, mouseY, button);
            }
            return;
        }
        if (maintenanceRow >= 0) {
            for (int index = 0; index < maintenance.length; index++) {
                if (maintenance[index] == null) continue;
                maintenance[index].setFocused(index == maintenanceRow);
                if (index == maintenanceRow) maintenance[index].mouseClicked(mouseX, mouseY, button);
            }
            return;
        }
        if (button == 1 && container.kind() == PEGTHatchPatternContainer.KIND_PATTERNS) {
            final Slot slot = pe$slotAt(mouseX, mouseY);
            if (slot instanceof PEGTHatchPatternContainer.ContentSlot) {
                final PEGTHatchPatternContainer.ContentSlot content = (PEGTHatchPatternContainer.ContentSlot) slot;
                // Only a pattern slot of the list: the nine NC slots of that page keep vanilla right click behaviour.
                if (content.pe$isActive() && content.kind() == PEGTHatchPatternContainer.KIND_PATTERNS) {
                    searched = false;
                    pe$request(PEGTHatchNetwork.PE_PAGE_PER, content.pe$absolute(), "");
                    return;
                }
            }
        }
        if (button == 0 || button == 1) {
            if (pe$inputCircuitAt(mouseX, mouseY)) {
                pe$request(PEGTHatchNetwork.PE_INPUT_CIRCUIT_STEP, isShiftKeyDown() ? 0 : button == 0 ? 1 : -1, "");
                return;
            }
            final int local = pe$stockingCellAt(true, mouseX, mouseY);
            if (local >= 0) {
                pe$request(PEGTHatchNetwork.PE_STOCK_FLUID_CLICK, local,
                    isShiftKeyDown() && button == 1 ? "group"
                        : isShiftKeyDown() || button == 1 ? "clear" : "set");
                return;
            }
        }
        // D8 / D14 的右键：六态选择器往上一态走，结果选择器往上一项走。右键在这里接住、并且只接住那两类格子——样板格那一段
        // 也是在 super 之前接的，于是这一页对右键的处理只有这一处，不必猜 super 之内还有谁在管。
        if (button == 1 && container.pe$beeReserved()) {
            final GuiButton crossButton = pe$beeCrossAt(mouseX, mouseY);
            if (crossButton != null) {
                pe$beeCross(true);
                return;
            }
            final GuiButton cycleButton = pe$beeCycleAt(mouseX, mouseY);
            if (cycleButton != null) {
                pe$beeCycle(cycleButton, true);
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void handleMouseClick(Slot slot, int slotId, int button, int mode) {
        if (slot instanceof PEGTHatchPatternContainer.ContentSlot content
            && content.kind() == PEGTHatchPatternContainer.KIND_STOCKING) {
            if (content.pe$isActive() && (mode == 0 || mode == 1) && (button == 0 || button == 1)) {
                pe$request(PEGTHatchNetwork.PE_STOCK_ITEM_CLICK, (content.local() << 2) | (mode << 1) | button, "");
            }
            return;
        }
        super.handleMouseClick(slot, slotId, button, mode);
    }

    private int pe$stockingCellAt(boolean fluid, int mouseX, int mouseY) {
        if (!container.pe$fluidAreaShown()) return -1;
        for (int local = 0; local < container.stockingFluidCount(); local++) {
            final int top = fluid ? container.stockingFluidY(local) : container.stockingSlotY(local);
            if (pe$inside(mouseX, mouseY, guiLeft + container.stockingFluidX(local), guiTop + top, 16, 16)) return local;
        }
        return -1;
    }

    private int pe$inputCircuitX() {
        return container.gridX() + (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING ? 82 : 0);
    }

    private int pe$inputCircuitY() {
        return container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING ? container.gridTop() + 24 : 22;
    }

    private static final int INPUT_CIRCUIT_WIDTH = 84;
    private static final int INPUT_CIRCUIT_HEIGHT = 16;

    private boolean pe$inputCircuitAt(int x, int y) {
        return container.pe$inputCircuitShown() && pe$inside(x, y, guiLeft + pe$inputCircuitX(),
            guiTop + pe$inputCircuitY(), INPUT_CIRCUIT_WIDTH, INPUT_CIRCUIT_HEIGHT);
    }

    private void pe$drawInputCircuit() {
        if (!container.pe$inputCircuitShown()) return;
        final int x = pe$inputCircuitX();
        final int y = pe$inputCircuitY();
        final int current = container.pe$inputCircuit();
        final String value = current < 0 ? label("pe.gt.hatch.gui.input_circuit_unset", "Unset")
            : Integer.toString(current);
        final String caption = label("pe.gt.hatch.gui.input_circuit_value", "Circuit: %s", value);
        pe$drawWell(x, y);
        if (current >= 0) {
            final ItemStack circuit = gregtech.api.util.GTUtility.getIntegratedCircuit(current);
            if (circuit != null) {
                itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), circuit, x, y);
                org.lwjgl.opengl.GL11.glColor4f(1F, 1F, 1F, 1F);
            }
        }
        fontRendererObj.drawString(pe$fit(caption, INPUT_CIRCUIT_WIDTH - 20), x + 20, y + 4, COLOR_TEXT);
    }

    private static boolean pe$inside(int mouseX, int mouseY, int left, int top, int width, int height) {
        return mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
    }

    /** The slot under the cursor; parked slots sit far off the window and can never be hit. */
    private Slot pe$slotAt(int mouseX, int mouseY) {
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            if (pe$inside(mouseX, mouseY, guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition, 16, 16)) {
                return slot;
            }
        }
        return null;
    }

    /**
     * 一个格子背后的井，<b>所有格子共用这一个足迹</b>：{@value #WELL_SIDE}x{@value #WELL_SIDE}，描边四周各外扩
     * {@value #WELL_BORDER}px，里面正好 16x16，左上角对齐格子的 {@code xDisplayPosition/yDisplayPosition}。
     *
     * <p>两个神秘时代核心的头部槽走的就是这里，窗口里没有第二份背景绘制：头部槽与它下面那 27 格样板格同尺寸、同左
     * 边缘，"头部槽比样板格宽 1px / 物品看着偏左"因此只可能来自物品自身的渲染足迹（原版 {@code ItemRenderer} 画 3D
     * 方块物品时自带的那点内缩），不来自井。</p>
     */
    private void pe$drawWell(int x, int y) {
        drawRect(x - WELL_BORDER, y - WELL_BORDER, x - WELL_BORDER + WELL_SIDE, y - WELL_BORDER + WELL_SIDE,
            COLOR_WELL_EDGE);
        drawRect(x, y, x + WELL_SIDE - 2 * WELL_BORDER, y + WELL_SIDE - 2 * WELL_BORDER, COLOR_WELL);
    }

    /**
     * The panel and the slot wells.
     *
     * <p><b>Absolute coordinates.</b> {@code GuiContainer.drawScreen} calls this layer <i>before</i> it translates by
     * (guiLeft, guiTop): {@link #drawGuiContainerForegroundLayer} and the vanilla slot pass are the translated ones,
     * this one is not (the same reason vanilla's own background reads {@code (width - xSize) / 2}, and
     * {@code integration/ae2/PagedGui:38-42} adds guiLeft/guiTop to the slot it draws here). Window local numbers in
     * this method paint at the top left corner of the screen instead of inside the window.</p>
     */
    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        pe$logBackgroundEnter();
        pe$logBackgroundOnce();
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_PANEL);
        drawRect(
            guiLeft + container.gridX(),
            guiTop + container.gridTop() - 3,
            guiLeft + xSize - EDGE,
            guiTop + container.gridTop() - 2,
            COLOR_RULE);
        // Role 51's page is one machine and that machine's 27 patterns: the rule under the machine slot is the line
        // between the two regions, drawn before the wells so it never covers one (the header rule above uses the same
        // colour). Without it the lone machine slot reads as the first well of a 28 slot grid.
        if (container.kind() == PEGTHatchPatternContainer.KIND_VIOLENT_MOON) {
            final int split = guiTop + container.pe$violentMoonPatternTop() - 3;
            drawRect(
                guiLeft + container.gridX(),
                split,
                guiLeft + container.pe$violentMoonPatternRight(),
                split + 1,
                COLOR_RULE);
        }
        // The two aura chambers draw in the same two regions: the header row (two wells for the arcane core, one for the
        // crucible) and the area's 3x9 grid under it. Same rule, same colour, and it is drawn before the wells so it never
        // covers one.
        if (container.kind() == PEGTHatchPatternContainer.KIND_ARCANE_PAGE
            || container.kind() == PEGTHatchPatternContainer.KIND_CRUCIBLE_PAGE) {
            final int split = guiTop + container.pe$chamberPatternTop() - 3;
            drawRect(
                guiLeft + container.gridX(),
                split,
                guiLeft + container.pe$chamberPatternRight(),
                split + 1,
                COLOR_RULE);
        }
        // 角色 54 那一页也是两块：结构区（矩阵 + 两个吸收槽 / 四块石 / 四块砖）压在上面三行，27 格样板区在下面三行。
        // 同一条缝、同一个颜色，画在井之前，所以永远不会盖住一格；没有这条线，第 3 行那 9 个井会读成"结构区的第 4 行"。
        if (container.kind() == PEGTHatchPatternContainer.KIND_INFUSION_PAGE) {
            final int split = guiTop + container.pe$infusionPatternTop() - 3;
            drawRect(
                guiLeft + container.gridX(),
                split,
                guiLeft + container.pe$infusionPatternRight(),
                split + 1,
                COLOR_RULE);
        }
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            pe$drawWell(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
        // The fluid block of the stocking page: an edge and a dark inside, the same two rects the slot wells use, so the
        // block reads as part of the window without a texture (this page adds no PNG).
        if (container.pe$fluidAreaShown()) {
            final int left = guiLeft + container.gridX();
            final int right = guiLeft + xSize - EDGE;
            final int top = guiTop + container.fluidTop();
            final int bottom = guiTop + container.fluidBottom();
            drawRect(left, top, right, bottom, COLOR_WELL_EDGE);
            drawRect(left + 1, top + 1, right - 1, bottom - 1, COLOR_PANEL);
        }
        pe$logBackgroundDrawn();
    }

    /**
     * The one line {@code patternDebug} leaves behind, so a report can say whether this layer ran and how many of the
     * 162 slots the container actually laid out on <i>this</i> side: parked slots sit at -2000 and are skipped above.
     */
    private void pe$logBackgroundOnce() {
        if (bgLogged || !GTHatchConfig.patternDebug()) return;
        bgLogged = true;
        int live = 0;
        for (Object object : container.inventorySlots) {
            if (((Slot) object).xDisplayPosition >= 0) live++;
        }
        PELogger.logInfo(
            "[PEPattern] bg xSize=" + xSize
                + " ySize="
                + ySize
                + " guiLeft="
                + guiLeft
                + " guiTop="
                + guiTop
                + " slots="
                + container.inventorySlots.size()
                + " live="
                + live
                + " kind="
                + container.kind()
                + " page="
                + container.page()
                + " patterns="
                + container.patternCount()
                + " sameList="
                + (container.inventorySlots == inventorySlots));
    }

    /**
     * The unconditional half of the pair: this layer was called at all. A report that shows this line and no
     * {@code bg drawn} line pins the loss inside the layer; a report with neither line means the layer never ran, which
     * is a {@code GuiContainer.drawScreen} question and not a coordinate one.
     */
    private void pe$logBackgroundEnter() {
        if (bgEnterLogged || !GTHatchConfig.patternDebug()) return;
        bgEnterLogged = true;
        PELogger.logInfo(
            "[PEPattern] bg enter xSize=" + xSize + " ySize=" + ySize + " guiLeft=" + guiLeft + " guiTop=" + guiTop);
    }

    /** The other half: every draw above returned. Its absence is what makes {@link #pe$logBackgroundEnter} readable. */
    private void pe$logBackgroundDrawn() {
        if (bgDrawnLogged || !GTHatchConfig.patternDebug()) return;
        bgDrawnLogged = true;
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEPattern] bg drawn");
    }

    /**
     * <b>Roles 61/62's one status line</b>, on the header strip the stocking page uses for its hint (y = 27): the 18px grid
     * starts at 44, so one line fits above it and two would not.
     *
     * <p>What it prints is the row's whole state: for role 61 the specimen's name and the sv it stands for (or "not
     * radioactive" for an item the table does not know, which is the state the slot accepts but does nothing with), and for
     * role 62 how many of the four ghost slots hold a <b>dish</b>, with the reason spelled out when the row cannot enable -
     * either no dish at all or a record the dish gate would refuse.</p>
     */
    private void pe$drawBioVatLines() {
        final PeBioVatPort port = container.pe$bioVatPort();
        final HatchRole role = container.pe$bioVatRole();
        String text;
        int color;
        if (role == HatchRole.BIOSPHERE_RED) {
            final ItemStack specimen = port == null ? null : port.getStackInSlot(PeBioVatPort.PE_RAD_SLOT);
            final int sievert = PeBioVatSievert.pe$sievertOf(specimen);
            if (specimen == null) {
                text = label("pe.gt.hatch.gui.biosphere_red_slot_empty", "Empty");
                color = COLOR_DIM;
            } else if (sievert > 0) {
                text = specimen.getDisplayName() + "  " + sievert + " Sv";
                color = COLOR_GOOD;
            } else {
                text = label("pe.gt.hatch.gui.biosphere_red_not_radioactive", "Not radioactive");
                color = COLOR_BAD;
            }
        } else {
            int dishes = 0;
            boolean invalid = false;
            for (int i = 0; i < PeBioVatSlots.PE_DISH_SLOTS; i++) {
                final ItemStack dish = port == null ? null
                    : port.getStackInSlot(PeBioVatSlots.dishStart(role) + i);
                if (dish == null) continue;
                if (PeBioVatDish.pe$isPetriDish(dish)) dishes++;
                else invalid = true;
            }
            text = label("pe.gt.hatch.gui.heaven_plan_pan_count", "Dishes") + " " + dishes + " / "
                + PeBioVatPort.PE_DISH_SLOTS;
            if (invalid) {
                text = text + "  " + label("pe.gt.hatch.gui.heaven_plan_pan_needs_dish", "Needs a Petri dish");
                color = COLOR_BAD;
            } else if (dishes <= 0) {
                text = text + "  " + label("pe.gt.hatch.gui.heaven_plan_pan_missing", "Needs at least one dish");
                color = COLOR_BAD;
            } else {
                color = COLOR_GOOD;
            }
        }
        fontRendererObj.drawString(text, container.gridX(), 27, color);
    }

    /**
     * <b>The one place roles 61/62's slot rectangles are computed.</b> Answers the page's content slot under the cursor
     * (0 = the radioactive specimen, 1..4 = the ghost dishes) or {@code -1}.
     *
     * <p>It reads {@code Slot.xDisplayPosition/yDisplayPosition} - the numbers the container's own slot pass draws the
     * frames from - so the frame, this click test and the NEI drop
     * ({@link #pe$handleNeiDrop(ItemStack, int, int)}) are the same rectangle by construction. The arguments are
     * <b>screen</b> coordinates, which is what {@code mouseClicked} and NEI's dispatch both hand over, so the translation by
     * {@code guiLeft/guiTop} happens here and nowhere else.</p>
     */
    int pe$bioVatSlotAt(int mouseX, int mouseY) {
        if (container.family() != PEGTHatchPatternContainer.FAMILY_BIOVAT) return -1;
        final int relX = mouseX - guiLeft;
        final int relY = mouseY - guiTop;
        for (int i = 0; i < container.contentSlots() && i < container.inventorySlots.size(); i++) {
            final Slot slot = (Slot) container.inventorySlots.get(i);
            if (relX >= slot.xDisplayPosition - 1 && relX < slot.xDisplayPosition + 17
                && relY >= slot.yDisplayPosition - 1
                && relY < slot.yDisplayPosition + 17) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Accept NEI drags only on stocking markers or ghost culture dishes.
     * Called from {@link PeNeiGhostDishBridge} with NEI's own screen coordinates.
     *
     * <p>On a BioVat page only slots {@value PeBioVatPort#PE_DISH_START}..4 accept a drop. Role 61 never does.
     * NEI drags a phantom copy, and recording one into a slot the block really owns would be conjuring an item - that slot
     * is filled from the player's inventory by a normal click instead. The stack is only read; the block stores a copy of
     * size one after its own gate ({@code MTEHatchProjectEBase#pe$recordCultureDish}), so a drop consumes nothing from
     * NEI's phantom and nothing from the player.</p>
     */
    boolean pe$handleNeiDrop(ItemStack draggedStack, int mouseX, int mouseY) {
        if (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING) {
            // PanelWidget also offers ordinary cursor stacks to handlers. Keep normal item and group clicks local.
            if (!PeNeiGhostDishHook.pe$dragActive()) return false;
            final ItemStack sample = PeStockingDropMessage.copySample(draggedStack);
            if (sample == null) return false;
            final int fluid = pe$stockingCellAt(true, mouseX, mouseY);
            if (fluid >= 0) {
                if (PeWirelessFilter.pe$fluidForMarker(sample) == null) return false;
                return PeStockingDropMessage.send(container, true, fluid, sample);
            }
            final int item = pe$stockingCellAt(false, mouseX, mouseY);
            return item >= 0 && PeStockingDropMessage.send(container, false, item, sample);
        }
        final int slot = pe$bioVatSlotAt(mouseX, mouseY);
        // Only the four ghost dish slots accept a drop, and only on the row that has them: the range is the row's, from
        // PeBioVatSlots, so the red matter page (which has no dish slot at all) answers false for every position.
        final int dish = slot < 0 ? -1 : PeBioVatSlots.dishIndex(container.pe$bioVatRole(), slot);
        if (dish < 0) return false;
        if (draggedStack == null || draggedStack.stackSize <= 0 || !PeBioVatDish.pe$isPetriDish(draggedStack)) {
            return false;
        }
        PeNeiGhostDishMessage.pe$send(container.x(), container.y(), container.z(), dish, draggedStack);
        return true;
    }

    /**
     * The page's header: its title, the range label, the family specific status strip, then every block the container
     * reserved for this family.
     */
    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        // Page code, the player inventory column header and the search outcome, all on the same header line.
        // 页标签的 x 问容器：背包在格区右侧时它压在背包左边缘（与之前逐像素相同），背包挪到格区下方时右对齐——
        // 那两页的左边缘已经属于格区了（见 PEGTHatchPatternContainer#pe$pageLabelX）。
        final String pageLabel = pe$pageLabel();
        final int labelX = container.pe$pageLabelX(fontRendererObj.getStringWidth(pageLabel));
        final int titleWidth = pageLabel.isEmpty() ? xSize - container.gridX() * 2 : labelX - container.gridX() - 4;
        fontRendererObj.drawString(pe$fit(pe$title(), titleWidth), container.gridX(), 6, COLOR_TEXT);
        fontRendererObj.drawString(pageLabel, labelX, 6, COLOR_TEXT);
        pe$drawInputCircuit();
        // The shared circuit cell of the pattern bus sits to the right of the 9x9 catalogue; without a caption it reads as
        // a stray slot. Drawn under the cell, in the free strip the grid leaves there (the catalogue is 9 columns wide).
        if (container.pe$sharedCircuitShown()) {
            // A short name beside the cell (right-aligned into the free strip left of it, so it cannot run under the
            // inventory) and the full rule one line under the player inventory, where the page is wide enough for it. The
            // rule is not truncated: a caption the player cannot read is the same as no caption.
            final String shortName = label("pe.gt.pattern.gui.shared_circuit_short", "Circuit");
            fontRendererObj.drawString(
                shortName,
                container.pe$sharedCircuitX() - 4 - fontRendererObj.getStringWidth(shortName),
                container.pe$sharedCircuitY() + 4,
                container.pe$sharedCircuitFilledWrongly() ? COLOR_BAD : COLOR_DIM);
            fontRendererObj.drawString(
                label("pe.gt.pattern.gui.shared_circuit", "Shared circuit (circuit only)"),
                container.invX(),
                container.pe$sharedCircuitNoteY(),
                container.pe$sharedCircuitFilledWrongly() ? COLOR_BAD : COLOR_DIM);
        }
        if (container.family() == PEGTHatchPatternContainer.FAMILY_PATTERN) {
            fontRendererObj.drawString(pe$hitLabel(), container.invX(), 27,
                container.matchIndex() >= 0 ? COLOR_GOOD : COLOR_BAD);
        } else if (container.family() == PEGTHatchPatternContainer.FAMILY_STOCKING
            && !container.pe$oreFilterSupported()) {
            // The header strip of this page has no search field, so the line under the title is free: it names the three
            // gestures of a ghost slot. They are the whole interaction this page has, and none of them is discoverable by
            // hovering - a marker has no tooltip that could explain itself.
            fontRendererObj.drawString(
                label(
                    "pe.gt.stocking.gui.code_hint",
                    "Click: declare | Shift+click marker: clear | Shift+right: group"),
                container.gridX(),
                27,
                COLOR_DIM);
        } else if (container.family() == PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS) {
            pe$drawInfusionLines();
        } else if (container.family() == PEGTHatchPatternContainer.FAMILY_BIOVAT) {
            pe$drawBioVatLines();
        }
        if (container.family() == PEGTHatchPatternContainer.FAMILY_MAINTENANCE) pe$drawMaintenance();
        if (container.pe$codesShown()) pe$drawCodes();
        if (container.pe$fluidAreaShown()) pe$drawFluidBlock();
        // 角色 65/66 的流体格：井已经在背景层那一圈画过了（它们也是 ContentSlot），这里只画流体本身与量。
        if (container.pe$fluidCellCount() > 0) pe$drawFluidCells();
        if (container.pe$stockParamsReserved()) pe$drawStockLabels();
        // 角色 55 的两行文字（置灰的原因 + 这一页怎么用）与角色 56 的六行源质。
        if (container.pe$nodeBlockReserved()) pe$drawNodeBlock();
        if (container.pe$beeReserved()) pe$drawBeeBand();
        if (container.pe$aspectBlockReserved()) pe$drawAspectBlock();
    }

    /**
     * 角色 54 那三格的两句说明，加上两个<b>服务端权威</b>计数。结构区没有 tooltip 能解释自己：矩阵、基座井、
     * 稳定物井在第一行并排，两个井外观完全一样，所以“第几格是什么”只能写在页上；吸不下的余量留在槽里可以取回，
     * 是第二句。两个计数画在第一行三格右侧的空白处（格区到 {@code gridX + 3 * WELL_SIDE}，背包列从
     * {@code invX()} 起），数字来自 {@link PEGTHatchPatternContainer#pe$infusionPedestals()} —— 也就是服务端
     * 推来的那两条进度条，这一侧自己的端口副本永远是 0。
     */
    private void pe$drawInfusionLines() {
        final int left = container.gridX();
        final int width = xSize - 2 * EDGE;
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(
                label(
                    "pe.gt.hatch.gui.infusion_order",
                    "Slot 1 runic matrix | slot 2 pedestals | slot 3 stabilisers"),
                width),
            left,
            27,
            COLOR_DIM);
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(
                label(
                    "pe.gt.hatch.gui.infusion_takeback",
                    "Each tick absorbs what fits; the rest stays in the well to take back"),
                width),
            left,
            36,
            COLOR_DIM);
        final int countersLeft = left + 3 * WELL_SIDE + 4;
        final int countersWidth = Math.max(0, container.invX() - countersLeft - 2);
        pe$drawInfusionCounter(
            label("pe.gt.hatch.gui.infusion_pedestals", "Pedestals") + " " + container.pe$infusionPedestals() + "/"
                + PeInfusionMatrixCore.PEDESTALS_MAX,
            countersLeft,
            container.gridTop() + 1,
            countersWidth);
        pe$drawInfusionCounter(
            label("pe.gt.hatch.gui.infusion_stabilisers", "Stabilisers") + " " + container.pe$infusionStabilisers()
                + "/"
                + PeInfusionMatrixCore.STABILISERS_MAX,
            countersLeft,
            container.gridTop() + 10,
            countersWidth);
    }

    /** One of role 54's two counters, trimmed to the space between the third structure slot and the player column. */
    private void pe$drawInfusionCounter(String text, int x, int y, int width) {
        fontRendererObj.drawString(fontRendererObj.trimStringToWidth(text, width), x, y, COLOR_TEXT);
    }

    /**
     * <b>角色 55 控制带上的两行字</b>：先用红色写出<b>置灰的原因</b>（哪一个开关为什么按不下去），再用暗色写这一页
     * 怎么用。原因用的是与服务端拒绝时<b>同一条规则</b>（{@link #pe$nodeSwitchEnabled}），所以灰着的按钮一定有一个
     * 写出来的理由，不会只是“坏了”。两行都放在容器保留的那一行里，页高变了跟着走。
     */
    private void pe$drawNodeBlock() {
        int line = 0;
        for (int index = 0; index < BUTTON_NODE_TOGGLE_COUNT && line < 2; index++) {
            if (container.pe$nodeBit(NODE_BITS[index]) || pe$nodeSwitchEnabled(index)) continue;
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(pe$nodeReason(index), xSize - 2 * EDGE),
                container.gridX(),
                container.nodeReasonTop(line),
                COLOR_BAD);
            line++;
        }
        // 半径那一行灰着时也要有一句原因:同一套机制,只是它没有"开/关"可言,所以单独一问。
        if (line < 2 && !container.pe$nodeRadiusUsable()) {
            fontRendererObj.drawString(
                fontRendererObj.trimStringToWidth(pe$nodeReason(4), xSize - 2 * EDGE),
                container.gridX(),
                container.nodeReasonTop(line),
                COLOR_BAD);
            line++;
        }
        // 两个 - / + 之间的当前值。16 是神秘时代原生,用暗色;别的值是亮的,一眼看出这一格被改过。
        final int radius = container.pe$nodeRadius();
        final String radiusText = Integer.toString(radius);
        fontRendererObj.drawString(radiusText,
            nodeRadiusCellX + (nodeRadiusCellWidth - fontRendererObj.getStringWidth(radiusText)) / 2,
            nodeRadiusTop + (NODE_BUTTON_HEIGHT - 8) / 2,
            container.pe$nodeRadiusUsable() && radius != PeNodeAnchorCore.PE_RADIUS_NATIVE ? COLOR_GOOD : COLOR_DIM);
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(
                label(
                    "pe.gt.hatch.gui.node_hint",
                    "Pick a type, then Apply - a real switch cuts every cap to 4/5; slot 0 is destroyed for its essentia"),
                xSize - 2 * EDGE),
            container.gridX(),
            container.nodeHintTop(),
            COLOR_DIM);
    }

    /**
     * <b>角色 56 的六行源质</b>：一行两种原初源质，写的是“一次结算要多少 / 节点上还有多少”——左边那个数就是
     * {@code PeHeavenlyResearchTable#PE_PRIMAL_COST}，右边那个数是节点自己的存量（服务端每秒推来的六条进度条）。
     * 够的一次印绿，不够的印红：玩家不必先把笔记放进去才知道差多少。
     */
    private void pe$drawAspectBlock() {
        final int cost = container.pe$researchCost();
        for (int i = 0; i < PeThaumcraftNodeLink.PE_PRIMAL.length; i++) {
            final int held = container.pe$nodeAspect(i);
            final int row = i / 2;
            final int column = i % 2;
            fontRendererObj.drawString(
                PeThaumcraftNodeLink.PE_PRIMAL[i] + " " + cost + "/" + held,
                container.gridX() + column * 110,
                container.aspectRowTop(row),
                held >= cost ? COLOR_GOOD : COLOR_BAD);
        }
        // 这一行必须说出这一行自己的行为:九格笔记放进去就会自己转化,每 20 tick 每格一本(一拍最多九本),而每一步的前提
        // 就是上面那六个数字各 10 —— 写"放进去"而不写"每 20 tick 一本",玩家就会像之前那样一直等一个永远不会自动开始的结算。
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(
                label(
                    "pe.gt.hatch.gui.research_hint",
                    "Nine note slots convert by themselves, one book each per 20 ticks: 10 of each primordial aspect"),
                xSize - 2 * EDGE),
            container.gridX(),
            container.aspectRowTop(3) + 2,
            COLOR_DIM);
    }

    /**
     * The labels of role 3's three settings, to the left of their text fields, and - next to the first one - what the
     * multiplier resolves to.
     *
     * <p>That second number is drawn because the unit is not obvious: the field holds {@code 3}, the block supplies up to
     * {@code 3 * 2,147,483,647 = 6.44e9} of one type, and the reduction to an exponent is the point - the exact figure is 19
     * digits long and would not fit the page. The value is the container's, i.e. what the server last stored; an input the
     * player is still typing shows only in the field, never in this line.</p>
     *
     * <p>It is the <b>int32</b> reading of the multiplier ({@code stockingCapAmount(Integer.MAX_VALUE, multiplier)}), not the
     * quota of the channel this page is showing: a fluid page compares {@code Quota} and {@code Available to pull} in the slot
     * tooltip instead, because {@code gt_hatch.cfg}'s {@code stockingFluidCap} is a separate base (the item base is an int32 by
     * definition). Keep the two apart - reading this line as the fluid quota is what made {@code 640000 mB} look wrong.</p>
     */
    private void pe$drawStockLabels() {
        final int x = container.stockParamLabelX();
        final String[] keys = { "pe.gt.stocking.gui.cap", "pe.gt.stocking.gui.refresh", "pe.gt.stocking.gui.min" };
        final String[] fallbacks = { "Cap (x int32)", "Declare every (ticks)", "Min per slot" };
        for (int row = 0; row < PEGTHatchPatternContainer.STOCK_PARAM_ROWS; row++) {
            fontRendererObj.drawString(
                label(keys[row], fallbacks[row]),
                x,
                container.stockParamRowTop(row) + 4,
                COLOR_TEXT);
        }
        final long cap = container.stockingCapAmount();
        fontRendererObj.drawString(
            "= " + PEGTHatchNumbers.shortNumber(cap),
            container.stockParamFieldX() + container.stockParamFieldWidth() + 4,
            container.stockParamRowTop(0) + 4,
            COLOR_GOOD);
    }

    /**
     * The group of every slot of role 3's page, one digit in the bottom right corner of the slot.
     *
     * <p>The group is the one thing about a marker slot the slot itself cannot show, and it is what Shift clicking one
     * changes, so it is drawn for <b>every</b> slot of the page: an empty slot already belongs to a group, and seeing that
     * before a marker is put in it is how the page is used. Nothing here asks anyone anything - the number is the
     * container's copy, which is the port's on the server and the last pushed bar on a client
     * ({@link PEGTHatchPatternContainer#pe$slotCode(int)}).</p>
     */
    private void pe$drawCodes() {
        final int y = 8;
        for (int i = 0; i < container.contentSlots(); i++) {
            final Object object = container.inventorySlots.get(i);
            if (!(object instanceof PEGTHatchPatternContainer.ContentSlot)) continue;
            final PEGTHatchPatternContainer.ContentSlot slot = (PEGTHatchPatternContainer.ContentSlot) object;
            // The parked slots of the other pages sit far off the window and are already skipped by xDisplayPosition.
            if (slot.xDisplayPosition < 0 || slot.kind() != PEGTHatchPatternContainer.KIND_STOCKING) continue;
            if (!slot.pe$isActive()) continue;
            final int group = container.pe$slotCode(slot.local());
            final String code = Integer.toString(group);
            // Bottom right inside the 16x16 well: one digit is 6 pixels, so the right edge leaves a pixel of margin. Group 0
            // is the default and is drawn dim: a page nobody has grouped yet must not shout, but the number a click would
            // change still has to be readable on every slot.
            fontRendererObj.drawStringWithShadow(
                code,
                slot.xDisplayPosition + 16 - fontRendererObj.getStringWidth(code) - 1,
                slot.yDisplayPosition + y,
                group == 0 ? COLOR_DIM : COLOR_CODE);
        }
    }

    /**
     * Draw the current page's fluid markers and the server's quantity preview. Cursor edits and NEI drops use the
     * same coordinates as these wells.
     */
    private void pe$drawFluidBlock() {
        final PEGTHatchNetwork.FluidSummary summary = container.pe$fluidSummary();
        fontRendererObj.drawString(label("pe.gt.stocking.gui.fluid", "Fluid markers (ghost)"),
            container.gridX(), container.fluidTop() + 1, COLOR_TEXT);
        for (int local = 0; local < container.stockingFluidCount(); local++) {
            final int x = container.stockingFluidX(local);
            final int y = container.stockingFluidY(local);
            pe$drawWell(x, y);
            final Fluid fluid = FluidRegistry.getFluid(summary.name(local));
            if (fluid != null && fluid.getStillIcon() != null) {
                mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
                final int color = fluid.getColor();
                org.lwjgl.opengl.GL11.glColor4f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F,
                    (color & 255) / 255F, 1F);
                drawTexturedModelRectFromIcon(x, y, fluid.getStillIcon(), 16, 16);
                org.lwjgl.opengl.GL11.glColor4f(1F, 1F, 1F, 1F);
            }
            if (fluid != null) {
                org.lwjgl.opengl.GL11.glPushMatrix();
                org.lwjgl.opengl.GL11.glTranslatef(x, y, 0F);
                org.lwjgl.opengl.GL11.glScalef(0.5F, 0.5F, 1F);
                fontRendererObj.drawStringWithShadow(PEGTHatchNumbers.shortNumber(summary.amount(local)), 0, 0, 0xFFFFFF);
                org.lwjgl.opengl.GL11.glPopMatrix();
            }
            final String code = Integer.toString(container.pe$slotCode(local));
            fontRendererObj.drawStringWithShadow(code, x + 15 - fontRendererObj.getStringWidth(code), y + 8, COLOR_CODE);
        }
        // Every declared fluid shows a compact live amount; hover retains every bit of the long value.
        // Exact long quantities remain readable beside the two grids; no abbreviated amount hides an int overflow.
        final int left = container.gridX() + 82;
        final int line = container.fluidLineTop(0);
        fontRendererObj.drawString(label("pe.gt.stocking.gui.hover", "Hover a slot for exact quantities"), left,
            line, COLOR_DIM);
        fontRendererObj.drawString(label("pe.gt.stocking.gui.fluid_controls", "Container: set | Right: clear"), left,
            line + 12, COLOR_DIM);
        fontRendererObj.drawString(label("pe.gt.stocking.gui.group_controls", "Shift+right: change group"), left,
            line + 24, COLOR_DIM);
        fontRendererObj.drawString(label("pe.gt.stocking.gui.groups", "Groups") + ": "
            + container.stockingGroupCount(), left, line + 36, COLOR_DIM);
        // The page's answer to the last submit, in the same column: which value was kept and why. It replaces a chat
        // line the player had to read away from the window, and the next submit clears it again.
        final String statusKey = container.pe$stockStatusKey();
        if (!statusKey.isEmpty()) {
            fontRendererObj.drawString(StatCollector.translateToLocal(statusKey), left, line + 48, COLOR_BAD);
        }
    }

    /** The fluid a registry name stands for, named in this client's language; an unknown fluid keeps its registry name. */
    private String pe$fluidName(String name) {
        final Fluid fluid = name == null || name.isEmpty() ? null : FluidRegistry.getFluid(name);
        if (fluid == null) return name == null ? "" : name;
        final String localized = new FluidStack(fluid, 1).getLocalizedName();
        return localized == null || localized.isEmpty() ? name : localized;
    }

    /** {@code text} cut to {@code width} pixels, with a two dot mark so a shortened fluid name is recognisable. */
    private String pe$fit(String text, int width) {
        if (width <= 0) return "";
        if (fontRendererObj.getStringWidth(text) <= width) return text;
        final String mark = "..";
        return fontRendererObj
            .trimStringToWidth(text, Math.max(width - fontRendererObj.getStringWidth(mark), 0)) + mark;
    }

    /** The window title of the family this container was opened with. */
    private String pe$title() {
        switch (container.family()) {
            case PEGTHatchPatternContainer.FAMILY_MANUAL:
            case PEGTHatchPatternContainer.FAMILY_MANUAL_FLUID:
            case PEGTHatchPatternContainer.FAMILY_STOCKING:
                return container.pe$inputTitle();
            case PEGTHatchPatternContainer.FAMILY_MAINTENANCE:
                return label("pe.gt.maintenance.gui.title", "Maintenance");
            case PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT:
                // 同一个族两种端口：碎星祭品总线不该顶着"Blood Input"这个标题。
                return container.pe$isStarRow() ? label("pe.gt.star_input.gui.title", "Star Input")
                    : label("pe.gt.blood_input.gui.title", "Blood Input");
            case PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN:
                return label("pe.gt.blood_pattern.gui.title", "Blood Pattern Bus");
            case PEGTHatchPatternContainer.FAMILY_DAISY_FIELD:
                // 这一页就是白雏菊田本身：标题取这一行自己的名字，不新增键（HatchRole#langKey 已给出角色名键）。
                return label(HatchRole.PURE_DAISY_FIELD.langKey(), "Pure Daisy Field");
            case PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON:
                // 同上：这一页就是暴力之月本身，标题用它的角色名键（两个语言文件里都已经有了）。
                return label(HatchRole.VIOLENT_MOON.langKey(), "Vazkii's Violent Moon");
            case PEGTHatchPatternContainer.FAMILY_ENDOFLAME_PORTS:
                // 一族两页两端口：标题必须说出这一页是哪个仓，否则翻页只是换了格子。
                return container.kind() == PEGTHatchPatternContainer.KIND_ENDOFLAME_CELL
                    ? label("pe.gt.endoflame.gui.cell_title", "Dandelifeon Cell Port")
                    : label("pe.gt.endoflame.gui.fuel_title", "Fuel Port");
            case PEGTHatchPatternContainer.FAMILY_MANA_VACUUM:
                // 这两族没有格子（窗口开出来是空的）；标题仍取角色名键，免得将来开页时多一条空分支。
                return label(HatchRole.MANA_VACUUM_DARK.langKey(), "Mana Vacuum Negative-Pressure Chamber");
            case PEGTHatchPatternContainer.FAMILY_CELESTIAL_OVERFLOW:
                return label(HatchRole.CELESTIAL_MANA_OVERFLOW.langKey(), "Celestial Mana Overflow Array");
            case PEGTHatchPatternContainer.FAMILY_ALCHEMY_CHAMBERS: {
                // 一族两行：标题取这一仓自己的角色名键（两个语言文件里都已有了），红物质那档因此不会顶着天界的名字。
                final HatchRole chamber = container.pe$chamberRole();
                return label(chamber == null ? HatchRole.SAGE_ALCHEMY_RED.langKey() : chamber.langKey(),
                    "Alchemy Chamber");
            }
            case PEGTHatchPatternContainer.FAMILY_GAIA_NIGHTMARE:
                // 这一页就是盖亚的梦魇本身：标题用它的角色名键，不新增键。
                return label(HatchRole.GAIA_NIGHTMARE.langKey(), "Gaia's Nightmare");
            case PEGTHatchPatternContainer.FAMILY_BIOVAT:
                // 一族两行：标题取这一页真正服务的那一行（生物圈 / 天国计划），两个语言文件里都已有这两个键。
                return label(container.pe$bioVatRole().langKey(), "Bacterial Vat Module");
            case PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS:
                // 两个神秘时代核心各一族一个 id，标题不必像炼金仓那样按角色二选一，直接是这一族自己的键。
                return label("pe.gt.hatch.gui.arcane_title", "Arcane Core");
            case PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS:
                return label("pe.gt.hatch.gui.crucible_title", "Crucible Core");
            case PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS:
                // 一族一个 id，标题不必像炼金仓那样按角色二选一，直接是这一族自己的键。
                return label("pe.gt.hatch.gui.infusion_title", "Infusion Matrix Core");
            // 角色 55/56 同样一族一个 id、一族自己的标题键（上面两个键与下面两个键各一处）。
            case PEGTHatchPatternContainer.FAMILY_NODE_ANCHOR:
                return label("pe.gt.hatch.gui.node_anchor_title", "Celestial Node Anchor");
            case PEGTHatchPatternContainer.FAMILY_HEAVENLY_RESEARCH:
                return label("pe.gt.hatch.gui.research_title", "Heavenly Research Table");
            case PEGTHatchPatternContainer.FAMILY_BEE: {
                // 一族两行共用一个 id：标题取方块支持的那一行自己的角色名键（两个语言文件里都已经有了），
                // 于是天界那扇窗不会顶着伊甸园的名字。
                final HatchRole row = container.pe$beeRole();
                return label(row == null ? HatchRole.BEE_EDEN_RED.langKey() : row.langKey(), "Humming Swarm");
            }
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_BUS:
                // 角色 64：这一页就是它的 121 格缓存，标题给这一行自己的名字（两个语言文件里各一条）。
                return label("pe.gt.send_bus.gui.title", "Wireless Send Bus");
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_HATCH:
                // 角色 66：与 65 同一张格子形状，另一行。
                return label("pe.gt.send_hatch.gui.title", "Manual Fluid Output");
            default:
                return label("pe.gt.pattern.gui.title", "Super Pattern Bus");
        }
    }

    private String pe$pageLabel() {
        switch (container.family()) {
            case PEGTHatchPatternContainer.FAMILY_MANUAL:
                // The grid is one page: the number is what the player could not see before.
                final String items = container.manualSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
                return container.pe$manualAssembly()
                    ? items + " / " + container.pe$fluidCellCount() + " " + label("pe.gt.fluid_cell.tanks", "tanks")
                    : items;
            case PEGTHatchPatternContainer.FAMILY_STOCKING:
                final int types = container.stockingSlots();
                if (types <= 0) return "0/0";
                final int from = container.page() * PEGTHatchPatternContainer.STOCKING_PAGE;
                final int to = Math.min(from + PEGTHatchPatternContainer.STOCKING_PAGE, types);
                return (from + 1) + "-" + to + "/" + types;
            case PEGTHatchPatternContainer.FAMILY_MAINTENANCE:
                return "";
            case PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT:
                // 这一组没有分页：格子数就是整组的大小，写出来玩家才知道一共多少个。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_DAISY_FIELD:
                // 同样没有分页（container.pageCount() 恒为 1），所以 pe$patternLabel() 的 "0/0" 会说两件假话：既有页，
                // 又是个没有意义的分数。照上面这一族写格子数：它和那一组同形状（一页 64 格），用的也是同一个键。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_GAIA_NIGHTMARE:
                // 同样没有分页（pageCount 恒为 1），所以这一族照角色 40/50 写格子数，用的也是同一个键。
                // 角色 47/48 的炼金仓不在这里：那一族分页，它的范围行走通用的 pe$patternLabel()。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_BIOVAT:
                // 五格，同样没有分页：写格子数，与角色 49/50/40 用同一个键。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON: {
                // 一页一台机器：页标签必须先说是第几台，再给出这台机器那 27 格样板区在端口里的槽位范围。
                // 通用分支的 "1-36/112" 式整份库存范围正是看不清哪 27 格属于哪台机器的那句话，所以这一族自己算。
                final int machines = container.pe$violentMoonMachines();
                if (machines <= 0) return "0/0";
                final int first = container.pe$violentMoonPatternStart() + 1;
                final int last = first + PEGTHatchPatternContainer.VIOLENT_MOON_PATTERNS - 1;
                return label("pe.gt.violent_moon.gui.machine", "Machine") + " " + (container.page() + 1) + "/" + machines
                    + " " + first + "-" + last + "/" + container.patternCount();
            }
            case PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS:
                // 一区一页：页头先说是第几区，再给出这个区的 27 格样板区在端口里的槽位范围（区 a 的首槽 = a * 27）。
                return pe$chamberLabel(container.pe$arcaneAreas(), "pe.gt.hatch.gui.arcane_area", "Area");
            case PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS:
                return pe$chamberLabel(container.pe$crucibleAreas(), "pe.gt.hatch.gui.crucible_area", "Area");
            case PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS:
                // 5 页是那 135 格样板区的 5 个窗口：页头先说是第几页，再给出本页 27 格样板在端口里的槽位范围。
                // 结构区那 11 格每页共用、也不是样板，所以不在这条范围里。
                return pe$infusionLabel();
            case PEGTHatchPatternContainer.FAMILY_NODE_ANCHOR:
            case PEGTHatchPatternContainer.FAMILY_HEAVENLY_RESEARCH:
                // 一页一格、没有分页（pageCount 恒为 1）：照角色 40/49/50 写格子数，而不是一个没有意义的分数。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_BEE:
                // 十格（红物质）或九格（天界）都在一页上：页签不动槽表，所以这里同样是格子数而不是分数。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_BUS:
                // 角色 64 一页就是整份 121 格缓存：照角色 40/49/50 写格子数，而不是一个没有意义的分数。
                return container.contentSlots() + " " + label("pe.gt.manual.gui.slots", "slots");
            case PEGTHatchPatternContainer.FAMILY_MANUAL_FLUID:
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_HATCH:
                // 角色 65/66 一页就是全部 25 个罐：写罐数（容量与每个罐的量在鼠标悬停那四行里，见 pe$fluidCellHover）。
                return container.pe$fluidCellCount() + " " + label("pe.gt.fluid_cell.tanks", "tanks");
            default:
                return pe$patternLabel();
        }
    }

    /**
     * The page label of the two aura chambers: {@code Area 2/5 28-54/135} - which area the page shows, then that area's
     * {@value PEGTHatchPatternContainer#CHAMBER_PATTERNS} pattern slots inside the whole port ({@code 27 * areas}). The
     * word is one key per family so a translation can spell the two of them differently; the arithmetic is the same on
     * both, and the four header slots are not counted here because they are not part of a pattern range.
     */
    private String pe$chamberLabel(int areas, String areaKey, String areaFallback) {
        if (areas <= 0) return "0/0";
        final int perArea = PEGTHatchPatternContainer.CHAMBER_PATTERNS;
        final int total = perArea * areas;
        final int first = container.page() * perArea + 1;
        final int last = Math.min(first + perArea - 1, total);
        return label(areaKey, areaFallback) + " " + (container.page() + 1) + "/" + areas + " " + first + "-" + last + "/"
            + total;
    }

    /**
     * The page label of the infusion matrix: {@code Page 2/5 28-54/135} - which page of patterns is shown, then that
     * page's {@value PEGTHatchPatternContainer#INFUSION_PATTERNS} pattern slots inside the whole port ({@code 27 * 5}).
     * The eleven structure slots around them are not counted: they are the same eleven on every page and are not
     * patterns, so a range that included them would name slots the page does not let the player page through.
     */
    private String pe$infusionLabel() {
        final int pages = container.pageCount();
        if (pages <= 0) return "0/0";
        final int perPage = PEGTHatchPatternContainer.INFUSION_PATTERNS;
        final int total = perPage * pages;
        final int first = container.page() * perPage + 1;
        final int last = Math.min(first + perPage - 1, total);
        return label("pe.gt.hatch.gui.infusion_page", "Page") + " " + (container.page() + 1) + "/" + pages + " " + first
            + "-" + last + "/" + total;
    }

    private String pe$patternLabel() {
        switch (container.kind()) {
            case PEGTHatchPatternContainer.KIND_SHARED:
                return label("pe.gt.pattern.gui.shared_page", "Shared 9x9");
            case PEGTHatchPatternContainer.KIND_PER_PATTERN:
                return "#" + (container.patternIndex() + 1) + " / " + container.patternCount();
            default:
                final int total = container.patternCount();
                if (total <= 0) return "0/0";
                // 页大小是容器的（角色 45 一页一整个 64 格端口），不是写死的 36：其余各族都回答 PATTERN_PAGE，
                // 所以这些页面的这一行逐字不变。
                final int size = container.pe$pageSize();
                final int first = container.page() * size;
                final int last = Math.min(first + size, total);
                return (first + 1) + "-" + last + "/" + total;
        }
    }

/**
     * Role 8's page: it repairs without supplies, it scales the host's recipe duration by a time multiplier, and the
     * celestial tier can lock that duration outright. The two numbers are typed into the fields
     * {@link #pe$initMaintenanceFields()} builds, so a row that has one prints only its name and its unit - the number is
     * the field's, and printing it a second time would leave two readings of one value on the page. A row this block does
     * not let the window edit has no field and prints name and value as the one read-only line it always was. The lock
     * row explains itself - the power draw is untouched, only the time changes - and its tick row is dim while the lock is
     * off.
     */
    private void pe$drawMaintenance() {
        fontRendererObj.drawString(
            label("pe.gt.maintenance.gui.repair", "Auto repair: no tools, no supplies"),
            container.gridX(),
            container.gridTop() - 24,
            COLOR_TEXT);
        pe$drawNumberRow(
            0,
            label("pe.gt.maintenance.gui.multiplier", "Time multiplier"),
            pe$percentText(),
            maintenancePercentField != null,
            "%",
            container.maintenancePercentEditable() ? COLOR_TEXT : COLOR_DIM);
        if (container.maintenanceLockSupported()) {
            final boolean locked = container.maintenanceLocked();
            fontRendererObj.drawString(
                pe$lockText(),
                container.gridX() + STEP_TEXT,
                container.maintenanceRowTop(1) + 6,
                container.maintenanceLockEditable() ? (locked ? COLOR_GOOD : COLOR_TEXT) : COLOR_DIM);
            pe$drawNumberRow(
                2,
                label("pe.gt.maintenance.gui.lock_ticks", "Lock duration"),
                pe$lockTicksText(),
                maintenanceLockTicksField != null,
                label("pe.gt.maintenance.gui.ticks", "ticks"),
                locked && container.maintenanceLockEditable() ? COLOR_TEXT : COLOR_DIM);
        }
        fontRendererObj.drawString(
            label("pe.gt.maintenance.gui.hint_input", "Type a value, Enter applies it; Escape discards"),
            container.gridX(),
            container.buttonTop() + 4,
            COLOR_DIM);
    }

    /**
     * One number row of that page. A row with a field prints its name in the page's left column and the unit past the
     * field, because the field holds the number; a row without one prints name and value as a single line, which is all a
     * block that does not let this window edit it has to say.
     */
    private void pe$drawNumberRow(int row, String name, String value, boolean typed, String unit, int color) {
        final int top = container.maintenanceRowTop(row) + 6;
        fontRendererObj.drawString(typed ? name : name + ": " + value, container.gridX(), top, color);
        if (typed) {
            fontRendererObj.drawString(
                unit,
                container.stockParamFieldX() + container.stockParamFieldWidth() + 4,
                top,
                COLOR_DIM);
        }
    }

    /** The multiplier and what it does at its default: 100% is the recipe as GregTech computed it. */
    private String pe$percentText() {
        final int percent = container.maintenancePercent();
        return percent + "% " + (percent == PEMaintenanceDuration.PE_NO_SCALING
            ? label("pe.gt.maintenance.gui.no_scaling", "(no scaling)")
            : container.maintenancePercentEditable() ? "" : label("pe.gt.maintenance.gui.fixed", "(fixed)"));
    }

    /** The switch's state and the one line of explanation the lock needs. */
    private String pe$lockText() {
        return label("pe.gt.maintenance.gui.lock", "Lock") + ": "
            + (container.maintenanceLocked() ? label("pe.gt.maintenance.gui.lock_on", "ON")
                : label("pe.gt.maintenance.gui.lock_off", "OFF"))
            + " "
            + label("pe.gt.maintenance.gui.lock_hint", "(EU/t unchanged, time only)");
    }

    /** The lock's tick count; the duration a locked tier answers exactly. */
    private String pe$lockTicksText() {
        return container.maintenanceLockTicks() + " " + label("pe.gt.maintenance.gui.ticks", "ticks")
            + (container.maintenanceLockEditable() ? "" : " " + label("pe.gt.maintenance.gui.fixed", "(fixed)"));
    }

    private String pe$hitLabel() {
        if (container.matchIndex() >= 0) {
            return label("pe.gt.pattern.gui.hit", "Found") + " #" + (container.matchIndex() + 1);
        }
        if (searched && search != null && !search.getText()
            .trim()
            .isEmpty()) {
            return label("pe.gt.pattern.gui.no_hit", "No match");
        }
        return "";
    }

    /**
     * The text fields, in screen coordinates - a {@link GuiTextField} can only draw where the mouse is measured, which is
     * not the foreground layer's space. Drawn after the inherited pass so they sit on top of the panel: the search field of
     * the pattern list, role 3's three typed settings and role 8's two.
     *
     * <p>蜂巢页每格那一个字也在这里画（{@link #pe$drawBeeTags()}）：格子里的 16x16 是物品图标的地盘，而这一页的格子正
     * 是用来放蜂的，所以字必须落在 {@code super} 之后——那是唯一一处一定画在图标之上的位置。</p>
     */
    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        pe$drawBeeTags();
        if (search != null) {
            search.drawTextBox();
            if (container.pe$oreFilterSupported() && search.getText().isEmpty() && !search.isFocused())
                fontRendererObj.drawString(label("pe.gt.stocking.gui.ore_filter", "Ore filter: dust*,ingot* (Enter)"),
                    guiLeft + container.gridX() + 3, guiTop + container.searchTop() + 4, COLOR_DIM);
        }
        if (container.pe$fluidAreaShown()) {
            final int mx = mouseX - guiLeft;
            final int my = mouseY - guiTop;
            for (int local = 0; local < container.stockingFluidCount(); local++) {
                final boolean fluid = pe$inside(mx, my, container.stockingFluidX(local),
                    container.stockingFluidY(local), 16, 16);
                final boolean item = pe$inside(mx, my, container.stockingFluidX(local),
                    container.stockingSlotY(local), 16, 16);
                if (!fluid && !item) continue;
                final int index = fluid ? local : PEGTHatchPatternContainer.STOCKING_PAGE + local;
                final PEGTHatchNetwork.FluidSummary summary = container.pe$fluidSummary();
                final java.util.List<String> lines = new java.util.ArrayList<String>();
                if (fluid && !summary.name(local).isEmpty()) lines.add(pe$fluidName(summary.name(local)));
                // The quota first, then what is left of it after the network was asked: the two numbers used to be
                // one line, and "Available to pull" alone reads as "this is your quota". See pe$drawStockLabels for
                // the third number on this page (the block's multiplier resolves to something else again).
                final long quota = container.pe$stockingCap(fluid);
                if (quota > 0L) {
                    lines.add(label("pe.gt.stocking.gui.quota", "Quota") + ": " + quota + (fluid ? " mB" : ""));
                }
                lines.add(label("pe.gt.stocking.gui.available", "Available to pull") + ": "
                    + summary.amount(index) + (fluid ? " mB" : ""));
                lines.add(label("pe.gt.stocking.gui.consumed", "Last consumed") + ": "
                    + summary.consumed(index) + (fluid ? " mB" : ""));
                lines.add(label("pe.gt.stocking.gui.groups", "Groups") + ": " + container.pe$slotCode(local));
                lines.add(label("pe.gt.stocking.gui.drag_hint", "Drag an item or fluid from NEI onto its slot."));
                drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
                break;
            }
        }
        pe$drawFluidCellHover(mouseX, mouseY);
        if (pe$inputCircuitAt(mouseX, mouseY)) {
            drawHoveringText(java.util.Collections.singletonList(label("pe.gt.hatch.gui.input_circuit_hint",
                "Left/right-click to cycle. Click with a circuit to copy its number. Shift-click to clear.")), mouseX, mouseY, fontRendererObj);
        }
        for (GuiTextField field : pe$textFields()) {
            if (field != null) field.drawTextBox();
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
