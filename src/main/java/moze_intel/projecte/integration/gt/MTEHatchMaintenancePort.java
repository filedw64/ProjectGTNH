package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchMaintenance;

/**
 * Role 8 of {@link HatchRole}: the host machine's maintenance hatch, in the tier the owning block stands for
 * (configurable / primordial / celestial - the block decides, see {@link #pe$host()}'s two policy getters).
 *
 * <p>A real {@link MTEHatchMaintenance} owned by {@link MTEHatchProjectEBase} and never ticked by GregTech: the host
 * reaches it through {@code mMaintenanceHatches}, which GT types as {@code List<MTEHatchMaintenance>}
 * ({@code MTEMultiBlockBase.java:206}) and fills through {@code instanceof} ({@code addToMachineList} :1971-1978,
 * {@code addMaintenanceToMachineList} :1983-1998, collected for this mod by {@code HatchRoles.pe$attach}), and every read
 * side is a plain cast on the same supertype - {@code checkMaintenance} :643-671 is the only one. A subclass therefore
 * passes all of them without one injected line.</p>
 *
 * <p><b>Auto-repair is supply-free, and that is the wave's specification.</b> The reference block of this line (SNL's
 * {@code CustomMaintenanceHatch}, its {@code onPostTick} :138-141) claims the six tool flags
 * {@code mWrench}/{@code mScrewdriver}/{@code mSoftMallet}/{@code mHardHammer}/{@code mSolderingTool}/{@code mCrowbar}
 * and never asks the parent's supply matching, so its host is repaired for free and never loses efficiency. This port
 * does the same through {@link #pe$claimRepair(boolean)}: the flags are claimed, nothing is consumed, no tool is needed.
 * GT clears them again after every inspection ({@code MTEMultiBlockBase.checkMaintenance} :661-666), so they are claimed
 * again before the next one - the claim hangs off the HEAD of {@code checkMaintenance} (:643) through
 * {@code HatchRoles.pe$claimMaintenance}, i.e. exactly before the read at :646-659.</p>
 *
 * <p><b>Why the claim is not an {@code onPostTick} override here.</b> SNL's hatch is a block in the world, so GregTech
 * ticks it and it can set the flags itself. This port is <b>not</b> a world tile:
 * {@code MTEHatchProjectEBase.pe$attachPort} gives it a stand-in base tile that forwards to the host's, and only the real
 * tile's MTE is ticked ({@code BaseMetaTileEntity} calls {@code mMetaTileEntity.onPostTick}) - which is the owning block,
 * so an {@code onPostTick} override in this class would never run. The host's inspection entry point is the equivalent
 * hook, and a better one: the claim lands in the same pass as the read instead of at an arbitrary point of the tick
 * order, so a machine can never inspect the flags in the window between GT clearing them and the next tick.</p>
 *
 * <p><b>Switched off means "back to GregTech's own semantics", with no leftover claim.</b> While
 * {@link HatchRole#MAINTENANCE} is off, {@link #pe$claimRepair(boolean)} is called with {@code false}, so the six flags are
 * <em>cleared</em> rather than merely not set - a port that claimed them in an earlier pass cannot leave the machine
 * believing it was repaired. {@link #functional()} also gates the two parent entry points
 * ({@link #isRecipeInputEqual(boolean)}, {@link #autoMaintainance()}), which then answer {@code false} without asking the
 * parent: no supply is spent and no flag is set by that route either. The machine is therefore exactly where a stock
 * maintenance hatch without tools or supplies leaves it. The port keeps its place in the list while switched off (the
 * structure must not fall apart when a player flips a switch, see {@link HatchPort}).</p>
 *
 * <p><b>The four supply slots stay unused.</b> The parent's five argument constructor below is still asked for
 * {@code auto = true} - that is what gives the port its four slot inventory and the auto description
 * ({@code MTEHatchMaintenance.getDescription} :97-112) - but the repair no longer comes from there, and nothing fills
 * those slots: the block opens its own GUI, the port is not a tile in the world, and this wave may not touch GUI or
 * networking. The two overrides below therefore keep the parent's body behind the role gate; a later wave that opens a
 * route to those slots should delete the delegation rather than let it spend supplies on a repair that is already free.
 * The slots are also not persisted, which is a fact of GT rather than an omission: nothing in the MTE NBT chain carries a
 * hatch inventory ({@code MTEHatchMaintenance} has no {@code saveNBTData}, {@code MTEHatch}'s :82-96 writes the texture
 * pair, {@code MTEBasicTank}'s :70-78 writes the tank fluid and never calls {@code super}).</p>
 *
 * <p>Nothing else is overridden on purpose: no tool click, no {@code onMaintenancePerformed}. The parent's
 * {@code onMaintenancePerformed} (:236-255) stays GT's own - it plays the repair sound at the host block, which is where
 * the player looks - and both role 8 parameters are read from the block by {@link PEMaintenanceDuration}.</p>
 */
