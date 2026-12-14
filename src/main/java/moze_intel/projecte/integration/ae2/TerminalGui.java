package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import net.minecraft.client.renderer.OpenGlHelper;
import appeng.api.config.ActionItems;
import appeng.api.config.Settings;
import appeng.client.gui.widgets.GuiImgButton;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * All work areas stay on screen; the processing ghosts page through 4x16 input and 4x16 output slots, and the
 * interface browser shows one selected interface as 9x3 pattern slots per page.
 *
 * <p>A middle click in the storage grid runs the three step craft flow AE2's terminals use: the amount panel here
 * (layout of GuiCraftAmount), then the confirm panel driven by the server snapshot (paged plan blocks, byte total,
 * alert strip and CPU rows, organized like GuiCraftConfirm), then the submit that hands the picked CPU to the
 * crafting grid. Both panels are flat rectangles plus the buttons of the existing GUI: no extra texture is needed.</p>
 *
 * <p>The confirm panel is also the only place an order speaks: refusals, failed submits and NC style warnings land in
 * its alert strip instead of the chat, and the newest of them survives on a plate of the terminal while no panel is
 * open. The plan blocks page four columns at a time, and the server ships only the visible page.</p>
 *
 * <p>This class is the host of the panel split: it owns the window, the button table, the text fields and every piece
 * of state derived from the server snapshot, and it broadcasts the layers to the four {@link TerminalPanel}s in a fixed
 * order ({@link StoragePanel}, {@link EncoderPanel}, {@link InterfacePanel}, {@link CraftPanel}). A panel owns the
 * coordinates of its area and the drawing and hits that belong to them; a click outside every panel is swallowed here,
 * and so is a click outside a modal panel. Nothing about the window moved: same 500x450 rectangle, same coordinates,
 * same order of hits and paints as the single class had.</p>
 *
 * <p>The modals are ordered: the factor panel, the two craft panels, then the rename dialog of the interface browser
 * (W43). Each one is a flat rectangle plus the widgets of this class, and each one swallows every click outside its own
 * rectangle, so nothing below it acts while it is open.</p>
 */
@SideOnly(Side.CLIENT)
public final class TerminalGui extends GuiContainer {

    final TerminalContainer container;
    private static final ResourceLocation BACKGROUND = new ResourceLocation("projecte", "textures/gui/ae_super_terminal.png");
    /** Height of the existing background texture; everything below it is filled with drawRect instead of a new png. */
    private static final int TEXTURE_HEIGHT = 354;
    private static final int PANEL = 0xff111622, EDGE = 0xff2b3546;
    GuiTextField search;
    /**
     * Typed-amount panel of the encoder: middle click on a ghost slot writes that slot's count directly, the way AE2's
     * pattern terminal does. The craft order of the storage grid has its own two panels (CraftPanel).
     */
    GuiTextField amount;
    int panelAction = -1;
    int panelIndex = -1;
    GuiTextField craftAmount;
    private GuiButton craftOk, craftCancel, craftStart, craftCancelConfirm, craftAuto;
    private final GuiButton[] cpuRow = new GuiButton[CraftPanel.CPU_ROWS];
    private final GuiButton[] plus = new GuiButton[4];
    private final GuiButton[] minus = new GuiButton[4];
    /** Confirm panel buttons (W31): the missing bookmark, or the pattern optimizer when nothing is missing. */
    private GuiButton craftBookmark, craftOptimize;
    /** Paging arrows of the two plan blocks and of the alert strip (W34). */
    private GuiButton craftPrev, craftNext, storedPrev, storedNext, noticePrev, noticeNext;
    /** W43 sort controls of the storage column; their label is the value of the snapshot, set per frame below. */
    private GuiButton sortByButton, sortDirButton, filterButton;
    /** First visible alert page; the strip holds at most the server ring, so it pages on the client alone. */
    int noticeOffset;
    /** Result of a panel button that only exists on the client (the NEI bookmark add), shown in the strip. */
    String flash;
    boolean flashError;
    int flashAge;
    /** Frames a client side panel result stays in the alert strip (drawScreen runs once per frame). */
    private static final int FLASH_FRAMES = 400;
    /** Custom factor field of the Nx button, shown in the same modal way as the ghost amount field. */
    GuiTextField factor;
    boolean nxOpen;
    /**
     * W43 rename input of the interface browser: modal like the factor field (a click outside its rectangle is
     * swallowed and the keyboard belongs to it) and rebuilt with the other widgets on a resize.
     */
    GuiTextField rename;
    boolean renameOpen;
    /**
     * W48 search fields of the network view. They live here like every other text field of the window, are gui relative
     * (the foreground layer is translated already) and are only visible while the snapshot reports the network mode.
     */
    GuiTextField iName, iInput, iOutput;
    /**
     * P2-B2 key field of the mapping board. Its own field and its own cap - the storage search box and the three W48
     * query fields above are shipment filters of the lists and never a mapping key. Gui relative like the rename input,
     * because the board draws it in the foreground layer, and mirrored to the server by action 55 so that the key a
     * mapping is stored under and the key a delivery is resolved by are one string.
     */
    GuiTextField mapKey;
    /** The four management switches (72..75) and the four board buttons (76..79) of P2-B2. */
    GuiButton swUpload, swDisplay, swSlots, swSearch;
    GuiButton mapAdd, mapRemove, mapReload, mapCancel;
    /** The mode toggle (62) and the two filter chips (63, 64) of the interface browser's network view. */
    GuiButton modeButton;
    GuiButton emptyFilter, brokenFilter;
    /** The two interface paging buttons (14, 15); the network view hides them and puts its two filters there. */
    GuiButton prevInterface, nextInterface;
    /** Name length the server keeps (TerminalContainer.NAME_MAX is private, so the cap is mirrored here). */
    static final int NAME_LENGTH = 48;
    /** Query length of one W48 search field (TerminalContainer.SEARCH_TEXT_MAX is private, mirrored like NAME_LENGTH). */
    static final int QUERY_LENGTH = 64;
    /** Length of the mapping key (PatternUploader.KEY_MAX is package private, mirrored like the two caps above). */
    static final int KEY_LENGTH = 64;
    /** Buttons of the terminal itself; they are suppressed while the confirm panel is open (a modal panel). */
    private final List<GuiButton> base = new ArrayList<>();
    /** Storage cell the amount panel belongs to, -1 while it is closed. */
    int craftIndex = -1;
    /** Picked CPU row as an index into the server's list, -1 for the automatic choice. */
    int craftCpu = -1;
    /** First visible CPU row: the wheel scrolls a list longer than the panel. */
    int cpuOffset;
    /** NEI registration is client-only and must happen once; a missing NEI must not break the terminal. */
    private static boolean neiLinked;

    private final StoragePanel storage;
    private final EncoderPanel encoder;
    private final InterfacePanel interfaces;
    private final CraftPanel craft;
    private final CachePanel cache;
    /** W59 pager and switch buttons of the cache area; visibility is recomputed with the other base buttons. */
    private GuiButton cachePrev, cacheNext, cacheExpand;
    /**
     * P2-CD: the two encoding switches (84, 85) of the encoder column. They write the host through the same action the
     * four management switches use, so their labels read back the value the server holds and not the one this client
     * last clicked. The two attribute buttons (82, 83) name their flag and need no field of their own either: their
     * state is the 4x4 mark EncoderPanel paints from the snapshot, which is also the value the next encode stamps into
     * the pattern.
     */
    private GuiButton swMerge, swCycle, swHot;
    /** 3x3 手摆格的语义开关（合成台 / 编码态），夹在合成区与样板槽之间那条标题带上。 */
    private GuiButton swCraftMode;
    /**
     * AE2FC alignment: the "fluid prioritized" and "invert layout" switches (88, 89) of the encoder title band, and the
     * two pager strips of the ghost regions (8..11), which move with the regions when the layout is inverted.
     */
    private GuiButton swPriority, swInvert, pageInPrev, pageInNext, pageOutPrev, pageOutNext;
    /** Persistent index of the pattern being renamed (slot 10 or a cache cell), -1 while the field is closed. */
    int patternRenameIndex = -1;
    GuiTextField patternRename;
    /** The field's own rectangle, on the cache band; the panel that owns that band paints it (:CachePanel). */
    static final int PATTERN_RENAME_X = 12, PATTERN_RENAME_Y = 392, PATTERN_RENAME_WIDTH = 150,
            PATTERN_RENAME_HEIGHT = 16;
    /** A2 delivery button; enabled only while a pattern sits in a slot a delivery may read from. */
    private GuiButton uploadButton;
    /** P2-B1 in-row buttons of the interface header: deliver here, open that interface's GUI, highlight it there. */
    private GuiButton rowUpload, rowOpen, rowHighlight;
    /** The three areas that are always open, in hit and background order; the craft panel is modal and dispatched apart. */
    private final List<TerminalPanel> panels = new ArrayList<>();

    public TerminalGui(TerminalContainer container) {
        super(container); this.container = container; xSize = 500; ySize = 450;
        this.storage = new StoragePanel(this);
        this.encoder = new EncoderPanel(this);
        this.interfaces = new InterfacePanel(this);
        this.craft = new CraftPanel(this);
        this.cache = new CachePanel(this);
        panels.add(storage); panels.add(encoder); panels.add(interfaces); panels.add(cache);
        ClientAENetwork.init();
        if (!neiLinked) { neiLinked = true; try { NeiTerminalBridge.register(); } catch (Throwable ignored) {} }
    }

    String tr(String key) { return StatCollector.translateToLocal("pe.ae." + key); }

    String trf(String key, Object... args) { return StatCollector.translateToLocalFormatted("pe.ae." + key, args); }

    EncoderPanel encoder() { return encoder; }

    CraftPanel craft() { return craft; }

    /** P2-B2: the interface browser, which also draws the mapping board of the folded cache band. */
    InterfacePanel interfaces() { return interfaces; }

