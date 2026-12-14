package moze_intel.projecte.integration.gt;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import cpw.mods.fml.common.registry.GameRegistry;

import moze_intel.projecte.integration.Integration;

import vazkii.botania.api.mana.IManaPool;
import vazkii.botania.common.block.tile.mana.TilePool;
import vazkii.botania.common.core.helper.ItemNBTHelper;
import vazkii.botania.common.item.ItemTwigWand;

/**
 * <b>The only seam between this mod's super hatches and Botania, and the only class allowed to import
 * {@code vazkii.botania.*}.</b> The block side calls in here and never names a Botania type, so every public signature
 * takes or returns {@link Object}, {@code int[]}, {@link String} or a plain Minecraft type. This class is loaded whether
 * or not Botania is installed, so a missing class must not break its caller: every method starts with
 * {@link #pe$present()} and returns its neutral value when Botania is absent.
 *
 * <p><b>Two layers of safety, and only two.</b> The {@link #pe$present()} guard covers the ordinary "mod not installed"
 * case. A {@code LinkageError} catch covers the odd case where the flag says present but one Botania class the JVM needs
 * cannot be linked yet. Nothing else is caught: an NPE raised by a real caller during a feature phase is a bug that has
 * to surface, not a state to swallow.</p>
 *
 * <p><b>Checked against {@code Botania-1.12.28-GTNH-sources.jar}.</b> The wand is
 * {@code vazkii.botania.common.item.ItemTwigWand} ({@code :50}) with the keys {@code boundTileX}/{@code boundTileY}/
 * {@code boundTileZ} ({@code :56-58}) read through {@code ItemNBTHelper.getInt} ({@code :278-280}), unbound being
 * {@code posY == -1} ({@code :279}). The pool tile is {@code vazkii.botania.common.block.tile.mana.TilePool}
 * ({@code :60}), which implements {@code IManaPool}; the pool is therefore recognised by {@code instanceof IManaPool} and
 * the tile class is never named. The special flower is matched by registry name only, the pair the config's
 * {@code nbtWhitelist} defaults already assume ({@code Botania:specialFlower} plus an NBT {@code type}).</p>
 *
 * <p><b>Why the cap comes from the tile field and not from the API.</b> The mana API has no capacity accessor:
 * {@code IManaPool} only adds {@code isOutputtingPower()}, and {@code IManaReceiver} offers {@code isFull()},
 * {@code recieveMana(int)} and {@code canRecieveManaFromBursts()} - nothing that answers how much room is left. The cap
 * is therefore read from the concrete tile: {@code public int manaCap = -1;} ({@code :85}) is filled by a placed pool on
 * its first tick ({@code :188-189}), and {@link TilePool#MAX_MANA} ({@code :62}) is the stand-in {@link #pe$cap} reports
 * while it is still at {@code -1}. Free space is derived, never read: {@code cap - getCurrentMana()} ({@code :378}),
 * where {@code recieveMana(int)} ({@code :106}) clamps to {@code manaCap} itself, so a single call per fill is enough.
 * {@code TilePool}'s stored mana ({@code int mana;} {@code :82}) is never touched - it is package private and has no
 * setter.</p>
 *
 * <p><b>Nothing is written while that cap is still unset.</b> {@code manaCap = -1} ({@code :85}) means "this tile has not
 * run a tick yet", not "capacity is minus one". {@code recieveMana(int)} stores
 * {@code max(0, min(getCurrentMana() + mana, manaCap))} ({@code :106-107}), so <b>every</b> call - positive, negative or
 * zero - would store {@code 0} and empty the pool, and {@code isFull()} ({@code :100-103}, {@code getCurrentMana() >=
 * manaCap}) would answer {@code true} while it did. A chunk that loads with a full pool can therefore be emptied by this
 * seam before {@code updateEntity} ({@code :188-189}) has set the cap. All three writers below ask {@link #pe$usableCap}
 * first and answer their neutral value - {@code 0}, {@code 0}, {@code false} - without calling {@code recieveMana}; half a
 * second later the tile has ticked and the same call is safe. That is also why the fill path asks the helper and not
 * {@link #pe$cap}: a stand-in capacity must never be used as an amount to receive.</p>
 */
