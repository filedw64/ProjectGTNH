package moze_intel.projecte.integration.ae2;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.nbt.NBTTagCompound;

/**
 * W59: the pattern cache area. Two of its four rows are on screen at a time; the wheel and two small buttons step the
 * page, and the server owns the page and ships it with the snapshot, so this panel never decides one - it draws the
 * page it was told about and forwards the gesture.
 *
 * <p>The 36 cells are real container slots ({@link TerminalContainer} registers them and parks everything outside the
 * visible page), so a click, a shift transfer and the cursor stack are the base container's business. This panel owns
 * the frame, the title, the pager band and the one switch button that already has a home here, the folded state of the
 * management area.
 *
 * <p>Its rectangle is the free band under the storage column (y 366..448) and overlaps no other panel, which is what
 * makes the wheel unambiguous: the dispatcher asks the first panel whose rectangle contains the cursor, and no two of
 * them contain the same point.
 */
@SideOnly(Side.CLIENT)
final class CachePanel extends TerminalPanel {

    private static final Rect RECT = new Rect(4, 366, 164, 82);
    /** The two visible rows; a wheel inside this rectangle asks the server for the other page. */
    static final int SLOTS_X = TerminalContainer.CACHE_X, SLOTS_Y = TerminalContainer.CACHE_Y;
    static final int SLOTS_WIDTH = TerminalContainer.CACHE_COLUMNS * 18;
    static final int SLOTS_HEIGHT = TerminalContainer.CACHE_ROWS_SHOWN * 18;
    static final int TITLE_X = 8, TITLE_Y = 370, NOTE_Y = 402;
    /** Pager band under the two rows: two step buttons, the page counter and the one switch button of this round. */
    static final int PREV_X = 6, NEXT_X = 26, PAGER_Y = 420, PAGER_WIDTH = 18;
    static final int PAGE_X = 50, PAGE_Y = 424;
    static final int EXPAND_X = 96, EXPAND_Y = 420, EXPAND_WIDTH = 66;
    /**
     * P2-B2: where that button sits while the mapping board owns the band. It cannot stay at 420: the board's three
     * resolved rows are there. Up on the board's title line it covers nothing - the title text ends at x 92 - and the
     * button that folds the board away is the one thing that must stay reachable from the board itself.
     */
    static final int BOARD_EXPAND_Y = 367;

    CachePanel(TerminalGui gui) { super(gui); }