    /** Gui relative origin of the window; the panels cannot read the protected fields of GuiContainer. */
    int guiLeft() { return guiLeft; }

    int guiTop() { return guiTop; }

    /** Window width, for the hover plate that has to stay inside it. */
    int windowWidth() { return xSize; }

    @Override public void initGui() {
        super.initGui();
        // setWorldAndResolution clears the button list and runs this again on a resize, so the tracked base buttons are
        // rebuilt here as well instead of pointing at the instances that were just dropped.
        base.clear();
        String query = search == null ? container.search : search.getText();
        boolean searchFocused = search != null && search.isFocused();
        search = new GuiTextField(fontRendererObj, guiLeft + 8, guiTop + 23, 154, 16);
        search.setMaxStringLength(64);
        search.setText(query);
        search.setFocused(searchFocused);
        // The storage area is one grid and one page now: the pair at y 321 is the pager, and the old fluid pair is parked
        // outside the window (their action ids still step the same page, so an old key binding cannot mispage).
        add(1, -1000, -1000, 24, "<"); add(2, -1000, -1000, 24, ">");
        add(3, 8, 321, 24, "<"); add(4, 138, 321, 24, ">");
        add(6, EncoderPanel.ENCODE_CRAFTING_X, EncoderPanel.ENCODE_Y, EncoderPanel.ENCODE_WIDTH, tr("encode_crafting"));
        add(7, EncoderPanel.ENCODE_PROCESSING_X, EncoderPanel.ENCODE_Y, EncoderPanel.ENCODE_WIDTH,
                tr("encode_processing"));
        // The two material bookmarks of the encoder row. Client only, like the craft panel's missing bookmark: NEI's
        // bookmark panel never exists on the server, so the click writes nothing to the container.
        add(90, EncoderPanel.BOOKMARK_STRICT_X, EncoderPanel.ENCODE_Y, EncoderPanel.ENCODE_WIDTH,
                tr("bookmark_strict"));
        add(91, EncoderPanel.BOOKMARK_WIDE_X, EncoderPanel.ENCODE_Y, EncoderPanel.ENCODE_WIDTH, tr("bookmark_wide"));
        add(8, 430, EncoderPanel.INPUT_ARROWS_Y, 24, "<"); add(9, 462, EncoderPanel.INPUT_ARROWS_Y, 24, ">");
        add(10, 430, EncoderPanel.OUTPUT_ARROWS_Y, 24, "<"); add(11, 462, EncoderPanel.OUTPUT_ARROWS_Y, 24, ">");
        // The four pager buttons are re-positioned every frame (:inverted moves the strips with the regions), so they are
        // captured here instead of being rebuilt: a resize rebuilds them at the straight layout and the update pass puts
        // them back where the current layout wants them before anything is drawn.
        pageInPrev = pageButton(8); pageInNext = pageButton(9);
        pageOutPrev = pageButton(10); pageOutNext = pageButton(11);
        add(12, 350, 322, 24, "<"); add(13, 378, 322, 24, ">");
        prevInterface = add(14, 350, 300, 60, tr("prev_interface"));
        nextInterface = add(15, 416, 300, 60, tr("next_interface"));
        add(16, 350, 344, 84, tr("refill_blank"));
        add(17, 248, 84, 60, tr("amount_ok"));
        // Foreground layer: gui relative, the layer that draws it is translated already (GuiContainer.java:101, :134).
        amount = new GuiTextField(fontRendererObj, EncoderPanel.AMOUNT_X, EncoderPanel.AMOUNT_Y, EncoderPanel.AMOUNT_WIDTH,
                EncoderPanel.AMOUNT_HEIGHT);
        amount.setMaxStringLength(10);
        amount.setText("1");
        // Gui relative, like the amount field: the foreground layer is translated by guiLeft/guiTop (GuiContainer:101,
        // :134), which is where the modal draws it, and the click converts the same way.
        rename = new GuiTextField(fontRendererObj, InterfacePanel.RENAME_INPUT_X, InterfacePanel.RENAME_INPUT_Y,
                InterfacePanel.RENAME_INPUT_WIDTH, InterfacePanel.RENAME_INPUT_HEIGHT);
        rename.setMaxStringLength(NAME_LENGTH);
        renameOpen = false;
        patternRename = new GuiTextField(fontRendererObj, PATTERN_RENAME_X, PATTERN_RENAME_Y, PATTERN_RENAME_WIDTH,
                PATTERN_RENAME_HEIGHT);
        patternRename.setMaxStringLength(NAME_LENGTH);
        patternRenameIndex = -1;
        // W48: the three search fields of the network view, gui relative like the rename input and filled from the last
        // snapshot, so a resize keeps what the server already holds.
        iName = searchField(InterfacePanel.NAME_X);
        iInput = searchField(InterfacePanel.INPUT_X);
        iOutput = searchField(InterfacePanel.OUTPUT_X);
        // P2-B2: the board's key field. Gui relative (the board draws it in the foreground layer) and restored from the
        // snapshot on a resize, the way the three query fields are, so a resize never drops a half typed key.
        mapKey = new GuiTextField(fontRendererObj, InterfacePanel.KEY_X, InterfacePanel.KEY_Y, InterfacePanel.KEY_WIDTH,
                InterfacePanel.KEY_HEIGHT);
        mapKey.setMaxStringLength(KEY_LENGTH);
        mapKey.setText(container.clientSnapshot.getString("mapKey"));
        mapKey.setVisible(false);
        initEncoderTools();
        initInterfaceTools();
        initStorageTools();
        initCacheTools();
        initCraftWidgets();
        interfaces.restoreFields();
    }

    /** One of the three W48 search fields: same geometry and cap, hidden until the network view opens. */
    private GuiTextField searchField(int x) {
        GuiTextField field = new GuiTextField(fontRendererObj, x, InterfacePanel.FIELD_Y,
                InterfacePanel.FIELD_WIDTH, InterfacePanel.FIELD_HEIGHT);
        field.setMaxStringLength(QUERY_LENGTH);
        field.setVisible(false);
        return field;
    }

    /** Every craft widget is created hidden and is switched on by updateCraftWidgets when its stage opens. */
    private void initCraftWidgets() {
        // Drawn from the foreground layer, which is already translated by guiLeft/guiTop (GuiContainer:100-134).
        craftAmount = new GuiTextField(fontRendererObj, CraftPanel.CRAFT_X + 28, CraftPanel.CRAFT_Y + 24, 61, 12);
        craftAmount.setMaxStringLength(10);
        craftAmount.setText("1");
        String[] steps = {"+1", "+10", "+100", "+1000"};
        int[] widths = {22, 26, 32, 38};
        int[] offsets = {6, 30, 58, 92};
        for (int i = 0; i < 4; i++) {
            plus[i] = craftButton(22 + i, CraftPanel.CRAFT_X + offsets[i], CraftPanel.CRAFT_Y + 44, widths[i], 18, steps[i]);
            minus[i] = craftButton(26 + i, CraftPanel.CRAFT_X + offsets[i], CraftPanel.CRAFT_Y + 64, widths[i], 18, "-" + steps[i].substring(1));
        }
        craftOk = craftButton(20, CraftPanel.CRAFT_X + 134, CraftPanel.CRAFT_Y + 44, 38, 18, tr("amount_ok"));
        craftCancel = craftButton(21, CraftPanel.CRAFT_X + 134, CraftPanel.CRAFT_Y + 64, 38, 18, tr("cancel"));
        for (int i = 0; i < CraftPanel.CPU_ROWS; i++)
            cpuRow[i] = craftButton(30 + i, CraftPanel.CONFIRM_X + 6,
                    CraftPanel.CONFIRM_Y + CraftPanel.CPU_ROW_Y + i * CraftPanel.CPU_ROW_STEP,
                    CraftPanel.CONFIRM_WIDTH - 12, CraftPanel.CPU_ROW_HEIGHT, "");
        craftAuto = craftButton(35, CraftPanel.CONFIRM_X + 8, CraftPanel.CONFIRM_Y + CraftPanel.CONFIRM_BUTTON_Y, 78, 18, tr("cpu_auto"));
        craftStart = craftButton(36, CraftPanel.CONFIRM_X + 94, CraftPanel.CONFIRM_Y + CraftPanel.CONFIRM_BUTTON_Y, 104, 18, tr("craft_start"));
        craftCancelConfirm = craftButton(37, CraftPanel.CONFIRM_X + 206, CraftPanel.CONFIRM_Y + CraftPanel.CONFIRM_BUTTON_Y, 78, 18, tr("cancel"));
        // W31: the two plan dependent buttons. They never show at the same time - a missing list means the order needs
        // material, an empty one means the patterns can be optimized.
        craftBookmark = craftButton(45, CraftPanel.CONFIRM_ACTION_X, CraftPanel.CONFIRM_ACTION_Y, 90, 16, tr("missing_bookmark"));
        craftOptimize = craftButton(46, CraftPanel.CONFIRM_ACTION_X, CraftPanel.CONFIRM_ACTION_Y, 90, 16, tr("optimize"));
        // W34: paging arrows. The plan arrows ask the server for the next page (it only ships the visible one); the
        // alert arrows only move a cursor, because the whole ring of notices is already in the snapshot.
        craftPrev = craftButton(47, CraftPanel.CONFIRM_X + 250, CraftPanel.CONFIRM_Y + CraftPanel.PLAN_CRAFT_Y - 1, 14, 9, "<");
        craftNext = craftButton(48, CraftPanel.CONFIRM_X + 266, CraftPanel.CONFIRM_Y + CraftPanel.PLAN_CRAFT_Y - 1, 14, 9, ">");
        storedPrev = craftButton(49, CraftPanel.CONFIRM_X + 250, CraftPanel.CONFIRM_Y + CraftPanel.PLAN_STORED_Y - 1, 14, 9, "<");
        storedNext = craftButton(50, CraftPanel.CONFIRM_X + 266, CraftPanel.CONFIRM_Y + CraftPanel.PLAN_STORED_Y - 1, 14, 9, ">");
        noticePrev = craftButton(51, CraftPanel.CONFIRM_X + 284, CraftPanel.CONFIRM_Y + CraftPanel.NOTICE_Y, 14, 9, "<");
        noticeNext = craftButton(52, CraftPanel.CONFIRM_X + 298, CraftPanel.CONFIRM_Y + CraftPanel.NOTICE_Y, 14, 9, ">");
        // P2-F: the one entry of the panel (id 87, the first free number after the P2-E switch at 86). It owns the free
        // band of the encoder title line - the encoder's own panel covers x 176..496 y 4..126 and its first control is
        // the NC row at y 30, so 456..496 x 4..22 held nothing but background. A base button, so the modal rule that
        // hides every base button while the panel is open hides this one too: the panel is closed with Cancel/Escape,
        // exactly as the order panel always was, and no second way in exists.
        tool(87, CraftPanel.STATUS_X, CraftPanel.STATUS_Y, CraftPanel.STATUS_WIDTH, tr("status_button"));
        craftAmount.setVisible(false);
    }

