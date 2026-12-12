package moze_intel.projecte.api.item;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

/**
 * 模式列表型物品：除了"按切换键循环到下一个模式"（{@link IModeChanger}）之外，还能被点名跳到第 N 个模式。
 *
 * <p>存在的理由：{@code GUIGemConfig} 的手持物品页签要把模式画成一张可点选的表，而 {@link IModeChanger}
 * 只有"下一个"这一个动作，也没有"一共有几个模式"的查询入口。有了本接口，面板可以画出「2/5」并直接跳到第 5 个，
 * 不必连按五次。</p>
 *
 * <p>四个方法都必须是<b>幂等且可重复调用</b>的：面板每帧都会查询一遍。<b>写入只许发生在
 * {@link #setSelectableMode}</b>，且判定（越界、是不是这个物品）由实现自己负责——面板只发"我要第 N 个"。</p>
 *
 * <p>与 {@link IModeChanger#getMode} 的关系：同一个物品上两者必须指向同一个模式值。方法名不能复用
 * {@code getMode}，因为 {@link IModeChanger#getMode} 返回 {@code byte} 而这里返回 {@code int}，
 * 同名不同返回类型在 Java 里无法同时实现。</p>
 */
public interface IModeSelectable
{
	/** 模式总数；没有任何模式时返回 0。 */
	int getSelectableModeCount(ItemStack stack);

	/** 当前模式序号（0 起），与 {@link IModeChanger#getMode} 同源。 */
	int getSelectableMode(ItemStack stack);

	/** 第 {@code index} 个模式的显示名（已本地化）；越界返回空串而不是抛异常。 */
	String getSelectableModeName(ItemStack stack, int index);

	/**
	 * 直接跳到第 {@code index} 个模式。越界或物品不匹配时什么都不做。
	 * 由服务端调用（客户端只发 {@code ToolModePKT}）。
	 */
	void setSelectableMode(EntityPlayer player, ItemStack stack, int index);
}
