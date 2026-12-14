package moze_intel.projecte.integration.gt;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.GZIPOutputStream;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.FluidStack;

/** The GT copy payload is a separate format from the tile save. */
final class PeHatchDataStick {

    private static final String TYPE_PREFIX = "projecte.hatch.config.";
    private static final int VERSION = 1;
    // The legacy item NBT packet uses a signed short for compressed size. Leave room for the display tag.
    private static final int MAX_COMPRESSED_BYTES = 30 * 1024;
    private static final int MAX_RAW_BYTES = 256 * 1024;
    private static final String SETTINGS = "settings";
    private static final String STOCKING = "stocking";
    private static final String REGISTERED = "registered";
    private static final String ACTIVE = "active";

    private PeHatchDataStick() {}

    static String identifier(int tier) {
        return TYPE_PREFIX + tier;
    }

    static boolean isHatchConfig(NBTTagCompound tag) {
        return tag != null && tag.hasKey("type", NBT.TAG_STRING) && tag.getString("type").startsWith(TYPE_PREFIX);
    }

    static NBTTagCompound encode(int tier, long[] registered, long[] active, NBTTagCompound settings,
        NBTTagCompound stocking) {
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString("type", identifier(tier));
        tag.setInteger("version", VERSION);
        HatchRole.pe$writeMask(tag, REGISTERED, registered);
        HatchRole.pe$writeMask(tag, ACTIVE, active);
        tag.setTag(SETTINGS, settings);
        if (stocking != null) tag.setTag(STOCKING, stocking);
        return fits(tag) ? (NBTTagCompound) tag.copy() : null;
    }

    /** Validate every part before returning a detached candidate. No game state is changed during decoding. */
    static Config decode(NBTTagCompound tag, int tier, Set<HatchRole> supported, int stockingSlots, int stockingGroups) {
        if (tag == null || !tag.hasKey("type", NBT.TAG_STRING) || !identifier(tier).equals(tag.getString("type"))
            || !tag.hasKey("version", NBT.TAG_INT) || tag.getInteger("version") != VERSION
            || !tag.hasKey(SETTINGS, NBT.TAG_COMPOUND) || !fits(tag)) return null;
        for (int word = 0; word < HatchRole.words(); word++) {
            if (!tag.hasKey(REGISTERED + word, NBT.TAG_LONG) || !tag.hasKey(ACTIVE + word, NBT.TAG_LONG)) return null;
        }
        final long[] registered = HatchRole.pe$readMask(tag, REGISTERED);
        final long[] active = HatchRole.pe$readMask(tag, ACTIVE);
        if (!validMasks(registered, active, supported)) return null;

        final NBTTagCompound settings = tag.getCompoundTag(SETTINGS);
        if (!validSettings(settings, tier, supported)) return null;

        final Stocking stocking;
        if (stockingSlots > 0) {
            if (!tag.hasKey(STOCKING, NBT.TAG_COMPOUND)) return null;
            stocking = readStocking(tag.getCompoundTag(STOCKING), stockingSlots, stockingGroups);
            if (stocking == null) return null;
        } else {
            if (tag.hasKey(STOCKING)) return null;
            stocking = null;
        }
        return new Config(registered, active, (NBTTagCompound) settings.copy(), stocking);
    }

    private static boolean validMasks(long[] registered, long[] active, Set<HatchRole> supported) {
        final long[] allowed = HatchRole.newMask();
        for (HatchRole role : supported) {
            if (role.implemented()) HatchRole.set(allowed, role);
        }
        final long[] activeWithoutRegistration = HatchRole.newMask();
        for (HatchRole role : supported) {
            switch (role.target()) {
                case PRIVATE_IC2_REACTOR, PRIVATE_BLOOD_ALTAR, PRIVATE_RITUAL_STONE ->
                    HatchRole.set(activeWithoutRegistration, role);
                default -> { }
            }
        }
        for (int word = 0; word < HatchRole.words(); word++) {
            if (((registered[word] | active[word]) & ~allowed[word]) != 0L
                || (active[word] & ~(registered[word] | activeWithoutRegistration[word])) != 0L) {
                return false;
            }
        }
        return !(HatchRole.has(active, HatchRole.PATTERN_INPUT) && HatchRole.has(active, HatchRole.DUAL_INPUT_ME))
            && !(HatchRole.has(active, HatchRole.HOT_INGOT_ZERO_COOLING)
                && HatchRole.has(active, HatchRole.HOT_INGOT_HEAT_TRANSFER));
    }

