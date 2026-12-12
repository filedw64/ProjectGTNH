package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;

/**
 * Plan and alert area: the three step order flow of a middle click (typed amount, server driven confirm, submit on the
 * picked CPU) together with everything that speaks for an order - both plan blocks, the CPU rows, the alert strip, the
 * trim banner and the missing material bookmark.
 *
 * <p>Both stages are modal rectangles over the middle of the window. The panel owns their geometry, their text and the
 * wheel bands inside the confirm panel; the buttons that drive them stay in {@link TerminalGui}, which owns the button
 * table and calls back here for the state and the labels.</p>
 */
@SideOnly(Side.CLIENT)
final class CraftPanel extends TerminalPanel {

    /** Craft flow panels; the layout follows GuiCraftAmount (176x88) and GuiCraftConfirm (a list plus buttons). */
    static final int CRAFT_X = 176, CRAFT_Y = 136, CRAFT_WIDTH = 176, CRAFT_HEIGHT = 88;
    /**
     * Confirm panel geometry: 316x234 at (176,130), the largest rectangle in this window that touches no real slot.
     * The bounds are the encoder slot frames, which end at y 127 (TerminalContainer:172, :176), and the player
     * inventory frames, which start at y 370 (TerminalContainer:183), so the panel may span y 128..369; its width is
     * capped by the 500 px window. A 460x330 panel - the size the W34 brief suggests - fits nowhere in that band
     * without covering the crafting grid (230..283, 28..81) or the inventory, so the rectangle stays and the four
     * columns and the alert strip come out of a new interior layout instead.
     *
     * <p>Interior, offsets from (CONFIRM_X, CONFIRM_Y) inside 234 px: title 6, output 18, bytes 36, plan block 1 at
     * 46, plan block 2 at 92, alert strip at 140, CPU label 168, CPU rows 178, button row 212.</p>
     *
     * <p>The base buttons that fall inside it are hidden while the panel is open (see TerminalGui.updateCraftWidgets).
     * Hiding them is what actually removes the overlap: GuiContainer draws the background layer first, the button list
     * second and the foreground layer last (GuiContainer.java:93, :98, :134), so any base button inside the panel rect
     * is painted over the panel. The old 240x200 rect at (172,134) put "开始" and "取消" exactly on top of "接口>"
     * (350..410, 300..318) and "上一页" (350..374, 322..340).</p>
     */
    static final int CONFIRM_X = 176, CONFIRM_Y = 130, CONFIRM_WIDTH = 316, CONFIRM_HEIGHT = 234;
    /**
     * Plan blocks: 4 columns of 76 px at x 4/80/156/232 and 4 rows of 9 px under a label line that also carries the
     * page counter and the two arrows. 16 entries per block and page, exactly what the server ships. The count is drawn
     * at half scale so a name keeps about 55 px; no item icon is drawn, because 16 px of icon would leave 39 px of
     * name, less than four Chinese characters.
     */
    static final int PLAN_COLUMNS = TerminalContainer.PLAN_COLUMNS;
    static final int PLAN_PAGE_SIZE = TerminalContainer.PLAN_PAGE_SIZE, PLAN_COLUMN = 76, PLAN_ROW = 9;
    static final int PLAN_CRAFT_Y = 46, PLAN_STORED_Y = 92;
    /** Alert strip: 3 rows of 9 px, newest first, a half scale tag at x 6 and its own arrows on the right. */
    static final int NOTICE_Y = 140, NOTICE_ROWS = 3, NOTICE_ROW = 9, NOTICE_TAG = 26, NOTICE_WIDTH = 222;
    /** CPU rows and the button row under them; three rows are visible, the wheel scrolls a longer list. */
    static final int CPU_ROWS = 3, CPU_ROW_Y = 178, CPU_ROW_HEIGHT = 10, CPU_ROW_STEP = 12;
    static final int CONFIRM_BUTTON_Y = 212;
    /** Both confirm panel buttons share one slot; the panel shows whichever the missing list calls for. */
    static final int CONFIRM_ACTION_X = CONFIRM_X + 222, CONFIRM_ACTION_Y = CONFIRM_Y + 1;
    /**
     * P2-F: the one entry of this panel - the status button of the window (GuiButton id 87). It sits in the free band
     * of the encoder title line: that panel covers x 176..496 y 4..126 and its first control is the NC row at y 30, so
     * 456..496 x 4..22 held nothing but background. The button opens this same panel and nothing else exists to open.
     */
    static final int STATUS_X = 456, STATUS_Y = 4, STATUS_WIDTH = 40;

