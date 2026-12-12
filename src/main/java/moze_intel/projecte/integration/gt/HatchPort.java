package moze_intel.projecte.integration.gt;

import gregtech.api.metatileentity.MetaTileEntity;

/**
 * What a port MTE has to answer so the host can be told about it: which role of {@link HatchRole} it fills, and whether
 * that role is currently switched on.
 *
 * <p>A port is a real {@code MTEHatch*} subclass (see {@link MTEHatchProjectEBase#pe$attachPort}), because GT's hatch
 * lists are typed to concrete families and the host reads them with plain casts; the interface only carries the two
 * answers GT itself has no concept of. Wave 3 adds the first implementation next to the base class.</p>
 */
public interface HatchPort {

    HatchRole role();

    /**
     * {@code false} when the role is switched off in the block GUI: the port stays registered in the host list (so the
     * structure holds) but every functional method - supply, output, bookkeeping - must short-circuit.
     */
    boolean functional();
}
