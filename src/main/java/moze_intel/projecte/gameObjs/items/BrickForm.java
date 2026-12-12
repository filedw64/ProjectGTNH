package moze_intel.projecte.gameObjs.items;

import net.minecraft.item.ItemStack;

/**
 * 暗/红物质砖模板：木头砖模板的消耗品替代品，合成时留在格子里并掉耐久。
 * <p>
 * 模板本身不消耗材料，因此返还哪个 stack 必须自己算：暗物质版按原版木模板的比例放大
 * （300 次 × 16 = 4800）后自毁，红物质版把它当成无限工具，永不磨损、永不自毁。
 */
public class BrickForm extends ItemPE
{
	private final boolean infinite;

	/**
	 * @param infinite true = 红物质版（无耐久条、不消耗），false = 暗物质版（4800 次后消失）
	 */
	public BrickForm(boolean infinite)
	{
		this.infinite = infinite;
		this.setUnlocalizedName(infinite ? "brickform_red" : "brickform_dark");
		this.setTextureName(infinite ? "projecte:brickform_red" : "projecte:brickform_dark");
		this.setMaxStackSize(1);
		// 暗物质版要耐久条；红物质版给 0 让原版不画条，也不参与修复
		this.setMaxDamage(infinite ? 0 : 4800);
		this.setNoRepair();
	}

	/**
	 * 供配方/兼容层判类型用：不改签名，另一侧只认这两个类。
	 */
	public static boolean isBrickForm(ItemStack stack)
	{
		return stack != null && stack.getItem() instanceof BrickForm;
	}

	@Override
	public boolean hasContainerItem(ItemStack stack)
	{
		return true;
	}

	@Override
	public boolean doesContainerItemLeaveCraftingGrid(ItemStack stack)
	{
		return false;
	}

	@Override
	public ItemStack getContainerItem(ItemStack stack)
	{
		ItemStack copy = stack.copy();
		copy.stackSize = 1;

		if (infinite) return copy;

		// 原版木模板的语义：damage 到上限就自毁；因此这里必须用 copy 自增后再判断，不能改原 stack
		if (copy.getItemDamage() < copy.getMaxDamage())
		{
			copy.setItemDamage(copy.getItemDamage() + 1);
			return copy;
		}
		return null;
	}
}
