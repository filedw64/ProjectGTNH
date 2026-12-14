package moze_intel.projecte.integration.ae2;

import appeng.api.parts.IPartCollisionHelper;
import appeng.api.parts.IPartRenderHelper;
import appeng.parts.AEBasePart;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.Vec3;

/**
 * Flat plate part: 2px thick against the attached face, 1px inset from AE2's usual 2..14 footprint.
 * Boxes are in local space (z grows towards the part's outward face); AE2's BusCollisionHelper and
 * IPartRenderHelper rotate them per side.
 */
public class PEPartBase extends AEBasePart {

    protected static final float MIN = 3, MAX = 13, BACK = 14, FRONT = 16;

    public PEPartBase(ItemStack is) {
        super(is);
    }

    @Override
    public void getBoxes(IPartCollisionHelper bch) {
        bch.addBox(MIN, MIN, BACK, MAX, MAX, FRONT);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderInventory(IPartRenderHelper rh, RenderBlocks renderer) {
        rh.setTexture(icon());
        rh.setBounds(MIN, MIN, BACK, MAX, MAX, FRONT);
        rh.renderInventoryBox(renderer);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderStatic(int x, int y, int z, IPartRenderHelper rh, RenderBlocks renderer) {
        rh.setTexture(icon());
        rh.setBounds(MIN, MIN, BACK, MAX, MAX, FRONT);
        rh.renderBlock(x, y, z, renderer);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getBreakingTexture() {
        return icon();
    }

    @SideOnly(Side.CLIENT)
    protected IIcon icon() {
        ItemStack is = getItemStack();
        return is == null ? null : is.getIconIndex();
    }

    @Override
    public boolean onPartActivate(EntityPlayer player, Vec3 pos) {
        return false;
    }
}
