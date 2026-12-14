package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * Role 41 of {@link HatchRole}: the red matter block's <b>BloodMagic input</b> - 64 plain item slots an altar can be fed
 * from, on the same block that plays every other role of the line.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchManualInputPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape and the same owner-attach idiom: the port holds this block, is created lazily by the block
 * ({@link MTEHatchProjectEBase#pe$bloodInputPort()}) and answers {@link #functional()} from the block's own role switch, so
 * a port whose role is off keeps its place and does nothing ({@link HatchPort}).</p>
 *
 * <p><b>Why the slot count is a constructor argument and not a tier formula.</b> The parent points its circuit slot at
 * {@code getSlots(mTier)} and sorts an input bus by compacting it into the first slots
 * ({@code MTEHatchInputBus}); both juggle a count this class does not want to inherit, exactly as the manual port
 * records. {@code disableSort} is off for that reason and {@link #getCircuitSlot()} points one past the region.</p>
 *
 * <p><b>Why it is not in {@code mInputBusses}.</b> The role is detached ({@code MTEHatchProjectEBase#pe$detached}): it
 * belongs to a private Target ({@link HatchRole.Target#PRIVATE_BLOOD_ALTAR}) whose host is a BloodMagic altar tile and not
 * a GregTech machine, so no structure check ever collects this port and {@code HatchRoles.pe$registerPort} has no case for
 * it. Phase 2 reads the slots off this object directly; until then the class is a hatch with slots and no drive logic.</p>
 */
public class MTEHatchBloodInputPort extends MTEHatchInputBus implements HatchPort {

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;

    public MTEHatchBloodInputPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // 与 MTEHatchManualInputPort 同一个父类构造：库存恰好就是这一段区域，所以传的是槽位数，不是 getSlots(tier)。
        super("pe.blood_input." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        // 输入总线排序会把物品压到最前面的槽位，那会把这一段区域的绝对下标打乱。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.ALTAR_OVERCLOCK_RED_MATTER;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.ALTAR_OVERCLOCK_RED_MATTER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchBloodInputPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the region

    /** First absolute slot of the region; always 0, spelled out so the formula reads as one piece. */
    public int pe$regionStart() {
        return 0;
    }

    /** Size of the region, i.e. how many stacks the altar can be fed from. */
    public int pe$regionSize() {
        return pe$slotCount;
    }

    public final int pe$slotCount() {
        return pe$slotCount;
    }

    /**
     * One past the last slot: the parent points this at {@code getSlots(mTier)}, which would turn a real slot of this
     * region into a ghost circuit slot ({@code MTEHatchInputBus}).
     */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount;
    }
}
