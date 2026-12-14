package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.api.recipe.check.CheckRecipeResult;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEMaintenanceDuration;
import moze_intel.projecte.integration.gt.PeBigParallelDuration;
import moze_intel.projecte.integration.gt.PeBigProcessingState;
import moze_intel.projecte.integration.gt.PeBigRecipeHelper;
import moze_intel.projecte.integration.gt.PePrepaidHelper;
import moze_intel.projecte.integration.gt.PePrepaidLogic;
import moze_intel.projecte.integration.gt.PeWirelessPrepayment;

@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtPrepaidProcessingMixin implements PePrepaidLogic, PeBigProcessingState {
    @Shadow protected IVoidable machine;
    @Shadow protected long calculatedEut;
    @Shadow protected abstract CheckRecipeResult applyRecipe(GTRecipe recipe, ParallelHelper helper,
        OverclockCalculator calculator, CheckRecipeResult checked);
    @Unique private boolean pe$paid;
    @Unique private PePrepaidHelper pe$pending;
    @Unique private boolean pe$lastPaid;
    @Unique private boolean pe$bigCommitted;
    @Override public boolean pe$bigBatchCommitted() { return pe$bigCommitted; }
    @Shadow protected int duration;
    @Shadow protected abstract double calculateDuration(GTRecipe recipe, ParallelHelper helper, OverclockCalculator calculator);
    @Override public boolean pe$lastPrepaid() { return pe$lastPaid; }

    @Inject(method = "validateAndCalculateRecipe", at = @At("HEAD"), require = 1)
    private void pe$reset(GTRecipe recipe, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> callback) {
        pe$paid = false;
        pe$bigCommitted = false;
        pe$lastPaid = false;
        pe$pending = null;
    }

    @Redirect(method = "validateAndCalculateRecipe", at = @At(value = "INVOKE",
        target = "Lgregtech/api/util/ParallelHelper;build()Lgregtech/api/util/ParallelHelper;"), require = 1)
    private ParallelHelper pe$build(ParallelHelper helper, GTRecipe recipe) {
        if (helper instanceof PeBigRecipeHelper) return helper.build();
        final MTEHatchProjectEBase payer = PeWirelessPrepayment.host(machine);
        // godforge modules (MTEBaseModule and its subclasses) are excluded here on purpose, and this is not an
        // oversight next to the big parallel gate - the two paths answer two different questions.
        //   1. The module pays its own bill on the native path: MTEBaseModule:123-133 turns EUt x amperes into a
        //      wireless withdrawal (addEUToGlobalEnergyMap), so the machine, not this mod, is already the payer.
        //   2. Charging the same batch through the prepaid channel on top of that would take one recipe's EU twice.
        //   3. The big parallel path needs no such exclusion: it zeroes calculatedEut before the module's own drain
        //      runs (pe$commit, and pe$noRunningPower ahead of onRecipeStart), so that drain sees EU_drain == 0 and
        //      returns true at MTEBaseModule:125-126 without touching the wallet - there this mod is the only payer.
        // That is why PeBigParallel.pe$bigParallelAllowed serves MTEBaseModule like any other multiblock and narrows
        // only MTEExoticModule: a question about products, not about who pays.
        if (payer == null || (machine != null && machine.getClass().getName().startsWith(
            "tectech.thing.metaTileEntity.multi.godforge."))) return helper.build();
        final ParallelHelper built = ((PePrepaidHelper) helper).pe$buildPrepaid(payer, (batch, calculator) -> {
            double ticks = calculateDuration(recipe, batch, calculator);
            ticks = PEMaintenanceDuration.pe$scale(machine, ticks);
            return PeBigParallelDuration.pe$floor(machine, ticks);
        });
        pe$paid = built.getResult().wasSuccessful();
        pe$pending = pe$paid ? (PePrepaidHelper) helper : null;
        return built;
    }

    @Redirect(method = "validateAndCalculateRecipe", at = @At(value = "INVOKE",
        target = "Lgregtech/api/logic/ProcessingLogic;applyRecipe(Lgregtech/api/util/GTRecipe;Lgregtech/api/util/ParallelHelper;Lgregtech/api/util/OverclockCalculator;Lgregtech/api/recipe/check/CheckRecipeResult;)Lgregtech/api/recipe/check/CheckRecipeResult;"), require = 1)
    private CheckRecipeResult pe$commit(ProcessingLogic self, GTRecipe recipe, ParallelHelper helper,
        OverclockCalculator calculator, CheckRecipeResult checked) {
        boolean success = false;
        final PeBigRecipeHelper big = helper instanceof PeBigRecipeHelper ? (PeBigRecipeHelper) helper : null;
        int quoted = 0;
        if (big != null) {
            double ticks = calculateDuration(recipe, helper, calculator);
            ticks = PEMaintenanceDuration.pe$scale(machine, ticks);
            ticks = PeBigParallelDuration.pe$floor(machine, ticks);
            if (!Double.isFinite(ticks) || ticks < 1 || ticks >= Integer.MAX_VALUE)
                return gregtech.api.recipe.check.CheckRecipeResultRegistry.DURATION_OVERFLOW;
            quoted = (int) ticks;
            final CheckRecipeResult reservation = big.reserve(quoted);
            if (!reservation.wasSuccessful()) return reservation;
            pe$paid = true;
        }
        try {
            final CheckRecipeResult answer = applyRecipe(recipe, helper, calculator, checked);
            if (big != null && duration != quoted)
                return gregtech.api.recipe.check.SimpleCheckRecipeResult.ofFailure("pe_prepaid_duration_changed");
            if (pe$pending != null && !((PePrepaidHelper) helper).pe$matchesDuration(duration))
                return gregtech.api.recipe.check.SimpleCheckRecipeResult.ofFailure("pe_prepaid_duration_changed");
            success = answer.wasSuccessful();
            return answer;
        } finally {
            if (big != null) {
                big.finish(success);
                pe$bigCommitted = success;
                pe$lastPaid = success;
                if (success) calculatedEut = 0;
            }
            if (pe$pending != null) {
                pe$pending.pe$finishPrepaid(success);
                pe$pending = null;
                pe$lastPaid = success;
                if (success) calculatedEut = 0;
            }
        }
    }

    @Inject(method = "applyRecipe", at = @At(value = "INVOKE",
        target = "Lgregtech/api/logic/ProcessingLogic;onRecipeStart(Lgregtech/api/util/GTRecipe;)Lgregtech/api/recipe/check/CheckRecipeResult;"), require = 1)
    private void pe$noRunningPower(GTRecipe recipe, ParallelHelper helper, OverclockCalculator calculator,
        CheckRecipeResult result, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<CheckRecipeResult> callback) {
        if (pe$paid) calculatedEut = 0;
    }
}