    /**
     * Ctrl+middle click on one cache cell renames the encoded pattern in it. The write happens on the server
     * ({@code ACTION_RENAME_PATTERN}); the click never reaches the base container because a panel answers first.
     */
    private void openPatternRename(int mx, int my) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (x < SLOTS_X || x >= SLOTS_X + SLOTS_WIDTH || y < SLOTS_Y || y >= SLOTS_Y + SLOTS_HEIGHT) return;
        int cell = (x - SLOTS_X) / 18 + (y - SLOTS_Y) / 18 * TerminalContainer.CACHE_COLUMNS;
        gui.openPatternRename(TerminalContainer.CACHE_START + page() * TerminalContainer.CACHE_PAGE_SIZE + cell);
    }

    /** The rename field's own rectangle, drawn over the two visible rows while it is open. */
    @Override void drawBackgroundOverlay() {
        if (gui.patternRenameIndex < 0) return;
        gui.panel(8, 378, 160, 34);
        gui.text(gui.tr("rename_pattern"), 12, 382, 0xffe066);
        gui.patternRename.drawTextBox();
    }

    @Override Rect getRectangle() { return RECT; }

    @Override void drawBackground(float partial, int mx, int my) {
        gui.panel(RECT.x, RECT.y, RECT.width, RECT.height);
    }

    @Override void drawForeground(int mx, int my) {
        // P2-B2: while the management area is expanded this band is the mapping board's, and the board is drawn by the
        // interface browser - every mapping, its key field and its rows belong to that panel, so they stay in one
        // place instead of being split over two. The frame above is still drawn here, so the band never looks empty.
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (folded()) {
            gui.interfaces().drawBoard(mx, my);
            if (TerminalGui.inside(x, y, EXPAND_X, BOARD_EXPAND_Y, EXPAND_WIDTH, 16))
                gui.hint(gui.tr("expand_hint"), x, y);
            return;
        }
        gui.text(gui.tr("cache"), TITLE_X, TITLE_Y, 0xe8efff);
        // Page labels read 1 based everywhere else in this window (inputPage + 1, interfacePage + 1); page() stays the
        // 0 based index the layout and the staged mask are computed from, so only the label shifts.
        gui.text((page() + 1) + "/" + pages(), PAGE_X, PAGE_Y, 0xffffff);
        drawStaged(mx, my);
        if (TerminalGui.inside(x, y, EXPAND_X, EXPAND_Y, EXPAND_WIDTH, 16))
            gui.hint(gui.tr("expand_hint"), x, y);
    }

    /**
     * P2-B2: the ambiguity badge. A cache cell whose pattern came from the ambiguity staging of a delivery carries a
     * small corner mark, so it can be told from a pattern the player put there themselves - the two were
     * indistinguishable in the data before this round. The mark ends with the staging: as soon as the cell holds
     * anything else (taken, delivered, moved away) the container drops it, and the snapshot carries the whole set as one
     * long instead of a tag per cell.
     */
    private void drawStaged(int mx, int my) {
        long mask = data().getLong("cacheStaged");
        if (mask == 0L) return;
        int base = page() * TerminalContainer.CACHE_PAGE_SIZE;
        for (int i = 0; i < TerminalContainer.CACHE_PAGE_SIZE; i++) {
            int index = base + i;
            if (index >= TerminalContainer.CACHE_SIZE || (mask & (1L << index)) == 0L) continue;
            int x = SLOTS_X + i % TerminalContainer.CACHE_COLUMNS * 18;
            int y = SLOTS_Y + i / TerminalContainer.CACHE_COLUMNS * 18;
            gui.badge(x + 12, y, 0xffffb84d);
        }
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (!TerminalGui.inside(x, y, SLOTS_X, SLOTS_Y, SLOTS_WIDTH, SLOTS_HEIGHT)) return;
        int cell = (x - SLOTS_X) / 18 + (y - SLOTS_Y) / 18 * TerminalContainer.CACHE_COLUMNS;
        if ((mask & (1L << (base + cell))) != 0L) gui.hint(gui.tr("staged_hint"), x, y);
    }

    /**
     * P2-B2: clicks and the wheel inside the band belong to the board while it is there. Nothing else changes: with the
     * cache on screen a plain click answers false, so it reaches the container slots exactly as it always did.
     *
     * <p>Ctrl+middle click on one of the visible cells is the exception, and it is answered here rather than by the base
     * container: it renames the encoded pattern in that cell, which is the one gesture a shelf of thirty-six patterns
     * needs (two patterns of the same machine are indistinguishable by their icons). AE2 gives the same job to its fake
     * output slots (RENAME_PATTERN_ITEM, AEBaseGui:441-452); the write itself happens on the server.</p>
     */
    @Override boolean mouseClicked(int mx, int my, int button) {
        int x = mx - gui.guiLeft(), y = my - gui.guiTop();
        if (folded()) return gui.interfaces().boardClicked(x, y, button);
        if (button != 2 || !net.minecraft.client.gui.GuiScreen.isCtrlKeyDown()) return false;
        if (x < SLOTS_X || x >= SLOTS_X + SLOTS_WIDTH || y < SLOTS_Y || y >= SLOTS_Y + SLOTS_HEIGHT) return false;
        int cell = (x - SLOTS_X) / 18 + (y - SLOTS_Y) / 18 * TerminalContainer.CACHE_COLUMNS;
        gui.openPatternRename(TerminalContainer.CACHE_START + page() * TerminalContainer.CACHE_PAGE_SIZE + cell);
        return true;
    }

    /**
     * The wheel pages the cache area. Nothing below this rectangle scrolls anything else, and the pointer can only be
     * inside one panel rectangle at a time, so the two existing wheel targets (the item grid and the fluid rows above,
     * the two ghost regions to the right) keep their precedence by geometry alone.
     */
    @Override void mouseWheel(int x, int y, int delta) {
        if (folded()) {
            // P2-B2: the board scrolls on the client alone - its rows are already here, so no page request is sent.
            gui.interfaces().boardWheel(delta);
            return;
        }
        if (!TerminalGui.inside(x, y, SLOTS_X, SLOTS_Y, SLOTS_WIDTH, SLOTS_HEIGHT)) return;
        gui.send(TerminalContainer.ACTION_CACHE_PAGE, delta > 0 ? -1 : 1, "");
    }

    /** Server owned page and its count, exactly as the snapshot carries them. */
    int page() { return data().getInteger("cachePage"); }

    int pages() { return Math.max(1, data().getInteger("cachePages")); }

    /** True while the management area is expanded, which folds this area away. */
    boolean folded() { return data().getInteger(TerminalContainer.settingKey(TerminalContainer.SW_EXPANDED)) != 0; }

    private NBTTagCompound data() { return gui.container.clientSnapshot; }
}