    /**
     * W31 feature 4 controls. The clear button is AE2's own CLOSE sprite (GuiImgButton.java:376-379 registers
     * ActionItems.CLOSE as icon 6 of AE2's states.png), so no texture of ours is added; the factors are text buttons.
     */
    private void initEncoderTools() {
        // A resize rebuilds every widget, so an open factor panel is closed with the widgets it belonged to.
        nxOpen = false;
        factor = new GuiTextField(fontRendererObj, EncoderPanel.NX_X + 6, EncoderPanel.NX_Y + 18, 62, 16);
        factor.setMaxStringLength(10);
        factor.setText("2");
        factor.setVisible(false);
        GuiImgButton clear = new GuiImgButton(guiLeft + EncoderPanel.TOOLS_X, guiTop + EncoderPanel.TOOLS_Y,
                Settings.ACTIONS, ActionItems.CLOSE);
        clear.id = 40;
        base.add(clear);
        buttonList.add(clear);
        tool(41, EncoderPanel.TOOLS_X + 20, EncoderPanel.TOOLS_Y, 28, trf("multiply_x", "2"));
        tool(42, EncoderPanel.TOOLS_X, EncoderPanel.TOOLS_Y + 18, 22, trf("multiply_x", "3"));
        tool(43, EncoderPanel.TOOLS_X + 24, EncoderPanel.TOOLS_Y + 18, 22, trf("multiply_x", "5"));
        tool(44, EncoderPanel.TOOLS_X, EncoderPanel.TOOLS_Y + 36, 46, tr("nx"));
        // P2-CD batch controls (ids 80..83) at the rectangles FIXPLACE3 fixes: "轮换" and "=1" one under the other in
        // the free column left of the grid (180..228, y 104..142), "替换" and "可替" in the 14 pixel seam between the NC
        // encode button and the two encoding switches (y 72..86). Every geometry number lives in EncoderPanel and is
        // used here only, so the buttons, their hover plates and their state marks cannot drift apart. The two
        // encoding switches (84, 85) keep the band under that seam (y 86..102).
        button(80, EncoderPanel.ROTATE_X, EncoderPanel.ROTATE_Y, EncoderPanel.ROTATE_WIDTH,
                EncoderPanel.ROTATE_HEIGHT, tr("rotate_outputs"));
        button(81, EncoderPanel.REDUCE_X, EncoderPanel.REDUCE_Y, EncoderPanel.REDUCE_WIDTH,
                EncoderPanel.REDUCE_HEIGHT, "=1");
        // The two attribute flags: labelled buttons whose 4x4 state mark EncoderPanel paints into their left padding.
        // Ids, click routing and the mark are the ones the row always had; only the rectangles moved.
        button(82, EncoderPanel.ATTR_SUBSTITUTE_X, EncoderPanel.ATTR_Y, EncoderPanel.ATTR_SUBSTITUTE_WIDTH,
                EncoderPanel.ATTR_HEIGHT, tr("attr_substitute"));
        button(83, EncoderPanel.ATTR_BESUBSTITUTE_X, EncoderPanel.ATTR_Y, EncoderPanel.ATTR_BESUBSTITUTE_WIDTH,
                EncoderPanel.ATTR_HEIGHT, tr("attr_besubstitute"));
        swMerge = tool(84, EncoderPanel.MERGE_X, EncoderPanel.OPTION_Y, EncoderPanel.OPTION_WIDTH, "");
        swCycle = tool(85, EncoderPanel.CYCLE_X, EncoderPanel.OPTION_Y, EncoderPanel.OPTION_WIDTH, "");
        // P2-E: the hot-ingot switch, in the free strip right of the NC encode button (x 414..476, y 54..70). The
        // option band of the two rounds before is full, and this strip held nothing but background.
        swHot = button(86, EncoderPanel.HOT_X, EncoderPanel.HOT_Y,
                EncoderPanel.HOT_WIDTH, 16, "");
        // 3x3 手摆格的语义开关：紧接 swInvert（378..438）之后，取 442..490，与编码按钮行的右边界对齐。
        swCraftMode = button(92, EncoderPanel.CRAFT_MODE_X, EncoderPanel.CRAFT_MODE_Y,
                EncoderPanel.CRAFT_MODE_WIDTH, 16, "");
        // AE2FC alignment: the two switches of the title band, written through the same one path as the eight above.
        swPriority = tool(88, EncoderPanel.PRIORITY_X, EncoderPanel.SWITCH_Y, EncoderPanel.SWITCH_WIDTH, "");
        swInvert = tool(89, EncoderPanel.INVERT_X, EncoderPanel.SWITCH_Y, EncoderPanel.SWITCH_WIDTH, "");
    }

    /** Base tool button: suppressed by the modal panels like every other button of the tracked list. */
    private GuiButton tool(int id, int x, int y, int width, String text) {
        return button(id, x, y, width, 16, text);
    }

    /** The same base button at any size: the batch and attribute buttons of P2-CD are 18 and 14 pixels tall. */
    private GuiButton button(int id, int x, int y, int width, int height, String text) {
        GuiButton button = new GuiButton(id, guiLeft + x, guiTop + y, width, height, text);
        base.add(button);
        buttonList.add(button);
        return button;
    }

    /**
     * W43 interface controls of the selected interface: locate it, rename it, and the four sample multipliers. The four
     * signs are the encoding ae2thing uses - +1 doubles every pattern, +3 makes it eight times as many, -1 halves and
     * -3 divides by eight (TerminalContainer.multiplyPatterns reads the signed count).
     */
    private void initInterfaceTools() {
        tool(53, InterfacePanel.LOCATE_X, InterfacePanel.CONTROL_Y, InterfacePanel.CONTROL_WIDTH, tr("locate"));
        tool(54, InterfacePanel.RENAME_X, InterfacePanel.CONTROL_Y, InterfacePanel.CONTROL_WIDTH, tr("rename"));
        tool(55, InterfacePanel.SCALE_X, InterfacePanel.SCALE_Y, InterfacePanel.SCALE_WIDTH, trf("multiply_x", "2"));
        tool(56, InterfacePanel.SCALE_X + InterfacePanel.SCALE_STEP, InterfacePanel.SCALE_Y,
                InterfacePanel.SCALE_WIDTH, trf("multiply_x", "8"));
        tool(57, InterfacePanel.SCALE_X + 2 * InterfacePanel.SCALE_STEP, InterfacePanel.SCALE_Y,
                InterfacePanel.SCALE_WIDTH, trf("divide_x", "2"));
        tool(58, InterfacePanel.SCALE_X + 3 * InterfacePanel.SCALE_STEP, InterfacePanel.SCALE_Y,
                InterfacePanel.SCALE_WIDTH, trf("divide_x", "8"));
        // W48: the mode toggle and the two filter chips of the network view. The toggle sits in the 22 pixels the title
        // gives up in front of the locate button, the two chips on the rectangle of the interface paging buttons (14,
        // 15), which the network view hides - both are drawn in the title band and the paging band the selector already
        // owns, so no other coordinate of the window changed.
        modeButton = tool(62, InterfacePanel.MODE_X, InterfacePanel.MODE_Y, InterfacePanel.MODE_WIDTH,
                tr("mode_search"));
        emptyFilter = tool(63, InterfacePanel.FILTER_X, InterfacePanel.FILTER_Y, InterfacePanel.FILTER_WIDTH,
                tr("filter_empty"));
        brokenFilter = tool(64, InterfacePanel.FILTER_X + InterfacePanel.FILTER_STEP, InterfacePanel.FILTER_Y,
                InterfacePanel.FILTER_WIDTH, tr("filter_broken"));
        // A2: the delivery button of the browser. It owns the free rectangle under the browser and right of the player
        // inventory, so it sits beside the interface it delivers into and no existing coordinate moved.
        uploadButton = tool(68, InterfacePanel.UPLOAD_X, InterfacePanel.UPLOAD_Y, InterfacePanel.UPLOAD_WIDTH,
                tr("upload"));
        // P2-B1: the three in-row buttons, in the rest of the same free band (y 386..438) under the delivery button.
        // Their labels are constant, so they are written once here instead of once per frame like the sort labels.
        rowUpload = tool(69, InterfacePanel.ROW_X, InterfacePanel.ROW_UPLOAD_Y, InterfacePanel.ROW_WIDTH,
                tr("row_upload"));
        rowOpen = tool(70, InterfacePanel.ROW_X, InterfacePanel.ROW_OPEN_Y, InterfacePanel.ROW_WIDTH, tr("row_open"));
        rowHighlight = tool(71, InterfacePanel.ROW_X, InterfacePanel.ROW_HIGHLIGHT_Y, InterfacePanel.ROW_WIDTH,
                tr("row_highlight"));
        // P2-B2: the four management switches, in the right hand column the four buttons above give up by taking 76
        // pixels instead of 156. That column (x 420..498) held nothing before this round, so no existing coordinate of
        // the window moved, and every one of the four labels still fits in 78 pixels.
        swUpload = tool(72, InterfacePanel.SWITCH_X, InterfacePanel.SWITCH_UPLOAD_Y, InterfacePanel.SWITCH_WIDTH, "");
        swDisplay = tool(73, InterfacePanel.SWITCH_X, InterfacePanel.SWITCH_DISPLAY_Y, InterfacePanel.SWITCH_WIDTH, "");
        swSlots = tool(74, InterfacePanel.SWITCH_X, InterfacePanel.SWITCH_SLOTS_Y, InterfacePanel.SWITCH_WIDTH, "");
        swSearch = tool(75, InterfacePanel.SWITCH_X, InterfacePanel.SWITCH_SEARCH_Y, InterfacePanel.SWITCH_WIDTH, "");
        // P2-B2: the mapping board. It owns the cache band while the management area is expanded - which is what that
        // switch already meant, the cache is folded away rather than lost - so it stays hidden until then and a folded
        // terminal looks exactly as it did before this round.
        mapAdd = tool(76, InterfacePanel.MAP_ADD_X, InterfacePanel.MAP_BUTTON_Y, InterfacePanel.MAP_BUTTON_WIDTH,
                tr("map_add"));
        mapRemove = tool(77, InterfacePanel.MAP_REMOVE_X, InterfacePanel.MAP_BUTTON_Y, InterfacePanel.MAP_BUTTON_WIDTH,
                tr("map_remove"));
        mapReload = tool(78, InterfacePanel.MAP_RELOAD_X, InterfacePanel.MAP_BUTTON_Y, InterfacePanel.MAP_BUTTON_WIDTH,
                tr("map_reload"));
        mapCancel = tool(79, InterfacePanel.MAP_CANCEL_X, InterfacePanel.MAP_BUTTON_Y, InterfacePanel.MAP_BUTTON_WIDTH,
                tr("map_cancel"));
    }

