package moze_intel.projecte.gameObjs.items;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/**
 * 「放进暗物质台座后，台座就成为一个无限流体源」的内部互操作接口。
 *
 * <p><b>不需要台座已激活</b>：只要槽里是供流饰品，台座就对外供流，并每 tick 主动把流体推给相邻容器。</p>
 * <p>台座侧只认这一个接口，自己不认识任何具体护符、也不引用 {@code FluidRegistry}——
 * 流体身份完全由物品给出，所以新增一种「会供流的台座饰品」不需要改 {@code DMPedestalTile}。</p>
 *
 * <p><b>为什么不加进 {@code api/item/IPedestalItem}。</b>{@code api/package-info.java} 的
 * {@code apiVersion = "7"} 规定任何 api 变更都要 +1，而本能力不对外承诺（只服务本模组内的台座与两个护符）。
 * 本工程给「模组内部互操作」用的先例是同类接口直接放在 {@code gameObjs/items/} 下
 * （{@code IFireProtector} / {@code IFlightProvider} / {@code IStepAssister}）。</p>
 */
public interface IPedestalFluidSource {
	/** 本物品在台座上供出的流体（不要求已激活）；null = 不供。amount 即台座对外宣告的容量。 */
	FluidStack getPedestalFluid(ItemStack stack);
}