    static boolean changed(Config config, long[] registered, long[] active, HatchRole role) {
        return HatchRole.has(config.registered, role) != HatchRole.has(registered, role)
            || HatchRole.has(config.active, role) != HatchRole.has(active, role);
    }

    // The writer in the hatch names each portable parameter. Enforce the same closed list on the read side.
    private static boolean validSettings(NBTTagCompound tag, int tier, Set<HatchRole> supported) {
        for (String key : tag.func_150296_c()) {
            final boolean valid = switch (key) {
                case "peInputIsolated", "childInherit" -> bool(tag, key);
                case "peManualCircuit" -> tier == 6 && integer(tag, key, -1, 24);
                case "peManualFluidCircuit" -> tier == 6 && integer(tag, key, -1, 24);
                case "peStockingCircuit" -> tier == 8 && integer(tag, key, -1, 24);
                case "peAtomMultiplier" -> integer(tag, key, 1000, 1500)
                    && (supported.contains(HatchRole.ATOM_SPECTRAL) || tag.getInteger(key) == 1500);
                case "harmonyTime" -> supported.contains(HatchRole.BOUNDLESS_HARMONY)
                    && integer(tag, key, 1, Integer.MAX_VALUE);
                case "harmonyChance" -> supported.contains(HatchRole.BOUNDLESS_HARMONY) && integer(tag, key, 0, 10000);
                case "harmonyParallel" -> supported.contains(HatchRole.BOUNDLESS_HARMONY) && integer(tag, key, 1, 1 << 30);
                case "harmonySpacetime" -> supported.contains(HatchRole.BOUNDLESS_HARMONY) && bool(tag, key);
                case "spectralExponent" -> supported.contains(HatchRole.SPECTRAL_DECOMPOSITION)
                    && integer(tag, key, 500, 1500) && PeHatchArithmetic.snapExponent(tag.getInteger(key)) == tag.getInteger(key);
                case "spectralOrder" -> supported.contains(HatchRole.SPECTRAL_DECOMPOSITION) && integer(tag, key, 0, 1);
                case "airMode" -> supported.contains(HatchRole.AIR_INTAKE) && integer(tag, key, 0, 2);
                case "requiredComputation" -> supported.contains(HatchRole.CLOUD_CLIENT) && tag.hasKey(key, NBT.TAG_LONG);
                case "debugComputation" -> tier == 8 && supported.contains(HatchRole.DEBUG_DATA_HATCH)
                    && tag.hasKey(key, NBT.TAG_LONG);
                case "pcbA", "pcbB" -> (tier == 7 || tier == 8) && supported.contains(HatchRole.PCB_FACTORY)
                    && tag.hasKey(key, NBT.TAG_INT);
                case "pcbCelestial" -> tier == 8 && supported.contains(HatchRole.PCB_FACTORY) && bool(tag, key);
                case "beamEnergy", "beamFocus", "beamParticle" -> tier == 8
                    && supported.contains(HatchRole.QUANTUM_BEAM_EMITTER) && tag.hasKey(key, NBT.TAG_INT);
                case "beamPhoton" -> tier == 8 && supported.contains(HatchRole.QUANTUM_BEAM_EMITTER) && bool(tag, key);
                case "maintenancePercent", "maintenanceLockTicks" -> supported.contains(HatchRole.MAINTENANCE)
                    && integer(tag, key, 0, Integer.MAX_VALUE);
                case "maintenanceLock" -> supported.contains(HatchRole.MAINTENANCE) && bool(tag, key);
                case "reactorThreshold" -> supported.contains(HatchRole.SELF_CONTROL_REACTOR) && integer(tag, key, 0, 100);
                case "reactorOverclock" -> supported.contains(HatchRole.SELF_CONTROL_REACTOR) && bool(tag, key);
                default -> false;
            };
            if (!valid) return false;
        }
        return true;
    }

    private static boolean integer(NBTTagCompound tag, String key, int low, int high) {
        return tag.hasKey(key, NBT.TAG_INT) && tag.getInteger(key) >= low && tag.getInteger(key) <= high;
    }

    private static boolean bool(NBTTagCompound tag, String key) {
        return tag.hasKey(key, NBT.TAG_BYTE) && (tag.getByte(key) == 0 || tag.getByte(key) == 1);
    }

