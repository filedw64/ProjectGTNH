package moze_intel.projecte.integration.ae2;

import java.util.List;

import appeng.api.AEApi;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

/** Yuheng ME interface in part form; damage selects the AETier (0 dark / 1 red / 2 gem). */
public class ItemPEPartInterface extends Item implements IPartItem {

    /** Set by the constructor that AEContent registers, so parts can build their own representation. */
    public static ItemPEPartInterface instance;

    private final IIcon[] icons = new IIcon[3];

    public ItemPEPartInterface() {
        setUnlocalizedName("pe_ae_part_interface");
        setHasSubtypes(true);
        setCreativeTab(ObjHandler.tab);
        AEApi.instance().partHelper().setItemBusRenderer(this);
        instance = this;
    }

    public static ItemStack stackFor(AETier tier) {
        return instance == null ? null : new ItemStack(instance, 1, tier.ordinal());
    }

    public static AETier tierOf(ItemStack is) {
        int damage = is == null ? 0 : is.getItemDamage();
        AETier[] tiers = AETier.values();
        return tiers[Math.max(0, Math.min(tiers.length - 1, damage))];
    }

    @Override
    public IPart createPartFromItemStack(ItemStack is) {
        return new PEPartPagedInterface(is);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getSpriteNumber() {
        return 0;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        for (AETier tier : AETier.values()) icons[tier.ordinal()] = register.registerIcon("projecte:ae/part_interface_" + tier.id);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamage(int damage) {
        AETier[] tiers = AETier.values();
        return icons[tiers[Math.max(0, Math.min(tiers.length - 1, damage))].ordinal()];
    }

    @Override
    public String getUnlocalizedName(ItemStack is) {
        return "item.pe_ae_part_interface_" + tierOf(is).id;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List list) {
        for (AETier tier : AETier.values()) list.add(new ItemStack(this, 1, tier.ordinal()));
    }

    @Override
    public boolean onItemUse(ItemStack is, EntityPlayer player, World world, int x, int y, int z, int side,
            float hitX, float hitY, float hitZ) {
        return AEApi.instance().partHelper().placeBus(is, x, y, z, side, player, world);
    }
}
