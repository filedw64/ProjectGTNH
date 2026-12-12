package moze_intel.projecte.integration.ae2;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEFluidStack;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.DimensionManager;

/** World-owned data, following ae2thing's UUID/WorldSavedData design. No global save cache. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class MatterDiskStorage extends WorldSavedData {
    private static final String NAME = "ProjectE_AE_Disks";
    private static final String ID = "peDiskUUID";
    private final Map<UUID, Disk> disks = new LinkedHashMap<>();

    public MatterDiskStorage(String name) { super(name); }
    /**
     * Null while the server overworld is unavailable (not loaded yet, already unloaded, or a client world). That is a
     * temporary condition, not an error: AE2 reaches cell inventories from the grid tick (Platform.java:1317-1348
     * postChanges, TileDrive.java:300-341 updateState), so throwing here escapes into the network tick. Null is AE2's
     * documented "no inventory right now" answer (VoidCellHandler.java:26-31) and every caller null-checks it.
     */
    public static MatterDiskStorage current() {
        World world = DimensionManager.getWorld(0);
        if (world == null || world.isRemote) return null;
        MatterDiskStorage data = (MatterDiskStorage) world.mapStorage.loadData(MatterDiskStorage.class, NAME);
        if (data == null) { data = new MatterDiskStorage(NAME); world.mapStorage.setData(NAME, data); data.markDirty(); }
        return data;
    }
    public Disk disk(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound tag = stack.getTagCompound();
        UUID id;
        String value = tag.getString(ID);
        if (value.isEmpty()) { id = UUID.randomUUID(); tag.setString(ID, id.toString()); markDirty(); }
        else {
            // Never silently replace a malformed ID: that would hide existing contents.
            try { id = UUID.fromString(value); }
            catch (IllegalArgumentException e) { throw new IllegalStateException("Invalid ProjectE disk UUID: " + value, e); }
        }
        Disk disk = disks.get(id);
        if (disk == null) { disk = new Disk(); disks.put(id, disk); markDirty(); }
        return disk;
    }
    public static boolean emptyForRecipe(ItemStack stack) {
        if (!stack.hasTagCompound()) return true;
        NBTTagCompound tag = stack.getTagCompound();
        // Recipes that discard identity must reject identified disks on both sides.
        // Tier upgrades preserve the complete tag in AEContent.getCraftingResult.
        return tag.getString(ID).isEmpty();
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        disks.clear();
        NBTTagList list = tag.getTagList("disks", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            UUID id = UUID.fromString(entry.getString("uuid"));
            if (disks.containsKey(id)) throw new IllegalStateException("Duplicate ProjectE disk UUID " + id);
            Disk disk = new Disk();
            for (StorageChannel channel : StorageChannel.values()) readList(disk.list(channel), entry.getTagList(channel.name(), 10), channel);
            disks.put(id, disk);
        }
    }
    @Override public void writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<UUID, Disk> disk : disks.entrySet()) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("uuid", disk.getKey().toString());
            for (StorageChannel channel : StorageChannel.values()) {
                NBTTagList stacks = new NBTTagList();
                for (Object obj : disk.getValue().list(channel)) {
                    IAEStack stack = (IAEStack) obj;
                    if (stack.getStackSize() <= 0) continue;
                    NBTTagCompound value = new NBTTagCompound(); stack.writeToNBT(value); stacks.appendTag(value);
                }
                entry.setTag(channel.name(), stacks);
            }
            list.appendTag(entry);
        }
        tag.setTag("disks", list);
        tag.setInteger("format", 2);
    }
    private static void readList(IItemList target, NBTTagList list, StorageChannel channel) {
        for (int i = 0; i < list.tagCount(); i++) {
            IAEStack stack = channel == StorageChannel.ITEMS
                    ? AEItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i))
                    : AEFluidStack.loadFluidStackFromNBT(list.getCompoundTagAt(i));
            if (stack != null && stack.getStackSize() > 0) target.add(stack);
        }
    }
    public static final class Disk {
        private final IItemList items = StorageChannel.ITEMS.createList();
        private final IItemList fluids = StorageChannel.FLUIDS.createList();
        private BigInteger cachedCount;
        private long cachedTypes;
        public IItemList list(StorageChannel channel) { return channel == StorageChannel.ITEMS ? items : fluids; }
        private void invalidateStatistics() { cachedCount = null; }
        public void changed(BigInteger oldCount, BigInteger newCount) {
            if (cachedCount == null) return;
            cachedCount = cachedCount.add(newCount.subtract(oldCount));
            if (oldCount.signum() == 0 && newCount.signum() > 0) cachedTypes++;
            if (oldCount.signum() > 0 && newCount.signum() == 0) cachedTypes--;
        }
        /** Shared budget: one item or one mB is one unit. Cached and updated incrementally. */
        public BigInteger count() {
            if (cachedCount != null) return cachedCount;
            BigInteger used = BigInteger.ZERO;
            long types = 0;
            for (StorageChannel channel : StorageChannel.values()) {
                for (Object value : list(channel)) {
                    BigInteger count = ExactAmounts.get((IAEStack) value);
                    if (count.signum() <= 0) continue;
                    types++;
                    used = used.add(count);
                }
            }
            cachedCount = used;
            cachedTypes = types;
            return used;
        }
        public long types() { count(); return cachedTypes; }
    }
}
