package moze_intel.projecte.integration.ae2;

import appeng.client.gui.AEBaseGui;
import appeng.client.gui.widgets.GuiProgressBar;
import appeng.client.gui.widgets.GuiProgressBar.Direction;
import appeng.client.gui.widgets.GuiSimpleImgButton;
import appeng.core.AELog;
import appeng.core.localization.GuiColors;
import appeng.core.localization.GuiText;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.PacketInventoryAction;
import appeng.helpers.InventoryAction;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Mouse;

/**
 * The assembler's GUI on AE2's molecular assembler sheet: same background, same 177 px body, same upgrade column and the
 * same progress channel (695 client/gui/implementations/GuiMAC.java:36-41, :59-69), and no new png.
 *
 * <p>The MAC sheet spends its middle on a 3x3 pattern grid, a pattern slot, an arrow and an output slot. This block has
 * none of those, and painting dead frames there would only invite clicks that can never do anything, so that furniture
 * is covered with the sheet's own panel grey and the freed space carries the queue, mode, card and progress readouts
 * (see drawBG for the sampled rectangles).
 *
 * <p>It extends AEBaseGui, like GuiMAC extends GuiUpgradeable does, and not GuiUpgradeable itself: every widget that
 * class adds is bound to an AE2 setting this block does not have, and its title is a GuiText constant, while ours is
 * the tier specific block name.
 */
@SideOnly(Side.CLIENT)
public final class AssemblerGui extends AEBaseGui {
    /** 695 GuiMAC:67-69 with GuiUpgradeable:207-209: the body and its upgrade column are one sheet. */
    private static final String BACKGROUND = "guis/mac.png";
    /** 695 GuiUpgradeable:166-169: 177 px of body, then a 35 px upgrade column cut out of the same sheet. */
    private static final int BODY = 177;
    private static final int COLUMN = 35;
    /** Five upgrade slots, one per 18 px (695 ContainerMAC:146-149). */
    private static final int UPGRADE_SLOTS = 5;
    /**
     * The body colour of the sheet itself, sampled at a plain spot (12,95) as RGB 198,198,198, so a patch of it is
     * indistinguishable from the panel. InterfaceGui paints its page strip with the same value (InterfaceGui:46).
     */
    private static final int PANEL = 0xFFC6C6C6;
    /**
     * The one patch of that grey which covers every piece of the MAC furniture this block cannot use. Read off
     * mac.png (256x256): the 3x3 wells span x 28-81 / y 29-82, the pattern frame x 125-142 / y 15-32, and the arrow
     * with its output frame x 111-146 / y 44-69, and every pixel of this rect is either that furniture or the flat
     * grey between it, so the patch changes nothing else on the sheet. It ends at x 146: the progress channel the bar
     * draws on starts at 148 (x 148-153 / y 48-65), and the body frame (x 0-2, 173-175) and the upgrade column
     * (x 179-210) stay clear. Painted with drawRect, so both far edges are exclusive: x 24-146 / y 15-82.
     */
    private static final int PATCH_X = 24;
    private static final int PATCH_Y = 15;
    private static final int PATCH_RIGHT = 147;
    private static final int PATCH_BOTTOM = 83;
    /**
     * The status block inside it: one left edge, one step of 12 px (the 8 px glyph height plus 4 px of leading), and
     * 4 px of grey to the left of it. The block is 44 px tall, i.e. y 27-71 in a 68 px patch, 12 px from either edge.
     */
    private static final int TEXT_X = 28;
    private static final int TEXT_Y = 27;
    private static final int TEXT_STEP = 12;
    /**
     * The assembly line's panel is 72 px taller than the MAC's so the pattern window fits below every piece of furniture
     * the sheet already has. mac.png is only 197 rows of panel, so the body is blitted in three slices instead of one
     * (see drawBG): rows 0-113 as they are, a 72 px band of the sheet's own flat grey with its two side bevels
     * stretched, and the player inventory picture (rows 114-196, 83 rows) moved down by exactly that band.
     *
     * <p>269 is also the ceiling a 1080p screen leaves at Minecraft's automatic GUI scale of 4 (1080 / 4 = 270 logical
     * rows), which is why the window is four rows and not six: more rows are reached by paging, never by a taller panel,
     * and the panel height is therefore a per tier constant that is never recomputed while the GUI is open.
     */
    private static final int HEIGHT_PATTERN = 269;
    /** Last row of mac.png above the player inventory picture: row 113 is the flat grey before the first slot well. */
    private static final int SPLIT = 114;
    /** Height of that picture, the panel's own bottom bevel included. */
    private static final int PLAYER = 83;
    /** The pattern band, i.e. what the panel grew by: y 114..186 on the assembly line. It starts above 114 in practice:
     *  the sheet's rows 83-113 are flat grey too, so the window and its label sit on one continuous grey field. */
    private static final int BAND = HEIGHT_PATTERN - PLAYER - SPLIT;
    /** The library label, above the window and under the patched furniture. */
    private static final int PATTERNS_X = 8;
    private static final int PATTERNS_Y = 88;
    /** The grey strip the page arrows sit on: under the upgrade column, which ends at y 104 (14 + 5 * 18), and wide
     *  enough for the pair plus the counter - the place InterfaceGui puts its own pair (:94-95, :282). */
    private static final int STRIP_TOP = 104;
    private static final int STRIP_BOTTOM = 136;
    private static final int PAGE_LEFT_X = 177;
    private static final int PAGE_RIGHT_X = 195;
    private static final int PAGE_ROW_Y = 106;
    private static final int PAGE_COUNT_X = 181;
    private static final int PAGE_COUNT_Y = 124;
    /** 695 client/gui/widgets/GuiImgButton:205-216 maps RelativeDirection.LEFT to icon 51 and RIGHT to 50, the two icon
     *  only buttons InterfaceGui uses for its page book (:94-95). AE2 registers no up/down pair for this widget, so the
     *  vertical window is still paged left/right. */
    private static final int ICON_LEFT = 51;
    private static final int ICON_RIGHT = 50;
    /**
     * The 18x18 slot well this GUI tiles under the window, read off mac.png: the cell of the player inventory grid that
     * starts at (7,114) - dark along its top and left, white along its bottom and right, fill g139 inside. The band the
     * window sits on is flat grey, so without this the pattern slots would have no frames at all, and tiling the sheet's
     * own cell at the 18 px pitch keeps them identical to the inventory's.
     */
    private static final int WELL_X = 7;
    private static final int WELL_Y = 114;
    private static final int WELL = 18;