    /** W43 storage controls: the three labels are the values of the snapshot, written by updateCraftWidgets. */
    private void initStorageTools() {
        sortByButton = tool(59, StoragePanel.SORT_KEY_X, StoragePanel.SORT_Y, StoragePanel.SORT_WIDTH, "");
        sortDirButton = tool(60, StoragePanel.SORT_DIR_X, StoragePanel.SORT_Y, StoragePanel.SORT_WIDTH, "");
        filterButton = tool(61, StoragePanel.FILTER_X, StoragePanel.SORT_Y, StoragePanel.SORT_WIDTH, "");
    }

    /** W59: the pager of the cache area and the one management switch button this round ships. */
    private void initCacheTools() {
        cachePrev = tool(65, CachePanel.PREV_X, CachePanel.PAGER_Y, CachePanel.PAGER_WIDTH, "<");
        cacheNext = tool(66, CachePanel.NEXT_X, CachePanel.PAGER_Y, CachePanel.PAGER_WIDTH, ">");
        cacheExpand = tool(67, CachePanel.EXPAND_X, CachePanel.EXPAND_Y, CachePanel.EXPAND_WIDTH, "");
    }

    private GuiButton craftButton(int id, int x, int y, int width, int height, String text) {
        GuiButton button = new GuiButton(id, guiLeft + x, guiTop + y, width, height, text);
        button.visible = false;
        buttonList.add(button);
        return button;
    }

    private GuiButton add(int id, int x, int y, int width, String text) {
        GuiButton button = new GuiButton(id, guiLeft + x, guiTop + y, width, 18, text);
        base.add(button);
        buttonList.add(button);
        return button;
    }

    /** The button a pager id was built as, so the invert pass can move a strip without rebuilding the widget. */
    private GuiButton pageButton(int id) {
        for (GuiButton button : base) if (button.id == id) return button;
        return null;
    }

    /**
     * How many client ticks the buffered placement may wait for the acknowledgement. The server answers in the tick it
     * reads the request, so the snapshot is normally here two ticks later; the budget only has to outlast a laggy
     * server, never to be long enough to matter.
     */
    private static final int FLUID_ACK_TICKS = 40;

    private boolean waitingForFluid;
    private int expectedFluidAck;
    private int fluidAckDeadline;
    private net.minecraft.inventory.Slot pendingPlacement;
    private int placementButton;

    /**
     * A fluid row clicked with a container on the cursor is answered by the server alone: the conversion writes the
     * stored fluid and the cursor, and the client can predict neither. That is also why this one gesture must not be
     * predicted afterwards - a click that lands while the cursor still holds the unconverted stack makes the two sides
     * disagree about {@code slotClick}'s answer, and NetHandlerPlayServer answers a disagreement by dropping every
     * click of the window (see {@link TerminalContainer#transferStackInSlot}, which documents the same branch). The
     * window therefore stays quiet until {@code fluidClickAck} says the cursor and the slots are the server's again.
     */
    void sendFluidClick(int action, int index, boolean batch) {
        if (waitingForFluid) return;
        waitingForFluid = true;
        expectedFluidAck++;
        // The acknowledgement is not the only way out of the wait: the server drops an action from a player it can no
        // longer interact with without answering it, and a window that waited for that answer forever would swallow
        // every click of its own inventory for the rest of the session. The budget ends the wait and the buffered
        // click is dropped rather than replayed, because a placement replayed against an unconfirmed cursor is exactly
        // the prediction this wait exists to avoid.
        fluidAckDeadline = FLUID_ACK_TICKS;
        send(action, index, (batch ? "all:" : "one:") + expectedFluidAck);
    }

    @Override protected void handleMouseClick(net.minecraft.inventory.Slot slot, int slotId, int button, int mode) {
        if (waitingForFluid) {
            // One gesture survives the wait: placing the converted stack into the player's own bag, which is the
            // gesture the row click was made for. Every other click of the window is dropped - a lost click costs one
            // repetition, a mispredicted one costs the whole window.
            if (pendingPlacement == null && mode == 0 && slot != null && slot.inventory == mc.thePlayer.inventory) {
                pendingPlacement = slot;
                placementButton = button;
            }
            return;
        }
        super.handleMouseClick(slot, slotId, button, mode);
    }

    void send(int action, int index, String text) {
        AENetwork.channel.sendToServer(new AENetwork.Action(container.windowId, action, index,
                container.clientSnapshot.getInteger("version"), text));
    }

    /** The button list of GuiContainer, for the modal panels whose only clickable content is buttons and a field. */
    void rawClick(int mx, int my, int button) {
        super.mouseClicked(mx, my, button);
    }

