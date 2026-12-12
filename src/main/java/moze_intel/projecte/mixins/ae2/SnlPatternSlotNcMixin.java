package moze_intel.projecte.mixins.ae2;

import com.science.gtnl.common.machine.hatch.SuperCraftingInputHatchME;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import moze_intel.projecte.integration.ae2.NcSlotLease;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * W65: exposes the pattern a Super Crafting Input Bus slot holds and where its own manual slots start.
 *
 * <p>Target: {@code com/science/gtnl/common/machine/hatch/SuperCraftingInputHatchME$PatternSlot}, the nested type that
 * carries the pattern ({@code public final ICraftingPatternDetails patternDetails}, SNL:137-138) and its index
 * ({@code public final int slotIndex}, SNL:141). SNL ships as a {@code compileOnly} jar ({@code dependencies.gradle}),
 * so the target is a class literal and the annotation processor checks it at compile time; whether the mixin is
 * <em>applied</em> is decided at runtime by {@code AEMixinPlugin.shouldApplyMixin}'s resource test, because SNL is not a
 * runtime dependency of this mod.</p>
 *
 * <p>Why a mixin instead of reach: the outer class keeps its per-pattern manual slots at
 * {@code MAX_INV_COUNT + slotIndex * 9} (SNL:194, read through {@code parentMTE.getRealInventory()} at :198), and
 * {@code slotIndex} is unreachable from outside without the (unavailable) type. {@code @Shadow} is checked when the
 * mixin is applied, so a renamed field is a startup failure naming this file rather than a silently disabled feature.
 * The {@code @Final} on both shadows mirrors the target's own modifiers.</p>
 */
@Mixin(value = SuperCraftingInputHatchME.PatternSlot.class, remap = false)
public abstract class SnlPatternSlotNcMixin implements NcSlotLease.SlotOwner {

    @Shadow @Final public int slotIndex;
    @Shadow @Final public ICraftingPatternDetails patternDetails;

    @Override
    public ICraftingPatternDetails pe$ncPattern() {
        return patternDetails;
    }

    @Override
    public int pe$ncSlotIndex() {
        return slotIndex;
    }
}
