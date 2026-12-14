package moze_intel.projecte.integration.ae2;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.integration.NEI.NeiDraggedStack;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.lwjgl.input.Keyboard;

/**
 * The merged storage area: items and fluids are one list, page and set of gestures.
 *
 * <p>The two grids on screen are still two rectangles - the upper nine by six and the lower nine by five - but they are
 * two windows onto <b>one</b> list: rows 0..53 draw in the upper grid and rows 54..98 in the lower one, so a page holds
 * 99 rows of any mix of the two kinds. The server ships that mix as {@code order} (one entry per page position: 0 = item,
 * 1 = fluid) plus the page's item rows and fluid rows in merged order; every click and every hover converts its position
 * into the right index of the right list here.</p>
 *
 * <p>A fluid row is clicked the way the channel can serve it: a container in the cursor fills from the network (the
 * fluid channel's own path), and an empty hand asks for the drop item - which only a grid with AE2FC's fluid discretizer
 * can answer, because that machine is what mirrors fluids into the item channel.</p>
 */
@SideOnly(Side.CLIENT)
final class StoragePanel extends TerminalPanel {
    private static final Rect RECT = new Rect(8, 23, 162, 342);
    static final int SORT_KEY_X = 100, SORT_DIR_X = 124, FILTER_X = 148, SORT_Y = 280, SORT_WIDTH = 20;
    /**
     * The one viewport: items and fluids share these cells, page and gestures. It took the place of the two old grids
     * (9x6 items above, 9x5 fluids below) and of the band between them, so a page holds 108 rows of any mix of the two.
     */
    static final int GRID_X = 8, GRID_Y = 44, GRID_COLUMNS = 9, GRID_ROWS = 12;
    /** Rows one page holds; the server ships the same number as {@code STORAGE_PAGE_SIZE}. */
    static final int PAGE_ROWS = GRID_COLUMNS * GRID_ROWS;
    /**
     * The pager track, in the seam right of the grid (x 172..176: the storage frame ends at 170 and the encoder column
     * starts at 180). One track, because there is one page.
     */
    static final int SCROLL_X = 172, SCROLL_WIDTH = 4, TRACK_Y = GRID_Y, TRACK_HEIGHT = GRID_ROWS * 18;
    private static final String[] KEYS = {"sort_name", "sort_count", "sort_mod"};
    private static final String[] FILTERS = {"filter_all", "filter_item", "filter_fluid", "filter_craft", "filter_nbt",
            "filter_essentia"};

    private final TerminalSearchHistory history = new TerminalSearchHistory();

    StoragePanel(TerminalGui gui) { super(gui); }

    /** Merged position under the cursor as of the last frame, so the keyboard can act on it (R requests a craft). */
    private int hovered = -1;

    @Override Rect getRectangle() { return RECT; }