    private static final Rect AMOUNT_RECT = new Rect(CRAFT_X, CRAFT_Y, CRAFT_WIDTH, CRAFT_HEIGHT);
    private static final Rect CONFIRM_RECT = new Rect(CONFIRM_X, CONFIRM_Y, CONFIRM_WIDTH, CONFIRM_HEIGHT);

    CraftPanel(TerminalGui gui) {
        super(gui);
    }

    /** The stage that is open; the amount panel wins when both are present, exactly as the old if/else chain had it. */
    @Override Rect getRectangle() {
        return gui.craftIndex >= 0 ? AMOUNT_RECT : CONFIRM_RECT;
    }

    @Override boolean visible() {
        return gui.craftPanelOpen();
    }

    @Override void drawBackgroundOverlay() {
        NBTTagList items = gui.container.clientSnapshot.getTagList("items", 10);
        if (gui.craftIndex >= 0) {
            gui.panel(CRAFT_X, CRAFT_Y, CRAFT_WIDTH, CRAFT_HEIGHT);
            if (gui.craftIndex < items.tagCount())
                gui.render(ItemStack.loadItemStackFromNBT(items.getCompoundTagAt(gui.craftIndex)), CRAFT_X + 6,
                        CRAFT_Y + 24);
            // P2-F: one rectangle, two faces. The status face draws the same panel, so it must be painted on the same
            // background layer, before the item icons and the CPU row buttons of the foreground.
        } else if (gui.craftState() > 0 || gui.statusMode()) {
            gui.panel(CONFIRM_X, CONFIRM_Y, CONFIRM_WIDTH, CONFIRM_HEIGHT);
            if (gui.craftState() == CraftConfirm.STATE_CONFIRM) {
                IAEItemStack output = AEItemStack.loadItemStackFromNBT(gui.container.clientSnapshot
                        .getCompoundTag("craft").getCompoundTag("output"));
                if (output != null && output.getItemStack() != null)
                    gui.render(output.getItemStack(), CONFIRM_X + 6, CONFIRM_Y + 18);
            }
        }
    }

    @Override void drawForeground(int mx, int my) {
        if (gui.craftIndex >= 0) drawAmountPanel();
        else if (gui.craftState() > 0) drawConfirmPanel();
        else if (gui.statusMode()) drawStatusPanel();
    }

    /** A click inside the open rectangle belongs to the button list and to the amount field under it. */
    @Override boolean mouseClicked(int mx, int my, int button) {
        gui.rawClick(mx, my, button);
        return true;
    }

    /**
     * Wheel inside the confirm panel: hovering a band scrolls that band - the first plan block, the second one, the
     * alert strip or the CPU list, top to bottom. Everything outside is swallowed by the dispatcher, so a scroll never
     * reaches the ghost slots the panel is covering.
     */
    @Override void mouseWheel(int x, int y, int delta) {
        if (gui.craftIndex >= 0) return;
        // P2-F: both faces own this rectangle and share two of its three bands. The plan bands exist only while an
        // order is up; the alert strip and the CPU band are the same code for both, which is what "the same paging"
        // means - one cursor, one clamp, one row count. The confirm branch below is the sequence it always was.
        boolean status = gui.statusMode();
        if (!status && gui.craftState() < CraftConfirm.STATE_CONFIRM) return;
        int step = -Integer.signum(delta);
        if (!status) {
            if (y >= CONFIRM_Y + PLAN_CRAFT_Y && y < CONFIRM_Y + PLAN_STORED_Y) {
                gui.send(TerminalContainer.ACTION_PLAN_PAGE, step, "c");
                return;
            }
            if (y >= CONFIRM_Y + PLAN_STORED_Y && y < CONFIRM_Y + NOTICE_Y) {
                gui.send(TerminalContainer.ACTION_PLAN_PAGE, step, "s");
                return;
            }
        }
        if (y >= CONFIRM_Y + NOTICE_Y && y < CONFIRM_Y + CPU_ROW_Y - 10) {
            gui.noticeOffset = Math.max(0, Math.min(gui.noticeOffset + step, noticePages() - 1));
            return;
        }
        if (!TerminalGui.inside(x, y, CONFIRM_X, CONFIRM_Y + CPU_ROW_Y, CONFIRM_WIDTH, CPU_ROWS * CPU_ROW_STEP))
            return;
        int count = cpuRows();
        gui.cpuOffset = Math.max(0, Math.min(gui.cpuOffset + step, Math.max(0, count - CPU_ROWS)));
    }

