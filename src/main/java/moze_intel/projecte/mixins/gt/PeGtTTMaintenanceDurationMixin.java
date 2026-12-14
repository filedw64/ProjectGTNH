package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;
import moze_intel.projecte.integration.gt.PEMaintenanceDuration;

/**
 * Role 8 on TecTech machines: the maintenance hatch's duration multiplier reaches a {@code TTMultiblockBase} at the end of
 * its own recipe check, which is the only place those machines ever decide a duration.
 *
 * <p><b>Why the GregTech hook is not enough.</b> {@code PEMaintenanceDuration.pe$scale} is applied today from
 * {@code PeGtProcessingLogicMixin} ({@code @ModifyVariable} on {@code ProcessingLogic.applyRecipe}) and, for the prepaid
 * path, from {@code PeGtPrepaidProcessingMixin}. A TT machine never enters {@code ProcessingLogic} at all - it builds its
 * duration in its own recipe check ({@code TTMultiblockBase.java:855-862}, see below) - so a maintenance port in a space
 * elevator controller or module has never changed a single tick.</p>
 *
 * <p><b>Why not {@code overclockAndPutValuesIn_EM}.</b> {@code TTMultiblockBase.java:1530-1552} is
 * {@code public final boolean overclockAndPutValuesIn_EM(long EU, int time)}: it is {@code final}, so nothing overrides
 * it, and a scan of every {@code .java} entry of GT5-Unofficial-5.09.51.482-sources.jar finds <b>no caller at all</b> - it
 * is an unused helper left behind by TecTech's rewrite. An injection there would be dead code by construction.</p>
 *
 * <p><b>The point chosen, and why it is reached exactly once per recipe calculation.</b>
 * {@code TTMultiblockBase.java:855-862} is {@code public final CheckRecipeResult checkProcessing()}: {@code final}, so no
 * subclass can bypass it, and it is the method GregTech drives - {@code MTEMultiBlockBase.java:681-694}
 * ({@code protected final boolean checkRecipe()}) calls {@code checkProcessing()} at :683. Inside
 * {@code runMachine} ({@code MTEMultiBlockBase.java:727-776}) that call happens from exactly two places: right after a
 * recipe finished, where {@code mProgresstime} and {@code mMaxProgresstime} are zeroed first (:754-759), and while the
 * machine is idle - the {@code else} at :763 of {@code if (mMaxProgresstime > 0 ...)} at :728, guarded by
 * {@code shouldCheckRecipeThisTick} (:696-725). A duration therefore exists at {@code RETURN} only when this very call
 * produced one, and the value handed back is never re-scaled: the next check starts from zero, not from the scaled
 * number. That is what makes the application one per recipe rather than one per tick.</p>
 *
 * <p><b>Who actually writes the duration.</b> The TT submodule families compute it inside their own
 * {@code checkProcessing_EM} overrides: {@code TileEntityModuleMiner.java:507} ({@code checkProcessing_EM} at :269),
 * {@code TileEntityModulePump.java:177} (at :123) and {@code TileEntityModuleManager.java:210} (at :160); the space
 * elevator controller writes one as well but is excluded, see the next paragraph. The godforge family writes none: no
 * class under {@code tectech/.../godforge/} declares
 * {@code checkProcessing_EM} or {@code checkRecipe_EM}, and the only references to the field there are display reads
 * ({@code MTEPlasmaModule.java:234}, {@code MTEMoltenModule.java:127}, {@code MTEExoticModule.java:828},
 * {@code MTESmeltingModule.java:213}), so those modules keep {@code mMaxProgresstime == 0} and return at the first guard
 * below - their speed is the ring/fuel system, not a recipe duration.</p>
 *
 * <p><b>The space elevator controller is the one machine this class refuses.</b>
 * {@code TileEntitySpaceElevator.java:622-633} ({@code public class TileEntitySpaceElevator extends TTMultiblockBase},
 * :82) answers {@code mMaxProgresstime = 20} at :626 for as long as the block is allowed to work, and 0 at :631 when it is
 * not: that number is a progress bar beat over the project stage, not a recipe duration, so a percentage has nothing to
 * mean there, and a locked tier would replace the beat with a fixed tick count and freeze the bar. The body therefore
 * returns before it reads the field when the machine is a {@code TileEntitySpaceElevator}. The test is typed and not a
 * class-name string because the class is a hard dependency of this project already - {@code PeCelestialModules} imports
 * it for its module list - so the compiler checks the name and no reflection or string drift is involved. The elevator's
 * own modules (miner, pump, manager, :507/:177/:210) set the field for real work and keep the scaling.</p>
 *
 * <p><b>The lock and the one-tick floor are the same code as on the GregTech path, on purpose.</b> This class calls
 * {@link PEMaintenanceDuration#pe$scale}, i.e. the very method {@code PeGtProcessingLogicMixin} calls, so a locked
 * (pan-galactic) tier replaces the duration outright and the multiplier stops applying exactly as it does there
 * ({@code pe$shorten} answers the lock before it looks at the percentage), and the multiplier branch keeps the
 * {@code Math.max(1L, ...)} floor - a 1% tier on a 1-tick recipe answers 1 tick, never 0. No second clamp, no second
 * formula and no copy of the tier parameters lives here.</p>
 *
 * <p><b>What stays identical for a machine without the port.</b> {@code pe$scale} answers the input unchanged unless the
 * machine collected a functional port of this mod carrying row 8 (its own criterion, unchanged by this class), and the
 * field is written only when the answer differs - so a machine with no port, or with a port left at the 100% default,
 * keeps the exact {@code int} its own {@code checkProcessing_EM} put there. The guards before it are the price of that
 * safety: the controller exclusion above (it returns before the field is even read), a non-positive duration (with a lock
 * configured, {@code pe$shorten} would otherwise answer the lock ticks for an idle machine and invent a recipe), and a
 * failed recipe check (a stale duration must not be scaled into a live one).</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> The same GTNHGradle
 * constraint as every other file of this tree (see {@code PeGtProcessingLogicMixin}'s class doc): the jar manifest names one
 * config and that config's {@code package} is this one, so the class is contributed by
 * {@code AEMixinPlugin.getMixins()} instead of the config's frozen {@code mixins} array.</p>
 */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeGtTTMaintenanceDurationMixin {

    /**
     * Replaces the duration a TT machine just computed with the one its maintenance port asks for, or leaves the field
     * alone when no port of this mod applies (see the class doc).
     */
    @Inject(method = "checkProcessing()Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("RETURN"), require = 1)
    private void pe$maintenanceDuration(CallbackInfoReturnable<CheckRecipeResult> callback) {
        // The controller's 20 is a progress bar beat over the project stage, not a recipe duration (see the class doc):
        // excluded before the field is read, so neither the multiplier nor a locked tier can touch it.
        if ((Object) this instanceof TileEntitySpaceElevator) return;
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        // No duration, no recipe: this is also what keeps a locked tier from writing its lock ticks into an idle machine.
        final int duration = machine.mMaxProgresstime;
        if (duration <= 0) return;
        final CheckRecipeResult result = callback.getReturnValue();
        if (result == null || !result.wasSuccessful()) return;
        // The port is asked through PEMaintenanceDuration, so a machine without one gets its own int back and this write
        // never happens; the answer is already clamped to 1..Integer.MAX_VALUE by the same method the GT path uses.
        final int scaled = (int) PEMaintenanceDuration.pe$scale(machine, duration);
        if (scaled != duration) machine.mMaxProgresstime = scaled;
    }
}
