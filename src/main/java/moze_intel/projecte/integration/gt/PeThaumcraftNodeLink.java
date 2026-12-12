package moze_intel.projecte.integration.gt;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.integration.Integration;

import thaumcraft.api.ThaumcraftApiHelper;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.nodes.INode;
import thaumcraft.api.nodes.NodeModifier;
import thaumcraft.api.nodes.NodeType;

/**
 * <b>The node binding every celestial Thaumcraft row of this mod shares</b>: role 56's heavenly research table binds one
 * here, and role 55's sky relay (the next wave) reuses the same ray, the same NBT keys and the same six primordial tags, so
 * the rule exists once instead of twice.
 *
 * <p><b>Where the search looks.</b> From the centre of the block, along the chamber's own {@code facing}
 * ({@link #pe$bind}), in {@link #PE_STEP} blocks up to {@link #PE_RAY_LENGTH} blocks, and the <b>first</b> hit binds: no
 * radius is scanned, no second candidate is kept, and the direction is the block's facing rather than the player's look
 * vector - the player right-clicks the hatch, so that vector points <em>at</em> it (the same correction the mana-pool
 * binding of role 46 carries, {@code MTEHatchProjectEBase#pe$bindOrUnbindPool}).</p>
 *
 * <p><b>A sample never loads a chunk.</b> {@link #PE_STEP} is half a block, so two consecutive samples usually land in the
 * same block; the duplicate is skipped by comparing against the previous coordinate. Every new sample is asked
 * {@code World#blockExists} first and <b>skipped</b> when the chunk is not resident - that answer comes from
 * {@code ChunkProviderServer#chunkExists}, which never generates - so a ray crossing an unloaded chunk binds nothing there
 * and comes back with the node it really found, instead of silently generating terrain or answering "no node" for a node
 * whose chunk is merely out of view.</p>
 *
 * <p><b>What is stored, and where.</b> The seam itself is stateless: {@link #pe$bind} answers the triple it hit and the
 * caller keeps it under {@link #NBT_NODE_X}/{@link #NBT_NODE_Y}/{@link #NBT_NODE_Z} plus {@link #NBT_NODE_BOUND}
 * ({@link #pe$write}/{@link #pe$read} are that pair of four keys). A binding is therefore part of the block's own save, in
 * the same tag as the port's slots.</p>
 *
 * <p><b>Only {@code thaumcraft.api.*} is imported.</b> A node is asked as {@link INode} - the interface the mod's own tile
 * entity implements - so nothing from {@code thaumcraft.common.**} reaches a hatch, a port or this file's loader path; the
 * six primordial aspects are {@link #PE_PRIMAL}, spelled as {@code Aspect#getTag()} strings and <b>defined here only</b>,
 * which is why no other class of this mod spells {@code "aer"}.</p>
 */
public final class PeThaumcraftNodeLink {

    /** How far the ray reaches, in blocks: the user's ruling for role 56, and the ceiling role 55 inherits. */
    public static final int PE_RAY_LENGTH = 16;
    /** Step of the ray, in blocks: half a block, so a node standing flush against the hatch is not stepped over. */
    public static final double PE_STEP = 0.5D;
    /** Tolerance of the ray's last step, so a hit exactly at {@link #PE_RAY_LENGTH} is still sampled once. */
    private static final double PE_REACH = PE_RAY_LENGTH + 1.0E-9D;

    /** NBT key of the bound node's x coordinate. */
    public static final String NBT_NODE_X = "peNodeX";
    /** NBT key of the bound node's y coordinate. */
    public static final String NBT_NODE_Y = "peNodeY";
    /** NBT key of the bound node's z coordinate. */
    public static final String NBT_NODE_Z = "peNodeZ";
    /** NBT key of the "a node is bound" flag; absent or {@code false} means every other key is meaningless. */
    public static final String NBT_NODE_BOUND = "peNodeBound";

    /**
     * <b>The six primordial aspects, defined here and nowhere else</b>, spelled as {@code Aspect#getTag()} answers them.
     * Every consumer walks this array instead of listing tags of its own, so "the table bills all six" is a fact about one
     * constant.
     */
    public static final String[] PE_PRIMAL = { "aer", "ignis", "aqua", "terra", "ordo", "perditio" };

    private PeThaumcraftNodeLink() {}

    // ---------------------------------------------------------------- the binding

    /**
     * <b>Binds the first node along this block's facing, and says the outcome in the clicker's chat.</b> A success stores
     * nothing here - it answers {@code {x, y, z}} and the caller keeps the triple ({@link #pe$write}); a failure answers
     * {@code null} and <b>leaves any earlier binding alone</b>, which is the mana pool's rule too: a click that sees no node
     * must not cost a working one. The line names the facing that was searched, because "nothing happened" is what a silent
     * click feels like.
     *
     * @param facing a {@link ForgeDirection} ordinal - the chamber's {@code getFrontFacing()}
     * @return the triple that was bound, or {@code null}
     */
    public static int[] pe$bind(EntityPlayer player, World world, int x, int y, int z, int facing) {
        if (!Integration.thaumcraft) return null;
        try {
            final int[] hit = pe$walk(world, x, y, z, facing);
            if (player == null) return hit;
            if (hit == null) {
                player.addChatMessage(new ChatComponentText(StatCollector.translateToLocalFormatted("pe.gt.node.none",
                    Integer.valueOf(PE_RAY_LENGTH), pe$facingName(facing))));
                return null;
            }
            player.addChatMessage(new ChatComponentText(StatCollector.translateToLocalFormatted("pe.gt.node.bound",
                hit[0] + ", " + hit[1] + ", " + hit[2])));
            return hit;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.bind", t);
            return null;
        }
    }

