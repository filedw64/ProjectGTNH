package moze_intel.projecte.integration.ae2;

import appeng.api.implementations.ICraftingPatternItem;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.PeTargetNav;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.inventory.Slot;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;

/**
 * Interface browser: the selected interface as 9x3 pattern slots per page, its title line (position, name, pattern
 * count, page counter) and the paging arrows. One interface at a time, exactly as the container ships it.
 *
 * <p>W43 adds the controls of the selected interface: locate it in the world, rename it, and the four sample
 * multipliers of the whole interface (x2, x8, /2, /8 - the encoding ae2thing uses, left is multiply, right is divide,
 * spelled out here as four buttons because a right click never reaches a GuiButton: GuiScreen.mouseClicked only
 * hands button 0 to the table). They are text buttons of the host's list, so no texture is added and the host hides
 * them with the other base buttons while a modal panel is open.</p>
 */
@SideOnly(Side.CLIENT)
final class InterfacePanel extends TerminalPanel {

    /** Interface browser origin; INTERFACE_Y + 3 rows ends at 358, which is why ySize grew past the texture. */
    static final int INTERFACE_X = 180, INTERFACE_Y = 304;
    /** The 9x3 grid of pattern slots. */
    private static final Rect RECT = new Rect(INTERFACE_X, INTERFACE_Y, TerminalContainer.INTERFACE_COLUMNS * 18,
            TerminalContainer.INTERFACE_ROWS * 18);
    /**
     * Locate and rename on the title line (y 284..300, the interface paging arrows start at 300), right of the title
     * text. The free band of this window is that narrow: the encoder grid ends at y 278 and the pattern grid starts at
     * 304, so the title line is the only place on screen where two buttons of a readable width fit.
     */
    static final int LOCATE_X = 428, RENAME_X = 464, CONTROL_Y = 284, CONTROL_WIDTH = 34;
    /**
     * W48 network view. It shares the area of the selector instead of opening a window of its own: the title line
     * becomes the three search fields, the 9x3 pattern grid becomes the result list, and the paging arrows of the
     * selector page the results. Every coordinate below is inside the band the interface browser already owns
     * (y 279..362), so no other panel moved and the only rectangle of the selector that shrinks is the title, which is
     * trimmed anyway.
     *
     * <p>All of these are declared before {@link #TITLE_WIDTH}, which reads {@link #MODE_X}: a static initializer may
     * not use a field declared textually later (JLS 8.3.3, javac "illegal forward reference"), not even a constant
     * variable, so any later reordering has to keep a constant above every constant that reads it.</p>
     *
     * <p>The two filter chips take the exact rectangle of the two interface paging buttons (14 at 350,300 and 15 at
     * 416,300, both 60x18): stepping to the next interface means nothing in a result list built from a search, so the
     * window hides those two buttons in this mode and puts the two filters there. The mode toggle sits in the 22 pixels
     * the title loses (404..426, the locate button starts at 428).</p>
     */
    static final int FIELD_Y = 284, FIELD_WIDTH = 76, FIELD_HEIGHT = 14;
    /** The three fields on the title line, left to right: 170..246, 248..324, 326..402, the toggle follows. */
    static final int NAME_X = 170, INPUT_X = 248, OUTPUT_X = 326;
    /** Half scale label strip above the fields: the encoder grid ends at 278, the fields start at 284. */
    static final int LABEL_Y = 279;
    /** Mode toggle (id 62), in the 22 pixels the title gives up in front of the locate button (428). */
    static final int MODE_X = 404, MODE_Y = 284, MODE_WIDTH = 22;
    /** The two filter chips (63, 64), on the rectangle of the two interface paging buttons (id 14 and 15). */
    static final int FILTER_X = 350, FILTER_Y = 300, FILTER_WIDTH = 60, FILTER_STEP = 66;
    /** Result list: eight one line rows over the 162x54 rectangle of the pattern grid. */
    static final int LIST_X = 180, LIST_Y = 304, LIST_ROW = 13, LIST_ROWS = TerminalContainer.SEARCH_PAGE_SIZE;
    static final int LIST_WIDTH = 162;
    /** Half scale line under the list for the indexing progress; the list ends at 350 and nothing holds 351..362. */
    static final int PROGRESS_Y = 359;
    /** Columns of one row, in device pixels: label, position, hits. */
    private static final int ROW_NAME_FIT = 260, ROW_POS_X = LIST_X + 2, ROW_HITS_X = LIST_X + 130;
    /** Row colours: a ready row, a row without a summary, the selected row and the two background shades. */
    private static final int ROW_TEXT = 0xdfe7f2, ROW_DIM = 0x8a8a8a, ROW_SELECTED = 0xffe066;
    private static final int ROW_ON = 0xff1b2230, ROW_OFF = 0xff161c28, ROW_CHOSEN = 0xff33415c;
    /** Ticks two clicks on the same row may be apart and still count as a double click (20 ticks are one second). */
    private static final int DOUBLE_CLICK_TICKS = 5;
    /**
     * Width the title may still use before it runs under the controls; the mode toggle owns the 22 before locate.
     *
     * <p>This reads {@link #MODE_X}, so it has to stay below that declaration: a static initializer may not use a field
     * whose declaration appears textually later (JLS 8.3.3, javac "illegal forward reference"), constant variable or
     * not. Swapping these two lines back is a compile error, not a style question.</p>
     */
    private static final int TITLE_WIDTH = MODE_X - INTERFACE_X - 6;
    /**
     * The four multipliers in the band below the interface paging arrows: 436..500 x 344..360 is the one rectangle of
     * this column that holds nothing else (the blank refill button ends at x 434, the player inventory starts at 370,
     * and the interface page counter at x 412 grows to the right of its own line, so it never reaches y 344).
     */
    static final int SCALE_X = 436, SCALE_Y = 344, SCALE_WIDTH = 15, SCALE_STEP = 16;
    /** Rename dialog of the host: a modal rectangle over the browser, laid out like the factor panel of the encoder. */
    static final int RENAME_PANEL_X = 176, RENAME_PANEL_Y = 286, RENAME_PANEL_WIDTH = 316, RENAME_PANEL_HEIGHT = 46;
    static final int RENAME_INPUT_X = 182, RENAME_INPUT_Y = 304, RENAME_INPUT_WIDTH = 304, RENAME_INPUT_HEIGHT = 14;
    private static final String[] SCALE_HINTS = {"scale_x2_hint", "scale_x8_hint", "scale_div2_hint", "scale_div8_hint"};
    /**
     * Alert line under the pattern grid: the band between the refill blanks button (it ends at y 362) and the player
     * inventory (its frames start at 369) holds one half scale line and nothing else.
     */
    static final int NOTICE_Y = 363;
    /** Half scale width of that line: 620 font pixels are the 310 device pixels of x 180..490. */
    private static final int NOTICE_WIDTH = 620;
    /**
     * A2: the delivery button. It sits in the one rectangle of this window that holds nothing: x 336..500 by y
     * 366..448, right of the player inventory (which ends at x 330) and under the browser (which ends at y 364); the
     * cache area owns x 4..168 of that band. It is the nearest free rectangle to the interface it delivers into, and it
     * adds no frame of its own, so nothing of the existing layout moved.
     */
    static final int UPLOAD_X = 340, UPLOAD_Y = 366, UPLOAD_WIDTH = 76;
    /**
     * P2-B1: the three in-row buttons of the interface header. The title line that names the interface is the header,
     * but its right side is already the locate (428) and rename (464) buttons, so the three take the rest of the free
     * band the delivery button opened under the browser: x 340..496, y 386..438, between the delivery button that ends
     * at 382 and the window that ends at 448. No existing coordinate moved, and no panel rectangle covers that band
     * (CachePanel ends at x 168, the encoder grid at y 278), so a click on one of them can only arrive through the
     * button table - TerminalGui.mouseClicked hands the click to the panels first and to the button list second.
     */
    static final int ROW_X = 340, ROW_WIDTH = 76, ROW_UPLOAD_Y = 386, ROW_OPEN_Y = 404, ROW_HIGHLIGHT_Y = 422;
    /**
     * P2-B2: the four management switches, in the right half of that same band. The four buttons above give up exactly
     * the width of this column (they take 76 instead of 156 pixels, which every one of their labels still fits in), so
     * the switches are the only new rectangle in this part of the window and nothing moved to make room for them. The
     * column x 420..498 held nothing at all before: the cache area ends at 168, the player inventory at 330 and the
     * interface browser at y 364.
     */
    static final int SWITCH_X = 420, SWITCH_WIDTH = 78;
    static final int SWITCH_UPLOAD_Y = 366, SWITCH_DISPLAY_Y = 386, SWITCH_SLOTS_Y = 404, SWITCH_SEARCH_Y = 422;
    /**
     * P2-B2: the mapping board. It takes the cache band (x 4..168, y 366..448) while the management area is expanded -
     * which is what that switch already meant, the cache is folded away not lost - so it introduces no rectangle of its
     * own: title line, its own key field, four buttons and four resolved rows.
     */
    static final int BOARD_X = 6, BOARD_Y = 368, BOARD_WIDTH = 158;
    static final int KEY_X = 6, KEY_Y = 386, KEY_WIDTH = 152, KEY_HEIGHT = 14;
    static final int MAP_BUTTON_Y = 403, MAP_BUTTON_WIDTH = 38;
    static final int MAP_ADD_X = 6, MAP_REMOVE_X = 46, MAP_RELOAD_X = 86, MAP_CANCEL_X = 126;
    /**
     * Three half scale rows under the buttons (422..444). Four would fit the band but not beside the fold button, which
     * moves up to this band's title line while the board owns it (CachePanel.BOARD_EXPAND_Y); the wheel scrolls the
     * rest of the board, so nothing of the map is out of reach.
     */
    static final int BOARD_ROW_Y = 422, BOARD_ROW_STEP = 8, BOARD_ROWS = 3;
    private static final int BOARD_ROW_WIDTH = 620;
    /**
     * P2-B1: from this length on, a run of empty cells is drawn as one summary cell. A lone hole keeps the empty cell
     * it looks like - at 27 cells a gap of one is not worth a number - while the drawn cells and the cells they stand
     * for always add up to {@link TerminalContainer#INTERFACE_PAGE_SIZE}, which is the count the tooltip reports.
     */
    private static final int SUMMARY_MIN = 2;
    /**
     * W46: ticks a teleport request may stay unanswered before this window closes anyway. The server answers within the
     * tick that runs the request, so this bound only covers a request that never arrives (a closed container, an index
     * the server no longer knows).
     */
    private static final int TELEPORT_WAIT = 20;
    /** The three answers TerminalContainer.teleportInterface can leave in the notice ring; the newest row is read. */
    private static final String[] TELEPORT_ANSWER = {
            "pe.ae.teleport_done", "pe.ae.teleport_other_dim", "pe.ae.teleport_no_spot" };
    /** Tick at which a pending teleport request closes this window; -1 while no request is in flight. */
    private int closeAtTick = -1;
    /** Stamp of the newest notice when the request went out: only a row newer than this one can be its answer. */
    private long answerStamp;
    /** Row and tick of the last click in the result list, for the double click that locates an interface. */
    private int lastRow = -1, lastClick;
    /**
     * P2-B1: the compressed pattern page, one entry per drawn cell. {@link #cellSlot} is the page slot painted there
     * and {@link #cellRun} is 0 for a real slot; a run of empty cells answers with its first slot and its length, so a
     * run of one keeps addressing its own slot while a longer run becomes the summary cell.
     * Both arrays are written by {@link #layout} and only there, and {@link #cellMask} is what makes that cheap: it is
     * the occupancy of the page, so the arrays are rebuilt when a cell changes state - after a swap, a delivery, a page
     * turn, or any server side change the next snapshot brings - and never on a frame that shows the same page.
     */
    private final int[] cellSlot = new int[TerminalContainer.INTERFACE_PAGE_SIZE];
    private final int[] cellRun = new int[TerminalContainer.INTERFACE_PAGE_SIZE];
    private int cellCount;
    private int cellMask = -1;
    /** P2-B2: whether the empty cells are drawn at all (the showSlots switch), part of the cache key of {@link #layout}. */
    private boolean cellFree;
    /**
     * P2-B2 board cursor state, all client only: which row of the shipped board is being looked at, and the key the
     * player last asked to see the resolution of. They are views of the snapshot, not a second copy of the map - the
     * board rows themselves are the server's (TerminalContainer.mapBoardTag) and nothing here writes the host.
     */
    private int boardOffset;
    private String boardKey;

