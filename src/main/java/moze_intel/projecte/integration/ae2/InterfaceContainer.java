package moze_intel.projecte.integration.ae2;

import appeng.container.guisync.GuiSync;
import appeng.container.implementations.ContainerInterface;
import appeng.container.slot.OptionalSlotRestrictedInput;
import appeng.container.slot.SlotNormal;
import appeng.container.slot.SlotRestrictedInput;
import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import appeng.helpers.InventoryAction;
import moze_intel.projecte.PECore;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * AE2's own ME interface container (695 appeng/container/implementations/ContainerInterface.java) with its pattern
 * grid turned into a tier sized page book.
 *
 * <p>Everything else AE2's interface GUI drives is inherited unchanged: the four pattern rows
 * (695 ContainerInterface:93-105), the config and storage rows (:108-114), the four upgrade slots
 * (695 ContainerUpgradeable:159-201) and the {@code @GuiSync} settings block (:47-84) that the buttons added in
 * {@link InterfaceGui} read back.
 *
 * <p>Paging needs no packet and no server side page state. A slot's inventory index is fixed for its whole life
 * (Slot.slotIndex), and only the on screen position is page dependent, so the slotId the client sends after a page
 * switch resolves to the same inventory index on the server: minecraft-src GuiContainer:330-343 finds the clicked
 * slot by position and Container:38-40 keeps both sides' slot lists in construction order.
 */
public final class InterfaceContainer extends ContainerInterface {

    /** One page is the 9x4 grid AE2 draws for its own interface (695 ContainerInterface:93-105). */
    public static final int PAGE_SIZE = 36;
    /** Rows per page: 695 DualityInterface:115 NUMBER_OF_PATTERN_SLOTS is 9, and ContainerInterface:93 adds four rows. */
    private static final int ROWS = 4;
    /** Parked coordinate of the pages that are not shown; {@link InterfaceGui} skips these slots again. */
    public static final int HIDDEN = -1000;
    /** One return page is 695 DualityInterface:113 NUMBER_OF_STORAGE_SLOTS, the whole array :128 allocates. */
    public static final int RETURN_PAGE_SIZE = AETier.RETURN_SLOTS_PER_PAGE;
    /** 695 ContainerInterface:113 lays the single storage row out at {@code 15 + 18}; every page reuses that row. */
    private static final int RETURN_Y = 15 + 18;
    /**
     * Not a slot: the slot index carried by the GUI switch between the two halves of a dual interface. Negative values
     * are unreachable through 695 AEBaseContainer:655-656, which drops anything outside {@code 0..inventorySlots.size()},
     * so they cannot be confused with a real slot click. {@code -1} is left alone for the same reason AE2 leaves it
     * alone: it is the "no slot" click the client already sends for clicks outside the panel.
     */
    public static final int SWITCH_FLUID = -2;
    /** The same sentinel, sent by the fluid half to come back to this one. */
    public static final int SWITCH_ITEM = -3;
    /**
     * Not a slot either: the slot index that carries a push face pick from {@link InterfaceGui} to this container, with
     * the picked ForgeDirection ordinal in the packet's id field. -4 keeps it clear of the two switch sentinels and,
     * like them, it is unreachable through 695 AEBaseContainer:655-656 as a real slot click.
     */
    public static final int FACE_TARGET = -4;

    /**
     * The push face as the part stores it: a ForgeDirection ordinal, or {@link PePushFace#DEFAULT} while unset.
     *
     * <p>Channel 2 is free in this hierarchy: 695 ContainerUpgradeable declares 0, 1, 5 and 6 and 695
     * ContainerInterface 3, 4, 7..10 and 12..18. A public field with {@code @GuiSync} is all AE2 needs - 695
     * AEBaseContainer:148-172 scans {@code getClass().getFields()} and 695 SyncData:53-91 sends it on the vanilla
     * window property channel (id as a byte, value as a short, which is why the channels stay small).</p>
     */
    @GuiSync(2) public int peFaceTarget = PePushFace.DEFAULT;

