package moze_intel.projecte.gameObjs.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.api.item.IModeSelectable;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.GemConfigPKT;
import moze_intel.projecte.network.packets.GemConfigValuePKT;
import moze_intel.projecte.network.packets.ToolModePKT;
import moze_intel.projecte.network.packets.ToolSettingPKT;
import moze_intel.projecte.network.packets.ToolSettingValuePKT;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.GemArmorUpgrade;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Keyboard;

/**
 * 宝石套装设置面板：四件套装共用一屏。
 *
 * <h2>两层结构：先选装备，再分区</h2>
 * 顶部一排页签是四件装备的物品图标（没穿的画暗、点不动）。选中装备后，第二排把它自己的设置分成两个区：
 * <ul>
 *   <li><b>功能开关</b>：所有 TOGGLE 项以一个可点击的列表呈现，一眼能看到"现在开了什么"。</li>
 *   <li><b>数值调参</b>：连续数值项是<b>输入框</b>（不再分档，想填 1.37 就填 1.37），
 *       升级项是升级按钮，名单项是打开勾选子界面。左右翻页在同一件装备的各项之间切换。</li>
 * </ul>
 *
 * <h2>第 5 个页签：手持物品</h2>
 * 前四个页签是穿在身上的四件套装，第 5 个是<b>当前手持的物品</b>（钉头锤 / 拳剑 / 奥法指环……）。
 * 它没有护甲槽可读：每帧现问 {@code mc.thePlayer.getHeldItem()}，物品换了、丢了、或者拿的不是可调物品
 * （{@link ToolSetting#isSupported} 为假，比如拿一块石头）时页签画暗且点不动。选中之后：
 * <ul>
 *   <li><b>功能开关</b>：{@link ToolSetting#togglesFor(ItemStack)}，点击发 {@code ToolSettingPKT}。</li>
 *   <li><b>数值调参</b>：第一页是<b>模式页</b>（物品实现 {@link IModeSelectable} 时才有），
 *       {@code <} {@code >} 直接跳到上一个/下一个模式并发 {@code ToolModePKT}；其后每页一项
 *       {@link ToolSetting#tunablesFor(ItemStack)}，输入框提交发 {@code ToolSettingValuePKT}。</li>
 * </ul>
 * {@code PIECES} 仍然只放那 4 个护甲槽，页签下标 4 是"不是护甲"的那一页。
 *
 * <h2>为什么全部用图元画</h2>
 * 不引用任何 GUI 贴图，也不用 {@code GuiButton} / {@code GuiTextField}（它们自带 {@code widgets.png}）。
 * 输入框是自己画的：一个矩形 + 闪烁光标 + 自己处理的键盘输入。配色沿用本工程 GT 仓室面板那一套：
 * {@code 0xC0202020} 面板、{@code 0x40FFFFFF} 边框、白/灰两级文字。页签里的物品图标是 {@link RenderItem}
 * 画的物品本身，不是贴图。
 *
 * <h2>数值从哪来</h2>
 * 每帧从对应护甲槽现读 NBT。点按钮、提交输入框都只发包，不写本地值：夹取与写 NBT 全在服务端，
 * 面板显示的是服务端回同步之后的数字。
 */
@SideOnly(Side.CLIENT)
public class GUIGemConfig extends GuiScreen
{
	private static final int PANEL_W = 224;
	private static final int PANEL_H = 162;
	private static final int TAB_SIZE = 20;
	private static final int TAB_GAP = 2;
	private static final int NAV_SIZE = 18;
	private static final int WIDE_W = 140;
	private static final int WIDE_H = 20;
	private static final int FIELD_W = 96;
	private static final int FIELD_H = 18;
	private static final int SECTION_W = 76;
	private static final int SECTION_H = 18;

	/** 开关行：起点 + 行高 + 行距。5 行时第 5 行底边 = 60 + 4*17 + 15 = top+143，仍高于提示文字的 top+147。 */
	private static final int TOGGLE_TOP = 60;
	private static final int TOGGLE_H = 15;
	private static final int TOGGLE_PITCH = 17;

	/**
	 * 开关区单列最多放 5 行。第 6 行底边会到 top+160，与面板底部那行提示文字
	 * （drawScreen 里的 top + PANEL_H - 15，即 top+147..155）叠字；
	 * 第 5 行底边 top+143，是改动前就存在的最坏情形，保持不变。
	 */
	private static final int TOGGLE_SINGLE_COLUMN_MAX = 5;
	private static final int TOGGLE_COLUMNS = 2;

	/**
	 * 标签被截断时补的省略号。用三个 ASCII 点而不是单个 U+2026：1.7.10 的默认字体只带 ASCII 页，
	 * 玩家没开「强制 Unicode 字体」时会画成缺字方块。
	 */
	private static final String TOGGLE_ELLIPSIS = "...";

	/** 页签顺序：靴、腿、胸、头，正好是护甲槽 0..3。第 5 个页签不是护甲，所以不进这个数组。 */
	private static final int[] PIECES = {0, 1, 2, 3};

	/** 第 5 个页签「手持物品」的下标（= {@code PIECES.length}）。 */
	private static final int TAB_HELD = PIECES.length;

	/** 页签总数：4 件护甲 + 1 个手持物品。 */
	private static final int TAB_COUNT = PIECES.length + 1;

	private static final int SECTION_TOGGLES = 0;
	private static final int SECTION_TUNES = 1;

	private static final int HIT_NONE = -1;
	private static final int HIT_PREV = 0;
	private static final int HIT_NEXT = 1;
	private static final int HIT_ACTION = 2;
	private static final int HIT_SECTION_TOGGLES = 3;
	private static final int HIT_SECTION_TUNES = 4;
	private static final int HIT_FIELD = 5;
	/** 模式页自己的两个箭头：与翻页箭头分开，模式页上翻页箭头照样要能翻到下一页。 */
	private static final int HIT_MODE_PREV = 6;
	private static final int HIT_MODE_NEXT = 7;
	/** 开关行占 8..15 共 8 行；手持物品最多 4 个开关，够用。 */
	private static final int HIT_TOGGLE_BASE = 8;
	/** 页签占 16..20 共 5 个，最后一个（{@code HIT_TAB_BASE + 4}）是手持物品。 */
	private static final int HIT_TAB_BASE = 16;
	/** 开关行上限，也是开关区与页签区之间那段 id 的长度。 */
	private static final int TOGGLE_ROW_CAP = HIT_TAB_BASE - HIT_TOGGLE_BASE;
	private static final int HIT_COUNT = HIT_TAB_BASE + TAB_COUNT;

