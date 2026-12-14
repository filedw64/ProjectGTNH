package moze_intel.projecte.integration.ae2;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/**
 * Encoder column: the 3x3 crafting grid lives in the container, this panel owns everything around it - the 16x4 input
 * ghosts, the 16x2 output ghosts and their page counts, the typed amount panel of a ghost slot, the clear and factor
 * tools with their hover labels and the custom Nx panel.
 *
 * <p>The ghosts themselves are the terminal's protocol: a left click steps a slot by one (shift: a stack), the wheel
 * steps by one, sixteen or a factor of ten (see {@link TerminalContainer#scaled}), a middle click opens the typed
 * amount panel whose value is written with an "=" assignment.</p>
 */
@SideOnly(Side.CLIENT)
final class EncoderPanel extends TerminalPanel {

    static final int GHOST_X = 180, INPUT_Y = 144, OUTPUT_Y = 242;
    /**
     * Pager strips of the two regions: the arrow buttons and the wheel band that steps the same page. They sit directly
     * above their region, which is why they move with it when the layout is inverted.
     */
    static final int INPUT_ARROWS_Y = 126, OUTPUT_ARROWS_Y = 216;
    /**
     * AE2FC alignment ({@code PatternTerminal.Invert}): the two ghost regions swap bands. AE2FC swings its 4 column and
     * 16 column halves left/right because its grid is horizontal (GuiFluidPatternTerminalEx:163); this window stacks the
     * regions, so the same switch swings them over each other - output on top (2 rows at 144..180) and input below
     * (4 rows at 206..278). The two bands keep their own heights, so the whole column still ends where it did (278) and
     * no other control of the window moves.
     */
    static final int INVERTED_OUTPUT_Y = 144, INVERTED_INPUT_Y = 206, INVERTED_OUTPUT_ARROWS_Y = 126,
            INVERTED_INPUT_ARROWS_Y = 188;
    /**
     * AE2FC alignment: the two switches of the title band - "fluid prioritized" and "invert layout" (ids 88, 89). The
     * band above the encoder panel (y 4..20) holds only the "crafting" label at x 230..300 and the status button at
     * x 456..496, so 314..438 was empty background; the NC row label below starts at y 20.
     */
    static final int SWITCH_Y = 4, SWITCH_WIDTH = 60, PRIORITY_X = 314, INVERT_X = 378;
    /**
     * 3x3 手摆格的语义开关，占的是 3×3 与样板槽之间那条空带：<b>x 246..342、y 86..102</b>。
     *
     * <p><b>为什么不在标题带。</b>它原本接在 {@link #INVERT_X} 之后（442..490），实测被挤成两行——"编码态:关" 是五个汉字
     * 宽的字（≈45 px），48 px 的钮装不下，标签折成"编"/"状态"两块。标题带右侧的 442..490 也确实只剩这么宽，因为状态钮
     * 已经占到 456..496。</p>
     *
     * <p><b>为什么这条带是空的（逐项核过本文件的常量）。</b>上界 84 是 3×3 格的下沿（28..82 再加 2 px），下界 104 是
     * 书签/编码四钮的上沿（{@code ENCODE_Y = 106}）；左边 246 是数量框的右沿（{@code AMOUNT_X 180 + AMOUNT_WIDTH 62} = 242
     * 再留 4 px），右边 342 停在属性钮（{@code ATTR_SUBSTITUTE_X 316} 起）的正下沿——属性钮是 {@code ATTR_Y 72 +
     * ATTR_HEIGHT 14} = 72..86，与本钮 86 起<b>上下相邻不重叠</b>。宽 96 让"编码态:关"单行放下。</p>
     */
    static final int CRAFT_MODE_X = 246, CRAFT_MODE_Y = 86, CRAFT_MODE_WIDTH = 64;
    /**
     * Geometry of the typed amount field, shared by the three places that have to agree: initGui builds it, the
     * foreground layer draws it after GuiContainer has already translated by guiLeft/guiTop (GuiContainer.java:101,
     * :134), and mouseClicked tests the click after converting the same way, so all three use gui relative coordinates.
     */
    static final int AMOUNT_X = 180, AMOUNT_Y = 86, AMOUNT_WIDTH = 62, AMOUNT_HEIGHT = 14;
    /**
     * W31 encoder tools, one column left of the 3x3 grid: x 180..228 is free between the amount field (which ends at
     * y 100) and the crafting slots (which start at x 230). Clear is AE2's own ActionItems.CLOSE icon, the factors are
     * text buttons so the multiplier is readable at a glance.
     */
    static final int TOOLS_X = 180, TOOLS_Y = 28;
    /** Custom factor panel: a modal rectangle over the input ghosts, drawn like the craft amount panel. */
    static final int NX_X = 180, NX_Y = 148, NX_WIDTH = 170, NX_HEIGHT = 48;
    /** The tools, the amount field, the NC row and both ghost grids: 180..480 x 28..278. */
    private static final Rect RECT = new Rect(TOOLS_X, TOOLS_Y, 300, 252);
    /**
     * W58 NC region: one row of nine cells and its own encode button, in the free strip right of the 3x3 grid and above
     * the two encode buttons - x 316..478 is unused there (the encoding buttons start at y 106, the pattern slots end at
     * x 312) and y 20..74 holds nothing else, so no existing control moved for this. The button is drawn by this panel
     * instead of being a GuiButton: the button list of the window lives in TerminalGui, and the panel already owns the
     * clicks of its own rectangle (:mouseClicked, routed by TerminalGui:524).
     */
    static final int NC_X = 316, NC_Y = 30;
    static final int NC_BUTTON_X = 316, NC_BUTTON_Y = 54, NC_BUTTON_WIDTH = 96, NC_BUTTON_HEIGHT = 18;
    /**
     * The two encode buttons of the window (GuiButton ids 6 and 7) and the two material bookmarks (90, 91), sharing one
     * row. Four buttons of 42 pixels: the labels are four characters each ("编码合成", "编码增广", "严格书签", "广义书签")
     * and the font draws a CJK glyph nine pixels wide, so 42 leaves three pixels of padding on either side. Shrinking
     * this row is what pays for the two new keys - no other control of the window moves.
     */
    static final int ENCODE_Y = 106, ENCODE_HEIGHT = 18, ENCODE_WIDTH = 42, ENCODE_STEP = 44,
            BOOKMARK_STRICT_X = 316, BOOKMARK_WIDE_X = 360, ENCODE_CRAFTING_X = 404, ENCODE_PROCESSING_X = 448;
    /**
     * Cell states are painted as a wash behind the item, not as an outline: the icon has to stay the thing the eye
     * lands on. All three are 18% alpha, dark and desaturated, which reads as a tint on the panel background and never
     * as a warning light (the palette a player looks at for hours).
     */
    private static final int TINT_STORED = 0x2e3f8f4f, TINT_CRAFTABLE = 0x2e3a6ea8, TINT_MISSING = 0x2e9a3c3c;
    /**
     * P2-CD batch controls (ids 80..83), FIXPLACE3: the cells the player marked in the screenshot, one rectangle per
     * button, and every other place in this panel reads them from here.
     *
     * <p>80 ("轮换") and 81 ("=1") take the free column left of the grid, one under the other: the typed amount field ends
     * at y 100, the input ghosts start at y 144, and x 180..228 holds nothing in between (container slot 9 starts at
     * x 230, the two encode buttons at x 316). 82 ("替换") and 83 ("可替") take the 14 pixel seam between the NC encode
     * button, which ends at y 72, and the two encoding switches, which start at y 86 - so their height is the seam's,
     * not a button's.</p>
     */
    static final int ROTATE_X = 180, ROTATE_Y = 104, ROTATE_WIDTH = 48, ROTATE_HEIGHT = 18;
    static final int REDUCE_X = 180, REDUCE_Y = 124, REDUCE_WIDTH = 48, REDUCE_HEIGHT = 18;
    static final int ATTR_Y = 72, ATTR_HEIGHT = 14;
    static final int ATTR_SUBSTITUTE_X = 316, ATTR_SUBSTITUTE_WIDTH = 38;
    static final int ATTR_BESUBSTITUTE_X = 359, ATTR_BESUBSTITUTE_WIDTH = 40;
    /**
     * X1: width one hover plate may use, in font pixels. The plate draws at half scale, so the drawn block is at most
     * {@code HINT_WIDTH / 2 + 4} = 164 pixels wide - far inside the 500 pixel window - and a hint wraps instead of
     * being cut. Nothing is measured unless the cursor rests on the control the plate belongs to.
     */
    private static final int HINT_WIDTH = 320;
    /**
     * P2-CD encoding options (ids 84, 85), in the band between the NC button (it ends at y 72) and the two encode
     * buttons (they start at y 106). Both are as wide as the four management switches of the interface browser, which
     * is what their labels are shaped like ("%s" filled with on/off).
     */
    static final int OPTION_Y = 86, OPTION_WIDTH = 78, MERGE_X = 316, CYCLE_X = 398;
    /**
     * P2-E hot-ingot switch (button id 86). Both bands the earlier rounds used are full - the option band ends at x 476
     * and the two encode buttons start at y 106 - so the switch takes the free strip of the NC row: the NC button ends
     * at x 412 and the row of ghosts above it ends at y 48, which leaves 414..478 x 54..70 holding nothing but the
     * panel background. No existing coordinate moved for this.
     */
    static final int HOT_X = 414, HOT_Y = 54, HOT_WIDTH = 62;