public final class PeBotaniaLink {

    private PeBotaniaLink() {}

    /**
     * What {@link #pe$usableCap} answers while the tile has not set its cap yet: the tile's own value
     * ({@code TilePool.java:85}), never a capacity.
     */
    private static final int PE_CAP_UNKNOWN = -1;

    /** Whether Botania is installed in this game; {@code false} makes every method below return its neutral value. */
    public static boolean pe$present() {
        return Integration.botania;
    }

    /** Whether the stack is Botania's wand of the forest, the item that binds to a mana pool. */
    public static boolean pe$isWand(ItemStack stack) {
        if (!pe$present() || stack == null) return false;
        try {
            return stack.getItem() instanceof ItemTwigWand;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * The block position the wand is bound to as {@code {x, y, z}}, or {@code null} for an unbound wand (its
     * {@code boundTileY} is {@code -1}) and for anything that is not a wand.
     */
    public static int[] pe$wandBinding(ItemStack stack) {
        if (!pe$isWand(stack)) return null;
        try {
            final int y = ItemNBTHelper.getInt(stack, "boundTileY", -1);
            if (y == -1) return null;
            return new int[] { ItemNBTHelper.getInt(stack, "boundTileX", 0), y,
                ItemNBTHelper.getInt(stack, "boundTileZ", 0) };
        } catch (LinkageError absent) {
            return null;
        }
    }

    /** The mana pool tile at that position in that world as an {@link Object}, or {@code null} when there is none there. */
    public static Object pe$poolAt(World w, int x, int y, int z) {
        if (!pe$present() || w == null) return null;
        try {
            final TileEntity tile = w.getTileEntity(x, y, z);
            return tile instanceof IManaPool ? tile : null;
        } catch (LinkageError absent) {
            return null;
        }
    }

    /** The mana currently stored in the pool, or {@code 0} when the reference is not a pool. */
    public static int pe$poolMana(Object pool) {
        if (!pe$present() || !(pool instanceof IManaPool)) return 0;
        try {
            return ((IManaPool) pool).getCurrentMana();
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /**
     * The mana cap of the concrete pool tile <b>for reporting</b>: its own {@code manaCap} once set,
     * {@link TilePool#MAX_MANA} until then. Never used to size a write - that is {@link #pe$usableCap}'s job, because a
     * substituted capacity is not an amount the tile can take.
     */
    private static int pe$cap(Object pool) {
        if (!(pool instanceof TilePool)) return 0;
        final int cap = ((TilePool) pool).manaCap;
        return cap > 0 ? cap : TilePool.MAX_MANA;
    }

    /**
     * The cap a write may rely on: the tile's own {@code manaCap}, or {@link #PE_CAP_UNKNOWN} while that field is still
     * {@code -1}. A receive into a pool in that state stores {@code 0} ({@code TilePool.java:106-107}), so every writer
     * asks this first and returns its neutral value instead of touching the tile.
     */
    private static int pe$usableCap(Object pool) {
        if (!(pool instanceof TilePool)) return 0;
        final int cap = ((TilePool) pool).manaCap;
        return cap > 0 ? cap : PE_CAP_UNKNOWN;
    }

    /** The mana the pool can hold - its cap - or {@code 0} when the reference is not a pool. */
    public static int pe$poolCapacity(Object pool) {
        if (!pe$present() || !(pool instanceof IManaPool)) return 0;
        try {
            return pe$cap(pool);
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /** Adds up to {@code amount} mana, returning how much the pool actually took - {@code 0} when full or not a pool. */
    public static int pe$addMana(Object pool, int amount) {
        if (!pe$present() || amount <= 0 || !(pool instanceof IManaPool)) return 0;
        try {
            final int cap = pe$usableCap(pool);
            // 未初始化的池子会把任何一次 recieveMana 都存成 0（TilePool.java:106-107）：这一笔宁可不做，也不能清空它。
            if (cap == PE_CAP_UNKNOWN) return 0;
            final IManaPool manaPool = (IManaPool) pool;
            final int before = manaPool.getCurrentMana();
            final int offer = Math.min(amount, cap - before);
            if (offer <= 0) return 0;
            manaPool.recieveMana(offer);
            return Math.min(offer, Math.max(0, manaPool.getCurrentMana() - before));
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /**
     * <b>Subtracts up to {@code amount} mana from the pool</b> and answers how much the pool actually gave up - {@code 0}
     * when Botania is absent, when the reference is not a pool, and when {@code amount} is not positive.
     *
     * <p>The take is the same call the two write paths above make, with the <b>sign flipped</b>:
     * {@code TilePool.recieveMana} stores {@code max(0, min(getCurrentMana() + amount, manaCap))}, so a negative amount is
     * a clamped take - it can neither push the pool below zero nor exceed the cap, which is why the clamp stays the tile's
     * job here as much as it is above. The answer is read back from the tile instead of assumed, and that read lies on
     * one pool: {@code TilePool.getCurrentMana()} answers {@link TilePool#MAX_MANA} for the <b>creative</b> pool
     * ({@code BlockPool} meta 1) whatever it holds, so the delta comes back {@code 0} although the take really did
     * decrement the stored field - this return value must never be read as "was I actually paid".</p>
     *
     * <p>An uninitialised pool is left alone for the same reason {@link #pe$addMana} leaves it alone:
     * {@code recieveMana(-taken)} would store {@code 0} just as readily as a positive amount, so a take before the tile's
     * first tick would empty the pool and then report that it took nothing.</p>
     */
    public static int pe$takeMana(Object pool, int amount) {
        if (!pe$present() || amount <= 0 || !(pool instanceof IManaPool)) return 0;
        try {
            // 未初始化：负数额的 recieveMana 同样是清零（TilePool.java:106-107），所以这里一律不动。
            if (pe$usableCap(pool) == PE_CAP_UNKNOWN) return 0;
            final IManaPool manaPool = (IManaPool) pool;
            final int before = manaPool.getCurrentMana();
            final int taken = Math.min(amount, before);
            if (taken <= 0) return 0;
            manaPool.recieveMana(-taken);
            return Math.min(taken, Math.max(0, before - manaPool.getCurrentMana()));
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /**
     * Fills the pool to its capacity in one receive, returning whether it is full afterwards.
     *
     * <p><b>A pool whose cap is still unset is not written at all, and answers {@code false}.</b> Such a tile reports
     * {@code manaCap == -1} until its first {@code updateEntity} ({@code TilePool.java:85} and {@code :188-189}), so the
     * receive would store {@code max(0, min(mana + before, -1)) = 0} ({@code :106-107}) and empty the pool instead of
     * filling it - while {@code isFull()} ({@code :100-103}) calls that "full". Half a second later the tile has ticked,
     * and the answer for a pool whose cap is known is {@code getCurrentMana() >= cap}, as it always was.</p>
     */
    public static boolean pe$fillPool(Object pool) {
        if (!pe$present() || !(pool instanceof IManaPool)) return false;
        try {
            final int cap = pe$usableCap(pool);
            // 报价本身会把未初始化的池子清零（TilePool.java:106-107），所以这一 tick 只能拒答，不能"填"。
            if (cap == PE_CAP_UNKNOWN) return false;
            final IManaPool manaPool = (IManaPool) pool;
            final int before = manaPool.getCurrentMana();
            final int space = cap - before;
            if (space > 0) manaPool.recieveMana(space);
            return manaPool.getCurrentMana() >= cap;
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * Whether the stack is Botania's special flower item. Matched by registry name, so no Botania type is touched and a
     * Botania that is absent simply fails the name check.
     */
    public static boolean pe$isSpecialFlower(ItemStack stack) {
        if (!pe$present() || stack == null) return false;
        final Item item = stack.getItem();
        if (item == null) return false;
        final GameRegistry.UniqueIdentifier id = GameRegistry.findUniqueIdentifierFor(item);
        return id != null && "Botania".equalsIgnoreCase(id.modId) && "specialFlower".equals(id.name);
    }

    /** The special flower's NBT {@code type} string, or {@code null} when the stack carries none. */
    public static String pe$flowerType(ItemStack stack) {
        if (!pe$present() || stack == null) return null;
        final NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey("type")) return null;
        return tag.getString("type");
    }
}
