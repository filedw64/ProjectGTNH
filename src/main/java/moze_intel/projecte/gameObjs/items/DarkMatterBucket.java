package moze_intel.projecte.gameObjs.items;

/**
 * 暗物质桶：4 种流体 × 每种 640_000 mB，三档里唯一能在世界里收/倒的（普通右键收源方块、抽储罐、倒出选中流体）。
 * <p>
 * 它还顶替「水桶」进合成台：{@code CraftingManagerWaterBucketMixin} 把持有 >=1000 mB 水的它当成原版水桶去匹配，
 * {@code SlotCraftingWaterBucketMixin} 在取走成品时扣 1000 mB 并把桶留在格子里。
 * <p>
 * <b>这里绝不能实现「容器返还」那一组覆盖</b>（{@code Item} 上问「这个原料要不要还回来」的那几个方法）：原版对合成
 * 网格里的每一个原料都会问一次，而「红物质桶」那条配方正是把本物品当普通原料用的（{@code ObjHandler.java:779-786}）
 * ——一旦实现，桶里有水时原版就会把桶还回来，4 个红物质无限换红物质桶。留格与扣水由上面那两条注入按"这次合成是不是靠
 * 水桶替身成立"决定，普通原料身份下本物品必须被原版正常消耗。
 * {@code WaterBucketCraftingSeatTest#theBucketNoLongerHandsItselfBackAsAContainerItem} 用字节断言把这一条钉住了。
 */
public class DarkMatterBucket extends FluidBucket
{
	public DarkMatterBucket()
	{
		super("dark_matter_bucket", 4, 640_000);
	}

	@Override
	protected boolean hasWorldInteraction()
	{
		return true;
	}
}