    private final AssemblerContainer container;
    private final AETier tier;
    private final ItemStack title;
    private GuiProgressBar bar;
    private GuiSimpleImgButton previousPage;
    private GuiSimpleImgButton nextPage;
    /** The rows/page the slots were last laid out for; compared against the container's synced values every tick. */
    private int shownRows = -1;
    private int shownPage = -1;
    /** Page the last request asked for, or -1 when there is none outstanding. A request cursor only: the slots are
     *  never laid out for it, and it exists so that two fast clicks or wheel notches stack up instead of both asking the
     *  server for the same page while its answer is in flight. */
    private int requestedPage = -1;

    public AssemblerGui(AssemblerContainer container) {
        super(container);
        this.container = container;
        this.tier = AEBlock.tier(container.assembler());
        // The tier specific block name, i.e. the same string the item in the hotbar shows (tile.pe_ae_*_assembler.name).
        this.title = AEBlock.stack(container.assembler(), "assembler");
        // 695 GuiMAC:31 and GuiUpgradeable:74-83: 197 tall, and 211 wide unless a network tool widens the panel. The
        // assembly line's panel is 72 px taller, and AssemblerContainer.getHeight() is what binds the player inventory
        // to the bottom of whichever panel this is. The height depends on the tier alone, never on how many rows the
        // library has, so it is decided once here and in that container method.
        this.ySize = this.tier.instant ? HEIGHT_PATTERN : 197;
        this.xSize = 211;
        if (container.hasToolbox()) this.xSize = container.getToolboxSize() == 5 ? 290 : 246;
    }

