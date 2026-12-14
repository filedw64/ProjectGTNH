package moze_intel.projecte.integration.ae2;

import appeng.api.networking.IGridNode;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

/** Sneak-use an access block to select it, then use the stone on targets to toggle links. */
public final class RemoteBinding {
    private static final String KEY = "peRemoteAccess";

    private RemoteBinding() {}

    /**
     * Entry point of {@code Item.onItemUseFirst}, so it runs on both sides. The client must answer false: a client-side
     * true makes PlayerControllerMP return before it queues the C08 packet (PlayerControllerMP.java:367-389), and then
     * the server never sees the click. Every branch below this guard is therefore server-only, and the server answers
     * true only for the clicks it actually consumes - that is what keeps the block behind the click from activating
     * (ItemInWorldManager.java:393-422). A hint that consumes nothing must answer false.
     */
    public static boolean use(ItemStack stone, EntityPlayer player, World world, int x, int y, int z, int side) {
        if (world == null || world.isRemote || stone == null || player == null) return false;
        try {
            if (player.isSneaking() && isAccess(world, x, y, z)) return select(stone, player, world, x, y, z);
            NBTTagCompound chosen = selected(stone);
            // Host based, never node based: an AE tile that has not seen a server tick yet has no node at all
            // (695 AENetworkProxy.java:121-129), and calling it "not a device" would clear the selection instead.
            boolean device = RemoteNodeResolver.host(world.getTileEntity(x, y, z));
            if (chosen == null) {
                // Nothing selected yet: a plain click on a device only explains how to select one, and eats the click so
                // the device's own GUI does not open where a binding was expected.
                if (device && !player.isSneaking()) {
                    player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.nosource"));
                    return true;
                }
                // A sneaking click with nothing selected stays free: it falls through to block activation and to item
                // use, which is what keeps the sage stone's transmutation on AE2 blocks reachable.
                return false;
            }
            if (player.isSneaking() && !device) {
                stone.getTagCompound().removeTag(KEY);
                player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.cleared"));
                return false; // and let the stone transmute as usual
            }
            return bind(chosen, player, world, x, y, z, side);
        } catch (Throwable t) {
            PELogger.getLogger().warn("Wireless binding failed at " + world.provider.dimensionId + ":" + x + ":" + y + ":" + z, t);
            player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.failed"));
            return true;
        }
    }

    /**
     * Drops the selection this stone carries, if any, and answers whether one was actually there: the caller uses the
     * answer to tell "cleared" from "nothing to clear". The same key and the same removal the sneak-click path at
     * {@code use} performs, asked through the same {@link #selected} test - never the targets, which live on the
     * connector ({@code TileRemoteAccess}).
     */
    public static boolean clearPending(ItemStack stone) {
        if (stone == null || selected(stone) == null) return false;
        stone.getTagCompound().removeTag(KEY);
        return true;
    }

    private static boolean select(ItemStack stone, EntityPlayer player, World world, int x, int y, int z) {
        TileRemoteAccess remote = access(world, x, y, z);
        if (remote == null) return false;
        // A connector placed or loaded this tick has no node yet, which is not a permission problem: let its proxy come
        // up (695 AENetworkProxy.java:108-129) and then say so. The click is consumed even when the node stays away:
        // sneaking on a connector only ever means "select it", and answering false would let the click fall through to
        // block activation and then to item use, where the stone's world transmutation can replace the block.
        IGridNode node = ready(remote);
        if (node == null) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.notready"));
            return true;
        }
        if (!TileRemoteAccess.allowed(node, player)) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.denied"));
            return true;
        }
        if (!stone.hasTagCompound()) stone.setTagCompound(new NBTTagCompound());
        NBTTagCompound selected = new NBTTagCompound();
        selected.setInteger("dim", world.provider.dimensionId); selected.setInteger("x", x);
        selected.setInteger("y", y); selected.setInteger("z", z);
        stone.getTagCompound().setTag(KEY, selected);
        player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.selected"));
        return true;
    }

    /** The connector's own node, waking its proxy once: a fresh tile only builds one on the next server tick. */
    private static IGridNode ready(TileRemoteAccess remote) {
        IGridNode node = remote.getActionableNode();
        if (node != null && node.getGrid() != null) return node;
        node = RemoteNodeResolver.refresh(remote, ForgeDirection.UNKNOWN);
        return node == null || node.getGrid() == null ? null : node;
    }

    private static boolean bind(NBTTagCompound selected, EntityPlayer player, World world, int x, int y, int z, int side) {
        World sourceWorld = DimensionManager.getWorld(selected.getInteger("dim"));
        int sx = selected.getInteger("x"), sy = selected.getInteger("y"), sz = selected.getInteger("z");
        TileRemoteAccess source = sourceWorld != null && sourceWorld.blockExists(sx, sy, sz)
                ? access(sourceWorld, sx, sy, sz) : null;
        if (source == null) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.unloaded"));
            return true;
        }
        TileRemoteAccess.Result result = source.bind(player, world.getTileEntity(x, y, z),
                ForgeDirection.getOrientation(side));
        player.addChatMessage(new ChatComponentTranslation(message(result)));
        return true;
    }

    private static String message(TileRemoteAccess.Result result) {
        switch (result) {
            case BOUND: return "pe.ae.remote.bound";
            case REMOVED: return "pe.ae.remote.removed";
            case DUPLICATE: return "pe.ae.remote.duplicate";
            case DENIED: return "pe.ae.remote.denied";
            case UNSUPPORTED: return "pe.ae.remote.unsupported";
            case NOTREADY: return "pe.ae.remote.notready";
            case FULL: return "pe.ae.remote.full";
            case CONFLICT: return "pe.ae.remote.conflict";
            default: return "pe.ae.remote.failed";
        }
    }

    private static TileRemoteAccess access(World world, int x, int y, int z) {
        if (world == null) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        return tile instanceof TileRemoteAccess ? (TileRemoteAccess) tile : null;
    }

    /** Also true on the client, where the AE tile entity is not synced and only the block is known. */
    private static boolean isAccess(World world, int x, int y, int z) {
        if (access(world, x, y, z) != null) return true;
        Block block = world.getBlock(x, y, z);
        return block instanceof AEBlock && "access".equals(((AEBlock) block).kind);
    }

    private static NBTTagCompound selected(ItemStack stone) {
        if (!stone.hasTagCompound() || !stone.getTagCompound().hasKey(KEY)) return null;
        return stone.getTagCompound().getCompoundTag(KEY);
    }
}
