package moze_intel.projecte.integration.ae2;

import appeng.api.implementations.IUpgradeableHost;
import appeng.container.guisync.GuiSync;
import appeng.container.implementations.ContainerUpgradeable;
import appeng.container.interfaces.IProgressProvider;
import appeng.container.slot.SlotRestrictedInput;
import appeng.helpers.InventoryAction;
import appeng.util.Platform;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.tileentity.TileEntity;
import moze_intel.projecte.utils.PELogger;

/**
 * Container of the three assembler blocks: the five upgrade slots AE2 gives its molecular assembler, plus the queue
 * and progress readouts of this block.
 *
 * <p>It extends {@link ContainerUpgradeable} rather than {@code AEBaseContainer} for the four behaviours that come with
 * AE2's upgradeable containers and that a plain container would have to re-implement: the build permission check (695
 * container/implementations/ContainerUpgradeable.java:213), the network tool box (:100-116), the player inventory
 * binding (:120, :359-381 of AEBaseContainer) and slot routing that asks a slot whether it accepts the stack before
 * writing (695 container/AEBaseContainer.java:453, :464, :502, :558). That last one is what makes the tier gate binding
 * here: a foreign card is not a destination at all, because SlotRestrictedInput asks the inventory first (695
 * container/slot/SlotRestrictedInput.java:96-98 -> TileParallelAssembler.isItemValidForSlot).
 *
 * <p>Two things a MAC has and this block has not are deliberately missing: the 3x3 pattern grid with its pattern slot
 * and its output slot (695 ContainerMAC:73-93), because the pattern never lives in this block -- a crafting CPU pushes
 * it (ICraftingMachine.pushPattern) and the output goes straight to the neighbouring inventory. The sheet's furniture
 * for them is painted over instead of being left as dead frames (AssemblerGui.drawBG).
 *
 * <p>Known deviation, in the open: an upgrade card cannot be shift-clicked in or out. AE2 routes upgrade cards only
 * into its own UpgradeInventory (695 AEBaseContainer.java:546-556) and this block's card slots are its own inventory,
 * for the reason recorded in TileParallelAssembler. A single click takes a card out and puts one in as before; shift
 * click leaves the stack where it is, it is never lost.
 */
public final class AssemblerContainer extends ContainerUpgradeable implements IProgressProvider {
    /** 695 ContainerMAC:64-66: the MAC panel is 197 tall, and the player inventory is bound at height - 82 (:120). */
    private static final int HEIGHT = 197;
    /** The assembly line's panel: HEIGHT plus the 72 px pattern band (see AssemblerGui.drawBG for the slices). */
    private static final int HEIGHT_PATTERN = 269;
    /** Slots in one row of the library: the nine AE2 puts in a row (695 container/implementations/ContainerInterface.java
     *  :101-102), 18 px apart. */
    public static final int ROW = 9;
    /** Rows the library can grow to. 24 * 9 = 216 is the whole array, and there is no 25th row. */
    public static final int ROWS_MAX = 24;
    /**
     * Rows on screen at once. Four is the widest window that still fits a panel of 269 rows, and 269 is the tallest panel
     * that fits a 1080p screen at Minecraft's automatic GUI scale of 4 (1080 / 4 = 270 logical rows); AE2's own
     * terminals stop at 256 for the same reason. More rows than that are reached by paging, not by a taller panel.
     */
    public static final int WINDOW = 4;
    /** Every slot of the library, registered on both sides alike whatever the row count or page is. */
    public static final int SLOTS = ROW * ROWS_MAX;
    /** First column and top row of the window inside the band: x 8/26/.../152, y 100/118/136/154. */
    private static final int PATTERN_X = 8;
    private static final int PATTERN_Y = 100;
    /** Parked coordinate of the slots outside the window, the value {@code InterfaceContainer.HIDDEN} uses for the same
     *  trick; AssemblerGui skips these slots when it renders. Nothing server side reads a slot's coordinates
     *  (minecraft-src net/minecraft/inventory/Slot.java:18-21 keeps them for rendering and hit testing). AE2 has no
     *  "hidden slot" flag to set instead (695 container/slot/SlotRestrictedInput and AppEngSlot have none), so this is
     *  the same mechanism its own interface container pages with (InterfaceContainer:150-159). */
    public static final int HIDDEN = -1000;
    /** Slot id of a page request, carried by 695 helpers/InventoryAction.PICKUP_OR_SET_DOWN with the wanted page in the
     *  id field. InterfaceContainer.SWITCH_FLUID takes -2 for its own request, so this one takes the next value. */
    public static final int REQUEST_PAGE = -3;
    /** The five slots AE2's assembler offers (695 ContainerMAC:146-149, tile/crafting/TileMolecularAssembler.java:98-100). */
    private static final int UPGRADE_SLOTS = 5;
    /** 695 ContainerMAC:33: AE2 counts a recipe in 0..100, the same unit TileParallelAssembler.RECIPE uses. */
    private static final int RECIPE = 100;

