package moze_intel.projecte.mixins.ae2;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeInfiniStackCompat;

/**
 * <b>让 GT 的物品搬运认识「一格远大于 64」——拦在整族的叶子上，一处覆盖全部入口。</b>
 *
 * <p><b>问题（字节码实证）。</b>GT 把每格上限写死在调用点上，用的还是 {@code byte}：</p>
 *
 * <pre>
 * CoverConveyor          : moveMultipleItemStacks(..., (byte)64, (byte)1, (byte)64, (byte)1, mMaxStacks)
 * MTEBasicMachine        : 同上
 * MTEHatchOutputBus      : 同上（onPostTick，输出总线往容器推就是这条）
 * CoverItemFilter        : 同上（带过滤表的那条）</pre>
 *
 * <p>{@code aMaxTargetStackSize = 64} 就是「目标格填到 64 就停」，而这条路根本不读
 * {@code getMaxStackSize()} / {@code getInventoryStackLimit()}，所以 InfiniStack 把上限抬到 1e9 对它毫无影响。
 * 又因为那四个参数是 {@code byte}（{@code (byte) 1_000_000_000 == 0}），<b>这套 API 在语言层面装不下 1e9</b>，
 * 改常量最多到 127。</p>
 *
 * <p><b>为什么拦叶子 {@code moveStackFromSlotAToSlotB}（{@code GTUtility.java:791}）。</b>它是整族唯一真正
 * 改库存的地方：{@code moveMultipleItemStacks(Object,Object,…)}（{@code :861}）→
 * {@code moveMultipleItemStacks(IInventory,Object,…)}（{@code :880}）→ {@code moveOneItemStack}（{@code :1311}）→
 * 叶子（{@code :1345}）；{@code moveOneItemStack(Object,Object,…)}（{@code :1290}）与
 * {@code moveOneItemStackIntoSlot}（{@code :1502}）也各自落到叶子（{@code :1528 / :1587 / :1639}）。
 * 在叶子上接管，<b>四个入口一次全盖住</b>，包括带过滤表的 {@code CoverItemFilter} —— 因为过滤、阈值、方向规则
 * 全部在<b>调用方</b>完成，它们先判过 {@code isAllowedToTakeFromSlot} / {@code isAllowedToPutIntoSlot}
 * （{@code :832 / :842}）才把这一对槽位交给叶子。我们只改「这一格能装多少」，判据一个字不碰。</p>
 *
 * <p><b>叶子自身的容量是怎么被压到 64 的（这才是唯一的病根）。</b></p>
 *
 * <pre>
 * aMaxTargetStackSize = (byte) Math.min(aMaxTargetStackSize,      // ← 调用方传的 64，就是这一项
 *                                       Math.min(tStack3.getMaxStackSize(),                       // 1e9
 *                                       Math.min(tStack2 的最大堆叠,                               // 1e9
 *                                                aTileEntity2.getInventoryStackLimit())));         // 1e9
 * tStack3.stackSize = Math.min(tStack3.stackSize, aMaxTargetStackSize - 已占);
 * if (tStack3.stackSize &gt; aMaxMoveAtOnce) tStack3.stackSize = aMaxMoveAtOnce;   // ← 同样被 64 压住</pre>
 *
 * <p><b>判据必须精确到「正好 64」。</b>有些调用方传 64 是当「不设上限」的惯用值（上面四条路径全是），但也有调用方
 * 传 1（{@code BlockSuperJukebox} 的 {@code (byte)1}）是真的只想搬一件。所以本注入<b>只在
 * {@code aMaxTargetStackSize == 64} 且 {@code aMaxMoveAtOnce == 64} 时接管</b>，其余一个字节都不动。</p>
 *
 * <p><b>三条自我约束，把风险压到最小。</b></p>
 * <ol>
 * <li><b>InfiniStack 不在场：一句 {@code return}。</b>方法体、返回值、GT 原实现逐字不变。</li>
 * <li><b>不是 64 就不碰。</b>见上。</li>
 * <li><b>搬动量为 0 就不 cancel。</b>只在确实搬得更多时接管；只要结果与 GT 一样是 0，这次调用完完整整还给 GT。
 * 所以「传送带突然不动」「总线不再输出」这类回归从结构上不可能发生 —— 最坏情况与没有本 mixin 时完全相同。</li>
 * </ol>
 *
 * <p><b>{@code byte} 返回值的处理。</b>叶子与它的调用方都用 {@code byte} 记搬动数
 * （{@code tMovedItemCount += moveStackFromSlotAToSlotB(...)}，{@code :1345}）。本注入真实搬运可以远超 127，
 * 但<b>只回报 {@code min(moved, 127)}</b>：调用方拿这个数做「本叠搬完了吗」与 {@code aMaxStackTransfer} 的记账，
 * 而源槽已经被真的搬空，下一轮它再问只会得到 0，所以少报不会造成重复搬运或多循环；相反，若回报一个截断成负数的
 * 真值，才是真正的 bug。</p>
 *
 * <p><b>不重写调用方语义。</b>过滤表、{@code aMinTargetStackSize} / {@code aMinMoveAtOnce} 阈值、
 * {@code ISidedInventory} 方向、双格箱递归 —— 全部仍是 GT 自己的代码。本 mixin 只替换叶子体内那三行容量算术。</p>
 */