    /** Rows of the CPU band of the face on screen: the CPU table of the order, or the job list of the status face. */
    private int cpuRows() {
        return (gui.statusMode() ? gui.container.clientSnapshot.getCompoundTag("status")
                : gui.container.clientSnapshot.getCompoundTag("craft")).getTagList("cpus", 10).tagCount();
    }

    @Override boolean keyTyped(char typed, int key) {
        if (gui.craftIndex >= 0) {
            if (key == 28) {
                confirmCraftAmount();
                return true;
            }
            if (key == 1) {
                closeCraft();
                return true;
            }
            gui.craftAmount.textboxKeyTyped(typed, key);
            return true;
        }
        if (gui.craftState() > 0) {
            // GuiCraftConfirm:969-975 starts on Return; here Escape steps back to the terminal instead of closing it.
            if (key == 28) {
                startCraft();
                return true;
            }
            if (key == 1) {
                closeCraft();
                return true;
            }
            return true;
        }
        if (gui.statusMode()) {
            // The status face has nothing to submit, so Return does nothing; Escape steps back exactly as it does on
            // the confirm face, and the keyboard stays swallowed like a modal's.
            if (key == 1) closeCraft();
            return true;
        }
        return false;
    }

    /**
     * Stage 1: only an item the network reports as craftable opens the amount panel; anything else asks the server for
     * its chat hint and leaves no state behind, and the clicked cell goes along so the hint can name the real reason
     * (TerminalContainer.craftDenial) instead of always claiming a missing pattern.
     */
    void requestCraft(int index) {
        int[] craftable = gui.container.clientSnapshot.getIntArray("craftable");
        if (craftable.length > 0 && (index < 0 || index >= craftable.length || craftable[index] != 1)) {
            // The clicked cell travels with the refusal, so the server can name the reason instead of guessing.
            gui.send(TerminalContainer.ACTION_CRAFT_IMPOSSIBLE, index, "");
            return;
        }
        gui.encoder().closePanel();
        gui.craftIndex = index;
        gui.craftCpu = -1;
        gui.cpuOffset = 0;
        gui.craftAmount.setText("1");
        gui.craftAmount.setFocused(true);
    }

    /** Stage 2 request: Shift starts on the automatic CPU, Ctrl starts and follows, exactly like AE2 (PacketCraftRequest). */
    void confirmCraftAmount() {
        if (gui.craftIndex < 0) return;
        int action = GuiScreen.isShiftKeyDown() && !GuiScreen.isCtrlKeyDown() ? TerminalContainer.ACTION_CRAFT_AUTO
                : !GuiScreen.isShiftKeyDown() && GuiScreen.isCtrlKeyDown() ? TerminalContainer.ACTION_CRAFT_FOLLOW : 13;
        gui.send(action, gui.craftIndex, gui.craftAmount.getText().trim());
        gui.craftIndex = -1;
        gui.craftAmount.setFocused(false);
    }

    /** Stage 3: submit on the picked CPU row, or on the automatic choice when craftCpu is -1. */
    void startCraft() {
        if (gui.craftState() != CraftConfirm.STATE_CONFIRM) return;
        gui.send(TerminalContainer.ACTION_CRAFT_CONFIRM, gui.craftCpu, "");
    }

