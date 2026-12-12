package moze_intel.projecte.integration.ae2;

public final class TileOverlimitController extends appeng.tile.networking.TileController implements ExtendedChannelHost {
    public int pe$channels() { return ChannelCapacity.tier(AEBlock.tier(this)); }
    @Override protected net.minecraft.item.ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "controller"); }
    @Override public void onReady() {
        getProxy().setVisualRepresentation(AEBlock.stack(this, "controller"));
        super.onReady();
    }
}
