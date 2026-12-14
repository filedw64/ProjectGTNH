package moze_intel.projecte.integration.gt;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import tectech.thing.metaTileEntity.hatch.MTEHatchCreativeUncertainty;
import tectech.thing.metaTileEntity.hatch.MTEHatchUncertainty;

/**
 * Role 9 of {@link HatchRole}: the <b>uncertainty resolution hatch</b> of TecTech's quantum computer
 * ({@code MTEQuantumComputer.java:73}).
 *
 * <p><b>Why a subclass of the family.</b> The host keeps one list of this family -
 * {@code protected ArrayList<MTEHatchUncertainty> eUncertainHatches} ({@code TTMultiblockBase.java:129}) - fills it from one
 * place only, {@code public final addUncertainToMachineList} ({@code TTMultiblockBase.java:1895-1909}, the
 * {@code instanceof MTEHatchUncertainty} at :1903), and reads it with plain casts: the per-pass
 * {@code eCertainStatus = uncertainty.update(eCertainMode)} ({@code TTMultiblockBase.java:872-874}), the deactivation of
 * every parser before a structure check (:1130-1143) and its reactivation when the machine forms (:1160-1164). A subclass of
 * {@link MTEHatchUncertainty} passes every one of them, so nothing in TecTech has to be told this mod exists - the same
 * argument as every other port of this line.</p>
 *
 * <p><b>Which parent, and why not the plain one.</b> The parent is
 * {@link MTEHatchCreativeUncertainty}, the debug block of the same family ({@code MachineLoader.java:2519}, lang keys
 * {@code gt.blockmachines.debug.tt.certain.desc.0/1}: "Feeling certain, for sure"). Two facts decide it:</p>
 * <ul>
 * <li><b>The plain parent cannot be driven without its window.</b> {@code MTEHatchUncertainty} randomizes its 4x4 mass
 * matrix in {@code regenerate()} ({@code MTEHatchUncertainty.java:212-216}) and expects the player to swap cells until every
 * {@code balanceCheck} (:204-210) passes - that is the whole content of its GUI ({@code addUIWidgets}). A port is not a world
 * tile: GregTech ticks and opens only the block's own MTE, so that window can never be opened for it and a random matrix would
 * leave the host with an unsolvable puzzle, i.e. a permanently "uncertain" machine.</li>
 * <li><b>The debug parent is certain by construction.</b> Its {@code regenerate()} is a no-op
 * ({@code MTEHatchCreativeUncertainty.java:40-42}), so the matrix keeps the all-500 initializer it inherits
 * ({@code MTEHatchUncertainty.java:55-56}). Equal masses make every {@code balanceCheck} true (:204-210), so
 * {@code compute()} (:218) answers {@code 0} in every mode, and {@code update(int)} (:315-327) hands that {@code 0} to the host
 * on its first call. The host reads {@code eCertainStatus} ({@code TTMultiblockBase.java:1086}, :1352,
 * {@code MTEQuantumComputer.java:304}) and needs exactly that {@code 0} to compute at all.</li>
 * </ul>
 * <p>Nothing else of the family is overridden: the debug parent's own {@code onPostTick}
 * ({@code MTEHatchCreativeUncertainty.java:45-56}) never runs for a port (a port is not a world tile and is never ticked), and
 * it does not have to - it only repeats the {@code 0} the matrix already implies.</p>
 *
 * <p><b>The role switch is the answer gate.</b> A registered but switched-off role keeps its place in
 * {@code eUncertainHatches} (the structure must not fall apart when a player flips a switch, {@link HatchPort#functional()}) and
 * reports {@code (byte) 0xFF} - the parent's own "all eight lines invalid" default
 * ({@code MTEHatchUncertainty.java:57}, {@code 0b11111111}) - instead of the certain {@code 0}. The host's
 * {@code eCertainStatus == 0} test ({@code MTEQuantumComputer.java:304}) then answers exactly as it does next to a stock hatch
 * nobody has solved: no computation. No field is touched on the way, so switching the role back on restores the {@code 0} at
 * the next recipe check, with no tick and no rescan.</p>
 *
 * <p><b>No configuration surface in this wave.</b> The debug parent has no window of its own beyond the inherited one, and its
 * matrix is fixed: the role needs no player input at all - switch it on and the host is certain. What a player "puts in" is
 * therefore nothing, and that matches the semantics of the parent this port extends. (A future wave that wants the plain
 * puzzle would need a port-side editor for {@link #matrix} - the field is public in the parent - and would then switch this
 * class to {@link MTEHatchUncertainty} as its parent.)</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path saves it. The block writes
 * this port into its own compound ({@link MTEHatchProjectEBase#NBT_UNCERTAINTY}) through {@link #pe$writeToNBT}, using the
 * parent's own keys and shapes ({@code MTEHatchUncertainty.saveNBTData} :135-145 / {@code loadNBTData} :148-157) so a saved
 * matrix, the selected cell, the mode and the last computed status come back unchanged.</p>
 */
