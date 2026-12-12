package moze_intel.projecte.integration.gt;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import codechicken.nei.api.API;
import codechicken.nei.api.INEIGuiAdapter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>The NEI drag-and-drop handler of role 62's four ghost culture dish slots, and the only class of this mod that mentions
 * NEI at all.</b> NEI dispatches a drag through {@code API.registerNEIGuiHandler}'s handlers
 * ({@code PanelWidget.java:258-275}); this class answers that one callback and forwards it to the panel.
 *
 * <p><b>Why the panel had to become a {@code GuiContainer} for this to exist.</b> NEI only offers its item panel over a
 * {@code GuiContainer} - {@code NEIClientUtils.getGuiContainer()} answers {@code null} for anything else
 * ({@code NEIClientUtils.java:445-449}) and the dispatch reads {@code gui.guiLeft} straight away
 * ({@code PanelWidget.java:249}) - so while the role panel was a plain {@code GuiScreen} no drag could ever reach it. The
 * conversion is what makes this handler reachable; the handler itself decides nothing about slots.</p>
 *
 * <p><b>Never loaded without NEI.</b> This class <em>extends</em> a NEI type, so it must not be resolved on a side that has
 * no NEI - which is why {@link PeNeiGhostDishHook} (no NEI types) owns both the mod check and the only call into here, and
 * why the whole install runs inside one {@code catch (Throwable)}.</p>
 *
 * <p><b>What it does not decide.</b> Which pane is open, which rectangle was hit, whether the dropped stack is a dish and
 * whether the block is a formed structure's: all of that is the panel's
 * ({@code PEGTHatchClient#pe$handleNeiDrop}) and ultimately the block's
 * ({@code MTEHatchProjectEBase#pe$recordCultureDish}). This class translates an NEI event into one question and swallows
 * every failure, so a NEI build that changes its dispatch contract can cost the feature and nothing else.</p>
 */
@SideOnly(Side.CLIENT)
public final class PeNeiGhostDishBridge extends INEIGuiAdapter {

    private PeNeiGhostDishBridge() {}

    /** Registers the one handler; called from {@link PeNeiGhostDishHook#pe$ensure()} on the client. */
    public static void pe$install() {
        API.registerNEIGuiHandler(new PeNeiGhostDishBridge());
    }

    /**
     * One drag. Answers {@code false} for every screen that is not this mod's role panel - which includes every other mod's
     * GUI and the panel's own other panes - so NEI's own behaviour for those is untouched. The dropped stack is only ever
     * <b>read</b> here: the panel copies it into a message and the block stores a copy of size one, so nothing of NEI's
     * phantom stack and nothing of the player's inventory is consumed by a drop.
     */
    @Override
    public boolean handleDragNDrop(GuiContainer gui, int mouseX, int mouseY, ItemStack draggedStack, int button) {
        try {
            // The page of roles 61/62, and nothing else: the role panel is a plain screen without an inventory and without
            // NEI's panel, which is exactly why these slots live on the page now. Answers false for every other window, so
            // NEI's own behaviour elsewhere is untouched.
            if (!(gui instanceof PEGTHatchPatternGui)) return false;
            return ((PEGTHatchPatternGui) gui).pe$handleNeiDrop(draggedStack, mouseX, mouseY);
        } catch (Throwable refused) {
            PEDiagnostics.note("nei ghost dish drop", refused);
            return false;
        }
    }
}