    static NBTTagCompound emptyStocking(int slots) {
        return writeStocking(new int[slots], new byte[slots], new byte[slots], new ItemStack[slots], new FluidStack[slots],
            0, 0, 0L, 0, -1, "");
    }

    static NBTTagCompound writeStocking(int[] groups, byte[] autoItems, byte[] autoFluids, ItemStack[] items,
        FluidStack[] fluids, int itemCap, int fluidCap, long multiplier, int refresh, int minimum, String oreFilter) {
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setIntArray("groups", groups.clone());
        tag.setByteArray("autoItems", autoItems);
        tag.setByteArray("autoFluids", autoFluids);
        tag.setInteger("itemCap", itemCap);
        tag.setInteger("fluidCap", fluidCap);
        tag.setLong("multiplier", multiplier);
        tag.setInteger("refresh", refresh);
        tag.setInteger("minimum", minimum);
        tag.setString("oreFilter", oreFilter);

        final NBTTagList itemMarkers = new NBTTagList();
        final NBTTagList fluidMarkers = new NBTTagList();
        for (int slot = 0; slot < groups.length; slot++) {
            if (items[slot] != null && items[slot].getItem() != null) {
                final NBTTagCompound marker = items[slot].writeToNBT(new NBTTagCompound());
                marker.setByte("Count", (byte) 1);
                appendMarker(itemMarkers, slot, marker);
            }
            if (fluids[slot] != null) {
                final NBTTagCompound marker = fluids[slot].writeToNBT(new NBTTagCompound());
                marker.setInteger("Amount", 1);
                appendMarker(fluidMarkers, slot, marker);
            }
        }
        tag.setTag("items", itemMarkers);
        tag.setTag("fluids", fluidMarkers);
        return tag;
    }

    private static void appendMarker(NBTTagList list, int slot, NBTTagCompound marker) {
        final NBTTagCompound entry = new NBTTagCompound();
        entry.setInteger("slot", slot);
        entry.setTag("marker", marker);
        list.appendTag(entry);
    }

    private static Stocking readStocking(NBTTagCompound tag, int slots, int groupCount) {
        final long multiplier = tag.getLong("multiplier");
        if (tag.func_150296_c().size() != 11 || !tag.hasKey("groups", NBT.TAG_INT_ARRAY)
            || !tag.hasKey("autoItems", NBT.TAG_BYTE_ARRAY) || !tag.hasKey("autoFluids", NBT.TAG_BYTE_ARRAY)
            || !integer(tag, "itemCap", 0, Integer.MAX_VALUE) || !integer(tag, "fluidCap", 0, Integer.MAX_VALUE)
            || !tag.hasKey("multiplier", NBT.TAG_LONG) || multiplier < 0L || multiplier > GTHatchConfig.MAX_STOCKING_MULTIPLIER
            || !integer(tag, "refresh", 0, GTHatchConfig.MAX_STOCKING_REFRESH)
            || !integer(tag, "minimum", -1, Integer.MAX_VALUE) || !tag.hasKey("oreFilter", NBT.TAG_STRING)
            || tag.getString("oreFilter").length() > 128) return null;
        final int[] groups = tag.getIntArray("groups");
        final byte[] autoItems = tag.getByteArray("autoItems");
        final byte[] autoFluids = tag.getByteArray("autoFluids");
        if (groups.length != slots || autoItems.length != slots || autoFluids.length != slots) return null;
        for (int slot = 0; slot < slots; slot++) {
            if (groups[slot] < 0 || groups[slot] >= groupCount || (autoItems[slot] & ~1) != 0
                || (autoFluids[slot] & ~1) != 0) return null;
        }
        final ItemStack[] items = new ItemStack[slots];
        final FluidStack[] fluids = new FluidStack[slots];
        if (!readMarkers(tag, "items", items, PeHatchDataStick::readItem)
            || !readMarkers(tag, "fluids", fluids, PeHatchDataStick::readFluid)) return null;
        return new Stocking(groups.clone(), autoItems.clone(), autoFluids.clone(), items, fluids, tag.getInteger("itemCap"),
            tag.getInteger("fluidCap"), multiplier, tag.getInteger("refresh"), tag.getInteger("minimum"), tag.getString("oreFilter"));
    }

