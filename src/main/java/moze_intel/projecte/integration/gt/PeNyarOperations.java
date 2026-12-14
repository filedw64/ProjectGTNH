package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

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
import moze_intel.projecte.integration.ae2.ExactAmounts;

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
        return transfer(scan(host == null ? 0 : host.pe$nyarFreq(), host));
    }

    static void tick(MTEHatchProjectEBase host) {
        if (!host.pe$nyarConnected() || !host.pe$nyarPool().pe$hasReflowRules()) return;
        final Group<MTEHatchProjectEBase> group = scan(host.pe$nyarFreq(), host);
        if (group.reflowAnchor() == host) transfer(group);
    }

    private static Result transfer(Group<MTEHatchProjectEBase> group) {
        final MTEHatchProjectEBase anchor = group.reflowAnchor();
        BigInteger items = BigInteger.ZERO;
        BigInteger fluids = BigInteger.ZERO;
        final PeNyarPool pool = anchor == null ? null : anchor.pe$nyarPool();
        if (pool != null && pool.pe$hasReflowRules()) {
            final AENetworkProxy proxy = anchor.getProxy();
            final BaseActionSource source = anchor.pe$actionSource();
            if (proxy != null && proxy.isActive() && source != null) {
                try {
                    final IStorageGrid storage = proxy.getStorage();
                    items = pool.pe$reflowItems(storage.getItemInventory(), source);
                    fluids = pool.pe$reflowFluids(storage.getFluidInventory(), source);
                } catch (GridAccessException ignored) {
                    // A node may lose its grid before its storage can be acquired.
                }
            }
        }
        return new Result(group, items, fluids);
    }

    static <S extends IAEStack<S>> long offer(S template, long amount, IMEInventory<S> inventory,
        BaseActionSource source) {
        final S request = template.copy();
        request.setStackSize(amount);
        final S rest = inventory.injectItems(request, Actionable.MODULATE, source);
        return amount - ExactAmounts.get(rest).max(BigInteger.ZERO).min(BigInteger.valueOf(amount)).longValue();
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
