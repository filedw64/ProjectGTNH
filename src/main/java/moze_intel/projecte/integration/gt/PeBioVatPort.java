package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.util.GTUtility;

/**
 * <b>The page inventory of the two bacterial vat rows: {@link HatchRole#BIOSPHERE_RED} (role 61) and
 * {@link HatchRole#HEAVEN_PLAN_PAN} (role 62).</b> Five slots on one page - slot {@value #PE_RAD_SLOT} is the red matter
 * module's radioactive specimen and the four after it are the pan-galactic module's ghost culture dishes - and the whole
 * reason this exists is that the role panel cannot host them: a real {@code Slot} and NEI's item panel both need a
 * {@code GuiContainer} with a player inventory, which is what the "open page" window is
 * ({@code Constants#PEGT_BIOVAT_GUI}).
 *
 * <p><b>This port owns no state of its own.</b> Every read and write is delegated to the block
 * ({@code MTEHatchProjectEBase#pe$biosphereItem}, {@code #pe$recordCultureDish}, {@code #pe$heavenCulture}), so the two
 * rows keep exactly one source of truth and a save keeps exactly one copy: {@code mInventory} of this port stays empty and
 * nothing of it is written to NBT. That is also what makes the two slots behave so differently <em>through one inventory
 * interface</em>:</p>
 * <ul>
 * <li><b>Slot 0 is real.</b> {@code getStackInSlot}/{@code decrStackSize}/{@code setInventorySlotContents} hand the block's
 * held stack in and out, so vanilla's slot mechanics (and the container's own window-items sync) move the item for real:
 * put it in, take it out, take a wrong item back out. Nothing here consumes it - supplying sievert is a read
 * ({@link PeBioVatSievert}) - and nothing of GregTech's reaches it, because this port is not in any GT inventory list that
 * the host walks.</li>
 * <li><b>Slots 1-4 are ghosts.</b> A write is a <em>copy</em> recorded on the block ({@code pe$recordCultureDish}, size
 * one, gate {@link PeBioVatDish}) and a read hands back the recorded copy; {@code decrStackSize} answers {@code null}, so
 * there is nothing to pull out and a clear is a record of {@code null} rather than a pickup. That is the ghost-slot
 * contract the pane has always promised in both languages: a template, never a transaction.</li>
 * </ul>
 *
 * <p><b>Which row this port answers.</b> A block carries one of the two, so {@link #role()} asks the block: the page is the
 * same window for both rows and the gate ({@link #functional()}) is that row's switch.</p>
 */
public class PeBioVatPort extends MTEHatchInputBus implements HatchPort {

    /**
     * The red matter row's one real slot: the specimen whose {@code recipeSievert} is supplied forever. On the celestial
     * row there is no such slot at all ({@link PeBioVatSlots#radIndex(HatchRole)} answers {@code -1}), because that module
     * removes the radioactivity requirement instead of paying it.
     */
    public static final int PE_RAD_SLOT = 0;

    /** The four ghost dish slots, i.e. {@link MTEHatchProjectEBase#PE_HEAVEN_CULTURE_SLOTS}. */
    public static final int PE_DISH_SLOTS = PeBioVatSlots.PE_DISH_SLOTS;

    /** The block this port belongs to; every rule and both rows' state live there. */
    private final MTEHatchProjectEBase pe$host;

    public PeBioVatPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // <b>The slot count is the row's, not a constant.</b> A block carries one of the two rows and they do not have the
        // same slots (see PeBioVatSlots), so the inventory is built for the row this block actually carries: one specimen
        // slot on the red matter block, four ghost dishes on the celestial one. Computing it before super() is why the
        // helper is static.
        super("pe.biovat", aTier, pe$slotCountFor(host), aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$row = pe$rowOf(host);
        // Sorting would compact the items into the first slots and scramble which dish is which; the absolute indices of
        // this region are the page's whole meaning.
        this.disableSort = true;
    }