    @Override public void initGui() {
        super.initGui();
        // 695 GuiMAC:39 with :61-63: the bar sits on the channel the sheet paints at uv 148,201 and is positioned in
        // absolute screen coordinates, which is how GuiContainer draws its button list.
        this.bar = new GuiProgressBar(this.container, BACKGROUND, this.guiLeft + 148, this.guiTop + 48, 148, 201, 6, 18,
                Direction.VERTICAL);
        this.buttonList.add(this.bar);
        if (!this.tier.instant) return;
        // The page book of the library: InterfaceGui:94-97 places the same pair of icon buttons 18 px apart.
        this.previousPage = new GuiSimpleImgButton(this.guiLeft + PAGE_LEFT_X, this.guiTop + PAGE_ROW_Y, ICON_LEFT, "");
        this.nextPage = new GuiSimpleImgButton(this.guiLeft + PAGE_RIGHT_X, this.guiTop + PAGE_ROW_Y, ICON_RIGHT, "");
        this.buttonList.add(this.previousPage);
        this.buttonList.add(this.nextPage);
        this.applyWindow();
    }

    @Override public void drawBG(int offsetX, int offsetY, int mouseX, int mouseY) {
        this.bindTexture(BACKGROUND);
        if (!this.tier.instant) {
            this.drawTexturedModalRect(offsetX, offsetY, 0, 0, BODY, this.ySize);
        } else {
            // Three slices of the same sheet rather than one taller rectangle, because mac.png has no panel rows past
            // 196: the block's own furniture, then the flat grey the pattern band is drawn on with the two side bevels
            // stretched through it (source rows 6-81 of columns 0-2 and 173-175, which are straight there), then the
            // player inventory picture at its new place. Nothing above SPLIT moves, so the patch and the text below
            // keep the exact coordinates they had.
            this.drawTexturedModalRect(offsetX, offsetY, 0, 0, BODY, SPLIT);
            this.drawRect(offsetX + 3, offsetY + SPLIT, offsetX + BODY - 4, offsetY + this.ySize - PLAYER, PANEL);
            this.drawTexturedModalRect(offsetX, offsetY + SPLIT, 0, 6, 3, BAND);
            this.drawTexturedModalRect(offsetX + BODY - 4, offsetY + SPLIT, BODY - 4, 6, 3, BAND);
            this.drawTexturedModalRect(offsetX, offsetY + this.ySize - PLAYER, 0, SPLIT, BODY, PLAYER);
        }
        // 695 GuiUpgradeable:167-169: the column is 14 px of header plus 18 px per slot, cut from the same sheet.
        this.drawTexturedModalRect(offsetX + BODY, offsetY, BODY, 0, COLUMN, 14 + UPGRADE_SLOTS * 18);
        if (this.tier.instant) {
            // 695 GuiUpgradeable:166 paints only the left 177 columns, so the piece of panel under the column is ours to
            // fill; the page arrows stand on it. InterfaceGui:282 fills its own strip the same way.
            this.drawRect(offsetX + BODY, offsetY + STRIP_TOP, offsetX + BODY + COLUMN, offsetY + STRIP_BOTTOM, PANEL);
        }
        // The wells of the visible pattern slots, on top of the grey band and under the items the slots draw later.
        IInventory library = this.container.patternLibraryView();
        if (library != null) {
            for (Slot slot : this.container.inventorySlots) {
                if (slot.inventory != library) continue;
                if (slot.xDisplayPosition < 0 || slot.yDisplayPosition < 0) continue;
                this.drawTexturedModalRect(offsetX + slot.xDisplayPosition - 1, offsetY + slot.yDisplayPosition - 1,
                        WELL_X, WELL_Y, WELL, WELL);
            }
        }
        // One patch over all of it (PATCH_X and its comment). The two rectangles it replaces left the pattern frame
        // and the arrow standing between them, and the lower one ended at y 82, under the last status line.
        this.drawRect(offsetX + PATCH_X, offsetY + PATCH_Y, offsetX + PATCH_RIGHT, offsetY + PATCH_BOTTOM, PANEL);
        if (!this.container.hasToolbox()) return;
        // 695 GuiUpgradeable:170-183: the box AE2 opened beside the panel has to be painted with it, or its slots hang
        // in the air. The sheet paints this block's 3x3 at exactly this offset.
        if (this.container.getToolboxSize() == 5) {
            this.bindTexture("guis/advanced_toolbox.png");
            this.drawTexturedModalRect(offsetX + 178, offsetY + this.ySize - 90 - 7, 0, 0, 104, 104);
            this.bindTexture(BACKGROUND);
        } else {
            this.drawTexturedModalRect(offsetX + 178, offsetY + this.ySize - 90, 178, this.ySize - 90, 68, 68);
        }
    }

