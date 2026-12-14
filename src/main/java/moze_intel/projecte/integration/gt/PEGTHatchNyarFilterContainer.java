package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.GTUtility;

/**
 * <b>The whitelist page of one frequency</b> (window id {@link PEGTHatchGuiHandler#PE_GUI_NYAR_FILTER}): two tabs
 * {@code [Items][Fluids]}, nine cells with a retention number beside each, and the player's inventory.
 *
 * <p><b>The page belongs to a frequency, not to a block.</b> The nine cells and their retentions live in
 * {@link PeNyarNet#pe$pool(int)}'s filter, which every block on that frequency shares - so the page is opened from a block
 * but edits the group. The frequency is therefore part of the page's identity: the server re-checks it on every write
 * ({@link PEGTHatchNetwork#pe$nyarPage}) and the container refuses a snapshot that belongs to another frequency.</p>
 *
 * <p><b>Why the nine cells are not vanilla {@link Slot}s.</b> The wireless filter page binds nine slots because it wants
 * vanilla's item hover and, behind NEI, its drag. This page needs neither, and a slot would cost something real:
 * {@code Container#detectAndSendChanges} would push the <em>server's</em> current page into the client's cells every tick
 * - so a player looking at the fluid tab of a page whose server-side page is the item tab would have his nine cells
 * overwritten with the other tab's contents, nine packets a tick, for as long as the window stayed open. The cells are
 * therefore drawn by the screen out of the mirror below, and the mirror is filled by exactly one message
 * ({@link PEGTHatchNetwork.NyarPanelMessage}) and by nothing else. Only the player's inventory is a real slot table, which
 * is what the click packets need.</p>
 *
 * <p><b>Two halves, one mirror.</b> On the server the mirror is refreshed from the real filter by
 * {@link #pe$syncFromFilter()} - once when the window opens and once after every write - and then travels to the client.
 * On the client the same fields are filled by the message. Neither side ever derives a cell from anything else, so what the
 * player sees after a reconnect is what the server sent, not what this side remembered.</p>
 */
public final class PEGTHatchNyarFilterContainer extends Container {

    /**
     * This page's family number. It lives beside the page rather than in {@code PEGTHatchPatternContainer}'s
     * {@code FAMILY_*} run because that run's members are all that container's slot tables; {@code 21} is the wireless
     * filter page's, so this one takes {@code 22}. Only {@link PEGTHatchGuiHandler#familyOf(int)} and the log read it.
     */
    public static final int FAMILY_NYAR_FILTER = 22;

    /** Page numbers, the same pair the wireless filter page uses. */
    public static final byte PE_PAGE_ITEMS = 0;
    public static final byte PE_PAGE_FLUIDS = 1;

    /** Cells: {@link PeNyarFilter#PE_CELLS}, which the message and the filter both enumerate. */
    public static final int PE_CELLS = PeNyarFilter.PE_CELLS;

    /** A cell well and its footprint, the same numbers {@link PEGTHatchWirelessFilterContainer} draws. */
    private static final int CELL = 18;
    private static final int EDGE = 8;

    /** Title row, then the two tabs, then the grid - the wireless page's three steps. */
    private static final int TITLE_TOP = 6;
    private static final int TITLE_HEIGHT = 10;
    private static final int TAB_TOP = TITLE_TOP + TITLE_HEIGHT + 2;
    private static final int TAB_HEIGHT = 14;
    private static final int TAB_GAP = 4;
    private static final int TAB_WIDTH = (240 - 2 * EDGE - 2 * TAB_GAP) / 3;

    /** The retention box beside a cell: wide enough for ten digits at the panel's font. */
    private static final int KEEP_WIDTH = 34;
    private static final int KEEP_GAP = 2;
    /** One column is a cell plus its retention box; three of them are centred in the window. */
    private static final int COLUMN = CELL + KEEP_GAP + KEEP_WIDTH;
    private static final int COLUMN_GAP = 6;
    private static final int GRID_WIDTH = 3 * COLUMN + 2 * COLUMN_GAP;
    private static final int GRID_X = (240 - GRID_WIDTH) / 2;
    /** Row pitch: a cell (18) plus four pixels of air, so nine cells and nine boxes fit under the tabs. */
    private static final int ROW_PITCH = CELL + 4;
    private static final int GRID_TOP = TAB_TOP + TAB_HEIGHT + 8;
    private static final int GRID_HEIGHT = 3 * ROW_PITCH - 4;

