package moze_intel.projecte.mixins.ae2;

import java.util.Arrays;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTETooltipMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEElectricBlastFurnace;
import moze_intel.projecte.integration.gt.PeContinuum;

/**
 * The tooltip half of role 60: one line appended to the machine whose tooltip advertises the first stair-step statistic,
 * stating the same curve per kelvin.
 *
 * <p><b>Why append and not rewrite.</b> The host's line - "Reduces EU Usage by 5% every 900K above the recipe
 * requirement" ({@code MTEElectricBlastFurnace.java:119-129}) - is GregTech's, and its Chinese wording lives in this
 * pack's translation of GregTech, not in this project. Rewriting it in a resource pack would be a file the next pack
 * update overwrites; and a block cannot rewrite it per player either, because a tooltip belongs to the machine
 * <em>item</em>, which cannot know whether a block of ours stands in the built structure. The honest shape is therefore
 * a second line that says what the optional row would change, next to the number it changes - the same shape, and the
 * same reason, as the auxiliary-fuel line on the diesel engine ({@code PeGtFuelTooltipMixin}).</p>
 *
 * <p><b>Where the line lands.</b> {@code getPrimaryDescription()} of {@code MTETooltipMultiBlockBase}
 * ({@code :49-51}) is the one method every consumer of a multiblock tooltip reads - the item tooltip
 * ({@code ItemMachines.java:88}), NEI ({@code :174-186}) and the placed machine - because
 * {@code ISecondaryDescribable#getDescription()} delegates to it ({@code ISecondaryDescribable.java:11-16}). The blast
 * furnace does not override it, so one injection reaches all three; {@code MTEBrickedBlastFurnace} is the only GT
 * machine that does override it, and that class is not a host of this row.</p>
 *
 * <p><b>Appending cannot accumulate.</b> {@code getInformation()} hands out the very array it cached, so
 * {@link #pe$with} returns a new one and never writes into the host's - a tooltip rendered twice shows one line twice
 * over, not one line more.</p>
 *
 * <p><b>Two injections on one method.</b> {@code PeGtFuelTooltipMixin} injects at the same return for the diesel engine
 * with a guard that excludes every other machine; the two classes never both append to one machine, and Mixin chains
 * return-value injections, so each sees the array the previous one answered.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2} - the
 * one package the loaded config can reach. Registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTETooltipMultiBlockBase.class, remap = false)
public abstract class PeGtContinuumTooltipMixin {

    /**
     * Appends the line to the blast furnace and to nothing else: the temperature ladder this row rewrites is the
     * furnace's, and every other multiblock of GregTech shares this base class.
     */
    @Inject(method = "getPrimaryDescription", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendContinuumLine(CallbackInfoReturnable<String[]> cir) {
        if (!((Object) this instanceof MTEElectricBlastFurnace)) return;
        cir.setReturnValue(pe$with(cir.getReturnValue(), PeContinuum.tooltipLine()));
    }

    /**
     * The host's list plus {@code line}, as a new array: the array the host cached is never written to. A null list is
     * answered with the single line, which is what a base that never ran its finisher would hand out.
     */
    private static String[] pe$with(String[] lines, String line) {
        if (lines == null) return new String[] { line };
        final String[] appended = Arrays.copyOf(lines, lines.length + 1);
        appended[lines.length] = line;
        return appended;
    }
}