	private static final int COLOR_SHADE = 0x88000000;
	private static final int COLOR_PANEL = 0xC0202020;
	private static final int COLOR_FRAME = 0x40FFFFFF;
	private static final int COLOR_FRAME_SELECTED = 0xC0FFFFFF;
	private static final int COLOR_BUTTON = 0x80303030;
	private static final int COLOR_BUTTON_HOVER = 0xC04A4A4A;
	private static final int COLOR_FIELD = 0xB0101010;
	private static final int COLOR_FIELD_FOCUS = 0xD0101010;
	private static final int COLOR_CARET = 0xFFFFFFFF;
	private static final int COLOR_TEXT = 0xFFFFFF;
	private static final int COLOR_BODY = 0xE0E0E0;
	private static final int COLOR_DIM = 0xA0A0A0;
	private static final int COLOR_DISABLED = 0x606060;
	private static final int COLOR_GOOD = 0x60FF60;
	private static final int COLOR_BAD = 0xFF6060;

	private static RenderItem itemRender;

	private final Hit[] hits = new Hit[HIT_COUNT];
	private int pieceIndex;
	private int section = SECTION_TOGGLES;
	private int tuneIndex;

	// 输入框状态
	private boolean fieldFocused;
	private int fieldSetting = -1;
	/** 输入框记的是 {@link ToolSetting} 的序号而不是 {@link GemArmorSetting} 的（两套序号会撞车）。 */
	private boolean fieldIsTool;
	private String fieldText = "";
	private int fieldX;
	private int fieldY;

	@Override
	public void initGui()
	{
		// 全部自绘，没有 GuiButton 要建
		this.buttonList.clear();

		if (itemRender == null)
			itemRender = new RenderItem();

		// 默认停在第一个可用的页签上（穿着的第一件套装；一件都没穿就是手持物品），开关区优先
		pieceIndex = 0;

		for (int i = 0; i < TAB_COUNT; i++)
		{
			if (tabUsable(i))
			{
				pieceIndex = i;
				break;
			}
		}

		section = hasToggles() ? SECTION_TOGGLES : SECTION_TUNES;
		tuneIndex = 0;
		clearField();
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

		// 既没有宝石套装、手上也没有可调物品时才关：手持物品页签让没穿套装的人也能用这个面板
		if (wornPieceCount() == 0 && !ToolSetting.isSupported(heldStack()))
		{
			mc.displayGuiScreen(null);
			return;
		}

		// 当前页签变得不可用了（套装脱了、手持物换了）：挪到第一个还可用的页签
		if (!tabUsable(pieceIndex))
		{
			for (int i = 0; i < TAB_COUNT; i++)
			{
				if (tabUsable(i))
				{
					switchTab(i);
					break;
				}
			}
		}

		// 开关区空了就自动落到调参区
		if (section == SECTION_TOGGLES && !hasToggles())
			section = SECTION_TUNES;
	}

	@Override
	public void drawScreen(int mouseX, int mouseY, float partialTicks)
	{
		if (wornPieceCount() == 0 && !ToolSetting.isSupported(heldStack()))
			return;

		Gui.drawRect(0, 0, width, height, COLOR_SHADE);

		final int left = (width - PANEL_W) / 2;
		final int top = (height - PANEL_H) / 2;
		final int centerX = left + PANEL_W / 2;

		clearHits();
		Gui.drawRect(left, top, left + PANEL_W, top + PANEL_H, COLOR_PANEL);
		frame(left, top, PANEL_W, PANEL_H, COLOR_FRAME);
		drawTabs(left, top, mouseX, mouseY);
		drawSections(left, top, centerX, mouseX, mouseY);

		final ItemStack current = currentStack();

		if (current == null)
			drawCenteredString(fontRendererObj, lang("pe.gem.section.none", "Nothing here"), centerX, top + 80, COLOR_DIM);
		else if (section == SECTION_TOGGLES)
			drawToggleRows(left, top, current, mouseX, mouseY);
		else
			drawTunePage(left, top, centerX, current, mouseX, mouseY);

		drawCenteredString(fontRendererObj, lang("pe.gem.config.hint", "Arrows switch, ESC closes"), centerX, top + PANEL_H - 15, COLOR_DIM);

		super.drawScreen(mouseX, mouseY, partialTicks);
	}

	// ==================== 顶部：页签与分区 ====================

	private void drawTabs(int left, int top, int mouseX, int mouseY)
	{
		for (int i = 0; i < TAB_COUNT; i++)
		{
			final ItemStack stack = tabStack(i);
			final boolean usable = tabUsable(i);
			final int x = left + 8 + i * (TAB_SIZE + TAB_GAP);
			final int y = top + 6;

			Gui.drawRect(x, y, x + TAB_SIZE, y + TAB_SIZE, COLOR_BUTTON);
			frame(x, y, TAB_SIZE, TAB_SIZE, usable && i == pieceIndex ? COLOR_FRAME_SELECTED : COLOR_FRAME);

			if (stack != null)
			{
				RenderHelper.enableGUIStandardItemLighting();
				itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x + 2, y + 2);
				RenderHelper.disableStandardItemLighting();

				// 拿在手上但这一页用不了（比如手持一块石头）：图标压暗，且不加命中区
				if (!usable)
					Gui.drawRect(x + 2, y + 2, x + TAB_SIZE - 2, y + TAB_SIZE - 2, COLOR_SHADE);
			}

			if (usable)
				addHit(HIT_TAB_BASE + i, x, y, TAB_SIZE, TAB_SIZE, true);
		}

