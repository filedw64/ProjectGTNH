package moze_intel.projecte.integration.ae2;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

/** Loaded only with GT; handles GT5, programmablehatches and GTNL through their actual meta entity. */
public final class GTNodeBridge {
    private GTNodeBridge() {}

    public static String identity(TileEntity tile) {
        if (!(tile instanceof IGregTechTileEntity)) return "";
        IGregTechTileEntity base = (IGregTechTileEntity) tile;
        Object meta = base.getMetaTileEntity();
        return base.getMetaTileID() + ":" + (meta == null ? "" : meta.getClass().getName());
    }

    public static IGridNode node(TileEntity tile, ForgeDirection side) {
        if (!(tile instanceof IGregTechTileEntity)) return null;
        Object meta = ((IGregTechTileEntity) tile).getMetaTileEntity();
        if (meta == null) return null;
        ForgeDirection dir = side == null ? ForgeDirection.UNKNOWN : side;
        IGridNode node = nodeOf(meta, dir);
        // GT faces do not all answer: the meta entity is orientation agnostic, so ask it without one.
        if (node == null && dir != ForgeDirection.UNKNOWN) node = nodeOf(meta, ForgeDirection.UNKNOWN);
        if (node == null && meta instanceof IGridProxyable) node = ((IGridProxyable) meta).getProxy().getNode();
        return node;
    }

    private static IGridNode nodeOf(Object meta, ForgeDirection side) {
        if (meta instanceof IGridHost) {
            IGridNode node = ((IGridHost) meta).getGridNode(side);
            if (node != null) return node;
        }
        if (meta instanceof IActionHost) return ((IActionHost) meta).getActionableNode();
        return null;
    }
}
