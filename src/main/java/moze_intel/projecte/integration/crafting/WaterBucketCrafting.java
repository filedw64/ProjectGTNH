package moze_intel.projecte.integration.crafting;

import java.util.ArrayList;
import java.util.List;

import moze_intel.projecte.gameObjs.items.FluidBucket;
import moze_intel.projecte.utils.MultiFluidStorage;
import moze_intel.projecte.utils.PELogger;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidRegistry;

/**
 * 「暗物质桶顶替水桶进合成台」的全部逻辑：替换匹配、留格扣水、格子同步、升桶带流体。注入方法体只调这里，不自己写账。
 *
 * <p><b>为什么逻辑不能写在 mixin 类体里。</b>注入体合并进的是原版类，它引用声明在 mixin 包里的任何类型都是一次
 * "直接引用 mixin 包内类型"，Mixin transformer 会抛 {@code IllegalClassLoadError}——{@code CraftingManagerBrickFormMixin}
 * 的注释记着那次实机事故（打开工作台即崩，日志干净）。所以连 {@link ChargeableSlot} 这个状态类型都放在这个包（
 * {@code integration.crafting}），而不是 {@code mixins.ae2}。
 *
 * <p><b>为什么留格扣水要跨两个注入点。</b>原版的容器返还（{@code Item.hasContainerItem}/{@code getContainerItem}）对
 * <b>每一个</b>原料都问一遍，而"红物质桶"那条配方正是把暗物质桶当普通原料用的——桶里只要有水，旧实现就会把桶还回来，
 * 4 个红物质无限换红物质桶。所以桶不再实现 container item，当普通原料时被原版正常消耗；"留格 + 扣水"改由
 * {@code SlotCrafting.onPickupFromSlot} 的 HEAD（记槽位）与 RETURN（放回扣过水的桶）完成，而 HEAD 只在这张网格确实是
 * 靠水桶替身才成立时才记（{@link #rememberChargeableSlots} 第 3 步），普通配方因此完全走原版那套消耗。
 *
 * <p><b>为什么放回之后还要自己发一个槽位包。</b>见 {@link #restoreChargeableSlots}：放回发生在 {@code slotClick} 里，
 * 而这次点击收尾的那一遍 {@code detectAndSendChanges} 是带着 {@code isChangingQuantityOnly = true} 跑的 —— 它先把影子
 * 写成新值再叫 {@code sendSlotContents}，后者在只改数量时不发包。影子与客户端于是永久错开，用户实测到的正是这个
 * （服务端两次都扣了水，客户端却看不见桶回来，直到失配分支整包重发）。{@link #findContainerSlot} 是那次显式发包用的
 * 纯函数。
 *
 * <p><b>为什么状态是 {@link ThreadLocal}。</b>HEAD 与 RETURN 是同一次调用的同一线程，但 {@code onPickupFromSlot} 会
 * 经 {@code firePlayerCraftingEvent} 回到第三方代码，普通静态字段一旦被重入的第二张网格覆盖，第一张网格的桶就永远丢在
 * RETURN 里。线程本地至少把这件事限制在一条线程内，且 {@link #restoreChargeableSlots} 取走即删，不会留下上一轮残渣。
 */
public final class WaterBucketCrafting {

    /** 这一次合成要留格扣水的槽位；RETURN 取走即清，跨合成不累积。 */
    private static final ThreadLocal<List<ChargeableSlot>> PE$PENDING =
            new ThreadLocal<List<ChargeableSlot>>();

    /** 恢复取证日志是否已经打过，一辈子只打一行。 */
    private static boolean PE$RESTORE_LOGGED;

    private WaterBucketCrafting() {}

    /** 网格里有没有「持有 >=1000mB 水的暗物质桶」。快路径，只做 instanceof + 一次 NBT 读。 */
    public static boolean hasChargeableWaterBucket(InventoryCrafting grid) {
        if (grid == null) return false;
        for (int slot = 0; slot < grid.getSizeInventory(); slot++) {
            if (WaterBucketSubstitutedGrid.isChargeable(grid.getStackInSlot(slot))) return true;
        }
        return false;
    }

