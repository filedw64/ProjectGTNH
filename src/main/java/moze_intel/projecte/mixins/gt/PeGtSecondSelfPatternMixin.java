package moze_intel.projecte.mixins.ae2;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Stream;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchPatternInputPort;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;

/**
 * Role 29's isolation point for inventories a pattern fixes.
 *
 * <p><b>Why this hook and not the cache itself.</b> {@code ProcessingLogic.tryCachePossibleRecipesFromPattern} is the one
 * place where GregTech already did the two things role 29 needs: it swapped {@code inputItems}/{@code inputFluids} for
 * the inputs of the dual input inventory it is caching for, and then matched <em>once</em>. Only the map is still the
 * machine's, so only the map has to be replaced - the inputs are already the owning hatch's own, which is the half of the
 * isolation this file gets for free. The cache key ({@code dualInvWithPatternToRecipeCache}, keyed by the pattern slot
 * object) is deliberately left alone: the key is what GregTech's own invalidation works on, and a second key shape here
 * would leave entries behind that nothing ever removes.</p>
 *
 * <p><b>Why the redirect sits on the match and not on the getter.</b> {@code getCurrentRecipeMap()} is called for more
 * than the match - it is also what GregTech compares against to drop a stale cache - and redirecting every one of those
 * call sites would make a hatch that alternates its claim look like a machine that changes its recipe map, i.e. it would
 * throw the whole per-pattern cache away on every check. Redirecting {@code findRecipeMatches(...)} instead touches exactly
 * the one call that decides what is matched, whatever expression GT passes it, and leaves the invalidation path bit for bit
 * as it was.</p>
 *
 * <p><b>Why the cache has to be dropped here by hand.</b> The redirect alone can never reach an inventory whose set is
 * already cached: the method's first statement returns {@code true} for a key that is present, before any match. GregTech
 * does drop the whole table when the machine's recipe map changes, but a hatch that claims another mode does not change the
 * machine's map, so without this the recipes cached under the old claim would keep answering for the new one forever. The
 * mode each inventory was last built under is therefore remembered per inventory ({@link #pe$secondSelfModes}) and a
 * changed mode drops that one set with {@code removeInventoryRecipeCache} - one call per actual change, none otherwise.
 * Weak keys: a replaced pattern slot is collected, not remembered.</p>
 *
 * <p><b>The guard, and what happens to every other machine.</b> With no ProjectE block on the machine, or with a block
 * whose role 29 is switched off, {@link #pe$ownerFor} returns {@code null} after one {@code instanceof} and one
 * {@code WeakHashMap.get}, and the redirect then calls the very same target with the very same argument GregTech passed:
 * no allocation, no behaviour change. A hatch that has claimed nothing, or whose claim no longer resolves, is treated the
 * same way - {@code pe$claimedRecipeMap()} answers {@code null} there, and the match runs under the machine's own map.</p>
 *
 * <p><b>Why {@code findRecipeMatches} is a {@code @Shadow} and not a plain call.</b> It is {@code protected} in
 * {@code gregtech.api.logic} and this class lives in another package, so an unqualified call through a
 * {@code ProcessingLogic} reference does not compile; the shadow is the declaration that makes the call legal while
 * keeping GregTech's own implementation the one that runs (the mixin class is merged into the target, so the call is a
 * virtual dispatch into it).</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtSecondSelfPatternMixin {

    @Shadow protected IVoidable machine;

    /** The match this file wraps, declared rather than reimplemented - a copy of GT's body would lose every override. */
    @Shadow protected abstract Stream<GTRecipe> findRecipeMatches(RecipeMap<?> map);

    /** The map the current {@code tryCachePossibleRecipesFromPattern} call matches with; {@code null} means "the machine's own". */
    @Unique private RecipeMap<?> pe$secondSelfClaim;

    /** The mode each inventory's cached set was built under, so a changed claim can drop exactly that set. */
    @Unique private Map<IDualInputInventoryWithPattern, String> pe$secondSelfModes;

    /**
     * Resolves the claim and the mode before the match runs, and before GregTech asks its cache whether this inventory is
     * already in it - which is the whole point of the ordering: a set built under another mode has to be gone by the time
     * that question is asked. Cheap on purpose: the sibling list is a copy of a list that holds one or two entries, and it
     * is only walked while some block of ours has role 29 switched on.
     *
     * <p><b>The returnable is required and is never written.</b> {@code tryCachePossibleRecipesFromPattern} answers a
     * {@code boolean} ("is this inventory cached"), and Mixin demands the handler of a value-returning method declare the
     * returnable even at {@code HEAD}, where there is nothing to cancel yet. This handler only reads its argument, so the
     * parameter is there to satisfy that signature and stays {@code null}: calling {@code setReturnValue} would skip
     * GregTech's body, i.e. skip the very cache the call is about to build.</p>
     */
    @Inject(method = "tryCachePossibleRecipesFromPattern", at = @At("HEAD"), require = 1)
    private void pe$secondSelfResolve(IDualInputInventoryWithPattern inv, CallbackInfoReturnable<Boolean> cir) {
        final MTEHatchProjectEBase owner = pe$ownerFor(inv);
        pe$secondSelfClaim = owner == null ? null : owner.pe$claimedRecipeMap();
        pe$secondSelfRecall(inv, pe$secondSelfClaim == null ? null
            : owner.pe$secondSelfMapName() + ":" + owner.pe$secondSelfClaimRevision());
    }

    /**
     * Hands the claimed mode to the one match call this method makes; every other path gets GregTech's own map.
     *
     * <p>The marker is raised only around that call, because it exists for exactly one reader: the stocking hook must not
     * add rows to a set that will later be applied with a pattern's own inputs. Closing it here rather than at the end of
     * the cache build means the window cannot outlive the call it guards, even if the build throws.</p>
     */
    @Redirect(method = "tryCachePossibleRecipesFromPattern", require = 1,
        at = @At(value = "INVOKE", target = "Lgregtech/api/logic/ProcessingLogic;findRecipeMatches(Lgregtech/api/recipe/RecipeMap;)Ljava/util/stream/Stream;"))
    private Stream<GTRecipe> pe$secondSelfMatch(ProcessingLogic logic, RecipeMap<?> map) {
        final RecipeMap<?> claimed = pe$secondSelfClaim;
        AEMixinPlugin.pe$secondSelfCacheEnter(this);
        try {
            return findRecipeMatches(claimed == null ? map : claimed);
        } finally {
            AEMixinPlugin.pe$secondSelfCacheLeave(this);
        }
    }

    /**
     * Drops the recipe set cached for {@code inv} when the mode it is under now is not the mode it was built under.
     * Nothing is allocated and no cache is touched until some block of ours actually claims a mode for this inventory.
     */
    @Unique private void pe$secondSelfRecall(IDualInputInventoryWithPattern inv, String mode) {
        if (inv == null) return;
        if (mode == null) {
            final Map<IDualInputInventoryWithPattern, String> modes = pe$secondSelfModes;
            if (modes == null || modes.remove(inv) == null) return;
            ((ProcessingLogic) (Object) this).removeInventoryRecipeCache(inv);
            return;
        }
        if (pe$secondSelfModes == null) pe$secondSelfModes = new WeakHashMap<>();
        final String previous = pe$secondSelfModes.put(inv, mode);
        if (mode.equals(previous)) return;
        // The first claim may replace a native-mode cache already built for this inventory.
        ((ProcessingLogic) (Object) this).removeInventoryRecipeCache(inv);
    }

    /** @return the block that owns {@code inv} and has role 29 switched on, or {@code null} when there is none. */
    @Unique private MTEHatchProjectEBase pe$ownerFor(IDualInputInventoryWithPattern inv) {
        if (inv == null || !(machine instanceof MTEMultiBlockBase)) return null;
        final List<MTEHatchProjectEBase> siblings = PeBigParallel.pe$siblings((MTEMultiBlockBase) machine);
        if (siblings == null || siblings.isEmpty()) return null;
        for (MTEHatchProjectEBase hatch : siblings) {
            if (hatch == null || !hatch.isValid() || !hatch.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) continue;
            if (pe$owns(hatch, inv)) return hatch;
        }
        return null;
    }

    /**
     * Whether {@code hatch} is the block {@code inv} was handed out by. Two shapes are needed because a pattern input port
     * is not itself an {@code IDualInputInventoryWithPattern}: what GregTech iterates there are the port's pattern slots
     * ({@code MTEHatchPatternInputPort.PatternSlot}), so the port has to be asked for its own list - the very list the
     * host forwards out of {@code inventories()}. The port type is named rather than the GT interface so this comparison
     * cannot be broken by the element type of a hatch's {@code inventories()}. Identity is the test, not equality: the
     * slot that owns the inputs is the object the cache is keyed by.
     */
    @Unique private static boolean pe$owns(MTEHatchProjectEBase hatch, IDualInputInventoryWithPattern inv) {
        final Object port = hatch.pe$ports().get(HatchRole.PATTERN_INPUT);
        if (port == null) return false;
        if (port == inv) return true;
        if (!(port instanceof MTEHatchPatternInputPort)) return false;
        final Iterator<? extends IDualInputInventoryWithPattern> it = ((MTEHatchPatternInputPort) port).inventories();
        if (it == null) return false;
        while (it.hasNext()) {
            if (it.next() == inv) return true;
        }
        return false;
    }
}
