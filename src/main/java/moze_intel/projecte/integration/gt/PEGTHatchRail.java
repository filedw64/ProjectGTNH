package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The left rail: <b>one 20x20 cell per role this block supports</b>, in {@link HatchRole} ordinal order, carrying the
 * icon of the role and a three state mark - exactly the three questions the hatch line answers.
 *
 * <ul>
 * <li><b>registered and switched on</b> ({@code active}): lit cell, bright frame, green dot.</li>
 * <li><b>registered but switched off</b>: dim cell, olive frame, amber dot. The role still occupies its slot in the
 * host, which is why it is not simply hidden.</li>
 * <li><b>not enabled</b>: darkest cell, grey frame and a padlock. The row exists (the block could play it) but nothing
 * has been handed to it.</li>
 * </ul>
 *
 * <p><b>Geometry, not widgets.</b> The rail is drawn, not built out of {@code GuiButton}s: 18 cells of 20 pixels do not
 * fit a small window (18 * 20 = 360), so the column scrolls, and a scrolled button list is exactly the kind of layout a
 * widget file cannot express. {@link #step} and {@link #indexAt} are the whole input surface; the screens own the
 * keyboard and wheel routing, and draw the tooltip themselves (they are {@code GuiScreen}s, this is not).</p>
 *
 * <p><b>Why {@link Gui#drawRect}.</b> The rail is not a {@code GuiScreen} subclass, so it cannot use the protected
 * helpers of one; {@code Gui.drawRect} is {@code public static} (AE2's {@code GuiCraftingCPUTable} calls it through
 * {@code AEBaseGui} from an unrelated class, which is only legal because of that).</p>
 */
@SideOnly(Side.CLIENT)
final class PEGTHatchRail {

    /** Column width: one 20 pixel cell plus a pixel of padding on each side. */
    static final int WIDTH = 22;
    /** Cell size; the icon is 16x16 inside it, like a slot in a container. */
    static final int CELL = 20;

    private static final int PE_ICON_OFFSET = 2;
    private static final int PE_DOT = 4;
    private static final int PE_LOCK_W = 7;
    private static final int PE_LOCK_H = 8;

    private static final int PE_RAIL_BACK = 0x60101010;
    private static final int PE_CELL_ON = 0xFF1E3A22;
    private static final int PE_CELL_IDLE = 0xFF39391C;
    private static final int PE_CELL_OFF = 0xFF141414;
    private static final int PE_FRAME_ON = 0xFF7CE07C;
    private static final int PE_FRAME_IDLE = 0xFFB8A54A;
    private static final int PE_FRAME_OFF = 0xFF3C3C3C;
    private static final int PE_FRAME_SELECTED = 0xFFFFFFFF;
    private static final int PE_DOT_ON = 0xFF55FF55;
    private static final int PE_DOT_IDLE = 0xFFFFDD44;
    private static final int PE_LOCK = 0xFF9A9A9A;
    private static final int PE_SCROLL_MARK = 0xFFDDDDDD;

    private final List<HatchRole> roles = new ArrayList<>();
    private final RenderItem itemRender = new RenderItem();
    /** Index of the first drawn cell; kept in range by {@link #pe$scrollInto}. */
    private int scroll;

    PEGTHatchRail(long[] supportedMask) {
        // 显示顺序由 {@link PeRoleDisplayOrder} 一个人说：枚举的 ordinal 是存档位号（{@code HatchRole.bit()}），所以
        // 波次 25 追加的 64/65/66 留在 {@code values()} 的末尾，而轨道要把它们画在角色 2 下面。掩码过滤仍然在这一层，
        // 与之前逐句相同——换个顺序不改变"哪些行有格子"。
        for (HatchRole role : PeRoleDisplayOrder.displayOrder()) {
            if (HatchRole.has(supportedMask, role)) roles.add(role);
        }
    }

    int size() {
        return roles.size();
    }

    /** The role of a rail index, or {@code null} for an index outside the rail. */
    HatchRole role(int index) {
        return index < 0 || index >= roles.size() ? null : roles.get(index);
    }

    /** The rail index of a role, or -1 when this block does not support it (it then has no cell at all). */
    int indexOf(HatchRole role) {
        return role == null ? -1 : roles.indexOf(role);
    }

    /** How many cells fit between {@code top} and {@code bottom}; at least one, so a tiny window still shows a cell. */
    int visible(int top, int bottom) {
        return Math.max(1, (bottom - top) / CELL);
    }

    /** Next selection for a wheel notch or an arrow key; wraps, and starts at the first cell when nothing is selected. */
    int step(int selected, int delta) {
        if (roles.isEmpty()) return -1;
        int next = selected + delta;
        if (next < 0) next = roles.size() - 1;
        if (next >= roles.size()) next = 0;
        return next;
    }

    private void pe$scrollInto(int selected, int visible) {
        if (selected >= 0) {
            if (selected < scroll) scroll = selected;
            if (selected >= scroll + visible) scroll = selected - visible + 1;
        }
        if (scroll < 0) scroll = 0;
        final int max = Math.max(0, roles.size() - visible);
        if (scroll > max) scroll = max;
    }

    void draw(FontRenderer font, int left, int top, int bottom, long[] registered, long[] active, int selected) {
        final int visible = visible(top, bottom);
        pe$scrollInto(selected, visible);
        Gui.drawRect(left - 1, Math.max(1, top - 5), left + WIDTH - 1, bottom, PE_RAIL_BACK);
        for (int row = 0; row < visible; row++) {
            final int index = scroll + row;
            if (index >= roles.size()) break;
            final HatchRole role = roles.get(index);
            final int x = left;
            final int y = top + row * CELL;
            final boolean isRegistered = HatchRole.has(registered, role);
            final boolean isActive = HatchRole.has(active, role);
            Gui.drawRect(x, y, x + CELL, y + CELL, !isRegistered ? PE_CELL_OFF : isActive ? PE_CELL_ON : PE_CELL_IDLE);
            final int frame = index == selected ? PE_FRAME_SELECTED
                : !isRegistered ? PE_FRAME_OFF : isActive ? PE_FRAME_ON : PE_FRAME_IDLE;
            pe$frame(x, y, frame);
            final ItemStack icon = PEGTHatchIcons.pe$icon(role);
            if (icon != null) {
                pe$drawItem(font, icon, x + PE_ICON_OFFSET, y + PE_ICON_OFFSET);
            } else {
                // No item for this row: a two letter panel in the colour of the role's hatch family.
                final String abbrev = PEGTHatchIcons.pe$abbrev(role);
                Gui.drawRect(x + 2, y + 2, x + CELL - 2, y + CELL - 2, PEGTHatchIcons.pe$abbrevColor(role));
                font.drawString(
                    abbrev,
                    x + (CELL - font.getStringWidth(abbrev)) / 2,
                    y + 6,
                    isRegistered ? 0xFFFFFFFF : 0xFF8A8A8A);
            }
            if (!isRegistered) {
                pe$drawLock(x, y);
            } else {
                final int dotX = x + CELL - PE_DOT - 2;
                final int dotY = y + CELL - PE_DOT - 2;
                Gui.drawRect(dotX, dotY, dotX + PE_DOT, dotY + PE_DOT, isActive ? PE_DOT_ON : PE_DOT_IDLE);
            }
        }
        if (scroll > 0) Gui.drawRect(left + 8, Math.max(1, top - 4), left + 14, Math.max(1, top - 2), PE_SCROLL_MARK);
        if (scroll + visible < roles.size()) {
            Gui.drawRect(left + 8, bottom - 2, left + 14, bottom, PE_SCROLL_MARK);
        }
    }

    /** Rail index under the cursor, or -1. {@code left} is the column's x, as passed to {@link #draw}. */
    int indexAt(int left, int mouseX, int mouseY, int top, int bottom) {
        if (!inRail(left, mouseX)) return -1;
        if (mouseY < top || mouseY >= bottom) return -1;
        final int row = (mouseY - top) / CELL;
        if (row < 0 || row >= visible(top, bottom)) return -1;
        final int index = scroll + row;
        return index >= 0 && index < roles.size() ? index : -1;
    }

    /** Whether the cursor is horizontally inside the column - the test the wheel routing needs. */
    boolean inRail(int left, int mouseX) {
        return mouseX >= left - 1 && mouseX < left + WIDTH - 1;
    }

    /** The tooltip of a cell; the screen draws it, because {@code drawHoveringText} is a {@code GuiScreen} member. */
    List<String> tooltip(HatchRole role, long[] registered, long[] active, String blockToken) {
        final List<String> lines = new ArrayList<>(3);
        if (role == null) return lines;
        final boolean isRegistered = HatchRole.has(registered, role);
        final boolean isActive = HatchRole.has(active, role);
        lines.add(role.displayName(blockToken));
        final String stateKey = isActive ? "pe.gt.hatch.state.active"
            : isRegistered ? "pe.gt.hatch.state.idle" : "pe.gt.hatch.state.unset";
        lines.add(StatCollector.translateToLocal(stateKey));
        if (!role.implemented()) {
            lines.add(
                EnumChatFormatting.DARK_GRAY + "(" + StatCollector.translateToLocal("pe.gt.hatch.gui.reserved") + ")");
        }
        return lines;
    }

    private static void pe$frame(int x, int y, int color) {
        Gui.drawRect(x, y, x + CELL, y + 1, color);
        Gui.drawRect(x, y + CELL - 1, x + CELL, y + CELL, color);
        Gui.drawRect(x, y, x + 1, y + CELL, color);
        Gui.drawRect(x + CELL - 1, y, x + CELL, y + CELL, color);
    }

    /** A padlock in the bottom right corner: the row exists but nothing is registered there. */
    private static void pe$drawLock(int x, int y) {
        final int left = x + CELL - PE_LOCK_W - 2;
        final int top = y + CELL - PE_LOCK_H - 2;
        Gui.drawRect(left + 1, top, left + PE_LOCK_W - 1, top + 1, PE_LOCK);
        Gui.drawRect(left + 1, top + 1, left + 2, top + 4, PE_LOCK);
        Gui.drawRect(left + PE_LOCK_W - 2, top + 1, left + PE_LOCK_W - 1, top + 4, PE_LOCK);
        Gui.drawRect(left, top + 3, left + PE_LOCK_W, top + PE_LOCK_H, PE_LOCK);
        Gui.drawRect(left + 3, top + 5, left + 4, top + 7, PE_CELL_OFF);
    }

    private void pe$drawItem(FontRenderer font, ItemStack stack, int x, int y) {
        if (stack == null || stack.getItem() == null) return;
        RenderHelper.enableGUIStandardItemLighting();
        itemRender.renderItemAndEffectIntoGUI(font, Minecraft.getMinecraft().getTextureManager(), stack, x, y);
        RenderHelper.disableStandardItemLighting();
    }
}
