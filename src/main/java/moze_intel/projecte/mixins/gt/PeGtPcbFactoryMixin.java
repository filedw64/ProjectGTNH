package moze_intel.projecte.mixins.ae2;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchNanite;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEPCBFactory;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PePcbGrants;
import moze_intel.projecte.integration.gt.PePcbHost;
import moze_intel.projecte.integration.gt.PePcbState;
import moze_intel.projecte.integration.gt.PePcbUpgrade;

/**
 * <b>The PCB factory side of a grant: three seams into {@code MTEPCBFactory}, and not one line of its logic copied.</b>
 * A grant is "this piece of the structure is paid for", so the machine only has to stop asking for that piece - which is
 * what the {@code @Redirect} below does, at the one place it asks.
 *
 * <p><b>Why the structure is skipped at the call and not in {@code checkMachine}.</b> {@code checkMachine}
 * ({@code MTEPCBFactory.java:491-571}) decides in which order and under which conditions a piece is asked for: tier one
 * before tier two, the two overclock pieces only in their {@code TIER1 xor TIER2} form, and the maintenance and energy
 * hatches afterwards for every tier. Reproducing any of that here would fork a machine this mod does not own. The redirect
 * is handed the piece's own name, so it answers one question - "is this shape paid for" - and the host keeps every branch
 * it had. A piece that is not paid for is handed to the real {@code checkPiece} unchanged, i.e. the stock check runs.</p>
 *
 * <p><b>What a skipped piece leaves unset, and therefore has to be set here.</b> {@code mBioUpgrade}, {@code mOCTier1} and
 * {@code mOCTier2} are the machine's own switches for the three upgrade rows: a row the player never bought leaves them
 * alone, so a skipped piece would leave them false and the machine would refuse the very recipes the grant paid for. They
 * are written from the grants at the head of the check, and written again after a replayed piece, because that replay is
 * what makes the grants readable at all - its hatch adders are what attach the blocks to this machine.
 * {@code mTier} and {@code mUpgradesInstalled} are <b>not</b> touched: the original body still advances both for the
 * pieces it believes it checked, and advancing them twice is what would make a two-upgrade machine count four.</p>
 *
 * <p><b>For a later reader: the three switches are not written by the structure walk here.</b>
 * {@code GTStructureUtility.withChannel} hands its setter through untouched on the {@code check} path
 * ({@code StructureUtility.java:2773-2778} of the pinned StructureLib), so the only writers of those fields are the
 * machine's own NBT load, its client event and its GUI toggles. The ordering above is about reading the mask the replay
 * has just changed, not about a walk overwriting anything.</p>
 *
 * <p><b>There is no tier gate.</b> An earlier revision refused a machine whose {@code mSetTier} exceeded
 * {@code PePcbState#level}, and that refused correct machines: the bio row and the two coolant rows are orthogonal to the
 * shell tiers, so a mask holding only one of those read as "level 1" however complete the structure was. It was also
 * unnecessary - an un-granted piece falls through to the real {@code checkPiece} below and fails on its own - so a grant
 * that does not cover the tier set in the GUI now fails forming through the stock check alone. With no grant at all every
 * {@code has} test is false and the hook writes nothing, so such a factory behaves exactly as GregTech wrote it.</p>
 *
 * <p><b>The coolant draw.</b> {@code onRunningTick} ({@code MTEPCBFactory.java:650-670}) asks the coolant hatch for ten
 * units of distilled water or super coolant every twenty ticks. A granted coolant row removes that draw - the structure it
 * replaced was the tower that produced it - and nothing else: the overclock figures stay the machine's own
 * ({@code createProcessingLogic} / {@code createOverclockCalculator} are untouched), which is why this file has no hook of
 * their own. The hatch's own presence check inside the two branches is deliberately kept, and on a granted row it is
 * answered by the machine's first fluid input hatch ({@link #pe$coolantHatch}): the grant removes the draw, not the
 * hatch.</p>
 *
 * <p><b>A tier 3 factory keeps its 7x7 base, and the machine finds its hatches there again.</b> The tier 3 shape carries
 * a hatch ring of its own on its last slice (element {@code 'J'}, {@code MTEPCBFactory.java:274-287}), and a skipped shape
 * runs none of those adders: no input hatch, output bus, input bus, energy hatch or maintenance hatch is registered, so the
 * tail of {@code checkMachine} refuses the machine on its own terms ({@code mMaintenanceHatches.size() != 1}, {@code :562};
 * {@code checkExoticAndNormalEnergyHatches()}, {@code :566}) - which is also why a granted coolant row has no hatch to
 * substitute ({@link #pe$coolantHatch}). The one shape of this factory that hangs those same blocks on the 7x7 footprint is
 * the tier 1 base (element {@code 'P'}, {@code :298-311}), so the head of the check replays it once, before the mask the
 * rest of the check runs on is finalised: {@link #pe$replayBaseForGrants}. A player who did not keep that base gets no
 * hatches and keeps GregTech's own failure.
 *
 * <p><b>Why the replay is not unconditional.</b> A factory of plain GregTech must never have a base replayed under it. An
 * old 7x7 base left standing under a tier 3 tower would hand that machine hatches it never had - enough, for one of them,
 * to make {@code mMaintenanceHatches.size() != 1} fail on a structure GregTech alone would have accepted. So the replay
 * runs only for a machine this mod holds a {@link PePcbUpgrade#TIER3} grant for, or for one that saw a grant before and has
 * not attached a single block yet - {@link #pe$pcbGrantSeen}, persisted because a world reload is exactly the case that
 * empties the registry without the machine ever forming. A factory with no grant never replays, never writes that key and
 * behaves exactly as GregTech wrote it.</p>
 *
 * <p><b>Why this file sits in {@code mixins/ae2}.</b> The jar manifest names one mixin config whose package is
 * {@code moze_intel.projecte.mixins.ae2}, and the class name is contributed by {@code AEMixinPlugin.getMixins()}, exactly
 * like {@code PeGtProcessingLogicMixin} and {@code PeGtBigParallelMixin} next door.</p>
 */
