package moze_intel.projecte.integration.ae2;

import java.math.BigInteger;
import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import net.minecraft.item.ItemStack;

/** All handlers of one UUID share the world's authoritative item and fluid lists. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class MatterCellInventory implements IMEInventory {
    private final ISaveProvider host;
    private final StorageChannel channel;
    private final AETier tier;
    private final MatterDiskStorage manager;
    private final MatterDiskStorage.Disk disk;
    private final IItemList contents;

    public MatterCellInventory(ItemStack cell, ISaveProvider host, StorageChannel channel) {
        this.host = host;
        this.channel = channel;
        tier = ((ItemMatterCell) cell.getItem()).tier;
        manager = MatterDiskStorage.current();
        disk = manager.disk(cell);
        contents = disk.list(channel);
        if (host != null) host.saveChanges(this);
    }
    public long usedBytes() { return ExactAmounts.saturated(disk.count()); }
    public long typeCount() { return disk.types(); }
    private void save() { manager.markDirty(); if (host != null) host.saveChanges(this); }
    @Override public IAEStack injectItems(IAEStack input, Actionable mode, BaseActionSource source) {
        if (input == null || ExactAmounts.get(input).signum() <= 0) return input;
        if (input instanceof appeng.api.storage.data.IAEItemStack
                && ((appeng.api.storage.data.IAEItemStack) input).getItem() instanceof ItemMatterCell) return input;
        IAEStack existing = contents.findPrecise(input);
        BigInteger old = ExactAmounts.get(existing);
        BigInteger offered = ExactAmounts.get(input);
        BigInteger accepted = MatterCapacity.accepted(tier.ordinal(), disk.count(), old, offered);
        if (mode == Actionable.MODULATE && accepted.signum() > 0) {
            BigInteger next = old.add(accepted);
            if (existing == null) contents.add(ExactAmounts.set(input.copy(), accepted));
            else ExactAmounts.set(existing, next);
            disk.changed(old, next);
            save();
        }
        return accepted.equals(offered) ? null : ExactAmounts.set(input.copy(), offered.subtract(accepted));
    }
    @Override public IAEStack extractItems(IAEStack request, Actionable mode, BaseActionSource source) {
        if (request == null || ExactAmounts.get(request).signum() <= 0) return null;
        IAEStack found = contents.findPrecise(request);
        BigInteger old = ExactAmounts.get(found);
        if (old.signum() <= 0) return null;
        BigInteger taken = old.min(ExactAmounts.get(request));
        if (mode == Actionable.MODULATE) {
            BigInteger next = old.subtract(taken);
            ExactAmounts.set(found, next);
            disk.changed(old, next);
            save();
        }
        return ExactAmounts.set(request.copy(), taken);
    }
    @Override public IItemList getAvailableItems(IItemList out, int iteration) {
        for (Object value : contents) if (ExactAmounts.get((IAEStack) value).signum() > 0) out.add(((IAEStack) value).copy());
        return out;
    }
    @Override public IAEStack getAvailableItem(IAEStack request, int iteration) {
        IAEStack found = contents.findPrecise(request);
        return found == null || found.getStackSize() <= 0 ? null : found.copy();
    }
    @Override public StorageChannel getChannel() { return channel; }
    public int status() {
        if (tier == AETier.DARK && disk.count().compareTo(ExactAmounts.MAX) >= 0) return 4;
        return disk.count().signum() == 0 ? 1 : 2;
    }
}
