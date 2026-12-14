package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.core.sync.GuiBridge;
import appeng.helpers.ICustomCollision;
import appeng.items.tools.quartz.ToolQuartzCuttingKnife;
import appeng.util.LookDirection;
import appeng.util.Platform;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.ObjHandler;

/** Each tier has its own registry ID; metadata remains available to AE tile state. */
public final class AEBlock extends Block {
    public final AETier tier;
    public final String kind;
    /** Thin-cable render id; stays -1 on the server and until AEClientSetup registers it on the client. */
    public static int cableRenderId = -1;
    @SideOnly(Side.CLIENT) private IIcon iconTop;
    @SideOnly(Side.CLIENT) private IIcon iconSide;
    @SideOnly(Side.CLIENT) private IIcon iconBottom;

    public AEBlock(AETier tier, String kind) {
        super(Material.iron);
        this.tier = tier;
        this.kind = kind;
        setBlockName("pe_ae_" + tier.id + "_" + kind);
        setBlockTextureName("projecte:" + (tier == AETier.DARK ? "dm" : tier == AETier.RED ? "rm" : "condenser_mk2"));
        setHardness(4);
        setResistance(20);
        setCreativeTab(ObjHandler.tab);
        if (kind.equals("cable")) {
            setBlockBounds(6F / 16F, 6F / 16F, 6F / 16F, 10F / 16F, 10F / 16F, 10F / 16F);
            // Block's constructor already ran isOpaqueCube() while "kind" was still null, so it stored the opaque
            // 255 (minecraft-src Block.java:457 reads the field through getLightOpacity at 202). A thin cable must not
            // block light: clear it here, once the kind is known, and leave every other kind alone.
            setLightOpacity(0);
        }
    }

    @SideOnly(Side.CLIENT)
    @Override public void registerBlockIcons(IIconRegister register) {
        String base = kind.equals("terminal") ? "terminal_gem" : kind + "_" + tier.id;
        if (kind.equals("cable")) {
            iconTop = iconSide = iconBottom = register.registerIcon("projecte:ae/" + base);
        } else {
            iconTop = register.registerIcon("projecte:ae/" + base + "_top");
            iconSide = register.registerIcon("projecte:ae/" + base + "_side");
            iconBottom = register.registerIcon("projecte:ae/" + base + "_bottom");
        }
        blockIcon = iconSide;
    }

    /**
     * Interface facing metadata (kind "interface" only): 0 = legacy/unrotated block, 1..6 = ForgeDirection ordinal + 1
     * of the face the interface points at. Everything else keeps the plain top/side/bottom mapping.
     */
    @SideOnly(Side.CLIENT)
    @Override public IIcon getIcon(int side, int meta) {
        if ("interface".equals(kind) && meta >= 1 && meta <= 6) {
            // Front = the face the interface points at; it uses the "top" artwork like AE2's own interface front.
            return side == meta - 1 ? iconTop : iconSide;
        }
        if (side == 1) return iconTop;
        if (side == 0) return iconBottom;
        return iconSide;
    }

    /** Called by Block's own constructor before "kind" is assigned, so it must tolerate null. */
    @Override public boolean isOpaqueCube() { return !"cable".equals(kind); }

    @Override public boolean renderAsNormalBlock() { return !"cable".equals(kind); }

    @Override public int getRenderType() {
        return "cable".equals(kind) && cableRenderId >= 0 ? cableRenderId : super.getRenderType();
    }

    @Override public boolean hasTileEntity(int meta) { return true; }

    @Override public TileEntity createTileEntity(World world, int meta) {
        if (kind.equals("access")) return new TileRemoteAccess();
        if (kind.equals("controller")) return new TileOverlimitController();
        if (kind.equals("cable")) return new TileSuperconductor();
        if (kind.equals("splitter")) return new TileSplitter();
        if (kind.equals("assembler")) return new TileParallelAssembler();
        if (kind.equals("drive")) return new TilePagedDrive();
        if (kind.equals("energy")) return new TileGeneratingCell();
        if (kind.equals("interface")) {
            return AEIntegration.fluids() ? FluidBridge.createInterface() : new TilePagedInterface();
        }
        return new TileSuperTerminal();
    }

