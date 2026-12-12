package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.metatileentity.implementations.gui.MTEMultiBlockBaseGui;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.utils.PELogger;

/**
 * Names the machine that opened a panel and the class that builds it, at most once a second each, and changes nothing
 * else in either method.
 *
 * <p><b>Why this pair of points and not {@code getInfoData}.</b> In GT 5.09.51.482 a multiblock's panel is ModularUI's:
 * {@code javap -c} on {@code MTEMultiBlockBase.buildUI(PosGuiData, PanelSyncManager, UISettings)} shows a body that is
 * one {@code invokevirtual getGui} followed by {@code MTEMultiBlockBaseGui.build} and nothing else - the player's
 * right-click ends there - and {@code javap -p -c} on {@code MTEMultiBlockBaseGui} shows no call to
 * {@code getInfoData} anywhere in the class. That method feeds the WAILA tooltip only, which is why a row appended
 * there cannot reach the panel. Printing both names answers "which renderer is on screen" instead of guessing again:
 * the machine name says whether an override is in play, the GUI name says whether the panel is GregTech's own
 * {@code MTEMultiBlockBaseGui} or a subclass of it.</p>
 *
 * <p><b>{@code getServerGUI} is not this version's method.</b> {@code javap} finds no such method on
 * {@code MTEMultiBlockBase}, on {@code MetaTileEntity} or on {@code IMetaTileEntity} in this jar: the
 * {@code IGregTechTileEntity}-based server container is gone in the ModularUI generation and
 * {@link #PE$BUILD_UI} is what replaced it. So the {@code RETURN} half is taken at {@code getGui}, the call
 * {@code buildUI} makes inside the same open; the value {@code buildUI} itself returns is always ModularUI's
 * {@code ModularPanel}, which names nothing.</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtGuiOpenDiagMixin {

    /** {@code javap -p}: {@code protected MTEMultiBlockBaseGui getGui()}, {@code MTEMultiBlockBase.java:3622}. */
    @Unique
    private static final String PE$GET_GUI =
        "getGui()Lgregtech/api/metatileentity/implementations/gui/MTEMultiBlockBaseGui;";

    /**
     * The floor between two prints of one line. The two lines keep a clock each: a shared one would let the
     * {@code HEAD} print spend the second and silence the {@code RETURN} print of the same open, which is the pair
     * this diagnostic exists to report together.
     */
    @Unique
    private static final long PE$GUI_LOG_MS = 1000L;
    /** When {@link #pe$logGuiClass} last wrote; {@code 0} is "never", i.e. the first open always prints. */
    @Unique
    private static long pe$guiClassAt;

    /**
     * The machine whose panel is being built: its own class, which is the module rather than the controller.
     *
     * <p>Read at {@code getGui}, the only hook of the open that has a class on this module's compile classpath: the
     * {@code buildUI} that calls it returns {@code ModularPanel}, whose type modularui owns and this project does not
     * compile against, so a handler there could not declare the {@code CallbackInfoReturnable} Mixin requires for a
     * non-void method - that mismatch is a startup crash, not a compile error.</p>
     */
    /**
     * The GUI object the panel is built by, taken from the call {@code buildUI} makes in the same open. A subclass that
     * overrides {@code getGui} bypasses this hook and leaves the {@code machine=} line standing alone, which is itself
     * the answer: the panel then does not come from GregTech's base GUI.
     */
    @Inject(method = PE$GET_GUI, at = @At("RETURN"), require = 1)
    private void pe$logGuiClass(CallbackInfoReturnable<MTEMultiBlockBaseGui> callback) {
        if (!GTHatchConfig.debug()) return;
        final long now = System.currentTimeMillis();
        if (now - pe$guiClassAt < PE$GUI_LOG_MS) return;
        pe$guiClassAt = now;
        final Object gui = callback.getReturnValue();
        PELogger.logInfo(
            "[PEOut] gui open: machine=" + getClass().getName() + " container=" + (gui == null ? "null" : gui.getClass().getName()));
    }
}
