package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.List;


import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;

/**
 * One pair per controller/physical hatch. GT sees ordinary inputs (so it also reads the controller circuit),
 * but both ports project the SAME stocking window. Only the bus starts and settles it. Neither adapter owns
 * any materials, and neither exposes the ghost markers. A shared casing never requires a second world tile.
 */
public final class PeNyarInputs {
    private final MTEHatchProjectEBase owner;
    private final MTEHatchStockingInputPort stock;
    final Items items;
    final Fluids fluids;
    private boolean open;

    PeNyarInputs(MTEHatchProjectEBase owner, MTEHatchStockingInputPort stock, int tier) {
        this.owner = owner;
        this.stock = stock;
        items = new Items(tier, stock.pe$slotCount());
        fluids = new Fluids(tier);
    }

    static boolean attached(MTEMultiBlockBase machine, MTEHatchProjectEBase owner) {
        for (MTEHatchInputBus bus : machine.mInputBusses) {
            if (bus instanceof Items input && input.pair().owner == owner) return true;
        }
        return false;
    }

    static boolean matches(MTEMultiBlockBase machine, MTEHatchProjectEBase owner, boolean wanted) {
        boolean hasItems = false, hasFluids = false;
        for (MTEHatchInputBus bus : machine.mInputBusses) {
            if (bus instanceof Items input && input.pair().owner == owner) hasItems = true;
        }
        for (MTEHatchInput hatch : machine.mInputHatches) {
            if (hatch instanceof Fluids input && input.pair().owner == owner) hasFluids = true;
        }
        return hasItems == wanted && hasFluids == wanted;
    }

    static void detach(MTEMultiBlockBase machine, MTEHatchProjectEBase owner) {
        machine.mInputBusses.removeIf(bus -> bus instanceof Items input && input.pair().owner == owner);
        machine.mInputHatches.removeIf(hatch -> hatch instanceof Fluids input && input.pair().owner == owner);
    }

    static void attach(MTEMultiBlockBase machine, MTEHatchProjectEBase owner) {
        for (MTEHatchInputBus bus : machine.mInputBusses) {
            if (bus instanceof Items existing && existing.pair().owner == owner) {
                final Fluids fluid = existing.pair().fluids;
                if (!machine.mInputHatches.contains(fluid)) machine.mInputHatches.add(fluid);
                return;
            }
        }
        for (MTEHatchInput hatch : machine.mInputHatches) {
            if (hatch instanceof Fluids existing && existing.pair().owner == owner) {
                machine.mInputBusses.add(existing.pair().items);
                return;
            }
        }
        final PeNyarInputs pair = owner.pe$nyarInputs();
        machine.mInputBusses.add(pair.items);
        machine.mInputHatches.add(pair.fluids);
    }

    /** Filter only the live references in this GT colour pass. A wildcard bus may be the sole source on another colour. */
    public static void deduplicateItems(MTEMultiBlockBase machine, List<ItemStack> result) {
        if (result == null || result.isEmpty()) return;
        IdentityHashMap<ItemStack, PeNyarInputs> owners = null;
        for (MTEHatchInputBus bus : machine.mInputBusses) {
            if (!(bus instanceof Items input) || !input.pair().open) continue;
            if (owners == null) owners = new IdentityHashMap<>();
            PeNyarInputs pair = input.pair();
            for (int i = 0; i < pair.stock.pe$slotCount(); i++) {
                ItemStack stack = pair.stock.pe$nyarItemAt(i);
                if (stack != null) owners.put(stack, pair);
            }
        }
        if (owners == null || owners.isEmpty()) return;
        IdentityHashMap<ItemStack, MTEHatchInputBusME> nativeME = new IdentityHashMap<>();
        for (MTEHatchInputBus bus : machine.mInputBusses) if (bus instanceof MTEHatchInputBusME me) {
            for (int i = 0; i < me.getShadowInventorySize(); i++) {
                ItemStack stack = me.getShadowItemStack(i);
                if (stack != null) nativeME.put(stack, me);
            }
        }
        // GT already chose one native ME view for each type. Check only native stacks actually returned by GT.
        Map<GTUtility.ItemId, MTEHatchInputBusME> nativeTypes = new HashMap<>();
        for (ItemStack stack : result) if (nativeME.containsKey(stack)) nativeTypes.put(GTUtility.ItemId.createNoCopy(stack), nativeME.get(stack));
        Map<GTUtility.ItemId, List<PeNyarInputs>> seen = new HashMap<>();
        for (Iterator<ItemStack> it = result.iterator(); it.hasNext();) {
            ItemStack stack = it.next();
            PeNyarInputs pair = owners.get(stack);
            if (pair == null) continue;
            GTUtility.ItemId type = GTUtility.ItemId.createNoCopy(stack);
            MTEHatchInputBusME me = nativeTypes.get(type);
            if ((me != null && pair.stock.pe$sharesGrid(me.getProxy())) || duplicate(seen, type, pair)) it.remove();
        }
    }

