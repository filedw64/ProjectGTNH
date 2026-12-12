package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The reusable structure whitelist template: makes GT's structure check accept the ProjectE block on a hatch slot of a
 * family it does not inherit from.
 *
 * <p>Target: {@code gregtech/api/enums/HatchElement.java:99-132}, the {@code mteClasses()} list every structure element
 * of that role is built from. {@code HatchElementBuilder.java:175-176} tests it with
 * {@code clazz.isInstance(mte)}, i.e. a subclass passes without help - which is why wave 1 needs nothing from this
 * class - but a hatch of another family does not, and that is exactly what waves 3/4 need.</p>
 *
 * <p>The list is derived from the role table ({@code HatchRoles.pe$whitelistFor}): a class is added only to the element
 * of a role that is actually implemented, so in wave 1 the injected method returns the untouched list for every enum
 * constant and is a no-op for every other mod's block.</p>
 *
 * <p><b>Diagnostics.</b> Whole body under a mark/catch pair (see {@link PEDiagnostics}), because this is the one injected
 * method that resolves a block class of this mod: {@code HatchRoles.pe$whitelistFor} answers
 * {@code MTEHatchProjectEBase.class}, and a class literal that cannot be loaded surfaces right here - as the last link
 * before GregTech would have to deal with it. The {@code whitelistFor.begin}/{@code .end} pair brackets exactly that
 * call, so a begin without an end names it without any stack frame being touched.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> GTNHGradle
 * hard codes the jar manifest attribute {@code MixinConfigs} to the single value {@code "mixins.<modId>.json"}
 * ({@code ToolchainModule.java}, the {@code props.usesMixins} branch), and Mixin resolves an entry of that config's
 * {@code mixins} array by plain string concatenation {@code package + name}
 * ({@code MixinConfig#prepareMixins}: {@code String fqMixinClass = this.mixinPackage + mixinClass}). A second config
 * file is therefore never loaded, and the only package the one loaded config can reach is
 * {@code moze_intel.projecte.mixins.ae2} (the {@code package} of {@code mixins.ProjectE.json}, which must stay in sync
 * with {@code gradle.properties:mixinsPackage}). The class is declared in that package so it is actually applied; the
 * file lives in the {@code mixins/gt} tree because that is this mod's GregTech corner. Moving the file into
 * {@code mixins/ae2/} would make directory and package agree without touching a single line - it is only left here
 * until the coordinator decides which side to move.
 */
@Mixin(value = HatchElement.class, remap = false)
public abstract class PeGtHatchElementMixin {

    @Inject(method = "mteClasses()Ljava/util/List;", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$allowSuperHatch(CallbackInfoReturnable<List<? extends Class<? extends IMetaTileEntity>>> cir) {
        PEDiagnostics.mark("mteClasses.begin");
        try {
            PEDiagnostics.mark("mteClasses.whitelistFor.begin");
            final List<Class<? extends IMetaTileEntity>> extra = HatchRoles
                .pe$whitelistFor((HatchElement) (Object) this);
            PEDiagnostics.mark("mteClasses.whitelistFor.end");
            if (!extra.isEmpty()) {
                final List<Class<? extends IMetaTileEntity>> classes = new ArrayList<>(cir.getReturnValue());
                classes.addAll(extra);
                cir.setReturnValue(classes);
            }
        } catch (Throwable t) {
            // Untouched callback: GregTech then checks the stock list, which is the answer it gives without this mod.
            PEDiagnostics.note("mteClasses", t);
        }
        PEDiagnostics.mark("mteClasses.end");
    }
}