    @Override public void drawFG(int offsetX, int offsetY, int mouseX, int mouseY) {
        // 695 GuiMAC:55: the percentage rides the bar as its tooltip message.
        this.bar.setFullMsg(this.container.getCurrentProgress() + "%");
        int ink = GuiColors.UpgradableTitle.getColor();
        this.fontRendererObj.drawString(this.title == null ? "" : this.title.getDisplayName(), 8, 6, ink);
        // The status block: four rows on one left edge, one step apart, each row's bounding box given as (x, y, w, h)
        // with the widest text it can hold in the default font. The queue row is the widest, so the whole block spans
        // x 28-127 / y 27-70 at worst: 19 px inside the patch on the right and 12 px inside it at the bottom.
        //   queue    x 28, y 27, w 100, h 8   "Queue 99.9K / 99.9K"; the Chinese form is 88
        //   mode     x 28, y 39, w 34,  h 8   "instant"
        //   card     x 28, y 51, w 80,  h 8   "Cards 99.9K / 5"; "no card" is 40
        //   progress x 28, y 63, w 76,  h 8   "Progress 100%"
        String[] lines = {
                // jobCap, not queue, is the ceiling jobs are actually retained under (AETier.jobCap).
                StatCollector.translateToLocalFormatted("pe.ae.assembler.queue",
                        count(this.container.queued), count(this.tier.jobCap)),
                StatCollector.translateToLocal(
                        this.tier.instant ? "pe.ae.assembler.mode_instant" : "pe.ae.assembler.mode_step"),
                // The card row only exists on the tiers that install one; the assembly line takes none
                // (AETier.upgrade is null). The count comes from the field the server samples, never from the tile:
                // drawFG runs every frame, and asking the tile resolves its tier, which is a chunk lookup
                // (AEBlock.tier) plus one more per card slot.
                this.tier.upgrade == null ? StatCollector.translateToLocal("pe.ae.assembler.no_card")
                        : StatCollector.translateToLocalFormatted("pe.ae.assembler.cards",
                                count(this.container.cards), UPGRADE_SLOTS),
                StatCollector.translateToLocalFormatted("pe.ae.assembler.progress", this.container.progress)};
        for (int i = 0; i < lines.length; i++) {
            this.fontRendererObj.drawString(lines[i], TEXT_X, TEXT_Y + i * TEXT_STEP, ink);
        }
        if (this.tier.instant) {
            // The pattern band: its label, and the page the book is open on. The counter sits under the arrows, the way
            // InterfaceGui:261-265 puts its own counter under its own pair.
            this.fontRendererObj.drawString(StatCollector.translateToLocal("pe.ae.assembler.patterns"),
                    PATTERNS_X, PATTERNS_Y, ink);
            this.fontRendererObj.drawString((this.container.page + 1) + "/" + (this.container.maxPage() + 1),
                    PAGE_COUNT_X, PAGE_COUNT_Y, ink);
        } else {
            // The metered tiers have no library and their panel has no room for one: one line in the flat grey band
            // between the patched furniture (bottom 82) and the player inventory label (ySize - 96 + 3 = 104), which
            // nothing else is drawn on.
            this.fontRendererObj.drawString(StatCollector.translateToLocal("pe.ae.assembler.no_patterns"), 8,
                    PATCH_BOTTOM + 7, ink);
        }
        // 695 GuiUpgradeable:137-141: label and ink are AE2's own, so the Chinese names come from AE2's lang file.
        this.fontRendererObj.drawString(GuiText.inventory.getLocal(), 8, this.ySize - 96 + 3,
                GuiColors.UpgradableInventory.getColor());
    }