@Mixin(value = GTUtility.class, remap = false)
public abstract class PeGtInfiniStackTransferMixin {

    /** GT 用 {@code (byte)64} 表示「这一格按它的真实上限装」的惯用值；只有这两项都是 64 时才接管。 */
    private static final byte PE_UNCAPPED = 64;

    /**
     * {@code GTUtility.java:791} —— 整族唯一的叶子。只在 InfiniStack 在场、调用方传的正是「不设上限」时才接管；
     * 搬不到东西就把调用原样还给 GT（<b>不 cancel</b>）。
     */
    @Inject(
        method = "moveStackFromSlotAToSlotB(Lnet/minecraft/inventory/IInventory;Lnet/minecraft/inventory/IInventory;"
            + "IIBBBB)B",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private static void pe$bigSlot(IInventory from, IInventory to, int grabFrom, int putTo, byte maxTargetStackSize,
        byte minTargetStackSize, byte maxMoveAtOnce, byte minMoveAtOnce, CallbackInfoReturnable<Byte> cir) {
        try {
            if (!PeInfiniStackCompat.loaded()) return;
            // 只有「调用方把 64 当不设上限」这一种才接管；传 1/16 的是真的想要那个数。
            if (maxTargetStackSize != PE_UNCAPPED || maxMoveAtOnce != PE_UNCAPPED) return;
            if (from == null || to == null || minTargetStackSize <= 0 || minTargetStackSize > maxTargetStackSize
                || minMoveAtOnce > maxMoveAtOnce) return;

            final ItemStack src = from.getStackInSlot(grabFrom);
            if (src == null || src.stackSize <= 0) return;
            final ItemStack there = to.getStackInSlot(putTo);
            // 目标格有别的物品 → GT 自己会答 0，我们不接管。
            if (there != null && there.stackSize > 0 && !GTUtility.areStacksEqual(src, there)) return;

            // 与 GT 叶子逐项同构的容量算术，只是全程 int、且不再被调用方的 64 压住。
            final int cap = Math.min(
                Math.min(src.getMaxStackSize(), there == null ? Integer.MAX_VALUE : there.getMaxStackSize()),
                to.getInventoryStackLimit());
            final int used = there == null ? 0 : there.stackSize;
            final int room = Math.min(cap, Integer.MAX_VALUE) - used;
            int move = Math.min(src.stackSize, room);
            if (move <= 0) return;
            // GT 自己的最低阈值语义：低于 aMinMoveAtOnce 不搬，落回它。
            if (move < minMoveAtOnce) return;

            final ItemStack taken = from.decrStackSize(grabFrom, move);
            from.markDirty();
            if (taken == null) return;
            if (there == null) {
                to.setInventorySlotContents(putTo, GTUtility.copyOrNull(taken));
            } else {
                there.stackSize = PeInfiniStackCompat.saturatedAdd(there.stackSize, taken.stackSize);
            }
            to.markDirty();
            // 只回报 byte 装得下的量：调用方的累加器是 byte，回报真值会被截断成负数。
            cir.setReturnValue(Byte.valueOf((byte) Math.min(taken.stackSize, Byte.MAX_VALUE)));
        } catch (Throwable t) {
            // 不 cancel：出错的唯一安全答案是让 GT 自己搬。
            PEDiagnostics.note("PeGtInfiniStackTransferMixin.pe$bigSlot", t);
        }
    }
}
