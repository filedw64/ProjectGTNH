package moze_intel.projecte.integration.ae2;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

/** Resolves the AE node a player meant to click, including cable-bus parts and GT meta entities. */
public final class RemoteNodeResolver {
    private RemoteNodeResolver() {}

    public static IGridNode node(TileEntity tile, ForgeDirection side) {
        if (tile == null || tile.isInvalid()) return null;
        ForgeDirection dir = side == null ? ForgeDirection.UNKNOWN : side;
        // Parts first: a part host would otherwise hand back the center cable instead of the clicked device.
        if (tile instanceof IPartHost) {
            IGridNode inside = part((IPartHost) tile, dir);
            if (inside != null) return inside;
        }
        if (tile instanceof IGridHost) {
            IGridNode node = ((IGridHost) tile).getGridNode(dir);
            if (node != null) return node;
            if (dir != ForgeDirection.UNKNOWN) {
                node = ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN);
                if (node != null) return node;
            }
        }
        if (tile instanceof IActionHost) {
            IGridNode node = ((IActionHost) tile).getActionableNode();
            if (node != null) return node;
        }
        if (tile instanceof IGridProxyable) {
            IGridNode node = ((IGridProxyable) tile).getProxy().getNode();
            if (node != null) return node;
        }
        // Some addon hosts expose the AE proxy via their meta entity rather than the base tile.
        if (cpw.mods.fml.common.Loader.isModLoaded("gregtech")) return GTNodeBridge.node(tile, dir);
        return null;
    }

    /**
     * True for every tile that can join a grid at all, node or not: IGridHost covers IGridProxyable, and a part host
     * answers through its parts. AE creates the node only once onReady has run (695 AENetworkProxy.java:121-129), which
     * a scheduled init does on a later server tick (695 TickHandler.java:88-93), so {@code node(...) == null} says
     * nothing about whether the block is a device.
     */
    public static boolean host(TileEntity tile) {
        if (tile == null || tile.isInvalid()) return false;
        if (tile instanceof IGridHost || tile instanceof IActionHost || tile instanceof IPartHost) return true;
        return cpw.mods.fml.common.Loader.isModLoaded("gregtech")
                && GTNodeBridge.node(tile, ForgeDirection.UNKNOWN) != null;
    }

    /**
     * Second attempt for a host whose node is missing or still outside any grid. onReady is the only public entry that
     * raises the isReady flag getNode waits for, and it is idempotent there (695 AENetworkProxy.java:108-129);
     * updateState is the public repair for a node that exists without a grid (695 IGridNode.java:51,
     * 695 GridNode.java:197-208). Server only: a client proxy must never be told it is ready.
     */
    public static IGridNode refresh(TileEntity tile, ForgeDirection side) {
        if (tile == null || tile.isInvalid() || tile.getWorldObj() == null || tile.getWorldObj().isRemote)
            return node(tile, side);
        AENetworkProxy proxy = proxy(tile, side);
        if (proxy != null && !proxy.isReady()) proxy.onReady();
        IGridNode node = node(tile, side);
        if (node != null && node.getGrid() == null) {
            try {
                node.updateState();
            } catch (RuntimeException e) {
                return node; // the caller still reports a grid-less node as not ready
            }
        }
        return node;
    }

    private static AENetworkProxy proxy(TileEntity tile, ForgeDirection side) {
        if (tile instanceof IGridProxyable) return ((IGridProxyable) tile).getProxy();
        if (tile instanceof IPartHost) {
            IPart part = partAt((IPartHost) tile, side == null ? ForgeDirection.UNKNOWN : side);
            if (part instanceof IGridProxyable) return ((IGridProxyable) part).getProxy();
        }
        return null;
    }

    private static IPart partAt(IPartHost host, ForgeDirection side) {
        IPart part = host.getPart(side);
        if (part == null && side != ForgeDirection.UNKNOWN) part = host.getPart(ForgeDirection.UNKNOWN);
        return part;
    }

    private static IGridNode part(IPartHost host, ForgeDirection side) {
        IPart part = partAt(host, side);
        if (part == null) return null;
        IGridNode node = part.getExternalFacingNode();
        if (node != null) return node;
        return part.getGridNode();
    }
}
