package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony;

/** Routes registered ports into the lists GT5U actually reads. Patterns keep their own dual slots. */
final class PeInputRouting {
    private PeInputRouting() {}

    static List<IDualInputInventoryWithPattern> extra(MTEHatchProjectEBase host) {
        if (!host.pe$inputIsolated()) return Collections.emptyList();
        final MTEHatchManualInputPort items = host.pe$manualInputPortIfAny();
        final MTEHatchManualFluidInputPort fluids = host.pe$manualFluidInputPortIfAny();
        final MTEHatchStockingInputPort stock = host.pe$stockingInputPortIfAny();
        if ((items == null || !items.functional()) && (fluids == null || !fluids.functional())
            && (stock == null || !stock.functional())) return Collections.emptyList();
        return host.pe$isolatedInput;
    }

    static List<IDualInputInventoryWithPattern> isolated(MTEHatchProjectEBase host) {
        return Collections.singletonList(new Isolated(host));
    }

    /** One attempt per physical hatch. Only live, mutable recipe views can pay a material cost. */
    private static final class Isolated implements IDualInputInventoryWithPattern {
        private final MTEHatchProjectEBase host;
        Isolated(MTEHatchProjectEBase host) { this.host = host; }

        @Override public boolean shouldBeCached() { return false; }
        @Override public GTDualInputPattern getPatternInputs() { return new GTDualInputPattern(getItemInputs(), getFluidInputs()); }
        @Override public boolean isEmpty() {
            if (!host.pe$inputIsolated()) return true;
            final MTEHatchManualInputPort items = host.pe$manualInputPortIfAny();
            if (items != null && items.functional() && !items.isEmpty()) return false;
            final MTEHatchStockingInputPort stock = host.pe$stockingInputPortIfAny();
            if (stock != null && stock.functional() && !stock.isEmpty()) return false;
            final MTEHatchManualFluidInputPort fluids = host.pe$manualFluidInputPortIfAny();
            if (fluids != null && fluids.functional()) {
                for (FluidStack tank : fluids.getStoredFluid()) if (tank != null && tank.amount > 0) return false;
            }
            return true;
        }

        @Override public ItemStack[] getItemInputs() {
            if (!host.pe$inputIsolated()) return new ItemStack[0];
            List<ItemStack> result = new ArrayList<>();
            final MTEHatchManualInputPort items = host.pe$manualInputPortIfAny();
            if (items != null && items.functional()) Collections.addAll(result, items.getItemInputs());
            final MTEHatchManualFluidInputPort fluids = host.pe$manualFluidInputPortIfAny();
            if (fluids != null && fluids.functional() && fluids.role() == HatchRole.MANUAL_FLUID_INPUT) {
                final ItemStack circuit = host.pe$inputCircuitStack(HatchRole.MANUAL_FLUID_INPUT);
                if (circuit != null) result.add(circuit);
            }
            final MTEHatchStockingInputPort stock = host.pe$stockingInputPortIfAny();
            if (stock != null && stock.functional() && stock.pe$hasWindow()) Collections.addAll(result, stock.getItemInputs());
            return result.toArray(new ItemStack[result.size()]);
        }

        @Override public FluidStack[] getFluidInputs() {
            if (!host.pe$inputIsolated()) return new FluidStack[0];
            List<FluidStack> result = new ArrayList<>();
            final MTEHatchManualFluidInputPort fluids = host.pe$manualFluidInputPortIfAny();
            if (fluids != null && fluids.functional()) {
                for (FluidStack tank : fluids.getStoredFluid()) if (tank != null && tank.amount > 0) result.add(tank);
            }
            final MTEHatchStockingInputPort stock = host.pe$stockingInputPortIfAny();
            if (stock != null && stock.functional() && stock.pe$hasWindow()) Collections.addAll(result, stock.getFluidInputs());
            return result.toArray(new FluidStack[result.size()]);
        }
    }

    // Bits describe list membership, not role masks. The Eye has a custom reader and forbids all dual hatches.
    static final int DUAL = 1, BUS = 2, TANKS = 4, STOCK = 8;
    static int routes(boolean eye, boolean isolated, boolean pattern, boolean manual, boolean darkFluid,
        boolean darkFluidCircuit, boolean assembly, boolean stocking) {
        if (eye) return (manual ? BUS : 0) | (darkFluid ? TANKS : 0);
        if (isolated) return pattern || manual || darkFluid || stocking ? DUAL : 0;
        return (pattern ? DUAL : 0) | (manual || darkFluidCircuit ? BUS : 0)
            | (darkFluid || assembly && manual ? TANKS : 0) | (stocking ? STOCK : 0);
    }

    private static int routes(MTEMultiBlockBase machine, MTEHatchProjectEBase host) {
        boolean dark = host instanceof MTEHatchDarkMatterSuper;
        boolean darkFluid = dark && host.pe$isRegistered(HatchRole.MANUAL_FLUID_INPUT);
        return routes(machine instanceof MTEEyeOfHarmony, host.pe$inputIsolated(),
            host.pe$isRegistered(HatchRole.PATTERN_INPUT) && !host.pe$nyarActive(),
            host.pe$isRegistered(HatchRole.MANUAL_INPUT_4X4), darkFluid,
            darkFluid && host.pe$roleEnabled(HatchRole.MANUAL_FLUID_INPUT) && host.pe$inputCircuit(HatchRole.MANUAL_FLUID_INPUT) >= 0,
            !dark, host.pe$isRegistered(HatchRole.DUAL_INPUT_ME));
    }

    static boolean matches(MTEMultiBlockBase machine, MTEHatchProjectEBase host) {
        int wanted = routes(machine, host);
        return machine.mDualInputHatches.contains(host) == ((wanted & DUAL) != 0)
            && machine.mInputBusses.contains(host.pe$manualInputPortIfAny()) == ((wanted & BUS) != 0)
            && machine.mInputHatches.contains(host.pe$manualFluidInputPortIfAny()) == ((wanted & TANKS) != 0)
            && PeNyarInputs.matches(machine, host, (wanted & STOCK) != 0);
    }

    static void sync(MTEMultiBlockBase machine, MTEHatchProjectEBase host) {
        final int wanted = routes(machine, host);
        set(machine.mDualInputHatches, host, (wanted & DUAL) != 0);
        final boolean bus = (wanted & BUS) != 0;
        set(machine.mInputBusses, bus ? host.pe$manualInputPort() : host.pe$manualInputPortIfAny(), bus);
        final boolean tanks = (wanted & TANKS) != 0;
        set(machine.mInputHatches, tanks ? host.pe$manualFluidInputPort() : host.pe$manualFluidInputPortIfAny(), tanks);
        if ((wanted & STOCK) != 0) PeNyarInputs.attach(machine, host);
        else PeNyarInputs.detach(machine, host);
    }

    private static <T> void set(List<T> list, T port, boolean wanted) {
        if (port == null) return;
        if (!wanted) list.remove(port);
        else if (!list.contains(port)) list.add(port);
    }

    static void detach(MTEMultiBlockBase machine, MTEHatchProjectEBase host) {
        machine.mDualInputHatches.remove(host);
        set(machine.mInputBusses, host.pe$manualInputPortIfAny(), false);
        set(machine.mInputHatches, host.pe$manualFluidInputPortIfAny(), false);
        PeNyarInputs.detach(machine, host);
    }
}