    // ------------------------------------------------------------------ collision / ray trace (cable)

    /** The hosted parts of a cable, i.e. the custom collision handler of its tile; null for every other kind. */
    private static ICustomCollision partCollision(World world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        return tile instanceof ICustomCollision ? (ICustomCollision) tile : null;
    }

    /**
     * Core plus arms (block relative, from {@link AECableBoxes}) followed by every hosted part box, which the host
     * itself reports through {@link ICustomCollision} exactly like AE2's own cable bus does
     * (695 tile/networking/TileCableBus.java:235-237 -> 695 parts/CableBusContainer.java:585-613). No extra per side
     * transform is needed: BusCollisionHelper already emits 0..1 world-axis boxes (695 parts/BusCollisionHelper.java:
     * 95-134), which is why AEBaseBlock can use them as plain block bounds (695 block/AEBaseBlock.java:287-333).
     */
    private static List<AxisAlignedBB> traceBoxes(World world, int x, int y, int z, Entity entity, boolean visual) {
        List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>(AECableBoxes.boxes(world, x, y, z));
        ICustomCollision parts = partCollision(world, x, y, z);
        if (parts != null) {
            for (AxisAlignedBB box : parts.getSelectedBoundingBoxesFromPool(world, x, y, z, entity, visual)) {
                boxes.add(box);
            }
        }
        return boxes;
    }

