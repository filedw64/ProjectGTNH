package moze_intel.projecte.integration.ae2;

import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Client-only wiring for AEBlock's thin cable model; safe to call more than once. */
@SideOnly(Side.CLIENT)
public final class AEClientSetup {
    private AEClientSetup() {}

    public static void register() {
        if (!cpw.mods.fml.common.Loader.isModLoaded("appliedenergistics2")) return;
        if (AEBlock.cableRenderId < 0) {
            // The id must exist before registerBlockHandler reads it back through getRenderId().
            AEBlock.cableRenderId = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new AECableRenderer());
        }
        armNeiOverlayIds();
    }

    /**
     * NEI has no "all handlers registered" callback, and the terminal's own hook only fires once a terminal is opened,
     * so the overlay identifier pass gets an earlier hook here as well. Client-only and inert without NEI: the bridge
     * class is named only after the mod check, and an NEI too old for the late pass still gets the identifiers the
     * terminal hook registers.
     */
    private static void armNeiOverlayIds() {
        if (!cpw.mods.fml.common.Loader.isModLoaded("NotEnoughItems")) return;
        try {
            NeiTerminalBridge.armLateRegistration();
        } catch (Throwable ignored) {
            // A bridge that cannot load costs the earlier pass, never the client.
        }
    }
}