    /**
     * Channels 0, 1, 5 and 6 are ContainerUpgradeable's own synced fields (695 :46-56) and 4 is the MAC progress (695
     * ContainerMAC:36), so the three readouts of this block take the next free ones.
     */
    @GuiSync(7) public int queued;
    @GuiSync(8) public int progress;
    /** Cards this tier's slots hold, sampled once per server tick by detectAndSendChanges. Asking the tile for this from
     *  the GUI instead -- what AssemblerGui used to do -- resolved the tile's tier, and that is a world.getBlock on the
     *  placed block (AEBlock.tier), i.e. a chunk lookup per frame plus one more per card slot. Channel 9 is free here:
     *  the parent registers 0, 1, 5 and 6 (695 container/implementations/ContainerUpgradeable.java:46-56) and this
     *  class took 7 and 8; a collision is not fatal but silently drops the later field from the sync map, so the
     *  numbers matter (695 container/AEBaseContainer.java:161-168). */
    @GuiSync(9) public int cards;
    /**
     * Visible rows of the library, 1..24, and the page the window is on. Both are computed on the server and only ever
     * read on the client: the row count comes from the tile's cached count (it changes when a pattern is added or taken
     * out) and the page is clamped here, so the two sides can never disagree about which slots exist. AE2's GuiSync
     * channel delivers them from detectAndSendChanges and only when they differ (695 container/guisync/SyncData.java
     * :74-104), i.e. within one tick of the library changing.
     */
    @GuiSync(10) public int rows = 1;
    @GuiSync(11) public int page;

    private final TileParallelAssembler assembler;
    /**
     * The sample library this container built slots for, or null when the host has none (every tier but the assembly
     * line). Assigned in {@link #setupConfig()}, which the super constructor calls before this class's field
     * initializers run, so it deliberately has no initializer here - one would wipe what setupConfig stored.
     */
    private IInventory patterns;

    public AssemblerContainer(EntityPlayer player, TileParallelAssembler te) {
        super(player.inventory, te);
        this.assembler = te;
    }

    /** The block this container was opened on; never null, AEGuiHandler builds the container from that very tile. */
    public TileParallelAssembler assembler() {
        return this.assembler;
    }

    /**
     * Called from the super constructor (:120 binds the player inventory to height - 82), so it may not read a field of
     * this class. The host is reachable through getTarget(), which AEBaseContainer stores before any of this runs
     * (695 container/AEBaseContainer.java:122-130, :323-334), and the tier is what decides how tall the panel is: the
     * pattern band exists on the assembly line only.
     */
    @Override protected int getHeight() {
        Object target = this.getTarget();
        return target instanceof TileParallelAssembler
                && AEBlock.tier((TileEntity) target).instant ? HEIGHT_PATTERN : HEIGHT;
    }

    /** 695 ContainerMAC:146-149. Only GuiUpgradeable's column height reads this today, but it is the truth: five. */
    @Override public int availableUpgrades() {
        return UPGRADE_SLOTS;
    }