    void closeCraft() {
        // P2-F: the status face is closed by the same click that closes the order panel; the mode lives on the server,
        // so closing it is one request. An order still wins - a pending craftState takes the first branch, as always.
        if (gui.craftState() > 0) gui.send(TerminalContainer.ACTION_CRAFT_CANCEL, 0, "");
        else if (gui.statusMode()) gui.send(TerminalContainer.ACTION_CRAFT_STATUS, 0, "");
        gui.craftIndex = -1;
        gui.craftCpu = -1;
        gui.cpuOffset = 0;
        gui.craftAmount.setFocused(false);
    }

    /** AE2 steps the amount with +1/+10/+100/+1000 and skips the 1 to 1 no-op (GuiAmount:135-149). */
    void bump(boolean add, int magnitude) {
        long step = magnitude == 0 ? 1 : magnitude == 1 ? 10 : magnitude == 2 ? 100 : 1000;
        long current;
        try {
            current = Long.parseLong(gui.craftAmount.getText().trim());
        } catch (NumberFormatException ignored) {
            current = 1;
        }
        if (current == 1 && step > 1) current = 0;
        long value = Math.max(1, Math.min(Integer.MAX_VALUE, add ? current + step : current - step));
        gui.craftAmount.setText(Long.toString(value));
        gui.craftAmount.setCursorPositionEnd();
    }

    String cpuLabel(int index, NBTTagCompound value) {
        String name = value.getString("name");
        if (name.isEmpty()) name = gui.tr("cpu_unnamed") + " #" + (index + 1);
        String text = (gui.craftCpu == index ? "> " : "") + name + "  " + TerminalGui.format(value.getLong("storage"))
                + "B  " + value.getInteger("co");
        if (!value.getBoolean("ok"))
            text = text + "  " + gui.tr(value.getBoolean("busy") ? "cpu_busy" : "cpu_no_space");
        return gui.fit(text, CONFIRM_WIDTH - 20);
    }

    /**
     * P2-F, one row of the status face: the CPU, the job it is running and how far along it is.
     *
     * <p>Every number here is the server's. The row carries {@code remain}, {@code total} and the {@code pct} the
     * server computed ({@link TerminalContainer#statusTag}), so this method joins three strings and fits them - it
     * never divides anything, because a client side percentage would be a second opinion about a job it cannot see.
     * The job itself travels as the AE2 stack the CPU reports ({@code ICraftingCPU.getFinalOutput}); level 4 of the
     * snapshot budget can drop it, and the row then still says which CPU is busy and how far it got.</p>
     */
    String statusLabel(int index, NBTTagCompound value) {
        String name = value.getString("name");
        if (name.isEmpty()) name = gui.tr("cpu_unnamed") + " #" + (index + 1);
        if (!value.getBoolean("busy")) return gui.fit(name + "  " + gui.tr("status_idle_cpu"), CONFIRM_WIDTH - 20);
        IAEItemStack job = AEItemStack.loadItemStackFromNBT(value.getCompoundTag("out"));
        String what = job == null || job.getItemStack() == null ? ""
                : job.getItemStack().getDisplayName() + " ";
        long total = value.getLong("total");
        // A CPU that reports no step counts (a third party ICraftingCPU that keeps the API defaults, which answer 0)
        // would otherwise print "0/0, 0%" next to a job it is clearly running: the row keeps the job name and drops the
        // numbers instead of stating a percentage the server never arrived at.
        if (total <= 0) return gui.fit((name + " " + what).trim(), CONFIRM_WIDTH - 20);
        String text = name + " " + what + gui.trf("status_progress", TerminalGui.format(value.getLong("remain")),
                TerminalGui.format(total), value.getInteger("pct"));
        return gui.fit(text, CONFIRM_WIDTH - 20);
    }

    boolean cpuOk(int index) {
        NBTTagList rows = gui.container.clientSnapshot.getCompoundTag("craft").getTagList("cpus", 10);
        return index >= 0 && index < rows.tagCount() && rows.getCompoundTagAt(index).getBoolean("ok");
    }

    boolean anyCpuOk() {
        NBTTagList rows = gui.container.clientSnapshot.getCompoundTag("craft").getTagList("cpus", 10);
        for (int i = 0; i < rows.tagCount(); i++) if (rows.getCompoundTagAt(i).getBoolean("ok")) return true;
        return false;
    }