    /** The one summary line under the grid: what the whole pool holds, as the server just counted it. */
    private static final int POOL_TOP = GRID_TOP + GRID_HEIGHT + 6;
    private static final int POOL_HEIGHT = 10;

    private static final int INV_X = 39;
    private static final int INV_TOP = POOL_TOP + POOL_HEIGHT + 10;
    private static final int HOTBAR_TOP = INV_TOP + 58;

    private static final int WINDOW_WIDTH = 240;
    private static final int WINDOW_HEIGHT = HOTBAR_TOP + CELL + EDGE;

    private final MTEHatchProjectEBase host;
    private final int x;
    private final int y;
    private final int z;

    /**
     * The frequency this page edits: the block's own on both sides at construction, then whatever the server's answer
     * says. It is a field rather than a call because a page must keep editing the group it was opened on - a frequency
     * edited in the panel afterwards belongs to the next window, not to this one.
     */
    private int freq;
    /** Whether the block's row is on, as the last answer carried it; the page prints it and nothing else. */
    private boolean active;

    /** The mirror: what the page draws. Server side these follow the real filter, client side the message. */
    private final ItemStack[] items = new ItemStack[PE_CELLS];
    private final FluidStack[] fluids = new FluidStack[PE_CELLS];
    private final long[] keepItems = new long[PE_CELLS];
    private final long[] keepFluids = new long[PE_CELLS];

    /** The pool snapshot: how many kinds it holds and how much of them, as the server counted it. */
    private int itemKinds;
    private int fluidKinds;
    private BigInteger itemTotal = BigInteger.ZERO;
    private BigInteger fluidTotal = BigInteger.ZERO;
    private static final AtomicLong NEXT_SESSION = new AtomicLong();
    long session;
    int stockSequence;
    PeNyarStock stock;
    PeNyarStockMessage.Reply stockReply;

    /** Current tab. Client local: nothing on the server depends on it, because every write names its page. */
    private byte page = PE_PAGE_ITEMS;

