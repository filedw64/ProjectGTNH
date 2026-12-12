package moze_intel.projecte.integration.ae2;

import com.glodblock.github.client.gui.GuiFluidInterface;
import com.glodblock.github.inventory.IDualHost;

import appeng.client.gui.widgets.GuiTabButton;
import appeng.core.AELog;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.PacketInventoryAction;
import appeng.helpers.InventoryAction;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.entity.player.InventoryPlayer;

/**
 * Client screen of the AE2FC fluid half: ae2fc's GuiFluidInterface (ae2fc-1.4.120 client/gui/GuiFluidInterface.java)
 * as it is, i.e. the panel titled {@code NameConst.GUI_FLUID_INTERFACE} (:82), the six tanks with their per face
 * labels and their amounts (:86-103) and its own background texture (:35, :110-113). Extending it instead of copying
 * its widgets is what keeps the fluid sync working: ae2fc's container broadcasts tank contents through
 * SPacketFluidUpdate, and that packet is dispatched by {@code instanceof GuiFluidInterface}
 * (network/SPacketFluidUpdate.java:97-100).
 *
 * <p>The single behaviour changed is the switch tab (:71-77, the top right button with tooltip
 * {@code ae2fc.tooltip.switch_fluid_interface}): instead of letting AE2FC open its nine slot interface screen
 * (:116-121), the click asks our own container for the tier aware half - see {@link InterfaceFluidContainer}.
 */
@SideOnly(Side.CLIENT)
public final class InterfaceFluidGui extends GuiFluidInterface {

    /** The tab button GuiFluidInterface:71-77 builds; retagged here so it can be told apart from any future one. */
    private GuiButton switcher;

    public InterfaceFluidGui(InventoryPlayer player, IDualHost host) {
        super(player, host);
    }

    @Override
    public void initGui() {
        super.initGui();
        this.switcher = null;
        for (Object entry : this.buttonList) {
            if (entry instanceof GuiTabButton) this.switcher = (GuiButton) entry;
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button != null && button == this.switcher) {
            try {
                NetworkHandler.instance.sendToServer(new PacketInventoryAction(
                        InventoryAction.PICKUP_OR_SET_DOWN,
                        InterfaceContainer.SWITCH_ITEM,
                        0L));
            } catch (Throwable e) {
                AELog.debug(e);
            }
            return;
        }
        super.actionPerformed(button);
    }
}