    /** How many kinds the order is short of (0 when nothing is missing); the shipped rows are capped server side. */
    int missingCount() {
        return gui.container.clientSnapshot.getCompoundTag("craft").getInteger("missingKinds");
    }

    /** Rows in the strip: the server's ring plus the client side panel result while it is fresh. */
    private int noticeCount() {
        return gui.container.clientSnapshot.getTagList("notices", 10).tagCount() + (gui.flash == null ? 0 : 1);
    }

    int noticePages() {
        return Math.max(1, (noticeCount() + NOTICE_ROWS - 1) / NOTICE_ROWS);
    }

    /** Newest alert of this player, drawn as a plate on the terminal while no panel is open. */
    String newestNotice() {
        if (gui.flash != null) return gui.flash;
        NBTTagList rows = gui.container.clientSnapshot.getTagList("notices", 10);
        return rows.tagCount() == 0 ? null : noticeText(rows.getCompoundTagAt(0));
    }

    /** Layout of GuiCraftAmount: the item, its amount field and the step buttons. */
    private void drawAmountPanel() {
        NBTTagList items = gui.container.clientSnapshot.getTagList("items", 10);
        ItemStack stack = gui.craftIndex >= 0 && gui.craftIndex < items.tagCount()
                ? ItemStack.loadItemStackFromNBT(items.getCompoundTagAt(gui.craftIndex)) : null;
        String title = gui.tr("craft_amount");
        if (stack != null) title = title + " " + stack.getDisplayName();
        gui.text(gui.fit(title, CRAFT_WIDTH - 12), CRAFT_X + 6, CRAFT_Y + 6, 0xffe066);
        gui.craftAmount.drawTextBox();
    }

    /** Information order of GuiCraftConfirm: output, byte total, both plan blocks, alert strip, CPU rows, buttons. */
    private void drawConfirmPanel() {
        gui.text(gui.fit(gui.tr("craft_confirm"), CONFIRM_WIDTH - 12), CONFIRM_X + 6, CONFIRM_Y + 6, 0xffe066);
        // The server drops payload before it sends, never after: the banner is the panel's own admission of that, drawn
        // in the free space between the title and the bookmark/optimize button at x 222.
        if (gui.container.clientSnapshot.getInteger("trimmed") > 0) {
            String banner = gui.fit(gui.tr("trimmed"), 130);
            gui.text(banner, CONFIRM_X + 216 - gui.stringWidth(banner), CONFIRM_Y + 6, 0xffaa55);
        }
        if (gui.craftState() != CraftConfirm.STATE_CONFIRM) {
            gui.text(gui.tr("craft_calculating"), CONFIRM_X + 6, CONFIRM_Y + 26, 0x90cfff);
            drawNotices();
            return;
        }
        NBTTagCompound craft = gui.container.clientSnapshot.getCompoundTag("craft");
        IAEItemStack output = AEItemStack.loadItemStackFromNBT(craft.getCompoundTag("output"));
        if (output != null && output.getItemStack() != null) {
            String text = output.getItemStack().getDisplayName() + " x"
                    + TerminalGui.format(output.getStackSize());
            gui.text(gui.fit(text, CONFIRM_WIDTH - 40), CONFIRM_X + 26, CONFIRM_Y + 18, 0xcfe0ff);
        }
        gui.text(gui.tr("craft_bytes") + " " + TerminalGui.format(craft.getLong("bytes")), CONFIRM_X + 26,
                CONFIRM_Y + 36, 0x90cfff);
        int missing = missingCount();
        if (missing > 0)
            gui.text(gui.fit(gui.trf("missing_summary", missing, TerminalGui.format(craft.getLong("missingTotal"))),
                    CONFIRM_WIDTH - 156), CONFIRM_X + 150, CONFIRM_Y + 36, 0xffaa55);
        // Both blocks own a fixed rectangle of PLAN_ROWS rows, so a long plan can never push the alert strip, the CPU
        // header or the button row down: the panel keeps its size whatever the order contains.
        NBTTagCompound pages = craft.getCompoundTag("pages");
        planBlock(pages, "craft", gui.tr("craft_plan_craft"), "craft_plan_none", CONFIRM_Y + PLAN_CRAFT_Y, 0x9fe0a0);
        planBlock(pages, "stored", gui.tr("craft_plan_stored"), "craft_plan_none_stored",
                CONFIRM_Y + PLAN_STORED_Y, 0x90cfff);
        drawNotices();
        int cpuTotal = craft.getTagList("cpus", 10).tagCount();
        // Both faces report the same band through one header (P2-F); on this face the network has exactly as many CPUs
        // as the rows that were shipped, so the two numbers are the same one.
        cpuHeader(cpuTotal, cpuTotal);
    }

