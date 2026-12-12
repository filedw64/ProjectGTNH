package moze_intel.projecte.integration.ae2;

import com.glodblock.github.client.gui.container.ContainerFluidInterface;
import com.glodblock.github.inventory.IDualHost;

import appeng.helpers.InventoryAction;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.tileentity.TileEntity;

/**
 * Server side container of the AE2FC fluid half of a dual ME interface: ae2fc's own ContainerFluidInterface
 * (ae2fc-1.4.120 client/gui/container/ContainerFluidInterface.java:22-37) taken unchanged. Everything the fluid half
 * needs is in that parent - the six fake fluid config slots the interface is configured through (:29-35) and the per
 * tick fluid sync (:48-63) - and {@link InterfaceFluidGui} extends the matching screen, so that sync still finds its
 * target (ae2fc network/SPacketFluidUpdate.java:97-100 dispatches by {@code instanceof GuiFluidInterface}).
 *
 * <p>The only addition is the way back to the item half. ae2fc's own screen sends its switch packet
 * (GuiFluidInterface.java:116-121 -> inventory/InventoryHandler.java:21-23), which opens AE2FC's plain
 * ContainerDualInterface/GuiDualInterface (inventory/gui/GuiType.java:165-176) and therefore a nine slot pattern view
 * that knows nothing about the tier sized pattern book {@link InterfaceContainer} pages. This container answers the
 * same button with the tier aware screen instead, over the packet AE2 already delivers to whichever container is
 * open (695 PacketInventoryAction:172 -> AEBaseContainer:655-656).
 *
 * <p>Only reachable while AE2FC is loaded: it is built from {@link FluidBridge}, the single place where this
 * integration touches AE2FC types, and {@link AEGuiHandler} guards that call with {@code AEIntegration.fluids()}.
 */
public final class InterfaceFluidContainer extends ContainerFluidInterface {

    public InterfaceFluidContainer(InventoryPlayer player, IDualHost host) {
        super(player, host);
    }

    /**
     * 695 AEBaseContainer:655-656 ignores every slot index outside {@code 0..inventorySlots.size()}, so a negative one
     * cannot collide with a real slot and is free to mean "this is a GUI switch, not a slot click". Every other action
     * keeps the parent behaviour, the fake slot writes of 695 AEBaseContainer:670-727 included.
     */
    @Override
    public void doAction(EntityPlayerMP player, InventoryAction action, int slot, long id) {
        if (action == InventoryAction.PICKUP_OR_SET_DOWN && slot == InterfaceContainer.SWITCH_ITEM) {
            Object host = this.getTile();
            InterfaceContainer.openHalf(player, host instanceof TileEntity ? (TileEntity) host : null,
                    AEGuiHandler.BLOCK);
            return;
        }
        super.doAction(player, action, slot, id);
    }
}
