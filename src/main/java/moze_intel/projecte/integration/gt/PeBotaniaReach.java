package moze_intel.projecte.integration.gt;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import vazkii.botania.api.mana.IManaReceiver;
import vazkii.botania.api.subtile.ISubTileContainer;
import vazkii.botania.api.subtile.SubTileEntity;
import vazkii.botania.api.subtile.SubTileGenerating;
import vazkii.botania.common.block.ModBlocks;

/**
 * <b>The second seam of this line, and the two Botania facts {@link PeBotaniaLink} does not publish.</b> Like
 * {@code PeBotaniaLink} this class is loaded whether or not Botania is installed, so every public signature takes or
 * returns {@code Object}, {@code int}, {@link ItemStack} or a plain Minecraft type, and every body starts with
 * {@link PeBotaniaLink#pe$present()} and has a {@code LinkageError} catch: a missing Botania answers the neutral value
 * instead of throwing into a block's tick.
 *
 * <p><b>Why a seam of its own.</b> Two rules of the three mana modules (rows 44 to 46) cannot be expressed through
 * {@code PeBotaniaLink}: the <b>passive-flower death sequence</b> of one tile, and the <b>mana feed of a terra plate or a
 * rune altar</b>. {@code PeBotaniaLink} knows only mana pools ({@code IManaPool}) and flower <em>items</em>; the death
 * sequence needs the flower <em>tile</em> ({@link SubTileGenerating#isPassiveFlower()}) and the machine feed needs the
 * wider {@code IManaReceiver}. Extending that class is not this pass's to do, so the two new facts land here and nowhere
 * else: no other class of this mod names a {@code vazkii.botania} type for them.</p>
 *
 * <p><b>The wither is Botania's own sequence, not an approximation.</b> {@code SubTileGenerating.java:97-108} (the server
 * side half of {@code onUpdate}) withers a flower whose passive decay counter passed the config balance like this: play
 * the block-break aux effect {@code 2001} with the flower block's id, then - and only then - leave
 * {@code Blocks.deadbush} when the block below is a solid top face, or air when it is not. Nothing is dropped. That is
 * exactly what {@link #pe$witherPassiveFlower} reproduces, once its {@code isPassiveFlower()} predicate answered
 * {@code true} - the predicate of {@code SubTileGenerating.java:166}, overridden by
 * {@code SubTilePassiveGenerating.java:18} (and answered per flower by {@code SubTileDaybloom.java:101-103}, which is why
 * a prime daybloom is <em>not</em> passive). The mod's real callers of that predicate are
 * {@code SubTileGenerating.java:97}, {@code :194} and {@code :208} plus the cross-flower sweep of
 * {@code SubTileRafflowsia.java:55-58} - a {@code getSubTile()} walk that tests
 * {@code instanceof SubTileGenerating && isPassiveFlower()} before it touches the tile. This method uses the same walk.
 * The decay counter itself ({@code passiveDecayTicks}, persisted under {@code TAG_PASSIVE_DECAY_TICKS},
 * {@code :194-212}) is deliberately <b>not</b> read or written: the sweep kills outright instead of ageing, so a flower
 * that leaves the cube is exactly as old as it was.</p>
 *
 * <p><b>The machine feed is one {@code recieveMana} call, clamped by the tile.</b> A terra plate stores its progress in
 * {@code mana} and finishes on its own tick once {@code mana >= MAX_MANA} ({@code TileTerraPlate.java:82-92},
 * {@code MAX_MANA = TilePool.MAX_MANA / 2} = {@link PeBotaniaRecipes#PE_TERRASTEEL_MANA}); a rune altar stores
 * {@code manaToGet} - {@code getManaUsage()} of its current recipe - and its {@code recieveMana} clamps to exactly that
 * ({@code TileRuneAltar.java:344-346}, {@code :416}). One oversized call therefore lands on the cap and not past it, on
 * both machines, which is why this class never needs to read a capacity: the tile is the clamp.</p>
 */
public final class PeBotaniaReach {

    /** One receive that is larger than any Botania mana sink but cannot overflow the tile's own {@code mana + amount}. */
    public static final int PE_RECEIVE_MAX = Integer.MAX_VALUE / 2;

    /**
     * What a {@link #pe$machineAt}, {@link #pe$adjacentMachine} or {@link #pe$machineFrom} found: the tile, the
     * {@code PeBotaniaRecipes.PE_MACHINE_*} kind, and where it stands.
     */
    public static final class Target {

