package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.loaders.preload.LoaderMetaTileEntities;
import moze_intel.projecte.integration.gt.GTContent;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The registration hook: runs the ProjectE hatch registration at the end of GregTech's own meta tile entity loader.
 *
 * <p>That is the only point where {@link GTContent#register()} is legal <i>and</i> safe:
 * {@code LoaderMetaTileEntities.run()} is called from {@code GTMod.java:322}, i.e. after
 * {@code LoaderGTBlockFluid.java:724} created {@code GregTechAPI.sBlockMachines} (needed by
 * {@code MetaTileEntity.getStackForm}, {@code MetaTileEntity.java:186-188}), and before
 * {@code GTProxy.java:1065} sets {@code sPostloadStarted}, which would make every MTE constructor throw
 * ({@code CommonMetaTileEntity.java:80-81}).</p>
 *
 * <p>Runs on both sides and is idempotent ({@code GTContent.register()} gates itself); GT not being installed means the
 * class this mixin targets does not exist, the config plugin refuses to apply it, and this class is never loaded.</p>
 *
 * <p><b>Diagnostics.</b> The injected body is wrapped: nothing it throws may reach FML, because FML hands an escaping
 * {@code Throwable} to Log4j, whose {@code ThrowableProxy} resolves the stack frame classes under RFB and replaces the
 * real cause with its own class-loading failure (no {@code Caught exception from <mod>} line, no suspected mod). See
 * {@link PEDiagnostics}: the reason is printed as plain text on {@code System.err} and the start continues.</p>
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
@Mixin(value = LoaderMetaTileEntities.class, remap = false)
public abstract class PeGtInitMixin {

    @Inject(method = "run()V", at = @At("RETURN"), require = 1)
    private void pe$registerHatches(CallbackInfo ci) {
        PEDiagnostics.mark("init.begin");
        try {
            GTContent.register();
        } catch (Throwable t) {
            // Swallowed on purpose: rethrowing would hand this to FML -> Log4j -> ThrowableProxy, which is the path that
            // hides the real cause. A start without hatches beats a start that dies on a log line.
            PEDiagnostics.note("init.register", t);
        }
        PEDiagnostics.mark("init.end");
    }
}
