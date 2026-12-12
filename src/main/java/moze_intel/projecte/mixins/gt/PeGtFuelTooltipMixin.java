package moze_intel.projecte.mixins.ae2;

import java.util.Arrays;

import net.minecraft.util.StatCollector;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import goodgenerator.blocks.tileEntity.MTEMultiNqGenerator;
import goodgenerator.blocks.tileEntity.MTEUniversalChemicalFuelEngine;
import goodgenerator.blocks.tileEntity.base.MTETooltipMultiBlockBaseEM;
import gregtech.api.metatileentity.implementations.MTETooltipMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEDieselEngine;

/**
 * The auxiliary-fuel line of the three machines this project re-powers with molten dark matter and molten red matter:
 * GregTech's diesel engine ({@code MTEDieselEngine}), GoodGenerator's universal chemical fuel engine
 * ({@code MTEUniversalChemicalFuelEngine}) and its large naquadah reactor ({@code MTEMultiNqGenerator}).
 *
 * <p><b>Where the tooltips come from.</b> Not from a {@code MultiblockInfoContainer} - that class does not exist in
 * GT5-Unofficial 5.09.51.482. Each machine overrides {@code createTooltip()} and returns a
 * {@link MultiblockTooltipBuilder} it fills with {@code addInfo(...)} calls of its own:
 * {@code MTEDieselEngine.java:96-111}, {@code MTEUniversalChemicalFuelEngine.java:155-180} and
 * {@code MTEMultiNqGenerator.java:350-398}. The builder is not kept by the machine: it is cached per metatile id in a
 * static map of the tooltip base - {@code MTETooltipMultiBlockBase.java:16} ({@code AtomicReferenceArray}) for the GT
 * machine and {@code MTETooltipMultiBlockBaseEM.java:12} ({@code ConcurrentHashMap}) for the two GoodGenerator ones -
 * and that cache is filled from {@code getTooltip()} ({@code MTETooltipMultiBlockBase.java:27-35},
 * {@code MTETooltipMultiBlockBaseEM.java:22-30}) on first use.</p>
 *
 * <p><b>Why the line is not appended at the data layer.</b> A builder is finalised by
 * {@code MultiblockTooltipBuilder.toolTipFinisher(...)} ({@code MultiblockTooltipBuilder.java:1119}, {@code :1136}),
 * which copies the {@code iLines} list into the {@code iArray} the getter answers
 * ({@code MultiblockTooltipBuilder.java:1192}, read back at {@code :1210-1212}). {@code addInfo}
 * ({@code MultiblockTooltipBuilder.java:138-141}) only appends to {@code iLines}, and every machine calls the finisher
 * as the last statement of its {@code createTooltip()} - so a line added at the RETURN of {@code createTooltip()}
 * would sit in a list nothing reads again. The cache holding the finalised builder is {@code private static} in both
 * bases and exposes no adder at all. There is therefore no data-layer hook; the line is appended where the finished
 * list is handed out instead, which is the one place every consumer of the tooltip passes through.</p>
 *
 * <p><b>The rendering path.</b> {@code getDescription()} ({@code MTETooltipMultiBlockBase.java:40-42},
 * {@code MTETooltipMultiBlockBaseEM.java:35-37}) delegates to the {@code ISecondaryDescribable} default
 * ({@code ISecondaryDescribable.java:11-16}), which asks {@code getPrimaryDescription()} unless the shift-held
 * secondary description is displayed, and that method answers {@code getTooltip().getInformation()}
 * ({@code MTETooltipMultiBlockBase.java:49-51}, {@code MTETooltipMultiBlockBaseEM.java:39-41}). Both consumers sit on
 * that path: the item tooltip of the machine block calls the base tile entity's {@code getDescription()}
 * ({@code ItemMachines.java:88}), and the NEI description registration calls it directly
 * ({@code ItemMachines.java:174-186}). Injecting at the RETURN of {@code getPrimaryDescription()} therefore reaches the
 * inventory tooltip, NEI and the placed machine alike, and lands the line inside the information block, where every
 * {@code addInfo} line of the host sits.</p>
 *
 * <p><b>One line, one language key, three machines.</b> All three show the same rule, because the rule is the same in
 * all three mixins of this project ({@code PeGtDieselEngineMixin}, {@code PeGtUniversalChemicalFuelEngineMixin},
 * {@code PeGtMultiNqGeneratorMixin}): with {@code x} the fuel the cycle burns, {@code molten_dark_matter} multiplies the
 * power by {@code ln(x)}, {@code molten_red_matter} by {@code cbrt(x)}, and each fluid costs {@code x} litres. One
 * wording is enough and three would drift, so both handlers below read the shared key
 * {@link #PE_FUEL_TOOLTIP_KEY} through {@code StatCollector}, the same call this mod's other tooltips use.</p>
 *
 * <p><b>Appending cannot accumulate.</b> {@code getInformation()} answers the very {@code iArray} object it cached, and
 * that object is handed to every tooltip render. {@link #pe$withFuelLine} therefore returns a <b>new</b> array and never
 * writes into the host's one: the cached list stays exactly as the host built it, and a render that runs twice produces
 * the same tooltip.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the
 * one package the single loaded config ({@code mixins.ProjectE.json}) can reach - the same note as
 * {@code PeGtDieselEngineMixin}. Both classes below are registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTETooltipMultiBlockBase.class, remap = false)
public abstract class PeGtFuelTooltipMixin {

    /**
     * Lang key of the shared auxiliary-fuel line. {@code en_US.lang} and {@code zh_CN.lang} each carry one wording of
     * it, so the three machines can never show three different rules.
     */
    private static final String PE_FUEL_TOOLTIP_KEY = "pe.fuel.tooltip1";

    /**
     * Appends the line to the information list of {@code MTEDieselEngine} and to nothing else: every other multiblock
     * of GregTech shares this base class, and all of them must keep the tooltip the host gave them.
     */
    @Inject(method = "getPrimaryDescription", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendFuelLine(CallbackInfoReturnable<String[]> cir) {
        if (!((Object) this instanceof MTEDieselEngine)) return;
        cir.setReturnValue(pe$withFuelLine(cir.getReturnValue(), StatCollector.translateToLocal(PE_FUEL_TOOLTIP_KEY)));
    }

    /**
     * The host's list plus {@code line}, as a new array: the array the host cached is never written to, so no render can
     * grow the tooltip by one line. A null list is answered with the single line, which is what a base that never ran its
     * finisher would hand out.
     */
    private static String[] pe$withFuelLine(String[] lines, String line) {
        if (lines == null) return new String[] { line };
        final String[] appended = Arrays.copyOf(lines, lines.length + 1);
        appended[lines.length] = line;
        return appended;
    }
}