    /** P2-E: the shipped alternatives and the snapshot string they were decoded from (see {@link #alternatives}). */
    private java.util.List<ItemStack> decoded;
    private String decodedFor = "";

    EncoderPanel(TerminalGui gui) {
        super(gui);
    }

    /** AE2FC's {@code PatternTerminal.Invert}: the two regions are stacked the other way round. */
    boolean inverted() {
        return gui.container.clientSnapshot.getInteger(TerminalHost.INVERTED) != 0;
    }

    /** Top of the input region of the current layout. */
    int inputY() { return inverted() ? INVERTED_INPUT_Y : INPUT_Y; }

    /** Top of the output region of the current layout. */
    int outputY() { return inverted() ? INVERTED_OUTPUT_Y : OUTPUT_Y; }

    /** Pager strip of the input region; the arrow buttons of the window are moved onto it every frame. */
    int inputArrowsY() { return inverted() ? INVERTED_INPUT_ARROWS_Y : INPUT_ARROWS_Y; }

    /** Pager strip of the output region. */
    int outputArrowsY() { return inverted() ? INVERTED_OUTPUT_ARROWS_Y : OUTPUT_ARROWS_Y; }

    /**
     * Which region a gui-relative y belongs to. Every region test in this panel goes through here instead of comparing
     * against a constant, because the two regions no longer have a fixed order once the layout can be inverted.
     */
    boolean inputBand(int y) {
        return y >= inputY() && y < inputY() + TerminalContainer.INPUT_ROWS * 18;
    }

    /** The page count of one region: the two regions have independent sizes, so they have independent page counts. */
    static int pages(boolean input) {
        return input ? TerminalContainer.PAGE_COUNT : TerminalContainer.OUTPUT_PAGE_COUNT;
    }

    @Override Rect getRectangle() {
        return RECT;
    }

