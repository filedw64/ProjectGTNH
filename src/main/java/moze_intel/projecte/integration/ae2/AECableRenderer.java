package moze_intel.projecte.integration.ae2;

import appeng.client.render.CableRenderHelper;
import appeng.parts.CableBusContainer;
import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import org.lwjgl.opengl.GL11;

/**
 * Thin model for "cable": one 6..10 core plus an arm towards every linked neighbour, taken from {@link AECableBoxes}
 * so the visible model is by construction identical to the collision boxes the block reports. Hosted AE2 parts are
 * drawn afterwards through AE2's own static part renderer (the path BlockCableBus uses), which keeps their models,
 * facades and cable render mode behaviour intact without switching the tile to a TESR one.
 */
@SideOnly(Side.CLIENT)
public final class AECableRenderer implements ISimpleBlockRenderingHandler {
    @Override public int getRenderId() { return AEBlock.cableRenderId; }

    @Override public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
            RenderBlocks renderer) {
        if (!(block instanceof AEBlock) || !((AEBlock) block).kind.equals("cable")) return false;
        final double[] saved = bounds(renderer);
        try {
            AECableBoxes.emit(world, x, y, z, new AECableBoxes.Sink() {
                @Override public void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
                    renderer.setRenderBounds(minX, minY, minZ, maxX, maxY, maxZ);
                    renderer.renderStandardBlock(block, x, y, z);
                }
            });
        } finally {
            renderer.setRenderBounds(saved[0], saved[1], saved[2], saved[3], saved[4], saved[5]);
        }
        renderParts(world, x, y, z);
        return true;
    }

    /**
     * Draws the parts of the hosted cable bus. CableRenderHelper picks the part render helper, orients each part by its
     * side and also paints facades, i.e. it is the same entry point BlockCableBus.renderWorldBlock uses. It appends to
     * the chunk tessellation batch that is already active, so it must stay inside renderWorldBlock.
     */
    private static void renderParts(IBlockAccess world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof TileSuperconductor)) return;
        CableBusContainer bus = ((TileSuperconductor) tile).getCableBus();
        if (bus == null || bus.isEmpty()) return;
        CableRenderHelper.getInstance().renderStatic(bus, bus.getFacadeContainer());
    }

    /**
     * Never reached by the item renderer while shouldRender3DInInventory is false (ItemRenderer:89 /
     * RenderBlocks.renderItemIn3d fall back to the flat cable sprite), kept as a safe thin-cube fallback.
     * It must not call RenderBlocks.renderBlockAsItem: that would re-enter this method (RenderBlocks:8361).
     */
    @Override public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        double[] saved = bounds(renderer);
        GL11.glPushMatrix();
        GL11.glTranslatef(-0.5F, -0.5F, -0.5F);
        try {
            renderer.setRenderBounds(AECableBoxes.MIN, AECableBoxes.MIN, AECableBoxes.MIN,
                    AECableBoxes.MAX, AECableBoxes.MAX, AECableBoxes.MAX);
            face(renderer, block, metadata, 0);
            face(renderer, block, metadata, 1);
            face(renderer, block, metadata, 2);
            face(renderer, block, metadata, 3);
            face(renderer, block, metadata, 4);
            face(renderer, block, metadata, 5);
        } finally {
            GL11.glPopMatrix();
            renderer.setRenderBounds(saved[0], saved[1], saved[2], saved[3], saved[4], saved[5]);
        }
    }

    @Override public boolean shouldRender3DInInventory(int modelId) { return false; }

    private static void face(RenderBlocks renderer, Block block, int meta, int side) {
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        switch (side) {
            case 0: tessellator.setNormal(0.0F, -1.0F, 0.0F); break;
            case 1: tessellator.setNormal(0.0F, 1.0F, 0.0F); break;
            case 2: tessellator.setNormal(0.0F, 0.0F, -1.0F); break;
            case 3: tessellator.setNormal(0.0F, 0.0F, 1.0F); break;
            case 4: tessellator.setNormal(-1.0F, 0.0F, 0.0F); break;
            default: tessellator.setNormal(1.0F, 0.0F, 0.0F); break;
        }
        switch (side) {
            case 0: renderer.renderFaceYNeg(block, 0.0D, 0.0D, 0.0D, block.getIcon(0, meta)); break;
            case 1: renderer.renderFaceYPos(block, 0.0D, 0.0D, 0.0D, block.getIcon(1, meta)); break;
            case 2: renderer.renderFaceZNeg(block, 0.0D, 0.0D, 0.0D, block.getIcon(2, meta)); break;
            case 3: renderer.renderFaceZPos(block, 0.0D, 0.0D, 0.0D, block.getIcon(3, meta)); break;
            case 4: renderer.renderFaceXNeg(block, 0.0D, 0.0D, 0.0D, block.getIcon(4, meta)); break;
            default: renderer.renderFaceXPos(block, 0.0D, 0.0D, 0.0D, block.getIcon(5, meta)); break;
        }
        tessellator.draw();
    }

    private static double[] bounds(RenderBlocks renderer) {
        return new double[] {renderer.renderMinX, renderer.renderMinY, renderer.renderMinZ,
                renderer.renderMaxX, renderer.renderMaxY, renderer.renderMaxZ};
    }
}
