package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.junit.Test;

public class PeHatchDataStickTest {

    private static final int RED = 7;
    private static final int PAN = 8;
    private static final Set<HatchRole> STOCK = EnumSet.of(HatchRole.DUAL_INPUT_ME, HatchRole.PATTERN_INPUT,
        HatchRole.HOT_INGOT_ZERO_COOLING, HatchRole.HOT_INGOT_HEAT_TRANSFER, HatchRole.WIRELESS_SEND_HATCH,
        HatchRole.SELF_CONTROL_REACTOR);

    @Test
    public void copiesSettingsAndBothMaskWordsAndRejectsWrongTierOrVersion() {
        final long[] registered = HatchRole.newMask();
        final long[] active = HatchRole.newMask();
        HatchRole.set(registered, HatchRole.DUAL_INPUT_ME);
        HatchRole.set(registered, HatchRole.WIRELESS_SEND_HATCH);
        HatchRole.set(active, HatchRole.WIRELESS_SEND_HATCH);
        // A valid detached role can be active without appearing in GT's registration mask.
        HatchRole.set(active, HatchRole.SELF_CONTROL_REACTOR);
        final NBTTagCompound settings = new NBTTagCompound();
        settings.setBoolean("peInputIsolated", true);
        settings.setInteger("peStockingCircuit", 24);
        final NBTTagCompound payload = PeHatchDataStick.encode(PAN, registered, active, settings,
            PeHatchDataStick.emptyStocking(256));
        assertTrue(PeHatchDataStick.isHatchConfig(payload));
        assertFalse(PeHatchDataStick.isHatchConfig(new NBTTagCompound()));
        final PeHatchDataStick.Config config = PeHatchDataStick.decode(payload, PAN, STOCK, 256, 24);
        assertNotNull(config);
        assertArrayEquals(registered, config.registered);
        assertArrayEquals(active, config.active);
        assertEquals(settings, config.settings);
        assertNull(PeHatchDataStick.decode(payload, RED, STOCK, 64, 8));
        payload.setInteger("version", 2);
        assertNull(PeHatchDataStick.decode(payload, PAN, STOCK, 256, 24));
    }

    @Test
    public void rejectsUnsupportedBitsRivalsUnregisteredRolesAndMisTypedSettings() {
        final long[] registered = HatchRole.newMask();
        final long[] active = HatchRole.newMask();
        final NBTTagCompound settings = new NBTTagCompound();
        final NBTTagCompound stocking = PeHatchDataStick.emptyStocking(64);
        HatchRole.set(active, HatchRole.DUAL_INPUT_ME);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
        HatchRole.set(registered, HatchRole.DUAL_INPUT_ME);
        HatchRole.set(registered, HatchRole.PATTERN_INPUT);
        HatchRole.set(active, HatchRole.PATTERN_INPUT);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
        HatchRole.clear(active, HatchRole.PATTERN_INPUT);
        HatchRole.set(registered, HatchRole.ATOM_SPECTRAL);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
        HatchRole.clear(registered, HatchRole.ATOM_SPECTRAL);
        settings.setInteger("peInputIsolated", 1);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
        settings.setBoolean("peInputIsolated", true);
        settings.setInteger("peStockingCircuit", 12);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
        settings.removeTag("peStockingCircuit");
        settings.setInteger("pcbUpgrades", 31);
        assertNull(decodeRed(PeHatchDataStick.encode(RED, registered, active, settings, stocking)));
    }

    @Test
    public void fullPanChannelsFitAndEncodedGhostTagsDoNotAliasSource() {
        final int slots = 256;
        final NBTTagCompound stock = PeHatchDataStick.emptyStocking(slots);
        final NBTTagList items = stock.getTagList("items", NBT.TAG_COMPOUND);
        final NBTTagList fluids = stock.getTagList("fluids", NBT.TAG_COMPOUND);
        for (int slot = 0; slot < slots; slot++) {
            final NBTTagCompound item = new NBTTagCompound();
            item.setShort("id", (short) 54);
            item.setShort("Damage", (short) slot);
            item.setByte("Count", (byte) 1);
            final NBTTagCompound variant = new NBTTagCompound();
            variant.setInteger("variant", slot);
            item.setTag("tag", variant);
            items.appendTag(entry(slot, item));
            final NBTTagCompound fluid = fluidMarker();
            fluid.setTag("Tag", variant.copy());
            fluids.appendTag(entry(slot, fluid));
        }
        final NBTTagCompound payload = emptyMasks(PAN, stock);
        assertNotNull(payload);
        items.getCompoundTagAt(255).getCompoundTag("marker").getCompoundTag("tag").setInteger("variant", 0);
        fluids.getCompoundTagAt(255).getCompoundTag("marker").getCompoundTag("Tag").setInteger("variant", 0);
        final NBTTagCompound encoded = payload.getCompoundTag("stocking");
        final NBTTagCompound[] decodedItems = new NBTTagCompound[slots];
        final NBTTagCompound[] decodedFluids = new NBTTagCompound[slots];
        // Keep the test detached from Forge's live item and fluid registries.
        assertTrue(PeHatchDataStick.readMarkers(encoded, "items", decodedItems, marker -> marker));
        assertTrue(PeHatchDataStick.readMarkers(encoded, "fluids", decodedFluids, marker -> marker));
        for (int slot = 0; slot < slots; slot++) {
            assertEquals(slot, decodedItems[slot].getCompoundTag("tag").getInteger("variant"));
            assertEquals(slot, decodedFluids[slot].getCompoundTag("Tag").getInteger("variant"));
        }
    }

