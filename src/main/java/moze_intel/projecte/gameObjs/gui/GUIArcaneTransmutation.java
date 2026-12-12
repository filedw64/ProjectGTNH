
package moze_intel.projecte.gameObjs.gui;

import moze_intel.projecte.PECore;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import moze_intel.projecte.gameObjs.container.arcane.PeArcaneSmelt;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotOutput;
import moze_intel.projecte.integration.NEI.NeiDraggedStack;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ArcaneMultiplierPKT;
import moze_intel.projecte.network.packets.ArcaneSmeltSearchPKT;
import moze_intel.projecte.network.packets.ArcaneStoragePagePKT;
import moze_intel.projecte.network.packets.ArcaneTabletButtonPKT;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.EMCHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public class GUIArcaneTransmutation extends GuiContainer {

	private static final ResourceLocation texture = new ResourceLocation(PECore.MODID.toLowerCase(), "textures/gui/arcane_transmutation_tablet.png");

	private static final int BTN_ROTATE = 0;
	private static final int BTN_BALANCE = 1;
	private static final int BTN_FOCUS = 2;
	private static final int BTN_CLEAR = 3;
	private static final int BTN_PREV = 4;
	private static final int BTN_NEXT = 5;
	private static final int BTN_SMELT_SEARCH = 6;
	// 存储区翻页：与上面那对「列表翻页」区分开，一对管检索结果、一对管存储页
	private static final int BTN_PAGE_PREV = 7;
	private static final int BTN_PAGE_NEXT = 8;

	// 存储区翻页控件所在的一行。原先挤在左栏 y=72 那块空白里，18x18 的热区正好盖住输出槽 (62,75)
	// 与合成箭头 (35,76)，3x3 产物点不到；窗口加高到 240 后底部空出 215..237 一整条，
	// 把这一行整体搬下去：热区 219..236，下边留 3px 给底边描边（237..239），
	// 上边离存储末行瓦片底边 215 还有 4px，纵向不再压任何控件。
	// x 保持原值：页码右对齐 34、两只按钮 55/75，整组靠右不越过右描边（92 < 94）。
	private static final int PAGE_ROW_Y = 219;
	private static final int PAGE_PREV_X = 55;
	private static final int PAGE_NEXT_X = 75;
	private static final int PAGE_TEXT_RIGHT = 34;

	// 窗口 217 -> 240 后贴图竖向不够用：主面板源图 v217..255 实测 alpha 全 0，左栏可见内容止于 v247，
	// 而 drawTexturedModalRect 传超过源高的 h 只会采到隔壁像素。所以两块面板都按
	// 「实体段 + 整数行平铺段 + 底边描边搬到最后」三段拼，贴图一个字节都不动。
	// 主面板：实体 v0..209（末行是列表末行格的下描边），平铺 v188..191（第 3/4 行格之间的纯大理石空行），
	// 底边描边 v214..216。左栏：下段实体 v130..244，平铺 v174..196（连续 23 行纯大理石、左右描边列齐全、
	// 无图标无格线），底边描边 v245..247。
	// 主面板竖向四段：v0..129 是搜索栏 + 转化网格；v130..213 是背包格图案（原槽位 135..209 的底图）；
	// v214..216 是底边描边。玩家背包槽整体下移 23px 之后，背包格图案必须同步下移，否则格子浮在空白上、
	// 底部留一条空边（用户实测报的就是这个）。所以 23px 的大理石补在「转化网格」与「背包格图案」之间的 v130 处。
	// 分段点必须落在「遗忘槽瓦片底(v131)」与「背包格顶框(v134)」之间 —— 取 v133。
	// 原来切在 v130 会把遗忘槽最下面两行划到下半段（被 23px 空档推走），实机表现为遗忘槽被切掉一点。
	private static final int MAIN_TOP_H = 133;
	private static final int MAIN_GAP_H = 23;
	private static final int MAIN_INV_V = 133;
	private static final int MAIN_INV_H = 81;
	private static final int MAIN_FILL_V = 188;
	private static final int MAIN_FILL_ROWS = 4;
	private static final int MAIN_EDGE_V = 214;
	private static final int LEFT_LOWER_H = 115;
	private static final int LEFT_FILL_V = 174;
	private static final int LEFT_FILL_H = 23;
	private static final int LEFT_EDGE_V = 245;
	// 两块面板共用的新底边：237..239 是描边，240 是窗口底
	private static final int PANEL_EDGE_Y = 237;
	private static final int PANEL_EDGE_H = 3;

	// 槽背景精灵：18x18，就是贴图里左栏 3x3 合成格用的那一块（描边起于 (195,38)，节距 18，内凹 16x16 在 +1）。
	// 左栏下半部分在贴图上是空白大理石，只能逐格 blit 这块现成的精灵，不许新增贴图。
	private static final int SLOT_SPRITE_U = 195;
	private static final int SLOT_SPRITE_V = 38;
	private static final int SLOT_SPRITE_SIZE = 18;

	// 左栏加宽 18px 用的平铺段：源 u 249..251（面板内 sx 69..71），面板里唯一一段纯大理石列区
	// （sx 4..12 是烘焙的按钮图标、15..68 是三格合成格、73..75 是右边框）。
	// 首尾列 251 与 249 的差（均值 2.29 / 最大 11）与相邻列的自然差（均值 1.85~2.11 / 最大 10）同量级，接缝看不出。
	private static final int MARBLE_TILE_U = 249;
	private static final int MARBLE_TILE_W = 3;

	// 两个倍率框：主面板里「圆形转化网格之下、玩家背包第一排之上」那条空白带（主面板内坐标 y 132..156）。
	// 网格最低的槽（输出槽 21）底边 132、背包第一排顶边 158，带子里没有任何槽与控件；
	// 标签画在框正上方（134..141，字高 8），框 143..154（高 12）：
	// 上面离最低的输出槽（槽 21，底边 132）留 2px、下面离背包第一排（顶边 158）留 3px，两头都不贴。
	// 横向与搜索框同一条基线：左边缘主面板内 7（屏幕 guiLeft+101）、右边缘 167（guiLeft+261），
	// 中间 55..59 留 4px 缝，两个框不可能互相压住。
	private static final int MAIN_PANEL_X = 94;
	private static final int MULT_CRAFT_BOX_X = MAIN_PANEL_X + 7;
	private static final int MULT_CRAFT_BOX_W = 48;
	private static final int MULT_TRANSFER_BOX_X = MAIN_PANEL_X + 59;
	private static final int MULT_TRANSFER_BOX_W = 108;
	private static final int MULT_BOX_Y = 143;
	private static final int MULT_BOX_H = 12;
	private static final int MULT_LABEL_Y = 134;
	// 转移倍率的硬顶是 1000000（7 位）；再长只会被服务端夹回去，不如一开始就打不进去
	private static final int MULT_MAX_DIGITS = 7;
	private static final int MULT_LABEL_COLOR = 0xFFFFFF;

	private final ArcaneTransmutationContainer container;
	private GuiTextField textBoxFilter;
	private GuiTextField craftMultiplierBox;
	private GuiTextField transferMultiplierBox;
	private TabletButton prevButton;
	private TabletButton nextButton;
	private TabletButton pagePrevButton;
	private TabletButton pageNextButton;

	// 鼠标本帧落在哪个附属槽（熔炼/存储）；原版只在「槽里有物品」时才画物品 tooltip，用它判断那张 tooltip 是不是本界的槽
	private Slot hoveredExtraSlot;
	// 本帧已经画过的自绘 tooltip（防止在自己的调用里再追加一次提示）
	private boolean drawingOwnTooltip;
	// 熔炼产物与知识库索引都是按帧缓存：熔炉配方是逐条遍历的，知识库有几千条，逐格重查太浪费
	private final ItemStack[] smeltProducts = new ItemStack[ArcaneTransmutationContainer.SMELT_COUNT];
	private boolean smeltProductsCached;
	private Set<String> knowledgeCache;

	public GUIArcaneTransmutation(InventoryPlayer invPlayer, EntityPlayer player) {
		super(new ArcaneTransmutationContainer(invPlayer, player));
		this.container = (ArcaneTransmutationContainer) this.inventorySlots;
		this.xSize = 270;
		// 存储末行瓦片底边在 215，翻页控件搬到它下面（见 PAGE_ROW_Y），窗口因此加高 23px
		this.ySize = 240;
	}

	@Override
	public void initGui() {
		super.initGui();

		// 搜索框：使用绝对坐标。左栏加宽后主面板左边界从 guiLeft+76 挪到 guiLeft+94，
		// 主面板内的坐标一律 +18 才能跟着面板走（xSize 变大让 guiLeft 左移 9，两下一抵正是屏幕位置 +9）
		this.textBoxFilter = new GuiTextField(this.fontRendererObj, guiLeft + 101, guiTop + 6, 160, 12);
		this.textBoxFilter.setText(container.transmutationInventory.filter);
		this.textBoxFilter.setEnableBackgroundDrawing(false);
		this.textBoxFilter.setTextColor(0xFFFFFF);

		// 两个倍率框与搜索框同一种样式（不画自己的底色/描边，文字白），只吃数字。
		// 初值取服务端下发的镜像值，随后由 syncMultiplierBoxes 每 tick 回填权威值。
		this.craftMultiplierBox = new GuiTextField(this.fontRendererObj, guiLeft + MULT_CRAFT_BOX_X,
				guiTop + MULT_BOX_Y, MULT_CRAFT_BOX_W, MULT_BOX_H);
		this.transferMultiplierBox = new GuiTextField(this.fontRendererObj, guiLeft + MULT_TRANSFER_BOX_X,
				guiTop + MULT_BOX_Y, MULT_TRANSFER_BOX_W, MULT_BOX_H);
		for (GuiTextField box : new GuiTextField[] { craftMultiplierBox, transferMultiplierBox }) {
			box.setEnableBackgroundDrawing(false);
			box.setTextColor(0xFFFFFF);
			box.setMaxStringLength(MULT_MAX_DIGITS);
		}
		this.craftMultiplierBox.setText(Integer.toString(container.pe$craftMultiplier()));
		this.transferMultiplierBox.setText(Integer.toString(container.pe$transferMultiplier()));

		// 左侧功能键：9x9 精灵居中放在 11x10 热区里；纵向只比精灵多 1px，避免相邻热区互相重叠。
		// 左栏加宽后栏内控件整体 +9，图标本身是烘焙在贴图里的，也跟着 +9（见 drawLeftPanelSlice）
		buttonList.add(new TabletButton(BTN_ROTATE, guiLeft + 13, guiTop + 16, 11, 10, 234, 0, false,
				"pe.arcane_tablet.rotate", "pe.arcane_tablet.rotate.shift"));
		buttonList.add(new TabletButton(BTN_BALANCE, guiLeft + 13, guiTop + 26, 11, 10, 234, 0, false,
				"pe.arcane_tablet.balance", "pe.arcane_tablet.balance.shift"));
		buttonList.add(new TabletButton(BTN_FOCUS, guiLeft + 13, guiTop + 36, 11, 10, 234, 0, false,
				"pe.arcane_tablet.focus_search", null));
		buttonList.add(new TabletButton(BTN_CLEAR, guiLeft + 13, guiTop + 61, 11, 10, 234, 0, false,
				"pe.arcane_tablet.clear", null));
		// 检索按钮：左栏这块位置在贴图上没有图标，做成 72x10 的带文字宽按钮（x=11..83，仍在左栏内）。
		// 熔炼槽瓦片上沿在 105-1=104，热区 93..102，两者之间还空出 103 那一行
		buttonList.add(new TabletButton(BTN_SMELT_SEARCH, guiLeft + 11, guiTop + 93, 72, 10,
				"pe.arcane_tablet.smelt_search", "pe.arcane_tablet.smelt_search.tooltip"));

		// 翻页键：18x18 精灵与热区一致（主面板内坐标，随主面板 +18）
		this.prevButton = new TabletButton(BTN_PREV, guiLeft + 101, guiTop + 20, 18, 18, 196, 0, true,
				"pe.arcane_tablet.page_prev", null);
		this.nextButton = new TabletButton(BTN_NEXT, guiLeft + 245, guiTop + 20, 18, 18, 215, 0, true,
				"pe.arcane_tablet.page_next", null);
		buttonList.add(prevButton);
		buttonList.add(nextButton);

		// 存储区翻页：只有一页时两只都置灰（见 updatePageButtons），页码文字画在它们左边
		this.pagePrevButton = new TabletButton(BTN_PAGE_PREV, guiLeft + PAGE_PREV_X, guiTop + PAGE_ROW_Y, 18, 18, 196, 0, true,
				"pe.arcane_tablet.page_prev", null);
		this.pageNextButton = new TabletButton(BTN_PAGE_NEXT, guiLeft + PAGE_NEXT_X, guiTop + PAGE_ROW_Y, 18, 18, 215, 0, true,
				"pe.arcane_tablet.page_next", null);
		buttonList.add(pagePrevButton);
		buttonList.add(pageNextButton);

		updatePageButtons();
	}

	private static boolean isMouseOver(int mouseX, int mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	// 搜索框几何取字段现算：右键清空热区与悬停提示共用这一处，initGui 改坐标时不会留下两份数字互相漂移
	private boolean isOverSearchBox(int mouseX, int mouseY) {
		return isMouseOver(mouseX, mouseY, this.textBoxFilter.xPosition, this.textBoxFilter.yPosition,
				this.textBoxFilter.width, this.textBoxFilter.height);
	}

	@Override
	public void updateScreen() {
		super.updateScreen();
		this.textBoxFilter.updateCursorCounter();
		this.craftMultiplierBox.updateCursorCounter();
		this.transferMultiplierBox.updateCursorCounter();
		syncMultiplierBoxes();
	}

	@Override
	public void onGuiClosed() {
		super.onGuiClosed();
		container.transmutationInventory.learnFlag = 0;
		container.transmutationInventory.unlearnFlag = 0;
	}

	// NEI 用 ASM 把 GuiContainer.handleMouseClick 换成了自己的 GuiContainerManager.handleSlotClick，
	// 而 TransmutationContainer.slotClick 的 isCalledByNEI() 会凭这个调用栈认定是 NEI 操作并直接返回 null，
	// 导致客户端每次点击都被服务端判为事务不一致而回滚（点了没反应、关界面才生效）。
	// 这里与 GUITransmutation 保持一致，直接走 playerController.windowClick，绕开被替换的父类方法。
	@Override
	protected void handleMouseClick(Slot slotIn, int slotId, int clickedButton, int clickType) {
		if (slotIn instanceof SlotOutput && clickType == 4)
			return; // 禁止从输出槽位中丢弃物品

		if (slotIn != null)
			slotId = slotIn.slotNumber;

		this.mc.playerController.windowClick(this.inventorySlots.windowId, slotId, clickedButton, clickType, this.mc.thePlayer);
	}

	// 翻页可用性随页码/过滤结果变化，翻页、改过滤条件后都要重算
	// 存储区那两只按服务端下发的页数算：只有一页时都置灰（页数是服务端权威值，客户端不自己改）
	private void updatePageButtons() {
		if (prevButton != null)
			prevButton.enabled = container.transmutationInventory.searchpage > 0;
		if (nextButton != null)
			nextButton.enabled = container.transmutationInventory.hasNextPage();
		if (pagePrevButton != null)
			pagePrevButton.enabled = container.arcaneExtra.getPage() > 0;
		if (pageNextButton != null)
			pageNextButton.enabled = container.arcaneExtra.getPage() < container.arcaneExtra.getPages() - 1;
	}

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
		// 点击前哪个倍率框有焦点：焦点离开它的那一刻就是「失焦」，要提交一次（见 commitMultipliersOnBlur）
		int opened = focusedMultiplierBox();

		// 左键点搜索框：把光标上拖着的那件物品的名字填进来。真实物品在光标栈里，
		// NEI 拖出来的幽灵在 PanelWidget.draggedStack 上（详见 NeiDraggedStack），两条都要认。
		if (mouseButton == 0 && isOverSearchBox(mouseX, mouseY) && this.mc.thePlayer != null) {
			ItemStack held = this.mc.thePlayer.inventory.getItemStack();
			if (held == null) held = NeiDraggedStack.current();
			if (held != null && held.getItem() != null) {
				String name = held.getDisplayName();
				this.textBoxFilter.setText(name);
				this.textBoxFilter.setFocused(true);
				container.transmutationInventory.filter = name.toLowerCase();
				container.transmutationInventory.searchpage = 0;
				container.transmutationInventory.updateOutputs();
				updatePageButtons();
				commitMultipliersOnBlur(opened, true);
				return;
			}
		}

		// 搜索框：右键清空过滤条件并重新聚焦
		if (mouseButton == 1 && isOverSearchBox(mouseX, mouseY)) {
			this.textBoxFilter.setText("");
			this.textBoxFilter.setFocused(true);
			container.transmutationInventory.filter = "";
			container.transmutationInventory.searchpage = 0;
			container.transmutationInventory.updateOutputs();
			updatePageButtons();
			commitMultipliersOnBlur(opened, true);
			return;
		}

		super.mouseClicked(mouseX, mouseY, mouseButton);
		this.textBoxFilter.mouseClicked(mouseX, mouseY, mouseButton);
		// GuiTextField.mouseClicked 自己按命中判定设焦点：点在框外就是「失焦」，正好当提交时机
		this.craftMultiplierBox.mouseClicked(mouseX, mouseY, mouseButton);
		this.transferMultiplierBox.mouseClicked(mouseX, mouseY, mouseButton);
		commitMultipliersOnBlur(opened, false);
	}

	@Override
	protected void keyTyped(char c, int keyCode) {
		if (this.textBoxFilter.isFocused()) {
			// Enter 与 Esc 一样只退焦、不清空文本：玩家按回车是想收起输入态继续看结果，不是想丢掉刚敲的词
			if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_RETURN)
				this.textBoxFilter.setFocused(false);
			else {
				this.textBoxFilter.textboxKeyTyped(c, keyCode);
				container.transmutationInventory.filter = this.textBoxFilter.getText().toLowerCase();
				container.transmutationInventory.searchpage = 0;
				container.transmutationInventory.updateOutputs();
				updatePageButtons();
			}
		}
		else if (focusedMultiplierBox() >= 0) {
			GuiTextField box = multiplierBox(focusedMultiplierBox());
			// 回车与 Esc 都只退焦并提交：值这时才发给服务端，服务端 clamp 后回发权威值
			if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_RETURN) {
				box.setFocused(false);
				sendMultipliersIfChanged();
			}
			else {
				box.textboxKeyTyped(c, keyCode);
				keepDigitsOnly(box);
			}
		}
		else super.keyTyped(c, keyCode);
	}

	// --- 倍率框：焦点、提交、权威值回填 ---

	/** 有焦点的倍率框：0 = 合成倍率，1 = 转移倍率，-1 = 都没有。 */
	private int focusedMultiplierBox() {
		if (this.craftMultiplierBox != null && this.craftMultiplierBox.isFocused()) return 0;
		if (this.transferMultiplierBox != null && this.transferMultiplierBox.isFocused()) return 1;
		return -1;
	}

	private GuiTextField multiplierBox(int index) {
		return index == 0 ? this.craftMultiplierBox : this.transferMultiplierBox;
	}

	/** 焦点离开倍率框（点了别处、点了另一个框、或者搜索框接管了输入）就是失焦：那一刻提交一次。 */
	private void commitMultipliersOnBlur(int opened, boolean unfocusAll) {
		if (unfocusAll) {
			this.craftMultiplierBox.setFocused(false);
			this.transferMultiplierBox.setFocused(false);
		}
		if (opened >= 0 && focusedMultiplierBox() != opened) sendMultipliersIfChanged();
	}

	/**
	 * 只保留数字：GuiTextField 什么都收，非数字混进去会让服务端解析出 1，等于静默把倍率重置掉。
	 * setText 会把光标挪到末尾，所以只在真的剔掉了字符时才写回。
	 */
	private static void keepDigitsOnly(GuiTextField box) {
		String text = box.getText();
		if (text == null || text.isEmpty()) return;

		StringBuilder digits = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c >= '0' && c <= '9') digits.append(c);
		}
		if (digits.length() != text.length()) box.setText(digits.toString());
	}

	/** 空串按 1 处理：清空输入框不该等于「倍率 0」，服务端也把 <=0 夹成 1。 */
	private static int parseMultiplier(GuiTextField box) {
		String text = box.getText();
		if (text == null || text.isEmpty()) return 1;
		try {
			return Integer.parseInt(text);
		} catch (NumberFormatException e) {
			// 只吃数字 + 长度上限 7，理论到不了这里；读坏按 1 比按 0 稳（0 会被服务端夹成 1，语义一样但别指望它）
			return 1;
		}
	}

	/** 只发「我想设成多少」；clamp 与真正生效全在服务端，客户端等回发的权威值。 */
	private void sendMultipliersIfChanged() {
		int craft = parseMultiplier(this.craftMultiplierBox);
		int transfer = parseMultiplier(this.transferMultiplierBox);
		if (craft == container.pe$craftMultiplier() && transfer == container.pe$transferMultiplier()) return;
		PacketHandler.sendToServer(new ArcaneMultiplierPKT.Request(craft, transfer));
	}

	/** 服务端回发的权威值回填到框里；正在编辑的那个框不覆盖，否则打字打到一半会被刷掉。 */
	private void syncMultiplierBoxes() {
		syncMultiplierBox(this.craftMultiplierBox, container.pe$craftMultiplier());
		syncMultiplierBox(this.transferMultiplierBox, container.pe$transferMultiplier());
	}

	private static void syncMultiplierBox(GuiTextField box, int value) {
		if (box.isFocused()) return;
		String text = Integer.toString(value);
		if (!text.equals(box.getText())) box.setText(text);
	}

	@Override
	protected void actionPerformed(GuiButton button) {
		boolean isShift = GuiScreen.isShiftKeyDown();

		switch (button.id) {
			case BTN_ROTATE:
				PacketHandler.sendToServer(new ArcaneTabletButtonPKT(isShift ? 1 : 0));
				break;
			case BTN_BALANCE:
				PacketHandler.sendToServer(new ArcaneTabletButtonPKT(isShift ? 3 : 2));
				break;
			case BTN_FOCUS:
				this.textBoxFilter.setFocused(true);
				break;
			case BTN_CLEAR:
				PacketHandler.sendToServer(new ArcaneTabletButtonPKT(4));
				break;
			case BTN_PREV:
				container.transmutationInventory.searchpage--;
				container.transmutationInventory.updateOutputs();
				break;
			case BTN_NEXT:
				container.transmutationInventory.searchpage++;
				container.transmutationInventory.updateOutputs();
				break;
			case BTN_SMELT_SEARCH:
				// 4 个熔炼槽的内容走槽位同步，服务端读自己那份才是权威值，所以包里不带任何载荷
				PacketHandler.sendToServer(new ArcaneSmeltSearchPKT());
				break;
			case BTN_PAGE_PREV:
				// 只发请求，不自己改页码：页数与夹紧都以服务端为准（压缩可能刚把页数减掉）
				PacketHandler.sendToServer(new ArcaneStoragePagePKT.Request(container.arcaneExtra.getPage() - 1));
				break;
			case BTN_PAGE_NEXT:
				PacketHandler.sendToServer(new ArcaneStoragePagePKT.Request(container.arcaneExtra.getPage() + 1));
				break;
			default:
				break;
		}

		updatePageButtons();
	}

	@Override
	protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
		GL11.glColor4f(1F, 1F, 1F, 1F);
		this.mc.renderEngine.bindTexture(texture);

		// 画主体（主面板左边界 = 左栏右边 1+94）：贴图只到 v216，竖向按 实体/平铺/描边 三段拼
		drawMainPanelBody();
		// 画左侧 3x3 区域
		drawLeftPanelSlice(10, 32, 89);
		// 画左侧面板下半部分，同样三段拼：实体到 v244，中间平铺 23px，底边描边搬到最后
		drawLeftPanelSlice(99, 130, LEFT_LOWER_H);
		drawLeftPanelSlice(99 + LEFT_LOWER_H, LEFT_FILL_V, LEFT_FILL_H);
		drawLeftPanelSlice(PANEL_EDGE_Y, LEFT_EDGE_V, PANEL_EDGE_H);
		// 画合成箭头：栏内装饰，与合成格一起 +9
		this.drawTexturedModalRect(guiLeft + 35, guiTop + 76, 177, 19, 18, 12);

		// 熔炼槽与存储区的槽背景。坐标直接取容器里的槽位，别在 GUI 里再抄一遍数字：两处各写一份迟早漂移
		for (int i = 0; i < ArcaneTransmutationContainer.SMELT_COUNT; i++)
			drawSlotBackground(ArcaneTransmutationContainer.SMELT_START + i);
		for (int i = 0; i < ArcaneTransmutationContainer.STORAGE_COUNT; i++)
			drawSlotBackground(ArcaneTransmutationContainer.STORAGE_START + i);
	}

	/**
	 * 主面板竖向三段拼接：贴图 v217..255 是全透明，按 ySize 一次采到底会在底部拉一条 23px 的透明带
	 * 直接透出世界；非整数拉伸又只会采到隔壁像素。所以只做整数拼接：
	 * v0..209 实体段、v188..191 逐段重复补满 27px、v214..216 的底边描边搬到新底边 237..239。
	 * 两处接缝实测与自然相邻行同量级（209->188 mean 31.32 / 自然 31.77；191->188 mean 2.69 / 自然 1.81）。
	 */
	private void drawMainPanelBody() {
		// 上段：搜索栏 + 转化网格
		this.drawTexturedModalRect(guiLeft + 94, guiTop, 0, 0, 176, MAIN_TOP_H);
		// 中段：23px 大理石，正好等于玩家背包槽的下移量；平铺段取 v188..191 的纯大理石空行
		for (int y = 0; y < MAIN_GAP_H; y += MAIN_FILL_ROWS)
			this.drawTexturedModalRect(guiLeft + 94, guiTop + MAIN_TOP_H + y, 0, MAIN_FILL_V,
					176, Math.min(MAIN_FILL_ROWS, MAIN_GAP_H - y));
		// 下段：背包格图案原样搬到新位置（含底部的纯大理石行，一直到描边之前）
		this.drawTexturedModalRect(guiLeft + 94, guiTop + MAIN_TOP_H + MAIN_GAP_H, 0, MAIN_INV_V, 176, MAIN_INV_H);
		// 底边描边
		this.drawTexturedModalRect(guiLeft + 94, guiTop + PANEL_EDGE_Y, 0, MAIN_EDGE_V, 176, PANEL_EDGE_H);
	}

	/**
	 * 左栏一片背景。贴图源只有 76px 宽（180..255，右侧到边），没有 94px 的现成图；
	 * drawTexturedModalRect 传大于源宽的 w 只会采样到隔壁像素，Tessellator 非整数缩放又把像素拉歪，
	 * 所以只做整数拼接——边框与画面按源图搬，两段 9px 空档用平铺段补。面板内坐标（宽 94）：
	 * [0,3) 源 180..182 左边框（0b 描边 + 2px 亮边）；[3,12) 平铺段 x3 空白大理石；
	 * [12,82) 源 183..252 按钮图标带 + 3x3 合成格 + 右段大理石，整块 +9；
	 * [82,91) 平铺段 x3 空白大理石；[91,94) 源 253..255 右暗边 + 边框。
	 * 列数仍是 4 列：18px 一列，合成格/熔炼槽/存储区的槽位坐标由容器给出，这里只画底。
	 */
	private void drawLeftPanelSlice(int destY, int v, int height) {
		int x = guiLeft + 1;
		this.drawTexturedModalRect(x, guiTop + destY, 180, v, 3, height);
		drawMarbleFill(3, destY, v, height);
		this.drawTexturedModalRect(x + 12, guiTop + destY, 183, v, 70, height);
		drawMarbleFill(82, destY, v, height);
		this.drawTexturedModalRect(x + 91, guiTop + destY, 253, v, 3, height);
	}

	// 9px 空档 = 平铺段 MARBLE_TILE_W(3) 正好 3 份，无残余宽度，不需要截半段
	private void drawMarbleFill(int destX, int destY, int v, int height) {
		for (int i = 0; i < 3; i++)
			this.drawTexturedModalRect(guiLeft + 1 + destX + i * MARBLE_TILE_W, guiTop + destY,
					MARBLE_TILE_U, v, MARBLE_TILE_W, height);
	}

	private void drawSlotBackground(int slotIndex) {
		Slot slot = slotAt(slotIndex);
		if (slot == null) return;
		// 瓦片比凹槽大一圈：瓦片画在槽位 -1，物品（原版画在槽位）才正好落在 [196..211] 那 16px 凹槽里，
		// 与既有 3x3 合成格（槽位 17,17 / 瓦片 16,16）同一个关系
		this.drawTexturedModalRect(guiLeft + slot.xDisplayPosition - 1, guiTop + slot.yDisplayPosition - 1,
				SLOT_SPRITE_U, SLOT_SPRITE_V, SLOT_SPRITE_SIZE, SLOT_SPRITE_SIZE);
	}

	// Container.inventorySlots 是裸 List，取槽位只能走这个入口；顺带挡住越界（两边都按容器常量算，理论上一一对应）
	private Slot slotAt(int slotIndex) {
		List slots = this.inventorySlots.inventorySlots;
		return slotIndex >= 0 && slotIndex < slots.size() ? (Slot) slots.get(slotIndex) : null;
	}

	@Override
	protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
		double emc = container.transmutationInventory.emc;
		// 上了 1e6 就用科学计数法：EMC 动辄 1e30，照 Constants.EMC_FORMATTER 铺出来会占满整行、把搜索框挤掉
		String amount = Math.abs(emc) >= 1.0E6D ? String.format("%.2E", emc) : Constants.EMC_FORMATTER.format(emc);
		String text = StatCollector.translateToLocal("pe.emc.emc_tooltip_prefix") + " " + amount;
		int fontWidth = this.fontRendererObj.getStringWidth(text);
		this.fontRendererObj.drawString(text, 94 + (176 - fontWidth) / 2, -10, 0xFFFFFF);

		drawSmeltProducts();
		drawStoragePage();
		drawMultiplierLabels();
	}

	/**
	 * 两个倍率框的标签，画在框正上方（y=134，字高 8，与框 143 之间留 2px）。
	 * 只有文字，不加底色/描边/彩色：标签左对齐自己的框，最长的英文标签也装得进框宽
	 * （合成 48px 装 "Craft x"、转移 108px 装 "Transfer x"），所以两个标签的矩形也被各自的框宽吃住。
	 */
	private void drawMultiplierLabels() {
		this.fontRendererObj.drawString(StatCollector.translateToLocal("pe.arcane_tablet.multiplier_craft"),
				MULT_CRAFT_BOX_X, MULT_LABEL_Y, MULT_LABEL_COLOR);
		this.fontRendererObj.drawString(StatCollector.translateToLocal("pe.arcane_tablet.multiplier_transfer"),
				MULT_TRANSFER_BOX_X, MULT_LABEL_Y, MULT_LABEL_COLOR);
	}

	/**
	 * 存储区页码：右对齐到 x=34（合成箭头左边那一小块），翻页按钮全在 x=55 之后，两者不会叠字。
	 * 只有一页时整行灰掉 —— 与两只按钮的置灰同步，玩家一眼能看出「没有第 2 页」。
	 */
	private void drawStoragePage() {
		int pages = container.arcaneExtra.getPages();
		String text = (container.arcaneExtra.getPage() + 1) + "/" + pages;
		int x = PAGE_TEXT_RIGHT - this.fontRendererObj.getStringWidth(text);
		this.fontRendererObj.drawString(text, x, PAGE_ROW_Y + 5, pages > 1 ? 0xFFFFFF : 0xA0A0A0);
	}

	/**
	 * 产物预览：左栏没有多余的一行，8x8 的半透明小图标叠在熔炼槽右上角；没有配方就不画。
	 */
	private void drawSmeltProducts() {
		for (int i = 0; i < this.smeltProducts.length; i++) {
			ItemStack product = smeltProduct(i);
			if (product == null) continue;

			Slot slot = slotAt(ArcaneTransmutationContainer.SMELT_START + i);
			if (slot == null) continue;

			// renderItemIntoGUI 会把颜色（含 alpha）重置成 1，只能临时关掉它自己的着色才留得住半透明
			boolean renderWithColor = itemRender.renderWithColor;
			itemRender.renderWithColor = false;

			GL11.glPushMatrix();
			GL11.glEnable(GL11.GL_BLEND);
			GL11.glColor4f(1F, 1F, 1F, 0.55F);
			GL11.glTranslatef(slot.xDisplayPosition + 8, slot.yDisplayPosition, 0F);
			GL11.glScalef(0.5F, 0.5F, 1F);
			RenderHelper.enableGUIStandardItemLighting();
			itemRender.renderItemAndEffectIntoGUI(this.fontRendererObj, this.mc.getTextureManager(), product, 0, 0);
			RenderHelper.disableStandardItemLighting();
			GL11.glColor4f(1F, 1F, 1F, 1F);
			GL11.glDisable(GL11.GL_BLEND);
			GL11.glPopMatrix();

			itemRender.renderWithColor = renderWithColor;
		}
	}

	@Override
	public void drawScreen(int mouseX, int mouseY, float partialTicks) {
		// 按帧失效：槽内容与知识库都可能在上一次点击里变过，缓存跨帧就等于显示上一帧的世界
		this.smeltProductsCached = false;
		this.knowledgeCache = null;
		this.hoveredExtraSlot = findExtraSlot(mouseX, mouseY);
		// 页码与页数由服务端包随时改，按钮的置灰状态必须每帧重算，否则压缩之后箭头还亮着
		updatePageButtons();

		super.drawScreen(mouseX, mouseY, partialTicks);

		this.textBoxFilter.drawTextBox();
		this.craftMultiplierBox.drawTextBox();
		this.transferMultiplierBox.drawTextBox();

		for (int i = 0; i < buttonList.size(); i++) {
			Object entry = buttonList.get(i);
			if (!(entry instanceof TabletButton))
				continue;

			TabletButton button = (TabletButton) entry;
			if (!button.isHovered(mouseX, mouseY))
				continue;

			List<String> tooltip = new ArrayList<String>();
			tooltip.add(StatCollector.translateToLocal(button.getTooltipKey()));
			this.drawHoveringText(tooltip, mouseX, mouseY, this.fontRendererObj);
			break;
		}

		drawHoveredSlotHint(mouseX, mouseY);
	}

	/**
	 * 熔炼槽 / 存储区的悬停提示。槽里有物品时原版已经画了物品 tooltip，那句提示在 drawHoveringText 里
	 * 追加到同一块面板末尾；空格子（以及鼠标上抓着东西）原版什么都不画，才在这里自己画一块。
	 */
	private void drawHoveredSlotHint(int mouseX, int mouseY) {
		if (this.hoveredExtraSlot == null) return;
		if (this.hoveredExtraSlot.getHasStack() && this.mc.thePlayer.inventory.getItemStack() == null) return;

		String hint = slotHint(this.hoveredExtraSlot);
		if (hint == null) return;

		this.drawingOwnTooltip = true;
		this.drawHoveringText(Collections.singletonList(hint), mouseX, mouseY, this.fontRendererObj);
		this.drawingOwnTooltip = false;
	}

	/**
	 * 原版对「鼠标下的槽里有物品」只画物品 tooltip，这里把本界的提示并成同一块面板的最后一行：
	 * 自己再画一块会叠在同一个位置上互相盖住。
	 */
	@Override
	protected void drawHoveringText(List<String> textLines, int x, int y, FontRenderer font) {
		if (!this.drawingOwnTooltip && this.hoveredExtraSlot != null && this.hoveredExtraSlot.getHasStack()) {
			String hint = slotHint(this.hoveredExtraSlot);
			if (hint != null) {
				List<String> merged = new ArrayList<String>(textLines);
				merged.add(hint);
				super.drawHoveringText(merged, x, y, font);
				return;
			}
		}
		super.drawHoveringText(textLines, x, y, font);
	}

	/**
	 * 鼠标下的熔炼/存储槽；命中范围与原版 GuiContainer 一致（槽位显示区 16x16）。
	 */
	private Slot findExtraSlot(int mouseX, int mouseY) {
		int end = ArcaneTransmutationContainer.STORAGE_START + ArcaneTransmutationContainer.STORAGE_COUNT;
		for (int i = ArcaneTransmutationContainer.SMELT_START; i < end; i++) {
			Slot slot = slotAt(i);
			if (slot != null && isMouseOver(mouseX, mouseY, guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition, 16, 16))
				return slot;
		}
		return null;
	}

	private String slotHint(Slot slot) {
		int index = slot.slotNumber;
		if (index >= ArcaneTransmutationContainer.SMELT_START
				&& index < ArcaneTransmutationContainer.SMELT_START + ArcaneTransmutationContainer.SMELT_COUNT)
			return smeltHint(index - ArcaneTransmutationContainer.SMELT_START);
		if (index >= ArcaneTransmutationContainer.STORAGE_START
				&& index < ArcaneTransmutationContainer.STORAGE_START + ArcaneTransmutationContainer.STORAGE_COUNT)
			return StatCollector.translateToLocal("pe.arcane_tablet.storage.hint");
		return null;
	}

	/**
	 * 熔炼槽的四态提示。判定口径直接复用容器里的静态方法，和服务端 pe$search 用的是同一套相等语义，
	 * 否则客户端显示「将学会」、服务端却当成已学过跳过。
	 */
	private String smeltHint(int meltIndex) {
		ItemStack product = smeltProduct(meltIndex);
		if (product == null)
			return StatCollector.translateToLocal("pe.arcane_tablet.smelt.no_recipe");
		if (!EMCHelper.doesItemHaveEmc(product) || EMCHelper.getEmcValue(product) <= 0)
			return StatCollector.translateToLocal("pe.arcane_tablet.smelt.no_emc");
		if (ArcaneTransmutationContainer.isCreatableFromEmc(knowledgeIndex(), product))
			return StatCollector.translateToLocal("pe.arcane_tablet.smelt.learned");
		return StatCollector.translateToLocalFormatted("pe.arcane_tablet.smelt.learnable", product.getDisplayName());
	}

	private ItemStack smeltProduct(int meltIndex) {
		if (!this.smeltProductsCached) {
			for (int i = 0; i < this.smeltProducts.length; i++)
				this.smeltProducts[i] = PeArcaneSmelt.pe$furnaceResult(this.container.arcaneExtra.getStackInSlot(i));
			this.smeltProductsCached = true;
		}
		return this.smeltProducts[meltIndex];
	}

	private Set<String> knowledgeIndex() {
		if (this.knowledgeCache == null)
			this.knowledgeCache = ArcaneTransmutationContainer.knowledgeIndexOf(this.mc.thePlayer);
		return this.knowledgeCache;
	}

	/**
	 * 平板按钮：只负责在鼠标悬停/不可用时画出对应的精灵，图标本身是画在面板贴图里的。
	 * 文字模式（labelKey != null）不画精灵：左栏留给它的位置在贴图上没有烘好的图标，(234,0) 只是一小块高亮框，
	 * 按精灵画等于控件不可见，所以改为常驻文字标签 + 悬停亮边。
	 */
	private class TabletButton extends GuiButton {

		private final int u;
		private final int v;
		private final int spriteWidth;
		private final int spriteHeight;
		private final String tooltipKey;
		private final String shiftTooltipKey;
		private final String labelKey;

		TabletButton(int id, int x, int y, int width, int height, int u, int v, boolean fullSprite, String tooltipKey, String shiftTooltipKey) {
			this(id, x, y, width, height, u, v, fullSprite, tooltipKey, shiftTooltipKey, null);
		}

		/**
		 * 文字模式：热区里常驻画一条语言键，超宽就裁尾巴（左栏最宽只到 x=95，英文标签本来就装不下）。
		 */
		TabletButton(int id, int x, int y, int width, int height, String labelKey, String tooltipKey) {
			this(id, x, y, width, height, 0, 0, false, tooltipKey, null, labelKey);
		}

		private TabletButton(int id, int x, int y, int width, int height, int u, int v, boolean fullSprite,
				String tooltipKey, String shiftTooltipKey, String labelKey) {
			super(id, x, y, width, height, "");
			this.u = u;
			this.v = v;
			this.spriteWidth = fullSprite ? 18 : 9;
			this.spriteHeight = fullSprite ? 18 : 9;
			this.tooltipKey = tooltipKey;
			this.shiftTooltipKey = shiftTooltipKey;
			this.labelKey = labelKey;
		}

		@Override
		public void drawButton(Minecraft mc, int mouseX, int mouseY) {
			if (!this.visible)
				return;

			if (this.labelKey != null) {
				drawLabelButton(mouseX, mouseY);
				return;
			}

			mc.renderEngine.bindTexture(texture);

			int spriteX = this.xPosition + (this.width - this.spriteWidth) / 2;
			int spriteY = this.yPosition + (this.height - this.spriteHeight) / 2;

			if (!this.enabled) {
				GL11.glColor4f(0.4F, 0.4F, 0.4F, 1F);
				this.drawTexturedModalRect(spriteX, spriteY, this.u, this.v, this.spriteWidth, this.spriteHeight);
				GL11.glColor4f(1F, 1F, 1F, 1F);
			}
			else if (isHovered(mouseX, mouseY)) {
				int offset = Mouse.isButtonDown(0) ? 1 : 0;
				this.drawTexturedModalRect(spriteX + offset, spriteY + offset, this.u, this.v, this.spriteWidth, this.spriteHeight);
			}
		}

		// 文字按钮：标签常驻居中（左右各留 2px），悬停时画一圈 1px 亮边代替精灵高亮
		private void drawLabelButton(int mouseX, int mouseY) {
			String label = fontRendererObj.trimStringToWidth(StatCollector.translateToLocal(this.labelKey), this.width - 4);
			int textX = this.xPosition + (this.width - fontRendererObj.getStringWidth(label)) / 2;
			int textY = this.yPosition + (this.height - fontRendererObj.FONT_HEIGHT) / 2;
			fontRendererObj.drawStringWithShadow(label, textX, textY, this.enabled ? 0xFFFFFF : 0xA0A0A0);

			if (!this.enabled || !isHovered(mouseX, mouseY))
				return;

			int x1 = this.xPosition, y1 = this.yPosition;
			int x2 = x1 + this.width, y2 = y1 + this.height;
			drawRect(x1, y1, x2, y1 + 1, 0x80FFFFFF);
			drawRect(x1, y2 - 1, x2, y2, 0x80FFFFFF);
			drawRect(x1, y1 + 1, x1 + 1, y2 - 1, 0x80FFFFFF);
			drawRect(x2 - 1, y1 + 1, x2, y2 - 1, 0x80FFFFFF);
			// drawRect 会按颜色改 glColor，画完恢复，别把后面画的文字染色
			GL11.glColor4f(1F, 1F, 1F, 1F);
		}

		boolean isHovered(int mouseX, int mouseY) {
			return isMouseOver(mouseX, mouseY, this.xPosition, this.yPosition, this.width, this.height);
		}

		String getTooltipKey() {
			return GuiScreen.isShiftKeyDown() && this.shiftTooltipKey != null ? this.shiftTooltipKey : this.tooltipKey;
		}
	}
}
