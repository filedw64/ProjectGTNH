package moze_intel.projecte.mixins.ae2;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.science.gtnl.common.machine.hatch.SuperCraftingInputHatchME;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.util.Platform;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.tileentities.machines.IDualInputHatchWithPattern;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.integration.ae2.NcSlotLease;
import moze_intel.projecte.utils.PELogger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * W65: gives ScienceNotLeisure's ME Super Crafting Input Bus the physical half of a not-consumed ("NC") input.
 *
 * <p>Target: {@code com/science/gtnl/common/machine/hatch/SuperCraftingInputHatchME}, 360 pattern slots plus 81 shared
 * manual slots and nine manual slots <b>per pattern</b>. SNL is not a dependency of this project, so the class is named
 * by string ({@code targets}) and every member reached from it is either a GT interface or a {@code @Shadow} that Mixin
 * validates when it applies - the same choice, and the same reason, as {@code TaskProgressAccessorMixin} for AE2.</p>
 *
 * <p>Why the per-pattern region is the right one here, and why this host needs no serialisation gate: SNL already
 * searches it per pattern. {@code SuperCraftingInputHatchME$PatternSlot.getPatternInputs} adds
 * {@code getNonNullManualInventory()} to its own pattern's item list (SNL:294, added at :315) and
 * {@code getItemInputs} does the same for the execution-time check (SNL:271-280), while
 * {@code getNonNullManualInventory} reads {@code MAX_INV_COUNT + slotIndex * 9} of the machine's own inventory
 * (SNL:193-214). So a catalyst placed there is visible to exactly one pattern, both when the recipe is searched
 * (ProcessingLogic.java:157-160) and when it is re-checked before the run (MTEMultiBlockBase.java:1055,
 * ProcessingLogic.java:390, GTRecipe.java:586-614). That is what keeps two patterns with different catalysts from
 * contaminating each other.</p>
 *
 * <p>Hooks, all on methods of the target class itself: {@code pushPattern} (SNL:1258) places,
 * {@code onPostTick} (SNL:564) runs the recall, {@code saveNBTData} (SNL:796) and {@code loadNBTData} (SNL:819) carry
 * the ledger.</p>
 *
 * <p><b>W67 - the lease also ends when the batch ends.</b> The recall used to fire only when no installed pattern
 * wanted the item any more, which never happens while the pattern stays in the hatch: a finished job left its catalyst
 * in one of the nine per-pattern manual slots for good. {@link #pe$ncBusy} now also reports "every pattern that wants
 * this item has an empty <b>recipe</b> slot", and {@code NcSlotLease#finished} requires that answer for
 * {@code NcSlotLease.FINISH_IDLE_TICKS} before the item is taken back. The recipe slot of SNL's pattern is
 * {@code PatternSlot.itemInventory} (:143) and <b>not</b> {@code isItemEmpty()} (:253-256): the latter also asks
 * {@code isManualItemEmpty()} (:242-251), i.e. about the very slots this feature fills, so it can never be true while
 * a lease is alive.</p>
 */
@Mixin(value = SuperCraftingInputHatchME.class, remap = false)
public abstract class SnlCraftingInputNcMixin implements NcSlotLease.Host {

    /**
     * First manual region of the machine: everything before it is pattern slots, everything after it is the shared
     * manual slots and then the per-pattern ones (SNL:490-494, 524). Shadowed rather than copied so the number comes
     * from the loaded class; a rename is an apply-time failure, not a wrong slot.
     */
    @Shadow private static int MAX_INV_COUNT;

    /** SNL:654-661; the network this hatch is attached to. */
    @Shadow public abstract AENetworkProxy getProxy();

    /** SNL:1171; drops the cached recipe sets of every processing logic, as SNL itself does on a pattern change. */
    @Shadow public abstract void resetCraftingInputRecipeMap();

    /** Nine per pattern: SNL:194 multiplies the index by 9 and :197 loops over nine slots. */
    private static final int PE$SNL_MANUAL_SLOTS = 9;

    private static final int[] PE$NO_SLOTS = new int[0];

    /**
     * Name of a pattern slot's pushed-but-not-yet-consumed items: {@code PatternSlot.itemInventory}, SNL:143
     * ({@code public final List<ItemStack>}).
     *
     * <p>A name, not a reference, for the same reason the host itself is named by string: SNL is not a dependency of
     * this project, so the declaring type cannot be mentioned, and {@link NcSlotLease.SlotOwner} - the one interface
     * this side does share - deliberately carries only the pattern and the slot index. The field is public, so the
     * lookup needs no {@code setAccessible}; see {@link #pe$ncRecipeSlot} for what a rename costs.</p>
     */
    private static final String PE$SNL_RECIPE_SLOT = "itemInventory";

    /** Resolved {@link #PE$SNL_RECIPE_SLOT}, or null while it has not been asked for / could not be found. */
    private static Field pe$ncItemInventory;

    /** Set once the lookup failed, so the warning below is said once and not five times a second. */
    private static boolean pe$ncItemInventoryMissing;

    private NcSlotLease pe$ncLease;
    private BaseActionSource pe$ncSource;

    @Inject(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z", at = @At("HEAD"), cancellable = true)
    private void pe$placeNotConsumed(ICraftingPatternDetails patternDetails, InventoryCrafting table,
            CallbackInfoReturnable<Boolean> cir) {
        if (!pe$lease().place(patternDetails, this)) cir.setReturnValue(false);
    }

    @Inject(method = "onPostTick(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V", at = @At("RETURN"))
    private void pe$recallNotConsumed(IGregTechTileEntity baseMetaTileEntity, long timer, CallbackInfo ci) {
        final World world = pe$tile() == null ? null : pe$tile().getWorldObj();
        if (world == null || world.isRemote) return;
        pe$lease().tick(this);
    }

    @Inject(method = "saveNBTData(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$saveLeases(NBTTagCompound tag, CallbackInfo ci) {
        if (pe$ncLease != null) pe$ncLease.writeToNBT(tag);
    }

    @Inject(method = "loadNBTData(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$loadLeases(NBTTagCompound tag, CallbackInfo ci) {
        pe$lease().readFromNBT(tag);
    }

    // ---------------------------------------------------------------- host

    @Override
    public IInventory pe$ncContainer() {
        final TileEntity self = pe$tile();
        return self instanceof IInventory ? (IInventory) self : null;
    }

    /** The nine manual slots of that one pattern, absolute inventory indices, or none when it is not installed. */
    @Override
    public int[] pe$ncSlots(ICraftingPatternDetails details) {
        final IInventory container = pe$ncContainer();
        if (container == null || details == null) return PE$NO_SLOTS;
        final NcSlotLease.SlotOwner owner = pe$ownerOf(details);
        if (owner == null) return PE$NO_SLOTS;
        final int base = MAX_INV_COUNT + owner.pe$ncSlotIndex() * PE$SNL_MANUAL_SLOTS;
        if (base < 0 || base + PE$SNL_MANUAL_SLOTS > container.getSizeInventory()) return PE$NO_SLOTS;
        final int[] slots = new int[PE$SNL_MANUAL_SLOTS];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = base + i;
        }
        return slots;
    }

    @Override
    public List<ICraftingPatternDetails> pe$ncPatterns() {
        final List<ICraftingPatternDetails> patterns = new ArrayList<>();
        final Iterator<? extends IDualInputInventoryWithPattern> it = pe$inventories();
        while (it.hasNext()) {
            final NcSlotLease.SlotOwner owner = owner(it.next());
            if (owner == null) continue;
            final ICraftingPatternDetails details = owner.pe$ncPattern();
            if (details != null) patterns.add(details);
        }
        return patterns;
    }

    @Override
    public IMEInventory<IAEItemStack> pe$ncNetwork() {
        try {
            final AENetworkProxy proxy = getProxy();
            final IStorageGrid storage = proxy == null ? null : proxy.getStorage();
            return storage == null ? null : storage.getItemInventory();
        } catch (GridAccessException e) {
            return null;
        }
    }

    @Override
    public BaseActionSource pe$ncSource() {
        if (pe$ncSource == null) {
            final TileEntity self = pe$tile();
            if (self instanceof IActionHost) pe$ncSource = new MachineSource((IActionHost) self);
        }
        return pe$ncSource;
    }

    /** Every pattern has its own nine slots, so nothing can be seen by the wrong recipe. */
    @Override
    public boolean pe$ncSharedSlots() {
        return false;
    }

    @Override
    public boolean pe$ncMayPlace(IAEItemStack[] wanted) {
        return true;
    }

    /** Only the pattern that owns the slot this record sits in decides how long the record lives. */
    @Override
    public boolean pe$ncStillNeeded(int slot, IAEItemStack item) {
        final ItemStack target = item == null ? null : item.getItemStack();
        if (target == null) return false;
        final Iterator<? extends IDualInputInventoryWithPattern> it = pe$inventories();
        while (it.hasNext()) {
            final NcSlotLease.SlotOwner owner = owner(it.next());
            if (owner == null) continue;
            final int base = MAX_INV_COUNT + owner.pe$ncSlotIndex() * PE$SNL_MANUAL_SLOTS;
            if (slot < base || slot >= base + PE$SNL_MANUAL_SLOTS) continue;
            for (IAEItemStack nc : NcSlotLease.wantedOf(owner.pe$ncPattern())) {
                final ItemStack other = nc == null ? null : nc.getItemStack();
                if (other != null && Platform.isSameItemPrecise(other, target)) return true;
            }
            return false;
        }
        return false;
    }

    /**
     * W67: whether any installed pattern that needs that item still has a batch in flight.
     *
     * <p>Answers from the <b>recipe</b> region of the pattern slot, {@code itemInventory} (SNL:143), which is what SNL
     * itself hands to the recipe search and to the execution-time check ({@code getItemInputs} :269-281,
     * {@code getPatternInputs} :290-321, the manual region added at :294/:315). It is emptied by
     * {@code updateSlotItems} (:224-231) as the machine consumes what was pushed, so "empty" means "the hatch has
     * taken everything the CPU gave it for this pattern" - the same reading GT's {@code PatternSlot.isItemEmpty()}
     * gives this side's sibling host. SNL's own {@code isItemEmpty()} (:253-256) is unusable here: it is
     * {@code itemInventory.isEmpty() && isManualItemEmpty()} (:242-251), and the manual slots are exactly where a lease
     * lives, so it stays false until the very recall this method is meant to allow.</p>
     *
     * <p>Every installed pattern that wants the item is asked, not only the one whose slots hold the record. The slots
     * are per pattern here, so a sibling cannot lose anything by this recall, but a sibling that is mid-recipe is a
     * precise statement of "this item is still being used" and costs one comparison to honour.</p>
     */
    @Override
    public boolean pe$ncBusy(IAEItemStack item) {
        if (item == null || item.getItemStack() == null) return false;
        final Iterator<? extends IDualInputInventoryWithPattern> it = pe$inventories();
        while (it.hasNext()) {
            final IDualInputInventoryWithPattern inv = it.next();
            final NcSlotLease.SlotOwner owner = owner(inv);
            if (owner == null) continue;
            if (!NcSlotLease.wants(NcSlotLease.wantedOf(owner.pe$ncPattern()), item)) continue;
            if (!pe$ncRecipeSlotEmpty(inv)) return true;
        }
        return false;
    }

    /**
     * Whether that pattern slot's recipe region holds nothing the machine still has to take.
     *
     * <p>Conservative by construction: an unreadable region is reported as <b>not</b> empty, so the worst a failure
     * here can do is keep the item in its slot - today's behaviour - instead of taking it away from a running recipe.
     * A stack of size zero inside the list is pruned by SNL only when it next prunes ({@code updateSlotItems}, :224),
     * so it is counted as empty here too rather than as content.</p>
     */
    private static boolean pe$ncRecipeSlotEmpty(IDualInputInventoryWithPattern inv) {
        final Field field = pe$ncRecipeSlot(inv);
        if (field == null) return false;
        final Object held;
        try {
            held = field.get(inv);
        } catch (IllegalAccessException e) {
            return false;
        }
        if (!(held instanceof List)) return false;
        for (Object entry : (List<?>) held) {
            if (entry instanceof ItemStack && ((ItemStack) entry).stackSize > 0) return false;
        }
        return true;
    }

    /** {@link #PE$SNL_RECIPE_SLOT} of that slot's own class, resolved once; null when SNL does not have it any more. */
    private static Field pe$ncRecipeSlot(Object inv) {
        if (pe$ncItemInventoryMissing || inv == null) return null;
        if (pe$ncItemInventory == null) {
            try {
                pe$ncItemInventory = inv.getClass().getField(PE$SNL_RECIPE_SLOT);
            } catch (NoSuchFieldException e) {
                pe$ncItemInventoryMissing = true;
                PELogger.getLogger().warn("Cannot read " + PE$SNL_RECIPE_SLOT + " of a pattern slot of this hatch:"
                        + " a finished not-consumed input will be kept in its slot instead of being returned to the"
                        + " network (" + e + ")");
                return null;
            }
        }
        return pe$ncItemInventory;
    }

    @Override
    public void pe$ncInvalidate() {
        resetCraftingInputRecipeMap();
    }

    @Override
    public long pe$ncNow() {
        final TileEntity self = pe$tile();
        final World world = self == null ? null : self.getWorldObj();
        return world == null ? 0L : world.getTotalWorldTime();
    }

    private Iterator<? extends IDualInputInventoryWithPattern> pe$inventories() {
        final IDualInputHatchWithPattern self = (IDualInputHatchWithPattern) (Object) this;
        final Iterator<? extends IDualInputInventoryWithPattern> it = self.inventories();
        return it == null ? Collections.<IDualInputInventoryWithPattern>emptyList().iterator() : it;
    }

    /** The pattern slot object, in the two terms this side needs; null for anything else the hatch iterates. */
    private NcSlotLease.SlotOwner owner(IDualInputInventoryWithPattern inv) {
        return inv instanceof NcSlotLease.SlotOwner ? (NcSlotLease.SlotOwner) inv : null;
    }

    /** The slot of that pattern. Identity first: the CPU hands back the very instance the hatch stored. */
    private NcSlotLease.SlotOwner pe$ownerOf(ICraftingPatternDetails details) {
        NcSlotLease.SlotOwner fallback = null;
        final Iterator<? extends IDualInputInventoryWithPattern> it = pe$inventories();
        while (it.hasNext()) {
            final NcSlotLease.SlotOwner owner = owner(it.next());
            if (owner == null) continue;
            final ICraftingPatternDetails mine = owner.pe$ncPattern();
            if (mine == details) return owner;
            if (fallback == null && details.equals(mine)) fallback = owner;
        }
        return fallback;
    }

    private TileEntity pe$tile() {
        final IGregTechTileEntity base = ((IMetaTileEntity) (Object) this).getBaseMetaTileEntity();
        return base instanceof TileEntity ? (TileEntity) base : null;
    }

    private NcSlotLease pe$lease() {
        if (pe$ncLease == null) pe$ncLease = new NcSlotLease();
        return pe$ncLease;
    }
}