    @Test
    public void blankRedClearsGhostsAndKeepsLegalStoredOverrides() {
        final NBTTagCompound stock = PeHatchDataStick.emptyStocking(64);
        stock.setLong("multiplier", 3L);
        final PeHatchDataStick.Config config = decodeRed(emptyMasks(RED, stock));
        assertNotNull(config);
        for (int i = 0; i < 64; i++) {
            assertNull(config.stocking.items[i]);
            assertNull(config.stocking.fluids[i]);
        }
        assertEquals(3L, config.stocking.multiplier);
        assertEquals(-1, config.stocking.minimum);
        assertEquals(0, config.stocking.refresh);
    }

    @Test
    public void rejectsWrongChannelSlotDuplicatesAndOutOfRangeGroups() {
        final NBTTagCompound stock = PeHatchDataStick.emptyStocking(64);
        final NBTTagList fluids = stock.getTagList("fluids", NBT.TAG_COMPOUND);
        final NBTTagCompound entry = entry(64, fluidMarker());
        fluids.appendTag(entry);
        assertFalse(PeHatchDataStick.readMarkers(stock, "fluids", new NBTTagCompound[64], marker -> marker));
        entry.setInteger("slot", 63);
        assertTrue(PeHatchDataStick.readMarkers(stock, "fluids", new NBTTagCompound[64], marker -> marker));
        fluids.appendTag(entry.copy());
        assertFalse(PeHatchDataStick.readMarkers(stock, "fluids", new NBTTagCompound[64], marker -> marker));
        fluids.removeTag(1);
        stock.setTag("items", fluids);
        stock.setTag("fluids", new NBTTagList());
        assertNull(decodeRed(emptyMasks(RED, stock)));
        stock.setTag("items", new NBTTagList());
        stock.getIntArray("groups")[0] = 8;
        assertNull(decodeRed(emptyMasks(RED, stock)));
    }

    @Test
    public void refusesCompressedAndUncompressedOversizeGhosts() {
        final NBTTagCompound stock = PeHatchDataStick.emptyStocking(64);
        final NBTTagCompound marker = fluidMarker();
        final NBTTagCompound variant = new NBTTagCompound();
        marker.setTag("Tag", variant);
        stock.getTagList("fluids", NBT.TAG_COMPOUND).appendTag(entry(0, marker));
        final byte[] random = new byte[40 * 1024];
        new Random(0L).nextBytes(random);
        variant.setByteArray("random", random);
        assertNull(emptyMasks(RED, stock));
        variant.setByteArray("random", new byte[300 * 1024]);
        assertNull(emptyMasks(RED, stock));
    }

    private static NBTTagCompound entry(int slot, NBTTagCompound marker) {
        final NBTTagCompound entry = new NBTTagCompound();
        entry.setInteger("slot", slot);
        entry.setTag("marker", marker);
        return entry;
    }

    private static NBTTagCompound fluidMarker() {
        final NBTTagCompound marker = new NBTTagCompound();
        marker.setString("FluidName", "water");
        marker.setInteger("Amount", 1);
        return marker;
    }

    private static NBTTagCompound emptyMasks(int tier, NBTTagCompound stock) {
        return PeHatchDataStick.encode(tier, HatchRole.newMask(), HatchRole.newMask(), new NBTTagCompound(), stock);
    }

    private static PeHatchDataStick.Config decodeRed(NBTTagCompound tag) {
        return PeHatchDataStick.decode(tag, RED, STOCK, 64, 8);
    }
}
