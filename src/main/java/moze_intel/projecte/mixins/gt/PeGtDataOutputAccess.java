package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import moze_intel.projecte.integration.gt.PeDataOutputList;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataOutput;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/**
 * The read-only bridge of {@link PeDataOutputList}: shadows TecTech's own data output list
 * ({@code protected ArrayList<MTEHatchDataOutput> eOutputData}, {@code TTMultiblockBase.java:135}) so the registration of
 * role 17 can ask the machine whether the port is already in it before it is added a second time
 * ({@code HatchRoles.pe$registerPort}, case {@code PRIVATE_CLOUD}).
 *
 * <p><b>Nothing else.</b> No injection, no field of this mod, no write: the list itself is filled by TecTech's own adder
 * ({@code MTEQuantumComputer.addWirelessDataOutputToMachineList} :500-516), which the block hands a tile view of the port.
 * The interface exists because the field is {@code protected} and this mod lives in another package - the same shape and
 * the same argument as {@code PeGtUncertaintyMixin} and its {@code eUncertainHatches}.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} (this mod's GregTech corner) but declares
 * {@code moze_intel.projecte.mixins.ae2}, the one package the single loaded config ({@code mixins.ProjectE.json},
 * {@code gradle.properties:mixinsPackage}) can reach: GTNHGradle hard codes the manifest attribute {@code MixinConfigs} to
 * {@code "mixins.<modId>.json"} and Mixin resolves an entry of that config's {@code mixins} array by plain string
 * concatenation {@code package + name}. This class is registered in {@code AEMixinPlugin.getMixins()}, the same route as
 * the other {@code PeGt*} mixins of that list.</p>
 */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeGtDataOutputAccess implements PeDataOutputList {

    /** The machine's own output-data list ({@code TTMultiblockBase.java:135}); read only, never written by this mod. */
    @Shadow
    protected ArrayList<MTEHatchDataOutput> eOutputData;

    @Override
    public List<MTEHatchDataOutput> pe$outputData() {
        return eOutputData;
    }
}
