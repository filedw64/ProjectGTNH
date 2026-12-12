package moze_intel.projecte.mixins.ae2;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtnhintergalactic.tile.multi.elevatormodules.TileEntityModuleBase;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;
import moze_intel.projecte.integration.gt.PeCelestialModules;

/**
 * <b>Makes the controller's chamber block visible to a submodule's own structure check, so a module that installs no
 * output block of its own can still pass.</b> One HEAD injection into {@code checkMachine_EM} of the two module
 * families, which calls {@link PeCelestialModules#pe$sharePortsForStructure} - the same share the runtime path does,
 * resolved without the "is this module marked connected by its controller yet" veto.
 *
 * <p><b>What the two families actually test, verified against the reference jar.</b> The two families do not share a
 * rule, so both were read before anything was injected.</p>
 *
 * <p><b>Forge of the Gods ({@code MTEBaseModule}).</b> The "own output is required" test is in
 * {@code MTEBaseModule.checkMachine_EM} ({@code MTEBaseModule.java:300-314}) and it applies to <em>one</em> subclass:
 * {@code if (this instanceof MTEExoticModule) { if (mOutputHatches.isEmpty()) return false; return
 * !mOutputBusses.isEmpty(); }} at :306-311. The melting, plasma and molten modules fall through to {@code return true}
 * at :313 and need no output block at all. So for this family the requirement is a <em>list emptiness</em> test on the
 * module itself, and it runs two lines after the module's own {@code structureCheck_EM} call at :302 - i.e. inside the
 * very method this injection heads, which is why a share performed after the check cannot satisfy it.</p>
 *
 * <p><b>Space elevator ({@code TileEntityModuleBase}).</b> There is no such test in this GT version:
 * {@code TileEntityModuleBase.checkMachine_EM} ({@code TileEntityModuleBase.java:323-327}) is {@code fixAllIssues();}
 * plus {@code return structureCheck_EM(STRUCTURE_PIECE_MAIN, 0, 1, 0);} and nothing else, and none of the five module
 * subclasses adds an output requirement - {@code TileEntityModuleMiner.checkMachine_EM} (:995-1012) only regenerates
 * its ore configuration and resolves its asteroid outpost project, and {@code TileEntityModulePump.checkMachine_EM}
 * (:189-202) only <em>reads</em> {@code mOutputHatches} to set {@code hasMeOutputHatch}. What the pump reads is
 * therefore the reason this family is still patched: {@code hasMeOutputHatch} (:192-199) decides whether its recipe
 * path searches the module's own hatches for a locked-fluid target or sends the fluid elsewhere
 * ({@code TileEntityModulePump.java:138-153}), so a chamber port that only arrives one tick later would leave the
 * first check - and {@code fixAllIssues()} with it - looking at a shorter list than the machine really has. The
 * injection makes both families see the same list at the same moment; it removes no requirement, because this family
 * has none to remove.</p>
 *
 * <p><b>Why heading the method is early enough.</b> Both callers of {@code checkMachine} empty the hatch lists
 * <em>before</em> the check, never after: GregTech's {@code MTEMultiBlockBase.checkStructure(boolean,
 * IGregTechTileEntity)} calls {@code clearHatches()} at :509 and only then {@code checkMachine(...)} at :511, and
 * TecTech's {@code TTMultiblockBase.onPostTick} calls {@code clearHatches_EM()} at :963 and then
 * {@code mMachine = checkMachine(...)} at :969. {@code TTMultiblockBase.clearHatches_EM} (:1120-1125) is also where
 * {@code PeGtTTHatchRoleMixin} (:100-105) drops this mod's shared set. A write at the head of
 * {@code checkMachine_EM} therefore lands in empty lists and survives until the next clear - which is exactly one
 * structure-check cycle. The structure definition that runs inside the method only appends
 * ({@code MTEBaseModule.java:595-598} and {@code TileEntityModuleBase.java:78-85} both collect their slots through
 * {@code GTStructureUtility.ofHatchAdderOptional}), so the two writes add up instead of overwriting each other.</p>
 *
 * <p><b>Order of the list, and why it is acceptable.</b> The chamber block is added first and the module's own output
 * bus, if the player installed one, is appended by the structure check afterwards. GregTech walks
 * {@code mOutputBusses} in list order ({@code MTEMultiBlockBase.addOutput(ItemStack)} :1592-1613 hands
 * {@code filterValidMTEs(mOutputBusses)} to {@code dumpItem} at :1596-1598), so the chamber - an
 * {@code MTEHatchOutputBus} since {@code MTEHatchProjectEBase} extends it (:131) - is offered the stack first and a
 * module that also has its own bus keeps it as the fallback for anything the ME route refuses. That is the intended
 * reading of "the controller's ME output serves this module": the block the player explicitly pointed at the network
 * is asked first, and nothing is lost, because GT's own loop moves on to the next bus when one refuses.</p>
 *
 * <p><b>What is deliberately not done.</b> No {@code isServerSide} test here: both callers guard it themselves
 * ({@code MTEMultiBlockBase}:506, {@code TTMultiblockBase}:954), so the injected body can only ever run on the server
 * thread that owns those lists. No structure-string edit: neither family's shape demands a minimum output count - both
 * hatch elements are the optional adder, so the slot is a hint and never a requirement, and a player may leave casing
 * in it. No second target: the exotic module is not patched itself, it inherits this injection through
 * {@code MTEBaseModule}, which is the one place the requirement lives.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the
 * package the single loaded config ({@code mixins.ProjectE.json}, {@code gradle.properties:mixinsPackage}) reaches;
 * see {@code PeGtTTHatchRoleMixin} for the reason. It is registered by name in {@code AEMixinPlugin.getMixins()},
 * next to {@code PeGtCelestialConnectionMixin}, which targets the same two classes for the runtime half of this
 * feature.</p>
 */
@Mixin(value = { MTEBaseModule.class, TileEntityModuleBase.class }, remap = false)
public abstract class PeGtTTCelestialParentPortsMixin {

    /**
     * Runs before the body of either family's own check, so the controller's chamber block and its registered ports are
     * in the module's GregTech lists while that body decides what it requires - the exotic module's
     * {@code mOutputHatches}/{@code mOutputBusses} test ({@code MTEBaseModule.java:306-311}) and the pump's
     * {@code hasMeOutputHatch} read ({@code TileEntityModulePump.java:192-199}).
     *
     * <p>Both targets declare the method with the same descriptor, verified with
     * {@code javap -p -classpath GT5-Unofficial-...-dev.jar}: {@code public boolean
     * checkMachine_EM(gregtech.api.interfaces.tileentity.IGregTechTileEntity, net.minecraft.item.ItemStack)} on each,
     * so one injection string serves both. {@code require = 1} makes a GT or TecTech rename fail loudly at load
     * instead of silently dropping the share.</p>
     */
    @Inject(
        method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At("HEAD"),
        require = 1)
    private void pe$sharePortsForStructure(IGregTechTileEntity tile, ItemStack stack,
        CallbackInfoReturnable<Boolean> callback) {
        // The one cast every mixin of this family makes: the injected method's owner is an MTEMultiBlockBase by its
        // own declaration (TTMultiblockBase extends it), so no test is needed and none would be meaningful.
        PeCelestialModules.pe$sharePortsForStructure((MTEMultiBlockBase) (Object) this);
    }
}