public class MTEHatchMaintenancePort extends MTEHatchMaintenance implements HatchPort {

    /** The block this port belongs to; the role switch and both role 8 parameters are read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchMaintenancePort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The five argument constructor of the parent, MTEHatchMaintenance.java:83-87, with auto = true: the "4 supplies
        // in the slots" hatch (inventory size 4 comes from aAuto, :85) and not the tool-click hatch. The supplies are not
        // used by this port's repair (see the class doc); the flag only buys the slot inventory and the description.
        super("pe.maintenance", aTier, aDescription, new ITexture[0][0][0], true);
        this.pe$host = host;
    }

    /** The owning block; the only source of this port's role switch and of both role 8 parameters. */
    public final MTEHatchProjectEBase pe$host() {
        return pe$host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.MAINTENANCE;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        // Null-safe: the parent constructor sizes mInventory and computes the description before this field exists, and
        // both entry points below can be reached from there in principle (see MTEHatchMufflerPort's class doc for the
        // same construction-order argument).
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.MAINTENANCE);
    }

    // ---------------------------------------------------------------- supply-free repair

    /**
     * Claims - or, with {@code claim == false}, releases - the six tool flags GregTech's inspection reads
     * ({@code MTEMultiBlockBase.checkMaintenance} :646-659).
     *
     * <p>Called from {@code HatchRoles.pe$claimMaintenance} at the HEAD of that inspection, i.e. after GT cleared the flags
     * of the previous pass (:661-666) and before the current one is judged. The release direction matters as much as the
     * claim: a role switched off in the block's GUI must not leave a repair behind that it claimed one pass earlier.</p>
     *
     * <p>Writes six {@code public} fields of the parent and nothing else: no inventory access, no supply check, no {@code mAuto}
     * path, no host call. That is the whole repair of this role, and it is why the port works with no tool and no
     * consumable - the reference block of the line does the same from its own {@code onPostTick}.</p>
     */
    public final void pe$claimRepair(boolean claim) {
        mWrench = claim;
        mScrewdriver = claim;
        mSoftMallet = claim;
        mHardHammer = claim;
        mSolderingTool = claim;
        mCrowbar = claim;
    }

    /**
     * The gate of the parent's supply path: while the role is off the parent is never asked, so the four slots stay as
     * they are and no flag is set by that route (see the class doc). While it is on, this is exactly the parent's answer.
     */
    @Override
    public boolean isRecipeInputEqual(boolean aDecreaseStacksizeBySuccess) {
        if (!functional()) return false;
        return super.isRecipeInputEqual(aDecreaseStacksizeBySuccess);
    }

    /** The host's entry point ({@code MTEMultiBlockBase.checkMaintenance}, :650); gated for the same reason as above. */
    @Override
    public boolean autoMaintainance() {
        if (!functional()) return false;
        return super.autoMaintainance();
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchMaintenancePort(pe$host, mTier, mDescriptionArray);
    }
}