    InterfacePanel(TerminalGui gui) {
        super(gui);
    }

    @Override Rect getRectangle() {
        return RECT;
    }

    @Override void drawBackground(float partial, int mx, int my) {
        gui.panel(176, 280, 320, 84);
        if (network()) {
            // One flat rectangle per row instead of a slot frame: a result row is a line of text, not an item.
            NBTTagList rows = search().getTagList("rows", 10);
            int selected = gui.container.clientSnapshot.getInteger("interfaceIndex");
            for (int i = 0; i < LIST_ROWS; i++) {
                boolean used = i < rows.tagCount();
                int colour = used && rows.getCompoundTagAt(i).getInteger("i") == selected ? ROW_CHOSEN
                        : i % 2 == 0 ? ROW_ON : ROW_OFF;
                gui.fill(LIST_X, LIST_Y + i * LIST_ROW, LIST_WIDTH, LIST_ROW - 1, colour);
            }
            return;
        }
        // X2: the page is drawn only while the snapshot names an interface to draw it for. The server ships a full page
        // of empty pattern tags even when nothing is selected - TerminalContainer.refresh appends INTERFACE_PAGE_SIZE
        // tags from a null pattern inventory (:3597-3607) - so the pattern list alone cannot tell "a page that is free"
        // from "no interface at all", and 27 free cells fold into the one summary cell the player saw over the words
        // "no interface in the network" this panel's own foreground prints. Both layers now test the same quantity.
        if (!hasInterface()) {
            cellMask = -1;
            cellCount = 0;
            return;
        }
        NBTTagList patterns = gui.container.clientSnapshot.getTagList("patterns", 10);
        layout(patterns);
        if (patterns.tagCount() == 0) {
            // No page in the snapshot (the terminal has no BUILD permission on that network): what the page holds is
            // unknown, so it keeps the plain 9x3 look instead of being drawn as a page that is entirely free.
            // P2-B2: the test is the snapshot, not cellCount - with the showSlots switch off an empty page draws no
            // cell at all, and that is a page that is empty on purpose, not one whose content is unknown.
            gui.grid(INTERFACE_X, INTERFACE_Y, TerminalContainer.INTERFACE_COLUMNS, TerminalContainer.INTERFACE_ROWS);
            return;
        }
        for (int i = 0; i < cellCount; i++) {
            int x = INTERFACE_X + i % TerminalContainer.INTERFACE_COLUMNS * 18;
            int y = INTERFACE_Y + i / TerminalContainer.INTERFACE_COLUMNS * 18;
            gui.cell(x, y);
            if (cellRun[i] == 0) {
                gui.render(ItemStack.loadItemStackFromNBT(patterns.getCompoundTagAt(cellSlot[i])), x, y);
            } else if (cellRun[i] >= SUMMARY_MIN) {
                // A run of empty cells folds into one cell that says how many cells it stands for. The slots behind it
                // keep their numbers and their content; only their frames are gone, which is the whole point.
                gui.count(Integer.toString(cellRun[i]), x + 3, y + 5, 0x9fd8ff);
            }
        }
    }

