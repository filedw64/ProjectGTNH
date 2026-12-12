package moze_intel.projecte.integration.ae2;

import appeng.api.parts.IPartHost;
import appeng.parts.misc.PartInterface;
import moze_intel.projecte.PECore;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Yuheng ME interface as an AE2 part. The tier comes from the item damage and drives the pattern capacity that
 * InterfaceMixin allocates on the DualityInterface (pages * 36 slots).
 */
public class PEPartPagedInterface extends PartInterface implements PagedTier {

    /** NBT int of this part: the push face as a ForgeDirection ordinal, or {@link PePushFace#DEFAULT} when unset. */
    public static final String PE_PUSH_FACE_KEY = "pePushFace";

    private int pe$pushFaceStored = PePushFace.DEFAULT;

    public PEPartPagedInterface(ItemStack is) {
        super(is);
    }

    public AETier pe$tier() {
        return ItemPEPartInterface.tierOf(getItemStack());
    }

    @Override
    public int pe$pages() {
        return pe$tier().pages;
    }

    /** Pattern inventory this part exposes to the paged GUI. */
    public IInventory pe$patterns() {
        return getInterfaceDuality().getPatterns();
    }

    /**
     * The face the auto-crafting push hands to the neighbour's own {@code ISidedInventory}.
     *
     * <p>Unset falls back to the face opposite the mount side, which is the face 695 DualityInterface:1106 passes
     * today ({@code s.getOpposite()} for the {@code s} that 695 PartInterface:347 pins to the mount side), so an old
     * save keeps its old behaviour byte for byte.</p>
     */
    public ForgeDirection pe$pushFace() {
        return ForgeDirection.getOrientation(PePushFace.resolve(pe$pushFaceStored, pe$mountOppositeOrdinal()));
    }

    /** The stored value for the container: a ForgeDirection ordinal, or {@link PePushFace#DEFAULT}. */
    public int pe$pushFaceOrdinal() {
        return pe$pushFaceStored;
    }

    /** Stores one face and marks it for saving. A null or {@code UNKNOWN} direction changes nothing. */
    public boolean pe$setPushFace(ForgeDirection face) {
        if (face == null || face == ForgeDirection.UNKNOWN) return false;
        pe$pushFaceStored = face.ordinal();
        // 695 AEBasePart:163-165 is AE2's own "a part changed" path: it marks the cable bus tile dirty (695
        // CableBusContainer:365 -> 695 TileCableBus:246 markDirty), and that tile's NBT is what carries part NBT.
        final IPartHost host = getHost();
        if (host != null) host.markForSave();
        return true;
    }

    @Override
    public void readFromNBT(NBTTagCompound data) {
        super.readFromNBT(data); // 695 PartInterface:170-174: the proxy, then the duality's own keys
        pe$pushFaceStored = data.hasKey(PE_PUSH_FACE_KEY) && PePushFace.valid(data.getInteger(PE_PUSH_FACE_KEY))
                ? data.getInteger(PE_PUSH_FACE_KEY)
                : PePushFace.DEFAULT;
    }

    @Override
    public void writeToNBT(NBTTagCompound data) {
        super.writeToNBT(data); // 695 PartInterface:176-180, the same tag, under a key of our own
        data.setInteger(PE_PUSH_FACE_KEY, pe$pushFaceStored);
    }

    /**
     * Ordinal of the injection face AE2 uses when nothing is set: the opposite of the mount side (695 AEBasePart:506).
     */
    private int pe$mountOppositeOrdinal() {
        // Null until 695 AEBasePart:269-273 setPartHostInfo places the part on a cable, which always happens before the
        // host can tick it. The fallback is unreachable during a push; it exists only to keep pe$pushFace() non-null.
        final ForgeDirection mount = getSide();
        if (mount == null || mount == ForgeDirection.UNKNOWN) return ForgeDirection.NORTH.ordinal();
        return mount.getOpposite().ordinal();
    }

    @Override
    public boolean onPartActivate(EntityPlayer player, Vec3 pos) {
        if (player.isSneaking()) return false;
        if (player.worldObj.isRemote) return true;
        TileEntity tile = getHost() == null ? null : getHost().getTile();
        if (tile != null) {
            player.openGui(PECore.instance, AEGuiHandler.PART_INTERFACE_BASE + getSide().ordinal(), player.worldObj,
                    tile.xCoord, tile.yCoord, tile.zCoord);
        }
        return true;
    }
}
