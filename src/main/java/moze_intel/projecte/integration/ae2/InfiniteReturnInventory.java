package moze_intel.projecte.integration.ae2;

import appeng.api.config.Actionable;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.helpers.DualityInterface;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.util.item.AEItemStack;
import net.minecraft.item.ItemStack;

/**
 * Return area of the unlimited tier: a bounded buffer in front of the grid item inventory.
 *
 * <p>{@code getSizeInventory()} is the 9 slots of 695 DualityInterface:113, not an unlimited number, because it is what
 * the machine standing next to the interface walks (695 AEBaseInvTile:57-80 forwards to {@code getInternalInventory},
 * i.e. 695 DualityInterface:600-602, and 695 InventoryAdaptor:95-98 only builds an adaptor for a non empty inventory).
 * Those 9 slots are the fallback: every write is offered to the network first and only what the network refuses stays in
 * the slot, so a full grid degrades to exactly the behaviour of the finite tiers instead of voiding items.</p>
 *
 * <p>The recursion guard is the {@code pushing} flag. Injecting into the grid can route back into this very inventory - a
 * storage bus on this interface, or another interface of the same network - and an unguarded write would call itself
 * until the stack overflows. The re-entrant write lands in the buffer instead, and the outer injection still owns the
 * accounting, so the item exists exactly once.</p>
 *
 * <p>It lives here rather than next to {@code InterfaceMixin}: 0.8 refuses to load a plain class that sits in a declared
 * mixin package and is referenced from mixin code, and this class is instantiated by the mixin.</p>
 */
public final class InfiniteReturnInventory extends AppEngInternalInventory {

    /**
     * What the mixin adds to {@code DualityInterface} so this inventory can reach the grid, without either side having
     * to hold a cached handle: 695 DualityInterface:131-136 keeps one pass-through whose internal monitor is replaced on
     * every grid change (695:580-590), and what the interface has to inject into is always its current value.
     */
    public interface Network {
        IMEInventory<IAEItemStack> pe$networkInventory();
    }

    private final DualityInterface host;
    private boolean pushing;

    /** Starts detached: the caller fills it and attaches the owner afterwards (695 AppEngInternalInventory:246). */
    public InfiniteReturnInventory(DualityInterface host, int buffer) {
        super(null, buffer);
        this.host = host;
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        // Read the grid handle on every write instead of holding one: the pass-through outlives grid changes, its target
        // does not, and holding a stale monitor would inject into a network this interface has already left.
        final IMEInventory<IAEItemStack> network = stack == null || this.pushing || !(this.host instanceof Network)
                ? null
                : ((Network) this.host).pe$networkInventory();
        if (network == null) {
            super.setInventorySlotContents(slot, stack);
            return;
        }
        this.pushing = true;
        try {
            final IAEItemStack refused = network.injectItems(
                    AEItemStack.create(stack.copy()), Actionable.MODULATE, this.host.getActionSource());
            super.setInventorySlotContents(slot, refused == null ? null : refused.getItemStack());
        } finally {
            this.pushing = false;
        }
    }
}
