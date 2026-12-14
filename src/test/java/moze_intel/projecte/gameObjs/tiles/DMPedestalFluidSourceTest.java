package moze_intel.projecte.gameObjs.tiles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;

import org.junit.Ignore;
import org.junit.Test;

import moze_intel.projecte.api.item.IPedestalItem;
import moze_intel.projecte.gameObjs.items.IPedestalFluidSource;

/**
 * 台座作为无限流体源的对外契约：{@code DMPedestalTile} 实现 {@link IFluidHandler}，
 * 槽内物品实现 {@link IPedestalFluidSource} 时台座即为源。
 *
 * <p><b>是否激活与流体无关</b>：空槽、或槽里是只实现 {@code IPedestalItem} 的饰品时台座不供流，
 * 但只要放的是供流饰品，<em>不点激活也供流</em>——所以本类全程不调用 {@code setActive}。</p>
 *
 * <p><b>本 JVM 造不出 {@code FluidStack}，所以「连抽两次各 1000」这一条只能 {@link Ignore}。</b>
 * {@code FluidStack} 的每个构造器都要过 {@code FluidRegistry}（{@code FluidStack(Fluid,int)} 调
 * {@code isFluidRegistered}/{@code makeDelegate}，{@code FluidStack(int,int)} 调 {@code getFluid(int)}），
 * 而 {@code FluidRegistry} 的静态块在本仓库的裸 JUnit JVM 里初始化失败。实测原文：
 * {@code java.lang.ExceptionInInitializerError at net.minecraftforge.fluids.FluidStack.<init>(FluidStack.java:38)}，
 * 紧随其后的用例是 {@code java.lang.NoClassDefFoundError: Could not initialize class
 * net.minecraftforge.fluids.FluidRegistry}。同理 {@code FluidStack.getFluid()} 也走
 * {@code fluidDelegate.get()}，所以任何「真造一个 FluidStack」的断言在这里都跑不了。</p>
 */
public class DMPedestalFluidSourceTest
{
	/** 与两个护符的 {@code getCapacity} 逐字一致（{@code EvertideAmulet.java:185}）。 */
	private static final int CAPACITY = 1073741823;

	/** 一个不注册进 {@code FluidRegistry} 的流体对象：本类的用例只用它做参数与身份比较。 */
	private static final Fluid FLUID = new Fluid("test_water");

	/** 只实现 {@code IPedestalItem} 的普通饰品（可以放上台座，但它不供流）。 */
	private static class PlainPedestalItem extends Item implements IPedestalItem
	{
		@Override
		public void updateInPedestal(World world, int x, int y, int z) {}

		@Override
		public List<String> getPedestalDescription() {
			return new ArrayList<>();
		}
	}

	/** 同时实现 {@code IPedestalFluidSource}：放上台座即成为无限源，无需激活。 */
	private static class FluidPedestalItem extends PlainPedestalItem implements IPedestalFluidSource
	{
		@Override
		public FluidStack getPedestalFluid(ItemStack stack) {
			return new FluidStack(FLUID, CAPACITY);
		}
	}

	private static DMPedestalTile pedestalWith(Item item)
	{
		DMPedestalTile tile = new DMPedestalTile();
		tile.setInventorySlotContents(0, new ItemStack(item, 1));
		return tile;
	}

	/** 1. 台座现在是对外可抽的流体处理器。 */
	@Test
	public void pedestalImplementsIFluidHandler()
	{
		assertTrue("DMPedestalTile 必须实现 IFluidHandler",
			IFluidHandler.class.isAssignableFrom(DMPedestalTile.class));
	}

	/** 2. 空槽：既抽不出，也灌不进，且宣告零个储罐（与是否激活无关）。 */
	@Test
	public void emptyPedestalIsNotASource()
	{
		DMPedestalTile tile = new DMPedestalTile();

		assertFalse("空槽时不能抽", tile.canDrain(ForgeDirection.UP, FLUID));
		assertNull("空槽时 drain 必须为 null", tile.drain(ForgeDirection.UP, 1000, false));
		assertEquals("空槽时不该宣告储罐", 0, tile.getTankInfo(ForgeDirection.UP).length);
		assertEquals("台座不是槽，fill 恒 0", 0, tile.fill(ForgeDirection.UP, null, true));
		assertFalse("台座不是槽，canFill 恒 false", tile.canFill(ForgeDirection.UP, FLUID));
	}

	/**
	 * 3. 只插护符、<b>不点亮台座</b>：连抽两次各得 1000 —— 「无限」的证明。
	 *
	 * <p>本 JVM 里跑不了：{@code drain} 的两端（桩的 {@code getPedestalFluid} 与台座内部的
	 * {@code new FluidStack(src.getFluid(), n)}）都要构造 {@code FluidStack}，而它必然触到
	 * {@code FluidRegistry}。落在这里而不是删掉，是为了让「该测什么」留在代码里。</p>
	 */
	@Test
	@Ignore("FluidStack 构造器必然初始化 FluidRegistry，后者在本仓库裸 JUnit JVM 里 "
		+ "ExceptionInInitializerError(FluidStack.java:38) / 之后 NoClassDefFoundError: "
		+ "Could not initialize class net.minecraftforge.fluids.FluidRegistry")
	public void pedestalWithFluidItemDrainsUnlimitedWithoutActivation()
	{
		DMPedestalTile tile = pedestalWith(new FluidPedestalItem());

		assertTrue("插上供流饰品后应能抽，且不需要激活", tile.canDrain(ForgeDirection.UP, FLUID));

		FluidStack first = tile.drain(ForgeDirection.UP, 1000, false);
		FluidStack second = tile.drain(ForgeDirection.UP, 1000, false);

		assertNotNull("第一次 drain 不该为 null", first);
		assertNotNull("第二次 drain 不该为 null", second);
		assertEquals("第一次抽 1000", 1000, first.amount);
		assertEquals("第二次仍抽 1000（不扣存量）", 1000, second.amount);
		assertSame("流体身份应原样传出", FLUID, first.getFluid());
		assertSame("流体身份应原样传出", FLUID, second.getFluid());
	}

	/**
	 * 4. 插着供流饰品（未激活）仍然拒绝灌入。
	 *
	 * <p>降级说明：原本想传一个真 {@code FluidStack} 当请求体，但那要构造 {@code FluidStack}（同上跑不了），
	 * 所以这里传 {@code null} 请求体——{@code fill} 的实现是无条件 {@code return 0}，不读入参，
	 * 因此这条仍然钉住「往台座灌永远 0」和「canFill 恒 false」两个契约。</p>
	 */
	@Test
	public void pedestalRefusesFill()
	{
		DMPedestalTile tile = pedestalWith(new FluidPedestalItem());

		assertEquals("台座不是槽，fill 恒 0", 0, tile.fill(ForgeDirection.UP, null, true));
		assertFalse("台座不是槽，canFill 恒 false", tile.canFill(ForgeDirection.UP, FLUID));
	}

	/** 5. 只实现 IPedestalItem、不实现 IPedestalFluidSource 的饰品：依然无源（与是否激活无关）。 */
	@Test
	public void pedestalItemWithoutFluidSourceIsNotASource()
	{
		DMPedestalTile tile = pedestalWith(new PlainPedestalItem());

		assertFalse("普通饰品的台座不是流体源", tile.getStackInSlot(0).getItem() instanceof IPedestalFluidSource);
		assertEquals("无源时不该宣告储罐", 0, tile.getTankInfo(ForgeDirection.UP).length);
		assertNull("无源时 drain 必须为 null", tile.drain(ForgeDirection.UP, 1000, false));
	}
}