    /**
     * <b>The block coordinate of the first node along the ray, or {@code null}</b> - the search half of {@link #pe$bind},
     * usable on its own by a caller that wants the triple without the chat. Never loads a chunk (see the class note).
     */
    public static int[] pe$walk(World world, int x, int y, int z, int facing) {
        if (!Integration.thaumcraft || world == null) return null;
        try {
            final ForgeDirection dir = pe$direction(facing);
            if (dir == null) return null;
            final double startX = x + 0.5D;
            final double startY = y + 0.5D;
            final double startZ = z + 0.5D;
            int lastX = Integer.MIN_VALUE;
            int lastY = Integer.MIN_VALUE;
            int lastZ = Integer.MIN_VALUE;
            for (double step = PE_STEP; step <= PE_REACH; step += PE_STEP) {
                final int bx = (int) Math.floor(startX + dir.offsetX * step);
                final int by = (int) Math.floor(startY + dir.offsetY * step);
                final int bz = (int) Math.floor(startZ + dir.offsetZ * step);
                // 半步一格,同一个方块会被采样两次:只问一次,第一格就是第一个命中的那个方块。
                if (bx == lastX && by == lastY && bz == lastZ) continue;
                lastX = bx;
                lastY = by;
                lastZ = bz;
                // blockExists 只问 chunkExists,从不生成;没加载的采样点直接跳过(见类注释)。
                if (!world.blockExists(bx, by, bz)) continue;
                if (world.getTileEntity(bx, by, bz) instanceof INode) return new int[] { bx, by, bz };
            }
            return null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.walk", t);
            return null;
        }
    }

    /** The direction a {@link ForgeDirection} ordinal names, or {@code null} for anything that is not one of the six. */
    private static ForgeDirection pe$direction(int facing) {
        final ForgeDirection[] all = ForgeDirection.values();
        if (facing < 0 || facing >= all.length) return null;
        final ForgeDirection dir = all[facing];
        if (dir == null || dir == ForgeDirection.UNKNOWN) return null;
        return dir;
    }

    /** The facing's own name for the chat line; {@code UNKNOWN} for an ordinal that names no direction. */
    private static String pe$facingName(int facing) {
        final ForgeDirection dir = pe$direction(facing);
        return dir == null ? ForgeDirection.UNKNOWN.toString() : dir.toString();
    }

    // ---------------------------------------------------------------- the bound node

    /**
     * <b>The node standing at those coordinates, or {@code null}</b> - and {@code null} is also the answer for a chunk that
     * is not resident, because a validity check must never be the thing that loads one. A caller that has to tell "gone"
     * from "not loaded" asks {@link #pe$checkable} first; only "gone" may drop a binding.
     */
    public static INode pe$node(World world, int x, int y, int z) {
        if (!Integration.thaumcraft || world == null) return null;
        try {
            if (!world.blockExists(x, y, z)) return null;
            final TileEntity tile = world.getTileEntity(x, y, z);
            return tile instanceof INode ? (INode) tile : null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.at", t);
            return null;
        }
    }