@Mixin(value = MTEPCBFactory.class, remap = false)
public abstract class PeGtPcbFactoryMixin implements PePcbHost.Machine {

    @Shadow
    private int mSetTier;

    /**
     * The width slider: {@code MTEPCBFactory.java:113}, {@code private float mRoughnessMultiplier = 1}. Read through
     * {@link PePcbHost#pe$wUm} as {@code W = 100 / m}, which is the panel's own um value - the field is private and is
     * only reachable from a mixin on this very class, so this is the one place it is shadowed.
     */
    @Shadow
    private float mRoughnessMultiplier;

    @Override
    public float pe$pcbRoughness() {
        return mRoughnessMultiplier;
    }

    /**
     * The writing half of the same shadow: {@link PePcbHost#pe$setLineWidthUm} turns a width into {@code m = 100 / W} and
     * this puts it where the panel's slider and the factory's own efficiency already read it. The machine saves the field
     * itself, so no NBT key of this mod is added for the width.
     */
    @Override
    public void pe$setPcbRoughness(float multiplier) {
        mRoughnessMultiplier = multiplier;
    }

    @Shadow
    private boolean mBioUpgrade;

    @Shadow
    private boolean mBioRotate;

    @Shadow
    private boolean mOCTier1;

    @Shadow
    private boolean mOCTier2;

    /**
     * The coolant hatch of the two overclock towers ({@code MTEPCBFactory.java:122}), whose only writer is
     * {@code addCoolantInputToMachineList} ({@code :772-783}) - i.e. it is written by the shape a coolant grant skips.
     * Read by {@link #pe$coolantHatch} to tell "the player built the tower" from "the grant replaced it".
     */
    @Shadow
    private MTEHatchInput mCoolantInputHatch;

    /** {@code MTEPCBFactory.java:123}: the nanite buses of this machine, cleared by the body right after this hook. */
    @Shadow
    private ArrayList<MTEHatchNanite> naniteBuses;

    /** Set while a replayed check owes the body a restoration of {@link #naniteBuses} (see the RETURN hook below). */
    @Unique
    private boolean pe$pcbReplayedBase;

    /** The buses the base replay collected, held across the body's own clear. Never persisted. */
    @Unique
    private final ArrayList<MTEHatchNanite> pe$pcbBaseNanites = new ArrayList<>();

    /**
     * The host's own {@code checkPiece}, for the pieces this hook does not skip: {@code protected final} on
     * {@code MTEEnhancedMultiBlockBase} ({@code :206}).
     *
     * <p><b>Why reflection and not a {@code @Shadow}.</b> A shadow cannot name the method: it is {@code final}, which the
     * mixin annotation processor refuses outright ("Cannot find target for @Shadow method"), and it is {@code protected}
     * in a package this class is not part of, so it cannot be called directly either. A redirected call has to be able to
     * hand the uninteresting cases back to the original, so the reference is looked up once and cached - the path runs a
     * handful of times per structure check, not per tick.</p>
     */
    @Unique
    private static Method pe$checkPiece;

