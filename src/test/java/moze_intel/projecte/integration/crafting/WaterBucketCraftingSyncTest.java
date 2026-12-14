package moze_intel.projecte.integration.crafting;

import static org.junit.Assert.assertEquals;

import moze_intel.projecte.utils.MultiFluidStorage;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * 两条纯函数的用例：{@code findContainerSlot}（把放回的桶<b>显式</b>推给客户端前的槽位解析）与 {@code copyFluids}
 * （升桶时把源桶的流体带进产物）。
 *
 * <p><b>为什么这两条能裸跑。</b>它们只读 {@code Container.inventorySlots} 与 {@code ItemStack} 的 NBT：全程不 new 任何
 * {@code FluidBucket}（那会连锁初始化 {@code ObjHandler}），也不碰 {@code FluidRegistry}（它的静态块要注册水与岩浆，会走到
 * {@code Loader.instance()}）。所以这里用普通 {@link Item} 造 {@link ItemStack} 就够了。</p>
 *
 * <p><b>没覆盖的部分。</b>真正的发包（{@code S2FPacketSetSlot}）与真实工作台里的端到端表现都不在这里：前者要
 * {@code EntityPlayerMP} + 网络出口，后者要进游戏。本文件只钉住"槽位怎么找"和"流体怎么搬"这两个纯判断。</p>
 */
public class WaterBucketCraftingSyncTest {

    /** 没有注册表参与：两条纯函数只读槽位与 NBT。 */
    private static final Item ITEM = new Item();

    private static Container container() {
        return new Container() {
            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return false;
            }
        };
    }

    private static ItemStack stack() {
        return new ItemStack(ITEM, 1);
    }

    /**
     * 命中：判据必须是"同一个 inventory <b>实例</b> + 同一个槽下标"，不是列表位置——容器里先加进来的是别的网格，而且
     * 同一张网格的两个下标分列在列表的不同位置。
     */
    @Test
    public void theMatrixSlotIsFoundWhateverTheContainerOrder() {
        final Container container = container();
        final InventoryCrafting grid = new InventoryCrafting(container, 3, 3);
        final InventoryCrafting decoy = new InventoryCrafting(container, 3, 3);

        container.inventorySlots.add(new Slot(decoy, 0, 0, 0));
        container.inventorySlots.add(new Slot(grid, 8, 0, 18));
        container.inventorySlots.add(new Slot(grid, 0, 18, 18));

        assertEquals("the same inventory instance and the same index, not the list position", 1,
                WaterBucketCrafting.findContainerSlot(container, grid, 8));
        assertEquals("another index of the same grid has its own slot", 2,
                WaterBucketCrafting.findContainerSlot(container, grid, 0));
        assertEquals("the decoy is a different grid, told apart by instance", 0,
                WaterBucketCrafting.findContainerSlot(container, decoy, 0));
    }

    /**
     * 找不到就答 -1：那种情形下不发包（宁可不动客户端，也不要发到别人的槽上），已经放回的桶不受影响。
     */
    @Test
    public void aGridThatIsNotInThisContainerAnswersMinusOne() {
        final Container container = container();
        final InventoryCrafting grid = new InventoryCrafting(container, 3, 3);
        container.inventorySlots.add(new Slot(grid, 0, 0, 0));

        assertEquals("a grid this container never registered has no slot number", -1,
                WaterBucketCrafting.findContainerSlot(container, new InventoryCrafting(container, 3, 3), 0));
        assertEquals("an index this grid does not offer resolves to nothing", -1,
                WaterBucketCrafting.findContainerSlot(container, grid, 42));
        assertEquals("no container, no answer", -1, WaterBucketCrafting.findContainerSlot(null, grid, 0));
        assertEquals("no grid, no answer", -1, WaterBucketCrafting.findContainerSlot(container, null, 0));
    }

    /** 搬过去：种类、每种的数量、选中项（按名字）都要到新桶上，源桶一个字节不改。 */
    @Test
    public void everyFluidTypeAndTheSelectionMoveToTheNewBucket() {
        final ItemStack source = stack();
        MultiFluidStorage.fillByName(source, "water", 20_000, 4, 640_000, true);
        MultiFluidStorage.fillByName(source, "lava", 5_000, 4, 640_000, true);
        // 选中第二条（岩浆）：迁移后这条选中项必须还是岩浆，而不是退回第一条。
        MultiFluidStorage.cycleSelected(source);

        final ItemStack target = stack();
        assertEquals("both types are carried over", 2,
                WaterBucketCrafting.copyFluids(source, target, 12, 25_600_000));

        assertEquals("two types on the new bucket", 2, MultiFluidStorage.typeCount(target));
        assertEquals("the water amount is unchanged", 20_000, MultiFluidStorage.amountByName(target, "water"));
        assertEquals("and so is the lava", 5_000, MultiFluidStorage.amountByName(target, "lava"));
        assertEquals("the selection follows by name", "lava", MultiFluidStorage.selectedName(target));
        assertEquals("the source stack keeps its own selection", "lava", MultiFluidStorage.selectedName(source));
    }

    /**
     * 不搬：目标的种类上限更小时，装不下的那种不写进去（也就不会被静默蒸发到别处），而源选中项如果正是被丢掉的那种，
     * 目标上的选中项退回第 0 条——这是 {@code MultiFluidStorage} 自己那套夹紧口径。
     */
    @Test
    public void aSmallerTypeLimitLeavesTheOverflowBehind() {
        final ItemStack source = stack();
        MultiFluidStorage.fillByName(source, "water", 20_000, 4, 640_000, true);
        MultiFluidStorage.fillByName(source, "lava", 5_000, 4, 640_000, true);
        MultiFluidStorage.cycleSelected(source);

        final ItemStack target = stack();
        assertEquals("only one type fits", 1, WaterBucketCrafting.copyFluids(source, target, 1, 640_000));

        assertEquals("one type landed", 1, MultiFluidStorage.typeCount(target));
        assertEquals("the first one is the water", 20_000, MultiFluidStorage.amountByName(target, "water"));
        assertEquals("the lava was dropped, not written", 0, MultiFluidStorage.amountByName(target, "lava"));
        assertEquals("a selection that was not carried over falls back to the first entry", "water",
                MultiFluidStorage.selectedName(target));
    }

    /** 容量比源量小时按目标容量夹紧，而不是整条丢掉：升桶方向不会用到，但配方表可以换掉。 */
    @Test
    public void anAmountBiggerThanTheTargetCapacityIsClampedNotDropped() {
        final ItemStack source = stack();
        MultiFluidStorage.fillByName(source, "water", 20_000, 4, 640_000, true);

        final ItemStack target = stack();
        assertEquals("the one type still moves", 1, WaterBucketCrafting.copyFluids(source, target, 4, 10_000));
        assertEquals("and it is clamped to the target's capacity", 10_000,
                MultiFluidStorage.amountByName(target, "water"));
    }
}
