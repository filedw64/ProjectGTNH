package moze_intel.projecte.integration.ae2;

import appeng.api.AEApi;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/** Tianquan terminal in part form; the plate hosts a 500x410 terminal GUI with its own persisted inventory. */
public class ItemPEPartTerminal extends Item implements IPartItem {

    public ItemPEPartTerminal() {
        setUnlocalizedName("pe_ae_part_terminal");
        setTextureName("projecte:ae/part_terminal_gem");
        setCreativeTab(ObjHandler.tab);
        // AE2 renders part items with a 3D block model in the inventory (IPartHelper javadoc).
        AEApi.instance().partHelper().setItemBusRenderer(this);
    }

    @Override
    public IPart createPartFromItemStack(ItemStack is) {
        return new PEPartSuperTerminal(is);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getSpriteNumber() {
        // 0 keeps the icon on the blocks atlas, which is what the part renderer expects.
        return 0;
    }

    @Override
    public boolean onItemUse(ItemStack is, EntityPlayer player, World world, int x, int y, int z, int side,
            float hitX, float hitY, float hitZ) {
        return AEApi.instance().partHelper().placeBus(is, x, y, z, side, player, world);
    }
}
