package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.networking.IGridHost;
import appeng.api.util.AECableType;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * The single geometry source for the superconducting cable: the central 6..10 core plus one arm towards every
 * direction the cable is really linked to. Rendering (AECableRenderer), collision (AEBlock.addCollisionBoxesToList),
 * ray tracing (AEBlock.collisionRayTrace) and the selection outline all read from here, so the visible model and the
 * physical hit box cannot drift apart.
 *
 * <p>Deliberately free of @SideOnly: the server builds exactly the same boxes as the client, otherwise standing on a
 * cable would be decided by constants that only one side knows.
 */
public final class AECableBoxes {
    /** Core box, identical to the 6F/16F..10F/16F bounds the block constructor starts with. */
    public static final double MIN = 6.0D / 16.0D;
    public static final double MAX = 10.0D / 16.0D;

    public interface Sink {
        void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
    }

    private AECableBoxes() {}

    public static void core(Sink sink) {
        sink.box(MIN, MIN, MIN, MAX, MAX, MAX);
    }

    public static void arm(ForgeDirection dir, Sink sink) {
        switch (dir) {
            case DOWN: sink.box(MIN, 0.0D, MIN, MAX, MIN, MAX); break;
            case UP: sink.box(MIN, MAX, MIN, MAX, 1.0D, MAX); break;
            case NORTH: sink.box(MIN, MIN, 0.0D, MAX, MAX, MIN); break;
            case SOUTH: sink.box(MIN, MIN, MAX, MAX, MAX, 1.0D); break;
            case WEST: sink.box(0.0D, MIN, MIN, MIN, MAX, MAX); break;
            case EAST: sink.box(MAX, MIN, MIN, 1.0D, MAX, MAX); break;
            default: break;
        }
    }

    /** Core plus every linked arm, in block relative 0..1 coordinates. */
    public static void emit(IBlockAccess world, int x, int y, int z, Sink sink) {
        core(sink);
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            if (links(world, x, y, z, dir)) arm(dir, sink);
        }
    }

    /** Block relative boxes; safe on both sides (see {@link #links}). */
    public static List<AxisAlignedBB> boxes(IBlockAccess world, int x, int y, int z) {
        final List<AxisAlignedBB> out = new ArrayList<AxisAlignedBB>(7);
        emit(world, x, y, z, new Sink() {
            @Override public void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
                out.add(AxisAlignedBB.getBoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
            }
        });
        return out;
    }

    /** World space boxes that intersect the mask, appended to out. Null mask means "everything". */
    public static void addBoxes(final IBlockAccess world, final int x, final int y, final int z,
            final AxisAlignedBB mask, final List<AxisAlignedBB> out) {
        emit(world, x, y, z, new Sink() {
            @Override public void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
                AxisAlignedBB box = AxisAlignedBB.getBoundingBox(x + minX, y + minY, z + minZ,
                        x + maxX, y + maxY, z + maxZ);
                if (mask == null || mask.intersectsWith(box)) out.add(box);
            }
        });
    }

    /**
     * A neighbouring cable of this mod always counts as linked. Anything else must be an AE2 grid host that really
     * faces us: on the server the neighbour node is the authority, while nodes never exist on the client, so there the
     * advertised cable connection type stands in for it (same rule the neighbour itself renders with).
     */
    public static boolean links(IBlockAccess world, int x, int y, int z, ForgeDirection dir) {
        int nx = x + dir.offsetX;
        int ny = y + dir.offsetY;
        int nz = z + dir.offsetZ;
        Block neighbor = world.getBlock(nx, ny, nz);
        if (neighbor instanceof AEBlock && "cable".equals(((AEBlock) neighbor).kind)) return true;
        TileEntity tile = world.getTileEntity(nx, ny, nz);
        if (!(tile instanceof IGridHost)) return false;
        IGridHost host = (IGridHost) tile;
        ForgeDirection face = dir.getOpposite();
        if (host.getGridNode(face) != null) return true;
        return host.getCableConnectionType(face) != AECableType.NONE;
    }
}
