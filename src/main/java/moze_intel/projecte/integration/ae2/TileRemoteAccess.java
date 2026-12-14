package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.util.AECableType;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkTile;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

/** Direct logical AE grid edges, analogous to ae2stuff's wireless bridge, with many endpoints. */
public final class TileRemoteAccess extends AENetworkTile implements ExtendedChannelHost {
    /** Outcome of one bind request; RemoteBinding turns each value into one chat line. */
    public enum Result { BOUND, REMOVED, DUPLICATE, DENIED, UNSUPPORTED, NOTREADY, FULL, CONFLICT, FAILED }

    /** Target visits per tick: keeps the 65536-channel tier bounded and a full reconnect sweep finite. */
    private static final int BUDGET = 64;

    private final Map<String, Target> targets = new LinkedHashMap<>();
    private final List<DimensionQueue> queues = new ArrayList<>();
    private int queueCursor;
    private long tick;

    public TileRemoteAccess() { getProxy().setFlags(GridFlags.DENSE_CAPACITY); getProxy().setIdlePowerUsage(1); }
    public int pe$channels() { return ChannelCapacity.tier(AEBlock.tier(this)); }
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "access"); }
    @Override public AECableType getCableConnectionType(ForgeDirection side) { return AECableType.DENSE; }

    private static ISecurityGrid security(IGridNode node) {
        if (node == null) return null;
        IGrid grid = node.getGrid();
        return grid == null ? null : grid.getCache(ISecurityGrid.class);
    }

    public static boolean allowed(IGridNode node, EntityPlayer player) {
        if (player == null) return false;
        ISecurityGrid cache = security(node);
        if (cache == null) {
            PELogger.logDebug("Wireless access: node " + node + " has no security grid yet");
            return false;
        }
        return cache.hasPermission(player, SecurityPermissions.BUILD);
    }

    private static boolean permitted(IGridNode node, int playerID) {
        ISecurityGrid cache = security(node);
        return cache != null && cache.hasPermission(playerID, SecurityPermissions.BUILD);
    }

    /** AE allows one controller cluster per grid, so two of them can never be merged into one network. */
    private static boolean hasController(IGridNode node) {
        IGrid grid = node == null ? null : node.getGrid();
        if (grid == null) return false;
        IPathingGrid pathing = grid.getCache(IPathingGrid.class);
        return pathing != null && pathing.getControllerState() == ControllerState.CONTROLLER_ONLINE;
    }

    public Result bind(EntityPlayer player, TileEntity tile, ForgeDirection side) {
        IGridNode own = getActionableNode();
        // Our own node appears on the same schedule as any other AE tile's: not ready yet is not a failure.
        if (own == null || own.getGrid() == null) own = RemoteNodeResolver.refresh(this, ForgeDirection.UNKNOWN);
        if (own == null || own.getGrid() == null) return Result.NOTREADY;
        if (tile == null) return Result.UNSUPPORTED;
        boolean host = RemoteNodeResolver.host(tile);
        IGridNode other = RemoteNodeResolver.node(tile, side);
        // A host that has not been ticked yet has no node and no grid: that is "not online", never "forbidden"
        // (695 AENetworkProxy.java:121-129, 695 TickHandler.java:88-93).
        if (host && (other == null || other.getGrid() == null)) other = RemoteNodeResolver.refresh(tile, side);
        if (other == null || other.getGrid() == null) return host ? Result.NOTREADY : Result.UNSUPPORTED;
        if (other == own) return Result.UNSUPPORTED;
        if (!allowed(own, player) || !allowed(other, player)) return Result.DENIED;
        Target target = new Target(tile, side, AEApi.instance().registries().players().getID(player));
        if (target.block.isEmpty()) return Result.UNSUPPORTED;
        Result toggled = toggle(targets.get(target.key()), other, player.isSneaking());
        if (toggled != null) return toggled;
        // A part host answers on one node per part; the same node must not be counted once per clicked face.
        for (Target candidate : targets.values()) {
            if (!candidate.sameBlock(target)) continue;
            // A loaded target has no node until its chunk ticked, and the key carries the clicked face: resolve this
            // block's stored faces so one device is never bound twice through two of them.
            IGridNode candidateNode = candidate.node != null ? candidate.node
                    : RemoteNodeResolver.node(tile, candidate.side);
            if (candidateNode != other) continue;
            toggled = toggle(candidate, other, player.isSneaking());
            if (toggled != null) return toggled;
        }
        if (targets.size() >= pe$channels()) return Result.FULL;
        if (target.dimension != worldObj.provider.dimensionId && hasController(own) && hasController(other))
            return Result.CONFLICT;
        if (!connect(target, other)) return Result.FAILED;
        targets.put(target.key(), target);
        queue(target);
        changed();
        return Result.BOUND;
    }

    /** Null means "keep looking": the caller only stops when an existing target really owns this click. */
    private Result toggle(Target existing, IGridNode node, boolean sneaking) {
        if (existing == null) return null;
        if (sneaking) {
            targets.remove(existing.key());
            unqueue(existing);
            existing.disconnect();
            changed();
            return Result.REMOVED;
        }
        if (existing.linked()) return Result.DUPLICATE;
        return connect(existing, node) ? Result.BOUND : Result.FAILED;
    }

    private boolean connect(Target target, IGridNode other) {
        IGridNode own = getActionableNode();
        if (own == null || other == null || own == other) return false;
        // One network already: AE only rejects a duplicate edge between direct neighbours (695 GridConnection.java:231-244
        // tests hasConnection alone), so an edge here would just be a redundant loop. Record the shared grid instead.
        if (own.getGrid() != null && own.getGrid() == other.getGrid()) {
            target.attachShared(other, own);
            return true;
        }
        try {
            target.attach(AEApi.instance().createGridConnection(own, other), other);
            return true;
        } catch (appeng.api.exceptions.ExistingConnectionException e) {
            // The edge is already there: record it so maintenance tracks it instead of retrying forever.
            target.attach(existing(own, other), other);
            return true;
        } catch (appeng.api.exceptions.FailedConnection e) {
            target.disconnect();
            return false;
        }
    }

    private static IGridConnection existing(IGridNode own, IGridNode other) {
        if (own == null || other == null) return null;
        for (IGridConnection connection : other.getConnections()) {
            if (connection.a() == own || connection.b() == own) return connection;
        }
        return null;
    }

    private static boolean connected(IGridConnection connection, IGridNode endpoint) {
        if (connection == null || endpoint == null) return false;
        for (IGridConnection active : endpoint.getConnections()) if (active == connection) return true;
        return false;
    }

    @TileEvent(TileEventType.TICK) public void maintain() {
        if (worldObj == null || worldObj.isRemote || queues.isEmpty()) return;
        IGridNode own = getActionableNode();
        if (own == null || !getProxy().isReady()) return;
        tick++;
        int budget = BUDGET;
        int slice = Math.max(1, BUDGET / queues.size());
        for (int group = 0; group < queues.size() && budget > 0; group++) {
            if (queueCursor >= queues.size()) queueCursor = 0;
            DimensionQueue queue = queues.get(queueCursor++);
            World world = queue.world(tick);
            if (world == null) continue; // dimension unloaded: bindings stay, retry once it is back
            for (int visit = Math.min(slice, budget); visit > 0 && budget > 0; visit--) {
                if (queue.targets.isEmpty()) break;
                if (queue.cursor >= queue.targets.size()) queue.cursor = 0;
                budget--;
                refresh(queue.targets.get(queue.cursor++), world, own);
            }
        }
    }

    private void refresh(Target target, World world, IGridNode own) {
        try {
            IGridNode node = target.resolve(world);
            if (node == null || node == own || !permitted(own, target.owner) || !permitted(node, target.owner)) {
                target.disconnect();
                return;
            }
            // linked() covers both shapes: an edge of our own, and a same-network binding that owns no edge at all.
            if (!target.linked()) {
                target.disconnect();
                connect(target, node);
            }
        } catch (Exception e) {
            target.disconnect();
            target.report(e);
        }
    }

    private void changed() {
        getProxy().setIdlePowerUsage(1 + targets.size() * .1);
        syncChunks();
        markDirty();
    }

    private void queue(Target target) {
        DimensionQueue queue = null;
        for (DimensionQueue candidate : queues) {
            if (candidate.dimension == target.dimension) { queue = candidate; break; }
        }
        if (queue == null) {
            queue = new DimensionQueue(target.dimension);
            queues.add(queue);
        }
        queue.targets.add(target);
    }

    private void unqueue(Target target) {
        for (int i = 0; i < queues.size(); i++) {
            DimensionQueue queue = queues.get(i);
            if (queue.dimension != target.dimension) continue;
            queue.targets.remove(target);
            if (queue.cursor >= queue.targets.size()) queue.cursor = 0;
            if (queue.targets.isEmpty()) {
                queues.remove(i);
                if (queueCursor > i) queueCursor--;
            }
            return;
        }
    }

    /** Own chunk plus every target chunk, straight from the binding data: the loader never scans the world. */
    private void syncChunks() {
        if (worldObj == null || worldObj.isRemote) return;
        Map<Integer, List<Long>> wanted = new LinkedHashMap<>();
        chunk(wanted, worldObj.provider.dimensionId, xCoord, zCoord);
        for (Target target : targets.values()) chunk(wanted, target.dimension, target.x, target.z);
        RemoteChunkLoader.sync(ownerKey(), wanted);
    }

    private static void chunk(Map<Integer, List<Long>> wanted, int dimension, int x, int z) {
        List<Long> chunks = wanted.get(dimension);
        if (chunks == null) {
            chunks = new ArrayList<>();
            wanted.put(dimension, chunks);
        }
        long key = RemoteChunkLoader.key(x >> 4, z >> 4);
        if (!chunks.contains(key)) chunks.add(key);
    }

    private String ownerKey() {
        return worldObj.provider.dimensionId + ":" + xCoord + ":" + yCoord + ":" + zCoord;
    }

    private void disconnectAll() {
        for (Target target : targets.values()) target.disconnect();
    }

    @Override public void invalidate() {
        disconnectAll();
        if (worldObj != null && !worldObj.isRemote) RemoteChunkLoader.release(ownerKey());
        super.invalidate();
    }

    /** Chunk unload only loses the edges; the bindings are kept so they rebuild when the chunk returns. */
    @Override public void onChunkUnload() {
        disconnectAll();
        super.onChunkUnload();
    }

    @Override public void onReady() {
        getProxy().setVisualRepresentation(AEBlock.stack(this, "access"));
        getProxy().setIdlePowerUsage(1 + targets.size() * .1);
        super.onReady();
        syncChunks();
    }

    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveTargets(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (Target target : targets.values()) list.appendTag(target.save());
        tag.setTag("peRemoteTargets", list);
    }

    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadTargets(NBTTagCompound tag) {
        disconnectAll();
        targets.clear();
        queues.clear();
        queueCursor = 0;
        NBTTagList list = tag.getTagList("peRemoteTargets", 10);
        for (int i = 0; i < list.tagCount() && i < 65536; i++) {
            Target target = new Target(list.getCompoundTagAt(i));
            targets.put(target.key(), target);
            queue(target);
        }
        getProxy().setIdlePowerUsage(1 + targets.size() * .1);
        syncChunks();
    }

    /** One persisted binding; coordinates plus block name identify the device, class names only describe it. */
    private static final class Target {
        final int dimension, x, y, z, owner;
        final ForgeDirection side;
        final String block, detail;
        IGridConnection connection;
        IGridNode node;
        /** Same-network binding: no edge of our own exists, so validity is the shared grid itself. */
        private IGridNode anchor;
        private boolean reported;

        Target(TileEntity tile, ForgeDirection side, int owner) {
            this.owner = owner;
            dimension = tile.getWorldObj().provider.dimensionId;
            x = tile.xCoord; y = tile.yCoord; z = tile.zCoord;
            this.side = side;
            block = blockName(tile);
            detail = detail(tile);
        }

        Target(NBTTagCompound tag) {
            owner = tag.getInteger("owner");
            dimension = tag.getInteger("dim"); x = tag.getInteger("x"); y = tag.getInteger("y"); z = tag.getInteger("z");
            side = ForgeDirection.getOrientation(tag.getInteger("side"));
            block = tag.getString("block"); // empty on pre-upgrade saves: then only the coordinates identify it
            detail = tag.getString("detail");
        }

        static String blockName(TileEntity tile) {
            Block block = tile == null ? null : tile.getBlockType();
            String name = block == null ? null : Block.blockRegistry.getNameForObject(block);
            return name == null ? "" : name;
        }

        static String detail(TileEntity tile) {
            String gt = cpw.mods.fml.common.Loader.isModLoaded("gregtech") ? GTNodeBridge.identity(tile) : "";
            return tile.getClass().getName() + (gt.isEmpty() ? "" : ":" + gt);
        }

        boolean sameBlock(Target other) {
            return dimension == other.dimension && x == other.x && y == other.y && z == other.z;
        }

        String key() { return dimension + ":" + x + ":" + y + ":" + z + ":" + side.ordinal(); }

        IGridNode resolve(World world) {
            if (world == null || !world.blockExists(x, y, z)) return null;
            TileEntity tile = world.getTileEntity(x, y, z);
            if (tile == null || tile.isInvalid()) return null;
            if (!block.isEmpty() && !block.equals(blockName(tile))) return null;
            return RemoteNodeResolver.node(tile, side);
        }

        boolean linked() {
            if (node == null) return false;
            if (connection != null) return connected(connection, node);
            // A shared binding owns no edge, so it stays valid while both ends still sit on the one network.
            return anchor != null && anchor.getGrid() != null && anchor.getGrid() == node.getGrid();
        }

        void attach(IGridConnection connection, IGridNode node) {
            this.connection = connection;
            this.node = node;
            this.anchor = null;
            reported = false;
        }

        void attachShared(IGridNode node, IGridNode anchor) {
            this.connection = null;
            this.node = node;
            this.anchor = anchor;
            reported = false;
        }

        void disconnect() {
            if (connection != null && node != null) {
                for (IGridConnection edge : node.getConnections()) {
                    if (edge != connection) continue;
                    connection.destroy();
                    break;
                }
            }
            connection = null;
            node = null;
            anchor = null;
        }

        void report(Exception error) {
            if (reported) return;
            reported = true;
            PELogger.getLogger().warn("Wireless target " + dimension + ":" + x + ":" + y + ":" + z + " (" + detail + ") failed", error);
        }

        NBTTagCompound save() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("dim", dimension); tag.setInteger("x", x); tag.setInteger("y", y); tag.setInteger("z", z);
            tag.setInteger("side", side.ordinal()); tag.setInteger("owner", owner);
            tag.setString("block", block); tag.setString("detail", detail);
            return tag;
        }
    }

    /** Per-dimension rotation: an unloaded dimension costs one getWorld per tick and nothing else. */
    private static final class DimensionQueue {
        final int dimension;
        final List<Target> targets = new ArrayList<>();
        int cursor;
        World world;
        long stamp = -1;

        DimensionQueue(int dimension) {
            this.dimension = dimension;
        }

        World world(long tick) {
            if (stamp != tick) {
                stamp = tick;
                world = DimensionManager.getWorld(dimension);
            }
            return world;
        }
    }
}