    /**
     * 695 ContainerMAC:69-139 adds its own slots instead of ContainerUpgradeable's four (:159-201), and so does this
     * container. The host is read through getTarget() because the super constructor has already stored it, while the
     * assembler field above is assigned only after the super constructor returns.
     */
    @Override protected void setupConfig() {
        // getTarget answers whatever AEBaseContainer was handed -- the tile, or a part, or a plain object (695
        // container/AEBaseContainer.java:323) -- so it is tested, not cast: on any other host a cast is a
        // ClassCastException in this method, which runs from the super constructor (:118) before this class exists.
        // ContainerUpgradeable's own accessor for the host is package private (695 :310), so getTarget is the only
        // handle a container outside appeng.container.implementations has.
        Object target = this.getTarget();
        if (!(target instanceof IUpgradeableHost host)) {
            PELogger.logDebug("No card slots: %s is not an upgradeable host",
                    target == null ? "a null target" : target.getClass().getName());
            return;
        }
        IInventory upgrades = host.getInventoryByName("upgrades");
        if (upgrades == null) {
            PELogger.logDebug("No card slots: %s has no upgrades inventory", host.getClass().getName());
            return;
        }
        // 695 ContainerMAC:99-138: one column at x 187, 8 px apart per slot. The tier gate lives in the inventory, so
        // a card of another tier (or any non card) is refused here exactly as it is on every other write path. The
        // count is what the host actually has, so a host with fewer than five can never yield a slot past its end.
        for (int i = 0; i < Math.min(UPGRADE_SLOTS, upgrades.getSizeInventory()); i++) {
            this.addSlotToContainer(new SlotRestrictedInput(SlotRestrictedInput.PlacableItemType.UPGRADES, upgrades,
                    i, 187, 8 + i * 18, this.getInventoryPlayer()).setNotDraggable());
        }
        // The tile's 9 slot buffer gets no slot: nothing in this build ever writes it. Its only writers are the NBT
        // load and the tile's own IInventory setter (695 tile/AEBaseInvTile.java:30-38, :78-80), Forge sided access is
        // closed over an empty getAccessibleSlotsBySide (695 :123-131), and whatever a legacy save still holds is
        // dropped with the block (695 tile/AEBaseTile.java:389-399 walks the tile's IInventory). Nine permanently
        // empty slots would only invite clicks that can never do anything.
        if (!(target instanceof TileParallelAssembler tile)) return;
        // The pattern library: the assembly line's alone. All 216 slots are registered straight away and parked off the
        // panel; which of them are on screen is decided by rows/page, and that decision never changes the slot list, so
        // the slotId a click sends points at the same inventory index on the server (InterfaceContainer:27-32 makes the
        // same argument for its page book).
        AETier tier = AEBlock.tier(tile);
        if (!tier.instant) return;
        IInventory library = tile.patternLibrary();
        if (library == null || library.getSizeInventory() < SLOTS) {
            PELogger.logDebug("No pattern slots: library holds %s slots, %s are needed",
                    library == null ? "no" : String.valueOf(library.getSizeInventory()), SLOTS);
            return;
        }
        this.patterns = library;
        for (int i = 0; i < SLOTS; i++) {
            // 695 SlotRestrictedInput:82-98 asks the inventory as well, so the tier gate and the decode check in
            // TileParallelAssembler.isItemValidForSlot are what decide whether a stack may enter.
            SlotRestrictedInput slot = new SlotRestrictedInput(SlotRestrictedInput.PlacableItemType.ENCODED_PATTERN,
                    library, i, HIDDEN, HIDDEN, this.getInventoryPlayer());
            // 695 ContainerInterface:104 gives every pattern slot a stack limit of one.
            slot.setStackLimit(1);
            this.addSlotToContainer(slot);
        }
    }

    /**
     * Places the window - the rows of the current page - on the panel and parks every other slot off it. Only
     * coordinates move, and only the client ever reads them, so the two sides cannot disagree about which slot a click
     * addresses; the row count and the page they are derived from both come from the server through {@link #rows} and
     * {@link #page}.
     */
    public void applyWindow() {
        if (this.patterns == null) return;
        int first = this.page * WINDOW;
        int shown = Math.min(WINDOW, Math.max(0, this.rows - first));
        for (Slot slot : this.inventorySlots) {
            if (slot.inventory != this.patterns) continue;
            int index = slot.getSlotIndex();
            int row = index / ROW;
            int column = index % ROW;
            boolean visible = row >= first && row < first + shown;
            slot.xDisplayPosition = visible ? PATTERN_X + column * 18 : HIDDEN;
            slot.yDisplayPosition = visible ? PATTERN_Y + (row - first) * 18 : HIDDEN;
        }
    }

    /** Last page the current row count has; the GUI and the server clamp to it alike. */
    public int maxPage() {
        return Math.max(0, (Math.max(1, this.rows) - 1) / WINDOW);
    }

    /** True when this host has a pattern library at all; the GUI asks this instead of resolving the tier a second time. */
    public boolean hasPatternLibrary() {
        return this.patterns != null;
    }

    /** The inventory the pattern slots address, for the GUI that has to paint their wells; null without a library. */
    public IInventory patternLibraryView() {
        return this.patterns;
    }

    /**
     * A page request from the client, on the channel AE2 routes to the open container (695
     * core/sync/packets/PacketInventoryAction.java:172 hands everything it has no case for to the container's doAction).
     * The page is not taken from the client as an answer but as a request: it is clamped to what the library actually
     * has, and the client learns the result from {@link #page} on the next sync. InterfaceContainer:186-192 takes its
     * own sentinel the same way.
     */
    @Override public void doAction(EntityPlayerMP player, InventoryAction action, int slot, long id) {
        if (action == InventoryAction.PICKUP_OR_SET_DOWN && slot == REQUEST_PAGE) {
            this.page = Math.max(0, Math.min(this.maxPage(), (int) id));
            return;
        }
        super.doAction(player, action, slot, id);
    }

    /** Fills the readouts before the super class syncs them to the client (695 AEBaseContainer:393-408). */
    @Override public void detectAndSendChanges() {
        if (Platform.isServer() && this.assembler != null) {
            this.queued = this.assembler.queuedJobs();
            this.progress = this.assembler.craftingProgress();
            this.cards = this.assembler.installedCards();
            this.rows = this.assembler.visibleRows();
            // The library can shrink under a page that was fine a tick ago (patterns taken out, or compacted towards the
            // front), so the page is pulled back here and the client simply follows the synced value.
            if (this.page > this.maxPage()) this.page = this.maxPage();
        }
        super.detectAndSendChanges();
    }

    @Override public int getCurrentProgress() {
        return this.progress;
    }

    @Override public int getMaxProgress() {
        return RECIPE;
    }
}