    /** Whether that position can be judged at all: {@code false} means its chunk is not loaded, so the node is unknown. */
    public static boolean pe$checkable(World world, int x, int y, int z) {
        if (world == null) return false;
        try {
            return world.blockExists(x, y, z);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.checkable", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- what a node holds

    /**
     * <b>Every aspect of that node, keyed by {@code Aspect#getTag()}</b>, with its amount. An empty map is a node that holds
     * nothing (or a mod that is absent); a missing aspect is simply not in the map, so a caller reads {@code null} as zero.
     */
    public static Map<String, Integer> pe$aspects(INode node) {
        final Map<String, Integer> aspects = new LinkedHashMap<String, Integer>();
        if (!Integration.thaumcraft || node == null) return aspects;
        try {
            final AspectList list = node.getAspects();
            if (list == null) return aspects;
            final Aspect[] all = list.getAspects();
            if (all == null) return aspects;
            for (int i = 0; i < all.length; i++) {
                final Aspect aspect = all[i];
                if (aspect == null) continue;
                final String tag = aspect.getTag();
                if (tag == null || tag.isEmpty()) continue;
                aspects.put(tag, Integer.valueOf(list.getAmount(aspect)));
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.aspects", t);
        }
        return aspects;
    }

    /**
     * The aspect amounts of the node at those coordinates, or {@code null} when no node stands there. An <b>energized</b>
     * node answers {@link #pe$infiniteAspects} instead of a list: it holds essentia without a cap, so the honest answer for a
     * caller that asks "what is there to draw" is a floor, not a count (see {@link #PE_INFINITE}).
     */
    public static Map<String, Integer> pe$aspectsAt(World world, int x, int y, int z) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null) return null;
        if (pe$isEnergized(tile)) return pe$infiniteAspects();
        return tile instanceof INode ? pe$aspects((INode) tile) : null;
    }

    /** How much of that aspect this node can hold at most ({@code INode#getNodeVisBase}), i.e. the cap {@link #pe$add} meets. */
    public static int pe$base(INode node, String tag) {
        if (!Integration.thaumcraft || node == null) return 0;
        try {
            final Aspect aspect = Aspect.getAspect(tag);
            return aspect == null ? 0 : node.getNodeVisBase(aspect);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.base", t);
            return 0;
        }
    }

    /**
     * <b>Takes up to {@code amount} of that aspect out of the node and answers how much really left it.</b> The container
     * call is made for the amount the node actually holds, and the figure returned is read back from the node rather than
     * trusted from the call's own return, so the two possible shapes of the mod's container signature cannot turn "took six"
     * into "asked for ten": {@code before - after} is the truth either way.
     */
    public static int pe$take(INode node, String tag, int amount) {
        if (!Integration.thaumcraft || node == null || amount <= 0 || tag == null) return 0;
        try {
            final Aspect aspect = Aspect.getAspect(tag);
            if (aspect == null) return 0;
            final int before = pe$held(node, aspect);
            if (before <= 0) return 0;
            final int want = Math.min(amount, before);
            node.takeFromContainer(aspect, want);
            return Math.max(0, before - pe$held(node, aspect));
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.take", t);
            return 0;
        }
    }

    /**
     * {@link #pe$take} by coordinates - the form the ports use, since none of them names a Thaumcraft type. <b>An energized
     * node answers the whole request and loses nothing</b>: it is unlimited ({@link #pe$isEnergized}), so there is nothing to
     * deduct and nothing to run out of, and a caller that only needed "did I get it" is told yes.
     */
    public static int pe$takeAt(World world, int x, int y, int z, String tag, int amount) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null || amount <= 0) return 0;
        if (pe$isEnergized(tile)) return amount;
        return tile instanceof INode ? pe$take((INode) tile, tag, amount) : 0;
    }

    /**
     * <b>Puts up to {@code amount} of that aspect back into the node and answers how much it accepted.</b> A node clamps at
     * its own vis base, so the figure is again read back rather than assumed: {@code after - before} is what the cap allowed.
     */
    public static int pe$add(INode node, String tag, int amount) {
        if (!Integration.thaumcraft || node == null || amount <= 0 || tag == null) return 0;
        try {
            final Aspect aspect = Aspect.getAspect(tag);
            if (aspect == null) return 0;
            final int before = pe$held(node, aspect);
            node.addToContainer(aspect, amount);
            return Math.max(0, pe$held(node, aspect) - before);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.add", t);
            return 0;
        }
    }

    /** How much of one aspect the node holds right now; zero for a node with no aspect list. */
    private static int pe$held(INode node, Aspect aspect) {
        final AspectList list = node.getAspects();
        return list == null ? 0 : list.getAmount(aspect);
    }

    // ---------------------------------------------------------------- the four NBT keys

    /** Writes the bound triple and the flag, so a save carries the binding exactly when there is one. */
    public static void pe$write(NBTTagCompound tag, int x, int y, int z, boolean bound) {
        if (tag == null) return;
        tag.setInteger(NBT_NODE_X, x);
        tag.setInteger(NBT_NODE_Y, y);
        tag.setInteger(NBT_NODE_Z, z);
        tag.setBoolean(NBT_NODE_BOUND, bound);
    }

    /** Reads the triple back, or {@code null} when the tag carries no binding - an absent flag is "unbound". */
    public static int[] pe$read(NBTTagCompound tag) {
        if (tag == null || !tag.getBoolean(NBT_NODE_BOUND)) return null;
        return new int[] { tag.getInteger(NBT_NODE_X), tag.getInteger(NBT_NODE_Y), tag.getInteger(NBT_NODE_Z) };
    }

    // ---------------------------------------------------------------- role 55: the five forced types

    /** That node's type as {@code thaumcraft.api.nodes.NodeType#name()} spells it; {@code ""} for a node that has none. */
    public static String pe$nodeType(INode node) {
        if (!Integration.thaumcraft || node == null) return "";
        try {
            final NodeType type = node.getNodeType();
            return type == null ? "" : type.name();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.type", t);
            return "";
        }
    }

    /**
     * {@link #pe$nodeType} by coordinates - the form a port uses, since no port names a Thaumcraft type. An energized node
     * carries the same {@code NodeType} as the node it was converted from, so its type is read too (by name, through
     * {@link #pe$typeOf}) instead of being reported as "no type".
     */
    public static String pe$nodeTypeAt(World world, int x, int y, int z) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null) return "";
        return tile instanceof INode ? pe$nodeType((INode) tile) : pe$typeOf(tile);
    }

    /**
     * <b>Forces that node's type, and pays for it exactly once per real switch.</b> The order is the user's ruling, in this
     * order and no other:
     * <ol>
     * <li><b>The same type is a no-op.</b> {@link PeNodeAnchorCore#pe$switches} answers {@code false}, nothing is written and
     * <b>no cap is cut</b> - a button pressed twice must not cost a node half its vis.</li>
     * <li><b>A real switch cuts every cap to 4/5</b> ({@link PeNodeAnchorCore#pe$scaledCap}, integer arithmetic). The aspects
     * walked are the node's own base list, i.e. exactly the set of caps there are.</li>
     * <li><b>Vis that no longer fits is clipped</b> with {@code takeFromContainer} ({@link PeNodeAnchorCore#pe$excess} decides
     * the amount): the cap and the current vis are two lists in the mod's own tile, so lowering the first does not touch the
     * second, and an unclipped node would sit above its own cap until something else drew from it.</li>
     * <li><b>Then the node is marked dirty</b> ({@link #pe$dirty}), because neither {@code setNodeVisBase} nor
     * {@code takeFromContainer} does that itself - without the mark the change would stay on the server until the next random
     * node tick.</li>
     * </ol>
     *
     * @return whether a real switch happened; {@code false} for a same-type call, a bad type or no node
     */
    public static boolean pe$setNodeType(INode node, String type) {
        if (!Integration.thaumcraft || node == null || !PeNodeAnchorCore.pe$isType(type)) return false;
        try {
            if (!PeNodeAnchorCore.pe$switches(pe$nodeType(node), type)) return false;
            node.setNodeType(NodeType.valueOf(type));
            final AspectList base = node.getAspectsBase();
            final Aspect[] all = base == null ? null : base.getAspects();
            if (all != null) {
                for (int i = 0; i < all.length; i++) {
                    final Aspect aspect = all[i];
                    if (aspect == null) continue;
                    final int cap = PeNodeAnchorCore.pe$scaledCap(node.getNodeVisBase(aspect));
                    node.setNodeVisBase(aspect, (short) cap);
                    final int excess = PeNodeAnchorCore.pe$excess(pe$held(node, aspect), cap);
                    if (excess > 0) node.takeFromContainer(aspect, excess);
                }
            }
            pe$dirty(node);
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.setType", t);
            return false;
        }
    }

    /**
     * {@link #pe$setNodeType} by coordinates; {@code false} when no node stands there.
     *
     * <p><b>An energized node is switched without the cap cut.</b> The 4/5 rule exists because a node has caps to cut and vis
     * that can be left above them; an energized node has neither ({@link #PE_INFINITE}), so the same switch costs it nothing
     * and only the type write and the dirty mark happen. That is a deliberate asymmetry, not an oversight: applying the cut
     * to a node that does not have caps could only fail.</p>
     */
    public static boolean pe$setNodeTypeAt(World world, int x, int y, int z, String type) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null) return false;
        if (!pe$isEnergized(tile)) return tile instanceof INode && pe$setNodeType((INode) tile, type);
        if (!PeNodeAnchorCore.pe$isType(type) || !PeNodeAnchorCore.pe$switches(pe$typeOf(tile), type)) return false;
        if (!pe$setTypeOf(tile, type)) return false;
        return pe$dirtyTile(tile);
    }

    /**
     * <b>Marks that node dirty and mirrors it to every client, by calling {@code TileNode#nodeChange()}.</b> That call is the
     * one thing in this mod which has to reach {@code thaumcraft.common.tiles.TileNode}, and it is made <b>by name through
     * reflection rather than by type</b>: an import of that package would put a class of the mod's internals on a port's or a
     * bridge's load path, which is the line this seam exists to hold. Nothing is hard-wired to the class either - the method is
     * looked up on the object the mod itself handed over as an {@link INode}, so a node implementation without it answers
     * {@code false} instead of failing to load.
     *
     * @return whether the mark was made
     */
    public static boolean pe$dirty(INode node) {
        if (node == null) return false;
        try {
            final Method change = node.getClass().getMethod("nodeChange");
            change.invoke(node);
            return true;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.dirty", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- role 55: one refining second

    /**
     * <b>One second of refining: each of the six primordial aspects raised by its own share of its own cap.</b>
     * {@link PeNodeAnchorCore#pe$refill} answers the amount ({@code max(1, ceil(cap / 1000))}) and {@link #pe$add} puts it in,
     * so the node's own cap is what truncates the refill - no second ceiling is written here. A node that took nothing gets no
     * dirty mark, so an idle second costs no packet.
     *
     * @return how much essentia really entered, across the six aspects
     */
    public static int pe$refineAt(World world, int x, int y, int z) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        // 充能节点是无限的:再往里加源质没有意义,所以这一秒直接跳过(端口不销毁任何东西)。
        if (tile == null || pe$isEnergized(tile)) return 0;
        final INode node = tile instanceof INode ? (INode) tile : null;
        if (node == null) return 0;
        int added = 0;
        for (int i = 0; i < PE_PRIMAL.length; i++) {
            final String tag = PE_PRIMAL[i];
            added += pe$add(node, tag, PeNodeAnchorCore.pe$refill(pe$base(node, tag)));
        }
        if (added > 0) pe$dirty(node);
        return added;
    }

    // ---------------------------------------------------------------- role 55: an item's aspects

    /**
     * <b>Whether that stack carries any aspect at all</b> - the question that keeps an aspect-less item from being mistaken for
     * a full node. {@code ThaumcraftApiHelper#getObjectAspects} answers one item's aspects, never a stack's, and an item nobody
     * registered answers an empty list.
     */
    public static boolean pe$carriesAspects(ItemStack stack) {
        if (!Integration.thaumcraft || stack == null) return false;
        try {
            final AspectList aspects = ThaumcraftApiHelper.getObjectAspects(stack);
            return aspects != null && aspects.size() > 0;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.carries", t);
            return false;
        }
    }

    /**
     * <b>Raises the node's <i>caps</i> by one stack's essentia and answers how much ceiling was really added.</b> A stack's
     * aspects are the api's answer for <b>one item</b> - {@code ThaumcraftApiHelper#getObjectAspects} never multiplies - so
     * {@code stackSize} is applied here, once, and the product is long arithmetic before it is narrowed.
     *
     * <p><b>This raises the ceiling, it does not fill the node.</b> The ruling for this row is that an item fed to it makes
     * the node hold more <i>at most</i>, not more <i>right now</i>: each of the stack's aspects gets
     * {@code setNodeVisBase(aspect, current + amount * stackSize)}, clipped to {@code Short.MAX_VALUE} because that is the
     * width of the api's own base value. Nothing is added to the current amounts and nothing is clipped against them, so an
     * emptied node fills up to the new ceiling on its own refining tick.</p>
     *
     * <p><b>An energized node is left alone</b>: its essentia is unlimited already, so a ceiling on top of it would be
     * meaningless - the answer is {@code 0} and no write happens.</p>
     *
     * @return how much cap was really added, across every aspect of the stack
     */
    public static int pe$feedAt(World world, int x, int y, int z, ItemStack stack) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null || stack == null || stack.stackSize <= 0) return 0;
        // 无限节点没什么可灌的:如实答"一点也没进去",端口那边因此整段跳过且不销毁物品。
        if (pe$isEnergized(tile)) return 0;
        final INode node = tile instanceof INode ? (INode) tile : null;
        if (node == null) return 0;
        try {
            final AspectList aspects = ThaumcraftApiHelper.getObjectAspects(stack);
            final Aspect[] all = aspects == null ? null : aspects.getAspects();
            if (all == null) return 0;
            int raised = 0;
            for (int i = 0; i < all.length; i++) {
                final Aspect aspect = all[i];
                if (aspect == null || aspect.getTag() == null) continue;
                final long want = (long) aspects.getAmount(aspect) * stack.stackSize;
                if (want <= 0L) continue;
                final int ceiling = Math.min(Short.MAX_VALUE, node.getNodeVisBase(aspect));
                final long grown = Math.min((long) Short.MAX_VALUE, (long) ceiling + want);
                if (grown <= ceiling) continue;
                node.setNodeVisBase(aspect, (short) grown);
                raised += (int) (grown - ceiling);
            }
            if (raised > 0) pe$dirty(node);
            return raised;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.feed", t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- role 55: the hungry node bypass

    /**
     * <b>Whether this mod's own three super hatches stand at those coordinates</b> - what {@code PeNodeAnchorHungryMixin} asks
     * before a hungry node eats a block.
     *
     * <p>A hungry node destroys what its ray hits once every fifty ticks ({@code TileNode.java:847}), and the three blocks of
     * this line are ordinary blocks to that ray: nothing about them says "machine". The check is the type and not a role bit on
     * purpose - it answers for <b>the three blocks themselves</b> whether or not any row of theirs is switched on, which is the
     * one rule of this wave that holds with every role off. A port is not one of the three (a port is an
     * {@code MTEHatchInputBus}, while only the three blocks extend {@link MTEHatchProjectEBase}), so a port standing beside a
     * node is still eaten, exactly as before.</p>
     *
     * <p>Never fatal: any failure answers {@code false}, i.e. "not ours", so a broken tile hands the block to the node rather
     * than to an exception.</p>
     */
    public static boolean pe$celestialBlock(World world, int x, int y, int z) {
        try {
            if (world == null) return false;
            final TileEntity tile = world.getTileEntity(x, y, z);
            if (!(tile instanceof IGregTechTileEntity)) return false;
            final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
            return mte instanceof MTEHatchProjectEBase;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.hungry.bypass", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- role 55: the energized node

    /**
     * <b>{@code TileNodeEnergized} by name, never by import.</b> The energized node is the other half of a hungry node's life:
     * the node transducer swaps one for the other in both directions ({@code TileNodeConverter.java:34-50} and {@code :55-74}),
     * and this whole section exists so a chamber keeps working across that swap. Because it is one more class of
     * {@code thaumcraft.common}, it is reached as a <b>string</b> - exactly like {@code nodeChange} above - so no hatch, port
     * or bridge loads it.
     */
    private static final String PE_TILE_ENERGIZED = "thaumcraft.common.tiles.TileNodeEnergized";
    /** {@code ConfigBlocks}, by name for the same reason: one static {@code blockAiry} field is what a conversion places. */
    private static final String PE_CONFIG_BLOCKS = "thaumcraft.common.config.ConfigBlocks";
    /** {@code blockAiry} metadata of a plain node ({@code TileNode}). */
    private static final int PE_META_NODE = 0;
    /** {@code blockAiry} metadata of an energized node ({@code TileNodeEnergized}). */
    private static final int PE_META_ENERGIZED = 5;
    /** The block flag set a conversion places with: notify the clients and refresh the tile entity in one go. */
    private static final int PE_CONVERT_FLAGS = 3;
    /** Name of the package-private field the two stabilisers drive on a plain node ({@code TileNode#nodeLock}). */
    private static final String PE_LOCK_FIELD = "nodeLock";
    /**
     * <b>What an unlimited node reports when a caller asks how much it holds.</b> An energized node has no cap and no count to
     * read, so this seam answers a floor rather than a number: the figure is enough for any caller's shortfall check and is
     * never subtracted from, because {@link #pe$takeAt} hands back the whole request without touching the node. It is a
     * display value, not an inventory.
     */
    public static final int PE_INFINITE = 999;

    /** The six primordial aspects at {@link #PE_INFINITE}: what {@link #pe$aspectsAt} answers for an energized node. */
    public static Map<String, Integer> pe$infiniteAspects() {
        final Map<String, Integer> aspects = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < PE_PRIMAL.length; i++) aspects.put(PE_PRIMAL[i], Integer.valueOf(PE_INFINITE));
        return aspects;
    }

    /**
     * <b>The node standing at those coordinates, plain or energized, or {@code null}.</b> This is the abstraction the four role
     * 55 call sites ask: everything that used to hang off {@code INode} alone now starts here, so a node the transducer turned
     * energized is still a node to this mod. Never a chunk loader - {@link PeThaumcraftNodeLink#pe$checkable} keeps that
     * promise.
     */
    public static TileEntity pe$nodeTile(World world, int x, int y, int z) {
        if (!Integration.thaumcraft || world == null) return null;
        try {
            if (!world.blockExists(x, y, z)) return null;
            final TileEntity tile = world.getTileEntity(x, y, z);
            return tile instanceof INode || pe$isEnergized(tile) ? tile : null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.tile", t);
            return null;
        }
    }

    /** <b>Whether that tile is a node transducer's energized node</b> - the kind that holds essentia without limit. */
    public static boolean pe$isEnergized(TileEntity tile) {
        return tile != null && PE_TILE_ENERGIZED.equals(tile.getClass().getName());
    }

    /** Whether the node at those coordinates is energized; {@code false} for every other answer, including "no node". */
    public static boolean pe$energizedAt(World world, int x, int y, int z) {
        return pe$isEnergized(pe$nodeTile(world, x, y, z));
    }

    /**
     * <b>Which of the two nodes stands there, in words, for the panel's status line</b>: {@code "normal node"},
     * {@code "energized node (infinite)"}, or {@code ""} when no node stands there.
     */
    public static String pe$kindText(World world, int x, int y, int z) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null) return "";
        return pe$isEnergized(tile) ? "energized node (infinite)" : "normal node";
    }

    /** That node's type as a {@code NodeType} name, for either kind; {@code ""} when the node has none. */
    public static String pe$typeOf(TileEntity tile) {
        if (!Integration.thaumcraft || tile == null) return "";
        if (tile instanceof INode && !pe$isEnergized(tile)) return pe$nodeType((INode) tile);
        return pe$enumName(tile, "getNodeType");
    }

    /** Writes that type <b>without the cap cut</b> - see {@link #pe$setNodeTypeAt} on why the cut does not apply here. */
    public static boolean pe$setTypeOf(TileEntity tile, String type) {
        if (!Integration.thaumcraft || tile == null || !PeNodeAnchorCore.pe$isType(type)) return false;
        if (tile instanceof INode && !pe$isEnergized(tile)) {
            try {
                ((INode) tile).setNodeType(NodeType.valueOf(type));
                pe$dirtyTile(tile);
                return true;
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.node.setType", t);
                return false;
            }
        }
        if (!pe$setEnum(tile, "setNodeType", type)) return false;
        pe$dirtyTile(tile);
        return true;
    }

    /** That node's modifier as a {@code NodeModifier} name; {@code ""} when it has none. */
    public static String pe$modifierOf(TileEntity tile) {
        if (!Integration.thaumcraft || tile == null) return "";
        if (tile instanceof INode && !pe$isEnergized(tile)) {
            try {
                final Object modifier = ((INode) tile).getNodeModifier();
                return modifier instanceof Enum ? ((Enum<?>) modifier).name() : "";
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.node.modifier", t);
                return "";
            }
        }
        return pe$enumName(tile, "getNodeModifier");
    }

    /** Writes that modifier; a {@code null} name clears it, which is what a node with no modifier carries. */
    public static boolean pe$setModifierOf(TileEntity tile, String modifier) {
        if (!Integration.thaumcraft || tile == null) return false;
        final String wanted = modifier == null ? "" : modifier;
        if (tile instanceof INode && !pe$isEnergized(tile)) {
            try {
                if (wanted.isEmpty()) return true;
                ((INode) tile).setNodeModifier(NodeModifier.valueOf(wanted));
                pe$dirtyTile(tile);
                return true;
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.node.setModifier", t);
                return false;
            }
        }
        return pe$setEnum(tile, "setNodeModifier", wanted);
    }

    /**
     * <b>Marks a node dirty, plain or energized</b>, by calling {@code nodeChange()} - the one method the mod's tile entities
     * share and the one thing this mod has to reach of theirs, so it is reached by name ({@link #pe$dirty} does the same for
     * the {@code INode} half). Best effort: a node whose tile cannot be marked still had its value written, so the answer is
     * {@code true} either way and the failure only reaches {@link PEDiagnostics}.
     */
    public static boolean pe$dirtyTile(TileEntity tile) {
        if (tile == null) return false;
        if (tile instanceof INode && !pe$isEnergized(tile)) return pe$dirty((INode) tile);
        try {
            tile.getClass().getMethod("nodeChange").invoke(tile);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.dirty", t);
        }
        return true;
    }

    /**
     * <b>Swaps the node at those coordinates for the other kind and answers whether the swap happened</b> - the node
     * transducer's own move, in the transducer's own order ({@code TileNodeConverter.java:34-50} forward, {@code :55-74}
     * back):
     * <ol>
     * <li><b>Read what the old node knows:</b> its {@code NodeType}, its {@code NodeModifier}, and its aspect base - the caps
     * ({@code getAspectsBase()}) on the way to energized, the {@code auraBase} on the way back.</li>
     * <li><b>Place the other kind</b>: {@code ConfigBlocks.blockAiry} with metadata {@code 5} (energized) or {@code 0}
     * (plain), flags {@code 3}, so the game drops the old tile entity and makes the new one.</li>
     * <li><b>Write it back onto the freshly resolved tile entity</b> - type, modifier, and the aspect base copied over -
     * and then <b>call the new tile's own {@code setupNode()}</b>. That last call is where Thaumcraft itself turns a node's
     * caps into an energized node's charge rate, so this seam never computes a {@code cv} figure of its own.</li>
     * </ol>
     *
     * <p><b>The square root stays inside Thaumcraft, by construction.</b> {@code TileNodeEnergized#setupNode()}
     * ({@code TileNodeEnergized.java:46-64}) is what folds the caps: it reduces compound aspects to primals
     * ({@code ResearchManager.reduceToPrimals}), applies the modifier's multiplier before the root (bright x1.2, pale x0.8,
     * fading x0.5, {@code :51-53}), takes {@code floor(sqrt(amt))} ({@code :54}), and adds the unstable node's
     * {@code rand.nextInt(5) - 2} after it ({@code :56}). <b>None of that arithmetic is written here.</b> This seam hands the
     * unchanged cap list over and lets the mod's own tile compute its own charge rate - which is the only way the balance
     * point of that root can stay the one Thaumcraft chose, and the only way it keeps matching the mod's later versions.</p>
     *
     * <p><b>Backwards, the caps are restored and the current amounts are cleared</b>: the return trip hands the plain node its
     * old base list ({@code setAspectsBase}) and an empty aspect list, exactly as the transducer does, so a node that was
     * energized and comes back starts empty above its old ceiling instead of inheriting the energized node's amounts.</p>
     *
     * <p><b>Our one deviation from the block form.</b> The block needs a redstone signal and about fifty seconds; this row
     * converts <b>the instant the switch is clicked</b>. That is a deliberate difference, and the only one.</p>
     *
     * <p><b>The tile entity is never cached.</b> A binding stores coordinates ({@link #pe$write}), so after the swap every
     * caller resolves the tile again - which is what makes "the binding survives a conversion" true by construction instead
     * of by a bookkeeping promise.</p>
     *
     * @return whether the node now is the kind that was asked for; {@code false} for no node, an unloaded chunk or a failure
     */
    public static boolean pe$convert(World world, int x, int y, int z, boolean toEnergized) {
        if (!Integration.thaumcraft || world == null) return false;
        try {
            if (!world.blockExists(x, y, z)) return false;
            final TileEntity old = world.getTileEntity(x, y, z);
            if (old == null) return false;
            if (pe$isEnergized(old) == toEnergized) return true;
            final Object airy = Class.forName(PE_CONFIG_BLOCKS).getField("blockAiry").get(null);
            if (!(airy instanceof Block)) return false;
            final String type = pe$typeOf(old);
            final String modifier = pe$modifierOf(old);
            final AspectList base = pe$nodeBase(old);
            final int meta = toEnergized ? PE_META_ENERGIZED : PE_META_NODE;
            if (!world.setBlock(x, y, z, (Block) airy, meta, PE_CONVERT_FLAGS)) return false;
            final TileEntity fresh = world.getTileEntity(x, y, z);
            if (fresh == null) return false;
            if (!type.isEmpty()) pe$setTypeOf(fresh, type);
            if (!modifier.isEmpty()) pe$setModifierOf(fresh, modifier);
            pe$carryBase(fresh, base, toEnergized);
            pe$setupNode(fresh);
            return pe$isEnergized(fresh) == toEnergized;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.convert", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- role 55: the stabilisers' lock

    /**
     * <b>Writes the node lock the two stabilisation switches ask for</b> - {@code 1} for the plain stabiliser, {@code 2} for
     * the advanced one, {@code 0} for neither ({@link PeNodeAnchorCore#pe$nodeLock} decides which) - and answers the lock the
     * node really carries afterwards, or {@code -1} when there is nothing to write to.
     *
     * <p><b>Why reflection.</b> {@code nodeLock} is a package-private field of {@code thaumcraft.common.tiles.TileNode}: the
     * mod's own stabilisers set it, no api interface exposes it, and an import of that class would put
     * {@code thaumcraft.common} on a port's load path - the line this seam exists to hold. So the field is looked up by name
     * on the object the mod itself handed over, on its own class or a superclass, and written through the accessor that
     * matches its declared width ({@code byte}, {@code short} or {@code int}). A node without the field answers {@code -1}
     * and is left alone.</p>
     *
     * <p>The write is followed by {@link #pe$dirtyTile}: the lock decides what the node's next tick does, so the clients have
     * to hear about it or the bubble above the node keeps telling the old story.</p>
     */
    public static int pe$setNodeLockAt(World world, int x, int y, int z, int lock) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null || pe$isEnergized(tile)) return -1;
        try {
            final Field field = pe$lockField(tile.getClass());
            if (field == null) return -1;
            final Class<?> width = field.getType();
            if (width == byte.class) {
                field.setByte(tile, (byte) lock);
            } else if (width == short.class) {
                field.setShort(tile, (short) lock);
            } else if (width == int.class) {
                field.setInt(tile, lock);
            } else {
                return -1;
            }
            pe$dirtyTile(tile);
            return pe$nodeLockAt(world, x, y, z);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.lock", t);
            return -1;
        }
    }

    /** The lock the node at those coordinates really carries, or {@code -1} (no node, energized node, no such field). */
    public static int pe$nodeLockAt(World world, int x, int y, int z) {
        final TileEntity tile = pe$nodeTile(world, x, y, z);
        if (tile == null || pe$isEnergized(tile)) return -1;
        try {
            final Field field = pe$lockField(tile.getClass());
            return field == null ? -1 : field.getInt(tile);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.lockRead", t);
            return -1;
        }
    }

    /** The declared {@code nodeLock} field of that tile's class or one of its superclasses, or {@code null}. */
    private static Field pe$lockField(Class<?> type) {
        for (Class<?> current = type; current != null && current != TileEntity.class; current = current.getSuperclass()) {
            try {
                final Field field = current.getDeclaredField(PE_LOCK_FIELD);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // 这一层没有,继续往上找;找不到就是"这个节点没有这个字段",由调用方答 -1。
                continue;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- role 55: the view radius

    /**
     * <b>The radius a chamber is holding this hungry node at</b>, {@link PeNodeAnchorCore#PE_RADIUS_NONE} when no chamber does -
     * the answer {@code PeNodeAnchorHungryMixin} asks at the head of both hungry-node passes. <b>One hash lookup and no world
     * access</b>: the table is maintained by the port's once-a-second tick, so the mixin never has to go looking for a chamber
     * beside the node, and a node nobody leased is left entirely to Thaumcraft.
     */
    public static int pe$hungryRadius(TileEntity tile) {
        if (!Integration.thaumcraft || tile == null) return PeNodeAnchorCore.PE_RADIUS_NONE;
        try {
            final World world = tile.getWorldObj();
            if (world == null) return PeNodeAnchorCore.PE_RADIUS_NONE;
            return PeNodeAnchorCore.pe$radiusAt(world.provider.dimensionId, tile.xCoord, tile.yCoord, tile.zCoord,
                System.currentTimeMillis());
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.hungry.radius", t);
            return PeNodeAnchorCore.PE_RADIUS_NONE;
        }
    }

    /**
     * <b>This mod's own hungry-node bite, for every radius but the native sixteen</b>: one random point inside the cube of
     * {@code radius}, kept only when it also lies inside the sphere, then eaten when its block is soft enough.
     *
     * <p>The rules are Thaumcraft's own, restated here so that a radius other than sixteen changes <b>the reach</b> and
     * nothing else: a block whose hardness is negative (bedrock, and anything else the game refuses to break) is never eaten,
     * a block at hardness five or more is never eaten, and this mod's own three blocks are never eaten at all
     * ({@link #pe$celestialBlock}, the rule that already held before this wave).</p>
     *
     * <p><b>Only the block pass is redirected.</b> The entity pass keeps Thaumcraft's fifteen blocks at every radius - the
     * asymmetry is stated in {@code PeNodeAnchorHungryMixin}'s header and is deliberate this wave.</p>
     */
    public static void pe$hungryEat(TileEntity tile, int radius) {
        if (!Integration.thaumcraft || tile == null) return;
        final int reach = PeNodeAnchorCore.pe$radius(radius);
        if (reach <= 0) return;
        try {
            final World world = tile.getWorldObj();
            if (world == null) return;
            final int dx = world.rand.nextInt(2 * reach + 1) - reach;
            final int dy = world.rand.nextInt(2 * reach + 1) - reach;
            final int dz = world.rand.nextInt(2 * reach + 1) - reach;
            if (dx * dx + dy * dy + dz * dz > reach * reach) return;
            final int x = tile.xCoord + dx;
            final int y = tile.yCoord + dy;
            final int z = tile.zCoord + dz;
            if (!world.blockExists(x, y, z)) return;
            final Block block = world.getBlock(x, y, z);
            if (block == null || block.isAir(world, x, y, z)) return;
            final float hardness = block.getBlockHardness(world, x, y, z);
            if (hardness < 0.0F || hardness >= 5.0F) return;
            if (pe$celestialBlock(world, x, y, z)) return;
            world.func_147480_a(x, y, z, true);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.hungry.eat", t);
        }
    }

    /**
     * <b>The aspect base of either kind of node</b>: a plain node's {@code getAspectsBase()} (its caps), an energized node's
     * {@code auraBase} (what the transducer folded into the charge rate). {@code null} when the node has neither.
     */
    private static AspectList pe$nodeBase(TileEntity tile) {
        if (tile == null) return null;
        if (tile instanceof INode && !pe$isEnergized(tile)) return ((INode) tile).getAspectsBase();
        try {
            final Object aura = tile.getClass().getMethod("getAuraBase").invoke(tile);
            return aura instanceof AspectList ? (AspectList) aura : null;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.base", t);
            return null;
        }
    }

    /**
     * <b>Writes the old node's aspect base onto the new one, in the shape the new kind wants</b>: forward, the energized node
     * receives the plain node's caps through {@code setAspects} (that list is what {@code setupNode()} turns into charge
     * speed); backward, the plain node receives its old base through {@code setAspectsBase} and an <b>empty</b> current list.
     */
    private static void pe$carryBase(TileEntity fresh, AspectList base, boolean toEnergized) {
        if (fresh == null || base == null) return;
        try {
            final AspectList copy = base.copy();
            if (!toEnergized && fresh instanceof INode) {
                ((INode) fresh).setAspects(new AspectList());
                pe$writeBase(fresh, copy);
                return;
            }
            fresh.getClass().getMethod("setAspects", AspectList.class).invoke(fresh, copy);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.carry", t);
        }
    }

    /**
     * <b>Hands the plain node its old cap list back.</b> The api reads {@code getAspectsBase} but offers no setter for it, so
     * the write goes to the tile's own {@code setAspectsBase} when it has one and to its {@code aspectsBase} field otherwise -
     * both by name, for the same reason as the lock: {@code thaumcraft.common} is never imported here.
     */
    private static void pe$writeBase(TileEntity tile, AspectList base) {
        try {
            tile.getClass().getMethod("setAspectsBase", AspectList.class).invoke(tile, base);
            return;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.baseWrite", t);
        }
        try {
            Field field = tile.getClass().getField("aspectsBase");
            field.set(tile, base);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.baseField", t);
            return;
        }
    }

    /**
     * <b>Asks the tile entity to finish its own conversion</b>, by calling its {@code setupNode()} when it has one. This is
     * the step in which Thaumcraft folds an energized node's caps into its charge rate - computing that figure here instead
     * would be this mod guessing at a formula the mod already owns.
     */
    private static void pe$setupNode(TileEntity fresh) {
        if (fresh == null) return;
        try {
            fresh.getClass().getMethod("setupNode").invoke(fresh);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.setup", t);
        }
    }

    // ---------------------------------------------------------------- small reflection helpers

    /** {@code name()} of the enum one no-argument getter answers, or {@code ""} - one call for both kinds of node. */
    private static String pe$enumName(TileEntity tile, String getter) {
        try {
            final Object value = tile.getClass().getMethod(getter).invoke(tile);
            return value instanceof Enum ? ((Enum<?>) value).name() : "";
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.enumRead", t);
            return "";
        }
    }

    /**
     * Calls one single-argument enum setter of that tile's class by name, converting {@code name} to the constant the setter
     * declares. An empty name passes {@code null}, which is how a node without a modifier is written; an unknown name writes
     * nothing and answers {@code false}.
     */
    private static boolean pe$setEnum(TileEntity tile, String setter, String name) {
        final String wanted = name == null ? "" : name;
        try {
            final Method[] all = tile.getClass().getMethods();
            for (int i = 0; i < all.length; i++) {
                final Method method = all[i];
                if (!setter.equals(method.getName()) || method.getParameterTypes().length != 1) continue;
                final Class<?> kind = method.getParameterTypes()[0];
                if (!kind.isEnum()) continue;
                final Object value = wanted.isEmpty() ? null : pe$enumConstant(kind, wanted);
                if (!wanted.isEmpty() && value == null) return false;
                method.invoke(tile, value);
                return true;
            }
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.node.enumWrite", t);
        }
        return false;
    }

    /** The constant of that enum class called {@code name}, or {@code null}. */
    private static Object pe$enumConstant(Class<?> kind, String name) {
        final Object[] constants = kind.getEnumConstants();
        if (constants == null) return null;
        for (int i = 0; i < constants.length; i++) {
            if (constants[i] instanceof Enum && ((Enum<?>) constants[i]).name().equals(name)) return constants[i];
        }
        return null;
    }
}