    @Unique
    private boolean pe$replayCheckPiece(MTEPCBFactory self, String piece, int horizontalOffset, int verticalOffset,
        int depthOffset) {
        try {
            Method method = pe$checkPiece;
            if (method == null) {
                method = MTEEnhancedMultiBlockBase.class
                    .getDeclaredMethod("checkPiece", String.class, int.class, int.class, int.class);
                method.setAccessible(true);
                pe$checkPiece = method;
            }
            return ((Boolean) method.invoke(self, piece, horizontalOffset, verticalOffset, depthOffset)).booleanValue();
        } catch (Throwable t) {
            // A structure check that cannot ask its own question must not answer "present": false keeps the machine
            // unformed, which is the safe direction for a factory that would otherwise run with a missing piece of shell.
            PEDiagnostics.note("PeGtPcbFactoryMixin.checkPiece", t);
            return false;
        }
    }

    /** The mask the structure check in progress is running with; read by the two hooks below it. */
    @Unique
    private int pe$pcbMask;

    /**
     * Whether this structure check has already re-read the mask after a replayed piece; one re-read per check at most.
     */
    @Unique
    private boolean pe$pcbRefreshed;

    /** How often one machine reports its own structure check; the first one always does. */
    @Unique
    private static final int PE_PCB_DIAG_EVERY = 32;

    /** Checks this machine has been through, for the throttle above. */
    @Unique
    private int pe$pcbDiagChecks;

    /** One bit per {@link PePcbUpgrade} this machine has already reported as not skipped; at most five lines apiece. */
    @Unique
    private int pe$pcbDiagPieces;

    /** Whether the cold-start line of {@link #pe$noteColdStart} has already been printed for this machine. */
    @Unique
    private boolean pe$pcbDiagColdStart;

    /** NBT key of {@link #pe$pcbGrantSeen}; absent on every factory that never held a grant. */
    @Unique
    private static final String PE_PCB_GRANT_NBT = "pePcbGranted";

    /**
     * <b>Whether this machine has ever seen a grant of this mod - and nothing else.</b> Its one reader is
     * {@link #pe$replayBaseForGrants}, where it decides whether a granted tier 3 factory whose registry is still empty (a
     * machine the server has just built, i.e. the normal state after a world reload) should replay the base to collect its
     * hatches again. It <b>grants nothing</b>: every grant bit still comes from the blocks themselves
     * ({@link PePcbGrants#maskFor}), so a machine whose granted blocks were removed answers zero however true this flag
     * is, and a mask read here is a convenience, never an authority.
     *
     * <p>Persisted for the same reason: the reload is the one event that empties the registry without the machine's blocks
     * having changed. A factory that never held a grant never sets it, so nothing is written and nothing is read for it.</p>
     */
    @Unique
    private boolean pe$pcbGrantSeen;

    /** Writes {@link #pe$pcbGrantSeen} only once it is true: an un-granted factory keeps GregTech's tag exactly. */
    @Inject(method = "saveNBTData", at = @At("TAIL"), require = 1)
    private void pe$saveGrantSeen(NBTTagCompound aNBT, CallbackInfo ci) {
        if (!pe$pcbGrantSeen) return;
        aNBT.setBoolean(PE_PCB_GRANT_NBT, true);
    }

    /** Reads it back; a tag without the key leaves the flag alone, which is every factory of plain GregTech. */
    @Inject(method = "loadNBTData", at = @At("TAIL"), require = 1)
    private void pe$loadGrantSeen(NBTTagCompound aNBT, CallbackInfo ci) {
        if (aNBT == null || !aNBT.hasKey(PE_PCB_GRANT_NBT)) return;
        pe$pcbGrantSeen = aNBT.getBoolean(PE_PCB_GRANT_NBT);
    }