    @Override void drawBackground(float partial, int mx, int my) {
        gui.panel(4, 4, 170, 360);
        gui.grid(GRID_X, GRID_Y, GRID_COLUMNS, GRID_ROWS);
        NBTTagCompound data = data();
        int[] order = data.getIntArray("order");
        NBTTagList items = data.getTagList("items", 10);
        NBTTagList fluids = data.getTagList("fluids", 10);
        int[] pinned = data.getIntArray("pinned");
        int itemCursor = 0, fluidCursor = 0;
        for (int pos = 0; pos < order.length; pos++) {
            int x = posX(pos), y = posY(pos);
            if (order[pos] == 1) {
                if (fluidCursor >= fluids.tagCount()) break;
                IAEFluidStack stack = AEFluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(fluidCursor++));
                if (stack == null) continue;
                gui.fluid(stack.getFluidStack(), x, y);
                gui.count(fluidAmount(stack), x, y + 10, 0xb3e6ff);
            } else {
                if (itemCursor >= items.tagCount()) break;
                IAEItemStack stack = AEItemStack.loadItemStackFromNBT(items.getCompoundTagAt(itemCursor));
                // The marks below are indexed by the item's place in the page's item list, which is the cursor before it
                // is advanced.
                int index = itemCursor++;
                if (stack == null) continue;
                gui.render(stack.getItemStack(), x, y);
                gui.count(ExactAmounts.get(stack).signum() == 0 && stack.isCraftable() ? "+" : ExactAmounts.format(stack),
                        x, y + 10);
                // The shortlist mark: a 4x4 dot in the cell's top right corner, the same mark the attribute flags use.
                if (index < pinned.length && pinned[index] != 0) gui.badge(x + 12, y + 2, 0xffe066);
            }
        }
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        hovered = position(x, y);
        if (hovered >= 0 && hovered < order.length)
            gui.fill(posX(hovered), posY(hovered), 16, 16, order[hovered] == 1 ? 0x3540bfff : 0x35ffffff);
        track();
        gui.search.drawTextBox();
    }

    @Override void drawForeground(int mx, int my) {
        gui.text(gui.tr("storage"), 8, 8, 0xe8efff);
        gui.small(data().getInteger("itemTypes") + "", 76, 12, 0x8fa2c0);
        // One page number for the one viewport, on the left of the control strip; the three sort buttons own x 100..168
        // of the same line (SORT_Y = 280).
        gui.text(page(), 8, 284, 0xffffff);
        if (!data().getBoolean("fluidsEnabled")) gui.small(gui.tr("no_fc"), 8, 262, 0x999999);
        else if (essentiaView() && !data().getBoolean("essentiaEnabled"))
            gui.small(gui.tr("no_essentia"), 8, 262, 0x999999);
        if (!gui.craftPanelOpen()) {
            // The alert strip goes under the pager (296..321 is the one free band the control strip left).
            String notice = gui.craft().newestNotice();
            if (notice != null) gui.plate(gui.fit(notice, 176), 8, 300);
        }
        // The footer as three short lines instead of one trimmed one: gui.fit() cuts at 310 pixels, so a single long
        // gesture line silently lost its tail (the keyboard shortcuts) on every screen.
        if (!data().getBoolean("online") || !data().getBoolean("readable")) {
            gui.small(gui.fit(gui.tr(!data().getBoolean("online") ? "offline" : "no_permission"), 310),
                    8, 345, 0x8fa2c0);
        } else {
            gui.small(gui.fit(gui.tr("storage_gestures"), 310), 8, 336, 0x8fa2c0);
            gui.small(gui.fit(gui.tr("storage_gestures_keys"), 310), 8, 346, 0x8fa2c0);
            gui.small(gui.fit(gui.tr("fluid_gestures"), 310), 8, 356, 0x7fb5ce);
        }
    }

    /** Called after all foreground panels so tooltips cannot be covered by labels in adjacent work areas. */
    void drawTooltip(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        int pos = position(x, y);
        int[] order = data().getIntArray("order");
        if (pos >= 0 && pos < order.length) {
            if (order[pos] == 1) {
                int index = fluidIndexOf(pos, order);
                NBTTagList fluids = data().getTagList("fluids", 10);
                if (index < fluids.tagCount()) {
                    IAEFluidStack stack = AEFluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(index));
                    if (stack != null) {
                        gui.tooltip(java.util.Arrays.asList(stack.getFluidStack().getLocalizedName(),
                                fluidAmount(stack) + (essentiaView() ? "" : " mB"), gui.tr("fluid_gestures")), x, y);
                        return;
                    }
                }
            } else {
                int index = itemIndexOf(pos, order);
                NBTTagList items = data().getTagList("items", 10);
                if (index < items.tagCount()) {
                    IAEItemStack stack = AEItemStack.loadItemStackFromNBT(items.getCompoundTagAt(index));
                    if (stack != null) {
                        gui.stackTooltip(stack.getItemStack(), ExactAmounts.get(stack).toString(), x, y);
                        return;
                    }
                }
            }
        }
        int[] columns = {SORT_KEY_X, SORT_DIR_X, FILTER_X};
        String[] hints = {"sort_key_hint", "sort_dir_hint", "filter_hint"};
        if (TerminalGui.inside(x, y, 8, 23, 154, 16)) {
            gui.hint(gui.tr("search_syntax"), x, y);
            return;
        }
        for (int i = 0; i < columns.length; i++)
            if (TerminalGui.inside(x, y, columns[i], SORT_Y, SORT_WIDTH, 16)) gui.hint(gui.tr(hints[i]), x, y);
    }

    @Override boolean mouseClicked(int mx, int my, int button) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        boolean overSearch = TerminalGui.inside(x, y, 8, 23, 154, 16);
        if (!overSearch) history.remember(gui.search.getText());
        // 左键点搜索栏：把光标上拖着的那件物品的名字填进来。真实物品在光标栈里，
        // NEI 拖出来的幽灵在 PanelWidget.draggedStack 上（详见 NeiDraggedStack），两条都要认。
        if (button == 0 && overSearch) {
            ItemStack dragged = gui.mc.thePlayer == null ? null : gui.mc.thePlayer.inventory.getItemStack();
            if (dragged == null) dragged = NeiDraggedStack.current();
            if (dragged != null && dragged.getItem() != null) {
                history.remember(gui.search.getText());
                applySearch(dragged.getDisplayName());
                history.remember(gui.search.getText());
                gui.search.setFocused(true);
                return true;
            }
        }
        if (button == 1 && overSearch) clearSearch();
        gui.search.mouseClicked(mx, my, button);
        if (x >= SCROLL_X && x < SCROLL_X + SCROLL_WIDTH && y >= TRACK_Y && y < TRACK_Y + TRACK_HEIGHT) {
            int pages = Math.max(1, data().getInteger("itemPages"));
            int target = trackTarget(y, pages);
            if (target != data().getInteger("itemPage"))
                gui.send(1, target - data().getInteger("itemPage"), "");
            return true;
        }
        int pos = position(x, y);
        int[] order = data().getIntArray("order");
        if (pos < 0) return false;
        if (pos >= order.length) {
            if ((button != 0 && button != 1) || essentiaView() || !data().getBoolean("fluidsEnabled")) return false;
            if (TerminalFluidTransfer.contents(gui.mc.thePlayer.inventory.getItemStack()) == null) return false;
            gui.sendFluidClick(10, -1, button == 0 || GuiScreen.isShiftKeyDown());
            return true;
        }
        if (order[pos] == 1) {
            fluidClick(fluidIndexOf(pos, order), button);
        } else {
            itemClick(itemIndexOf(pos, order), button);
        }
        return true;
    }

    /** Item rows keep every gesture they had; the index is the row's place in the page's item list. */
    private void itemClick(int index, int button) {
        ItemStack held = gui.mc.thePlayer.inventory.getItemStack();
        // Ctrl+left click pins the item for this player: the shortlist floats above the sort on every terminal and
        // survives a relog (TerminalContainer.togglePin). It takes no inventory, so a held stack does not matter.
        if (button == 0 && GuiScreen.isCtrlKeyDown()) gui.send(TerminalContainer.ACTION_TOGGLE_PIN, index, "");
        else if (button == 2) gui.craft().requestCraft(index);
        else if (button == 0 && GuiScreen.isShiftKeyDown() && held == null)
            gui.send(TerminalContainer.ACTION_TAKE_STACK, index, "");
        else if (button == 0 || button == 1)
            gui.send(held != null ? button == 1 ? TerminalContainer.ACTION_DEPOSIT_ONE : 4
                    : button == 1 ? TerminalContainer.ACTION_EXTRACT_HALF : 5, index, "");
    }

    /**
     * Fluid rows: the container in the cursor decides the gesture, exactly as the two channels are really split. A
     * container means the fluid channel (fill it, or pour it back); an empty hand means the item channel, which can only
     * hand out drops while a fluid discretizer is on the grid - the server says so when there is none.
     */
    private void fluidClick(int index, int button) {
        if (essentiaView()) {
            if (button == 0 || button == 1) gui.send(TerminalContainer.ACTION_ESSENTIA_TRANSFER, index, "");
            return;
        }
        boolean shift = GuiScreen.isShiftKeyDown();
        ItemStack held = gui.mc.thePlayer.inventory.getItemStack();
        if (button != 0 && button != 1) return;
        if (held != null) gui.sendFluidClick(9, index, button == 0 || shift);
        else if (button == 0) gui.sendFluidClick(TerminalContainer.ACTION_FLUID_DROP, index, shift);
    }

    @Override void mouseWheel(int x, int y, int delta) {
        if (position(x, y) < 0) return;
        // Shift turns one page into five: a terminal with a few hundred kinds needs a way to cross it quickly.
        int step = GuiScreen.isShiftKeyDown() ? 5 : 1;
        gui.send(1, delta > 0 ? -step : step, "");
    }

    /**
     * Keyboard of the storage area: Ctrl+F focuses the search field from anywhere in the window, Escape clears it,
     * Home/End jump to the first/last page, and R / U ask NEI for the recipes / usages of the item under the cursor -
     * the same two lookups NEI's own keys perform on a hovered slot. This grid has no slots for NEI to hover, so the
     * terminal forwards the key itself; asking the <em>network</em> to craft stays on the middle click, where it was.
     */
    @Override boolean keyTyped(char typed, int key) {
        if (GuiScreen.isCtrlKeyDown() && key == 33) {
            gui.search.setFocused(true);
            gui.search.setCursorPositionEnd();
            return true;
        }
        if (!gui.search.isFocused()) {
            if (key == 199) { gui.send(1, -9999, ""); return true; }
            if (key == 207) { gui.send(1, 9999, ""); return true; }
            if ((key == 19 || key == 22) && hovered >= 0) {
                boolean usage = key == 22;
                int[] order = data().getIntArray("order");
                if (hovered < order.length && order[hovered] == 1) {
                    NeiLookup.showFluid(hoveredFluid(), usage);
                } else {
                    NeiLookup.showRecipe(hoveredItem(), usage);
                }
                return true;
            }
            return false;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            clearSearch();
            gui.search.setFocused(false);
            return true;
        }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            history.remember(gui.search.getText());
            gui.search.setFocused(false);
            return true;
        }
        String before = gui.search.getText();
        if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) {
            String recalled = key == Keyboard.KEY_UP ? history.older(before) : history.newer(before);
            if (!recalled.equals(before)) applySearch(recalled);
            return true;
        }
        if (gui.search.textboxKeyTyped(typed, key)) {
            String after = gui.search.getText();
            if (!after.equals(before)) history.endBrowsing();
            gui.send(0, 0, after);
        }
        return true;
    }

    private void clearSearch() {
        history.remember(gui.search.getText());
        applySearch("");
    }

    private void applySearch(String text) {
        gui.search.setText(text);
        gui.send(0, 0, gui.search.getText());
    }

    /** The item stack of the hovered page position, or null when that position holds a fluid (or nothing). */
    private ItemStack hoveredItem() {
        int[] order = data().getIntArray("order");
        if (hovered < 0 || hovered >= order.length || order[hovered] != 0) return null;
        NBTTagList items = data().getTagList("items", 10);
        int index = itemIndexOf(hovered, order);
        if (index >= items.tagCount()) return null;
        IAEItemStack stack = AEItemStack.loadItemStackFromNBT(items.getCompoundTagAt(index));
        return stack == null ? null : stack.getItemStack();
    }

    /** The fluid stack of the hovered page position, or null when that position holds an item (or nothing). */
    private net.minecraftforge.fluids.FluidStack hoveredFluid() {
        int[] order = data().getIntArray("order");
        if (hovered < 0 || hovered >= order.length || order[hovered] != 1) return null;
        NBTTagList fluids = data().getTagList("fluids", 10);
        int index = fluidIndexOf(hovered, order);
        if (index >= fluids.tagCount()) return null;
        IAEFluidStack stack = AEFluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(index));
        return stack == null ? null : stack.getFluidStack();
    }

    /** Merged position under the cursor, or -1. One grid, one rectangle. */
    private int position(int x, int y) {
        if (x < GRID_X || x >= GRID_X + GRID_COLUMNS * 18) return -1;
        if (y < GRID_Y || y >= GRID_Y + GRID_ROWS * 18) return -1;
        return (x - GRID_X) / 18 + (y - GRID_Y) / 18 * GRID_COLUMNS;
    }

    private static int posX(int pos) { return GRID_X + pos % GRID_COLUMNS * 18; }

    private static int posY(int pos) { return GRID_Y + pos / GRID_COLUMNS * 18; }

    /** Position of one item row inside the merged page: how many item rows come before it. */
    private static int itemIndexOf(int pos, int[] order) {
        int index = 0;
        for (int i = 0; i < pos && i < order.length; i++) if (order[i] == 0) index++;
        return index;
    }

    /** Position of one fluid row inside the merged page: how many fluid rows come before it. */
    private static int fluidIndexOf(int pos, int[] order) {
        int index = 0;
        for (int i = 0; i < pos && i < order.length; i++) if (order[i] == 1) index++;
        return index;
    }

    /**
     * The pager track: a groove and a one-page thumb, drawn only while there is more than one page. It is a position
     * indicator and a click target, not a drag handle - MC routes drags for real container slots only, and a handle that
     * cannot be dragged would promise more than it does.
     */
    private void track() {
        int pages = Math.max(1, data().getInteger("itemPages"));
        if (pages <= 1) return;
        int page = Math.max(0, Math.min(pages - 1, data().getInteger("itemPage")));
        int length = Math.max(8, TRACK_HEIGHT / pages);
        int offset = (TRACK_HEIGHT - length) * page / Math.max(1, pages - 1);
        gui.fill(SCROLL_X, TRACK_Y, SCROLL_WIDTH, TRACK_HEIGHT, 0x40000000);
        gui.fill(SCROLL_X, TRACK_Y + offset, SCROLL_WIDTH, length, 0xa0c8d8ff);
    }

    private int trackTarget(int y, int pages) {
        int rel = Math.max(0, Math.min(TRACK_HEIGHT - 1, y - TRACK_Y));
        if (pages <= 1) return 0;
        return Math.min(pages - 1, rel * (pages - 1) / (TRACK_HEIGHT - 1));
    }

    private NBTTagCompound data() { return gui.container.clientSnapshot; }

    /** True while the fluids shown are TE's aspect gasses only (the essentia view). */
    private boolean essentiaView() {
        return data().getInteger("typeFilter") == TerminalContainer.TYPE_ESSENTIA;
    }

    /**
     * Amount under one fluid row: milli-buckets, or TE's essentia units in the essentia view. The conversion is TE's own
     * ratio, so a future change of it moves with the mod rather than with this line.
     */
    private String fluidAmount(IAEFluidStack stack) {
        // The TE guard comes first: without Thaumic Energistics the bridge class cannot even be loaded, and a filter the
        // player can still cycle onto must not turn into a NoClassDefFoundError in the middle of a frame.
        if (!essentiaView() || !data().getBoolean("essentiaEnabled")) return ExactAmounts.format(stack);
        long fluid = ExactAmounts.saturated(ExactAmounts.get(stack));
        return ExactAmounts.format(java.math.BigInteger.valueOf(EssentiaBridge.toEssentia(fluid)));
    }

    /** One page counter for the whole area; the two channels are one list, so there is one page number. */
    private String page() {
        return (data().getInteger("itemPage") + 1) + "/" + Math.max(1, data().getInteger("itemPages"));
    }

    String sortByLabel() { return gui.tr(KEYS[choice("sortBy", KEYS.length)]); }
    String sortDirLabel() { return gui.tr(data().getInteger("sortDir") == -1 ? "sort_desc" : "sort_asc"); }
    String filterLabel() { return gui.tr(FILTERS[choice("typeFilter", FILTERS.length)]); }
    void cycleSortBy() { gui.send(TerminalContainer.ACTION_SORT_BY, 0, "" + ((choice("sortBy", KEYS.length) + 1) % KEYS.length)); }
    void cycleSortDir() { gui.send(TerminalContainer.ACTION_SORT_DIR, 0, data().getInteger("sortDir") == -1 ? "1" : "-1"); }
    void cycleTypeFilter() { gui.send(TerminalContainer.ACTION_TYPE_FILTER, 0, "" + ((choice("typeFilter", FILTERS.length) + 1) % FILTERS.length)); }
    private int choice(String key, int size) { return Math.max(0, Math.min(size - 1, data().getInteger(key))); }
}
