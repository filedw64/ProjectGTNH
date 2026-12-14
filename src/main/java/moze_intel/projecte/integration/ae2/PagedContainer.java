package moze_intel.projecte.integration.ae2;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

public final class PagedContainer extends Container {
    /** Grid width of the page form this container used to be: one page is ten slots, laid out nine wide. */
    private static final int PAGE_COLUMNS = 9;
    /** Grid width of the flat drive: ten slots per row, one row per ten slots (30 -> 3, 50 -> 5, 100 -> 10). */
    public static final int DRIVE_COLUMNS = 10;
    /** Slot pitch, and the top left corner of the first grid slot; both layouts share them. */
    private static final int PITCH = 18, GRID_X = 8, GRID_Y = 26;
    /** Player inventory offsets of the page form, i.e. the fixed 176x198 panel the drive GUI always had. */
    private static final int PAGE_INV_TOP = 114, HOTBAR_GAP = 58, BOTTOM_PAD = 24, FLAT_GRID_GAP = 12;

    /**
     * Minimal host contract: a block tile and an AE2 part both own a grid node, a lifetime and a save hook, but a part
     * is not a TileEntity, so the container never touches one directly.
     */
    public interface PagedHost {
        IGridNode node();
        boolean stillValid(EntityPlayer player);
        void markDirty();
    }

    /** Null when the host is a part; kept because the block forms read it for slot validation. */
    public final TileEntity tile;
    public final int pages, pageSize;
    /** Grid width of this layout: the 9 columns of the page form, or {@link #DRIVE_COLUMNS} for the flat drive. */
    public final int columns;
    /** True for the flat drive layout: one page that shows every slot of the tier at once, and no page controls. */
    public final boolean flat;
    /** Panel size this layout needs; {@link PagedGui} draws exactly this instead of its fixed texture. */
    public final int guiWidth, guiHeight;
    public int page;
    private final IInventory inventory;
    private final PagedHost host;
    /** First row of the player inventory; the flat layout derives it from the grid instead of using 114. */
    private final int invTop;

    public PagedContainer(EntityPlayer player, TileEntity tile, IInventory inventory, int pageSize, int pages) {
        this(player, tile, tileHost(tile), inventory, pageSize, pages, false);
    }

    public PagedContainer(EntityPlayer player, PagedHost host, IInventory inventory, int pageSize, int pages) {
        this(player, null, host, inventory, pageSize, pages, false);
    }

    /**
     * Flat drive layout: one page {@link #DRIVE_COLUMNS} slots wide, so all three tiers (30 / 50 / 100 slots) are on
     * screen at once and the page controls are gone. Slot numbers do not move: slot {@code i} addresses inventory
     * index {@code i}, which is exactly what page {@code i / 10}, local slot {@code i % 10} addressed before.
     */
    public static PagedContainer flat(EntityPlayer player, TileEntity tile, IInventory inventory, int slots) {
        // Same capacity convention as clampPages: never build a slot the real inventory cannot back, and keep whole
        // rows so the grid stays rectangular. TilePagedDrive.cells is always 100 wide (TilePagedDrive:32) while the
        // tier decides how many of those 100 the drive exposes (TilePagedDrive:44).
        int backed = inventory == null ? 0 : inventory.getSizeInventory() / DRIVE_COLUMNS * DRIVE_COLUMNS;
        int clamped = Math.max(DRIVE_COLUMNS, Math.min(slots, backed));
        return new PagedContainer(player, tile, tileHost(tile), inventory, clamped, 1, true);
    }

