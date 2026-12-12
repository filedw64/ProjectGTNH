package moze_intel.projecte.integration.dreamcraft;

import moze_intel.projecte.gameObjs.items.BrickForm;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * 真实合成网格的只读替身：砖模板所在的槽换成木砖模板，其余槽是拷贝。真实网格一个字节都不写。
 *
 * <p><b>为什么这个类必须在 mixin 包外面。</b>{@code CraftingManagerBrickFormMixin} 的注入体会在运行期 {@code new} 它，
 * 而注入代码合并进的是 {@code net.minecraft.item.crafting.CraftingManager}——对它来说这是一次"外部直接引用"。
 * Mixin 的 transformer 会拦下对声明在 mixin 包（{@code mixins.ProjectE.json} 的 {@code package}）里的任何类的直接加载，
 * 抛 {@code IllegalClassLoadError: … is in a defined mixin package … and cannot be referenced directly}，玩家一打开
 * 工作台就崩。真机上已经踩过一次：原先是两个 private static 嵌套类，编译、启动、日志全正常，只有合成台一碰网格就崩。
 * 放 {@code integration.*} 是本工程的既有做法——跨模组共享类型都在这一棵树下，{@code integration.ae2.CarryN} 同理。
 *
 * <p><b>为什么类和构造器都必须 public。</b>上面那句"外部直接引用"是字面意义上的包边界：调用点在
 * {@code net.minecraft.item.crafting}，包级可见的类和构造器它都够不着（{@code IllegalAccessError}）。原来的嵌套类
 * 只在"同一个类文件里"才成立，这正是它必须在搬家后放弃 private 的原因。
 */
public class BrickFormSubstitutedGrid extends InventoryCrafting {

    private final InventoryCrafting source;
    private final Item woodenForm;

    public BrickFormSubstitutedGrid(InventoryCrafting source, Item woodenForm) {
        // 宽取槽位数、高取 1：只决定本地数组长度（下面按槽位下标逐个写），行列查法由 getStackInRowAndColumn 覆盖。
        // 第一个参数不能给 null——写槽位会回调 Container.onCraftMatrixChanged（inventory/InventoryCrafting.java:129-133）。
        super(new NoopContainer(), source.getSizeInventory(), 1);
        this.source = source;
        this.woodenForm = woodenForm;
        for (int slot = 0; slot < source.getSizeInventory(); slot++) {
            ItemStack real = source.getStackInSlot(slot);
            if (real != null) setInventorySlotContents(slot, pe$replace(real));
        }
    }

    /**
     * 有序配方走这里（ShapedRecipes.checkMatch）：行列映射交给真实网格算，再替换掉砖模板。
     * 1.7.10 的 InventoryCrafting 没有宽/高取值方法，而副本的宽是"槽位数、高 1"，让超类算行列会读错格子。
     */
    @Override
    public ItemStack getStackInRowAndColumn(int x, int y) {
        ItemStack real = source.getStackInRowAndColumn(x, y);
        return real == null ? null : pe$replace(real);
    }

    private ItemStack pe$replace(ItemStack real) {
        if (BrickForm.isBrickForm(real)) {
            // damage 归 0、不带 NBT：dreamcraft 那八条把原料写成 wildcard damage（32767），damage 0 一定命中。
            return new ItemStack(woodenForm, real.stackSize, 0);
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