    public PEGTHatchNyarFilterContainer(EntityPlayer player, MTEHatchProjectEBase host, int x, int y, int z) {
        this.host = host;
        this.x = x;
        this.y = y;
        this.z = z;
        this.freq = host == null ? 0 : host.pe$nyarFreq();
        this.active = host != null && host.pe$nyarActive();
        // Only the player's inventory is a real slot table; the nine cells are drawn (see the class comment).
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(
                    new Slot(player.inventory, 9 + row * 9 + col, INV_X + col * CELL, INV_TOP + row * CELL));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player.inventory, col, INV_X + col * CELL, HOTBAR_TOP));
        }
        if (pe$serverSide()) {
            session = NEXT_SESSION.incrementAndGet();
            pe$syncFromFilter();
        }
    }

    // ---------------------------------------------------------------- geometry, for the screen

    public int guiWidth() {
        return WINDOW_WIDTH;
    }

    public int guiHeight() {
        return WINDOW_HEIGHT;
    }

    public int titleY() {
        return TITLE_TOP;
    }

    public int tabX(int index) {
        return EDGE + index * (TAB_WIDTH + TAB_GAP);
    }

    public int tabY() {
        return TAB_TOP;
    }

    public int tabWidth() {
        return TAB_WIDTH;
    }

    public int tabHeight() {
        return TAB_HEIGHT;
    }

    public int edge() {
        return EDGE;
    }

    /** The top left corner of that cell's well, in window coordinates; the screen draws and hits with this pair. */
    public int pe$cellX(int cell) {
        return GRID_X + (cell % 3) * (COLUMN + COLUMN_GAP);
    }

    /** See {@link #pe$cellX(int)}. */
    public int pe$cellY(int cell) {
        return GRID_TOP + (cell / 3) * ROW_PITCH;
    }

    public int pe$cellSide() {
        return CELL;
    }

    /** The retention box beside that cell: the number is printed here and a click here starts editing it. */
    public int pe$keepX(int cell) {
        return pe$cellX(cell) + CELL + KEEP_GAP;
    }

    public int pe$keepY(int cell) {
        return pe$cellY(cell);
    }

    public int pe$keepWidth() {
        return KEEP_WIDTH;
    }

    public int pe$keepHeight() {
        return CELL;
    }

    public int poolTop() {
        return POOL_TOP;
    }

    public int poolHeight() {
        return POOL_HEIGHT;
    }

    public MTEHatchProjectEBase host() {
        return host;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public int pe$freq() {
        return freq;
    }

    public boolean pe$active() {
        return active;
    }

    public byte page() {
        return page;
    }

    /** Switches tab. Client local: a write names its page, so the server never reads this. */
    public void pe$setPage(int next) {
        page = (byte) (next == PE_PAGE_FLUIDS ? PE_PAGE_FLUIDS : PE_PAGE_ITEMS);
    }

    public boolean pe$fluidPage() {
        return page == PE_PAGE_FLUIDS;
    }

    /** The cell's mark as the page draws it: the item itself, or the fluid's display stack on the fluid tab. */
    public ItemStack pe$cellStack(int cell) {
        if (cell < 0 || cell >= PE_CELLS) return null;
        if (page == PE_PAGE_FLUIDS) {
            final FluidStack fluid = fluids[cell];
            return fluid == null || fluid.getFluid() == null ? null : GTUtility.getFluidDisplayStack(fluid, false);
        }
        return items[cell];
    }

    /** The retention of that cell in the page's own unit: items on the item tab, mB on the fluid tab. */
    public long pe$keep(int cell) {
        if (cell < 0 || cell >= PE_CELLS) return 0L;
        return page == PE_PAGE_FLUIDS ? keepFluids[cell] : keepItems[cell];
    }

    public int pe$itemKinds() {
        return itemKinds;
    }

    public int pe$fluidKinds() {
        return fluidKinds;
    }

    public BigInteger pe$itemTotal() {
        return itemTotal;
    }

    public BigInteger pe$fluidTotal() {
        return fluidTotal;
    }

    /**
     * Whether this is the page opened on that block, whatever frequency this side currently believes the block has. That is
     * the only form the two halves need: the server resolves the page through
     * {@link PEGTHatchNetwork#pe$nyarPage} (which compares the frequencies itself, from the block's own side of the wire),
     * and the client's copy of the block's frequency may be one packet older than the window, so a page that refused the
     * server's own answer would show nine empty cells forever.
     */
    public boolean pe$isPageOf(int otherX, int otherY, int otherZ) {
        return x == otherX && y == otherY && z == otherZ;
    }

    // ---------------------------------------------------------------- the mirror

    /**
     * Fills the mirror from the real filter. Server side only: the filter is the truth there, and this is the moment it is
     * read - once on opening and once after every write, never per frame.
     */
    void pe$syncFromFilter() {
        final PeNyarFilter filter = pe$filter();
        for (int i = 0; i < PE_CELLS; i++) {
            if (filter == null) {
                items[i] = null;
                fluids[i] = null;
                keepItems[i] = 0L;
                keepFluids[i] = 0L;
                continue;
            }
            final ItemStack item = filter.pe$item(i);
            items[i] = item == null ? null : item.copy();
            final FluidStack fluid = filter.pe$fluid(i);
            fluids[i] = fluid == null ? null : fluid.copy();
            keepItems[i] = filter.pe$keepItem(i);
            keepFluids[i] = filter.pe$keepFluid(i);
        }
    }

    /** Fills the mirror from the server's answer. Client side; the server half uses {@link #pe$syncFromFilter()}. */
    public void pe$applyPanel(int freq, boolean active, ItemStack[] newItems, FluidStack[] newFluids,
        long[] newKeepItems, long[] newKeepFluids, int kinds, int fluidKindCount, BigInteger total, BigInteger fluidTotalAmount) {
        if (freq >= PeNyarNet.PE_MIN_FREQ && freq <= PeNyarNet.PE_MAX_FREQ) this.freq = freq;
        this.active = active;
        for (int i = 0; i < PE_CELLS; i++) {
            items[i] = newItems != null && i < newItems.length ? newItems[i] : null;
            fluids[i] = newFluids != null && i < newFluids.length ? newFluids[i] : null;
            keepItems[i] = newKeepItems != null && i < newKeepItems.length ? newKeepItems[i] : 0L;
            keepFluids[i] = newKeepFluids != null && i < newKeepFluids.length ? newKeepFluids[i] : 0L;
        }
        this.itemKinds = kinds;
        this.fluidKinds = fluidKindCount;
        this.itemTotal = total;
        this.fluidTotal = fluidTotalAmount;
    }

    /** The pool's filter for this page's frequency, or {@code null} when the frequency has none (never created here). */
    private PeNyarFilter pe$filter() {
        if (freq < PeNyarNet.PE_MIN_FREQ) return null;
        final PeNyarPool pool = PeNyarNet.pe$pool(freq);
        return pool == null ? null : pool.pe$filter();
    }

    // ---------------------------------------------------------------- the writes

    /**
     * <b>Writes one cell</b>, and the only function that does. {@code held == null} clears the cell - the empty-cursor
     * click - and on the fluid page anything that is not a fluid marker
     * ({@link PeWirelessFilter#pe$fluidForMarker(net.minecraft.item.ItemStack)}) changes nothing at all rather than
     * half-clearing the cell.
     *
     * <p>Server side only: a client's write would be a value the next answer overwrites, and the message handler has
     * already refused that case.</p>
     */
    public boolean pe$applyMark(byte pageIndex, int cell, ItemStack held) {
        if (cell < 0 || cell >= PE_CELLS) return false;
        if (pe$serverSide()) {
            final PeNyarFilter filter = pe$filter();
            if (filter == null) return false;
            if (pageIndex == PE_PAGE_FLUIDS) {
                if (held == null) {
                    filter.pe$fluid(cell, null);
                } else {
                    final FluidStack sample = PeNyarFilterMessage.pe$fluidOf(held);
                    if (sample == null) return false;
                    // One bucket of the type and not the amount that happened to be in the cell/container: a filter cell
                    // marks a type, and {@link PeNyarFilter#pe$fluid(int, FluidStack)} takes the amount as nothing but a
                    // carrier (it drops anything with amount <= 0). Same normalisation as PeWirelessFilter#pe$declareFluid.
                    filter.pe$fluid(cell, GTUtility.copyAmount(1, sample));
                }
            } else if (held == null) {
                filter.pe$item(cell, null);
            } else {
                // One item of the type for the same reason: the mark names a material, and its stack size would otherwise
                // become part of what the page shows without ever being part of what it means.
                final ItemStack mark = held.copy();
                mark.stackSize = 1;
                filter.pe$item(cell, mark);
            }
            if (host != null) host.markDirty();
            pe$syncFromFilter();
        }
        return true;
    }

    /**
     * Stores one cell's retention, clamped into {@code [0, PE_KEEP_MAX]}. The value is absolute, never a delta: the client
     * computes the next number it wants and the server stores exactly what fits.
     */
    public boolean pe$setKeep(byte pageIndex, int cell, long value) {
        if (cell < 0 || cell >= PE_CELLS) return false;
        final long clamped = value < 0L ? 0L : (value > PeNyarFilterMessage.PE_KEEP_MAX ? PeNyarFilterMessage.PE_KEEP_MAX
            : value);
        if (pe$serverSide()) {
            final PeNyarFilter filter = pe$filter();
            if (filter == null) return false;
            if (pageIndex == PE_PAGE_FLUIDS) filter.pe$keepFluid(cell, clamped);
            else filter.pe$keepItem(cell, clamped);
            if (host != null) host.markDirty();
            pe$syncFromFilter();
        }
        return true;
    }

    // ---------------------------------------------------------------- the container

    private boolean pe$serverSide() {
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        return base != null && base.isServerSide();
    }

    /** The block still has to be this one and the player within reach of it, exactly as the wireless page decides it. */
    @Override
    public boolean canInteractWith(EntityPlayer checking) {
        if (host == null || checking == null) return false;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null || checking.worldObj != base.getWorld()
            || !base.getWorld().blockExists(x, y, z)) return false;
        if (base.isServerSide() && (!PEGTHatchGuiHandler.pe$mayOpenNyar(host) || host.pe$nyarFreq() != freq)) return false;
        final TileEntity tile = base.getWorld()
            .getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return false;
        if (((IGregTechTileEntity) tile).getMetaTileEntity() != host) return false;
        return checking.worldObj == base.getWorld() && checking.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D;
    }

    /**
     * Every slot this page has is the player's inventory, so a click is the vanilla click - but only while the window is
     * still legitimate: the vanilla net handler asks for the window id and nothing else, and this is where "the block is
     * still there and the player is still at it" is asked again.
     *
     * <p>The nine cells never reach here at all: they are not slots (see the class comment), which is what makes a
     * mis-addressed cell click impossible rather than merely refused.</p>
     */
    @Override
    public ItemStack slotClick(int slotId, int button, int mode, EntityPlayer clicking) {
        if (!canInteractWith(clicking)) return null;
        return super.slotClick(slotId, button, mode, clicking);
    }

    /** Closing the page is the end of "this window looks at that filter": persist what was written under it. */
    @Override
    public void onContainerClosed(EntityPlayer closing) {
        super.onContainerClosed(closing);
        if (host != null) host.markDirty();
    }
}