    /**
     * P2-F: the status face of the one panel - what this network is crafting right now.
     *
     * <p>The rectangle, the alert strip at {@link #NOTICE_Y} and the CPU band at {@link #CPU_ROW_Y} are the ones the
     * confirm face uses, so switching faces never moves a row the player is reading and the wheel keeps working over
     * the same bands. The band the plan blocks occupy is left to the background, because the status face has no plan:
     * the two faces are the same panel with a different middle, not two panels.</p>
     */
    private void drawStatusPanel() {
        gui.text(gui.fit(gui.tr("status_title"), CONFIRM_WIDTH - 12), CONFIRM_X + 6, CONFIRM_Y + 6, 0xffe066);
        // The same trim banner as the confirm face: the budget is shared, so the admission has to be too.
        if (gui.container.clientSnapshot.getInteger("trimmed") > 0) {
            String banner = gui.fit(gui.tr("trimmed"), 130);
            gui.text(banner, CONFIRM_X + 216 - gui.stringWidth(banner), CONFIRM_Y + 6, 0xffaa55);
        }
        NBTTagCompound status = gui.container.clientSnapshot.getCompoundTag("status");
        if (status.getBoolean("denied")) {
            // Without CRAFT the server ships the counts and no rows; saying so beats an empty list that reads like "no
            // CPU is working", which is the difference between a permission gate and a fact about the network.
            gui.text(gui.fit(gui.tr("status_denied"), CONFIRM_WIDTH - 12), CONFIRM_X + 6, CONFIRM_Y + 26, 0xff8080);
            drawNotices();
            return;
        }
        gui.text(gui.trf("status_summary", status.getInteger("cpuTotal"), status.getInteger("busy")),
                CONFIRM_X + 6, CONFIRM_Y + 26, 0xcfe0ff);
        gui.text(gui.fit(gui.tr("status_hint"), CONFIRM_WIDTH - 12), CONFIRM_X + 6, CONFIRM_Y + 42, 0x999999);
        drawNotices();
        cpuHeader(status.getTagList("cpus", 10).tagCount(), status.getInteger("cpuTotal"));
    }

    /**
     * Header of the CPU band, shared by both faces: the label on the left, the visible range and the wheel hints on the
     * right. Only CPU_ROWS rows fit since W34, so the right end says whether the wheel has somewhere to go ("^" above
     * the visible rows, "v" below them - GuiCraftConfirm keeps five rows instead). {@code shown} is the number of rows
     * the server shipped, {@code total} the number of CPUs the network has: the status face caps its rows at
     * TerminalContainer.CPU_BUDGET_ROWS and reports the real count here as "+N".
     */
    private void cpuHeader(int shown, int total) {
        gui.text(gui.tr("craft_cpus"), CONFIRM_X + 6, CONFIRM_Y + CPU_ROW_Y - 10, 0xe8efff);
        if (shown == 0) {
            gui.text(gui.tr("craft_no_cpu"), CONFIRM_X + 6, CONFIRM_Y + CPU_ROW_Y, 0xff8080);
            return;
        }
        int last = Math.min(shown, gui.cpuOffset + CPU_ROWS);
        String range = (gui.cpuOffset > 0 ? "^ " : "") + gui.trf("cpu_range", gui.cpuOffset + 1, last, shown)
                + (last < shown ? " v" : "") + (total > shown ? " +" + (total - shown) : "");
        gui.text(range, CONFIRM_X + CONFIRM_WIDTH - 6 - gui.stringWidth(range),
                CONFIRM_Y + CPU_ROW_Y - 10, shown > CPU_ROWS ? 0xffdd77 : 0x666f7f);
    }

