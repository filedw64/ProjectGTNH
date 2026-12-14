package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC} of {@link MTEHatchProjectEBase}: the pan-galactic block's <b>star crushing
 * offering bus</b> - 64 plain item slots a player fills with meteor focus items so the falling-tower ritual can be fed
 * without laying one {@code EntityItem} on the master stone per meteor.
 *
 * <p><b>A real hatch, modelled on {@link MTEHatchBloodInputPort}.</b> Same base ({@code MTEHatchInputBus}), same
 * constructor shape, same region API and the same owner-attach idiom: the port holds its block, is created lazily by it
 * ({@link MTEHatchProjectEBase#pe$starInputPort()}) and answers {@link #functional()} from the block's own role switch, so
 * a port whose role is off keeps its place and does nothing ({@link HatchPort}). The two classes are siblings rather than
 * one subclass of the other because the roles are disjoint (a block carries one of the two rows) and each row names its
 * own inventory, which is what makes a save readable in a debug log.</p>
 *
 * <p><b>Why the slot count is a constructor argument and not a tier formula.</b> The parent points its circuit slot at
 * {@code getSlots(mTier)} and sorts an input bus by compacting it into the first slots ({@code MTEHatchInputBus}); both
 * juggle a count this class does not want to inherit, exactly as the manual port and the blood input port record.
 * {@code disableSort} is off for that reason and {@link #getCircuitSlot()} points one past the region.</p>
 *
 * <p><b>Why it is not in {@code mInputBusses}.</b> The role is detached ({@code MTEHatchProjectEBase#pe$detached}): its
 * host is a BloodMagic ritual master stone and not a GregTech machine, so no structure check ever collects this port and
 * {@code HatchRoles.pe$registerPort} has no case for it. {@code PeStarCrushingBlood#pe$busPass} reads the slots off this
 * object directly; nothing else drives it.</p>
 *
 * <p><b>Its inventory is the block's to save.</b> A child MTE is not a world tile, so nothing in the base tile's own NBT
 * chain would ever write these slots: {@code MTEHatchProjectEBase#writeToNBT} stores them under
 * {@code MTEHatchProjectEBase#NBT_STAR_INPUT} and the load side recreates this port when that key is present.</p>
 */
public class MTEHatchStarInputPort extends MTEHatchInputBus implements HatchPort {

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;

    public MTEHatchStarInputPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // 与 MTEHatchBloodInputPort 同一个父类构造：库存恰好就是这一段区域，所以传的是槽位数，不是 getSlots(tier)。
        super("pe.star_input." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        // 输入总线排序会把物品压到最前面的槽位，那会把这一段区域的绝对下标打乱。
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.STAR_CRUSHING_PAN_GALACTIC;
    }

    /** A port whose row is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.STAR_CRUSHING_PAN_GALACTIC);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchStarInputPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the region

    /** First absolute slot of the region; always 0, spelled out so the formula reads as one piece. */
    public int pe$regionStart() {
        return 0;
    }

    /** Size of the region, i.e. how many offerings one full bus can hold. */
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
