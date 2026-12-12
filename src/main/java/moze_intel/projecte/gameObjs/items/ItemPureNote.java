package moze_intel.projecte.gameObjs.items;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.integration.gt.PeHeavenlyResearchTable;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/**
 * <b>The pure note</b> - what role 56's heavenly research table hands back for one Thaumcraft research note and six
 * primordial aspects of ten apiece. It carries that note's research key in its own NBT ({@code pePureKey}) and it finishes
 * that research when it is used.
 *
 * <p><b>The click is server side only</b> ({@code world.isRemote} returns the stack untouched): the knowledge, the warp and
 * the consumption are all the server's, and a client that ran them would write numbers that never reach the server. The use
 * itself lives in {@link PeHeavenlyResearchTable#pe$use}, which is where the whole order is written down.</p>
 *
 * <p><b>The icon reuses this mod's own {@code tome} texture</b>: 1.7.10 paints a missing icon as the purple-and-black
 * checkerboard, so a new texture file is the one thing this item must not need.</p>
 */
public class ItemPureNote extends ItemPE {

    public ItemPureNote() {
        this.setUnlocalizedName("pure_note");
        this.setMaxStackSize(16);
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world == null || world.isRemote) return stack;
        // 笔记没有研究 key 时 pe$use 直接答 false:这一下既不加扭曲也不消耗,物品原样留在手里。
        if (!PeHeavenlyResearchTable.pe$use(stack, player)) return stack;
        // <b>Never return null here.</b> pe$use has already spent the last note (stackSize 0), and 1.7.10's
        // ItemInWorldManager.tryUseItem dereferences the returned stack on this code path - handing it null is a
        // server-side NPE ("Cannot assign field stackSize because itemstack1 is null") that kills the connection.
        // A zero-sized stack is the safe shape: InventoryPlayer drops it on its own next update.
        return stack;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        this.itemIcon = register.registerIcon(this.getTexture("tome"));
    }
}
