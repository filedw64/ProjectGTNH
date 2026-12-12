package moze_intel.projecte.integration.NEI;

import codechicken.nei.recipe.GuiRecipeButton;
import codechicken.nei.recipe.NEIRecipeWidget;
import codechicken.nei.recipe.RecipeHandlerRef;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ArcaneStructureFillPKT;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.MinecraftForge;

import java.util.List;
import java.util.Map;

/**
 * NEI 多方块结构页上的「按结构填料」按钮：点了就把该结构需要的方块（含数量）送进奥术转化桌的存储区。
 *
 * <h2>什么时候出现</h2>
 * 三个条件同时成立才加按钮：① 当前页是 blockrenderer 的多方块页；② 玩家此刻开着奥术转化桌（别的容器没有存储区）；
 * ③ 能拿到该页的 {@code IConstructable}。任一不成立就什么都不做 —— 尤其是拿不到结构时，绝不能加一个点了会崩的按钮。
 *
 * <h2>为什么必须 LOWEST</h2>
 * blockrenderer6343 自己订阅同一个事件的两条：{@code MultiblockHandler.onPostOverlay} 在默认优先级上对
 * 多方块页执行 {@code event.buttonList.clear()}。注册在 NORMAL/LOW 时我们加的按钮会被它当场清掉，
 * 所以这里固定 {@link EventPriority#LOWEST}，保证清表之后才轮到我们。
 *
 * <h2>软依赖</h2>
 * 这个类的全部方法签名与字段都只碰 NEI 的类型；blockrenderer / structurelib / GT 一个都没引（都在
 * {@link PeStructureBlocks} 里按类名反射）。缺 NEI 时 {@link #register()} 根本不会被调用，这个类也就不会被解析。
 */
public final class PeStructureFillHandler {

	/** 按钮文案（zh_CN / en_US 各一条，键名一致）：只有这一条，12×12 的按钮上画的是 ASCII 字形。 */
	private static final String LANG_KEY = "pe.nei.structure_fill";

	/** 按钮上画的字形：{@code GuiFavoriteButton} 同样用单字符（"❤"）当 displayString，12px 按钮放不下整句。 */
	private static final String LABEL = "E";

	private static final int ID_BASE = 240;


	private static boolean registered;

	/** 由 {@code PacketHandler.register()} 在 preInit 调一次（那边已按 NEI 是否加载把入口挡住）。 */
	public static void register() {
		if (registered) return;
		registered = true;
		MinecraftForge.EVENT_BUS.register(new PeStructureFillHandler());
		PELogger.logInfo("PE arcane structure-fill button registered");
	}

	private PeStructureFillHandler() {}

	@SubscribeEvent(priority = EventPriority.LOWEST)
	public void onUpdateRecipeButtons(GuiRecipeButton.UpdateRecipeButtonsEvent.Post event) {
		try {
			addButton(event);
		} catch (Throwable t) {
			// 这个事件在 GUI 线程、每页一次：任何异常都只吃掉自己，不能让 NEI 的按钮布局整体炸掉
			PELogger.logDebug("PE structure fill button skipped: " + t);
		}
	}

	private void addButton(GuiRecipeButton.UpdateRecipeButtonsEvent.Post event) {
		NEIRecipeWidget widget = event.recipeWidget;
		if (widget == null || event.buttonList == null) return;

		RecipeHandlerRef ref = widget.getRecipeHandlerRef();
		if (ref == null || ref.handler == null || ref.recipeIndex < 0) return;

		// ① 非结构页：这里回绝，连反射都不进
		if (!PeStructureBlocks.isMultiblockHandler(ref.handler)) return;

		// ② 玩家没开着奥术桌：没有可填的存储区
		EntityPlayer player = Minecraft.getMinecraft().thePlayer;
		// 奥术桌是否真开着交给服务端判：NEI 页面上 openContainer 是它自己的占位容器 ContainerRecipe，
		// 实测过没有指回真容器的字段，客户端判不出来（判了就是恒假、按钮永远不出现）
		if (player == null) return;

		// ③ 拿不到 IConstructable（反射失败 / 页码越界）：不加按钮，也就不存在点了会崩的路径
		if (PeStructureBlocks.constructableAt(ref.handler, ref.recipeIndex) == null) return;

		// 坐标沿用 NEI 自己的默认位置（NEIRecipeWidget.getDefatulButtons 的同一算式）：页面右下角、
		// 右边缘左侧一个按钮宽。多方块页上那几个位置本来被 blockrenderer 清空了，正好空出来。
		// 位置：并到 blockrenderer 自己那排按钮的同一行（它的 addButtonInRow 用 y=136、x=145-22*(i%2)），
		// 所以我们取 x=167（?/P 那一簇的右边一格）、y=136。原先放在页面右下角 (156,156) 与那簇隔了老远，
		// 小屏上尤其显得孤立。w/h 未初始化（=0）时仍夹到组件内，绝不画到外面。
		int w = widget.w > 40 ? widget.w : 200;
		int h = widget.h > 40 ? widget.h : 200;
		int x = Math.min(167, w - GuiRecipeButton.BUTTON_WIDTH - 2);
		int y = Math.min(136, h - GuiRecipeButton.BUTTON_HEIGHT - 2);

		event.buttonList.add(new FillButton(ref, x, y, ref.handler, ref.recipeIndex));
	}

	/** 12×12 的 NEI 配方按钮：悬停给整句文案，左键把当前结构送进存储区。 */
	private static final class FillButton extends GuiRecipeButton {

		private final Object multiblockHandler;
		private final int recipeIndex;

		FillButton(RecipeHandlerRef ref, int x, int y, Object handler, int recipeIndex) {
			super(ref, x, y, ID_BASE + recipeIndex, LABEL);
			this.multiblockHandler = handler;
			this.recipeIndex = recipeIndex;
		}

		@Override
		public List<String> handleTooltip(List<String> currenttip) {
			currenttip.add(StatCollector.translateToLocal(LANG_KEY));
			return currenttip;
		}

		@Override
		public Map<String, String> handleHotkeys(int mousex, int mousey, Map<String, String> hotkeys) {
			return hotkeys;
		}

		@Override
		public void lastKeyTyped(char keyChar, int keyID) {}

		@Override
		public void drawItemOverlay() {}

		@Override
		public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
			// NEI 在 NEIRecipeWidget.handleClick 里逐按钮调 mousePressed，命中后自己播音效，所以动作挂在这里
			if (!super.mousePressed(mc, mouseX, mouseY)) return false;
			requestFill();
			return true;
		}

		private void requestFill() {
			try {
				EntityPlayer player = Minecraft.getMinecraft().thePlayer;
				// 页面开着不动、玩家把奥术桌关了又开别的容器：点之前再判一次，容器不对就什么都不发
				if (player == null) return;

				List<List<ItemStack>> rows = PeStructureBlocks.collect(multiblockHandler, recipeIndex);
				if (rows == null || rows.isEmpty()) {
					return;
				}

				// 只发候选表，收不收钱、扣哪一格背包全在服务端 pe$fill 里重算
				PacketHandler.sendToServer(new ArcaneStructureFillPKT(rows));
			} catch (Throwable t) {
				PELogger.logDebug("PE structure fill request failed: " + t);
			}
		}
	}

}