    /**
     * 用替身网格再匹配一次，命中返回结果（null = 这次合成不是靠水桶替身成立的）。
     *
     * <p>重入是安全的：替身网格里已经没有暗物质桶，{@code CraftingManagerWaterBucketMixin} 的快路径直接返回，不会再有
     * 第二层替换；真实网格也一个字节没动，原版匹配照常进行。
     */
    public static ItemStack matchSubstituted(InventoryCrafting grid, World world) {
        if (grid == null) return null;
        return CraftingManager.getInstance().findMatchingRecipe(new WaterBucketSubstitutedGrid(grid), world);
    }

    /** 记录：这次合成要留格扣水的槽位。只有 {@link #matchSubstituted} 命中时才有内容。 */
    public static void rememberChargeableSlots(InventoryCrafting grid, World world) {
        List<ChargeableSlot> pending = PE$PENDING.get();
        if (pending == null) {
            pending = new ArrayList<ChargeableSlot>(2);
            PE$PENDING.set(pending);
        }
        pending.clear();
        if (grid == null) return;

        // 1. 收集每一个「暗物质桶且水 >=1000mB」的槽位与它的深拷贝（ItemStack.copy() 在 1.7.10 深拷贝 NBT）。
        for (int slot = 0; slot < grid.getSizeInventory(); slot++) {
            ItemStack real = grid.getStackInSlot(slot);
            if (!WaterBucketSubstitutedGrid.isChargeable(real)) continue;
            pending.add(new ChargeableSlot(slot, real.copy()));
        }

        // 2. 一个都没有：状态已清空，直接走原版。
        if (pending.isEmpty()) return;

        // 3. 判定这次合成是不是靠替身成立的。没命中说明这是真实配方（例如「红物质桶」把暗物质桶当普通原料用），
        //    清空状态让原版把它正常消耗掉——这一步就是 B2 那个漏洞的堵点。
        if (matchSubstituted(grid, world) == null) {
            pending.clear();
        }
    }

    /**
     * 收尾：把每个记录槽位的桶按「水 -1000mB」放回原位；槽位已被占用就进背包/掉落；放回后<b>显式</b>把该槽推给客户端。
     *
     * <p><b>为什么必须自己发包。</b>放回发生在 {@code SlotCrafting.onPickupFromSlot} 里，而这次点击的收尾那一遍
     * {@code Container.detectAndSendChanges} 是带着 {@code isChangingQuantityOnly = true} 跑的
     * （{@code NetHandlerPlayServer.java:960-963}）：它<b>先</b>把影子 {@code inventoryItemStacks} 写成新值
     * （{@code Container.java:92-101}）再叫 {@code sendSlotContents}，而后者在只改数量时<b>不发包</b>
     * （{@code EntityPlayerMP.java:836-838}）。影子与客户端因此永久错开，之后再怎么 detect 都判定"没有变化"——用户实测
     * 到的就是这个：服务端两次都扣了水，客户端却看不见桶回来，直到 {@code processClickWindow} 的失配分支整包重发。
     *
     * <p><b>输出槽不用管。</b>{@code sendSlotContents} 对 {@code instanceof SlotCrafting} 的槽直接不发包
     * （{@code EntityPlayerMP.java:832-841}），客户端本来就是拿网格自己重算那一格——只要网格这一格被推正，结果槽
     * （2 纸）就跟着对。
     */
    public static void restoreChargeableSlots(IInventory grid, EntityPlayer player) {
        List<ChargeableSlot> pending = PE$PENDING.get();
        PE$PENDING.remove();
        if (grid == null || pending == null || pending.isEmpty()) return;

        for (int i = 0; i < pending.size(); i++) {
            ChargeableSlot charge = pending.get(i);
            ItemStack saved = charge.stack();
            int waterBefore = MultiFluidStorage.amountOf(saved, FluidRegistry.WATER);

            // 水不够就跳过这一条：这一格等同于被吃掉，绝不抛异常、绝不生成空桶。
            if (!MultiFluidStorage.drainFluid(saved, FluidRegistry.WATER, WaterBucketSubstitutedGrid.CRAFT_COST, true)) {
                continue;
            }

            ItemStack inSlot = grid.getStackInSlot(charge.slot());
            if (inSlot == null) {
                // setInventorySlotContents 会触发 onCraftMatrixChanged，水不足的桶因此立刻退出这次匹配。
                grid.setInventorySlotContents(charge.slot(), saved);
            } else if (player != null && player.inventory.addItemStackToInventory(saved)) {
                // 原版容器返还的同一个判据：格子被占就先进背包。
            } else if (player != null) {
                player.dropPlayerItemWithRandomChoice(saved, false);
            }

            int containerSlot = pe$pushSlot(player, grid, charge.slot());
            pe$logRestoreOnce(charge.slot(), containerSlot, waterBefore,
                    MultiFluidStorage.amountOf(saved, FluidRegistry.WATER));
        }
    }

