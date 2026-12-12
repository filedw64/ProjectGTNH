package moze_intel.projecte.integration.gt;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import codechicken.nei.ItemPanels;
import codechicken.nei.api.API;
import codechicken.nei.api.INEIGuiAdapter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>The NEI drag-and-drop handler of the target filter page's 3x3 ghost cells, and the second class of this mod that
 * mentions NEI at all (the first is {@link PeNeiGhostDishBridge}, which serves role 62's dish slots).</b> NEI dispatches a
 * drag through {@code API.registerNEIGuiHandler}'s handlers; this class answers that one callback and forwards it to the
 * page. It is a separate registration rather than a second branch inside the dish bridge so that neither feature can
 * disable the other: two handlers, each answering its own screen.
 *
 * <p><b>Why the page needed a handler at all.</b> NEI's drag out of the item panel does <b>not</b> put the stack on the
 * player's cursor - {@code EntityPlayer.inventory.getItemStack()} stays {@code null} for that whole gesture - so the
 * container's own click path ({@code PEGTHatchWirelessFilterContainer#pe$applyCell}) reads "no cursor" and
 * <em>clears</em> the cell it was dropped on. The drop has to arrive as an event instead, which is this class.</p>
 *
 * <p><b>Never loaded without NEI.</b> This class <em>extends</em> a NEI type, so it must not be resolved on a side that has
 * no NEI - which is why {@link PeNeiFilterDropHook} (no NEI types) owns both the mod check and the only call into here, and
 * why the whole install runs inside one {@code catch (Throwable)}.</p>
 *
 * <p><b>What it does not decide.</b> Which cell was hit, whether the drag is on the item or the fluid page, and what a
 * written cell means are the page's ({@code PEGTHatchWirelessFilterGui#pe$handleNeiDrop}) and ultimately the block's
 * ({@link PeWirelessFilter}). This class translates an NEI event into one question and swallows every failure, so a NEI
 * build that changes its dispatch contract can cost the feature and nothing else.</p>
 */
@SideOnly(Side.CLIENT)
public final class PeNeiFilterDropBridge extends INEIGuiAdapter {

    private PeNeiFilterDropBridge() {}

    /** Registers the one handler; called from {@link PeNeiFilterDropHook#pe$ensure()} on the client. */
    public static void pe$install() {
        API.registerNEIGuiHandler(new PeNeiFilterDropBridge());
    }

    /**
     * <b>Is a NEI panel drag in flight?</b> NEI keeps the stack being dragged on the <em>panel</em>, not on the player's
     * cursor, and only two panels can start one: the item panel and the bookmark panel. {@code PanelWidget.draggedStack}
     * ({@code NotEnoughItems-2.8.44-GTNH-sources/codechicken/nei/PanelWidget.java:23}, declared {@code public}) is
     * {@code null} until a drag begins and again once it is dropped, so "either one is non-null" is exactly "NEI is
     * waiting for a drop". {@code ItemPanels} exposes both as {@code public static final}
     * ({@code ItemPanels.java:5-6}), and both classes extend {@code PanelWidget}, so the same field is read twice.
     *
     * <p><b>Why not {@code NEIClientUtils.getHeldItem()}.</b> That is the <em>other</em> half of NEI's
     * {@code PanelWidget.handleClickExt} ({@code PanelWidget.java:226-228}): it fires when the player's own cursor holds a
     * stack, which is the case the filter page already handles by sending its own op. Only the two panel fields mean
     * "the page must stay out of the way and let NEI dispatch".</p>
     *
     * <p>Answers {@code false} on any failure: an unreadable drag state must not turn a plain click into a drop.</p>
     */
    static boolean pe$dragActive() {
        try {
            return ItemPanels.itemPanel.draggedStack != null || ItemPanels.bookmarkPanel.draggedStack != null;
        } catch (Throwable refused) {
            return false;
        }
    }

    /**
     * One drag. Answers {@code false} for every screen that is not the filter page - which includes every other mod's GUI,
     * this mod's own role pages and the filter page's own inventory cells - so NEI's own behaviour for those is untouched.
     * The dropped stack is only ever <b>read</b> here: the page copies it into a message and the block stores a copy of
     * size one, so nothing of NEI's phantom stack and nothing of the player's inventory is consumed by a drop.
     */
    @Override
    public boolean handleDragNDrop(GuiContainer gui, int mouseX, int mouseY, ItemStack draggedStack, int button) {
        try {
            if (!(gui instanceof PEGTHatchWirelessFilterGui)) return false;
            return ((PEGTHatchWirelessFilterGui) gui).pe$handleNeiDrop(draggedStack, mouseX, mouseY);
        } catch (Throwable refused) {
            PEDiagnostics.note("nei filter drop", refused);
            return false;
        }
    }
}
