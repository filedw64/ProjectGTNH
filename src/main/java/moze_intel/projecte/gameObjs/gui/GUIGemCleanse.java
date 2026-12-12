package moze_intel.projecte.gameObjs.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.GemConfigListPKT;
import moze_intel.projecte.utils.GemArmorSetting;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Keyboard;

/**
 * 宝石套装的"自动清理状态"勾选界面：列出所有注册过的药水效果，点一下勾上/取消。
 *
 * <h2>为什么是逐项勾选</h2>
 * 不做"清掉所有负面效果"这种自动判断：有的模组把增益注册成负面、把负面注册成正面，自动判断必然误伤。
 * 这里只按 id 名单清，好坏由玩家自己决定。
 *
 * <h2>数据从哪来</h2>
 * 每帧从对应护甲槽上的装备现读 NBT（`int[]`），点击只发 {@link GemConfigListPKT}；勾选状态由服务端写回后
 * 再随物品槽同步过来，客户端不做本地写入。
 */
@SideOnly(Side.CLIENT)
public class GUIGemCleanse extends GuiScreen
{
	private static final int PANEL_W = 260;
	private static final int PANEL_H = 200;
	private static final int COLUMNS = 2;
	private static final int ROWS = 9;
	private static final int CELL_W = 122;
	private static final int CELL_H = 14;
	private static final int NAV_SIZE = 18;

	private static final int COLOR_SHADE = 0x88000000;
	private static final int COLOR_PANEL = 0xC0202020;
	private static final int COLOR_FRAME = 0x40FFFFFF;
	private static final int COLOR_ROW = 0x40FFFFFF;
	private static final int COLOR_ROW_HOVER = 0x80FFFFFF;
	private static final int COLOR_ROW_ON = 0x60A0FFA0;
	private static final int COLOR_TEXT = 0xFFFFFF;
	private static final int COLOR_DIM = 0xA0A0A0;
	private static final int COLOR_GOOD = 0x60FF60;

	private final GuiScreen parent;
	private final GemArmorSetting setting;
	private final List<Integer> potions = new ArrayList<>();
	private int page;

	private int prevX, prevY, nextX, nextY;

	public GUIGemCleanse(GuiScreen parent, GemArmorSetting setting)
	{
		this.parent = parent;
		this.setting = setting;
		collectPotions();
	}

	private void collectPotions()
	{
		for (int id = 1; id < Potion.potionTypes.length; id++)
			if (Potion.potionTypes[id] != null)
				potions.add(id);
	}

	@Override
	public void initGui()
	{
		this.buttonList.clear();
		clampPage();
	}

	@Override
	public boolean doesGuiPauseGame()
	{
		return false;
	}

	@Override
	public void updateScreen()
	{
		super.updateScreen();

		if (piece() == null)
			mc.displayGuiScreen(null);
	}