    /**
     * 矩阵槽下标 → 容器槽序号。纯函数：只读 {@code Container.inventorySlots}，找不到答 -1。
     *
     * <p>判据是"同一个 inventory <b>实例</b> + 同一个槽下标"，不假设两者在容器里的排列顺序一致，也不假设网格是 3x3：
     * 第三方界面完全可以先把别的槽加进来，或者同一张网格挂两个不同下标。
     */
    public static int findContainerSlot(Container container, IInventory grid, int matrixSlot) {
        if (container == null || grid == null) return -1;

        List<?> slots = container.inventorySlots;
        if (slots == null) return -1;

        for (int i = 0; i < slots.size(); i++) {
            Object raw = slots.get(i);
            if (!(raw instanceof Slot)) continue;

            Slot slot = (Slot) raw;
            if (slot.inventory == grid && slot.getSlotIndex() == matrixSlot) return i;
        }

        return -1;
    }

    /**
     * 升桶时把被吃掉那个桶里的流体原样带进产物：25,000mB 水的暗物质桶 → 红物质桶，产物还是 25,000mB 水。
     *
     * <p><b>为什么盖章盖在匹配结果上。</b>结果槽的槽位包永远不发（客户端拿自己的网格本地重算结果），只要服务端与客户端在
     * 同一份网格上算出同一个带 NBT 的结果，两侧天然一致——不需要额外发包，也不会出现"先空、点一次才有水"的闪烁。
     * {@code ShapedRecipes.getCraftingResult} 每次返回 {@code recipeOutput.copy()}（新对象、NBT 深拷贝），在匹配阶段
     * 盖章不会污染配方本体。
     *
     * <p><b>只认升级方向。</b>三档容量只增不减（4 → 12 → 36 种，每种 640_000 → 25_600_000 → 1_024_000_000 mB），所以只在
     * {@code 源桶.getMaxTypes() <= 结果桶.getMaxTypes()} 时迁移。反方向（把大桶拆成小桶）一个字节都不搬——装不下的流体
     * 应该当场看得见，而不是被静默蒸发。
     */
    public static ItemStack preserveFluids(ItemStack result, InventoryCrafting grid) {
        if (result == null || grid == null) return result;
        if (!(result.getItem() instanceof FluidBucket)) return result;

        FluidBucket target = (FluidBucket) result.getItem();

        for (int slot = 0; slot < grid.getSizeInventory(); slot++) {
            ItemStack stack = grid.getStackInSlot(slot);
            if (stack == null || !(stack.getItem() instanceof FluidBucket)) continue;

            FluidBucket source = (FluidBucket) stack.getItem();
            // 升级配方里源桶只有一个；万一第三方配方放了两个，取网格里的第一个（保序、可预测）。
            if (source.getMaxTypes() > target.getMaxTypes()) continue;

            copyFluids(stack, result, target.getMaxTypes(), target.getCapacityPerType());
            return result;
        }

        return result;
    }