    /** The row this block carries, resolved without touching the port (the constructor needs it before {@code super}). */
    private static HatchRole pe$rowOf(MTEHatchProjectEBase host) {
        return PeBioVatRows
            .pick(host.pe$supportsRole(HatchRole.BIOSPHERE_RED), host.pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN));
    }

    /**
     * The row this port serves, resolved <b>once at construction</b>: a block's supported set is fixed for the block's
     * lifetime, while this answer is asked by every read and write of every slot - the page renders it each frame and the
     * container's {@code detectAndSendChanges} walks all slots every tick - so resolving it per call meant re-asking the
     * host's role set thousands of times a second for an answer that cannot change.
     */
    private final HatchRole pe$row;

    /** {@link PeBioVatSlots#slotCount(HatchRole)} of the row this block carries. */
    private static int pe$slotCountFor(MTEHatchProjectEBase host) {
        return PeBioVatSlots.slotCount(pe$rowOf(host));
    }

    // ---------------------------------------------------------------- the region

    /** How many slots this page has, which is the row's answer and not a constant. */
    public final int pe$slotCount() {
        return PeBioVatSlots.slotCount(role());
    }

    /** One past the last slot, so the parent's {@code getSlots(mTier)} cannot turn a real slot into the ghost circuit slot. */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount();
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount();
    }

    /** The row this block carries - the page is one window for both, and each block carries exactly one. */
    @Override
    public HatchRole role() {
        return pe$row;
    }

    /** {@code false} while that row is switched off: the page stays openable (the slots must remain reachable) but the row
     * does nothing. */
    @Override
    public boolean functional() {
        return pe$host.pe$roleEnabled(role());
    }

    // ---------------------------------------------------------------- the accept rules

    /**
     * Whether slot {@code slot} accepts {@code stack} through the container's own placement path.
     *
     * <p><b>The radioactive slot accepts anything</b> - a wrong item must be put-downable and takeable-back, and the row's
     * answer is a silent no-sievert plus a panel line, not a refusal to hold it. <b>A ghost dish slot accepts nothing this
     * way</b>: a dish is <em>recorded</em>, never moved, and answering {@code false} is one of the two gates that keep
     * vanilla from taking the dish out of the player's hand (the other is the container's {@code slotClick}
     * interceptor, because {@code isItemValid} alone does not cover <b>shift-click</em> - it merges without asking).</p>
     */
    public boolean pe$accepts(int slot, ItemStack stack) {
        if (slot == PeBioVatSlots.radIndex(role())) return stack != null && stack.stackSize > 0;
        return false;
    }

    // ---------------------------------------------------------------- the inventory surface

    @Override
    public ItemStack getStackInSlot(int aIndex) {
        final HatchRole row = role();
        if (aIndex == PeBioVatSlots.radIndex(row)) {
            final ItemStack there = pe$host.pe$biosphereItem();
            // <b>Copy, not the live object</b> - the stocking port's third ghost gate, and it applies to the real slot too:
            // every reader of this inventory (the page, the container's own sync, a recipe check) is entitled to the stack,
            // never to the field that holds it.
            return there == null ? null : there.copy();
        }
        final int dish = PeBioVatSlots.dishIndex(row, aIndex);
        if (dish < 0) return null;
        final ItemStack recorded = pe$host.pe$heavenCulture(dish);
        return recorded == null ? null : recorded.copy();
    }

    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        final HatchRole row = role();
        if (aIndex == PeBioVatSlots.radIndex(row)) {
            pe$host.pe$setBiosphereItem(aStack);
            return;
        }
        final int dish = PeBioVatSlots.dishIndex(row, aIndex);
        if (dish >= 0) {
            // Records a copy (or clears, for null); the block's own gate and normalisation run there.
            pe$host.pe$recordCultureDish(dish, aStack);
        }
    }

    /**
     * <b>Ghost gate 1 of 4.</b> Nothing may be pulled out of this port by a pipe, a hopper or a machine's extraction loop: the
     * dish slots hold records, not material, and the radioactive specimen is this block's own property which no conveyor is
     * entitled to. The <em>player's</em> slot click is not affected - that goes through {@link #decrStackSize}, which the
     * real slot still answers.
     */
    @Override
    public boolean canExtractItem(int aIndex, ItemStack aItemStack, int aSide) {
        return false;
    }

    /**
     * <b>Ghost gate 2 of 4.</b> The radioactive slot hands the specimen out for real; a ghost dish slot answers {@code null}
     * because there is nothing in it to take - what it holds is a recorded copy, and clearing one is a write of
     * {@code null}, not a pickup. This is the choke point every {@code IInventory} extraction goes through
     * ({@code Slot.decrStackSize} included).
     */
    @Override
    public ItemStack decrStackSize(int aIndex, int aCount) {
        if (aIndex != PeBioVatSlots.radIndex(role())) return null;
        final ItemStack there = pe$host.pe$biosphereItem();
        if (there == null || there.stackSize <= 0) return null;
        final int taken = Math.min(aCount, there.stackSize);
        final ItemStack out = there.copy();
        out.stackSize = taken;
        final ItemStack rest = there.stackSize - taken <= 0 ? null : there.copy();
        if (rest != null) rest.stackSize = there.stackSize - taken;
        pe$host.pe$setBiosphereItem(rest);
        return out;
    }

    /**
     * <b>The player's declaration of one ghost dish slot - the ghost's only writing gesture</b>
     * ({@code PEGTHatchPatternContainer#pe$bioVatClick}), modelled on the stocking port's {@code pe$declareItem}. Only one
     * sample is kept ({@code GTUtility.copyAmount(1, sample)}), <b>the NBT included</b>, and the caller hands the sample
     * back: declaring costs the player nothing.
     *
     * <p><b>The one difference from a stocking slot.</b> Stocking declares a <em>type</em> ("this block may feed that
     * item"), so an item's identity alone is the whole declaration. A dish declares a <em>specific culture</em> - the
     * culture lives in the stack's NBT and is what a Bacterial Vat recipe is matched against
     * ({@code MTEBioVat.java:258} compares {@code mSpecialItems}) - so the sample is kept whole at size one instead of being
     * reduced to a marker.</p>
     *
     * <p>{@code null} clears the slot. Every write goes through
     * {@link MTEHatchProjectEBase#pe$recordCultureDish}, where the dish gate ({@link PeBioVatDish}), the slot range and the
     * "is this row registered" question are answered once for every writer of this state.</p>
     *
     * @return whether the slot now records {@code sample}'s dish (or was cleared, for {@code null})
     */
    public boolean pe$declareDish(int aSlot, ItemStack sample) {
        final int dish = PeBioVatSlots.dishIndex(role(), aSlot);
        if (dish < 0) return false;
        if (sample == null) return pe$host.pe$recordCultureDish(dish, null);
        final ItemStack specimen = GTUtility.copyAmount(1, sample);
        if (!PeBioVatDish.pe$isPetriDish(specimen)) return false;
        return pe$host.pe$recordCultureDish(dish, specimen);
    }

    /**
     * Nothing of this port is saved: the state is the block's ({@code pe$writeBioVatSlots} writes both keys), and a second
     * copy here would be a second truth that could disagree with it after a reload.
     */
    @Override
    public void saveNBTData(net.minecraft.nbt.NBTTagCompound aNBT) {
        // Intentionally empty - see the javadoc; the block owns the two slots' NBT.
    }
}
