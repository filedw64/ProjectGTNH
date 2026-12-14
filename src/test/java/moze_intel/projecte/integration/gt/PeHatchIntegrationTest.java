package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.Iterator;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;

public class PeHatchIntegrationTest {
    private static final int DARK = MTEHatchDarkMatterSuper.PE_TIER;
    private static final int RED = MTEHatchRedMatterUltimate.PE_TIER;
    private static final int PAN = MTEHatchPanGalactic.PE_TIER;

    /** Real hatch and port constructors, with just the world tile replaced for dirty/sync notifications. */
    @Test
    public void isolationSwitchUsesTheLiveManualInventoryExactlyOnceOnEveryTier() {
        String[] description = new String[0];
        ITexture[][][] textures = new ITexture[0][0][0];
        MTEHatchProjectEBase[] hatches = {
            new MTEHatchDarkMatterSuper(MTEHatchDarkMatterSuper.PE_META_NAME, DARK, description, textures),
            new MTEHatchRedMatterUltimate(MTEHatchRedMatterUltimate.PE_META_NAME, RED, description, textures),
            new MTEHatchPanGalactic(MTEHatchPanGalactic.PE_META_NAME, PAN, description, textures) };
        for (MTEHatchProjectEBase hatch : hatches) {
            Class<?> tile = IGregTechTileEntity.class;
            hatch.setBaseMetaTileEntity((IGregTechTileEntity) Proxy.newProxyInstance(tile.getClassLoader(),
                new Class<?>[] { tile }, (proxy, method, args) -> {
                    if (method.getName().equals("getMetaTileEntity")) return hatch;
                    if (method.getReturnType() == boolean.class) return method.getName().equals("isServerSide");
                    return null;
                }));
            final boolean dark = hatch instanceof MTEHatchDarkMatterSuper;
            final HatchRole role = HatchRole.MANUAL_INPUT_4X4;
            HatchRole.set(hatch.pe$registeredRoles(), role);
            HatchRole.set(hatch.pe$activeRoles(), role);
            if (dark) {
                HatchRole.set(hatch.pe$registeredRoles(), HatchRole.MANUAL_FLUID_INPUT);
                HatchRole.set(hatch.pe$activeRoles(), HatchRole.MANUAL_FLUID_INPUT);
            }
            MTEHatchManualInputPort bus = hatch.pe$manualInputPort();
            MTEHatchManualFluidInputPort tanks = hatch.pe$manualFluidInputPort();
            assertSame(bus, hatch.pe$ports().get(role));
            assertEquals(dark ? 121 : 18, bus.pe$slotCount());
            assertEquals(dark ? 25 : 18, tanks.pe$tankCount());
            assertEquals(dark ? 12_800_000 : Integer.MAX_VALUE, tanks.pe$tankCapacity());
            ItemStack stack = new ItemStack(new Item(), 9);
            bus.setInventorySlotContents(15, stack);
            assertFalse(hatch.inventories().hasNext());
            assertTrue(hatch.pe$applyFromGui(null, 0, MTEHatchProjectEBase.PE_OP_INPUT_ISOLATION, 1));
            Iterator<? extends IDualInputInventoryWithPattern> all = hatch.inventories();
            IDualInputInventoryWithPattern view = all.next();
            assertFalse(all.hasNext());
            assertFalse(view.isEmpty());
            assertSame(stack, view.getItemInputs()[0]);
            view.getItemInputs()[0].stackSize--;
            assertEquals(8, bus.getStackInSlot(15).stackSize);
            assertSame(view, hatch.inventories().next());
            assertTrue(hatch.pe$applyFromGui(null, 0, MTEHatchProjectEBase.PE_OP_INPUT_ISOLATION, 0));
            assertFalse(hatch.inventories().hasNext());
            assertEquals(8, bus.getStackInSlot(15).stackSize);
            if (!dark) assertEquals(hatch instanceof MTEHatchPanGalactic ? 256 : 64, hatch.pe$stockingInputPort().pe$slotCount());
        }
    }

    @Test
    public void legacySaveLeavesCircuitsUnsetAndDefaultsToSharedInputsAndOnePointFive() {
        for (int tier : new int[] { DARK, RED, PAN }) {
            PeHatchInputConfig config = new PeHatchInputConfig(tier);
            config.isolated = true;
            config.setAtomMultiplier(1000);
            config.setCircuit(HatchRole.MANUAL_INPUT_4X4, 3);
            config.setCircuit(HatchRole.MANUAL_FLUID_INPUT, 5);
            config.setCircuit(HatchRole.DUAL_INPUT_ME, 9);
            config.read(new NBTTagCompound());
            assertFalse(config.isolated);
            assertEquals(1500, config.atomMultiplier());
            for (HatchRole role : HatchRole.values()) assertEquals(-1, config.circuit(role));
        }
    }

