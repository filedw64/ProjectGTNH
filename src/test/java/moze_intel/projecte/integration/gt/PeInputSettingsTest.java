package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

public class PeInputSettingsTest {

    @Test
    public void tierDimensionsAndRolesMatchTheManualPages() {
        assertEquals(121, MTEHatchDarkMatterSuper.PE_MANUAL_SLOTS);
        assertEquals(25, MTEHatchDarkMatterSuper.PE_MANUAL_FLUID_SLOTS);
        assertEquals(18, MTEHatchRedMatterUltimate.PE_MANUAL_SLOTS);
        assertEquals(18, MTEHatchRedMatterUltimate.PE_MANUAL_FLUID_SLOTS);
        assertEquals(18, MTEHatchPanGalactic.PE_MANUAL_SLOTS);
        assertEquals(18, MTEHatchPanGalactic.PE_MANUAL_FLUID_SLOTS);
        assertEquals(HatchRole.MANUAL_FLUID_INPUT, MTEHatchManualFluidInputPort.pe$fluidRole(MTEHatchDarkMatterSuper.PE_TIER));
        assertEquals(HatchRole.MANUAL_INPUT_4X4, MTEHatchManualFluidInputPort.pe$fluidRole(MTEHatchRedMatterUltimate.PE_TIER));
        assertEquals(HatchRole.MANUAL_INPUT_4X4, MTEHatchManualFluidInputPort.pe$fluidRole(MTEHatchPanGalactic.PE_TIER));
    }

    @Test
    public void eachTierUsesItsCapacityInTheGTFluidHandler() {
        assertEquals(12_800_000, fluidPort(25, MTEHatchDarkMatterSuper.PE_TIER).pe$tankCapacity());
        assertEquals(Integer.MAX_VALUE, fluidPort(18, MTEHatchRedMatterUltimate.PE_TIER).getCapacity());
        assertEquals(Integer.MAX_VALUE, fluidPort(18, MTEHatchPanGalactic.PE_TIER).pe$tankCapacity());
    }

    @Test
    public void fullAssemblyTankEntriesRoundTripWithIndexAndTagWhileRoleIsOff() {
        // Plain JUnit has no registered Forge fluids. Exercise both sides of the slot codec up to registry lookup.
        MTEHatchManualFluidInputPort port = fluidPort(18, MTEHatchRedMatterUltimate.PE_TIER);
        assertFalse(port.functional());
        assertEquals(0, port.getStoredFluid().length);
        NBTTagList tanks = new NBTTagList();
        for (int i = 0; i < 18; i++) {
            MTEHatchManualFluidInputPort.pe$appendTank(tanks, i, fluidTag(Integer.MAX_VALUE, i));
        }
        MTEHatchManualFluidInputPort.pe$appendTank(tanks, 18, fluidTag(1, 18));
        NBTTagCompound saved = new NBTTagCompound();
        saved.setTag(MTEHatchManualFluidInputPort.NBT_TANKS, tanks);
        NBTTagCompound[] restored = new NBTTagCompound[18];
        port.pe$readTankEntries(saved, (slot, tag) -> restored[slot] = tag);
        for (int i = 0; i < 18; i++) {
            assertEquals(Integer.MAX_VALUE, restored[i].getInteger("Amount"));
            assertEquals(i, restored[i].getCompoundTag("Tag").getInteger("variant"));
        }
    }

    @Test
    public void legacyDarkTankKeepsItsIndexEvenWhenOnlyEntriesArePresent() {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setInteger("tank", 24);
        entry.setTag("fluid", fluidTag(12_800_000, 24));
        NBTTagList tanks = new NBTTagList();
        tanks.appendTag(entry);
        MTEHatchManualFluidInputPort.pe$appendTank(tanks, 0, fluidTag(12_800_001, 0));
        MTEHatchManualFluidInputPort.pe$appendTank(tanks, 1, fluidTag(-1, 1));
        NBTTagCompound saved = new NBTTagCompound();
        saved.setTag("tanks", tanks);
        NBTTagCompound[] restored = new NBTTagCompound[25];
        fluidPort(25, MTEHatchDarkMatterSuper.PE_TIER).pe$readTankEntries(saved, (slot, tag) -> restored[slot] = tag);
        assertNull(restored[0]);
        assertNull(restored[1]);
        assertEquals(12_800_000, restored[24].getInteger("Amount"));
    }

    private static NBTTagCompound fluidTag(int amount, int variant) {
        NBTTagCompound fluid = new NBTTagCompound();
        fluid.setString("FluidName", "water");
        fluid.setInteger("Amount", amount);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("variant", variant);
        fluid.setTag("Tag", tag);
        return fluid;
    }

    private static MTEHatchManualFluidInputPort fluidPort(int tanks, int tier) {
        return new MTEHatchManualFluidInputPort(null, tanks, tier, new String[0]);
    }
}
