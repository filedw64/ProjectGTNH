package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.PePcbHost;

/**
 * <b>One seam for the whole PCB yield takeover, at the head of {@code ParallelHelper.determineParallel}.</b>
 *
 * <p><b>Why this method and not the machine's three overrides.</b> {@code MTEPCBFactory} writes its settlement into an
 * anonymous {@code ProcessingLogic} ({@code MTEPCBFactory.java:580-636}), so the roughness hooks are methods of a class
 * whose name is javac's business - {@code validateRecipe}, {@code createOverclockCalculator} and
 * {@code createParallelHelper} all live on {@code MTEPCBFactory$N} and nowhere on the machine itself. This point is the
 * other end of the same call chain and is stable by construction: {@code ProcessingLogic.validateAndCalculateRecipe}
 * builds the helper ({@code :442}), builds the calculator and hands it over ({@code :443-444}), and only then runs
 * {@code helper.build()} ({@code :445}), whose first statement is {@code determineParallel()} ({@code ParallelHelper
 * .java:310}). At the head of that body the helper is complete - recipe, machine, inputs, calculator and every setting the
 * machine made - and nothing has been settled, so the calculators installed here are the ones the body reads
 * ({@code :481}, {@code :492}, {@code :515}, {@code :517}, {@code :547}, {@code :568}) and the duration modifier is
 * still ahead of the overclock arithmetic ({@code OverclockCalculator.java:334}).</p>
 *
 * <p><b>It decides nothing.</b> Which machine, whether the row is on, what the numbers are and what the five replacements
 * do all sit in {@link PePcbHost}, whose {@code pe$install} answers without touching the helper at all unless the module
 * is on for this machine - so a factory that never switched the row on runs GregTech's own body byte for byte, and a throw
 * anywhere in the takeover leaves the helper as the machine and this mod's other settlements configured it.</p>
 *
 * <p><b>Why the class name is new and the file sits next to {@code PeGtPcbFactoryMixin}.</b> Two mixins cannot carry
 * the same name, and this one targets a different class; the jar manifest names one mixin config whose package is
 * {@code moze_intel.projecte.mixins.ae2}, so the class is declared in that package and contributed by
 * {@code AEMixinPlugin.getMixins()}, exactly like its neighbours.</p>
 */
@Mixin(value = ParallelHelper.class, remap = false)
public abstract class PeGtPcbHelperMixin {

    /** {@code ParallelHelper.java:41}: the recipe this helper is settling. */
    @Shadow
    protected GTRecipe recipe;

    /** {@code ParallelHelper.java:29}: the machine that owns the check, which is what the gate is asked about. */
    @Shadow
    protected IVoidable machine;

    /** {@code ParallelHelper.java:123}: set by {@code ProcessingLogic} before {@code build()}, so it is final here. */
    @Shadow
    protected OverclockCalculator calculator;

    @Inject(method = "determineParallel", at = @At("HEAD"), require = 1)
    private void pe$pcbTakeover(CallbackInfo ci) {
        PePcbHost.pe$install((ParallelHelper) (Object) this, machine, recipe, calculator);
    }
}
