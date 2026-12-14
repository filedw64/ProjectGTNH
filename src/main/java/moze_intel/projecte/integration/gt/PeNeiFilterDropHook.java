package moze_intel.projecte.integration.gt;

import cpw.mods.fml.common.Loader;

/**
 * <b>The one-line door between the target filter page and NotEnoughItems, and the reason the NEI types live in a second
 * class.</b> {@link PeNeiFilterDropBridge} extends NEI's {@code INEIGuiAdapter}, so loading that class without NEI present
 * throws {@code NoClassDefFoundError} while the class is being resolved - a failure that would happen before any
 * {@code try} inside it could help. This class therefore contains <b>no NEI type at all</b>: it answers "is NEI here?"
 * from strings, and only then touches the bridge, inside one {@code catch (Throwable)}. The shape is
 * {@link PeNeiGhostDishHook}'s deliberately - role 62's dish chain and this page's filter chain are independent features,
 * so neither may be able to break the other.
 *
 * <p><b>Two checks, not one</b>, the pattern {@code AEMixinPlugin} uses for its soft seams: {@link Loader#isModLoaded(String)}
 * answers "is the mod in this pack" and the {@code .class} resource check answers "can this side see the API" - a
 * dedicated server, or a pack that ships a NEI build without the handler interface, fails the second one and is left
 * alone. Both are answered without loading a class.</p>
 *
 * <p><b>Installed once, from the client half of the filter page</b> ({@code PEGTHatchGuiHandler#client}), so a pack without
 * NEI never loads the bridge at all and the page behaves exactly as it did before this feature existed: the nine ghost
 * cells are still filled and cleared by a plain click ({@code PEGTHatchWirelessFilterContainer#pe$applyCell}).</p>
 *
 * <p><b>{@link #pe$dragActive()} is the second thing the page asks this class</b>, on every click that lands on one of the
 * nine cells. It is here rather than on the bridge because the page itself must not mention NEI: the answer is "no" for
 * every pack without NEI, and asking is what tells the page whether a drop is in flight - NEI's own drag dispatch is
 * injected <em>inside</em> {@code GuiContainer#mouseClicked}'s body, so a cell click that never reaches {@code super}
 * never reaches NEI either.</p>
 */
public final class PeNeiFilterDropHook {

    /** The mod id NEI registers under. */
    private static final String PE_NEI_MOD = "NotEnoughItems";

    /** The NEI API type the bridge extends; asked for as a resource, never as a class. */
    private static final String PE_NEI_ADAPTER = "codechicken.nei.api.INEIGuiAdapter";

    /** One attempt per session: a pack cannot gain NEI while it is running. */
    private static boolean pe$done;

    /**
     * Whether {@link PeNeiFilterDropBridge#pe$install()} actually ran. Deliberately <b>not</b> the same flag as
     * {@link #pe$done}: "we asked once" is not "the bridge is there", and {@link #pe$dragActive()} runs on every click -
     * asking a bridge that does not exist would resolve its {@code INEIGuiAdapter} superclass on a pack without NEI and
     * throw one {@code NoClassDefFoundError} per mouse click.
     */
    private static boolean pe$installed;

    private PeNeiFilterDropHook() {}

    /**
     * Installs the drag-and-drop handler the first time the filter page opens on the client, or does nothing at all.
     * Every failure is a {@link PEDiagnostics} note and a missing feature, never a broken page.
     */
    public static void pe$ensure() {
        if (pe$done) return;
        pe$done = true;
        try {
            if (!Loader.isModLoaded(PE_NEI_MOD)) return;
            if (!pe$classPresent(PE_NEI_ADAPTER)) return;
            PeNeiFilterDropBridge.pe$install();
            pe$installed = true;
        } catch (Throwable refused) {
            // Includes NoClassDefFoundError from a NEI build without the adapter: the feature is off, the page is not.
            PEDiagnostics.note("nei filter drop bridge", refused);
        }
    }

    /**
     * <b>Is a NEI drag in flight right now?</b> Asked by {@code PEGTHatchWirelessFilterGui#mouseClicked} before it treats a
     * click on the nine ghost cells as its own gesture: while a panel drag is in flight the player's cursor stack is
     * {@code null}, so the page's own {@code PE_OP_WIRELESS_FILTER_CELL} would clear the very cell that is being marked,
     * and the drop can only arrive through NEI's dispatch - which lives inside {@code super.mouseClicked}.
     *
     * <p>Answers {@code false} for every pack without NEI, and on any failure: an unknown drag state must never be read as
     * "a drop is happening", because that would route a plain click into NEI's dispatch instead of the page's op.</p>
     */
    public static boolean pe$dragActive() {
        if (!pe$done || !pe$installed) return false;
        try {
            return PeNeiFilterDropBridge.pe$dragActive();
        } catch (Throwable refused) {
            PEDiagnostics.note("nei filter drag state", refused);
            return false;
        }
    }

    /** Whether this side can see {@code name}, asked of the class loader as a resource - no class is loaded by this. */
    private static boolean pe$classPresent(String name) {
        return PeNeiFilterDropHook.class.getClassLoader()
            .getResource(name.replace('.', '/') + ".class") != null;
    }
}