    /**
     * The face opposite the one this part is mounted on, i.e. what an unset save resolves to; -1 for every host that is
     * not {@link PEPartPagedInterface}, so the GUI's push face picker exists for the part form only.
     */
    @GuiSync(11) public int peMountFace = -1;

    /** Clamped page count, never more than the pattern inventory can back. Always at least one page. */
    public final int pages;
    /** Return pages of the tier, clamped the same way; 1 for the unlimited tier, whose 9 slots are a buffer. */
    public final int returnPages;
    /** True when the return area is the network itself and the 9 slots only keep what it refuses. */
    public final boolean returnUnlimited;
    private final IInventory patterns;
    private final IInventory storage;
    /** The host this container was opened on; the push face is part state, so the part is kept as well. */
    private final IInterfaceHost host;
    /** The tile this container was opened on; also what the switch between the two halves reopens. */
    final TileEntity hostTile;
    /**
     * True when the host carries AE2FC's fluid half, i.e. it is an ae2fc dual host (ae2fc TileFluidInterface:42-58
     * adds a DualityFluidInterface with six tanks and six fluid config slots next to AE2's DualityInterface). The part
     * form never is, so the switch and {@link InterfaceFluidGui} stay block only.
     */
    final boolean fluidHalf;

    public InterfaceContainer(EntityPlayer player, IInterfaceHost host, int pages) {
        super(player.inventory, host);
        this.patterns = host.getPatterns();
        this.host = host;
        this.hostTile = host.getTileEntity();
        // What InterfaceGui reads back: the stored pick, and the face an unset pick would fall back to.
        this.peFaceTarget = host instanceof PEPartPagedInterface
                ? ((PEPartPagedInterface) host).pe$pushFaceOrdinal()
                : PePushFace.DEFAULT;
        this.peMountFace = mountFace(host);
        // AEIntegration.fluids() is the loader check, and it is checked first so that FluidBridge is the only place
        // whose bodies mention AE2FC types and only while AE2FC is there to resolve them.
        this.fluidHalf = this.hostTile != null && AEIntegration.fluids() && FluidBridge.isFluidHost(this.hostTile);
        // Capacity clamp, same convention as PagedContainer.clampPages: a slot the real inventory cannot back is
        // never built, because the pattern inventory indexes its array unchecked (695 AppEngInternalInventory:71-73
        // and :109-111). Page 0 is the four rows the super constructor already added.
        this.pages = Math.max(1, Math.min(pages, Math.max(1, this.patterns.getSizeInventory() / PAGE_SIZE)));
        // The return array this tier got from InterfaceMixin (695 DualityInterface:933). It is paged here because
        // 695 ContainerInterface:112-114 only ever lays out one row of NUMBER_OF_STORAGE_SLOTS, and page 0 of that row
        // is already in the slot list the super constructor built.
        this.storage = host.getInterfaceDuality().getStorage();
        final AETier tier = tierOf(host);
        this.returnUnlimited = tier != null && tier.returnUnlimited();
        final int requested = tier == null || tier.returnUnlimited() ? 1 : tier.returnPages;
        this.returnPages = Math.max(1,
                Math.min(requested, Math.max(1, this.storage.getSizeInventory() / RETURN_PAGE_SIZE)));
        for (int page = 1; page < this.returnPages; page++) {
            for (int base = 0; base < RETURN_PAGE_SIZE; base++) {
                addSlotToContainer(new SlotNormal(this.storage, page * RETURN_PAGE_SIZE + base, gridX(base), RETURN_Y));
            }
        }
        for (int page = 1; page < this.pages; page++) {
            for (int base = 0; base < PAGE_SIZE; base++) {
                PagedPatternSlot slot = new PagedPatternSlot(
                        this.patterns,
                        page * PAGE_SIZE + base,
                        gridX(base),
                        gridY(base),
                        player.inventory);
                // 695 ContainerInterface:104 gives every pattern slot a stack limit of one.
                slot.setStackLimit(1);
                addSlotToContainer(slot);
            }
        }
    }

