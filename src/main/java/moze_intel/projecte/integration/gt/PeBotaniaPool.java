package moze_intel.projecte.integration.gt;

import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * <b>The binding rules of one super hatch's mana pool, written down once.</b> The three coordinates of that pool live on
 * the block - they are saved and loaded with it - and this class is stateless: it searches for the pool a click binds,
 * it validates a triple against a world, and it answers the status line a panel shows. The mana producers, the alchemy
 * chambers and the red matter tier all say "binding with the wand of the forest"; every one of them asks here, so there is
 * one set of rules instead of three that drift.
 *
 * <p><b>No Botania type appears in any signature</b>, the same contract {@link PeBotaniaLink} carries: a pool is an
 * {@link Object} that the seam recognised through {@code instanceof IManaPool}, never a Botania class. This class
 * therefore loads whether or not Botania is installed, and every method answers its neutral value - {@code null},
 * {@code false}, a line beginning with "unbound" - while Botania is absent.</p>
 *
 * <p><b>The position comes from the world and never from the wand, and that is a correction.</b> Binding a pool with the
 * wand of the forest is impossible as Botania is written, so nothing here reads the wand's NBT: {@code TilePool} is
 * declared {@code implements IManaPool, IDyablePool, IKeyLocked, ISparkAttachable, IThrottledPacket}
 * ({@code TilePool.java:60}) and is <b>not</b> {@code IWandBindable} - only {@code TileSpreader}, {@code TileLightRelay}
 * and {@code TileSpecialFlower} are (grep {@code implements .*IWandBindable}) - and the wand's own use
 * ({@code ItemTwigWand.java:67-85}) turns a sneak click on a second position into {@code bindTo} on the tile it
 * <em>already holds</em>, or, when that tile is not {@code IWandBindable}, into {@code setBoundTile(stack, 0, -1, 0)},
 * which is a clear. Shift-right-clicking a spreader and then a pool therefore leaves the wand at {@code 0, -1, 0} - the
 * state a player reported - so a binding read off the wand could never name a pool. A plain click walks the block's
 * own facing instead ({@link #pe$poolFrom}), front first and then its opposite, and a sneak click clears the triple.</p>
 *
 * <p><b>The unbound state is a negative y, and the canonical value is {@code -1}.</b> Not {@code 0}: a real pool can stand
 * at y=0, x=0 or z=0. {@code -1} is exactly the value the wand writes for "nothing bound" ({@code ItemTwigWand.java:84}),
 * so a stored triple and a player's wand-side habit use one convention. {@code x} and {@code z} carry no meaning while y
 * is the sentinel.</p>
 *
 * <p><b>Every method here answers about the world now, never a cached result.</b> The block re-validates its triple about
 * once a second and drops the binding when this class stops seeing a pool - the lease rule {@code PeStarCrushing} and
 * {@code PeBloodMagicLink} follow for their own bindings: re-validated, never assumed.</p>
 */
public final class PeBotaniaPool {

    /**
     * The y coordinate that means "no pool bound". {@code -1} because that is the wand's own value for "nothing bound"
     * ({@code ItemTwigWand.java:84}), so a stored triple and a player's wand-side habit say the same thing. Any negative y
     * is read as unbound: it is never a position a pool can stand at, and a hand-edited tag must not be able to name one.
     */
    public static final int PE_POOL_UNBOUND_Y = -1;

    private PeBotaniaPool() {}

    /**
     * The pool at that triple as an {@link Object}, or {@code null} while nothing is bound there - a negative y, a
     * missing world, a chunk that is not loaded, a tile that is gone, a tile that is not a mana pool, or a game without
     * Botania.
     */
    public static Object pe$pool(World w, int x, int y, int z) {
        if (w == null || y < 0) return null;
        return PeBotaniaLink.pe$poolAt(w, x, y, z);
    }

    /** Whether that triple still names a mana pool in that world, i.e. whether a binding may be kept. */
    public static boolean pe$valid(World w, int x, int y, int z) {
        return pe$pool(w, x, y, z) != null;
    }

    /**
     * Whether that triple can be answered <em>at all</em> right now - <b>{@code false} while its chunk is not loaded</b>.
     *
     * <p>{@link #pe$valid} answers {@code false} both for "the pool is gone" and for "nobody has looked yet", and a lease
     * that cannot tell those two apart throws away a perfectly good binding every time the pool's chunk unloads (a machine
     * that keeps its chunk loaded next to a pool that does not is exactly that case). So the block keeps a binding whose
     * chunk is merely unloaded and drops it only on this answer being {@code true} and {@link #pe$valid} still being
     * {@code false}.</p>
     */
    public static boolean pe$loaded(World w, int x, int y, int z) {
        return w != null && y >= 0 && w.blockExists(x, y, z);
    }

    /**
     * How far one step of the binding ray advances, in blocks: four samples per block, so no one-block pool is stepped
     * over.
     */
    private static final double PE_POOL_RAY_STEP = 0.25D;

    /**
     * How far the binding ray reaches from the clicked block's centre, in blocks. One named constant, so the reach can be
     * tuned in one place later.
     */
    public static final int PE_POOL_RAY_LENGTH = 16;

    /**
     * <b>The first mana pool along one block's own facing</b>, as {@code {x, y, z}}, or {@code null} when that direction
     * carries none within {@link #PE_POOL_RAY_LENGTH} blocks. This is the pool a plain wand click binds; the caller offers
     * the two ends of the same axis, {@code getFrontFacing()} first and {@code getBackFacing()} second and last, because
     * a player reasonably takes either end of the block's axis to be "the way this hatch points".
     *
     * <p><b>The direction comes from the block, never from the player, and that is a correction.</b> A first version
     * traced the clicking player's {@code Entity#getLookVec()}. That cannot work: the player right-clicks the hatch, so
     * the look vector points <em>at</em> the hatch, and carrying that line on from the hatch's centre leads away from the
     * player and past a pool standing beside the block - in game a pool two blocks from the hatch was not found. The
     * facing is what was meant, so the caller reads {@code IGregTechTileEntity#getFrontFacing()}
     * ({@code ITurnable.java:15}) and hands the {@link ForgeDirection} down; this method only walks it. No radius around
     * the block is ever scanned.</p>
     *
     * <p><b>The walk starts at the centre of the clicked block</b> - {@code x + 0.5, y + 0.5, z + 0.5} - and advances
     * {@link #PE_POOL_RAY_STEP} blocks at a time along the facing's {@code offsetX/offsetY/offsetZ}. Four samples per
     * block for {@link #PE_POOL_RAY_LENGTH} blocks is 64 steps; every sample is floored to its block and asked of the
     * seam ({@link PeBotaniaLink#pe$poolAt}), and the first sample that answers a pool wins, so the walk stops at the
     * nearest pool on that axis.</p>
     *
     * <p><b>The clicked block is never asked about itself.</b> The centre sits half a block from the face, so the first
     * samples still floor into this block - for a negative offset the sample at exactly half a block lands on the face and
     * floors back here. Those samples are skipped while the walk itself goes on, so the first block really asked is a
     * neighbour on that axis.</p>
     *
     * <p><b>An unloaded chunk is stepped over, never loaded.</b> {@code World#blockExists} is asked before any tile is, so
     * a click cannot pull a chunk in, and such a sample answers "no pool" while the walk continues to its limit. A walk
     * that leaves the loaded area therefore finds nothing beyond that border; it does not stop there, because the axis
     * may cross a corner of an unloaded chunk and come back into a loaded one, and a pool past that corner is a fair
     * answer.</p>
     *
     * <p>Answers {@code null} while Botania is absent, or for a facing with no offset at all, so a game without it - or a
     * tile whose facing never arrived - binds nothing.</p>
     */
    public static int[] pe$poolFrom(World w, int x, int y, int z, ForgeDirection facing) {
        if (w == null || facing == null || !PeBotaniaLink.pe$present()) return null;
        if (facing.offsetX == 0 && facing.offsetY == 0 && facing.offsetZ == 0) return null;
        final int steps = (int) Math.round(PE_POOL_RAY_LENGTH / PE_POOL_RAY_STEP);
        final double originX = x + 0.5D;
        final double originY = y + 0.5D;
        final double originZ = z + 0.5D;
        for (int i = 1; i <= steps; i++) {
            final double reach = i * PE_POOL_RAY_STEP;
            final int poolX = MathHelper.floor_double(originX + facing.offsetX * reach);
            final int poolY = MathHelper.floor_double(originY + facing.offsetY * reach);
            final int poolZ = MathHelper.floor_double(originZ + facing.offsetZ * reach);
            // Skipped, not asked: this block questions the axis it points along, never itself. And only a loaded chunk can
            // testify, while a click must never load one - the same query pe$loaded asks.
            if ((poolX == x && poolY == y && poolZ == z) || !w.blockExists(poolX, poolY, poolZ)) continue;
            if (PeBotaniaLink.pe$poolAt(w, poolX, poolY, poolZ) != null) return new int[] { poolX, poolY, poolZ };
        }
        return null;
    }

    /**
     * One short line for a panel: the bound pool's coordinates with the mana and the cap it holds, or the reason the
     * binding is not usable. Plain text and not a language key, deliberately - this piece of infrastructure adds no GUI
     * element and may not touch a lang file, and a caller that later wants a translated line can branch on
     * {@link #pe$valid} instead of parsing this string.
     */
    public static String pe$status(World w, int x, int y, int z) {
        if (y < 0) return "pe.gt.hatch.status.pool.unbound";
        if (w == null) return "pe.gt.hatch.status.pool.no_world";
        if (!PeBotaniaLink.pe$present()) return "pe.gt.hatch.status.pool.no_botania";
        // "not loaded yet" and "not a pool" are different answers, and only the second one costs the binding (pe$loaded).
        if (!pe$loaded(w, x, y, z)) return "unloaded at " + x + ", " + y + ", " + z;
        final Object pool = PeBotaniaLink.pe$poolAt(w, x, y, z);
        if (pool == null) return "no pool at " + x + ", " + y + ", " + z;
        return "pool " + x + ", " + y + ", " + z + ": " + PeBotaniaLink.pe$poolMana(pool) + "/"
            + PeBotaniaLink.pe$poolCapacity(pool);
    }
}
