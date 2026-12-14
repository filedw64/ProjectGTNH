package moze_intel.projecte.integration.gt;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/**
 * <b>The five grant bits of one block, and the one transaction that moves them.</b> The mask is a plain {@code int} of
 * {@link PePcbUpgrade} ordinals - five bits, unlike the two role masks, which are {@code long} because role 31 is the
 * first row whose bit does not fit an {@code int} - and it is persisted as one NBT integer on the hatch itself
 * ({@link #NBT_KEY}), so a grant outlives the machine it was bought for, a chunk unload and a broken controller.
 *
 * <p><b>Buying is one transaction or none at all.</b> {@link #install} reads the whole price off the player's main
 * inventory first and only writes when every line of it is covered, so a row a player is one stack short of takes nothing
 * - the alternative, paying part of a price, would leave a player with no row and no material to buy it with later.
 * Nothing is ever refunded: a grant is permanent by definition.</p>
 */
public final class PePcbState {

    /** The NBT slot of the mask, written by {@code MTEHatchProjectEBase#saveNBTData} on all three blocks. */
    public static final String NBT_KEY = "pePcbUpgrades";

    /** {@link #install} answered with a refusal: the row's own prerequisite is not granted yet. */
    public static final int PE_REFUSED_PREREQUISITE = -1;
    /** {@link #install} answered with a refusal: the player's inventory does not cover the whole price. */
    public static final int PE_REFUSED_MATERIALS = -2;
    /** {@link #install} answered with a refusal: the row is granted already and nothing is charged for it. */
    public static final int PE_REFUSED_GRANTED = -3;

    private static final int PE_ALL_BITS;

    static {
        int bits = 0;
        for (PePcbUpgrade upgrade : PePcbUpgrade.values()) bits |= 1 << upgrade.ordinal();
        PE_ALL_BITS = bits;
    }

    private PePcbState() {}

    /** The one bit of a row. */
    public static int bit(PePcbUpgrade upgrade) {
        return upgrade == null ? 0 : 1 << upgrade.ordinal();
    }

    public static boolean has(int mask, PePcbUpgrade upgrade) {
        return upgrade != null && (mask & bit(upgrade)) != 0;
    }

    /** Drops every bit this build does not know: a tag written by a newer one cannot leak a row into the machine. */
    public static int sanitize(int mask) {
        return mask & PE_ALL_BITS;
    }

    /**
     * <b>The structure tier a mask unlocks, for display only: 0, 1, 2 or 3.</b> Zero means "nothing is granted", which is
     * the state a machine with no grant has to keep behaving in exactly as GregTech wrote it - no piece skipped. One is the
     * base structure, which every PCB factory has and no row sells; each of the two shell rows adds one.
     *
     * <p><b>This decides no admission.</b> It is what the two GUI lines show ({@code PEGTHatchClient} and
     * {@code PePcbGrants#levelFor}) and nothing more: the bio and the two coolant rows are orthogonal to the shell tiers,
     * so a mask holding only those reports 1 whatever the structure looks like, and reading it to refuse a machine was a
     * bug. Whether a piece may be skipped is {@link PePcbGrants#skips}'s question alone.</p>
     */
    public static int level(int mask) {
        final int sanitized = sanitize(mask);
        if (sanitized == 0) return 0;
        return 1 + (has(sanitized, PePcbUpgrade.TIER2) ? 1 : 0) + (has(sanitized, PePcbUpgrade.TIER3) ? 1 : 0);
    }

    public static int read(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(NBT_KEY)) return 0;
        return sanitize(tag.getInteger(NBT_KEY));
    }

    public static void write(NBTTagCompound tag, int mask) {
        if (tag != null) tag.setInteger(NBT_KEY, sanitize(mask));
    }

    /**
     * Grants {@code upgrade} to the block holding {@code mask}, charging the player's main inventory for it.
     *
     * @return the new mask, or one of {@link #PE_REFUSED_PREREQUISITE}, {@link #PE_REFUSED_MATERIALS},
     *         {@link #PE_REFUSED_GRANTED}
     */
    public static int install(EntityPlayer player, int mask, PePcbUpgrade upgrade) {
        if (player == null || upgrade == null || player.inventory == null) return PE_REFUSED_MATERIALS;
        final int current = sanitize(mask);
        if (has(current, upgrade)) return PE_REFUSED_GRANTED;
        final PePcbUpgrade prerequisite = upgrade.prerequisite();
        if (prerequisite != null && !has(current, prerequisite)) return PE_REFUSED_PREREQUISITE;
        final List<PePcbUpgrade.Cost> costs = upgrade.costs();
        // Two passes, read then write: a price that is one stack short must take nothing at all.
        for (int i = 0; i < costs.size(); i++) {
            final PePcbUpgrade.Cost cost = costs.get(i);
            if (count(player, cost.stack) < cost.amount) return PE_REFUSED_MATERIALS;
        }
        for (int i = 0; i < costs.size(); i++) {
            final PePcbUpgrade.Cost cost = costs.get(i);
            take(player, cost.stack, cost.amount);
        }
        return current | bit(upgrade);
    }

    /** Whether the player's main inventory covers a row's whole price; the panel's "ready" line reads this. */
    public static boolean affordable(EntityPlayer player, PePcbUpgrade upgrade) {
        if (player == null || upgrade == null || player.inventory == null) return false;
        final List<PePcbUpgrade.Cost> costs = upgrade.costs();
        for (int i = 0; i < costs.size(); i++) {
            final PePcbUpgrade.Cost cost = costs.get(i);
            if (count(player, cost.stack) < cost.amount) return false;
        }
        return true;
    }

    /** Main inventory only: the hotbar, the backpack and the armour slots are all {@code mainInventory}. */
    private static int count(EntityPlayer player, ItemStack sample) {
        final ItemStack[] main = player.inventory.mainInventory;
        int total = 0;
        for (int i = 0; i < main.length; i++) {
            final ItemStack stack = main[i];
            if (stack == null || stack.stackSize <= 0 || !sameItem(stack, sample)) continue;
            total += stack.stackSize;
        }
        return total;
    }

    private static void take(EntityPlayer player, ItemStack sample, int amount) {
        int left = amount;
        final ItemStack[] main = player.inventory.mainInventory;
        for (int i = 0; i < main.length && left > 0; i++) {
            final ItemStack stack = main[i];
            if (stack == null || !sameItem(stack, sample)) continue;
            final int taken = Math.min(left, stack.stackSize);
            stack.stackSize -= taken;
            left -= taken;
            if (stack.stackSize <= 0) main[i] = null;
        }
        player.inventory.markDirty();
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        return a.getItem() != null && a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage();
    }
}