    @Override protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case 1: send(1, -1, ""); break; case 2: send(1, 1, ""); break;
            case 3: send(2, -1, ""); break; case 4: send(2, 1, ""); break;
            case 6: encoder.sendEncode(true); break; case 7: encoder.sendEncode(false); break;
            case 8: send(14, -1, ""); break; case 9: send(14, 1, ""); break;
            case 10: send(15, -1, ""); break; case 11: send(15, 1, ""); break;
            case 12: interfaces.pageStep(-1); break; case 13: interfaces.pageStep(1); break;
            case 14: send(TerminalContainer.ACTION_SELECT_INTERFACE, -1, ""); break;
            case 15: send(TerminalContainer.ACTION_SELECT_INTERFACE, 1, ""); break;
            case 16: send(TerminalContainer.ACTION_REFILL_BLANKS, 0, ""); break;
            case 17: encoder.submitPanel(); break;
            case 20: craft.confirmCraftAmount(); break;
            case 21: craft.closeCraft(); break;
            case 22: case 23: case 24: case 25: craft.bump(true, button.id - 22); break;
            case 26: case 27: case 28: case 29: craft.bump(false, button.id - 26); break;
            case 30: case 31: case 32: case 33: case 34: craftCpu = cpuOffset + (button.id - 30); break;
            case 35: craftCpu = -1; break;
            case 36: craft.startCraft(); break;
            case 37: craft.closeCraft(); break;
            case 40: send(TerminalContainer.ACTION_ENCODER_CLEAR, 0, ""); break;
            case 41: encoder.sendFactor(2); break;
            case 42: encoder.sendFactor(3); break;
            case 43: encoder.sendFactor(5); break;
            case 44: encoder.openNx(); break;
            case 45: craft.bookmarkMissing(); break;
            case 46: send(TerminalContainer.ACTION_OPTIMIZE_PATTERNS, 0, ""); break;
            case 47: send(TerminalContainer.ACTION_PLAN_PAGE, -1, "c"); break;
            case 48: send(TerminalContainer.ACTION_PLAN_PAGE, 1, "c"); break;
            case 49: send(TerminalContainer.ACTION_PLAN_PAGE, -1, "s"); break;
            case 50: send(TerminalContainer.ACTION_PLAN_PAGE, 1, "s"); break;
            case 51: noticeOffset = Math.max(0, noticeOffset - 1); break;
            case 52: noticeOffset = Math.min(craft.noticePages() - 1, noticeOffset + 1); break;
            case 53: interfaces.locate(); break;
            case 54: interfaces.openRename(); break;
            case 55: interfaces.multiply(1); break;
            case 56: interfaces.multiply(3); break;
            case 57: interfaces.multiply(-1); break;
            case 58: interfaces.multiply(-3); break;
            case 59: storage.cycleSortBy(); break;
            case 60: storage.cycleSortDir(); break;
            case 61: storage.cycleTypeFilter(); break;
            case 62: interfaces.toggleMode(); break;
            case 63: interfaces.toggleFilter(true); break;
            case 64: interfaces.toggleFilter(false); break;
            case 65: send(TerminalContainer.ACTION_CACHE_PAGE, -1, ""); break;
            case 66: send(TerminalContainer.ACTION_CACHE_PAGE, 1, ""); break;
            // The one switch button of W59: the server writes the value and the snapshot brings it back, so the label
            // below is the state the server holds and never the one this click assumed.
            case 67: send(TerminalContainer.ACTION_MANAGEMENT_SETTING, cache.folded() ? 0 : 1,
                    TerminalContainer.settingKey(TerminalContainer.SW_EXPANDED)); break;
            // A2: one click, one request. Which slot it names and whether the delivery is possible at all is the
            // server's answer, not this click's guess.
            case 68: interfaces.upload(); break;
            // P2-B1: the three in-row buttons of the interface header. Each one names the interface it belongs to, so
            // none of them depends on what the selection says by the time the packet is executed.
            case 69: interfaces.uploadToInterface(); break;
            case 70: interfaces.openInterface(); break;
            case 71: interfaces.highlightInterface(); break;
            // P2-B2: the four management switches. Each click reads the value the snapshot holds and asks the server
            // for the next one, so a button can never cycle away from the state the terminal is really in.
            case 72: cycleSetting(TerminalContainer.SW_UPLOAD); break;
            case 73: cycleSetting(TerminalContainer.SW_DISPLAY); break;
            case 74: cycleSetting(TerminalContainer.SW_SLOTS); break;
            case 75: cycleSetting(TerminalContainer.SW_SEARCH); break;
            // P2-B2: the mapping board. Adding and removing are the two existing actions (50/51) and carry no key of
            // their own - the key is the mirrored field - while reloading and clearing are client gestures and send
            // nothing at all.
            case 76: interfaces.mapPut(); break;
            case 77: interfaces.mapRemove(); break;
            case 78: interfaces.mapReload(); break;
            case 79: interfaces.mapClear(); break;
            // P2-CD: the two batch tools and the two attribute dots of the encoder. The dots send the value they mean
            // rather than a "toggle", so a client whose snapshot is a tick behind still writes what it shows.
            case 80: send(TerminalContainer.ACTION_OUTPUT_ROTATE, 0, ""); break;
            case 81: send(TerminalContainer.ACTION_REDUCE_RATIO, 0, ""); break;
            case 82: send(TerminalContainer.ACTION_ENCODER_ATTR, TerminalContainer.ATTR_SUBSTITUTE,
                    attr(TerminalContainer.ATTR_SUBSTITUTE) ? "0" : "1"); break;
            case 83: send(TerminalContainer.ACTION_ENCODER_ATTR, TerminalContainer.ATTR_BE_SUBSTITUTE,
                    attr(TerminalContainer.ATTR_BE_SUBSTITUTE) ? "0" : "1"); break;
            // The two encoding options are written by the same action as the four management switches: the server
            // writes the host and the snapshot brings the value back, so no panel keeps a second copy of either.
            case 84: cycleSetting(TerminalContainer.SW_MERGE); break;
            case 85: cycleSetting(TerminalContainer.SW_CYCLE); break;
            // P2-E: the hot-ingot switch, written through the same one path as the seven switches above.
            case 86: cycleSetting(TerminalContainer.SW_HOT_INGOT); break;
            // AE2FC alignment: the prioritize switch is the same ordinary setting write, and Shift on it is the "sort
            // now" gesture the reference mod binds to its value 2 (CPacketFluidPatternTermBtns:148-153): the switch says
            // which order a sort produces, the Shift click produces it.
            case 88:
                if (GuiScreen.isShiftKeyDown()) send(TerminalContainer.ACTION_ENCODER_PRIORITIZE, 0, "");
                else cycleSetting(TerminalContainer.SW_PRIORITIZE);
                break;
            case 89: cycleSetting(TerminalContainer.SW_INVERTED); break;
            // 3x3 手摆格的语义开关。和上面八个开关走同一条写入路径：服务端写、快照带回，面板不留第二份副本。
            case 92: cycleSetting(TerminalContainer.SW_CRAFT_MODE); break;
            // The two material bookmarks act on the column and write NEI's own panel, so they are answered here and
            // never sent to the server.
            case 90: encoder.bookmarkMaterials(false); break;
            case 91: encoder.bookmarkMaterials(true); break;
            // P2-F: the toggle of the one panel. A request, not a local flag: the server decides the mode, and while an
            // order is pending it refuses the toggle instead of reopening the panel on a face the click never saw.
            case 87: send(TerminalContainer.ACTION_CRAFT_STATUS, 0, ""); break;
            default: break;
        }
    }

    /**
     * P2-B2: one click of a management switch - the value after the one the snapshot holds, inside the range the server
     * accepts. The value is read from the snapshot rather than kept here, which is why the label under the cursor and
     * the value in the host cannot drift apart.
     */
    private void cycleSetting(int index) {
        int max = TerminalContainer.settingMax(index);
        int value = container.clientSnapshot.getInteger(TerminalContainer.settingKey(index));
        int next = (Math.max(0, Math.min(max, value)) + 1) % (max + 1);
        send(TerminalContainer.ACTION_MANAGEMENT_SETTING, next, TerminalContainer.settingKey(index));
    }

    /**
     * P2-CD: one switch of the encoder column as a label - "%s" filled with on/off, exactly the way the four switches
     * of the interface browser are labelled (InterfacePanel.updateSwitches). The value is the snapshot's, never a
     * field of this class.
     */
    private String switchLabel(String key, int index) {
        int value = container.clientSnapshot.getInteger(TerminalContainer.settingKey(index));
        return trf(key, tr(value != 0 ? "sw_on" : "sw_off"));
    }

    /** P2-CD: one attribute flag of the editor as the snapshot carries it; the two radio dots draw from it. */
    boolean attr(int index) {
        return container.clientSnapshot.getBoolean(index == TerminalContainer.ATTR_SUBSTITUTE
                ? "substitute" : "beSubstitute");
    }

    /** Opens the pattern rename field for one persistent index (slot 10 or a cache cell). */
    void openPatternRename(int index) {
        patternRenameIndex = index;
        patternRename.setText("");
        patternRename.setFocused(true);
        search.setFocused(false);
    }

    void closePatternRename() {
        patternRenameIndex = -1;
        patternRename.setFocused(false);
    }

    /** Enter in the field: the server writes the display name onto the pattern and answers with a chat line. */
    private void submitPatternRename() {
        String text = patternRename.getText().trim();
        send(TerminalContainer.ACTION_RENAME_PATTERN, patternRenameIndex, text);
        closePatternRename();
    }

    @Override protected void keyTyped(char typed, int key) {
        // The pattern rename field owns the keyboard while it is open, before every other panel: it is the one modal
        // that is opened by a click on a real slot.
        if (patternRenameIndex >= 0) {
            if (key == 28) {
                submitPatternRename();
                return;
            }
            if (key == 1) {
                closePatternRename();
                return;
            }
            patternRename.textboxKeyTyped(typed, key);
            return;
        }
        // Modal owners first, in the order the old condition chain used: the factor panel, the two craft panels, the
        // typed amount of a ghost slot, the rename dialog of the interface browser, then the search field.
        if (encoder.keyTyped(typed, key)) return;
        if (craft.keyTyped(typed, key)) return;
        // W43: after both modals above, which keep the keyboard while they are open, and before the search field, whose
        // focus the click on the rename button has already dropped (StoragePanel calls GuiTextField.mouseClicked first).
        if (interfaces.keyTyped(typed, key)) return;
        if (storage.keyTyped(typed, key)) return;
        super.keyTyped(typed, key);
    }

    @Override public void drawScreen(int mx, int my, float partial) {
        // Visibility and the CPU labels are recomputed before the button list is drawn and before any click.
        updateCraftWidgets();
        super.drawScreen(mx, my, partial);
    }

    /**
     * W46: the one hook that runs every client tick outside of rendering (Minecraft:1748-1752), so a window that closes
     * itself - the teleport request of the interface browser - closes here and not in a draw call. super is not
     * optional: GuiContainer overrides this to close the window of a dead player (GuiContainer:746-754).
     */
    @Override public void updateScreen() {
        super.updateScreen();
        if (waitingForFluid) {
            // "at least", not "exactly": the counter only ever grows, so a snapshot that already carries a later
            // acknowledgement releases the wait instead of stranding it on a number that will never come back.
            if (container.clientSnapshot.getInteger("fluidClickAck") == expectedFluidAck) {
                waitingForFluid = false;
                if (pendingPlacement != null) {
                    // Only now: the cursor and the slots the server wrote arrived with (and before) this snapshot, so
                    // the client's own prediction of the click is the server's.
                    super.handleMouseClick(pendingPlacement, pendingPlacement.slotNumber, placementButton, 0);
                    pendingPlacement = null;
                }
            } else if (--fluidAckDeadline <= 0) {
                waitingForFluid = false;
                pendingPlacement = null;
            }
        }
        search.updateCursorCounter();
        amount.updateCursorCounter();
        factor.updateCursorCounter();
        rename.updateCursorCounter();
        craftAmount.updateCursorCounter();
        iName.updateCursorCounter();
        iInput.updateCursorCounter();
        iOutput.updateCursorCounter();
        mapKey.updateCursorCounter();
        interfaces.tickClose();
        // W59: the client never decides which page of the cache area is open; it applies the one the snapshot names,
        // which is also what moves the visible slots, and only when it moved.
        container.syncCache(cache.page(), cache.folded());
    }

    int craftState() { return container.clientSnapshot.getInteger("craftState"); }

    /**
     * P2-F: the mode of the one craft panel as the server shipped it ({@code panelMode}). Nothing on this side derives
     * it: whether an order is waiting is the server's answer ({@link TerminalContainer#refresh}), and a client that
     * guessed would be one snapshot behind the order it is looking at.
     */
    int panelMode() { return container.clientSnapshot.getInteger("panelMode"); }

    /** True while the panel shows the crafting status face instead of an order ({@link TerminalContainer#PANEL_STATUS}). */
    boolean statusMode() { return panelMode() == TerminalContainer.PANEL_STATUS; }

    /**
     * W48: true while a modal of this window owns the input - the factor panel, the rename dialog or a craft panel in
     * its confirm stage (the typed amount panel of a ghost slot is not modal, its click chain is). The base button list
     * and the new controls of the interface browser share this one answer, so neither can appear over a modal.
     */
    boolean modalOpen() { return nxOpen || renameOpen || craftPanelOpen(); }

    /**
     * True while one of the craft panels owns the input, whichever stage it is in. P2-F adds the status face of the
     * same panel here and nowhere else: the modal rule, the wheel dispatch and the panel's own draw calls all read this
     * one answer, so the new face cannot open a second rectangle or leave the button list clickable behind it.
     */
    boolean craftPanelOpen() { return craftIndex >= 0 || craftState() > 0 || statusMode(); }

    static boolean inside(int x, int y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    /** Stage 2 is server owned: the panel appears with the snapshot and disappears when the order settles. */
    private void updateCraftWidgets() {
        if (craftState() > 0) craftIndex = -1;
        // P2-F: the status face has no order, so "no craftState" no longer means "no panel": the two cursors that drive
        // the face it shares (the CPU band and the alert strip) are only reset when the panel is really closed.
        if (craftState() == 0 && !statusMode()) { craftCpu = -1; cpuOffset = 0; noticeOffset = 0; }
        // A server pushed order would be painted under a modal that swallows every click, so the rename dialog steps
        // aside instead of trapping the player: the button list is drawn over the background layer (GuiContainer:98).
        if (renameOpen && craftPanelOpen()) interfaces.closeRename();
        boolean amountOpen = craftIndex >= 0;
        boolean ready = craftState() == CraftConfirm.STATE_CONFIRM;
        boolean confirmOpen = !amountOpen && craftState() > 0;
        // P2-F: the status face shows the same CPU band and the same alert strip, so the two cursors and the rows below
        // follow whichever face is on screen. The buttons of the order itself (start, auto, plan arrows, bookmark)
        // stay bound to confirmOpen: they have no meaning without an order to confirm.
        boolean statusOpen = !amountOpen && statusMode();
        // Modal: every base button is off while the confirm panel is open, so none of them is painted over the panel
        // (GuiContainer paints the button list at :98, after this panel's background rectangle at :93) and none of
        // them can be clicked through it, since :mouseClicked hands clicks to the button list only inside the panel.
        for (GuiButton button : base) {
            button.visible = !modalOpen() && !craftPanelOpen();
            if (button.id == 17) button.visible = button.visible && panelIndex >= 0;
            // One storage page now: every pager id reads the same page, and the parked pair (1, 2) is invisible anyway.
            if (button.id >= 1 && button.id <= 4) {
                int page = container.clientSnapshot.getInteger("itemPage");
                int pages = Math.max(1, container.clientSnapshot.getInteger("itemPages"));
                button.enabled = button.id % 2 == 1 ? page > 0 : page + 1 < pages;
                if (button.id <= 2) button.visible = false;
            }
        }
        // W43: the three sort buttons carry the value the server holds, not the one that was last clicked.
        sortByButton.displayString = storage.sortByLabel();
        sortDirButton.displayString = storage.sortDirLabel();
        filterButton.displayString = storage.filterLabel();
        // P2-CD: the two encoding options of the encoder column, labelled from the snapshot like the four above.
        swMerge.displayString = switchLabel("sw_merge", TerminalContainer.SW_MERGE);
        swCycle.displayString = switchLabel("sw_cycle", TerminalContainer.SW_CYCLE);
        swHot.displayString = switchLabel("sw_hot_ingot", TerminalContainer.SW_HOT_INGOT);
        // AE2FC alignment: the two switches of the encoder title band, labelled the same way.
        swPriority.displayString = switchLabel("sw_prioritize", TerminalContainer.SW_PRIORITIZE);
        swInvert.displayString = switchLabel("sw_invert", TerminalContainer.SW_INVERTED);
        swCraftMode.displayString = switchLabel("sw_craft_mode", TerminalContainer.SW_CRAFT_MODE);
        // Invert: the two pager strips follow the regions they step. The buttons were built at the straight layout, so
        // this pass is what puts them on the right band (and the wheel bands of EncoderPanel ask the same two getters).
        int inArrows = guiTop + encoder.inputArrowsY(), outArrows = guiTop + encoder.outputArrowsY();
        if (pageInPrev != null) pageInPrev.yPosition = inArrows;
        if (pageInNext != null) pageInNext.yPosition = inArrows;
        if (pageOutPrev != null) pageOutPrev.yPosition = outArrows;
        if (pageOutNext != null) pageOutNext.yPosition = outArrows;
        // AE2FC alignment: the tools that only mean something for a processing pattern step aside when the last encode
        // was a crafting one (the reference mod hides its double and combine buttons on exactly that answer,
        // FCGuiEncodeTerminal:140-152). A snapshot without the field is the state before the server answered once, which
        // is the straight layout's answer: everything shows until the terminal has really encoded something.
        boolean processing = !container.clientSnapshot.hasKey("encodeMode")
                || container.clientSnapshot.getInteger("encodeMode") != TerminalContainer.MODE_CRAFTING;
        for (GuiButton button : base)
            if (button.id == 80 || button.id == 81) button.visible = button.visible && processing;
        swPriority.visible = swPriority.visible && processing;
        // W59: the cache pager mirrors the page and the count the server shipped, and the one switch button shows the
        // folded state the snapshot holds. A folded area has no visible row left to page, so the arrows step aside.
        boolean folded = cache.folded();
        cachePrev.visible = cachePrev.visible && !folded && cache.pages() > 1;
        cacheNext.visible = cacheNext.visible && !folded && cache.pages() > 1;
        cachePrev.enabled = cache.page() > 0;
        cacheNext.enabled = cache.page() + 1 < cache.pages();
        // The label names what the next click does: a folded area offers to fold the management area back.
        cacheExpand.displayString = tr(folded ? "expand_off" : "expand_on");
        // P2-B2: and it moves with the band it belongs to. While the board owns it the three resolved rows sit where the
        // button used to be, so it steps up onto the board's title line; unfolded it is exactly where W59 put it.
        cacheExpand.yPosition = guiTop + (folded ? CachePanel.BOARD_EXPAND_Y : CachePanel.EXPAND_Y);
        // P2-B2: the mapping board owns that band while the management area is expanded, so its four buttons and its
        // key field appear with it. They are base buttons, so the modal rule of the loop above already hides them.
        mapAdd.visible = mapAdd.visible && folded;
        mapRemove.visible = mapRemove.visible && folded;
        mapReload.visible = mapReload.visible && folded;
        mapCancel.visible = mapCancel.visible && folded;
        mapKey.setVisible(folded && !modalOpen() && !craftPanelOpen());
        craftAmount.setVisible(amountOpen);
        if (amountOpen && !craftAmount.isFocused()) craftAmount.setFocused(true);
        for (int i = 0; i < 4; i++) { plus[i].visible = amountOpen; minus[i].visible = amountOpen; }
        craftOk.visible = amountOpen;
        craftCancel.visible = amountOpen;
        // P2-F: one band of CPU rows, two sources - the CPU table of the order, or the job list of the status face. The
        // paging (offset, clamp, three visible rows, wheel) is the same object either way, which is what sharing the
        // paging means here; only the label and the click target differ.
        NBTTagList rows = (statusOpen ? container.clientSnapshot.getCompoundTag("status")
                : container.clientSnapshot.getCompoundTag("craft")).getTagList("cpus", 10);
        int count = ready || statusOpen ? rows.tagCount() : 0;
        cpuOffset = Math.max(0, Math.min(cpuOffset, Math.max(0, count - CraftPanel.CPU_ROWS)));
        if (craftCpu >= count) craftCpu = -1;
        for (int i = 0; i < CraftPanel.CPU_ROWS; i++) {
            GuiButton row = cpuRow[i];
            int index = cpuOffset + i;
            row.visible = (confirmOpen || statusOpen) && index < count;
            if (!row.visible) continue;
            NBTTagCompound value = rows.getCompoundTagAt(index);
            // A status row is a report, not a target: nothing can be submitted on it, so it is drawn disabled (grey)
            // instead of offering a click that would only change a cursor no action reads.
            row.enabled = !statusOpen && value.getBoolean("ok");
            row.displayString = statusOpen ? craft.statusLabel(index, value) : craft.cpuLabel(index, value);
        }
        craftAuto.visible = craftStart.visible = confirmOpen;
        // P2-F: the third button of the row is the only affordance that can close the panel, and the status face has
        // the same "step back to the terminal" meaning the confirm face gives it - so it is the one button of the row
        // both faces show.
        craftCancelConfirm.visible = confirmOpen || statusOpen;
        craftStart.enabled = confirmOpen && ready && (craftCpu >= 0 ? craft.cpuOk(craftCpu) : craft.anyCpuOk());
        // W31: the plan decides which of the two buttons exists - a missing list offers the bookmark, an empty one the
        // pattern optimizer. Only the confirm state has a plan at all, so neither button shows while it is computed.
        // "Short of material" is decided by the counts, which survive every trim level; the bookmark button needs the
        // rows as well, and without them there is nothing to offer, so neither button shows for a trimmed short order.
        boolean shortOfMaterial = craft.missingCount() > 0;
        boolean missingRows = container.clientSnapshot.getCompoundTag("craft").getTagList("missing", 10).tagCount() > 0;
        craftBookmark.visible = ready && shortOfMaterial && missingRows;
        craftOptimize.visible = ready && !shortOfMaterial;
        // W34: both plan blocks page on the server, so the arrows only mirror the header it shipped with the page.
        NBTTagCompound pages = container.clientSnapshot.getCompoundTag("craft").getCompoundTag("pages");
        int craftPages = pages.getInteger("craftPages");
        int storedPages = pages.getInteger("storedPages");
        craftPrev.visible = craftNext.visible = ready && craftPages > 1;
        craftPrev.enabled = pages.getInteger("craftPage") > 0;
        craftNext.enabled = pages.getInteger("craftPage") + 1 < craftPages;
        storedPrev.visible = storedNext.visible = ready && storedPages > 1;
        storedPrev.enabled = pages.getInteger("storedPage") > 0;
        storedNext.enabled = pages.getInteger("storedPage") + 1 < storedPages;
        // The alert strip pages on the client, so its cursor is clamped here, before the foreground layer draws it.
        int alertPages = craft.noticePages();
        noticeOffset = Math.max(0, Math.min(noticeOffset, alertPages - 1));
        noticePrev.visible = noticeNext.visible = (confirmOpen || statusOpen) && alertPages > 1;
        noticePrev.enabled = noticeOffset > 0;
        noticeNext.enabled = noticeOffset + 1 < alertPages;
        if (flash != null && ++flashAge > FLASH_FRAMES) flash = null;
        factor.setVisible(nxOpen);
        // W48: the five controls and the three search fields of the interface browser follow the snapshot like the three
        // sort labels above do, and step aside with the base buttons while a modal is open.
        interfaces.updateWidgets();
        // A2: a delivery needs something to deliver. The answer is read from the container's own slots - a real slot
        // content, not a guess about the result - so the button is grey exactly when the server would answer "nothing".
        // P2-B1: the three in-row buttons act on the interface the browser shows, so they need one selected; the
        // delivery one needs a source as well, which is the test below - read once for both buttons instead of twice.
        int uploadSource = interfaces.uploadSource();
        int selectedInterface = interfaces.selectedIndex();
        uploadButton.enabled = uploadButton.visible && uploadSource >= 0;
        rowUpload.enabled = rowUpload.visible && selectedInterface >= 0 && uploadSource >= 0;
        rowOpen.enabled = rowOpen.visible && selectedInterface >= 0;
        rowHighlight.enabled = rowHighlight.visible && selectedInterface >= 0;
    }

    /** Width fitting for panel text; the class already has a static trim(double) for the number abbreviation. */
    String fit(String text, int width) { return fontRendererObj.trimStringToWidth(text, width); }

    int stringWidth(String text) { return fontRendererObj.getStringWidth(text); }

    /** NEI drops only mark editor cells; no cursor or inventory stack is consumed. */
    boolean markDraggedStack(int mx, int my, ItemStack stack) {
        if (stack == null || modalOpen() || craftPanelOpen()) return false;
        int x = mx - guiLeft, y = my - guiTop;
        int slot = encoder.dropSlot(x, y);
        if (slot < 0) return false;
        String payload = TerminalContainer.encodeStacks(java.util.Collections.singletonList(stack));
        if (payload.isEmpty()) return false;
        send(TerminalContainer.ACTION_MARK_GHOST, slot, payload);
        return true;
    }

    @Override protected void mouseClicked(int mx, int my, int button) {
        int x = mx - guiLeft, y = my - guiTop;
        // The pattern rename field is modal like the factor panel: only its own rectangle reacts, so the cache slots it
        // covers are not clicked through it.
        if (patternRenameIndex >= 0) {
            if (inside(x, y, PATTERN_RENAME_X, PATTERN_RENAME_Y, PATTERN_RENAME_WIDTH, PATTERN_RENAME_HEIGHT))
                patternRename.mouseClicked(x, y, button);
            return;
        }
        // The factor panel is modal like the craft panels: only its own rectangle reacts, so no click reaches the
        // ghost slots underneath it.
        if (nxOpen) {
            if (inside(x, y, EncoderPanel.NX_X, EncoderPanel.NX_Y, EncoderPanel.NX_WIDTH, EncoderPanel.NX_HEIGHT))
                encoder.mouseClicked(mx, my, button);
            return;
        }
        // A craft panel is modal: its own area goes to the button list and the field, everything else is ignored, so no
        // click can hit the item grid, the encoder or the interface browser while an order is being confirmed.
        if (craft.visible()) {
            if (craft.getRectangle().contains(x, y)) craft.mouseClicked(mx, my, button);
            return;
        }
        // W43: the rename dialog is modal after the two above - the factor panel and the craft panels keep their
        // precedence, and the typed amount panel is closed when the dialog opens - so only its own rectangle reacts.
        // It is a gui relative field like the factor one, so it is asked in gui relative coordinates (EncoderPanel:96).
        if (renameOpen) {
            if (inside(x, y, InterfacePanel.RENAME_PANEL_X, InterfacePanel.RENAME_PANEL_Y,
                    InterfacePanel.RENAME_PANEL_WIDTH, InterfacePanel.RENAME_PANEL_HEIGHT))
                rename.mouseClicked(x, y, button);
            return;
        }
        // W48: a click anywhere outside the three search fields of the network view drops their text cursor, before any
        // panel can act on it; a click inside one of them drops the storage field's cursor instead.
        // Drop the amount editor's focus when another control takes the keyboard.
        if (panelIndex >= 0 && !inside(x, y, EncoderPanel.AMOUNT_X, EncoderPanel.AMOUNT_Y,
                EncoderPanel.AMOUNT_WIDTH, EncoderPanel.AMOUNT_HEIGHT)) amount.setFocused(false);
        interfaces.unfocusUnless(x, y);
        // Non modal order unchanged: the search field, the item grid, the fluid rows, the typed amount, the input
        // ghosts, the output ghosts, the interface page. Each panel answers for its own area and says whether it acted.
        for (TerminalPanel panel : panels) {
            if (panel.mouseClicked(mx, my, button)) {
                return;
            }
        }
        super.mouseClicked(mx, my, button);
    }

    @Override public void handleMouseInput() {
        int wheel = Mouse.getEventDWheel();
        // NEI adds its wheel dispatch to GuiContainer.handleMouseInput. Consume the modal wheel before it.
        if (wheel != 0 && patternRenameIndex >= 0) return;
        super.handleMouseInput();
        if (wheel == 0) return;
        // The factor panel is modal, so the wheel is swallowed instead of reaching the ghost slots under it.
        if (nxOpen) return;
        int mx = Mouse.getEventX() * width / mc.displayWidth;
        int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        int x = mx - guiLeft, y = my - guiTop;
        if (craft.visible()) {
            // Inside the confirm panel the wheel belongs to the panel, outside it is swallowed: a scroll outside never
            // reaches the ghost slots the panel is covering.
            if (craft.getRectangle().contains(x, y)) craft.mouseWheel(x, y, wheel);
            return;
        }
        if (renameOpen) return;
        for (TerminalPanel panel : panels)
            if (panel.getRectangle().contains(x, y)) panel.mouseWheel(x, y, wheel);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        mc.getTextureManager().bindTexture(BACKGROUND);
        int texture = Math.min(TEXTURE_HEIGHT, ySize);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0F, (float) texture / 512F); GL11.glVertex2f(guiLeft, guiTop + texture);
        GL11.glTexCoord2f(500F / 512F, (float) texture / 512F); GL11.glVertex2f(guiLeft + xSize, guiTop + texture);
        GL11.glTexCoord2f(500F / 512F, 0F); GL11.glVertex2f(guiLeft + xSize, guiTop);
        GL11.glTexCoord2f(0F, 0F); GL11.glVertex2f(guiLeft, guiTop);
        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        if (ySize > texture) {
            // The area below the texture is drawn from flat rectangles: no extra background image is needed.
            drawRect(guiLeft, guiTop + texture, guiLeft + xSize, guiTop + ySize, PANEL);
            drawRect(guiLeft, guiTop + texture - 1, guiLeft + xSize, guiTop + texture, EDGE);
            drawRect(guiLeft, guiTop + ySize - 1, guiLeft + xSize, guiTop + ySize, EDGE);
            drawRect(guiLeft, guiTop + texture, guiLeft + 1, guiTop + ySize, EDGE);
            drawRect(guiLeft + xSize - 1, guiTop + texture, guiLeft + xSize, guiTop + ySize, EDGE);
        }
        // A slot outside the window (the cache page that is parked) has nothing to frame here; the base container
        // never has one, so the two loops below only ever skip the cache slots of the other page.
        for (Object object : container.inventorySlots) {
            net.minecraft.inventory.Slot slot = (net.minecraft.inventory.Slot) object;
            if (slot.yDisplayPosition >= 0) cell(slot.xDisplayPosition, slot.yDisplayPosition);
        }
        for (TerminalPanel panel : panels) panel.drawBackground(partial, mx, my);
        // Work-area plates are painted before real container slots so their frames remain visible.
        for (Object object : container.inventorySlots) {
            net.minecraft.inventory.Slot slot = (net.minecraft.inventory.Slot) object;
            if (slot.yDisplayPosition >= 0) cell(slot.xDisplayPosition, slot.yDisplayPosition);
        }
        // Modal rectangles last, in the order the single method used them: the craft panel, then the factor panel on it.
        craft.drawBackgroundOverlay();
        encoder.drawBackgroundOverlay();
        // The pattern rename field sits on the cache band, so it paints after the band's own frame.
        cache.drawBackgroundOverlay();
        // W43: the rename dialog of the interface browser paints over both, and it never opens while they are up.
        interfaces.drawBackgroundOverlay();
    }

    @Override protected void drawGuiContainerForegroundLayer(int mx, int my) {
        // The interface labels go before the encoder's, because the ghost hover plate is drawn at the cursor and used to
        // land on top of the interface title; the craft panel paints last (it is opaque), the factor panel over it.
        storage.drawForeground(mx, my);
        interfaces.drawForeground(mx, my);
        encoder.drawForeground(mx, my);
        cache.drawForeground(mx, my);
        craft.drawForeground(mx, my);
        encoder.drawForegroundOverlay(mx, my);
        if (!nxOpen && !renameOpen && !craftPanelOpen()) storage.drawTooltip(mx, my);
        interfaces.drawForegroundOverlay(mx, my);
    }

    /** Flat rectangle with a one pixel edge; the modal panels of the craft flow and of the factor field use it. */
    void panel(int x, int y, int width, int height) {
        drawRect(guiLeft + x, guiTop + y, guiLeft + x + width, guiTop + y + height, PANEL);
        drawRect(guiLeft + x, guiTop + y, guiLeft + x + width, guiTop + y + 1, EDGE);
        drawRect(guiLeft + x, guiTop + y + height - 1, guiLeft + x + width, guiTop + y + height, EDGE);
        drawRect(guiLeft + x, guiTop + y, guiLeft + x + 1, guiTop + y + height, EDGE);
        drawRect(guiLeft + x + width - 1, guiTop + y, guiLeft + x + width, guiTop + y + height, EDGE);
    }

    /** Flat rectangle of the background layer in gui relative coordinates, for the panels that draw their own rows. */
    void fill(int x, int y, int width, int height, int colour) {
        drawRect(guiLeft + x, guiTop + y, guiLeft + x + width, guiTop + y + height, colour);
    }

    void grid(int x, int y, int columns, int rows) { for (int i = 0; i < columns * rows; i++) cell(x + i % columns * 18, y + i / columns * 18); }

    void cell(int x, int y) { drawRect(guiLeft + x - 1, guiTop + y - 1, guiLeft + x + 17, guiTop + y + 17, PANEL); }

    void render(ItemStack stack, int x, int y) {
        if (stack == null) return;
        net.minecraft.client.renderer.RenderHelper.enableGUIStandardItemLighting();
        itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, guiLeft + x, guiTop + y);
        net.minecraft.client.renderer.RenderHelper.disableStandardItemLighting();
    }

    void tooltip(List<String> lines, int x, int y) {
        drawHoveringText(lines, x, y, fontRendererObj);
    }

    void stackTooltip(ItemStack stack, String amount, int x, int y) {
        List<String> lines = new ArrayList<>(stack.getTooltip(mc.thePlayer, mc.gameSettings.advancedItemTooltips));
        lines.add("\u00a7b" + amount);
        tooltip(lines, x, y);
    }

    void fluid(net.minecraftforge.fluids.FluidStack stack, int x, int y) {
        net.minecraft.util.IIcon icon = stack.getFluid().getIcon(stack);
        if (icon == null) return;
        mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
        int colour = stack.getFluid().getColor(stack);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glColor4f((colour >> 16 & 255) / 255f, (colour >> 8 & 255) / 255f, (colour & 255) / 255f, 1);
        drawTexturedModelRectFromIcon(guiLeft + x, guiTop + y, icon, 16, 16);
        GL11.glColor4f(1, 1, 1, 1);
    }

    void count(String text, int x, int y) { count(text, x, y, 0xffffff); }

    void count(String text, int x, int y, int colour) {
        GL11.glPushMatrix(); GL11.glTranslatef(guiLeft + x, guiTop + y, 150);
        float scale = Math.min(.5f, 17f / Math.max(1, fontRendererObj.getStringWidth(text)));
        GL11.glScalef(scale, scale, 1);
        fontRendererObj.drawStringWithShadow(text, 0, 0, colour); GL11.glPopMatrix();
    }

    /** The same half scale text in foreground coordinates, where the origin is already guiLeft/guiTop. */
    void small(String text, int x, int y, int colour) {
        GL11.glPushMatrix(); GL11.glTranslatef(x, y, 150); GL11.glScalef(.5f, .5f, 1);
        fontRendererObj.drawStringWithShadow(text, 0, 0, colour); GL11.glPopMatrix();
    }

    /** Plain foreground text at the point the caller names; the panels never touch the font renderer themselves. */
    void text(String text, int x, int y, int colour) {
        fontRendererObj.drawString(text, x, y, colour);
    }

    /** Compact exact quantity display shared by storage, encoder and crafting panels. */
    static String format(long count) {
        return ExactAmounts.format(java.math.BigInteger.valueOf(count));
    }

    private static String trim(double value) {
        String text = value >= 100 ? Long.toString(Math.round(value))
                : String.format(java.util.Locale.ROOT, value >= 10 ? "%.1f" : "%.2f", value);
        if (!text.contains(".")) return text;
        while (text.endsWith("0")) text = text.substring(0, text.length() - 1);
        return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
    }

    void plate(String text, int x, int y) {
        plate(text, x, y, 0xffff66);
    }

    /** The same plate in the colour of its own level; the alert line of the interface browser colours itself so. */
    void plate(String text, int x, int y, int colour) {
        GL11.glPushMatrix(); GL11.glTranslatef(x, y, 300); GL11.glScalef(.5f, .5f, 1);
        drawRect(-1, -2, fontRendererObj.getStringWidth(text) + 7, 10, 0xdd000000);
        fontRendererObj.drawString(text, 2, 0, colour);
        GL11.glPopMatrix();
    }

    /**
     * A plate that wraps its text instead of cutting it: {@code width} is the number of font pixels one line may use, and
     * the block is drawn at the same half scale as {@link #plate}, so it covers at most {@code width / 2 + 4} device
     * pixels of the window. This is what replaces the old {@code fit(...) + plate(...)} pair, whose trimStringToWidth
     * cut a hint mid-sentence without even an ellipsis.
     *
     * <p>The block is clamped into this window - the gui relative rectangle 0..xSize by 0..ySize the foreground layer is
     * drawn in - which is the whole of the "never leaves the window" rule: the GUI scale factor multiplies the window as
     * one unit, so a block inside it is inside it at scale 2 and at scale 3 alike.</p>
     *
     * <p>Only a hovered control reaches this method, and only while the cursor rests on it, so one string per frame is
     * measured - never the cells of a grid.</p>
     */
    void plateWrapped(String text, int x, int y, int width, int colour) {
        block(wrap(text, width), x, y, false, colour);
    }

    /** The same block grown upwards: {@code y} is its bottom edge, so a hint can hang above a control instead of below it. */
    void plateWrappedAbove(String text, int x, int y, int width, int colour) {
        block(wrap(text, width), x, y, true, colour);
    }

    /**
     * FIXPLACE3: the wrapping plate of {@link #plateWrapped} at the anchor {@link #hint} uses - 8 pixels left of the
     * cursor and 18 below it - for a control whose own surroundings are full of other controls. The block is clamped
     * into the window by {@link #block} on both axes, so the two rules {@link #hint} follows (cursor anchored, never
     * outside the window) hold here too, and the text still wraps instead of being trimmed.
     *
     * <p>It cannot cover the control it explains: it starts 18 pixels under the cursor, which is at or below the bottom
     * edge of any button of this window (the tallest is 18, the batch pair of the encoder 14), and the clamp only ever
     * moves a block left or up - up needs a cursor below y 430, where none of these controls sits.</p>
     */
    void plateWrappedAtCursor(String text, int x, int y, int width, int colour) {
        plateWrapped(text, x - 8, y + 18, width, colour);
    }

    private void block(List<String> lines, int x, int y, boolean above, int colour) {
        int widest = 0;
        for (String line : lines) widest = Math.max(widest, fontRendererObj.getStringWidth(line));
        int blockWidth = widest / 2 + 4, blockHeight = lines.size() * 5 + 2;
        int left = Math.max(1, Math.min(xSize - 1 - blockWidth, x));
        int top = Math.max(1, Math.min(ySize - 1 - blockHeight, above ? y - blockHeight : y));
        GL11.glPushMatrix(); GL11.glTranslatef(left, top, 300); GL11.glScalef(.5f, .5f, 1);
        drawRect(-2, -2, widest + 6, lines.size() * 10 + 2, 0xdd000000);
        for (int i = 0; i < lines.size(); i++) fontRendererObj.drawString(lines.get(i), 1, i * 10, colour);
        GL11.glPopMatrix();
    }

    /**
     * Greedy wrap of one hint into lines of at most {@code width} font pixels. Nothing is dropped: a line breaks at its
     * last space when it has one and character by character when it does not (the locales without spaces), an explicit
     * newline is honoured, and a '§' is never separated from the character it formats.
     */
    private List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int fit = 0, space = -1;
            boolean newline = false;
            while (start + fit < text.length()) {
                char next = text.charAt(start + fit);
                if (next == '\n') { newline = true; break; }
                if (next == ' ') space = fit;
                if (fit > 0 && fontRendererObj.getStringWidth(text.substring(start, start + fit + 1)) > width) break;
                fit++;
            }
            if (fit == 0) {
                if (newline) { start++; continue; }
                fit = 1;
            } else if (!newline && start + fit < text.length() && space > 0) fit = space;
            if (fit > 1 && text.charAt(start + fit - 1) == '\u00a7') fit--;
            lines.add(text.substring(start, start + fit));
            start += fit;
            if (start < text.length() && (newline || text.charAt(start) == ' ')) start++;
        }
        return lines;
    }

    /**
     * P2-B2: the corner badge of one cache cell, in foreground coordinates (the layer is translated already). Two
     * rectangles instead of a texture: the outer one is the dark edge that keeps it readable on a bright item icon, the
     * inner one the mark itself.
     */
    void badge(int x, int y, int colour) {
        drawRect(x, y, x + 4, y + 4, 0xff000000);
        drawRect(x + 1, y + 1, x + 4, y + 4, colour);
    }

    /**
     * Hover plate anchored at the cursor and kept inside the window, for the tool buttons of the panels.
     *
     * <p>It <b>wraps</b> instead of being drawn as one line. {@link #plate} only moves a block left to keep it inside the
     * window - the text inside keeps its full width - so a long hint (the search syntax, the encoder gesture list) ran
     * off the right edge of the screen and its tail was unreadable no matter where the cursor was.</p>
     */
    void hint(String text, int x, int y) {
        plateWrappedAtCursor(text, x, y, HINT_WRAP_WIDTH, 0xffff66);
    }

    /** Wrap width of a cursor hint, in font pixels: the same block width the panels use for their own plates. */
    private static final int HINT_WRAP_WIDTH = 320;
}
