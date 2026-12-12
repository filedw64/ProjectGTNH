package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * The one question a distillation-tower host cannot answer through a flat hatch list: <b>where</b> is its fluid output
 * stored, and which index of it belongs to the position the structure check is looking at right now.
 *
 * <p><b>Why the ordinary route silently voided the fluid.</b> Every host of this family keeps its fluid output
 * <b>per layer</b>, in a {@code List<List<MTEHatchOutput>>} whose only readers are that host's own methods, and none of
 * them reads the inherited flat {@code mOutputHatches} ({@code MTEMultiBlockBase.java:198}):</p>
 * <ul>
 * <li>{@code MTEDistillationTower}: list :118, {@code addLayerOutputHatch} :205-212, {@code getFluidOutputSlots}
 * :215-217, {@code addFluidOutputs} :270-278, {@code canDumpFluidToME} :281-287, layer invariant :252-255, reset
 * :239.</li>
 * <li>bartworks {@code MTEMegaDistillTower}: list :176, adder :207-214, {@code canDumpFluidToME} :401-406,
 * {@code addFluidOutputs} :427-432, {@code getFluidOutputSlots} :436-437, and the top layer collects through the same
 * adder directly (:162).</li>
 * <li>GT++ {@code MTESpargeTower}: list :103, adder :225-239, {@code addFluidOutputs} :292-300,
 * {@code getFluidOutputSlots} :242-243, reset :260.</li>
 * <li>GT++ {@code MTEAdvDistillationTower}: list :71, adder :157-164, {@code addFluidOutputs} :332-346,
 * {@code addOutput} :318-329 - which walks the layer lists <b>only</b> - {@code getFluidOutputSlots} :349-350.</li>
 * </ul>
 * <p>A port written into {@code mOutputHatches} therefore sits in a list nobody asks: the structure forms, the machine
 * runs, the output is dropped. That is the failure this interface closes.</p>
 *
 * <p><b>Why a bridge instead of a field write.</b> The per-layer list is {@code protected}, and its write is not a plain
 * append: each host first grows the outer list up to {@code mHeight} and then appends to index {@code mHeight - 1}, a
 * private counter that only advances inside that host's {@code checkMachine}. Repeating that arithmetic here - plus a
 * {@code @Shadow} of two fields per host - would duplicate a rule that must stay the host's. Instead one small mixin per
 * host implements this interface by calling <b>that host's own adder</b> with a tile view of the port
 * ({@link MTEHatchProjectEBase#pe$portTileView}), so the host's own {@code instanceof} sees a real
 * {@code MTEHatchOutput} (the port is an {@code MTEHatchOutputME}), its own {@code updateTexture} runs, and its own
 * {@code mHeight} decides the index. This mod never writes one of those fields.</p>
 *
 * <p><b>Termination, and zero effect on anyone else.</b> The adder is re-entered once through the view, and the injected
 * body that answers it stops on its first line ({@code HatchRoles.pe$isProjectEHatch(tile)} is {@code false} for a view,
 * whose MTE is the port), so the stock body writes the list. A machine that does not implement this interface has no
 * per-layer list and {@code HatchRoles.pe$registerPort} keeps writing {@code mOutputHatches} for it - the
 * {@code instanceof} on this interface is the only switch, so a host that loses its mixin degrades to the previous
 * (flat) behaviour rather than to a new one.</p>
 */
public interface PeLayeredOutputHatchAdder {

    /**
     * Hands one port to the host's own per-layer output adder.
     *
     * @param portView a tile view whose {@code getMetaTileEntity()} answers with the port, never with the block itself
     * @param casing   the casing texture index the structure check is using
     * @return whatever the host's adder answered: {@code false} means the port did not reach the layer list, and the
     *         caller's structure check must treat the position as a hatch slot the host does not know
     */
    boolean pe$addLayeredOutputHatch(IGregTechTileEntity portView, int casing);
}