		for (int i = 0; i < TAB_COUNT; i++)
		{
			final int x = left + 8 + i * (TAB_SIZE + TAB_GAP);
			final int y = top + 6;

			if (hovered(mouseX, mouseY, x, y, TAB_SIZE, TAB_SIZE))
			{
				final List<String> lines = tabTooltip(i);

				if (lines != null)
					drawHoveringText(lines, mouseX, mouseY, fontRendererObj);

				break;
			}
		}
	}

	/** 页签悬停提示：护甲给物品名；手持物品多一行标题。空栈返回 {@code null}（没东西可提示）。 */
	private List<String> tabTooltip(int tab)
	{
		final ItemStack stack = tabStack(tab);

		if (stack == null)
			return null;

		List<String> lines = new ArrayList<>();

		if (tab == TAB_HELD)
			lines.add(lang("pe.gem.tab.held", "Held Item"));

		lines.add(stack.getDisplayName());
		return lines;
	}

	private void drawSections(int left, int top, int centerX, int mouseX, int mouseY)
	{
		final int y = top + 32;
		final int gap = 4;
		final int toggleX = centerX - SECTION_W - gap / 2;
		final int tuneX = centerX + gap / 2;

		addHit(HIT_SECTION_TOGGLES, toggleX, y, SECTION_W, SECTION_H, hasToggles());
		addHit(HIT_SECTION_TUNES, tuneX, y, SECTION_W, SECTION_H, true);
		drawSectionButton(HIT_SECTION_TOGGLES, toggleX, y, lang("pe.gem.section.toggles", "Switches"),
			section == SECTION_TOGGLES, mouseX, mouseY);
		drawSectionButton(HIT_SECTION_TUNES, tuneX, y, lang("pe.gem.section.tunes", "Tuning"),
			section == SECTION_TUNES, mouseX, mouseY);
	}

	private void drawSectionButton(int id, int x, int y, String label, boolean selected, int mouseX, int mouseY)
	{
		final Hit hit = hits[id];
		final boolean hover = hit != null && hit.enabled && hovered(mouseX, mouseY, x, y, SECTION_W, SECTION_H);

		Gui.drawRect(x, y, x + SECTION_W, y + SECTION_H, hover ? COLOR_BUTTON_HOVER : COLOR_BUTTON);
		frame(x, y, SECTION_W, SECTION_H, selected ? COLOR_FRAME_SELECTED : COLOR_FRAME);
		drawCenteredString(fontRendererObj, label, x + SECTION_W / 2, y + (SECTION_H - 8) / 2,
			selected ? COLOR_GOOD : COLOR_TEXT);
	}

	// ==================== 开关区 ====================

	private void drawToggleRows(int left, int top, ItemStack stack, int mouseX, int mouseY)
	{
		if (isHeldTab())
		{
			final List<ToolSetting> toggles = ToolSetting.togglesFor(stack);

			if (toggles.isEmpty())
			{
				drawCenteredString(fontRendererObj, lang("pe.gem.section.none", "Nothing here"),
					left + PANEL_W / 2, top + 80, COLOR_DIM);
				return;
			}

			// 这一页真正画出来的开关数：命中 id 与列数都按它算，绘制与点击才不会错位
			final int count = Math.min(toggles.size(), TOGGLE_ROW_CAP);

			for (int i = 0; i < count; i++)
			{
				final ToolSetting setting = toggles.get(i);
				drawToggleRow(i, count, left, top, lang(setting.langKey, setting.name()), setting.isEnabled(stack), mouseX, mouseY);
			}

			return;
		}

		final List<GemArmorSetting> toggles = GemArmorSetting.togglesForArmorSlot(PIECES[pieceIndex]);

		if (toggles.isEmpty())
		{
			drawCenteredString(fontRendererObj, lang("pe.gem.section.none", "Nothing here"),
				left + PANEL_W / 2, top + 80, COLOR_DIM);
			return;
		}

		// 同上：count 是与 drawToggleRow / toggleBounds 共用的唯一口径
		final int count = Math.min(toggles.size(), TOGGLE_ROW_CAP);

		for (int i = 0; i < count; i++)
		{
			final GemArmorSetting setting = toggles.get(i);
			drawToggleRow(i, count, left, top, lang(setting.langKey, setting.name()), setting.isEnabled(stack), mouseX, mouseY);
		}
	}

	/**
	 * 第 index 个开关在当前页里的位置，返回 {x, y, w, h}（绝对坐标）。
	 * 两列的排法：先按列切块，col = index / rows（前一半左列、后一半右列），row = index % rows。
	 * 抽出来是因为绘制与点击必须用同一套坐标，否则会出现「看得见点不着」。
	 */
	private static int[] toggleBounds(int index, int count, int left, int top)
	{
		final boolean twoColumns = count > TOGGLE_SINGLE_COLUMN_MAX;

		if (!twoColumns)
			return new int[] { left + 10, top + TOGGLE_TOP + index * TOGGLE_PITCH, PANEL_W - 20, TOGGLE_H };

		final int rows = (count + TOGGLE_COLUMNS - 1) / TOGGLE_COLUMNS;
		final int column = index / rows;
		final int row = index % rows;
		final int columnWidth = PANEL_W / TOGGLE_COLUMNS;

		return new int[] {
			left + column * columnWidth + 4,
			top + TOGGLE_TOP + row * TOGGLE_PITCH,
			columnWidth - 8,
			TOGGLE_H
		};
	}

	/** 一行开关：左边标签、右边绿/红状态。两套设置项共用它，所以只收已经算好的标签与状态。 */
	private void drawToggleRow(int index, int count, int left, int top, String label, boolean on, int mouseX, int mouseY)
	{
		final int[] bounds = toggleBounds(index, count, left, top);
		final int x = bounds[0];
		final int y = bounds[1];
		final int w = bounds[2];
		final int h = bounds[3];
		final boolean hover = hovered(mouseX, mouseY, x, y, w, h);

		addHit(HIT_TOGGLE_BASE + index, x, y, w, h, true);
		Gui.drawRect(x, y, x + w, y + h, hover ? COLOR_BUTTON_HOVER : COLOR_BUTTON);
		frame(x, y, w, h, COLOR_FRAME);

		final String state = lang(on ? "pe.gem.enabled" : "pe.gem.disabled", on ? "ENABLED" : "DISABLED");
		final int stateWidth = fontRendererObj.getStringWidth(state);
		final int labelRoom = w - 10 - stateWidth;
		// 两列时列宽只有 104，"Full Damage Immunity" 约 120px：放不下就截断，全名留给悬浮提示
		final String shown = fontRendererObj.getStringWidth(label) > labelRoom
			? fontRendererObj.trimStringToWidth(label, Math.max(0, labelRoom - fontRendererObj.getStringWidth(TOGGLE_ELLIPSIS))) + TOGGLE_ELLIPSIS
			: label;

		drawString(fontRendererObj, shown, x + 5, y + (h - 8) / 2, COLOR_BODY);
		drawString(fontRendererObj, state, x + w - 5 - stateWidth, y + (h - 8) / 2, on ? COLOR_GOOD : COLOR_BAD);

		// 只在截断过时补全名：没截断时屏幕上已经是全名，再弹一层是噪音
		if (hover && !shown.equals(label))
			drawHoveringText(Collections.singletonList(label), mouseX, mouseY, fontRendererObj);
	}

	// ==================== 调参区 ====================

	private void drawTunePage(int left, int top, int centerX, ItemStack pieceStack, int mouseX, int mouseY)
	{
		if (isHeldTab())
		{
			drawHeldTunePage(left, top, centerX, pieceStack, mouseX, mouseY);
			return;
		}

		final List<GemArmorSetting> tunables = GemArmorSetting.tunablesForArmorSlot(PIECES[pieceIndex]);

		if (tunables.isEmpty())
		{
			drawCenteredString(fontRendererObj, lang("pe.gem.section.none", "Nothing here"), centerX, top + 80, COLOR_DIM);
			return;
		}

		if (tuneIndex >= tunables.size())
			tuneIndex = 0;

		final GemArmorSetting setting = tunables.get(tuneIndex);

		// 翻页
		final int navY = top + 56;
		addHit(HIT_PREV, left + 8, navY, NAV_SIZE, NAV_SIZE, tunables.size() > 1);
		addHit(HIT_NEXT, left + PANEL_W - 8 - NAV_SIZE, navY, NAV_SIZE, NAV_SIZE, tunables.size() > 1);
		drawSmallButton(HIT_PREV, "<", mouseX, mouseY);
		drawSmallButton(HIT_NEXT, ">", mouseX, mouseY);
		drawCenteredString(fontRendererObj, (tuneIndex + 1) + "/" + tunables.size(), centerX, top + 62, COLOR_DIM);

		drawCenteredString(fontRendererObj, lang(setting.langKey, setting.name()), centerX, top + 40, COLOR_BODY);

		switch (setting.type)
		{
			case VALUE:
				drawValueControl(top, centerX, setting, pieceStack, mouseX, mouseY);
				break;
			case UPGRADE:
				drawUpgradeControl(top, centerX, setting, pieceStack, mouseX, mouseY);
				break;
			case LIST:
				drawListControl(top, centerX, setting, pieceStack, mouseX, mouseY);
				break;
			default:
				break;
		}
	}

	private void drawValueControl(int top, int centerX, GemArmorSetting setting, ItemStack pieceStack, int mouseX, int mouseY)
	{
		fieldX = centerX - FIELD_W / 2;
		fieldY = top + 84;

		final boolean focusedHere = fieldFocused && !fieldIsTool && fieldSetting == setting.ordinal();
		addHit(HIT_FIELD, fieldX, fieldY, FIELD_W, FIELD_H, true);

		Gui.drawRect(fieldX, fieldY, fieldX + FIELD_W, fieldY + FIELD_H, focusedHere ? COLOR_FIELD_FOCUS : COLOR_FIELD);
		frame(fieldX, fieldY, FIELD_W, FIELD_H, focusedHere ? COLOR_FRAME_SELECTED : COLOR_FRAME);

		final String text = focusedHere ? fieldText : plain(setting, setting.getValue(pieceStack));

		if (focusedHere && fieldText.isEmpty())
		{
			// 聚焦且还没输入时，把当前值当占位符画成灰色，避免"在旧值后面接着打字"变成 1.001.37
			drawCenteredString(fontRendererObj, plain(setting, setting.getValue(pieceStack)), centerX, fieldY + 5, COLOR_DISABLED);
		}
		else
		{
			drawCenteredString(fontRendererObj, text, centerX, fieldY + 5, focusedHere ? COLOR_TEXT : COLOR_BODY);
		}

		// 闪烁光标：只在被聚焦时画
		if (focusedHere && (System.currentTimeMillis() / 500L) % 2L == 0L)
		{
			final int caretX = centerX + fontRendererObj.getStringWidth(text) / 2 + 1;
			Gui.drawRect(caretX, fieldY + 4, caretX + 1, fieldY + FIELD_H - 4, COLOR_CARET);
		}

		drawCenteredString(fontRendererObj, describe(setting, focusedHere && !fieldText.isEmpty() ? parse(fieldText, setting) : setting.getValue(pieceStack)),
			centerX, top + 108, COLOR_GOOD);
		drawCenteredString(fontRendererObj, lang("pe.gem.config.range", "Range %s ~ %s",
			plainNumber(setting.minValue()), plainNumber(setting.maxValue())), centerX, top + 122, COLOR_DIM);
		drawCenteredString(fontRendererObj, lang("pe.gem.config.value_hint", "Click the box, type a value, press Enter"),
			centerX, top + 134, COLOR_DIM);
	}

	private void drawUpgradeControl(int top, int centerX, GemArmorSetting setting, ItemStack pieceStack, int mouseX, int mouseY)
	{
		final int level = setting.getLevel(pieceStack);
		final double multiplier = GemArmorUpgrade.multiplier(level);
		final int rate = (int) Math.round(ProjectEConfig.gemArmorRfPerTick * multiplier);
		final boolean maxed = level >= setting.maxLevel();

		drawCenteredString(fontRendererObj, String.format(Locale.ROOT, "%s · x%.2f",
			lang("pe.gem.config.rf_level", "Lv %s", level), multiplier), centerX, top + 84, COLOR_TEXT);
		drawCenteredString(fontRendererObj, lang("pe.gem.config.rf_rate", "%s RF/t", rate), centerX, top + 98, COLOR_GOOD);

		final int rowY = top + 112;

		if (maxed)
		{
			addHit(HIT_ACTION, centerX - WIDE_W / 2, rowY, WIDE_W, WIDE_H, false);
			drawWideButton(HIT_ACTION, lang("pe.gem.config.maxed", "Fully upgraded"), mouseX, mouseY, COLOR_DISABLED);
			return;
		}

		final Item required = GemArmorUpgrade.requiredCollector(level);
		final boolean hasItem = hasItem(required);
		addHit(HIT_ACTION, centerX - WIDE_W / 2, rowY, WIDE_W, WIDE_H, true);
		drawWideButton(HIT_ACTION, lang("pe.gem.config.upgrade", "Upgrade"), mouseX, mouseY, hasItem ? COLOR_TEXT : COLOR_BAD);

		if (required != null)
			drawCenteredString(fontRendererObj, lang("pe.gem.config.upgrade_cost", "Costs 1x %s", new ItemStack(required).getDisplayName()),
				centerX, top + 136, hasItem ? COLOR_DIM : COLOR_BAD);
	}

	private void drawListControl(int top, int centerX, GemArmorSetting setting, ItemStack pieceStack, int mouseX, int mouseY)
	{
		final int selected = setting.getEffects(pieceStack).length;
		drawCenteredString(fontRendererObj, lang("pe.gem.cleanse.count", "Selected: %s", selected),
			centerX, top + 84, selected > 0 ? COLOR_GOOD : COLOR_DIM);

		addHit(HIT_ACTION, centerX - WIDE_W / 2, top + 104, WIDE_W, WIDE_H, true);
		drawWideButton(HIT_ACTION, lang("pe.gem.cleanse.open", "Choose effects..."), mouseX, mouseY, COLOR_TEXT);
	}

	// ==================== 调参区 · 手持物品 ====================

	/** 手持物品的调参区：第 1 页是模式页（可选项），其后每页一项 {@link ToolSetting} 里的 VALUE 项。 */
	private void drawHeldTunePage(int left, int top, int centerX, ItemStack held, int mouseX, int mouseY)
	{
		final List<ToolSetting> tunables = ToolSetting.tunablesFor(held);
		final boolean modePage = hasModePage(held);
		final int pageCount = (modePage ? 1 : 0) + tunables.size();

		if (pageCount == 0)
		{
			drawCenteredString(fontRendererObj, lang("pe.gem.section.none", "Nothing here"), centerX, top + 80, COLOR_DIM);
			return;
		}

		// 手持物品换了、模式数变了都会让页码越界，夹回第一页，别让 get() 抛出去
		if (tuneIndex < 0 || tuneIndex >= pageCount)
			tuneIndex = 0;

		final int navY = top + 56;
		final boolean multi = pageCount > 1;
		addHit(HIT_PREV, left + 8, navY, NAV_SIZE, NAV_SIZE, multi);
		addHit(HIT_NEXT, left + PANEL_W - 8 - NAV_SIZE, navY, NAV_SIZE, NAV_SIZE, multi);
		drawSmallButton(HIT_PREV, "<", mouseX, mouseY);
		drawSmallButton(HIT_NEXT, ">", mouseX, mouseY);
		drawCenteredString(fontRendererObj, (tuneIndex + 1) + "/" + pageCount, centerX, top + 62, COLOR_DIM);

		if (modePage && tuneIndex == 0)
		{
			drawModePage(top, centerX, held, mouseX, mouseY);
			return;
		}

		final int page = tuneIndex - (modePage ? 1 : 0);

		if (page < 0 || page >= tunables.size())
			return;

		drawToolValueControl(top, centerX, tunables.get(page), held, mouseX, mouseY);
	}

	/** 模式页：标题、当前模式名、{@code i+1/n}、两侧箭头。点箭头只发包，模式值由服务端写。 */
	private void drawModePage(int top, int centerX, ItemStack held, int mouseX, int mouseY)
	{
		final IModeSelectable sel = modeSelectable(held);

		if (sel == null)
			return;

		drawCenteredString(fontRendererObj, lang("pe.gem.section.mode", "Mode"), centerX, top + 40, COLOR_BODY);

		final int count = sel.getSelectableModeCount(held);
		int current = count > 0 ? sel.getSelectableMode(held) : 0;

		if (current < 0 || current >= count)
			current = 0;

		if (count > 0)
		{
			drawCenteredString(fontRendererObj, sel.getSelectableModeName(held, current), centerX, top + 80, COLOR_TEXT);
			drawCenteredString(fontRendererObj, (current + 1) + "/" + count, centerX, top + 94, COLOR_DIM);
		}

		// 模式少于两个就没有"上一个/下一个"可说：两个箭头画出来但点不动
		final boolean switchable = count > 1;
		final int arrowY = top + 76;
		addHit(HIT_MODE_PREV, centerX - 64, arrowY, NAV_SIZE, NAV_SIZE, switchable);
		addHit(HIT_MODE_NEXT, centerX + 64 - NAV_SIZE, arrowY, NAV_SIZE, NAV_SIZE, switchable);
		drawSmallButton(HIT_MODE_PREV, "<", mouseX, mouseY);
		drawSmallButton(HIT_MODE_NEXT, ">", mouseX, mouseY);

		drawCenteredString(fontRendererObj, lang("pe.gem.config.mode_hint", "Click < > to switch mode"),
			centerX, top + 126, COLOR_DIM);
	}

	/** 手持物品的一项数值：与护甲那套同形，只是显示格式与网络包换成 {@link ToolSetting} 的。 */
	private void drawToolValueControl(int top, int centerX, ToolSetting setting, ItemStack held, int mouseX, int mouseY)
	{
		// 这一行是这一页的名字（挖掘深度 / 湮灭范围 / 攻击范围……）。不画的话整页只剩一个孤零零的数字，
		// 玩家不知道自己在改什么。位置与翻页、模式页的标题同一处（top + 40），保持整个面板一致。
		drawCenteredString(fontRendererObj, lang(setting.langKey, setting.name()), centerX, top + 40, COLOR_BODY);

		fieldX = centerX - FIELD_W / 2;
		fieldY = top + 84;

		final boolean focusedHere = fieldFocused && fieldIsTool && fieldSetting == setting.ordinal();
		addHit(HIT_FIELD, fieldX, fieldY, FIELD_W, FIELD_H, true);

		Gui.drawRect(fieldX, fieldY, fieldX + FIELD_W, fieldY + FIELD_H, focusedHere ? COLOR_FIELD_FOCUS : COLOR_FIELD);
		frame(fieldX, fieldY, FIELD_W, FIELD_H, focusedHere ? COLOR_FRAME_SELECTED : COLOR_FRAME);

		final String text = focusedHere ? fieldText : toolPlain(setting, setting.getValue(held));

		if (focusedHere && fieldText.isEmpty())
		{
			// 聚焦且还没输入时把当前值当占位符画暗，避免"在旧值后面接着打字"变成 1.001.37
			drawCenteredString(fontRendererObj, toolPlain(setting, setting.getValue(held)), centerX, fieldY + 5, COLOR_DISABLED);
		}
		else
		{
			drawCenteredString(fontRendererObj, text, centerX, fieldY + 5, focusedHere ? COLOR_TEXT : COLOR_BODY);
		}

		if (focusedHere && (System.currentTimeMillis() / 500L) % 2L == 0L)
		{
			final int caretX = centerX + fontRendererObj.getStringWidth(text) / 2 + 1;
			Gui.drawRect(caretX, fieldY + 4, caretX + 1, fieldY + FIELD_H - 4, COLOR_CARET);
		}

		drawCenteredString(fontRendererObj, toolDescribe(setting, focusedHere && !fieldText.isEmpty() ? parseTool(fieldText, setting) : setting.getValue(held)),
			centerX, top + 108, COLOR_GOOD);
		drawCenteredString(fontRendererObj, lang("pe.gem.config.range", "Range %s ~ %s",
			toolPlain(setting, setting.minValue()), toolPlain(setting, setting.maxValue())), centerX, top + 122, COLOR_DIM);
		drawCenteredString(fontRendererObj, lang("pe.gem.config.value_hint", "Click the box, type a value, press Enter"),
			centerX, top + 134, COLOR_DIM);
	}

	// ==================== 输入 ====================

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button)
	{
		if (button != 0)
		{
			super.mouseClicked(mouseX, mouseY, button);
			return;
		}

		final int hit = hitAt(mouseX, mouseY);

		// 点空白处：先把输入框里的值提交掉
		if (hit != HIT_FIELD)
			commitField();

		if (hit >= HIT_TAB_BASE)
		{
			if (tabUsable(hit - HIT_TAB_BASE))
				switchTab(hit - HIT_TAB_BASE);

			return;
		}

		switch (hit)
		{
			case HIT_SECTION_TOGGLES:
				section = SECTION_TOGGLES;
				return;
			case HIT_SECTION_TUNES:
				section = SECTION_TUNES;
				return;
			case HIT_FIELD:
				focusField();
				return;
			default:
				break;
		}

		if (hit >= HIT_TOGGLE_BASE && hit < HIT_TAB_BASE)
		{
			clickToggle(hit - HIT_TOGGLE_BASE);
			return;
		}

		if (isHeldTab())
		{
			clickHeldTune(hit);
			return;
		}

		final List<GemArmorSetting> tunables = GemArmorSetting.tunablesForArmorSlot(PIECES[pieceIndex]);

		if (tunables.isEmpty())
			return;

		if (tuneIndex >= tunables.size())
			tuneIndex = 0;

		final GemArmorSetting setting = tunables.get(tuneIndex);

		switch (hit)
		{
			case HIT_PREV:
				tuneIndex = (tuneIndex + tunables.size() - 1) % tunables.size();
				clearField();
				return;
			case HIT_NEXT:
				tuneIndex = (tuneIndex + 1) % tunables.size();
				clearField();
				return;
			case HIT_ACTION:
				if (setting.type == GemArmorSetting.Type.LIST)
				{
					// 列表型不走网络包：勾选界面是纯客户端的，真正的写入由 GemConfigListPKT 逐项完成
					mc.displayGuiScreen(new GUIGemCleanse(this, setting));
					return;
				}

				send(setting, setting.type == GemArmorSetting.Type.UPGRADE ? 1 : 0);
				return;
			default:
				break;
		}

		super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	protected void keyTyped(char typedChar, int keyCode)
	{
		// 输入框聚焦时吃掉键盘：ESC 只退出编辑、回车提交，别让它们漏到 GuiScreen
		if (fieldFocused)
		{
			if (keyCode == Keyboard.KEY_ESCAPE)
			{
				clearField();
				return;
			}

			if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)
			{
				commitField();
				return;
			}

			if (keyCode == Keyboard.KEY_BACK)
			{
				if (!fieldText.isEmpty())
					fieldText = fieldText.substring(0, fieldText.length() - 1);
				return;
			}

			if (isNumericInput(typedChar))
			{
				if (fieldText.length() < 12)
					fieldText += typedChar;
				return;
			}

			// 其余按键（含左右翻页）在编辑时一律忽略，避免打字把页面翻走
			return;
		}

		final int tuneCount = Math.max(1, tunePageCount());

		if (keyCode == Keyboard.KEY_LEFT)
		{
			if (section == SECTION_TUNES)
			{
				tuneIndex = (tuneIndex + tuneCount - 1) % tuneCount;
				return;
			}
		}

		if (keyCode == Keyboard.KEY_RIGHT)
		{
			if (section == SECTION_TUNES)
			{
				tuneIndex = (tuneIndex + 1) % tuneCount;
				return;
			}
		}

		if (keyCode == Keyboard.KEY_TAB)
		{
			if (section == SECTION_TOGGLES && hasToggles())
				section = SECTION_TUNES;
			else if (hasToggles())
				section = SECTION_TOGGLES;

			return;
		}

		if (keyCode == Keyboard.KEY_UP)
		{
			cycleTab(-1);
			return;
		}

		if (keyCode == Keyboard.KEY_DOWN)
		{
			cycleTab(1);
			return;
		}

		super.keyTyped(typedChar, keyCode);
	}

	private static boolean isNumericInput(char typedChar)
	{
		return (typedChar >= '0' && typedChar <= '9') || typedChar == '.';
	}

	private void focusField()
	{
		if (isHeldTab())
		{
			final ItemStack held = heldStack();
			final List<ToolSetting> tunables = ToolSetting.tunablesFor(held);
			// 模式页没有输入框：页码先换算成"第几个 VALUE 项"，越界就是不接受点击
			final int page = tuneIndex - (hasModePage(held) ? 1 : 0);

			if (page < 0 || page >= tunables.size())
				return;

			final ToolSetting setting = tunables.get(page);

			if (setting.type != ToolSetting.Type.VALUE)
				return;

			fieldFocused = true;
			fieldSetting = setting.ordinal();
			fieldIsTool = true;
			fieldText = "";
			return;
		}

		final List<GemArmorSetting> tunables = GemArmorSetting.tunablesForArmorSlot(PIECES[pieceIndex]);

		if (tuneIndex >= tunables.size())
			return;

		final GemArmorSetting setting = tunables.get(tuneIndex);

		if (setting.type != GemArmorSetting.Type.VALUE)
			return;

		final ItemStack pieceStack = piece(PIECES[pieceIndex]);

		if (pieceStack == null)
			return;

		fieldFocused = true;
		fieldSetting = setting.ordinal();
		fieldIsTool = false;
		// 空着开始：当前值以占位符形式显示，第一次按键就是全新的数字
		fieldText = "";
	}

	/** 提交输入框：解析不了就丢弃，能解析就发包（范围由服务端夹取）。 */
	private void commitField()
	{
		if (!fieldFocused)
			return;

		final boolean tool = fieldIsTool;
		final int ordinal = fieldSetting;
		final String text = fieldText;
		clearField();

		if (text.isEmpty())
			return;

		final double value;

		try
		{
			value = Double.parseDouble(text);
		}
		catch (NumberFormatException ignored)
		{
			// 输入框只接受数字和小数点，这里基本进不来；真进不来就当作没改
			return;
		}

		if (tool)
		{
			final ToolSetting setting = ToolSetting.byIndex(ordinal);

			if (setting != null && setting.type == ToolSetting.Type.VALUE)
				PacketHandler.sendToServer(new ToolSettingValuePKT(setting.ordinal(), value));
		}
		else
		{
			final GemArmorSetting setting = GemArmorSetting.byIndex(ordinal);

			if (setting != null)
				PacketHandler.sendToServer(new GemConfigValuePKT(setting.ordinal(), value));
		}
	}

	private void clearField()
	{
		fieldFocused = false;
		fieldSetting = -1;
		fieldIsTool = false;
		fieldText = "";
	}

	/** 上下键翻页签：跳过不可用的页签（没穿的那几件、手持不可调的物品）。 */
	private void cycleTab(int step)
	{
		for (int n = 1; n <= TAB_COUNT; n++)
		{
			final int next = ((pieceIndex + step * n) % TAB_COUNT + TAB_COUNT) % TAB_COUNT;

			if (tabUsable(next))
			{
				switchTab(next);
				return;
			}
		}
	}

	private void switchTab(int index)
	{
		commitField();
		pieceIndex = index;
		tuneIndex = 0;
		section = hasToggles() ? SECTION_TOGGLES : SECTION_TUNES;
	}

	private void send(GemArmorSetting setting, int delta)
	{
		PacketHandler.sendToServer(new GemConfigPKT(setting.ordinal(), delta));
	}

	/**
	 * 点开关行：护甲发 {@code GemConfigPKT}，手持物品发 {@code ToolSettingPKT}（服务端再校验归属与类型）。
	 * 坐标不用在这里重算：命中矩形由 {@code drawToggleRow} 用 {@link #toggleBounds} 登记进 {@code hits}，
	 * 这里收到的 index 就是那一行的页内下标，与登记命中区时用的下标是同一个。
	 */
	private void clickToggle(int index)
	{
		if (isHeldTab())
		{
			final List<ToolSetting> toggles = ToolSetting.togglesFor(heldStack());

			if (index >= 0 && index < toggles.size())
				PacketHandler.sendToServer(new ToolSettingPKT(toggles.get(index).ordinal()));

			return;
		}

		final List<GemArmorSetting> toggles = GemArmorSetting.togglesForArmorSlot(PIECES[pieceIndex]);

		if (index >= 0 && index < toggles.size())
			send(toggles.get(index), 0);
	}

	/** 手持物品页签上的翻页与模式切换：只动本地页码 / 发模式包，写 NBT 全在服务端。 */
	private void clickHeldTune(int hit)
	{
		final ItemStack held = heldStack();
		final IModeSelectable sel = modeSelectable(held);
		// 页数必须与 drawHeldTunePage 用同一个判据（hasModePage，而不是"实现了 IModeSelectable"）：
		// 红物质拳剑的 numModes 是 0，它实现接口但不该有模式页，否则这里会多出一页、箭头点了没反应
		final int pageCount = (hasModePage(held) ? 1 : 0) + ToolSetting.tunablesFor(held).size();

		if (pageCount == 0)
			return;

		if (tuneIndex < 0 || tuneIndex >= pageCount)
			tuneIndex = 0;

		if (hit == HIT_PREV)
		{
			tuneIndex = (tuneIndex + pageCount - 1) % pageCount;
			clearField();
			return;
		}

		if (hit == HIT_NEXT)
		{
			tuneIndex = (tuneIndex + 1) % pageCount;
			clearField();
			return;
		}

		// 模式箭头只在"真有模式页"且停在第 1 页时才有意义
		if ((hit != HIT_MODE_PREV && hit != HIT_MODE_NEXT) || !hasModePage(held) || tuneIndex != 0)
			return;

		final int count = sel.getSelectableModeCount(held);

		if (count <= 0)
			return;

		int current = sel.getSelectableMode(held);

		if (current < 0 || current >= count)
			current = 0;

		final int next = hit == HIT_MODE_NEXT ? (current + 1) % count : (current + count - 1) % count;
		PacketHandler.sendToServer(new ToolModePKT(next));
	}

	// ==================== 命中与绘制工具 ====================

	private void clearHits()
	{
		for (int i = 0; i < hits.length; i++)
			hits[i] = null;
	}

	private void addHit(int id, int x, int y, int w, int h, boolean enabled)
	{
		if (id >= 0 && id < hits.length)
			hits[id] = new Hit(x, y, w, h, enabled);
	}

	private int hitAt(int mouseX, int mouseY)
	{
		for (int i = 0; i < hits.length; i++)
		{
			final Hit hit = hits[i];

			if (hit != null && hit.enabled && hovered(mouseX, mouseY, hit.x, hit.y, hit.w, hit.h))
				return i;
		}

		return HIT_NONE;
	}

	private void drawSmallButton(int id, String label, int mouseX, int mouseY)
	{
		final Hit hit = id >= 0 && id < hits.length ? hits[id] : null;

		if (hit == null)
			return;

		final boolean hover = hit.enabled && hovered(mouseX, mouseY, hit.x, hit.y, hit.w, hit.h);
		Gui.drawRect(hit.x, hit.y, hit.x + hit.w, hit.y + hit.h, hover ? COLOR_BUTTON_HOVER : COLOR_BUTTON);
		frame(hit.x, hit.y, hit.w, hit.h, COLOR_FRAME);
		drawCenteredString(fontRendererObj, label, hit.x + hit.w / 2, hit.y + (hit.h - 8) / 2,
			hit.enabled ? COLOR_TEXT : COLOR_DISABLED);
	}

	private void drawWideButton(int id, String label, int mouseX, int mouseY, int color)
	{
		final Hit hit = id >= 0 && id < hits.length ? hits[id] : null;

		if (hit == null)
			return;

		final boolean hover = hit.enabled && hovered(mouseX, mouseY, hit.x, hit.y, hit.w, hit.h);
		Gui.drawRect(hit.x, hit.y, hit.x + hit.w, hit.y + hit.h, hover ? COLOR_BUTTON_HOVER : COLOR_BUTTON);
		frame(hit.x, hit.y, hit.w, hit.h, COLOR_FRAME);
		drawCenteredString(fontRendererObj, label, hit.x + hit.w / 2, hit.y + (hit.h - 8) / 2, color);
	}

	private void frame(int x, int y, int w, int h, int color)
	{
		Gui.drawRect(x, y, x + w, y + 1, color);
		Gui.drawRect(x, y + h - 1, x + w, y + h, color);
		Gui.drawRect(x, y, x + 1, y + h, color);
		Gui.drawRect(x + w - 1, y, x + w, y + h, color);
	}

	// ==================== 数据读取 ====================

	private boolean hasToggles()
	{
		return toggleCount() > 0;
	}

	/** 当前页签的开关数：护甲读 {@link GemArmorSetting}，手持物品读 {@link ToolSetting}。 */
	private int toggleCount()
	{
		if (isHeldTab())
			return ToolSetting.togglesFor(heldStack()).size();

		return GemArmorSetting.togglesForArmorSlot(PIECES[pieceIndex]).size();
	}

	/** 当前页签的调参页数：手持物品在第一页多一张模式页。 */
	private int tunePageCount()
	{
		if (isHeldTab())
		{
			final ItemStack held = heldStack();
			return (hasModePage(held) ? 1 : 0) + ToolSetting.tunablesFor(held).size();
		}

		return GemArmorSetting.tunablesForArmorSlot(PIECES[pieceIndex]).size();
	}

	/** 选中的是第 5 个页签（手持物品）。 */
	private boolean isHeldTab()
	{
		return pieceIndex == TAB_HELD;
	}

	/** 页签对应的物品：护甲槽里的套装，或手持物品。 */
	private ItemStack tabStack(int tab)
	{
		return tab == TAB_HELD ? heldStack() : piece(PIECES[tab]);
	}

	/** 页签能不能点：护甲要穿着，手持物品要可调（有设置项或能选模式）。 */
	private boolean tabUsable(int tab)
	{
		return tab == TAB_HELD ? ToolSetting.isSupported(heldStack()) : piece(PIECES[tab]) != null;
	}

	/** 当前页签对应的物品。 */
	private ItemStack currentStack()
	{
		return tabStack(pieceIndex);
	}

	/** 手持物品必须每帧现读：换物品、丢物品、切槽位都发生在面板开着的时候。 */
	private ItemStack heldStack()
	{
		final EntityPlayer player = mc.thePlayer;
		return player == null ? null : player.getHeldItem();
	}

	/**
	 * 模式页只在「有得选」时才出现：0 或 1 个模式的物品（红物质拳剑把第二档改成开关之后就是 0 个）
	 * 不值得占一整页，否则会翻到一页上面写着 1/1、两个箭头还点不动。
	 */
	private static boolean hasModePage(ItemStack stack)
	{
		if (stack == null || !(stack.getItem() instanceof IModeSelectable))
			return false;

		return ((IModeSelectable) stack.getItem()).getSelectableModeCount(stack) > 1;
	}

	private static IModeSelectable modeSelectable(ItemStack stack)
	{
		return hasModePage(stack) ? (IModeSelectable) stack.getItem() : null;
	}

	/** 某个护甲槽上的宝石套装；不是宝石套装返回 null。 */
	private ItemStack piece(int armorSlot)
	{
		final EntityPlayer player = mc.thePlayer;

		if (player == null)
			return null;

		final ItemStack stack = player.getCurrentArmor(armorSlot);
		return stack != null && stack.getItem() instanceof GemArmorBase ? stack : null;
	}

	private int wornPieceCount()
	{
		int count = 0;

		for (int slot : PIECES)
			if (piece(slot) != null)
				count++;

		return count;
	}

	/** 背包里（含快捷栏）有没有这件道具，只用于按钮配色，真正的扣减在服务端。 */
	private boolean hasItem(Item item)
	{
		final EntityPlayer player = mc.thePlayer;

		if (item == null || player == null)
			return false;

		for (ItemStack stack : player.inventory.mainInventory)
			if (stack != null && stack.getItem() == item)
				return true;

		return false;
	}

	private static double parse(String text, GemArmorSetting setting)
	{
		try
		{
			return Double.parseDouble(text);
		}
		catch (NumberFormatException ignored)
		{
			return setting.defaultValue();
		}
	}

	/** 输入框里显示的纯数字。 */
	private static String plain(GemArmorSetting setting, double value)
	{
		return plainNumber(value);
	}

	private static String plainNumber(double value)
	{
		return String.format(Locale.ROOT, "%.2f", value);
	}

	private static double parseTool(String text, ToolSetting setting)
	{
		try
		{
			return Double.parseDouble(text);
		}
		catch (NumberFormatException ignored)
		{
			return setting.defaultValue();
		}
	}

	/** 手持物品输入框/范围里显示的纯数字：整数项不带小数，格数保留两位。 */
	private static String toolPlain(ToolSetting setting, double value)
	{
		return setting.unit == ToolSetting.Unit.INT ? String.format(Locale.ROOT, "%.0f", value)
			: String.format(Locale.ROOT, "%.2f", value);
	}

	/** 数值的带单位描述：格数补上单位，整数项就写整数。 */
	private static String toolDescribe(ToolSetting setting, double value)
	{
		switch (setting.unit)
		{
			case BLOCKS:
				return String.format(Locale.ROOT, "%.2f", value) + " " + lang("pe.gem.unit.blocks", "blocks");
			case INT:
			{
				final int rounded = (int) Math.round(value);
				final int span = setting.spanOf(rounded);

				// 宽度/高度存的是半宽 n，实际跨度 2n-1：换算结果必须写出来，否则"填 3 挖 5 格"永远像个 bug
				return span == rounded ? String.format(Locale.ROOT, "%.0f", value)
					: rounded + " (" + span + " " + lang("pe.gem.unit.blocks", "blocks") + ")";
			}
			default:
				return String.format(Locale.ROOT, "%.2f", value);
		}
	}

	/** 数值的带单位描述：倍率写成 x1.37，半径写成 4.2 格。 */
	private static String describe(GemArmorSetting setting, double value)
	{
		switch (setting.display)
		{
			case MULTIPLIER:
				return String.format(Locale.ROOT, "x%.2f", value);
			case BLOCKS:
				return String.format(Locale.ROOT, "%.2f", value) + " " + lang("pe.gem.unit.blocks", "blocks");
			default:
				return plainNumber(value);
		}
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

	private static final class Hit
	{
		final int x;
		final int y;
		final int w;
		final int h;
		final boolean enabled;

		Hit(int x, int y, int w, int h, boolean enabled)
		{
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.enabled = enabled;
		}
	}
}
