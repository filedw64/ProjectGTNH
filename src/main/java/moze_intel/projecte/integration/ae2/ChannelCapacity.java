package moze_intel.projecte.integration.ae2;

import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridHost;
import appeng.tile.networking.TileController;

public final class ChannelCapacity {
    private ChannelCapacity() {}
    public static int tier(AETier tier) { return tier == AETier.DARK ? 64 : tier == AETier.RED ? 1024 : 65536; }
    public static boolean enabled() {
        return appeng.core.AEConfig.instance.isFeatureEnabled(appeng.core.features.AEFeature.Channels);
    }
    public static int controllerFace(IGridHost host) {
        return host instanceof ExtendedChannelHost ? ((ExtendedChannelHost) host).pe$channels() : 32;
    }
    public static int capacity(IGridNode node, int original) {
        if (!enabled()) return original;
        IGridHost host = node.getMachine();
        if (!(host instanceof ExtendedChannelHost) || host instanceof TileController) return original;
        return ((ExtendedChannelHost) host).pe$channels();
    }
}
