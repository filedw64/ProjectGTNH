package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.misc.WirelessNetworkManager;
import gtnhintergalactic.tile.multi.elevatormodules.TileEntityModuleBase;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;

/**
 * Role 22 ({@link HatchRole#COSMIC_ENERGY}) on a TecTech machine: the EU a {@code TTMultiblockBase} machine or submodule
 * spends is taken from the wireless network of the block's owner, at the one method every TT machine really drains
 * through.
 *
 * <p><b>Why the two existing withdrawal hooks cannot reach a TT machine.</b> {@code PeGtCosmicEnergyMixin} cancels
 * {@code MTEMultiBlockBase.drainEnergyInput(J)Z} and {@code PeGtExtendedCosmicEnergyMixin} cancels
 * {@code MTEExtendedPowerMultiBlockBase.drainEnergyInput(J)Z}, but {@code TTMultiblockBase.java:1466-1470} declares that
 * one-argument method {@code final} and forwards it to {@code drainEnergyInput_EM(0, eu, 1)}
 * ({@code TTMultiblockBase.java:1472-1505}), and every TT machine inherits that final body
 * ({@code TTMultiblockBase.java:111}: {@code public abstract class TTMultiblockBase extends
 * MTEExtendedPowerMultiBlockBase<TTMultiblockBase>}). Neither of the two existing bodies can execute for a TT machine,
 * which is precisely why the role was decorative there; this class hooks the overload TecTech itself kept open.</p>
 *
 * <p><b>The injection point, verified against GT5-Unofficial-5.09.51.482-sources.jar.</b> A scan of every {@code .java}
 * entry under {@code tectech/} and {@code gtnhintergalactic/} finds exactly three declarations of
 * {@code boolean drainEnergyInput(long EUtEffective, long Amperes)}; two of them are targets of this class:
 * <ul>
 * <li>{@code TTMultiblockBase.java:1507-1527} - the buffer drain of every TT machine that does not override it;</li>
 * <li>{@code TileEntityModuleBase.java:187-203} ({@code public abstract class TileEntityModuleBase extends
 * TTMultiblockBase}, :39) - the space-elevator module family, which spends from the module's own buffer.</li>
 * </ul>
 * The caller is {@code TTMultiblockBase.energyFlowOnRunningTick} (:1376-1389), i.e. the running-tick payment of a machine
 * on TT's regular (non-{@code _EM}) flow, which is the flow the elevator modules use. The base declaration only reaches
 * machines that do not override it, which is exactly the set left over once the family below is excluded.</p>
 *
 * <p><b>Why the godforge module family is deliberately not a target.</b> The third declaration is
 * {@code MTEBaseModule.java:122-133}: {@code @Override} at :122 on a class that extends {@code TTMultiblockBase} (:68),
 * so leaving it out of {@code targets} hands the family straight back to that native body - a mixin applies to a
 * declaration in the target class only, never to more specific overrides. It has to stay out, because that body already
 * pays through the same ledger ({@code return addEUToGlobalEnergyMap(userUUID, EU_drain);} at :131, static import at
 * {@code MTEBaseModule.java:5} of {@code gregtech.common.misc.WirelessNetworkManager}): row 22 changes nothing for a
 * module of the forge, and this mod must not get a second opinion about which account is charged - the block owner's UUID
 * against the module's {@code userUUID}. The space elevator family is the one that gains the feature: a module there pays
 * only from its own buffer, which is what a cosmic-energy hatch is for.</p>
 *
 * <p><b>The amount is already known here, so the charge is exact rather than estimated.</b> Both target bodies begin from
 * the same product {@code EUtEffective * Amperes} and spend its magnitude ({@code TTMultiblockBase:1515-1517} and
 * {@code TileEntityModuleBase:193-195} normalise the sign the same way; the excluded godforge body does the same at
 * {@code MTEBaseModule:128-130}), so paying that
 * product from the ledger at HEAD and answering {@code true} lands in exactly the place the machine's own body would have
 * paid from its buffer - and leaves the buffer untouched, which is the point of the role. The ledger call is
 * {@code WirelessNetworkManager.addEUToGlobalEnergyMap(UUID, long)}
 * ({@code gregtech/common/misc/WirelessNetworkManager.java:54}, the 2.8.4 team ledger every other role of this line uses,
 * see {@code PeGtCosmicEnergyMixin:53-54}); the negative amount is the "spend" direction that method takes.</p>
 *
 * <p><b>The guard is the first statement, and a machine without the role never reaches this body's work.</b>
 * {@code PeBigParallel.moduleHost(machine, HatchRole.COSMIC_ENERGY)} is the same lookup the other cosmic-energy mixins
 * make - a block physically in the machine first ({@code PeBigParallel.localModuleHost}), then the controller's block
 * inherited through {@code PeCelestialModules.inheritedHost} - and a {@code null} answer returns before any arithmetic,
 * before the ledger is touched and before the return value is set, so the machine's own body runs untouched.</p>
 *
 * <p><b>No double withdrawal with the existing hooks.</b> The two earlier mixins sit on methods a TT machine cannot
 * execute (see above), and this one sits on a method neither of them touches, so at most one body pays for one drain.</p>
 *
 * <p><b>What is deliberately left out.</b> {@code TTMultiblockBase.drainEnergyInput_EM(long, long, long)} (:1472-1505) is
 * a second, signed-flow path used by {@code energyFlowOnRunningTick_EM} (:1360-1374) and by the final one-argument method
 * (:1469). Neither module family overrides it, no source under the godforge or elevator-module trees calls it, and one
 * mixin class carries exactly one target set, so that path is not half-patched: a TT machine flowing through {@code _EM}
 * keeps its own semantics.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> The same GTNHGradle
 * constraint as every other file of this tree (see {@code PeGtProcessingLogicMixin}'s class doc): the jar manifest names
 * one config and that config's {@code package} is this one, so this class is contributed by
 * {@code AEMixinPlugin.getMixins()} instead of the config's frozen {@code mixins} array. The string targets follow
 * {@code PeGtCelestialParentMixin} / {@code PeGtCelestialConnectionMixin}, which name the same TT and Intergalactic classes
 * the same way.</p>
 */
@Mixin(value = { TTMultiblockBase.class, TileEntityModuleBase.class }, remap = false)
public abstract class PeGtTTCosmicEnergyMixin {

    /**
     * Pays this machine's EU from the owner's wireless network while role 22 is reachable, and leaves the answer to the
     * machine itself otherwise (see the class doc).
     */
    @Inject(method = "drainEnergyInput(JJ)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$withdraw(long EUtEffective, long Amperes, CallbackInfoReturnable<Boolean> result) {
        final MTEHatchProjectEBase hatch = PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this,
            HatchRole.COSMIC_ENERGY);
        if (hatch == null) return;
        final long used = EUtEffective * Amperes;
        // Both target bodies answer true for a zero amount before touching anything (TTMultiblockBase:1474-1476,
        // TileEntityModuleBase:190-192), and a zero drain must not cost a ledger write either.
        if (used == 0L) {
            result.setReturnValue(true);
            return;
        }
        // Every target body spends the magnitude of the product; -Math.abs keeps that direction, so this hook can never
        // turn a drain into a refund, not even at Long.MIN_VALUE.
        result.setReturnValue(
            WirelessNetworkManager.addEUToGlobalEnergyMap(hatch.getBaseMetaTileEntity().getOwnerUuid(), -Math.abs(used)));
    }
}