    /**
     * One plan block: label, page counter and the 4x4 cells of the page the server shipped. The header fields of a
     * block are its name plus {@code Page}, {@code Pages} and {@code Total} (TerminalContainer.pagesTag). The name is
     * trimmed to what a cell holds and the amount uses the terminal's own K/M/G abbreviation at half scale.
     */
    private void planBlock(NBTTagCompound pages, String key, String label, String emptyKey, int labelY, int colour) {
        NBTTagList list = pages.getTagList(key, 10);
        gui.text(label, CONFIRM_X + 6, labelY, colour);
        // Right aligned against the arrows at x+250: the localised counter is the longest text of this line.
        String counter = gui.fit(gui.trf("craft_plan_page", pages.getInteger(key + "Page") + 1,
                Math.max(1, pages.getInteger(key + "Pages")), pages.getInteger(key + "Total")), 210);
        gui.text(counter, CONFIRM_X + 246 - gui.stringWidth(counter), labelY, 0x999999);
        if (list.tagCount() == 0) {
            // No cells has two very different reasons: nothing of that kind in the order, or a level 2 trim. The total
            // from the header tells them apart, so a trimmed block never claims the order needs nothing.
            int total = pages.getInteger(key + "Total");
            String text = total > 0 ? gui.fit(gui.tr("trimmed"), CONFIRM_WIDTH - 12) : gui.tr(emptyKey);
            gui.text(text, CONFIRM_X + 6, labelY + PLAN_ROW, total > 0 ? 0xffaa55 : 0x777777);
            return;
        }
        for (int i = 0; i < list.tagCount() && i < PLAN_PAGE_SIZE; i++) {
            IAEItemStack stack = AEItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
            if (stack == null || stack.getItemStack() == null) continue;
            int x = CONFIRM_X + 4 + i % PLAN_COLUMNS * PLAN_COLUMN;
            int y = labelY + PLAN_ROW + i / PLAN_COLUMNS * PLAN_ROW;
            String amount = TerminalGui.format(stack.getStackSize());
            int width = gui.stringWidth(amount) / 2;
            gui.text(gui.fit(stack.getItemStack().getDisplayName(), PLAN_COLUMN - 12 - width), x, y, colour);
            gui.small(amount, x + PLAN_COLUMN - 6 - width, y + 2, 0xffffff);
        }
    }

    /**
     * Alert strip of the panel: the server's notice ring (newest first) plus this client's own panel result, three rows
     * per page. A row carries its severity as a base colour; the {@code §} codes of a translated text still win.
     * The order flow writes here instead of the chat, and the NC warnings of a future feature use the same ring.
     */
    private void drawNotices() {
        NBTTagList rows = gui.container.clientSnapshot.getTagList("notices", 10);
        int count = noticeCount();
        int first = gui.noticeOffset * NOTICE_ROWS;
        gui.small(gui.tr("notices"), CONFIRM_X + 4, CONFIRM_Y + NOTICE_Y + 1, 0x7788aa);
        for (int i = 0; i < NOTICE_ROWS; i++) {
            int index = first + i;
            if (index >= count) break;
            String text;
            int colour;
            if (gui.flash != null && index == 0) {
                text = gui.flash;
                colour = gui.flashError ? 0xff6666 : 0x88ff88;
            } else {
                NBTTagCompound notice = rows.getCompoundTagAt(index - (gui.flash == null ? 0 : 1));
                text = noticeText(notice);
                colour = noticeColour(notice.getInteger("lvl"));
            }
            gui.text(gui.fit(text, NOTICE_WIDTH), CONFIRM_X + NOTICE_TAG, CONFIRM_Y + NOTICE_Y + i * NOTICE_ROW,
                    colour);
        }
        // Trimmed rows are announced instead of silently missing: "+N" is what the budget dropped (fitSnapshot level 1).
        int dropped = gui.container.clientSnapshot.getInteger("noticesTotal") - rows.tagCount();
        if (noticePages() > 1 || dropped > 0) {
            String counter = (gui.noticeOffset + 1) + "/" + noticePages() + (dropped > 0 ? " +" + dropped : "");
            gui.text(counter, CONFIRM_X + 278 - gui.stringWidth(counter), CONFIRM_Y + NOTICE_Y, 0x777777);
        }
    }