    /** 695 ContainerInterface:101-102 places base slot i at these coordinates; the extra pages reuse that grid. */
    private static int gridX(int base) {
        return 8 + (base % 9) * 18;
    }

    /** 695 ContainerInterface:102 draws row 0 at y=108 and stacks the rows upwards. */
    private static int gridY(int base) {
        return 108 - (base / 9) * 18;
    }

    /**
     * 695 ContainerInterface:303-307 keeps rows 1..3 shut unless PATTERN_CAPACITY cards are installed. The tier, not an
     * upgrade card, owns the pattern storage here, so every row the real inventory backs stays open. Group 0 is shared
     * with the nine config slots (695 ContainerInterface:109), so it must stay enabled even for a short inventory.
     */
    @Override
    public boolean isSlotEnabled(int idx) {
        if (idx < 0 || idx >= ROWS) return false;
        return idx == 0 || this.patterns.getSizeInventory() >= (idx + 1) * DualityInterface.NUMBER_OF_PATTERN_SLOTS;
    }

    /**
     * 695 AEBaseContainer:639-648 only reaches the tile when the container target is an IInventory, so the part form is
     * left with the BUILD permission check alone. This integration asks for the host block as well (the rule
     * PagedContainer.stillValid applied to the part and drive forms before this GUI), for both hosts alike.
     */
    @Override
    public boolean canInteractWith(EntityPlayer player) {
        if (!super.canInteractWith(player)) return false;
        TileEntity tile = this.getOpenContext() == null ? null : this.getOpenContext().getTile();
        if (tile == null || tile.isInvalid() || tile.getWorldObj() == null) return false;
        return player.getDistanceSq(tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5) <= 64;
    }

    /**
     * Puts page {@code page} of the pattern storage onto the visible grid and parks every other page off screen. Only
     * slot coordinates move, which no server side check reads (minecraft-src Slot:18-21 keeps them for rendering and
     * hit testing alone).
     */
    public void showPage(int page) {
        int shown = Math.max(0, Math.min(this.pages - 1, page));
        for (Slot slot : this.inventorySlots) {
            if (!(slot instanceof OptionalSlotRestrictedInput) && !(slot instanceof PagedPatternSlot)) continue;
            int base = slot.getSlotIndex() % PAGE_SIZE;
            boolean visible = slot.getSlotIndex() / PAGE_SIZE == shown;
            slot.xDisplayPosition = visible ? gridX(base) : HIDDEN;
            slot.yDisplayPosition = visible ? gridY(base) : HIDDEN;
        }
    }

    /**
     * Puts page {@code page} of the return area onto the visible row and parks every other page off screen. Same
     * mechanism as {@link #showPage(int)} and for the same reason: only coordinates move, the slot index of every slot
     * stays what it was, so the slotId the client sends still resolves to the same inventory index on the server. The
     * two pagers never touch each other - return slots are told apart by the inventory they address, and the pattern
     * grid 695 ContainerInterface:93-105 draws sits on rows 54..108 while this one is the single row at 33.
     */
    public void showReturnPage(int page) {
        int shown = Math.max(0, Math.min(this.returnPages - 1, page));
        for (Slot slot : this.inventorySlots) {
            if (slot.inventory != this.storage) continue;
            int base = slot.getSlotIndex() % RETURN_PAGE_SIZE;
            boolean visible = slot.getSlotIndex() / RETURN_PAGE_SIZE == shown;
            slot.xDisplayPosition = visible ? gridX(base) : HIDDEN;
            slot.yDisplayPosition = visible ? RETURN_Y : HIDDEN;
        }
    }

