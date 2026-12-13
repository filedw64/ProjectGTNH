package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.inventory.Slot;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>The whitelist page of one frequency</b> (window id {@code PEGTHatchGuiHandler#PE_GUI_NYAR_FILTER}): two tabs
 * {@code [Items][Fluids]}, nine cells with a retention box beside each, one pool summary line, then the player's
 * inventory.
 *
 * <p><b>Three gestures, three operations, and not one of them a local write.</b> A left click on a cell asks the server to
 * record what the cursor holds ({@link PeNyarFilterMessage#PE_OP_MARK}); a right click clears it
 * ({@link PeNyarFilterMessage#PE_OP_CLEAR}); the wheel over a retention box steps the number and a click on the number types
 * one ({@link PeNyarFilterMessage#PE_OP_KEEP}). Every answer is the whole page
 * ({@link PEGTHatchNetwork.NyarPanelMessage}), so a value the server clamped comes back as what it stored - and after a
 * reconnect the page shows the server's numbers rather than anything this side remembered, because the mirror it draws is
 * filled by that message and by nothing else.</p>
 *
 * <p><b>Why the wheel needs a local copy of what it just asked for.</b> A wheel notch is not a click: several of them
 * arrive inside one server tick, and each one has to build on the previous one instead of on the number the server has not
 * answered yet. So a step is computed from {@code pending[cell]} while that entry still differs from the answer, and the
 * entry is dropped the moment the answer agrees with it ({@link #updateScreen()}). Nothing is ever shown that was not either
 * sent or answered - a pending number is one that went out on the wire.</p>
 *
 * <p><b>No texture.</b> The window, the tabs, the wells and the retention boxes are all {@code drawRect}, the same way
 * {@link PEGTHatchWirelessFilterGui} and {@link PEGTHatchGasChamberGui} draw theirs.</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchNyarFilterGui extends GuiContainer {

    private static final int WELL_SIDE = 18;
    private static final int WELL_BORDER = 1;

    private static final int COLOR_PANEL = 0xC0101010;
    private static final int COLOR_WELL_EDGE = 0xFF373737;
    private static final int COLOR_WELL = 0xFF8B8B8B;
    private static final int COLOR_KEEP_EDGE = 0xFF2A2A2A;
    private static final int COLOR_KEEP = 0xFF1C1C1C;
    private static final int COLOR_KEEP_FOCUS = 0xFF2E4A6A;
    private static final int COLOR_RULE = 0xFF404040;
    private static final int COLOR_TEXT = 0xFFFFFF;
    private static final int COLOR_DIM = 0xA0A0A0;
    private static final int COLOR_WARN = 0xFF5555;
    private static final int COLOR_TAB_ACTIVE = 0xAA3355AA;
    private static final int COLOR_TAB_HOVER = 0x66334477;
    private static final int COLOR_TAB_IDLE = 0x55000000;

    private final PEGTHatchNyarFilterContainer container;
    private static final int STOCK_TAB = 2;
    private static final int ITEMS = 1, FLUIDS = 2, PREVIOUS = 3, NEXT = 4, REFRESH = 5, REFLOW = 6;
    private static final int FIRST_ROW = 64, ROW_HEIGHT = 12;
    private boolean stockView, stockFluids, filterRequested;
    private int requestedPage;
    private PeNyarStockMessage.Reply displayed, lastReflow;

    /**
     * The one retention field, retargeted by {@link #pe$editKeep(int)}; {@code null} while no number is being typed. One
     * field and not nine, because only one box can be edited at a time and a field per box would have to be re-laid out
     * on every tab switch.
     */
    private GuiTextField keepField;
    /** The cell whose retention {@link #keepField} edits, or -1. */
    private int keepCell = -1;
    /** Retention values this side has sent and not yet seen answered, index parallel with the cells. */
    private final long[] pending = new long[PEGTHatchNyarFilterContainer.PE_CELLS];
    private final boolean[] pendingSet = new boolean[PEGTHatchNyarFilterContainer.PE_CELLS];

    public PEGTHatchNyarFilterGui(PEGTHatchNyarFilterContainer container) {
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
        keepField = null;
        keepCell = -1;
        filterRequested = false;
        if (stockView) stockButtons();
    }

    /**
     * Drops a pending retention once the answer agrees with it: from then on the number on screen is the server's and a
     * later notch builds on that instead of on a request that has already landed.
     */
    @Override
    public void updateScreen() {
        super.updateScreen();
        // FML assigns windowId after initGui. Ask only once it is available on the client tick.
        if (!filterRequested && container.windowId > 0) {
            PeNyarFilterMessage.send(container, PeNyarFilterMessage.PE_OP_REQUEST, container.page(), 0, 0L);
            filterRequested = true;
        }
        if (stockView && container.stockReply != null && displayed != container.stockReply) {
            displayed = container.stockReply;
            requestedPage = displayed.page;
            if (displayed.reflow) lastReflow = displayed;
            stockButtons();
        }
        for (int i = 0; i < PEGTHatchNyarFilterContainer.PE_CELLS; i++) {
            if (pendingSet[i] && container.pe$keep(i) == pending[i]) pendingSet[i] = false;
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        // A click outside the field commits it, the rule every typed field of this mod follows: a number typed and then
        // abandoned by clicking the next cell must not be lost.
        if (keepField != null && !pe$insideKeepBox(mouseX, mouseY, keepCell)) pe$commitKeepField();
        final int tab = pe$hitTab(mouseX, mouseY);
        if (tab >= 0) {
            if (button != 0) return;
            if (tab == STOCK_TAB) {
                if (!stockView && container.session != 0 && container.pe$active()) {
                    stockView = true;
                    stockFluids = container.pe$fluidPage();
                    for (Object slot : container.inventorySlots) ((Slot) slot).xDisplayPosition -= 10000;
                    requestStock(PeNyarStockMessage.REFRESH, 0);
                }
            } else {
                if (stockView) {
                    for (Object slot : container.inventorySlots) ((Slot) slot).xDisplayPosition += 10000;
                    stockView = false;
                    buttonList.clear();
                    PeNyarFilterMessage.send(container, PeNyarFilterMessage.PE_OP_REQUEST, (byte) tab, 0, 0L);
                }
                if (tab != container.page()) java.util.Arrays.fill(pendingSet, false);
                container.pe$setPage(tab);
            }
            return;
        }
        if (stockView) {
            if (button == 0) {
                for (Object obj : buttonList) {
                    GuiButton control = (GuiButton) obj;
                    if (control.mousePressed(mc, mouseX, mouseY)) {
                        actionPerformed(control);
                        break;
                    }
                }
            }
            return;
        }
        final int cell = pe$cellAt(mouseX, mouseY);
        if (cell >= 0 && (button == 0 || button == 1)) {
            PeNyarFilterMessage.send(container, button == 0 ? PeNyarFilterMessage.PE_OP_MARK : PeNyarFilterMessage.PE_OP_CLEAR,
                container.page(), cell, 0L);
            return;
        }
        final int keep = pe$keepAt(mouseX, mouseY);
        if (keep >= 0 && button == 0) {
            pe$editKeep(keep);
            return;
        }
        super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * The wheel over a retention box steps it. The step ladder is 1 / 10 / 100 by the size of the number - so a small
     * number moves in single items and a large one in hundreds - and Shift multiplies it by ten, which is the coarse move
     * for a retention of a whole storage bus' worth.
     */
    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        if (stockView) return;
        final int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        final int mouseX = Mouse.getEventX() * width / mc.displayWidth;
        final int mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        final int cell = pe$keepAt(mouseX, mouseY);
        if (cell < 0) return;
        final long current = pe$keepShown(cell);
        final long step = pe$keepStep(current) * (isShiftKeyDown() ? 10L : 1L);
        pe$sendKeep(cell, current + (wheel > 0 ? step : -step));
    }

    @Override
    protected void keyTyped(char typed, int code) {
        if (keepField != null && keepField.isFocused()) {
            // Escape abandons the text, Enter commits it, everything else is the field's own handling - the same three
            // branches every typed field of the hatch panels has.
            if (code == Keyboard.KEY_ESCAPE) {
                keepField = null;
                keepCell = -1;
                return;
            }
            if (code == Keyboard.KEY_RETURN) {
                pe$commitKeepField();
                return;
            }
            keepField.textboxKeyTyped(typed, code);
            pe$digitsOnly(keepField);
            return;
        }
        if (code == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(null);
            return;
        }
        super.keyTyped(typed, code);
    }

    /**
     * Only digits reach the field. {@code GuiTextField} takes anything - letters, a pasted word - and a text that does not
     * parse would otherwise have to be rejected on submit, which reads as "my typing did nothing".
     */
    private static void pe$digitsOnly(GuiTextField field) {
        final String text = field.getText();
        if (text == null || text.isEmpty()) return;
        final StringBuilder kept = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c >= '0' && c <= '9') kept.append(c);
        }
        if (kept.length() != text.length()) field.setText(kept.toString());
    }

    /** The ladder: 1 up to a hundred, 10 up to ten thousand, 100 above that. Shift multiplies whatever it answers. */
    private static long pe$keepStep(long value) {
        final long magnitude = value < 0L ? 0L : value;
        if (magnitude < 100L) return 1L;
        if (magnitude < 10000L) return 10L;
        return 100L;
    }

    /** Starts typing one retention: the box becomes a field holding the number it shows. */
    private void pe$editKeep(int cell) {
        keepCell = cell;
        keepField = new GuiTextField(
            Minecraft.getMinecraft().fontRenderer,
            guiLeft + container.pe$keepX(cell),
            guiTop + container.pe$keepY(cell) + 4,
            container.pe$keepWidth(),
            10);
        // Ten digits: the page's own ceiling is 2147483647, so this is a comfort limit that exactly covers it.
        keepField.setMaxStringLength(10);
        keepField.setText(Long.toString(pe$keepShown(cell)));
        keepField.setFocused(true);
    }

    /** Commits the typed number, or drops it if it is not one. Empty or unparseable text leaves the number untouched. */
    private void pe$commitKeepField() {
        final GuiTextField field = keepField;
        final int cell = keepCell;
        keepField = null;
        keepCell = -1;
        if (field == null || cell < 0) return;
        final String text = field.getText() == null ? "" : field.getText().trim();
        if (text.isEmpty()) return;
        final long value;
        try {
            value = Long.parseLong(text);
        } catch (NumberFormatException notANumber) {
            // The text is dropped and the box goes back to the number it had: a field that kept the bad text would show
            // a value the block does not hold.
            return;
        }
        pe$sendKeep(cell, value);
    }

    /** Sends one absolute retention and remembers it until the answer agrees (see the class comment on pending). */
    private void pe$sendKeep(int cell, long value) {
        final long clamped = value < 0L ? 0L
            : (value > PeNyarFilterMessage.PE_KEEP_MAX ? PeNyarFilterMessage.PE_KEEP_MAX : value);
        pending[cell] = clamped;
        pendingSet[cell] = true;
        PeNyarFilterMessage.send(container, PeNyarFilterMessage.PE_OP_KEEP, container.page(), cell, clamped);
    }

    /** What the box shows: what this side last asked for while that is unanswered, otherwise the server's number. */
    private long pe$keepShown(int cell) {
        return pendingSet[cell] ? pending[cell] : container.pe$keep(cell);
    }

    /** Which cell the cursor is over, or -1. */
    private int pe$cellAt(int mouseX, int mouseY) {
        final int relX = mouseX - guiLeft;
        final int relY = mouseY - guiTop;
        for (int cell = 0; cell < PEGTHatchNyarFilterContainer.PE_CELLS; cell++) {
            if (pe$inside(
                relX,
                relY,
                container.pe$cellX(cell),
                container.pe$cellY(cell),
                container.pe$cellSide(),
                container.pe$cellSide())) {
                return cell;
            }
        }
        return -1;
    }

    /** Which retention box the cursor is over, or -1. */
    private int pe$keepAt(int mouseX, int mouseY) {
        for (int cell = 0; cell < PEGTHatchNyarFilterContainer.PE_CELLS; cell++) {
            if (pe$insideKeepBox(mouseX, mouseY, cell)) return cell;
        }
        return -1;
    }

    private boolean pe$insideKeepBox(int mouseX, int mouseY, int cell) {
        if (cell < 0) return false;
        return pe$inside(
            mouseX - guiLeft,
            mouseY - guiTop,
            container.pe$keepX(cell),
            container.pe$keepY(cell),
            container.pe$keepWidth(),
            container.pe$keepHeight());
    }

    private static boolean pe$inside(int x, int y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    /** Which tab the cursor is over; the gap between the two belongs to neither. */
    private int pe$hitTab(int mouseX, int mouseY) {
        final int top = guiTop + container.tabY();
        if (mouseY < top || mouseY >= top + container.tabHeight()) return -1;
        for (int i = 0; i <= STOCK_TAB; i++) {
            final int left = guiLeft + container.tabX(i);
            if (mouseX >= left && mouseX < left + container.tabWidth()) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        // The field is drawn after the window (its coordinates are absolute, like every typed field of this mod) and the
        // tooltips last, so a tooltip is never painted under it.
        if (stockView) {
            int row = (mouseY - guiTop - FIRST_ROW) / ROW_HEIGHT;
            if (displayed != null && mouseY >= guiTop + FIRST_ROW && mouseX >= guiLeft + container.edge()
                && mouseX < guiLeft + xSize - container.edge() && row >= 0 && row < displayed.rows.length) {
                PeNyarStock.Row r = displayed.rows[row];
                String identity = "ID " + r.id + (stockFluids ? "" : ":" + r.damage)
                    + (r.variant.isEmpty() ? "" : " · NBT " + r.variant);
                List<String> lines = new ArrayList<>(fontRendererObj.listFormattedStringToWidth(rowName(r), Math.min(220, width - 20)));
                lines.add(identity);
                lines.addAll(fontRendererObj.listFormattedStringToWidth(
                    r.exactAmount + " " + (stockFluids ? "mB" : tr("items_unit")), Math.min(220, width - 20)));
                drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
            }
            return;
        }
        if (keepField != null) keepField.drawTextBox();
        pe$drawCellTooltip(mouseX, mouseY);
        pe$drawKeepTooltip(mouseX, mouseY);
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
        if (stockView) return;
        for (int cell = 0; cell < PEGTHatchNyarFilterContainer.PE_CELLS; cell++) {
            pe$drawWell(guiLeft + container.pe$cellX(cell), guiTop + container.pe$cellY(cell));
            pe$drawKeepBox(cell);
        }
        // The player's inventory wells, exactly as the container laid them out.
        for (Object object : container.inventorySlots) {
            final Slot slot = (Slot) object;
            if (slot.xDisplayPosition < 0) continue;
            pe$drawWell(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
        drawRect(
            guiLeft + container.edge(),
            guiTop + container.poolTop() - 2,
            guiLeft + xSize - container.edge(),
            guiTop + container.poolTop() - 1,
            COLOR_RULE);
    }

    private void pe$drawWell(int x, int y) {
        drawRect(x - WELL_BORDER, y - WELL_BORDER, x + WELL_SIDE + WELL_BORDER, y + WELL_SIDE + WELL_BORDER,
            COLOR_WELL_EDGE);
        drawRect(x, y, x + WELL_SIDE, y + WELL_SIDE, COLOR_WELL);
    }

    /** The retention box: one flat rect with a one pixel frame, highlighted while it is the one being typed into. */
    private void pe$drawKeepBox(int cell) {
        final int left = guiLeft + container.pe$keepX(cell);
        final int top = guiTop + container.pe$keepY(cell);
        final int right = left + container.pe$keepWidth();
        final int bottom = top + container.pe$keepHeight();
        drawRect(left, top, right, bottom, keepCell == cell ? COLOR_KEEP_FOCUS : COLOR_KEEP);
        drawRect(left, top, right, top + 1, COLOR_KEEP_EDGE);
        drawRect(left, bottom - 1, right, bottom, COLOR_KEEP_EDGE);
        drawRect(left, top, left + 1, bottom, COLOR_KEEP_EDGE);
        drawRect(right - 1, top, right, bottom, COLOR_KEEP_EDGE);
    }

    private void pe$drawTabs(int originX, int originY, int mouseX, int mouseY) {
        final int hover = pe$hitTab(mouseX, mouseY);
        for (int i = 0; i <= STOCK_TAB; i++) {
            final boolean active = i == (stockView ? STOCK_TAB : container.page());
            final int fill = active ? COLOR_TAB_ACTIVE : (hover == i ? COLOR_TAB_HOVER : COLOR_TAB_IDLE);
            final int left = originX + container.tabX(i);
            final int top = originY + container.tabY();
            drawRect(left, top, left + container.tabWidth(), top + container.tabHeight(), fill);
            final boolean available = i != STOCK_TAB || (container.session != 0 && container.pe$active());
            final String label = (active ? "\u00a7f" : available ? "\u00a77" : "\u00a78") + pe$tabLabel(i);
            fontRendererObj.drawStringWithShadow(
                label,
                left + (container.tabWidth() - fontRendererObj.getStringWidth(label)) / 2,
                top + 3,
                COLOR_TEXT);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRendererObj.drawString(stockView ? tr("tab") : pe$title(), container.edge(), container.titleY(), COLOR_TEXT);
        final String where = pe$whereText();
        fontRendererObj.drawString(
            where,
            xSize - container.edge() - fontRendererObj.getStringWidth(where),
            container.titleY(),
            container.pe$freq() >= PeNyarNet.PE_MIN_FREQ ? COLOR_DIM : COLOR_WARN);
        if (stockView) {
            drawStock();
            return;
        }
        for (int cell = 0; cell < PEGTHatchNyarFilterContainer.PE_CELLS; cell++) {
            // Where the page's marks are drawn: the item itself, or the fluid's display stack on the fluid tab. The mirror
            // is the only source, so an icon is always something the server sent.
            final ItemStack stack = container.pe$cellStack(cell);
            if (stack != null) {
                itemRender.renderItemAndEffectIntoGUI(
                    fontRendererObj,
                    mc.getTextureManager(),
                    stack,
                    container.pe$cellX(cell) + 1,
                    container.pe$cellY(cell) + 1);
            }
            if (keepCell == cell) continue;
            final String number = Long.toString(pe$keepShown(cell));
            final int width = fontRendererObj.getStringWidth(number);
            final float scale = Math.min(1F, (container.pe$keepWidth() - 4F) / Math.max(1, width));
            org.lwjgl.opengl.GL11.glPushMatrix();
            org.lwjgl.opengl.GL11.glTranslatef(container.pe$keepX(cell) + container.pe$keepWidth() - 2 - width * scale,
                container.pe$keepY(cell) + (container.pe$keepHeight() - fontRendererObj.FONT_HEIGHT * scale) / 2F, 0);
            org.lwjgl.opengl.GL11.glScalef(scale, scale, 1F);
            fontRendererObj.drawString(number, 0, 0, COLOR_TEXT);
            org.lwjgl.opengl.GL11.glPopMatrix();
        }
        drawFitted(pe$poolText(), container.poolTop(), COLOR_DIM);
        fontRendererObj.drawString(
            label(
                container.pe$fluidPage() ? "pe.gt.nyar.filter.fluid_hint" : "pe.gt.nyar.filter.item_hint",
                container.pe$fluidPage() ? "Click with a fluid in hand to mark it, right click to clear"
                    : "Click with an item in hand to mark it, right click to clear"),
            container.edge(),
            container.poolTop() + container.poolHeight() + 1,
            COLOR_DIM);
    }

    /** What that cell holds and what its retention means: one line each, so the two never have to be guessed. */
    private void pe$drawCellTooltip(int mouseX, int mouseY) {
        final int cell = pe$cellAt(mouseX, mouseY);
        if (cell < 0) return;
        final List<String> lines = new ArrayList<>(2);
        final ItemStack stack = container.pe$cellStack(cell);
        lines.add(
            stack != null ? stack.getDisplayName() : label("pe.gt.nyar.filter.cell_empty", "Empty"));
        lines.add(
            String.format(
                label("pe.gt.nyar.filter.retention_value", "Retention: %s %s"),
                pe$keepShown(cell),
                container.pe$fluidPage() ? label("pe.gt.nyar.filter.unit_fluid", "mB")
                    : label("pe.gt.nyar.filter.unit_item", "items")));
        drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
    }

    /** The retention box's own hint: what the wheel does, and to what. */
    private void pe$drawKeepTooltip(int mouseX, int mouseY) {
        final int cell = pe$keepAt(mouseX, mouseY);
        if (cell < 0) return;
        final List<String> lines = new ArrayList<>(2);
        lines.add(
            container.pe$fluidPage() ? label("pe.gt.nyar.filter.keep_unit_fluid", "Retention (mB)")
                : label("pe.gt.nyar.filter.keep_unit_item", "Retention (items)"));
        lines.add(label("pe.gt.nyar.filter.keep_hint", "Wheel to step (Shift x10), click to type"));
        drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
    }

    private void requestStock(int operation, int page) {
        requestedPage = page;
        container.stockReply = null;
        displayed = null;
        PeNyarStockMessage.request(container, operation, stockFluids, page);
        stockButtons();
    }

    private void stockButtons() {
        buttonList.clear();
        boolean ready = displayed != null;
        stockButton(ITEMS, 8, 35, 68, pe$tabLabel(0), ready && stockFluids);
        stockButton(FLUIDS, 78, 35, 68, pe$tabLabel(1), ready && !stockFluids);
        stockButton(PREVIOUS, 150, 35, 40, "<", ready && requestedPage > 0);
        stockButton(NEXT, 192, 35, 40, ">", ready && requestedPage + 1 < displayed.pages);
        stockButton(REFRESH, 8, ySize - 20, 80, tr("refresh"), ready);
        stockButton(REFLOW, 92, ySize - 20, 140, tr("reflow"), ready);
    }

    @SuppressWarnings("unchecked")
    private void stockButton(int id, int x, int y, int width, String text, boolean enabled) {
        GuiButton button = new GuiButton(id, guiLeft + x, guiTop + y, width, 15, text);
        button.enabled = enabled;
        buttonList.add(button);
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (!stockView || displayed == null || !button.enabled) return;
        switch (button.id) {
            case ITEMS:
            case FLUIDS:
                stockFluids = button.id == FLUIDS;
                requestStock(PeNyarStockMessage.REFRESH, 0);
                break;
            case PREVIOUS: requestStock(PeNyarStockMessage.PAGE, requestedPage - 1); break;
            case NEXT: requestStock(PeNyarStockMessage.PAGE, requestedPage + 1); break;
            case REFRESH: requestStock(PeNyarStockMessage.REFRESH, requestedPage); break;
            case REFLOW: requestStock(PeNyarStockMessage.REFLOW, requestedPage); break;
            default: break;
        }
    }

    private void drawStock() {
        int left = container.edge(), right = xSize - left;
        if (displayed == null) {
            fontRendererObj.drawString(tr("loading"), left, FIRST_ROW, COLOR_DIM);
            return;
        }
        String page = String.format(tr("page"), displayed.page + 1, displayed.pages);
        fontRendererObj.drawString(page, right - fontRendererObj.getStringWidth(page), 54, COLOR_DIM);
        fontRendererObj.drawString(String.format(tr("members"), displayed.members), left, 54, COLOR_TEXT);
        if (displayed.rows.length == 0) fontRendererObj.drawString(tr("empty"), left, FIRST_ROW, COLOR_DIM);
        for (int i = 0; i < displayed.rows.length; i++) {
            PeNyarStock.Row row = displayed.rows[i];
            int y = FIRST_ROW + i * ROW_HEIGHT;
            String amount = row.exactAmount + (stockFluids ? " mB" : "");
            if (fontRendererObj.getStringWidth(amount) > (right - left) / 2) {
                amount = moze_intel.projecte.integration.ae2.ExactAmounts.format(row.exactAmount)
                    + (stockFluids ? " mB" : "");
            }
            int amountX = right - fontRendererObj.getStringWidth(amount);
            fontRendererObj.drawString(fontRendererObj.trimStringToWidth(rowName(row), amountX - left - 6), left, y, COLOR_TEXT);
            fontRendererObj.drawString(amount, amountX, y, COLOR_TEXT);
        }
        String anchor = displayed.hasAnchor ? String.format(tr("anchor"), displayed.dim, displayed.x, displayed.y, displayed.z)
            : tr("none");
        drawFitted(anchor, 150, COLOR_DIM);
        if (lastReflow != null) {
            drawFitted(String.format(tr("moved_items"), lastReflow.items), 163, COLOR_TEXT);
            drawFitted(String.format(tr("moved_fluids"), lastReflow.mb), 174, COLOR_TEXT);
            if (!lastReflow.hasAnchor) drawFitted(tr("no_transfer"), 185, COLOR_WARN);
        }
    }

    private String rowName(PeNyarStock.Row row) {
        if (!row.translationKey.isEmpty() && StatCollector.canTranslate(row.translationKey)) {
            return StatCollector.translateToLocal(row.translationKey);
        }
        if (row.variant.isEmpty()) {
            if (stockFluids) {
                net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(row.id);
                if (fluid != null) return new net.minecraftforge.fluids.FluidStack(fluid, 1).getLocalizedName();
            } else {
                net.minecraft.item.Item item = net.minecraft.item.Item.getItemById(row.id);
                if (item != null) return new ItemStack(item, 1, row.damage).getDisplayName();
            }
        }
        return row.name;
    }

    private void drawFitted(String text, int y, int color) {
        int left = container.edge();
        float scale = Math.min(1F, (float) (xSize - 2 * left) / Math.max(1, fontRendererObj.getStringWidth(text)));
        org.lwjgl.opengl.GL11.glPushMatrix();
        org.lwjgl.opengl.GL11.glTranslatef(left, y, 0);
        org.lwjgl.opengl.GL11.glScalef(scale, scale, 1);
        fontRendererObj.drawString(text, 0, 0, color);
        org.lwjgl.opengl.GL11.glPopMatrix();
    }

    private static String tr(String suffix) { return StatCollector.translateToLocal("pe.gt.nyar.stock." + suffix); }

    // ---------------------------------------------------------------- wording

    private String pe$title() {
        return label("pe.gt.nyar.filter.title", "Frequency whitelist");
    }

    private String pe$tabLabel(int index) {
        if (index == STOCK_TAB) return tr("tab");
        return index == PEGTHatchNyarFilterContainer.PE_PAGE_FLUIDS
            ? label("pe.gt.nyar.filter.fluid", "Fluids")
            : label("pe.gt.nyar.filter.item", "Items");
    }

    /** "Frequency 12", or the unset wording - the page is opened on a block, and which group it edits has to be visible. */
    private String pe$whereText() {
        if (container.pe$freq() < PeNyarNet.PE_MIN_FREQ) return label("pe.gt.nyar.panel.unset", "no frequency");
        return label("pe.gt.nyar.panel.frequency", "Frequency") + " " + container.pe$freq();
    }

    /** The pool's shape as the server counted it: this page edits the whitelist, the pool itself is only reported. */
    private String pe$poolText() {
        if (container.pe$freq() < PeNyarNet.PE_MIN_FREQ) return label("pe.gt.nyar.filter.no_pool", "No pool yet");
        return String.format(
            label("pe.gt.nyar.filter.pool", "Pool: %s item kinds / %s, %s fluid kinds / %s mB"),
            container.pe$itemKinds(),
            container.pe$itemTotal(),
            container.pe$fluidKinds(),
            container.pe$fluidTotal());
    }

    private static String label(String key, String fallback) {
        final String text = StatCollector.translateToLocal(key);
        return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
    }
}