    /** A notice is a lang key plus its arguments, formatted here because the server locale is not the player's. */
    private String noticeText(NBTTagCompound notice) {
        NBTTagList args = notice.getTagList("args", 8);
        Object[] values = new Object[args.tagCount()];
        for (int i = 0; i < values.length; i++) values[i] = args.getStringTagAt(i);
        return StatCollector.translateToLocalFormatted(notice.getString("key"), values);
    }

    private static int noticeColour(int level) {
        return level == 2 ? 0xff6666 : level == 1 ? 0xffcc55 : 0x9fd8ff;
    }

    /**
     * W31 feature 2: the missing list goes into NEI's bookmarks as one TODO_LIST group.
     *
     * <p>This has to run on the client and inside a click: NEI's bookmark panel only becomes reachable while it lays out
     * an open GUI (LayoutManager.java:404-405 assigns it from ItemPanels.bookmarkPanel), and the panels live in NEI
     * itself, never on the server. AE2's own module is preferred because it is the code path its /nei_bookmark command
     * uses (NEI.java:262-274: last bookmark page, {@code Recipe.of(output, "craft-confirm", missing)} as a TODO_LIST
     * group), which keeps NEI's Recipe/RecipeId classes out of this file.</p>
     *
     * <p>The amount travels as NEI's own tag: it reads the count from the "Count" tag of the stack
     * (StackInfo.java:56-60, :107-110) and not from the byte sized stackSize, so both are written.</p>
     */
    void bookmarkMissing() {
        NBTTagList rows = gui.container.clientSnapshot.getCompoundTag("craft").getTagList("missing", 10);
        List<ItemStack> missing = new ArrayList<>();
        for (int i = 0; i < rows.tagCount(); i++) {
            IAEItemStack stack = AEItemStack.loadItemStackFromNBT(rows.getCompoundTagAt(i));
            if (stack == null || stack.getItemStack() == null) continue;
            ItemStack value = stack.getItemStack().copy();
            int amount = (int) Math.min(Integer.MAX_VALUE, Math.max(1, stack.getStackSize()));
            value.stackSize = amount;
            NBTTagCompound tag = value.getTagCompound() == null ? new NBTTagCompound()
                    : (NBTTagCompound) value.getTagCompound().copy();
            tag.setInteger("Count", amount);
            value.setTagCompound(tag);
            missing.add(value);
        }
        if (missing.isEmpty()) return;
        IAEItemStack ordered = AEItemStack.loadItemStackFromNBT(gui.container.clientSnapshot.getCompoundTag("craft")
                .getCompoundTag("output"));
        boolean added = addBookmarks(ordered == null ? null : ordered.getItemStack(), missing);
        // NEI lives on the client, so its answer stays here: the same alert strip the server fills carries it, and the
        // chat is left alone.
        gui.flash = gui.trf(added ? "bookmark_added" : "bookmark_failed", missing.size());
        gui.flashError = !added;
        gui.flashAge = 0;
    }

    /**
     * AE2's module first, the bookmark panel itself as the fallback (its list based addGroup takes plain stacks:
     * BookmarkPanel.java:225-269). Every NEI and AE2 integration class is resolved inside the try blocks, so a client
     * without NEI still loads this GUI and only gets the "not supported" message.
     */
    static boolean addBookmarks(ItemStack output, List<ItemStack> missing) {
        try {
            appeng.integration.modules.NEI module = appeng.integration.modules.NEI.instance;
            if (module != null) {
                module.addToBookmark(output, missing);
                return true;
            }
        } catch (Throwable ignored) {
            // AE2's NEI integration is not loaded; the panel below is the object it would have used itself.
        }
        try {
            codechicken.nei.BookmarkPanel panel = codechicken.nei.LayoutManager.bookmarkPanel;
            if (panel == null) panel = codechicken.nei.ItemPanels.bookmarkPanel;
            panel.addGroup(missing, codechicken.nei.BookmarkPanel.BookmarkViewMode.TODO_LIST, false);
            panel.save();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
