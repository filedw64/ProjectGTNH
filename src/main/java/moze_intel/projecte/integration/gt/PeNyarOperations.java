package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.function.ToLongBiFunction;

import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Server-thread membership inspection and surplus transfers for one Nyar frequency. */
public final class PeNyarOperations {

    private PeNyarOperations() {}

    public static final class Result {
        public final int members;
        public final boolean hasAnchor;
        public final int dim, x, y, z;
        public final BigInteger movedItems, movedFluids;

        private Result(Group<?> group, BigInteger items, BigInteger fluids) {
            members = group.members;
            hasAnchor = group.anchor != null;
            dim = group.dim;
            x = group.x;
            y = group.y;
            z = group.z;
            movedItems = items;
            movedFluids = fluids;
        }
    }

    public static Result inspect(MTEHatchProjectEBase host) {
        return new Result(scan(host == null ? 0 : host.pe$nyarFreq(), host), BigInteger.ZERO, BigInteger.ZERO);
    }

    public static Result reflow(MTEHatchProjectEBase host) {
        final Group<MTEHatchProjectEBase> group = scan(host == null ? 0 : host.pe$nyarFreq(), host);
        final MTEHatchProjectEBase anchor = group.reflowAnchor();
        BigInteger items = BigInteger.ZERO;
        BigInteger fluids = BigInteger.ZERO;
        if (anchor != null) {
            final AENetworkProxy proxy = anchor.getProxy();
            final BaseActionSource source = anchor.pe$actionSource();
            if (proxy != null && proxy.isActive() && source != null) {
                try {
                    final IStorageGrid storage = proxy.getStorage();
                    final PeNyarPool pool = anchor.pe$nyarPool();
                    final PeNyarFilter filter = pool.pe$filter();
                    items = transferAll(pool.pe$items(), filter::pe$flowOutItem, storage.getItemInventory(), source);
                    fluids = transferAll(pool.pe$fluids(), filter::pe$flowOutFluid, storage.getFluidInventory(), source);
                } catch (GridAccessException ignored) {
                    // A node may lose its grid before its storage can be acquired.
                } finally {
                    if (items.signum() > 0 || fluids.signum() > 0) anchor.pe$nyarTouch();
                }
            }
        }
        return new Result(group, items, fluids);
    }

    /** Iterate stock entries once. Several whitelist cells can specify retention for the same entry. */
    static <S extends IAEStack<S>> BigInteger transferAll(Iterable<S> stock, ToLongBiFunction<S, Long> flowOut,
        IMEInventory<S> inventory, BaseActionSource source) {
        BigInteger total = BigInteger.ZERO;
        for (S live : stock) {
            if (live == null || live.getStackSize() <= 0L) continue;
            final long allowed = flowOut.applyAsLong(live, live.getStackSize());
            final long moved = transfer(live, allowed, inventory, source);
            if (moved > 0L) total = total.add(BigInteger.valueOf(moved));
        }
        return total;
    }

    static <S extends IAEStack<S>> long transfer(S live, long allowed, IMEInventory<S> inventory,
        BaseActionSource source) {
        if (allowed <= 0L) return 0L;
        final S request = live.copy();
        request.setStackSize(allowed);
        final S rest = inventory.injectItems(request, Actionable.MODULATE, source);
        final long rejected = rest == null ? 0L : Math.min(allowed, Math.max(0L, rest.getStackSize()));
        final long moved = allowed - rejected;
        if (moved > 0L) live.setStackSize(live.getStackSize() - moved);
        return moved;
    }

    static Group<MTEHatchProjectEBase> scan(int frequency, MTEHatchProjectEBase requester) {
        final int network = PeNyarNet.pe$clamp(frequency);
        final Group<MTEHatchProjectEBase> group = new Group<>(requester);
        if (network == 0) return group;
        for (MTEHatchProjectEBase member : PeNyarNet.pe$members(network)) {
            if (member == null || member.pe$nyarFreq() != network || !member.isValid() || !member.pe$nyarActive()) continue;
            final IGregTechTileEntity base = member.getBaseMetaTileEntity();
            if (base == null) continue;
            final World world = base.getWorld();
            if (world == null || world.isRemote || DimensionManager.getWorld(world.provider.dimensionId) != world) continue;
            final int x = base.getXCoord(), y = base.getYCoord(), z = base.getZCoord();
            if (!world.blockExists(x, y, z)) continue;
            if (world.getTileEntity(x, y, z) != base) {
                PeNyarNet.pe$leave(network, member);
                continue;
            }
            group.member(member, member.pe$nyarConnected(), world.provider.dimensionId, x, y, z);
        }
        if (group.online > 1 && GTHatchConfig.debug()) {
            MTEHatchProjectEBase.pe$logNyarAnchor(network, group.anchor, group.online);
        }
        return group;
    }

    static final class Group<M> {
        final M requester;
        M anchor;
        int members, online;
        int dim, x, y, z;
        boolean requesterPresent;

        Group(M requester) {
            this.requester = requester;
        }

        void member(M candidate, boolean connected, int nextDim, int nextX, int nextY, int nextZ) {
            members++;
            if (candidate == requester) requesterPresent = true;
            if (!connected) return;
            online++;
            if (anchor != null) {
                int order = Integer.compare(nextX, x);
                if (order == 0) order = Integer.compare(nextY, y);
                if (order == 0) order = Integer.compare(nextZ, z);
                if (order == 0) order = Integer.compare(nextDim, dim);
                if (order >= 0) return;
            }
            anchor = candidate;
            dim = nextDim;
            x = nextX;
            y = nextY;
            z = nextZ;
        }

        M reflowAnchor() {
            return requesterPresent ? anchor : null;
        }
    }
}