/**
 * The same line for the two GoodGenerator machines. They do not share {@code MTETooltipMultiBlockBase}: their base is
 * {@code MTETooltipMultiBlockBaseEM} ({@code MTETooltipMultiBlockBaseEM.java:10}), which extends TecTech's
 * {@code TTMultiblockBase} and carries its own cache, its own {@code getTooltip()} and its own
 * {@code getPrimaryDescription()} - so it needs its own injection point, with the same one-line rule behind it.
 *
 * <p>Package-private on purpose: Mixin reads the class bytes of a mixin it is told about by name, and the config plugin
 * names it - nothing has to load or instantiate this class to apply it.</p>
 */
@Mixin(value = MTETooltipMultiBlockBaseEM.class, remap = false)
abstract class PeGtFuelTooltipMixinEm {

    /** The same shared key as {@link PeGtFuelTooltipMixin}, so both hosts show one wording. */
    private static final String PE_FUEL_TOOLTIP_KEY = "pe.fuel.tooltip1";

    /** Appends the line to the information list of the universal chemical fuel engine and the naquadah reactor only. */
    @Inject(method = "getPrimaryDescription", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendFuelLine(CallbackInfoReturnable<String[]> cir) {
        if (!pe$isFuelMachine()) return;
        cir.setReturnValue(pe$withFuelLine(cir.getReturnValue(), StatCollector.translateToLocal(PE_FUEL_TOOLTIP_KEY)));
    }

    /** Whether this machine is one of the two this class was written for; a plain {@code instanceof} on {@code this}. */
    private boolean pe$isFuelMachine() {
        return (Object) this instanceof MTEUniversalChemicalFuelEngine || (Object) this instanceof MTEMultiNqGenerator;
    }

    /** The host's list plus {@code line}, as a new array - the host's cached array is never written to. */
    private static String[] pe$withFuelLine(String[] lines, String line) {
        if (lines == null) return new String[] { line };
        final String[] appended = Arrays.copyOf(lines, lines.length + 1);
        appended[lines.length] = line;
        return appended;
    }
}
