package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/**
 * <b>Read-only bridge to the helper GregTech built.</b> One {@code @Invoker} and nothing else: it exists so that the big
 * parallel redirect can ask the host machine what <em>it</em> would have produced before deciding whether to replace it.
 *
 * <p><b>Why an invoker and not a copy of the method.</b> {@code ProcessingLogic.createParallelHelper} is
 * {@code protected} ({@code ProcessingLogic.java:536}) and is overridden by ten machines in this codebase
 * ({@code MTEQuantumForceTransformer:444}, {@code MTEPCBFactory:631}, {@code MTEBioVat:279}, {@code MTEPlasmaForge:783},
 * {@code MTESolarFactory:359}, {@code MTENanoForge:546}, {@code MTEFusionComputer:285},
 * {@code MTELargeFusionComputer:420}, {@code MTEThermalBoiler:139}, {@code MTESpargeTower:197}). An invoker is a virtual
 * call, so it reaches the override - and with it every adjustment a host makes to its own recipe or to the helper it
 * returns - without this mod knowing what any of them do. Anything else (a re-implementation of the stock body, a cast to
 * a concrete helper class) would silently lose those ten.</p>
 *
 * <p><b>No {@code @Shadow} of the same method in the redirect.</b> A shadow declaration would work as well, but it puts
 * the method on the class mixin that also injects, and a missing target there fails the whole mixin; keeping the call in
 * this one-method interface isolates that risk to the bridge alone.</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public interface PeGtProcessingLogicAccess {

    /** Exactly {@code ProcessingLogic.createParallelHelper(GTRecipe)}, dispatched to whichever class implements it. */
    @Invoker("createParallelHelper")
    ParallelHelper pe$nativeParallelHelper(GTRecipe recipe);

    /**
     * Exactly {@code ProcessingLogic.validateRecipe(GTRecipe)}: {@code protected} ({@code ProcessingLogic.java:528}), so a
     * caller outside the GregTech package cannot reach it, and virtual, so it answers what the machine itself answers -
     * both bacterial vat hosts override it ({@code MTEBioVat$1}, {@code TST_BiosphereIII$1}).
     *
     * <p>Its one caller is {@code PeGtBioVatValidationMixin.pe$screenSievert}, which has to run the machine's own verdict
     * first and then decide whether a radioactivity rejection may be lifted. A {@code @Shadow} would not do there: the
     * receiver arrives as a parameter of the redirect, not as {@code this}, and casting it to the mixin class would be a
     * {@code ClassCastException} at run time (the mixin class is merged <em>into</em> the target, so the target is not an
     * instance of it). An interface invoker is the bridge the mixin can actually hold.</p>
     */
    @Invoker("validateRecipe")
    CheckRecipeResult pe$nativeValidateRecipe(GTRecipe recipe);
}
