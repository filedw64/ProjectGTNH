package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.UUID;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.common.misc.WirelessNetworkManager;

/** One lane pays its own energy integral; no longest-duration approximation. */
public final class PeWirelessPrepayment {
    private PeWirelessPrepayment() {}

    public static MTEHatchProjectEBase host(IVoidable machine) {
        final MTEHatchProjectEBase cross = PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE);
        if (cross != null) return cross;
        final MTEHatchProjectEBase parallel = PeBigParallel.hostFor(machine);
        return parallel instanceof MTEHatchPanGalactic
            ? PeBigParallel.moduleHost(machine, HatchRole.COSMIC_ENERGY) : null;
    }

    public static BigInteger cost(long power, int duration) {
        if (power < 0 || duration < 1) throw new IllegalArgumentException("Invalid prepaid recipe");
        return BigInteger.valueOf(power).multiply(BigInteger.valueOf(duration));
    }

    public static boolean withdraw(MTEHatchProjectEBase hatch, BigInteger cost) {
        final UUID owner = hatch.getBaseMetaTileEntity().getOwnerUuid();
        return cost.signum() == 0 || WirelessNetworkManager.addEUToGlobalEnergyMap(owner, cost.negate());
    }

    public static void refund(MTEHatchProjectEBase hatch, BigInteger cost) {
        if (cost.signum() > 0) WirelessNetworkManager.addEUToGlobalEnergyMap(
            hatch.getBaseMetaTileEntity().getOwnerUuid(), cost);
    }
}