    /**
     * A counter as the panel has room for it: four digits print as they are, which is the widest jobCap any tier has
     * today (256, 1024), and five and more are abbreviated the way TerminalGui.format abbreviates the cell amounts
     * (:899-921, 1.02K / 2.15M / 1G). The int32 ceiling then reads "2.15G", 26 px, where ten digits would be 60 px
     * and the queue row 168 px against the 114 px the text box has.
     */
    private static String count(int value) {
        if (value < 10000) return Integer.toString(value);
        int unit = value < 1000000 ? 1000 : value < 1000000000 ? 1000000 : 1000000000;
        String suffix = unit == 1000 ? "K" : unit == 1000000 ? "M" : "G";
        double scaled = value / (double) unit;
        String text = scaled >= 100 ? Long.toString(Math.round(scaled))
                : String.format(java.util.Locale.ROOT, scaled >= 10 ? "%.1f" : "%.2f", scaled);
        if (text.indexOf('.') >= 0) {
            while (text.endsWith("0")) text = text.substring(0, text.length() - 1);
            if (text.endsWith(".")) text = text.substring(0, text.length() - 1);
        }
        // Rounding at the top of a unit reaches 1000 ("999999" would print as "1000K"), so step up one unit there.
        // An int never reaches 1000 in G: 2.15 is the largest scaled value it has.
        if (!"1000".equals(text)) return text + suffix;
        return "K".equals(suffix) ? "1M" : "1G";
    }

    /**
     * The slots outside the window are parked off the panel (AssemblerContainer.HIDDEN); skipping them here keeps 200
     * slots out of the render loop. This is the same guard InterfaceGui:404-408 puts in front of the same call - AEBaseGui
     * reaches this once per slot per frame.
     */
    @Override public void func_146977_a(Slot slot) {
        if (slot.xDisplayPosition < 0 || slot.yDisplayPosition < 0) return;
        super.func_146977_a(slot);
    }

    /**
     * Follows the server's window. Nothing here computes a row count or a page: both come from the container's synced
     * fields, and this only notices when they moved and lays the slots out again (assembler CPU style: one int compare
     * per tick, 216 coordinate writes only on a change).
     */
    @Override public void updateScreen() {
        super.updateScreen();
        if (this.shownRows == this.container.rows && this.shownPage == this.container.page) return;
        // The server's answer is in: whatever was asked for is settled, so the next click starts from the page it shows.
        this.requestedPage = -1;
        this.applyWindow();
    }

    /** Lays the window out for the synced rows/page and mirrors them onto the two arrows. */
    private void applyWindow() {
        if (!this.tier.instant) return;
        this.shownRows = this.container.rows;
        this.shownPage = this.container.page;
        this.container.applyWindow();
        if (this.previousPage != null) this.previousPage.enabled = this.shownPage > 0;
        if (this.nextPage != null) this.nextPage.enabled = this.shownPage < this.container.maxPage();
    }

    @Override protected void actionPerformed(GuiButton btn) {
        if (btn == this.previousPage) {
            this.requestPage(-1);
            return;
        }
        if (btn == this.nextPage) {
            this.requestPage(1);
            return;
        }
        super.actionPerformed(btn);
    }

    /** The wheel turns the window's page, routed the way TerminalGui:463-475 routes its own (:463-465 reads the wheel,
     *  :475 hands it to the panel under the cursor). */
    @Override public void handleMouseInput() {
        super.handleMouseInput();
        if (!this.tier.instant) return;
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        this.requestPage(wheel < 0 ? 1 : -1);
    }

    /**
     * Asks the server for a page. The page is deliberately not applied here: the container clamps the request against
     * the row count it owns and the answer comes back on the GuiSync channel (:rows, :page), so the client can never show
     * a page the server does not agree with - the page is not view state the two sides may differ on. The channel is the
     * one InterfaceGui:317-326 uses for its own container request, PacketInventoryAction routed to the open container
     * (695 core/sync/packets/PacketInventoryAction.java:172).
     */
    private void requestPage(int delta) {
        // Asked for relative to the page the server last confirmed, or to the one this GUI already asked for, so that a
        // burst of clicks walks the pages instead of repeating one request into the round trip.
        int base = this.requestedPage >= 0 ? this.requestedPage : this.container.page;
        int target = Math.max(0, Math.min(this.container.maxPage(), base + delta));
        if (target == this.container.page) {
            this.requestedPage = -1;
            return;
        }
        this.requestedPage = target;
        try {
            NetworkHandler.instance.sendToServer(new PacketInventoryAction(InventoryAction.PICKUP_OR_SET_DOWN,
                    AssemblerContainer.REQUEST_PAGE, target));
        } catch (Throwable e) {
            // The connection is going away or the packet is not routable; the page stays where it was.
            this.requestedPage = -1;
            AELog.debug(e);
        }
    }
}