    private PagedContainer(EntityPlayer player, TileEntity tile, PagedHost host, IInventory inventory, int pageSize,
            int pages, boolean flat) {
        this.tile = tile; this.host = host; this.inventory = inventory; this.pageSize = pageSize <= 0 ? 1 : pageSize;
        this.flat = flat;
        this.columns = flat ? DRIVE_COLUMNS : PAGE_COLUMNS;
        // The page count is the second place that can disagree with the real inventory, so it is clamped here too:
        // AE2's AppEngInternalInventory indexes its backing array unchecked (rv3-beta-695 AppEngInternalInventory:71-73
        // and :109-111), and Container.detectAndSendChanges reads every slot on the first tick (MC Container:85-89).
        this.pages = flat ? 1 : Math.max(1, Math.min(pages, Math.max(0, usablePages())));
        // Both layouts are (columns x rows) grids of 18px cells; only the flat one lets its panel follow the grid
        // instead of the fixed 176x198 page panel, which is what makes a 100 slot drive fit one screen.
        int rows = Math.max(1, (this.pageSize + this.columns - 1) / this.columns);
        int gridBottom = GRID_Y + (rows - 1) * PITCH + 16;
        this.invTop = flat ? gridBottom + FLAT_GRID_GAP : PAGE_INV_TOP;
        this.guiWidth = flat ? GRID_X + (this.columns - 1) * PITCH + 16 + GRID_X : 176;
        this.guiHeight = flat ? this.invTop + HOTBAR_GAP + BOTTOM_PAD : 198;
        for (int i = 0; i < this.pageSize; i++) {
            final int local = i;
            addSlotToContainer(new Slot(inventory, i, GRID_X + (i % columns) * PITCH, GRID_Y + (i / columns) * PITCH) {
                @Override public int getSlotIndex() { return local + page * PagedContainer.this.pageSize; }
                @Override public ItemStack getStack() { int index = getSlotIndex(); return inRange(index) ? inventory.getStackInSlot(index) : null; }
                @Override public void putStack(ItemStack stack) {
                    int index = getSlotIndex();
                    if (!inRange(index)) return;
                    inventory.setInventorySlotContents(index, stack);
                    onSlotChanged();
                }
                @Override public ItemStack decrStackSize(int amount) { int index = getSlotIndex(); return inRange(index) ? inventory.decrStackSize(index, amount) : null; }
                @Override public boolean isItemValid(ItemStack stack) {
                    int index = getSlotIndex();
                    if (!inRange(index)) return false;
                    return tile instanceof TilePagedDrive ? ((TilePagedDrive) tile).isItemValidForSlot(index, stack)
                            : stack != null && stack.getItem() instanceof appeng.api.implementations.ICraftingPatternItem;
                }
            });
        }
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++)
            addSlotToContainer(new Slot(player.inventory, 9 + row * 9 + col, 8 + col * 18, invTop + row * 18));
        for (int col = 0; col < 9; col++) addSlotToContainer(new Slot(player.inventory, col, 8 + col * 18, invTop + HOTBAR_GAP));
    }

    /**
     * Capacity convention shared with AEGuiHandler and InterfaceMixin: pages of {@code pageSize} slots the real
     * inventory can actually back. AE2's AppEngInternalInventory never range-checks (695 AppEngInternalInventory:71-73,
     * :109-111), so every slot index this container produces has to be validated against this number.
     */
    public int usablePages() { return inventory == null ? 0 : inventory.getSizeInventory() / pageSize; }

    /** Null safe page clamp for callers that build a container: 0 means "the inventory cannot back one full page". */
    public static int clampPages(IInventory inventory, int pageSize, int requested) {
        if (inventory == null || pageSize <= 0) return 0;
        return Math.max(0, Math.min(requested, inventory.getSizeInventory() / pageSize));
    }

    /** Single guard for every inventory access; getSlotIndex() alone is not a valid index. */
    private boolean inRange(int index) { return index >= 0 && index < inventory.getSizeInventory(); }

    public void changePage(int delta) {
        page = Math.max(0, Math.min(Math.min(pages, usablePages()) - 1, page + delta));
        if (page < 0) page = 0;
        if (host != null) host.markDirty();
        detectAndSendChanges();
    }
    @Override public void detectAndSendChanges() {
        for (Object value : crafters) ((net.minecraft.inventory.ICrafting) value).sendProgressBarUpdate(this, 0, page);
        super.detectAndSendChanges();
    }
    @Override public void updateProgressBar(int id, int value) {
        if (id == 0) page = Math.max(0, Math.min(Math.max(1, Math.min(pages, usablePages())) - 1, value));
    }
    @Override public boolean canInteractWith(EntityPlayer player) {
        return host != null && host.stillValid(player);
    }

    /** Shared BUILD right check; a grid without a security cache is treated as open, like AE2's own default. */
    static boolean hasBuildPermission(IGridNode node, EntityPlayer player) {
        if (node == null) return false;
        IGrid grid = node.getGrid();
        if (grid == null) return false;
        ISecurityGrid security = (ISecurityGrid) grid.getCache(ISecurityGrid.class);
        return security == null || security.hasPermission(player, SecurityPermissions.BUILD);
    }

    /** Adapter that keeps the original tile semantics for TilePagedDrive and the block form of the interface. */
    private static PagedHost tileHost(final TileEntity tile) {
        return new PagedHost() {
            @Override public IGridNode node() {
                return tile instanceof IGridHost ? ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN) : null;
            }

            @Override public boolean stillValid(EntityPlayer player) {
                if (player.worldObj != tile.getWorldObj() || tile.isInvalid() || tile.getWorldObj() == null
                        || !tile.getWorldObj().blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
                        || tile.getWorldObj().getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile
                        || player.getDistanceSq(tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5) > 64) return false;
                return player.worldObj.isRemote || hasBuildPermission(node(), player);
            }

            @Override public void markDirty() { tile.markDirty(); }
        };
    }

    @Override public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        return canInteractWith(player) ? super.slotClick(slot, button, mode, player) : null;
    }
    @Override public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (!canInteractWith(player) || index < 0 || index >= inventorySlots.size()) return null;
        Slot slot = (Slot) inventorySlots.get(index);
        if (!slot.getHasStack() || !slot.canTakeStack(player)) return null;
        ItemStack stack = slot.getStack(), original = stack.copy();
        if (index < pageSize) {
            if (!mergeItemStack(stack, pageSize, inventorySlots.size(), true)) return null;
        } else {
            // Vanilla mergeItemStack does not validate occupied destination slots.
            for (int i = 0; i < pageSize && stack.stackSize > 0; i++) {
                Slot target = (Slot) inventorySlots.get(i);
                if (target.isItemValid(stack)) mergeItemStack(stack, i, i + 1, false);
            }
            if (stack.stackSize == original.stackSize) return null;
        }
        if (stack.stackSize == 0) slot.putStack(null); else slot.onSlotChanged();
        slot.onPickupFromSlot(player, stack);
        return original;
    }
}
