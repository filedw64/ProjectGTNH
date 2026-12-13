package moze_intel.projecte.integration.gt;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import codechicken.nei.api.API;
import codechicken.nei.api.INEIGuiAdapter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Optional client integration for ghost culture dishes and stocking input declarations. */
@SideOnly(Side.CLIENT)
public final class PeNeiGhostDishBridge extends INEIGuiAdapter {

    private PeNeiGhostDishBridge() {}

    /** Registers the one handler; called from {@link PeNeiGhostDishHook#pe$ensure()} on the client. */
    public static void pe$install() {
        API.registerNEIGuiHandler(new PeNeiGhostDishBridge());
    }

    @Override
    public boolean handleDragNDrop(GuiContainer gui, int mouseX, int mouseY, ItemStack draggedStack, int button) {
        try {
            if (!(gui instanceof PEGTHatchPatternGui)) return false;
            return ((PEGTHatchPatternGui) gui).pe$handleNeiDrop(draggedStack, mouseX, mouseY);
        } catch (Throwable refused) {
            PEDiagnostics.note("NEI hatch marker drop", refused);
            return false;
        }
    }
}