        /** The tile as an {@code Object}: no Botania type crosses this seam's signature. */
        public final Object tile;
        /** {@link PeBotaniaRecipes#PE_MACHINE_TERRA_PLATE} or {@link PeBotaniaRecipes#PE_MACHINE_RUNE_ALTAR}. */
        public final int kind;
        /**
         * The machine's position, so a click can store a <b>binding</b> - three ints that survive a chunk unload - instead
         * of holding a tile that unload drops.
         */
        public final int x;
        /** See {@link #x}. */
        public final int y;
        /** See {@link #x}. */
        public final int z;

        Target(Object tile, int kind, int x, int y, int z) {
            this.tile = tile;
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private PeBotaniaReach() {}

    // ---------------------------------------------------------------- the passive-flower death sequence

    /**
     * <b>Withers the passive generating flower at that position the way Botania itself does</b>, and answers whether it
     * was one. A tile that carries no subtile, a subtile that is not a generator, a flower whose
     * {@link SubTileGenerating#isPassiveFlower()} says {@code false} (a prime daybloom, a functional flower) and a block
     * that is not Botania's special flower at all are all left untouched.
     */
    public static boolean pe$witherPassiveFlower(World world, int x, int y, int z) {
        if (!PeBotaniaLink.pe$present() || world == null || world.isRemote) return false;
        try {
            final Block there = world.getBlock(x, y, z);
            if (there == null || there != ModBlocks.specialFlower) return false;
            final TileEntity tile = world.getTileEntity(x, y, z);
            if (!(tile instanceof ISubTileContainer)) return false;
            final SubTileEntity sub = ((ISubTileContainer) tile).getSubTile();
            if (!(sub instanceof SubTileGenerating)) return false;
            if (!((SubTileGenerating) sub).isPassiveFlower()) return false;
            // SubTileGenerating.java:102-107, in that order: the break effect, then dead bush over solid ground, else air.
            world.playAuxSFX(2001, x, y, z, Block.getIdFromBlock(there));
            final Block below = world.getBlock(x, y - 1, z);
            if (below != null && below.isSideSolid(world, x, y - 1, z, ForgeDirection.UP)) {
                world.setBlock(x, y, z, Blocks.deadbush);
            } else {
                world.setBlockToAir(x, y, z);
            }
            return true;
        } catch (LinkageError absent) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the terra plate and the rune altar

    /**
     * The y coordinate that means "no machine bound". The same {@code -1} the wand of the forest writes for "nothing bound"
     * and the pool triple uses ({@link PeBotaniaPool#PE_POOL_UNBOUND_Y}), so the two bindings of one block say "unbound" the
     * same way. Any negative y is read as unbound and the load normalises it, so a hand-edited {@code -7} cannot leave a
     * phantom triple behind.
     */
    public static final int PE_MACHINE_UNBOUND_Y = PeBotaniaPool.PE_POOL_UNBOUND_Y;

    /**
     * How far one step of the machine ray advances, in blocks: <b>the four samples per block of the pool ray</b>
     * ({@code PeBotaniaPool}'s own step, private there), so the two walks cannot step over a block the other one would see.
     * The reach is shared outright - {@link PeBotaniaPool#PE_POOL_RAY_LENGTH}.
     */
    private static final double PE_MACHINE_RAY_STEP = 0.25D;

    /**
     * The terra plate or rune altar standing <b>at</b> that position, as a {@link Target}, or {@code null}. The machine is
     * recognised by <b>block identity</b> through {@link PeBotaniaRecipes#pe$machineKind(ItemStack)} - the table this line
     * already keeps for its four Botania machines - and never by a name string, and only a tile that also answers
     * {@code IManaReceiver} is taken.
     *
     * <p><b>No chunk is loaded for the question.</b> A caller holding a stored binding asks {@link #pe$machineLoaded} first,
     * so a machine in a chunk the player walked away from is skipped instead of pulled in.</p>
     */
    public static Target pe$machineAt(World world, int x, int y, int z) {
        if (!PeBotaniaLink.pe$present() || world == null) return null;
        try {
            final Item item = Item.getItemFromBlock(world.getBlock(x, y, z));
            if (item == null) return null;
            final int kind = PeBotaniaRecipes.pe$machineKind(new ItemStack(item, 1));
            if (kind != PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE
                && kind != PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR) return null;
            final TileEntity tile = world.getTileEntity(x, y, z);
            if (!(tile instanceof IManaReceiver)) return null;
            return new Target(tile, kind, x, y, z);
        } catch (LinkageError absent) {
            return null;
        }
    }

    /**
     * The terra plate or rune altar standing on one of the six faces of that position, as a {@link Target}, or
     * {@code null}. This is the <b>fallback</b> of the explicit binding - what a player who never used the wand still gets -
     * and it is the same six-face walk as before, one {@link #pe$machineAt} per face.
     */
    public static Target pe$adjacentMachine(World world, int x, int y, int z) {
        if (!PeBotaniaLink.pe$present() || world == null) return null;
        for (int side = 0; side < 6; side++) {
            final ForgeDirection dir = ForgeDirection.VALID_DIRECTIONS[side];
            final Target found = pe$machineAt(world, x + dir.offsetX, y + dir.offsetY, z + dir.offsetZ);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * <b>The first terra plate or rune altar along one block's own facing</b>, as a {@link Target}, or {@code null} when
     * that direction carries none within {@link PeBotaniaPool#PE_POOL_RAY_LENGTH} blocks. This is the machine a plain wand
     * click binds - in the <em>same</em> click and along the <em>same</em> two rays that bind the pool: the caller offers
     * {@code getFrontFacing()} first and {@code getBackFacing()} second and last, exactly as it does for
     * {@link PeBotaniaPool#pe$poolFrom}.
     *
     * <p><b>One geometry, two questions.</b> The walk is the pool ray's, sample for sample: from the centre of the clicked
     * block ({@code x + 0.5, y + 0.5, z + 0.5}), {@link #PE_MACHINE_RAY_STEP} blocks at a time along the facing's
     * {@code offsetX/offsetY/offsetZ}, every sample floored to its block. The clicked block is never asked about itself, and
     * {@code World#blockExists} is asked before any tile is, so a click can step over an unloaded chunk but never load one -
     * the same discipline {@code pe$poolFrom} keeps. A pool and a plate on one axis therefore bind on one click.</p>
     */
    public static Target pe$machineFrom(World world, int x, int y, int z, ForgeDirection facing) {
        if (!PeBotaniaLink.pe$present() || world == null || facing == null) return null;
        if (facing.offsetX == 0 && facing.offsetY == 0 && facing.offsetZ == 0) return null;
        final int steps = (int) Math.round(PeBotaniaPool.PE_POOL_RAY_LENGTH / PE_MACHINE_RAY_STEP);
        final double originX = x + 0.5D;
        final double originY = y + 0.5D;
        final double originZ = z + 0.5D;
        for (int i = 1; i <= steps; i++) {
            final double reach = i * PE_MACHINE_RAY_STEP;
            final int machineX = MathHelper.floor_double(originX + facing.offsetX * reach);
            final int machineY = MathHelper.floor_double(originY + facing.offsetY * reach);
            final int machineZ = MathHelper.floor_double(originZ + facing.offsetZ * reach);
            // Skipped, not asked: this block questions the axis it points along, never itself (the pool ray's rule).
            if ((machineX == x && machineY == y && machineZ == z)
                || !world.blockExists(machineX, machineY, machineZ)) continue;
            final Target found = pe$machineAt(world, machineX, machineY, machineZ);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * Whether that position can be answered <em>at all</em> right now - <b>{@code false} while its chunk is not loaded</b>,
     * the twin of {@link PeBotaniaPool#pe$loaded} and there for the same reason: a lease that cannot tell "the machine is
     * gone" from "nobody has looked yet" would forget a good binding every time its chunk unloaded.
     */
    public static boolean pe$machineLoaded(World world, int x, int y, int z) {
        return world != null && y >= 0 && world.blockExists(x, y, z);
    }

    /** What a panel calls the machine of that kind; {@code "machine"} for a kind that is neither plate nor altar. */
    /** The language key of one machine kind; {@link #pe$kindName} stays the English word for the log and the tests. */
    public static String pe$kindKey(int kind) {
        return kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE ? "pe.gt.hatch.status.kind.terra"
            : "pe.gt.hatch.status.kind.rune";
    }

    public static String pe$kindName(int kind) {
        if (kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE) return "Terra plate";
        if (kind == PeBotaniaRecipes.PE_MACHINE_RUNE_ALTAR) return "Rune altar";
        return "machine";
    }

    /**
     * One short line for a panel, the twin of {@link PeBotaniaPool#pe$status}: the bound machine's kind, position and mana,
     * {@code "adjacent ..."} while only the six-face scan sees one, or the reason the binding is not usable. Plain text and
     * not a language key, deliberately - the pane prints it right under the pool line, which is plain text for the same
     * reason. {@code adjacent} is the caller's own fallback ({@link #pe$adjacentMachine}) and is ignored while a binding is
     * stored, so the line never calls a far-bound machine "adjacent".
     */
    public static String pe$machineStatusText(World world, int x, int y, int z, Target adjacent) {
        if (y < 0) {
            return adjacent == null ? "pe.gt.hatch.status.machine.unbound"
                : "pe.gt.hatch.status.machine.adjacent|@" + pe$kindKey(adjacent.kind) + "@|" + pe$machineMana(adjacent)
                    + "|" + (pe$machineFull(adjacent) ? "@pe.gt.hatch.status.done@" : "");
        }
        if (world == null) return "pe.gt.hatch.status.machine.no_world";
        if (!PeBotaniaLink.pe$present()) return "pe.gt.hatch.status.machine.no_botania";
        // "not loaded yet" and "not a machine" are different answers, and only the second one costs the binding.
        if (!pe$machineLoaded(world, x, y, z)) return "unloaded at " + x + ", " + y + ", " + z;
        final Target bound = pe$machineAt(world, x, y, z);
        if (bound == null) return "no machine at " + x + ", " + y + ", " + z;
        return "bound " + pe$kindName(bound.kind) + " " + x + ", " + y + ", " + z + ": " + pe$machineMana(bound)
            + (pe$machineFull(bound) ? " (done)" : "");
    }

    /** Whether a target is still the tile of that position (a broken machine answers {@code false}). */
    public static boolean pe$machineAlive(Target target) {
        if (target == null || !(target.tile instanceof TileEntity)) return false;
        return !((TileEntity) target.tile).isInvalid();
    }

    /** The mana the machine holds right now, or {@code 0} for anything that is not a mana receiver. */
    public static int pe$machineMana(Target target) {
        if (!PeBotaniaLink.pe$present() || target == null || !(target.tile instanceof IManaReceiver)) return 0;
        try {
            return ((IManaReceiver) target.tile).getCurrentMana();
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /** Whether the machine has all the mana its recipe asked for ({@code TileRuneAltar.isFull} is {@code mana >= manaToGet}). */
    public static boolean pe$machineFull(Target target) {
        if (!PeBotaniaLink.pe$present() || target == null || !(target.tile instanceof IManaReceiver)) return false;
        try {
            return ((IManaReceiver) target.tile).isFull();
        } catch (LinkageError absent) {
            return false;
        }
    }

    /**
     * Offers up to {@code amount} mana to the machine and answers how much it actually took: the tile's own
     * {@code recieveMana} clamps to its cap, and the answer is read back instead of assumed, so a full plate or a finished
     * altar takes nothing and says so.
     */
    public static int pe$offerMachineMana(Target target, int amount) {
        if (!PeBotaniaLink.pe$present() || amount <= 0 || target == null || !(target.tile instanceof IManaReceiver)) {
            return 0;
        }
        try {
            final IManaReceiver receiver = (IManaReceiver) target.tile;
            if (receiver.isFull()) return 0;
            final int before = receiver.getCurrentMana();
            receiver.recieveMana(Math.min(amount, PE_RECEIVE_MAX));
            return Math.max(0, receiver.getCurrentMana() - before);
        } catch (LinkageError absent) {
            return 0;
        }
    }

    /**
     * Finishes the machine's current recipe in one call: the plate is brought to its stored maximum, the altar to the
     * {@code getManaUsage()} of the recipe it is already running, because both clamp the receive themselves.
     */
    public static boolean pe$finishMachine(Target target) {
        if (!PeBotaniaLink.pe$present() || target == null || !(target.tile instanceof IManaReceiver)) return false;
        try {
            final IManaReceiver receiver = (IManaReceiver) target.tile;
            if (receiver.isFull()) return true;
            final int want = target.kind == PeBotaniaRecipes.PE_MACHINE_TERRA_PLATE
                ? Math.max(1, PeBotaniaRecipes.PE_TERRASTEEL_MANA - receiver.getCurrentMana())
                : PE_RECEIVE_MAX;
            receiver.recieveMana(want);
            return receiver.isFull();
        } catch (LinkageError absent) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the dandelifeon's cell block

    /**
     * Whether the stack is Botania's cell block, the item the dandelifeon places and consumes around itself
     * ({@code SubTileDandelifeon.java:172-177} compares the world block against {@code ModBlocks.cellBlock}, so the item
     * form of that same block is the cell the module's port must hold).
     */
    public static boolean pe$isCellBlock(ItemStack stack) {
        if (!PeBotaniaLink.pe$present() || stack == null) return false;
        final Item item = stack.getItem();
        if (item == null) return false;
        try {
            return item == Item.getItemFromBlock(ModBlocks.cellBlock);
        } catch (LinkageError absent) {
            return false;
        }
    }
}