    @Override void drawForeground(int mx, int my) {
        // W46: a pending teleport request is closed from tickClose, never from here - see its javadoc for the crash a
        // close inside a draw call causes.
        // An open craft panel covers the middle of the screen, so this area's labels step aside with the others'.
        if (gui.craftPanelOpen()) return;
        if (network()) {
            drawSearch(mx, my);
            return;
        }
        NBTTagCompound data = gui.container.clientSnapshot;
        NBTTagList interfaces = data.getTagList("interfaces", 10);
        if (interfaces.tagCount() == 0) {
            gui.text(gui.tr("interface_none"), INTERFACE_X, 286, 0x999999);
        } else {
            int index = selectedIndex();
            NBTTagCompound current = interfaces.getCompoundTagAt(index);
            String title = StatCollector.translateToLocalFormatted("pe.ae.interface_title", index + 1,
                    interfaces.tagCount(), current.getInteger("x") + "," + current.getInteger("y") + ","
                            + current.getInteger("z"), current.getString("name"), current.getInteger("patterns"),
                    data.getInteger("interfacePage") + 1, Math.max(1, data.getInteger("interfacePages")));
            gui.text(gui.fit(title, TITLE_WIDTH), INTERFACE_X, 286, 0xe8efff);
        }
        // X2: the page counter belongs to a page, so it steps aside with the page itself: "1/1" floating over nothing was
        // the last trace of a page the terminal has no interface for.
        if (hasInterface())
            gui.text((data.getInteger("interfacePage") + 1) + "/" + Math.max(1, data.getInteger("interfacePages")),
                    412, 328, 0xffffff);
        alert();
        hint(mx, my);
        int cellX = mx - gui.guiLeft(), cellY = my - gui.guiTop();
        // X2: no interface on screen means no cell to explain either - not the summary cell, not a pattern's tooltip.
        if (hasInterface() && TerminalGui.inside(cellX, cellY, INTERFACE_X, INTERFACE_Y, 162, 54)) {
            int cell = (cellX - INTERFACE_X) / 18 + (cellY - INTERFACE_Y) / 18 * 9;
            NBTTagList patterns = data.getTagList("patterns", 10);
            layout(patterns);
            if (cell >= cellCount) return;
            if (cellRun[cell] > 0) {
                // The summary cell names both numbers: what this cell stands for and how many cells the page has, so a
                // folded page still reads as the 9x3 it is.
                gui.hint(gui.trf("free_cell_hint", cellRun[cell], TerminalContainer.INTERFACE_PAGE_SIZE), cellX, cellY);
                return;
            }
            int slot = cellSlot[cell];
            ItemStack pattern = slot < patterns.tagCount()
                    ? ItemStack.loadItemStackFromNBT(patterns.getCompoundTagAt(slot)) : null;
            if (pattern != null) gui.stackTooltip(pattern, gui.tr("interface_slot") + " "
                    + (data.getInteger("interfacePage") * TerminalContainer.INTERFACE_PAGE_SIZE + slot + 1), cellX, cellY);
        }
    }

    /**
     * W48: the network view of the same band. The three fields draw themselves in this layer (they are gui relative, like
     * the rename dialog's field), the page counter keeps the coordinate the selector uses, and the progress line under
     * the list is the only text the selector does not have.
     */
    private void drawSearch(int mx, int my) {
        NBTTagCompound data = search();
        gui.small(gui.tr("search_name"), NAME_X, LABEL_Y, 0x8fa2c0);
        gui.small(gui.tr("search_input"), INPUT_X, LABEL_Y, 0x8fa2c0);
        gui.small(gui.tr("search_output"), OUTPUT_X, LABEL_Y, 0x8fa2c0);
        gui.iName.drawTextBox();
        gui.iInput.drawTextBox();
        gui.iOutput.drawTextBox();
        NBTTagList rows = data.getTagList("rows", 10);
        int selected = gui.container.clientSnapshot.getInteger("interfaceIndex");
        for (int i = 0; i < rows.tagCount() && i < LIST_ROWS; i++) {
            NBTTagCompound entry = rows.getCompoundTagAt(i);
            int y = LIST_Y + i * LIST_ROW + 1;
            int colour = entry.getInteger("i") == selected ? ROW_SELECTED : entry.getByte("u") == 0 ? ROW_DIM : ROW_TEXT;
            gui.small(gui.fit(entry.getString("n"), ROW_NAME_FIT), LIST_X + 2, y, colour);
            gui.small(entry.getInteger("x") + "," + entry.getInteger("y") + "," + entry.getInteger("z"), ROW_POS_X,
                    y + 6, 0x7f8ea3);
            gui.small(rowHits(entry), ROW_HITS_X, y, colour);
        }
        if (rows.tagCount() == 0) gui.small(gui.tr("search_none"), LIST_X + 2, LIST_Y + 2, 0x999999);
        gui.text((data.getInteger("page") + 1) + "/" + Math.max(1, data.getInteger("pages")), 412, 328, 0xffffff);
        gui.small(gui.trf("search_progress", data.getInteger("done"), data.getInteger("count"),
                data.getInteger("total")), LIST_X, PROGRESS_Y, 0x9fd8ff);
        alert();
        hint(mx, my);
    }

    /** Hits of one row, or the state that says why there is no count yet. */
    private String rowHits(NBTTagCompound entry) {
        int state = entry.getByte("s");
        if (state == 2) return gui.tr("search_capped");
        if (state == 1) return gui.tr("search_pending");
        return gui.trf("search_hits", entry.getInteger("h"));
    }

    /** The modal rectangle of the rename dialog, painted after every panel so it covers them (TerminalPanel). */
    @Override void drawBackgroundOverlay() {
        if (gui.renameOpen) gui.panel(RENAME_PANEL_X, RENAME_PANEL_Y, RENAME_PANEL_WIDTH, RENAME_PANEL_HEIGHT);
    }

    @Override void drawForegroundOverlay(int mx, int my) {
        if (!gui.renameOpen) return;
        gui.text(gui.tr("rename_title"), RENAME_PANEL_X + 6, RENAME_PANEL_Y + 5, 0xffe066);
        gui.text(gui.fit(gui.tr("rename_note"), RENAME_PANEL_WIDTH - 12), RENAME_PANEL_X + 6, RENAME_PANEL_Y + 36,
                0x999999);
        gui.rename.drawTextBox();
    }