	@Override
	public void drawScreen(int mouseX, int mouseY, float partialTicks)
	{
		final ItemStack stack = piece();

		if (stack == null)
			return;

		Gui.drawRect(0, 0, width, height, COLOR_SHADE);

		final int left = (width - PANEL_W) / 2;
		final int top = (height - PANEL_H) / 2;
		final int centerX = left + PANEL_W / 2;

		Gui.drawRect(left, top, left + PANEL_W, top + PANEL_H, COLOR_PANEL);
		frame(left, top, PANEL_W, PANEL_H, COLOR_FRAME);

		drawCenteredString(fontRendererObj, lang("pe.gem.cleanse.title", "Auto-cleanse effects"), centerX, top + 8, COLOR_TEXT);

		final int pageCount = pageCount();
		page = Math.min(page, pageCount - 1);

		prevX = left + 8;
		prevY = top + 24;
		nextX = left + PANEL_W - 8 - NAV_SIZE;
		nextY = prevY;
		drawButton(prevX, prevY, NAV_SIZE, NAV_SIZE, "<", page > 0, hovered(mouseX, mouseY, prevX, prevY, NAV_SIZE, NAV_SIZE));
		drawButton(nextX, nextY, NAV_SIZE, NAV_SIZE, ">", page < pageCount - 1, hovered(mouseX, mouseY, nextX, nextY, NAV_SIZE, NAV_SIZE));

		final String pageText = (page + 1) + "/" + pageCount;
		drawCenteredString(fontRendererObj, pageText, centerX, top + 29, COLOR_DIM);

		final int gridTop = top + 46;
		final int cellStart = left + 8;

		for (int i = 0; i < COLUMNS * ROWS; i++)
		{
			final int index = page * COLUMNS * ROWS + i;

			if (index >= potions.size())
				break;

			final int id = potions.get(index);
			final int col = i % COLUMNS;
			final int row = i / COLUMNS;
			final int x = cellStart + col * CELL_W;
			final int y = gridTop + row * CELL_H;
			final boolean on = setting.hasEffect(stack, id);
			final boolean hover = hovered(mouseX, mouseY, x, y, CELL_W - 4, CELL_H - 2);

			Gui.drawRect(x, y, x + CELL_W - 4, y + CELL_H - 2, on ? COLOR_ROW_ON : (hover ? COLOR_ROW_HOVER : COLOR_ROW));

			final String name = effectName(id);
			final String label = (on ? "[" + lang("pe.gem.cleanse.on", "x") + "] " : "[ ] ") + name;
			drawString(fontRendererObj, fontRendererObj.trimStringToWidth(label, CELL_W - 10), x + 3, y + 3, on ? COLOR_GOOD : COLOR_TEXT);
		}

		final int selected = setting.getEffects(stack).length;
		drawCenteredString(fontRendererObj, lang("pe.gem.cleanse.count", "Selected: %s", selected), centerX, top + PANEL_H - 30, COLOR_DIM);
		drawCenteredString(fontRendererObj, lang("pe.gem.cleanse.hint", "Click to toggle, ESC returns"), centerX, top + PANEL_H - 16, COLOR_DIM);

		super.drawScreen(mouseX, mouseY, partialTicks);
	}

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button)
	{
		if (button == 0)
		{
			if (hovered(mouseX, mouseY, prevX, prevY, NAV_SIZE, NAV_SIZE) && page > 0)
			{
				page--;
				return;
			}

			if (hovered(mouseX, mouseY, nextX, nextY, NAV_SIZE, NAV_SIZE) && page < pageCount() - 1)
			{
				page++;
				return;
			}

			final ItemStack stack = piece();

			if (stack != null)
			{
				final int left = (width - PANEL_W) / 2;
				final int top = (height - PANEL_H) / 2;
				final int gridTop = top + 46;
				final int cellStart = left + 8;

				for (int i = 0; i < COLUMNS * ROWS; i++)
				{
					final int index = page * COLUMNS * ROWS + i;

					if (index >= potions.size())
						break;

					final int col = i % COLUMNS;
					final int row = i / COLUMNS;
					final int x = cellStart + col * CELL_W;
					final int y = gridTop + row * CELL_H;

					if (hovered(mouseX, mouseY, x, y, CELL_W - 4, CELL_H - 2))
					{
						PacketHandler.sendToServer(new GemConfigListPKT(setting.ordinal(), potions.get(index)));
						return;
					}
				}
			}
		}

		super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	protected void keyTyped(char typedChar, int keyCode)
	{
		if (keyCode == Keyboard.KEY_LEFT)
		{
			page = Math.max(0, page - 1);
			return;
		}

		if (keyCode == Keyboard.KEY_RIGHT)
		{
			page = Math.min(pageCount() - 1, page + 1);
			return;
		}

		if (keyCode == Keyboard.KEY_ESCAPE)
		{
			mc.displayGuiScreen(parent);
			return;
		}

		super.keyTyped(typedChar, keyCode);
	}

	private int pageCount()
	{
		return Math.max(1, (potions.size() + COLUMNS * ROWS - 1) / (COLUMNS * ROWS));
	}

	private void clampPage()
	{
		page = Math.max(0, Math.min(page, pageCount() - 1));
	}

	private ItemStack piece()
	{
		final EntityPlayer player = mc.thePlayer;

		if (player == null)
			return null;

		final ItemStack stack = player.getCurrentArmor(setting.armorSlot);
		return stack != null && stack.getItem() instanceof GemArmorBase ? stack : null;
	}

	private static String effectName(int id)
	{
		final Potion potion = Potion.potionTypes[id];
		final String name = StatCollector.translateToLocal(potion.getName());
		return name == null || name.isEmpty() ? String.format(Locale.ROOT, "#%s", id) : name;
	}

	private void drawButton(int x, int y, int w, int h, String label, boolean enabled, boolean hover)
	{
		Gui.drawRect(x, y, x + w, y + h, hover && enabled ? 0xC04A4A4A : 0x80303030);
		frame(x, y, w, h, COLOR_FRAME);
		drawCenteredString(fontRendererObj, label, x + w / 2, y + (h - 8) / 2, enabled ? COLOR_TEXT : COLOR_DIM);
	}

	private void frame(int x, int y, int w, int h, int color)
	{
		Gui.drawRect(x, y, x + w, y + 1, color);
		Gui.drawRect(x, y + h - 1, x + w, y + h, color);
		Gui.drawRect(x, y, x + 1, y + h, color);
		Gui.drawRect(x + w - 1, y, x + w, y + h, color);
	}

	private static boolean hovered(int mouseX, int mouseY, int x, int y, int w, int h)
	{
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}

	private static String lang(String key, String fallback)
	{
		final String text = StatCollector.translateToLocal(key);
		return text == null || text.isEmpty() || key.equals(text) ? fallback : text;
	}

	private static String lang(String key, String fallback, Object... args)
	{
		final String text = StatCollector.translateToLocalFormatted(key, args);
		return text == null || text.isEmpty() || key.equals(text) ? String.format(fallback, args) : text;
	}
}