    @Test
    public void allThreePhysicalHatchesHaveExactlyTheRequestedCircuits() {
        for (int tier : new int[] { DARK, RED, PAN }) {
            PeHatchInputConfig config = new PeHatchInputConfig(tier);
            for (HatchRole role : HatchRole.values()) {
                boolean expected = tier == DARK && (role == HatchRole.MANUAL_INPUT_4X4 || role == HatchRole.MANUAL_FLUID_INPUT)
                    || tier == PAN && role == HatchRole.DUAL_INPUT_ME;
                assertEquals(expected, config.supportsCircuit(role));
                assertEquals(expected, config.setCircuit(role, 0));
                assertFalse(config.setCircuit(role, 25));
                assertFalse(config.setCircuit(role, -2));
                assertEquals(expected ? 0 : -1, config.circuit(role));
            }
        }
    }

    @Test
    public void circuitClicksCycleInBothDirectionsAndShiftClearsEvenWithASample() {
        assertEquals(24, PeHatchInputConfig.nextCircuit(-1, -1, -1));
        assertEquals(-1, PeHatchInputConfig.nextCircuit(24, 1, -1));
        assertEquals(0, PeHatchInputConfig.nextCircuit(-1, 1, -1));
        assertEquals(17, PeHatchInputConfig.nextCircuit(0, 1, 17));
        assertEquals(0, PeHatchInputConfig.nextCircuit(17, -1, 0));
        assertEquals(-1, PeHatchInputConfig.nextCircuit(12, 0, 7));
    }

    @Test
    public void standaloneCircuitsSurviveCopyIndependentlyIncludingValidCircuitZero() {
        PeHatchInputConfig dark = new PeHatchInputConfig(DARK);
        dark.setCircuit(HatchRole.MANUAL_INPUT_4X4, 0);
        dark.setCircuit(HatchRole.MANUAL_FLUID_INPUT, 24);
        dark.isolated = true;
        PeHatchInputConfig restored = roundTrip(DARK, dark, HatchRole.MANUAL_INPUT_4X4, HatchRole.MANUAL_FLUID_INPUT);
        assertTrue(restored.isolated);
        assertTrue(restored.setCircuit(HatchRole.MANUAL_FLUID_INPUT, -1));
        assertEquals(0, restored.circuit(HatchRole.MANUAL_INPUT_4X4));
        assertEquals(-1, restored.circuit(HatchRole.MANUAL_FLUID_INPUT));
        assertEquals(24, dark.circuit(HatchRole.MANUAL_FLUID_INPUT));
    }

    @Test
    public void eachTierUsesTheSameCodecForSaveAndStick() {
        PeHatchInputConfig red = new PeHatchInputConfig(RED);
        red.setAtomMultiplier(1379);
        assertEquals(1379, roundTrip(RED, red, HatchRole.ATOM_SPECTRAL).atomMultiplier());
        PeHatchInputConfig pan = new PeHatchInputConfig(PAN);
        pan.isolated = true;
        assertFalse(pan.setAtomMultiplier(1000));
        pan.setCircuit(HatchRole.DUAL_INPUT_ME, 17);
        PeHatchInputConfig restored = roundTrip(PAN, pan, HatchRole.DUAL_INPUT_ME);
        assertTrue(restored.isolated);
        assertEquals(17, restored.circuit(HatchRole.DUAL_INPUT_ME));
    }

    @Test
    public void malformedSavesCannotCreateOutOfRangeRecipesOrPhantomCircuitZero() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("peManualCircuit", "0");
        tag.setInteger("peManualFluidCircuit", 25);
        tag.setInteger("peStockingCircuit", Integer.MIN_VALUE);
        PeHatchInputConfig config = new PeHatchInputConfig(DARK);
        config.read(tag);
        assertEquals(-1, config.circuit(HatchRole.MANUAL_INPUT_4X4));
        assertEquals(-1, config.circuit(HatchRole.MANUAL_FLUID_INPUT));
        config = new PeHatchInputConfig(PAN);
        config.read(tag);
        assertEquals(-1, config.circuit(HatchRole.DUAL_INPUT_ME));
        config = new PeHatchInputConfig(RED);
        tag.setInteger("peAtomMultiplier", Integer.MIN_VALUE);
        config.read(tag);
        assertEquals(1000, config.atomMultiplier());
        tag.setInteger("peAtomMultiplier", Integer.MAX_VALUE);
        config.read(tag);
        assertEquals(1500, config.atomMultiplier());
    }

    private static PeHatchInputConfig roundTrip(int tier, PeHatchInputConfig original, HatchRole first, HatchRole... others) {
        EnumSet<HatchRole> roles = EnumSet.of(first, others);
        long[] mask = HatchRole.newMask();
        for (HatchRole role : roles) HatchRole.set(mask, role);
        NBTTagCompound saved = new NBTTagCompound();
        original.write(saved);
        final int slots = tier == PAN ? 256 : tier == RED ? 64 : 0;
        NBTTagCompound stick = PeHatchDataStick.encode(tier, mask, mask, saved,
            slots == 0 ? null : PeHatchDataStick.emptyStocking(slots));
        PeHatchDataStick.Config copy = PeHatchDataStick.decode(stick, tier, roles, slots, tier == PAN ? 24 : 8);
        assertNotNull(copy);
        for (HatchRole role : roles) assertTrue(HatchRole.has(copy.active, role));
        PeHatchInputConfig restored = new PeHatchInputConfig(tier);
        restored.read(copy.settings);
        for (HatchRole role : roles) assertEquals(original.circuit(role), restored.circuit(role));
        return restored;
    }
}