    @Override boolean mouseClicked(int mx, int my, int button) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        // A2: Shift + the delivery button stores "this key names the interface on screen" instead of delivering.
        // A GuiButton never sees a modifier (GuiScreen:239-252 hands button 0 to the button table alone), so the split
        // lives here, exactly like the Shift half of the locate button below. The plain half needs a pattern to send and
        // is therefore gated by the button's own enabled state; this half only needs a selected interface.
        // P2-B2: the gesture keeps its shape but no longer carries a key of its own - the packet used to name the
        // storage search box, which is exactly the A2 leak this round ends. The key is now the board's field and the
        // server reads it there (TerminalContainer.uploadKey), so nothing but the target ordinal travels.
        if (button == 0 && GuiScreen.isShiftKeyDown()
                && TerminalGui.inside(x, y, UPLOAD_X, UPLOAD_Y, UPLOAD_WIDTH, 16)) {
            int index = selectedIndex();
            if (index >= 0) {
                syncKey();
                gui.send(TerminalContainer.ACTION_MAP_PUT, index, "");
            }
            return true;
        }
        if (network()) return searchClicked(x, y, button);
        // W46: Shift + the locate button. A GuiButton never sees a modifier: GuiScreen.mouseClicked hands button 0 to
        // the button table only (GuiScreen:239-252), GuiButton.mousePressed (:125-127) takes coordinates and
        // actionPerformed (:252) the button alone, so nothing in that route carries "with Shift". Here the state is
        // still readable (GuiScreen.isShiftKeyDown, :447) and this runs one step before that table
        // (TerminalGui.mouseClicked hands the click to the panels first and only then to super). Returning true keeps the plain
        // locate of the same click from also firing, so the two halves of one button stay exclusive.
        if (button == 0 && GuiScreen.isShiftKeyDown()
                && TerminalGui.inside(x, y, LOCATE_X, CONTROL_Y, CONTROL_WIDTH, 16)) {
            locate(true);
            return true;
        }
        boolean inCells = x >= INTERFACE_X && x < INTERFACE_X + TerminalContainer.INTERFACE_COLUMNS * 18
                && y >= INTERFACE_Y && y < INTERFACE_Y + TerminalContainer.INTERFACE_ROWS * 18;
        // X2: with no interface on screen the page is not drawn, so it answers no click either: the rectangle stays
        // this panel's, it just has nothing in it.
        if (inCells && !hasInterface()) return true;
        if (inCells) {
            layout(gui.container.clientSnapshot.getTagList("patterns", 10));
            int cell = (x - INTERFACE_X) / 18 + ((y - INTERFACE_Y) / 18) * TerminalContainer.INTERFACE_COLUMNS;
            // A cell past the compressed page stands for nothing: the frames it used to have are exactly what the
            // compression removed, so the click is swallowed instead of naming a slot the player cannot see.
            if (cell >= cellCount) return true;
            if (cellRun[cell] >= SUMMARY_MIN) {
                // The summary cell owns one gesture: put what the cursor holds into the first free slot of this
                // interface. The server decides and writes (ACTION_INTERFACE_INSERT); nothing here moves a pattern.
                if (button == 0) gui.send(TerminalContainer.ACTION_INTERFACE_INSERT, selectedIndex(), "");
                return true;
            }
            // A real slot and a hole of one keep the click they always had: the index is the page slot this cell
            // paints, and action 11 addresses exactly that slot.
            if (button == 0 || button == 1)
                gui.send(11, cellSlot[cell], GuiScreen.isShiftKeyDown() ? "take" : button == 1 ? "one" : "");
            return true;
        }
        return false;
    }

    /**
     * W48: the keyboard order of this panel. The rename dialog stays first and keeps the keyboard while it is open
     * (Enter sends, Escape drops it), then the three search fields of the network view: Tab turns, Enter asks the server,
     * Escape gives the keyboard back and, on a second press, leaves the view. The panel answers before the storage
     * search field in {@link TerminalGui#keyTyped}, which is the rank the two text boxes had before.
     */
    @Override boolean keyTyped(char typed, int key) {
        if (gui.renameOpen) {
            if (key == 28) submitRename();
            else if (key == 1) closeRename();
            else gui.rename.textboxKeyTyped(typed, key);
            return true;
        }
        // P2-B2: the board's key field, whatever the browser shows. Enter is the reload gesture, so a key can be typed
        // and resolved without leaving the keyboard; Escape only drops the focus.
        if (gui.mapKey.isFocused()) {
            if (key == 1) { gui.mapKey.setFocused(false); return true; }
            if (key == 28) { mapReload(); return true; }
            if (gui.mapKey.textboxKeyTyped(typed, key))
                gui.send(TerminalContainer.ACTION_MAP_KEY, 0, gui.mapKey.getText());
            return true;
        }
        if (!network()) return false;
        // Tab rotates the three fields, Enter submits (the page starts over on a new query), Escape steps back out.
        if (key == 15) {
            cycleFocus();
            return true;
        }
        if (key == 28) {
            submitSearch();
            return true;
        }
        if (key == 1) {
            if (focused() != null) {
                unfocus();
                return true;
            }
            toggleMode();
            return true;
        }
        // A focused field takes every other key it knows; what it does not know falls through to the window, so the
        // inventory key still closes the terminal while no field has the keyboard.
        GuiTextField field = focused();
        if (field == null) return false;
        if (field.textboxKeyTyped(typed, key)) submitSearch();
        return true;
    }

    /**
     * A2: the container slot a delivery would take its pattern from, or -1 when there is none. The encoder output
     * (slot 10) first - it is the pattern the player just made - and then the first occupied cell of the cache area in
     * inventory order. Both are real slots, so the client reads exactly the stacks the server has: no result is
     * inferred here, only which slot the click names.
     */
    int uploadSource() {
        int firstCache = -1;
        for (int i = 0; i < gui.container.inventorySlots.size(); i++) {
            if (!(gui.container.inventorySlots.get(i) instanceof Slot)) continue;
            Slot slot = (Slot) gui.container.inventorySlots.get(i);
            // The backpack is not a delivery source: its slot indices overlap the encoder's, so it is excluded before
            // any index is compared with one.
            if (slot.inventory instanceof InventoryPlayer) continue;
            if (!slot.getHasStack() || !(slot.getStack().getItem() instanceof ICraftingPatternItem)) continue;
            if (slot.getSlotIndex() == TerminalContainer.PATTERN_OUTPUT) return i;
            // The cache cells are registered in inventory order, so the first hit is the lowest cache index.
            if (firstCache < 0 && slot.getSlotIndex() >= TerminalContainer.CACHE_START
                    && slot.getSlotIndex() < TerminalContainer.INVENTORY_SIZE) firstCache = i;
        }
        return firstCache;
    }

    /** A2: the one click of that button - one request, one packet, and the server decides everything else. */
    void upload() {
        int source = uploadSource();
        if (source >= 0) gui.send(TerminalContainer.ACTION_UPLOAD_PATTERN, source, "");
    }

    /**
     * P2-B1: the in-row delivery. Same source rule, same resolver, same write as {@link #upload()} - the only thing
     * that differs is where the target comes from: the ordinal of the interface this header names travels in the
     * packet, so the server writes into that interface instead of into whatever the selection says by then. One click,
     * one packet, and the source slot number is the only other thing it carries.
     */
    void uploadToInterface() {
        int index = selectedIndex();
        int source = uploadSource();
        if (index >= 0 && source >= 0)
            gui.send(TerminalContainer.ACTION_INTERFACE_UPLOAD, index, Integer.toString(source));
    }

    /**
     * P2-B1: open the GUI of the interface this header names. The server owns every part of that answer - BUILD on the
     * network of the target, the target still attached and on this grid, and the container of the target itself - so
     * this is one request carrying the ordinal and nothing else.
     */
    void openInterface() {
        int index = selectedIndex();
        if (index >= 0) gui.send(TerminalContainer.ACTION_INTERFACE_OPEN, index, "");
    }

    /**
     * P2-B1: highlight the interface of this header in the world. Client only - the coordinates are in the snapshot and
     * AE2's highlighter is already on the event bus - so this sends no packet and asks nobody. Unlike {@link #locate()}
     * it leaves the window open: the player asked to see where that interface is, not to be moved to it.
     *
     * <p>The drawing itself is PeTargetNav.highlight: one definition of "show this coordinate", shared with the locate
     * below and with the watch panel later on. On top of it this turns the player toward the target when the target is
     * in the dimension the player stands in (PeTargetNav.sameDimension decides, and that helper is the only place the
     * "same dimension only" rule lives); across dimensions nothing is turned, because the client rebuilds its whole view
     * on the respawn packet of a dimension change.</p>
     */
    void highlightInterface() {
        NBTTagCompound current = selected();
        if (current == null) return;
        int[] target = target(current);
        PeTargetNav.highlight(gui.mc.thePlayer, gui.mc.theWorld, target[0], target[1], target[2],
                gui.tr("locate_found"), gui.tr("locate_wrong_dim"));
        if (PeTargetNav.sameDimension(gui.mc.thePlayer, target[3]))
            PeTargetNav.faceTarget(gui.mc.thePlayer, target[0] + 0.5D, target[1] + 0.5D, target[2] + 0.5D);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // P2-B2: the mapping board
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * The board, drawn over the cache band while the management area is expanded. Every row is the server's answer:
     * the key it stored, the label of the interface that identity resolves to today, and whether that interface is
     * still there - so "this key points at that interface" and "the target is gone" are two states of one line and
     * neither of them is guessed on the client.
     */
    void drawBoard(int mx, int my) {
        NBTTagCompound data = gui.container.clientSnapshot;
        NBTTagList rows = data.getTagList("mapBoard", 10);
        // 170 font pixels are the 86 device pixels left of the fold button on this line, so the title never runs under it.
        gui.text(gui.fit(gui.trf("map_title", data.getInteger("mapCount"), rows.tagCount()), 170), BOARD_X, BOARD_Y,
                0xe8efff);
        gui.mapKey.drawTextBox();
        int lines = boardKey == null ? BOARD_ROWS : BOARD_ROWS - 1;
        for (int line = 0; line < lines; line++) {
            int index = boardOffset + line;
            if (index >= rows.tagCount()) break;
            boardRow(rows.getCompoundTagAt(index), BOARD_ROW_Y + line * BOARD_ROW_STEP);
        }
        if (boardKey != null) {
            // The status row of the key the player asked to see: "who does this key point at" is one of three answers,
            // and a key that is not on the board at all is the third one - it is not stored, or the board is full.
            int y = BOARD_ROW_Y + (BOARD_ROWS - 1) * BOARD_ROW_STEP;
            int index = boardIndex(boardKey);
            if (index < 0) gui.small(gui.fit(gui.trf("map_missing", boardKey), BOARD_ROW_WIDTH), BOARD_X, y, 0x8a8a8a);
            else boardRow(rows.getCompoundTagAt(index), y);
        }
        boardHint(mx, my);
    }

    /** One resolved row: the key, and either where it points or the fact that the target is gone. */
    private void boardRow(NBTTagCompound entry, int y) {
        String key = entry.getString("k");
        String label = entry.getString("n");
        boolean chosen = key.equals(boardKey);
        if (entry.getByte("s") != 0)
            gui.small(gui.fit(gui.trf("map_gone", key, label), BOARD_ROW_WIDTH), BOARD_X, y, 0xff6666);
        else gui.small(gui.fit(gui.trf("map_live", key, label), BOARD_ROW_WIDTH), BOARD_X, y,
                chosen ? 0xffe066 : 0xdfe7f2);
    }

    /** True when the board area is on screen: the cache band belongs to it exactly while the cache is folded away. */
    static boolean boardOpen(NBTTagCompound snapshot) {
        return snapshot.getInteger(TerminalContainer.settingKey(TerminalContainer.SW_EXPANDED)) != 0;
    }

    /**
     * A click inside the board. The key field takes the keyboard, a row loads that row's key into the field - so the
     * four buttons below act on it - and everything else belongs to the board's own rectangle. No click here sends a
     * mapping change: adding and removing are the buttons, which is what keeps one gesture to one write.
     */
    boolean boardClicked(int x, int y, int button) {
        if (button != 0) return false;
        if (TerminalGui.inside(x, y, KEY_X, KEY_Y, KEY_WIDTH, KEY_HEIGHT)) {
            gui.search.setFocused(false);
            unfocus();
            gui.mapKey.mouseClicked(x, y, button);
            gui.mapKey.setFocused(true);
            return true;
        }
        int line = boardLineAt(x, y);
        if (line < 0) return false;
        NBTTagList rows = gui.container.clientSnapshot.getTagList("mapBoard", 10);
        int index = boardOffset + line;
        if (index >= rows.tagCount()) return false;
        gui.mapKey.setText(rows.getCompoundTagAt(index).getString("k"));
        gui.mapKey.setCursorPositionEnd();
        boardKey = null;
        syncKey();
        return true;
    }

    /** Wheel over the board: one row per notch, clamped to the rows the snapshot shipped. */
    void boardWheel(int delta) {
        NBTTagList rows = gui.container.clientSnapshot.getTagList("mapBoard", 10);
        int max = Math.max(0, rows.tagCount() - boardLines());
        boardOffset = Math.max(0, Math.min(max, boardOffset + (delta > 0 ? -1 : 1)));
    }

    /** Adds or replaces the mapping "the key in the field names the interface the browser shows" (action 50). */
    void mapPut() {
        int index = selectedIndex();
        if (index < 0) return;
        syncKey();
        gui.send(TerminalContainer.ACTION_MAP_PUT, index, "");
    }

    /** Drops the mapping of the key in the field (action 51). A key that is not stored changes nothing. */
    void mapRemove() {
        if (fieldKey().isEmpty()) return;
        syncKey();
        gui.send(TerminalContainer.ACTION_MAP_REMOVE, 0, "");
    }

    /**
     * Reload: shows the resolution of the key in the field, using the rows the server already resolved - the board is
     * the server's answer, so this reads it and scrolls it into view instead of asking for a round trip that would
     * answer with the very same rows. A key that is not on the board says so, which is the only body the board has for
     * "no mapping stored under this key".
     */
    void mapReload() {
        String key = fieldKey();
        boardKey = key.isEmpty() ? null : key;
        int index = boardIndex(key);
        if (index >= 0) {
            int lines = boardLines();
            boardOffset = Math.max(0, Math.min(index, Math.max(0, rowCount() - lines)));
        }
    }

    /**
     * Cancel: an empty field and no selection, client only. The mirror of the field goes with it so the server cannot
     * keep resolving deliveries by a key the player has already cleared.
     */
    void mapClear() {
        boardKey = null;
        boardOffset = 0;
        gui.mapKey.setText("");
        gui.mapKey.setFocused(false);
        gui.send(TerminalContainer.ACTION_MAP_KEY, 0, "");
    }

    private int boardLines() {
        return boardKey == null ? BOARD_ROWS : BOARD_ROWS - 1;
    }

    private int rowCount() {
        return gui.container.clientSnapshot.getTagList("mapBoard", 10).tagCount();
    }

    private int boardIndex(String key) {
        if (key == null || key.isEmpty()) return -1;
        NBTTagList rows = gui.container.clientSnapshot.getTagList("mapBoard", 10);
        for (int i = 0; i < rows.tagCount(); i++) if (key.equals(rows.getCompoundTagAt(i).getString("k"))) return i;
        return -1;
    }

    private int boardLineAt(int x, int y) {
        if (!TerminalGui.inside(x, y, BOARD_X, BOARD_ROW_Y, BOARD_WIDTH, BOARD_ROWS * BOARD_ROW_STEP)) return -1;
        int line = (y - BOARD_ROW_Y) / BOARD_ROW_STEP;
        return line < boardLines() ? line : -1;
    }

    /**
     * The text of the board's own key field, trimmed. It is the very string the container resolves a delivery with
     * ({@link TerminalContainer#uploadKey()} reads the mirror this field is synced into) - nothing here parses a key,
     * it only looks one up in the rows the server already sent.
     */
    private String fieldKey() {
        return gui.mapKey.getText().trim();
    }

    /**
     * Makes sure the server holds the text a button was clicked with. A keystroke has normally sent it already; this
     * covers a click that lands in the same tick as the last character, and it is the only place that can send it.
     */
    private void syncKey() {
        String text = gui.mapKey.getText();
        if (!text.equals(gui.container.clientSnapshot.getString("mapKey")))
            gui.send(TerminalContainer.ACTION_MAP_KEY, 0, text);
    }

    /** Hover labels of the board: one line each, because a text button carries nothing but its face. */
    private void boardHint(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (TerminalGui.inside(x, y, KEY_X, KEY_Y, KEY_WIDTH, KEY_HEIGHT)) {
            gui.hint(gui.tr("map_key_hint"), x, y);
            return;
        }
        String[] hints = {"map_add_hint", "map_remove_hint", "map_reload_hint", "map_cancel_hint"};
        int[] xs = {MAP_ADD_X, MAP_REMOVE_X, MAP_RELOAD_X, MAP_CANCEL_X};
        for (int i = 0; i < xs.length; i++) {
            if (!TerminalGui.inside(x, y, xs[i], MAP_BUTTON_Y, MAP_BUTTON_WIDTH, 16)) continue;
            gui.hint(gui.tr(hints[i]), x, y);
            return;
        }
    }

    /**
     * P2-B1: the compressed layout of the pattern page on screen.
     *
     * <p>Compression is a drawing decision and nothing else: every slot keeps its number and its content, and this only
     * decides which page slot is painted in which cell. {@link #cellMask} is the occupancy of that page, so it is both
     * the input and the cache key: the two arrays are rebuilt when a cell changes state and never on a frame that shows
     * the same page. Reading the mask costs one {@code hasNoTags} per cell on tags that are already on the client,
     * which is less than the per cell {@code loadItemStackFromNBT} the draw itself still runs - and when nothing
     * changes, this returns before either loop.</p>
     */
    private void layout(NBTTagList patterns) {
        int count = patterns.tagCount();
        if (gui.container.clientSnapshot.getBoolean("interfaceDynamic")) {
            cellMask = -1;
            cellCount = Math.min(count, TerminalContainer.INTERFACE_PAGE_SIZE);
            for (int i = 0; i < cellCount; i++) {
                cellSlot[i] = i;
                cellRun[i] = 0;
            }
            return;
        }
        if (count == 0) {
            // An absent page is not an empty page: cellMask -1 is a value no real occupancy mask can take, so this
            // early return is re-taken every frame and costs one call - and the grid draws and clicks as it did before.
            cellMask = -1;
            cellCount = 0;
            cellFree = showSlots();
            return;
        }
        // P2-B2: the entry the showSlots switch changes. Off answers "only the cells that hold a pattern", so the free
        // cells and their summary cell are not drawn and not clickable at all - the page becomes the pattern list it
        // is, and the free slot count the summary carried is what the switch says the player does not want to see.
        boolean free = showSlots();
        int mask = 0;
        for (int i = 0; i < TerminalContainer.INTERFACE_PAGE_SIZE; i++)
            if (i < count && !patterns.getCompoundTagAt(i).hasNoTags()) mask |= 1 << i;
        // The switch is part of the cache key: turning it moves the cells, and a frame that shows the same page with
        // the same switch state still returns here without touching either array.
        if (mask == cellMask && free == cellFree) return;
        cellMask = mask;
        cellFree = free;
        int drawn = 0;
        for (int slot = 0; slot < TerminalContainer.INTERFACE_PAGE_SIZE; slot++) {
            if ((mask & 1 << slot) != 0) { cellSlot[drawn] = slot; cellRun[drawn] = 0; drawn++; continue; }
            int run = 1;
            while (slot + run < TerminalContainer.INTERFACE_PAGE_SIZE && (mask & 1 << (slot + run)) == 0) run++;
            if (free) { cellSlot[drawn] = slot; cellRun[drawn] = run; drawn++; }
            slot += run - 1;
        }
        cellCount = drawn;
    }

    /** P2-B2: the showSlots switch, read from the snapshot like every other switch of this window. */
    private boolean showSlots() {
        return gui.container.clientSnapshot.getInteger(TerminalContainer.settingKey(TerminalContainer.SW_SLOTS)) != 0;
    }

    /**
     * The one place snapshot coordinates are read, so the locate of the selector and the highlight of the row button
     * cannot drift apart - it answers x, y, z and the dimension of the target. The dimension is read with hasKey: an
     * absent field (an older server, or a snapshot written before the field existed) falls back to the world the player
     * stands in instead of a hard zero.
     *
     * <p>This used to build a DimensionalCoord for the highlighter; the drawing lives in PeTargetNav now, which takes
     * plain ints. The named coordinate added nothing to begin with: BlockPosHighlighter converts every entry to a
     * NamedDimensionalCoord with an empty custom name (BlockPosHighlighter:93-95), so the interface label never
     * reached the chat line that highlights it.</p>
     */
    private int[] target(NBTTagCompound current) {
        int dim = current.hasKey("dim", 3) ? current.getInteger("dim")
                : gui.mc.theWorld == null ? 0 : gui.mc.theWorld.provider.dimensionId;
        return new int[] {current.getInteger("x"), current.getInteger("y"), current.getInteger("z"), dim};
    }

    /**
     * X2: true while the snapshot names an interface. The title line ("no interface in the network"), the 9x3 page and
     * every cell interaction of this panel now test this one quantity; before, the page tested the pattern list instead,
     * which the server also ships as a full page of free cells when there is no interface at all.
     */
    private boolean hasInterface() {
        return gui.container.clientSnapshot.getTagList("interfaces", 10).tagCount() > 0;
    }

    /** The interface every action of this panel names: the clamped snapshot index, the one the title shows as +1. */
    int selectedIndex() {
        int count = gui.container.clientSnapshot.getTagList("interfaces", 10).tagCount();
        if (count == 0) return -1;
        return Math.max(0, Math.min(count - 1, gui.container.clientSnapshot.getInteger("interfaceIndex")));
    }

    private NBTTagCompound selected() {
        int index = selectedIndex();
        return index < 0 ? null : gui.container.clientSnapshot.getTagList("interfaces", 10).getCompoundTagAt(index);
    }

    /**
     * Highlights the selected interface in the world through AE2's own highlighter. Its manager is already on the
     * event bus (AE2 ClientHelper:107 registers HighlighterManager), so nothing has to be registered here, and it skips
     * a coordinate of another dimension by itself (BlockPosHighlighter:129-131), which is why a target in another world
     * gets the device's own "other dimension" message instead of a rectangle in the wrong world.
     *
     * <p>The dimension is read with hasKey: an absent field (an older server, or a snapshot written before the field
     * existed) falls back to the world the player stands in instead of a hard zero, so the highlighter still draws in
     * the visible world rather than nothing at all.</p>
     */
    void locate() {
        locate(selected(), selectedIndex(), false);
    }

    /**
     * W46: the same highlight, and on Shift also a request to be put next to that interface.
     *
     * <p>The highlight is drawn here in both cases and immediately, before the teleport is even asked for: it is what
     * shows the player where they landed, and it also covers the answer "not there" of the server.</p>
     *
     * <p>The window closing is what makes both visible - the world sits behind this window and behind the dark
     * gradient GuiContainer draws over it - but as a second packet it is a hazard to the first one: AENetwork defers an
     * Action to the end of a server tick (AENetwork:27-30) and drops it once the container it names is gone (:44-45),
     * while C0DPacketCloseWindow (EntityClientPlayerMP:249-253) closes that container at once. Two packets of one
     * client tick can be drained by the server in one batch (NetworkManager:238-242), so the close could destroy the
     * request it was meant to reveal. The close therefore waits for the answer of the server - one of
     * {@link #TELEPORT_ANSWER} as the newest notice row, and a newer row than the one already on screen - and only
     * then gives up on it after {@link #TELEPORT_WAIT} ticks.</p>
     */
    private void locate(boolean teleport) {
        locate(selected(), selectedIndex(), teleport);
    }

    /**
     * W48: the highlight and, on Shift, the teleport request of one named interface - the selected one of the selector
     * or the row a click hit in the result list. The ordinal is the same number in both views, because both name a
     * position of the list the container collected ({@code TerminalContainer.collectInterfaces}, resolved by
     * {@code interfaceAt}), which is exactly why one parameter pair serves both.
     *
     * <p>The highlight is PeTargetNav.highlight, and the same-dimension turn is PeTargetNav.faceTarget - the identical
     * pair {@link #highlightInterface()} uses, so "locate" and "highlight" cannot disagree about where the target is or
     * which direction it lies in. On the teleport half the turn here is only the local camera: the server turns the
     * player again when it actually moves them (TerminalContainer.teleportInterface through PeTargetNav.teleport), so
     * the two answers agree and a refusal of the server (no permission, no safe spot) still leaves the view where the
     * player expects it.</p>
     */
    private void locate(NBTTagCompound current, int index, boolean teleport) {
        if (current == null) return;
        int[] target = target(current);
        PeTargetNav.highlight(gui.mc.thePlayer, gui.mc.theWorld, target[0], target[1], target[2],
                gui.tr("locate_found"), gui.tr("locate_wrong_dim"));
        if (PeTargetNav.sameDimension(gui.mc.thePlayer, target[3]))
            PeTargetNav.faceTarget(gui.mc.thePlayer, target[0] + 0.5D, target[1] + 0.5D, target[2] + 0.5D);
        if (!teleport) {
            // The world is behind this window and behind the dark gradient GuiContainer draws over it, so the screen is
            // closed the way AE2's own interface terminal closes it on the same click (GuiInterfaceTerminal:1479-1484).
            gui.mc.thePlayer.closeScreen();
            return;
        }
        NBTTagList rows = gui.container.clientSnapshot.getTagList("notices", 10);
        answerStamp = rows.tagCount() == 0 ? -1L : rows.getCompoundTagAt(0).getLong("stamp");
        closeAtTick = gui.mc.thePlayer.ticksExisted + TELEPORT_WAIT;
        gui.send(TerminalContainer.ACTION_TELEPORT_INTERFACE, index, "");
    }

    /**
     * W46: closes this window once the teleport request has been answered, or after TELEPORT_WAIT ticks when nothing
     * came back. Called from TerminalGui.updateScreen, so once per client tick and never inside a draw call: a screen
     * closed while GuiContainer.drawScreen runs leaves the rest of that frame with a null current screen, and NEI
     * dereferences it (GuiContainer:120 -> GuiContainerManager.renderObjects:571 -> LayoutManager:275 ->
     * ItemPanel.calculateBounds:120 reads gui.width), which is the "Rendering screen" NPE this hook replaces.
     */
    void tickClose() {
        if (closeAtTick < 0 || (!teleportAnswered() && gui.mc.thePlayer.ticksExisted < closeAtTick)) return;
        closeAtTick = -1;
        gui.mc.thePlayer.closeScreen();
    }

    /**
     * True once the newest notice of the snapshot is one of the answers of the teleport request and is not the row that
     * was already on screen when it went out. The stamp is the server's own, so a stale answer of an earlier request
     * cannot be taken for this one.
     */
    private boolean teleportAnswered() {
        NBTTagList rows = gui.container.clientSnapshot.getTagList("notices", 10);
        if (rows.tagCount() == 0) return false;
        NBTTagCompound newest = rows.getCompoundTagAt(0);
        if (newest.getLong("stamp") == answerStamp) return false;
        for (String answer : TELEPORT_ANSWER) if (answer.equals(newest.getString("key"))) return true;
        return false;
    }

    /**
     * Newest alert of this player on this column, one line under the pattern grid. The multiplier answer of
     * TerminalContainer.multiplyPatterns is written into the notice ring (TerminalContainer:781-790) and no craft panel
     * is open while an interface is multiplied, so without this line the player would never see it. The text is the
     * strip's own (CraftPanel.newestNotice:259-263, which also carries a client side panel result) and the levels take
     * the strip's colours (CraftPanel:399-401), so both places read alike.
     */
    private void alert() {
        String newest = gui.craft().newestNotice();
        if (newest == null) return;
        gui.plate(gui.fit(newest, NOTICE_WIDTH), INTERFACE_X, NOTICE_Y, noticeColour(noticeLevel()));
    }

    /** Level of the newest row; the client's own result has no row, so its two levels are used instead. */
    private int noticeLevel() {
        if (gui.flash != null) return gui.flashError ? 2 : 0;
        NBTTagList rows = gui.container.clientSnapshot.getTagList("notices", 10);
        return rows.tagCount() == 0 ? 0 : rows.getCompoundTagAt(0).getInteger("lvl");
    }

    private static int noticeColour(int level) {
        return level == 2 ? 0xff6666 : level == 1 ? 0xffcc55 : 0x9fd8ff;
    }

    /** Whole interface sample multiplier: +n is x2^n, -n is /2^n, the signs ae2thing's buttons send. */
    void multiply(int exponent) {
        int index = selectedIndex();
        if (index < 0) return;
        gui.send(TerminalContainer.ACTION_MULTIPLY_PATTERNS, index, (exponent > 0 ? "+" : "-") + Math.abs(exponent));
    }

    void openRename() {
        NBTTagCompound current = selected();
        if (current == null) return;
        // The typed amount panel of a ghost slot is not modal in the click chain, so it is closed here: it would keep
        // the keyboard of the new field (EncoderPanel.keyTyped runs first), exactly as the craft flow closes it.
        gui.encoder().closePanel();
        gui.rename.setText(current.getString("name"));
        gui.rename.setCursorPositionEnd();
        gui.rename.setFocused(true);
        gui.renameOpen = true;
    }

    void closeRename() {
        gui.renameOpen = false;
        gui.rename.setFocused(false);
    }

    /** Enter sends the name; an empty one only closes the dialog, because a nameless interface cannot be told apart. */
    void submitRename() {
        int index = selectedIndex();
        String text = gui.rename.getText().trim();
        if (index >= 0 && !text.isEmpty()) gui.send(TerminalContainer.ACTION_RENAME_INTERFACE, index, text);
        closeRename();
    }

    /**
     * W48: true while the browser shows the network result list. The snapshot is the single source of that state,
     * exactly like the three sort labels of the storage column: the mode button sends an action and the next snapshot
     * shows the new view, so the client never draws a mode the server does not hold.
     */
    boolean network() {
        return search().getByte("on") != 0;
    }

    /** The search block of the last snapshot; a missing key answers an empty compound, never null. */
    private NBTTagCompound search() {
        return gui.container.clientSnapshot.getCompoundTag("search");
    }

    /** W48: the "free pattern slot" chip, read from the snapshot like the mode. */
    private boolean filterEmpty() {
        return (search().getByte("flags") & TerminalContainer.SEARCH_FILTER_EMPTY) != 0;
    }

    /** W48: the "broken pattern" chip. */
    private boolean filterBroken() {
        return (search().getByte("flags") & TerminalContainer.SEARCH_FILTER_BROKEN) != 0;
    }

    /**
     * W48: the action text of the network view - mode, the three fields, the two filters, the reserved third filter and
     * the page, NUL separated. That is the format {@code TerminalContainer.applySearch} parses, and it drops a text
     * that does not have exactly eight segments, so the shape here is the whole contract.
     */
    private String encode(int mode, int page, boolean empty, boolean broken) {
        String sep = String.valueOf((char) 0);
        return mode + sep + gui.iName.getText() + sep + gui.iInput.getText() + sep + gui.iOutput.getText()
                + sep + (empty ? "1" : "0") + sep + (broken ? "1" : "0") + sep + "0" + sep + page;
    }

    /** Switches between the selector and the result list; leaving the view also gives the keyboard back. */
    void toggleMode() {
        unfocus();
        gui.send(TerminalContainer.ACTION_INTERFACE_SEARCH, -1,
                encode(network() ? 0 : 1, 0, filterEmpty(), filterBroken()));
    }

    /** Flips one filter chip. A changed filter is a changed result set, so the page starts over. */
    void toggleFilter(boolean empty) {
        gui.send(TerminalContainer.ACTION_INTERFACE_SEARCH, -1,
                encode(1, 0, empty ? !filterEmpty() : filterEmpty(), empty ? filterBroken() : !filterBroken()));
    }

    /** Enter of a search field: the same queries, first page. */
    void submitSearch() {
        gui.send(TerminalContainer.ACTION_INTERFACE_SEARCH, -1, encode(1, 0, filterEmpty(), filterBroken()));
    }

    /** The two paging arrows: the selector's own page in the selector, the result page in the network view. */
    void pageStep(int step) {
        if (!network()) {
            gui.send(3, step, "");
            return;
        }
        int current = search().getInteger("page");
        int page = Math.max(0, Math.min(searchPages() - 1, current + step));
        if (page != current)
            gui.send(TerminalContainer.ACTION_INTERFACE_SEARCH, -1, encode(1, page, filterEmpty(), filterBroken()));
    }

    private int searchPages() {
        return Math.max(1, search().getInteger("pages"));
    }

    /** Wheel over the list: one page per notch, in the direction MC reports (up is the previous page). */
    @Override void mouseWheel(int x, int y, int delta) {
        if (delta == 0) return;
        pageStep(delta > 0 ? -1 : 1);
    }

    /**
     * W48: a click in the network view. A field takes the keyboard, a row selects that interface - the ordinal of the
     * row is the index rename, multiply and teleport resolve against the very list the selector pages through - and a
     * double click or Shift+click locates it at once, with the plain locate of the selector: highlight, then close.
     * Shift does not teleport from a row on purpose; being moved is the gesture of the locate button alone (W46).
     */
    private boolean searchClicked(int x, int y, int button) {
        if (button != 0) return false;
        GuiTextField field = fieldAt(x, y);
        if (field != null) {
            field.mouseClicked(x, y, button);
            focus(field);
            return true;
        }
        int row = rowAt(x, y);
        if (row < 0) return false;
        NBTTagCompound entry = search().getTagList("rows", 10).getCompoundTagAt(row);
        int index = entry.getInteger("i");
        gui.send(TerminalContainer.ACTION_INTERFACE_SEARCH, index,
                encode(1, search().getInteger("page"), filterEmpty(), filterBroken()));
        if (GuiScreen.isShiftKeyDown() || doubleClick(row)) locate(entry, index, false);
        return true;
    }

    /** The field under a gui relative point; the rectangles are the layout constants, not the widgets' own fields. */
    private GuiTextField fieldAt(int x, int y) {
        if (TerminalGui.inside(x, y, NAME_X, FIELD_Y, FIELD_WIDTH, FIELD_HEIGHT)) return gui.iName;
        if (TerminalGui.inside(x, y, INPUT_X, FIELD_Y, FIELD_WIDTH, FIELD_HEIGHT)) return gui.iInput;
        if (TerminalGui.inside(x, y, OUTPUT_X, FIELD_Y, FIELD_WIDTH, FIELD_HEIGHT)) return gui.iOutput;
        return null;
    }

    private GuiTextField[] fields() {
        return new GuiTextField[] {gui.iName, gui.iInput, gui.iOutput};
    }

    private GuiTextField focused() {
        for (GuiTextField field : fields()) if (field != null && field.isFocused()) return field;
        return null;
    }

    /** Gives the keyboard to one field and takes it away from the other two. */
    private void focus(GuiTextField target) {
        for (GuiTextField field : fields()) if (field != null) field.setFocused(field == target);
    }

    private void unfocus() {
        for (GuiTextField field : fields()) if (field != null) field.setFocused(false);
    }

    /** Tab: the next field, wrapping around; with no field focused the first one takes the keyboard. */
    private void cycleFocus() {
        GuiTextField[] all = fields();
        for (int i = 0; i < all.length; i++) {
            if (all[i] == null || !all[i].isFocused()) continue;
            focus(all[(i + 1) % all.length]);
            return;
        }
        focus(all[0]);
    }

    /**
     * W48: called by the window before a click is dispatched, so a click anywhere else drops the text cursor. Without it
     * the storage search field and a network field could be focused at the same time - GuiTextField:446-452 only knows
     * its own box - and both would take the keys.
     */
    void unfocusUnless(int x, int y) {
        // P2-B2: the board's key field is a fourth text box of this window, so a click anywhere but inside it has to
        // drop its cursor - GuiTextField only knows its own box.
        if (gui.mapKey != null && !TerminalGui.inside(x, y, KEY_X, KEY_Y, KEY_WIDTH, KEY_HEIGHT))
            gui.mapKey.setFocused(false);
        if (network() && fieldAt(x, y) != null) {
            if (gui.search != null) gui.search.setFocused(false);
            return;
        }
        unfocus();
    }

    /** Row under a gui relative point, or -1 beside the list and on a line without a result. */
    private int rowAt(int x, int y) {
        if (!TerminalGui.inside(x, y, LIST_X, LIST_Y, LIST_WIDTH, LIST_ROWS * LIST_ROW)) return -1;
        int row = (y - LIST_Y) / LIST_ROW;
        return row < search().getTagList("rows", 10).tagCount() ? row : -1;
    }

    /** Second click on the same row within {@link #DOUBLE_CLICK_TICKS}: locate that row. */
    private boolean doubleClick(int row) {
        int now = gui.mc.thePlayer == null ? 0 : gui.mc.thePlayer.ticksExisted;
        boolean second = row == lastRow && now - lastClick <= DOUBLE_CLICK_TICKS;
        lastRow = second ? -1 : row;
        lastClick = now;
        return second;
    }

    /** Seeds the three fields from the last snapshot: a resize rebuilds the widgets, not the server's queries. */
    void restoreFields() {
        NBTTagCompound data = search();
        gui.iName.setText(data.getString("q0"));
        gui.iInput.setText(data.getString("q1"));
        gui.iOutput.setText(data.getString("q2"));
    }

    /**
     * W48: per frame labels and visibility of the five new controls and of the three fields. The two chips belong to the
     * network view and the mode toggle to both; while a modal owns the window all of them step aside, which is the rule
     * the base button list follows as well ({@link TerminalGui#modalOpen()}).
     */
    void updateWidgets() {
        boolean on = network();
        boolean modal = gui.modalOpen();
        gui.modeButton.displayString = gui.tr(on ? "mode_select" : "mode_search");
        gui.modeButton.visible = !modal;
        // The two interface paging buttons (14, 15) hand their rectangle to the two filters: in a result list built
        // from a search, "next interface" would only move a cursor the player never sees.
        gui.prevInterface.visible = !on && !modal;
        gui.nextInterface.visible = !on && !modal;
        gui.emptyFilter.visible = gui.brokenFilter.visible = on && !modal;
        gui.emptyFilter.displayString = chip(filterEmpty(), gui.tr("filter_empty"));
        gui.brokenFilter.displayString = chip(filterBroken(), gui.tr("filter_broken"));
        for (GuiTextField field : fields()) {
            if (field == null) continue;
            field.setVisible(on && !modal);
            if (!on || modal) field.setFocused(false);
        }
        updateSwitches(modal);
    }

    /**
     * P2-B2: the four management switches and the board's four buttons, written once per frame from the values the
     * snapshot holds. A switch button therefore reads "what the server has", never "what this client last clicked";
     * the board buttons are grey while they have nothing to act on, the same rule the delivery button follows.
     */
    private void updateSwitches(boolean modal) {
        NBTTagCompound data = gui.container.clientSnapshot;
        gui.swUpload.displayString = gui.trf("sw_upload", gui.tr(value(data, TerminalContainer.SW_UPLOAD) != 0
                ? "sw_on" : "sw_off"));
        int display = value(data, TerminalContainer.SW_DISPLAY);
        gui.swDisplay.displayString = gui.trf("sw_display", gui.tr(display == TerminalContainer.DISPLAY_ALL ? "sw_all"
                : display == TerminalContainer.DISPLAY_VISIBLE ? "sw_visible" : "sw_not_full"));
        gui.swSlots.displayString = gui.trf("sw_slots", gui.tr(value(data, TerminalContainer.SW_SLOTS) != 0
                ? "sw_show" : "sw_hide"));
        int query = value(data, TerminalContainer.SW_SEARCH);
        gui.swSearch.displayString = gui.trf("sw_search", gui.tr(query == TerminalContainer.SEARCH_OUTPUT ? "sw_output"
                : query == TerminalContainer.SEARCH_INPUT ? "sw_input" : "sw_both"));
        // A hidden field cannot keep the keyboard: a modal, or a folded management area, takes it away.
        if ((modal || !boardOpen(data)) && gui.mapKey.isFocused()) gui.mapKey.setFocused(false);
        boolean hasKey = !fieldKey().isEmpty();
        gui.mapAdd.enabled = gui.mapAdd.visible && selectedIndex() >= 0 && hasKey;
        gui.mapRemove.enabled = gui.mapRemove.visible && hasKey;
        gui.mapReload.enabled = gui.mapReload.visible && hasKey;
        gui.mapCancel.enabled = gui.mapCancel.visible && (hasKey || boardKey != null);
    }

    /** One switch value as the snapshot carries it. */
    private static int value(NBTTagCompound data, int index) {
        return data.getInteger(TerminalContainer.settingKey(index));
    }

    /** A filter chip: bright while the filter is on, grey while it is off (the button has no other state colour). */
    private static String chip(boolean on, String label) {
        return (on ? "§a" : "§8") + label;
    }

    /** Hover labels of the six controls: they are text only, so each one spells its meaning out here. */
    private void hint(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        // A2: the delivery button explains both of its halves, because the Shift one has no control of its own.
        if (TerminalGui.inside(x, y, UPLOAD_X, UPLOAD_Y, UPLOAD_WIDTH, 16)) {
            gui.hint(gui.tr("upload_hint"), x, y);
            return;
        }
        // P2-B2: the four management switches, one line each; each one also names the three or two values it cycled.
        int[] switchY = {SWITCH_UPLOAD_Y, SWITCH_DISPLAY_Y, SWITCH_SLOTS_Y, SWITCH_SEARCH_Y};
        String[] switchHints = {"sw_upload_hint", "sw_display_hint", "sw_slots_hint", "sw_search_hint"};
        for (int i = 0; i < switchY.length; i++) {
            if (!TerminalGui.inside(x, y, SWITCH_X, switchY[i], SWITCH_WIDTH, 16)) continue;
            gui.hint(gui.tr(switchHints[i]), x, y);
            return;
        }
        // P2-B1: the three in-row buttons, one line each - a text button carries no label of its own beyond its face.
        // X2: the three in-row buttons act on the interface the header names, so without one they are grey and their
        // hover plate says nothing either - a hint over a button that cannot act reads like an instruction that works.
        boolean rowActs = selectedIndex() >= 0;
        if (TerminalGui.inside(x, y, ROW_X, ROW_UPLOAD_Y, ROW_WIDTH, 16)) {
            if (rowActs) gui.hint(gui.tr("row_upload_hint"), x, y);
            return;
        }
        if (TerminalGui.inside(x, y, ROW_X, ROW_OPEN_Y, ROW_WIDTH, 16)) {
            if (rowActs) gui.hint(gui.tr("row_open_hint"), x, y);
            return;
        }
        if (TerminalGui.inside(x, y, ROW_X, ROW_HIGHLIGHT_Y, ROW_WIDTH, 16)) {
            if (rowActs) gui.hint(gui.tr("row_highlight_hint"), x, y);
            return;
        }
        // W48: the five controls of the network view and, inside it, the three fields and the result rows.
        if (TerminalGui.inside(x, y, MODE_X, MODE_Y, MODE_WIDTH, 16)) {
            gui.hint(gui.tr(network() ? "mode_select_hint" : "mode_search_hint"), x, y);
            return;
        }
        if (TerminalGui.inside(x, y, FILTER_X, FILTER_Y, FILTER_WIDTH, 16)) {
            if (network()) gui.hint(gui.tr("filter_empty_hint"), x, y);
            return;
        }
        if (TerminalGui.inside(x, y, FILTER_X + FILTER_STEP, FILTER_Y, FILTER_WIDTH, 16)) {
            if (network()) gui.hint(gui.tr("filter_broken_hint"), x, y);
            return;
        }
        if (network()) {
            GuiTextField field = fieldAt(x, y);
            if (field != null) {
                gui.hint(gui.tr(field == gui.iName ? "search_name_hint"
                        : field == gui.iInput ? "search_input_hint" : "search_output_hint"), x, y);
                return;
            }
            int row = rowAt(x, y);
            if (row >= 0) {
                NBTTagCompound entry = search().getTagList("rows", 10).getCompoundTagAt(row);
                gui.hint(gui.fit(entry.getString("n") + "  " + entry.getInteger("x") + ","
                        + entry.getInteger("y") + "," + entry.getInteger("z") + "  " + rowHits(entry)
                        + "  " + gui.tr("search_row_hint"), 600), x, y);
                return;
            }
        }
        if (TerminalGui.inside(x, y, LOCATE_X, CONTROL_Y, CONTROL_WIDTH, 16)) {
            gui.hint(gui.tr("locate_hint"), x, y);
        } else if (TerminalGui.inside(x, y, RENAME_X, CONTROL_Y, CONTROL_WIDTH, 16)) {
            gui.hint(gui.tr("rename_hint"), x, y);
        } else {
            for (int i = 0; i < SCALE_HINTS.length; i++)
                if (TerminalGui.inside(x, y, SCALE_X + i * SCALE_STEP, SCALE_Y, SCALE_WIDTH, 16)) {
                    gui.hint(gui.tr(SCALE_HINTS[i]), x, y);
                    return;
                }
        }
    }
}
