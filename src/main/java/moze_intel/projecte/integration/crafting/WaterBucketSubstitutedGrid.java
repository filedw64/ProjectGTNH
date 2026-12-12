package moze_intel.projecte.integration.crafting;

import moze_intel.projecte.gameObjs.items.DarkMatterBucket;
import moze_intel.projecte.utils.MultiFluidStorage;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;

/**
 * 真实合成网格的只读替身：持有水的暗物质桶所在的槽换成原版水桶，其余槽是拷贝。真实网格一个字节都不写。
 *
 * <p><b>为什么这个类必须在 mixin 包外面。</b>{@code CraftingManagerWaterBucketMixin} 的注入体会在运行期 {@code new}
 * 它，而注入代码合并进的是 {@code net.minecraft.item.crafting.CraftingManager}——对它来说这是一次"外部直接引用"。
 * Mixin 的 transformer 会拦下对声明在 mixin 包（{@code mixins.ProjectE.json} 的 {@code package}）里的任何类的直接加载，
 * 抛 {@code IllegalClassLoadError: … is in a defined mixin package … and cannot be referenced directly}，玩家一打开
 * 工作台就崩。同类事故已在本仓库发生过两次，最近一次见 {@code integration.dreamcraft.BrickFormSubstitutedGrid} 的注释。
 *
 * <p><b>为什么类和构造器都必须 public。</b>上面那句"外部直接引用"是字面意义上的包边界：调用点在
 * {@code net.minecraft.item.crafting}（以及 {@code integration.crafting} 自己的匹配入口），包级可见的类和构造器它都
 * 够不着（{@code IllegalAccessError}）。
 */
public class WaterBucketSubstitutedGrid extends InventoryCrafting {

    /** 一次合成要耗掉的水量（mB），与原版一桶等量。 */
    public static final int CRAFT_COST = 1000;

    private final InventoryCrafting source;

    public WaterBucketSubstitutedGrid(InventoryCrafting source) {
        // 宽取槽位数、高取 1：只决定本地数组长度（下面按槽位下标逐个写），行列查法由 getStackInRowAndColumn 覆盖。
        // 第一个参数不能给 null——写槽位会回调 Container.onCraftMatrixChanged（inventory/InventoryCrafting.java:129-133）。
        super(new NoopContainer(), source.getSizeInventory(), 1);
        this.source = source;
        for (int slot = 0; slot < source.getSizeInventory(); slot++) {
            ItemStack real = source.getStackInSlot(slot);
            if (real != null) setInventorySlotContents(slot, pe$replace(real));
        }
    }

    /**
     * 有序配方走这里（ShapedRecipes.checkMatch）：行列映射交给真实网格算，再替换掉桶。
     * 1.7.10 的 InventoryCrafting 没有宽/高取值方法，而副本的宽是"槽位数、高 1"，让超类算行列会读错格子。
     */
    @Override
    public ItemStack getStackInRowAndColumn(int x, int y) {
        ItemStack real = source.getStackInRowAndColumn(x, y);
        return real == null ? null : pe$replace(real);
    }

    /**
     * 唯一的替换判据，也是唯一允许"花水"的判据：暗物质桶且持有 >= {@link #CRAFT_COST} mB 水。
     * 快路径（{@code CraftingManager} 的每次匹配）与留格扣水都以它为同一个答案，两处不能各写一份。
     */
    public static boolean isChargeable(ItemStack stack) {
        return stack != null
                && stack.getItem() instanceof DarkMatterBucket
                && MultiFluidStorage.amountOf(stack, FluidRegistry.WATER) >= CRAFT_COST;
    }

    private ItemStack pe$replace(ItemStack real) {
        if (isChargeable(real)) {
            // damage 归 0、不带 NBT：原版水桶就是一个普通 ItemStack，那些把水桶写进原料的配方按它逐字段比对。
            return new ItemStack(Items.water_bucket);
        }
        return real.copy();
    }

    /** 只为让上面的构造器能过：它只接收回调，不该有任何反应。 */
    private static final class NoopContainer extends Container {

        @Override
        public boolean canInteractWith(EntityPlayer player) {
            return false;
        }

        @Override
        public void onCraftMatrixChanged(IInventory inventory) {}
    }
}