public class MTEHatchUncertaintyPort extends MTEHatchCreativeUncertainty implements HatchPort {

    /** Key of the selected matrix cell, the parent's own name ({@code MTEHatchUncertainty.java:137}). */
    public static final String NBT_SELECTION = "mSel";
    /** Key of the mode, i.e. which lines the host compares ({@code MTEHatchUncertainty.java:138}). */
    public static final String NBT_MODE = "mMode";
    /** Key of the last computed status, one invalid line per bit ({@code MTEHatchUncertainty.java:139}). */
    public static final String NBT_STATUS = "mStatus";
    /** Key of the 4x4 mass matrix, sixteen shorts named {@code "0"}..{@code "15"} ({@code MTEHatchUncertainty.java:140-144}). */
    public static final String NBT_MATRIX = "mMat";

    /** The parent's initial status: all eight lines invalid ({@code MTEHatchUncertainty.java:57}, {@code 0b11111111}). */
    public static final byte PE_UNCERTAIN = (byte) 0xFF;

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchUncertaintyPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the family (MTEHatchCreativeUncertainty.java:18-20): no meta tile id is registered for a
        // block that is never placed, and the parent fixes the inventory at zero slots (it is not an inventory hatch).
        super("pe.uncertainty", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.UNCERTAINTY_PARSER;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.UNCERTAINTY_PARSER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchUncertaintyPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * The one question the host asks this hatch
     * ({@code TTMultiblockBase.java:872-874} calls it once per recipe check and stores the answer in
     * {@code eCertainStatus}), answered without touching a field:
     * <ul>
     * <li>role on: the parent's answer, i.e. {@code 0} for the all-500 matrix of the debug parent (see the class doc);</li>
     * <li>role off: {@link #PE_UNCERTAIN}, the parent's own "every line invalid" value, so the host computes nothing
     * ({@code MTEQuantumComputer.java:304}).</li>
     * </ul>
     */
    @Override
    public byte update(int newMode) {
        if (!functional()) return PE_UNCERTAIN;
        return super.update(newMode);
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /**
     * Writes the parent's four persisted keys into the compound the host hands this method, in the parent's own shapes - see
     * {@code MTEHatchUncertainty.saveNBTData} (:135-145). The parent's {@code super.saveNBTData} is not chained: it would write
     * the texture page/index of a block that is never rendered.
     */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        aNBT.setByte(NBT_SELECTION, selection);
        aNBT.setByte(NBT_MODE, mode);
        aNBT.setByte(NBT_STATUS, status);
        final NBTTagCompound matrixTag = new NBTTagCompound();
        for (int i = 0; i < matrix.length; i++) {
            matrixTag.setShort(Integer.toString(i), matrix[i]);
        }
        aNBT.setTag(NBT_MATRIX, matrixTag);
    }

    /**
     * Reads it back ({@code MTEHatchUncertainty.loadNBTData} :148-157). A tag without a matrix keeps the matrix this port was
     * constructed with, instead of overwriting it with sixteen zeros: the initializer of the debug parent is the state that
     * answers "certain", and a missing key must not silently mean "sixteen zero masses".
     */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        selection = aNBT.getByte(NBT_SELECTION);
        mode = aNBT.getByte(NBT_MODE);
        status = aNBT.getByte(NBT_STATUS);
        if (!aNBT.hasKey(NBT_MATRIX)) return;
        final NBTTagCompound matrixTag = aNBT.getCompoundTag(NBT_MATRIX);
        for (int i = 0; i < matrix.length; i++) {
            matrix[i] = matrixTag.getShort(Integer.toString(i));
        }
    }
}
