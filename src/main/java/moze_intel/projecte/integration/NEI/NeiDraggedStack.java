package moze_intel.projecte.integration.NEI;

import codechicken.nei.LayoutManager;
import codechicken.nei.PanelWidget;
import cpw.mods.fml.common.Loader;
import net.minecraft.item.ItemStack;

/**
 * NEI 拖拽中的「幽灵物品」。
 *
 * <p>从物品面板拖出来的那件东西**不在玩家光标栈里**——`inventory.getItemStack()` 对这路拖拽始终是 null，
 * 只有从背包里抓起的真实物品才走光标栈。幽灵挂在**发起拖拽的那个面板控件**上，也就是
 * {@code codechicken.nei.PanelWidget.draggedStack}（public 实例字段）。
 *
 * <p>字段与入口都取自本机实际装的那份 NEI 用 {@code javap} 实测，不是凭记忆：
 * {@code NotEnoughItems-2.8.44-GTNH.jar} 里
 * {@code PanelWidget.draggedStack : ItemStack}、
 * {@code LayoutManager.itemPanel : ItemPanel}、
 * {@code LayoutManager.bookmarkPanel : BookmarkPanel}。
 *
 * <p>**不要**去查物品面板的两个子页（历史 / 可合成）：{@code ItemHistoryPanel} 与
 * {@code ItemCraftablesPanel} 的父类是 {@code AbstractSubpanel extends Widget}，**不是** {@code PanelWidget}，
 * 它们没有 {@code draggedStack} 字段（只有一个签名不同的 {@code getDraggedStackWithQuantity(ItemStack)}）。
 * 按「都继承 PanelWidget」去写会直接编译失败——第一次就是这么错的。
 *
 * <p>NEI 是 {@code compileOnly} 软依赖：整个访问跟在 {@link #NEI_PRESENT} 后面，没装 NEI 的整合包不会去解析
 * 这些类（形状同 {@code TransmutationContainer} 的 {@code NEI_PRESENT}）。
 */
public final class NeiDraggedStack {

	private static final boolean NEI_PRESENT = Loader.isModLoaded("NotEnoughItems");

	/** 当前正在被拖拽的那件幽灵物品；没有在拖、或没装 NEI 时返回 null。 */
	public static ItemStack current() {
		if (!NEI_PRESENT) return null;

		ItemStack stack = draggedFrom(LayoutManager.itemPanel);
		if (stack != null) return stack;
		return draggedFrom(LayoutManager.bookmarkPanel);
	}

	// 两个面板的泛型参数各不相同，这里只关心它们共有的那一个字段，用原始类型最省事
	@SuppressWarnings("rawtypes")
	private static ItemStack draggedFrom(PanelWidget panel) {
		return panel == null ? null : panel.draggedStack;
	}

	private NeiDraggedStack() {}
}
