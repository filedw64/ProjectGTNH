package moze_intel.projecte.integration.ae2;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.ILocatable;
import appeng.api.features.INetworkEncodable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.tile.misc.TileSecurity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.ObjHandler;

public final class ItemPortableTerminal extends Item implements INetworkEncodable {
    private static final String KEY_SECURITY = "peSecurityKey";
    private static final String KEY_DIM = "peSecurityDim", KEY_X = "peSecurityX", KEY_Y = "peSecurityY", KEY_Z = "peSecurityZ";

    public ItemPortableTerminal() {
        setUnlocalizedName("pe_ae_portable_terminal");
        setTextureName("projecte:ae/portable_terminal");
        setMaxStackSize(1);
        setCreativeTab(ObjHandler.tab);
    }

    @Override public String getEncryptionKey(ItemStack stack) {
        return stack != null && stack.hasTagCompound() ? stack.getTagCompound().getString(KEY_SECURITY) : "";
    }

    @Override public void setEncryptionKey(ItemStack stack, String key, String name) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound tag = stack.getTagCompound();
        tag.setString(KEY_SECURITY, key);
        tag.setString("peNetworkName", name);
        // A new key invalidates the stored position; bind() writes it back for the block path.
        tag.removeTag(KEY_DIM); tag.removeTag(KEY_X); tag.removeTag(KEY_Y); tag.removeTag(KEY_Z);
    }

    /** Remembers both the key and the security terminal position, so a missing locatable entry cannot break the link. */
    public void bind(ItemStack stack, TileSecurity security, String name) {
        if (security.getWorldObj() == null) return;
        setEncryptionKey(stack, Long.toString(security.getSecurityKey()), name);
        NBTTagCompound tag = stack.getTagCompound();
        tag.setInteger(KEY_DIM, security.getWorldObj().provider.dimensionId);
        tag.setInteger(KEY_X, security.xCoord);
        tag.setInteger(KEY_Y, security.yCoord);
        tag.setInteger(KEY_Z, security.zCoord);
    }

    /** Resolves the bound security terminal: stored coordinates first, locatable serial as the AE2-compatible fallback. */
    public TileSecurity security(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return null;
        NBTTagCompound tag = stack.getTagCompound();
        long key = parseKey(tag.getString(KEY_SECURITY));
        if (tag.hasKey(KEY_DIM)) {
            World world = DimensionManager.getWorld(tag.getInteger(KEY_DIM));
            int x = tag.getInteger(KEY_X), y = tag.getInteger(KEY_Y), z = tag.getInteger(KEY_Z);
            if (world != null && world.blockExists(x, y, z)) {
                net.minecraft.tileentity.TileEntity tile = world.getTileEntity(x, y, z);
                if (tile instanceof TileSecurity) {
                    TileSecurity security = (TileSecurity) tile;
                    if (key == 0 || security.getSecurityKey() == key) return security;
                }
            }
        }
        if (key != 0) {
            ILocatable located = AEApi.instance().registries().locatable().getLocatableBy(key);
            if (located instanceof TileSecurity) {
                TileSecurity security = (TileSecurity) located;
                // Self-heal items bound through AE2's own security terminal GUI, which only stores the key.
                if (security.getWorldObj() != null) {
                    tag.setInteger(KEY_DIM, security.getWorldObj().provider.dimensionId);
                    tag.setInteger(KEY_X, security.xCoord);
                    tag.setInteger(KEY_Y, security.yCoord);
                    tag.setInteger(KEY_Z, security.zCoord);
                }
                return security;
            }
        }
        return null;
    }

    private static long parseKey(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public IGridNode node(ItemStack stack) {
        TileSecurity security = security(stack);
        return security == null ? null : security.getActionableNode();
    }

    @Override public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
            int side, float hx, float hy, float hz) {
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof TileSecurity)) return false;
        if (!world.isRemote) {
            TileSecurity security = (TileSecurity) tile;
            IGridNode node = security.getActionableNode();
            ISecurityGrid grid = node == null || node.getGrid() == null ? null
                    : (ISecurityGrid) node.getGrid().getCache(ISecurityGrid.class);
            if (!security.isInvalid() && grid != null && grid.hasPermission(player, SecurityPermissions.BUILD)) {
                bind(stack, security, player.getCommandSenderName());
                player.addChatMessage(new ChatComponentTranslation("pe.ae.bound"));
            } else player.addChatMessage(new ChatComponentTranslation("pe.ae.remote.denied"));
        }
        return true;
    }

    @Override public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (!world.isRemote) {
            TileSecurity security = security(stack);
            if (security == null) player.addChatMessage(new ChatComponentTranslation("pe.ae.unbound"));
            else {
                IGridNode node = security.getActionableNode();
                if (node == null || !node.isActive()) player.addChatMessage(new ChatComponentTranslation("pe.ae.offline"));
                else player.openGui(PECore.instance, AEGuiHandler.PORTABLE, world,
                        player.inventory.currentItem, 0, 0);
            }
        }
        return stack;
    }
}