    /**
     * 纯 NBT 迁移：把 {@code source} 里的流体按<b>注册名</b>逐条灌进 {@code target}，返回搬过去的种数。
     *
     * <p>全程只用 {@link MultiFluidStorage} 的按名 API，<b>不碰</b> {@link FluidRegistry}，所以单测能拿两个普通
     * {@code ItemStack} 直接驱动它。也<b>不</b>搬 {@code NBTTagList} 的引用：目标桶每种容量更大，但仍走
     * {@link MultiFluidStorage#fillByName} 的同一套夹紧口径——超出目标种类上限的种类、超出目标单种容量的部分都不会被写进去。
     */
    public static int copyFluids(ItemStack source, ItemStack target, int targetMaxTypes, int targetCapacityPerType) {
        if (source == null || target == null) return 0;
        if (targetMaxTypes <= 0 || targetCapacityPerType <= 0) return 0;

        NBTTagCompound nbt = source.stackTagCompound;
        // 元素类型 10 = compound，与 MultiFluidStorage 内部的 TAG_TYPE_COMPOUND 同一个口径。
        NBTTagList entries = nbt == null ? null : nbt.getTagList(MultiFluidStorage.TAG_FLUIDS, 10);
        int count = entries == null ? 0 : entries.tagCount();
        if (count <= 0) return 0;

        String selectedName = MultiFluidStorage.selectedName(source);
        int migrated = 0;
        int selectedAt = -1;

        for (int i = 0; i < count; i++) {
            String name = entries.getCompoundTagAt(i).getString(MultiFluidStorage.TAG_FLUID_NAME);
            int amount = MultiFluidStorage.amountByName(source, name);
            if (amount <= 0) continue;

            int accepted = MultiFluidStorage.fillByName(target, name, amount, targetMaxTypes, targetCapacityPerType, true);
            // 目标的种类上限先到：这一种留不下，跳过（已搬的那几种不受影响）。
            if (accepted <= 0) continue;

            if (name.equals(selectedName)) selectedAt = migrated;
            migrated++;
        }

        if (migrated <= 0) return 0;

        // Selected 只是一个 int：MultiFluidStorage 没有公开的 setter，这里用它的公开键直接写，语义与 drainSelected 的
        // "选中项按名字在新列表里重定位"一致；源选中项没搬过来就保持默认的 0。
        if (selectedAt > 0 && target.stackTagCompound != null) {
            target.stackTagCompound.setInteger(MultiFluidStorage.TAG_SELECTED, selectedAt);
        }

        return migrated;
    }

    /**
     * 把这一格推给拥有者客户端。找不到容器槽（第三方界面把网格摆在别处）就<b>不</b>发包，但不影响已经放回的桶；
     * 网络出口只存在于服务端那一侧的 player（单机整合服的"服务端玩家"同样是 {@link EntityPlayerMP}）。
     * <p>
     * 提升为 public 是为了让「混凝土批量结算」复用同一条推送口径（{@code RecipeConcreteFromWaterBucket.applyBatch}），
     * 语义一个字节没改。
     */
    public static int pe$pushSlot(EntityPlayer player, IInventory grid, int matrixSlot) {
        Container open = player == null ? null : player.openContainer;
        int containerSlot = findContainerSlot(open, grid, matrixSlot);

        if (open == null || containerSlot < 0 || !(player instanceof EntityPlayerMP)) return containerSlot;

        ((EntityPlayerMP) player).playerNetServerHandler
                .sendPacket(new S2FPacketSetSlot(open.windowId, containerSlot, grid.getStackInSlot(matrixSlot)));

        return containerSlot;
    }

    /** 一次性取证：用户下一次进游戏时，这一行就能回答"恢复有没有发生 / 包发到了哪个容器槽 / 扣了多少水"。 */
    private static void pe$logRestoreOnce(int matrixSlot, int containerSlot, int waterBefore, int waterAfter) {
        if (PE$RESTORE_LOGGED) return;

        PE$RESTORE_LOGGED = true;
        PELogger.logInfo("Water bucket restored: matrix slot " + matrixSlot + " -> container slot #" + containerSlot
                + (containerSlot < 0 ? " (not in this container, no slot packet sent)" : " (slot packet sent)")
                + ", water " + waterBefore + " -> " + waterAfter + " mB");
    }

    /** 一个要留格的槽位：下标 + 那一刻桶的深拷贝（扣水在副本上做，成功才放回）。 */
    private static final class ChargeableSlot {

        private final int slot;
        private final ItemStack stack;

        private ChargeableSlot(int slot, ItemStack stack) {
            this.slot = slot;
            this.stack = stack;
        }

        private int slot() {
            return slot;
        }

        private ItemStack stack() {
            return stack;
        }
    }
}