    @Override void drawBackground(float partial, int mx, int my) {
        gui.panel(176, 4, 320, 122);
        // The two bands follow the regions: inverted, the short output band is the top one and the tall input band the
        // bottom one, which is the same 126..280 span the other way round.
        if (inverted()) {
            gui.panel(176, 124, 320, 60);
            gui.panel(176, 186, 320, 94);
        } else {
            gui.panel(176, 128, 320, 87);
            gui.panel(176, 218, 320, 61);
        }
        gui.grid(GHOST_X, inputY(), TerminalContainer.GHOST_COLUMNS, TerminalContainer.INPUT_ROWS);
        gui.grid(GHOST_X, outputY(), TerminalContainer.GHOST_COLUMNS, TerminalContainer.OUTPUT_ROWS);
        gui.grid(NC_X, NC_Y, TerminalContainer.NC_SIZE, 1);
        NBTTagCompound data = gui.container.clientSnapshot;
        // The three states, behind the items they describe (:ghostState): in stock, craftable only, or missing. Drawn
        // before the ghosts so the item always paints on top of its own tint.
        byte[] states = data.getByteArray("ghostState");
        for (int i = 0; i < TerminalContainer.INPUT_PAGE_SIZE; i++)
            tint(states, i, GHOST_X + i % TerminalContainer.GHOST_COLUMNS * 18,
                    inputY() + i / TerminalContainer.GHOST_COLUMNS * 18);
        for (int i = 0; i < TerminalContainer.OUTPUT_PAGE_SIZE; i++)
            tint(states, TerminalContainer.INPUT_PAGE_SIZE + i, GHOST_X + i % TerminalContainer.GHOST_COLUMNS * 18,
                    outputY() + i / TerminalContainer.GHOST_COLUMNS * 18);
        NBTTagList ghosts = data.getTagList("ghosts", 10);
        for (int i = 0; i < ghosts.tagCount() && i < TerminalContainer.INPUT_PAGE_SIZE; i++)
            ghost(ItemStack.loadItemStackFromNBT(ghosts.getCompoundTagAt(i)),
                    GHOST_X + i % TerminalContainer.GHOST_COLUMNS * 18, inputY() + i / TerminalContainer.GHOST_COLUMNS * 18);
        NBTTagList outputGhosts = data.getTagList("outputGhosts", 10);
        for (int i = 0; i < outputGhosts.tagCount() && i < TerminalContainer.OUTPUT_PAGE_SIZE; i++)
            ghost(ItemStack.loadItemStackFromNBT(outputGhosts.getCompoundTagAt(i)),
                    GHOST_X + i % TerminalContainer.GHOST_COLUMNS * 18, outputY() + i / TerminalContainer.GHOST_COLUMNS * 18);
        int hx = mx - gui.guiLeft(), hy = my - gui.guiTop();
        int hovered = ghostCell(hx, hy);
        if (hovered >= 0) {
            int top = inputBand(hy) ? inputY() : outputY();
            gui.fill(GHOST_X + hovered % TerminalContainer.GHOST_COLUMNS * 18,
                    top + hovered / TerminalContainer.GHOST_COLUMNS * 18, 16, 16, 0x35ffd070);
        }
        // No count label under these cells, unlike the two ghost regions: the amount of an NC cell is a constant (1 in
        // the editor, 0 in the pattern), so printing it would only suggest a number the player could change.
        NBTTagList ncGhosts = data.getTagList("ncGhosts", 10);
        for (int i = 0; i < ncGhosts.tagCount() && i < TerminalContainer.NC_SIZE; i++)
            gui.render(ItemStack.loadItemStackFromNBT(ncGhosts.getCompoundTagAt(i)), NC_X + i * 18, NC_Y);
    }

    @Override void drawBackgroundOverlay() {
        // The NC encode button paints on this layer so the ghost items of the row above it are never drawn over it.
        if (!gui.craftPanelOpen()) gui.panel(NC_BUTTON_X, NC_BUTTON_Y, NC_BUTTON_WIDTH, NC_BUTTON_HEIGHT);
        if (gui.nxOpen) gui.panel(NX_X, NX_Y, NX_WIDTH, NX_HEIGHT);
    }

    @Override void drawForeground(int mx, int my) {
        gui.text(gui.tr("crafting"), 230, 8, 0xe8efff);
        NBTTagCompound data = gui.container.clientSnapshot;
        // An open craft panel covers the middle of the screen, so the labels of the areas it hides step aside.
        if (!gui.craftPanelOpen()) {
            // FIXPLACE3: "轮换"/"=1" now fill x 180..228 of this very line, and the foreground layer is painted after the
            // button list, so the label starts 4 pixels right of the button column instead of running under it.
            // FIXPLACE3 moved "patterns" to x 232 because the batch buttons 80/81 own x 180..228 of the top band. With
            // the layout inverted the output label takes that band, so the two labels trade the two x positions with the
            // bands they belong to - otherwise whichever label lands on top would be painted over a button.
            boolean outputsOnTop = inverted();
            gui.text(gui.tr("patterns"), outputsOnTop ? 180 : 232, inputArrowsY() + 4, 0xe8efff);
            gui.text(gui.tr("outputs"), outputsOnTop ? 232 : 180, outputArrowsY() + 4, 0xe8efff);
            gui.text((data.getInteger("inputPage") + 1) + "/" + TerminalContainer.PAGE_COUNT, 400,
                    inputArrowsY() + 4, 0xffffff);
            // The output region has its own page count: the two regions are 256 and 128 cells over 64 and 32 cells a
            // page, which only happens to be four pages each.
            gui.text((data.getInteger("outputPage") + 1) + "/" + TerminalContainer.OUTPUT_PAGE_COUNT, 400,
                    outputArrowsY() + 4, 0xffffff);
            // The NC row and its button. The label is the only place the two words "not consumed" appear next to the
            // cells, so a row of items without it would read like a second input page.
            gui.small(gui.tr("nc_area"), NC_X, NC_Y - 10, 0xffaa00);
            gui.text(gui.tr("nc_encode_button"), NC_BUTTON_X + 6, NC_BUTTON_Y + 5, 0xffe066);
        }
        gui.text(gui.tr("amount_label"), AMOUNT_X, 74, gui.panelAction < 0 ? 0x777777 : 0xffe066);
        if (gui.panelIndex >= 0) gui.amount.drawTextBox();
        if (!gui.craftPanelOpen() && !gui.nxOpen) {
            attrDots();
            hoverAmount(mx, my);
            toolHints(mx, my);
            optionHints(mx, my);
            ncHints(mx, my);
            encodeHints(mx, my);
            switchHints(mx, my);
        }
    }

    @Override void drawForegroundOverlay(int mx, int my) {
        if (!gui.nxOpen) return;
        gui.text(gui.tr("nx_title"), NX_X + 6, NX_Y + 5, 0xffe066);
        // X1: the hint wraps under the field instead of being trimmed at 158 pixels (which cut the English text
        // "Positive integer; Shift+Enter divides" after "divi"). Both lines stay inside the modal rectangle.
        gui.plateWrapped(gui.tr("nx_hint"), NX_X + 6, NX_Y + 34, NX_WIDTH - 20, 0x999999);
        gui.factor.drawTextBox();
    }