    static <T> boolean readMarkers(NBTTagCompound tag, String key, T[] result,
        Function<NBTTagCompound, T> read) {
        if (!(tag.getTag(key) instanceof NBTTagList list) || list.tagCount() > result.length
            || (list.tagCount() > 0 && list.func_150303_d() != NBT.TAG_COMPOUND)) return false;
        for (int index = 0; index < list.tagCount(); index++) {
            final NBTTagCompound entry = list.getCompoundTagAt(index);
            if (entry.func_150296_c().size() != 2 || !integer(entry, "slot", 0, result.length - 1)
                || !entry.hasKey("marker", NBT.TAG_COMPOUND)) return false;
            final int slot = entry.getInteger("slot");
            if (result[slot] != null) return false;
            final T marker = read.apply(entry.getCompoundTag("marker"));
            if (marker == null) return false;
            result[slot] = marker;
        }
        return true;
    }

    private static ItemStack readItem(NBTTagCompound tag) {
        if (!tag.hasKey("id", NBT.TAG_SHORT) || !tag.hasKey("Damage", NBT.TAG_SHORT)
            || !tag.hasKey("Count", NBT.TAG_BYTE) || tag.getByte("Count") != 1
            || (tag.hasKey("tag") && !tag.hasKey("tag", NBT.TAG_COMPOUND))) return null;
        final ItemStack marker = ItemStack.loadItemStackFromNBT((NBTTagCompound) tag.copy());
        return marker != null && marker.getItem() != null && marker.stackSize == 1 ? marker : null;
    }

    private static FluidStack readFluid(NBTTagCompound tag) {
        if (!tag.hasKey("FluidName", NBT.TAG_STRING) || !integer(tag, "Amount", 1, 1)
            || (tag.hasKey("Tag") && !tag.hasKey("Tag", NBT.TAG_COMPOUND))) return null;
        return FluidStack.loadFluidStackFromNBT((NBTTagCompound) tag.copy());
    }

    private static boolean fits(NBTTagCompound tag) {
        try (GZIPOutputStream compressed = new GZIPOutputStream(new SizeLimit(MAX_COMPRESSED_BYTES, null))) {
            CompressedStreamTools.write(tag, new DataOutputStream(new SizeLimit(MAX_RAW_BYTES, compressed)));
            compressed.finish();
            return true;
        } catch (IOException | StackOverflowError invalid) {
            return false;
        }
    }

    private static final class SizeLimit extends OutputStream {
        private final OutputStream downstream;
        private int remaining;

        private SizeLimit(int limit, OutputStream downstream) {
            this.remaining = limit;
            this.downstream = downstream;
        }

        @Override
        public void write(int value) throws IOException {
            account(1);
            if (downstream != null) downstream.write(value);
        }

        @Override
        public void write(byte[] bytes, int start, int length) throws IOException {
            account(length);
            if (downstream != null) downstream.write(bytes, start, length);
        }

        private void account(int length) throws IOException {
            remaining -= length;
            if (remaining < 0) throw new IOException("Hatch configuration exceeds data stick capacity");
        }
    }

    static final class Config {
        final long[] registered;
        final long[] active;
        final NBTTagCompound settings;
        final Stocking stocking;

        private Config(long[] registered, long[] active, NBTTagCompound settings, Stocking stocking) {
            this.registered = registered;
            this.active = active;
            this.settings = settings;
            this.stocking = stocking;
        }
    }

    static final class Stocking {
        final int[] groups;
        final byte[] autoItems;
        final byte[] autoFluids;
        final ItemStack[] items;
        final FluidStack[] fluids;
        final int itemCap;
        final int fluidCap;
        final long multiplier;
        final int refresh;
        final int minimum;
        final String oreFilter;

        private Stocking(int[] groups, byte[] autoItems, byte[] autoFluids, ItemStack[] items, FluidStack[] fluids,
            int itemCap, int fluidCap, long multiplier, int refresh, int minimum, String oreFilter) {
            this.groups = groups;
            this.autoItems = autoItems;
            this.autoFluids = autoFluids;
            this.items = items;
            this.fluids = fluids;
            this.itemCap = itemCap;
            this.fluidCap = fluidCap;
            this.multiplier = multiplier;
            this.refresh = refresh;
            this.minimum = minimum;
            this.oreFilter = oreFilter;
        }
    }
}