    /**
     * The item half's answer to the switch tab of {@link InterfaceGui}, which sends 695 PacketInventoryAction for
     * {@link #SWITCH_FLUID}; that packet is delivered to whichever container is open (695 PacketInventoryAction:172),
     * so it arrives here. The push face picker of the part form rides the same packet on {@link #FACE_TARGET}, with the
     * picked face ordinal in the id. Anything else is the parent's business, the fake slot writes of 695
     * AEBaseContainer:670-727 included.
     */
    @Override
    public void doAction(EntityPlayerMP player, InventoryAction action, int slot, long id) {
        if (action == InventoryAction.PICKUP_OR_SET_DOWN && slot == FACE_TARGET) {
            // The id is a long, the face an int: anything that does not narrow back to itself is not a face either.
            final int face = id == (long) (int) id ? (int) id : PePushFace.DEFAULT;
            // A host without a part (the block form) and a value that is not one of the six change nothing at all.
            if (PePushFace.valid(face) && this.host instanceof PEPartPagedInterface) {
                final PEPartPagedInterface part = (PEPartPagedInterface) this.host;
                part.pe$setPushFace(ForgeDirection.getOrientation(face));
                this.peFaceTarget = part.pe$pushFaceOrdinal();
            }
            return;
        }
        if (action == InventoryAction.PICKUP_OR_SET_DOWN && slot == SWITCH_FLUID && this.fluidHalf) {
            openHalf(player, this.hostTile, AEGuiHandler.BLOCK_INTERFACE_FLUID);
            return;
        }
        super.doAction(player, action, slot, id);
    }

    /**
     * Reopens one half of this very tile, the same way a right click on the block does (AEBlock:275). Only the tile and
     * the GUI id are needed, which is why neither half keeps its own copy of the open context to read them back: the
     * getters of 695 ContainerOpenContext:33-78 are private apart from the tile.
     */
    static void openHalf(EntityPlayerMP player, TileEntity tile, int guiId) {
        if (player == null || tile == null || tile.getWorldObj() == null) return;
        player.openGui(PECore.instance, guiId, tile.getWorldObj(), tile.xCoord, tile.yCoord, tile.zCoord);
    }

    /**
     * The face the push falls back to: the opposite of the face this part hangs on, which is what 695
     * DualityInterface:1106 already passes for a save that never picked one. -1 for the block form and for a part whose
     * mount side is not placed yet, and that is exactly the value {@link InterfaceGui} tests to decide whether the push
     * face picker exists at all.
     */
    private static int mountFace(IInterfaceHost host) {
        if (!(host instanceof PEPartPagedInterface)) return -1;
        final ForgeDirection mount = ((PEPartPagedInterface) host).getSide();
        if (mount == null || mount == ForgeDirection.UNKNOWN) return -1;
        return mount.getOpposite().ordinal();
    }

    /**
     * Tier of this host, or null when it is not one of ours. Mirrors InterfaceMixin.pe$pagesTarget, which is what
     * decides how large the arrays behind these slots actually are.
     */
    private static AETier tierOf(IInterfaceHost host) {
        if (host == null) return null;
        if (host instanceof PEPartPagedInterface) return ((PEPartPagedInterface) host).pe$tier();
        TileEntity tile = host.getTileEntity();
        if (tile == null) return null;
        if (!(tile instanceof TilePagedInterface)
                && !tile.getClass().getName().startsWith("moze_intel.projecte.integration.ae2.FluidBridge$")) return null;
        return AEBlock.tier(tile);
    }

    /**
     * A pattern slot above page 0. The absolute inventory index goes into Slot's own slotIndex field, so nothing has to
     * be remapped and AE2's unchecked inventory access stays inside the array (695 AppEngInternalInventory:71-73,
     * :109-111). It is deliberately not an {@link OptionalSlotRestrictedInput}: ContainerInterface:159-174 drops the
     * contents of every disabled slot of that type, and a page that is merely not shown must not lose its patterns.
     */
    private static final class PagedPatternSlot extends SlotRestrictedInput {

        PagedPatternSlot(IInventory patterns, int index, int x, int y, InventoryPlayer player) {
            super(PlacableItemType.ENCODED_PATTERN, patterns, index, x, y, player);
        }

        /** AppEngSlot:65-91 and SlotRestrictedInput:82-98 index the inventory unchecked, so the bounds live here. */
        @Override
        public boolean isEnabled() {
            return this.inventory.getSizeInventory() > this.getSlotIndex();
        }
    }
}
