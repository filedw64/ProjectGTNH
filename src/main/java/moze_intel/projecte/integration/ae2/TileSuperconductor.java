package moze_intel.projecte.integration.ae2;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import appeng.api.AEApi;
import appeng.api.exceptions.ExistingConnectionException;
import appeng.api.exceptions.FailedConnection;
import appeng.api.implementations.parts.IPartCable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IFacadeContainer;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.parts.LayerFlags;
import appeng.api.parts.SelectedPart;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.helpers.ICustomCollision;
import appeng.parts.CableBusContainer;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkTile;
import appeng.util.Platform;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Superconducting cable: an AE2 routing node with its own channel capacity (see {@link ChannelCapacity}) that also
 * hosts a {@link CableBusContainer}, so native AE2 parts can be attached to it exactly like to AE2's own cable bus.
 *
 * <p>The delegation mirrors appeng/tile/networking/TileCableBus.java, with one deliberate difference: this cable has
 * no centre {@code PartCable}, so CableBusContainer.addToWorld() never wires "centre node &lt;-&gt; side part node".
 * {@link #connectParts()} does that instead, using the node the tile itself advertises to its neighbours.
 */
public final class TileSuperconductor extends AENetworkTile
        implements ExtendedChannelHost, IPartHost, ICustomCollision {
    private CableBusContainer cb = new CableBusContainer(this);

    public TileSuperconductor() {
        getProxy().setFlags(GridFlags.DENSE_CAPACITY);
        getProxy().setIdlePowerUsage(0);
    }

    public CableBusContainer getCableBus() {
        return cb;
    }

    public int pe$channels() {
        return ChannelCapacity.tier(AEBlock.tier(this));
    }

    @Override protected ItemStack getItemFromTile(Object obj) {
        return AEBlock.stack(this, "cable");
    }

    @Override public AECableType getCableConnectionType(ForgeDirection side) {
        return AECableType.DENSE;
    }

    /** The cable is not orientable; keeps the description stream identical to AE2's own cable bus. */
    @Override public boolean canBeRotated() {
        return false;
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * Equivalent to 695 tile/networking/TileCableBus.java:172-182 minus its self-destruct branch: this block *is* the
     * cable, so an empty bus is a normal state and must not keep the bus out of the world.
     *
     * <p>addToWorld() is the only thing that flips CableBusContainer.inWorld (695 parts/CableBusContainer.java:477-482)
     * and the only point where hosted parts get setPartHostInfo(...) + addToWorld() (same file, 488-517), which is what
     * gives a part its IGridNode (695 parts/AEBasePart.java:263-266 -> me/helpers/AENetworkProxy.java:108-119 turning
     * isReady on, then 121-129 creating the node). The old {@code if (!cb.isEmpty())} guard made that unreachable: with
     * no centre PartCable a freshly placed cable's bus is always empty, inWorld stayed false forever, and every later
     * addPart() skipped its own {@code if (this.inWorld) bp.addToWorld()} (695 parts/CableBusContainer.java:183, :226).
     * Calling it unconditionally is safe and idempotent - it returns immediately once in world (:478-480).
     */
    @Override public void onReady() {
        getProxy().setVisualRepresentation(AEBlock.stack(this, "cable"));
        super.onReady();
        cb.addToWorld();
        connectParts();
    }

    @Override public void invalidate() {
        super.invalidate();
        cb.removeFromWorld();
    }

    @Override public void onChunkUnload() {
        super.onChunkUnload();
        cb.removeFromWorld();
    }

    @TileEvent(TileEventType.WORLD_NBT_WRITE)
    public void writeCableBus(NBTTagCompound data) {
        cb.writeToNBT(data);
    }

    @TileEvent(TileEventType.WORLD_NBT_READ)
    public void readCableBus(NBTTagCompound data) {
        cb.readFromNBT(data);
    }

    @TileEvent(TileEventType.NETWORK_WRITE)
    public void writeCableBusStream(ByteBuf data) throws IOException {
        cb.writeToStream(data);
    }

    @TileEvent(TileEventType.NETWORK_READ)
    public boolean readCableBusStream(ByteBuf data) throws IOException {
        return cb.readFromStream(data);
    }

    /**
     * Wires every hosted part into the grid through the cable's own routing node.
     *
     * <p>Node choice: {@link #getActionableNode()} is {@code getProxy().getNode()}, i.e. the very same node this tile
     * hands out through {@code IGridHost.getGridNode(ForgeDirection)} (AENetworkTile:45-47). Using it keeps one node per
     * cable, so ChannelCapacity / ChannelNodeMixin still account exactly one dense connection per cable face, and the
     * parts become ordinary machines on that grid. A part's node is never exposed to neighbours: delegating
     * getGridNode() to the cable bus (as TileCableBus does) would replace the cable node with a part node and break
     * both the channel accounting and the arm geometry of the neighbouring cable.
     *
     * <p>{@code ExistingConnectionException} extends {@code FailedConnection} and simply means the edge is already
     * there, which is success for us.
     */
    private void connectParts() {
        if (worldObj == null || worldObj.isRemote) return;
        IGridNode cableNode = getActionableNode();
        if (cableNode == null) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            IPart part = cb.getPart(side);
            if (part == null) continue;
            IGridNode partNode = part.getGridNode();
            if (partNode == null || partNode == cableNode) continue;
            try {
                AEApi.instance().createGridConnection(cableNode, partNode);
            } catch (ExistingConnectionException alreadyWired) {
                // Already connected: nothing to do.
            } catch (FailedConnection denied) {
                // Security rejection or unusable node: leave the part isolated instead of taking the cable down.
            }
        }
    }

    // ------------------------------------------------------------------ IPartHost

    @Override public IFacadeContainer getFacadeContainer() {
        return cb.getFacadeContainer();
    }

    /**
     * Same as 695 parts/CableBusContainer.java:110-148, plus one refusal: a native cable part would be accepted into the
     * empty centre slot (:136) and mount a second routing node (:172-206) that nothing ever exposes to neighbours, while
     * its own centre wiring would duplicate the edges {@link #connectParts()} creates. Buses and facades stay allowed -
     * facades never reach the IPartItem branch (:112-114).
     */
    @Override public boolean canAddPart(ItemStack is, ForgeDirection side) {
        if (is != null && is.getItem() instanceof IPartItem) {
            ItemStack single = is.copy();
            single.stackSize = 1;
            if (((IPartItem) is.getItem()).createPartFromItemStack(single) instanceof IPartCable) return false;
        }
        return cb.canAddPart(is, side);
    }

    @Override public ForgeDirection addPart(ItemStack is, ForgeDirection side, EntityPlayer owner) {
        ForgeDirection added = cb.addPart(is, side, owner);
        if (added != null) {
            // A part handed in after onReady() would otherwise keep the bus out of the world (:183/:226 are the only
            // mount points); before onReady() the part is mounted by onReady()'s unconditional addToWorld() instead,
            // which is why this only fires once the tile's own proxy is ready (695 AENetworkProxy.java:108-109).
            if (getProxy().isReady() && !cb.isInWorld()) cb.addToWorld();
            // CableBusContainer only wires side parts to a centre cable; this bus has none, so wire them here.
            connectParts();
        }
        return added;
    }

    @Override public IPart getPart(ForgeDirection side) {
        return cb.getPart(side);
    }

    @Override public void removePart(ForgeDirection side, boolean suppressUpdate) {
        // CableBusContainer.removePart ends with part.removeFromWorld(), i.e. AEBasePart.proxy.invalidate() ->
        // GridNode.destroy(), which tears down our edge to that part as well.
        cb.removePart(side, suppressUpdate);
    }

    @Override public AEColor getColor() {
        return cb.getColor();
    }

    @Override public void clearContainer() {
        cb = new CableBusContainer(this);
    }

    @Override public boolean isBlocked(ForgeDirection side) {
        return false;
    }

    @Override public SelectedPart selectPart(Vec3 pos) {
        return cb.selectPart(pos);
    }

    @Override public void markForSave() {
        markDirty();
    }

    @Override public void partChanged() {
        notifyNeighbors();
    }

    @Override public boolean hasRedstone(ForgeDirection side) {
        return cb.hasRedstone(side);
    }

    @Override public boolean isEmpty() {
        return cb.isEmpty();
    }

    @Override public Set<LayerFlags> getLayerFlags() {
        return cb.getLayerFlags();
    }

    // ------------------------------------------------------------------ ICustomCollision

    /**
     * The host is the only one that knows where its parts sit, so the block asks it here and merges the answer into
     * collision, ray trace and the selection outline (AEBlock.traceBoxes). This mirrors AE2's own host,
     * 695 tile/networking/TileCableBus.java:235-237 delegating to 695 parts/CableBusContainer.java:585-613.
     *
     * <p>ignoreConnections is false so a part keeps its own box instead of being reduced to the 6..10 core; the
     * centre-cable special case that flag guards (CableBusContainer.java:595-596) never fires here because this bus
     * has no centre PartCable. includeFacades stays true so a facade is pickable. Not client only: PartPlacement
     * ray traces on the server too (695 parts/PartPlacement.java:196).
     */
    @Override public Iterable<AxisAlignedBB> getSelectedBoundingBoxesFromPool(World w, int x, int y, int z,
            Entity e, boolean visual) {
        return cb.getSelectedBoundingBoxesFromPool(false, true, e, visual);
    }

    /** Same shape as 695 tile/networking/TileCableBus.java:283-289: fresh copies, since callers shift them by x/y/z. */
    @Override public void addCollidingBlockToList(World w, int x, int y, int z, AxisAlignedBB bb,
            List<AxisAlignedBB> out, Entity e) {
        for (AxisAlignedBB box : getSelectedBoundingBoxesFromPool(w, x, y, z, e, false)) {
            out.add(AxisAlignedBB.getBoundingBox(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ));
        }
    }

    /**
     * AE2 calls this when the multipart became empty and expects the host to disappear. Here the block IS the cable, so
     * the host is never disposed of: just refresh the visual state.
     */
    @Override public void cleanup() {
        markForUpdate();
    }

    @Override public void notifyNeighbors() {
        if (worldObj != null && worldObj.blockExists(xCoord, yCoord, zCoord) && !CableBusContainer.isLoading()) {
            Platform.notifyBlocksOfNeighbors(worldObj, xCoord, yCoord, zCoord);
        }
    }

    @Override public boolean isInWorld() {
        return cb.isInWorld();
    }
}
