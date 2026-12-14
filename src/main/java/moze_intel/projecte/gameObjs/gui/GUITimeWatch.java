package moze_intel.projecte.gameObjs.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchBindings;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchContainer;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchEnergy;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPlayerData;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchTemporal;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.TimeWatchActionPKT;
import moze_intel.projecte.network.packets.TimeWatchSyncPKT;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.PEKeybind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import moze_intel.projecte.utils.PeTargetNav;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 时间洪流怀表的面板：<b>一个 GuiScreen，四个页签</b>。
 * <ul>
 *   <li>页 0 世界时间：五态按钮 + 跳转子菜单（无绑定表）；</li>
 *   <li>页 1 Tile 加速：原有全部控件（倍率框、极限、移除、汲取、预算、熔断行）；</li>
 *   <li>页 2 AE 加速：占位（一条「待实现」说明）+ 复用绑定表；</li>
 *   <li>页 3 临时加速：六格时长档 + 生效中的目标列表。</li>
 * </ul>
 * 页签序号与 {@link TimeWatchBindings#MODE_WORLD}..{@code MODE_TEMP} 完全一致，也与物品 damage 一致：
 * 所以「翻开哪一页」「物品是哪个模式」「绑定归哪张表」是同一个数字，不存在三套编号要互相翻译。
 * <p>
 * 数据只读服务端下发的静态快照（{@link TimeWatchSyncPKT}），面板本身只发包，不自己改 NBT / 玩家数据。
 * 唯一的例外是「时长档选择」：它是纯客户端的 UI 选择（静态度，关掉面板再开还在），点选时同时把服务端那份
 * 同步过去，应用时以服务端那份为准。
 */
@SideOnly(Side.CLIENT)
public class GUITimeWatch extends GuiScreen {

	private static final int ROW_HEIGHT = 20;
	private static final int ROW_GAP = 4;
	/** [汲取] 开关那一行的第二条：高 12，紧贴在 ROW_HEIGHT 下面 */
	private static final int SIPHON_HEIGHT = 12;
	private static final int ROW_STEP = ROW_HEIGHT + SIPHON_HEIGHT + ROW_GAP;
	private static final int HEADER_HEIGHT = 14;
	/** 倍率显示 / 编辑区的宽度：与原来「步进组」占的 68px 对齐留 4px 缝，右接「极限」列 */
	private static final int EDIT_BOX_WIDTH = 64;
	/** 倍率框最多 3 位：256 是上限，4 位只可能是玩家手滑 */
	private static final int SPEED_MAX_DIGITS = 3;
	/** 预算框最多 2 位：上限 10 ms，3 位一定是手滑 */
	private static final int BUDGET_MAX_DIGITS = 2;
	/** 行内文字的纵向偏移：本文件所有行文本都画在 y+6 */
	private static final int ROW_TEXT_Y = 6;
	/**
	 * 框只有字高 8，不是行高：GuiTextField 关掉底色后把文字画在 {@code yPosition} 那一行、不再自己
	 * 按 height 居中，框高取行高数字就会比左边的机器名低 6px。点击命中仍按整行算（见 inEditBox）。
	 */
	private static final int EDIT_BOX_HEIGHT = 8;
	private static final int EXTREME_WIDTH = 30;
	private static final int REMOVE_WIDTH = 62;
	private static final int REMOVE_HEIGHT = 14;
	private static final int SIPHON_WIDTH = 62;
	private static final int PANEL_MAX_WIDTH = 360;
	private static final int BAR_HEIGHT = 4;
	private static final int COORD_WIDTH = 120;

	// ---------------------------------------------------------------- 版式：标题 + 页签 + 四页

	private static final int TITLE_Y = 3;
	private static final int TAB_Y = 13;
	private static final int TAB_HEIGHT = 14;
	/** 页签之间与页签左右的缝 */
	private static final int TAB_GAP = 2;
	/**
	 * 页签栏插在标题与内容之间，所以内容整体比原来下移了 4px（ENERGY_Y 28 -> 32）。
	 * 往上只让出这 4px 是刻意的：{@code LIST_TOP} 必须原地不动，否则绑定列表会少一行。
	 */
	private static final int ENERGY_Y = 32;
	private static final int GLOBAL_Y = 52;
	/** 普通方块加速的预算行（规格 21.4） */
	private static final int BUDGET_Y = 76;
	/** 熔断状态行：正常 / 加速已暂停（规格 21.6 动作 2） */
	private static final int STATUS_Y = 100;
	private static final int LIST_TOP = 122;
	private static final int BOTTOM_MARGIN = 26;

	/** 世界时间页第一排：停止 + 四个效果态（顺序与 TimeWatchTemporal.WORLD_OFF..WORLD_FAST 一致） */
	private static final int WORLD_STATE_COUNT = TimeWatchTemporal.WORLD_MODE_COUNT;
	/** 世界时间页第二排：四个跳转目标 */
	private static final int WORLD_JUMP_COUNT = TimeWatchTemporal.JUMP_COUNT;
	private static final int BUTTON_GAP = 4;

	private static final int HIT_NONE = 0;
	/** 倍率显示区：点它就是「在这一行进入编辑」 */
	private static final int HIT_SPEED = 1;
	/** 预算行同一块位置上只有一个动作：切到下一档 */
	private static final int HIT_BUDGET = 2;
	private static final int HIT_REMOVE = 3;
	private static final int HIT_EXTREME = 4;
	/** [汲取] 开关（每行一个，独立于上面的四个控件） */
	private static final int HIT_SIPHON = 5;
	/** 页签：hoverIndex 记得是第几个页签 */
	private static final int HIT_TAB = 6;
	/** 世界时间页的五态按钮：hoverIndex 记得是哪个状态 */
	private static final int HIT_WORLD_STATE = 7;
	/** 世界时间页的跳转按钮：hoverIndex 记得是哪个目标 */
	private static final int HIT_WORLD_JUMP = 8;
	/** 临时加速页的时长格：hoverIndex 记得是第几档 */
	private static final int HIT_TEMP_TIER = 9;
	/** 槽位：hoverIndex 记得是 0 电池槽 / 1 燃料槽 */
	private static final int HIT_SLOT = 10;
	/** 加速方式下拉的按钮本体（每行第二个控件列，位于 [汲取] 那条线的右端） */
	private static final int HIT_ACCEL = 11;
	/** 加速方式下拉展开后的三选一列表项：hoverIndex 记得是 0/1/2（= TimeWatchBindings.ACCEL_*） */
	private static final int HIT_ACCEL_ITEM = 12;

	/** 槽位方框边长（16 的物品图标 + 1px 边框各一条） */
	private static final int SLOT_BOX = 18;
	/** 两个槽位之间的缝 */
	private static final int SLOT_GAP = 6;
	/**
	 * 额度行右侧给「EMC 缓存」留的宽度：那行左半是额度、右半是蒸汽，缓存只在进度条那一条
	 * 的右端（见 {@link #drawEmcCacheRow(int)}），所以进度条要主动缩短，不能画到缓存文字底下。
	 */
	private static final int CACHE_RESERVE = 136;
	/**
	 * 「无限」两个字逐字符上色的色环。1.7.10 没有渐变字，只能逐字 {@code drawString}；
	 * 色环是常量表，逐字偏移在文案变化时算一次就存下来（每帧重算就等于每帧 new 一堆对象）。
	 */
	private static final int[] RAINBOW = {
		0xFFFF5555, 0xFFFFAA00, 0xFFFFFF55, 0xFF55FF55,
		0xFF55FFFF, 0xFF5555FF, 0xFFAA55FF, 0xFFFF55FF
	};

	private static final int HOVER_NONE = -2;
	private static final int HOVER_GLOBAL = -1;
	private static final int HOVER_BUDGET = -3;
	/** 临时加速页那个倍率输入框的编辑目标（与 HOVER_GLOBAL / HOVER_BUDGET 同一套「负数是虚拟行」的约定） */
	private static final int HOVER_TEMP_RATE = -4;
	/** 加速方式下拉那一列：它是「每行第二个控件列」，不是虚拟行 */
	private static final int HOVER_ACCEL = -5;
	/** 框没有编辑目标。取 Integer.MIN_VALUE，不可能和绑定下标或上面几个 HOVER_* 撞上 */
	private static final int EDIT_BOX_NONE = Integer.MIN_VALUE;

	/** 聚焦边框与悬停底色：沿用原来按钮的蓝，玩家一眼认出「这里能点」 */
	private static final int COLOR_FOCUS = 0xAA00AAFF;
	private static final int COLOR_SPEED_HOVER = 0x6600AAFF;

	/**
	 * 临时加速页选中的时长档。<b>纯客户端选择</b>：面板打开/关闭、切页、换维度都保留，
	 * 点选时同时把服务端那份同步过去（应用时以服务端那份为准，见 {@code TimeWatch.applyTempBoost}）。
	 */
	private static int selectedTempTier = 0;

	/**
	 * 一行要么是分区小标题（bindingIndex < 0），要么是一条绑定。
	 */
	private static final class Row {
		private final int type;
		private final int count;
		private final int bindingIndex;

		private Row(int type, int count, int bindingIndex) {
			this.type = type;
			this.count = count;
			this.bindingIndex = bindingIndex;
		}

		private boolean isHeader() {
			return bindingIndex < 0;
		}
	}

	/** 当前显示的页 = 物品的模式（0..3）。点页签会同时把物品的模式改成它。 */
	private int page = TimeWatchBindings.MODE_TILE;
	private int globalSpeed = TimeWatchBindings.MIN_SPEED;
	private List<TimeWatchBindings.Binding> bindings = Collections.emptyList();
	private List<Row> rows = Collections.emptyList();
	private List<TimeWatchTemporal.TempBoost> tempBoosts = Collections.emptyList();
	private int revision = -1;
	private int firstRow;
	private int rowsPerPage = 1;
	private int panelLeft;
	private int panelWidth = PANEL_MAX_WIDTH;
	private int hoverIndex = HOVER_NONE;
	private int hoverTarget = HIT_NONE;
	private int hoverTab = -1;
	/**
	 * 一个<b>共享</b>的输入框，不是每行一个：每行一个的话面板上会同时躺着十几个可聚焦控件，
	 * 焦点归属、光标闪烁、提交时机都要各算一遍。共享框任何时刻只有一处坐标在画，与「整块面板只自绘一次」同构。
	 * <p>
	 * <b>它服务的三种编辑值</b>（{@link #editBoxTarget}）：某条绑定的倍率、通用倍率、
	 * 「加速上限」毫秒（{@link #HOVER_BUDGET}）、临时加速倍率（{@link #HOVER_TEMP_RATE}）。
	 * 不为它们各开一个框，理由是四者的差别只有「夹取范围 + 发哪个包」两行 —— 焦点、吞键、四种提交时机、
	 * 光标位置这些<b>坑</b>（#GUI-15）全部一样，复制四份就是把同样的坑写四遍。
	 * 各页互斥，同一时刻只有一处会被点开，所以一个框够用。
	 */
	private GuiTextField editBox;
	/**
	 * 框当前编的目标：绑定下标、{@link #HOVER_GLOBAL}、{@link #HOVER_BUDGET}、
	 * {@link #HOVER_TEMP_RATE}，或 {@link #EDIT_BOX_NONE}。
	 */
	private int editBoxTarget = EDIT_BOX_NONE;
	/** 打开编辑时的原始文本：没动过就绝不发包（否则「填过 200、关掉极限后点一下再回车」会把 200 夹成 16 写回存档） */
	private String editBoxOriginal = "";

	// ---------------------------------------------------------------- 潜行右键已绑定方块：定位 + 高亮
	/** 服务端要求定位的行（-1 = 没有）。快照还没到这一页时它先挂着，见 {@link #applyPendingFocus()}。 */
	private int pendingFocus = -1;
	/** 正在高亮的行（-1 = 没有）。鼠标移到那一行标签上、或关面板时清除。 */
	private int highlightIndex = -1;
	/** 展开中的加速方式下拉属于哪一行（-1 = 没有）。同时只允许一个，避免两层灰底叠在一起。 */
	private int openDropdown = -1;

	// ---------------------------------------------------------------- 两个槽位（电池 / 燃料）
	/**
	 * 两格的渲染缓存：NBT 指纹（{@link TimeWatchContainer#slotSignature}）没变就复用上次构造的
	 * ItemStack。指纹只读 NBT 三个数字、零分配，所以稳定状态下 drawScreen 在这一块<b>一次分配都没有</b>。
	 */
	private final ItemStack[] slotView = new ItemStack[TimeWatchContainer.SLOT_COUNT];
	private final int[] slotSig = new int[TimeWatchContainer.SLOT_COUNT];
	/** 缓存对应的那只怀表：换手 / 换物品时两格整体作废 */
	private ItemStack slotWatch;
	/** 悬停提示的行缓存：只在鼠标真的停在格上时清空重建，不是每帧 new */
	private final List<String> hoverLines = new ArrayList<>(4);

	// ---------------------------------------------------------------- EMC 缓存行（值没变就不重建）
	private long emcShownValue = Long.MIN_VALUE;
	private boolean emcShownInfinite;
	/** 有限时：整行文案（前缀 + 两位小数 + 「/几乎无限」），值不变就原样复用 */
	private String emcText;
	/** 无限时：前缀、分隔符，以及「无限」两个字的逐字片段与偏移（都在重建时算好） */
	private String emcInfPrefix;
	private String emcInfSlash;
	private String[] emcWordChars;
	private int[] emcWordOffsets;
	private int emcWordWidth;
	private int emcInfWidth;

	// ---------------------------------------------------------------- 每帧文本缓存
	// 一行一个：签名没变就直接复用上次的 String。签名由「参与格式化的那些数」揉成，
	// 所以值不变时 {@code String.format} 一次都不执行 —— 面板稳态下每帧的分配点归零。
	private final CachedText textEnergy = new CachedText();
	/** 上一次算出的额度百分比（进度条每帧都要它，而 {@code percent} 内部是两次 BigInteger 运算） */
	private int energyPercent;
	private final CachedText textSteam = new CachedText();
	private final CachedText textGlobal = new CachedText();
	private final CachedText textStatus = new CachedText();
	private final CachedText textBudget = new CachedText();
	private final CachedText textFooter = new CachedText();
	private final CachedText textPage = new CachedText();
	/**
	 * 四个页签的文案：状态组合只有「第几个 × 激活 × 悬停」= 4×2×2 种，
	 * 用一个小表按组合缓存下来，稳态下这一块每帧一次字符串拼接都不做。
	 */
	private final String[] tabLabel = new String[TimeWatchBindings.MODE_COUNT * 4];
	/** 倍率格与预算格里的短标签（{@code x16} / {@code 2 ms}）：同样按值缓存 */
	private final CachedText textSpeed = new CachedText();
	private final CachedText textBudgetMs = new CachedText();
	/** 临时加速页那个倍率格里的短标签（{@code x32}）：与倍率格同一套按值缓存 */
	private final CachedText textTempRate = new CachedText();

	/** 一行文本的缓存。{@link #hit(long)} 命中就返回上次的串，否则返回 null 让调用方重建。 */
	private static final class CachedText {
		private long sig = Long.MIN_VALUE;
		private String text = "";

		private String hit(long sig) {
			return this.sig == sig ? this.text : null;
		}

		private String put(long sig, String text) {
			this.sig = sig;
			this.text = text;

			return text;
		}
	}

	public GUITimeWatch(int page) {
		this(page, -1);
	}

	/**
	 * @param focusIndex 服务端要求打开面板后定位并高亮<b>这一页的第几条</b>（-1 = 普通打开）。
	 *                   本构造器只登记「待定位」，真正滚动发生在 {@link #initGui()} / {@link #refresh()}
	 *                   —— 构造时 {@code height} 还是 0，算不出能放几行。
	 */
	public GUITimeWatch(int page, int focusIndex) {
		this.page = TimeWatchBindings.clampMode(page);
		this.pendingFocus = focusIndex;
		refresh();
	}

	/**
	 * 服务端（{@code TimeWatch.openBoundPanel}）要求：打开面板、切到第 {@code page} 页、定位到第
	 * {@code focusIndex} 行。潜行 + 右键一个已绑定方块走这里。
	 * <p>
	 * <b>必须在客户端线程上显示</b>：包处理器跑在网络线程，直接 {@code displayGuiScreen} 会与渲染线程
	 * 抢 {@code currentScreen}。{@code Minecraft.func_152344_a} 就是 1.7.10 的「排到客户端 tick 里执行」。
	 */
	@SideOnly(Side.CLIENT)
	public static void openFromServer(int page, int focusIndex) {
		final int target = TimeWatchBindings.clampMode(page);
		final int focus = focusIndex;
		Minecraft.getMinecraft().func_152344_a(new Runnable() {
			@Override
			public void run() {
				Minecraft mc = Minecraft.getMinecraft();

				// 面板已经开着同一页：只重新定位，不再造一个新的（否则玩家正在看的输入框会被顶掉）
				if (mc.currentScreen instanceof GUITimeWatch open && open.page == target) {
					open.pendingFocus = focus;
					open.applyPendingFocus();
					return;
				}

				mc.displayGuiScreen(new GUITimeWatch(target, focus));
			}
		});
	}

	@Override
	public void initGui() {
		super.initGui();
		this.panelWidth = Math.min(PANEL_MAX_WIDTH, this.width - 20);
		this.panelLeft = (this.width - panelWidth) / 2;
		this.rowsPerPage = Math.max(1, (limitY() - LIST_TOP) / ROW_STEP);

		// 面板是纯图元自绘，所以框自己不画底色/描边（背景交给面板，边框在 drawEditBox 里补）。
		// 坐标只是占位，真正位置在 openEditBox 里按行搬
		this.editBox = new GuiTextField(this.fontRendererObj, editBoxX(), GLOBAL_Y + ROW_TEXT_Y,
			EDIT_BOX_WIDTH, EDIT_BOX_HEIGHT);
		this.editBox.setEnableBackgroundDrawing(false);
		this.editBox.setTextColor(0xFFFFFF);
		this.editBox.setMaxStringLength(SPEED_MAX_DIGITS);
		this.editBoxTarget = EDIT_BOX_NONE;

		clampScroll();
		// 窗口尺寸这时才定下来（行数、可视高度），待定位的那一行现在才算得出来
		applyPendingFocus();
	}

	@Override
	public void updateScreen() {
		super.updateScreen();
		// 光标闪烁靠它推进；每秒才调一次的话光标就不是闪而是在跳
		this.editBox.updateCursorCounter();
	}

	@Override
	public void drawScreen(int mouseX, int mouseY, float partialTicks) {
		refresh();

		this.drawGradientRect(0, 0, this.width, this.height, 0xC0000000, 0xC0000000);
		// 面板底色从页签上沿开始：页签压在面板里，标题浮在面板外面，读起来才像「一个带标签的面板」
		this.drawRect(panelLeft - 6, TAB_Y - 2, panelLeft + panelWidth + 6, this.height - 12, 0x66000000);
		this.drawCenteredString(this.fontRendererObj, EnumChatFormatting.GOLD + StatCollector.translateToLocal("pe.timewatch.gui.title"),
			this.width / 2, TITLE_Y, 0xFFFFFF);

		updateHover(mouseX, mouseY);
		drawTabs();
		drawEnergyRow();
		drawGlobalRow();

		if (page == TimeWatchBindings.MODE_WORLD) {
			drawWorldPage();
		} else if (page == TimeWatchBindings.MODE_TEMP) {
			drawTempPage();
		} else {
			drawBudgetRow();

			if (page == TimeWatchBindings.MODE_AE) drawAeNotice();
			else drawStatusRow();

			drawRows();
			// 下拉展开时它是浮层：必须画在所有行之后，才不会被下一行盖住
			drawAccelDropdown();
		}

		// 输入框放在页面分支<b>外面</b>：三页各有各的编辑目标（倍率 / 加速上限 / 临时倍率），
		// 而「框压在最上层」这件事对三页是同一件。没有编辑目标时它自己什么都不画。
		drawEditBox();

		drawFooter();
		// tooltip 必须最后画：它是覆盖层，画在面板与物品图标之上
		drawSlotTooltip(mouseX, mouseY);
		drawAccelTooltip(mouseX, mouseY);
	}

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
		if (mouseButton != 0) {
			super.mouseClicked(mouseX, mouseY, mouseButton);
			return;
		}

		// 点在框内：只是挪光标，不算「点框外」，所以不提交
		if (editBoxTarget != EDIT_BOX_NONE && inEditBox(mouseX, mouseY)) {
			// 框自己的命中区只有 8px 字高，点在格子上沿会让它自己把焦点置空；
			// 交完再按「整格算」把焦点补回来，否则框还在画、字却打不进去
			this.editBox.mouseClicked(mouseX, mouseY, mouseButton);
			this.editBox.setFocused(true);
			return;
		}

		// 点框外（含点别的行、点按钮、点空白）：先把上一次没提交的编辑提交掉，再处理这一下点击
		commitEditBox();

		// 下拉是浮层：先吃它自己的点击，再走行 / 按钮的常规命中。
		// 点列表里的一项 → 发三态；点按钮本身 → 收起（不穿透到按钮，否则会立刻又展开）；
		// 点别处 → 只收起，然后<b>继续</b>走正常点击（玩家点另一行的按钮就是「换一个下拉」）
		if (openDropdown >= 0) {
			int item = hitAccelItem(mouseX, mouseY);
			int dropdownRow = openDropdown;

			if (item >= 0) {
				openDropdown = -1;

				if (dropdownRow < bindings.size()) {
					PacketHandler.sendToServer(new TimeWatchActionPKT(
						TimeWatchActionPKT.ACTION_SET_ACCEL_MODE, dropdownRow, item));
				}

				playClick();

				return;
			}

			openDropdown = -1;

			int buttonY = rowY(dropdownRow);

			if (buttonY >= 0 && hitAccel(mouseX, mouseY, buttonY) == HIT_ACCEL) return;
		}

		updateHover(mouseX, mouseY);

		if (hoverTarget == HIT_TAB) {
			// 页签同时改物品的模式：绑定按模式分表，翻页却不改模式会让「这一页是什么」自相矛盾
			switchPage(hoverTab);
			playClick();
			return;
		}

		// 点在「维度 + 名字坐标」那段文字上（与 clearHighlightOnHover 同一块矩形）：
		//   Shift+点 = 只在这里高亮一下 + 同维度把视角转过去（纯客户端，不动玩家位置）
		//   点      = 请服务端把我传送过去（坐标由服务端从绑定表解析，包里只有行号）
		// 放在 hover 判定之前：那块文字不是任何按钮的命中区，否则会先被上面的 return 吃掉
		if (clickBindingLabel(mouseX, mouseY))
		{
			playClick();
			return;
		}

		if (hoverIndex == HOVER_NONE || hoverTarget == HIT_NONE) return;

		if (hoverTarget == HIT_SLOT) {
			// 只报「点了哪一格、有没有按 Shift」：取/放与接受判定全在服务端的 TimeWatchContainer 一处，
			// 客户端不自己算「这一格该不该收」，两边就不可能给出两个答案
			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SLOT_CLICK,
				hoverIndex, isShiftKeyDown() ? 1 : 0));
			playClick();
			return;
		}

		if (hoverTarget == HIT_WORLD_STATE) {
			// 五态互斥：点当前这一档 = 回到「不干预」，否则切到这一档
			int current = TimeWatchSyncPKT.getClientWorldMode();
			int next = current == hoverIndex ? TimeWatchTemporal.WORLD_OFF : hoverIndex;

			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_WORLD_MODE, 0, next));
			playClick();
			return;
		}

		if (hoverTarget == HIT_WORLD_JUMP) {
			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_WORLD_JUMP, 0, hoverIndex));
			playClick();
			return;
		}

		if (hoverTarget == HIT_TEMP_TIER) {
			// 本地立刻高亮（不等回程），同时把服务端那份同步过去：应用时以服务端为准
			selectedTempTier = TimeWatchTemporal.clampTier(hoverIndex);
			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_TEMP_TIER, 0, selectedTempTier));
			playClick();
			return;
		}

		if (hoverIndex == HOVER_BUDGET) {
			// 现在是输入框：点这一格进入编辑（提交在 commitEditBox 的 HOVER_BUDGET 分支，夹到 1..10）。
			// 进入编辑不是按钮动作，不给点击音
			openEditBox(HOVER_BUDGET);
			return;
		}

		if (hoverTarget == HIT_ACCEL && hoverIndex >= 0) {
			// 加速方式下拉：非 GT 宿主整条置灰 —— 点击无效（只把说明浮出来，见 drawAccelTooltip）
			if (!TimeWatchSyncPKT.getClientGtHost(hoverIndex)) return;

			openDropdown = openDropdown == hoverIndex ? -1 : hoverIndex;
			return;
		}

		if (hoverTarget == HIT_SPEED) {
			// 进入编辑不是按钮动作，不给点击音
			openEditBox(hoverIndex);
			return;
		}

		if (hoverTarget == HIT_REMOVE && hoverIndex >= 0) {
			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_REMOVE, hoverIndex, 0));
		} else if (hoverTarget == HIT_EXTREME && hoverIndex >= 0) {
			boolean next = !bindings.get(hoverIndex).isExtreme();

			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_EXTREME, hoverIndex, next ? 1 : 0));
		} else if (hoverTarget == HIT_SIPHON && hoverIndex >= 0 && hoverIndex < bindings.size()) {
			// 开关，不是一次性按钮：点一下翻转并持久化到玩家数据，服务端回快照后重画
			boolean next = !bindings.get(hoverIndex).isSiphon();

			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_SIPHON, hoverIndex, next ? 1 : 0));
		}

		playClick();
	}

	@Override
	protected void keyTyped(char c, int keyCode) {
		// 面板里按 G 也翻页：直接查那个键位当前绑定的键码，玩家改键也跟得上
		if (editBoxTarget == EDIT_BOX_NONE && keyCode == modeKeyCode()) {
			switchPage((page + 1) % TimeWatchBindings.MODE_COUNT);
			return;
		}

		// 框有焦点时先把键都交给它，否则玩家打数字会被当成面板快捷键
		if (editBoxTarget == EDIT_BOX_NONE || !this.editBox.isFocused()) {
			super.keyTyped(c, keyCode);
			return;
		}

		if (keyCode == Keyboard.KEY_ESCAPE) {
			// ESC 例外：先提交并失焦，再交回 GuiScreen 的默认行为关窗口——两条都不能丢。
			// （关窗口还会走 onGuiClosed，那里再提交一次，但目标已清空，不会重复发包）
			commitEditBox();
			super.keyTyped(c, keyCode);
			return;
		}

		if (keyCode == Keyboard.KEY_RETURN) {
			commitEditBox();
			return;
		}

		this.editBox.textboxKeyTyped(c, keyCode);
		keepDigitsOnly(this.editBox);
	}

	/** 模式切换键（默认 G）当前的键码；键位表还没建好时返回 -1（不可能等于任何真实键码）。 */
	private static int modeKeyCode() {
		if (ClientKeyHelper.peToMc == null) return -1;

		return ClientKeyHelper.peToMc.get(PEKeybind.MODE).getKeyCode();
	}

	@Override
	public void handleMouseInput() {
		super.handleMouseInput();

		int scroll = Mouse.getEventDWheel();
		int max = maxFirstRow();

		if (scroll == 0 || max <= 0) return;

		firstRow = Math.max(0, Math.min(max, firstRow + (scroll > 0 ? -1 : 1)));
		// 顺手走一遍 clampScroll：它末尾统一检查「正在编辑的那一行是不是被滚走了」
		clampScroll();
	}

	@Override
	public boolean doesGuiPauseGame() {
		return false;
	}

	@Override
	public void onGuiClosed() {
		// 关窗也是提交时机：玩家敲完数字直接按 E / 点外面关掉，那一份输入不能就这么丢了
		commitEditBox();
		// 高亮与下拉都是「这一次打开面板」的临时状态，关掉就一起清掉：
		// 留着的话下次打开会莫名其妙地高亮某一行 / 展开某个下拉
		highlightIndex = -1;
		openDropdown = -1;
		pendingFocus = -1;
		super.onGuiClosed();
	}

	/**
	 * 切页：本地立刻换页（不等回程），同时把物品的模式改成它——
	 * 绑定按模式分表，只翻页不改模式的话「潜行右键绑到哪一页」会与眼睛看到的页对不上。
	 */
	private void switchPage(int target) {
		int next = TimeWatchBindings.clampMode(target);

		if (next == page) return;

		// 换页前把没提交的倍率编辑交掉：那一行在新页上根本不存在了
		commitEditBox();
		page = next;
		firstRow = 0;
		// 三态下拉属于「某一页的某一行」，翻页就收起；高亮同理（定位是跨页的，切页后不再有效）
		openDropdown = -1;
		highlightIndex = -1;
		// 强制下一帧按新页重新过滤快照（revision 没变时 refresh 会提前返回）
		revision = -1;
		clampScroll();
		PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_MODE, 0, next));
	}

	/**
	 * 服务端每次回包 revision 都会 +1，只有变化了才重新读快照。
	 * <p>
	 * 快照里的绑定只属于<b>快照那个模式</b>：刚点完页签时回程还没到，手上这份快照仍是上一页的，
	 * 照画就会把别的页的机器列在这一页上。所以模式对不上时按「这一页还没数据」处理，等下一个包。
	 */
	private void refresh() {
		int current = TimeWatchSyncPKT.getClientRevision();

		if (current == revision) return;

		revision = current;
		globalSpeed = TimeWatchSyncPKT.getClientGlobalSpeed();
		bindings = TimeWatchSyncPKT.getClientMode() == page
			? TimeWatchSyncPKT.getClientBindings()
			: Collections.<TimeWatchBindings.Binding>emptyList();
		tempBoosts = TimeWatchSyncPKT.getClientTempBoosts();
		buildRows();
		clampScroll();
		// 服务端要求定位的那一行，可能在打开面板的那一刻快照还没到（定位与数据是同一个包，
		// 但玩家可能正开着旧面板）。这里每来一份新快照就试一次，数据齐了就地居中 + 高亮
		applyPendingFocus();
	}

	// ---------------------------------------------------------------- 定位 + 高亮（潜行右键已绑定方块）

	/**
	 * 把待定位的行滚到<b>尽可能居中</b>的位置并高亮它。
	 * <p>
	 * 三种「还不到时候」的情形都保持原样退出：快照还没到这一页（{@code getClientMode() != page}）、
	 * 这一页的行里没有它（服务端也说不存在 → 放弃，不留一个永远挂着的 pending）、行索引越界。
	 * <p>
	 * 居中靠「选一个起始行，使目标行离可视区中点最近」，最后统一 {@code clamp} 到
	 * {@code [0, maxFirstRow()]}：<b>只有一屏时 maxFirstRow() == 0，于是自然退化成不滚动</b>
	 * （目标行本来就在屏幕上，滚动只会把列表顶到不可能的位置）。
	 */
	private void applyPendingFocus() {
		if (pendingFocus < 0) return;

		// 数据还没到这一页：留着 pending 等下一份快照
		if (TimeWatchSyncPKT.getClientMode() != page) return;

		if (pendingFocus >= bindings.size()) {
			// 服务端说的那一行在这份快照里根本不存在（刚被移除 / 换页）：放弃，绝不高亮错的行
			pendingFocus = -1;

			return;
		}

		highlightIndex = pendingFocus;
		scrollToBinding(pendingFocus);
		pendingFocus = -1;
	}

	/**
	 * 让第 {@code bindingIndex} 条尽可能落在可视区中间（到顶/到底自然夹紧）。
	 * <p>
	 * 做法：行高不统一（分区小标题 14、绑定行 36），所以不能用「行号 × 行高」算位置，而是拿真实的
	 * 高度前缀和比较 —— 枚举候选起始行 {@code f}（从目标行本身往上），挑「目标行离中点最近」的那个。
	 */
	private void scrollToBinding(int bindingIndex) {
		int rowAt = -1;

		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);

			if (!row.isHeader() && row.bindingIndex == bindingIndex) {
				rowAt = i;

				break;
			}
		}

		if (rowAt < 0) return;

		int available = Math.max(1, limitY() - LIST_TOP);
		int half = Math.max(0, (available - rowHeight(rows.get(rowAt))) / 2);
		int best = 0;
		int bestDistance = Integer.MAX_VALUE;
		int above = 0;

		for (int f = rowAt; f >= 0; f--) {
			int distance = Math.abs(half - above);

			if (distance < bestDistance) {
				bestDistance = distance;
				best = f;
			}

			if (f > 0) above += rowHeight(rows.get(f - 1));
		}

		firstRow = Math.max(0, Math.min(best, maxFirstRow()));
	}

	/**
	 * 点「维度 + 名字坐标」那段文字：Shift = 只高亮并转向，不按 = 请服务端传送。
	 *
	 * <p>为什么把传送放在这段文字上而不是再加一个按钮：这一行已经挤了「加速方式下拉 / 极速 / 移除」三组控件，
	 * 再加一个按钮就得压窄名字列；而"点坐标去那个方块"本来就是玩家对这段文字最自然的期待。
	 * 命中区与 {@link #clearHighlightOnHover} 完全相同（到数值列左边 4px），所以"看得见的那块文字"
	 * 与"点得到的那块"是同一块——不会出现"看着在文字上却点不动"。</p>
	 *
	 * @return 是否消费了这次点击
	 */
	private boolean clickBindingLabel(int mouseX, int mouseY) {
		if (bindings.isEmpty()) return false;

		for (int i = 0; i < bindings.size(); i++) {
			int y = rowY(i);

			if (y < 0) continue;
			if (!inRect(mouseX, mouseY, panelLeft + 8, y, editBoxX() - 4 - (panelLeft + 8), ROW_HEIGHT)) continue;

			TimeWatchBindings.Binding binding = bindings.get(i);

			// ★ 必须用 isShiftKeyDown()（直接读键盘），不能用 thePlayer.isSneaking()：
			//   GUI 打开时玩家的 sneak 状态不随键盘更新，sneaking 恒为 false —— 那样每次点击都会走"传送"，
			//   Shift+点永远看不到高亮（2026-11-24 实机就是这个表现）。
			if (this.mc.thePlayer == null || isShiftKeyDown()) {
				// Shift+点：只在客户端画一下高亮，同维度顺带把视角转过去（不动位置，所以不需要服务端）
				PeTargetNav.highlight(this.mc.thePlayer, this.mc.theWorld,
					binding.getX(), binding.getY(), binding.getZ());

				if (PeTargetNav.sameDimension(this.mc.thePlayer, binding.getDimension()))
					PeTargetNav.faceTarget(this.mc.thePlayer,
						binding.getX() + 0.5D, binding.getY() + 0.5D, binding.getZ() + 0.5D);

				highlightIndex = i;
				return true;
			}

			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_TELEPORT_ROW, i, 0));
			return true;
		}

		return false;
	}

	/**
	 * 鼠标移到高亮那一行的标签上 = 玩家已经看到它了，清除高亮。
	 * 命中区是「维度 + 名字坐标」那一段文字（到数值列左边 4px），也就是玩家眼里这个方块的标识。
	 */
	private void clearHighlightOnHover(int mouseX, int mouseY) {
		if (highlightIndex < 0) return;

		int y = rowY(highlightIndex);

		if (y < 0) return;

		if (!inRect(mouseX, mouseY, panelLeft + 8, y, editBoxX() - 4 - (panelLeft + 8), ROW_HEIGHT)) return;

		highlightIndex = -1;
	}

	/**
	 * 把绑定按类型分成两组，每组带一个小标题。
	 */
	private void buildRows() {
		List<Row> list = new ArrayList<>();
		addSection(list, TimeWatchBindings.TYPE_ACCELERATE);
		addSection(list, TimeWatchBindings.TYPE_POWER_SOURCE);
		rows = list;
	}

	private void addSection(List<Row> out, int type) {
		int count = 0;

		for (TimeWatchBindings.Binding binding : bindings) {
			if (binding.getType() == type) count++;
		}

		if (count == 0) return;

		out.add(new Row(type, count, -1));

		for (int i = 0; i < bindings.size(); i++) {
			if (bindings.get(i).getType() == type) out.add(new Row(type, count, i));
		}
	}

	private static int rowHeight(Row row) {
		return row.isHeader() ? HEADER_HEIGHT : ROW_STEP;
	}

	private int limitY() {
		return this.height - BOTTOM_MARGIN;
	}

	/**
	 * 能滚动到的最靠后的起始行：从末尾往前塞满可视区域为止。
	 */
	private int maxFirstRow() {
		int available = limitY() - LIST_TOP;
		int used = 0;
		int start = rows.size();

		while (start > 0) {
			int height = rowHeight(rows.get(start - 1));

			if (used + height > available) break;

			used += height;
			start--;
		}

		return start;
	}

	private void clampScroll() {
		firstRow = Math.max(0, Math.min(firstRow, maxFirstRow()));
		// 快照换了行序、翻页、窗口缩放都会走到这里：编辑中的行一旦不在可视区，就地提交并收框
		clampEditBox();
		// 下拉的锚点行被滚出可视区 = 它已经挂在屏幕外了，收起（否则点一下会命中看不见的选项）
		if (openDropdown >= 0 && rowY(openDropdown) < 0) openDropdown = -1;
	}

	// ---------------------------------------------------------------- 页签

	private int tabWidth() {
		return Math.max(1, (panelWidth - TAB_GAP * (TimeWatchBindings.MODE_COUNT - 1)) / TimeWatchBindings.MODE_COUNT);
	}

	private int tabX(int index) {
		return panelLeft + index * (tabWidth() + TAB_GAP);
	}

	private int hitTab(int mouseX, int mouseY) {
		if (mouseY < TAB_Y || mouseY >= TAB_Y + TAB_HEIGHT) return -1;

		for (int i = 0; i < TimeWatchBindings.MODE_COUNT; i++) {
			if (inRect(mouseX, mouseY, tabX(i), TAB_Y, tabWidth(), TAB_HEIGHT)) return i;
		}

		return -1;
	}

	private void drawTabs() {
		for (int i = 0; i < TimeWatchBindings.MODE_COUNT; i++) {
			boolean active = i == page;
			boolean hovered = i == hoverTab;

			int fill = active ? 0xAA3355AA : (hovered ? 0x66334477 : 0x55000000);

			this.drawRect(tabX(i), TAB_Y, tabX(i) + tabWidth(), TAB_Y + TAB_HEIGHT, fill);

			int slot = i * 4 + (active ? 1 : 0) * 2 + (hovered ? 1 : 0);
			String label = this.tabLabel[slot];

			if (label == null) {
				label = ((active ? EnumChatFormatting.WHITE : EnumChatFormatting.GRAY)
					+ StatCollector.translateToLocal(pageKey(i)));
				this.tabLabel[slot] = label;
			}

			this.drawCenteredString(this.fontRendererObj, label, tabX(i) + tabWidth() / 2, TAB_Y + 3, 0xFFFFFF);
		}
	}

	private static String pageKey(int page) {
		return switch (TimeWatchBindings.clampMode(page)) {
			case TimeWatchBindings.MODE_WORLD -> "pe.timewatch.page.world";
			case TimeWatchBindings.MODE_AE -> "pe.timewatch.page.ae";
			case TimeWatchBindings.MODE_TEMP -> "pe.timewatch.page.temp";
			default -> "pe.timewatch.page.tile";
		};
	}

	// ---------------------------------------------------------------- 世界时间页

	private int worldButtonWidth() {
		return Math.max(1, (panelWidth - 16 - BUTTON_GAP * (WORLD_STATE_COUNT - 1)) / WORLD_STATE_COUNT);
	}

	private int worldButtonX(int index) {
		return panelLeft + 8 + index * (worldButtonWidth() + BUTTON_GAP);
	}

	private int jumpButtonWidth() {
		return Math.max(1, (panelWidth - 16 - BUTTON_GAP * (WORLD_JUMP_COUNT - 1)) / WORLD_JUMP_COUNT);
	}

	private int jumpButtonX(int index) {
		return panelLeft + 8 + index * (jumpButtonWidth() + BUTTON_GAP);
	}

	/** 跳转按钮那一排的纵向位置：紧贴五态那一排下面 */
	private static int jumpRowY() {
		return BUDGET_Y + ROW_HEIGHT + 4;
	}

	private void drawWorldPage() {
		int current = TimeWatchSyncPKT.getClientWorldMode();

		for (int i = 0; i < WORLD_STATE_COUNT; i++) {
			boolean active = i == current;
			boolean hovered = hoverTarget == HIT_WORLD_STATE && hoverIndex == i;
			int fill = active ? 0xAA336633 : (hovered ? 0x66335533 : 0x55000000);

			this.drawRect(worldButtonX(i), BUDGET_Y, worldButtonX(i) + worldButtonWidth(), BUDGET_Y + ROW_HEIGHT, fill);
			this.drawCenteredString(this.fontRendererObj,
				(active ? EnumChatFormatting.GREEN : EnumChatFormatting.GRAY)
					+ StatCollector.translateToLocal(worldStateKey(i)),
				worldButtonX(i) + worldButtonWidth() / 2, BUDGET_Y + ROW_TEXT_Y, 0xFFFFFF);
		}

		int y = jumpRowY();

		for (int i = 0; i < WORLD_JUMP_COUNT; i++) {
			boolean hovered = hoverTarget == HIT_WORLD_JUMP && hoverIndex == i;

			this.drawRect(jumpButtonX(i), y, jumpButtonX(i) + jumpButtonWidth(), y + ROW_HEIGHT,
				hovered ? 0x66335588 : 0x55000000);
			this.drawCenteredString(this.fontRendererObj,
				EnumChatFormatting.AQUA + StatCollector.translateToLocal(jumpKey(i)),
				jumpButtonX(i) + jumpButtonWidth() / 2, y + ROW_TEXT_Y, 0xFFFFFF);
		}

		drawWorldStatus(current, y + ROW_HEIGHT + 6);
	}

	/**
	 * 世界时间页的状态说明：当前这一档、按「基数 × 通用倍率」算出来的实际速率、以及当前世界时刻。
	 * 时刻由客户端自己算（{@code worldTime % 24000} 换算成 HH:MM），不占同步包。
	 */
	private void drawWorldStatus(int worldMode, int y) {
		int base = baseStep();
		int speed = TimeWatchBindings.clampGlobal(globalSpeed);
		long step = switch (worldMode) {
			case TimeWatchTemporal.WORLD_FAST -> TimeWatchTemporal.fastStep(base, speed);
			case TimeWatchTemporal.WORLD_REWIND -> -TimeWatchTemporal.rewindStep(base, speed);
			case TimeWatchTemporal.WORLD_SLOW -> TimeWatchTemporal.slowStep(base, speed);
			default -> 0L;
		};

		String rate = worldMode == TimeWatchTemporal.WORLD_STILL
			? StatCollector.translateToLocal("pe.timewatch.world.rate.still")
			: String.format(StatCollector.translateToLocal("pe.timewatch.world.rate"), step, base, speed);

		this.drawString(this.fontRendererObj, EnumChatFormatting.YELLOW + rate, panelLeft + 8, y, 0xFFFFFF);

		String clock = String.format(StatCollector.translateToLocal("pe.timewatch.world.clock"), formatClock());

		this.drawString(this.fontRendererObj, EnumChatFormatting.AQUA + clock,
			panelLeft + panelWidth - 8 - this.fontRendererObj.getStringWidth(clock), y, 0xFFFFFF);

		String hint = StatCollector.translateToLocal("pe.timewatch.world.hint");

		this.drawString(this.fontRendererObj, EnumChatFormatting.DARK_GRAY + hint, panelLeft + 8, y + 12, 0xFFFFFF);
	}

	/** 基数 = {@code (charge + 1) * 4}，直接从手里那只怀表读充能；没有怀表时按 0 级算。 */
	private int baseStep() {
		ItemStack held = heldStack();

		if (held == null || !(held.getItem() instanceof TimeWatch watch)) return 4;

		return (watch.getCharge(held) + 1) * 4;
	}

	/** 当前世界时刻 HH:MM。与 MC 的表盘同一套刻度：0 tick = 06:00。 */
	private String formatClock() {
		if (this.mc == null || this.mc.theWorld == null) return "--:--";

		long dayTime = Math.floorMod(this.mc.theWorld.getWorldTime(), TimeWatchTemporal.DAY_LENGTH);
		long hours = (dayTime / 1000L + 6L) % 24L;
		long minutes = dayTime % 1000L * 60L / 1000L;

		return String.format("%02d:%02d", hours, minutes);
	}

	private static String worldStateKey(int state) {
		return switch (TimeWatchTemporal.clampWorldMode(state)) {
			case TimeWatchTemporal.WORLD_REWIND -> "pe.timewatch.world.state.rewind";
			case TimeWatchTemporal.WORLD_STILL -> "pe.timewatch.world.state.still";
			case TimeWatchTemporal.WORLD_SLOW -> "pe.timewatch.world.state.slow";
			case TimeWatchTemporal.WORLD_FAST -> "pe.timewatch.world.state.fast";
			default -> "pe.timewatch.world.state.off";
		};
	}

	private static String jumpKey(int mark) {
		return switch (mark) {
			case TimeWatchTemporal.JUMP_NOON -> "pe.timewatch.world.jump.noon";
			case TimeWatchTemporal.JUMP_DUSK -> "pe.timewatch.world.jump.dusk";
			case TimeWatchTemporal.JUMP_NIGHT -> "pe.timewatch.world.jump.night";
			default -> "pe.timewatch.world.jump.dawn";
		};
	}

	// ---------------------------------------------------------------- 临时加速页

	private int tierWidth() {
		return Math.max(1, (panelWidth - 16 - BUTTON_GAP * (TimeWatchTemporal.TEMP_TIER_COUNT - 1))
			/ TimeWatchTemporal.TEMP_TIER_COUNT);
	}

	private int tierX(int index) {
		return panelLeft + 8 + index * (tierWidth() + BUTTON_GAP);
	}

	/**
	 * 临时加速倍率输入框所在的那一行：紧贴代价那一行（{@link #STATUS_Y}），框子与「加速上限」框同一列
	 * （{@link #editBoxX()}），所以两个页面的输入框位置一致，玩家不用换肌肉记忆。
	 */
	private static int tempRateRowY() {
		return STATUS_Y;
	}

	private void drawTempPage() {
		for (int i = 0; i < TimeWatchTemporal.TEMP_TIER_COUNT; i++) {
			boolean active = i == TimeWatchTemporal.clampTier(selectedTempTier);
			boolean hovered = hoverTarget == HIT_TEMP_TIER && hoverIndex == i;
			int fill = active ? 0xAA553388 : (hovered ? 0x66553388 : 0x55000000);

			this.drawRect(tierX(i), BUDGET_Y, tierX(i) + tierWidth(), BUDGET_Y + ROW_HEIGHT, fill);
			this.drawCenteredString(this.fontRendererObj,
				(active ? EnumChatFormatting.WHITE : EnumChatFormatting.GRAY)
					+ StatCollector.translateToLocal(durationKey(i)),
				tierX(i) + tierWidth() / 2, BUDGET_Y + ROW_TEXT_Y, 0xFFFFFF);
		}

		int tier = TimeWatchTemporal.clampTier(selectedTempTier);
		long cost = TimeWatchTemporal.tempCostEmc(tier);

		this.drawString(this.fontRendererObj,
			EnumChatFormatting.YELLOW + String.format(StatCollector.translateToLocal("pe.timewatch.temp.cost"),
				TimeWatch.formatEmc(cost), TimeWatchTemporal.tempTicks(tier), TimeWatchTemporal.TEMP_EMC_PER_TICK),
			panelLeft + 8, STATUS_Y, 0xFFFFFF);

		drawTempRateRow();
		drawTempBoosts();
	}

	/**
	 * 临时加速倍率输入框（1..256）。它是<b>每一条记录自己</b>的倍率：只在「上车」那一刻写进记录，
	 * 所以改这里不会回头改已经付过钱的条目（清单里每条都显示自己那份）。
	 * <p>
	 * 值仍然受时间预算钳制：预算不足时加速循环当场少跑几轮（服务端 {@code budgetExhausted} 那一套），
	 * 面板不再额外加一层固定上限。
	 */
	private void drawTempRateRow() {
		int rate = TimeWatchTemporal.clampTempRate(TimeWatchSyncPKT.getClientTempRate());
		String label = this.textTempRate.hit(rate);

		if (label == null) label = this.textTempRate.put(rate, "x" + rate);

		// 与「加速上限」同一套画法：左标签右数值，数值那格就是可点击的编辑区
		String hint = StatCollector.translateToLocal("pe.timewatch.temp.rate");
		int right = editBoxX() - 4;

		this.drawString(this.fontRendererObj,
			this.fontRendererObj.trimStringToWidth(EnumChatFormatting.GRAY + hint,
				Math.max(8, right - (panelLeft + 8))),
			panelLeft + 8, tempRateRowY() + ROW_TEXT_Y, 0xFFFFFF);

		drawEditValue(tempRateRowY(), label, hoverIndex == HOVER_TEMP_RATE && hoverTarget == HIT_SPEED);
	}

	/**
	 * 生效中的临时加速清单（最多 {@link TimeWatchTemporal#MAX_TEMP_BOOSTS} 条）：
	 * 每条一行「维度 (x,y,z) 剩余 Ns ×倍率」。剩下多少秒由服务端每秒快照一次，所以这一列是每秒跳一次的。
	 */
	private void drawTempBoosts() {
		if (tempBoosts.isEmpty()) {
			this.drawCenteredString(this.fontRendererObj,
				EnumChatFormatting.GRAY + StatCollector.translateToLocal("pe.timewatch.temp.empty"),
				this.width / 2, LIST_TOP + 10, 0xFFFFFF);
			return;
		}

		int y = LIST_TOP;

		for (TimeWatchTemporal.TempBoost boost : tempBoosts) {
			if (y + HEADER_HEIGHT > limitY()) break;

			this.drawRect(panelLeft, y, panelLeft + panelWidth, y + HEADER_HEIGHT, 0x44000000);
			this.drawString(this.fontRendererObj,
				EnumChatFormatting.AQUA + String.format(StatCollector.translateToLocal("pe.timewatch.temp.line"),
					boost.getDimension(), boost.getX(), boost.getY(), boost.getZ(),
					boost.getRemainingSeconds(),
					// 这一条自己的倍率（旧档没记过就是 0 → 显示成「跟随」，与服务端的退回口径一致）
					boost.getRate() > 0 ? Integer.toString(boost.getRate())
						: StatCollector.translateToLocal("pe.timewatch.temp.rate.follow")),
				panelLeft + 8, y + 3, 0xFFFFFF);

			y += HEADER_HEIGHT;
		}
	}

	private static String durationKey(int tier) {
		return switch (TimeWatchTemporal.tempDurationSeconds(tier)) {
			case 15 -> "pe.timewatch.temp.dur.15";
			case 30 -> "pe.timewatch.temp.dur.30";
			case 60 -> "pe.timewatch.temp.dur.60";
			case 120 -> "pe.timewatch.temp.dur.120";
			case 300 -> "pe.timewatch.temp.dur.300";
			default -> "pe.timewatch.temp.dur.600";
		};
	}

	// ---------------------------------------------------------------- 输入框（倍率 / 预算 / 临时倍率共用一个）

	/** 打开 {@code target} 的编辑态：提交是把「上一次」的编辑先交掉（调用方在入口已做）。 */
	private void openEditBox(int target) {
		int y = editBoxRowY(target);

		if (this.editBox == null || y < 0) return;

		this.editBox.xPosition = editBoxX();
		this.editBox.yPosition = y + ROW_TEXT_Y;
		// 位数上限随目标变：倍率/临时倍率最多 3 位（256），预算最多 2 位（10）。
		// 这里只是「输入阶段的闸」，真正的夹取在 commitEditBox 里 —— 闸门挡不住粘贴与手改 NBT
		this.editBox.setMaxStringLength(target == HOVER_BUDGET ? BUDGET_MAX_DIGITS : SPEED_MAX_DIGITS);
		// setText 会把光标挪到末尾，正好是「点进来就能接着改」的行为
		this.editBox.setText(Integer.toString(displayedValue(target)));
		this.editBox.setFocused(true);
		this.editBoxOriginal = this.editBox.getText();
		this.editBoxTarget = target;
	}

	/** 框该落在哪一行：三个虚拟行各占一条固定的行，绑定行按 {@link #rowY(int)} 找。 */
	private int editBoxRowY(int target) {
		if (target == HOVER_GLOBAL) return GLOBAL_Y;

		if (target == HOVER_BUDGET) {
			// 预算行只出现在绑定页（方块加速 / AE）；世界时间页与临时加速页没有这一行
			return usesBindingList() ? BUDGET_Y : -1;
		}

		if (target == HOVER_TEMP_RATE) return page == TimeWatchBindings.MODE_TEMP ? tempRateRowY() : -1;

		return target < 0 ? -1 : rowY(target);
	}

	/**
	 * 提交当前编辑，然后收框。重复调用安全：目标一清空，后面几次（ESC 之后的 onGuiClosed）什么都不发。
	 * <p>
	 * 两条都不满足就不发包：<b>文本没动过</b>（点开一行再按回车不该改任何存着的值——存着 200、极限关掉时
	 * 夹到 16，照夹取结果回写就把 200 抹了），以及夹取后与存着的值相同。
	 */
	private void commitEditBox() {
		int target = editBoxTarget;

		editBoxTarget = EDIT_BOX_NONE;

		if (target == EDIT_BOX_NONE || this.editBox == null) return;

		this.editBox.setFocused(false);

		String text = this.editBox.getText();

		if (text != null && text.equals(this.editBoxOriginal)) return;

		int value = parseSpeed(text);

		if (target == HOVER_GLOBAL) {
			int next = TimeWatchBindings.clampGlobal(value);

			if (next != globalSpeed) {
				PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_GLOBAL, 0, next));
			}

			return;
		}

		if (target == HOVER_BUDGET) {
			// 1..10 ms：提交时夹取，值写回玩家 NBT（服务端 setBudgetMs 再夹一次，两边同一个范围）
			int next = TimeWatchPlayerData.clampBudgetMs(value);

			if (next != TimeWatchSyncPKT.getClientBudgetMs()) {
				PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_BUDGET, 0, next));
			}

			return;
		}

		if (target == HOVER_TEMP_RATE) {
			// 1..256：它只是「下一条上车的倍率」，所以比对的是服务端记的那个值
			int next = TimeWatchTemporal.clampTempRate(value);

			if (next != TimeWatchSyncPKT.getClientTempRate()) {
				PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_TEMP_RATE, 0, next));
			}

			return;
		}

		if (target < 0 || target >= bindings.size()) return;

		TimeWatchBindings.Binding binding = bindings.get(target);
		// 上限按这一行自己的极限开关夹：没开极限填 200 只能得到 16，开了才放行到 256
		int next = TimeWatchBindings.clampEffective(value, binding.isExtreme());

		if (next != binding.getSpeed()) {
			PacketHandler.sendToServer(new TimeWatchActionPKT(TimeWatchActionPKT.ACTION_SET_SPEED, target, next));
		}
	}

	/**
	 * 打开编辑时框里放<b>存着</b>的值（绑定行是 binding.getSpeed()，通用行是 globalSpeed，
	 * 预算行是玩家上限，临时加速行是服务端记的倍率）。
	 * <p>
	 * 不放「连极限一起夹过的生效值」：存着 200、极限关掉时生效值只有 16，照生效值回写会把这个 200 抹成 16，
	 * 而规格要求关掉极限只是「按 16 生效」、打开极限要能回到 200。生效值由 {@link #bindingLabel} 那一列负责说。
	 */
	private int displayedValue(int target) {
		if (target == HOVER_GLOBAL) return TimeWatchBindings.clampGlobal(globalSpeed);
		if (target == HOVER_BUDGET) return TimeWatchPlayerData.clampBudgetMs(TimeWatchSyncPKT.getClientBudgetMs());
		if (target == HOVER_TEMP_RATE) return TimeWatchTemporal.clampTempRate(TimeWatchSyncPKT.getClientTempRate());
		if (target < 0 || target >= bindings.size()) return TimeWatchBindings.FOLLOW_SPEED;

		return bindings.get(target).getSpeed();
	}

	/**
	 * 空串与解析不了都按 0 = 跟随通用：清空输入框的意思是「这一行别单独设」，
	 * 不是「倍率 0」（倍率 0 在这套语义里根本不存在）。
	 */
	private static int parseSpeed(String text) {
		if (text == null || text.isEmpty()) return TimeWatchBindings.FOLLOW_SPEED;

		try {
			return Integer.parseInt(text);
		} catch (NumberFormatException e) {
			// 只吃数字 + 长度上限 3，理论到不了这里；读坏按跟随处理比乱猜一个数稳
			return TimeWatchBindings.FOLLOW_SPEED;
		}
	}

	/**
	 * 只保留数字：GuiTextField 什么都收（字母、粘贴进来的汉字），混进去会让 parseInt 失败而静默变成「跟随」。
	 * setText 会把光标挪到末尾，所以只在真剔掉了字符时才写回——否则每敲一个键光标都跳到尾巴。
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

	/** 编辑中的行被滚走 / 被快照换掉：就地提交，否则框会飘在别的行上，玩家不知道那个数属于谁。 */
	private void clampEditBox() {
		if (editBoxTarget == EDIT_BOX_NONE) return;

		// 三个「固定行」的编辑目标不随列表滚动（它们在面板上的位置是常量），所以永远不该被这里提交掉：
		// 否则每帧 refresh -> clampScroll -> 这里一跑，预算框刚打开就被提交关了
		if (editBoxTarget == HOVER_GLOBAL || editBoxTarget == HOVER_BUDGET
			|| editBoxTarget == HOVER_TEMP_RATE) return;

		if (rowY(editBoxTarget) < 0) commitEditBox();
	}

	private boolean inEditBox(int mouseX, int mouseY) {
		// 命中按整行那一格算，不是按框那 8px 字高：点同一格的上沿/下沿仍算「在框里」，
		// 不能因为点高了 4 像素就把正在编辑的内容当成「点框外」提交掉
		return inRect(mouseX, mouseY, this.editBox.xPosition, this.editBox.yPosition - ROW_TEXT_Y,
			this.editBox.width, ROW_HEIGHT);
	}

	private void playClick() {
		if (this.mc == null || this.mc.thePlayer == null) return;

		this.mc.thePlayer.playSound("random.click", 1.0F, 1.0F);
	}

	private void updateHover(int mouseX, int mouseY) {
		hoverTab = -1;
		hoverIndex = HOVER_NONE;
		hoverTarget = HIT_NONE;

		// 高亮（潜行右键定位进来的那一行）只要鼠标移到它的标签上就清除：
		// 高亮的作用是「告诉玩家是哪一行」，玩家自己把鼠标指过去就等于确认看到了
		clearHighlightOnHover(mouseX, mouseY);

		int tab = hitTab(mouseX, mouseY);

		if (tab >= 0) {
			hoverTab = tab;
			hoverTarget = HIT_TAB;
			return;
		}

		// 两个槽位在倍率行上，四页都有，所以排在页内命中之前
		int slot = hitSlot(mouseX, mouseY);

		if (slot >= 0) {
			hoverIndex = slot;
			hoverTarget = HIT_SLOT;
			return;
		}

		if (page == TimeWatchBindings.MODE_WORLD) {
			hoverWorldPage(mouseX, mouseY);
			return;
		}

		if (page == TimeWatchBindings.MODE_TEMP) {
			hoverTempPage(mouseX, mouseY);
			return;
		}

		// 下拉展开时优先命中它的三个选项（浮层在行之上，所以比行命中先生效）
		int accelItem = hitAccelItem(mouseX, mouseY);

		if (accelItem >= 0) {
			hoverIndex = accelItem;
			hoverTarget = HIT_ACCEL_ITEM;
			return;
		}

		// 下面都是绑定页（Tile / AE）的行命中，与改造前完全一致
		int onGlobal = hit(mouseX, mouseY, GLOBAL_Y);

		if (onGlobal != HIT_NONE) {
			hoverIndex = HOVER_GLOBAL;
			hoverTarget = onGlobal;
			return;
		}

		// 预算行只认 +/-：它没有「极限」「移除」两个按钮
		int onBudget = hitBudget(mouseX, mouseY);

		if (onBudget != HIT_NONE) {
			hoverIndex = HOVER_BUDGET;
			hoverTarget = onBudget;
			return;
		}

		int limit = limitY();
		int y = LIST_TOP;

		for (int i = firstRow; i < rows.size(); i++) {
			Row row = rows.get(i);
			int height = rowHeight(row);

			if (y + height > limit) return;

			if (!row.isHeader()) {
				int onRow = hit(mouseX, mouseY, y);

				// [汲取] 在第二行，不与上面四个控件重叠
				if (onRow == HIT_NONE) onRow = hitSiphon(mouseX, mouseY, y);
				// 加速方式下拉的按钮也在第二行，紧靠右端
				if (onRow == HIT_NONE) onRow = hitAccel(mouseX, mouseY, y);

				if (onRow != HIT_NONE) {
					hoverIndex = row.bindingIndex;
					hoverTarget = onRow;
					return;
				}
			}

			y += height;
		}
	}

	private void hoverWorldPage(int mouseX, int mouseY) {
		for (int i = 0; i < WORLD_STATE_COUNT; i++) {
			if (!inRect(mouseX, mouseY, worldButtonX(i), BUDGET_Y, worldButtonWidth(), ROW_HEIGHT)) continue;

			hoverIndex = i;
			hoverTarget = HIT_WORLD_STATE;
			return;
		}

		int y = jumpRowY();

		for (int i = 0; i < WORLD_JUMP_COUNT; i++) {
			if (!inRect(mouseX, mouseY, jumpButtonX(i), y, jumpButtonWidth(), ROW_HEIGHT)) continue;

			hoverIndex = i;
			hoverTarget = HIT_WORLD_JUMP;
			return;
		}
	}

	private void hoverTempPage(int mouseX, int mouseY) {
		for (int i = 0; i < TimeWatchTemporal.TEMP_TIER_COUNT; i++) {
			if (!inRect(mouseX, mouseY, tierX(i), BUDGET_Y, tierWidth(), ROW_HEIGHT)) continue;

			hoverIndex = i;
			hoverTarget = HIT_TEMP_TIER;
			return;
		}

		// 倍率输入框那一格：命中区按整行算（#GUI-15 的第四个坑），与「加速上限」用同一套
		if (inRect(mouseX, mouseY, editBoxX(), tempRateRowY(), EDIT_BOX_WIDTH, ROW_HEIGHT)) {
			hoverIndex = HOVER_TEMP_RATE;
			hoverTarget = HIT_SPEED;
			return;
		}
	}

	private int hit(int mouseX, int mouseY, int y) {
		if (inRect(mouseX, mouseY, editBoxX(), y, EDIT_BOX_WIDTH, ROW_HEIGHT)) return HIT_SPEED;
		if (inRect(mouseX, mouseY, extremeX(), y, EXTREME_WIDTH, ROW_HEIGHT)) return HIT_EXTREME;
		if (inRect(mouseX, mouseY, removeX(), y + 3, REMOVE_WIDTH, REMOVE_HEIGHT)) return HIT_REMOVE;

		return HIT_NONE;
	}

	/**
	 * 预算行只覆盖倍率区那一块矩形，避免和「极限」「移除」按钮重叠。
	 */
	private int hitBudget(int mouseX, int mouseY) {
		return inRect(mouseX, mouseY, editBoxX(), BUDGET_Y, EDIT_BOX_WIDTH, ROW_HEIGHT) ? HIT_BUDGET : HIT_NONE;
	}

	/** [汲取] 开关的命中区：每行第二条的最左边 */
	private int hitSiphon(int mouseX, int mouseY, int y) {
		return inRect(mouseX, mouseY, siphonX(), siphonY(y), SIPHON_WIDTH, SIPHON_HEIGHT) ? HIT_SIPHON : HIT_NONE;
	}

	// ---------------------------------------------------------------- 加速方式（三态下拉）
	//
	// 为什么放在每行的第二条（[汲取] 那条线）而不是第一条：第一条已经被「维度 / 名字坐标 / 倍率 / 极限 / 移除」
	// 五行控件占满（右端只剩 4px 缝）。第二条右端恰好空着，而且三态与 [汲取] 同属「逐机器的开关类」设置，
	// 放在同一条线上读起来是一组。

	/** 下拉按钮的宽度：与「移除」列同宽，视觉上对齐成第二行的右端列。 */
	private static int accelWidth() {
		return REMOVE_WIDTH;
	}

	private static int accelHeight() {
		return SIPHON_HEIGHT;
	}

	private int accelX() {
		return removeX();
	}

	/** 与 [汲取] 同一条线：行第一条下面紧贴的那一条。 */
	private int accelY(int rowY) {
		return siphonY(rowY);
	}

	private int hitAccel(int mouseX, int mouseY, int y) {
		return inRect(mouseX, mouseY, accelX(), accelY(y), accelWidth(), accelHeight()) ? HIT_ACCEL : HIT_NONE;
	}

	/**
	 * 展开后的三选项列表：紧贴按钮下沿，每项 {@link #accelHeight()} 高。
	 * <b>允许压住下一行</b>：它是浮层，画在所有行之后；点它外面任何地方都只关闭、不穿透。
	 */
	private static int accelItemY(int buttonY, int item) {
		return buttonY + accelHeight() + item * accelHeight();
	}

	/** 当前展开的那一行按钮的 y；没展开返回 -1。 */
	private int openDropdownY() {
		return openDropdown < 0 ? -1 : rowY(openDropdown);
	}

	/** 点在下拉列表的哪一项上（不在列表里返回 -1）。 */
	private int hitAccelItem(int mouseX, int mouseY) {
		int buttonY = openDropdownY();

		if (buttonY < 0) return -1;

		for (int i = 0; i < TimeWatchBindings.ACCEL_MODE_COUNT; i++) {
			if (inRect(mouseX, mouseY, accelX(), accelItemY(accelY(buttonY), i), accelWidth(), accelHeight())) return i;
		}

		return -1;
	}

	private void drawAccel(int y, int index, boolean hovered) {
		int mode = TimeWatchBindings.clampAccelMode(bindings.get(index).getAccelMode());
		// 非 GT 宿主（走兜底重放）三态没有意义：整条置灰，点击无效，鼠标停上去给原因
		boolean enabled = TimeWatchSyncPKT.getClientGtHost(index);
		int fill = !enabled
			? 0x33111111
			: (openDropdown == index ? 0xAA3355AA : (hovered ? 0x66334477 : 0x55222222));

		this.drawRect(accelX(), accelY(y), accelX() + accelWidth(), accelY(y) + accelHeight(), fill);
		this.drawCenteredString(this.fontRendererObj,
			(enabled ? EnumChatFormatting.AQUA : EnumChatFormatting.DARK_GRAY)
				+ StatCollector.translateToLocal(accelKey(mode)) + (enabled ? " ▾" : ""),
			accelX() + accelWidth() / 2, accelY(y) + 2, 0xFFFFFF);
	}

	/** 下拉展开时那三个选项：画在最后（浮层），所以它可能压住下面几行的控件。 */
	private void drawAccelDropdown() {
		int buttonY = openDropdownY();

		if (buttonY < 0) return;

		TimeWatchBindings.Binding binding = bindings.get(openDropdown);
		int current = TimeWatchBindings.clampAccelMode(binding.getAccelMode());

		for (int i = 0; i < TimeWatchBindings.ACCEL_MODE_COUNT; i++) {
			int top = accelItemY(accelY(buttonY), i);
			boolean active = i == current;
			boolean hovered = hoverTarget == HIT_ACCEL_ITEM && hoverIndex == i;

			this.drawRect(accelX(), top, accelX() + accelWidth(), top + accelHeight(),
				active ? 0xEE3355AA : (hovered ? 0xEE334477 : 0xEE101020));
			this.drawCenteredString(this.fontRendererObj,
				(active ? EnumChatFormatting.WHITE : EnumChatFormatting.GRAY)
					+ StatCollector.translateToLocal(accelKey(i)),
				accelX() + accelWidth() / 2, top + 2, 0xFFFFFF);
		}
	}

	/** 三态的显示名 key（与 {@link TimeWatchBindings#ACCEL_AUTO} 等一一对应）。 */
	private static String accelKey(int mode) {
		return switch (TimeWatchBindings.clampAccelMode(mode)) {
			case TimeWatchBindings.ACCEL_JUMP -> "pe.timewatch.accel.jump";
			case TimeWatchBindings.ACCEL_STEP -> "pe.timewatch.accel.step";
			default -> "pe.timewatch.accel.auto";
		};
	}

	/** 非 GT 行悬停时的说明：告诉玩家为什么这里点不动，而不是让他以为面板坏了。 */
	private void drawAccelTooltip(int mouseX, int mouseY) {
		if (hoverTarget != HIT_ACCEL || hoverIndex < 0 || hoverIndex >= bindings.size()) return;

		hoverLines.clear();
		hoverLines.add(EnumChatFormatting.YELLOW + StatCollector.translateToLocal("pe.timewatch.accel.title"));

		if (!TimeWatchSyncPKT.getClientGtHost(hoverIndex)) {
			hoverLines.add(EnumChatFormatting.RED + StatCollector.translateToLocal("pe.timewatch.accel.nogt"));

			this.drawHoveringText(hoverLines, mouseX, mouseY, this.fontRendererObj);

			return;
		}

		// 三个选项各自一句话，玩家不用猜「自动」到底跟谁走
		for (int i = 0; i < TimeWatchBindings.ACCEL_MODE_COUNT; i++) {
			hoverLines.add((i == bindings.get(hoverIndex).getAccelMode()
				? EnumChatFormatting.WHITE : EnumChatFormatting.GRAY)
				+ StatCollector.translateToLocal(accelHintKey(i)));
		}

		this.drawHoveringText(hoverLines, mouseX, mouseY, this.fontRendererObj);
	}

	private static String accelHintKey(int mode) {
		return switch (TimeWatchBindings.clampAccelMode(mode)) {
			case TimeWatchBindings.ACCEL_JUMP -> "pe.timewatch.accel.hint.jump";
			case TimeWatchBindings.ACCEL_STEP -> "pe.timewatch.accel.hint.step";
			default -> "pe.timewatch.accel.hint.auto";
		};
	}

	private int siphonX() {
		return panelLeft + 8;
	}

	private static int siphonY(int y) {
		return y + ROW_HEIGHT + 2;
	}

	private static boolean inRect(int mouseX, int mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	/**
	 * 倍率显示 / 编辑区的左边缘：沿用原来「步进组」的起点，所以「极限」「移除」两列的数值一个都没动。
	 * 宽度 64 = 原来的 减号 12 + 缝 4 + 数值 36 + 加号 12，右端仍差 4px 才碰到「极限」。
	 */
	private int editBoxX() {
		return panelLeft + panelWidth - 170;
	}

	private int extremeX() {
		return editBoxX() + EDIT_BOX_WIDTH + 4;
	}

	private int removeX() {
		return panelLeft + panelWidth - REMOVE_WIDTH - 6;
	}

	/**
	 * 第 {@code bindingIndex} 条绑定这一帧画在哪一行；不在可视区就返回 -1。
	 * 遍历条件与 {@link #drawRows()} 完全一致，所以「这里说有」就等于「屏幕上真的有」。
	 */
	private int rowY(int bindingIndex) {
		int limit = limitY();
		int y = LIST_TOP;

		for (int i = firstRow; i < rows.size(); i++) {
			Row row = rows.get(i);
			int height = rowHeight(row);

			if (y + height > limit) break;

			if (!row.isHeader() && row.bindingIndex == bindingIndex) return y;

			y += height;
		}

		return -1;
	}

	private int pageCount() {
		return Math.max(1, (rows.size() + rowsPerPage - 1) / rowsPerPage);
	}

	private void drawEnergyRow() {
		BigInteger stored = TimeWatchSyncPKT.getClientStoredEU();
		BigInteger capacity = TimeWatchSyncPKT.getClientCapacityEU();

		// 签名按「两份快照对象的同一性」算：快照每次回包整体换新对象，身份变了才需要重算，
		// 而 TimeWatchEnergy.percent 内部要做两次 BigInteger 乘除 —— 每帧算它就是每帧两次分配。
		long energySig = ((long) System.identityHashCode(stored) << 32)
			^ (System.identityHashCode(capacity) & 0xFFFFFFFFL);
		String energy = this.textEnergy.hit(energySig);

		if (energy == null) {
			this.energyPercent = TimeWatchEnergy.percent(stored, capacity);
			energy = this.textEnergy.put(energySig, EnumChatFormatting.AQUA + String.format(
				StatCollector.translateToLocal("pe.timewatch.gui.energy"),
				TimeWatchEnergy.formatEU(stored), TimeWatchEnergy.formatEU(capacity), this.energyPercent));
		}

		int percent = this.energyPercent;

		this.drawString(this.fontRendererObj, energy, panelLeft + 8, ENERGY_Y, 0xFFFFFF);

		int barLeft = panelLeft + 8;
		// 右端让出 CACHE_RESERVE：那一段归 EMC 缓存行，进度条不许画到它底下
		int barWidth = Math.max(1, panelWidth - 16 - CACHE_RESERVE);
		int barTop = ENERGY_Y + 11;
		int filled = (int) ((long) barWidth * percent / 100L);

		this.drawRect(barLeft, barTop, barLeft + barWidth, barTop + BAR_HEIGHT, 0x66000000);

		if (filled > 0) this.drawRect(barLeft, barTop, barLeft + filled, barTop + BAR_HEIGHT, 0xAA55FF55);

		// 第二货币：蒸汽罐（mB）。罐子挂在物品 NBT 上，客户端直接读手里那只怀表
		long steamMb = TimeWatch.getSteamMB(heldStack());
		long steamSig = steamMb * 31L + TimeWatch.STEAM_CAPACITY_MB;
		String steam = this.textSteam.hit(steamSig);

		if (steam == null) {
			steam = this.textSteam.put(steamSig, EnumChatFormatting.AQUA + String.format(
				StatCollector.translateToLocal("pe.timewatch.gui.steam"),
				TimeWatch.formatSteamMB(steamMb), TimeWatch.formatSteamMB(TimeWatch.STEAM_CAPACITY_MB)));
		}

		this.drawString(this.fontRendererObj, steam,
			panelLeft + panelWidth - 8 - this.fontRendererObj.getStringWidth(steam), ENERGY_Y, 0xFFFFFF);

		drawEmcCacheRow(barTop);
	}

	private ItemStack heldStack() {
		return this.mc == null || this.mc.thePlayer == null ? null : this.mc.thePlayer.getCurrentEquippedItem();
	}

	private void drawGlobalRow() {
		this.drawRect(panelLeft, GLOBAL_Y, panelLeft + panelWidth, GLOBAL_Y + ROW_HEIGHT, 0x55303050);
		// 左边的文字与倍率格里的数都过 clampGlobal：存档里读到异常大值时，两处不该说两个数
		int speed = TimeWatchBindings.clampGlobal(globalSpeed);
		String global = this.textGlobal.hit(speed);

		if (global == null) {
			global = this.textGlobal.put(speed, EnumChatFormatting.YELLOW + String.format(
				StatCollector.translateToLocal("pe.timewatch.gui.global"), speed));
		}

		this.drawString(this.fontRendererObj, global, panelLeft + 8, GLOBAL_Y + 6, 0xFFFFFF);

		boolean editable = page == TimeWatchBindings.MODE_TILE || page == TimeWatchBindings.MODE_AE;

		String speedLabel = this.textSpeed.hit(speed);

		if (speedLabel == null) speedLabel = this.textSpeed.put(speed, "x" + speed);

		drawEditValue(GLOBAL_Y, speedLabel, editable && hoverIndex == HOVER_GLOBAL && hoverTarget == HIT_SPEED);

		// 规格 18.6 的玩家提示：机器自身缺电时怀表照样扣费，进度不推进。
		// 不写这一行，玩家会以为怀表坏了，而不是自己没拉电。
		// 它原来右对齐在面板右端，现在右端归两个槽位，所以改成紧跟在倍率文案后面。
		String warning = StatCollector.translateToLocal("pe.timewatch.gui.stall");
		int warningX = panelLeft + 8 + this.fontRendererObj.getStringWidth(global) + 12;

		this.drawString(this.fontRendererObj, EnumChatFormatting.RED + warning, warningX, GLOBAL_Y + 6, 0xFFFFFF);

		drawSlots();
	}

	// ---------------------------------------------------------------- 两个槽位（电池 / 燃料）

	/** 格的左边缘：从面板右端往左摆，燃料槽在最右。名字宽度也一起算进去，英文名不会压到隔壁。 */
	private int slotX(int index) {
		int right = panelLeft + panelWidth - 8 - SLOT_BOX;

		if (index == TimeWatchContainer.SLOT_FUEL) return right;

		int fuelNameWidth = this.fontRendererObj.getStringWidth(slotName(TimeWatchContainer.SLOT_FUEL));

		return right - (fuelNameWidth + 2 + SLOT_BOX + SLOT_GAP);
	}

	private int slotY() {
		return GLOBAL_Y + 1;
	}

	private String slotName(int index) {
		return StatCollector.translateToLocal(index == TimeWatchContainer.SLOT_BATTERY
			? "pe.timewatch.slot.battery" : "pe.timewatch.slot.fuel");
	}

	private String slotHintKey(int index) {
		return index == TimeWatchContainer.SLOT_BATTERY
			? "pe.timewatch.slot.battery.hint" : "pe.timewatch.slot.fuel.hint";
	}

	/** 命中区按整格算（含 1px 边框），与 {@link #slotX(int)} 用的是同一组数字。 */
	private int hitSlot(int mouseX, int mouseY) {
		for (int i = 0; i < TimeWatchContainer.SLOT_COUNT; i++) {
			if (inRect(mouseX, mouseY, slotX(i), slotY(), SLOT_BOX, SLOT_BOX)) return i;
		}

		return -1;
	}

	/**
	 * 两格的渲染缓存：指纹没变就复用上次构造的 ItemStack。
	 * 每帧调，但只有「槽里的东西真的变了」那一刻才 {@code readSlot}（它要解析 NBT 并 new 一个 ItemStack）。
	 */
	private void syncSlotViews() {
		ItemStack watch = heldStack();

		if (watch != slotWatch) {
			// 换了一只怀表（或手里空了）：两格的缓存整体作废
			slotWatch = watch;

			for (int i = 0; i < slotSig.length; i++) slotSig[i] = Integer.MIN_VALUE;
		}

		for (int i = 0; i < TimeWatchContainer.SLOT_COUNT; i++) {
			int sig = TimeWatchContainer.slotSignature(watch, i);

			if (sig == slotSig[i]) continue;

			slotSig[i] = sig;
			slotView[i] = TimeWatchContainer.readSlot(watch, i);
		}
	}

	/**
	 * 画两个槽位与它们的名字。物品图标用 {@code RenderItem}（与 {@code GUIEMCBuildersWand} 同一套写法：
	 * 开 GUI 光照 → 画 → 立刻恢复 GL 状态），否则后面自绘的文字会跟着物品的光照一起变暗。
	 */
	private void drawSlots() {
		syncSlotViews();

		for (int i = 0; i < TimeWatchContainer.SLOT_COUNT; i++) {
			int x = slotX(i);
			int y = slotY();
			boolean hovered = hoverTarget == HIT_SLOT && hoverIndex == i;

			this.drawRect(x, y, x + SLOT_BOX, y + SLOT_BOX, 0x88000000);

			int border = hovered ? COLOR_FOCUS : 0x55808080;

			this.drawRect(x, y, x + SLOT_BOX, y + 1, border);
			this.drawRect(x, y + SLOT_BOX - 1, x + SLOT_BOX, y + SLOT_BOX, border);
			this.drawRect(x, y + 1, x + 1, y + SLOT_BOX - 1, border);
			this.drawRect(x + SLOT_BOX - 1, y + 1, x + SLOT_BOX, y + SLOT_BOX - 1, border);

			this.drawString(this.fontRendererObj, slotName(i),
				x - 2 - this.fontRendererObj.getStringWidth(slotName(i)), GLOBAL_Y + ROW_TEXT_Y, 0xFFFFFF);

			ItemStack stack = slotView[i];

			if (stack == null) continue;

			RenderHelper.enableGUIStandardItemLighting();
			this.itemRender.renderItemAndEffectIntoGUI(this.fontRendererObj, this.mc.getTextureManager(), stack, x + 1, y + 1);
			this.itemRender.renderItemOverlayIntoGUI(this.fontRendererObj, this.mc.getTextureManager(), stack, x + 1, y + 1, null);
			RenderHelper.disableStandardItemLighting();
			GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
		}
	}

	/**
	 * 槽位的 tooltip：名字 + 这一格收什么 + 现在装的是什么。<b>只在鼠标停上去时构造</b>
	 * （否则每帧都要 new 一个 List，工具提示的代价会跟着帧率走）。
	 */
	private void drawSlotTooltip(int mouseX, int mouseY) {
		if (hoverTarget != HIT_SLOT || hoverIndex < 0 || hoverIndex >= TimeWatchContainer.SLOT_COUNT) return;

		hoverLines.clear();
		hoverLines.add(EnumChatFormatting.YELLOW + slotName(hoverIndex));
		hoverLines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal(slotHintKey(hoverIndex)));

		ItemStack stack = slotView[hoverIndex];

		if (stack != null) hoverLines.add(EnumChatFormatting.AQUA + stack.getDisplayName());

		this.drawHoveringText(hoverLines, mouseX, mouseY, this.fontRendererObj);
	}

	// ---------------------------------------------------------------- EMC 缓存行

	/**
	 * 缓存行的两种形态：
	 * <ul>
	 *   <li>有限：{@code EMC缓存 1.71K/几乎无限}（两位小数，普通字体）；</li>
	 *   <li>无限（电池槽是六级终焉之星）：{@code EMC缓存 无限/无限}，两个「无限」逐字上色。</li>
	 * </ul>
	 * 文案与逐字偏移只在「值 / 无限状态」变化时重建一次：稳态下每帧只是几次 {@code drawString}。
	 */
	private void drawEmcCacheRow(int y) {
		ItemStack watch = heldStack();
		long value = TimeWatch.getWatchEmc(watch);
		boolean infinite = TimeWatchContainer.batteryIsInfiniteStar(watch);

		if (this.emcText == null || value != this.emcShownValue || infinite != this.emcShownInfinite) {
			buildEmcLabel(value, infinite);
			this.emcShownValue = value;
			this.emcShownInfinite = infinite;
		}

		int right = panelLeft + panelWidth - 8;

		if (!infinite) {
			this.drawString(this.fontRendererObj, this.emcText,
				right - this.fontRendererObj.getStringWidth(this.emcText), y, 0xFFFFFF);
			return;
		}

		int x = right - this.emcInfWidth;

		this.drawString(this.fontRendererObj, this.emcInfPrefix, x, y, 0xFFFFFF);
		x += this.fontRendererObj.getStringWidth(this.emcInfPrefix);

		// 第一个「无限」：逐字上色
		x += drawRainbowWord(x, y);
		this.drawString(this.fontRendererObj, this.emcInfSlash, x, y, 0xFFFFFF);
		x += this.fontRendererObj.getStringWidth(this.emcInfSlash);
		// 第二个「无限」
		drawRainbowWord(x, y);
	}

	/** 逐字画缓存好的「无限」，返回它的总宽度。色环与逐字偏移都是重建时算好的。 */
	private int drawRainbowWord(int x, int y) {
		if (this.emcWordChars == null) return 0;

		// 色相相位随真实时间推进 → 颜色在字与字之间"滚动"，而不是一张静止的彩带。
		// 80 ms 一档 ≈ 每秒 12 帧的位移，比逐帧变色省眼；整数取模，零分配。
		int phase = (int) ((System.currentTimeMillis() / 80L) % RAINBOW.length);

		for (int i = 0; i < this.emcWordChars.length; i++) {
			this.drawString(this.fontRendererObj, this.emcWordChars[i],
				x + this.emcWordOffsets[i], y, RAINBOW[(i + phase) % RAINBOW.length]);
		}

		return this.emcWordWidth;
	}

	/** 重建缓存行文案与逐字偏移（值变了才走这里，不是每帧）。 */
	private void buildEmcLabel(long value, boolean infinite) {
		// 行尾那个空格拼在代码里：lang 解析器不保证保留值里的尾随空格
		String prefix = StatCollector.translateToLocal("pe.timewatch.gui.emc.prefix") + " ";

		if (!infinite) {
			this.emcText = new StringBuilder(prefix).append(TimeWatchEnergy.formatCache(value))
				.append('/').append(StatCollector.translateToLocal("pe.timewatch.gui.emc.capacity")).toString();

			return;
		}

		String word = StatCollector.translateToLocal("pe.timewatch.gui.emc.infinity");

		this.emcInfPrefix = prefix;
		this.emcInfSlash = "/";
		this.emcWordChars = new String[word.length()];
		this.emcWordOffsets = new int[word.length()];

		int cursor = 0;

		for (int i = 0; i < word.length(); i++) {
			this.emcWordChars[i] = String.valueOf(word.charAt(i));
			this.emcWordOffsets[i] = cursor;
			cursor += this.fontRendererObj.getCharWidth(word.charAt(i));
		}

		this.emcWordWidth = cursor;
		this.emcInfWidth = this.fontRendererObj.getStringWidth(prefix) + cursor
			+ this.fontRendererObj.getStringWidth(this.emcInfSlash) + cursor;
	}

	/**
	 * 预算行（规格 22.5）：<b>1..10 ms 的输入框</b>（原来那三个 1 / 2 / 5 档按钮已删除），
	 * 同时显示软刹车算出的<b>当前实际预算</b>，玩家才能看懂为什么没跑满。
	 * <p>
	 * 那个值是<b>上限</b>：服务端仍走 {@code TimeWatch.budgetNanos(player)}，MSPT 余量会把它往下压，
	 * 所以填 10 不等于「一定跑 10 ms」。
	 */
	private void drawBudgetRow() {
		this.drawRect(panelLeft, BUDGET_Y, panelLeft + panelWidth, BUDGET_Y + ROW_HEIGHT, 0x55303050);

		double currentMs = TimeWatchSyncPKT.getClientBudgetCurrentMs();
		long budgetSig = ((long) TimeWatchSyncPKT.getClientBudgetMs() << 32) ^ Double.doubleToLongBits(currentMs);
		String budget = this.textBudget.hit(budgetSig);

		if (budget == null) {
			budget = this.textBudget.put(budgetSig, EnumChatFormatting.YELLOW + String.format(
				StatCollector.translateToLocal("pe.timewatch.gui.budget"),
				TimeWatchSyncPKT.getClientBudgetMs(), currentMs));
		}

		this.drawString(this.fontRendererObj, budget, panelLeft + 8, BUDGET_Y + 6, 0xFFFFFF);
		int budgetMs = TimeWatchSyncPKT.getClientBudgetMs();
		String budgetLabel = this.textBudgetMs.hit(budgetMs);

		if (budgetLabel == null) budgetLabel = this.textBudgetMs.put(budgetMs, budgetMs + " ms");

		drawEditValue(BUDGET_Y, budgetLabel, hoverIndex == HOVER_BUDGET && hoverTarget == HIT_BUDGET);
	}

	/**
	 * AE 页的占位说明：页签、标题、绑定表都在，但加速逻辑不在这一路（另一路在研）。
	 * 明写出来，玩家才不会把「绑了但机器不动」当成怀表坏了。
	 */
	private void drawAeNotice() {
		this.drawString(this.fontRendererObj,
			EnumChatFormatting.RED + StatCollector.translateToLocal("pe.timewatch.gui.ae.pending"),
			panelLeft + 8, STATUS_Y, 0xFFFFFF);
		this.drawString(this.fontRendererObj,
			EnumChatFormatting.GRAY + StatCollector.translateToLocal("pe.timewatch.gui.ae.hint"),
			panelLeft + 8, STATUS_Y + 12, 0xFFFFFF);
	}

	/**
	 * 熔断报告（规格 22.4 动作 2）：连续超限的 tick 数、以及「加速已暂停」的状态。
	 * 熔断的判据量是<b>上一 tick 的瞬时耗时</b>（规格 22.9），所以熔断行把它排在前面显示；
	 * 100 tick 平均值放在括号里作对照 —— 它是软刹车的量，单 tick 爆炸被摊薄后往往只有二十几毫秒，
	 * 只显示它就会出现「面板说已熔断、MSPT 却远低于天花板」的矛盾。
	 * 正常时显示 MSPT 与软刹车目标，说明为什么预算会浮动。
	 */
	private void drawStatusRow() {
		boolean tripped = TimeWatchSyncPKT.getClientTripped();
		long sig = Double.doubleToLongBits(TimeWatchSyncPKT.getClientMspt())
			^ (Double.doubleToLongBits(TimeWatchSyncPKT.getClientLastTickMs()) << 1)
			^ ((long) TimeWatchSyncPKT.getClientOverloadTicks() << 17)
			^ ((long) TimeWatchSyncPKT.getClientCooldownMs() << 33)
			^ (tripped ? 0x5DEECE66DL : 0L);
		String text = this.textStatus.hit(sig);
		int color = tripped ? 0xFFFF5555 : 0xFFAAAAAA;

		if (text == null) {
			if (tripped) {
				text = String.format(StatCollector.translateToLocal("pe.timewatch.gui.status.tripped"),
					TimeWatchSyncPKT.getClientLastTickMs(),
					TimeWatchSyncPKT.getClientMspt(),
					TimeWatchSyncPKT.getClientOverloadTicks(),
					TimeWatchSyncPKT.getClientCooldownMs() / 1000.0D);
			} else {
				text = String.format(StatCollector.translateToLocal("pe.timewatch.gui.status.ok"),
					TimeWatchSyncPKT.getClientMspt(),
					TimeWatchSyncPKT.getClientTargetMspt());
			}

			text = this.textStatus.put(sig, text);
		}

		this.drawString(this.fontRendererObj, text, panelLeft + 8, STATUS_Y, color);
	}

	// 「加速上限」原来是三档按钮（点一下前进一档，1 -> 2 -> 5 -> 1），现在改成输入框：
	// 三档的表达力不够（玩家想填 3 ms 却没有那一档），而循环档位的两个辅助方法
	// （changeBudget / nextBudgetTier）连同 ProjectEConfig.TIME_WATCH_BUDGET_TIERS 的 UI 用法一起删掉。
	// 输入框的提交在 commitEditBox 的 HOVER_BUDGET 分支里：夹到 1..10 再发 ACTION_SET_BUDGET。

	private void drawRows() {
		if (rows.isEmpty()) {
			this.drawCenteredString(this.fontRendererObj,
				EnumChatFormatting.GRAY + StatCollector.translateToLocal("pe.timewatch.gui.empty"),
				this.width / 2, LIST_TOP + 10, 0xFFFFFF);
			return;
		}

		int limit = limitY();
		int y = LIST_TOP;

		for (int i = firstRow; i < rows.size(); i++) {
			Row row = rows.get(i);
			int height = rowHeight(row);

			if (y + height > limit) break;

			if (row.isHeader()) {
				drawSectionHeader(row.type, row.count, y);
			} else {
				drawBindingRow(row.bindingIndex, y);
			}

			y += height;
		}
	}

	private void drawSectionHeader(int type, int count, int y) {
		this.drawRect(panelLeft, y, panelLeft + panelWidth, y + HEADER_HEIGHT, 0x44000000);
		this.drawString(this.fontRendererObj,
			EnumChatFormatting.YELLOW + String.format(StatCollector.translateToLocal(sectionKey(type)), count),
			panelLeft + 8, y + 3, 0xFFFFFF);
	}

	private static String sectionKey(int type) {
		return type == TimeWatchBindings.TYPE_POWER_SOURCE
			? "pe.timewatch.gui.section.source"
			: "pe.timewatch.gui.section.accelerate";
	}

	private void drawBindingRow(int index, int y) {
		if (index < 0 || index >= bindings.size()) return;

		TimeWatchBindings.Binding binding = bindings.get(index);
		boolean hovered = hoverIndex == index;
		boolean highlighted = highlightIndex == index;

		this.drawRect(panelLeft, y, panelLeft + panelWidth, y + ROW_HEIGHT, hovered ? 0x55303050 : 0x33000000);

		// 高亮（潜行右键定位进来的那一行）：整行底色 + 标签用亮黄，玩家一眼看出「就是这一条」。
		// 鼠标移到标签上就清掉（见 clearHighlightOnHover），所以它不会一直赖着
		if (highlighted) {
			this.drawRect(panelLeft, y, panelLeft + panelWidth, y + ROW_HEIGHT, 0x55FFCC00);
			this.drawRect(panelLeft, y, panelLeft + 2, y + ROW_HEIGHT, 0xFFFFCC00);
		}

		this.drawString(this.fontRendererObj,
			EnumChatFormatting.AQUA + StatCollector.translateToLocal("pe.timewatch.gui.dim") + " " + binding.getDimension(),
			panelLeft + 8, y + 6, 0xFFFFFF);
		// 名称 + 坐标：名字由服务端算好随快照下发，trimStringToWidth 保证再长也压不到「-」按钮
		this.drawString(this.fontRendererObj,
			(highlighted ? EnumChatFormatting.YELLOW : "")
				+ this.fontRendererObj.trimStringToWidth(bindingCaption(index), coordWidth()),
			panelLeft + 56, y + 6, 0xFFFFFF);

		drawEditValue(y, bindingLabel(binding), hovered && hoverTarget == HIT_SPEED);
		drawExtreme(y, binding.isExtreme(), hovered && hoverTarget == HIT_EXTREME);
		drawRemove(y, hovered && hoverTarget == HIT_REMOVE);
		drawSiphon(y, binding.isSiphon(), hovered && hoverTarget == HIT_SIPHON);
		drawAccel(y, index, hovered && hoverTarget == HIT_ACCEL);
	}

	/**
	 * 一行左侧的文本，格式 {@code 名称(x,y,z)}；没有名字（区块没加载 / 解析不出）时只剩坐标。
	 */
	private String bindingCaption(int index) {
		TimeWatchBindings.Binding binding = bindings.get(index);
		String coords = "(" + binding.getX() + "," + binding.getY() + "," + binding.getZ() + ")";
		String name = bindingName(index);

		return name.isEmpty() ? coords : name + coords;
	}

	/**
	 * 绑定的显示名：<b>不在客户端现查方块</b>（那块区块可能根本没加载），只用服务端下发的两份数据。
	 * GT 机器名下发的是未本地化 key，用客户端自己的语言翻；翻不出来退回服务端算好的文本。
	 */
	private String bindingName(int index) {
		String key = TimeWatchSyncPKT.getClientNameKey(index);

		if (!key.isEmpty() && StatCollector.canTranslate(key)) return StatCollector.translateToLocal(key);

		return TimeWatchSyncPKT.getClientNameText(index);
	}

	/** 左侧文本的可用宽度：一直用到倍率区左边 4 像素，名字再长也不会溢出到别的控件上 */
	private int coordWidth() {
		return Math.max(COORD_WIDTH, editBoxX() - 4 - (panelLeft + 56));
	}

	/**
	 * [汲取] 开关：开=绿底 + 亮绿字，关=灰底 + 深灰字，颜色与文案<b>两处都不同</b>，一眼能看出状态。
	 * 开关状态本身来自服务端快照（玩家数据持久化），所以关掉游戏再回来还是同一个状态。
	 */
	private void drawSiphon(int y, boolean on, boolean hovered) {
		int top = siphonY(y);

		this.drawRect(siphonX(), top, siphonX() + SIPHON_WIDTH, top + SIPHON_HEIGHT,
			on ? 0xAA227722 : (hovered ? 0xAA444444 : 0x55222222));
		this.drawCenteredString(this.fontRendererObj,
			(on ? EnumChatFormatting.GREEN : EnumChatFormatting.DARK_GRAY)
				+ StatCollector.translateToLocal(on ? "pe.timewatch.gui.siphon.on" : "pe.timewatch.gui.siphon.off"),
			siphonX() + SIPHON_WIDTH / 2, top + 2, 0xFFFFFF);

		String hint = StatCollector.translateToLocal("pe.timewatch.gui.siphon.hint");
		int hintX = siphonX() + SIPHON_WIDTH + 6;
		int room = editBoxX() - 4 - hintX;

		if (room > 8) this.drawString(this.fontRendererObj,
			this.fontRendererObj.trimStringToWidth(EnumChatFormatting.GRAY + hint, room), hintX, top + 2, 0xFFFFFF);
	}

	/**
	 * 一条绑定的倍率标签：速度为 0 就是「跟随通用」（显示通用倍率当前值），大于 0 就是「自定义」（规格 17.3）。
	 * 这里显示的是<b>配置</b>值，不是生效值：存着 200 而极限没开时，左边写着 x200、「极限」按钮是暗的，
	 * 两处合起来才是完整信息——按生效值写 x16 反而会让玩家以为自己的 200 被改掉了。上限抬到 256 后 "=256" 也放得下。
	 */
	private String bindingLabel(TimeWatchBindings.Binding binding) {
		int own = binding.getSpeed();

		if (own <= TimeWatchBindings.FOLLOW_SPEED)
			return "=" + TimeWatchBindings.clampGlobal(globalSpeed);

		return "x" + own;
	}

	private void drawExtreme(int y, boolean on, boolean hovered) {
		this.drawRect(extremeX(), y, extremeX() + EXTREME_WIDTH, y + ROW_HEIGHT,
			on ? 0xAACC6600 : (hovered ? 0xAA553300 : 0x55AA0000));
		this.drawCenteredString(this.fontRendererObj,
			(on ? EnumChatFormatting.YELLOW : EnumChatFormatting.GRAY)
				+ StatCollector.translateToLocal("pe.timewatch.gui.extreme"),
			extremeX() + EXTREME_WIDTH / 2, y + 6, 0xFFFFFF);
	}

	/**
	 * 一行的倍率显示。这一行正在编辑时什么都不画：框自己会把数字和光标画在同一块位置，
	 * 两边都画就成了两层数字叠在一起。
	 */
	private void drawEditValue(int y, String label, boolean hovered) {
		if (editBoxTarget != EDIT_BOX_NONE && this.editBox.yPosition - ROW_TEXT_Y == y) return;

		if (hovered) {
			this.drawRect(editBoxX(), y, editBoxX() + EDIT_BOX_WIDTH, y + ROW_HEIGHT, COLOR_SPEED_HOVER);
		}

		// 64px 一行装得下 =256 / x256 / "5 ms"，居中后离「极限」列还有余量
		this.drawCenteredString(this.fontRendererObj, EnumChatFormatting.WHITE + label,
			editBoxX() + EDIT_BOX_WIDTH / 2, y + ROW_TEXT_Y, 0xFFFFFF);
	}

	/**
	 * 共享输入框本体。面板是纯图元自绘，所以框只画文字与光标，聚焦边框由这里补上——
	 * 不补的话聚焦与不聚焦长得一样，玩家不知道键位现在是进了框还是还在面板上。
	 */
	private void drawEditBox() {
		if (editBoxTarget == EDIT_BOX_NONE || this.editBox == null) return;

		int x = this.editBox.xPosition;
		int y = this.editBox.yPosition;
		int right = x + this.editBox.width;
		int bottom = y + this.editBox.height;

		this.drawRect(x - 1, y - 1, right + 1, y, COLOR_FOCUS);
		this.drawRect(x - 1, bottom, right + 1, bottom + 1, COLOR_FOCUS);
		this.drawRect(x - 1, y, x, bottom, COLOR_FOCUS);
		this.drawRect(right, y, right + 1, bottom, COLOR_FOCUS);
		this.editBox.drawTextBox();
	}

	private void drawRemove(int y, boolean hovered) {
		this.drawRect(removeX(), y + 3, removeX() + REMOVE_WIDTH, y + 3 + REMOVE_HEIGHT, hovered ? 0xAAFF5555 : 0x55AA0000);
		this.drawCenteredString(this.fontRendererObj,
			EnumChatFormatting.WHITE + StatCollector.translateToLocal("pe.timewatch.gui.remove"),
			removeX() + REMOVE_WIDTH / 2, y + 6, 0xFFFFFF);
	}

	private void drawFooter() {
		if (usesBindingList() && pageCount() > 1) {
			int pageIndex = firstRow / rowsPerPage + 1;
			int pages = pageCount();
			long sig = ((long) pageIndex << 32) ^ pages;
			String indicator = this.textPage.hit(sig);

			if (indicator == null) {
				indicator = this.textPage.put(sig, EnumChatFormatting.GRAY + String.format(
					StatCollector.translateToLocal("pe.timewatch.gui.page"), pageIndex, pages));
			}

			this.drawCenteredString(this.fontRendererObj, indicator, this.width / 2, this.height - 30, 0xFFFFFF);
		}

		// 页脚提示只跟页有关（四页四种文案），不必每帧去语言表里再查一遍
		String hint = this.textFooter.hit(page);

		if (hint == null) {
			hint = this.textFooter.put(page, EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal(footerKey()));
		}

		this.drawCenteredString(this.fontRendererObj, hint, this.width / 2, this.height - 18, 0xFFFFFF);
	}

	private boolean usesBindingList() {
		return page == TimeWatchBindings.MODE_TILE || page == TimeWatchBindings.MODE_AE;
	}

	private String footerKey() {
		return switch (TimeWatchBindings.clampMode(page)) {
			case TimeWatchBindings.MODE_WORLD -> "pe.timewatch.gui.hint.world";
			case TimeWatchBindings.MODE_TEMP -> "pe.timewatch.gui.hint.temp";
			case TimeWatchBindings.MODE_AE -> "pe.timewatch.gui.hint.ae";
			default -> "pe.timewatch.gui.hint";
		};
	}
}
