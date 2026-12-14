package moze_intel.projecte.integration.ae2;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

@SideOnly(Side.CLIENT)
public final class PagedGui extends GuiContainer {
    /** Panel of the retained page layout; the flat drive paints its own, so its size can follow the slot count. */
    private static final ResourceLocation BACKGROUND = new ResourceLocation("projecte", "textures/gui/ae_paged.png");
    /** drawRect takes 0xAARRGGBB: vanilla's panel grey, its two bevels, and the frame and well of a vanilla slot. */
    private static final int PANEL = 0xFFC6C6C6, BEVEL_LIGHT = 0xFFFFFFFF, BEVEL_DARK = 0xFF555555,
            SLOT_FRAME = 0xFF373737, SLOT_WELL = 0xFF8B8B8B;
    private final PagedContainer container;
    public PagedGui(PagedContainer container) {
        super(container);
        this.container = container;
        xSize = container.guiWidth;
        ySize = container.guiHeight;
    }
    @Override public void initGui() {
        super.initGui();
        // The flat drive has no pages, so it gets no page buttons at all: nothing to press and no counter to draw.
        if (container.flat) return;
        buttonList.add(new GuiButton(0, guiLeft + 8, guiTop + 4, 20, 18, "<"));
        buttonList.add(new GuiButton(1, guiLeft + 148, guiTop + 4, 20, 18, ">"));
    }
    @Override protected void actionPerformed(GuiButton button) {
        // Only reachable from the retained page layout; the flat drive never builds these two buttons.
        if (container.flat) return;
        AENetwork.channel.sendToServer(new AENetwork.Action(container.windowId, 1, button.id == 0 ? -1 : 1, 0, ""));
    }
    @Override protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        if (container.flat) drawFlatPanel(); else drawPagePanel();
        GL11.glColor4f(1F, 1F, 1F, 1F);
        for (Object object : container.inventorySlots) {
            Slot slot = (Slot) object;
            int x = guiLeft + slot.xDisplayPosition, y = guiTop + slot.yDisplayPosition;
            if (container.flat) {
                // No texture to carry the slot: the frame and well are drawn the way vanilla paints a slot.
                drawRect(x - 1, y - 1, x + 17, y + 17, SLOT_FRAME);
                drawRect(x, y, x + 16, y + 16, SLOT_WELL);
            } else {
                drawRect(x - 1, y - 1, x + 17, y + 17, 0xff11141d);
            }
        }
    }
    /**
     * The page layout still blits its fixed 176x198 sheet; the flat drive needs a panel as tall as its grid, which no
     * existing texture covers, so it is drawn from rectangles instead of a new image.
     */
    private void drawPagePanel() {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        mc.getTextureManager().bindTexture(BACKGROUND);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0F, 198F / 256F); GL11.glVertex2f(guiLeft, guiTop + ySize);
        GL11.glTexCoord2f(176F / 256F, 198F / 256F); GL11.glVertex2f(guiLeft + xSize, guiTop + ySize);
        GL11.glTexCoord2f(176F / 256F, 0F); GL11.glVertex2f(guiLeft + xSize, guiTop);
        GL11.glTexCoord2f(0F, 0F); GL11.glVertex2f(guiLeft, guiTop);
        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1F, 1F, 1F, 1F);
    }
    /** Vanilla panel with the same two bevels, sized to whatever the container asked for. */
    private void drawFlatPanel() {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, PANEL);
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + 2, BEVEL_LIGHT);
        drawRect(guiLeft, guiTop, guiLeft + 2, guiTop + ySize, BEVEL_LIGHT);
        drawRect(guiLeft, guiTop + ySize - 2, guiLeft + xSize, guiTop + ySize, BEVEL_DARK);
        drawRect(guiLeft + xSize - 2, guiTop, guiLeft + xSize, guiTop + ySize, BEVEL_DARK);
    }
    @Override protected void drawGuiContainerForegroundLayer(int mx, int my) {
        if (container.flat) {
            fontRendererObj.drawString(title(), 8, 8, 0x404040);
            return;
        }
        fontRendererObj.drawString((container.page + 1) + " / " + container.pages, 65, 8, 0xffffff);
    }
    /** The tier's own block name (dark / red / tianji ME drive), already localised, so this needs no lang key. */
    private String title() {
        TileEntity tile = container.tile;
        if (tile == null) return "";
        ItemStack stack = new ItemStack(tile.getBlockType(), 1, tile.getBlockMetadata());
        return stack.getItem() == null ? "" : stack.getDisplayName();
    }
}
