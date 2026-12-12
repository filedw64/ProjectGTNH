package moze_intel.projecte.integration.gt;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>一个目标的筛选页</b>（窗口 id {@code Constants.PEGT_WIRELESS_FILTER_GUI + 目标下标}）：上面两个页签
 * {@code [物品][流体]}、中间 3x3 的九格、下面一颗三态模式按钮，最底下是玩家背包。
 *
 * <p><b>页签的画法是时间洪流怀表那一套</b>（{@code GUITimeWatch#drawTabs} / {@code #hitTab} / {@code #tabX}）：等宽的
 * 矩形、选中与悬停两种底色、居中的 {@code StatCollector} 文案、命中靠 {@link #mouseClicked} 自己算——不用
 * {@link GuiButton}，因为按钮的边角与页签要贴在一起，而两颗按钮并排看不出"这是一对标签页"。</p>
 *
 * <p><b>这一页自己一个字节的状态都不缓存。</b>当前页与两个模式都是从容器读的，而容器的答案是服务端给的（页号与模式都走
 * 原版进度条）。点击只发请求：换页发 {@code PE_OP_WIRELESS_FILTER_PAGE}，按钮发 {@code PE_OP_WIRELESS_FILTER_MODE}
 * （{@code value = 目标下标 << 8 | 通道 << 4 | 模式}）。这与集气仓那一页把气路模式交给服务端是同一条规矩：客户端算的
 * 只有"下一档是哪一档"，剩下的由方块写 NBT 并从进度条回来。</p>
 *
 * <p><b>没有纹理。</b>窗口、页签、九格的井与两条分隔线全部是 {@code drawRect}，与 {@code PEGTHatchGasChamberGui} 同一个
 * 画法：这一页不为一张 240×210 的图增加一份资源。</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchWirelessFilterGui extends GuiContainer {

    /** 模式按钮：本屏唯一的一颗，id 从 1 起（与集气仓那一页同一个起点，两边互不相干）。 */
    private static final int BUTTON_MODE = 1;

    /** 九格的井：18px 一格、1px 描边，与容器同一套数。 */
    private static final int WELL_SIDE = 18;
    private static final int WELL_BORDER = 1;

    private static final int COLOR_PANEL = 0xC0101010;
    private static final int COLOR_WELL_EDGE = 0xFF373737;
    private static final int COLOR_WELL = 0xFF8B8B8B;
    private static final int COLOR_RULE = 0xFF404040;
    private static final int COLOR_TEXT = 0xFFFFFF;
    private static final int COLOR_DIM = 0xA0A0A0;
    private static final int COLOR_TAB_ACTIVE = 0xAA3355AA;
    private static final int COLOR_TAB_HOVER = 0x66334477;
    private static final int COLOR_TAB_IDLE = 0x55000000;

    private final PEGTHatchWirelessFilterContainer container;

    public PEGTHatchWirelessFilterGui(PEGTHatchWirelessFilterContainer container) {
        super(container);
        this.container = container;
        xSize = container.guiWidth();
        ySize = container.guiHeight();
    }

    @Override
    public void initGui() {
        xSize = container.guiWidth();
        ySize = container.guiHeight();
        super.initGui();
        buttonList.clear();
        buttonList.add(
            new GuiButton(
                BUTTON_MODE,
                guiLeft + container.edge(),
                guiTop + container.modeTop(),
                xSize - 2 * container.edge(),
                container.modeHeight(),
                pe$modeLabel(container.mode())));
    }

    /** 按钮每帧跟容器走：三态是服务端的答案（进度条），客户端自己算的只有"下一档"。 */
    @Override
    public void updateScreen() {
        super.updateScreen();
        for (Object object : buttonList) {
            final GuiButton button = (GuiButton) object;
            if (button.id != BUTTON_MODE) continue;
            button.displayString = pe$modeLabel(container.mode());
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id != BUTTON_MODE) return;
        // 下一档在这一侧算（只有客户端知道按钮现在印的是哪一档），服务端收到的是绝对状态并夹进三态。
        final byte channel = container.pe$fluidPage() ? PeWirelessFilter.PE_CHANNEL_FLUIDS
            : PeWirelessFilter.PE_CHANNEL_ITEMS;
        final int next = PeWirelessSplit.pe$nextMode(container.mode());
        PEGTHatchNetwork.sendOp(
            container.x(),
            container.y(),
            container.z(),
            HatchRole.WIRELESS_SEND_BUS.ordinal(),
            PEGTHatchNetwork.PE_OP_WIRELESS_FILTER_MODE,
            pe$packMode(container.target(), channel, next));
    }

    /** {@code value = 目标下标 << 8 | 通道 << 4 | 模式}：三个小整数，服务端按同一套拆回来。 */
    public static int pe$packMode(int target, byte channel, int mode) {
        return (target & 0xF) << 8 | (channel & 0x1) << 4 | (PeWirelessSplit.pe$clampMode(mode) & 0x3);
    }

    /** {@code value = 通道 << 4 | 格号}：一条点击一个格，服务端按同一套拆回来（见容器 {@code pe$applyCell}）。 */
    public static int pe$packCell(byte channel, int cell) {
        return (channel & 0x1) << 4 | cell & 0xF;
    }

    /**
     * 页签与九格的点击：<b>两者都只发请求，一个本地字节都不写</b>。
     *
     * <p><b>九格是照抄 role 29「存储输入总成」流体区那一条链路</b>（{@code PEGTHatchPatternGui#mouseClicked}）：</p>
     * <ul>
     * <li>自己算矩形——{@link #pe$filterCellAt} 用容器的 {@code pe$cellX/pe$cellY} 那一对数（画井用的就是它），
     * <b>不看 {@code Slot} 的点击包</b>；</li>
     * <li>命中了就发一条 {@code PE_OP_WIRELESS_FILTER_CELL} 并 {@code return}，<b>不碰 super</b>——于是这九格没有
     * {@code C08PacketPlayerBlockPlacement}，原版 {@code slotClick} 在这条路上从不被调到；</li>
     * <li>服务端取 {@code player.inventory.getItemStack()} 并解析（容器 {@code pe$applyCell} → {@link
     * PeWirelessFilter#pe$mark}），标记内容一个字节都不过线。</li>
     * </ul>
     *
     * <p><b>唯一的例外是"NEI 正拖着一叠"这一刻</b>（{@link PeNeiFilterDropHook#pe$dragActive()}）：这时不发自己的 op、先
     * {@code super}，理由是 NEI 的派发位置——见下面第二段与 {@code PeNeiFilterDropBridge} 的类注释。</p>
     *
     * <p><b>为什么拖放期间必须先走 {@code super}。</b>NEI 的拖放派发被 ASM 注入在 {@code GuiContainer#mouseClicked}
     * 的<b>方法体内部</b>（{@code NEITransformer} 把 {@code handleMouseClick} 的调用点替换成它自己的委托，
     * {@code LayoutManager#mouseClicked} → {@code PanelWidget#handleClickExt} → {@code handleGUIContainerClick} →
     * {@code INEIGuiHandler#handleDragNDrop}）。一条不调 {@code super} 的 {@code return} 会让那段派发<b>永不执行</b>：
     * 桥一次都收不到，拖放于是"完全没反应"。而拖放期间光标栈是 {@code null}，同一刻发我们自己的 op 只会在服务端读成
     * "手上空着"、把刚标上的格子清掉——所以这一支只调 {@code super}、什么都不发。</p>
     *
     * <p>没命中页签也没命中九格才交给 {@code super}：背包格、模式按钮、拖动手势都还是原版的。</p>
     */
    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        final int tab = pe$hitTab(mouseX, mouseY);
        if (tab >= 0) {
            if (tab != container.page()) {
                PEGTHatchNetwork.sendOp(
                    container.x(),
                    container.y(),
                    container.z(),
                    HatchRole.WIRELESS_SEND_BUS.ordinal(),
                    PEGTHatchNetwork.PE_OP_WIRELESS_FILTER_PAGE,
                    tab);
            }
            return;
        }
        if (button == 0 || button == 1) {
            final int cell = pe$filterCellAt(mouseX, mouseY);
            if (cell >= 0) {
                if (PeNeiFilterDropHook.pe$dragActive()) {
                    // NEI 正拖着一叠：此刻<b>只</b>交给 super。那一叠不在光标栈里，发 op 会被服务端读成"手上空着"
                    // 并把这一格清掉；而落地只有 super 里那段注入的派发能做到（见方法注释）。
                    super.mouseClicked(mouseX, mouseY, button);
                    return;
                }
                // 通道跟着玩家<b>眼前这一页</b>走：页号是进度条的，两边有半拍空档，带上通道就没有这个竞态。
                PEGTHatchNetwork.sendOp(
                    container.x(),
                    container.y(),
                    container.z(),
                    HatchRole.WIRELESS_SEND_BUS.ordinal(),
                    PEGTHatchNetwork.PE_OP_WIRELESS_FILTER_CELL,
                    pe$packCell(
                        container.pe$fluidPage() ? PeWirelessFilter.PE_CHANNEL_FLUIDS
                            : PeWirelessFilter.PE_CHANNEL_ITEMS,
                        cell));
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, button);
    }

    /** 命中哪一页；两个页签之间那条缝不命中任何一页，返回 -1。 */
    private int pe$hitTab(int mouseX, int mouseY) {
        final int top = guiTop + container.tabY();
        if (mouseY < top || mouseY >= top + container.tabHeight()) return -1;
        for (int i = 0; i < 2; i++) {
            final int tabLeft = guiLeft + container.tabX(i);
            if (mouseX >= tabLeft && mouseX < tabLeft + container.tabWidth()) return i;
        }
        return -1;
    }

    /**
     * <b>一次 NEI 拖拽落在九格上：把这一型记进那一格，或答 {@code false} 让 NEI 自己接着处理。</b>调用方是
     * {@link PeNeiFilterDropBridge}，坐标是它那套屏幕坐标（与 {@link #mouseClicked} 同一套）。
     *
     * <p><b>为什么非得有这一条。</b>NEI 从物品面板拖出来的幽灵不在光标栈里——整个手势期间
     * {@code EntityPlayer.inventory.getItemStack()} 都是 {@code null}——而服务端记录一格读的正是光标
     * （{@code PEGTHatchWirelessFilterContainer#pe$applyCell}），于是拖拽会走成"手上空着 → 清空这一格"。这一条把拖拽本身
     * 接过来，并且落到<b>与鼠标点击同一个写入函数</b>上（{@link PeWirelessFilter#pe$mark(byte, int, ItemStack)}：
     * 消息的服务端那半调 {@code PEGTHatchWirelessFilterContainer#pe$applyMark}）。</p>
     *
     * <p><b>命中矩形不在这里重算。</b>与 {@link #mouseClicked} 共用 {@link #pe$filterCellAt}，那里读的是容器的
     * {@code pe$cellX/pe$cellY}——画井用的正是同一对数，于是"画出来的格子"与"能落下的格子"按构造是同一个矩形。</p>
     *
     * <p>空、零叠、无物品一律答 {@code false} 且什么都不改：幽灵拖拽<b>不是</b>"清格"手势，清格仍然只有"光标空着点一下格子"
     * 那一条路。落点只读 {@code draggedStack}，不碰光标、不碰玩家背包，也不消费 NEI 的幽灵栈。</p>
     *
     * <p><b>页与物必须对得上，不跨页兜底。</b>流体页只收 {@link PeWirelessFilter#pe$fluidForMarker(ItemStack)} 认得的
     * 东西（display、AE2FC 流体包、{@code IFluidContainerItem}、GT/IC2 单元），物品页<b>不收</b>这些——拖反了答
     * {@code false}，让 NEI 自己把那一叠收回去，两边都不写。"什么算流体标记"只问那一个函数，所以这一层与容器、消息、
     * 筛选区是同一个答案。</p>
     */
    boolean pe$handleNeiDrop(ItemStack draggedStack, int mouseX, int mouseY) {
        if (draggedStack == null || draggedStack.stackSize <= 0 || draggedStack.getItem() == null) return false;
        final int cell = pe$filterCellAt(mouseX, mouseY);
        if (cell < 0) return false;
        final boolean fluidPage = container.pe$fluidPage();
        // 一个 XOR：流体页要一个能被解析成流体的东西，物品页不要。拖反了什么都不改。
        if (fluidPage != (PeWirelessFilter.pe$fluidForMarker(draggedStack) != null)) return false;
        PeNeiFilterDropMessage.pe$send(
            container.x(),
            container.y(),
            container.z(),
            container.target(),
            fluidPage ? PEGTHatchWirelessFilterContainer.PE_PAGE_FLUIDS
                : PEGTHatchWirelessFilterContainer.PE_PAGE_ITEMS,
            cell,
            draggedStack);
        return true;
    }

    /**
     * 屏幕坐标落在哪一个格子上（0..8）；3x3 之外——页签、模式按钮、背包、窗外——答 -1。
     *
     * <p>矩形来自<b>容器</b>（{@link PEGTHatchWirelessFilterContainer#pe$cellX(int)} /
     * {@link PEGTHatchWirelessFilterContainer#pe$cellY(int)} / {@code pe$cellSide()}），与
     * {@code drawGuiContainerBackgroundLayer} 画井、与容器注册那九个 {@code Slot} 用的是同一套数；不看
     * {@code slot.xDisplayPosition}，因为命中不该依赖"槽表被原版怎么摆"。</p>
     */
    private int pe$filterCellAt(int mouseX, int mouseY) {
        final int relX = mouseX - guiLeft;
        final int relY = mouseY - guiTop;
        final int side = container.pe$cellSide();
        for (int cell = 0; cell < PeWirelessFilter.PE_CELLS; cell++) {
            final int left = container.pe$cellX(cell);
            final int top = container.pe$cellY(cell);
            if (relX >= left && relX < left + side && relY >= top && relY < top + side) return cell;
        }
        return -1;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_PANEL);
        drawRect(
            guiLeft + container.edge(),
            guiTop + container.tabY() - 3,
            guiLeft + xSize - container.edge(),
            guiTop + container.tabY() - 2,
            COLOR_RULE);
        pe$drawTabs(guiLeft, guiTop, mouseX, mouseY);
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            pe$drawWell(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
    }

    /** 两个页签：等宽矩形、选中与悬停两种底色、居中文字——{@code GUITimeWatch#drawTabs} 的同一套。 */
    private void pe$drawTabs(int originX, int originY, int mouseX, int mouseY) {
        final int hover = pe$hitTab(mouseX, mouseY);
        for (int i = 0; i < 2; i++) {
            final boolean active = i == container.page();
            final int fill = active ? COLOR_TAB_ACTIVE : (hover == i ? COLOR_TAB_HOVER : COLOR_TAB_IDLE);
            final int left = originX + container.tabX(i);
            final int top = originY + container.tabY();
            drawRect(left, top, left + container.tabWidth(), top + container.tabHeight(), fill);
            final String label = (active ? "\u00a7f" : "\u00a77") + pe$tabLabel(i);
            fontRendererObj.drawStringWithShadow(
                label,
                left + (container.tabWidth() - fontRendererObj.getStringWidth(label)) / 2,
                top + 3,
                COLOR_TEXT);
        }
    }

    private void pe$drawWell(int x, int y) {
        drawRect(x - WELL_BORDER, y - WELL_BORDER, x + WELL_SIDE + WELL_BORDER, y + WELL_SIDE + WELL_BORDER,
            COLOR_WELL_EDGE);
        drawRect(x, y, x + WELL_SIDE, y + WELL_SIDE, COLOR_WELL);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRendererObj.drawString(pe$title(), container.edge(), container.titleY(), COLOR_TEXT);
        // 目标坐标写在标题右端：一台方块可以带九个目标，不写坐标的话玩家分不出自己开的是哪一个。
        final String where = pe$targetText();
        fontRendererObj.drawString(
            where,
            xSize - container.edge() - fontRendererObj.getStringWidth(where),
            container.titleY(),
            COLOR_DIM);
    }

    // ---------------------------------------------------------------- 文案

    private String pe$title() {
        return label("pe.gt.wireless.filter.title", "Target filter");
    }

    private String pe$tabLabel(int index) {
        return index == PEGTHatchWirelessFilterContainer.PE_PAGE_FLUIDS
            ? label("pe.gt.wireless.filter.fluid", "Fluids")
            : label("pe.gt.wireless.filter.item", "Items");
    }

    /** 三态按钮的文案："模式：<当前档>"，与集气仓那一页"气路：<当前档>"同一条写法。 */
    private String pe$modeLabel(byte mode) {
        final String format = label("pe.gt.wireless.filter.mode", "Mode: %s");
        final String name;
        switch (PeWirelessSplit.pe$clampMode(mode)) {
            case PeWirelessSplit.MODE_BLACKLIST:
                name = label("pe.gt.wireless.filter.mode.blacklist", "Blacklist");
                break;
            case PeWirelessSplit.MODE_NONE:
                name = label("pe.gt.wireless.filter.mode.none", "No filter");
                break;
            default:
                name = label("pe.gt.wireless.filter.mode.whitelist", "Whitelist");
                break;
        }
        return String.format(format, name);
    }

    /** 目标坐标；方块或目标拿不到时只是一个短横，不是错误。 */
    private String pe$targetText() {
        final MTEHatchProjectEBase host = container.host();
        if (host == null) return "-";
        final int dim = host.pe$wirelessTargetDim(container.target());
        if (dim == Integer.MIN_VALUE) return "-";
        return dim + ":" + host.pe$wirelessTargetX(container.target())
            + ":"
            + host.pe$wirelessTargetY(container.target())
            + ":"
            + host.pe$wirelessTargetZ(container.target());
    }

    private static String label(String key, String fallback) {
        final String text = StatCollector.translateToLocal(key);
        return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
    }
}