    /**
     * Core, arms and hosted parts. Not overriding setBlockBoundsBasedOnState() is deliberate: that would fold the
     * whole cable into one box, which is what makes the connection segment walkable only as a solid cube.
     * The parts are appended the same way AEBaseBlock does it (695 block/AEBaseBlock.java:188-209): the handler
     * returns block relative boxes, they are shifted by x/y/z here and then tested against the mask.
     */
    @Override public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB mask,
            List<AxisAlignedBB> list, Entity collider) {
        if (!"cable".equals(kind)) {
            super.addCollisionBoxesToList(world, x, y, z, mask, list, collider);
            return;
        }
        AECableBoxes.addBoxes(world, x, y, z, mask, list);
        ICustomCollision parts = partCollision(world, x, y, z);
        if (parts == null) return;
        List<AxisAlignedBB> relative = new ArrayList<AxisAlignedBB>(6);
        parts.addCollidingBlockToList(world, x, y, z, mask, relative, collider);
        for (AxisAlignedBB box : relative) {
            AxisAlignedBB moved = AxisAlignedBB.getBoundingBox(box.minX + x, box.minY + y, box.minZ + z,
                    box.maxX + x, box.maxY + y, box.maxZ + z);
            if (mask == null || mask.intersectsWith(moved)) list.add(moved);
        }
    }

    /**
     * Block.collisionRayTrace only knows this.minX..maxZ, so every box is traced on its own by moving the bounds into
     * place, letting super do the work and keeping the nearest hit (same loop as 695 block/AEBaseBlock.java:287-333).
     * Part placement and wrench removal both go through this method, so a cable arm must be targetable -- and so must
     * a hosted part: without its box here the 3..13/16 x 14..16/16 panel of PEPartBase.getBoxes (PEPartBase.java:21,29)
     * would sit outside every traced box, and World.rayTraceBlocks only ever asks block.collisionRayTrace
     * (minecraft-src World.java:1191). Runs on both sides: PartPlacement calls it on the server too
     * (695 parts/PartPlacement.java:196).
     */
    @Override public MovingObjectPosition collisionRayTrace(World world, int x, int y, int z, Vec3 start, Vec3 end) {
        if (!"cable".equals(kind)) return super.collisionRayTrace(world, x, y, z, start, end);
        double minX = this.minX, minY = this.minY, minZ = this.minZ;
        double maxX = this.maxX, maxY = this.maxY, maxZ = this.maxZ;
        MovingObjectPosition best = null;
        try {
            for (AxisAlignedBB box : traceBoxes(world, x, y, z, null, true)) {
                setBlockBounds((float) box.minX, (float) box.minY, (float) box.minZ,
                        (float) box.maxX, (float) box.maxY, (float) box.maxZ);
                MovingObjectPosition hit = super.collisionRayTrace(world, x, y, z, start, end);
                if (hit != null && (best == null
                        || hit.hitVec.squareDistanceTo(start) < best.hitVec.squareDistanceTo(start))) {
                    best = hit;
                }
            }
        } finally {
            setBlockBounds((float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
        }
        return best;
    }

    /**
     * Selection outline. Client only, and it picks the single box under the crosshair -- core, arm or hosted part --
     * the way AEBaseBlock does it (695 block/AEBaseBlock.java:213-279): the player's own ray is traced against every
     * box and the nearest hit wins, so a part gets its own thin outline instead of the whole cable's hull.
     */
    @SideOnly(Side.CLIENT)
    @Override public AxisAlignedBB getSelectedBoundingBoxFromPool(World world, int x, int y, int z) {
        if (!"cable".equals(kind)) return super.getSelectedBoundingBoxFromPool(world, x, y, z);
        double minX = this.minX, minY = this.minY, minZ = this.minZ;
        double maxX = this.maxX, maxY = this.maxY, maxZ = this.maxZ;
        AxisAlignedBB best = null;
        double bestDist = 0;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        try {
            if (player != null) {
                LookDirection ray = Platform.getPlayerRay(player, Platform.getEyeOffset(player));
                for (AxisAlignedBB box : traceBoxes(world, x, y, z, player, true)) {
                    setBlockBounds((float) box.minX, (float) box.minY, (float) box.minZ,
                            (float) box.maxX, (float) box.maxY, (float) box.maxZ);
                    MovingObjectPosition hit = super.collisionRayTrace(world, x, y, z, ray.getA(), ray.getB());
                    if (hit != null) {
                        double dist = ray.getA().squareDistanceTo(hit.hitVec);
                        if (best == null || dist < bestDist) {
                            bestDist = dist;
                            best = box;
                        }
                    }
                }
            }
        } finally {
            setBlockBounds((float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
        }
        if (best != null) {
            return AxisAlignedBB.getBoundingBox(x + best.minX, y + best.minY, z + best.minZ,
                    x + best.maxX, y + best.maxY, z + best.maxZ);
        }
        // Nothing under the crosshair (or no player): fall back to the hull of core, arms and parts.
        double hullMinX = AECableBoxes.MIN, hullMinY = AECableBoxes.MIN, hullMinZ = AECableBoxes.MIN;
        double hullMaxX = AECableBoxes.MAX, hullMaxY = AECableBoxes.MAX, hullMaxZ = AECableBoxes.MAX;
        for (AxisAlignedBB box : traceBoxes(world, x, y, z, null, false)) {
            hullMinX = Math.min(hullMinX, box.minX);
            hullMinY = Math.min(hullMinY, box.minY);
            hullMinZ = Math.min(hullMinZ, box.minZ);
            hullMaxX = Math.max(hullMaxX, box.maxX);
            hullMaxY = Math.max(hullMaxY, box.maxY);
            hullMaxZ = Math.max(hullMaxZ, box.maxZ);
        }
        return AxisAlignedBB.getBoundingBox(x + hullMinX, y + hullMinY, z + hullMinZ,
                x + hullMaxX, y + hullMaxY, z + hullMaxZ);
    }

    // ------------------------------------------------------------------ placement / interaction

    @Override public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, x, y, z, placer, stack);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!world.isRemote && placer instanceof EntityPlayer && tile instanceof appeng.me.helpers.IGridProxyable)
            ((appeng.me.helpers.IGridProxyable) tile).getProxy().setOwner((EntityPlayer) placer);
        if (!world.isRemote && "interface".equals(kind) && placer != null) {
            setInterfaceFacing(world, x, y, z, BlockPistonBase.determineOrientation(world, x, y, z, placer));
        }
    }

    @Override public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player,
            int side, float hitX, float hitY, float hitZ) {
        TileEntity tile = world.getTileEntity(x, y, z);
        // Naming, the way AE2 itself does it, and before any GUI of ours can swallow the click: 695
        // block/AEBaseTileBlock.java:294-300 hands a quartz knife to GuiBridge.GUI_RENAMER for every AEBaseTile that
        // is not a cable bus, and Platform.openGUI (:328-332) is server only, so the client branch below returns false
        // and its own item use stays a no-op. A part host is excluded for the same reason BlockCableBus is: there the
        // knife belongs to the part on the clicked face, which AEBasePart.useRenamer (695 parts/AEBasePart.java:418-427)
        // opens while the click is forwarded to the bus.
        if (!world.isRemote && tile instanceof appeng.tile.AEBaseTile && !(tile instanceof appeng.api.parts.IPartHost)) {
            ItemStack held = player.getHeldItem();
            if (held != null && held.getItem() instanceof ToolQuartzCuttingKnife) {
                if (ForgeEventFactory.onItemUseStart(player, held, 1) <= 0) return false;
                Platform.openGUI(player, tile, ForgeDirection.getOrientation(side), GuiBridge.GUI_RENAMER);
                return true;
            }
        }
        if (player.isSneaking()) {
            // Wrench turn has to be handled before any GUI opens.
            if ("interface".equals(kind) && turnInterface(world, x, y, z, player)) return true;
            // AE2 forwards sneak clicks to the bus as well, with no sneaking check of its own (695
            // block/networking/BlockCableBus.java:386-390 -> CableBusContainer.activate). The parts need that: the
            // sneaking branch of AEBasePart.onActivate (695 parts/AEBasePart.java:388) is the save-to-memory-card path,
            // and returning false here additionally lets the held item run PartPlacement, which is what reaches
            // onShiftActivate (695 parts/PartPlacement.java:194-209). Every other kind keeps returning false.
            if (tile instanceof TileSuperconductor)
                return activateBus((TileSuperconductor) tile, player, hitX, hitY, hitZ);
            return false;
        }
        if (tile instanceof TileSuperconductor) {
            // A hosted part (terminal, interface bus...) must see the click; false keeps normal item use working.
            return activateBus((TileSuperconductor) tile, player, hitX, hitY, hitZ);
        }
        if (tile instanceof TilePagedDrive || tile instanceof appeng.tile.misc.TileInterface
                || tile instanceof TileSuperTerminal) {
            if (!world.isRemote) player.openGui(PECore.instance, AEGuiHandler.BLOCK, world, x, y, z);
            return true;
        }
        if (tile instanceof TileParallelAssembler) {
            // Its own id, not BLOCK: the message carries no tile, so AEGuiHandler.server has to know which container to
            // build before it looks at the block. Sneaking stays untouched above, which keeps AE2's card install path
            // (695 items/materials/ItemMultiMaterial.java:290-313) reachable.
            if (!world.isRemote) player.openGui(PECore.instance, AEGuiHandler.BLOCK_ASSEMBLER, world, x, y, z);
            return true;
        }
        return false;
    }

    /** Metadata + tile orientation for the block form of the ME interface; other kinds are untouched. */
    private void setInterfaceFacing(World world, int x, int y, int z, int facing) {
        int meta = facing + 1;
        world.setBlockMetadataWithNotify(x, y, z, meta, 3);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof appeng.tile.misc.TileInterface)) return;
        ForgeDirection front = ForgeDirection.getOrientation(facing);
        // Same forward/up convention TileInterface.setSide() uses, so pointAt ends up on the front face.
        ((appeng.tile.misc.TileInterface) tile).setOrientation(
                front.offsetY != 0 ? ForgeDirection.SOUTH : ForgeDirection.UP, front.getOpposite());
    }

    /** Click forwarding to the hosted cable bus; the hit vector is block relative on both sides. */
    private static boolean activateBus(TileSuperconductor cable, EntityPlayer player, float hitX, float hitY, float hitZ) {
        return cable.getCableBus().activate(player, Vec3.createVectorHelper(hitX, hitY, hitZ));
    }

    private boolean turnInterface(World world, int x, int y, int z, EntityPlayer player) {
        if (!Platform.isWrench(player, player.getCurrentEquippedItem(), x, y, z)) return false;
        int meta = world.getBlockMetadata(x, y, z);
        int next = meta >= 1 && meta < 6 ? meta + 1 : 1;
        if (!world.isRemote) setInterfaceFacing(world, x, y, z, next - 1);
        return true;
    }

    @Override public void onNeighborBlockChange(World world, int x, int y, int z, Block neighbor) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!world.isRemote && tile instanceof appeng.tile.networking.TileController)
            ((appeng.tile.networking.TileController) tile).onNeighborChange(false);
        if (tile instanceof TileSplitter && !world.isRemote) ((TileSplitter) tile).updateMultiBlock();
        if (tile instanceof TileSuperconductor) {
            ((TileSuperconductor) tile).getCableBus().onNeighborChanged();
            // The client model is rebuilt from link state; without this the arms only change on block updates.
            world.markBlockRangeForRenderUpdate(x, y, z, x, y, z);
        }
    }

    @Override public void breakBlock(World world, int x, int y, int z, Block old, int meta) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!world.isRemote && tile instanceof TileSplitter) ((TileSplitter) tile).breakCluster();
        if (!world.isRemote && tile instanceof TileSuperconductor)
            ((TileSuperconductor) tile).getCableBus().removeFromWorld();
        if (!world.isRemote && tile instanceof appeng.tile.AEBaseTile) {
            java.util.List<ItemStack> drops = new java.util.ArrayList<>();
            ((appeng.tile.AEBaseTile) tile).getDrops(world, x, y, z, drops);
            // Hosted parts are stored inside the cable bus, so they have to be dropped explicitly.
            if (tile instanceof TileSuperconductor)
                ((TileSuperconductor) tile).getCableBus().getDrops(drops);
            for (ItemStack stack : drops) {
                if (stack != null) world.spawnEntityInWorld(new net.minecraft.entity.item.EntityItem(
                        world, x + .5, y + .5, z + .5, stack.copy()));
            }
        }
        super.breakBlock(world, x, y, z, old, meta);
    }

    public static AETier tier(TileEntity tile) {
        // Same answer as "no block found below": a caller that only holds a tile reference (a GUI being built, an item
        // stack being resolved) may legitimately have none, and DARK is what this method already returns for a tile
        // that has no world yet.
        if (tile == null) return AETier.DARK;
        if (tile.getWorldObj() != null) {
            Block block = tile.getWorldObj().getBlock(tile.xCoord, tile.yCoord, tile.zCoord);
            if (block instanceof AEBlock) return ((AEBlock) block).tier;
        }
        return AETier.DARK;
    }

    public static ItemStack stack(TileEntity tile, String kind) {
        AEBlock[] levels = AEContent.blocks.get(kind);
        if (levels == null) return null;
        AEBlock block = levels[tier(tile).ordinal()];
        if (block == null) block = levels[2];
        if (block == null) return null;
        int meta = 0;
        // Keep the interface facing across break/place; the other kinds never use metadata.
        if ("interface".equals(kind) && tile.getWorldObj() != null) {
            Block placed = tile.getWorldObj().getBlock(tile.xCoord, tile.yCoord, tile.zCoord);
            if (placed == block) meta = tile.getWorldObj().getBlockMetadata(tile.xCoord, tile.yCoord, tile.zCoord);
        }
        return new ItemStack(block, 1, meta);
    }
}
