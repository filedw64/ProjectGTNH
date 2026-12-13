package moze_intel.projecte.integration.gt;

import cpw.mods.fml.common.Loader;

/**
 * <b>The one-line door between the role panel and NotEnoughItems, and the reason the NEI types live in a second
 * class.</b> {@link PeNeiGhostDishBridge} extends NEI's {@code INEIGuiAdapter}, so loading that class without NEI present
 * throws {@code NoClassDefFoundError} while the class is being resolved - a failure that would happen before any
 * {@code try} inside it could help. This class therefore contains <b>no NEI type at all</b>: it answers "is NEI here?"
 * from strings, and only then touches the bridge, inside one {@code catch (Throwable)}.
 *
 * <p><b>Two checks, not one</b>, the pattern {@code AEMixinPlugin} uses for its soft seams
 * ({@code AEMixinPlugin.java:63-83}): {@link Loader#isModLoaded(String)} answers "is the mod in this pack" and the
 * {@code .class} resource check answers "can this side see the API" - a dedicated server, or a pack that ships a NEI build
 * without the handler interface, fails the second one and is left alone. Both are answered without loading a class.</p>
 *
 * <p><b>Called once, from the panel's own entry point</b> ({@code PEGTHatchClient#openGui}), so a client that never opens
 * the panel never pays for it, and a client without NEI never loads the bridge at all - which is what keeps the panel
 * exactly as it was before this feature existed.</p>
 */
public final class PeNeiGhostDishHook {

    /** The mod id NEI registers under. */
    private static final String PE_NEI_MOD = "NotEnoughItems";

    /** The NEI API type the bridge extends; asked for as a resource, never as a class. */
    private static final String PE_NEI_ADAPTER = "codechicken.nei.api.INEIGuiAdapter";

    /** One attempt per session: a pack cannot gain NEI while it is running. */
    private static boolean pe$done;
    private static boolean pe$installed;

    /** Use NEI's panel state only after the optional bridge has loaded. A real cursor click is a different gesture. */
    static boolean pe$dragActive() {
        return pe$installed && PeNeiFilterDropBridge.pe$dragActive();
    }

    private PeNeiGhostDishHook() {}

    /**
     * Installs the drag-and-drop handler the first time the panel opens, or does nothing at all. Every failure is a
     * {@link PEDiagnostics} note and a missing feature, never a broken panel: the ghost slots are still filled and cleared
     * by hand ({@code PEGTHatchClient#pe$clickHeavenSlot}), which is the only path a pack without NEI has and a working
     * path for every pack.
     */
    public static void pe$ensure() {
        if (pe$done) return;
        pe$done = true;
        try {
            if (!Loader.isModLoaded(PE_NEI_MOD)) return;
            if (!pe$classPresent(PE_NEI_ADAPTER)) return;
            PeNeiGhostDishBridge.pe$install();
            pe$installed = true;
        } catch (Throwable refused) {
            // Includes NoClassDefFoundError from a NEI build without the adapter: the feature is off, the panel is not.
            PEDiagnostics.note("nei ghost dish bridge", refused);
        }
    }

    /** Whether this side can see {@code name}, asked of the class loader as a resource - no class is loaded by this. */
    private static boolean pe$classPresent(String name) {
        return PeNeiGhostDishHook.class.getClassLoader()
            .getResource(name.replace('.', '/') + ".class") != null;
    }
}
