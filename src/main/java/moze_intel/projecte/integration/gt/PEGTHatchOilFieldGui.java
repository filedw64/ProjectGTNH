package moze_intel.projecte.integration.gt;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.util.StatCollector;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 角色 63 的<b>共用页面</b>（窗口 id {@code Constants.PEGT_OIL_FIELD_GUI}）：一格耗材槽 + 一台只读读数台。
 *
 * <p><b>三档共用一个窗口。</b>页上的每一行都问方块（{@link MTEHatchProjectEBase#pe$oilFieldTier()}），所以同一个窗口在暗物
 * 质仓里显示"地脉保护单元 / 本区块 / 暗物质"，在天界仓里显示"龙脉分析仪 / 5x5 打通区 / Klein Star Omega"——与角色 61/62
 * 共用一个 id 是同一个做法，区别只在读哪一个档。</p>
 *
 * <p><b>没有纹理。</b>窗口、井、两条分隔线全部是 {@code drawRect}，与 {@code PEGTHatchGasChamberGui} 同一个画法。</p>
 */
@SideOnly(Side.CLIENT)
public final class PEGTHatchOilFieldGui extends GuiContainer {

    private static final int EDGE = 8;
    private static final int WELL_SIDE = 18;
    private static final int WELL_BORDER = 1;

    /** 读数行：第一行在标题下 6px，行距 12px；提示从第 6 行起（最长的语言折两行）。 */
    private static final int ROW_TOP = 22;
    private static final int ROW_STEP = 12;
    private static final int HINT_ROW = 5;

    private static final int COLOR_PANEL = 0xC0101010;
    private static final int COLOR_WELL_EDGE = 0xFF373737;
    private static final int COLOR_RULE = 0x40FFFFFF;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_LABEL = 0xFFA0A0A0;
    private static final int COLOR_VALUE = 0xFFFFFFFF;
    private static final int COLOR_OK = 0xFF55FF55;
    private static final int COLOR_IDLE = 0xFFFF5555;
    private static final int COLOR_HINT = 0xFF808080;

    private final PEGTHatchOilFieldContainer container;

    public PEGTHatchOilFieldGui(PEGTHatchOilFieldContainer container) {
        super(container);
        this.container = container;
        this.xSize = container.guiWidth();
        this.ySize = container.guiHeight();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        // 这一页没有按钮：耗材槽就是它的全部输入，状态只读。
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, COLOR_PANEL);
        pe$drawWell(guiLeft + container.fuelX(), guiTop + container.fuelY());
        // 两条分隔线：标题下一条、背包上一条。位置都不能猜——标题那条与集气仓页面同高（16），背包那条问容器要
        // （{@code pe$invTop()}），因为"背包在哪"是那一页的格子表决定的，从窗口高度反推会落在背包中间。
        drawRect(guiLeft + EDGE, guiTop + 16, guiLeft + xSize - EDGE, guiTop + 17, COLOR_RULE);
        drawRect(
            guiLeft + EDGE,
            guiTop + container.pe$invTop() - 6,
            guiLeft + xSize - EDGE,
            guiTop + container.pe$invTop() - 5,
            COLOR_RULE);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        final int tier = container.host() == null ? -1 : container.host().pe$oilFieldTier();
        final String token = PeOilFieldGuard.pe$tierToken(tier);
        final String title = StatCollector.translateToLocalFormatted(
            token.isEmpty() ? "pe.gt.hatch.gui.oil_field_title" : "pe.gt.hatch.gui.oil_field_title." + token);
        fontRendererObj.drawString(title, EDGE, 8, COLOR_TITLE, false);
        int row = 0;
        // <b>不印角色名。</b>标题那一行（oil_field_title.&lt;档&gt;）已经是同一个字符串；再印一遍就是第一次实机里那两行连着的
        // "龙脉分析仪"。所以正文从状态开始。
        // 行 0：状态。供能中显示"已供能"以及距下次结算的秒数；否则显示"缺料"。
        if (container.pe$powered()) {
            pe$drawRow(
                row++,
                StatCollector.translateToLocalFormatted(
                    "pe.gt.hatch.gui.oil_field_powered",
                    container.pe$secondsToNext()),
                COLOR_OK);
        } else {
            pe$drawRow(row++, StatCollector.translateToLocal("pe.gt.hatch.gui.oil_field_idle"), COLOR_IDLE);
        }
        // 行 1：上一次结算把整个范围抬高了多少升。
        pe$drawRow(
            row++,
            StatCollector.translateToLocalFormatted("pe.gt.hatch.gui.oil_field_last", container.pe$lastBoost()),
            COLOR_LABEL);
        // 行 2：作用范围（格数由档位算，服务端不另发字段）。
        pe$drawRow(
            row++,
            StatCollector.translateToLocalFormatted(
                "pe.gt.hatch.gui.oil_field_area",
                PeOilFieldGuard.pe$areaChunkCount(tier)),
            COLOR_LABEL);
        // 行 3：这一档的耗材名字（槽里空着时也告诉玩家该放什么）。
        pe$drawRow(
            row,
            StatCollector.translateToLocalFormatted(
                "pe.gt.hatch.gui.oil_field_fuel_name",
                StatCollector.translateToLocal(PeOilFieldGuard.pe$fuelKey(tier))),
            COLOR_LABEL);
        // 行 5+：一行提示（这一格是方块自持的、Shift+点击整叠搬运）。
        final String hint = StatCollector.translateToLocal(
            token.isEmpty() ? "pe.gt.hatch.gui.oil_field_hint" : "pe.gt.hatch.gui.oil_field_hint." + token);
        fontRendererObj.drawSplitString(hint, EDGE, ROW_TOP + HINT_ROW * ROW_STEP, container.pe$textWidth(), COLOR_HINT);
        // 鼠标悬停在耗材格上时印物品名，与任何原版槽位一致。
        pe$drawFuelTooltip(mouseX, mouseY);
    }

    /** 耗材格的井：1px 描边 + 内部底色，与集气仓页面同一套画法。 */
    private void pe$drawWell(int x, int y) {
        drawRect(x - WELL_BORDER, y - WELL_BORDER, x + WELL_SIDE + WELL_BORDER, y + WELL_SIDE + WELL_BORDER,
            COLOR_WELL_EDGE);
        drawRect(x, y, x + WELL_SIDE, y + WELL_SIDE, 0xFF8B8B8B);
    }

    private void pe$drawRow(int row, String text, int color) {
        fontRendererObj.drawString(text, EDGE, ROW_TOP + row * ROW_STEP, color, false);
    }

    private void pe$drawFuelTooltip(int mouseX, int mouseY) {
        final Slot slot = container.inventorySlots.isEmpty() ? null : (Slot) container.inventorySlots.get(0);
        if (slot == null || !slot.getHasStack()) return;
        if (mouseX < guiLeft + slot.xDisplayPosition || mouseX >= guiLeft + slot.xDisplayPosition + WELL_SIDE) return;
        if (mouseY < guiTop + slot.yDisplayPosition || mouseY >= guiTop + slot.yDisplayPosition + WELL_SIDE) return;
        drawHoveringText(slot.getStack().getTooltip(mc.thePlayer, false), mouseX, mouseY, fontRendererObj);
    }
}