    @Override boolean mouseClicked(int mx, int my, int button) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        // The factor panel is modal like the craft panels: only its own rectangle reacts (the dispatcher swallowed the
        // rest), and the click goes to the field first and to the button list second, as it always has.
        if (gui.nxOpen) {
            gui.factor.mouseClicked(x, y, button);
            gui.rawClick(mx, my, button);
            return true;
        }
        // The typed amount is drawn gui relative, so its click rect is gui relative too; the field itself wants the
        // absolute mouse position (GuiTextField.mouseClicked:446-457 compares it against xPosition).
        if (gui.panelIndex >= 0 && TerminalGui.inside(x, y, AMOUNT_X, AMOUNT_Y, AMOUNT_WIDTH, AMOUNT_HEIGHT)) {
            gui.amount.mouseClicked(x, y, button);
            return true;
        }
        // W58: the NC row and its encode button. Both are outside the two ghost grids on purpose - the row has no
        // amount to step and no page of its own - so they are answered before the ghost cells below.
        int nc = ncCell(x, y);
        if (nc >= 0) {
            // Any button empties the cell without a cursor stack; with one it writes that item as a not-consumed entry.
            // Ctrl sends it back into the input region instead (:toggleGhostNc).
            gui.send(GuiScreen.isCtrlKeyDown() ? TerminalContainer.ACTION_GHOST_NC_TOGGLE
                    : TerminalContainer.ACTION_SET_NC_GHOST, GuiScreen.isCtrlKeyDown()
                            ? TerminalContainer.NC_START + nc : nc, "");
            return true;
        }
        if (TerminalGui.inside(x, y, NC_BUTTON_X, NC_BUTTON_Y, NC_BUTTON_WIDTH, NC_BUTTON_HEIGHT)) {
            // The same two modifiers as the window's encode buttons: the NC button encodes into slot 10, into the
            // inventory (Shift) or into the inventory with the rest of the blanks (Ctrl+Shift).
            gui.send(TerminalContainer.ACTION_ENCODE_NC, 0, encodeText());
            return true;
        }
        // The two material bookmarks are real GuiButtons (ids 90, 91), so the click falls through this panel into the
        // window's button list; this panel only owns their hover plates (:encodeHints).
        int cell = ghostCell(x, y);
        if (cell >= 0 && button == 2) {
            boolean input = inputBand(y);
            openPanel(input ? 17 : 18, ghostPage(input ? "inputPage" : "outputPage",
                    input ? TerminalContainer.INPUT_PAGE_SIZE : TerminalContainer.OUTPUT_PAGE_SIZE) + cell);
            return true;
        }
        if (cell >= 0) {
            boolean input = inputBand(y);
            int index = ghostPage(input ? "inputPage" : "outputPage",
                    input ? TerminalContainer.INPUT_PAGE_SIZE : TerminalContainer.OUTPUT_PAGE_SIZE) + cell;
            int scale = input ? 17 : 18;
            if (button == 1) {
                // AE2 alignment: a right click on a fake slot is SPLIT_OR_PLACE_SINGLE, and all four of its branches
                // depend on the cursor stack, so the decision belongs on the server (:ghostRightClick). Shift+right
                // click keeps this window's own "clear the cell" gesture, which the reference mods do not have.
                if (GuiScreen.isShiftKeyDown()) gui.send(scale, index, "clear");
                else gui.send(TerminalContainer.ACTION_GHOST_RIGHT, dropSlot(x, y), "");
            } else if (button == 0) {
                // Ctrl+left click moves the cell between the input region and the not-consumed row. It is the shortest
                // path between the two, and the row is nine cells that are otherwise only reachable by dragging.
                if (GuiScreen.isCtrlKeyDown()) {
                    gui.send(TerminalContainer.ACTION_GHOST_NC_TOGGLE, dropSlot(x, y), "");
                } else if (gui.mc.thePlayer.inventory.getItemStack() != null)
                    gui.send(input ? (GuiScreen.isShiftKeyDown() ? 12 : 8) : 16, index,
                            GuiScreen.isShiftKeyDown() ? "fluid" : "");
                else gui.send(scale, index, "+1");
            }
            return true;
        }
        return false;
    }

    /**
     * Wheel over a ghost slot sends a size step to the server: one, sixteen with shift, or a factor of ten with ctrl so
     * the whole int32 range stays reachable (TerminalContainer.scaled handles the protocol).
     *
     * <p><b>P2-E: Shift turned into the cycle gesture.</b> Shift+wheel is the gesture the brief assigns to the
     * alternatives, so it now sends {@link TerminalContainer#ACTION_CYCLE_GHOST} instead of "16": the server owns the
     * candidate list and falls back to the sixteen step itself when a cell has fewer than two alternatives
     * ({@code TerminalContainer.cycleGhost}), which is why a cell without alternatives behaves exactly as before this
     * round. Ctrl keeps the precedence it had over Shift (the "*10" factor is checked first, unchanged), and the plain
     * wheel still sends "+1"/"-1". The NC row is the one addition: it had no wheel gesture at all - it lies outside both
     * ghost grids - so Shift+wheel there can only add behaviour, and without Shift it stays inert.</p>
     */
    @Override void mouseWheel(int x, int y, int delta) {
        int nc = ncCell(x, y);
        if (nc >= 0) {
            if (GuiScreen.isShiftKeyDown() && !GuiScreen.isCtrlKeyDown())
                gui.send(TerminalContainer.ACTION_CYCLE_GHOST, TerminalContainer.NC_START + nc, delta > 0 ? "+" : "-");
            return;
        }
        int cell = ghostCell(x, y);
        if (cell < 0) {
            if (TerminalGui.inside(x, y, GHOST_X, inputArrowsY(), 300, 18)) gui.send(14, delta > 0 ? -1 : 1, "");
            else if (TerminalGui.inside(x, y, GHOST_X, outputArrowsY(), 300, 18)) gui.send(15, delta > 0 ? -1 : 1, "");
            return;
        }
        boolean input = inputBand(y);
        int index = ghostPage(input ? "inputPage" : "outputPage",
                input ? TerminalContainer.INPUT_PAGE_SIZE : TerminalContainer.OUTPUT_PAGE_SIZE) + cell;
        if (GuiScreen.isCtrlKeyDown()) {
            gui.send(input ? 17 : 18, index, delta > 0 ? "*10" : "/10");
            return;
        }
        if (GuiScreen.isShiftKeyDown()) {
            gui.send(TerminalContainer.ACTION_CYCLE_GHOST, index, delta > 0 ? "+" : "-");
            return;
        }
        gui.send(input ? 17 : 18, index, delta > 0 ? "+1" : "-1");
    }

    @Override boolean keyTyped(char typed, int key) {
        // A factor panel owns the keyboard while it is open: Enter applies, Escape drops it.
        if (gui.nxOpen) {
            if (key == 28) {
                submitNx();
                return true;
            }
            if (key == 1) {
                closeNx();
                return true;
            }
            gui.factor.textboxKeyTyped(typed, key);
            return true;
        }
        // A craft panel outranks the typed amount, exactly as the old condition chain had it: its two panels are the
        // modal ones, so the field under them must not eat Return or Escape.
        if (gui.craftPanelOpen()) return false;
        if (gui.amount.isFocused()) {
            if (key == 28) {
                submitPanel();
                return true;
            }
            if (key == 1) {
                closePanel();
                return true;
            }
            gui.amount.textboxKeyTyped(typed, key);
            return true;
        }
        // Ctrl+Z steps the encoder column back one edit (:undoEncoder). Every field and panel above has already taken
        // the keyboard, so a text box keeps its own undo.
        if (GuiScreen.isCtrlKeyDown()) {
            if (key == 44) {
                gui.send(TerminalContainer.ACTION_ENCODER_UNDO, 0, "");
                return true;
            }
            // The editor clipboard, on the player rather than in this window: build a recipe once and paste it into the
            // next terminal (or after a relog) without going through NEI again.
            if (key == 46) {
                gui.send(TerminalContainer.ACTION_ENCODER_COPY, 0, "");
                return true;
            }
            if (key == 47) {
                gui.send(TerminalContainer.ACTION_ENCODER_PASTE, 0, "");
                return true;
            }
        }
        return false;
    }

    void openPanel(int action, int index) {
        gui.panelAction = action;
        gui.panelIndex = index;
        boolean input = action == 17;
        int visible = index % (input ? TerminalContainer.INPUT_PAGE_SIZE : TerminalContainer.OUTPUT_PAGE_SIZE);
        NBTTagList slots = gui.container.clientSnapshot.getTagList(input ? "ghosts" : "outputGhosts", 10);
        ItemStack current = visible < slots.tagCount() ? ItemStack.loadItemStackFromNBT(slots.getCompoundTagAt(visible)) : null;
        // P0: an empty cell has no amount to edit. Opening the field there showed "1" over nothing and the write was
        // silently refused by :scaleGhost, which reads as a button that does not work.
        if (current == null) return;
        gui.amount.setText(Integer.toString(TerminalContainer.ghostCount(current)));
        gui.amount.setFocused(true);
        gui.amount.setCursorPositionEnd();
        gui.search.setFocused(false);
    }

    void closePanel() {
        gui.panelAction = -1;
        gui.panelIndex = -1;
        gui.amount.setFocused(false);
    }

    /** Ghost count panel: the slot action goes out with an "=" assignment, so the slot is set, not stepped. */
    void submitPanel() {
        if (gui.panelIndex < 0 || gui.panelAction < 0) {
            closePanel();
            return;
        }
        String value = gui.amount.getText().trim();
        try {
            if (Integer.parseInt(value) < 1) return;
        } catch (NumberFormatException ignored) { return; }
        gui.send(gui.panelAction, gui.panelIndex, "=" + value);
        closePanel();
    }

    /** Feature 4b: the fixed factors. Shift turns the multiply into the matching divide (the text carries both). */
    void sendFactor(int factorValue) {
        gui.send(TerminalContainer.ACTION_ENCODER_SCALE, 0,
                (GuiScreen.isShiftKeyDown() ? "/" : "*") + factorValue);
    }

    /**
     * AE2/AE2FC alignment: the two encode buttons carry a modifier in their action text, the way the reference mods pack
     * AE2's {@code encodeAndMoveToInventory} into the same button (ContainerPatternTerm.java:199-214;
     * CPacketFluidPatternTermBtns:133-139 with values 0, 1 and 3).
     *
     * <p>Shift encodes into the player inventory instead of leaving the pattern in slot 10, Ctrl+Shift does the same and
     * also consumes the rest of the blank stack into the moved stack - AE2's {@code encodeWholeStack} and AE2FC's
     * "encode all" value. Without a modifier the click sends the empty text the button has always sent, so the plain
     * gesture is byte for byte the packet it was before this round.</p>
     */
    void sendEncode(boolean craft) {
        gui.send(craft ? 6 : 7, 0, encodeText());
    }

    /** The action text the three encode entry points share: "" plain, "1" into the bag, "3" into the bag with blanks. */
    private static String encodeText() {
        boolean shift = GuiScreen.isShiftKeyDown(), ctrl = GuiScreen.isCtrlKeyDown();
        return shift && ctrl ? "3" : shift ? "1" : "0";
    }

    void openNx() {
        gui.nxOpen = true;
        gui.factor.setText("2");
        gui.factor.setFocused(true);
        gui.factor.setCursorPositionEnd();
    }

    void closeNx() {
        gui.nxOpen = false;
        gui.factor.setFocused(false);
    }

    /** Accepts any positive integer; Shift + Enter divides by it, exactly like Shift on the fixed factors. */
    private void submitNx() {
        int value;
        try {
            value = Integer.parseInt(gui.factor.getText().trim());
        } catch (NumberFormatException ignored) {
            value = 0;
        }
        if (value >= 1) gui.send(TerminalContainer.ACTION_ENCODER_SCALE, 0,
                (GuiScreen.isShiftKeyDown() ? "/" : "*") + value);
        closeNx();
    }

    /** Cell of the NC row under the cursor, or -1. It has no page: the row is always the whole region. */
    private int ncCell(int x, int y) {
        if (x < NC_X || x >= NC_X + TerminalContainer.NC_SIZE * 18) return -1;
        if (y < NC_Y || y >= NC_Y + 18) return -1;
        return (x - NC_X) / 18;
    }

    /** Visible ghost cell of the current page, or -1 when the cursor is outside both ghost grids. */
    private int ghostCell(int x, int y) {
        if (x < GHOST_X || x >= GHOST_X + TerminalContainer.GHOST_COLUMNS * 18) return -1;
        if (inputBand(y))
            return (x - GHOST_X) / 18 + ((y - inputY()) / 18) * TerminalContainer.GHOST_COLUMNS;
        if (y >= outputY() && y < outputY() + TerminalContainer.OUTPUT_ROWS * 18)
            return (x - GHOST_X) / 18 + ((y - outputY()) / 18) * TerminalContainer.GHOST_COLUMNS;
        return -1;
    }

    int dropSlot(int x, int y) {
        int nc = ncCell(x, y);
        if (nc >= 0) return TerminalContainer.NC_START + nc;
        int cell = ghostCell(x, y);
        if (cell < 0) return -1;
        boolean input = inputBand(y);
        return (input ? TerminalContainer.INPUT_START : TerminalContainer.OUTPUT_START)
                + ghostPage(input ? "inputPage" : "outputPage",
                        input ? TerminalContainer.INPUT_PAGE_SIZE : TerminalContainer.OUTPUT_PAGE_SIZE) + cell;
    }

    private int ghostPage(String key, int pageSize) {
        return Math.min(gui.container.clientSnapshot.getInteger(key), Math.max(0, pages("inputPage".equals(key)) - 1))
                * pageSize;
    }

    /** One cell's wash; an empty cell carries {@code GHOST_EMPTY} and is left alone. */
    private void tint(byte[] states, int index, int x, int y) {
        if (states == null || index < 0 || index >= states.length) return;
        int colour = states[index] == TerminalContainer.GHOST_STORED ? TINT_STORED
                : states[index] == TerminalContainer.GHOST_CRAFTABLE ? TINT_CRAFTABLE
                        : states[index] == TerminalContainer.GHOST_MISSING ? TINT_MISSING : 0;
        if (colour != 0) gui.fill(x, y, 16, 16, colour);
    }

    /** The state of one visible cell, {@link TerminalContainer#GHOST_EMPTY} when the snapshot does not say. */
    private byte stateOf(boolean input, int cell) {
        byte[] states = gui.container.clientSnapshot.getByteArray("ghostState");
        int index = input ? cell : TerminalContainer.INPUT_PAGE_SIZE + cell;
        return states == null || index < 0 || index >= states.length ? TerminalContainer.GHOST_EMPTY : states[index];
    }

    /**
     * The two material bookmarks. Same NEI path as the craft confirm panel's "missing" button
     * ({@link CraftPanel#addBookmarks}), applied to the encoder column instead of an order:
     *
     * <p><b>Strict</b> hands NEI only the cells the network neither stores nor can craft - the list of things that have
     * to be fetched by hand. <b>Wide</b> adds the cells it does store, which is the list a player takes along when a
     * machine needs more than the network is holding. Cells the network can craft are in neither list: a pattern that
     * the network builds for you is not a material.</p>
     *
     * <p>Fluid cells are left out on purpose: a bookmark of an AE2FC drop would be a bookmark of an internal item, not
     * of the fluid, and NEI has no recipe to open on one.</p>
     */
    void bookmarkMaterials(boolean includeStored) {
        byte[] states = gui.container.clientSnapshot.getByteArray("ghostState");
        java.util.List<ItemStack> picked = new java.util.ArrayList<>();
        collect(gui.container.clientSnapshot.getTagList("ghosts", 10), states, 0, includeStored, picked);
        collect(gui.container.clientSnapshot.getTagList("outputGhosts", 10), states,
                TerminalContainer.INPUT_PAGE_SIZE, includeStored, picked);
        if (picked.isEmpty()) {
            flash(gui.tr("bookmark_none"), false);
            return;
        }
        boolean added = CraftPanel.addBookmarks(null, picked);
        flash(gui.trf(added ? "bookmark_added" : "bookmark_failed", picked.size()), !added);
    }

    private void collect(NBTTagList list, byte[] states, int base, boolean includeStored, java.util.List<ItemStack> out) {
        for (int i = 0; i < list.tagCount(); i++) {
            byte state = states != null && base + i < states.length ? states[base + i] : TerminalContainer.GHOST_EMPTY;
            boolean take = state == TerminalContainer.GHOST_MISSING
                    || (includeStored && state == TerminalContainer.GHOST_STORED);
            if (!take) continue;
            ItemStack stack = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
            if (stack == null || stack.getItem() == null) continue;
            if (AEIntegration.fluids() && FluidBridge.isFluid(stack)) continue;
            int amount = Math.max(1, TerminalContainer.ghostCount(stack));
            ItemStack entry = stack.copy();
            entry.stackSize = amount;
            NBTTagCompound tag = entry.getTagCompound() == null ? new NBTTagCompound()
                    : (NBTTagCompound) entry.getTagCompound().copy();
            tag.setInteger("Count", amount);
            entry.setTagCompound(tag);
            merge(out, entry);
        }
    }

    /** NEI reads the amount from the same stack twice over, so two cells of one item are one bookmark. */
    private static void merge(java.util.List<ItemStack> out, ItemStack entry) {
        for (ItemStack held : out) {
            if (held.getItem() != entry.getItem() || held.getItemDamage() != entry.getItemDamage()) continue;
            if (!ItemStack.areItemStackTagsEqual(held, entry)) continue;
            held.stackSize = Math.min(Integer.MAX_VALUE, held.stackSize + entry.stackSize);
            held.getTagCompound().setInteger("Count", held.stackSize);
            return;
        }
        out.add(entry);
    }

    private void flash(String text, boolean error) {
        gui.flash = text;
        gui.flashError = error;
        gui.flashAge = 0;
    }

    private void ghost(ItemStack stack, int x, int y) {
        if (stack == null) return;
        if (AEIntegration.fluids() && FluidBridge.isFluid(stack))
            gui.fluid(FluidBridge.fluid(stack), x, y);
        else gui.render(stack, x, y);
        int amount = TerminalContainer.ghostCount(stack);
        // A count of 0 in one of the two ghost regions is GT's "not consumed" marker (GTNEIDefaultHandler.java:546-548)
        // and is labelled instead of printing "0". W58 moved the regular way to say that into the NC row above, whose
        // cells carry no amount at all; a zero cell can still turn up here in a state written before that row existed,
        // and the encoder keeps honouring it (TerminalContainer.encode), so the label stays.
        if (amount <= 0) gui.count(gui.tr("nc"), x, y + 10, 0xffaa00);
        else gui.count(TerminalGui.format(amount), x, y + 10, 0xffffff);
    }

    /** Full int32 amount of the hovered ghost slot: ten digits never have to be hidden behind an abbreviation. */
    private void hoverAmount(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        int cell = ghostCell(x, y);
        if (cell < 0) return;
        NBTTagList list = gui.container.clientSnapshot.getTagList(inputBand(y) ? "ghosts" : "outputGhosts", 10);
        if (cell >= list.tagCount()) return;
        ItemStack stack = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(cell));
        if (stack == null) return;
        int amount = TerminalContainer.ghostCount(stack);
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add(stack.getDisplayName());
        lines.add(amount <= 0 ? gui.tr("nc") : Integer.toString(amount)
                + (AEIntegration.fluids() && FluidBridge.isFluid(stack) ? " mB" : ""));
        // The wash under the cell in words, because the colour alone would be a puzzle the first time.
        byte state = stateOf(inputBand(y), cell);
        lines.add(gui.tr(state == TerminalContainer.GHOST_STORED ? "state_stored"
                : state == TerminalContainer.GHOST_CRAFTABLE ? "state_craftable" : "state_missing"));
        // P2-E: while this cell is the one the wheel last cycled, say where it sits in its list and name the entry the
        // server shipped for that position. This is also the only reader of "cycleList" - the field travels because
        // something reads it, not for symmetry.
        NBTTagCompound data = gui.container.clientSnapshot;
        int slot = dropSlot(x, y);
        if (slot >= 0 && slot == data.getInteger("cycleSlot")) {
            java.util.List<ItemStack> shown = alternatives(data);
            int index = data.getInteger("cycleIndex");
            ItemStack current = index >= 0 && index < shown.size() ? shown.get(index) : null;
            lines.add(gui.trf("cycle_hint", index + 1, data.getInteger("cycleCount"),
                    current == null ? "" : current.getDisplayName()));
        }
        // The gesture list as three short lines instead of one long one: a tooltip has no wrapping, so a single line ran
        // off the right edge of the screen and the tail of it (the clipboard keys) was never readable.
        lines.add(gui.tr("encoder_gestures_put"));
        lines.add(gui.tr("encoder_gestures_move"));
        lines.add(gui.tr("encoder_gestures_keys"));
        lines.add(gui.tr("cycle_gesture"));
        gui.tooltip(lines, x, y);
    }

    /**
     * P2-E: the decoded alternatives of the last cycle, cached against the snapshot string that carried them so a
     * tooltip drawn on ten consecutive frames decodes once. The list is the server's own order, so index {@code n} here
     * is the entry the server holds for {@code cycleIndex} {@code n}.
     */
    private java.util.List<ItemStack> alternatives(NBTTagCompound data) {
        String text = data.getString("cycleList");
        if (decoded == null || !text.equals(decodedFor)) {
            decoded = GhostAlternatives.decode(text);
            decodedFor = text;
        }
        return decoded;
    }

    /**
     * W58 hover labels of the two NC controls. They exist because the two encode buttons are next to each other and do
     * different things: the panel's own button writes the NC row into the pattern, the window's two buttons (ids 6 and
     * 7) ignore it - so hovering the ones that ignore it says so, but only while the row actually holds something and
     * there is a hint worth giving.
     */
    private void ncHints(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (ncCell(x, y) >= 0) {
            // X1: the plate wraps and keeps itself inside the window, so the manual x clamp this call used to do is gone
            // with the trim that made it necessary.
            gui.plateWrapped(gui.tr("nc_cell_hint"), x - 8, y + 20, HINT_WIDTH, 0xffff66);
            return;
        }
        if (TerminalGui.inside(x, y, NC_BUTTON_X, NC_BUTTON_Y, NC_BUTTON_WIDTH, NC_BUTTON_HEIGHT)) {
            gui.plateWrapped(gui.tr("nc_encode_hint"), NC_BUTTON_X, NC_BUTTON_Y + NC_BUTTON_HEIGHT + 2, HINT_WIDTH,
                    0xffff66);
            return;
        }
        if (!ncOccupied()) return;
        if (TerminalGui.inside(x, y, ENCODE_CRAFTING_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT)
                || TerminalGui.inside(x, y, ENCODE_PROCESSING_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT))
            gui.plateWrapped(gui.tr("nc_ignored_hint"), ENCODE_PROCESSING_X, ENCODE_Y + ENCODE_HEIGHT + 2, HINT_WIDTH,
                    0xffff66);
    }

    /**
     * AE2/AE2FC alignment: the two modifiers of the encode buttons. Shown on the buttons themselves unless the NC plate
     * above already owns that band, which is also the only case where both lines would say something.
     */
    private void encodeHints(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        // The two bookmarks always explain themselves: they are the only keys of this row that do something outside the
        // window (they write NEI's bookmark panel), which a label alone cannot say.
        if (TerminalGui.inside(x, y, BOOKMARK_STRICT_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT)) {
            gui.plateWrapped(gui.tr("bookmark_strict_hint"), BOOKMARK_STRICT_X, ENCODE_Y + ENCODE_HEIGHT + 2,
                    HINT_WIDTH, 0xffff66);
            return;
        }
        if (TerminalGui.inside(x, y, BOOKMARK_WIDE_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT)) {
            gui.plateWrapped(gui.tr("bookmark_wide_hint"), BOOKMARK_WIDE_X, ENCODE_Y + ENCODE_HEIGHT + 2, HINT_WIDTH,
                    0xffff66);
            return;
        }
        if (ncOccupied()) return;
        if (TerminalGui.inside(x, y, ENCODE_CRAFTING_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT)
                || TerminalGui.inside(x, y, ENCODE_PROCESSING_X, ENCODE_Y, ENCODE_WIDTH, ENCODE_HEIGHT))
            gui.plateWrapped(gui.tr("encode_modifier_hint"), ENCODE_PROCESSING_X, ENCODE_Y + ENCODE_HEIGHT + 2,
                    HINT_WIDTH, 0xffff66);
    }

    /** AE2FC alignment: the two switches of the title band, one plate each, plus the hand-grid mode switch of its own band. */
    private void switchHints(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (TerminalGui.inside(x, y, PRIORITY_X, SWITCH_Y, SWITCH_WIDTH, 16))
            gui.plateWrapped(gui.tr("sw_prioritize_hint"), PRIORITY_X, SWITCH_Y + 18, HINT_WIDTH, 0xffff66);
        else if (TerminalGui.inside(x, y, INVERT_X, SWITCH_Y, SWITCH_WIDTH, 16))
            gui.plateWrapped(gui.tr("sw_invert_hint"), INVERT_X, SWITCH_Y + 18, HINT_WIDTH, 0xffff66);
        // Its plate hangs below the button like the other two do, so it covers the bookmark/encode row while hovered -
        // the same trade the two title-band plates already make over the 3x3 grid's top row.
        else if (TerminalGui.inside(x, y, CRAFT_MODE_X, CRAFT_MODE_Y, CRAFT_MODE_WIDTH, 16))
            gui.plateWrapped(gui.tr("sw_craft_mode_hint"), CRAFT_MODE_X, CRAFT_MODE_Y + 18, HINT_WIDTH, 0xffff66);
    }

    /** True when the NC row holds at least one cell, which is what makes the "ignored by this button" hint worth its ink. */
    private boolean ncOccupied() {
        NBTTagList list = gui.container.clientSnapshot.getTagList("ncGhosts", 10);
        for (int i = 0; i < list.tagCount(); i++)
            if (!list.getCompoundTagAt(i).hasNoTags()) return true;
        return false;
    }

    /**
     * P2-CD: the state of the two attribute flags. The GuiButton of each one (id 82, 83) carries the flag's name as its
     * label; the value is this 4x4 mark in the button's left padding, bright while the flag is on and dark while it is
     * off. It is painted from the foreground layer, which runs after the button list (GuiContainer:98 then :134), so the
     * mark always lands on its own button. Reading two booleans from the snapshot is the whole per frame cost - the
     * flags themselves are only ever written by a click.
     */
    private void attrDots() {
        attribute(ATTR_SUBSTITUTE_X, gui.attr(TerminalContainer.ATTR_SUBSTITUTE));
        attribute(ATTR_BESUBSTITUTE_X, gui.attr(TerminalContainer.ATTR_BE_SUBSTITUTE));
    }

    private void attribute(int x, boolean on) {
        // FIXPLACE3: 4 pixels from the left edge of its own button and centred in the 14 pixel height, so the mark sits
        // inside the rect the GuiButton fills instead of beside it.
        gui.badge(x + 4, ATTR_Y + (ATTR_HEIGHT - 4) / 2, on ? 0xff7cf07c : 0xff39435a);
    }

    /**
     * Hover labels of the encoder tools: the clear button is only an icon and a bare factor needs its Shift meaning.
     *
     * <p>X1: every plate here wraps its text instead of trimming it, and each one hangs where it cannot cover the control
     * it explains while it grows. The two tool plates therefore go <em>above</em> the tool column (y 4..26 is the only
     * empty band there); below them sits the typed amount field (y 85..101), which a grown plate would bury.</p>
     */
    private void toolHints(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (TerminalGui.inside(x, y, TOOLS_X, TOOLS_Y, 16, 16)) {
            gui.plateWrappedAbove(gui.tr("clear"), TOOLS_X, TOOLS_Y - 2, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, TOOLS_X + 20, TOOLS_Y, 28, 16)
                || TerminalGui.inside(x, y, TOOLS_X, TOOLS_Y + 18, 46, 16)
                || TerminalGui.inside(x, y, TOOLS_X, TOOLS_Y + 36, 46, 16)) {
            gui.plateWrappedAbove(gui.tr("scale_hint"), TOOLS_X, TOOLS_Y - 2, HINT_WIDTH, 0xffff66);
        }
        // FIXPLACE3: the four batch plates follow the cursor instead of hanging under the row. The bands around the two
        // new button pairs are taken (the amount field and the ghosts below 80/81, the encoding switches under 82/83), so
        // a fixed anchor has nowhere left to go; a cursor anchor cannot land on a slot at all, and it is the anchor the
        // rest of this window already uses (TerminalGui.hint). Long hints still wrap instead of being trimmed.
        if (TerminalGui.inside(x, y, ROTATE_X, ROTATE_Y, ROTATE_WIDTH, ROTATE_HEIGHT)) {
            gui.plateWrappedAtCursor(gui.tr("rotate_hint"), x, y, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, REDUCE_X, REDUCE_Y, REDUCE_WIDTH, REDUCE_HEIGHT)) {
            gui.plateWrappedAtCursor(gui.tr("ratio_hint"), x, y, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, ATTR_SUBSTITUTE_X, ATTR_Y, ATTR_SUBSTITUTE_WIDTH, ATTR_HEIGHT)) {
            gui.plateWrappedAtCursor(gui.tr("attr_substitute_hint"), x, y, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, ATTR_BESUBSTITUTE_X, ATTR_Y, ATTR_BESUBSTITUTE_WIDTH, ATTR_HEIGHT)) {
            gui.plateWrappedAtCursor(gui.tr("attr_besubstitute_hint"), x, y, HINT_WIDTH, 0xffff66);
        }
    }

    /** Hover labels of the two encoding options (ids 84, 85); their buttons are labelled already, the plate explains. */
    private void optionHints(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        // Above the switches, not below them: the two encode buttons start at y 106, and a plate under them would be
        // painted over their top edge (the foreground layer runs after the button list).
        if (TerminalGui.inside(x, y, MERGE_X, OPTION_Y, OPTION_WIDTH, 16)) {
            gui.plateWrappedAbove(gui.tr("sw_merge_hint"), MERGE_X, OPTION_Y - 2, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, CYCLE_X, OPTION_Y, OPTION_WIDTH, 16)) {
            gui.plateWrappedAbove(gui.tr("sw_cycle_hint"), CYCLE_X, OPTION_Y - 2, HINT_WIDTH, 0xffff66);
        } else if (TerminalGui.inside(x, y, HOT_X, HOT_Y, HOT_WIDTH, 16)) {
            // FIXPLACE3: this plate used to hang at (276,72), which is now the row of the "替换"/"可替" buttons, so it
            // follows the cursor like the four batch plates above.
            gui.plateWrappedAtCursor(gui.tr("sw_hot_ingot_hint"), x, y, HINT_WIDTH, 0xffff66);
        }
    }
}