    /**
     * Reads the machine's grants once per structure check and does the four things the skipped pieces would have done.
     *
     * <p><b>Why the mask is read here.</b> {@code checkStructure} empties every hatch list of the machine a moment before
     * it calls {@code checkMachine} ({@code MTEMultiBlockBase.java:505-517}), so a lookup that filtered on those lists
     * answered zero on every machine and every check - which made all five grants no-ops. {@code PeBigParallel.pe$allHatches}
     * no longer asks that question, so the number read here is the machine's real mask.</p>
     *
     * <p><b>Why the switches are applied last.</b> {@link #pe$applyGrantSwitches} writes from {@code pe$pcbMask}, and the
     * base replay is the one step of this hook that can still change that mask: its hatch adders attach blocks to this
     * machine, and the blocks carry the grants. Applying first would leave every switch derived from a mask the rest of
     * the check no longer runs on, so the replay, its re-read and only then the switches.</p>
     */
    @Inject(method = "checkMachine", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$beforeStructureCheck(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack,
        CallbackInfoReturnable<Boolean> cir) {
        // A structure that is being (re)formed starts with an empty input ledger: the carried fractions of a pane that
        // has since been switched off, or of a shape that just changed, must not survive into the next batch.
        PePcbHost.pe$reset((MTEMultiBlockBase) (Object) this);
        pe$pcbMask = PePcbGrants.maskFor((MTEMultiBlockBase) (Object) this);
        pe$pcbRefreshed = false;
        if (pe$pcbMask != 0) pe$pcbGrantSeen = true;
        if (pe$replayBaseForGrants()) {
            pe$pcbMask = PePcbGrants.maskFor((MTEMultiBlockBase) (Object) this);
            if (pe$pcbMask != 0) pe$pcbGrantSeen = true;
        }
        pe$applyGrantSwitches();
        pe$noteStructureCheck();
        pe$noteColdStart();
    }

    /**
     * Replays the tier 1 base for a granted tier 3 factory, to collect the hatches the skipped tier 3 shape would have
     * collected. Answers whether the replay ran, i.e. whether {@code pe$pcbMask} has to be read again.
     *
     * <p><b>The ring that goes missing.</b> {@code checkMachine} asks for {@code tier3} alone when {@code mSetTier} is 3
     * ({@code MTEPCBFactory.java:509}), and that shape's last slice is where its hatch ring hangs (element {@code 'J'},
     * {@code :274-287}): input hatch, input bus, output bus, maintenance hatch, both energy forms and the nanite bus. A
     * skipped shape runs none of those adders, and the tail of {@code checkMachine} then refuses the machine on its own
     * terms ({@code mMaintenanceHatches.size() != 1}, {@code :562}; {@code checkExoticAndNormalEnergyHatches()},
     * {@code :566}). The tier 1 shape carries the same ring on the same 7x7 footprint (element {@code 'P'},
     * {@code :298-311}), so a second walk of it is what refills those lists - and it is also what gives the granted coolant
     * row a hatch to be answered with ({@link #pe$coolantHatch}).</p>
     *
     * <p><b>The answer is thrown away on purpose.</b> This is not a structure test: {@code checkMachine} has already
     * decided to skip the shape it would otherwise have asked about, and a replay that fails - the player did not keep the
     * base - must leave GregTech's own failure standing rather than turn it into this hook's verdict. Only the hatch
     * adders a walk runs before it stops are wanted, and with no base there are none to collect.</p>
     *
     * <p><b>Why only a machine that has, or remembers, a grant.</b> See the class javadoc: a factory of plain GregTech must
     * never have a base replayed under it. The test is therefore the granted {@link PePcbUpgrade#TIER3} bit, or an empty
     * registry on a machine that remembers a grant ({@link #pe$pcbGrantSeen}) - the world-reload case, where the mask
     * starts at zero only because nothing has been attached yet.</p>
     */
    @Unique
    private boolean pe$replayBaseForGrants() {
        if (mSetTier < 3) return false;
        if (!PePcbState.has(pe$pcbMask, PePcbUpgrade.TIER3) && !(pe$pcbGrantSeen && pe$pcbMask == 0)) return false;
        // "tier1" is MTEPCBFactory's own shape id ({@code MTEPCBFactory.java:107}), a private constant, and these are the
        // three offsets its own tier one branch passes (:497). The walk's answer is ignored: see above.
        final int before = naniteBuses.size();
        pe$replayCheckPiece((MTEPCBFactory) (Object) this, "tier1", 3, 5, 0);
        pe$pcbReplayedBase = true;
        // The body clears this list a moment after the hook (:495), so the buses the walk just collected are put aside
        // here and restored at the method's return: a granted tier 3 factory keeps the nanite parallelism of its base.
        pe$pcbBaseNanites.clear();
        for (int i = before; i < naniteBuses.size(); i++) {
            final MTEHatchNanite bus = naniteBuses.get(i);
            if (bus != null && !pe$pcbBaseNanites.contains(bus)) pe$pcbBaseNanites.add(bus);
        }
        return true;
    }

    /**
     * <b>The one field the base replay cannot leave to itself.</b> {@code checkMachine}'s body clears {@code naniteBuses}
     * right after this hook ({@code MTEPCBFactory.java:495}), which is exactly where a skipped tier 3 shape would have
     * refilled it from its own hatch ring: the buses the replay collected are put back here, once, at the method's return.
     * A check that replayed nothing touches neither the list nor the flag, so every factory of plain GregTech is
     * untouched.
     */
    @Inject(method = "checkMachine", at = @At("RETURN"), require = 1)
    private void pe$restoreBaseNanites(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack,
        CallbackInfoReturnable<Boolean> cir) {
        if (!pe$pcbReplayedBase) return;
        pe$pcbReplayedBase = false;
        for (int i = 0; i < pe$pcbBaseNanites.size(); i++) {
            final MTEHatchNanite bus = pe$pcbBaseNanites.get(i);
            if (bus != null && !naniteBuses.contains(bus)) naniteBuses.add(bus);
        }
        pe$pcbBaseNanites.clear();
    }

    /**
     * The three switches the machine's own toggle paths would have written, written from the grants instead: with a
     * skipped piece the player is not required to enable the row the grant already paid for. Called twice per check - the
     * head hook and, for the pieces that follow it, after a replayed piece - and always from the mask that has just been
     * read, never from a stale one.
     */
    @Unique
    private void pe$applyGrantSwitches() {
        if (PePcbState.has(pe$pcbMask, PePcbUpgrade.BIO)) {
            mBioUpgrade = true;
            // The rotated form of the bio piece is checked through the structure definition directly (MTEPCBFactory.java
            // :516-531), i.e. past the redirect below: a paid-for piece has no structure left to rotate, so the machine
            // must not ask for it there. This only ever runs while the row is granted.
            mBioRotate = false;
        }
        // The two coolant rows are one switch on the machine, and the air cooler is the wider one: with both granted the
        // machine runs as the air-cooled form, exactly as its own branches ask (mOCTier1 xor mOCTier2, :540 and :550).
        if (PePcbState.has(pe$pcbMask, PePcbUpgrade.COOLANT_AIR)) {
            mOCTier1 = false;
            mOCTier2 = true;
        } else if (PePcbState.has(pe$pcbMask, PePcbUpgrade.COOLANT_WATER)) {
            mOCTier1 = true;
            mOCTier2 = false;
        }
    }

    /**
     * One line per machine per {@code PE_PCB_DIAG_EVERY} checks: the tier set in the GUI, the grant mask it ran with, and
     * how many blocks of this mod the registry holds for it - the three numbers that separate "no hatch", "hatch but no
     * grant" and "grant that did not skip".
     */
    @Unique
    private void pe$noteStructureCheck() {
        pe$pcbDiagChecks++;
        if (pe$pcbDiagChecks != 1 && pe$pcbDiagChecks % PE_PCB_DIAG_EVERY != 0) return;
        PEDiagnostics.mark(
            "PeGtPcbFactoryMixin.checkMachine setTier=" + mSetTier
                + " mask="
                + pe$pcbMask
                + " zero="
                + (pe$pcbMask == 0)
                + " hatches="
                + pe$hatchCount());
    }

    /**
     * One line the first time a machine is seen asking for tier 2 or more with no grant at all: the registry is empty, so
     * the shape that would register the hatches cannot be walked, so it stays empty. Silence here would leave the machine's
     * unfixable-looking structure error with no explanation in the log; the line is per machine instance, not per check,
     * because the situation only ever clears when the machine forms.
     */
    @Unique
    private void pe$noteColdStart() {
        if (pe$pcbDiagColdStart || pe$pcbMask != 0 || mSetTier < 2) return;
        pe$pcbDiagColdStart = true;
        PEDiagnostics.mark(
            "PeGtPcbFactoryMixin.coldStart setTier=" + mSetTier
                + " mask=0: no block of this mod is registered for this machine yet (cold start, or the first check after a"
                + " world reload), so the tier piece cannot be skipped and fails before its hatch adders run; a tier 2 factory"
                + " recovers on a later check, whose base walk registers the block, and a granted tier 3 factory recovers as"
                + " soon as its 7x7 base is walkable so the base replay can collect its hatches");
    }

    /** The blocks of this mod the registry holds for this machine, or {@code -1} when the registry itself threw. */
    @Unique
    private int pe$hatchCount() {
        try {
            return PeBigParallel.pe$allHatches((MTEMultiBlockBase) (Object) this)
                .size();
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtPcbFactoryMixin.hatchCount", t);
            return -1;
        }
    }

    /**
     * One line per machine and grantable piece: the piece whose shape the machine still had to look at, and the mask that
     * did not cover it. A grant working is silence; every line here is a grant that did not apply.
     */
    @Unique
    private void pe$noteReplayedPiece(String piece) {
        final PePcbUpgrade upgrade = pe$grantFor(piece);
        if (upgrade == null) return;
        final int bit = 1 << upgrade.ordinal();
        if ((pe$pcbDiagPieces & bit) != 0) return;
        pe$pcbDiagPieces |= bit;
        PEDiagnostics.mark("PeGtPcbFactoryMixin.checkPiece not skipped " + piece + " mask=" + pe$pcbMask);
    }

    /** The grant whose piece {@code piece} is, or {@code null} for a piece no grant covers. */
    @Unique
    private static PePcbUpgrade pe$grantFor(String piece) {
        for (PePcbUpgrade upgrade : PePcbUpgrade.values()) {
            if (PePcbGrants.skips(PePcbState.bit(upgrade), piece)) return upgrade;
        }
        return null;
    }

    /** The one structure seam: a paid-for piece answers "present" without being looked at. */
    @Redirect(
        method = "checkMachine",
        at = @At(value = "INVOKE", target = "checkPiece(Ljava/lang/String;III)Z"),
        require = 1)
    private boolean pe$skipGrantedPiece(MTEPCBFactory self, String piece, int horizontalOffset, int verticalOffset,
        int depthOffset) {
        if (PePcbGrants.skips(pe$pcbMask, piece)) return true;
        pe$noteReplayedPiece(piece);
        final boolean present = pe$replayCheckPiece(self, piece, horizontalOffset, verticalOffset, depthOffset);
        // A shape that was just walked has registered its hatch adders, so the registry can answer with more than the head
        // of this check could see - the machine's own blocks are not in its lists yet at that point. One re-read per check,
        // and only after a piece the machine itself accepted, is enough for the pieces that come after it.
        if (present && !pe$pcbRefreshed) {
            pe$pcbRefreshed = true;
            pe$pcbMask = PePcbGrants.maskFor((MTEMultiBlockBase) (Object) this);
            pe$applyGrantSwitches();
        }
        return present;
    }

    /**
     * The coolant draw: a granted coolant row returns "this tick is paid for" without touching any fluid. The hatch is
     * still required by the machine's own branches, and a machine with no coolant row granted falls through to the real
     * {@code drain}.
     */
    @Redirect(
        method = "onRunningTick",
        at = @At(
            value = "INVOKE",
            target = "drain(Lgregtech/api/metatileentity/implementations/MTEHatch;Lnet/minecraftforge/fluids/FluidStack;Z)Z"),
        require = 1)
    private boolean pe$skipGrantedCoolant(MTEPCBFactory self, MTEHatch hatch, FluidStack fluid, boolean doDrain) {
        final int mask = PePcbGrants.maskFor(self);
        if (PePcbState.has(mask, PePcbUpgrade.COOLANT_AIR) || PePcbState.has(mask, PePcbUpgrade.COOLANT_WATER)) return true;
        return self.drain(hatch, fluid, doDrain);
    }

    /**
     * The coolant hatch the two overclock branches ask for: on a granted coolant row the machine is answered with the first
     * fluid input hatch it already holds, because the tower that used to hold the real one is exactly what the grant paid
     * for.
     *
     * <p><b>The field has one writer and it lives in the skipped shape.</b> {@code mCoolantInputHatch}
     * ({@code MTEPCBFactory.java:122}) is written only by {@code addCoolantInputToMachineList} ({@code :772-783}), and that
     * adder hangs on element {@code 'M'} of {@code ocTier1Upgrade} ({@code :289-295}) and element {@code 'S'} of
     * {@code ocTier2Upgrade} ({@code :313-319}). {@code checkMachine} clears the field at its head ({@code :494}) and
     * refuses the machine while it is null ({@code :544-546} and {@code :554-556}), so with the piece skipped by
     * {@link #pe$skipGrantedPiece} the adder never runs and a granted factory could never form at all. This redirect is the
     * whole repair, and it is a <b>read</b> redirect: the field, its writer and both null tests stay GregTech's.</p>
     *
     * <p><b>The trade-off, named.</b> The tower is the only writer of this field, so a granted factory is still required to
     * hold <em>a</em> fluid input hatch - the grant pays for the shape, not for the hatch. That is deliberate: a PCB
     * factory needs a fluid input hatch for its own recipes anyway, so the substitute is a hatch the machine has either
     * way, and what the grant really removes is the <b>fluid draw</b> ({@link #pe$skipGrantedCoolant} on
     * {@code onRunningTick}, {@code :655-665}), not the hatch. The substitute is taken from the machine's own
     * {@code mInputHatches}, which the tier piece this check just replayed filled; refusing here instead would turn a
     * working coolant grant into a structure error its owner cannot repair.</p>
     *
     * <p><b>When it does nothing.</b> A non-null field is returned as it is - the player built the tower, or the machine is
     * simply being checked again - and so is a null one on a machine whose mask holds no coolant row: without a grant
     * {@code mOCTier1}/{@code mOCTier2} are whatever the structure walked them to, and both null tests then see the field
     * itself, so an un-granted factory behaves exactly as GregTech wrote it. An empty {@code mInputHatches} answers null as
     * well: the stock test then fails the check, which is the failure GT prescribes for a factory with no fluid input
     * hatch.</p>
     */
    @Redirect(
        method = "checkMachine",
        at = @At(
            value = "FIELD",
            opcode = Opcodes.GETFIELD,
            target = "Lgregtech/common/tileentities/machines/multi/MTEPCBFactory;mCoolantInputHatch:Lgregtech/api/metatileentity/implementations/MTEHatchInput;"),
        require = 1)
    private MTEHatchInput pe$coolantHatch(MTEPCBFactory self) {
        if (mCoolantInputHatch != null) return mCoolantInputHatch;
        if (!PePcbState.has(pe$pcbMask, PePcbUpgrade.COOLANT_WATER)
            && !PePcbState.has(pe$pcbMask, PePcbUpgrade.COOLANT_AIR)) {
            return null;
        }
        final List<MTEHatchInput> hatches = ((MTEMultiBlockBase) self).mInputHatches;
        if (hatches == null) return null;
        for (MTEHatchInput hatch : hatches) {
            if (hatch != null) return hatch;
        }
        return null;
    }

    /**
     * The one info line: the tier set in the GUI against the tier the grants unlock, and only on a machine holding a
     * grant - this hooks a machine it does not own, so a factory that never bought a row keeps GregTech's own line list.
     */
    @Inject(method = "getInfoData", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendPcbLine(CallbackInfoReturnable<String[]> cir) {
        final String[] lines = cir.getReturnValue();
        if (lines == null) return;
        final int grantedLevel = PePcbGrants.levelFor((MTEMultiBlockBase) (Object) this);
        if (grantedLevel <= 0) return;
        final String[] extended = new String[lines.length + 1];
        System.arraycopy(lines, 0, extended, 0, lines.length);
        extended[lines.length] = PePcbGrants.infoLine(mSetTier, grantedLevel);
        cir.setReturnValue(extended);
    }

    /**
     * The fourth native roughness exit: {@code getMaxEfficiency} ({@code MTEPCBFactory.java:683-685}) answers
     * {@code 10000 * m} there, i.e. the machine pays out a fraction of the batch and keeps the rest. With the module on the
     * whole batch is settled by {@link PePcbHost} - the yield is {@code eta}, not the roughness - so the ceiling is 10000
     * and nothing else on the machine changes. A factory with no PCB row, or with parameters the formula rejects, falls
     * through untouched and reports {@code 10000 * m} exactly as GregTech wrote it.
     */
    @Inject(method = "getMaxEfficiency", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$fullEfficiency(ItemStack aStack, CallbackInfoReturnable<Integer> cir) {
        if (!PePcbHost.pe$enabled((IVoidable) (Object) this)) return;
        cir.setReturnValue(Integer.valueOf(PePcbHost.PE_FULL_EFFICIENCY));
    }
}