    public static void deduplicateFluids(MTEMultiBlockBase machine, List<FluidStack> result) {
        if (result == null || result.isEmpty()) return;
        IdentityHashMap<FluidStack, PeNyarInputs> owners = null;
        for (MTEHatchInput hatch : machine.mInputHatches) {
            if (!(hatch instanceof Fluids input) || !input.pair().open) continue;
            if (owners == null) owners = new IdentityHashMap<>();
            PeNyarInputs pair = input.pair();
            for (FluidStack fluid : pair.stock.pe$nyarFluids()) owners.put(fluid, pair);
        }
        if (owners == null || owners.isEmpty()) return;
        IdentityHashMap<FluidStack, MTEHatchInputME> nativeME = new IdentityHashMap<>();
        for (MTEHatchInput hatch : machine.mInputHatches) if (hatch instanceof MTEHatchInputME me) {
            for (int i = 0; i < me.getShadowStoredFluidsSize(); i++) {
                FluidStack fluid = me.getShadowFluidStack(i);
                if (fluid != null) nativeME.put(fluid, me);
            }
        }
        Map<FluidStack, MTEHatchInputME> nativeTypes = new HashMap<>();
        for (FluidStack fluid : result) if (nativeME.containsKey(fluid)) nativeTypes.put(fluidType(fluid), nativeME.get(fluid));
        Map<FluidStack, List<PeNyarInputs>> seen = new HashMap<>();
        for (Iterator<FluidStack> it = result.iterator(); it.hasNext();) {
            FluidStack fluid = it.next();
            PeNyarInputs pair = owners.get(fluid);
            if (pair == null) continue;
            FluidStack type = fluidType(fluid);
            MTEHatchInputME me = nativeTypes.get(type);
            if ((me != null && pair.stock.pe$sharesGrid(me.getProxy())) || duplicate(seen, type, pair)) it.remove();
        }
    }

    // Forge FluidStack.equals ignores amount, but its 1.7.10 hashCode includes it.
    private static FluidStack fluidType(FluidStack fluid) {
        FluidStack type = fluid.copy();
        type.amount = 1;
        return type;
    }

    private static <K> boolean duplicate(Map<K, List<PeNyarInputs>> seen, K type, PeNyarInputs pair) {
        List<PeNyarInputs> earlier = seen.computeIfAbsent(type, ignored -> new ArrayList<>());
        for (PeNyarInputs other : earlier) if (pair.stock.pe$sharesStock(other.stock)) return true;
        earlier.add(pair);
        return false;
    }

    final class Items extends MTEHatchInputBus implements IRecipeProcessingAwareHatch {
        Items(int tier, int count) {
            super("pe.nyar.items", tier, count + 1, new String[0], new ITexture[0][0][0]);
        }

        PeNyarInputs pair() { return PeNyarInputs.this; }

        @Override public void startRecipeProcessing() {
            open = false;
            if (owner.pe$inputIsolated() || !stock.functional()) return;
            stock.pe$beginRecipe();
            open = true;
        }

        @Override public CheckRecipeResult endRecipeProcessing(MTEMultiBlockBase controller) {
            if (!open) return CheckRecipeResultRegistry.SUCCESSFUL;
            open = false;
            final CheckRecipeResult recipe = controller.getCheckRecipeResult();
            final CheckRecipeResult failure = stock.pe$endRecipe(controller, recipe != null && recipe.wasSuccessful());
            return failure == null ? CheckRecipeResultRegistry.SUCCESSFUL : failure;
        }

        @Override public ItemStack getStackInSlot(int index) {
            if (!open || owner.pe$inputIsolated() || !stock.functional()) return null;
            if (index == stock.pe$slotCount()) return stock.pe$windowCircuit();
            final ItemStack live = stock.pe$nyarItemAt(index);
            if (live == null || live.stackSize <= 0) return null;
            return live;
        }

        @Override public int getCircuitSlot() { return getSizeInventory(); }
        @Override public boolean allowSelectCircuit() { return false; }
        @Override public void updateSlots() {} // Sorting/clamping a real GT bus would corrupt the frozen exposure.
        @Override public void setInventorySlotContents(int index, ItemStack stack) {}
        @Override public ItemStack decrStackSize(int index, int amount) {
            final ItemStack live = getStackInSlot(index);
            return live == null || live.stackSize <= 0 || amount <= 0 ? null : live.splitStack(Math.min(amount, live.stackSize));
        }
    }

    final class Fluids extends MTEHatchMultiInput {
        Fluids(int tier) {
            super("pe.nyar.fluids", 1, tier, new String[0], new ITexture[0][0][0]);
        }

        PeNyarInputs pair() { return PeNyarInputs.this; }

        @Override public FluidStack[] getStoredFluid() {
            if (!open || owner.pe$inputIsolated() || !stock.functional()) return new FluidStack[0];
            return stock.pe$nyarFluids();
        }

        @Override public FluidStack drain(ForgeDirection side, FluidStack wanted, boolean doDrain) {
            if (wanted == null || wanted.amount <= 0) return null;
            for (FluidStack live : getStoredFluid()) {
                if (live == null || !live.isFluidEqual(wanted) || live.amount < wanted.amount) continue;
                final FluidStack taken = wanted.copy();
                if (doDrain) live.amount -= taken.amount;
                return taken;
            }
            return null;
        }

        @Override public int fill(FluidStack offered, boolean doFill) { return 0; }
        @Override public void updateSlots() {}
    }
}
